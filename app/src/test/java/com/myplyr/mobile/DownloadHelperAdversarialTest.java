package com.myplyr.mobile;

import android.content.Context;
import android.content.Intent;
import com.myplyr.mobile.e2e.harness.MockContextFactory;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/**
 * Adversarial and Stress Tests for Milestone 3 (Feature 5: Batch Season Downloader).
 * Authored by Challenger 1 to empirically stress-test boundary conditions and concurrency.
 */
public class DownloadHelperAdversarialTest {

    private Context context;

    @Before
    public void setUp() {
        context = MockContextFactory.createMockContext();
    }

    @After
    public void tearDown() {
        MockContextFactory.reset();
    }

    /**
     * Adversarial Scenario 1: Massive Episode List (500 episodes).
     * Tests memory pressure, loop performance, and intent capture for 500 items.
     */
    @Test
    public void testMassive500EpisodesBatch() {
        int episodeCount = 500;
        List<IptvModels.Episode> episodes = new ArrayList<>(episodeCount);
        for (int i = 0; i < episodeCount; i++) {
            episodes.add(new IptvModels.Episode(
                    "id_" + i,
                    String.valueOf(i + 1),
                    "Episode " + (i + 1),
                    "mp4",
                    "http://cdn.test/icon_" + i + ".png",
                    "http://cdn.test/stream/ep_" + i + ".mp4"
            ));
        }

        AtomicInteger callbackCount = new AtomicInteger(-1);
        long startTime = System.currentTimeMillis();
        int result = DownloadHelper.startBatchDownload(context, episodes, "Massive Series", null, new DownloadHelper.BatchDownloadCallback() {
            @Override
            public void onBatchDownloadStarted(int totalEnqueued) {
                callbackCount.set(totalEnqueued);
            }

            @Override
            public void onBatchDownloadError(String error) {
                fail("Unexpected error in massive batch: " + error);
            }
        });
        long duration = System.currentTimeMillis() - startTime;

        assertEquals("All 500 episodes must be enqueued", 500, result);
        assertEquals(500, callbackCount.get());
        assertTrue("Execution time must be reasonable (< 2000ms), took " + duration + "ms", duration < 2000);

        ArgumentCaptor<Intent> captor = ArgumentCaptor.forClass(Intent.class);
        verify(context, times(500)).startService(captor.capture());

        List<Intent> intents = captor.getAllValues();
        assertEquals(500, intents.size());
        for (Intent intent : intents) {
            assertNotNull("Intent must not be null", intent);
        }
    }

    /**
     * Adversarial Scenario 2: Duplicate Episode objects and IDs in same batch.
     */
    @Test
    public void testDuplicateEpisodesInBatch() {
        List<IptvModels.Episode> episodes = new ArrayList<>();
        IptvModels.Episode dup = new IptvModels.Episode("dup_id", "1", "Duplicate Ep", "mp4", "", "http://test/stream.mp4");
        for (int i = 0; i < 10; i++) {
            episodes.add(dup);
        }

        int result = DownloadHelper.startBatchDownload(context, episodes, "Dup Series", (IptvApiClient) null);
        assertEquals(10, result);

        verify(context, times(10)).startService(any(Intent.class));
    }

    /**
     * Adversarial Scenario 3: Malformed, Whitespace, and Null URLs.
     */
    @Test
    public void testMalformedAndWhitespaceUrls() {
        List<IptvModels.Episode> episodes = Arrays.asList(
                new IptvModels.Episode("1", "1", "Ep 1", "mp4", "", "   http://valid.test/ep1.mp4   "),
                new IptvModels.Episode("2", "2", "Ep 2", "mp4", "", ""),
                new IptvModels.Episode("3", "3", "Ep 3", "mp4", "", "   \t\n  "),
                null,
                new IptvModels.Episode("4", "4", "Ep 4", "mp4", "", null),
                new IptvModels.Episode("5", "5", "Ep 5", "mp4", "", "https://valid.test/ep5_عربي.mp4")
        );

        int result = DownloadHelper.startBatchDownload(context, episodes, null, (IptvApiClient) null);
        assertEquals("Only 2 valid trimmed URLs must be enqueued", 2, result);

        verify(context, times(2)).startService(any(Intent.class));
    }

    /**
     * Adversarial Scenario 4: Missing or Null Metadata Fields (title, episodeNum, iconUrl).
     */
    @Test
    public void testMissingAndNullMetadataFields() {
        List<IptvModels.Episode> episodes = Collections.singletonList(
                new IptvModels.Episode(null, null, null, null, null, "http://test/raw.mp4")
        );

        int result = DownloadHelper.startBatchDownload(context, episodes, null, (IptvApiClient) null);
        assertEquals(1, result);

        verify(context, times(1)).startService(any(Intent.class));
    }

    /**
     * Adversarial Scenario 5: Rapid Sequential Batches (Verifying all intents dispatched).
     */
    @Test
    public void testRapidSequentialBatchesDispatch() {
        int batchesCount = 5;
        int epsPerBatch = 3;

        for (int b = 0; b < batchesCount; b++) {
            List<IptvModels.Episode> batch = new ArrayList<>();
            for (int e = 0; e < epsPerBatch; e++) {
                batch.add(new IptvModels.Episode("id_" + b + "_" + e, String.valueOf(e + 1), "Ep", "mp4", "", "http://test/b" + b + "e" + e + ".mp4"));
            }
            int enqueued = DownloadHelper.startBatchDownload(context, batch, (IptvApiClient) null);
            assertEquals(epsPerBatch, enqueued);
        }

        verify(context, times(batchesCount * epsPerBatch)).startService(any(Intent.class));
    }

    /**
     * Adversarial Scenario 6: Concurrent Multi-Threaded Batch Submissions.
     */
    @Test
    public void testConcurrentMultiThreadedBatchSubmissions() throws Exception {
        int threadCount = 4;
        int epsPerThread = 25;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);
        AtomicInteger totalSuccess = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);

        for (int t = 0; t < threadCount; t++) {
            final int threadId = t;
            executor.submit(() -> {
                try {
                    startLatch.await();
                    List<IptvModels.Episode> episodes = new ArrayList<>();
                    for (int e = 0; e < epsPerThread; e++) {
                        episodes.add(new IptvModels.Episode(
                                "t" + threadId + "_e" + e,
                                String.valueOf(e + 1),
                                "Ep " + e,
                                "mp4",
                                "",
                                "http://test.com/t" + threadId + "_e" + e + ".mp4"
                        ));
                    }
                    int count = DownloadHelper.startBatchDownload(context, episodes, "Thread " + threadId, (IptvApiClient) null);
                    totalSuccess.addAndGet(count);
                } catch (Throwable ex) {
                    failureCount.incrementAndGet();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        boolean completed = doneLatch.await(5, TimeUnit.SECONDS);
        executor.shutdown();

        assertTrue("All concurrent threads must complete within 5 seconds", completed);
        assertEquals("No thread should throw an exception", 0, failureCount.get());
        assertEquals("All episodes across all threads must be enqueued", threadCount * epsPerThread, totalSuccess.get());
    }

    /**
     * Adversarial Scenario 7: Null callback handling.
     */
    @Test
    public void testNullCallbackHandling() {
        List<IptvModels.Episode> episodes = Collections.singletonList(
                new IptvModels.Episode("1", "1", "Ep 1", "mp4", "", "http://test/ep1.mp4")
        );
        int res1 = DownloadHelper.startBatchDownload(context, episodes, (DownloadHelper.BatchDownloadCallback) null);
        assertEquals(1, res1);

        int res2 = DownloadHelper.startBatchDownload(context, episodes, "Series", (DownloadHelper.BatchDownloadCallback) null);
        assertEquals(1, res2);

        int res3 = DownloadHelper.startBatchDownload(context, episodes, "Series", null, null);
        assertEquals(1, res3);
    }

    /**
     * Adversarial Scenario 8: Empirical Verification of ID Collision Vulnerability in baseId + i scheme.
     * When baseId = System.currentTimeMillis() is used, two batches starting at timestamp T1 and T2
     * will have overlapping IDs if (T2 - T1) < batch1_size.
     */
    @Test
    public void testEmpiricalIdCollisionSimulation() {
        // Given batch 1 starting at T1 with size 10
        long t1 = 1700000000000L;
        int size1 = 10;
        Set<Long> batch1Ids = new HashSet<>();
        for (int i = 0; i < size1; i++) {
            batch1Ids.add(t1 + i);
        }

        // Suppose batch 2 is submitted 2 milliseconds later (T2 = T1 + 2)
        long t2 = t1 + 2;
        int size2 = 10;
        Set<Long> batch2Ids = new HashSet<>();
        int collisionCount = 0;
        for (int i = 0; i < size2; i++) {
            long id = t2 + i;
            batch2Ids.add(id);
            if (batch1Ids.contains(id)) {
                collisionCount++;
            }
        }

        // Empirically confirm that 8 IDs collide out of 10!
        assertEquals("Empirical proof: 8 IDs collide between rapid batches under baseId+i scheme", 8, collisionCount);
    }
}
