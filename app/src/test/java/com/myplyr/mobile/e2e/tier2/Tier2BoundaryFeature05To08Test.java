package com.myplyr.mobile.e2e.tier2;

import com.myplyr.mobile.DownloadHelper;
import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Tier 2 — Boundary & Corner Cases: Features 5 through 8 (20 test cases).
 * Authoritative Source: ORIGINAL_REQUEST.md §R2, PROJECT.md §Feature Inventory.
 */
public class Tier2BoundaryFeature05To08Test {

    // ==========================================
    // FEATURE 5 BOUNDARIES (Batch Downloader)
    // ==========================================

    @Test
    public void testBatchDownloadEmptyList() {
        ContractHarness.BatchDownloadSimulator sim = new ContractHarness.BatchDownloadSimulator();
        assertEquals(0, sim.enqueueEpisodes(Collections.emptyList()));
        assertEquals(0, sim.enqueueEpisodes(null));
        assertEquals(0, sim.getActiveCount());
        assertEquals(0, sim.getQueueCount());
    }

    @Test
    public void testBatchDownloadNullEpisodeItem() {
        ContractHarness.BatchDownloadSimulator sim = new ContractHarness.BatchDownloadSimulator();
        List<String> list = Arrays.asList("http://valid/ep1.mkv", null, "   ", "http://valid/ep2.mkv");
        int count = sim.enqueueEpisodes(list);
        assertEquals("Null and blank URLs must be skipped", 2, count);
        assertEquals(2, sim.getActiveCount());
    }

    @Test
    public void testBatchDownloadLargeVolumeQueue() {
        ContractHarness.BatchDownloadSimulator sim = new ContractHarness.BatchDownloadSimulator();
        List<String> largeBatch = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            largeBatch.add("http://stream/ep_" + i + ".mkv");
        }
        int count = sim.enqueueEpisodes(largeBatch);
        assertEquals(100, count);
        assertEquals(2, sim.getActiveCount());
        assertEquals(98, sim.getQueueCount());
    }

    @Test
    public void testBatchDownloadRapidCompletionChain() {
        ContractHarness.BatchDownloadSimulator sim = new ContractHarness.BatchDownloadSimulator();
        List<String> batch = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            batch.add("http://stream/ep_" + i + ".mkv");
        }
        sim.enqueueEpisodes(batch);

        for (int i = 0; i < 20; i++) {
            sim.completeDownload("http://stream/ep_" + i + ".mkv");
        }
        assertEquals(0, sim.getActiveCount());
        assertEquals(0, sim.getQueueCount());
        assertEquals(20, sim.getCompletedCount());
    }

    @Test
    public void testBatchDownloadFileSizeZeroOrNegative() {
        assertEquals("0 MB", DownloadHelper.formatFileSize(-100L));
        assertEquals("0 MB", DownloadHelper.formatFileSize(0L));
    }

    // ==========================================
    // FEATURE 6 BOUNDARIES (Aspect Ratio)
    // ==========================================

    @Test
    public void testAspectRatioNullCurrentMode() {
        ContractHarness.AspectRatioMode mode = ContractHarness.cycleAspectRatio(null);
        assertEquals(ContractHarness.AspectRatioMode.FIT, mode);
    }

    @Test
    public void testAspectRatioZeroDisplayDimensions() {
        int[] dims = ContractHarness.calculateDimensionsForRatio(0, 0, 1.77);
        assertEquals(0, dims[0]);
        assertEquals(0, dims[1]);
    }

    @Test
    public void testAspectRatioNegativeDisplayDimensions() {
        int[] dims = ContractHarness.calculateDimensionsForRatio(-100, -200, 1.77);
        assertEquals(-100, dims[0]);
        assertEquals(-200, dims[1]);
    }

    @Test
    public void testAspectRatioZeroTargetRatio() {
        int[] dims = ContractHarness.calculateDimensionsForRatio(1920, 1080, 0.0);
        assertEquals(1920, dims[0]);
        assertEquals(1080, dims[1]);
    }

    @Test
    public void testAspectRatioExtremeTallDisplayRatio() {
        // Vertical phone screen 1080 x 2400 (aspect ratio ~ 0.45)
        // 21:9 target ratio (~ 2.333)
        int[] dims = ContractHarness.calculateDimensionsForRatio(1080, 2400, 21.0 / 9.0);
        assertEquals(1080, dims[0]);
        assertTrue("Height must be heavily letterboxed", dims[1] < 500);
    }

    // ==========================================
    // FEATURE 7 BOUNDARIES (Volume Overboost)
    // ==========================================

    @Test
    public void testVolumeOverboostExactBoundary100Percent() {
        ContractHarness.VolumeOverboostResult res = ContractHarness.computeVolumeAndGain(1.0f, 15);
        assertEquals(15, res.systemVolume);
        assertEquals(0, res.targetGainMb);
        assertFalse(res.isOverboostActive);
        assertEquals(100, res.totalPercentage);
    }

    @Test
    public void testVolumeOverboostSlightOver101Percent() {
        ContractHarness.VolumeOverboostResult res = ContractHarness.computeVolumeAndGain(1.01f, 15);
        assertEquals(15, res.systemVolume);
        assertTrue("Gain must activate immediately above 100%", res.targetGainMb > 0);
        assertTrue(res.isOverboostActive);
        assertEquals(101, res.totalPercentage);
    }

    @Test
    public void testVolumeOverboostExtremePositivePercentage() {
        ContractHarness.VolumeOverboostResult res = ContractHarness.computeVolumeAndGain(10.0f, 15);
        assertEquals(15, res.systemVolume);
        assertEquals(1500, res.targetGainMb);
        assertTrue(res.isOverboostActive);
        assertEquals(200, res.totalPercentage);
    }

    @Test
    public void testVolumeOverboostExtremeNegativePercentage() {
        ContractHarness.VolumeOverboostResult res = ContractHarness.computeVolumeAndGain(-10.0f, 15);
        assertEquals(0, res.systemVolume);
        assertEquals(0, res.targetGainMb);
        assertFalse(res.isOverboostActive);
        assertEquals(0, res.totalPercentage);
    }

    @Test
    public void testVolumeOverboostMaxSystemVolumeZero() {
        ContractHarness.VolumeOverboostResult res = ContractHarness.computeVolumeAndGain(0.5f, 0);
        assertEquals(0, res.systemVolume);
        assertEquals(0, res.targetGainMb);
    }

    // ==========================================
    // FEATURE 8 BOUNDARIES (Auto-Skip Outro)
    // ==========================================

    @Test
    public void testOutroWindowZeroOrNegativeDuration() {
        assertFalse(ContractHarness.isInOutroWindow(0L, 0L, 60000L));
        assertFalse(ContractHarness.isInOutroWindow(-1000L, 500L, 60000L));
    }

    @Test
    public void testOutroWindowNegativePosition() {
        assertFalse(ContractHarness.isInOutroWindow(100000L, -50L, 60000L));
    }

    @Test
    public void testOutroWindowPositionExceedingDuration() {
        assertFalse(ContractHarness.isInOutroWindow(100000L, 110000L, 60000L));
    }

    @Test
    public void testOutroWindowExactMatchTotalDuration() {
        // Video length 60s, threshold 60s -> should not trigger right at start
        assertFalse(ContractHarness.isInOutroWindow(60000L, 0L, 60000L));
    }

    @Test
    public void testOutroWindowCustomShortThreshold() {
        long duration = 1200000L; // 20m
        long threshold = 30000L; // 30s threshold

        // At 35s remaining (outside 30s window)
        assertFalse(ContractHarness.isInOutroWindow(duration, duration - 35000L, threshold));
        // At 25s remaining (inside 30s window)
        assertTrue(ContractHarness.isInOutroWindow(duration, duration - 25000L, threshold));
    }
}
