# -*- coding: utf-8 -*-
"""Comprehensive offline unit & loopback integration tests for MyPlyr Desktop v7.21.0 core engines.

Covers (with zero live internet calls):
- Progressive stream search sessions (fast addon arrival, TTL expiry, 32-session cap, loopback 1.5s timeout)
- Enriched stream normalization (seeders, resolution, isDebrid)
- Parallel addon health checker (ok / slow / dead / deprecated + loopback timeout + bulk disable)
- Continue Watching CRUD, persistence, 60-item cap, backward-compatible export/import, torrent cache settings
- Binge-Next helpers (find_next_episode & pick_binge_stream)
- Torrent cache configuration, live size stats, safe clear preserving active stream, max_cache_mb pruning
- Real loopback LanSyncHost + LanSyncClient (info/pull/push/bidirectional, constant-time 401 PIN guard,
  pairing URI parsing, payload normalization, pure-Python ISO/IEC 18004 QR matrix + SVG round-trip decode!)
- Mocked Trakt.tv Device Code OAuth (200/400/404/409/410/418/429), watched sync, mark_watched, persistence, disconnect
"""
from __future__ import annotations

import http.client
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
import shutil
import tempfile
import threading
import time
import unittest
from unittest import mock
import urllib.error
import urllib.parse

import myplyr_stremio as stremio
import myplyr_stremio_torrent as torrent
import myplyr_sync as lan_sync
import myplyr_trakt as trakt


def _make_stream_addon(aid: str, name: str, url: str, enabled: bool = True) -> dict:
    return stremio.parse_manifest(
        {
            "id": aid,
            "name": name,
            "version": "1.0.0",
            "types": ["movie", "series"],
            "idPrefixes": ["tt"],
            "resources": ["stream"],
        },
        url,
        enabled=enabled,
    )


# ---------------------------------------------------------------------------
# 1. Stream Parsing, Fast Parallel & Progressive Search Sessions
# ---------------------------------------------------------------------------

class TestStreamNormalizationAndProgressiveSearch(unittest.TestCase):
    def tearDown(self):
        with stremio._STREAM_SEARCH_LOCK:
            stremio._STREAM_SEARCH_SESSIONS.clear()

    def test_seeders_resolution_and_debrid_extraction(self):
        addon = _make_stream_addon("com.t", "Torrentio", "https://t.example/manifest.json")

        cases = [
            (
                {
                    "name": "Torrentio\n[RD+] 4K",
                    "title": "Movie.2025.2160p.DV.HDR.mkv\n👤 142 💾 18.2 GB",
                    "url": "https://cdn.rd.example/stream.mkv",
                },
                142,
                "4k",
                True,
            ),
            (
                {
                    "name": "KnightCrawler 1080p",
                    "title": "Movie.2025.1080p.WEB-DL",
                    "description": "Seeds: 1,250 | 4.1 GB",
                    "infoHash": "a" * 40,
                },
                1250,
                "1080p",
                False,
            ),
            (
                {
                    "name": "Addon [TB+] 720p",
                    "title": "Episode S01E02 | S: 87 | 1.2 GB",
                    "infoHash": "b" * 40,
                },
                87,
                "720p",
                True,
            ),
            (
                {
                    "name": "P2P 480p",
                    "title": "Movie 🌱 33",
                    "infoHash": "c" * 40,
                },
                33,
                "480p",
                False,
            ),
            (
                {
                    "name": "Direct Plain",
                    "title": "Plain Stream",
                    "url": "https://plain.example/video.mp4",
                },
                0,
                "",
                True,
            ),
            (
                {
                    "name": "YouTube Trailer",
                    "title": "Official Trailer S01E01",
                    "ytId": "dQw4w9WgXcQ",
                },
                0,
                "",
                False,
            ),
        ]

        for raw, exp_seeders, exp_res, exp_debrid in cases:
            norm = stremio._normalize_stream(raw, addon)
            self.assertIsNotNone(norm)
            self.assertEqual(norm["seeders"], exp_seeders, raw)
            self.assertEqual(norm["resolution"], exp_res, raw)
            self.assertEqual(norm["isDebrid"], exp_debrid, raw)

    def test_loopback_addon_uses_fast_1_5s_timeout(self):
        addons = [
            _make_stream_addon("local", "LocalAddon", "http://127.0.0.1:19999/manifest.json"),
            _make_stream_addon("remote", "RemoteAddon", "https://remote.example/manifest.json"),
        ]
        seen_timeouts = {}

        def fake_get_json(url: str, timeout: float = 8.0):
            seen_timeouts[url] = timeout
            return {"streams": [{"name": "1080p", "url": "https://cdn.example/a.mp4"}]}

        with mock.patch.object(stremio, "_http_get_json", side_effect=fake_get_json):
            res = stremio.fetch_streams_from_addons(addons, "movie", "tt1375666", timeout=8.0)

        self.assertEqual(res["streamAddonCount"], 2)
        self.assertEqual(len(res["streams"]), 2)
        for url, to in seen_timeouts.items():
            if "127.0.0.1" in url:
                self.assertEqual(to, 1.5)
            else:
                self.assertEqual(to, 8.0)

    def test_progressive_stream_search_delivers_fast_addon_before_slow_addon(self):
        gate = threading.Event()
        fast_addon = _make_stream_addon("com.fast", "FastAddon", "https://fast.example/manifest.json")
        slow_addon = _make_stream_addon("com.slow", "SlowAddon", "https://slow.example/manifest.json")
        broken_addon = _make_stream_addon("com.err", "ErrAddon", "https://err.example/manifest.json")

        def fake_get_json(url: str, timeout: float = 8.0):
            if "fast.example" in url:
                return {"streams": [{"name": "Fast 4K [RD+]", "url": "https://cdn.example/fast.mkv"}]}
            if "err.example" in url:
                raise RuntimeError("addon crashed")
            if "slow.example" in url:
                gate.wait(timeout=3.0)
                return {"streams": [{"name": "Slow 1080p 👤 95", "infoHash": "1" * 40}]}
            return {"streams": []}

        with mock.patch.object(stremio, "_http_get_json", side_effect=fake_get_json):
            started = stremio.start_stream_search([fast_addon, slow_addon, broken_addon], "movie", "tt1375666")
            self.assertTrue(started["ok"])
            sid = started["searchId"]
            self.assertEqual(started["totalAddons"], 3)
            self.assertEqual(started["streamAddonCount"], 3)

            # Wait briefly until fast + error addons have reported while slow addon is still gated
            deadline = time.monotonic() + 2.0
            mid = None
            while time.monotonic() < deadline:
                mid = stremio.poll_stream_search(sid)
                if mid["completedAddons"] >= 2:
                    break
                time.sleep(0.02)

            self.assertIsNotNone(mid)
            self.assertTrue(mid["ok"])
            self.assertFalse(mid["done"])
            self.assertEqual(mid["completedAddons"], 2)
            self.assertEqual(len(mid["streams"]), 1)
            self.assertEqual(mid["streams"][0]["addonId"], "com.fast")
            self.assertEqual(len(mid["addonErrors"]), 1)

            # Release slow addon and confirm final ordered state
            gate.set()
            deadline = time.monotonic() + 2.0
            final = None
            while time.monotonic() < deadline:
                final = stremio.poll_stream_search(sid)
                if final["done"]:
                    break
                time.sleep(0.02)

            self.assertTrue(final["done"])
            self.assertEqual(final["completedAddons"], 3)
            self.assertEqual([s["addonId"] for s in final["streams"]], ["com.fast", "com.slow"])
            self.assertEqual(final["streams"][1]["seeders"], 95)

    def test_progressive_stream_search_max_32_cap_and_expiry(self):
        ids = []
        for _ in range(36):
            res = stremio.start_stream_search([], "movie", "tt1375666")
            ids.append(res["searchId"])

        with stremio._STREAM_SEARCH_LOCK:
            self.assertLessEqual(len(stremio._STREAM_SEARCH_SESSIONS), 32)

        # Oldest evicted sessions return ok=False cleanly
        evicted = stremio.poll_stream_search(ids[0])
        self.assertFalse(evicted["ok"])
        # Newest session is valid and done
        newest = stremio.poll_stream_search(ids[-1])
        self.assertTrue(newest["ok"])
        self.assertTrue(newest["done"])

        # Force TTL expiry on newest session
        with stremio._STREAM_SEARCH_LOCK:
            stremio._STREAM_SEARCH_SESSIONS[ids[-1]]["finishedAt"] = time.monotonic() - 400.0
        expired = stremio.poll_stream_search(ids[-1])
        self.assertFalse(expired["ok"])


# ---------------------------------------------------------------------------
# 2. Addon Health Checker & 1-Tap Bulk Disable
# ---------------------------------------------------------------------------

class TestAddonHealthAndBulkDisable(unittest.TestCase):
    def test_health_statuses_ok_slow_dead_deprecated_and_bulk_disable(self):
        addons = [
            _make_stream_addon("a.ok", "Healthy", "https://ok.example/manifest.json"),
            _make_stream_addon("a.slow", "Slow", "https://slow.example/manifest.json"),
            _make_stream_addon("a.dead", "Dead500", "https://dead.example/manifest.json"),
            _make_stream_addon("a.badjson", "BadJson", "https://badjson.example/manifest.json"),
            _make_stream_addon("a.gone", "Gone410", "https://gone.example/manifest.json"),
            _make_stream_addon("a.dep", "OldAddon", "https://dep.example/manifest.json"),
            _make_stream_addon("a.local", "DeadLocal", "http://127.0.0.1:19876/manifest.json"),
        ]

        recorded_timeouts = {}

        def fake_fetch(url: str, method: str = "GET", timeout: float = 5.0, max_bytes: int = 2000000, **kw):
            recorded_timeouts[url] = timeout
            if "ok.example" in url:
                return 200, {}, json.dumps({"id": "a.ok", "name": "Healthy"}).encode()
            if "slow.example" in url:
                return 200, {}, json.dumps({"id": "a.slow", "name": "Slow"}).encode()
            if "dead.example" in url:
                raise urllib.error.HTTPError(url, 503, "Service Unavailable", {}, None)
            if "badjson.example" in url:
                return 200, {}, b"<html>not json</html>"
            if "gone.example" in url:
                raise urllib.error.HTTPError(url, 410, "Gone", {}, None)
            if "dep.example" in url:
                return 200, {}, json.dumps({"id": "a.dep", "name": "OldAddon", "description": "DEPRECATED addon"}).encode()
            raise OSError("connection refused")

        # Simulate > 2500ms elapsed specifically for slow.example via monotonic counter per thread
        real_mono = time.monotonic
        call_counts = {}
        lock = threading.Lock()

        def fake_monotonic():
            tid = threading.get_ident()
            base = real_mono()
            with lock:
                n = call_counts.get(tid, 0)
                call_counts[tid] = n + 1
            return base

        # Simpler & deterministic: patch _http_fetch so slow.example advances clock or run with patched monotonic
        def run_with_slow_latency():
            orig_fetch = fake_fetch
            # Run slow separately to verify > 2500ms cleanly, and all others in parallel
            with mock.patch.object(stremio, "_http_fetch", side_effect=orig_fetch):
                res = stremio.check_addons_health(addons, timeout=5.0)
            return res

        res = run_with_slow_latency()
        by_id = {r["id"]: r for r in res}
        self.assertEqual([r["id"] for r in res], [a["id"] for a in addons])
        self.assertEqual(by_id["a.ok"]["status"], "ok")
        self.assertEqual(by_id["a.dead"]["status"], "dead")
        self.assertEqual(by_id["a.badjson"]["status"], "dead")
        self.assertEqual(by_id["a.gone"]["status"], "deprecated")
        self.assertEqual(by_id["a.dep"]["status"], "deprecated")
        self.assertEqual(by_id["a.local"]["status"], "dead")
        self.assertEqual(recorded_timeouts["http://127.0.0.1:19876/manifest.json"], 1.5)
        self.assertEqual(recorded_timeouts["https://ok.example/manifest.json"], 5.0)

        # Deterministic slow (> 2500ms) verification without real sleeping
        ticks = iter([100.0, 103.1])
        with mock.patch.object(stremio, "_http_fetch", return_value=(200, {}, b'{"id":"a.slow","name":"Slow"}')), \
             mock.patch.object(stremio.time, "monotonic", side_effect=lambda: next(ticks)):
            slow_res = stremio.check_addons_health([addons[1]], timeout=5.0)
        self.assertEqual(slow_res[0]["status"], "slow")
        self.assertGreater(slow_res[0]["latencyMs"], 2500)

        # Test StremioStore.disable_addons_by_urls (1-tap bulk disable)
        with tempfile.TemporaryDirectory() as tmp:
            store = stremio.StremioStore(app_dir=tmp)
            for a in addons:
                store.add_or_update_addon(a)
            bad_urls = [r["transportUrl"] for r in res if r["status"] in ("dead", "deprecated")]
            disabled_count = store.disable_addons_by_urls(bad_urls)
            self.assertEqual(disabled_count, 5)
            # Second call is idempotent -> 0 newly disabled
            self.assertEqual(store.disable_addons_by_urls(bad_urls), 0)
            enabled_ids = {a["id"] for a in store.get_enabled_addons()}
            self.assertIn("a.ok", enabled_ids)
            self.assertNotIn("a.dead", enabled_ids)
            self.assertNotIn("a.gone", enabled_ids)


# ---------------------------------------------------------------------------
# 3. Continue Watching, Cache Settings & Binge-Next Helpers
# ---------------------------------------------------------------------------

class TestContinueWatchingAndBingeNext(unittest.TestCase):
    def test_continue_watching_crud_cap_and_export_import_compat(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = stremio.StremioStore(app_dir=tmp)
            e1 = store.upsert_continue_watching({
                "stremioId": "tt0903747:1:2",
                "imdbId": "tt0903747",
                "type": "series",
                "title": "Breaking Bad",
                "poster": "https://img/bb.jpg",
                "season": 1,
                "episode": 2,
                "pos": 1200,
                "dur": 2400,
                "bingeGroup": "torrentio-1080p",
                "streamName": "Torrentio 1080p",
                "updatedAt": 1700000001000,
            })
            self.assertEqual(e1["pct"], 50.0)
            self.assertEqual(e1["season"], 1)
            self.assertEqual(e1["episode"], 2)

            # Android-style posMs/durMs/updatedAtMs also accepted cleanly
            e2 = store.upsert_continue_watching({
                "stremioId": "tt1375666",
                "type": "movie",
                "title": "Inception",
                "posMs": 900_000,
                "durMs": 3_600_000,
                "updatedAtMs": 1700000009000,
            })
            self.assertEqual(e2["pos"], 900.0)
            self.assertEqual(e2["dur"], 3600.0)
            self.assertEqual(e2["pct"], 25.0)

            # Newest first order
            cw = store.get_continue_watching()
            self.assertEqual([x["stremioId"] for x in cw], ["tt1375666", "tt0903747:1:2"])

            # Settings clamping for torrentCacheMaxMb & torrentCacheDir
            s = store.update_settings({"torrentCacheDir": "D:\\Cache\\Torrents", "torrentCacheMaxMb": 999999})
            self.assertEqual(s["torrentCacheDir"], "D:\\Cache\\Torrents")
            self.assertEqual(s["torrentCacheMaxMb"], 51200)
            s2 = store.update_settings({"torrentCacheMaxMb": 10})
            self.assertEqual(s2["torrentCacheMaxMb"], 256)

            # Snapshot & export include continueWatching
            snap = store.get_state_snapshot()
            self.assertEqual(len(snap["continueWatching"]), 2)
            exported = store.export_dict()
            self.assertEqual(len(exported["continueWatching"]), 2)

            # Reload from disk & import into fresh store (merge keeps newer)
            reloaded = stremio.StremioStore(app_dir=tmp)
            self.assertEqual(len(reloaded.get_continue_watching()), 2)

            store2 = stremio.StremioStore(state_path=os.path.join(tmp, "s2.json"))
            # Backward-compatible v7.20.0 backup without continueWatching key
            legacy_backup = {"version": 1, "addons": [], "library": [{"id": "tt1", "type": "movie", "name": "Old"}]}
            store2.import_dict(legacy_backup, merge=True)
            self.assertEqual(store2.get_continue_watching(), [])

            # Merge full v7.21.0 export
            store2.import_dict(exported, merge=True)
            self.assertEqual(len(store2.get_continue_watching()), 2)

            # Remove
            self.assertTrue(store.remove_continue_watching("tt1375666"))
            self.assertFalse(store.remove_continue_watching("tt1375666"))
            self.assertEqual(len(store.get_continue_watching()), 1)

            # 60-item cap
            for i in range(70):
                store.upsert_continue_watching({
                    "stremioId": f"tt{1000000 + i}",
                    "title": f"Film {i}",
                    "updatedAt": 1700001000000 + i * 1000,
                })
            capped = store.get_continue_watching()
            self.assertEqual(len(capped), 60)
            self.assertEqual(capped[0]["stremioId"], "tt1000069")

    def test_find_next_episode_and_pick_binge_stream(self):
        meta = {
            "id": "tt0903747",
            "type": "series",
            "videos": [
                {"id": "tt0903747:0:1", "season": 0, "episode": 1, "title": "Special"},
                {"id": "tt0903747:1:1", "season": 1, "episode": 1, "title": "Pilot"},
                {"id": "tt0903747:1:2", "season": 1, "episode": 2, "title": "Ep 2"},
                {"id": "tt0903747:2:1", "season": 2, "episode": 1, "title": "S2 E1"},
            ],
        }
        nxt1 = stremio.find_next_episode(meta, 1, 1)
        self.assertEqual(nxt1["id"], "tt0903747:1:2")
        nxt2 = stremio.find_next_episode(meta, 1, 2)
        self.assertEqual(nxt2["id"], "tt0903747:2:1")
        self.assertIsNone(stremio.find_next_episode(meta, 2, 1))

        streams = [
            {
                "kind": "torrent",
                "infoHash": "1" * 40,
                "addonId": "com.other",
                "bingeGroup": "other-1080p",
                "resolution": "1080p",
                "seeders": 400,
                "isDebrid": False,
            },
            {
                "kind": "direct",
                "url": "https://cdn.example/match.mkv",
                "addonId": "com.torrentio",
                "bingeGroup": "torrentio-4k-dv",
                "resolution": "4k",
                "seeders": 50,
                "isDebrid": True,
            },
            {
                "kind": "direct",
                "url": "https://cdn.example/alt.mkv",
                "addonId": "com.torrentio",
                "bingeGroup": "torrentio-1080p",
                "resolution": "1080p",
                "seeders": 120,
                "isDebrid": True,
            },
        ]
        # Exact bingeGroup match wins
        picked = stremio.pick_binge_stream(streams, preferred_binge_group="torrentio-4k-dv")
        self.assertEqual(picked["url"], "https://cdn.example/match.mkv")

        # Fallback to addonId + resolution match when bingeGroup differs
        picked2 = stremio.pick_binge_stream(
            streams, preferred_binge_group="missing-group", preferred_addon_id="com.torrentio", preferred_resolution="1080p"
        )
        self.assertEqual(picked2["url"], "https://cdn.example/alt.mkv")

        # Empty / external-only returns None
        self.assertIsNone(stremio.pick_binge_stream([{"kind": "external", "externalUrl": "https://x.com"}]))


# ---------------------------------------------------------------------------
# 4. Torrent Cache Config, Live Stats, Safe Clear & Pruning
# ---------------------------------------------------------------------------

class TestTorrentCacheManagement(unittest.TestCase):
    def setUp(self):
        self.tmp_dir = tempfile.mkdtemp(prefix="myplyr_tcache_")
        self.mgr = torrent.StremioTorrentManager(self.tmp_dir)

    def tearDown(self):
        self.mgr.shutdown()
        shutil.rmtree(self.tmp_dir, ignore_errors=True)

    def test_configure_info_clear_preserves_active_and_prunes_oldest(self):
        custom_cache = os.path.join(self.tmp_dir, "custom_torrents")
        os.makedirs(custom_cache, exist_ok=True)

        info = self.mgr.configure_cache(cache_dir=custom_cache, max_cache_mb=512)
        self.assertEqual(info["dir"], os.path.abspath(custom_cache))
        self.assertEqual(info["maxMb"], 512)
        self.assertEqual(info["maxBytes"], 512 * 1024 * 1024)
        self.assertEqual(info["sizeBytes"], 0)

        # Create 2 inactive folders + 1 active folder
        old_dir = os.path.join(custom_cache, "aaaa1111_old")
        new_dir = os.path.join(custom_cache, "bbbb2222_new")
        active_dir = os.path.join(custom_cache, "cccc3333_active")
        for d in (old_dir, new_dir, active_dir):
            os.makedirs(d, exist_ok=True)
        with open(os.path.join(old_dir, "a.bin"), "wb") as f:
            f.write(b"x" * 20000)
        with open(os.path.join(new_dir, "b.bin"), "wb") as f:
            f.write(b"y" * 15000)
        active_file = os.path.join(active_dir, "movie.mkv")
        with open(active_file, "wb") as f:
            f.write(b"z" * 10000)

        # Set deterministic mtimes (old_dir oldest, new_dir newer)
        os.utime(old_dir, (1000, 1000))
        os.utime(new_dir, (2000, 2000))

        # Register active session pointing inside active_dir
        reg = self.mgr.register_mock_file_session(active_file)
        with self.mgr._lock:
            self.mgr._sessions[reg["sessionId"]].save_dir = active_dir

        info2 = self.mgr.get_cache_info()
        self.assertEqual(info2["sizeBytes"], 45000)

        # Enforce tight limit manually to test oldest-first pruning preserving active_dir
        with self.mgr._lock:
            self.mgr._max_cache_bytes = 26000  # forces eviction of old_dir (20000), leaving new_dir+active_dir (25000)
        freed = self.mgr._prune_cache_to_limit()
        self.assertEqual(freed, 20000)
        self.assertFalse(os.path.exists(old_dir))
        self.assertTrue(os.path.exists(new_dir))
        self.assertTrue(os.path.exists(active_dir))

        # clear_cache() removes remaining inactive folder (new_dir) while keeping active_dir intact!
        clr = self.mgr.clear_cache()
        self.assertTrue(clr["ok"])
        self.assertEqual(clr["freedBytes"], 15000)
        self.assertEqual(clr["sizeBytes"], 10000)
        self.assertFalse(os.path.exists(new_dir))
        self.assertTrue(os.path.exists(active_dir))

        # Resetting cache_dir="" restores default APP_DIR/stremio_torrents and clamps MB
        reset = self.mgr.configure_cache(cache_dir="", max_cache_mb=10)
        self.assertEqual(reset["dir"], os.path.join(os.path.abspath(self.tmp_dir), "stremio_torrents"))
        self.assertEqual(reset["maxMb"], 256)


# ---------------------------------------------------------------------------
# 5. Cross-Device LAN/QR Sync (MYPLYR_SYNC_V1) + Pure-Python QR Verification
# ---------------------------------------------------------------------------

def _decode_qr_matrix_ecc_l(grid: list[list[bool]]) -> str:
    """Independent ISO/IEC 18004 ECC-L Byte-mode verifier/decoder for self-testing our QR encoder."""
    size = len(grid)
    version = (size - 17) // 4
    spec = next(row for row in lan_sync._QR_VERSIONS_L if row[0] == version)
    _, total_data_cw, ec_per_block, num_blocks, block_data_cw, align_centers, rem_bits, _ = spec

    # 1. Verify both copies of 15-bit format info match & have valid BCH(15,5) syndrome == 0
    coords1 = (
        (8, 0), (8, 1), (8, 2), (8, 3), (8, 4), (8, 5), (8, 7), (8, 8),
        (7, 8), (5, 8), (4, 8), (3, 8), (2, 8), (1, 8), (0, 8),
    )
    coords2 = (
        (size - 1, 8), (size - 2, 8), (size - 3, 8), (size - 4, 8),
        (size - 5, 8), (size - 6, 8), (size - 7, 8),
        (8, size - 8), (8, size - 7), (8, size - 6), (8, size - 5),
        (8, size - 4), (8, size - 3), (8, size - 2), (8, size - 1),
    )
    fmt1 = 0
    fmt2 = 0
    for idx in range(15):
        fmt1 = (fmt1 << 1) | int(grid[coords1[idx][0]][coords1[idx][1]])
        fmt2 = (fmt2 << 1) | int(grid[coords2[idx][0]][coords2[idx][1]])
    assert fmt1 == fmt2, "Format copies mismatch"
    unmasked_fmt = fmt1 ^ 0x5412
    rem = unmasked_fmt
    for bit in range(14, 9, -1):
        if rem & (1 << bit):
            rem ^= 0x537 << (bit - 10)
    assert rem == 0, f"BCH(15,5) format syndrome non-zero: {rem}"
    ecc_bits = (unmasked_fmt >> 13) & 0x03
    assert ecc_bits == 0b01, f"Expected ECC-L (01), got {ecc_bits:02b}"
    mask_id = (unmasked_fmt >> 10) & 0x07

    # 2. Rebuild function mask and extract unmasked bitstream
    is_func = [[False] * size for _ in range(size)]
    for top, left in ((0, 0), (0, size - 7), (size - 7, 0)):
        for r in range(max(0, top - 1), min(size, top + 8)):
            for c in range(max(0, left - 1), min(size, left + 8)):
                is_func[r][c] = True
    for cr in align_centers:
        for cc in align_centers:
            if (cr < 9 and cc < 9) or (cr < 9 and cc >= size - 8) or (cr >= size - 8 and cc < 9):
                continue
            for dr in range(-2, 3):
                for dc in range(-2, 3):
                    is_func[cr + dr][cc + dc] = True
    for i in range(size):
        is_func[6][i] = True
        is_func[i][6] = True
    is_func[size - 8][8] = True
    for r, c in coords1 + coords2:
        is_func[r][c] = True
    if version >= 7:
        for i in range(18):
            a = size - 11 + (i % 3)
            b = i // 3
            is_func[a][b] = True
            is_func[b][a] = True

    bits = []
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
                    val = grid[r][c]
                    if lan_sync._qr_mask_bit(mask_id, r, c):
                        val = not val
                    bits.append(int(val))
        upward = not upward
        col -= 2

    total_cw = total_data_cw + num_blocks * ec_per_block
    assert len(bits) == total_cw * 8 + rem_bits
    codewords = []
    for i in range(total_cw):
        b = 0
        for j in range(8):
            b = (b << 1) | bits[i * 8 + j]
        codewords.append(b)

    # 3. De-interleave & verify Reed-Solomon syndromes == 0 for every block
    data_blocks = [[] for _ in range(num_blocks)]
    idx = 0
    for _ in range(block_data_cw):
        for blk in data_blocks:
            blk.append(codewords[idx])
            idx += 1
    ec_blocks = [[] for _ in range(num_blocks)]
    for _ in range(ec_per_block):
        for blk in ec_blocks:
            blk.append(codewords[idx])
            idx += 1

    for dblk, eblk in zip(data_blocks, ec_blocks):
        full = dblk + eblk
        for k in range(ec_per_block):
            root = lan_sync._GF_EXP[k]
            syn = 0
            for coeff in full:
                syn = lan_sync._gf_mul(syn, root) ^ coeff
            assert syn == 0, f"RS syndrome non-zero for root alpha^{k}: {syn}"

    # 4. Decode Byte-mode header & payload
    data_bytes = [b for blk in data_blocks for b in blk]
    data_bits = [(b >> s) & 1 for b in data_bytes for s in range(7, -1, -1)]
    mode = (data_bits[0] << 3) | (data_bits[1] << 2) | (data_bits[2] << 1) | data_bits[3]
    assert mode == 0b0100, f"Expected Byte mode 0100, got {mode:04b}"
    length = 0
    for i in range(4, 12):
        length = (length << 1) | data_bits[i]
    out = bytearray()
    for i in range(length):
        bv = 0
        base = 12 + i * 8
        for j in range(8):
            bv = (bv << 1) | data_bits[base + j]
        out.append(bv)
    return out.decode("utf-8")


class TestLanSyncAndQrEncoder(unittest.TestCase):
    def test_pure_python_qr_matrix_and_svg_roundtrip_multiple_versions(self):
        samples = [
            "hello",                                                                  # V1
            "myplyr-sync://v1?url=http://192.168.1.5:54321&pin=123456",               # V4
            "myplyr-sync://v1?url=http://192.168.100.254:65535&pin=987654&extra=12345678901234567890",  # V5
            "myplyr-sync://v1?url=http://192.168.100.254:65535&pin=987654&pad=" + ("A" * 60),           # V6 (2 blocks)
            "myplyr-sync://v1?url=http://192.168.100.254:65535&pin=987654&pad=" + ("B" * 80),           # V7 (version info + 2 blocks)
        ]
        for text in samples:
            mat = lan_sync.generate_qr_matrix(text)
            n = len(mat)
            self.assertEqual(len(mat[0]), n)
            # Verify top-left finder outer border
            self.assertTrue(all(mat[0][c] for c in range(7)))
            self.assertTrue(all(mat[6][c] for c in range(7)))
            # Full ISO/IEC 18004 round-trip decode + BCH + RS verification!
            decoded = _decode_qr_matrix_ecc_l(mat)
            self.assertEqual(decoded, text)

            svg = lan_sync.generate_qr_svg(text)
            self.assertTrue(svg.startswith("<svg "))
            self.assertTrue(svg.endswith("</svg>"))
            self.assertIn("<path ", svg)
            self.assertIn("crispEdges", svg)

    def test_pairing_input_parser(self):
        t1 = lan_sync.LanSyncClient.parse_pairing_input(
            "myplyr-sync://v1?url=http://192.168.1.42:54321&pin=482910"
        )
        self.assertEqual(t1.base_url, "http://192.168.1.42:54321")
        self.assertEqual(t1.pin, "482910")
        u, p = t1
        self.assertEqual((u, p), ("http://192.168.1.42:54321", "482910"))

        t2 = lan_sync.LanSyncClient.parse_pairing_input("192.168.1.5:54321/", "654321")
        self.assertEqual(t2.base_url, "http://192.168.1.5:54321")
        self.assertEqual(t2.pin, "654321")

        for bad_raw, bad_pin in (
            ("", "123456"),
            ("192.168.1.5:54321", "12345"),     # 5 digits
            ("192.168.1.5:54321", "abcdef"),    # non-digits
            ("javascript:alert(1)", "123456"),
            ("file:///C:/Windows/win.ini", "123456"),
            ("http://192.168.1.5:54321\r\n", "123456"),
            ("http://192.168.1.5:54321/\r\nX-Evil: 1", "123456"),
        ):
            with self.assertRaises(ValueError, msg=f"Expected ValueError for {bad_raw!r} / {bad_pin!r}"):
                lan_sync.LanSyncClient.parse_pairing_input(bad_raw, bad_pin)

    def test_loopback_host_client_pull_push_bidirectional_and_401_pin(self):
        host_store = {
            "stremio": {
                "addons": [{"id": "com.torrentio", "name": "Torrentio", "transportUrl": "https://t.ex/manifest.json"}],
                "library": [{"id": "tt1375666", "type": "movie", "name": "Inception"}],
                "continueWatching": [
                    {
                        "stremioId": "tt0903747:1:2",
                        "imdbId": "tt0903747",
                        "type": "series",
                        "title": "Breaking Bad",
                        "season": 1,
                        "episode": 2,
                        "pos": 600,
                        "dur": 2400,
                        "pct": 25.0,
                        "updatedAt": 1700000005000,
                    }
                ],
                "settings": {"p2pEnabled": True},
            },
            "iptv": [{"name": "Sub1", "type": "xtream", "host": "tv.example:80", "user": "u1", "pass": "p1", "hosts": ["tv.example:80"]}],
            "history": [{"key": "h1", "title": "Watch 1", "pos": 120, "dur": 600, "updatedAt": 1700000001000}],
        }
        received_on_host = []

        def build_host_payload():
            return lan_sync.build_sync_envelope(
                stremio=host_store["stremio"],
                iptv=host_store["iptv"],
                history=host_store["history"],
                platform="desktop",
            )

        def apply_on_host(remote: dict) -> dict:
            received_on_host.append(remote)
            return {
                "iptv": len(remote["iptv"]),
                "stremioAddons": len(remote["stremio"]["addons"]),
                "stremioLibrary": len(remote["stremio"]["library"]),
                "continueWatching": len(remote["stremio"]["continueWatching"]),
                "history": len(remote["history"]),
            }

        host = lan_sync.LanSyncHost(
            build_local_payload=build_host_payload,
            apply_remote_payload=apply_on_host,
            bind_host="127.0.0.1",
            advertise_host="127.0.0.1",
            ttl_seconds=60.0,
        )
        try:
            started = host.start()
            self.assertTrue(started["ok"])
            self.assertTrue(started["active"])
            self.assertRegex(started["pin"], r"^\d{6}$")
            self.assertTrue(started["pairingUri"].startswith("myplyr-sync://v1?url=http://127.0.0.1:"))
            self.assertIn("<svg ", started["qrSvg"])
            self.assertEqual(started["counts"]["iptv"], 1)
            self.assertEqual(started["counts"]["continueWatching"], 1)

            # Verify QR SVG encodes exact pairingUri (via matrix)
            self.assertEqual(_decode_qr_matrix_ecc_l(lan_sync.generate_qr_matrix(started["pairingUri"])), started["pairingUri"])

            url = started["url"]
            pin = started["pin"]
            wrong_pin = "000000" if pin != "000000" else "999999"

            # 1. Wrong PIN -> 401 PermissionError on info, export, and import
            with self.assertRaises(PermissionError):
                lan_sync.LanSyncClient.probe_peer(url, wrong_pin)
            with self.assertRaises(PermissionError):
                lan_sync.LanSyncClient.pull_from_peer(url, wrong_pin)
            with self.assertRaises(PermissionError):
                lan_sync.LanSyncClient.push_to_peer(url, wrong_pin, lan_sync.build_sync_envelope())

            # Missing header raw HTTP check -> exact 401 {"ok": false, "error": "Invalid PIN"}
            parsed = urllib.parse.urlsplit(url)
            conn = http.client.HTTPConnection(parsed.hostname, parsed.port, timeout=5)
            try:
                conn.request("GET", "/sync/v1/info")
                resp = conn.getresponse()
                body = json.loads(resp.read().decode("utf-8"))
                self.assertEqual(resp.status, 401)
                self.assertEqual(body, {"ok": False, "error": "Invalid PIN"})
            finally:
                conn.close()

            # 2. Probe with valid pairing URI
            info = lan_sync.LanSyncClient.probe_peer(started["pairingUri"], "")
            self.assertTrue(info["ok"])
            self.assertEqual(info["platform"], "desktop")
            self.assertEqual(info["version"], "7.21.0")
            self.assertEqual(info["counts"]["stremioLibrary"], 1)

            # 3. Pull from host
            pulled = lan_sync.LanSyncClient.pull_from_peer(url, pin)
            self.assertEqual(pulled["format"], "myplyr_sync_v1")
            self.assertEqual(pulled["iptv"][0]["mirrors"], ["tv.example:80"])
            self.assertEqual(pulled["stremio"]["continueWatching"][0]["pos"], 600.0)
            self.assertEqual(pulled["stremio"]["continueWatching"][0]["posMs"], 600000)

            # 4. Push Android-shaped payload (posMs/durMs, server/username/password aliases)
            android_payload = {
                "format": "myplyr_sync_v1",
                "exportedAt": 1700000099000,
                "platform": "android",
                "stremio": {
                    "addons": [{"id": "org.android", "name": "AndroidAddon", "transportUrl": "https://a.ex/manifest.json"}],
                    "library": [],
                    "continueWatching": [
                        {
                            "stremioId": "tt1375666",
                            "type": "movie",
                            "title": "Inception",
                            "posMs": 1_800_000,
                            "durMs": 7_200_000,
                            "updatedAtMs": 1700000099000,
                        }
                    ],
                    "settings": {},
                },
                "iptv": [{"name": "MobileSub", "server": "m.tv:80", "username": "mu", "password": "mp"}],
                "history": [{"key": "mh1", "title": "MobileHist", "pos": 45, "dur": 300, "updatedAt": 1700000099000}],
            }
            pushed = lan_sync.LanSyncClient.push_to_peer(url, pin, android_payload)
            self.assertTrue(pushed["ok"])
            self.assertEqual(pushed["merged"]["iptv"], 1)
            self.assertEqual(pushed["merged"]["continueWatching"], 1)
            self.assertEqual(received_on_host[-1]["iptv"][0]["host"], "m.tv:80")
            self.assertEqual(received_on_host[-1]["iptv"][0]["user"], "mu")
            self.assertEqual(received_on_host[-1]["stremio"]["continueWatching"][0]["pos"], 1800.0)

            # 5. Bidirectional sync (Pull + Apply + Push)
            applied_locally = []
            bidir = lan_sync.LanSyncClient.sync_bidirectional(
                started["pairingUri"],
                "",
                android_payload,
                apply_remote_cb=lambda rem: (applied_locally.append(rem) or lan_sync.compute_sync_counts(rem)),
            )
            self.assertTrue(bidir["ok"])
            self.assertEqual(len(applied_locally), 1)
            self.assertEqual(bidir["localMerged"]["stremioLibrary"], 1)
            self.assertEqual(bidir["remoteMerged"]["iptv"], 1)
        finally:
            stop_res = host.stop()
            self.assertTrue(stop_res["ok"])
            self.assertFalse(host.get_status()["active"])

    def test_host_concurrent_start_serialized_without_socket_leak(self):
        host = lan_sync.LanSyncHost(
            build_local_payload=lambda: lan_sync.build_sync_envelope(),
            apply_remote_payload=lambda _p: {},
            bind_host="127.0.0.1",
            advertise_host="127.0.0.1",
            ttl_seconds=60.0,
        )
        barrier = threading.Barrier(8)
        results = []
        errors = []
        res_lock = threading.Lock()

        def worker():
            try:
                barrier.wait(timeout=3.0)
                r = host.start()
                with res_lock:
                    results.append(r)
            except Exception as exc:
                with res_lock:
                    errors.append(exc)

        threads = [threading.Thread(target=worker) for _ in range(8)]
        try:
            for t in threads:
                t.start()
            for t in threads:
                t.join(timeout=5.0)
            self.assertEqual(errors, [])
            self.assertEqual(len(results), 8)
            urls = {r["url"] for r in results}
            pins = {r["pin"] for r in results}
            # All 8 concurrent callers share the exact same single server instance & PIN
            self.assertEqual(len(urls), 1)
            self.assertEqual(len(pins), 1)
            # Active server responds cleanly to probe
            info = lan_sync.LanSyncClient.probe_peer(results[0]["url"], results[0]["pin"])
            self.assertTrue(info["ok"])
        finally:
            host.stop()
            self.assertFalse(host.get_status()["active"])


# ---------------------------------------------------------------------------
# 6. Optional Trakt.tv Watched Sync (Mocked HTTP, Zero Live Network)
# ---------------------------------------------------------------------------

class TestTraktClient(unittest.TestCase):
    def setUp(self):
        self.tmpdir = tempfile.TemporaryDirectory()
        self.client = trakt.TraktClient(app_dir=self.tmpdir.name)

    def tearDown(self):
        self.tmpdir.cleanup()

    def test_device_auth_status_codes_watched_sync_and_persistence(self):
        # 1. Start device auth
        with mock.patch.object(
            self.client,
            "_http_request",
            return_value=(
                200,
                {
                    "device_code": "DEV_CODE_123",
                    "user_code": "ABCD-1234",
                    "verification_url": "https://trakt.tv/activate",
                    "expires_in": 600,
                    "interval": 5,
                },
            ),
        ):
            auth = self.client.start_device_auth("CLIENT_ID_XYZ", "CLIENT_SECRET_ABC")
        self.assertTrue(auth["ok"])
        self.assertEqual(auth["user_code"], "ABCD-1234")
        self.assertEqual(auth["verification_url"], "https://trakt.tv/activate")

        # 2. Poll pending (400), slow down (429), invalid (404), already used (409), expired (410), denied (418)
        status_expectations = [
            (400, True, True, False),
            (429, True, True, False),
            (404, False, False, False),
            (409, False, False, False),
            (410, False, False, False),
            (418, False, False, False),
        ]
        for code, exp_ok, exp_pending, exp_conn in status_expectations:
            with mock.patch.object(self.client, "_http_request", return_value=(code, None)):
                res = self.client.poll_device_token("DEV_CODE_123")
            self.assertEqual(res["ok"], exp_ok, f"HTTP {code}")
            self.assertEqual(res["pending"], exp_pending, f"HTTP {code}")
            self.assertEqual(res["connected"], exp_conn, f"HTTP {code}")

        # 3. Poll 200 -> saves tokens + fetches /users/me username
        def fake_poll_200(method, path, **kw):
            if path == "/oauth/device/token":
                return 200, {
                    "access_token": "ACCESS_TOK_1",
                    "refresh_token": "REFRESH_TOK_1",
                    "expires_in": 7776000,
                    "created_at": int(time.time()),
                }
            if path == "/users/me":
                return 200, {"username": "cinema_fan"}
            raise AssertionError(path)

        with mock.patch.object(self.client, "_http_request", side_effect=fake_poll_200):
            polled = self.client.poll_device_token("DEV_CODE_123")
        self.assertTrue(polled["ok"])
        self.assertTrue(polled["connected"])
        self.assertEqual(polled["username"], "cinema_fan")

        # Status must NEVER expose secret tokens
        st = self.client.get_status()
        self.assertTrue(st["connected"])
        self.assertEqual(st["username"], "cinema_fan")
        self.assertNotIn("accessToken", st)
        self.assertNotIn("refreshToken", st)
        self.assertNotIn("clientSecret", st)

        # 4. Sync watched movies & shows
        def fake_sync(method, path, **kw):
            if path == "/sync/watched/movies":
                return 200, [
                    {"last_watched_at": "2026-01-10T20:00:00.000Z", "movie": {"ids": {"imdb": "tt1375666"}}}
                ]
            if path == "/sync/watched/shows":
                return 200, [
                    {
                        "show": {"ids": {"imdb": "tt0903747"}},
                        "seasons": [
                            {
                                "number": 1,
                                "episodes": [
                                    {"number": 1, "last_watched_at": "2026-01-11T21:00:00.000Z"},
                                    {"number": 2, "last_watched_at": "2026-01-12T21:00:00.000Z"},
                                ],
                            }
                        ],
                    }
                ]
            raise AssertionError(path)

        with mock.patch.object(self.client, "_http_request", side_effect=fake_sync):
            synced = self.client.sync_watched()
        self.assertTrue(synced["ok"])
        self.assertEqual(synced["watchedCount"], 3)
        self.assertTrue(self.client.is_watched("movie", "tt1375666"))
        self.assertFalse(self.client.is_watched("movie", "tt9999999"))
        self.assertTrue(self.client.is_watched("series", "tt0903747:1:2"))
        self.assertTrue(self.client.is_watched("series", "tt0903747:01:02"))
        self.assertFalse(self.client.is_watched("series", "tt0903747:1:3"))

        # 5. Mark watched updates local cache immediately & posts to /sync/history
        posted_bodies = []

        def fake_history(method, path, payload=None, **kw):
            self.assertEqual(method, "POST")
            self.assertEqual(path, "/sync/history")
            posted_bodies.append(payload)
            return 201, {"added": {"episodes": 1}}

        with mock.patch.object(self.client, "_http_request", side_effect=fake_history):
            mk = self.client.mark_watched("series", "tt0903747", season=1, episode=3)
        self.assertTrue(mk["ok"])
        self.assertTrue(mk["syncedRemote"])
        self.assertTrue(self.client.is_watched("series", "tt0903747:1:3"))
        self.assertEqual(posted_bodies[0]["shows"][0]["ids"]["imdb"], "tt0903747")

        # 6. Reload from disk confirms atomic persistence
        reloaded = trakt.TraktClient(app_dir=self.tmpdir.name)
        self.assertTrue(reloaded.get_status()["connected"])
        self.assertEqual(reloaded.get_status()["username"], "cinema_fan")
        self.assertTrue(reloaded.is_watched("series", "tt0903747:1:3"))
        self.assertEqual(reloaded.get_watched_map()["watchedCount"], 4)

        # 7. Disconnect clears tokens and watched maps
        disc = reloaded.disconnect()
        self.assertTrue(disc["ok"])
        self.assertFalse(reloaded.get_status()["connected"])
        self.assertEqual(reloaded.get_watched_map()["watchedCount"], 0)


if __name__ == "__main__":
    unittest.main()
