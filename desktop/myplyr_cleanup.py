"""Previewed, reversible cleanup of files directly inside the downloads directory.

The HTTP adapter calls handle_api(path, body, globals()). No app state or provider
is read here. Tokens never accept client-supplied paths and are single use.
"""
from __future__ import annotations

import hashlib
import json
import os
import secrets
import stat
import threading
import time
from collections import defaultdict
from contextlib import nullcontext
from pathlib import Path

try:
    from send2trash import send2trash as _send2trash
except ImportError:
    _send2trash = None

_TOKEN_TTL = 300
_MAX_PREVIEWS = 12
_MAX_FILES = 25000
_MAX_HASH_BYTES = 64 * 1024 ** 3
_SCAN_SECONDS = 60
_PREVIEWS = {}
_PREVIEW_LOCK = threading.Lock()
_QUARANTINE = ".myplyr-quarantine"


class CleanupError(Exception):
    pass


def _norm(path):
    return os.path.normcase(os.path.abspath(os.fspath(path)))


def _reparse(st):
    return stat.S_ISLNK(st.st_mode) or bool(
        getattr(st, "st_file_attributes", 0) & getattr(stat, "FILE_ATTRIBUTE_REPARSE_POINT", 1024)
    )


def _root(ctx):
    root = Path(os.path.abspath(ctx["get_downloads_dir"]()))
    info = root.lstat()
    if _reparse(info) or not stat.S_ISDIR(info.st_mode):
        raise CleanupError("مجلد التنزيلات غير آمن للتنظيف (رابط أو مجلد غير صالح)")
    # Ancestor junctions are allowed, but all files must resolve into this root.
    return root.resolve(strict=True)


def _stamp(info):
    return (info.st_dev, info.st_ino, info.st_size, info.st_mtime_ns, info.st_ctime_ns)


def _info(root, name):
    if not isinstance(name, str) or not name or name in (".", ".."):
        raise CleanupError("اسم ملف غير صالح")
    if os.path.basename(name) != name or "/" in name or chr(92) in name:
        raise CleanupError("اسم ملف غير صالح")
    path = root / name
    info = path.lstat()
    if _reparse(info) or not stat.S_ISREG(info.st_mode):
        raise CleanupError("تم تجاهل رابط أو ملف غير عادي")
    if _norm(path.resolve(strict=True).parent) != _norm(root):
        raise CleanupError("تم تجاهل ملف خارج مجلد التنزيلات")
    return path, info


def _protected(ctx):
    downloader = ctx.get("downloader")
    if downloader is None:
        return set()
    hook = getattr(downloader, "protected_paths", None)
    if hook:
        # The upgraded downloader uses an RLock, including inside this hook.
        return {_norm(p) for p in hook()}
    # Compatibility with older jobs. Prefer the authoritative hook above.
    result = set()
    guard = getattr(downloader, "_lock", None) or nullcontext()
    with guard:
        for job in list(getattr(downloader, "jobs", {}).values()):
            if getattr(job, "status", "") in ("done", "cancelled", "canceled"):
                continue
            directory = Path(getattr(job, "directory", "") or ctx["get_downloads_dir"]())
            name = getattr(job, "name", "")
            if not name:
                continue
            base = directory / name
            for suffix in ("", ".part", ".part.audio", ".tmp", ".ytdl"):
                result.add(_norm(str(base) + suffix))
            stem = base.stem + ".tmp."
            try:
                for entry in directory.iterdir():
                    if entry.name.startswith(stem):
                        result.add(_norm(entry))
            except OSError:
                raise CleanupError("تعذر التحقق من ملفات التحميل المحمية")
    return result


def _guard(ctx):
    downloader = ctx.get("downloader")
    # Use the upgraded downloader's reentrant coordination lock only. An older
    # non-reentrant lock is acquired by _protected itself instead.
    lock = getattr(downloader, "_lock", None)
    if lock is not None and hasattr(lock, "_is_owned"):
        return lock
    return nullcontext()


def _full_hash(root, name, budget=None):
    path, before = _info(root, name)
    if budget is not None:
        if time.monotonic() > budget["deadline"] or budget["bytes"] + before.st_size > _MAX_HASH_BYTES:
            raise CleanupError("حجم الفحص كبير؛ قسّم الملفات إلى مجلدات أصغر وأعد المحاولة")
        budget["bytes"] += before.st_size
    flags = os.O_RDONLY | getattr(os, "O_BINARY", 0) | getattr(os, "O_NOFOLLOW", 0)
    descriptor = os.open(path, flags)
    digest = hashlib.sha256()
    with os.fdopen(descriptor, "rb") as stream:
        opened = os.fstat(stream.fileno())
        if _stamp(opened) != _stamp(before) or _reparse(opened):
            raise CleanupError("تغير الملف أثناء الفحص")
        while True:
            block = stream.read(1024 * 1024)
            if not block:
                break
            digest.update(block)
            if budget is not None and time.monotonic() > budget["deadline"]:
                raise CleanupError("استغرق الفحص وقتاً طويلاً؛ أعد المحاولة مع ملفات أقل")
        if _stamp(os.fstat(stream.fileno())) != _stamp(before):
            raise CleanupError("تغير الملف أثناء الفحص")
    if _stamp(_info(root, name)[1]) != _stamp(before):
        raise CleanupError("تغير الملف أثناء الفحص")
    return {"name": name, "size": before.st_size, "stamp": _stamp(before), "sha256": digest.hexdigest()}


def _temporary(name):
    name = name.lower()
    return (name.startswith(".myplyr-") or name.endswith((".part", ".part.audio", ".tmp", ".ytdl")) or ".tmp." in name
            or ".part-frag" in name)


def _same(root, record):
    return _stamp(_info(root, record["name"])[1]) == record["stamp"]


def _preview(mode, ctx):
    root = _root(ctx)
    protected = _protected(ctx)
    groups = defaultdict(list)
    entries = []
    ignored = 0
    budget = {"bytes": 0, "deadline": time.monotonic() + _SCAN_SECONDS}
    with os.scandir(root) as directory:
        for scanned, entry in enumerate(directory, 1):
            if scanned > _MAX_FILES:
                raise CleanupError("عدد الملفات كبير؛ قسّم مجلد التنزيلات وأعد الفحص")
            if time.monotonic() > budget["deadline"]:
                raise CleanupError("استغرق الفحص وقتاً طويلاً؛ أعد المحاولة مع ملفات أقل")
            try:
                _, info = _info(root, entry.name)
            except (OSError, CleanupError):
                continue
            if _norm(entry.path) in protected:
                ignored += 1
                continue
            if mode == "incomplete" and not _temporary(entry.name):
                continue
            if mode == "dupes" and _temporary(entry.name):
                continue
            entries.append((entry.name, info.st_size))
    skipped = []
    candidates = []
    if mode == "incomplete":
        for name, _ in entries:
            try:
                candidates.append(_full_hash(root, name, budget))
            except OSError:
                skipped.append(name)
    else:
        for name, size in entries:
            groups[size].append(name)
        for size_group in groups.values():
            if len(size_group) < 2:
                continue
            hashes = defaultdict(list)
            for name in sorted(size_group, key=lambda n: (len(n), n.casefold(), n)):
                try:
                    record = _full_hash(root, name, budget)
                    hashes[record["sha256"]].append(record)
                except OSError:
                    skipped.append(name)
            for copies in hashes.values():
                if len(copies) > 1:
                    keeper = copies[0]
                    for record in copies[1:]:
                        record["keeper"] = keeper
                        candidates.append(record)
    # A job may have started while large files were being hashed.
    protected = _protected(ctx)
    safe = []
    for record in candidates:
        names = [record["name"]]
        if "keeper" in record:
            names.append(record["keeper"]["name"])
        if any(_norm(root / name) in protected for name in names):
            ignored += 1
        else:
            safe.append(record)
    token = secrets.token_urlsafe(32)
    now = time.monotonic()
    with _PREVIEW_LOCK:
        for old in list(_PREVIEWS):
            if _PREVIEWS[old]["expires"] <= now:
                del _PREVIEWS[old]
        while len(_PREVIEWS) >= _MAX_PREVIEWS:
            del _PREVIEWS[next(iter(_PREVIEWS))]
        _PREVIEWS[token] = {"root": str(root), "records": safe, "mode": mode,
                            "expires": now + _TOKEN_TTL, "owner": id(ctx.get("downloader"))}
    files = [{"name": r["name"], "size": r["size"], "keep": r.get("keeper", {}).get("name", "")}
             for r in safe]
    return {"ok": True, "action": "preview", "mode": mode, "token": token,
            "expires_in": _TOKEN_TTL, "files": files, "count": len(files),
            "bytes": sum(r["size"] for r in safe), "protected_count": ignored,
            "skipped_count": len(skipped), "reversible": True}


def _quarantine(root, record, batch):
    parent = root / _QUARANTINE
    parent.mkdir(exist_ok=True)
    info = parent.lstat()
    if _reparse(info) or not stat.S_ISDIR(info.st_mode) or _norm(parent.resolve().parent) != _norm(root):
        raise CleanupError("مجلد العزل غير آمن")
    folder = parent / batch
    folder.mkdir(exist_ok=True)
    if _reparse(folder.lstat()) or _norm(folder.resolve().parent) != _norm(parent):
        raise CleanupError("مجلد العزل غير آمن")
    source = root / record["name"]
    destination = folder / record["name"]
    if destination.exists() or destination.is_symlink():
        raise CleanupError("يوجد ملف بنفس الاسم في العزل")
    # Each record has its own manifest, so interrupted cleanup stays reversible.
    manifest = folder / (secrets.token_hex(12) + ".restore.json")
    with manifest.open("x", encoding="utf-8") as output:
        json.dump({"version": 1, "original_name": record["name"], "size": record["size"],
                   "sha256": record["sha256"], "time": int(time.time()),
                   "restore": "Move the file to the downloads folder only if its name is unused."},
                  output, ensure_ascii=False, indent=2)
        output.flush()
        os.fsync(output.fileno())
    os.replace(source, destination)
    return str(folder)


def _apply(token, ctx):
    if not isinstance(token, str) or len(token) > 128:
        raise CleanupError("رمز المعاينة غير صالح؛ أعد الفحص")
    with _PREVIEW_LOCK:
        preview = _PREVIEWS.pop(token, None)
    if preview is None or preview["expires"] <= time.monotonic():
        raise CleanupError("انتهت المعاينة أو تم استخدامها؛ أعد الفحص")
    root = _root(ctx)
    if _norm(root) != _norm(preview["root"]) or preview["owner"] != id(ctx.get("downloader")):
        raise CleanupError("تغير مجلد التنزيلات؛ أعد الفحص")
    moved = []
    skipped = []
    trashed = 0
    quarantine_dir = ""
    batch = time.strftime("%Y%m%d-%H%M%S-") + secrets.token_hex(6)
    budget = {"bytes": 0, "deadline": time.monotonic() + _SCAN_SECONDS}
    for record in preview["records"]:
        try:
            check = _full_hash(root, record["name"], budget)
            if check["sha256"] != record["sha256"] or check["stamp"] != record["stamp"]:
                raise CleanupError("تغير الملف منذ المعاينة")
            keeper = record.get("keeper")
            if keeper:
                keep_check = _full_hash(root, keeper["name"], budget)
                if keep_check["sha256"] != record["sha256"] or keep_check["stamp"] != keeper["stamp"]:
                    raise CleanupError("تغيرت النسخة التي ستبقى")
            with _guard(ctx):
                protected = _protected(ctx)
                if _norm(root / record["name"]) in protected or (
                    keeper and _norm(root / keeper["name"]) in protected
                ):
                    raise CleanupError("الملف محمي لتحميل جارٍ أو قابل للاستكمال")
                if not _same(root, record) or (keeper and not _same(root, keeper)):
                    raise CleanupError("تغير الملف أثناء التأكيد")
                if _send2trash is not None:
                    try:
                        _send2trash(str(root / record["name"]))
                        trashed += 1
                    except Exception:
                        quarantine_dir = _quarantine(root, record, batch)
                else:
                    quarantine_dir = _quarantine(root, record, batch)
            moved.append({"name": record["name"], "size": record["size"]})
        except Exception as error:
            skipped.append({"name": record["name"], "reason": str(error) if isinstance(error, CleanupError)
                            else "تعذر نقل الملف؛ لم يتم حذفه نهائياً"})
    return {"ok": True, "action": "apply", "count": len(moved), "files": moved,
            "bytes": sum(r["size"] for r in moved), "freed": 0, "trashed": trashed,
            "quarantined": len(moved) - trashed, "quarantine_dir": quarantine_dir,
            "skipped": skipped, "skipped_count": len(skipped), "reversible": True}


def handle_api(path, body, ctx):
    """Return JSON for cleanup, or None to let another API handler dispatch."""
    if path != "/api/clean_downloads":
        return None
    if not isinstance(body, dict):
        return {"ok": False, "error": "طلب غير صالح"}
    try:
        action = body.get("action", "preview")
        if action == "preview":
            mode = body.get("mode", "incomplete")
            if mode not in ("incomplete", "dupes"):
                raise CleanupError("نوع التنظيف غير صالح")
            return _preview(mode, ctx)
        if action == "apply":
            return _apply(body.get("token"), ctx)
        raise CleanupError("إجراء التنظيف غير صالح")
    except CleanupError as error:
        return {"ok": False, "error": str(error)}
    except Exception:
        # Fail closed, including when a downloader protection hook fails.
        return {"ok": False, "error": "تعذر إتمام التنظيف بأمان؛ أعد الفحص وتحقق من مجلد التنزيلات"}
