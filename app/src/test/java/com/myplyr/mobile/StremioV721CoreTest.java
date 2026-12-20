package com.myplyr.mobile;

import android.content.Context;

import androidx.annotation.NonNull;

import com.myplyr.mobile.e2e.harness.InMemorySharedPreferences;
import com.myplyr.mobile.e2e.harness.MockContextFactory;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/**
 * Pure JVM unit tests for MyPlyr Android v7.21.0 core features:
 * - Stream seeders/resolution/Debrid helpers & StreamFilter
 * - ContinueWatchingItem & StremioStore CRUD/disableAddonsByUrls/torrentCacheMaxMb/backup
 * - StremioClient health checks (ok/slow/dead/deprecated), findNextEpisode, pickBingeStream, loopback detection
 * - StremioTorrentStreamer cache budget pruning & active-session protection
 * - Cross-device MYPLYR_SYNC_V1 LanSyncServer + LanSyncClient (401 PIN rejection, pull/push/merge, QR encoder)
 * - TraktClient OAuth device flow, watched sync, markWatched, and JSON parsers
 */
public class StremioV721CoreTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @After
    public void tearDown() {
        StremioTorrentStreamer.setMaxCacheMb(StremioTorrentStreamer.DEFAULT_MAX_CACHE_MB);
        MockContextFactory.reset();
        HistoryStore.__testReset();
    }

    // =========================================================================
    // 1. StremioModels: Extras, Seeders, Resolution, Debrid, StreamFilter
    // =========================================================================

    @Test
    public void models_intentExtras_seeders_resolution_debrid_andStreamFilter() {
        assertEquals("stremio_binge_group", StremioModels.EXTRA_STREMIO_BINGE_GROUP);
        assertEquals("stremio_resume_ms", StremioModels.EXTRA_STREMIO_RESUME_MS);
        assertEquals("stremio_next_id", StremioModels.EXTRA_STREMIO_NEXT_ID);
        assertEquals("stremio_next_title", StremioModels.EXTRA_STREMIO_NEXT_TITLE);
        assertEquals("stremio_next_season", StremioModels.EXTRA_STREMIO_NEXT_SEASON);
        assertEquals("stremio_next_episode", StremioModels.EXTRA_STREMIO_NEXT_EPISODE);

        StremioModels.StreamItem s4kDebrid = new StremioModels.StreamItem(
                "[RD+] Torrentio\n4k HDR",
                "Dune.2024.2160p.WEB-DL.mkv\n👤 142 💾 18 GB",
                "", "https://cdn.debrid.example/dune.mkv", "", "",
                "", -1, null, "Dune.2024.2160p.mkv", "", 0L, "rd-4k",
                false, null, null, "torrentio", "Torrentio"
        );
        StremioModels.StreamItem s1080HighSeeds = new StremioModels.StreamItem(
                "Torrentio\n1080p",
                "Dune.2024.1080p.BluRay.mkv\n🌱 1,250 💾 4.2 GB",
                "", "", "", "",
                "0123456789abcdef0123456789abcdef01234567", 0, null, "", "", 0L, "p2p-1080",
                false, null, null, "torrentio", "Torrentio"
        );
        StremioModels.StreamItem s720Words = new StremioModels.StreamItem(
                "MediaFusion 720p",
                "Dune.S01E02.720p.mkv",
                "Seeds: 87 | Size: 1.4 GB", "", "", "",
                "abcdef0123456789abcdef0123456789abcdef01", 0, null, "", "", 0L, "",
                false, null, null, "mediafusion", "MediaFusion"
        );
        StremioModels.StreamItem s480Short = new StremioModels.StreamItem(
                "Comet 480p",
                "Dune.480p.x264 | S: 312",
                "", "", "", "",
                "fedcba9876543210fedcba9876543210fedcba98", 0, null, "", "", 0L, "",
                false, null, null, "comet", "Comet"
        );
        StremioModels.StreamItem sNoSeedsTbCached = new StremioModels.StreamItem(
                "[TB+] Jackettio",
                "Dune.S01E05.mkv",
                "", "", "", "",
                "1111111111111111111111111111111111111111", 0, null, "", "", 0L, "",
                false, null, null, "jackettio", "Jackettio"
        );

        // Seeders extraction
        assertEquals(142, s4kDebrid.extractSeeders());
        assertEquals(1250, s1080HighSeeds.extractSeeders());
        assertEquals(87, s720Words.extractSeeders());
        assertEquals(312, s480Short.extractSeeders());
        assertEquals(0, sNoSeedsTbCached.extractSeeders()); // must NOT confuse S01E05

        // Resolution extraction
        assertEquals("4k", s4kDebrid.extractResolution());
        assertEquals("1080p", s1080HighSeeds.extractResolution());
        assertEquals("720p", s720Words.extractResolution());
        assertEquals("480p", s480Short.extractResolution());
        assertEquals("", sNoSeedsTbCached.extractResolution());

        // Debrid / direct detection
        assertTrue(s4kDebrid.isDebridOrDirect());
        assertTrue(sNoSeedsTbCached.isDebridOrDirect()); // [TB+] marker
        assertFalse(s1080HighSeeds.isDebridOrDirect());
        assertFalse(s720Words.isDebridOrDirect());

        // filterAndSortStreams
        List<StremioModels.StreamItem> all = Arrays.asList(
                s4kDebrid, s1080HighSeeds, s720Words, s480Short, sNoSeedsTbCached
        );
        assertEquals(5, StremioModels.filterAndSortStreams(all, StremioModels.StreamFilter.ALL).size());

        List<StremioModels.StreamItem> only4k = StremioModels.filterAndSortStreams(all, StremioModels.StreamFilter.UHD_4K);
        assertEquals(1, only4k.size());
        assertSame(s4kDebrid, only4k.get(0));

        List<StremioModels.StreamItem> only1080 = StremioModels.filterAndSortStreams(all, StremioModels.StreamFilter.FHD_1080P);
        assertEquals(1, only1080.size());
        assertSame(s1080HighSeeds, only1080.get(0));

        List<StremioModels.StreamItem> debrid = StremioModels.filterAndSortStreams(all, StremioModels.StreamFilter.DEBRID_DIRECT);
        assertEquals(2, debrid.size());
        assertSame(s4kDebrid, debrid.get(0));
        assertSame(sNoSeedsTbCached, debrid.get(1));

        List<StremioModels.StreamItem> bySeeders = StremioModels.filterAndSortStreams(all, StremioModels.StreamFilter.MOST_SEEDERS);
        assertEquals(5, bySeeders.size());
        assertEquals(1250, bySeeders.get(0).extractSeeders());
        assertEquals(312, bySeeders.get(1).extractSeeders());
        assertEquals(142, bySeeders.get(2).extractSeeders());
        assertEquals(87, bySeeders.get(3).extractSeeders());
        assertEquals(0, bySeeders.get(4).extractSeeders());
    }

    // =========================================================================
    // 2. ContinueWatchingItem & StremioStore v7.21.0 Additions
    // =========================================================================

    @Test
    public void continueWatching_andStoreCrud_disableDead_cacheSetting_andExportImport() throws Exception {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        StremioStore store = StremioStore.createForTesting(prefs);

        // Add 2 custom addons and disable one by URL (case/scheme normalized)
        StremioModels.AddonManifest a1 = new StremioModels.AddonManifest(
                "addon.dead1", "Dead One", "1.0", "", "",
                "https://dead1.example/manifest.json", null,
                Collections.singletonList("movie"), Collections.singletonList("tt"),
                Collections.singletonList(new StremioModels.ResourceRule("stream", null, null)),
                Collections.emptyList(), true, false
        );
        StremioModels.AddonManifest a2 = new StremioModels.AddonManifest(
                "addon.alive", "Alive One", "1.0", "", "",
                "https://alive.example/manifest.json", null,
                Collections.singletonList("movie"), Collections.singletonList("tt"),
                Collections.singletonList(new StremioModels.ResourceRule("stream", null, null)),
                Collections.emptyList(), true, false
        );
        store.addOrUpdateAddon(a1);
        store.addOrUpdateAddon(a2);

        int disabled = store.disableAddonsByUrls(Arrays.asList(
                "stremio://DEAD1.EXAMPLE/manifest.json",
                "https://nonexistent.example/manifest.json"
        ));
        assertEquals(1, disabled);
        // Repeating returns 0 because already disabled
        assertEquals(0, store.disableAddonsByUrls(Collections.singletonList("https://dead1.example/manifest.json")));

        // Torrent cache max MB default & clamping
        assertEquals(2048, store.getTorrentCacheMaxMb());
        store.setTorrentCacheMaxMb(50);
        assertEquals(256, store.getTorrentCacheMaxMb());
        store.setTorrentCacheMaxMb(99999);
        assertEquals(16384, store.getTorrentCacheMaxMb());
        store.setTorrentCacheMaxMb(4096);
        assertEquals(4096, store.getTorrentCacheMaxMb());

        // Continue Watching CRUD: newest first, upsert updates, cap at 60
        StremioModels.ContinueWatchingItem cw1 = new StremioModels.ContinueWatchingItem(
                "tt0903747:1:2", "", "series", "Breaking Bad", "https://img/bb.jpg",
                1, 2, 1_500_000L, 3_000_000L, "torrentio-1080p", "[RD+] 1080p", 1000L
        );
        assertEquals("tt0903747", cw1.imdbId);
        assertEquals(50, cw1.progressPercent());
        assertEquals("S01E02", cw1.shortEpisodeCode());

        // Cross-device Desktop JSON format (seconds pos/dur + updatedAt without posMs/durMs)
        JSONObject desktopCwJson = new JSONObject()
                .put("stremioId", "tt1375666")
                .put("imdbId", "tt1375666")
                .put("type", "movie")
                .put("title", "Inception")
                .put("poster", "https://img/inc.jpg")
                .put("season", 0)
                .put("episode", 0)
                .put("pos", 1800.5)
                .put("dur", 7200.0)
                .put("bingeGroup", "rd-4k")
                .put("streamName", "4K HDR")
                .put("updatedAt", 2000L);
        StremioModels.ContinueWatchingItem cwFromPc = StremioModels.ContinueWatchingItem.fromJson(desktopCwJson);
        assertNotNull(cwFromPc);
        assertEquals(1_800_500L, cwFromPc.posMs);
        assertEquals(7_200_000L, cwFromPc.durMs);
        assertEquals(25, cwFromPc.progressPercent());
        assertEquals(2000L, cwFromPc.updatedAtMs);

        store.upsertContinueWatching(cw1);
        store.upsertContinueWatching(cwFromPc);
        List<StremioModels.ContinueWatchingItem> list = store.getContinueWatching();
        assertEquals(2, list.size());
        assertEquals("tt1375666", list.get(0).stremioId); // newest first
        assertEquals("tt0903747:1:2", list.get(1).stremioId);

        // Export & import into fresh store preserves continueWatching + torrentCacheMaxMb
        JSONObject exported = store.exportJson();
        StremioStore restored = StremioStore.createForTesting(new InMemorySharedPreferences());
        restored.importJson(exported, false);
        assertEquals(4096, restored.getTorrentCacheMaxMb());
        assertEquals(2, restored.getContinueWatching().size());
        assertEquals("tt1375666", restored.getContinueWatching().get(0).stremioId);

        // Remove & cap at 60
        assertTrue(store.removeContinueWatching("tt1375666"));
        assertFalse(store.removeContinueWatching("tt1375666"));
        for (int i = 0; i < 65; i++) {
            store.upsertContinueWatching(new StremioModels.ContinueWatchingItem(
                    "tt" + (1000000 + i), "", "movie", "Movie " + i, "",
                    0, 0, 60_000L, 600_000L, "", "", 10_000L + i
            ));
        }
        List<StremioModels.ContinueWatchingItem> capped = store.getContinueWatching();
        assertEquals(60, capped.size());
        assertEquals("tt1000064", capped.get(0).stremioId);
    }

    // =========================================================================
    // 3. StremioClient: findNextEpisode, pickBingeStream, loopback, checkAddonsHealth
    // =========================================================================

    @Test
    public void stremioClient_findNextEpisode_pickBingeStream_andLoopbackCheck() {
        assertTrue(StremioClient.isLoopbackUrl("http://127.0.0.1:7000/manifest.json"));
        assertTrue(StremioClient.isLoopbackUrl("http://localhost:11470/manifest.json"));
        assertTrue(StremioClient.isLoopbackUrl("http://[::1]:7000/manifest.json"));
        assertFalse(StremioClient.isLoopbackUrl("https://v3-cinemeta.strem.io/manifest.json"));
        assertFalse(StremioClient.isLoopbackUrl(null));

        StremioModels.MetaDetail series = new StremioModels.MetaDetail(
                "tt0903747", "series", "Breaking Bad", "", "", "", "", "2008", "9.5", "",
                null, null, null, "",
                Arrays.asList(
                        new StremioModels.VideoEpisode("tt0903747:1:1", "Pilot", 1, 1, "", "", ""),
                        new StremioModels.VideoEpisode("tt0903747:1:2", "Cat's in the Bag", 1, 2, "", "", ""),
                        new StremioModels.VideoEpisode("tt0903747:2:1", "Seven Thirty-Seven", 2, 1, "", "", "")
                )
        );
        StremioModels.VideoEpisode next1 = StremioClient.findNextEpisode(series, 1, 1);
        assertNotNull(next1);
        assertEquals("tt0903747:1:2", next1.id);

        StremioModels.VideoEpisode nextRollover = StremioClient.findNextEpisode(series, 1, 2);
        assertNotNull(nextRollover);
        assertEquals("tt0903747:2:1", nextRollover.id);

        assertNull(StremioClient.findNextEpisode(series, 2, 1));

        // pickBingeStream tiers
        StremioModels.StreamItem externalOnly = new StremioModels.StreamItem(
                "Netflix", "", "", "", "https://netflix.com/1", "", "", -1, null,
                "", "", 0L, "group-a", false, null, null, "watchhub", "WatchHub"
        );
        StremioModels.StreamItem torrent1080 = new StremioModels.StreamItem(
                "Torrentio 1080p", "👤 90", "", "", "", "",
                "0123456789abcdef0123456789abcdef01234567", 0, null, "", "", 0L, "group-p2p",
                false, null, null, "torrentio", "Torrentio"
        );
        StremioModels.StreamItem debrid4k = new StremioModels.StreamItem(
                "[RD+] Comet 4K", "", "", "https://rd.example/ep2.mkv", "", "",
                "", -1, null, "", "", 0L, "comet-4k",
                false, null, null, "comet", "Comet"
        );
        StremioModels.StreamItem debrid1080 = new StremioModels.StreamItem(
                "[RD+] Torrentio 1080p", "", "", "https://rd.example/ep2_1080.mkv", "", "",
                "", -1, null, "", "", 0L, "torrentio-1080",
                false, null, null, "torrentio", "Torrentio"
        );

        List<StremioModels.StreamItem> list = Arrays.asList(externalOnly, torrent1080, debrid4k, debrid1080);

        // Exact bingeGroup wins
        assertSame(debrid4k, StremioClient.pickBingeStream(list, "comet-4k", "torrentio", "1080p"));
        // AddonId + resolution fallback when bingeGroup absent
        assertSame(debrid1080, StremioClient.pickBingeStream(list, "missing-group", "torrentio", "1080p"));
        // Resolution fallback when addonId absent
        assertSame(debrid4k, StremioClient.pickBingeStream(list, null, "other", "4k"));
        // External-only list returns null
        assertNull(StremioClient.pickBingeStream(Collections.singletonList(externalOnly), "group-a", "watchhub", null));
    }

    @Test
    public void stremioClient_checkAddonsHealth_classifiesOkSlowDeprecatedDeadInOrder() throws Exception {
        try (MockHttpServer mock = new MockHttpServer((method, path, headers, body) -> {
            if ("/ok/manifest.json".equals(path)) {
                return MockHttpResponse.json(200, "{\"id\":\"ok.id\",\"name\":\"Fast Addon\",\"version\":\"1.0\"}");
            }
            if ("/slow/manifest.json".equals(path)) {
                try {
                    Thread.sleep(90L);
                } catch (InterruptedException ignored) {
                }
                return MockHttpResponse.json(200, "{\"id\":\"slow.id\",\"name\":\"Slow Addon\",\"version\":\"1.0\"}");
            }
            if ("/gone/manifest.json".equals(path)) {
                return MockHttpResponse.json(410, "{\"error\":\"Gone\"}");
            }
            if ("/dep/manifest.json".equals(path)) {
                return MockHttpResponse.json(200, "{\"id\":\"dep.id\",\"name\":\"Old Addon\",\"description\":\"This addon is deprecated and shut down\"}");
            }
            if ("/err/manifest.json".equals(path)) {
                return MockHttpResponse.json(503, "Service Unavailable");
            }
            return MockHttpResponse.json(200, "not-valid-json");
        })) {
            mock.start();
            String base = "http://127.0.0.1:" + mock.port;
            List<StremioModels.AddonManifest> addons = Arrays.asList(
                    dummyAddon("ok.id", "Fast", base + "/ok/manifest.json"),
                    dummyAddon("slow.id", "Slow", base + "/slow/manifest.json"),
                    dummyAddon("gone.id", "Gone", base + "/gone/manifest.json"),
                    dummyAddon("dep.id", "Dep", base + "/dep/manifest.json"),
                    dummyAddon("err.id", "Err", base + "/err/manifest.json"),
                    dummyAddon("badjson.id", "BadJson", base + "/badjson/manifest.json")
            );

            List<StremioModels.AddonHealthResult> results = StremioClient.checkAddonsHealth(addons, 45L);
            assertEquals(6, results.size());

            // Exact manifest order preserved
            assertEquals("ok.id", results.get(0).addonId);
            assertEquals(StremioModels.AddonHealthResult.STATUS_OK, results.get(0).status);
            assertFalse(results.get(0).isUnhealthy());

            assertEquals("slow.id", results.get(1).addonId);
            assertEquals(StremioModels.AddonHealthResult.STATUS_SLOW, results.get(1).status);
            assertTrue(results.get(1).latencyMs >= 45L);

            assertEquals("gone.id", results.get(2).addonId);
            assertEquals(StremioModels.AddonHealthResult.STATUS_DEPRECATED, results.get(2).status);
            assertTrue(results.get(2).isUnhealthy());

            assertEquals("dep.id", results.get(3).addonId);
            assertEquals(StremioModels.AddonHealthResult.STATUS_DEPRECATED, results.get(3).status);

            assertEquals("err.id", results.get(4).addonId);
            assertEquals(StremioModels.AddonHealthResult.STATUS_DEAD, results.get(4).status);
            assertTrue(results.get(4).isUnhealthy());

            assertEquals("badjson.id", results.get(5).addonId);
            assertEquals(StremioModels.AddonHealthResult.STATUS_DEAD, results.get(5).status);
        }
    }

    // =========================================================================
    // 4. StremioTorrentStreamer Cache Budget & Active-Session Protection
    // =========================================================================

    @Test
    public void torrentStreamer_cacheConfig_pruneBudget_andActiveSessionProtection() throws Exception {
        StremioTorrentStreamer.setMaxCacheMb(100);
        assertEquals(256, StremioTorrentStreamer.getMaxCacheMb());
        StremioTorrentStreamer.setMaxCacheMb(99999);
        assertEquals(16384, StremioTorrentStreamer.getMaxCacheMb());
        StremioTorrentStreamer.setMaxCacheMb(1024);
        assertEquals(1024, StremioTorrentStreamer.getMaxCacheMb());
        assertEquals(1024L * 1024L * 1024L, StremioTorrentStreamer.getMaxCacheBytes());

        File root = tempFolder.newFolder("stremio_torrents");
        File oldDir = new File(root, "hash_old_1");
        File midDir = new File(root, "hash_mid_2");
        File activeDir = new File(root, "hash_active_3");
        assertTrue(oldDir.mkdirs() && midDir.mkdirs() && activeDir.mkdirs());

        writeDummyFile(new File(oldDir, "a.bin"), 4000, 1_000_000L);
        writeDummyFile(new File(midDir, "b.bin"), 3000, 2_000_000L);
        writeDummyFile(new File(activeDir, "c.bin"), 5000, 3_000_000L);
        assertTrue(oldDir.setLastModified(1_000_000L));
        assertTrue(midDir.setLastModified(2_000_000L));
        assertTrue(activeDir.setLastModified(3_000_000L));

        // getCacheSizeBytesInDir skips activeDir
        assertEquals(7000L, StremioTorrentStreamer.getCacheSizeBytesInDir(root, "hash_active_3"));

        // Budget 3500 bytes -> evicts oldest (oldDir = 4000), keeps midDir (3000) and activeDir (5000)
        long pruned = StremioTorrentStreamer.pruneCacheDirToBudget(root, 3500L, "hash_active_3");
        assertEquals(4000L, pruned);
        assertFalse(oldDir.exists());
        assertTrue(midDir.exists());
        assertTrue(activeDir.exists());

        // clearCacheInDir clears midDir while skipping activeDir
        long cleared = StremioTorrentStreamer.clearCacheInDir(root, "hash_active_3");
        assertEquals(3000L, cleared);
        assertFalse(midDir.exists());
        assertTrue(activeDir.exists());
        assertEquals(0L, StremioTorrentStreamer.getCacheSizeBytesInDir(root, "hash_active_3"));
    }

    // =========================================================================
    // 5. Cross-Device MYPLYR_SYNC_V1: LanSyncServer + LanSyncClient + QR Matrix
    // =========================================================================

    @Test
    public void lanSync_pairingParser_qrMatrixValidity_andConstantTimePin() {
        LanSyncClient.PairingTarget t1 = LanSyncClient.parsePairingInput(
                "myplyr-sync://v1?url=http://192.168.1.42:54321&pin=654321", ""
        );
        assertNotNull(t1);
        assertEquals("http://192.168.1.42:54321", t1.baseUrl);
        assertEquals("654321", t1.pin);

        LanSyncClient.PairingTarget t2 = LanSyncClient.parsePairingInput("192.168.1.99:8888/", "112233");
        assertNotNull(t2);
        assertEquals("http://192.168.1.99:8888", t2.baseUrl);
        assertEquals("112233", t2.pin);

        assertNull(LanSyncClient.parsePairingInput("192.168.1.99:8888", ""));
        assertNull(LanSyncClient.parsePairingInput("", "123456"));

        assertTrue(LanSyncServer.verifyPinConstantTime("123456", "123456"));
        assertFalse(LanSyncServer.verifyPinConstantTime("123456", "123457"));
        assertFalse(LanSyncServer.verifyPinConstantTime("123456", ""));
        assertFalse(LanSyncServer.verifyPinConstantTime("123456", null));

        // QR matrix validity for typical pairing URI (V4 = 33x33) & longer V7 (45x45)
        String uri = "myplyr-sync://v1?url=http://192.168.100.25:54321&pin=839201";
        boolean[][] qr = LanSyncServer.generateQrMatrix(uri);
        int size = qr.length;
        assertEquals(0, (size - 17) % 4);
        assertTrue(size >= 29 && size <= 41);
        for (boolean[] row : qr) assertEquals(size, row.length);

        // Verify all 3 7x7 finder pattern outer rings + centers + separators + dark module
        assertFinderPatternAt(qr, 0, 0);
        assertFinderPatternAt(qr, 0, size - 7);
        assertFinderPatternAt(qr, size - 7, 0);
        assertTrue(qr[size - 8][8]); // fixed dark module

        // Version 7+ (140 bytes -> V7 = 45x45 with version info blocks)
        String longText = "myplyr-sync://v1?url=http://192.168.100.25:54321&pin=839201&extra="
                + "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        boolean[][] qrLong = LanSyncServer.generateQrMatrix(longText);
        assertEquals(45, qrLong.length);
        assertFinderPatternAt(qrLong, 0, 0);
        assertTrue(qrLong[45 - 8][8]);
    }

    @Test
    public void lanSync_loopbackEndToEnd_pullPushBidirectional_and401PinRejection() throws Exception {
        final AtomicReference<JSONObject> remoteImported = new AtomicReference<>();
        final JSONObject serverExport = new JSONObject()
                .put("format", LanSyncServer.FORMAT_V1)
                .put("exportedAt", 1700000000000L)
                .put("platform", "desktop")
                .put("stremio", new JSONObject()
                        .put("addons", new JSONArray().put(new JSONObject()
                                .put("id", "com.desktop.addon")
                                .put("name", "Desktop Addon")
                                .put("transportUrl", "https://desktop.addon/manifest.json")
                                .put("enabled", true)))
                        .put("library", new JSONArray())
                        .put("continueWatching", new JSONArray())
                        .put("settings", new JSONObject()))
                .put("iptv", new JSONArray().put(new JSONObject()
                        .put("name", "PC Xtream")
                        .put("type", "xtream")
                        .put("host", "http://pc.iptv.example:8080")
                        .put("user", "pcuser")
                        .put("pass", "pcpass")
                        .put("url", "")))
                .put("history", new JSONArray());

        LanSyncServer.SyncBridge bridge = new LanSyncServer.SyncBridge() {
            @NonNull @Override public JSONObject buildExportPayload() { return serverExport; }
            @NonNull @Override public JSONObject applyImportPayload(@NonNull JSONObject payload) {
                remoteImported.set(payload);
                return new LanSyncClient.SyncCounts(1, 2, 1, 1, 1).toJson();
            }
            @NonNull @Override public JSONObject getCounts() {
                return new LanSyncClient.SyncCounts(1, 1, 0, 0, 0).toJson();
            }
        };

        try (LanSyncServer server = new LanSyncServer(bridge)) {
            server.startLoopbackOnly();
            assertTrue(server.isRunning());
            assertEquals(6, server.getPin().length());
            assertTrue(server.getPairingUri().startsWith("myplyr-sync://v1?url=http://127.0.0.1:"));

            // Wrong PIN must return 401
            LanSyncClient.PairingTarget badTarget = new LanSyncClient.PairingTarget(server.getBaseUrl(), "000000");
            try {
                LanSyncClient.probePeer(badTarget);
                fail("Expected 401 IOException on invalid PIN");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("401"));
            }

            // Valid pairing URI parsed cleanly
            LanSyncClient.PairingTarget goodTarget = LanSyncClient.parsePairingInput(server.getPairingUri(), "");
            assertNotNull(goodTarget);

            LanSyncClient.PeerInfo info = LanSyncClient.probePeer(goodTarget);
            assertTrue(info.ok);
            assertEquals("android", info.platform);
            assertEquals(1, info.counts.iptv);
            assertEquals(1, info.counts.stremioAddons);

            // Bidirectional pull + push
            JSONObject localPayload = new JSONObject()
                    .put("format", LanSyncServer.FORMAT_V1)
                    .put("exportedAt", 1700000005000L)
                    .put("platform", "android")
                    .put("stremio", new JSONObject())
                    .put("iptv", new JSONArray())
                    .put("history", new JSONArray());

            LanSyncClient.SyncResult syncRes = LanSyncClient.syncBidirectional(goodTarget, localPayload);
            assertTrue(syncRes.ok);
            assertNotNull(syncRes.remotePayload);
            assertEquals("desktop", syncRes.remotePayload.optString("platform"));
            assertEquals(1, syncRes.pulled.iptv);
            assertEquals(2, syncRes.pushed.stremioAddons);
            assertNotNull(remoteImported.get());
            assertEquals("android", remoteImported.get().optString("platform"));
        }
    }

    @Test
    public void lanSync_buildAndApplyLocalSyncPayload_integratesStremioIptvAndHistoryStores() throws Exception {
        Context ctx = MockContextFactory.createMockContext();

        // Populate incoming desktop MYPLYR_SYNC_V1 payload (with PC aliases + seconds pos/dur)
        JSONObject incoming = new JSONObject()
                .put("format", LanSyncServer.FORMAT_V1)
                .put("exportedAt", 1700000000000L)
                .put("platform", "desktop")
                .put("stremio", new JSONObject()
                        .put("addons", new JSONArray().put(new JSONObject()
                                .put("id", "com.torrentio.sync")
                                .put("name", "Torrentio Sync")
                                .put("transportUrl", "https://torrentio.sync.example/manifest.json")
                                .put("resources", new JSONArray().put("stream"))
                                .put("types", new JSONArray().put("movie"))
                                .put("enabled", true)))
                        .put("library", new JSONArray().put(new JSONObject()
                                .put("id", "tt1375666")
                                .put("type", "movie")
                                .put("name", "Inception")))
                        .put("continueWatching", new JSONArray().put(new JSONObject()
                                .put("stremioId", "tt0903747:1:1")
                                .put("type", "series")
                                .put("title", "Breaking Bad")
                                .put("season", 1)
                                .put("episode", 1)
                                .put("pos", 600.0)
                                .put("dur", 3000.0)
                                .put("updatedAt", 1700000001000L)))
                        .put("settings", new JSONObject().put("torrentCacheMaxMb", 4096)))
                .put("iptv", new JSONArray()
                        .put(new JSONObject()
                                .put("name", "Home Xtream")
                                .put("type", "xtream")
                                .put("host", "http://iptv.home.example:8080")
                                .put("user", "alice")
                                .put("pass", "secret"))
                        .put(new JSONObject()
                                .put("name", "News M3U")
                                .put("type", "m3u")
                                .put("url", "https://m3u.example/list.m3u")))
                .put("history", new JSONArray().put(new JSONObject()
                        .put("key", "stremio:tt1375666")
                        .put("title", "Inception")
                        .put("pos", 1200.0)
                        .put("dur", 7200.0)
                        .put("poster", "https://img/inc.jpg")
                        .put("stremioId", "tt1375666")
                        .put("updatedAt", 1700000002000L)));

        LanSyncClient.SyncCounts first = LanSyncClient.applySyncPayload(ctx, incoming);
        assertEquals(1, first.stremioAddons);
        assertEquals(1, first.stremioLibrary);
        assertEquals(1, first.continueWatching);
        assertEquals(2, first.iptv);
        assertEquals(1, first.history);

        // Re-applying identical payload must deduplicate cleanly (0 new items)
        LanSyncClient.SyncCounts second = LanSyncClient.applySyncPayload(ctx, incoming);
        assertEquals(0, second.stremioAddons);
        assertEquals(0, second.stremioLibrary);
        assertEquals(0, second.continueWatching);
        assertEquals(0, second.iptv);
        assertEquals(0, second.history);

        // Export back and verify MYPLYR_SYNC_V1 envelope
        JSONObject exported = LanSyncClient.buildLocalSyncPayload(ctx);
        assertEquals(LanSyncServer.FORMAT_V1, exported.optString("format"));
        assertEquals("android", exported.optString("platform"));
        assertEquals(2, exported.optJSONArray("iptv").length());
        assertEquals(1, exported.optJSONArray("history").length());
        JSONObject histItem = exported.optJSONArray("history").getJSONObject(0);
        assertEquals("tt1375666", histItem.optString("stremioId"));
        assertEquals(1200.0, histItem.optDouble("pos"), 0.5);
        assertEquals(7200.0, histItem.optDouble("dur"), 0.5);
    }

    // =========================================================================
    // 6. TraktClient: JSON Parsing, Device OAuth, Sync & Mark Watched
    // =========================================================================

    @Test
    public void trakt_watchedParsers_andLoopbackOAuthSyncMarkDisconnect() throws Exception {
        // Pure JSON parsing
        String moviesSample = "[{\"last_watched_at\":\"2026-01-10T12:00:00.000Z\",\"movie\":{\"title\":\"Inception\",\"ids\":{\"imdb\":\"tt1375666\"}}}]";
        String showsSample = "[{\"show\":{\"title\":\"Breaking Bad\",\"ids\":{\"imdb\":\"tt0903747\"}},\"seasons\":[{\"number\":1,\"episodes\":[{\"number\":1,\"last_watched_at\":\"2026-01-01T00:00:00.000Z\"},{\"number\":2,\"last_watched_at\":\"2026-01-02T00:00:00.000Z\"}]}]}]";

        Map<String, String> parsedMovies = TraktClient.parseWatchedMoviesJson(moviesSample);
        Map<String, String> parsedShows = TraktClient.parseWatchedShowsJson(showsSample);
        assertEquals(1, parsedMovies.size());
        assertTrue(parsedMovies.containsKey("tt1375666"));
        assertEquals(2, parsedShows.size());
        assertTrue(parsedShows.containsKey("tt0903747:1:1"));
        assertTrue(parsedShows.containsKey("tt0903747:1:2"));

        // Loopback Trakt mock server
        AtomicInteger pollAttempt = new AtomicInteger(0);
        AtomicReference<String> lastMarkedBody = new AtomicReference<>();

        try (MockHttpServer mock = new MockHttpServer((method, path, headers, body) -> {
            if ("POST".equals(method) && "/oauth/device/code".equals(path)) {
                return MockHttpResponse.json(200,
                        "{\"device_code\":\"dev123\",\"user_code\":\"ABCD-1234\",\"verification_url\":\"https://trakt.tv/activate\",\"expires_in\":600,\"interval\":5}");
            }
            if ("POST".equals(method) && "/oauth/device/token".equals(path)) {
                if (pollAttempt.getAndIncrement() == 0) {
                    return MockHttpResponse.json(400, "{\"error\":\"authorization_pending\"}");
                }
                return MockHttpResponse.json(200,
                        "{\"access_token\":\"tok_abc\",\"refresh_token\":\"ref_xyz\",\"expires_in\":7200,\"created_at\":" + (System.currentTimeMillis() / 1000L) + "}");
            }
            if ("GET".equals(method) && "/users/me".equals(path)) {
                return MockHttpResponse.json(200, "{\"username\":\"cinema_fan\"}");
            }
            if ("GET".equals(method) && "/sync/watched/movies".equals(path)) {
                return MockHttpResponse.json(200, moviesSample);
            }
            if ("GET".equals(method) && "/sync/watched/shows".equals(path)) {
                return MockHttpResponse.json(200, showsSample);
            }
            if ("POST".equals(method) && "/sync/history".equals(path)) {
                lastMarkedBody.set(body);
                return MockHttpResponse.json(201, "{\"added\":{\"episodes\":1}}");
            }
            return MockHttpResponse.json(404, "{}");
        })) {
            mock.start();
            TraktClient trakt = TraktClient.createForTesting(
                    new InMemorySharedPreferences(),
                    "http://127.0.0.1:" + mock.port
            );

            assertFalse(trakt.isConnected());
            TraktClient.DeviceAuthCode auth = trakt.startDeviceAuth("my-client-id", "my-secret");
            assertTrue(auth.ok);
            assertEquals("dev123", auth.deviceCode);
            assertEquals("ABCD-1234", auth.userCode);

            // First poll pending (400)
            TraktClient.TokenPollResult p1 = trakt.pollDeviceToken(auth.deviceCode);
            assertTrue(p1.pending);
            assertFalse(p1.authorized);

            // Second poll authorized (200)
            TraktClient.TokenPollResult p2 = trakt.pollDeviceToken(auth.deviceCode);
            assertTrue(p2.authorized);
            assertEquals("cinema_fan", p2.username);
            assertTrue(trakt.isConnected());
            assertEquals("cinema_fan", trakt.getUsername());

            // Sync watched movies & episodes
            TraktClient.SyncResult sync = trakt.syncWatched();
            assertTrue(sync.ok);
            assertEquals(1, sync.moviesCount);
            assertEquals(2, sync.episodesCount);
            assertEquals(3, trakt.getWatchedCount());
            assertTrue(trakt.isWatched("movie", "tt1375666"));
            assertTrue(trakt.isWatched("series", "tt0903747:1:2"));
            assertFalse(trakt.isWatched("series", "tt0903747:1:3"));

            // Mark S01E03 watched
            assertTrue(trakt.markWatched("series", "tt0903747", 1, 3));
            assertTrue(trakt.isWatched("series", "tt0903747:1:3"));
            assertEquals(4, trakt.getWatchedCount());
            assertNotNull(lastMarkedBody.get());
            assertTrue(lastMarkedBody.get().contains("tt0903747"));

            // Disconnect clears state
            trakt.disconnect();
            assertFalse(trakt.isConnected());
            assertEquals("", trakt.getUsername());
            assertEquals(0, trakt.getWatchedCount());
            assertFalse(trakt.isWatched("movie", "tt1375666"));
        }
    }

    // =========================================================================
    // Test Helpers
    // =========================================================================

    private static StremioModels.AddonManifest dummyAddon(String id, String name, String url) {
        return new StremioModels.AddonManifest(
                id, name, "1.0", "", "", url, null,
                Collections.singletonList("movie"), Collections.singletonList("tt"),
                Collections.singletonList(new StremioModels.ResourceRule("stream", null, null)),
                Collections.emptyList(), true, false
        );
    }

    private static void writeDummyFile(File f, int size, long lastMod) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(new byte[size]);
        }
        assertTrue(f.setLastModified(lastMod));
    }

    private static void assertFinderPatternAt(boolean[][] qr, int top, int left) {
        for (int r = 0; r < 7; r++) {
            for (int c = 0; c < 7; c++) {
                boolean expected = (r == 0 || r == 6 || c == 0 || c == 6)
                        || (r >= 2 && r <= 4 && c >= 2 && c <= 4);
                assertEquals("Finder mismatch at (" + (top + r) + "," + (left + c) + ")",
                        expected, qr[top + r][left + c]);
            }
        }
    }

    private interface MockHandler {
        MockHttpResponse handle(String method, String path, Map<String, String> headers, String body);
    }

    private static final class MockHttpResponse {
        final int code;
        final String body;

        MockHttpResponse(int code, String body) {
            this.code = code;
            this.body = body;
        }

        static MockHttpResponse json(int code, String body) {
            return new MockHttpResponse(code, body);
        }
    }

    private static final class MockHttpServer implements Closeable {
        private final MockHandler handler;
        private ServerSocket ss;
        int port;
        private volatile boolean running;

        MockHttpServer(MockHandler handler) {
            this.handler = handler;
        }

        void start() throws IOException {
            ss = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
            port = ss.getLocalPort();
            running = true;
            Thread t = new Thread(() -> {
                while (running) {
                    try {
                        Socket s = ss.accept();
                        new Thread(() -> handleSocket(s)).start();
                    } catch (IOException ignored) {
                        if (!running) break;
                    }
                }
            });
            t.setDaemon(true);
            t.start();
        }

        private void handleSocket(Socket s) {
            try (Socket sock = s) {
                sock.setSoTimeout(5000);
                InputStream in = sock.getInputStream();
                ByteArrayOutputStream headerBuf = new ByteArrayOutputStream();
                int p3 = 0, p2 = 0, p1 = 0;
                while (true) {
                    int b = in.read();
                    if (b == -1) return;
                    headerBuf.write(b);
                    if (p3 == '\r' && p2 == '\n' && p1 == '\r' && b == '\n') break;
                    p3 = p2; p2 = p1; p1 = b;
                }
                String[] lines = new String(headerBuf.toByteArray(), StandardCharsets.ISO_8859_1).split("\r\n");
                if (lines.length == 0) return;
                String[] parts = lines[0].split("\\s+");
                String method = parts[0];
                String path = parts[1];
                int cl = 0;
                Map<String, String> headers = new java.util.HashMap<>();
                for (int i = 1; i < lines.length; i++) {
                    int col = lines[i].indexOf(':');
                    if (col > 0) {
                        String k = lines[i].substring(0, col).trim().toLowerCase(Locale.ROOT);
                        String v = lines[i].substring(col + 1).trim();
                        headers.put(k, v);
                        if ("content-length".equals(k)) cl = Integer.parseInt(v);
                    }
                }
                byte[] bodyBytes = new byte[cl];
                int off = 0;
                while (off < cl) {
                    int n = in.read(bodyBytes, off, cl - off);
                    if (n < 0) break;
                    off += n;
                }
                MockHttpResponse resp = handler.handle(method, path, headers, new String(bodyBytes, StandardCharsets.UTF_8));
                byte[] outBytes = resp.body.getBytes(StandardCharsets.UTF_8);
                OutputStream out = sock.getOutputStream();
                String hdr = "HTTP/1.1 " + resp.code + " OK\r\n"
                        + "Content-Type: application/json; charset=utf-8\r\n"
                        + "Content-Length: " + outBytes.length + "\r\n"
                        + "Connection: close\r\n\r\n";
                out.write(hdr.getBytes(StandardCharsets.US_ASCII));
                out.write(outBytes);
                out.flush();
            } catch (Throwable ignored) {
            }
        }

        @Override
        public void close() {
            running = false;
            if (ss != null) {
                try {
                    ss.close();
                } catch (IOException ignored) {
                }
            }
        }
    }
}
