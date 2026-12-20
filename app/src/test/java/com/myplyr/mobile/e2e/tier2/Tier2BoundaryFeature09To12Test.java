package com.myplyr.mobile.e2e.tier2;

import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

/**
 * Tier 2 — Boundary & Corner Cases: Features 9 through 12 (20 test cases).
 * Authoritative Source: ORIGINAL_REQUEST.md §R3, PROJECT.md §Feature Inventory.
 */
public class Tier2BoundaryFeature09To12Test {

    // ==========================================
    // FEATURE 9 BOUNDARIES (Backup & Restore)
    // ==========================================

    @Test
    public void testRestoreRejectNewerFormatVersion3() throws Exception {
        JSONObject obj = new JSONObject();
        obj.put("format", 3);
        obj.put("timestamp", System.currentTimeMillis());
        JSONObject data = new JSONObject();
        obj.put("data", data);
        obj.put("crc32", ContractHarness.calculateCrc32(data.toString()));

        assertFalse("Format version 3+ must be rejected", ContractHarness.validateBackupIntegrity(obj));
    }

    @Test
    public void testRestoreCorruptedJsonSyntax() {
        // Truncated JSON should fail parsing
        String corruptedJson = "{\"format\": 2, \"data\": {\"links\": [";
        try {
            new JSONObject(corruptedJson);
            fail("Malformed JSON string must throw JSONException");
        } catch (Exception expected) {
            assertNotNull(expected);
        }
    }

    @Test
    public void testRestoreMissingDataSection() throws Exception {
        JSONObject obj = new JSONObject();
        obj.put("format", 2);
        obj.put("timestamp", System.currentTimeMillis());
        obj.put("crc32", 123456L);
        // Missing "data" section

        assertFalse("Backup missing data section must fail validation",
                ContractHarness.validateBackupIntegrity(obj));
    }

    @Test
    public void testBackupEmptyLibrary() throws Exception {
        JSONObject emptyData = new JSONObject();
        emptyData.put("links", new JSONArray());
        emptyData.put("history", new JSONArray());
        emptyData.put("favorites", new JSONArray());
        emptyData.put("subscriptions", new JSONArray());

        JSONObject backup = ContractHarness.createBackupFormat2(emptyData);
        assertEquals(2, backup.getInt("format"));
        assertTrue(ContractHarness.validateBackupIntegrity(backup));
    }

    @Test
    public void testBackupCrc32SensitivityToSingleCharacter() throws Exception {
        JSONObject data = new JSONObject();
        data.put("k", "original_value");
        long crcOriginal = ContractHarness.calculateCrc32(data.toString());

        data.put("k", "original_valuE"); // single case change
        long crcModified = ContractHarness.calculateCrc32(data.toString());

        assertNotEquals("CRC32 must differ upon single character alteration", crcOriginal, crcModified);
    }

    // ==========================================
    // FEATURE 10 BOUNDARIES (Custom Bouquets)
    // ==========================================

    @Test(expected = IllegalArgumentException.class)
    public void testCreateBouquetEmptyOrBlankName() {
        ContractHarness.BouquetManager mgr = new ContractHarness.BouquetManager();
        mgr.createBouquet("sub_1", "   ");
    }

    @Test
    public void testAddDuplicateChannelToBouquet() {
        ContractHarness.BouquetManager mgr = new ContractHarness.BouquetManager();
        ContractHarness.CustomBouquet b = mgr.createBouquet("sub_1", "Kids");
        assertTrue(mgr.addChannelToBouquet("sub_1", b.id, "ch_cartoon"));
        assertFalse("Adding duplicate channel ID must return false",
                mgr.addChannelToBouquet("sub_1", b.id, "ch_cartoon"));
        assertEquals(1, b.channelIds.size());
    }

    @Test
    public void testBouquetSubIdIsolation() {
        ContractHarness.BouquetManager mgr = new ContractHarness.BouquetManager();
        mgr.createBouquet("sub_A", "Bouquet A");
        mgr.createBouquet("sub_B", "Bouquet B");

        List<ContractHarness.CustomBouquet> listA = mgr.getBouquets("sub_A");
        List<ContractHarness.CustomBouquet> listB = mgr.getBouquets("sub_B");

        assertEquals(1, listA.size());
        assertEquals("Bouquet A", listA.get(0).name);
        assertEquals(1, listB.size());
        assertEquals("Bouquet B", listB.get(0).name);
    }

    @Test
    public void testReorderBouquetWithInvalidIndices() {
        ContractHarness.BouquetManager mgr = new ContractHarness.BouquetManager();
        ContractHarness.CustomBouquet b = mgr.createBouquet("sub_1", "Drama");
        mgr.addChannelToBouquet("sub_1", b.id, "ch_1");
        mgr.addChannelToBouquet("sub_1", b.id, "ch_2");

        assertFalse(mgr.reorderChannels("sub_1", b.id, -1, 1));
        assertFalse(mgr.reorderChannels("sub_1", b.id, 0, 99));
        assertEquals("ch_1", b.channelIds.get(0));
    }

    @Test
    public void testBouquetWith500Channels() throws Exception {
        ContractHarness.CustomBouquet b = new ContractHarness.CustomBouquet("b_large", "sub_1", "Giant Bouquet");
        for (int i = 0; i < 500; i++) {
            b.channelIds.add("ch_" + i);
        }
        assertEquals(500, b.channelIds.size());

        JSONObject json = b.toJson();
        ContractHarness.CustomBouquet deserialized = ContractHarness.CustomBouquet.fromJson(json);
        assertEquals(500, deserialized.channelIds.size());
        assertEquals("ch_0", deserialized.channelIds.get(0));
        assertEquals("ch_499", deserialized.channelIds.get(499));
    }

    // ==========================================
    // FEATURE 11 BOUNDARIES (Category Privacy)
    // ==========================================

    @Test(expected = IllegalArgumentException.class)
    public void testPinChangeVerificationInvalidLength() {
        ContractHarness.CategoryPrivacyManager mgr = new ContractHarness.CategoryPrivacyManager();
        mgr.setPin("12"); // too short (< 3)
    }

    @Test
    public void testDefaultPinFallback() {
        ContractHarness.CategoryPrivacyManager mgr = new ContractHarness.CategoryPrivacyManager();
        assertTrue("Default PIN must be 9630", mgr.checkPin("9630"));
    }

    @Test
    public void testLockNonExistentCategoryId() {
        ContractHarness.CategoryPrivacyManager mgr = new ContractHarness.CategoryPrivacyManager();
        assertFalse(mgr.isLocked("sub_1", null));
        assertFalse(mgr.isLocked("sub_1", "unknown_category_999"));
    }

    @Test
    public void testMultipleCategoriesSessionUnlock() {
        ContractHarness.CategoryPrivacyManager mgr = new ContractHarness.CategoryPrivacyManager();
        mgr.lockCategory("sub_1", "cat_1");
        mgr.lockCategory("sub_1", "cat_2");
        mgr.lockCategory("sub_1", "cat_3");

        assertFalse(mgr.isAccessible("sub_1", "cat_1"));
        assertFalse(mgr.isAccessible("sub_1", "cat_2"));
        assertFalse(mgr.isAccessible("sub_1", "cat_3"));

        mgr.unlockSession("9630");
        assertTrue(mgr.isAccessible("sub_1", "cat_1"));
        assertTrue(mgr.isAccessible("sub_1", "cat_2"));
        assertTrue(mgr.isAccessible("sub_1", "cat_3"));
    }

    @Test
    public void testPermanentUnlockCategory() {
        ContractHarness.CategoryPrivacyManager mgr = new ContractHarness.CategoryPrivacyManager();
        mgr.lockCategory("sub_1", "cat_1");
        assertTrue(mgr.isLocked("sub_1", "cat_1"));

        mgr.unlockCategoryPermanently("sub_1", "cat_1");
        assertFalse(mgr.isLocked("sub_1", "cat_1"));
        assertTrue(mgr.isAccessible("sub_1", "cat_1"));
    }

    // ==========================================
    // FEATURE 12 BOUNDARIES (Stream Diagnostic)
    // ==========================================

    @Test
    public void testDiagnosticHttp403Forbidden() {
        ContractHarness.StreamDiagnosticResult res = ContractHarness.evaluateStreamDiagnostic(
                "http://stream/live.m3u8", 80L, 403, null, 0.0, null);
        assertFalse(res.isSuccess);
        assertTrue(res.recommendation.contains("Authentication failed"));
    }

    @Test
    public void testDiagnosticHttp404NotFound() {
        ContractHarness.StreamDiagnosticResult res = ContractHarness.evaluateStreamDiagnostic(
                "http://stream/live.m3u8", 80L, 404, null, 0.0, null);
        assertFalse(res.isSuccess);
        assertTrue(res.recommendation.contains("404"));
    }

    @Test
    public void testDiagnosticInvalidHlsManifest() {
        ContractHarness.StreamDiagnosticResult res = ContractHarness.evaluateStreamDiagnostic(
                "http://stream/live.m3u8", 80L, 200, null, 10.0, "GARBAGE NOT HLS");
        assertFalse(res.isHlsValid);
        assertFalse(res.isSuccess);
        assertTrue(res.recommendation.contains("manifest"));
    }

    @Test
    public void testDiagnosticLowThroughputHighBufferingRisk() {
        ContractHarness.StreamDiagnosticResult res = ContractHarness.evaluateStreamDiagnostic(
                "http://stream/live.m3u8", 350L, 200, null, 1.2, "#EXTM3U\nseg.ts");
        assertFalse(res.isSuccess);
        assertTrue(res.recommendation.contains("buffering risk"));
    }

    @Test
    public void testDiagnosticDirectMp4OrMkvStream() {
        ContractHarness.StreamDiagnosticResult resMp4 = ContractHarness.evaluateStreamDiagnostic(
                "http://stream/movie.mp4", 60L, 200, null, 18.0, null);
        assertTrue("Direct MP4 file should be valid", resMp4.isHlsValid);
        assertTrue(resMp4.isSuccess);

        ContractHarness.StreamDiagnosticResult resMkv = ContractHarness.evaluateStreamDiagnostic(
                "http://stream/series.mkv", 60L, 200, null, 22.0, null);
        assertTrue("Direct MKV file should be valid", resMkv.isHlsValid);
        assertTrue(resMkv.isSuccess);
    }
}
