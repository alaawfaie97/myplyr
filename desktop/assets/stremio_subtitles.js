/* MyPlyr Desktop — Stremio In-Player Subtitles Drawer (v7.20.0)
 * Translucent cinema-grade side panel right inside the video player (normal + Fullscreen).
 * Unified Off + Embedded Tracks + Stremio Addons Subtitles + Manual IMDb Match + Legacy Tools.
 */
(function (root) {
  'use strict';

  const STYLE_ID = 'stremio-sub-style';
  const BACKDROP_ID = 'stremioSubBackdrop';
  const PANEL_ID = 'stremioSubPanel';
  const MAX_VTT_CACHE = 25;
  const MAX_SESSION_CACHE = 30;

  /* ---------------- Language Normalization & Display Helpers ---------------- */

  const LANG_ALIASES = {
    ar: 'ar', ara: 'ar', arb: 'ar', arabic: 'ar',
    'عربي': 'ar', 'العربية': 'ar', 'العربيه': 'ar',
    en: 'en', eng: 'en', english: 'en',
    'انجليزي': 'en', 'إنجليزي': 'en', 'الإنجليزية': 'en', 'الانجليزية': 'en',
    fr: 'fr', fre: 'fr', fra: 'fr', french: 'fr', 'الفرنسية': 'fr',
    es: 'es', spa: 'es', spanish: 'es', 'الإسبانية': 'es',
    tr: 'tr', tur: 'tr', turkish: 'tr', 'التركية': 'tr',
    de: 'de', ger: 'de', deu: 'de', german: 'de', 'الألمانية': 'de',
    it: 'it', ita: 'it', italian: 'it', 'الإيطالية': 'it',
    ru: 'ru', rus: 'ru', russian: 'ru', 'الروسية': 'ru',
    pt: 'pt', por: 'pt', pob: 'pt', pb: 'pt', portuguese: 'pt', 'البرتغالية': 'pt',
    ko: 'ko', kor: 'ko', korean: 'ko', 'الكورية': 'ko',
    ja: 'ja', jpn: 'ja', japanese: 'ja', 'اليابانية': 'ja',
    zh: 'zh', chi: 'zh', zho: 'zh', chinese: 'zh', 'الصينية': 'zh',
    hi: 'hi', hin: 'hi', hindi: 'hi', 'الهندية': 'hi',
    fa: 'fa', per: 'fa', fas: 'fa', persian: 'fa', farsi: 'fa', 'الفارسية': 'fa',
    ur: 'ur', urd: 'ur', urdu: 'ur', 'الأردية': 'ur',
    nl: 'nl', dut: 'nl', nld: 'nl', dutch: 'nl', 'الهولندية': 'nl',
    pl: 'pl', pol: 'pl', polish: 'pl', 'البولندية': 'pl',
    sv: 'sv', swe: 'sv', swedish: 'sv', 'السويدية': 'sv',
    el: 'el', gre: 'el', ell: 'el', greek: 'el', 'اليونانية': 'el',
    he: 'he', heb: 'he', iw: 'he', hebrew: 'he', 'العبرية': 'he',
    id: 'id', ind: 'id', indonesian: 'id', 'الإندونيسية': 'id',
    ms: 'ms', may: 'ms', msa: 'ms', malay: 'ms', 'الملايوية': 'ms',
    uk: 'uk', ukr: 'uk', ukrainian: 'uk', 'الأوكرانية': 'uk',
    ro: 'ro', rum: 'ro', ron: 'ro', romanian: 'ro', 'الرومانية': 'ro',
    cs: 'cs', cze: 'cs', ces: 'cs', czech: 'cs', 'التشيكية': 'cs',
    hu: 'hu', hun: 'hu', hungarian: 'hu', 'المجرية': 'hu',
    vi: 'vi', vie: 'vi', vietnamese: 'vi', 'الفيتنامية': 'vi',
    th: 'th', tha: 'th', thai: 'th', 'التايلاندية': 'th',
    no: 'no', nor: 'no', nob: 'no', nno: 'no', norwegian: 'no',
    da: 'da', dan: 'da', danish: 'da',
    fi: 'fi', fin: 'fi', finnish: 'fi',
    bg: 'bg', bul: 'bg', bulgarian: 'bg',
    hr: 'hr', hrv: 'hr', croatian: 'hr',
    sr: 'sr', srp: 'sr', serbian: 'sr',
    und: 'und', unknown: 'und'
  };

  const LANG_NAMES_AR = {
    ar: 'العربية',
    en: 'الإنجليزية',
    fr: 'الفرنسية',
    es: 'الإسبانية',
    tr: 'التركية',
    de: 'الألمانية',
    it: 'الإيطالية',
    ru: 'الروسية',
    pt: 'البرتغالية',
    ko: 'الكورية',
    ja: 'اليابانية',
    zh: 'الصينية',
    hi: 'الهندية',
    fa: 'الفارسية',
    ur: 'الأردية',
    nl: 'الهولندية',
    pl: 'البولندية',
    sv: 'السويدية',
    el: 'اليونانية',
    he: 'العبرية',
    id: 'الإندونيسية',
    ms: 'الملايوية',
    uk: 'الأوكرانية',
    ro: 'الرومانية',
    cs: 'التشيكية',
    hu: 'المجرية',
    vi: 'الفيتنامية',
    th: 'التايلاندية',
    no: 'النرويجية',
    da: 'الدنماركية',
    fi: 'الفنلندية',
    bg: 'البلغارية',
    hr: 'الكرواتية',
    sr: 'الصربية',
    und: 'غير محددة'
  };

  function esc(value) {
    return String(value == null ? '' : value).replace(/[&<>"'`]/g, function (c) {
      switch (c) {
        case '&': return '&amp;';
        case '<': return '&lt;';
        case '>': return '&gt;';
        case '"': return '&quot;';
        case "'": return '&#39;';
        case '`': return '&#96;';
        default: return c;
      }
    });
  }

  function isSafeHttpUrl(url) {
    if (typeof url !== 'string') return false;
    const trimmed = url.trim();
    return /^https?:\/\/[^\s"'<>]+$/i.test(trimmed);
  }

  function normalizeLangCode(raw) {
    if (raw == null) return 'und';
    const s = String(raw).trim().toLowerCase().replace(/_/g, '-');
    if (!s) return 'und';
    if (Object.prototype.hasOwnProperty.call(LANG_ALIASES, s)) {
      return LANG_ALIASES[s];
    }
    const base = s.split(/[\s\-\(\)\[\]\/]+/)[0];
    if (base && Object.prototype.hasOwnProperty.call(LANG_ALIASES, base)) {
      return LANG_ALIASES[base];
    }
    if (s.includes('arab') || s.includes('عرب')) return 'ar';
    if (s.includes('engl') || s.includes('انجليز') || s.includes('إنجليز')) return 'en';
    return base || 'und';
  }

  function displayLangArabic(code) {
    const norm = normalizeLangCode(code);
    if (Object.prototype.hasOwnProperty.call(LANG_NAMES_AR, norm)) {
      return LANG_NAMES_AR[norm];
    }
    const raw = String(code || '').trim();
    return raw ? raw.toUpperCase() : 'غير محددة';
  }

  function rankSubtitles(subtitles) {
    if (!Array.isArray(subtitles) || !subtitles.length) return [];
    const seenUrls = new Set();
    const normalized = [];

    for (let i = 0; i < subtitles.length; i++) {
      const item = subtitles[i];
      if (!item || typeof item !== 'object') continue;
      const url = typeof item.url === 'string' ? item.url.trim() : '';
      if (!url) continue;
      if (seenUrls.has(url)) continue;
      seenUrls.add(url);

      const normLang = normalizeLangCode(item.normalizedLang || item.lang);
      const displayAr = (typeof item.displayLangAr === 'string' && item.displayLangAr.trim())
        ? item.displayLangAr.trim()
        : displayLangArabic(normLang);
      const isInline = Boolean(item.isInline);
      const addonName = (typeof item.addonName === 'string' && item.addonName.trim())
        ? item.addonName.trim()
        : (isInline ? 'مرفقة بالرابط' : 'Stremio');
      const rawLabel = typeof item.label === 'string' ? item.label.trim() : '';

      normalized.push({
        id: item.id != null ? String(item.id) : ('sub-' + i),
        url: url,
        lang: item.lang != null ? String(item.lang) : normLang,
        normalizedLang: normLang,
        displayLangAr: displayAr,
        addonId: item.addonId != null ? String(item.addonId) : '',
        addonName: addonName,
        label: rawLabel,
        isInline: isInline,
        _origIdx: i
      });
    }

    function groupPriority(lang) {
      if (lang === 'ar') return 0;
      if (lang === 'en') return 1;
      return 2;
    }

    normalized.sort(function (a, b) {
      const ga = groupPriority(a.normalizedLang);
      const gb = groupPriority(b.normalizedLang);
      if (ga !== gb) return ga - gb;
      return a._origIdx - b._origIdx;
    });

    const perLangCounter = Object.create(null);
    return normalized.map(function (item, idx) {
      const lKey = item.normalizedLang || 'und';
      perLangCounter[lKey] = (perLangCounter[lKey] || 0) + 1;
      return {
        id: item.id,
        url: item.url,
        lang: item.lang,
        normalizedLang: item.normalizedLang,
        displayLangAr: item.displayLangAr,
        addonId: item.addonId,
        addonName: item.addonName,
        label: item.label,
        isInline: item.isInline,
        langRank: perLangCounter[lKey],
        globalRank: idx + 1
      };
    });
  }

  function computeCounts(subtitles) {
    const list = Array.isArray(subtitles) ? subtitles : [];
    let ar = 0;
    let en = 0;
    for (let i = 0; i < list.length; i++) {
      const s = list[i];
      if (!s) continue;
      const code = normalizeLangCode(s.normalizedLang || s.lang);
      if (code === 'ar') ar++;
      else if (code === 'en') en++;
    }
    const all = list.length;
    return { ar: ar, en: en, all: all, other: Math.max(0, all - ar - en) };
  }

  function pickDefaultFilter(subtitles, preferredLang) {
    const counts = computeCounts(subtitles);
    const pref = String(preferredLang || 'ar').trim().toLowerCase();
    if (pref === 'all') return 'all';
    if (pref === 'en' || pref === 'eng' || pref === 'english') {
      if (counts.en > 0) return 'en';
      if (counts.ar > 0) return 'ar';
      return 'all';
    }
    return counts.ar > 0 ? 'ar' : 'all';
  }

  function filterSubtitles(subtitles, filter) {
    const list = Array.isArray(subtitles) ? subtitles : [];
    const f = String(filter || 'all').trim().toLowerCase();
    if (f === 'ar') {
      return list.filter(function (s) {
        return s && normalizeLangCode(s.normalizedLang || s.lang) === 'ar';
      });
    }
    if (f === 'en') {
      return list.filter(function (s) {
        return s && normalizeLangCode(s.normalizedLang || s.lang) === 'en';
      });
    }
    return list.slice();
  }

  function parsePositiveInt(val) {
    if (val === null || val === undefined || val === '') return null;
    const n = parseInt(String(val).replace(/[^\d]/g, ''), 10);
    return Number.isFinite(n) && n > 0 ? n : null;
  }

  function parseSeasonEpisodeFromText(raw) {
    const empty = { season: null, episode: null, combined: false };
    if (raw === null || raw === undefined) return empty;
    const text = String(raw).trim().replace(/\.(?:mkv|mp4|avi|webm|mov|m4v|ts|m2ts|flv|wmv|mpg|mpeg)$/i, '');
    if (!text) return empty;

    let m = text.match(/(?:^|[\s._\-\[(|])s(\d{1,2})\s*[._\-\s]?e(\d{1,3})(?:$|[\s._\-\])|])/i);
    if (m) {
      return { season: parsePositiveInt(m[1]), episode: parsePositiveInt(m[2]), combined: true };
    }
    m = text.match(/(?:^|[\s._\-\[(|])(\d{1,2})x(\d{1,3})(?:$|[\s._\-\])|])/i);
    if (m) {
      return { season: parsePositiveInt(m[1]), episode: parsePositiveInt(m[2]), combined: true };
    }
    m = text.match(/(?:الموسم|موسم|(?:^|[\s—–\-|])م)\s*(\d{1,2})\s*(?:[-–—|/،,\s]*)(?:الحلقة|حلقة|ح)\s*(\d{1,3})/);
    if (m) {
      return { season: parsePositiveInt(m[1]), episode: parsePositiveInt(m[2]), combined: true };
    }

    const sm = text.match(/(?:الموسم|موسم|(?:—|–|\s)م)\s*(\d{1,2})(?=$|[\s._\-\])|])/) ||
      text.match(/\bseason\s*(\d{1,2})\b/i);
    const em = text.match(/(?:الحلقة|حلقة)\s*(\d{1,3})(?=$|[\s._\-\])|])/) ||
      text.match(/\b(?:episode|ep\.?)\s*(\d{1,3})\b/i);
    return {
      season: sm ? parsePositiveInt(sm[1]) : null,
      episode: em ? parsePositiveInt(em[1]) : null,
      combined: false
    };
  }

  function extractSeasonEpisode(playback, target) {
    const p = playback || {};
    const t = target || {};
    if ((t.forceType || t.type) === 'movie' &&
        (t.season == null || t.season === '') &&
        (t.episode == null || t.episode === '')) {
      return { season: null, episode: null, code: '' };
    }

    const rawSeason = (t.season != null && t.season !== '') ? t.season : p.season;
    const rawEp = (t.episode != null && t.episode !== '')
      ? t.episode
      : ((p.ep != null && p.ep !== '') ? p.ep : p.episode);

    let season = parsePositiveInt(rawSeason);
    let episode = null;
    if (rawEp != null && rawEp !== '') {
      const epParsed = parseSeasonEpisodeFromText(rawEp);
      if (epParsed.combined) {
        if (season == null && epParsed.season != null) season = epParsed.season;
        episode = epParsed.episode;
      } else {
        episode = parsePositiveInt(rawEp);
      }
    }

    const cid = String(t.contentId || p.stremioId || '');
    if ((season == null || episode == null) && cid.includes(':')) {
      const parts = cid.split(':');
      if (parts.length >= 3) {
        const s = parsePositiveInt(parts[1]);
        const e = parsePositiveInt(parts[2]);
        if (season == null && s != null) season = s;
        if (episode == null && e != null) episode = e;
      }
    }

    if (season == null || episode == null) {
      const candidates = [p.filename, p.title, p.epTitle, p.series, t.matchedTitle];
      for (let i = 0; i < candidates.length; i++) {
        const cand = candidates[i];
        if (cand == null || String(cand).trim() === '') continue;
        const parsed = parseSeasonEpisodeFromText(cand);
        if (season == null && parsed.season != null) season = parsed.season;
        if (episode == null && parsed.episode != null) episode = parsed.episode;
        if (season != null && episode != null) break;
      }
    }

    let code = '';
    if (season != null && episode != null) {
      code = 'S' + String(season).padStart(2, '0') + 'E' + String(episode).padStart(2, '0');
    } else if (episode != null) {
      code = 'E' + String(episode).padStart(2, '0');
    }
    return { season: season, episode: episode, code: code };
  }

  function buildSessionCacheKey(playback, override) {
    const p = playback || {};
    const o = override || {};
    const se = extractSeasonEpisode(p, o);
    const idPart = String(o.forceImdbId || o.imdbId || p.stremioId || '').trim().toLowerCase();
    const typePart = String(o.forceType || o.type || p.stremioType || '').trim().toLowerCase();
    const hashPart = String(p.videoHash || '').trim().toLowerCase();
    const sizePart = p.videoSize ? String(p.videoSize) : '';
    const filePart = String(p.filename || '').trim().toLowerCase();
    const titlePart = String(p.series || p.title || '').trim().toLowerCase();
    const urlPart = (!idPart && !titlePart && !filePart) ? String(p.url || '').trim() : '';

    return [
      't=' + typePart,
      'id=' + idPart,
      's=' + (se.season != null ? se.season : ''),
      'e=' + (se.episode != null ? se.episode : ''),
      'h=' + hashPart,
      'sz=' + sizePart,
      'f=' + filePart,
      'ti=' + titlePart,
      'u=' + urlPart
    ].join('|');
  }

  function formatMatchPill(target, playback) {
    const t = target || null;
    const p = playback || {};
    const se = extractSeasonEpisode(p, t);
    if (t && (t.matchedTitle || t.imdbId)) {
      const parts = [];
      let name = String(t.matchedTitle || '').trim();
      if (name && t.year && !name.includes(String(t.year))) {
        name += ' (' + String(t.year).trim() + ')';
      }
      if (name) parts.push(name);
      if (se.code && (t.type === 'series' || !t.type)) {
        parts.push(se.code);
      }
      if (t.imdbId) parts.push(String(t.imdbId).trim());
      return parts.join(' · ') || 'تمت المطابقة';
    }
    if (p.stremioId) {
      const parts = [];
      if (p.series || p.title) parts.push(String(p.series || p.title).trim());
      if (se.code) parts.push(se.code);
      parts.push(String(p.stremioId).trim().split(':')[0]);
      return parts.join(' · ');
    }
    return 'لم يُطابق تلقائياً';
  }

  function cleanTitleForSearch(raw) {
    let s = String(raw || '').trim();
    if (!s) return '';
    s = s.replace(/\.[a-z0-9]{2,4}$/i, '');
    s = s.replace(/\[[^\]]*\]|\([^\)]*(?:1080p|720p|2160p|4k|web|bluray|hdtv|x264|x265|hevc)[^\)]*\)/gi, ' ');
    s = s.replace(/\bS\d{1,2}\s*E\d{1,3}\b.*$/i, '');
    s = s.replace(/\b\d{1,2}x\d{1,3}\b.*$/i, '');
    s = s.replace(/(?:الموسم|موسم|الحلقة|حلقة|ح)\s*\d+.*$/i, '');
    s = s.replace(/\b(?:2160p|1080p|720p|480p|4k|uhd|hdr10?|dv|web[-.\s]?dl|webrip|bluray|bdrip|brrip|hdtv|x264|x265|h\.?264|h\.?265|hevc|aac|ac3|dts|10bit|remux|proper|repack)\b.*$/i, '');
    s = s.replace(/[._]+/g, ' ').replace(/[\-\|]+$/g, '').replace(/\s{2,}/g, ' ').trim();
    return s;
  }

  function normalizeCandidate(c) {
    if (!c || typeof c !== 'object') return null;
    const imdbId = String(c.imdbId || c.id || '').trim();
    const title = String(c.matchedTitle || c.name || c.title || imdbId || '').trim();
    if (!imdbId && !title) return null;
    const year = String(c.year || c.releaseInfo || '').trim();
    const type = String(c.type || '').trim().toLowerCase() === 'series' ? 'series' : 'movie';
    const poster = isSafeHttpUrl(c.poster) ? c.poster.trim() : '';
    return {
      raw: c,
      imdbId: imdbId,
      title: title,
      year: year,
      type: type,
      poster: poster
    };
  }

  const HELPERS = {
    esc: esc,
    isSafeHttpUrl: isSafeHttpUrl,
    normalizeLangCode: normalizeLangCode,
    displayLangArabic: displayLangArabic,
    rankSubtitles: rankSubtitles,
    computeCounts: computeCounts,
    pickDefaultFilter: pickDefaultFilter,
    filterSubtitles: filterSubtitles,
    buildSessionCacheKey: buildSessionCacheKey,
    parseSeasonEpisodeFromText: parseSeasonEpisodeFromText,
    extractSeasonEpisode: extractSeasonEpisode,
    formatMatchPill: formatMatchPill,
    cleanTitleForSearch: cleanTitleForSearch
  };

  /* ---------------- Browser Environment Guard ---------------- */

  if (typeof document === 'undefined' || typeof window === 'undefined') {
    const exported = { _helpers: HELPERS };
    if (typeof module !== 'undefined' && module.exports) {
      module.exports = exported;
    }
    return;
  }

  /* ---------------- Scoped Fallback Stylesheet ----------------
   * Prepended before /assets/stremio.css so stremio.css seamlessly takes precedence
   * while guaranteeing full cinema styling even standalone.
   */

  const FALLBACK_CSS = `
.stremio-sub-backdrop[hidden],
.stremio-sub-panel[hidden],
.stremio-sub-search-box[hidden],
.stremio-sub-status[hidden]{display:none!important}
.stremio-sub-backdrop{
  position:absolute;inset:0;z-index:64;
  background:rgba(4,6,12,0.22);
  direction:rtl;font-family:'Segoe UI',Tahoma,Arial,sans-serif;
  color:var(--text,#E6EDF3);
}
.stremio-sub-panel{
  position:absolute;top:56px;bottom:64px;inset-inline-end:14px;
  width:min(388px,calc(100% - 28px));z-index:65;
  display:flex;flex-direction:column;
  background:rgba(12,14,22,0.88);
  -webkit-backdrop-filter:blur(18px) saturate(140%);
  backdrop-filter:blur(18px) saturate(140%);
  border:1px solid rgba(255,255,255,0.14);border-radius:16px;
  box-shadow:0 20px 54px rgba(0,0,0,0.72);
  overflow:hidden;direction:rtl;text-align:right;
  opacity:0;transform:translateX(-14px);pointer-events:none;
  transition:opacity .18s ease,transform .2s cubic-bezier(.2,.8,.2,1);
}
.stremio-sub-panel.open{opacity:1;transform:translateX(0);pointer-events:auto}
@keyframes stremioSubSpin{to{transform:rotate(360deg)}}
@keyframes stremioSubPulse{0%,100%{opacity:.4}50%{opacity:.85}}
.stremio-sub-header{
  display:flex;align-items:center;justify-content:space-between;gap:8px;
  padding:12px 14px 10px;border-bottom:1px solid rgba(255,255,255,0.1);
  background:rgba(15,21,36,0.68);flex-shrink:0;
}
.stremio-sub-title{display:flex;align-items:center;gap:7px;font-size:15px;font-weight:800;color:#fff;margin:0}
.stremio-sub-title-count{
  font-size:11px;font-weight:800;padding:2px 8px;border-radius:999px;
  background:rgba(255,109,46,0.2);color:var(--accent,#FF6D2E);
  border:1px solid rgba(255,109,46,0.35);
}
.stremio-sub-header-actions{display:flex;align-items:center;gap:6px}
.stremio-sub-icon-btn{
  width:30px;height:30px;border-radius:9px;
  border:1px solid rgba(255,255,255,0.13);background:rgba(255,255,255,0.06);
  color:#E6EDF3;font-size:13px;cursor:pointer;
  display:inline-flex;align-items:center;justify-content:center;
}
.stremio-sub-icon-btn:hover{background:rgba(255,109,46,0.2);border-color:var(--accent,#FF6D2E);color:#fff}
.stremio-sub-match{
  display:flex;align-items:center;justify-content:space-between;gap:8px;
  padding:8px 14px;background:rgba(255,255,255,0.035);
  border-bottom:1px solid rgba(255,255,255,0.08);flex-shrink:0;
}
.stremio-sub-match-left{display:flex;align-items:center;gap:7px;min-width:0;flex:1}
.stremio-sub-match-dot{width:8px;height:8px;border-radius:50%;flex-shrink:0;background:#8B949E}
.stremio-sub-match-dot.matched{background:var(--ok,#3FB950);box-shadow:0 0 8px rgba(63,185,80,0.65)}
.stremio-sub-match-dot.unmatched{background:#F0A830}
.stremio-sub-match-pill{
  font-size:11.5px;color:#D2DCF0;min-width:0;flex:1;
  overflow:hidden;text-overflow:ellipsis;white-space:nowrap;
}
.stremio-sub-match-btn{
  background:rgba(123,91,245,0.18);border:1px solid rgba(123,91,245,0.45);
  color:#D6CCFF;padding:4px 10px;border-radius:8px;font-size:11px;font-weight:700;
  cursor:pointer;white-space:nowrap;flex-shrink:0;
}
.stremio-sub-match-btn:hover{background:rgba(123,91,245,0.34);color:#fff}
.stremio-sub-search-box{
  padding:10px 14px;background:rgba(9,13,22,0.78);
  border-bottom:1px solid rgba(255,255,255,0.1);
  display:flex;flex-direction:column;gap:8px;flex-shrink:0;
}
.stremio-sub-search-row{display:flex;gap:6px;align-items:center}
.stremio-sub-search-input{
  flex:1;min-width:0;background:var(--card,#141B2D);
  border:1px solid rgba(255,255,255,0.14);border-radius:9px;
  padding:7px 10px;color:#E6EDF3;font-size:12.5px;outline:none;
  -webkit-user-select:text;user-select:text;
}
.stremio-sub-search-input:focus{border-color:var(--accent,#FF6D2E)}
.stremio-sub-search-go{
  background:var(--accent,#FF6D2E);border:none;color:#fff;
  border-radius:9px;padding:7px 12px;font-size:12px;font-weight:700;cursor:pointer;flex-shrink:0;
}
.stremio-sub-search-go:hover{filter:brightness(1.1)}
.stremio-sub-search-opts{display:flex;align-items:center;justify-content:space-between;gap:6px;flex-wrap:wrap}
.stremio-sub-type-pills{display:flex;gap:4px}
.stremio-sub-type-pill{
  background:rgba(255,255,255,0.06);border:1px solid rgba(255,255,255,0.12);
  color:#9BA8BC;border-radius:7px;padding:3px 8px;font-size:11px;font-weight:600;cursor:pointer;
}
.stremio-sub-type-pill.active{background:rgba(255,109,46,0.22);border-color:var(--accent,#FF6D2E);color:#fff}
.stremio-sub-se-inputs{display:flex;align-items:center;gap:5px;font-size:11px;color:#8B949E}
.stremio-sub-se-input{
  width:46px;background:var(--card,#141B2D);border:1px solid rgba(255,255,255,0.14);
  color:#fff;border-radius:7px;padding:3px 6px;font-size:11.5px;text-align:center;outline:none;
  -webkit-user-select:text;user-select:text;
}
.stremio-sub-se-input:focus{border-color:var(--accent,#FF6D2E)}
.stremio-sub-search-results{display:flex;flex-direction:column;gap:5px;max-height:175px;overflow-y:auto}
.stremio-sub-candidate{
  display:flex;align-items:center;gap:9px;padding:7px 9px;border-radius:9px;
  background:rgba(20,27,45,0.82);border:1px solid rgba(255,255,255,0.08);
  color:#E6EDF3;font-size:12px;cursor:pointer;text-align:right;width:100%;
}
.stremio-sub-candidate:hover{border-color:var(--accent,#FF6D2E);background:rgba(255,109,46,0.14)}
.stremio-sub-cand-poster{width:30px;height:44px;object-fit:cover;border-radius:6px;background:rgba(255,255,255,0.08);flex-shrink:0}
.stremio-sub-cand-info{flex:1;min-width:0;display:flex;flex-direction:column;gap:2px}
.stremio-sub-cand-title{font-size:12.5px;font-weight:700;color:#fff;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.stremio-sub-cand-meta{font-size:10.5px;color:#8B949E;display:flex;gap:6px;align-items:center}
.stremio-sub-chips{display:flex;align-items:center;gap:6px;padding:10px 14px 8px;flex-wrap:wrap;flex-shrink:0}
.stremio-sub-chip{
  flex:1;justify-content:center;background:rgba(255,255,255,0.06);
  border:1px solid rgba(255,255,255,0.12);color:#8B949E;
  padding:5px 10px;border-radius:999px;font-size:11.5px;font-weight:700;
  cursor:pointer;display:inline-flex;align-items:center;gap:5px;
}
.stremio-sub-chip.active{background:var(--accent,#FF6D2E);border-color:var(--accent,#FF6D2E);color:#fff}
.stremio-sub-chip-count{font-size:10.5px;opacity:.92}
.stremio-sub-status{
  padding:7px 14px;font-size:11.5px;line-height:1.45;
  border-bottom:1px solid rgba(255,255,255,0.08);flex-shrink:0;
}
.stremio-sub-status.ok{background:rgba(63,185,80,0.15);color:#7EE787}
.stremio-sub-status.err{background:rgba(248,81,73,0.17);color:#FFA198}
.stremio-sub-status.info{background:rgba(255,109,46,0.13);color:#FFB38E}
.stremio-sub-list{
  flex:1;min-height:0;overflow-y:auto;padding:6px 12px 12px;
  display:flex;flex-direction:column;gap:8px;
}
.stremio-sub-list::-webkit-scrollbar{width:6px}
.stremio-sub-list::-webkit-scrollbar-thumb{background:rgba(255,255,255,0.18);border-radius:999px}
.stremio-sub-section{display:flex;flex-direction:column;gap:5px}
.stremio-sub-section-title{
  display:flex;align-items:center;justify-content:space-between;
  font-size:11px;font-weight:800;color:#8B949E;padding:6px 4px 2px;
}
.stremio-sub-sec-badge{
  font-size:10px;padding:1px 7px;border-radius:999px;
  background:rgba(255,255,255,0.07);color:#B9C4D4;
}
.stremio-sub-row{
  display:flex;align-items:center;gap:9px;padding:9px 11px;border-radius:11px;
  background:rgba(20,27,45,0.72);border:1px solid rgba(255,255,255,0.08);
  color:#E6EDF3;font-size:12.5px;cursor:pointer;text-align:right;width:100%;
}
.stremio-sub-row:hover{border-color:rgba(255,109,46,0.55);background:rgba(28,38,64,0.9)}
.stremio-sub-row.active{background:rgba(255,109,46,0.2);border-color:var(--accent,#FF6D2E);color:#fff}
.stremio-sub-row.loading{opacity:.82;cursor:wait}
.stremio-sub-rank{
  min-width:28px;height:22px;padding:0 5px;border-radius:7px;
  background:rgba(255,255,255,0.09);color:var(--accent,#FF6D2E);
  font-size:11px;font-weight:800;display:inline-flex;align-items:center;justify-content:center;
  flex-shrink:0;direction:ltr;
}
.stremio-sub-row.active .stremio-sub-rank{background:var(--accent,#FF6D2E);color:#fff}
.stremio-sub-row-main{flex:1;min-width:0;display:flex;flex-direction:column;gap:3px}
.stremio-sub-lang{font-size:12.5px;font-weight:700;display:flex;align-items:center;gap:6px;flex-wrap:wrap}
.stremio-sub-source{
  font-size:10.5px;font-weight:600;color:#C7BAFF;
  background:rgba(123,91,245,0.18);border:1px solid rgba(123,91,245,0.34);
  padding:1px 7px;border-radius:999px;max-width:160px;
  white-space:nowrap;overflow:hidden;text-overflow:ellipsis;
}
.stremio-sub-source.inline{background:rgba(63,185,80,0.15);color:#7EE787;border-color:rgba(63,185,80,0.34)}
.stremio-sub-source.embedded{background:rgba(88,166,255,0.15);color:#9ECBFF;border-color:rgba(88,166,255,0.3)}
.stremio-sub-label{font-size:11px;color:#8B949E;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.stremio-sub-check{font-size:14px;font-weight:800;color:var(--ok,#3FB950);flex-shrink:0}
.stremio-sub-spinner{
  width:15px;height:15px;border:2px solid rgba(255,255,255,0.22);
  border-top-color:var(--accent,#FF6D2E);border-radius:50%;
  animation:stremioSubSpin .7s linear infinite;flex-shrink:0;
}
.stremio-sub-skeleton{
  height:46px;border-radius:11px;
  background:linear-gradient(90deg,rgba(255,255,255,0.04),rgba(255,255,255,0.1),rgba(255,255,255,0.04));
  animation:stremioSubPulse 1.3s ease-in-out infinite;
}
.stremio-sub-empty{
  text-align:center;padding:16px 12px;border-radius:12px;
  background:rgba(255,255,255,0.035);border:1px dashed rgba(255,255,255,0.13);
  color:#8B949E;font-size:12px;line-height:1.65;
  display:flex;flex-direction:column;align-items:center;gap:9px;
}
.stremio-sub-empty-actions{display:flex;gap:7px;flex-wrap:wrap;justify-content:center}
.stremio-sub-empty-btn{
  background:rgba(255,109,46,0.16);border:1px solid rgba(255,109,46,0.38);
  color:#FFB38E;border-radius:9px;padding:6px 11px;font-size:11.5px;font-weight:700;cursor:pointer;
}
.stremio-sub-empty-btn:hover{background:var(--accent,#FF6D2E);color:#fff;border-color:var(--accent,#FF6D2E)}
.stremio-sub-muted{font-size:11.5px;color:#7D8A9E;padding:5px 6px}
.stremio-sub-tools{
  display:flex;flex-wrap:wrap;gap:6px;padding:10px 12px;
  border-top:1px solid rgba(255,255,255,0.1);background:rgba(9,13,22,0.78);flex-shrink:0;
}
.stremio-sub-tool-btn{
  background:rgba(255,255,255,0.06);border:1px solid rgba(255,255,255,0.11);
  color:#D2DAE6;padding:5px 9px;border-radius:8px;font-size:11px;font-weight:600;
  cursor:pointer;display:inline-flex;align-items:center;gap:4px;white-space:nowrap;
}
.stremio-sub-tool-btn:hover{border-color:var(--accent,#FF6D2E);background:rgba(255,109,46,0.16);color:#fff}
`;

  function ensureFallbackStyle() {
    if (document.getElementById(STYLE_ID)) return;
    const styleEl = document.createElement('style');
    styleEl.id = STYLE_ID;
    styleEl.textContent = FALLBACK_CSS;
    const head = document.head || document.documentElement;
    if (head.firstChild) {
      head.insertBefore(styleEl, head.firstChild);
    } else {
      head.appendChild(styleEl);
    }
  }

  /* ---------------- Host & API Bridges ---------------- */

  function getHost() {
    return window.MyPlyrStremioHost || null;
  }

  async function postApi(path, body) {
    if (typeof window.api === 'function') {
      return window.api(path, body || {});
    }
    const match = document.cookie.match(/(?:^|; )myplyr_t=([^;]+)/);
    const resp = await fetch(path, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-MyPlyr-Token': match ? match[1] : ''
      },
      body: JSON.stringify(body || {})
    });
    return resp.json();
  }

  function safePlayback() {
    const host = getHost();
    if (host && typeof host.getCurrentPlayback === 'function') {
      try {
        const pb = host.getCurrentPlayback();
        if (pb && typeof pb === 'object') return pb;
      } catch (e) { /* ignore */ }
    }
    return {
      active: false,
      url: '',
      title: '',
      series: '',
      season: '',
      ep: '',
      stremioId: '',
      stremioType: '',
      videoHash: '',
      videoSize: 0,
      filename: '',
      inlineSubs: [],
      duration: 0,
      isLive: false,
      activeSubMode: 'off',
      activeSubTrackIndex: null,
      activeStremioSubUrl: '',
      activeSubLabel: ''
    };
  }

  function resolveMountContainer() {
    const fs = document.fullscreenElement || document.webkitFullscreenElement || null;
    if (fs && !/^(VIDEO|IMG|IFRAME|AUDIO|CANVAS)$/i.test(fs.tagName)) {
      return fs;
    }
    const host = getHost();
    if (host && typeof host.getPlayerContainer === 'function') {
      try {
        const elNode = host.getPlayerContainer();
        if (elNode && elNode.nodeType === 1) return elNode;
      } catch (e) { /* ignore */ }
    }
    return (
      document.getElementById('playerWrap') ||
      document.querySelector('#player .vwrap') ||
      document.getElementById('player') ||
      document.body
    );
  }

  function updateHostBadge(count) {
    const host = getHost();
    if (host && typeof host.setBadgeCount === 'function') {
      try {
        host.setBadgeCount(Math.max(0, Number(count) || 0));
      } catch (e) { /* ignore */ }
    }
  }

  /* ---------------- Bounded Caches ---------------- */

  const sessionCache = new Map(); // cacheKey -> { target, subtitles, subtitleAddonCount, ts }
  const inFlightFetches = new Map(); // cacheKey -> Promise
  const vttCache = new Map(); // url -> { vtt, srt, label, lang }

  function putBounded(map, key, val, limit) {
    if (map.has(key)) map.delete(key);
    map.set(key, val);
    while (map.size > limit) {
      const oldestKey = map.keys().next().value;
      map.delete(oldestKey);
    }
  }

  /* ---------------- Module State ---------------- */

  const state = {
    open: false,
    playback: null,
    cacheKey: '',
    manualOverride: null, // { forceImdbId, forceType, season, episode, target }
    target: null,
    subtitles: [],
    subtitleAddonCount: null,
    stremioLoading: false,
    stremioError: '',
    embeddedTracks: [],
    embeddedLoading: false,
    embeddedLoadedForUrl: '',
    filter: 'ar',
    filterTouchedByUser: false,
    activeMode: 'off', // 'off' | 'embedded' | 'stremio' | 'external'
    activeTrackIndex: null,
    activeStremioUrl: '',
    activeSubLabel: '',
    loadingEmbeddedIndex: null,
    loadingStremioUrl: '',
    statusText: '',
    statusKind: 'info', // 'ok' | 'err' | 'info'
    statusTimer: null,
    searchOpen: false,
    searchQuery: '',
    searchType: '', // '' | 'movie' | 'series'
    searchSeason: '',
    searchEpisode: '',
    searchLoading: false,
    searchError: '',
    searchResults: [],
    searchHasQueried: false,
    fetchGen: 0,
    applyGen: 0,
    searchGen: 0,
    settingsLoaded: false,
    settingsPromise: null,
    settings: {
      autoFetchSubs: true,
      preferredSubLang: 'ar'
    }
  };

  /* ---------------- Settings Loader ---------------- */

  async function ensureSettings() {
    if (state.settingsLoaded) return state.settings;
    if (state.settingsPromise) return state.settingsPromise;
    state.settingsPromise = (async function () {
      try {
        const res = await postApi('/api/stremio/state', {});
        if (res && res.settings && typeof res.settings === 'object') {
          if (typeof res.settings.autoFetchSubs === 'boolean') {
            state.settings.autoFetchSubs = res.settings.autoFetchSubs;
          }
          if (typeof res.settings.preferredSubLang === 'string' && res.settings.preferredSubLang) {
            state.settings.preferredSubLang = res.settings.preferredSubLang;
          }
        }
      } catch (e) {
        /* keep sensible defaults */
      } finally {
        state.settingsLoaded = true;
        state.settingsPromise = null;
      }
      return state.settings;
    })();
    return state.settingsPromise;
  }

  /* ---------------- DOM Construction ---------------- */

  let dom = null;

  function el(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined && text !== null) node.textContent = String(text);
    return node;
  }

  function setStatus(text, kind, autoClearMs) {
    if (state.statusTimer) {
      clearTimeout(state.statusTimer);
      state.statusTimer = null;
    }
    state.statusText = text || '';
    state.statusKind = kind || 'info';
    renderStatus();
    if (text && autoClearMs > 0) {
      state.statusTimer = setTimeout(function () {
        state.statusText = '';
        state.statusTimer = null;
        renderStatus();
      }, autoClearMs);
    }
  }

  function buildDom() {
    if (dom) return dom;
    ensureFallbackStyle();

    const backdrop = el('div', 'stremio-sub-backdrop');
    backdrop.id = BACKDROP_ID;
    backdrop.hidden = true;
    backdrop.setAttribute('role', 'presentation');

    const panel = el('aside', 'stremio-sub-panel');
    panel.id = PANEL_ID;
    panel.hidden = true;
    panel.setAttribute('role', 'dialog');
    panel.setAttribute('aria-label', 'الترجمات');

    // Prevent clicks inside the backdrop/panel from toggling video play/pause or fullscreen
    backdrop.addEventListener('click', function (e) {
      e.stopPropagation();
      if (e.target === backdrop) close();
    });
    backdrop.addEventListener('dblclick', function (e) {
      e.stopPropagation();
    });
    panel.addEventListener('click', function (e) {
      e.stopPropagation();
    });
    panel.addEventListener('dblclick', function (e) {
      e.stopPropagation();
    });

    /* Header (horizontal row matching stremio.css) */
    const header = el('div', 'stremio-sub-header');
    const titleWrap = el('div', 'stremio-sub-title');
    titleWrap.appendChild(el('span', '', '💬 الترجمات'));
    const titleCount = el('span', 'stremio-sub-title-count', '0');
    titleCount.style.display = 'none';
    titleWrap.appendChild(titleCount);

    const headActions = el('div', 'stremio-sub-header-actions');
    const refreshBtn = el('button', 'stremio-sub-icon-btn', '↻');
    refreshBtn.type = 'button';
    refreshBtn.title = 'تحديث الترجمات';
    refreshBtn.setAttribute('aria-label', 'تحديث الترجمات');
    refreshBtn.addEventListener('click', function () {
      refreshAll();
    });

    const closeBtn = el('button', 'stremio-sub-icon-btn', '✕');
    closeBtn.type = 'button';
    closeBtn.title = 'إغلاق (Esc)';
    closeBtn.setAttribute('aria-label', 'إغلاق');
    closeBtn.addEventListener('click', function () {
      close();
    });

    headActions.appendChild(refreshBtn);
    headActions.appendChild(closeBtn);
    header.appendChild(titleWrap);
    header.appendChild(headActions);
    panel.appendChild(header);

    /* Resolved Match Bar */
    const matchBar = el('div', 'stremio-sub-match');
    const matchLeft = el('div', 'stremio-sub-match-left');
    const matchDot = el('span', 'stremio-sub-match-dot');
    const matchText = el('div', 'stremio-sub-match-pill', 'جاري المطابقة…');
    matchLeft.appendChild(matchDot);
    matchLeft.appendChild(matchText);

    const matchBtn = el('button', 'stremio-sub-match-btn', 'تغيير / بحث يدوي');
    matchBtn.type = 'button';
    matchBtn.addEventListener('click', function () {
      toggleSearchBox(!state.searchOpen);
    });
    matchBar.appendChild(matchLeft);
    matchBar.appendChild(matchBtn);
    panel.appendChild(matchBar);

    /* Inline Manual IMDb Search Box */
    const searchBox = el('div', 'stremio-sub-search-box');
    searchBox.hidden = true;
    const searchRow = el('div', 'stremio-sub-search-row');
    const searchInput = el('input', 'stremio-sub-search-input');
    searchInput.type = 'text';
    searchInput.placeholder = 'ابحث باسم الفيلم أو المسلسل (إنجليزي أو عربي)…';
    searchInput.addEventListener('keydown', function (e) {
      e.stopPropagation();
      if (e.key === 'Enter') {
        e.preventDefault();
        runManualImdbSearch();
      } else if (e.key === 'Escape') {
        e.preventDefault();
        toggleSearchBox(false);
      }
    });
    searchInput.addEventListener('input', function () {
      state.searchQuery = searchInput.value;
    });

    const searchGoBtn = el('button', 'stremio-sub-search-go', '🔍 بحث');
    searchGoBtn.type = 'button';
    searchGoBtn.addEventListener('click', function () {
      runManualImdbSearch();
    });
    searchRow.appendChild(searchInput);
    searchRow.appendChild(searchGoBtn);
    searchBox.appendChild(searchRow);

    const searchOpts = el('div', 'stremio-sub-search-opts');
    const typePills = el('div', 'stremio-sub-type-pills');
    const typeBtnMap = {};
    [['', 'الكل'], ['movie', 'فيلم'], ['series', 'مسلسل']].forEach(function (pair) {
      const btn = el('button', 'stremio-sub-type-pill', pair[1]);
      btn.type = 'button';
      btn.dataset.type = pair[0];
      btn.addEventListener('click', function () {
        state.searchType = pair[0];
        updateSearchTypePills();
        if (state.searchQuery.trim()) runManualImdbSearch();
      });
      typeBtnMap[pair[0]] = btn;
      typePills.appendChild(btn);
    });

    const seWrap = el('div', 'stremio-sub-se-inputs');
    seWrap.appendChild(el('span', '', 'موسم:'));
    const seasonInput = el('input', 'stremio-sub-se-input');
    seasonInput.type = 'text';
    seasonInput.inputMode = 'numeric';
    seasonInput.placeholder = '1';
    seasonInput.addEventListener('keydown', function (e) {
      e.stopPropagation();
      if (e.key === 'Enter') { e.preventDefault(); runManualImdbSearch(); }
    });
    seasonInput.addEventListener('input', function () { state.searchSeason = seasonInput.value; });
    seWrap.appendChild(seasonInput);

    seWrap.appendChild(el('span', '', 'حلقة:'));
    const episodeInput = el('input', 'stremio-sub-se-input');
    episodeInput.type = 'text';
    episodeInput.inputMode = 'numeric';
    episodeInput.placeholder = '1';
    episodeInput.addEventListener('keydown', function (e) {
      e.stopPropagation();
      if (e.key === 'Enter') { e.preventDefault(); runManualImdbSearch(); }
    });
    episodeInput.addEventListener('input', function () { state.searchEpisode = episodeInput.value; });
    seWrap.appendChild(episodeInput);

    searchOpts.appendChild(typePills);
    searchOpts.appendChild(seWrap);
    searchBox.appendChild(searchOpts);

    const searchResults = el('div', 'stremio-sub-search-results');
    searchBox.appendChild(searchResults);
    panel.appendChild(searchBox);

    /* Language Filter Chips */
    const chipsBar = el('div', 'stremio-sub-chips');
    const chipMap = {};
    [
      ['ar', 'العربية'],
      ['en', 'English'],
      ['all', 'الكل']
    ].forEach(function (pair) {
      const btn = el('button', 'stremio-sub-chip');
      btn.type = 'button';
      btn.dataset.filter = pair[0];
      const lbl = el('span', '', pair[1]);
      const cnt = el('span', 'stremio-sub-chip-count', '(0)');
      btn.appendChild(lbl);
      btn.appendChild(cnt);
      btn.addEventListener('click', function () {
        state.filter = pair[0];
        state.filterTouchedByUser = true;
        renderChips();
        renderStremioSection();
      });
      chipMap[pair[0]] = { btn: btn, cnt: cnt };
      chipsBar.appendChild(btn);
    });
    panel.appendChild(chipsBar);

    /* Inline Status Banner */
    const statusBar = el('div', 'stremio-sub-status');
    statusBar.hidden = true;
    statusBar.setAttribute('role', 'status');
    statusBar.setAttribute('aria-live', 'polite');
    panel.appendChild(statusBar);

    /* Scrollable 3-Section List */
    const body = el('div', 'stremio-sub-list');
    const offSection = el('div', 'stremio-sub-section');
    const embeddedSection = el('div', 'stremio-sub-section');
    const stremioSection = el('div', 'stremio-sub-section');
    body.appendChild(offSection);
    body.appendChild(embeddedSection);
    body.appendChild(stremioSection);
    panel.appendChild(body);

    /* Quick Tools Footer Strip */
    const toolsFooter = el('div', 'stremio-sub-tools');
    const TOOLS = [
      { id: 'auto_sync', icon: '⚡', label: 'مزامنة تلقائية' },
      { id: 'sync', icon: '⏱', label: 'توقيت' },
      { id: 'merge', icon: '🎬', label: 'دمج بالفيديو' },
      { id: 'style', icon: '🎨', label: 'المظهر' },
      { id: 'local_file', icon: '📁', label: 'ملف خارجي' },
      { id: 'opensubtitles', icon: '🔍', label: 'OpenSubtitles' },
      { id: 'addons', icon: '🧩', label: 'إضافات Stremio' }
    ];
    TOOLS.forEach(function (tool) {
      const btn = el('button', 'stremio-sub-tool-btn');
      btn.type = 'button';
      btn.dataset.tool = tool.id;
      btn.appendChild(el('span', '', tool.icon));
      btn.appendChild(el('span', '', tool.label));
      btn.addEventListener('click', function () {
        invokeLegacyTool(tool.id);
      });
      toolsFooter.appendChild(btn);
    });
    panel.appendChild(toolsFooter);

    backdrop.appendChild(panel);

    dom = {
      backdrop: backdrop,
      panel: panel,
      titleCount: titleCount,
      matchDot: matchDot,
      matchText: matchText,
      matchBtn: matchBtn,
      searchBox: searchBox,
      searchInput: searchInput,
      seasonInput: seasonInput,
      episodeInput: episodeInput,
      typeBtnMap: typeBtnMap,
      searchResults: searchResults,
      chipMap: chipMap,
      statusBar: statusBar,
      offSection: offSection,
      embeddedSection: embeddedSection,
      stremioSection: stremioSection
    };

    updateSearchTypePills();
    return dom;
  }

  function mountToActiveContainer() {
    const d = buildDom();
    const container = resolveMountContainer();
    if (container && d.backdrop.parentNode !== container) {
      container.appendChild(d.backdrop);
    }
  }

  /* ---------------- Rendering ---------------- */

  function renderAll() {
    if (!dom) return;
    renderHeaderMatch();
    renderChips();
    renderStatus();
    renderOffSection();
    renderEmbeddedSection();
    renderStremioSection();
    renderSearchResults();
  }

  function renderHeaderMatch() {
    if (!dom) return;
    const total = state.subtitles.length;
    if (total > 0) {
      dom.titleCount.textContent = String(total);
      dom.titleCount.style.display = '';
    } else {
      dom.titleCount.style.display = 'none';
    }

    if (state.stremioLoading && !state.target) {
      dom.matchDot.className = 'stremio-sub-match-dot';
      dom.matchText.textContent = 'جاري المطابقة مع IMDb…';
      dom.matchText.title = '';
    } else if (state.target && (state.target.imdbId || state.target.matchedTitle)) {
      const txt = formatMatchPill(state.target, state.playback);
      dom.matchDot.className = 'stremio-sub-match-dot matched';
      dom.matchText.textContent = txt;
      dom.matchText.title = txt;
    } else if (state.playback && state.playback.stremioId) {
      const txt = formatMatchPill(null, state.playback);
      dom.matchDot.className = 'stremio-sub-match-dot matched';
      dom.matchText.textContent = txt;
      dom.matchText.title = txt;
    } else {
      dom.matchDot.className = 'stremio-sub-match-dot unmatched';
      dom.matchText.textContent = 'لم يُطابق تلقائياً';
      dom.matchText.title = 'اضغط «تغيير / بحث يدوي» للبحث عن الفيلم أو المسلسل';
    }
  }

  function renderChips() {
    if (!dom) return;
    const counts = computeCounts(state.subtitles);
    ['ar', 'en', 'all'].forEach(function (key) {
      const entry = dom.chipMap[key];
      if (!entry) return;
      entry.cnt.textContent = '(' + String(counts[key] || 0) + ')';
      entry.btn.classList.toggle('active', state.filter === key);
      entry.btn.setAttribute('aria-pressed', state.filter === key ? 'true' : 'false');
    });
  }

  function renderStatus() {
    if (!dom) return;
    if (!state.statusText) {
      dom.statusBar.hidden = true;
      dom.statusBar.className = 'stremio-sub-status';
      dom.statusBar.textContent = '';
      return;
    }
    dom.statusBar.hidden = false;
    dom.statusBar.className = 'stremio-sub-status ' + (state.statusKind || 'info');
    dom.statusBar.textContent = state.statusText;
  }

  function renderOffSection() {
    if (!dom) return;
    const sec = dom.offSection;
    sec.replaceChildren();

    const isOff = state.activeMode === 'off';
    const row = el('button', 'stremio-sub-row' + (isOff ? ' active' : ''));
    row.type = 'button';
    row.appendChild(el('span', 'stremio-sub-rank', '🚫'));
    const main = el('div', 'stremio-sub-row-main');
    main.appendChild(el('div', 'stremio-sub-lang', 'إيقاف الترجمة'));
    row.appendChild(main);
    if (isOff) {
      row.appendChild(el('span', 'stremio-sub-check', '✓'));
    }
    row.addEventListener('click', function () {
      onDisableClick();
    });
    sec.appendChild(row);
  }

  function renderEmbeddedSection() {
    if (!dom) return;
    const sec = dom.embeddedSection;
    sec.replaceChildren();

    const head = el('div', 'stremio-sub-section-title');
    head.appendChild(el('span', '', 'الترجمات الداخلية (المدمجة)'));
    head.appendChild(el('span', 'stremio-sub-sec-badge', String(state.embeddedTracks.length)));
    sec.appendChild(head);

    if (state.embeddedLoading && !state.embeddedTracks.length) {
      sec.appendChild(el('div', 'stremio-sub-muted', 'جاري فحص المسارات الداخلية…'));
      return;
    }

    if (!state.embeddedTracks.length) {
      sec.appendChild(el('div', 'stremio-sub-muted', 'لا توجد ترجمات مدمجة بهذا الفيديو'));
      return;
    }

    state.embeddedTracks.forEach(function (track, idx) {
      const trackIdx = track && track.index !== undefined ? track.index : idx;
      const isActive = state.activeMode === 'embedded' && String(state.activeTrackIndex) === String(trackIdx);
      const isLoading = state.loadingEmbeddedIndex !== null && String(state.loadingEmbeddedIndex) === String(trackIdx);
      const langAr = displayLangArabic(track.lang || 'und');
      const codec = track.codec ? String(track.codec).toUpperCase() : '';
      const rawTitle = track.title ? String(track.title).trim() : '';

      const row = el('button', 'stremio-sub-row' + (isActive ? ' active' : '') + (isLoading ? ' loading' : ''));
      row.type = 'button';
      row.appendChild(el('span', 'stremio-sub-rank', '#' + (idx + 1)));

      const main = el('div', 'stremio-sub-row-main');
      const langLine = el('div', 'stremio-sub-lang');
      langLine.appendChild(el('span', '', langAr));
      langLine.appendChild(el('span', 'stremio-sub-source embedded', 'مسار ' + (idx + 1) + (codec ? ' · ' + codec : '')));
      main.appendChild(langLine);
      if (rawTitle) {
        const lbl = el('div', 'stremio-sub-label', rawTitle);
        lbl.title = rawTitle;
        main.appendChild(lbl);
      }
      row.appendChild(main);

      if (isLoading) {
        row.appendChild(el('span', 'stremio-sub-spinner'));
      } else if (isActive) {
        row.appendChild(el('span', 'stremio-sub-check', '✓'));
      }

      row.addEventListener('click', function () {
        onEmbeddedTrackClick(track, idx, langAr);
      });
      sec.appendChild(row);
    });
  }

  function renderStremioSection() {
    if (!dom) return;
    const sec = dom.stremioSection;
    sec.replaceChildren();

    const filtered = filterSubtitles(state.subtitles, state.filter);
    const counts = computeCounts(state.subtitles);

    const head = el('div', 'stremio-sub-section-title');
    head.appendChild(el('span', '', 'ترجمات إضافات Stremio'));
    const badgeText = state.stremioLoading
      ? 'جاري الجلب…'
      : (filtered.length + (state.filter !== 'all' && counts.all !== filtered.length ? ' / ' + counts.all : ''));
    head.appendChild(el('span', 'stremio-sub-sec-badge', badgeText));
    sec.appendChild(head);

    if (state.stremioLoading && !state.subtitles.length) {
      for (let i = 0; i < 4; i++) {
        sec.appendChild(el('div', 'stremio-sub-skeleton'));
      }
      return;
    }

    if (state.stremioError && !state.subtitles.length) {
      const box = el('div', 'stremio-sub-empty');
      box.appendChild(el('div', '', 'تعذّر جلب ترجمات Stremio: ' + state.stremioError));
      const acts = el('div', 'stremio-sub-empty-actions');
      const retryBtn = el('button', 'stremio-sub-empty-btn', '↻ إعادة المحاولة');
      retryBtn.type = 'button';
      retryBtn.addEventListener('click', function () { refreshAll(); });
      acts.appendChild(retryBtn);
      const searchBtn = el('button', 'stremio-sub-empty-btn', '🔍 بحث يدوي');
      searchBtn.type = 'button';
      searchBtn.addEventListener('click', function () { toggleSearchBox(true); });
      acts.appendChild(searchBtn);
      box.appendChild(acts);
      sec.appendChild(box);
      return;
    }

    if (!filtered.length) {
      const box = el('div', 'stremio-sub-empty');
      if (counts.all > 0 && state.filter !== 'all') {
        const langLbl = state.filter === 'ar' ? 'العربية' : 'الإنجليزية';
        box.appendChild(el('div', '', 'لا توجد ترجمات باللغة ' + langLbl + ' حالياً، لكن يوجد ' + counts.all + ' ترجمة بلغات أخرى.'));
        const acts = el('div', 'stremio-sub-empty-actions');
        const showAllBtn = el('button', 'stremio-sub-empty-btn', 'عرض الكل (' + counts.all + ')');
        showAllBtn.type = 'button';
        showAllBtn.addEventListener('click', function () {
          state.filter = 'all';
          state.filterTouchedByUser = true;
          renderChips();
          renderStremioSection();
        });
        acts.appendChild(showAllBtn);
        box.appendChild(acts);
      } else {
        const reason = state.subtitleAddonCount === 0
          ? 'لا توجد إضافات ترجمة مفعّلة في Stremio.'
          : 'لم يتم العثور على ترجمات لهذا الفيديو. جرّب تعديل اسم البحث أو تثبيت إضافة ترجمة إضافية.';
        box.appendChild(el('div', '', reason));
        const acts = el('div', 'stremio-sub-empty-actions');
        const manualBtn = el('button', 'stremio-sub-empty-btn', '🔍 تعديل البحث اليدوي');
        manualBtn.type = 'button';
        manualBtn.addEventListener('click', function () { toggleSearchBox(true); });
        const addonsBtn = el('button', 'stremio-sub-empty-btn', '🧩 إدارة إضافات الترجمة');
        addonsBtn.type = 'button';
        addonsBtn.addEventListener('click', function () { invokeLegacyTool('addons'); });
        acts.appendChild(manualBtn);
        acts.appendChild(addonsBtn);
        box.appendChild(acts);
      }
      sec.appendChild(box);
      return;
    }

    const frag = document.createDocumentFragment();
    for (let i = 0; i < filtered.length; i++) {
      const sub = filtered[i];
      const isActive = state.activeMode === 'stremio' && state.activeStremioUrl === sub.url;
      const isLoading = state.loadingStremioUrl === sub.url;

      const row = el('button', 'stremio-sub-row' + (isActive ? ' active' : '') + (isLoading ? ' loading' : ''));
      row.type = 'button';
      row.dataset.url = sub.url;

      row.appendChild(el('span', 'stremio-sub-rank', '#' + sub.langRank));

      const main = el('div', 'stremio-sub-row-main');
      const langLine = el('div', 'stremio-sub-lang');
      langLine.appendChild(el('span', '', sub.displayLangAr));
      const addonPill = el('span', 'stremio-sub-source' + (sub.isInline ? ' inline' : ''), sub.addonName);
      addonPill.title = sub.addonName;
      langLine.appendChild(addonPill);
      main.appendChild(langLine);

      const hint = buildSubtitleHint(sub);
      if (hint) {
        const lbl = el('div', 'stremio-sub-label', hint);
        lbl.title = hint;
        main.appendChild(lbl);
      }
      row.appendChild(main);

      if (isLoading) {
        row.appendChild(el('span', 'stremio-sub-spinner'));
      } else if (isActive) {
        row.appendChild(el('span', 'stremio-sub-check', '✓'));
      }

      row.addEventListener('click', function () {
        onStremioSubtitleClick(sub);
      });
      frag.appendChild(row);
    }
    sec.appendChild(frag);
  }

  function buildSubtitleHint(sub) {
    if (!sub || !sub.label) return '';
    const lbl = sub.label.trim();
    if (!lbl) return '';
    const low = lbl.toLowerCase();
    if (low === sub.addonName.toLowerCase() || low === sub.lang.toLowerCase() || low === sub.normalizedLang.toLowerCase()) {
      return '';
    }
    return lbl;
  }

  function updateSearchTypePills() {
    if (!dom) return;
    Object.keys(dom.typeBtnMap).forEach(function (k) {
      dom.typeBtnMap[k].classList.toggle('active', state.searchType === k);
    });
  }

  function renderSearchResults() {
    if (!dom) return;
    const box = dom.searchResults;
    box.replaceChildren();

    if (!state.searchOpen) return;
    if (state.searchLoading) {
      box.appendChild(el('div', 'stremio-sub-muted', 'جاري البحث في Cinemeta / IMDb…'));
      return;
    }
    if (state.searchError) {
      box.appendChild(el('div', 'stremio-sub-muted', 'تعذّر البحث: ' + state.searchError));
      return;
    }
    if (!state.searchResults.length) {
      if (state.searchHasQueried) {
        box.appendChild(el('div', 'stremio-sub-muted', 'لا توجد نتائج — جرّب الاسم بالإنجليزية'));
      }
      return;
    }

    const frag = document.createDocumentFragment();
    state.searchResults.forEach(function (cand) {
      const btn = el('button', 'stremio-sub-candidate');
      btn.type = 'button';

      if (cand.poster) {
        const img = document.createElement('img');
        img.className = 'stremio-sub-cand-poster';
        img.src = cand.poster;
        img.alt = '';
        img.loading = 'lazy';
        img.referrerPolicy = 'no-referrer';
        img.addEventListener('error', function () { img.remove(); });
        btn.appendChild(img);
      }

      const info = el('div', 'stremio-sub-cand-info');
      info.appendChild(el('div', 'stremio-sub-cand-title', cand.title));
      const meta = el('div', 'stremio-sub-cand-meta');
      meta.appendChild(el('span', '', cand.type === 'series' ? '📺 مسلسل' : '🎬 فيلم'));
      if (cand.year) meta.appendChild(el('span', '', cand.year));
      if (cand.imdbId) meta.appendChild(el('span', '', cand.imdbId));
      info.appendChild(meta);
      btn.appendChild(info);

      btn.addEventListener('click', function () {
        onManualCandidatePicked(cand);
      });
      frag.appendChild(btn);
    });
    box.appendChild(frag);
  }

  /* ---------------- Actions ---------------- */

  function toggleSearchBox(openBox) {
    state.searchOpen = Boolean(openBox);
    if (!dom) return;
    dom.searchBox.hidden = !state.searchOpen;
    if (state.searchOpen) {
      const pb = state.playback || safePlayback();
      const se = extractSeasonEpisode(pb, state.target);
      if (!state.searchQuery) {
        const prefill = (state.target && state.target.matchedTitle)
          ? state.target.matchedTitle
          : cleanTitleForSearch(pb.series || pb.title || pb.filename || '');
        state.searchQuery = prefill;
      }
      dom.searchInput.value = state.searchQuery;
      if (se.season != null && !state.searchSeason) state.searchSeason = String(se.season);
      if (se.episode != null && !state.searchEpisode) state.searchEpisode = String(se.episode);
      dom.seasonInput.value = state.searchSeason;
      dom.episodeInput.value = state.searchEpisode;

      if (!state.searchResults.length && state.target && Array.isArray(state.target.candidates) && state.target.candidates.length) {
        state.searchResults = state.target.candidates.map(normalizeCandidate).filter(Boolean);
      }
      renderSearchResults();
      setTimeout(function () {
        try {
          dom.searchInput.focus();
          dom.searchInput.select();
        } catch (e) { /* ignore */ }
      }, 20);
    }
  }

  async function runManualImdbSearch() {
    const query = (dom ? dom.searchInput.value : state.searchQuery).trim();
    state.searchQuery = query;
    if (!query) {
      setStatus('اكتب اسم الفيلم أو المسلسل للبحث', 'info', 2200);
      return;
    }
    const gen = ++state.searchGen;
    state.searchLoading = true;
    state.searchError = '';
    state.searchHasQueried = true;
    renderSearchResults();

    try {
      const res = await postApi('/api/stremio/imdb/search', {
        query: query,
        type: state.searchType || ''
      });
      if (gen !== state.searchGen) return;
      state.searchLoading = false;
      if (!res || res.ok === false) {
        state.searchError = (res && res.error) ? String(res.error) : 'خطأ في البحث';
        state.searchResults = [];
      } else {
        const list = Array.isArray(res.candidates) ? res.candidates : [];
        state.searchResults = list.map(normalizeCandidate).filter(Boolean);
      }
      renderSearchResults();
    } catch (err) {
      if (gen !== state.searchGen) return;
      state.searchLoading = false;
      state.searchError = String(err && err.message ? err.message : err);
      state.searchResults = [];
      renderSearchResults();
    }
  }

  async function onManualCandidatePicked(cand) {
    const pb = state.playback || safePlayback();
    const isSeries = cand.type === 'series';
    const rawSeason = isSeries ? parsePositiveInt(dom ? dom.seasonInput.value : state.searchSeason) : null;
    const rawEpisode = isSeries ? parsePositiveInt(dom ? dom.episodeInput.value : state.searchEpisode) : null;
    const seFallback = extractSeasonEpisode(pb, state.target);
    const season = isSeries ? (rawSeason || seFallback.season || 1) : '';
    const episode = isSeries ? (rawEpisode || seFallback.episode || 1) : '';

    state.searchOpen = false;
    if (dom) dom.searchBox.hidden = true;
    setStatus('جاري جلب ترجمات «' + cand.title + '»…', 'info', 0);

    try {
      const sel = await postApi('/api/stremio/imdb/select', {
        rawTitle: pb.series || pb.title || pb.filename || '',
        season: season,
        episode: episode,
        candidate: cand.raw
      });
      const baseTarget = {
        imdbId: cand.imdbId,
        contentId: isSeries && season && episode ? (cand.imdbId + ':' + season + ':' + episode) : cand.imdbId,
        type: cand.type,
        matchedTitle: cand.title,
        year: cand.year,
        poster: cand.poster,
        season: season || null,
        episode: episode || null
      };
      const selTarget = (sel && sel.target && typeof sel.target === 'object') ? sel.target : {};
      const resolvedTarget = {
        imdbId: selTarget.imdbId || baseTarget.imdbId,
        contentId: selTarget.contentId || baseTarget.contentId,
        type: selTarget.type || baseTarget.type,
        matchedTitle: selTarget.matchedTitle || baseTarget.matchedTitle,
        year: selTarget.year || baseTarget.year,
        poster: selTarget.poster || baseTarget.poster,
        season: selTarget.season != null ? selTarget.season : baseTarget.season,
        episode: selTarget.episode != null ? selTarget.episode : baseTarget.episode
      };

      state.manualOverride = {
        forceImdbId: resolvedTarget.imdbId || cand.imdbId,
        forceType: resolvedTarget.type || cand.type,
        season: season,
        episode: episode,
        target: resolvedTarget
      };
      state.target = resolvedTarget;
      state.filterTouchedByUser = false;
      renderHeaderMatch();

      await fetchStremioSubtitles(pb, { forceRefresh: true, override: state.manualOverride });
      setStatus('✓ تم تحديث المطابقة: ' + formatMatchPill(state.target, pb), 'ok', 2800);
    } catch (err) {
      setStatus('تعذّر تحديث المطابقة: ' + String(err && err.message ? err.message : err), 'err', 3500);
    }
  }

  function onDisableClick() {
    state.applyGen++;
    state.loadingEmbeddedIndex = null;
    state.loadingStremioUrl = '';
    state.activeMode = 'off';
    state.activeTrackIndex = null;
    state.activeStremioUrl = '';
    state.activeSubLabel = '';

    const host = getHost();
    if (host && typeof host.disableSubtitles === 'function') {
      try { host.disableSubtitles(); } catch (e) { /* ignore */ }
    }
    renderOffSection();
    renderEmbeddedSection();
    renderStremioSection();
    setStatus('تم إيقاف الترجمة', 'info', 2200);
  }

  async function onEmbeddedTrackClick(track, idx, langAr) {
    const host = getHost();
    if (!host || typeof host.selectEmbeddedTrack !== 'function') {
      setStatus('ميزة المسارات الداخلية غير متاحة حالياً', 'err', 2500);
      return;
    }
    const trackIndex = track && track.index !== undefined ? track.index : idx;
    const label = langAr + ' (مدمجة #' + (idx + 1) + ')';
    const gen = ++state.applyGen;

    state.loadingEmbeddedIndex = trackIndex;
    state.loadingStremioUrl = '';
    renderEmbeddedSection();
    renderStremioSection();
    setStatus('جاري تجهيز الترجمة الداخلية (' + langAr + ')…', 'info', 0);

    try {
      const res = await host.selectEmbeddedTrack(trackIndex, label);
      if (gen !== state.applyGen) return;
      state.loadingEmbeddedIndex = null;

      if (res && res.ok === false) {
        renderEmbeddedSection();
        setStatus('تعذّر تفعيل المسار الداخلي: ' + (res.error || 'خطأ غير معروف'), 'err', 3800);
        return;
      }

      state.activeMode = 'embedded';
      state.activeTrackIndex = trackIndex;
      state.activeStremioUrl = '';
      state.activeSubLabel = label;
      renderOffSection();
      renderEmbeddedSection();
      renderStremioSection();
      setStatus('✓ تم تفعيل الترجمة الداخلية — ' + langAr, 'ok', 2800);
    } catch (err) {
      if (gen !== state.applyGen) return;
      state.loadingEmbeddedIndex = null;
      renderEmbeddedSection();
      setStatus('فشل استخراج الترجمة الداخلية: ' + String(err && err.message ? err.message : err), 'err', 3800);
    }
  }

  async function onStremioSubtitleClick(sub) {
    if (!sub || !sub.url) return;
    const gen = ++state.applyGen;
    const host = getHost();

    const cached = vttCache.get(sub.url);
    if (cached && cached.vtt) {
      applyFetchedStremioSub(sub, cached, host);
      return;
    }

    state.loadingStremioUrl = sub.url;
    state.loadingEmbeddedIndex = null;
    renderEmbeddedSection();
    renderStremioSection();
    setStatus('جاري تحميل الترجمة #' + sub.langRank + ' — ' + sub.displayLangAr + '…', 'info', 0);

    try {
      const res = await postApi('/api/stremio/subtitle/fetch', {
        url: sub.url,
        lang: sub.normalizedLang || sub.lang || '',
        addonName: sub.addonName || '',
        label: sub.label || ''
      });
      if (gen !== state.applyGen) return;
      state.loadingStremioUrl = '';

      if (!res || !res.ok || !res.vtt) {
        renderStremioSection();
        const errMsg = (res && res.error) ? String(res.error) : 'ملف الترجمة غير متاح';
        setStatus('تعذّر تحميل الترجمة #' + sub.langRank + ': ' + errMsg + ' — جرّب الترجمة التالية', 'err', 4200);
        return;
      }

      const entry = {
        vtt: String(res.vtt),
        srt: typeof res.srt === 'string' ? res.srt : '',
        label: typeof res.label === 'string' ? res.label : (sub.label || ''),
        lang: typeof res.lang === 'string' ? res.lang : (sub.normalizedLang || sub.lang || '')
      };
      putBounded(vttCache, sub.url, entry, MAX_VTT_CACHE);
      applyFetchedStremioSub(sub, entry, host);
    } catch (err) {
      if (gen !== state.applyGen) return;
      state.loadingStremioUrl = '';
      renderStremioSection();
      setStatus('خطأ في تنزيل الترجمة: ' + String(err && err.message ? err.message : err), 'err', 4000);
    }
  }

  function applyFetchedStremioSub(sub, fetched, host) {
    const niceLabel = '#' + sub.langRank + ' ' + sub.displayLangAr + (sub.addonName ? ' · ' + sub.addonName : '');
    if (host && typeof host.applyExternalVtt === 'function') {
      try {
        host.applyExternalVtt(fetched.vtt, {
          url: sub.url,
          srt: fetched.srt || '',
          label: niceLabel,
          lang: sub.normalizedLang || fetched.lang || '',
          addonName: sub.addonName || '',
          source: 'stremio'
        });
      } catch (err) {
        setStatus('تعذّر تطبيق الترجمة على المشغّل: ' + String(err && err.message ? err.message : err), 'err', 3500);
        return;
      }
    }

    state.activeMode = 'stremio';
    state.activeTrackIndex = null;
    state.activeStremioUrl = sub.url;
    state.activeSubLabel = niceLabel;
    state.loadingStremioUrl = '';
    state.loadingEmbeddedIndex = null;

    renderOffSection();
    renderEmbeddedSection();
    renderStremioSection();
    setStatus('✓ تم تفعيل الترجمة #' + sub.langRank + ' — ' + sub.displayLangAr + ' (' + sub.addonName + ')', 'ok', 3200);
  }

  function invokeLegacyTool(toolName) {
    close();
    const host = getHost();
    if (host && typeof host.openLegacyTool === 'function') {
      try {
        host.openLegacyTool(toolName);
        return;
      } catch (e) { /* fall through */ }
    }
    if (toolName === 'addons' && window.MyPlyrStremioUI && typeof window.MyPlyrStremioUI.openAddonsModal === 'function') {
      window.MyPlyrStremioUI.openAddonsModal();
    }
  }

  /* ---------------- Data Fetching ---------------- */

  async function fetchEmbeddedTracks(playback, forceRefresh) {
    const host = getHost();
    if (!host || typeof host.getEmbeddedTracks !== 'function') {
      state.embeddedTracks = [];
      state.embeddedLoading = false;
      if (state.open) renderEmbeddedSection();
      return;
    }
    const urlKey = String((playback && playback.url) || '');
    if (!forceRefresh && state.embeddedLoadedForUrl && state.embeddedLoadedForUrl === urlKey) {
      if (state.open) renderEmbeddedSection();
      return;
    }
    const gen = state.fetchGen;
    state.embeddedLoading = true;
    if (state.open) renderEmbeddedSection();

    try {
      const tracks = await host.getEmbeddedTracks();
      if (gen !== state.fetchGen) return;
      state.embeddedTracks = Array.isArray(tracks) ? tracks : [];
      state.embeddedLoadedForUrl = urlKey;
    } catch (e) {
      if (gen !== state.fetchGen) return;
      state.embeddedTracks = [];
    } finally {
      if (gen === state.fetchGen) {
        state.embeddedLoading = false;
        if (state.open) renderEmbeddedSection();
      }
    }
  }

  async function fetchStremioSubtitles(playback, opts) {
    const options = opts || {};
    const pb = playback || safePlayback();
    const override = options.override || state.manualOverride || null;
    const cacheKey = buildSessionCacheKey(pb, override);
    const gen = state.fetchGen;

    state.cacheKey = cacheKey;

    if (!options.forceRefresh && sessionCache.has(cacheKey)) {
      const cached = sessionCache.get(cacheKey);
      applySubtitleFetchResult(cached, gen, pb);
      return cached;
    }

    state.stremioLoading = true;
    state.stremioError = '';
    if (state.open) {
      renderHeaderMatch();
      renderStremioSection();
    }

    let reqPromise = !options.forceRefresh ? inFlightFetches.get(cacheKey) : null;
    if (!reqPromise) {
      const se = extractSeasonEpisode(pb, override);
      const forcedMovie = Boolean(override && override.forceType === 'movie');
      const fallbackFilename = pb.filename || ((pb.title && /\.[a-z0-9]{2,4}$/i.test(String(pb.title).trim())) ? String(pb.title).trim() : '');
      const body = {
        type: (override && override.forceType) || pb.stremioType || ((pb.series || se.season != null || se.episode != null) ? 'series' : ''),
        id: (override && override.forceImdbId) || pb.stremioId || '',
        title: pb.series || pb.title || '',
        season: forcedMovie
          ? ''
          : ((override && override.season !== undefined && override.season !== '')
            ? override.season
            : (se.season != null ? se.season : '')),
        episode: forcedMovie
          ? ''
          : ((override && override.episode !== undefined && override.episode !== '')
            ? override.episode
            : (se.episode != null ? se.episode : '')),
        videoHash: pb.videoHash || '',
        videoSize: Number(pb.videoSize) || 0,
        filename: fallbackFilename,
        rawTitle: pb.title || '',
        inlineSubs: Array.isArray(pb.inlineSubs) ? pb.inlineSubs : []
      };
      if (override && override.forceImdbId) body.forceImdbId = override.forceImdbId;
      if (override && override.forceType) body.forceType = override.forceType;

      reqPromise = postApi('/api/stremio/subtitles', body).finally(function () {
        if (inFlightFetches.get(cacheKey) === reqPromise) {
          inFlightFetches.delete(cacheKey);
        }
      });
      inFlightFetches.set(cacheKey, reqPromise);
    }

    try {
      const res = await reqPromise;
      if (gen !== state.fetchGen) return null;

      if (!res || res.ok === false) {
        state.stremioLoading = false;
        state.stremioError = (res && res.error) ? String(res.error) : 'تعذّر الاتصال بخدمة الترجمة';
        if (state.open) {
          renderHeaderMatch();
          renderStremioSection();
        }
        return null;
      }

      const ranked = rankSubtitles(res.subtitles || []);
      const mergedTarget = (override && override.target)
        ? Object.assign({}, res.target || {}, override.target)
        : (res.target || null);
      const bundle = {
        target: mergedTarget,
        subtitles: ranked,
        subtitleAddonCount: typeof res.subtitleAddonCount === 'number' ? res.subtitleAddonCount : null,
        ts: Date.now()
      };
      putBounded(sessionCache, cacheKey, bundle, MAX_SESSION_CACHE);
      applySubtitleFetchResult(bundle, gen, pb);
      return bundle;
    } catch (err) {
      if (gen !== state.fetchGen) return null;
      state.stremioLoading = false;
      state.stremioError = String(err && err.message ? err.message : err);
      if (state.open) {
        renderHeaderMatch();
        renderStremioSection();
      }
      return null;
    }
  }

  function applySubtitleFetchResult(bundle, gen, pb) {
    if (gen !== state.fetchGen) return;
    state.stremioLoading = false;
    state.stremioError = '';
    state.target = bundle.target || null;
    state.subtitles = Array.isArray(bundle.subtitles) ? bundle.subtitles : [];
    state.subtitleAddonCount = bundle.subtitleAddonCount;

    if (!state.filterTouchedByUser) {
      state.filter = pickDefaultFilter(state.subtitles, state.settings.preferredSubLang);
    }

    updateHostBadge(state.subtitles.length);

    if (state.open) {
      renderHeaderMatch();
      renderChips();
      renderStremioSection();
    }
  }

  function syncActiveFromPlayback(pb) {
    if (!pb) return;
    const mode = pb.activeSubMode;
    if (mode === 'off' || mode === 'embedded' || mode === 'stremio' || mode === 'external') {
      state.activeMode = mode;
    }
    if (pb.activeSubTrackIndex !== undefined) {
      state.activeTrackIndex = pb.activeSubTrackIndex;
    }
    if (typeof pb.activeStremioSubUrl === 'string') {
      state.activeStremioUrl = pb.activeStremioSubUrl;
    }
    if (typeof pb.activeSubLabel === 'string') {
      state.activeSubLabel = pb.activeSubLabel;
    }
  }

  function refreshAll() {
    const pb = safePlayback();
    state.playback = pb;
    syncActiveFromPlayback(pb);
    state.embeddedLoadedForUrl = '';
    fetchEmbeddedTracks(pb, true);
    fetchStremioSubtitles(pb, { forceRefresh: true });
  }

  /* ---------------- Public API ---------------- */

  function open() {
    const pb = safePlayback();
    state.playback = pb;
    syncActiveFromPlayback(pb);
    state.open = true;

    mountToActiveContainer();
    const d = buildDom();
    d.backdrop.hidden = false;
    d.backdrop.classList.add('open');
    d.panel.hidden = false;
    d.panel.classList.add('open');

    // Check whether this playback matches our cached subtitles (0ms instant hit!)
    const key = buildSessionCacheKey(pb, state.manualOverride);
    if (sessionCache.has(key)) {
      const cached = sessionCache.get(key);
      state.cacheKey = key;
      state.target = cached.target || null;
      state.subtitles = cached.subtitles || [];
      state.subtitleAddonCount = cached.subtitleAddonCount;
      state.stremioLoading = false;
      state.stremioError = '';
      if (!state.filterTouchedByUser) {
        state.filter = pickDefaultFilter(state.subtitles, state.settings.preferredSubLang);
      }
      renderAll();
    } else {
      renderAll();
      ensureSettings().then(function () {
        if (state.open) {
          fetchStremioSubtitles(pb, { forceRefresh: false });
        }
      });
    }

    fetchEmbeddedTracks(pb, false);
  }

  function close() {
    state.open = false;
    state.searchOpen = false;
    if (dom) {
      dom.panel.classList.remove('open');
      dom.panel.hidden = true;
      dom.backdrop.classList.remove('open');
      dom.backdrop.hidden = true;
      dom.searchBox.hidden = true;
    }
  }

  function toggle() {
    if (state.open) close();
    else open();
  }

  function isOpen() {
    return Boolean(state.open);
  }

  function onVideoLoaded(playbackInfo) {
    state.fetchGen++;
    state.applyGen++;
    state.searchGen++;

    const pb = (playbackInfo && typeof playbackInfo === 'object') ? playbackInfo : safePlayback();
    state.playback = pb;
    state.manualOverride = null;
    state.target = null;
    state.subtitles = [];
    state.subtitleAddonCount = null;
    state.stremioLoading = false;
    state.stremioError = '';
    state.embeddedTracks = [];
    state.embeddedLoading = false;
    state.embeddedLoadedForUrl = '';
    state.filterTouchedByUser = false;
    state.activeMode = pb.activeSubMode || 'off';
    state.activeTrackIndex = pb.activeSubTrackIndex != null ? pb.activeSubTrackIndex : null;
    state.activeStremioUrl = pb.activeStremioSubUrl || '';
    state.activeSubLabel = pb.activeSubLabel || '';
    state.loadingEmbeddedIndex = null;
    state.loadingStremioUrl = '';
    state.searchOpen = false;
    state.searchQuery = '';
    state.searchSeason = '';
    state.searchEpisode = '';
    state.searchResults = [];
    state.searchHasQueried = false;
    state.searchError = '';
    setStatus('', 'info', 0);

    if (dom) {
      dom.searchBox.hidden = true;
    }

    if (!pb || pb.active === false) {
      updateHostBadge(0);
      close();
      return;
    }

    updateHostBadge(0);

    const gen = state.fetchGen;
    const isLive = Boolean(pb.isLive || pb.live);

    ensureSettings().then(function (settings) {
      if (gen !== state.fetchGen) return;
      state.filter = settings.preferredSubLang === 'all' ? 'all' : (settings.preferredSubLang === 'en' ? 'en' : 'ar');
      if (state.open) renderAll();
      if (!isLive && settings.autoFetchSubs !== false) {
        fetchStremioSubtitles(pb, { forceRefresh: false });
      }
      if (state.open) {
        fetchEmbeddedTracks(pb, true);
      }
    });
  }

  function invalidateCache() {
    sessionCache.clear();
    inFlightFetches.clear();
    vttCache.clear();
    state.settingsLoaded = false;
    state.settingsPromise = null;
    state.embeddedLoadedForUrl = '';
    state.filterTouchedByUser = false;

    const pb = safePlayback();
    if (pb && pb.active) {
      state.playback = pb;
      state.fetchGen++;
      const gen = state.fetchGen;
      ensureSettings().then(function (settings) {
        if (gen !== state.fetchGen) return;
        if (state.open) {
          fetchEmbeddedTracks(pb, true);
          fetchStremioSubtitles(pb, { forceRefresh: true });
        } else if (!pb.isLive && !pb.live && settings.autoFetchSubs !== false) {
          fetchStremioSubtitles(pb, { forceRefresh: true });
        }
      });
    } else {
      updateHostBadge(0);
    }
  }

  /* ---------------- Global Event Listeners ---------------- */

  // Capture-phase Escape handler: closes the subtitle panel cleanly WITHOUT closing the video player!
  window.addEventListener('keydown', function (e) {
    if (!state.open) return;
    if (e.key === 'Escape') {
      e.preventDefault();
      e.stopPropagation();
      if (typeof e.stopImmediatePropagation === 'function') {
        e.stopImmediatePropagation();
      }
      if (state.searchOpen) {
        toggleSearchBox(false);
      } else {
        close();
      }
    }
  }, true);

  // Keep panel mounted in the active fullscreen root if fullscreen state toggles while open
  function onFullscreenChange() {
    if (state.open && dom) {
      mountToActiveContainer();
    }
  }
  document.addEventListener('fullscreenchange', onFullscreenChange);
  document.addEventListener('webkitfullscreenchange', onFullscreenChange);

  function syncActiveState() {
    const pb = safePlayback();
    state.playback = pb;
    syncActiveFromPlayback(pb);
    if (state.open && dom) {
      renderOffSection();
      renderEmbeddedSection();
      renderStremioSection();
    }
  }

  /* ---------------- Export ---------------- */

  window.MyPlyrStremioSubtitles = {
    open: open,
    close: close,
    toggle: toggle,
    isOpen: isOpen,
    onVideoLoaded: onVideoLoaded,
    syncActiveState: syncActiveState,
    invalidateCache: invalidateCache,
    _helpers: HELPERS
  };
})(typeof window !== 'undefined' ? window : globalThis);
