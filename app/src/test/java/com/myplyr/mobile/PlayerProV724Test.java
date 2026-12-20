package com.myplyr.mobile;

import android.content.Context;

import com.myplyr.mobile.e2e.harness.InMemorySharedPreferences;
import com.myplyr.mobile.e2e.harness.MockContextFactory;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/**
 * JVM unit tests for Player Pro v7.24 upgrades:
 * - VideoBookmarkStore CRUD, sorting, max bounds/LRU, normalization, export/import
 * - PlayerProControlSheet.clampProSpeed, progress mapping, eyeCareColorForLevel
 * - PlaybackPrefs skipSilence & eyeCareLevel (while preserving legacy speed bounds)
 */
public class PlayerProV724Test {

    @Before
    public void setUp() throws Exception {
        MockContextFactory.reset();
        resetPlaybackPrefsSingleton();
    }

    @After
    public void tearDown() throws Exception {
        resetPlaybackPrefsSingleton();
        MockContextFactory.reset();
    }

    private static void resetPlaybackPrefsSingleton() throws Exception {
        Field inst = PlaybackPrefs.class.getDeclaredField("instance");
        inst.setAccessible(true);
        inst.set(null, null);
    }

    // =========================================================================
    // 1. VideoBookmarkStore CRUD, Sorting, Normalization, Bounds & LRU
    // =========================================================================

    @Test
    public void bookmarkStoreCrudSortingAndPersistence() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        VideoBookmarkStore store = VideoBookmarkStore.createForTesting(prefs);

        // Invalid inputs rejected safely
        assertNull(store.add(null, 1000L, "x"));
        assertNull(store.add("   ", 1000L, "x"));
        assertNull(store.add("ep:1", -1L, "x"));

        // Add bookmarks out of chronological order
        VideoBookmarkStore.Bookmark bLate = store.add("iptv:ep:42", 120_000L, "  المعركة  ");
        VideoBookmarkStore.Bookmark bZero = store.add("iptv:ep:42", 0L, null);
        VideoBookmarkStore.Bookmark bMid = store.add("iptv:ep:42", 45_000L, "بداية المشهد");
        assertNotNull(bLate);
        assertNotNull(bZero);
        assertNotNull(bMid);
        assertEquals("المعركة", bLate.label);
        assertEquals("", bZero.label);
        assertTrue(bLate.createdAtMs > 0L);

        // Sorted ascending by positionMs
        List<VideoBookmarkStore.Bookmark> list = store.getForMedia("iptv:ep:42");
        assertEquals(3, list.size());
        assertEquals(0L, list.get(0).positionMs);
        assertEquals(45_000L, list.get(1).positionMs);
        assertEquals(120_000L, list.get(2).positionMs);

        // Update label preserves position & id
        assertTrue(store.updateLabel("iptv:ep:42", bMid.id, "ملاحظة محدثة"));
        assertFalse(store.updateLabel("iptv:ep:42", "missing-id", "nope"));
        List<VideoBookmarkStore.Bookmark> afterUpdate = store.getForMedia("iptv:ep:42");
        assertEquals("ملاحظة محدثة", afterUpdate.get(1).label);
        assertEquals(45_000L, afterUpdate.get(1).positionMs);

        // Reload from same SharedPreferences verifies JSON persistence
        VideoBookmarkStore reloaded = VideoBookmarkStore.createForTesting(prefs);
        List<VideoBookmarkStore.Bookmark> persisted = reloaded.getForMedia("iptv:ep:42");
        assertEquals(3, persisted.size());
        assertEquals("ملاحظة محدثة", persisted.get(1).label);

        // Delete one bookmark
        assertTrue(reloaded.delete("iptv:ep:42", bZero.id));
        assertFalse(reloaded.delete("iptv:ep:42", bZero.id));
        assertEquals(2, reloaded.getCountForMedia("iptv:ep:42"));

        // clearForMedia clears only targeted key
        reloaded.add("iptv:ep:99", 5_000L, "آخر");
        assertTrue(reloaded.clearForMedia("iptv:ep:42"));
        assertFalse(reloaded.clearForMedia("iptv:ep:42"));
        assertTrue(reloaded.getForMedia("iptv:ep:42").isEmpty());
        assertEquals(1, reloaded.getCountForMedia("iptv:ep:99"));
    }

    @Test
    public void bookmarkStoreNormalizesHttpKeysAndResolvesFallback() {
        VideoBookmarkStore store = VideoBookmarkStore.createForTesting(new InMemorySharedPreferences());
        store.add("  HTTPS://CDN.Example.COM/Movies/Film.mp4?token=AbC  ", 33_000L, "قفزة");

        List<VideoBookmarkStore.Bookmark> fetched =
                store.getForMedia("https://cdn.example.com/Movies/Film.mp4?token=AbC");
        assertEquals(1, fetched.size());
        assertEquals("قفزة", fetched.get(0).label);

        assertEquals("iptv:vod:10", VideoBookmarkStore.resolveMediaKey("  iptv:vod:10 ", "http://x/y.mp4"));
        assertEquals("http://x/y.mp4", VideoBookmarkStore.resolveMediaKey("   ", "HTTP://X/y.mp4"));
        assertEquals("", VideoBookmarkStore.resolveMediaKey(null, null));
    }

    @Test
    public void bookmarkStoreCapsPerMediaAt50AndEvictsMediaKeysLruAt200() {
        VideoBookmarkStore store = VideoBookmarkStore.createForTesting(new InMemorySharedPreferences());

        // 60 bookmarks on one media -> capped at 50, keeping newest 50 sorted by positionMs
        for (int i = 0; i < 60; i++) {
            VideoBookmarkStore.Bookmark added = store.add("heavy:media", (60 - i) * 1000L, "bm-" + i);
            assertNotNull(added);
        }
        List<VideoBookmarkStore.Bookmark> heavyList = store.getForMedia("heavy:media");
        assertEquals(VideoBookmarkStore.MAX_BOOKMARKS_PER_MEDIA, heavyList.size());
        for (int i = 1; i < heavyList.size(); i++) {
            assertTrue("Bookmarks must remain sorted by positionMs",
                    heavyList.get(i - 1).positionMs <= heavyList.get(i).positionMs);
        }
        // Oldest 10 added had positionMs 60000..51000, so remaining 50 have 1000..50000
        assertEquals(1_000L, heavyList.get(0).positionMs);
        assertEquals(50_000L, heavyList.get(49).positionMs);

        // LRU eviction across 200 media keys
        store.clearAll();
        for (int i = 0; i < VideoBookmarkStore.MAX_MEDIA_KEYS; i++) {
            assertNotNull(store.add("media:" + i, 1000L, "k" + i));
        }
        assertEquals(VideoBookmarkStore.MAX_MEDIA_KEYS, store.getMediaKeyCount());

        // Touch media:0 so media:1 becomes least-recently used
        assertEquals(1, store.getForMedia("media:0").size());

        // Adding 201st media key evicts media:1, keeps media:0 and media:200
        assertNotNull(store.add("media:200", 2000L, "newest"));
        assertEquals(VideoBookmarkStore.MAX_MEDIA_KEYS, store.getMediaKeyCount());
        assertEquals(1, store.getForMedia("media:0").size());
        assertTrue("Least recently used media:1 must be evicted", store.getForMedia("media:1").isEmpty());
        assertEquals(1, store.getForMedia("media:200").size());
    }

    @Test
    public void bookmarkStoreExportAndImportMergeOrReplace() {
        VideoBookmarkStore source = VideoBookmarkStore.createForTesting(new InMemorySharedPreferences());
        VideoBookmarkStore.Bookmark b1 = source.add("stremio:movie:tt1", 10_000L, "افتتاحية");
        VideoBookmarkStore.Bookmark b2 = source.add("stremio:movie:tt1", 90_000L, "الذروة");
        assertNotNull(b1);
        assertNotNull(b2);

        JSONObject exported = source.exportJson();

        // Replace mode wipes previous entries
        VideoBookmarkStore target = VideoBookmarkStore.createForTesting(new InMemorySharedPreferences());
        target.add("old:video", 5_000L, "قديم");
        int replacedCount = target.importJson(exported, false);
        assertEquals(2, replacedCount);
        assertTrue(target.getForMedia("old:video").isEmpty());
        assertEquals(2, target.getCountForMedia("stremio:movie:tt1"));

        // Merge mode preserves existing and deduplicates identical bookmark IDs
        target.add("extra:video", 15_000L, "إضافي");
        int mergedDup = target.importJson(exported, true);
        assertEquals(0, mergedDup);
        assertEquals(1, target.getCountForMedia("extra:video"));
        assertEquals(2, target.getCountForMedia("stremio:movie:tt1"));

        // Merge with new entry adds only the new bookmark
        VideoBookmarkStore extraSource = VideoBookmarkStore.createForTesting(new InMemorySharedPreferences());
        extraSource.add("stremio:movie:tt1", 150_000L, "خاتمة");
        int mergedNew = target.importJson(extraSource.exportJson(), true);
        assertEquals(1, mergedNew);
        assertEquals(3, target.getCountForMedia("stremio:movie:tt1"));

        // Null/invalid JSON is harmless
        assertEquals(0, target.importJson(null, true));
        assertEquals(0, target.importJson(new JSONObject(), false));
        assertEquals(3, target.getCountForMedia("stremio:movie:tt1"));
    }

    @Test
    public void bookmarkStoreThreadSafetyUnderConcurrentReadsAndWrites() throws Exception {
        VideoBookmarkStore store = VideoBookmarkStore.createForTesting(new InMemorySharedPreferences());
        int threads = 6;
        int opsPerThread = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);
        AtomicInteger failures = new AtomicInteger(0);

        for (int t = 0; t < threads; t++) {
            final int tid = t;
            pool.submit(() -> {
                try {
                    for (int i = 0; i < opsPerThread; i++) {
                        String key = "concurrent:" + (tid % 2);
                        VideoBookmarkStore.Bookmark bm = store.add(key, i * 500L, "t" + tid + "-" + i);
                        if (bm != null) {
                            store.updateLabel(key, bm.id, "upd-" + i);
                            store.getForMedia(key);
                        }
                    }
                } catch (Throwable err) {
                    failures.incrementAndGet();
                } finally {
                    latch.countDown();
                }
            });
        }
        assertTrue(latch.await(10, TimeUnit.SECONDS));
        pool.shutdownNow();
        assertEquals(0, failures.get());
        assertTrue(store.getCountForMedia("concurrent:0") <= VideoBookmarkStore.MAX_BOOKMARKS_PER_MEDIA);
        assertTrue(store.getCountForMedia("concurrent:1") <= VideoBookmarkStore.MAX_BOOKMARKS_PER_MEDIA);
    }

    // =========================================================================
    // 2. PlayerProControlSheet Static Helpers
    // =========================================================================

    @Test
    public void clampProSpeedEnforcesFineRangeAndSafeDefaults() {
        assertEquals(0.25f, PlayerProControlSheet.clampProSpeed(0.10f), 1e-5f);
        assertEquals(0.25f, PlayerProControlSheet.clampProSpeed(-2.0f), 1e-5f);
        assertEquals(0.25f, PlayerProControlSheet.clampProSpeed(0.25f), 1e-5f);
        assertEquals(1.35f, PlayerProControlSheet.clampProSpeed(1.35f), 1e-5f);
        assertEquals(4.0f, PlayerProControlSheet.clampProSpeed(4.0f), 1e-5f);
        assertEquals(4.0f, PlayerProControlSheet.clampProSpeed(6.5f), 1e-5f);
        assertEquals(1.0f, PlayerProControlSheet.clampProSpeed(Float.NaN), 1e-5f);
        assertEquals(4.0f, PlayerProControlSheet.clampProSpeed(Float.POSITIVE_INFINITY), 1e-5f);
        assertEquals(0.25f, PlayerProControlSheet.clampProSpeed(Float.NEGATIVE_INFINITY), 1e-5f);

        assertEquals(0, PlayerProControlSheet.speedToProgress(0.25f));
        assertEquals(15, PlayerProControlSheet.speedToProgress(1.0f));
        assertEquals(35, PlayerProControlSheet.speedToProgress(2.0f));
        assertEquals(75, PlayerProControlSheet.speedToProgress(4.0f));
        assertEquals(0.25f, PlayerProControlSheet.progressToSpeed(0), 1e-5f);
        assertEquals(1.0f, PlayerProControlSheet.progressToSpeed(15), 1e-5f);
        assertEquals(1.15f, PlayerProControlSheet.progressToSpeed(18), 1e-5f);
        assertEquals(4.0f, PlayerProControlSheet.progressToSpeed(75), 1e-5f);

        assertEquals("0.25×", PlayerProControlSheet.formatProSpeed(0.25f));
        assertEquals("1×", PlayerProControlSheet.formatProSpeed(1.0f));
        assertEquals("1.5×", PlayerProControlSheet.formatProSpeed(1.5f));
        assertEquals("4×", PlayerProControlSheet.formatProSpeed(4.0f));
    }

    @Test
    public void eyeCareColorForLevelReturnsExpectedAmberTints() {
        assertEquals(0x00000000, PlayerProControlSheet.eyeCareColorForLevel(-1));
        assertEquals(0x00000000, PlayerProControlSheet.eyeCareColorForLevel(0));
        assertEquals(0x1CFF9800, PlayerProControlSheet.eyeCareColorForLevel(1));
        assertEquals(0x30FF8F00, PlayerProControlSheet.eyeCareColorForLevel(2));
        assertEquals(0x48FF6F00, PlayerProControlSheet.eyeCareColorForLevel(3));
        assertEquals(0x48FF6F00, PlayerProControlSheet.eyeCareColorForLevel(99));
    }

    // =========================================================================
    // 3. PlaybackPrefs Skip Silence, Eye-Care & Legacy Speed Compatibility
    // =========================================================================

    @Test
    public void playbackPrefsPersistsSkipSilenceEyeCareAndKeepsLegacySpeedBounds() {
        Context ctx = MockContextFactory.createMockContext();
        PlaybackPrefs prefs = PlaybackPrefs.get(ctx);

        // Legacy speed constants & clamping preserved
        assertEquals(0.5f, PlaybackPrefs.MIN_SPEED, 1e-5f);
        assertEquals(3.0f, PlaybackPrefs.MAX_SPEED, 1e-5f);
        prefs.setSpeedFor("series:test", 4.0f);
        assertEquals(3.0f, prefs.speedFor("series:test", 1.0f), 1e-5f);
        prefs.setSpeedFor("series:test", 0.25f);
        assertEquals(0.5f, prefs.speedFor("series:test", 1.0f), 1e-5f);

        // Skip silence global pref
        assertFalse(prefs.isSkipSilenceEnabled());
        prefs.setSkipSilenceEnabled(true);
        assertTrue(prefs.isSkipSilenceEnabled());
        prefs.setSkipSilenceEnabled(false);
        assertFalse(prefs.isSkipSilenceEnabled());

        // Eye care level global pref (clamped 0..3)
        assertEquals(0, prefs.getEyeCareLevel());
        prefs.setEyeCareLevel(2);
        assertEquals(2, prefs.getEyeCareLevel());
        prefs.setEyeCareLevel(10);
        assertEquals(3, prefs.getEyeCareLevel());
        prefs.setEyeCareLevel(-5);
        assertEquals(0, prefs.getEyeCareLevel());

        // Null context safety
        PlaybackPrefs nullSafe = PlaybackPrefs.get(null);
        assertFalse(nullSafe.isSkipSilenceEnabled());
        assertEquals(0, nullSafe.getEyeCareLevel());
        List<VideoBookmarkStore.Bookmark> emptyList = new ArrayList<>();
        assertTrue(emptyList.isEmpty());
    }

    // =========================================================================
    // 4. LibraryBackup Integration (Round-Trip, Merge/Replace, Backward Compat)
    // =========================================================================

    @Test
    public void libraryBackupRoundTripsBookmarksMergeReplaceAndBackwardCompat() throws Exception {
        Context ctx = MockContextFactory.createMockContext();
        VideoBookmarkStore bmStore = VideoBookmarkStore.get(ctx);
        bmStore.clearAll();
        bmStore.add("iptv:ep:101", 15_000L, "بداية");
        bmStore.add("stremio:movie:tt99", 80_000L, "نهاية");

        LibraryBackup backup = new LibraryBackup(ctx, "7.24.0");
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        LibraryBackup.Counts exported = backup.exportToStream(baos);
        assertEquals(2, exported.bookmarks);

        // Replace mode restores backed-up bookmarks and clears unrelated ones
        bmStore.clearAll();
        bmStore.add("temp:video", 5_000L, "مؤقت");
        LibraryBackup.Counts importedReplace = backup.importFromStream(
                new ByteArrayInputStream(baos.toByteArray()), false);
        assertEquals(2, importedReplace.bookmarks);
        assertTrue(bmStore.getForMedia("temp:video").isEmpty());
        assertEquals(1, bmStore.getCountForMedia("iptv:ep:101"));
        assertEquals(1, bmStore.getCountForMedia("stremio:movie:tt99"));

        // Merge mode preserves existing bookmarks and deduplicates backed-up ones
        bmStore.add("extra:video", 22_000L, "إضافي");
        LibraryBackup.Counts importedMerge = backup.importFromStream(
                new ByteArrayInputStream(baos.toByteArray()), true);
        assertEquals(2, importedMerge.bookmarks);
        assertEquals(1, bmStore.getCountForMedia("extra:video"));
        assertEquals(1, bmStore.getCountForMedia("iptv:ep:101"));
        assertEquals(1, bmStore.getCountForMedia("stremio:movie:tt99"));

        // Legacy FORMAT 2 backup lacking "bookmarks" key must succeed without wiping bookmarks
        JSONObject legacyData = new JSONObject();
        legacyData.put("links", new org.json.JSONArray());
        JSONObject legacyRoot = new JSONObject();
        legacyRoot.put("format", LibraryBackup.FORMAT);
        legacyRoot.put("timestamp", System.currentTimeMillis());
        legacyRoot.put("crc32", LibraryBackup.calculateCrc32(legacyData.toString()));
        legacyRoot.put("data", legacyData);

        LibraryBackup.Counts legacyMerge = backup.importFromJson(legacyRoot, true);
        assertEquals(0, legacyMerge.bookmarks);
        assertEquals(1, bmStore.getCountForMedia("extra:video"));

        LibraryBackup.Counts legacyReplace = backup.importFromJson(legacyRoot, false);
        assertEquals(0, legacyReplace.bookmarks);
        assertEquals(1, bmStore.getCountForMedia("extra:video"));
        assertEquals(1, bmStore.getCountForMedia("iptv:ep:101"));
    }
}
