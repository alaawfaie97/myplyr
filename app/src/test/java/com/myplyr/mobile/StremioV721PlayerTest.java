package com.myplyr.mobile;

import android.content.Context;
import android.content.Intent;

import com.myplyr.mobile.e2e.harness.MockContextFactory;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Pure JVM unit tests for MyPlyr Android v7.21.0 player features:
 * - {@link StremioStreamSwitchSheet} filter/count/active matching & badge helpers
 * - {@link PlayerActivity} torrent stats pill formatting, Continue Watching & Trakt 80% guards,
 *   Binge Auto-Next prompt window, and direct download eligibility
 * - {@link MainActivity} {@code stremio:} History / Continue Watching parsing
 * - {@link DownloadHelper} & {@link DownloadService} HTTP header CRLF sanitization & forwarding
 */
public class StremioV721PlayerTest {

    private Context mockContext;

    @Before
    public void setUp() {
        mockContext = MockContextFactory.createMockContext();
    }

    @After
    public void tearDown() {
        MockContextFactory.reset();
    }

    private static StremioModels.StreamItem makeStream(String name,
                                                       String title,
                                                       String url,
                                                       String infoHash,
                                                       int fileIdx,
                                                       String ytId,
                                                       String externalUrl,
                                                       String addonId) {
        return new StremioModels.StreamItem(
                name, title, "", url, externalUrl, ytId,
                infoHash, fileIdx, Collections.emptyList(),
                "", "", 2_500_000_000L, "group-1", false,
                Collections.emptyMap(), Collections.emptyList(),
                addonId, "Torrentio"
        );
    }

    // =========================================================================
    // 1. StremioStreamSwitchSheet Filter, Counts & Active Matching Helpers
    // =========================================================================

    @Test
    public void testStreamSwitchFilterCountsAndSorting() {
        StremioModels.StreamItem s4kDebrid = makeStream(
                "[RD+] Torrentio 4K", "Movie.2160p.HDR 👤 120",
                "https://rd.example.com/4k.mkv", "", -1, "", "", "torrentio");
        StremioModels.StreamItem s1080P2p = makeStream(
                "Torrentio 1080p", "Movie.1080p 👤 450",
                "", "abcdef1234567890abcdef1234567890abcdef12", 0, "", "", "torrentio");
        StremioModels.StreamItem s720P2p = makeStream(
                "Torrentio 720p", "Movie.720p 👤 35",
                "", "1111111111111111111111111111111111111111", 1, "", "", "torrentio");

        List<StremioModels.StreamItem> all = Arrays.asList(s4kDebrid, s1080P2p, s720P2p);

        StremioStreamSwitchSheet.FilterCounts counts = StremioStreamSwitchSheet.countByFilter(all);
        assertEquals(3, counts.allCount);
        assertEquals(1, counts.uhd4kCount);
        assertEquals(1, counts.fhd1080Count);
        assertEquals(1, counts.debridCount);

        assertEquals(1, StremioStreamSwitchSheet.filterStreams(all, StremioModels.StreamFilter.UHD_4K).size());
        assertEquals(1, StremioStreamSwitchSheet.filterStreams(all, StremioModels.StreamFilter.FHD_1080P).size());
        assertEquals(1, StremioStreamSwitchSheet.filterStreams(all, StremioModels.StreamFilter.DEBRID_DIRECT).size());

        List<StremioModels.StreamItem> bySeeders =
                StremioStreamSwitchSheet.filterStreams(all, StremioModels.StreamFilter.MOST_SEEDERS);
        assertEquals(3, bySeeders.size());
        assertEquals(450, bySeeders.get(0).extractSeeders());
        assertEquals(120, bySeeders.get(1).extractSeeders());
        assertEquals(35, bySeeders.get(2).extractSeeders());
    }

    @Test
    public void testStreamSwitchActiveMatching() {
        StremioModels.StreamItem direct = makeStream(
                "[RD+] 4K", "Direct", "https://cdn.example.com/movie.mp4",
                "", -1, "", "", "torrentio");
        StremioModels.StreamItem torrentEp1 = makeStream(
                "Torrentio 1080p", "S01E01", "",
                "aabbccddeeff00112233445566778899aabbccdd", 1, "", "", "torrentio");
        StremioModels.StreamItem torrentEp2 = makeStream(
                "Torrentio 1080p", "S01E02", "",
                "aabbccddeeff00112233445566778899aabbccdd", 2, "", "", "torrentio");
        StremioModels.StreamItem yt = makeStream(
                "Trailer", "YouTube", "", "", -1, "dQw4w9WgXcQ", "", "yt");

        assertTrue(StremioStreamSwitchSheet.isStreamActive(
                direct, "https://cdn.example.com/movie.mp4", null, -1, null));
        assertFalse(StremioStreamSwitchSheet.isStreamActive(
                direct, "https://cdn.example.com/other.mp4", null, -1, null));

        // InfoHash + fileIdx matching
        assertTrue(StremioStreamSwitchSheet.isStreamActive(
                torrentEp1, "http://127.0.0.1:45678/ep1.mkv",
                "AABBCCDDEEFF00112233445566778899AABBCCDD", 1, "Torrentio 1080p"));
        assertFalse(StremioStreamSwitchSheet.isStreamActive(
                torrentEp2, "http://127.0.0.1:45678/ep1.mkv",
                "AABBCCDDEEFF00112233445566778899AABBCCDD", 1, "Torrentio 1080p"));

        // YouTube ID match
        assertTrue(StremioStreamSwitchSheet.isStreamActive(
                yt, "https://www.youtube.com/watch?v=dQw4w9WgXcQ", null, -1, null));

        // Chip & seeder badge labels
        assertEquals("4K (3)", StremioStreamSwitchSheet.formatChipLabel("4K", 3));
        assertEquals("4K", StremioStreamSwitchSheet.formatChipLabel("4K", 0));
        assertEquals("👤 88", StremioStreamSwitchSheet.formatSeedersBadge(88));
        assertEquals("", StremioStreamSwitchSheet.formatSeedersBadge(0));
    }

    // =========================================================================
    // 2. Live Torrent Stats Pill Formatting
    // =========================================================================

    @Test
    public void testFormatTorrentStatsPill() {
        assertEquals("", PlayerActivity.formatTorrentStatsPill(null));
        assertEquals("", PlayerActivity.formatTorrentStatsPill(StremioTorrentStreamer.StreamStats.inactive()));

        // External Stremio server mode hides P2P stats pill
        StremioTorrentStreamer.StreamStats external = new StremioTorrentStreamer.StreamStats(
                true, true, true, "hash", "video.mkv", 1_000_000L,
                100, 100, 0, 0, 0L, 0L, 0L, "External", "http://192.168.1.5:11470/h/0");
        assertEquals("", PlayerActivity.formatTorrentStatsPill(external));

        // Active P2P torrent with speed & total progress
        long speedBytes = Math.round(4.2 * 1024 * 1024);
        StremioTorrentStreamer.StreamStats p2p = new StremioTorrentStreamer.StreamStats(
                true, true, false, "hash", "video.mkv", 2_000_000_000L,
                100, 34, 18, 9, speedBytes, 0L, 680_000_000L, "Playing", "http://127.0.0.1:50000/v.mkv");
        String pill = PlayerActivity.formatTorrentStatsPill(p2p);
        assertTrue("Should start with magnet emoji: " + pill, pill.startsWith("\uD83E\uDDF2 18 Peers"));
        assertTrue("Should include MB/s speed: " + pill, pill.contains("4.2 MB/s"));
        assertTrue("Should include progress pct: " + pill, pill.endsWith("34%"));

        // Zero speed falls back to peers + bufferPercent without noisy 0 B/s
        StremioTorrentStreamer.StreamStats idleP2p = new StremioTorrentStreamer.StreamStats(
                true, false, false, "hash", "video.mkv", 0L,
                12, 0, 5, 1, 0L, 0L, 0L, "Buffering", null);
        assertEquals("\uD83E\uDDF2 5 Peers \u00b7 12%", PlayerActivity.formatTorrentStatsPill(idleP2p));
    }

    // =========================================================================
    // 3. Continue Watching, Trakt 80% Guard & Binge Auto-Next Thresholds
    // =========================================================================

    @Test
    public void testContinueWatchingAndTraktWatchedGuards() {
        // Duration must be > 30s and pos > 0
        assertFalse(PlayerActivity.shouldSaveStremioContinueWatching(null, 10_000L, 120_000L));
        assertFalse(PlayerActivity.shouldSaveStremioContinueWatching("tt1375666", 10_000L, 30_000L));
        assertFalse(PlayerActivity.shouldSaveStremioContinueWatching("tt1375666", 0L, 120_000L));
        assertTrue(PlayerActivity.shouldSaveStremioContinueWatching("tt1375666", 5_000L, 120_000L));

        // Trakt 80% threshold guard (once per item)
        long dur = 100_000L; // 100s (> 30s)
        assertFalse(PlayerActivity.shouldMarkTraktWatched("tt1375666", 79_000L, dur, false));
        assertTrue(PlayerActivity.shouldMarkTraktWatched("tt1375666", 80_000L, dur, false));
        assertTrue(PlayerActivity.shouldMarkTraktWatched("tt1375666", 95_000L, dur, false));
        assertFalse("Must fire at most once per item",
                PlayerActivity.shouldMarkTraktWatched("tt1375666", 95_000L, dur, true));
        assertFalse(PlayerActivity.shouldMarkTraktWatched("", 95_000L, dur, false));
        assertFalse(PlayerActivity.shouldMarkTraktWatched("tt1375666", 25_000L, 28_000L, false));
    }

    @Test
    public void testBingeAutoNextPromptThresholdsAndHelpers() {
        long dur = 2_400_000L; // 40 min

        // More than 45s left -> hidden
        assertFalse(PlayerActivity.shouldShowStremioBingePrompt(true, false, false, dur - 46_000L, dur, false));
        // Exactly 45s left -> visible
        assertTrue(PlayerActivity.shouldShowStremioBingePrompt(true, false, false, dur - 45_000L, dur, false));
        // 10s left -> visible
        assertTrue(PlayerActivity.shouldShowStremioBingePrompt(true, false, false, dur - 10_000L, dur, false));
        // STATE_ENDED -> visible even on shorter items
        assertTrue(PlayerActivity.shouldShowStremioBingePrompt(true, false, false, 15_000L, 15_000L, true));
        // Dismissed or no next episode or live -> never shown
        assertFalse(PlayerActivity.shouldShowStremioBingePrompt(true, true, false, dur - 10_000L, dur, false));
        assertFalse(PlayerActivity.shouldShowStremioBingePrompt(false, false, false, dur - 10_000L, dur, true));
        assertFalse(PlayerActivity.shouldShowStremioBingePrompt(true, false, true, dur - 10_000L, dur, true));

        // Episode code & base IMDb helpers
        assertEquals("S01E03", PlayerActivity.formatStremioEpisodeCode(1, 3));
        assertEquals("E7", PlayerActivity.formatStremioEpisodeCode(-1, 7));
        assertEquals("tt0903747", PlayerActivity.extractBaseImdbId("tt0903747:1:3"));
        assertEquals("tt1375666", PlayerActivity.extractBaseImdbId("tt1375666"));

        // Direct downloadable URL check (allows HTTP/HTTPS Debrid, blocks loopback & file://)
        assertTrue(PlayerActivity.isStremioDirectDownloadable("https://rd.example.com/movie.mp4"));
        assertTrue(PlayerActivity.isStremioDirectDownloadable("http://cdn.example.com/video.mkv"));
        assertFalse(PlayerActivity.isStremioDirectDownloadable("http://127.0.0.1:41234/video.mkv"));
        assertFalse(PlayerActivity.isStremioDirectDownloadable("http://localhost:11470/hash/0"));
        assertFalse(PlayerActivity.isStremioDirectDownloadable("file:///storage/emulated/0/movie.mp4"));
        assertFalse(PlayerActivity.isStremioDirectDownloadable(null));
    }

    // =========================================================================
    // 4. MainActivity stremio: History / Continue Watching Parsing
    // =========================================================================

    @Test
    public void testMainActivityParseStremioHistoryTarget() {
        MainActivity.StremioHistoryTarget ep = MainActivity.parseStremioHistoryTarget(
                "stremio:series:tt0903747:1:2",
                "http://127.0.0.1:51234/ep.mkv",
                "Breaking Bad · S01E02",
                420_000L,
                "Breaking Bad", "1", "2");
        assertNotNull(ep);
        assertEquals("series", ep.type);
        assertEquals("tt0903747", ep.baseId);
        assertEquals("tt0903747:1:2", ep.fullId);
        assertEquals("Breaking Bad", ep.title);
        assertEquals(1, ep.season);
        assertEquals(2, ep.episode);
        assertEquals(420_000L, ep.resumeMs);

        MainActivity.StremioHistoryTarget movie = MainActivity.parseStremioHistoryTarget(
                "", "stremio:movie:tt1375666", "Inception", 900_000L, null, null, null);
        assertNotNull(movie);
        assertEquals("movie", movie.type);
        assertEquals("tt1375666", movie.baseId);
        assertEquals(0, movie.season);
        assertEquals(0, movie.episode);

        // Short key without explicit type infers series when :S:E is present
        MainActivity.StremioHistoryTarget shortEp = MainActivity.parseStremioHistoryTarget(
                "stremio:tt0944947:3:9", "http://127.0.0.1:9999/v.mkv", "Game of Thrones",
                123_000L, null, null, null);
        assertNotNull(shortEp);
        assertEquals("series", shortEp.type);
        assertEquals("tt0944947", shortEp.baseId);
        assertEquals(3, shortEp.season);
        assertEquals(9, shortEp.episode);

        // Regular IPTV / direct HTTP entry returns null
        assertNull(MainActivity.parseStremioHistoryTarget(
                "iptv:ep:9912", "http://iptv.example.com/series/u/p/9912.mp4",
                "Show - Ep 1", 50_000L, "Show", "1", "1"));
    }

    // =========================================================================
    // 5. DownloadHelper & DownloadService HTTP Header Sanitization & Forwarding
    // =========================================================================

    @Test
    public void testDownloadHelperHeaderSanitizationAndJsonRoundTrip() {
        Map<String, String> dirty = new LinkedHashMap<>();
        dirty.put("Referer", "https://example.com/watch\r\nX-Injected: evil");
        dirty.put("Authorization", "Bearer tok_12345\n");
        dirty.put("Bad\r\nHeader", "value");
        dirty.put("Invalid Header Space", "value");
        dirty.put("Empty-Val", "  \r\n ");
        dirty.put("User-Agent", "MyPlyr/7.21.0");

        Map<String, String> clean = DownloadHelper.sanitizeHttpHeaders(dirty);
        assertEquals(3, clean.size());
        assertEquals("https://example.com/watchX-Injected: evil", clean.get("Referer"));
        assertFalse(clean.get("Referer").contains("\r"));
        assertFalse(clean.get("Referer").contains("\n"));
        assertEquals("Bearer tok_12345", clean.get("Authorization"));
        assertEquals("MyPlyr/7.21.0", clean.get("User-Agent"));
        assertFalse(clean.containsKey("Bad\r\nHeader"));
        assertFalse(clean.containsKey("Invalid Header Space"));
        assertFalse(clean.containsKey("Empty-Val"));

        String json = DownloadHelper.serializeHttpHeadersJson(dirty);
        assertFalse(json.isEmpty());
        Map<String, String> roundTrip = DownloadHelper.parseHttpHeadersJson(json);
        assertEquals(clean, roundTrip);

        // DownloadService yt-dlp options builder
        List<String> ytdlpOpts = DownloadService.buildSafeHeaderYtdlpOptions(dirty);
        assertEquals(6, ytdlpOpts.size());
        assertEquals("--add-header", ytdlpOpts.get(0));
        assertTrue(ytdlpOpts.get(1).startsWith("Referer: "));
        assertEquals("--add-header", ytdlpOpts.get(2));
        assertEquals("Authorization: Bearer tok_12345", ytdlpOpts.get(3));
        assertEquals("--add-header", ytdlpOpts.get(4));
        assertEquals("User-Agent: MyPlyr/7.21.0", ytdlpOpts.get(5));
    }

    @Test
    public void testDownloadHelperStartDownloadWithHeadersDispatchesService() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Referer", "https://debrid.example.com/");
        headers.put("User-Agent", "MyPlyr/7.21.0");

        AtomicBoolean started = new AtomicBoolean(false);
        DownloadHelper.startDownload(
                mockContext,
                null,
                "Test Movie",
                "https://cdn.example.com/movie.mp4",
                "https://img.example.com/poster.jpg",
                null,
                null,
                SettingsStore.DL_QUALITY_ORIGINAL,
                new DownloadHelper.SubtitleMergeSpec("/tmp/ar.srt", -1, 1.0, 0L),
                headers,
                new DownloadHelper.DownloadCallback() {
                    @Override
                    public void onDownloadStarted(long downloadId, String filename) {
                        started.set(true);
                    }

                    @Override
                    public void onDownloadError(String error) {
                    }
                });

        assertTrue(started.get());
        verify(mockContext, times(1)).startService(any(Intent.class));
    }
}
