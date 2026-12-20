# -*- coding: utf-8 -*-
"""
MyPlyr Desktop — Stremio Torrent Streaming Engine (v7.21.0)
===========================================================
Provides embedded P2P BitTorrent streaming via ``libtorrent`` + loopback HTTP/1.1
Range server, plus External/Local Stremio Streaming Server (``127.0.0.1:11470``)
resolution and magnet URI fallback.

Locking & Shutdown Architecture (Zero-Deadlock Guarantee):
- Manager lock (``_lock``, RLock) ONLY guards the ``_sessions`` registry and
  lifecycle flags. It is NEVER held across disk I/O, network I/O, libtorrent
  calls, ``server.shutdown()``, ``thread.join()``, or sleeps.
- Per-session condition (``session._cond``) guards per-session state and wakes
  HTTP readers immediately when pieces finish or the session stops.
- Strict lock order: NEVER acquire manager ``_lock`` while holding ``session._cond``.
"""

from __future__ import annotations

import atexit
import base64
import json
import logging
import mimetypes
import os
import re
import secrets
import shutil
import socket
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any, Callable, Dict, Iterable, List, Optional, Sequence, Tuple

try:
    import libtorrent as lt  # type: ignore

    _LT_AVAILABLE = True
    _LT_IMPORT_ERROR = ""
except Exception as _lt_exc:  # pragma: no cover - environment dependent
    lt = None  # type: ignore
    _LT_AVAILABLE = False
    _LT_IMPORT_ERROR = str(_lt_exc)


logger = logging.getLogger("myplyr.stremio_torrent")

# ---------------------------------------------------------------------------
# Constants
# ---------------------------------------------------------------------------

DEFAULT_STREMIO_SERVER_URL = "http://127.0.0.1:11470"

DEFAULT_PUBLIC_TRACKERS: Tuple[str, ...] = (
    "udp://tracker.opentrackr.org:1337/announce",
    "udp://open.stealth.si:80/announce",
    "udp://tracker.torrent.eu.org:451/announce",
    "udp://exodus.desync.com:6969/announce",
    "udp://open.demonii.com:1337/announce",
    "http://tracker.opentrackr.org:1337/announce",
)

DHT_BOOTSTRAP_NODES = (
    "dht.libtorrent.org:25401,"
    "router.bittorrent.com:6881,"
    "router.utorrent.com:6881,"
    "dht.transmissionbt.com:6881"
)

VIDEO_EXTENSIONS = frozenset(
    {
        ".mkv",
        ".mp4",
        ".avi",
        ".webm",
        ".mov",
        ".m4v",
        ".ts",
        ".m2ts",
        ".mpg",
        ".mpeg",
        ".wmv",
        ".flv",
        ".ogv",
        ".3gp",
    }
)

SUBTITLE_EXTENSIONS = frozenset({".srt", ".vtt", ".ass", ".ssa"})

IGNORED_EXTENSIONS = frozenset(
    {
        ".nfo",
        ".txt",
        ".srt",
        ".vtt",
        ".ass",
        ".ssa",
        ".sub",
        ".idx",
        ".jpg",
        ".jpeg",
        ".png",
        ".gif",
        ".webp",
        ".bmp",
        ".exe",
        ".bat",
        ".cmd",
        ".url",
        ".lnk",
        ".sfv",
        ".md5",
        ".sha1",
        ".pdf",
        ".zip",
        ".rar",
        ".7z",
        ".par2",
        ".ds_store",
    }
)

EXTRA_MIME_TYPES: Dict[str, str] = {
    ".mkv": "video/x-matroska",
    ".mp4": "video/mp4",
    ".m4v": "video/mp4",
    ".webm": "video/webm",
    ".avi": "video/x-msvideo",
    ".mov": "video/quicktime",
    ".ts": "video/mp2t",
    ".m2ts": "video/mp2t",
    ".flv": "video/x-flv",
    ".wmv": "video/x-ms-wmv",
    ".ogv": "video/ogg",
    ".mpg": "video/mpeg",
    ".mpeg": "video/mpeg",
    ".3gp": "video/3gpp",
}

_HEX40_RE = re.compile(r"^[0-9a-fA-F]{40}$")
_BASE32_32_RE = re.compile(r"^[A-Za-z2-7]{32}$")
_SAMPLE_DIR_NAMES = frozenset({"sample", "samples", "extras", "featurettes", "trailers"})
_SAMPLE_STEM_RE = re.compile(r"(^|[\s._\-\[\(])(sample|trailer)($|[\s._\-\]\)])", re.IGNORECASE)
_SESSION_ID_RE = re.compile(r"^[A-Za-z0-9_-]{4,64}$")
_ARABIC_SUB_RE = re.compile(r"(^|[\s._\-\[\(])(ar|ara|arab|arabic)($|[\s._\-\]\)])|عرب", re.IGNORECASE)
_ENGLISH_SUB_RE = re.compile(r"(^|[\s._\-\[\(])(en|eng|english)($|[\s._\-\]\)])", re.IGNORECASE)

# Streaming tuning constants
INITIAL_HEADER_BUFFER_BYTES = 2 * 1024 * 1024   # 2 MB header target
INITIAL_TAIL_BUFFER_BYTES = 512 * 1024          # 512 KB tail target (MP4 moov / MKV cues)
MAX_INITIAL_HEADER_PIECES = 8                   # Cap for huge 4MB/8MB piece sizes
MAX_INITIAL_TAIL_PIECES = 2
LOOKAHEAD_WINDOW_BYTES = 16 * 1024 * 1024       # 16 MB sequential sliding window
MAX_LOOKAHEAD_PIECES = 32
MAX_COMPANION_SUB_BYTES = 5 * 1024 * 1024       # 5 MB max auto-downloaded subtitle file
HTTP_CHUNK_SIZE = 128 * 1024                    # 128 KB streaming chunk
PIECE_WAIT_TIMEOUT_SEC = 60.0
METADATA_WAIT_TIMEOUT_SEC = 30.0

DEFAULT_TORRENT_CACHE_MAX_MB = 2048
MIN_TORRENT_CACHE_MAX_MB = 256
MAX_TORRENT_CACHE_MAX_MB = 51200


def _dir_size_bytes(root_path: str) -> int:
    """Safely sum regular file sizes under ``root_path`` (returns 0 if missing)."""
    if not root_path or not os.path.isdir(root_path):
        return 0
    total = 0
    stack = [root_path]
    while stack:
        cur = stack.pop()
        try:
            with os.scandir(cur) as it:
                for entry in it:
                    try:
                        if entry.is_symlink():
                            continue
                        if entry.is_dir(follow_symlinks=False):
                            stack.append(entry.path)
                        elif entry.is_file(follow_symlinks=False):
                            total += max(0, int(entry.stat(follow_symlinks=False).st_size))
                    except OSError:
                        continue
        except OSError:
            continue
    return total


# ---------------------------------------------------------------------------
# Pure Static / Module-Level Helper Functions
# ---------------------------------------------------------------------------


def is_valid_info_hash(val: Any) -> bool:
    """Return True if ``val`` is a valid 40-char hex or 32-char Base32 BitTorrent infoHash."""
    if not isinstance(val, str):
        return False
    s = val.strip()
    if not s:
        return False
    return bool(_HEX40_RE.match(s) or _BASE32_32_RE.match(s))


def normalize_info_hash(val: str) -> str:
    """Normalize a valid 40-char hex or 32-char Base32 infoHash to lowercase 40-char hex."""
    if not isinstance(val, str):
        raise ValueError("Invalid infoHash: expected string")
    s = val.strip()
    if _HEX40_RE.match(s):
        return s.lower()
    if _BASE32_32_RE.match(s):
        try:
            raw = base64.b32decode(s.upper())
        except Exception as exc:
            raise ValueError(f"Invalid Base32 infoHash: {exc}") from exc
        if len(raw) != 20:
            raise ValueError("Invalid Base32 infoHash length")
        return raw.hex().lower()
    raise ValueError("Invalid infoHash: must be 40-char hex or 32-char Base32")


def parse_range_header(header_val: Optional[str], total_size: int) -> Tuple[int, int, bool]:
    """Parse an HTTP ``Range`` header into ``(start, end, is_partial)``.

    - Returns ``(0, total_size - 1, False)`` when ``header_val`` is absent/empty
      (or ``(0, -1, False)`` for a zero-byte resource with no Range header).
    - Supports standard RFC 9110 forms:
        * ``bytes=start-end`` (clamping ``end`` to ``total_size - 1``)
        * ``bytes=start-`` (open-ended)
        * ``bytes=-suffix`` (last ``suffix`` bytes)
    - Raises ``ValueError`` for unsatisfiable or malformed ranges (HTTP 416).
    """
    if not isinstance(total_size, int) or isinstance(total_size, bool) or total_size < 0:
        raise ValueError("Invalid total_size")

    if header_val is None or str(header_val).strip() == "":
        if total_size == 0:
            return (0, -1, False)
        return (0, total_size - 1, False)

    raw = str(header_val).strip()
    if not raw.lower().startswith("bytes="):
        raise ValueError("Unsupported Range unit (expected 'bytes=')")

    spec = raw[6:].strip()
    if not spec:
        raise ValueError("Empty Range specification")

    if total_size == 0:
        raise ValueError("Range not satisfiable on empty resource")

    # Reject multi-range specs or malformed commas cleanly
    if "," in spec:
        raise ValueError("Multiple byte ranges are not supported")

    if "-" not in spec:
        raise ValueError("Missing '-' in byte range")

    parts = spec.split("-")
    if len(parts) != 2:
        raise ValueError("Malformed byte range")

    start_s = parts[0].strip()
    end_s = parts[1].strip()

    if not start_s and not end_s:
        raise ValueError("Empty range bounds")

    # Suffix range: bytes=-500
    if not start_s:
        if not end_s.isdigit():
            raise ValueError("Invalid suffix byte length")
        suffix_len = int(end_s)
        if suffix_len <= 0:
            raise ValueError("Suffix byte length must be positive")
        start = max(0, total_size - suffix_len)
        end = total_size - 1
        return (start, end, True)

    # Open-ended range: bytes=500-
    if not end_s:
        if not start_s.isdigit():
            raise ValueError("Invalid range start")
        start = int(start_s)
        if start >= total_size:
            raise ValueError("Range start beyond EOF")
        return (start, total_size - 1, True)

    # Closed range: bytes=start-end
    if not start_s.isdigit() or not end_s.isdigit():
        raise ValueError("Invalid range bounds")
    start = int(start_s)
    end = int(end_s)
    if start > end:
        raise ValueError("Range start exceeds range end")
    if start >= total_size:
        raise ValueError("Range start beyond EOF")
    end = min(end, total_size - 1)
    return (start, end, True)


def _extract_file_entry(item: Any) -> Tuple[str, int]:
    """Extract ``(path, size)`` from dict, tuple/list, or attribute object."""
    if isinstance(item, dict):
        path = str(item.get("path") or item.get("name") or "")
        try:
            size = int(item.get("size", item.get("length", 0)) or 0)
        except (TypeError, ValueError):
            size = 0
        return path, max(0, size)
    if isinstance(item, (tuple, list)) and len(item) >= 2:
        path = str(item[0] or "")
        try:
            size = int(item[1] or 0)
        except (TypeError, ValueError):
            size = 0
        return path, max(0, size)
    path = str(getattr(item, "path", getattr(item, "name", "")) or "")
    try:
        size = int(getattr(item, "size", getattr(item, "length", 0)) or 0)
    except (TypeError, ValueError):
        size = 0
    return path, max(0, size)


def _is_sample_path(path: str) -> bool:
    """Return True if a torrent file path looks like a sample or trailer."""
    normalized = path.replace("\\", "/")
    segments = [seg.strip().lower() for seg in normalized.split("/") if seg.strip()]
    if not segments:
        return False
    # Check parent directories
    for parent in segments[:-1]:
        if parent in _SAMPLE_DIR_NAMES:
            return True
    stem = os.path.splitext(segments[-1])[0]
    return bool(_SAMPLE_STEM_RE.search(stem))


def select_video_file(files_list: Sequence[Any], requested_idx: int = -1) -> int:
    """Select the target video file index from a torrent file list.

    - Honors a valid explicit ``requested_idx`` (``0 <= requested_idx < len(files_list)``).
    - Otherwise chooses the largest non-sample video file (ignoring samples, ``.nfo``,
      ``.txt``, images, etc.), falling back to sample videos, then largest non-ignored
      file, then largest file overall.
    - Returns ``-1`` if ``files_list`` is empty.
    """
    if not files_list:
        return -1

    total = len(files_list)
    if (
        isinstance(requested_idx, int)
        and not isinstance(requested_idx, bool)
        and 0 <= requested_idx < total
    ):
        return requested_idx

    non_sample_videos: List[Tuple[int, int]] = []
    sample_videos: List[Tuple[int, int]] = []
    other_non_ignored: List[Tuple[int, int]] = []
    all_files: List[Tuple[int, int]] = []

    for idx, entry in enumerate(files_list):
        path, size = _extract_file_entry(entry)
        ext = os.path.splitext(path)[1].lower()
        all_files.append((idx, size))
        if ext in VIDEO_EXTENSIONS:
            if _is_sample_path(path):
                sample_videos.append((idx, size))
            else:
                non_sample_videos.append((idx, size))
        elif ext not in IGNORED_EXTENSIONS:
            other_non_ignored.append((idx, size))

    for bucket in (non_sample_videos, sample_videos, other_non_ignored, all_files):
        if bucket:
            # Largest size wins; earliest index breaks ties cleanly
            best_idx, _ = max(bucket, key=lambda pair: (pair[1], -pair[0]))
            return best_idx
    return -1


def select_companion_subtitle_file(
    files_list: Sequence[Any], video_idx: int = -1
) -> Optional[int]:
    """Select the best Arabic or English companion subtitle file inside a torrent."""
    if not files_list:
        return None

    video_dir = ""
    video_stem = ""
    if isinstance(video_idx, int) and 0 <= video_idx < len(files_list):
        vpath, _ = _extract_file_entry(files_list[video_idx])
        vnorm = vpath.replace("\\", "/")
        video_dir = os.path.dirname(vnorm).lower()
        video_stem = os.path.splitext(os.path.basename(vnorm))[0].lower()

    best_score: Optional[Tuple[int, int, int, int]] = None
    best_idx: Optional[int] = None

    for idx, entry in enumerate(files_list):
        path, size = _extract_file_entry(entry)
        if size <= 0 or size > MAX_COMPANION_SUB_BYTES:
            continue
        ext = os.path.splitext(path)[1].lower()
        if ext not in SUBTITLE_EXTENSIONS:
            continue

        norm = path.replace("\\", "/")
        base = os.path.basename(norm)
        stem = os.path.splitext(base)[0].lower()
        sub_dir = os.path.dirname(norm).lower()

        # Language score: Arabic > English > Other
        if _ARABIC_SUB_RE.search(norm):
            lang_rank = 3
        elif _ENGLISH_SUB_RE.search(norm):
            lang_rank = 2
        else:
            lang_rank = 1

        # Name/folder affinity with selected video file
        stem_match = 1 if (video_stem and video_stem in stem) else 0
        dir_match = 1 if (video_dir == sub_dir or (video_dir and sub_dir.startswith(video_dir + "/"))) else 0

        # Prefer SRT/VTT slightly over ASS if equal
        ext_rank = 2 if ext in (".srt", ".vtt") else 1
        score = (lang_rank, stem_match, dir_match, ext_rank)
        if best_score is None or score > best_score:
            best_score = score
            best_idx = idx

    return best_idx


def compute_piece_range(
    file_offset: int,
    byte_start: int,
    byte_end: int,
    piece_length: int,
    num_pieces: int,
) -> Tuple[int, int]:
    """Map a file-relative inclusive byte range ``[byte_start, byte_end]`` to
    inclusive BitTorrent piece indices ``(first_piece, last_piece)``.
    """
    if piece_length <= 0:
        raise ValueError("piece_length must be positive")
    if num_pieces <= 0:
        raise ValueError("num_pieces must be positive")
    if file_offset < 0 or byte_start < 0 or byte_end < byte_start:
        raise ValueError("Invalid byte offsets")

    abs_start = file_offset + byte_start
    abs_end = file_offset + byte_end

    first_piece = abs_start // piece_length
    last_piece = abs_end // piece_length

    first_piece = max(0, min(first_piece, num_pieces - 1))
    last_piece = max(first_piece, min(last_piece, num_pieces - 1))
    return (first_piece, last_piece)


def build_streaming_server_url(
    server_base: str, info_hash: str, file_idx: int = -1
) -> str:
    """Build a Stremio Streaming Server media URL ``{base}/{infoHash}/{fileIdx}``."""
    if not isinstance(server_base, str) or not server_base.strip():
        raise ValueError("server_base must be a non-empty URL")
    base = server_base.strip().rstrip("/")
    if not re.match(r"^https?://", base, re.IGNORECASE):
        base = "http://" + base

    norm_hash = normalize_info_hash(info_hash)
    idx = file_idx if (isinstance(file_idx, int) and not isinstance(file_idx, bool) and file_idx >= 0) else 0
    return f"{base}/{norm_hash}/{idx}"


def _extract_trackers_and_dht(sources: Optional[Iterable[str]]) -> Tuple[List[str], List[Tuple[str, int]]]:
    """Extract tracker URLs and optional DHT host:port entries from Stremio stream ``sources``."""
    trackers: List[str] = []
    dht_nodes: List[Tuple[str, int]] = []
    seen = set()

    def _add_tracker(tr: str) -> None:
        t = tr.strip()
        if not t or t in seen:
            return
        if re.match(r"^(udp|http|https|wss?)://", t, re.IGNORECASE):
            seen.add(t)
            trackers.append(t)

    if sources:
        for raw in sources:
            if not isinstance(raw, str):
                continue
            item = raw.strip()
            if not item:
                continue
            low = item.lower()
            if low.startswith("tracker:"):
                _add_tracker(item[8:])
            elif low.startswith("dht:"):
                val = item[4:].strip()
                if ":" in val:
                    host, _, port_s = val.rpartition(":")
                    if host and port_s.isdigit():
                        port = int(port_s)
                        if 1 <= port <= 65535:
                            dht_nodes.append((host, port))
            else:
                _add_tracker(item)

    for tr in DEFAULT_PUBLIC_TRACKERS:
        _add_tracker(tr)

    return trackers, dht_nodes


def build_magnet_uri(
    info_hash: str,
    display_name: str = "",
    sources: Optional[Sequence[str]] = None,
) -> str:
    """Build a standard BitTorrent magnet URI with trackers from ``sources`` + public defaults."""
    norm_hash = normalize_info_hash(info_hash)
    parts = [f"magnet:?xt=urn:btih:{norm_hash}"]
    if isinstance(display_name, str) and display_name.strip():
        parts.append("dn=" + urllib.parse.quote(display_name.strip(), safe=""))

    trackers, _ = _extract_trackers_and_dht(sources)
    for tr in trackers:
        parts.append("tr=" + urllib.parse.quote(tr, safe=""))

    return "&".join(parts)


def detect_local_stremio_server(
    base_url: str = DEFAULT_STREMIO_SERVER_URL, timeout: float = 1.2
) -> Dict[str, Any]:
    """Probe a local Stremio Streaming Server (default ``http://127.0.0.1:11470``)."""
    base = (base_url or DEFAULT_STREMIO_SERVER_URL).strip().rstrip("/")
    if not re.match(r"^https?://", base, re.IGNORECASE):
        base = "http://" + base

    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    req = urllib.request.Request(
        f"{base}/settings",
        headers={"User-Agent": "MyPlyrDesktop/7.21.0", "Accept": "application/json"},
        method="GET",
    )
    try:
        with opener.open(req, timeout=timeout) as resp:
            status = getattr(resp, "status", 200)
            if 200 <= status < 300:
                return {"detected": True, "url": base}
    except Exception:
        pass
    return {"detected": False, "url": ""}


def _probe_stremio_server_file_idx(
    server_base: str, norm_hash: str, timeout: float = 1.5
) -> int:
    """Best-effort probe of Stremio Streaming Server ``/{hash}/create`` to auto-select video fileIdx."""
    base = server_base.strip().rstrip("/")
    if not re.match(r"^https?://", base, re.IGNORECASE):
        base = "http://" + base

    parsed = urllib.parse.urlparse(base)
    host = (parsed.hostname or "").lower()
    if host in ("127.0.0.1", "localhost", "::1"):
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    else:
        opener = urllib.request.build_opener()

    req = urllib.request.Request(
        f"{base}/{norm_hash}/create",
        headers={"User-Agent": "MyPlyrDesktop/7.21.0", "Accept": "application/json"},
        method="GET",
    )
    try:
        with opener.open(req, timeout=timeout) as resp:
            body = resp.read(512 * 1024)
            data = json.loads(body.decode("utf-8", errors="replace"))
            files = data.get("files") if isinstance(data, dict) else None
            if isinstance(files, list) and files:
                picked = select_video_file(files, -1)
                if picked >= 0:
                    return picked
    except Exception:
        pass
    return 0


def _guess_video_mime(filename: str) -> str:
    ext = os.path.splitext(filename or "")[1].lower()
    if ext in EXTRA_MIME_TYPES:
        return EXTRA_MIME_TYPES[ext]
    guessed, _ = mimetypes.guess_type(filename or "")
    return guessed or "application/octet-stream"


def _safe_join_under(base_dir: str, rel_path: str) -> Optional[str]:
    """Join ``rel_path`` under ``base_dir`` preventing directory traversal outside ``base_dir``."""
    base_abs = os.path.abspath(base_dir)
    clean_rel = (rel_path or "").replace("/", os.sep).replace("\\", os.sep).lstrip(os.sep)
    candidate = os.path.abspath(os.path.join(base_abs, clean_rel))
    try:
        if os.path.commonpath([base_abs, candidate]) != base_abs:
            return None
    except ValueError:
        return None
    return candidate


# ---------------------------------------------------------------------------
# Internal Session Model
# ---------------------------------------------------------------------------


class _TorrentSession:
    """Thread-safe state container for one Stremio torrent stream session."""

    def __init__(
        self,
        session_id: str,
        info_hash: str,
        requested_file_idx: int = -1,
        title: str = "",
        using_external_server: bool = False,
        local_url: str = "",
        save_dir: str = "",
        magnet_uri: str = "",
        mock_file_path: str = "",
        on_seek: Optional[Callable[[int], None]] = None,
    ) -> None:
        self._cond = threading.Condition()
        self.session_id = session_id
        self.info_hash = info_hash
        self.requested_file_idx = requested_file_idx
        self.title = title
        self.using_external_server = using_external_server
        self.save_dir = save_dir
        self.magnet_uri = magnet_uri
        self.mock_file_path = mock_file_path
        self.on_seek_callback = on_seek

        self.active = True
        self.stopped = False
        self.ready = bool(using_external_server or mock_file_path)
        self.has_metadata = bool(using_external_server or mock_file_path)

        self.file_idx = requested_file_idx
        self.file_name = os.path.basename(mock_file_path) if mock_file_path else (title or "")
        self.file_path = mock_file_path
        self.file_size = os.path.getsize(mock_file_path) if (mock_file_path and os.path.isfile(mock_file_path)) else 0
        self.file_offset = 0
        self.piece_length = 0
        self.num_pieces = 0
        self.file_first_piece = 0
        self.file_last_piece = 0
        self.initial_pieces: List[int] = []
        self.tail_pieces: List[int] = []
        self.last_prio_piece = -1

        self.sub_file_idx: Optional[int] = None
        self.sub_file_path_expected = ""
        self.sub_file_size = 0
        self.subtitle_path = ""

        self.buffer_percent = 100.0 if self.ready else 0.0
        self.total_progress_percent = 100.0 if mock_file_path else 0.0
        self.peers = 0
        self.seeds = 0
        self.download_rate_bps = 0
        self.upload_rate_bps = 0
        self.status_text = (
            "متصل بخادم Stremio الخارجي"
            if using_external_server
            else ("جاهز للتشغيل" if mock_file_path else "جاري البحث عن النظراء وجلب بيانات التورنت...")
        )
        self.local_url = local_url
        self.error = ""

        # libtorrent handle (accessed under session._cond or detached on stop)
        self.handle: Any = None
        self.active_readers = 0
        self.created_at = time.monotonic()

    def is_stopped(self) -> bool:
        with self._cond:
            return self.stopped

    def mark_stopped(self) -> Tuple[Any, str]:
        """Mark stopped, wake all waiting readers, and return detached ``(handle, save_dir)``."""
        with self._cond:
            self.stopped = True
            self.active = False
            self.status_text = "متوقف"
            handle = self.handle
            self.handle = None
            save_dir = self.save_dir
            self._cond.notify_all()
            return handle, save_dir

    def notify_piece_update(self) -> None:
        with self._cond:
            self._cond.notify_all()

    def begin_reader(self) -> bool:
        with self._cond:
            if self.stopped:
                return False
            self.active_readers += 1
            return True

    def end_reader(self) -> None:
        with self._cond:
            self.active_readers = max(0, self.active_readers - 1)
            if self.active_readers == 0:
                self._cond.notify_all()

    def wait_no_readers(self, timeout: float = 1.5) -> None:
        deadline = time.monotonic() + max(0.0, timeout)
        with self._cond:
            while self.active_readers > 0:
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    break
                self._cond.wait(timeout=remaining)

    def wait_for_metadata(self, timeout: float = METADATA_WAIT_TIMEOUT_SEC) -> bool:
        deadline = time.monotonic() + max(0.0, timeout)
        with self._cond:
            while not self.stopped and not self.has_metadata and not self.error:
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    return False
                self._cond.wait(timeout=min(remaining, 0.25))
            return (not self.stopped) and self.has_metadata and (not self.error)

    def get_stream_file_info(self) -> Tuple[str, str, int, int, int, int]:
        """Return ``(file_path, file_name, file_size, file_offset, piece_length, num_pieces)``."""
        with self._cond:
            return (
                self.file_path,
                self.file_name,
                self.file_size,
                self.file_offset,
                self.piece_length,
                self.num_pieces,
            )

    def reprioritize_for_offset(self, byte_offset: int, force: bool = False) -> None:
        """Dynamically prioritize pieces at ``byte_offset`` and the sliding lookahead window."""
        cb = None
        handle = None
        with self._cond:
            cb = self.on_seek_callback
            if self.stopped or self.mock_file_path or self.using_external_server:
                pass
            elif self.has_metadata and self.piece_length > 0 and self.num_pieces > 0 and self.handle is not None:
                cur_piece, _ = compute_piece_range(
                    self.file_offset, byte_offset, byte_offset, self.piece_length, self.num_pieces
                )
                if not force and self.last_prio_piece >= 0:
                    if self.last_prio_piece <= cur_piece <= self.last_prio_piece + 1:
                        return
                self.last_prio_piece = cur_piece
                handle = self.handle
                file_last = self.file_last_piece
                piece_len = self.piece_length
                tail_pieces = list(self.tail_pieces)
            else:
                handle = None

        if cb is not None:
            try:
                cb(byte_offset)
            except Exception:
                pass

        if handle is None:
            return

        try:
            if not handle.is_valid():
                return
            window_pieces = max(
                4,
                min(MAX_LOOKAHEAD_PIECES, max(1, LOOKAHEAD_WINDOW_BYTES // max(1, piece_len))),
            )
            win_end = min(file_last, cur_piece + window_pieces - 1)

            # Immediate playback window: highest priority + tight deadlines
            deadline_ms = 50
            for idx, p in enumerate(range(cur_piece, win_end + 1)):
                if handle.have_piece(p):
                    continue
                if idx < 4:
                    handle.piece_priority(p, 7)
                    handle.set_piece_deadline(p, deadline_ms)
                    deadline_ms += 100
                elif idx < 10:
                    handle.piece_priority(p, 6)
                    handle.set_piece_deadline(p, deadline_ms)
                    deadline_ms += 200
                else:
                    handle.piece_priority(p, 4)

            # Keep tail pieces (MP4 moov / MKV cues) high priority until downloaded
            for tp in tail_pieces:
                if not handle.have_piece(tp):
                    handle.piece_priority(tp, 7)
                    handle.set_piece_deadline(tp, 150)
        except Exception as exc:
            logger.debug("reprioritize_for_offset failed: %s", exc)

    def wait_for_byte_range(
        self, byte_start: int, byte_end: int, timeout: float = PIECE_WAIT_TIMEOUT_SEC
    ) -> bool:
        """Block until pieces covering ``[byte_start, byte_end]`` are available or session stops."""
        with self._cond:
            if self.stopped:
                return False
            if self.mock_file_path:
                return True
            if not self.has_metadata or self.piece_length <= 0 or self.num_pieces <= 0:
                return False
            p_start, p_end = compute_piece_range(
                self.file_offset, byte_start, byte_end, self.piece_length, self.num_pieces
            )

        deadline = time.monotonic() + max(0.1, timeout)
        prioritized = False

        while True:
            with self._cond:
                if self.stopped or self.error:
                    return False
                handle = self.handle

            if handle is None:
                return False

            try:
                if not handle.is_valid():
                    return False
                missing = [p for p in range(p_start, p_end + 1) if not handle.have_piece(p)]
                if not missing:
                    return True
                if not prioritized:
                    prioritized = True
                    for offset_i, p in enumerate(missing):
                        handle.piece_priority(p, 7)
                        handle.set_piece_deadline(p, 25 + offset_i * 50)
            except Exception:
                return False

            remaining = deadline - time.monotonic()
            if remaining <= 0:
                return False

            with self._cond:
                if self.stopped or self.error:
                    return False
                self._cond.wait(timeout=min(remaining, 0.2))

    def to_stats(self) -> Dict[str, Any]:
        with self._cond:
            return {
                "sessionId": self.session_id,
                "active": bool(self.active),
                "ready": bool(self.ready),
                "usingExternalServer": bool(self.using_external_server),
                "infoHash": self.info_hash,
                "fileName": self.file_name,
                "fileSize": int(self.file_size),
                "bufferPercent": round(float(self.buffer_percent), 1),
                "totalProgressPercent": round(float(self.total_progress_percent), 1),
                "peers": int(self.peers),
                "seeds": int(self.seeds),
                "downloadRateBps": int(self.download_rate_bps),
                "uploadRateBps": int(self.upload_rate_bps),
                "statusText": self.status_text,
                "localUrl": self.local_url if self.ready else "",
                "subtitlePath": self.subtitle_path,
                "error": self.error,
            }


# ---------------------------------------------------------------------------
# Loopback HTTP/1.1 Range Streaming Server
# ---------------------------------------------------------------------------


class _TorrentStreamHTTPServer(ThreadingHTTPServer):
    allow_reuse_address = True
    daemon_threads = True
    block_on_close = False

    def __init__(self, server_address: Tuple[str, int], manager: "StremioTorrentManager") -> None:
        self.manager = manager
        super().__init__(server_address, _TorrentStreamHandler)


class _TorrentStreamHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, format: str, *args: Any) -> None:  # noqa: A002
        # Keep stdout clean; emit at debug level only.
        logger.debug("torrent-http: " + format, *args)

    def _send_simple_error(
        self,
        status: int,
        reason: str,
        body_text: str = "",
        extra_headers: Optional[Dict[str, str]] = None,
    ) -> None:
        payload = body_text.encode("utf-8") if body_text else b""
        try:
            self.send_response(status, reason)
            self.send_header("Content-Type", "text/plain; charset=utf-8")
            self.send_header("Content-Length", str(len(payload)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Connection", "close")
            if extra_headers:
                for k, v in extra_headers.items():
                    self.send_header(k, v)
            self.end_headers()
            if payload and self.command != "HEAD":
                self.wfile.write(payload)
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError, OSError):
            pass

    def _parse_session_id(self) -> Optional[str]:
        parsed = urllib.parse.urlsplit(self.path)
        path = parsed.path
        if not path.startswith("/stream/"):
            return None
        sid = path[len("/stream/") :]
        # Allow optional filename suffix like /stream/<id>/movie.mkv if ever requested
        if "/" in sid:
            sid = sid.split("/", 1)[0]
        if not _SESSION_ID_RE.match(sid):
            return None
        return sid

    def do_HEAD(self) -> None:
        self._serve_stream(head_only=True)

    def do_GET(self) -> None:
        self._serve_stream(head_only=False)

    def _serve_stream(self, head_only: bool) -> None:
        sid = self._parse_session_id()
        if not sid:
            self._send_simple_error(404, "Not Found", "Invalid stream path")
            return

        manager: StremioTorrentManager = self.server.manager  # type: ignore[attr-defined]
        session = manager._get_session(sid)
        if session is None or session.is_stopped():
            self._send_simple_error(404, "Not Found", "Stream session not found")
            return

        if not session.begin_reader():
            self._send_simple_error(404, "Not Found", "Stream session stopped")
            return

        try:
            if not session.wait_for_metadata(timeout=METADATA_WAIT_TIMEOUT_SEC):
                self._send_simple_error(503, "Service Unavailable", "Torrent metadata not ready")
                return

            file_path, file_name, file_size, _, _, _ = session.get_stream_file_info()
            if not file_path:
                self._send_simple_error(503, "Service Unavailable", "Stream file unavailable")
                return

            range_header = self.headers.get("Range")
            try:
                start, end, is_partial = parse_range_header(range_header, file_size)
            except ValueError:
                self._send_simple_error(
                    416,
                    "Range Not Satisfiable",
                    "Range Not Satisfiable",
                    extra_headers={"Content-Range": f"bytes */{file_size}"},
                )
                return

            content_length = 0 if (file_size == 0 and end < start) else (end - start + 1)
            mime_type = _guess_video_mime(file_name or file_path)

            # Notify piece scheduler of requested offset immediately (even for HEAD/GET)
            if content_length > 0:
                session.reprioritize_for_offset(start, force=is_partial)

            if is_partial:
                self.send_response(206, "Partial Content")
                self.send_header("Content-Range", f"bytes {start}-{end}/{file_size}")
            else:
                self.send_response(200, "OK")

            self.send_header("Content-Type", mime_type)
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Length", str(content_length))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Connection", "close")
            self.end_headers()

            if head_only or content_length == 0:
                return

            pos = start
            remaining = content_length

            # Wait until backing file exists on disk (libtorrent sparse file created on first piece)
            file_handle = None
            try:
                while remaining > 0 and not session.is_stopped():
                    chunk_len = min(HTTP_CHUNK_SIZE, remaining)
                    chunk_end = pos + chunk_len - 1

                    if not session.wait_for_byte_range(pos, chunk_end, timeout=PIECE_WAIT_TIMEOUT_SEC):
                        break

                    if file_handle is None:
                        # Retry briefly if OS hasn't surfaced newly created sparse file yet
                        for _ in range(20):
                            if session.is_stopped():
                                break
                            if os.path.isfile(file_path):
                                try:
                                    file_handle = open(file_path, "rb")
                                    break
                                except OSError:
                                    pass
                            time.sleep(0.05)
                        if file_handle is None:
                            break

                    data = b""
                    for _ in range(10):
                        file_handle.seek(pos)
                        data = file_handle.read(chunk_len)
                        if len(data) == chunk_len or session.is_stopped():
                            break
                        time.sleep(0.05)

                    if not data:
                        break

                    self.wfile.write(data)
                    pos += len(data)
                    remaining -= len(data)

                    # Keep sliding lookahead window moving ahead of playback
                    session.reprioritize_for_offset(pos, force=False)
            except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError, socket.error, OSError):
                # Normal when player seeks or closes stream
                pass
            finally:
                if file_handle is not None:
                    try:
                        file_handle.close()
                    except OSError:
                        pass
        finally:
            session.end_reader()


# ---------------------------------------------------------------------------
# StremioTorrentManager
# ---------------------------------------------------------------------------


class StremioTorrentManager:
    """Thread-safe Stremio torrent streaming manager for MyPlyr Desktop.

    Supports:
    1. External / local Stremio Streaming Server (``http://127.0.0.1:11470`` or custom URL).
    2. Embedded ``libtorrent`` P2P streaming over a loopback HTTP/1.1 Range server.
    3. Clean Arabic fallback guidance + magnet URI when neither is available.
    """

    # Expose pure helpers as static methods too for ergonomic access
    is_valid_info_hash = staticmethod(is_valid_info_hash)
    normalize_info_hash = staticmethod(normalize_info_hash)
    parse_range_header = staticmethod(parse_range_header)
    select_video_file = staticmethod(select_video_file)
    select_companion_subtitle_file = staticmethod(select_companion_subtitle_file)
    compute_piece_range = staticmethod(compute_piece_range)
    build_streaming_server_url = staticmethod(build_streaming_server_url)
    build_magnet_uri = staticmethod(build_magnet_uri)

    def __init__(self, app_dir: str) -> None:
        self.app_dir = os.path.abspath(app_dir)
        self._default_torrents_root = os.path.join(self.app_dir, "stremio_torrents")
        self.torrents_root = self._default_torrents_root
        self._max_cache_mb: int = DEFAULT_TORRENT_CACHE_MAX_MB
        self._max_cache_bytes: int = DEFAULT_TORRENT_CACHE_MAX_MB * 1024 * 1024

        self._lock = threading.RLock()
        self._sessions: Dict[str, _TorrentSession] = {}
        self._current_session_id: str = ""
        self._shutdown_called = False

        # Loopback HTTP server (lazily started on first P2P or mock stream)
        self._http_server: Optional[_TorrentStreamHTTPServer] = None
        self._http_thread: Optional[threading.Thread] = None
        self._http_port: int = 0

        # Embedded libtorrent session + monitor thread (lazily started on first P2P stream)
        self._lt_session: Any = None
        self._monitor_stop = threading.Event()
        self._monitor_thread: Optional[threading.Thread] = None

    # ------------------------------------------------------------------
    # Dynamic Cache Configuration & Safe Cleanup
    # ------------------------------------------------------------------

    def configure_cache(
        self, cache_dir: str = "", max_cache_mb: int = DEFAULT_TORRENT_CACHE_MAX_MB
    ) -> Dict[str, Any]:
        """Dynamically configure torrent cache directory and max size (256..51200 MB)."""
        raw_dir = re.sub(r"[\x00-\x1f\x7f]", "", str(cache_dir or "")).strip()
        if raw_dir:
            target_dir = os.path.abspath(os.path.expanduser(raw_dir))
        else:
            target_dir = self._default_torrents_root

        try:
            mb = int(max_cache_mb) if not isinstance(max_cache_mb, bool) else DEFAULT_TORRENT_CACHE_MAX_MB
        except (TypeError, ValueError):
            mb = DEFAULT_TORRENT_CACHE_MAX_MB
        mb = max(MIN_TORRENT_CACHE_MAX_MB, min(MAX_TORRENT_CACHE_MAX_MB, mb))

        with self._lock:
            self.torrents_root = target_dir
            self._max_cache_mb = mb
            self._max_cache_bytes = mb * 1024 * 1024

        self._prune_cache_to_limit()
        return self.get_cache_info()

    def _active_save_dirs(self) -> set[str]:
        with self._lock:
            sessions = list(self._sessions.values())
        active: set[str] = set()
        for sess in sessions:
            if sess.save_dir and not sess.is_stopped():
                active.add(os.path.normcase(os.path.abspath(sess.save_dir)))
        return active

    def get_cache_info(self) -> Dict[str, Any]:
        """Return current torrent cache directory, byte usage, and configured limits."""
        with self._lock:
            cache_dir = self.torrents_root
            max_mb = self._max_cache_mb
            max_bytes = self._max_cache_bytes
        size_bytes = _dir_size_bytes(cache_dir)
        return {
            "dir": cache_dir,
            "sizeBytes": int(size_bytes),
            "maxBytes": int(max_bytes),
            "maxMb": int(max_mb),
        }

    def clear_cache(self) -> Dict[str, Any]:
        """Delete all inactive session folders inside the torrent cache without disrupting active streams."""
        with self._lock:
            cache_dir = self.torrents_root
        active_dirs = self._active_save_dirs()
        before_bytes = _dir_size_bytes(cache_dir)

        if cache_dir and os.path.isdir(cache_dir):
            try:
                entries = list(os.scandir(cache_dir))
            except OSError:
                entries = []
            for entry in entries:
                entry_abs = os.path.normcase(os.path.abspath(entry.path))
                if entry_abs in active_dirs:
                    continue
                if any(
                    ad == entry_abs or ad.startswith(entry_abs + os.sep)
                    for ad in active_dirs
                ):
                    continue
                try:
                    if entry.is_dir(follow_symlinks=False):
                        self._remove_dir_with_retry(entry.path, retries=3)
                    else:
                        os.remove(entry.path)
                except OSError:
                    continue

        after_bytes = _dir_size_bytes(cache_dir)
        freed_bytes = max(0, before_bytes - after_bytes)
        return {
            "ok": True,
            "freedBytes": int(freed_bytes),
            "sizeBytes": int(after_bytes),
        }

    def _prune_cache_to_limit(self) -> int:
        """Evict oldest inactive cache entries while total size exceeds configured max_cache_bytes."""
        with self._lock:
            cache_dir = self.torrents_root
            max_bytes = self._max_cache_bytes
        if not cache_dir or max_bytes <= 0 or not os.path.isdir(cache_dir):
            return 0

        active_dirs = self._active_save_dirs()
        entries_info: List[Tuple[float, int, str, bool, bool]] = []
        total_bytes = 0

        try:
            with os.scandir(cache_dir) as it:
                for entry in it:
                    try:
                        if entry.is_symlink():
                            continue
                        is_dir = entry.is_dir(follow_symlinks=False)
                        st = entry.stat(follow_symlinks=False)
                        size = _dir_size_bytes(entry.path) if is_dir else max(0, int(st.st_size))
                        total_bytes += size
                        entry_abs = os.path.normcase(os.path.abspath(entry.path))
                        is_active = (entry_abs in active_dirs) or any(
                            ad == entry_abs or ad.startswith(entry_abs + os.sep)
                            for ad in active_dirs
                        )
                        entries_info.append((float(st.st_mtime), size, entry.path, is_dir, is_active))
                    except OSError:
                        continue
        except OSError:
            return 0

        if total_bytes <= max_bytes:
            return 0

        freed = 0
        inactive = [row for row in entries_info if not row[4]]
        inactive.sort(key=lambda row: row[0])  # oldest mtime first
        for _mtime, size, path, is_dir, _active in inactive:
            if total_bytes <= max_bytes:
                break
            try:
                if is_dir:
                    self._remove_dir_with_retry(path, retries=3)
                else:
                    os.remove(path)
                total_bytes = max(0, total_bytes - size)
                freed += size
            except OSError:
                continue
        return freed

    @staticmethod
    def is_p2p_available() -> bool:
        """Return True if embedded ``libtorrent`` is importable and usable."""
        return bool(_LT_AVAILABLE and lt is not None)

    @staticmethod
    def detect_local_stremio_server(timeout: float = 1.2) -> Dict[str, Any]:
        """Probe ``http://127.0.0.1:11470/settings`` for a running Stremio Service."""
        return detect_local_stremio_server(DEFAULT_STREMIO_SERVER_URL, timeout=timeout)

    def _get_session(self, session_id: str) -> Optional[_TorrentSession]:
        with self._lock:
            return self._sessions.get(session_id)

    def _ensure_http_server(self) -> int:
        """Start the loopback HTTP/1.1 Range server on ``127.0.0.1:0`` if not running."""
        with self._lock:
            if self._shutdown_called:
                raise RuntimeError("StremioTorrentManager has been shut down")
            if self._http_server is not None and self._http_port > 0:
                return self._http_port

            server = _TorrentStreamHTTPServer(("127.0.0.1", 0), self)
            port = int(server.server_address[1])
            thread = threading.Thread(
                target=server.serve_forever,
                kwargs={"poll_interval": 0.25},
                name="StremioTorrentHTTP",
                daemon=True,
            )
            self._http_server = server
            self._http_thread = thread
            self._http_port = port
            thread.start()
            return port

    def _ensure_libtorrent_session(self) -> Any:
        """Lazily initialize the embedded ``libtorrent.session`` and monitor thread."""
        if not self.is_p2p_available():
            raise RuntimeError(f"libtorrent unavailable: {_LT_IMPORT_ERROR}")

        with self._lock:
            if self._shutdown_called:
                raise RuntimeError("StremioTorrentManager has been shut down")
            if self._lt_session is not None:
                return self._lt_session

            alert_mask = 0
            try:
                cat = getattr(lt, "alert_category_t", None) or getattr(lt.alert, "category_t", None)
                if cat is not None:
                    alert_mask = (
                        cat.status_notification
                        | cat.error_notification
                        | cat.piece_progress_notification
                        | cat.storage_notification
                    )
            except Exception:
                alert_mask = 0

            settings: Dict[str, Any] = {
                "user_agent": "MyPlyrDesktop/7.21.0",
                "listen_interfaces": "0.0.0.0:0,[::]:0",
                "enable_dht": True,
                "enable_lsd": False,
                "enable_upnp": True,
                "enable_natpmp": True,
                "dht_bootstrap_nodes": DHT_BOOTSTRAP_NODES,
                "connections_limit": 200,
                "active_downloads": 4,
                "active_seeds": 2,
                "active_limit": 6,
                "request_timeout": 15,
                "stop_tracker_timeout": 0,
                "strict_end_game_mode": True,
                "alert_mask": alert_mask,
            }
            lt_sess = lt.session(settings)
            self._lt_session = lt_sess

            self._monitor_stop.clear()
            mon = threading.Thread(
                target=self._monitor_loop,
                name="StremioTorrentMonitor",
                daemon=True,
            )
            self._monitor_thread = mon
            mon.start()
            return lt_sess

    # ------------------------------------------------------------------
    # Public Streaming Lifecycle
    # ------------------------------------------------------------------

    def start_stream(
        self,
        info_hash: str,
        file_idx: int = -1,
        sources: Optional[Sequence[str]] = None,
        title: str = "",
        streaming_server_url: str = "",
        p2p_enabled: bool = True,
    ) -> Dict[str, Any]:
        """Start streaming a Stremio torrent via external server or embedded P2P."""
        if not is_valid_info_hash(info_hash):
            return {
                "ok": False,
                "sessionId": "",
                "stats": {},
                "error": "معرّف التورنت (infoHash) غير صالح.",
            }

        norm_hash = normalize_info_hash(info_hash)
        magnet_uri = build_magnet_uri(norm_hash, display_name=title, sources=sources)

        try:
            req_idx = int(file_idx) if file_idx is not None else -1
        except (TypeError, ValueError):
            req_idx = -1

        # Ensure clean single active stream (stop any previous torrent session)
        self.stop_session(None)

        with self._lock:
            if self._shutdown_called:
                self._shutdown_called = False

        # (a) Mode 1: Explicit custom Stremio Streaming Server URL
        custom_server = (streaming_server_url or "").strip()
        if custom_server:
            return self._start_external_server_session(
                server_base=custom_server,
                norm_hash=norm_hash,
                req_idx=req_idx,
                title=title,
                magnet_uri=magnet_uri,
                status_text="متصل بخادم Stremio الخارجي",
            )

        # (a2) If P2P disabled or unavailable, probe local Stremio Service (127.0.0.1:11470)
        use_p2p = bool(p2p_enabled) and self.is_p2p_available()
        if not use_p2p:
            probe = self.detect_local_stremio_server(timeout=1.2)
            if probe.get("detected") and probe.get("url"):
                return self._start_external_server_session(
                    server_base=str(probe["url"]),
                    norm_hash=norm_hash,
                    req_idx=req_idx,
                    title=title,
                    magnet_uri=magnet_uri,
                    status_text="متصل بخادم Stremio المحلي (11470)",
                )

            return {
                "ok": False,
                "sessionId": "",
                "stats": {},
                "magnetUri": magnet_uri,
                "error": (
                    "تعذّر تشغيل التورنت: محرك P2P المدمج غير مفعّل أو غير متاح، ولم يتم العثور "
                    "على خادم Stremio محلي (http://127.0.0.1:11470). يمكنك تفعيل البث المباشر "
                    "للتورنت (P2P) من إعدادات Stremio، أو تشغيل Stremio Service المحلي، أو "
                    "استخدام إضافة Debrid مثل Torrentio مع Real-Debrid / TorBox."
                ),
            }

        # (b) Mode 2: Embedded libtorrent P2P + loopback HTTP/1.1 Range server
        return self._start_p2p_session(
            norm_hash=norm_hash,
            req_idx=req_idx,
            sources=sources,
            title=title,
            magnet_uri=magnet_uri,
        )

    def _start_external_server_session(
        self,
        server_base: str,
        norm_hash: str,
        req_idx: int,
        title: str,
        magnet_uri: str,
        status_text: str,
    ) -> Dict[str, Any]:
        resolved_idx = req_idx
        if resolved_idx < 0:
            resolved_idx = _probe_stremio_server_file_idx(server_base, norm_hash, timeout=1.5)

        try:
            stream_url = build_streaming_server_url(server_base, norm_hash, resolved_idx)
        except ValueError as exc:
            return {
                "ok": False,
                "sessionId": "",
                "stats": {},
                "magnetUri": magnet_uri,
                "error": f"عنوان خادم Stremio غير صالح: {exc}",
            }

        sid = secrets.token_hex(8)
        session = _TorrentSession(
            session_id=sid,
            info_hash=norm_hash,
            requested_file_idx=resolved_idx,
            title=title,
            using_external_server=True,
            local_url=stream_url,
            magnet_uri=magnet_uri,
        )
        session.status_text = status_text

        with self._lock:
            self._sessions[sid] = session
            self._current_session_id = sid

        return {
            "ok": True,
            "sessionId": sid,
            "stats": session.to_stats(),
            "magnetUri": magnet_uri,
        }

    def _start_p2p_session(
        self,
        norm_hash: str,
        req_idx: int,
        sources: Optional[Sequence[str]],
        title: str,
        magnet_uri: str,
    ) -> Dict[str, Any]:
        try:
            port = self._ensure_http_server()
            lt_sess = self._ensure_libtorrent_session()
        except Exception as exc:
            logger.error("Failed to initialize P2P torrent engine: %s", exc)
            return {
                "ok": False,
                "sessionId": "",
                "stats": {},
                "magnetUri": magnet_uri,
                "error": f"تعذّر تهيئة محرك التورنت المدمج: {exc}",
            }

        self._prune_cache_to_limit()

        sid = secrets.token_hex(8)
        with self._lock:
            cache_root = self.torrents_root
        save_dir = os.path.join(cache_root, f"{norm_hash[:12]}_{sid}")
        try:
            os.makedirs(save_dir, exist_ok=True)
        except OSError as exc:
            return {
                "ok": False,
                "sessionId": "",
                "stats": {},
                "magnetUri": magnet_uri,
                "error": f"تعذّر إنشاء مجلد التخزين المؤقت للتورنت: {exc}",
            }

        local_url = f"http://127.0.0.1:{port}/stream/{sid}"
        session = _TorrentSession(
            session_id=sid,
            info_hash=norm_hash,
            requested_file_idx=req_idx,
            title=title,
            using_external_server=False,
            local_url=local_url,
            save_dir=save_dir,
            magnet_uri=magnet_uri,
        )

        try:
            atp = lt.parse_magnet_uri(magnet_uri)
            atp.save_path = save_dir
            if hasattr(lt, "storage_mode_t"):
                atp.storage_mode = lt.storage_mode_t.storage_mode_sparse
            if hasattr(lt, "torrent_flags"):
                flags = atp.flags
                flags |= lt.torrent_flags.sequential_download
                flags |= lt.torrent_flags.default_dont_download
                flags &= ~lt.torrent_flags.paused
                flags &= ~lt.torrent_flags.auto_managed
                atp.flags = flags

            handle = lt_sess.add_torrent(atp)

            # Add any explicit DHT host:port nodes from stream sources
            _, dht_nodes = _extract_trackers_and_dht(sources)
            for host, dport in dht_nodes:
                try:
                    lt_sess.add_dht_node((host, dport))
                except Exception:
                    pass

            with session._cond:
                session.handle = handle
        except Exception as exc:
            logger.error("Failed to add torrent %s: %s", norm_hash, exc)
            shutil.rmtree(save_dir, ignore_errors=True)
            return {
                "ok": False,
                "sessionId": "",
                "stats": {},
                "magnetUri": magnet_uri,
                "error": f"تعذّر إضافة التورنت إلى المحرك: {exc}",
            }

        with self._lock:
            self._sessions[sid] = session
            self._current_session_id = sid

        return {
            "ok": True,
            "sessionId": sid,
            "stats": session.to_stats(),
            "magnetUri": magnet_uri,
        }

    def register_mock_file_session(
        self,
        file_path: str,
        info_hash: str = "0123456789abcdef0123456789abcdef01234567",
        file_name: Optional[str] = None,
        session_id: Optional[str] = None,
        on_seek: Optional[Callable[[int], None]] = None,
    ) -> Dict[str, Any]:
        """Register a local file-backed session served through the real loopback HTTP/1.1 Range server.

        Useful for deterministic unit/integration testing without live BitTorrent peers.
        """
        abs_path = os.path.abspath(file_path)
        if not os.path.isfile(abs_path):
            raise FileNotFoundError(abs_path)

        norm_hash = normalize_info_hash(info_hash)
        port = self._ensure_http_server()
        sid = session_id or secrets.token_hex(8)
        local_url = f"http://127.0.0.1:{port}/stream/{sid}"

        session = _TorrentSession(
            session_id=sid,
            info_hash=norm_hash,
            requested_file_idx=0,
            title=file_name or os.path.basename(abs_path),
            using_external_server=False,
            local_url=local_url,
            mock_file_path=abs_path,
            on_seek=on_seek,
        )
        if file_name:
            session.file_name = file_name

        with self._lock:
            self._sessions[sid] = session
            self._current_session_id = sid

        return {
            "ok": True,
            "sessionId": sid,
            "stats": session.to_stats(),
        }

    def get_status(self, session_id: Optional[str] = None) -> Dict[str, Any]:
        """Return current playback/buffering statistics for ``session_id`` (or active session)."""
        with self._lock:
            sid = (session_id or "").strip() or self._current_session_id
            session = self._sessions.get(sid) if sid else None

        if session is None:
            return {
                "ok": False,
                "stats": {
                    "sessionId": sid or "",
                    "active": False,
                    "ready": False,
                    "usingExternalServer": False,
                    "infoHash": "",
                    "fileName": "",
                    "fileSize": 0,
                    "bufferPercent": 0.0,
                    "totalProgressPercent": 0.0,
                    "peers": 0,
                    "seeds": 0,
                    "downloadRateBps": 0,
                    "uploadRateBps": 0,
                    "statusText": "متوقف",
                    "localUrl": "",
                    "subtitlePath": "",
                    "error": "",
                },
                "error": "لا توجد جلسة تورنت نشطة.",
            }

        return {"ok": True, "stats": session.to_stats()}

    def stop_session(self, session_id: Optional[str] = None) -> Dict[str, Any]:
        """Stop a specific torrent session (or all active sessions when ``session_id`` is None).

        Detaches handles under a short lock and performs all libtorrent / filesystem
        cleanup OUTSIDE ``self._lock`` to guarantee zero deadlocks.
        """
        detached: List[_TorrentSession] = []
        lt_sess: Any = None

        with self._lock:
            lt_sess = self._lt_session
            if session_id is None or str(session_id).strip() == "":
                detached = list(self._sessions.values())
                self._sessions.clear()
                self._current_session_id = ""
            else:
                sid = str(session_id).strip()
                sess = self._sessions.pop(sid, None)
                if sess is not None:
                    detached.append(sess)
                if self._current_session_id == sid:
                    self._current_session_id = next(iter(self._sessions), "")

        for sess in detached:
            self._teardown_detached_session(sess, lt_sess)

        self._prune_cache_to_limit()

        return {"ok": True, "stopped": len(detached)}

    def _teardown_detached_session(self, sess: _TorrentSession, lt_sess: Any) -> None:
        handle, save_dir = sess.mark_stopped()
        # Wait briefly for any in-flight HTTP reader thread to close its file descriptor
        sess.wait_no_readers(timeout=1.2)

        if handle is not None and lt_sess is not None:
            try:
                if handle.is_valid():
                    if hasattr(lt, "options_t") and hasattr(lt.options_t, "delete_files"):
                        lt_sess.remove_torrent(handle, lt.options_t.delete_files)
                    else:
                        lt_sess.remove_torrent(handle)
            except Exception as exc:
                logger.debug("remove_torrent error: %s", exc)

        if save_dir and os.path.isdir(save_dir):
            self._remove_dir_with_retry(save_dir)

    @staticmethod
    def _remove_dir_with_retry(path: str, retries: int = 5) -> None:
        for attempt in range(retries):
            if not os.path.isdir(path):
                return
            try:
                shutil.rmtree(path)
                return
            except OSError:
                if attempt + 1 < retries:
                    time.sleep(0.08)
        shutil.rmtree(path, ignore_errors=True)

    def shutdown(self) -> None:
        """Stop all sessions, shut down HTTP server & monitor thread, release libtorrent.

        Idempotent and safe to call repeatedly (registered with ``atexit``).
        """
        with self._lock:
            self._shutdown_called = True
            detached = list(self._sessions.values())
            self._sessions.clear()
            self._current_session_id = ""

            http_server = self._http_server
            http_thread = self._http_thread
            self._http_server = None
            self._http_thread = None
            self._http_port = 0

            lt_sess = self._lt_session
            monitor_thread = self._monitor_thread
            self._lt_session = None
            self._monitor_thread = None

        # Signal monitor thread to exit BEFORE detaching/tearing down
        self._monitor_stop.set()

        # 1. Mark all sessions stopped immediately so HTTP handlers unblock fast
        detached_handles: List[Tuple[_TorrentSession, Any, str]] = []
        for sess in detached:
            handle, save_dir = sess.mark_stopped()
            detached_handles.append((sess, handle, save_dir))

        # 2. Shut down loopback HTTP server outside lock
        if http_server is not None:
            try:
                http_server.shutdown()
            except Exception:
                pass
            try:
                http_server.server_close()
            except Exception:
                pass
        if http_thread is not None and http_thread.is_alive() and http_thread is not threading.current_thread():
            try:
                http_thread.join(timeout=2.0)
            except Exception:
                pass

        # 3. Join monitor thread outside lock
        if monitor_thread is not None and monitor_thread.is_alive() and monitor_thread is not threading.current_thread():
            try:
                monitor_thread.join(timeout=3.0)
            except Exception:
                pass

        # 4. Remove torrents and release libtorrent session
        for sess, handle, _ in detached_handles:
            sess.wait_no_readers(timeout=0.5)
            if handle is not None and lt_sess is not None:
                try:
                    if handle.is_valid():
                        if hasattr(lt, "options_t") and hasattr(lt.options_t, "delete_files"):
                            lt_sess.remove_torrent(handle, lt.options_t.delete_files)
                        else:
                            lt_sess.remove_torrent(handle)
                except Exception:
                    pass

        if lt_sess is not None:
            try:
                lt_sess.apply_settings(
                    {
                        "enable_dht": False,
                        "enable_lsd": False,
                        "enable_upnp": False,
                        "enable_natpmp": False,
                        "stop_tracker_timeout": 0,
                    }
                )
            except Exception:
                pass
            del lt_sess

        # 5. Clean per-session temp directories
        for _, _, save_dir in detached_handles:
            if save_dir and os.path.isdir(save_dir):
                self._remove_dir_with_retry(save_dir, retries=4)

    # ------------------------------------------------------------------
    # Background libtorrent Monitor & Piece Scheduler
    # ------------------------------------------------------------------

    def _monitor_loop(self) -> None:
        while not self._monitor_stop.is_set():
            with self._lock:
                lt_sess = self._lt_session
                sessions = list(self._sessions.values())

            if lt_sess is None:
                break

            try:
                alerts = lt_sess.pop_alerts()
            except Exception:
                alerts = []

            piece_alert_seen = False
            for alert in alerts:
                cls_name = type(alert).__name__
                if "piece_finished" in cls_name or "metadata_received" in cls_name:
                    piece_alert_seen = True

            for sess in sessions:
                if sess.is_stopped() or sess.using_external_server or sess.mock_file_path:
                    continue
                try:
                    self._poll_p2p_session(sess, notify_readers=piece_alert_seen)
                except Exception as exc:
                    logger.debug("Monitor poll error for %s: %s", sess.session_id, exc)

            self._monitor_stop.wait(timeout=0.35)

    def _poll_p2p_session(self, sess: _TorrentSession, notify_readers: bool = False) -> None:
        with sess._cond:
            if sess.stopped or sess.handle is None:
                return
            handle = sess.handle
            had_metadata = sess.has_metadata

        try:
            if not handle.is_valid():
                return
            st = handle.status()
        except Exception:
            return

        # Check for fatal torrent error
        err_msg = ""
        try:
            if getattr(st, "error", ""):
                err_msg = str(st.error)
            elif hasattr(st, "errc") and st.errc and st.errc.value() != 0:
                err_msg = str(st.errc.message())
        except Exception:
            err_msg = ""

        if err_msg:
            with sess._cond:
                sess.error = f"خطأ في التورنت: {err_msg}"
                sess.status_text = sess.error
                sess._cond.notify_all()
            return

        peers = int(getattr(st, "num_peers", 0) or 0)
        seeds = int(getattr(st, "num_seeds", 0) or 0)
        dl_rate = int(getattr(st, "download_payload_rate", getattr(st, "download_rate", 0)) or 0)
        ul_rate = int(getattr(st, "upload_payload_rate", getattr(st, "upload_rate", 0)) or 0)
        has_meta = bool(getattr(st, "has_metadata", False))

        if has_meta and not had_metadata:
            self._configure_session_after_metadata(sess, handle)

        # Update buffer & total progress once metadata is configured
        buf_pct = 0.0
        total_pct = 0.0
        now_ready = False
        sub_path_ready = ""

        with sess._cond:
            meta_ready = sess.has_metadata
            initial_pieces = list(sess.initial_pieces)
            file_idx = sess.file_idx
            file_size = sess.file_size
            sub_idx = sess.sub_file_idx
            sub_expected = sess.sub_file_path_expected
            sub_size = sess.sub_file_size
            already_ready = sess.ready

        if meta_ready and initial_pieces:
            try:
                have_count = sum(1 for p in initial_pieces if handle.have_piece(p))
                buf_pct = (have_count / len(initial_pieces)) * 100.0
                now_ready = already_ready or (have_count >= len(initial_pieces))
            except Exception:
                buf_pct = 0.0

            try:
                fprog = handle.file_progress()
                if file_size > 0 and 0 <= file_idx < len(fprog):
                    total_pct = min(100.0, (float(fprog[file_idx]) / float(file_size)) * 100.0)
                if sub_idx is not None and 0 <= sub_idx < len(fprog) and sub_size > 0:
                    if fprog[sub_idx] >= sub_size and sub_expected and os.path.isfile(sub_expected):
                        sub_path_ready = sub_expected
            except Exception:
                pass
        elif meta_ready and file_size == 0:
            buf_pct = 100.0
            total_pct = 100.0
            now_ready = True

        if now_ready:
            buf_pct = 100.0
            status_text = "جاهز للتشغيل"
        elif meta_ready:
            status_text = f"جاري التخزين المؤقت للبث ({buf_pct:.0f}%)..."
        elif peers > 0:
            status_text = f"جاري جلب بيانات التورنت ({peers} نظير)..."
        else:
            status_text = "جاري البحث عن النظراء وجلب بيانات التورنت..."

        with sess._cond:
            sess.peers = peers
            sess.seeds = seeds
            sess.download_rate_bps = dl_rate
            sess.upload_rate_bps = ul_rate
            sess.buffer_percent = buf_pct
            sess.total_progress_percent = total_pct
            if now_ready:
                sess.ready = True
            if sub_path_ready:
                sess.subtitle_path = sub_path_ready
            if not sess.error:
                sess.status_text = status_text
            if notify_readers or now_ready:
                sess._cond.notify_all()

    def _configure_session_after_metadata(self, sess: _TorrentSession, handle: Any) -> None:
        """Select video + companion subtitle file and prioritize header/tail/lookahead pieces."""
        ti = handle.torrent_file()
        if ti is None:
            return
        fs = ti.layout() if hasattr(ti, "layout") else ti.files()
        num_files = fs.num_files()
        piece_length = int(ti.piece_length())
        num_pieces = int(ti.num_pieces())

        files_list: List[Dict[str, Any]] = []
        for i in range(num_files):
            files_list.append(
                {
                    "path": fs.file_path(i),
                    "size": int(fs.file_size(i)),
                    "offset": int(fs.file_offset(i)),
                }
            )

        target_idx = select_video_file(files_list, sess.requested_file_idx)
        if target_idx < 0 or target_idx >= num_files:
            with sess._cond:
                sess.error = "لم يتم العثور على ملف فيديو صالح داخل التورنت."
                sess.status_text = sess.error
                sess._cond.notify_all()
            return

        target_info = files_list[target_idx]
        target_path = _safe_join_under(sess.save_dir, target_info["path"])
        if target_path is None:
            with sess._cond:
                sess.error = "مسار ملف التورنت غير آمن."
                sess.status_text = sess.error
                sess._cond.notify_all()
            return

        file_size = target_info["size"]
        file_offset = target_info["offset"]
        file_name = os.path.basename(target_info["path"].replace("\\", "/"))

        sub_idx = select_companion_subtitle_file(files_list, target_idx)
        sub_path_expected = ""
        sub_size = 0
        if sub_idx is not None and 0 <= sub_idx < num_files:
            candidate_sub = _safe_join_under(sess.save_dir, files_list[sub_idx]["path"])
            if candidate_sub is not None:
                sub_path_expected = candidate_sub
                sub_size = files_list[sub_idx]["size"]
            else:
                sub_idx = None

        # Set file priorities: 0 for everything except target video (4) and companion subtitle (7)
        file_prios = [0] * num_files
        file_prios[target_idx] = 4
        if sub_idx is not None:
            file_prios[sub_idx] = 7
        try:
            handle.prioritize_files(file_prios)
        except Exception:
            for idx, prio in enumerate(file_prios):
                try:
                    handle.file_priority(idx, prio)
                except Exception:
                    pass

        try:
            if hasattr(lt, "torrent_flags") and hasattr(handle, "set_flags"):
                handle.set_flags(lt.torrent_flags.sequential_download)
            else:
                handle.set_sequential_download(True)
        except Exception:
            pass

        # Compute file piece span + initial header & tail pieces
        if file_size > 0 and piece_length > 0 and num_pieces > 0:
            f_first, f_last = compute_piece_range(
                file_offset, 0, file_size - 1, piece_length, num_pieces
            )
            header_end_byte = min(file_size - 1, max(piece_length - 1, INITIAL_HEADER_BUFFER_BYTES - 1))
            h_first, h_last = compute_piece_range(
                file_offset, 0, header_end_byte, piece_length, num_pieces
            )
            h_last = min(f_last, h_first + MAX_INITIAL_HEADER_PIECES - 1, h_last)
            header_pieces = list(range(h_first, h_last + 1))

            tail_start_byte = max(0, file_size - INITIAL_TAIL_BUFFER_BYTES)
            t_first, t_last = compute_piece_range(
                file_offset, tail_start_byte, file_size - 1, piece_length, num_pieces
            )
            t_first = max(f_first, t_last - MAX_INITIAL_TAIL_PIECES + 1, t_first)
            tail_pieces = list(range(t_first, t_last + 1))

            # Deduplicated required initial pieces (header + tail)
            initial_pieces: List[int] = []
            seen_p = set()
            for p in header_pieces + tail_pieces:
                if p not in seen_p:
                    seen_p.add(p)
                    initial_pieces.append(p)

            # Prioritize header + tail + lookahead window
            deadline_ms = 50
            for p in header_pieces:
                try:
                    handle.piece_priority(p, 7)
                    handle.set_piece_deadline(p, deadline_ms)
                    deadline_ms += 100
                except Exception:
                    pass
            for p in tail_pieces:
                if p not in header_pieces:
                    try:
                        handle.piece_priority(p, 7)
                        handle.set_piece_deadline(p, 150)
                    except Exception:
                        pass

            # Lookahead window immediately after header
            lookahead_count = max(
                4,
                min(MAX_LOOKAHEAD_PIECES, max(1, LOOKAHEAD_WINDOW_BYTES // max(1, piece_length))),
            )
            for p in range(h_last + 1, min(f_last, h_last + lookahead_count) + 1):
                if p not in seen_p:
                    try:
                        handle.piece_priority(p, 5)
                    except Exception:
                        pass
        else:
            f_first = f_last = 0
            tail_pieces = []
            initial_pieces = []

        with sess._cond:
            sess.has_metadata = True
            sess.file_idx = target_idx
            sess.file_name = file_name
            sess.file_path = target_path
            sess.file_size = file_size
            sess.file_offset = file_offset
            sess.piece_length = piece_length
            sess.num_pieces = num_pieces
            sess.file_first_piece = f_first
            sess.file_last_piece = f_last
            sess.tail_pieces = tail_pieces
            sess.initial_pieces = initial_pieces
            sess.last_prio_piece = f_first
            sess.sub_file_idx = sub_idx
            sess.sub_file_path_expected = sub_path_expected
            sess.sub_file_size = sub_size
            sess._cond.notify_all()


# ---------------------------------------------------------------------------
# Singleton Registry + atexit Shutdown
# ---------------------------------------------------------------------------

_MANAGERS_LOCK = threading.Lock()
_MANAGERS: Dict[str, StremioTorrentManager] = {}
_ATEXIT_REGISTERED = False


def _shutdown_all_managers() -> None:
    with _MANAGERS_LOCK:
        mgrs = list(_MANAGERS.values())
        _MANAGERS.clear()
    for mgr in mgrs:
        try:
            mgr.shutdown()
        except Exception:
            pass


def get_torrent_manager(app_dir: Optional[str] = None) -> StremioTorrentManager:
    """Return the singleton ``StremioTorrentManager`` for ``app_dir``."""
    global _ATEXIT_REGISTERED
    with _MANAGERS_LOCK:
        if not app_dir:
            if _MANAGERS:
                return next(iter(_MANAGERS.values()))
            resolved = os.path.abspath(os.getcwd())
        else:
            resolved = os.path.abspath(app_dir)

        key = os.path.normcase(resolved)
        mgr = _MANAGERS.get(key)
        if mgr is None:
            mgr = StremioTorrentManager(resolved)
            _MANAGERS[key] = mgr
            if not _ATEXIT_REGISTERED:
                atexit.register(_shutdown_all_managers)
                _ATEXIT_REGISTERED = True
        return mgr
