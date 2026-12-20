import dns from 'node:dns';
import net from 'node:net';

const MAX_REDIRECT_HOPS = 5;

export default async function handler(req, res) {
    // Enable full CORS
    res.setHeader('Access-Control-Allow-Origin', '*');
    res.setHeader('Access-Control-Allow-Methods', 'GET, HEAD, OPTIONS');
    res.setHeader('Access-Control-Allow-Headers', '*');
    res.setHeader('Access-Control-Expose-Headers', 'Content-Length, Content-Range, Accept-Ranges, Content-Type');

    if (req.method === 'OPTIONS') {
        return res.status(200).end();
    }

    let { url, referer } = req.query;
    if (Array.isArray(url)) url = url[0];
    if (Array.isArray(referer)) referer = referer[0];
    if (!url || typeof url !== 'string') {
        return res.status(400).send('Missing url parameter');
    }

    try {
        const fetchHeaders = {
            'User-Agent': 'VLC/3.0.0 LibVLC/3.0.0 (AppleTV; iOS)'
        };
        if (referer) fetchHeaders['Referer'] = referer;
        if (req.headers.range) {
            fetchHeaders['Range'] = req.headers.range;
        }

        const isHead = req.method === 'HEAD';
        let currentUrl = url;
        let parsedTarget = null;
        let response = null;

        for (let hop = 0; hop <= MAX_REDIRECT_HOPS; hop++) {
            try {
                parsedTarget = new URL(currentUrl);
            } catch (e) {
                return res.status(hop === 0 ? 400 : 502).send('Invalid url parameter');
            }
            if ((parsedTarget.protocol !== 'http:' && parsedTarget.protocol !== 'https:') || !parsedTarget.hostname) {
                return res.status(hop === 0 ? 400 : 502).send('Unsupported protocol');
            }
            if (isBlockedPrivateHost(parsedTarget.hostname)) {
                return res.status(403).send('Blocked private/internal host');
            }
            if (!(await isDnsResolutionSafe(parsedTarget.hostname))) {
                return res.status(403).send('Blocked private/internal host');
            }

            response = await fetch(currentUrl, {
                method: isHead ? 'HEAD' : 'GET',
                headers: fetchHeaders,
                redirect: 'manual'
            });

            const status = response.status;
            const loc = response.headers.get('location');
            if (loc && (status === 301 || status === 302 || status === 303 || status === 307 || status === 308)) {
                if (response.body) {
                    try { await response.body.cancel(); } catch (e) {}
                }
                if (hop === MAX_REDIRECT_HOPS) {
                    return res.status(502).send('Too many redirects');
                }
                try {
                    currentUrl = new URL(loc, parsedTarget).toString();
                } catch (e) {
                    return res.status(502).send('Invalid redirect location');
                }
                continue;
            }
            break;
        }

        const finalUrlLower = currentUrl.toLowerCase();
        const finalPathLower = parsedTarget.pathname.toLowerCase();
        const looksLikePlaylist = finalPathLower.endsWith('.m3u8')
            || finalPathLower.endsWith('.m3u')
            || finalUrlLower.includes('.m3u8');

        // Detect Content-Type, defaulting to video/mp4 or application/vnd.apple.mpegurl
        let contentType = response.headers.get('content-type') || 'video/mp4';
        const ctLower = contentType.toLowerCase();
        const isPlaylist = looksLikePlaylist
            || ctLower.includes('mpegurl')
            || ctLower.includes('x-mpegurl');
        if (contentType.includes('octet-stream') || contentType.includes('matroska') || contentType.includes('mkv')) {
            contentType = 'video/mp4';
        }
        if (isPlaylist) {
            contentType = 'application/vnd.apple.mpegurl';
        }

        res.setHeader('Content-Type', contentType);
        res.setHeader('Accept-Ranges', 'bytes');

        if (response.headers.get('content-range')) {
            res.setHeader('Content-Range', response.headers.get('content-range'));
        }

        if (isHead || !response.body) {
            return res.status(response.status).end();
        }

        // ===== HLS playlists: rewrite segment/child-playlist URLs against FINAL post-redirect URL =====
        if (isPlaylist && response.status === 200) {
            const text = await response.text();
            const proxied = rewritePlaylist(text, currentUrl, referer);
            res.setHeader('Cache-Control', 'no-store');
            return res.status(200).send(proxied);
        }
        res.status(response.status);

        const reader = response.body.getReader();

        req.on('close', () => {
            try {
                reader.cancel();
            } catch (e) {}
        });

        try {
            while (!res.writableEnded && !res.destroyed) {
                const { done, value } = await reader.read();
                if (done || res.writableEnded || res.destroyed) break;
                res.write(value);
            }
        } finally {
            if (!res.writableEnded) {
                res.end();
            }
        }
    } catch (err) {
        if (!res.headersSent) {
            res.status(502).send('Proxy Error: ' + err.message);
        } else if (!res.writableEnded) {
            res.end();
        }
    }
}

function rewritePlaylist(text, playlistUrl, referer) {
    const base = (() => { try { return new URL(playlistUrl); } catch (e) { return null; } })();
    const lines = text.split('\n');
    const out = [];
    for (let line of lines) {
        let raw = line.replace(/\r$/, '');
        const trimmed = raw.trim();
        if (trimmed === '' || trimmed.startsWith('#')) {
            out.push(raw);
            continue;
        }
        // A URI line (segment or child playlist)
        out.push(proxifyUri(trimmed, base, referer));
    }
    // Also handle URIs embedded in tags: #EXT-X-KEY:...URI="..." and #EXT-X-MAP:URI="..."
    return out.join('\n')
        .replace(/URI="([^"]+)"/g, (m, u) => `URI="${proxifyUri(u, base, referer)}"`);
}

function proxifyUri(u, base, referer) {
    try {
        const abs = base ? new URL(u, base).toString() : u;
        const parsedAbs = new URL(abs);
        if ((parsedAbs.protocol !== 'http:' && parsedAbs.protocol !== 'https:') || isBlockedPrivateHost(parsedAbs.hostname)) {
            return u;
        }
        let p = '/api/proxy?url=' + encodeURIComponent(abs);
        if (referer) p += '&referer=' + encodeURIComponent(referer);
        return p;
    } catch (e) {
        return u;
    }
}

async function isDnsResolutionSafe(hostname) {
    const clean = hostname.trim().toLowerCase().replace(/^\[|\]$/g, '').replace(/\.+$/, '');
    if (net.isIP(clean) !== 0) {
        return !isBlockedPrivateHost(clean);
    }
    const records = await dns.promises.lookup(clean, { all: true });
    if (!Array.isArray(records) || records.length === 0) {
        return false;
    }
    for (const rec of records) {
        if (!rec || isBlockedPrivateHost(rec.address)) {
            return false;
        }
    }
    return true;
}

function parseIpv4Octets(str) {
    const m = /^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/.exec(str);
    if (!m) return null;
    const octets = [
        parseInt(m[1], 10),
        parseInt(m[2], 10),
        parseInt(m[3], 10),
        parseInt(m[4], 10)
    ];
    for (let i = 0; i < 4; i++) {
        if (octets[i] < 0 || octets[i] > 255) return null;
    }
    return octets;
}

function isBlockedIpv4Octets(o) {
    const [a, b, c] = o;
    if (a === 0 || a === 10 || a === 127) return true;
    if (a === 100 && b >= 64 && b <= 127) return true;
    if (a === 169 && b === 254) return true;
    if (a === 172 && b >= 16 && b <= 31) return true;
    if (a === 192 && b === 0 && (c === 0 || c === 2)) return true;
    if (a === 192 && b === 168) return true;
    if (a === 198 && (b === 18 || b === 19)) return true;
    if (a >= 224) return true;
    return false;
}

function parseIpv6Words(str) {
    if (!str || str.includes('%')) return null;
    let working = str;
    let tailWords = [];
    const lastColon = working.lastIndexOf(':');
    if (lastColon !== -1 && working.slice(lastColon + 1).includes('.')) {
        const v4 = parseIpv4Octets(working.slice(lastColon + 1));
        if (!v4) return null;
        tailWords = [(v4[0] << 8) | v4[1], (v4[2] << 8) | v4[3]];
        working = working.slice(0, lastColon);
        if (working.endsWith(':')) working += ':';
    }
    const doubleColonParts = working.split('::');
    if (doubleColonParts.length > 2) return null;
    const parseSide = (side) => {
        if (!side) return [];
        const parts = side.split(':');
        const out = [];
        for (const p of parts) {
            if (!/^[0-9a-f]{1,4}$/i.test(p)) return null;
            out.push(parseInt(p, 16));
        }
        return out;
    };
    const left = parseSide(doubleColonParts[0]);
    if (!left) return null;
    if (doubleColonParts.length === 1) {
        const full = left.concat(tailWords);
        return full.length === 8 ? full : null;
    }
    const right = parseSide(doubleColonParts[1]);
    if (!right) return null;
    const missing = 8 - (left.length + right.length + tailWords.length);
    if (missing < 1) return null;
    return left.concat(new Array(missing).fill(0), right, tailWords);
}

export function isBlockedPrivateHost(hostname) {
    if (!hostname || typeof hostname !== 'string') return true;
    const raw = hostname.trim().toLowerCase().replace(/^\[|\]$/g, '');
    if (!raw || raw.includes('%')) return true;
    const h = raw.replace(/\.+$/, '');
    if (!h) return true;
    if (
        h === 'localhost' ||
        h.endsWith('.localhost') ||
        h.endsWith('.local') ||
        h.endsWith('.internal') ||
        h === 'metadata' ||
        h === 'instance-data' ||
        h === 'metadata.google.internal'
    ) {
        return true;
    }
    if (/^\d+$/.test(h) || /^0x[0-9a-f]+$/.test(h)) {
        return true;
    }
    const v4 = parseIpv4Octets(h);
    if (v4) {
        return isBlockedIpv4Octets(v4);
    }
    if (net.isIP(h) === 6 || h.includes(':')) {
        const w = parseIpv6Words(h);
        if (!w) return true;
        const allZeroPrefix5 = w[0] === 0 && w[1] === 0 && w[2] === 0 && w[3] === 0 && w[4] === 0;
        if (allZeroPrefix5 && w[5] === 0 && w[6] === 0 && (w[7] === 0 || w[7] === 1)) {
            return true;
        }
        const isMappedOrCompat =
            (allZeroPrefix5 && (w[5] === 0xffff || w[5] === 0)) ||
            (w[0] === 0 && w[1] === 0 && w[2] === 0 && w[3] === 0 && w[4] === 0xffff && w[5] === 0) ||
            (w[0] === 0x0064 && w[1] === 0xff9b && w[2] === 0 && w[3] === 0 && w[4] === 0 && w[5] === 0);
        if (isMappedOrCompat) {
            return isBlockedIpv4Octets([(w[6] >> 8) & 0xff, w[6] & 0xff, (w[7] >> 8) & 0xff, w[7] & 0xff]);
        }
        if ((w[0] & 0xfe00) === 0xfc00) return true;
        if ((w[0] & 0xffc0) === 0xfe80 || (w[0] & 0xffc0) === 0xfec0) return true;
        if ((w[0] & 0xff00) === 0xff00) return true;
        if (w[0] === 0x2001 && w[1] === 0x0db8) return true;
        if (w[0] === 0x2002) {
            return isBlockedIpv4Octets([(w[1] >> 8) & 0xff, w[1] & 0xff, (w[2] >> 8) & 0xff, w[2] & 0xff]);
        }
    }
    return false;
}
