package com.myplyr.mobile.e2e.tier1;

import com.myplyr.mobile.DownloadHelper;
import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Tier 1 — Feature 5: Batch Season Downloader.
 * Authoritative Source: ORIGINAL_REQUEST.md §R2, PROJECT.md §5 & §Interface Contracts.
 */
public class Tier1Feature05BatchDownloaderTest {

    @Test
    public void testBatchSeasonEnqueueAllEpisodes() {
        ContractHarness.BatchDownloadSimulator sim = new ContractHarness.BatchDownloadSimulator();
        List<String> episodes = Arrays.asList(
                "http://stream.test/s01e01.mkv",
                "http://stream.test/s01e02.mkv",
                "http://stream.test/s01e03.mkv",
                "http://stream.test/s01e04.mkv"
        );
        int enqueued = sim.enqueueEpisodes(episodes);
        assertEquals("All 4 episodes must be accepted", 4, enqueued);
    }

    @Test
    public void testBatchDownloadConcurrencyCap() {
        ContractHarness.BatchDownloadSimulator sim = new ContractHarness.BatchDownloadSimulator();
        List<String> episodes = Arrays.asList(
                "http://stream.test/ep1.mkv", "http://stream.test/ep2.mkv",
                "http://stream.test/ep3.mkv", "http://stream.test/ep4.mkv",
                "http://stream.test/ep5.mkv"
        );
        sim.enqueueEpisodes(episodes);

        assertEquals("Active parallel downloads must be capped at MAX_PARALLEL_DOWNLOADS (2)",
                2, sim.getActiveCount());
        assertEquals("Remaining 3 downloads must wait in queue", 3, sim.getQueueCount());
    }

    @Test
    public void testBatchDownloadTaskCompletionPumpsNext() {
        ContractHarness.BatchDownloadSimulator sim = new ContractHarness.BatchDownloadSimulator();
        List<String> episodes = Arrays.asList(
                "http://stream.test/ep1.mkv", "http://stream.test/ep2.mkv",
                "http://stream.test/ep3.mkv"
        );
        sim.enqueueEpisodes(episodes);
        assertEquals(2, sim.getActiveCount());
        assertEquals(1, sim.getQueueCount());

        // Complete ep1
        sim.completeDownload("http://stream.test/ep1.mkv");
        assertEquals("Completed count must be 1", 1, sim.getCompletedCount());
        assertEquals("Queue should be pumped, ep3 becomes active (active remains 2)", 2, sim.getActiveCount());
        assertEquals("Queue count must now be 0", 0, sim.getQueueCount());
    }

    @Test
    public void testBatchDownloadFormatFileSize() {
        assertEquals("1.50 GB", DownloadHelper.formatFileSize((long) (1.5 * 1024 * 1024 * 1024)));
        assertEquals("250.0 MB", DownloadHelper.formatFileSize(250 * 1024 * 1024L));
        assertEquals("500 KB", DownloadHelper.formatFileSize(500 * 1024L));
        assertEquals("0 MB", DownloadHelper.formatFileSize(0L));
    }

    @Test
    public void testSelectiveBatchEnqueue() {
        ContractHarness.BatchDownloadSimulator sim = new ContractHarness.BatchDownloadSimulator();
        List<String> allEpisodes = Arrays.asList("ep1.mkv", "ep2.mkv", "ep3.mkv", "ep4.mkv");
        List<String> selected = new ArrayList<>();
        selected.add(allEpisodes.get(0));
        selected.add(allEpisodes.get(2)); // ep1 and ep3 only

        int count = sim.enqueueEpisodes(selected);
        assertEquals(2, count);
        assertEquals(2, sim.getActiveCount());
        assertEquals(0, sim.getQueueCount());
    }
}
