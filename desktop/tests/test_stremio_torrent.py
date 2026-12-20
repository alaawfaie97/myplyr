# -*- coding: utf-8 -*-
"""Unit & loopback HTTP/1.1 Range integration tests for myplyr_stremio_torrent.py."""

import base64
import http.client
import os
import shutil
import tempfile
import time
import unittest
import urllib.parse
from unittest import mock

import myplyr_stremio_torrent as st


SAMPLE_HEX_HASH = "0123456789abcdef0123456789abcdef01234567"
SAMPLE_HEX_UPPER = SAMPLE_HEX_HASH.upper()
SAMPLE_B32_HASH = base64.b32encode(bytes.fromhex(SAMPLE_HEX_HASH)).decode("ascii")


class TestInfoHashValidation(unittest.TestCase):
    def test_valid_hex_and_base32(self):
        self.assertTrue(st.is_valid_info_hash(SAMPLE_HEX_HASH))
        self.assertTrue(st.is_valid_info_hash(SAMPLE_HEX_UPPER))
        self.assertTrue(st.is_valid_info_hash("  " + SAMPLE_HEX_HASH + "  "))
        self.assertTrue(st.is_valid_info_hash(SAMPLE_B32_HASH))
        self.assertTrue(st.is_valid_info_hash(SAMPLE_B32_HASH.lower()))

    def test_normalize_info_hash(self):
        self.assertEqual(st.normalize_info_hash(SAMPLE_HEX_UPPER), SAMPLE_HEX_HASH)
        self.assertEqual(st.normalize_info_hash(SAMPLE_B32_HASH), SAMPLE_HEX_HASH)
        self.assertEqual(st.normalize_info_hash(SAMPLE_B32_HASH.lower()), SAMPLE_HEX_HASH)

    def test_invalid_hashes(self):
        invalid_cases = [
            "",
            "   ",
            None,
            12345,
            "0123456789abcdef",  # too short
            SAMPLE_HEX_HASH + "0",  # 41 chars
            "g" * 40,  # invalid hex char
            "0" * 32,  # '0' invalid in RFC 4648 base32
            "1" * 32,  # '1' invalid in base32
            "8" * 32,  # '8' invalid in base32
        ]
        for bad in invalid_cases:
            self.assertFalse(st.is_valid_info_hash(bad), f"Expected invalid: {bad!r}")
            with self.assertRaises(ValueError):
                st.normalize_info_hash(bad)  # type: ignore[arg-type]


class TestParseRangeHeader(unittest.TestCase):
    def test_no_range_header_200(self):
        self.assertEqual(st.parse_range_header(None, 1000), (0, 999, False))
        self.assertEqual(st.parse_range_header("", 1000), (0, 999, False))
        self.assertEqual(st.parse_range_header("   ", 1000), (0, 999, False))
        self.assertEqual(st.parse_range_header(None, 0), (0, -1, False))

    def test_closed_range_206(self):
        self.assertEqual(st.parse_range_header("bytes=0-99", 1000), (0, 99, True))
        self.assertEqual(st.parse_range_header("bytes=50-50", 1000), (50, 50, True))
        self.assertEqual(st.parse_range_header("BYTES=10-20", 1000), (10, 20, True))
        # Clamp end to EOF per RFC 9110
        self.assertEqual(st.parse_range_header("bytes=900-5000", 1000), (900, 999, True))

    def test_open_ended_range_206(self):
        self.assertEqual(st.parse_range_header("bytes=0-", 1000), (0, 999, True))
        self.assertEqual(st.parse_range_header("bytes=500-", 1000), (500, 999, True))
        self.assertEqual(st.parse_range_header("bytes=999-", 1000), (999, 999, True))

    def test_suffix_range_206(self):
        self.assertEqual(st.parse_range_header("bytes=-100", 1000), (900, 999, True))
        self.assertEqual(st.parse_range_header("bytes=-1", 1000), (999, 999, True))
        # Suffix larger than file clamps to start=0
        self.assertEqual(st.parse_range_header("bytes=-5000", 1000), (0, 999, True))

    def test_invalid_or_unsatisfiable_416(self):
        bad_ranges = [
            ("bytes=1000-", 1000),
            ("bytes=1500-2000", 1000),
            ("bytes=500-100", 1000),
            ("bytes=-0", 1000),
            ("bytes=", 1000),
            ("bytes=-", 1000),
            ("bytes=abc-def", 1000),
            ("bytes=0-10, 20-30", 1000),
            ("items=0-10", 1000),
            ("bytes=0-0", 0),
            ("bytes=0-10", -1),
        ]
        for header, size in bad_ranges:
            with self.assertRaises(ValueError, msg=f"Expected 416 for {header!r} / {size}"):
                st.parse_range_header(header, size)


class TestComputePieceRange(unittest.TestCase):
    def test_basic_single_file_math(self):
        plen = 262144  # 256 KiB
        self.assertEqual(st.compute_piece_range(0, 0, 0, plen, 100), (0, 0))
        self.assertEqual(st.compute_piece_range(0, 0, plen - 1, plen, 100), (0, 0))
        self.assertEqual(st.compute_piece_range(0, 0, plen, plen, 100), (0, 1))
        self.assertEqual(st.compute_piece_range(0, plen, 2 * plen - 1, plen, 100), (1, 1))
        self.assertEqual(st.compute_piece_range(0, plen + 10, 3 * plen + 5, plen, 100), (1, 3))

    def test_multifile_nonzero_offset_and_clamping(self):
        plen = 1000
        # File starts at byte 2500 (middle of piece 2)
        self.assertEqual(st.compute_piece_range(2500, 0, 499, plen, 10), (2, 2))
        self.assertEqual(st.compute_piece_range(2500, 0, 500, plen, 10), (2, 3))
        # Clamps cleanly to num_pieces - 1
        self.assertEqual(st.compute_piece_range(2500, 0, 20000, plen, 10), (2, 9))

    def test_invalid_inputs_raise(self):
        with self.assertRaises(ValueError):
            st.compute_piece_range(0, 0, 10, 0, 10)
        with self.assertRaises(ValueError):
            st.compute_piece_range(0, 0, 10, 1024, 0)
        with self.assertRaises(ValueError):
            st.compute_piece_range(0, 50, 10, 1024, 10)
        with self.assertRaises(ValueError):
            st.compute_piece_range(-1, 0, 10, 1024, 10)


class TestVideoAndSubtitleSelection(unittest.TestCase):
    def test_explicit_file_idx_honored(self):
        files = [
            {"path": "Season1/Show.S01E01.mkv", "size": 900_000_000},
            {"path": "Season1/Show.S01E02.mkv", "size": 700_000_000},
            {"path": "Season1/Show.S01E03.mkv", "size": 1_200_000_000},
        ]
        self.assertEqual(st.select_video_file(files, 1), 1)
        self.assertEqual(st.select_video_file(files, 0), 0)
        # Out of range falls back to largest video
        self.assertEqual(st.select_video_file(files, 99), 2)
        self.assertEqual(st.select_video_file(files, -1), 2)

    def test_ignores_samples_and_nfo_txt(self):
        files = [
            ("Movie/README.txt", 10_000),
            ("Movie/Movie.nfo", 5_000),
            ("Movie/Sample/Movie.Sample.mkv", 2_500_000_000),  # huge sample ignored
            ("Movie/Movie.1080p.WEB-DL.mkv", 1_400_000_000),
            ("Movie/Movie.720p.mp4", 700_000_000),
            ("Movie/Movie.trailer.mp4", 1_900_000_000),
        ]
        self.assertEqual(st.select_video_file(files, -1), 3)

    def test_falls_back_to_sample_if_only_video(self):
        files = [
            {"path": "Release/info.nfo", "size": 4096},
            {"path": "Release/movie.sample.mp4", "size": 15_000_000},
        ]
        self.assertEqual(st.select_video_file(files, -1), 1)

    def test_empty_files_list(self):
        self.assertEqual(st.select_video_file([], -1), -1)

    def test_companion_subtitle_selection_prefers_arabic(self):
        files = [
            {"path": "Movie/Film.2026.mkv", "size": 1_500_000_000},
            {"path": "Movie/Subs/Film.2026.eng.srt", "size": 65_000},
            {"path": "Movie/Subs/Film.2026.ara.srt", "size": 58_000},
            {"path": "Movie/Subs/French.srt", "size": 60_000},
        ]
        self.assertEqual(st.select_companion_subtitle_file(files, 0), 2)

        # Without Arabic, prefers English
        files_no_ar = [files[0], files[1], files[3]]
        self.assertEqual(st.select_companion_subtitle_file(files_no_ar, 0), 1)


class TestUrlAndMagnetBuilders(unittest.TestCase):
    def test_build_streaming_server_url(self):
        self.assertEqual(
            st.build_streaming_server_url("http://127.0.0.1:11470/", SAMPLE_HEX_UPPER, 3),
            f"http://127.0.0.1:11470/{SAMPLE_HEX_HASH}/3",
        )
        self.assertEqual(
            st.build_streaming_server_url("127.0.0.1:11470", SAMPLE_B32_HASH, -1),
            f"http://127.0.0.1:11470/{SAMPLE_HEX_HASH}/0",
        )
        with self.assertRaises(ValueError):
            st.build_streaming_server_url("", SAMPLE_HEX_HASH, 0)
        with self.assertRaises(ValueError):
            st.build_streaming_server_url("http://127.0.0.1:11470", "not-a-hash", 0)

    def test_build_magnet_uri(self):
        sources = [
            "tracker:udp://custom.tracker.example:1337/announce",
            "tracker:udp://custom.tracker.example:1337/announce",  # duplicate
            "dht:deadbeefdeadbeefdeadbeefdeadbeefdeadbeef",
            "https://extra.tracker.example/announce",
        ]
        uri = st.build_magnet_uri(SAMPLE_B32_HASH, display_name="My Movie 2026", sources=sources)
        self.assertTrue(uri.startswith(f"magnet:?xt=urn:btih:{SAMPLE_HEX_HASH}"))
        self.assertIn("dn=My%20Movie%202026", uri)
        self.assertIn(
            "tr=" + urllib.parse.quote("udp://custom.tracker.example:1337/announce", safe=""),
            uri,
        )
        self.assertIn(
            "tr=" + urllib.parse.quote("https://extra.tracker.example/announce", safe=""),
            uri,
        )
        # Ensure duplicate tracker wasn't added twice and dht: wasn't added as tr=
        self.assertEqual(
            uri.count(urllib.parse.quote("udp://custom.tracker.example:1337/announce", safe="")),
            1,
        )
        self.assertNotIn("deadbeef", uri)
        # Public default tracker present
        self.assertIn(
            "tr=" + urllib.parse.quote(st.DEFAULT_PUBLIC_TRACKERS[0], safe=""),
            uri,
        )


class TestManagerModesAndFallbacks(unittest.TestCase):
    def setUp(self):
        self.tmp_dir = tempfile.mkdtemp(prefix="myplyr_stremio_t_")
        self.mgr = st.StremioTorrentManager(self.tmp_dir)

    def tearDown(self):
        self.mgr.shutdown()
        shutil.rmtree(self.tmp_dir, ignore_errors=True)

    def test_invalid_info_hash_error(self):
        res = self.mgr.start_stream("badhash", p2p_enabled=False)
        self.assertFalse(res["ok"])
        self.assertTrue(res.get("error"))

    def test_explicit_external_streaming_server(self):
        res = self.mgr.start_stream(
            SAMPLE_HEX_UPPER,
            file_idx=2,
            title="Inception",
            streaming_server_url="http://192.168.1.50:11470/",
            p2p_enabled=True,
        )
        self.assertTrue(res["ok"])
        sid = res["sessionId"]
        stats = res["stats"]
        self.assertTrue(stats["active"])
        self.assertTrue(stats["ready"])
        self.assertTrue(stats["usingExternalServer"])
        self.assertEqual(stats["localUrl"], f"http://192.168.1.50:11470/{SAMPLE_HEX_HASH}/2")
        self.assertEqual(stats["bufferPercent"], 100.0)
        self.assertIn("magnet:?xt=urn:btih:", res["magnetUri"])

        # Verify all expected status keys
        status_res = self.mgr.get_status(sid)
        self.assertTrue(status_res["ok"])
        expected_keys = {
            "sessionId",
            "active",
            "ready",
            "usingExternalServer",
            "infoHash",
            "fileName",
            "fileSize",
            "bufferPercent",
            "totalProgressPercent",
            "peers",
            "seeds",
            "downloadRateBps",
            "uploadRateBps",
            "statusText",
            "localUrl",
            "subtitlePath",
            "error",
        }
        self.assertEqual(set(status_res["stats"].keys()), expected_keys)

        stop_res = self.mgr.stop_session(sid)
        self.assertTrue(stop_res["ok"])
        self.assertEqual(stop_res["stopped"], 1)
        self.assertFalse(self.mgr.get_status(sid)["ok"])

    def test_local_server_auto_detection_when_p2p_disabled(self):
        with mock.patch.object(
            st.StremioTorrentManager,
            "detect_local_stremio_server",
            return_value={"detected": True, "url": "http://127.0.0.1:11470"},
        ), mock.patch.object(
            st, "_probe_stremio_server_file_idx", return_value=4
        ):
            res = self.mgr.start_stream(SAMPLE_HEX_HASH, file_idx=-1, p2p_enabled=False)
            self.assertTrue(res["ok"])
            self.assertTrue(res["stats"]["usingExternalServer"])
            self.assertEqual(
                res["stats"]["localUrl"],
                f"http://127.0.0.1:11470/{SAMPLE_HEX_HASH}/4",
            )

    def test_arabic_fallback_error_when_p2p_disabled_and_no_server(self):
        with mock.patch.object(
            st.StremioTorrentManager,
            "detect_local_stremio_server",
            return_value={"detected": False, "url": ""},
        ):
            res = self.mgr.start_stream(SAMPLE_HEX_HASH, p2p_enabled=False)
            self.assertFalse(res["ok"])
            self.assertIn("11470", res["error"])
            self.assertIn("Debrid", res["error"])
            self.assertTrue(res["magnetUri"].startswith(f"magnet:?xt=urn:btih:{SAMPLE_HEX_HASH}"))

    def test_singleton_get_torrent_manager(self):
        m1 = st.get_torrent_manager(self.tmp_dir)
        m2 = st.get_torrent_manager(self.tmp_dir)
        self.assertIs(m1, m2)
        m1.shutdown()


class TestLoopbackHttpRangeIntegration(unittest.TestCase):
    def setUp(self):
        self.tmp_dir = tempfile.mkdtemp(prefix="myplyr_stremio_http_")
        self.mgr = st.StremioTorrentManager(self.tmp_dir)
        self.file_size = 300_000
        # Deterministic byte pattern so every offset has unique verifiable bytes
        self.payload = bytes(((i * 31 + (i >> 8) * 17) & 0xFF) for i in range(self.file_size))
        self.media_path = os.path.join(self.tmp_dir, "Test.Movie.2026.1080p.mkv")
        with open(self.media_path, "wb") as fh:
            fh.write(self.payload)
        self.seek_events = []
        reg = self.mgr.register_mock_file_session(
            self.media_path,
            info_hash=SAMPLE_HEX_HASH,
            file_name="Test.Movie.2026.1080p.mkv",
            on_seek=self.seek_events.append,
        )
        self.session_id = reg["sessionId"]
        self.local_url = reg["stats"]["localUrl"]
        parsed = urllib.parse.urlparse(self.local_url)
        self.host = parsed.hostname or "127.0.0.1"
        self.port = parsed.port
        self.path = parsed.path

    def tearDown(self):
        self.mgr.shutdown()
        shutil.rmtree(self.tmp_dir, ignore_errors=True)

    def _request(self, method: str, path: str, headers=None):
        conn = http.client.HTTPConnection(self.host, self.port, timeout=5)
        try:
            conn.request(method, path, headers=headers or {})
            resp = conn.getresponse()
            body = resp.read()
            return resp.status, dict(resp.getheaders()), body
        finally:
            conn.close()

    def test_head_and_full_get_200(self):
        status, hdrs, body = self._request("HEAD", self.path)
        self.assertEqual(status, 200)
        self.assertEqual(body, b"")
        self.assertEqual(hdrs.get("Accept-Ranges"), "bytes")
        self.assertEqual(hdrs.get("Content-Length"), str(self.file_size))
        self.assertEqual(hdrs.get("Content-Type"), "video/x-matroska")

        status, hdrs, body = self._request("GET", self.path)
        self.assertEqual(status, 200)
        self.assertEqual(len(body), self.file_size)
        self.assertEqual(body, self.payload)

    def test_partial_ranges_206_and_seek_callback(self):
        # 1. Header range
        status, hdrs, body = self._request("GET", self.path, {"Range": "bytes=0-1023"})
        self.assertEqual(status, 206)
        self.assertEqual(hdrs.get("Content-Range"), f"bytes 0-1023/{self.file_size}")
        self.assertEqual(hdrs.get("Content-Length"), "1024")
        self.assertEqual(body, self.payload[0:1024])

        # 2. Mid-file seek
        self.seek_events.clear()
        status, hdrs, body = self._request("GET", self.path, {"Range": "bytes=200000-205000"})
        self.assertEqual(status, 206)
        self.assertEqual(hdrs.get("Content-Range"), f"bytes 200000-205000/{self.file_size}")
        self.assertEqual(body, self.payload[200000:205001])
        self.assertIn(200000, self.seek_events)

        # 3. Open-ended range near tail
        status, hdrs, body = self._request("GET", self.path, {"Range": "bytes=299000-"})
        self.assertEqual(status, 206)
        self.assertEqual(
            hdrs.get("Content-Range"),
            f"bytes 299000-{self.file_size - 1}/{self.file_size}",
        )
        self.assertEqual(body, self.payload[299000:])

        # 4. Suffix range (MP4 moov / MKV cues probe)
        status, hdrs, body = self._request("GET", self.path, {"Range": "bytes=-256"})
        self.assertEqual(status, 206)
        self.assertEqual(
            hdrs.get("Content-Range"),
            f"bytes {self.file_size - 256}-{self.file_size - 1}/{self.file_size}",
        )
        self.assertEqual(body, self.payload[-256:])

        # 5. End clamped beyond EOF
        status, hdrs, body = self._request("GET", self.path, {"Range": "bytes=299900-999999"})
        self.assertEqual(status, 206)
        self.assertEqual(
            hdrs.get("Content-Range"),
            f"bytes 299900-{self.file_size - 1}/{self.file_size}",
        )
        self.assertEqual(body, self.payload[299900:])

    def test_range_416_and_invalid_paths_404(self):
        status, hdrs, _ = self._request("GET", self.path, {"Range": f"bytes={self.file_size}-"})
        self.assertEqual(status, 416)
        self.assertEqual(hdrs.get("Content-Range"), f"bytes */{self.file_size}")

        status, _, _ = self._request("GET", self.path, {"Range": "bytes=500-100"})
        self.assertEqual(status, 416)

        status, _, _ = self._request("GET", "/stream/nonexistent9999")
        self.assertEqual(status, 404)

        status, _, _ = self._request("GET", "/stream/../../etc/passwd")
        self.assertEqual(status, 404)

    def test_stop_session_and_idempotent_shutdown(self):
        res = self.mgr.stop_session(self.session_id)
        self.assertTrue(res["ok"])
        self.assertEqual(res["stopped"], 1)

        status, _, _ = self._request("GET", self.path)
        self.assertEqual(status, 404)

        # Idempotent double shutdown completes rapidly without deadlock
        t0 = time.monotonic()
        self.mgr.shutdown()
        self.mgr.shutdown()
        self.assertLess(time.monotonic() - t0, 3.0)


class TestEmbeddedLibtorrentLifecycle(unittest.TestCase):
    def test_p2p_session_start_stop_and_clean_shutdown(self):
        if not st.StremioTorrentManager.is_p2p_available():
            self.skipTest("libtorrent not installed in this Python environment")

        tmp_dir = tempfile.mkdtemp(prefix="myplyr_stremio_lt_")
        mgr = st.StremioTorrentManager(tmp_dir)
        try:
            # Keep unit test 100% offline (no live public tracker/DHT DNS lookups)
            with mock.patch.object(st, "DEFAULT_PUBLIC_TRACKERS", ()), mock.patch.object(
                st, "DHT_BOOTSTRAP_NODES", ""
            ):
                res = mgr.start_stream(
                    SAMPLE_HEX_HASH,
                    file_idx=-1,
                    sources=["tracker:udp://127.0.0.1:9/announce"],
                    title="Offline Lifecycle Test",
                    p2p_enabled=True,
                )
                self.assertTrue(res["ok"], f"Unexpected failure: {res}")
                sid = res["sessionId"]
                stats = res["stats"]
                self.assertTrue(stats["active"])
                self.assertFalse(stats["usingExternalServer"])
                self.assertEqual(stats["infoHash"], SAMPLE_HEX_HASH)
                self.assertTrue(stats["statusText"])

                # Verify per-session temp directory was created
                expected_dir = os.path.join(
                    tmp_dir, "stremio_torrents", f"{SAMPLE_HEX_HASH[:12]}_{sid}"
                )
                self.assertTrue(os.path.isdir(expected_dir))

                # Poll once to verify monitor thread runs cleanly without error
                time.sleep(0.15)
                st_res = mgr.get_status(sid)
                self.assertTrue(st_res["ok"])
                self.assertEqual(st_res["stats"]["error"], "")

                # Stop session and confirm temp dir is removed without deadlock
                t0 = time.monotonic()
                stop_res = mgr.stop_session(sid)
                self.assertTrue(stop_res["ok"])
                self.assertEqual(stop_res["stopped"], 1)
                self.assertFalse(os.path.exists(expected_dir))
                self.assertLess(time.monotonic() - t0, 2.0)

                # Double shutdown safe & fast (deterministic offline teardown)
                t1 = time.monotonic()
                mgr.shutdown()
                mgr.shutdown()
                self.assertLess(time.monotonic() - t1, 2.0)
        finally:
            mgr.shutdown()
            shutil.rmtree(tmp_dir, ignore_errors=True)

    def test_p2p_metadata_prioritization_and_http_range_with_real_libtorrent(self):
        """Offline end-to-end test using a real local .torrent in libtorrent 2.x."""
        if not st.StremioTorrentManager.is_p2p_available():
            self.skipTest("libtorrent not installed in this Python environment")

        import libtorrent as lt

        tmp_dir = tempfile.mkdtemp(prefix="myplyr_stremio_e2e_")
        mgr = st.StremioTorrentManager(tmp_dir)
        try:
            with mock.patch.object(st, "DEFAULT_PUBLIC_TRACKERS", ()), mock.patch.object(
                st, "DHT_BOOTSTRAP_NODES", ""
            ):
                # Create a realistic multi-file torrent directory on disk
                pkg_root = os.path.join(tmp_dir, "seed_pkg")
                os.makedirs(os.path.join(pkg_root, "ReleasePack", "Sample"), exist_ok=True)
                os.makedirs(os.path.join(pkg_root, "ReleasePack", "Subs"), exist_ok=True)

                video_bytes = bytes(((i * 19 + (i >> 7) * 13) & 0xFF) for i in range(96 * 1024))
                sample_bytes = b"\x00" * (120 * 1024)  # intentionally larger sample to test filtering!
                ar_sub_bytes = "1\n00:00:01,000 --> 00:00:03,000\nمرحباً بكم\n".encode("utf-8")

                with open(os.path.join(pkg_root, "ReleasePack", "info.nfo"), "wb") as f:
                    f.write(b"Release notes")
                with open(os.path.join(pkg_root, "ReleasePack", "Sample", "Movie.Sample.mkv"), "wb") as f:
                    f.write(sample_bytes)
                with open(os.path.join(pkg_root, "ReleasePack", "Movie.2026.1080p.mkv"), "wb") as f:
                    f.write(video_bytes)
                with open(os.path.join(pkg_root, "ReleasePack", "Subs", "Movie.2026.ara.srt"), "wb") as f:
                    f.write(ar_sub_bytes)

                if hasattr(lt, "list_files"):
                    entries = lt.list_files(os.path.join(pkg_root, "ReleasePack"))
                    ct = lt.create_torrent(entries, piece_size=16384)
                else:
                    fs = lt.file_storage()
                    lt.add_files(fs, os.path.join(pkg_root, "ReleasePack"))
                    ct = lt.create_torrent(fs, piece_size=16384)
                lt.set_piece_hashes(ct, pkg_root)
                ti = lt.torrent_info(ct.generate())
                info_hash = str(ti.info_hash()).lower()

                # Register directly into manager's real libtorrent session + loopback HTTP server
                port = mgr._ensure_http_server()
                lt_sess = mgr._ensure_libtorrent_session()
                sid = "e2etest01"
                local_url = f"http://127.0.0.1:{port}/stream/{sid}"
                sess = st._TorrentSession(
                    session_id=sid,
                    info_hash=info_hash,
                    requested_file_idx=-1,
                    title="Movie 2026",
                    using_external_server=False,
                    local_url=local_url,
                    save_dir=pkg_root,
                )
                atp = lt.add_torrent_params()
                atp.ti = ti
                atp.save_path = pkg_root
                atp.flags &= ~lt.torrent_flags.paused
                atp.flags &= ~lt.torrent_flags.auto_managed
                handle = lt_sess.add_torrent(atp)
                with sess._cond:
                    sess.handle = handle
                with mgr._lock:
                    mgr._sessions[sid] = sess
                    mgr._current_session_id = sid

                # Wait for monitor thread to verify local pieces & mark session ready
                deadline = time.monotonic() + 5.0
                stats = {}
                while time.monotonic() < deadline:
                    stats = mgr.get_status(sid)["stats"]
                    if stats.get("ready") and stats.get("subtitlePath"):
                        break
                    time.sleep(0.1)

                self.assertTrue(stats.get("ready"), f"Session did not become ready: {stats}")
                self.assertEqual(stats["fileName"], "Movie.2026.1080p.mkv")
                self.assertEqual(stats["fileSize"], len(video_bytes))
                self.assertEqual(stats["bufferPercent"], 100.0)
                self.assertTrue(stats["subtitlePath"].endswith("Movie.2026.ara.srt"))
                self.assertTrue(os.path.isfile(stats["subtitlePath"]))

                # Stream Range bytes over the real loopback HTTP/1.1 server
                parsed = urllib.parse.urlparse(stats["localUrl"])
                conn = http.client.HTTPConnection(parsed.hostname, parsed.port, timeout=5)
                try:
                    conn.request("GET", parsed.path, headers={"Range": "bytes=4096-20479"})
                    resp = conn.getresponse()
                    body = resp.read()
                    self.assertEqual(resp.status, 206)
                    self.assertEqual(body, video_bytes[4096:20480])
                finally:
                    conn.close()
        finally:
            mgr.shutdown()
            shutil.rmtree(tmp_dir, ignore_errors=True)


if __name__ == "__main__":
    unittest.main()
