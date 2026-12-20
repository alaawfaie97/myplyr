# -*- coding: utf-8 -*-
"""Optional Trakt.tv Watched Sync Engine for MyPlyr Desktop.

Pure Python 3.11 standard-library implementation providing:
- Thread-safe atomic persistence to ``trakt_state.json``
- Trakt OAuth Device Code authentication (``start_device_auth``, ``poll_device_token``)
  with clean handling of HTTP 200 / 400 / 404 / 409 / 410 / 418 / 429 and automatic
  refresh-token renewal
- Watched movies & episodes sync (``sync_watched``), immediate local + remote
  ``mark_watched``, lookup (``is_watched``, ``get_watched_map``), sanitized status
  (``get_status``), and clean ``disconnect``
"""
from __future__ import annotations

import copy
from datetime import datetime, timezone
import gzip
import json
import os
import re
import ssl
import threading
import time
from typing import Any, Dict, Optional, Tuple
import urllib.error
import urllib.request
import zlib

__all__ = [
    "TRAKT_API_BASE",
    "TRAKT_API_VERSION",
    "TraktClient",
    "get_trakt_client",
]

TRAKT_API_BASE = "https://api.trakt.tv"
TRAKT_API_VERSION = "2"

_USER_AGENT = "MyPlyr/7.21.0 (Windows; Trakt-Sync/2)"
_MAX_RESP_BYTES = 10 * 1024 * 1024
_SSL_CTX = ssl.create_default_context()
_CTRL_RE = re.compile(r"[\x00-\x1f\x7f]")


def _clean_text(val: Any, limit: int = 512) -> str:
    if val is None:
        return ""
    s = _CTRL_RE.sub("", str(val)).replace("\x00", "").strip()
    return s[:limit] if limit and len(s) > limit else s


def _safe_int(val: Any, default: int = 0) -> int:
    if isinstance(val, bool) or val is None:
        return default
    try:
        return int(val)
    except (TypeError, ValueError):
        return default


def _utc_iso_now() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z")


def _normalize_imdb(raw: Any) -> str:
    s = _clean_text(raw, 128)
    if not s:
        return ""
    return s.split(":", 1)[0].strip().lower()


def _normalize_episode_key(content_id: str, season: int = 0, episode: int = 0) -> str:
    raw = _clean_text(content_id, 256)
    if not raw:
        return ""
    parts = raw.split(":")
    base = parts[0].strip().lower()
    if len(parts) >= 3:
        s_val = _safe_int(parts[1], season)
        e_val = _safe_int(parts[2], episode)
    else:
        s_val = _safe_int(season, 0)
        e_val = _safe_int(episode, 0)
    if not base or s_val <= 0 or e_val <= 0:
        return ""
    return f"{base}:{s_val}:{e_val}"


def _decompress_body(raw: bytes, encoding: str) -> bytes:
    enc = (encoding or "").lower().strip()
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


class TraktClient:
    """Thread-safe optional Trakt.tv Device Auth & Watched Sync client."""

    def __init__(
        self,
        app_dir: Optional[str] = None,
        state_path: Optional[str] = None,
        api_base: str = TRAKT_API_BASE,
    ) -> None:
        if state_path:
            self._state_path = os.path.abspath(str(state_path))
        else:
            base = os.path.abspath(str(app_dir or "."))
            self._state_path = os.path.join(base, "trakt_state.json")
        self._api_base = str(api_base or TRAKT_API_BASE).rstrip("/")
        self._lock = threading.RLock()
        self._state = self._load_state()

    @property
    def state_path(self) -> str:
        return self._state_path

    @staticmethod
    def _default_state() -> Dict[str, Any]:
        return {
            "clientId": "",
            "clientSecret": "",
            "accessToken": "",
            "refreshToken": "",
            "expiresAt": 0,
            "username": "",
            "watchedMovies": {},
            "watchedEpisodes": {},
            "lastSyncAt": 0,
        }

    def _load_state(self) -> Dict[str, Any]:
        state = self._default_state()
        if os.path.isfile(self._state_path):
            try:
                with open(self._state_path, "r", encoding="utf-8") as fh:
                    loaded = json.load(fh)
                if isinstance(loaded, dict):
                    state["clientId"] = _clean_text(loaded.get("clientId"), 256)
                    state["clientSecret"] = _clean_text(loaded.get("clientSecret"), 256)
                    state["accessToken"] = _clean_text(loaded.get("accessToken"), 2048)
                    state["refreshToken"] = _clean_text(loaded.get("refreshToken"), 2048)
                    state["expiresAt"] = max(0, _safe_int(loaded.get("expiresAt"), 0))
                    state["username"] = _clean_text(loaded.get("username"), 128)
                    state["lastSyncAt"] = max(0, _safe_int(loaded.get("lastSyncAt"), 0))

                    wm = loaded.get("watchedMovies")
                    if isinstance(wm, dict):
                        state["watchedMovies"] = {
                            _normalize_imdb(k): _clean_text(v, 64)
                            for k, v in wm.items()
                            if _normalize_imdb(k)
                        }
                    we = loaded.get("watchedEpisodes")
                    if isinstance(we, dict):
                        cleaned_ep: Dict[str, str] = {}
                        for k, v in we.items():
                            nk = _normalize_episode_key(str(k))
                            if nk:
                                cleaned_ep[nk] = _clean_text(v, 64)
                        state["watchedEpisodes"] = cleaned_ep
            except (OSError, ValueError, TypeError):
                pass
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

    # ------------------------------------------------------------------
    # HTTP Transport
    # ------------------------------------------------------------------

    def _http_request(
        self,
        method: str,
        path: str,
        payload: Optional[dict] = None,
        auth_token: str = "",
        client_id: str = "",
        timeout: float = 15.0,
    ) -> Tuple[int, Any]:
        url = f"{self._api_base}/{path.lstrip('/')}"
        headers = {
            "User-Agent": _USER_AGENT,
            "Accept": "application/json",
            "Accept-Encoding": "gzip, deflate",
            "Content-Type": "application/json",
            "trakt-api-version": TRAKT_API_VERSION,
        }
        cid = _clean_text(client_id, 256)
        if cid:
            headers["trakt-api-key"] = cid
        if auth_token:
            headers["Authorization"] = f"Bearer {auth_token}"

        body_bytes = json.dumps(payload, ensure_ascii=False).encode("utf-8") if payload is not None else None
        req = urllib.request.Request(url, data=body_bytes, headers=headers, method=method)
        ctx = _SSL_CTX if url.lower().startswith("https://") else None

        try:
            with urllib.request.urlopen(req, timeout=max(1.0, float(timeout)), context=ctx) as resp:
                status = int(getattr(resp, "status", None) or resp.getcode() or 200)
                resp_hdrs = {k.lower(): v for k, v in resp.headers.items()} if resp.headers else {}
                raw = resp.read(_MAX_RESP_BYTES)
                data = _decompress_body(raw, resp_hdrs.get("content-encoding", ""))
                parsed = json.loads(data.decode("utf-8", "replace")) if data.strip() else None
                return status, parsed
        except urllib.error.HTTPError as exc:
            status = int(getattr(exc, "code", 0) or 0)
            parsed = None
            try:
                raw = exc.read(64 * 1024)
                if raw:
                    enc = exc.headers.get("Content-Encoding", "") if exc.headers else ""
                    data = _decompress_body(raw, enc)
                    parsed = json.loads(data.decode("utf-8", "replace"))
            except Exception:
                parsed = None
            return status, parsed

    def _refresh_token_if_needed(self) -> bool:
        with self._lock:
            access = self._state["accessToken"]
            refresh = self._state["refreshToken"]
            expires_at = self._state["expiresAt"]
            cid = self._state["clientId"]
            csecret = self._state["clientSecret"]

        if not access:
            return False
        if not refresh or expires_at <= 0 or time.time() < (expires_at - 300):
            return True

        try:
            status, data = self._http_request(
                "POST",
                "/oauth/token",
                payload={
                    "refresh_token": refresh,
                    "client_id": cid,
                    "client_secret": csecret,
                    "redirect_uri": "urn:ietf:wg:oauth:2.0:oob",
                    "grant_type": "refresh_token",
                },
                client_id=cid,
                timeout=15.0,
            )
            if status == 200 and isinstance(data, dict) and data.get("access_token"):
                created_at = _safe_int(data.get("created_at"), int(time.time()))
                expires_in = _safe_int(data.get("expires_in"), 7776000)
                with self._lock:
                    self._state["accessToken"] = _clean_text(data.get("access_token"), 2048)
                    if data.get("refresh_token"):
                        self._state["refreshToken"] = _clean_text(data.get("refresh_token"), 2048)
                    self._state["expiresAt"] = created_at + expires_in
                    self._save_locked()
                return True
        except Exception:
            pass
        return True

    # ------------------------------------------------------------------
    # Device Code OAuth
    # ------------------------------------------------------------------

    def start_device_auth(self, client_id: str, client_secret: str = "") -> Dict[str, Any]:
        """Begin Trakt OAuth Device Code authorization flow."""
        cid = _clean_text(client_id, 256)
        csecret = _clean_text(client_secret, 256)
        if not cid:
            return {"ok": False, "error": "يرجى إدخال Trakt Client ID"}

        with self._lock:
            self._state["clientId"] = cid
            self._state["clientSecret"] = csecret
            self._save_locked()

        try:
            status, data = self._http_request(
                "POST",
                "/oauth/device/code",
                payload={"client_id": cid},
                client_id=cid,
                timeout=15.0,
            )
        except Exception as exc:
            return {"ok": False, "error": f"تعذّر الاتصال بخادم Trakt: {exc}"}

        if status != 200 or not isinstance(data, dict) or not data.get("device_code"):
            err_msg = ""
            if isinstance(data, dict):
                err_msg = _clean_text(data.get("error_description") or data.get("error"), 240)
            return {
                "ok": False,
                "error": err_msg or f"فشل بدء التفعيل مع Trakt (HTTP {status})",
            }

        return {
            "ok": True,
            "device_code": _clean_text(data.get("device_code"), 512),
            "user_code": _clean_text(data.get("user_code"), 64),
            "verification_url": _clean_text(data.get("verification_url") or "https://trakt.tv/activate", 256),
            "expires_in": max(60, _safe_int(data.get("expires_in"), 600)),
            "interval": max(2, _safe_int(data.get("interval"), 5)),
        }

    def poll_device_token(self, device_code: str) -> Dict[str, Any]:
        """Poll ``POST /oauth/device/token`` and handle 200/400/404/409/410/418/429 cleanly."""
        dcode = _clean_text(device_code, 512)
        if not dcode:
            return {"ok": False, "pending": False, "connected": False, "error": "رمز الجهاز مفقود"}

        with self._lock:
            cid = self._state["clientId"]
            csecret = self._state["clientSecret"]

        if not cid:
            return {"ok": False, "pending": False, "connected": False, "error": "لم يتم إعداد Trakt Client ID"}

        payload: Dict[str, Any] = {"code": dcode, "client_id": cid}
        if csecret:
            payload["client_secret"] = csecret

        try:
            status, data = self._http_request(
                "POST",
                "/oauth/device/token",
                payload=payload,
                client_id=cid,
                timeout=15.0,
            )
        except Exception as exc:
            return {"ok": False, "pending": False, "connected": False, "error": f"خطأ اتصال Trakt: {exc}"}

        if status == 400:
            return {"ok": True, "pending": True, "connected": False}
        if status == 429:
            return {"ok": True, "pending": True, "slowDown": True, "connected": False}
        if status == 404:
            return {"ok": False, "pending": False, "connected": False, "error": "رمز التفعيل غير صالح (404)"}
        if status == 409:
            return {"ok": False, "pending": False, "connected": False, "error": "تم استخدام رمز التفعيل مسبقاً (409)"}
        if status == 410:
            return {
                "ok": False,
                "pending": False,
                "connected": False,
                "expired": True,
                "error": "انتهت صلاحية رمز التفعيل؛ أعد المحاولة (410)",
            }
        if status == 418:
            return {
                "ok": False,
                "pending": False,
                "connected": False,
                "denied": True,
                "error": "تم رفض التفويض في حساب Trakt (418)",
            }

        if status != 200 or not isinstance(data, dict) or not data.get("access_token"):
            return {
                "ok": False,
                "pending": False,
                "connected": False,
                "error": f"استجابة غير متوقعة من Trakt (HTTP {status})",
            }

        access_token = _clean_text(data.get("access_token"), 2048)
        refresh_token = _clean_text(data.get("refresh_token"), 2048)
        created_at = _safe_int(data.get("created_at"), int(time.time()))
        expires_in = _safe_int(data.get("expires_in"), 7776000)

        username = ""
        try:
            me_status, me_data = self._http_request(
                "GET",
                "/users/me",
                auth_token=access_token,
                client_id=cid,
                timeout=10.0,
            )
            if me_status == 200 and isinstance(me_data, dict):
                username = _clean_text(
                    me_data.get("username") or (me_data.get("ids") or {}).get("slug"),
                    128,
                )
        except Exception:
            pass

        with self._lock:
            self._state["accessToken"] = access_token
            self._state["refreshToken"] = refresh_token
            self._state["expiresAt"] = created_at + expires_in
            self._state["username"] = username or self._state.get("username") or "Trakt"
            self._save_locked()
            final_user = self._state["username"]

        return {
            "ok": True,
            "pending": False,
            "connected": True,
            "username": final_user,
        }

    # ------------------------------------------------------------------
    # Watched Sync & Scrobble/Mark Watched
    # ------------------------------------------------------------------

    def sync_watched(self) -> Dict[str, Any]:
        """Pull watched movies & shows from Trakt and refresh local lookup maps."""
        self._refresh_token_if_needed()
        with self._lock:
            token = self._state["accessToken"]
            cid = self._state["clientId"]
        if not token or not cid:
            return {"ok": False, "error": "حساب Trakt غير مرتبط"}

        try:
            m_status, m_data = self._http_request(
                "GET", "/sync/watched/movies", auth_token=token, client_id=cid, timeout=20.0
            )
            s_status, s_data = self._http_request(
                "GET", "/sync/watched/shows", auth_token=token, client_id=cid, timeout=20.0
            )
        except Exception as exc:
            return {"ok": False, "error": f"تعذّرت المزامنة مع Trakt: {exc}"}

        if m_status == 401 or s_status == 401:
            return {"ok": False, "error": "انتهت صلاحية جلسة Trakt؛ أعد ربط الحساب (401)"}
        if m_status != 200 or s_status != 200:
            return {"ok": False, "error": f"فشلت مزامنة Trakt (HTTP {m_status}/{s_status})"}

        watched_movies: Dict[str, str] = {}
        if isinstance(m_data, list):
            for entry in m_data:
                if not isinstance(entry, dict):
                    continue
                movie = entry.get("movie") if isinstance(entry.get("movie"), dict) else {}
                ids = movie.get("ids") if isinstance(movie.get("ids"), dict) else {}
                imdb = _normalize_imdb(ids.get("imdb"))
                if imdb:
                    watched_movies[imdb] = _clean_text(
                        entry.get("last_watched_at") or entry.get("last_updated_at") or _utc_iso_now(),
                        64,
                    )

        watched_episodes: Dict[str, str] = {}
        if isinstance(s_data, list):
            for entry in s_data:
                if not isinstance(entry, dict):
                    continue
                show = entry.get("show") if isinstance(entry.get("show"), dict) else {}
                ids = show.get("ids") if isinstance(show.get("ids"), dict) else {}
                imdb = _normalize_imdb(ids.get("imdb"))
                if not imdb:
                    continue
                for season_obj in (entry.get("seasons") or []):
                    if not isinstance(season_obj, dict):
                        continue
                    s_num = _safe_int(season_obj.get("number"), -1)
                    if s_num <= 0:
                        continue
                    for ep_obj in (season_obj.get("episodes") or []):
                        if not isinstance(ep_obj, dict):
                            continue
                        e_num = _safe_int(ep_obj.get("number"), -1)
                        if e_num <= 0:
                            continue
                        watched_episodes[f"{imdb}:{s_num}:{e_num}"] = _clean_text(
                            ep_obj.get("last_watched_at") or entry.get("last_watched_at") or _utc_iso_now(),
                            64,
                        )

        now_ms = int(time.time() * 1000)
        with self._lock:
            self._state["watchedMovies"] = watched_movies
            self._state["watchedEpisodes"] = watched_episodes
            self._state["lastSyncAt"] = now_ms
            self._save_locked()

        return {
            "ok": True,
            "watchedMovies": copy.deepcopy(watched_movies),
            "watchedEpisodes": copy.deepcopy(watched_episodes),
            "watchedCount": len(watched_movies) + len(watched_episodes),
            "lastSyncAt": now_ms,
        }

    def mark_watched(
        self,
        media_type: str,
        imdb_id: str,
        season: int = 0,
        episode: int = 0,
    ) -> Dict[str, Any]:
        """Mark a movie or series episode watched locally and push to Trakt ``POST /sync/history``."""
        raw_id = _clean_text(imdb_id, 256)
        if not raw_id:
            return {"ok": False, "error": "معرّف IMDb مطلوب"}

        parts = raw_id.split(":")
        base_imdb = _normalize_imdb(parts[0])
        if not base_imdb:
            return {"ok": False, "error": "معرّف IMDb غير صالح"}

        s_num = _safe_int(season, 0)
        e_num = _safe_int(episode, 0)
        if len(parts) >= 3:
            if s_num <= 0:
                s_num = _safe_int(parts[1], 0)
            if e_num <= 0:
                e_num = _safe_int(parts[2], 0)

        mtype = str(media_type or "").strip().lower()
        is_episode = (mtype == "series") or (s_num > 0 and e_num > 0)
        watched_at = _utc_iso_now()

        if is_episode:
            if s_num <= 0 or e_num <= 0:
                return {"ok": False, "error": "رقم الموسم والحلقة مطلوبان لتسجيل مشاهدة حلقة"}
            ep_key = f"{base_imdb}:{s_num}:{e_num}"
            body = {
                "shows": [
                    {
                        "ids": {"imdb": base_imdb},
                        "seasons": [
                            {
                                "number": s_num,
                                "episodes": [{"number": e_num, "watched_at": watched_at}],
                            }
                        ],
                    }
                ]
            }
            with self._lock:
                self._state["watchedEpisodes"][ep_key] = watched_at
                self._save_locked()
        else:
            body = {
                "movies": [
                    {
                        "ids": {"imdb": base_imdb},
                        "watched_at": watched_at,
                    }
                ]
            }
            with self._lock:
                self._state["watchedMovies"][base_imdb] = watched_at
                self._save_locked()

        self._refresh_token_if_needed()
        with self._lock:
            token = self._state["accessToken"]
            cid = self._state["clientId"]
            total_count = len(self._state["watchedMovies"]) + len(self._state["watchedEpisodes"])

        synced_remote = False
        remote_error = ""
        if token and cid:
            try:
                status, _data = self._http_request(
                    "POST",
                    "/sync/history",
                    payload=body,
                    auth_token=token,
                    client_id=cid,
                    timeout=15.0,
                )
                synced_remote = 200 <= status < 300
                if not synced_remote:
                    remote_error = f"HTTP {status}"
            except Exception as exc:
                remote_error = str(exc)[:240]

        res: Dict[str, Any] = {
            "ok": True,
            "syncedRemote": synced_remote,
            "watchedCount": total_count,
        }
        if remote_error:
            res["remoteError"] = remote_error
        return res

    # ------------------------------------------------------------------
    # Queries & Disconnect
    # ------------------------------------------------------------------

    def is_watched(self, media_type: str, content_id: str) -> bool:
        """Check whether a movie (``tt...``) or episode (``tt...:S:E``) is marked watched."""
        cid = _clean_text(content_id, 256)
        if not cid:
            return False
        mtype = str(media_type or "").strip().lower()
        with self._lock:
            if mtype == "series" or ":" in cid:
                ep_key = _normalize_episode_key(cid)
                return bool(ep_key and ep_key in self._state["watchedEpisodes"])
            imdb = _normalize_imdb(cid)
            return bool(imdb and imdb in self._state["watchedMovies"])

    def get_watched_map(self) -> Dict[str, Any]:
        """Return copies of watchedMovies, watchedEpisodes, and total watchedCount."""
        with self._lock:
            wm = copy.deepcopy(self._state["watchedMovies"])
            we = copy.deepcopy(self._state["watchedEpisodes"])
        return {
            "watchedMovies": wm,
            "watchedEpisodes": we,
            "watchedCount": len(wm) + len(we),
        }

    def get_status(self) -> Dict[str, Any]:
        """Return public sanitized Trakt status (never exposes OAuth tokens or clientSecret)."""
        with self._lock:
            connected = bool(self._state["accessToken"] and self._state["clientId"])
            wm = copy.deepcopy(self._state["watchedMovies"])
            we = copy.deepcopy(self._state["watchedEpisodes"])
            return {
                "ok": True,
                "connected": connected,
                "username": self._state["username"] if connected else "",
                "clientId": self._state["clientId"],
                "lastSyncAt": int(self._state["lastSyncAt"]),
                "watchedCount": len(wm) + len(we),
                "watchedMovies": wm,
                "watchedEpisodes": we,
            }

    def disconnect(self) -> Dict[str, Any]:
        """Clear saved OAuth tokens, username, and local watched caches."""
        with self._lock:
            self._state["accessToken"] = ""
            self._state["refreshToken"] = ""
            self._state["expiresAt"] = 0
            self._state["username"] = ""
            self._state["watchedMovies"] = {}
            self._state["watchedEpisodes"] = {}
            self._state["lastSyncAt"] = 0
            self._save_locked()
        return {"ok": True, "connected": False}


_CLIENTS_LOCK = threading.Lock()
_CLIENTS: Dict[str, TraktClient] = {}


def get_trakt_client(app_dir: Optional[str] = None) -> TraktClient:
    """Return a thread-safe singleton ``TraktClient`` for ``app_dir``."""
    with _CLIENTS_LOCK:
        resolved = os.path.abspath(str(app_dir or os.getcwd()))
        key = os.path.normcase(resolved)
        client = _CLIENTS.get(key)
        if client is None:
            client = TraktClient(app_dir=resolved)
            _CLIENTS[key] = client
        return client
