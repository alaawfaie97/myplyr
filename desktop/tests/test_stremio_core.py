# -*- coding: utf-8 -*-
"""Comprehensive offline unit tests for ``myplyr_stremio.py`` (zero live internet calls)."""
from __future__ import annotations

import gzip
import io
import json
import os
import tempfile
import threading
import unittest
from unittest import mock
import zipfile

import myplyr_stremio as stremio


class TestUrlNormalization(unittest.TestCase):
    def test_stremio_scheme_and_trim(self):
        url = stremio.normalize_manifest_url("  stremio://v3-cinemeta.strem.io/manifest.json  ")
        self.assertEqual(url, "https://v3-cinemeta.strem.io/manifest.json")

    def test_appends_manifest_json_when_missing(self):
        self.assertEqual(
            stremio.normalize_manifest_url("https://v3-cinemeta.strem.io"),
            "https://v3-cinemeta.strem.io/manifest.json",
        )
        self.assertEqual(
            stremio.normalize_manifest_url("https://v3-cinemeta.strem.io/"),
            "https://v3-cinemeta.strem.io/manifest.json",
        )

    def test_preserves_torrentio_path_config(self):
        raw = "stremio://torrentio.strem.fun/sort=quality|realdebrid=MYKEY123/manifest.json"
        norm = stremio.normalize_manifest_url(raw)
        self.assertEqual(
            norm,
            "https://torrentio.strem.fun/sort=quality|realdebrid=MYKEY123/manifest.json",
        )
        self.assertEqual(
            stremio.extract_base_url(norm),
            "https://torrentio.strem.fun/sort=quality|realdebrid=MYKEY123",
        )
        # Without /manifest.json suffix
        norm2 = stremio.normalize_manifest_url("https://torrentio.strem.fun/sort=quality|realdebrid=MYKEY123")
        self.assertEqual(norm2, norm)

    def test_preserves_query_strings_across_extract_and_build(self):
        raw = "https://addon.example.com/custom?config=abc&lang=ar"
        norm = stremio.normalize_manifest_url(raw)
        self.assertEqual(norm, "https://addon.example.com/custom/manifest.json?config=abc&lang=ar")
        base = stremio.extract_base_url(norm)
        self.assertEqual(base, "https://addon.example.com/custom?config=abc&lang=ar")

        res_url = stremio.build_resource_url(base, "stream", "series", "tt0903747:1:2")
        self.assertEqual(
            res_url,
            "https://addon.example.com/custom/stream/series/tt0903747%3A1%3A2.json?config=abc&lang=ar",
        )

    def test_rfc3986_extra_encoding(self):
        url = stremio.build_resource_url(
            "https://v3-cinemeta.strem.io",
            "catalog",
            "series",
            "top",
            extra={"search": "Breaking Bad", "skip": "20", "empty": ""},
        )
        self.assertEqual(
            url,
            "https://v3-cinemeta.strem.io/catalog/series/top/search=Breaking%20Bad&skip=20.json",
        )

    def test_rejects_disallowed_schemes_and_control_chars(self):
        for bad in ("", "   ", "javascript:alert(1)", "file:///C:/Windows/win.ini", "ftp://host/manifest.json", "https://bad.host/\r\nmanifest.json"):
            with self.assertRaises(ValueError):
                stremio.normalize_manifest_url(bad)


class TestManifestAndResources(unittest.TestCase):
    def test_string_and_object_resources_and_catalogs(self):
        raw = {
            "id": "org.example.multi",
            "name": "Multi Addon",
            "version": "1.2.3",
            "description": "Test addon",
            "logo": "https://example.com/logo.png",
            "types": ["movie", "series"],
            "idPrefixes": ["tt"],
            "resources": [
                "catalog",
                {"name": "stream", "types": ["movie"], "idPrefixes": ["tt", "tmdb:"]},
                {"name": "subtitles", "types": ["movie", "series"]},
            ],
            "catalogs": [
                {
                    "type": "movie",
                    "id": "popular",
                    "name": "Popular Movies",
                    "extra": [
                        {"name": "search", "isRequired": False},
                        {"name": "genre", "options": ["Action", "Drama"]},
                        {"name": "skip"},
                    ],
                },
                {
                    "type": "series",
                    "id": "search_only",
                    "name": "Search Only",
                    "extraSupported": ["search"],
                    "extraRequired": ["search"],
                },
            ],
        }
        addon = stremio.parse_manifest(raw, "stremio://example.com/manifest.json")
        self.assertEqual(addon["baseUrl"], "https://example.com")
        self.assertTrue(addon["supportsCatalogs"])
        self.assertTrue(addon["supportsStreams"])
        self.assertTrue(addon["supportsSubtitles"])
        self.assertFalse(addon["supportsMeta"])

        # Object rule restricts stream to movie + tt/tmdb:
        self.assertTrue(stremio.addon_supports_resource(addon, "stream", "movie", "tt1375666"))
        self.assertTrue(stremio.addon_supports_resource(addon, "stream", "movie", "tmdb:27205"))
        self.assertFalse(stremio.addon_supports_resource(addon, "stream", "series", "tt0903747:1:1"))
        self.assertFalse(stremio.addon_supports_resource(addon, "stream", "movie", "kitsu:123"))

        # Object rule without idPrefixes inherits top-level ["tt"]
        self.assertTrue(stremio.addon_supports_resource(addon, "subtitles", "series", "tt0903747:1:1"))
        self.assertFalse(stremio.addon_supports_resource(addon, "subtitles", "series", "kitsu:123"))

        # String resource "catalog" inherits top-level types
        self.assertTrue(stremio.addon_supports_resource(addon, "catalog", "movie"))
        self.assertTrue(stremio.addon_supports_resource(addon, "catalog", "series"))
        self.assertFalse(stremio.addon_supports_resource(addon, "catalog", "channel"))

        # Catalog metadata parsing (modern + legacy)
        pop, s_only = addon["catalogs"]
        self.assertTrue(pop["supportsSearch"])
        self.assertFalse(pop["searchRequired"])
        self.assertTrue(pop["supportsSkip"])
        self.assertEqual(pop["genres"], ["Action", "Drama"])
        self.assertTrue(s_only["supportsSearch"])
        self.assertTrue(s_only["searchRequired"])

    def test_invalid_manifest_raises(self):
        with self.assertRaises(ValueError):
            stremio.parse_manifest({"name": "No ID"}, "https://example.com/manifest.json")


class TestStremioStore(unittest.TestCase):
    def setUp(self):
        self.tmpdir = tempfile.TemporaryDirectory()
        self.state_path = os.path.join(self.tmpdir.name, "stremio_state.json")

    def tearDown(self):
        self.tmpdir.cleanup()

    def test_defaults_seeded_once_and_persisted(self):
        store = stremio.StremioStore(state_path=self.state_path)
        addons = store.get_addons()
        urls = [a["transportUrl"] for a in addons]
        self.assertIn(stremio.CINEMETA_MANIFEST_URL, urls)
        self.assertIn(stremio.OPENSUBTITLES_V3_MANIFEST_URL, urls)
        self.assertTrue(os.path.isfile(self.state_path))

        # Remove OpenSubtitles and reload -> must stay removed (not re-seeded)
        self.assertTrue(store.remove_addon(stremio.OPENSUBTITLES_V3_MANIFEST_URL))
        reloaded = stremio.StremioStore(state_path=self.state_path)
        self.assertEqual([a["transportUrl"] for a in reloaded.get_addons()], [stremio.CINEMETA_MANIFEST_URL])

    def test_addon_crud_reorder_and_import(self):
        store = stremio.StremioStore(state_path=self.state_path)
        custom = {
            "id": "com.torrentio.addon",
            "name": "Torrentio",
            "version": "0.0.14",
            "types": ["movie", "series"],
            "resources": ["stream"],
            "transportUrl": "https://torrentio.strem.fun/sort=quality/manifest.json",
        }
        added = store.add_or_update_addon(custom)
        self.assertEqual(added["id"], "com.torrentio.addon")
        self.assertEqual(len(store.get_addons()), 3)

        # Toggle disabled
        self.assertTrue(store.set_addon_enabled(custom["transportUrl"], False))
        self.assertEqual(len(store.get_enabled_addons()), 2)

        # Update preserves existing enabled=False when not specified
        updated_manifest = dict(custom, version="0.0.15")
        store.add_or_update_addon(updated_manifest)
        fetched = store.get_addon_by_url(custom["transportUrl"])
        self.assertEqual(fetched["version"], "0.0.15")
        self.assertFalse(fetched["enabled"])

        # Reorder last -> index 0
        reordered = store.reorder_addon(2, 0)
        self.assertEqual(reordered[0]["id"], "com.torrentio.addon")

        # Import merge=True adds new without losing existing
        extra_addon = {
            "id": "org.subdl.addon",
            "name": "SubDL",
            "version": "1.0.0",
            "types": ["movie", "series"],
            "resources": ["subtitles"],
            "transportUrl": "https://subdl.example.com/manifest.json",
        }
        count = store.import_addons([extra_addon], merge=True)
        self.assertEqual(count, 1)
        self.assertEqual(len(store.get_addons()), 4)

    def test_library_settings_and_backup_export_import(self):
        store = stremio.StremioStore(state_path=self.state_path)

        # Library toggle
        meta = {"id": "tt1375666", "type": "movie", "name": "Inception", "poster": "https://img/inc.jpg"}
        self.assertTrue(store.toggle_library(meta))
        self.assertTrue(store.is_in_library("movie", "tt1375666"))
        self.assertEqual(len(store.get_library()), 1)
        self.assertFalse(store.toggle_library(meta))
        self.assertFalse(store.is_in_library("movie", "tt1375666"))

        # Re-add for export test
        store.toggle_library(meta)
        # Settings never persist password
        settings = store.update_settings({
            "streamingServerUrl": "http://127.0.0.1:11470/",
            "p2pEnabled": False,
            "preferredSubLang": "ara",
            "autoFetchSubs": True,
            "accountEmail": "user@example.com",
            "password": "SUPER_SECRET_PASSWORD",
        })
        self.assertEqual(settings["streamingServerUrl"], "http://127.0.0.1:11470")
        self.assertEqual(settings["preferredSubLang"], "ar")
        self.assertEqual(settings["accountEmail"], "user@example.com")
        self.assertNotIn("password", settings)

        # Verify password never written to disk
        with open(self.state_path, "r", encoding="utf-8") as fh:
            raw_disk = fh.read()
        self.assertNotIn("SUPER_SECRET_PASSWORD", raw_disk)

        # Export & import into a fresh store (both replace and merge modes)
        exported = store.export_dict()
        store2_path = os.path.join(self.tmpdir.name, "store2.json")
        store2 = stremio.StremioStore(state_path=store2_path)
        imported_count = store2.import_dict(exported, merge=True)
        self.assertGreaterEqual(imported_count, 3)
        self.assertTrue(store2.is_in_library("movie", "tt1375666"))
        self.assertEqual(store2.get_settings()["accountEmail"], "user@example.com")
        self.assertFalse(store2.get_settings()["p2pEnabled"])

        # Snapshot structure
        snap = store2.get_state_snapshot(p2p_available=True, local_server_detected=False)
        self.assertEqual(
            set(snap.keys()),
            {"addons", "presets", "library", "continueWatching", "settings", "p2p_available", "local_server_detected"},
        )
        self.assertTrue(snap["p2p_available"])
        self.assertFalse(snap["local_server_detected"])
        self.assertEqual(len(snap["presets"]), 4)

    def test_thread_safety(self):
        store = stremio.StremioStore(state_path=self.state_path)
        errors = []

        def worker(i: int):
            try:
                store.toggle_library({"id": f"tt000{i}", "type": "movie", "name": f"Movie {i}"})
                store.get_state_snapshot()
            except Exception as exc:
                errors.append(exc)

        threads = [threading.Thread(target=worker, args=(i,)) for i in range(10)]
        for t in threads:
            t.start()
        for t in threads:
            t.join()
        self.assertEqual(errors, [])
        self.assertEqual(len(store.get_library()), 10)


class TestStreamsClient(unittest.TestCase):
    def test_stream_parsing_badges_headers_magnet_and_error_isolation(self):
        addon_ok = stremio.parse_manifest(
            {
                "id": "com.torrentio",
                "name": "Torrentio",
                "types": ["movie"],
                "idPrefixes": ["tt"],
                "resources": ["stream"],
            },
            "https://torrentio.strem.fun/manifest.json",
        )
        addon_fail = stremio.parse_manifest(
            {
                "id": "com.broken",
                "name": "BrokenAddon",
                "types": ["movie"],
                "idPrefixes": ["tt"],
                "resources": ["stream"],
            },
            "https://broken.example.com/manifest.json",
        )

        def fake_get_json(url: str, timeout: float = 15):
            if "broken.example.com" in url:
                raise RuntimeError("timeout")
            return {
                "streams": [
                    {
                        "name": "Torrentio\n[RD+] 4K DV HDR",
                        "title": "Inception.2010.2160p.UHD.BluRay.mkv",
                        "url": "https://cdn.debrid.example/file.mkv",
                        "behaviorHints": {
                            "filename": "Inception.2010.2160p.mkv",
                            "videoHash": "abc123",
                            "videoSize": 15000000000,
                            "bingeGroup": "torrentio-4k",
                            "notWebReady": True,
                            "proxyHeaders": {
                                "request": {
                                    "Authorization": "Bearer secret\r\nX-Injected: bad",
                                    "Referer": "https://debrid.example/",
                                    "Bad\nHeader": "nope",
                                }
                            },
                        },
                        "subtitles": [
                            {"id": "sub1", "url": "https://cdn.debrid.example/ar.srt", "lang": "ara"}
                        ],
                    },
                    {
                        "name": "Torrentio 1080p",
                        "title": "Inception 1080p BluRay",
                        "infoHash": "0123456789ABCDEF0123456789ABCDEF01234567",
                        "fileIdx": 2,
                        "sources": ["tracker:udp://tracker.example.com:1337/announce", "dht:abc"],
                    },
                    {
                        "name": "Trailer",
                        "ytId": "YoHD9XEInc0",
                    },
                    {
                        "name": "WatchHub",
                        "externalUrl": "https://netflix.example/title/123",
                    },
                ]
            }

        with mock.patch.object(stremio, "_http_get_json", side_effect=fake_get_json):
            res = stremio.fetch_streams_from_addons([addon_ok, addon_fail], "movie", "tt1375666")

        self.assertEqual(res["streamAddonCount"], 2)
        self.assertEqual(len(res["addonErrors"]), 1)
        self.assertEqual(res["addonErrors"][0]["addonId"], "com.broken")
        self.assertEqual(len(res["streams"]), 4)

        direct, torrent, yt, ext = res["streams"]
        self.assertEqual(direct["kind"], "direct")
        self.assertIn("4K", direct["qualityBadges"])
        self.assertIn("DV", direct["qualityBadges"])
        self.assertIn("HDR", direct["qualityBadges"])
        self.assertIn("⚡ Debrid", direct["qualityBadges"])
        self.assertEqual(direct["fileIdx"], -1)
        self.assertEqual(direct["requestHeaders"]["Referer"], "https://debrid.example/")
        # CRLF injected tail stripped from header value; malformed header name dropped
        self.assertEqual(direct["requestHeaders"]["Authorization"], "Bearer secret")
        self.assertNotIn("BadHeader", direct["requestHeaders"])
        self.assertNotIn("Bad\nHeader", direct["requestHeaders"])
        self.assertEqual(len(direct["inlineSubtitles"]), 1)
        self.assertEqual(direct["inlineSubtitles"][0]["normalizedLang"], "ar")

        self.assertEqual(torrent["kind"], "torrent")
        self.assertEqual(torrent["fileIdx"], 2)
        self.assertIn("1080p", torrent["qualityBadges"])
        self.assertIn("P2P", torrent["qualityBadges"])
        self.assertTrue(torrent["magnetUri"].startswith("magnet:?xt=urn:btih:0123456789abcdef"))
        self.assertIn("tracker.example.com", torrent["magnetUri"])

        self.assertEqual(yt["kind"], "youtube")
        self.assertEqual(yt["ytId"], "YoHD9XEInc0")

        self.assertEqual(ext["kind"], "external")
        self.assertEqual(ext["externalUrl"], "https://netflix.example/title/123")


class TestSubtitlesClient(unittest.TestCase):
    def test_language_normalization_and_arabic_names(self):
        self.assertEqual(stremio.normalize_lang_code("ara"), "ar")
        self.assertEqual(stremio.normalize_lang_code("ar-SA"), "ar")
        self.assertEqual(stremio.normalize_lang_code("Arabic"), "ar")
        self.assertEqual(stremio.normalize_lang_code("العربية"), "ar")
        self.assertEqual(stremio.normalize_lang_code("eng"), "en")
        self.assertEqual(stremio.normalize_lang_code("en-US"), "en")
        self.assertEqual(stremio.normalize_lang_code("fre"), "fr")
        self.assertEqual(stremio.display_lang_arabic("ara"), "العربية")
        self.assertEqual(stremio.display_lang_arabic("eng"), "الإنجليزية")
        self.assertEqual(stremio.display_lang_arabic("tur"), "التركية")

    def test_arabic_first_sorting_dedup_and_addon_priority(self):
        addon1 = stremio.parse_manifest(
            {
                "id": "org.sub1",
                "name": "AddonOne",
                "types": ["series"],
                "idPrefixes": ["tt"],
                "resources": ["subtitles"],
            },
            "https://sub1.example.com/manifest.json",
        )
        addon2 = stremio.parse_manifest(
            {
                "id": "org.sub2",
                "name": "AddonTwo",
                "types": ["series"],
                "idPrefixes": ["tt"],
                "resources": ["subtitles"],
            },
            "https://sub2.example.com/manifest.json",
        )

        def fake_get_json(url: str, timeout: float = 14):
            if "sub1.example.com" in url:
                return {
                    "subtitles": [
                        {"id": "1", "url": "https://subs.test/fr1.srt", "lang": "fre"},
                        {"id": "2", "url": "https://subs.test/en1.srt", "lang": "eng"},
                        {"id": "3", "url": "https://subs.test/ar1.srt", "lang": "ara"},
                    ]
                }
            return {
                "subtitles": [
                    # Duplicate of addon1 Arabic sub -> must be deduplicated
                    {"id": "dup", "url": "https://subs.test/ar1.srt", "lang": "ar"},
                    {"id": "4", "url": "https://subs.test/ar2.srt", "lang": "ar-EG"},
                    {"id": "5", "url": "https://subs.test/en2.srt", "lang": "en"},
                ]
            }

        inline = [{"id": "inl", "url": "https://subs.test/inline_ar.srt", "lang": "Arabic"}]

        with mock.patch.object(stremio, "_http_get_json", side_effect=fake_get_json):
            res = stremio.fetch_subtitles_from_addons(
                [addon1, addon2],
                "series",
                "tt0903747:1:1",
                video_hash="deadbeef",
                video_size=1024,
                filename="Breaking.Bad.S01E01.mkv",
                inline_subs=inline,
            )

        self.assertEqual(res["subtitleAddonCount"], 2)
        subs = res["subtitles"]
        self.assertEqual(len(subs), 6)
        # Order: Arabic (inline -> addon1 -> addon2), then English (addon1 -> addon2), then French
        self.assertEqual(
            [s["url"] for s in subs],
            [
                "https://subs.test/inline_ar.srt",
                "https://subs.test/ar1.srt",
                "https://subs.test/ar2.srt",
                "https://subs.test/en1.srt",
                "https://subs.test/en2.srt",
                "https://subs.test/fr1.srt",
            ],
        )
        self.assertTrue(subs[0]["isInline"])
        self.assertEqual(subs[1]["addonName"], "AddonOne")
        self.assertEqual(subs[2]["addonName"], "AddonTwo")

    def test_cp1256_arabic_srt_to_vtt(self):
        srt_text = "1\r\n00:00:01,000 --> 00:00:04,500\r\n<font color=\"#fff\">مرحباً بكم في الفيلم</font>\r\n\r\n2\r\n00:00:05,000 --> 00:00:08,000\r\n{\\an8}الترجمة العربية تعمل بنجاح\r\n"
        raw_cp1256 = srt_text.encode("cp1256")

        with mock.patch.object(stremio, "_http_fetch", return_value=(200, {}, raw_cp1256)):
            # Works even when lang="" via heuristic
            res = stremio.fetch_and_convert_subtitle("https://subs.test/ar.srt", lang="", addon_name="OpenSubtitles v3")

        self.assertTrue(res["ok"])
        self.assertTrue(res["vtt"].startswith("WEBVTT\n\n"))
        self.assertIn("00:00:01.000 --> 00:00:04.500", res["vtt"])
        self.assertIn("مرحباً بكم في الفيلم", res["vtt"])
        self.assertIn("الترجمة العربية تعمل بنجاح", res["vtt"])
        self.assertNotIn("<font", res["vtt"])
        self.assertNotIn("{\\an8}", res["vtt"])
        self.assertIn("00:00:01,000 --> 00:00:04,500", res["srt"])

    def test_ass_and_gzip_and_zip_subtitles(self):
        ass_text = (
            "[Script Info]\nTitle: Test\n\n"
            "[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n"
            "Dialogue: 0,0:00:02.50,0:00:05.25,Default,,0,0,0,,{\\i1}أهلاً وسهلاً\\Nسطر ثاني\n"
        )
        # Test ASS direct conversion
        vtt, srt, cues = stremio.subtitle_to_vtt(ass_text)
        self.assertEqual(cues, 1)
        self.assertIn("00:00:02.500 --> 00:00:05.250", vtt)
        self.assertIn("أهلاً وسهلاً\nسطر ثاني", vtt)
        self.assertNotIn("{\\i1}", vtt)
        self.assertIn("00:00:02,500 --> 00:00:05,250", srt)

        # Test gzipped UTF-8 BOM SRT via _decompress_body
        gz_bytes = gzip.compress("\ufeff1\n00:00:01,000 --> 00:00:02,000\nHello\n".encode("utf-8"))
        decompressed = stremio._decompress_body(gz_bytes, "gzip")
        self.assertIn(b"Hello", decompressed)

        # Test zipped SRT inside fetch_and_convert_subtitle
        buf = io.BytesIO()
        with zipfile.ZipFile(buf, "w") as zf:
            zf.writestr("movie.ar.srt", "1\n00:00:10,000 --> 00:00:12,000\nترجمة مضغوطة\n".encode("utf-8"))
        with mock.patch.object(stremio, "_http_fetch", return_value=(200, {}, buf.getvalue())):
            res = stremio.fetch_and_convert_subtitle("https://subs.test/ar.zip", lang="ar")
        self.assertTrue(res["ok"])
        self.assertIn("ترجمة مضغوطة", res["vtt"])

    def test_empty_subtitle_and_invalid_url_rejected(self):
        with mock.patch.object(stremio, "_http_fetch", return_value=(200, {}, b"<html>not a subtitle</html>")):
            res = stremio.fetch_and_convert_subtitle("https://subs.test/bad.srt", lang="ar")
        self.assertFalse(res["ok"])

        bad_scheme = stremio.fetch_and_convert_subtitle("file:///C:/sub.srt", lang="ar")
        self.assertFalse(bad_scheme["ok"])


class TestCatalogMetaSyncAndDetect(unittest.TestCase):
    def test_discover_shelves_order_and_search_dedup(self):
        addon = stremio.parse_manifest(
            {
                "id": "com.linvo.cinemeta",
                "name": "Cinemeta",
                "types": ["movie", "series"],
                "resources": ["catalog"],
                "catalogs": [
                    {"type": "movie", "id": "top", "name": "Top Movies", "extra": [{"name": "search"}]},
                    {"type": "movie", "id": "search_req", "name": "Hidden", "extra": [{"name": "search", "isRequired": True}]},
                    {"type": "series", "id": "top", "name": "Top Series", "extra": [{"name": "search"}]},
                ],
            },
            stremio.CINEMETA_MANIFEST_URL,
        )

        def fake_get_json(url: str, timeout: float = 15):
            if "/catalog/movie/top" in url:
                return {"metas": [{"id": "tt1", "type": "movie", "name": "Movie One"}, {"id": "tt2", "type": "movie", "name": "Shared"}]}
            if "/catalog/series/top" in url:
                return {"metas": [{"id": "tt2", "type": "movie", "name": "Shared"}, {"id": "tt3", "type": "series", "name": "Series One"}]}
            return {"metas": []}

        with mock.patch.object(stremio, "_http_get_json", side_effect=fake_get_json):
            shelves = stremio.fetch_discover_shelves([addon])
            self.assertEqual(len(shelves), 2)
            self.assertEqual([s["title"] for s in shelves], ["Top Movies", "Top Series"])

            results = stremio.search_catalogs_parallel([addon], "Shared")
            self.assertEqual([(r["type"], r["id"]) for r in results], [("movie", "tt1"), ("movie", "tt2"), ("series", "tt3")])

    def test_fetch_meta_sorts_videos_and_falls_back_to_cinemeta(self):
        def fake_get_json(url: str, timeout: float = 15):
            self.assertIn("v3-cinemeta.strem.io/meta/series/tt0903747.json", url)
            return {
                "meta": {
                    "id": "tt0903747",
                    "type": "series",
                    "name": "Breaking Bad",
                    "releaseInfo": "2008-2013",
                    "imdbRating": "9.5",
                    "videos": [
                        {"id": "tt0903747:2:1", "title": "Seven Thirty-Seven", "season": 2, "episode": 1},
                        {"id": "tt0903747:1:2", "title": "Cat's in the Bag...", "season": 1, "episode": 2},
                        {"id": "tt0903747:1:1", "title": "Pilot", "season": 1, "episode": 1},
                    ],
                }
            }

        with mock.patch.object(stremio, "_http_get_json", side_effect=fake_get_json):
            meta = stremio.fetch_meta([], "series", "tt0903747")

        self.assertEqual(meta["name"], "Breaking Bad")
        self.assertEqual(meta["seasons"], [1, 2])
        self.assertEqual([v["id"] for v in meta["videos"]], ["tt0903747:1:1", "tt0903747:1:2", "tt0903747:2:1"])

    def test_account_login_and_local_server_detection(self):
        def fake_post(url: str, payload: dict, timeout: float = 20):
            if url.endswith("/login"):
                return {"result": {"authKey": "KEY_XYZ"}}
            if url.endswith("/addonCollectionGet"):
                self.assertEqual(payload["authKey"], "KEY_XYZ")
                return {
                    "result": {
                        "addons": [
                            {
                                "transportUrl": "https://torrentio.strem.fun/manifest.json",
                                "manifest": {
                                    "id": "com.torrentio",
                                    "name": "Torrentio",
                                    "types": ["movie", "series"],
                                    "resources": ["stream"],
                                },
                            }
                        ]
                    }
                }
            raise AssertionError(f"Unexpected URL: {url}")

        with mock.patch.object(stremio, "_http_post_json", side_effect=fake_post):
            addons = stremio.login_and_fetch_user_addons("user@test.com", "pass1234")
        self.assertEqual(len(addons), 1)
        self.assertEqual(addons[0]["id"], "com.torrentio")

        with mock.patch.object(stremio, "_http_fetch", return_value=(200, {}, b'{"values":{}}')):
            det = stremio.detect_local_stremio_server()
            self.assertEqual(det, {"detected": True, "url": "http://127.0.0.1:11470"})

        with mock.patch.object(stremio, "_http_fetch", side_effect=OSError("refused")):
            det2 = stremio.detect_local_stremio_server()
            self.assertEqual(det2, {"detected": False, "url": ""})


class TestImdbResolver(unittest.TestCase):
    def setUp(self):
        stremio.clear_imdb_cache()

    def tearDown(self):
        stremio.clear_imdb_cache()

    def test_parse_media_title_variants(self):
        p1 = stremio.parse_media_title("AR | Breaking.Bad.S01E02.1080p.WEB-DL.x264-GRP.mkv")
        self.assertEqual(p1["cleanTitle"], "Breaking Bad")
        self.assertEqual(p1["season"], "1")
        self.assertEqual(p1["episode"], "2")
        self.assertTrue(p1["isSeriesHint"])

        p2 = stremio.parse_media_title("Game of Thrones 1x05 The Wolf and the Lion")
        self.assertEqual(p2["cleanTitle"], "Game of Thrones")
        self.assertEqual(p2["season"], "1")
        self.assertEqual(p2["episode"], "5")

        p3 = stremio.parse_media_title("Stranger Things الموسم 2 الحلقة 4")
        self.assertEqual(p3["cleanTitle"], "Stranger Things")
        self.assertEqual(p3["season"], "2")
        self.assertEqual(p3["episode"], "4")

        p4 = stremio.parse_media_title("EN - Dexter: Resurrection (2025) (US) — م2")
        self.assertEqual(p4["cleanTitle"], "Dexter: Resurrection")
        self.assertEqual(p4["year"], "2025")
        self.assertEqual(p4["season"], "2")

        p5 = stremio.parse_media_title("D:\\Movies\\The.Dark.Knight.2008.2160p.UHD.BluRay.HEVC.mkv")
        self.assertEqual(p5["cleanTitle"], "The Dark Knight")
        self.assertEqual(p5["year"], "2008")
        self.assertEqual(p5["season"], "")

        # Movie whose title itself is a year
        p6 = stremio.parse_media_title("1917 (2019) 1080p BluRay")
        self.assertEqual(p6["cleanTitle"], "1917")
        self.assertEqual(p6["year"], "2019")

    def test_resolve_scoring_caching_and_manual_override(self):
        calls = {"count": 0}

        def fake_get_json(url: str, timeout: float = 12):
            calls["count"] += 1
            if "/catalog/series/" in url:
                return {
                    "metas": [
                        {"id": "tt0903747", "type": "series", "name": "Breaking Bad", "releaseInfo": "2008-2013", "poster": "https://img/bb.jpg"},
                        {"id": "tt9999999", "type": "series", "name": "Breaking Bad Documentary", "releaseInfo": "2019"},
                    ]
                }
            return {
                "metas": [
                    {"id": "tt9243946", "type": "movie", "name": "El Camino: A Breaking Bad Movie", "releaseInfo": "2019"}
                ]
            }

        with mock.patch.object(stremio, "_http_get_json", side_effect=fake_get_json):
            res1 = stremio.resolve_imdb_target("EN - Breaking.Bad.S01E02.1080p.WEB-DL.mkv")
            self.assertEqual(res1["imdbId"], "tt0903747")
            self.assertEqual(res1["contentId"], "tt0903747:1:2")
            self.assertEqual(res1["type"], "series")
            self.assertEqual(res1["matchedTitle"], "Breaking Bad")
            first_calls = calls["count"]
            self.assertGreater(first_calls, 0)

            # Second identical call hits LRU cache -> zero extra HTTP calls
            res2 = stremio.resolve_imdb_target("Breaking Bad S01E02")
            self.assertEqual(res2["contentId"], "tt0903747:1:2")
            self.assertEqual(calls["count"], first_calls)

            # Manual override replaces cached result immediately
            override = stremio.cache_manual_imdb_selection(
                "Breaking Bad",
                "1",
                "2",
                {"imdbId": "tt3032476", "type": "series", "name": "Better Call Saul", "year": "2015"},
            )
            self.assertEqual(override["contentId"], "tt3032476:1:2")
            res3 = stremio.resolve_imdb_target("Breaking Bad", season="1", episode="2")
            self.assertEqual(res3["imdbId"], "tt3032476")
            self.assertEqual(res3["contentId"], "tt3032476:1:2")
            self.assertEqual(calls["count"], first_calls)

    def test_direct_imdb_id_passthrough(self):
        res = stremio.resolve_imdb_target("tt0903747:3:7")
        self.assertEqual(res["imdbId"], "tt0903747")
        self.assertEqual(res["contentId"], "tt0903747:3:7")
        self.assertEqual(res["type"], "series")
        self.assertEqual(res["season"], "3")
        self.assertEqual(res["episode"], "7")


if __name__ == "__main__":
    unittest.main()
