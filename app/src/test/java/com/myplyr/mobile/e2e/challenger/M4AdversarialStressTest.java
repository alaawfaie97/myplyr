package com.myplyr.mobile.e2e.challenger;

import android.content.Context;
import com.myplyr.mobile.BouquetStore;
import com.myplyr.mobile.CategoryPrivacyStore;
import com.myplyr.mobile.LibraryBackup;
import com.myplyr.mobile.e2e.harness.ContractHarness;
import com.myplyr.mobile.e2e.harness.MockContextFactory;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/**
 * Empirical Adversarial Challenger Stress & Boundary Test Suite for Milestone 4 (M4).
 * Authored by Challenger 1.
 *
 * Scope under empirical challenge:
 * - Feature 9: One-Click Backup & Restore (CRC32 bit flips, truncated JSON, missing sections,
 *              massive 5000+ history arrays, format 1 backward compatibility).
 * - Feature 10: Custom Bouquets (duplicate bouquet names, whitespace/blank names, massive 1000+ channel lists,
 *               subId cross-contamination, reorder index boundaries).
 * - Feature 11: Category Privacy & Parental Locking (rapid concurrent wrong PINs, sliding timeout boundaries
 *               14m59s vs 15m01s, hidden category toggle without PIN, PIN length/trimming validation).
 */
public class M4AdversarialStressTest {

    private Context context;
    private LibraryBackup backup;
    private CategoryPrivacyStore privacyStore;

    @Before
    public void setUp() {
        context = MockContextFactory.createMockContext();
        backup = new LibraryBackup(context);
        privacyStore = CategoryPrivacyStore.getInstance(context);
        privacyStore.clearInMemory();
        privacyStore.lockSession();
        BouquetStore.clearInMemory();
    }

    @After
    public void tearDown() {
        if (privacyStore != null) {
            privacyStore.clearInMemory();
            privacyStore.lockSession();
        }
        BouquetStore.clearInMemory();
        MockContextFactory.reset();
    }

    // =========================================================================
    // 1. FEATURE 9: ONE-CLICK BACKUP & RESTORE ADVERSARIAL STRESS TESTS
    // =========================================================================

    /**
     * Adversarial 1.1: CRC32 Bit-Flip & Tampering Detection.
     * Verifies that tampering with even a single bit in the payload data or the CRC32 header
     * causes immediate validation failure and throws an IOException during restore.
     */
    @Test
    public void testCrc32BitFlipFailsValidationAndImport() throws Exception {
        JSONObject data = new JSONObject();
        JSONArray links = new JSONArray();
        JSONObject link1 = new JSONObject();
        link1.put("url", "https://cdn.live.com/stream1.m3u8");
        link1.put("title", "Live Stream HD");
        links.put(link1);
        data.put("links", links);
        data.put("history", new JSONArray());
        data.put("favorites", new JSONArray());
        data.put("series", new JSONObject());
        data.put("subscriptions", new JSONArray());
        data.put("settings", new JSONObject());
        data.put("custom_bouquets", new JSONArray());
        data.put("category_privacy", new JSONObject());

        JSONObject root = new JSONObject();
        root.put("format", 2);
        root.put("timestamp", System.currentTimeMillis());
        root.put("app_version", "7.17.0");
        long validCrc = LibraryBackup.calculateCrc32(data.toString());
        root.put("crc32", validCrc);
        root.put("data", data);

        // Baseline: Untampered backup must pass
        assertTrue("Untampered backup must pass integrity check",
                LibraryBackup.validateBackupIntegrity(root));
        LibraryBackup.Counts baselineCounts = backup.dryRunJson(root);
        assertEquals(1, baselineCounts.links);

        // Attack 1: Mutate 1 character in URL inside data block
        JSONObject tamperedData = new JSONObject(data.toString());
        tamperedData.getJSONArray("links").getJSONObject(0).put("url", "https://cdn.live.com/stream2.m3u8");
        JSONObject tamperedRoot = new JSONObject(root.toString());
        tamperedRoot.put("data", tamperedData);

        assertFalse("Tampered payload data must fail CRC32 validation",
                LibraryBackup.validateBackupIntegrity(tamperedRoot));

        try {
            backup.dryRunJson(tamperedRoot);
            fail("Importing payload with bit flip must throw IOException");
        } catch (IOException e) {
            assertTrue("Exception message should indicate CRC32 mismatch",
                    e.getMessage().contains("CRC32") || e.getMessage().contains("تالفة"));
        }

        // Attack 2: Tamper with CRC32 header (bit flip in CRC integer)
        JSONObject tamperedCrcRoot = new JSONObject(root.toString());
        tamperedCrcRoot.put("crc32", validCrc ^ 1L);
        assertFalse("Tampered CRC32 header must fail validation",
                LibraryBackup.validateBackupIntegrity(tamperedCrcRoot));

        try {
            backup.dryRunJson(tamperedCrcRoot);
            fail("Importing with tampered CRC32 header must throw IOException");
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("CRC32") || e.getMessage().contains("تالفة"));
        }
    }

    /**
     * Adversarial 1.2: Truncated JSON, Empty Streams & Corrupted Byte Ingestion.
     * Stress-tests unexpected EOF, stream interruptions, and random binary noise.
     */
    @Test
    public void testTruncatedAndMalformedJsonStreams() {
        // Scenario A: Truncated JSON (unexpected EOF mid-stream)
        String truncated = "{\"format\": 2, \"timestamp\": 1700000000, \"data\": {\"links\": [{\"url\": \"http://stream";
        ByteArrayInputStream truncatedStream = new ByteArrayInputStream(truncated.getBytes(StandardCharsets.UTF_8));
        try {
            backup.importFromStream(truncatedStream, false);
            fail("Truncated JSON stream must throw IOException");
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }

        // Scenario B: Zero-byte empty stream
        ByteArrayInputStream emptyStream = new ByteArrayInputStream(new byte[0]);
        try {
            backup.importFromStream(emptyStream, false);
            fail("Empty stream must throw IOException");
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }

        // Scenario C: Arbitrary binary noise (random 512 bytes)
        byte[] garbage = new byte[512];
        new Random(42).nextBytes(garbage);
        ByteArrayInputStream garbageStream = new ByteArrayInputStream(garbage);
        try {
            backup.importFromStream(garbageStream, false);
            fail("Random binary garbage must throw IOException");
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    /**
     * Adversarial 1.3: Missing Sections, Future Format Versions & Forward-Compatibility.
     */
    @Test
    public void testMissingSectionsAndVersionBoundaries() throws Exception {
        // Attack A: Missing "data" block completely
        JSONObject missingData = new JSONObject();
        missingData.put("format", 2);
        missingData.put("timestamp", System.currentTimeMillis());
        missingData.put("crc32", 123456L);
        assertFalse(LibraryBackup.validateBackupIntegrity(missingData));
        try {
            backup.dryRunJson(missingData);
            fail("Backup missing data section must throw IOException");
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }

        // Attack B: Missing "format" attribute
        JSONObject missingFormat = new JSONObject();
        missingFormat.put("data", new JSONObject());
        try {
            backup.dryRunJson(missingFormat);
            fail("Backup missing format version must throw IOException");
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }

        // Attack C: Unsupported future format version (FORMAT 3+)
        JSONObject futureFormat = new JSONObject();
        futureFormat.put("format", 3);
        futureFormat.put("timestamp", System.currentTimeMillis());
        JSONObject futureData = new JSONObject();
        futureData.put("links", new JSONArray());
        futureFormat.put("data", futureData);
        futureFormat.put("crc32", LibraryBackup.calculateCrc32(futureData.toString()));

        assertFalse("Future format version 3+ must be rejected by validator",
                LibraryBackup.validateBackupIntegrity(futureFormat));
        try {
            backup.dryRunJson(futureFormat);
            fail("Importing future format version 3+ must throw IOException");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("أحدث"));
        }

        // Scenario D: Partial sections (only links present, bouquets and privacy missing)
        JSONObject partialData = new JSONObject();
        JSONArray links = new JSONArray();
        JSONObject link = new JSONObject();
        link.put("url", "http://test.com/ch1");
        link.put("title", "Test");
        links.put(link);
        partialData.put("links", links);

        JSONObject partialRoot = new JSONObject();
        partialRoot.put("format", 2);
        partialRoot.put("timestamp", System.currentTimeMillis());
        partialRoot.put("crc32", LibraryBackup.calculateCrc32(partialData.toString()));
        partialRoot.put("data", partialData);

        assertTrue(LibraryBackup.validateBackupIntegrity(partialRoot));
        LibraryBackup.Counts partialCounts = backup.dryRunJson(partialRoot);
        assertEquals(1, partialCounts.links);
        assertEquals(0, partialCounts.bouquets);
        assertEquals(0, partialCounts.lockedCategories);

        // Scenario E: Extra unrecognized keys in data block (forward compatibility)
        partialData.put("future_ai_channel_clusters", new JSONArray());
        partialRoot.put("crc32", LibraryBackup.calculateCrc32(partialData.toString()));
        assertTrue(LibraryBackup.validateBackupIntegrity(partialRoot));
        LibraryBackup.Counts extraKeyCounts = backup.dryRunJson(partialRoot);
        assertEquals(1, extraKeyCounts.links);
    }

    /**
     * Adversarial 1.4: Massive History Array (5,000 entries) & Capping Enforcement.
     * Verifies that LibraryBackup caps history strictly to HISTORY_MAX (200) without OOM or lag.
     */
    @Test
    public void testMassiveHistoryArrayCappingTo200() throws Exception {
        int massiveCount = 5000;
        JSONObject data = new JSONObject();
        JSONArray massiveHistory = new JSONArray();
        long now = System.currentTimeMillis();

        for (int i = 0; i < massiveCount; i++) {
            JSONObject item = new JSONObject();
            item.put("url", "https://cdn.vod.com/movie_" + i + ".mp4");
            item.put("title", "Movie " + i);
            item.put("ts", now - (i * 1000L));
            massiveHistory.put(item);
        }
        data.put("history", massiveHistory);

        JSONObject root = new JSONObject();
        root.put("format", 2);
        root.put("timestamp", now);
        root.put("crc32", LibraryBackup.calculateCrc32(data.toString()));
        root.put("data", data);

        long start = System.currentTimeMillis();
        LibraryBackup.Counts counts = backup.dryRunJson(root);
        long duration = System.currentTimeMillis() - start;

        assertEquals("History must be capped strictly to 200 items", 200, counts.history);
        assertTrue("Processing 5,000 items should take less than 2,000ms", duration < 2000);
    }

    /**
     * Adversarial 1.5: Format 1 Migration & Backward Compatibility.
     * Verifies that legacy Format 1 backups (with or without crc32) are accepted and restored cleanly.
     */
    @Test
    public void testFormat1MigrationBackwardCompatibility() throws Exception {
        JSONObject data = new JSONObject();
        JSONArray links = new JSONArray();
        JSONObject l = new JSONObject();
        l.put("url", "http://legacy.stream/ch1");
        links.put(l);
        data.put("links", links);

        // Legacy format 1 without CRC32
        JSONObject legacyWithoutCrc = new JSONObject();
        legacyWithoutCrc.put("format", 1);
        legacyWithoutCrc.put("timestamp", 1680000000000L);
        legacyWithoutCrc.put("data", data);

        assertTrue("Format 1 backup without crc32 must pass validation",
                LibraryBackup.validateBackupIntegrity(legacyWithoutCrc));
        LibraryBackup.Counts c1 = backup.dryRunJson(legacyWithoutCrc);
        assertEquals(1, c1.links);
        assertEquals(0, c1.bouquets);

        // Legacy format 1 with CRC32
        JSONObject legacyWithCrc = new JSONObject();
        legacyWithCrc.put("format", 1);
        legacyWithCrc.put("timestamp", 1680000000000L);
        legacyWithCrc.put("crc32", LibraryBackup.calculateCrc32(data.toString()));
        legacyWithCrc.put("data", data);

        assertTrue("Format 1 backup with valid crc32 must pass validation",
                LibraryBackup.validateBackupIntegrity(legacyWithCrc));
        LibraryBackup.Counts c2 = backup.dryRunJson(legacyWithCrc);
        assertEquals(1, c2.links);
    }

    /**
     * Adversarial 1.6: End-to-End Streaming Export & Import Roundtrip with Live Stores.
     * Tests full state synchronization across BouquetStore and CategoryPrivacyStore via streams.
     */
    @Test
    public void testStreamingExportImportRoundtripWithRealStores() throws Exception {
        // 1. Seed BouquetStore
        BouquetStore.createBouquet(context, "sub_roundtrip", "Live Sports");
        BouquetStore.CustomBouquet b2 = BouquetStore.createBouquet(context, "sub_roundtrip", "News");
        BouquetStore.addChannelToBouquet(context, "sub_roundtrip", b2.id, "ch_bbc");
        BouquetStore.addChannelToBouquet(context, "sub_roundtrip", b2.id, "ch_cnn");

        // 2. Seed CategoryPrivacyStore
        privacyStore.setPin("5566");
        privacyStore.lockCategory("sub_roundtrip", "cat_adult_vip");
        privacyStore.hideCategory("sub_roundtrip", "cat_hidden_test");

        // 3. Export to Stream
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        LibraryBackup.Counts exportCounts = backup.exportToStream(baos);
        assertTrue("Export must write positive bytes", exportCounts.bytes > 0);
        assertTrue("Exported bouquets must be at least 2", exportCounts.bouquets >= 2);
        assertTrue("Exported locked categories must be at least 1", exportCounts.lockedCategories >= 1);

        // 4. Wipe stores
        context.getSharedPreferences(BouquetStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply();
        context.getSharedPreferences(CategoryPrivacyStore.PREF_NAME, Context.MODE_PRIVATE).edit().clear().apply();
        BouquetStore.clearInMemory();
        privacyStore.clearInMemory();
        assertEquals(0, BouquetStore.getBouquets(context, "sub_roundtrip").size());
        assertEquals(CategoryPrivacyStore.DEFAULT_PIN, privacyStore.getPin());
        assertFalse(privacyStore.isLocked("sub_roundtrip", "cat_adult_vip"));

        // 5. Restore from Stream
        ByteArrayInputStream bais = new ByteArrayInputStream(baos.toByteArray());
        LibraryBackup.Counts importCounts = backup.importFromStream(bais, false);
        assertEquals(exportCounts.bouquets, importCounts.bouquets);

        // 6. Verify restored state in live stores
        List<BouquetStore.CustomBouquet> restoredBouquets = BouquetStore.getBouquets(context, "sub_roundtrip");
        assertEquals(2, restoredBouquets.size());

        BouquetStore.CustomBouquet restoredNews = null;
        for (BouquetStore.CustomBouquet b : restoredBouquets) {
            if ("News".equals(b.name)) restoredNews = b;
        }
        assertNotNull(restoredNews);
        assertEquals(2, restoredNews.channelIds.size());
        assertTrue(restoredNews.channelIds.contains("ch_bbc"));
        assertTrue(restoredNews.channelIds.contains("ch_cnn"));

        assertEquals("5566", privacyStore.getPin());
        assertTrue(privacyStore.isLocked("sub_roundtrip", "cat_adult_vip"));
        assertTrue(privacyStore.isHidden("sub_roundtrip", "cat_hidden_test"));
    }

    // =========================================================================
    // 2. FEATURE 10: CUSTOM BOUQUETS ADVERSARIAL STRESS TESTS
    // =========================================================================

    /**
     * Adversarial 2.1: Duplicate Bouquet Names Allowed with Distinct IDs.
     * Users should be allowed to name two bouquets identically without collision or crash.
     */
    @Test
    public void testDuplicateBouquetNamesAllowedAndIsolated() {
        String subId = "sub_dup";
        BouquetStore.CustomBouquet b1 = BouquetStore.createBouquet(context, subId, "Documentary");
        BouquetStore.CustomBouquet b2 = BouquetStore.createBouquet(context, subId, "Documentary");

        assertNotNull(b1);
        assertNotNull(b2);
        assertNotEquals("Each bouquet must have a distinct UUID", b1.id, b2.id);

        BouquetStore.addChannelToBouquet(context, subId, b1.id, "ch_nature");
        BouquetStore.addChannelToBouquet(context, subId, b2.id, "ch_history");

        List<BouquetStore.CustomBouquet> list = BouquetStore.getBouquets(context, subId);
        assertEquals(2, list.size());

        // Deleting b1 must not affect b2
        assertTrue(BouquetStore.deleteBouquet(context, subId, b1.id));
        List<BouquetStore.CustomBouquet> remaining = BouquetStore.getBouquets(context, subId);
        assertEquals(1, remaining.size());
        assertEquals(b2.id, remaining.get(0).id);
        assertEquals("ch_history", remaining.get(0).channelIds.get(0));
    }

    /**
     * Adversarial 2.2: Whitespace and Blank Bouquet Names Strictly Rejected.
     */
    @Test
    public void testWhitespaceAndBlankBouquetNamesStrictlyRejected() {
        String subId = "sub_ws";
        String[] illegalNames = new String[]{null, "", "   ", "\t\t", "\n\r", " \t \n "};

        for (String illegal : illegalNames) {
            try {
                BouquetStore.createBouquet(context, subId, illegal);
                fail("createBouquet must throw IllegalArgumentException for blank name: '" + illegal + "'");
            } catch (IllegalArgumentException expected) {
                assertNotNull(expected);
            }
        }

        BouquetStore.CustomBouquet b = BouquetStore.createBouquet(context, subId, "Initial");
        for (String illegal : illegalNames) {
            try {
                BouquetStore.renameBouquet(context, subId, b.id, illegal);
                fail("renameBouquet must throw IllegalArgumentException for blank name: '" + illegal + "'");
            } catch (IllegalArgumentException expected) {
                assertNotNull(expected);
            }
        }

        // Leading and trailing spaces should be trimmed
        BouquetStore.CustomBouquet trimmed = BouquetStore.createBouquet(context, subId, "   Spaced Name   ");
        assertEquals("Spaced Name", trimmed.name);

        assertTrue(BouquetStore.renameBouquet(context, subId, trimmed.id, "   Renamed Spaced   "));
        assertEquals("Renamed Spaced", BouquetStore.getBouquet(context, subId, trimmed.id).name);
    }

    /**
     * Adversarial 2.3: Massive Channel List (1,000 Channels) & Operations Stress.
     * Verifies insertion, duplicate rejection, reordering and JSON serialization at scale.
     */
    @Test
    public void testMassiveChannelList1000ChannelsPerformance() throws Exception {
        String subId = "sub_massive";
        BouquetStore.CustomBouquet b = BouquetStore.createBouquet(context, subId, "Megapack");

        int channelCount = 1000;
        long start = System.currentTimeMillis();
        for (int i = 0; i < channelCount; i++) {
            assertTrue(BouquetStore.addChannelToBouquet(context, subId, b.id, "ch_" + i));
        }
        long duration = System.currentTimeMillis() - start;

        BouquetStore.CustomBouquet retrieved = BouquetStore.getBouquet(context, subId, b.id);
        assertEquals(channelCount, retrieved.channelIds.size());
        assertTrue("1,000 channel insertions should take less than 2,000ms", duration < 2000);

        // Duplicate rejection at scale
        assertFalse("Duplicate channel ID must be rejected",
                BouquetStore.addChannelToBouquet(context, subId, b.id, "ch_500"));
        assertEquals(channelCount, BouquetStore.getBouquet(context, subId, b.id).channelIds.size());

        // Reorder channel 999 to index 0
        assertTrue(BouquetStore.reorderChannels(context, subId, b.id, 999, 0));
        BouquetStore.CustomBouquet reordered = BouquetStore.getBouquet(context, subId, b.id);
        assertEquals("ch_999", reordered.channelIds.get(0));
        assertEquals("ch_0", reordered.channelIds.get(1));

        // Export and re-import verification
        JSONArray exported = BouquetStore.exportAllBouquetsJson(context);
        BouquetStore.clearInMemory();
        BouquetStore.importAllBouquetsJson(context, exported);

        BouquetStore.CustomBouquet imported = BouquetStore.getBouquet(context, subId, b.id);
        assertNotNull(imported);
        assertEquals(channelCount, imported.channelIds.size());
        assertEquals("ch_999", imported.channelIds.get(0));
    }

    /**
     * Adversarial 2.4: SubId Cross-Contamination Strict Isolation.
     * Operations targeted at sub_A must never access, mutate, or delete bouquets in sub_B.
     */
    @Test
    public void testSubIdCrossContaminationStrictIsolation() {
        String subA = "sub_alpha";
        String subB = "sub_beta";

        BouquetStore.CustomBouquet bA = BouquetStore.createBouquet(context, subA, "Alpha Bouquet");
        BouquetStore.CustomBouquet bB = BouquetStore.createBouquet(context, subB, "Beta Bouquet");

        assertEquals(1, BouquetStore.getBouquets(context, subA).size());
        assertEquals(1, BouquetStore.getBouquets(context, subB).size());

        // Attack A: Try to add channel to sub_A bouquet via sub_B
        assertFalse("Cross-sub channel addition must fail",
                BouquetStore.addChannelToBouquet(context, subB, bA.id, "ch_rogue"));
        assertEquals(0, BouquetStore.getBouquet(context, subA, bA.id).channelIds.size());

        // Attack B: Try to rename sub_A bouquet via sub_B
        assertFalse("Cross-sub renaming must fail",
                BouquetStore.renameBouquet(context, subB, bA.id, "Compromised"));
        assertEquals("Alpha Bouquet", BouquetStore.getBouquet(context, subA, bA.id).name);

        // Attack C: Try to delete sub_A bouquet via sub_B
        assertFalse("Cross-sub deletion must fail",
                BouquetStore.deleteBouquet(context, subB, bA.id));
        assertEquals(1, BouquetStore.getBouquets(context, subA).size());

        // Attack D: Null or empty subId normalization to "default"
        BouquetStore.CustomBouquet bDef1 = BouquetStore.createBouquet(context, null, "Default 1");
        BouquetStore.CustomBouquet bDef2 = BouquetStore.createBouquet(context, "   ", "Default 2");
        List<BouquetStore.CustomBouquet> defaultList = BouquetStore.getBouquets(context, "default");
        assertTrue(defaultList.size() >= 2);
        assertEquals(1, BouquetStore.getBouquets(context, subA).size());
    }

    /**
     * Adversarial 2.5: Reorder Channel Bounds & Corner Cases.
     */
    @Test
    public void testReorderChannelBoundsAndEdgeCases() {
        String subId = "sub_bounds";
        BouquetStore.CustomBouquet b = BouquetStore.createBouquet(context, subId, "Reorder Test");
        BouquetStore.addChannelToBouquet(context, subId, b.id, "ch_1");
        BouquetStore.addChannelToBouquet(context, subId, b.id, "ch_2");
        BouquetStore.addChannelToBouquet(context, subId, b.id, "ch_3");

        // Negative indices
        assertFalse(BouquetStore.reorderChannels(context, subId, b.id, -1, 1));
        assertFalse(BouquetStore.reorderChannels(context, subId, b.id, 0, -1));

        // Out-of-bounds indices
        assertFalse(BouquetStore.reorderChannels(context, subId, b.id, 3, 0));
        assertFalse(BouquetStore.reorderChannels(context, subId, b.id, 0, 3));
        assertFalse(BouquetStore.reorderChannels(context, subId, b.id, 10, 20));

        // Non-existent bouquet ID
        assertFalse(BouquetStore.reorderChannels(context, subId, "non_existent_id", 0, 1));

        // Same index: no-op but returns true
        assertTrue(BouquetStore.reorderChannels(context, subId, b.id, 1, 1));
        BouquetStore.CustomBouquet check = BouquetStore.getBouquet(context, subId, b.id);
        assertEquals("ch_1", check.channelIds.get(0));
        assertEquals("ch_2", check.channelIds.get(1));
        assertEquals("ch_3", check.channelIds.get(2));
    }

    // =========================================================================
    // 3. FEATURE 11: CATEGORY PRIVACY & PARENTAL LOCKING ADVERSARIAL STRESS TESTS
    // =========================================================================

    /**
     * Adversarial 3.1: Rapid Concurrent Wrong PIN Brute-Force & Race Resistance.
     * 50 threads bombarding the store with wrong PINs must produce 0 unlocks and zero deadlocks.
     */
    @Test
    public void testConcurrentRapidWrongPinEntriesNoDeadlock() throws Exception {
        privacyStore.setPin("7890");
        int threadCount = 40;
        int attemptsPerThread = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);
        AtomicInteger successfulUnlocks = new AtomicInteger(0);

        for (int i = 0; i < threadCount; i++) {
            final int threadId = i;
            pool.execute(() -> {
                try {
                    startLatch.await();
                    for (int j = 0; j < attemptsPerThread; j++) {
                        String guess = String.format(Locale.US, "%04d", (threadId * 100 + j) % 7889);
                        if (privacyStore.unlockSession(guess)) {
                            successfulUnlocks.incrementAndGet();
                        }
                        privacyStore.checkPin("wrong_" + j);
                    }
                } catch (Exception ignored) {
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        assertTrue("Brute force test must complete within 5 seconds",
                doneLatch.await(5, TimeUnit.SECONDS));
        pool.shutdown();

        assertEquals("No wrong PIN must succeed in unlocking the session", 0, successfulUnlocks.get());
        assertFalse("Session must remain strictly locked", privacyStore.isSessionUnlocked());

        // Verification: Correct PIN unlocks immediately
        assertTrue("Correct PIN must unlock session", privacyStore.unlockSession("7890"));
        assertTrue(privacyStore.isSessionUnlocked());
    }

    /**
     * Adversarial 3.2: Sliding Timeout Exact Boundary Conditions (14m59s vs 15m01s).
     * Tests exact millisecond thresholding of the 15-minute sliding session window.
     */
    @Test
    public void testSlidingTimeoutExactBoundaries14m59sVs15m01s() throws Exception {
        privacyStore.setPin("4321");
        assertTrue(privacyStore.unlockSession("4321"));
        assertTrue(privacyStore.isSessionUnlocked());

        Field timestampField = CategoryPrivacyStore.class.getDeclaredField("sSessionUnlockTimestamp");
        timestampField.setAccessible(true);

        long now = System.currentTimeMillis();
        long fifteenMinutesMs = 15 * 60 * 1000L;

        // Boundary A: 14 minutes, 59 seconds elapsed (1,000ms BEFORE expiration)
        long withinWindow = now - (fifteenMinutesMs - 1000L);
        timestampField.setLong(null, withinWindow);

        assertTrue("Session must remain unlocked at 14m 59s elapsed",
                privacyStore.isSessionUnlocked());

        // Boundary B: 15 minutes, 01 seconds elapsed (1,000ms AFTER expiration)
        long expiredWindow = now - (fifteenMinutesMs + 1000L);
        timestampField.setLong(null, expiredWindow);

        assertFalse("Session must expire at 15m 01s elapsed",
                privacyStore.isSessionUnlocked());

        // Verify that expired check automatically reset session state
        long resetTimestamp = timestampField.getLong(null);
        assertEquals("Unlock timestamp must be reset to 0 upon expiration", 0L, resetTimestamp);

        // Boundary C: Sliding refresh activity
        assertTrue(privacyStore.unlockSession("4321"));
        timestampField.setLong(null, now - (10 * 60 * 1000L)); // 10 minutes elapsed
        privacyStore.refreshSessionActivity();

        long refreshedTs = timestampField.getLong(null);
        assertTrue("refreshSessionActivity must reset timestamp to current time",
                Math.abs(System.currentTimeMillis() - refreshedTs) < 500);
        assertTrue(privacyStore.isSessionUnlocked());
    }

    /**
     * Adversarial 3.3: Hidden Category Toggle Without PIN Protection.
     * Verifies that setShowHiddenEnabled(true) cannot reveal hidden categories while session is locked.
     */
    @Test
    public void testHiddenCategoryToggleWithoutPinBlocked() {
        String subId = "sub_hidden_test";
        String catId = "cat_secret";
        privacyStore.hideCategory(subId, catId);
        privacyStore.lockSession();

        assertTrue(privacyStore.isHidden(subId, catId));
        assertFalse("Session must be locked", privacyStore.isSessionUnlocked());

        // Attack: Try to enable show hidden while session is locked
        privacyStore.setShowHiddenEnabled(true);
        assertFalse("isShowHiddenEnabled must remain false if session is locked",
                privacyStore.isShowHiddenEnabled());
        assertFalse("Hidden category must not be displayed while session is locked",
                privacyStore.shouldDisplayCategory(subId, catId));

        // Legitimate unlock
        assertTrue(privacyStore.unlockSession("9630"));
        privacyStore.setShowHiddenEnabled(true);
        assertTrue(privacyStore.isShowHiddenEnabled());
        assertTrue("Hidden category should now be displayed in unlocked session with showHidden=true",
                privacyStore.shouldDisplayCategory(subId, catId));

        // Relock session immediately hides category again
        privacyStore.lockSession();
        assertFalse(privacyStore.isSessionUnlocked());
        assertFalse(privacyStore.isShowHiddenEnabled());
        assertFalse("Relocking session must immediately hide the category again",
                privacyStore.shouldDisplayCategory(subId, catId));
    }

    /**
     * Adversarial 3.4: PIN Validation Rules, Whitespace Trimming & Length Limits.
     */
    @Test
    public void testPinValidationRulesAndLengthBoundaries() {
        // Less than 3 characters
        String[] tooShort = new String[]{"", "1", "12", "  a  "};
        for (String p : tooShort) {
            try {
                privacyStore.setPin(p);
                fail("setPin must throw IllegalArgumentException for PIN < 3 chars: '" + p + "'");
            } catch (IllegalArgumentException expected) {
                assertNotNull(expected);
            }
        }

        // More than 8 characters
        try {
            privacyStore.setPin("123456789");
            fail("setPin must throw IllegalArgumentException for PIN > 8 chars");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected);
        }

        // Valid boundary lengths (3 to 8 characters)
        privacyStore.setPin("123");
        assertEquals("123", privacyStore.getPin());

        privacyStore.setPin("12345678");
        assertEquals("12345678", privacyStore.getPin());

        // Whitespace trimming
        privacyStore.setPin("  abcd  ");
        assertEquals("abcd", privacyStore.getPin());
        assertTrue("Check PIN should match trimmed value", privacyStore.checkPin("abcd"));
        assertTrue("Check PIN input with whitespace should be trimmed", privacyStore.checkPin("  abcd  "));
    }

    /**
     * Adversarial 3.5: Category Lock & Permanent Unlock Lifecycle.
     */
    @Test
    public void testCategoryLockAndPermanentUnlockLifecycle() {
        String subId = "sub_perm";
        String catId = "cat_test";

        assertFalse(privacyStore.isLocked(subId, catId));
        assertTrue(privacyStore.isAccessible(subId, catId));

        privacyStore.lockCategory(subId, catId);
        assertTrue(privacyStore.isLocked(subId, catId));
        assertFalse(privacyStore.isAccessible(subId, catId));

        // Unlock session temporarily
        assertTrue(privacyStore.unlockSession("9630"));
        assertTrue(privacyStore.isAccessible(subId, catId));

        // Relock session
        privacyStore.lockSession();
        assertFalse(privacyStore.isAccessible(subId, catId));

        // Unlock permanently
        privacyStore.unlockCategoryPermanently(subId, catId);
        assertFalse(privacyStore.isLocked(subId, catId));
        assertTrue("Permanently unlocked category must be accessible even when session locked",
                privacyStore.isAccessible(subId, catId));
    }
}
