package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;

import com.myplyr.mobile.compose.HistoryComposeHost;
import com.myplyr.mobile.compose.HistoryFilterHelper;
import com.myplyr.mobile.compose.HistoryUiState;
import com.myplyr.mobile.e2e.harness.InMemorySharedPreferences;
import com.myplyr.mobile.e2e.harness.MockContextFactory;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Unit tests for HistoryStore insights/cleanup, History filtering & Compose state builders,
 * and WatchPartyWebPlayer production hardening.
 */
public class HistoryAndHardeningV724Test {

    private Context context;

    @Before
    public void setUp() {
        HistoryStore.__testReset();
        MockContextFactory.reset();
        context = MockContextFactory.createMockContext();
        when(context.getString(anyInt())).thenAnswer(inv -> "s_" + inv.getArgument(0));
        when(context.getString(anyInt(), any())).thenAnswer(inv -> "sf_" + inv.getArgument(0));
    }

    @After
    public void tearDown() {
        HistoryStore.__testReset();
        MockContextFactory.reset();
    }

    @Test
    public void computeStatsHandlesEmptyCompletedInProgressLiveAndNegativeDurations() {
        HistoryStore store = HistoryStore.getInstance(context);
        HistoryStore.WatchStats empty = store.computeStats();
        assertEquals(0, empty.totalItems);
        assertEquals(0, empty.completedCount);
        assertEquals(0, empty.inProgressCount);
        assertEquals(0L, empty.totalWatchedMs);

        // 90% boundary -> completed
        store.addOrUpdate("Movie Boundary", "http://srv/movie/1.mp4", null, "vod", 900_000L, 1_000_000L);
        // 89.9% -> in progress (pos * 100 / dur == 89 < 90)
        store.addOrUpdate("Movie Almost", "http://srv/movie/2.mp4", null, "vod", 899_000L, 1_000_000L);
        // Over-duration pos -> completed and watched ms capped at duration
        store.addOrUpdate("Movie Over", "http://srv/movie/3.mp4", null, "vod", 1_500_000L, 1_000_000L);
        // Live channel with negative duration and negative position -> must not subtract or divide by zero
        store.addOrUpdate("Live News", "http://srv/live/1.ts", null, "live", -500L, -1L, "iptv:live:1", null, null, null);
        // Negative pos via updatePosition -> ignored in watched ms
        store.addOrUpdate("Movie NegPos", "http://srv/movie/4.mp4", null, "vod", 10_000L, 500_000L);
        store.updatePosition("http://srv/movie/4.mp4", -25_000L, 500_000L);
        // Positive watched ms on stream with missing duration
        store.addOrUpdate("Live Dvr", "http://srv/live/2.m3u8", null, "live", 60_000L, 0L);

        HistoryStore.WatchStats stats = store.computeStats();
        assertEquals(6, stats.totalItems);
        assertEquals(2, stats.completedCount);
        assertEquals(1, stats.inProgressCount);
        assertEquals(900_000L + 899_000L + 1_000_000L + 60_000L, stats.totalWatchedMs);
    }

    @Test
    public void deleteCompletedRemovesCompletedEntriesAndPersistsAcrossRestart() {
        HistoryStore store = HistoryStore.getInstance(context);
        store.addOrUpdate("Done 90", "http://srv/movie/90.mp4", null, "vod", 900_000L, 1_000_000L);
        store.addOrUpdate("Done 100", "http://srv/movie/100.mp4", null, "vod", 2_000_000L, 2_000_000L);
        store.addOrUpdate("InProgress 89", "http://srv/movie/89.mp4", null, "vod", 899_000L, 1_000_000L);
        store.addOrUpdate("Live Stream", "http://srv/live/ch.ts", null, "live", 0L, 0L);

        int removed = store.deleteCompleted();
        assertEquals(2, removed);
        assertEquals(0, store.deleteCompleted());

        List<JSONObject> remaining = store.getAll();
        assertEquals(2, remaining.size());
        HistoryStore.WatchStats after = store.computeStats();
        assertEquals(2, after.totalItems);
        assertEquals(0, after.completedCount);
        assertEquals(1, after.inProgressCount);

        // Simulate app restart: flush + drop instance, then reload from disk
        HistoryStore.__testReset();
        HistoryStore reloaded = HistoryStore.getInstance(context);
        List<JSONObject> reloadedList = reloaded.getAll();
        assertEquals(2, reloadedList.size());
        for (JSONObject o : reloadedList) {
            String url = o.optString("url");
            assertFalse("Completed item should stay deleted after reload: " + url,
                    url.endsWith("/90.mp4") || url.endsWith("/100.mp4"));
        }
    }

    @Test
    public void deleteCompletedAndComputeStatsWorkInLegacyPrefsFallback() {
        HistoryStore.__testReset();
        ConcurrentHashMap<String, SharedPreferences> prefs = new ConcurrentHashMap<>();
        Context noDirCtx = Mockito.mock(Context.class);
        Context noDirApp = Mockito.mock(Context.class);
        when(noDirCtx.getApplicationContext()).thenReturn(noDirApp);
        when(noDirApp.getApplicationContext()).thenReturn(noDirApp);
        when(noDirCtx.getFilesDir()).thenReturn(null);
        when(noDirApp.getFilesDir()).thenReturn(null);
        when(noDirCtx.getSharedPreferences(anyString(), anyInt()))
                .thenAnswer(inv -> prefs.computeIfAbsent(inv.getArgument(0), k -> new InMemorySharedPreferences()));
        when(noDirApp.getSharedPreferences(anyString(), anyInt()))
                .thenAnswer(inv -> prefs.computeIfAbsent(inv.getArgument(0), k -> new InMemorySharedPreferences()));
        Resources res = Mockito.mock(Resources.class);
        when(noDirCtx.getResources()).thenReturn(res);
        when(noDirApp.getResources()).thenReturn(res);

        HistoryStore legacyStore = HistoryStore.getInstance(noDirCtx);
        legacyStore.addOrUpdate("Legacy Done", "http://srv/a.mp4", null, "vod", 950L, 1000L);
        legacyStore.addOrUpdate("Legacy Active", "http://srv/b.mp4", null, "vod", 400L, 1000L);

        HistoryStore.WatchStats stats = legacyStore.computeStats();
        assertEquals(2, stats.totalItems);
        assertEquals(1, stats.completedCount);
        assertEquals(1, stats.inProgressCount);
        assertEquals(1350L, stats.totalWatchedMs);

        assertEquals(1, legacyStore.deleteCompleted());
        assertEquals(1, legacyStore.getAll().size());
        assertEquals("http://srv/b.mp4", legacyStore.getAll().get(0).optString("url"));
    }

    @Test
    public void historyFilteringSupportsAllTypesStatusesAndQueries() throws Exception {
        JSONObject vodMovie = new JSONObject()
                .put("id", 1L)
                .put("title", "Interstellar")
                .put("url", "http://srv/movie/interstellar.mp4")
                .put("type", "vod")
                .put("pos", 400_000L)
                .put("dur", 1_000_000L)
                .put("ts", 6000L);

        JSONObject iptvSeries = new JSONObject()
                .put("id", 2L)
                .put("title", "Supernatural S01E05")
                .put("url", "http://srv/series/105.mp4")
                .put("type", "video")
                .put("key", "iptv:ep:105")
                .put("series", "Supernatural")
                .put("season", "1")
                .put("epNum", "5")
                .put("pos", 950_000L)
                .put("dur", 1_000_000L)
                .put("ts", 5000L);

        JSONObject liveChannel = new JSONObject()
                .put("id", 3L)
                .put("title", "beIN Sports 1")
                .put("url", "http://srv/live/101.ts")
                .put("type", "live")
                .put("key", "iptv:live:101")
                .put("pos", -1L)
                .put("dur", -1L)
                .put("ts", 4000L);

        JSONObject stremioSeries = new JSONObject()
                .put("id", 4L)
                .put("title", "Severance — S02E01")
                .put("url", "stremio:series:tt11280740:2:1")
                .put("type", "video")
                .put("key", "stremio:series:tt11280740:2:1")
                .put("series", "Severance")
                .put("season", "2")
                .put("epNum", "1")
                .put("pos", 500_000L)
                .put("dur", 3_000_000L)
                .put("ts", 3000L);

        JSONObject stremioMovie = new JSONObject()
                .put("id", 5L)
                .put("title", "Dune Part Two")
                .put("url", "stremio:movie:tt15239678")
                .put("type", "video")
                .put("key", "stremio:movie:tt15239678")
                .put("pos", 9_000_000L)
                .put("dur", 9_500_000L)
                .put("ts", 2000L);

        JSONObject localFile = new JSONObject()
                .put("id", 6L)
                .put("title", "Family Trip.mp4")
                .put("url", "content://media/external/video/media/99")
                .put("type", "video")
                .put("pos", 120_000L)
                .put("dur", 600_000L)
                .put("ts", 1000L);

        List<HistoryGroupingHelper.HistoryGroup> groups = HistoryGroupingHelper.groupByWhereILeftOff(
                Arrays.asList(vodMovie, iptvSeries, liveChannel, stremioSeries, stremioMovie, localFile)
        );
        assertEquals(6, groups.size());

        // Type filters
        assertEquals(6, HistoryFilterHelper.filterGroups(groups, "", "all", "all").size());
        assertEquals(2, HistoryFilterHelper.filterGroups(groups, "", "movie", "all").size());
        assertEquals(2, HistoryFilterHelper.filterGroups(groups, "", "series", "all").size());
        assertEquals(1, HistoryFilterHelper.filterGroups(groups, "", "live", "all").size());
        assertEquals(2, HistoryFilterHelper.filterGroups(groups, "", "stremio", "all").size());
        assertEquals(1, HistoryFilterHelper.filterGroups(groups, "", "local", "all").size());

        // Status filters
        assertEquals(3, HistoryFilterHelper.filterGroups(groups, "", "all", "in_progress").size());
        assertEquals(2, HistoryFilterHelper.filterGroups(groups, "", "all", "completed").size());

        // Combined type + status + search filters
        List<HistoryGroupingHelper.HistoryGroup> inProgressSeries =
                HistoryFilterHelper.filterGroups(groups, "", "series", "in_progress");
        assertEquals(1, inProgressSeries.size());
        assertEquals("Severance", inProgressSeries.get(0).displayTitle);

        List<HistoryGroupingHelper.HistoryGroup> completedStremio =
                HistoryFilterHelper.filterGroups(groups, "dune", "stremio", "completed");
        assertEquals(1, completedStremio.size());
        assertEquals("Dune Part Two", completedStremio.get(0).displayTitle);

        // Unknown values safely default to "all"
        assertEquals("all", HistoryFilterHelper.normalizeTypeFilter(null));
        assertEquals("all", HistoryFilterHelper.normalizeTypeFilter("unknown"));
        assertEquals("all", HistoryFilterHelper.normalizeStatusFilter("  "));
        assertEquals("all", HistoryFilterHelper.normalizeStatusFilter("bad"));
    }

    @Test
    public void historyComposeHostBackwardCompatibilityAndWatchTimeFormattingWork() {
        assertEquals("0 د", HistoryFilterHelper.formatWatchTimeArabic(0L));
        assertEquals("0 د", HistoryFilterHelper.formatWatchTimeArabic(-5000L));
        assertEquals("أقل من دقيقة", HistoryFilterHelper.formatWatchTimeArabic(45_000L));
        assertEquals("15 د", HistoryFilterHelper.formatWatchTimeArabic(15 * 60_000L));
        assertEquals("2 س", HistoryFilterHelper.formatWatchTimeArabic(2 * 3_600_000L));
        assertEquals("2 س 35 د", HistoryFilterHelper.formatWatchTimeArabic((2 * 60 + 35) * 60_000L));

        HistoryStore store = HistoryStore.getInstance(context);
        store.addOrUpdate("Dune", "stremio:movie:tt15239678", null, "video", 3_600_000L, 7_200_000L, "stremio:movie:tt15239678");
        store.addOrUpdate("Local Clip", "file:///storage/emulated/0/clip.mp4", null, "video", 1_800_000L, 1_900_000L);

        // Legacy 4-arg signature
        HistoryUiState legacyState = HistoryComposeHost.buildState(context, SettingsStore.THEME_OCEAN, false, "");
        assertEquals(SettingsStore.THEME_OCEAN, legacyState.getThemeId());
        assertEquals(2, legacyState.getItems().size());
        assertEquals("all", legacyState.getTypeFilter());
        assertEquals("all", legacyState.getStatusFilter());
        assertEquals(2, legacyState.getStats().totalItems);
        assertEquals(1, legacyState.getStats().completedCount);
        assertEquals(1, legacyState.getStats().inProgressCount);
        assertEquals("1 س 30 د", legacyState.getFormattedWatchTime());

        // Extended 6-arg signature
        HistoryUiState stremioOnly = HistoryComposeHost.buildState(
                context, SettingsStore.THEME_DEFAULT, false, "", "stremio", "in_progress"
        );
        assertEquals(1, stremioOnly.getItems().size());
        assertEquals("Dune", stremioOnly.getItems().get(0).getTitle());
        assertEquals("Stremio", stremioOnly.getItems().get(0).getSourceBadge());
    }

    @Test
    public void watchPartyWebPlayerDisablesDebugLoggingInProductionHtml() {
        String html = WatchPartyWebPlayer.getSelfContainedHtml(
                "WP-724",
                "https://cdn.example.com/stream.m3u8",
                "Test Movie"
        );
        assertNotNull(html);
        assertTrue("Generated HTML must declare const DEBUG = false;", html.contains("const DEBUG = false;"));
        assertFalse("Generated HTML must not enable DEBUG = true in production", html.contains("const DEBUG = true;"));
        assertTrue(html.contains("WP-724"));
        assertTrue(html.contains("Test Movie"));
    }
}
