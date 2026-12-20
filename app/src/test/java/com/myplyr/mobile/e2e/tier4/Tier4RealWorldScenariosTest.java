package com.myplyr.mobile.e2e.tier4;

import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Tier 4 — Real-World Application Scenarios (6 end-to-end user workflows).
 * Authoritative Source: ORIGINAL_REQUEST.md, PROJECT.md §Feature Inventory & Milestones.
 */
public class Tier4RealWorldScenariosTest {

    // =========================================================================
    // Scenario 1: First-Time User Setup & IPTV Onboarding
    // =========================================================================
    @Test
    public void testScenarioFirstTimeUserSetupAndIptvOnboarding() {
        // Step 1: User adds new subscription
        String subId = "sub_live_01";
        ContractHarness.BouquetManager bouquetMgr = new ContractHarness.BouquetManager();

        // Step 2: Catalog loaded with channels
        List<String> liveChannels = Arrays.asList(
                "http://iptv/live/news.m3u8",
                "http://iptv/live/sports.m3u8",
                "http://iptv/live/docs.m3u8"
        );
        assertEquals(3, liveChannels.size());

        // Step 3: User launches player on Channel 1
        int activeChannelIndex = 0;
        String currentStream = liveChannels.get(activeChannelIndex);
        assertEquals("http://iptv/live/news.m3u8", currentStream);

        // Step 4: EPG Timeline shows active program
        long now = 1700001800000L;
        long progStart = 1700000000000L;
        long progEnd = 1700003600000L;
        int progress = ContractHarness.calculateEpgProgress(now, progStart, progEnd);
        long remaining = ContractHarness.calculateEpgRemainingMinutes(now, progEnd);
        assertEquals(50, progress);
        assertEquals(30L, remaining);
        String epgBanner = ContractHarness.formatEpgTimelineBanner("World News Live", remaining, "Business Today");
        assertTrue(epgBanner.contains("World News Live"));
        assertTrue(epgBanner.contains("30m left"));

        // Step 5: User adjusts volume within normal range (80%)
        ContractHarness.VolumeOverboostResult vol = ContractHarness.computeVolumeAndGain(0.80f, 15);
        assertEquals(12, vol.systemVolume);
        assertEquals(0, vol.targetGainMb);
        assertFalse("Overboost must not be active for 80% volume", vol.isOverboostActive);
    }

    // =========================================================================
    // Scenario 2: Sports Fan Match Day MultiView & Audio Routing
    // =========================================================================
    @Test
    public void testScenarioSportsFanMatchDayMultiView() {
        // Step 1: User launches MultiView Dual (50/50) with Match A and Match B
        List<String> matchStreams = new ArrayList<>(Arrays.asList(
                "http://sports/matchA_real_vs_barca.m3u8",
                "http://sports/matchB_city_vs_liverpool.m3u8"
        ));
        ContractHarness.MultiViewModel mv = new ContractHarness.MultiViewModel(
                ContractHarness.MultiViewModel.MODE_DUAL, matchStreams);

        assertEquals(2, mv.getActiveViewportCount());
        assertEquals(0, mv.getActiveTileIndex());
        assertEquals(1.0f, mv.getTileVolume(0), 0.001f);
        assertEquals(0.0f, mv.getTileVolume(1), 0.001f);

        // Step 2: Switch commentary on Match A from Arabic (Track 0) to English (Track 1)
        int matchAAudio = ContractHarness.cycleAudioTrack(0, 3);
        assertEquals(1, matchAAudio);
        String matchAHud = ContractHarness.formatAudioTrackHud(matchAAudio, 3, "English", "English Commentary");
        assertEquals("Audio 2/3: English", matchAHud);

        // Step 3: Match B has a goal opportunity! User taps Tile 1 to switch audio focus
        mv.routeAudio(1);
        assertEquals(1, mv.getActiveTileIndex());
        assertEquals("Tile 0 must now be muted", 0.0f, mv.getTileVolume(0), 0.001f);
        assertEquals("Tile 1 must now have full volume", 1.0f, mv.getTileVolume(1), 0.001f);

        // Step 4: Two more matches kick off; user toggles to Quad View (4 channels)
        mv.setMode(ContractHarness.MultiViewModel.MODE_QUAD);
        mv.setChannelForTile(2, "http://sports/matchC_bayern.m3u8");
        mv.setChannelForTile(3, "http://sports/matchD_psg.m3u8");

        assertEquals(4, mv.getActiveViewportCount());
        assertEquals("Audio must remain focused on Tile 1", 1, mv.getActiveTileIndex());
        assertEquals(1.0f, mv.getTileVolume(1), 0.001f);
        assertEquals(0.0f, mv.getTileVolume(2), 0.001f);
        assertEquals(0.0f, mv.getTileVolume(3), 0.001f);
    }

    // =========================================================================
    // Scenario 3: Parental Control Category Lockdown & Session Unlock
    // =========================================================================
    @Test
    public void testScenarioParentalControlLockdown() {
        ContractHarness.CategoryPrivacyManager privacyMgr = new ContractHarness.CategoryPrivacyManager();
        String subId = "sub_family";

        // Step 1: User configures new custom PIN "4321"
        privacyMgr.setPin("4321");
        assertTrue(privacyMgr.checkPin("4321"));
        assertFalse(privacyMgr.checkPin("9630")); // old default rejected

        // Step 2: Lock adult and age-restricted categories
        privacyMgr.lockCategory(subId, "cat_xxx_adult");
        privacyMgr.lockCategory(subId, "cat_violence_18");
        privacyMgr.hideCategory(subId, "cat_unwanted_shopping");

        // Step 3: Child uses app; categories are locked & hidden
        assertFalse(privacyMgr.isAccessible(subId, "cat_xxx_adult"));
        assertFalse(privacyMgr.isAccessible(subId, "cat_violence_18"));
        assertTrue(privacyMgr.isHidden(subId, "cat_unwanted_shopping"));

        // Step 4: Child tries entering wrong PIN
        assertFalse(privacyMgr.unlockSession("0000"));
        assertFalse(privacyMgr.isAccessible(subId, "cat_xxx_adult"));

        // Step 5: Parent enters PIN "4321"
        assertTrue(privacyMgr.unlockSession("4321"));
        assertTrue(privacyMgr.isSessionUnlocked());
        assertTrue(privacyMgr.isAccessible(subId, "cat_xxx_adult"));
        assertTrue(privacyMgr.isAccessible(subId, "cat_violence_18"));

        // Step 6: Parent leaves app; session locks again
        privacyMgr.lockSession();
        assertFalse(privacyMgr.isSessionUnlocked());
        assertFalse(privacyMgr.isAccessible(subId, "cat_xxx_adult"));
    }

    // =========================================================================
    // Scenario 4: Series Binge Marathon with Background Batch Download
    // =========================================================================
    @Test
    public void testScenarioSeriesBingeMarathonAndBatchDownload() {
        // Step 1: User opens series view and batch-downloads Season 1 (6 episodes)
        ContractHarness.BatchDownloadSimulator downloader = new ContractHarness.BatchDownloadSimulator();
        List<String> s1Episodes = Arrays.asList(
                "http://cdn/show_s01e01.mkv", "http://cdn/show_s01e02.mkv",
                "http://cdn/show_s01e03.mkv", "http://cdn/show_s01e04.mkv",
                "http://cdn/show_s01e05.mkv", "http://cdn/show_s01e06.mkv"
        );
        downloader.enqueueEpisodes(s1Episodes);
        assertEquals(2, downloader.getActiveCount()); // 2 parallel max
        assertEquals(4, downloader.getQueueCount()); // 4 queued

        // Step 2: User starts watching Episode 1 (duration: 45m = 2700s)
        long ep1Duration = 2700000L;
        long outroWindow = 60000L; // 60s threshold

        // While watching at 20m: outro chip is not visible
        assertFalse(ContractHarness.isInOutroWindow(ep1Duration, 1200000L, outroWindow));

        // Reaching credits at 44m15s (45s left): auto-skip outro triggers!
        long creditsPos = ep1Duration - 45000L;
        assertTrue(ContractHarness.isInOutroWindow(ep1Duration, creditsPos, outroWindow));

        // Step 3: Countdown completes -> player transitions to Episode 2
        // Meanwhile, DownloadService finishes episode 1 & 2 in background
        downloader.completeDownload("http://cdn/show_s01e01.mkv");
        downloader.completeDownload("http://cdn/show_s01e02.mkv");

        assertEquals(2, downloader.getCompletedCount());
        assertEquals("Queue pumped, episodes 3 and 4 now active", 2, downloader.getActiveCount());
        assertEquals(2, downloader.getQueueCount());
    }

    // =========================================================================
    // Scenario 5: Network Troubleshooting & Stream Diagnostic
    // =========================================================================
    @Test
    public void testScenarioNetworkTroubleshootingAndStreamDiagnostic() {
        // Step 1: User experiences buffering on live channel
        String bufferingChannel = "http://iptv.server/live/news_hd.m3u8";

        // Step 2: User launches Stream Diagnostic from control drawer
        // Phase 1: Ping/TTFB (115ms)
        // Phase 2: Response code 200 OK
        // Phase 3: Throughput 16.8 Mbps
        // Phase 4: HLS manifest parsing
        String hlsManifest = "#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:6.0,\nseg1.ts\n#EXTINF:6.0,\nseg2.ts";
        ContractHarness.StreamDiagnosticResult report = ContractHarness.evaluateStreamDiagnostic(
                bufferingChannel, 115L, 200, null, 16.8, hlsManifest);

        // Step 3: Diagnostic verification
        assertTrue("Stream diagnostic must complete successfully", report.isSuccess);
        assertTrue("HLS playlist format must be confirmed valid", report.isHlsValid);
        assertEquals(115L, report.ttfbMs);
        assertEquals(16.8, report.throughputMbps, 0.01);
        assertTrue(report.recommendation.contains("1080p"));

        // Step 4: User uses Quick Zapping center swipe to switch to mirror stream
        int currentChannelIndex = 0;
        int nextMirrorIndex = ContractHarness.zapChannel(currentChannelIndex, 5, true);
        assertEquals(1, nextMirrorIndex);
    }

    // =========================================================================
    // Scenario 6: Full Disaster Recovery & Migration
    // =========================================================================
    @Test
    public void testScenarioFullDisasterRecoveryMigration() throws Exception {
        // Step 1: Setup extensive app data on old phone
        ContractHarness.BouquetManager bouquetMgr = new ContractHarness.BouquetManager();
        ContractHarness.CustomBouquet b1 = bouquetMgr.createBouquet("sub_alpha", "Premier Sports");
        b1.channelIds.add("ch_101");
        b1.channelIds.add("ch_102");
        b1.channelIds.add("ch_103");

        ContractHarness.CustomBouquet b2 = bouquetMgr.createBouquet("sub_alpha", "Kids & Cartoons");
        b2.channelIds.add("ch_201");
        b2.channelIds.add("ch_202");

        JSONObject privacy = new JSONObject();
        privacy.put("pin", "7788");
        JSONArray locked = new JSONArray();
        locked.put("sub_alpha:cat_private");
        privacy.put("locked", locked);

        JSONArray subscriptions = new JSONArray();
        JSONObject sub1 = new JSONObject();
        sub1.put("id", 1001L);
        sub1.put("name", "Alpha IPTV VIP");
        sub1.put("server", "http://alpha.iptv:8080");
        subscriptions.put(sub1);

        JSONArray history = new JSONArray();
        for (int i = 0; i < 25; i++) {
            JSONObject h = new JSONObject();
            h.put("title", "History Item " + i);
            h.put("url", "http://stream/item_" + i + ".mp4");
            history.put(h);
        }

        JSONObject libraryData = new JSONObject();
        libraryData.put("subscriptions", subscriptions);
        libraryData.put("history", history);
        JSONArray bouquetsJson = new JSONArray();
        bouquetsJson.put(b1.toJson());
        bouquetsJson.put(b2.toJson());
        libraryData.put("custom_bouquets", bouquetsJson);
        libraryData.put("category_privacy", privacy);

        // Step 2: One-Click Export to JSON Format 2
        JSONObject backup = ContractHarness.createBackupFormat2(libraryData);
        assertEquals(2, backup.getInt("format"));
        assertTrue(backup.getLong("timestamp") > 0);
        assertTrue(ContractHarness.validateBackupIntegrity(backup));

        // Step 3: Simulate fresh phone / app installation
        // Clear all state
        ContractHarness.BouquetManager newDeviceBouquetMgr = new ContractHarness.BouquetManager();
        assertEquals(0, newDeviceBouquetMgr.getBouquets("sub_alpha").size());

        // Step 4: Import backup file into new device
        assertTrue(ContractHarness.validateBackupIntegrity(backup));
        JSONObject restoredData = backup.getJSONObject("data");

        // Step 5: Verify 100% data recovery
        JSONArray restoredSubs = restoredData.getJSONArray("subscriptions");
        assertEquals(1, restoredSubs.length());
        assertEquals("Alpha IPTV VIP", restoredSubs.getJSONObject(0).getString("name"));

        JSONArray restoredHistory = restoredData.getJSONArray("history");
        assertEquals(25, restoredHistory.length());

        JSONArray restoredBouquets = restoredData.getJSONArray("custom_bouquets");
        assertEquals(2, restoredBouquets.length());
        ContractHarness.CustomBouquet restoredB1 = ContractHarness.CustomBouquet.fromJson(restoredBouquets.getJSONObject(0));
        assertEquals("Premier Sports", restoredB1.name);
        assertEquals(3, restoredB1.channelIds.size());

        JSONObject restoredPrivacy = restoredData.getJSONObject("category_privacy");
        assertEquals("7788", restoredPrivacy.getString("pin"));
        assertEquals("sub_alpha:cat_private", restoredPrivacy.getJSONArray("locked").getString(0));
    }
}
