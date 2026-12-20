package com.myplyr.mobile.e2e.tier1;

import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Tier 1 — Feature 9: One-Click Backup & Restore.
 * Authoritative Source: ORIGINAL_REQUEST.md §R3, PROJECT.md §9 & §Interface Contracts.
 */
public class Tier1Feature09BackupRestoreTest {

    @Test
    public void testBackupFormat2JsonRootStructure() throws Exception {
        JSONObject data = new JSONObject();
        data.put("links", new JSONArray());
        data.put("history", new JSONArray());

        JSONObject backup = ContractHarness.createBackupFormat2(data);
        assertEquals("Format version must be 2", 2, backup.getInt("format"));
        assertTrue("Timestamp must be positive long", backup.getLong("timestamp") > 0);
        assertTrue("CRC32 must be present and non-zero", backup.getLong("crc32") != 0);
        assertNotNull("Data section must be present", backup.getJSONObject("data"));
    }

    @Test
    public void testBackupDataSectionContainsAll8Keys() throws Exception {
        JSONObject data = new JSONObject();
        data.put("links", new JSONArray());
        data.put("history", new JSONArray());
        data.put("favorites", new JSONArray());
        data.put("series", new JSONObject());
        data.put("subscriptions", new JSONArray());
        data.put("settings", new JSONObject());
        data.put("custom_bouquets", new JSONArray());
        data.put("category_privacy", new JSONObject());

        JSONObject backup = ContractHarness.createBackupFormat2(data);
        JSONObject restoredData = backup.getJSONObject("data");

        String[] requiredKeys = new String[]{
                "links", "history", "favorites", "series",
                "subscriptions", "settings", "custom_bouquets", "category_privacy"
        };
        for (String key : requiredKeys) {
            assertTrue("Backup data must contain section: " + key, restoredData.has(key));
        }
    }

    @Test
    public void testBackupCrc32IntegrityValidation() throws Exception {
        JSONObject data = new JSONObject();
        data.put("test_key", "test_value_12345");

        JSONObject backup = ContractHarness.createBackupFormat2(data);
        assertTrue("Valid backup must pass CRC32 integrity check",
                ContractHarness.validateBackupIntegrity(backup));

        // Tamper with data
        JSONObject tamperedData = new JSONObject();
        tamperedData.put("test_key", "tampered_value");
        backup.put("data", tamperedData);

        assertFalse("Tampered backup data must fail CRC32 integrity check",
                ContractHarness.validateBackupIntegrity(backup));
    }

    @Test
    public void testRestoreFormat2SuccessfulRoundtrip() throws Exception {
        JSONObject originalData = new JSONObject();
        originalData.put("fav_count", 42);
        originalData.put("sub_name", "VIP Sports HD");

        JSONObject backup = ContractHarness.createBackupFormat2(originalData);
        assertTrue(ContractHarness.validateBackupIntegrity(backup));

        JSONObject restored = backup.getJSONObject("data");
        assertEquals(42, restored.getInt("fav_count"));
        assertEquals("VIP Sports HD", restored.getString("sub_name"));
    }

    @Test
    public void testRestoreFormat1BackwardCompatibility() throws Exception {
        JSONObject format1 = new JSONObject();
        format1.put("format", 1);
        format1.put("timestamp", 1690000000000L);
        JSONObject data = new JSONObject();
        data.put("links", new JSONArray());
        data.put("history", new JSONArray());
        data.put("favorites", new JSONArray());
        format1.put("crc32", ContractHarness.calculateCrc32(data.toString()));
        format1.put("data", data);

        assertTrue("Format 1 backups must be accepted for backward compatibility",
                ContractHarness.validateBackupIntegrity(format1));
        assertEquals(1, format1.getInt("format"));
    }
}
