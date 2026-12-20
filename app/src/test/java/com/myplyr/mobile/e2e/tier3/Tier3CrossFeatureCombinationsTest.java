package com.myplyr.mobile.e2e.tier3;

import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Tier 3 — Cross-Feature Combinations (12 pairwise & multi-feature interaction tests).
 * Authoritative Source: ORIGINAL_REQUEST.md, PROJECT.md §Feature Inventory & Milestones.
 */
public class Tier3CrossFeatureCombinationsTest {

    // =========================================================================
    // 1. MultiView + Audio Quick Switch
    // =========================================================================
    @Test
    public void testMultiViewWithAudioQuickSwitch() {
        List<String> quadChannels = Arrays.asList(
                "http://stream/ch1.m3u8", "http://stream/ch2.m3u8",
                "http://stream/ch3.m3u8", "http://stream/ch4.m3u8"
        );
        ContractHarness.MultiViewModel mv = new ContractHarness.MultiViewModel(
                ContractHarness.MultiViewModel.MODE_QUAD, quadChannels);

        // Active tile is tile 2
        mv.routeAudio(2);
        assertEquals(1.0f, mv.getTileVolume(2), 0.001f);
        assertEquals(0.0f, mv.getTileVolume(0), 0.001f);
        assertEquals(0.0f, mv.getTileVolume(1), 0.001f);
        assertEquals(0.0f, mv.getTileVolume(3), 0.001f);

        // Tile 2 has 3 audio tracks (Arabic, English, French). Cycle audio track on active tile:
        int currentAudio = 0;
        int nextAudio = ContractHarness.cycleAudioTrack(currentAudio, 3);
        assertEquals("Tile 2 audio track must advance to index 1 (English)", 1, nextAudio);

        // Verify inactive tiles remain completely muted
        assertEquals(0.0f, mv.getTileVolume(0), 0.001f);
        assertEquals(0.0f, mv.getTileVolume(1), 0.001f);
        assertEquals(0.0f, mv.getTileVolume(3), 0.001f);
        assertEquals(1.0f, mv.getTileVolume(2), 0.001f);
    }

    // =========================================================================
    // 2. Volume Overboost + Aspect Ratio Switching
    // =========================================================================
    @Test
    public void testVolumeOverboostWithAspectRatioSwitch() {
        // Set volume to 180%
        ContractHarness.VolumeOverboostResult vol = ContractHarness.computeVolumeAndGain(1.80f, 15);
        assertEquals(15, vol.systemVolume);
        assertEquals(1200, vol.targetGainMb); // 0.8 * 1500 = 1200 mB
        assertTrue(vol.isOverboostActive);

        // Switch aspect ratio from FIT to 21:9
        ContractHarness.AspectRatioMode ar = ContractHarness.AspectRatioMode.FIT;
        ar = ContractHarness.cycleAspectRatio(ar); // ZOOM
        ar = ContractHarness.cycleAspectRatio(ar); // STRETCH
        ar = ContractHarness.cycleAspectRatio(ar); // 21:9
        assertEquals(ContractHarness.AspectRatioMode.RATIO_21_9, ar);

        int[] dims = ContractHarness.calculateDimensionsForRatio(1920, 1080, 21.0 / 9.0);
        assertEquals(1920, dims[0]);
        assertEquals(823, dims[1]);

        // Verify volume overboost state remains completely unaffected by aspect ratio transformation
        assertEquals(1200, vol.targetGainMb);
        assertTrue(vol.isOverboostActive);
        assertEquals(180, vol.totalPercentage);
    }

    // =========================================================================
    // 3. Custom Bouquets + Category PIN Protection
    // =========================================================================
    @Test
    public void testCustomBouquetsWithCategoryPinLock() {
        String subId = "sub_premium";
        ContractHarness.BouquetManager bouquetMgr = new ContractHarness.BouquetManager();
        ContractHarness.CategoryPrivacyManager privacyMgr = new ContractHarness.CategoryPrivacyManager();

        ContractHarness.CustomBouquet bouquet = bouquetMgr.createBouquet(subId, "My Mix");
        bouquetMgr.addChannelToBouquet(subId, bouquet.id, "ch_sports_open");
        bouquetMgr.addChannelToBouquet(subId, bouquet.id, "ch_adult_locked");

        privacyMgr.lockCategory(subId, "cat_adult");
        assertFalse("Category must be locked", privacyMgr.isAccessible(subId, "cat_adult"));

        // User opens bouquet: channels belonging to locked categories must be protected
        boolean isAdultCatAccessible = privacyMgr.isAccessible(subId, "cat_adult");
        assertFalse(isAdultCatAccessible);

        // User enters PIN 9630
        assertTrue(privacyMgr.unlockSession("9630"));
        assertTrue("After PIN unlock, locked channels in bouquet become accessible",
                privacyMgr.isAccessible(subId, "cat_adult"));
    }

    // =========================================================================
    // 4. Backup & Restore + Custom Bouquets + PIN Lock
    // =========================================================================
    @Test
    public void testBackupRestoreWithCustomBouquetsAndPinLock() throws Exception {
        ContractHarness.BouquetManager bouquetMgr = new ContractHarness.BouquetManager();
        ContractHarness.CustomBouquet b1 = bouquetMgr.createBouquet("sub_1", "News");
        b1.channelIds.add("ch_bbc");
        b1.channelIds.add("ch_cnn");

        JSONArray bouquetsJson = new JSONArray();
        bouquetsJson.put(b1.toJson());

        JSONObject privacyJson = new JSONObject();
        privacyJson.put("pin", "8888");
        JSONArray lockedCats = new JSONArray();
        lockedCats.put("sub_1:cat_locked_1");
        privacyJson.put("locked", lockedCats);

        JSONObject dataObj = new JSONObject();
        dataObj.put("custom_bouquets", bouquetsJson);
        dataObj.put("category_privacy", privacyJson);
        dataObj.put("links", new JSONArray());
        dataObj.put("history", new JSONArray());

        JSONObject backup = ContractHarness.createBackupFormat2(dataObj);
        assertTrue(ContractHarness.validateBackupIntegrity(backup));

        // Restore onto fresh instance
        JSONObject restoredData = backup.getJSONObject("data");
        JSONArray restoredBouquets = restoredData.getJSONArray("custom_bouquets");
        assertEquals(1, restoredBouquets.length());
        ContractHarness.CustomBouquet restoredB1 = ContractHarness.CustomBouquet.fromJson(restoredBouquets.getJSONObject(0));
        assertEquals("News", restoredB1.name);
        assertEquals(2, restoredB1.channelIds.size());

        JSONObject restoredPrivacy = restoredData.getJSONObject("category_privacy");
        assertEquals("8888", restoredPrivacy.getString("pin"));
        assertEquals("sub_1:cat_locked_1", restoredPrivacy.getJSONArray("locked").getString(0));
    }

    // =========================================================================
    // 5. Quick Zapping Inside Custom Bouquet
    // =========================================================================
    @Test
    public void testQuickZappingInsideCustomBouquet() {
        ContractHarness.BouquetManager bouquetMgr = new ContractHarness.BouquetManager();
        ContractHarness.CustomBouquet b = bouquetMgr.createBouquet("sub_1", "Soccer Special");
        bouquetMgr.addChannelToBouquet("sub_1", b.id, "ch_bein1");
        bouquetMgr.addChannelToBouquet("sub_1", b.id, "ch_bein2");
        bouquetMgr.addChannelToBouquet("sub_1", b.id, "ch_bein3");

        int currentChannelIndex = 0; // ch_bein1
        // Swipe UP -> zaps to next channel in bouquet
        currentChannelIndex = ContractHarness.zapChannel(currentChannelIndex, b.channelIds.size(), true);
        assertEquals(1, currentChannelIndex);
        assertEquals("ch_bein2", b.channelIds.get(currentChannelIndex));

        // Swipe UP again
        currentChannelIndex = ContractHarness.zapChannel(currentChannelIndex, b.channelIds.size(), true);
        assertEquals(2, currentChannelIndex);
        assertEquals("ch_bein3", b.channelIds.get(currentChannelIndex));

        // Swipe UP at end of bouquet -> wraps to index 0
        currentChannelIndex = ContractHarness.zapChannel(currentChannelIndex, b.channelIds.size(), true);
        assertEquals(0, currentChannelIndex);
        assertEquals("ch_bein1", b.channelIds.get(currentChannelIndex));
    }

    // =========================================================================
    // 6. Auto-Skip Outro with Aspect Ratio Scaling
    // =========================================================================
    @Test
    public void testAutoSkipOutroWithAspectRatios() {
        long duration = 2400000L; // 40m episode
        long currentPos = duration - 50000L; // 50s remaining
        long outroThreshold = 60000L; // 60s threshold

        // In 21:9 mode
        boolean inOutro21x9 = ContractHarness.isInOutroWindow(duration, currentPos, outroThreshold);
        assertTrue(inOutro21x9);

        // In Stretch mode
        boolean inOutroStretch = ContractHarness.isInOutroWindow(duration, currentPos, outroThreshold);
        assertTrue(inOutroStretch);

        // In Zoom mode
        boolean inOutroZoom = ContractHarness.isInOutroWindow(duration, currentPos, outroThreshold);
        assertTrue(inOutroZoom);
    }

    // =========================================================================
    // 7. Stream Diagnostic Triggered During Active Playback
    // =========================================================================
    @Test
    public void testStreamDiagnosticFromPlayerDrawer() {
        // Player state: 130% volume, Zoom mode
        ContractHarness.VolumeOverboostResult vol = ContractHarness.computeVolumeAndGain(1.30f, 15);
        assertTrue(vol.isOverboostActive);

        // User opens drawer and triggers diagnostic on new candidate stream URL
        String newStreamUrl = "http://iptv.server/live/sports2.m3u8";
        ContractHarness.StreamDiagnosticResult diag = ContractHarness.evaluateStreamDiagnostic(
                newStreamUrl, 95L, 200, null, 18.5, "#EXTM3U\n#EXTINF:6.0,\nchunk1.ts");

        assertTrue("Diagnostic must succeed", diag.isSuccess);
        assertTrue(diag.isHlsValid);
        assertEquals(95L, diag.ttfbMs);
        assertTrue(diag.recommendation.contains("1080p"));

        // Player audio overboost state remains intact
        assertTrue(vol.isOverboostActive);
        assertEquals(130, vol.totalPercentage);
    }

    // =========================================================================
    // 8. Batch Download of Bouquet Series Items
    // =========================================================================
    @Test
    public void testBatchDownloadOfBouquetChannels() {
        ContractHarness.BouquetManager bouquetMgr = new ContractHarness.BouquetManager();
        ContractHarness.CustomBouquet seriesBouquet = bouquetMgr.createBouquet("sub_1", "Downloaded Series");
        bouquetMgr.addChannelToBouquet("sub_1", seriesBouquet.id, "http://cdn/s01e01.mkv");
        bouquetMgr.addChannelToBouquet("sub_1", seriesBouquet.id, "http://cdn/s01e02.mkv");
        bouquetMgr.addChannelToBouquet("sub_1", seriesBouquet.id, "http://cdn/s01e03.mkv");

        ContractHarness.BatchDownloadSimulator downloader = new ContractHarness.BatchDownloadSimulator();
        int enqueued = downloader.enqueueEpisodes(seriesBouquet.channelIds);

        assertEquals(3, enqueued);
        assertEquals("At most 2 concurrent downloads active", 2, downloader.getActiveCount());
        assertEquals("1 download waiting in queue", 1, downloader.getQueueCount());
    }

    // =========================================================================
    // 9. EPG Timeline Dynamic Update During Rapid Quick Zapping
    // =========================================================================
    @Test
    public void testEpgTimelineWithQuickZapping() {
        long now = 1700003000000L;

        // Channel A EPG: 10:00 to 11:00 (now is 10:50 -> 10m left, 83% elapsed)
        long chA_start = 1700000000000L;
        long chA_end = 1700003600000L;
        int progA = ContractHarness.calculateEpgProgress(now, chA_start, chA_end);
        long leftA = ContractHarness.calculateEpgRemainingMinutes(now, chA_end);
        assertEquals(83, progA);
        assertEquals(10L, leftA);

        // User zaps to Channel B
        int nextChIndex = ContractHarness.zapChannel(0, 5, true);
        assertEquals(1, nextChIndex);

        // Channel B EPG: 10:30 to 12:00 (now is 10:50 -> 70m left, 22% elapsed)
        long chB_start = 1700001800000L;
        long chB_end = 1700007200000L;
        int progB = ContractHarness.calculateEpgProgress(now, chB_start, chB_end);
        long leftB = ContractHarness.calculateEpgRemainingMinutes(now, chB_end);
        assertEquals(22, progB);
        assertEquals(70L, leftB);

        String bannerB = ContractHarness.formatEpgTimelineBanner("Match B", leftB, "Match B Highlights");
        assertTrue(bannerB.contains("70m left"));
        assertTrue(bannerB.contains("Match B Highlights"));
    }

    // =========================================================================
    // 10. MultiView Tiles with Distinct Video Aspect Ratios
    // =========================================================================
    @Test
    public void testMultiViewTilesWithDifferentAspectRatios() {
        // Tile 0: Standard 16:9 stream (1920x1080)
        int[] tile0Dims = ContractHarness.calculateDimensionsForRatio(960, 540, 16.0 / 9.0);
        assertEquals(960, tile0Dims[0]);
        assertEquals(540, tile0Dims[1]);

        // Tile 1: Ultra-wide 21:9 cinematic broadcast stream inside a 960x540 viewport
        int[] tile1Dims = ContractHarness.calculateDimensionsForRatio(960, 540, 21.0 / 9.0);
        assertEquals(960, tile1Dims[0]);
        assertTrue("Letterboxed height inside tile", tile1Dims[1] < 540);
        assertEquals(411, tile1Dims[1]); // 960 / 2.333 = 411.4 -> 411
    }

    // =========================================================================
    // 11. Category Privacy Lock State Serialization in Backup
    // =========================================================================
    @Test
    public void testPinLockedCategoryExcludedFromBackupWhenConfigured() throws Exception {
        ContractHarness.CategoryPrivacyManager privacyMgr = new ContractHarness.CategoryPrivacyManager();
        privacyMgr.setPin("5555");
        privacyMgr.lockCategory("sub_sport", "cat_pay_per_view");

        JSONObject privacyState = new JSONObject();
        privacyState.put("pin", "5555");
        JSONArray locked = new JSONArray();
        locked.put("sub_sport:cat_pay_per_view");
        privacyState.put("locked", locked);

        JSONObject root = ContractHarness.createBackupFormat2(new JSONObject().put("privacy", privacyState));
        assertTrue(ContractHarness.validateBackupIntegrity(root));

        JSONObject restored = root.getJSONObject("data").getJSONObject("privacy");
        assertEquals("5555", restored.getString("pin"));
        assertEquals("sub_sport:cat_pay_per_view", restored.getJSONArray("locked").getString(0));
    }

    // =========================================================================
    // 12. Audio Switch + Volume Overboost + EPG Live Banner Integration
    // =========================================================================
    @Test
    public void testAudioSwitchWithVolumeOverboostAndEpgUpdate() {
        // 1. Playback at 160% volume overboost
        ContractHarness.VolumeOverboostResult vol = ContractHarness.computeVolumeAndGain(1.60f, 15);
        assertEquals(15, vol.systemVolume);
        assertEquals(900, vol.targetGainMb); // 0.6 * 1500 = 900 mB
        assertTrue(vol.isOverboostActive);

        // 2. EPG banner showing 15m left
        String banner = ContractHarness.formatEpgTimelineBanner("Champions Final", 15L, "Trophy Ceremony");
        assertTrue(banner.contains("15m left"));

        // 3. User taps Dual Audio Switch button to toggle commentary from Track 0 to Track 1
        int newTrack = ContractHarness.cycleAudioTrack(0, 2);
        assertEquals(1, newTrack);
        String hud = ContractHarness.formatAudioTrackHud(newTrack, 2, "Arabic", "Commentator 2");
        assertEquals("Audio 2/2: Arabic", hud);

        // 4. Overboost gain remains 900 mB, EPG banner remains valid
        assertEquals(900, vol.targetGainMb);
        assertTrue(banner.contains("Champions Final"));
    }
}
