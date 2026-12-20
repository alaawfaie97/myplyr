# -*- coding: utf-8 -*-
"""
MyPlyr Desktop — التطبيق الكامل لسطح المكتب
============================================
نسخة كاملة من مشغل الجوال MyPlyr للويندوز:
- روابطي: أي رابط (يوتيوب/مباشر/HLS/سوشيال عبر yt-dlp) + حفظ الموضع والمتابعة + اختيار الجودة
- IPTV أكشن Tv (Xtream): بث مباشر + أفلام + مسلسلات بمواسم وحلقات + مفضلة + فشل تلقائي للميرورات
- تحميلات باستكمال Range (توقفات الشبكة/VPN ما تفسدها)
تشغيل: python app.py  (نافذة تطبيق حقيقية عبر pywebview)
"""
import atexit
import base64
import ctypes
import gzip
import hashlib
import json
import os
import re
import shutil
import signal
import socket
import ssl
import struct
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import webbrowser
import zipfile
import secrets
import mimetypes
import myplyr_cleanup
import myplyr_epg
import myplyr_backup
import myplyr_updates
import myplyr_stremio
import myplyr_stremio_torrent
import myplyr_sync
import myplyr_trakt
from myplyr_downloads import create_downloader
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import i18n as _i18n

_PAGE_EN_CACHE = None


def _page_html():
    """صفحة الواجهة؛ على الأجهزة غير العربية تُستبدل نصوصها العربية بالإنجليزية مرة واحدة."""
    global _PAGE_EN_CACHE
    if not _i18n.wants_english():
        return PAGE
    if _PAGE_EN_CACHE is None:
        _PAGE_EN_CACHE = _i18n.localize(PAGE)
    return _PAGE_EN_CACHE

# ---------------------------------------------------------------- paths & version
APP_NAME = "MyPlyr Desktop"
APP_VERSION = "7.21.0"
API_TOKEN = os.urandom(16).hex()  # v7.16: رمز جلسة محلي — لا طلبات /api/* بلا رمز
# حالة نافذة pywebview + حالة ملء الشاشة (تحكم من الواجهة عبر /api/fullscreen)
WIN = {"ref": None}
_FS = {"on": False, "t": 0.0}
_EXE_DIR = os.path.dirname(os.path.abspath(sys.executable if getattr(sys, "frozen", False) else __file__))
_PORTABLE_FLAG = os.path.join(_EXE_DIR, "portable.txt")
APP_DIR = os.path.join(os.environ.get("LOCALAPPDATA", os.path.expanduser("~")), "MyPlyrDesktop")
# وضع محمول اختياري (لأجهزة مقفلة أو فلاشة USB): ملف portable.txt جنب الـexe
# أو متغيّر MYPLYR_STATE_DIR → الإعدادات تُحفظ مع مجلد التطبيق بدل ملف المستخدم
if os.environ.get("MYPLYR_STATE_DIR"):
    APP_DIR = os.path.abspath(os.environ["MYPLYR_STATE_DIR"])
elif os.path.exists(_PORTABLE_FLAG):
    APP_DIR = os.path.join(_EXE_DIR, "MyPlyrData")
DEFAULT_DOWNLOADS = os.path.join(APP_DIR, "Downloads")
HLS_DIR = os.path.join(APP_DIR, "hls_live")
ASSETS_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "assets")
THUMBS_DIR = os.path.join(APP_DIR, "thumbnails")
STATE_FILE = os.path.join(APP_DIR, "state.json")
LOGS_DIR = os.path.join(APP_DIR, "logs")
LOG_FILE = os.path.join(LOGS_DIR, "myplyr.log")
os.makedirs(DEFAULT_DOWNLOADS, exist_ok=True)
os.makedirs(THUMBS_DIR, exist_ok=True)
os.makedirs(LOGS_DIR, exist_ok=True)

# ---------------------------------------------------------------- logging
import logging
import logging.handlers

logger = logging.getLogger("myplyr")
logger.setLevel(logging.INFO)

# RotatingFileHandler: max 5MB x 3 backups writing to %LOCALAPPDATA%\MyPlyrDesktop\logs\myplyr.log
_rfh = logging.handlers.RotatingFileHandler(
    LOG_FILE, maxBytes=5 * 1024 * 1024, backupCount=3, encoding="utf-8"
)
_rfh.setFormatter(logging.Formatter("%(asctime)s [%(levelname)s] [%(threadName)s] %(message)s", "%Y-%m-%d %H:%M:%S"))
logger.addHandler(_rfh)

if sys.stdout and not getattr(sys, "frozen", False):
    try:
        _sh = logging.StreamHandler(sys.stdout)
        _sh.setFormatter(logging.Formatter("%(asctime)s [%(levelname)s] %(message)s", "%H:%M:%S"))
        logger.addHandler(_sh)
    except Exception:
        pass


def _uncaught_exception_handler(exc_type, exc_value, exc_traceback):
    if issubclass(exc_type, KeyboardInterrupt):
        sys.__excepthook__(exc_type, exc_value, exc_traceback)
        return
    logger.critical("Uncaught exception in sys.excepthook:", exc_info=(exc_type, exc_value, exc_traceback))


sys.excepthook = _uncaught_exception_handler

if hasattr(threading, "excepthook"):
    def _thread_exception_handler(args):
        if issubclass(args.exc_type, KeyboardInterrupt):
            return
        logger.critical(f"Uncaught exception in thread {args.thread.name}:", exc_info=(args.exc_type, args.exc_value, args.exc_traceback))
    threading.excepthook = _thread_exception_handler

_state_lock = threading.RLock()
_remux_procs_lock = threading.Lock()
_api_cache = {}          # action -> (ts, data)
_cache_lock = threading.Lock()


# ---------------------------------------------------------------------------
# v7.13 عزل المفضّلة والمواضع لكل اشتراك
# السبب: معرّفات live_/vod_/series_ تأتي من مزوّد IPTV لا من اللوحة، فرقم واحد قد
# يشير إلى محتوى مختلف عند اشتراكين ⇒ مفضّلة اشتراك تظهر داخل اشتراك آخر وتفتح
# محتوى غلط، وموضع المشاهدة يقفز لحلقة أخرى. الحل: دلو تخزين لكل نطاق اشتراك
# (مضيف+مستخدم) داخل "scoped"، والواجهة ترى النطاق النشط فقط.
SCOPED_FIELDS = ("favorites", "positions")


def _scope_of(st):
    """نطاق الاشتراك النشط: المضيف|المستخدم (ثابت مهما تغيّر الترتيب)."""
    subs = st.get("iptv_subs") or []
    host = user = ""
    try:
        i = int(st.get("iptv_active") or 0)
    except Exception:
        i = 0
    if isinstance(subs, list) and subs and 0 <= i < len(subs) and isinstance(subs[i], dict):
        host = str(subs[i].get("host") or "")
        user = str(subs[i].get("user") or "")
    host = (host or str(st.get("iptv_host") or "")).strip().lower()
    user = (user or str(st.get("iptv_user") or "")).strip()
    for junk in ("http://", "https://"):
        if host.startswith(junk):
            host = host[len(junk):]
    host = host.rstrip("/")
    return (host + "|" + user) if (host or user) else "default"


def _scoped_view(st):
    """يُعيد بيانات النطاق الحالي في favorites/positions + يرحّل القديم مرة واحدة."""
    try:
        buckets = st.get("scoped")
        if not isinstance(buckets, dict):
            buckets = {}
            st["scoped"] = buckets
        scope = _scope_of(st)
        bucket = buckets.get(scope)
        if not isinstance(bucket, dict):
            bucket = {}
            buckets[scope] = bucket
        if not st.get("scoped_v1_done"):
            # البيانات العامة الموجودة تخصّ الاشتراك الذي كان نشطاً ⇒ ننقلها لنطاقه
            for fld in SCOPED_FIELDS:
                cur = bucket.get(fld)
                if not isinstance(cur, dict):
                    cur = {}
                for k, v in (st.get(fld) or {}).items() if isinstance(st.get(fld), dict) else []:
                    cur.setdefault(k, v)
                bucket[fld] = cur
            st["scoped_v1_done"] = True
        for fld in SCOPED_FIELDS:
            cur = bucket.get(fld)
            st[fld] = dict(cur) if isinstance(cur, dict) else {}
        st["_scope"] = scope
    except Exception as e:
        print("[scoped_view] failed:", e)
    return st


def _scoped_store(st):
    """قبل الحفظ: أعِد favorites/positions إلى دلو النطاق الحالي فقط."""
    try:
        scope = st.get("_scope")
        if not scope:
            if not (st.get("iptv_subs") or st.get("iptv_host") or st.get("iptv_user")):
                return st          # حالة مبنيّة يدوياً بلا سياق اشتراك — لا نلمس الدلاء
            scope = _scope_of(st)
        buckets = st.get("scoped")
        if not isinstance(buckets, dict):
            buckets = {}
            st["scoped"] = buckets
        bucket = buckets.get(scope)
        if not isinstance(bucket, dict):
            bucket = {}
            buckets[scope] = bucket
        for fld in SCOPED_FIELDS:
            val = st.get(fld)
            bucket[fld] = dict(val) if isinstance(val, dict) else {}
            st[fld] = {}
    except Exception as e:
        print("[scoped_store] failed:", e)
    return st


def load_state():
    with _state_lock:
        try:
            with open(STATE_FILE, encoding="utf-8") as fh:
                return _scoped_view(json.load(fh))
        except Exception:
            return {}


def save_state(st):
    with _state_lock:
        # حفظ ذري (Atomic Write) باستخدام ملف مؤقت واستبدال لمنع تصفير الملف عند الانقطاع المفاجئ
        tmp = STATE_FILE + f".tmp.{os.getpid()}"
        try:
            with open(tmp, "w", encoding="utf-8") as fh:
                json.dump(_scoped_store(dict(st)), fh, ensure_ascii=False, indent=1)
                fh.flush()
                os.fsync(fh.fileno())
            os.replace(tmp, STATE_FILE)
        except Exception:
            try:
                if os.path.exists(tmp):
                    os.remove(tmp)
            except Exception:
                pass
            raise


def get_downloads_dir():
    d = load_state().get("downloads_dir") or DEFAULT_DOWNLOADS
    try:
        os.makedirs(d, exist_ok=True)
    except OSError:
        return DEFAULT_DOWNLOADS
    return d


PROVIDER_A_USER = ""
PROVIDER_A_PASS = ""
PROVIDER_A_HOSTS = []


PROVIDER_B_USER = ""
PROVIDER_B_PASS = ""
PROVIDER_B_HOSTS = []


# اشتراك a provider (يُضاف 2026-12): المضيف الأول يعمل بلا VPN، والثالث مخصّص لـVPN فقط.
PROVIDER_C_USER = ""
PROVIDER_C_PASS = ""
PROVIDER_C_HOSTS = []


def _default_subs(st):
    """Bundled subscriptions seeded on a fresh device. Empty in the public build —
    fill in your own accounts here (or add them from the app's subscription screen)."""
    return []


def _ensure_presets(st, subs):
    """يضمن وجود الاشتراكات المدمجة على أي جهاز، إلا إذا حذفها المستخدم بنفسه."""
    deleted = {str(x).strip().lower() for x in (st.get("iptv_deleted_presets") or [])}
    names = {str(s.get("name") or "").strip().lower() for s in subs}
    added = False
    for preset in _default_subs({}):
        key = preset["name"].strip().lower()
        if key in names or key in deleted:
            continue
        if key == "أكشن tv" and subs:
            # IPTV موجود أصلاً كعنصر قديم باسم مختلف — لا نكرره
            continue
        subs.append(preset)
        added = True
    if added:
        st["iptv_subs"] = subs
        save_state(st)
    return subs


def get_subs(st=None):
    """قائمة اشتراكات IPTV. تهاجر الحقول القديمة (iptv_user/pass/host) تلقائياً."""
    st = load_state() if st is None else st
    subs = st.get("iptv_subs")
    if not isinstance(subs, list) or not subs:
        subs = _default_subs(st)
        st["iptv_subs"] = subs
        st["iptv_seed_v2"] = True
        # الجهاز الجديد يبدأ على some panels (يشتغل بلا VPN)، وIPTV موجود بضغطة
        st["iptv_active"] = 1 if len(subs) > 1 else 0
        st["iptv_host"] = subs[st["iptv_active"]].get("host") or ""
        st["iptv_user"] = subs[st["iptv_active"]].get("user") or IPTV_USER
        st["iptv_pass"] = subs[st["iptv_active"]].get("pass") or IPTV_PASS
        save_state(st)
    else:
        # أي حالة قديمة (فيها IPTV بس) تُكمَّل تلقائياً بالاشتراك التاني
        subs = _ensure_presets(st, subs)
        st["iptv_seed_v2"] = True
    return subs


def active_index(st=None):
    st = load_state() if st is None else st
    subs = get_subs(st)
    try:
        i = int(st.get("iptv_active") or 0)
    except (TypeError, ValueError):
        i = 0
    return i if 0 <= i < len(subs) else 0


def active_sub(st=None):
    st = load_state() if st is None else st
    return get_subs(st)[active_index(st)]


def get_creds():
    s = active_sub()
    return (s.get("user") or IPTV_USER, s.get("pass") or IPTV_PASS)


def subs_payload(st=None):
    st = load_state() if st is None else st
    subs = get_subs(st)
    return {"subs": [{"name": s.get("name") or "", "host": s.get("host") or "",
                      "user": s.get("user") or "", "pass": "", "has_pass": bool(s.get("pass"))} for s in subs],
            "active": active_index(st)}


def clean_host(h):
    h = (h or "").strip().lower()
    for pre in ("http://", "https://"):
        if h.startswith(pre):
            h = h[len(pre):]
    return h.rstrip("/")

PORT = 8899
TOOLS_DIR = os.path.join(APP_DIR, "tools")


def _ffmpeg_candidates():
    out = []
    if os.environ.get("MYPLYR_FFMPEG"):
        out.append(os.environ["MYPLYR_FFMPEG"])
    for d in (_EXE_DIR, os.path.join(_EXE_DIR, "_internal"),
              getattr(sys, "_MEIPASS", "") or "", TOOLS_DIR):
        if d:
            out.append(os.path.join(d, "ffmpeg.exe"))
    w = shutil.which("ffmpeg")
    if w:
        out.append(w)
    try:
        import glob as _glob
        out += _glob.glob(os.path.join(os.environ.get("LOCALAPPDATA", ""), "Microsoft", "WinGet",
                                       "Packages", "Gyan.FFmpeg*", "**", "bin", "ffmpeg.exe"),
                          recursive=True)
    except Exception:
        pass
    out += [r"C:\ffmpeg\bin\ffmpeg.exe", r"C:\Program Files\ffmpeg\bin\ffmpeg.exe"]
    return out


def find_ffmpeg():
    """يبحث عن ffmpeg: مرفق مع التطبيق، أو على PATH، أو بحزمة WinGet."""
    for p in _ffmpeg_candidates():
        try:
            if p and os.path.isfile(p) and os.path.getsize(p) > 1_000_000:
                return p
        except Exception:
            continue
    return None


def provision_ffmpeg():
    """ينزّل ffmpeg مرة واحدة لمجلد tools إذا الجهاز ما عنده (أجهزة جديدة/مقفلة)."""
    global FFMPEG
    p = find_ffmpeg()
    if p:
        FFMPEG = p
        return p
    urls = ["https://github.com/ffbinaries/ffbinaries-prebuilt/releases/download/v6.1/ffmpeg-6.1-win-64.zip",
            "https://github.com/ffbinaries/ffbinaries-prebuilt/releases/download/v4.4.1/ffmpeg-4.4.1-win-64.zip"]
    os.makedirs(TOOLS_DIR, exist_ok=True)
    target = os.path.join(TOOLS_DIR, "ffmpeg.exe")
    for u in urls:
        tmp = os.path.join(TOOLS_DIR, "ffmpeg_dl.zip")
        try:
            req = urllib.request.Request(u, headers={"User-Agent": "MyPlyr/1.0"})
            with urllib.request.urlopen(req, timeout=180) as r, open(tmp, "wb") as fh:
                shutil.copyfileobj(r, fh)
            with zipfile.ZipFile(tmp) as z:
                for n in z.namelist():
                    if n.lower().endswith("ffmpeg.exe"):
                        with z.open(n) as src, open(target, "wb") as dst:
                            shutil.copyfileobj(src, dst)
                        break
            try:
                os.remove(tmp)
            except Exception:
                pass
            if os.path.isfile(target) and os.path.getsize(target) > 1_000_000:
                FFMPEG = target
                return target
        except Exception:
            continue
    return None


FFMPEG = find_ffmpeg() or os.path.join(TOOLS_DIR, "ffmpeg.exe")
try:
    # بصمة البناء = وقت تعديل الـexe (تتمايز تلقائياً بكل بناء، بلا تعديل يدوي)
    BUILD_TAG = time.strftime("%Y-%m-%d %H:%M", time.localtime(
        os.path.getmtime(sys.executable if getattr(sys, "frozen", False) else os.path.abspath(__file__))))
except Exception:
    BUILD_TAG = "dev"


def remux_check(src):
    """فحص سريع قبل تشغيل حلقة MKV: هل ffmpeg موجود وهل الحلقة تُحمَّل من السيرفر؟"""
    ff = find_ffmpeg() or provision_ffmpeg()
    reach = False
    try:
        rq = urllib.request.Request(src, headers={"User-Agent": "MyPlyr/1.0", "Range": "bytes=0-512"})
        with urllib.request.urlopen(rq, timeout=15) as r:
            reach = r.status in (200, 206) and bool(r.read(16))
    except Exception:
        reach = False
    return {"ok": bool(ff) and reach, "ffmpeg": ff or "", "reachable": reach}


def selftest_play():
    """اختبار حقيقي: يشغّل أول حلقة من أول مسلسل عبر ffmpeg 5 ثوانٍ ويقول وين تفشل."""
    out = {"ok": False, "stage": "", "detail": "", "bytes": 0, "cdn": "", "stderr": ""}
    ff = find_ffmpeg() or provision_ffmpeg()
    if not ff:
        out.update(stage="ffmpeg", detail="ffmpeg غير موجود")
        return {"selftest": out}
    host = get_working_host()
    if not host:
        out.update(stage="host", detail="لا يوجد سيرفر شغال")
        return {"selftest": out}
    sub = active_sub()
    u, pw = get_creds()
    # لو المستخدم جرّب حلقة قبل شوي، اختبر نفسها بدل حلقة عشوائية
    src = ""
    try:
        last = load_state()
        lu = str(last.get("last_play_url") or "")
        lt = float(last.get("last_play_time") or 0)
        if lu.startswith("http") and time.time() - lt < 21600:
            src = lu
            out["episode"] = str(last.get("last_play_title") or "آخر حلقة جرّبتها")
    except Exception:
        src = ""
    # اختر حلقة اختبار من كاش المسلسلات — إلا لو عندنا آخر حلقة جرّبها المستخدم
    if not src:
        series_id = None
        try:
            cached = _disk_read(_cache_file((sub.get("name") or "") + "_" + str(sub.get("user") or ""),
                                           "get_series"))
            if isinstance(cached, list) and cached:
                series_id = cached[0].get("series_id") or cached[0].get("id")
        except Exception:
            pass
        if not series_id:
            out.update(stage="catalog", detail="ما في كاش مسلسلات — افتح تبويب المسلسلات مرة")
            return {"selftest": out}
        out["series_id"] = series_id
        cands = []
        try:
            info = xtream_call("get_series_info", {"series_id": series_id}, timeout=60)
            eps = (info or {}).get("episodes") or {}
            for skey in sorted(eps.keys(), key=lambda x: int(x) if str(x).isdigit() else 99):
                for e in (eps[skey] or [])[:2]:
                    cands.append(e)
                if len(cands) >= 6:
                    break
        except Exception as e:
            out.update(stage="series_info", detail=str(e)[:120])
            return {"selftest": out}
        if not cands:
            out.update(stage="series_info", detail="لا حلقات")
            return {"selftest": out}
        # جرّب الحلقات بالتتابع: بعض الحلقات ميتة عند البانل (406/404)
        last_err = ""
        for e in cands:
            ext = (e.get("container_extension") or "mkv").lower()
            cand_url = f"http://{host}/series/{u}/{pw}/{e.get('id')}.{ext}"
            try:
                rq = urllib.request.Request(cand_url, headers={"User-Agent": "MyPlyr/1.0",
                                                               "Range": "bytes=0-1024"})
                with urllib.request.urlopen(rq, timeout=20) as r:
                    body = r.read(32)
                    if not body:
                        last_err = "الحلقة رجعت فاضية"
                        continue
                    src = cand_url
                    out["episode"] = f"{e.get('id')}.{ext}"
                    out["cdn"] = urllib.parse.urlparse(r.geturl()).netloc
                    out["source_ok"] = True
                    out["source_type"] = r.headers.get("Content-Type", "")
                    break
            except urllib.error.HTTPError as he:
                last_err = f"HTTP {he.code} على الحلقة {e.get('id')}"
                continue
            except Exception as ex:
                last_err = str(ex)[:100]
                continue
        if not src:
            out.update(stage="source", detail=f"كل الحلقات المجرّبة ما فتحت ({last_err})")
            return {"selftest": out}
    # 1) هل الرابط الأصلي يوصل (ووين يحوّل)؟
    elif src:
        try:
            rq = urllib.request.Request(src, headers={"User-Agent": "MyPlyr/1.0", "Range": "bytes=0-1024"})
            with urllib.request.urlopen(rq, timeout=20) as r:
                body = r.read(32)
                out["cdn"] = urllib.parse.urlparse(r.geturl()).netloc
                out["source_ok"] = bool(body)
                out["source_type"] = r.headers.get("Content-Type", "")
        except urllib.error.HTTPError as he:
            out.update(stage="source", detail=f"آخر حلقة جرّبتها غير متاحة على السيرفر (HTTP {he.code})")
            return {"selftest": out}
        except Exception as e:
            out.update(stage="source", detail=f"تعذّر الوصول للحلقة: {str(e)[:120]}")
            return {"selftest": out}
    # 2) شغّل ffmpeg فعلياً 5 ثوانٍ واحسب البايتات
    cmd = [ff, "-y", "-loglevel", "warning", "-user_agent", "MyPlyr/1.0", "-i", src,
           "-t", "5", "-map", "0:v:0", "-map", "0:a:0?", "-c:v", "copy",
           "-c:a", "aac", "-b:a", "160k",
           "-movflags", "frag_keyframe+empty_moov+default_base_moof", "-f", "mp4", "pipe:1"]
    try:
        t0 = time.time()
        r = subprocess.run(cmd, capture_output=True, timeout=90,
                           creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
        out["seconds"] = round(time.time() - t0, 1)
        out["bytes"] = len(r.stdout or b"")
        out["stderr"] = (r.stderr or b"").decode("utf-8", "replace")[-400:]
        out["first_hex"] = (r.stdout or b"")[:16].hex()
        out["ok"] = out["bytes"] > 50000
        if not out["ok"]:
            out["stage"] = "ffmpeg"
            out["detail"] = "ffmpeg ما أنتج بيانات كافية"
    except Exception as e:
        out.update(stage="ffmpeg", detail=str(e)[:120])
    # 3) جهّز HLS المحلي (المسار اللي بيعرضه المشغّل فعلاً) وقِس أول مقطع
    if out["ok"]:
        try:
            t1 = time.time()
            hres = start_remote_hls(src)
            out["hls_playlist"] = hres.get("playlist") or ""
            out["hls_error"] = hres.get("error") or ""
            out["hls_seconds"] = round(time.time() - t1, 1)
            if out["hls_playlist"]:
                hd = os.path.join(_remotehls_dir(), hres.get("key", ""))
                segs = sorted([f for f in os.listdir(hd) if f.endswith(".ts")]) if os.path.isdir(hd) else []
                out["hls_segments"] = len(segs)
                if segs:
                    out["hls_first_seg_bytes"] = os.path.getsize(os.path.join(hd, segs[0]))
        except Exception as e:
            out["hls_error"] = str(e)[:100]
    return {"selftest": out}


ALLOWED_STREAM_HEADERS = {
    "user-agent": "User-Agent",
    "referer": "Referer",
    "origin": "Origin",
    "cookie": "Cookie",
    "authorization": "Authorization",
    "accept": "Accept",
    "accept-language": "Accept-Language",
    "x-requested-with": "X-Requested-With",
}
_STREAM_HEADERS = {}       # hid -> (url, clean_headers, expires_monotonic)
_URL_STREAM_HEADERS = {}   # url -> (clean_headers, expires_monotonic)
_STREAM_HEADERS_LOCK = threading.RLock()
_CTRL_HEADER_RE = re.compile(r"[\x00-\x1f\x7f]")


def _sanitize_stream_headers(raw_headers) -> dict:
    """Allow only safe streaming HTTP request headers and strip CRLF/control chars."""
    if not isinstance(raw_headers, dict):
        return {}
    clean = {}
    for k, v in raw_headers.items():
        if k is None or v is None:
            continue
        name_raw = _CTRL_HEADER_RE.sub("", str(k)).strip().lower()
        canonical = ALLOWED_STREAM_HEADERS.get(name_raw)
        if not canonical:
            continue
        val = _CTRL_HEADER_RE.sub("", str(v)).strip()
        if not val:
            continue
        clean[canonical] = val[:4096]
        if len(clean) >= 16:
            break
    return clean


def _register_stream_headers(url: str, headers) -> str:
    clean = _sanitize_stream_headers(headers)
    if not clean or not url:
        return ""
    now = time.monotonic()
    exp = now + 6 * 3600
    hid = secrets.token_urlsafe(16)
    with _STREAM_HEADERS_LOCK:
        for k, rec in list(_STREAM_HEADERS.items()):
            if rec[2] < now:
                _STREAM_HEADERS.pop(k, None)
        while len(_STREAM_HEADERS) >= 128:
            _STREAM_HEADERS.pop(next(iter(_STREAM_HEADERS)))
        _STREAM_HEADERS[hid] = (url, clean, exp)
        for u, rec in list(_URL_STREAM_HEADERS.items()):
            if rec[1] < now:
                _URL_STREAM_HEADERS.pop(u, None)
        while len(_URL_STREAM_HEADERS) >= 128:
            _URL_STREAM_HEADERS.pop(next(iter(_URL_STREAM_HEADERS)))
        _URL_STREAM_HEADERS[url] = (clean, exp)
    return hid


def _lookup_stream_headers(url: str = "", hid: str = "", extra=None) -> dict:
    out = {}
    now = time.monotonic()
    with _STREAM_HEADERS_LOCK:
        if hid and re.fullmatch(r"[A-Za-z0-9_-]{12,64}", str(hid)):
            rec = _STREAM_HEADERS.get(str(hid))
            if rec and rec[2] >= now and (not url or rec[0] == url):
                out.update(rec[1])
        if not out and url:
            urec = _URL_STREAM_HEADERS.get(url)
            if urec and urec[1] >= now:
                out.update(urec[0])
    if extra:
        out.update(_sanitize_stream_headers(extra))
    return out


def _ffmpeg_header_args(headers: dict | None = None, default_ua: str = "MyPlyr/1.0") -> list:
    clean = _sanitize_stream_headers(headers)
    ua = clean.pop("User-Agent", "") or default_ua
    args = ["-user_agent", ua]
    if clean:
        hdr_blob = "\r\n".join(f"{k}: {v}" for k, v in clean.items()) + "\r\n"
        args += ["-headers", hdr_blob]
    return args


_BITMAP_SUB_CODECS = {
    "hdmv_pgs_subtitle",
    "pgssub",
    "dvd_subtitle",
    "vobsub",
    "dvb_subtitle",
    "dvbsub",
    "xsub",
}


def _is_bitmap_sub_codec(codec: str) -> bool:
    c = str(codec or "").strip().lower()
    if not c:
        return False
    return c in _BITMAP_SUB_CODECS or any(tag in c for tag in ("pgs", "dvd_sub", "vobsub", "dvbsub"))


def _local_file_cache_sig(path: str) -> str:
    real = os.path.realpath(path)
    try:
        st = os.stat(real)
        return f"{real}|{st.st_mtime_ns}|{st.st_size}"
    except OSError:
        return real


def _resolve_local_media_ref(ref: str, allow_raw_path: bool = False):
    """Resolve `/file?job=...`, `/file?name=...`, `/episode?key=...` (and safe local paths) to an existing file."""
    s = str(ref or "").strip()
    if not s:
        return None
    low = s.lower()
    if low.startswith(("http://127.0.0.1", "http://localhost", "http://[::1]")):
        sp = urllib.parse.urlsplit(s)
        s = sp.path + (("?" + sp.query) if sp.query else "")
        low = s.lower()
    if s.startswith("/"):
        parsed = urllib.parse.urlsplit(s)
        qs = urllib.parse.parse_qs(parsed.query)
        if parsed.path == "/file":
            if qs.get("job"):
                jid = str(qs["job"][0] or "").strip()
                if not re.fullmatch(r"[0-9]{1,30}", jid):
                    return None
                with downloader._lock:
                    job = downloader.jobs.get(jid)
                    if not job or job.status != "done":
                        return None
                    fp = downloader.final_path(job)
                    jdir = os.path.abspath(job.directory)
                if os.path.islink(fp) or not os.path.isfile(fp):
                    return None
                if os.path.normcase(os.path.dirname(os.path.abspath(fp))) != os.path.normcase(jdir):
                    return None
                return os.path.abspath(fp)
            if qs.get("name"):
                raw_name = os.path.basename(str(qs["name"][0] or ""))
                if not raw_name or raw_name in (".", ".."):
                    return None
                dl_dir = os.path.abspath(get_downloads_dir())
                fp = os.path.abspath(os.path.join(dl_dir, raw_name))
                if os.path.normcase(os.path.dirname(fp)) != os.path.normcase(dl_dir):
                    return None
                if os.path.islink(fp) or not os.path.isfile(fp):
                    return None
                return fp
            return None
        if parsed.path == "/episode":
            key = str((qs.get("key") or [""])[0] or "").strip()
            if not re.fullmatch(r"[0-9a-fA-F]{12}", key):
                return None
            ent = DL.get(key) or {}
            fp = ent.get("play_path") or ""
            ep_dir = os.path.join(CACHE_DIR, "episodes")
            if not (fp and os.path.isfile(fp)) and os.path.isdir(ep_dir):
                cand = [
                    os.path.join(ep_dir, f)
                    for f in os.listdir(ep_dir)
                    if f.startswith(key) and f.endswith(".play.mp4")
                ]
                fp = cand[0] if cand else ""
            if not fp or os.path.islink(fp) or not os.path.isfile(fp):
                return None
            return os.path.abspath(fp)
    if allow_raw_path and not low.startswith(("http://", "https://")) and not low.startswith(
        ("/file", "/episode", "/remotehls", "/stream", "/proxy", "/remux", "/prep", "/hls", "/epg-media")
    ):
        cand = s
        if os.name == "nt" and cand.startswith("/") and len(cand) > 2 and cand[2] == ":":
            cand = cand[1:]
        if os.path.isfile(cand) and not os.path.islink(cand):
            return os.path.abspath(cand)
    return None


def _source_vcodec(ff, src, headers=None):
    """يقرأ ترميز الفيديو من أول ثانية — لو HEVC/mpeg2 نحتاج تحويل لأن WebView2 ما يفكّها."""
    try:
        is_local = os.path.isfile(src)
        if is_local:
            in_opts = []
        else:
            eff_hdrs = _lookup_stream_headers(src, extra=headers)
            in_opts = _ffmpeg_header_args(eff_hdrs, default_ua="MyPlyr/1.0") + [
                "-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "5"]
        r = subprocess.run([ff, "-hide_banner", "-loglevel", "info"] + in_opts +
                           ["-i", src, "-t", "0.5", "-f", "null", "-"],
                           capture_output=True, timeout=20,
                           creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
        txt = (r.stderr or b"").decode("utf-8", "replace")
        m = re.search(r"Video:\s*([A-Za-z0-9_]+)", txt)
        if m:
            return m.group(1).lower()
        low = txt.lower()
        if "hevc" in low or "h265" in low or "hvc1" in low:
            return "hevc"
        if "h264" in low or "avc1" in low:
            return "h264"
        return ""
    except Exception:
        return ""


_BEST_HW_ENCODER = None


def _probe_best_video_encoder(ff):
    """يكتشف أفضل مشفر عتادي مدعوم على بطاقة الشاشة (Nvidia -> Intel -> AMD -> CPU)."""
    global _BEST_HW_ENCODER
    if _BEST_HW_ENCODER is not None:
        return _BEST_HW_ENCODER
    if not ff:
        _BEST_HW_ENCODER = (["-c:v", "libx264", "-preset", "veryfast", "-crf", "23"], [])
        return _BEST_HW_ENCODER
    for enc, hw in [
        ("h264_nvenc", ["-hwaccel", "d3d11va"]),
        ("h264_qsv", ["-hwaccel", "qsv"]),
        ("h264_amf", ["-hwaccel", "d3d11va"]),
    ]:
        try:
            cmd = [ff, "-y", "-loglevel", "error"] + hw + [
                "-f", "lavfi", "-i", "nullsrc=s=64x64:d=0.1",
                "-c:v", enc, "-frames:v", "1", "-f", "null", "-"
            ]
            r = subprocess.run(cmd, capture_output=True, timeout=3,
                               creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
            if r.returncode == 0:
                _BEST_HW_ENCODER = (["-c:v", enc, "-preset", "fast", "-b:v", "5M"], hw)
                return _BEST_HW_ENCODER
        except Exception:
            pass
    _BEST_HW_ENCODER = (["-c:v", "libx264", "-preset", "veryfast", "-crf", "23"], [])
    return _BEST_HW_ENCODER


REMUX_HLS_PROCS = {}
_DUR_CACHE = {}


def _read_shared(path):
    """يقرأ ملفاً على ويندوز مع السماح بإعادة التسمية/الحذف أثناء القراءة.
    ضروري لأن ffmpeg يكتب index.m3u8.tmp ثم يعيد تسميته — أي مقبض مفتوح بدونه يفشل التحديث."""
    if os.name != "nt":
        with open(path, "rb") as f:
            return f.read()
    try:
        import ctypes
        import msvcrt
        from ctypes import wintypes
        GENERIC_READ = 0x80000000
        SHARE_ALL = 0x01 | 0x02 | 0x04  # read | write | delete
        OPEN_EXISTING = 3
        FILE_ATTRIBUTE_NORMAL = 0x80
        k = ctypes.windll.kernel32
        k.CreateFileW.restype = wintypes.HANDLE
        h = k.CreateFileW(str(path), GENERIC_READ, SHARE_ALL, None, OPEN_EXISTING,
                          FILE_ATTRIBUTE_NORMAL, None)
        if not h or h == wintypes.HANDLE(-1).value:
            raise OSError("CreateFileW failed")
        fd = msvcrt.open_osfhandle(h, os.O_RDONLY)
        with os.fdopen(fd, "rb") as f:
            return f.read()
    except Exception:
        with open(path, "rb") as f:
            return f.read()


def _probe_duration(src):
    """مدة الحلقة الحقيقية بالثواني من بانر ffmpeg (كاش لكل رابط)."""
    if src in _DUR_CACHE:
        return _DUR_CACHE[src]
    ff = find_ffmpeg() or provision_ffmpeg()
    dur = 0.0
    if ff:
        try:
            r = subprocess.run([ff, "-hide_banner", "-user_agent", "MyPlyr/1.0", "-i", src,
                                "-t", "0.1", "-f", "null", "-"],
                               capture_output=True, timeout=40,
                               creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
            txt = (r.stderr or b"").decode("utf-8", "replace")
            m = re.search(r"Duration:\s*(\d+):(\d+):(\d+(?:\.\d+)?)", txt)
            if m:
                dur = int(m.group(1)) * 3600 + int(m.group(2)) * 60 + float(m.group(3))
        except Exception:
            pass
    _DUR_CACHE[src] = dur
    return dur



def _remotehls_dir():
    return os.path.join(CACHE_DIR, "remotehls")


DL = {}


def unwrap_local_url(u):
    """روابط الغلاف المحلي (/prep?orig=…، /stream?url=…، /proxy?url=…، /remux?…) ليست قابلة للتحميل
    لأنها مسارات داخلية بلا بروتوكول — نستخرج رابط البانل الأصلي قبل أي تنزيل."""
    s = str(u or "").strip()
    if s.startswith("/") or s.startswith("127.0.0.1") or "://127.0.0.1" in s:
        for key in ("orig=", "url="):
            if key in s:
                val = urllib.parse.unquote(s.split(key, 1)[1].split("&")[0])
                if val.startswith("http"):
                    return val
    return s


def _dl_target(src):
    ext = os.path.splitext(urllib.parse.urlparse(src).path)[1] or ".bin"
    key = hashlib.md5(src.encode("utf-8", "replace")).hexdigest()[:12]
    return os.path.join(CACHE_DIR, "episodes", key + ext), key


def _http_total(src):
    rq = urllib.request.Request(src, headers={"User-Agent": "MyPlyr/1.0", "Range": "bytes=0-0"})
    with urllib.request.urlopen(rq, timeout=25) as r:
        cr = r.headers.get("Content-Range") or ""
        m = re.search(r"/(\d+)", cr)
        if m:
            return int(m.group(1))
        cl = r.headers.get("Content-Length")
        return int(cl) if cl else 0


def _cleanup_episodes(max_age=6 * 3600):
    try:
        base = os.path.join(CACHE_DIR, "episodes")
        now = time.time()
        for f in os.listdir(base):
            pth = os.path.join(base, f)
            try:
                if now - os.path.getmtime(pth) > max_age:
                    os.remove(pth)
            except Exception:
                pass
    except Exception:
        pass


def start_episode_download(src, threads=16):
    """تنزيل الحلقة بعدة اتصالات متوازية — البانل يخنق الاتصال الواحد بعد ~13 دقيقة."""
    path, key = _dl_target(src)
    ent = DL.get(key)
    if ent and ent.get("done") and os.path.isfile(path):
        return ent
    if ent and ent.get("t") and ent["t"].is_alive():
        return ent
    ent = DL.setdefault(key, {"done": False, "bytes": 0, "total": 0, "error": "",
                              "path": path, "key": key, "t": None, "started": time.time(),
                              "phase": "downloading"})

    def worker():
        parts = []
        try:
            os.makedirs(os.path.dirname(path), exist_ok=True)
            total = _http_total(src)
            if total <= 0:
                raise RuntimeError("ما قدرنا نعرف حجم الملف")
            ent["total"] = total
            n = max(2, min(24, threads))
            span = max(1, total // n)
            for i in range(n):
                a = i * span
                b = (total - 1) if i == n - 1 else (a + span - 1)
                parts.append((a, b, path + (".part%d" % i)))
            ent["parts"] = len(parts)

            def fetch(a, b, pp):
                need = b - a + 1
                open(pp, "wb").close()
                for attempt in range(10):
                    try:
                        with open(pp, "ab") as f:
                            pos = a + f.tell()
                            while pos <= b:
                                end = min(b, pos + 4 * 1024 * 1024 - 1)
                                rq = urllib.request.Request(src, headers={
                                    "User-Agent": "MyPlyr/1.0", "Range": "bytes=%d-%d" % (pos, end)})
                                with urllib.request.urlopen(rq, timeout=60) as r:
                                    d = r.read()
                                if not d:
                                    raise RuntimeError("ردّ فاضي")
                                f.write(d)
                                pos += len(d)
                                ent["bytes"] = sum(os.path.getsize(x[2]) for x in parts if os.path.exists(x[2]))
                        if os.path.getsize(pp) >= need:
                            return
                    except Exception as e:
                        ent["last_err"] = str(e)[:70]
                        time.sleep(1.5)

            ths = [threading.Thread(target=fetch, args=sp, daemon=True) for sp in parts]
            for t in ths:
                t.start()
            for t in ths:
                t.join()
            ent["phase"] = "joining"
            with open(path, "wb") as out:
                for _, _, pp in parts:
                    if os.path.isfile(pp):
                        with open(pp, "rb") as f:
                            shutil.copyfileobj(f, out, 1024 * 1024)
                        try:
                            os.remove(pp)
                        except Exception:
                            pass
            ent["bytes"] = os.path.getsize(path)
            ent["done"] = ent["bytes"] >= total * 0.995
            if not ent["done"] and not ent.get("error"):
                ent["error"] = "ناقص %d من %d بايت" % (ent["bytes"], total)
            ent["phase"] = "downloaded" if ent["done"] else "failed"
            if ent["done"]:
                try:
                    ff2 = find_ffmpeg() or provision_ffmpeg()
                    play_path = path + ".play.mp4"
                    prog = play_path + ".prog"
                    try:
                        os.remove(prog)
                    except Exception:
                        pass
                    if ff2:
                        ent["phase"] = "converting"
                        codec = _source_vcodec(ff2, path)
                        if codec in ("mpeg2video", "vc1", "msmpeg4v3", "mpeg4"):
                            vopts, hw_opts = _probe_best_video_encoder(ff2)
                            vargs = hw_opts + vopts
                        elif "hevc" in codec.lower() or "h265" in codec.lower() or "hvc1" in codec.lower():
                            vargs = ["-c:v", "copy", "-tag:v", "hvc1"]
                        else:
                            vargs = ["-c:v", "copy"]
                        sub_maps = []
                        try:
                            for s in (_probe_subs(ff2, path) or []):
                                sidx = int(s.get("index", -1))
                                if sidx >= 0:
                                    sub_maps += ["-map", f"0:{sidx}"]
                        except Exception:
                            sub_maps = []
                        cmd2_base = [ff2, "-y", "-loglevel", "error", "-i", path,
                                     "-map", "0:v:0", "-map", "0:a:0?"]
                        cmd2_tail = vargs + [
                            "-c:a", "aac", "-b:a", "160k", "-movflags", "+faststart",
                            "-progress", prog, "-nostats", play_path]
                        cflags = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0
                        pr = None
                        if sub_maps:
                            pr = subprocess.run(cmd2_base + sub_maps + ["-c:s", "mov_text"] + cmd2_tail,
                                                capture_output=True, timeout=3600, creationflags=cflags)
                            if pr.returncode != 0 or not (os.path.isfile(play_path) and os.path.getsize(play_path) > 1024):
                                try:
                                    if os.path.exists(play_path):
                                        os.remove(play_path)
                                except Exception:
                                    pass
                                pr = None
                        if pr is None:
                            pr = subprocess.run(cmd2_base + cmd2_tail, capture_output=True, timeout=3600,
                                                creationflags=cflags)
                        if os.path.isfile(play_path) and os.path.getsize(play_path) > 1024:
                            ent["play_path"] = play_path
                            ent["phase"] = "ready"
                            try:
                                os.remove(path)  # ما نضلّ نخزّن الأصل
                            except Exception:
                                pass
                        else:
                            ent["phase"] = "failed"
                            ent["error"] = "التحويل فشل: " + (pr.stderr or b"").decode("utf-8", "replace")[-120:]
                except Exception as e:
                    ent["phase"] = "failed"
                    ent["error"] = "تحويل: " + str(e)[:120]
            if not ent["done"]:
                ent["error"] = "التنزيل ناقص (%d من %d)" % (ent["bytes"], total)
        except Exception as e:
            ent["error"] = str(e)[:150]
            ent["phase"] = "failed"
            for _, _, pp in parts:
                try:
                    os.remove(pp)
                except Exception:
                    pass

    th = threading.Thread(target=worker, daemon=True)
    ent["t"] = th
    th.start()
    return ent


def _probe_subs(ff: str, url: str, headers=None) -> list:
    """v7.17: قائمة مسارات الترجمة النصية فقط — فحص خفيف بلا استخراج تلقائي وبلا كاش.

    مستقل عن _ffmpeg_probe عمداً: ذاك بيشغّل استخراجاً تلقائياً بالخلفية (_sub_job_start)
    وهذا يفتح اتصالاً إضافياً يرفضه البانل (اتصال واحد لكل حساب) قبل حتى ما يبدأ التحويل.
    """
    is_local = os.path.isfile(url)
    if is_local:
        cmd = [ff, "-hide_banner", "-i", url]
    else:
        p = urllib.parse.urlparse(url)
        eff_hdrs = _lookup_stream_headers(url, extra=headers)
        if "Referer" not in eff_hdrs and p.scheme in ("http", "https") and p.netloc:
            eff_hdrs["Referer"] = f"{p.scheme}://{p.netloc}/"
        cmd = [ff, "-hide_banner"] + _ffmpeg_header_args(eff_hdrs, default_ua=_PROBE_UA) + ["-i", url]
    try:
        r = subprocess.run(cmd, capture_output=True, text=True, timeout=30, errors="replace",
                           creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
    except Exception:                                        # noqa: BLE001
        return []
    out = []
    lines = (r.stderr or "").splitlines()
    for pos, raw in enumerate(lines):
        line = raw.strip()
        if "Subtitle:" not in line or not line.startswith("Stream #"):
            continue
        idx = re.search(r"Stream #0:(\d+)", line)
        lang = re.search(r"Stream #0:\d+(?:\[[^\]]*\])?\((\w{2,3})\)", line)
        codec_m = re.search(r"Subtitle:\s*([A-Za-z0-9_\-]+)", line)
        codec = codec_m.group(1) if codec_m else ""
        if _is_bitmap_sub_codec(codec):
            continue
        title = ""
        for follow in lines[pos + 1:pos + 6]:
            if follow.lstrip().startswith("Stream #"):
                break
            tm = re.match(r"^\s*title\s*:\s*(.+)$", follow, re.IGNORECASE)
            if tm:
                title = tm.group(1).strip()
                break
        if idx:
            out.append({
                "index": int(idx.group(1)),
                "lang": (lang.group(1) if lang else "und"),
                "codec": codec,
                "title": title,
            })
    return out


_ADTS_SAMPLE_RATES = (
    96000, 88200, 64000, 48000, 44100, 32000,
    24000, 22050, 16000, 12000, 11025, 8000, 7350,
)


def _parse_ts_first_pes(ts_path: str, max_video: int = 16) -> dict:
    """قراءة أول طوابع PTS/DTS للـMPEG-TS ومعدل عينة ADTS لحساب إزاحة الترجمة بدقة."""
    data = _read_shared(ts_path)
    n = len(data)
    off = 0
    while off + 188 <= n:
        if data[off] == 0x47 and (off + 188 >= n or data[off + 188] == 0x47):
            break
        off += 1

    v_pts = []
    v_dts = []
    ap0 = None
    sr = 48000
    found_sr = False

    while off + 188 <= n:
        pkt = data[off:off + 188]
        off += 188
        if pkt[0] != 0x47:
            continue
        pusi = (pkt[1] & 0x40) != 0
        afc = (pkt[3] >> 4) & 0x03
        if not pusi or afc in (0, 2):
            continue
        idx = 4
        if afc == 3:
            idx += 1 + pkt[4]
        if idx + 9 > 188:
            continue
        if pkt[idx:idx + 3] != b"\x00\x00\x01":
            continue
        sid = pkt[idx + 3]
        flags = pkt[idx + 7]
        hlen = pkt[idx + 8]
        if idx + 9 + hlen > 188:
            continue
        pts = None
        dts = None
        p = idx + 9
        if (flags & 0x80) and p + 5 <= 188:
            b = pkt[p:p + 5]
            pts = ((((b[0] >> 1) & 0x07) << 30) | (b[1] << 22)
                   | (((b[2] >> 1) & 0x7F) << 15) | (b[3] << 7)
                   | ((b[4] >> 1) & 0x7F)) / 90000.0
            p += 5
        if (flags & 0x40) and p + 5 <= 188:
            b = pkt[p:p + 5]
            dts = ((((b[0] >> 1) & 0x07) << 30) | (b[1] << 22)
                   | (((b[2] >> 1) & 0x7F) << 15) | (b[3] << 7)
                   | ((b[4] >> 1) & 0x7F)) / 90000.0
        if 0xE0 <= sid <= 0xEF and pts is not None:
            if len(v_pts) < max_video:
                v_pts.append(pts)
                v_dts.append(dts if dts is not None else pts)
        elif 0xC0 <= sid <= 0xDF and pts is not None:
            if ap0 is None:
                ap0 = pts
            if not found_sr:
                pay = pkt[idx + 9 + hlen:]
                plen = len(pay)
                for i in range(plen - 3):
                    if pay[i] == 0xFF and (pay[i + 1] & 0xF6) == 0xF0:
                        sr_idx = (pay[i + 2] >> 2) & 0x0F
                        if sr_idx < len(_ADTS_SAMPLE_RATES):
                            sr = _ADTS_SAMPLE_RATES[sr_idx]
                            found_sr = True
                        break
        if len(v_pts) >= max_video and ap0 is not None and found_sr:
            break

    return {
        "vp_min": min(v_pts) if v_pts else None,
        "vd0": v_dts[0] if v_dts else None,
        "ap0": ap0,
        "sr": sr,
    }


def _parse_mp4_boxes(data: bytes, start: int = 0, end=None):
    if end is None:
        end = len(data)
    pos = start
    boxes = []
    while pos + 8 <= end:
        size, btype = struct.unpack(">I4s", data[pos:pos + 8])
        hdr = 8
        if size == 1:
            if pos + 16 > end:
                break
            size = struct.unpack(">Q", data[pos + 8:pos + 16])[0]
            hdr = 16
        elif size == 0:
            size = end - pos
        if size < hdr or pos + size > end:
            break
        boxes.append((btype.decode("latin1"), pos + hdr, pos + size))
        pos += size
    return boxes


def _parse_fmp4_init_elst(init_path: str) -> dict:
    """استخراج إزاحات elst ومعدل العينة من init.mp4 لـ HEVC fMP4."""
    data = _read_shared(init_path)
    mvhd_ts = 1000
    vid_elst = None
    aud_elst = None
    aud_media_time = 0
    aud_sr = 48000
    for btype, s, e in _parse_mp4_boxes(data):
        if btype != "moov":
            continue
        for mtype, ms, me in _parse_mp4_boxes(data, s, e):
            if mtype == "mvhd":
                ver = data[ms]
                if ver == 1 and ms + 24 <= me:
                    mvhd_ts = struct.unpack(">I", data[ms + 20:ms + 24])[0] or 1000
                elif ver == 0 and ms + 16 <= me:
                    mvhd_ts = struct.unpack(">I", data[ms + 12:ms + 16])[0] or 1000
            elif mtype == "trak":
                handler = None
                md_ts = None
                empty_dur = 0
                first_med = 0
                for ttype, ts2, te2 in _parse_mp4_boxes(data, ms, me):
                    if ttype == "edts":
                        for etype, es, ee in _parse_mp4_boxes(data, ts2, te2):
                            if etype == "elst" and es + 8 <= ee:
                                ver = data[es]
                                cnt = struct.unpack(">I", data[es + 4:es + 8])[0]
                                p = es + 8
                                for _ in range(cnt):
                                    if ver == 1:
                                        if p + 20 > ee:
                                            break
                                        seg_dur, med_t, _ = struct.unpack(">QqI", data[p:p + 20])
                                        p += 20
                                    else:
                                        if p + 12 > ee:
                                            break
                                        seg_dur, med_t, _ = struct.unpack(">IiI", data[p:p + 12])
                                        p += 12
                                    if med_t == -1:
                                        empty_dur += seg_dur
                                    elif first_med == 0 and med_t > 0:
                                        first_med = med_t
                    elif ttype == "mdia":
                        for mdtype, mds, mde in _parse_mp4_boxes(data, ts2, te2):
                            if mdtype == "mdhd":
                                ver = data[mds]
                                if ver == 1 and mds + 24 <= mde:
                                    md_ts = struct.unpack(">I", data[mds + 20:mds + 24])[0]
                                elif ver == 0 and mds + 16 <= mde:
                                    md_ts = struct.unpack(">I", data[mds + 12:mds + 16])[0]
                            elif mdtype == "hdlr" and mds + 12 <= mde:
                                handler = data[mds + 8:mds + 12].decode("latin1")
                delay = (empty_dur / float(mvhd_ts)) if mvhd_ts else 0.0
                if handler == "vide":
                    vid_elst = delay
                elif handler == "soun":
                    aud_elst = delay
                    aud_media_time = first_med
                    if md_ts:
                        aud_sr = md_ts
    return {
        "mvhd_ts": mvhd_ts,
        "vid_elst": vid_elst,
        "aud_elst": aud_elst,
        "aud_media_time": aud_media_time,
        "aud_sr": aud_sr,
    }


def _parse_framecrc_start_pts(pts_path: str) -> dict:
    """قراءة أول طوابع الفيديو والصوت الأصلية من مخرج framecrc عند استئناف HEVC."""
    raw = _read_shared(pts_path).decode("utf-8", "replace")
    tbs = {}
    mtypes = {}
    vp0 = None
    vd0 = None
    ap0 = None
    for line in raw.splitlines():
        s = line.strip()
        if not s:
            continue
        if s.startswith("#tb "):
            m = re.match(r"#tb\s+(\d+):\s*(\d+)/(\d+)", s)
            if m and int(m.group(3)) > 0:
                tbs[int(m.group(1))] = float(m.group(2)) / float(m.group(3))
        elif s.startswith("#media_type "):
            m = re.match(r"#media_type\s+(\d+):\s*(\w+)", s)
            if m:
                mtypes[int(m.group(1))] = m.group(2)
        elif not s.startswith("#"):
            parts = [x.strip() for x in s.split(",")]
            if len(parts) >= 3:
                try:
                    sid = int(parts[0])
                    dts = int(parts[1])
                    pts = int(parts[2])
                except ValueError:
                    continue
                tb = tbs.get(sid, 0.001)
                mt = mtypes.get(sid, "")
                if mt == "video" and vp0 is None:
                    vd0 = dts * tb
                    vp0 = pts * tb
                elif mt == "audio" and ap0 is None:
                    ap0 = pts * tb
            if vp0 is not None and ap0 is not None:
                break
    return {"vp0": vp0, "vd0": vd0, "ap0": ap0}


def _compute_remotehls_pts_info(d: str, start: int = 0, running: bool = False):
    """يحسب (pts_offset, media_base_pts) لمجلد remotehls (MPEG-TS أو HEVC fMP4)."""
    if not d or not os.path.isdir(d):
        return (None, None)
    meta_path = os.path.join(d, "pts_meta.json")
    if os.path.isfile(meta_path):
        try:
            meta = json.loads(_read_shared(meta_path).decode("utf-8", "replace"))
            if isinstance(meta, dict) and "start" in meta:
                start = int(meta.get("start") or 0)
        except Exception:
            pass

    seg0 = os.path.join(d, "seg0000.ts")
    init_mp4 = os.path.join(d, "init.mp4")

    if os.path.isfile(seg0) and os.path.getsize(seg0) >= 376:
        try:
            info = _parse_ts_first_pes(seg0)
        except Exception:
            return (None, None)
        vp_min = info.get("vp_min")
        vd0 = info.get("vd0")
        ap0 = info.get("ap0")
        sr = info.get("sr") or 48000
        init_cands = [x for x in (vd0, ap0) if x is not None]
        if not init_cands:
            return (None, None)
        init_pts = min(init_cands)
        is_resumed = (start > 0) or (init_pts > 1.45)
        if is_resumed:
            if init_pts > 1.402:
                media_base_pts = 1.4
            elif vd0 is not None and abs(vd0 - 1.4) < 0.002 and vp_min is not None:
                media_base_pts = vp_min
            else:
                base_cands = [x for x in (vp_min, (ap0 + 1024.0 / sr) if ap0 is not None else None) if x is not None]
                media_base_pts = min(base_cands) if base_cands else 1.4
        else:
            base_cands = [x for x in (vp_min, (ap0 + 1024.0 / sr) if ap0 is not None else None) if x is not None]
            if not base_cands:
                return (None, None)
            media_base_pts = min(base_cands)
        return (round(media_base_pts - init_pts, 4), round(media_base_pts, 4))

    if os.path.isfile(init_mp4) and os.path.getsize(init_mp4) > 100:
        try:
            info = _parse_fmp4_init_elst(init_mp4)
        except Exception:
            return (None, None)
        ve = info.get("vid_elst")
        ae = info.get("aud_elst")
        sr = info.get("aud_sr") or 48000
        amt = info.get("aud_media_time") or 0
        if ve is None and ae is None:
            return (None, None)
        aud_eff = (ae + (1024.0 - amt) / float(sr)) if ae is not None else None
        if start > 0:
            pts_txt = os.path.join(d, "start_pts.txt")
            if os.path.isfile(pts_txt) and os.path.getsize(pts_txt) > 20:
                try:
                    pinfo = _parse_framecrc_start_pts(pts_txt)
                except Exception:
                    pinfo = {}
                if aud_eff is not None and pinfo.get("ap0") is not None:
                    return (round(aud_eff - pinfo["ap0"], 4), None)
                if ve is not None and pinfo.get("vp0") is not None:
                    return (round(ve - pinfo["vp0"], 4), None)
            if running:
                return (None, None)
            cands = [x for x in (ve, aud_eff) if x is not None]
            elst_off = min(cands) if cands else 0.0
            return (round(-float(start) + elst_off, 4), None)
        cands = [x for x in (ve, aud_eff) if x is not None]
        return (round(min(cands), 4) if cands else 0.0, None)

    return (None, None)


def _remotehls_pts_info(key: str):
    """يجلب (pts_offset, media_base_pts) لجلسة remotehls مع كاش على REMUX_HLS_PROCS."""
    if not key or "/" in key or "\\" in key or ".." in key or len(key) > 24:
        return (None, None)
    start = 0
    running = False
    with _remux_procs_lock:
        ent = REMUX_HLS_PROCS.get(key)
        if ent is not None:
            if ent.get("pts_offset") is not None:
                return (ent.get("pts_offset"), ent.get("media_base_pts"))
            start = int(ent.get("start") or 0)
            pr = ent.get("proc")
            running = bool(pr and pr.poll() is None)
    d = os.path.join(_remotehls_dir(), key)
    po, mb = _compute_remotehls_pts_info(d, start=start, running=running)
    if po is not None:
        with _remux_procs_lock:
            ent = REMUX_HLS_PROCS.get(key)
            if ent is not None:
                ent["pts_offset"] = po
                ent["media_base_pts"] = mb
    return (po, mb)


def start_remote_hls(src, start=0, force=False, aid="", headers=None):
    """يحوّل حلقة MKV/AVI إلى HLS محلي (fmp4 لـ HEVC، أو mpegts) يشتغل عبر hls.js."""
    local_ref = _resolve_local_media_ref(src, allow_raw_path=False)
    src = local_ref if local_ref else unwrap_local_url(src)
    if not (src.startswith("http://") or src.startswith("https://") or os.path.isfile(src)):
        return {"error": "رابط غير صالح"}
    ff = find_ffmpeg() or provision_ffmpeg()
    if not ff:
        return {"error": "ffmpeg غير متاح"}
    eff_hdrs = _lookup_stream_headers(src, extra=headers)
    if eff_hdrs:
        _register_stream_headers(src, eff_hdrs)
    start = int(start or 0)
    aid = str(aid or "").strip()
    key = hashlib.md5((src + "|" + str(start) + ("|" + aid if aid else "")).encode("utf-8", "replace")).hexdigest()[:12]
    d = os.path.join(_remotehls_dir(), key)
    m3u8 = os.path.join(d, "index.m3u8")

    with _remux_procs_lock:
        # إذا كانت العملية لنفس المفتاح جارية ولم تنتهِ، ننتظر جهوزية القائمة ولا نقتلها
        if not force and key in REMUX_HLS_PROCS:
            cur_p = REMUX_HLS_PROCS[key].get("proc")
            if cur_p and cur_p.poll() is None:
                for _ in range(120):
                    if os.path.exists(m3u8) and os.path.getsize(m3u8) > 60:
                        po, mb = _compute_remotehls_pts_info(d, start=int(REMUX_HLS_PROCS[key].get("start") or 0), running=True)
                        if po is not None:
                            REMUX_HLS_PROCS[key]["pts_offset"] = po
                            REMUX_HLS_PROCS[key]["media_base_pts"] = mb
                        return {"playlist": f"/remotehls/{key}/index.m3u8", "key": key,
                                "pts_offset": po, "media_base_pts": mb}
                    if cur_p.poll() is not None:
                        break
                    time.sleep(0.25)

        # إنهاء أي عملية قديمة أخرى لتفريغ حد الاتصال الوحيد (max_connections: 1)
        for old_k, old_ent in list(REMUX_HLS_PROCS.items()):
            if old_k != key or force:
                try:
                    if old_ent.get("proc") and old_ent["proc"].poll() is None:
                        old_ent["proc"].terminate()
                        try:
                            old_ent["proc"].wait(timeout=1.0)
                        except Exception:
                            old_ent["proc"].kill()
                except Exception:
                    pass
                try:
                    if old_ent.get("log"):
                        old_ent["log"].close()
                except Exception:
                    pass
                REMUX_HLS_PROCS.pop(old_k, None)

    # تنظيف: ما نترك مقاطع قديمة تاكل القرص (نحتفظ بالجاري وبأي مجلد عمره < 30 دقيقة)
    try:
        base = _remotehls_dir()
        now = time.time()
        for name in os.listdir(base):
            if name == key:
                continue
            pth = os.path.join(base, name)
            try:
                if now - os.path.getmtime(pth) > 1800:
                    shutil.rmtree(pth, ignore_errors=True)
            except Exception:
                pass
    except Exception:
        pass

    try:
        fresh = (not force) and (os.path.exists(m3u8) and os.path.getsize(m3u8) > 60
                                 and (time.time() - os.path.getmtime(m3u8) < 7200))
    except Exception:
        fresh = False

    if not fresh:
        shutil.rmtree(d, ignore_errors=True)
        os.makedirs(d, exist_ok=True)
        codec = _source_vcodec(ff, src, headers=eff_hdrs)
        # v7.17: استخرج أول مسار ترجمة مدمج بنفس اتصال التحويل — البانل يسمح باتصال
        # واحد لكل حساب، فأي فحص/استخراج منفصل بيتعمل أثناء التشغيل بيرفضه (551) ويضيع.
        sub_map = []
        _subs = _probe_subs(ff, src, headers=None if os.path.isfile(src) else eff_hdrs)
        _pick = next((s for s in _subs if str(s.get("lang", "")).lower() in ("ar", "ara", "arb")), None)
        if _pick is None and _subs:
            _pick = _subs[0]
        if _pick is not None and int(_pick.get("index", -1)) >= 0:
            # v7.18: -flush_packets 1 ضروري — بدونه ffmpeg يخزّن مخرج webvtt في
            # بافر 32KB فلا يُكتب شيء على القرص أثناء التحويل الحيّ ويبقى subs.vtt صفراً.
            sub_map = ["-map", "0:%d" % int(_pick["index"]), "-flush_packets", "1",
                       "-f", "webvtt", os.path.join(d, "subs.vtt")]
        is_hevc = ("hevc" in codec.lower() or "h265" in codec.lower() or "hvc1" in codec.lower() or
                   (not codec and any(x in src.lower() for x in ("4k", "2160", "hevc", "h265", "x265"))))
        try:
            with open(os.path.join(d, "pts_meta.json"), "w", encoding="utf-8") as mf:
                json.dump({"start": start, "is_hevc": bool(is_hevc)}, mf)
        except Exception:
            pass

        if is_hevc:
            # HEVC داخل HLS يتطلب حزم fMP4 مع tag hvc1 وتخفيض الصوت لـ stereo لمنع توقف الساعة الصوتية في WebView2
            vargs = ["-c:v", "copy", "-tag:v", "hvc1", "-c:a", "aac", "-b:a", "192k", "-ac", "2"]
            hls_format_opts = [
                "-f", "hls", "-hls_time", "4", "-hls_list_size", "0",
                "-hls_playlist_type", "event", "-hls_flags", "independent_segments",
                "-hls_segment_type", "fmp4",
                "-hls_fmp4_init_filename", "init.mp4",
                "-hls_segment_filename", os.path.join(d, "seg%04d.m4s"),
            ]
        elif codec in ("mpeg2video", "vc1", "msmpeg4v3", "mpeg4"):
            vopts, hw_opts = _probe_best_video_encoder(ff)
            vargs = hw_opts + vopts + ["-c:a", "aac", "-b:a", "192k", "-ac", "2"]
            hls_format_opts = [
                "-f", "hls", "-hls_time", "4", "-hls_list_size", "0",
                "-hls_playlist_type", "event", "-hls_flags", "independent_segments",
                "-hls_segment_filename", os.path.join(d, "seg%04d.ts"),
            ]
        else:
            vargs = ["-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-ac", "2"]
            hls_format_opts = [
                "-f", "hls", "-hls_time", "4", "-hls_list_size", "0",
                "-hls_playlist_type", "event", "-hls_flags", "independent_segments",
                "-hls_segment_filename", os.path.join(d, "seg%04d.ts"),
            ]

        in_opts = ["-fflags", "+genpts"]
        if not os.path.isfile(src):
            # خيارات الشبكة تُرفض مع مدخلات الملفات المحلية
            in_opts += _ffmpeg_header_args(eff_hdrs, default_ua="MyPlyr/1.0") + [
                "-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "5"]
        if start > 0:
            # -noaccurate_seek + -copyts: يمنع فجوة A/V (~2ث) ويحفظ طوابع subs.vtt الأصلية للحلقة
            in_opts += ["-noaccurate_seek", "-ss", str(start), "-copyts"]
        audio_map = f"0:{aid}" if aid.isdigit() else "0:a:0?"
        avoid_neg = (["-avoid_negative_ts", "make_zero"]
                     if (start <= 0 or is_hevc)
                     else ["-avoid_negative_ts", "make_non_negative"])
        pts_probe_map = []
        if is_hevc and start > 0:
            # التقاط أول حزم الفيديو/الصوت الأصلية من نفس اتصال ffmpeg لحساب إزاحة مفتاح HEVC بدقة < 1ms
            pts_probe_map = [
                "-map", "0:v:0", "-map", audio_map,
                "-c", "copy", "-frames:v", "16", "-flush_packets", "1",
                "-f", "framecrc", os.path.join(d, "start_pts.txt"),
            ]
        cmd = ([ff, "-y", "-loglevel", "warning"] + in_opts + [
               "-i", src,
               "-map", "0:v:0", "-map", audio_map] + avoid_neg + vargs
               + hls_format_opts + [m3u8] + sub_map + pts_probe_map)
        try:
            logf = open(os.path.join(d, "ff.log"), "ab")
            p = subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=logf, cwd=d,
                                 creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
            # إعادة الاتصال تلقائياً عند انقطاع الشبكة/الحساب
            with _remux_procs_lock:
                REMUX_HLS_PROCS[key] = {"proc": p, "log": logf, "src": src, "start": start,
                                        "aid": aid, "is_hevc": bool(is_hevc), "headers": eff_hdrs}
        except Exception as e:
            return {"error": str(e)[:120]}
        init_file = os.path.join(d, "init.mp4")
        pts_file = os.path.join(d, "start_pts.txt")
        for _ in range(200):
            if os.path.exists(m3u8) and os.path.getsize(m3u8) > 60:
                if not is_hevc or (os.path.exists(init_file) and os.path.getsize(init_file) > 100):
                    pts_ok = True
                    if is_hevc and start > 0 and p.poll() is None:
                        pts_ok = False
                        if os.path.exists(pts_file) and os.path.getsize(pts_file) > 20:
                            try:
                                _pi = _parse_framecrc_start_pts(pts_file)
                                pts_ok = (_pi.get("ap0") is not None or _pi.get("vp0") is not None)
                            except Exception:
                                pts_ok = False
                    if pts_ok:
                        break
            if p.poll() is not None and not (os.path.exists(m3u8) and os.path.getsize(m3u8) > 60):
                err_detail = ""
                try:
                    with open(os.path.join(d, "ff.log"), "rb") as ef:
                        err_lines = [l.strip().decode("utf-8", "replace") for l in ef.readlines() if l.strip()]
                        if err_lines:
                            err_detail = " (" + err_lines[-1][:80] + ")"
                except Exception:
                    pass
                return {"error": f"ffmpeg توقف قبل تجهيز القائمة{err_detail} — جرّب حلقة ثانية"}
            time.sleep(0.25)
    po, mb = _remotehls_pts_info(key)
    return {"playlist": f"/remotehls/{key}/index.m3u8", "key": key,
            "pts_offset": po, "media_base_pts": mb}


def diag_info():
    """تقرير تشخيصي كامل — المستخدم يرسله عند أي مشكلة."""
    import platform
    st = load_state()
    subs = get_subs(st)
    act = active_index(st)
    ff = find_ffmpeg()
    out = {
        "build": BUILD_TAG,
        "app": APP_NAME,
        "version": APP_VERSION,
        "frozen": bool(getattr(sys, "frozen", False)),
        "exe": os.path.abspath(sys.executable),
        "python": platform.python_version(),
        "os": platform.platform(),
        "state_dir": APP_DIR,
        "log_file": LOG_FILE,
        "state_writable": os.access(APP_DIR, os.W_OK),
        "active_sub": subs[act].get("name") if subs else None,
        "subs": [{"name": s.get("name"), "host": s.get("host"), "has_pass": bool(s.get("pass"))} for s in subs],
        "ffmpeg_path": ff or "",
        "ffmpeg_found": bool(ff),
        "ffmpeg_version": "",
        "host_reachable": False,
        "cache_files": [],
    }
    if ff:
        try:
            r = subprocess.run([ff, "-version"], capture_output=True, timeout=20,
                               creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
            line = (r.stdout or b"").decode("utf-8", "replace").splitlines()
            out["ffmpeg_version"] = (line[0][:80] if line else "") or ("FAIL rc=" + str(r.returncode))
        except Exception as e:
            out["ffmpeg_version"] = "FAIL: " + str(e)[:70]
    try:
        host = get_working_host()
        if host:
            hh, _, pp = host.partition(":")
            with socket.create_connection((hh, int(pp or 80)), timeout=5):
                out["host_reachable"] = True
    except Exception:
        out["host_reachable"] = False
    try:
        out["cache_files"] = sorted(os.listdir(CACHE_DIR))[:8]
    except Exception:
        pass
    try:
        _st = load_state()
        out["player_log"] = (_st.get("player_log") or [])[-40:]
        out["last_play"] = {"title": _st.get("last_play_title"),
                            "url": str(_st.get("last_play_url") or "")[:110]}
    except Exception:
        pass
    return {"diag": out}
YTDLP = [sys.executable, "-m", "yt_dlp"]
YTDLP_STATE = os.path.join(APP_DIR, "ytdlp_update.json")
YTDLP_UPDATE_URLS = [
    "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp.exe",
    "https://yt-dlp.org/downloads/latest/yt-dlp.exe",
]


def ytdlp_exe():
    """مسار yt-dlp المستقل داخل مجلد التطبيق (يُحدَّث ذاتياً)."""
    return os.path.join(APP_DIR, "yt-dlp.exe")


def ytdlp_command():
    """يفضّل النسخة المستقلة yt-dlp.exe إن وُجدت، وإلا الوحدة المدمجة."""
    candidates = [ytdlp_exe(), os.path.join(_EXE_DIR, "yt-dlp.exe"),
                  os.path.join(os.path.dirname(os.path.abspath(__file__)), "yt-dlp.exe")]
    for exe in candidates:
        if os.path.isfile(exe) and os.path.getsize(exe) > 1_000_000:
            return [exe]
    if getattr(sys, "frozen", False):
        raise RuntimeError("محرك التحميل غير موجود؛ أعد تثبيت الحزمة الكاملة")
    return YTDLP


def _http_get(url, timeout=15):
    req = urllib.request.Request(url, headers={"User-Agent": "MyPlyr/1.0"})
    return urllib.request.urlopen(req, timeout=timeout)


def check_ytdlp_update():
    """يقارن إصدار yt-dlp الحالي مع آخر إصدار (مصادر متعددة مع بدائل)."""
    try:
        out = subprocess.run(ytdlp_command() + ["--version"], capture_output=True,
                             text=True, timeout=30,
                             creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
        local = (out.stdout or "").strip().splitlines()
        if not local:
            return None
        local_v = local[-1].strip()
        remote_v = None
        # 1) واجهة GitHub
        for api_url_ in ("https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest",
                         "https://api.github.com/repos/yt-dlp/yt-dlp/tags"):
            try:
                with _http_get(api_url_, 10) as up:
                    data = json.loads(up.read().decode("utf-8"))
                if isinstance(data, list):
                    data = data[0] if data else {}
                rv = (data.get("tag_name") or data.get("name") or "").lstrip("v")
                if rv and rv[0].isdigit():
                    remote_v = rv
                    break
            except Exception:
                continue
        # 2) بديل: آخر سطر من صفحة الإصدارات
        if not remote_v:
            try:
                with _http_get("https://github.com/yt-dlp/yt-dlp/releases/latest", 10) as up:
                    final_url = up.geturl() or ""
                rv = final_url.rstrip("/").split("/")[-1].lstrip("v")
                if rv and rv[0].isdigit():
                    remote_v = rv
            except Exception:
                pass
        if not remote_v:
            return None
        def vkey(v):
            parts = []
            for seg in re.split(r"[.\-_]", v):
                if seg.isdigit():
                    parts.append((0, int(seg), ""))
                else:
                    parts.append((1, 0, seg))
            return parts
        return {"local": local_v, "remote": remote_v,
                "update_available": vkey(remote_v) > vkey(local_v)}
    except Exception:
        return None


def download_ytdlp_update(progress=None):
    """ينزّل yt-dlp.exe الجديد لمجلد بيانات البرنامج ثم يبدّله بأمان."""
    exe = ytdlp_exe()
    tmp = exe + ".new"
    last_err = None
    for url in YTDLP_UPDATE_URLS:
        try:
            with _http_get(url, 60) as up, open(tmp, "wb") as fh:
                total = int(up.headers.get("Content-Length") or 0)
                done = 0
                while True:
                    chunk = up.read(256 * 1024)
                    if not chunk:
                        break
                    fh.write(chunk)
                    done += len(chunk)
                    if progress and total:
                        progress(done, total)
            # فحص سريع: الملف لازم يكون تنفيذي بحجم معقول ويطبع إصدار
            if os.path.getsize(tmp) < 5_000_000:
                raise IOError("حجم الملف غير صحيح")
            test = subprocess.run([tmp, "--version"], capture_output=True, text=True,
                                  timeout=30,
                                  creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
            new_v = (test.stdout or "").strip().splitlines()
            if not new_v:
                raise IOError("الملف المنزّل لا يعمل")
            old = exe + ".old"
            if os.path.exists(old):
                try:
                    os.remove(old)
                except OSError:
                    pass
            if os.path.exists(exe):
                os.replace(exe, old)
            os.replace(tmp, exe)
            st = load_state()
            st["ytdlp_version"] = new_v[-1].strip()
            save_state(st)
            return {"ok": True, "version": st["ytdlp_version"]}
        except Exception as e:
            last_err = e
            continue
        finally:
            try:
                if os.path.exists(tmp) and not os.path.exists(exe + ".new"):
                    pass
            except OSError:
                pass
    try:
        if os.path.exists(tmp):
            os.remove(tmp)
    except OSError:
        pass
    return {"error": f"فشل التنزيل: {last_err}"}


def ytdlp_autocheck_worker():
    """فحص دوري خلفي كل 6 ساعات: ينزّل التحديث تلقائياً إذا توفر."""
    while True:
        info = check_ytdlp_update()
        if info and info.get("update_available"):
            res = download_ytdlp_update()
            st = load_state()
            st["ytdlp_last_check"] = time.strftime("%Y-%m-%d %H:%M")
            st["ytdlp_check_result"] = ("updated:" + str(res.get("version"))
                                        if res.get("ok") else "failed:" + str(res.get("error"))[:120])
            save_state(st)
        else:
            st = load_state()
            st["ytdlp_last_check"] = time.strftime("%Y-%m-%d %H:%M")
            st["ytdlp_check_result"] = ("up-to-date:" + info["local"]) if info else "check-failed"
            save_state(st)
        time.sleep(6 * 3600)

# ---------------------------------------------------------------- IPTV (IPTV)
IPTV_USER = ""
IPTV_PASS = ""
DEFAULT_HOSTS = []  # add your own mirror hosts here
SOCKS_PROXY = ("127.0.0.1", 40000)  # WARP proxy mode إن وجد
_UA_BROWSER = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                "(KHTML, like Gecko) Chrome/124.0 Safari/537.36")


# ---------------------------------------------------------------- socks helper
def _socks_request(host, port, path, hostname, timeout=10, https=False):
    """طلب HTTP عبر SOCKS5 المحلي (WARP proxy mode) — مسار مختبر."""
    import socks
    s = socks.socksocket()
    s.set_proxy(socks.SOCKS5, *SOCKS_PROXY)
    s.settimeout(timeout)
    try:
        s.connect((host, port))
        if https:
            import ssl
            ctx = ssl.create_default_context()
            s = ctx.wrap_socket(s, server_hostname=hostname)
        s.sendall(f"GET {path} HTTP/1.1\r\nHost: {hostname}\r\nUser-Agent: MyPlyr/1.0\r\nConnection: close\r\n\r\n".encode())
        buf = b""
        while len(buf) < 8_000_000:
            c = s.recv(65536)
            if not c:
                break
            buf += c
        head, _, body = buf.partition(b"\r\n\r\n")
        status = int(head.split(b" ")[1]) if b" " in head else 0
        if b"chunked" in head.lower():
            out, rest = b"", body
            while True:
                nl = rest.find(b"\r\n")
                if nl < 0:
                    break
                try:
                    sz = int(rest[:nl], 16)
                except ValueError:
                    break
                if sz == 0:
                    break
                out += rest[nl + 2: nl + 2 + sz]
                rest = rest[nl + 2 + sz + 2:]
            body = out
        return status, body
    finally:
        try:
            s.close()
        except Exception:
            pass


def http_get_via_socks(url, timeout=10):
    p = urllib.parse.urlparse(url)
    path = (p.path or "/") + (("?" + p.query) if p.query else "")
    return _socks_request(p.hostname, p.port or 80, path, p.hostname,
                          timeout=https_default_timeout(timeout), https=(p.scheme == "https"))


def https_default_timeout(t):
    return t


_PROBE_UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
             "(KHTML, like Gecko) Chrome/126.0 Safari/537.36")
_PROBE_CACHE: dict = {}
_SUB_MEM_CACHE: dict = {}


def _ffmpeg_probe(url: str, timeout: int = 25, headers=None) -> dict:
    """يقرأ خصائص الوسائط بـffmpeg: الكودك، الدقة، الإطارات، البتريت، **ومسارات الترجمة المدمجة**.

    البانل ما بيعطي قائمة ترجمات (تحققنا: لا يوجد مفتاح subtitles) — لكن ملفات الحلقات MKV
    فيها مسار subrip مدمج، وهون نكتشفه ونعدّه حتى يستخرجه المشغّل.
    """
    url = (url or "").strip()
    local_path = _resolve_local_media_ref(url, allow_raw_path=True)
    is_local = bool(local_path)
    if not is_local and (not url or url.startswith("/")):
        return {"ok": False, "error": "رابط غير صالح"}
    target = local_path if is_local else url
    cache_key = ("file:" + _local_file_cache_sig(local_path)) if is_local else url
    now = time.time()
    hit = _PROBE_CACHE.get(cache_key)
    if hit and now - hit[0] < 900:
        cached = dict(hit[1])
        if is_local:
            try:
                import myplyr_sub_media as smm
                sidecar = smm.find_subtitle_file(local_path)
                if sidecar:
                    cached["sidecar"] = os.path.basename(sidecar)
                else:
                    cached.pop("sidecar", None)
            except Exception:
                pass
        return cached
    ff = find_ffmpeg() or provision_ffmpeg()
    if not ff:
        return {"ok": False, "error": "ffmpeg غير متوفر"}
    if is_local:
        cmd = [ff, "-hide_banner", "-i", target]
    else:
        p = urllib.parse.urlparse(target)
        eff_hdrs = _lookup_stream_headers(target, extra=headers)
        if "Referer" not in eff_hdrs and p.scheme in ("http", "https") and p.netloc:
            eff_hdrs["Referer"] = f"{p.scheme}://{p.netloc}/"
        cmd = [ff, "-hide_banner"] + _ffmpeg_header_args(eff_hdrs, default_ua=_PROBE_UA) + ["-i", target]
    try:
        r = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout, errors="replace",
                           creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
    except Exception as e:                               # noqa: BLE001
        return {"ok": False, "error": str(e)}
    txt = r.stderr or ""
    # v7.17: فشل ffmpeg (اتصال محجوب 551 / خطأ شبكة) ما ينعتبر «ملف بلا مسارات» —
    # كان بيرجّع ok=True بقوائم فاضية فتقول الواجهة «لا يوجد ترجمة مدمجة» وهوش.
    if "Stream #0:" not in txt:
        last = ""
        for _ln in txt.splitlines():
            if _ln.strip():
                last = _ln.strip()
        return {"ok": False, "error": (last or "تعذّر قراءة الملف من المصدر")[:140]}
    out: dict = {"ok": True, "duration": 0.0, "bitrate": 0, "video": {}, "audio": [], "subs": []}
    m = re.search(r"Duration:\s*(\d+):(\d+):(\d+(?:\.\d+)?)", txt)
    if m:
        out["duration"] = int(m.group(1)) * 3600 + int(m.group(2)) * 60 + float(m.group(3))
    m = re.search(r"bitrate:\s*(\d+)\s*kb/s", txt)
    if m:
        out["bitrate"] = int(m.group(1))
    lines = txt.splitlines()
    for pos, raw in enumerate(lines):
        line = raw.strip()
        if not line.startswith("Stream #"):
            continue
        idx = re.search(r"Stream #0:(\d+)", line)
        index = int(idx.group(1)) if idx else -1
        lang = re.search(r"Stream #0:\d+(?:\[[^\]]*\])?\((\w{2,3})\)", line)
        if "Video:" in line:
            codec = re.search(r"Video:\s*([A-Za-z0-9_\-]+)", line)
            res = re.search(r"(\d{2,5})x(\d{2,5})", line)
            fps = re.search(r"([\d.]+)\s*fps", line)
            profile = re.search(r"\(([^)]+)\)", line.split("Video:", 1)[1]) if "Video:" in line else None
            out["video"] = {
                "index": index,
                "codec": codec.group(1) if codec else "",
                "width": int(res.group(1)) if res else 0,
                "height": int(res.group(2)) if res else 0,
                "fps": float(fps.group(1)) if fps else 0.0,
                "profile": profile.group(1) if profile else "",
            }
        elif "Audio:" in line:
            codec = re.search(r"Audio:\s*([A-Za-z0-9_\-]+)", line)
            ch = re.search(r"stereo|mono|5\.1|7\.1", line)
            hz = re.search(r"(\d{4,6})\s*Hz", line)
            out["audio"].append({
                "index": index, "lang": lang.group(1) if lang else "",
                "codec": codec.group(1) if codec else "",
                "channels": ch.group(0) if ch else "",
                "hz": int(hz.group(1)) if hz else 0,
            })
        elif "Subtitle:" in line:
            codec_m = re.search(r"Subtitle:\s*([A-Za-z0-9_\-]+)", line)
            codec = codec_m.group(1) if codec_m else ""
            title = ""
            for follow in lines[pos + 1:pos + 6]:
                if follow.lstrip().startswith("Stream #"):
                    break
                tm = re.match(r"^\s*title\s*:\s*(.+)$", follow, re.IGNORECASE)
                if tm:
                    title = tm.group(1).strip()
                    break
            out["subs"].append({
                "index": index,
                "lang": (lang.group(1) if lang else "und"),
                "codec": codec,
                "title": title,
                "bitmap": _is_bitmap_sub_codec(codec),
            })
    if is_local:
        try:
            import myplyr_sub_media as smm
            sidecar = smm.find_subtitle_file(local_path)
            if sidecar:
                out["sidecar"] = os.path.basename(sidecar)
        except Exception:
            pass
    _PROBE_CACHE[cache_key] = (now, out)
    if not is_local:
        try:                                                 # بدّل استخراج الترجمة بالخلفية فوراً
            text_subs = [s for s in out.get("subs", []) if not s.get("bitmap") and int(s.get("index", -1)) >= 0]
            pick = next((s for s in text_subs if str(s.get("lang", "")).lower() in ("ar", "ara", "arb")), None)
            if pick is None and text_subs:
                pick = text_subs[0]
            if pick is not None:
                _sub_job_start(url, int(pick["index"]))
        except Exception:                                    # noqa: BLE001
            pass
    return out


_SPEED_NO_PROXY = urllib.request.build_opener(urllib.request.ProxyHandler({}))


def _speed_get(url: str, timeout: int = 12, rng: str = ""):
    """طلب واحد بلا بروكسي (نفس منطق curl --noproxy) — يرجّع الاستجابة مفتوحة."""
    p = urllib.parse.urlparse(url)
    headers = {"User-Agent": _PROBE_UA, "Accept": "*/*",
               "Referer": f"{p.scheme}://{p.netloc}/", "Connection": "close"}
    if rng:
        headers["Range"] = rng
    req = urllib.request.Request(url, headers=headers)
    return _SPEED_NO_PROXY.open(req, timeout=timeout)


def _speed_test_url(url: str, seconds: float = 6.0, cap: int = 24 * 1024 * 1024) -> dict:
    """TTFB + سرعة نقل فعلية من رابط واحد (نفس منهج SpeedTest بنسخة الأندرويد)."""
    t0 = time.time()
    got, ttfb, code, ctype = 0, 0.0, 0, ""
    try:
        with _speed_get(url, timeout=12, rng=f"bytes=0-{cap}") as r:
            ttfb = time.time() - t0
            code = getattr(r, "status", 0) or 0
            ctype = r.headers.get("Content-Type", "") or ""
            deadline = time.time() + seconds
            while True:
                chunk = r.read(256 * 1024)
                if not chunk:
                    break
                got += len(chunk)
                if got >= cap or time.time() > deadline:
                    break
    except Exception as e:                                # noqa: BLE001
        return {"ok": False, "error": str(e)[:110], "bytes": got,
                "ttfb_ms": round(ttfb * 1000)}
    el = max(time.time() - t0 - ttfb, 0.02)
    return {"ok": got > 0, "ttfb_ms": round(ttfb * 1000), "bytes": got,
            "seconds": round(el, 2), "mbps": round((got * 8 / 1e6) / el, 2),
            "code": code, "ctype": ctype.split(";")[0],
            "error": "" if got else "لا بيانات"}


def _speed_resolve(url: str) -> str:
    """لو الرابط قائمة HLS نرجّع أول مقطع حقيقي بدل ما نقيس ملف نص صغير."""
    low = url.lower().split("?")[0]
    if not low.endswith((".m3u8", ".m3u")):
        return url
    try:
        with _speed_get(url, timeout=10) as r:
            txt = r.read(64 * 1024).decode("utf-8", "replace")
    except Exception:                                     # noqa: BLE001
        return url
    base = url.rsplit("/", 1)[0] + "/"
    for line in txt.splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        return urllib.parse.urljoin(base, line)
    return url


def _speed_on_host(media_url: str, host: str) -> str:
    """يعيد بناء رابط الوسائط نفسه على مضيف/مرآة ثانية (نفس المستخدم/المرور/المسار)."""
    p = urllib.parse.urlparse(media_url)
    return urllib.parse.urlunparse((p.scheme or "http", host, p.path, "", p.query, ""))


def _speed_ping(url: str, tries: int = 2) -> int:
    """أقل زمن استجابة (ms) لطلب صغير — بيشتغل حتى لو حسابك محجوز بالبث."""
    best = 0
    for _ in range(tries):
        t0 = time.time()
        try:
            with _speed_get(url, timeout=10) as r:
                r.read(4096)
        except Exception:                                 # noqa: BLE001
            continue
        ms = round((time.time() - t0) * 1000)
        best = ms if not best else min(best, ms)
    return best


def speed_test(media_url: str = "", need_kbps: int = 0, seconds: float = 5.0) -> dict:
    """قياس سرعه النت الحقيقية + جوده سيرفر الاشتراك.

    1) سرعه النت العامة: تنزيل من شبكه Cloudflare (مستقل عن الاشتراك).
    2) استجابه سيرفرات اشتراكك: أقل TTFB لكل مضيف/مرآه (بنداء API صغير،
       بيشتغل حتى لو الحساب مشغول بالبث لان max_connections=1).
    3) سرعه مسار الفيديو نفسه: محاوله Range على رابط الوسائط؛ لو البانل
       رفض (401 = الحساب محجوز للبث الحالي) بنقولها صريح بدل رقم كاذب.
    """
    media_url = (media_url or "").strip()
    st = load_state()
    subs = get_subs(st)
    try:
        active = int(st.get("iptv_active") or 0)
    except Exception:                                     # noqa: BLE001
        active = 0
    cur_sub = subs[active] if 0 <= active < len(subs) else (subs[0] if subs else {})
    out: dict = {"ok": True, "at": round(time.time()), "internet": {}, "servers": [],
                 "media": {}, "verdict": "", "note": ""}

    # 1) سرعه النت العامة
    for probe_url, label in (
        ("https://speed.cloudflare.com/__down?bytes=25000000", "cloudflare"),
        ("https://speed.hetzner.de/100MB.bin", "hetzner"),
    ):
        r = _speed_test_url(probe_url, seconds=seconds, cap=24 * 1024 * 1024)
        if r.get("ok"):
            r["source"] = label
            out["internet"] = r
            break
        out["internet"] = r

    # 2) سيرفرات الاشتراك (TTFB)
    user = urllib.parse.quote(str(cur_sub.get("user") or ""))
    pw = urllib.parse.quote(str(cur_sub.get("pass") or ""))
    hosts, cur_host = [], ""
    if media_url:
        try:
            cur_host = urllib.parse.urlparse(media_url).netloc
        except Exception:                                 # noqa: BLE001
            cur_host = ""
    preset_hosts = []
    for psub in _default_subs(st):
        if (psub.get("name") or "") == (cur_sub.get("name") or ""):
            preset_hosts = psub.get("hosts") or []
            break

    def _norm(h):
        h = str(h or "").split("://")[-1].strip()
        return h[:-3] if h.endswith(":80") else h

    cur_norm = _norm(cur_host)
    for h in [cur_host, cur_sub.get("host"),
              *(cur_sub.get("hosts") or []), *preset_hosts]:
        h = _norm(h)
        if h and h not in [x["host"] for x in hosts]:
            hosts.append({"host": h, "primary": h == cur_norm})
    for c in hosts[:4]:
        api = f"http://{c['host']}/player_api.php?username={user}&password={pw}"
        c["ttfb_ms"] = _speed_ping(api)
        c["ok"] = bool(c["ttfb_ms"])
        out["servers"].append(c)
    live_srv = [s for s in out["servers"] if s.get("ok")]
    if live_srv:
        out["servers"].sort(key=lambda s: s["ttfb_ms"])

    # 3) سرعه مسار الفيديو
    if media_url:
        mr = _speed_test_url(_speed_resolve(media_url), seconds=4.0, cap=12 * 1024 * 1024)
        mr["host"] = cur_host
        out["media"] = mr
        if not mr.get("ok"):
            err = str(mr.get("error") or "")
            if "401" in err:
                out["media"]["note"] = "الحساب محجوز للبث الحاليّ (اتصال واحد) — الرقم ما بينقاس وقت التشغيل"
            else:
                out["media"]["note"] = err[:80]

    # 4) الحكم
    net = out["internet"].get("mbps") or 0
    if net and need_kbps:
        ratio = (net * 1000) / max(need_kbps, 1)
        if ratio >= 3:
            out["verdict"] = f"ممتاز — النت أسرع من الفيديو {ratio:.0f}× (البتريت {int(need_kbps)} kbps)"
        elif ratio >= 1.6:
            out["verdict"] = f"يكفي — هامش {ratio:.1f}× فوق بتريت الفيديو"
        elif ratio >= 1.15:
            out["verdict"] = f"على الحدّ — هامش {ratio:.1f}× فقط، أي مشاركة تحميل بتقطّع"
        else:
            out["verdict"] = f"غير كافٍ — النت أقل من بتريت الفيديو ({int(need_kbps)} kbps) → تقطيع متوقّع"
    elif net:
        out["verdict"] = "قياس النت تم — بس البتريت مش معروف لهذه الحلقة"
    else:
        out["ok"] = False
        out["verdict"] = "تعذّر قياس سرعة النت"
    if out["media"].get("note") and not out["media"].get("ok"):
        out["note"] = out["media"]["note"]
    out["current_mbps"] = net
    out["current_ttfb"] = (live_srv[0]["ttfb_ms"] if live_srv else 0)
    return out


_SUBCAT = "https://www.subtitlecat.com"


def _http_text(url: str, timeout: int = 25, limit: int = 3 * 1024 * 1024) -> str:
    """نص صفحة/ملف بلا بروكسي مع تخمين الترميز (العربي غالباً cp1256 أو utf-8)."""
    try:
        with _speed_get(url, timeout=timeout) as r:
            raw = r.read(limit)
    except Exception:                                    # noqa: BLE001
        return ""
    for enc in ("utf-8-sig", "cp1256", "latin-1"):
        try:
            return raw.decode(enc)
        except UnicodeDecodeError:
            continue
    return raw.decode("utf-8", "replace")


def _parse_ep_title(title: str, season: str = "", ep: str = ""):
    """يستخرج (اسم المسلسل، الموسم، الحلقة) من عنوان زي «EN - Dexter: Resurrection (2025) (US) — م2»."""
    t = str(title or "")
    m = re.search(r"[Ss](\d{1,2})\s*[._ ]?[Ee](\d{1,3})", t)
    if m:
        season = season or m.group(1)
        ep = ep or m.group(2)
    _rg = re.match(r"^\s*([A-Za-z0-9._\-]{2,20})\s*-\s+(.+)$", t)
    if _rg and (_rg.group(1).upper().endswith("SUBS") or _rg.group(1).isupper()):
        t = _rg.group(2)
    name = re.sub(r"^\s*(?:[A-Za-z]{2,3}\s*[|\-–]\s*)", "", t)
    name = re.split(r"\s*[—–]\s*|\s*-\s*(?:S\d|م\d)", name)[0]
    name = re.sub(r"\(\s*\d{4}\s*\)|\(\s*[A-Za-z]{2,4}\s*\)", " ", name)
    name = re.sub(r"[._]+", " ", name)
    name = re.sub(r"\s{2,}", " ", name).strip(" -—|")
    return name, str(season or ""), str(ep or "")


def _srt_to_vtt(text: str) -> str:
    """SRT/ASS → WebVTT (يشيل أرقام الأسطر ووسوم التنسيق)."""
    t = (text or "").replace("\r\n", "\n").replace("\r", "\n").lstrip("\ufeff")
    if t.lstrip().upper().startswith("WEBVTT"):
        return t
    out = ["WEBVTT", ""]
    for line in t.split("\n"):
        if re.fullmatch(r"\s*\d+\s*", line):
            continue
        line = re.sub(r"(\d{2}:\d{2}:\d{2}),(\d{3})", r"\1.\2", line)
        line = re.sub(r"</?font[^>]*>|<\{?[^>]*>", "", line, flags=re.I)
        line = re.sub(r"\{\\[^}]*\}", "", line)
        out.append(line)
    return "\n".join(out).strip() + "\n"


def subs_online(title: str, season: str = "", ep: str = "", lang: str = "ar", limit: int = 8) -> dict:
    """ترجمة عربية من الإنترنت (subtitlecat) — بلا مفتاح ولا حساب.

    بحث باسم المسلسل + SxxExx، ثم يجيب رابط ملف الترجمة باللغة المطلوبة.
    """
    from html import unescape as _unesc
    name, season, ep = _parse_ep_title(title, season, ep)
    if not name:
        return {"ok": False, "error": "ما في عنوان واضح للبحث"}
    if season.isdigit() and ep.isdigit():
        q = f"{name} S{int(season):02d}E{int(ep):02d}"
    else:
        q = name
    page = _http_text(f"{_SUBCAT}/index.php?search={urllib.parse.quote_plus(q)}")
    if not page:
        return {"ok": False, "error": "ما وصلنا لموقع الترجمات (شبكة/حجب)", "query": q}
    rows = re.findall(r'href="(subs/[^"]+?\.html)"[^>]*>([^<]{0,160})</a>', page)
    if not rows:
        return {"ok": False, "error": "ما لقيت نتائج", "query": q}
    wanted = f"s{int(season):02d}e{int(ep):02d}" if (season.isdigit() and ep.isdigit()) else ""
    seen, pages = set(), []
    for href, label in rows:
        u = f"{_SUBCAT}/{href.lstrip('/')}"
        if u in seen:
            continue
        seen.add(u)
        key = _unesc(label).lower().replace(".", "").replace(" ", "")
        score = 0
        if wanted and wanted in key:
            score += 2
        if "1080p" in key:
            score += 1
        pages.append((score, u, _unesc(label).strip()[:110]))
    pages.sort(key=lambda x: -x[0])
    results = []
    for score, u, label in pages[:5]:
        h = _http_text(u, timeout=20)
        if not h:
            continue
        langs = sorted({m.lower() for m in re.findall(r"-([a-z]{2}(?:-[A-Z]{2})?)\.srt", h)})
        m = re.search(r'href="(/subs/[^"]+-' + re.escape(lang) + r'\.srt)"', h) or \
            re.search(r'href="(subs/[^"]+-' + re.escape(lang) + r'\.srt)"', h)
        if m:
            results.append({"label": label, "langs": langs[:12],
                            "srt": f"{_SUBCAT}/{m.group(1).lstrip('/')}"})
        if len(results) >= 3:
            break
    if not results:
        return {"ok": False, "error": f"ما لقيت ترجمة ({lang}) لهذي الحلقة", "query": q}
    return {"ok": True, "query": q, "lang": lang, "results": results}


def subs_fetch_srt(url: str) -> dict:
    """ينزّل ملف الترجمة ويحوّله WebVTT (مصدر subtitlecat فقط)."""
    url = (url or "").strip()
    if not url.startswith(_SUBCAT + "/"):
        return {"ok": False, "error": "مصدر غير مسموح"}
    txt = _http_text(url, timeout=40)
    if "-->" not in txt:
        return {"ok": False, "error": "الملف ما فيه ترجمة صالحة"}
    vtt = _srt_to_vtt(txt)
    return {"ok": True, "vtt": vtt, "cues": vtt.count("-->")}


_LANG_AR = {"ar": "العربية", "ara": "العربية", "en": "الإنجليزية", "eng": "الإنجليزية",
            "fr": "الفرنسية", "fre": "الفرنسية", "tr": "التركية", "tur": "التركية",
            "es": "الإسبانية", "spa": "الإسبانية", "und": "غير محددة"}

# استخراج الترجمة من ملف بعيد بياخد ~دقيقتين (ffmpeg لازم يمرّ على أغلب الملف):
# منعملو بمهمة خلفية + كاش على القرص، وبنبدأها تلقائياً أول ما نكتشف مسار ترجمة.
_SUB_JOBS: dict = {}


def _sub_paths(url: str, index: int):
    h = hashlib.md5(f"{url}|{index}".encode("utf-8")).hexdigest()[:16]
    d = os.path.join(CACHE_DIR, "subs")
    try:
        os.makedirs(d, exist_ok=True)
    except Exception:                                    # noqa: BLE001
        pass
    return h, os.path.join(d, h + ".vtt")


def _sub_job_run_inner(key: str, url: str, index: int, path: str) -> None:
    ff = find_ffmpeg() or provision_ffmpeg()
    job = _SUB_JOBS.setdefault(key, {})
    if not ff:
        job.update(state="error", error="ffmpeg غير متوفر")
        return
    p = urllib.parse.urlparse(url)
    cmd = [ff, "-hide_banner", "-loglevel", "error", "-user_agent", _PROBE_UA,
           "-referer", f"{p.scheme}://{p.netloc}/", "-i", url,
           "-map", f"0:{index}", "-f", "webvtt", "-y", path]
    try:
        subprocess.run(cmd, capture_output=True, timeout=3600,
                       creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
    except Exception as e:                               # noqa: BLE001
        job.update(state="error", error=str(e))
        return
    if os.path.exists(path) and os.path.getsize(path) > 16:
        job.update(state="done", path=path)
    else:
        job.update(state="error", error="فشل استخراج الترجمة من الملف")


def _sub_start_pending() -> None:
    """v7.16: شغّل أول مهمة مؤجلة بعد ما يخلص الاستخراج الحالي."""
    if any(j.get("state") == "running" for j in _SUB_JOBS.values()):
        return
    for k, j in list(_SUB_JOBS.items()):
        if j.get("state") == "pending":
            j["state"] = "running"
            j["started"] = time.time()
            threading.Thread(target=_sub_job_run,
                             args=(k, j["url"], j["index"], j["path"]), daemon=True).start()
            break


def _sub_job_run(key: str, url: str, index: int, path: str) -> None:
    try:
        _sub_job_run_inner(key, url, index, path)
    finally:
        _sub_start_pending()


def _sub_job_start(url: str, index: int) -> dict:
    """يبدأ (أو يعيد) مهمة استخراج — idempotent، ما بتتكرر لنفس الملف/المسار."""
    key, path = _sub_paths(url, index)
    if os.path.exists(path) and os.path.getsize(path) > 16:
        return {"key": key, "state": "done", "path": path}
    job = _SUB_JOBS.get(key)
    if job and job.get("state") == "running":
        return job
    for _j in _SUB_JOBS.values():
        if _j.get("state") == "running":
            # v7.16: ما نرجّع مهمة حلقة تانية — الواجهة تنتظر مفتاحها هي
            job = {"key": key, "state": "pending", "started": time.time(),
                   "path": path, "index": index, "url": url}
            _SUB_JOBS[key] = job
            return job
    job = {"key": key, "state": "running", "started": time.time(), "path": path,
           "index": index, "url": url}
    _SUB_JOBS[key] = job
    threading.Thread(target=_sub_job_run, args=(key, url, index, path), daemon=True).start()
    return job


def _read_sidecar_as_vtt(video_path: str) -> dict:
    try:
        import myplyr_sub_media as smm
        sp = smm.find_subtitle_file(video_path)
    except Exception as e:                              # noqa: BLE001
        return {"ok": False, "error": str(e)}
    if not sp or not os.path.isfile(sp):
        return {"ok": False, "error": "لا يوجد ملف ترجمة مرفق"}
    try:
        with open(sp, "rb") as fh:
            raw = fh.read()
        text = myplyr_stremio.decode_subtitle_bytes(raw, lang="ar")
        vtt, _srt, _cues = myplyr_stremio.subtitle_to_vtt(text)
        if not vtt or "-->" not in vtt:
            vtt = _srt_to_vtt(text)
        if not vtt or "-->" not in vtt:
            return {"ok": False, "error": "ملف الترجمة المرفق فارغ أو تالف"}
        return {"ok": True, "cached": False, "sidecar": True,
                "name": os.path.basename(sp), "vtt": vtt}
    except Exception as e:                              # noqa: BLE001
        return {"ok": False, "error": str(e)}


def extract_subtitle(url: str, index: int, timeout: int = 240) -> dict:
    """يعطي الترجمة جاهزة إن كانت بالكاش، وإلا يستخرجها مباشرة للملف المحلي أو يبلّش مهمة للرابط البعيد."""
    url = (url or "").strip()
    local_path = _resolve_local_media_ref(url, allow_raw_path=True)
    if local_path:
        if index == -3:
            return _read_sidecar_as_vtt(local_path)
        if index < 0:
            return {"ok": False, "error": "طلب غير صالح"}
        key, path = _sub_paths("file:" + _local_file_cache_sig(local_path), index)
        if os.path.exists(path) and os.path.getsize(path) > 16:
            try:
                with open(path, encoding="utf-8", errors="replace") as fh:
                    return {"ok": True, "cached": True, "key": key, "vtt": fh.read()}
            except Exception as e:                       # noqa: BLE001
                return {"ok": False, "error": str(e)}
        ff = find_ffmpeg() or provision_ffmpeg()
        if not ff:
            return {"ok": False, "error": "ffmpeg غير متوفر"}
        tmp_path = path + f".tmp.{secrets.token_hex(4)}.vtt"
        cmd = [ff, "-nostdin", "-hide_banner", "-loglevel", "error", "-i", local_path,
               "-map", f"0:{index}", "-f", "webvtt", "-y", tmp_path]
        try:
            r = subprocess.run(cmd, capture_output=True, text=True,
                               timeout=min(45, max(5, int(timeout))), errors="replace",
                               creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
            if os.path.exists(tmp_path) and os.path.getsize(tmp_path) > 16:
                os.replace(tmp_path, path)
                with open(path, encoding="utf-8", errors="replace") as fh:
                    return {"ok": True, "cached": False, "key": key, "vtt": fh.read()}
            err = (r.stderr or "").strip()
            return {"ok": False, "error": (err[-160:] if err else "فشل استخراج الترجمة من الملف")}
        except Exception as e:                           # noqa: BLE001
            return {"ok": False, "error": str(e)}
        finally:
            try:
                if os.path.exists(tmp_path):
                    os.remove(tmp_path)
            except OSError:
                pass

    if not url or url.startswith("/") or index < 0:
        return {"ok": False, "error": "طلب غير صالح"}
    key, path = _sub_paths(url, index)
    if os.path.exists(path) and os.path.getsize(path) > 16:
        try:
            return {"ok": True, "cached": True, "key": key,
                    "vtt": open(path, encoding="utf-8", errors="replace").read()}
        except Exception as e:                           # noqa: BLE001
            return {"ok": False, "error": str(e)}
    job = _sub_job_start(url, index)
    return {"ok": False, "pending": True, "key": key,
            "elapsed": round(time.time() - (job.get("started") or time.time()), 1)}


def subtitle_status(key: str) -> dict:
    job = _SUB_JOBS.get(key)
    if not job:
        # ممكن المهمة خلصت بعد restart — ندوّر على الملف بالكاش
        d = os.path.join(CACHE_DIR, "subs")
        path = os.path.join(d, (key or "") + ".vtt")
        if key and os.path.exists(path) and os.path.getsize(path) > 16:
            return {"ok": True, "state": "done",
                    "vtt": open(path, encoding="utf-8", errors="replace").read()}
        return {"ok": False, "state": "unknown"}
    state = job.get("state") or "running"
    elapsed = round(time.time() - (job.get("started") or time.time()), 1)
    if state == "done":
        try:
            return {"ok": True, "state": "done", "elapsed": elapsed,
                    "vtt": open(job["path"], encoding="utf-8", errors="replace").read()}
        except Exception as e:                           # noqa: BLE001
            return {"ok": False, "state": "error", "error": str(e)}
    return {"ok": False, "state": state, "elapsed": elapsed, "error": job.get("error", "")}



def _vtt_to_cues_text(vtt: str) -> str:
    """يحوّل WebVTT المستخرج من الملف إلى SRT مقبول: يحذف الترويسة وإشارات <c> وأسطر NOTE.

    محرّك المزامنة يفهم SRT؛ والإزاحة تُحسب على نفس التوقيتات ثم تُطبَّق على الـVTT الأصلي.
    """
    out = []
    for line in (vtt or "").splitlines():
        s = line.strip()
        if not s or s.upper().startswith(("WEBVTT", "NOTE", "X-TIMESTAMP-MAP", "STYLE", "REGION")):
            continue
        if "-->" in s:
            s = re.sub(r"\s+(?:align|position|line|size|region|vertical|snapToLines)[:=][^\s]*", "", s)
            left, right = s.split("-->", 1)

            def _norm_time(token: str) -> str:
                token = token.strip()
                # WebVTT يستعمل النقطة للكسور وSRT الفاصلة — نطبّع الطرفين
                return re.sub(r"(\d{1,2}:\d{2}(?::\d{2})?)\.(\d{1,3})", r"\1,\2", token)

            s = _norm_time(left) + " --> " + _norm_time(right)
        else:
            s = re.sub(r"<[^>]+>", "", s)
        out.append(s)
    return "\n".join(out)


def sub_auto_sync(url: str, vtt: str, max_seconds: int = 600, progress=None) -> dict:
    """يقيس إزاحة/مقياس الترجمة آلياً بمطابقة بدايات الكلام في الصوت مع بدايات الجُمل.

    يعمل على رابط مباشر (ffmpeg يقرأ HTTP) أو مسار محلي. يعطي معامل المقياس (تصحيح
    معدل الإطارات) والإزاحة بالمللي ثانية مع رسالة عربية وتشخيص صحة التزامن.
    """
    url = (url or "").strip()
    if not url or not (vtt or "").strip():
        return {"ok": False, "error": "لازم فيديو + ترجمة محمّلة أولاً"}
    local_path = _resolve_local_media_ref(url, allow_raw_path=True)
    media_ref = local_path or url
    try:
        import myplyr_subtitle_sync as sse
        import myplyr_sub_media as smm
    except Exception as e:                          # noqa: BLE001
        return {"ok": False, "error": "وحدة المزامنة غير متوفرة: " + str(e)}

    cues = sse.parse_srt(_vtt_to_cues_text(vtt))
    if not cues:
        return {"ok": False, "error": "ما قدرنا نقرأ توقيتات الترجمة"}
    try:
        onsets = smm.detect_speech_onsets(media_ref, FFMPEG, max_seconds=max_seconds, progress=progress)
    except Exception as e:                          # noqa: BLE001
        return {"ok": False, "error": "تحليل الصوت فشل: " + str(e)[:200]}
    if not onsets:
        return {"ok": False, "error": "ما لقينا كلام واضح بالصوت (يمكن الموسيقى أو الصوت واطي)",
                "onsets": 0, "cues": len(cues)}

    res = sse.align_scale_and_offset(onsets, cues, current_offset_ms=0)
    diag = sse.diagnose(True, len(onsets),
                        float(res.get("scale") or 1.0), int(res.get("offset_ms") or 0),
                        int(res.get("matched_pairs") or 0), float(res.get("confidence") or 0.0))
    return {
        "ok": bool(res.get("found")),
        "scale": round(float(res.get("scale") or 1.0), 6),
        "offset_ms": int(res.get("offset_ms") or 0),
        "scale_changed": bool(res.get("scale_changed")),
        "matched_pairs": int(res.get("matched_pairs") or 0),
        "confidence": round(float(res.get("confidence") or 0.0), 3),
        "message": res.get("message") or "",
        "badge": diag.get("badge") or "",
        "detail": diag.get("detail") or "",
        "onsets": len(onsets),
        "cues": len(cues),
    }


def sub_merge(url: str, sub_text: str = "", lang: str = "ara", keep_existing_subs=None) -> dict:
    """يدمج الترجمة مع الفيديو بلا إعادة ترميز (copy) ويحفظ نسخة جديدة جانب الملف الأصلي.

    يعمل على الملفات المحلية فقط — الروابط البعيدة لازم تُنزَّل أولاً.
    """
    try:
        import myplyr_sub_media as smm
    except Exception as e:                          # noqa: BLE001
        return {"ok": False, "error": "وحدة الدمج غير متوفرة: " + str(e)}
    path = (url or "").strip()
    local_path = _resolve_local_media_ref(path, allow_raw_path=True)
    if local_path:
        path = local_path
    else:
        if path.startswith("/"):
            path = path[1:]
        if not path or path.startswith(("http://", "https://")):
            return {"ok": False, "error": "الدمج يحتاج ملفاً محلياً — نزّل الحلقة أولاً ثم ادمج"}
        if not os.path.exists(path):
            return {"ok": False, "error": "الملف غير موجود: " + os.path.basename(path)}
    if not smm.is_mux_supported_container(path):
        return {"ok": False, "error": "صيغة الملف ما بتقبل ترجمة مدمجة (" + os.path.splitext(path)[1] + ")"}
    srt_path = smm.find_subtitle_file(path)
    if sub_text and sub_text.strip():
        srt_path = os.path.splitext(path)[0] + ".srt"
        try:
            with open(srt_path, "w", encoding="utf-8") as fh:
                fh.write(_vtt_to_cues_text(sub_text) if "-->" in sub_text and "WEBVTT" in sub_text.upper() else sub_text)
        except Exception as e:                      # noqa: BLE001
            return {"ok": False, "error": "ما قدرنا نكتب ملف الترجمة: " + str(e)}
    if not srt_path or not os.path.exists(srt_path):
        return {"ok": False, "error": "ما لقينا ملف ترجمة جانب الفيديو — نزّل ترجمة أولاً"}
    base, ext = os.path.splitext(path)
    out_path = base + ".مدمج" + ext
    if keep_existing_subs is None:
        keep_existing_subs = ext.lower() == ".mkv"
    supports_keep = False
    try:
        import inspect
        supports_keep = "keep_existing_subs" in inspect.signature(smm.merge_subtitle_lossless).parameters
    except Exception:
        supports_keep = False
    if supports_keep and keep_existing_subs:
        res = smm.merge_subtitle_lossless(path, srt_path, out_path, FFMPEG, language=lang, keep_existing_subs=True)
        if not res.get("ok"):
            res = smm.merge_subtitle_lossless(path, srt_path, out_path, FFMPEG, language=lang, keep_existing_subs=False)
    else:
        res = smm.merge_subtitle_lossless(path, srt_path, out_path, FFMPEG, language=lang)
    if res.get("ok"):
        res["out_path"] = out_path
        res["size"] = os.path.getsize(out_path) if os.path.exists(out_path) else 0
        res["subtitle"] = os.path.basename(srt_path)
    return res


def media_probe(url: str, timeout: int = 12, headers=None) -> dict:
    """خصائص الوسائط الحالية للسيرفر — تغذّي لوحة «خصائص الفيديو» بالمشغّل.

    يعطي: المضيف، النوع (HLS/ملف)، الحجم الحقيقي (بطلب Range: bytes=0-0 وقراءة
    Content-Range — نفس أسلوب نسخة أندرويد)، ومتغيّرات HLS (الدقة/البتريت/الكودك)
    من `#EXT-X-STREAM-INF` حتى تُعرض الدقة الحقيقية لا المخمّنة.
    """
    url = (url or "").strip()
    if not url:
        return {"ok": False, "error": "لا يوجد رابط"}
    local_path = _resolve_local_media_ref(url, allow_raw_path=False)
    if local_path:
        return {
            "ok": True,
            "host": "ملف محلي",
            "scheme": "file",
            "content_type": mimetypes.guess_type(local_path)[0] or "video/mp4",
            "size": os.path.getsize(local_path),
            "kind": "file",
        }
    if url.startswith("/"):
        return {"ok": False, "error": "رابط محلي"}
    p = urllib.parse.urlparse(url)
    if not p.netloc:
        return {"ok": False, "error": "رابط غير صالح"}
    req_headers = {"User-Agent": _PROBE_UA, "Referer": f"{p.scheme}://{p.netloc}/",
                   "Accept": "*/*", "Range": "bytes=0-0"}
    req_headers.update(_lookup_stream_headers(url, extra=headers))
    out: dict = {"ok": True, "host": p.netloc, "scheme": p.scheme}
    body = b""
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers=req_headers),
                                    timeout=https_default_timeout(timeout)) as r:
            ct = (r.headers.get("Content-Type") or "").lower()
            cr = r.headers.get("Content-Range") or ""
            cl = (r.headers.get("Content-Length") or "").strip()
            out["content_type"] = ct
            size = None
            m = re.search(r"/(\d+)\s*$", cr)
            if m:
                size = int(m.group(1))
            elif cl.isdigit() and int(cl) > 1024:
                size = int(cl)
            out["size"] = size
            is_hls = ("mpegurl" in ct) or (".m3u8" in url.lower().split("?")[0])
            out["kind"] = "hls" if is_hls else "file"
            if is_hls:
                try:
                    body = r.read(262144)
                except Exception:                        # noqa: BLE001
                    body = b""
    except Exception as e:                               # noqa: BLE001
        return {"ok": False, "error": str(e), "host": p.netloc}
    if body:
        variants = []
        for line in body.decode("utf-8", "replace").splitlines():
            line = line.strip()
            if not line.startswith("#EXT-X-STREAM-INF"):
                continue
            res = re.search(r"RESOLUTION=(\d+)x(\d+)", line)
            bw = re.search(r"(?<!AVERAGE-)BANDWIDTH=(\d+)", line)
            avg = re.search(r"AVERAGE-BANDWIDTH=(\d+)", line)
            cod = re.search(r'CODECS="([^"]+)"', line)
            variants.append({
                "width": int(res.group(1)) if res else 0,
                "height": int(res.group(2)) if res else 0,
                "bandwidth": int(bw.group(1)) if bw else 0,
                "avg_bandwidth": int(avg.group(1)) if avg else 0,
                "codecs": cod.group(1) if cod else "",
            })
        out["variants"] = variants[:16]
    return out


def api_url(host, params, user=None, password=None):
    u = user if user is not None else get_creds()[0]
    pw = password if password is not None else get_creds()[1]
    q = urllib.parse.urlencode(dict(params, username=u, password=pw))
    return f"http://{host}/player_api.php?{q}"


def probe_host(host, user=None, password=None):
    """يفحص host: يتطلب auth==1. يجرّب مباشر ثم SOCKS (WARP)."""
    url = api_url(host, {"action": ""}, user=user, password=password)
    # 1) مباشر
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "MyPlyr/1.0"})
        up = urllib.request.urlopen(req, timeout=8)
        body = up.read()
        try:
            data = json.loads(body.decode("utf-8", "replace"))
            ui = data.get("user_info") or {}
            if ui.get("auth") in (1, "1") or str(ui.get("status", "")).lower() == "active":
                return {"host": host, "auth": True}
            return {"host": host, "auth": False}
        except Exception:
            pass
    except Exception:
        pass
    # 2) عبر WARP SOCKS المحلي (لو شغال)
    if _socks_alive():
        try:
            st, body = http_get_via_socks(url, timeout=10)
            if st == 200 and body:
                data = json.loads(body.decode("utf-8", "replace"))
                ui = data.get("user_info") or {}
                if ui.get("auth") in (1, "1") or str(ui.get("status", "")).lower() == "active":
                    return {"host": host, "auth": True}
                return {"host": host, "auth": False}
        except Exception:
            pass
    return None


def _socks_alive():
    try:
        with socket.create_connection(SOCKS_PROXY, timeout=2):
            return True
    except OSError:
        return False


def get_working_host(force=False):
    st = load_state()
    sub = active_sub(st)
    if not force:
        h = sub.get("host")
        if h:
            return h
    tried = []
    if sub.get("host"):
        tried.append(sub["host"])
    tried += [h for h in (sub.get("hosts") or []) if h not in tried]
    u = sub.get("user") or IPTV_USER
    pw = sub.get("pass") or IPTV_PASS
    for h in tried:
        r = probe_host(h, user=u, password=pw)
        if r and r["auth"]:
            st = load_state()
            subs = get_subs(st)
            i = active_index(st)
            if i < len(subs):
                subs[i]["host"] = h
                st["iptv_subs"] = subs
            # توافق خلفي مع الحقول المفردة
            st["iptv_host"], st["iptv_user"], st["iptv_pass"] = h, u, pw
            save_state(st)
            return h
    return None


def _fetch_json(url, timeout=15):
    """يجيب JSON: مباشر (مع gzip)، وإلا SOCKS. يتحمّل الردود المقطوعة بفك ترميز تكراري."""
    last = None
    for use_socks in (False, True):
        # لا نجرّب SOCKS إن لم يكن هناك نفق شغّال: كان خطؤه يطمس سبب الفشل الحقيقي
        if use_socks and not _socks_alive():
            continue
        try:
            if not use_socks:
                req = urllib.request.Request(url, headers={"User-Agent": "MyPlyr/1.0",
                                                           "Accept-Encoding": "gzip"})
                with urllib.request.urlopen(req, timeout=timeout) as up:
                    raw = up.read()
                    enc = (up.headers.get("Content-Encoding") or "").lower()
                    if "gzip" in enc:
                        try:
                            raw = gzip.decompress(raw)
                        except Exception:
                            pass
            else:
                st, raw = http_get_via_socks(url, timeout=timeout)
                if st != 200:
                    raise ValueError(f"socks status {st}")
            txt = raw.decode("utf-8", "replace")
            try:
                return json.loads(txt)
            except json.JSONDecodeError:
                # رد ضخم قطعه السيرفر — استرجع العناصر الكاملة فقط
                salvaged = _salvage_json_array(txt)
                if salvaged is not None and len(salvaged) > 0:
                    return salvaged
                raise
        except Exception as e:
            # نحتفظ بخطأ المحاولة المباشرة (الأصدق) ولا نستبدله بخطأ البروكسي
            if not use_socks or last is None:
                last = e
    raise last if last else IOError("fetch failed")


def _salvage_json_array(txt):
    """يفك عناصر مصفوفة JSON واحداً تلو الآخر ويتجاهل القطع الأخير."""
    t = txt.lstrip()
    if not t.startswith("["):
        return None
    dec = json.JSONDecoder()
    items, pos = [], 1
    while pos < len(t):
        while pos < len(t) and t[pos] in " \n\r\t,":
            pos += 1
        if pos >= len(t) or t[pos] == "]":
            break
        try:
            obj, end = dec.raw_decode(t, pos)
            items.append(obj)
            pos = end
        except json.JSONDecodeError:
            break
    return items


CACHE_DIR = os.path.join(APP_DIR, "cache")
CATALOG_ACTIONS = ("get_live_streams", "get_vod_streams", "get_series",
                   "get_live_categories", "get_vod_categories", "get_series_categories")
HEAVY_TIMEOUTS = {"get_vod_streams": 240, "get_series": 180, "get_live_streams": 120,
                  "get_vod_categories": 120, "get_series_categories": 120,
                  "get_live_categories": 90}
CATALOG_TTL = 24 * 3600
# حاويات يفهمها WebView2 مباشرة — الباقي يُمرَّر عبر ffmpeg إلى fMP4 (/remux)
BROWSER_EXTS = ("mp4", "m4v", "webm", "mov", "ogv")


def _cache_file(subname, action):
    safe = re.sub(r"[^A-Za-z0-9_.-]+", "_", str(subname or "sub")).strip("_") or "sub"
    return os.path.join(CACHE_DIR, f"{safe}__{action}.json")


def _disk_read(path, max_age=None):
    try:
        if not os.path.isfile(path):
            return None
        if max_age is not None and time.time() - os.path.getmtime(path) > max_age:
            return None
        with open(path, "r", encoding="utf-8") as fh:
            return json.load(fh)
    except Exception:
        return None


def _disk_write(path, data):
    try:
        os.makedirs(CACHE_DIR, exist_ok=True)
        tmp = path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as fh:
            json.dump(data, fh, ensure_ascii=False)
        os.replace(tmp, path)
    except Exception:
        pass


def _account_cache_scope(sub):
    hosts = sub.get("hosts")
    identity = [sub.get("name", ""), sorted(str(h) for h in hosts) if isinstance(hosts, list) and hosts else [str(sub.get("host", ""))], str(sub.get("user", "")), str(sub.get("pass", ""))]
    return hashlib.sha256(json.dumps(identity, ensure_ascii=True).encode("utf-8")).hexdigest()[:32]


_EPG_MEDIA = {}
_EPG_MEDIA_LOCK = threading.RLock()


def epg_start_archive(url):
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme not in ("http", "https") or not parsed.hostname:
        raise ValueError("رابط أرشيف غير صالح")
    token = secrets.token_urlsafe(24)
    now = time.monotonic()
    with _EPG_MEDIA_LOCK:
        for key, record in list(_EPG_MEDIA.items()):
            if record[1] < now:
                _EPG_MEDIA.pop(key, None)
        if len(_EPG_MEDIA) >= 128:
            _EPG_MEDIA.pop(next(iter(_EPG_MEDIA)))
        _EPG_MEDIA[token] = (url, now + 6 * 3600, _account_cache_scope(active_sub()))
    return {"url": "/epg-media/" + token, "live": False}


def _resolve_epg_media(token):
    if not re.fullmatch(r"[A-Za-z0-9_-]{16,128}", token):
        return None
    with _EPG_MEDIA_LOCK:
        record = _EPG_MEDIA.get(token)
        if not record or record[1] < time.monotonic() or record[2] != _account_cache_scope(active_sub()):
            return None
        return record[0]


def invalidate_after_restore():
    with _cache_lock:
        _api_cache.clear()
    myplyr_epg.clear_cache()
    myplyr_stremio.clear_imdb_cache()
    with _EPG_MEDIA_LOCK:
        _EPG_MEDIA.clear()


def xtream_call(action, extra=None, timeout=20):
    sub = active_sub()
    subname = sub.get("name") or "الاشتراك"
    account_scope = _account_cache_scope(sub)
    key = account_scope + "|" + action + "|" + json.dumps(extra or {}, sort_keys=True)
    with _cache_lock:
        hit = _api_cache.get(key)
        if hit and time.time() - hit[0] < 300:
            return hit[1]
    # كاش على القرص: قوائم الأفلام/المسلسلات ضخمة (50MB لأفلام some panels) فلا تُحمَّل كل مرة
    disk_path = _cache_file(account_scope, action)
    if action in CATALOG_ACTIONS and not extra:
        cached = _disk_read(disk_path, CATALOG_TTL)
        if cached is not None:
            with _cache_lock:
                _api_cache[key] = (time.time(), cached)
            return cached
    if action in ("get_short_epg", "get_simple_data_table"):
        host = sub.get("host") or next(iter(sub.get("hosts") or []), "")
        if not host:
            return {"error": "افتح قائمة القنوات أو اختر سيرفر الاشتراك أولاً"}
        url = api_url(host, dict({"action": action}, **(extra or {})), user=sub.get("user"), password=sub.get("pass"))
        try:
            data = _fetch_json(url, timeout=max(1, min(float(timeout) / 2, 4)))
            with _cache_lock:
                _api_cache[key] = (time.time(), data)
            return data
        except Exception:
            return {"error": "تعذّر جلب دليل البرامج؛ أعد المحاولة أو افحص دعم المزوّد"}
    timeout = HEAVY_TIMEOUTS.get(action, timeout)
    host = sub.get("host") or next(iter(sub.get("hosts") or []), "")
    if not host:
        return {"error": f"لا يمكن الوصول لأي سيرفر من اشتراك {subname}. فعّل VPN/شبكة الجوال أو أضف سيرفراً شغالاً من الإعدادات."}
    url = api_url(host, dict({"action": action}, **(extra or {})), user=sub.get("user") or IPTV_USER, password=sub.get("pass") or IPTV_PASS)
    last_err = None
    for attempt in range(2):
        try:
            data = _fetch_json(url, timeout=timeout)
            if isinstance(data, dict) and data.get("user_info", {}).get("auth") in (0, "0"):
                raise ValueError("auth rejected")
            if action in ("get_series", "get_vod_streams", "get_live_streams") and data == []:
                # البانل أحياناً يرجّع قائمة فاضية تحت الحمل — نعتبرها فشل حتى يعاد المحاولة ولا تتخزن
                raise ValueError("empty list")
            if action in CATALOG_ACTIONS and not extra and isinstance(data, list) and data:
                _disk_write(disk_path, data)
            with _cache_lock:
                _api_cache[key] = (time.time(), data)
            return data
        except Exception as e:
            last_err = e
            if attempt == 0:
                new_host = None
                for candidate in (sub.get("hosts") or []):
                    if candidate == host:
                        continue
                    probe = probe_host(candidate, user=sub.get("user") or IPTV_USER, password=sub.get("pass") or IPTV_PASS)
                    if probe and probe.get("auth"):
                        new_host = candidate
                        break
                if new_host and new_host != host:
                    host = new_host
                    url = api_url(host, dict({"action": action}, **(extra or {})), user=sub.get("user") or IPTV_USER, password=sub.get("pass") or IPTV_PASS)
                    continue
            break
    # محاولة أخيرة: أعد تحميل الرد بمهلة أطول (الردود الضخمة تحتاج وقتاً)
    try:
        data = _fetch_json(url, timeout=max(timeout * 2, 120))
        if action in CATALOG_ACTIONS and not extra and isinstance(data, list) and data:
            _disk_write(disk_path, data)
        with _cache_lock:
            _api_cache[key] = (time.time(), data)
        return data
    except Exception as e2:
        pass
    # فشل كامل: لو عندنا كاش قديم للقائمة، اعرضه بدل الخطأ
    stale = _disk_read(disk_path)
    if stale:
        return stale
    err_txt = str(last_err)
    if "403" in err_txt or "401" in err_txt:
        code = "403" if "403" in err_txt else "401"
        return {"error": f"المزوّد رفض الطلب ({code}) — الحجب من سيرفر الاشتراك نفسه لا من شبكتك. جرّب VPN آخر أو مزوّداً مختلفاً."}
    return {"error": f"فشل الطلب ({err_txt}) — السيرفرات محجوبة؟ فعّل VPN وأعد المحاولة."}


# ---------------------------------------------------------------- ffmpeg HLS (youtube)
_ffmpeg_lock = threading.Lock()
_ffmpeg_proc = None


def kill_ffmpeg():
    global _ffmpeg_proc
    with _ffmpeg_lock:
        if _ffmpeg_proc and _ffmpeg_proc.poll() is None:
            try:
                _ffmpeg_proc.terminate()
                _ffmpeg_proc.wait(timeout=5)
            except Exception:
                try:
                    _ffmpeg_proc.kill()
                except Exception:
                    pass
        _ffmpeg_proc = None


def kill_all_streams():
    """إنهاء كافة عمليات ffmpeg (البث المباشر و HLS والريمكس) وإغلاق السجلات."""
    kill_ffmpeg()
    with _remux_procs_lock:
        for k, ent in list(REMUX_HLS_PROCS.items()):
            try:
                if ent.get("proc") and ent["proc"].poll() is None:
                    ent["proc"].terminate()
                    try:
                        ent["proc"].wait(timeout=1.0)
                    except Exception:
                        ent["proc"].kill()
            except Exception:
                pass
            try:
                if ent.get("log"):
                    ent["log"].close()
            except Exception:
                pass
        REMUX_HLS_PROCS.clear()


def _cleanup_all_child_processes():
    """تنظيف شامل عند إغلاق التطبيق — منع بقاء عمليات معلقة في إدارة المهام."""
    try:
        kill_all_streams()
    except Exception:
        pass
    try:
        if "STREMIO_TORRENT" in globals() and STREMIO_TORRENT is not None:
            STREMIO_TORRENT.shutdown()
    except Exception:
        pass
    try:
        if "LAN_SYNC_HOST" in globals() and LAN_SYNC_HOST is not None:
            LAN_SYNC_HOST.stop()
    except Exception:
        pass
    try:
        if "downloader" in globals() and hasattr(downloader, "_lock"):
            with downloader._lock:
                for j in downloader.jobs.values():
                    if getattr(j, "proc", None) and j.proc.poll() is None:
                        try:
                            j.proc.kill()
                        except Exception:
                            pass
    except Exception:
        pass


atexit.register(_cleanup_all_child_processes)


def start_hls(video_url, audio_url):
    kill_ffmpeg()
    shutil.rmtree(HLS_DIR, ignore_errors=True)
    os.makedirs(HLS_DIR, exist_ok=True)
    out = os.path.join(HLS_DIR, "index.m3u8")
    ff = find_ffmpeg() or provision_ffmpeg()
    if not ff:
        raise RuntimeError("ffmpeg missing")
    cmd = [ff, "-y", "-loglevel", "error", "-i", video_url]
    if audio_url:
        cmd += ["-i", audio_url]
    cmd += ["-c:v", "copy", "-c:a", "aac" if audio_url else "copy",
            "-f", "hls", "-hls_time", "4", "-hls_list_size", "8",
            "-hls_flags", "delete_segments+independent_segments",
            "-hls_segment_filename", os.path.join(HLS_DIR, "seg_%05d.ts"), out]
    global _ffmpeg_proc
    with _ffmpeg_lock:
        _ffmpeg_proc = subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                                        creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)


# ---------------------------------------------------------------- yt-dlp resolve
def ytdlp_resolve(url):
    cmd = ytdlp_command() + ["-J", "--no-playlist", "--no-warnings", url]
    try:
        out = subprocess.run(cmd, capture_output=True, text=True, timeout=120,
                             encoding="utf-8", errors="replace",
                             creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
    except subprocess.TimeoutExpired:
        return {"error": "انتهت المهلة أثناء تحليل الرابط"}
    if out.returncode != 0 or not out.stdout.strip():
        errs = (out.stderr or "").strip().splitlines()
        return {"error": errs[-1] if errs else "تعذر تحليل الرابط"}
    try:
        return json.loads(out.stdout)
    except Exception:
        return {"error": "رد غير مفهوم من المحلل"}


def resolve_link(url, height=""):
    info = ytdlp_resolve(url)
    if "error" in info:
        return info
    title = info.get("title") or url
    duration = info.get("duration") or 0
    ext = info.get("extractor_key") or ""
    fmts = info.get("formats") or []

    def pos_of(u):
        st = load_state()
        return st.get("positions", {}).get(u, {}).get("pos", 0)

    if ext.lower() == "youtube":
        def pick_video(hmax):
            cands = [f for f in fmts if f.get("vcodec") not in (None, "none")
                     and f.get("acodec") in (None, "none") and f.get("url")
                     and f.get("protocol", "") in ("https", "http")
                     and (not hmax or (f.get("height") or 0) <= int(hmax))]
            if not cands:
                return None
            avc = [f for f in cands if str(f.get("vcodec", "")).startswith("avc1")]
            pool = avc or cands
            return max(pool, key=lambda f: (f.get("height") or 0, f.get("tbr") or 0))

        va = pick_video(height or None)
        acands = [f for f in fmts if f.get("acodec") not in (None, "none")
                  and f.get("vcodec") in (None, "none") and f.get("url")]
        ac = max(acands, key=lambda f: (f.get("abr") or 0)) if acands else None
        if not va or not va.get("url"):
            return {"error": "ما لقيت مقطع فيديو مناسب"}
        heights = sorted({f.get("height") for f in fmts
                          if f.get("vcodec") not in (None, "none")
                          and f.get("acodec") in (None, "none")
                          and f.get("height")}, reverse=True)
        start_hls(va["url"], ac["url"] if ac else None)
        return {"kind": "youtube", "title": title, "duration": duration,
                "formats": [{"height": h, "label": f"{h}p"} for h in heights][:12],
                "resume_pos": pos_of(url)}

    prog = [f for f in fmts if f.get("url")
            and f.get("vcodec") not in (None, "none")
            and f.get("acodec") not in (None, "none")]
    if prog:
        best = max(prog, key=lambda f: (f.get("height") or 0, f.get("tbr") or 0))
        seen, formats = set(), []
        for f in sorted(prog, key=lambda x: -(x.get("height") or 0)):
            h = f.get("height") or 0
            if h in seen:
                continue
            seen.add(h)
            formats.append({"height": h, "label": f"{h}p"})
        return {"kind": "direct", "title": title, "duration": duration,
                "stream_url": best["url"], "formats": formats[:12],
                "resume_pos": pos_of(url)}
    if info.get("url"):
        return {"kind": "direct", "title": title, "duration": duration,
                "stream_url": info["url"], "formats": [], "resume_pos": pos_of(url)}
    return {"error": "ما قدرت أستخرج رابط تشغيل"}


# ---------------------------------------------------------------- downloads
def have_ffmpeg():
    return bool(find_ffmpeg())


def get_thumb_for_file(name):
    """يستخرج إطاراً للملف المحلي مع كاش في state_thumbs بجوار app.py عبر ffmpeg"""
    base = os.path.basename(name)
    safe_base = re.sub(r'[<>:"/\\|?*]+', "_", os.path.splitext(base)[0])
    thumb_name = safe_base + ".jpg"
    thumb_path = os.path.join(THUMBS_DIR, thumb_name)
    if os.path.isfile(thumb_path) and os.path.getsize(thumb_path) > 0:
        return thumb_name, thumb_path

    d = get_downloads_dir()
    video_path = os.path.join(d, base)
    if not os.path.isfile(video_path):
        for ext in (".mp4", ".mkv", ".webm", ".avi", ".ts", ".mov", ".m4v"):
            cand = os.path.join(d, safe_base + ext)
            if os.path.isfile(cand):
                video_path = cand
                break
    if not os.path.isfile(video_path) or not have_ffmpeg():
        return None, None

    ffmpeg_bin = shutil.which("ffmpeg") or FFMPEG
    try:
        cmd = [ffmpeg_bin, "-y", "-loglevel", "error", "-ss", "3", "-i", video_path,
               "-frames:v", "1", "-vf", "scale=160:-1", "-q:v", "5", thumb_path]
        res = subprocess.run(cmd, capture_output=True, timeout=12,
                             creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
        if res.returncode == 0 and os.path.isfile(thumb_path) and os.path.getsize(thumb_path) > 0:
            return thumb_name, thumb_path

        cmd[4] = "0.5"
        res = subprocess.run(cmd, capture_output=True, timeout=12,
                             creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
        if res.returncode == 0 and os.path.isfile(thumb_path) and os.path.getsize(thumb_path) > 0:
            return thumb_name, thumb_path
    except Exception:
        pass
    return None, None


def notify_done(name):
    """إشعار ويندوز (بالون) عند اكتمال التحميل"""
    try:
        safe = (name or "ملف").replace("'", "''").replace('"', '')[:70]
        ps = ("Add-Type -AssemblyName System.Windows Forms;" if False else
              "Add-Type -AssemblyName System.Windows.Forms;")
        ps += ("$n=New-Object System.Windows.Forms.NotifyIcon;"
               "$n.Icon=[System.Drawing.SystemIcons]::Information;$n.Visible=$true;"
               "$n.ShowBalloonTip(6000,'MyPlyr','اكتمل التحميل: " + safe +
               "',[System.Windows.Forms.ToolTipIcon]::Info);"
               "Start-Sleep 7;$n.Dispose()")
        subprocess.Popen(["powershell", "-NoProfile", "-Command", ps],
                         stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                         creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
    except Exception:
        pass


class DownloadJob:
    def __init__(self, jid, url, name, audio_url="", height=0, series="", ep=""):
        self.id = jid
        self.url = url
        self.audio_url = audio_url or ""
        self.height = height or 0
        self.name = name
        self.series = series or ""
        self.ep = ep or ""
        self.engine = "direct"   # direct=urllib | ytdlp=محرك الروابط السريع
        self.proc = None         # عملية yt-dlp (لو engine=ytdlp)
        self.speed = ""
        self.status = "running"   # running/paused/done/error
        self.done = 0
        self.total = 0
        self.error = ""
        self.thread = None

    def to_dict(self):
        pct = round(self.done / self.total * 100, 1) if self.total else 0
        return {"id": self.id, "name": self.name, "status": self.status,
                "done": self.done, "total": self.total, "pct": pct,
                "error": self.error, "height": self.height, "speed": self.speed,
                "series": self.series, "ep": self.ep,
                "file": self.filename() if self.status == "done" else ""}

    def filename(self):
        return self.name


def mark_download_watched(job):
    series = getattr(job, "series", "")
    ep = getattr(job, "ep", "")
    if not (series and ep):
        m = re.search(r"^(.*?)[_ -]+S\d+E(\d+)", job.name, re.IGNORECASE)
        if m:
            series, ep = m.group(1).replace("_", " ").strip(), m.group(2)
    if series and ep:
        try:
            st = load_state()
            w = st.setdefault("sync_watched", {})
            k = f"{series}|{ep}"
            w[k] = int(time.time() * 1000)
            save_state(st)
            sync_schedule()
        except Exception:
            pass


class Downloader:
    def __init__(self):
        self.jobs = {}
        self._lock = threading.Lock()

    def start(self, url, name, audio_url="", height=0, series="", ep=""):
        url = unwrap_local_url(url)
        safe = re.sub(r'[<>:"/\\|?*]+', "_", name).strip() or f"download_{int(time.time())}"
        # امتداد من الرابط لو ما في الاسم
        if "." not in safe[-6:]:
            m = re.search(r"\.(mp4|mkv|avi|webm|mp3|ts|mov|m4v)(\?|$)", url)
            if m:
                safe += "." + m.group(1)
            else:
                safe += ".mp4"
        jid = str(int(time.time() * 1000))
        job = DownloadJob(jid, url, safe, audio_url=audio_url, height=height, series=series, ep=ep)
        if height:
            # يوتيوب بجودة مختارة → محرك yt-dlp السريع (فيديو+صوت مع دمج داخلي)
            job.engine = "ytdlp"
        job.thread = threading.Thread(target=self._run, args=(job,), daemon=True)
        with self._lock:
            self.jobs[jid] = job
        job.thread.start()
        return job.to_dict()

    def path_of(self, job):
        return os.path.join(get_downloads_dir(), job.name + ".part")

    def final_path(self, job):
        return os.path.join(get_downloads_dir(), job.name)

    def _run_ytdlp(self, job):
        """تحميل عبر محرك yt-dlp — سريع (اتصالات متعددة) ودمج تلقائي للصوت"""
        out_tpl = os.path.join(get_downloads_dir(), job.name)
        base, ext = os.path.splitext(out_tpl)
        fmt = f"bestvideo[height<={job.height}]+bestaudio/best[height<={job.height}]/best"
        cmd = ytdlp_command() + [
            "-f", fmt, "--no-playlist", "--no-warnings", "--newline", "--no-part",
            "--merge-output-format", "mp4",
            "-o", base + ".tmp.%(ext)s", job.url,
        ]
        creationflags = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0
        try:
            job.proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                        text=True, encoding="utf-8", errors="replace",
                                        creationflags=creationflags, bufsize=1)
            final = ""
            for line in job.proc.stdout:
                line = line.strip()
                m = re.search(r"\[download\]\s+([\d.]+)% of\s+~?\s*([\d.]+)(KiB|MiB|GiB) at\s+([\d.]+)(KiB|MiB|GiB)/s", line)
                if m:
                    pct = float(m.group(1)); sz = float(m.group(2)); unit = m.group(3)
                    mult = {"KiB": 1024, "MiB": 1048576, "GiB": 1073741824}[unit]
                    if job.total == 0 and pct > 0:
                        pass
                    job.total_est = sz * mult
                    job.pct_override = pct
                    sp = float(m.group(4)) * {"KiB": 1024, "MiB": 1048576, "GiB": 1073741824}[m.group(5)]
                    job.speed = f"{sp/1048576:.1f} MB/s"
                    job.done = int(sz * mult * pct / 100)
                    job.total = int(sz * mult)
                elif line.startswith("[Merger]") or line.startswith("Moving"):
                    job.speed = "جاري الدمج..."
                elif line.startswith("[ExtractAudio]") or "[VideoConvertor]" in line:
                    job.speed = "جاري التحويل..."
                mm = re.search(r"(?:Moving|has already been downloaded).+?[\"']?(.+\.(mp4|mkv|webm))", line)
                if mm:
                    final = mm.group(1)
                if line.startswith("ERROR") or "[error]" in line.lower():
                    job.error = line[:300]
            rc = job.proc.wait()
            # إيجاد الملف النهائي: base.tmp.* → نعيد تسميته للاسم النهائي
            tmps = [os.path.join(get_downloads_dir(), f)
                    for f in os.listdir(get_downloads_dir()) if f.startswith(os.path.basename(base) + ".tmp.")]
            if tmps and rc == 0:
                src = max(tmps, key=os.path.getsize)
                if os.path.exists(out_tpl):
                    try:
                        os.remove(out_tpl)
                    except OSError:
                        pass
                os.replace(src, out_tpl)
                final = out_tpl
            elif tmps:
                for _t in tmps:
                    try:
                        os.remove(_t)
                    except OSError:
                        pass
            if rc == 0 and os.path.exists(out_tpl):
                notify_done(job.name)
                job.status = "done"
                job.speed = ""
                mark_download_watched(job)
            else:
                job.status = "error"
                if not job.error:
                    job.error = "فشل التحميل عبر المحرك السريع"
        except Exception as e:
            job.status = "error"
            job.error = str(e)

    def _open_stream(self, url, headers, timeout=30):
        """يفتح اتصال تحميل: مباشر أولاً، وإذا فشل عبر نفق WARP (للروابط المحجوبة SAIP)"""
        try:
            return urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=timeout)
        except Exception:
            if not _socks_alive():
                raise
            # عبر SOCKS (WARP) — نستخدم socksocket من PySocks مباشرة مع HTTPSConnectionHandler
            import socks as _socks_mod
            import http.client as _hc
            from urllib.parse import urlparse
            p = urlparse(url)
            host = p.hostname
            path = p.path + (("?" + p.query) if p.query else "")
            s = _socks_mod.socksocket()
            s.set_proxy(_socks_mod.SOCKS5, *SOCKS_PROXY)
            port = p.port or (443 if p.scheme == "https" else 80)
            if p.scheme == "https":
                ctx = ssl.create_default_context()
                raw = _socks_mod.socksocket(socket.AF_INET, socket.SOCK_STREAM)
                raw.set_proxy(_socks_mod.SOCKS5, *SOCKS_PROXY)
                raw.connect((host, port))
                ss = ctx.wrap_socket(raw, server_hostname=host)
                conn = _hc.HTTPSConnection(host, port, timeout=timeout)
                conn.sock = ss
            else:
                s.connect((host, port))
                conn = _hc.HTTPConnection(host, port, timeout=timeout)
                conn.sock = s
            conn.putrequest("GET", path)
            conn.putheader("Host", host)
            for k, v in headers.items():
                conn.putheader(k, v)
            conn.endheaders()
            resp = conn.getresponse()
            # غلاف يشبه استجابة urllib (read/status/headers/close)
            class _Wrap:
                def __init__(self, r):
                    self._r = r; self.status = r.status; self.headers = r.headers
                def read(self, n=-1):
                    return self._r.read(n)
                def close(self):
                    try: conn.close()
                    except Exception: pass
            return _Wrap(resp)

    def _run(self, job):
        if getattr(job, "engine", "") == "ytdlp":
            return self._run_ytdlp(job)
        part = self.path_of(job)
        max_retries = 40   # استكمال متعدد: البانل قد يقطع الاتصال أكثر من مرة قبل نهاية ملف كبير
        attempt = 0
        prev_got = 0
        browser_ua = False          # بعض البانلات ترفض UA غير متصفح → محاولة واحدة
        while attempt < max_retries:
            attempt += 1
            offset = os.path.getsize(part) if os.path.exists(part) else 0
            headers = {"User-Agent": _UA_BROWSER if browser_ua else "VLC/3.0.0"}
            if browser_ua:
                headers["Accept"] = "*/*"
                try:
                    headers["Referer"] = "http://" + job.url.split("//", 1)[1].split("/", 1)[0]
                except Exception:
                    pass
            if offset:
                headers["Range"] = f"bytes={offset}-"
            try:
                req = urllib.request.Request(job.url, headers=headers)
                up = self._open_stream(job.url, headers)
                if offset and up.status != 206 and attempt == 1:
                    # السيرفر ما دعم الاستكمال — نبدأ من جديد
                    offset = 0
                    up.close()
                    up = self._open_stream(job.url, headers)
                cl = up.headers.get("Content-Length")
                job.total = (int(cl) + offset) if cl else 0
                mode = "ab" if offset else "wb"
                job.done = offset
                stall = 0
                with open(part, mode) as fh:
                    while True:
                        if job.status == "paused":
                            return
                        chunk = up.read(256 * 1024)
                        if not chunk:
                            break
                        fh.write(chunk)
                        job.done += len(chunk)
                        stall = 0
                up.close()
                # حماية: استجابة "ناجحة" بملف فارغ = فشل خفي من السيرفر
                got = os.path.getsize(part)
                if job.total == 0 and got < 1024:
                    raise OSError(f"السيرفر رجع ملف فارغ ({got} بايت) — الرابط غالباً منتهي أو محجوب")
                # البانل يقطع الاتصال قبل نهاية الملف (خنق/سقف لكل اتصال) — لا نعدّها اكتمالاً
                if job.total and got < job.total * 0.995:
                    if got <= prev_got:
                        raise OSError("توقّف التقدّم عند %d من %d بايت" % (got, job.total))
                    prev_got = got
                    time.sleep(min(attempt * 2, 10))
                    continue
                break  # وصلنا لنهاية الملف فعلاً
            except Exception as e:
                if job.status == "paused":
                    return
                msg = str(e)[:200]
                code = "403" if "403" in msg else ("401" if "401" in msg else "")
                if code and not browser_ua:
                    # قد يكون رفض UA لا رفض حساب — محاولة فورية بترويسات متصفح
                    browser_ua = True
                    job.error = msg
                    continue
                job.error = msg
                if code:
                    # حجب من المزوّد نفسه: لا فائدة من 6 إعادات صامتة
                    job.status = "error"
                    job.error = ("المزوّد رفض تحميل الملف (%s) — الملف محجوب على حسابك/شبكتك. "
                                 "جرّب VPN آخر أو مزوّداً مختلفاً؛ الأفلام والبث المباشر قد تعمل بينما المسلسلات محجوبة." % code)
                    return
                # انقطع — نعيد المحاولة مع استكمال من حيث وقفنا
                time.sleep(min(attempt * 3, 15))
        else:
            job.status = "error"
            return
        # دمج الصوت (يوتيوب: فيديو وصوت منفصلين) عبر ffmpeg
        if job.audio_url and have_ffmpeg():
            apath = part + ".audio"
            aoffset = os.path.getsize(apath) if os.path.exists(apath) else 0
            aheaders = {"User-Agent": "VLC/3.0.0"}
            if aoffset:
                aheaders["Range"] = f"bytes={aoffset}-"
            aup = self._open_stream(job.audio_url, aheaders)
            with open(apath, "ab" if aoffset else "wb") as afh:
                while True:
                    achunk = aup.read(256 * 1024)
                    if not achunk:
                        break
                    afh.write(achunk)
            vpath = self.final_path(job) + ".tmp"
            os.replace(part, vpath)
            cmd = [FFMPEG, "-y", "-loglevel", "error", "-i", vpath, "-i", apath,
                   "-c", "copy", "-movflags", "+faststart", self.final_path(job)]
            r = subprocess.run(cmd, capture_output=True, text=True, timeout=600,
                               creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
            for p in (vpath, apath):
                try:
                    os.remove(p)
                except OSError:
                    pass
            if r.returncode != 0 or not os.path.exists(self.final_path(job)):
                job.status = "error"
                job.error = (r.stderr or "فشل دمج الصوت").strip()[-300:]
                return
        else:
            os.replace(part, self.final_path(job))
        notify_done(job.name)
        job.status = "done"
        mark_download_watched(job)

    def action(self, jid, act):
        job = self.jobs.get(jid)
        if not job:
            return {"error": "not found"}
        if getattr(job, "engine", "") == "ytdlp":
            # محرك yt-dlp: الإيقاف = إنهاء العملية (بدون استكمال)، الاستئناف = إعادة من البداية
            if act == "pause" and job.status == "running":
                try:
                    if job.proc and job.proc.poll() is None:
                        job.proc.terminate()
                except Exception:
                    pass
                job.status = "paused"
            elif act == "resume" and job.status in ("paused", "error"):
                job.status = "running"
                job.error = ""
                self._cleanup_tmp(job)
                job.thread = threading.Thread(target=self._run, args=(job,), daemon=True)
                job.thread.start()
            elif act == "cancel":
                try:
                    if job.proc and job.proc.poll() is None:
                        job.proc.kill()
                except Exception:
                    pass
                time.sleep(0.3)
                self._cleanup_tmp(job)
                try:
                    os.remove(os.path.join(get_downloads_dir(), job.name))
                except OSError:
                    pass
                del self.jobs[jid]
            return {"ok": True}
        if act == "pause" and job.status == "running":
            job.status = "paused"
        elif act == "resume" and job.status in ("paused", "error"):
            job.status = "running"
            job.error = ""
            job.thread = threading.Thread(target=self._run, args=(job,), daemon=True)
            job.thread.start()
        elif act == "cancel":
            if job.status == "running":
                job.status = "paused"
                time.sleep(0.3)
            for suffix in (".part", ".part.audio", ".tmp"):
                try:
                    os.remove(self.final_path(job) + suffix if suffix != ".part" else self.path_of(job))
                except OSError:
                    pass
            try:
                os.remove(os.path.join(get_downloads_dir(), job.name))
            except OSError:
                pass
            del self.jobs[jid]
        return {"ok": True}

    def _cleanup_tmp(self, job):
        base = os.path.splitext(self.final_path(job))[0]
        try:
            for f in os.listdir(get_downloads_dir()):
                if f.startswith(os.path.basename(base) + ".tmp."):
                    try:
                        os.remove(os.path.join(get_downloads_dir(), f))
                    except OSError:
                        pass
        except OSError:
            pass

    def listing(self):
        with self._lock:
            items = list(self.jobs.values())
        return [j.to_dict() for j in sorted(items, key=lambda x: -int(x.id))]


downloader = create_downloader(Downloader, DownloadJob, globals())
atexit.register(downloader.shutdown)

# ---------------------------------------------------------------- Stremio v3 + Torrent Engine + LAN Sync + Trakt
STREMIO_STORE = myplyr_stremio.StremioStore(APP_DIR)
STREMIO_TORRENT = myplyr_stremio_torrent.get_torrent_manager(APP_DIR)
try:
    _stremio_boot_cfg = STREMIO_STORE.get_settings()
    STREMIO_TORRENT.configure_cache(
        cache_dir=str(_stremio_boot_cfg.get("torrentCacheDir") or ""),
        max_cache_mb=int(_stremio_boot_cfg.get("torrentCacheMaxMb") or 2048),
    )
except Exception as _st_cfg_exc:
    logger.warning("Failed to apply Stremio torrent cache settings on startup: %s", _st_cfg_exc)
atexit.register(STREMIO_TORRENT.shutdown)

TRAKT_CLIENT = myplyr_trakt.TraktClient(APP_DIR)


def _is_temp_playback_key(val: str) -> bool:
    s = str(val or "")
    return (
        s.startswith("/remotehls/")
        or s.startswith("/stream?")
        or s.startswith("/proxy?")
        or s.startswith("/prep?")
        or s.startswith("/remux?")
    )


def _build_lan_sync_payload() -> dict:
    """Build canonical MYPLYR_SYNC_V1 export envelope safely under _state_lock."""
    with _state_lock:
        st = load_state()
        subs = get_subs(st)
        iptv_list = []
        for s in subs:
            if not isinstance(s, dict):
                continue
            host = str(s.get("host") or "").strip()
            mirrors = [str(h).strip() for h in (s.get("hosts") or []) if str(h).strip()]
            iptv_list.append({
                "name": str(s.get("name") or host or "").strip(),
                "type": "xtream",
                "host": host,
                "user": str(s.get("user") or "").strip(),
                "pass": str(s.get("pass") or "").strip(),
                "url": "",
                "mirrors": mirrors,
            })

        pos_map = st.get("positions") if isinstance(st.get("positions"), dict) else {}
        hist_list = []
        for k, rec in pos_map.items():
            if not isinstance(rec, dict) or _is_temp_playback_key(k):
                continue
            ks = str(k)
            if ks.startswith("stremio:"):
                h_type = "stremio"
                parts = ks.split(":", 2)
                st_id = parts[2] if len(parts) == 3 else ""
            elif ks.startswith("iptv:"):
                h_type = "iptv"
                st_id = ""
            else:
                h_type = "link"
                st_id = ""
            hist_list.append({
                "key": ks,
                "title": str(rec.get("title") or ks),
                "url": str(rec.get("orig") or (ks[5:] if ks.startswith("link:") else ks)),
                "type": h_type,
                "pos": float(rec.get("pos") or 0),
                "dur": float(rec.get("dur") or 0),
                "poster": str(rec.get("poster") or ""),
                "stremioId": st_id,
                "updatedAt": int(rec.get("ts") or 0),
            })
        hist_list.sort(key=lambda x: -int(x.get("updatedAt") or 0))
        hist_list = hist_list[:100]

    stremio_exp = STREMIO_STORE.export_dict()
    return myplyr_sync.build_sync_envelope(
        stremio=stremio_exp,
        iptv=iptv_list,
        history=hist_list,
        platform="desktop",
    )


def _apply_lan_sync_payload(payload: dict) -> dict:
    """Merge an incoming MYPLYR_SYNC_V1 payload into StremioStore and state.json under _state_lock."""
    norm = myplyr_sync.normalize_sync_payload(payload, default_platform="android")
    stremio_in = norm.get("stremio") if isinstance(norm.get("stremio"), dict) else {}

    before_addons = {a.get("transportUrl") for a in STREMIO_STORE.get_addons()}
    before_lib = {(x.get("type"), x.get("id")) for x in STREMIO_STORE.get_library()}
    before_cw = {
        x.get("stremioId"): int(x.get("updatedAt") or 0)
        for x in STREMIO_STORE.get_continue_watching()
        if isinstance(x, dict) and x.get("stremioId")
    }
    if stremio_in:
        STREMIO_STORE.import_dict(stremio_in, merge=True)
        try:
            cur_set = STREMIO_STORE.get_settings()
            STREMIO_TORRENT.configure_cache(
                cache_dir=str(cur_set.get("torrentCacheDir") or ""),
                max_cache_mb=int(cur_set.get("torrentCacheMaxMb") or 2048),
            )
        except Exception:
            pass

    after_addons = {a.get("transportUrl") for a in STREMIO_STORE.get_addons()}
    after_lib = {(x.get("type"), x.get("id")) for x in STREMIO_STORE.get_library()}
    after_cw = {
        x.get("stremioId"): int(x.get("updatedAt") or 0)
        for x in STREMIO_STORE.get_continue_watching()
        if isinstance(x, dict) and x.get("stremioId")
    }
    merged_addons = len(after_addons - before_addons)
    merged_library = len(after_lib - before_lib)
    merged_cw = sum(1 for sid, ts in after_cw.items() if sid not in before_cw or ts > before_cw[sid])

    merged_iptv = 0
    merged_history = 0
    with _state_lock:
        st = load_state()
        subs = list(get_subs(st))
        existing_idx = {
            (clean_host(s.get("host")), str(s.get("user") or "").strip()): i
            for i, s in enumerate(subs)
            if isinstance(s, dict)
        }
        changed = False
        for entry in (norm.get("iptv") or []):
            if not isinstance(entry, dict) or entry.get("type") != "xtream":
                continue
            mirrors = []
            for m in (entry.get("mirrors") or []):
                cm = clean_host(m)
                if cm and cm not in mirrors:
                    mirrors.append(cm)
            ch = clean_host(entry.get("host")) or (mirrors[0] if mirrors else "")
            user = str(entry.get("user") or "").strip()
            pwd = str(entry.get("pass") or "").strip()
            if not ch or not user:
                continue
            if ch not in mirrors:
                mirrors.insert(0, ch)
            key = (ch, user)
            if key not in existing_idx:
                subs.append({
                    "name": str(entry.get("name") or ch).strip() or ch,
                    "user": user,
                    "pass": pwd,
                    "host": ch,
                    "hosts": mirrors,
                })
                existing_idx[key] = len(subs) - 1
                merged_iptv += 1
                changed = True
            else:
                cur = subs[existing_idx[key]]
                sub_updated = False
                if pwd and not cur.get("pass"):
                    cur["pass"] = pwd
                    sub_updated = True
                cur_hosts = list(cur.get("hosts") or [])
                for mh in mirrors:
                    if mh not in cur_hosts:
                        cur_hosts.append(mh)
                        sub_updated = True
                if sub_updated:
                    cur["hosts"] = cur_hosts
                    merged_iptv += 1
                    changed = True

        pos_map = st.get("positions") if isinstance(st.get("positions"), dict) else {}
        sync_pos = st.get("sync_pos") if isinstance(st.get("sync_pos"), dict) else {}
        for item in (norm.get("history") or []):
            if not isinstance(item, dict):
                continue
            hk = str(item.get("key") or "").strip()
            if not hk or _is_temp_playback_key(hk):
                continue
            inc_ts = int(item.get("updatedAt") or 0) or int(time.time() * 1000)
            cur_rec = pos_map.get(hk) if isinstance(pos_map.get(hk), dict) else None
            cur_ts = int(cur_rec.get("ts") or 0) if cur_rec else 0
            if cur_rec is None or inc_ts > cur_ts:
                pos_val = max(0.0, float(item.get("pos") or 0.0))
                dur_val = max(0.0, float(item.get("dur") or 0.0))
                pct_val = round(pos_val / dur_val * 100, 1) if dur_val > 0 else 0
                pos_map[hk] = {
                    "title": str(item.get("title") or hk),
                    "pos": pos_val,
                    "dur": dur_val,
                    "pct": pct_val,
                    "ts": inc_ts,
                    "key": hk,
                    "orig": str(item.get("url") or ""),
                }
                if pos_val > 0 and dur_val > 0:
                    sync_pos[hk] = {
                        "pos": int(pos_val * 1000),
                        "dur": int(dur_val * 1000),
                        "ts": inc_ts,
                    }
                merged_history += 1
                changed = True

        if changed:
            st["iptv_subs"] = subs
            st["positions"] = pos_map
            st["sync_pos"] = sync_pos
            save_state(st)

    return {
        "iptv": merged_iptv,
        "stremioAddons": merged_addons,
        "stremioLibrary": merged_library,
        "continueWatching": merged_cw,
        "history": merged_history,
    }


LAN_SYNC_HOST = myplyr_sync.LanSyncHost(
    build_local_payload=_build_lan_sync_payload,
    apply_remote_payload=_apply_lan_sync_payload,
    app_name=APP_NAME,
    version=APP_VERSION,
)
atexit.register(LAN_SYNC_HOST.stop)

_PENDING_STREMIO_URL = ""
_PENDING_STREMIO_LOCK = threading.Lock()
_STREMIO_SERVER_CACHE = {"ts": 0.0, "detected": False, "url": ""}
_STREMIO_SERVER_LOCK = threading.Lock()


def _extract_cli_stremio_url(argv) -> str:
    for arg in (argv or []):
        s = str(arg or "").strip()
        if s.lower().startswith("stremio://"):
            return s
    return ""


def _set_pending_stremio_url(url: str) -> None:
    global _PENDING_STREMIO_URL
    with _PENDING_STREMIO_LOCK:
        _PENDING_STREMIO_URL = str(url or "").strip()


def _get_pending_stremio_url() -> str:
    with _PENDING_STREMIO_LOCK:
        return _PENDING_STREMIO_URL


def _detect_local_stremio_cached(force: bool = False) -> dict:
    now = time.monotonic()
    with _STREMIO_SERVER_LOCK:
        if not force and (now - _STREMIO_SERVER_CACHE["ts"]) < 15.0 and _STREMIO_SERVER_CACHE["ts"] > 0:
            return {
                "detected": _STREMIO_SERVER_CACHE["detected"],
                "url": _STREMIO_SERVER_CACHE["url"],
            }
    res = myplyr_stremio.detect_local_stremio_server(timeout=1.5 if force else 0.35)
    with _STREMIO_SERVER_LOCK:
        _STREMIO_SERVER_CACHE["ts"] = time.monotonic()
        _STREMIO_SERVER_CACHE["detected"] = bool(res.get("detected"))
        _STREMIO_SERVER_CACHE["url"] = str(res.get("url") or "")
    return {"detected": bool(res.get("detected")), "url": str(res.get("url") or "")}


def _handle_stremio_api(path: str, body: dict):
    """Dispatch all /api/stremio/* JSON POST endpoints (already API_TOKEN authenticated)."""
    try:
        if path == "/api/stremio/state":
            srv = _detect_local_stremio_cached(force=False)
            snap = STREMIO_STORE.get_state_snapshot(
                p2p_available=STREMIO_TORRENT.is_p2p_available(),
                local_server_detected=srv["detected"],
            )
            snap["ok"] = True
            pending = _get_pending_stremio_url()
            if pending:
                snap["pendingInstallUrl"] = pending
            return snap

        if path == "/api/stremio/addon/install":
            url = str(body.get("url") or "").strip()
            if not url:
                return {"ok": False, "error": "يرجى إدخال رابط إضافة Stremio"}
            manifest = myplyr_stremio.fetch_manifest(url)
            if body.get("preview"):
                return {"ok": True, "preview": True, "addon": manifest, "addons": STREMIO_STORE.get_addons()}
            saved = STREMIO_STORE.add_or_update_addon(manifest)
            return {"ok": True, "addon": saved, "addons": STREMIO_STORE.get_addons()}

        if path == "/api/stremio/addon/remove":
            turl = str(body.get("transportUrl") or body.get("url") or "").strip()
            removed = STREMIO_STORE.remove_addon(turl)
            return {"ok": True, "removed": removed, "addons": STREMIO_STORE.get_addons()}

        if path == "/api/stremio/addon/toggle":
            turl = str(body.get("transportUrl") or body.get("url") or "").strip()
            enabled = bool(body.get("enabled", True))
            updated = STREMIO_STORE.set_addon_enabled(turl, enabled)
            return {"ok": True, "updated": updated, "addons": STREMIO_STORE.get_addons()}

        if path == "/api/stremio/addon/reorder":
            addons = STREMIO_STORE.reorder_addon(body.get("fromIndex", -1), body.get("toIndex", -1))
            return {"ok": True, "addons": addons}

        if path == "/api/stremio/account/sync":
            email = str(body.get("email") or "").strip()
            password = str(body.get("password") or "")
            merge = bool(body.get("merge", True))
            manifests = myplyr_stremio.login_and_fetch_user_addons(email, password)
            imported = STREMIO_STORE.import_addons(manifests, merge=merge)
            STREMIO_STORE.update_settings({"accountEmail": email})
            addons = STREMIO_STORE.get_addons()
            return {
                "ok": True,
                "importedCount": imported,
                "totalAddons": len(addons),
                "addons": addons,
                "email": email,
            }

        if path == "/api/stremio/settings":
            settings = STREMIO_STORE.update_settings(body)
            if "torrentCacheDir" in body or "torrentCacheMaxMb" in body:
                try:
                    STREMIO_TORRENT.configure_cache(
                        cache_dir=str(settings.get("torrentCacheDir") or ""),
                        max_cache_mb=int(settings.get("torrentCacheMaxMb") or 2048),
                    )
                except Exception as exc:
                    logger.warning("Failed to reconfigure torrent cache: %s", exc)
            return {"ok": True, "settings": settings, "cacheInfo": STREMIO_TORRENT.get_cache_info()}

        if path == "/api/stremio/library/toggle":
            item = body.get("item") if isinstance(body.get("item"), dict) else body
            in_lib = STREMIO_STORE.toggle_library(item)
            return {"ok": True, "inLibrary": in_lib, "library": STREMIO_STORE.get_library()}

        if path == "/api/stremio/catalog":
            turl = str(body.get("transportUrl") or "").strip()
            media_type = str(body.get("type") or "movie").strip()
            catalog_id = str(body.get("catalogId") or "top").strip()
            search = str(body.get("search") or "").strip()
            genre = str(body.get("genre") or "").strip()
            try:
                skip = max(0, int(body.get("skip") or 0))
            except (TypeError, ValueError):
                skip = 0
            addon = STREMIO_STORE.get_addon_by_url(turl) if turl else None
            if addon is None:
                if turl:
                    addon = {
                        "id": "",
                        "transportUrl": myplyr_stremio.normalize_manifest_url(turl),
                        "baseUrl": myplyr_stremio.extract_base_url(turl),
                        "catalogs": [],
                    }
                else:
                    for cand in STREMIO_STORE.get_enabled_addons():
                        if any(c.get("type") == media_type and c.get("id") == catalog_id for c in (cand.get("catalogs") or [])):
                            addon = cand
                            break
            if addon is None:
                return {"ok": False, "error": "الإضافة أو الكتالوج غير موجود"}
            metas = myplyr_stremio.fetch_catalog(
                addon, media_type, catalog_id, search=search, genre=genre, skip=skip
            )
            cat_def = next(
                (c for c in (addon.get("catalogs") or []) if c.get("type") == media_type and c.get("id") == catalog_id),
                None,
            )
            supports_skip = bool(cat_def.get("supportsSkip", True)) if isinstance(cat_def, dict) else True
            has_more = bool(metas) and (supports_skip or skip > 0)
            return {"ok": True, "metas": metas, "hasMore": has_more}

        if path == "/api/stremio/discover":
            media_type = str(body.get("type") or "").strip() or None
            shelves = myplyr_stremio.fetch_discover_shelves(
                STREMIO_STORE.get_enabled_addons(), media_type=media_type
            )
            return {"ok": True, "shelves": shelves}

        if path == "/api/stremio/search":
            query = str(body.get("query") or "").strip()
            media_type = str(body.get("type") or "").strip() or None
            metas = myplyr_stremio.search_catalogs_parallel(
                STREMIO_STORE.get_enabled_addons(), query, media_type=media_type
            )
            return {"ok": True, "metas": metas}

        if path == "/api/stremio/meta":
            media_type = str(body.get("type") or "movie").strip()
            item_id = str(body.get("id") or "").strip()
            if not item_id:
                return {"ok": False, "error": "معرّف العمل مطلوب"}
            meta = myplyr_stremio.fetch_meta(STREMIO_STORE.get_enabled_addons(), media_type, item_id)
            meta["inLibrary"] = STREMIO_STORE.is_in_library(meta.get("type", media_type), meta.get("id", item_id))
            return {"ok": True, "meta": meta}

        if path == "/api/stremio/streams":
            media_type = str(body.get("type") or "movie").strip()
            item_id = str(body.get("id") or "").strip()
            if not item_id:
                return {"ok": False, "error": "معرّف العمل مطلوب"}
            res = myplyr_stremio.fetch_streams_from_addons(
                STREMIO_STORE.get_enabled_addons(), media_type, item_id
            )
            return {"ok": True, **res}

        if path == "/api/stremio/subtitles":
            req_type = str(body.get("type") or "").strip()
            req_id = str(body.get("id") or "").strip()
            force_imdb = str(body.get("forceImdbId") or "").strip()
            force_type = str(body.get("forceType") or "").strip()
            title = str(body.get("title") or "").strip()
            season = str(body.get("season") if body.get("season") is not None else "").strip()
            episode = str(body.get("episode") if body.get("episode") is not None else "").strip()
            video_hash = str(body.get("videoHash") or "").strip()
            try:
                video_size = max(0, int(body.get("videoSize") or 0))
            except (TypeError, ValueError):
                video_size = 0
            filename = str(body.get("filename") or "").strip()
            raw_title = str(body.get("rawTitle") or "").strip()
            inline_subs = body.get("inlineSubs") if isinstance(body.get("inlineSubs"), list) else None

            target = None
            content_id = ""
            mtype = force_type or req_type

            def _norm_se(val: str) -> str:
                m_se = re.search(r"\d+", str(val or ""))
                return str(int(m_se.group(0))) if m_se else ""

            ep_parsed = myplyr_stremio.parse_media_title(episode) if episode else {}
            if ep_parsed.get("season") and ep_parsed.get("episode"):
                combined_s = ep_parsed["season"]
                combined_e = ep_parsed["episode"]
            else:
                combined_s = ""
                combined_e = ""

            s_num = _norm_se(season) or combined_s
            e_num = combined_e or _norm_se(episode)

            if (not s_num or not e_num) and mtype != "movie":
                for cand in (filename, raw_title, title):
                    if not cand:
                        continue
                    p_hint = myplyr_stremio.parse_media_title(cand)
                    if not s_num and p_hint.get("season"):
                        s_num = p_hint["season"]
                    if not e_num and p_hint.get("episode"):
                        e_num = p_hint["episode"]
                    if s_num and e_num:
                        break

            explicit_id = force_imdb or req_id
            if explicit_id:
                parts = explicit_id.split(":")
                imdb_base = parts[0].strip()
                if len(parts) >= 3:
                    s_num = s_num or _norm_se(parts[1])
                    e_num = e_num or _norm_se(parts[2])
                    mtype = mtype or "series"
                    content_id = explicit_id
                else:
                    mtype = mtype or ("series" if (s_num and e_num) else "movie")
                    content_id = f"{imdb_base}:{s_num}:{e_num}" if (mtype == "series" and s_num and e_num) else imdb_base
                target = {
                    "imdbId": imdb_base,
                    "contentId": content_id,
                    "type": mtype,
                    "matchedTitle": title or imdb_base,
                    "year": "",
                    "poster": "",
                    "season": s_num,
                    "episode": e_num,
                    "candidates": [],
                }
            elif title or filename:
                resolved = myplyr_stremio.resolve_imdb_target(
                    title or filename,
                    season=s_num,
                    episode=e_num,
                    explicit_type=mtype,
                )
                if resolved and resolved.get("imdbId"):
                    target = resolved
                    content_id = resolved.get("contentId") or resolved.get("imdbId") or ""
                    mtype = resolved.get("type") or mtype or "movie"

            addons = STREMIO_STORE.get_enabled_addons()
            if content_id:
                sub_res = myplyr_stremio.fetch_subtitles_from_addons(
                    addons,
                    mtype or "movie",
                    content_id,
                    video_hash=video_hash,
                    video_size=video_size,
                    filename=filename,
                    inline_subs=inline_subs,
                )
            else:
                sub_addon_count = sum(
                    1 for a in addons if myplyr_stremio.addon_supports_resource(a, "subtitles")
                )
                if inline_subs:
                    sub_res = myplyr_stremio.fetch_subtitles_from_addons(
                        [], mtype or "movie", "", inline_subs=inline_subs
                    )
                    sub_res["subtitleAddonCount"] = sub_addon_count
                else:
                    sub_res = {"subtitles": [], "subtitleAddonCount": sub_addon_count}

            return {
                "ok": True,
                "target": target,
                "subtitles": sub_res.get("subtitles", []),
                "subtitleAddonCount": sub_res.get("subtitleAddonCount", 0),
            }

        if path == "/api/stremio/imdb/search":
            query = str(body.get("query") or "").strip()
            pref_type = str(body.get("type") or "").strip()
            candidates = myplyr_stremio.search_imdb_candidates(query, preferred_type=pref_type)
            return {"ok": True, "candidates": candidates}

        if path == "/api/stremio/imdb/select":
            raw_title = str(body.get("rawTitle") or "").strip()
            season = str(body.get("season") if body.get("season") is not None else "").strip()
            episode = str(body.get("episode") if body.get("episode") is not None else "").strip()
            candidate = body.get("candidate") if isinstance(body.get("candidate"), dict) else {}
            target = myplyr_stremio.cache_manual_imdb_selection(raw_title, season, episode, candidate)
            return {"ok": True, "target": target}

        if path == "/api/stremio/subtitle/fetch":
            return myplyr_stremio.fetch_and_convert_subtitle(
                str(body.get("url") or "").strip(),
                lang=str(body.get("lang") or "").strip(),
                addon_name=str(body.get("addonName") or "").strip(),
                label=str(body.get("label") or "").strip(),
            )

        if path == "/api/stremio/torrent/start":
            settings = STREMIO_STORE.get_settings()
            raw_fidx = body.get("fileIdx", -1)
            try:
                file_idx = int(raw_fidx) if raw_fidx is not None else -1
            except (TypeError, ValueError):
                file_idx = -1
            sources = body.get("sources") if isinstance(body.get("sources"), list) else None
            return STREMIO_TORRENT.start_stream(
                info_hash=str(body.get("infoHash") or "").strip(),
                file_idx=file_idx,
                sources=sources,
                title=str(body.get("title") or "").strip(),
                streaming_server_url=str(settings.get("streamingServerUrl") or ""),
                p2p_enabled=bool(settings.get("p2pEnabled", True)),
            )

        if path == "/api/stremio/torrent/status":
            sid = body.get("sessionId")
            return STREMIO_TORRENT.get_status(str(sid).strip() if sid else None)

        if path == "/api/stremio/torrent/stop":
            sid = body.get("sessionId")
            return STREMIO_TORRENT.stop_session(str(sid).strip() if sid else None)

        if path == "/api/stremio/detect_server":
            res = _detect_local_stremio_cached(force=True)
            return {"ok": True, **res}

        if path == "/api/stremio/stream/prepare":
            url = str(body.get("url") or "").strip()
            parsed = urllib.parse.urlsplit(url)
            if parsed.scheme.lower() not in ("http", "https") or not parsed.netloc:
                return {"ok": False, "error": "رابط بث غير صالح"}
            hid = _register_stream_headers(url, body.get("headers"))
            proxy_url = "/proxy?url=" + urllib.parse.quote(url, safe="")
            if hid:
                proxy_url += "&hid=" + urllib.parse.quote(hid, safe="")
            return {"ok": True, "proxyUrl": proxy_url, "hid": hid}

        if path == "/api/stremio/streams/start":
            media_type = str(body.get("type") or "movie").strip()
            item_id = str(body.get("id") or "").strip()
            if not item_id:
                return {"ok": False, "error": "معرّف العمل مطلوب"}
            return myplyr_stremio.start_stream_search(
                STREMIO_STORE.get_enabled_addons(), media_type, item_id
            )

        if path == "/api/stremio/streams/poll":
            search_id = str(body.get("searchId") or "").strip()
            if not search_id:
                return {"ok": False, "error": "معرّف البحث مفقود"}
            return myplyr_stremio.poll_stream_search(search_id)

        if path == "/api/stremio/addons/health":
            results = myplyr_stremio.check_addons_health(STREMIO_STORE.get_addons())
            return {"ok": True, "results": results}

        if path == "/api/stremio/addons/disable_dead":
            urls = body.get("urls") if isinstance(body.get("urls"), list) else []
            disabled_count = STREMIO_STORE.disable_addons_by_urls([str(u or "") for u in urls])
            return {"ok": True, "disabledCount": disabled_count, "addons": STREMIO_STORE.get_addons()}

        if path == "/api/stremio/continue/upsert":
            entry = body.get("entry") if isinstance(body.get("entry"), dict) else body
            saved = STREMIO_STORE.upsert_continue_watching(entry)
            return {"ok": True, "item": saved, "continueWatching": STREMIO_STORE.get_continue_watching()}

        if path == "/api/stremio/continue/remove":
            st_id = str(body.get("stremioId") or body.get("id") or "").strip()
            removed = STREMIO_STORE.remove_continue_watching(st_id)
            return {"ok": True, "removed": removed, "continueWatching": STREMIO_STORE.get_continue_watching()}

        if path == "/api/stremio/binge/next":
            media_type = str(body.get("type") or "series").strip()
            raw_id = str(body.get("id") or body.get("stremioId") or "").strip()
            if not raw_id:
                return {"ok": False, "error": "معرّف المسلسل مطلوب"}
            parts = raw_id.split(":")
            base_id = parts[0].strip()
            try:
                cur_s = int(body.get("season") or 0)
            except (TypeError, ValueError):
                cur_s = 0
            try:
                cur_e = int(body.get("episode") or 0)
            except (TypeError, ValueError):
                cur_e = 0
            if len(parts) >= 3:
                if cur_s <= 0:
                    try:
                        cur_s = int(parts[1])
                    except (TypeError, ValueError):
                        cur_s = 0
                if cur_e <= 0:
                    try:
                        cur_e = int(parts[2])
                    except (TypeError, ValueError):
                        cur_e = 0
            addons = STREMIO_STORE.get_enabled_addons()
            meta = myplyr_stremio.fetch_meta(addons, media_type, base_id)
            next_ep = myplyr_stremio.find_next_episode(meta, cur_s, cur_e)
            if not next_ep:
                return {"ok": True, "nextEpisode": None, "stream": None, "streams": []}
            next_id = str(next_ep.get("id") or f"{base_id}:{next_ep.get('season', 1)}:{next_ep.get('episode', 1)}")
            sres = myplyr_stremio.fetch_streams_from_addons(addons, media_type, next_id)
            streams = sres.get("streams") if isinstance(sres, dict) else []
            best = myplyr_stremio.pick_binge_stream(
                streams or [],
                preferred_binge_group=str(body.get("bingeGroup") or "").strip(),
                preferred_addon_id=str(body.get("addonId") or "").strip(),
                preferred_resolution=str(body.get("resolution") or "").strip(),
            )
            return {"ok": True, "nextEpisode": next_ep, "stream": best, "streams": streams or []}

        if path == "/api/stremio/cache/info":
            info = STREMIO_TORRENT.get_cache_info()
            return {"ok": True, **info}

        if path == "/api/stremio/cache/clear":
            return STREMIO_TORRENT.clear_cache()

        if path == "/api/stremio/download":
            url = str(body.get("url") or "").strip()
            parsed = urllib.parse.urlsplit(url)
            host = (parsed.hostname or "").lower()
            if parsed.scheme.lower() not in ("http", "https") or not host:
                return {"ok": False, "error": "رابط التحميل غير صالح — يدعم الروابط المباشرة و Debrid فقط"}
            if host in ("127.0.0.1", "localhost", "::1", "0.0.0.0"):
                return {"ok": False, "error": "التحميل غير مدعوم لروابط التورنت المحلية — اختر مصدراً مباشراً أو Debrid"}

            raw_headers = body.get("headers") or body.get("proxyHeaders") or body.get("requestHeaders")
            if isinstance(raw_headers, dict) and isinstance(raw_headers.get("request"), dict):
                raw_headers = raw_headers["request"]
            clean_headers = _sanitize_stream_headers(raw_headers)
            if clean_headers:
                _register_stream_headers(url, clean_headers)

            title = str(body.get("title") or body.get("filename") or "Stremio").strip()
            filename_hint = str(body.get("filename") or "").strip()
            dl_name = title or filename_hint or "Stremio"
            st_id = str(body.get("stremioId") or "").strip()
            st_type = str(body.get("stremioType") or ("series" if ":" in st_id else "movie")).strip()
            season_str = str(body.get("season") if body.get("season") is not None else "").strip()
            episode_str = str(body.get("episode") if body.get("episode") is not None else "").strip()
            video_hash = str(body.get("videoHash") or "").strip()
            try:
                video_size = max(0, int(body.get("videoSize") or 0))
            except (TypeError, ValueError):
                video_size = 0
            merge_ar = bool(body.get("mergeArabicSub", True))

            on_complete_cb = None
            if merge_ar:
                def _post_download_merge_arabic(job, final_path):
                    try:
                        if not final_path or not os.path.isfile(final_path):
                            return
                        content_id = st_id
                        mtype = st_type or "movie"
                        if content_id and mtype == "series" and ":" not in content_id and season_str and episode_str:
                            content_id = f"{content_id}:{season_str}:{episode_str}"
                        if not content_id and (title or filename_hint):
                            resolved = myplyr_stremio.resolve_imdb_target(
                                title or filename_hint,
                                season=season_str,
                                episode=episode_str,
                                explicit_type=mtype,
                            )
                            if resolved and resolved.get("contentId"):
                                content_id = resolved["contentId"]
                                mtype = resolved.get("type") or mtype
                        if not content_id:
                            return
                        sub_res = myplyr_stremio.fetch_subtitles_from_addons(
                            STREMIO_STORE.get_enabled_addons(),
                            mtype,
                            content_id,
                            video_hash=video_hash,
                            video_size=video_size,
                            filename=filename_hint or os.path.basename(final_path),
                        )
                        subs_list = sub_res.get("subtitles") if isinstance(sub_res, dict) else []
                        best_ar = None
                        for cand in (subs_list or []):
                            if not isinstance(cand, dict) or not cand.get("url"):
                                continue
                            nl = str(cand.get("normalizedLang") or "").lower()
                            rl = str(cand.get("lang") or "").lower()
                            if nl == "ar" or rl in ("ar", "ara", "arb", "arabic") or "arab" in rl:
                                best_ar = cand
                                break
                        if not best_ar:
                            return
                        fetched = myplyr_stremio.fetch_and_convert_subtitle(
                            str(best_ar.get("url") or ""),
                            lang=str(best_ar.get("lang") or "ar"),
                            addon_name=str(best_ar.get("addonName") or ""),
                            label=str(best_ar.get("label") or ""),
                        )
                        if not isinstance(fetched, dict) or not fetched.get("ok"):
                            return
                        sub_text = str(fetched.get("srt") or fetched.get("vtt") or "").strip()
                        if not sub_text:
                            return
                        mres = sub_merge(final_path, sub_text=sub_text, lang="ara")
                        merged_out = mres.get("out_path") if isinstance(mres, dict) else ""
                        if (mres and mres.get("ok") and merged_out
                                and os.path.normcase(os.path.abspath(merged_out)) != os.path.normcase(os.path.abspath(final_path))
                                and os.path.isfile(merged_out) and os.path.getsize(merged_out) > 0):
                            try:
                                os.replace(merged_out, final_path)
                                new_sz = os.path.getsize(final_path)
                                with downloader._lock:
                                    job.done = new_sz
                                    job.total = new_sz
                                downloader._persist()
                            except Exception as rep_exc:
                                logger.warning("Stremio post-download merge replace failed: %s", rep_exc)
                        logger.info("Stremio post-download Arabic subtitle merge for %s -> ok=%s", os.path.basename(final_path), bool(mres.get("ok")))
                    except Exception as exc:
                        logger.warning("Stremio post-download Arabic subtitle merge failed: %s", exc)

                on_complete_cb = _post_download_merge_arabic

            job_res = downloader.start(
                url,
                dl_name,
                series=title if st_type == "series" else "",
                ep=episode_str if st_type == "series" else "",
                headers=clean_headers,
                on_complete=on_complete_cb,
            )
            if not isinstance(job_res, dict) or job_res.get("error"):
                return {"ok": False, "error": (job_res or {}).get("error") or "تعذّر بدء التحميل"}
            return {
                "ok": True,
                "jobId": job_res.get("id", ""),
                "job": job_res,
                "mergeArabicSub": merge_ar,
                "message": (
                    "بدأ التحميل وسيتم دمج الترجمة العربية تلقائياً بعد الاكتمال"
                    if merge_ar
                    else "بدأ التحميل في تبويب التحميلات"
                ),
            }

        return None
    except ValueError as exc:
        return {"ok": False, "error": str(exc)}
    except Exception as exc:
        logger.warning("Stremio API error on %s: %s", path, exc)
        return {"ok": False, "error": str(exc)[:240] or "تعذّرت معالجة طلب Stremio"}


def _handle_lan_sync_api(path: str, body: dict):
    """Dispatch all /api/sync/lan/* JSON POST endpoints (already API_TOKEN authenticated)."""
    try:
        if path == "/api/sync/lan/start":
            return LAN_SYNC_HOST.start()
        if path == "/api/sync/lan/stop":
            return LAN_SYNC_HOST.stop()
        if path == "/api/sync/lan/status":
            return LAN_SYNC_HOST.get_status()
        if path == "/api/sync/lan/peer_sync":
            target = str(body.get("target") or body.get("url") or "").strip()
            pin = str(body.get("pin") or "").strip()
            mode = str(body.get("mode") or "merge").strip().lower()
            if mode not in ("pull", "push", "merge"):
                return {"ok": False, "error": "وضع المزامنة غير صالح؛ استخدم pull أو push أو merge"}
            pt = myplyr_sync.LanSyncClient.parse_pairing_input(target, pin)
            if mode == "pull":
                peer_info = myplyr_sync.LanSyncClient.probe_peer(pt.base_url, pt.pin)
                remote = myplyr_sync.LanSyncClient.pull_from_peer(pt.base_url, pt.pin)
                merged = _apply_lan_sync_payload(remote)
                return {"ok": True, "mode": "pull", "peerInfo": peer_info, "merged": merged, "summary": merged}
            if mode == "push":
                peer_info = myplyr_sync.LanSyncClient.probe_peer(pt.base_url, pt.pin)
                local_payload = _build_lan_sync_payload()
                push_res = myplyr_sync.LanSyncClient.push_to_peer(pt.base_url, pt.pin, local_payload)
                merged = push_res.get("merged", {})
                return {"ok": True, "mode": "push", "peerInfo": peer_info, "merged": merged, "summary": merged}
            local_payload = _build_lan_sync_payload()
            res = myplyr_sync.LanSyncClient.sync_bidirectional(
                pt.base_url,
                pt.pin,
                local_payload,
                apply_remote_cb=_apply_lan_sync_payload,
            )
            local_merged = res.get("localMerged", {})
            remote_merged = res.get("remoteMerged", {})
            return {
                "ok": True,
                "mode": "merge",
                "peerInfo": res.get("peerInfo"),
                "merged": local_merged,
                "localMerged": local_merged,
                "remoteMerged": remote_merged,
                "summary": {"local": local_merged, "remote": remote_merged},
            }
        return None
    except (ValueError, PermissionError, ConnectionError, RuntimeError) as exc:
        return {"ok": False, "error": str(exc)[:240]}
    except Exception as exc:
        logger.warning("LAN Sync API error on %s: %s", path, exc)
        return {"ok": False, "error": str(exc)[:240] or "تعذّرت مزامنة الأجهزة"}


def _handle_trakt_api(path: str, body: dict):
    """Dispatch all /api/trakt/* JSON POST endpoints (already API_TOKEN authenticated)."""
    try:
        if path == "/api/trakt/status":
            return TRAKT_CLIENT.get_status()
        if path == "/api/trakt/auth/start":
            client_id = str(body.get("clientId") or body.get("client_id") or "").strip()
            client_secret = str(body.get("clientSecret") or body.get("client_secret") or "").strip()
            return TRAKT_CLIENT.start_device_auth(client_id, client_secret)
        if path == "/api/trakt/auth/poll":
            device_code = str(body.get("device_code") or body.get("deviceCode") or "").strip()
            return TRAKT_CLIENT.poll_device_token(device_code)
        if path == "/api/trakt/sync":
            return TRAKT_CLIENT.sync_watched()
        if path == "/api/trakt/mark_watched":
            if body.get("onlyIfConnected") and not TRAKT_CLIENT.get_status().get("connected"):
                return {"ok": True, "skipped": True, "connected": False}
            media_type = str(body.get("type") or body.get("mediaType") or "movie").strip()
            imdb_id = str(body.get("imdbId") or body.get("stremioId") or body.get("id") or "").strip()
            try:
                season = int(body.get("season") or 0)
            except (TypeError, ValueError):
                season = 0
            try:
                episode = int(body.get("episode") or 0)
            except (TypeError, ValueError):
                episode = 0
            return TRAKT_CLIENT.mark_watched(media_type, imdb_id, season=season, episode=episode)
        if path == "/api/trakt/disconnect":
            return TRAKT_CLIENT.disconnect()
        return None
    except ValueError as exc:
        return {"ok": False, "error": str(exc)[:240]}
    except Exception as exc:
        logger.warning("Trakt API error on %s: %s", path, exc)
        return {"ok": False, "error": str(exc)[:240] or "تعذّرت معالجة طلب Trakt"}

# ---------------------------------------------------------------- sync (مزامنة المشاهدة والمفضلة)
# تخزين سحابي مجاني: Firebase RTDB (مشروع myplyr-sync-24902) — بدون مفاتيح، الحماية بالمسار السري
SYNC_DB = "https://myplyr-sync-24902-default-rtdb.firebaseio.com"
SYNC_PATH_SECRET = "b1c6b83be0e9271b5e8905abc5006a93"
_sync_lock = threading.Lock()
_sync_running = False
_sync_dirty = False


def _sync_url():
    st = load_state()
    return SYNC_DB + "/" + (st.get("sync_secret") or SYNC_PATH_SECRET) + "/state.json"


def _sync_fetch(payload=None):
    """GET (None) أو PUT كامل. يرجع dict للقراءة أو True للكتابة أو None عند الفشل."""
    return None  # v7.16: المزامنة السحابية معطّلة — ما في أي اتصال بسيرفر خارجي
    url = _sync_url()
    try:
        if payload is None:
            with urllib.request.urlopen(url, timeout=20) as r:
                return json.loads(r.read().decode("utf-8"))
        req = urllib.request.Request(url, data=json.dumps(payload, ensure_ascii=False).encode("utf-8"), method="PUT")
        req.add_header("Content-Type", "application/json")
        with urllib.request.urlopen(req, timeout=20) as r:
            r.read()
            return True
    except Exception:
        return None


def sync_pull():
    """يجلب البعيد ويدمجه محلياً. المشاهدة اتحاد، المفضلة أحدث ts يفوز."""
    remote = _sync_fetch()
    if not isinstance(remote, dict):
        return False
    st = load_state()
    changed = False
    lw = st.setdefault("sync_watched", {})
    for k, ts in (remote.get("watched") or {}).items():
        if isinstance(ts, (int, float)) and (k not in lw or lw[k] < ts):
            lw[k] = int(ts)
            changed = True
    lf = st.setdefault("sync_fav", {})
    for k, v in (remote.get("fav") or {}).items():
        if not isinstance(v, dict):
            continue
        rts = v.get("ts", 0)
        if lf.get(k, {}).get("ts", 0) < rts:
            lf[k] = v
            changed = True
    lp = st.setdefault("sync_pos", {})
    for k, v in (remote.get("pos") or {}).items():
        if not isinstance(v, dict):
            continue
        rts = v.get("ts", 0)
        if lp.get(k, {}).get("ts", 0) < rts:
            lp[k] = v
            changed = True
            p_sec = v.get("pos", 0) / 1000.0
            d_sec = v.get("dur", 0) / 1000.0
            pct = round(p_sec / d_sec * 100, 1) if d_sec > 0 else 0
            pos_dict = st.setdefault("positions", {})
            pos_rec = pos_dict.setdefault(k, {})
            pos_rec["pos"] = p_sec
            pos_rec["dur"] = d_sec
            pos_rec["pct"] = pct
            pos_rec["ts"] = rts
    if changed:
        fav = dict(st.get("favorites", {}))
        for k, v in lf.items():
            kind = k.split("_", 1)[0] if "_" in k else ""
            if v.get("rm"):
                fav.pop(k, None)
            elif k not in fav and kind in ("live", "vod", "series"):
                disp = {"live": "live", "vod": "movies", "series": "series"}.get(kind, kind)
                fav[k] = {"kind": disp, "id": k.split("_", 1)[1], "name": v.get("n", k), "cover": ""}
        st["favorites"] = fav
        save_state(st)
    st["sync_last"] = int(time.time())
    save_state(st)
    return True


def sync_push():
    st = load_state()
    spos = st.setdefault("sync_pos", {})
    for k, v in st.get("positions", {}).items():
        if isinstance(v, dict) and k not in spos:
            pos_ms = int(v.get("pos", 0) * 1000)
            dur_ms = int(v.get("dur", 0) * 1000)
            if pos_ms > 0 and dur_ms > 0:
                spos[k] = {"pos": pos_ms, "dur": dur_ms, "ts": v.get("ts", int(time.time() * 1000))}
    payload = {"v": 1,
               "watched": st.get("sync_watched", {}),
               "fav": st.get("sync_fav", {}),
               "pos": spos,
               "upd": int(time.time() * 1000)}
    return _sync_fetch(payload) is True


def sync_schedule():
    """مزامنة خلفية (سحب+دمج+رفع) مع تجميع الطلبات المتتابعة."""
    return  # v7.16
    global _sync_running, _sync_dirty
    with _sync_lock:
        if _sync_running:
            _sync_dirty = True
            return
        _sync_running = True

    def _run():
        global _sync_running, _sync_dirty
        try:
            while True:
                with _sync_lock:
                    _sync_dirty = False
                try:
                    sync_pull()
                    sync_push()
                except Exception:
                    pass
                with _sync_lock:
                    if not _sync_dirty:
                        break
        finally:
            with _sync_lock:
                _sync_running = False

    threading.Thread(target=_run, daemon=True).start()


def sync_periodic_worker():
    return  # v7.16
    while True:
        time.sleep(900)  # كل 15 دقيقة
        try:
            sync_schedule()
        except Exception:
            pass


# ---------------------------------------------------------------- HTTP page
PAGE = r"""<!DOCTYPE html>
<html lang="ar" dir="rtl">
<head>
<meta charset="UTF-8">
<title>MyPlyr Desktop v7.21.0</title>
<script src="/assets/hls.min.js"></script>
<style>
:root{--bg:#090D16;--card:#141B2D;--card2:#0F1524;--accent:#FF6D2E;--text:#E6EDF3;--dim:#8B949E;--border:rgba(255,255,255,.1);--ok:#3FB950;--err:#F85149}
*{box-sizing:border-box;margin:0;padding:0;font-family:'Segoe UI',Tahoma,sans-serif;-webkit-user-select:none;user-select:none}
body{background:var(--bg);color:var(--text);height:100vh;display:flex;flex-direction:column;overflow:hidden}
/* top bar */
header{display:flex;align-items:center;gap:14px;padding:10px 16px;background:#111726;border-bottom:1px solid var(--border);z-index:5}
.logo{width:32px;height:32px;background:linear-gradient(135deg,#FF6D2E,#FF8F50);border-radius:9px;display:flex;align-items:center;justify-content:center;font-weight:800;color:#fff}
nav{display:flex;gap:4px;flex:1}
nav button{background:transparent;border:none;color:var(--dim);padding:8px 16px;border-radius:10px;font-size:14px;font-weight:600;cursor:pointer}
nav button.active{background:rgba(255,109,46,.15);color:var(--accent)}
.iptv-status{font-size:11px;color:var(--dim)}
.iptv-status.ok{color:var(--ok)}
/* layout */
main{flex:1;display:flex;overflow:hidden}
.tab{flex:1;overflow-y:auto;padding:16px;display:none}
.tab.active{display:block}
.searchbar{display:flex;gap:8px;margin-bottom:14px}
input[type=text]{background:var(--card2);border:1px solid var(--border);color:var(--text);padding:9px 14px;border-radius:10px;font-size:13px;outline:none}
input[type=text]:focus{border-color:var(--accent)}
.searchbar input{flex:1}
button.btn{background:var(--accent);border:none;color:#fff;padding:9px 18px;border-radius:10px;font-size:13px;font-weight:700;cursor:pointer}
button.btn:hover{filter:brightness(1.12)}
button.btn.ghost{background:#1B2338;color:var(--text)}
/* grids */
.grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(150px,1fr));gap:12px}
.card{background:var(--card);border:1px solid var(--border);border-radius:14px;overflow:hidden;cursor:pointer;transition:.15s;position:relative}
.card:hover{transform:translateY(-2px);border-color:rgba(255,109,46,.45)}
.card img{width:100%;aspect-ratio:2/3;object-fit:cover;background:var(--card2);display:block}
.card.live img{aspect-ratio:16/9}
.card .t{padding:8px 10px;font-size:12px;line-height:1.5;height:52px;overflow:hidden;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical}
.card .star{position:absolute;top:6px;left:6px;background:rgba(0,0,0,.55);border:none;border-radius:50%;width:28px;height:28px;color:#fff;font-size:14px;cursor:pointer;z-index:2}
.card .star.on{color:#FFC107}
.badge-live{position:absolute;top:6px;right:6px;background:var(--err);color:#fff;font-size:10px;font-weight:700;padding:2px 8px;border-radius:20px}
/* rows (history / downloads) */
.rows{display:flex;flex-direction:column;gap:8px}
.row-item{display:flex;align-items:center;gap:10px;background:var(--card);border:1px solid var(--border);border-radius:12px;padding:10px 14px}
.row-item .t{flex:1;font-size:13px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;cursor:pointer}
.row-item .meta{font-size:11px;color:var(--dim);white-space:nowrap}
.row-item .x{color:var(--err);cursor:pointer;padding:0 4px;font-size:14px}
.pbar{height:4px;background:#222b40;border-radius:4px;overflow:hidden;margin-top:5px}
.pbar>div{height:100%;background:var(--accent);border-radius:4px}
.addrow{display:flex;gap:8px;margin-bottom:16px}
.addrow input{flex:1;padding:11px 14px;font-size:14px}
/* sections */
h3.sec{font-size:14px;color:var(--accent);margin:18px 0 10px}
.empty{text-align:center;color:var(--dim);padding:40px 0;font-size:13px}
/* player overlay */
#player{position:fixed;inset:0;background:#000;z-index:50;display:none;flex-direction:column}
#player.open{display:flex}
#pbar-top{display:flex;align-items:center;gap:12px;padding:10px 16px;background:linear-gradient(#000c,#0000);position:absolute;top:0;left:0;right:0;z-index:51}
#ptitle{flex:1;font-size:14px;font-weight:600;text-shadow:0 1px 4px #000}
#pbar-top button{background:rgba(20,27,45,.75);border:1px solid var(--border);color:#fff;border-radius:10px;padding:7px 14px;font-size:13px;cursor:pointer}
.vwrap{flex:1;position:relative}
#subOverlay{position:absolute;left:5%;right:5%;bottom:12%;text-align:center;pointer-events:none;z-index:56;display:none;direction:rtl;font-family:'Segoe UI',Tahoma,Arial,sans-serif;color:#fff;font-weight:600;font-size:clamp(16px,2.1vw,34px);line-height:1.4;text-shadow:0 2px 4px rgba(0,0,0,.9),0 0 8px rgba(0,0,0,.6);white-space:pre-wrap}
video{position:absolute;inset:0;width:100%;height:100%}
/* شريط أدوات الفيديو: بدون تعتيم أسفل الشاشة عند تحريك الماوس */
video::-webkit-media-controls-panel{background-image:none!important;background-color:transparent!important}
video::-webkit-media-controls-gradient{display:none!important}
video::-webkit-media-controls-enclosure{background:transparent!important}
video::-webkit-media-controls{background:transparent!important}
#pinfo{position:absolute;bottom:70px;left:14px;max-width:min(430px,72%);background:rgba(4,8,16,.86);color:#cfd8e3;font:11.5px/1.65 Consolas,Menlo,monospace;padding:9px 11px;border-radius:10px;display:none;z-index:51;white-space:pre-wrap;direction:rtl;text-align:right;max-height:66%;overflow:auto;border:1px solid rgba(255,255,255,.14);box-shadow:0 6px 24px rgba(0,0,0,.45)}
#pinfo b{color:#F37045;font-weight:700}
#pinfo .ihead{display:flex;gap:6px;justify-content:space-between;align-items:center;margin-bottom:6px;direction:ltr}
#pinfo .ihead button{background:#1B2438;border:1px solid rgba(255,255,255,.15);color:#cfd8e3;border-radius:7px;padding:3px 9px;font-size:11px;cursor:pointer}
#subsMenu,#audioMenu{position:absolute;bottom:112px;left:14px;display:none;flex-direction:column;gap:4px;background:rgba(4,8,16,.94);border:1px solid rgba(255,255,255,.15);border-radius:10px;padding:8px;z-index:53;min-width:190px;max-height:52%;overflow:auto;box-shadow:0 8px 26px rgba(0,0,0,.5)}
#subsMenu button,#audioMenu button{background:#141B2D;border:1px solid rgba(255,255,255,.12);color:#cfd8e3;border-radius:8px;padding:7px 10px;font-size:12px;cursor:pointer;text-align:right}
#subsMenu button:hover,#audioMenu button:hover{border-color:#F37045;color:#fff}
#subsMenu button.on,#audioMenu button.on{background:#F37045;border-color:#F37045;color:#fff;font-weight:700}
#subsMenu .sm-h,#audioMenu .sm-h{font-size:11px;color:#8FA0B5;padding:2px 4px 4px}
/* modal */
#modal{position:fixed;inset:0;background:#000b;z-index:60;display:none;align-items:center;justify-content:center}
#modal.open{display:flex}
.mbox{background:var(--card);border:1px solid var(--border);border-radius:18px;width:min(860px,94vw);max-height:88vh;display:flex;flex-direction:column;overflow:hidden}
.mhead{display:flex;align-items:center;gap:10px;padding:14px 18px;border-bottom:1px solid var(--border)}
.mhead img{width:60px;border-radius:8px}
.mhead .t{flex:1}
.mhead h2{font-size:17px}
.mhead .sub{font-size:12px;color:var(--dim);margin-top:3px}
.mbody{overflow-y:auto;padding:14px 18px}
.seasons{display:flex;gap:6px;flex-wrap:wrap;margin-bottom:12px}
.seasons button{background:var(--card2);border:1px solid var(--border);color:var(--text);padding:6px 14px;border-radius:20px;font-size:12px;cursor:pointer}
.seasons button.on{background:var(--accent);border-color:var(--accent);color:#fff;font-weight:700}
.ep{display:flex;align-items:center;gap:10px;padding:9px 12px;background:var(--card2);border-radius:10px;margin-bottom:6px;cursor:pointer;font-size:13px}
.ep:hover{background:#18203A}
.ep .n{color:var(--dim);width:34px}
.mclose{background:none;border:none;color:var(--dim);font-size:22px;cursor:pointer;padding:0 4px}
.toast{position:fixed;bottom:22px;right:50%;transform:translateX(50%);background:#1B2338;border:1px solid var(--border);color:var(--text);padding:10px 22px;border-radius:12px;font-size:13px;z-index:99;opacity:0;transition:.25s;pointer-events:none}
.toast.show{opacity:1}
/* watch party */
#pbar-top .party-dot{display:inline-block;width:8px;height:8px;border-radius:50%;background:var(--dim);margin-inline-start:6px;vertical-align:2px}
#pbar-top .party-dot.on{background:var(--ok);box-shadow:0 0 8px var(--ok)}
#partyModal{position:fixed;inset:0;background:#000b;z-index:70;display:none;align-items:center;justify-content:center}
#partyModal.open{display:flex}
.pbox{background:var(--card);border:1px solid var(--border);border-radius:18px;width:min(440px,94vw);padding:22px;display:flex;flex-direction:column;gap:14px}
.pbox h3{margin:0;font-size:16px}
.prow{display:flex;gap:8px;align-items:center;flex-wrap:wrap}
.pbtn{background:#1B2338;border:1px solid var(--border);color:var(--text);border-radius:10px;padding:9px 14px;font-size:13px;cursor:pointer;flex:1;text-align:center}
.pbtn.primary{background:var(--accent);border-color:var(--accent);color:#fff;font-weight:700}
.pbtn:hover{filter:brightness(1.12)}
.pcode{font-size:22px;font-weight:800;letter-spacing:2px;color:var(--accent);direction:ltr}
.pstatus{font-size:12px;color:var(--dim);display:flex;align-items:center;gap:8px;flex:1}
.pdot{width:9px;height:9px;border-radius:50%;background:var(--dim);display:inline-block}
.pdot.ok{background:var(--ok);box-shadow:0 0 8px var(--ok)}
.pdot.warn{background:#FFC107}
.pinput{background:var(--card2);border:1px solid var(--border);color:var(--text);padding:9px 14px;border-radius:10px;font-size:14px;outline:none;direction:ltr;text-align:center;letter-spacing:2px;flex:1}
.pinput:focus{border-color:var(--accent)}
.preact{display:flex;gap:8px;justify-content:center;flex-wrap:wrap}
.preact button{background:var(--card2);border:1px solid var(--border);border-radius:50%;width:42px;height:42px;font-size:20px;cursor:pointer}
.preact button:hover{background:#1c2642;transform:scale(1.1)}
.pchat{display:flex;gap:8px}
.pchat input{flex:1;background:var(--card2);border:1px solid var(--border);color:var(--text);padding:8px 12px;border-radius:10px;font-size:12px;outline:none}
.pchat input:focus{border-color:var(--accent)}
.femoji{position:absolute;bottom:90px;left:50%;font-size:44px;pointer-events:none;z-index:52;animation:flyUp 2.4s cubic-bezier(.25,1,.5,1) forwards}
@keyframes flyUp{0%{opacity:0;transform:translate(-50%,30px) scale(.6)}15%{opacity:1;transform:translate(-50%,0) scale(1.25)}80%{opacity:.9}100%{opacity:0;transform:translate(-50%,-380px) scale(1.7)}}
::-webkit-scrollbar{width:9px;height:9px}
::-webkit-scrollbar-thumb{background:#232d47;border-radius:9px}
/* mini player */
body.mini{overflow:hidden}
body.mini header,body.mini main,body.mini #partyModal,body.mini #modal,body.mini #shortcutsModal,body.mini #playlistPanel{display:none!important}
body.mini #player{display:flex!important;position:fixed;inset:0}
body.mini #pBackBtn{display:none!important}
body.mini #miniCloseBtn{display:inline-block!important}
/* playlist drawer */
#playlistPanel{position:fixed;top:0;bottom:0;left:0;width:340px;background:var(--card);border-right:1px solid var(--border);z-index:85;display:none;flex-direction:column;box-shadow:4px 0 24px rgba(0,0,0,.7)}
#playlistPanel.open{display:flex}
.pl-item{display:flex;align-items:center;gap:8px;background:var(--card2);border:1px solid var(--border);border-radius:10px;padding:8px 10px;cursor:pointer;font-size:12px;transition:.15s}
.pl-item:hover{border-color:var(--accent)}
.pl-item.active{border-color:var(--accent);background:rgba(255,109,46,.15)}
.pl-item .pl-title{flex:1;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.pl-btn{background:none;border:none;color:var(--dim);cursor:pointer;padding:2px 4px;font-size:12px;border-radius:4px}
.pl-btn:hover{color:var(--text);background:rgba(255,255,255,.1)}
/* audio boost */
#audioBoostPanel{position:fixed;bottom:75px;left:14px;background:var(--card);border:1px solid var(--border);border-radius:14px;padding:16px;z-index:75;width:290px;box-shadow:0 8px 24px rgba(0,0,0,.6);display:none}
/* shortcuts modal */
#shortcutsModal{position:fixed;inset:0;background:#000b;z-index:90;display:none;align-items:center;justify-content:center}
#shortcutsModal.open{display:flex}
/* stats modal & grid */
#statsModal{position:fixed;inset:0;background:#000b;z-index:90;display:none;align-items:center;justify-content:center}
#statsModal.open{display:flex}
.stats-grid{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;margin-bottom:14px}
.stat-card{background:var(--card2);border:1px solid var(--border);border-radius:12px;padding:12px 10px;text-align:center;display:flex;flex-direction:column;gap:6px}
.stat-val{font-size:18px;font-weight:800;color:var(--accent);line-height:1.2}
.stat-lbl{font-size:11px;color:var(--dim)}
/* share modal */
#shareModal{position:fixed;inset:0;background:#000b;z-index:92;display:none;align-items:center;justify-content:center}
#shareModal.open{display:flex}
/* shutdown overlay */
#shutdownOverlay{position:fixed;inset:0;background:rgba(0,0,0,.88);z-index:999;display:none;align-items:center;justify-content:center;flex-direction:column;gap:18px;backdrop-filter:blur(6px)}
/* suggest card */
#suggestCard{background:linear-gradient(135deg,rgba(255,109,46,.12),rgba(20,27,45,.8));border:1px solid rgba(255,109,46,.35);border-radius:14px;padding:12px 16px;margin-bottom:16px;display:none;align-items:center;justify-content:space-between;gap:12px}
/* v7.21 player polish fallbacks (refined in assets/stremio.css) */
#pMediaBadge{display:none;align-items:center;gap:4px;padding:3px 9px;border-radius:8px;font-size:11px;font-weight:700;background:rgba(255,255,255,.08);border:1px solid rgba(255,255,255,.16);color:#E6EDF3;white-space:nowrap;direction:ltr}
#pTorrentPill{display:none;align-items:center;gap:5px;padding:3px 9px;border-radius:8px;font-size:11px;font-weight:700;background:rgba(56,189,248,.14);border:1px solid rgba(56,189,248,.35);color:#7DD3FC;white-space:nowrap;direction:ltr}
#stremioStreamsBtn{display:none;background:rgba(255,109,46,.18);border:1px solid rgba(255,109,46,.45);color:#FFB38E;border-radius:8px;padding:5px 10px;font-size:12px;font-weight:700;cursor:pointer;white-space:nowrap}
#stremioNextEpBanner{position:absolute;left:22px;bottom:78px;z-index:58;display:none;align-items:center;gap:14px;max-width:440px;background:rgba(12,17,30,.94);border:1px solid rgba(255,109,46,.45);border-radius:14px;padding:12px 16px;color:#fff;box-shadow:0 12px 32px rgba(0,0,0,.55);backdrop-filter:blur(10px)}
#stremioNextEpBanner[hidden]{display:none!important}
</style>
<link rel="stylesheet" href="/assets/library-upgrades.css">
<link rel="stylesheet" href="/assets/epg-upgrades.css">
<link rel="stylesheet" href="/assets/backup-upgrades.css">
<link rel="stylesheet" href="/assets/update-upgrades.css">
<link rel="stylesheet" href="/assets/stremio.css">
</head>
<body>
<header>
<div class="logo">▶</div>
<span style="font-size:11px;color:var(--dim);font-weight:700;margin-inline-end:6px">v7.21.0</span>
<nav id="tabs">
<button data-tab="home" class="active">🔗 روابطي</button>
<button data-tab="stremio">🎬 Stremio</button>
<button data-tab="live">📡 بث مباشر</button>
<button data-tab="movies">🎬 أفلام</button>
<button data-tab="series">📺 مسلسلات</button>
<button data-tab="fav">⭐ المفضلة</button>
<button data-tab="downloads">⬇️ التحميلات<span id="dlBadge" style="display:none;background:var(--accent);color:#fff;font-size:10px;border-radius:10px;padding:1px 7px;margin-inline-start:6px;vertical-align:2px"></span></button>
<button data-tab="settings">⚙️</button>
</nav>
<button id="lanSyncBtn" class="btn ghost" style="padding:4px 10px;font-size:12px" onclick="openLanSyncEntry()" title="مزامنة الأجهزة عبر الشبكة المحلية (PC ↔ الجوال)">📱 مزامنة الأجهزة</button>
<button class="btn ghost" style="padding:4px 10px;font-size:12px" onclick="togglePlaylistPanel()" title="قائمة التشغيل">📚 قائمتي (<span id="plCount">0</span>)</button>
<button class="btn ghost" style="padding:4px 10px;font-size:12px" onclick="toggleShortcutsModal()" title="اختصارات لوحة المفاتيح">⌨️</button>
<button id="statsBtn" class="btn ghost" style="padding:4px 10px;font-size:12px" onclick="openStatsModal()" title="إحصائيات المشاهدة">📊</button>
<span style="font-size:10px;color:var(--dim)">بيانات محلية</span>
<span class="iptv-status" id="iptvStatus">IPTV…</span>
<select id="subQuick" onchange="switchSub(this.value)" title="الاشتراك النشط" style="background:#141B2D;border:1px solid var(--border);color:var(--text);border-radius:8px;padding:3px 6px;font-size:11px;max-width:140px;margin-inline-start:6px"></select>
</header>
<main>
<!-- HOME -->
<section class="tab active" id="tab-home">
  <div class="addrow">
    <input type="text" id="linkInput" placeholder="الصق رابط فيديو (يوتيوب، m3u8، mp4، انستا/تيك توك ...)">
    <button class="btn" onclick="playLink()">تشغيل ▶</button>
    <button class="btn ghost" onclick="downloadLink()">⬇️ تحميل</button>
  </div>
  <div id="suggestCard">
    <div style="display:flex;align-items:center;gap:10px;flex:1;overflow:hidden">
      <span style="font-size:22px;flex-shrink:0">💡</span>
      <div style="overflow:hidden">
        <div id="suggestCardText" style="font-weight:700;font-size:13px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis"></div>
        <div id="suggestCardSub" style="font-size:11px;color:var(--dim);margin-top:2px"></div>
      </div>
    </div>
    <div style="display:flex;gap:8px;align-items:center;flex-shrink:0">
      <button class="btn" style="padding:6px 14px;font-size:12px" onclick="playSuggested()">▶ متابعة</button>
      <button class="btn ghost" style="padding:6px 10px;font-size:12px" onclick="dismissSuggested()" title="إخفاء لهذا اليوم">✕ إخفاء</button>
    </div>
  </div>
  <h3 class="sec">تابع من حيث وقفت</h3>
  <div class="rows" id="history"></div>
</section>

<!-- STREMIO -->
<section class="tab" id="tab-stremio">
  <div id="stremioRoot"></div>
</section>

<!-- LIVE -->
<section class="tab" id="tab-live">
  <div class="searchbar"><input type="text" id="qLive" placeholder="ابحث في القنوات..." oninput="renderLive()"></div>
  <div class="rows" id="liveCats" style="flex-direction:row;flex-wrap:wrap;gap:6px;margin-bottom:12px"></div>
  <div class="grid" id="liveGrid"></div>
</section>

<!-- MOVIES -->
<section class="tab" id="tab-movies">
  <div class="searchbar"><input type="text" id="qMovies" placeholder="ابحث في الأفلام..." oninput="renderMovies()"></div>
  <div class="rows" id="movieCats" style="flex-direction:row;flex-wrap:wrap;gap:6px;margin-bottom:12px"></div>
  <div class="grid" id="moviesGrid"></div>
</section>

<!-- SERIES -->
<section class="tab" id="tab-series">
  <div class="searchbar"><input type="text" id="qSeries" placeholder="ابحث في المسلسلات..." oninput="renderSeries()"></div>
  <div class="rows" id="seriesCats" style="flex-direction:row;flex-wrap:wrap;gap:6px;margin-bottom:12px"></div>
  <div class="grid" id="seriesGrid"></div>
</section>

<!-- FAVORITES -->
<section class="tab" id="tab-fav">
  <div class="grid" id="favGrid"></div>
  <div class="empty" id="favEmpty" style="display:none">ما أضفت شي للمفضلة بعد — اضغط ⭐ على أي قناة أو فيلم أو مسلسل</div>
</section>

<!-- DOWNLOADS -->
<section class="tab" id="tab-downloads">
  <div style="display:flex;gap:8px;margin-bottom:14px;align-items:center;flex-wrap:wrap">
    <button class="btn ghost" style="padding:6px 14px;font-size:12px" onclick="cleanDownloads('incomplete')">🧹 تنظيف غير المكتمل</button>
    <button class="btn ghost" style="padding:6px 14px;font-size:12px" onclick="cleanDownloads('dupes')">👥 حذف المكرر</button>
    <button class="btn ghost" style="padding:6px 14px;font-size:12px;margin-inline-start:auto" onclick="openDlFolder()">📂 فتح المجلد</button>
  </div>
  <div class="rows" id="dlRows"></div>
  <div class="empty" id="dlEmpty" style="display:none">ما فيه تحميلات نشطة</div>
</section>

<!-- SETTINGS -->
<section class="tab" id="tab-settings">
  <h3 class="sec">⚙️ الإعدادات</h3>
  <div style="display:flex;flex-direction:column;gap:18px;max-width:640px">
    <div style="background:var(--card);border:1px solid var(--border);border-radius:14px;padding:16px">
      <div style="font-weight:700;margin-bottom:10px">📂 مكان حفظ التحميلات</div>
      <div style="display:flex;gap:8px">
        <input type="text" id="setDlDir" style="flex:1;background:#141B2D;border:1px solid var(--border);color:var(--text);border-radius:10px;padding:9px 12px;font-size:12px" readonly>
        <button class="btn ghost" onclick="pickDlDir()">تغيير</button>
        <button class="btn ghost" onclick="openDlFolder()">فتح المجلد 📂</button>
      </div>
    </div>
    <div style="background:var(--card);border:1px solid var(--border);border-radius:14px;padding:16px">
      <div style="font-weight:700;margin-bottom:10px">📡 اشتراكات IPTV (Xtream)</div>
      <button onclick="runDiag()" style="width:100%;background:#1B2438;border:1px solid var(--border);color:var(--text);border-radius:10px;padding:9px;font-size:13px;cursor:pointer;margin-bottom:8px">🩺 تشخيص المشكلة</button>
      <button onclick="runSelfTest()" style="width:100%;background:#26313F;border:1px solid var(--border);color:var(--text);border-radius:10px;padding:9px;font-size:13px;cursor:pointer;margin-bottom:10px">🎬 اختبار تشغيل حلقة (5 ثوانٍ)</button>
      <pre id="diagOut" onclick="selectDiag()" style="display:none;white-space:pre-wrap;word-break:break-all;background:#0E1526;border:1px solid var(--border);border-radius:10px;padding:10px;font-size:11px;max-height:260px;overflow:auto;margin-bottom:8px;user-select:text;cursor:text"></pre>
      <button id="diagCopy" onclick="copyDiag()" style="display:none;width:100%;background:#1F6F43;border:1px solid #2E9E5F;color:#fff;border-radius:10px;padding:9px;font-size:13px;cursor:pointer;margin-bottom:10px">📋 نسخ التقرير كامل</button>
      <div id="subsList" style="display:flex;flex-direction:column;gap:8px;margin-bottom:14px"></div>
      <label style="font-size:11px;color:var(--dim)">اسم الاشتراك</label>
      <input type="text" id="subName" placeholder="مثال: My Provider" style="width:100%;background:#141B2D;border:1px solid var(--border);color:var(--text);border-radius:10px;padding:9px 12px;font-size:13px;margin:4px 0 10px">
      <label style="font-size:11px;color:var(--dim)">السيرفر (host أو host:port — اتركه فاضي للكشف التلقائي)</label>
      <input type="text" id="subHost" dir="ltr" placeholder="host:port" style="width:100%;background:#141B2D;border:1px solid var(--border);color:var(--text);border-radius:10px;padding:9px 12px;font-size:13px;margin:4px 0 10px">
      <label style="font-size:11px;color:var(--dim)">اسم المستخدم</label>
      <input type="text" id="subUser" dir="ltr" style="width:100%;background:#141B2D;border:1px solid var(--border);color:var(--text);border-radius:10px;padding:9px 12px;font-size:13px;margin:4px 0 10px">
      <label style="font-size:11px;color:var(--dim)">كلمة السر</label>
      <input type="password" id="subPass" dir="ltr" style="width:100%;background:#141B2D;border:1px solid var(--border);color:var(--text);border-radius:10px;padding:9px 12px;font-size:13px;margin:4px 0 12px">
      <div style="display:flex;gap:8px;align-items:center;flex-wrap:wrap">
        <button class="btn" onclick="saveSub()">حفظ وفحص الاشتراك</button>
        <button class="btn ghost" onclick="newSubForm()">➕ اشتراك جديد</button>
        <span id="subTest" style="font-size:12px;color:var(--dim)"></span>
      </div>
      <div id="subHint" style="font-size:11px;color:var(--dim);margin-top:8px"></div>
    </div>
    <div style="background:var(--card);border:1px solid var(--border);border-radius:14px;padding:16px">
      <div style="font-weight:700;margin-bottom:4px">🖥️ سيرفر الاشتراك النشط</div>
      <div id="setHost" dir="ltr" style="font-size:13px;color:var(--dim);margin-bottom:10px"></div>
      <button class="btn ghost" onclick="switchHost()">تبديل لسيرفر شغال تلقائياً 🔄</button>
    </div>
    <div style="background:var(--card);border:1px solid var(--border);border-radius:14px;padding:16px">
      <div style="font-weight:700;margin-bottom:4px">🔄 محرك الروابط (yt-dlp)</div>
      <div id="ytdlpInfo" dir="ltr" style="font-size:12px;color:var(--dim);margin-bottom:10px">جاري الفحص...</div>
      <button class="btn ghost" onclick="checkYtdlp()">فحص التحديثات</button>
      <button class="btn" id="ytdlpUpdBtn" style="display:none;margin-right:6px" onclick="updateYtdlp()">⬆️ تحديث الآن</button>
    </div>
    <div style="background:var(--card);border:1px solid var(--border);border-radius:14px;padding:16px">
      <div style="font-weight:700;margin-bottom:4px">🧹 البيانات</div>
      <div style="font-size:12px;color:var(--dim);margin-bottom:10px">مسح سجل المشاهدة (أماكن التوقف)</div>
      <button class="btn ghost" style="color:#ff6b6b;border-color:#ff6b6b55" onclick="clearHistory()">مسح السجل</button>
    </div>
    <div style="background:var(--card);border:1px solid var(--border);border-radius:14px;padding:16px">
      <div style="font-weight:700;margin-bottom:4px">🔄 مزامنة الأجهزة والـ Trakt</div>
      <div style="font-size:12px;color:var(--dim);margin-bottom:10px" id="syncInfo">🔒 المزامنة السحابية معطّلة — يمكنك المزامنة محلياً عبر Wi-Fi / QR بين الكمبيوتر والجوال</div>
      <div style="display:flex;gap:8px;flex-wrap:wrap">
        <button class="btn" style="padding:7px 14px;font-size:12px" onclick="openLanSyncEntry()">📱 مزامنة الأجهزة</button>
        <button class="btn ghost" style="padding:7px 14px;font-size:12px" onclick="openTraktEntry()">📺 مزامنة Trakt</button>
      </div>
    </div>
    <div style="background:var(--card);border:1px solid var(--border);border-radius:14px;padding:16px">
      <div style="font-weight:700;margin-bottom:8px">ℹ️ معلومات التطبيق والسجلات</div>
      <div style="display:flex;justify-content:space-between;align-items:center;font-size:13px;padding:4px 0">
        <span style="color:var(--dim)">الإصدار الحالي:</span>
        <span style="font-weight:700;color:var(--accent)" id="appVerLabel">v7.21.0</span>
      </div>
      <div style="display:flex;justify-content:space-between;align-items:center;font-size:12px;padding:4px 0;color:var(--dim)">
        <span>مسار ملف السجلات (Log):</span>
        <span dir="ltr" style="font-size:11px;user-select:text" id="appLogPathTxt">%LOCALAPPDATA%\MyPlyrDesktop\logs\myplyr.log</span>
      </div>
      <div style="margin-top:10px;display:flex;gap:8px">
        <button class="btn ghost" style="padding:5px 12px;font-size:11px" onclick="openLogFolder()">📂 فتح مجلد السجلات (Logs)</button>
      </div>
    </div>
  </div>
</section>
</main>

<!-- PLAYER -->
<div id="player">
  <div id="pbar-top">
    <button id="pBackBtn" onclick="closePlayer()">رجوع ⟩</button>
    <button id="miniCloseBtn" class="btn" style="display:none;padding:5px 12px;font-size:12px" onclick="closeMiniToParent()">◀ عودة للرئيسي</button>
    <span id="ptitle"></span>
    <button id="shutdownToggle" class="btn ghost" style="padding:4px 8px;font-size:11px;display:inline-flex;align-items:center;gap:4px" onclick="toggleShutdownAfterEpisode()" title="إطفاء الجهاز بعد انتهاء الحلقة"><span>⏻</span> <span id="shutdownToggleTxt">أطفئ بعد الحلقة</span></button>
    <div style="display:inline-flex;align-items:center;gap:4px;background:rgba(20,27,45,.75);padding:3px 8px;border-radius:8px;border:1px solid var(--border);font-size:11px">
      <span>⏱️</span>
      <input type="range" id="speedSlider" min="0.5" max="3" step="0.25" value="1" style="width:65px;cursor:pointer" oninput="setSpeed(this.value)">
      <span id="speedTxt" style="min-width:28px;font-weight:700">1x</span>
    </div>
    <button id="volBtn" onclick="toggleMute()" title="كتم/فك الصوت (عجلة الفأرة للصوت)">🔊</button>
    <button onclick="takeSnapshot()" title="لقطة شاشة (S)">📸</button>
    <button id="shareBtn" onclick="shareMoment()" title="مشاركة لحظة">📤</button>
    <button onclick="cycleAspectRatio()" title="نسبة العرض (A)">📐</button>
    <button id="audioTracksBtn" onclick="toggleAudioMenu()" title="المسارات الصوتية (B)">🎧</button>
    <button id="boostBtn" onclick="toggleAudioBoostPanel()" title="تعزيز وتضخيم الصوت (V)">🎚️<span id="boostDot" class="party-dot"></span></button>
    <button onclick="togglePlaylistPanel()" title="قائمة التشغيل">📚</button>
    <button id="pipBtn" onclick="togglePiP()" title="صورة داخل صورة - نافذة عائمة (P)">🖼️</button>
    <button onclick="openMiniPlayer()" title="نافذة مصغرة (Mini-player)">⧉</button>
    <span id="pMediaBadge" class="p-media-badge" style="display:none" title="جودة الفيديو والصوت"></span>
    <span id="pTorrentPill" class="p-torrent-pill" style="display:none" title="حالة بث التورنت المباشر"></span>
    <button id="stremioStreamsBtn" class="stremio-streams-btn" style="display:none" onclick="toggleInPlayerStreams()" title="تبديل مصدر البث">⚡ المصادر</button>
    <select id="pq" style="display:none;background:#141B2D;border:1px solid rgba(255,255,255,.1);color:#fff;border-radius:8px;padding:6px 10px;font-size:12px"></select>
    <!-- v7.16: المشاهدة الجماعية معطّلة — لا اتصال بـntfy.sh -->
    <button onclick="toggleInfo()" title="خصائص الفيديو (I)">ⓘ</button>
    <button id="ccBtn" onclick="openPlayerSubtitles()" title="الترجمة (C)">CC<span id="ccDot" class="party-dot"></span><span id="ccBadge" class="stremio-cc-badge" style="display:none"></span></button>
    <button id="barToggle" onclick="toggleBar()" title="إظهار/إخفاء شريط التحكم (H)">▭</button>
    <button onclick="togglePlog()" title="سجل المشغّل للتشخيص">🐞</button>
  </div>
  <div id="playerWrap" class="vwrap"><video id="vid" controls controlslist="nodownload" crossorigin="anonymous"></video>
  <div id="subOverlay"></div>
    <div id="prepBox" style="display:none;position:absolute;inset:0;z-index:60;background:rgba(4,8,16,.94);align-items:center;justify-content:center;flex-direction:column;gap:14px;color:#fff;text-align:center;padding:24px">
      <div style="font-size:34px">⏳</div>
      <div id="prepText" style="font-size:14px;line-height:1.6">جاري تجهيز الحلقة…</div>
      <div style="width:70%;max-width:420px;height:8px;background:#1B2438;border-radius:99px;overflow:hidden">
        <div id="prepBar" style="width:0%;height:100%;background:linear-gradient(90deg,#F37045,#F15A2B);transition:width .4s"></div>
      </div>
      <button onclick="prepStartNow()" style="background:#1B2438;border:1px solid rgba(255,255,255,.15);color:#fff;border-radius:10px;padding:9px 16px;font-size:13px;cursor:pointer">▶ ابدأ الآن بدون انتظار</button>
      <div style="font-size:11px;color:#8FA0B5">المدة الكاملة والقفز داخل الحلقة يشتغلوا بعد اكتمال التجهيز</div>
    </div>
    <div id="stremioTorrentHud" class="stremio-torrent-hud" hidden>
      <div class="stremio-torrent-card">
        <div id="stremioTorrentTitle" class="stremio-torrent-title">جاري تحضير بث التورنت…</div>
        <div id="stremioTorrentStatus" class="stremio-torrent-status">جاري الاتصال بالأقران…</div>
        <div class="stremio-torrent-bar"><div id="stremioTorrentFill" class="stremio-torrent-bar-fill"></div></div>
        <div class="stremio-torrent-metrics">
          <div class="stremio-torrent-metric"><strong id="stremioTorrentPeers">0 / 0</strong><span>بذور / أقران</span></div>
          <div class="stremio-torrent-metric"><strong id="stremioTorrentSpeed">0 KB/s</strong><span>سرعة التحميل</span></div>
          <div class="stremio-torrent-metric"><strong id="stremioTorrentPct">0%</strong><span>التخزين المؤقت</span></div>
        </div>
        <div class="stremio-torrent-actions">
          <button type="button" class="stremio-torrent-cancel" onclick="cancelStremioTorrent()">✕ إلغاء</button>
        </div>
      </div>
    </div>
    <div id="stremioNextEpBanner" class="stremio-next-ep-banner" hidden>
      <div class="stremio-next-ep-info">
        <div class="stremio-next-ep-kicker">⏭ الحلقة التالية</div>
        <div id="stremioNextEpTitle" class="stremio-next-ep-title"></div>
        <div id="stremioNextEpSub" class="stremio-next-ep-sub"></div>
      </div>
      <div class="stremio-next-ep-actions">
        <button type="button" id="stremioNextEpPlay" class="stremio-btn-primary">▶ تشغيل الآن</button>
        <button type="button" id="stremioNextEpCancel" class="stremio-btn-ghost">إلغاء</button>
      </div>
    </div><div id="subsMenu"></div><div id="audioMenu"></div><div id="pinfo"></div><div id="emojiLayer" style="position:absolute;inset:0;pointer-events:none;z-index:52;overflow:hidden"></div></div>
</div>

<!-- WATCH PARTY -->
<div id="partyModal"><div class="pbox">
  <h3>👥 المشاهدة الجماعية</h3>
  <div id="partyIdle">
    <div style="font-size:12px;color:var(--dim);line-height:1.8">شاهد مع أصدقائك نفس الفيديو في نفس اللحظة — متوافق مع مشغل الجوال MyPlyr والمتصفح (آيفون / أندرويد / كمبيوتر). صديقك يدخل رمز الغرفة أو يفتح رابط الدعوة ويلحق معك مباشرة.</div>
    <div class="prow"><button class="pbtn primary" onclick="partyCreate()">إنشاء غرفة 🎬</button><button class="pbtn" onclick="partyJoin()">الانضمام لغرفة</button></div>
    <div class="prow" id="partyJoinRow" style="display:none">
      <input class="pinput" id="partyCodeInput" placeholder="رمز الغرفة — مثال WP-6901" maxlength="20">
      <button class="pbtn primary" onclick="partyJoinGo()">انضمام ▶</button>
    </div>
  </div>
  <div id="partyActive" style="display:none">
    <div class="prow"><span class="pstatus"><span class="pdot" id="partyDot2"></span><span id="partyStatusTxt">جاري الاتصال...</span></span><span class="pcode" id="partyCodeTxt" dir="ltr"></span></div>
    <div style="font-size:12px;color:var(--dim)" id="partyRoleTxt"></div>
    <div style="font-size:12px;color:var(--dim)" id="partyPeersTxt"></div>
    <div class="prow">
      <button class="pbtn" onclick="partyCopyLink()">📋 نسخ رابط الدعوة</button>
      <button class="pbtn" onclick="partyCopyCode()">🔑 نسخ الرمز</button>
    </div>
    <div class="preact">
      <button onclick="sendReaction('🔥')">🔥</button><button onclick="sendReaction('❤️')">❤️</button><button onclick="sendReaction('😂')">😂</button><button onclick="sendReaction('👏')">👏</button><button onclick="sendReaction('🍿')">🍿</button><button onclick="sendReaction('😱')">😱</button>
    </div>
    <div class="pchat">
      <input id="partyChatInput" placeholder="اكتب رسالة سريعة..." maxlength="120" onkeydown="if(event.key==='Enter')partyChat()">
      <button class="pbtn" style="flex:0 0 auto" onclick="partyChat()">إرسال</button>
    </div>
    <button class="pbtn" style="color:#F85149;border-color:#F8514955" onclick="partyLeave()">🚪 مغادرة الغرفة</button>
  </div>
</div></div>

<!-- SERIES MODAL -->
<div id="modal"><div class="mbox">
  <div class="mhead">
    <img id="mImg" src="">
    <div class="t"><h2 id="mTitle"></h2><div class="sub" id="mSub"></div></div>
    <button class="mclose" onclick="closeModal()">✕</button>
  </div>
  <div class="mbody">
    <div class="seasons" id="mSeasons"></div>
    <div id="mEpisodes"></div>
  </div>
</div></div>

<!-- SHORTCUTS MODAL -->
<div id="shortcutsModal">
  <div class="mbox" style="max-width:560px;padding:20px;direction:rtl">
    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:14px;border-bottom:1px solid var(--border);padding-bottom:10px">
      <h3 style="margin:0;font-size:16px">⌨️ اختصارات لوحة المفاتيح</h3>
      <button class="mclose" onclick="toggleShortcutsModal()">✕</button>
    </div>
    <table style="width:100%;font-size:13px;border-collapse:collapse">
      <tbody>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold;width:140px">Space / K</td><td>تشغيل / إيقاف مؤقت</td></tr>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold">← / →</td><td>تقديم / ترجيع 10 ثوانٍ (Shift: 30ث)</td></tr>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold">J / L</td><td>ترجيع 3 ثوانٍ / تقديم 3 ثوانٍ</td></tr>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold">, / .</td><td>إطار سابق / إطار تالٍ (0.1 ثانية)</td></tr>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold">0 - 9</td><td>القفز السريع لنسبة مئوية (0% - 90%)</td></tr>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold">+ / - / [ / ]</td><td>زيادة / إنقاص سرعة التشغيل (0.25x - 4x)</td></tr>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold">\</td><td>إعادة ضبط السرعة إلى 1.0x (مع الحفاظ على النبرة)</td></tr>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold">P</td><td>صورة داخل صورة (Picture-in-Picture نافذة عائمة)</td></tr>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold">V</td><td>تعزيز وتضخيم الصوت (+200% / موضح الحوار / ليلي)</td></tr>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold">Ctrl + عجلة الفأرة</td><td>تغيير السرعة بخطوات 0.25x</td></tr>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold">S</td><td>أخذ لقطة شاشة من الفيديو وحفظها</td></tr>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold">C</td><td>فتح / إغلاق قائمة الحلقات</td></tr>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold">I</td><td>إظهار / إخفاء معلومات البث والدقة</td></tr>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold">F</td><td>تبديل وضع ملء الشاشة</td></tr>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold">M</td><td>كتم / إلغاء كتم الصوت</td></tr>
        <tr style="border-bottom:1px solid rgba(255,255,255,.05)"><td style="padding:6px;color:var(--accent);font-weight:bold">؟ / ⌨️</td><td>فتح نافذة الاختصارات</td></tr>
        <tr><td style="padding:6px;color:var(--accent);font-weight:bold">Esc</td><td>إغلاق النوافذ والمشغل</td></tr>
      </tbody>
    </table>
  </div>
</div>

<!-- AUDIO BOOST PANEL -->
<div id="audioBoostPanel">
  <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:12px">
    <span style="font-weight:700;font-size:13px">🎚️ تعزيز وتضخيم الصوت (Audio Boost)</span>
    <button class="mclose" onclick="toggleAudioBoostPanel()" style="font-size:16px">✕</button>
  </div>
  <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:12px">
    <label for="boostToggle" style="font-size:12px;cursor:pointer">تفعيل التعزيز البرمجي</label>
    <input type="checkbox" id="boostToggle" onchange="toggleBoost(this.checked)" style="cursor:pointer">
  </div>
  <div style="margin-bottom:12px">
    <div style="font-size:11px;color:var(--dim);margin-bottom:6px">نمط التعزيز:</div>
    <div style="display:grid;grid-template-columns:1fr 1fr 1fr;gap:6px">
      <button id="modeBoostBtn" class="btn ghost" style="padding:6px 2px;font-size:11px;white-space:nowrap" onclick="setBoostMode('boost')">🔊 +200% تضخيم</button>
      <button id="modeDialogueBtn" class="btn ghost" style="padding:6px 2px;font-size:11px;white-space:nowrap" onclick="setBoostMode('dialogue')">🗣️ توضيح الحوار</button>
      <button id="modeNightBtn" class="btn ghost" style="padding:6px 2px;font-size:11px;white-space:nowrap" onclick="setBoostMode('night')">🌙 الوضع الليلي</button>
    </div>
  </div>
  <div style="margin-bottom:10px">
    <div style="display:flex;justify-content:space-between;font-size:11px;color:var(--dim);margin-bottom:4px">
      <span>مستوى التضخيم</span><span id="boostGainVal">2.0x (+200%)</span>
    </div>
    <input type="range" id="boostGain" min="1" max="3" step="0.1" value="2" style="width:100%;cursor:pointer" oninput="updateBoost()">
  </div>
  <div style="margin-bottom:10px">
    <div style="display:flex;justify-content:space-between;font-size:11px;color:var(--dim);margin-bottom:4px">
      <span>تعزيز البأس (Bass)</span><span id="boostBassVal">0 dB</span>
    </div>
    <input type="range" id="boostBass" min="-12" max="15" step="1" value="0" style="width:100%;cursor:pointer" oninput="updateBoost()">
  </div>
  <div style="font-size:10px;color:var(--dim);background:var(--card2);padding:6px 8px;border-radius:6px;line-height:1.4">
    💡 اختصار <b>V</b>: تفعيل/إيقاف تعزيز الصوت للأفلام والمقاطع الهادئة فوراً
  </div>
</div>

<!-- PLAYLIST PANEL -->
<div id="playlistPanel">
  <div style="display:flex;align-items:center;justify-content:space-between;padding:12px 16px;border-bottom:1px solid var(--border)">
    <span style="font-weight:700;font-size:14px">📚 قائمتي</span>
    <div style="display:flex;gap:8px;align-items:center">
      <label style="font-size:11px;color:var(--dim);display:flex;align-items:center;gap:4px;cursor:pointer">
        <input type="checkbox" id="autoplayToggle" onchange="setAutoplay(this.checked)"> تشغيل تلقائي
      </label>
      <button class="mclose" onclick="togglePlaylistPanel()" style="font-size:18px">✕</button>
    </div>
  </div>
  <div style="display:flex;gap:6px;padding:8px 12px;border-bottom:1px solid var(--border)">
    <button class="btn ghost" style="padding:4px 10px;font-size:11px;flex:1" onclick="playAllPlaylist()">▶ تشغيل الكل</button>
    <button class="btn ghost" style="padding:4px 10px;font-size:11px;flex:1" onclick="shufflePlaylist()">🔀 خلط</button>
    <button class="btn ghost" style="padding:4px 8px;font-size:11px;color:var(--err)" onclick="clearPlaylist()" title="إفراغ القائمة">🗑️</button>
  </div>
  <div id="playlistProgress" style="padding:8px 12px;font-size:11px;color:var(--dim);display:none;border-bottom:1px solid var(--border)">
    <div style="display:flex;justify-content:space-between;margin-bottom:4px">
      <span>تقدم القائمة</span>
      <span id="plProgText">0 / 0</span>
    </div>
    <div class="pbar"><div id="plProgBar" style="width:0%"></div></div>
  </div>
  <div id="playlistItems" style="flex:1;overflow-y:auto;padding:8px 12px;display:flex;flex-direction:column;gap:6px"></div>
</div>

<!-- STATS MODAL -->
<div id="statsModal">
  <div class="mbox" style="max-width:640px;padding:20px;direction:rtl">
    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:14px;border-bottom:1px solid var(--border);padding-bottom:10px">
      <h3 style="margin:0;font-size:16px;font-weight:700">📊 إحصائيات المشاهدة</h3>
      <button class="mclose" onclick="closeStatsModal()">✕</button>
    </div>
    <div class="stats-grid" id="statsGrid">
      <div class="stat-card">
        <span class="stat-val" id="statTotalWatch">0 دقيقة</span>
        <span class="stat-lbl">إجمالي وقت المشاهدة</span>
      </div>
      <div class="stat-card">
        <span class="stat-val" id="statMonthHours">0 ساعة</span>
        <span class="stat-lbl">مشاهدة هذا الشهر</span>
      </div>
      <div class="stat-card">
        <span class="stat-val" id="statCompletionPct">0%</span>
        <span class="stat-lbl">نسبة الإنجاز الكلية</span>
      </div>
      <div class="stat-card">
        <span class="stat-val" id="statMostWatched" style="font-size:13px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis" title="-">-</span>
        <span class="stat-lbl">الأعلى مشاهدة</span>
      </div>
      <div class="stat-card">
        <span class="stat-val" id="statTotalItems">0</span>
        <span class="stat-lbl">إجمالي السجل</span>
      </div>
      <div class="stat-card">
        <span class="stat-val" id="statCompletedCount">0</span>
        <span class="stat-lbl">مكتملة (≥95%)</span>
      </div>
    </div>
    <div style="margin-top:6px">
      <div style="font-weight:700;font-size:13px;margin-bottom:8px;color:var(--accent)">🏆 أعلى العناصر مشاهدة</div>
      <div id="statsTopItems" style="display:flex;flex-direction:column;gap:6px;max-height:160px;overflow-y:auto"></div>
    </div>
  </div>
</div>

<!-- SHARE MOMENT MODAL -->
<div id="shareModal">
  <div class="mbox" style="max-width:440px;padding:20px;direction:rtl">
    <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:12px;border-bottom:1px solid var(--border);padding-bottom:8px">
      <h3 style="margin:0;font-size:15px;font-weight:700">📤 مشاركة لحظة</h3>
      <button class="mclose" onclick="closeShareModal()">✕</button>
    </div>
    <div style="margin-bottom:12px;border-radius:10px;overflow:hidden;background:#000;text-align:center">
      <img id="shareImgPreview" style="max-width:100%;max-height:180px;object-fit:contain;display:block;margin:0 auto">
    </div>
    <div id="shareMomentTitle" style="font-size:12px;color:var(--dim);margin-bottom:12px;text-align:center"></div>
    <div style="display:flex;flex-direction:column;gap:8px">
      <button class="btn ghost" style="padding:10px;display:flex;align-items:center;gap:10px;justify-content:center" onclick="shareCopyImage()">
        <span>📋</span> <span>نسخ الصورة للحافظة</span>
      </button>
      <button class="btn ghost" style="padding:10px;display:flex;align-items:center;gap:10px;justify-content:center" onclick="shareTelegram()">
        <span>✈️</span> <span>مشاركة في تيليجرام</span>
      </button>
      <button class="btn ghost" style="padding:10px;display:flex;align-items:center;gap:10px;justify-content:center" onclick="shareSaveOnly()">
        <span>💾</span> <span>حفظ اللقطة فقط</span>
      </button>
    </div>
  </div>
</div>

<!-- SHUTDOWN OVERLAY -->
<div id="shutdownOverlay">
  <div style="background:var(--card);border:2px solid var(--err);border-radius:20px;padding:32px;text-align:center;max-width:440px;box-shadow:0 12px 40px rgba(0,0,0,.8);display:flex;flex-direction:column;align-items:center;gap:16px">
    <div style="font-size:48px;color:var(--err);line-height:1">⏻</div>
    <div style="font-size:18px;font-weight:700">سيتم إطفاء الجهاز خلال <span id="shutdownCountdownSec" style="color:var(--err);font-size:28px">30</span> ثانية</div>
    <div style="font-size:12px;color:var(--dim)">انتهت الحلقة وتوقف التشغيل التلقائي.</div>
    <button class="btn" style="background:var(--err);padding:10px 28px;font-size:14px" onclick="cancelShutdownCountdown()">إلغاء الإطفاء ✕</button>
  </div>
</div>

<div class="toast" id="toast"></div>

<script>
const $=id=>document.getElementById(id);
let curTab='home';
let DATA={live:[],movies:[],series:[]};   // cached arrays
let CATS={live:[],movies:[],series:[]};
let catSel={live:'',movies:'',series:''};
let current=null, resumeAt=0, saveTimer=null, hls=null, SW={};

function escapeHtml(value){
  return String(value == null ? '' : value).replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
}
let catalogEpoch = 0;
window.addEventListener('myplyr:backup-restored', () => {catalogEpoch++;});
function toast(t){const el=$('toast');el.textContent=t;el.classList.add('show');setTimeout(()=>el.classList.remove('show'),2600);}
async function api(path,body){const m=document.cookie.match(/(?:^|; )myplyr_t=([^;]+)/);const r=await fetch(path,{method:'POST',headers:{'Content-Type':'application/json','X-MyPlyr-Token':m?m[1]:''},body:JSON.stringify(body||{})});return r.json();}
let _fsWin=false;
async function toggleFullscreenWin(){
  if(document.fullscreenElement){try{await document.exitFullscreen();}catch(e){} _fsWin=false;}
  const want=!_fsWin;
  try{
    const d=await api('/api/fullscreen',{on:want});
    if(d&&d.ok){_fsWin=!!d.fullscreen;toast(_fsWin?'ملء الشاشة ⛶':'الخروج من ملء الشاشة');}
    else if(d&&d.error){toast('تعذّر ملء الشاشة: '+d.error);}
  }catch(e){toast('تعذّر ملء الشاشة');}
}
document.addEventListener('fullscreenchange',()=>{
  // زر ملء الشاشة المدمج: نكبّر النافذة كمان — نعيد المحاولة لو الـdebounce رفض التغيير
  const want=!!document.fullscreenElement;
  const send=()=>api('/api/fullscreen',{on:want}).then(d=>{
    if(d&&d.debounced)setTimeout(send,800);
  }).catch(()=>{});
  setTimeout(send,50);
});
function fmtTime(s){s=Math.floor(s||0);if(!isFinite(s)||s<=0)return'';const h=Math.floor(s/3600),m=Math.floor(s%3600/60),x=s%60;
return (h?h+':'+String(m).padStart(2,'0'):m)+':'+String(x).padStart(2,'0');}

/* ---------- tabs ---------- */
function switchToTab(tabName){
  const btn = document.querySelector('nav button[data-tab="'+tabName+'"]');
  if(!btn) return;
  document.querySelectorAll('nav button').forEach(x=>x.classList.remove('active'));
  document.querySelectorAll('.tab').forEach(x=>x.classList.remove('active'));
  btn.classList.add('active');curTab=tabName;
  const panel = $('tab-'+curTab);
  if(panel) panel.classList.add('active');
  if(curTab==='home'){loadHistory();checkSuggestion();}
  if(curTab==='stremio' && window.MyPlyrStremioUI){
    try{
      if(typeof window.MyPlyrStremioUI.init==='function') window.MyPlyrStremioUI.init($('stremioRoot'));
      if(typeof window.MyPlyrStremioUI.onTabActivated==='function') window.MyPlyrStremioUI.onTabActivated();
    }catch(e){console.error(e);}
  }
  if(curTab==='live')ensureData('live');
  if(curTab==='movies')ensureData('movies');
  if(curTab==='series')ensureData('series');
  if(curTab==='fav')renderFav();
  if(curTab==='downloads')pollDl();
  if(curTab==='settings')loadSettings();
  if(curTab==='settings')checkYtdlp();
}
document.querySelectorAll('nav button').forEach(b=>b.onclick=()=>switchToTab(b.dataset.tab));

/* ---------- settings ---------- */
async function loadSettings(){
  const s=await api('/api/settings_get',{});
  $('setDlDir').value=s.downloads_dir||'';
  $('setHost').textContent=s.iptv_host||'لم يُحدد بعد (يُكتشف تلقائياً)';
  if($('appVerLabel')) $('appVerLabel').textContent = 'v' + (s.version || '7.21.0');
  if($('appLogPathTxt') && s.log_file) $('appLogPathTxt').textContent = s.log_file;
  await loadSubs();
  refreshSyncInfo();
}

function openLanSyncEntry(){
  if(window.MyPlyrStremioUI){
    if(typeof window.MyPlyrStremioUI.init === 'function' && $('stremioRoot')){
      try{ window.MyPlyrStremioUI.init($('stremioRoot')); }catch(e){}
    }
    if(typeof window.MyPlyrStremioUI.openLanSyncModal === 'function'){
      window.MyPlyrStremioUI.openLanSyncModal();
      return;
    }
  }
  toast('⚠️ واجهة مزامنة الأجهزة غير جاهزة بعد');
}

function openTraktEntry(){
  if(window.MyPlyrStremioUI){
    if(typeof window.MyPlyrStremioUI.init === 'function' && $('stremioRoot')){
      try{ window.MyPlyrStremioUI.init($('stremioRoot')); }catch(e){}
    }
    if(typeof window.MyPlyrStremioUI.openTraktModal === 'function'){
      window.MyPlyrStremioUI.openTraktModal();
      return;
    }
  }
  toast('⚠️ واجهة Trakt غير جاهزة بعد');
}

async function openLogFolder(){
  try {
    await api('/api/open_logs', {});
  } catch(e){}
}
/* ---------- اشتراكات IPTV ---------- */
let SUBS=[], SUBACT=0, SUBEDIT=null;
async function runDiag(){
  const box=$('diagOut');if(!box)return;
  box.style.display='block';box.textContent='... جاري التشخيص';
  showCopy(true);
  try{
    const d=await api('/api/diag',{diag:1});
    box.textContent=JSON.stringify(d.diag||d,null,2);
  }catch(e){box.textContent='فشل التشخيص: '+e;}
}
function showCopy(on){const b=$('diagCopy');if(b)b.style.display=on?'block':'none';}
function selectDiag(){const b=$('diagOut');if(!b)return;const r=document.createRange();r.selectNodeContents(b);const s=window.getSelection();s.removeAllRanges();s.addRange(r);}
async function copyDiag(){
  const b=$('diagOut');if(!b)return;
  const txt=b.textContent||'';
  let ok=false;
  try{await navigator.clipboard.writeText(txt);ok=true;}catch(e){}
  if(!ok){
    try{
      const ta=document.createElement('textarea');ta.value=txt;ta.style.position='fixed';ta.style.top='-1000px';
      document.body.appendChild(ta);ta.select();document.execCommand('copy');document.body.removeChild(ta);ok=true;
    }catch(e){ok=false;}
  }
  if(!ok){selectDiag();toast('حدّدت التقرير — اضغط Ctrl+C');return;}
  toast('📋 انسخ التقرير — جاهز بالحافظة');
}

async function runSelfTest(){
  const box=$('diagOut');if(!box)return;
  box.style.display='block';box.textContent='... جاري اختبار تشغيل حلقة حقيقية (٥ ثوانٍ)';
  showCopy(true);
  try{
    const d=await api('/api/selftest',{});
    box.textContent=JSON.stringify(d.selftest||d,null,2);
    if((d.selftest||{}).ok)toast('✅ الاختبار نجح — الحلقة تُقرأ وتُحوَّل');
    else toast('❌ الاختبار فشل — التفاصيل بالتقرير');
  }catch(e){box.textContent='فشل الاختبار: '+e;}
}

async function loadSubs(){
  const r=await api('/api/subs_get',{});
  SUBS=r.subs||[];SUBACT=r.active||0;
  const sel=$('subQuick');
  if(sel){sel.innerHTML='';SUBS.forEach((s,i)=>{const o=document.createElement('option');o.value=i;o.textContent=(i===SUBACT?'● ':'')+(s.name||('اشتراك '+(i+1)));sel.appendChild(o);});sel.value=SUBACT;}
  renderSubsSettings();
}
function renderSubsSettings(){
  const box=$('subsList');if(!box)return;
  box.innerHTML='';
  SUBS.forEach((s,i)=>{
    const row=document.createElement('div');
    row.style.cssText='display:flex;align-items:center;gap:8px;background:#141B2D;border:1px solid '+(i===SUBACT?'var(--accent)':'var(--border)')+';border-radius:10px;padding:8px 10px';
    row.innerHTML=`<div style="flex:1;overflow:hidden"><div style="font-weight:700;font-size:13px">${escapeHtml(s.name||('اشتراك '+(i+1)))}${i===SUBACT?' <span style="color:var(--accent);font-size:10px">نشط</span>':''}</div><div dir="ltr" style="font-size:10px;color:var(--dim);white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${escapeHtml(s.host||'بدون سيرفر')} · ${escapeHtml(s.user||'')}</div></div>`;
    const bAct=document.createElement('button');bAct.className='btn ghost';bAct.style.cssText='padding:4px 10px;font-size:11px';bAct.textContent=i===SUBACT?'✓':'تفعيل';
    bAct.onclick=()=>switchSub(i);
    const bEdit=document.createElement('button');bEdit.className='btn ghost';bEdit.style.cssText='padding:4px 10px;font-size:11px';bEdit.textContent='✏️';
    bEdit.onclick=()=>editSub(i);
    const bDel=document.createElement('button');bDel.className='btn ghost';bDel.style.cssText='padding:4px 10px;font-size:11px;color:#ff7676';bDel.textContent='🗑';
    bDel.onclick=()=>delSub(i);
    row.appendChild(bAct);row.appendChild(bEdit);row.appendChild(bDel);
    box.appendChild(row);
  });
  if($('subHint'))$('subHint').textContent = SUBEDIT===null?'إضافة اشتراك جديد':'تعديل: '+(SUBS[SUBEDIT]?SUBS[SUBEDIT].name:'');
}
function newSubForm(){
  SUBEDIT=null;
  $('subName').value='';$('subHost').value='';$('subUser').value='';$('subPass').value='';
  $('subTest').textContent='';renderSubsSettings();
}
function editSub(i){
  const s=SUBS[i];if(!s)return;
  SUBEDIT=i;
  $('subName').value=s.name||'';$('subHost').value=s.host||'';$('subUser').value=s.user||'';$('subPass').value=s.pass||'';
  $('subTest').textContent='';renderSubsSettings();
  toast('عدّل البيانات ثم اضغط حفظ');
}
async function saveSub(){
  const name=$('subName').value.trim(),host=$('subHost').value.trim(),
        u=$('subUser').value.trim(),p=$('subPass').value.trim();
  if(!u||!p)return toast('اكتب اسم المستخدم وكلمة السر');
  $('subTest').textContent='جاري الفحص...';
  const payload={name:name,host:host,user:u,pass:p};
  if(SUBEDIT!==null)payload.index=SUBEDIT;
  const r=await api('/api/subs_save',payload);
  if(r.error){$('subTest').textContent='❌ '+r.error;return toast('❌ '+r.error);}
  $('subTest').textContent='✅ الاتصال شغال';
  SUBS=r.subs||SUBS;SUBACT=r.active||0;
  SUBEDIT=null;
  $('subName').value='';$('subHost').value='';$('subUser').value='';$('subPass').value='';
  renderSubsSettings();
  $('setHost').textContent=r.host||'';
  $('iptvStatus').textContent='● '+r.host;$('iptvStatus').className='iptv-status ok';
  resetIptvData();
  toast('تم حفظ «'+(r.name||'الاشتراك')+'» ✅');
}
async function delSub(i){
  const s=SUBS[i];if(!s)return;
  if(!confirm('حذف اشتراك «'+(s.name||i+1)+'»؟'))return;
  const r=await api('/api/subs_delete',{index:i});
  if(r.error)return toast('❌ '+r.error);
  SUBS=r.subs||SUBS;SUBACT=r.active||0;SUBEDIT=null;
  resetIptvData();renderSubsSettings();
  toast('تم الحذف');
}
function resetIptvData(){
  catalogEpoch++;
  DATA={live:[],movies:[],series:[]};CATS={live:[],movies:[],series:[]};catSel={live:'',movies:'',series:''};
  ['live','movies','series'].forEach(k=>{const el=$(k+'Cats');if(el)el.innerHTML='';const g=$(k+'Grid');if(g)g.innerHTML='';});
}
async function switchSub(i){
  i=Number(i);
  if(i===SUBACT){return;}
  toast('جاري تبديل الاشتراك...');
  const r=await api('/api/subs_activate',{index:i});
  if(r.error)return toast('❌ '+r.error);
  SUBS=r.subs||SUBS;SUBACT=r.active||i;
  resetIptvData();
  $('iptvStatus').textContent='● '+(r.host||r.name||'IPTV');$('iptvStatus').className='iptv-status ok';
  $('setHost').textContent=r.host||'';
  loadSubs();
  toast(r.warning?('⚠️ '+r.warning):('تم التبديل إلى '+(r.name||'اشتراك')+' ✅'));
  if(['live','movies','series'].includes(curTab))ensureData(curTab);
}
async function pickDlDir(){
  const d=await api('/api/pick_folder',{});
  if(d.dir){$('setDlDir').value=d.dir;toast('تم تغيير مكان الحفظ ✅');}
  else if(d.error)toast('❌ '+d.error);
}
function openDlFolder(){api('/api/open_folder',{});}
async function saveCreds(){ return saveSub(); }
async function switchHost(){
  toast('جاري البحث عن سيرفر شغال...');
  const r=await api('/api/host_switch',{});
  if(r.host){$('setHost').textContent=r.host;toast('✅ سيرفر شغال: '+r.host);resetIptvData();$('iptvStatus').textContent='● '+r.host;loadSubs();}
  else toast('❌ ما لقيت سيرفر شغال لهاد الاشتراك — فعّل VPN أو عدّل السيرفر');
}
async function clearHistory(){
  if(!confirm('متأكد؟ بتنمسح كل أماكن التوقف'))return;
  await api('/api/history_clear',{});
  loadHistory();toast('تم مسح السجل 🧹');
}
/* ---------- sync ---------- */
async function refreshSyncInfo(){
  const el0=$('syncInfo');if(el0)el0.textContent='🔒 المزامنة السحابية معطّلة — البيانات محلية على هذا الجهاز فقط';return;
  const s=await api('/api/sync_state',{});
  const el=$('syncInfo');if(!el)return;
  if(s.watched)SW=s.watched;
  const last=s.last?new Date(s.last*1000).toLocaleString('ar-SA'):'أول مرة';
  el.textContent=s.on?('🟢 شغّالة — آخر مزامنة: '+last+' · حلقات مُشاهدة: '+Object.keys(s.watched||{}).length+' · مفضلة: '+s.fav_count):'🔴 متوقفة';
  $('syncToggleBtn').textContent=s.on?'إيقاف المزامنة':'تشغيل المزامنة';
}
async function syncNow(){
  toast('جاري المزامنة...');
  const r=await api('/api/sync_now',{});
  refreshSyncInfo();
  toast(r.ok?'تمت المزامنة ✅':'فشلت المزامنة — تأكد من الإنترنت');
}
async function syncToggle(){
  const r=await api('/api/sync_toggle',{});
  refreshSyncInfo();
  toast(r.on?'تم تشغيل المزامنة 🔄':'تم إيقاف المزامنة');
}
async function checkYtdlp(){
  const el=$('ytdlpInfo');el.textContent='جاري الفحص...';
  const s=await api('/api/ytdlp_status',{});
  if(s.update_available){
    el.innerHTML=`المثبّت: ${s.local} — متوفر: <b style="color:#4ade80">${s.remote}</b>`;
    $('ytdlpUpdBtn').style.display='inline-block';
  }else{
    el.textContent=s.local?`النسخة ${s.local} محدّثة ✅ (آخر فحص: ${s.last_check||'-'})`:'تعذر الفحص';
    $('ytdlpUpdBtn').style.display='none';
  }
}
async function updateYtdlp(){
  const btn=$('ytdlpUpdBtn');btn.disabled=true;
  $('ytdlpInfo').textContent='جاري تنزيل التحديث (~18MB)...';
  const r=await api('/api/ytdlp_update',{});
  btn.disabled=false;
  if(r.ok){$('ytdlpInfo').textContent=`تم التحديث إلى ${r.version} ✅`;btn.style.display='none';toast('yt-dlp تحدّث ✅');}
  else{$('ytdlpInfo').textContent='❌ '+(r.error||'فشل');}
}

/* ---------- IPTV data ---------- */
async function ensureData(kind){
  if(DATA[kind].length)return;
  const requestEpoch = catalogEpoch;
  toast('جاري التحميل...');
  const d=await api('/api/xtream',{list:kind});
  if(requestEpoch !== catalogEpoch)return;
  if(d.error){toast('❌ '+d.error);$('iptvStatus').textContent='IPTV غير متصل';$('iptvStatus').className='iptv-status';return;}
  if(!(d.items||[]).length){toast('⚠️ السيرفر رجّع قائمة فاضية — جرّب مرة ثانية');$('iptvStatus').textContent='IPTV: رد فاضي — أعد المحاولة';$('iptvStatus').className='iptv-status';return;}
  CATS[kind]=d.categories||[];DATA[kind]=d.items||[];
  if(kind!=='live'){
    const pos=await api('/api/positions',{});
    if(requestEpoch !== catalogEpoch)return;
    for(const it of DATA[kind]){const r=pos['iptv:'+kind.slice(0,-1)+':'+it.id];if(r){it.resumePos=r.pos>3?r.pos-3:0;it.resumePct=r.pct||0;}}
  }
  $('iptvStatus').textContent='● '+ (d.host||'IPTV متصل');$('iptvStatus').className='iptv-status ok';
  renderCats(kind);
  if(kind==='live')renderLive();if(kind==='movies')renderMovies();if(kind==='series')renderSeries();
}
function renderCats(kind){
  const el=$(kind+'Cats');el.innerHTML='';
  const all=document.createElement('button');all.className='btn ghost';all.textContent='الكل';all.style.padding='6px 14px';
  all.onclick=()=>{catSel[kind]='';[...el.children].forEach(c=>c.style.borderColor='');all.style.borderColor='var(--accent)';window['render'+kind[0].toUpperCase()+kind.slice(1)]();};
  el.appendChild(all);
  for(const c of CATS[kind]){
    const b=document.createElement('button');b.className='btn ghost';b.style.padding='6px 14px';b.textContent=c.name;
    b.onclick=()=>{catSel[kind]=c.id;[...el.children].forEach(x=>x.style.borderColor='');b.style.borderColor='var(--accent)';
      window['render'+kind[0].toUpperCase()+kind.slice(1)]();};
    el.appendChild(b);
  }
}
function card(item,kind){
  const d=document.createElement('div');d.className='card'+(kind==='live'?' live':'');
  const img=item.cover? `<img loading="lazy" src="${escapeHtml(item.cover)}" onerror="this.style.visibility='hidden'">`:`<img>`;
  const fav=isFav(kind,item.id);
  d.innerHTML=`${img}<button class="star${fav?' on':''}">★</button><button class="pl-add-card" title="إضافة لقائمة التشغيل" style="position:absolute;bottom:6px;left:6px;background:rgba(0,0,0,.65);border:1px solid var(--border);border-radius:6px;color:#fff;font-size:10px;padding:2px 6px;cursor:pointer;z-index:3">+ قائمة</button>${kind==='live'?'<span class="badge-live">مباشر</span>':''}<div class="t">${escapeHtml(item.name)}</div>`;
  d.onclick=e=>{
    if(e.target.classList.contains('star')){toggleFav(kind,item);e.target.classList.toggle('on');}
    else if(e.target.classList.contains('pl-add-card')){addToPlaylist({title:item.name,id:item.id,kind:kind,cover:item.cover,type:'fav'});}
    else openItem(kind,item);
  };
  return d;
}
function filtered(kind){
  const q=$('q'+kind[0].toUpperCase()+kind.slice(1)).value.trim().toLowerCase();
  let arr=DATA[kind];
  if(catSel[kind])arr=arr.filter(x=>x.cat==catSel[kind]);
  if(q)arr=arr.filter(x=>x.name.toLowerCase().includes(q));
  return arr;
}
function renderLive(){const g=$('liveGrid');g.innerHTML='';filtered('live').slice(0,400).forEach(i=>g.appendChild(card(i,'live')));}
function renderMovies(){const g=$('moviesGrid');g.innerHTML='';filtered('movies').slice(0,400).forEach(i=>g.appendChild(card(i,'movies')));}
function renderSeries(){const g=$('seriesGrid');g.innerHTML='';filtered('series').slice(0,400).forEach(i=>g.appendChild(card(i,'series')));}

/* ---------- favorites ---------- */
function favKey(kind,id){return (kind==='movies'?'vod_':kind+'_')+id;}
function normalizeFavMap(f){const o={};for(const k in f){o[k.startsWith('movies_')?'vod_'+k.slice(7):k]=f[k];}return o;}
function isFav(kind,id){return !!getStateFav()[favKey(kind,id)];}
let _favCache=null;
function getStateFav(){
  if(_favCache)return _favCache;
  try{_favCache=normalizeFavMap(JSON.parse(localStorage.getItem('myplyr_fav')||'{}'))}catch(e){_favCache={}}
  return _favCache;
}
async function toggleFav(kind,item){
  await favReady;
  const f=getStateFav(),k=favKey(kind,item.id);
  if(f[k]){delete f[k];toast('أُزيلت من المفضلة');}else{f[k]={kind,id:item.id,name:item.name,cover:item.cover};toast('⭐ أُضيفت للمفضلة');}
  localStorage.setItem('myplyr_fav',JSON.stringify(f));
  try{await api('/api/fav',{fav:f});}catch(e){toast('⚠️ ما انحفظت عالسيرفر');}
  if(curTab==='fav')renderFav();
}
// استرجاع المفضلة من السيرفر عند الإقلاع (الـ localStorage بينمسح مع كل تحديث)
const favReady=(async function restoreFav(){
  try{
    const d=await api('/api/get_fav',{});
    if(d && d.fav && Object.keys(d.fav).length){
      const local=getStateFav();
      // ندمج: اللي بالسيرفر مرجع، واللي محلي جديد يبقى
      const merged={...d.fav};
      for(const k in local){merged[k]=local[k];}
      localStorage.setItem('myplyr_fav',JSON.stringify(merged));
      _favCache=merged;
    }
  }catch(e){}
})();
function renderFav(){
  const f=Object.values(getStateFav()),g=$('favGrid');g.innerHTML='';
  $('favEmpty').style.display=f.length?'none':'block';
  f.forEach(it=>{
    const d=document.createElement('div');d.className='card'+(it.kind==='live'?' live':'');
    d.innerHTML=`<img loading="lazy" src="${escapeHtml(it.cover||'')}" onerror="this.style.visibility='hidden'"><button class="star on">★</button><button class="pl-add-card" title="إضافة لقائمة التشغيل" style="position:absolute;bottom:6px;left:6px;background:rgba(0,0,0,.65);border:1px solid var(--border);border-radius:6px;color:#fff;font-size:10px;padding:2px 6px;cursor:pointer;z-index:3">+ قائمة</button>${it.kind==='live'?'<span class="badge-live">مباشر</span>':''}<div class="t">${escapeHtml(it.name)}</div>`;
    d.onclick=e=>{
      if(e.target.classList.contains('star')){toggleFav(it.kind,{id:it.id,name:it.name,cover:it.cover});}
      else if(e.target.classList.contains('pl-add-card')){addToPlaylist({title:it.name,id:it.id,kind:it.kind,cover:it.cover,type:'fav'});}
      else openItem(it.kind,it);
    };
    g.appendChild(d);
  });
}

/* ---------- open item ---------- */
async function openItem(kind,item){
  if(kind==='live'){
    const d=await api('/api/xtream',{play:{type:'live',id:item.id}});
    if(d.error)return toast('❌ '+d.error);
    startStream(d.url,item.name,{live:true,titleKey:'iptv:live:'+item.id});
  }else if(kind==='movies'){
    const d=await api('/api/xtream',{play:{type:'vod',id:item.id,ext:item.ext||'mp4'}});
    if(d.error)return toast('❌ '+d.error);
    const rPos = (d.pos !== undefined && d.pos > 0) ? d.pos : (item.resumePos || 0);
    startStream(d.url,item.name,{titleKey:'iptv:vod:'+item.id,key:'iptv:vod:'+item.id,resumePos:rPos,orig:d.orig,ptsOffset:d.pts_offset,mediaBasePts:d.media_base_pts});
  }else{
    openSeries(item);
  }
}
async function openSeries(item){
  $('mImg').src=item.cover||'';$('mTitle').textContent=item.name;$('mSub').textContent='';
  $('mSeasons').innerHTML='';$('mEpisodes').innerHTML='<div class="empty">جاري التحميل...</div>';
  $('modal').classList.add('open');
  const d=await api('/api/xtream',{series_info:item.id});
  if(d.error){$('mEpisodes').innerHTML='<div class="empty">'+d.error+'</div>';return;}
  $('mSub').textContent=d.info?.genre||'';$('mImg').src=(d.info?.cover)||item.cover||'';
  const eps=d.episodes||{};
  const seasons=Object.keys(eps).sort((a,b)=>a-b);
  let cur=seasons[0];
  const render=()=>{
    $('mSeasons').innerHTML='';
    seasons.forEach(s=>{
      const b=document.createElement('button');b.textContent='الموسم '+s;if(s==cur)b.classList.add('on');
      b.onclick=()=>{cur=s;render();};$('mSeasons').appendChild(b);
    });
    const box=$('mEpisodes');box.innerHTML='';
    (eps[cur]||[]).forEach(ep=>{
      const row=document.createElement('div');row.className='ep';
      const wk=SW[item.name+'|'+ep.episode_num];
      row.innerHTML=`<span class="n">${ep.episode_num}</span><span style="flex:1">${escapeHtml(ep.title)}${wk?'<span style="color:var(--ok);font-size:10px;margin-inline-start:6px">✓ شوهد</span>':''}${ep.resumePct?`<div style="font-size:10px;color:var(--ok)">شوهد ${Math.floor(ep.resumePct)}%</div>`:''}</span>
       <button class="btn ghost pl-ep-btn" style="padding:4px 8px;font-size:11px" title="إضافة للقائمة">+ قائمة</button>
       <button class="btn ghost" style="padding:4px 10px;font-size:11px">▶</button>
       <button class="btn ghost dl" style="padding:4px 10px;font-size:11px">⬇️</button>`;
      row.querySelector('.pl-ep-btn').onclick=e=>{
        e.stopPropagation();
        addToPlaylist({title:item.name+' — م'+cur+' ح'+ep.episode_num,id:ep.id,series:item.name,season:cur,ep:ep.episode_num,ext:ep.container_extension,type:'series'});
      };
      row.querySelector('button.btn:not(.pl-ep-btn):not(.dl)').onclick=e=>{e.stopPropagation();
        api('/api/xtream',{play:{type:'series',id:ep.id,ext:ep.container_extension}}).then(d=>{
          if(d.error)return toast('❌ '+d.error);
          closeModal();
          const rPos = (d.pos !== undefined && d.pos > 0) ? d.pos : (ep.resumePos || 0);
          startStream(d.url,(item.name+' — م'+ep.episode_num),{
            titleKey:'iptv:ep:'+ep.id,
            key:'iptv:ep:'+ep.id,
            resumePos:rPos,
            series:item.name,
            ep:ep.episode_num,
            season:cur,
            epTitle:ep.title,
            orig:d.orig,
            ptsOffset:d.pts_offset,
            mediaBasePts:d.media_base_pts
          });
        });
      };
      row.querySelector('.dl').onclick=e=>{e.stopPropagation();
        api('/api/xtream',{play:{type:'series',id:ep.id,ext:ep.container_extension,for_download:true}}).then(d=>{
          if(d.error)return toast('❌ '+d.error);
          api('/api/download',{url:(d.orig||d.url),name:item.name+'_S'+cur+'E'+ep.episode_num+'.'+((ep.container_extension||'mkv')),series:item.name,ep:ep.episode_num}).then(()=>{toast('بدأ التحميل ⬇️');pollDl();});
        });
      };
      row.onclick=()=>row.querySelector('button').click();
      box.appendChild(row);
    });
  };
  render();
}
function closeModal(){$('modal').classList.remove('open');}

/* ---------- player ---------- */
let PLOG=[];
let plogTimer=null;
function plog(m){
  try{
    const t=new Date().toISOString().slice(11,19);
    PLOG.push(t+' '+m); if(PLOG.length>60)PLOG=PLOG.slice(-60);
    const b=document.getElementById('plogBox');
    if(b&&b.style.display!=='none')b.textContent=PLOG.join('\n');
    clearTimeout(plogTimer);
    plogTimer=setTimeout(()=>{api('/api/plog',{lines:PLOG}).catch(()=>{});},700);
  }catch(e){}
}
function togglePlog(){
  let b=document.getElementById('plogBox');
  if(!b){
    b=document.createElement('pre');b.id='plogBox';
    b.style.cssText='position:fixed;left:8px;bottom:8px;z-index:99999;max-width:70vw;max-height:45vh;overflow:auto;background:rgba(0,0,0,.88);color:#8ff;font-size:11px;line-height:1.35;padding:8px;border-radius:8px;white-space:pre-wrap';
    document.body.appendChild(b);
  }
  b.style.display=(b.style.display==='none')?'block':'none';
  b.textContent=PLOG.join('\n');
}
let _prepTimer=null,_prepForce=false,_prepKey=null;
function prepStartNow(){
  if(_prepForce)return;
  _prepForce=true;
  if(_prepTimer){clearInterval(_prepTimer);_prepTimer=null;}
  if(window._prepFallbackTrigger){window._prepFallbackTrigger('اختيارك');}
}
function hidePrep(){const b=$('prepBox');if(b)b.style.display='none';clearInterval(_prepTimer);_prepTimer=null;_prepForce=false;window._prepFallbackTrigger=null;}
function mmss(x){x=Math.max(0,Math.round(x||0));return Math.floor(x/60)+':'+String(x%60).padStart(2,'0');}
function prepMsg(line1,line2,pct){
  const txt=$('prepText'),bar=$('prepBar');
  if(txt)txt.innerHTML=line1+(line2?('<br><span style="color:#9FB3C8">'+line2+'</span>'):'');
  if(bar)bar.style.width=Math.max(3,Math.min(100,pct||0))+'%';
}
async function prepAndPlay(src,title,opt={}){
  const orig=opt.orig||null;
  const isStreaming=String(src).startsWith('/remotehls');
  if(!orig&&!isStreaming){return _startStream(src,title,opt);}
  _prepForce=false;
  $('ptitle').textContent=title;
  $('player').classList.add('open');
  const box=$('prepBox');
  if(box){box.style.display='flex';}
  let started=false,lastBytes=-1,stuck=0,ticks=0;
  const begin=(useSrc,label)=>{
    if(started)return;started=true;
    clearInterval(_prepTimer);_prepTimer=null;
    hidePrep();
    plog('بدء التشغيل ('+label+'): '+String(useSrc).slice(0,70));
    _startStream(useSrc,title,opt);
  };
  const fallbackStream=async(reason)=>{
    if(started)return;
    clearInterval(_prepTimer);_prepTimer=null;
    _prepForce=false;
    prepMsg('⏳ جاري التجهيز بالبث المباشر…','التنزيل المتوازي ما نجح ('+reason+')',5);
    try{
      const r=await api('/api/remotehls',{url:orig||src});
      if(r&&r.playlist){opt.ptsOffset=r.pts_offset;opt.mediaBasePts=r.media_base_pts;return begin(r.playlist,'بث محوّل');}
      plog('fallback فشل '+((r&&r.error)||''));
      toast('❌ '+((r&&r.error)||'تعذّر تشغيل الحلقة'));
    }catch(e){plog('fallback EXC '+e);}
  };
  window._prepFallbackTrigger=fallbackStream;
  const tick=async()=>{
    ticks++;
    let st={};
    try{
      st = orig ? await api('/api/episode_progress',{url:orig}) : await api('/api/remotehls_progress',{key:(String(src).match(/\/remotehls\/([^\/]+)\//)||[])[1]});
    }catch(e){plog('prep EXC '+e);}
    if(_prepForce){
      _prepForce=false;
      clearInterval(_prepTimer);_prepTimer=null;
      return orig ? fallbackStream('اختيارك') : begin(src,'فوري');
    }
    if(orig){
      const mb=Math.round((st.bytes||0)/1048576), tot=Math.round((st.total||0)/1048576);
      const ph=st.phase||'downloading';
      if(ph==='converting'||st.convert_percent){
        const cp=st.convert_percent||0;
        prepMsg('⚙️ تجهيز الحلقة للعرض…', 'تحويل '+cp+'% — بعدها المدة الكاملة والقفز يشتغلوا', Math.max(1,cp));
      }else if(ph==='ready'||st.url){
        prepMsg('✅ جاهزة','تشغيل…',100);
      }else{
        prepMsg('⏳ تنزيل الحلقة…', mb+' / '+tot+' ميجا ('+(st.percent||0)+'%)', st.percent||0);
      }
      if((st.bytes||0)===lastBytes && ph==='downloading'){stuck++;}else{stuck=0;lastBytes=st.bytes||0;}
      if(st.url){ return begin(st.url,'ملف محلي — مدة كاملة'); }
      if(st.error){ plog('تجهيز فشل: '+st.error); return fallbackStream('خطأ تجهيز'); }
      if(stuck>=10){ plog('التنزيل واقف'); return fallbackStream('توقف التنزيل'); }
      if(ph==='converting' && ticks>240){ plog('تحويل طويل → بث'); return fallbackStream('تحويل بطيء'); }
    }else{
      const ready=st.ready_seconds||0,total=st.total_seconds||0,pct=st.percent||0;
      prepMsg('⏳ جاري تجهيز الحلقة…',(total?mmss(ready)+' من '+mmss(total):mmss(ready))+' ('+pct+'%)',pct);
      if(st.endlist||(total&&ready>=total-1)||pct>=99||ready>=4||(st.segments&&st.segments>=1)){ return begin(src,'بث مباشر'); }
    }
    if(ticks>12){const t=$('prepText');if(t)t.innerHTML+='<br><span style="color:#F37045;font-size:12px">طال الانتظار؟ اضغط «ابدأ الآن»</span>';}
  };
  clearInterval(_prepTimer);
  _prepTimer=setInterval(tick,1500);
  tick();
}
let _stallTimer=null;
function resumeFromStall(force){
  const m = current ? String(current.src).match(/\/remotehls\/([^\/]+)\//) : null;
  if(!m){plog('stall: ليس بثاً محوّلاً');return;}
  if(!current._resumes)current._resumes=0;
  if(current._resumes>=3){plog('stall: توقّف نهائي');toast('❌ توقّف البث — أعد فتح الحلقة');return;}
  const now=Date.now();
  if(!force && current._lastResume && now-current._lastResume<8000){return;}
  current._lastResume=now;current._resumes++;
  const key=m[1];
  const curT=($('vid').currentTime||0);
  const t=Math.max(0,curT-(Number.isFinite(subPtsOffset)&&subPtsOffset<-1?subPtsOffset:0));
  plog('stall → استئناف من '+t.toFixed(1)+'ث (محاولة '+current._resumes+')');
  api('/api/remotehls_status',{key}).then(st=>{
    plog('status seg='+st.segments+' endlist='+st.endlist+' alive='+st.alive+' rc='+st.rc+' | '+String(st.log||'').replace(/\s+/g,' ').slice(-140));
  }).catch(()=>{});
  api('/api/remotehls_resume',{key,start:t}).then(r=>{
    if(r&&r.playlist){
      plog('استُؤنف '+r.playlist+' من '+r.resumed_from);
      _startStream(r.playlist,current.title,{live:false,titleKey:current.titleKey,key:current.key,series:current.series,ep:current.ep,season:current.season,epTitle:current.epTitle,orig:current.orig,resumePos:0,keepExternalSubs:true,ptsOffset:r.pts_offset,mediaBasePts:r.media_base_pts,stremioId:current.stremioId,stremioType:current.stremioType,videoHash:current.videoHash,videoSize:current.videoSize,filename:current.filename,inlineSubs:current.inlineSubs,poster:current.poster,streamName:current.streamName,headers:current.headers,hid:current.hid});
    }else{
      plog('فشل الاستئناف '+((r&&r.error)||''));
      toast('❌ '+((r&&r.error)||'تعذّر استئناف الحلقة'));
    }
  }).catch(e=>plog('resume EXC '+e));
}
function startStream(src,title,opt={}){
  // حلقة تحتاج تحويلاً؟ شاشة تجهيز: تنزيل متوازٍ → تحويل محلي → مدة كاملة وقفز
  if(String(src).startsWith('/prep')){ 
    const q=String(src).split('orig=')[1]||'';
    return prepAndPlay(src,title,Object.assign({},opt,{orig:decodeURIComponent(q)}));
  }
  if(String(src).startsWith('/remotehls')){ 
    // بث HLS محوّل جاهز — نشغّله مباشرة دون شاشة انتظار تنزيل
    return _startStream(src,title,opt); 
  }
  // فحص المصدر قبل التشغيل: يمنع «الفشل الصامت» ويعطي سبباً واضحاً (401/406/انقطاع)
  if(!opt.live && !String(src).startsWith('/remotehls') && !String(src).startsWith('/hls') && !String(src).startsWith('/epg-media/') && !String(src).startsWith('/file') && !String(src).startsWith('/episode')){
    plog('probe '+String(src).slice(0,70));
    api('/api/probe',{url:String(src),headers:opt.headers||undefined}).then(pr=>{
      plog('probe ok='+pr.ok+' status='+pr.status+' kind='+(pr.kind||''));
      if(!pr.ok && pr.error){
        toast('❌ '+pr.error);
        return;
      }
      _startStream(src,title,opt);
    }).catch(e=>{plog('probe EXC '+e);_startStream(src,title,opt);});
    return;
  }
  _startStream(src,title,opt);
}
function resetQualitySelect(){
  const sel=$('pq');
  if(!sel)return;
  sel.innerHTML='';
  sel.style.display='none';
  selChange=null;
  sel.onchange=null;
}
function formatHlsQualityLabel(l){
  if(!l)return '';
  const h=Number(l.height)||0;
  const kbps=Math.round((Number(l.bitrate)||0)/1000);
  if(h>0&&kbps>0)return h+'p · '+kbps+'k';
  if(h>0)return h+'p';
  if(kbps>0)return kbps+'k';
  return '';
}
function populateHlsQualitySelect(levels){
  const sel=$('pq');
  if(!sel)return;
  const valid=[];
  (levels||[]).forEach((l,i)=>{
    const h=Number(l&&l.height)||0;
    const b=Number(l&&l.bitrate)||0;
    if(h>0||b>0)valid.push({i,label:formatHlsQualityLabel(l)});
  });
  sel.innerHTML='';
  if(valid.length<2){
    sel.style.display='none';
    return;
  }
  const autoOpt=document.createElement('option');
  autoOpt.value='';
  autoOpt.textContent='تلقائي';
  sel.appendChild(autoOpt);
  valid.forEach(item=>{
    const o=document.createElement('option');
    o.value=String(item.i);
    o.textContent=item.label;
    sel.appendChild(o);
  });
  sel.style.display='';
}
function _shortResTag(w,h){
  const H=Number(h)||0,W=Number(w)||0;
  if(H>=2000||W>=3600)return '4K';
  if(H>=1400||W>=2400)return '1440p';
  if(H>=1000||W>=1800)return '1080p';
  if(H>=680||W>=1200)return '720p';
  if(H>=440||W>=800)return '480p';
  if(H>0)return H+'p';
  return '';
}
function _shortAudioTag(codec,channels){
  const c=String(codec||'').toLowerCase();
  let name='';
  if(c.includes('eac3')||c.includes('ec-3'))name='EAC3';
  else if(c.includes('ac3')||c.includes('ac-3'))name='AC3';
  else if(c.includes('dts'))name='DTS';
  else if(c.includes('truehd'))name='TrueHD';
  else if(c.includes('opus'))name='Opus';
  else if(c.includes('flac'))name='FLAC';
  else if(c.includes('aac')||c.startsWith('mp4a'))name='AAC';
  else if(c.includes('mp3'))name='MP3';
  else if(c)name=c.toUpperCase().slice(0,8);
  if(name&&channels&&/5\.1|7\.1/.test(String(channels)))return name+' '+channels;
  return name;
}
function _shortVideoTag(codec){
  const c=String(codec||'').toLowerCase();
  if(c.startsWith('hevc')||c.startsWith('hvc')||c.startsWith('hev')||c.includes('265'))return 'HEVC';
  if(c.startsWith('av01')||c==='av1')return 'AV1';
  if(c.startsWith('vp9')||c.startsWith('vp09'))return 'VP9';
  if(c.startsWith('h264')||c.startsWith('avc'))return 'H.264';
  return '';
}
function updateMediaBadge(probeOverride){
  const badge=$('pMediaBadge');
  if(!badge)return;
  if(!current){badge.textContent='';badge.style.display='none';return;}
  const v=$('vid');
  const c=current||{};
  const parts=[];
  const si=(streamInfo&&streamInfo.ok)?streamInfo:null;
  const sv=(si&&si.video)?si.video:{};
  let resTag=_shortResTag(v?v.videoWidth:0,v?v.videoHeight:0);
  if(!resTag)resTag=_shortResTag(sv.width,sv.height);
  if(!resTag&&c.resolution){
    const r=String(c.resolution).toLowerCase();
    resTag=(r==='4k'||r==='2160p')?'4K':r;
  }
  const metaText=String((c.streamName||'')+' '+(c.filename||'')+' '+(sv.profile||'')).toUpperCase();
  if(!resTag){
    if(/\b(2160P|4K|UHD)\b/.test(metaText))resTag='4K';
    else if(/\b1080P\b/.test(metaText))resTag='1080p';
    else if(/\b720P\b/.test(metaText))resTag='720p';
  }
  if(resTag)parts.push(resTag);
  if(/\b(DOLBY\s*VISION|DOVI|DV)\b/.test(metaText))parts.push('DV');
  else if(/\b(HDR10\+|HDR10|HDR|BT2020|PQ|HLG)\b/.test(metaText))parts.push('HDR');
  const pr=probeOverride||infoProbe||null;
  let vCodec=_shortVideoTag(sv.codec);
  let aCodec=(si&&Array.isArray(si.audio)&&si.audio.length)?_shortAudioTag(si.audio[0].codec,si.audio[0].channels):'';
  if((!vCodec||!aCodec)&&pr&&Array.isArray(pr.variants)&&pr.variants.length&&pr.variants[0].codecs){
    String(pr.variants[0].codecs).split(',').map(x=>x.trim()).forEach(tok=>{
      if(!vCodec)vCodec=_shortVideoTag(tok);
      if(!aCodec&&/^(mp4a|ac-3|ec-3|opus|flac)/i.test(tok))aCodec=_shortAudioTag(tok,'');
    });
  }
  if(!aCodec){
    if(/\bATMOS\b/.test(metaText))aCodec='Atmos';
    else if(/\b(EAC3|DDP|DD\+)\b/.test(metaText))aCodec='EAC3';
    else if(/\b(AC3|DD5\.1)\b/.test(metaText))aCodec='AC3';
    else if(/\bDTS\b/.test(metaText))aCodec='DTS';
    else if(/\bAAC\b/.test(metaText))aCodec='AAC';
  }
  if(vCodec)parts.push(vCodec);
  if(aCodec)parts.push(aCodec);
  if(parts.length){
    badge.textContent=parts.join(' · ');
    badge.style.display='inline-flex';
  }else{
    badge.textContent='';
    badge.style.display='none';
  }
}
function _updateStremioPlayerChrome(){
  const sBtn=$('stremioStreamsBtn');
  if(sBtn)sBtn.style.display=(current&&current.stremioId)?'inline-flex':'none';
}
function _startStream(src,title,opt={}){
  if(!opt.isStremioTorrent && typeof _stopActiveStremioTorrent==='function' && _stremioTorrentSessionId){
    try{_stopActiveStremioTorrent();}catch(e){}
  }
  if(typeof hideStremioNextEpBanner==='function')hideStremioNextEpBanner();
  const prevResumes=(opt.keepExternalSubs&&current)?(current._resumes||0):0;
  const prevLastResume=(opt.keepExternalSubs&&current)?(current._lastResume||0):0;
  resetSubState({keepExternalSubs:!!opt.keepExternalSubs});
  if(typeof streamInfo!=='undefined'){streamInfo=null;streamInfoUrl='';streamInfoBusy=false;streamInfoPromise=null;streamInfoBusyUrl='';}
  if(typeof infoProbe!=='undefined'){infoProbe=null;infoProbeUrl='';}
  current={src,title,live:opt.live,titleKey:opt.titleKey||('src:'+src),key:opt.key||opt.titleKey,shareUrl:String(src).startsWith('/')?null:src,series:opt.series,ep:opt.ep,season:opt.season,epTitle:opt.epTitle,orig:opt.orig||null,stremioId:opt.stremioId||'',stremioType:opt.stremioType||'',videoHash:opt.videoHash||'',videoSize:opt.videoSize||0,filename:opt.filename||'',inlineSubs:Array.isArray(opt.inlineSubs)?opt.inlineSubs:[],poster:opt.poster||'',streamName:opt.streamName||'',headers:opt.headers||null,hid:opt.hid||'',infoHash:opt.infoHash||'',bingeGroup:opt.bingeGroup||'',addonId:opt.addonId||'',resolution:opt.resolution||'',isStremioTorrent:!!opt.isStremioTorrent,_traktMarked:false,_bingeFetched:false,_bingeDismissed:false,_bingeNext:null,_lastCwSave:0};
  if(prevResumes){current._resumes=prevResumes;current._lastResume=prevLastResume;}
  // v7.17: تتبّع ترجمة الحلقة المحوّلة إن وُجدت (تُستخرج بنفس اتصال التحويل)
  if(String(src).startsWith('/remotehls/')){
    applySubPtsMeta(opt.ptsOffset,opt.mediaBasePts);
    const _mk=String(src).match(/\/remotehls\/([^\/]+)\//);
    if(_mk)pollRemoteSubs(_mk[1]);
  } else if(!opt.keepExternalSubs && !current.live && (String(src).startsWith('/file?') || String(src).startsWith('/episode?'))){
    if(typeof autoLoadLocalEmbeddedSubs==='function')autoLoadLocalEmbeddedSubs(src);
  }
  $('ptitle').textContent=title;
  if(typeof resetQualitySelect==='function')resetQualitySelect();else if($('pq'))$('pq').innerHTML='';
  if(typeof _updateStremioPlayerChrome==='function')_updateStremioPlayerChrome();
  if(typeof updateMediaBadge==='function')updateMediaBadge();
  const vid=$('vid');
  detachHls();
  if(Hls.isSupported()&&/\.m3u8/i.test(src)){
    const _hls=new Hls({maxBufferLength:30,enableWorker:false,startPosition:(opt.live? -1 : (opt.resumePos||0))});
    hls=_hls;
    if(Hls.Events&&Hls.Events.INIT_PTS_FOUND){
      _hls.on(Hls.Events.INIT_PTS_FOUND,(ev,data)=>{
        if(hls!==_hls)return;
        if(data&&Number.isFinite(data.initPTS)&&Number.isFinite(data.timescale)&&data.timescale>0){
          hlsInitPts=data.initPTS/data.timescale;
          recomputeSubPtsOffset();
        }
      });
    }
    _hls.loadSource(src);_hls.attachMedia(vid);
    plog('hls src='+String(src).slice(0,90));
    // أخطاء قاتلة في القائمة/المقاطع → إعادة تحميل تلقائية بدل التوقف الصامت
    _hls.on(Hls.Events.ERROR,(ev,data)=>{
      if(hls!==_hls||!data||!data.fatal)return;
      plog('hls FATAL '+data.type+' '+(data.details||''));
      if(data.type === Hls.ErrorTypes.MEDIA_ERROR){
        plog('recovering mediaError');
        try{_hls.recoverMediaError();return;}catch(e){}
      }
      if(!current)return;
      current._hlsTries=current._hlsTries||0;
      if(current._hlsTries<4){
        current._hlsTries++;
        setTimeout(()=>{try{if(hls!==_hls)return;plog('hls reload #'+current._hlsTries);_hls.loadSource(current.src);}catch(e){}},1500);
      }else{
        resumeFromStall(true);
      }
    });
    // مستويات الجودة للبث الحي (إخفاء القائمة إذا ≤ 1 مستوى صالح — بدون 0k أبداً)
    _hls.on(Hls.Events.MANIFEST_PARSED,()=>{
      if(hls!==_hls)return;
      if(typeof populateHlsQualitySelect==='function')populateHlsQualitySelect(_hls.levels||[]);
      if(typeof updateMediaBadge==='function')updateMediaBadge();
    });
    selChange=()=>{const v=$('pq').value;if(v===''){_hls.currentLevel=-1;}else _hls.currentLevel=parseInt(v);};
  }else{
    if(src.startsWith('/')){
      vid.src = src;
    }else if(opt.hid){
      vid.src = '/proxy?url='+encodeURIComponent(src)+'&hid='+encodeURIComponent(opt.hid);
    }else{
      vid.src = '/stream?url='+encodeURIComponent(src);
    }
    plog('src='+String(src).slice(0,90));
  }
  $('player').classList.add('open');
  if(!opt.keepExternalSubs && typeof window!=='undefined' && window.MyPlyrStremioSubtitles && typeof window.MyPlyrStremioSubtitles.onVideoLoaded==='function' && window.MyPlyrStremioHost){
    try{window.MyPlyrStremioSubtitles.onVideoLoaded(window.MyPlyrStremioHost.getCurrentPlayback());}catch(e){}
  }

  const onPlaying = () => {
    plog('playing t='+vid.currentTime.toFixed(1)+' '+vid.videoWidth+'x'+vid.videoHeight);
    if(typeof updateMediaBadge==='function')updateMediaBadge();
    if(current && current.series && current.ep){
      const wk = current.series + '|' + current.ep;
      if(!SW[wk]){
        SW[wk] = Date.now();
        api('/api/sync_watched',{series:current.series,ep:current.ep});
      }
    }
  };
  vid.addEventListener('playing', onPlaying, {once:true});
  vid.addEventListener('playing', ()=>{clearTimeout(_stallTimer);}, {once:false});
  const _probeTarget = (typeof mediaUrlForProbe==='function') ? mediaUrlForProbe() : '';
  if(_probeTarget && !current.live){
    const _probeSrc = src;
    api('/api/media_probe',{url:_probeTarget,headers:(current&&current.headers)||undefined}).then(pr=>{
      if(current && current.src===_probeSrc && pr && pr.ok){
        if(typeof infoProbe!=='undefined'){infoProbe=pr;infoProbeUrl=_probeTarget;}
        if(typeof updateMediaBadge==='function')updateMediaBadge(pr);
      }
    }).catch(()=>{});
  }

  vid.play().then(()=>plog('play() ok')).catch(e=>{
    plog('play() rejected '+e.name+': '+e.message);
    // سياسة التشغيل التلقائي في WebView2: نجرّب صامت ثم نفتح الصوت
    if(e.name==='NotAllowedError'){
      vid.muted=true;
      vid.play().then(()=>{plog('muted play() ok');vid.muted=false;}).catch(e2=>plog('muted play() failed '+e2.name));
    }
  });
  clearInterval(saveTimer);
  if(!current.live){
    resumeAt=opt.resumePos||current.resumePos||0;
    vid.addEventListener('loadedmetadata',()=>{if(resumeAt>0&&isFinite(vid.duration)){vid.currentTime=resumeAt;}if(typeof updateMediaBadge==='function')updateMediaBadge();},{once:true});
    saveTimer=setInterval(async()=>{
      if(current&&current.titleKey&&vid.duration&&isFinite(vid.duration)&&vid.duration>0){
        const isStremioKey = !!(current.key && current.key.startsWith('stremio:'));
        const saveUrl = (current.key && (current.key.startsWith('iptv:') || isStremioKey)) ? current.key : (current.orig || current.src);
        await api('/api/save',{url:saveUrl,key:current.key||current.titleKey,title:current.title,pos:vid.currentTime,dur:vid.duration,series:current.series,ep:current.ep,orig:isStremioKey?'':current.orig});
        if(typeof persistStremioProgress==='function')persistStremioProgress(false);
        if(typeof checkStremioBingeNext==='function')checkStremioBingeNext(false);
      }},5000);
  }
}
let selChange=null;
$('pq').addEventListener('change',()=>{if(selChange)selChange();});
/* مراقبة أحداث الفيديو — لتشخيص «التشخيص شغال بس ما في صورة» */
(function(){
  const v=$('vid');
  const evs=['loadstart','loadedmetadata','loadeddata','canplay','playing','waiting','stalled','suspend','abort','emptied','ended'];
  evs.forEach(n=>v.addEventListener(n,()=>{
    if(n==='loadedmetadata'||n==='canplay'||n==='playing'){
      plog(n+' rs='+v.readyState+' '+v.videoWidth+'x'+v.videoHeight+' dur='+(isFinite(v.duration)?v.duration.toFixed(1):'inf'));
      if(typeof updateMediaBadge==='function')updateMediaBadge();
    }else if(n!=='waiting'&&n!=='suspend'&&n!=='stalled'){plog(n+' rs='+v.readyState);}
    else{
      plog(n+' t='+(v.currentTime||0).toFixed(1));
      if(n==='waiting'||n==='stalled'){
        const t0=v.currentTime||0;
        clearTimeout(_stallTimer);
        _stallTimer=setTimeout(()=>{
          if(!v.paused && ((v.currentTime||0)-t0)<1.2){plog('توقف البث '+ (v.currentTime||0).toFixed(1));resumeFromStall(false);}
        },8000);
      }
    }
  }));
  v.addEventListener('error',()=>{
    const e=v.error||{};
    plog('ERROR code='+e.code+' msg='+(e.message||'')+' net='+(e.networkState||v.networkState));
    // مسار التحويل فشل بنافذة العرض ⇒ نجرّب HLS محلي (hls.js) — نفس المسار اللي بتشتغل فيه القنوات
    if(current && !current._triedHls && (String(current.src).startsWith('/file') || String(current.src).startsWith('/remux') || String(current.src).startsWith('/stream') || String(current.src).startsWith('/proxy') || /^https?:\/\//i.test(String(current.src)))){
      current._triedHls=true;
      plog('switch → /api/remotehls');
      api('/api/remotehls',{url:String(current.orig||current.src),headers:current.headers||undefined}).then(r=>{
        if(r&&r.playlist){
          plog('hls ready '+r.playlist);
          _startStream(r.playlist,current.title,{live:false,titleKey:current.titleKey,key:current.key,series:current.series,ep:current.ep,season:current.season,epTitle:current.epTitle,orig:current.orig||current.src,resumePos:0,keepExternalSubs:true,ptsOffset:r.pts_offset,mediaBasePts:r.media_base_pts,stremioId:current.stremioId,stremioType:current.stremioType,videoHash:current.videoHash,videoSize:current.videoSize,filename:current.filename,inlineSubs:current.inlineSubs,poster:current.poster,streamName:current.streamName,headers:current.headers,hid:current.hid,infoHash:current.infoHash,bingeGroup:current.bingeGroup,addonId:current.addonId,resolution:current.resolution,isStremioTorrent:current.isStremioTorrent});
        }else{
          plog('hls failed '+((r&&r.error)||''));
          toast('❌ ' + ((r&&r.error)||'تعذّر تجهيز الحلقة'));
        }
      }).catch(e=>plog('hls EXC '+e));
    }
  });
  v.addEventListener('progress',()=>{if(v.buffered.length)plog('progress buf='+v.buffered.end(0).toFixed(1)+'s rs='+v.readyState);},{once:true});
})();
/* ---------- خصائص الفيديو (نفس نسخة أندرويد: الدقة/الكودك/البتريت/الإطارات/الحجم) ---------- */
let infoTimer=null, infoText='', infoProbe=null, infoProbeUrl='', infoProbeBusy=false;
const fpsStat={count:0,t0:0,fps:0};
(function fpsTicker(){
  const v=$('vid');
  if(v&&v.requestVideoFrameCallback){
    v.requestVideoFrameCallback((now)=>{
      fpsStat.count++;
      if(!fpsStat.t0)fpsStat.t0=now;
      const dt=now-fpsStat.t0;
      if(dt>=1000){fpsStat.fps=fpsStat.count*1000/dt;fpsStat.count=0;fpsStat.t0=now;}
      setTimeout(fpsTicker,0);
    });
  }else{setTimeout(fpsTicker,1000);}
})();
function resLabel(w,h){
  const W=Math.max(w||0,h||0);
  if(W>=3600)return '4K UHD';
  if(W>=2400)return '2K QHD';
  if(W>=1800)return 'Full HD 1080';
  if(W>=1200)return 'HD 720';
  if(W>=800)return'SD 480';
  if(W>0)return 'منخفضة';
  return '—';
}
function codecLabel(c){
  if(!c)return '—';
  const s=String(c).toLowerCase();
  if(s.startsWith('avc')||s.startsWith('h264'))return c+' (H.264)';
  if(s.startsWith('hvc')||s.startsWith('hev'))return c+' (HEVC)';
  if(s.startsWith('av01'))return c+' (AV1)';
  if(s.startsWith('vp9')||s.startsWith('vp09'))return c+' (VP9)';
  if(s.startsWith('mp4a'))return c+' (AAC)';
  if(s.startsWith('ec-3')||s.startsWith('ac-3'))return c+' (AC3)';
  return c;
}
function fmtSize(b){
  if(!b||b<0)return 'غير معروف';
  const u=['بايت','KB','MB','GB','TB'];let i=0,n=b;
  while(n>=1024&&i<u.length-1){n/=1024;i++;}
  return (n>=100?n.toFixed(0):n.toFixed(2))+' '+u[i];
}
function toggleInfo(){
  const el=$('pinfo');
  if(el.style.display==='block'){el.style.display='none';if(infoTimer){clearInterval(infoTimer);infoTimer=null;}return;}
  el.innerHTML='<div class="ihead"><button onclick="runSpeedTest()" id="spdBtna">⚡ سرعه النت</button><button onclick="copyInfo()">📋 نسخ التقرير</button><button onclick="toggleInfo()">✕</button></div><div id="infoBody"></div>';
  el.style.display='block';
  refreshInfo();
  if(!speedRes&&!speedBusy)setTimeout(()=>{runSpeedTest();},400);   // قياس تلقائي أول فتحة
  if(infoTimer)clearInterval(infoTimer);
  infoTimer=setInterval(refreshInfo,1000);
}
function copyInfo(){
  const t=infoText||'';
  navigator.clipboard.writeText(t).then(()=>{const b=$('pinfo').querySelector('button');if(b){b.textContent='✓ نسخت';setTimeout(()=>b.textContent='📋 نسخ التقرير',1400);}})
    .catch(()=>{const ta=document.createElement('textarea');ta.value=t;document.body.appendChild(ta);ta.select();document.execCommand('copy');ta.remove();});
}
async function refreshInfo(){
  const box=$('infoBody'),v=$('vid');
  if(!box||!v)return;
  if(!streamInfo&&!streamInfoBusy)ensureStreamInfo(false);
  const src=(current&&current.src)?current.src:(v.currentSrc||'');
  if(src&&src!==infoProbeUrl&&!infoProbeBusy){
    infoProbeBusy=true;infoProbeUrl=src;infoProbe=null;
    try{infoProbe=await api('/api/media_probe',{url:src});}catch(e){infoProbe={ok:false,error:String(e)};}
    infoProbeBusy=false;
  }
  const pr=infoProbe||{};
  const lvl=(typeof hls!=='undefined'&&hls&&hls.currentLevel>=0&&hls.levels&&hls.levels[hls.currentLevel])?hls.levels[hls.currentLevel]:null;
  const w=v.videoWidth||0,h=v.videoHeight||0;
  const dur=isFinite(v.duration)?v.duration:0;
  const pos=v.currentTime||0;
  const q=(v.getVideoPlaybackQuality&&v.getVideoPlaybackQuality())||{};
  const hlsRes=(lvl&&lvl.width&&lvl.height)?(lvl.width+'×'+lvl.height):(pr.variants&&pr.variants.length?pr.variants.map(x=>x.width+'×'+x.height).join(' / '):'—');
  const hlsBit=lvl&&lvl.bitrate?Math.round(lvl.bitrate/1000)+' kbps':'—';
  const hlsCodec=(lvl&&(lvl.videoCodec||lvl.audioCodec))?[lvl.videoCodec,lvl.audioCodec].filter(Boolean).join(' | '):((pr.variants&&pr.variants[0]&&pr.variants[0].codecs)||'—');
  const avgBit=(pr.size&&dur>0)?Math.round(pr.size*8/dur/1000)+' kbps':'—';
  let bufAhead=0;
  try{for(let i=0;i<v.buffered.length;i++){if(v.buffered.start(i)<=pos&&pos<=v.buffered.end(i)){bufAhead=v.buffered.end(i)-pos;break;}}}catch(e){}
  const kind=pr.kind==='hls'?'HLS (بث مجزّأ)':(pr.content_type?('ملف — '+pr.content_type.split(';')[0]):'—');
  const si=(streamInfo&&streamInfo.ok)?streamInfo:null;
  const sv=(si&&si.video)?si.video:{};
  const realW=sv.width||w, realH=sv.height||h;
  const realFps=sv.fps||fpsStat.fps||0;
  const realBit=si&&si.bitrate?Math.round(si.bitrate):(lvl&&lvl.bitrate?Math.round(lvl.bitrate/1000):0);
  const subsN=si&&si.subs?si.subs.length:0;
  const subsTxt=subsN?(subsN+' مسار ('+si.subs.map(x=>subLangName(x.lang)).join(', ')+')'):'لا يوجد';
  const netLines=['🌐 <b>الشبكة</b>'];
  if(speedBusy){
    netLines.push('سرعة النت: جاري القياس… (ثوانٍ قليلة)');
  }else if(speedRes&&speedRes.ok){
    const it=speedRes.internet||{};
    netLines.push('سرعة النت: <b>'+(it.mbps||0)+' Mbps</b>   ·   TTFB '+(it.ttfb_ms||0)+' ms   ·   '+(it.source||''));
    if(speedRes.servers&&speedRes.servers.length){
      netLines.push('سيرفرك  : '+speedRes.servers.map(x=>x.host+' '+x.ttfb_ms+' ms').join('  ·  '));
    }
    const md=speedRes.media||{};
    netLines.push('الفيديو  : '+(md.ok?(md.mbps+' Mbps  (مسار الوسائط فعلياً)'):('— '+(md.note||'ما انقاس'))));
    if(speedRes.verdict)netLines.push('الحكم   : <b>'+speedRes.verdict+'</b>');
    if(speedRes.at)netLines.push('وقت القياس: '+new Date(speedRes.at*1000).toLocaleTimeString());
  }else if(speedRes&&speedRes.error){
    netLines.push('سرعة النت: ✕ '+String(speedRes.error).slice(0,60));
  }else{
    netLines.push('سرعة النت: — (اضغط «⚡ سرعه النت» فوق)');
  }
  const lines=[
    '📄 <b>المصدر</b>',
    'العنوان : '+(((current&&current.title)||'—')).slice(0,60),
    'المضيف  : '+(pr.host||(src?src.replace(/^https?:\/\//,'').split('/')[0]:'—')),
    'النوع   : '+kind,
    'الحجم   : '+fmtSize(pr.size),
    'البتريت : '+(realBit?realBit+' kbps':'—')+(avgBit!=='—'?'  ·  متوسط '+avgBit:'')+'  (من الملف)',
    '',
    '🎞 <b>الصورة</b>',
    'الدقة   : '+(realW?realW+'×'+realH+'  ('+resLabel(realW,realH)+')':'—'),
    'الشاشة  : '+screen.width+'×'+screen.height+' @'+Math.round((window.devicePixelRatio||1)*100)+'%',
    'النسبة   : '+(realW&&realH?(realW/realH).toFixed(2)+':1  =  '+Math.round(realW/realH*9)+':9':'—'),
    'الإطارات: '+(realFps?realFps.toFixed(2)+' fps':'—')+'   ·   مسقطة '+(q.droppedVideoFrames||0)+' من '+(q.totalVideoFrames||0),
    'الكودك  : '+codecLabel(sv.codec?sv.codec+(sv.profile?(' ('+sv.profile+')'):''):hlsCodec),
    'الصوت   : '+((si&&si.audio&&si.audio.length)?si.audio.map(a=>((a.codec||'?')+(a.channels?'/'+a.channels:'')+(a.lang?' ['+subLangName(a.lang)+']':''))).join('  ·  '):'—'),
    'الترجمة : <b>'+subsTxt+'</b>',
    'المستوى : '+hlsRes+' @ '+hlsBit,
    ...netLines,
    '',
    '▶️ <b>التشغيل</b>',
    'الموضع  : '+fmtTime(pos)+' / '+(current&&current.live?'بث مباشر':(dur?fmtTime(dur):'—'))+(dur?('   ('+Math.round(pos/dur*100)+'%)'):''),
    'المخزّن : '+bufAhead.toFixed(1)+' ث',
    'الحالة  : '+(v.paused?'موقوف':(v.readyState>=3?'يعمل ✓':'يحضّر…'))+'   ·   السرعة '+v.playbackRate+'x'
  ];
  infoText=lines.join('\n').replace(/<[^>]+>/g,'');
  box.innerHTML=lines.join('\n');
}
/* ---------- الترجمة: استخراج المسار المدمج بـffmpeg (البانل ما بيعطي ملفات ترجمة) ---------- */
let streamInfo=null, streamInfoUrl='', streamInfoBusy=false, streamInfoPromise=null, streamInfoBusyUrl='';
let subsBusy=false, activeSubKey='', subTrackEl=null, subBlobUrl=null;
let speedRes=null, speedBusy=false;
async function runSpeedTest(){
  if(speedBusy)return;
  speedBusy=true; speedRes=null;
  const b=$('spdBtna'); if(b){b.textContent='⏳ جاري القياس…';b.disabled=true;}
  refreshInfo();
  const need=((streamInfo&&streamInfo.ok)?(streamInfo.bitrate||0):((lvl&&lvl.bitrate)?Math.round(lvl.bitrate/1000):0));
  try{speedRes=await api('/api/speed_test',{url:mediaUrlForProbe(),need_kbps:need||0});}
  catch(e){speedRes={ok:false,error:String(e)};}
  speedBusy=false;
  const b2=$('spdBtna'); if(b2){b2.textContent='⚡ سرعه النت';b2.disabled=false;}
  refreshInfo();
  if(speedRes&&speedRes.ok){
    const it=speedRes.internet||{};
    toast('⚡ سرعه النت: '+(it.mbps||0)+' Mbps  ·  سيرفرك '+(speedRes.current_ttfb||0)+' ms');
  }else{
    toast('⚠️ القياس ما نجح — جرّب كمان مرة');
  }
}
function mediaUrlForProbe(){
  const c=current||{};
  // لو المشغل يستخدم نسخة HLS مخزّنة محلياً (remotehls) نستخدمها — استخراج الترجمة يصير من القرص بدل تحميل الحلقة من النت
  const _local=String(c.src||'');
  if(_local.startsWith('/remotehls/')) return location.origin + _local;
  if(_local.startsWith('/file?') || _local.startsWith('/episode?')) return _local;
  let u=c.orig||c.src||'';
  if(typeof u!=='string'||!u)return '';
  let m=/[?&]orig=([^&]+)/.exec(u); if(m)u=decodeURIComponent(m[1]);
  let s=/[?&]url=([^&]+)/.exec(u); if(s)u=decodeURIComponent(s[1]);
  if(u.startsWith('/file?') || u.startsWith('/episode?')) return u;
  return /^https?:/i.test(u)?u:'';
}
async function ensureStreamInfo(force){
  const u=mediaUrlForProbe(); if(!u)return null;
  if(!force&&streamInfoUrl===u&&streamInfo)return streamInfo;
  if(streamInfoBusy && streamInfoPromise && streamInfoBusyUrl===u) return streamInfoPromise;
  streamInfoBusy=true;
  streamInfoBusyUrl=u;
  streamInfoPromise=(async()=>{
    let res=null;
    try{res=await api('/api/stream_info',{url:u});}catch(e){res={ok:false,error:String(e)};}
    if(streamInfoBusyUrl===u){
      streamInfo=res;
      streamInfoUrl=u;
      streamInfoBusy=false;
      streamInfoPromise=null;
      if(typeof updateMediaBadge==='function')updateMediaBadge();
    }
    return res;
  })();
  return streamInfoPromise;
}
async function autoLoadLocalEmbeddedSubs(expectedSrc){
  try{
    const si=await ensureStreamInfo(true);
    if(!current || current.src!==expectedSrc || subsOffByUser || subCues.length>0 || !si || !si.ok) return;
    const textSubs=(Array.isArray(si.subs)?si.subs:[]).filter(s=>s && !s.bitmap && Number(s.index)>=0);
    let picked=textSubs.find(s=>{
      const l=String(s.lang||'').toLowerCase();
      const t=String(s.title||'').toLowerCase();
      return l==='ar'||l==='ara'||l==='arb'||t.includes('arab')||t.includes('عرب');
    });
    if(!picked && si.sidecar){
      picked={index:-3,lang:'ar',title:'ترجمة مرفقة ('+si.sidecar+')'};
    }
    if(!picked && textSubs.length){
      picked=textSubs[0];
    }
    if(!picked) return;
    const d=await api('/api/subs_extract',{url:expectedSrc,index:Number(picked.index)});
    if(!current || current.src!==expectedSrc || subsOffByUser || subCues.length>0) return;
    if(d && d.ok && d.vtt){
      const niceLabel=(Number(picked.index)===-3)
        ? 'الترجمة المرفقة'
        : (subLangName(picked.lang)+' (مدمجة)');
      subShift=0;subScale=1;
      activeSubKey='0:'+picked.index;
      if(window._stremioSubState){
        window._stremioSubState.activeSubMode='embedded';
        window._stremioSubState.activeSubTrackIndex=Number(picked.index);
        window._stremioSubState.activeStremioSubUrl='';
        window._stremioSubState.activeSubLabel=niceLabel;
      }
      applyVttText(d.vtt,niceLabel,!!d.cached,'embedded');
      if(window.MyPlyrStremioSubtitles && typeof window.MyPlyrStremioSubtitles.syncActiveState==='function'){
        try{window.MyPlyrStremioSubtitles.syncActiveState();}catch(e){}
      }
    }
  }catch(e){}
}
/* ---------- subtitle styling & controls ---------- */
let subStyleSettings = {size: 'normal', shadow: true};
try {
  const savedSubStyle = JSON.parse(localStorage.getItem('myplyr_sub_style') || '{}');
  if(savedSubStyle) subStyleSettings = {...subStyleSettings, ...savedSubStyle};
} catch(e){}

function applySubStyle(){
  let el = $('subCueStyle');
  if(!el){
    el = document.createElement('style');
    el.id = 'subCueStyle';
    document.head.appendChild(el);
  }
  const sizes = {
    'normal': '20px',
    'large': '28px',
    'huge': '36px'
  };
  const sizeVal = sizes[subStyleSettings.size] || '20px';
  const shadowCss = subStyleSettings.shadow
    ? 'text-shadow: 2px 2px 0 #000, -2px -2px 0 #000, 2px -2px 0 #000, -2px 2px 0 #000, 0 4px 8px rgba(0,0,0,1) !important; background-color: rgba(0,0,0,0.85) !important;'
    : 'text-shadow: 1px 1px 2px #000 !important; background-color: rgba(0,0,0,0.6) !important;';

  el.textContent = `
    ::cue, video::cue {
      font-size: ${sizeVal} !important;
      color: #ffffff !important;
      font-family: 'Segoe UI', Tahoma, Arial, sans-serif !important;
      border-radius: 4px !important;
      line-height: 1.35 !important;
      padding: 2px 8px !important;
      ${shadowCss}
    }
  `;
}

function setSubSize(sz){
  subStyleSettings.size = sz;
  localStorage.setItem('myplyr_sub_style', JSON.stringify(subStyleSettings));
  applySubStyle();
  const names = {'normal': 'عادي', 'large': 'كبير', 'huge': 'ضخم'};
  toast('حجم الترجمة: ' + (names[sz] || sz));
}

function toggleSubShadow(){
  subStyleSettings.shadow = !subStyleSettings.shadow;
  localStorage.setItem('myplyr_sub_style', JSON.stringify(subStyleSettings));
  applySubStyle();
  toast(subStyleSettings.shadow ? 'تم تفعيل الظل عالي التباين للترجمة ✅' : 'تم تعطيل الظل عالي التباين');
}

function renderSubStyleControls(container){
  const h = document.createElement('div');
  h.className = 'sm-h';
  h.style.borderTop = '1px solid rgba(255,255,255,.15)';
  h.style.marginTop = '8px';
  h.style.paddingTop = '6px';
  h.textContent = '🎨 حجم ونمط الترجمة:';
  container.appendChild(h);

  const row = document.createElement('div');
  row.style.display = 'flex';
  row.style.gap = '4px';
  row.style.marginBottom = '4px';

  [['normal', 'عادي'], ['large', 'كبير'], ['huge', 'ضخم']].forEach(([sz, lbl]) => {
    const btn = document.createElement('button');
    btn.textContent = lbl;
    btn.style.flex = '1';
    btn.style.textAlign = 'center';
    btn.style.padding = '5px 4px';
    btn.style.fontSize = sz === 'huge' ? '13px' : (sz === 'large' ? '12px' : '11px');
    if(subStyleSettings.size === sz) btn.className = 'on';
    btn.onclick = () => {
      setSubSize(sz);
      toggleSubsMenu(); toggleSubsMenu();
    };
    row.appendChild(btn);
  });
  container.appendChild(row);

  const shBtn = document.createElement('button');
  shBtn.textContent = subStyleSettings.shadow ? '✅ ظل عالي التباين (مفعّل)' : '⬜ تباين عادي';
  shBtn.style.fontSize = '11px';
  shBtn.style.textAlign = 'center';
  shBtn.onclick = () => {
    toggleSubShadow();
    toggleSubsMenu(); toggleSubsMenu();
  };
  container.appendChild(shBtn);
}

let subsOffByUser=false, remoteSubVtt='', remoteSubKey='', remoteSubPoll=null;
async function pollRemoteSubs(key){
  remoteSubKey=key; remoteSubVtt='';
  if(remoteSubPoll){clearInterval(remoteSubPoll);remoteSubPoll=null;}
  let tries=0;
  const tick=async()=>{
    if(remoteSubKey!==key)return;
    tries++;
    let d=null;
    try{d=await api('/api/remotehls_subs',{key:key});}catch(e){return;}
    if(remoteSubKey!==key)return;
    if(d&&(d.pts_offset!==undefined||d.media_base_pts!==undefined)){
      applySubPtsMeta(d.pts_offset,d.media_base_pts);
    }
    if(d&&d.state==='ready'&&d.vtt){
      const prev=(remoteSubVtt.match(/-->/g)||[]).length;
      const cur=(d.vtt.match(/-->/g)||[]).length;
      if(cur>prev){
        remoteSubVtt=d.vtt;
        if(curVttLabel==='المدمجة'){
          curVttText=d.vtt;
          subCues=parseVttCues(d.vtt);
          _lastSubText='\0';
          renderSubs();
        }else if(!subCues.length&&!subsOffByUser){
          applyVttText(d.vtt,'المدمجة');
          toast('✅ ترجمة مدمجة جاهزة — تُستخرج مع تحويل الحلقة');
        }
      }
    }
    const ptsReady=(d&&d.pts_offset!==null&&d.pts_offset!==undefined);
    if((d&&d.state==='none'&&(ptsReady||tries>=6))||tries>240){
      clearInterval(remoteSubPoll);remoteSubPoll=null;
    }
  };
  remoteSubPoll=setInterval(tick,15000);
  tick();
}
function subLangName(code){
  const L={ar:'العربية',ara:'العربية',en:'الإنجليزية',eng:'الإنجليزية',fr:'الفرنسية',fre:'الفرنسية',
           tr:'التركية',tur:'التركية',es:'الإسبانية',spa:'الإسبانية',und:'غير محددة'};
  const k=String(code||'').toLowerCase();
  return L[k]||(k?k.toUpperCase():'ترجمة');
}
function resetSubScale(){
  subScale=1;
  const l=$('subScaleLbl'); if(l)l.textContent='تصحيح المعدل: بدون (×1)';
  const b=$('subScaleResetBtn'); if(b)b.textContent='×1';
}
/* مزامنة تلقائية بالصوت: تقيس تصحيح المعدل (FPS) والإزاحة من الكلام داخل الفيديو */
async function autoSyncSubtitles(){
  if(!curVttText){toast('حمّل ترجمة أولاً');return;}
  const m=$('subsMenu');
  const u=mediaUrlForProbe();
  const orig=m?m.innerHTML:'';
  if(m)m.innerHTML='<div class="sm-h">🎙 عم نحلّل الصوت ونطابق بدايات الكلام… <span id="asyEl">0</span> ث</div>'+
                   '<div class="sm-h" style="color:#F37045">أول 10 دقائق — بياخد ~دقيقة</div>';
  const t0=Date.now();
  const timer=setInterval(()=>{const e=$('asyEl');if(e)e.textContent=Math.round((Date.now()-t0)/1000);},500);
  let d=null;
  try{ d=await api('/api/sub_auto_sync',{url:u,vtt:curVttText,max_seconds:600}); }
  catch(e){ d={ok:false,error:String(e)}; }
  clearInterval(timer);
  if(!d||!d.ok){
    if(m)m.innerHTML='<div class="sm-h">تعذّر: '+((d&&d.error)||'غير معروف')+'</div>';
    setTimeout(()=>{ if(m){m.innerHTML='';renderSubSyncControls(m);} },3200);
    toast('⚠️ المزامنة التلقائية ما نجحت');
    return;
  }
  subScale=(d.scale_changed&&d.scale>0)?d.scale:1;
  subShift=Math.round((d.offset_ms||0))/1000;
  if(Object.is(subShift,-0))subShift=0;
  if(m){
    m.innerHTML=
      '<div class="sm-h" style="color:#F37045;font-weight:700">'+(d.badge||'تمت المزامنة')+'</div>'+
      '<div class="sm-h">تصحيح المعدل: ×'+(subScale.toFixed(4))+' · الإزاحة: '+((subShift>0?'+':'')+subShift.toFixed(2))+' ث</div>'+
      '<div class="sm-h">جُمل متطابقة: '+(d.matched_pairs||0)+' من '+(d.cues||0)+' · ثقة '+Math.round((d.confidence||0)*100)+'%</div>'+
      (d.detail?'<div class="sm-h">'+d.detail+'</div>':'');
    renderSubSyncControls(m);
  }
  toast('🎙 '+((d.badge||'تمت المزامنة'))+' — إزاحة '+((subShift>0?'+':'')+subShift.toFixed(2))+' ث');
}
/* دمج الترجمة داخل الملف بلا إعادة ترميز */
async function mergeSubtitleIntoFile(){
  if(!curVttText){toast('حمّل ترجمة أولاً');return;}
  const u=mediaUrlForProbe();
  if(/^https?:/i.test(u)){toast('الدمج يحتاج ملفاً محلياً — نزّل الحلقة أولاً');return;}
  const m=$('subsMenu');
  if(m)m.innerHTML='<div class="sm-h">📦 عم ندمج الترجمة بالملف (بلا إعادة ترميز)…</div>';
  let d=null;
  try{ d=await api('/api/sub_merge',{url:u,vtt:curVttText}); }catch(e){ d={ok:false,error:String(e)}; }
  if(m){ m.innerHTML= d&&d.ok
    ? '<div class="sm-h" style="color:#F37045">✅ تم الدمج</div><div class="sm-h">'+((d.out_path||'').split(/[\\/]/).pop())+' · '+Math.round((d.size||0)/1048576)+'MB</div>'
    : '<div class="sm-h">تعذّر: '+((d&&d.error)||'غير معروف')+'</div>';
    setTimeout(()=>{ if(m){m.innerHTML='';renderSubSyncControls(m);} },5000);
  }
  toast(d&&d.ok?'📦 تم دمج الترجمة بالملف':'❌ فشل الدمج');
}
function renderSubSyncControls(container){
  if(!subCues.length)return;
  const rowFine=document.createElement('div');rowFine.style.display='flex';rowFine.style.gap='4px';
  [['-0.1ث',-0.1],['0',0],['+0.1ث',0.1]].forEach(([txt,sec])=>{
    const b=document.createElement('button');b.style.flex='1';b.style.textAlign='center';
    if(sec===0){
      b.id='subShiftResetBtn';
      b.textContent=(subShift===0?'0':((subShift>0?'+':'')+subShift+'ث'));
      b.title='إعادة ضبط الإزاحة للصفر';
      b.onclick=()=>{resetSubShift();};
    }else{
      b.textContent=txt;
      b.onclick=()=>{nudgeSubs(sec);};
    }
    rowFine.appendChild(b);
  });
  container.appendChild(rowFine);
  const row=document.createElement('div');row.style.display='flex';row.style.gap='4px';
  [['⏪ إزاحة -1ث',-1],['⏩ إزاحة +1ث',1]].forEach(([txt,sec])=>{
    const b=document.createElement('button');b.textContent=txt;b.style.flex='1';b.style.textAlign='center';
    b.onclick=()=>{nudgeSubs(sec);};row.appendChild(b);
  });
  container.appendChild(row);
  const sh=document.createElement('div');sh.className='sm-h';sh.id='subShiftLbl';
  sh.textContent='الإزاحة الحالية: '+(subShift>0?'+':'')+subShift+' ث (لضبط التوقيت)';
  container.appendChild(sh);
  const row2=document.createElement('div');row2.style.display='flex';row2.style.gap='4px';
  [['⬆ ارفع الترجمة',5],['⬇ نزّل الترجمة',-5]].forEach(([txt,d])=>{
    const b=document.createElement('button');b.textContent=txt;b.style.flex='1';b.style.textAlign='center';
    b.onclick=()=>{nudgeSubLine(d);const h=$('subHeightLbl');if(h)h.textContent='ارتفاع الترجمة: '+(100-subBot)+'% من أعلى الشاشة';};row2.appendChild(b);
  });
  container.appendChild(row2);
  const sh2=document.createElement('div');sh2.className='sm-h';sh2.id='subHeightLbl';
  sh2.textContent='ارتفاع الترجمة: '+(100-subBot)+'% من أعلى الشاشة';
  container.appendChild(sh2);
  /* أدوات المزامنة الذكية والدمج */
  const rowSync=document.createElement('div');rowSync.style.display='flex';rowSync.style.gap='4px';
  const bAuto=document.createElement('button');bAuto.textContent='🎙 زامن بالصوت';
  bAuto.title='يقيس الإزاحة وتصحيح المعدل من كلام الممثلين داخل الفيديو';
  bAuto.style.flex='1';bAuto.style.textAlign='center';bAuto.onclick=()=>{autoSyncSubtitles();};
  const bMerge=document.createElement('button');bMerge.textContent='📦 ادمج بالملف';
  bMerge.title='يدمج الترجمة داخل MKV/MP4 بلا إعادة ترميز (copy)';
  bMerge.style.flex='1';bMerge.style.textAlign='center';bMerge.onclick=()=>{mergeSubtitleIntoFile();};
  rowSync.appendChild(bAuto);rowSync.appendChild(bMerge);
  container.appendChild(rowSync);
  const sc=document.createElement('div');sc.className='sm-h';sc.id='subScaleLbl';
  sc.textContent=(subScale&&subScale!==1)?('تصحيح المعدل: ×'+subScale.toFixed(4)):'تصحيح المعدل: بدون (×1)';
  container.appendChild(sc);
  if(subScale&&subScale!==1){
    const bReset=document.createElement('button');bReset.id='subScaleResetBtn';bReset.textContent='إرجاع المعدل ×1';
    bReset.style.textAlign='center';bReset.onclick=()=>{resetSubScale();toast('↩️ رجعنا تصحيح المعدل لـ×1');};
    container.appendChild(bReset);
  }
}
async function toggleSubsMenu(){
  const m=$('subsMenu');
  if(m.style.display==='flex'){m.style.display='none';return;}
  m.style.display='flex';
  m.innerHTML='<div class="sm-h">جاري فحص الترجمة داخل الملف…</div>';
  const si=await ensureStreamInfo(false);
  const rawList=(si&&si.ok&&si.subs)?si.subs.filter(s=>s && !s.bitmap):[];
  const list=rawList.slice();
  if(si&&si.ok&&si.sidecar){
    list.push({index:-3,lang:'ar',codec:'مرفقة',title:si.sidecar});
  }
  m.innerHTML='';
  const head=document.createElement('div');head.className='sm-h';
  if(!list.length){
    if(remoteSubVtt){
      head.textContent='الترجمة المدمجة تُستخرج مع تحويل الحلقة (بلا اتصال إضافي):';
      m.appendChild(head);
      const sb=document.createElement('button');sb.textContent='✅ المدمجة — جاهزة';
      sb.onclick=()=>{applyVttText(remoteSubVtt,'المدمجة',false,'embedded');};
      m.appendChild(sb);
      const onlR=document.createElement('button');
      onlR.textContent='🌐 ترجمة عربية من الإنترنت';
      onlR.style.borderColor='#F37045';onlR.style.color='#F37045';
      onlR.onclick=()=>onlineSubsMenu();
      m.appendChild(onlR);
      renderSubSyncControls(m);
      const ofb=document.createElement('button');ofb.textContent='✕ إيقاف الترجمة';
      ofb.onclick=()=>{disableSubs();m.style.display='none';};
      m.appendChild(ofb);
      renderSubStyleControls(m);
      return;
    }
    head.textContent=(si&&si.ok)?'لا يوجد ترجمة مدمجة بهذا الملف':('تعذّر الفحص: '+((si&&si.error)||'—'));
    m.appendChild(head);
    const b=document.createElement('button');b.textContent='🔎 إعادة المحاولة';
    b.onclick=async()=>{await ensureStreamInfo(true);toggleSubsMenu();toggleSubsMenu();};
    m.appendChild(b);
    const onl2=document.createElement('button');
    onl2.textContent='🌐 ترجمة عربية من الإنترنت';
    onl2.style.borderColor='#F37045';onl2.style.color='#F37045';
    onl2.onclick=()=>onlineSubsMenu();
    m.appendChild(onl2);
    renderSubSyncControls(m);
    if(subCues.length){
      const ofb2=document.createElement('button');ofb2.textContent='✕ إيقاف الترجمة';
      ofb2.onclick=()=>{disableSubs();m.style.display='none';};
      m.appendChild(ofb2);
    }
    renderSubStyleControls(m);
    return;
  }
  head.textContent='اختر الترجمة ('+list.length+'):';
  m.appendChild(head);
  const onl=document.createElement('button');
  onl.textContent='🌐 ترجمة عربية من الإنترنت';
  onl.style.borderColor='#F37045';onl.style.color='#F37045';
  onl.onclick=()=>onlineSubsMenu();
  m.appendChild(onl);
  renderSubSyncControls(m);
  list.forEach((s,i)=>{
    const b=document.createElement('button');
    b.textContent=(Number(s.index)===-3)
      ? ('ترجمة مرفقة ('+(s.title||'')+')')
      : (subLangName(s.lang)+' — مسار '+(i+1)+(s.codec?' ('+s.codec+')':''));
    if(activeSubKey==='0:'+s.index)b.className='on';
    b.onclick=()=>applySubtitle(s.index);
    m.appendChild(b);
  });
  const off=document.createElement('button');
  off.textContent='✕ إيقاف الترجمة';
  off.onclick=()=>{disableSubs();m.style.display='none';};
  m.appendChild(off);
  renderSubStyleControls(m);
}
async function applySubtitle(index){
  const m=$('subsMenu');
  const u=mediaUrlForProbe();
  m.innerHTML='<div class="sm-h">جاري تجهيز الترجمة…</div>';
  let d=null;
  try{d=await api('/api/subs_extract',{url:u,index:index});}catch(e){d={ok:false,error:String(e)};}
  if(d&&d.pending){
    // الاستخراج من ملف بعيد بياخد ~دقيقتين: نعرض العدّاد ونستعلم كل 2.5 ثانية
    const t0=Date.now();
    m.innerHTML='<div class="sm-h">جاري استخراج الترجمة من الملف… <span id="subEl">0</span> ث</div>'+
                '<div class="sm-h" style="color:#F37045">أول مرة فقط — بعدها تصير فورية (كاش)</div>';
    let done=null;
    for(let i=0;i<90;i++){
      await new Promise(r=>setTimeout(r,2500));
      const el=$('subEl'); if(el)el.textContent=Math.round((Date.now()-t0)/1000);
      let st=null;
      try{st=await api('/api/subs_status',{key:d.key});}catch(e){}
      if(st&&st.state==='done'){done=st;break;}
      if(st&&st.state==='error'){
        m.innerHTML='<div class="sm-h">فشل: '+(st.error||'غير معروف')+'</div>';
        setTimeout(()=>{m.style.display='none';},2800);toast('❌ فشل استخراج الترجمة');return;
      }
    }
    d=done;
  }
  if(!d||!d.ok||!d.vtt){
    m.innerHTML='<div class="sm-h">فشل: '+((d&&d.error)||'انتهت المدة')+'</div>';
    setTimeout(()=>{m.style.display='none';},2800);
    toast('❌ فشل استخراج الترجمة');
    return;
  }
  subShift=0;subScale=1;
  activeSubKey='0:'+index;
  const lbl=(Number(index)===-3)?'الترجمة المرفقة':'المدمجة';
  if(window._stremioSubState){
    window._stremioSubState.activeSubMode='embedded';
    window._stremioSubState.activeSubTrackIndex=Number(index);
    window._stremioSubState.activeStremioSubUrl='';
    window._stremioSubState.activeSubLabel=lbl;
  }
  applyVttText(d.vtt,lbl,!!d.cached,'embedded');
}

/* ---------- نسبة العرض والمسارات الصوتية (Phase 3) ---------- */
const aspectModes = [
  { id: 'contain', label: 'تناسب تلقائي (Fit)' },
  { id: 'cover', label: 'ملء واقتصاص (Crop)' },
  { id: 'fill', label: 'تمديد كامل (Stretch)' },
  { id: 'scale-down', label: 'حجم أصلي (Scale Down)' }
];
let curAspectIdx = 0;
function cycleAspectRatio(){
  curAspectIdx = (curAspectIdx + 1) % aspectModes.length;
  const mode = aspectModes[curAspectIdx];
  const vid = $('vid');
  if(vid) vid.style.objectFit = mode.id;
  toast('نسبة العرض: ' + mode.label + ' 📐');
}

let curAudioTrack = -1;
async function toggleAudioMenu(){
  const m = $('audioMenu');
  if(!m) return;
  if(m.style.display === 'flex'){ m.style.display = 'none'; return; }
  const sm = $('subsMenu'); if(sm) sm.style.display = 'none';
  m.style.display = 'flex';
  m.innerHTML = '<div class="sm-h">جاري فحص المسارات الصوتية…</div>';
  const si = await ensureStreamInfo(false);
  const list = (si && si.ok && si.audio) ? si.audio : [];
  m.innerHTML = '';
  const head = document.createElement('div'); head.className = 'sm-h';
  if(!list.length){
    head.textContent = 'مسار صوتي افتراضي واحد فقط';
    m.appendChild(head);
    return;
  }
  head.textContent = 'اختر المسار الصوتي (' + list.length + '):';
  m.appendChild(head);
  list.forEach((a, i) => {
    const b = document.createElement('button');
    const lang = subLangName(a.lang || 'und');
    const ch = a.channels ? ' (' + a.channels + ')' : '';
    b.textContent = '🎧 ' + lang + ' — مسار ' + (i + 1) + ch;
    if(curAudioTrack === a.index || (curAudioTrack === -1 && i === 0)) b.className = 'on';
    b.onclick = () => switchAudioTrack(a.index);
    m.appendChild(b);
  });
}

function switchAudioTrack(aid){
  curAudioTrack = aid;
  const v = $('vid');
  const t = v.currentTime || 0;
  const isP = !v.paused;
  let src = v.src || '';
  if(!src) return;
  if(src.includes('/remux?')){
    src = src.replace(/([?&])aid=\d+/, '');
    src += (src.includes('?') ? '&' : '?') + 'aid=' + aid;
    v.src = src;
    v.currentTime = t;
    if(isP) v.play().catch(()=>{});
  } else if(current && current.url){
    api('/api/remotehls', {url: current.url, aid: String(aid)}).then(res => {
      if(res && res.playlist){
        loadHls(res.playlist, current.title || '', {resumeAt: t, isLive: false});
      }
    });
  }
  toast('تم اختيار المسار الصوتي ' + aid);
  const m = $('audioMenu'); if(m) m.style.display = 'none';
}

/* ---------- ترجمة من الإنترنت (عربي) — subtitlecat، بلا مفتاح ---------- */
let curVttText='', curVttLabel='', subShift=0, subScale=1, subLine=parseInt(localStorage.getItem('myplyr_sub_line')||'88',10);
let subPtsOffset=0, subBasePtsOffset=null, subMediaBasePts=null, hlsInitPts=null;
function _toFiniteNum(val){
  if(val===null||val===undefined||val==='')return NaN;
  const n=(typeof val==='number')?val:Number(val);
  return Number.isFinite(n)?n:NaN;
}
function recomputeSubPtsOffset(){
  let next=0;
  if(Number.isFinite(subBasePtsOffset)){
    next=subBasePtsOffset;
  }
  if(Number.isFinite(subMediaBasePts)&&Number.isFinite(hlsInitPts)){
    const cand=Math.round((subMediaBasePts-hlsInitPts)*10000)/10000;
    if(!Number.isFinite(subBasePtsOffset)||Math.abs(cand-subBasePtsOffset)<=0.5){
      next=cand;
    }
  }
  if(Object.is(next,-0))next=0;
  if(next!==subPtsOffset){
    subPtsOffset=next;
    _lastSubText='\0';
    renderSubs();
  }
}
function applySubPtsMeta(ptsOffset,mediaBasePts){
  let changed=false;
  const po=_toFiniteNum(ptsOffset);
  if(Number.isFinite(po)&&subBasePtsOffset!==po){
    subBasePtsOffset=po;
    changed=true;
  }
  if(mediaBasePts===null){
    if(subMediaBasePts!==null){subMediaBasePts=null;changed=true;}
  }else{
    const mb=_toFiniteNum(mediaBasePts);
    if(Number.isFinite(mb)&&subMediaBasePts!==mb){
      subMediaBasePts=mb;
      changed=true;
    }
  }
  if(changed)recomputeSubPtsOffset();
}
let subCues=[], subBot=parseFloat(localStorage.getItem('myplyr_sub_bot')||'12');
function vttStr(hms,ms){const q=hms.split(':').map(Number);let t=0;for(const x of q)t=t*60+x;return t+(ms?parseFloat('0.'+ms):0);}
function parseVttCues(vtt){
  const out=[];const t=String(vtt||'').replace(/^\uFEFF/,'').replace(/\r/g,'');
  const re=/^(\d{1,2}:\d{2}(?::\d{2})?)(?:[.,](\d{1,3}))?\s*-->\s*(\d{1,2}:\d{2}(?::\d{2})?)(?:[.,](\d{1,3}))?/;
  for(const block of t.split(/\n{2,}/)){
    const lines=block.split('\n');
    let idx=-1,m=null;
    for(let i=0;i<lines.length;i++){m=lines[i].trim().match(re);if(m){idx=i;break;}}
    if(idx<0)continue;
    const text=lines.slice(idx+1).join('\n').replace(/<[^>]+>/g,'').trim();
    if(!text)continue;
    out.push({s:vttStr(m[1],m[2]),e:vttStr(m[3],m[4]),text:text});
  }
  return out;
}
let hideBar=(localStorage.getItem('myplyr_hide_bar')||'1')==='1';
function applyBarPref(){
  const v=$('vid');if(!v)return;
  v.controls=!hideBar;
  const b=$('barToggle');if(b)b.style.opacity=hideBar?'0.5':'1';
}
function toggleBar(){
  hideBar=!hideBar;
  try{localStorage.setItem('myplyr_hide_bar',hideBar?'1':'0');}catch(e){}
  applyBarPref();
  toast(hideBar?'شريط التحكم مخفي — Space تشغيل/إيقاف، الأسهم تقديم':'شريط التحكم ظاهر');
}
let _lastTick=0, _lastSubText='\0', _subFrameReq=null, _subFrameMode='', _subFrameGen=0;
function stopSubFrameLoop(){
  _subFrameGen++;
  if(_subFrameReq!==null){
    const v=$('vid');
    try{
      if(_subFrameMode==='rvfc'&&v&&typeof v.cancelVideoFrameCallback==='function'){
        v.cancelVideoFrameCallback(_subFrameReq);
      }else if(_subFrameMode==='raf'&&typeof cancelAnimationFrame==='function'){
        cancelAnimationFrame(_subFrameReq);
      }
    }catch(e){}
    _subFrameReq=null;
    _subFrameMode='';
  }
}
function startSubFrameLoop(){
  const v=$('vid');
  if(!v||v.paused||v.ended)return;
  if(_subFrameReq!==null)return;
  const gen=++_subFrameGen;
  if(typeof v.requestVideoFrameCallback==='function'){
    const onFrame=(now,meta)=>{
      if(gen!==_subFrameGen)return;
      _subFrameReq=null;
      _subFrameMode='';
      if(v.paused||v.ended){renderSubs(v.currentTime);return;}
      const mt=(meta&&Number.isFinite(meta.mediaTime))?meta.mediaTime:v.currentTime;
      renderSubs(mt);
      if(gen===_subFrameGen&&!v.paused&&!v.ended){
        _subFrameMode='rvfc';
        _subFrameReq=v.requestVideoFrameCallback(onFrame);
      }
    };
    _subFrameMode='rvfc';
    _subFrameReq=v.requestVideoFrameCallback(onFrame);
  }else if(typeof requestAnimationFrame==='function'){
    const onRaf=()=>{
      if(gen!==_subFrameGen)return;
      _subFrameReq=null;
      _subFrameMode='';
      if(v.paused||v.ended){renderSubs(v.currentTime);return;}
      renderSubs(v.currentTime);
      if(gen===_subFrameGen&&!v.paused&&!v.ended){
        _subFrameMode='raf';
        _subFrameReq=requestAnimationFrame(onRaf);
      }
    };
    _subFrameMode='raf';
    _subFrameReq=requestAnimationFrame(onRaf);
  }
}
function renderSubs(mediaTime){
  const v=$('vid'),o=$('subOverlay');
  if(!v||!o)return;
  if(!subCues.length){
    if(_lastSubText!==''){
      _lastSubText='';
      o.textContent='';
      o.style.display='none';
    }
    return;
  }
  const t=(typeof mediaTime==='number'&&Number.isFinite(mediaTime))?mediaTime:v.currentTime;
  if(!Number.isFinite(t))return;
  const lookupT=((t-subPtsOffset)/((subScale&&subScale>0)?subScale:1))-subShift;
  const hits=[];
  for(const c of subCues){
    if(lookupT>=c.s&&lookupT<c.e){
      if(!hits.length||hits[hits.length-1]!==c.text)hits.push(c.text);
    }
  }
  const txt=hits.join('\n');
  const now=Date.now();
  if(now-_lastTick>8000){
    _lastTick=now;
    if(typeof plog==='function')plog('subs tick n='+subCues.length+' t='+t.toFixed(2)+' off='+subPtsOffset.toFixed(3)+' sh='+subShift+' hit='+hits.length+' ov='+(txt?'block':'none'));
  }
  if(txt===_lastSubText)return;
  _lastSubText=txt;
  if(!txt){
    o.textContent='';
    o.style.display='none';
    return;
  }
  o.textContent=txt;
  o.style.display='block';
}
function overlayStyle(){
  const o=$('subOverlay');if(!o)return;
  o.style.bottom=subBot+'%';
}
let _vidHooks=false;
function attachVidHooks(){
  if(_vidHooks)return true;
  const v=$('vid');
  if(!v)return false;
  _vidHooks=true;
  try{applyBarPref();}catch(e){}
  v.addEventListener('click',()=>{if(hideBar){v.paused?v.play():v.pause();}});
  v.addEventListener('dblclick',(e)=>{e.preventDefault();toggleFullscreenWin();});
  v.addEventListener('timeupdate',()=>{renderSubs(v.currentTime);});
  v.addEventListener('seeked',()=>{renderSubs(v.currentTime);});
  v.addEventListener('ratechange',()=>{renderSubs(v.currentTime);});
  v.addEventListener('play',()=>{renderSubs(v.currentTime);startSubFrameLoop();});
  v.addEventListener('playing',()=>{renderSubs(v.currentTime);startSubFrameLoop();});
  v.addEventListener('pause',()=>{stopSubFrameLoop();renderSubs(v.currentTime);});
  v.addEventListener('ended',()=>{stopSubFrameLoop();renderSubs(v.currentTime);});
  v.addEventListener('loadeddata',()=>{
    if(curVttText && !subCues.length) subCues=parseVttCues(curVttText);
    _lastSubText='\0';
    renderSubs(v.currentTime);
    if(!v.paused&&!v.ended)startSubFrameLoop();
  });
  v.addEventListener('emptied',()=>{
    stopSubFrameLoop();
    _lastSubText='\0';
    const o=$('subOverlay');
    if(o){o.textContent='';o.style.display='none';}
  });
  if(typeof plog==='function')plog('vid hooks on');
  return true;
}
attachVidHooks();
function applyVttText(vtt,label,cached,mode){
  const v=$('vid'),o=$('subOverlay');
  if(!v||!o||!vtt)return;
  curVttText=vtt;curVttLabel=label||'';subsOffByUser=false;
  if(typeof window!=='undefined' && window._stremioSubState){
    window._stremioSubState.activeSubLabel = label || '';
    if(mode==='embedded' || label==='المدمجة'){
      window._stremioSubState.activeSubMode = 'embedded';
      if(window._stremioSubState.activeSubTrackIndex===null) window._stremioSubState.activeSubTrackIndex = -2;
      window._stremioSubState.activeStremioSubUrl = '';
    }else if(window._stremioSubState.activeSubMode!=='stremio'){
      window._stremioSubState.activeSubMode = 'external';
      window._stremioSubState.activeSubTrackIndex = null;
      window._stremioSubState.activeStremioSubUrl = '';
    }
  }
  subCues=parseVttCues(vtt);
  attachVidHooks();
  applyBarPref();
  overlayStyle();
  _lastSubText='\0';
  renderSubs(v.currentTime);
  if(!v.paused&&!v.ended)startSubFrameLoop();
  const m=$('subsMenu');if(m)m.style.display='none';
  const dot=$('ccDot');if(dot)dot.style.opacity='1';
  let _end=0; for(const c of subCues) if(c.e>_end) _end=c.e;
  const _dur=(isFinite(v.duration)?v.duration:0);
  const _short=(_dur>300 && _end<_dur*0.75);
  toast(_short?('⚠️ الترجمة ناقصة — تنتهي عند '+fmtTime(_end)+' من '+fmtTime(_dur)):('✅ الترجمة اشتغلت — '+label+(cached?' (كاش)':'')));
  if(typeof plog==='function')plog('subs applied '+label+' cues='+subCues.length+' end='+_end.toFixed(0)+' dur='+_dur.toFixed(0));
}
function nudgeSubs(sec){
  if(!subCues.length)return toast('شغّل ترجمة أولاً');
  subShift=Math.round((subShift+sec)*100)/100;
  if(Object.is(subShift,-0))subShift=0;
  _lastSubText='\0';
  renderSubs();
  const lbl=$('subShiftLbl');
  if(lbl)lbl.textContent='الإزاحة الحالية: '+(subShift>0?'+':'')+subShift+' ث (لضبط التوقيت)';
  const rst=$('subShiftResetBtn');
  if(rst)rst.textContent=(subShift===0?'0':((subShift>0?'+':'')+subShift+'ث'));
  toast('⏱ إزاحة الترجمة: '+(subShift>0?'+':'')+subShift+' ث');
}
function resetSubShift(){
  if(!subCues.length)return toast('شغّل ترجمة أولاً');
  subShift=0;subScale=1;
  _lastSubText='\0';
  renderSubs();
  const lbl=$('subShiftLbl');
  if(lbl)lbl.textContent='الإزاحة الحالية: 0 ث (لضبط التوقيت)';
  const rst=$('subShiftResetBtn');
  if(rst)rst.textContent='0';
  toast('⏱ إعادة ضبط إزاحة الترجمة: 0 ث');
}
function nudgeSubLine(d){
  subBot=Math.max(2,Math.min(55,Math.round((subBot+d)*10)/10));
  try{localStorage.setItem('myplyr_sub_bot',String(subBot));}catch(e){}
  overlayStyle();
  toast('↕ ارتفاع الترجمة: '+subBot+'% من الأسفل');
}
async function onlineSubsMenu(){
  const m=$('subsMenu');
  m.style.display='flex';
  m.innerHTML='<div class="sm-h">جاري البحث عن ترجمة عربية…</div>';
  const c=current||{};
  const title=c.series||c.title||'';
  let d=null;
  try{d=await api('/api/subs_online',{title:title,season:String(c.season||''),ep:String(c.ep||''),lang:'ar'});}
  catch(e){d={ok:false,error:String(e)};}
  m.innerHTML='';
  const head=document.createElement('div');head.className='sm-h';
  if(!d||!d.ok){
    head.textContent='✕ '+((d&&d.error)||'ما لقيت ترجمة');
    m.appendChild(head);
    const b=document.createElement('button');b.textContent='↩ رجوع';
    b.onclick=()=>toggleSubsMenu();m.appendChild(b);
    return;
  }
  head.textContent='🌐 نتائج «'+d.query+'»:';
  m.appendChild(head);
  (d.results||[]).forEach(r=>{
    const b=document.createElement('button');
    b.textContent='🇸🇦 '+String(r.label).slice(0,46);
    b.title=(r.langs||[]).join(', ');
    b.onclick=()=>applyOnlineSub(r.srt,b.textContent);
    m.appendChild(b);
  });
  const back=document.createElement('button');back.textContent='↩ رجوع';
  back.onclick=()=>toggleSubsMenu();m.appendChild(back);
}
async function applyOnlineSub(srtUrl,label){
  const m=$('subsMenu');
  m.innerHTML='<div class="sm-h">جاري تنزيل الترجمة…</div>';
  let d=null;
  try{d=await api('/api/subs_fetch_srt',{url:srtUrl});}catch(e){d={ok:false,error:String(e)};}
  if(!d||!d.ok||!d.vtt){
    m.innerHTML='<div class="sm-h">✕ '+((d&&d.error)||'فشل التنزيل')+'</div>';
    setTimeout(()=>{m.style.display='none';},3000);toast('❌ فشل تنزيل الترجمة');return;
  }
  subShift=0;subScale=1;
  applyVttText(d.vtt,'عربي (إنترنت)');
}
function disableSubs(){
  if(subTrackEl){try{subTrackEl.track.mode='disabled';}catch(e){}try{subTrackEl.remove();}catch(e){}subTrackEl=null;}
  if(subBlobUrl){URL.revokeObjectURL(subBlobUrl);subBlobUrl=null;}
  activeSubKey='';subCues=[];curVttText='';curVttLabel='';subsOffByUser=true;_lastSubText='\0';
  if(typeof window!=='undefined' && window._stremioSubState){
    window._stremioSubState.activeSubMode='off';
    window._stremioSubState.activeSubTrackIndex=null;
    window._stremioSubState.activeStremioSubUrl='';
    window._stremioSubState.activeSubLabel='';
  }
  if(typeof plog==='function')plog('subs off');
  const ov=$('subOverlay');if(ov){ov.textContent='';ov.style.display='none';}
  const dot=$('ccDot');if(dot)dot.style.opacity='0';
  toast('الترجمة موقوفة');
}
function resetSubState(opt={}){
  const keepExt=!!opt.keepExternalSubs;
  stopSubFrameLoop();
  if(remoteSubPoll){clearInterval(remoteSubPoll);remoteSubPoll=null;}
  remoteSubKey='';remoteSubVtt='';
  subPtsOffset=0;subBasePtsOffset=null;subMediaBasePts=null;hlsInitPts=null;
  _lastSubText='\0';
  const o=$('subOverlay');if(o){o.textContent='';o.style.display='none';}
  if(!keepExt){
    if(subTrackEl){try{subTrackEl.track.mode='disabled';}catch(e){}try{subTrackEl.remove();}catch(e){}subTrackEl=null;}
    if(subBlobUrl){URL.revokeObjectURL(subBlobUrl);subBlobUrl=null;}
    subCues=[];curVttText='';curVttLabel='';activeSubKey='';
    subShift=0;subsOffByUser=false;subScale=1;
    const dot=$('ccDot');if(dot)dot.style.opacity='0';
    if(typeof window!=='undefined' && window._stremioSubState){
      window._stremioSubState.activeSubMode='off';
      window._stremioSubState.activeSubTrackIndex=null;
      window._stremioSubState.activeStremioSubUrl='';
      window._stremioSubState.activeSubLabel='';
    }
    if(typeof window!=='undefined' && window.MyPlyrStremioHost && typeof window.MyPlyrStremioHost.setBadgeCount==='function'){
      try{window.MyPlyrStremioHost.setBadgeCount(0);}catch(e){}
    }
  }
}
function detachHls(){
  stopSubFrameLoop();
  _lastSubText='\0';
  try{const o=$('subOverlay');if(o){o.textContent='';o.style.display='none';}}catch(e){}
  if(hls){hls.destroy();hls=null;}
  const v=$('vid');v.removeAttribute('src');v.load&&v.load();
}
function closePlayer(){
  curAspectIdx = 0; curAudioTrack = -1;
  const vid=$('vid');vid.pause();
  if(vid) vid.style.objectFit = 'contain';
  const am = $('audioMenu'); if(am) am.style.display = 'none';
  const sm = $('subsMenu'); if(sm) sm.style.display = 'none';
  if(current&&!current.live&&current.titleKey&&vid.duration){
    const isStremioKey = !!(current.key && current.key.startsWith('stremio:'));
    const saveUrl = (current.key && (current.key.startsWith('iptv:') || isStremioKey)) ? current.key : (current.orig || current.src);
    api('/api/save',{url:saveUrl,key:current.key||current.titleKey,title:current.title,pos:vid.currentTime,dur:vid.duration,series:current.series,ep:current.ep,orig:isStremioKey?'':current.orig});
    if(typeof persistStremioProgress==='function')persistStremioProgress(true);
  }
  if(typeof window!=='undefined'){
    if(window.MyPlyrStremioSubtitles && typeof window.MyPlyrStremioSubtitles.close==='function'){
      try{window.MyPlyrStremioSubtitles.close();}catch(e){}
    }
    if(window.MyPlyrStremioUI && typeof window.MyPlyrStremioUI.closeInPlayerStreams==='function'){
      try{window.MyPlyrStremioUI.closeInPlayerStreams();}catch(e){}
    }
    if(typeof window._stopActiveStremioTorrent==='function'){
      try{window._stopActiveStremioTorrent();}catch(e){}
    }
  }
  if(typeof hideStremioNextEpBanner==='function')hideStremioNextEpBanner();
  if(typeof hideTorrentPill==='function')hideTorrentPill();
  if(typeof resetQualitySelect==='function')resetQualitySelect();
  const mb=$('pMediaBadge');if(mb){mb.textContent='';mb.style.display='none';}
  const sb=$('stremioStreamsBtn');if(sb)sb.style.display='none';
  clearInterval(saveTimer);resetSubState();detachHls();killServerStream();
  $('player').classList.remove('open');loadHistory();
  if(party.room)partyLeave(true);
}
async function killServerStream(){await api('/api/stop',{});}

/* ---------- watch party (مشاهدة جماعية — متوافقة مع الجوال) ---------- */
const PARTY_WEB='';
let party={room:null,ws:null,role:null,seq:0,lastSeq:0,self:'PC'+Math.floor(100+Math.random()*900),
  syncTimer:null,peersTimer:null,applying:false,hostBasePos:0,hostBaseTime:0,hostPlaying:false,
  pendingSync:null,lastUrl:null,loadingUrl:null,peers:{}};
function partyTopic(){return 'myplyr-party-'+party.room.toLowerCase();}
function openParty(){
  toast('المشاهدة الجماعية معطّلة في هالنسخة');return;
  $('partyModal').classList.add('open');
  if(party.room)partyRender();
}
$('partyModal').addEventListener('click',e=>{if(e.target.id==='partyModal')$('partyModal').classList.remove('open');});
function partyRender(){
  const active=!!party.room;
  $('partyIdle').style.display=active?'none':'block';
  $('partyActive').style.display=active?'block':'none';
  if(active){
    $('partyCodeTxt').textContent=party.room;
    $('partyRoleTxt').textContent=party.role==='host'?'أنت المضيف (Host) 👑 — التشغيل عندك هو المرجع':'أنت ضيف متزامن 🎧 — يلحق معك على المضيف';
  }
  partySetStatus(party.ws&&party.ws.readyState===1?'متصل ومتزامن ✓':'جاري الاتصال...',party.ws&&party.ws.readyState===1?'ok':'warn');
}
function partySetStatus(txt,cls){
  $('partyStatusTxt').textContent=txt;
  const d=$('partyDot2');d.className='pdot '+(cls||'');
  $('partyDot').className='party-dot'+((party.ws&&party.ws.readyState===1)?' on':'');
}
function partyCreate(){
  toast('المشاهدة الجماعية معطّلة في هالنسخة');return;
  if(!current||!current.shareUrl){toast('⚠️ شغّل أولاً فيديو من رابط أو قناة IPTV — الملفات المحلية ما تنفع للمشاهدة الجماعية');return;}
  party.room='WP-'+Math.floor(1000+Math.random()*9000);
  party.role='host';party.seq=0;party.lastSeq=0;party.lastUrl=null;
  partyConnect();
  partyPublish({action:'join',sender:party.self});
  partyPushSync();
  partyRender();partyClose();
  toast('تم إنشاء الغرفة '+party.room+' 🎬 — انسخ الرابط وابعثه لصديقك');
  openParty();
}
function partyClose(){ $('partyModal').classList.remove('open'); }
function partyJoin(){ $('partyJoinRow').style.display='flex'; }
async function partyJoinGo(){
  toast('المشاهدة الجماعية معطّلة في هالنسخة');return;
  const code=$('partyCodeInput').value.trim();
  if(!code)return toast('اكتب رمز الغرفة');
  party.room=code.toUpperCase();
  party.role='guest';party.seq=0;party.lastSeq=0;party.lastUrl=null;party.pendingSync=null;
  partyConnect();
  partyPublish({action:'join',sender:party.self});
  partyRender();partyClose();
  // نبحث عن آخر رابط في الغرفة ليبدأ التحميل فوراً
  partyFetchLastSrc();
  toast('جارٍ الانضمام للغرفة '+party.room+'...');
  openParty();
}
function partyConnect(){
  if(party.ws){try{party.ws.onclose=null;party.ws.close();}catch(e){}party.ws=null;}
  try{
    toast('المشاهدة الجماعية معطّلة في هالنسخة');return;
    party.ws.onopen=()=>{
      partySetStatus('متصل ومتزامن ✓','ok');
      partyPublish({action:'join',sender:party.self});
      if(party.role==='host')partyPushSync();
    };
    party.ws.onmessage=e=>{
      try{const env=JSON.parse(e.data);
        if(env.event==='message'&&env.message)partyHandle(JSON.parse(env.message));
      }catch(_){}
    };
    party.ws.onclose=()=>{
      party.ws=null;
      partySetStatus('جاري إعادة الاتصال...','warn');
      setTimeout(()=>{if(party.room&&!party.ws)partyConnect();},2000);
    };
    party.ws.onerror=()=>{try{party.ws.close();}catch(_){}};
  }catch(e){
    setTimeout(()=>{if(party.room&&!party.ws)partyConnect();},3000);
  }
}
function partyPublish(data){
  data.sentAt=Date.now();
  return;  // v7.16: لا اتصال بـntfy.sh
}
async function partyFetchLastSrc(){
  try{
    return;  // v7.16: لا اتصال بـntfy.sh
    if(!r.ok)return;
    const txt=await r.text();
    for(const line of txt.trim().split('\n').reverse()){
      try{
        const env=JSON.parse(line);
        if(env.event==='message'&&env.message){
          const d=JSON.parse(env.message);
          if(d.action==='sync'&&d.url&&d.url!==party.lastUrl){party.lastUrl=d.url;partyLoadUrl(d.url,d.title||'');return;}
        }
      }catch(_){}
    }
  }catch(_){}
}
function partyHandle(data){
  if(!data||!data.action)return;
  if(data.action==='sync'){
    if(data.seq&&data.seq<party.lastSeq)return;
    if(data.seq)party.lastSeq=data.seq;
    if(party.role==='host')return; // ما نرد على بثنا
    if(data.url&&data.url!==party.lastUrl){party.lastUrl=data.url;partyLoadUrl(data.url,data.title||'');}
    party.hostBasePos=(data.pos||0)/1000;
    party.hostBaseTime=performance.now();
    party.hostPlaying=(data.state==='PLAYING');
    if($('vid').readyState<1){party.pendingSync=data;return;}
    partyApplySync();
  }else if(data.action==='emoji'){
    spawnFloatingEmoji(data.emoji||'🔥');
  }else if(data.action==='join'){
    party.peers[data.sender||'?']=Date.now();
    spawnFloatingEmoji('🎉');
  }else if(data.action==='chat'){
    toast('💬 '+(data.sender||'صديق')+': '+(data.message||''));
  }
}
function partyApplySync(){
  const vid=$('vid');
  const isLive=!isFinite(vid.duration)||vid.duration===0;
  const diff=Math.abs(vid.currentTime-party.hostBasePos);
  party.applying=true;
  try{
    if(!isLive&&(diff>1.2||vid.ended)){vid.currentTime=party.hostBasePos;vid.playbackRate=1.0;}
    if(party.hostPlaying&&vid.paused){vid.play().catch(()=>{});}
    else if(!party.hostPlaying&&!vid.paused){vid.pause();}
  }finally{party.applying=false;}
}
// ضبط الانجراف كل 350ms (بدون شبكة) — نفس خوارزمية الجوال
setInterval(()=>{
  if(!party.room||party.role!=='guest'||party.applying)return;
  const vid=$('vid');
  if(vid.readyState<2)return;
  if(!isFinite(vid.duration)||vid.duration===0)return; // بث مباشر: ما نلمس الموضع
  const expected=party.hostPlaying?party.hostBasePos+(performance.now()-party.hostBaseTime)/1000:party.hostBasePos;
  const drift=vid.currentTime-expected,abs=Math.abs(drift);
  if(abs<=0.25){if(vid.playbackRate!==1.0)vid.playbackRate=1.0;}
  else if(abs<=1.2){vid.playbackRate=drift>0?0.96:1.04;}
  else if(abs<=5){vid.currentTime=expected;vid.playbackRate=1.0;}
  else{vid.currentTime=expected;vid.playbackRate=1.0;}
},350);
// بث حالة المضيف كل 3 ثوانٍ
setInterval(()=>{
  if(party.room&&party.role==='host'&&party.ws&&party.ws.readyState===1)partyPushSync();
},3000);
// عدّاد المشاهدين
setInterval(()=>{
  if(!party.room)return;
  const el=$('partyPeersTxt');if(!el)return;
  const now=Date.now();let n=0;
  for(const k in party.peers){if(now-party.peers[k]>90000)delete party.peers[k];else if(k!==party.self)n++;}
  el.textContent=n?('المشاهدون المتصلون: '+n+' 👥'):'ما زال ما في مشاهدين — انسخ الرابط وأرسله 🍿';
},2000);
function partyPushSync(){
  if(!party.room||party.role!=='host'||!current)return;
  const vid=$('vid');
  partyPublish({action:'sync',seq:++party.seq,state:vid.paused?'PAUSED':'PLAYING',
    pos:Math.round(vid.currentTime*1000),url:current.shareUrl||'',title:current.title||''});
}
// لحظي عند تشغيل/إيقاف/تقديم
['play','pause','seeked'].forEach(ev=>$('vid').addEventListener(ev,()=>{
  if(party.room&&party.role==='host'&&party.ws&&party.ws.readyState===1)partyPushSync();
}));
// تحميل رابط الغرفة كضيف
async function partyLoadUrl(url,title){
  if(party.loadingUrl===url)return;
  party.loadingUrl=url;
  const isYt=/youtu\.?be/i.test(url);
  try{
    if(isYt){
      const d=await api('/api/resolve',{url});
      if(d.error){toast('❌ '+d.error);party.loadingUrl=null;return;}
      current={src:null,title:d.title,live:false,titleKey:'party:'+url,shareUrl:url};
      $('ptitle').textContent=d.title;resetQualitySelect();
      const vid=$('vid');detachHls();
      if(d.kind==='youtube'){attachServerHls();}
      else{vid.src='/stream?url='+encodeURIComponent(d.stream_url);}
      $('player').classList.add('open');vid.play().catch(()=>{});
    }else{
      current={src:url,title:title||'مشاهدة متزامنة',live:/\.(ts|m3u8)(\?|$)/i.test(url),titleKey:'party:'+url,shareUrl:url};
      $('ptitle').textContent=current.title;resetQualitySelect();
      const vid=$('vid');detachHls();
      if(Hls.isSupported()&&/\.m3u8/i.test(url)){hls=new Hls({maxBufferLength:30});hls.loadSource(url);hls.attachMedia(vid);}
      else{vid.src='/stream?url='+encodeURIComponent(url);}
      $('player').classList.add('open');vid.play().catch(()=>{});
    }
    // نطبّق أول تزامن بعد ما تجهز البيانات
    if(party.pendingSync){const p=party.pendingSync;party.pendingSync=null;
      $('vid').addEventListener('loadedmetadata',()=>partyApplySync(),{once:true});}
  }catch(e){party.loadingUrl=null;}
}
function sendReaction(emoji){
  spawnFloatingEmoji(emoji);
  if(party.room)partyPublish({action:'emoji',emoji:emoji,sender:party.self});
}
function spawnFloatingEmoji(emoji){
  const el=document.createElement('div');
  el.className='femoji';el.textContent=emoji;
  el.style.left=(12+Math.random()*76)+'%';
  $('emojiLayer').appendChild(el);
  setTimeout(()=>el.remove(),2400);
}
function partyChat(){
  const inp=$('partyChatInput');const msg=inp.value.trim();
  if(!msg||!party.room)return;
  partyPublish({action:'chat',message:msg,sender:party.self});
  inp.value='';
}
function partyShareUrl(){
  if(!party.room)return '';
  const u=(current&&current.shareUrl)?current.shareUrl:'';
  return PARTY_WEB+'?room='+encodeURIComponent(party.room)+'&src='+encodeURIComponent(u)+'&title='+encodeURIComponent((current&&current.title)||'مشاهدة متزامنة');
}
async function partyCopyLink(){
  const u=partyShareUrl();
  if(!u)return toast('⚠️ ما فيه رابط للمشاركة');
  const r=await api('/api/clipboard',{text:'🍿 انضم معي للمشاهدة الجماعية المتزامنة على MyPlyr!\n🔑 رمز الغرفة: '+party.room+'\n\n'+u});
  toast(r.ok?'تم نسخ رابط الدعوة 📋':'❌ فشل النسخ');
}
async function partyCopyCode(){
  const r=await api('/api/clipboard',{text:party.room});
  toast(r.ok?'تم نسخ الرمز 🔑':'❌ فشل النسخ');
}
function partyLeave(silent){
  clearInterval(party.syncTimer);party.syncTimer=null;
  if(party.ws){try{party.ws.onclose=null;party.ws.close();}catch(e){}party.ws=null;}
  party.room=null;party.role=null;party.lastSeq=0;party.pendingSync=null;party.lastUrl=null;party.loadingUrl=null;party.peers={};
  try{$('vid').playbackRate=1.0;}catch(e){}
  partyRender();
  if(!silent){partyClose();toast('غادرت الغرفة');}
}

/* ---------- روابطي ---------- */
async function playLink(){
  const url=$('linkInput').value.trim();if(!url)return;
  toast('جاري التحليل...');
  await api('/api/stop',{});
  const d=await api('/api/resolve',{url});
  if(d.error)return toast('❌ '+d.error);
  const sel=$('pq');resetQualitySelect();
  if(d.formats&&d.formats.length>=2){
    const o=document.createElement('option');o.value='';o.textContent='أفضل جودة';sel.appendChild(o);
    d.formats.forEach(f=>{const op=document.createElement('option');op.value=f.height;op.textContent=f.label;sel.appendChild(op);});
    sel.onchange=async()=>{const t=$('vid').currentTime;await changeQuality(url,sel.value,t);};
    sel.style.display='';
  }
  const key='link:'+url;
  current={src:null,title:d.title,titleKey:key,resumePos:(d.resume_pos>3?d.resume_pos-3:0),shareUrl:d.kind==='youtube'?url:(d.stream_url||url)};
  $('ptitle').textContent=d.title;
  _updateStremioPlayerChrome();
  updateMediaBadge();
  const vid=$('vid');detachHls();
  if(d.kind==='youtube'){
    attachServerHls();
  }else{
    vid.src='/stream?url='+encodeURIComponent(d.stream_url);
  }
  $('player').classList.add('open');vid.play().catch(()=>{});
  if(window.MyPlyrStremioSubtitles && typeof window.MyPlyrStremioSubtitles.onVideoLoaded==='function' && window.MyPlyrStremioHost){
    try{window.MyPlyrStremioSubtitles.onVideoLoaded(window.MyPlyrStremioHost.getCurrentPlayback());}catch(e){}
  }
  clearInterval(saveTimer);
  vid.addEventListener('loadedmetadata',()=>{if(current&&current.resumePos>0&&isFinite(vid.duration)&&!String(current.src||'').startsWith('/remux')){vid.currentTime=current.resumePos;current.resumePos=0;}updateMediaBadge();},{once:true});
  saveTimer=setInterval(async()=>{
    if(vid.duration&&isFinite(vid.duration)&&vid.duration>0){
      await api('/api/save',{url:key,title:d.title,pos:vid.currentTime,dur:vid.duration});
      if(typeof persistStremioProgress==='function')persistStremioProgress(false);
      if(typeof checkStremioBingeNext==='function')checkStremioBingeNext(false);
    }},5000);
}
async function attachServerHls(){
  const vid=$('vid');
  hls=new Hls({});hls.loadSource('/hls/index.m3u8');hls.attachMedia(vid);
  hls.on(Hls.Events.MANIFEST_PARSED,()=>{} );
  hls.on(Hls.Events.ERROR,(e,data)=>{if(data.fatal){toast('بانتظار تجهيز البث...');setTimeout(()=>{if(hls)hls.loadSource('/hls/index.m3u8');},2500);}});
}
async function changeQuality(url,height){
  toast('جاري تبديل الجودة...');
  await api('/api/stop',{});
  const d=await api('/api/resolve',{url,height});
  if(d.error)return toast('❌ '+d.error);
  if(current)current.shareUrl=d.kind==='youtube'?url:(d.stream_url||url);
  const t=$('vid').currentTime;
  if(d.kind==='youtube'){detachHls();attachServerHls();}
  else{$('vid').src='/stream?url='+encodeURIComponent(d.stream_url);}
  setTimeout(()=>{try{$('vid').currentTime=t;}catch(e){}},1200);
}
async function downloadLink(){
  const url=$('linkInput').value.trim();if(!url)return;
  toast('جاري تجهيز التحميل...');
  const d=await api('/api/resolve',{url});
  if(d.error)return toast('❌ '+d.error);
  let streamUrl=d.stream_url,audio='';
  if(d.kind==='youtube'){
    // قائمة الدقات للاختيار
    const f=await api('/api/download_formats',{url});
    if(f.error)return toast('❌ '+f.error);
    if(!f.ffmpeg){toast('⚠️ ما في ffmpeg — بيتم تحميل صيغة مدمجة فقط');}
    pickQuality(f.heights||[],h=>startDownload(url,d.title,h,f));
    return;
  }
  startDownloadRaw(streamUrl,audio,d.title);
}
function pickQuality(heights,cb){
  const ov=document.createElement('div');
  ov.style.cssText='position:fixed;inset:0;background:#000b;z-index:200;display:flex;align-items:center;justify-content:center';
  const box=document.createElement('div');
  box.style.cssText='background:#141B2D;border:1px solid #2a3552;border-radius:16px;padding:20px;min-width:280px;color:#fff';
  box.innerHTML='<div style="font-weight:700;margin-bottom:12px">اختر الجودة للتحميل ⬇️</div>';
  const row=document.createElement('div');row.style.cssText='display:flex;flex-wrap:wrap;gap:8px';
  (heights.length?heights:[0]).forEach(h=>{
    const b=document.createElement('button');b.className='btn ghost';
    b.style.padding='8px 14px';b.textContent=h?h+'p':'افضل متاح';
    b.onclick=()=>{document.body.removeChild(ov);cb(h);};row.appendChild(b);
  });
  box.appendChild(row);
  const cancel=document.createElement('button');cancel.className='btn ghost';cancel.style.marginTop='12px';cancel.textContent='إلغاء';
  cancel.onclick=()=>document.body.removeChild(ov);box.appendChild(cancel);
  ov.appendChild(box);document.body.appendChild(ov);
}
async function startDownload(url,title,height,f){
  // المحرك السريع (yt-dlp) يتكفل بالتحميل والدمج — ما منحتاج روابط مباشرة
  await startDownloadRaw('','',title,height||0,url);
}
async function startDownloadRaw(streamUrl,audio,name,height,origUrl){
  await api('/api/download',{url:streamUrl||origUrl,ytdlp_url:origUrl||'',audio_url:'',name:name,height:height||0});
  toast('بدأ التحميل ⬇️ — بتشوف التقدم بتبويب التحميلات حتى لو غيرت تبويب');
  pollDl();
}
async function resumeHistoryItem(it){
  const u = String(it.url || it.raw || '').trim();
  const pos = (it.pos !== undefined && it.pos > 0) ? it.pos : 0;
  toast('جاري المتابعة ▶...');

  // 0. محتوى Stremio
  if(u.startsWith('stremio:')){
    const parts = u.split(':');
    const stType = (parts[1] === 'series' || parts[1] === 'movie') ? parts[1] : (parts.length >= 4 ? 'series' : 'movie');
    const stId = (parts[1] === 'series' || parts[1] === 'movie') ? (parts[2] || '') : (parts[1] || '');
    if(stId && window.MyPlyrStremioUI){
      switchToTab('stremio');
      if(typeof window.MyPlyrStremioUI.openDetails === 'function'){
        window.MyPlyrStremioUI.openDetails(stType, stId, {name: it.title || stId});
      }
      return;
    }
  }

  // 1. فيلم IPTV
  if(u.startsWith('iptv:vod:')){
    const id = u.replace('iptv:vod:', '');
    const d = await api('/api/xtream', {play: {type: 'vod', id: id}});
    if(d.error) return toast('❌ ' + d.error);
    return startStream(d.url, it.title, {titleKey: u, key: u, resumePos: pos, orig: d.orig, ptsOffset: d.pts_offset, mediaBasePts: d.media_base_pts});
  }

  // 2. حلقة مسلسل IPTV
  if(u.startsWith('iptv:ep:')){
    const id = u.replace('iptv:ep:', '');
    const d = await api('/api/xtream', {play: {type: 'series', id: id}});
    if(d.error) return toast('❌ ' + d.error);
    return startStream(d.url, it.title, {titleKey: u, key: u, resumePos: pos, orig: d.orig, ptsOffset: d.pts_offset, mediaBasePts: d.media_base_pts});
  }

  // 3. مسار تحويل مؤقت قديم
  if(u.startsWith('/remotehls/') || u.startsWith('/stream') || u.startsWith('/prep') || u.startsWith('/remux')){
    const k = it.key || '';
    if(k.startsWith('iptv:vod:') || k.startsWith('iptv:ep:')){
      return resumeHistoryItem(Object.assign({}, it, {url: k}));
    }
    toast('⚠️ مسار بث مؤقت قديم — يرجى فتح المادة من تبويبها لمتابعتها');
    return;
  }

  // 4. ملف محلي أو حلقة منزلة
  if(u.startsWith('/file?') || u.startsWith('/episode?') || u.startsWith('/local?') || /^[A-Za-z]:[\\/]/.test(u) || u.startsWith('file://')){
    return startStream(u, it.title, {resumePos: pos});
  }

  // 5. رابط خارجي (يوتيوب، روابط مباشرة)
  $('linkInput').value = it.raw || it.url;
  playLink();
}

async function loadHistory(){
  const d=await api('/api/history');
  const el=$('history');el.innerHTML='';
  if(!d.items.length){el.innerHTML='<div class="empty">ما فيه شي بعد — الصق رابط فوق وشغّله 👆</div>';return;}
  for(const it of d.items){
    const div=document.createElement('div');div.className='row-item';
    const isWatched = it.watched || (it.pct >= 90);
    const badge = isWatched ? '<span style="color:var(--ok);font-size:11px;margin-inline-start:6px">✓ شوهد</span>' : '';
    const pct=it.pct?`<div class="pbar"><div style="width:${Math.min(it.pct,100)}%"></div></div>`:'';
    div.innerHTML=`<div class="t">${escapeHtml(it.title)}${badge}<div style="font-size:11px;color:var(--dim);margin-top:3px">توقف عند ${fmtTime(it.pos)} ${it.pct?'• '+Math.floor(it.pct)+'%':''}</div>${pct}</div>
      <span class="meta">${fmtTime(it.dur)}</span><button class="btn ghost pl-hist-add" style="padding:5px 10px;font-size:11px" title="إضافة لقائمة التشغيل">+ قائمة</button><button class="btn ghost" style="padding:5px 12px;font-size:11px">▶ متابعة</button><span class="x">✕</span>`;
    div.querySelector('.t').onclick=()=>{resumeHistoryItem(it);};
    div.querySelector('.pl-hist-add').onclick=e=>{
      e.stopPropagation();
      if(it.url && it.url.startsWith('iptv:vod:')){
        addToPlaylist({title: it.title, id: it.url.replace('iptv:vod:', ''), type: 'vod'});
      } else if(it.url && it.url.startsWith('iptv:ep:')){
        addToPlaylist({title: it.title, id: it.url.replace('iptv:ep:', ''), type: 'series'});
      } else {
        addToPlaylist({title:it.title,url:it.raw||it.url,type:'link'});
      }
    };
    div.querySelector('button.btn:not(.pl-hist-add)').onclick=()=>{resumeHistoryItem(it);};
    div.querySelector('.x').onclick=async e=>{e.stopPropagation();await api('/api/delete',{url:it.url});loadHistory();};
    el.appendChild(div);
  }
  checkSuggestion();
}

/* ---------- downloads ---------- */
let dlPoll=null;
async function pollDl(){
  const d=await api('/api/downloads_status',{});
  // شارة عدد التحميلات النشطة على التبويب (تشتغل بأي تبويب)
  const active=d.items.filter(j=>j.status==='running'||j.status==='paused').length;
  const badge=$('dlBadge');
  if(badge){badge.style.display=active?'inline-block':'none';badge.textContent=active;}
  if(curTab!=='downloads')return;
  const el=$('dlRows');el.innerHTML='';
  if(d.warning){const warning=document.createElement('p');warning.setAttribute('role','alert');warning.style.color='#ffb86b';warning.textContent=d.warning;el.appendChild(warning);}
  $('dlEmpty').style.display=d.items.length?'none':'block';
  for(const j of d.items){
    const div=document.createElement('div');div.className='row-item';
    const stTxt=j.status==='done'?'✅ اكتمل':j.status==='running'?'⏳ جاري':j.status==='paused'?'⏸️ متوقف':'❌ خطأ';
    const safeThumbName = encodeURIComponent(j.name.replace(/\.[^/.]+$/, "")) + ".jpg";
    const thumbHtml = j.status === 'done' ?
      `<img src="/thumbs/${safeThumbName}" style="width:56px;height:38px;object-fit:cover;border-radius:6px;background:var(--card2);flex-shrink:0" onerror="this.style.visibility='hidden'">` : '';
    div.innerHTML=`${thumbHtml}<div class="t">${escapeHtml(j.name)}${j.height?` <span style="color:var(--accent);font-size:10px">${j.height}p</span>`:''}${j.status==='done'?`<div style="font-size:11px;color:var(--ok)">محفوظ في Downloads\\MyPlyrDesktop</div>`:''}
      <div class="pbar"><div style="width:${j.pct}%"></div></div></div>
      <span class="meta">${stTxt} ${j.speed?`<span style="color:var(--accent)">${j.speed}</span> `:''}${j.total?(j.done/1048576).toFixed(1)+'/'+(j.total/1048576).toFixed(1)+'MB':''}</span>`;
    const acts=document.createElement('div');acts.style.display='flex';acts.style.gap='6px';
    const mk=(txt,fn)=>{const b=document.createElement('button');b.className='btn ghost';b.style.padding='5px 10px';b.style.fontSize='11px';b.textContent=txt;b.onclick=fn;acts.appendChild(b);};
    if(j.status==='running')mk('إيقاف',()=>api('/api/dl_action',{id:j.id,act:'pause'}).then(pollDl));
    if(j.status==='paused'||j.status==='error')mk('استكمال',()=>api('/api/dl_action',{id:j.id,act:'resume'}).then(pollDl));
    if(j.status!=='done'&&j.status!=='') mk('إلغاء',()=>api('/api/dl_action',{id:j.id,act:'cancel'}).then(pollDl));
    if(j.status==='done'){
      mk('+ قائمة',()=>addToPlaylist({title:j.name,url:'/file?job='+encodeURIComponent(j.id),type:'file'}));
      mk('▶ تشغيل',()=>startStream('/file?job='+encodeURIComponent(j.id),j.name,{series:j.series||'',ep:j.ep||'',filename:j.name||''}));
      mk('📂 المجلد',()=>api('/api/open_folder',{job:j.id}));
    }
    if(j.error){const detail=document.createElement('p');detail.style.cssText='color:#ffb86b;font-size:12px;max-width:320px;overflow-wrap:anywhere';detail.textContent=j.error;div.appendChild(detail);}
    if(j.stopping){acts.querySelectorAll('button').forEach(button=>button.disabled=true);}
    div.appendChild(acts);el.appendChild(div);
  }
}
setInterval(pollDl,1500);

/* ---------- snapshots ---------- */
async function takeSnapshot(){
  const vid = $('vid');
  if(!vid || vid.readyState < 2){
    toast('⚠️ الفيديو غير جاهز للقطة شاشة');
    return;
  }
  try {
    const canvas = document.createElement('canvas');
    canvas.width = vid.videoWidth || 640;
    canvas.height = vid.videoHeight || 360;
    const ctx = canvas.getContext('2d');
    ctx.drawImage(vid, 0, 0, canvas.width, canvas.height);
    const dataUrl = canvas.toDataURL('image/png');
    toast('📸 جاري حفظ اللقطة...');
    const title = (current && current.title) ? current.title : 'snapshot';
    const r = await api('/api/save_snapshot', {image: dataUrl, title: title});
    if(r.ok){
      toast('📸 تم حفظ اللقطة: ' + (r.name || r.path));
    } else {
      toast('❌ فشل حفظ اللقطة: ' + (r.error || 'خطأ'));
    }
  } catch(e){
    console.error(e);
    toast('المصدر يمنع اللقطات (CORS) ⚠️');
  }
}

/* ---------- speed & volume ---------- */
function setSpeed(val){
  const v = Math.round(parseFloat(val) * 100) / 100;
  const vid = $('vid');
  if(vid){
    vid.preservesPitch = true;
    if('webkitPreservesPitch' in vid) vid.webkitPreservesPitch = true;
    if('mozPreservesPitch' in vid) vid.mozPreservesPitch = true;
    vid.playbackRate = v;
  }
  const sld = $('speedSlider');
  if(sld) sld.value = v;
  const txt = $('speedTxt');
  if(txt) txt.textContent = v + 'x';
}

function changeSpeedStep(delta){
  const vid = $('vid');
  let cur = (vid && vid.playbackRate) ? vid.playbackRate : 1.0;
  cur = Math.round((cur + delta) * 100) / 100;
  if(cur < 0.25) cur = 0.25;
  if(cur > 4.0) cur = 4.0;
  setSpeed(cur);
  toast('السرعة: ' + cur + 'x ⏱️');
}

function toggleMute(){
  const vid = $('vid');
  if(!vid) return;
  vid.muted = !vid.muted;
  const btn = $('volBtn');
  if(btn) btn.textContent = vid.muted ? '🔇' : '🔊';
  toast(vid.muted ? 'كتم الصوت 🔇' : 'تشغيل الصوت 🔊');
}

/* ---------- mini-player ---------- */
function openMiniPlayer(){
  const vid = $('vid');
  const pos = vid ? (vid.currentTime || 0) : 0;
  const isPaused = vid ? vid.paused : false;
  if(vid) vid.pause();
  const src = (current && current.src) ? current.src : '';
  const title = (current && current.title) ? current.title : '';
  const live = (current && current.live) ? '1' : '0';
  const url = `/?mini=1&pos=${encodeURIComponent(pos)}&paused=${isPaused?'1':'0'}&live=${live}&src=${encodeURIComponent(src)}&title=${encodeURIComponent(title)}`;
  window.open(url, 'myplyr-mini', 'width=480,height=300,toolbar=no,menubar=no,status=no');
  toast('تم فتح المشغل المصغر ⧉');
}

/* ---------- picture-in-picture (PiP) ---------- */
async function togglePiP(){
  const vid = $('vid');
  if(!vid) return;
  try {
    if(document.pictureInPictureElement){
      await document.exitPictureInPicture();
      toast('تم إغلاق نافذة صورة داخل صورة 🖼️');
    } else if(vid.requestPictureInPicture){
      await vid.requestPictureInPicture();
      toast('تم تفعيل صورة داخل صورة (PiP) 🖼️');
    } else {
      toast('خاصية صورة داخل صورة غير مدعومة');
    }
  } catch(err){
    console.warn('PiP error:', err);
    toast('تعذر تشغيل صورة داخل صورة');
  }
}

function closeMiniToParent(){
  const vid = $('vid');
  if(window.opener){
    window.opener.postMessage({action:'mini:close', pos: vid ? vid.currentTime : 0, paused: vid ? vid.paused : false}, '*');
  }
  window.close();
}

window.addEventListener('message', e => {
  if(e.data && e.data.action === 'mini:close'){
    const vid = $('vid');
    if(vid && e.data.pos !== undefined){
      vid.currentTime = e.data.pos;
      if(!e.data.paused) vid.play().catch(()=>{});
    }
    $('player').classList.add('open');
    toast('تمت العودة من المشغل المصغر ◀');
  }
});

/* ---------- audio boost (Web Audio) ---------- */
let audioCtx = null, audioSource = null, gainNode = null, bassFilter = null, dialogueFilter = null, compressorNode = null;
let boostSettings = {enabled: false, mode: 'boost', gain: 2.0, bass: 0};
try {
  const saved = JSON.parse(localStorage.getItem('myplyr_audio_boost') || '{}');
  if(saved) boostSettings = {...boostSettings, ...saved};
} catch(e){}

function initAudioContext(){
  if(audioCtx) return;
  try {
    const AudioContext = window.AudioContext || window.webkitAudioContext;
    if(!AudioContext) return;
    audioCtx = new AudioContext();
    const vid = $('vid');
    audioSource = audioCtx.createMediaElementSource(vid);

    bassFilter = audioCtx.createBiquadFilter();
    bassFilter.type = 'lowshelf';
    bassFilter.frequency.value = 150;

    dialogueFilter = audioCtx.createBiquadFilter();
    dialogueFilter.type = 'peaking';
    dialogueFilter.frequency.value = 2200;
    dialogueFilter.Q.value = 1.2;
    dialogueFilter.gain.value = 0;

    compressorNode = audioCtx.createDynamicsCompressor();
    compressorNode.threshold.value = -24;
    compressorNode.knee.value = 30;
    compressorNode.ratio.value = 12;
    compressorNode.attack.value = 0.003;
    compressorNode.release.value = 0.25;

    gainNode = audioCtx.createGain();

    audioSource.connect(bassFilter);
    bassFilter.connect(dialogueFilter);
    dialogueFilter.connect(compressorNode);
    compressorNode.connect(gainNode);
    gainNode.connect(audioCtx.destination);
    applyBoost();
  } catch(e) {
    console.warn('Web Audio error:', e);
  }
}

function applyBoost(){
  if(audioCtx && audioCtx.state === 'suspended'){
    audioCtx.resume().catch(()=>{});
  }
  if(!gainNode || !bassFilter) return;

  const dot = $('boostDot');
  if(dot) dot.style.opacity = boostSettings.enabled ? '1' : '0';

  if(!boostSettings.enabled){
    gainNode.gain.value = 1.0;
    bassFilter.gain.value = 0;
    if(dialogueFilter) dialogueFilter.gain.value = 0;
    if(compressorNode) compressorNode.ratio.value = 1;
    return;
  }

  const mode = boostSettings.mode || 'boost';
  if(mode === 'dialogue'){
    if(dialogueFilter) dialogueFilter.gain.value = 8.0;
    bassFilter.gain.value = -3.0;
    gainNode.gain.value = Math.max(1.2, parseFloat(boostSettings.gain) || 1.6);
    if(compressorNode){ compressorNode.threshold.value = -20; compressorNode.ratio.value = 6; }
  } else if(mode === 'night'){
    if(dialogueFilter) dialogueFilter.gain.value = 4.0;
    bassFilter.gain.value = -8.0;
    gainNode.gain.value = 1.4;
    if(compressorNode){ compressorNode.threshold.value = -28; compressorNode.ratio.value = 14; }
  } else {
    // Standard +200% / custom gain
    if(dialogueFilter) dialogueFilter.gain.value = 0;
    bassFilter.gain.value = parseFloat(boostSettings.bass) || 0;
    gainNode.gain.value = parseFloat(boostSettings.gain) || 2.0;
    if(compressorNode){ compressorNode.threshold.value = -14; compressorNode.ratio.value = 4; }
  }
}

function updateBoostUI(){
  const toggle = $('boostToggle');
  if(toggle) toggle.checked = !!boostSettings.enabled;
  const dot = $('boostDot');
  if(dot) dot.style.opacity = boostSettings.enabled ? '1' : '0';

  const g = $('boostGain');
  if(g) g.value = boostSettings.gain || 2.0;
  const gv = $('boostGainVal');
  if(gv){
    const pct = Math.round(((parseFloat(boostSettings.gain) || 1.0) - 1.0) * 100);
    gv.textContent = (parseFloat(boostSettings.gain) || 1.0).toFixed(1) + 'x (+' + pct + '%)';
  }

  const b = $('boostBass');
  if(b) b.value = boostSettings.bass || 0;
  const bv = $('boostBassVal');
  if(bv) bv.textContent = (boostSettings.bass || 0) + ' dB';

  const mode = boostSettings.mode || 'boost';
  ['boost', 'dialogue', 'night'].forEach(m => {
    const btn = $('mode' + m.charAt(0).toUpperCase() + m.slice(1) + 'Btn');
    if(btn){
      if(m === mode){
        btn.classList.add('active');
        btn.style.background = 'rgba(255,109,46,.25)';
        btn.style.borderColor = 'var(--accent)';
        btn.style.color = '#fff';
      } else {
        btn.classList.remove('active');
        btn.style.background = '';
        btn.style.borderColor = 'var(--border)';
        btn.style.color = 'var(--dim)';
      }
    }
  });
}

function toggleAudioBoostPanel(){
  const p = $('audioBoostPanel');
  if(!p) return;
  const show = p.style.display === 'none' || !p.style.display;
  p.style.display = show ? 'block' : 'none';
  if(show){
    updateBoostUI();
  }
}

function setBoostMode(mode){
  initAudioContext();
  boostSettings.mode = mode;
  boostSettings.enabled = true;
  if(mode === 'boost' && (!boostSettings.gain || boostSettings.gain < 1.5)){
    boostSettings.gain = 2.0;
  }
  localStorage.setItem('myplyr_audio_boost', JSON.stringify(boostSettings));
  applyBoost();
  updateBoostUI();
  const names = {'boost': 'تضخيم +200% 🔊', 'dialogue': 'توضيح الحوار 🗣️', 'night': 'الوضع الليلي 🌙'};
  toast('نمط الصوت: ' + (names[mode] || mode));
}

function toggleBoost(on){
  initAudioContext();
  boostSettings.enabled = on;
  if(on && (!boostSettings.gain || boostSettings.gain < 1.2)){
    boostSettings.gain = 2.0;
  }
  localStorage.setItem('myplyr_audio_boost', JSON.stringify(boostSettings));
  applyBoost();
  updateBoostUI();
  toast(on ? 'تم تفعيل تعزيز الصوت 🎚️' : 'تم إيقاف تعزيز الصوت');
}

function toggleBoostQuick(){
  initAudioContext();
  boostSettings.enabled = !boostSettings.enabled;
  if(boostSettings.enabled && (!boostSettings.gain || boostSettings.gain < 1.2)){
    boostSettings.gain = 2.0;
  }
  localStorage.setItem('myplyr_audio_boost', JSON.stringify(boostSettings));
  applyBoost();
  updateBoostUI();
  const modeNames = {'boost': 'تضخيم +200% 🔊', 'dialogue': 'توضيح الحوار 🗣️', 'night': 'الوضع الليلي 🌙'};
  const curName = modeNames[boostSettings.mode || 'boost'];
  toast(boostSettings.enabled ? `تم تفعيل تعزيز الصوت (${curName})` : 'تم إيقاف تعزيز الصوت');
}

function updateBoost(){
  initAudioContext();
  boostSettings.gain = parseFloat($('boostGain').value) || 1.0;
  boostSettings.bass = parseFloat($('boostBass').value) || 0;
  localStorage.setItem('myplyr_audio_boost', JSON.stringify(boostSettings));
  applyBoost();
  updateBoostUI();
}

/* ---------- shortcuts modal ---------- */
function toggleShortcutsModal(){
  const m = $('shortcutsModal');
  if(m) m.classList.toggle('open');
}

/* ---------- playlist & autoplay ---------- */
let playlist = [];
let curPlayIndex = -1;
let autoplay = localStorage.getItem('myplyr_autoplay') !== 'false';

async function loadPlaylist(){
  try {
    const d = await api('/api/playlist_get', {});
    playlist = (d && d.items) ? d.items : [];
    const chk = $('autoplayToggle');
    if(chk) chk.checked = autoplay;
    renderPlaylist();
  } catch(e){}
}

async function savePlaylist(){
  await api('/api/playlist_set', {items: playlist});
  renderPlaylist();
}

function setAutoplay(on){
  autoplay = on;
  localStorage.setItem('myplyr_autoplay', on ? 'true' : 'false');
  toast(on ? 'تشغيل تلقائي مفعّل ✅' : 'تشغيل تلقائي متوقف');
}

function togglePlaylistPanel(){
  const p = $('playlistPanel');
  if(!p) return;
  p.classList.toggle('open');
}

function addToPlaylist(item){
  playlist.push(item);
  savePlaylist();
  toast('📚 أُضيف للقائمة: ' + item.title);
}

function renderPlaylist(){
  const cnt = $('plCount');
  if(cnt) cnt.textContent = playlist.length;
  const box = $('playlistItems');
  if(!box) return;
  box.innerHTML = '';
  if(!playlist.length){
    box.innerHTML = '<div class="empty">القائمة فارغة — أضف عناصر بزر (+ قائمة)</div>';
    $('playlistProgress').style.display = 'none';
    return;
  }
  if(curPlayIndex >= 0 && curPlayIndex < playlist.length){
    $('playlistProgress').style.display = 'block';
    $('plProgText').textContent = `${curPlayIndex + 1} / ${playlist.length}`;
    $('plProgBar').style.width = `${((curPlayIndex + 1) / playlist.length) * 100}%`;
  } else {
    $('playlistProgress').style.display = 'none';
  }
  playlist.forEach((it, idx) => {
    const d = document.createElement('div');
    d.className = 'pl-item' + (idx === curPlayIndex ? ' active' : '');
    d.innerHTML = `
      <span style="color:var(--dim);font-weight:700;width:20px;text-align:center">${idx+1}</span>
      <span class="pl-title" title="${escapeHtml(it.title)}">${escapeHtml(it.title)}</span>
      <button class="pl-btn" title="لأعلى" onclick="event.stopPropagation();movePlaylistItem(${idx},-1)">▲</button>
      <button class="pl-btn" title="لأسفل" onclick="event.stopPropagation();movePlaylistItem(${idx},1)">▼</button>
      <button class="pl-btn" style="color:var(--err)" title="حذف" onclick="event.stopPropagation();removePlaylistItem(${idx})">✕</button>
    `;
    d.onclick = () => playPlaylistItem(idx);
    box.appendChild(d);
  });
}

function movePlaylistItem(idx, dir){
  const target = idx + dir;
  if(target < 0 || target >= playlist.length) return;
  const temp = playlist[idx];
  playlist[idx] = playlist[target];
  playlist[target] = temp;
  if(curPlayIndex === idx) curPlayIndex = target;
  else if(curPlayIndex === target) curPlayIndex = idx;
  savePlaylist();
}

function removePlaylistItem(idx){
  playlist.splice(idx, 1);
  if(curPlayIndex === idx) curPlayIndex = -1;
  else if(curPlayIndex > idx) curPlayIndex--;
  savePlaylist();
}

function clearPlaylist(){
  if(!confirm('هل تريد إفراغ قائمة التشغيل بالكامل؟')) return;
  playlist = [];
  curPlayIndex = -1;
  savePlaylist();
  toast('تم إفراغ القائمة 🗑️');
}

function shufflePlaylist(){
  if(playlist.length <= 1) return;
  for(let i = playlist.length - 1; i > 0; i--){
    const j = Math.floor(Math.random() * (i + 1));
    [playlist[i], playlist[j]] = [playlist[j], playlist[i]];
  }
  curPlayIndex = -1;
  savePlaylist();
  toast('تم خلط القائمة 🔀');
}

function playAllPlaylist(){
  if(!playlist.length) return toast('القائمة فارغة ⚠️');
  playPlaylistItem(0);
}

async function playPlaylistItem(idx){
  if(idx < 0 || idx >= playlist.length) return;
  curPlayIndex = idx;
  renderPlaylist();
  const it = playlist[idx];
  toast(`تشغيل (${idx+1}/${playlist.length}): ${it.title} ▶`);
  if(it.type === 'file'){
    startStream(it.url, it.title);
  } else if(it.type === 'fav'){
    openItem(it.kind, {id: it.id, name: it.title, cover: it.cover});
  } else if(it.type === 'series'){
    const d = await api('/api/xtream', {play: {type: 'series', id: it.id, ext: it.ext || 'mp4'}});
    if(d.error) return toast('❌ ' + d.error);
    startStream(d.url, it.title, {
      titleKey: 'iptv:ep:' + it.id,
      key: 'iptv:ep:' + it.id,
      resumePos: d.pos || 0,
      series: it.series,
      season: it.season || '',
      ep: it.ep,
      orig: d.orig,
      ptsOffset: d.pts_offset,
      mediaBasePts: d.media_base_pts
    });
  } else {
    $('linkInput').value = it.url;
    playLink();
  }
}

/* ---------- clean downloads ---------- */
async function cleanDownloads(mode){
  const msg = mode === 'incomplete' ? 'هل تريد حذف جميع التحميلات غير المكتملة والمؤقتة (.part, .tmp)؟' : 'هل تريد فحص وحذف الملفات المكررة (نفس المحتوى والحجم)؟';
  if(!confirm(msg)) return;
  toast('جاري الفحص والتنظيف...');
  const r = await api('/api/clean_downloads', {mode});
  if(r.ok){
    const mb = (r.freed / 1048576).toFixed(1);
    toast(`تم حذف ${r.count} ملف(ات) وتوفير ${mb} MB 🧹`);
    pollDl();
  } else {
    toast('❌ فشل التنظيف: ' + (r.error || 'خطأ'));
  }
}

/* ---------- init & shortcuts ---------- */
window.addEventListener('keydown', e => {
  const isInput = ['INPUT', 'TEXTAREA', 'SELECT'].includes(document.activeElement.tagName);
  if(e.key === '?' || (e.key === '/' && e.shiftKey)){
    if(!isInput){
      e.preventDefault();
      toggleShortcutsModal();
      return;
    }
  }

  const playerOpen = $('player').classList.contains('open');
  const vid = $('vid');

  if(playerOpen && !isInput){
    // ArrowUp / ArrowDown: Volume ±5%
    if(e.key === 'ArrowUp'){
      e.preventDefault(); e.stopPropagation();
      vid.muted = false;
      vid.volume = Math.min(1.0, Math.round((vid.volume + 0.05) * 100) / 100);
      toast('مستوى الصوت: ' + Math.round(vid.volume * 100) + '% 🔊');
      return;
    }
    if(e.key === 'ArrowDown'){
      e.preventDefault(); e.stopPropagation();
      vid.volume = Math.max(0.0, Math.round((vid.volume - 0.05) * 100) / 100);
      if(vid.volume === 0) vid.muted = true;
      toast('مستوى الصوت: ' + Math.round(vid.volume * 100) + '% 🔉');
      return;
    }

    // A: cycle aspect ratio
    if(e.key === 'a' || e.key === 'A'){
      e.preventDefault(); e.stopPropagation();
      cycleAspectRatio();
      return;
    }

    // B: toggle audio tracks menu
    if(e.key === 'b' || e.key === 'B'){
      e.preventDefault(); e.stopPropagation();
      toggleAudioMenu();
      return;
    }

    // Space or K: Play/Pause
    if(e.key === ' ' || e.key === 'k' || e.key === 'K'){
      e.preventDefault(); e.stopPropagation();
      if(vid.paused){ vid.play(); toast('تشغيل ▶'); }
      else { vid.pause(); toast('إيقاف مؤقت ⏸️'); }
      return;
    }

    // Arrow Right / Left: 10s (Shift: 30s)
    if(e.key === 'ArrowRight' || e.key === 'ArrowLeft'){
      e.preventDefault(); e.stopPropagation();
      if(vid.readyState > 0 && isFinite(vid.duration) && !current?.live){
        const step = e.shiftKey ? 30 : 10;
        const dir = e.key === 'ArrowRight' ? step : -step;
        vid.currentTime = Math.min(Math.max(0, vid.currentTime + dir), Math.max(0, vid.duration - 0.5));
        toast((dir > 0 ? `+${step}` : `-${step}`) + ' ثوانٍ ⏩');
      }
      return;
    }

    // J / L: -3s / +3s
    if(e.key === 'j' || e.key === 'J'){
      e.preventDefault(); e.stopPropagation();
      if(vid.readyState > 0 && isFinite(vid.duration) && !current?.live){
        vid.currentTime = Math.max(0, vid.currentTime - 3);
        toast('-3 ثوانٍ ⏪');
      }
      return;
    }
    if(e.key === 'l' || e.key === 'L'){
      e.preventDefault(); e.stopPropagation();
      if(vid.readyState > 0 && isFinite(vid.duration) && !current?.live){
        vid.currentTime = Math.min(vid.duration - 0.5, vid.currentTime + 3);
        toast('+3 ثوانٍ ⏩');
      }
      return;
    }

    // Comma / Period: previous / next frame (0.1s)
    if(e.key === ','){
      e.preventDefault(); e.stopPropagation();
      if(vid.readyState > 0 && isFinite(vid.duration) && !current?.live){
        vid.currentTime = Math.max(0, vid.currentTime - 0.1);
        toast('إطار سابق (-0.1s) ⏮️');
      }
      return;
    }
    if(e.key === '.'){
      e.preventDefault(); e.stopPropagation();
      if(vid.readyState > 0 && isFinite(vid.duration) && !current?.live){
        vid.currentTime = Math.min(vid.duration - 0.1, vid.currentTime + 0.1);
        toast('إطار تالٍ (+0.1s) ⏭️');
      }
      return;
    }

    // 0 - 9: jump to percentage
    if(e.key >= '0' && e.key <= '9'){
      e.preventDefault(); e.stopPropagation();
      if(vid.readyState > 0 && isFinite(vid.duration) && !current?.live){
        const pct = parseInt(e.key) * 10;
        vid.currentTime = (pct / 100) * vid.duration;
        toast(`انتقال: ${pct}%`);
      }
      return;
    }

    // Playback speed shortcuts: [ (decrease), ] (increase), \ (reset 1.0x)
    if(e.key === '[' || e.code === 'BracketLeft'){
      e.preventDefault(); e.stopPropagation();
      changeSpeedStep(-0.25);
      return;
    }
    if(e.key === ']' || e.code === 'BracketRight'){
      e.preventDefault(); e.stopPropagation();
      changeSpeedStep(0.25);
      return;
    }
    if(e.key === '\\' || e.code === 'Backslash'){
      e.preventDefault(); e.stopPropagation();
      setSpeed(1.0);
      toast('إعادة ضبط السرعة: 1.0x ⏱️');
      return;
    }

    // + / =: speed +0.25
    if(e.key === '+' || e.key === '=' || e.code === 'NumpadAdd'){
      e.preventDefault(); e.stopPropagation();
      changeSpeedStep(0.25);
      return;
    }

    // - / _: speed -0.25
    if(e.key === '-' || e.key === '_' || e.code === 'NumpadSubtract'){
      e.preventDefault(); e.stopPropagation();
      changeSpeedStep(-0.25);
      return;
    }

    // P: Picture-in-Picture
    if(e.key === 'p' || e.key === 'P'){
      e.preventDefault(); e.stopPropagation();
      togglePiP();
      return;
    }

    // V: Audio Boost toggle (+200% / Dialogue Enhancer / Night mode)
    if(e.key === 'v' || e.key === 'V'){
      e.preventDefault(); e.stopPropagation();
      toggleBoostQuick();
      return;
    }

    // S: snapshot
    if(e.key === 's' || e.key === 'S'){
      e.preventDefault(); e.stopPropagation();
      takeSnapshot();
      return;
    }

    // C: toggle series episodes modal if available
    if(e.key === 'c' || e.key === 'C'){
      e.preventDefault(); e.stopPropagation();
      if($('modal').classList.contains('open')){
        closeModal();
        toast('إغلاق قائمة الحلقات');
      } else if(current && current.series){
        toast('فتح قائمة الحلقات 📺');
        api('/api/xtream', {list: 'series'}).then(d => {
          const s = (d.items || []).find(x => x.name === current.series);
          if(s) openSeries(s);
          else toast('قائمة الحلقات غير متاحة');
        });
      } else {
        toast('قائمة الحلقات غير متاحة 📺');
      }
      return;
    }

    // I: toggle info
    if(e.key === 'i' || e.key === 'I'){
      e.preventDefault(); e.stopPropagation();
      toggleInfo();
      toast('معلومات البث ⓘ');
      return;
    }

    // H: show/hide control bar
    if(e.key === 'h' || e.key === 'H'){
      e.preventDefault(); e.stopPropagation();
      toggleBar();
      return;
    }

    // F: toggle fullscreen (نافذة حقيقية على مستوى النظام)
    if(e.key === 'f' || e.key === 'F'){
      e.preventDefault(); e.stopPropagation();
      toggleFullscreenWin();
      return;
    }

    // M: toggle mute
    if(e.key === 'm' || e.key === 'M'){
      e.preventDefault(); e.stopPropagation();
      toggleMute();
      return;
    }
  }
}, true);

document.addEventListener('keydown', e => {
  if(e.key === 'Escape'){
    if($('statsModal') && $('statsModal').classList.contains('open')){
      closeStatsModal();
    } else if($('shareModal') && $('shareModal').classList.contains('open')){
      closeShareModal();
    } else if($('shutdownOverlay') && $('shutdownOverlay').style.display === 'flex'){
      cancelShutdownCountdown();
    } else if($('audioMenu') && $('audioMenu').style.display === 'flex'){
      $('audioMenu').style.display = 'none';
    } else if($('shortcutsModal') && $('shortcutsModal').classList.contains('open')){
      toggleShortcutsModal();
    } else if($('audioBoostPanel') && $('audioBoostPanel').style.display === 'block'){
      toggleAudioBoostPanel();
    } else if($('playlistPanel') && $('playlistPanel').classList.contains('open')){
      togglePlaylistPanel();
    } else if($('modal').classList.contains('open')){
      closeModal();
    } else if($('stremioTorrentHud') && !$('stremioTorrentHud').hidden){
      cancelStremioTorrent();
    } else if(document.querySelector('.stremio-streams-drawer.open, #stremioStreamsDrawer.open')){
      if(window.MyPlyrStremioUI && typeof window.MyPlyrStremioUI.closeInPlayerStreams === 'function'){
        window.MyPlyrStremioUI.closeInPlayerStreams();
      }
    } else if($('player').classList.contains('open')){
      closePlayer();
    }
  }
});

/* ---------- shutdown after episode ---------- */
let shutdownAfterEpisode = false;
let shutdownTimer = null;
let shutdownSecLeft = 30;

function toggleShutdownAfterEpisode(){
  shutdownAfterEpisode = !shutdownAfterEpisode;
  updateShutdownUI();
  toast(shutdownAfterEpisode ? 'سيتم إطفاء الجهاز بعد انتهاء التشغيل ⏻' : 'تم إلغاء الإطفاء التلقائي');
}

function updateShutdownUI(){
  const btn = $('shutdownToggle');
  const txt = $('shutdownToggleTxt');
  if(!btn) return;
  btn.checked = shutdownAfterEpisode;
  btn.dataset.active = shutdownAfterEpisode ? 'true' : 'false';
  if(shutdownAfterEpisode){
    btn.style.background = 'rgba(248,81,73,0.25)';
    btn.style.borderColor = 'var(--err)';
    btn.style.color = '#fff';
    btn.classList.add('active');
    if(txt) txt.textContent = '⏻ مفعّل (إطفاء)';
  } else {
    btn.style.background = '';
    btn.style.borderColor = 'var(--border)';
    btn.style.color = '';
    btn.classList.remove('active');
    if(txt) txt.textContent = 'أطفئ بعد الحلقة';
  }
}

function startShutdownCountdown(sec = 30){
  shutdownSecLeft = sec;
  const ov = $('shutdownOverlay');
  if(ov){
    ov.style.display = 'flex';
    const cEl = $('shutdownCountdownSec');
    if(cEl) cEl.textContent = shutdownSecLeft;
  }
  clearInterval(shutdownTimer);
  shutdownTimer = setInterval(async () => {
    shutdownSecLeft--;
    const cEl = $('shutdownCountdownSec');
    if(cEl) cEl.textContent = shutdownSecLeft;
    if(shutdownSecLeft <= 0){
      clearInterval(shutdownTimer);
      shutdownTimer = null;
      if(ov) ov.style.display = 'none';
      const r = await api('/api/shutdown', {});
      if(r.ok){
        toast('⚠️ جاري إطفاء الجهاز خلال 60 ثانية...');
        showWindowsShutdownNotice();
      } else {
        toast('❌ تعذر إطفاء الجهاز: ' + (r.error || ''));
      }
    }
  }, 1000);
}

function cancelShutdownCountdown(){
  if(shutdownTimer){
    clearInterval(shutdownTimer);
    shutdownTimer = null;
  }
  const ov = $('shutdownOverlay');
  if(ov) ov.style.display = 'none';
  const nb = $('shutdownNoticeBar');
  if(nb) nb.style.display = 'none';
  shutdownAfterEpisode = false;
  updateShutdownUI();
  api('/api/shutdown_cancel', {}).then(() => {
    toast('تم إلغاء إطفاء الجهاز ✅');
  });
}

function showWindowsShutdownNotice(){
  let nb = $('shutdownNoticeBar');
  if(!nb){
    nb = document.createElement('div');
    nb.id = 'shutdownNoticeBar';
    nb.style.cssText = 'position:fixed;bottom:20px;left:50%;transform:translateX(-50%);background:#1B2338;border:2px solid var(--err);border-radius:12px;padding:10px 20px;display:flex;align-items:center;gap:14px;z-index:999;box-shadow:0 8px 24px rgba(0,0,0,.7);font-size:13px;color:#fff';
    nb.innerHTML = `
      <span>⚠️ تم جدولة إطفاء الويندوز خلال 60 ثانية</span>
      <button class="btn" style="background:var(--err);padding:6px 14px;font-size:12px" onclick="cancelShutdownCountdown()">إلغاء الإطفاء ✕</button>
    `;
    document.body.appendChild(nb);
  } else {
    nb.style.display = 'flex';
  }
}

// Autoplay next in playlist, Stremio Binge Auto-Next & Shutdown after episode
$('vid').addEventListener('ended', () => {
  if(typeof persistStremioProgress === 'function') persistStremioProgress(true);
  if(current && current.stremioId && current.stremioType === 'series' && !current._bingeDismissed){
    if(typeof checkStremioBingeNext === 'function'){
      checkStremioBingeNext(true);
      return;
    }
  }
  const hasNext = (autoplay && curPlayIndex >= 0 && curPlayIndex < playlist.length - 1);
  if(hasNext){
    toast('تشغيل التالي تلقائياً ⏭️ (الإطفاء مؤجل)');
    setTimeout(() => { playPlaylistItem(curPlayIndex + 1); }, 1000);
  } else {
    if(shutdownAfterEpisode){
      shutdownAfterEpisode = false;
      updateShutdownUI();
      startShutdownCountdown(30);
    }
  }
});

/* ---------- stats modal ---------- */
async function openStatsModal(){
  const m = $('statsModal');
  if(!m) return;
  m.classList.add('open');
  try {
    const res = await fetch('/api/stats');
    const d = await res.json();
    if(!d || !d.ok) return;
    $('statTotalWatch').textContent = d.total_watch || '0 دقيقة';
    $('statMonthHours').textContent = d.month_hours_text || (d.month_hours + ' ساعة');
    $('statCompletionPct').textContent = (d.completion_pct || 0) + '%';
    $('statMostWatched').textContent = d.most_watched || '-';
    $('statMostWatched').title = d.most_watched || '-';
    $('statTotalItems').textContent = d.total_items || 0;
    $('statCompletedCount').textContent = d.completed_count || 0;

    const topBox = $('statsTopItems');
    if(topBox){
      topBox.innerHTML = '';
      if(!d.top_items || !d.top_items.length){
        topBox.innerHTML = '<div style="font-size:12px;color:var(--dim);text-align:center;padding:10px">لا توجد بيانات كافية بعد</div>';
      } else {
        d.top_items.forEach((it, idx) => {
          const row = document.createElement('div');
          row.style.cssText = 'display:flex;align-items:center;justify-content:space-between;gap:8px;background:var(--card2);padding:8px 12px;border-radius:10px;font-size:12px;border:1px solid var(--border)';
          row.innerHTML = `
            <div style="display:flex;align-items:center;gap:8px;overflow:hidden;flex:1">
              <span style="color:var(--accent);font-weight:700;width:18px">${idx+1}</span>
              <span style="white-space:nowrap;overflow:hidden;text-overflow:ellipsis" title="${escapeHtml(it.title)}">${escapeHtml(it.title)}</span>
            </div>
            <div style="display:flex;align-items:center;gap:12px;flex-shrink:0;font-size:11px;color:var(--dim)">
              <span style="color:var(--ok)">${Math.round(it.pct)}%</span>
              <span style="color:var(--accent)">${it.watch_time_str || ''}</span>
              <span>${it.last_seen || ''}</span>
            </div>
          `;
          topBox.appendChild(row);
        });
      }
    }
  } catch(e){
    console.error(e);
  }
}

function closeStatsModal(){
  const m = $('statsModal');
  if(m) m.classList.remove('open');
}

/* ---------- share moment ---------- */
let curShareData = null;

async function shareMoment(){
  const vid = $('vid');
  if(!vid || vid.readyState < 2){
    toast('⚠️ الفيديو غير جاهز لالتقاط اللحظة');
    return;
  }
  try {
    const canvas = document.createElement('canvas');
    canvas.width = vid.videoWidth || 640;
    canvas.height = vid.videoHeight || 360;
    const ctx = canvas.getContext('2d');
    ctx.drawImage(vid, 0, 0, canvas.width, canvas.height);
    const dataUrl = canvas.toDataURL('image/png');
    const timeStr = fmtTime(vid.currentTime);
    const title = (current && current.title) ? current.title : 'فيديو';
    const shareUrl = (current && current.shareUrl) ? current.shareUrl : '';

    curShareData = { canvas, dataUrl, timeStr, title, shareUrl };

    const imgPrev = $('shareImgPreview');
    if(imgPrev) imgPrev.src = dataUrl;
    const tEl = $('shareMomentTitle');
    if(tEl) tEl.textContent = `${title} — عند ${timeStr}`;

    const m = $('shareModal');
    if(m) m.classList.add('open');
  } catch(e){
    console.error(e);
    toast('المصدر يمنع اللقطات (CORS) ⚠️');
  }
}

function closeShareModal(){
  const m = $('shareModal');
  if(m) m.classList.remove('open');
}

async function shareCopyImage(){
  if(!curShareData || !curShareData.canvas) return;
  try {
    curShareData.canvas.toBlob(async blob => {
      if(!blob){ toast('❌ تعذر تجهيز الصورة'); return; }
      try {
        await navigator.clipboard.write([new ClipboardItem({'image/png': blob})]);
        toast('تم نسخ الصورة إلى الحافظة 📋✅');
        closeShareModal();
      } catch(err){
        toast('❌ الحافظة غير متاحة: ' + err);
      }
    }, 'image/png');
  } catch(e){
    toast('❌ تعذر نسخ الصورة: ' + e);
  }
}

function shareTelegram(){
  if(!curShareData) return;
  const text = `${curShareData.title} — عند ${curShareData.timeStr}`;
  const url = curShareData.shareUrl || '';
  const tgUrl = `https://t.me/share/url?url=${encodeURIComponent(url)}&text=${encodeURIComponent(text)}`;
  window.open(tgUrl, '_blank');
  toast('تم فتح تيليجرام للمشاركة ✈️');
  closeShareModal();
}

async function shareSaveOnly(){
  if(!curShareData) return;
  toast('📸 جاري حفظ اللقطة...');
  const note = (curShareData.timeStr || '').replace(/:/g, '-');
  const r = await api('/api/save_snapshot', {
    image: curShareData.dataUrl,
    title: curShareData.title,
    note: note
  });
  if(r.ok){
    toast('📸 تم حفظ اللقطة: ' + (r.name || r.path));
  } else {
    toast('❌ فشل حفظ اللقطة: ' + (r.error || 'خطأ'));
  }
  closeShareModal();
}

/* ---------- continue suggestion ---------- */
let curSuggest = null;

async function checkSuggestion(){
  const today = new Date().toDateString();
  if(localStorage.getItem('myplyr_dismiss_suggest') === today){
    const card = $('suggestCard');
    if(card) card.style.display = 'none';
    return;
  }
  try {
    const res = await fetch('/api/suggest');
    const d = await res.json();
    if(d && d.ok && d.base){
      curSuggest = d;
      const card = $('suggestCard');
      const txt = $('suggestCardText');
      const sub = $('suggestCardSub');
      if(!card || !txt) return;

      let countText = `${d.watched_count} حلقات`;
      if(d.watched_count === 1) countText = 'حلقة واحدة';
      else if(d.watched_count === 2) countText = 'حلقتين';
      else if(d.watched_count >= 3 && d.watched_count <= 10) countText = `${d.watched_count} حلقات`;
      else countText = `${d.watched_count} حلقة`;

      txt.textContent = `💡 كمّل: شغلت ${countText} من ${d.base} — ${d.next_title} جاهزة`;
      if(sub){
        sub.textContent = d.pct > 0 ? `تقدم المشاهدة: ${Math.floor(d.pct)}%` : 'جاهزة للمتابعة الفورية';
      }
      card.style.display = 'flex';
    } else {
      const card = $('suggestCard');
      if(card) card.style.display = 'none';
    }
  } catch(e){
    console.error(e);
  }
}

function playSuggested(){
  if(!curSuggest) return;
  const url = curSuggest.next_url || '';
  if(!url){
    toast('⚠️ لا يوجد رابط للحلقة');
    return;
  }
  $('linkInput').value = url;
  playLink();
}

function dismissSuggested(){
  const today = new Date().toDateString();
  localStorage.setItem('myplyr_dismiss_suggest', today);
  const card = $('suggestCard');
  if(card) card.style.display = 'none';
  toast('تم إخفاء الاقتراح لهذا اليوم 💡');
}

// Wheel on video & volume
const vwrap = document.querySelector('.vwrap');
if(vwrap){
  vwrap.addEventListener('wheel', e => {
    if(e.ctrlKey){
      e.preventDefault();
      changeSpeedStep(e.deltaY < 0 ? 0.25 : -0.25);
    }
  }, {passive: false});
}

const volBtn = $('volBtn');
if(volBtn){
  volBtn.addEventListener('wheel', e => {
    e.preventDefault();
    toggleMute();
  }, {passive: false});
}

/* ---------- Stremio Host Bridge, Torrent HUD & Unified Subtitles ---------- */
window._stremioSubState = {
  activeSubMode: 'off',
  activeSubTrackIndex: null,
  activeStremioSubUrl: '',
  activeSubLabel: ''
};

function openPlayerSubtitles(){
  const sm = $('subsMenu');
  if(sm) sm.style.display = 'none';
  if(window.MyPlyrStremioSubtitles && typeof window.MyPlyrStremioSubtitles.toggle === 'function'){
    window.MyPlyrStremioSubtitles.toggle();
    return;
  }
  toggleSubsMenu();
}

let _stremioTorrentSessionId = null;
let _stremioTorrentPoll = null;
let _stremioTorrentPillPoll = null;
let _stremioTorrentGen = 0;
let _bingeCountdownTimer = null;

function _fmtTorrentRate(bps){
  const n = Number(bps) || 0;
  if(n >= 1048576) return (n / 1048576).toFixed(1) + ' MB/s';
  if(n >= 1024) return Math.round(n / 1024) + ' KB/s';
  return Math.round(n) + ' B/s';
}

function updateTorrentPill(stats){
  const pill = $('pTorrentPill');
  if(!pill || !stats) return;
  const peers = Number(stats.peers) || 0;
  const speed = _fmtTorrentRate(stats.downloadRateBps);
  const rawPct = (stats.totalProgressPercent !== undefined && stats.totalProgressPercent !== null)
    ? stats.totalProgressPercent
    : stats.bufferPercent;
  const pct = Math.max(0, Math.min(100, Math.round(Number(rawPct) || 0)));
  pill.textContent = '🧲 ' + peers + ' Peers · ' + speed + ' · ' + pct + '%';
  pill.style.display = 'inline-flex';
}

function hideTorrentPill(){
  if(_stremioTorrentPillPoll){
    clearInterval(_stremioTorrentPillPoll);
    _stremioTorrentPillPoll = null;
  }
  const pill = $('pTorrentPill');
  if(pill){
    pill.textContent = '';
    pill.style.display = 'none';
  }
}

function startTorrentPillPolling(sid, gen, initialStats){
  if(_stremioTorrentPillPoll){
    clearInterval(_stremioTorrentPillPoll);
    _stremioTorrentPillPoll = null;
  }
  if(initialStats) updateTorrentPill(initialStats);
  if(!sid) return;
  _stremioTorrentPillPoll = setInterval(async () => {
    if(gen !== _stremioTorrentGen || _stremioTorrentSessionId !== sid){
      hideTorrentPill();
      return;
    }
    try{
      const st = await api('/api/stremio/torrent/status', {sessionId: sid});
      if(gen !== _stremioTorrentGen || _stremioTorrentSessionId !== sid){
        hideTorrentPill();
        return;
      }
      const stats = st && st.stats;
      if(!st || !st.ok || !stats || !stats.active || stats.error){
        hideTorrentPill();
        return;
      }
      updateTorrentPill(stats);
    }catch(e){}
  }, 2500);
}

function showStremioTorrentHud(title, statusText){
  const hud = $('stremioTorrentHud');
  if(!hud) return;
  hud.hidden = false;
  hud.style.display = 'flex';
  if($('stremioTorrentTitle')) $('stremioTorrentTitle').textContent = title || 'جاري تحضير بث التورنت…';
  if($('stremioTorrentStatus')) $('stremioTorrentStatus').textContent = statusText || 'جاري الاتصال بالأقران…';
  if($('stremioTorrentFill')) $('stremioTorrentFill').style.width = '4%';
  if($('stremioTorrentPeers')) $('stremioTorrentPeers').textContent = '0 / 0';
  if($('stremioTorrentSpeed')) $('stremioTorrentSpeed').textContent = '0 KB/s';
  if($('stremioTorrentPct')) $('stremioTorrentPct').textContent = '0%';
}

function updateStremioTorrentHud(stats){
  if(!stats) return;
  const pct = Math.max(0, Math.min(100, Math.round(Number(stats.bufferPercent) || 0)));
  if($('stremioTorrentStatus')) $('stremioTorrentStatus').textContent = stats.statusText || 'جاري التحميل المبدئي…';
  if($('stremioTorrentFill')) $('stremioTorrentFill').style.width = Math.max(4, pct) + '%';
  if($('stremioTorrentPeers')) $('stremioTorrentPeers').textContent = (Number(stats.seeds) || 0) + ' / ' + (Number(stats.peers) || 0);
  if($('stremioTorrentSpeed')) $('stremioTorrentSpeed').textContent = _fmtTorrentRate(stats.downloadRateBps);
  if($('stremioTorrentPct')) $('stremioTorrentPct').textContent = pct + '%';
}

function hideStremioTorrentHud(){
  const hud = $('stremioTorrentHud');
  if(!hud) return;
  hud.hidden = true;
  hud.style.display = 'none';
}

function _stopActiveStremioTorrent(){
  _stremioTorrentGen++;
  if(_stremioTorrentPoll){
    clearInterval(_stremioTorrentPoll);
    _stremioTorrentPoll = null;
  }
  hideTorrentPill();
  hideStremioTorrentHud();
  const sid = _stremioTorrentSessionId;
  _stremioTorrentSessionId = null;
  if(sid){
    return api('/api/stremio/torrent/stop', {sessionId: sid}).catch(()=>{});
  }
  return Promise.resolve();
}
window._stopActiveStremioTorrent = _stopActiveStremioTorrent;

function toggleInPlayerStreams(){
  if(!current || !current.stremioId) return;
  if(window.MyPlyrStremioUI){
    if(typeof window.MyPlyrStremioUI.init === 'function' && $('stremioRoot')){
      try{ window.MyPlyrStremioUI.init($('stremioRoot')); }catch(e){}
    }
    if(typeof window.MyPlyrStremioUI.toggleInPlayerStreams === 'function'){
      window.MyPlyrStremioUI.toggleInPlayerStreams(window.MyPlyrStremioHost.getCurrentPlayback());
    }
  }
}

function hideStremioNextEpBanner(){
  if(_bingeCountdownTimer){
    clearInterval(_bingeCountdownTimer);
    _bingeCountdownTimer = null;
  }
  const b = $('stremioNextEpBanner');
  if(b){
    b.hidden = true;
    b.style.display = 'none';
  }
}

function _pad2(n){
  const v = Number(n) || 0;
  return v < 10 ? ('0' + v) : String(v);
}

function showStremioNextEpBanner(res, autoCountdown){
  if(!res || !res.nextEpisode) return;
  const b = $('stremioNextEpBanner');
  if(!b) return;
  hideStremioNextEpBanner();
  const ep = res.nextEpisode;
  const sNum = Number(ep.season) || 0;
  const eNum = Number(ep.episode) || 0;
  const code = (sNum && eNum) ? ('S' + _pad2(sNum) + 'E' + _pad2(eNum)) : '';
  const epName = String(ep.title || ep.name || '').trim();
  const label = code && epName ? (code + ' — ' + epName) : (code || epName || 'الحلقة التالية');
  const st = res.stream || null;
  const stSub = st
    ? [st.addonName || '', st.name || st.title || 'مصدر تلقائي'].filter(Boolean).join(' · ').slice(0, 80)
    : 'سيتم فتح قائمة المصادر للاختيار';
  if($('stremioNextEpTitle')) $('stremioNextEpTitle').textContent = label;
  if($('stremioNextEpSub')) $('stremioNextEpSub').textContent = stSub;
  const playBtn = $('stremioNextEpPlay');
  const cancelBtn = $('stremioNextEpCancel');
  const triggerPlay = () => {
    hideStremioNextEpBanner();
    const curSnap = current || {};
    const nextId = String(ep.id || ((String(curSnap.stremioId || '').split(':')[0]) + ':' + sNum + ':' + eNum));
    const seriesTitle = String(curSnap.series || (curSnap.title || '').replace(/\s*[-—·]\s*S\d+E\d+.*$/i, '').trim() || 'Stremio');
    const nextTitle = code ? (seriesTitle + ' — ' + code + (epName ? (' ' + epName) : '')) : (epName || seriesTitle);
    if(st){
      const bh = (st.behaviorHints && typeof st.behaviorHints === 'object') ? st.behaviorHints : {};
      const hdrs = st.requestHeaders || st.headers || (bh.proxyHeaders && bh.proxyHeaders.request) || null;
      window.MyPlyrStremioHost.playStream({
        url: st.url || '',
        infoHash: st.infoHash || '',
        fileIdx: (st.fileIdx !== undefined && st.fileIdx !== null) ? st.fileIdx : -1,
        sources: Array.isArray(st.sources) ? st.sources : [],
        ytId: st.ytId || '',
        externalUrl: st.externalUrl || '',
        headers: hdrs,
        title: nextTitle,
        series: seriesTitle,
        stremioId: nextId,
        stremioType: 'series',
        season: sNum,
        episode: eNum,
        videoHash: bh.videoHash || '',
        videoSize: Number(bh.videoSize) || 0,
        filename: bh.filename || st.filename || '',
        inlineSubs: Array.isArray(st.subtitles) ? st.subtitles : [],
        poster: ep.thumbnail || curSnap.poster || '',
        streamName: [st.addonName, st.name, st.title].filter(Boolean).join(' · '),
        bingeGroup: st.bingeGroup || bh.bingeGroup || curSnap.bingeGroup || '',
        addonId: st.addonId || curSnap.addonId || '',
        resolution: st.resolution || curSnap.resolution || '',
        resumePos: 0
      });
    } else if(window.MyPlyrStremioUI && typeof window.MyPlyrStremioUI.openInPlayerStreams === 'function'){
      window.MyPlyrStremioUI.openInPlayerStreams({
        stremioType: 'series',
        stremioId: nextId,
        title: nextTitle,
        season: String(sNum),
        ep: String(eNum),
        poster: ep.thumbnail || curSnap.poster || ''
      });
    }
  };
  if(playBtn){
    playBtn.textContent = '▶ تشغيل الآن';
    playBtn.onclick = triggerPlay;
  }
  if(cancelBtn){
    cancelBtn.onclick = () => {
      if(current) current._bingeDismissed = true;
      hideStremioNextEpBanner();
    };
  }
  b.hidden = false;
  b.style.display = 'flex';
  if(autoCountdown && st && playBtn){
    let left = 8;
    playBtn.textContent = '▶ تشغيل الآن (' + left + ')';
    _bingeCountdownTimer = setInterval(() => {
      left--;
      if(left <= 0){
        triggerPlay();
      } else if($('stremioNextEpPlay')){
        $('stremioNextEpPlay').textContent = '▶ تشغيل الآن (' + left + ')';
      }
    }, 1000);
  }
}

async function persistStremioProgress(force){
  if(!current || !current.stremioId || current.live) return;
  const vid = $('vid');
  if(!vid || !isFinite(vid.duration) || vid.duration <= 30) return;
  const now = Date.now();
  if(!force && (now - (current._lastCwSave || 0)) < 10000) return;
  current._lastCwSave = now;
  const pos = Math.max(0, Number(vid.currentTime) || 0);
  const dur = Number(vid.duration) || 0;
  const pct = dur > 0 ? Math.max(0, Math.min(100, Math.round((pos / dur) * 100))) : 0;
  const imdbId = String(current.stremioId).split(':')[0];
  const stType = current.stremioType || (String(current.stremioId).includes(':') ? 'series' : 'movie');
  try{
    const res = await api('/api/stremio/continue/upsert', {
      stremioId: current.stremioId,
      imdbId: imdbId,
      type: stType,
      title: current.title || '',
      poster: current.poster || '',
      season: Number(current.season) || 0,
      episode: Number(current.ep) || 0,
      pos: pos,
      dur: dur,
      pct: pct,
      bingeGroup: current.bingeGroup || '',
      streamName: current.streamName || ''
    });
    if(res && res.ok && Array.isArray(res.continueWatching) && window.MyPlyrStremioUI && typeof window.MyPlyrStremioUI.refreshContinueWatching === 'function'){
      window.MyPlyrStremioUI.refreshContinueWatching(res.continueWatching);
    }
  }catch(e){}
  if(pct >= 80 && current && !current._traktMarked){
    current._traktMarked = true;
    api('/api/trakt/mark_watched', {
      type: stType,
      imdbId: imdbId,
      stremioId: current.stremioId,
      season: Number(current.season) || 0,
      episode: Number(current.ep) || 0,
      onlyIfConnected: true
    }).catch(()=>{});
  }
}

async function checkStremioBingeNext(fromEnded){
  if(!current || !current.stremioId || current.stremioType !== 'series' || current._bingeDismissed) return;
  const vid = $('vid');
  if(!vid) return;
  const dur = isFinite(vid.duration) ? vid.duration : 0;
  const pos = Number(vid.currentTime) || 0;
  const nearEnd = fromEnded || (dur > 90 && (dur - pos) <= 60 && pos > 10);
  if(!nearEnd) return;
  if(current._bingeNext){
    const b = $('stremioNextEpBanner');
    if(b && (b.hidden || fromEnded)) showStremioNextEpBanner(current._bingeNext, !!fromEnded);
    return;
  }
  if(current._bingeFetched) return;
  current._bingeFetched = true;
  const activeId = current.stremioId;
  try{
    const res = await api('/api/stremio/binge/next', {
      type: 'series',
      id: activeId,
      season: Number(current.season) || 0,
      episode: Number(current.ep) || 0,
      bingeGroup: current.bingeGroup || '',
      addonId: current.addonId || '',
      resolution: current.resolution || ''
    });
    if(!current || current.stremioId !== activeId || current._bingeDismissed) return;
    if(res && res.ok && res.nextEpisode){
      current._bingeNext = res;
      showStremioNextEpBanner(res, !!fromEnded);
    } else if(fromEnded && shutdownAfterEpisode){
      shutdownAfterEpisode = false;
      updateShutdownUI();
      startShutdownCountdown(30);
    }
  }catch(e){
    if(fromEnded && shutdownAfterEpisode){
      shutdownAfterEpisode = false;
      updateShutdownUI();
      startShutdownCountdown(30);
    }
  }
}

function cancelStremioTorrent(){
  _stopActiveStremioTorrent();
  toast('تم إلغاء بث التورنت');
  if(!current || !current.src){
    closePlayer();
  }
}

function _convertLocalSubtitleToVtt(text){
  const norm = String(text || '').replace(/^\uFEFF/, '').replace(/\r\n/g, '\n').replace(/\r/g, '\n');
  if(/^\s*WEBVTT/i.test(norm)) return norm;
  if(/\[events\]/i.test(norm) || /^Dialogue:/im.test(norm)){
    const out = ['WEBVTT', ''];
    for(const raw of norm.split('\n')){
      if(!/^Dialogue:/i.test(raw.trim())) continue;
      const parts = raw.slice(raw.indexOf(':') + 1).split(',');
      if(parts.length < 10) continue;
      const normTs = ts => {
        const m = String(ts || '').trim().match(/^(\d+):(\d{1,2}):(\d{2})[.,](\d{1,3})$/);
        if(!m) return '';
        const h = m[1].padStart(2, '0'), mi = m[2].padStart(2, '0'), s = m[3];
        const ms = m[4].length === 1 ? (m[4] + '00') : (m[4].length === 2 ? (m[4] + '0') : m[4].slice(0, 3));
        return `${h}:${mi}:${s}.${ms}`;
      };
      const t1 = normTs(parts[1]), t2 = normTs(parts[2]);
      if(!t1 || !t2) continue;
      const body = parts.slice(9).join(',').replace(/\\N|\\n/g, '\n').replace(/\{\\[^}]*\}/g, '').replace(/<[^>]+>/g, '').trim();
      if(body) out.push(`${t1} --> ${t2}\n${body}\n`);
    }
    return out.join('\n');
  }
  const out = ['WEBVTT', ''];
  for(const line of norm.split('\n')){
    if(/^\s*\d+\s*$/.test(line)) continue;
    const cleaned = line
      .replace(/(\d{1,2}:\d{2}:\d{2}),(\d{1,3})/g, '$1.$2')
      .replace(/\{\\[^}]*\}/g, '')
      .replace(/<\/?font[^>]*>/gi, '');
    out.push(cleaned);
  }
  return out.join('\n').trim() + '\n';
}

function _pickLocalSubtitleFile(){
  let inp = $('stremioLocalSubInput');
  if(!inp){
    inp = document.createElement('input');
    inp.id = 'stremioLocalSubInput';
    inp.type = 'file';
    inp.accept = '.srt,.vtt,.ass,.ssa,.txt';
    inp.style.display = 'none';
    document.body.appendChild(inp);
  }
  inp.value = '';
  inp.onchange = () => {
    const file = inp.files && inp.files[0];
    if(!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      try{
        const buf = new Uint8Array(reader.result);
        let text = '';
        try{
          text = new TextDecoder('utf-8', {fatal: true}).decode(buf);
        }catch(_e){
          try{ text = new TextDecoder('windows-1256').decode(buf); }
          catch(_e2){ text = new TextDecoder('latin1').decode(buf); }
        }
        const vtt = _convertLocalSubtitleToVtt(text);
        if(!vtt || vtt.indexOf('-->') < 0){
          toast('❌ الملف لا يحتوي توقيتات ترجمة صالحة');
          return;
        }
        window.MyPlyrStremioHost.applyExternalVtt(vtt, {
          url: '',
          srt: text,
          label: file.name || 'ملف محلي',
          lang: '',
          source: 'external'
        });
      }catch(err){
        toast('❌ تعذّرت قراءة ملف الترجمة');
      }
    };
    reader.readAsArrayBuffer(file);
  };
  inp.click();
}

function _needsFfmpegTransmux(url, filename){
  const check = (String(filename || '') + ' ' + String(url || '').split('?')[0]).toLowerCase();
  if(/\.m3u8(\b|$)/.test(check)) return false;
  return /\.(mkv|avi|ts|m2ts|flv|wmv)(\b|$)/.test(check);
}

async function _playStremioMediaUrl(mediaUrl, title, stremioOpt){
  let hid = '';
  if(stremioOpt.headers && Object.keys(stremioOpt.headers).length){
    try{
      const prep = await api('/api/stremio/stream/prepare', {url: mediaUrl, headers: stremioOpt.headers});
      if(prep && prep.ok && prep.hid) hid = prep.hid;
    }catch(e){}
  }
  const optWithHid = Object.assign({}, stremioOpt, {orig: mediaUrl, hid});
  if(_needsFfmpegTransmux(mediaUrl, stremioOpt.filename)){
    toast('⚙️ تجهيز الفيديو والصوت…');
    try{
      const r = await api('/api/remotehls', {url: mediaUrl, headers: stremioOpt.headers || undefined});
      if(r && r.playlist){
        _startStream(r.playlist, title, Object.assign({}, optWithHid, {ptsOffset: r.pts_offset, mediaBasePts: r.media_base_pts}));
        return;
      }
    }catch(e){}
  }
  _startStream(mediaUrl, title, optWithHid);
}

window.MyPlyrStremioHost = {
  async playStream(payload){
    if(!payload || typeof payload !== 'object') return;
    await _stopActiveStremioTorrent();
    hideStremioNextEpBanner();
    const bh = (payload.behaviorHints && typeof payload.behaviorHints === 'object') ? payload.behaviorHints : {};
    const title = String(payload.title || payload.streamName || payload.filename || 'Stremio').trim();
    const stType = String(payload.stremioType || '').trim();
    const stId = String(payload.stremioId || '').trim();
    const stKey = stId ? ('stremio:' + (stType || 'movie') + ':' + stId) : '';
    const reqHdrs = (payload.headers && typeof payload.headers === 'object')
      ? payload.headers
      : ((payload.requestHeaders && typeof payload.requestHeaders === 'object')
        ? payload.requestHeaders
        : ((bh.proxyHeaders && bh.proxyHeaders.request && typeof bh.proxyHeaders.request === 'object') ? bh.proxyHeaders.request : null));
    const resumePos = Math.max(0, Number(payload.resumePos) || 0);
    const stremioOpt = {
      live: false,
      titleKey: stKey || ('stremio:' + (payload.infoHash || payload.url || payload.ytId || Date.now())),
      key: stKey,
      series: payload.series || (stType === 'series' ? title : ''),
      season: (payload.season !== undefined && payload.season !== null && payload.season !== '') ? String(payload.season) : '',
      ep: (payload.episode !== undefined && payload.episode !== null && payload.episode !== '') ? String(payload.episode) : '',
      stremioId: stId,
      stremioType: stType,
      videoHash: String(payload.videoHash || bh.videoHash || ''),
      videoSize: Number(payload.videoSize || bh.videoSize) || 0,
      filename: String(payload.filename || bh.filename || ''),
      inlineSubs: Array.isArray(payload.inlineSubs) ? payload.inlineSubs : (Array.isArray(payload.subtitles) ? payload.subtitles : []),
      poster: String(payload.poster || ''),
      streamName: String(payload.streamName || payload.name || ''),
      headers: reqHdrs,
      infoHash: String(payload.infoHash || ''),
      bingeGroup: String(payload.bingeGroup || bh.bingeGroup || ''),
      addonId: String(payload.addonId || ''),
      resolution: String(payload.resolution || ''),
      resumePos: resumePos
    };

    if(payload.url){
      await _playStremioMediaUrl(String(payload.url), title, stremioOpt);
      return;
    }

    if(payload.infoHash){
      const gen = ++_stremioTorrentGen;
      $('ptitle').textContent = title;
      $('player').classList.add('open');
      showStremioTorrentHud(title, 'جاري بدء جلسة التورنت…');
      let startRes = null;
      try{
        startRes = await api('/api/stremio/torrent/start', {
          infoHash: String(payload.infoHash),
          fileIdx: (payload.fileIdx !== undefined && payload.fileIdx !== null) ? Number(payload.fileIdx) : -1,
          sources: Array.isArray(payload.sources) ? payload.sources : [],
          title: title
        });
      }catch(err){
        startRes = {ok: false, error: String(err)};
      }
      if(gen !== _stremioTorrentGen) return;
      if(!startRes || !startRes.ok){
        hideStremioTorrentHud();
        toast('❌ ' + ((startRes && startRes.error) || 'تعذّر بدء بث التورنت'));
        if(!current || !current.src) $('player').classList.remove('open');
        return;
      }
      _stremioTorrentSessionId = startRes.sessionId || null;
      const handleReady = async (stats) => {
        if(gen !== _stremioTorrentGen) return;
        if(_stremioTorrentPoll){ clearInterval(_stremioTorrentPoll); _stremioTorrentPoll = null; }
        hideStremioTorrentHud();
        startTorrentPillPolling(_stremioTorrentSessionId, gen, stats);
        const enrichedOpt = Object.assign({}, stremioOpt, {
          filename: stats.fileName || stremioOpt.filename,
          videoSize: Number(stats.fileSize) || stremioOpt.videoSize,
          isStremioTorrent: true
        });
        await _playStremioMediaUrl(stats.localUrl, title, enrichedOpt);
      };
      if(startRes.stats){
        updateStremioTorrentHud(startRes.stats);
        if(startRes.stats.ready && startRes.stats.localUrl){
          await handleReady(startRes.stats);
          return;
        }
      }
      const pollTick = async () => {
        if(gen !== _stremioTorrentGen || !_stremioTorrentSessionId) return;
        let st = null;
        try{
          st = await api('/api/stremio/torrent/status', {sessionId: _stremioTorrentSessionId});
        }catch(e){ return; }
        if(gen !== _stremioTorrentGen) return;
        const stats = st && st.stats;
        if(!st || !st.ok || !stats){
          clearInterval(_stremioTorrentPoll); _stremioTorrentPoll = null;
          hideStremioTorrentHud();
          toast('❌ ' + ((st && st.error) || 'انقطعت جلسة التورنت'));
          return;
        }
        updateStremioTorrentHud(stats);
        if(stats.error || !stats.active){
          clearInterval(_stremioTorrentPoll); _stremioTorrentPoll = null;
          hideStremioTorrentHud();
          toast('❌ ' + (stats.error || 'توقفت جلسة التورنت'));
          return;
        }
        if(stats.ready && stats.localUrl){
          await handleReady(stats);
        }
      };
      _stremioTorrentPoll = setInterval(pollTick, 700);
      return;
    }

    if(payload.ytId){
      const ytUrl = 'https://www.youtube.com/watch?v=' + encodeURIComponent(String(payload.ytId));
      $('linkInput').value = ytUrl;
      await playLink();
      if(current){
        Object.assign(current, {
          stremioId: stremioOpt.stremioId,
          stremioType: stremioOpt.stremioType,
          season: stremioOpt.season,
          ep: stremioOpt.ep,
          inlineSubs: stremioOpt.inlineSubs,
          poster: stremioOpt.poster,
          streamName: stremioOpt.streamName,
          bingeGroup: stremioOpt.bingeGroup,
          addonId: stremioOpt.addonId,
          resolution: stremioOpt.resolution,
          resumePos: stremioOpt.resumePos
        });
        if(stremioOpt.resumePos > 0){
          const vid = $('vid');
          if(vid && isFinite(vid.duration) && vid.duration > stremioOpt.resumePos){
            try{ vid.currentTime = stremioOpt.resumePos; }catch(e){}
          }
        }
        _updateStremioPlayerChrome();
        updateMediaBadge();
        if(window.MyPlyrStremioSubtitles && typeof window.MyPlyrStremioSubtitles.onVideoLoaded === 'function'){
          try{window.MyPlyrStremioSubtitles.onVideoLoaded(window.MyPlyrStremioHost.getCurrentPlayback());}catch(e){}
        }
      }
      return;
    }

    if(payload.externalUrl && /^https?:\/\//i.test(String(payload.externalUrl))){
      window.open(String(payload.externalUrl), '_blank', 'noopener');
    }
  },

  async switchInPlayerStream(stream){
    if(!stream || typeof stream !== 'object') return;
    const vid = $('vid');
    const c = current || {};
    const resumePos = (vid && isFinite(vid.currentTime) && vid.currentTime > 1) ? vid.currentTime : 0;
    const bh = (stream.behaviorHints && typeof stream.behaviorHints === 'object') ? stream.behaviorHints : {};
    const hdrs = (stream.headers && typeof stream.headers === 'object')
      ? stream.headers
      : ((stream.requestHeaders && typeof stream.requestHeaders === 'object')
        ? stream.requestHeaders
        : ((bh.proxyHeaders && bh.proxyHeaders.request && typeof bh.proxyHeaders.request === 'object') ? bh.proxyHeaders.request : null));
    if(window.MyPlyrStremioUI && typeof window.MyPlyrStremioUI.closeInPlayerStreams === 'function'){
      try{ window.MyPlyrStremioUI.closeInPlayerStreams(); }catch(e){}
    }
    const merged = {
      url: stream.url || '',
      infoHash: stream.infoHash || '',
      fileIdx: (stream.fileIdx !== undefined && stream.fileIdx !== null) ? stream.fileIdx : -1,
      sources: Array.isArray(stream.sources) ? stream.sources : [],
      ytId: stream.ytId || '',
      externalUrl: stream.externalUrl || '',
      headers: hdrs,
      title: stream.title && stream.stremioId ? stream.title : (c.title || stream.title || stream.streamName || 'Stremio'),
      series: c.series || '',
      stremioId: stream.stremioId || c.stremioId || '',
      stremioType: stream.stremioType || c.stremioType || '',
      season: (stream.season !== undefined && stream.season !== null && stream.season !== '') ? stream.season : (c.season || ''),
      episode: (stream.episode !== undefined && stream.episode !== null && stream.episode !== '') ? stream.episode : (c.ep || ''),
      videoHash: stream.videoHash || bh.videoHash || c.videoHash || '',
      videoSize: Number(stream.videoSize || bh.videoSize) || 0,
      filename: stream.filename || bh.filename || '',
      inlineSubs: Array.isArray(stream.inlineSubs) ? stream.inlineSubs : (Array.isArray(stream.subtitles) ? stream.subtitles : []),
      poster: stream.poster || c.poster || '',
      streamName: stream.streamName || [stream.addonName, stream.name, stream.title].filter(Boolean).join(' · '),
      bingeGroup: stream.bingeGroup || bh.bingeGroup || c.bingeGroup || '',
      addonId: stream.addonId || '',
      resolution: stream.resolution || '',
      resumePos: resumePos
    };
    toast('⚡ جاري تبديل المصدر…');
    return this.playStream(merged);
  },

  showBingeNext(info){
    showStremioNextEpBanner(info, false);
  },

  getCurrentPlayback(){
    const vid = $('vid');
    const c = current || {};
    const open = !!($('player') && $('player').classList.contains('open') && current);
    return {
      active: open,
      url: mediaUrlForProbe() || c.orig || c.src || '',
      orig: c.orig || '',
      title: c.title || '',
      series: c.series || '',
      season: (c.season !== undefined && c.season !== null) ? String(c.season) : '',
      ep: (c.ep !== undefined && c.ep !== null) ? String(c.ep) : '',
      stremioId: c.stremioId || '',
      stremioType: c.stremioType || '',
      videoHash: c.videoHash || '',
      videoSize: Number(c.videoSize) || 0,
      filename: c.filename || '',
      inlineSubs: Array.isArray(c.inlineSubs) ? c.inlineSubs : [],
      poster: c.poster || '',
      streamName: c.streamName || '',
      infoHash: c.infoHash || '',
      bingeGroup: c.bingeGroup || '',
      addonId: c.addonId || '',
      resolution: c.resolution || '',
      currentTime: (vid && isFinite(vid.currentTime)) ? vid.currentTime : 0,
      duration: (vid && isFinite(vid.duration)) ? vid.duration : 0,
      isLive: !!c.live,
      activeSubMode: window._stremioSubState.activeSubMode || 'off',
      activeSubTrackIndex: window._stremioSubState.activeSubTrackIndex,
      activeStremioSubUrl: window._stremioSubState.activeStremioSubUrl || '',
      activeSubLabel: window._stremioSubState.activeSubLabel || curVttLabel || ''
    };
  },

  async getEmbeddedTracks(){
    const si = await ensureStreamInfo(false);
    const list = (si && si.ok && Array.isArray(si.subs)) ? si.subs.filter(s => s && !s.bitmap) : [];
    const mapped = list.map((s, idx) => ({
      index: Number(s.index),
      lang: s.lang || 'und',
      title: s.title || (subLangName(s.lang) + ' — مسار ' + (idx + 1)),
      codec: s.codec || ''
    }));
    if(si && si.ok && si.sidecar){
      mapped.push({
        index: -3,
        lang: 'ar',
        title: 'ترجمة مرفقة (' + si.sidecar + ')',
        codec: (si.sidecar.split('.').pop() || 'srt').toLowerCase()
      });
    }
    if(!mapped.length && remoteSubVtt){
      mapped.push({index: -2, lang: 'ar', title: 'الترجمة المدمجة (تلقائي)', codec: 'webvtt'});
    }
    return mapped;
  },

  disableSubtitles(){
    disableSubs();
  },

  async selectEmbeddedTrack(trackIndex, label){
    const idx = Number(trackIndex);
    if(idx === -2 && remoteSubVtt){
      window._stremioSubState.activeSubMode = 'embedded';
      window._stremioSubState.activeSubTrackIndex = -2;
      window._stremioSubState.activeStremioSubUrl = '';
      window._stremioSubState.activeSubLabel = label || 'المدمجة';
      activeSubKey = '0:-2';
      applyVttText(remoteSubVtt, 'المدمجة', false, 'embedded');
      return {ok: true};
    }
    const u = mediaUrlForProbe();
    if(!u) return {ok: false, error: 'لا يوجد رابط ملف لاستخراج الترجمة'};
    let d = null;
    try{ d = await api('/api/subs_extract', {url: u, index: idx}); }
    catch(e){ d = {ok: false, error: String(e)}; }
    if(d && d.pending && d.key){
      let done = null;
      for(let i = 0; i < 90; i++){
        await new Promise(r => setTimeout(r, 2500));
        let st = null;
        try{ st = await api('/api/subs_status', {key: d.key}); }catch(e){}
        if(st && st.state === 'done'){ done = st; break; }
        if(st && st.state === 'error'){ return {ok: false, error: st.error || 'فشل استخراج الترجمة'}; }
      }
      d = done;
    }
    if(!d || !d.ok || !d.vtt){
      return {ok: false, error: (d && d.error) || 'فشل استخراج الترجمة المدمجة'};
    }
    subShift = 0; subScale = 1;
    activeSubKey = '0:' + idx;
    window._stremioSubState.activeSubMode = 'embedded';
    window._stremioSubState.activeSubTrackIndex = idx;
    window._stremioSubState.activeStremioSubUrl = '';
    window._stremioSubState.activeSubLabel = label || 'المدمجة';
    applyVttText(d.vtt, label || 'المدمجة', !!d.cached, 'embedded');
    return {ok: true};
  },

  applyExternalVtt(vttText, meta){
    if(!vttText) return;
    const m = meta || {};
    subShift = 0; subScale = 1; activeSubKey = '';
    window._stremioSubState.activeSubMode = (m.source === 'stremio') ? 'stremio' : 'external';
    window._stremioSubState.activeSubTrackIndex = null;
    window._stremioSubState.activeStremioSubUrl = m.url || '';
    window._stremioSubState.activeSubLabel = m.label || 'ترجمة خارجية';
    applyVttText(vttText, window._stremioSubState.activeSubLabel);
  },

  openLegacyTool(toolName){
    const m = $('subsMenu');
    const makeClose = () => {
      const cb = document.createElement('button');
      cb.textContent = '✕ إغلاق';
      cb.onclick = () => { if(m) m.style.display = 'none'; };
      return cb;
    };
    if(toolName === 'auto_sync'){
      if(!curVttText){ toast('حمّل ترجمة أولاً ثم جرّب المزامنة التلقائية'); return; }
      if(m) m.style.display = 'flex';
      autoSyncSubtitles();
      return;
    }
    if(toolName === 'sync'){
      if(!subCues.length){ toast('حمّل ترجمة أولاً لضبط التوقيت'); return; }
      if(m){
        m.innerHTML = '<div class="sm-h">⏱ ضبط توقيت وارتفاع الترجمة:</div>';
        renderSubSyncControls(m);
        m.appendChild(makeClose());
        m.style.display = 'flex';
      }
      return;
    }
    if(toolName === 'merge'){
      if(!curVttText){ toast('حمّل ترجمة أولاً للدمج'); return; }
      if(m) m.style.display = 'flex';
      mergeSubtitleIntoFile();
      return;
    }
    if(toolName === 'style'){
      if(m){
        m.innerHTML = '';
        renderSubStyleControls(m);
        m.appendChild(makeClose());
        m.style.display = 'flex';
      }
      return;
    }
    if(toolName === 'local_file'){
      _pickLocalSubtitleFile();
      return;
    }
    if(toolName === 'opensubtitles'){
      onlineSubsMenu();
      return;
    }
    if(toolName === 'addons'){
      if(window.MyPlyrStremioUI){
        if(typeof window.MyPlyrStremioUI.init === 'function') window.MyPlyrStremioUI.init($('stremioRoot'));
        if(typeof window.MyPlyrStremioUI.openAddonsModal === 'function') window.MyPlyrStremioUI.openAddonsModal();
      }
    }
  },

  setBadgeCount(count){
    const badge = $('ccBadge');
    if(!badge) return;
    const n = Math.max(0, Number(count) || 0);
    if(n > 0){
      badge.textContent = n > 99 ? '99+' : String(n);
      badge.style.display = 'inline-flex';
    }else{
      badge.textContent = '';
      badge.style.display = 'none';
    }
  },

  getPlayerContainer(){
    const fs = document.fullscreenElement || document.webkitFullscreenElement || null;
    if(fs && !/^(VIDEO|IMG|IFRAME|AUDIO|CANVAS)$/i.test(fs.tagName)) return fs;
    return $('playerWrap') || document.querySelector('#player .vwrap') || $('player') || document.body;
  },

  notifyAddonsChanged(){
    if(window.MyPlyrStremioSubtitles && typeof window.MyPlyrStremioSubtitles.invalidateCache === 'function'){
      try{window.MyPlyrStremioSubtitles.invalidateCache();}catch(e){}
    }
  }
};

$('linkInput').addEventListener('keydown', e => { if(e.key === 'Enter') playLink(); });

(async () => {
  applySubStyle();
  updateBoostUI();
  loadHistory();
  loadPlaylist();
  loadSubs();
  checkSuggestion();
  const s = await api('/api/status', {});
  if(s.iptv){ $('iptvStatus').textContent = '● ' + s.iptv; $('iptvStatus').className = 'iptv-status ok'; }

  // Mini mode detection
  const isMini = new URLSearchParams(location.search).get('mini') === '1';
  if(isMini){
    document.body.classList.add('mini');
    const sp = new URLSearchParams(location.search);
    const mSrc = sp.get('src');
    const mTitle = sp.get('title') || 'MyPlyr Mini';
    const mPos = parseFloat(sp.get('pos') || '0');
    const mLive = sp.get('live') === '1';
    if(mSrc){
      startStream(mSrc, mTitle, {resumePos: mPos, live: mLive});
      if(sp.get('paused') === '1'){
        setTimeout(() => $('vid').pause(), 250);
      }
    }
  } else {
    // Handle CLI stremio:// install URL
    let installUrl = new URLSearchParams(location.search).get('stremio_install') || '';
    if(!installUrl){
      try{
        const stState = await api('/api/stremio/state', {});
        if(stState && stState.pendingInstallUrl) installUrl = stState.pendingInstallUrl;
      }catch(e){}
    }
    if(installUrl){
      setTimeout(() => {
        switchToTab('stremio');
        if(window.MyPlyrStremioUI && typeof window.MyPlyrStremioUI.openAddonsModal === 'function'){
          window.MyPlyrStremioUI.openAddonsModal(installUrl);
        }
      }, 60);
    }
  }
})();
</script>
<script src="/assets/library-upgrades.js"></script>
<script src="/assets/epg-upgrades.js"></script>
<script src="/assets/backup-upgrades.js"></script>
<script src="/assets/update-upgrades.js"></script>
<script src="/assets/stremio_ui.js"></script>
<script src="/assets/stremio_subtitles.js"></script>
</body>
</html>"""

# عنوان النافذة/الصفحة يُشتق من APP_VERSION بدل أن يبقى نصاً جامداً يفوت مع كل رفع نسخة
PAGE = re.sub(r"<title>MyPlyr Desktop v[^<]*</title>",
              "<title>MyPlyr Desktop v" + APP_VERSION + "</title>", PAGE, count=1)


# ---------------------------------------------------------------- stats & suggestions helpers
def extract_series_info(title):
    if not title or not isinstance(title, str):
        return None, None
    t = title.strip()
    # إزالة لاحقة امتداد الملفات إن وجدت (.mp4, .mkv, إلخ)
    t = re.sub(r'\.(?:mp4|mkv|avi|webm|ts|mov)$', '', t, flags=re.IGNORECASE).strip()

    # 1) نمط: الحلقة 5 أو حلقة 5 أو ح5
    m = re.search(r'(?:الحلقة|حلقة|ح)\s*(\d+)', t, re.IGNORECASE)
    if m:
        try:
            ep_num = int(m.group(1))
            base = re.sub(r'[-–—|:_]?\s*(?:الموسم|م)?\s*\d*\s*[-–—|:_]?\s*(?:الحلقة|حلقة|ح)\s*\d+.*$', '', t, flags=re.IGNORECASE).strip()
            base = base.strip('_-–—|: ')
            if base:
                return base, ep_num
        except Exception:
            pass

    # 2) نمط: S01E05 أو E05
    m = re.search(r'[Ss]?\d*\s*[Ee](\d+)', t, re.IGNORECASE)
    if m:
        try:
            ep_num = int(m.group(1))
            base = re.sub(r'[-–—|:_]?\s*[Ss]?\d*\s*[Ee]\d+.*$', '', t, flags=re.IGNORECASE).strip()
            base = base.strip('_-–—|: ')
            if base:
                return base, ep_num
        except Exception:
            pass

    # 3) نمط: فاصل ثم م/ح أو رقم في نهاية النص (مثال: Silo — م7 أو ون بيس - 12)
    m = re.search(r'[-–—]\s*(?:م|الموسم|ح|الحلقة)?\s*(\d+)\s*$', t)
    if m:
        try:
            ep_num = int(m.group(1))
            base = t[:m.start()].strip()
            base = base.strip('_-–—|: ')
            if base:
                return base, ep_num
        except Exception:
            pass

    # 4) نمط: S1 - 4 أو 1 - 4
    m = re.search(r'[Ss]?\d+\s*[-–—]\s*(\d+)', t)
    if m:
        try:
            ep_num = int(m.group(1))
            base = t[:m.start()].strip()
            base = base.strip('_-–—|: ')
            if base:
                return base, ep_num
        except Exception:
            pass

    # 5) نمط: نهاية رقمية (مسافة ثم رقم)
    m = re.search(r'\s+(\d+)$', t)
    if m:
        try:
            ep_num = int(m.group(1))
            base = t[:m.start()].strip()
            base = base.strip('_-–—|: ')
            if len(base) >= 2:
                return base, ep_num
        except Exception:
            pass

    return None, None


def get_stats_data():
    st = load_state()
    pos_map = st.get("positions", {}) if isinstance(st.get("positions"), dict) else {}
    raw_hist = st.get("history", [])

    # تجميع آخر سجل لكل رابط لتفادي التكرار
    items_by_url = {}
    if isinstance(pos_map, dict):
        for k, v in pos_map.items():
            if isinstance(v, dict):
                rec = dict(v)
                rec.setdefault("url", k)
                items_by_url[k] = rec

    if isinstance(raw_hist, list):
        for h in raw_hist:
            if isinstance(h, dict):
                k = h.get("url") or h.get("title") or str(id(h))
                if k not in items_by_url or (h.get("ts", 0) > items_by_url[k].get("ts", 0)):
                    items_by_url[k] = dict(h)
    elif isinstance(raw_hist, dict):
        for k, h in raw_hist.items():
            if isinstance(h, dict):
                if k not in items_by_url or (h.get("ts", 0) > items_by_url[k].get("ts", 0)):
                    items_by_url[k] = dict(h)

    now = time.localtime()
    cur_year = now.tm_year
    cur_mon = now.tm_mon

    total_watch_sec = 0.0
    month_sec = 0.0
    completed_count = 0
    total_items = len(items_by_url)
    items_list = []

    for k, item in items_by_url.items():
        pos = float(item.get("pos", 0) or 0)
        dur = float(item.get("dur", 0) or 0)
        pct = float(item.get("pct", 0) or 0)
        if dur > 0 and pct == 0:
            pct = round(pos / dur * 100, 1)

        ts = item.get("ts", 0) or 0
        ts_sec = (ts / 1000.0) if ts > 1e11 else float(ts)

        # حساب المشاهدة لهذا الشهر
        if ts_sec > 0:
            try:
                t_struct = time.localtime(ts_sec)
                if t_struct.tm_year == cur_year and t_struct.tm_mon == cur_mon:
                    month_sec += pos
            except Exception:
                pass

        # حساب المشاهدة الكلية
        is_completed = (pct >= 95)
        if is_completed:
            completed_count += 1
            watched_time = dur if dur > 0 else pos
        else:
            watched_time = pos

        total_watch_sec += watched_time

        title = item.get("title") or item.get("url") or "بدون عنوان"
        last_seen = ""
        if ts_sec > 0:
            try:
                last_seen = time.strftime("%Y-%m-%d %H:%M", time.localtime(ts_sec))
            except Exception:
                last_seen = ""

        items_list.append({
            "title": title,
            "url": item.get("url", k),
            "pct": pct,
            "last_seen": last_seen,
            "pos": pos,
            "dur": dur,
            "watch_time": watched_time,
            "ts": ts_sec
        })

    # إجمالي الوقت نص: N ساعة M دقيقة
    tot_h = int(total_watch_sec // 3600)
    tot_m = int((total_watch_sec % 3600) // 60)
    total_watch_str = f"{tot_h} ساعة {tot_m} دقيقة"

    # وقت الشهر
    m_h = int(month_sec // 3600)
    m_m = int((month_sec % 3600) // 60)
    month_watch_str = f"{m_h} ساعة {m_m} دقيقة"
    month_hours_val = round(month_sec / 3600.0, 1)

    # نسبة الإنجاز
    completion_pct = round((completed_count / total_items * 100), 1) if total_items > 0 else 0

    # أعلى 5 عناصر مرتبة بمجموع المشاهدة
    items_list.sort(key=lambda x: -x["watch_time"])
    top_5 = [{
        "title": x["title"],
        "pct": x["pct"],
        "last_seen": x["last_seen"],
        "watch_time_str": f"{int(x['watch_time']//3600)}س {int((x['watch_time']%3600)//60)}د" if x["watch_time"] >= 3600 else f"{int(x['watch_time']//60)} دقيقة"
    } for x in items_list[:5]]

    most_watched = top_5[0]["title"] if top_5 else "لا يوجد"

    return {
        "ok": True,
        "month_hours": month_hours_val,
        "month_hours_text": month_watch_str,
        "total_watch": total_watch_str,
        "top_items": top_5,
        "completion_pct": completion_pct,
        "most_watched": most_watched,
        "total_items": total_items,
        "completed_count": completed_count
    }


def get_suggest_data():
    st = load_state()
    pos_map = st.get("positions", {}) if isinstance(st.get("positions"), dict) else {}
    raw_hist = st.get("history", [])
    playlist = st.get("playlist", []) if isinstance(st.get("playlist"), list) else []

    all_items = []
    # من positions
    for k, v in pos_map.items():
        if isinstance(v, dict):
            rec = dict(v)
            rec.setdefault("url", k)
            all_items.append(rec)

    # من history
    if isinstance(raw_hist, list):
        for h in raw_hist:
            if isinstance(h, dict):
                all_items.append(dict(h))
    elif isinstance(raw_hist, dict):
        for k, h in raw_hist.items():
            if isinstance(h, dict):
                rec = dict(h)
                rec.setdefault("url", k)
                all_items.append(rec)

    # من playlist
    for p in playlist:
        if isinstance(p, dict):
            all_items.append(dict(p))

    series_map = {}

    for item in all_items:
        title = item.get("title") or item.get("name") or ""
        url = item.get("url") or item.get("raw") or ""
        base = item.get("series")
        ep_num = None
        if item.get("ep") and str(item.get("ep")).isdigit():
            ep_num = int(item.get("ep"))

        if not base or ep_num is None:
            extracted_base, extracted_ep = extract_series_info(title)
            if not base:
                base = extracted_base
            if ep_num is None:
                ep_num = extracted_ep

        if not base or ep_num is None:
            continue

        base = base.strip()
        if not base:
            continue

        if base not in series_map:
            series_map[base] = {
                "episodes": {},
                "last_url": url,
                "latest_ts": 0
            }

        s_entry = series_map[base]
        if url:
            s_entry["last_url"] = url

        ts = item.get("ts", 0) or 0
        ts_sec = (ts / 1000.0) if ts > 1e11 else float(ts)
        if ts_sec > s_entry["latest_ts"]:
            s_entry["latest_ts"] = ts_sec
            if url:
                s_entry["last_url"] = url

        pct = float(item.get("pct", 0) or 0)
        dur = float(item.get("dur", 0) or 0)
        pos = float(item.get("pos", 0) or 0)
        if dur > 0 and pct == 0:
            pct = round(pos / dur * 100, 1)

        ep_data = {
            "ep": ep_num,
            "title": title,
            "url": url,
            "pct": pct,
            "pos": pos,
            "dur": dur,
            "ts": ts_sec
        }

        # احتفظ بآخر سجل لكل رقم حلقة
        if ep_num not in s_entry["episodes"] or ts_sec > s_entry["episodes"][ep_num]["ts"]:
            s_entry["episodes"][ep_num] = ep_data

    suggestions = []
    for base, data in series_map.items():
        eps = data["episodes"]
        if not eps:
            continue

        # الحلقات التي تمت مشاهدتها
        watched_eps = [e for e in eps.values() if e["pct"] >= 5 or e["pos"] > 10 or (e["ts"] > 0 and e["pct"] > 0)]
        watched_count = len(watched_eps)
        if watched_count == 0:
            continue

        # آخر حلقة شوهدت
        last_watched = max(watched_eps, key=lambda x: (x["ts"], x["ep"]))

        # البحث عن حلقة لاحقة غير مكتملة
        subsequent_eps = [e for e in eps.values() if e["ep"] > last_watched["ep"]]
        if subsequent_eps:
            subsequent_eps.sort(key=lambda x: x["ep"])
            next_candidate = subsequent_eps[0]
            for se in subsequent_eps:
                if se["pct"] < 90:
                    next_candidate = se
                    break
            next_title = next_candidate["title"] or f"{base} - الحلقة {next_candidate['ep']}"
            next_url = next_candidate["url"] or data["last_url"]
            pct = next_candidate["pct"]
            next_ep = next_candidate["ep"]
        else:
            if last_watched["pct"] < 90 and last_watched["pos"] > 0:
                next_title = last_watched["title"] or f"{base} - الحلقة {last_watched['ep']}"
                next_url = last_watched["url"] or data["last_url"]
                pct = last_watched["pct"]
                next_ep = last_watched["ep"]
            else:
                next_ep = last_watched["ep"] + 1
                next_title = f"{base} — الحلقة {next_ep}"
                next_url = last_watched["url"] or data["last_url"]
                pct = 0

        suggestions.append({
            "base": base,
            "watched_count": watched_count,
            "next_title": next_title,
            "next_url": next_url,
            "pct": pct,
            "next_ep": next_ep,
            "last_ts": data["latest_ts"]
        })

    if not suggestions:
        return {"ok": False, "suggest": None, "base": None}

    suggestions.sort(key=lambda x: (x["last_ts"], x["watched_count"]), reverse=True)
    top = suggestions[0]
    return {
        "ok": True,
        "base": top["base"],
        "watched_count": top["watched_count"],
        "next_title": top["next_title"],
        "next_url": top["next_url"],
        "pct": top["pct"],
        "next_ep": top["next_ep"],
        "suggest": top
    }


# ---------------------------------------------------------------- handler
class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    timeout = 30

    def log_message(self, format, *args):
        try:
            logger.debug("%s - " + format, self.address_string(), *args)
        except Exception:
            pass

    def log_error(self, format, *args):
        try:
            logger.error("%s - " + format, self.address_string(), *args)
        except Exception:
            pass

    def handle(self):
        """معالجة الطلبات المتتالية عبر Keep-Alive مع كتم انقطاع العميل الطبيعي في البث."""
        self.close_connection = True
        try:
            self.handle_one_request()
            while not self.close_connection:
                self.handle_one_request()
        except (ConnectionResetError, ConnectionAbortedError, BrokenPipeError, TimeoutError, socket.timeout):
            pass
        except OSError as e:
            if getattr(e, "winerror", None) in (10053, 10054, 10038):
                pass
            else:
                logger.error("HTTP Handler OSError: %s", e, exc_info=True)
                raise
        except Exception as e:
            logger.error("HTTP Handler unhandled error: %s", e, exc_info=True)
            raise

    def _json(self, obj, code=200):
        data = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        try:
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
        except (ConnectionError, OSError):
            # العميل سكّر الاتصال (إغلاق التبويب/تخزين مؤقت) — سلوك طبيعي في بث الفيديو
            pass

    def _body(self):
        try:
            n = int(self.headers.get("Content-Length") or 0)
        except ValueError:
            self.close_connection = True
            raise ValueError("حجم الطلب غير صالح")
        if n < 0 or n > 10 * 1024 * 1024:
            self.close_connection = True
            raise ValueError("حجم الطلب يتجاوز الحد المسموح")
        if not n:
            return {}
        try:
            result = json.loads(self.rfile.read(n).decode("utf-8"))
        except (ValueError, UnicodeError):
            raise ValueError("بيانات الطلب غير صالحة") from None
        if not isinstance(result, dict):
            raise ValueError("بيانات الطلب يجب أن تكون كائناً")
        return result

    # ---------------- GET ----------------
    def do_GET(self):
        parsed = urllib.parse.urlparse(self.path)
        if parsed.path.startswith("/assets/"):
            name = parsed.path[len("/assets/"):]
            if not re.fullmatch(r"[A-Za-z0-9_.-]+", name) or not name.endswith((".js", ".css")):
                return self.send_error(404)
            file_path = os.path.join(ASSETS_DIR, name)
            if not os.path.isfile(file_path) or os.path.islink(file_path):
                return self.send_error(404)
            content_type = "application/javascript; charset=utf-8" if name.endswith(".js") else "text/css; charset=utf-8"
            if _i18n.wants_english():
                # على الأجهزة غير العربية تُخدَم الأصول بعد استبدال نصوص الواجهة بالإنجليزية
                try:
                    with open(file_path, encoding="utf-8", errors="ignore") as _fh:
                        _body = _i18n.localize(_fh.read()).encode("utf-8")
                    self.send_response(200)
                    self.send_header("Content-Type", content_type)
                    self.send_header("Content-Length", str(len(_body)))
                    self.end_headers()
                    self.wfile.write(_body)
                    return
                except (ConnectionError, OSError):
                    return
            return self._serve_path_ranged(file_path, content_type)
        if parsed.path.startswith("/epg-media/"):
            source = _resolve_epg_media(parsed.path[len("/epg-media/"):])
            if not source:
                return self.send_error(404)
            return self.serve_remux(source, known_ts=True)
        if parsed.path == "/":
            data = _page_html().encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Set-Cookie", "myplyr_t=" + API_TOKEN + "; Path=/; SameSite=Strict")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
        elif parsed.path.startswith("/hls/"):
            self.serve_hls(parsed.path[len("/hls/"):])
        elif parsed.path == "/episode":
            key = urllib.parse.parse_qs(parsed.query).get("key", [""])[0]
            ent = DL.get(key) or {}
            fp = ent.get("play_path") or ""
            if not (fp and os.path.isfile(fp)):
                cand = [os.path.join(os.path.join(CACHE_DIR, "episodes"), f)
                        for f in os.listdir(os.path.join(CACHE_DIR, "episodes"))
                        if f.startswith(key) and f.endswith(".play.mp4")] if os.path.isdir(os.path.join(CACHE_DIR, "episodes")) else []
                fp = cand[0] if cand else ""
            if not fp or not os.path.isfile(fp):
                self._json({"error": "الملف غير جاهز"}, 404)
                return
            self._serve_path_ranged(fp, "video/mp4")
        elif parsed.path.startswith("/remotehls/"):
            self.serve_remotehls(parsed.path[len("/remotehls/"):])
        elif parsed.path == "/remux":
            qs = urllib.parse.parse_qs(parsed.query)
            target = qs.get("url", [""])[0]
            aid = qs.get("aid", [""])[0]
            hid = qs.get("hid", [""])[0]
            self.serve_remux(target, aid=aid, hid=hid)
        elif parsed.path in ("/stream", "/proxy"):
            qs = urllib.parse.parse_qs(parsed.query)
            target = qs.get("url", [""])[0]
            hid = qs.get("hid", [""])[0]
            self.proxy_stream(target, hid=hid)
        elif parsed.path == "/file":
            values = urllib.parse.parse_qs(parsed.query)
            if values.get("job"):
                return self.serve_download_job(values["job"][0])
            self.serve_local(values.get("name", [""])[0])
        elif parsed.path == "/api/local_thumb":
            name = urllib.parse.parse_qs(parsed.query).get("name", [""])[0]
            t_name, t_path = get_thumb_for_file(name)
            if t_name and t_path and os.path.isfile(t_path):
                self.send_response(302)
                self.send_header("Location", f"/thumbs/{urllib.parse.quote(t_name)}")
                self.end_headers()
            else:
                self.send_error(404, "No thumbnail")
        elif parsed.path.startswith("/thumbs/"):
            t_name = urllib.parse.unquote(parsed.path[len("/thumbs/"):])
            t_path = os.path.join(THUMBS_DIR, os.path.basename(t_name))
            if not os.path.isfile(t_path):
                base = os.path.splitext(os.path.basename(t_name))[0]
                _, gen_path = get_thumb_for_file(base)
                if gen_path and os.path.isfile(gen_path):
                    t_path = gen_path
            if os.path.isfile(t_path):
                with open(t_path, "rb") as fh:
                    data = fh.read()
                self.send_response(200)
                self.send_header("Content-Type", "image/jpeg")
                self.send_header("Cache-Control", "public, max-age=86400")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)
            else:
                self.send_error(404)
        elif parsed.path == "/api/stats":
            return self._json(get_stats_data())
        elif parsed.path == "/api/suggest":
            return self._json(get_suggest_data())
        elif parsed.path == "/api/shutdown":
            if urllib.parse.parse_qs(parsed.query).get("t", [""])[0] != API_TOKEN:
                return self._json({"error": "unauthorized"}, 401)
            try:
                subprocess.run(["shutdown", "/s", "/t", "60"], check=False)
                return self._json({"ok": True})
            except Exception as e:
                return self._json({"ok": False, "error": str(e)})
        elif parsed.path == "/api/shutdown_cancel":
            try:
                subprocess.run(["shutdown", "/a"], check=False)
                return self._json({"ok": True})
            except Exception as e:
                return self._json({"ok": False, "error": str(e)})
        else:
            self.send_error(404)

    def serve_hls(self, name):
        fp = os.path.join(HLS_DIR, os.path.basename(name))
        if not os.path.isfile(fp):
            self.send_error(404)
            return
        ctype = "application/vnd.apple.mpegurl" if name.endswith(".m3u8") else "video/mp2t"
        with open(fp, "rb") as fh:
            data = fh.read()
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def _serve_path_ranged(self, fp, ctype="video/mp4"):
        """يخدم ملفاً محلياً كبيراً مع دعم Range وتدفق سريع عبر الاتصالات المستمرة (Keep-Alive)."""
        size = os.path.getsize(fp)
        rng = self.headers.get("Range")
        start, end = 0, size - 1
        if rng:
            m = re.match(r"bytes=(\d*)-(\d*)", rng)
            if m:
                if m.group(1):
                    start = int(m.group(1))
                if m.group(2):
                    end = min(size - 1, int(m.group(2)))
                else:
                    # تقييد الطلب المفتوح (16MB كحد أقصى للشريحة) لتمكين التوزيع السريع ومنع حجز خيط بايثون
                    end = min(size - 1, start + 16 * 1024 * 1024 - 1)
        if start > end or start >= size:
            self.send_response(416)
            self.send_header("Content-Range", "bytes */%d" % size)
            self.end_headers()
            return
        # دعم Persistent Keep-Alive لتجنب مصافحة TCP متكررة عند كل شريحة
        self.send_response(206 if rng else 200)
        self.send_header("Content-Type", ctype)
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(end - start + 1))
        if rng:
            self.send_header("Content-Range", "bytes %d-%d/%d" % (start, end, size))
        self.end_headers()
        with open(fp, "rb") as fh:
            fh.seek(start)
            remaining = end - start + 1
            try:
                while remaining > 0:
                    chunk = fh.read(min(1024 * 1024, remaining))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    remaining -= len(chunk)
            except (ConnectionResetError, ConnectionAbortedError, BrokenPipeError):
                pass
            except Exception:
                pass

    def serve_remotehls(self, rest):
        """يخدم ملفات HLS المحلية المولّدة من ffmpeg: /remotehls/<key>/<file>"""
        try:
            key, _, fname = rest.partition("/")
            if not key or not fname or "/" in fname or ".." in key or ".." in fname:
                self._json({"error": "bad path"}, 400)
                return
            path = os.path.join(_remotehls_dir(), key, fname)
            if not os.path.isfile(path):
                # القائمة قد تُطلب قبل جهوزها
                for _ in range(20):
                    if os.path.isfile(path):
                        break
                    time.sleep(0.25)
                if not os.path.isfile(path):
                    self._json({"error": "not ready"}, 404)
                    return
            if fname.endswith(".m3u8"):
                ctype = "application/vnd.apple.mpegurl"
            elif fname.endswith(".ts"):
                ctype = "video/mp2t"
            elif fname.endswith(".m4s"):
                ctype = "video/iso.segment"
            elif fname.endswith(".mp4"):
                ctype = "video/mp4"
            elif fname.endswith(".vtt"):
                ctype = "text/vtt; charset=utf-8"
            else:
                ctype = "application/octet-stream"
            data = b""
            if fname.endswith(".m3u8"):
                # ffmpeg يعيد كتابة القائمة كل مقطع — نقرأها كاملة لا ناقصة
                for _ in range(8):
                    try:
                        data = _read_shared(path)
                    except Exception:
                        data = b""
                    txt = data.decode("utf-8", "replace").strip()
                    last = [l for l in txt.splitlines() if l.strip()]
                    done = ("#EXT-X-ENDLIST" in txt) or (last and (last[-1].strip().endswith(".ts") or last[-1].strip().endswith(".m4s")))
                    if data and done:
                        break
                    time.sleep(0.12)
            else:
                data = _read_shared(path)
            self.send_response(200)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(data)
        except Exception:
            try:
                self._json({"error": "serve fail"}, 500)
            except Exception:
                pass

    def _episode_dead(self, url, headers=None):
        """فحص سريع للمصدر: يرجع (رسالة خطأ أو None، نوع الحاوية الحقيقي)."""
        head = b""
        try:
            req_headers = {"User-Agent": "MyPlyr/1.0", "Range": "bytes=0-4096"}
            req_headers.update(_lookup_stream_headers(url, extra=headers))
            rq = urllib.request.Request(url, headers=req_headers)
            with urllib.request.urlopen(rq, timeout=10) as r:
                head = r.read(4096)
        except urllib.error.HTTPError as e:
            if e.code in (401, 403):
                return (f"الحساب غير مصرح أو منتهي الصلاحية ({e.code})", "")
            return (f"السيرفر أعاد رمز ({e.code})", "")
        except Exception as e:
            return (f"تعذّر الاتصال ({str(e)[:40]})", "")
        if not head:
            return ("الحلقة رجعت فاضية من السيرفر", "")
        kind = ""
        if head[:1] == b"\x47":
            kind = "ts"
        elif head[:4] == b"\x1aE\xdf\xa3":
            kind = "mkv"
        elif head[:3] == b"FLV":
            kind = "flv"
        elif head[:4] == b"RIFF":
            kind = "avi"
        elif head[4:8] == b"ftyp":
            kind = "mp4"
        else:
            i = head.find(b"ftyp")
            if 0 < i <= 16:
                kind = "mp4"
        return (None, kind)

    def _resolve_stream_source(self, host, u, pw, pid, ptype, preferred_ext):
        """يفحص امتدادات متعددة (mkv, mp4, ts) لاختيار الامتداد الشغال وتحديد نوع الحاوية الحقيقي."""
        preferred_ext = (preferred_ext or "mp4").lower().strip(".")
        candidates = [preferred_ext]
        for e in ("mkv", "mp4", "ts"):
            if e not in candidates:
                candidates.append(e)

        path_type = "movie" if ptype == "vod" else "series"
        last_err = None
        for cand_ext in candidates:
            test_url = f"http://{host}/{path_type}/{u}/{pw}/{pid}.{cand_ext}"
            bad, kind = self._episode_dead(test_url)
            if not bad and kind:
                return (None, kind, test_url, cand_ext)
            if bad:
                last_err = bad
        # كحل احتياطي: نرجع أول امتداد
        default_url = f"http://{host}/{path_type}/{u}/{pw}/{pid}.{preferred_ext}"
        return (last_err, "", default_url, preferred_ext)

    def serve_remux(self, src, aid="", known_ts=False, hid="", headers=None):
        """يحوّل MKV/AVI (حاويات ما يفهمها WebView2) إلى fMP4 متدفق عبر ffmpeg بلا إعادة ترميز."""
        if not src.startswith("http://") and not src.startswith("https://"):
            self.send_error(400)
            return
        ff = find_ffmpeg() or provision_ffmpeg()
        if not ff:
            self._json({"error": "مشغّل الحلقات (ffmpeg) غير متوفر على هذا الجهاز وما قدرنا ننزّله — تحقق من الإنترنت"})
            return
        eff_hdrs = _lookup_stream_headers(src, hid=hid, extra=headers)
        # HEVC/MPEG2 ما يفكّها WebView2 ⇒ تحويل كامل؛ غير هيك: فيديو كما هو + صوت AAC معاد الترميز
        # (إعادة ترميز الصوت تحلّ مشكلة ADTS/ASC اللي بتفشل معها نسخ الصوت المباشر)
        codec = "" if known_ts else _source_vcodec(ff, src, headers=eff_hdrs)
        if codec in ("mpeg2video", "vc1", "msmpeg4v3", "mpeg4"):
            vopts, hw_opts = _probe_best_video_encoder(ff)
            vargs = hw_opts + vopts + ["-c:a", "aac", "-b:a", "160k"]
        elif "hevc" in codec.lower() or "h265" in codec.lower() or "hvc1" in codec.lower():
            vargs = ["-c:v", "copy", "-tag:v", "hvc1", "-c:a", "aac", "-b:a", "160k"]
        else:
            vargs = ["-c:v", "copy", "-c:a", "aac", "-b:a", "160k"]
        audio_map = f"0:{aid}" if str(aid).isdigit() else "0:a:0?"
        cmd = [ff, "-y", "-loglevel", "error"] + _ffmpeg_header_args(eff_hdrs, default_ua="MyPlyr/1.0") + ["-i", src,
               "-map", "0:v:0", "-map", audio_map] + vargs + [
               "-movflags", "frag_keyframe+empty_moov+default_base_moof",
               "-f", "mp4", "pipe:1"]
        self.close_connection = True
        proc = None
        try:
            proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                                    bufsize=1048576,
                                    creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
            self.send_response(200)
            self.send_header("Content-Type", "video/mp4")
            self.send_header("Cache-Control", "no-store")
            self.send_header("Connection", "close")
            self.end_headers()
            while True:
                chunk = proc.stdout.read(1048576)
                if not chunk:
                    break
                self.wfile.write(chunk)
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
            pass
        except Exception:
            pass
        finally:
            if proc and proc.poll() is None:
                try:
                    proc.kill()
                except Exception:
                    pass

    def serve_download_job(self, job_id):
        if not re.fullmatch(r"[0-9]{1,30}", str(job_id)):
            return self.send_error(404)
        with downloader._lock:
            job = downloader.jobs.get(str(job_id))
            if not job or job.status != "done":
                return self.send_error(404)
            path = downloader.final_path(job)
            if os.path.islink(path) or not os.path.isfile(path) or os.path.dirname(os.path.abspath(path)) != os.path.abspath(job.directory):
                return self.send_error(404)
        content_type = mimetypes.guess_type(path)[0] or "application/octet-stream"
        return self._serve_path_ranged(path, content_type)

    def serve_local(self, name):
        fp = os.path.join(get_downloads_dir(), os.path.basename(name))
        if not os.path.isfile(fp):
            self.send_error(404)
            return
        self._serve_path_ranged(fp, "video/mp4")

    def proxy_stream(self, target, hid=""):
        if not target or not (target.startswith("http://") or target.startswith("https://")):
            self.send_error(400)
            return
        headers = {"User-Agent": "VLC/3.0.0"}
        headers.update(_lookup_stream_headers(target, hid=hid))
        if self.headers.get("Range"):
            headers["Range"] = self.headers["Range"]
        up = None
        try:
            up = urllib.request.urlopen(urllib.request.Request(target, headers=headers), timeout=30)
        except urllib.error.HTTPError as e:
            # لا نمرّر صفحة خطأ HTML للمشغّل — نرجّع خطأ واضحاً بدل DEMUXER_ERROR
            try:
                self._json({"error": f"السيرفر رفض الطلب ({e.code}) — الحساب غالباً وصل حد الاتصالات المتزامنة",
                            "status": e.code}, 502)
            except Exception:
                pass
            return
        except Exception as e:
            self.send_error(502, str(e))
            return
        try:
            has_len = bool(up.headers.get("Content-Length") or up.headers.get("Content-Range"))
            if not has_len:
                self.close_connection = True
            self.send_response(up.status)
            sent_ct = False
            for h in ("Content-Type", "Content-Length", "Content-Range", "Accept-Ranges"):
                v = up.headers.get(h)
                if v:
                    self.send_header(h, v)
                    if h == "Content-Type":
                        sent_ct = True
            if not sent_ct:
                self.send_header("Content-Type", "video/mp4")
            self.end_headers()
            while True:
                chunk = up.read(1024 * 1024)
                if not chunk:
                    break
                self.wfile.write(chunk)
        except (ConnectionResetError, ConnectionAbortedError, BrokenPipeError):
            pass
        except Exception:
            pass
        finally:
            if up:
                try:
                    up.close()
                except Exception:
                    pass

    # ---------------- POST ----------------
    def do_POST(self):
        if self.headers.get("X-MyPlyr-Token") != API_TOKEN:
            self.close_connection = True
            return self._json({"error": "unauthorized"}, 401)
        try:
            body = self._body()
        except ValueError as exc:
            return self._json({"ok": False, "error": str(exc)}, 400)
        p = self.path
        for extension in (myplyr_cleanup, myplyr_epg, myplyr_backup, myplyr_updates):
            result = extension.handle_api(p, body, globals())
            if result is not None:
                return self._json(result)

        if p.startswith("/api/stremio/"):
            stremio_res = _handle_stremio_api(p, body)
            if stremio_res is not None:
                return self._json(stremio_res)

        if p.startswith("/api/sync/lan/"):
            lan_res = _handle_lan_sync_api(p, body)
            if lan_res is not None:
                return self._json(lan_res)

        if p.startswith("/api/trakt/"):
            trakt_res = _handle_trakt_api(p, body)
            if trakt_res is not None:
                return self._json(trakt_res)

        if p == "/api/fullscreen":
            want = body.get("on")
            w = WIN.get("ref")
            if w is None:
                return self._json({"ok": False, "error": "النافذة غير متاحة (وضع المتصفح)"})
            try:
                target = (not _FS["on"]) if want is None else bool(want)
                now = time.time()
                dropped = False
                if target != _FS["on"] and (now - _FS["t"]) > 0.7:
                    w.toggle_fullscreen()
                    _FS["on"] = target
                    _FS["t"] = now
                else:
                    dropped = target != _FS["on"]
                return self._json({"ok": True, "fullscreen": _FS["on"],
                                   "debounced": dropped})
            except Exception as e:                       # noqa: BLE001
                return self._json({"ok": False, "error": str(e)})

        if p == "/api/status":
            host = load_state().get("iptv_host")
            if not host:
                threading.Thread(target=get_working_host, daemon=True).start()
            return self._json({"iptv": host})

        if p == "/api/resolve":
            return self._json(resolve_link(body.get("url", ""), body.get("height") or ""))

        if p == "/api/best_download":
            info = ytdlp_resolve(body.get("url", ""))
            if "error" in info:
                return self._json(info)
            fmts = [f for f in (info.get("formats") or [])
                    if f.get("vcodec") not in (None, "none")
                    and f.get("acodec") not in (None, "none") and f.get("ext") == "mp4"]
            if not fmts:
                fmts = [f for f in (info.get("formats") or [])
                        if f.get("vcodec") not in (None, "none") and f.get("acodec") not in (None, "none")]
            if not fmts and info.get("url"):
                return self._json({"url": info["url"], "title": info.get("title")})
            if not fmts:
                return self._json({"error": "ما فيه صيغة قابلة للتحميل"})
            best = max(fmts, key=lambda f: (f.get("height") or 0, f.get("tbr") or 0))
            return self._json({"url": best["url"], "title": info.get("title")})

        if p == "/api/download_formats":
            # خيارات الجودة للتحميل من يوتيوب: فيديو (بدون صوت) بأحجام مختلفة + أفضل مسار صوت
            info = ytdlp_resolve(body.get("url", ""))
            if "error" in info:
                return self._json(info)
            fmts = info.get("formats") or []
            acands = [f for f in fmts if f.get("acodec") not in (None, "none")
                      and f.get("vcodec") in (None, "none") and f.get("url")]
            audio = max(acands, key=lambda f: (f.get("abr") or 0)) if acands else None
            seen, heights = set(), []
            for f in sorted(fmts, key=lambda x: -(x.get("height") or 0)):
                h = f.get("height") or 0
                if not h or h < 144 or f.get("vcodec") in (None, "none"):
                    continue
                if f.get("protocol", "") not in ("https", "http") and "https" not in str(f.get("protocol", "")):
                    continue
                if h in seen:
                    continue
                seen.add(h)
                heights.append(h)
            heights = heights[:12]
            return self._json({
                "title": info.get("title"),
                "heights": heights,
                "audio_url": (audio or {}).get("url", ""),
                "ffmpeg": have_ffmpeg(),
            })

        if p == "/api/pick_format":
            # إرجاع رابط فيديو بجودة محددة للتحميل
            info = ytdlp_resolve(body.get("url", ""))
            if "error" in info:
                return self._json(info)
            want = int(body.get("height") or 0)
            fmts = [f for f in (info.get("formats") or [])
                    if f.get("vcodec") not in (None, "none")
                    and f.get("acodec") in (None, "none")
                    and f.get("url") and f.get("protocol", "") in ("https", "http")]
            if want:
                under = [f for f in fmts if (f.get("height") or 0) <= want]
                pool = under or fmts
            else:
                pool = fmts
            avc = [f for f in pool if str(f.get("vcodec", "")).startswith("avc1")]
            cand_pool = avc or pool
            if not cand_pool:
                return self._json({"error": "ما لقيت صيغة مناسبة"})
            best = max(cand_pool, key=lambda f: ((f.get("height") or 0) <= (want or 9999),
                                                 f.get("height") or 0, f.get("tbr") or 0))
            return self._json({"url": best["url"], "title": info.get("title"),
                               "height": best.get("height")})

        if p in ("/api/save", "/api/progress"):
            st = load_state()
            url = body.get("url") or ""
            key = body.get("key") or ""
            pos_sec = float(body.get("pos", 0) or 0)
            dur_sec = float(body.get("dur", 0) or 0)
            now_ms = int(time.time() * 1000)

            pos_key = key
            if not pos_key:
                if "/series/" in url:
                    m = re.search(r'/series/[^/]+/[^/]+/(\d+)\.', url)
                    if m: pos_key = f"iptv:ep:{m.group(1)}"
                elif "/movie/" in url:
                    m = re.search(r'/movie/[^/]+/[^/]+/(\d+)\.', url)
                    if m: pos_key = f"iptv:vod:{m.group(1)}"
            if not pos_key:
                series = body.get("series")
                ep = body.get("ep")
                if series and ep:
                    pos_key = f"{series}|{ep}"
                elif url:
                    pos_key = url

            # نرفض تخزين الروابط المؤقتة كعناوين رئيسية في سجل المشاهدة
            is_temp = url.startswith("/remotehls/") or url.startswith("/stream?") or url.startswith("/proxy?") or url.startswith("/prep?") or url.startswith("/remux?")
            primary_key = pos_key if pos_key else (None if is_temp else url)

            if primary_key:
                rec = st.setdefault("positions", {}).setdefault(primary_key, {})
                rec.update({"title": body.get("title") or primary_key,
                            "pos": pos_sec, "dur": dur_sec, "ts": now_ms,
                            "key": primary_key, "orig": body.get("orig") or ""})
                if rec.get("dur"):
                    rec["pct"] = round(rec["pos"] / rec["dur"] * 100, 1)

            if pos_key and pos_sec > 0 and dur_sec > 0:
                spos = st.setdefault("sync_pos", {})
                spos[pos_key] = {
                    "pos": int(pos_sec * 1000),
                    "dur": int(dur_sec * 1000),
                    "ts": now_ms
                }
            save_state(st)
            if pos_key and pos_sec > 0:
                sync_schedule()
            return self._json({"ok": True})

        if p == "/api/history":
            st = load_state()
            pos_map = st.get("positions", {})
            watched_map = st.get("sync_watched", {})
            items = []
            for u, r in pos_map.items():
                if not isinstance(r, dict):
                    continue
                # استبعاد المسارات المؤقتة من سجل المشاهدة نهائياً
                if u.startswith("/remotehls/") or u.startswith("/stream?") or u.startswith("/proxy?") or u.startswith("/prep?") or u.startswith("/remux?"):
                    continue
                pct = r.get("pct", 0)
                title = r.get("title") or u
                is_watched = pct >= 90
                for wk in watched_map:
                    if wk in u or wk in title:
                        is_watched = True
                        break
                items.append({"url": u, "raw": u[5:] if u.startswith("link:") else u,
                              "key": r.get("key") or u,
                              "orig": r.get("orig") or "",
                              "title": title, "pos": r.get("pos"),
                              "dur": r.get("dur"), "pct": pct,
                              "watched": is_watched, "ts": r.get("ts", 0)})
            items.sort(key=lambda x: -x.get("ts", 0) if x.get("ts") else -(x.get("dur") or 0))
            return self._json({"items": items[:40]})

        if p == "/api/positions":
            return self._json(load_state().get("positions", {}))

        if p == "/api/clipboard":
            try:
                text = (body.get("text") or "")
                subprocess.run(
                    ["powershell", "-NoProfile", "-Command",
                     "[Console]::InputEncoding=[Text.Encoding]::UTF8;Set-Clipboard -Value ([Console]::In.ReadToEnd())"],
                    input=text.encode("utf-8"), capture_output=True, timeout=8,
                    creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
                return self._json({"ok": True})
            except Exception as ex:
                return self._json({"ok": False, "error": str(ex)})

        if p == "/api/ytdlp_status":
            st = load_state()
            info = check_ytdlp_update() or {}
            return self._json({
                "local": info.get("local") or st.get("ytdlp_version"),
                "remote": info.get("remote"),
                "update_available": bool(info.get("update_available")),
                "last_check": st.get("ytdlp_last_check"),
            })

        if p == "/api/ytdlp_update":
            res = download_ytdlp_update()
            return self._json(res)

        if p == "/api/delete":
            st = load_state()
            st.get("positions", {}).pop(body.get("url"), None)
            save_state(st)
            return self._json({"ok": True})

        if p == "/api/fav":
            st = load_state()
            old = st.get("favorites", {})
            new = body.get("fav", {})
            sf = st.setdefault("sync_fav", {})
            now = int(time.time() * 1000)
            for k, v in new.items():
                if k not in old:
                    sf[k] = {"n": v.get("name", k), "ts": now}
            for k in old:
                if k not in new:
                    sf[k] = {"rm": 1, "ts": now}
            st["favorites"] = new
            save_state(st)
            sync_schedule()
            return self._json({"ok": True})

        if p == "/api/get_fav":
            fav = load_state().get("favorites", {})
            # ترحيل المفاتيح القديمة movies_ → vod_
            mig = {}
            for k, v in fav.items():
                if k.startswith("movies_"):
                    mig["vod_" + k[7:]] = v
                else:
                    mig[k] = v
            return self._json({"fav": mig})

        if p == "/api/sync_watched":
            st = load_state()
            series = str(body.get("series") or "").strip()
            ep = str(body.get("ep") or "").strip()
            key = str(body.get("key") or "").strip()
            k = f"{series}|{ep}" if (series and ep) else key
            if k:
                st.setdefault("sync_watched", {})[k] = int(time.time() * 1000)
                save_state(st)
                sync_schedule()
                return self._json({"ok": True})
            return self._json({"error": "بيانات ناقصة"})

        if p == "/api/sync_state":
            st = load_state()
            return self._json({
                "on": False, "disabled": True,
                "last": st.get("sync_last"),
                "watched": st.get("sync_watched", {}),
                "fav_count": len(st.get("sync_fav", {})),
            })

        if p == "/api/sync_now":
            ok = sync_pull()
            ok2 = sync_push()
            st = load_state()
            st["sync_last"] = int(time.time())
            save_state(st)
            return self._json({"ok": ok or ok2, "last": st["sync_last"]})

        if p == "/api/sync_toggle":
            st = load_state()
            st["sync_on"] = not st.get("sync_on", True)
            save_state(st)
            if st["sync_on"]:
                sync_schedule()
            return self._json({"on": st["sync_on"]})

        if p == "/api/xtream":
            if body.get("list"):
                request_scope = _account_cache_scope(active_sub())
                kind = body["list"]
                if kind not in ("live", "movies", "series"):
                    return self._json({"error": "نوع قائمة غير صالح"}, 400)
                action = {"live": "get_live_streams", "movies": "get_vod_streams",
                          "series": "get_series"}[kind]
                cats = xtream_call({"live": "get_live_categories",
                                    "movies": "get_vod_categories",
                                    "series": "get_series_categories"}[kind])
                if isinstance(cats, dict) and cats.get("error"):
                    return self._json(cats)
                items = xtream_call(action)
                if isinstance(items, dict) and items.get("error"):
                    return self._json(items)
                if request_scope != _account_cache_scope(active_sub()):
                    return self._json({"error": "تغيّر الاشتراك؛ أعد فتح القائمة"})
                if kind == "live":
                    myplyr_epg.register_channels(items, globals())
                cmap = {str(c.get("category_id")): c.get("category_name", "") for c in cats}
                norm = []
                for i in items:
                    cid = str(i.get("category_id", ""))
                    norm.append({"id": i.get("stream_id") or i.get("series_id"),
                                 "name": i.get("name"), "cover": i.get("cover") or i.get("stream_icon") or "",
                                 "cat": cid,
                                 "epg_channel_id": i.get("epg_channel_id") or "",
                                 "tv_archive": i.get("tv_archive") or 0,
                                 "tv_archive_duration": i.get("tv_archive_duration") or 0,
                                 "ext": (i.get("container_extension") or "").lower()})
                cat_list = [{"id": c.get("category_id"), "name": c.get("category_name")} for c in cats]
                return self._json({"items": norm, "categories": cat_list,
                                   "host": load_state().get("iptv_host")})
            if body.get("diag"):
                return self._json(diag_info())
            if body.get("remux_check"):
                return self._json(remux_check(str(body["remux_check"])))
            if body.get("play"):
                pl = body["play"]
                host = get_working_host()
                if not host:
                    return self._json({"error": "لا يوجد سيرفر شغال — فعّل VPN وأعد المحاولة"})
                u, pw = get_creds()
                ptype = pl.get("type")
                pid = str(pl.get("id"))
                for_download = bool(pl.get("for_download"))
                if ptype == "live":
                    url = f"http://{host}/live/{u}/{pw}/{pid}.m3u8"
                    # بعض البانلات (some panels) تخدم TS خام على مسار .m3u8، وhls.js ما يقبله
                    # → نمرّره عبر ffmpeg إلى HLS محلي على /hls/index.m3u8
                    try:
                        rq = urllib.request.Request(url, headers={"User-Agent": "MyPlyr/1.0"})
                        head = urllib.request.urlopen(rq, timeout=10).read(64)
                    except Exception:
                        head = b""
                    if head and not head.lstrip().startswith(b"#EXTM3U"):
                        try:
                            start_hls(url, None)
                            url = "/hls/index.m3u8"
                        except Exception:
                            pass
                elif ptype == "vod":
                    ext = str(pl.get("ext") or "mp4").lower()
                    bad, kind, url, ext = self._resolve_stream_source(host, u, pw, pid, ptype, ext)
                    if bad and not kind:
                        return self._json({"error": bad})
                    if for_download:
                        orig_url = url
                    elif kind in ("mkv", "ts", "avi", "flv") or (ext not in BROWSER_EXTS and kind != "mp4"):
                        # نعتمد على الحاوية الحقيقية لا على الامتداد: البانل يسمّي MKV/TS باسم mp4
                        orig_url = url
                        res_hls = start_remote_hls(url)
                        if res_hls and res_hls.get("playlist"):
                            url = res_hls["playlist"]
                        else:
                            url = "/prep?orig=" + urllib.parse.quote(orig_url, safe="")
                else:
                    ext = str(pl.get("ext") or "mp4").lower()
                    bad, kind, url, ext = self._resolve_stream_source(host, u, pw, pid, ptype, ext)
                    if bad and not kind:
                        return self._json({"error": bad})
                    if for_download:
                        orig_url = url
                    elif kind in ("mkv", "ts", "avi", "flv") or (ext not in BROWSER_EXTS and kind != "mp4"):
                        orig_url = url
                        res_hls = start_remote_hls(url)
                        if res_hls and res_hls.get("playlist"):
                            url = res_hls["playlist"]
                        else:
                            try:
                                start_episode_download(orig_url)
                            except Exception:
                                pass
                            # المشغّل يفتح شاشة تجهيز: تنزيل متوازٍ ثم تحويل محلي (مدة كاملة + قفز)
                            url = "/prep?orig=" + urllib.parse.quote(orig_url, safe="")

                orig_url = locals().get("orig_url") or ""
                hls_res = locals().get("res_hls") if isinstance(locals().get("res_hls"), dict) else None
                pos_sec = 0
                st = load_state()
                try:
                    if str(url).startswith("http"):
                        st["last_play_url"] = str(url)
                        st["last_play_title"] = str(pl.get("title") or pid)
                        st["last_play_time"] = time.time()
                        save_state(st)
                except Exception:
                    pass
                pos_map = st.get("positions", {})
                sync_pos = st.get("sync_pos", {})
                key = f"iptv:{'ep' if ptype not in ('live', 'vod') else ptype}:{pid}"
                if key in sync_pos:
                    pos_sec = sync_pos[key].get("pos", 0) / 1000.0
                elif key in pos_map:
                    pos_sec = pos_map[key].get("pos", 0)
                elif url in pos_map:
                    pos_sec = pos_map[url].get("pos", 0)

                payload = {"url": url, "pos": pos_sec, "key": key, "orig": orig_url}
                if hls_res and hls_res.get("playlist"):
                    payload["pts_offset"] = hls_res.get("pts_offset")
                    payload["media_base_pts"] = hls_res.get("media_base_pts")
                return self._json(payload)
            if body.get("series_info"):
                d = xtream_call("get_series_info", {"series_id": body["series_info"]})
                if isinstance(d, dict) and d.get("error"):
                    return self._json(d)
                st = load_state()
                pos_map = st.get("positions", {})
                sync_pos = st.get("sync_pos", {})
                eps = d.get("episodes", {})
                for season in (eps.values() if isinstance(eps, dict) else []):
                    for ep in season:
                        k = "iptv:ep:" + str(ep.get("id"))
                        rec = pos_map.get(k, {})
                        srec = sync_pos.get(k, {})
                        p = rec.get("pos", 0)
                        pct = rec.get("pct", 0)
                        if srec and srec.get("ts", 0) >= rec.get("ts", 0):
                            spos = srec.get("pos", 0) / 1000.0
                            sdur = srec.get("dur", 0) / 1000.0
                            p = spos
                            pct = round(spos / sdur * 100, 1) if sdur > 0 else 0
                        ep["resumePos"] = p
                        ep["resumePct"] = pct
                return self._json({"info": d.get("info", {}), "episodes": eps})
            return self._json({"error": "bad request"})

        if p == "/api/download":
            return self._json(downloader.start(body.get("ytdlp_url") or body.get("url", ""), body.get("name", ""),
                                                audio_url=body.get("audio_url") or "",
                                                height=int(body.get("height") or 0),
                                                series=body.get("series", ""),
                                                ep=body.get("ep", "")))

        if p == "/api/downloads_status":
            return self._json({"items": downloader.listing(), "warning": downloader.persistence_error})

        if p == "/api/open_folder":
            try:
                directory = get_downloads_dir()
                if body.get("job"):
                    with downloader._lock:
                        job = downloader.jobs.get(str(body["job"]))
                        if not job:
                            return self._json({"error": "التحميل غير موجود"}, 404)
                        directory = job.directory
                os.startfile(directory)
                return self._json({"ok": True})
            except Exception as e:
                return self._json({"error": str(e)})

        if p == "/api/media_probe":
            return self._json(media_probe((body.get("url") or "").strip(), headers=body.get("headers")))

        if p == "/api/stream_info":
            return self._json(_ffmpeg_probe((body.get("url") or "").strip(), headers=body.get("headers")))

        if p == "/api/subs_extract":
            try:
                idx = int(body.get("index", -1))
            except Exception:                            # noqa: BLE001
                idx = -1
            return self._json(extract_subtitle((body.get("url") or "").strip(), idx))

        if p == "/api/speed_test":
            try:
                need = int(body.get("need_kbps") or 0)
            except Exception:                            # noqa: BLE001
                need = 0
            return self._json(speed_test((body.get("url") or "").strip(), need))

        if p == "/api/subs_online":
            return self._json(subs_online(body.get("title") or "", body.get("season") or "",
                                          body.get("ep") or "", body.get("lang") or "ar"))

        if p == "/api/subs_fetch_srt":
            return self._json(subs_fetch_srt(body.get("url") or ""))

        if p == "/api/subs_status":
            return self._json(subtitle_status((body.get("key") or "").strip()))

        if p == "/api/sub_auto_sync":
            try:
                mx = int(body.get("max_seconds") or 600)
            except Exception:                            # noqa: BLE001
                mx = 600
            return self._json(sub_auto_sync((body.get("url") or "").strip(),
                                            body.get("vtt") or "",
                                            max_seconds=max(30, min(3600, mx))))

        if p == "/api/sub_merge":
            return self._json(sub_merge((body.get("url") or "").strip(),
                                        body.get("vtt") or "",
                                        (body.get("lang") or "ara").strip()[:8]))

        if p == "/api/settings_get":
            st = load_state()
            pay = subs_payload(st)
            cur = active_sub(st)
            return self._json(dict({
                "downloads_dir": get_downloads_dir(),
                "iptv_user": cur.get("user") or IPTV_USER,
                "iptv_pass": "", "has_iptv_pass": bool(cur.get("pass") or IPTV_PASS),
                "iptv_host": cur.get("host") or st.get("iptv_host"),
                "version": APP_VERSION,
                "app_name": APP_NAME,
                "log_file": LOG_FILE,
            }, **pay))

        if p == "/api/open_logs":
            try:
                if os.path.exists(LOGS_DIR):
                    if sys.platform == "win32":
                        os.startfile(LOGS_DIR)
                    else:
                        subprocess.Popen(["xdg-open", LOGS_DIR])
                return self._json({"ok": True})
            except Exception as e:
                return self._json({"ok": False, "error": str(e)})

        if p == "/api/subs_get":
            return self._json(subs_payload())

        if p == "/api/subs_save":
            name = (body.get("name") or "").strip()
            u = (body.get("user") or "").strip()
            pw = (body.get("pass") or "").strip()
            host_in = clean_host(body.get("host"))
            if not u or not pw:
                return self._json({"error": "اسم المستخدم وكلمة السر مطلوبان"})
            st = load_state()
            subs = get_subs(st)
            idx = body.get("index")
            idx = idx if isinstance(idx, int) and 0 <= idx < len(subs) else None
            cands = []
            if host_in:
                cands.append(host_in)
                if ":" not in host_in:
                    cands.append(host_in + ":80")
            elif idx is not None:
                cands += [h for h in (subs[idx].get("hosts") or []) if h not in cands]
                if subs[idx].get("host") and subs[idx]["host"] not in cands:
                    cands.insert(0, subs[idx]["host"])
            else:
                cands += DEFAULT_HOSTS
            ok_host = None
            for h in cands:
                r = probe_host(h, user=u, password=pw)
                if r and r.get("auth"):
                    ok_host = h
                    break
            if not ok_host:
                return self._json({"error": "ما رد أي سيرفر على هذه البيانات — تأكد من الاسم/الباس/السيرفر أو فعّل VPN"})
            entry = {"name": name or (subs[idx].get("name") if idx is not None else "") or "اشتراك " + str(len(subs) + 1),
                     "user": u, "pass": pw, "host": ok_host, "hosts": cands}
            if idx is None:
                subs.append(entry)
                idx = len(subs) - 1
            else:
                subs[idx] = entry
            st["iptv_subs"] = subs
            st["iptv_active"] = idx
            st["iptv_host"], st["iptv_user"], st["iptv_pass"] = ok_host, u, pw
            save_state(st)
            with _cache_lock:
                _api_cache.clear()
            pay = subs_payload()
            pay.update({"ok": True, "host": ok_host, "name": entry["name"]})
            return self._json(pay)

        if p == "/api/subs_activate":
            st = load_state()
            subs = get_subs(st)
            try:
                idx = int(body.get("index"))
            except (TypeError, ValueError):
                return self._json({"error": "رقم اشتراك غير صالح"})
            if not (0 <= idx < len(subs)):
                return self._json({"error": "الاشتراك غير موجود"})
            st["iptv_active"] = idx
            cur = subs[idx]
            st["iptv_host"] = cur.get("host") or ""
            st["iptv_user"] = cur.get("user") or IPTV_USER
            st["iptv_pass"] = cur.get("pass") or IPTV_PASS
            save_state(st)
            with _cache_lock:
                _api_cache.clear()
            host = get_working_host()
            pay = subs_payload()
            pay.update({"ok": True, "name": cur.get("name") or "اشتراك",
                        "host": host or cur.get("host") or ""})
            if not host:
                pay["warning"] = "الاشتراك محفوظ لكن ما وصلنا لسيرفر شغال الآن (قد يحتاج VPN)"
            return self._json(pay)

        if p == "/api/subs_delete":
            st = load_state()
            subs = get_subs(st)
            try:
                idx = int(body.get("index"))
            except (TypeError, ValueError):
                return self._json({"error": "رقم اشتراك غير صالح"})
            if len(subs) <= 1:
                return self._json({"error": "لازم يبقى اشتراك واحد على الأقل"})
            if not (0 <= idx < len(subs)):
                return self._json({"error": "الاشتراك غير موجود"})
            cur = active_index(st)
            gone_name = str(subs[idx].get("name") or "").strip().lower()
            subs.pop(idx)
            st["iptv_subs"] = subs
            preset_names = {p["name"].strip().lower() for p in _default_subs({})}
            if gone_name in preset_names:
                dead = list(st.get("iptv_deleted_presets") or [])
                if gone_name not in dead:
                    dead.append(gone_name)
                st["iptv_deleted_presets"] = dead
            if cur >= len(subs):
                cur = len(subs) - 1
            elif cur > idx:
                cur -= 1
            st["iptv_active"] = cur
            save_state(st)
            with _cache_lock:
                _api_cache.clear()
            pay = subs_payload()
            pay["ok"] = True
            return self._json(pay)

        if p == "/api/pick_folder":
            try:
                import webview
                res = webview.windows[0].create_file_dialog(webview.FOLDER_DIALOG)
                if res and len(res):
                    st = load_state()
                    st["downloads_dir"] = res[0]
                    save_state(st)
                    get_downloads_dir()
                    return self._json({"dir": res[0]})
                return self._json({})
            except Exception as e:
                return self._json({"error": str(e)})

        if p == "/api/creds_save":
            u, pw = body.get("user", "").strip(), body.get("pass", "").strip()
            if not u or not pw:
                return self._json({"error": "بيانات ناقصة"})
            old = load_state().get("iptv_host")
            ok_host = None
            tried = ([old] if old else []) + [h for h in DEFAULT_HOSTS if h != old]
            for h in tried:
                r = probe_host(h, user=u, password=pw)
                if r and r.get("auth"):
                    ok_host = h
                    break
            if not ok_host:
                return self._json({"error": "ما قبّل البيانات ولا سيرفر رد — تأكد منها أو فعّل WARP"})
            st = load_state()
            st["iptv_user"], st["iptv_pass"], st["iptv_host"] = u, pw, ok_host
            subs = get_subs(st)
            i = active_index(st)
            if i < len(subs):
                subs[i]["user"], subs[i]["pass"], subs[i]["host"] = u, pw, ok_host
                st["iptv_subs"] = subs
            save_state(st)
            with _cache_lock:
                _api_cache.clear()
            return self._json({"ok": True, "host": ok_host})

        if p == "/api/host_switch":
            host = get_working_host(force=True)
            if host:
                with _cache_lock:
                    _api_cache.clear()
                return self._json({"host": host})
            return self._json({"error": "no host"})

        if p == "/api/history_clear":
            st = load_state()
            st["positions"] = {}
            save_state(st)
            return self._json({"ok": True})

        if p == "/api/dl_action":
            return self._json(downloader.action(body.get("id"), body.get("act")))

        if p == "/api/stop":
            kill_all_streams()
            return self._json({"ok": True})

        if p == "/api/save_snapshot":
            img_data = body.get("image", "")
            title = body.get("title", "snapshot").strip()
            note = body.get("note", "").strip()
            safe_title = re.sub(r'[<>:"/\\|?*]+', "_", title)[:60].strip() or "snapshot"
            safe_note = re.sub(r'[<>:"/\\|?*]+', "_", note)[:30].strip()
            snap_dir = os.path.join(get_downloads_dir(), "MyPlyr Snapshots")
            os.makedirs(snap_dir, exist_ok=True)
            time_str = time.strftime("%H-%M-%S")
            if safe_note:
                fname = f"{safe_title}-{safe_note}-{time_str}.png"
            else:
                fname = f"{safe_title}-{time_str}.png"
            fpath = os.path.join(snap_dir, fname)
            if "," in img_data:
                img_data = img_data.split(",", 1)[1]
            try:
                raw = base64.b64decode(img_data)
                with open(fpath, "wb") as fh:
                    fh.write(raw)
                try:
                    os.startfile(snap_dir)
                except Exception:
                    pass
                return self._json({"ok": True, "path": fpath, "name": fname})
            except Exception as e:
                return self._json({"ok": False, "error": str(e)})

        if p == "/api/playlist_get":
            st = load_state()
            return self._json({"items": st.get("playlist", [])})

        if p == "/api/playlist_set":
            st = load_state()
            st["playlist"] = body.get("items", [])
            save_state(st)
            return self._json({"ok": True})

        if p == "/api/local_files":
            d = get_downloads_dir()
            items = []
            if os.path.isdir(d):
                for fn in sorted(os.listdir(d)):
                    fp = os.path.join(d, fn)
                    if os.path.isfile(fp) and fn.lower().endswith((".mp4", ".mkv", ".webm", ".avi", ".ts", ".mov", ".m4v")):
                        safe_base = re.sub(r'[<>:"/\\|?*]+', "_", os.path.splitext(fn)[0])
                        items.append({
                            "name": fn,
                            "size": os.path.getsize(fp),
                            "thumb": f"/thumbs/{urllib.parse.quote(safe_base)}.jpg"
                        })
            return self._json({"items": items})

        if p == "/api/stats":
            return self._json(get_stats_data())

        if p == "/api/suggest":
            return self._json(get_suggest_data())

        if p == "/api/shutdown":
            try:
                subprocess.run(["shutdown", "/s", "/t", "60"], check=False)
                return self._json({"ok": True})
            except Exception as e:
                return self._json({"ok": False, "error": str(e)})

        if p == "/api/shutdown_cancel":
            try:
                subprocess.run(["shutdown", "/a"], check=False)
                return self._json({"ok": True})
            except Exception as e:
                return self._json({"ok": False, "error": str(e)})

        if p == "/api/episode_progress":
            src = unwrap_local_url(body.get("url") or "")
            if not src.startswith("http"):
                return self._json({"error": "رابط غير صالح"})
            start_episode_download(src)
            path, key = _dl_target(src)
            ent = DL.get(key) or {}
            total = ent.get("total") or 0
            got = ent.get("bytes") or 0
            pct = int(min(100, round(100.0 * got / total))) if total else 0
            out = {"key": key, "bytes": got, "total": total, "percent": pct,
                   "done": bool(ent.get("done")), "error": ent.get("error") or "",
                   "phase": ent.get("phase") or "downloading", "hls_done": False,
                   "hls_ready_seconds": 0}
            if ent.get("phase") == "converting":
                pct2 = 0
                try:
                    pg = (ent.get("path") or "") + ".play.mp4.prog"
                    txtp = _read_shared(pg).decode("utf-8", "replace")
                    us = re.findall(r"out_time_us=(\d+)", txtp) or re.findall(r"out_time_ms=(\d+)", txtp)
                    if us:
                        tot = _probe_duration(src) or 0
                        if tot > 0:
                            pct2 = int(min(99, float(us[-1]) / 1e6 / tot * 100))
                except Exception:
                    pass
                out["convert_percent"] = pct2
            if ent.get("phase") == "ready" and ent.get("play_path"):
                out["url"] = "/episode?key=" + key
            return self._json(out)

        if p == "/api/remotehls_progress":
            key = str(body.get("key") or "")
            if not re.fullmatch(r"[0-9a-fA-F]{12}", key):
                return self._json({"error": "invalid key"})
            d = os.path.join(_remotehls_dir(), key)
            ready = 0.0
            endlist = False
            segs = 0
            try:
                m3 = os.path.join(d, "index.m3u8")
                if os.path.isfile(m3):
                    txt = _read_shared(m3).decode("utf-8", "replace")
                    endlist = "#EXT-X-ENDLIST" in txt
                    ready = sum(float(x) for x in re.findall(r"#EXTINF:([0-9.]+)", txt))
                if os.path.isdir(d):
                    segs = len([f for f in os.listdir(d) if f.endswith(".ts") or f.endswith(".m4s")])
            except Exception:
                pass
            ent = REMUX_HLS_PROCS.get(key) or {}
            total = _probe_duration(ent.get("src", "")) if ent.get("src") else 0.0
            alive = False
            rc = None
            if ent:
                try:
                    rc = ent["proc"].poll()
                    alive = rc is None
                except Exception:
                    pass
            pct = int(min(100, round(100 * ready / total))) if total else 0
            return self._json({"ready_seconds": round(ready, 1), "total_seconds": round(total, 1),
                               "percent": pct, "endlist": endlist, "segments": segs,
                               "alive": alive, "rc": rc})

        if p == "/api/remotehls_resume":
            key = str(body.get("key") or "")
            if not re.fullmatch(r"[0-9a-fA-F]{12}", key):
                return self._json({"error": "invalid key"})
            start = int(float(body.get("start") or 0))
            ent = REMUX_HLS_PROCS.get(key) or {}
            src = ent.get("src") or ""
            aid = str(ent.get("aid") or "").strip()
            hdrs = ent.get("headers") or None
            if not src:
                return self._json({"error": "لا أعرف مصدر هذه الحلقة — أعد فتحها"})
            res = start_remote_hls(src, start=max(0, start - 2), force=True, aid=aid, headers=hdrs)
            res["resumed_from"] = max(0, start - 2)
            return self._json(res)

        if p == "/api/remotehls_status":
            key = str(body.get("key") or "")
            if not re.fullmatch(r"[0-9a-fA-F]{12}", key):
                return self._json({"error": "invalid key"})
            if not key:
                return self._json({"error": "no key"})
            d = os.path.join(_remotehls_dir(), key)
            info = {"key": key, "dir": d, "segments": 0, "endlist": False, "alive": False,
                    "rc": None, "log": ""}
            try:
                files = os.listdir(d)
                info["segments"] = len([f for f in files if f.endswith(".ts")])
                m3 = os.path.join(d, "index.m3u8")
                if os.path.isfile(m3):
                    txt = _read_shared(m3).decode("utf-8", "replace")
                    info["endlist"] = "#EXT-X-ENDLIST" in txt
                lg = os.path.join(d, "ff.log")
                if os.path.isfile(lg):
                    info["log"] = open(lg, "r", encoding="utf-8", errors="replace").read()[-600:]
            except Exception:
                pass
            ent = REMUX_HLS_PROCS.get(key)
            if ent:
                try:
                    rc = ent["proc"].poll()
                    info["alive"] = rc is None
                    info["rc"] = rc
                except Exception:
                    pass
            return self._json(info)

        if p == "/api/probe":
            try:
                tgt = str(body.get("url") or "")
                if tgt.startswith("/remux") or tgt.startswith("/stream") or tgt.startswith("/proxy"):
                    tgt = unwrap_local_url(tgt)
                if not tgt.startswith("http"):
                    return self._json({"ok": False, "error": "رابط غير صالح"})
                h = self
                req_hdrs = _lookup_stream_headers(tgt, extra=body.get("headers"))
                bad, kind = h._episode_dead(tgt, headers=req_hdrs)
                status = 0
                try:
                    probe_hdrs = {"User-Agent": "MyPlyr/1.0", "Range": "bytes=0-2048"}
                    probe_hdrs.update(req_hdrs)
                    rq = urllib.request.Request(tgt, headers=probe_hdrs)
                    with urllib.request.urlopen(rq, timeout=15) as r:
                        status = r.status
                except urllib.error.HTTPError as he:
                    status = he.code
                except Exception:
                    status = 0
                return self._json({"ok": bad is None, "error": bad or "", "status": status, "kind": kind})
            except Exception as e:
                return self._json({"ok": False, "error": str(e)[:120]})

        if p == "/api/remotehls":
            try:
                tgt = unwrap_local_url(str(body.get("url") or ""))
                aid = str(body.get("aid") or "").strip()
                hdrs = body.get("headers") if isinstance(body.get("headers"), dict) else None
                if not tgt.startswith("http") and not os.path.isfile(tgt):
                    return self._json({"error": "رابط غير صالح"})
                res = start_remote_hls(tgt, aid=aid, headers=hdrs)
                return self._json(res)
            except Exception as e:
                return self._json({"error": str(e)[:150]})

        if p == "/api/remotehls_subs":
            # v7.17: حالة ترجمة الحلقة المحوّلة (subs.vtt يُستخرج بنفس اتصال التحويل)
            key = str(body.get("key") or "").strip()
            if not key or "/" in key or "\\" in key or ".." in key or len(key) > 24:
                return self._json({"error": "مفتاح غير صالح"})
            sdir = os.path.join(_remotehls_dir(), key)
            vtt = os.path.join(sdir, "subs.vtt")
            running = False
            with _remux_procs_lock:
                _ent = REMUX_HLS_PROCS.get(key) or {}
                _pr = _ent.get("proc")
                running = bool(_pr and _pr.poll() is None)
            pts_offset, media_base_pts = _remotehls_pts_info(key) if os.path.isdir(sdir) else (None, None)
            if os.path.isfile(vtt) and os.path.getsize(vtt) > 16:
                try:
                    txt = _read_shared(vtt).decode("utf-8", "replace")
                except Exception:                             # noqa: BLE001
                    txt = ""
                if txt.count("-->") >= 1:
                    return self._json({"ok": True, "state": "ready", "vtt": txt, "growing": running,
                                       "pts_offset": pts_offset, "media_base_pts": media_base_pts})
            if running:
                return self._json({"ok": True, "state": "pending",
                                   "pts_offset": pts_offset, "media_base_pts": media_base_pts})
            return self._json({"ok": True, "state": "none",
                               "pts_offset": pts_offset, "media_base_pts": media_base_pts})

        if p == "/api/plog":
            try:
                lines = [str(x)[:300] for x in (body.get("lines") or [])][-60:]
                st = load_state()
                st["player_log"] = lines
                save_state(st)
            except Exception:
                pass
            return self._json({"ok": True})

        if p == "/api/selftest":
            return self._json(selftest_play())

        if p == "/api/diag":
            return self._json(diag_info())

        if p == "/api/remux_check":
            return self._json(remux_check(str(body.get("remux_check") or "")))

        return self._json({"error": "unknown"}, 404)


class QuietThreadingHTTPServer(ThreadingHTTPServer):
    daemon_threads = True

    def handle_error(self, request, client_address):
        """كتم أخطاء انقطاع الاتصال الطبيعية عند قفل المتصفح أو إنهاء الـ buffer."""
        exc_type, exc_val, _ = sys.exc_info()
        if exc_type in (ConnectionResetError, ConnectionAbortedError, BrokenPipeError, TimeoutError, socket.timeout):
            return
        if isinstance(exc_val, OSError) and getattr(exc_val, "winerror", None) in (10053, 10054, 10038):
            return
        super().handle_error(request, client_address)


# ---------------------------------------------------------------- main
def run_server():
    # حضّر ffmpeg بالخلفية إذا الجهاز ما عنده (لازم لتشغيل MKV والقنوات TS)
    if not find_ffmpeg():
        threading.Thread(target=provision_ffmpeg, daemon=True).start()
    threading.Thread(target=_cleanup_episodes, daemon=True).start()
    server = QuietThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    server.serve_forever()


def instance_alive():
    """هل في نسخة شغالة أصلاً على نفس المنفذ؟ (منع فتح نسخة ثانية/ثالثة)"""
    try:
        with socket.create_connection(("127.0.0.1", PORT), timeout=1.5):
            return True
    except OSError:
        return False


def _strip_zone_marks(root: str) -> int:
    """Remove the Mark-of-the-Web (NTFS stream `Zone.Identifier`) from every file in the app folder.

    Windows tags every file that came out of a downloaded .zip. .NET then refuses to load
    `_internal/pythonnet/runtime/Python.Runtime.dll`, which surfaces as
        RuntimeError: Failed to resolve Python.Runtime.Loader.Initialize
    and the app dies before it can draw a window (a black window flashes and closes).
    Deleting the stream makes the very same package run — no need to unblock the zip by hand.
    """
    if os.name != "nt":
        return 0
    debug = os.path.join(root, "startup-debug.log")

    def _log(msg: str) -> None:
        try:
            with open(debug, "a", encoding="utf-8") as fh:
                fh.write(msg + "\n")
                fh.flush()
        except Exception:                                # noqa: BLE001
            pass

    try:
        delete = ctypes.windll.kernel32.DeleteFileW
    except Exception as e:                               # noqa: BLE001 - never block startup
        _log("ctypes unavailable: %r" % (e,))
        return 0

    _log("strip start root=%s" % root)
    removed = failed = seen = 0
    exts = {".dll", ".exe", ".pyd", ".json", ".xml", ".config", ".manifest"}
    for base, _dirs, files in os.walk(root):
        for name in files:
            ext = os.path.splitext(name)[1].lower()
            if ext not in exts:
                continue
            path = os.path.join(base, name)
            seen += 1
            try:
                if os.path.exists(path + ":Zone.Identifier"):
                    if delete(path + ":Zone.Identifier"):
                        removed += 1
                    else:
                        failed += 1
                        _log("could not unblock: %s" % path)
            except Exception as e:                       # noqa: BLE001
                failed += 1
                _log("error on %s: %r" % (path, e))
    _log("strip done seen=%d removed=%d failed=%d" % (seen, removed, failed))
    return removed


def main():
    logger.info(f"Starting {APP_NAME} v{APP_VERSION} (pid={os.getpid()}, exe={sys.executable})")
    # أول شي: نشيل علامة «نزل من الإنترنت» قبل أي تحميل لـ.NET/pythonnet
    if getattr(sys, "frozen", False):
        try:
            n = _strip_zone_marks(_EXE_DIR)
            logger.info(f"[startup] cleared the internet mark from {n} file(s)")
            print(f"[startup] cleared the internet mark from {n} file(s)", flush=True)
        except Exception as e:                            # noqa: BLE001
            logger.warning(f"[startup] zone-mark cleanup skipped: {e}")
            print(f"[startup] zone-mark cleanup skipped: {e}", flush=True)

    # تفعيل تسريع العتاد (GPU) وفك ترميز HEVC/4K ومنع خنق الأداء على ويندوز 11
    gpu_args = (
        "--enable-features=VaapiVideoDecoder,PlatformHEVCDecoderSupport "
        "--ignore-gpu-blocklist "
        "--enable-gpu-rasterization "
        "--enable-zero-copy "
        "--enable-hardware-overlays "
        "--disable-features=UseEcoQoSForBackgroundProcess "
        "--enable-accelerated-video-decode"
    )
    existing_args = os.environ.get("WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS", "")
    os.environ["WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS"] = f"{existing_args} {gpu_args}".strip()

    cli_stremio_url = _extract_cli_stremio_url(sys.argv[1:])
    if cli_stremio_url:
        _set_pending_stremio_url(cli_stremio_url)

    # حماية من فتح نسخ متعددة: كل ضغطة زائدة على الأيقونة أثناء الإقلاع
    # كانت تفتح نسخة كاملة إضافية (كل نسخة = عمليتان + محاولة ربط نفس المنفذ).
    if instance_alive():
        return
    import webview
    threading.Thread(target=ytdlp_autocheck_worker, daemon=True).start()
    threading.Thread(target=sync_periodic_worker, daemon=True).start()
    t = threading.Thread(target=run_server, daemon=True)
    t.start()
    time.sleep(0.4)
    sync_schedule()  # مزامنة أولية عند الفتح
    start_url = f"http://127.0.0.1:{PORT}"
    if cli_stremio_url:
        start_url += "/?stremio_install=" + urllib.parse.quote(cli_stremio_url, safe="")
    try:
        w = webview.create_window(f"{APP_NAME} v{APP_VERSION}", start_url,
                                  width=1280, height=800, min_size=(900, 600))
        WIN["ref"] = w
        w.events.closing += _cleanup_all_child_processes
        logger.info(f"Window created: {APP_NAME} v{APP_VERSION} -> {start_url}")
        webview.start()
    except Exception as e:                                # noqa: BLE001
        # لو الواجهة الأصلية فشلت (pythonnet/.NET/WebView2 ناقص على الجهاز) — منخلي البرنامج يشتغل
        # بنفس الواجهة داخل المتصفح الافتراضي بدل ما يموت ويطلّع شاشة سودة.
        logger.exception("window backend failed: %s", e)
        print(f"[startup] window backend failed: {e}", file=sys.stderr)
        print(f"[startup] opening the app in the default browser instead: {start_url}")
        try:
            webbrowser.open(start_url)
        except Exception as e2:                           # noqa: BLE001
            logger.exception("could not open a browser either: %s", e2)
            print(f"[startup] could not open a browser either: {e2}", file=sys.stderr)
        print("[startup] keep this window open. Ctrl+C to quit.")
        try:
            while t.is_alive():
                time.sleep(1.0)
        except KeyboardInterrupt:
            pass
    finally:
        _cleanup_all_child_processes()


if __name__ == "__main__":
    main()
