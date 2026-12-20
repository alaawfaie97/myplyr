/* MyPlyr Desktop — Stremio Full UI (Discover, Browse, Search, Library, Details/Streams, Addons, Settings)
 * Loaded after base app.py script. Exports window.MyPlyrStremioUI.
 * Security: Every untrusted string from remote Stremio addons is escaped via esc() or textContent,
 * and every remote image/external URL is validated as http:/https: only.
 */
(() => {
  'use strict';

  /* ---------- Safe Escaping & URL Validation ---------- */
  function esc(value) {
    return String(value == null ? '' : value).replace(/[&<>"']/g, ch => ({
      '&': '&amp;',
      '<': '&lt;',
      '>': '&gt;',
      '"': '&quot;',
      "'": '&#39;'
    }[ch]));
  }

  function safeHttpUrl(raw) {
    if (!raw || typeof raw !== 'string') return '';
    const trimmed = raw.trim();
    if (!trimmed) return '';
    try {
      const parsed = new URL(trimmed);
      if (parsed.protocol === 'http:' || parsed.protocol === 'https:') {
        return parsed.href;
      }
    } catch (_) {
      return '';
    }
    return '';
  }

  function normalizeTransportUrl(raw) {
    let s = String(raw || '').trim();
    if (!s) return '';
    if (s.toLowerCase().startsWith('stremio://')) {
      s = 'https://' + s.slice('stremio://'.length);
    }
    try {
      const u = new URL(s);
      let pathname = u.pathname.replace(/\/+$/, '');
      if (!pathname.toLowerCase().endsWith('/manifest.json')) {
        pathname += '/manifest.json';
      }
      return (u.protocol + '//' + u.host.toLowerCase() + pathname + u.search);
    } catch (_) {
      return s.replace(/\/+$/, '').toLowerCase();
    }
  }

  function formatBytes(bytes) {
    const n = Number(bytes || 0);
    if (!isFinite(n) || n <= 0) return '';
    if (n >= 1073741824) return (n / 1073741824).toFixed(2) + ' GB';
    if (n >= 1048576) return (n / 1048576).toFixed(0) + ' MB';
    if (n >= 1024) return (n / 1024).toFixed(0) + ' KB';
    return n + ' B';
  }

  function formatYear(meta) {
    const raw = String((meta && (meta.releaseInfo || meta.year)) || '').trim();
    if (!raw) return '';
    const m = raw.match(/(19|20)\d{2}(?:\s*[-–]\s*(?:(19|20)\d{2})?)?/);
    return m ? m[0].replace(/\s+/g, '') : raw.slice(0, 12);
  }

  function formatRating(meta) {
    const raw = String((meta && meta.imdbRating) || '').trim();
    if (!raw || raw === '0' || raw === 'N/A' || raw.toLowerCase() === 'nan') return '';
    return raw;
  }

  function formatEpCode(season, episode) {
    const s = String(Math.max(0, Number(season) || 0)).padStart(2, '0');
    const e = String(Math.max(0, Number(episode) || 0)).padStart(2, '0');
    return 'S' + s + 'E' + e;
  }

  function normalizeListField(val) {
    if (Array.isArray(val)) {
      return val.map(v => String(v || '').trim()).filter(Boolean);
    }
    if (typeof val === 'string') {
      return val.split(',').map(v => v.trim()).filter(Boolean);
    }
    return [];
  }

  function getAddonCapabilities(addon) {
    const caps = [];
    const seen = new Set();
    const resources = Array.isArray(addon && addon.resources) ? addon.resources : [];
    const addCap = (key, label) => {
      if (!seen.has(key)) {
        seen.add(key);
        caps.push({ key, label });
      }
    };
    if (Array.isArray(addon && addon.catalogs) && addon.catalogs.length > 0) {
      addCap('catalog', 'كتالوج');
    }
    for (const r of resources) {
      const name = (typeof r === 'string' ? r : (r && r.name)) || '';
      if (name === 'catalog') addCap('catalog', 'كتالوج');
      else if (name === 'meta') addCap('meta', 'معلومات');
      else if (name === 'stream') addCap('stream', 'بث');
      else if (name === 'subtitles') addCap('subtitles', 'ترجمة');
    }
    return caps;
  }

  function addonHasResource(addon, resName) {
    if (!addon || addon.enabled === false) return false;
    if (resName === 'catalog' && Array.isArray(addon.catalogs) && addon.catalogs.length > 0) {
      return true;
    }
    const resources = Array.isArray(addon.resources) ? addon.resources : [];
    return resources.some(r => (typeof r === 'string' ? r : (r && r.name)) === resName);
  }

  function extractStreamSeeders(stream) {
    if (!stream || typeof stream !== 'object') return 0;
    const direct = Number(stream.seeders);
    if (isFinite(direct) && direct > 0) return Math.floor(direct);
    const text = [stream.name, stream.title, stream.description].filter(Boolean).join(' ');
    if (!text) return 0;
    const m = text.match(/(?:👤|🌱|👥)\s*(\d+)|(?:seeds?|seeders?)\s*[:=]?\s*(\d+)|\bS\s*[:]\s*(\d+)/i);
    if (!m) return 0;
    const num = Number(m[1] || m[2] || m[3] || 0);
    return isFinite(num) && num > 0 ? Math.floor(num) : 0;
  }

  function extractStreamResolution(stream) {
    if (!stream || typeof stream !== 'object') return '';
    const explicit = String(stream.resolution || '').trim().toLowerCase();
    if (explicit === '4k' || explicit === '2160p' || explicit === 'uhd') return '4k';
    if (explicit === '1080p' || explicit === '720p' || explicit === '480p') return explicit;
    const text = [
      stream.name,
      stream.title,
      stream.description,
      stream.filename,
      ...(Array.isArray(stream.qualityBadges) ? stream.qualityBadges : [])
    ].filter(Boolean).join(' ');
    if (/\b(4k|2160p|uhd)\b/i.test(text)) return '4k';
    if (/\b1080p\b/i.test(text)) return '1080p';
    if (/\b720p\b/i.test(text)) return '720p';
    if (/\b480p\b/i.test(text)) return '480p';
    return '';
  }

  function isDebridOrDirectStream(stream) {
    if (!stream || typeof stream !== 'object') return false;
    if (stream.isDebrid === true) return true;
    if (safeHttpUrl(stream.url)) return true;
    const kind = String(stream.kind || '').toLowerCase();
    if (kind === 'direct' || kind === 'debrid') return true;
    const text = [stream.name, stream.title, stream.description].filter(Boolean).join(' ');
    return /debrid|\[rd\+\]|\[tb\+\]|\[ad\+\]|\[pm\+\]|torbox|cached|⚡/i.test(text);
  }

  function filterAndSortStreams(streams, filterKey) {
    const list = Array.isArray(streams) ? streams.filter(Boolean) : [];
    const f = String(filterKey || 'all').trim().toLowerCase();
    if (f === '4k') {
      return list.filter(s => extractStreamResolution(s) === '4k');
    }
    if (f === '1080p') {
      return list.filter(s => extractStreamResolution(s) === '1080p');
    }
    if (f === 'debrid') {
      return list.filter(s => isDebridOrDirectStream(s));
    }
    if (f === 'seeders') {
      return list
        .map((s, idx) => ({ s, idx, seeders: extractStreamSeeders(s) }))
        .sort((a, b) => {
          if (b.seeders !== a.seeders) return b.seeders - a.seeders;
          return a.idx - b.idx;
        })
        .map(item => item.s);
    }
    return list.slice();
  }

  function computeStreamFilterCounts(streams) {
    const list = Array.isArray(streams) ? streams.filter(Boolean) : [];
    let q4k = 0;
    let q1080 = 0;
    let debrid = 0;
    let seeded = 0;
    for (const s of list) {
      const res = extractStreamResolution(s);
      if (res === '4k') q4k++;
      else if (res === '1080p') q1080++;
      if (isDebridOrDirectStream(s)) debrid++;
      if (extractStreamSeeders(s) > 0) seeded++;
    }
    return {
      all: list.length,
      '4k': q4k,
      '1080p': q1080,
      debrid,
      seeders: seeded
    };
  }

  function streamMatchKey(stream) {
    if (!stream || typeof stream !== 'object') return '';
    const hash = String(stream.infoHash || '').trim().toLowerCase();
    if (hash) {
      const idx = (stream.fileIdx !== undefined && stream.fileIdx !== null && Number(stream.fileIdx) >= 0)
        ? ':' + Number(stream.fileIdx)
        : '';
      return 'ih:' + hash + idx;
    }
    const u = safeHttpUrl(stream.url);
    if (u) return 'url:' + u;
    const yt = String(stream.ytId || '').trim();
    if (yt) return 'yt:' + yt;
    return 'txt:' + String(stream.name || '') + '|' + String(stream.title || '') + '|' + String(stream.filename || '');
  }

  function sanitizeSvgElement(rawSvg) {
    const raw = String(rawSvg || '').trim();
    if (!raw || !raw.includes('<svg')) return null;
    try {
      const parser = new DOMParser();
      const doc = parser.parseFromString(raw, 'image/svg+xml');
      const srcSvg = doc && doc.documentElement;
      if (!srcSvg || srcSvg.tagName.toLowerCase() !== 'svg' || doc.querySelector('parsererror')) {
        return null;
      }
      const allowedTags = new Set(['svg', 'g', 'rect', 'path', 'polygon', 'polyline', 'line', 'circle', 'title']);
      const allowedAttrs = new Set([
        'viewbox', 'width', 'height', 'd', 'x', 'y', 'rx', 'ry', 'cx', 'cy', 'r',
        'x1', 'y1', 'x2', 'y2', 'points', 'fill', 'stroke', 'stroke-width',
        'shape-rendering', 'role', 'aria-label', 'xmlns'
      ]);
      const SVG_NS = 'http://www.w3.org/2000/svg';

      const cloneSafe = node => {
        if (node.nodeType !== 1) return null;
        const tag = node.tagName.toLowerCase();
        if (!allowedTags.has(tag)) return null;
        const el = document.createElementNS(SVG_NS, tag);
        for (const attr of Array.from(node.attributes || [])) {
          const name = attr.name.toLowerCase();
          if (name.startsWith('on') || !allowedAttrs.has(name)) continue;
          const val = String(attr.value || '').trim();
          if (/javascript:|data:/i.test(val)) continue;
          el.setAttribute(name === 'viewbox' ? 'viewBox' : attr.name, val);
        }
        if (tag === 'title') {
          el.textContent = node.textContent || '';
        } else {
          for (const child of Array.from(node.childNodes || [])) {
            const safeChild = cloneSafe(child);
            if (safeChild) el.appendChild(safeChild);
          }
        }
        return el;
      };

      const safeSvg = cloneSafe(srcSvg);
      if (safeSvg) {
        safeSvg.setAttribute('xmlns', SVG_NS);
        safeSvg.classList.add('stremio-qr-svg');
      }
      return safeSvg;
    } catch (_) {
      return null;
    }
  }

  function parsePairingUriPin(rawTarget) {
    const s = String(rawTarget || '').trim();
    if (!s) return '';
    try {
      const normalized = s.replace(/^myplyr-sync:\/\//i, 'http://');
      const u = new URL(normalized);
      const pin = (u.searchParams.get('pin') || '').replace(/\D+/g, '');
      return pin.length === 6 ? pin : '';
    } catch (_) {
      const m = s.match(/[?&]pin=(\d{6})\b/i);
      return m ? m[1] : '';
    }
  }

  function formatDurationShort(sec) {
    const n = Math.max(0, Math.floor(Number(sec) || 0));
    if (!n) return '';
    const h = Math.floor(n / 3600);
    const m = Math.floor((n % 3600) / 60);
    const s = n % 60;
    if (h > 0) return h + ':' + String(m).padStart(2, '0') + ':' + String(s).padStart(2, '0');
    return m + ':' + String(s).padStart(2, '0');
  }

  function formatRelativeTimeAr(ts) {
    const raw = Number(ts || 0);
    if (!isFinite(raw) || raw <= 0) return '';
    const ms = raw < 1e12 ? raw * 1000 : raw;
    const diffSec = Math.max(0, Math.floor((Date.now() - ms) / 1000));
    if (diffSec < 60) return 'الآن';
    if (diffSec < 3600) return 'منذ ' + Math.floor(diffSec / 60) + ' د';
    if (diffSec < 86400) return 'منذ ' + Math.floor(diffSec / 3600) + ' س';
    return 'منذ ' + Math.floor(diffSec / 86400) + ' ي';
  }

  function normalizeImdbBase(rawId) {
    const s = String(rawId || '').trim().toLowerCase();
    if (!s) return '';
    return s.split(':')[0];
  }

  function buildTraktWatchedSets(data) {
    const movies = new Set();
    const episodes = new Set();
    if (!data || typeof data !== 'object') return { movies, episodes };

    const rawMovies = data.watchedMovies;
    if (Array.isArray(rawMovies)) {
      for (const m of rawMovies) {
        if (typeof m === 'string') {
          const base = normalizeImdbBase(m);
          if (base) movies.add(base);
        } else if (m && typeof m === 'object') {
          const base = normalizeImdbBase(m.imdbId || m.imdb || m.id);
          if (base) movies.add(base);
        }
      }
    } else if (rawMovies && typeof rawMovies === 'object') {
      for (const k of Object.keys(rawMovies)) {
        if (rawMovies[k]) {
          const base = normalizeImdbBase(k);
          if (base) movies.add(base);
        }
      }
    }

    const rawEps = data.watchedEpisodes;
    const addEpKey = (showId, s, e) => {
      const base = normalizeImdbBase(showId);
      const sn = Number(s);
      const en = Number(e);
      if (base && isFinite(sn) && isFinite(en) && sn >= 0 && en > 0) {
        episodes.add(base + ':' + sn + ':' + en);
      }
    };
    const parseEpString = str => {
      const parts = String(str || '').trim().toLowerCase().split(':');
      if (parts.length >= 3) {
        addEpKey(parts[0], parts[1], parts[2]);
      }
    };

    if (Array.isArray(rawEps)) {
      for (const item of rawEps) {
        if (typeof item === 'string') {
          parseEpString(item);
        } else if (item && typeof item === 'object') {
          if (item.id && String(item.id).includes(':')) {
            parseEpString(item.id);
          } else {
            addEpKey(item.imdbId || item.showImdbId || item.imdb || item.id, item.season, item.episode || item.number);
          }
        }
      }
    } else if (rawEps && typeof rawEps === 'object') {
      for (const k of Object.keys(rawEps)) {
        const val = rawEps[k];
        if (!val) continue;
        if (k.includes(':')) {
          parseEpString(k);
        } else if (Array.isArray(val)) {
          for (const sub of val) {
            if (typeof sub === 'string') {
              const p = sub.split(':');
              if (p.length >= 2) addEpKey(k, p[0], p[1]);
            } else if (sub && typeof sub === 'object') {
              addEpKey(k, sub.season, sub.episode || sub.number);
            }
          }
        } else if (typeof val === 'object') {
          for (const subKey of Object.keys(val)) {
            if (!val[subKey]) continue;
            const p = subKey.split(':');
            if (p.length >= 2) addEpKey(k, p[0], p[1]);
          }
        }
      }
    }

    return { movies, episodes };
  }

  function isMovieWatchedOnTrakt(imdbId) {
    if (!state.trakt || !state.trakt.connected) return false;
    const base = normalizeImdbBase(imdbId);
    return !!(base && state.trakt.watchedMovieSet && state.trakt.watchedMovieSet.has(base));
  }

  function isEpisodeWatchedOnTrakt(showImdbId, season, episode) {
    if (!state.trakt || !state.trakt.connected) return false;
    const base = normalizeImdbBase(showImdbId);
    const s = Number(season);
    const e = Number(episode);
    if (!base || !isFinite(s) || !isFinite(e)) return false;
    return !!(state.trakt.watchedEpisodeSet && state.trakt.watchedEpisodeSet.has(base + ':' + s + ':' + e));
  }

  async function copyToClipboard(text, successMsg) {
    const val = String(text || '');
    if (!val) return false;
    try {
      if (navigator.clipboard && navigator.clipboard.writeText) {
        await navigator.clipboard.writeText(val);
        if (successMsg) notifyToast(successMsg);
        return true;
      }
    } catch (_) {}
    try {
      const ta = document.createElement('textarea');
      ta.value = val;
      ta.style.cssText = 'position:fixed;opacity:0;pointer-events:none';
      document.body.appendChild(ta);
      ta.select();
      const ok = document.execCommand('copy');
      ta.remove();
      if (ok && successMsg) notifyToast(successMsg);
      return ok;
    } catch (_) {
      return false;
    }
  }

  function classifyStreamBadges(stream) {
    const badges = [];
    const seen = new Set();
    const pushBadge = (label, cls) => {
      const key = label.toLowerCase();
      if (!seen.has(key)) {
        seen.add(key);
        badges.push({ label, cls });
      }
    };

    const text = [
      stream.name,
      stream.title,
      stream.description,
      stream.filename,
      ...(Array.isArray(stream.qualityBadges) ? stream.qualityBadges : [])
    ].filter(Boolean).join(' ');

    const res = extractStreamResolution(stream);
    if (res === '4k') pushBadge('4K', 'q4k');
    else if (res === '1080p') pushBadge('1080p', 'q1080');
    else if (res === '720p') pushBadge('720p', '');
    else if (res === '480p') pushBadge('480p', '');

    if (/\b(dv|dolby[\s.]?vision)\b/i.test(text)) pushBadge('DV', 'qhdr');
    if (/\b(hdr10\+?|hdr)\b/i.test(text)) pushBadge('HDR', 'qhdr');

    const hasUrl = !!safeHttpUrl(stream.url);
    const hasHash = !!(stream.infoHash && String(stream.infoHash).trim());
    const hasYt = !!(stream.ytId && String(stream.ytId).trim());
    const hasExt = !!safeHttpUrl(stream.externalUrl);
    const kind = String(stream.kind || '').toLowerCase();

    if (hasUrl || kind === 'direct' || stream.isDebrid === true) {
      const isDebrid = stream.isDebrid === true || /debrid|\brd\b|\bad\b|\bpb\b|\btb\b|torbox|cached|⚡|\+/i.test(text);
      pushBadge(isDebrid ? '⚡ Debrid / مباشر' : '⚡ بث مباشر', 'direct');
    } else if (hasHash || kind === 'torrent') {
      pushBadge('🧲 P2P تورنت', 'torrent');
    } else if (hasYt || kind === 'youtube') {
      pushBadge('▶ YouTube', 'yt');
    } else if (hasExt || kind === 'external') {
      pushBadge('↗ رابط خارجي', '');
    }

    const seeders = extractStreamSeeders(stream);
    if (seeders > 0) {
      pushBadge('👤 ' + seeders, 'seeders');
    }

    return badges;
  }

  function isExternalOnlyStream(stream) {
    return !!safeHttpUrl(stream && stream.externalUrl) &&
      !safeHttpUrl(stream && stream.url) &&
      !(stream && stream.infoHash && String(stream.infoHash).trim()) &&
      !(stream && stream.ytId && String(stream.ytId).trim());
  }

  /* ---------- Network & Host Helpers ---------- */
  async function postApi(path, body) {
    if (typeof window.api === 'function') {
      return window.api(path, body || {});
    }
    const m = document.cookie.match(/(?:^|; )myplyr_t=([^;]+)/);
    const res = await fetch(path, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-MyPlyr-Token': m ? m[1] : ''
      },
      body: JSON.stringify(body || {})
    });
    return res.json();
  }

  function notifyToast(msg) {
    if (typeof window.toast === 'function') {
      window.toast(msg);
    }
  }

  function notifyHostAddonsChanged() {
    state.discoverLoaded = false;
    state.shelves = [];
    try {
      if (window.MyPlyrStremioHost && typeof window.MyPlyrStremioHost.notifyAddonsChanged === 'function') {
        window.MyPlyrStremioHost.notifyAddonsChanged();
      }
    } catch (_) {}
    try {
      if (window.MyPlyrStremioSubtitles && typeof window.MyPlyrStremioSubtitles.invalidateCache === 'function') {
        window.MyPlyrStremioSubtitles.invalidateCache();
      }
    } catch (_) {}
  }

  /* ---------- Application State ---------- */
  const state = {
    mounted: false,
    root: null,
    modalsMounted: false,
    stateLoaded: false,
    discoverLoaded: false,
    loadingDiscover: false,
    noticeDismissed: false,

    addons: [],
    presets: [],
    library: [],
    continueWatching: [],
    settings: {
      streamingServerUrl: '',
      p2pEnabled: true,
      preferredSubLang: 'ar',
      autoFetchSubs: true,
      accountEmail: '',
      torrentCacheDir: '',
      torrentCacheMaxMb: 2048
    },
    p2pAvailable: false,
    localServerDetected: false,

    trakt: {
      loaded: false,
      connected: false,
      username: '',
      lastSyncAt: 0,
      watchedCount: 0,
      watchedMovies: [],
      watchedEpisodes: [],
      watchedMovieSet: new Set(),
      watchedEpisodeSet: new Set()
    },

    mode: 'discover', // 'discover' | 'movie' | 'series' | 'library' | 'search'
    shelves: [],

    browse: {
      type: 'movie',
      catalogKey: '',
      transportUrl: '',
      catalogId: '',
      catalogName: '',
      genre: '',
      metas: [],
      skip: 0,
      hasMore: false,
      loading: false,
      reqId: 0
    },

    search: {
      query: '',
      filterType: '',
      metas: [],
      loading: false,
      reqId: 0
    },

    libraryFilter: '',

    details: {
      open: false,
      type: 'movie',
      id: '',
      meta: null,
      loadingMeta: false,
      selectedSeason: null,
      selectedEpisode: null,
      desiredSeason: null,
      desiredEpisode: null,
      resumePos: 0,
      streams: [],
      addonErrors: [],
      streamAddonCount: 0,
      completedAddons: 0,
      totalAddons: 0,
      searchDone: false,
      streamFilter: 'all',
      loadingStreams: false,
      metaReqId: 0,
      streamsReqId: 0,
      pollTimer: null
    },

    inPlayerStreams: {
      open: false,
      type: 'movie',
      id: '',
      title: '',
      season: 0,
      episode: 0,
      poster: '',
      activeUrl: '',
      activeInfoHash: '',
      activeStreamName: '',
      streams: [],
      addonErrors: [],
      streamAddonCount: 0,
      completedAddons: 0,
      totalAddons: 0,
      loading: false,
      searchDone: false,
      filter: 'all',
      reqId: 0,
      pollTimer: null,
      switchingKey: ''
    },

    addonsModal: {
      open: false,
      busy: false,
      previewAddon: null,
      previewUrl: '',
      feedback: null, // {kind: 'ok'|'err'|'info', text: ''}
      syncFeedback: null,
      checkingHealth: false,
      healthMap: {},
      healthResults: [],
      disablingDead: false
    },

    settingsModal: {
      open: false,
      busy: false,
      detecting: false,
      detectStatus: null, // {detected, url, text}
      feedback: null,
      cacheInfo: null,
      loadingCache: false,
      clearingCache: false
    },

    lanSyncModal: {
      open: false,
      tab: 'host', // 'host' | 'connect'
      busy: false,
      active: false,
      url: '',
      pin: '',
      pairingUri: '',
      qrSvg: '',
      expiresAt: 0,
      counts: null,
      hostFeedback: null,
      connectFeedback: null,
      connectTarget: '',
      connectPin: '',
      countdownTimer: null
    },

    traktModal: {
      open: false,
      busy: false,
      syncing: false,
      clientId: '',
      clientSecret: '',
      authPending: false,
      deviceCode: '',
      userCode: '',
      verificationUrl: 'https://trakt.tv/activate',
      expiresAt: 0,
      intervalSec: 5,
      pollTimer: null,
      countdownTimer: null,
      feedback: null
    },

    downloadModal: {
      open: false,
      busy: false,
      stream: null,
      context: null,
      mergeArabicSub: true
    }
  };

  let infiniteObserver = null;
  const dom = {};

  function getLibrarySet() {
    const set = new Set();
    for (const item of state.library) {
      if (item && item.id) {
        set.add((item.type || '') + ':' + item.id);
      }
    }
    return set;
  }

  function isInLibrary(type, id) {
    return getLibrarySet().has((type || '') + ':' + (id || ''));
  }

  function countEnabledStreamAddons() {
    return state.addons.filter(a => addonHasResource(a, 'stream')).length;
  }

  function getCatalogsForType(mediaType) {
    const list = [];
    for (const addon of state.addons) {
      if (!addon || addon.enabled === false) continue;
      const cats = Array.isArray(addon.catalogs) ? addon.catalogs : [];
      for (const c of cats) {
        if (!c || c.type !== mediaType) continue;
        if (c.searchRequired) continue;
        const key = (addon.transportUrl || '') + '::' + c.type + '::' + c.id;
        list.push({
          key,
          transportUrl: addon.transportUrl,
          addonId: addon.id,
          addonName: addon.name || addon.id || 'إضافة',
          type: c.type,
          catalogId: c.id,
          name: c.name || c.id || 'الكتالوج',
          genres: Array.isArray(c.genres) ? c.genres : [],
          supportsSkip: c.supportsSkip !== false
        });
      }
    }
    return list;
  }

  /* ---------- DOM Mounting ---------- */
  function ensureModals() {
    if (state.modalsMounted) return;
    state.modalsMounted = true;

    // 1. Details & Stream Picker Modal
    const detailsWrap = document.createElement('div');
    detailsWrap.id = 'stremioDetailsModal';
    detailsWrap.className = 'stremio-modal-backdrop stremio-details-modal';
    detailsWrap.hidden = true;
    detailsWrap.setAttribute('role', 'dialog');
    detailsWrap.setAttribute('aria-modal', 'true');
    detailsWrap.setAttribute('aria-label', 'تفاصيل العمل ومصادر البث');
    detailsWrap.innerHTML = '<div class="stremio-modal-box"><div class="stremio-details-scroll" id="stremioDetailsScroll"></div></div>';
    detailsWrap.addEventListener('click', e => {
      if (e.target === detailsWrap) closeDetailsModal();
    });
    document.body.appendChild(detailsWrap);
    dom.detailsModal = detailsWrap;
    dom.detailsScroll = detailsWrap.querySelector('#stremioDetailsScroll');

    // 2. Addons Manager Modal
    const addonsWrap = document.createElement('div');
    addonsWrap.id = 'stremioAddonsModal';
    addonsWrap.className = 'stremio-modal-backdrop stremio-addons-modal';
    addonsWrap.hidden = true;
    addonsWrap.setAttribute('role', 'dialog');
    addonsWrap.setAttribute('aria-modal', 'true');
    addonsWrap.setAttribute('aria-label', 'إدارة إضافات Stremio');
    addonsWrap.innerHTML =
      '<div class="stremio-modal-box">' +
        '<div class="stremio-modal-head">' +
          '<h2>🧩 إدارة إضافات Stremio</h2>' +
          '<div class="stremio-modal-head-actions">' +
            '<button type="button" class="stremio-head-action-btn" id="stremioHealthCheckBtn">🩺 فحص صحة الإضافات</button>' +
            '<button type="button" class="stremio-modal-close" id="stremioAddonsClose" aria-label="إغلاق">✕</button>' +
          '</div>' +
        '</div>' +
        '<div class="stremio-modal-body" id="stremioAddonsBody"></div>' +
      '</div>';
    addonsWrap.addEventListener('click', e => {
      if (e.target === addonsWrap) closeAddonsModal();
    });
    addonsWrap.querySelector('#stremioAddonsClose').addEventListener('click', closeAddonsModal);
    addonsWrap.querySelector('#stremioHealthCheckBtn').addEventListener('click', () => runAddonsHealthCheck());
    document.body.appendChild(addonsWrap);
    dom.addonsModal = addonsWrap;
    dom.addonsBody = addonsWrap.querySelector('#stremioAddonsBody');
    dom.healthCheckBtn = addonsWrap.querySelector('#stremioHealthCheckBtn');

    // 3. Settings Modal
    const settingsWrap = document.createElement('div');
    settingsWrap.id = 'stremioSettingsModal';
    settingsWrap.className = 'stremio-modal-backdrop stremio-settings-modal';
    settingsWrap.hidden = true;
    settingsWrap.setAttribute('role', 'dialog');
    settingsWrap.setAttribute('aria-modal', 'true');
    settingsWrap.setAttribute('aria-label', 'إعدادات Stremio');
    settingsWrap.innerHTML =
      '<div class="stremio-modal-box">' +
        '<div class="stremio-modal-head">' +
          '<h2>⚙ إعدادات Stremio</h2>' +
          '<button type="button" class="stremio-modal-close" id="stremioSettingsClose" aria-label="إغلاق">✕</button>' +
        '</div>' +
        '<div class="stremio-modal-body" id="stremioSettingsBody"></div>' +
      '</div>';
    settingsWrap.addEventListener('click', e => {
      if (e.target === settingsWrap) closeSettingsModal();
    });
    settingsWrap.querySelector('#stremioSettingsClose').addEventListener('click', closeSettingsModal);
    document.body.appendChild(settingsWrap);
    dom.settingsModal = settingsWrap;
    dom.settingsBody = settingsWrap.querySelector('#stremioSettingsBody');

    // 4. Cross-Device LAN / QR Sync Modal
    const lanSyncWrap = document.createElement('div');
    lanSyncWrap.id = 'stremioLanSyncModal';
    lanSyncWrap.className = 'stremio-modal-backdrop stremio-lansync-modal';
    lanSyncWrap.hidden = true;
    lanSyncWrap.setAttribute('role', 'dialog');
    lanSyncWrap.setAttribute('aria-modal', 'true');
    lanSyncWrap.setAttribute('aria-label', 'مزامنة الأجهزة عبر الشبكة المحلية');
    lanSyncWrap.innerHTML =
      '<div class="stremio-modal-box">' +
        '<div class="stremio-modal-head">' +
          '<h2>📱 مزامنة الأجهزة (PC ↔ جوال)</h2>' +
          '<button type="button" class="stremio-modal-close" id="stremioLanSyncClose" aria-label="إغلاق">✕</button>' +
        '</div>' +
        '<div class="stremio-modal-body" id="stremioLanSyncBody"></div>' +
      '</div>';
    lanSyncWrap.addEventListener('click', e => {
      if (e.target === lanSyncWrap) closeLanSyncModal();
    });
    lanSyncWrap.querySelector('#stremioLanSyncClose').addEventListener('click', closeLanSyncModal);
    document.body.appendChild(lanSyncWrap);
    dom.lanSyncModal = lanSyncWrap;
    dom.lanSyncBody = lanSyncWrap.querySelector('#stremioLanSyncBody');

    // 5. Trakt.tv Sync Modal
    const traktWrap = document.createElement('div');
    traktWrap.id = 'stremioTraktModal';
    traktWrap.className = 'stremio-modal-backdrop stremio-trakt-modal';
    traktWrap.hidden = true;
    traktWrap.setAttribute('role', 'dialog');
    traktWrap.setAttribute('aria-modal', 'true');
    traktWrap.setAttribute('aria-label', 'مزامنة حساب Trakt.tv');
    traktWrap.innerHTML =
      '<div class="stremio-modal-box">' +
        '<div class="stremio-modal-head">' +
          '<h2>📺 مزامنة Trakt.tv</h2>' +
          '<button type="button" class="stremio-modal-close" id="stremioTraktClose" aria-label="إغلاق">✕</button>' +
        '</div>' +
        '<div class="stremio-modal-body" id="stremioTraktBody"></div>' +
      '</div>';
    traktWrap.addEventListener('click', e => {
      if (e.target === traktWrap) closeTraktModal();
    });
    traktWrap.querySelector('#stremioTraktClose').addEventListener('click', closeTraktModal);
    document.body.appendChild(traktWrap);
    dom.traktModal = traktWrap;
    dom.traktBody = traktWrap.querySelector('#stremioTraktBody');

    // 6. Offline Download Confirmation Modal (with Arabic Subtitle Merge option)
    const dlWrap = document.createElement('div');
    dlWrap.id = 'stremioDownloadModal';
    dlWrap.className = 'stremio-modal-backdrop stremio-download-modal';
    dlWrap.hidden = true;
    dlWrap.setAttribute('role', 'dialog');
    dlWrap.setAttribute('aria-modal', 'true');
    dlWrap.setAttribute('aria-label', 'تحميل للعرض بدون إنترنت');
    dlWrap.innerHTML =
      '<div class="stremio-modal-box">' +
        '<div class="stremio-modal-head">' +
          '<h2>⬇️ تحميل للعرض بدون إنترنت</h2>' +
          '<button type="button" class="stremio-modal-close" id="stremioDownloadClose" aria-label="إغلاق">✕</button>' +
        '</div>' +
        '<div class="stremio-modal-body" id="stremioDownloadBody"></div>' +
      '</div>';
    dlWrap.addEventListener('click', e => {
      if (e.target === dlWrap) closeDownloadModal();
    });
    dlWrap.querySelector('#stremioDownloadClose').addEventListener('click', closeDownloadModal);
    document.body.appendChild(dlWrap);
    dom.downloadModal = dlWrap;
    dom.downloadBody = dlWrap.querySelector('#stremioDownloadBody');

    // Global capture-phase Escape handler so closing a Stremio modal/drawer never closes the video player underneath
    document.addEventListener('keydown', e => {
      if (e.key !== 'Escape') return;
      if (state.downloadModal.open) {
        e.preventDefault();
        e.stopImmediatePropagation();
        closeDownloadModal();
      } else if (state.lanSyncModal.open) {
        e.preventDefault();
        e.stopImmediatePropagation();
        closeLanSyncModal();
      } else if (state.traktModal.open) {
        e.preventDefault();
        e.stopImmediatePropagation();
        closeTraktModal();
      } else if (state.settingsModal.open) {
        e.preventDefault();
        e.stopImmediatePropagation();
        closeSettingsModal();
      } else if (state.addonsModal.open) {
        e.preventDefault();
        e.stopImmediatePropagation();
        closeAddonsModal();
      } else if (state.details.open) {
        e.preventDefault();
        e.stopImmediatePropagation();
        closeDetailsModal();
      } else if (state.inPlayerStreams.open) {
        e.preventDefault();
        e.stopImmediatePropagation();
        closeInPlayerStreams();
      }
    }, true);

    // Keep in-player streams drawer mounted inside active Fullscreen root or #playerWrap
    const onFsChange = () => {
      if (state.inPlayerStreams.open) {
        mountInPlayerStreamsDrawer();
      }
    };
    document.addEventListener('fullscreenchange', onFsChange);
    document.addEventListener('webkitfullscreenchange', onFsChange);

    window.addEventListener('myplyr:backup-restored', () => {
      state.stateLoaded = false;
      state.discoverLoaded = false;
      if (state.mounted) {
        loadState().then(() => {
          if (state.mode === 'discover') loadDiscover(true);
          else renderCurrentView();
        });
      }
    });

    window.addEventListener('myplyr:continue-watching-updated', e => {
      const detail = e && e.detail;
      if (detail && Array.isArray(detail.continueWatching)) {
        state.continueWatching = detail.continueWatching;
        if (state.mounted && state.mode === 'discover') renderDiscover();
      } else if (state.mounted) {
        loadState().then(() => {
          if (state.mode === 'discover') renderDiscover();
        });
      }
    });
  }

  function init(rootEl) {
    ensureModals();
    const target = rootEl || document.getElementById('stremioRoot');
    if (!target) return false;
    if (state.mounted && state.root === target && target.querySelector('.stremio-topbar')) {
      return true;
    }

    state.root = target;
    state.mounted = true;

    target.innerHTML =
      '<div class="stremio-topbar">' +
        '<div class="stremio-brand-mark">' +
          '<span class="stremio-brand-dot">🎬</span>' +
          '<span>Stremio</span>' +
        '</div>' +
        '<div class="stremio-search-wrap">' +
          '<span class="stremio-search-icon" aria-hidden="true">🔍</span>' +
          '<input type="search" id="stremioSearchInput" class="stremio-search-input" placeholder="ابحث عن فيلم أو مسلسل في Stremio..." autocomplete="off">' +
          '<button type="button" id="stremioSearchClear" class="stremio-search-clear" title="مسح البحث" hidden>✕</button>' +
          '<button type="button" id="stremioSearchGo" class="stremio-search-submit">بحث</button>' +
        '</div>' +
        '<div class="stremio-mode-tabs" role="tablist" aria-label="أقسام Stremio">' +
          '<button type="button" class="stremio-mode-btn active" data-mode="discover" role="tab" aria-selected="true">✨ اكتشف</button>' +
          '<button type="button" class="stremio-mode-btn" data-mode="movie" role="tab" aria-selected="false">🎬 أفلام</button>' +
          '<button type="button" class="stremio-mode-btn" data-mode="series" role="tab" aria-selected="false">📺 مسلسلات</button>' +
          '<button type="button" class="stremio-mode-btn" data-mode="library" role="tab" aria-selected="false">♥ مكتبتي</button>' +
        '</div>' +
        '<div class="stremio-top-actions">' +
          '<button type="button" id="stremioLanSyncBtn" class="stremio-action-btn compact" title="مزامنة الأجهزة عبر الشبكة المحلية (PC ↔ جوال)">📱 مزامنة الأجهزة</button>' +
          '<button type="button" id="stremioTraktBtn" class="stremio-action-btn compact" title="مزامنة Trakt.tv"><span id="stremioTraktDot" class="stremio-trakt-dot" hidden></span>📺 Trakt</button>' +
          '<button type="button" id="stremioAddonsBtn" class="stremio-action-btn primary">🧩 الإضافات <span id="stremioAddonsBadge" class="stremio-count-badge">0</span></button>' +
          '<button type="button" id="stremioSettingsBtn" class="stremio-action-btn" title="إعدادات Stremio">⚙ الإعدادات</button>' +
        '</div>' +
      '</div>' +
      '<div id="stremioNoticeSlot"></div>' +
      '<div id="stremioContent"></div>';

    dom.searchInput = target.querySelector('#stremioSearchInput');
    dom.searchClear = target.querySelector('#stremioSearchClear');
    dom.searchGo = target.querySelector('#stremioSearchGo');
    dom.lanSyncBtn = target.querySelector('#stremioLanSyncBtn');
    dom.traktBtn = target.querySelector('#stremioTraktBtn');
    dom.traktDot = target.querySelector('#stremioTraktDot');
    dom.addonsBtn = target.querySelector('#stremioAddonsBtn');
    dom.addonsBadge = target.querySelector('#stremioAddonsBadge');
    dom.settingsBtn = target.querySelector('#stremioSettingsBtn');
    dom.noticeSlot = target.querySelector('#stremioNoticeSlot');
    dom.content = target.querySelector('#stremioContent');
    dom.modeButtons = Array.from(target.querySelectorAll('.stremio-mode-btn'));

    dom.modeButtons.forEach(btn => {
      btn.addEventListener('click', () => switchMode(btn.dataset.mode));
    });

    dom.searchInput.addEventListener('input', () => {
      dom.searchClear.hidden = !dom.searchInput.value.trim();
    });
    dom.searchInput.addEventListener('keydown', e => {
      if (e.key === 'Enter') {
        e.preventDefault();
        runSearch(dom.searchInput.value);
      } else if (e.key === 'Escape' && dom.searchInput.value) {
        e.preventDefault();
        e.stopPropagation();
        clearSearch();
      }
    });
    dom.searchClear.addEventListener('click', clearSearch);
    dom.searchGo.addEventListener('click', () => runSearch(dom.searchInput.value));
    if (dom.lanSyncBtn) dom.lanSyncBtn.addEventListener('click', () => openLanSyncModal());
    if (dom.traktBtn) dom.traktBtn.addEventListener('click', () => openTraktModal());
    dom.addonsBtn.addEventListener('click', () => openAddonsModal());
    dom.settingsBtn.addEventListener('click', () => openSettingsModal());

    updateAddonsBadge();
    updateTraktIndicator();
    return true;
  }

  async function onTabActivated() {
    init();
    if (!state.stateLoaded) {
      await loadState();
    } else {
      // Quietly refresh Continue Watching & Trakt watched state on tab revisit
      loadState({ silent: true }).then(() => {
        if (state.mounted && state.mode === 'discover' && !state.loadingDiscover) {
          renderDiscover();
        }
      });
    }
    if (state.mode === 'discover' && !state.discoverLoaded && !state.loadingDiscover) {
      await loadDiscover(false);
    } else {
      renderNotice();
      renderCurrentView();
    }
  }

  /* ---------- State Loading ---------- */
  async function loadState(opts) {
    const silent = !!(opts && opts.silent);
    try {
      const res = await postApi('/api/stremio/state', {});
      if (res && res.ok !== false) {
        applyStatePayload(res);
        state.stateLoaded = true;
      }
      if (!state.trakt.loaded || !silent) {
        loadTraktStatus({ silent: true });
      }
      return res;
    } catch (err) {
      if (!silent) notifyToast('❌ تعذر تحميل حالة Stremio');
      return { ok: false, error: String(err) };
    }
  }

  async function loadTraktStatus(opts) {
    const silent = !!(opts && opts.silent);
    try {
      const res = await postApi('/api/trakt/status', {});
      if (res && res.ok !== false) {
        applyTraktPayload(res);
        state.trakt.loaded = true;
        updateTraktIndicator();
        if (state.mounted && !state.loadingDiscover && state.trakt.connected) {
          renderCurrentView();
          if (state.details.open) renderDetailsModal();
        }
      }
      return res;
    } catch (err) {
      if (!silent) notifyToast('❌ تعذر التحقق من حالة Trakt');
      return { ok: false, error: String(err) };
    }
  }

  function applyTraktPayload(data) {
    if (!data || typeof data !== 'object') return;
    if (typeof data.connected === 'boolean') state.trakt.connected = data.connected;
    if (data.username !== undefined) state.trakt.username = String(data.username || '');
    if (data.clientId && !state.traktModal.clientId) state.traktModal.clientId = String(data.clientId);
    if (data.lastSyncAt !== undefined) state.trakt.lastSyncAt = Number(data.lastSyncAt || 0) || 0;
    if (data.watchedMovies !== undefined) state.trakt.watchedMovies = data.watchedMovies;
    if (data.watchedEpisodes !== undefined) state.trakt.watchedEpisodes = data.watchedEpisodes;
    const sets = buildTraktWatchedSets(state.trakt);
    state.trakt.watchedMovieSet = sets.movies;
    state.trakt.watchedEpisodeSet = sets.episodes;
    if (typeof data.watchedCount === 'number') {
      state.trakt.watchedCount = data.watchedCount;
    } else {
      state.trakt.watchedCount = sets.movies.size + sets.episodes.size;
    }
  }

  function updateTraktIndicator() {
    if (dom.traktDot) {
      dom.traktDot.hidden = !(state.trakt && state.trakt.connected);
    }
    if (dom.traktBtn) {
      dom.traktBtn.title = (state.trakt && state.trakt.connected)
        ? ('Trakt متصل: @' + (state.trakt.username || 'user') + ' (' + (state.trakt.watchedCount || 0) + ' شوهد)')
        : 'مزامنة Trakt.tv';
    }
  }

  function applyStatePayload(data) {
    if (!data || typeof data !== 'object') return;
    if (Array.isArray(data.addons)) state.addons = data.addons;
    if (Array.isArray(data.presets)) state.presets = data.presets;
    if (Array.isArray(data.library)) state.library = data.library;
    if (Array.isArray(data.continueWatching)) state.continueWatching = data.continueWatching;
    if (data.settings && typeof data.settings === 'object') {
      state.settings = Object.assign({}, state.settings, data.settings);
    }
    if (typeof data.p2p_available === 'boolean') state.p2pAvailable = data.p2p_available;
    else if (typeof data.p2pAvailable === 'boolean') state.p2pAvailable = data.p2pAvailable;
    if (typeof data.local_server_detected === 'boolean') state.localServerDetected = data.local_server_detected;
    else if (typeof data.localServerDetected === 'boolean') state.localServerDetected = data.localServerDetected;
    updateAddonsBadge();
    renderNotice();
  }

  function refreshContinueWatching(list) {
    if (Array.isArray(list)) {
      state.continueWatching = list;
      if (state.mounted && state.mode === 'discover') renderDiscover();
      return Promise.resolve(list);
    }
    return loadState({ silent: true }).then(() => {
      if (state.mounted && state.mode === 'discover') renderDiscover();
      return state.continueWatching;
    });
  }

  function updateAddonsBadge() {
    if (!dom.addonsBadge) return;
    const enabledCount = state.addons.filter(a => a && a.enabled !== false).length;
    dom.addonsBadge.textContent = String(enabledCount);
    dom.addonsBadge.title = enabledCount + ' إضافة مفعّلة من ' + state.addons.length;
  }

  function renderNotice() {
    if (!dom.noticeSlot) return;
    if (!state.stateLoaded || state.noticeDismissed || countEnabledStreamAddons() > 0) {
      dom.noticeSlot.innerHTML = '';
      return;
    }
    dom.noticeSlot.innerHTML =
      '<div class="stremio-notice">' +
        '<div class="stremio-notice-text">' +
          '<strong>🎬 جاهز للبث؟</strong> لديك كتالوج Cinemeta والترجمات جاهزة، ولتشغيل الأفلام والمسلسلات أضف إضافة بث (مثل Torrentio أو MediaFusion) أو زامن حسابك في Stremio بنقرة واحدة.' +
        '</div>' +
        '<div style="display:flex;gap:8px;align-items:center">' +
          '<button type="button" class="btn" id="stremioNoticeInstall" style="padding:7px 14px;font-size:12px">🧩 إضافة مصادر البث</button>' +
          '<button type="button" class="btn ghost" id="stremioNoticeHide" style="padding:7px 10px;font-size:12px">إخفاء</button>' +
        '</div>' +
      '</div>';
    const bInst = dom.noticeSlot.querySelector('#stremioNoticeInstall');
    const bHide = dom.noticeSlot.querySelector('#stremioNoticeHide');
    if (bInst) bInst.addEventListener('click', () => openAddonsModal());
    if (bHide) bHide.addEventListener('click', () => {
      state.noticeDismissed = true;
      dom.noticeSlot.innerHTML = '';
    });
  }

  /* ---------- Mode Switching ---------- */
  function setActiveModeButtons(mode) {
    if (!dom.modeButtons) return;
    dom.modeButtons.forEach(btn => {
      const isAct = btn.dataset.mode === mode;
      btn.classList.toggle('active', isAct);
      btn.setAttribute('aria-selected', isAct ? 'true' : 'false');
    });
  }

  function switchMode(mode) {
    state.mode = mode;
    setActiveModeButtons(mode);
    disconnectInfiniteObserver();

    if (mode === 'discover') {
      if (!state.discoverLoaded) loadDiscover(false);
      else renderDiscover();
    } else if (mode === 'movie' || mode === 'series') {
      openBrowseType(mode);
    } else if (mode === 'library') {
      renderLibrary();
    } else if (mode === 'search') {
      renderSearch();
    }
  }

  function renderCurrentView() {
    if (!state.mounted) return;
    setActiveModeButtons(state.mode);
    if (state.mode === 'discover') renderDiscover();
    else if (state.mode === 'movie' || state.mode === 'series') renderBrowse();
    else if (state.mode === 'library') renderLibrary();
    else if (state.mode === 'search') renderSearch();
  }

  /* ---------- Poster Card Builder ---------- */
  function buildPosterCard(meta) {
    const type = String(meta.type || 'movie');
    const id = String(meta.id || '');
    const title = String(meta.name || meta.title || 'بدون عنوان');
    const posterUrl = safeHttpUrl(meta.poster);
    const rating = formatRating(meta);
    const year = formatYear(meta);
    const saved = isInLibrary(type, id);
    const watched = type === 'movie' && isMovieWatchedOnTrakt(id);
    const typeLabel = type === 'series' ? 'مسلسل' : (type === 'movie' ? 'فيلم' : type);

    const card = document.createElement('div');
    card.className = 'stremio-card';
    card.tabIndex = 0;
    card.setAttribute('role', 'button');
    card.setAttribute('aria-label', title);
    card.dataset.stremioType = type;
    card.dataset.stremioId = id;

    const fallbackHtml =
      '<div class="stremio-poster-fallback">' +
        '<span class="stremio-poster-fallback-icon">' + (type === 'series' ? '📺' : '🎬') + '</span>' +
        '<span class="stremio-poster-fallback-txt">' + esc(title) + '</span>' +
      '</div>';

    card.innerHTML =
      '<div class="stremio-poster-wrap">' +
        (posterUrl
          ? '<img class="stremio-poster-img" src="' + esc(posterUrl) + '" alt="' + esc(title) + '" loading="lazy">'
          : fallbackHtml) +
        (rating ? '<span class="stremio-rating-badge">★ ' + esc(rating) + '</span>' : '') +
        (watched ? '<span class="stremio-watched-badge" title="تمت مشاهدته على Trakt">✓ شوهد</span>' : '') +
        '<button type="button" class="stremio-lib-btn' + (saved ? ' saved' : '') + '" title="' + (saved ? 'إزالة من مكتبتي' : 'حفظ في مكتبتي') + '" aria-label="' + (saved ? 'إزالة من مكتبتي' : 'حفظ في مكتبتي') + '">' + (saved ? '♥' : '♡') + '</button>' +
        '<div class="stremio-card-overlay"><span class="stremio-play-glow">▶</span></div>' +
      '</div>' +
      '<div class="stremio-card-info">' +
        '<div class="stremio-card-title" title="' + esc(title) + '">' + esc(title) + '</div>' +
        '<div class="stremio-card-meta">' +
          '<span>' + esc(typeLabel) + '</span>' +
          (year ? '<span class="stremio-year-pill">' + esc(year) + '</span>' : '') +
        '</div>' +
      '</div>';

    const img = card.querySelector('.stremio-poster-img');
    if (img) {
      img.addEventListener('error', () => {
        const wrap = card.querySelector('.stremio-poster-wrap');
        if (wrap && !wrap.querySelector('.stremio-poster-fallback')) {
          img.remove();
          wrap.insertAdjacentHTML('afterbegin', fallbackHtml);
        }
      }, { once: true });
    }

    const libBtn = card.querySelector('.stremio-lib-btn');
    if (libBtn) {
      libBtn.addEventListener('click', async e => {
        e.stopPropagation();
        await toggleLibraryItem(meta);
      });
    }

    card.addEventListener('click', () => openDetails(type, id, meta));
    card.addEventListener('keydown', e => {
      if (e.key === 'Enter' || e.key === ' ') {
        e.preventDefault();
        openDetails(type, id, meta);
      }
    });

    return card;
  }

  function syncLibraryButtonsInDom() {
    const libSet = getLibrarySet();
    document.querySelectorAll('.stremio-card[data-stremio-id]').forEach(card => {
      const key = (card.dataset.stremioType || '') + ':' + (card.dataset.stremioId || '');
      const saved = libSet.has(key);
      const btn = card.querySelector('.stremio-lib-btn');
      if (btn) {
        btn.classList.toggle('saved', saved);
        btn.textContent = saved ? '♥' : '♡';
        btn.title = saved ? 'إزالة من مكتبتي' : 'حفظ في مكتبتي';
      }
    });
    if (state.details.open && state.details.meta) {
      const heroLibBtn = dom.detailsScroll && dom.detailsScroll.querySelector('#stremioHeroLibBtn');
      if (heroLibBtn) {
        const saved = isInLibrary(state.details.type, state.details.id);
        heroLibBtn.textContent = saved ? '♥ محفوظ في مكتبتي' : '♡ حفظ في المكتبة';
        heroLibBtn.classList.toggle('primary', saved);
      }
    }
  }

  async function toggleLibraryItem(meta) {
    if (!meta || !meta.id) return;
    const payload = {
      id: String(meta.id),
      type: String(meta.type || 'movie'),
      name: String(meta.name || meta.title || ''),
      poster: safeHttpUrl(meta.poster),
      background: safeHttpUrl(meta.background),
      releaseInfo: String(meta.releaseInfo || meta.year || ''),
      imdbRating: String(meta.imdbRating || ''),
      description: String(meta.description || '')
    };
    try {
      const res = await postApi('/api/stremio/library/toggle', { item: payload });
      if (res && res.ok !== false) {
        if (Array.isArray(res.library)) state.library = res.library;
        syncLibraryButtonsInDom();
        notifyToast(res.inLibrary ? '♥ تم الحفظ في مكتبة Stremio' : 'تمت الإزالة من مكتبة Stremio');
        if (state.mode === 'library') renderLibrary();
      } else {
        notifyToast('❌ ' + (res && res.error ? res.error : 'تعذر تحديث المكتبة'));
      }
    } catch (_) {
      notifyToast('❌ تعذر تحديث المكتبة');
    }
  }

  /* ---------- Discover Mode ---------- */
  async function loadDiscover(force) {
    if (state.loadingDiscover && !force) return;
    state.loadingDiscover = true;
    renderDiscoverSkeletons();
    try {
      const res = await postApi('/api/stremio/discover', { type: '' });
      state.loadingDiscover = false;
      if (res && res.ok !== false && Array.isArray(res.shelves)) {
        state.shelves = res.shelves;
        state.discoverLoaded = true;
      } else {
        state.shelves = [];
      }
    } catch (_) {
      state.loadingDiscover = false;
      state.shelves = [];
    }
    if (state.mode === 'discover') {
      renderDiscover();
    }
  }

  function renderDiscoverSkeletons() {
    if (!dom.content) return;
    const makeRow = () => {
      let cards = '';
      for (let i = 0; i < 7; i++) {
        cards += '<div class="stremio-skeleton-card" style="flex:0 0 158px;width:158px">' +
          '<div class="stremio-skeleton stremio-skeleton-poster"></div>' +
          '<div class="stremio-skeleton stremio-skeleton-line"></div>' +
        '</div>';
      }
      return '<div class="stremio-shelf">' +
        '<div class="stremio-skeleton" style="width:180px;height:20px"></div>' +
        '<div class="stremio-shelf-track">' + cards + '</div>' +
      '</div>';
    };
    dom.content.innerHTML = '<div class="stremio-shelves">' + makeRow() + makeRow() + '</div>';
  }

  /* ---------- Continue Watching Shelf ---------- */
  async function removeContinueWatchingItem(stremioId) {
    const sid = String(stremioId || '').trim();
    if (!sid) return;
    try {
      const res = await postApi('/api/stremio/continue/remove', { stremioId: sid });
      if (res && res.ok !== false) {
        if (Array.isArray(res.continueWatching)) {
          state.continueWatching = res.continueWatching;
        } else {
          state.continueWatching = (state.continueWatching || []).filter(item => item && item.stremioId !== sid);
        }
        notifyToast('تمت الإزالة من أكمل المشاهدة');
        if (state.mode === 'discover') renderDiscover();
      } else {
        notifyToast('❌ تعذرت الإزالة من أكمل المشاهدة');
      }
    } catch (_) {
      notifyToast('❌ تعذرت الإزالة من أكمل المشاهدة');
    }
  }

  function buildContinueWatchingShelf() {
    const list = Array.isArray(state.continueWatching) ? state.continueWatching.filter(x => x && (x.stremioId || x.imdbId)) : [];
    if (!list.length) return null;

    const sec = document.createElement('section');
    sec.className = 'stremio-shelf stremio-cw-shelf';

    const head = document.createElement('div');
    head.className = 'stremio-shelf-head';
    head.innerHTML =
      '<div class="stremio-shelf-title-wrap">' +
        '<h3 class="stremio-shelf-title">▶ أكمل المشاهدة</h3>' +
        '<span class="stremio-shelf-addon">' + list.length + ' عمل</span>' +
      '</div>' +
      '<div class="stremio-shelf-controls">' +
        '<button type="button" class="stremio-shelf-arrow" data-dir="prev" title="تمرير لليمين" aria-label="تمرير لليمين">›</button>' +
        '<button type="button" class="stremio-shelf-arrow" data-dir="next" title="تمرير لليسار" aria-label="تمرير لليسار">‹</button>' +
      '</div>';

    const track = document.createElement('div');
    track.className = 'stremio-shelf-track stremio-cw-track';
    const frag = document.createDocumentFragment();

    for (const item of list) {
      const type = String(item.type || 'movie');
      const rawStId = String(item.stremioId || item.imdbId || '');
      const baseId = String(item.imdbId || rawStId.split(':')[0] || rawStId);
      const title = String(item.title || item.name || baseId || 'عمل');
      const posterUrl = safeHttpUrl(item.poster);
      const season = Number(item.season || 0) || 0;
      const episode = Number(item.episode || 0) || 0;
      const pos = Number(item.pos || 0) || 0;
      const dur = Number(item.dur || 0) || 0;
      let pct = Number(item.pct);
      if (!isFinite(pct)) {
        pct = dur > 0 ? Math.round((pos / dur) * 100) : 0;
      }
      pct = Math.max(0, Math.min(100, Math.round(pct)));
      const epCode = (type === 'series' && (season > 0 || episode > 0)) ? formatEpCode(season, episode) : '';
      const timeHint = (pos > 0 && dur > 0)
        ? (formatDurationShort(pos) + ' / ' + formatDurationShort(dur))
        : (pct > 0 ? (pct + '%') : '');
      const watched = type === 'movie'
        ? isMovieWatchedOnTrakt(baseId)
        : (season > 0 && episode > 0 && isEpisodeWatchedOnTrakt(baseId, season, episode));

      const card = document.createElement('div');
      card.className = 'stremio-card stremio-cw-card';
      card.tabIndex = 0;
      card.setAttribute('role', 'button');
      card.setAttribute('aria-label', 'استئناف ' + title);

      const fallbackHtml =
        '<div class="stremio-poster-fallback">' +
          '<span class="stremio-poster-fallback-icon">' + (type === 'series' ? '📺' : '🎬') + '</span>' +
          '<span class="stremio-poster-fallback-txt">' + esc(title) + '</span>' +
        '</div>';

      card.innerHTML =
        '<div class="stremio-poster-wrap">' +
          (posterUrl
            ? '<img class="stremio-poster-img" src="' + esc(posterUrl) + '" alt="' + esc(title) + '" loading="lazy">'
            : fallbackHtml) +
          (epCode ? '<span class="stremio-cw-ep-pill">' + esc(epCode) + '</span>' : '') +
          (watched ? '<span class="stremio-watched-badge stremio-watched-cw">✓ شوهد</span>' : '') +
          '<button type="button" class="stremio-cw-remove" title="إزالة من أكمل المشاهدة" aria-label="إزالة من أكمل المشاهدة">✕</button>' +
          '<div class="stremio-card-overlay"><span class="stremio-play-glow">▶</span></div>' +
          '<div class="stremio-cw-progress-wrap">' +
            '<div class="stremio-cw-progress"><div class="stremio-cw-progress-fill" style="width:' + pct + '%"></div></div>' +
          '</div>' +
        '</div>' +
        '<div class="stremio-card-info">' +
          '<div class="stremio-card-title" title="' + esc(title) + '">' + esc(title) + '</div>' +
          '<div class="stremio-card-meta">' +
            '<span>' + esc(pct > 0 ? (pct + '% مكتمل') : (type === 'series' ? 'مسلسل' : 'فيلم')) + '</span>' +
            (timeHint ? '<span class="stremio-year-pill">' + esc(timeHint) + '</span>' : '') +
          '</div>' +
        '</div>';

      const img = card.querySelector('.stremio-poster-img');
      if (img) {
        img.addEventListener('error', () => {
          const wrap = card.querySelector('.stremio-poster-wrap');
          if (wrap && !wrap.querySelector('.stremio-poster-fallback')) {
            img.remove();
            wrap.insertAdjacentHTML('afterbegin', fallbackHtml);
          }
        }, { once: true });
      }

      const remBtn = card.querySelector('.stremio-cw-remove');
      if (remBtn) {
        remBtn.addEventListener('click', e => {
          e.stopPropagation();
          removeContinueWatchingItem(rawStId);
        });
      }

      const openResume = () => {
        openDetails(type, baseId, {
          id: baseId,
          type,
          name: title,
          poster: posterUrl
        }, {
          season: season > 0 ? season : null,
          episode: episode > 0 ? episode : null,
          resumePos: pos > 5 ? pos : 0
        });
      };

      card.addEventListener('click', openResume);
      card.addEventListener('keydown', e => {
        if (e.key === 'Enter' || e.key === ' ') {
          e.preventDefault();
          openResume();
        }
      });

      frag.appendChild(card);
    }

    track.appendChild(frag);
    head.querySelector('[data-dir="prev"]').addEventListener('click', () => {
      track.scrollBy({ left: 520, behavior: 'smooth' });
    });
    head.querySelector('[data-dir="next"]').addEventListener('click', () => {
      track.scrollBy({ left: -520, behavior: 'smooth' });
    });

    sec.appendChild(head);
    sec.appendChild(track);
    return sec;
  }

  function renderDiscover() {
    if (!dom.content) return;
    if (state.loadingDiscover) {
      renderDiscoverSkeletons();
      return;
    }

    const cwShelf = buildContinueWatchingShelf();
    const validShelves = (state.shelves || []).filter(s => s && Array.isArray(s.metas) && s.metas.length > 0);
    if (!validShelves.length && !cwShelf) {
      dom.content.innerHTML =
        '<div class="stremio-empty">' +
          '<div class="stremio-empty-icon">🎬</div>' +
          '<div class="stremio-empty-title">لم تُحمَّل قوائم الاكتشاف بعد</div>' +
          '<div class="stremio-empty-desc">تأكد من اتصالك بالإنترنت أو من تفعيل إضافة كتالوج مثل Cinemeta من إدارة الإضافات.</div>' +
          '<div style="display:flex;gap:10px;margin-top:6px">' +
            '<button type="button" class="btn" id="stremioRetryDiscover">↻ إعادة المحاولة</button>' +
            '<button type="button" class="btn ghost" id="stremioEmptyAddons">🧩 إدارة الإضافات</button>' +
          '</div>' +
        '</div>';
      const rBtn = dom.content.querySelector('#stremioRetryDiscover');
      const aBtn = dom.content.querySelector('#stremioEmptyAddons');
      if (rBtn) rBtn.addEventListener('click', () => loadDiscover(true));
      if (aBtn) aBtn.addEventListener('click', () => openAddonsModal());
      return;
    }

    const wrap = document.createElement('div');
    wrap.className = 'stremio-shelves';

    if (cwShelf) {
      wrap.appendChild(cwShelf);
    }

    if (!validShelves.length) {
      const emptyBox = document.createElement('div');
      emptyBox.className = 'stremio-empty';
      emptyBox.innerHTML =
        '<div class="stremio-empty-icon">🎬</div>' +
        '<div class="stremio-empty-title">لم تُحمَّل قوائم الاكتشاف بعد</div>' +
        '<div class="stremio-empty-desc">تأكد من اتصالك بالإنترنت أو من تفعيل إضافة كتالوج مثل Cinemeta من إدارة الإضافات.</div>' +
        '<div style="display:flex;gap:10px;margin-top:6px">' +
          '<button type="button" class="btn" id="stremioRetryDiscover">↻ إعادة المحاولة</button>' +
          '<button type="button" class="btn ghost" id="stremioEmptyAddons">🧩 إدارة الإضافات</button>' +
        '</div>';
      const rBtn = emptyBox.querySelector('#stremioRetryDiscover');
      const aBtn = emptyBox.querySelector('#stremioEmptyAddons');
      if (rBtn) rBtn.addEventListener('click', () => loadDiscover(true));
      if (aBtn) aBtn.addEventListener('click', () => openAddonsModal());
      wrap.appendChild(emptyBox);
      dom.content.replaceChildren(wrap);
      return;
    }

    for (const shelf of validShelves) {
      const sec = document.createElement('section');
      sec.className = 'stremio-shelf';

      const head = document.createElement('div');
      head.className = 'stremio-shelf-head';
      head.innerHTML =
        '<div class="stremio-shelf-title-wrap">' +
          '<h3 class="stremio-shelf-title">' + esc(shelf.title || shelf.catalogId || 'كتالوج') + '</h3>' +
          (shelf.addonName ? '<span class="stremio-shelf-addon">' + esc(shelf.addonName) + '</span>' : '') +
        '</div>' +
        '<div class="stremio-shelf-controls">' +
          '<button type="button" class="stremio-shelf-arrow" data-dir="prev" title="تمرير لليمين" aria-label="تمرير لليمين">›</button>' +
          '<button type="button" class="stremio-shelf-arrow" data-dir="next" title="تمرير لليسار" aria-label="تمرير لليسار">‹</button>' +
          '<button type="button" class="stremio-see-all">عرض الكل</button>' +
        '</div>';

      const track = document.createElement('div');
      track.className = 'stremio-shelf-track';
      const frag = document.createDocumentFragment();
      for (const meta of shelf.metas) {
        frag.appendChild(buildPosterCard(meta));
      }
      track.appendChild(frag);

      head.querySelector('[data-dir="prev"]').addEventListener('click', () => {
        track.scrollBy({ left: 520, behavior: 'smooth' });
      });
      head.querySelector('[data-dir="next"]').addEventListener('click', () => {
        track.scrollBy({ left: -520, behavior: 'smooth' });
      });
      head.querySelector('.stremio-see-all').addEventListener('click', () => {
        expandShelfToBrowse(shelf);
      });

      sec.appendChild(head);
      sec.appendChild(track);
      wrap.appendChild(sec);
    }

    dom.content.replaceChildren(wrap);
  }

  function expandShelfToBrowse(shelf) {
    const mediaType = shelf.type === 'series' ? 'series' : 'movie';
    state.mode = mediaType;
    setActiveModeButtons(mediaType);
    const key = (shelf.transportUrl || '') + '::' + mediaType + '::' + (shelf.catalogId || '');
    state.browse = {
      type: mediaType,
      catalogKey: key,
      transportUrl: shelf.transportUrl || '',
      catalogId: shelf.catalogId || '',
      catalogName: shelf.title || shelf.catalogId || '',
      genre: '',
      metas: [],
      skip: 0,
      hasMore: false,
      loading: false,
      reqId: state.browse.reqId
    };
    loadBrowseCatalog(true);
  }

  /* ---------- Browse Mode (Movies & Series) ---------- */
  function openBrowseType(mediaType) {
    const catalogs = getCatalogsForType(mediaType);
    const sameType = state.browse.type === mediaType && state.browse.transportUrl && state.browse.catalogId;
    const stillExists = sameType && catalogs.some(c => c.key === state.browse.catalogKey);

    if (!stillExists) {
      const first = catalogs[0];
      state.browse = {
        type: mediaType,
        catalogKey: first ? first.key : '',
        transportUrl: first ? first.transportUrl : '',
        catalogId: first ? first.catalogId : '',
        catalogName: first ? first.name : '',
        genre: '',
        metas: [],
        skip: 0,
        hasMore: false,
        loading: false,
        reqId: state.browse.reqId
      };
      if (first) {
        loadBrowseCatalog(true);
      } else {
        renderBrowse();
      }
    } else if (!state.browse.metas.length && !state.browse.loading) {
      loadBrowseCatalog(true);
    } else {
      renderBrowse();
    }
  }

  async function loadBrowseCatalog(reset) {
    const b = state.browse;
    if (!b.transportUrl || !b.catalogId) {
      renderBrowse();
      return;
    }
    if (b.loading && !reset) return;

    const reqId = ++b.reqId;
    if (reset) {
      b.metas = [];
      b.skip = 0;
      b.hasMore = false;
    }
    b.loading = true;
    renderBrowse();

    try {
      const res = await postApi('/api/stremio/catalog', {
        transportUrl: b.transportUrl,
        type: b.type,
        catalogId: b.catalogId,
        search: '',
        genre: b.genre || '',
        skip: b.skip
      });
      if (reqId !== b.reqId) return;
      b.loading = false;
      const incoming = (res && Array.isArray(res.metas)) ? res.metas : [];
      if (reset) {
        b.metas = incoming;
      } else {
        const seen = new Set(b.metas.map(m => (m.type || '') + ':' + (m.id || '')));
        for (const item of incoming) {
          const k = (item.type || '') + ':' + (item.id || '');
          if (!seen.has(k)) {
            seen.add(k);
            b.metas.push(item);
          }
        }
      }
      b.skip += incoming.length;
      b.hasMore = Boolean(res && res.hasMore && incoming.length > 0);
    } catch (_) {
      if (reqId !== b.reqId) return;
      b.loading = false;
      b.hasMore = false;
    }

    if (state.mode === b.type) {
      renderBrowse();
    }
  }

  function disconnectInfiniteObserver() {
    if (infiniteObserver) {
      try { infiniteObserver.disconnect(); } catch (_) {}
      infiniteObserver = null;
    }
  }

  function renderBrowse() {
    if (!dom.content) return;
    disconnectInfiniteObserver();

    const b = state.browse;
    const catalogs = getCatalogsForType(b.type);
    const activeCat = catalogs.find(c => c.key === b.catalogKey) || catalogs[0] || null;
    const genres = activeCat && Array.isArray(activeCat.genres) ? activeCat.genres : [];
    const heading = b.type === 'series' ? '📺 المسلسلات' : '🎬 الأفلام';

    const wrap = document.createElement('div');
    wrap.style.display = 'flex';
    wrap.style.flexDirection = 'column';
    wrap.style.gap = '14px';

    // Header
    const head = document.createElement('div');
    head.className = 'stremio-browse-header';
    head.innerHTML =
      '<div class="stremio-browse-title">' +
        '<span>' + heading + '</span>' +
        (b.metas.length ? '<span class="stremio-shelf-addon">' + b.metas.length + ' عنصر</span>' : '') +
      '</div>' +
      '<button type="button" class="btn ghost" id="stremioBackDiscover" style="padding:6px 12px;font-size:12px">✨ العودة لاكتشف</button>';
    head.querySelector('#stremioBackDiscover').addEventListener('click', () => switchMode('discover'));
    wrap.appendChild(head);

    if (!catalogs.length) {
      const empty = document.createElement('div');
      empty.className = 'stremio-empty';
      empty.innerHTML =
        '<div class="stremio-empty-icon">📦</div>' +
        '<div class="stremio-empty-title">لا توجد كتالوجات مفعّلة لهذا القسم</div>' +
        '<div class="stremio-empty-desc">فعّل Cinemeta أو ثبّت إضافة كتالوج من إدارة إضافات Stremio.</div>' +
        '<button type="button" class="btn" id="stremioBrowseAddons">🧩 فتح إدارة الإضافات</button>';
      empty.querySelector('#stremioBrowseAddons').addEventListener('click', () => openAddonsModal());
      wrap.appendChild(empty);
      dom.content.replaceChildren(wrap);
      return;
    }

    // Catalog & Genre Chips
    const chipGroup = document.createElement('div');
    chipGroup.className = 'stremio-chip-group';

    const catBar = document.createElement('div');
    catBar.className = 'stremio-chip-bar';
    for (const c of catalogs) {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'stremio-chip' + (activeCat && c.key === activeCat.key ? ' active' : '');
      btn.textContent = c.name + (catalogs.length > 2 ? ' · ' + c.addonName : '');
      btn.addEventListener('click', () => {
        b.catalogKey = c.key;
        b.transportUrl = c.transportUrl;
        b.catalogId = c.catalogId;
        b.catalogName = c.name;
        b.genre = '';
        loadBrowseCatalog(true);
      });
      catBar.appendChild(btn);
    }
    chipGroup.appendChild(catBar);

    if (genres.length) {
      const genreBar = document.createElement('div');
      genreBar.className = 'stremio-chip-bar';
      const allBtn = document.createElement('button');
      allBtn.type = 'button';
      allBtn.className = 'stremio-chip genre' + (!b.genre ? ' active' : '');
      allBtn.textContent = 'كل التصنيفات';
      allBtn.addEventListener('click', () => {
        if (!b.genre) return;
        b.genre = '';
        loadBrowseCatalog(true);
      });
      genreBar.appendChild(allBtn);

      for (const g of genres) {
        const gBtn = document.createElement('button');
        gBtn.type = 'button';
        gBtn.className = 'stremio-chip genre' + (b.genre === g ? ' active' : '');
        gBtn.textContent = g;
        gBtn.addEventListener('click', () => {
          if (b.genre === g) return;
          b.genre = g;
          loadBrowseCatalog(true);
        });
        genreBar.appendChild(gBtn);
      }
      chipGroup.appendChild(genreBar);
    }
    wrap.appendChild(chipGroup);

    // Grid or loading skeletons
    if (b.loading && !b.metas.length) {
      const skGrid = document.createElement('div');
      skGrid.className = 'stremio-grid';
      let skHtml = '';
      for (let i = 0; i < 12; i++) {
        skHtml += '<div class="stremio-skeleton-card"><div class="stremio-skeleton stremio-skeleton-poster"></div><div class="stremio-skeleton stremio-skeleton-line"></div></div>';
      }
      skGrid.innerHTML = skHtml;
      wrap.appendChild(skGrid);
    } else if (!b.metas.length) {
      const empty = document.createElement('div');
      empty.className = 'stremio-empty';
      empty.innerHTML =
        '<div class="stremio-empty-icon">🔍</div>' +
        '<div class="stremio-empty-title">لا توجد نتائج في هذا التصنيف</div>' +
        '<button type="button" class="btn ghost" id="stremioReloadCat">↻ إعادة التحميل</button>';
      empty.querySelector('#stremioReloadCat').addEventListener('click', () => loadBrowseCatalog(true));
      wrap.appendChild(empty);
    } else {
      const grid = document.createElement('div');
      grid.className = 'stremio-grid';
      const frag = document.createDocumentFragment();
      for (const m of b.metas) {
        frag.appendChild(buildPosterCard(m));
      }
      grid.appendChild(frag);
      wrap.appendChild(grid);

      // Pagination & infinite scroll sentinel
      if (b.hasMore || b.loading) {
        const footer = document.createElement('div');
        footer.className = 'stremio-load-more-wrap';
        const moreBtn = document.createElement('button');
        moreBtn.type = 'button';
        moreBtn.className = 'btn ghost';
        moreBtn.textContent = b.loading ? '⏳ جاري تحميل المزيد...' : 'تحميل المزيد ↓';
        moreBtn.disabled = b.loading;
        moreBtn.addEventListener('click', () => loadBrowseCatalog(false));
        footer.appendChild(moreBtn);
        wrap.appendChild(footer);

        if (b.hasMore && !b.loading && typeof IntersectionObserver !== 'undefined') {
          infiniteObserver = new IntersectionObserver(entries => {
            if (entries.some(e => e.isIntersecting) && !b.loading && b.hasMore && state.mode === b.type) {
              loadBrowseCatalog(false);
            }
          }, { rootMargin: '240px' });
          infiniteObserver.observe(footer);
        }
      }
    }

    dom.content.replaceChildren(wrap);
  }

  /* ---------- Search Mode ---------- */
  function clearSearch() {
    if (dom.searchInput) dom.searchInput.value = '';
    if (dom.searchClear) dom.searchClear.hidden = true;
    state.search.query = '';
    if (state.mode === 'search') {
      switchMode('discover');
    }
  }

  async function runSearch(rawQuery) {
    const query = String(rawQuery || '').trim();
    if (!query) {
      clearSearch();
      return;
    }
    if (dom.searchInput) dom.searchInput.value = query;
    if (dom.searchClear) dom.searchClear.hidden = false;

    state.mode = 'search';
    setActiveModeButtons('');
    disconnectInfiniteObserver();

    const reqId = ++state.search.reqId;
    state.search.query = query;
    state.search.filterType = '';
    state.search.loading = true;
    state.search.metas = [];
    renderSearch();

    try {
      const res = await postApi('/api/stremio/search', { query, type: '' });
      if (reqId !== state.search.reqId) return;
      state.search.loading = false;
      state.search.metas = (res && Array.isArray(res.metas)) ? res.metas : [];
    } catch (_) {
      if (reqId !== state.search.reqId) return;
      state.search.loading = false;
      state.search.metas = [];
    }

    if (state.mode === 'search') {
      renderSearch();
    }
  }

  function renderSearch() {
    if (!dom.content) return;
    const s = state.search;
    const wrap = document.createElement('div');
    wrap.style.display = 'flex';
    wrap.style.flexDirection = 'column';
    wrap.style.gap = '14px';

    const head = document.createElement('div');
    head.className = 'stremio-browse-header';
    head.innerHTML =
      '<div class="stremio-browse-title">' +
        '<span>🔍 نتائج البحث: «' + esc(s.query) + '»</span>' +
        (!s.loading ? '<span class="stremio-shelf-addon">' + s.metas.length + ' نتيجة</span>' : '') +
      '</div>' +
      '<button type="button" class="btn ghost" id="stremioSearchBack" style="padding:6px 12px;font-size:12px">✕ إغلاق البحث</button>';
    head.querySelector('#stremioSearchBack').addEventListener('click', clearSearch);
    wrap.appendChild(head);

    if (s.loading) {
      const skGrid = document.createElement('div');
      skGrid.className = 'stremio-grid';
      let sk = '';
      for (let i = 0; i < 10; i++) {
        sk += '<div class="stremio-skeleton-card"><div class="stremio-skeleton stremio-skeleton-poster"></div><div class="stremio-skeleton stremio-skeleton-line"></div></div>';
      }
      skGrid.innerHTML = sk;
      wrap.appendChild(skGrid);
      dom.content.replaceChildren(wrap);
      return;
    }

    const moviesCount = s.metas.filter(m => m.type === 'movie').length;
    const seriesCount = s.metas.filter(m => m.type === 'series').length;
    if (s.metas.length > 0) {
      const filterBar = document.createElement('div');
      filterBar.className = 'stremio-chip-bar';
      const opts = [
        { k: '', lbl: 'الكل (' + s.metas.length + ')' },
        { k: 'movie', lbl: 'أفلام (' + moviesCount + ')' },
        { k: 'series', lbl: 'مسلسلات (' + seriesCount + ')' }
      ];
      for (const o of opts) {
        const b = document.createElement('button');
        b.type = 'button';
        b.className = 'stremio-chip' + (s.filterType === o.k ? ' active' : '');
        b.textContent = o.lbl;
        b.addEventListener('click', () => {
          s.filterType = o.k;
          renderSearch();
        });
        filterBar.appendChild(b);
      }
      wrap.appendChild(filterBar);
    }

    const filtered = s.filterType ? s.metas.filter(m => m.type === s.filterType) : s.metas;
    if (!filtered.length) {
      const empty = document.createElement('div');
      empty.className = 'stremio-empty';
      empty.innerHTML =
        '<div class="stremio-empty-icon">🔎</div>' +
        '<div class="stremio-empty-title">لم نعثر على نتائج مطابقة</div>' +
        '<div class="stremio-empty-desc">جرّب البحث بالاسم الإنجليزي الأصلي للفيلم أو المسلسل (مثال: Breaking Bad أو Interstellar).</div>';
      wrap.appendChild(empty);
    } else {
      const grid = document.createElement('div');
      grid.className = 'stremio-grid';
      const frag = document.createDocumentFragment();
      for (const m of filtered) {
        frag.appendChild(buildPosterCard(m));
      }
      grid.appendChild(frag);
      wrap.appendChild(grid);
    }

    dom.content.replaceChildren(wrap);
  }

  /* ---------- Library Mode ---------- */
  function renderLibrary() {
    if (!dom.content) return;
    disconnectInfiniteObserver();

    const wrap = document.createElement('div');
    wrap.style.display = 'flex';
    wrap.style.flexDirection = 'column';
    wrap.style.gap = '14px';

    const items = state.library || [];
    const moviesCount = items.filter(m => m.type === 'movie').length;
    const seriesCount = items.filter(m => m.type === 'series').length;

    const head = document.createElement('div');
    head.className = 'stremio-browse-header';
    head.innerHTML =
      '<div class="stremio-browse-title">' +
        '<span>♥ مكتبتي في Stremio</span>' +
        '<span class="stremio-shelf-addon">' + items.length + ' عمل</span>' +
      '</div>';
    wrap.appendChild(head);

    if (!items.length) {
      const empty = document.createElement('div');
      empty.className = 'stremio-empty';
      empty.innerHTML =
        '<div class="stremio-empty-icon">♥</div>' +
        '<div class="stremio-empty-title">مكتبتك فارغة حالياً</div>' +
        '<div class="stremio-empty-desc">اضغط على أيقونة ♡ على أي فيلم أو مسلسل لحفظه والوصول إليه بسرعة من هنا.</div>' +
        '<button type="button" class="btn" id="stremioLibExplore">✨ تصفح اكتشف</button>';
      empty.querySelector('#stremioLibExplore').addEventListener('click', () => switchMode('discover'));
      wrap.appendChild(empty);
      dom.content.replaceChildren(wrap);
      return;
    }

    const filterBar = document.createElement('div');
    filterBar.className = 'stremio-chip-bar';
    [
      { k: '', lbl: 'الكل (' + items.length + ')' },
      { k: 'movie', lbl: 'أفلام (' + moviesCount + ')' },
      { k: 'series', lbl: 'مسلسلات (' + seriesCount + ')' }
    ].forEach(o => {
      const b = document.createElement('button');
      b.type = 'button';
      b.className = 'stremio-chip' + (state.libraryFilter === o.k ? ' active' : '');
      b.textContent = o.lbl;
      b.addEventListener('click', () => {
        state.libraryFilter = o.k;
        renderLibrary();
      });
      filterBar.appendChild(b);
    });
    wrap.appendChild(filterBar);

    const filtered = state.libraryFilter ? items.filter(m => m.type === state.libraryFilter) : items;
    const grid = document.createElement('div');
    grid.className = 'stremio-grid';
    const frag = document.createDocumentFragment();
    for (const m of filtered) {
      frag.appendChild(buildPosterCard(m));
    }
    grid.appendChild(frag);
    wrap.appendChild(grid);
    dom.content.replaceChildren(wrap);
  }

  /* ---------- Progressive Stream Search Engine (shared by Details & In-Player Drawer) ---------- */
  async function runProgressiveStreamSearch(opts) {
    const mediaType = String(opts.mediaType || 'movie');
    const contentId = String(opts.contentId || '');
    const isCancelled = typeof opts.isCancelled === 'function' ? opts.isCancelled : () => false;
    const setTimer = typeof opts.setTimer === 'function' ? opts.setTimer : () => {};
    const onProgress = typeof opts.onProgress === 'function' ? opts.onProgress : () => {};

    try {
      const startRes = await postApi('/api/stremio/streams/start', { type: mediaType, id: contentId });
      if (isCancelled()) return;

      if (startRes && startRes.ok !== false && startRes.searchId) {
        const searchId = String(startRes.searchId);
        const initialTotal = Number(startRes.totalAddons || startRes.streamAddonCount || 0);
        const initialAddonCount = typeof startRes.streamAddonCount === 'number'
          ? startRes.streamAddonCount
          : countEnabledStreamAddons();

        onProgress({
          done: initialTotal === 0,
          completedAddons: 0,
          totalAddons: initialTotal,
          streamAddonCount: initialAddonCount,
          streams: Array.isArray(startRes.streams) ? startRes.streams : [],
          addonErrors: Array.isArray(startRes.addonErrors) ? startRes.addonErrors : []
        });

        if (initialTotal === 0) return;

        let pollCount = 0;
        const maxPolls = 100;
        const doPoll = async () => {
          if (isCancelled()) return;
          pollCount++;
          try {
            const pRes = await postApi('/api/stremio/streams/poll', { searchId });
            if (isCancelled()) return;
            if (!pRes || pRes.ok === false) {
              onProgress({ done: true, error: (pRes && pRes.error) || '' });
              return;
            }
            const done = !!pRes.done || pollCount >= maxPolls;
            onProgress({
              done,
              completedAddons: Number(pRes.completedAddons || 0),
              totalAddons: Number(pRes.totalAddons || initialTotal || 0),
              streamAddonCount: typeof pRes.streamAddonCount === 'number' ? pRes.streamAddonCount : initialAddonCount,
              streams: Array.isArray(pRes.streams) ? pRes.streams : [],
              addonErrors: Array.isArray(pRes.addonErrors) ? pRes.addonErrors : []
            });
            if (!done && !isCancelled()) {
              setTimer(setTimeout(doPoll, 350));
            }
          } catch (_) {
            if (isCancelled()) return;
            if (pollCount < 3) {
              setTimer(setTimeout(doPoll, 500));
            } else {
              onProgress({ done: true });
            }
          }
        };

        setTimer(setTimeout(doPoll, 150));
        return;
      }

      // Fallback to single-shot /api/stremio/streams if progressive endpoint returned direct streams or unavailable
      const fallbackRes = (startRes && Array.isArray(startRes.streams))
        ? startRes
        : await postApi('/api/stremio/streams', { type: mediaType, id: contentId });
      if (isCancelled()) return;
      const cnt = typeof (fallbackRes && fallbackRes.streamAddonCount) === 'number'
        ? fallbackRes.streamAddonCount
        : countEnabledStreamAddons();
      onProgress({
        done: true,
        completedAddons: cnt,
        totalAddons: cnt,
        streamAddonCount: cnt,
        streams: (fallbackRes && Array.isArray(fallbackRes.streams)) ? fallbackRes.streams : [],
        addonErrors: (fallbackRes && Array.isArray(fallbackRes.addonErrors)) ? fallbackRes.addonErrors : []
      });
    } catch (_) {
      if (isCancelled()) return;
      onProgress({
        done: true,
        completedAddons: 0,
        totalAddons: countEnabledStreamAddons(),
        streamAddonCount: countEnabledStreamAddons(),
        streams: [],
        addonErrors: []
      });
    }
  }

  function buildStreamFilterBar(streams, activeFilter, onSelect) {
    const counts = computeStreamFilterCounts(streams);
    const bar = document.createElement('div');
    bar.className = 'stremio-stream-filters';
    const items = [
      { key: 'all', label: 'الكل', count: counts.all },
      { key: '4k', label: '4K', count: counts['4k'] },
      { key: '1080p', label: '1080p', count: counts['1080p'] },
      { key: 'debrid', label: '⚡ Debrid / مباشر', count: counts.debrid },
      { key: 'seeders', label: '🧲 الأكثر Seeders', count: counts.seeders }
    ];
    for (const item of items) {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'stremio-chip stremio-sfilter-chip' + (activeFilter === item.key ? ' active' : '');
      btn.dataset.filter = item.key;
      btn.innerHTML = esc(item.label) + (item.count > 0 && item.key !== 'seeders'
        ? ' <span class="stremio-sfilter-cnt">' + item.count + '</span>'
        : (item.key === 'seeders' && item.count > 0 ? ' <span class="stremio-sfilter-cnt">' + item.count + '</span>' : ''));
      btn.addEventListener('click', e => {
        e.stopPropagation();
        onSelect(item.key);
      });
      bar.appendChild(btn);
    }
    return bar;
  }

  function renderScanProgressChipHtml(opts) {
    const loading = !!opts.loading;
    const done = !!opts.done;
    const completed = Math.max(0, Number(opts.completedAddons || 0));
    const total = Math.max(0, Number(opts.totalAddons || opts.streamAddonCount || 0));
    const found = Math.max(0, Number(opts.streamCount || 0));

    if (loading && !done) {
      const ratio = total > 0 ? (completed + ' / ' + total) : '…';
      return '<span class="stremio-scan-chip scanning">' +
        '<span class="stremio-scan-dot"></span>' +
        '⏳ فحص الإضافات: ' + esc(ratio) + ' (' + found + ' مصدر)' +
      '</span>';
    }
    if (done && total > 0) {
      return '<span class="stremio-scan-chip done">✓ ' + total + ' إضافة' + (found > 0 ? (' · ' + found + ' مصدر') : '') + '</span>';
    }
    return '';
  }

  function buildStreamCardElement(stream, opts) {
    const badges = classifyStreamBadges(stream);
    const primaryName = String(stream.name || stream.addonName || 'مصدر بث').trim();
    const secondary = String(stream.title || stream.description || '').trim();
    const sizeStr = formatBytes(stream.videoSize);
    const fileLine = [stream.filename, sizeStr].filter(Boolean).join(' • ');
    const extOnly = isExternalOnlyStream(stream);
    const hasDirectUrl = !!safeHttpUrl(stream.url);
    const isActive = !!(opts && opts.isActive);
    const isSwitching = !!(opts && opts.isSwitching);

    const card = document.createElement('div');
    card.className = 'stremio-stream-card' + (isActive ? ' active' : '') + (isSwitching ? ' switching' : '');
    card.tabIndex = 0;
    card.setAttribute('role', 'button');
    card.setAttribute('aria-label', primaryName);

    const badgesHtml =
      (isActive ? '<span class="stremio-sbadge playing">● قيد التشغيل</span>' : '') +
      badges.map(b => '<span class="stremio-sbadge ' + esc(b.cls) + '">' + esc(b.label) + '</span>').join('') +
      (stream.addonName ? '<span class="stremio-sbadge addon">' + esc(stream.addonName) + '</span>' : '');

    card.innerHTML =
      '<div class="stremio-stream-play">' + (isSwitching ? '⏳' : (extOnly ? '↗' : '▶')) + '</div>' +
      '<div class="stremio-stream-body">' +
        '<div class="stremio-stream-badges">' + badgesHtml + '</div>' +
        '<div class="stremio-stream-name">' + esc(primaryName) + '</div>' +
        (secondary && secondary !== primaryName ? '<div class="stremio-stream-desc">' + esc(secondary) + '</div>' : '') +
        (fileLine ? '<div class="stremio-stream-file">' + esc(fileLine) + '</div>' : '') +
      '</div>' +
      (hasDirectUrl
        ? '<button type="button" class="stremio-stream-dl-btn" title="تحميل للعرض بدون إنترنت (مع خيار دمج الترجمة العربية)" aria-label="تحميل">⬇️ تحميل</button>'
        : '');

    const dlBtn = card.querySelector('.stremio-stream-dl-btn');
    if (dlBtn && opts && typeof opts.onDownload === 'function') {
      dlBtn.addEventListener('click', e => {
        e.stopPropagation();
        e.preventDefault();
        opts.onDownload(stream);
      });
      dlBtn.addEventListener('keydown', e => {
        if (e.key === 'Enter' || e.key === ' ') {
          e.stopPropagation();
        }
      });
    }

    const triggerPlay = () => {
      if (opts && typeof opts.onPlay === 'function') opts.onPlay(stream);
    };
    card.addEventListener('click', triggerPlay);
    card.addEventListener('keydown', e => {
      if (e.key === 'Enter' || e.key === ' ') {
        e.preventDefault();
        triggerPlay();
      }
    });

    return card;
  }

  /* ---------- Details & Stream Picker Modal ---------- */
  async function openDetails(type, id, previewMeta, opts) {
    ensureModals();
    if (!state.stateLoaded) {
      loadState();
    }

    const d = state.details;
    if (d.pollTimer) {
      clearTimeout(d.pollTimer);
      d.pollTimer = null;
    }
    const metaReqId = ++d.metaReqId;
    d.streamsReqId++;
    d.open = true;
    d.type = String(type || 'movie');
    d.id = String(id || '');
    d.meta = previewMeta ? Object.assign({}, previewMeta, { type: d.type, id: d.id }) : { type: d.type, id: d.id, name: d.id };
    d.loadingMeta = true;
    d.selectedSeason = null;
    d.selectedEpisode = null;
    d.desiredSeason = (opts && opts.season !== undefined && opts.season !== null) ? Number(opts.season) : null;
    d.desiredEpisode = (opts && opts.episode !== undefined && opts.episode !== null) ? Number(opts.episode) : null;
    d.resumePos = (opts && Number(opts.resumePos) > 0) ? Number(opts.resumePos) : 0;
    d.streams = [];
    d.addonErrors = [];
    d.streamAddonCount = countEnabledStreamAddons();
    d.completedAddons = 0;
    d.totalAddons = d.streamAddonCount;
    d.searchDone = false;
    d.streamFilter = 'all';
    d.loadingStreams = d.type === 'movie';

    dom.detailsModal.hidden = false;
    renderDetailsModal();

    // For movies, fetch streams in parallel with meta for ultra-fast load!
    if (d.type === 'movie') {
      fetchStreamsForTarget('movie', d.id);
    }

    try {
      const res = await postApi('/api/stremio/meta', { type: d.type, id: d.id });
      if (metaReqId !== d.metaReqId || !d.open) return;
      d.loadingMeta = false;
      if (res && res.ok !== false && res.meta) {
        d.meta = Object.assign({}, d.meta, res.meta);
      }

      if (d.type === 'series') {
        const seasons = extractSeasons(d.meta);
        if (seasons.length) {
          d.selectedSeason = (d.desiredSeason !== null && seasons.includes(d.desiredSeason))
            ? d.desiredSeason
            : pickPreferredSeason(seasons);
          const eps = getEpisodesForSeason(d.meta, d.selectedSeason);
          if (eps.length) {
            const matchedEp = d.desiredEpisode !== null
              ? eps.find(ep => Number(ep.episode || ep.number || 0) === d.desiredEpisode)
              : null;
            d.selectedEpisode = matchedEp || eps[0];
            renderDetailsModal();
            fetchStreamsForEpisode(d.selectedEpisode);
            return;
          }
        }
      }
      renderDetailsModal();
    } catch (_) {
      if (metaReqId !== d.metaReqId || !d.open) return;
      d.loadingMeta = false;
      renderDetailsModal();
    }
  }

  function closeDetailsModal() {
    state.details.open = false;
    state.details.metaReqId++;
    state.details.streamsReqId++;
    if (state.details.pollTimer) {
      clearTimeout(state.details.pollTimer);
      state.details.pollTimer = null;
    }
    if (dom.detailsModal) dom.detailsModal.hidden = true;
  }

  function extractSeasons(meta) {
    if (meta && Array.isArray(meta.seasons) && meta.seasons.length) {
      return Array.from(new Set(meta.seasons.map(n => Number(n)).filter(n => !isNaN(n)))).sort((a, b) => a - b);
    }
    const videos = (meta && Array.isArray(meta.videos)) ? meta.videos : [];
    const set = new Set();
    for (const v of videos) {
      const s = Number(v && v.season);
      if (!isNaN(s)) set.add(s);
    }
    return Array.from(set).sort((a, b) => a - b);
  }

  function pickPreferredSeason(seasons) {
    if (seasons.includes(1)) return 1;
    const positive = seasons.find(s => s > 0);
    return positive !== undefined ? positive : seasons[0];
  }

  function getEpisodesForSeason(meta, season) {
    const videos = (meta && Array.isArray(meta.videos)) ? meta.videos : [];
    return videos
      .filter(v => Number(v && v.season) === Number(season))
      .sort((a, b) => (Number(a.episode || a.number || 0) - Number(b.episode || b.number || 0)));
  }

  function buildEpisodeContentId(metaId, ep) {
    if (ep && ep.id && String(ep.id).includes(':')) return String(ep.id);
    const s = Number(ep && ep.season) || 1;
    const e = Number(ep && (ep.episode || ep.number)) || 1;
    return String(metaId) + ':' + s + ':' + e;
  }

  function fetchStreamsForEpisode(ep) {
    if (!ep) return;
    const contentId = buildEpisodeContentId(state.details.id, ep);
    fetchStreamsForTarget('series', contentId);
  }

  async function fetchStreamsForTarget(mediaType, contentId) {
    const d = state.details;
    if (d.pollTimer) {
      clearTimeout(d.pollTimer);
      d.pollTimer = null;
    }
    const reqId = ++d.streamsReqId;
    d.loadingStreams = true;
    d.searchDone = false;
    d.streams = [];
    d.addonErrors = [];
    d.completedAddons = 0;
    d.totalAddons = countEnabledStreamAddons();
    d.streamAddonCount = d.totalAddons;
    renderStreamsSection();
    updateQuickPlayButton();

    await runProgressiveStreamSearch({
      mediaType,
      contentId,
      isCancelled: () => reqId !== d.streamsReqId || !d.open,
      setTimer: t => { d.pollTimer = t; },
      onProgress: payload => {
        if (reqId !== d.streamsReqId || !d.open) return;
        if (Array.isArray(payload.streams)) d.streams = payload.streams;
        if (Array.isArray(payload.addonErrors)) d.addonErrors = payload.addonErrors;
        if (typeof payload.completedAddons === 'number') d.completedAddons = payload.completedAddons;
        if (typeof payload.totalAddons === 'number') d.totalAddons = payload.totalAddons;
        if (typeof payload.streamAddonCount === 'number') d.streamAddonCount = payload.streamAddonCount;
        if (payload.done) {
          d.loadingStreams = false;
          d.searchDone = true;
          d.pollTimer = null;
        }
        renderStreamsSection();
        updateQuickPlayButton();
      }
    });
  }

  function updateQuickPlayButton() {
    const btn = dom.detailsScroll && dom.detailsScroll.querySelector('#stremioQuickPlayBtn');
    if (!btn) return;
    const first = state.details.streams.find(s => !isExternalOnlyStream(s)) || state.details.streams[0];
    btn.hidden = !first;
    btn.textContent = state.details.resumePos > 5
      ? ('▶ استئناف التشغيل (' + formatDurationShort(state.details.resumePos) + ')')
      : '▶ تشغيل أفضل مصدر';
    btn.onclick = first ? () => handleStreamClick(first) : null;
  }

  function renderDetailsModal() {
    if (!dom.detailsScroll || !state.details.open) return;
    const d = state.details;
    const meta = d.meta || {};
    const title = String(meta.name || meta.title || d.id || 'تفاصيل العمل');
    const bgUrl = safeHttpUrl(meta.background) || safeHttpUrl(meta.poster);
    const posterUrl = safeHttpUrl(meta.poster);
    const year = formatYear(meta);
    const rating = formatRating(meta);
    const runtime = String(meta.runtime || '').trim();
    const genres = normalizeListField(meta.genres);
    const directors = normalizeListField(meta.director);
    const cast = normalizeListField(meta.cast).slice(0, 6);
    const desc = String(meta.description || '').trim();
    const saved = isInLibrary(d.type, d.id);
    const watchedMovie = d.type === 'movie' && isMovieWatchedOnTrakt(d.id);
    const typeLabel = d.type === 'series' ? 'مسلسل' : 'فيلم';

    const heroHtml =
      '<div class="stremio-hero">' +
        (bgUrl ? '<img class="stremio-hero-bg" src="' + esc(bgUrl) + '" alt="">' : '') +
        '<div class="stremio-hero-fade"></div>' +
        '<button type="button" class="stremio-modal-close stremio-hero-close" id="stremioDetailsClose" aria-label="إغلاق">✕</button>' +
        '<div class="stremio-hero-poster">' +
          (posterUrl
            ? '<img src="' + esc(posterUrl) + '" alt="' + esc(title) + '">'
            : '<div class="stremio-poster-fallback"><span class="stremio-poster-fallback-icon">' + (d.type === 'series' ? '📺' : '🎬') + '</span></div>') +
        '</div>' +
        '<div class="stremio-hero-info">' +
          '<h2 class="stremio-hero-title">' + esc(title) + '</h2>' +
          '<div class="stremio-hero-badges">' +
            '<span class="stremio-meta-pill">' + esc(typeLabel) + '</span>' +
            (watchedMovie ? '<span class="stremio-meta-pill watched">✓ شوهد</span>' : '') +
            (year ? '<span class="stremio-meta-pill">' + esc(year) + '</span>' : '') +
            (rating ? '<span class="stremio-meta-pill imdb">★ ' + esc(rating) + ' IMDb</span>' : '') +
            (runtime ? '<span class="stremio-meta-pill">⏱ ' + esc(runtime) + '</span>' : '') +
            genres.slice(0, 5).map(g => '<span class="stremio-meta-pill">' + esc(g) + '</span>').join('') +
          '</div>' +
          (desc ? '<p class="stremio-hero-desc stremio-selectable">' + esc(desc) + '</p>' : (d.loadingMeta ? '<div class="stremio-skeleton" style="height:44px;max-width:520px"></div>' : '')) +
          ((directors.length || cast.length)
            ? '<div class="stremio-hero-credits">' +
                (directors.length ? '<span><strong>الإخراج:</strong> ' + esc(directors.join('، ')) + '</span>' : '') +
                (cast.length ? '<span><strong>بطولة:</strong> ' + esc(cast.join('، ')) + '</span>' : '') +
              '</div>'
            : '') +
          '<div class="stremio-hero-actions">' +
            '<button type="button" class="btn" id="stremioQuickPlayBtn" hidden>▶ تشغيل أفضل مصدر</button>' +
            '<button type="button" class="stremio-action-btn' + (saved ? ' primary' : '') + '" id="stremioHeroLibBtn">' + (saved ? '♥ محفوظ في مكتبتي' : '♡ حفظ في المكتبة') + '</button>' +
            '<button type="button" class="stremio-action-btn" id="stremioHeroAddonsBtn">🧩 الإضافات</button>' +
          '</div>' +
        '</div>' +
      '</div>';

    let bodyHtml = '';
    if (d.type === 'series') {
      const seasons = extractSeasons(meta);
      bodyHtml =
        '<div class="stremio-details-content">' +
          '<div class="stremio-series-split">' +
            '<div class="stremio-panel-box">' +
              '<div class="stremio-panel-head"><h3>📺 المواسم والحلقات</h3>' +
                (seasons.length ? '<span class="stremio-shelf-addon">' + seasons.length + ' موسم</span>' : '') +
              '</div>' +
              '<div class="stremio-season-tabs" id="stremioSeasonTabs"></div>' +
              '<div class="stremio-episodes-list" id="stremioEpisodesList"></div>' +
            '</div>' +
            '<div class="stremio-panel-box" id="stremioStreamsCol">' +
              '<div class="stremio-panel-head">' +
                '<div class="stremio-panel-title-group">' +
                  '<h3 id="stremioStreamsTitle">⚡ مصادر البث</h3>' +
                  '<span id="stremioScanProgressSlot"></span>' +
                '</div>' +
                '<button type="button" class="btn ghost" id="stremioRefreshStreams" style="padding:4px 10px;font-size:11px">↻ تحديث</button>' +
              '</div>' +
              '<div id="stremioStreamsContainer"></div>' +
            '</div>' +
          '</div>' +
        '</div>';
    } else {
      bodyHtml =
        '<div class="stremio-details-content">' +
          '<div class="stremio-panel-box">' +
            '<div class="stremio-panel-head">' +
              '<div class="stremio-panel-title-group">' +
                '<h3 id="stremioStreamsTitle">⚡ مصادر البث المتاحة</h3>' +
                '<span id="stremioScanProgressSlot"></span>' +
              '</div>' +
              '<button type="button" class="btn ghost" id="stremioRefreshStreams" style="padding:4px 10px;font-size:11px">↻ تحديث المصادر</button>' +
            '</div>' +
            '<div id="stremioStreamsContainer"></div>' +
          '</div>' +
        '</div>';
    }

    dom.detailsScroll.innerHTML = heroHtml + bodyHtml;

    const closeBtn = dom.detailsScroll.querySelector('#stremioDetailsClose');
    if (closeBtn) closeBtn.addEventListener('click', closeDetailsModal);

    const libBtn = dom.detailsScroll.querySelector('#stremioHeroLibBtn');
    if (libBtn) libBtn.addEventListener('click', () => toggleLibraryItem(d.meta));

    const addonsBtn = dom.detailsScroll.querySelector('#stremioHeroAddonsBtn');
    if (addonsBtn) addonsBtn.addEventListener('click', () => openAddonsModal());

    const refreshBtn = dom.detailsScroll.querySelector('#stremioRefreshStreams');
    if (refreshBtn) {
      refreshBtn.addEventListener('click', () => {
        if (d.type === 'series' && d.selectedEpisode) {
          fetchStreamsForEpisode(d.selectedEpisode);
        } else if (d.type === 'movie') {
          fetchStreamsForTarget('movie', d.id);
        }
      });
    }

    if (d.type === 'series') {
      renderSeasonsAndEpisodes();
    }
    renderStreamsSection();
    updateQuickPlayButton();
  }

  function renderSeasonsAndEpisodes() {
    const d = state.details;
    const tabsEl = dom.detailsScroll && dom.detailsScroll.querySelector('#stremioSeasonTabs');
    const listEl = dom.detailsScroll && dom.detailsScroll.querySelector('#stremioEpisodesList');
    if (!tabsEl || !listEl) return;

    if (d.loadingMeta && !((d.meta && d.meta.videos && d.meta.videos.length))) {
      tabsEl.innerHTML = '';
      listEl.innerHTML =
        '<div class="stremio-skeleton" style="height:64px"></div>' +
        '<div class="stremio-skeleton" style="height:64px"></div>' +
        '<div class="stremio-skeleton" style="height:64px"></div>';
      return;
    }

    const seasons = extractSeasons(d.meta);
    if (!seasons.length) {
      tabsEl.innerHTML = '';
      listEl.innerHTML = '<div class="stremio-empty" style="padding:24px"><div class="stremio-empty-title">لم تتوفر قائمة حلقات لهذا المسلسل</div></div>';
      return;
    }

    if (d.selectedSeason === null || !seasons.includes(d.selectedSeason)) {
      d.selectedSeason = pickPreferredSeason(seasons);
    }

    tabsEl.replaceChildren();
    for (const s of seasons) {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'stremio-season-btn' + (s === d.selectedSeason ? ' active' : '');
      btn.textContent = s === 0 ? 'حلقات خاصة' : ('الموسم ' + s);
      btn.addEventListener('click', () => {
        if (d.selectedSeason === s) return;
        d.selectedSeason = s;
        d.resumePos = 0;
        const eps = getEpisodesForSeason(d.meta, s);
        d.selectedEpisode = eps[0] || null;
        renderSeasonsAndEpisodes();
        if (d.selectedEpisode) {
          fetchStreamsForEpisode(d.selectedEpisode);
        } else {
          d.streams = [];
          renderStreamsSection();
        }
      });
      tabsEl.appendChild(btn);
    }

    const episodes = getEpisodesForSeason(d.meta, d.selectedSeason);
    const activeEpId = d.selectedEpisode ? buildEpisodeContentId(d.id, d.selectedEpisode) : '';
    const frag = document.createDocumentFragment();

    for (const ep of episodes) {
      const epNum = Number(ep.episode || ep.number || 0);
      const epSeason = Number(ep.season || d.selectedSeason || 1);
      const epCode = formatEpCode(epSeason, epNum);
      const epContentId = buildEpisodeContentId(d.id, ep);
      const epTitle = String(ep.title || ep.name || ('الحلقة ' + epNum));
      const epThumb = safeHttpUrl(ep.thumbnail);
      const epDate = ep.released ? String(ep.released).slice(0, 10) : '';
      const epOverview = String(ep.overview || ep.description || '').trim();
      const epWatched = isEpisodeWatchedOnTrakt(d.id, epSeason, epNum);

      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'stremio-episode-card' + (epContentId === activeEpId ? ' active' : '');
      btn.innerHTML =
        '<div class="stremio-ep-thumb">' +
          (epThumb ? '<img src="' + esc(epThumb) + '" alt="" loading="lazy">' : '<span>' + esc(epCode) + '</span>') +
          '<span class="stremio-ep-code">' + esc(epCode) + '</span>' +
        '</div>' +
        '<div class="stremio-ep-body">' +
          '<div class="stremio-ep-title-row">' +
            '<span class="stremio-ep-title">' + esc(epTitle) + '</span>' +
            (epWatched ? '<span class="stremio-ep-watched">✓ شوهد</span>' : '') +
          '</div>' +
          (epDate ? '<div class="stremio-ep-date">' + esc(epDate) + '</div>' : '') +
          (epOverview ? '<div class="stremio-ep-overview">' + esc(epOverview) + '</div>' : '') +
        '</div>';

      btn.addEventListener('click', () => {
        d.selectedEpisode = ep;
        d.resumePos = 0;
        renderSeasonsAndEpisodes();
        fetchStreamsForEpisode(ep);
      });
      frag.appendChild(btn);
    }

    listEl.replaceChildren(frag);
  }

  function renderStreamsSection() {
    const d = state.details;
    const container = dom.detailsScroll && dom.detailsScroll.querySelector('#stremioStreamsContainer');
    const titleEl = dom.detailsScroll && dom.detailsScroll.querySelector('#stremioStreamsTitle');
    const progressSlot = dom.detailsScroll && dom.detailsScroll.querySelector('#stremioScanProgressSlot');
    if (!container) return;

    const prevListEl = container.querySelector('.stremio-streams-list');
    const prevScrollTop = prevListEl ? prevListEl.scrollTop : 0;

    if (titleEl) {
      if (d.type === 'series' && d.selectedEpisode) {
        const epNum = Number(d.selectedEpisode.episode || d.selectedEpisode.number || 0);
        const epSeason = Number(d.selectedEpisode.season || d.selectedSeason || 1);
        const epCode = formatEpCode(epSeason, epNum);
        const epTitle = String(d.selectedEpisode.title || d.selectedEpisode.name || '');
        titleEl.textContent = '⚡ مصادر ' + epCode + (epTitle ? ' · ' + epTitle : '');
      } else {
        titleEl.textContent = '⚡ مصادر البث' + (d.streams.length ? ' (' + d.streams.length + ')' : '');
      }
    }

    if (progressSlot) {
      progressSlot.innerHTML = renderScanProgressChipHtml({
        loading: d.loadingStreams,
        done: d.searchDone,
        completedAddons: d.completedAddons,
        totalAddons: d.totalAddons,
        streamAddonCount: d.streamAddonCount,
        streamCount: d.streams.length
      });
    }

    if (d.type === 'series' && !d.selectedEpisode && !d.loadingMeta) {
      container.innerHTML = '<div class="stremio-empty" style="padding:26px"><div class="stremio-empty-title">اختر حلقة لعرض مصادر البث</div></div>';
      return;
    }

    if (d.loadingStreams && !d.streams.length) {
      container.innerHTML =
        '<div style="display:flex;flex-direction:column;gap:9px">' +
          '<div class="stremio-skeleton" style="height:68px"></div>' +
          '<div class="stremio-skeleton" style="height:68px"></div>' +
          '<div class="stremio-skeleton" style="height:68px"></div>' +
        '</div>';
      return;
    }

    if (!d.streams.length) {
      if (d.streamAddonCount === 0) {
        container.innerHTML =
          '<div class="stremio-empty" style="padding:28px 16px">' +
            '<div class="stremio-empty-icon">🧩</div>' +
            '<div class="stremio-empty-title">لا توجد إضافات بث مثبّتة حالياً</div>' +
            '<div class="stremio-empty-desc">لتشغيل الأفلام والمسلسلات مباشرة، ثبّت إضافة بث عبر رابطها أو زامن حسابك في Stremio لجلب كل إضافاتك فوراً.</div>' +
            '<button type="button" class="btn" id="stremioInstallStreamAddons">🧩 تثبيت إضافات البث (مثل Torrentio / MediaFusion / مزامنة حسابك)</button>' +
          '</div>';
        const btn = container.querySelector('#stremioInstallStreamAddons');
        if (btn) btn.addEventListener('click', () => openAddonsModal());
      } else {
        container.innerHTML =
          '<div class="stremio-empty" style="padding:26px 16px">' +
            '<div class="stremio-empty-icon">📡</div>' +
            '<div class="stremio-empty-title">لم يتم العثور على مصادر بث لهذا العمل</div>' +
            '<div class="stremio-empty-desc">تم فحص ' + esc(String(d.streamAddonCount)) + ' إضافة بث. جرّب إعادة المحاولة أو إضافة مصدر بث آخر.</div>' +
            '<div style="display:flex;gap:8px;flex-wrap:wrap;justify-content:center">' +
              '<button type="button" class="btn ghost" id="stremioRetryStreams">↻ إعادة الفحص</button>' +
              '<button type="button" class="btn" id="stremioManageStreamsAddons">🧩 إدارة الإضافات</button>' +
            '</div>' +
          '</div>';
        const rBtn = container.querySelector('#stremioRetryStreams');
        const mBtn = container.querySelector('#stremioManageStreamsAddons');
        if (rBtn) rBtn.addEventListener('click', () => {
          if (d.type === 'series' && d.selectedEpisode) fetchStreamsForEpisode(d.selectedEpisode);
          else fetchStreamsForTarget('movie', d.id);
        });
        if (mBtn) mBtn.addEventListener('click', () => openAddonsModal());
      }
      return;
    }

    const frag = document.createDocumentFragment();
    frag.appendChild(buildStreamFilterBar(d.streams, d.streamFilter, nextFilter => {
      d.streamFilter = nextFilter;
      renderStreamsSection();
    }));

    const filtered = filterAndSortStreams(d.streams, d.streamFilter);
    if (!filtered.length) {
      const emptyF = document.createElement('div');
      emptyF.className = 'stremio-empty';
      emptyF.style.padding = '22px 14px';
      emptyF.innerHTML =
        '<div class="stremio-empty-title">لا توجد مصادر تطابق هذا الفلتر</div>' +
        '<button type="button" class="btn ghost" id="stremioResetStreamFilter" style="padding:6px 14px;font-size:12px">عرض جميع المصادر (' + d.streams.length + ')</button>';
      emptyF.querySelector('#stremioResetStreamFilter').addEventListener('click', () => {
        d.streamFilter = 'all';
        renderStreamsSection();
      });
      frag.appendChild(emptyF);
    } else {
      const list = document.createElement('div');
      list.className = 'stremio-streams-list';
      for (const stream of filtered) {
        list.appendChild(buildStreamCardElement(stream, {
          onPlay: s => handleStreamClick(s),
          onDownload: s => openDownloadModal(s, buildPlayPayload(s))
        }));
      }
      frag.appendChild(list);
      requestAnimationFrame(() => {
        if (prevScrollTop > 0) list.scrollTop = prevScrollTop;
      });
    }

    if (d.addonErrors && d.addonErrors.length && d.searchDone) {
      const note = document.createElement('div');
      note.style.cssText = 'font-size:11px;color:var(--dim);margin-top:8px;line-height:1.6';
      note.textContent = 'ملاحظة: تعذّر استجابة ' + d.addonErrors.length + ' إضافة أثناء جلب المصادر.';
      frag.appendChild(note);
    }

    container.replaceChildren(frag);
  }

  function buildPlayPayload(stream, overrideCtx) {
    const d = state.details;
    const ctx = overrideCtx || null;
    const meta = (ctx && ctx.meta) || d.meta || {};
    const mediaType = (ctx && ctx.stremioType) || d.type || 'movie';
    const ep = (!ctx && mediaType === 'series') ? d.selectedEpisode : null;
    const season = ctx
      ? (Number(ctx.season || 0) || 0)
      : (ep ? (Number(ep.season || d.selectedSeason) || 0) : 0);
    const episode = ctx
      ? (Number(ctx.episode || 0) || 0)
      : (ep ? (Number(ep.episode || ep.number) || 0) : 0);
    const contentId = (ctx && ctx.stremioId)
      ? String(ctx.stremioId)
      : (ep ? buildEpisodeContentId(d.id, ep) : d.id);

    let fullTitle = (ctx && ctx.title)
      ? String(ctx.title)
      : String(meta.name || meta.title || d.id || 'Stremio');
    if (!ctx && ep) {
      const epCode = formatEpCode(season, episode);
      const epName = String(ep.title || ep.name || '').trim();
      fullTitle += ' — ' + epCode + (epName ? ' · ' + epName : '');
    }

    const headers = (stream && stream.requestHeaders && typeof stream.requestHeaders === 'object')
      ? stream.requestHeaders
      : ((stream && stream.headers && typeof stream.headers === 'object') ? stream.headers : {});

    const inlineSubs = Array.isArray(stream.inlineSubtitles)
      ? stream.inlineSubtitles
      : (Array.isArray(stream.subtitles) ? stream.subtitles : []);

    const resolution = extractStreamResolution(stream);
    const seeders = extractStreamSeeders(stream);
    const isDebrid = isDebridOrDirectStream(stream);

    return {
      url: safeHttpUrl(stream.url),
      infoHash: String(stream.infoHash || '').trim(),
      fileIdx: typeof stream.fileIdx === 'number' ? stream.fileIdx : -1,
      sources: Array.isArray(stream.sources) ? stream.sources : [],
      ytId: String(stream.ytId || '').trim(),
      externalUrl: safeHttpUrl(stream.externalUrl),
      headers,
      requestHeaders: headers,
      title: fullTitle,
      stremioId: contentId,
      stremioType: mediaType,
      season,
      episode,
      videoHash: String(stream.videoHash || ''),
      videoSize: Number(stream.videoSize || 0) || 0,
      filename: String(stream.filename || ''),
      inlineSubs,
      poster: (ctx && safeHttpUrl(ctx.poster)) || safeHttpUrl(meta.poster),
      streamName: String(stream.name || stream.title || stream.addonName || ''),
      bingeGroup: String(stream.bingeGroup || (stream.behaviorHints && stream.behaviorHints.bingeGroup) || ''),
      addonId: String(stream.addonId || ''),
      addonName: String(stream.addonName || ''),
      resolution,
      seeders,
      isDebrid,
      resumePos: (!ctx && d.resumePos > 5) ? d.resumePos : 0
    };
  }

  function handleStreamClick(stream) {
    if (!stream) return;
    const payload = buildPlayPayload(stream);

    if (isExternalOnlyStream(stream)) {
      const extUrl = safeHttpUrl(stream.externalUrl);
      if (!extUrl) {
        notifyToast('❌ الرابط الخارجي غير صالح');
        return;
      }
      let hostLabel = extUrl;
      try { hostLabel = new URL(extUrl).hostname; } catch (_) {}
      if (!window.confirm('هذا المصدر يفتح عبر رابط خارجي (' + hostLabel + '). هل تريد فتحه في المتصفح؟')) {
        return;
      }
      if (window.MyPlyrStremioHost && typeof window.MyPlyrStremioHost.playStream === 'function') {
        closeDetailsModal();
        window.MyPlyrStremioHost.playStream(payload);
      } else {
        window.open(extUrl, '_blank', 'noopener,noreferrer');
      }
      return;
    }

    if (window.MyPlyrStremioHost && typeof window.MyPlyrStremioHost.playStream === 'function') {
      closeDetailsModal();
      window.MyPlyrStremioHost.playStream(payload);
    } else {
      notifyToast('⚠️ جسر المشغّل غير جاهز بعد');
    }
  }

  /* ---------- In-Player Stream Switcher Drawer ---------- */
  function getPlayerOverlayContainer() {
    const fs = document.fullscreenElement || document.webkitFullscreenElement || null;
    if (fs && !/^(VIDEO|IMG|IFRAME|AUDIO|CANVAS)$/i.test(fs.tagName)) return fs;
    try {
      if (window.MyPlyrStremioHost && typeof window.MyPlyrStremioHost.getPlayerContainer === 'function') {
        const hostEl = window.MyPlyrStremioHost.getPlayerContainer();
        if (hostEl) return hostEl;
      }
    } catch (_) {}
    return document.getElementById('playerWrap') || document.querySelector('#player .vwrap') || document.getElementById('player') || document.body;
  }

  function ensureInPlayerStreamsDom() {
    if (!dom.inPlayerBackdrop) {
      const bd = document.createElement('div');
      bd.id = 'stremioStreamsBackdrop';
      bd.className = 'stremio-streams-backdrop';
      bd.hidden = true;
      bd.addEventListener('click', e => {
        e.stopPropagation();
        closeInPlayerStreams();
      });
      dom.inPlayerBackdrop = bd;
    }
    if (!dom.inPlayerDrawer) {
      const dr = document.createElement('aside');
      dr.id = 'stremioStreamsDrawer';
      dr.className = 'stremio-streams-drawer';
      dr.hidden = true;
      dr.setAttribute('role', 'dialog');
      dr.setAttribute('aria-label', 'تبديل مصدر البث');
      // Prevent clicks inside drawer from toggling video play/pause or fullscreen
      dr.addEventListener('click', e => e.stopPropagation());
      dr.addEventListener('dblclick', e => e.stopPropagation());
      dr.innerHTML =
        '<div class="stremio-streams-drawer-head">' +
          '<div class="stremio-streams-drawer-titles">' +
            '<h3 class="stremio-streams-drawer-title">⚡ مصادر البث</h3>' +
            '<div class="stremio-streams-drawer-sub" id="stremioDrawerSub"></div>' +
          '</div>' +
          '<div class="stremio-streams-drawer-actions">' +
            '<button type="button" class="stremio-sub-icon-btn" id="stremioDrawerRefresh" title="تحديث المصادر" aria-label="تحديث المصادر">↻</button>' +
            '<button type="button" class="stremio-sub-icon-btn" id="stremioDrawerClose" title="إغلاق (Esc)" aria-label="إغلاق">✕</button>' +
          '</div>' +
        '</div>' +
        '<div class="stremio-streams-drawer-meta" id="stremioDrawerProgress"></div>' +
        '<div class="stremio-streams-drawer-filters" id="stremioDrawerFilters"></div>' +
        '<div class="stremio-streams-drawer-body" id="stremioDrawerBody"></div>';

      dr.querySelector('#stremioDrawerClose').addEventListener('click', () => closeInPlayerStreams());
      dr.querySelector('#stremioDrawerRefresh').addEventListener('click', () => {
        const ip = state.inPlayerStreams;
        if (ip.id) fetchInPlayerStreams(ip.type, ip.id);
      });
      dom.inPlayerDrawer = dr;
      dom.drawerSub = dr.querySelector('#stremioDrawerSub');
      dom.drawerProgress = dr.querySelector('#stremioDrawerProgress');
      dom.drawerFilters = dr.querySelector('#stremioDrawerFilters');
      dom.drawerBody = dr.querySelector('#stremioDrawerBody');
    }
  }

  function mountInPlayerStreamsDrawer() {
    ensureInPlayerStreamsDom();
    const host = getPlayerOverlayContainer();
    if (!host) return;
    if (dom.inPlayerBackdrop.parentElement !== host) host.appendChild(dom.inPlayerBackdrop);
    if (dom.inPlayerDrawer.parentElement !== host) host.appendChild(dom.inPlayerDrawer);
  }

  function isStreamActiveInPlayer(stream) {
    const ip = state.inPlayerStreams;
    if (!stream) return false;
    const ih = String(stream.infoHash || '').trim().toLowerCase();
    if (ih && ip.activeInfoHash && ih === ip.activeInfoHash.toLowerCase()) return true;
    const u = safeHttpUrl(stream.url);
    if (u && ip.activeUrl && (u === ip.activeUrl || ip.activeUrl.includes(u))) return true;
    const sName = String(stream.name || stream.title || stream.addonName || '').trim();
    if (sName && ip.activeStreamName && sName === ip.activeStreamName) return true;
    return false;
  }

  function openInPlayerStreams(opts) {
    ensureModals();
    // Close subtitle drawer if open so drawers never collide
    try {
      if (window.MyPlyrStremioSubtitles && typeof window.MyPlyrStremioSubtitles.close === 'function') {
        window.MyPlyrStremioSubtitles.close();
      }
    } catch (_) {}

    let pb = {};
    try {
      if (window.MyPlyrStremioHost && typeof window.MyPlyrStremioHost.getCurrentPlayback === 'function') {
        pb = window.MyPlyrStremioHost.getCurrentPlayback() || {};
      }
    } catch (_) {}

    const src = Object.assign({}, pb, opts || {});
    const stremioId = String(src.stremioId || src.id || '').trim();
    const stremioType = String(src.stremioType || src.type || (stremioId.includes(':') ? 'series' : 'movie')).trim() || 'movie';

    if (!stremioId) {
      notifyToast('لا يوجد عمل Stremio قيد التشغيل لتبديل مصادره');
      return false;
    }

    const ip = state.inPlayerStreams;
    const targetChanged = ip.id !== stremioId || ip.type !== stremioType;
    ip.open = true;
    ip.type = stremioType;
    ip.id = stremioId;
    ip.title = String(src.title || stremioId);
    ip.season = Number(src.season || 0) || 0;
    ip.episode = Number(src.episode || src.ep || 0) || 0;
    ip.poster = safeHttpUrl(src.poster || '');
    ip.activeUrl = String(src.activeUrl || src.orig || src.url || '');
    ip.activeInfoHash = String(src.activeInfoHash || src.infoHash || '');
    ip.activeStreamName = String(src.activeStreamName || src.streamName || '');
    ip.switchingKey = '';

    mountInPlayerStreamsDrawer();
    dom.inPlayerBackdrop.hidden = false;
    dom.inPlayerDrawer.hidden = false;
    requestAnimationFrame(() => {
      if (dom.inPlayerDrawer && state.inPlayerStreams.open) {
        dom.inPlayerDrawer.classList.add('open');
      }
    });

    if (targetChanged || (!ip.streams.length && !ip.loading)) {
      ip.filter = 'all';
      fetchInPlayerStreams(stremioType, stremioId);
    } else {
      renderInPlayerStreamsDrawer();
    }
    return true;
  }

  function closeInPlayerStreams() {
    const ip = state.inPlayerStreams;
    ip.open = false;
    ip.reqId++;
    if (ip.pollTimer) {
      clearTimeout(ip.pollTimer);
      ip.pollTimer = null;
    }
    if (dom.inPlayerDrawer) {
      dom.inPlayerDrawer.classList.remove('open');
      dom.inPlayerDrawer.hidden = true;
    }
    if (dom.inPlayerBackdrop) {
      dom.inPlayerBackdrop.hidden = true;
    }
  }

  function toggleInPlayerStreams(opts) {
    if (state.inPlayerStreams.open) {
      closeInPlayerStreams();
      return false;
    }
    return openInPlayerStreams(opts);
  }

  async function fetchInPlayerStreams(mediaType, contentId) {
    const ip = state.inPlayerStreams;
    if (ip.pollTimer) {
      clearTimeout(ip.pollTimer);
      ip.pollTimer = null;
    }
    const reqId = ++ip.reqId;
    ip.loading = true;
    ip.searchDone = false;
    ip.streams = [];
    ip.addonErrors = [];
    ip.completedAddons = 0;
    ip.totalAddons = countEnabledStreamAddons();
    ip.streamAddonCount = ip.totalAddons;
    renderInPlayerStreamsDrawer();

    await runProgressiveStreamSearch({
      mediaType,
      contentId,
      isCancelled: () => reqId !== ip.reqId || !ip.open,
      setTimer: t => { ip.pollTimer = t; },
      onProgress: payload => {
        if (reqId !== ip.reqId || !ip.open) return;
        if (Array.isArray(payload.streams)) ip.streams = payload.streams;
        if (Array.isArray(payload.addonErrors)) ip.addonErrors = payload.addonErrors;
        if (typeof payload.completedAddons === 'number') ip.completedAddons = payload.completedAddons;
        if (typeof payload.totalAddons === 'number') ip.totalAddons = payload.totalAddons;
        if (typeof payload.streamAddonCount === 'number') ip.streamAddonCount = payload.streamAddonCount;
        if (payload.done) {
          ip.loading = false;
          ip.searchDone = true;
          ip.pollTimer = null;
        }
        renderInPlayerStreamsDrawer();
      }
    });
  }

  function renderInPlayerStreamsDrawer() {
    if (!dom.inPlayerDrawer || !state.inPlayerStreams.open) return;
    const ip = state.inPlayerStreams;
    const prevScroll = dom.drawerBody ? dom.drawerBody.scrollTop : 0;

    if (dom.drawerSub) {
      const epTag = (ip.type === 'series' && (ip.season > 0 || ip.episode > 0))
        ? (formatEpCode(ip.season, ip.episode) + ' · ')
        : '';
      dom.drawerSub.textContent = epTag + (ip.title || ip.id);
    }

    if (dom.drawerProgress) {
      const chipHtml = renderScanProgressChipHtml({
        loading: ip.loading,
        done: ip.searchDone,
        completedAddons: ip.completedAddons,
        totalAddons: ip.totalAddons,
        streamAddonCount: ip.streamAddonCount,
        streamCount: ip.streams.length
      });
      dom.drawerProgress.innerHTML = chipHtml;
      dom.drawerProgress.hidden = !chipHtml;
    }

    if (dom.drawerFilters) {
      if (ip.streams.length > 0) {
        dom.drawerFilters.hidden = false;
        dom.drawerFilters.replaceChildren(buildStreamFilterBar(ip.streams, ip.filter, nextFilter => {
          ip.filter = nextFilter;
          renderInPlayerStreamsDrawer();
        }));
      } else {
        dom.drawerFilters.hidden = true;
        dom.drawerFilters.replaceChildren();
      }
    }

    if (!dom.drawerBody) return;

    if (ip.loading && !ip.streams.length) {
      dom.drawerBody.innerHTML =
        '<div style="display:flex;flex-direction:column;gap:8px;padding:6px 0">' +
          '<div class="stremio-skeleton" style="height:64px"></div>' +
          '<div class="stremio-skeleton" style="height:64px"></div>' +
          '<div class="stremio-skeleton" style="height:64px"></div>' +
        '</div>';
      return;
    }

    if (!ip.streams.length) {
      dom.drawerBody.innerHTML =
        '<div class="stremio-sub-empty">' +
          '<div style="font-size:28px">📡</div>' +
          '<div>لم يتم العثور على مصادر بث إضافية</div>' +
          '<button type="button" class="stremio-sub-tool-btn" id="stremioDrawerRetry">↻ إعادة الفحص</button>' +
        '</div>';
      const rBtn = dom.drawerBody.querySelector('#stremioDrawerRetry');
      if (rBtn) rBtn.addEventListener('click', () => fetchInPlayerStreams(ip.type, ip.id));
      return;
    }

    const filtered = filterAndSortStreams(ip.streams, ip.filter);
    if (!filtered.length) {
      dom.drawerBody.innerHTML =
        '<div class="stremio-sub-empty">' +
          '<div>لا توجد مصادر تطابق هذا الفلتر</div>' +
          '<button type="button" class="stremio-sub-tool-btn" id="stremioDrawerResetF">عرض الكل (' + ip.streams.length + ')</button>' +
        '</div>';
      const fBtn = dom.drawerBody.querySelector('#stremioDrawerResetF');
      if (fBtn) fBtn.addEventListener('click', () => {
        ip.filter = 'all';
        renderInPlayerStreamsDrawer();
      });
      return;
    }

    const ctx = {
      stremioId: ip.id,
      stremioType: ip.type,
      title: ip.title,
      season: ip.season,
      episode: ip.episode,
      poster: ip.poster
    };

    const frag = document.createDocumentFragment();
    for (const stream of filtered) {
      const key = streamMatchKey(stream);
      const isAct = isStreamActiveInPlayer(stream);
      const isSw = !!(ip.switchingKey && ip.switchingKey === key);
      frag.appendChild(buildStreamCardElement(stream, {
        isActive: isAct,
        isSwitching: isSw,
        onPlay: s => handleInPlayerStreamSelect(s, ctx),
        onDownload: s => openDownloadModal(s, buildPlayPayload(s, ctx))
      }));
    }
    dom.drawerBody.replaceChildren(frag);
    if (prevScroll > 0) {
      requestAnimationFrame(() => {
        if (dom.drawerBody) dom.drawerBody.scrollTop = prevScroll;
      });
    }
  }

  async function handleInPlayerStreamSelect(stream, ctx) {
    if (!stream) return;
    if (isExternalOnlyStream(stream)) {
      const extUrl = safeHttpUrl(stream.externalUrl);
      if (extUrl) window.open(extUrl, '_blank', 'noopener,noreferrer');
      return;
    }
    const ip = state.inPlayerStreams;
    const payload = buildPlayPayload(stream, ctx);
    ip.switchingKey = streamMatchKey(stream);
    ip.activeUrl = payload.url || '';
    ip.activeInfoHash = payload.infoHash || '';
    ip.activeStreamName = payload.streamName || '';
    renderInPlayerStreamsDrawer();

    try {
      if (window.MyPlyrStremioHost && typeof window.MyPlyrStremioHost.switchInPlayerStream === 'function') {
        await window.MyPlyrStremioHost.switchInPlayerStream(payload);
        closeInPlayerStreams();
      } else if (window.MyPlyrStremioHost && typeof window.MyPlyrStremioHost.playStream === 'function') {
        await window.MyPlyrStremioHost.playStream(payload);
        closeInPlayerStreams();
      } else {
        notifyToast('⚠️ جسر المشغّل غير جاهز للتبديل');
      }
    } catch (_) {
      ip.switchingKey = '';
      renderInPlayerStreamsDrawer();
      notifyToast('❌ تعذّر التبديل لهذا المصدر');
    }
  }

  /* ---------- Addons Manager Modal ---------- */
  async function openAddonsModal(prefillUrl) {
    ensureModals();
    state.addonsModal.open = true;
    state.addonsModal.previewAddon = null;
    state.addonsModal.previewUrl = '';
    state.addonsModal.feedback = null;
    state.addonsModal.syncFeedback = null;
    dom.addonsModal.hidden = false;

    renderAddonsModal(typeof prefillUrl === 'string' ? prefillUrl : '');
    if (!state.stateLoaded) {
      await loadState();
      if (state.addonsModal.open) {
        renderAddonsModal(typeof prefillUrl === 'string' ? prefillUrl : '');
      }
    }
    const urlInput = dom.addonsBody && dom.addonsBody.querySelector('#stremioAddonUrlInput');
    if (urlInput && prefillUrl) {
      urlInput.focus();
      urlInput.select();
    }
  }

  function closeAddonsModal() {
    state.addonsModal.open = false;
    state.addonsModal.previewAddon = null;
    if (dom.addonsModal) dom.addonsModal.hidden = true;
  }

  function getHealthForAddon(addon) {
    const map = state.addonsModal.healthMap || {};
    if (!addon) return null;
    const norm = normalizeTransportUrl(addon.transportUrl);
    if (norm && map[norm]) return map[norm];
    if (addon.transportUrl && map[addon.transportUrl]) return map[addon.transportUrl];
    if (addon.id && map['id:' + addon.id]) return map['id:' + addon.id];
    return null;
  }

  function formatHealthBadgeHtml(h) {
    if (!h || !h.status) return '';
    const st = String(h.status).toLowerCase();
    const ms = Math.max(0, Math.round(Number(h.latencyMs || 0)));
    const errAttr = h.error ? (' title="' + esc(h.error) + '"') : '';
    if (st === 'ok') {
      return '<span class="stremio-health-pill ok"' + errAttr + '>🟢 سليم ' + ms + 'ms</span>';
    }
    if (st === 'slow') {
      return '<span class="stremio-health-pill slow"' + errAttr + '>🟡 بطيء ' + ms + 'ms</span>';
    }
    if (st === 'deprecated') {
      return '<span class="stremio-health-pill deprecated"' + errAttr + '>🟠 قديمة/متوقفة</span>';
    }
    return '<span class="stremio-health-pill dead"' + errAttr + '>🔴 متوقفة</span>';
  }

  function getDeadEnabledAddonUrls() {
    const urls = [];
    const seen = new Set();
    for (const addon of state.addons) {
      if (!addon || addon.enabled === false) continue;
      const h = getHealthForAddon(addon);
      if (h && (h.status === 'dead' || h.status === 'deprecated')) {
        const u = String(addon.transportUrl || '');
        if (u && !seen.has(u)) {
          seen.add(u);
          urls.push(u);
        }
      }
    }
    return urls;
  }

  function updateHealthCheckHeaderBtn() {
    if (!dom.healthCheckBtn) return;
    const busy = !!(state.addonsModal.checkingHealth || state.addonsModal.busy || state.addonsModal.disablingDead);
    dom.healthCheckBtn.disabled = busy;
    dom.healthCheckBtn.textContent = state.addonsModal.checkingHealth
      ? '⏳ جاري الفحص...'
      : '🩺 فحص صحة الإضافات';
  }

  async function runAddonsHealthCheck() {
    const am = state.addonsModal;
    if (am.checkingHealth) return;
    am.checkingHealth = true;
    am.feedback = { kind: 'info', text: '⏳ جاري فحص استجابة جميع الإضافات...' };
    updateHealthCheckHeaderBtn();
    renderAddonsModal();

    try {
      const res = await postApi('/api/stremio/addons/health', {});
      am.checkingHealth = false;
      if (res && res.ok !== false && Array.isArray(res.results)) {
        const map = {};
        for (const r of res.results) {
          if (!r) continue;
          const norm = normalizeTransportUrl(r.transportUrl);
          if (norm) map[norm] = r;
          if (r.transportUrl) map[r.transportUrl] = r;
          if (r.id) map['id:' + r.id] = r;
        }
        am.healthMap = map;
        am.healthResults = res.results;
        const okCnt = res.results.filter(r => r.status === 'ok').length;
        const slowCnt = res.results.filter(r => r.status === 'slow').length;
        const deadCnt = res.results.filter(r => r.status === 'dead' || r.status === 'deprecated').length;
        am.feedback = {
          kind: deadCnt > 0 ? 'err' : 'ok',
          text: '🩺 اكتمل الفحص: 🟢 ' + okCnt + ' سليمة' +
            (slowCnt ? (' · 🟡 ' + slowCnt + ' بطيئة') : '') +
            (deadCnt ? (' · 🔴 ' + deadCnt + ' متوقفة/قديمة') : ' — جميع الإضافات تعمل بشكل ممتاز!')
        };
      } else {
        am.feedback = { kind: 'err', text: '❌ ' + ((res && res.error) || 'تعذّر فحص صحة الإضافات') };
      }
    } catch (_) {
      am.checkingHealth = false;
      am.feedback = { kind: 'err', text: '❌ تعذّر الاتصال بالخادم لفحص الإضافات' };
    }
    updateHealthCheckHeaderBtn();
    renderAddonsModal();
  }

  async function disableDeadAddons() {
    const am = state.addonsModal;
    const urls = getDeadEnabledAddonUrls();
    if (!urls.length || am.disablingDead) return;
    am.disablingDead = true;
    updateHealthCheckHeaderBtn();
    renderAddonsModal();

    try {
      const res = await postApi('/api/stremio/addons/disable_dead', { urls });
      am.disablingDead = false;
      if (res && res.ok !== false) {
        if (Array.isArray(res.addons)) state.addons = res.addons;
        const count = Number(res.disabledCount != null ? res.disabledCount : urls.length);
        am.feedback = { kind: 'ok', text: '🧹 تم تعطيل ' + count + ' إضافة متوقفة بنجاح — تحميل المصادر أصبح أسرع الآن!' };
        updateAddonsBadge();
        renderNotice();
        notifyHostAddonsChanged();
        notifyToast('🧹 تم تعطيل ' + count + ' إضافة متوقفة');
        refreshOpenViewsAfterAddonChange();
      } else {
        am.feedback = { kind: 'err', text: '❌ ' + ((res && res.error) || 'تعذّر تعطيل الإضافات المتوقفة') };
      }
    } catch (_) {
      am.disablingDead = false;
      am.feedback = { kind: 'err', text: '❌ تعذّر الاتصال بالخادم لتعطيل الإضافات' };
    }
    updateHealthCheckHeaderBtn();
    renderAddonsModal();
  }

  function renderAddonsModal(prefillUrl) {
    if (!dom.addonsBody || !state.addonsModal.open) return;
    const am = state.addonsModal;
    updateHealthCheckHeaderBtn();
    const prevInputEl = dom.addonsBody.querySelector('#stremioAddonUrlInput');
    const currentUrlVal = prefillUrl !== undefined && prefillUrl !== ''
      ? prefillUrl
      : (prevInputEl ? prevInputEl.value : '');
    const prevEmailEl = dom.addonsBody.querySelector('#stremioSyncEmail');
    const prevSyncOpen = !!(dom.addonsBody.querySelector('#stremioSyncDetails') && dom.addonsBody.querySelector('#stremioSyncDetails').open);

    const installedSet = new Set(state.addons.map(a => normalizeTransportUrl(a.transportUrl)));
    const accountEmail = (prevEmailEl && prevEmailEl.value.trim())
      ? prevEmailEl.value.trim()
      : String((state.settings && state.settings.accountEmail) || '').trim();

    let previewHtml = '';
    if (am.previewAddon) {
      const p = am.previewAddon;
      const pLogo = safeHttpUrl(p.logo);
      const pCaps = getAddonCapabilities(p);
      previewHtml =
        '<div class="stremio-preview-card">' +
          '<div style="display:flex;align-items:center;gap:11px;min-width:0;flex:1">' +
            '<div class="stremio-addon-logo">' + (pLogo ? '<img src="' + esc(pLogo) + '" alt="">' : '🧩') + '</div>' +
            '<div style="min-width:0">' +
              '<div class="stremio-addon-name-row">' +
                '<span class="stremio-addon-name">' + esc(p.name || p.id || 'إضافة') + '</span>' +
                (p.version ? '<span class="stremio-addon-ver">v' + esc(p.version) + '</span>' : '') +
              '</div>' +
              (p.description ? '<div class="stremio-addon-desc">' + esc(p.description) + '</div>' : '') +
              '<div class="stremio-cap-row">' +
                pCaps.map(c => '<span class="stremio-cap-pill ' + esc(c.key) + '">' + esc(c.label) + '</span>').join('') +
              '</div>' +
            '</div>' +
          '</div>' +
          '<button type="button" class="btn" id="stremioConfirmPreviewInstall"' + (am.busy ? ' disabled' : '') + '>✓ تأكيد التثبيت</button>' +
        '</div>';
    }

    const fbHtml = am.feedback
      ? '<div class="stremio-feedback ' + esc(am.feedback.kind) + '">' + esc(am.feedback.text) + '</div>'
      : '';

    const syncFbHtml = am.syncFeedback
      ? '<div class="stremio-feedback ' + esc(am.syncFeedback.kind) + '">' + esc(am.syncFeedback.text) + '</div>'
      : '';

    const deadEnabledUrls = getDeadEnabledAddonUrls();
    const deadBannerHtml = deadEnabledUrls.length > 0
      ? '<div class="stremio-dead-banner">' +
          '<div class="stremio-dead-banner-txt">' +
            '<strong>⚠️ تم اكتشاف ' + deadEnabledUrls.length + ' إضافة متوقفة أو قديمة</strong>' +
            '<span>تعطيلها يمنع التأخير عند جلب مصادر البث والترجمات.</span>' +
          '</div>' +
          '<button type="button" class="stremio-disable-dead-btn" id="stremioDisableDeadBtn"' + (am.disablingDead ? ' disabled' : '') + '>' +
            (am.disablingDead ? '⏳ جاري التعطيل...' : ('🧹 تعطيل الإضافات المتوقفة (' + deadEnabledUrls.length + ')')) +
          '</button>' +
        '</div>'
      : '';

    const installedHtml = state.addons.length
      ? state.addons.map((addon, idx) => {
          const logoUrl = safeHttpUrl(addon.logo);
          const caps = getAddonCapabilities(addon);
          const enabled = addon.enabled !== false;
          const health = getHealthForAddon(addon);
          const healthHtml = formatHealthBadgeHtml(health);
          return '<div class="stremio-addon-item' + (enabled ? '' : ' disabled') + '" data-idx="' + idx + '">' +
            '<div class="stremio-addon-logo">' + (logoUrl ? '<img src="' + esc(logoUrl) + '" alt="" loading="lazy">' : '🧩') + '</div>' +
            '<div class="stremio-addon-info">' +
              '<div class="stremio-addon-name-row">' +
                '<span class="stremio-addon-name">' + esc(addon.name || addon.id || 'إضافة') + '</span>' +
                (addon.version ? '<span class="stremio-addon-ver">v' + esc(addon.version) + '</span>' : '') +
                (!enabled ? '<span class="stremio-addon-ver" style="color:var(--err)">معطّلة</span>' : '') +
                healthHtml +
              '</div>' +
              (addon.description ? '<div class="stremio-addon-desc">' + esc(addon.description) + '</div>' : '') +
              '<div class="stremio-cap-row">' +
                caps.map(c => '<span class="stremio-cap-pill ' + esc(c.key) + '">' + esc(c.label) + '</span>').join('') +
              '</div>' +
              '<div class="stremio-addon-url stremio-selectable" title="' + esc(addon.transportUrl || '') + '">' + esc(addon.transportUrl || '') + '</div>' +
            '</div>' +
            '<div class="stremio-addon-controls">' +
              '<label class="stremio-switch" title="' + (enabled ? 'تعطيل الإضافة' : 'تفعيل الإضافة') + '">' +
                '<input type="checkbox" class="stremio-addon-toggle"' + (enabled ? ' checked' : '') + (am.busy ? ' disabled' : '') + '>' +
                '<span class="stremio-switch-track"></span>' +
              '</label>' +
              '<button type="button" class="stremio-mini-btn stremio-addon-up" title="رفع الأولوية" aria-label="رفع الأولوية"' + (idx === 0 || am.busy ? ' disabled' : '') + '>▲</button>' +
              '<button type="button" class="stremio-mini-btn stremio-addon-down" title="خفض الأولوية" aria-label="خفض الأولوية"' + (idx === state.addons.length - 1 || am.busy ? ' disabled' : '') + '>▼</button>' +
              '<button type="button" class="stremio-mini-btn danger stremio-addon-del" title="حذف الإضافة" aria-label="حذف الإضافة"' + (am.busy ? ' disabled' : '') + '>🗑</button>' +
            '</div>' +
          '</div>';
        }).join('')
      : '<div class="stremio-empty" style="padding:22px"><div class="stremio-empty-title">لا توجد إضافات مثبّتة</div></div>';

    const presetsHtml = (state.presets || []).map((preset, idx) => {
      const mUrl = preset.manifestUrl || preset.url || preset.transportUrl || '';
      const isInstalled = installedSet.has(normalizeTransportUrl(mUrl));
      return '<div class="stremio-preset-card">' +
        '<div>' +
          '<div class="stremio-preset-head">' +
            '<span class="stremio-preset-name">' + esc(preset.name || 'إضافة') + '</span>' +
            (preset.category ? '<span class="stremio-cap-pill">' + esc(preset.category) + '</span>' : '') +
          '</div>' +
          (preset.description ? '<div class="stremio-preset-desc" style="margin-top:6px">' + esc(preset.description) + '</div>' : '') +
        '</div>' +
        '<div style="display:flex;justify-content:flex-end">' +
          (isInstalled
            ? '<span class="stremio-installed-pill">مثبّت ✓</span>'
            : '<button type="button" class="btn stremio-preset-install" data-preset-idx="' + idx + '" style="padding:6px 14px;font-size:12px"' + (am.busy ? ' disabled' : '') + '>➕ تثبيت</button>') +
        '</div>' +
      '</div>';
    }).join('');

    dom.addonsBody.innerHTML =
      // Section 1: Install by URL
      '<div class="stremio-section-card">' +
        '<div class="stremio-section-title"><span>🔗 تثبيت إضافة عبر الرابط</span></div>' +
        '<div class="stremio-input-row">' +
          '<input type="text" dir="ltr" id="stremioAddonUrlInput" class="stremio-input" placeholder="https://.../manifest.json أو stremio://..." value="' + esc(currentUrlVal) + '">' +
          '<button type="button" class="btn ghost" id="stremioPasteUrlBtn" style="padding:8px 12px;font-size:12px">📋 لصق</button>' +
          '<button type="button" class="btn ghost" id="stremioPreviewUrlBtn" style="padding:8px 12px;font-size:12px"' + (am.busy ? ' disabled' : '') + '>👁 معاينة</button>' +
          '<button type="button" class="btn" id="stremioInstallUrlBtn" style="padding:8px 16px;font-size:12px"' + (am.busy ? ' disabled' : '') + '>➕ تثبيت</button>' +
        '</div>' +
        previewHtml +
        fbHtml +
      '</div>' +

      // Section 2: Account Sync
      '<div class="stremio-section-card">' +
        '<details class="stremio-sync-details" id="stremioSyncDetails"' + ((am.syncFeedback || prevSyncOpen) ? ' open' : '') + '>' +
          '<summary>' +
            '<span>🔄 مزامنة حساب Stremio (استيراد كل إضافاتك بنقرة واحدة)</span>' +
            '<span class="stremio-shelf-addon">' + (accountEmail ? ('✓ ' + esc(accountEmail)) : 'Torrentio · Debrid · Subtitles') + '</span>' +
          '</summary>' +
          '<div class="stremio-sync-form">' +
            '<div style="font-size:12px;color:var(--dim);line-height:1.7">أدخل بريدك وكلمة مرور حساب Stremio لاستيراد جميع إضافاتك فوراً (لا يتم حفظ كلمة المرور على جهازك أبداً).</div>' +
            '<div class="stremio-field-grid">' +
              '<div class="stremio-field">' +
                '<label for="stremioSyncEmail">البريد الإلكتروني</label>' +
                '<input type="email" dir="ltr" id="stremioSyncEmail" class="stremio-input" placeholder="name@example.com" value="' + esc(accountEmail) + '">' +
              '</div>' +
              '<div class="stremio-field">' +
                '<label for="stremioSyncPass">كلمة المرور</label>' +
                '<input type="password" dir="ltr" id="stremioSyncPass" class="stremio-input" placeholder="••••••••">' +
              '</div>' +
            '</div>' +
            '<div style="display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;gap:10px">' +
              '<label style="display:inline-flex;align-items:center;gap:7px;font-size:12px;color:var(--dim);cursor:pointer">' +
                '<input type="checkbox" id="stremioSyncMerge" checked style="accent-color:var(--accent)"> دمج مع الإضافات المثبّتة حالياً' +
              '</label>' +
              '<button type="button" class="btn" id="stremioSyncSubmitBtn"' + (am.busy ? ' disabled' : '') + '>🔄 مزامنة الإضافات الآن</button>' +
            '</div>' +
            syncFbHtml +
          '</div>' +
        '</details>' +
      '</div>' +

      // Section 3: Installed Addons
      '<div class="stremio-section-card">' +
        '<div class="stremio-section-title">' +
          '<span>📦 الإضافات المثبّتة (' + state.addons.length + ')</span>' +
          '<span style="font-size:11px;color:var(--dim);font-weight:500">الأولوية من الأعلى للأسفل (تحدد ترتيب البث والترجمات)</span>' +
        '</div>' +
        deadBannerHtml +
        '<div class="stremio-addon-list" id="stremioInstalledList">' + installedHtml + '</div>' +
      '</div>' +

      // Section 4: Curated Presets
      (state.presets && state.presets.length
        ? '<div class="stremio-section-card">' +
            '<div class="stremio-section-title"><span>✨ إضافات مقترحة</span></div>' +
            '<div class="stremio-presets-grid">' + presetsHtml + '</div>' +
          '</div>'
        : '');

    const disableDeadBtn = dom.addonsBody.querySelector('#stremioDisableDeadBtn');
    if (disableDeadBtn) {
      disableDeadBtn.addEventListener('click', () => disableDeadAddons());
    }

    // Wire Install by URL handlers
    const urlInput = dom.addonsBody.querySelector('#stremioAddonUrlInput');
    const pasteBtn = dom.addonsBody.querySelector('#stremioPasteUrlBtn');
    const previewBtn = dom.addonsBody.querySelector('#stremioPreviewUrlBtn');
    const installBtn = dom.addonsBody.querySelector('#stremioInstallUrlBtn');
    const confirmPreviewBtn = dom.addonsBody.querySelector('#stremioConfirmPreviewInstall');

    if (urlInput) {
      urlInput.addEventListener('keydown', e => {
        if (e.key === 'Enter') {
          e.preventDefault();
          installAddonByUrl(urlInput.value, false);
        }
      });
    }
    if (pasteBtn) {
      pasteBtn.addEventListener('click', async () => {
        try {
          if (navigator.clipboard && navigator.clipboard.readText) {
            const clip = await navigator.clipboard.readText();
            if (clip && urlInput) {
              urlInput.value = clip.trim();
              urlInput.focus();
              notifyToast('تم اللصق 📋');
              return;
            }
          }
          notifyToast('الصق الرابط يدوياً باستخدام Ctrl+V');
          if (urlInput) urlInput.focus();
        } catch (_) {
          notifyToast('الصق الرابط يدوياً باستخدام Ctrl+V');
          if (urlInput) urlInput.focus();
        }
      });
    }
    if (previewBtn) {
      previewBtn.addEventListener('click', () => installAddonByUrl(urlInput ? urlInput.value : '', true));
    }
    if (installBtn) {
      installBtn.addEventListener('click', () => installAddonByUrl(urlInput ? urlInput.value : '', false));
    }
    if (confirmPreviewBtn) {
      confirmPreviewBtn.addEventListener('click', () => installAddonByUrl(am.previewUrl || (urlInput ? urlInput.value : ''), false));
    }

    // Wire Account Sync
    const syncEmail = dom.addonsBody.querySelector('#stremioSyncEmail');
    const syncPass = dom.addonsBody.querySelector('#stremioSyncPass');
    const syncMerge = dom.addonsBody.querySelector('#stremioSyncMerge');
    const syncBtn = dom.addonsBody.querySelector('#stremioSyncSubmitBtn');
    const doSync = () => runAccountSync(
      syncEmail ? syncEmail.value : '',
      syncPass ? syncPass.value : '',
      syncMerge ? syncMerge.checked : true
    );
    if (syncBtn) syncBtn.addEventListener('click', doSync);
    if (syncPass) {
      syncPass.addEventListener('keydown', e => {
        if (e.key === 'Enter') {
          e.preventDefault();
          doSync();
        }
      });
    }

    // Wire Installed Addons controls
    dom.addonsBody.querySelectorAll('.stremio-addon-item').forEach(row => {
      const idx = Number(row.dataset.idx);
      const addon = state.addons[idx];
      if (!addon) return;

      const toggle = row.querySelector('.stremio-addon-toggle');
      const upBtn = row.querySelector('.stremio-addon-up');
      const downBtn = row.querySelector('.stremio-addon-down');
      const delBtn = row.querySelector('.stremio-addon-del');

      if (toggle) {
        toggle.addEventListener('change', () => toggleAddonEnabled(addon.transportUrl, toggle.checked));
      }
      if (upBtn) {
        upBtn.addEventListener('click', () => reorderAddon(idx, idx - 1));
      }
      if (downBtn) {
        downBtn.addEventListener('click', () => reorderAddon(idx, idx + 1));
      }
      if (delBtn) {
        delBtn.addEventListener('click', () => removeAddon(addon));
      }
    });

    // Wire Curated Presets install buttons
    dom.addonsBody.querySelectorAll('.stremio-preset-install').forEach(btn => {
      btn.addEventListener('click', () => {
        const p = state.presets[Number(btn.dataset.presetIdx)];
        if (!p) return;
        installAddonByUrl(p.manifestUrl || p.url || p.transportUrl || '', false);
      });
    });

    // Graceful fallback if remote addon logo fails to load
    dom.addonsBody.querySelectorAll('.stremio-addon-logo img').forEach(img => {
      img.addEventListener('error', () => {
        const p = img.parentElement;
        if (p) p.textContent = '🧩';
      }, { once: true });
    });
  }

  async function installAddonByUrl(rawUrl, previewOnly) {
    const url = String(rawUrl || '').trim();
    const am = state.addonsModal;
    if (!url) {
      am.feedback = { kind: 'err', text: 'الرجاء إدخال رابط الإضافة (https://.../manifest.json أو stremio://...)' };
      renderAddonsModal();
      return;
    }
    am.busy = true;
    am.feedback = { kind: 'info', text: previewOnly ? '⏳ جاري قراءة بيانات الإضافة...' : '⏳ جاري تثبيت الإضافة...' };
    renderAddonsModal(url);

    try {
      const res = await postApi('/api/stremio/addon/install', { url, preview: !!previewOnly });
      am.busy = false;
      if (res && res.ok !== false && !res.error) {
        if (previewOnly) {
          am.previewAddon = res.addon || null;
          am.previewUrl = url;
          am.feedback = { kind: 'info', text: 'تم جلب بيانات الإضافة — اضغط «تأكيد التثبيت» لإضافتها.' };
          renderAddonsModal(url);
        } else {
          if (Array.isArray(res.addons)) state.addons = res.addons;
          am.previewAddon = null;
          am.previewUrl = '';
          const addonName = (res.addon && res.addon.name) ? res.addon.name : 'الإضافة';
          am.feedback = { kind: 'ok', text: '✓ تم تثبيت «' + addonName + '» بنجاح!' };
          updateAddonsBadge();
          renderNotice();
          notifyHostAddonsChanged();
          notifyToast('✓ تم تثبيت «' + addonName + '»');
          const urlInput = dom.addonsBody && dom.addonsBody.querySelector('#stremioAddonUrlInput');
          if (urlInput) urlInput.value = '';
          renderAddonsModal('');
          refreshOpenViewsAfterAddonChange();
        }
      } else {
        am.feedback = { kind: 'err', text: '❌ ' + ((res && res.error) || 'تعذّر تثبيت الإضافة — تأكد من صحة الرابط') };
        renderAddonsModal(url);
      }
    } catch (err) {
      am.busy = false;
      am.feedback = { kind: 'err', text: '❌ خطأ في الاتصال أثناء جلب الإضافة' };
      renderAddonsModal(url);
    }
  }

  async function runAccountSync(email, password, merge) {
    const am = state.addonsModal;
    const cleanEmail = String(email || '').trim();
    if (!cleanEmail || !password) {
      am.syncFeedback = { kind: 'err', text: 'أدخل البريد الإلكتروني وكلمة المرور لحساب Stremio.' };
      renderAddonsModal();
      return;
    }
    am.busy = true;
    am.syncFeedback = { kind: 'info', text: '⏳ جاري الاتصال بحساب Stremio وجلب الإضافات...' };
    renderAddonsModal();

    try {
      const res = await postApi('/api/stremio/account/sync', {
        email: cleanEmail,
        password: String(password),
        merge: merge !== false
      });
      am.busy = false;
      if (res && res.ok !== false && !res.error) {
        if (Array.isArray(res.addons)) state.addons = res.addons;
        if (res.email) state.settings.accountEmail = res.email;
        const imported = Number(res.importedCount || 0);
        const total = Number(res.totalAddons || state.addons.length);
        am.syncFeedback = {
          kind: 'ok',
          text: '✓ تم استيراد ' + imported + ' إضافة من حسابك (الإجمالي الآن: ' + total + ' إضافة)!'
        };
        updateAddonsBadge();
        renderNotice();
        notifyHostAddonsChanged();
        notifyToast('✓ تم استيراد ' + imported + ' إضافة من حساب Stremio');
        renderAddonsModal();
        refreshOpenViewsAfterAddonChange();
      } else {
        am.syncFeedback = {
          kind: 'err',
          text: '❌ ' + ((res && res.error) || 'فشل تسجيل الدخول أو جلب الإضافات — تحقق من البيانات')
        };
        renderAddonsModal();
      }
    } catch (_) {
      am.busy = false;
      am.syncFeedback = { kind: 'err', text: '❌ تعذر الاتصال بخادم Stremio للمزامنة' };
      renderAddonsModal();
    }
  }

  async function toggleAddonEnabled(transportUrl, enabled) {
    state.addonsModal.busy = true;
    renderAddonsModal();
    try {
      const res = await postApi('/api/stremio/addon/toggle', { transportUrl, enabled: !!enabled });
      if (res && Array.isArray(res.addons)) state.addons = res.addons;
      updateAddonsBadge();
      renderNotice();
      notifyHostAddonsChanged();
      refreshOpenViewsAfterAddonChange();
    } catch (_) {
      notifyToast('❌ تعذر تحديث حالة الإضافة');
    } finally {
      state.addonsModal.busy = false;
      renderAddonsModal();
    }
  }

  async function reorderAddon(fromIndex, toIndex) {
    if (toIndex < 0 || toIndex >= state.addons.length) return;
    state.addonsModal.busy = true;
    renderAddonsModal();
    try {
      const res = await postApi('/api/stremio/addon/reorder', { fromIndex, toIndex });
      if (res && Array.isArray(res.addons)) state.addons = res.addons;
      notifyHostAddonsChanged();
    } catch (_) {
      notifyToast('❌ تعذر إعادة ترتيب الإضافات');
    } finally {
      state.addonsModal.busy = false;
      renderAddonsModal();
    }
  }

  async function removeAddon(addon) {
    const label = (addon && addon.name) || 'الإضافة';
    if (!window.confirm('هل تريد حذف إضافة «' + label + '»؟')) return;
    state.addonsModal.busy = true;
    renderAddonsModal();
    try {
      const res = await postApi('/api/stremio/addon/remove', { transportUrl: addon.transportUrl });
      if (res && Array.isArray(res.addons)) state.addons = res.addons;
      state.addonsModal.feedback = { kind: 'ok', text: 'تم حذف «' + label + '».' };
      updateAddonsBadge();
      renderNotice();
      notifyHostAddonsChanged();
      notifyToast('تم حذف «' + label + '»');
      refreshOpenViewsAfterAddonChange();
    } catch (_) {
      notifyToast('❌ تعذر حذف الإضافة');
    } finally {
      state.addonsModal.busy = false;
      renderAddonsModal();
    }
  }

  function refreshOpenViewsAfterAddonChange() {
    if (state.details.open) {
      state.details.streamAddonCount = countEnabledStreamAddons();
      if (state.details.type === 'series' && state.details.selectedEpisode) {
        fetchStreamsForEpisode(state.details.selectedEpisode);
      } else if (state.details.type === 'movie' && state.details.id) {
        fetchStreamsForTarget('movie', state.details.id);
      }
    }
    if (state.mounted && state.mode === 'discover') {
      loadDiscover(true);
    }
  }

  /* ---------- Settings Modal (with Torrent Cache Settings) ---------- */
  async function loadTorrentCacheInfo() {
    const sm = state.settingsModal;
    sm.loadingCache = true;
    if (sm.open) renderSettingsModal();
    try {
      const res = await postApi('/api/stremio/cache/info', {});
      sm.loadingCache = false;
      if (res && res.ok !== false) {
        sm.cacheInfo = {
          dir: String(res.dir || ''),
          sizeBytes: Number(res.sizeBytes || 0) || 0,
          maxBytes: Number(res.maxBytes || 0) || 0,
          maxMb: Number(res.maxMb || state.settings.torrentCacheMaxMb || 2048) || 2048
        };
      }
    } catch (_) {
      sm.loadingCache = false;
    }
    if (sm.open) renderSettingsModal();
  }

  async function clearTorrentCache() {
    const sm = state.settingsModal;
    if (sm.clearingCache) return;
    sm.clearingCache = true;
    sm.feedback = null;
    const draft = captureSettingsDraft();
    renderSettingsModal();
    restoreSettingsDraft(draft);
    try {
      const res = await postApi('/api/stremio/cache/clear', {});
      sm.clearingCache = false;
      if (res && res.ok !== false) {
        const freed = Number(res.freedBytes || 0) || 0;
        const remain = Number(res.sizeBytes || 0) || 0;
        if (sm.cacheInfo) {
          sm.cacheInfo.sizeBytes = remain;
        }
        const freedTxt = freed > 0 ? formatBytes(freed) : '0 MB';
        sm.feedback = { kind: 'ok', text: '🧹 تم مسح كاش التورنت (تم تحرير ' + freedTxt + ')' };
        notifyToast('🧹 تم مسح كاش التورنت (' + freedTxt + ')');
      } else {
        sm.feedback = { kind: 'err', text: '❌ ' + ((res && res.error) || 'تعذّر مسح كاش التورنت') };
      }
    } catch (_) {
      sm.clearingCache = false;
      sm.feedback = { kind: 'err', text: '❌ تعذّر الاتصال بالخادم لمسح الكاش' };
    }
    renderSettingsModal();
    restoreSettingsDraft(draft);
  }

  function captureSettingsDraft() {
    if (!dom.settingsBody) return null;
    return {
      url: dom.settingsBody.querySelector('#stremioServerUrlInput') ? dom.settingsBody.querySelector('#stremioServerUrlInput').value : (state.settings.streamingServerUrl || ''),
      p2p: dom.settingsBody.querySelector('#stremioP2pToggle') ? dom.settingsBody.querySelector('#stremioP2pToggle').checked : (state.settings.p2pEnabled !== false),
      lang: dom.settingsBody.querySelector('#stremioSubLangSelect') ? dom.settingsBody.querySelector('#stremioSubLangSelect').value : (state.settings.preferredSubLang || 'ar'),
      autoSubs: dom.settingsBody.querySelector('#stremioAutoSubsToggle') ? dom.settingsBody.querySelector('#stremioAutoSubsToggle').checked : (state.settings.autoFetchSubs !== false),
      cacheDir: dom.settingsBody.querySelector('#stremioCacheDirInput') ? dom.settingsBody.querySelector('#stremioCacheDirInput').value : (state.settings.torrentCacheDir || ''),
      cacheMaxMb: dom.settingsBody.querySelector('#stremioCacheMaxSelect') ? dom.settingsBody.querySelector('#stremioCacheMaxSelect').value : String(state.settings.torrentCacheMaxMb || 2048)
    };
  }

  function restoreSettingsDraft(d, overrideUrl) {
    if (!dom.settingsBody || !d) return;
    const u = dom.settingsBody.querySelector('#stremioServerUrlInput');
    const p = dom.settingsBody.querySelector('#stremioP2pToggle');
    const l = dom.settingsBody.querySelector('#stremioSubLangSelect');
    const a = dom.settingsBody.querySelector('#stremioAutoSubsToggle');
    const cd = dom.settingsBody.querySelector('#stremioCacheDirInput');
    const cm = dom.settingsBody.querySelector('#stremioCacheMaxSelect');
    if (u) u.value = overrideUrl !== undefined ? overrideUrl : d.url;
    if (p) p.checked = d.p2p;
    if (l) l.value = d.lang;
    if (a) a.checked = d.autoSubs;
    if (cd) cd.value = d.cacheDir;
    if (cm && d.cacheMaxMb) cm.value = String(d.cacheMaxMb);
  }

  async function openSettingsModal() {
    ensureModals();
    state.settingsModal.open = true;
    state.settingsModal.feedback = null;
    state.settingsModal.detectStatus = state.localServerDetected
      ? { detected: true, url: 'http://127.0.0.1:11470', text: '✓ تم اكتشاف Stremio Streaming Service محلياً (127.0.0.1:11470)' }
      : null;
    dom.settingsModal.hidden = false;

    renderSettingsModal();
    if (!state.stateLoaded) {
      await loadState();
      if (state.settingsModal.open) renderSettingsModal();
    }
    loadTorrentCacheInfo();
  }

  function closeSettingsModal() {
    state.settingsModal.open = false;
    if (dom.settingsModal) dom.settingsModal.hidden = true;
  }

  function renderSettingsModal() {
    if (!dom.settingsBody || !state.settingsModal.open) return;
    const sm = state.settingsModal;
    const s = state.settings || {};

    const detectBadgeHtml = sm.detectStatus
      ? '<span class="stremio-status-pill ' + (sm.detectStatus.detected ? 'ok' : 'muted') + '">' + esc(sm.detectStatus.text) + '</span>'
      : '';

    const p2pBadgeHtml = state.p2pAvailable
      ? '<span class="stremio-status-pill ok">✓ محرك البث المباشر P2P المدمج جاهز</span>'
      : '<span class="stremio-status-pill muted">ℹ محرك P2P المدمج غير مفعّل — يُستخدم خادم Stremio المحلي أو روابط Debrid</span>';

    const fbHtml = sm.feedback
      ? '<div class="stremio-feedback ' + esc(sm.feedback.kind) + '">' + esc(sm.feedback.text) + '</div>'
      : '';

    const curMaxMb = Number(s.torrentCacheMaxMb || (sm.cacheInfo && sm.cacheInfo.maxMb) || 2048) || 2048;
    const cachePresets = [512, 1024, 2048, 4096, 8192];
    if (!cachePresets.includes(curMaxMb)) cachePresets.push(curMaxMb);
    cachePresets.sort((a, b) => a - b);

    const cacheSizeBytes = sm.cacheInfo ? Number(sm.cacheInfo.sizeBytes || 0) : 0;
    const cacheMaxBytes = (sm.cacheInfo && sm.cacheInfo.maxBytes) ? Number(sm.cacheInfo.maxBytes) : (curMaxMb * 1048576);
    const cachePct = cacheMaxBytes > 0 ? Math.min(100, Math.round((cacheSizeBytes / cacheMaxBytes) * 100)) : 0;
    const cacheUsedStr = cacheSizeBytes > 0 ? formatBytes(cacheSizeBytes) : '0 MB';
    const cacheMaxStr = formatBytes(cacheMaxBytes) || (curMaxMb + ' MB');
    const cacheActiveDir = (sm.cacheInfo && sm.cacheInfo.dir) ? sm.cacheInfo.dir : '';

    dom.settingsBody.innerHTML =
      '<div class="stremio-section-card">' +
        '<div class="stremio-setting-label">🖥️ رابط خادم البث (Stremio Streaming Server)</div>' +
        '<div class="stremio-setting-hint">اختياري — مثلاً <code>http://127.0.0.1:11470</code> عند تشغيل Stremio Service على جهازك أو خادم شبكة محلي.</div>' +
        '<div class="stremio-input-row">' +
          '<input type="text" dir="ltr" id="stremioServerUrlInput" class="stremio-input" placeholder="http://127.0.0.1:11470" value="' + esc(s.streamingServerUrl || '') + '">' +
          '<button type="button" class="btn ghost" id="stremioDetectServerBtn" style="padding:8px 13px;font-size:12px"' + (sm.detecting ? ' disabled' : '') + '>' + (sm.detecting ? '⏳ جاري الفحص...' : '🔍 فحص تلقائي') + '</button>' +
        '</div>' +
        detectBadgeHtml +
      '</div>' +

      '<div class="stremio-setting-row">' +
        '<div class="stremio-setting-info">' +
          '<span class="stremio-setting-label">🧲 تفعيل البث المباشر للتورنت (P2P)</span>' +
          '<span class="stremio-setting-hint">تشغيل مصادر infoHash مباشرة دون الحاجة لخدمة خارجية عند توفر المحرك المدمج.</span>' +
          p2pBadgeHtml +
        '</div>' +
        '<label class="stremio-switch">' +
          '<input type="checkbox" id="stremioP2pToggle"' + (s.p2pEnabled !== false ? ' checked' : '') + '>' +
          '<span class="stremio-switch-track"></span>' +
        '</label>' +
      '</div>' +

      // Torrent Cache Settings Section
      '<div class="stremio-section-card">' +
        '<div class="stremio-section-title">' +
          '<span>💾 كاش التورنت (Torrent Cache)</span>' +
          '<span class="stremio-shelf-addon" dir="ltr">' + (sm.loadingCache ? '⏳ ...' : (esc(cacheUsedStr) + ' / ' + esc(cacheMaxStr))) + '</span>' +
        '</div>' +
        '<div class="stremio-cache-bar"><div class="stremio-cache-bar-fill" style="width:' + cachePct + '%"></div></div>' +
        (cacheActiveDir ? '<div class="stremio-setting-hint" dir="ltr" style="text-align:right;overflow-wrap:anywhere">المجلد الفعلي: <code>' + esc(cacheActiveDir) + '</code></div>' : '') +
        '<div class="stremio-field">' +
          '<label for="stremioCacheDirInput">مجلد تخزين كاش التورنت (اختياري — اتركه فارغاً للافتراضي)</label>' +
          '<input type="text" dir="ltr" id="stremioCacheDirInput" class="stremio-input" placeholder="D:\\MyPlyrCache (اختياري)" value="' + esc(s.torrentCacheDir || '') + '">' +
        '</div>' +
        '<div class="stremio-cache-controls-row">' +
          '<div class="stremio-field" style="flex:1">' +
            '<label for="stremioCacheMaxSelect">الحد الأقصى لحجم الكاش</label>' +
            '<select id="stremioCacheMaxSelect" class="stremio-select">' +
              cachePresets.map(mb => {
                const lbl = mb >= 1024 ? ((mb / 1024).toFixed(mb % 1024 === 0 ? 0 : 1) + ' GB (' + mb + ' MB)') : (mb + ' MB');
                return '<option value="' + mb + '"' + (curMaxMb === mb ? ' selected' : '') + '>' + esc(lbl) + '</option>';
              }).join('') +
            '</select>' +
          '</div>' +
          '<button type="button" class="btn ghost stremio-clear-cache-btn" id="stremioClearCacheBtn"' + (sm.clearingCache ? ' disabled' : '') + '>' +
            (sm.clearingCache ? '⏳ جاري المسح...' : '🧹 مسح كاش التورنت') +
          '</button>' +
        '</div>' +
      '</div>' +

      '<div class="stremio-setting-row">' +
        '<div class="stremio-setting-info">' +
          '<span class="stremio-setting-label">🌐 لغة الترجمة المفضلة</span>' +
          '<span class="stremio-setting-hint">تُعرض هذه اللغة أولاً داخل قائمة ترجمات Stremio في المشغّل.</span>' +
        '</div>' +
        '<select id="stremioSubLangSelect" class="stremio-select">' +
          '<option value="ar"' + (s.preferredSubLang === 'ar' ? ' selected' : '') + '>العربية (ar)</option>' +
          '<option value="en"' + (s.preferredSubLang === 'en' ? ' selected' : '') + '>الإنجليزية (en)</option>' +
          '<option value="all"' + (s.preferredSubLang === 'all' ? ' selected' : '') + '>الكل (all)</option>' +
        '</select>' +
      '</div>' +

      '<div class="stremio-setting-row">' +
        '<div class="stremio-setting-info">' +
          '<span class="stremio-setting-label">💬 جلب ترجمات Stremio تلقائياً عند فتح الفيديو</span>' +
          '<span class="stremio-setting-hint">تحضير قائمة الترجمات بالخلفية فور تشغيل أي فيلم أو مسلسل لتكون جاهزة فوراً عند الضغط على CC.</span>' +
        '</div>' +
        '<label class="stremio-switch">' +
          '<input type="checkbox" id="stremioAutoSubsToggle"' + (s.autoFetchSubs !== false ? ' checked' : '') + '>' +
          '<span class="stremio-switch-track"></span>' +
        '</label>' +
      '</div>' +

      fbHtml +

      '<div style="display:flex;justify-content:flex-end;gap:10px;padding-top:4px">' +
        '<button type="button" class="btn ghost" id="stremioSettingsCancel">إغلاق</button>' +
        '<button type="button" class="btn" id="stremioSettingsSave"' + (sm.busy ? ' disabled' : '') + '>' + (sm.busy ? '⏳ جاري الحفظ...' : '💾 حفظ الإعدادات') + '</button>' +
      '</div>';

    const detectBtn = dom.settingsBody.querySelector('#stremioDetectServerBtn');
    const clearCacheBtn = dom.settingsBody.querySelector('#stremioClearCacheBtn');
    const saveBtn = dom.settingsBody.querySelector('#stremioSettingsSave');
    const cancelBtn = dom.settingsBody.querySelector('#stremioSettingsCancel');

    if (detectBtn) detectBtn.addEventListener('click', runDetectServer);
    if (clearCacheBtn) clearCacheBtn.addEventListener('click', clearTorrentCache);
    if (saveBtn) saveBtn.addEventListener('click', saveSettingsForm);
    if (cancelBtn) cancelBtn.addEventListener('click', closeSettingsModal);
  }

  async function runDetectServer() {
    const sm = state.settingsModal;
    sm.detecting = true;
    const draft = captureSettingsDraft();
    renderSettingsModal();
    restoreSettingsDraft(draft);

    try {
      const res = await postApi('/api/stremio/detect_server', {});
      sm.detecting = false;
      const detected = !!(res && res.detected);
      const url = safeHttpUrl(res && res.url) || 'http://127.0.0.1:11470';
      state.localServerDetected = detected;
      sm.detectStatus = detected
        ? { detected: true, url, text: '✓ تم اكتشاف Stremio Service محلياً (' + url + ')' }
        : { detected: false, url: '', text: 'لم يُكتشف خادم Stremio Service قيد التشغيل على المنفذ 11470' };

      const fillUrl = (detected && !String((draft && draft.url) || '').trim()) ? url : (draft ? draft.url : '');
      renderSettingsModal();
      restoreSettingsDraft(draft, fillUrl);
    } catch (_) {
      sm.detecting = false;
      sm.detectStatus = { detected: false, url: '', text: 'تعذّر فحص الخادم المحلي' };
      renderSettingsModal();
      restoreSettingsDraft(draft);
    }
  }

  async function saveSettingsForm() {
    const sm = state.settingsModal;
    const urlInput = dom.settingsBody && dom.settingsBody.querySelector('#stremioServerUrlInput');
    const p2pInput = dom.settingsBody && dom.settingsBody.querySelector('#stremioP2pToggle');
    const langSelect = dom.settingsBody && dom.settingsBody.querySelector('#stremioSubLangSelect');
    const autoSubsInput = dom.settingsBody && dom.settingsBody.querySelector('#stremioAutoSubsToggle');
    const cacheDirInput = dom.settingsBody && dom.settingsBody.querySelector('#stremioCacheDirInput');
    const cacheMaxSelect = dom.settingsBody && dom.settingsBody.querySelector('#stremioCacheMaxSelect');

    const rawServerUrl = urlInput ? urlInput.value.trim() : '';
    if (rawServerUrl && !safeHttpUrl(rawServerUrl)) {
      sm.feedback = { kind: 'err', text: '❌ رابط خادم البث يجب أن يبدأ بـ http:// أو https://' };
      renderSettingsModal();
      return;
    }

    const maxMb = cacheMaxSelect ? (Number(cacheMaxSelect.value) || 2048) : (state.settings.torrentCacheMaxMb || 2048);

    const payload = {
      streamingServerUrl: rawServerUrl ? safeHttpUrl(rawServerUrl).replace(/\/+$/, '') : '',
      p2pEnabled: p2pInput ? !!p2pInput.checked : true,
      preferredSubLang: langSelect ? String(langSelect.value || 'ar') : 'ar',
      autoFetchSubs: autoSubsInput ? !!autoSubsInput.checked : true,
      torrentCacheDir: cacheDirInput ? cacheDirInput.value.trim() : '',
      torrentCacheMaxMb: Math.max(256, Math.min(51200, Math.round(maxMb)))
    };

    sm.busy = true;
    sm.feedback = null;
    renderSettingsModal();

    try {
      const res = await postApi('/api/stremio/settings', payload);
      sm.busy = false;
      if (res && res.ok !== false) {
        state.settings = Object.assign({}, state.settings, res.settings || payload);
        sm.feedback = { kind: 'ok', text: '✓ تم حفظ إعدادات Stremio بنجاح' };
        notifyHostAddonsChanged();
        notifyToast('✓ تم حفظ إعدادات Stremio');
        loadTorrentCacheInfo();
      } else {
        sm.feedback = { kind: 'err', text: '❌ ' + ((res && res.error) || 'تعذر حفظ الإعدادات') };
      }
    } catch (_) {
      sm.busy = false;
      sm.feedback = { kind: 'err', text: '❌ تعذر الاتصال بالخادم لحفظ الإعدادات' };
    }
    renderSettingsModal();
  }

  /* ---------- Offline Stremio Download Modal (with Arabic Subtitle Merge) ---------- */
  function openDownloadModal(stream, playCtx) {
    if (!stream || !safeHttpUrl(stream.url)) {
      notifyToast('❌ هذا المصدر لا يدعم التحميل المباشر');
      return;
    }
    ensureModals();
    const fs = document.fullscreenElement || document.webkitFullscreenElement || null;
    const mountHost = (fs && !/^(VIDEO|IMG|IFRAME|AUDIO|CANVAS)$/i.test(fs.tagName)) ? fs : document.body;
    if (dom.downloadModal && dom.downloadModal.parentElement !== mountHost) {
      mountHost.appendChild(dom.downloadModal);
    }
    const dm = state.downloadModal;
    dm.open = true;
    dm.busy = false;
    dm.stream = stream;
    dm.context = playCtx || buildPlayPayload(stream);
    dm.mergeArabicSub = true;
    dom.downloadModal.hidden = false;
    renderDownloadModal();
  }

  function closeDownloadModal() {
    state.downloadModal.open = false;
    state.downloadModal.busy = false;
    state.downloadModal.stream = null;
    state.downloadModal.context = null;
    if (dom.downloadModal) dom.downloadModal.hidden = true;
  }

  function renderDownloadModal() {
    if (!dom.downloadBody || !state.downloadModal.open) return;
    const dm = state.downloadModal;
    const stream = dm.stream || {};
    const ctx = dm.context || {};
    const title = String(ctx.title || stream.name || 'فيديو Stremio');
    const fileStr = [stream.filename, formatBytes(stream.videoSize)].filter(Boolean).join(' • ');

    dom.downloadBody.innerHTML =
      '<div class="stremio-section-card">' +
        '<div style="font-weight:800;font-size:14px">' + esc(title) + '</div>' +
        (fileStr ? '<div class="stremio-stream-file">' + esc(fileStr) + '</div>' : '') +
        '<label class="stremio-dl-check-row">' +
          '<input type="checkbox" id="stremioDlMergeAr"' + (dm.mergeArabicSub ? ' checked' : '') + (dm.busy ? ' disabled' : '') + '>' +
          '<div>' +
            '<div style="font-weight:700;font-size:13px">💬 دمج الترجمة العربية تلقائياً</div>' +
            '<div style="font-size:11.5px;color:var(--dim);margin-top:2px">يجلب أفضل ترجمة عربية من إضافات Stremio ويدمجها مع الملف بعد اكتمال التحميل.</div>' +
          '</div>' +
        '</label>' +
      '</div>' +
      '<div style="display:flex;justify-content:flex-end;gap:10px">' +
        '<button type="button" class="btn ghost" id="stremioDlCancel"' + (dm.busy ? ' disabled' : '') + '>إلغاء</button>' +
        '<button type="button" class="btn" id="stremioDlConfirm"' + (dm.busy ? ' disabled' : '') + '>' + (dm.busy ? '⏳ جاري بدء التحميل...' : '⬇️ بدء التحميل') + '</button>' +
      '</div>';

    const chk = dom.downloadBody.querySelector('#stremioDlMergeAr');
    const cBtn = dom.downloadBody.querySelector('#stremioDlCancel');
    const okBtn = dom.downloadBody.querySelector('#stremioDlConfirm');

    if (chk) chk.addEventListener('change', () => { dm.mergeArabicSub = !!chk.checked; });
    if (cBtn) cBtn.addEventListener('click', closeDownloadModal);
    if (okBtn) okBtn.addEventListener('click', submitStremioDownload);
  }

  async function submitStremioDownload() {
    const dm = state.downloadModal;
    if (!dm.stream || dm.busy) return;
    const stream = dm.stream;
    const ctx = dm.context || {};
    const url = safeHttpUrl(stream.url);
    if (!url) {
      notifyToast('❌ رابط التحميل غير صالح');
      return;
    }

    dm.busy = true;
    renderDownloadModal();

    const headers = (stream.requestHeaders && typeof stream.requestHeaders === 'object')
      ? stream.requestHeaders
      : ((stream.headers && typeof stream.headers === 'object') ? stream.headers : (ctx.headers || {}));

    try {
      const res = await postApi('/api/stremio/download', {
        url,
        headers,
        title: String(ctx.title || stream.name || 'Stremio'),
        stremioId: String(ctx.stremioId || ''),
        stremioType: String(ctx.stremioType || 'movie'),
        season: Number(ctx.season || 0) || 0,
        episode: Number(ctx.episode || 0) || 0,
        videoHash: String(stream.videoHash || ctx.videoHash || ''),
        videoSize: Number(stream.videoSize || ctx.videoSize || 0) || 0,
        filename: String(stream.filename || ctx.filename || ''),
        mergeArabicSub: !!dm.mergeArabicSub
      });
      dm.busy = false;
      if (res && res.ok !== false && !res.error) {
        notifyToast(res.message ? ('⬇️ ' + res.message) : (dm.mergeArabicSub ? '⬇️ بدأ التحميل وسيتم دمج الترجمة العربية تلقائياً' : '⬇️ بدأ التحميل في الخلفية'));
        closeDownloadModal();
      } else {
        notifyToast('❌ ' + ((res && res.error) || 'تعذّر بدء التحميل'));
        renderDownloadModal();
      }
    } catch (_) {
      dm.busy = false;
      notifyToast('❌ تعذّر الاتصال بالخادم لبدء التحميل');
      renderDownloadModal();
    }
  }

  /* ---------- Cross-Device LAN / QR Sync Modal (MYPLYR_SYNC_V1) ---------- */
  function stopLanSyncCountdown() {
    if (state.lanSyncModal.countdownTimer) {
      clearInterval(state.lanSyncModal.countdownTimer);
      state.lanSyncModal.countdownTimer = null;
    }
  }

  function startLanSyncCountdown() {
    stopLanSyncCountdown();
    const lm = state.lanSyncModal;
    if (!lm.active || !lm.expiresAt) return;
    lm.countdownTimer = setInterval(() => {
      if (!lm.open || !lm.active) {
        stopLanSyncCountdown();
        return;
      }
      const rem = Math.max(0, Math.floor((lm.expiresAt - Date.now()) / 1000));
      const el = dom.lanSyncBody && dom.lanSyncBody.querySelector('#stremioLanCountdown');
      if (el) {
        el.textContent = rem > 0 ? ('صالح لمدة ' + formatDurationShort(rem)) : 'انتهت الصلاحية — أعد التشغيل';
      }
      if (rem <= 0) {
        stopLanSyncCountdown();
      }
    }, 1000);
  }

  async function openLanSyncModal(initialTab) {
    ensureModals();
    const lm = state.lanSyncModal;
    lm.open = true;
    if (initialTab === 'host' || initialTab === 'connect') lm.tab = initialTab;
    lm.hostFeedback = null;
    lm.connectFeedback = null;
    dom.lanSyncModal.hidden = false;
    renderLanSyncModal();

    try {
      const res = await postApi('/api/sync/lan/status', {});
      if (res && res.ok !== false) {
        applyLanHostPayload(res);
      }
    } catch (_) {}
    if (lm.open) renderLanSyncModal();
  }

  function closeLanSyncModal() {
    state.lanSyncModal.open = false;
    stopLanSyncCountdown();
    if (dom.lanSyncModal) dom.lanSyncModal.hidden = true;
  }

  function applyLanHostPayload(res) {
    const lm = state.lanSyncModal;
    lm.active = !!res.active || (!!res.url && !!res.pin);
    lm.url = String(res.url || '');
    lm.pin = String(res.pin || '');
    lm.pairingUri = String(res.pairingUri || '');
    lm.qrSvg = String(res.qrSvg || '');
    lm.counts = (res.counts && typeof res.counts === 'object') ? res.counts : null;
    const exp = Number(res.expiresIn || 0);
    lm.expiresAt = (lm.active && exp > 0) ? (Date.now() + exp * 1000) : 0;
    if (lm.active && lm.expiresAt) startLanSyncCountdown();
    else stopLanSyncCountdown();
  }

  async function startLanHosting(opts) {
    const lm = state.lanSyncModal;
    if (lm.busy) return;
    const rotate = !!(opts && opts.rotate);
    lm.busy = true;
    lm.hostFeedback = {
      kind: 'info',
      text: rotate
        ? '⏳ جاري تجديد رمز QR ورمز PIN...'
        : '⏳ جاري تشغيل خادم المزامنة المحلية وإنشاء رمز QR...'
    };
    renderLanSyncModal();

    try {
      if (rotate && lm.active) {
        try {
          await postApi('/api/sync/lan/stop', {});
        } catch (_) {}
      }
      const res = await postApi('/api/sync/lan/start', {});
      lm.busy = false;
      if (res && res.ok !== false && res.url && res.pin) {
        applyLanHostPayload(Object.assign({ active: true }, res));
        lm.hostFeedback = {
          kind: 'ok',
          text: rotate
            ? '✓ تم تجديد رمز QR ورمز PIN بنجاح — جاهز للمسح من جهازك الآخر.'
            : '✓ الاستضافة نشطة — امسح رمز QR من تطبيق MyPlyr على هاتفك أو أدخل العنوان والرمز.'
        };
      } else {
        lm.hostFeedback = { kind: 'err', text: '❌ ' + ((res && res.error) || 'تعذّر بدء خادم المزامنة المحلية') };
      }
    } catch (_) {
      lm.busy = false;
      lm.hostFeedback = { kind: 'err', text: '❌ تعذّر الاتصال بالخادم المحلي' };
    }
    renderLanSyncModal();
  }

  async function stopLanHosting() {
    const lm = state.lanSyncModal;
    if (lm.busy) return;
    lm.busy = true;
    renderLanSyncModal();
    try {
      await postApi('/api/sync/lan/stop', {});
      lm.active = false;
      lm.url = '';
      lm.pin = '';
      lm.pairingUri = '';
      lm.qrSvg = '';
      lm.expiresAt = 0;
      stopLanSyncCountdown();
      lm.hostFeedback = { kind: 'info', text: 'تم إيقاف خادم المزامنة المحلية.' };
    } catch (_) {
      lm.hostFeedback = { kind: 'err', text: '❌ تعذّر إيقاف الخادم' };
    } finally {
      lm.busy = false;
      renderLanSyncModal();
    }
  }

  function extractFlatSyncCounts(res) {
    if (!res || typeof res !== 'object') return null;
    const isFlatObj = obj => {
      if (!obj || typeof obj !== 'object' || Array.isArray(obj)) return false;
      return Object.values(obj).some(v => typeof v === 'number' || typeof v === 'string');
    };
    if (isFlatObj(res.merged)) return res.merged;
    if (isFlatObj(res.summary)) return res.summary;

    const localPart = (res.localMerged && isFlatObj(res.localMerged))
      ? res.localMerged
      : (res.summary && res.summary.local && isFlatObj(res.summary.local) ? res.summary.local : null);
    const remotePart = (res.remoteMerged && isFlatObj(res.remoteMerged))
      ? res.remoteMerged
      : (res.summary && res.summary.remote && isFlatObj(res.summary.remote) ? res.summary.remote : null);

    if (localPart && remotePart) {
      const combined = {};
      const keys = new Set([...Object.keys(localPart), ...Object.keys(remotePart)]);
      for (const k of keys) {
        const lv = Number(localPart[k] || 0);
        const rv = Number(remotePart[k] || 0);
        if (isFinite(lv) && isFinite(rv)) combined[k] = lv + rv;
        else if (localPart[k] !== undefined) combined[k] = localPart[k];
        else if (remotePart[k] !== undefined) combined[k] = remotePart[k];
      }
      return combined;
    }
    return localPart || remotePart || null;
  }

  function formatCountsPillsHtml(counts) {
    if (!counts || typeof counts !== 'object') return '';
    const labels = [
      ['iptv', '📡 IPTV'],
      ['subscriptions', '📡 اشتراكات'],
      ['addons', '🧩 إضافات'],
      ['stremioAddons', '🧩 إضافات'],
      ['stremio_addons', '🧩 إضافات'],
      ['library', '♥ مكتبة'],
      ['stremioLibrary', '♥ مكتبة'],
      ['stremio_library', '♥ مكتبة'],
      ['continueWatching', '▶ أكمل المشاهدة'],
      ['continue_watching', '▶ أكمل المشاهدة'],
      ['history', '🕒 السجل'],
      ['favorites', '⭐ المفضلة']
    ];
    const pills = [];
    const seenLabel = new Set();
    for (const [key, lbl] of labels) {
      if (counts[key] !== undefined && counts[key] !== null && !seenLabel.has(lbl)) {
        seenLabel.add(lbl);
        pills.push('<span class="stremio-count-pill">' + esc(lbl) + ': <strong>' + esc(String(counts[key])) + '</strong></span>');
      }
    }
    return pills.length ? ('<div class="stremio-counts-row">' + pills.join('') + '</div>') : '';
  }

  async function runLanPeerSync(mode) {
    const lm = state.lanSyncModal;
    if (lm.busy) return;
    const targetInput = dom.lanSyncBody && dom.lanSyncBody.querySelector('#stremioLanTargetInput');
    const pinInput = dom.lanSyncBody && dom.lanSyncBody.querySelector('#stremioLanPinInput');
    const target = targetInput ? targetInput.value.trim() : lm.connectTarget.trim();
    let pin = pinInput ? pinInput.value.replace(/\D+/g, '').trim() : lm.connectPin.trim();
    lm.connectTarget = target;
    lm.connectPin = pin;

    if (!target) {
      lm.connectFeedback = { kind: 'err', text: '❌ أدخل رابط الاقتران (myplyr-sync://...) أو عنوان الجهاز (IP:PORT).' };
      renderLanSyncModal();
      return;
    }
    if (!pin) {
      pin = parsePairingUriPin(target);
      if (pin) lm.connectPin = pin;
    }
    if (!pin && !/^myplyr-sync:\/\//i.test(target)) {
      lm.connectFeedback = { kind: 'err', text: '❌ أدخل رمز PIN المكوّن من 6 أرقام المعروض على الجهاز الآخر.' };
      renderLanSyncModal();
      return;
    }

    const modeLabels = {
      pull: 'سحب البيانات إلى هذا الجهاز',
      push: 'إرسال البيانات للجهاز الآخر',
      merge: 'المزامنة الثنائية والدمج'
    };
    lm.busy = true;
    lm.connectFeedback = { kind: 'info', text: '⏳ جاري ' + (modeLabels[mode] || 'المزامنة') + '...' };
    renderLanSyncModal();

    try {
      const res = await postApi('/api/sync/lan/peer_sync', { target, pin, mode });
      lm.busy = false;
      if (res && res.ok !== false && !res.error) {
        const rawPeer = res.peerInfo
          ? (res.peerInfo.appName || res.peerInfo.deviceName || res.peerInfo.name || res.peerInfo.platform || '')
          : '';
        const peerName = rawPeer ? (' (' + String(rawPeer) + ')') : '';
        const flatCounts = extractFlatSyncCounts(res);
        const pillsPreview = formatCountsPillsHtml(flatCounts);
        const fallbackParts = [];
        if (!pillsPreview && flatCounts && typeof flatCounts === 'object') {
          for (const [k, v] of Object.entries(flatCounts)) {
            if (typeof v === 'number' || typeof v === 'string') {
              fallbackParts.push(k + ': ' + v);
            }
          }
        }
        lm.connectFeedback = {
          kind: 'ok',
          text: '✓ نجحت ' + (modeLabels[mode] || 'المزامنة') + peerName + '!' + (fallbackParts.length ? (' — ' + fallbackParts.slice(0, 6).join(' · ')) : ''),
          counts: flatCounts
        };
        notifyToast('✓ تمت مزامنة الأجهزة بنجاح');
        if (mode === 'pull' || mode === 'merge') {
          state.stateLoaded = false;
          state.discoverLoaded = false;
          loadState({ silent: true }).then(() => {
            if (state.mounted) renderCurrentView();
          });
          try { window.dispatchEvent(new CustomEvent('myplyr:backup-restored')); } catch (_) {}
        }
      } else {
        lm.connectFeedback = { kind: 'err', text: '❌ ' + ((res && res.error) || 'فشل الاتصال بالجهاز الآخر — تحقق من الشبكة والرمز PIN') };
      }
    } catch (_) {
      lm.busy = false;
      lm.connectFeedback = { kind: 'err', text: '❌ تعذّر الاتصال بالجهاز الآخر — تأكد أن الجهازين على نفس شبكة Wi-Fi' };
    }
    renderLanSyncModal();
  }

  function renderLanSyncModal() {
    if (!dom.lanSyncBody || !state.lanSyncModal.open) return;
    const lm = state.lanSyncModal;

    const tabsHtml =
      '<div class="stremio-sync-tabs" role="tablist">' +
        '<button type="button" class="stremio-sync-tab' + (lm.tab === 'host' ? ' active' : '') + '" data-sync-tab="host" role="tab">📡 استضافة (هذا الجهاز)</button>' +
        '<button type="button" class="stremio-sync-tab' + (lm.tab === 'connect' ? ' active' : '') + '" data-sync-tab="connect" role="tab">🔗 الاتصال بجهاز آخر</button>' +
      '</div>';

    let bodyHtml = '';
    if (lm.tab === 'host') {
      const hostFb = lm.hostFeedback
        ? '<div class="stremio-feedback ' + esc(lm.hostFeedback.kind) + '">' + esc(lm.hostFeedback.text) + '</div>'
        : '';

      if (!lm.active) {
        bodyHtml =
          '<div class="stremio-section-card" style="align-items:center;text-align:center;padding:22px 18px">' +
            '<div style="font-size:38px">📡</div>' +
            '<div style="font-size:15px;font-weight:800">شارك بيانات MyPlyr محلياً عبر Wi-Fi</div>' +
            '<div class="stremio-setting-hint" style="max-width:440px">زامن اشتراكات IPTV، إضافات ومكتبة Stremio، وأكمل المشاهدة مباشرة بين الكمبيوتر والجوال عبر رمز QR ورمز PIN مؤقت بدون أي خادم خارجي.</div>' +
            '<button type="button" class="btn" id="stremioLanStartBtn" style="padding:10px 22px;font-size:13.5px;margin-top:6px"' + (lm.busy ? ' disabled' : '') + '>' +
              (lm.busy ? '⏳ جاري البدء...' : '📡 بدء الاستضافة وإنشاء رمز QR') +
            '</button>' +
            hostFb +
          '</div>';
      } else {
        const remSec = lm.expiresAt ? Math.max(0, Math.floor((lm.expiresAt - Date.now()) / 1000)) : 0;
        const formattedPin = lm.pin.length === 6 ? (lm.pin.slice(0, 3) + ' ' + lm.pin.slice(3)) : lm.pin;
        bodyHtml =
          '<div class="stremio-section-card">' +
            '<div class="stremio-lan-host-grid">' +
              '<div class="stremio-qr-col">' +
                '<div class="stremio-qr-frame" id="stremioLanQrSlot" aria-label="رمز QR للمزامنة"></div>' +
                (remSec > 0 ? '<div class="stremio-lan-countdown" id="stremioLanCountdown">صالح لمدة ' + esc(formatDurationShort(remSec)) + '</div>' : '') +
              '</div>' +
              '<div class="stremio-lan-info-col">' +
                '<div class="stremio-setting-hint">رمز PIN السريع (6 أرقام):</div>' +
                '<div class="stremio-pin-display stremio-selectable" dir="ltr">' + esc(formattedPin) + '</div>' +
                '<div class="stremio-setting-hint" style="margin-top:6px">عنوان الشبكة المحلية (LAN URL):</div>' +
                '<div class="stremio-lan-url-box stremio-selectable" dir="ltr">' + esc(lm.url) + '</div>' +
                '<div class="stremio-lan-btn-row">' +
                  (lm.pairingUri ? '<button type="button" class="btn" id="stremioLanCopyUriBtn" style="padding:7px 13px;font-size:12px">📋 نسخ رابط الاقتران</button>' : '') +
                  '<button type="button" class="btn ghost" id="stremioLanCopyPinBtn" style="padding:7px 12px;font-size:12px">🔑 نسخ PIN</button>' +
                  '<button type="button" class="btn ghost" id="stremioLanRenewBtn" style="padding:7px 12px;font-size:12px"' + (lm.busy ? ' disabled' : '') + '>↻ تجديد</button>' +
                  '<button type="button" class="stremio-mini-btn danger" id="stremioLanStopBtn" style="width:auto;padding:0 12px;height:33px;font-weight:700"' + (lm.busy ? ' disabled' : '') + '>⏹ إيقاف</button>' +
                '</div>' +
              '</div>' +
            '</div>' +
            formatCountsPillsHtml(lm.counts) +
            hostFb +
          '</div>';
      }
    } else {
      const connFb = lm.connectFeedback
        ? '<div class="stremio-feedback ' + esc(lm.connectFeedback.kind) + '">' + esc(lm.connectFeedback.text) + '</div>' +
          (lm.connectFeedback.counts ? formatCountsPillsHtml(lm.connectFeedback.counts) : '')
        : '';

      bodyHtml =
        '<div class="stremio-section-card">' +
          '<div class="stremio-setting-hint">الصق رابط الاقتران <code>myplyr-sync://...</code> أو أدخل عنوان الجهاز الآخر (مثال: <code>192.168.1.15:54321</code>) مع رمز PIN المكوّن من 6 أرقام.</div>' +
          '<div class="stremio-field">' +
            '<label for="stremioLanTargetInput">رابط الاقتران أو عنوان IP:PORT</label>' +
            '<div class="stremio-input-row">' +
              '<input type="text" dir="ltr" id="stremioLanTargetInput" class="stremio-input" placeholder="myplyr-sync://... أو 192.168.1.5:54321" value="' + esc(lm.connectTarget) + '">' +
              '<button type="button" class="btn ghost" id="stremioLanPasteTarget" style="padding:8px 12px;font-size:12px">📋 لصق</button>' +
            '</div>' +
          '</div>' +
          '<div class="stremio-field">' +
            '<label for="stremioLanPinInput">رمز PIN (6 أرقام)</label>' +
            '<input type="text" dir="ltr" inputmode="numeric" maxlength="6" id="stremioLanPinInput" class="stremio-input stremio-pin-input" placeholder="123456" value="' + esc(lm.connectPin) + '">' +
          '</div>' +
          '<div class="stremio-sync-actions-grid">' +
            '<button type="button" class="stremio-sync-mode-btn" data-sync-mode="pull"' + (lm.busy ? ' disabled' : '') + '>' +
              '<span class="stremio-sync-mode-ico">⬇️</span>' +
              '<strong>سحب إلى هذا الجهاز</strong>' +
              '<small>استيراد بيانات الجهاز الآخر</small>' +
            '</button>' +
            '<button type="button" class="stremio-sync-mode-btn" data-sync-mode="push"' + (lm.busy ? ' disabled' : '') + '>' +
              '<span class="stremio-sync-mode-ico">⬆️</span>' +
              '<strong>إرسال للجهاز الآخر</strong>' +
              '<small>دفع بياناتك إلى الجهاز الآخر</small>' +
            '</button>' +
            '<button type="button" class="stremio-sync-mode-btn primary" data-sync-mode="merge"' + (lm.busy ? ' disabled' : '') + '>' +
              '<span class="stremio-sync-mode-ico">🔄</span>' +
              '<strong>مزامنة ثنائية (الدمج)</strong>' +
              '<small>دمج ذكي في كلا الجهازين</small>' +
            '</button>' +
          '</div>' +
          connFb +
        '</div>';
    }

    dom.lanSyncBody.innerHTML = tabsHtml + bodyHtml;

    // Safely mount sanitized SVG QR code via DOMParser (never raw unvalidated HTML)
    if (lm.tab === 'host' && lm.active && lm.qrSvg) {
      const qrSlot = dom.lanSyncBody.querySelector('#stremioLanQrSlot');
      if (qrSlot) {
        const safeSvg = sanitizeSvgElement(lm.qrSvg);
        if (safeSvg) {
          qrSlot.replaceChildren(safeSvg);
        } else {
          qrSlot.textContent = 'QR غير متاح — استخدم الرابط والرمز';
        }
      }
    }

    dom.lanSyncBody.querySelectorAll('[data-sync-tab]').forEach(btn => {
      btn.addEventListener('click', () => {
        lm.tab = btn.dataset.syncTab;
        renderLanSyncModal();
      });
    });

    const startBtn = dom.lanSyncBody.querySelector('#stremioLanStartBtn');
    const stopBtn = dom.lanSyncBody.querySelector('#stremioLanStopBtn');
    const renewBtn = dom.lanSyncBody.querySelector('#stremioLanRenewBtn');
    const copyUriBtn = dom.lanSyncBody.querySelector('#stremioLanCopyUriBtn');
    const copyPinBtn = dom.lanSyncBody.querySelector('#stremioLanCopyPinBtn');

    if (startBtn) startBtn.addEventListener('click', () => startLanHosting({ rotate: false }));
    if (stopBtn) stopBtn.addEventListener('click', stopLanHosting);
    if (renewBtn) renewBtn.addEventListener('click', () => startLanHosting({ rotate: true }));
    if (copyUriBtn) copyUriBtn.addEventListener('click', () => copyToClipboard(lm.pairingUri, '✓ تم نسخ رابط الاقتران'));
    if (copyPinBtn) copyPinBtn.addEventListener('click', () => copyToClipboard(lm.pin, '✓ تم نسخ رمز PIN'));

    const targetInput = dom.lanSyncBody.querySelector('#stremioLanTargetInput');
    const pinInput = dom.lanSyncBody.querySelector('#stremioLanPinInput');
    const pasteBtn = dom.lanSyncBody.querySelector('#stremioLanPasteTarget');

    if (targetInput) {
      targetInput.addEventListener('input', () => {
        lm.connectTarget = targetInput.value;
        const extracted = parsePairingUriPin(targetInput.value);
        if (extracted && pinInput && !pinInput.value.trim()) {
          pinInput.value = extracted;
          lm.connectPin = extracted;
        }
      });
    }
    if (pinInput) {
      pinInput.addEventListener('input', () => {
        lm.connectPin = pinInput.value.replace(/\D+/g, '').slice(0, 6);
        pinInput.value = lm.connectPin;
      });
    }
    if (pasteBtn) {
      pasteBtn.addEventListener('click', async () => {
        try {
          if (navigator.clipboard && navigator.clipboard.readText) {
            const clip = (await navigator.clipboard.readText()).trim();
            if (clip && targetInput) {
              targetInput.value = clip;
              lm.connectTarget = clip;
              const extracted = parsePairingUriPin(clip);
              if (extracted && pinInput) {
                pinInput.value = extracted;
                lm.connectPin = extracted;
              }
              notifyToast('تم اللصق 📋');
              return;
            }
          }
          notifyToast('الصق الرابط يدوياً باستخدام Ctrl+V');
          if (targetInput) targetInput.focus();
        } catch (_) {
          notifyToast('الصق الرابط يدوياً باستخدام Ctrl+V');
          if (targetInput) targetInput.focus();
        }
      });
    }

    dom.lanSyncBody.querySelectorAll('[data-sync-mode]').forEach(btn => {
      btn.addEventListener('click', () => runLanPeerSync(btn.dataset.syncMode));
    });
  }

  /* ---------- Trakt.tv Sync Modal ---------- */
  function stopTraktTimers() {
    const tm = state.traktModal;
    if (tm.pollTimer) {
      clearTimeout(tm.pollTimer);
      tm.pollTimer = null;
    }
    if (tm.countdownTimer) {
      clearInterval(tm.countdownTimer);
      tm.countdownTimer = null;
    }
  }

  async function openTraktModal() {
    ensureModals();
    const tm = state.traktModal;
    tm.open = true;
    tm.feedback = null;
    dom.traktModal.hidden = false;
    renderTraktModal();
    await loadTraktStatus({ silent: true });
    if (tm.open) renderTraktModal();
  }

  function closeTraktModal() {
    const tm = state.traktModal;
    tm.open = false;
    tm.authPending = false;
    stopTraktTimers();
    if (dom.traktModal) dom.traktModal.hidden = true;
  }

  async function startTraktDeviceAuth() {
    const tm = state.traktModal;
    if (tm.busy) return;
    const cidEl = dom.traktBody && dom.traktBody.querySelector('#stremioTraktClientId');
    const secEl = dom.traktBody && dom.traktBody.querySelector('#stremioTraktClientSecret');
    const clientId = cidEl ? cidEl.value.trim() : tm.clientId.trim();
    const clientSecret = secEl ? secEl.value.trim() : tm.clientSecret.trim();
    tm.clientId = clientId;
    tm.clientSecret = clientSecret;

    if (!clientId) {
      tm.feedback = { kind: 'err', text: '❌ أدخل Trakt Client ID أولاً (من trakt.tv/oauth/applications).' };
      renderTraktModal();
      return;
    }

    stopTraktTimers();
    tm.busy = true;
    tm.feedback = { kind: 'info', text: '⏳ جاري طلب رمز التفعيل من Trakt.tv...' };
    renderTraktModal();

    try {
      const res = await postApi('/api/trakt/auth/start', { clientId, clientSecret });
      tm.busy = false;
      if (res && res.ok !== false && res.device_code && res.user_code) {
        tm.authPending = true;
        tm.deviceCode = String(res.device_code);
        tm.userCode = String(res.user_code);
        tm.verificationUrl = safeHttpUrl(res.verification_url) || 'https://trakt.tv/activate';
        tm.intervalSec = Math.max(3, Number(res.interval || 5) || 5);
        const expiresIn = Math.max(60, Number(res.expires_in || 600) || 600);
        tm.expiresAt = Date.now() + expiresIn * 1000;
        tm.feedback = { kind: 'info', text: 'افتح رابط التفعيل وأدخل الرمز الظاهر أدناه — سيتم الربط تلقائياً فور التأكيد.' };
        renderTraktModal();
        scheduleTraktAuthPoll();
      } else {
        tm.authPending = false;
        tm.feedback = { kind: 'err', text: '❌ ' + ((res && res.error) || 'تعذّر بدء ربط Trakt — تأكد من صحة Client ID') };
        renderTraktModal();
      }
    } catch (_) {
      tm.busy = false;
      tm.authPending = false;
      tm.feedback = { kind: 'err', text: '❌ تعذّر الاتصال بـ Trakt.tv' };
      renderTraktModal();
    }
  }

  function scheduleTraktAuthPoll() {
    stopTraktTimers();
    const tm = state.traktModal;
    if (!tm.open || !tm.authPending || !tm.deviceCode) return;

    tm.countdownTimer = setInterval(() => {
      if (!tm.open || !tm.authPending) {
        stopTraktTimers();
        return;
      }
      const rem = Math.max(0, Math.floor((tm.expiresAt - Date.now()) / 1000));
      const el = dom.traktBody && dom.traktBody.querySelector('#stremioTraktCountdown');
      if (el) el.textContent = rem > 0 ? ('متبقي ' + formatDurationShort(rem)) : 'انتهت صلاحية الرمز';
      if (rem <= 0) {
        tm.authPending = false;
        tm.feedback = { kind: 'err', text: 'انتهت صلاحية رمز التفعيل — حاول مرة أخرى.' };
        stopTraktTimers();
        renderTraktModal();
      }
    }, 1000);

    const pollOnce = async () => {
      if (!tm.open || !tm.authPending || !tm.deviceCode) return;
      if (tm.expiresAt && Date.now() >= tm.expiresAt) {
        tm.authPending = false;
        tm.feedback = { kind: 'err', text: 'انتهت صلاحية رمز التفعيل — حاول مرة أخرى.' };
        stopTraktTimers();
        renderTraktModal();
        return;
      }
      try {
        const res = await postApi('/api/trakt/auth/poll', { device_code: tm.deviceCode });
        if (!tm.open || !tm.authPending) return;
        if (res && res.connected) {
          tm.authPending = false;
          tm.deviceCode = '';
          tm.userCode = '';
          stopTraktTimers();
          state.trakt.connected = true;
          if (res.username) state.trakt.username = String(res.username);
          tm.feedback = { kind: 'ok', text: '✓ تم ربط حساب Trakt (@' + (state.trakt.username || 'user') + ') بنجاح!' };
          updateTraktIndicator();
          notifyToast('✓ تم ربط حساب Trakt بنجاح');
          await runTraktSyncNow({ silentFeedback: true });
          renderTraktModal();
          return;
        }
        if (res && res.slowDown) {
          tm.intervalSec = Math.min(30, tm.intervalSec + 3);
          tm.pollTimer = setTimeout(pollOnce, tm.intervalSec * 1000);
          return;
        }
        if (res && (res.expired || res.denied)) {
          tm.authPending = false;
          stopTraktTimers();
          tm.feedback = {
            kind: 'err',
            text: res.denied ? '❌ تم رفض صلاحية الربط في Trakt.' : '❌ انتهت صلاحية رمز التفعيل — حاول مرة أخرى.'
          };
          renderTraktModal();
          return;
        }
        if (res && res.pending) {
          tm.pollTimer = setTimeout(pollOnce, tm.intervalSec * 1000);
          return;
        }
        if (res && res.error) {
          tm.authPending = false;
          stopTraktTimers();
          tm.feedback = { kind: 'err', text: '❌ ' + res.error };
          renderTraktModal();
          return;
        }
        tm.pollTimer = setTimeout(pollOnce, tm.intervalSec * 1000);
      } catch (_) {
        if (tm.open && tm.authPending) {
          tm.pollTimer = setTimeout(pollOnce, (tm.intervalSec + 2) * 1000);
        }
      }
    };

    tm.pollTimer = setTimeout(pollOnce, tm.intervalSec * 1000);
  }

  async function runTraktSyncNow(opts) {
    const tm = state.traktModal;
    if (tm.syncing) return;
    tm.syncing = true;
    if (!(opts && opts.silentFeedback)) {
      tm.feedback = { kind: 'info', text: '⏳ جاري مزامنة سجل المشاهدة من Trakt.tv...' };
    }
    if (tm.open) renderTraktModal();

    try {
      const res = await postApi('/api/trakt/sync', {});
      tm.syncing = false;
      if (res && res.ok !== false && !res.error) {
        applyTraktPayload(Object.assign({ connected: true, lastSyncAt: Date.now() }, res));
        updateTraktIndicator();
        if (!(opts && opts.silentFeedback)) {
          tm.feedback = { kind: 'ok', text: '✓ تمت مزامنة ' + (state.trakt.watchedCount || 0) + ' عمل مشاهَد من Trakt!' };
          notifyToast('✓ تمت مزامنة سجل Trakt (' + (state.trakt.watchedCount || 0) + ')');
        }
        if (state.mounted) renderCurrentView();
        if (state.details.open) renderDetailsModal();
      } else {
        tm.feedback = { kind: 'err', text: '❌ ' + ((res && res.error) || 'تعذّرت مزامنة Trakt') };
      }
    } catch (_) {
      tm.syncing = false;
      tm.feedback = { kind: 'err', text: '❌ تعذّر الاتصال بـ Trakt للمزامنة' };
    }
    if (tm.open) renderTraktModal();
  }

  async function disconnectTrakt() {
    const tm = state.traktModal;
    if (tm.busy) return;
    tm.busy = true;
    stopTraktTimers();
    renderTraktModal();
    try {
      await postApi('/api/trakt/disconnect', {});
      state.trakt.connected = false;
      state.trakt.username = '';
      state.trakt.lastSyncAt = 0;
      state.trakt.watchedCount = 0;
      state.trakt.watchedMovies = [];
      state.trakt.watchedEpisodes = [];
      state.trakt.watchedMovieSet = new Set();
      state.trakt.watchedEpisodeSet = new Set();
      tm.authPending = false;
      tm.deviceCode = '';
      tm.userCode = '';
      tm.feedback = { kind: 'info', text: 'تم فصل حساب Trakt بنجاح.' };
      updateTraktIndicator();
      notifyToast('تم فصل حساب Trakt');
      if (state.mounted) renderCurrentView();
      if (state.details.open) renderDetailsModal();
    } catch (_) {
      tm.feedback = { kind: 'err', text: '❌ تعذّر فصل حساب Trakt' };
    } finally {
      tm.busy = false;
      renderTraktModal();
    }
  }

  function renderTraktModal() {
    if (!dom.traktBody || !state.traktModal.open) return;
    const tm = state.traktModal;
    const t = state.trakt;
    const fbHtml = tm.feedback
      ? '<div class="stremio-feedback ' + esc(tm.feedback.kind) + '">' + esc(tm.feedback.text) + '</div>'
      : '';

    if (t.connected) {
      const mCount = t.watchedMovieSet ? t.watchedMovieSet.size : 0;
      const eCount = t.watchedEpisodeSet ? t.watchedEpisodeSet.size : 0;
      const totalCnt = Number(t.watchedCount || (mCount + eCount));
      const lastSync = formatRelativeTimeAr(t.lastSyncAt);

      dom.traktBody.innerHTML =
        '<div class="stremio-section-card">' +
          '<div class="stremio-trakt-connected-head">' +
            '<div>' +
              '<span class="stremio-status-pill ok">● متصل بحساب Trakt</span>' +
              '<div class="stremio-trakt-user" dir="ltr">@' + esc(t.username || 'trakt-user') + '</div>' +
            '</div>' +
            (lastSync ? '<span class="stremio-shelf-addon">آخر مزامنة: ' + esc(lastSync) + '</span>' : '') +
          '</div>' +
          '<div class="stremio-trakt-stats">' +
            '<div class="stremio-trakt-stat"><strong>' + mCount + '</strong><span>أفلام مشاهَدة</span></div>' +
            '<div class="stremio-trakt-stat"><strong>' + eCount + '</strong><span>حلقات مشاهَدة</span></div>' +
            '<div class="stremio-trakt-stat"><strong>' + totalCnt + '</strong><span>الإجمالي</span></div>' +
          '</div>' +
          '<div class="stremio-setting-hint">تظهر علامة <strong>✓ شوهد</strong> الخضراء تلقائياً على الأفلام والحلقات المشاهَدة، ويتم تسجيل المشاهدة عند الوصول إلى 80%.</div>' +
          '<div style="display:flex;justify-content:space-between;flex-wrap:wrap;gap:10px;margin-top:4px">' +
            '<button type="button" class="btn" id="stremioTraktSyncBtn"' + (tm.syncing || tm.busy ? ' disabled' : '') + '>' + (tm.syncing ? '⏳ جاري المزامنة...' : '↻ مزامنة الآن') + '</button>' +
            '<button type="button" class="btn ghost" id="stremioTraktDisconnectBtn" style="color:#FF9C96;border-color:rgba(248,81,73,.4)"' + (tm.busy ? ' disabled' : '') + '>🔌 فصل الحساب</button>' +
          '</div>' +
          fbHtml +
        '</div>';

      const sBtn = dom.traktBody.querySelector('#stremioTraktSyncBtn');
      const dBtn = dom.traktBody.querySelector('#stremioTraktDisconnectBtn');
      if (sBtn) sBtn.addEventListener('click', () => runTraktSyncNow());
      if (dBtn) dBtn.addEventListener('click', disconnectTrakt);
      return;
    }

    if (tm.authPending && tm.userCode) {
      const safeVerifyUrl = safeHttpUrl(tm.verificationUrl) || 'https://trakt.tv/activate';
      const rem = tm.expiresAt ? Math.max(0, Math.floor((tm.expiresAt - Date.now()) / 1000)) : 0;
      dom.traktBody.innerHTML =
        '<div class="stremio-section-card" style="align-items:center;text-align:center">' +
          '<div class="stremio-setting-label">أدخل هذا الرمز في موقع Trakt للتفعيل:</div>' +
          '<div class="stremio-trakt-code stremio-selectable" dir="ltr">' + esc(tm.userCode) + '</div>' +
          '<div style="display:flex;flex-wrap:wrap;justify-content:center;gap:8px">' +
            '<a class="btn" href="' + esc(safeVerifyUrl) + '" target="_blank" rel="noopener noreferrer" style="text-decoration:none">🌐 فتح trakt.tv/activate</a>' +
            '<button type="button" class="btn ghost" id="stremioTraktCopyCode">📋 نسخ الرمز</button>' +
          '</div>' +
          '<div class="stremio-status-pill muted">⏳ بانتظار تأكيد التفعيل... <span id="stremioTraktCountdown" style="margin-inline-start:6px">' + (rem > 0 ? ('متبقي ' + esc(formatDurationShort(rem))) : '') + '</span></div>' +
          '<button type="button" class="btn ghost" id="stremioTraktAbortBtn" style="font-size:12px;padding:6px 14px">إلغاء الربط</button>' +
          fbHtml +
        '</div>';

      const cBtn = dom.traktBody.querySelector('#stremioTraktCopyCode');
      const aBtn = dom.traktBody.querySelector('#stremioTraktAbortBtn');
      if (cBtn) cBtn.addEventListener('click', () => copyToClipboard(tm.userCode, '✓ تم نسخ رمز التفعيل'));
      if (aBtn) aBtn.addEventListener('click', () => {
        tm.authPending = false;
        stopTraktTimers();
        tm.feedback = null;
        renderTraktModal();
      });
      return;
    }

    dom.traktBody.innerHTML =
      '<div class="stremio-section-card">' +
        '<div class="stremio-setting-hint">اربط حسابك الاختياري في <strong>Trakt.tv</strong> لمزامنة علامات «شوهد» على الأفلام والحلقات. يمكنك إنشاء Client ID مجاناً من <a href="https://trakt.tv/oauth/applications" target="_blank" rel="noopener noreferrer" style="color:var(--accent)">trakt.tv/oauth/applications</a>.</div>' +
        '<div class="stremio-field">' +
          '<label for="stremioTraktClientId">Trakt Client ID</label>' +
          '<input type="text" dir="ltr" id="stremioTraktClientId" class="stremio-input" placeholder="أدخل Client ID هنا..." value="' + esc(tm.clientId) + '">' +
        '</div>' +
        '<div class="stremio-field">' +
          '<label for="stremioTraktClientSecret">Client Secret (اختياري — حسب إعداد تطبيقك في Trakt)</label>' +
          '<input type="password" dir="ltr" id="stremioTraktClientSecret" class="stremio-input" placeholder="اختياري..." value="' + esc(tm.clientSecret) + '">' +
        '</div>' +
        '<div style="display:flex;justify-content:flex-end;gap:10px;margin-top:4px">' +
          '<button type="button" class="btn" id="stremioTraktConnectBtn"' + (tm.busy ? ' disabled' : '') + '>' + (tm.busy ? '⏳ جاري البدء...' : '🔗 ربط حساب Trakt') + '</button>' +
        '</div>' +
        fbHtml +
      '</div>';

    const connectBtn = dom.traktBody.querySelector('#stremioTraktConnectBtn');
    const cidInput = dom.traktBody.querySelector('#stremioTraktClientId');
    if (connectBtn) connectBtn.addEventListener('click', startTraktDeviceAuth);
    if (cidInput) {
      cidInput.addEventListener('keydown', e => {
        if (e.key === 'Enter') {
          e.preventDefault();
          startTraktDeviceAuth();
        }
      });
    }
  }

  function closeAllModals() {
    closeDownloadModal();
    closeLanSyncModal();
    closeTraktModal();
    closeSettingsModal();
    closeAddonsModal();
    closeDetailsModal();
    closeInPlayerStreams();
  }

  /* ---------- Public Export ---------- */
  window.MyPlyrStremioUI = {
    init,
    onTabActivated,
    openAddonsModal,
    openSettingsModal,
    openDetails,
    openInPlayerStreams,
    closeInPlayerStreams,
    toggleInPlayerStreams,
    openLanSyncModal,
    closeLanSyncModal,
    openTraktModal,
    closeTraktModal,
    refreshContinueWatching,
    closeAllModals,
    refreshState: loadState,
    _helpers: {
      esc,
      safeHttpUrl,
      normalizeTransportUrl,
      formatBytes,
      formatEpCode,
      getAddonCapabilities,
      classifyStreamBadges,
      isExternalOnlyStream,
      pickPreferredSeason,
      extractStreamSeeders,
      extractStreamResolution,
      isDebridOrDirectStream,
      filterAndSortStreams,
      computeStreamFilterCounts,
      streamMatchKey,
      sanitizeSvgElement,
      parsePairingUriPin,
      extractFlatSyncCounts,
      buildTraktWatchedSets
    }
  };

  // Auto-init if #stremioRoot is already present on DOMContentLoaded
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', () => {
      if (document.getElementById('stremioRoot')) init();
    });
  } else if (document.getElementById('stremioRoot')) {
    init();
  }
})();
