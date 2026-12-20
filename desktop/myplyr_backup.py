"""Encrypted portable MyPlyr backups. The host _state_lock must be an RLock.

No provider authentication or network calls are performed by this module.
"""
from __future__ import annotations

import base64
import copy
import json
import math
import os
from pathlib import Path
import secrets
import threading
import time
from datetime import datetime, timezone
from urllib.parse import urlsplit

FORMAT = "myplyr-encrypted-backup"
VERSION = 1
MAX_PLAIN_BYTES = 5 * 1024 * 1024
MAX_FILE_BYTES = 7 * 1024 * 1024
MAX_DATA_CHARS = ((MAX_FILE_BYTES + 2) // 3) * 4
PREVIEW_TTL = 300
MAX_PREVIEWS = 4
KDF_N, KDF_R, KDF_P = 16384, 8, 1
_PREVIEWS = {}
_PREVIEW_LOCK = threading.Lock()
_OPERATION_LOCK = threading.Lock()
PORTABLE_KEYS = frozenset(("iptv_subs", "iptv_active", "iptv_deleted_presets",
    "scoped", "favorites", "positions", "history", "playlist", "settings",
    "browser_settings", "epg_reminders", "stremio"))
MEDIA_FIELDS = frozenset(("kind", "id", "name", "cover", "url", "raw", "title",
    "pos", "dur", "ts", "key", "orig", "pct", "series", "ep", "season",
    "episode", "ext", "type", "cat", "stream_id", "category_id", "scope"))
BROWSER_KEYS = frozenset(("myplyr_sub_style", "myplyr_sub_line", "myplyr_sub_bot",
    "myplyr_hide_bar", "myplyr_audio_boost", "myplyr_autoplay"))
SETTING_KEYS = frozenset(("theme", "language", "volume", "muted", "playback_rate",
    "autoplay", "subtitle_language", "subtitle_size"))
REMINDER_FIELDS = frozenset(("id", "stream_id", "title", "channel", "start", "end", "notified_at"))
STREMIO_SETTING_KEYS = frozenset(("streamingServerUrl", "p2pEnabled", "preferredSubLang",
    "autoFetchSubs", "accountEmail"))


class BackupError(ValueError):
    def __init__(self, message, code="invalid_backup"):
        super().__init__(message)
        self.code = code


def _json(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"),
                      sort_keys=True, allow_nan=False).encode("utf-8")


def _pairs(items):
    out = {}
    for key, value in items:
        if key in out:
            raise BackupError("الملف يحتوي حقولًا مكررة وغير صالح.")
        out[key] = value
    return out


def _parse(raw, limit):
    if len(raw) > limit:
        raise BackupError("حجم النسخة يتجاوز الحد المسموح.", "too_large")
    try:
        return json.loads(raw.decode("utf-8"), object_pairs_hook=_pairs,
            parse_constant=lambda value: (_ for _ in ()).throw(ValueError(value)))
    except BackupError:
        raise
    except (ValueError, UnicodeError, RecursionError, TypeError):
        raise BackupError("ملف النسخة غير صالح أو غير مكتمل.") from None


def _tree(value):
    stack, count = [(value, 0)], 0
    while stack:
        item, depth = stack.pop()
        count += 1
        if count > 150000 or depth > 12:
            raise BackupError("النسخة معقدة أو كبيرة أكثر من الحد المسموح.", "too_large")
        if isinstance(item, dict):
            if len(item) > 30000 or any(not isinstance(k, str) or len(k) > 16384 for k in item):
                raise BackupError("حقول النسخة غير صالحة.")
            stack.extend((x, depth + 1) for x in item.values())
        elif isinstance(item, list):
            if len(item) > 30000:
                raise BackupError("عدد العناصر يتجاوز الحد المسموح.", "too_large")
            stack.extend((x, depth + 1) for x in item)
        elif isinstance(item, str):
            if len(item) > 16384 or chr(0) in item:
                raise BackupError("أحد الحقول النصية غير صالح.")
        elif item is None or isinstance(item, bool):
            pass
        elif isinstance(item, (int, float)):
            if not math.isfinite(item) or abs(item) > 10**18:
                raise BackupError("أحد الحقول الرقمية غير صالح.")
        else:
            raise BackupError("نوع بيانات غير مدعوم.")


def _text(value, limit=1024):
    if not isinstance(value, str) or len(value) > limit or chr(0) in value:
        raise BackupError("أحد الحقول النصية غير صالح.")
    return value


def _mapping(value, limit=30000):
    if not isinstance(value, dict) or len(value) > limit:
        raise BackupError("بنية بيانات النسخة غير صالحة.")
    return value


def _list(value, limit=30000):
    if not isinstance(value, list) or len(value) > limit:
        raise BackupError("قائمة النسخة غير صالحة.")
    return value


def _scope(sub):
    host = sub.get("host", "").strip().lower()
    for prefix in ("http://", "https://"):
        if host.startswith(prefix):
            host = host[len(prefix):]
    host = host.rstrip("/")
    user = sub.get("user", "").strip()
    return host + "|" + user if host or user else "default"


def _active_scope(state):
    subs, idx = state.get("iptv_subs") or [], state.get("iptv_active", 0)
    return _scope(subs[idx]) if subs and isinstance(idx, int) and 0 <= idx < len(subs) else "default"


def _subscription(value):
    _mapping(value, 30)
    out = {k: _text(value.get(k, ""), 2048 if k == "host" else 1024)
           for k in ("name", "user", "pass", "host")}
    if "hosts" in value:
        out["hosts"] = [_text(h, 2048) for h in _list(value["hosts"], 50)]
    for host in [out["host"]] + out.get("hosts", []):
        check = host.lower().removeprefix("http://").removeprefix("https://")
        if any(c in check for c in ('<', '>', '"', "'", chr(92), '?', '#', '@')):
            raise BackupError("عنوان أحد الاشتراكات غير صالح.")
    return out


def _cover_url(value):
    value = _text(value, 16384)
    if not value:
        return value
    if any(ord(c) < 32 or ord(c) == 127 or c in ('"', "'", chr(96), '<', '>') for c in value):
        raise BackupError("رابط صورة داخل النسخة غير صالح.")
    try:
        parsed = urlsplit(value)
        if parsed.scheme.lower() in ("http", "https") and parsed.hostname:
            return value
        if value.startswith("/assets/") and ".." not in parsed.path.split("/") and not parsed.netloc:
            return value
    except ValueError:
        pass
    raise BackupError("صور النسخة يجب أن تستخدم روابط HTTP أو HTTPS صالحة.")


def _record(value, fields=MEDIA_FIELDS):
    out = {}
    numeric = {"pos", "dur", "ts", "pct", "start", "end", "notified_at"}
    text_fields = {"title", "name", "cover", "url", "raw", "orig", "key", "kind", "type", "ext", "scope", "channel"}
    for key, item in _mapping(value, 100).items():
        if key not in fields:
            continue
        if item is not None:
            if key in numeric:
                if type(item) not in (int, float) or not math.isfinite(item) or item < 0:
                    raise BackupError("قيمة رقمية داخل بيانات المشاهدة غير صالحة.")
            elif key in text_fields:
                _text(item, 16384)
            elif type(item) not in (str, int):
                raise BackupError("بيانات أحد عناصر المشاهدة غير صالحة.")
            if key == "cover":
                _cover_url(item)
        out[key] = item
    return out


def _records(value):
    return {k: _record(v) for k, v in _mapping(value).items()}


def _browser_settings(value):
    out = {}
    for key, item in _mapping(value, 50).items():
        if key not in BROWSER_KEYS:
            continue
        text = _text(item, 2048)
        try:
            parsed = json.loads(text)
            if key in ("myplyr_sub_style", "myplyr_audio_boost"):
                if not isinstance(parsed, dict):
                    raise ValueError()
                clean = {}
                allowed = ("size", "shadow") if key == "myplyr_sub_style" else ("enabled", "mode", "gain", "bass")
                for field in allowed:
                    if field not in parsed:
                        continue
                    v = parsed[field]
                    if field in ("shadow", "enabled") and not isinstance(v, bool):
                        raise ValueError()
                    if field == "size" and v not in ("normal", "large", "huge"):
                        raise ValueError()
                    if field == "mode" and v not in ("boost", "dialogue", "night"):
                        raise ValueError()
                    if field in ("gain", "bass") and (isinstance(v, bool) or not isinstance(v, (int, float))
                            or not math.isfinite(v) or not ((1 <= v <= 3) if field == "gain" else (-12 <= v <= 15))):
                        raise ValueError()
                    clean[field] = v
                text = _json(clean).decode("utf-8")
            elif key == "myplyr_autoplay" and not isinstance(parsed, bool):
                raise ValueError()
            elif key == "myplyr_hide_bar" and text not in ("0", "1"):
                raise ValueError()
            elif key in ("myplyr_sub_line", "myplyr_sub_bot") and (isinstance(parsed, bool)
                    or not isinstance(parsed, (int, float)) or not math.isfinite(parsed) or not 0 <= parsed <= 100):
                raise ValueError()
        except (ValueError, TypeError):
            raise BackupError("إعدادات المشغّل داخل النسخة غير صالحة.") from None
        out[key] = text
    return out


def _stremio_url(value, allow_stremio=False):
    value = _text(value, 4096).strip()
    if not value:
        return ""
    if any(ord(c) < 32 or ord(c) == 127 or c in ('"', "'", chr(96), '<', '>') for c in value):
        raise BackupError("رابط Stremio داخل النسخة غير صالح.")
    schemes = ("http", "https", "stremio") if allow_stremio else ("http", "https")
    try:
        parsed = urlsplit(value)
        if parsed.scheme.lower() in schemes and parsed.hostname:
            return value
    except ValueError:
        pass
    raise BackupError("رابط Stremio داخل النسخة غير صالح.")


def _stremio_section(value):
    _mapping(value, 20)
    out = {"version": 1}
    if "addons" in value:
        addons = []
        for entry in _list(value["addons"], 200):
            _mapping(entry, 40)
            turl = entry.get("transportUrl") or entry.get("manifestUrl") or ""
            if turl:
                _stremio_url(turl, allow_stremio=True)
            for img_k in ("logo", "background"):
                if entry.get(img_k):
                    _cover_url(entry[img_k])
            addons.append(copy.deepcopy(entry))
        out["addons"] = addons
    if "library" in value:
        library = []
        for entry in _list(value["library"], 2000):
            _mapping(entry, 30)
            if not isinstance(entry.get("id"), str) or not isinstance(entry.get("type"), str):
                raise BackupError("عنصر مكتبة Stremio داخل النسخة غير صالح.")
            _text(entry["id"], 256)
            _text(entry["type"], 64)
            if "name" in entry and entry["name"] is not None:
                _text(entry["name"], 512)
            for img_k in ("poster", "background", "logo"):
                if entry.get(img_k):
                    _cover_url(entry[img_k])
            library.append(copy.deepcopy(entry))
        out["library"] = library
    if "settings" in value:
        raw_set = _mapping(value["settings"], 30)
        clean_set = {}
        for k, v in raw_set.items():
            if k not in STREMIO_SETTING_KEYS:
                continue
            if k == "streamingServerUrl":
                clean_set[k] = _stremio_url(v) if v else ""
            elif k in ("p2pEnabled", "autoFetchSubs"):
                clean_set[k] = bool(v)
            else:
                clean_set[k] = _text(str(v or ""), 256)
        out["settings"] = clean_set
    return out


def _get_stremio_store(ctx, create=False):
    app_dir = ctx.get("APP_DIR")
    if not app_dir:
        return None
    resolved_dir = str(Path(app_dir).resolve())
    live = ctx.get("STREMIO_STORE")
    if live is not None and hasattr(live, "export_dict") and hasattr(live, "import_dict"):
        try:
            if str(Path(live.state_path).resolve().parent) == resolved_dir:
                return live
        except Exception:
            pass
    state_file = Path(resolved_dir) / "stremio_state.json"
    if not create and not state_file.is_file():
        return None
    try:
        import myplyr_stremio
        return myplyr_stremio.StremioStore(resolved_dir)
    except Exception:
        return None


def _export_stremio(ctx):
    store = _get_stremio_store(ctx, create=False)
    if store is None:
        return None
    try:
        return store.export_dict()
    except Exception:
        return None


def _import_stremio(ctx, data, merge=True):
    if not isinstance(data, dict):
        return 0
    store = _get_stremio_store(ctx, create=True)
    if store is None:
        return 0
    return store.import_dict(data, merge=merge)


def _portable(state, browser_settings=None, stremio=None):
    """Allowlist portable state, materializing scoped views without host side effects."""
    _mapping(state)
    _tree(state)
    raw, out = copy.deepcopy(state), {}
    if "iptv_subs" not in raw and (raw.get("iptv_user") or raw.get("iptv_host")):
        raw["iptv_subs"] = [{"name": "اشتراك مستعاد", "user": raw.get("iptv_user", ""),
            "pass": raw.get("iptv_pass", ""), "host": raw.get("iptv_host", "")}]
    if "iptv_subs" in raw:
        out["iptv_subs"] = [_subscription(s) for s in _list(raw["iptv_subs"], 200)]
        idx = raw.get("iptv_active", 0)
        if type(idx) is not int or idx < 0 or (out["iptv_subs"] and idx >= len(out["iptv_subs"])):
            raise BackupError("الاشتراك النشط داخل النسخة غير صالح.")
        out["iptv_active"] = idx
    if "iptv_deleted_presets" in raw:
        out["iptv_deleted_presets"] = [_text(s) for s in _list(raw["iptv_deleted_presets"], 200)]
    scoped = {}
    for key, bucket in _mapping(raw.get("scoped", {}), 500).items():
        _text(key, 4096)
        _mapping(bucket, 30)
        scoped[key] = {field: _records(bucket.get(field, {})) for field in ("favorites", "positions")}
    active = _active_scope(out)
    if raw.get("_scope") and raw["_scope"] != active:
        raise BackupError("نطاق الاشتراك الحالي غير متسق.")
    # load_state returns _scope and visible maps; disk maps are intentionally empty.
    if raw.get("_scope") or not raw.get("scoped_v1_done"):
        for field in ("favorites", "positions"):
            if field in raw:
                scoped.setdefault(active, {"favorites": {}, "positions": {}})[field].update(_records(raw[field]))
    out["scoped"] = scoped
    for field in ("history", "playlist"):
        if field in raw:
            out[field] = _records(raw[field]) if field == "history" and isinstance(raw[field], dict) else [_record(x) for x in _list(raw[field])]
    if "settings" in raw:
        out["settings"] = {k: v for k, v in _mapping(raw["settings"], 100).items()
            if k in SETTING_KEYS and (v is None or isinstance(v, (str, bool, int, float)))}
    if "epg_reminders" in raw:
        out["epg_reminders"] = {_text(k, 4096): [_record(v, REMINDER_FIELDS) for v in _list(values, 200)]
            for k, values in _mapping(raw["epg_reminders"], 500).items()}
    if browser_settings is not None or "browser_settings" in raw:
        out["browser_settings"] = _browser_settings(browser_settings if browser_settings is not None else raw["browser_settings"])
    stremio_src = stremio if stremio is not None else raw.get("stremio")
    if stremio_src is not None:
        out["stremio"] = _stremio_section(stremio_src)
    if len(_json(out)) > MAX_PLAIN_BYTES - 2048:
        raise BackupError("البيانات أكبر من حد النسخة (5 ميغابايت).", "too_large")
    return out

def _password(value):
    if not isinstance(value, str) or not 8 <= len(value) <= 1024:
        raise BackupError("استخدم كلمة مرور من 8 أحرف على الأقل (وبحد أقصى 1024).", "invalid_password")
    return value


def _crypto():
    try:
        from cryptography.hazmat.primitives.ciphers.aead import AESGCM
        from cryptography.hazmat.primitives.kdf.scrypt import Scrypt
        from cryptography.exceptions import InvalidTag
        return AESGCM, Scrypt, InvalidTag
    except ImportError:
        raise BackupError("ميزة التشفير غير متوفرة في هذه النسخة من التطبيق.", "crypto_unavailable") from None


def _b64(raw):
    return base64.b64encode(raw).decode("ascii")


def _unb64(text, limit, exact=None):
    if not isinstance(text, str) or len(text) > ((limit + 2) // 3) * 4:
        raise BackupError("حجم ملف النسخة يتجاوز الحد المسموح.", "too_large")
    try:
        raw = base64.b64decode(text, validate=True)
    except (ValueError, TypeError):
        raise BackupError("ترميز ملف النسخة غير صالح.") from None
    if len(raw) > limit or (exact is not None and len(raw) != exact):
        raise BackupError("بيانات التشفير داخل النسخة غير صالحة.")
    return raw


def _seal(state, password):
    AESGCM, Scrypt, _ = _crypto()
    salt, nonce = os.urandom(16), os.urandom(12)
    header = {"format": FORMAT, "version": VERSION, "cipher": "AES-256-GCM",
        "kdf": {"name": "scrypt", "n": KDF_N, "r": KDF_R, "p": KDF_P, "salt": _b64(salt)}, "nonce": _b64(nonce)}
    payload = _json({"schema": VERSION, "created_at": datetime.now(timezone.utc).isoformat(), "state": state})
    if len(payload) > MAX_PLAIN_BYTES:
        raise BackupError("حجم النسخة يتجاوز الحد المسموح.", "too_large")
    key = Scrypt(salt=salt, length=32, n=KDF_N, r=KDF_R, p=KDF_P).derive(password.encode("utf-8"))
    header["ciphertext"] = _b64(AESGCM(key).encrypt(nonce, payload, _json(header)))
    raw = _json(header)
    if len(raw) > MAX_FILE_BYTES:
        raise BackupError("حجم النسخة يتجاوز الحد المسموح.", "too_large")
    return raw


def _open(data, password):
    AESGCM, Scrypt, InvalidTag = _crypto()
    envelope = _parse(_unb64(data, MAX_FILE_BYTES), MAX_FILE_BYTES)
    _mapping(envelope, 10)
    if set(envelope) != {"format", "version", "cipher", "kdf", "nonce", "ciphertext"}:
        raise BackupError("صيغة ملف النسخة غير معروفة.")
    kdf = envelope["kdf"]
    if (envelope["format"] != FORMAT or type(envelope["version"]) is not int or envelope["version"] != VERSION
            or envelope["cipher"] != "AES-256-GCM" or not isinstance(kdf, dict)
            or set(kdf) != {"name", "n", "r", "p", "salt"} or kdf["name"] != "scrypt"
            or any(type(kdf[k]) is not int for k in ("n", "r", "p"))
            or (kdf["n"], kdf["r"], kdf["p"]) != (KDF_N, KDF_R, KDF_P)):
        raise BackupError("إصدار النسخة أو إعدادات التشفير غير مدعومة.")
    salt = _unb64(kdf["salt"], 16, 16)
    nonce = _unb64(envelope["nonce"], 12, 12)
    cipher = _unb64(envelope["ciphertext"], MAX_PLAIN_BYTES + 16)
    if len(cipher) < 16:
        raise BackupError("ملف النسخة غير مكتمل.")
    header = {k: v for k, v in envelope.items() if k != "ciphertext"}
    key = Scrypt(salt=salt, length=32, n=KDF_N, r=KDF_R, p=KDF_P).derive(password.encode("utf-8"))
    try:
        raw = AESGCM(key).decrypt(nonce, cipher, _json(header))
    except InvalidTag:
        raise BackupError("كلمة المرور غير صحيحة أو الملف تالف أو تم تعديله.", "authentication_failed") from None
    payload = _parse(raw, MAX_PLAIN_BYTES)
    if not isinstance(payload, dict) or type(payload.get("schema")) is not int or payload["schema"] != VERSION or not isinstance(payload.get("state"), dict):
        raise BackupError("محتوى النسخة غير صالح.")
    _tree(payload)
    return _portable(payload["state"]), str(payload.get("created_at", ""))[:80]


def _summary(state):
    scopes = state.get("scoped", {})
    stremio = state.get("stremio") or {}
    return {"subscriptions": len(state.get("iptv_subs", [])), "scopes": len(scopes),
        "favorites": sum(len(x.get("favorites", {})) for x in scopes.values()),
        "positions": sum(len(x.get("positions", {})) for x in scopes.values()),
        "history": len(state.get("history", [])), "playlist": len(state.get("playlist", [])),
        "settings": len(state.get("settings", {})) + len(state.get("browser_settings", {})),
        "reminders": sum(len(x) for x in state.get("epg_reminders", {}).values()),
        "stremio_addons": len(stremio.get("addons", [])),
        "stremio_library": len(stremio.get("library", []))}


def _identity(record):
    if isinstance(record, dict):
        return (str(record.get("scope", "")), str(record.get("kind", "")),
            str(record.get("id") or record.get("key") or record.get("url") or record.get("orig") or record.get("title") or _json(record)))
    return _json(record)


def _merge_list(old, new):
    result, seen = copy.deepcopy(old), {_identity(x) for x in old}
    for item in new:
        identity = _identity(item)
        if identity not in seen:
            result.append(copy.deepcopy(item))
            seen.add(identity)
    return result


def _timestamp(record):
    value = record.get("ts", 0)
    return value if isinstance(value, (int, float)) and not isinstance(value, bool) else 0


def _merge_portable(old, new):
    result = copy.deepcopy(old)
    subs = result.setdefault("iptv_subs", [])
    seen = {_scope(s) for s in subs}
    for sub in new.get("iptv_subs", []):
        if _scope(sub) not in seen:
            subs.append(copy.deepcopy(sub))
            seen.add(_scope(sub))
    if not old.get("iptv_subs"):
        result["iptv_active"] = new.get("iptv_active", 0)
    for scope, bucket in new.get("scoped", {}).items():
        current = result.setdefault("scoped", {}).setdefault(scope, {"favorites": {}, "positions": {}})
        for field in ("favorites", "positions"):
            target = current.setdefault(field, {})
            for key, record in bucket[field].items():
                if key not in target or (field == "positions" and _timestamp(record) > _timestamp(target[key])):
                    target[key] = copy.deepcopy(record)
    for field in ("settings", "browser_settings"):
        if field in new:
            result[field] = {**new[field], **result.get(field, {})}
    if "iptv_deleted_presets" in new:
        result["iptv_deleted_presets"] = list(dict.fromkeys(result.get("iptv_deleted_presets", []) + new["iptv_deleted_presets"]))
    if "playlist" in new:
        result["playlist"] = _merge_list(result.get("playlist", []), new["playlist"])
    if "history" in new:
        def items(value):
            return list(value.values()) if isinstance(value, dict) else value
        result["history"] = _merge_list(items(result.get("history", [])), items(new["history"]))
    for scope, values in new.get("epg_reminders", {}).items():
        dest = result.setdefault("epg_reminders", {})
        dest[scope] = _merge_list(dest.get(scope, []), values)
    if "stremio" in new:
        old_st = copy.deepcopy(result.get("stremio") or {"version": 1, "addons": [], "library": [], "settings": {}})
        new_st = new["stremio"]
        merged_addons = list(old_st.get("addons", []))
        seen_urls = {str(a.get("transportUrl") or a.get("manifestUrl") or "").strip().lower() for a in merged_addons}
        for addon in new_st.get("addons", []):
            key = str(addon.get("transportUrl") or addon.get("manifestUrl") or "").strip().lower()
            if key and key not in seen_urls:
                merged_addons.append(copy.deepcopy(addon))
                seen_urls.add(key)
        merged_lib = list(old_st.get("library", []))
        seen_lib = {(str(x.get("type", "")), str(x.get("id", ""))) for x in merged_lib}
        for item in new_st.get("library", []):
            key = (str(item.get("type", "")), str(item.get("id", "")))
            if key not in seen_lib:
                merged_lib.append(copy.deepcopy(item))
                seen_lib.add(key)
        merged_settings = dict(old_st.get("settings", {}))
        for k, v in (new_st.get("settings") or {}).items():
            if v or not merged_settings.get(k):
                merged_settings[k] = v
        result["stremio"] = {"version": 1, "addons": merged_addons, "library": merged_lib, "settings": merged_settings}
    return _portable(result)


def _apply(current, portable):
    """Preserve local/runtime/trust settings; reset only the portable portion."""
    out = copy.deepcopy(current)
    for key in PORTABLE_KEYS | {"_scope", "scoped_v1_done", "iptv_user", "iptv_pass", "iptv_host", "iptv_seed_v2"}:
        out.pop(key, None)
    out.update(copy.deepcopy(portable))
    out.pop("stremio", None)
    out["scoped_v1_done"] = True
    subs, idx = out.get("iptv_subs", []), out.get("iptv_active", 0)
    if subs:
        selected = subs[idx]
        out.update({"iptv_host": selected.get("host", ""), "iptv_user": selected.get("user", ""),
            "iptv_pass": selected.get("pass", ""), "iptv_seed_v2": True})
    scope = _active_scope(out)
    out["_scope"] = scope
    bucket = out.get("scoped", {}).get(scope, {})
    for field in ("favorites", "positions"):
        out[field] = copy.deepcopy(bucket.get(field, {}))
    return out

def _active_downloads(ctx):
    downloader = ctx.get("downloader")
    if downloader is None:
        return False
    helper = getattr(downloader, "has_active_workers", None)
    if callable(helper) and helper():
        return True
    for item in downloader.listing():
        if item.get("status") in {"running", "queued", "preparing", "downloading", "merging", "pausing", "cancelling"}:
            return True
    for job in list(getattr(downloader, "jobs", {}).values()):
        for name in ("thread", "_thread", "worker", "_worker"):
            worker = getattr(job, name, None)
            if hasattr(worker, "is_alive") and worker.is_alive():
                return True
        for name in ("proc", "_proc", "process"):
            proc = getattr(job, name, None)
            if hasattr(proc, "poll") and proc.poll() is None:
                return True
    return False


def _snapshot(ctx, state, password):
    parent = Path(ctx["APP_DIR"]).resolve()
    folder = parent / "backups"
    # Reject symbolic links/junctions that send the local snapshot elsewhere.
    if folder.is_symlink() or (folder.exists() and folder.resolve().parent != parent):
        raise BackupError("مجلد النسخ المحلي غير آمن؛ لم تُغيّر البيانات.", "snapshot_failed")
    folder.mkdir(parents=True, exist_ok=True)
    filename = "pre-restore-" + datetime.now().strftime("%Y%m%d-%H%M%S-") + secrets.token_hex(4) + ".myplyrbak"
    path, temp = folder / filename, folder / (filename + ".tmp")
    raw = _seal(state, password)
    try:
        with open(temp, "xb") as fh:
            fh.write(raw)
            fh.flush()
            os.fsync(fh.fileno())
        os.replace(temp, path)
    finally:
        if temp.exists():
            temp.unlink()
    return filename


def _prune():
    now = time.monotonic()
    for token in list(_PREVIEWS):
        if _PREVIEWS[token]["expires"] <= now:
            del _PREVIEWS[token]


def _restore(body, ctx):
    from contextlib import nullcontext
    mode, token = body.get("mode"), body.get("token")
    if mode not in ("merge", "replace"):
        raise BackupError("اختر الدمج أو الاستبدال.", "invalid_mode")
    if not isinstance(token, str) or len(token) > 128:
        raise BackupError("أعد معاينة النسخة أولًا.", "invalid_token")
    with _PREVIEW_LOCK:
        _prune()
        entry = _PREVIEWS.get(token)
        if entry is None or entry["context"] != str(Path(ctx["APP_DIR"]).resolve()):
            raise BackupError("انتهت المعاينة أو استُخدمت؛ أعد اختيار الملف ومعاينته.", "invalid_token")
    downloader = ctx.get("downloader")
    # The upgraded downloader uses an RLock. Hold it across validation + commit
    # so start/resume cannot launch a worker during the restore transaction.
    guard = getattr(downloader, "_lock", None)
    with guard if guard is not None else nullcontext():
        if _active_downloads(ctx):
            raise BackupError("أوقف التحميلات وانتظر توقف محركاتها قبل الاستعادة.", "downloads_active")
        with ctx["_state_lock"]:
            current = ctx["load_state"]()
            previous = _portable(current, body.get("browser_settings"), stremio=_export_stremio(ctx))
            incoming = _portable(entry["state"])
            restored = _merge_portable(previous, incoming) if mode == "merge" else incoming
            final = _apply(current, restored)
            with _PREVIEW_LOCK:
                _PREVIEWS.pop(token, None)
            snapshot = _snapshot(ctx, previous, entry["password"])
            ctx["save_state"](final)
            if "stremio" in incoming:
                _import_stremio(ctx, incoming["stremio"], merge=(mode == "merge"))
    warning = ""
    hook = ctx.get("invalidate_after_restore")
    if callable(hook):
        try:
            hook()
        except Exception:
            warning = "حُفظت البيانات؛ أعد تشغيل التطبيق لتحديث القوائم المحلية."
    return {"ok": True, "mode": mode, "summary": _summary(restored), "snapshot": snapshot,
        "snapshot_password": "same_as_import", "browser_settings": restored.get("browser_settings", {}),
        "warning": warning, "restart_recommended": True}


def handle_api(path, body, ctx):
    if path not in ("/api/backup_export", "/api/backup_preview", "/api/backup_restore"):
        return None
    try:
        if not isinstance(body, dict):
            raise BackupError("طلب النسخة غير صالح.")
        with _OPERATION_LOCK:
            if path == "/api/backup_export":
                password = _password(body.get("password"))
                with ctx["_state_lock"]:
                    state = _portable(ctx["load_state"](), body.get("browser_settings"), stremio=_export_stremio(ctx))
                raw = _seal(state, password)
                return {"ok": True, "data": _b64(raw),
                    "filename": "MyPlyr-" + datetime.now().strftime("%Y%m%d-%H%M%S") + ".myplyrbak",
                    "summary": _summary(state), "bytes": len(raw)}
            if path == "/api/backup_preview":
                password = _password(body.get("password"))
                state, created = _open(body.get("data"), password)
                token = secrets.token_urlsafe(32)
                with _PREVIEW_LOCK:
                    _prune()
                    while len(_PREVIEWS) >= MAX_PREVIEWS:
                        del _PREVIEWS[next(iter(_PREVIEWS))]
                    _PREVIEWS[token] = {"expires": time.monotonic() + PREVIEW_TTL, "state": state,
                        "password": password, "context": str(Path(ctx["APP_DIR"]).resolve())}
                return {"ok": True, "token": token, "expires_in": PREVIEW_TTL,
                    "summary": _summary(state), "created_at": created, "warnings": [
                    "النسخة تشمل بيانات دخول الاشتراكات؛ لن يُتصل بمزوّدها أثناء الاستعادة.",
                    "الدمج يحافظ على الاشتراكات والإعدادات الحالية ويضيف الجديد، ويختار أحدث مواضع المشاهدة داخل نطاق كل اشتراك.",
                    "الاستبدال يستبدل البيانات الشخصية فقط. مسارات الجهاز وإعدادات الأمان والتحديث لا تُستورد."]}
            return _restore(body, ctx)
    except BackupError as exc:
        return {"ok": False, "error": str(exc), "code": exc.code}
    except Exception:
        # Do not expose decrypted credentials, filesystem paths, or exception text.
        return {"ok": False, "error": "تعذّرت العملية؛ لم تُستكمل الاستعادة. تحقق من مساحة التخزين وصلاحيات المجلد.", "code": "backup_failed"}

