"""Persistent, resumable downloads without importing or starting the application.

Integration: downloader = create_downloader(Downloader, DownloadJob, globals()).
The base class supplies the existing provider-aware _open_stream implementation.
"""
from __future__ import annotations

import base64
import http.client
import json
import os
import re
import subprocess
import threading
import time
import unicodedata
import urllib.error
import urllib.parse
import uuid
from pathlib import Path


_SAFE_YTDLP_SUB_LANGS = "ar,ara,ar-.*,en,eng,en-.*,-live_chat"

_MEDIA_EXTENSIONS = {".mp4", ".mkv", ".avi", ".webm", ".mp3", ".ts", ".mov", ".m4v",
                     ".m4a", ".aac", ".ogg", ".opus", ".flac", ".wav", ".mpeg", ".mpg"}
_RESERVED = re.compile(r"^(?:CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])(?:[ .]|$)", re.I)
_BAD_NAME = re.compile(r'[<>:"/\\|?*\x00-\x1f\x7f-\x9f\u202a-\u202e\u2066-\u2069]')
_RANGE = re.compile(r"^bytes ([0-9]+)-([0-9]+)/([0-9]+|\*)$", re.I)
_METADATA_LIMIT = 16 * 1024 * 1024
_JOB_LIMIT = 2000
_CTRL_HEADER_RE = re.compile(r"[\x00-\x1f\x7f]")
_ALLOWED_DOWNLOAD_HEADERS = {
    "user-agent": "User-Agent",
    "referer": "Referer",
    "origin": "Origin",
    "cookie": "Cookie",
    "authorization": "Authorization",
    "accept": "Accept",
    "accept-language": "Accept-Language",
    "x-requested-with": "X-Requested-With",
}


def _sanitize_request_headers(raw_headers):
    if not isinstance(raw_headers, dict):
        return {}
    clean = {}
    for k, v in raw_headers.items():
        if k is None or v is None:
            continue
        name = _CTRL_HEADER_RE.sub("", str(k)).strip().lower()
        canonical = _ALLOWED_DOWNLOAD_HEADERS.get(name)
        if not canonical:
            continue
        val = _CTRL_HEADER_RE.sub("", str(v)).strip()
        if not val:
            continue
        clean[canonical] = val[:4096]
        if len(clean) >= 16:
            break
    return clean


def _url(value):
    if not isinstance(value, str) or not value or len(value) > 32768:
        raise ValueError("رابط التحميل غير صالح")
    parsed = urllib.parse.urlsplit(value)
    if parsed.scheme not in ("http", "https") or not parsed.hostname or any(ord(c) < 32 for c in value):
        raise ValueError("رابط التحميل غير صالح")
    return value


def _safe_name(name, url=""):
    value = unicodedata.normalize("NFC", str(name or "تحميل"))
    value = _BAD_NAME.sub("_", value).strip(" .") or "تحميل"
    if _RESERVED.match(value):
        value = "_" + value
    stem, ext = os.path.splitext(value)
    if ext.lower() not in _MEDIA_EXTENSIONS:
        source_ext = os.path.splitext(urllib.parse.urlsplit(url).path)[1].lower()
        ext = source_ext if source_ext in _MEDIA_EXTENSIONS else ".mp4"
        stem = value
    # Leave ample room for collision suffixes and UTF-16 Windows filenames.
    while len((stem + ext).encode("utf-16-le", errors="replace")) > 320:
        stem = stem[:-1]
    return (stem.rstrip(" .") or "تحميل") + ext.lower()


def _integer(value, maximum=2 ** 63 - 1):
    if isinstance(value, bool):
        return 0
    try:
        return max(0, min(int(value), maximum))
    except (TypeError, ValueError, OverflowError):
        return 0


class _CredentialError(Exception):
    """A stored URL cannot be safely protected or recovered; never log its value."""


def _dpapi(data, protect):
    """Per-user Windows DPAPI, with UI forbidden and no machine-wide key."""
    if os.name != "nt":
        raise _CredentialError("Windows user encryption is unavailable")
    import ctypes
    from ctypes import wintypes

    class Blob(ctypes.Structure):
        _fields_ = [("cbData", wintypes.DWORD), ("pbData", ctypes.POINTER(ctypes.c_ubyte))]

    raw = ctypes.create_string_buffer(data, len(data))
    source = Blob(len(data), ctypes.cast(raw, ctypes.POINTER(ctypes.c_ubyte)))
    entropy_bytes = b"MyPlyr/download-source-urls/v2"
    entropy_raw = ctypes.create_string_buffer(entropy_bytes, len(entropy_bytes))
    entropy = Blob(len(entropy_bytes), ctypes.cast(entropy_raw, ctypes.POINTER(ctypes.c_ubyte)))
    result = Blob()
    crypt = ctypes.WinDLL("crypt32", use_last_error=True)
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    function = crypt.CryptProtectData if protect else crypt.CryptUnprotectData
    function.argtypes = [ctypes.POINTER(Blob), wintypes.LPCWSTR if protect else ctypes.c_void_p,
                         ctypes.POINTER(Blob), ctypes.c_void_p, ctypes.c_void_p,
                         wintypes.DWORD, ctypes.POINTER(Blob)]
    function.restype = wintypes.BOOL
    kernel.LocalFree.argtypes = [ctypes.c_void_p]
    kernel.LocalFree.restype = ctypes.c_void_p
    try:
        # CRYPTPROTECT_UI_FORBIDDEN=1; deliberately omit LOCAL_MACHINE=4.
        if not function(ctypes.byref(source), "MyPlyr download source" if protect else None,
                        ctypes.byref(entropy), None, None, 1, ctypes.byref(result)):
            raise _CredentialError("Windows user encryption operation failed")
        return ctypes.string_at(result.pbData, result.cbData)
    finally:
        ctypes.memset(raw, 0, len(data))
        if result.pbData:
            if not protect:
                ctypes.memset(result.pbData, 0, result.cbData)
            kernel.LocalFree(ctypes.cast(result.pbData, ctypes.c_void_p))


def _protect_url(value):
    if not value:
        return ""
    try:
        blob = _dpapi(value.encode("utf-8"), True)
        return {"scheme": "windows-dpapi-user-v1", "data": base64.b64encode(blob).decode("ascii")}
    except Exception:
        raise _CredentialError("Could not protect the download URL") from None


def _unprotect_url(value):
    if value == "":
        return ""
    try:
        if (not isinstance(value, dict) or value.get("scheme") != "windows-dpapi-user-v1"
                or not isinstance(value.get("data"), str) or len(value["data"]) > 196608):
            raise ValueError("invalid protected URL")
        blob = base64.b64decode(value["data"], validate=True)
        if not blob:
            raise ValueError("empty protected URL")
        return _url(_dpapi(blob, False).decode("utf-8"))
    except Exception:
        raise _CredentialError("Could not recover the protected download URL") from None


_CREDENTIAL_RECOVERY = ("تعذّر فك حماية روابط التحميل بحساب Windows الحالي. افتح التطبيق بحساب Windows الأصلي "
                        "أو استعد ملف قائمة التحميلات الأصلي ثم أعد تشغيل التطبيق. "
                        "حُفظت القائمة والملفات الجزئية دون تغيير.")


class _Stopped(Exception):
    pass


class _RestartRange(Exception):
    pass


def create_downloader(base_class, job_class, context):
    """Return an instance preserving start/action/listing and path helper APIs."""

    class PersistentJob(job_class):
        def __init__(self, *args, **kwargs):
            super().__init__(*args, **kwargs)
            self.directory = ""
            self.http = {}
            self.request_headers = {}
            self.on_complete = None
            self._sealed_urls = {}
            self._credential_error = False
            self._intent = ""
            self._stop = threading.Event()
            self._worker_done = threading.Event()
            self._worker_done.set()
            self._action_lock = threading.RLock()
            self._response = None

        def to_dict(self):
            result = super().to_dict()
            result["pct"] = min(100, max(0, result.get("pct", 0)))
            result["engine"] = self.engine
            result["resumable"] = not self._credential_error and self.status in ("paused", "error", "running")
            result["stopping"] = bool(self._intent and not self._worker_done.is_set())
            return result

    class PersistentDownloader(base_class):
        MAX_RETRIES = 40
        RETRY_DELAY = 2.0
        CHECKPOINT_SECONDS = 2.0
        STOP_TIMEOUT = 3.0

        def __init__(self):
            super().__init__()
            self._lock = threading.RLock()
            self.jobs = {}
            self._workers = set()
            self.persistence_error = ""
            self.persistence_blocked = False
            self._last_checkpoint = 0.0
            self.metadata_path = os.path.join(os.path.abspath(context["APP_DIR"]), "downloads.json")
            self._load_jobs()

        def _stored_url(self, job, key):
            value = getattr(job, key)
            cached = job._sealed_urls.get(key)
            if cached is None or cached[0] != value:
                cached = (value, _protect_url(value))
                job._sealed_urls[key] = cached
            return cached[1]

        def _record(self, job):
            return {"id": job.id, "url": self._stored_url(job, "url"), "name": job.name,
                    "audio_url": self._stored_url(job, "audio_url"), "height": job.height,
                    "series": job.series, "ep": job.ep, "engine": job.engine,
                    "directory": job.directory, "status": job.status,
                    "done": job.done, "total": job.total, "http": job.http,
                    "cancel_requested": job._intent == "cancel"}

        def _persist(self, force=True):
            with self._lock:
                if self.persistence_blocked:
                    return False
                now = time.monotonic()
                if not force and now - self._last_checkpoint < self.CHECKPOINT_SECONDS:
                    return True
                tmp = self.metadata_path + ".tmp." + uuid.uuid4().hex
                try:
                    os.makedirs(os.path.dirname(self.metadata_path), exist_ok=True)
                    data = {"version": 2, "jobs": [self._record(j) for j in self.jobs.values()]}
                    with open(tmp, "x", encoding="utf-8", newline="\n") as fh:
                        json.dump(data, fh, ensure_ascii=False, separators=(",", ":"))
                        fh.flush()
                        os.fsync(fh.fileno())
                    os.replace(tmp, self.metadata_path)
                    self._last_checkpoint = now
                    self.persistence_error = ""
                    return True
                except _CredentialError:
                    self.persistence_error = "تعذّرت حماية روابط التحميل بحساب Windows الحالي؛ لم تُحفظ روابط غير مشفّرة"
                    return False
                except (OSError, ValueError, TypeError):
                    self.persistence_error = "تعذّر حفظ قائمة التحميلات؛ تحقق من مساحة القرص وصلاحيات المجلد"
                    return False
                finally:
                    try:
                        if os.path.exists(tmp):
                            os.remove(tmp)
                    except OSError:
                        pass

        def _load_jobs(self):
            records = []
            try:
                if os.path.getsize(self.metadata_path) > _METADATA_LIMIT:
                    raise ValueError("metadata too large")
                with open(self.metadata_path, encoding="utf-8") as fh:
                    payload = json.load(fh)
                if not isinstance(payload, dict) or payload.get("version") not in (1, 2):
                    raise ValueError("unsupported metadata")
                records = payload.get("jobs")
                if not isinstance(records, list) or len(records) > _JOB_LIMIT:
                    raise ValueError("invalid job list")
                restored_records = records
                if payload["version"] == 2:
                    restored_records = []
                    # Decode the entire set before touching jobs or cancelled partials.
                    for record in records:
                        if not isinstance(record, dict):
                            raise _CredentialError("invalid protected job record")
                        sealed = {"url": record.get("url"), "audio_url": record.get("audio_url", "")}
                        decoded = dict(record)
                        decoded["url"] = _unprotect_url(sealed["url"])
                        decoded["audio_url"] = _unprotect_url(sealed["audio_url"])
                        decoded["_sealed_urls"] = sealed
                        restored_records.append(decoded)
                for record in restored_records:
                    try:
                        self._restore_job(record)
                    except (KeyError, TypeError, ValueError, OSError):
                        continue
            except _CredentialError:
                self.persistence_blocked = True
                self.persistence_error = _CREDENTIAL_RECOVERY
                for record in records:
                    self._restore_blocked_job(record)
            except FileNotFoundError:
                pass
            except (OSError, ValueError, TypeError):
                self.persistence_blocked = True
                self.persistence_error = "تعذّرت قراءة قائمة التحميلات المحفوظة؛ استعد الملف الأصلي ثم أعد تشغيل التطبيق"

        def _restore_blocked_job(self, record):
            # A redacted placeholder keeps cleanup protection without exposing a URI.
            try:
                jid, name, directory = str(record["id"]), record["name"], record["directory"]
                if (not re.fullmatch(r"[0-9]{1,30}", jid) or jid in self.jobs
                        or not isinstance(name, str) or _safe_name(name) != name
                        or not isinstance(directory, str) or not os.path.isabs(directory)):
                    return
                job = PersistentJob(jid, "", name)
                job.directory = os.path.realpath(directory)
                job.engine = "ytdlp" if record.get("engine") == "ytdlp" else "direct"
                job.status = "error"
                job.error = self.persistence_error
                job._credential_error = True
                job.done, job.total = _integer(record.get("done")), _integer(record.get("total"))
                self.jobs[jid] = job
            except (KeyError, TypeError, ValueError, OSError):
                pass

        def _restore_job(self, record):
            if not isinstance(record, dict):
                raise ValueError("invalid job")
            jid = str(record["id"])
            if not re.fullmatch(r"[0-9]{1,30}", jid) or jid in self.jobs:
                raise ValueError("invalid id")
            url = _url(record["url"])
            name = record["name"]
            if not isinstance(name, str) or _safe_name(name, url) != name:
                raise ValueError("unsafe name")
            directory = record["directory"]
            if not isinstance(directory, str) or not os.path.isabs(directory):
                raise ValueError("invalid directory")
            directory = os.path.realpath(directory)
            audio_url = _url(record["audio_url"]) if record.get("audio_url") else ""
            job = PersistentJob(jid, url, name, audio_url=audio_url,
                                height=_integer(record.get("height"), 16384),
                                series=str(record.get("series") or "")[:1000],
                                ep=str(record.get("ep") or "")[:100])
            job.directory = directory
            job._sealed_urls = {key: (getattr(job, key), sealed)
                                for key, sealed in record.get("_sealed_urls", {}).items()}
            job.engine = "ytdlp" if record.get("engine") == "ytdlp" else "direct"
            job.done = _integer(record.get("done"))
            job.total = _integer(record.get("total"))
            for key in ("video", "audio"):
                source = (record.get("http") or {}).get(key) if isinstance(record.get("http"), dict) else None
                if isinstance(source, dict):
                    job.http[key] = {"total": _integer(source.get("total")),
                                     "etag": str(source.get("etag") or "")[:512],
                                     "modified": str(source.get("modified") or "")[:512]}
            if record.get("cancel_requested"):
                self._cleanup_tmp(job)
                return
            if record.get("status") == "done" and os.path.isfile(self.final_path(job)):
                job.status = "done"
                job.done = os.path.getsize(self.final_path(job))
                job.total = job.done
            else:
                job.status = "paused"
                job.error = "تم إيقاف التحميل بعد إعادة تشغيل التطبيق؛ يمكنك الاستكمال"
                if job.engine == "direct":
                    job.done = self._size(self.path_of(job)) + self._size(self._audio_path(job))
            self.jobs[jid] = job

        def _directory(self):
            directory = os.path.realpath(os.path.abspath(context["get_downloads_dir"]()))
            os.makedirs(directory, exist_ok=True)
            return directory

        def _unique_name(self, name, directory, exclude=None):
            reserved = {os.path.normcase(j.name).casefold() for j in self.jobs.values()
                        if j.id != exclude and os.path.normcase(j.directory) == os.path.normcase(directory)}
            existing = {n.casefold() for n in os.listdir(directory)}
            stem, ext = os.path.splitext(name)
            candidate = name
            counter = 2
            while candidate.casefold() in reserved or candidate.casefold() in existing:
                candidate = f"{stem} ({counter}){ext}"
                counter += 1
            return candidate

        def _prefix(self, job):
            return ".myplyr-" + job.id + "."

        def path_of(self, job):
            return os.path.join(job.directory, self._prefix(job) + "part")

        def _audio_path(self, job):
            return os.path.join(job.directory, self._prefix(job) + "audio.part")

        def final_path(self, job):
            return os.path.join(job.directory, job.name)

        @staticmethod
        def _size(path):
            if os.path.islink(path):
                raise OSError("unsafe partial file")
            return os.path.getsize(path) if os.path.isfile(path) else 0

        def work_paths(self, job):
            """Exact owned intermediate paths; useful for cleanup protection."""
            try:
                return [str(p) for p in Path(job.directory).iterdir()
                        if p.name.startswith(self._prefix(job)) and p.is_file() and not p.is_symlink()]
            except OSError:
                return []

        def protected_paths(self):
            with self._lock:
                return list({p for j in self.jobs.values() if j.status != "done"
                             for p in self.work_paths(j) + [self.path_of(j), self._audio_path(j), self.final_path(j)]})

        def _cleanup_tmp(self, job):
            for path in self.work_paths(job):
                try:
                    os.remove(path)
                except OSError:
                    pass

        def start(self, url, name, audio_url="", height=0, series="", ep="", headers=None, on_complete=None):
            if self.persistence_blocked:
                return {"error": self.persistence_error}
            try:
                unwrap = context.get("unwrap_local_url", lambda value: value)
                url = _url(unwrap(url))
                audio_url = _url(unwrap(audio_url)) if audio_url else ""
                clean_headers = _sanitize_request_headers(headers)
                directory = self._directory()
                with self._lock:
                    if len(self.jobs) >= _JOB_LIMIT:
                        return {"error": "قائمة التحميلات ممتلئة"}
                    jid = str(time.time_ns())
                    while jid in self.jobs:
                        jid = str(int(jid) + 1)
                    safe = self._unique_name(_safe_name(name, url), directory)
                    job = PersistentJob(jid, url, safe, audio_url=audio_url,
                                        height=_integer(height, 16384),
                                        series=str(series or "")[:1000], ep=str(ep or "")[:100])
                    job.directory = directory
                    job.request_headers = clean_headers
                    job.on_complete = on_complete if callable(on_complete) else None
                    job.engine = "ytdlp" if job.height else "direct"
                    self.jobs[jid] = job
                    if not self._persist():
                        del self.jobs[jid]
                        return {"error": self.persistence_error}
                    self._launch(job)
                    return job.to_dict()
            except (OSError, ValueError, TypeError):
                return {"error": "تعذّر بدء التحميل؛ تحقق من الرابط ومجلد الحفظ"}

        def _launch(self, job):
            job._stop.clear()
            job._intent = ""
            job._worker_done.clear()
            job.status = "running"
            job.error = ""
            job.speed = ""
            job.thread = threading.Thread(target=self._run, args=(job,), daemon=True,
                                          name="MyPlyr-download-" + job.id)
            self._workers.add(job.thread)
            try:
                job.thread.start()
            except RuntimeError:
                self._workers.discard(job.thread)
                job._worker_done.set()
                job.status = "error"
                self._persist()
                raise OSError("could not start download worker") from None

        def has_active_workers(self):
            """Include paused workers still draining and processes still exiting."""
            with self._lock:
                self._workers = {worker for worker in self._workers if worker.is_alive()}
                return bool(self._workers) or any(
                    not job._worker_done.is_set() or (job.proc is not None and job.proc.poll() is None)
                    for job in self.jobs.values())

        def listing(self):
            with self._lock:
                items = [j.to_dict() for j in sorted(self.jobs.values(), key=lambda j: -int(j.id))]
                if self.persistence_error:
                    for item in items:
                        item["persistence_warning"] = self.persistence_error
                return items

        def _check_stop(self, job):
            if job._stop.is_set():
                raise _Stopped()

        def _terminate_process(self, proc):
            if proc is None or proc.poll() is not None:
                return
            if os.name == "nt" and isinstance(getattr(proc, "pid", None), int):
                # Stop yt-dlp's ffmpeg child as well; never leave a writer behind.
                try:
                    subprocess.run(["taskkill", "/PID", str(proc.pid), "/T", "/F"],
                                   stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL,
                                   stderr=subprocess.DEVNULL, timeout=8,
                                   creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
                except (OSError, subprocess.SubprocessError):
                    pass
            if proc.poll() is None:
                try:
                    proc.terminate()
                    proc.wait(timeout=2)
                except (OSError, subprocess.SubprocessError):
                    try:
                        proc.kill()
                        proc.wait(timeout=2)
                    except (OSError, subprocess.SubprocessError):
                        pass

        def action(self, jid, act):
            with self._lock:
                if self.persistence_blocked:
                    return {"error": self.persistence_error}
                job = self.jobs.get(str(jid))
            if job is None:
                return {"error": "not found"}
            with job._action_lock:
                if act == "resume":
                    with self._lock:
                        if job._intent == "cancel":
                            return {"error": "جارٍ إلغاء التحميل"}
                        if not job._worker_done.is_set():
                            return {"error": "انتظر حتى يتوقف التحميل قبل استكماله"}
                        if job.status not in ("paused", "error"):
                            return {"ok": True}
                        job.status = "running"
                        if not self._persist():
                            job.status = "paused"
                            return {"error": self.persistence_error}
                        self._launch(job)
                    return {"ok": True}
                if act not in ("pause", "cancel"):
                    return {"error": "إجراء غير معروف"}
                with self._lock:
                    if job.status == "done":
                        return {"error": "اكتمل التحميل بالفعل"}
                    job._intent = "cancel" if act == "cancel" else job._intent or "pause"
                    job._stop.set()
                    job.status = "paused"
                    job.speed = ""
                    self._persist()
                    response, proc = job._response, job.proc
                self._terminate_process(proc)
                if response is not None:
                    try:
                        response.close()
                    except Exception:
                        pass
                job._worker_done.wait(self.STOP_TIMEOUT)
                with self._lock:
                    if job._worker_done.is_set() and job._intent == "cancel":
                        self._cleanup_tmp(job)
                        self.jobs.pop(job.id, None)
                        self._persist()
                    result = {"ok": True}
                    if not job._worker_done.is_set():
                        result["pending"] = True
                    if self.persistence_error:
                        result["warning"] = self.persistence_error
                    return result

        def shutdown(self):
            """Optional application shutdown hook; persisted jobs never auto-start."""
            with self._lock:
                ids = [j.id for j in self.jobs.values() if j.status == "running"]
            for jid in ids:
                self.action(jid, "pause")
            self._persist()

        def _set_response(self, job, response):
            with self._lock:
                job._response = response
            self._check_stop(job)

        def _transfer(self, job, url, path, key, base_done=0):
            restart = False
            browser = False
            for attempt in range(self.MAX_RETRIES):
                self._check_stop(job)
                offset = 0 if restart else self._size(path)
                with self._lock:
                    previous = dict(job.http.get(key) or {})
                headers = {"User-Agent": context.get("_UA_BROWSER", "Mozilla/5.0") if browser else "VLC/3.0.0",
                           "Accept-Encoding": "identity"}
                extra_headers = getattr(job, "request_headers", None)
                if isinstance(extra_headers, dict) and extra_headers:
                    for hk, hv in extra_headers.items():
                        low = hk.lower()
                        if low in ("host", "range", "if-range", "accept-encoding", "content-length"):
                            continue
                        if low == "user-agent" and browser:
                            continue
                        headers[hk] = hv
                if offset:
                    headers["Range"] = f"bytes={offset}-"
                    validator = previous.get("etag") or previous.get("modified")
                    if validator and not validator.startswith("W/"):
                        headers["If-Range"] = validator
                response = None
                try:
                    response = self._open_stream(url, headers, timeout=20)
                    self._set_response(job, response)
                    status = int(response.status)
                    if status not in (200, 206):
                        raise OSError("unexpected HTTP status")
                    if (response.headers.get("Content-Encoding") or "identity").lower() != "identity":
                        raise OSError("unexpected content encoding")
                    content_type = (response.headers.get("Content-Type") or "").split(";", 1)[0].strip().lower()
                    if content_type in ("text/html", "application/json"):
                        raise OSError("provider returned a non-media response")
                    raw_length = response.headers.get("Content-Length")
                    length = int(raw_length) if raw_length is not None else None
                    if length is not None and length < 0:
                        raise OSError("invalid response length")
                    etag = str(response.headers.get("ETag") or "")[:512]
                    modified = str(response.headers.get("Last-Modified") or "")[:512]
                    if status == 206:
                        match = _RANGE.fullmatch(response.headers.get("Content-Range") or "")
                        if match is None:
                            raise _RestartRange()
                        start, end = int(match[1]), int(match[2])
                        total = int(match[3]) if match[3] != "*" else 0
                        if start != offset or end < start or (total and end >= total):
                            raise _RestartRange()
                        expected = end - start + 1
                        if length is not None and length != expected:
                            raise _RestartRange()
                        if offset and ((previous.get("etag") and previous["etag"] != etag)
                                       or (not previous.get("etag") and previous.get("modified")
                                           and previous["modified"] != modified)
                                       or (previous.get("total") and total != previous["total"])):
                            raise _RestartRange()
                    else:
                        # Only a request that actually asked for a range can be "ignored".
                        # A 200 on the very first attempt (offset == 0, no Range header) is the
                        # correct full-body response; some CDNs still attach a stray
                        # Content-Range there, and treating it as a restart loops until MAX_RETRIES.
                        if offset and response.headers.get("Content-Range"):
                            raise _RestartRange()
                        offset = 0
                        total = length or 0
                        expected = length
                    self._check_stop(job)
                    if offset and self._size(path) != offset:
                        raise OSError("partial file changed")
                    if os.path.islink(path):
                        raise OSError("unsafe partial file")
                    with self._lock:
                        job.http[key] = {"total": total, "etag": etag, "modified": modified}
                        job.done = base_done + offset
                        job.total = base_done + total if total else 0
                    restart = False
                    received = 0
                    started = time.monotonic()
                    with open(path, "ab" if offset else "wb") as fh:
                        while True:
                            self._check_stop(job)
                            chunk = response.read(256 * 1024)
                            self._check_stop(job)
                            if not chunk:
                                break
                            if expected is not None and received + len(chunk) > expected:
                                raise OSError("response exceeded its declared range")
                            fh.write(chunk)
                            received += len(chunk)
                            with self._lock:
                                job.done = base_done + offset + received
                                elapsed = max(0.01, time.monotonic() - started)
                                job.speed = f"{received / elapsed / 1048576:.1f} MB/s"
                            self._persist(force=False)
                        fh.flush()
                        os.fsync(fh.fileno())
                    self._check_stop(job)
                    got = self._size(path)
                    if not got:
                        raise OSError("empty response")
                    if expected is not None and received != expected:
                        raise OSError("incomplete response")
                    if total and got != total:
                        if got > total:
                            raise OSError("response exceeded total")
                        restart = False
                        continue
                    if status == 206 and not total:
                        # An unknown range total cannot prove the object is complete.
                        raise OSError("range total missing")
                    return got
                except _RestartRange:
                    # Keep the good partial until a validated fresh response is open.
                    restart = True
                except urllib.error.HTTPError as exc:
                    if exc.code == 416 and offset:
                        restart = True
                    elif exc.code in (401, 403) and not browser:
                        browser = True
                    elif exc.code in (401, 403):
                        raise OSError("المزوّد رفض التحميل؛ تحقق من صلاحية الرابط أو الاتصال") from None
                    elif job._stop.wait(min(self.RETRY_DELAY * (attempt + 1), 10)):
                        raise _Stopped() from None
                except _Stopped:
                    raise
                except (OSError, ValueError, TypeError, http.client.HTTPException):
                    self._check_stop(job)
                    if job._stop.wait(min(self.RETRY_DELAY * (attempt + 1), 10)):
                        raise _Stopped() from None
                finally:
                    if response is not None:
                        try:
                            response.close()
                        except Exception:
                            pass
                    with self._lock:
                        if job._response is response:
                            job._response = None
            raise OSError("تعذّر إكمال التحميل بعد إعادة المحاولة؛ الملف الجزئي محفوظ للاستكمال")

        def _run_process(self, job, command, on_line=None):
            self._check_stop(job)
            proc = subprocess.Popen(command, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                                    stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace",
                                    creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0) if os.name == "nt" else 0,
                                    bufsize=1)
            with self._lock:
                job.proc = proc
            try:
                self._check_stop(job)
                for line in proc.stdout:
                    self._check_stop(job)
                    if on_line is not None:
                        on_line(line.strip())
                    self._persist(force=False)
                rc = proc.wait()
                self._check_stop(job)
                return rc
            finally:
                self._terminate_process(proc)
                if proc.poll() is None:
                    # Do not signal worker completion while another process can write.
                    proc.wait()
                if proc.stdout is not None:
                    proc.stdout.close()
                with self._lock:
                    if job.proc is proc:
                        job.proc = None

        def _run_ytdlp(self, job):
            output = os.path.join(job.directory, self._prefix(job)).replace("%", "%%") + "%(ext)s"
            ffmpeg = context.get("FFMPEG")
            has_ffmpeg = bool(ffmpeg and os.path.isfile(ffmpeg))

            def build_command(with_subs):
                cmd = list(context["ytdlp_command"]()) + [
                    "--ignore-config", "--no-playlist", "--no-warnings", "--no-color", "--newline",
                    "--continue", "--part", "--no-simulate", "--progress", "--progress-delta", "1",
                    "--progress-template", ('download:__MYPLYR_PROGRESS__{"downloaded_bytes":%(progress.downloaded_bytes)j,'
                                            '"total_bytes":%(progress.total_bytes)j,'
                                            '"total_bytes_estimate":%(progress.total_bytes_estimate)j,'
                                            '"speed":%(progress.speed)j}'),
                    "--print", "after_move:__MYPLYR_FILE__%(filepath)j",
                    "--merge-output-format", "mp4", "-o", output,
                ]
                if job.height:
                    cmd += ["-f", f"bestvideo[height<={job.height}]+bestaudio/best[height<={job.height}]/best"]
                if has_ffmpeg:
                    cmd += ["--ffmpeg-location", ffmpeg]
                if with_subs:
                    cmd += ["--embed-subs", "--convert-subs", "srt", "--sub-langs", _SAFE_YTDLP_SUB_LANGS]
                cmd += ["--", job.url]
                return cmd

            completed = []

            def progress(line):
                if line.startswith("__MYPLYR_PROGRESS__"):
                    try:
                        item = json.loads(line[len("__MYPLYR_PROGRESS__"):])
                        with self._lock:
                            job.done = _integer(item.get("downloaded_bytes"))
                            job.total = _integer(item.get("total_bytes") or item.get("total_bytes_estimate"))
                            speed = _integer(item.get("speed"))
                            job.speed = f"{speed / 1048576:.1f} MB/s" if speed else ""
                    except (ValueError, TypeError, AttributeError):
                        pass
                elif line.startswith("__MYPLYR_FILE__"):
                    try:
                        value = json.loads(line[len("__MYPLYR_FILE__"):])
                        if isinstance(value, str):
                            completed.append(os.path.abspath(value))
                    except ValueError:
                        pass

            rc = self._run_process(job, build_command(has_ffmpeg), progress)
            if rc != 0 and has_ffmpeg:
                self._check_stop(job)
                completed.clear()
                rc = self._run_process(job, build_command(False), progress)
            if rc != 0:
                raise OSError("فشل محرك التحميل؛ الملفات الجزئية محفوظة للاستكمال")
            # Only the after_move result is a completed file, never a largest .part or audio fragment.
            for path in reversed(completed):
                if (os.path.normcase(os.path.dirname(path)) == os.path.normcase(job.directory)
                        and os.path.basename(path).startswith(self._prefix(job))
                        and os.path.splitext(path)[1].lower() in _MEDIA_EXTENSIONS
                        and not re.search(r"[.]f[0-9]+[.]", os.path.basename(path))
                        and self._size(path) > 0):
                    return path
            raise OSError("لم يتم إنشاء ملف نهائي صالح؛ الملفات الجزئية محفوظة")

        def _run_direct(self, job):
            video = self.path_of(job)
            size = self._transfer(job, job.url, video, "video")
            if not job.audio_url:
                return video
            ffmpeg = context.get("FFMPEG")
            if not ffmpeg:
                raise OSError("يلزم تثبيت محرك FFmpeg لدمج الصوت؛ الملف الجزئي محفوظ")
            audio = self._audio_path(job)
            self._transfer(job, job.audio_url, audio, "audio", base_done=size)
            merged = os.path.join(job.directory, self._prefix(job) + "merge" + os.path.splitext(job.name)[1])
            with self._lock:
                job.speed = "جاري دمج الصوت..."
            rc = self._run_process(job, [ffmpeg, "-nostdin", "-y", "-loglevel", "error", "-i", video,
                                         "-i", audio, "-map", "0:v:0", "-map", "1:a:0", "-map", "0:s?",
                                         "-c", "copy", merged])
            if rc != 0 or not self._size(merged):
                self._check_stop(job)
                try:
                    if os.path.isfile(merged):
                        os.remove(merged)
                except OSError:
                    pass
                rc = self._run_process(job, [ffmpeg, "-nostdin", "-y", "-loglevel", "error", "-i", video,
                                             "-i", audio, "-map", "0:v:0", "-map", "1:a:0", "-c", "copy", merged])
            if rc != 0 or not self._size(merged):
                raise OSError("فشل دمج الصوت؛ الملفات الجزئية محفوظة للاستكمال")
            return merged

        def _promote(self, job, source):
            with self._lock:
                self._check_stop(job)
                if job.engine == "ytdlp":
                    stem = os.path.splitext(job.name)[0]
                    job.name = _safe_name(stem + os.path.splitext(source)[1], job.url)
                while True:
                    job.name = self._unique_name(job.name, job.directory, exclude=job.id)
                    target = self.final_path(job)
                    try:
                        if os.name == "nt":
                            os.rename(source, target)  # Windows refuses an existing destination.
                        else:
                            os.link(source, target)  # POSIX rename would overwrite it.
                            os.unlink(source)
                        break
                    except FileExistsError:
                        continue
                job.done = os.path.getsize(target)
                job.total = job.done
                job.status = "done"
                job.error = ""
                job.speed = ""
                self._cleanup_tmp(job)
                self._persist()

        def _run(self, job):
            completed = False
            try:
                self._check_stop(job)
                source = self._run_ytdlp(job) if job.engine == "ytdlp" else self._run_direct(job)
                self._promote(job, source)
                completed = True
            except _Stopped:
                pass
            except Exception:
                with self._lock:
                    if not job._intent:
                        job.status = "error"
                        job.error = "تعذّر إكمال التحميل؛ الملف الجزئي محفوظ. تحقق من الرابط والاتصال ومساحة القرص ثم استكمل"
            finally:
                with self._lock:
                    if job._intent == "cancel":
                        self._cleanup_tmp(job)
                        self.jobs.pop(job.id, None)
                    elif job._intent == "pause" and job.status != "done":
                        job.status = "paused"
                    job.speed = ""
                    self._persist()
                    job._worker_done.set()
            if completed:
                for callback in ("notify_done", "mark_download_watched"):
                    try:
                        handler = context.get(callback)
                        if handler:
                            handler(job.name if callback == "notify_done" else job)
                    except Exception:
                        pass
                on_done = getattr(job, "on_complete", None)
                if callable(on_done):
                    try:
                        on_done(job, self.final_path(job))
                    except Exception:
                        pass

    return PersistentDownloader()
