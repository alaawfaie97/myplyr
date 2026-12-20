"""Offline HTTP integration tests for MyPlyr Desktop v7.20.0 Stremio wiring."""
import ast
import http.client
import importlib.util
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import threading
import unittest
from unittest.mock import patch


ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))


class StremioIntegrationTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory()
        cls.previous_state = os.environ.get("MYPLYR_STATE_DIR")
        os.environ["MYPLYR_STATE_DIR"] = cls.temp.name
        previous_hook, previous_thread_hook = sys.excepthook, threading.excepthook
        spec = importlib.util.spec_from_file_location("_myplyr_stremio_test_app", ROOT / "app.py")
        cls.app = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cls.app)
        sys.excepthook, threading.excepthook = previous_hook, previous_thread_hook
        cls.server = cls.app.QuietThreadingHTTPServer(("127.0.0.1", 0), cls.app.Handler)
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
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
        self.app._set_pending_stremio_url("")
        # Avoid live probes to 127.0.0.1:11470 during offline tests
        with self.app._STREMIO_SERVER_LOCK:
            self.app._STREMIO_SERVER_CACHE["ts"] = 1e12
            self.app._STREMIO_SERVER_CACHE["detected"] = False
            self.app._STREMIO_SERVER_CACHE["url"] = ""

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

    def test_version_and_packaging_metadata_updated(self):
        self.assertEqual(self.app.APP_VERSION, "7.21.0")
        ver_txt = (ROOT / "version_info.txt").read_text(encoding="utf-8")
        self.assertIn("(7, 21, 0, 0)", ver_txt)
        self.assertIn("'7.21.0'", ver_txt)
        iss = (ROOT / "setup_v7.iss").read_text(encoding="utf-8")
        self.assertIn('#define MyAppVersion "7.21.0"', iss)
        self.assertIn(r'dist_releases\7.21.0\MyPlyr', iss)
        cmd = (ROOT / "build.cmd").read_text(encoding="utf-8")
        self.assertIn(r"dist_releases\7.21.0", cmd)
        self.assertIn("MyPlyr_Setup_v7.21.0.exe", cmd)
        spec_txt = (ROOT / "MyPlyr.spec").read_text(encoding="utf-8")
        for mod in ("myplyr_stremio", "myplyr_stremio_torrent", "myplyr_sync", "myplyr_trakt", "libtorrent"):
            self.assertIn(mod, spec_txt)
        reqs = (ROOT / "requirements.txt").read_text(encoding="utf-8")
        self.assertIn("libtorrent==", reqs)

    def test_api_token_enforced_on_stremio_endpoints(self):
        for route in (
            "/api/stremio/state",
            "/api/stremio/settings",
            "/api/stremio/library/toggle",
            "/api/stremio/addon/install",
            "/api/stremio/subtitles",
            "/api/stremio/torrent/start",
            "/api/stremio/detect_server",
        ):
            with self.subTest(route=route):
                status, _ct, _data = self.request("POST", route, {}, authorized=False)
                self.assertEqual(status, 401)
        # Non-object JSON body rejected with 400 even when authorized
        status, _ct, _data = self.request("POST", "/api/stremio/state", [], authorized=True)
        self.assertEqual(status, 400)
        # Authorized request succeeds with seeded defaults
        status, data = self.post_json("/api/stremio/state", {})
        self.assertEqual(status, 200)
        self.assertTrue(data["ok"])
        self.assertGreaterEqual(len(data["addons"]), 2)
        self.assertIn("settings", data)
        self.assertIn("presets", data)
        self.assertIn("library", data)
        self.assertIn("p2p_available", data)

    def test_stremio_assets_served_cleanly(self):
        expected = [
            ("/assets/stremio.css", "text/css"),
            ("/assets/stremio_ui.js", "application/javascript"),
            ("/assets/stremio_subtitles.js", "application/javascript"),
        ]
        for path, ctype_prefix in expected:
            with self.subTest(path=path):
                status, ct, data = self.request("GET", path, authorized=False)
                self.assertEqual(status, 200)
                self.assertTrue(ct.startswith(ctype_prefix), ct)
                self.assertGreater(len(data), 1000)
        # Traversal blocked
        self.assertEqual(self.request("GET", "/assets/../myplyr_stremio.py", authorized=False)[0], 404)

    def test_main_page_contains_stremio_wiring_and_valid_js(self):
        status, ct, data = self.request("GET", "/", authorized=False)
        self.assertEqual(status, 200)
        self.assertIn("text/html", ct)
        html = data.decode("utf-8")
        self.assertIn("MyPlyr Desktop v7.21.0", html)
        self.assertIn('href="/assets/stremio.css"', html)
        self.assertIn('src="/assets/stremio_ui.js"', html)
        self.assertIn('src="/assets/stremio_subtitles.js"', html)
        self.assertLess(html.index("update-upgrades.js"), html.index("stremio_ui.js"))
        self.assertLess(html.index("stremio_ui.js"), html.index("stremio_subtitles.js"))
        self.assertIn('data-tab="stremio"', html)
        self.assertIn('id="tab-stremio"', html)
        self.assertIn('id="stremioRoot"', html)
        self.assertIn('id="playerWrap"', html)
        self.assertIn('id="stremioTorrentHud"', html)
        self.assertIn("window.MyPlyrStremioHost", html)
        self.assertIn("openPlayerSubtitles()", html)

        # Verify inline JS syntax cleanly via Node
        parsed = ast.parse((ROOT / "app.py").read_text(encoding="utf-8"))
        page = ast.literal_eval(
            next(
                n.value for n in parsed.body
                if isinstance(n, ast.Assign)
                and any(isinstance(t, ast.Name) and t.id == "PAGE" for t in n.targets)
            )
        )
        script = page.split("<script>")[1].split("</script>")[0]
        node = shutil.which("node") or (r"C:\Program Files\nodejs\node.exe" if os.path.isfile(r"C:\Program Files\nodejs\node.exe") else None)
        if node:
            with tempfile.NamedTemporaryFile("w", suffix=".js", encoding="utf-8", delete=False) as tf:
                tf.write(script)
                script_path = tf.name
            try:
                res = subprocess.run([node, "--check", script_path], capture_output=True, text=True, timeout=10)
                self.assertEqual(res.returncode, 0, res.stderr)
            finally:
                Path(script_path).unlink(missing_ok=True)

    def test_addon_crud_library_and_settings_via_http(self):
        sample_manifest = self.app.myplyr_stremio.parse_manifest(
            {
                "id": "org.fixture.torrentio",
                "name": "Fixture Streams",
                "version": "1.2.3",
                "types": ["movie", "series"],
                "idPrefixes": ["tt"],
                "resources": ["stream"],
                "catalogs": [],
            },
            "https://fixture-streams.invalid/sort=quality/manifest.json",
        )
        with patch.object(self.app.myplyr_stremio, "fetch_manifest", return_value=sample_manifest):
            # Preview does not persist
            st, prev = self.post_json("/api/stremio/addon/install", {"url": "stremio://fixture-streams.invalid/sort=quality/manifest.json", "preview": True})
            self.assertEqual(st, 200)
            self.assertTrue(prev["ok"] and prev["preview"])
            self.assertFalse(any(a["id"] == "org.fixture.torrentio" for a in prev["addons"]))

            # Install persists
            st, inst = self.post_json("/api/stremio/addon/install", {"url": "stremio://fixture-streams.invalid/sort=quality/manifest.json"})
            self.assertEqual(st, 200)
            self.assertTrue(inst["ok"])
            self.assertTrue(any(a["id"] == "org.fixture.torrentio" for a in inst["addons"]))

        turl = sample_manifest["transportUrl"]
        # Toggle disabled -> enabled
        st, tog = self.post_json("/api/stremio/addon/toggle", {"transportUrl": turl, "enabled": False})
        self.assertEqual(st, 200)
        self.assertTrue(tog["ok"] and tog["updated"])
        match = next(a for a in tog["addons"] if a["transportUrl"] == turl)
        self.assertFalse(match["enabled"])

        # Reorder to index 0
        last_idx = len(tog["addons"]) - 1
        st, reord = self.post_json("/api/stremio/addon/reorder", {"fromIndex": last_idx, "toIndex": 0})
        self.assertEqual(st, 200)
        self.assertEqual(reord["addons"][0]["transportUrl"], turl)

        # Library toggle add -> remove
        movie = {"id": "tt0133093", "type": "movie", "name": "The Matrix", "poster": "https://img.invalid/matrix.jpg", "releaseInfo": "1999"}
        st, lib1 = self.post_json("/api/stremio/library/toggle", {"item": movie})
        self.assertEqual(st, 200)
        self.assertTrue(lib1["ok"] and lib1["inLibrary"])
        self.assertTrue(any(x["id"] == "tt0133093" for x in lib1["library"]))

        st, lib2 = self.post_json("/api/stremio/library/toggle", {"item": movie})
        self.assertEqual(st, 200)
        self.assertTrue(lib2["ok"] and not lib2["inLibrary"])

        # Settings update sanitizes dangerous URLs and never stores passwords
        st, sres = self.post_json(
            "/api/stremio/settings",
            {
                "streamingServerUrl": "http://127.0.0.1:11470/",
                "p2pEnabled": False,
                "preferredSubLang": "en",
                "autoFetchSubs": False,
                "password": "must-not-be-stored",
            },
        )
        self.assertEqual(st, 200)
        self.assertTrue(sres["ok"])
        self.assertEqual(sres["settings"]["streamingServerUrl"], "http://127.0.0.1:11470")
        self.assertFalse(sres["settings"]["p2pEnabled"])
        self.assertEqual(sres["settings"]["preferredSubLang"], "en")
        self.assertNotIn("password", sres["settings"])

        # Clean up custom addon
        st, rem = self.post_json("/api/stremio/addon/remove", {"transportUrl": turl})
        self.assertEqual(st, 200)
        self.assertTrue(rem["ok"] and rem["removed"])

    def test_content_subtitles_imdb_and_torrent_endpoints(self):
        fake_sub = {
            "id": "sub1",
            "url": "https://subs.invalid/ar.srt",
            "lang": "ara",
            "normalizedLang": "ar",
            "displayLangAr": "العربية",
            "addonId": "org.stremio.opensubtitlesv3",
            "addonName": "OpenSubtitles v3",
            "label": "Arabic #1",
            "isInline": False,
        }
        fake_target = {
            "imdbId": "tt0903747",
            "contentId": "tt0903747:1:2",
            "type": "series",
            "matchedTitle": "Breaking Bad",
            "year": "2008",
            "poster": "",
            "season": "1",
            "episode": "2",
            "candidates": [],
        }
        with patch.object(self.app.myplyr_stremio, "resolve_imdb_target", return_value=fake_target), \
             patch.object(self.app.myplyr_stremio, "fetch_subtitles_from_addons", return_value={"subtitles": [fake_sub], "subtitleAddonCount": 1}) as m_subs:
            st, res = self.post_json("/api/stremio/subtitles", {"title": "Breaking Bad S01E02", "season": "1", "episode": "2"})
        self.assertEqual(st, 200)
        self.assertTrue(res["ok"])
        self.assertEqual(res["target"]["imdbId"], "tt0903747")
        self.assertEqual(len(res["subtitles"]), 1)
        self.assertEqual(m_subs.call_args.args[2], "tt0903747:1:2")

        with patch.object(self.app.myplyr_stremio, "fetch_and_convert_subtitle", return_value={"ok": True, "vtt": "WEBVTT\n\n00:00:01.000 --> 00:00:03.000\nمرحبا\n", "srt": "", "label": "العربية", "lang": "ar"}):
            st, fsub = self.post_json("/api/stremio/subtitle/fetch", {"url": "https://subs.invalid/ar.srt", "lang": "ar"})
        self.assertEqual(st, 200)
        self.assertTrue(fsub["ok"])
        self.assertIn("WEBVTT", fsub["vtt"])

        with patch.object(self.app.myplyr_stremio, "search_imdb_candidates", return_value=[{"imdbId": "tt0903747", "type": "series", "name": "Breaking Bad", "year": "2008"}]):
            st, srch = self.post_json("/api/stremio/imdb/search", {"query": "Breaking Bad"})
        self.assertEqual(st, 200)
        self.assertEqual(srch["candidates"][0]["imdbId"], "tt0903747")

        st, sel = self.post_json("/api/stremio/imdb/select", {
            "rawTitle": "Breaking Bad S01E02",
            "season": "1",
            "episode": "2",
            "candidate": {"imdbId": "tt0903747", "type": "series", "name": "Breaking Bad", "year": "2008"},
        })
        self.assertEqual(st, 200)
        self.assertTrue(sel["ok"])
        self.assertEqual(sel["target"]["contentId"], "tt0903747:1:2")

        fake_stats = {"sessionId": "sid1", "active": True, "ready": True, "localUrl": "http://127.0.0.1:55555/stream/sid1", "peers": 4, "seeds": 2, "bufferPercent": 100}
        with patch.object(self.app.STREMIO_TORRENT, "start_stream", return_value={"ok": True, "sessionId": "sid1", "stats": fake_stats}), \
             patch.object(self.app.STREMIO_TORRENT, "get_status", return_value={"ok": True, "stats": fake_stats}), \
             patch.object(self.app.STREMIO_TORRENT, "stop_session", return_value={"ok": True, "stopped": True}):
            st1, r1 = self.post_json("/api/stremio/torrent/start", {"infoHash": "a" * 40, "fileIdx": 0, "title": "Test"})
            st2, r2 = self.post_json("/api/stremio/torrent/status", {"sessionId": "sid1"})
            st3, r3 = self.post_json("/api/stremio/torrent/stop", {"sessionId": "sid1"})
        self.assertEqual((st1, st2, st3), (200, 200, 200))
        self.assertTrue(r1["ok"] and r2["stats"]["ready"] and r3["stopped"])

    def test_custom_header_sanitization_and_cli_url(self):
        clean = self.app._sanitize_stream_headers({
            "User-Agent": "CustomPlayer/1.0\r\nX-Injected: evil",
            "Referer": "https://debrid.invalid/watch",
            "Authorization": "Bearer abc123",
            "Host": "attacker.invalid",
            "X-Evil-Header": "drop-me",
        })
        self.assertEqual(clean["User-Agent"], "CustomPlayer/1.0X-Injected: evil")
        self.assertEqual(clean["Referer"], "https://debrid.invalid/watch")
        self.assertEqual(clean["Authorization"], "Bearer abc123")
        self.assertNotIn("Host", clean)
        self.assertNotIn("X-Evil-Header", clean)

        st, prep = self.post_json("/api/stremio/stream/prepare", {
            "url": "https://cdn.invalid/movie.mp4",
            "headers": {"Referer": "https://debrid.invalid/", "Authorization": "Bearer tok"},
        })
        self.assertEqual(st, 200)
        self.assertTrue(prep["ok"] and prep["hid"])
        self.assertIn("/proxy?url=", prep["proxyUrl"])
        self.assertNotIn("Bearer", prep["proxyUrl"])

        # /proxy rejects non-HTTP schemes
        st_bad, _ct, _data = self.request("GET", "/proxy?url=file:///C:/Windows/win.ini", authorized=False)
        self.assertEqual(st_bad, 400)

        # CLI stremio:// extraction & state surface
        self.assertEqual(
            self.app._extract_cli_stremio_url(["MyPlyr.exe", "stremio://torrentio.strem.fun/manifest.json"]),
            "stremio://torrentio.strem.fun/manifest.json",
        )
        self.app._set_pending_stremio_url("stremio://torrentio.strem.fun/manifest.json")
        st_s, state = self.post_json("/api/stremio/state", {})
        self.assertEqual(st_s, 200)
        self.assertEqual(state.get("pendingInstallUrl"), "stremio://torrentio.strem.fun/manifest.json")

    def test_backup_and_restore_roundtrip_includes_stremio(self):
        # Seed unique Stremio addon, library item, and setting
        custom_addon = self.app.myplyr_stremio.parse_manifest(
            {
                "id": "org.fixture.backup.addon",
                "name": "Backup Test Addon",
                "version": "2.0.0",
                "types": ["movie"],
                "resources": ["stream"],
                "catalogs": [],
            },
            "https://backup-addon.invalid/manifest.json",
        )
        self.app.STREMIO_STORE.add_or_update_addon(custom_addon)
        self.app.STREMIO_STORE.toggle_library({
            "id": "tt0111161",
            "type": "movie",
            "name": "The Shawshank Redemption",
            "poster": "https://img.invalid/shawshank.jpg",
        })
        self.app.STREMIO_STORE.update_settings({"preferredSubLang": "ar", "streamingServerUrl": "http://127.0.0.1:11470"})

        pw = "stremio-backup-pass-720"
        st, exp = self.post_json("/api/backup_export", {"password": pw})
        self.assertEqual(st, 200)
        self.assertTrue(exp["ok"], exp)
        self.assertGreaterEqual(exp["summary"]["stremio_addons"], 3)
        self.assertGreaterEqual(exp["summary"]["stremio_library"], 1)

        # Remove custom addon & library item and change setting
        self.app.STREMIO_STORE.remove_addon(custom_addon["transportUrl"])
        self.app.STREMIO_STORE.toggle_library({"id": "tt0111161", "type": "movie", "name": "The Shawshank Redemption"})
        self.app.STREMIO_STORE.update_settings({"streamingServerUrl": ""})
        self.assertIsNone(self.app.STREMIO_STORE.get_addon_by_url(custom_addon["transportUrl"]))
        self.assertFalse(self.app.STREMIO_STORE.is_in_library("movie", "tt0111161"))

        # Preview & restore (replace)
        st, prev = self.post_json("/api/backup_preview", {"password": pw, "data": exp["data"]})
        self.assertEqual(st, 200)
        self.assertTrue(prev["ok"], prev)
        self.assertGreaterEqual(prev["summary"]["stremio_addons"], 3)

        st, rest = self.post_json("/api/backup_restore", {"token": prev["token"], "mode": "replace"})
        self.assertEqual(st, 200)
        self.assertTrue(rest["ok"], rest)

        # Verify live STREMIO_STORE restored cleanly
        self.assertIsNotNone(self.app.STREMIO_STORE.get_addon_by_url(custom_addon["transportUrl"]))
        self.assertTrue(self.app.STREMIO_STORE.is_in_library("movie", "tt0111161"))
        self.assertEqual(self.app.STREMIO_STORE.get_settings()["streamingServerUrl"], "http://127.0.0.1:11470")
        # state.json must stay free of stremio payload
        raw_state = json.loads(Path(self.app.STATE_FILE).read_text(encoding="utf-8"))
        self.assertNotIn("stremio", raw_state)

    def test_subtitles_backfills_season_from_downloaded_filename(self):
        fake_sub = {
            "id": "sub-ar-s8e16",
            "url": "https://subs.invalid/supernatural-s8e16-ar.srt",
            "lang": "ara",
            "normalizedLang": "ar",
            "langLabel": "العربية",
            "addonId": "org.stremio.opensubtitlesv3",
            "addonName": "OpenSubtitles v3",
            "label": "Arabic S08E16",
            "isInline": False,
        }
        fake_target = {
            "imdbId": "tt0460681",
            "contentId": "tt0460681:8:16",
            "type": "series",
            "matchedTitle": "Supernatural",
            "year": "2005",
            "poster": "",
            "season": "8",
            "episode": "16",
            "candidates": [],
        }
        with patch.object(self.app.myplyr_stremio, "resolve_imdb_target", return_value=fake_target) as m_res, \
             patch.object(self.app.myplyr_stremio, "fetch_subtitles_from_addons", return_value={"subtitles": [fake_sub], "subtitleAddonCount": 4}) as m_subs:
            st, res = self.post_json("/api/stremio/subtitles", {
                "title": "AR-SUBS - Supernatural",
                "season": "",
                "episode": "16",
                "filename": "AR-SUBS - Supernatural_S8E16.mkv",
            })
        self.assertEqual(st, 200)
        self.assertTrue(res["ok"], res)
        self.assertEqual(m_res.call_args.kwargs.get("season"), "8")
        self.assertEqual(m_res.call_args.kwargs.get("episode"), "16")
        self.assertEqual(m_subs.call_args.args[2], "tt0460681:8:16")
        self.assertEqual(len(res["subtitles"]), 1)

    def test_subtitles_parses_combined_episode_token_s2e4(self):
        fake_target = {
            "imdbId": "tt33043892",
            "contentId": "tt33043892:2:4",
            "type": "series",
            "matchedTitle": "Dexter: Resurrection",
            "year": "2025",
            "poster": "",
            "season": "2",
            "episode": "4",
            "candidates": [],
        }
        with patch.object(self.app.myplyr_stremio, "resolve_imdb_target", return_value=fake_target) as m_res, \
             patch.object(self.app.myplyr_stremio, "fetch_subtitles_from_addons", return_value={"subtitles": [], "subtitleAddonCount": 1}) as m_subs:
            st, res = self.post_json("/api/stremio/subtitles", {
                "title": "EN - Dexter: Resurrection (2025) (US)",
                "season": "",
                "episode": "S2E4",
                "filename": "EN - Dexter_Resurrection (2025) (US)_S2E4.mkv",
            })
        self.assertEqual(st, 200)
        self.assertTrue(res["ok"], res)
        self.assertEqual(m_res.call_args.kwargs.get("season"), "2")
        self.assertEqual(m_res.call_args.kwargs.get("episode"), "4")
        self.assertEqual(m_subs.call_args.args[2], "tt33043892:2:4")


if __name__ == "__main__":
    unittest.main()
