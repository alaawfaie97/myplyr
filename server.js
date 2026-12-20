const http = require('http');
const https = require('https');
const dns = require('dns');
const net = require('net');
const url = require('url');

const PORT = process.env.PORT || 3000;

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

function isBlockedPrivateHost(hostname) {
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

function safeDnsLookup(hostname, opts, cb) {
    dns.lookup(hostname, opts, (err, address, family) => {
        if (err) return cb(err);
        if (Array.isArray(address)) {
            for (const entry of address) {
                if (!entry || isBlockedPrivateHost(entry.address)) {
                    const blockedErr = new Error('Blocked private/internal host resolution');
                    blockedErr.code = 'ESSRFBLOCKED';
                    return cb(blockedErr);
                }
            }
            return cb(null, address);
        }
        if (isBlockedPrivateHost(address)) {
            const blockedErr = new Error('Blocked private/internal host resolution');
            blockedErr.code = 'ESSRFBLOCKED';
            return cb(blockedErr);
        }
        return cb(null, address, family);
    });
}

const server = http.createServer((req, res) => {
    // CORS headers
    res.setHeader('Access-Control-Allow-Origin', '*');
    res.setHeader('Access-Control-Allow-Methods', 'GET, HEAD, OPTIONS');
    res.setHeader('Access-Control-Allow-Headers', '*');

    if (req.method === 'OPTIONS') {
        res.writeHead(200);
        return res.end();
    }

    const parsed = url.parse(req.url, true);
    let targetUrl = parsed.query.url;
    if (Array.isArray(targetUrl)) {
        targetUrl = targetUrl[0];
    }

    if (!targetUrl || typeof targetUrl !== 'string') {
        res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
        return res.end('<h1>MyPlyr Stream Proxy is Running 🚀</h1>');
    }

    const forwardRequest = (currentUrl, hopsLeft) => {
        let targetParsed;
        try {
            targetParsed = new URL(currentUrl);
        } catch (e) {
            if (!res.headersSent) {
                res.writeHead(400, { 'Content-Type': 'text/plain; charset=utf-8' });
                res.end('Invalid url parameter');
            }
            return;
        }

        if ((targetParsed.protocol !== 'http:' && targetParsed.protocol !== 'https:') || !targetParsed.hostname) {
            if (!res.headersSent) {
                res.writeHead(400, { 'Content-Type': 'text/plain; charset=utf-8' });
                res.end('Unsupported target protocol');
            }
            return;
        }
        if (isBlockedPrivateHost(targetParsed.hostname)) {
            if (!res.headersSent) {
                res.writeHead(403, { 'Content-Type': 'text/plain; charset=utf-8' });
                res.end('Blocked private/internal host');
            }
            return;
        }

        const client = targetParsed.protocol === 'https:' ? https : http;
        const requestHeaders = {
            'User-Agent': 'VLC/3.0.0',
            'Accept': '*/*'
        };
        if (req.headers.range) {
            requestHeaders['Range'] = req.headers.range;
        }

        const cleanHostname = targetParsed.hostname.replace(/^\[|\]$/g, '');
        const options = {
            hostname: cleanHostname,
            port: targetParsed.port || (targetParsed.protocol === 'https:' ? 443 : 80),
            path: targetParsed.pathname + targetParsed.search,
            method: req.method === 'HEAD' ? 'HEAD' : 'GET',
            headers: requestHeaders,
            lookup: safeDnsLookup
        };

        const proxyReq = client.request(options, (proxyRes) => {
            const status = proxyRes.statusCode || 502;
            const loc = proxyRes.headers.location;
            if (loc && (status === 301 || status === 302 || status === 303 || status === 307 || status === 308)) {
                proxyRes.resume();
                if (hopsLeft <= 0) {
                    if (!res.headersSent) {
                        res.writeHead(502, { 'Content-Type': 'text/plain; charset=utf-8' });
                        res.end('Too many redirects');
                    }
                    return;
                }
                let nextUrl;
                try {
                    nextUrl = new URL(loc, targetParsed).toString();
                } catch (e) {
                    if (!res.headersSent) {
                        res.writeHead(502, { 'Content-Type': 'text/plain; charset=utf-8' });
                        res.end('Invalid redirect location');
                    }
                    return;
                }
                return forwardRequest(nextUrl, hopsLeft - 1);
            }

            const responseHeaders = {
                'Access-Control-Allow-Origin': '*',
                'Access-Control-Allow-Methods': 'GET, HEAD, OPTIONS',
                'Access-Control-Allow-Headers': '*',
                'Content-Type': proxyRes.headers['content-type'] || 'video/mp4'
            };

            if (proxyRes.headers['content-range']) responseHeaders['Content-Range'] = proxyRes.headers['content-range'];
            if (proxyRes.headers['accept-ranges']) responseHeaders['Accept-Ranges'] = proxyRes.headers['accept-ranges'];
            if (proxyRes.headers['content-length']) responseHeaders['Content-Length'] = proxyRes.headers['content-length'];

            res.writeHead(status, responseHeaders);
            if (req.method === 'HEAD') {
                proxyRes.resume();
                return res.end();
            }

            proxyRes.on('error', () => {
                if (!res.writableEnded) {
                    res.destroy();
                }
            });
            res.on('error', () => {
                if (!proxyReq.destroyed) {
                    proxyReq.destroy();
                }
            });
            proxyRes.pipe(res);
        });

        proxyReq.setTimeout(20000, () => {
            proxyReq.destroy(new Error('Upstream timeout'));
        });

        req.on('close', () => {
            if (!res.writableEnded && !proxyReq.destroyed) {
                proxyReq.destroy();
            }
        });

        proxyReq.on('error', (err) => {
            if (!res.headersSent) {
                const statusCode = err && err.code === 'ESSRFBLOCKED' ? 403 : 502;
                res.writeHead(statusCode, { 'Content-Type': 'text/plain; charset=utf-8' });
                res.end(statusCode === 403 ? 'Blocked private/internal host' : ('Proxy Error: ' + err.message));
            } else if (!res.writableEnded) {
                res.destroy();
            }
        });

        proxyReq.end();
    };

    forwardRequest(targetUrl, 5);
});

server.listen(PORT, () => {
    console.log(`Stream Proxy running on port ${PORT}`);
});
