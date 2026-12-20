# -*- coding: utf-8 -*-
"""Cross-Device LAN / QR Sync Engine (MYPLYR_SYNC_V1) for MyPlyr Desktop.

Pure Python 3.11 standard-library implementation providing:
- Exact ``MYPLYR_SYNC_V1`` bidirectional protocol compatible with MyPlyr Android
  (``LanSyncServer`` / ``LanSyncClient``)
- Ephemeral ``ThreadingHTTPServer`` host (``LanSyncHost``) with primary LAN IPv4
  detection, random 6-digit numeric PIN, constant-time ``hmac.compare_digest``
  authentication on ``X-Sync-Pin``, 10-minute auto-expiry timer, and 16 MB limit
- Pure-Python ISO/IEC 18004 Byte-mode QR code encoder (Versions 1–9, ECC Level L,
  Reed-Solomon over GF(256), 8-mask penalty evaluation, crisp SVG rendering) with
  zero external dependencies
- ``LanSyncClient`` supporting pairing URI (``myplyr-sync://v1?url=...&pin=...``)
  and manual ``IP:PORT`` + PIN input, direct proxy-free LAN HTTP transport, probe,
  pull, push, and bidirectional sync
"""
from __future__ import annotations

import hmac
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import logging
import re
import secrets
import socket
import threading
import time
from typing import Any, Callable, Dict, List, NamedTuple, Optional, Tuple
import urllib.error
import urllib.parse
import urllib.request

__all__ = [
    "SYNC_FORMAT",
    "SYNC_URI_SCHEME",
    "SYNC_PIN_HEADER",
    "MAX_SYNC_PAYLOAD_BYTES",
    "DEFAULT_HOST_TTL_SEC",
    "PairingTarget",
    "detect_lan_ipv4",
    "generate_qr_matrix",
    "generate_qr_svg",
    "compute_sync_counts",
    "build_sync_envelope",
    "normalize_sync_payload",
    "LanSyncHost",
    "LanSyncClient",
]

logger = logging.getLogger("myplyr.sync")

SYNC_FORMAT = "myplyr_sync_v1"
SYNC_URI_SCHEME = "myplyr-sync://v1"
SYNC_PIN_HEADER = "X-Sync-Pin"
MAX_SYNC_PAYLOAD_BYTES = 16 * 1024 * 1024
DEFAULT_HOST_TTL_SEC = 600.0

_USER_AGENT = "MyPlyr/7.21.0 (Windows; LAN-Sync/1)"
_CTRL_RE = re.compile(r"[\x00-\x1f\x7f]")
_PIN_RE = re.compile(r"^\d{6}$")


class PairingTarget(NamedTuple):
    """Parsed LAN sync peer endpoint and 6-digit PIN."""

    base_url: str
    pin: str


# ---------------------------------------------------------------------------
# Pure-Python ISO/IEC 18004 QR Code Encoder (Byte Mode, Versions 1..9, ECC-L)
# ---------------------------------------------------------------------------

_GF_EXP = [0] * 512
_GF_LOG = [0] * 256
_gf_x = 1
for _gf_i in range(255):
    _GF_EXP[_gf_i] = _gf_x
    _GF_LOG[_gf_x] = _gf_i
    _gf_x <<= 1
    if _gf_x & 0x100:
        _gf_x ^= 0x11D
for _gf_i in range(255, 512):
    _GF_EXP[_gf_i] = _GF_EXP[_gf_i - 255]


def _gf_mul(a: int, b: int) -> int:
    if a == 0 or b == 0:
        return 0
    return _GF_EXP[_GF_LOG[a] + _GF_LOG[b]]


def _rs_generator(ec_len: int) -> List[int]:
    poly = [1]
    for i in range(ec_len):
        root = _GF_EXP[i]
        nxt = [0] * (len(poly) + 1)
        for j, coeff in enumerate(poly):
            nxt[j] ^= coeff
            nxt[j + 1] ^= _gf_mul(coeff, root)
        poly = nxt
    return poly


def _rs_encode(data: List[int], ec_len: int) -> List[int]:
    gen = _rs_generator(ec_len)
    buf = list(data) + [0] * ec_len
    for i in range(len(data)):
        coef = buf[i]
        if coef != 0:
            for j in range(1, len(gen)):
                buf[i + j] ^= _gf_mul(gen[j], coef)
    return buf[len(data):]


# ISO/IEC 18004 Table 9 (ECC Level L), Versions 1..9:
# (version, total_data_cw, ec_per_block, num_blocks, block_data_cw, align_centers, rem_bits, byte_cap)
_QR_VERSIONS_L: Tuple[Tuple[int, int, int, int, int, Tuple[int, ...], int, int], ...] = (
    (1, 19, 7, 1, 19, (), 0, 17),
    (2, 34, 10, 1, 34, (6, 18), 7, 32),
    (3, 55, 15, 1, 55, (6, 22), 7, 53),
    (4, 80, 20, 1, 80, (6, 26), 7, 78),
    (5, 108, 26, 1, 108, (6, 30), 7, 106),
    (6, 136, 18, 2, 68, (6, 34), 7, 134),
    (7, 156, 20, 2, 78, (6, 22, 38), 0, 154),
    (8, 194, 24, 2, 97, (6, 24, 42), 0, 192),
    (9, 232, 30, 2, 116, (6, 26, 46), 0, 230),
)


def _qr_format_bits_l(mask_id: int) -> int:
    """Compute 15-bit BCH(15,5) format info for ECC-L ('01') and mask 0..7."""
    data5 = (0b01 << 3) | (mask_id & 0x07)
    rem = data5 << 10
    for bit in range(14, 9, -1):
        if rem & (1 << bit):
            rem ^= 0x537 << (bit - 10)
    return ((data5 << 10) | rem) ^ 0x5412


def _qr_version_bits(version: int) -> int:
    """Compute 18-bit BCH(18,6) version info for QR Versions >= 7."""
    rem = version << 12
    for bit in range(17, 11, -1):
        if rem & (1 << bit):
            rem ^= 0x1F25 << (bit - 12)
    return (version << 12) | rem


def _qr_mask_bit(mask_id: int, r: int, c: int) -> bool:
    if mask_id == 0:
        return (r + c) % 2 == 0
    if mask_id == 1:
        return r % 2 == 0
    if mask_id == 2:
        return c % 3 == 0
    if mask_id == 3:
        return (r + c) % 3 == 0
    if mask_id == 4:
        return ((r // 2) + (c // 3)) % 2 == 0
    if mask_id == 5:
        return ((r * c) % 2) + ((r * c) % 3) == 0
    if mask_id == 6:
        return (((r * c) % 2) + ((r * c) % 3)) % 2 == 0
    return (((r + c) % 2) + ((r * c) % 3)) % 2 == 0


def _qr_write_format(grid: List[List[bool]], size: int, fmt: int) -> None:
    # Copy 1 around top-left finder (bit 14 -> bit 0)
    coords1 = (
        (8, 0), (8, 1), (8, 2), (8, 3), (8, 4), (8, 5), (8, 7), (8, 8),
        (7, 8), (5, 8), (4, 8), (3, 8), (2, 8), (1, 8), (0, 8),
    )
    # Copy 2 around bottom-left and top-right finders (bit 14 -> bit 0)
    coords2 = (
        (size - 1, 8), (size - 2, 8), (size - 3, 8), (size - 4, 8),
        (size - 5, 8), (size - 6, 8), (size - 7, 8),
        (8, size - 8), (8, size - 7), (8, size - 6), (8, size - 5),
        (8, size - 4), (8, size - 3), (8, size - 2), (8, size - 1),
    )
    for idx in range(15):
        val = bool((fmt >> (14 - idx)) & 1)
        r1, c1 = coords1[idx]
        r2, c2 = coords2[idx]
        grid[r1][c1] = val
        grid[r2][c2] = val


def _qr_penalty(grid: List[List[bool]], size: int) -> int:
    penalty = 0
    # Rule 1: 5+ consecutive modules of same color in row/column
    for r in range(size):
        run_color = grid[r][0]
        run_len = 1
        for c in range(1, size):
            if grid[r][c] == run_color:
                run_len += 1
            else:
                if run_len >= 5:
                    penalty += 3 + (run_len - 5)
                run_color = grid[r][c]
                run_len = 1
        if run_len >= 5:
            penalty += 3 + (run_len - 5)

    for c in range(size):
        run_color = grid[0][c]
        run_len = 1
        for r in range(1, size):
            if grid[r][c] == run_color:
                run_len += 1
            else:
                if run_len >= 5:
                    penalty += 3 + (run_len - 5)
                run_color = grid[r][c]
                run_len = 1
        if run_len >= 5:
            penalty += 3 + (run_len - 5)

    # Rule 2: 2x2 blocks of same color
    for r in range(size - 1):
        row0 = grid[r]
        row1 = grid[r + 1]
        for c in range(size - 1):
            v = row0[c]
            if v == row0[c + 1] == row1[c] == row1[c + 1]:
                penalty += 3

    # Rule 3: finder-like 1:1:3:1:1 patterns flanked by 4 light modules
    pat_a = (True, False, True, True, True, False, True, False, False, False, False)
    pat_b = (False, False, False, False, True, False, True, True, True, False, True)
    for r in range(size):
        row = grid[r]
        for c in range(size - 10):
            seg = tuple(row[c:c + 11])
            if seg == pat_a or seg == pat_b:
                penalty += 40
    for c in range(size):
        col = [grid[r][c] for r in range(size)]
        for r in range(size - 10):
            seg = tuple(col[r:r + 11])
            if seg == pat_a or seg == pat_b:
                penalty += 40

    # Rule 4: dark-to-total ratio deviation from 50%
    dark = sum(1 for row in grid for cell in row if cell)
    total = size * size
    pct = (dark * 100) / total
    k = int(abs(pct - 50) // 5)
    penalty += k * 10
    return penalty


def generate_qr_matrix(text: str) -> List[List[bool]]:
    """Encode UTF-8 ``text`` into a standards-compliant ISO/IEC 18004 QR boolean matrix (ECC-L)."""
    payload = str(text or "").encode("utf-8")
    spec = None
    for row in _QR_VERSIONS_L:
        if len(payload) <= row[7]:
            spec = row
            break
    if spec is None:
        raise ValueError(f"QR payload too long ({len(payload)} bytes; max 230)")

    version, total_data_cw, ec_per_block, num_blocks, block_data_cw, align_centers, rem_bits, _cap = spec
    size = 17 + 4 * version

    # 1. Build Byte-mode bit stream
    bits: List[int] = []

    def _append_bits(val: int, length: int) -> None:
        for shift in range(length - 1, -1, -1):
            bits.append((val >> shift) & 1)

    _append_bits(0b0100, 4)          # Byte mode indicator
    _append_bits(len(payload), 8)    # 8-bit length (Versions 1..9)
    for b in payload:
        _append_bits(b, 8)

    max_data_bits = total_data_cw * 8
    term_len = min(4, max_data_bits - len(bits))
    _append_bits(0, term_len)
    while len(bits) % 8 != 0:
        bits.append(0)

    data_cw: List[int] = []
    for i in range(0, len(bits), 8):
        byte_val = 0
        for j in range(8):
            byte_val = (byte_val << 1) | bits[i + j]
        data_cw.append(byte_val)

    pad_cycle = (0xEC, 0x11)
    pad_idx = 0
    while len(data_cw) < total_data_cw:
        data_cw.append(pad_cycle[pad_idx & 1])
        pad_idx += 1

    # 2. Split into RS blocks, compute EC codewords, and interleave
    data_blocks = [
        data_cw[i * block_data_cw:(i + 1) * block_data_cw]
        for i in range(num_blocks)
    ]
    ec_blocks = [_rs_encode(blk, ec_per_block) for blk in data_blocks]

    interleaved: List[int] = []
    for i in range(block_data_cw):
        for blk in data_blocks:
            interleaved.append(blk[i])
    for i in range(ec_per_block):
        for ec in ec_blocks:
            interleaved.append(ec[i])

    final_bits: List[int] = []
    for cw in interleaved:
        for shift in range(7, -1, -1):
            final_bits.append((cw >> shift) & 1)
    final_bits.extend([0] * rem_bits)

    # 3. Populate function patterns
    modules = [[False] * size for _ in range(size)]
    is_func = [[False] * size for _ in range(size)]

    def _set_func(r: int, c: int, val: bool) -> None:
        modules[r][c] = val
        is_func[r][c] = True

    # Finder patterns + 1-module white separators
    for top, left in ((0, 0), (0, size - 7), (size - 7, 0)):
        for r in range(top - 1, top + 8):
            if not (0 <= r < size):
                continue
            for c in range(left - 1, left + 8):
                if not (0 <= c < size):
                    continue
                dr = r - top
                dc = c - left
                if 0 <= dr <= 6 and 0 <= dc <= 6:
                    dark = (
                        dr in (0, 6)
                        or dc in (0, 6)
                        or (2 <= dr <= 4 and 2 <= dc <= 4)
                    )
                else:
                    dark = False
                _set_func(r, c, dark)

    # Alignment patterns
    for cr in align_centers:
        for cc in align_centers:
            if (cr < 9 and cc < 9) or (cr < 9 and cc >= size - 8) or (cr >= size - 8 and cc < 9):
                continue
            for dr in range(-2, 3):
                for dc in range(-2, 3):
                    dark = max(abs(dr), abs(dc)) in (0, 2)
                    _set_func(cr + dr, cc + dc, dark)

    # Timing patterns
    for i in range(8, size - 8):
        dark = (i % 2) == 0
        if not is_func[6][i]:
            _set_func(6, i, dark)
        if not is_func[i][6]:
            _set_func(i, 6, dark)

    # Dark module
    _set_func(size - 8, 8, True)

    # Reserve format info modules
    for i in range(9):
        if i != 6:
            is_func[8][i] = True
            is_func[i][8] = True
    for i in range(size - 8, size):
        is_func[8][i] = True
    for i in range(size - 7, size):
        is_func[i][8] = True

    # Version info modules for Version >= 7
    if version >= 7:
        vbits = _qr_version_bits(version)
        for i in range(18):
            val = bool((vbits >> i) & 1)
            a = size - 11 + (i % 3)
            b = i // 3
            _set_func(a, b, val)
            _set_func(b, a, val)

    # 4. Place data + EC bits in standard 2-column zigzag
    bit_idx = 0
    upward = True
    col = size - 1
    while col > 0:
        if col == 6:
            col -= 1
        row_iter = range(size - 1, -1, -1) if upward else range(size)
        for r in row_iter:
            for dc in (0, -1):
                c = col + dc
                if not is_func[r][c]:
                    modules[r][c] = bool(final_bits[bit_idx]) if bit_idx < len(final_bits) else False
                    bit_idx += 1
        upward = not upward
        col -= 2

    # 5. Evaluate all 8 mask patterns and select lowest-penalty mask
    best_grid: Optional[List[List[bool]]] = None
    best_score: Optional[int] = None
    for mask_id in range(8):
        cand = [list(row) for row in modules]
        for r in range(size):
            for c in range(size):
                if not is_func[r][c] and _qr_mask_bit(mask_id, r, c):
                    cand[r][c] = not cand[r][c]
        _qr_write_format(cand, size, _qr_format_bits_l(mask_id))
        score = _qr_penalty(cand, size)
        if best_score is None or score < best_score:
            best_score = score
            best_grid = cand

    assert best_grid is not None
    return best_grid


def generate_qr_svg(
    text: str,
    module_size: int = 6,
    border: int = 4,
    dark_color: str = "#111111",
    light_color: str = "#FFFFFF",
) -> str:
    """Render UTF-8 ``text`` as a crisp self-contained SVG QR code string."""
    matrix = generate_qr_matrix(text)
    n = len(matrix)
    b = max(2, int(border))
    ms = max(2, int(module_size))
    vb = n + 2 * b
    px = vb * ms

    path_cmds: List[str] = []
    for r, row in enumerate(matrix):
        c = 0
        while c < n:
            if row[c]:
                start = c
                while c < n and row[c]:
                    c += 1
                run = c - start
                path_cmds.append(f"M{start + b} {r + b}h{run}v1h-{run}z")
            else:
                c += 1

    path_d = "".join(path_cmds)
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {vb} {vb}" '
        f'width="{px}" height="{px}" shape-rendering="crispEdges" role="img" aria-label="QR Code">'
        f'<rect width="100%" height="100%" fill="{light_color}"/>'
        f'<path fill="{dark_color}" d="{path_d}"/>'
        f"</svg>"
    )


# ---------------------------------------------------------------------------
# LAN IPv4 Detection & MYPLYR_SYNC_V1 Payload Helpers
# ---------------------------------------------------------------------------

def _is_usable_lan_ipv4(ip: str) -> bool:
    if not ip or ":" in ip:
        return False
    if ip.startswith("127.") or ip.startswith("0.") or ip.startswith("169.254."):
        return False
    return True


def _is_private_ipv4(ip: str) -> bool:
    if ip.startswith("192.168.") or ip.startswith("10."):
        return True
    if ip.startswith("172."):
        parts = ip.split(".")
        if len(parts) == 4 and parts[1].isdigit():
            return 16 <= int(parts[1]) <= 31
    return False


def detect_lan_ipv4() -> str:
    """Detect primary LAN IPv4 address using UDP routing-table probe + interface fallback."""
    for target in (("8.8.8.8", 80), ("1.1.1.1", 80), ("192.168.1.1", 80)):
        sock = None
        try:
            sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            sock.settimeout(0.5)
            sock.connect(target)
            ip = sock.getsockname()[0]
            if _is_usable_lan_ipv4(ip):
                return ip
        except OSError:
            pass
        finally:
            if sock is not None:
                try:
                    sock.close()
                except OSError:
                    pass

    candidates: List[str] = []
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            if _is_usable_lan_ipv4(ip) and ip not in candidates:
                candidates.append(ip)
    except OSError:
        pass

    for ip in candidates:
        if _is_private_ipv4(ip):
            return ip
    if candidates:
        return candidates[0]
    return "127.0.0.1"


def _safe_int(val: Any, default: int = 0) -> int:
    if isinstance(val, bool) or val is None:
        return default
    try:
        return int(val)
    except (TypeError, ValueError):
        return default


def _safe_float(val: Any, default: float = 0.0) -> float:
    if isinstance(val, bool) or val is None:
        return default
    try:
        f = float(val)
        if f != f or f in (float("inf"), float("-inf")):
            return default
        return f
    except (TypeError, ValueError):
        return default


def _clean_str(val: Any, limit: int = 2048) -> str:
    if val is None:
        return ""
    s = str(val).replace("\x00", "").strip()
    return s[:limit] if limit and len(s) > limit else s


def _normalize_cw_entry(raw: dict) -> Optional[dict]:
    if not isinstance(raw, dict):
        return None
    stremio_id = _clean_str(raw.get("stremioId") or raw.get("id"), 256)
    if not stremio_id:
        return None

    parts = stremio_id.split(":")
    derived_imdb = parts[0].strip() if parts and parts[0].strip().lower().startswith("tt") else ""
    derived_season = _safe_int(parts[1], 0) if len(parts) >= 3 else 0
    derived_episode = _safe_int(parts[2], 0) if len(parts) >= 3 else 0

    imdb_id = _clean_str(raw.get("imdbId"), 128) or derived_imdb or parts[0].strip()
    season = max(0, _safe_int(raw.get("season"), derived_season))
    episode = max(0, _safe_int(raw.get("episode"), derived_episode))
    mtype = _clean_str(raw.get("type"), 64).lower() or ("series" if (season > 0 or episode > 0 or len(parts) >= 3) else "movie")

    if raw.get("pos") is not None:
        pos = max(0.0, _safe_float(raw.get("pos"), 0.0))
    elif raw.get("posMs") is not None:
        pos = max(0.0, _safe_float(raw.get("posMs"), 0.0) / 1000.0)
    else:
        pos = 0.0

    if raw.get("dur") is not None:
        dur = max(0.0, _safe_float(raw.get("dur"), 0.0))
    elif raw.get("durMs") is not None:
        dur = max(0.0, _safe_float(raw.get("durMs"), 0.0) / 1000.0)
    else:
        dur = 0.0

    if raw.get("pct") is not None:
        pct = max(0.0, min(100.0, _safe_float(raw.get("pct"), 0.0)))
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
        "type": mtype,
        "title": _clean_str(raw.get("title") or raw.get("name") or stremio_id, 256),
        "poster": _clean_str(raw.get("poster"), 2048),
        "season": season,
        "episode": episode,
        "pos": round(pos, 2),
        "posMs": int(round(pos * 1000)),
        "dur": round(dur, 2),
        "durMs": int(round(dur * 1000)),
        "pct": round(pct, 1),
        "bingeGroup": _clean_str(raw.get("bingeGroup"), 256),
        "streamName": _clean_str(raw.get("streamName"), 256),
        "updatedAt": int(updated_at),
    }


def _normalize_iptv_entry(raw: dict) -> Optional[dict]:
    if not isinstance(raw, dict):
        return None
    name = _clean_str(raw.get("name"), 256)
    host = _clean_str(raw.get("host") or raw.get("server"), 512)
    user = _clean_str(raw.get("user") or raw.get("username"), 256)
    pwd = _clean_str(raw.get("pass") or raw.get("password"), 256)
    url = _clean_str(raw.get("url") or raw.get("m3uUrl"), 2048)

    raw_mirrors = raw.get("mirrors") if isinstance(raw.get("mirrors"), list) else raw.get("hosts")
    mirrors: List[str] = []
    if isinstance(raw_mirrors, list):
        for m in raw_mirrors:
            ms = _clean_str(m, 512)
            if ms and ms not in mirrors:
                mirrors.append(ms)

    raw_type = _clean_str(raw.get("type"), 32).lower()
    if raw_type in ("xtream", "m3u"):
        entry_type = raw_type
    else:
        entry_type = "m3u" if (url and not (host and user)) else "xtream"

    if entry_type == "m3u" and not url:
        return None
    if entry_type == "xtream" and not (host or mirrors or user):
        return None

    return {
        "name": name or host or url,
        "type": entry_type,
        "host": host or (mirrors[0] if mirrors else ""),
        "user": user,
        "pass": pwd,
        "url": url,
        "mirrors": mirrors,
    }


def _normalize_history_entry(raw: dict) -> Optional[dict]:
    if not isinstance(raw, dict):
        return None
    key = _clean_str(raw.get("key") or raw.get("id") or raw.get("url"), 1024)
    if not key:
        return None
    pos = max(0.0, _safe_float(raw.get("pos"), 0.0))
    if pos == 0.0 and raw.get("posMs") is not None:
        pos = max(0.0, _safe_float(raw.get("posMs"), 0.0) / 1000.0)
    dur = max(0.0, _safe_float(raw.get("dur"), 0.0))
    if dur == 0.0 and raw.get("durMs") is not None:
        dur = max(0.0, _safe_float(raw.get("durMs"), 0.0) / 1000.0)
    raw_ts = raw.get("updatedAt")
    if raw_ts is None:
        raw_ts = raw.get("updatedAtMs") or raw.get("t")
    updated_at = _safe_int(raw_ts, 0)
    if updated_at <= 0:
        updated_at = int(time.time() * 1000)
    elif updated_at < 10_000_000_000:
        updated_at = updated_at * 1000

    return {
        "key": key,
        "title": _clean_str(raw.get("title") or raw.get("name") or key, 256),
        "url": _clean_str(raw.get("url"), 2048),
        "type": _clean_str(raw.get("type"), 64),
        "pos": round(pos, 2),
        "dur": round(dur, 2),
        "poster": _clean_str(raw.get("poster"), 2048),
        "stremioId": _clean_str(raw.get("stremioId"), 256),
        "updatedAt": int(updated_at),
    }


def compute_sync_counts(payload: Optional[dict]) -> Dict[str, int]:
    """Compute standardized ``{iptv, stremioAddons, stremioLibrary, continueWatching, history}`` counts."""
    if not isinstance(payload, dict):
        return {
            "iptv": 0,
            "stremioAddons": 0,
            "stremioLibrary": 0,
            "continueWatching": 0,
            "history": 0,
        }
    stremio = payload.get("stremio") if isinstance(payload.get("stremio"), dict) else {}
    return {
        "iptv": len(payload.get("iptv") or []) if isinstance(payload.get("iptv"), list) else 0,
        "stremioAddons": len(stremio.get("addons") or []) if isinstance(stremio.get("addons"), list) else 0,
        "stremioLibrary": len(stremio.get("library") or []) if isinstance(stremio.get("library"), list) else 0,
        "continueWatching": len(stremio.get("continueWatching") or []) if isinstance(stremio.get("continueWatching"), list) else 0,
        "history": len(payload.get("history") or []) if isinstance(payload.get("history"), list) else 0,
    }


def normalize_sync_payload(raw: dict, default_platform: str = "desktop") -> dict:
    """Validate and normalize a ``MYPLYR_SYNC_V1`` payload dict."""
    if not isinstance(raw, dict):
        raise ValueError("بيانات المزامنة غير صالحة")
    fmt = str(raw.get("format") or "").strip()
    if fmt != SYNC_FORMAT:
        raise ValueError(f"صيغة مزامنة غير مدعومة: {fmt or 'unknown'}")

    stremio_raw = raw.get("stremio") if isinstance(raw.get("stremio"), dict) else {}
    addons = [a for a in (stremio_raw.get("addons") or []) if isinstance(a, dict)]
    library = [it for it in (stremio_raw.get("library") or []) if isinstance(it, dict)]

    cw_list: List[dict] = []
    for entry in (stremio_raw.get("continueWatching") or []):
        norm = _normalize_cw_entry(entry)
        if norm is not None:
            cw_list.append(norm)

    settings = stremio_raw.get("settings") if isinstance(stremio_raw.get("settings"), dict) else {}

    iptv_list: List[dict] = []
    for entry in (raw.get("iptv") or []):
        norm = _normalize_iptv_entry(entry)
        if norm is not None:
            iptv_list.append(norm)

    history_list: List[dict] = []
    for entry in (raw.get("history") or []):
        norm = _normalize_history_entry(entry)
        if norm is not None:
            history_list.append(norm)

    exported_at = _safe_int(raw.get("exportedAt"), int(time.time() * 1000))
    if 0 < exported_at < 10_000_000_000:
        exported_at *= 1000

    return {
        "format": SYNC_FORMAT,
        "exportedAt": exported_at,
        "platform": _clean_str(raw.get("platform") or default_platform, 32) or default_platform,
        "stremio": {
            "addons": addons,
            "library": library,
            "continueWatching": cw_list,
            "settings": dict(settings),
        },
        "iptv": iptv_list,
        "history": history_list,
    }


def build_sync_envelope(
    stremio: Optional[dict] = None,
    iptv: Optional[List[dict]] = None,
    history: Optional[List[dict]] = None,
    platform: str = "desktop",
) -> dict:
    """Build a canonical ``MYPLYR_SYNC_V1`` export envelope."""
    raw = {
        "format": SYNC_FORMAT,
        "exportedAt": int(time.time() * 1000),
        "platform": platform,
        "stremio": stremio if isinstance(stremio, dict) else {},
        "iptv": iptv if isinstance(iptv, list) else [],
        "history": history if isinstance(history, list) else [],
    }
    return normalize_sync_payload(raw, default_platform=platform)


def _normalize_merged_counts(raw: Any) -> Dict[str, int]:
    d = raw if isinstance(raw, dict) else {}
    return {
        "iptv": max(0, _safe_int(d.get("iptv"), 0)),
        "stremioAddons": max(0, _safe_int(d.get("stremioAddons"), 0)),
        "stremioLibrary": max(0, _safe_int(d.get("stremioLibrary"), 0)),
        "continueWatching": max(0, _safe_int(d.get("continueWatching"), 0)),
        "history": max(0, _safe_int(d.get("history"), 0)),
    }


# ---------------------------------------------------------------------------
# LanSyncHost (Ephemeral HTTP/1.1 Server + PIN Auth + Auto-Expiry + SVG QR)
# ---------------------------------------------------------------------------

class _LanSyncHTTPServer(ThreadingHTTPServer):
    allow_reuse_address = True
    daemon_threads = True
    block_on_close = False

    def __init__(self, server_address: Tuple[str, int], host_owner: "LanSyncHost") -> None:
        self.host_owner = host_owner
        super().__init__(server_address, _LanSyncRequestHandler)


class _LanSyncRequestHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, format: str, *args: Any) -> None:  # noqa: A002
        logger.debug("lan-sync: " + format, *args)

    def _send_json(self, status: int, obj: dict) -> None:
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        try:
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Connection", "close")
            self.end_headers()
            self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError, OSError):
            pass

    def _check_pin(self) -> bool:
        owner: LanSyncHost = self.server.host_owner  # type: ignore[attr-defined]
        provided = str(self.headers.get(SYNC_PIN_HEADER) or "").strip()
        if not owner._verify_pin(provided):
            self._send_json(401, {"ok": False, "error": "Invalid PIN"})
            return False
        return True

    def do_GET(self) -> None:
        owner: LanSyncHost = self.server.host_owner  # type: ignore[attr-defined]
        path = urllib.parse.urlsplit(self.path).path.rstrip("/")

        if not path.startswith("/sync/v1/"):
            self._send_json(404, {"ok": False, "error": "Not Found"})
            return
        if not self._check_pin():
            return

        if path == "/sync/v1/info":
            try:
                counts = owner._collect_counts()
                self._send_json(
                    200,
                    {
                        "ok": True,
                        "appName": owner.app_name,
                        "platform": "desktop",
                        "version": owner.version,
                        "counts": counts,
                    },
                )
            except Exception as exc:
                self._send_json(500, {"ok": False, "error": str(exc)[:240]})
            return

        if path == "/sync/v1/export":
            try:
                payload = owner._export_payload()
                self._send_json(200, payload)
            except Exception as exc:
                self._send_json(500, {"ok": False, "error": str(exc)[:240]})
            return

        self._send_json(404, {"ok": False, "error": "Not Found"})

    def do_POST(self) -> None:
        owner: LanSyncHost = self.server.host_owner  # type: ignore[attr-defined]
        path = urllib.parse.urlsplit(self.path).path.rstrip("/")

        if not path.startswith("/sync/v1/"):
            self._send_json(404, {"ok": False, "error": "Not Found"})
            return
        if not self._check_pin():
            return

        if path != "/sync/v1/import":
            self._send_json(404, {"ok": False, "error": "Not Found"})
            return

        raw_len = self.headers.get("Content-Length")
        try:
            content_len = int(raw_len) if raw_len is not None else 0
        except ValueError:
            self._send_json(400, {"ok": False, "error": "Invalid Content-Length"})
            return
        if content_len < 0 or content_len > MAX_SYNC_PAYLOAD_BYTES:
            self._send_json(413, {"ok": False, "error": "Sync payload exceeds 16 MB limit"})
            return

        try:
            body_bytes = self.rfile.read(content_len) if content_len > 0 else b""
            if len(body_bytes) > MAX_SYNC_PAYLOAD_BYTES:
                self._send_json(413, {"ok": False, "error": "Sync payload exceeds 16 MB limit"})
                return
            decoded = json.loads(body_bytes.decode("utf-8"))
        except Exception as exc:
            self._send_json(400, {"ok": False, "error": f"Invalid JSON: {exc}"[:240]})
            return

        try:
            normalized = normalize_sync_payload(decoded, default_platform="android")
        except ValueError as exc:
            self._send_json(400, {"ok": False, "error": str(exc)[:240]})
            return

        try:
            merged = owner._import_payload(normalized)
            self._send_json(200, {"ok": True, "merged": merged})
        except Exception as exc:
            self._send_json(500, {"ok": False, "error": str(exc)[:240]})


class LanSyncHost:
    """Ephemeral LAN sync host exposing ``MYPLYR_SYNC_V1`` with 6-digit PIN and SVG QR pairing."""

    def __init__(
        self,
        build_local_payload: Callable[[], dict],
        apply_remote_payload: Callable[[dict], dict],
        get_counts: Optional[Callable[[], dict]] = None,
        app_name: str = "MyPlyr Desktop",
        version: str = "7.21.0",
        ttl_seconds: float = DEFAULT_HOST_TTL_SEC,
        bind_host: str = "0.0.0.0",
        advertise_host: Optional[str] = None,
    ) -> None:
        self._build_local_payload = build_local_payload
        self._apply_remote_payload = apply_remote_payload
        self._get_counts = get_counts
        self.app_name = str(app_name or "MyPlyr Desktop")
        self.version = str(version or "7.21.0")
        self._ttl_seconds = max(5.0, float(ttl_seconds))
        self._bind_host = str(bind_host or "0.0.0.0")
        self._advertise_host = advertise_host

        self._lock = threading.RLock()
        self._lifecycle_lock = threading.Lock()
        self._server: Optional[_LanSyncHTTPServer] = None
        self._thread: Optional[threading.Thread] = None
        self._timer: Optional[threading.Timer] = None
        self._pin: str = ""
        self._url: str = ""
        self._pairing_uri: str = ""
        self._qr_svg: str = ""
        self._expires_at: float = 0.0

    def _verify_pin(self, provided_pin: str) -> bool:
        with self._lock:
            expected = self._pin
            active = self._server is not None and (time.monotonic() < self._expires_at)
        if not active or not expected or not provided_pin:
            return False
        return hmac.compare_digest(str(provided_pin), expected)

    def _export_payload(self) -> dict:
        raw = self._build_local_payload()
        if isinstance(raw, dict) and raw.get("format") == SYNC_FORMAT:
            return normalize_sync_payload(raw, default_platform="desktop")
        if isinstance(raw, dict):
            return build_sync_envelope(
                stremio=raw.get("stremio"),
                iptv=raw.get("iptv"),
                history=raw.get("history"),
                platform="desktop",
            )
        return build_sync_envelope(platform="desktop")

    def _import_payload(self, normalized_payload: dict) -> Dict[str, int]:
        res = self._apply_remote_payload(normalized_payload)
        return _normalize_merged_counts(res)

    def _collect_counts(self) -> Dict[str, int]:
        if self._get_counts is not None:
            try:
                return _normalize_merged_counts(self._get_counts())
            except Exception:
                pass
        return compute_sync_counts(self._export_payload())

    def _expire_if_same(self, expected_server: _LanSyncHTTPServer) -> None:
        with self._lifecycle_lock:
            with self._lock:
                if self._server is not expected_server:
                    return
            self._stop_locked()

    def _stop_locked(self) -> None:
        """Tear down active server/thread/timer. Caller MUST hold ``self._lifecycle_lock``."""
        with self._lock:
            server = self._server
            thread = self._thread
            timer = self._timer
            self._server = None
            self._thread = None
            self._timer = None
            self._pin = ""
            self._url = ""
            self._pairing_uri = ""
            self._qr_svg = ""
            self._expires_at = 0.0

        if timer is not None:
            try:
                timer.cancel()
            except Exception:
                pass
        if server is not None:
            try:
                server.shutdown()
            except Exception:
                pass
            try:
                server.server_close()
            except Exception:
                pass
        if thread is not None and thread.is_alive() and thread is not threading.current_thread():
            try:
                thread.join(timeout=2.0)
            except Exception:
                pass

    def start(self) -> Dict[str, Any]:
        """Start (or return active) ephemeral LAN sync host and generate PIN + SVG QR code."""
        with self._lifecycle_lock:
            with self._lock:
                if self._server is not None and time.monotonic() < self._expires_at:
                    rem = max(0, int(round(self._expires_at - time.monotonic())))
                    url = self._url
                    pin = self._pin
                    pairing_uri = self._pairing_uri
                    qr_svg = self._qr_svg
                else:
                    url = pin = pairing_uri = qr_svg = ""
                    rem = 0

            if not url:
                # Ensure any expired remnants are cleaned up before starting fresh
                self._stop_locked()

                server = _LanSyncHTTPServer((self._bind_host, 0), self)
                port = int(server.server_address[1])
                lan_ip = self._advertise_host or (
                    self._bind_host if self._bind_host not in ("0.0.0.0", "", "::") else detect_lan_ipv4()
                )
                pin = f"{secrets.randbelow(900000) + 100000:06d}"
                url = f"http://{lan_ip}:{port}"
                pairing_uri = f"{SYNC_URI_SCHEME}?url={url}&pin={pin}"
                qr_svg = generate_qr_svg(pairing_uri)
                expires_at = time.monotonic() + self._ttl_seconds
                rem = int(round(self._ttl_seconds))

                thread = threading.Thread(
                    target=server.serve_forever,
                    kwargs={"poll_interval": 0.25},
                    name=f"LanSyncHost-{port}",
                    daemon=True,
                )
                timer = threading.Timer(self._ttl_seconds, self._expire_if_same, args=(server,))
                timer.daemon = True
                timer.name = f"LanSyncExpire-{port}"

                with self._lock:
                    self._server = server
                    self._thread = thread
                    self._timer = timer
                    self._pin = pin
                    self._url = url
                    self._pairing_uri = pairing_uri
                    self._qr_svg = qr_svg
                    self._expires_at = expires_at

                thread.start()
                timer.start()

        return {
            "ok": True,
            "active": True,
            "url": url,
            "pin": pin,
            "pairingUri": pairing_uri,
            "qrSvg": qr_svg,
            "expiresIn": rem,
            "counts": self._collect_counts(),
        }

    def stop(self) -> Dict[str, Any]:
        """Stop the LAN sync server cleanly and release sockets/timers (idempotent)."""
        with self._lifecycle_lock:
            self._stop_locked()
        return {"ok": True, "active": False}

    def get_status(self) -> Dict[str, Any]:
        """Return current LAN sync host status, pairing details, and local counts."""
        with self._lock:
            active = self._server is not None and time.monotonic() < self._expires_at
            rem = max(0, int(round(self._expires_at - time.monotonic()))) if active else 0
            url = self._url if active else ""
            pin = self._pin if active else ""
            pairing_uri = self._pairing_uri if active else ""
            qr_svg = self._qr_svg if active else ""

        return {
            "ok": True,
            "active": active,
            "url": url,
            "pin": pin,
            "pairingUri": pairing_uri,
            "qrSvg": qr_svg,
            "expiresIn": rem,
            "counts": self._collect_counts(),
        }


# ---------------------------------------------------------------------------
# LanSyncClient (Pairing Parser + Proxy-Free LAN Probe / Pull / Push / Merge)
# ---------------------------------------------------------------------------

class LanSyncClient:
    """Client for connecting to another MyPlyr Desktop or Android ``MYPLYR_SYNC_V1`` host."""

    @staticmethod
    def parse_pairing_input(raw_url_or_uri: str, pin: str = "") -> PairingTarget:
        """Parse either ``myplyr-sync://v1?url=http://IP:PORT&pin=123456`` or ``IP:PORT`` + ``pin``."""
        raw_unstripped = str(raw_url_or_uri or "")
        pin_unstripped = str(pin or "")
        if _CTRL_RE.search(raw_unstripped) or _CTRL_RE.search(pin_unstripped):
            raise ValueError("بيانات الاقتران تحتوي أحرفاً غير صالحة")
        raw = raw_unstripped.strip()
        fallback_pin = pin_unstripped.strip()
        if not raw:
            raise ValueError("يرجى إدخال رابط الاقتران أو عنوان IP:PORT")

        target_url = ""
        resolved_pin = fallback_pin

        if raw.lower().startswith("myplyr-sync://"):
            parsed_uri = urllib.parse.urlsplit(raw)
            qs = urllib.parse.parse_qs(parsed_uri.query, keep_blank_values=False)
            uri_url = (qs.get("url") or [""])[0].strip()
            uri_pin = (qs.get("pin") or [""])[0].strip()
            target_url = uri_url
            if uri_pin:
                resolved_pin = uri_pin
        else:
            target_url = raw

        if not target_url:
            raise ValueError("رابط الاقتران لا يحتوي عنوان الجهاز الهدف")

        if "://" not in target_url:
            head = target_url.split("/", 1)[0]
            if ":" in head and not re.match(r"^(?:[A-Za-z0-9.\-]+|\[[0-9a-fA-F:]+\]):\d+$", head):
                raise ValueError("عنوان الجهاز الهدف غير صالح؛ استخدم http://IP:PORT أو IP:PORT")
            target_url = "http://" + target_url

        parsed = urllib.parse.urlsplit(target_url)
        scheme = parsed.scheme.lower()
        if scheme not in ("http", "https") or not parsed.hostname:
            raise ValueError("عنوان الجهاز الهدف غير صالح؛ استخدم http://IP:PORT أو IP:PORT")
        try:
            _ = parsed.port
        except ValueError:
            raise ValueError("رقم المنفذ في عنوان الجهاز غير صالح") from None

        base_path = (parsed.path or "").rstrip("/")
        if base_path.lower().endswith("/sync/v1/info"):
            base_path = base_path[:-len("/sync/v1/info")]
        elif base_path.lower().endswith("/sync/v1/export"):
            base_path = base_path[:-len("/sync/v1/export")]
        elif base_path.lower().endswith("/sync/v1/import"):
            base_path = base_path[:-len("/sync/v1/import")]
        base_url = urllib.parse.urlunsplit((scheme, parsed.netloc, base_path.rstrip("/"), "", ""))

        if not _PIN_RE.match(resolved_pin):
            raise ValueError("رمز PIN يجب أن يتكون من 6 أرقام")

        return PairingTarget(base_url=base_url, pin=resolved_pin)

    @staticmethod
    def _request_json(
        method: str,
        url: str,
        pin: str,
        payload: Optional[dict] = None,
        timeout: float = 12.0,
    ) -> dict:
        clean_pin = str(pin or "").strip()
        if not clean_pin or _CTRL_RE.search(clean_pin):
            raise ValueError("رمز PIN غير صالح")

        data_bytes: Optional[bytes] = None
        headers = {
            "User-Agent": _USER_AGENT,
            "Accept": "application/json",
            SYNC_PIN_HEADER: clean_pin,
        }
        if payload is not None:
            data_bytes = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            if len(data_bytes) > MAX_SYNC_PAYLOAD_BYTES:
                raise ValueError("حجم بيانات المزامنة يتجاوز الحد المسموح (16 MB)")
            headers["Content-Type"] = "application/json; charset=utf-8"

        req = urllib.request.Request(url, data=data_bytes, headers=headers, method=method)
        # Bypass system HTTP proxies for local LAN peer-to-peer communication
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        try:
            with opener.open(req, timeout=max(1.0, float(timeout))) as resp:
                raw = resp.read(MAX_SYNC_PAYLOAD_BYTES + 1)
                if len(raw) > MAX_SYNC_PAYLOAD_BYTES:
                    raise ValueError("استجابة المزامنة تتجاوز الحد المسموح (16 MB)")
                parsed = json.loads(raw.decode("utf-8", "replace"))
                if not isinstance(parsed, dict):
                    raise ValueError("استجابة غير متوقعة من الجهاز الآخر")
                return parsed
        except urllib.error.HTTPError as exc:
            code = getattr(exc, "code", 0)
            if code == 401:
                raise PermissionError("رمز PIN غير صحيح (401)") from None
            try:
                err_body = exc.read(4096).decode("utf-8", "replace")
                err_json = json.loads(err_body)
                msg = err_json.get("error") if isinstance(err_json, dict) else ""
            except Exception:
                msg = ""
            raise RuntimeError(msg or f"فشل الاتصال بالجهاز الآخر (HTTP {code})") from None
        except urllib.error.URLError as exc:
            raise ConnectionError(f"تعذّر الاتصال بالجهاز الآخر على الشبكة المحلية: {exc.reason}") from None

    @classmethod
    def probe_peer(cls, base_url: str, pin: str, timeout: float = 6.0) -> dict:
        """Query ``GET /sync/v1/info`` on the peer to verify connectivity and PIN."""
        target = cls.parse_pairing_input(base_url, pin)
        res = cls._request_json("GET", f"{target.base_url}/sync/v1/info", target.pin, timeout=timeout)
        if not res.get("ok"):
            raise RuntimeError(str(res.get("error") or "فشل التحقق من الجهاز الآخر"))
        return res

    @classmethod
    def pull_from_peer(cls, base_url: str, pin: str, timeout: float = 15.0) -> dict:
        """Fetch and validate ``MYPLYR_SYNC_V1`` payload from ``GET /sync/v1/export``."""
        target = cls.parse_pairing_input(base_url, pin)
        res = cls._request_json("GET", f"{target.base_url}/sync/v1/export", target.pin, timeout=timeout)
        return normalize_sync_payload(res, default_platform="android")

    @classmethod
    def push_to_peer(cls, base_url: str, pin: str, payload: dict, timeout: float = 15.0) -> dict:
        """Send normalized ``MYPLYR_SYNC_V1`` payload to ``POST /sync/v1/import``."""
        target = cls.parse_pairing_input(base_url, pin)
        envelope = (
            normalize_sync_payload(payload, default_platform="desktop")
            if isinstance(payload, dict) and payload.get("format") == SYNC_FORMAT
            else build_sync_envelope(
                stremio=payload.get("stremio") if isinstance(payload, dict) else None,
                iptv=payload.get("iptv") if isinstance(payload, dict) else None,
                history=payload.get("history") if isinstance(payload, dict) else None,
                platform="desktop",
            )
        )
        res = cls._request_json(
            "POST",
            f"{target.base_url}/sync/v1/import",
            target.pin,
            payload=envelope,
            timeout=timeout,
        )
        if not res.get("ok"):
            raise RuntimeError(str(res.get("error") or "فشل إرسال البيانات للجهاز الآخر"))
        res["merged"] = _normalize_merged_counts(res.get("merged"))
        return res

    @classmethod
    def sync_bidirectional(
        cls,
        base_url: str,
        pin: str,
        local_payload: dict,
        apply_remote_cb: Optional[Callable[[dict], dict]] = None,
        timeout: float = 15.0,
    ) -> dict:
        """Perform full bidirectional LAN sync (Probe + Pull -> Apply locally + Push local to peer)."""
        target = cls.parse_pairing_input(base_url, pin)
        peer_info = cls.probe_peer(target.base_url, target.pin, timeout=min(timeout, 6.0))
        remote_payload = cls.pull_from_peer(target.base_url, target.pin, timeout=timeout)
        if apply_remote_cb is not None:
            local_merged = _normalize_merged_counts(apply_remote_cb(remote_payload))
        else:
            local_merged = compute_sync_counts(remote_payload)
        push_res = cls.push_to_peer(target.base_url, target.pin, local_payload, timeout=timeout)
        return {
            "ok": True,
            "peerInfo": peer_info,
            "remotePayload": remote_payload,
            "localMerged": local_merged,
            "remoteMerged": push_res.get("merged", {}),
        }
