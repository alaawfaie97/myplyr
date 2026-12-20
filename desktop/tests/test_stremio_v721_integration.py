"""Offline HTTP & JS integration tests for MyPlyr Desktop v7.21.0."""
import ast
import http.client
import importlib.util
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from unittest.mock import patch


ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))


class _FakeDownloadResponse:
    def __init__(self, body: bytes):
        self.status = 200
        self.headers = {"Content-Length": str(len(body)), "Content-Type": "video/mp4"}
        self._chunks = [body, b""]

    def read(self, _size=-1):
        return self._chunks.pop(0) if self._chunks else b""

    def close(self):
        pass


class StremioV721IntegrationTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory(prefix="myplyr-v721-int-")
        cls.previous_state = os.environ.get("MYPLYR_STATE_DIR")
        os.environ["MYPLYR_STATE_DIR"] = cls.temp.name
        previous_hook, previous_thread_hook = sys.excepthook, threading.excepthook
        spec = importlib.util.spec_from_file_location("_myplyr_v721_test_app", ROOT / "app.py")
        cls.app = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cls.app)
        sys.excepthook, threading.excepthook = previous_hook, previous_thread_hook
        cls.server = cls.app.QuietThreadingHTTPServer(("127.0.0.1", 0), cls.app.Handler)
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
        try:
            cls.app.LAN_SYNC_HOST.stop()
        except Exception:
            pass
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join(timeout=3)
        cls.app.downloader.shutdown()
        cls.app.STREMIO_TORRENT.shutdown()
        for handler in list(cls.app.logger.handlers):
            handler.close()
            cls.app.logger.removeHandler(handler)
        if cls.previous_state is None:
            os.environ.pop("MYPLYR_STATE_DIR", None)
        else:
            os.environ["MYPLYR_STATE_DIR"] = cls.previous_state
        cls.temp.cleanup()

    def setUp(self):
        with self.app._STREMIO_SERVER_LOCK:
            self.app._STREMIO_SERVER_CACHE["ts"] = 1e12
            self.app._STREMIO_SERVER_CACHE["detected"] = False
            self.app._STREMIO_SERVER_CACHE["url"] = ""
        self.app.LAN_SYNC_HOST.stop()

    def tearDown(self):
        self.app.LAN_SYNC_HOST.stop()

    def request(self, method, path, body=None, authorized=True):
        client = http.client.HTTPConnection("127.0.0.1", self.server.server_address[1], timeout=10)
        headers = {"Content-Type": "application/json"}
        if authorized:
            headers["X-MyPlyr-Token"] = self.app.API_TOKEN
        payload = None if body is None else json.dumps(body).encode("utf-8")
        client.request(method, path, body=payload, headers=headers)
        response = client.getresponse()
        status = response.status
        content_type = response.getheader("Content-Type", "")
        data = response.read()
        client.close()
        return status, content_type, data

    def post_json(self, path, body=None, authorized=True):
        status, _ct, data = self.request("POST", path, body if body is not None else {}, authorized=authorized)
        return status, json.loads(data.decode("utf-8"))

    def test_version_and_packaging_v721(self):
        self.assertEqual(self.app.APP_VERSION, "7.21.0")
        ver_txt = (ROOT / "version_info.txt").read_text(encoding="utf-8")
        self.assertIn("(7, 21, 0, 0)", ver_txt)
        self.assertIn("'7.21.0'", ver_txt)
        iss = (ROOT / "setup_v7.iss").read_text(encoding="utf-8")
        self.assertIn('#define MyAppVersion "7.21.0"', iss)
        self.assertIn(r"dist_releases\7.21.0\MyPlyr", iss)
        cmd = (ROOT / "build.cmd").read_text(encoding="utf-8")
        self.assertIn(r"dist_releases\7.21.0", cmd)
        self.assertIn("MyPlyr_Setup_v7.21.0.exe", cmd)
        spec_txt = (ROOT / "MyPlyr.spec").read_text(encoding="utf-8")
        for mod in ("myplyr_stremio", "myplyr_stremio_torrent", "myplyr_sync", "myplyr_trakt", "libtorrent"):
            self.assertIn(mod, spec_txt)

    def test_all_new_v721_routes_enforce_api_token(self):
        routes = (
            "/api/stremio/streams/start",
            "/api/stremio/streams/poll",
            "/api/stremio/addons/health",
            "/api/stremio/addons/disable_dead",
            "/api/stremio/continue/upsert",
            "/api/stremio/continue/remove",
            "/api/stremio/binge/next",
            "/api/stremio/cache/info",
            "/api/stremio/cache/clear",
            "/api/stremio/download",
            "/api/sync/lan/start",
            "/api/sync/lan/stop",
            "/api/sync/lan/status",
            "/api/sync/lan/peer_sync",
            "/api/trakt/status",
            "/api/trakt/auth/start",
            "/api/trakt/auth/poll",
            "/api/trakt/sync",
            "/api/trakt/mark_watched",
            "/api/trakt/disconnect",
        )
        for route in routes:
            with self.subTest(route=route):
                status, _ct, _data = self.request("POST", route, {}, authorized=False)
                self.assertEqual(status, 401)

    def test_rendered_html_player_polish_and_pq_hides_on_zero_k_hls(self):
        status, ct, data = self.request("GET", "/", authorized=False)
        self.assertEqual(status, 200)
        self.assertIn("text/html", ct)
        html = data.decode("utf-8")
        self.assertIn("MyPlyr Desktop v7.21.0", html)
        self.assertIn('id="pMediaBadge"', html)
        self.assertIn('id="pTorrentPill"', html)
        self.assertIn('id="stremioStreamsBtn"', html)
        self.assertIn('id="stremioNextEpBanner"', html)
        self.assertIn('id="lanSyncBtn"', html)
        self.assertIn('id="pq" style="display:none;', html)
        self.assertIn("switchInPlayerStream", html)
        self.assertIn("openLanSyncModal", html)

        # Extract inline <script> from PAGE and verify syntax + populateHlsQualitySelect behavior via Node
        parsed = ast.parse((ROOT / "app.py").read_text(encoding="utf-8"))
        page = ast.literal_eval(
            next(
                n.value for n in parsed.body
                if isinstance(n, ast.Assign)
                and any(isinstance(t, ast.Name) and t.id == "PAGE" for t in n.targets)
            )
        )
        script = page.split("<script>")[1].split("</script>")[0]
        node = shutil.which("node") or (
            r"C:\Program Files\nodejs\node.exe" if os.path.isfile(r"C:\Program Files\nodejs\node.exe") else None
        )
        if node:
            with tempfile.NamedTemporaryFile("w", suffix=".js", encoding="utf-8", delete=False) as tf:
                tf.write(script)
                script_path = tf.name
            try:
                chk = subprocess.run([node, "--check", script_path], capture_output=True, text=True, timeout=10)
                self.assertEqual(chk.returncode, 0, chk.stderr)

                # Extract formatHlsQualityLabel & populateHlsQualitySelect and run real behavioral assertions
                start_idx = script.index("function formatHlsQualityLabel(")
                end_idx = script.index("function _shortResTag(")
                snippet = script[start_idx:end_idx]
                harness = (
                    "const opts = [];\n"
                    "const fakeSel = { style: { display: '' }, _html: '', "
                    "set innerHTML(v){ this._html = v; opts.length = 0; }, "
                    "appendChild(o){ opts.push(o); } };\n"
                    "global.$ = id => (id === 'pq' ? fakeSel : null);\n"
                    "global.document = { createElement: () => ({ value: '', textContent: '' }) };\n"
                    + snippet
                    + "\n"
                    "const results = {};\n"
                    "populateHlsQualitySelect([{height: 0, bitrate: 0}]);\n"
                    "results.zeroK = { display: fakeSel.style.display, count: opts.length };\n"
                    "populateHlsQualitySelect([{height: 1080, bitrate: 4500000}]);\n"
                    "results.single = { display: fakeSel.style.display, count: opts.length };\n"
                    "populateHlsQualitySelect([{height: 1080, bitrate: 4500000}, {height: 720, bitrate: 0}, {height: 0, bitrate: 0}]);\n"
                    "results.multi = { display: fakeSel.style.display, labels: opts.map(o => o.textContent) };\n"
                    "console.log(JSON.stringify(results));\n"
                )
                run_res = subprocess.run([node, "-e", harness], capture_output=True, text=True, timeout=10)
                self.assertEqual(run_res.returncode, 0, run_res.stderr)
                out = json.loads(run_res.stdout.strip())
                self.assertEqual(out["zeroK"]["display"], "none")
                self.assertEqual(out["zeroK"]["count"], 0)
                self.assertEqual(out["single"]["display"], "none")
                self.assertEqual(out["single"]["count"], 0)
                self.assertEqual(out["multi"]["display"], "")
                self.assertEqual(out["multi"]["labels"], ["تلقائي", "1080p · 4500k", "720p"])
                for lbl in out["multi"]["labels"]:
                    self.assertIsNone(re.search(r"(?<!\d)0k\b", lbl), lbl)
            finally:
                Path(script_path).unlink(missing_ok=True)

    def test_progressive_streams_health_disable_continue_binge_and_cache(self):
        # 1. Progressive stream search
        with patch.object(
            self.app.myplyr_stremio,
            "start_stream_search",
            return_value={"ok": True, "searchId": "srch1", "totalAddons": 2, "streamAddonCount": 2},
        ) as m_start, patch.object(
            self.app.myplyr_stremio,
            "poll_stream_search",
            return_value={
                "ok": True,
                "searchId": "srch1",
                "done": True,
                "completedAddons": 2,
                "totalAddons": 2,
                "streams": [{"name": "4K", "url": "https://cdn.invalid/v.mp4", "seeders": 42, "resolution": "4k", "isDebrid": True}],
                "addonErrors": [],
                "streamAddonCount": 2,
            },
        ) as m_poll:
            st1, r1 = self.post_json("/api/stremio/streams/start", {"type": "movie", "id": "tt0133093"})
            st2, r2 = self.post_json("/api/stremio/streams/poll", {"searchId": "srch1"})
        self.assertEqual((st1, st2), (200, 200))
        self.assertTrue(r1["ok"] and r1["searchId"] == "srch1")
        self.assertTrue(r2["ok"] and r2["done"] and len(r2["streams"]) == 1)
        m_start.assert_called_once()
        m_poll.assert_called_once_with("srch1")

        # 2. Addon health + disable_dead
        dead_addon = self.app.myplyr_stremio.parse_manifest(
            {
                "id": "org.fixture.dead",
                "name": "Dead Addon",
                "version": "1.0.0",
                "types": ["movie"],
                "resources": ["stream"],
                "catalogs": [],
            },
            "https://dead-addon.invalid/manifest.json",
        )
        self.app.STREMIO_STORE.add_or_update_addon(dead_addon)
        fake_health = [
            {
                "transportUrl": dead_addon["transportUrl"],
                "id": "org.fixture.dead",
                "name": "Dead Addon",
                "status": "dead",
                "latencyMs": 0,
                "error": "timeout",
            }
        ]
        with patch.object(self.app.myplyr_stremio, "check_addons_health", return_value=fake_health):
            sth, rh = self.post_json("/api/stremio/addons/health", {})
        self.assertEqual(sth, 200)
        self.assertTrue(rh["ok"])
        self.assertEqual(rh["results"][0]["status"], "dead")

        std, rd = self.post_json("/api/stremio/addons/disable_dead", {"urls": [dead_addon["transportUrl"]]})
        self.assertEqual(std, 200)
        self.assertTrue(rd["ok"] and rd["disabledCount"] == 1)
        disabled_row = next(a for a in rd["addons"] if a["transportUrl"] == dead_addon["transportUrl"])
        self.assertFalse(disabled_row["enabled"])
        self.app.STREMIO_STORE.remove_addon(dead_addon["transportUrl"])

        # 3. Continue Watching upsert -> state -> remove
        st_u, ru = self.post_json(
            "/api/stremio/continue/upsert",
            {
                "stremioId": "tt0903747:1:2",
                "imdbId": "tt0903747",
                "type": "series",
                "title": "Breaking Bad S01E02",
                "poster": "https://img.invalid/bb.jpg",
                "season": 1,
                "episode": 2,
                "pos": 600,
                "dur": 2800,
                "pct": 21,
                "bingeGroup": "torrentio-1080p",
                "streamName": "Torrentio 1080p",
            },
        )
        self.assertEqual(st_u, 200)
        self.assertTrue(ru["ok"])
        self.assertTrue(any(x["stremioId"] == "tt0903747:1:2" for x in ru["continueWatching"]))

        st_st, state = self.post_json("/api/stremio/state", {})
        self.assertEqual(st_st, 200)
        self.assertTrue(any(x["stremioId"] == "tt0903747:1:2" for x in state["continueWatching"]))

        st_rm, rrm = self.post_json("/api/stremio/continue/remove", {"stremioId": "tt0903747:1:2"})
        self.assertEqual(st_rm, 200)
        self.assertTrue(rrm["ok"] and rrm["removed"])
        self.assertFalse(any(x["stremioId"] == "tt0903747:1:2" for x in rrm["continueWatching"]))

        # 4. Binge Auto-Next
        fake_meta = {
            "id": "tt0903747",
            "type": "series",
            "videos": [
                {"id": "tt0903747:1:2", "season": 1, "episode": 2, "title": "Cat's in the Bag"},
                {"id": "tt0903747:1:3", "season": 1, "episode": 3, "title": "...And the Bag's in the River"},
            ],
        }
        fake_streams = [
            {
                "url": "https://cdn.invalid/s01e03-720.mp4",
                "addonId": "org.other",
                "bingeGroup": "other-720",
                "resolution": "720p",
            },
            {
                "url": "https://cdn.invalid/s01e03-1080.mp4",
                "addonId": "org.torrentio",
                "bingeGroup": "torrentio-1080p",
                "resolution": "1080p",
            },
        ]
        with patch.object(self.app.myplyr_stremio, "fetch_meta", return_value=fake_meta), \
             patch.object(self.app.myplyr_stremio, "fetch_streams_from_addons", return_value={"streams": fake_streams}):
            st_b, rb = self.post_json(
                "/api/stremio/binge/next",
                {"type": "series", "id": "tt0903747:1:2", "bingeGroup": "torrentio-1080p"},
            )
        self.assertEqual(st_b, 200)
        self.assertTrue(rb["ok"])
        self.assertEqual(rb["nextEpisode"]["id"], "tt0903747:1:3")
        self.assertEqual(rb["stream"]["bingeGroup"], "torrentio-1080p")

        # 5. Cache info, extended settings -> configure_cache, and cache clear
        custom_cache = Path(self.temp.name) / "custom_torrent_cache"
        custom_cache.mkdir(exist_ok=True)
        (custom_cache / "stale_sess").mkdir(exist_ok=True)
        (custom_cache / "stale_sess" / "dummy.bin").write_bytes(b"x" * 4096)

        st_set, rset = self.post_json(
            "/api/stremio/settings",
            {"torrentCacheDir": str(custom_cache), "torrentCacheMaxMb": 1024},
        )
        self.assertEqual(st_set, 200)
        self.assertTrue(rset["ok"])
        self.assertEqual(rset["settings"]["torrentCacheMaxMb"], 1024)
        self.assertEqual(Path(self.app.STREMIO_TORRENT.torrents_root).resolve(), custom_cache.resolve())

        st_ci, rci = self.post_json("/api/stremio/cache/info", {})
        self.assertEqual(st_ci, 200)
        self.assertTrue(rci["ok"])
        self.assertEqual(rci["maxMb"], 1024)
        self.assertGreaterEqual(rci["sizeBytes"], 4096)

        st_cc, rcc = self.post_json("/api/stremio/cache/clear", {})
        self.assertEqual(st_cc, 200)
        self.assertTrue(rcc["ok"])
        self.assertGreaterEqual(rcc["freedBytes"], 4096)
        self.assertEqual(rcc["sizeBytes"], 0)

    def test_stremio_download_forwards_sanitized_headers_and_merges_arabic_sub(self):
        # Rejects loopback P2P URL
        st_bad, rbad = self.post_json("/api/stremio/download", {"url": "http://127.0.0.1:50000/stream/abc"})
        self.assertEqual(st_bad, 200)
        self.assertFalse(rbad["ok"])

        seen_requests = []
        merged_calls = []

        def fake_open_stream(url, headers, timeout=30):
            seen_requests.append((url, dict(headers)))
            return _FakeDownloadResponse(b"FAKE-MP4-CONTENT" * 128)

        def fake_sub_merge(path, sub_text="", lang="ara"):
            merged_calls.append((path, sub_text, lang))
            return {"ok": True, "out_path": path + ".merged.mp4"}

        fake_subs = {
            "subtitles": [
                {"url": "https://subs.invalid/en.srt", "lang": "eng", "normalizedLang": "en"},
                {"url": "https://subs.invalid/ar.srt", "lang": "ara", "normalizedLang": "ar", "addonName": "OpenSubtitles", "label": "Arabic"},
            ]
        }
        fake_conv = {"ok": True, "srt": "1\n00:00:01,000 --> 00:00:03,000\nمرحبا\n", "vtt": "WEBVTT\n\n00:00:01.000 --> 00:00:03.000\nمرحبا\n"}

        with patch.object(self.app.downloader, "_open_stream", side_effect=fake_open_stream), \
             patch.object(self.app, "notify_done"), \
             patch.object(self.app.myplyr_stremio, "fetch_subtitles_from_addons", return_value=fake_subs), \
             patch.object(self.app.myplyr_stremio, "fetch_and_convert_subtitle", return_value=fake_conv), \
             patch.object(self.app, "sub_merge", side_effect=fake_sub_merge):
            st_dl, rdl = self.post_json(
                "/api/stremio/download",
                {
                    "url": "https://debrid.invalid/movie.mp4",
                    "headers": {
                        "Referer": "https://debrid.invalid/watch\r\nX-Injected: evil",
                        "Authorization": "Bearer secret123",
                        "Host": "evil.invalid",
                    },
                    "title": "../The Matrix (1999)",
                    "stremioId": "tt0133093",
                    "stremioType": "movie",
                    "mergeArabicSub": True,
                },
            )
            self.assertEqual(st_dl, 200)
            self.assertTrue(rdl["ok"], rdl)
            job = self.app.downloader.jobs[rdl["jobId"]]
            job.thread.join(timeout=8)
            self.assertFalse(job.thread.is_alive())

        self.assertEqual(job.status, "done")
        self.assertEqual(len(seen_requests), 1)
        sent_headers = seen_requests[0][1]
        self.assertEqual(sent_headers.get("Authorization"), "Bearer secret123")
        self.assertEqual(sent_headers.get("Referer"), "https://debrid.invalid/watchX-Injected: evil")
        self.assertNotIn("Host", sent_headers)
        self.assertEqual(len(merged_calls), 1)
        self.assertTrue(os.path.isfile(merged_calls[0][0]))
        self.assertIn("مرحبا", merged_calls[0][1])
        self.assertEqual(merged_calls[0][2], "ara")

    def test_lan_sync_host_and_peer_sync_roundtrip(self):
        # Start host via API
        st1, r1 = self.post_json("/api/sync/lan/start", {})
        self.assertEqual(st1, 200)
        self.assertTrue(r1["ok"] and r1["active"])
        self.assertEqual(len(r1["pin"]), 6)
        self.assertIn("<svg", r1["qrSvg"])
        self.assertIn("myplyr-sync://v1?", r1["pairingUri"])

        st2, r2 = self.post_json("/api/sync/lan/status", {})
        self.assertEqual(st2, 200)
        self.assertTrue(r2["ok"] and r2["active"] and r2["pin"] == r1["pin"])

        # Spin up a second loopback LanSyncHost representing an Android device
        received_on_android = []
        android_payload = self.app.myplyr_sync.build_sync_envelope(
            stremio={
                "addons": [
                    self.app.myplyr_stremio.parse_manifest(
                        {
                            "id": "org.android.synced.addon",
                            "name": "Android Synced Addon",
                            "version": "1.0.0",
                            "types": ["movie"],
                            "resources": ["stream"],
                            "catalogs": [],
                        },
                        "https://android-addon.invalid/manifest.json",
                    )
                ],
                "library": [{"id": "tt0120737", "type": "movie", "name": "LOTR"}],
                "continueWatching": [
                    {
                        "stremioId": "tt0120737",
                        "imdbId": "tt0120737",
                        "type": "movie",
                        "title": "LOTR",
                        "pos": 900,
                        "dur": 7200,
                        "pct": 12.5,
                        "updatedAt": int(time.time() * 1000),
                    }
                ],
                "settings": {},
            },
            iptv=[
                {
                    "name": "Android IPTV",
                    "type": "xtream",
                    "host": "android-iptv.invalid:80",
                    "user": "mobuser",
                    "pass": "mobpass",
                    "mirrors": ["android-iptv.invalid:80"],
                }
            ],
            history=[
                {
                    "key": "link:https://android-video.invalid/v.mp4",
                    "title": "Android Clip",
                    "url": "https://android-video.invalid/v.mp4",
                    "type": "link",
                    "pos": 120,
                    "dur": 600,
                    "updatedAt": int(time.time() * 1000),
                }
            ],
            platform="android",
        )

        def android_apply(pl):
            received_on_android.append(pl)
            return self.app.myplyr_sync.compute_sync_counts(pl)

        android_host = self.app.myplyr_sync.LanSyncHost(
            build_local_payload=lambda: android_payload,
            apply_remote_payload=android_apply,
            app_name="MyPlyr Mobile",
            version="7.21.0",
            bind_host="127.0.0.1",
            advertise_host="127.0.0.1",
        )
        try:
            ainfo = android_host.start()
            st_sync, rsync = self.post_json(
                "/api/sync/lan/peer_sync",
                {"target": ainfo["pairingUri"], "mode": "merge"},
            )
            self.assertEqual(st_sync, 200)
            self.assertTrue(rsync["ok"], rsync)
            self.assertEqual(rsync["merged"]["stremioAddons"], 1)
            self.assertEqual(rsync["merged"]["stremioLibrary"], 1)
            self.assertEqual(rsync["merged"]["continueWatching"], 1)
            self.assertEqual(rsync["merged"]["iptv"], 1)
            self.assertEqual(rsync["merged"]["history"], 1)
            self.assertEqual(len(received_on_android), 1)
            # Confirm desktop state actually merged Android records
            self.assertIsNotNone(self.app.STREMIO_STORE.get_addon_by_url("https://android-addon.invalid/manifest.json"))
            self.assertTrue(self.app.STREMIO_STORE.is_in_library("movie", "tt0120737"))
            self.assertTrue(any(x["stremioId"] == "tt0120737" for x in self.app.STREMIO_STORE.get_continue_watching()))
            subs = self.app.get_subs()
            self.assertTrue(any(s.get("user") == "mobuser" for s in subs))
            # Wrong PIN rejected cleanly
            st_bad_pin, rbad_pin = self.post_json(
                "/api/sync/lan/peer_sync",
                {"target": ainfo["url"], "pin": "000000" if ainfo["pin"] != "000000" else "999999", "mode": "pull"},
            )
            self.assertEqual(st_bad_pin, 200)
            self.assertFalse(rbad_pin["ok"])
        finally:
            android_host.stop()

        st3, r3 = self.post_json("/api/sync/lan/stop", {})
        self.assertEqual(st3, 200)
        self.assertTrue(r3["ok"] and not r3["active"])

    def test_trakt_routes_roundtrip(self):
        st0, r0 = self.post_json("/api/trakt/status", {})
        self.assertEqual(st0, 200)
        self.assertTrue(r0["ok"])
        self.assertFalse(r0["connected"])

        # onlyIfConnected skips cleanly when disconnected
        st_skip, rskip = self.post_json(
            "/api/trakt/mark_watched",
            {"type": "movie", "imdbId": "tt0133093", "onlyIfConnected": True},
        )
        self.assertEqual(st_skip, 200)
        self.assertTrue(rskip["ok"] and rskip.get("skipped"))

        with patch.object(
            self.app.TRAKT_CLIENT,
            "start_device_auth",
            return_value={"ok": True, "device_code": "dc1", "user_code": "ABCD-1234", "verification_url": "https://trakt.tv/activate", "expires_in": 600, "interval": 5},
        ), patch.object(
            self.app.TRAKT_CLIENT,
            "poll_device_token",
            return_value={"ok": True, "pending": False, "connected": True, "username": "alaa"},
        ), patch.object(
            self.app.TRAKT_CLIENT,
            "sync_watched",
            return_value={"ok": True, "watchedMovies": {"tt0133093": "2026-11-26T00:00:00Z"}, "watchedEpisodes": {}, "watchedCount": 1, "lastSyncAt": 123456},
        ):
            s1, d1 = self.post_json("/api/trakt/auth/start", {"clientId": "cid-1"})
            s2, d2 = self.post_json("/api/trakt/auth/poll", {"device_code": "dc1"})
            s3, d3 = self.post_json("/api/trakt/sync", {})
        self.assertEqual((s1, s2, s3), (200, 200, 200))
        self.assertEqual(d1["user_code"], "ABCD-1234")
        self.assertTrue(d2["connected"] and d2["username"] == "alaa")
        self.assertEqual(d3["watchedCount"], 1)

        # Mark watched directly updates local store without network
        s4, d4 = self.post_json("/api/trakt/mark_watched", {"type": "movie", "imdbId": "tt0133093"})
        self.assertEqual(s4, 200)
        self.assertTrue(d4["ok"])
        self.assertTrue(self.app.TRAKT_CLIENT.is_watched("movie", "tt0133093"))

        s5, d5 = self.post_json("/api/trakt/disconnect", {})
        self.assertEqual(s5, 200)
        self.assertTrue(d5["ok"] and not d5["connected"])


if __name__ == "__main__":
    unittest.main()
