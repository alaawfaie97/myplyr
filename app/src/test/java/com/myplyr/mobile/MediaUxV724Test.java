package com.myplyr.mobile;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import com.myplyr.mobile.compose.DownloadTone;
import com.myplyr.mobile.compose.DownloadsComposeHost;
import com.myplyr.mobile.compose.DownloadsUiState;
import com.myplyr.mobile.compose.LocalMediaComposeHost;
import com.myplyr.mobile.compose.LocalMediaItemUi;
import com.myplyr.mobile.compose.LocalMediaUiState;
import com.myplyr.mobile.e2e.harness.MockContextFactory;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.Mockito;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * JVM unit tests for v7.24.0 Media & Downloads UX upgrades and battery-drain polling fix:
 * - {@link LocalSubtitleMatcher} ranking priority, >= 60% token fallback, unrelated rejection, MIME inference
 * - {@link DownloadsComposeHost} {@code hasActiveWork}, status filtering, search, and completed size totals
 * - {@link LocalMediaComposeHost} history watch progress cross-referencing, resume position, and CC badge flags
 */
public class MediaUxV724Test {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private Context ctx;

    @Before
    public void setUp() {
        ctx = MockContextFactory.createMockContext();
    }

    @After
    public void tearDown() {
        MockContextFactory.reset();
    }

    // -------------------------------------------------------------------------
    // LocalSubtitleMatcher tests
    // -------------------------------------------------------------------------

    @Test
    public void localSubtitleMatcher_prefersArabicTaggedOverExactStemAndEnglish() throws Exception {
        File dir = tempFolder.newFolder("movies_ar_priority");
        File video = new File(dir, "Inception.2010.mkv");
        assertTrue(video.createNewFile());
        assertTrue(new File(dir, "Inception.2010.srt").createNewFile());
        assertTrue(new File(dir, "Inception.2010.en.srt").createNewFile());
        File arabic = new File(dir, "Inception.2010.ar.srt");
        assertTrue(arabic.createNewFile());

        File matched = LocalSubtitleMatcher.findBestSidecarSubtitle(video.getAbsolutePath());
        assertNotNull(matched);
        assertEquals("Inception.2010.ar.srt", matched.getName());
    }

    @Test
    public void localSubtitleMatcher_recognizesArabicTagVariants() throws Exception {
        String[] variants = {
                "Film.ara.srt",
                "Film.arabic.vtt",
                "Film_ar.ass",
                "Film-ar.ssa",
                "Film.ar-SA.srt"
        };
        for (int i = 0; i < variants.length; i++) {
            File dir = tempFolder.newFolder("ar_var_" + i);
            File video = new File(dir, "Film.mp4");
            assertTrue(video.createNewFile());
            assertTrue(new File(dir, "Film.en.srt").createNewFile());
            File expected = new File(dir, variants[i]);
            assertTrue(expected.createNewFile());

            File matched = LocalSubtitleMatcher.findBestSidecarSubtitle(video.getAbsolutePath());
            assertNotNull("Expected match for variant " + variants[i], matched);
            assertEquals(variants[i], matched.getName());
        }
    }

    @Test
    public void localSubtitleMatcher_prefersExactStemOverOtherLanguageStem() throws Exception {
        File dir = tempFolder.newFolder("exact_over_en");
        File video = new File(dir, "Show.S01E01.mp4");
        assertTrue(video.createNewFile());
        assertTrue(new File(dir, "Show.S01E01.en.srt").createNewFile());
        assertTrue(new File(dir, "Show.S01E01.ass").createNewFile());
        File exactSrt = new File(dir, "Show.S01E01.srt");
        assertTrue(exactSrt.createNewFile());

        File matched = LocalSubtitleMatcher.findBestSidecarSubtitle(video.getAbsolutePath());
        assertNotNull(matched);
        assertEquals("Show.S01E01.srt", matched.getName());
    }

    @Test
    public void localSubtitleMatcher_fallsBackToOtherLanguageMatchingStem() throws Exception {
        File dir = tempFolder.newFolder("other_lang");
        File video = new File(dir, "Documentary.2024.mkv");
        assertTrue(video.createNewFile());
        assertTrue(new File(dir, "Documentary.2024.fr.vtt").createNewFile());
        File eng = new File(dir, "Documentary.2024.en.srt");
        assertTrue(eng.createNewFile());

        File matched = LocalSubtitleMatcher.findBestSidecarSubtitle(video.getAbsolutePath());
        assertNotNull(matched);
        assertEquals("Documentary.2024.en.srt", matched.getName());
    }

    @Test
    public void localSubtitleMatcher_singleSubtitleInFolderMatchesAtLeast60PercentTokens() throws Exception {
        File dir1 = tempFolder.newFolder("token_60_exact");
        File video1 = new File(dir1, "Alpha.Beta.Gamma.Delta.Epsilon.mp4");
        assertTrue(video1.createNewFile());
        File sub1 = new File(dir1, "Alpha.Beta.Gamma.X.Y.srt");
        assertTrue(sub1.createNewFile());

        File matched1 = LocalSubtitleMatcher.findBestSidecarSubtitle(video1.getAbsolutePath());
        assertNotNull("3/5 = 60% shared tokens should match single sub", matched1);
        assertEquals("Alpha.Beta.Gamma.X.Y.srt", matched1.getName());

        File dir2 = tempFolder.newFolder("token_release_tags");
        File video2 = new File(dir2, "Inception.2010.1080p.BluRay.x264.mkv");
        assertTrue(video2.createNewFile());
        File sub2 = new File(dir2, "Inception.2010.ar.srt");
        assertTrue(sub2.createNewFile());

        File matched2 = LocalSubtitleMatcher.findBestSidecarSubtitle(video2.getAbsolutePath());
        assertNotNull("Release tags stripped should allow matching Inception 2010", matched2);
        assertEquals("Inception.2010.ar.srt", matched2.getName());
    }

    @Test
    public void localSubtitleMatcher_rejectsUnrelatedOrBelow60PercentSingleSubAndMultipleSubs() throws Exception {
        // 2/5 = 40% tokens -> reject
        File dirLow = tempFolder.newFolder("token_40_reject");
        File videoLow = new File(dirLow, "Alpha.Beta.Gamma.Delta.Epsilon.mp4");
        assertTrue(videoLow.createNewFile());
        assertTrue(new File(dirLow, "Alpha.Beta.W.X.Y.srt").createNewFile());
        assertNull(LocalSubtitleMatcher.findBestSidecarSubtitle(videoLow.getAbsolutePath()));

        // Unrelated movie sharing 1080p BluRay noise tags -> reject
        File dirNoise = tempFolder.newFolder("unrelated_noise_reject");
        File darkKnight = new File(dirNoise, "The.Dark.Knight.2008.1080p.BluRay.mkv");
        assertTrue(darkKnight.createNewFile());
        assertTrue(new File(dirNoise, "Spider.Man.2002.1080p.BluRay.srt").createNewFile());
        assertNull(LocalSubtitleMatcher.findBestSidecarSubtitle(darkKnight.getAbsolutePath()));

        // Sequel vs prequel (2/4 = 50% < 60%) -> reject
        File dirSequel = tempFolder.newFolder("sequel_reject");
        File dune2 = new File(dirSequel, "Dune.Part.Two.2024.mp4");
        assertTrue(dune2.createNewFile());
        assertTrue(new File(dirSequel, "Dune.Part.One.2021.srt").createNewFile());
        assertNull(LocalSubtitleMatcher.findBestSidecarSubtitle(dune2.getAbsolutePath()));

        // Multiple unrelated subs in same folder -> reject
        File dirMulti = tempFolder.newFolder("multi_unrelated");
        File myMovie = new File(dirMulti, "MyMovie.mp4");
        assertTrue(myMovie.createNewFile());
        assertTrue(new File(dirMulti, "OtherA.srt").createNewFile());
        assertTrue(new File(dirMulti, "OtherB.srt").createNewFile());
        assertNull(LocalSubtitleMatcher.findBestSidecarSubtitle(myMovie.getAbsolutePath()));
    }

    @Test
    public void localSubtitleMatcher_handlesEdgeCasesAndNullSafety() {
        assertNull(LocalSubtitleMatcher.findBestSidecarSubtitle((String) null));
        assertNull(LocalSubtitleMatcher.findBestSidecarSubtitle("   "));
        assertNull(LocalSubtitleMatcher.findBestSidecarSubtitle("/non/existent/path/video.mp4"));
        assertFalse(LocalSubtitleMatcher.isSupportedSubtitleFile(null));
        assertFalse(LocalSubtitleMatcher.isSupportedSubtitleFile("movie.mp4"));
        assertTrue(LocalSubtitleMatcher.isSupportedSubtitleFile("SUB.ASS"));
    }

    @Test
    public void localSubtitleMatcher_attachToPlayerIntentSetsExtrasAndMimeType() throws Exception {
        File dir = tempFolder.newFolder("attach_intent");
        File srt = new File(dir, "Movie.ar.srt");
        File vtt = new File(dir, "Movie.vtt");
        File ass = new File(dir, "Movie.ass");
        File ssa = new File(dir, "Movie.ssa");
        assertTrue(srt.createNewFile());
        assertTrue(vtt.createNewFile());
        assertTrue(ass.createNewFile());
        assertTrue(ssa.createNewFile());

        Intent srtIntent = mock(Intent.class);
        LocalSubtitleMatcher.attachToPlayerIntent(srtIntent, srt);
        verify(srtIntent).putExtra(eq(WebDavClient.EXTRA_SUBTITLE_URL), anyString());
        verify(srtIntent).putExtra(WebDavClient.EXTRA_SUBTITLE_NAME, "Movie.ar.srt");
        verify(srtIntent).putExtra(WebDavClient.EXTRA_SUBTITLE_MIME, "application/x-subrip");

        Intent vttIntent = mock(Intent.class);
        LocalSubtitleMatcher.attachToPlayerIntent(vttIntent, vtt);
        verify(vttIntent).putExtra(WebDavClient.EXTRA_SUBTITLE_NAME, "Movie.vtt");
        verify(vttIntent).putExtra(WebDavClient.EXTRA_SUBTITLE_MIME, "text/vtt");

        Intent assIntent = mock(Intent.class);
        LocalSubtitleMatcher.attachToPlayerIntent(assIntent, ass);
        verify(assIntent).putExtra(WebDavClient.EXTRA_SUBTITLE_MIME, "text/x-ssa");

        Intent ssaIntent = mock(Intent.class);
        LocalSubtitleMatcher.attachToPlayerIntent(ssaIntent, ssa);
        verify(ssaIntent).putExtra(WebDavClient.EXTRA_SUBTITLE_MIME, "text/x-ssa");

        // Null file is a safe no-op
        Intent noopIntent = mock(Intent.class);
        LocalSubtitleMatcher.attachToPlayerIntent(noopIntent, null);
        verify(noopIntent, never()).putExtra(anyString(), anyString());

        assertEquals("application/x-subrip", PlayerExtrasHelper.inferSubtitleMimeType("sub.ar.srt"));
        assertEquals("text/vtt", PlayerExtrasHelper.inferSubtitleMimeType("sub.vtt"));
        assertEquals("text/x-ssa", PlayerExtrasHelper.inferSubtitleMimeType("sub.ass"));
        assertEquals("text/x-ssa", PlayerExtrasHelper.inferSubtitleMimeType("sub.SSA"));
    }

    // -------------------------------------------------------------------------
    // Downloads battery-drain polling fix, filtering & storage calculation tests
    // -------------------------------------------------------------------------

    @Test
    public void downloadsHasActiveWork_detectsOnlyRunningPendingOrCompressing() throws Exception {
        assertFalse(DownloadsComposeHost.hasActiveWork(null));
        assertFalse(DownloadsComposeHost.hasActiveWork(Collections.emptyList()));
        assertFalse(DownloadsComposeHost.hasActiveWork(Collections.singletonList(null)));

        JSONObject done = new JSONObject()
                .put("downloadId", 1L)
                .put("status", DownloadStore.STATUS_SUCCESSFUL);
        JSONObject paused = new JSONObject()
                .put("downloadId", 2L)
                .put("status", DownloadStore.STATUS_PAUSED);
        JSONObject failed = new JSONObject()
                .put("downloadId", 3L)
                .put("status", DownloadStore.STATUS_FAILED);
        JSONObject pausedWithStaleStage = new JSONObject()
                .put("downloadId", 4L)
                .put("status", DownloadStore.STATUS_PAUSED)
                .put("stage", "compressing");

        assertFalse(DownloadsComposeHost.hasActiveWork(Arrays.asList(done, paused, failed, pausedWithStaleStage)));

        JSONObject running = new JSONObject()
                .put("downloadId", 5L)
                .put("status", DownloadStore.STATUS_RUNNING);
        assertTrue(DownloadsComposeHost.hasActiveWork(Arrays.asList(done, running)));

        JSONObject pending = new JSONObject()
                .put("downloadId", 6L)
                .put("status", DownloadStore.STATUS_PENDING);
        assertTrue(DownloadsComposeHost.hasActiveWork(Arrays.asList(paused, pending)));

        JSONObject compressing = new JSONObject()
                .put("downloadId", 7L)
                .put("status", DownloadStore.STATUS_RUNNING)
                .put("stage", "compressing");
        assertTrue(DownloadsComposeHost.hasActiveWork(Arrays.asList(done, compressing)));
    }

    @Test
    public void downloadsStatusFilteringAndSearch_separatePausedAndFailedCleanly() throws Exception {
        JSONObject active = new JSONObject()
                .put("downloadId", 10L)
                .put("title", "فيلم السماء")
                .put("status", DownloadStore.STATUS_RUNNING)
                .put("downloadedBytes", 500L)
                .put("totalBytes", 1000L);
        JSONObject completed = new JSONObject()
                .put("downloadId", 20L)
                .put("title", "مسلسل أحمد الحلقة 1")
                .put("status", DownloadStore.STATUS_SUCCESSFUL)
                .put("totalBytes", 2_097_152L);
        JSONObject paused = new JSONObject()
                .put("downloadId", 30L)
                .put("title", "وثائقي متوقف")
                .put("status", DownloadStore.STATUS_PAUSED);
        JSONObject failed = new JSONObject()
                .put("downloadId", 40L)
                .put("title", "فيلم منقطع")
                .put("status", DownloadStore.STATUS_FAILED)
                .put("error", "timeout");

        List<JSONObject> raw = Arrays.asList(active, completed, paused, failed);

        DownloadsUiState allState = DownloadsComposeHost.buildState(ctx, SettingsStore.THEME_DEFAULT, raw);
        assertEquals(4, allState.getItems().size());
        assertEquals(4, allState.getFilteredItems().size());
        assertEquals(1, allState.getActiveCount());
        assertEquals(1, allState.getCompletedCount());
        assertEquals(1, allState.getPausedCount());
        assertEquals(1, allState.getFailedCount());

        DownloadsUiState activeState = DownloadsComposeHost.buildState(
                ctx, SettingsStore.THEME_DEFAULT, raw, DownloadsComposeHost.FILTER_ACTIVE, "");
        assertEquals(1, activeState.getFilteredItems().size());
        assertEquals(DownloadTone.ACTIVE, activeState.getFilteredItems().get(0).getTone());

        DownloadsUiState completedState = DownloadsComposeHost.buildState(
                ctx, SettingsStore.THEME_DEFAULT, raw, DownloadsComposeHost.FILTER_COMPLETED, "");
        assertEquals(1, completedState.getFilteredItems().size());
        assertEquals(20L, completedState.getFilteredItems().get(0).getDownloadId());

        DownloadsUiState pausedState = DownloadsComposeHost.buildState(
                ctx, SettingsStore.THEME_DEFAULT, raw, DownloadsComposeHost.FILTER_PAUSED, "");
        assertEquals("Paused filter must exclude failed items", 1, pausedState.getFilteredItems().size());
        assertEquals(30L, pausedState.getFilteredItems().get(0).getDownloadId());

        DownloadsUiState failedState = DownloadsComposeHost.buildState(
                ctx, SettingsStore.THEME_DEFAULT, raw, DownloadsComposeHost.FILTER_FAILED, "");
        assertEquals(1, failedState.getFilteredItems().size());
        assertEquals(40L, failedState.getFilteredItems().get(0).getDownloadId());

        // Arabic hamza normalization in search query
        DownloadsUiState searched = DownloadsComposeHost.buildState(
                ctx, SettingsStore.THEME_DEFAULT, raw, DownloadsComposeHost.FILTER_ALL, "احمد");
        assertEquals(1, searched.getFilteredItems().size());
        assertEquals(20L, searched.getFilteredItems().get(0).getDownloadId());
    }

    @Test
    public void downloadsTotalSizeCalculation_sumsCompletedBytesAndFormatsCleanly() throws Exception {
        JSONObject c1 = new JSONObject()
                .put("downloadId", 1L)
                .put("title", "C1")
                .put("status", DownloadStore.STATUS_SUCCESSFUL)
                .put("totalBytes", 1_048_576L); // 1 MB
        JSONObject c2 = new JSONObject()
                .put("downloadId", 2L)
                .put("title", "C2")
                .put("status", DownloadStore.STATUS_SUCCESSFUL)
                .put("totalBytes", 0L)
                .put("downloadedBytes", 524_288L); // 0.5 MB fallback
        JSONObject paused = new JSONObject()
                .put("downloadId", 3L)
                .put("title", "P1")
                .put("status", DownloadStore.STATUS_PAUSED)
                .put("totalBytes", 9_999_999L)
                .put("downloadedBytes", 1_000_000L);
        JSONObject failed = new JSONObject()
                .put("downloadId", 4L)
                .put("title", "F1")
                .put("status", DownloadStore.STATUS_FAILED)
                .put("totalBytes", 5_000_000L);

        List<JSONObject> raw = Arrays.asList(c1, null, c2, paused, failed);
        long totalBytes = DownloadsComposeHost.computeCompletedBytes(raw);
        assertEquals(1_572_864L, totalBytes);

        DownloadsUiState state = DownloadsComposeHost.buildState(ctx, SettingsStore.THEME_DEFAULT, raw);
        assertEquals(1_572_864L, state.getTotalCompletedBytes());
        assertEquals("1.5 MB", state.getFormattedCompletedSize());

        assertEquals(0L, DownloadsComposeHost.computeCompletedBytes(null));
        DownloadsUiState emptyState = DownloadsComposeHost.buildState(ctx, SettingsStore.THEME_DEFAULT, Collections.emptyList());
        assertEquals(0L, emptyState.getTotalCompletedBytes());
        assertEquals("0 MB", emptyState.getFormattedCompletedSize());
    }

    // -------------------------------------------------------------------------
    // LocalMedia progress, resume position & sidecar badge tests
    // -------------------------------------------------------------------------

    @Test
    public void localMediaBuildState_crossReferencesHistoryAndSubtitleFlags() throws Exception {
        Uri uri1 = Mockito.mock(Uri.class);
        when(uri1.toString()).thenReturn("content://media/external/video/media/101");

        LocalMediaItem itemInProgress = new LocalMediaItem(
                101L, "Movie A", "/storage/Movies/Movie.A.mp4", uri1,
                100_000L, 50_000_000L, 1000L, "Movies", "", true
        );
        LocalMediaItem itemWatched = new LocalMediaItem(
                102L, "Movie B", "/storage/Movies/Movie.B.mp4", null,
                200_000L, 80_000_000L, 2000L, "Movies", "", true
        );
        LocalMediaItem itemFresh = new LocalMediaItem(
                103L, "Movie C", "/storage/Movies/Movie.C.mp4", null,
                60_000L, 10_000_000L, 3000L, "Movies", "", true
        );

        JSONObject h1 = new JSONObject()
                .put("url", "content://media/external/video/media/101")
                .put("pos", 45_000L)
                .put("dur", 100_000L)
                .put("ts", 5000L);
        JSONObject h2 = new JSONObject()
                .put("url", "file:///storage/Movies/Movie.B.mp4")
                .put("pos", 192_000L)
                .put("dur", 200_000L)
                .put("ts", 6000L);

        Map<String, Boolean> subFlags = new HashMap<>();
        subFlags.put(LocalMediaComposeHost.normalizePath("/storage/Movies/Movie.A.mp4"), Boolean.TRUE);
        subFlags.put(LocalMediaComposeHost.normalizePath("/storage/Movies/Movie.B.mp4"), Boolean.FALSE);

        LocalMediaUiState state = LocalMediaComposeHost.buildState(
                ctx,
                SettingsStore.THEME_DEFAULT,
                true,
                false,
                Arrays.asList(itemInProgress, itemWatched, itemFresh),
                "",
                "videos",
                LocalMediaActivity.SORT_NEWEST,
                null,
                Arrays.asList(h1, h2),
                subFlags
        );

        assertEquals(3, state.getItems().size());
        // Sorted by dateModified DESC: itemFresh (3000), itemWatched (2000), itemInProgress (1000)
        LocalMediaItemUi freshUi = state.getItems().get(0);
        assertEquals(0, freshUi.getWatchPercent());
        assertFalse(freshUi.isWatched());
        assertFalse(freshUi.getHasSidecarSubtitle());

        LocalMediaItemUi watchedUi = state.getItems().get(1);
        assertEquals(96, watchedUi.getWatchPercent());
        assertTrue(watchedUi.isWatched());
        assertFalse(watchedUi.getHasSidecarSubtitle());

        LocalMediaItemUi inProgressUi = state.getItems().get(2);
        assertEquals(45, inProgressUi.getWatchPercent());
        assertFalse(inProgressUi.isWatched());
        assertTrue(inProgressUi.getHasSidecarSubtitle());

        // Resume position resumes mid-video and restarts finished (>=95%) video from 0
        assertEquals(45_000L, LocalMediaComposeHost.resolveResumePositionMs(itemInProgress, Arrays.asList(h1, h2)));
        assertEquals(0L, LocalMediaComposeHost.resolveResumePositionMs(itemWatched, Arrays.asList(h1, h2)));
        assertEquals(0L, LocalMediaComposeHost.resolveResumePositionMs(itemFresh, Arrays.asList(h1, h2)));
    }
}
