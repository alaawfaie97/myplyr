package com.myplyr.mobile;

import com.myplyr.mobile.e2e.harness.InMemorySharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import okhttp3.Request;

import static org.junit.Assert.*;

/**
 * Pure JVM unit tests for StremioModels, StremioStore, StremioClient, and StremioImdbResolver.
 */
public class StremioCoreTest {

    @Before
    public void setUp() {
        StremioImdbResolver.clearCache();
    }

    // =========================================================================
    // 1. URL Normalization & Resource URL Builder
    // =========================================================================

    @Test
    public void normalizeManifestUrl_handlesStremioScheme_missingManifest_torrentioConfig_andQueryParams() {
        assertEquals(
                "https://v3-cinemeta.strem.io/manifest.json",
                StremioClient.normalizeManifestUrl("stremio://v3-cinemeta.strem.io/manifest.json")
        );
        assertEquals(
                "https://v3-cinemeta.strem.io/manifest.json",
                StremioClient.normalizeManifestUrl("  https://v3-cinemeta.strem.io/  ")
        );
        assertEquals(
                "https://v3-cinemeta.strem.io/manifest.json",
                StremioClient.normalizeManifestUrl("stremio://https://v3-cinemeta.strem.io")
        );
        assertEquals(
                "http://127.0.0.1:7000/manifest.json",
                StremioClient.normalizeManifestUrl("stremio://http://127.0.0.1:7000")
        );

        String torrentio = "https://torrentio.strem.fun/providers=yts,eztv|sort=quality|realdebrid=XYZ123/manifest.json";
        assertEquals(torrentio, StremioClient.normalizeManifestUrl("stremio://torrentio.strem.fun/providers=yts,eztv|sort=quality|realdebrid=XYZ123/manifest.json"));
        assertEquals(
                "https://torrentio.strem.fun/providers=yts,eztv|sort=quality|realdebrid=XYZ123",
                StremioClient.extractBaseUrl(torrentio)
        );
        // Verify OkHttp accepts normalized Torrentio URL containing pipe config characters
        Request req = new Request.Builder().url(torrentio).build();
        assertNotNull(req.url());

        // Query-param manifest URL
        String withQuery = StremioClient.normalizeManifestUrl("https://addon.example.com/v1?apiKey=secret#top");
        assertEquals("https://addon.example.com/v1/manifest.json?apiKey=secret", withQuery);
        assertEquals("https://addon.example.com/v1?apiKey=secret", StremioClient.extractBaseUrl(withQuery));

        assertEquals("", StremioClient.normalizeManifestUrl(null));
        assertEquals("", StremioClient.normalizeManifestUrl("   "));
    }

    @Test
    public void buildResourceUrl_encodesSegmentsExtrasAndPreservesQueryParams() {
        assertEquals(
                "https://v3-cinemeta.strem.io/meta/movie/tt0133093.json",
                StremioClient.buildResourceUrl("https://v3-cinemeta.strem.io", "meta", "movie", "tt0133093", null)
        );
        assertEquals(
                "https://torrentio.strem.fun/sort=quality|realdebrid=KEY/stream/series/tt0903747%3A1%3A1.json",
                StremioClient.buildResourceUrl(
                        "https://torrentio.strem.fun/sort=quality|realdebrid=KEY",
                        "stream", "series", "tt0903747:1:1", null
                )
        );

        Map<String, String> catExtra = new LinkedHashMap<>();
        catExtra.put("genre", "Sci-Fi");
        catExtra.put("skip", "20");
        assertEquals(
                "https://v3-cinemeta.strem.io/catalog/movie/top/genre=Sci-Fi&skip=20.json",
                StremioClient.buildResourceUrl("https://v3-cinemeta.strem.io", "catalog", "movie", "top", catExtra)
        );

        Map<String, String> searchExtra = new LinkedHashMap<>();
        searchExtra.put("search", "Breaking Bad");
        assertEquals(
                "https://v3-cinemeta.strem.io/catalog/series/top/search=Breaking%20Bad.json",
                StremioClient.buildResourceUrl("https://v3-cinemeta.strem.io", "catalog", "series", "top", searchExtra)
        );

        Map<String, String> subExtra = new LinkedHashMap<>();
        subExtra.put("videoHash", "deadbeef12345678");
        subExtra.put("videoSize", "1450000000");
        subExtra.put("filename", "Breaking Bad S01E01.mkv");
        assertEquals(
                "https://opensubtitles-v3.strem.io/subtitles/series/tt0903747%3A1%3A1/videoHash=deadbeef12345678&videoSize=1450000000&filename=Breaking%20Bad%20S01E01.mkv.json",
                StremioClient.buildResourceUrl(
                        "https://opensubtitles-v3.strem.io",
                        "subtitles", "series", "tt0903747:1:1", subExtra
                )
        );

        // Query string attached to baseUrl must remain at the end after .json
        assertEquals(
                "https://addon.example.com/v1/stream/movie/tt0133093.json?token=abc",
                StremioClient.buildResourceUrl("https://addon.example.com/v1?token=abc", "stream", "movie", "tt0133093", null)
        );
    }

    // =========================================================================
    // 2. Manifest, ResourceRule, CatalogDef & Meta Parsing
    // =========================================================================

    @Test
    public void manifestParsing_supportsStringAndObjectResources_andModernPlusLegacyCatalogs() throws Exception {
        String manifestJson = "{\n"
                + "  \"id\": \"com.example.multi\",\n"
                + "  \"name\": \"Multi Addon\",\n"
                + "  \"version\": \"2.1.0\",\n"
                + "  \"description\": \"Test addon\",\n"
                + "  \"logo\": \"https://example.com/logo.png\",\n"
                + "  \"types\": [\"movie\", \"series\"],\n"
                + "  \"idPrefixes\": [\"tt\"],\n"
                + "  \"resources\": [\n"
                + "    \"catalog\",\n"
                + "    {\"name\": \"stream\", \"types\": [\"movie\"], \"idPrefixes\": [\"tt\", \"kitsu:\"]},\n"
                + "    {\"name\": \"subtitles\", \"types\": [\"movie\", \"series\"], \"idPrefixes\": [\"tt\"]}\n"
                + "  ],\n"
                + "  \"catalogs\": [\n"
                + "    {\n"
                + "      \"type\": \"movie\",\n"
                + "      \"id\": \"popular\",\n"
                + "      \"name\": \"Popular\",\n"
                + "      \"extra\": [\n"
                + "        {\"name\": \"search\", \"isRequired\": false},\n"
                + "        {\"name\": \"skip\"},\n"
                + "        {\"name\": \"genre\", \"options\": [\"Action\", \"Drama\"]}\n"
                + "      ]\n"
                + "    },\n"
                + "    {\n"
                + "      \"type\": \"series\",\n"
                + "      \"id\": \"search_only\",\n"
                + "      \"name\": \"Search Series\",\n"
                + "      \"extraSupported\": [\"search\", \"skip\"],\n"
                + "      \"extraRequired\": [\"search\"],\n"
                + "      \"genres\": [\"Sci-Fi\"]\n"
                + "    }\n"
                + "  ]\n"
                + "}";

        StremioModels.AddonManifest m = StremioModels.AddonManifest.fromJson(
                new JSONObject(manifestJson),
                "stremio://example.com/cfg=1/manifest.json",
                true
        );
        assertNotNull(m);
        assertEquals("com.example.multi", m.id);
        assertEquals("https://example.com/cfg=1/manifest.json", m.transportUrl);
        assertEquals("https://example.com/cfg=1", m.baseUrl);
        assertTrue(m.supportsCatalogs());
        assertTrue(m.supportsStreams());
        assertTrue(m.supportsSubtitles());
        assertFalse(m.supportsMeta());

        // Object resource rule specificity
        assertTrue(m.supportsResource("stream", "movie", "tt0133093"));
        assertTrue(m.supportsResource("stream", "movie", "kitsu:123"));
        assertFalse(m.supportsResource("stream", "series", "tt0903747:1:1")); // stream only supports movie
        assertFalse(m.supportsResource("stream", "movie", "tmdb:999"));      // wrong prefix
        assertTrue(m.supportsResource("subtitles", "series", "tt0903747:1:1"));
        assertFalse(m.supportsResource("subtitles", "series", "kitsu:123")); // subtitles only supports tt

        // Catalog checks
        assertEquals(2, m.catalogs.size());
        StremioModels.CatalogDef c0 = m.catalogs.get(0);
        assertTrue(c0.supportsSearch);
        assertFalse(c0.searchRequired);
        assertTrue(c0.supportsSkip);
        assertEquals(Arrays.asList("Action", "Drama"), c0.genres);

        StremioModels.CatalogDef c1 = m.catalogs.get(1);
        assertTrue(c1.supportsSearch);
        assertTrue(c1.searchRequired);
        assertTrue(c1.supportsSkip);
        assertEquals(Collections.singletonList("Sci-Fi"), c1.genres);

        // Round-trip serialization
        StremioModels.AddonManifest roundTrip = StremioModels.AddonManifest.fromJson(
                m.toJson(), m.transportUrl, m.enabled
        );
        assertNotNull(roundTrip);
        assertEquals(m.id, roundTrip.id);
        assertEquals(m.baseUrl, roundTrip.baseUrl);
        assertEquals(m.resources.size(), roundTrip.resources.size());
        assertEquals(m.catalogs.size(), roundTrip.catalogs.size());
        assertTrue(roundTrip.supportsResource("stream", "movie", "kitsu:42"));
    }

    @Test
    public void metaDetail_parsesSeasonsSortedDistinctAndEpisodesSortedAscending() throws Exception {
        String json = "{\n"
                + "  \"meta\": {\n"
                + "    \"id\": \"tt0903747\",\n"
                + "    \"type\": \"series\",\n"
                + "    \"name\": \"Breaking Bad\",\n"
                + "    \"releaseInfo\": \"2008-2013\",\n"
                + "    \"imdbRating\": \"9.5\",\n"
                + "    \"genres\": [\"Crime\", \"Drama\"],\n"
                + "    \"videos\": [\n"
                + "      {\"id\": \"tt0903747:2:2\", \"name\": \"Grilled\", \"season\": 2, \"episode\": 2},\n"
                + "      {\"id\": \"tt0903747:1:2\", \"title\": \"Cat's in the Bag\", \"season\": 1, \"episode\": 2},\n"
                + "      {\"id\": \"tt0903747:1:1\", \"name\": \"Pilot\", \"season\": 1, \"number\": 1, \"released\": \"2008-01-20T00:00:00.000Z\"},\n"
                + "      {\"id\": \"tt0903747:2:1\", \"title\": \"Seven Thirty-Seven\", \"season\": 2, \"episode\": 1}\n"
                + "    ]\n"
                + "  }\n"
                + "}";
        StremioModels.MetaDetail detail = StremioModels.MetaDetail.fromJson(new JSONObject(json));
        assertNotNull(detail);
        assertEquals("Breaking Bad", detail.name);
        assertEquals("2008", detail.extractYear());
        assertEquals(Arrays.asList(1, 2), detail.getSeasons());

        List<StremioModels.VideoEpisode> s1 = detail.getEpisodesForSeason(1);
        assertEquals(2, s1.size());
        assertEquals("Pilot", s1.get(0).title);
        assertEquals("S01E01", s1.get(0).shortCode());
        assertEquals("2008-01-20", s1.get(0).releasedDateShort());
        assertEquals("Cat's in the Bag", s1.get(1).title);
    }

    // =========================================================================
    // 3. StreamItem Parsing (Direct, Debrid Headers, Torrent, Magnet, Badges, Inline Subs)
    // =========================================================================

    @Test
    public void streamParsing_directDebridHeaders_torrentMagnet_qualityBadges_andInlineSubs() throws Exception {
        String directJson = "{\n"
                + "  \"name\": \"[RD+] Torrentio\\n4k DV HDR\",\n"
                + "  \"title\": \"Dune.Part.Two.2024.2160p.WEB-DL.DV.HDR10.mkv\\n💾 18.2 GB\",\n"
                + "  \"url\": \"https://cdn.debrid.example/stream/dune.mkv\",\n"
                + "  \"behaviorHints\": {\n"
                + "    \"filename\": \"Dune.Part.Two.2024.2160p.WEB-DL.mkv\",\n"
                + "    \"videoHash\": \"a1b2c3d4e5f60708\",\n"
                + "    \"videoSize\": 19542100000,\n"
                + "    \"bingeGroup\": \"torrentio-4k\",\n"
                + "    \"notWebReady\": true,\n"
                + "    \"proxyHeaders\": {\n"
                + "      \"request\": {\n"
                + "        \"Authorization\": \"Bearer tok123\",\n"
                + "        \"Referer\": \"https://debrid.example/\"\n"
                + "      }\n"
                + "    }\n"
                + "  },\n"
                + "  \"subtitles\": [\n"
                + "    {\"id\": \"sub1\", \"url\": \"https://subs.example/ar.srt\", \"lang\": \"ara\"},\n"
                + "    {\"id\": \"sub2\", \"url\": \"https://subs.example/en.srt\", \"lang\": \"eng\"}\n"
                + "  ]\n"
                + "}";

        StremioModels.StreamItem direct = StremioModels.StreamItem.fromJson(
                new JSONObject(directJson), "torrentio", "Torrentio"
        );
        assertNotNull(direct);
        assertTrue(direct.isDirectPlayable());
        assertFalse(direct.isTorrent());
        assertFalse(direct.isExternalOnly());
        assertEquals("Bearer tok123", direct.requestHeaders.get("Authorization"));
        assertEquals("https://debrid.example/", direct.requestHeaders.get("Referer"));
        assertEquals("a1b2c3d4e5f60708", direct.videoHash);
        assertEquals(19542100000L, direct.videoSize);
        assertTrue(direct.notWebReady);

        String badge = direct.extractQualityBadge();
        assertTrue(badge.contains("4K"));
        assertTrue(badge.contains("DV"));
        assertTrue(badge.contains("HDR"));
        assertTrue(badge.contains("Cached⚡"));

        // Inline subtitles round-trip
        assertEquals(2, direct.inlineSubtitles.size());
        assertTrue(direct.inlineSubtitles.get(0).isInline);
        assertTrue(direct.inlineSubtitles.get(0).isArabic());
        String serializedSubs = direct.inlineSubtitlesToJson();
        List<StremioModels.StremioSubtitle> restoredSubs = StremioModels.StreamItem.parseInlineSubtitlesJson(serializedSubs);
        assertEquals(2, restoredSubs.size());
        assertEquals("https://subs.example/ar.srt", restoredSubs.get(0).url);

        // Torrent stream
        String torrentJson = "{\n"
                + "  \"name\": \"Torrentio\\n1080p\",\n"
                + "  \"title\": \"Inception.2010.1080p.BluRay.x264.mkv\",\n"
                + "  \"infoHash\": \"ABCDEF1234567890ABCDEF1234567890ABCDEF12\",\n"
                + "  \"fileIdx\": 2,\n"
                + "  \"sources\": [\n"
                + "    \"tracker:udp://tracker.opentrackr.org:1337/announce\",\n"
                + "    \"tracker:http://tracker.example.com:80/announce\",\n"
                + "    \"dht:abcdef\"\n"
                + "  ]\n"
                + "}";
        StremioModels.StreamItem torrent = StremioModels.StreamItem.fromJson(
                new JSONObject(torrentJson), "torrentio", "Torrentio"
        );
        assertNotNull(torrent);
        assertFalse(torrent.isDirectPlayable());
        assertTrue(torrent.isTorrent());
        assertEquals(2, torrent.fileIdx);
        assertEquals("1080p · P2P", torrent.extractQualityBadge());
        String magnet = torrent.buildMagnetUri();
        assertTrue(magnet.startsWith("magnet:?xt=urn:btih:abcdef1234567890abcdef1234567890abcdef12"));
        assertTrue(magnet.contains("&tr=udp%3A%2F%2Ftracker.opentrackr.org%3A1337%2Fannounce"));
        assertTrue(magnet.contains("&tr=http%3A%2F%2Ftracker.example.com%3A80%2Fannounce"));
        assertFalse(magnet.contains("dht"));

        // YouTube & External
        StremioModels.StreamItem yt = StremioModels.StreamItem.fromJson(
                new JSONObject("{\"name\":\"Trailer\",\"ytId\":\"dQw4w9WgXcQ\"}"), "cinemeta", "Cinemeta"
        );
        assertNotNull(yt);
        assertTrue(yt.isYoutube());
        assertFalse(yt.isExternalOnly());

        StremioModels.StreamItem ext = StremioModels.StreamItem.fromJson(
                new JSONObject("{\"name\":\"Netflix\",\"externalUrl\":\"https://netflix.com/watch/123\"}"), "watchhub", "WatchHub"
        );
        assertNotNull(ext);
        assertTrue(ext.isExternalOnly());
    }

    // =========================================================================
    // 4. Subtitle Language Mapping, Deduplication & Arabic-First Sorting
    // =========================================================================

    @Test
    public void subtitles_normalizeLanguages_deduplicateAndSortArabicFirstPreservingAddonOrder() {
        StremioModels.StremioSubtitle arInline = new StremioModels.StremioSubtitle(
                "in1", "https://subs.example/shared-ar.srt", "ara", "stream", "Stream", "Inline AR", true
        );
        StremioModels.StremioSubtitle fr1 = new StremioModels.StremioSubtitle(
                "f1", "https://subs.example/fr.srt", "fre", "osv3", "OpenSubtitles v3", "", false
        );
        StremioModels.StremioSubtitle en1 = new StremioModels.StremioSubtitle(
                "e1", "https://subs.example/en1.srt", "eng", "osv3", "OpenSubtitles v3", "", false
        );
        StremioModels.StremioSubtitle arDup = new StremioModels.StremioSubtitle(
                "a_dup", "https://subs.example/shared-ar.srt", "ar", "osv3", "OpenSubtitles v3", "", false
        );
        StremioModels.StremioSubtitle arAddon1 = new StremioModels.StremioSubtitle(
                "a1", "https://subs.example/ar1.srt", "arabic", "osv3", "OpenSubtitles v3", "", false
        );
        StremioModels.StremioSubtitle en2 = new StremioModels.StremioSubtitle(
                "e2", "https://subs.example/en2.srt", "en-US", "pro", "OpenSubtitles Pro", "", false
        );
        StremioModels.StremioSubtitle arAddon2 = new StremioModels.StremioSubtitle(
                "a2", "https://subs.example/ar2.srt", "ar-SA", "pro", "OpenSubtitles Pro", "", false
        );

        assertEquals("ar", arInline.normalizedLangCode());
        assertEquals("العربية", arInline.displayLanguageArabic());
        assertEquals("en", en2.normalizedLangCode());
        assertEquals("الإنجليزية", en2.displayLanguageArabic());
        assertEquals("fr", fr1.normalizedLangCode());
        assertEquals("الفرنسية", fr1.displayLanguageArabic());

        List<StremioModels.StremioSubtitle> sorted = StremioClient.mergeAndSortSubtitles(
                Collections.singletonList(arInline),
                Arrays.asList(fr1, en1, arDup, arAddon1, en2, arAddon2)
        );

        // 7 inputs minus 1 duplicate URL = 6
        assertEquals(6, sorted.size());
        // Arabic first in exact priority order (inline -> osv3 -> pro)
        assertEquals("https://subs.example/shared-ar.srt", sorted.get(0).url);
        assertTrue(sorted.get(0).isInline);
        assertEquals("https://subs.example/ar1.srt", sorted.get(1).url);
        assertEquals("https://subs.example/ar2.srt", sorted.get(2).url);
        // English next in addon order (osv3 -> pro)
        assertEquals("https://subs.example/en1.srt", sorted.get(3).url);
        assertEquals("https://subs.example/en2.srt", sorted.get(4).url);
        // Other languages last
        assertEquals("https://subs.example/fr.srt", sorted.get(5).url);
    }

    @Test
    public void subtitleContentValidation_andAddonCollectionParsing() throws Exception {
        assertTrue(StremioClient.isValidSubtitleContent("1\n00:00:01,000 --> 00:00:04,000\nمرحباً بكم"));
        assertTrue(StremioClient.isValidSubtitleContent("WEBVTT\n\n00:00:01.000 --> 00:00:03.000\nHello"));
        assertTrue(StremioClient.isValidSubtitleContent("[Script Info]\nTitle: Test\n[V4+ Styles]\nDialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,Hi"));
        assertFalse(StremioClient.isValidSubtitleContent("<!DOCTYPE html><html><body>404 Not Found</body></html>"));
        assertFalse(StremioClient.isValidSubtitleContent("   "));

        assertEquals(".vtt", StremioClient.detectSubtitleExtension("https://x.com/s.vtt?a=1", "", "WEBVTT\n"));
        assertEquals(".ass", StremioClient.detectSubtitleExtension("https://x.com/s", "", "[Script Info]\n[V4+ Styles]\nDialogue: x"));
        assertEquals(".srt", StremioClient.detectSubtitleExtension("https://x.com/s.srt", "", "1\n00:00:01,000 --> 00:00:02,000\nHi"));

        String colJson = "{\n"
                + "  \"result\": {\n"
                + "    \"addons\": [\n"
                + "      {\n"
                + "        \"transportUrl\": \"https://torrentio.strem.fun/sort=quality/manifest.json\",\n"
                + "        \"manifest\": {\n"
                + "          \"id\": \"com.stremio.torrentio.addon\",\n"
                + "          \"name\": \"Torrentio\",\n"
                + "          \"version\": \"0.0.14\",\n"
                + "          \"resources\": [\"stream\"],\n"
                + "          \"types\": [\"movie\", \"series\"],\n"
                + "          \"idPrefixes\": [\"tt\"]\n"
                + "        }\n"
                + "      }\n"
                + "    ]\n"
                + "  }\n"
                + "}";
        List<StremioModels.AddonManifest> synced = StremioClient.parseAddonCollectionResponse(colJson);
        assertEquals(1, synced.size());
        assertEquals("Torrentio", synced.get(0).name);
        assertEquals("https://torrentio.strem.fun/sort=quality", synced.get(0).baseUrl);

        try {
            StremioClient.parseAddonCollectionResponse("{\"error\":{\"code\":1,\"message\":\"Wrong email or password\"}}");
            fail("Expected IOException on Stremio API error");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Wrong email or password"));
        }
    }

    // =========================================================================
    // 5. StremioStore Defaults, CRUD, Reorder, Library, Settings & Export/Import
    // =========================================================================

    @Test
    public void store_seedsDefaults_supportsCrudReorderLibrarySettingsAndBackupRoundTrip() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        StremioStore store = StremioStore.createForTesting(prefs);

        // Pre-seeded defaults: Cinemeta + OpenSubtitles v3
        List<StremioModels.AddonManifest> defaults = store.getAddons();
        assertEquals(2, defaults.size());
        assertEquals(StremioStore.CINEMETA_MANIFEST_URL, defaults.get(0).transportUrl);
        assertEquals(StremioStore.OPENSUBTITLES_V3_MANIFEST_URL, defaults.get(1).transportUrl);
        assertTrue(defaults.get(0).supportsCatalogs());
        assertTrue(defaults.get(1).supportsSubtitles());
        assertFalse(StremioStore.getCuratedPresets().isEmpty());

        // Add custom stream addon
        StremioModels.AddonManifest custom = new StremioModels.AddonManifest(
                "com.test.streams", "Test Streams", "1.0.0", "Desc", "",
                "https://streams.example.com/cfg=1/manifest.json", null,
                Arrays.asList("movie", "series"), Collections.singletonList("tt"),
                Collections.singletonList(new StremioModels.ResourceRule("stream", null, null)),
                Collections.emptyList(), true, false
        );
        store.addOrUpdateAddon(custom);
        assertEquals(3, store.getAddons().size());
        assertTrue(store.hasEnabledStreamAddon());

        // Disable & re-enable
        assertTrue(store.setAddonEnabled(custom.transportUrl, false));
        assertEquals(2, store.getEnabledAddons().size());
        assertFalse(store.hasEnabledStreamAddon());
        assertTrue(store.setAddonEnabled(custom.transportUrl, true));

        // Reorder priority (move custom from index 2 to index 0)
        assertTrue(store.moveAddon(2, 0));
        assertEquals("com.test.streams", store.getAddons().get(0).id);

        // Library watchlist
        StremioModels.MetaPreview movie = new StremioModels.MetaPreview(
                "tt1375666", "movie", "Inception", "https://img/p.jpg", "", "", "", "2010", "8.8",
                Collections.singletonList("Sci-Fi"), "com.linvo.cinemeta"
        );
        assertFalse(store.isInLibrary("movie", "tt1375666"));
        assertTrue(store.toggleLibrary(movie));
        assertTrue(store.isInLibrary("movie", "tt1375666"));
        assertEquals(1, store.getLibrary().size());

        // Settings
        store.setStreamingServerUrl("http://192.168.1.50:11470///");
        assertEquals("http://192.168.1.50:11470", store.getStreamingServerUrl());
        store.setP2pEnabled(false);
        assertFalse(store.isP2pEnabled());
        store.setPreferredSubLang("eng");
        assertEquals("en", store.getPreferredSubLang());
        store.setAutoFetchSubsEnabled(false);
        assertFalse(store.isAutoFetchSubsEnabled());
        store.setAccountEmail("user@example.com");
        assertEquals("user@example.com", store.getAccountEmail());

        // Export & import into a fresh store (replace mode)
        JSONObject exported = store.exportJson();
        StremioStore restoredStore = StremioStore.createForTesting(new InMemorySharedPreferences());
        int importedCount = restoredStore.importJson(exported, false);
        assertTrue(importedCount >= 4);
        assertEquals(3, restoredStore.getAddons().size());
        assertEquals("com.test.streams", restoredStore.getAddons().get(0).id);
        assertTrue(restoredStore.isInLibrary("movie", "tt1375666"));
        assertEquals("http://192.168.1.50:11470", restoredStore.getStreamingServerUrl());
        assertFalse(restoredStore.isP2pEnabled());
        assertEquals("en", restoredStore.getPreferredSubLang());
        assertEquals("user@example.com", restoredStore.getAccountEmail());

        // Null-safe backward-compat import
        assertEquals(0, restoredStore.importJson(null, true));

        // Remove addon & toggle library off
        assertTrue(store.removeAddon(custom.transportUrl));
        assertEquals(2, store.getAddons().size());
        assertFalse(store.toggleLibrary(movie));
        assertFalse(store.isInLibrary("movie", "tt1375666"));
    }

    // =========================================================================
    // 6. StremioImdbResolver Title Parsing, Scoring & Cache
    // =========================================================================

    @Test
    public void imdbResolver_parsesMessyIptvAndLocalTitles_formatsContentId_andScoresCandidates() {
        // IPTV series title
        StremioImdbResolver.ParsedQuery qSeries = StremioImdbResolver.parseTitleForSearch(
                "[AR] NETFLIX - Breaking.Bad.S02E05.1080p.WEB-DL.x265.mkv", null, 0, 0
        );
        assertTrue(qSeries.isSeries);
        assertEquals(2, qSeries.season);
        assertEquals(5, qSeries.episode);
        assertEquals("Breaking Bad", qSeries.cleanTitle);
        assertEquals("tt0903747:2:5", StremioImdbResolver.formatContentId("tt0903747", "series", 2, 5));

        // Movie with release year and scene tags
        StremioImdbResolver.ParsedQuery qMovie = StremioImdbResolver.parseTitleForSearch(
                "Inception.2010.1080p.BluRay.x264.AAC.mkv", null, 0, 0
        );
        assertFalse(qMovie.isSeries);
        assertEquals("Inception", qMovie.cleanTitle);
        assertEquals("2010", qMovie.extractedYear);
        assertEquals("tt1375666", StremioImdbResolver.formatContentId("tt1375666", "movie", 0, 0));

        // Numeric title with year must keep movie title "1917"
        StremioImdbResolver.ParsedQuery q1917 = StremioImdbResolver.parseTitleForSearch(
                "1917 (2019) 2160p HDR.mkv", null, 0, 0
        );
        assertEquals("1917", q1917.cleanTitle);
        assertEquals("2019", q1917.extractedYear);

        // Candidate scoring prefers exact title + year + type + tt prefix
        StremioModels.MetaPreview wrongYear = new StremioModels.MetaPreview(
                "tt9999999", "movie", "Dune", "", "", "", "", "1984", "6.3", null, ""
        );
        StremioModels.MetaPreview rightMovie = new StremioModels.MetaPreview(
                "tt1160419", "movie", "Dune", "https://p", "", "", "", "2021", "8.0", null, ""
        );
        StremioModels.MetaPreview seriesItem = new StremioModels.MetaPreview(
                "tt0142032", "series", "Dune", "", "", "", "", "2000", "7.0", null, ""
        );
        StremioImdbResolver.ParsedQuery qDune = StremioImdbResolver.parseTitleForSearch("Dune (2021) 1080p.mkv", null, 0, 0);
        StremioModels.MetaPreview chosen = StremioImdbResolver.selectBestCandidate(
                qDune, Arrays.asList(wrongYear, seriesItem, rightMovie)
        );
        assertNotNull(chosen);
        assertEquals("tt1160419", chosen.id);

        // Direct IMDb ID fast-path + LRU cache hit
        StremioImdbResolver.ResolvedTarget direct = StremioImdbResolver.resolve("Breaking Bad tt0903747:1:3");
        assertNotNull(direct);
        assertEquals("tt0903747", direct.imdbId);
        assertEquals("tt0903747:1:3", direct.contentId);
        assertEquals("series", direct.type);
        assertEquals(1, direct.season);
        assertEquals(3, direct.episode);
        assertTrue(direct.displayBadge().contains("S01E03"));
        assertTrue(direct.displayBadge().contains("tt0903747"));

        // Manual override + cache persistence
        StremioImdbResolver.ResolvedTarget updated = direct.withSelectedCandidate(rightMovie, 0, 0);
        assertEquals("tt1160419", updated.contentId);
        assertEquals("movie", updated.type);
        StremioImdbResolver.cacheManualSelection("My Custom Video", null, 0, 0, updated);
        StremioImdbResolver.ResolvedTarget cached = StremioImdbResolver.getCached("My Custom Video", null, 0, 0);
        assertNotNull(cached);
        assertEquals("tt1160419", cached.imdbId);
    }
}
