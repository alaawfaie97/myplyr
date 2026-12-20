"""Signed, opt-in application updates; never download or launch at startup."""
from __future__ import annotations
import base64
import hashlib
import hmac
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import subprocess
import threading
import time
import urllib.parse
import urllib.request
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey

MAX_INSTALLER = 512 * 1024 * 1024
MAX_MANIFEST = 64 * 1024
_SERVICES = {}
_SERVICES_LOCK = threading.Lock()


def version_key(value):
    if not isinstance(value, str) or not re.fullmatch(r"[0-9]{1,5}([.][0-9]{1,5}){1,3}", value):
        raise ValueError("رقم الإصدار غير صالح")
    parts = tuple(int(x) for x in value.split("."))
    return parts + (0,) * (4 - len(parts))


def canonical_release(release):
    return json.dumps(release, sort_keys=True, separators=(",", ":"), ensure_ascii=True).encode("utf-8")


def validate_https(url):
    if not isinstance(url, str) or len(url) > 4096:
        raise ValueError("رابط التحديث غير صالح")
    p = urllib.parse.urlsplit(url)
    if p.scheme.lower() != "https" or not p.hostname or p.username or p.password or p.fragment:
        raise ValueError("استخدم رابط HTTPS مباشر للتحديثات")
    return url


class _SecureRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        validate_https(newurl)
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def verify_manifest(manifest, public_key):
    if not isinstance(manifest, dict) or set(manifest) != {"release", "signature"}:
        raise ValueError("ملف إصدار غير صالح")
    release = manifest["release"]
    if not isinstance(release, dict) or set(release) != {"app", "version", "filename", "url", "sha256", "size", "notes"}:
        raise ValueError("بيانات إصدار غير مكتملة")
    if release["app"] != "MyPlyr Desktop":
        raise ValueError("هذا التحديث لتطبيق آخر")
    version_key(release["version"])
    if not re.fullmatch(r"MyPlyr_Setup_v[0-9.]+[.]exe", str(release["filename"])):
        raise ValueError("اسم مُثبّت غير صالح")
    if not re.fullmatch(r"[0-9a-f]{64}", str(release["sha256"])):
        raise ValueError("بصمة إصدار غير صالحة")
    if type(release["size"]) is not int or not 2 <= release["size"] <= MAX_INSTALLER:
        raise ValueError("حجم إصدار غير صالح")
    if not isinstance(release["notes"], list) or len(release["notes"]) > 30 or any(not isinstance(n, str) or len(n) > 1000 for n in release["notes"]):
        raise ValueError("ملاحظات إصدار غير صالحة")
    if release["url"]:
        validate_https(release["url"])
    key = serialization.load_pem_public_key(public_key)
    if not isinstance(key, Ed25519PublicKey):
        raise ValueError("مفتاح التحديثات غير صالح")
    try:
        signature = base64.b64decode(manifest["signature"], validate=True)
        key.verify(signature, canonical_release(release))
    except Exception as exc:
        raise ValueError("تعذّر التحقق من توقيع الإصدار") from exc
    return release


def _hash_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while chunk := f.read(1024 * 1024):
            h.update(chunk)
    return h.hexdigest()


class UpdateService:
    def __init__(self, ctx):
        self.ctx = ctx
        self.directory = Path(ctx["APP_DIR"]) / "updates"
        self.directory.mkdir(parents=True, exist_ok=True)
        self.public_key = (Path(ctx["ASSETS_DIR"]) / "update-public.pem").read_bytes()
        self.lock = threading.RLock()
        self.candidate = None
        self.status = {"state": "idle", "received": 0, "total": 0}
        self.active = False
        self.opener = urllib.request.build_opener(_SecureRedirect())
        self.ledger = self._read_ledger()

    def _read_ledger(self):
        try:
            path = self.directory / "history.json"
            if path.stat().st_size > 1024 * 1024:
                return []
            records = json.loads(path.read_text(encoding="utf-8"))
            return [r for r in records if isinstance(r, dict)] if isinstance(records, list) else []
        except (OSError, ValueError):
            return []

    def _write_ledger(self):
        tmp = self.directory / ("history-" + secrets.token_hex(6) + ".tmp")
        try:
            with open(tmp, "w", encoding="utf-8") as f:
                json.dump(self.ledger, f, ensure_ascii=False)
                f.flush()
                os.fsync(f.fileno())
            os.replace(tmp, self.directory / "history.json")
        finally:
            if tmp.exists():
                tmp.unlink()

    def _open(self, url):
        validate_https(url)
        response = self.opener.open(urllib.request.Request(url, headers={"User-Agent": "MyPlyr-Updater/1"}), timeout=20)
        validate_https(response.geturl())
        return response

    def config(self, body):
        if "url" in body:
            source = str(body["url"]).strip()
            if source:
                validate_https(source)
            with self.ctx["_state_lock"]:
                state = self.ctx["load_state"]()
                state["app_updates"] = {"manifest_url": source}
                self.ctx["save_state"](state)
        state = self.ctx["load_state"]()
        config = state.get("app_updates")
        source = config.get("manifest_url", "") if isinstance(config, dict) else ""
        return {"ok": True, "version": self.ctx["APP_VERSION"], "url": source, "configured": bool(source)}

    def accept(self, manifest):
        release = verify_manifest(manifest, self.public_key)
        with self.lock:
            if self.active:
                raise ValueError("انتظر اكتمال تجهيز التحديث الحالي")
            self.candidate = json.loads(json.dumps(manifest))
            self.status = {"state": "available" if version_key(release["version"]) > version_key(self.ctx["APP_VERSION"]) else "current", "received": 0, "total": release["size"]}
        return {"ok": True, "available": version_key(release["version"]) > version_key(self.ctx["APP_VERSION"]), "release": release}

    def check(self):
        config = self.config({})
        if not config["url"]:
            return {"ok": False, "error": "أضف مصدر التحديثات أو افتح ملف إصدار من جهازك"}
        with self._open(config["url"]) as response:
            data = response.read(MAX_MANIFEST + 1)
        if len(data) > MAX_MANIFEST:
            raise ValueError("ملف الإصدار أكبر من الحد المسموح")
        return self.accept(json.loads(data.decode("utf-8")))

    def _copy_verified(self, manifest, source):
        release = verify_manifest(manifest, self.public_key)
        if version_key(release["version"]) <= version_key(self.ctx["APP_VERSION"]):
            raise ValueError("هذا الإصدار مثبت لديك أو أقدم منه")
        destination = self.directory / release["filename"]
        temp = self.directory / ("pending-" + secrets.token_hex(12) + ".part")
        digest = hashlib.sha256()
        size = 0
        try:
            with open(temp, "wb") as output:
                while chunk := source.read(1024 * 1024):
                    size += len(chunk)
                    if size > release["size"] or size > MAX_INSTALLER:
                        raise ValueError("حجم المُثبّت لا يطابق ملف الإصدار")
                    output.write(chunk)
                    digest.update(chunk)
                    with self.lock:
                        self.status.update(state="downloading", received=size, total=release["size"])
                output.flush()
                os.fsync(output.fileno())
            if size != release["size"] or not hmac.compare_digest(digest.hexdigest(), release["sha256"]):
                raise ValueError("بصمة المُثبّت أو حجمه لا يطابق الإصدار الموقّع")
            with open(temp, "rb") as check:
                if check.read(2) != b"MZ":
                    raise ValueError("الملف ليس مُثبّت ويندوز")
            os.replace(temp, destination)
            record = {"manifest": manifest, "cached_at": int(time.time()), "id": release["sha256"]}
            with self.lock:
                self.ledger = [r for r in self.ledger if r.get("id") != record["id"]]
                self.ledger.append(record)
                self._write_ledger()
                self.status = {"state": "ready", "received": size, "total": size, "id": record["id"], "version": release["version"]}
            return record
        finally:
            if temp.exists():
                temp.unlink()

    def stage(self, local_path=None):
        with self.lock:
            if self.active:
                raise ValueError("التحديث قيد التجهيز")
            if self.candidate is None:
                raise ValueError("افحص إصداراً أو افتح ملف إصدار أولاً")
            manifest = json.loads(json.dumps(self.candidate))
            release = verify_manifest(manifest, self.public_key)
            if not local_path and not release["url"]:
                raise ValueError("اختر مُثبّت الإصدار من جهازك")
            if version_key(release["version"]) <= version_key(self.ctx["APP_VERSION"]):
                raise ValueError("هذا الإصدار مثبت لديك أو أقدم منه")
            self.active = True
            self.status = {"state": "downloading", "received": 0, "total": release["size"]}
        def work():
            try:
                if local_path:
                    with open(local_path, "rb") as source:
                        self._copy_verified(manifest, source)
                else:
                    with self._open(release["url"]) as source:
                        self._copy_verified(manifest, source)
            except Exception as exc:
                # Do not return provider URLs, arbitrary response bodies or local paths to UI.
                message = str(exc) if isinstance(exc, ValueError) else "تعذّر تجهيز التحديث؛ افحص الاتصال أو الملف وأعد المحاولة"
                with self.lock:
                    self.status = {"state": "error", "error": message}
            finally:
                with self.lock:
                    self.active = False
        threading.Thread(target=work, daemon=True, name="app-update-stage").start()
        return {"ok": True, "pending": True}

    def history(self):
        result = []
        with self.lock:
            for record in reversed(self.ledger):
                try:
                    release = verify_manifest(record.get("manifest"), self.public_key)
                    path = self.directory / release["filename"]
                    if path.is_file() and path.stat().st_size == release["size"]:
                        result.append({"id": record["id"], "version": release["version"], "older": version_key(release["version"]) < version_key(self.ctx["APP_VERSION"])})
                except (ValueError, OSError, KeyError):
                    continue
        return result

    def launch(self, record_id):
        with self.lock:
            record = next((r for r in self.ledger if r.get("id") == record_id), None)
            if not record:
                raise ValueError("المُثبّت المحفوظ غير متاح")
            release = verify_manifest(record["manifest"], self.public_key)
            path = self.directory / release["filename"]
            if not path.is_file() or path.is_symlink() or path.stat().st_size != release["size"] or not hmac.compare_digest(_hash_file(path), release["sha256"]):
                raise ValueError("تغيّر المُثبّت المحفوظ؛ أعد تنزيله")
            downloader = self.ctx.get("downloader")
            if downloader and any(getattr(j, "thread", None) and j.thread.is_alive() for j in list(downloader.jobs.values())):
                raise ValueError("أوقف التحميلات قبل فتح المُثبّت")
            launcher = self.ctx.get("launch_update_installer")
            if launcher:
                launcher(str(path))
            else:
                subprocess.Popen([str(path), "/NORESTART"], cwd=str(self.directory), close_fds=True)
        return {"ok": True, "message": "تم فتح المُثبّت؛ أكمل خطوات التثبيت"}


def _service(ctx):
    key = os.path.abspath(ctx["APP_DIR"])
    with _SERVICES_LOCK:
        if key not in _SERVICES:
            _SERVICES[key] = UpdateService(ctx)
        return _SERVICES[key]


def handle_api(path, body, ctx):
    if not path.startswith("/api/app_update_"):
        return None
    try:
        service = _service(ctx)
        if path == "/api/app_update_config":
            return service.config(body)
        if path == "/api/app_update_check":
            return service.check()
        if path == "/api/app_update_import":
            return service.accept(body.get("manifest"))
        if path == "/api/app_update_download":
            return service.stage()
        if path == "/api/app_update_local":
            window = (ctx.get("WIN") or {}).get("ref")
            if window is None:
                raise ValueError("اختيار المُثبّت من الجهاز متاح داخل نافذة MyPlyr")
            import webview
            selected = window.create_file_dialog(webview.FileDialog.OPEN, allow_multiple=False, file_types=("Windows installer (*.exe)",))
            if not selected:
                return {"ok": True, "cancelled": True}
            return service.stage(selected[0])
        if path == "/api/app_update_status":
            with service.lock:
                return {"ok": True, **service.status, "history": service.history()}
        if path == "/api/app_update_install":
            if body.get("confirmed") is not True:
                raise ValueError("أكّد فتح المُثبّت أولاً")
            return service.launch(body.get("id"))
        return {"ok": False, "error": "طلب تحديث غير معروف"}
    except (ValueError, TypeError, KeyError, OSError) as exc:
        if isinstance(exc, ValueError):
            message = str(exc)
        else:
            message = "تعذّر قراءة التحديث؛ افحص المصدر أو ملف الإصدار"
        return {"ok": False, "error": message}
