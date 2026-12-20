package com.myplyr.mobile;

import android.content.Context;
import android.content.Intent;
import com.myplyr.mobile.e2e.harness.MockContextFactory;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests covering Milestone 3: Batch Season Downloader in DownloadHelper.
 */
public class DownloadHelperTest {

    private Context context;

    @Before
    public void setUp() {
        context = MockContextFactory.createMockContext();
    }

    @After
    public void tearDown() {
        MockContextFactory.reset();
    }

    @Test
    public void testStartBatchDownloadWithNullContext() {
        AtomicBoolean errorCalled = new AtomicBoolean(false);
        int result = DownloadHelper.startBatchDownload(null, Collections.emptyList(), "Show", null, new DownloadHelper.BatchDownloadCallback() {
            @Override
            public void onBatchDownloadStarted(int totalEnqueued) {}

            @Override
            public void onBatchDownloadError(String error) {
                errorCalled.set(true);
            }
        });
        assertEquals(0, result);
        assertTrue(errorCalled.get());
    }

    @Test
    public void testStartBatchDownloadWithNullEpisodes() {
        AtomicBoolean errorCalled = new AtomicBoolean(false);
        int result = DownloadHelper.startBatchDownload(context, null, "Show", null, new DownloadHelper.BatchDownloadCallback() {
            @Override
            public void onBatchDownloadStarted(int totalEnqueued) {}

            @Override
            public void onBatchDownloadError(String error) {
                errorCalled.set(true);
            }
        });
        assertEquals(0, result);
        assertTrue(errorCalled.get());
    }

    @Test
    public void testStartBatchDownloadWithEmptyEpisodes() {
        AtomicBoolean errorCalled = new AtomicBoolean(false);
        int result = DownloadHelper.startBatchDownload(context, Collections.emptyList(), "Show", null, new DownloadHelper.BatchDownloadCallback() {
            @Override
            public void onBatchDownloadStarted(int totalEnqueued) {}

            @Override
            public void onBatchDownloadError(String error) {
                errorCalled.set(true);
            }
        });
        assertEquals(0, result);
        assertTrue(errorCalled.get());
    }

    @Test
    public void testStartBatchDownloadFiltersNullAndBlankUrls() {
        List<IptvModels.Episode> episodes = new ArrayList<>();
        episodes.add(new IptvModels.Episode("1", "1", "Ep 1", "mp4", "", "http://test.com/ep1.mp4"));
        episodes.add(null);
        episodes.add(new IptvModels.Episode("2", "2", "Ep 2", "mp4", "", "   "));
        episodes.add(new IptvModels.Episode("3", "3", "Ep 3", "mp4", "", null));
        episodes.add(new IptvModels.Episode("4", "4", "Ep 4", "mp4", "", "http://test.com/ep4.mp4"));

        AtomicInteger enqueuedCount = new AtomicInteger(-1);
        int count = DownloadHelper.startBatchDownload(context, episodes, "My Series", null, new DownloadHelper.BatchDownloadCallback() {
            @Override
            public void onBatchDownloadStarted(int totalEnqueued) {
                enqueuedCount.set(totalEnqueued);
            }

            @Override
            public void onBatchDownloadError(String error) {
                fail("Should not report error: " + error);
            }
        });

        assertEquals("Only 2 valid episodes must be enqueued", 2, count);
        assertEquals(2, enqueuedCount.get());

        // Verify startService was invoked exactly twice (for the two valid episodes)
        verify(context, times(2)).startService(any(Intent.class));
    }

    @Test
    public void testStartBatchDownloadAllInvalidReturnsZero() {
        List<IptvModels.Episode> episodes = Arrays.asList(
                null,
                new IptvModels.Episode("1", "1", "Ep 1", "mp4", "", ""),
                new IptvModels.Episode("2", "2", "Ep 2", "mp4", "", null)
        );
        AtomicBoolean errorCalled = new AtomicBoolean(false);
        int result = DownloadHelper.startBatchDownload(context, episodes, "Show", null, new DownloadHelper.BatchDownloadCallback() {
            @Override
            public void onBatchDownloadStarted(int totalEnqueued) {}

            @Override
            public void onBatchDownloadError(String error) {
                errorCalled.set(true);
            }
        });
        assertEquals(0, result);
        assertTrue(errorCalled.get());
    }

    @Test
    public void testStartBatchDownloadOverloads() {
        List<IptvModels.Episode> episodes = Collections.singletonList(
                new IptvModels.Episode("1", "1", "Ep 1", "mp4", "", "http://test.com/ep1.mp4")
        );

        int count1 = DownloadHelper.startBatchDownload(context, episodes, (IptvApiClient) null);
        assertEquals(1, count1);

        int count2 = DownloadHelper.startBatchDownload(context, episodes, "Series", (IptvApiClient) null);
        assertEquals(1, count2);
    }
}
