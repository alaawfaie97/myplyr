package com.myplyr.mobile;

import android.content.Context;

import com.myplyr.mobile.e2e.harness.MockContextFactory;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class PlayerAndHistoryFixesTest {

    private Context context;

    @Before
    public void setUp() {
        HistoryStore.__testReset();
        MockContextFactory.reset();
        context = MockContextFactory.createMockContext();
    }

    @After
    public void tearDown() {
        HistoryStore.__testReset();
        MockContextFactory.reset();
    }

    @Test
    public void episodeTitleHelperCleansDuplicatedIptvStrings() {
        EpisodeTitleHelper.EpisodeDisplay d = EpisodeTitleHelper.resolve(
                "AR-SUBS - Supernatural - AR - Supernatural - S01E05 - Bloody Mary.mp4",
                "AR-SUBS - Supernatural",
                null,
                null
        );
        assertTrue(d.isEpisode);
        assertEquals("Supernatural", d.seriesName);
        assertEquals(1, d.seasonNum);
        assertEquals(5, d.episodeNum);
        assertEquals("Bloody Mary", d.episodeName);
        assertEquals("S01E05", d.shortCode());
        assertEquals("Supernatural", d.playerTitle());
        assertEquals("الموسم 1 · الحلقة 5 · Bloody Mary", d.playerSubtitle("cdn.example.com"));
        assertEquals("Supernatural — S01E05 · Bloody Mary", d.canonicalTitle());
    }

    @Test
    public void episodeTitleHelperHandlesNoExplicitSeriesAndNoSubtitle() {
        EpisodeTitleHelper.EpisodeDisplay d = EpisodeTitleHelper.resolve(
                "AR-SUBS - Supernatural - AR - Supernatural S02E14",
                null,
                null,
                null
        );
        assertTrue(d.isEpisode);
        assertEquals("Supernatural", d.seriesName);
        assertEquals(2, d.seasonNum);
        assertEquals(14, d.episodeNum);
        assertEquals("", d.episodeName);
        assertEquals("الموسم 2 · الحلقة 14 (S02E14)", d.playerSubtitle("cdn.example.com"));
    }

    @Test
    public void episodeTitleHelperHandlesArabicSeasonAndEpisode() {
        EpisodeTitleHelper.EpisodeDisplay d = EpisodeTitleHelper.resolve(
                "AR| باب الحارة - الموسم 3 - الحلقة 5",
                null,
                null,
                null
        );
        assertTrue(d.isEpisode);
        assertEquals("باب الحارة", d.seriesName);
        assertEquals(3, d.seasonNum);
        assertEquals(5, d.episodeNum);
        assertEquals("S03E05", d.shortCode());
    }

    @Test
    public void buildIptvEpisodeTitleAvoidsDuplication() {
        String built1 = EpisodeTitleHelper.buildIptvEpisodeTitle(
                "AR-SUBS - Supernatural",
                "1",
                "5",
                "AR - Supernatural - S01E05 - Bloody Mary"
        );
        assertEquals("Supernatural — S01E05 · Bloody Mary", built1);

        String built2 = EpisodeTitleHelper.buildIptvEpisodeTitle(
                "AR-SUBS - Supernatural",
                "1",
                "5",
                "الحلقة 5"
        );
        assertEquals("Supernatural — S01E05", built2);
    }

    @Test
    public void episodeTitleHelperPreservesNonEpisodesAndSafetyGuards() {
        EpisodeTitleHelper.EpisodeDisplay movie = EpisodeTitleHelper.resolve(
                "AR-SUBS - Interstellar 2014 1080p.mkv",
                null,
                null,
                null
        );
        assertFalse(movie.isEpisode);
        assertEquals("cdn.example.com", movie.playerSubtitle("cdn.example.com"));
        assertFalse(movie.playerTitle().contains("AR-SUBS"));

        // Never strip down to empty
        assertEquals("AR-SUBS", EpisodeTitleHelper.stripIptvNoise("AR-SUBS"));
    }

    @Test
    public void seriesUtilCleanForMatchNormalizesHyphenatedIptvTags() {
        String k1 = SeriesUtil.cleanForMatch("AR-SUBS - Supernatural");
        String k2 = SeriesUtil.cleanForMatch("AR| Supernatural");
        String k3 = SeriesUtil.cleanForMatch("Supernatural");
        String k4 = SeriesUtil.cleanForMatch("AR-SUBS - Supernatural - AR - Supernatural");
        assertEquals("supernatural", k1);
        assertEquals(k1, k2);
        assertEquals(k1, k3);
        assertEquals(k1, k4);
        assertEquals("csi miami", SeriesUtil.cleanForMatch("CSI: Miami"));
        assertEquals("watchmen", SeriesUtil.cleanForMatch("Watchmen"));
    }

    @Test
    public void progressFormattingWorksCleanly() {
        assertEquals("03:19", EpisodeTitleHelper.formatTimeCompact(199_000L));
        assertEquals("1:05:09", EpisodeTitleHelper.formatTimeCompact(3909_000L));
        assertEquals(
                "03:19 / 41:38 · متبقي 38 د",
                EpisodeTitleHelper.formatProgressSummary(199_000L, 2_498_000L)
        );
        assertEquals("✓ مكتمل", EpisodeTitleHelper.formatProgressSummary(2_350_000L, 2_498_000L));
    }

    @Test
    public void historyGroupingCombinesSeriesIntoWhereILeftOffCards() throws Exception {
        JSONObject ep1 = new JSONObject()
                .put("id", 1L)
                .put("title", "AR-SUBS - Supernatural - S01E01")
                .put("url", "http://host/series/u/p/101.mp4")
                .put("pos", 2400_000L)
                .put("dur", 2500_000L)
                .put("ts", 1000L);

        JSONObject ep5 = new JSONObject()
                .put("id", 2L)
                .put("title", "Supernatural — S01E05")
                .put("url", "http://host/series/u/p/105.mp4")
                .put("series", "AR-SUBS - Supernatural")
                .put("season", "1")
                .put("epNum", "5")
                .put("pos", 199_000L)
                .put("dur", 2_498_000L)
                .put("ts", 3000L);

        JSONObject movie = new JSONObject()
                .put("id", 3L)
                .put("title", "AR-SUBS - Inception")
                .put("url", "http://host/movie/u/p/500.mp4")
                .put("pos", 600_000L)
                .put("dur", 7200_000L)
                .put("ts", 2000L);

        List<HistoryGroupingHelper.HistoryGroup> grouped =
                HistoryGroupingHelper.groupByWhereILeftOff(Arrays.asList(ep1, ep5, movie));
        assertEquals(2, grouped.size());

        // Newest series comes first (ep5 ts=3000)
        HistoryGroupingHelper.HistoryGroup supernatural = grouped.get(0);
        assertTrue(supernatural.isSeries);
        assertEquals("Supernatural", supernatural.displayTitle);
        assertEquals(2, supernatural.watchedCount);
        assertEquals(1, supernatural.completedCount);
        assertEquals("الموسم 1 · الحلقة 5", supernatural.badgeText());
        assertEquals("وصلت 03:19 / 41:38 · متبقي 38 د", supernatural.progressText());
        assertEquals(Arrays.asList(2L, 1L), supernatural.allItemIds());

        // Movie stands alone (ts=2000)
        HistoryGroupingHelper.HistoryGroup mov = grouped.get(1);
        assertFalse(mov.isSeries);
        assertEquals("Inception", mov.displayTitle);
        assertEquals(1, mov.watchedCount);

        // Flat list shows all 3 separately
        List<HistoryGroupingHelper.HistoryGroup> flat =
                HistoryGroupingHelper.asFlatList(Arrays.asList(ep1, ep5, movie));
        assertEquals(3, flat.size());

        // Filter query
        assertEquals(1, HistoryGroupingHelper.filterByQuery(grouped, "S01E05").size());
        assertEquals(1, HistoryGroupingHelper.filterByQuery(grouped, "incept").size());
        assertEquals(0, HistoryGroupingHelper.filterByQuery(grouped, "nonexistent").size());
    }

    @Test
    public void historyStorePersistsSeriesMetadataDeduplicatesByEpisodeKeyAndDeletesMany() {
        HistoryStore hs = HistoryStore.getInstance(context);
        hs.addOrUpdate(
                "Supernatural — S01E05",
                "http://mirror1.xyz/series/u/p/105.mp4",
                null,
                "video",
                120_000L,
                2_400_000L,
                "iptv:ep:105",
                "Supernatural",
                "1",
                "5"
        );
        // Same episode opened later via mirror2 domain should update, not duplicate
        hs.addOrUpdate(
                "Supernatural — S01E05",
                "http://mirror2.xyz/series/u/p/105.mp4",
                null,
                "video",
                360_000L,
                2_400_000L,
                "iptv:ep:105",
                "Supernatural",
                "1",
                "5"
        );

        List<JSONObject> all = hs.getAll();
        assertEquals(1, all.size());
        JSONObject item = all.get(0);
        assertEquals("http://mirror2.xyz/series/u/p/105.mp4", item.optString("url"));
        assertEquals(360_000L, item.optLong("pos"));
        assertEquals("Supernatural", item.optString("series"));
        assertEquals("1", item.optString("season"));
        assertEquals("5", item.optString("epNum"));

        // Add another entry then delete both with deleteMany
        hs.addOrUpdate("Movie A", "http://mirror2.xyz/movie/u/p/99.mp4", null, "video", 50_000L, 1_000_000L);
        List<JSONObject> two = hs.getAll();
        assertEquals(2, two.size());
        hs.deleteMany(Arrays.asList(two.get(0).optLong("id"), two.get(1).optLong("id")));
        assertTrue(hs.getAll().isEmpty());
    }

    @Test
    public void videoCompressorShouldCompressCommandAndProgressParsing() {
        assertFalse(VideoCompressor.shouldCompress(1080, 2_000_000_000L, 2_500_000L, 0));
        assertTrue(VideoCompressor.shouldCompress(1080, 2_000_000_000L, 2_500_000L, 480));
        // User's screenshot case: 720p, 1.64 GB, 41m38s (~5.64 Mbps) compressed at 720p target
        assertTrue(VideoCompressor.shouldCompress(720, 1_761_646_302L, 2_498_000L, 720));
        // Already compact 480p (~800 kbps) -> skip
        assertFalse(VideoCompressor.shouldCompress(480, 240_000_000L, 2_400_000L, 480));

        List<String> cmd = VideoCompressor.buildCommand(
                new File("/data/app/libffmpeg.so"),
                new File("/sdcard/Download/ep.mkv"),
                new File("/sdcard/Download/ep.comp480.mp4"),
                480
        );
        assertTrue(cmd.contains("libx264"));
        assertFalse(cmd.contains("h264_mediacodec"));
        assertTrue(cmd.contains("scale=-2:'min(480,ih)'"));
        assertTrue(cmd.contains("-movflags"));
        assertTrue(cmd.contains("+faststart"));

        assertEquals(199_500L, VideoCompressor.parseOutTimeMs("out_time_us=199500000"));
        assertEquals(120_000L, VideoCompressor.parseOutTimeMs("out_time_ms=120000000"));
        assertEquals(199_500L, VideoCompressor.parseOutTimeMs("frame=4800 fps=40 time=00:03:19.50 bitrate=900kbits/s"));
        assertEquals(-1L, VideoCompressor.parseOutTimeMs("progress=continue"));
    }

    @Test
    public void settingsStoreDataSaverAndDownloadQualityWorkSafely() {
        SettingsStore ss = new SettingsStore(context);
        assertFalse(ss.isDataSaverBufferEnabled());
        ss.setDataSaverBufferEnabled(true);
        assertTrue(ss.isDataSaverBufferEnabled());

        assertEquals(SettingsStore.DL_QUALITY_ORIGINAL, ss.getDownloadQuality());
        ss.setDownloadQuality(SettingsStore.DL_QUALITY_480);
        assertEquals(SettingsStore.DL_QUALITY_480, ss.getDownloadQuality());
        assertEquals(480, SettingsStore.parseTargetHeight(ss.getDownloadQuality()));

        ss.setDownloadQuality("invalid_value");
        assertEquals(SettingsStore.DL_QUALITY_ORIGINAL, ss.getDownloadQuality());
        assertEquals(0, SettingsStore.parseTargetHeight(SettingsStore.DL_QUALITY_ORIGINAL));

        assertEquals(800_000, SettingsStore.maxBitrateForHeight(360));
        assertEquals(1_500_000, SettingsStore.maxBitrateForHeight(480));
        assertEquals(3_000_000, SettingsStore.maxBitrateForHeight(720));
    }

    @Test
    public void syncManagerIsWatchedIsSeasonAwareAndIgnoresLegacySeasonlessKeysWhenSeasonKnown() throws Exception {
        JSONObject watched = new JSONObject()
                .put("Supernatural|4", 1_700_000_000_000L)
                .put("Supernatural|S08E04", 1_700_000_100_000L);
        context.getSharedPreferences("myplyr_sync", Context.MODE_PRIVATE)
                .edit()
                .putString("watched", watched.toString())
                .apply();

        SyncManager sync = new SyncManager(context);
        assertTrue(sync.isWatched("Supernatural", "8", "4"));
        assertFalse(sync.isWatched("Supernatural", "7", "4"));
        assertFalse(sync.isWatched("Supernatural", "9", "4"));
        assertTrue(sync.isWatched("Supernatural", null, "4"));

        // Ensure legacy key alone does NOT pollute Season 8
        JSONObject legacyOnly = new JSONObject().put("Supernatural|4", 1_700_000_000_000L);
        context.getSharedPreferences("myplyr_sync", Context.MODE_PRIVATE)
                .edit()
                .putString("watched", legacyOnly.toString())
                .apply();
        assertFalse(sync.isWatched("Supernatural", "8", "4"));
        assertTrue(sync.isWatched("Supernatural", null, "4"));
    }

    @Test
    public void episodeTitleHelperStripsCountryPrefixesAndKeepsBalancedParentheses() {
        EpisodeTitleHelper.EpisodeDisplay gr = EpisodeTitleHelper.resolve(
                "GR - Supernatural - S06E22",
                "GR - Supernatural",
                "6",
                "22"
        );
        assertTrue(gr.isEpisode);
        assertEquals("Supernatural", gr.seriesName);
        assertEquals(6, gr.seasonNum);
        assertEquals(22, gr.episodeNum);

        EpisodeTitleHelper.EpisodeDisplay us = EpisodeTitleHelper.resolve(
                "Supernatural (US) - S06E22",
                null,
                null,
                null
        );
        assertTrue(us.isEpisode);
        assertEquals("Supernatural (US)", us.seriesName);
        assertEquals(6, us.seasonNum);
        assertEquals(22, us.episodeNum);
    }
}
