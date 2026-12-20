# -*- coding: utf-8 -*-
"""Stremio Addon Protocol v3 backend engine for MyPlyr Desktop.

Pure Python 3.11 standard-library implementation providing:
- Thread-safe persistent store (`StremioStore`) for addons, library, settings, and backup export/import
- Protocol v3 URL normalization (`stremio://`, Torrentio path configs, query strings) & RFC 3986 encoding
- Manifest parsing (string & object resource rules, modern & legacy catalog extras) and resource matching
- Parallel bounded-timeout client functions for catalogs, discover shelves, search, meta, streams,
  subtitles (Arabic-first sorting + deduplication + inline merge), account addon sync, and local server detection
- Arabic-aware subtitle download, multi-encoding decoding (UTF-8 / UTF-16 / Windows-1256 / CP1252 / Latin-1),
  and SRT / ASS / SSA / WebVTT conversion
- Cinemeta IMDb resolver with IPTV/release-name title cleanup, candidate scoring, and thread-safe LRU caching
"""
from __future__ import annotations

from collections import OrderedDict
from concurrent.futures import ThreadPoolExecutor, as_completed
import copy
import gzip
from html import unescape as _html_unescape
import io
import json
import os
import re
import secrets
import ssl
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile
import zlib

__all__ = [
    "CINEMETA_MANIFEST_URL",
    "OPENSUBTITLES_V3_MANIFEST_URL",
    "OPENSUBTITLES_PRO_MANIFEST_URL",
    "WATCHHUB_MANIFEST_URL",
    "LOCAL_STREMIO_SERVER_URL",
    "CURATED_PRESETS",
    "DEFAULT_SETTINGS",
    "StremioStore",
    "normalize_manifest_url",
    "extract_base_url",
    "build_resource_url",
    "parse_manifest",
    "addon_supports_resource",
    "sanitize_request_headers",
    "normalize_lang_code",
    "display_lang_arabic",
    "decode_subtitle_bytes",
    "subtitle_to_vtt",
    "extract_stream_seeders",
    "extract_stream_resolution",
    "fetch_manifest",
    "fetch_catalog",
    "fetch_discover_shelves",
    "search_catalogs_parallel",
    "fetch_meta",
    "fetch_streams_from_addons",
    "start_stream_search",
    "poll_stream_search",
    "check_addons_health",
    "find_next_episode",
    "pick_binge_stream",
    "fetch_subtitles_from_addons",
    "fetch_and_convert_subtitle",
    "login_and_fetch_user_addons",
    "detect_local_stremio_server",
    "parse_media_title",
    "search_imdb_candidates",
    "resolve_imdb_target",
    "cache_manual_imdb_selection",
    "clear_imdb_cache",
]

# ---------------------------------------------------------------------------
# Constants, Defaults & Presets
# ---------------------------------------------------------------------------

CINEMETA_MANIFEST_URL = "https://v3-cinemeta.strem.io/manifest.json"
OPENSUBTITLES_V3_MANIFEST_URL = "https://opensubtitles-v3.strem.io/manifest.json"
OPENSUBTITLES_PRO_MANIFEST_URL = "https://opensubtitlesv3-pro.dexter21767.com/manifest.json"
WATCHHUB_MANIFEST_URL = "https://watchhub.strem.io/manifest.json"
STREMIO_API_BASE = "https://api.strem.io/api"
LOCAL_STREMIO_SERVER_URL = "http://127.0.0.1:11470"

_USER_AGENT = "MyPlyr/7.21.0 (Windows; Stremio-Addon-Client/3)"
_MAX_JSON_BYTES = 10 * 1024 * 1024
_MAX_SUBTITLE_BYTES = 8 * 1024 * 1024
_SSL_CTX = ssl.create_default_context()

_LOOPBACK_TIMEOUT_SEC = 1.5
_CONTINUE_WATCHING_MAX = 60
_TORRENT_CACHE_MIN_MB = 256
_TORRENT_CACHE_MAX_MB = 51200
_TORRENT_CACHE_DEFAULT_MB = 2048

DEFAULT_SETTINGS = {
    "streamingServerUrl": "",
    "p2pEnabled": True,
    "preferredSubLang": "ar",
    "autoFetchSubs": True,
    "accountEmail": "",
    "torrentCacheDir": "",
    "torrentCacheMaxMb": _TORRENT_CACHE_DEFAULT_MB,
}

CURATED_PRESETS = [
    {
        "id": "com.linvo.cinemeta",
        "name": "Cinemeta",
        "description": "الكتالوج الرسمي للأفلام والمسلسلات والبيانات الوصفية من Stremio",
        "manifestUrl": CINEMETA_MANIFEST_URL,
        "category": "catalog",
        "logo": "https://v3-cinemeta.strem.io/logo.png",
    },
    {
        "id": "org.stremio.opensubtitlesv3",
        "name": "OpenSubtitles v3",
        "description": "إضافة الترجمات المجانية الرسمية — مكتبة ضخمة للترجمات العربية والإنجليزية",
        "manifestUrl": OPENSUBTITLES_V3_MANIFEST_URL,
        "category": "subtitles",
        "logo": "https://opensubtitles-v3.strem.io/logo.png",
    },
    {
        "id": "org.stremio.opensubtitlesv3.pro",
        "name": "OpenSubtitles Pro",
        "description": "مصدر إضافي سريع للترجمات العربية والإنجليزية من OpenSubtitles",
        "manifestUrl": OPENSUBTITLES_PRO_MANIFEST_URL,
        "category": "subtitles",
        "logo": "",
    },
    {
        "id": "com.stremio.watchhub",
        "name": "WatchHub",
        "description": "روابط المشاهدة الرسمية للأفلام والمسلسلات على منصات البث العالمية",
        "manifestUrl": WATCHHUB_MANIFEST_URL,
        "category": "streams",
        "logo": "",
    },
]

_CINEMETA_GENRES = [
    "Action",
    "Adventure",
    "Animation",
    "Biography",
    "Comedy",
    "Crime",
    "Documentary",
    "Drama",
    "Family",
    "Fantasy",
    "History",
    "Horror",
    "Mystery",
    "Romance",
    "Sci-Fi",
    "Thriller",
    "War",
]

_DEFAULT_TRACKERS = [
    "udp://tracker.opentrackr.org:1337/announce",
    "udp://open.stealth.si:80/announce",
    "udp://tracker.torrent.eu.org:451/announce",
    "udp://exodus.desync.com:6969/announce",
]


def _default_cinemeta_manifest() -> dict:
    raw = {
        "id": "com.linvo.cinemeta",
        "name": "Cinemeta",
        "version": "3.0.13",
        "description": "The official addon for movie and series catalogs and metadata",
        "logo": "https://v3-cinemeta.strem.io/logo.png",
        "types": ["movie", "series"],
        "idPrefixes": ["tt"],
        "resources": [
            {"name": "catalog", "types": ["movie", "series"]},
            {"name": "meta", "types": ["movie", "series"], "idPrefixes": ["tt"]},
        ],
        "catalogs": [
            {
                "type": "movie",
                "id": "top",
                "name": "الأفلام الأكثر شعبية",
                "extra": [
                    {"name": "search", "isRequired": False},
                    {"name": "genre", "options": list(_CINEMETA_GENRES), "isRequired": False},
                    {"name": "skip", "isRequired": False},
                ],
            },
            {
                "type": "series",
                "id": "top",
                "name": "المسلسلات الأكثر شعبية",
                "extra": [
                    {"name": "search", "isRequired": False},
                    {"name": "genre", "options": list(_CINEMETA_GENRES), "isRequired": False},
                    {"name": "skip", "isRequired": False},
                ],
            },
            {
                "type": "movie",
                "id": "imdbRating",
                "name": "الأفلام الأعلى تقييماً",
                "extra": [
                    {"name": "genre", "options": list(_CINEMETA_GENRES), "isRequired": False},
                    {"name": "skip", "isRequired": False},
                ],
            },
            {
                "type": "series",
                "id": "imdbRating",
                "name": "المسلسلات الأعلى تقييماً",
                "extra": [
                    {"name": "genre", "options": list(_CINEMETA_GENRES), "isRequired": False},
                    {"name": "skip", "isRequired": False},
                ],
            },
        ],
        "isDefault": True,
    }
    return parse_manifest(raw, CINEMETA_MANIFEST_URL, enabled=True)


def _default_opensubtitles_manifest() -> dict:
    raw = {
        "id": "org.stremio.opensubtitlesv3",
        "name": "OpenSubtitles v3",
        "version": "1.0.0",
        "description": "Official Stremio OpenSubtitles v3 addon with Arabic and global subtitles",
        "logo": "https://opensubtitles-v3.strem.io/logo.png",
        "types": ["movie", "series"],
        "idPrefixes": ["tt"],
        "resources": [
            {"name": "subtitles", "types": ["movie", "series"], "idPrefixes": ["tt"]},
        ],
        "catalogs": [],
        "isDefault": True,
    }
    return parse_manifest(raw, OPENSUBTITLES_V3_MANIFEST_URL, enabled=True)


# ---------------------------------------------------------------------------
# Security, Sanitization & Utility Helpers
# ---------------------------------------------------------------------------

_CTRL_RE = re.compile(r"[\x00-\x1f\x7f]")
_HEADER_NAME_RE = re.compile(r"^[A-Za-z0-9!#$%&'*+\-.^_`|~]+$")


def _clean_text(value, limit: int = 4096) -> str:
    if value is None:
        return ""
    text = str(value).replace("\x00", "").strip()
    return text[:limit] if limit and len(text) > limit else text


def _safe_http_url(value) -> str:
    if not value:
        return ""
    raw = str(value).strip()
    if not raw or _CTRL_RE.search(raw):
        return ""
    try:
        parsed = urllib.parse.urlsplit(raw)
    except ValueError:
        return ""
    if parsed.scheme.lower() not in ("http", "https") or not parsed.netloc:
        return ""
    return raw


def _safe_int(value, default: int = 0) -> int:
    if isinstance(value, bool) or value is None:
        return default
    try:
        return int(value)
    except (TypeError, ValueError):
        return default


def _as_str_list(value) -> list[str]:
    if not value:
        return []
    if isinstance(value, str):
        s = value.strip()
        return [s] if s else []
    if isinstance(value, (list, tuple)):
        out = []
        for item in value:
            s = str(item or "").strip()
            if s:
                out.append(s)
        return out
    return []


def sanitize_request_headers(headers) -> dict[str, str]:
    """Return a clean dict of HTTP headers, rejecting malformed names and stripping CRLF payloads."""
    if not isinstance(headers, dict):
        return {}
    clean: dict[str, str] = {}
    for k, v in headers.items():
        if k is None or v is None:
            continue
        raw_name = str(k).strip()
        if not raw_name or _CTRL_RE.search(raw_name) or not _HEADER_NAME_RE.match(raw_name):
            continue
        # Truncate any injected CRLF line break tail and strip remaining control chars
        raw_val = re.split(r"[\r\n]", str(v), maxsplit=1)[0]
        val = _CTRL_RE.sub("", raw_val).strip()
        if not val:
            continue
        clean[raw_name] = val[:4096]
    return clean


# ---------------------------------------------------------------------------
# Protocol v3 URL Normalization, Building & Manifest Parsing
# ---------------------------------------------------------------------------

def normalize_manifest_url(raw: str) -> str:
    """Normalize a Stremio addon manifest URL cleanly.

    - Trims whitespace
    - Converts ``stremio://`` -> ``https://``
    - Rejects non-HTTP(S) schemes (e.g. ``javascript:``, ``file:``)
    - Appends ``/manifest.json`` if missing
    - Preserves Torrentio-style path configs AND query strings (``?config=...``)
    """
    text = str(raw or "").strip()
    if not text:
        raise ValueError("يرجى إدخال رابط إضافة Stremio صالح")
    if _CTRL_RE.search(text):
        raise ValueError("رابط الإضافة يحتوي أحرفاً غير صالحة")

    if text.lower().startswith("stremio://"):
        text = "https://" + text[len("stremio://"):]
    elif "://" not in text:
        # Reject explicit dangerous schemes like javascript: or data:
        head = text.split("/", 1)[0]
        if ":" in head and not re.match(r"^[A-Za-z0-9.\-]+:\d+$", head):
            raise ValueError("بروتوكول الرابط غير مدعوم؛ استخدم https:// أو http:// أو stremio://")
        text = "https://" + text

    parsed = urllib.parse.urlsplit(text)
    scheme = parsed.scheme.lower()
    if scheme not in ("http", "https"):
        raise ValueError("بروتوكول الرابط غير مدعوم؛ استخدم https:// أو http:// أو stremio://")
    if not parsed.netloc or not parsed.hostname:
        raise ValueError("رابط الإضافة لا يحتوي عنوان مضيف صالح")

    path = parsed.path or ""
    path_no_slash = path.rstrip("/")
    if not path_no_slash.lower().endswith("/manifest.json"):
        path = path_no_slash + "/manifest.json"
    else:
        path = path_no_slash

    return urllib.parse.urlunsplit((scheme, parsed.netloc, path, parsed.query, ""))


def extract_base_url(manifest_url: str) -> str:
    """Extract the addon base URL before ``/manifest.json``, preserving any query string."""
    norm = normalize_manifest_url(manifest_url)
    parsed = urllib.parse.urlsplit(norm)
    path = parsed.path or ""
    if path.lower().endswith("/manifest.json"):
        path = path[:-len("/manifest.json")]
    path = path.rstrip("/")
    return urllib.parse.urlunsplit((parsed.scheme, parsed.netloc, path, parsed.query, ""))


def build_resource_url(
    base_url: str,
    resource: str,
    media_type: str,
    content_id: str,
    extra: dict | None = None,
) -> str:
    """Build a Stremio Protocol v3 resource URL using strict RFC 3986 percent-encoding.

    Produces:
    - ``{base}/{resource}/{type}/{id}.json``
    - ``{base}/{resource}/{type}/{id}/{k1}={v1}&{k2}={v2}.json``
    Preserves any query string originally attached to the manifest/base URL.
    """
    raw_base = str(base_url or "").strip()
    if not raw_base:
        raise ValueError("base_url is required")
    if raw_base.lower().startswith("stremio://"):
        raw_base = "https://" + raw_base[len("stremio://"):]
    parsed = urllib.parse.urlsplit(raw_base)
    if parsed.scheme.lower() not in ("http", "https") or not parsed.netloc:
        raise ValueError("Invalid base_url")

    base_path = (parsed.path or "").rstrip("/")
    if base_path.lower().endswith("/manifest.json"):
        base_path = base_path[:-len("/manifest.json")].rstrip("/")

    res_enc = urllib.parse.quote(str(resource), safe="")
    type_enc = urllib.parse.quote(str(media_type), safe="")
    id_enc = urllib.parse.quote(str(content_id), safe="")

    extra_parts: list[str] = []
    if isinstance(extra, dict):
        for k, v in extra.items():
            if v is None:
                continue
            sval = str(v).strip()
            if not sval:
                continue
            k_enc = urllib.parse.quote(str(k), safe="")
            v_enc = urllib.parse.quote(sval, safe="")
            extra_parts.append(f"{k_enc}={v_enc}")

    if extra_parts:
        extra_seg = "&".join(extra_parts)
        rel_path = f"{base_path}/{res_enc}/{type_enc}/{id_enc}/{extra_seg}.json"
    else:
        rel_path = f"{base_path}/{res_enc}/{type_enc}/{id_enc}.json"

    return urllib.parse.urlunsplit((parsed.scheme.lower(), parsed.netloc, rel_path, parsed.query, ""))


def _parse_resource_rule(entry) -> dict | None:
    if isinstance(entry, str):
        name = entry.strip()
        if not name:
            return None
        return {"name": name, "types": [], "idPrefixes": []}
    if isinstance(entry, dict):
        name = str(entry.get("name") or "").strip()
        if not name:
            return None
        types = _as_str_list(entry.get("types"))
        prefixes = _as_str_list(entry.get("idPrefixes") or entry.get("idPrefix"))
        return {"name": name, "types": types, "idPrefixes": prefixes}
    return None


def _parse_catalog_def(entry, fallback_name: str = "") -> dict | None:
    if not isinstance(entry, dict):
        return None
    ctype = str(entry.get("type") or "").strip()
    cid = str(entry.get("id") or "").strip()
    if not ctype or not cid:
        return None
    name = str(entry.get("name") or "").strip() or cid or fallback_name

    supports_search = False
    search_required = False
    supports_skip = False
    has_other_required = False
    genres: list[str] = []
    normalized_extra: list[dict] = []

    raw_extra = entry.get("extra")
    if isinstance(raw_extra, list):
        for ex in raw_extra:
            if not isinstance(ex, dict):
                continue
            ex_name = str(ex.get("name") or "").strip()
            if not ex_name:
                continue
            is_req = bool(ex.get("isRequired", False))
            options = _as_str_list(ex.get("options"))
            normalized_extra.append({
                "name": ex_name,
                "isRequired": is_req,
                "options": options,
            })
            if ex_name == "search":
                supports_search = True
                if is_req:
                    search_required = True
            elif ex_name == "skip":
                supports_skip = True
            elif ex_name == "genre":
                if options:
                    genres = options
                if is_req:
                    has_other_required = True
            elif is_req:
                has_other_required = True

    extra_supported = _as_str_list(entry.get("extraSupported"))
    extra_required = _as_str_list(entry.get("extraRequired"))
    if "search" in extra_supported or "search" in extra_required:
        supports_search = True
    if "search" in extra_required:
        search_required = True
    if "skip" in extra_supported:
        supports_skip = True
    for req_name in extra_required:
        if req_name != "search":
            has_other_required = True

    if not genres:
        genres = _as_str_list(entry.get("genres"))

    # Allow already-normalized catalog dicts to roundtrip cleanly
    if "supportsSearch" in entry and not raw_extra and not extra_supported:
        supports_search = bool(entry.get("supportsSearch"))
    if "searchRequired" in entry and not raw_extra and not extra_required:
        search_required = bool(entry.get("searchRequired"))
    if "supportsSkip" in entry and not raw_extra and not extra_supported:
        supports_skip = bool(entry.get("supportsSkip"))
    if "hasRequiredExtra" in entry and not raw_extra and not extra_required:
        has_other_required = bool(entry.get("hasRequiredExtra"))

    return {
        "type": ctype,
        "id": cid,
        "name": name,
        "supportsSearch": supports_search,
        "searchRequired": search_required,
        "supportsSkip": supports_skip,
        "hasRequiredExtra": has_other_required,
        "genres": genres,
    }


def parse_manifest(raw_json, transport_url: str, enabled: bool = True) -> dict:
    """Parse a Stremio v3 manifest dict (or JSON string) into normalized AddonManifest dict."""
    if isinstance(raw_json, str):
        try:
            raw_json = json.loads(raw_json)
        except json.JSONDecodeError as exc:
            raise ValueError(f"ملف manifest.json غير صالح: {exc}") from None
    if not isinstance(raw_json, dict):
        raise ValueError("ملف manifest.json غير صالح")

    addon_id = _clean_text(raw_json.get("id"), 256)
    name = _clean_text(raw_json.get("name"), 256)
    if not addon_id or not name:
        raise ValueError("الإضافة تفتقد الحقول الأساسية (id / name)")

    norm_transport = normalize_manifest_url(transport_url or raw_json.get("transportUrl") or "")
    base_url = extract_base_url(norm_transport)

    types = _as_str_list(raw_json.get("types"))
    id_prefixes = _as_str_list(raw_json.get("idPrefixes") or raw_json.get("idPrefix"))

    resources: list[dict] = []
    for item in (raw_json.get("resources") or []):
        parsed_rule = _parse_resource_rule(item)
        if parsed_rule is not None:
            resources.append(parsed_rule)

    catalogs: list[dict] = []
    for item in (raw_json.get("catalogs") or []):
        parsed_cat = _parse_catalog_def(item, fallback_name=name)
        if parsed_cat is not None:
            catalogs.append(parsed_cat)

    addon = {
        "id": addon_id,
        "name": name,
        "version": _clean_text(raw_json.get("version") or "0.0.0", 64),
        "description": _clean_text(raw_json.get("description") or "", 1024),
        "logo": _safe_http_url(raw_json.get("logo")),
        "background": _safe_http_url(raw_json.get("background")),
        "transportUrl": norm_transport,
        "baseUrl": base_url,
        "types": types,
        "idPrefixes": id_prefixes,
        "resources": resources,
        "catalogs": catalogs,
        "enabled": bool(enabled),
        "isDefault": bool(raw_json.get("isDefault", False)),
    }
    addon["supportsCatalogs"] = bool(catalogs) or addon_supports_resource(addon, "catalog")
    addon["supportsMeta"] = addon_supports_resource(addon, "meta")
    addon["supportsStreams"] = addon_supports_resource(addon, "stream")
    addon["supportsSubtitles"] = addon_supports_resource(addon, "subtitles")
    return addon


def addon_supports_resource(
    addon: dict,
    resource: str,
    media_type: str | None = None,
    content_id: str | None = None,
) -> bool:
    """Check whether an addon manifest supports a Stremio v3 resource for optional type/id."""
    if not isinstance(addon, dict) or not resource:
        return False
    res_target = str(resource).strip()
    top_types = _as_str_list(addon.get("types"))
    top_prefixes = _as_str_list(addon.get("idPrefixes"))

    matched_explicit = False
    for raw_rule in (addon.get("resources") or []):
        rule = _parse_resource_rule(raw_rule)
        if rule is None or rule["name"] != res_target:
            continue
        matched_explicit = True
        eff_types = rule["types"] if rule["types"] else top_types
        if media_type and eff_types and media_type not in eff_types:
            continue
        eff_prefixes = rule["idPrefixes"] if rule["idPrefixes"] else top_prefixes
        if content_id and eff_prefixes:
            if not any(str(content_id).startswith(prefix) for prefix in eff_prefixes):
                continue
        return True

    # Protocol v3 convenience: addons defining catalogs implicitly serve the catalog resource
    if res_target == "catalog" and not matched_explicit:
        catalogs = addon.get("catalogs") or []
        if catalogs:
            if not media_type:
                return True
            return any(isinstance(c, dict) and c.get("type") == media_type for c in catalogs)

    return False


# ---------------------------------------------------------------------------
# Language Normalization & Subtitle Decoding / WebVTT Conversion
# ---------------------------------------------------------------------------

_LANG_MAP = {
    "ar": "ar",
    "ara": "ar",
    "arb": "ar",
    "arabic": "ar",
    "العربية": "ar",
    "عربي": "ar",
    "عربية": "ar",
    "en": "en",
    "eng": "en",
    "english": "en",
    "الإنجليزية": "en",
    "انجليزي": "en",
    "إنجليزي": "en",
    "fr": "fr",
    "fre": "fr",
    "fra": "fr",
    "french": "fr",
    "الفرنسية": "fr",
    "tr": "tr",
    "tur": "tr",
    "turkish": "tr",
    "التركية": "tr",
    "es": "es",
    "spa": "es",
    "spanish": "es",
    "الإسبانية": "es",
    "de": "de",
    "ger": "de",
    "deu": "de",
    "german": "de",
    "الألمانية": "de",
    "it": "it",
    "ita": "it",
    "italian": "it",
    "الإيطالية": "it",
    "ru": "ru",
    "rus": "ru",
    "russian": "ru",
    "الروسية": "ru",
    "pt": "pt",
    "por": "pt",
    "pob": "pt",
    "pb": "pt",
    "portuguese": "pt",
    "البرتغالية": "pt",
    "ja": "ja",
    "jpn": "ja",
    "japanese": "ja",
    "اليابانية": "ja",
    "ko": "ko",
    "kor": "ko",
    "korean": "ko",
    "الكورية": "ko",
    "zh": "zh",
    "zho": "zh",
    "chi": "zh",
    "chinese": "zh",
    "الصينية": "zh",
    "fa": "fa",
    "fas": "fa",
    "per": "fa",
    "persian": "fa",
    "farsi": "fa",
    "الفارسية": "fa",
    "ur": "ur",
    "urd": "ur",
    "urdu": "ur",
    "الأردية": "ur",
    "hi": "hi",
    "hin": "hi",
    "hindi": "hi",
    "الهندية": "hi",
    "nl": "nl",
    "nld": "nl",
    "dut": "nl",
    "dutch": "nl",
    "pl": "pl",
    "pol": "pl",
    "polish": "pl",
    "sv": "sv",
    "swe": "sv",
    "swedish": "sv",
    "el": "el",
    "ell": "el",
    "gre": "el",
    "greek": "el",
    "id": "id",
    "ind": "id",
    "indonesian": "id",
    "ms": "ms",
    "msa": "ms",
    "may": "ms",
    "malay": "ms",
    "uk": "uk",
    "ukr": "uk",
    "ukrainian": "uk",
    "ro": "ro",
    "ron": "ro",
    "rum": "ro",
    "romanian": "ro",
    "cs": "cs",
    "ces": "cs",
    "cze": "cs",
    "czech": "cs",
    "hu": "hu",
    "hun": "hu",
    "hungarian": "hu",
    "he": "he",
    "heb": "he",
    "hebrew": "he",
    "th": "th",
    "tha": "th",
    "thai": "th",
    "vi": "vi",
    "vie": "vi",
    "vietnamese": "vi",
    "und": "und",
}

_LANG_DISPLAY_AR = {
    "ar": "العربية",
    "en": "الإنجليزية",
    "fr": "الفرنسية",
    "tr": "التركية",
    "es": "الإسبانية",
    "de": "الألمانية",
    "it": "الإيطالية",
    "ru": "الروسية",
    "pt": "البرتغالية",
    "ja": "اليابانية",
    "ko": "الكورية",
    "zh": "الصينية",
    "fa": "الفارسية",
    "ur": "الأردية",
    "hi": "الهندية",
    "nl": "الهولندية",
    "pl": "البولندية",
    "sv": "السويدية",
    "el": "اليونانية",
    "id": "الإندونيسية",
    "ms": "الماليزية",
    "uk": "الأوكرانية",
    "ro": "الرومانية",
    "cs": "التشيكية",
    "hu": "المجرية",
    "he": "العبرية",
    "th": "التايلاندية",
    "vi": "الفيتنامية",
    "und": "غير محددة",
}


def normalize_lang_code(raw: str) -> str:
    """Normalize ISO 639-1/2/BCP-47 or language names (e.g. ``ara``, ``ar-SA``, ``Arabic`` -> ``ar``)."""
    val = str(raw or "").strip().lower()
    if not val:
        return "und"
    if val in _LANG_MAP:
        return _LANG_MAP[val]
    # Split BCP-47 tags like "ar-sa", "en_us", "pt-br"
    primary = re.split(r"[-_\s/]", val, maxsplit=1)[0]
    if primary in _LANG_MAP:
        return _LANG_MAP[primary]
    return primary or "und"


def display_lang_arabic(code: str) -> str:
    """Return Arabic display name for a language code (e.g. ``ar`` -> ``العربية``)."""
    norm = normalize_lang_code(code)
    if norm in _LANG_DISPLAY_AR:
        return _LANG_DISPLAY_AR[norm]
    raw = str(code or "").strip()
    return raw.upper() if raw else "غير محددة"


_ARABIC_WORD_RE = re.compile(r"[\u0600-\u06FF]{2,}")


def decode_subtitle_bytes(raw: bytes, lang: str = "") -> str:
    """Decode raw subtitle bytes handling BOM, UTF-8, UTF-16, Windows-1256 (Arabic), CP1252, Latin-1."""
    if not raw:
        return ""
    if raw.startswith(b"\xef\xbb\xbf"):
        try:
            return raw.decode("utf-8-sig")
        except UnicodeDecodeError:
            pass
    if raw.startswith((b"\xff\xfe", b"\xfe\xff")):
        try:
            return raw.decode("utf-16")
        except UnicodeDecodeError:
            pass

    # Strict UTF-8 first (covers modern Arabic, English, and global UTF-8 SRTs)
    try:
        return raw.decode("utf-8")
    except UnicodeDecodeError:
        pass

    norm_lang = normalize_lang_code(lang) if lang else ""
    if norm_lang == "ar":
        try:
            return raw.decode("cp1256")
        except UnicodeDecodeError:
            pass

    # Heuristic between cp1256 (Arabic) and cp1252 (Western European)
    cp1256_text = None
    try:
        cp1256_text = raw.decode("cp1256")
    except UnicodeDecodeError:
        cp1256_text = None

    if cp1256_text is not None:
        arabic_words = len(_ARABIC_WORD_RE.findall(cp1256_text))
        if arabic_words >= 2:
            return cp1256_text

    for enc in ("cp1252", "cp1256", "latin-1"):
        try:
            return raw.decode(enc)
        except UnicodeDecodeError:
            continue
    return raw.decode("utf-8", "replace")


_SRT_TIME_LINE_RE = re.compile(
    r"^\s*(\d{1,2}:)?(\d{1,2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}:)?(\d{1,2}):(\d{2})[,.](\d{1,3})(.*)$"
)
_ASS_TIME_RE = re.compile(r"^(\d+):(\d{1,2}):(\d{2})[.,](\d{1,3})$")
_ASS_TAG_RE = re.compile(r"\{\\[^}]*\}")
_HTML_STRIP_RE = re.compile(r"</?font[^>]*>|<\{?[^>]*>", re.IGNORECASE)


def _format_ts(hours: int, minutes: int, seconds: int, millis: int, sep: str = ".") -> str:
    return f"{hours:02d}:{minutes:02d}:{seconds:02d}{sep}{millis:03d}"


def _norm_ms(ms_str: str) -> int:
    s = str(ms_str or "0").strip()
    if len(s) == 1:
        return int(s) * 100
    if len(s) == 2:
        return int(s) * 10
    return int(s[:3])


def _clean_cue_line(line: str) -> str:
    cleaned = _ASS_TAG_RE.sub("", line)
    cleaned = _HTML_STRIP_RE.sub("", cleaned)
    return cleaned.strip()


def _parse_ass_time(raw: str) -> tuple[int, int, int, int] | None:
    m = _ASS_TIME_RE.match(str(raw or "").strip())
    if not m:
        return None
    h = int(m.group(1))
    mi = int(m.group(2))
    s = int(m.group(3))
    frac = m.group(4)
    # ASS uses centiseconds (2 digits)
    ms = _norm_ms(frac)
    return h, mi, s, ms


def _ass_to_cues(text: str) -> list[tuple[tuple[int, int, int, int], tuple[int, int, int, int], str]]:
    cues = []
    start_idx, end_idx, text_idx = 1, 2, 9
    in_events = False
    for raw_line in text.split("\n"):
        line = raw_line.strip()
        if not line:
            continue
        low = line.lower()
        if low.startswith("[events]"):
            in_events = True
            continue
        if low.startswith("[") and low.endswith("]") and in_events:
            in_events = False
            continue
        if low.startswith("format:") and in_events:
            cols = [c.strip().lower() for c in line.split(":", 1)[1].split(",")]
            if "start" in cols:
                start_idx = cols.index("start")
            if "end" in cols:
                end_idx = cols.index("end")
            if "text" in cols:
                text_idx = cols.index("text")
            continue
        if low.startswith("dialogue:"):
            payload = line.split(":", 1)[1].lstrip()
            max_splits = max(start_idx, end_idx, text_idx)
            parts = payload.split(",", max_splits)
            if len(parts) <= max_splits:
                continue
            ts_start = _parse_ass_time(parts[start_idx])
            ts_end = _parse_ass_time(parts[end_idx])
            if not ts_start or not ts_end:
                continue
            body = parts[text_idx]
            body = body.replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ")
            body_lines = [_clean_cue_line(ln) for ln in body.split("\n")]
            body_clean = "\n".join(ln for ln in body_lines if ln)
            if body_clean:
                cues.append((ts_start, ts_end, body_clean))
    return cues


def _srt_or_vtt_to_cues(text: str) -> list[tuple[tuple[int, int, int, int], tuple[int, int, int, int], str]]:
    cues = []
    lines = text.split("\n")
    i = 0
    n = len(lines)
    while i < n:
        line = lines[i]
        m = _SRT_TIME_LINE_RE.match(line)
        if not m:
            i += 1
            continue
        h1 = int(m.group(1).rstrip(":")) if m.group(1) else 0
        m1, s1, ms1 = int(m.group(2)), int(m.group(3)), _norm_ms(m.group(4))
        h2 = int(m.group(5).rstrip(":")) if m.group(5) else 0
        m2, s2, ms2 = int(m.group(6)), int(m.group(7)), _norm_ms(m.group(8))
        i += 1
        text_lines = []
        while i < n and lines[i].strip() != "":
            # Guard against missing blank line before next cue
            if _SRT_TIME_LINE_RE.match(lines[i]):
                break
            if (
                re.fullmatch(r"\s*\d+\s*", lines[i])
                and i + 1 < n
                and _SRT_TIME_LINE_RE.match(lines[i + 1])
            ):
                i += 1
                break
            cleaned = _clean_cue_line(lines[i])
            if cleaned:
                text_lines.append(cleaned)
            i += 1
        if text_lines:
            cues.append(((h1, m1, s1, ms1), (h2, m2, s2, ms2), "\n".join(text_lines)))
    return cues


def subtitle_to_vtt(text: str) -> tuple[str, str, int]:
    """Convert SRT, ASS/SSA, or WebVTT text into ``(vtt_text, srt_text, cue_count)``."""
    norm = (text or "").replace("\r\n", "\n").replace("\r", "\n").lstrip("\ufeff")
    if not norm.strip():
        return "", "", 0

    is_ass = ("[events]" in norm.lower() or re.search(r"(?im)^dialogue\s*:", norm) is not None)
    if is_ass:
        cues = _ass_to_cues(norm)
    else:
        cues = _srt_or_vtt_to_cues(norm)

    if not cues:
        return "", "", 0

    vtt_parts = ["WEBVTT", ""]
    srt_parts = []
    for idx, (t1, t2, body) in enumerate(cues, start=1):
        vtt_ts = f"{_format_ts(*t1, '.')} --> {_format_ts(*t2, '.')}"
        srt_ts = f"{_format_ts(*t1, ',')} --> {_format_ts(*t2, ',')}"
        vtt_parts.append(f"{vtt_ts}\n{body}\n")
        srt_parts.append(f"{idx}\n{srt_ts}\n{body}\n")

    vtt_text = "\n".join(vtt_parts).strip() + "\n"
    srt_text = "\n".join(srt_parts).strip() + "\n"
    return vtt_text, srt_text, len(cues)


# ---------------------------------------------------------------------------
# HTTP Transport Layer (stdlib, gzip/deflate, bounded timeouts & sizes)
# ---------------------------------------------------------------------------

def _decompress_body(raw: bytes, content_encoding: str) -> bytes:
    enc = (content_encoding or "").lower().strip()
    if enc == "gzip" or raw[:2] == b"\x1f\x8b":
        try:
            return gzip.decompress(raw)
        except OSError:
            return raw
    if enc == "deflate":
        for wbits in (zlib.MAX_WBITS, -zlib.MAX_WBITS):
            try:
                return zlib.decompress(raw, wbits)
            except zlib.error:
                continue
    return raw


def _is_loopback_url(url: str) -> bool:
    try:
        host = (urllib.parse.urlsplit(str(url or "")).hostname or "").lower()
    except ValueError:
        return False
    return host in ("127.0.0.1", "localhost", "::1") or host.startswith("127.")


def _effective_addon_timeout(url: str, timeout: float, loopback_timeout: float = _LOOPBACK_TIMEOUT_SEC) -> float:
    base = max(0.5, float(timeout))
    if _is_loopback_url(url):
        return min(base, float(loopback_timeout))
    return base


def _http_fetch(
    url: str,
    method: str = "GET",
    body: bytes | None = None,
    headers: dict | None = None,
    timeout: float = 15,
    max_bytes: int = _MAX_JSON_BYTES,
) -> tuple[int, dict, bytes]:
    safe_url = _safe_http_url(url)
    if not safe_url:
        raise ValueError("رابط HTTP غير صالح")

    req_headers = {
        "User-Agent": _USER_AGENT,
        "Accept": "application/json, text/plain, */*",
        "Accept-Encoding": "gzip, deflate",
    }
    if headers:
        req_headers.update(sanitize_request_headers(headers))

    req = urllib.request.Request(safe_url, data=body, headers=req_headers, method=method)
    ctx = _SSL_CTX if safe_url.lower().startswith("https://") else None
    eff_timeout = max(0.5, float(timeout))
    if _is_loopback_url(safe_url):
        handlers: list = [urllib.request.ProxyHandler({})]
        if ctx is not None:
            handlers.append(urllib.request.HTTPSHandler(context=ctx))
        opener = urllib.request.build_opener(*handlers)
        resp_ctx = opener.open(req, timeout=eff_timeout)
    else:
        resp_ctx = urllib.request.urlopen(req, timeout=eff_timeout, context=ctx)
    with resp_ctx as resp:
        status = getattr(resp, "status", None) or resp.getcode() or 200
        resp_headers = {k.lower(): v for k, v in resp.headers.items()} if resp.headers else {}
        raw = resp.read(max_bytes + 1)
        if len(raw) > max_bytes:
            raw = raw[:max_bytes]
        data = _decompress_body(raw, resp_headers.get("content-encoding", ""))
        return int(status), resp_headers, data


def _http_get_json(url: str, timeout: float = 15) -> dict:
    _status, _headers, data = _http_fetch(url, method="GET", timeout=timeout, max_bytes=_MAX_JSON_BYTES)
    try:
        parsed = json.loads(data.decode("utf-8", "replace"))
    except json.JSONDecodeError as exc:
        raise ValueError(f"استجابة JSON غير صالحة من الخادم: {exc}") from None
    if not isinstance(parsed, dict):
        raise ValueError("استجابة غير متوقعة من الخادم")
    return parsed


def _http_post_json(url: str, payload: dict, timeout: float = 20) -> dict:
    encoded = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    _status, _headers, data = _http_fetch(
        url,
        method="POST",
        body=encoded,
        headers={"Content-Type": "application/json; charset=utf-8"},
        timeout=timeout,
        max_bytes=_MAX_JSON_BYTES,
    )
    try:
        parsed = json.loads(data.decode("utf-8", "replace"))
    except json.JSONDecodeError as exc:
        raise ValueError(f"استجابة JSON غير صالحة من الخادم: {exc}") from None
    if not isinstance(parsed, dict):
        raise ValueError("استجابة غير متوقعة من الخادم")
    return parsed


# ---------------------------------------------------------------------------
# StremioStore (Thread-Safe Persistent Store)
# ---------------------------------------------------------------------------

class StremioStore:
    """Thread-safe persistent store for Stremio addons, library, and settings."""

    def __init__(self, app_dir: str | None = None, state_path: str | None = None):
        if state_path:
            self._state_path = os.path.abspath(str(state_path))
        else:
            base = os.path.abspath(str(app_dir or "."))
            self._state_path = os.path.join(base, "stremio_state.json")
        self._lock = threading.RLock()
        self._state = self._load_or_init()

    @property
    def state_path(self) -> str:
        return self._state_path

    def _default_state(self) -> dict:
        return {
            "version": 1,
            "initialized": True,
            "addons": [
                _default_cinemeta_manifest(),
                _default_opensubtitles_manifest(),
            ],
            "library": [],
            "continueWatching": [],
            "settings": dict(DEFAULT_SETTINGS),
        }

    def _sanitize_settings(self, raw_settings) -> dict:
        merged = dict(DEFAULT_SETTINGS)
        if not isinstance(raw_settings, dict):
            return merged
        if "streamingServerUrl" in raw_settings:
            url_val = str(raw_settings.get("streamingServerUrl") or "").strip().rstrip("/")
            if url_val:
                safe = _safe_http_url(url_val)
                merged["streamingServerUrl"] = safe.rstrip("/") if safe else ""
            else:
                merged["streamingServerUrl"] = ""
        if "p2pEnabled" in raw_settings:
            merged["p2pEnabled"] = bool(raw_settings.get("p2pEnabled"))
        if "preferredSubLang" in raw_settings:
            lang = str(raw_settings.get("preferredSubLang") or "ar").strip().lower()
            merged["preferredSubLang"] = "all" if lang == "all" else normalize_lang_code(lang)
        if "autoFetchSubs" in raw_settings:
            merged["autoFetchSubs"] = bool(raw_settings.get("autoFetchSubs"))
        if "accountEmail" in raw_settings:
            merged["accountEmail"] = _clean_text(raw_settings.get("accountEmail"), 256)
        if "torrentCacheDir" in raw_settings:
            raw_dir = _CTRL_RE.sub("", str(raw_settings.get("torrentCacheDir") or "")).replace("\x00", "").strip()
            merged["torrentCacheDir"] = raw_dir[:1024]
        if "torrentCacheMaxMb" in raw_settings:
            mb = _safe_int(raw_settings.get("torrentCacheMaxMb"), _TORRENT_CACHE_DEFAULT_MB)
            merged["torrentCacheMaxMb"] = max(_TORRENT_CACHE_MIN_MB, min(_TORRENT_CACHE_MAX_MB, mb))
        return merged

    @staticmethod
    def _safe_float(value, default: float = 0.0) -> float:
        if isinstance(value, bool) or value is None:
            return default
        try:
            f = float(value)
            if f != f or f in (float("inf"), float("-inf")):
                return default
            return f
        except (TypeError, ValueError):
            return default

    def _normalize_continue_watching_item(self, raw: dict) -> dict:
        if not isinstance(raw, dict):
            raise ValueError("عنصر المتابعة غير صالح")
        stremio_id = _clean_text(raw.get("stremioId") or raw.get("id"), 256)
        if not stremio_id:
            raise ValueError("عنصر المتابعة يتطلب الحقل stremioId")

        parts = stremio_id.split(":")
        derived_imdb = parts[0].strip() if len(parts) >= 1 and parts[0].strip().lower().startswith("tt") else ""
        derived_season = _safe_int(parts[1], 0) if len(parts) >= 3 else 0
        derived_episode = _safe_int(parts[2], 0) if len(parts) >= 3 else 0

        imdb_id = _clean_text(raw.get("imdbId"), 128) or derived_imdb or parts[0].strip()
        season = max(0, _safe_int(raw.get("season"), derived_season))
        episode = max(0, _safe_int(raw.get("episode"), derived_episode))
        raw_type = _clean_text(raw.get("type"), 64).lower()
        if raw_type in ("movie", "series", "channel", "tv"):
            media_type = raw_type
        else:
            media_type = "series" if (season > 0 or episode > 0 or len(parts) >= 3) else "movie"

        if raw.get("pos") is not None:
            pos = max(0.0, self._safe_float(raw.get("pos"), 0.0))
        elif raw.get("posMs") is not None:
            pos = max(0.0, self._safe_float(raw.get("posMs"), 0.0) / 1000.0)
        else:
            pos = 0.0

        if raw.get("dur") is not None:
            dur = max(0.0, self._safe_float(raw.get("dur"), 0.0))
        elif raw.get("durMs") is not None:
            dur = max(0.0, self._safe_float(raw.get("durMs"), 0.0) / 1000.0)
        else:
            dur = 0.0

        if raw.get("pct") is not None:
            pct = max(0.0, min(100.0, self._safe_float(raw.get("pct"), 0.0)))
        elif dur > 0.0:
            pct = max(0.0, min(100.0, (pos / dur) * 100.0))
        else:
            pct = 0.0

        raw_ts = raw.get("updatedAt")
        if raw_ts is None:
            raw_ts = raw.get("updatedAtMs")
        updated_at = _safe_int(raw_ts, 0)
        if updated_at <= 0:
            updated_at = int(time.time() * 1000)
        elif updated_at < 10_000_000_000:
            updated_at = updated_at * 1000

        return {
            "stremioId": stremio_id,
            "imdbId": imdb_id,
            "type": media_type,
            "title": _clean_text(raw.get("title") or raw.get("name") or stremio_id, 256),
            "poster": _safe_http_url(raw.get("poster")),
            "season": season,
            "episode": episode,
            "pos": round(pos, 2),
            "dur": round(dur, 2),
            "pct": round(pct, 1),
            "bingeGroup": _clean_text(raw.get("bingeGroup"), 256),
            "streamName": _clean_text(raw.get("streamName"), 256),
            "updatedAt": int(updated_at),
        }

    def _normalize_library_item(self, meta_dict: dict) -> dict:
        if not isinstance(meta_dict, dict):
            raise ValueError("عنصر المكتبة غير صالح")
        item_id = _clean_text(meta_dict.get("id"), 256)
        media_type = _clean_text(meta_dict.get("type"), 64)
        if not item_id or not media_type:
            raise ValueError("عنصر المكتبة يتطلب الحقلين id و type")
        return {
            "id": item_id,
            "type": media_type,
            "name": _clean_text(meta_dict.get("name") or item_id, 256),
            "poster": _safe_http_url(meta_dict.get("poster")),
            "background": _safe_http_url(meta_dict.get("background")),
            "logo": _safe_http_url(meta_dict.get("logo")),
            "description": _clean_text(meta_dict.get("description"), 1024),
            "releaseInfo": _clean_text(meta_dict.get("releaseInfo") or meta_dict.get("year"), 64),
            "imdbRating": _clean_text(meta_dict.get("imdbRating"), 16),
            "genres": _as_str_list(meta_dict.get("genres"))[:12],
            "addedAt": _safe_int(meta_dict.get("addedAt"), int(time.time())),
        }

    def _load_or_init(self) -> dict:
        with self._lock:
            if os.path.isfile(self._state_path):
                try:
                    with open(self._state_path, "r", encoding="utf-8") as fh:
                        loaded = json.load(fh)
                    if isinstance(loaded, dict) and loaded.get("initialized"):
                        addons = []
                        for item in (loaded.get("addons") or []):
                            if not isinstance(item, dict):
                                continue
                            try:
                                turl = item.get("transportUrl") or ""
                                addons.append(parse_manifest(item, turl, enabled=item.get("enabled", True)))
                            except ValueError:
                                continue
                        library = []
                        seen_lib = set()
                        for entry in (loaded.get("library") or []):
                            if not isinstance(entry, dict):
                                continue
                            try:
                                norm = self._normalize_library_item(entry)
                            except ValueError:
                                continue
                            key = (norm["type"], norm["id"])
                            if key not in seen_lib:
                                seen_lib.add(key)
                                library.append(norm)
                        cw_by_id: dict[str, dict] = {}
                        for entry in (loaded.get("continueWatching") or []):
                            if not isinstance(entry, dict):
                                continue
                            try:
                                norm_cw = self._normalize_continue_watching_item(entry)
                            except ValueError:
                                continue
                            sid = norm_cw["stremioId"]
                            prev_cw = cw_by_id.get(sid)
                            if prev_cw is None or norm_cw["updatedAt"] >= prev_cw["updatedAt"]:
                                cw_by_id[sid] = norm_cw
                        continue_watching = sorted(
                            cw_by_id.values(), key=lambda x: x["updatedAt"], reverse=True
                        )[:_CONTINUE_WATCHING_MAX]
                        return {
                            "version": 1,
                            "initialized": True,
                            "addons": addons,
                            "library": library,
                            "continueWatching": continue_watching,
                            "settings": self._sanitize_settings(loaded.get("settings")),
                        }
                except (OSError, ValueError, TypeError):
                    pass

            state = self._default_state()
            self._state = state
            self._save_locked()
            return state

    def _save_locked(self) -> None:
        parent = os.path.dirname(self._state_path)
        if parent:
            os.makedirs(parent, exist_ok=True)
        tmp = f"{self._state_path}.tmp.{os.getpid()}.{threading.get_ident()}"
        try:
            with open(tmp, "w", encoding="utf-8") as fh:
                json.dump(self._state, fh, ensure_ascii=False, indent=2)
                fh.flush()
                os.fsync(fh.fileno())
            os.replace(tmp, self._state_path)
        finally:
            if os.path.exists(tmp):
                try:
                    os.remove(tmp)
                except OSError:
                    pass

    @staticmethod
    def _url_key(transport_url: str) -> str:
        try:
            return normalize_manifest_url(transport_url)
        except ValueError:
            return str(transport_url or "").strip()

    # ---- Addon CRUD ----

    def get_addons(self) -> list[dict]:
        with self._lock:
            return copy.deepcopy(self._state["addons"])

    def get_enabled_addons(self) -> list[dict]:
        with self._lock:
            return [copy.deepcopy(a) for a in self._state["addons"] if a.get("enabled", True)]

    def get_addon_by_url(self, transport_url: str) -> dict | None:
        target = self._url_key(transport_url)
        with self._lock:
            for addon in self._state["addons"]:
                if self._url_key(addon.get("transportUrl", "")) == target:
                    return copy.deepcopy(addon)
        return None

    def add_or_update_addon(self, manifest_dict: dict) -> dict:
        if not isinstance(manifest_dict, dict):
            raise ValueError("manifest_dict must be a dict")
        turl = manifest_dict.get("transportUrl") or manifest_dict.get("manifestUrl") or ""
        parsed = parse_manifest(manifest_dict, turl, enabled=manifest_dict.get("enabled", True))
        target_key = self._url_key(parsed["transportUrl"])

        with self._lock:
            addons = self._state["addons"]
            for idx, existing in enumerate(addons):
                if self._url_key(existing.get("transportUrl", "")) == target_key:
                    if "enabled" not in manifest_dict:
                        parsed["enabled"] = bool(existing.get("enabled", True))
                    if existing.get("isDefault"):
                        parsed["isDefault"] = True
                    addons[idx] = parsed
                    self._save_locked()
                    return copy.deepcopy(parsed)
            addons.append(parsed)
            self._save_locked()
            return copy.deepcopy(parsed)

    def remove_addon(self, transport_url: str) -> bool:
        target_key = self._url_key(transport_url)
        with self._lock:
            addons = self._state["addons"]
            for idx, existing in enumerate(addons):
                if self._url_key(existing.get("transportUrl", "")) == target_key:
                    del addons[idx]
                    self._save_locked()
                    return True
            return False

    def set_addon_enabled(self, transport_url: str, enabled: bool) -> bool:
        target_key = self._url_key(transport_url)
        with self._lock:
            for addon in self._state["addons"]:
                if self._url_key(addon.get("transportUrl", "")) == target_key:
                    addon["enabled"] = bool(enabled)
                    self._save_locked()
                    return True
            return False

    def disable_addons_by_urls(self, urls: list[str]) -> int:
        """Disable all currently enabled addons matching any URL in ``urls``. Returns disabled count."""
        if not urls:
            return 0
        target_keys = {self._url_key(u) for u in urls if u}
        if not target_keys:
            return 0
        disabled = 0
        with self._lock:
            for addon in self._state["addons"]:
                if self._url_key(addon.get("transportUrl", "")) in target_keys:
                    if addon.get("enabled", True):
                        addon["enabled"] = False
                        disabled += 1
            if disabled:
                self._save_locked()
        return disabled

    def reorder_addon(self, from_idx: int, to_idx: int) -> list[dict]:
        with self._lock:
            addons = self._state["addons"]
            count = len(addons)
            fi = _safe_int(from_idx, -1)
            ti = _safe_int(to_idx, -1)
            if 0 <= fi < count and 0 <= ti < count and fi != ti:
                item = addons.pop(fi)
                addons.insert(ti, item)
                self._save_locked()
            return copy.deepcopy(addons)

    def import_addons(self, manifests: list[dict], merge: bool = True) -> int:
        if not isinstance(manifests, list):
            return 0
        normalized: list[dict] = []
        seen_keys: set[str] = set()
        for item in manifests:
            if not isinstance(item, dict):
                continue
            turl = item.get("transportUrl") or item.get("manifestUrl") or ""
            try:
                parsed = parse_manifest(item, turl, enabled=item.get("enabled", True))
            except ValueError:
                continue
            k = self._url_key(parsed["transportUrl"])
            if k in seen_keys:
                continue
            seen_keys.add(k)
            normalized.append(parsed)

        with self._lock:
            if not merge:
                self._state["addons"] = normalized
                self._save_locked()
                return len(normalized)

            existing_by_key = {
                self._url_key(a.get("transportUrl", "")): idx
                for idx, a in enumerate(self._state["addons"])
            }
            imported = 0
            for addon in normalized:
                k = self._url_key(addon["transportUrl"])
                if k in existing_by_key:
                    idx = existing_by_key[k]
                    prev = self._state["addons"][idx]
                    addon["enabled"] = bool(prev.get("enabled", True))
                    if prev.get("isDefault"):
                        addon["isDefault"] = True
                    self._state["addons"][idx] = addon
                else:
                    existing_by_key[k] = len(self._state["addons"])
                    self._state["addons"].append(addon)
                imported += 1
            if imported:
                self._save_locked()
            return imported

    # ---- Library (Watchlist) ----

    def get_library(self) -> list[dict]:
        with self._lock:
            return copy.deepcopy(self._state["library"])

    def is_in_library(self, media_type: str, item_id: str) -> bool:
        mtype = str(media_type or "").strip()
        iid = str(item_id or "").strip()
        with self._lock:
            return any(
                item.get("type") == mtype and item.get("id") == iid
                for item in self._state["library"]
            )

    def toggle_library(self, meta_dict: dict) -> bool:
        norm = self._normalize_library_item(meta_dict)
        with self._lock:
            lib = self._state["library"]
            for idx, item in enumerate(lib):
                if item.get("type") == norm["type"] and item.get("id") == norm["id"]:
                    del lib[idx]
                    self._save_locked()
                    return False
            lib.insert(0, norm)
            self._save_locked()
            return True

    # ---- Continue Watching ----

    def get_continue_watching(self) -> list[dict]:
        with self._lock:
            return copy.deepcopy(self._state.get("continueWatching", []))

    def upsert_continue_watching(self, entry: dict) -> dict:
        norm = self._normalize_continue_watching_item(entry)
        sid = norm["stremioId"]
        with self._lock:
            cw = self._state.setdefault("continueWatching", [])
            cw = [item for item in cw if item.get("stremioId") != sid]
            cw.insert(0, norm)
            cw.sort(key=lambda x: _safe_int(x.get("updatedAt"), 0), reverse=True)
            self._state["continueWatching"] = cw[:_CONTINUE_WATCHING_MAX]
            self._save_locked()
            return copy.deepcopy(norm)

    def remove_continue_watching(self, stremio_id: str) -> bool:
        target = _clean_text(stremio_id, 256)
        if not target:
            return False
        with self._lock:
            cw = self._state.setdefault("continueWatching", [])
            before = len(cw)
            cw = [item for item in cw if item.get("stremioId") != target]
            if len(cw) != before:
                self._state["continueWatching"] = cw
                self._save_locked()
                return True
            return False

    # ---- Settings ----

    def get_settings(self) -> dict:
        with self._lock:
            return copy.deepcopy(self._state["settings"])

    def update_settings(self, patch: dict) -> dict:
        if not isinstance(patch, dict):
            return self.get_settings()
        with self._lock:
            combined = dict(self._state["settings"])
            for k in DEFAULT_SETTINGS:
                if k in patch:
                    combined[k] = patch[k]
            self._state["settings"] = self._sanitize_settings(combined)
            self._save_locked()
            return copy.deepcopy(self._state["settings"])

    # ---- Backup Helpers ----

    def export_dict(self) -> dict:
        """Export portable Stremio state for encrypted backups (never contains passwords)."""
        with self._lock:
            return {
                "version": 1,
                "addons": copy.deepcopy(self._state["addons"]),
                "library": copy.deepcopy(self._state["library"]),
                "continueWatching": copy.deepcopy(self._state.get("continueWatching", [])),
                "settings": copy.deepcopy(self._state["settings"]),
            }

    def import_dict(self, data: dict, merge: bool = True) -> int:
        """Import portable Stremio state from a backup dict. Returns total count imported."""
        if not isinstance(data, dict):
            return 0
        count = 0
        with self._lock:
            if isinstance(data.get("addons"), list):
                count += self.import_addons(data["addons"], merge=merge)

            if isinstance(data.get("library"), list):
                incoming_lib: list[dict] = []
                seen_inc: set[tuple[str, str]] = set()
                for entry in data["library"]:
                    if not isinstance(entry, dict):
                        continue
                    try:
                        norm = self._normalize_library_item(entry)
                    except ValueError:
                        continue
                    k = (norm["type"], norm["id"])
                    if k not in seen_inc:
                        seen_inc.add(k)
                        incoming_lib.append(norm)
                if not merge:
                    self._state["library"] = incoming_lib
                    count += len(incoming_lib)
                else:
                    existing_keys = {
                        (item["type"], item["id"]) for item in self._state["library"]
                    }
                    for norm in incoming_lib:
                        k = (norm["type"], norm["id"])
                        if k not in existing_keys:
                            self._state["library"].append(norm)
                            existing_keys.add(k)
                            count += 1

            if isinstance(data.get("continueWatching"), list):
                incoming_cw: dict[str, dict] = {}
                for entry in data["continueWatching"]:
                    if not isinstance(entry, dict):
                        continue
                    try:
                        norm_cw = self._normalize_continue_watching_item(entry)
                    except ValueError:
                        continue
                    sid = norm_cw["stremioId"]
                    prev_in = incoming_cw.get(sid)
                    if prev_in is None or norm_cw["updatedAt"] >= prev_in["updatedAt"]:
                        incoming_cw[sid] = norm_cw
                if not merge:
                    merged_list = sorted(
                        incoming_cw.values(), key=lambda x: x["updatedAt"], reverse=True
                    )[:_CONTINUE_WATCHING_MAX]
                    self._state["continueWatching"] = merged_list
                    count += len(merged_list)
                else:
                    cur_map = {
                        item["stremioId"]: item
                        for item in self._state.get("continueWatching", [])
                        if isinstance(item, dict) and item.get("stremioId")
                    }
                    for sid, norm_cw in incoming_cw.items():
                        existing = cur_map.get(sid)
                        if existing is None or norm_cw["updatedAt"] > _safe_int(existing.get("updatedAt"), 0):
                            cur_map[sid] = norm_cw
                            count += 1
                    self._state["continueWatching"] = sorted(
                        cur_map.values(), key=lambda x: _safe_int(x.get("updatedAt"), 0), reverse=True
                    )[:_CONTINUE_WATCHING_MAX]

            if isinstance(data.get("settings"), dict):
                if not merge:
                    self._state["settings"] = self._sanitize_settings(data["settings"])
                else:
                    merged_settings = dict(self._state["settings"])
                    sanitized_in = self._sanitize_settings(data["settings"])
                    for k, v in sanitized_in.items():
                        if k not in data["settings"]:
                            continue
                        cur = merged_settings.get(k)
                        if cur == DEFAULT_SETTINGS.get(k) and v != DEFAULT_SETTINGS.get(k):
                            merged_settings[k] = v
                    self._state["settings"] = self._sanitize_settings(merged_settings)

            self._save_locked()
        return count

    # ---- Public Snapshot ----

    def get_state_snapshot(
        self,
        p2p_available: bool = False,
        local_server_detected: bool = False,
    ) -> dict:
        with self._lock:
            return {
                "addons": copy.deepcopy(self._state["addons"]),
                "presets": copy.deepcopy(CURATED_PRESETS),
                "library": copy.deepcopy(self._state["library"]),
                "continueWatching": copy.deepcopy(self._state.get("continueWatching", [])),
                "settings": copy.deepcopy(self._state["settings"]),
                "p2p_available": bool(p2p_available),
                "local_server_detected": bool(local_server_detected),
            }


# ---------------------------------------------------------------------------
# Data Normalizers (Meta, Episodes, Streams, Subtitles)
# ---------------------------------------------------------------------------

_YEAR_RE = re.compile(r"\b(19\d{2}|20[0-3]\d)\b")


def _extract_year(text) -> str:
    m = _YEAR_RE.search(str(text or ""))
    return m.group(1) if m else ""


def _normalize_meta_preview(raw: dict, fallback_type: str = "", addon_id: str = "") -> dict | None:
    if not isinstance(raw, dict):
        return None
    mid = _clean_text(raw.get("id") or raw.get("imdb_id"), 256)
    name = _clean_text(raw.get("name"), 256)
    if not mid or not name:
        return None
    mtype = _clean_text(raw.get("type") or fallback_type or "movie", 64)
    release_info = _clean_text(raw.get("releaseInfo") or raw.get("year"), 64)
    return {
        "id": mid,
        "type": mtype,
        "name": name,
        "poster": _safe_http_url(raw.get("poster")),
        "background": _safe_http_url(raw.get("background")),
        "logo": _safe_http_url(raw.get("logo")),
        "description": _clean_text(raw.get("description"), 1500),
        "releaseInfo": release_info,
        "year": _extract_year(raw.get("year") or release_info),
        "imdbRating": _clean_text(raw.get("imdbRating"), 16),
        "genres": _as_str_list(raw.get("genres") or raw.get("genre"))[:12],
        "addonId": _clean_text(addon_id or raw.get("addonId"), 256),
    }


def _normalize_video_episode(raw: dict, parent_id: str) -> dict | None:
    if not isinstance(raw, dict):
        return None
    season = _safe_int(raw.get("season"), 0)
    ep_raw = raw.get("episode") if raw.get("episode") is not None else raw.get("number")
    episode = _safe_int(ep_raw, 0)
    vid = _clean_text(raw.get("id"), 256) or f"{parent_id}:{season}:{episode}"
    title = _clean_text(raw.get("title") or raw.get("name"), 256) or f"Episode {episode}"
    return {
        "id": vid,
        "title": title,
        "season": season,
        "episode": episode,
        "released": _clean_text(raw.get("released") or raw.get("firstAired"), 64),
        "thumbnail": _safe_http_url(raw.get("thumbnail")),
        "overview": _clean_text(raw.get("overview") or raw.get("description"), 1500),
    }


def _normalize_meta_detail(raw: dict, media_type: str, item_id: str) -> dict:
    mid = _clean_text(raw.get("id") or raw.get("imdb_id") or item_id, 256)
    mtype = _clean_text(raw.get("type") or media_type or "movie", 64)
    release_info = _clean_text(raw.get("releaseInfo") or raw.get("year"), 64)

    videos: list[dict] = []
    for entry in (raw.get("videos") or []):
        ep = _normalize_video_episode(entry, mid)
        if ep is not None:
            videos.append(ep)
    videos.sort(key=lambda v: (v["season"], v["episode"], v["released"], v["id"]))

    seasons = sorted({v["season"] for v in videos})

    return {
        "id": mid,
        "type": mtype,
        "name": _clean_text(raw.get("name") or mid, 256),
        "poster": _safe_http_url(raw.get("poster")),
        "background": _safe_http_url(raw.get("background")),
        "logo": _safe_http_url(raw.get("logo")),
        "description": _clean_text(raw.get("description"), 4000),
        "releaseInfo": release_info,
        "year": _extract_year(raw.get("year") or release_info),
        "imdbRating": _clean_text(raw.get("imdbRating"), 16),
        "runtime": _clean_text(raw.get("runtime"), 64),
        "genres": _as_str_list(raw.get("genres") or raw.get("genre")),
        "cast": _as_str_list(raw.get("cast"))[:20],
        "director": _as_str_list(raw.get("director"))[:10],
        "country": _clean_text(raw.get("country"), 128),
        "videos": videos,
        "seasons": seasons,
    }


def _normalize_subtitle(
    raw: dict,
    addon_id: str = "",
    addon_name: str = "",
    is_inline: bool = False,
) -> dict | None:
    if not isinstance(raw, dict):
        return None
    url = _safe_http_url(raw.get("url"))
    if not url:
        return None
    raw_lang = _clean_text(raw.get("lang") or raw.get("language") or "und", 64)
    norm_lang = normalize_lang_code(raw_lang)
    disp_ar = display_lang_arabic(norm_lang)
    sub_id = _clean_text(raw.get("id"), 256) or url
    label = _clean_text(raw.get("label") or raw.get("title") or raw.get("name") or "", 256)
    src_name = _clean_text(
        raw.get("addonName") or addon_name or ("مرفقة بالرابط" if is_inline else "Stremio"),
        128,
    )
    src_id = _clean_text(raw.get("addonId") or addon_id or ("inline" if is_inline else ""), 128)
    return {
        "id": sub_id,
        "url": url,
        "lang": raw_lang,
        "normalizedLang": norm_lang,
        "displayLangAr": disp_ar,
        "addonId": src_id,
        "addonName": src_name,
        "label": label,
        "isInline": bool(raw.get("isInline", is_inline)),
    }


def _build_magnet_uri(info_hash: str, display_name: str = "", sources: list[str] | None = None) -> str:
    ih = str(info_hash or "").strip().lower()
    if not ih:
        return ""
    parts = [f"magnet:?xt=urn:btih:{urllib.parse.quote(ih, safe='')}"]
    if display_name:
        parts.append(f"dn={urllib.parse.quote(display_name[:180], safe='')}")
    trackers: list[str] = []
    for src in (sources or []):
        s = str(src or "").strip()
        if s.lower().startswith("tracker:"):
            tr = s[len("tracker:"):].strip()
            if tr and tr not in trackers:
                trackers.append(tr)
    if not trackers:
        trackers = list(_DEFAULT_TRACKERS)
    for tr in trackers[:16]:
        parts.append(f"tr={urllib.parse.quote(tr, safe='')}")
    return "&".join(parts)


_DEBRID_HINT_RE = re.compile(
    r"(?:\b(?:rd|ad|pm|dl|tb|ed|oc|pk)\+|⚡|\[(?:rd|ad|pm|dl|tb|ed|oc|pk)\+?\]|\bdebrid\b|\bcached\b|\btorbox\b|\breal-?debrid\b|\balldebrid\b)",
    re.IGNORECASE,
)

_SEEDERS_PATTERNS = (
    re.compile(r"👤\s*([0-9][0-9,]*)"),
    re.compile(r"🌱\s*([0-9][0-9,]*)"),
    re.compile(r"\b(?:seeders?|seeds?)\s*[:=]?\s*([0-9][0-9,]*)\b", re.IGNORECASE),
    re.compile(r"(?:^|[\s|·•\-\[(])S\s*[:=]\s*([0-9][0-9,]*)(?![eE]\d)\b", re.IGNORECASE),
)

_DEPRECATED_TEXT_RE = re.compile(
    r"(?:\b(?:deprecated|discontinued|obsolete|shut\s*down|archived|defunct|no\s+longer\s+maintained)\b|متوقفة|مهجورة)",
    re.IGNORECASE,
)


def extract_stream_seeders(text: str) -> int:
    """Extract integer seeder count from stream name/title/description (0 if unknown)."""
    blob = str(text or "")
    if not blob:
        return 0
    for pat in _SEEDERS_PATTERNS:
        m = pat.search(blob)
        if m:
            try:
                return max(0, int(m.group(1).replace(",", "")))
            except ValueError:
                continue
    return 0


def extract_stream_resolution(text: str) -> str:
    """Extract normalized stream resolution ('4k', '1080p', '720p', '480p', or '')."""
    low = str(text or "").lower()
    if re.search(r"\b(?:2160p|4k|uhd)\b", low):
        return "4k"
    if re.search(r"\b1080p\b", low):
        return "1080p"
    if re.search(r"\b720p\b", low):
        return "720p"
    if re.search(r"\b480p\b", low):
        return "480p"
    return ""


def _extract_quality_badges(text: str, kind: str) -> list[str]:
    badges: list[str] = []
    blob = str(text or "")
    low = blob.lower()

    if re.search(r"\b(?:2160p|4k|uhd)\b", low):
        badges.append("4K")
    elif re.search(r"\b1080p\b", low):
        badges.append("1080p")
    elif re.search(r"\b720p\b", low):
        badges.append("720p")
    elif re.search(r"\b480p\b", low):
        badges.append("480p")

    if re.search(r"\b(?:dv|dovi|dolby[\s._-]*vision)\b", low):
        badges.append("DV")
    if re.search(r"\bhdr(?:10\+?)?\b", low):
        badges.append("HDR")

    if kind == "direct":
        if _DEBRID_HINT_RE.search(blob):
            badges.append("⚡ Debrid")
    elif kind == "torrent":
        badges.append("P2P")
    elif kind == "youtube":
        badges.append("YouTube")
    return badges


def _normalize_stream(raw: dict, addon: dict) -> dict | None:
    if not isinstance(raw, dict):
        return None
    url = _safe_http_url(raw.get("url"))
    external_url = _safe_http_url(raw.get("externalUrl"))
    yt_id = _clean_text(raw.get("ytId"), 64)
    info_hash = _clean_text(raw.get("infoHash"), 128).lower()

    if url:
        kind = "direct"
    elif info_hash:
        kind = "torrent"
    elif yt_id:
        kind = "youtube"
    elif external_url:
        kind = "external"
    else:
        return None

    raw_file_idx = raw.get("fileIdx")
    file_idx = _safe_int(raw_file_idx, -1) if raw_file_idx is not None else -1
    if file_idx < 0:
        file_idx = -1

    sources = _as_str_list(raw.get("sources"))
    name = _clean_text(raw.get("name"), 256)
    title = _clean_text(raw.get("title"), 1024)
    description = _clean_text(raw.get("description"), 1024)

    hints = raw.get("behaviorHints") if isinstance(raw.get("behaviorHints"), dict) else {}
    filename = _clean_text(hints.get("filename"), 512)
    video_hash = _clean_text(hints.get("videoHash"), 128)
    video_size = max(0, _safe_int(hints.get("videoSize"), 0))
    binge_group = _clean_text(hints.get("bingeGroup"), 256)
    not_web_ready = bool(hints.get("notWebReady", False))

    proxy_headers = hints.get("proxyHeaders") if isinstance(hints.get("proxyHeaders"), dict) else {}
    request_headers = sanitize_request_headers(proxy_headers.get("request"))

    addon_id = _clean_text(addon.get("id"), 256)
    addon_name = _clean_text(addon.get("name"), 256)

    inline_subs: list[dict] = []
    for sub in (raw.get("subtitles") or []):
        ns = _normalize_subtitle(sub, addon_id=addon_id, addon_name=addon_name or "مرفقة بالرابط", is_inline=True)
        if ns is not None:
            inline_subs.append(ns)

    badge_blob = " ".join(part for part in (name, title, description, filename) if part)
    seeder_blob = "\n".join(part for part in (name, title, description) if part)
    quality_badges = _extract_quality_badges(badge_blob, kind)
    seeders = extract_stream_seeders(seeder_blob)
    resolution = extract_stream_resolution(badge_blob)
    is_debrid = (kind == "direct") or bool(_DEBRID_HINT_RE.search(badge_blob))
    magnet_uri = _build_magnet_uri(info_hash, filename or title or name, sources) if info_hash else ""

    return {
        "url": url,
        "externalUrl": external_url,
        "ytId": yt_id,
        "infoHash": info_hash,
        "fileIdx": file_idx,
        "sources": sources,
        "name": name,
        "title": title,
        "description": description,
        "filename": filename,
        "videoHash": video_hash,
        "videoSize": video_size,
        "bingeGroup": binge_group,
        "notWebReady": not_web_ready,
        "requestHeaders": request_headers,
        "inlineSubtitles": inline_subs,
        "addonId": addon_id,
        "addonName": addon_name,
        "kind": kind,
        "qualityBadges": quality_badges,
        "seeders": seeders,
        "resolution": resolution,
        "isDebrid": is_debrid,
        "magnetUri": magnet_uri,
    }


# ---------------------------------------------------------------------------
# Stremio Client Functions
# ---------------------------------------------------------------------------

def fetch_manifest(url: str, timeout: float = 15) -> dict:
    """Fetch and parse a remote Stremio addon manifest.json."""
    norm_url = normalize_manifest_url(url)
    data = _http_get_json(norm_url, timeout=timeout)
    return parse_manifest(data, norm_url, enabled=True)


def fetch_catalog(
    addon: dict,
    media_type: str,
    catalog_id: str,
    search: str = "",
    genre: str = "",
    skip: int = 0,
    timeout: float = 15,
) -> list[dict]:
    """Fetch catalog items from a single Stremio addon."""
    base_url = addon.get("baseUrl") or extract_base_url(addon.get("transportUrl", ""))
    extra: dict[str, str] = {}
    if search and str(search).strip():
        extra["search"] = str(search).strip()
    if genre and str(genre).strip():
        extra["genre"] = str(genre).strip()
    skip_int = _safe_int(skip, 0)
    if skip_int > 0:
        extra["skip"] = str(skip_int)

    url = build_resource_url(base_url, "catalog", media_type, catalog_id, extra=extra or None)
    data = _http_get_json(url, timeout=timeout)
    metas: list[dict] = []
    addon_id = str(addon.get("id") or "")
    for raw in (data.get("metas") or []):
        preview = _normalize_meta_preview(raw, fallback_type=media_type, addon_id=addon_id)
        if preview is not None:
            metas.append(preview)
    return metas


def fetch_discover_shelves(
    addons: list[dict],
    media_type: str | None = None,
    max_shelves: int = 8,
    timeout: float = 12,
) -> list[dict]:
    """Fetch discover shelves in parallel across enabled catalog addons in deterministic order."""
    limit = max(1, _safe_int(max_shelves, 8))
    candidates: list[tuple[int, dict, dict]] = []
    order_idx = 0
    for addon in (addons or []):
        if not isinstance(addon, dict) or not addon.get("enabled", True):
            continue
        for cat in (addon.get("catalogs") or []):
            if not isinstance(cat, dict):
                continue
            if cat.get("searchRequired") or cat.get("hasRequiredExtra"):
                continue
            if media_type and cat.get("type") != media_type:
                continue
            candidates.append((order_idx, addon, cat))
            order_idx += 1
            if len(candidates) >= limit + 4:
                break
        if len(candidates) >= limit + 4:
            break

    if not candidates:
        return []

    def _load(idx: int, addon: dict, cat: dict):
        try:
            metas = fetch_catalog(addon, cat["type"], cat["id"], timeout=timeout)
            if not metas:
                return None
            cat_title = cat.get("name") or cat.get("id") or addon.get("name") or ""
            return (
                idx,
                {
                    "addonId": addon.get("id", ""),
                    "addonName": addon.get("name", ""),
                    "transportUrl": addon.get("transportUrl", ""),
                    "type": cat["type"],
                    "catalogId": cat["id"],
                    "title": cat_title,
                    "metas": metas,
                },
            )
        except Exception:
            return None

    collected: list[tuple[int, dict]] = []
    workers = min(8, len(candidates))
    with ThreadPoolExecutor(max_workers=workers) as pool:
        futures = [pool.submit(_load, idx, addon, cat) for idx, addon, cat in candidates]
        for fut in as_completed(futures):
            try:
                res = fut.result()
                if res is not None:
                    collected.append(res)
            except Exception:
                continue

    collected.sort(key=lambda pair: pair[0])
    return [shelf for _idx, shelf in collected[:limit]]


def search_catalogs_parallel(
    addons: list[dict],
    query: str,
    media_type: str | None = None,
    timeout: float = 12,
) -> list[dict]:
    """Search across all enabled searchable catalogs in parallel, deduplicated by ``(type, id)``."""
    q = str(query or "").strip()
    if not q:
        return []

    tasks: list[tuple[int, dict, dict]] = []
    idx = 0
    for addon in (addons or []):
        if not isinstance(addon, dict) or not addon.get("enabled", True):
            continue
        for cat in (addon.get("catalogs") or []):
            if not isinstance(cat, dict) or not cat.get("supportsSearch"):
                continue
            if media_type and cat.get("type") != media_type:
                continue
            tasks.append((idx, addon, cat))
            idx += 1

    if not tasks:
        fallback = _default_cinemeta_manifest()
        for cat in fallback["catalogs"]:
            if not cat.get("supportsSearch"):
                continue
            if media_type and cat.get("type") != media_type:
                continue
            tasks.append((idx, fallback, cat))
            idx += 1

    if not tasks:
        return []

    def _run(order_i: int, addon: dict, cat: dict):
        try:
            items = fetch_catalog(addon, cat["type"], cat["id"], search=q, timeout=timeout)
            return order_i, items
        except Exception:
            return order_i, []

    buckets: list[tuple[int, list[dict]]] = []
    workers = min(8, len(tasks))
    with ThreadPoolExecutor(max_workers=workers) as pool:
        futures = [pool.submit(_run, i, addon, cat) for i, addon, cat in tasks]
        for fut in as_completed(futures):
            try:
                buckets.append(fut.result())
            except Exception:
                continue

    buckets.sort(key=lambda pair: pair[0])
    seen: set[tuple[str, str]] = set()
    merged: list[dict] = []
    for _order_i, items in buckets:
        for item in items:
            key = (item["type"], item["id"])
            if key in seen:
                continue
            seen.add(key)
            merged.append(item)
    return merged


def fetch_meta(
    addons: list[dict],
    media_type: str,
    item_id: str,
    timeout: float = 15,
) -> dict:
    """Fetch full metadata for a movie/series, falling back to Cinemeta; sorts episodes & extracts seasons."""
    candidates: list[dict] = []
    seen_urls: set[str] = set()
    for addon in (addons or []):
        if not isinstance(addon, dict) or not addon.get("enabled", True):
            continue
        if addon_supports_resource(addon, "meta", media_type, item_id):
            key = addon.get("transportUrl", "")
            if key not in seen_urls:
                seen_urls.add(key)
                candidates.append(addon)

    cinemeta = _default_cinemeta_manifest()
    if cinemeta["transportUrl"] not in seen_urls and addon_supports_resource(cinemeta, "meta", media_type, item_id):
        candidates.append(cinemeta)

    last_err: Exception | None = None
    for addon in candidates:
        base_url = addon.get("baseUrl") or extract_base_url(addon.get("transportUrl", ""))
        try:
            url = build_resource_url(base_url, "meta", media_type, item_id)
            data = _http_get_json(url, timeout=timeout)
            raw_meta = data.get("meta")
            if isinstance(raw_meta, dict) and (raw_meta.get("id") or raw_meta.get("name")):
                return _normalize_meta_detail(raw_meta, media_type, item_id)
        except Exception as exc:
            last_err = exc
            continue

    if last_err is not None:
        raise ValueError(f"تعذّر جلب تفاصيل العمل: {last_err}") from None
    raise ValueError("لم يُعثر على تفاصيل لهذا العمل")


def _query_single_stream_addon(order_idx: int, addon: dict, media_type: str, item_id: str, timeout: float):
    base_url = addon.get("baseUrl") or extract_base_url(addon.get("transportUrl", ""))
    try:
        url = build_resource_url(base_url, "stream", media_type, item_id)
        eff_timeout = _effective_addon_timeout(url, timeout, _LOOPBACK_TIMEOUT_SEC)
        data = _http_get_json(url, timeout=eff_timeout)
        parsed_streams: list[dict] = []
        for raw_s in (data.get("streams") or []):
            ns = _normalize_stream(raw_s, addon)
            if ns is not None:
                parsed_streams.append(ns)
        return order_idx, parsed_streams, None
    except Exception as exc:
        return order_idx, [], {
            "addonId": addon.get("id", ""),
            "addonName": addon.get("name", ""),
            "error": str(exc)[:240],
        }


def fetch_streams_from_addons(
    addons: list[dict],
    media_type: str,
    item_id: str,
    timeout: float = 8.0,
) -> dict:
    """Fan out in parallel (up to 16 threads, 8s default / 1.5s loopback timeout) across enabled stream addons."""
    matching: list[tuple[int, dict]] = []
    for idx, addon in enumerate(addons or []):
        if not isinstance(addon, dict) or not addon.get("enabled", True):
            continue
        if addon_supports_resource(addon, "stream", media_type, item_id):
            matching.append((idx, addon))

    if not matching:
        return {"streams": [], "addonErrors": [], "streamAddonCount": 0}

    results: list[tuple[int, list[dict], dict | None]] = []
    workers = min(16, len(matching))
    with ThreadPoolExecutor(max_workers=workers) as pool:
        futures = [
            pool.submit(_query_single_stream_addon, idx, addon, media_type, item_id, timeout)
            for idx, addon in matching
        ]
        for fut in as_completed(futures):
            try:
                results.append(fut.result())
            except Exception:
                continue

    results.sort(key=lambda r: r[0])
    all_streams: list[dict] = []
    addon_errors: list[dict] = []
    for _idx, slist, err in results:
        all_streams.extend(slist)
        if err is not None:
            addon_errors.append(err)

    return {
        "streams": all_streams,
        "addonErrors": addon_errors,
        "streamAddonCount": len(matching),
    }


# ---------------------------------------------------------------------------
# Progressive Stream Search Sessions (Auto-Expire 5 min, Max 32 Sessions)
# ---------------------------------------------------------------------------

_STREAM_SEARCH_LOCK = threading.Lock()
_STREAM_SEARCH_SESSIONS: OrderedDict[str, dict] = OrderedDict()
_STREAM_SEARCH_MAX_SESSIONS = 32
_STREAM_SEARCH_TTL_SEC = 300.0
_STREAM_SEARCH_STALE_SEC = 900.0


def _prune_stream_search_sessions_locked(now: float) -> None:
    expired_ids: list[str] = []
    for sid, sess in _STREAM_SEARCH_SESSIONS.items():
        with sess["lock"]:
            is_done = bool(sess["done"])
            fin = float(sess["finishedAt"])
            created = float(sess["createdAt"])
        if is_done and fin > 0.0 and (now - fin) > _STREAM_SEARCH_TTL_SEC:
            expired_ids.append(sid)
        elif (now - created) > _STREAM_SEARCH_STALE_SEC:
            expired_ids.append(sid)
    for sid in expired_ids:
        _STREAM_SEARCH_SESSIONS.pop(sid, None)

    while len(_STREAM_SEARCH_SESSIONS) > _STREAM_SEARCH_MAX_SESSIONS:
        victim = None
        for sid, sess in _STREAM_SEARCH_SESSIONS.items():
            with sess["lock"]:
                if sess["done"]:
                    victim = sid
                    break
        if victim is not None:
            _STREAM_SEARCH_SESSIONS.pop(victim, None)
        else:
            _STREAM_SEARCH_SESSIONS.popitem(last=False)


def start_stream_search(
    addons: list[dict],
    media_type: str,
    item_id: str,
    timeout: float = 8.0,
) -> dict:
    """Start a background progressive stream search querying up to 16 stream addons in parallel."""
    matching: list[tuple[int, dict]] = []
    for idx, addon in enumerate(addons or []):
        if not isinstance(addon, dict) or not addon.get("enabled", True):
            continue
        if addon_supports_resource(addon, "stream", media_type, item_id):
            matching.append((idx, copy.deepcopy(addon)))

    now = time.monotonic()
    search_id = secrets.token_hex(8)
    total = len(matching)
    sess = {
        "searchId": search_id,
        "lock": threading.Lock(),
        "totalAddons": total,
        "streamAddonCount": total,
        "completedAddons": 0,
        "done": total == 0,
        "buckets": {},
        "addonErrors": [],
        "createdAt": now,
        "finishedAt": now if total == 0 else 0.0,
    }

    with _STREAM_SEARCH_LOCK:
        _prune_stream_search_sessions_locked(now)
        _STREAM_SEARCH_SESSIONS[search_id] = sess
        _prune_stream_search_sessions_locked(now)

    if total > 0:
        def _runner() -> None:
            workers = min(16, total)
            try:
                with ThreadPoolExecutor(max_workers=workers) as pool:
                    futures = [
                        pool.submit(_query_single_stream_addon, order_idx, addon, media_type, item_id, timeout)
                        for order_idx, addon in matching
                    ]
                    for fut in as_completed(futures):
                        try:
                            order_idx, slist, err = fut.result()
                        except Exception:
                            order_idx, slist, err = -1, [], None
                        with sess["lock"]:
                            if order_idx >= 0 and slist:
                                sess["buckets"][order_idx] = slist
                            if err is not None:
                                sess["addonErrors"].append(err)
                            sess["completedAddons"] += 1
            finally:
                with sess["lock"]:
                    sess["completedAddons"] = total
                    sess["done"] = True
                    sess["finishedAt"] = time.monotonic()

        t = threading.Thread(
            target=_runner,
            name=f"StremioStreamSearch-{search_id[:6]}",
            daemon=True,
        )
        t.start()

    return {
        "ok": True,
        "searchId": search_id,
        "totalAddons": total,
        "streamAddonCount": total,
    }


def poll_stream_search(search_id: str) -> dict:
    """Poll accumulated streams and progress for a progressive stream search session."""
    sid = str(search_id or "").strip()
    now = time.monotonic()
    with _STREAM_SEARCH_LOCK:
        _prune_stream_search_sessions_locked(now)
        sess = _STREAM_SEARCH_SESSIONS.get(sid)

    if sess is None:
        return {
            "ok": False,
            "searchId": sid,
            "done": True,
            "completedAddons": 0,
            "totalAddons": 0,
            "streams": [],
            "addonErrors": [],
            "streamAddonCount": 0,
            "error": "جلسة البحث غير موجودة أو انتهت صلاحيتها",
        }

    with sess["lock"]:
        streams: list[dict] = []
        for k in sorted(sess["buckets"]):
            streams.extend(copy.deepcopy(sess["buckets"][k]))
        return {
            "ok": True,
            "searchId": sid,
            "done": bool(sess["done"]),
            "completedAddons": int(sess["completedAddons"]),
            "totalAddons": int(sess["totalAddons"]),
            "streams": streams,
            "addonErrors": copy.deepcopy(sess["addonErrors"]),
            "streamAddonCount": int(sess["streamAddonCount"]),
        }


# ---------------------------------------------------------------------------
# Addon Health Checker
# ---------------------------------------------------------------------------

def check_addons_health(addons: list[dict], timeout: float = 5.0) -> list[dict]:
    """Probe all addons in parallel (GET manifest.json; 1.5s timeout on loopback hosts).

    Returns per-addon dicts in manifest order:
    ``{transportUrl, id, name, status ("ok"|"slow"|"dead"|"deprecated"), latencyMs, error}``
    """
    items: list[tuple[int, dict]] = [
        (idx, a) for idx, a in enumerate(addons or []) if isinstance(a, dict)
    ]
    if not items:
        return []

    def _probe(order_idx: int, addon: dict) -> tuple[int, dict]:
        turl = _clean_text(addon.get("transportUrl") or addon.get("manifestUrl"), 2048)
        aid = _clean_text(addon.get("id"), 256)
        aname = _clean_text(addon.get("name"), 256) or aid or turl
        adesc = _clean_text(addon.get("description"), 1024)
        base_result = {
            "transportUrl": turl,
            "id": aid,
            "name": aname,
            "status": "dead",
            "latencyMs": 0,
            "error": "",
        }
        if not turl:
            base_result["error"] = "رابط الإضافة مفقود"
            return order_idx, base_result

        try:
            norm_url = normalize_manifest_url(turl)
        except ValueError as exc:
            base_result["error"] = str(exc)[:240]
            return order_idx, base_result

        eff_timeout = _effective_addon_timeout(norm_url, timeout, _LOOPBACK_TIMEOUT_SEC)
        t0 = time.monotonic()
        try:
            status_code, _hdrs, data = _http_fetch(
                norm_url,
                method="GET",
                timeout=eff_timeout,
                max_bytes=2 * 1024 * 1024,
            )
            latency_ms = int(round((time.monotonic() - t0) * 1000))
            base_result["latencyMs"] = latency_ms

            if status_code in (404, 410):
                base_result["status"] = "deprecated"
                base_result["error"] = f"HTTP {status_code}"
                return order_idx, base_result
            if status_code < 200 or status_code >= 400:
                base_result["status"] = "dead"
                base_result["error"] = f"HTTP {status_code}"
                return order_idx, base_result

            try:
                parsed = json.loads(data.decode("utf-8", "replace"))
            except json.JSONDecodeError as exc:
                base_result["status"] = "dead"
                base_result["error"] = f"JSON غير صالح: {exc}"[:240]
                return order_idx, base_result

            if not isinstance(parsed, dict) or not (parsed.get("id") and parsed.get("name")):
                base_result["status"] = "dead"
                base_result["error"] = "ملف manifest.json غير مكتمل"
                return order_idx, base_result

            fetched_name = _clean_text(parsed.get("name"), 256)
            fetched_desc = _clean_text(parsed.get("description"), 1024)
            hints = parsed.get("behaviorHints") if isinstance(parsed.get("behaviorHints"), dict) else {}
            if (
                bool(hints.get("deprecated"))
                or _DEPRECATED_TEXT_RE.search(" ".join((aname, adesc, fetched_name, fetched_desc)))
            ):
                base_result["status"] = "deprecated"
                base_result["error"] = "إضافة قديمة أو متوقفة"
                return order_idx, base_result

            base_result["status"] = "slow" if latency_ms > 2500 else "ok"
            base_result["error"] = ""
            return order_idx, base_result

        except urllib.error.HTTPError as exc:
            latency_ms = int(round((time.monotonic() - t0) * 1000))
            base_result["latencyMs"] = latency_ms
            code = _safe_int(getattr(exc, "code", 0), 0)
            base_result["status"] = "deprecated" if code in (404, 410) else "dead"
            base_result["error"] = f"HTTP {code}" if code else str(exc)[:240]
            return order_idx, base_result
        except Exception as exc:
            latency_ms = int(round((time.monotonic() - t0) * 1000))
            base_result["latencyMs"] = latency_ms
            base_result["status"] = "dead"
            base_result["error"] = str(exc)[:240]
            return order_idx, base_result

    collected: list[tuple[int, dict]] = []
    workers = min(16, len(items))
    with ThreadPoolExecutor(max_workers=workers) as pool:
        futures = [pool.submit(_probe, idx, addon) for idx, addon in items]
        for fut in as_completed(futures):
            try:
                collected.append(fut.result())
            except Exception:
                continue

    collected.sort(key=lambda pair: pair[0])
    return [row[1] for row in collected]


# ---------------------------------------------------------------------------
# Binge-Next Episode & Stream Auto-Pick Helpers
# ---------------------------------------------------------------------------

def find_next_episode(
    meta_detail: dict,
    current_season: int,
    current_episode: int,
) -> dict | None:
    """Return the next episode dict in the same season or next season (e.g. S+1 E1), or ``None``."""
    if not isinstance(meta_detail, dict):
        return None
    raw_videos = meta_detail.get("videos")
    if not isinstance(raw_videos, list) or not raw_videos:
        return None

    cur_s = _safe_int(current_season, 0)
    cur_e = _safe_int(current_episode, 0)

    episodes: list[tuple[int, int, dict]] = []
    for entry in raw_videos:
        if not isinstance(entry, dict):
            continue
        s = _safe_int(entry.get("season"), -1)
        e = _safe_int(entry.get("episode"), -1)
        if s < 0 or e <= 0:
            continue
        # Skip Season 0 specials unless the user is currently watching Season 0
        if s == 0 and cur_s != 0:
            continue
        episodes.append((s, e, entry))

    if not episodes:
        return None

    episodes.sort(key=lambda item: (item[0], item[1]))

    # 1. Next episode in the same season
    for s, e, ep in episodes:
        if s == cur_s and e > cur_e:
            return copy.deepcopy(ep)

    # 2. First episode of the next available season (e.g. S+1 E1)
    for s, _e, ep in episodes:
        if s > cur_s:
            return copy.deepcopy(ep)

    return None


_RES_RANK = {"4k": 4, "1080p": 3, "720p": 2, "480p": 1, "": 0}


def pick_binge_stream(
    streams: list[dict],
    preferred_binge_group: str = "",
    preferred_addon_id: str = "",
    preferred_resolution: str = "",
) -> dict | None:
    """Auto-pick the best matching stream for Binge Auto-Next using bingeGroup, addonId, and resolution."""
    if not isinstance(streams, list) or not streams:
        return None

    playable: list[tuple[int, dict]] = []
    fallback_yt: list[tuple[int, dict]] = []
    for idx, s in enumerate(streams):
        if not isinstance(s, dict):
            continue
        kind = str(s.get("kind") or "").lower()
        if not kind:
            if s.get("url"):
                kind = "direct"
            elif s.get("infoHash"):
                kind = "torrent"
            elif s.get("ytId"):
                kind = "youtube"
        if kind in ("direct", "torrent"):
            playable.append((idx, s))
        elif kind == "youtube":
            fallback_yt.append((idx, s))

    candidates = playable if playable else fallback_yt
    if not candidates:
        return None

    pref_bg = str(preferred_binge_group or "").strip()
    pref_addon = str(preferred_addon_id or "").strip()
    pref_res = extract_stream_resolution(preferred_resolution) if preferred_resolution else ""

    def _score(pair: tuple[int, dict]) -> tuple[int, int, int, int, int, int, int]:
        idx, s = pair
        bg = str(s.get("bingeGroup") or "").strip()
        aid = str(s.get("addonId") or "").strip()
        res = str(s.get("resolution") or "").lower().strip()
        if not res:
            res = extract_stream_resolution(
                " ".join(str(s.get(k) or "") for k in ("name", "title", "description", "filename"))
            )
        is_debrid = bool(s.get("isDebrid")) or (str(s.get("kind") or "") == "direct")
        seeders = max(0, _safe_int(s.get("seeders"), 0))

        bg_match = 1 if (pref_bg and bg == pref_bg) else 0
        addon_match = 1 if (pref_addon and aid == pref_addon) else 0
        res_match = 1 if (pref_res and res == pref_res) else 0
        debrid_rank = 1 if is_debrid else 0
        res_tier = _RES_RANK.get(res, 0)
        return (bg_match, addon_match, res_match, debrid_rank, res_tier, seeders, -idx)

    best_idx, best_stream = max(candidates, key=_score)
    return copy.deepcopy(best_stream)


def _lang_sort_tier(norm_lang: str) -> int:
    if norm_lang == "ar":
        return 0
    if norm_lang == "en":
        return 1
    return 2


def fetch_subtitles_from_addons(
    addons: list[dict],
    media_type: str,
    item_id: str,
    video_hash: str = "",
    video_size: int = 0,
    filename: str = "",
    inline_subs: list[dict] | None = None,
    timeout: float = 14,
) -> dict:
    """Fetch subtitles across ALL enabled subtitle addons in parallel, merge inline subs,
    deduplicate by URL, normalize languages, and sort Arabic-first -> English -> Others.
    """
    matching: list[tuple[int, dict]] = []
    for idx, addon in enumerate(addons or []):
        if not isinstance(addon, dict) or not addon.get("enabled", True):
            continue
        if addon_supports_resource(addon, "subtitles", media_type, item_id):
            matching.append((idx + 1, addon))  # 0 reserved for inline subs

    extra: dict[str, str] = {}
    if video_hash and str(video_hash).strip():
        extra["videoHash"] = str(video_hash).strip()
    vsize = _safe_int(video_size, 0)
    if vsize > 0:
        extra["videoSize"] = str(vsize)
    if filename and str(filename).strip():
        extra["filename"] = str(filename).strip()

    def _query(order_idx: int, addon: dict):
        base_url = addon.get("baseUrl") or extract_base_url(addon.get("transportUrl", ""))
        data = None
        if extra:
            try:
                url = build_resource_url(base_url, "subtitles", media_type, item_id, extra=extra)
                data = _http_get_json(url, timeout=timeout)
            except Exception:
                data = None
        if not isinstance(data, dict) or not data.get("subtitles"):
            try:
                url = build_resource_url(base_url, "subtitles", media_type, item_id)
                fallback_data = _http_get_json(url, timeout=timeout)
                if isinstance(fallback_data, dict):
                    data = fallback_data
            except Exception:
                if data is None:
                    return order_idx, []
        out: list[dict] = []
        for raw_sub in (data.get("subtitles") or []):
            ns = _normalize_subtitle(
                raw_sub,
                addon_id=addon.get("id", ""),
                addon_name=addon.get("name", ""),
                is_inline=False,
            )
            if ns is not None:
                out.append(ns)
        return order_idx, out

    raw_groups: list[tuple[int, list[dict]]] = []

    if inline_subs:
        norm_inline: list[dict] = []
        for raw_sub in inline_subs:
            ns = _normalize_subtitle(raw_sub, addon_id="inline", addon_name="مرفقة بالرابط", is_inline=True)
            if ns is not None:
                norm_inline.append(ns)
        if norm_inline:
            raw_groups.append((0, norm_inline))

    if matching:
        workers = min(8, len(matching))
        with ThreadPoolExecutor(max_workers=workers) as pool:
            futures = [pool.submit(_query, order_idx, addon) for order_idx, addon in matching]
            for fut in as_completed(futures):
                try:
                    raw_groups.append(fut.result())
                except Exception:
                    continue

    raw_groups.sort(key=lambda g: g[0])

    deduped: list[tuple[int, int, int, dict]] = []
    seen_urls: set[str] = set()
    seq = 0
    for addon_order, group in raw_groups:
        for sub in group:
            u = sub["url"]
            if u in seen_urls:
                continue
            seen_urls.add(u)
            tier = _lang_sort_tier(sub["normalizedLang"])
            deduped.append((tier, addon_order, seq, sub))
            seq += 1

    deduped.sort(key=lambda row: (row[0], row[1], row[2]))
    return {
        "subtitles": [row[3] for row in deduped],
        "subtitleAddonCount": len(matching),
    }


def _extract_subtitle_from_zip(raw_bytes: bytes) -> bytes:
    with zipfile.ZipFile(io.BytesIO(raw_bytes)) as zf:
        preferred_exts = (".srt", ".vtt", ".ass", ".ssa")
        candidates = [
            info for info in zf.infolist()
            if not info.is_dir()
            and info.file_size <= _MAX_SUBTITLE_BYTES
            and info.filename.lower().endswith(preferred_exts)
        ]
        if not candidates:
            return b""
        candidates.sort(key=lambda info: (preferred_exts.index(os.path.splitext(info.filename.lower())[1]), -info.file_size))
        return zf.read(candidates[0])[:_MAX_SUBTITLE_BYTES]


def fetch_and_convert_subtitle(
    url: str,
    lang: str = "",
    addon_name: str = "",
    label: str = "",
    timeout: float = 20,
) -> dict:
    """Download a subtitle file (HTTP/HTTPS, gzip/deflate/zip, UTF-8/CP1256/CP1252/Latin-1)
    and convert SRT/ASS/SSA/VTT cleanly to WebVTT + SRT.
    """
    norm_lang = normalize_lang_code(lang) if lang else ""
    final_label = _clean_text(label or (f"{display_lang_arabic(norm_lang)} · {addon_name}" if addon_name and norm_lang else addon_name or display_lang_arabic(norm_lang)), 256)

    safe_url = _safe_http_url(url)
    if not safe_url:
        return {
            "ok": False,
            "vtt": "",
            "srt": "",
            "label": final_label,
            "lang": norm_lang,
            "error": "رابط الترجمة غير صالح",
        }

    try:
        _status, _headers, raw_bytes = _http_fetch(
            safe_url,
            method="GET",
            timeout=timeout,
            max_bytes=_MAX_SUBTITLE_BYTES,
        )
    except Exception as exc:
        return {
            "ok": False,
            "vtt": "",
            "srt": "",
            "label": final_label,
            "lang": norm_lang,
            "error": f"تعذّر تحميل ملف الترجمة: {exc}",
        }

    if raw_bytes[:4] == b"PK\x03\x04":
        try:
            raw_bytes = _extract_subtitle_from_zip(raw_bytes)
        except Exception:
            raw_bytes = b""

    text = decode_subtitle_bytes(raw_bytes, lang=norm_lang)
    vtt_text, srt_text, cue_count = subtitle_to_vtt(text)
    if cue_count <= 0:
        return {
            "ok": False,
            "vtt": "",
            "srt": "",
            "label": final_label,
            "lang": norm_lang,
            "error": "ملف الترجمة فارغ أو لا يحتوي عبارات صالحة",
        }

    return {
        "ok": True,
        "vtt": vtt_text,
        "srt": srt_text,
        "label": final_label,
        "lang": norm_lang,
        "cues": cue_count,
    }


def login_and_fetch_user_addons(email: str, password: str, timeout: float = 20) -> list[dict]:
    """Authenticate with Stremio API (ephemeral session; never persists password)
    and return the user's installed addon manifests ready for ``store.import_addons(...)``.
    """
    clean_email = str(email or "").strip()
    if not clean_email or not password:
        raise ValueError("يرجى إدخال البريد الإلكتروني وكلمة المرور لحساب Stremio")

    login_resp = _http_post_json(
        f"{STREMIO_API_BASE}/login",
        {
            "type": "Login",
            "email": clean_email,
            "password": str(password),
            "facebook": False,
        },
        timeout=timeout,
    )
    if login_resp.get("error"):
        err = login_resp["error"]
        msg = err.get("message") if isinstance(err, dict) else str(err)
        raise ValueError(msg or "فشل تسجيل الدخول إلى حساب Stremio")

    auth_key = ((login_resp.get("result") or {}).get("authKey") or "").strip()
    if not auth_key:
        raise ValueError("بيانات الدخول إلى حساب Stremio غير صحيحة")

    coll_resp = _http_post_json(
        f"{STREMIO_API_BASE}/addonCollectionGet",
        {
            "type": "AddonCollectionGet",
            "authKey": auth_key,
            "update": True,
        },
        timeout=timeout,
    )
    if coll_resp.get("error"):
        err = coll_resp["error"]
        msg = err.get("message") if isinstance(err, dict) else str(err)
        raise ValueError(msg or "تعذّر جلب إضافات حساب Stremio")

    raw_addons = (coll_resp.get("result") or {}).get("addons") or []
    parsed_list: list[dict] = []
    for entry in raw_addons:
        if not isinstance(entry, dict):
            continue
        turl = entry.get("transportUrl") or ""
        manifest = entry.get("manifest")
        if not turl or not isinstance(manifest, dict):
            continue
        try:
            parsed_list.append(parse_manifest(manifest, turl, enabled=True))
        except ValueError:
            continue
    return parsed_list


def detect_local_stremio_server(timeout: float = 1.5) -> dict:
    """Probe the local Stremio Streaming Server at ``http://127.0.0.1:11470/settings``."""
    try:
        status, _headers, data = _http_fetch(
            f"{LOCAL_STREMIO_SERVER_URL}/settings",
            method="GET",
            timeout=timeout,
            max_bytes=256 * 1024,
        )
        if 200 <= status < 300 and data:
            return {"detected": True, "url": LOCAL_STREMIO_SERVER_URL}
    except Exception:
        pass
    return {"detected": False, "url": ""}


# ---------------------------------------------------------------------------
# Cinemeta IMDb Resolver (for IPTV / Local / Direct Videos)
# ---------------------------------------------------------------------------

_IMDB_ID_RE = re.compile(r"^(tt\d{5,12})(?::(\d{1,3}):(\d{1,4}))?$", re.IGNORECASE)
_VIDEO_EXT_RE = re.compile(r"\.(?:mkv|mp4|avi|webm|mov|m4v|ts|m2ts|flv|wmv|mpg|mpeg)$", re.IGNORECASE)
_SXXEXX_RE = re.compile(r"(?:^|[\s._\-\[(|])[Ss](\d{1,2})\s*[._\-\s]?[Ee](\d{1,3})(?:$|[\s._\-\])|])")
_X_EP_RE = re.compile(r"\b(\d{1,2})[xX](\d{1,3})\b")
_AR_SE_RE = re.compile(
    r"(?:الموسم|موسم|(?<![\u0600-\u06FF])م)\s*(\d{1,2})\s*(?:[-–—|/،,\s]*)(?:الحلقة|حلقة|(?<![\u0600-\u06FF])ح)\s*(\d{1,3})"
)
_AR_SEASON_ONLY_RE = re.compile(r"(?:الموسم|موسم|(?:—|–|\s)م)\s*(\d{1,2})\b")
_AR_EP_ONLY_RE = re.compile(r"(?:الحلقة|حلقة)\s*(\d{1,3})\b")
_EN_SEASON_ONLY_RE = re.compile(r"\bSeason\s*(\d{1,2})\b", re.IGNORECASE)
_EN_EP_ONLY_RE = re.compile(r"\b(?:Episode|Ep\.?)\s*(\d{1,3})\b", re.IGNORECASE)

_RELEASE_NOISE_RE = re.compile(
    r"\b(?:2160p|1080p|720p|576p|480p|4k|uhd|hdr10\+?|hdr|dovi|web[\s._-]?dl|webrip|bluray|blu[\s._-]?ray|"
    r"bdrip|brrip|hdtv|dvdrip|remux|x264|x265|h\.?264|h\.?265|hevc|avc|av1|aac(?:\d\.\d)?|ac3|eac3|ddp?5\.1|"
    r"dts(?:-hd)?|atmos|truehd|10bit|8bit|proper|repack|extended|unrated|directors\.?cut|multi|dual|subbed|dubbed|"
    r"arabic|ar[\s._-]?sub|yify|yts|rarbg|nf|amzn|dsnp|hmax|atvp)\b",
    re.IGNORECASE,
)

_PROVIDER_PREFIX_RE = re.compile(
    r"^\s*(?:(?:[A-Za-z]{2,3}|4K|UHD|FHD|HD|SD|VIP|OSN|NETFLIX|SHAHID|HBO|APPLE|DISNEY|PRIME|AMC|FX|TOP)\s*[|\-–:]\s*)+",
    re.IGNORECASE,
)

_IMDB_CACHE_MAX = 256
_imdb_cache: OrderedDict[tuple[str, str, str, str], dict] = OrderedDict()
_imdb_cache_lock = threading.Lock()


def clear_imdb_cache() -> None:
    """Clear the in-memory IMDb resolver LRU cache."""
    with _imdb_cache_lock:
        _imdb_cache.clear()


def _norm_num_str(val) -> str:
    s = str(val or "").strip()
    if not s:
        return ""
    m = re.search(r"\d+", s)
    if not m:
        return ""
    return str(int(m.group(0)))


def parse_media_title(raw_title: str, season: str = "", episode: str = "") -> dict:
    """Parse a clean searchable title, year, season, and episode from IPTV/local/release titles.

    Matches MyPlyr Desktop ``_parse_ep_title`` conventions plus Arabic ``الموسم X الحلقة Y``,
    ``S01E02``, ``1x02``, and scene release tag cleanup.
    """
    t = _html_unescape(str(raw_title or "").strip())
    # Strip directory prefix if this looks like a local file path
    if ("\\" in t or "/" in t) and _VIDEO_EXT_RE.search(t):
        t = os.path.basename(t.replace("\\", "/"))
    t = _VIDEO_EXT_RE.sub("", t).strip()

    s_out = _norm_num_str(season)
    e_out = _norm_num_str(episode)
    is_series_hint = bool(s_out or e_out)

    cut_pos: int | None = None

    def _record_cut(match):
        nonlocal cut_pos
        if match is not None:
            pos = match.start()
            if cut_pos is None or pos < cut_pos:
                cut_pos = pos

    m = _SXXEXX_RE.search(t)
    if m:
        s_out = s_out or _norm_num_str(m.group(1))
        e_out = e_out or _norm_num_str(m.group(2))
        is_series_hint = True
        _record_cut(m)
    else:
        m = _X_EP_RE.search(t)
        if m:
            s_out = s_out or _norm_num_str(m.group(1))
            e_out = e_out or _norm_num_str(m.group(2))
            is_series_hint = True
            _record_cut(m)
        else:
            m = _AR_SE_RE.search(t)
            if m:
                s_out = s_out or _norm_num_str(m.group(1))
                e_out = e_out or _norm_num_str(m.group(2))
                is_series_hint = True
                _record_cut(m)

    if not s_out:
        ms = _AR_SEASON_ONLY_RE.search(t) or _EN_SEASON_ONLY_RE.search(t)
        if ms:
            s_out = _norm_num_str(ms.group(1))
            is_series_hint = True
            _record_cut(ms)
    if not e_out:
        me = _AR_EP_ONLY_RE.search(t) or _EN_EP_ONLY_RE.search(t)
        if me:
            e_out = _norm_num_str(me.group(1))
            is_series_hint = True
            _record_cut(me)

    if re.search(r"(?:^|\s)مسلسل(?:\s|$)", t):
        is_series_hint = True

    # Strip release-group / provider prefixes (matching app.py _parse_ep_title)
    work = t[:cut_pos] if (cut_pos is not None and cut_pos > 0) else t
    rg = re.match(r"^\s*([A-Za-z0-9._\-]{2,20})\s*-\s+(.+)$", work)
    if rg and (rg.group(1).upper().endswith("SUBS") or rg.group(1).isupper()):
        work = rg.group(2)
    work = _PROVIDER_PREFIX_RE.sub("", work)
    work = re.sub(r"^\s*(?:مسلسل|فيلم)\s+", "", work)
    work = re.split(r"\s*[—–]\s*|\s+-\s+(?:S\d|م\d)", work)[0]

    # Extract year before stripping brackets/noise
    year = ""
    year_matches = list(re.finditer(r"[\(\[\s._\-](19\d{2}|20[0-3]\d)(?:[\)\]\s._\-]|$)", " " + work + " "))
    if year_matches:
        # Prefer the last year tag if it's not the entire title (e.g. "1917" or "2012")
        last_ym = year_matches[-1]
        prefix_before_year = work[: max(0, last_ym.start() - 1)].strip(" ._-()[]")
        if prefix_before_year:
            year = last_ym.group(1)
            work = prefix_before_year

    # Cut at first scene/release noise token
    nm = _RELEASE_NOISE_RE.search(work)
    if nm and nm.start() > 0:
        work = work[:nm.start()]

    # Remove parenthesized/bracketed country/year/quality tags
    work = re.sub(r"\(\s*\d{4}\s*\)|\(\s*[A-Za-z]{2,4}\s*\)", " ", work)
    work = re.sub(r"\[[^\]]*\]|\{[^}]*\}", " ", work)
    work = re.sub(r"[._]+", " ", work)
    work = re.sub(r"\s{2,}", " ", work).strip(" -—–|:")

    return {
        "cleanTitle": work,
        "year": year,
        "season": s_out,
        "episode": e_out,
        "isSeriesHint": is_series_hint,
    }


def _norm_compare(text: str) -> str:
    s = str(text or "").lower()
    s = re.sub(r"[^\w\u0600-\u06FF]+", " ", s)
    return re.sub(r"\s+", " ", s).strip()


def _score_candidate(
    cand: dict,
    query_norm: str,
    query_tokens: set[str],
    target_year: str,
    preferred_type: str,
    rank_idx: int,
) -> float:
    score = 0.0
    name_norm = _norm_compare(cand.get("name", ""))
    if not name_norm:
        return -100.0

    if name_norm == query_norm:
        score += 100.0
    elif name_norm.startswith(query_norm) or query_norm.startswith(name_norm):
        score += 65.0
    elif query_norm in name_norm or name_norm in query_norm:
        score += 45.0

    cand_tokens = set(name_norm.split())
    if query_tokens and cand_tokens:
        overlap = len(query_tokens & cand_tokens)
        union = len(query_tokens | cand_tokens)
        score += 50.0 * (overlap / union)

    cyear = cand.get("year") or _extract_year(cand.get("releaseInfo"))
    if target_year and cyear:
        if cyear == target_year:
            score += 35.0
        else:
            try:
                diff = abs(int(cyear) - int(target_year))
                score += 10.0 if diff == 1 else -15.0
            except ValueError:
                pass

    if preferred_type and cand.get("type") == preferred_type:
        score += 25.0

    if str(cand.get("imdbId") or "").startswith("tt"):
        score += 15.0

    score += max(0.0, 10.0 - float(rank_idx))
    return round(score, 2)


def search_imdb_candidates(
    query: str,
    preferred_type: str = "",
    timeout: float = 12,
    _year_hint: str = "",
) -> list[dict]:
    """Search Cinemeta movie & series catalogs in parallel and return scored IMDb candidates."""
    q = str(query or "").strip()
    if not q:
        return []

    parsed_hint = parse_media_title(q)
    search_q = parsed_hint["cleanTitle"] or q
    target_year = _year_hint or parsed_hint["year"]
    pref_type = preferred_type if preferred_type in ("movie", "series") else ""

    cinemeta = _default_cinemeta_manifest()
    types_to_query = ["movie", "series"]
    if pref_type == "series":
        types_to_query = ["series", "movie"]

    def _search_type(mtype: str):
        try:
            return mtype, fetch_catalog(cinemeta, mtype, "top", search=search_q, timeout=timeout)
        except Exception:
            return mtype, []

    raw_results: list[tuple[str, list[dict]]] = []
    with ThreadPoolExecutor(max_workers=2) as pool:
        futures = [pool.submit(_search_type, mt) for mt in types_to_query]
        for fut in as_completed(futures):
            try:
                raw_results.append(fut.result())
            except Exception:
                continue

    query_norm = _norm_compare(search_q)
    query_tokens = set(query_norm.split())

    scored: list[dict] = []
    seen_keys: set[tuple[str, str]] = set()
    for mtype, metas in raw_results:
        for rank_idx, meta in enumerate(metas):
            cid = meta.get("id", "")
            ctype = meta.get("type") or mtype
            key = (ctype, cid)
            if not cid or key in seen_keys:
                continue
            seen_keys.add(key)
            cand = {
                "imdbId": cid,
                "id": cid,
                "type": ctype,
                "name": meta.get("name", ""),
                "year": meta.get("year") or _extract_year(meta.get("releaseInfo")),
                "releaseInfo": meta.get("releaseInfo", ""),
                "poster": meta.get("poster", ""),
                "imdbRating": meta.get("imdbRating", ""),
            }
            cand["score"] = _score_candidate(
                cand, query_norm, query_tokens, target_year, pref_type, rank_idx
            )
            scored.append(cand)

    scored.sort(key=lambda c: (-c["score"], c["name"]))
    return scored[:15]


def _imdb_cache_key(clean_title: str, season: str, episode: str, explicit_type: str) -> tuple[str, str, str, str]:
    return (_norm_compare(clean_title), _norm_num_str(season), _norm_num_str(episode), str(explicit_type or "").strip().lower())


def _imdb_cache_get(key: tuple[str, str, str, str]) -> dict | None:
    with _imdb_cache_lock:
        val = _imdb_cache.get(key)
        if val is None:
            return None
        _imdb_cache.move_to_end(key)
        return copy.deepcopy(val)


def _imdb_cache_put(key: tuple[str, str, str, str], value: dict) -> None:
    with _imdb_cache_lock:
        _imdb_cache[key] = copy.deepcopy(value)
        _imdb_cache.move_to_end(key)
        while len(_imdb_cache) > _IMDB_CACHE_MAX:
            _imdb_cache.popitem(last=False)


def resolve_imdb_target(
    raw_title: str,
    season: str = "",
    episode: str = "",
    explicit_type: str = "",
    timeout: float = 12,
) -> dict:
    """Resolve an arbitrary player title (IPTV, local file, direct stream) to a Cinemeta IMDb target."""
    # Direct IMDb ID shortcut (e.g. "tt0903747" or "tt0903747:1:2")
    raw_s = str(raw_title or "").strip()
    im = _IMDB_ID_RE.match(raw_s)
    if im:
        imdb_id = im.group(1)
        s_num = _norm_num_str(season) or _norm_num_str(im.group(2))
        e_num = _norm_num_str(episode) or _norm_num_str(im.group(3))
        mtype = explicit_type if explicit_type in ("movie", "series") else ("series" if (s_num or e_num) else "movie")
        content_id = f"{imdb_id}:{s_num}:{e_num}" if (mtype == "series" and s_num and e_num) else imdb_id
        return {
            "imdbId": imdb_id,
            "contentId": content_id,
            "type": mtype,
            "matchedTitle": imdb_id,
            "year": "",
            "poster": "",
            "season": s_num,
            "episode": e_num,
            "cleanTitle": imdb_id,
            "candidates": [],
        }

    parsed = parse_media_title(raw_title, season=season, episode=episode)
    clean_title = parsed["cleanTitle"]
    s_num = parsed["season"]
    e_num = parsed["episode"]
    pref_type = explicit_type if explicit_type in ("movie", "series") else ("series" if parsed["isSeriesHint"] else "")

    cache_key = _imdb_cache_key(clean_title, s_num, e_num, pref_type)
    cached = _imdb_cache_get(cache_key)
    if cached is not None:
        return cached
    if pref_type:
        cached_any = _imdb_cache_get(_imdb_cache_key(clean_title, s_num, e_num, ""))
        if cached_any is not None:
            return cached_any

    if not clean_title:
        return {
            "imdbId": "",
            "contentId": "",
            "type": pref_type or "movie",
            "matchedTitle": "",
            "year": parsed["year"],
            "poster": "",
            "season": s_num,
            "episode": e_num,
            "cleanTitle": "",
            "candidates": [],
        }

    candidates = search_imdb_candidates(
        clean_title,
        preferred_type=pref_type,
        timeout=timeout,
        _year_hint=parsed["year"],
    )

    best = candidates[0] if (candidates and candidates[0].get("score", 0) >= 35.0) else None
    imdb_id = best["imdbId"] if best else ""
    resolved_type = best["type"] if best else (pref_type or "movie")
    if imdb_id and resolved_type == "series" and s_num and e_num:
        content_id = f"{imdb_id}:{s_num}:{e_num}"
    else:
        content_id = imdb_id

    result = {
        "imdbId": imdb_id,
        "contentId": content_id,
        "type": resolved_type,
        "matchedTitle": best["name"] if best else "",
        "year": (best["year"] if best else "") or parsed["year"],
        "poster": best["poster"] if best else "",
        "season": s_num,
        "episode": e_num,
        "cleanTitle": clean_title,
        "candidates": candidates[:10],
    }

    if imdb_id:
        _imdb_cache_put(cache_key, result)
    return result


def cache_manual_imdb_selection(
    raw_title: str,
    season: str,
    episode: str,
    candidate: dict,
) -> dict:
    """Persist a user's manual IMDb search pick in the LRU cache for immediate subtitle reload."""
    if not isinstance(candidate, dict):
        raise ValueError("candidate must be a dict")
    parsed = parse_media_title(raw_title, season=season, episode=episode)
    imdb_id = _clean_text(candidate.get("imdbId") or candidate.get("id"), 64)
    if not imdb_id:
        raise ValueError("معرّف العمل المختار غير صالح")

    s_num = parsed["season"]
    e_num = parsed["episode"]
    mtype = _clean_text(candidate.get("type"), 32) or ("series" if (s_num or e_num) else "movie")
    content_id = f"{imdb_id}:{s_num}:{e_num}" if (mtype == "series" and s_num and e_num) else imdb_id

    target = {
        "imdbId": imdb_id,
        "contentId": content_id,
        "type": mtype,
        "matchedTitle": _clean_text(candidate.get("name") or candidate.get("matchedTitle") or imdb_id, 256),
        "year": _clean_text(candidate.get("year") or _extract_year(candidate.get("releaseInfo")), 16),
        "poster": _safe_http_url(candidate.get("poster")),
        "season": s_num,
        "episode": e_num,
        "cleanTitle": parsed["cleanTitle"],
        "candidates": [candidate],
    }

    if parsed["cleanTitle"]:
        _imdb_cache_put(_imdb_cache_key(parsed["cleanTitle"], s_num, e_num, ""), target)
        _imdb_cache_put(_imdb_cache_key(parsed["cleanTitle"], s_num, e_num, mtype), target)
        if parsed["isSeriesHint"]:
            _imdb_cache_put(_imdb_cache_key(parsed["cleanTitle"], s_num, e_num, "series"), target)
    return target
