package com.myplyr.mobile.e2e.challenger;

import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Empirical Adversarial Challenger Cross-Feature Stress Verification for Milestone 1 (M1).
 * Features 1, 2, 3, 4: MultiView, Quick Zapping & Drawer, Dual Audio Switch, EPG Timeline.
 */
public class M1ChallengerStressTest {

    // =========================================================================
    // 1. MultiView / Quad View Stress Tests
    // =========================================================================

    @Test
    public void testMultiViewRapidModeSwitchingStress() {
        List<String> urls = Arrays.asList(
                "http://stream.org/ch1.m3u8", "http://stream.org/ch2.m3u8",
                "http://stream.org/ch3.m3u8", "http://stream.org/ch4.m3u8"
        );
        ContractHarness.MultiViewModel mv = new ContractHarness.MultiViewModel(
                ContractHarness.MultiViewModel.MODE_DUAL, urls);

        for (int i = 0; i < 2000; i++) {
            int targetMode = (i % 2 == 0) ? ContractHarness.MultiViewModel.MODE_QUAD : ContractHarness.MultiViewModel.MODE_DUAL;
            mv.setMode(targetMode);

            assertEquals(targetMode, mv.getActiveViewportCount());
            assertTrue("Active tile index must always be strictly less than current mode",
                    mv.getActiveTileIndex() < targetMode);

            // Invariant: exactly one tile has volume 1.0f, all others have 0.0f
            int activeVolumeCount = 0;
            for (int t = 0; t < 4; t++) {
                float vol = mv.getTileVolume(t);
                if (t == mv.getActiveTileIndex()) {
                    assertEquals("Active tile must have 1.0f volume", 1.0f, vol, 0.001f);
                    activeVolumeCount++;
                } else {
                    assertEquals("Inactive tile " + t + " must have 0.0f volume", 0.0f, vol, 0.001f);
                }
            }
            assertEquals("Only 1 tile must be active", 1, activeVolumeCount);
        }
    }

    @Test
    public void testMultiViewAudioRoutingExtremeFuzzing() {
        ContractHarness.MultiViewModel mv = new ContractHarness.MultiViewModel(
                ContractHarness.MultiViewModel.MODE_QUAD, null);

        int[] adversarialIndices = {
                Integer.MIN_VALUE, -99999, -1, 0, 1, 2, 3, 4, 5, 100, 999999, Integer.MAX_VALUE
        };

        for (int idx : adversarialIndices) {
            mv.routeAudio(idx);
            int active = mv.getActiveTileIndex();
            assertTrue("Active tile index must be within valid viewport range [0, 3]", active >= 0 && active < 4);
            assertEquals("Active tile volume must be 1.0f", 1.0f, mv.getTileVolume(active), 0.001f);

            for (int t = 0; t < 4; t++) {
                if (t != active) {
                    assertEquals("Tile " + t + " must be muted", 0.0f, mv.getTileVolume(t), 0.001f);
                }
            }
        }
    }

    @Test
    public void testMultiViewLargeChannelCatalogIngestion() {
        int largeCount = 10000;
        List<String> largeCatalog = new ArrayList<>(largeCount);
        for (int i = 0; i < largeCount; i++) {
            largeCatalog.add("http://live.cdn.net/channel_" + i + ".m3u8");
        }

        ContractHarness.MultiViewModel mv = new ContractHarness.MultiViewModel(
                ContractHarness.MultiViewModel.MODE_QUAD, largeCatalog);

        assertEquals(4, mv.getActiveViewportCount());
        assertEquals(largeCatalog.get(0), mv.getChannelForTile(0));
        assertEquals(largeCatalog.get(1), mv.getChannelForTile(1));
        assertEquals(largeCatalog.get(2), mv.getChannelForTile(2));
        assertEquals(largeCatalog.get(3), mv.getChannelForTile(3));

        // Dynamically assign arbitrary high index channel
        mv.setChannelForTile(2, largeCatalog.get(9999));
        assertEquals(largeCatalog.get(9999), mv.getChannelForTile(2));
    }

    @Test
    public void testMultiViewNullAndEmptyChannelAssignments() {
        ContractHarness.MultiViewModel mv = new ContractHarness.MultiViewModel(
                ContractHarness.MultiViewModel.MODE_DUAL, null);

        mv.setChannelForTile(0, null);
        assertNull(mv.getChannelForTile(0));

        mv.setChannelForTile(1, "");
        assertEquals("", mv.getChannelForTile(1));

        // Negative index query
        assertEquals("", mv.getChannelForTile(-1));
        // Out of bounds query
        assertEquals("", mv.getChannelForTile(500));
    }

    // =========================================================================
    // 2. Quick Zapping & Screen Partitioning Stress Tests
    // =========================================================================

    @Test
    public void testScreenPartitioningExactBoundaries() {
        // Left 25%: Brightness (< 0.25f)
        assertEquals(ContractHarness.ScreenZone.BRIGHTNESS, ContractHarness.determineScreenZone(0.0f));
        assertEquals(ContractHarness.ScreenZone.BRIGHTNESS, ContractHarness.determineScreenZone(0.10f));
        assertEquals(ContractHarness.ScreenZone.BRIGHTNESS, ContractHarness.determineScreenZone(0.24999f));

        // Center 50%: Zapping (0.25f to 0.75f)
        assertEquals(ContractHarness.ScreenZone.ZAPPING, ContractHarness.determineScreenZone(0.25f));
        assertEquals(ContractHarness.ScreenZone.ZAPPING, ContractHarness.determineScreenZone(0.50f));
        assertEquals(ContractHarness.ScreenZone.ZAPPING, ContractHarness.determineScreenZone(0.75f));

        // Right 25%: Volume (> 0.75f)
        assertEquals(ContractHarness.ScreenZone.VOLUME, ContractHarness.determineScreenZone(0.75001f));
        assertEquals(ContractHarness.ScreenZone.VOLUME, ContractHarness.determineScreenZone(0.90f));
        assertEquals(ContractHarness.ScreenZone.VOLUME, ContractHarness.determineScreenZone(1.0f));
    }

    @Test
    public void testQuickZappingContinuousForwardAndBackwardCycles() {
        int total = 13;
        int current = 0;

        // 130,000 forward steps
        for (int step = 1; step <= 130000; step++) {
            current = ContractHarness.zapChannel(current, total, true);
            assertEquals("Forward step mismatch", step % total, current);
        }

        // 130,000 backward steps
        for (int step = 1; step <= 130000; step++) {
            current = ContractHarness.zapChannel(current, total, false);
            int expected = (total - (step % total)) % total;
            assertEquals("Backward step mismatch", expected, current);
        }
    }

    @Test
    public void testQuickZappingExtremeSizes() {
        // Zero channels
        assertEquals(0, ContractHarness.zapChannel(0, 0, true));
        assertEquals(0, ContractHarness.zapChannel(0, 0, false));

        // Single channel
        assertEquals(0, ContractHarness.zapChannel(0, 1, true));
        assertEquals(0, ContractHarness.zapChannel(0, 1, false));

        // Two channels
        assertEquals(1, ContractHarness.zapChannel(0, 2, true));
        assertEquals(0, ContractHarness.zapChannel(1, 2, true));
        assertEquals(1, ContractHarness.zapChannel(0, 2, false));
        assertEquals(0, ContractHarness.zapChannel(1, 2, false));

        // 50,000 channels boundary wrap
        int large = 50000;
        assertEquals(0, ContractHarness.zapChannel(large - 1, large, true));
        assertEquals(large - 1, ContractHarness.zapChannel(0, large, false));
    }

    // =========================================================================
    // 3. Dual Audio Quick Switch Stress Tests
    // =========================================================================

    @Test
    public void testDualAudioCyclicAdvancementStress() {
        // 0 tracks
        assertEquals(0, ContractHarness.cycleAudioTrack(0, 0));
        // 1 track
        assertEquals(0, ContractHarness.cycleAudioTrack(0, 1));

        // 2 tracks (Dual audio switcher common case)
        int selected = 0;
        for (int i = 0; i < 1000; i++) {
            selected = ContractHarness.cycleAudioTrack(selected, 2);
            assertEquals((i + 1) % 2, selected);
        }

        // 7 multi-commentator tracks
        selected = 0;
        for (int i = 0; i < 7000; i++) {
            selected = ContractHarness.cycleAudioTrack(selected, 7);
            assertEquals((i + 1) % 7, selected);
        }
    }

    @Test
    public void testDualAudioHudFormattingEdgeCases() {
        // Normal English track
        String hud1 = ContractHarness.formatAudioTrackHud(0, 2, "English", "Main Track");
        assertEquals("Audio 1/2: English", hud1);

        // Track with null language, fallback to name
        String hud2 = ContractHarness.formatAudioTrackHud(1, 2, null, "Arabic Commentator");
        assertEquals("Audio 2/2: Arabic Commentator", hud2);

        // Track with empty language and empty name
        String hud3 = ContractHarness.formatAudioTrackHud(0, 1, "", "");
        assertEquals("Audio 1/1", hud3);

        // Track with Arabic RTL language string
        String hud4 = ContractHarness.formatAudioTrackHud(0, 3, "العربية (معلق أول)", null);
        assertTrue(hud4.startsWith("Audio 1/3: العربية"));
    }

    // =========================================================================
    // 4. EPG Timeline & What's On Now Banner Stress Tests
    // =========================================================================

    @Test
    public void testEpgProgressZeroAndInvertedDurations() {
        long now = 1700000500000L;

        // Zero duration (start == end) -> must safely return 0 without / by zero
        assertEquals(0, ContractHarness.calculateEpgProgress(now, 1700000000000L, 1700000000000L));

        // Inverted timestamps (end < start) -> must safely return 0
        assertEquals(0, ContractHarness.calculateEpgProgress(now, 1700001000000L, 1700000000000L));
    }

    @Test
    public void testEpgProgressClampAtBoundaries() {
        long start = 1700000000000L;
        long end = 1700003600000L; // 1 hour duration

        // Exactly at start
        assertEquals(0, ContractHarness.calculateEpgProgress(start, start, end));
        assertEquals(60L, ContractHarness.calculateEpgRemainingMinutes(start, end));

        // Before start (future program)
        assertEquals(0, ContractHarness.calculateEpgProgress(start - 500000L, start, end));

        // Exactly 50%
        assertEquals(50, ContractHarness.calculateEpgProgress(start + 1800000L, start, end));
        assertEquals(30L, ContractHarness.calculateEpgRemainingMinutes(start + 1800000L, end));

        // Exactly at end
        assertEquals(100, ContractHarness.calculateEpgProgress(end, start, end));
        assertEquals(0L, ContractHarness.calculateEpgRemainingMinutes(end, end));

        // After end (past program)
        assertEquals(100, ContractHarness.calculateEpgProgress(end + 500000L, start, end));
        assertEquals(0L, ContractHarness.calculateEpgRemainingMinutes(end + 500000L, end));
    }

    @Test
    public void testEpgBannerFormattingEdgeCases() {
        // Null current title, null next title
        String b1 = ContractHarness.formatEpgTimelineBanner(null, 0L, null);
        assertEquals("Live Stream", b1);

        // Active title with remaining minutes
        String b2 = ContractHarness.formatEpgTimelineBanner("El Clásico", 45L, "Post-Match Analysis");
        assertTrue(b2.contains("El Clásico"));
        assertTrue(b2.contains("(45m left)"));
        assertTrue(b2.contains("• Next: Post-Match Analysis"));

        // Special Arabic unicode characters
        String b3 = ContractHarness.formatEpgTimelineBanner("مباراة القمة بث مباشر ⚽", 15L, "استوديو التحليل 🎙");
        assertTrue(b3.contains("مباراة القمة بث مباشر ⚽"));
        assertTrue(b3.contains("(15m left)"));
        assertTrue(b3.contains("استوديو التحليل 🎙"));
    }

    // =========================================================================
    // 5. Cross-Feature Stress Combinations
    // =========================================================================

    @Test
    public void testMultiViewModeToggleWithActiveTileAudioPreservation() {
        List<String> quadChannels = Arrays.asList(
                "http://stream/ch0.m3u8", "http://stream/ch1.m3u8",
                "http://stream/ch2.m3u8", "http://stream/ch3.m3u8"
        );
        ContractHarness.MultiViewModel mv = new ContractHarness.MultiViewModel(
                ContractHarness.MultiViewModel.MODE_QUAD, quadChannels);

        // Tile 1 active in Quad mode
        mv.routeAudio(1);
        assertEquals(1, mv.getActiveTileIndex());
        assertEquals(1.0f, mv.getTileVolume(1), 0.001f);

        // Toggle to Dual mode: Tile 1 is in dual mode (viewport 0 and 1), so Tile 1 must remain active!
        mv.setMode(ContractHarness.MultiViewModel.MODE_DUAL);
        assertEquals(1, mv.getActiveTileIndex());
        assertEquals(1.0f, mv.getTileVolume(1), 0.001f);
        assertEquals(0.0f, mv.getTileVolume(0), 0.001f);

        // Now set audio to Tile 3 in Quad mode
        mv.setMode(ContractHarness.MultiViewModel.MODE_QUAD);
        mv.routeAudio(3);
        assertEquals(3, mv.getActiveTileIndex());
        assertEquals(1.0f, mv.getTileVolume(3), 0.001f);

        // Switching back to Dual mode: Tile 3 is now hidden/inactive, so audio must fallback to Tile 0!
        mv.setMode(ContractHarness.MultiViewModel.MODE_DUAL);
        assertEquals("Audio must reset to tile 0 when former active tile is hidden", 0, mv.getActiveTileIndex());
        assertEquals(1.0f, mv.getTileVolume(0), 0.001f);
        assertEquals(0.0f, mv.getTileVolume(1), 0.001f);
        assertEquals(0.0f, mv.getTileVolume(2), 0.001f);
        assertEquals(0.0f, mv.getTileVolume(3), 0.001f);
    }

    @Test
    public void testZappingWithRapidEpgTimelineUpdates() {
        int channelCount = 20;
        int activeChannel = 0;
        long baseTime = 1700000000000L;

        for (int i = 0; i < 100; i++) {
            // Zap forward
            activeChannel = ContractHarness.zapChannel(activeChannel, channelCount, true);
            assertTrue(activeChannel >= 0 && activeChannel < channelCount);

            // Fetch EPG for this channel
            long progStart = baseTime + (activeChannel * 3600000L);
            long progEnd = progStart + 3600000L;
            long now = progStart + 1200000L; // 20 mins in

            int progress = ContractHarness.calculateEpgProgress(now, progStart, progEnd);
            long remaining = ContractHarness.calculateEpgRemainingMinutes(now, progEnd);

            assertEquals(33, progress);
            assertEquals(40L, remaining);

            String banner = ContractHarness.formatEpgTimelineBanner("Channel " + activeChannel + " Live", remaining, "Next Up");
            assertTrue(banner.contains("Channel " + activeChannel + " Live"));
        }
    }

    @Test
    public void testProductionClassesIntegrity() {
        assertTrue("MultiViewActivity class must exist in production bytecode",
                ContractHarness.isClassAvailable("com.myplyr.mobile.MultiViewActivity"));
        assertTrue("PlayerActivity class must exist in production bytecode",
                ContractHarness.isClassAvailable("com.myplyr.mobile.PlayerActivity"));
        assertTrue("IptvBrowseActivity class must exist in production bytecode",
                ContractHarness.isClassAvailable("com.myplyr.mobile.IptvBrowseActivity"));
    }
}
