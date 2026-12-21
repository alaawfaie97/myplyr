package com.myplyr.mobile;

import androidx.annotation.OptIn;
import androidx.media3.common.AdPlaybackState;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Timeline;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.util.Clock;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.exoplayer.FormatHolder;
import androidx.media3.exoplayer.RendererConfiguration;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.SampleStream;
import androidx.media3.exoplayer.source.SinglePeriodTimeline;
import androidx.media3.exoplayer.text.SubtitleDecoderFactory;
import androidx.media3.exoplayer.text.TextOutput;
import androidx.media3.extractor.text.CuesWithTiming;
import androidx.media3.extractor.text.Subtitle;
import androidx.media3.extractor.text.SubtitleDecoder;
import androidx.media3.extractor.text.SubtitleInputBuffer;
import androidx.media3.extractor.text.SubtitleOutputBuffer;
import androidx.media3.extractor.text.SubtitleParser;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.Call;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for Subtitle & DeepSeek AI Translation upgrades:
 * - OpenSubtitles REST API v1 moviehash, query building, URL normalization, and result ranking
 * - LiveSubtitleTranslator markup stripping, Arabic filtering, cache normalization, and JSON payloads
 * - EmbeddedSubtitleExtractor bitmap detection, local URL resolution, and FFmpeg command args
 * - SavedSubtitleStore cross-mirror episode key generation
 * - SrtAiTranslator fast non-thinking JSON payload construction
 */
public class SubtitleAndAiUpgradesTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void computeMovieHashRejectsMissingOrSmallFiles() throws Exception {
        assertEquals("", AutoSubtitleController.computeMovieHash(null));
        assertEquals("", AutoSubtitleController.computeMovieHash(new File(tempFolder.getRoot(), "nonexistent.mkv")));

        File smallFile = tempFolder.newFile("small.mp4");
        try (FileOutputStream fos = new FileOutputStream(smallFile)) {
            fos.write(new byte[65536]); // 64 KB < 128 KB minimum
        }
        assertEquals("", AutoSubtitleController.computeMovieHash(smallFile));
    }

    @Test
    public void computeMovieHashMatchesOpenSubtitles64BitSpec() throws Exception {
        // 1) All-zero 256 KB file => hash equals file size (262144 = 0x40000)
        File zeroFile = tempFolder.newFile("zeros.mkv");
        byte[] zeros256k = new byte[256 * 1024];
        try (FileOutputStream fos = new FileOutputStream(zeroFile)) {
            fos.write(zeros256k);
        }
        assertEquals("0000000000040000", AutoSubtitleController.computeMovieHash(zeroFile));

        // 2) Pattern file verifying LE 64-bit summation across first 64 KB + last 64 KB + size
        File patternFile = tempFolder.newFile("pattern.mkv");
        byte[] data = new byte[256 * 1024];
        ByteBuffer firstChunk = ByteBuffer.wrap(data, 0, 8).order(ByteOrder.LITTLE_ENDIAN);
        firstChunk.putLong(0x0102030405060708L);
        ByteBuffer lastChunk = ByteBuffer.wrap(data, data.length - 8, 8).order(ByteOrder.LITTLE_ENDIAN);
        lastChunk.putLong(0x1112131415161718L);
        try (FileOutputStream fos = new FileOutputStream(patternFile)) {
            fos.write(data);
        }
        long expected = (long) data.length + 0x0102030405060708L + 0x1112131415161718L;
        assertEquals(String.format("%016x", expected), AutoSubtitleController.computeMovieHash(patternFile));
    }

    @Test
    public void buildSearchQueryAndUrlHandleEpisodesMoviesAndVipHosts() {
        EpisodeTitleHelper.EpisodeDisplay ep = EpisodeTitleHelper.resolve(
                "AR-SUBS - Supernatural - AR - Supernatural S01E05 Bloody Mary.mkv",
                null, null, null
        );
        AutoSubtitleController.SearchQuery epQuery = AutoSubtitleController.buildSearchQuery(
                ep, ep.rawTitle, ""
        );
        assertEquals("Supernatural", epQuery.query);
        assertEquals(1, epQuery.seasonNumber);
        assertEquals(5, epQuery.episodeNumber);
        assertEquals("episode", epQuery.type);

        String epUrl = AutoSubtitleController.buildSearchUrl(null, epQuery);
        assertTrue(epUrl.startsWith("https://api.opensubtitles.com/api/v1/subtitles?"));
        assertTrue(epUrl.contains("query=Supernatural"));
        assertTrue(epUrl.contains("season_number=1"));
        assertTrue(epUrl.contains("episode_number=5"));
        assertTrue(epUrl.contains("type=episode"));
        assertTrue(epUrl.contains("languages=ar%2Cen"));

        AutoSubtitleController.SearchQuery movieQuery = AutoSubtitleController.buildSearchQuery(
                null, "Inception.2010.1080p.BluRay.x264.mkv", "0000000000040000"
        );
        assertEquals("Inception 2010", movieQuery.query);
        assertEquals(0, movieQuery.seasonNumber);
        assertEquals(0, movieQuery.episodeNumber);
        assertEquals("", movieQuery.type);

        String vipUrl = AutoSubtitleController.buildSearchUrl("vip-api.opensubtitles.com/api/v1/", movieQuery);
        assertTrue(vipUrl.startsWith("https://vip-api.opensubtitles.com/api/v1/subtitles?"));
        assertTrue(vipUrl.contains("moviehash=0000000000040000"));
        assertFalse(vipUrl.contains("season_number="));

        assertEquals("https://api.opensubtitles.com", AutoSubtitleController.normalizeBaseUrl(""));
        assertEquals("https://api.opensubtitles.com", AutoSubtitleController.normalizeBaseUrl("https://api.opensubtitles.com/api/v1/"));
        assertEquals("https://vip-api.opensubtitles.com", AutoSubtitleController.normalizeBaseUrl("vip-api.opensubtitles.com"));
    }

    @Test
    public void parseAndRankResultsPrioritizesArabicHashHumanTrustedAndCapsAt20() throws Exception {
        JSONArray data = new JSONArray();

        // Fill 25 generic English results with high downloads first
        for (int i = 0; i < 25; i++) {
            data.put(makeSubtitleJson(1000 + i, "English.Generic." + i, "en",
                    5000 + i, false, false, false, false));
        }
        // Put invalid item (no file_id)
        data.put(makeSubtitleJson(-1L, "Invalid.NoFile", "ar", 99999, true, false, false, true));
        // Put late Arabic AI-translated item (index 26)
        data.put(makeSubtitleJson(2001L, "Arabic.AI.Translated", "ar", 900, false, true, false, false));
        // Put late Arabic human trusted + hash match (index 27)
        data.put(makeSubtitleJson(2002L, "Arabic.Human.HashMatch", "ar", 120, true, false, false, true));
        // Put late Arabic human untrusted (index 28)
        data.put(makeSubtitleJson(2003L, "Arabic.Human.Regular", "ar", 400, false, false, false, false));

        List<AutoSubtitleController.SubtitleItem> ranked = AutoSubtitleController.parseAndRankResults(data);
        assertEquals(20, ranked.size());

        // Arabic human + hash + trusted wins #1 despite only 120 downloads
        assertEquals(2002L, ranked.get(0).fileId);
        // Arabic human beats Arabic AI
        assertEquals(2003L, ranked.get(1).fileId);
        // Arabic AI beats English even if English has more downloads
        assertEquals(2001L, ranked.get(2).fileId);
        // Remaining 17 items are highest-download English items
        assertEquals("en", ranked.get(3).language);
        assertEquals(5024, ranked.get(3).downloadCount);

        String topLabel = AutoSubtitleController.formatItemLabel(ranked.get(0));
        assertTrue(topLabel.contains("[عربي]"));
        assertTrue(topLabel.contains("🎯"));
        assertTrue(topLabel.contains("✅"));
        assertTrue(topLabel.contains("Arabic.Human.HashMatch"));

        String aiLabel = AutoSubtitleController.formatItemLabel(ranked.get(2));
        assertTrue(aiLabel.contains("🤖"));
    }

    private static JSONObject makeSubtitleJson(long fileId, String release, String lang,
                                               int downloads, boolean trusted, boolean ai,
                                               boolean machine, boolean hashMatch) throws Exception {
        JSONObject fileObj = new JSONObject();
        if (fileId > 0) {
            fileObj.put("file_id", fileId);
        }
        fileObj.put("file_name", release + ".srt");

        JSONArray files = new JSONArray();
        files.put(fileObj);

        JSONObject attrs = new JSONObject();
        attrs.put("release", release);
        attrs.put("language", lang);
        attrs.put("download_count", downloads);
        attrs.put("ratings", 8.5);
        attrs.put("from_trusted", trusted);
        attrs.put("ai_translated", ai);
        attrs.put("machine_translated", machine);
        attrs.put("moviehash_match", hashMatch);
        attrs.put("hearing_impaired", false);
        attrs.put("files", files);

        JSONObject root = new JSONObject();
        root.put("attributes", attrs);
        return root;
    }

    @Test
    public void liveSubtitleTranslatorHelpersCleanFilterAndBuildPayloads() throws Exception {
        String rawCue = "{\\an8}<i>Sam, what happened?</i>\\N<b>Run now!</b>";
        String cleaned = LiveSubtitleTranslator.stripSubtitleMarkup(rawCue);
        assertEquals("Sam, what happened?\nRun now!", cleaned);

        assertFalse(LiveSubtitleTranslator.isPredominantlyArabic(cleaned));
        assertFalse(LiveSubtitleTranslator.shouldSkipTranslation(cleaned));

        assertTrue(LiveSubtitleTranslator.isPredominantlyArabic("مرحباً يا سام، هل أنت بخير؟"));
        assertTrue(LiveSubtitleTranslator.shouldSkipTranslation("مرحباً يا سام، هل أنت بخير؟"));
        assertTrue(LiveSubtitleTranslator.shouldSkipTranslation("  "));
        assertTrue(LiveSubtitleTranslator.shouldSkipTranslation("♪ ♪ 123 !? ♪"));

        assertEquals("Hello there", LiveSubtitleTranslator.normalizeCacheKey("  Hello   \t  there  "));
        assertEquals("مرحباً بكم", LiveSubtitleTranslator.cleanModelOutput("```text\n\"مرحباً بكم\"\n```"));

        List<String> ctx = Arrays.asList("Who is there? => من هناك؟", "It's me. => إنه أنا.");
        JSONObject fastBody = LiveSubtitleTranslator.buildLiveRequestBody("Open the door.", ctx, true);
        assertEquals("deepseek-flash", fastBody.getString("model"));
        assertEquals("disabled", fastBody.getJSONObject("thinking").getString("type"));
        String userPrompt = fastBody.getJSONArray("messages").getJSONObject(1).getString("content");
        assertTrue(userPrompt.contains("Who is there? => من هناك؟"));
        assertTrue(userPrompt.contains("Open the door."));

        JSONObject plainBody = LiveSubtitleTranslator.buildLiveRequestBody("Open the door.", null, false);
        assertFalse(plainBody.has("thinking"));
    }

    @Test
    public void embeddedSubtitleExtractorHelpersDetectMimesUrlsAndCommands() throws Exception {
        assertTrue(EmbeddedSubtitleExtractor.isBitmapSubtitleMime("application/pgs"));
        assertTrue(EmbeddedSubtitleExtractor.isBitmapSubtitleMime("application/dvbsubs"));
        assertTrue(EmbeddedSubtitleExtractor.isBitmapSubtitleMime("application/vobsub"));
        assertTrue(EmbeddedSubtitleExtractor.isBitmapSubtitleMime("video/dvd_sub"));
        assertFalse(EmbeddedSubtitleExtractor.isBitmapSubtitleMime("application/x-subrip"));
        assertFalse(EmbeddedSubtitleExtractor.isBitmapSubtitleMime("text/x-ssa"));
        assertFalse(EmbeddedSubtitleExtractor.isBitmapSubtitleMime("text/vtt"));

        assertFalse(EmbeddedSubtitleExtractor.isLocalMediaUrl("http://cdn.example.com/ep1.mkv"));
        assertFalse(EmbeddedSubtitleExtractor.isLocalMediaUrl("https://cdn.example.com/ep1.mkv"));
        assertFalse(EmbeddedSubtitleExtractor.isLocalMediaUrl("content://media/external/video/1"));
        assertTrue(EmbeddedSubtitleExtractor.isLocalMediaUrl("file:///storage/emulated/0/Download/ep1.mkv"));
        assertTrue(EmbeddedSubtitleExtractor.isLocalMediaUrl("/storage/emulated/0/Download/ep1.mkv"));

        File videoFile = tempFolder.newFile("episode 1.mkv");
        assertNotNull(EmbeddedSubtitleExtractor.resolveLocalMediaFile(videoFile.toURI().toString()));
        assertNull(EmbeddedSubtitleExtractor.resolveLocalMediaFile("https://example.com/video.mkv"));

        File bin = new File("/app/lib/libffmpeg.so");
        File out = new File("/tmp/out.srt");
        List<String> cmd = EmbeddedSubtitleExtractor.buildExtractCommand(bin, videoFile, 2, out);
        assertEquals(Arrays.asList(
                bin.getAbsolutePath(),
                "-y",
                "-i",
                videoFile.getAbsolutePath(),
                "-vn",
                "-an",
                "-map",
                "0:s:2",
                "-c:s",
                "srt",
                out.getAbsolutePath()
        ), cmd);
    }

    @Test
    public void savedSubtitleStoreBuildKeyIsStableAcrossServerUrls() {
        EpisodeTitleHelper.EpisodeDisplay ep = EpisodeTitleHelper.resolve(
                "Supernatural S01E05 Bloody Mary.mkv", null, null, null
        );
        String keyA = SavedSubtitleStore.buildKey(ep, "http://mirror1.xyz/series/u/p/101.mkv", 10L);
        String keyB = SavedSubtitleStore.buildKey(ep, "http://mirror2.xyz/series/u/p/999.mkv", 88L);
        assertEquals("ep:supernatural:s1e5", keyA);
        assertEquals(keyA, keyB);

        assertEquals("id:42", SavedSubtitleStore.buildKey(null, "https://example.com/movie.mp4", 42L));
        assertEquals("url:https://example.com/movie.mp4",
                SavedSubtitleStore.buildKey(null, "https://example.com/movie.mp4", 0L));
        assertEquals("", SavedSubtitleStore.buildKey(null, "", -1L));
    }

    @Test
    public void srtAiTranslatorBuildBatchRequestBodySupportsDisableThinkingToggle() throws Exception {
        JSONObject fast = SrtAiTranslator.buildBatchRequestBody(
                "deepseek-flash", "sys", "usr", 4096, true
        );
        assertEquals("deepseek-flash", fast.getString("model"));
        assertEquals("disabled", fast.getJSONObject("thinking").getString("type"));
        assertEquals(4096, fast.getInt("max_tokens"));

        JSONObject fallback = SrtAiTranslator.buildBatchRequestBody(
                "deepseek-v4-flash", "sys", "usr", 6000, false
        );
        assertEquals("deepseek-v4-flash", fallback.getString("model"));
        assertFalse(fallback.has("thinking"));
    }

    @Test
    public void embeddedSubtitleOffsetShiftsQueriesAndEventsWithoutChangingSource() {
        assertEquals(1500000L, SubtitleOffsetRenderersFactory.eventTimeUs(1000000L, 500000L));
        assertEquals(500000L, SubtitleOffsetRenderersFactory.queryTimeUs(1000000L, 500000L));
        assertEquals(500000L, SubtitleOffsetRenderersFactory.eventTimeUs(1000000L, -500000L));
        assertEquals(1500000L, SubtitleOffsetRenderersFactory.queryTimeUs(1000000L, -500000L));
    }

    @Test
    public void embeddedSubtitleOffsetSaturatesAtLongBounds() {
        assertEquals(Long.MAX_VALUE, SubtitleOffsetRenderersFactory.eventTimeUs(Long.MAX_VALUE - 1L, 10L));
        assertEquals(10000000L, SubtitleOffsetRenderersFactory.clampOffsetUs(Long.MAX_VALUE));
        assertEquals(-10000000L, SubtitleOffsetRenderersFactory.clampOffsetUs(Long.MIN_VALUE));
    }

    @Test
    public void embeddedSubtitleOffsetKeyIsPerMediaAndPerTrack() {
        String first = SubtitleOffsetRenderersFactory.buildKey("ep:s1e1", "ara-1", "ar", "Arabic", "application/subrip");
        String sameTrack = SubtitleOffsetRenderersFactory.buildKey("ep:s1e1", "ara-1", "ar", "Arabic", "application/subrip");
        String otherTrack = SubtitleOffsetRenderersFactory.buildKey("ep:s1e1", "eng-1", "en", "English", "application/subrip");
        String otherEpisode = SubtitleOffsetRenderersFactory.buildKey("ep:s1e2", "ara-1", "ar", "Arabic", "application/subrip");
        assertEquals(first, sameTrack);
        assertNotEquals(first, otherTrack);
        assertNotEquals(first, otherEpisode);
    }

    @Test
    public void shiftRendererPositionUsPreservesSentinelsAndShiftsNormalPositions() {
        assertEquals(5_000_000L, SubtitleOffsetRenderersFactory.shiftRendererPositionUs(5_000_000L, 0L));
        assertEquals(C.TIME_UNSET, SubtitleOffsetRenderersFactory.shiftRendererPositionUs(C.TIME_UNSET, 500_000L));
        assertEquals(C.TIME_END_OF_SOURCE, SubtitleOffsetRenderersFactory.shiftRendererPositionUs(C.TIME_END_OF_SOURCE, -500_000L));
        assertEquals(4_500_000L, SubtitleOffsetRenderersFactory.shiftRendererPositionUs(5_000_000L, 500_000L));
        assertEquals(5_500_000L, SubtitleOffsetRenderersFactory.shiftRendererPositionUs(5_000_000L, -500_000L));
    }

    @Test
    public void liveSubtitleTranslatorStaleGenerationDetectsSupersededCues() {
        assertTrue(LiveSubtitleTranslator.isStaleGeneration(1L, 2L));
        assertTrue(LiveSubtitleTranslator.isStaleGeneration(4L, 10L));
        assertFalse(LiveSubtitleTranslator.isStaleGeneration(5L, 5L));
        assertFalse(LiveSubtitleTranslator.isStaleGeneration(6L, 5L));
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void shiftBufferTimeUsPreservesSentinelsAndAvoidsTimeUnsetCollision() {
        assertEquals(5_000_000L, SubtitleOffsetRenderersFactory.shiftBufferTimeUs(5_000_000L, 0L));
        assertEquals(C.TIME_UNSET, SubtitleOffsetRenderersFactory.shiftBufferTimeUs(C.TIME_UNSET, 500_000L));
        assertEquals(C.TIME_END_OF_SOURCE, SubtitleOffsetRenderersFactory.shiftBufferTimeUs(C.TIME_END_OF_SOURCE, -500_000L));
        assertEquals(5_500_000L, SubtitleOffsetRenderersFactory.shiftBufferTimeUs(5_000_000L, 500_000L));
        assertEquals(4_500_000L, SubtitleOffsetRenderersFactory.shiftBufferTimeUs(5_000_000L, -500_000L));
        long avoided = SubtitleOffsetRenderersFactory.shiftBufferTimeUs(C.TIME_UNSET + 500_000L, -500_000L);
        assertNotEquals(C.TIME_UNSET, avoided);
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void offsetDecoderUnwrapsZeroOffsetAndEndOfStreamAndShiftsNonZeroOffset() throws Exception {
        Subtitle fakeSubtitle = new Subtitle() {
            private final long[] events = new long[]{1_000_000L, 3_000_000L};

            @Override
            public int getNextEventTimeIndex(long timeUs) {
                if (timeUs < events[0]) return 0;
                if (timeUs < events[1]) return 1;
                return C.INDEX_UNSET;
            }

            @Override
            public int getEventTimeCount() {
                return events.length;
            }

            @Override
            public long getEventTime(int index) {
                return events[index];
            }

            @Override
            public List<Cue> getCues(long timeUs) {
                if (timeUs >= events[0] && timeUs < events[1]) {
                    return Collections.singletonList(new Cue.Builder().setText("hello").build());
                }
                return Collections.emptyList();
            }
        };

        AtomicBoolean released = new AtomicBoolean(false);
        SubtitleOutputBuffer delegateBuffer = new SubtitleOutputBuffer() {
            @Override
            public void release() {
                released.set(true);
            }
        };
        delegateBuffer.setContent(1_000_000L, fakeSubtitle, 0L);

        SubtitleOutputBuffer eosBuffer = new SubtitleOutputBuffer() {
            @Override
            public void release() {
            }
        };
        eosBuffer.setFlags(C.BUFFER_FLAG_END_OF_STREAM);

        SubtitleDecoder mockDelegate = mock(SubtitleDecoder.class);
        when(mockDelegate.dequeueOutputBuffer()).thenReturn(delegateBuffer, eosBuffer, delegateBuffer);

        SubtitleOffsetRenderersFactory.SubtitleOffsetState state =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        SubtitleOffsetRenderersFactory.OffsetDecoder decoder =
                new SubtitleOffsetRenderersFactory.OffsetDecoder(mockDelegate, state);

        // 1) offset == 0 returns delegate buffer directly unwrapped
        state.setOffsetMs(0L);
        assertSame(delegateBuffer, decoder.dequeueOutputBuffer());

        // 2) non-zero offset still returns EOS unwrapped
        state.setOffsetMs(500L);
        assertSame(eosBuffer, decoder.dequeueOutputBuffer());

        // 3) non-zero offset wraps regular output buffer and shifts positions/events/queries
        decoder.setOutputStartTimeUs(2_000_000L);
        verify(mockDelegate).setOutputStartTimeUs(1_500_000L);
        decoder.setPositionUs(2_500_000L);
        verify(mockDelegate).setPositionUs(2_000_000L);

        SubtitleOutputBuffer wrapped = decoder.dequeueOutputBuffer();
        assertNotNull(wrapped);
        assertNotSame(delegateBuffer, wrapped);
        assertEquals(1_500_000L, wrapped.timeUs);
        assertEquals(2, wrapped.getEventTimeCount());
        assertEquals(1_500_000L, wrapped.getEventTime(0));
        assertEquals(3_500_000L, wrapped.getEventTime(1));
        assertEquals(1, wrapped.getNextEventTimeIndex(2_000_000L));
        assertTrue(wrapped.getCues(1_200_000L).isEmpty());
        assertEquals(1, wrapped.getCues(1_500_000L).size());

        wrapped.release();
        assertTrue(released.get());
    }

    @Test
    public void subtitleTextUtilToWebVttNormalizesMalformedTimingsAndProtectsDialogue() {
        String srt = "1\r\n"
                + "0:01:23,45 --> 0:01:25,8\r\n"
                + "الساعة 12:30.5 مساءً\r\n"
                + "\r\n"
                + "2\r\n"
                + "00:01:26,100-->00:01:28,200 align:start\r\n"
                + "السطر الثاني\r\n";

        String noOffset = SubtitleTextUtil.toWebVtt(srt, 0L);
        assertTrue(noOffset.startsWith("WEBVTT\n\n"));
        assertTrue(noOffset.contains("00:01:23.450 --> 00:01:25.800"));
        assertTrue(noOffset.contains("الساعة 12:30.5 مساءً"));
        assertTrue(noOffset.contains("00:01:26.100 --> 00:01:28.200 align:start"));

        String plusOffset = SubtitleTextUtil.toWebVtt(srt, 500L);
        assertTrue(plusOffset.contains("00:01:23.950 --> 00:01:26.300"));
        assertTrue(plusOffset.contains("00:01:26.600 --> 00:01:28.700 align:start"));
        assertTrue(plusOffset.contains("الساعة 12:30.5 مساءً"));

        String earlySrt = "1\n00:00:01,000 --> 00:00:03,000\nبداية 00:05.50\n";
        String negOffset = SubtitleTextUtil.toWebVtt(earlySrt, -2000L);
        assertTrue(negOffset.contains("00:00:00.000 --> 00:00:01.000"));
        assertTrue(negOffset.contains("بداية 00:05.50"));
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void cueTimelineResolverMergeHandlesOverlappingSimultaneousOutOfOrderAndUnsetDuration() {
        SubtitleOffsetRenderersFactory.CueTimelineResolver resolver =
                new SubtitleOffsetRenderersFactory.CueTimelineResolver(/* mergeMode= */ true);

        Cue cueA = new Cue.Builder().setText("A").build();
        Cue cueB = new Cue.Builder().setText("B").build();
        Cue cueC = new Cue.Builder().setText("C").build();
        Cue cueLong = new Cue.Builder().setText("Long").build();
        Cue cueShort = new Cue.Builder().setText("Short").build();
        Cue cueLate = new Cue.Builder().setText("Late").build();
        Cue cueEarlier = new Cue.Builder().setText("Earlier").build();
        Cue cueUnset = new Cue.Builder().setText("UnsetDur").build();
        Cue cueAfterUnset = new Cue.Builder().setText("AfterUnset").build();

        // Overlapping rapid dialogue: [10..15] A, [11..13] B, [12..16] C
        assertTrue(resolver.addCues(new CuesWithTiming(Collections.singletonList(cueA), 10_000_000L, 5_000_000L), 10_500_000L));
        assertTrue(resolver.addCues(new CuesWithTiming(Collections.singletonList(cueB), 11_000_000L, 2_000_000L), 11_500_000L));
        assertTrue(resolver.addCues(new CuesWithTiming(Collections.singletonList(cueC), 12_000_000L, 4_000_000L), 12_500_000L));

        assertEquals(Collections.singletonList("A"), cueTexts(resolver.getCuesAtTimeUs(10_500_000L)));
        assertEquals(Arrays.asList("A", "B"), cueTexts(resolver.getCuesAtTimeUs(11_500_000L)));
        assertEquals(Arrays.asList("A", "B", "C"), cueTexts(resolver.getCuesAtTimeUs(12_500_000L)));
        assertEquals(Arrays.asList("A", "C"), cueTexts(resolver.getCuesAtTimeUs(13_500_000L)));
        assertEquals(Collections.singletonList("C"), cueTexts(resolver.getCuesAtTimeUs(15_500_000L)));
        assertTrue(resolver.getCuesAtTimeUs(16_000_000L).isEmpty());

        assertEquals(11_000_000L, resolver.getNextCueChangeTimeUs(10_500_000L));
        assertEquals(13_000_000L, resolver.getNextCueChangeTimeUs(12_500_000L));
        assertEquals(15_000_000L, resolver.getNextCueChangeTimeUs(13_500_000L));

        // Simultaneous start with different durations: longer cue ordered first (matches MergingCuesResolver)
        resolver.addCues(new CuesWithTiming(Collections.singletonList(cueShort), 20_000_000L, 2_000_000L), 20_000_000L);
        resolver.addCues(new CuesWithTiming(Collections.singletonList(cueLong), 20_000_000L, 5_000_000L), 20_000_000L);
        assertEquals(Arrays.asList("Long", "Short"), cueTexts(resolver.getCuesAtTimeUs(21_000_000L)));
        assertEquals(Collections.singletonList("Long"), cueTexts(resolver.getCuesAtTimeUs(23_000_000L)));

        // Out-of-order insertion
        resolver.addCues(new CuesWithTiming(Collections.singletonList(cueLate), 30_000_000L, 2_000_000L), 28_000_000L);
        resolver.addCues(new CuesWithTiming(Collections.singletonList(cueEarlier), 28_000_000L, 1_500_000L), 28_500_000L);
        assertEquals(Collections.singletonList("Earlier"), cueTexts(resolver.getCuesAtTimeUs(28_500_000L)));

        // Malformed MKV cue with durationUs == TIME_UNSET does NOT throw; ends cleanly at next cue or fallback cap
        resolver.addCues(new CuesWithTiming(Collections.singletonList(cueUnset), 40_000_000L, C.TIME_UNSET), 41_000_000L);
        assertEquals(Collections.singletonList("UnsetDur"), cueTexts(resolver.getCuesAtTimeUs(41_000_000L)));
        assertTrue(resolver.getCuesAtTimeUs(49_000_000L).isEmpty()); // beyond 8s fallback cap
        resolver.addCues(new CuesWithTiming(Collections.singletonList(cueAfterUnset), 43_000_000L, 2_000_000L), 43_500_000L);
        assertEquals(Collections.singletonList("AfterUnset"), cueTexts(resolver.getCuesAtTimeUs(43_500_000L)));

        // Zero/negative/empty-unset cues ignored cleanly without crashing
        assertFalse(resolver.addCues(new CuesWithTiming(Collections.singletonList(cueA), 50_000_000L, 0L), 50_000_000L));
        assertFalse(resolver.addCues(new CuesWithTiming(Collections.singletonList(cueA), 50_000_000L, -1000L), 50_000_000L));
        assertFalse(resolver.addCues(new CuesWithTiming(Collections.emptyList(), 50_000_000L, C.TIME_UNSET), 50_000_000L));

        // Rolling retention pruning evicts old ended cues while keeping cues spanning cutoff
        resolver.addCues(new CuesWithTiming(Collections.singletonList(cueA), 14_000_000L, 10_000_000L), 20_000_000L); // [14..24]
        resolver.pruneOldCues(17_000_000L, 512);
        assertTrue(resolver.getCuesAtTimeUs(11_500_000L).isEmpty()); // pruned
        assertEquals(Collections.singletonList("A"), cueTexts(resolver.getCuesAtTimeUs(18_000_000L))); // kept!
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void cueTimelineResolverReplaceHandlesTx3gUnsetDurationClearingAndPruning() {
        SubtitleOffsetRenderersFactory.CueTimelineResolver resolver =
                new SubtitleOffsetRenderersFactory.CueTimelineResolver(/* mergeMode= */ false);

        Cue first = new Cue.Builder().setText("First").build();
        Cue second = new Cue.Builder().setText("Second").build();

        assertTrue(resolver.addCues(new CuesWithTiming(Collections.singletonList(first), 5_000_000L, C.TIME_UNSET), 6_000_000L));
        assertEquals(Collections.singletonList("First"), cueTexts(resolver.getCuesAtTimeUs(6_000_000L)));
        assertEquals(C.TIME_END_OF_SOURCE, resolver.getNextCueChangeTimeUs(6_000_000L));

        // Empty clearing cue replaces open-ended cue and reports relevant update
        assertTrue(resolver.addCues(new CuesWithTiming(Collections.emptyList(), 12_000_000L, C.TIME_UNSET), 12_500_000L));
        assertTrue(resolver.getCuesAtTimeUs(12_500_000L).isEmpty());

        // Cue with explicit duration
        assertTrue(resolver.addCues(new CuesWithTiming(Collections.singletonList(second), 15_000_000L, 3_000_000L), 16_000_000L));
        assertEquals(Collections.singletonList("Second"), cueTexts(resolver.getCuesAtTimeUs(16_000_000L)));
        assertEquals(18_000_000L, resolver.getNextCueChangeTimeUs(16_000_000L));
        assertTrue(resolver.getCuesAtTimeUs(18_000_000L).isEmpty());
        assertEquals(C.TIME_END_OF_SOURCE, resolver.getNextCueChangeTimeUs(18_000_000L));

        // Open-ended cue active across prune cutoff MUST NOT be evicted
        Cue openLate = new Cue.Builder().setText("OpenLate").build();
        resolver.addCues(new CuesWithTiming(Collections.singletonList(openLate), 20_000_000L, C.TIME_UNSET), 21_000_000L);
        resolver.pruneOldCues(25_000_000L, 512);
        assertEquals(Collections.singletonList("OpenLate"), cueTexts(resolver.getCuesAtTimeUs(26_000_000L)));
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void safeSubtitleParserFactorySwallowsMalformedSamplesAndDelegatesValidSamples() {
        SubtitleParser flakyParser = new SubtitleParser() {
            @Override
            public void parse(byte[] data, int offset, int length, OutputOptions outputOptions,
                              androidx.media3.common.util.Consumer<CuesWithTiming> output) {
                String text = new String(data, offset, length, StandardCharsets.UTF_8);
                if ("malformed".equals(text)) {
                    throw new IllegalArgumentException("Corrupt subtitle payload");
                }
                output.accept(new CuesWithTiming(
                        Collections.singletonList(new Cue.Builder().setText(text).build()),
                        1_000_000L, 2_000_000L));
            }

            @Override
            public int getCueReplacementBehavior() {
                return Format.CUE_REPLACEMENT_BEHAVIOR_MERGE;
            }
        };

        SubtitleParser.Factory mockFactory = mock(SubtitleParser.Factory.class);
        Format fmt = new Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).build();
        when(mockFactory.supportsFormat(fmt)).thenReturn(true);
        when(mockFactory.getCueReplacementBehavior(fmt)).thenReturn(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE);
        when(mockFactory.create(fmt)).thenReturn(flakyParser);

        SubtitleParser.Factory safeFactory = new SubtitleOffsetRenderersFactory.SafeSubtitleParserFactory(mockFactory);
        assertTrue(safeFactory.supportsFormat(fmt));
        SubtitleParser safeParser = safeFactory.create(fmt);

        List<CuesWithTiming> emitted = new ArrayList<>();
        // Malformed sample + out-of-bounds slices must NOT throw
        byte[] bad = "malformed".getBytes(StandardCharsets.UTF_8);
        safeParser.parse(bad, 0, bad.length, SubtitleParser.OutputOptions.allCues(), emitted::add);
        safeParser.parse(bad, -1, bad.length, SubtitleParser.OutputOptions.allCues(), emitted::add);
        safeParser.parse(bad, 0, bad.length + 5, SubtitleParser.OutputOptions.allCues(), emitted::add);
        assertTrue(emitted.isEmpty());

        // Subsequent valid sample still succeeds cleanly
        byte[] good = "hello".getBytes(StandardCharsets.UTF_8);
        safeParser.parse(good, 0, good.length, SubtitleParser.OutputOptions.allCues(), emitted::add);
        assertEquals(1, emitted.size());
        assertEquals(1_000_000L, emitted.get(0).startTimeUs);
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void offsetTextRendererDrainsOverlappingLateEpisodeCuesAndAppliesLiveOffsetWithoutSeek() throws Exception {
        long baseUs = 40L * 60L * 1_000_000L; // 40:00 (late in episode)
        Map<Integer, CuesWithTiming> encodedMap = new HashMap<>();
        encodedMap.put(1, new CuesWithTiming(Collections.singletonList(new Cue.Builder().setText("A").build()),
                baseUs, 5_000_000L)); // 40:00.0 .. 40:05.0
        encodedMap.put(2, new CuesWithTiming(Collections.singletonList(new Cue.Builder().setText("B").build()),
                baseUs + 200_000L, 1_800_000L)); // 40:00.2 .. 40:02.0
        encodedMap.put(3, new CuesWithTiming(Collections.singletonList(new Cue.Builder().setText("C").build()),
                baseUs + 500_000L, 2_500_000L)); // 40:00.5 .. 40:03.0
        // id 4 will simulate a corrupt sample that throws in decoder
        encodedMap.put(5, new CuesWithTiming(Collections.singletonList(new Cue.Builder().setText("Future").build()),
                baseUs + 6_000_000L, 2_000_000L)); // 40:06.0 .. 40:08.0

        FakeCueSampleStream stream = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(baseUs, 1),
                FakeCueSampleStream.sample(baseUs + 200_000L, 2),
                FakeCueSampleStream.sample(baseUs + 500_000L, 3),
                FakeCueSampleStream.sample(baseUs + 1_000_000L, 4), // corrupt!
                FakeCueSampleStream.sample(baseUs + 6_000_000L, 5),
                FakeCueSampleStream.eos()
        ));

        List<List<String>> emittedHistory = new ArrayList<>();
        TextOutput output = new TextOutput() {
            @Override
            public void onCues(CueGroup cueGroup) {
                emittedHistory.add(cueTexts(cueGroup.cues));
            }
        };

        SubtitleOffsetRenderersFactory.SubtitleOffsetState offsetState =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        output,
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        offsetState,
                        (startTimeUs, bytes, offset, length) -> {
                            int id = ByteBuffer.wrap(bytes, offset, length).getInt();
                            if (id == 4) {
                                throw new IllegalStateException("corrupt parcel");
                            }
                            return encodedMap.get(id);
                        });

        Format cuesFormat = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();
        assertEquals(C.FORMAT_HANDLED, androidx.media3.exoplayer.RendererCapabilities.getFormatSupport(
                renderer.supportsFormat(cuesFormat)));

        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.enable(
                RendererConfiguration.DEFAULT,
                new Format[]{cuesFormat},
                stream,
                baseUs,
                false,
                false,
                baseUs,
                0L,
                new MediaSource.MediaPeriodId("ep"));
        renderer.setCurrentStreamFinal();
        renderer.start();
        emittedHistory.clear();

        // 1) Single render tick at 40:00.5 drains all 3 overlapping cues and skips corrupt #4
        renderer.render(baseUs + 500_000L, 0L);
        assertEquals(1, emittedHistory.size());
        assertEquals(Arrays.asList("A", "B", "C"), emittedHistory.get(0));
        assertFalse(renderer.isEnded());

        // 2) Subsequent ticks with unchanged cues do NOT spam duplicate onCues
        renderer.render(baseUs + 700_000L, 0L);
        renderer.render(baseUs + 900_000L, 0L);
        assertEquals(1, emittedHistory.size());

        // 3) At 40:03.5 only A remains active (B ended at 40:02, C ended at 40:03)
        renderer.render(baseUs + 3_500_000L, 0L);
        assertEquals(2, emittedHistory.size());
        assertEquals(Collections.singletonList("A"), emittedHistory.get(1));

        // 4) Live POSITIVE offset (+3000ms delay) at 40:03.5 immediately queries 40:00.5 from rolling window!
        offsetState.setOffsetMs(3000L);
        renderer.render(baseUs + 3_500_000L, 0L);
        assertEquals(3, emittedHistory.size());
        assertEquals(Arrays.asList("A", "B", "C"), emittedHistory.get(2));

        // 5) Live NEGATIVE offset (-4000ms advance) at 40:02.0 immediately reads ahead to 40:06.0 ("Future")!
        offsetState.setOffsetMs(-4000L);
        renderer.render(baseUs + 2_000_000L, 0L);
        assertEquals(4, emittedHistory.size());
        assertEquals(Collections.singletonList("Future"), emittedHistory.get(3));
        assertFalse(renderer.isEnded()); // "Future" ends at query 40:08.0

        // 6) Reset offset to 0, advance past final cue end (40:08.5) -> clears output & reaches isEnded()
        offsetState.setOffsetMs(0L);
        renderer.render(baseUs + 8_500_000L, 0L);
        assertEquals(5, emittedHistory.size());
        assertTrue(emittedHistory.get(4).isEmpty());
        assertTrue(renderer.isEnded());

        // 7) Position reset (rewind) clears state and replays cleanly
        stream.rewind();
        renderer.resetPosition(baseUs, true);
        assertFalse(renderer.isEnded());
        renderer.render(baseUs + 100_000L, 0L);
        assertEquals(Collections.singletonList("A"), emittedHistory.get(emittedHistory.size() - 1));
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void offsetTextRendererReplaceModeEndsCleanlyAfterUnsetDurationFinalCue() throws Exception {
        Map<Integer, CuesWithTiming> encodedMap = new HashMap<>();
        encodedMap.put(1, new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("FinalTx3g").build()),
                10_000_000L, C.TIME_UNSET));

        FakeCueSampleStream stream = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(10_000_000L, 1),
                FakeCueSampleStream.eos()
        ));

        List<List<String>> emitted = new ArrayList<>();
        TextOutput output = cueGroup -> emitted.add(cueTexts(cueGroup.cues));

        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        output,
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState(),
                        (startTimeUs, bytes, offset, length) ->
                                encodedMap.get(ByteBuffer.wrap(bytes, offset, length).getInt()));

        Format tx3gCuesFormat = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE)
                .build();

        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{tx3gCuesFormat}, stream,
                0L, false, false, 0L, 0L, new MediaSource.MediaPeriodId("mp4"));
        renderer.setCurrentStreamFinal();
        renderer.start();
        emitted.clear();

        renderer.render(9_500_000L, 0L);
        assertFalse(renderer.isEnded());

        renderer.render(10_000_000L, 0L);
        assertEquals(Collections.singletonList("FinalTx3g"), emitted.get(emitted.size() - 1));
        assertTrue(renderer.isEnded());
    }

    @Test(timeout = 5000L)
    public void subtitleTextUtilToWebVttFixesMessyLateEpisodeSrtAndPreservesValidWebVttStructure() {
        String messySrt = "\uFEFF1\r\n"
                + "\u200F00:41:10,000 --> 00:41:12,000\u200E\r\n"
                + "السطر الأول في الدقيقة 41\r\n"
                // Missing blank line between cue 1 and cue 2 + invisible RTL char on cue index + colon-ms
                + "\u200F2\r\n"
                + "00:41:12:500 --> 00:41:15:250 X1:100 X2:600 Y1:400 Y2:480 align:start\r\n"
                + "الساعة 12:30.5 ورقم 42\r\n"
                // Missing blank line AND missing cue index + missing ms
                + "00:41:16 --> 00:41:18\r\n"
                + "بدون ميلي ثانية\r\n"
                + "\r\n"
                // 4-digit fractional ms + spaces around comma
                + "4\r\n"
                + "00:41:19 , 1234 -> 00:41:21 , 5678\r\n"
                + "أربع خانات\r\n"
                + "\r\n"
                // Inverted end timestamp (must sanitize instead of crashing or creating invalid cue)
                + "5\r\n"
                + "00:41:25,000 --> 00:41:23,000\r\n"
                + "توقيت معكوس\r\n"
                + "\r\n"
                // Missing zero end timestamp
                + "6\r\n"
                + "00:41:28,000 --> 00:00:00,000\r\n"
                + "نهاية صفرية\r\n";

        String vtt = SubtitleTextUtil.toWebVtt(messySrt, 0L);
        assertTrue(vtt.startsWith("WEBVTT\n\n"));
        // Dialogue text preserved untouched (no RTL tampering or number mangling)
        assertTrue(vtt.contains("السطر الأول في الدقيقة 41"));
        assertTrue(vtt.contains("الساعة 12:30.5 ورقم 42"));
        assertTrue(vtt.contains("بدون ميلي ثانية"));
        assertTrue(vtt.contains("أربع خانات"));
        assertTrue(vtt.contains("توقيت معكوس"));
        assertTrue(vtt.contains("نهاية صفرية"));
        // SRT X1/Y1 coordinate tags stripped while WebVTT align:start preserved
        assertFalse(vtt.contains("X1:100"));
        assertTrue(vtt.contains("00:41:12.500 --> 00:41:15.250 align:start"));
        // Colon-ms, missing-ms, 4-digit-ms, inverted & zero end times normalized
        assertTrue(vtt.contains("00:41:16.000 --> 00:41:18.000"));
        assertTrue(vtt.contains("00:41:19.123 --> 00:41:21.568"));
        assertTrue(vtt.contains("00:41:25.000 --> 00:41:26.000"));
        assertTrue(vtt.contains("00:41:28.000 --> 00:41:30.500"));

        // Verify strict WebVTT block separation: splitting on blank lines yields header + 6 separate cues
        String[] blocks = vtt.trim().split("\\n\\n+");
        assertEquals(7, blocks.length);
        assertEquals("WEBVTT", blocks[0]);

        String[] expectedHeaders = new String[]{
                "00:41:10.000 --> 00:41:12.000",
                "00:41:12.500 --> 00:41:15.250 align:start",
                "00:41:16.000 --> 00:41:18.000",
                "00:41:19.123 --> 00:41:21.568",
                "00:41:25.000 --> 00:41:26.000",
                "00:41:28.000 --> 00:41:30.500"
        };
        for (int i = 0; i < expectedHeaders.length; i++) {
            String[] cueLines = blocks[i + 1].split("\n");
            String timingLine = cueLines[0].contains("-->") ? cueLines[0] : cueLines[1];
            assertEquals("Cue " + (i + 1) + " timing header", expectedHeaders[i], timingLine);
            // Must not contain stray RTL/BOM control characters on timing or numeric index lines
            assertFalse(timingLine.contains("\u200F"));
            assertFalse(timingLine.contains("\u200E"));
            assertFalse(timingLine.contains("\uFEFF"));
        }

        // Idempotence: feeding existing WEBVTT back into toWebVtt does not duplicate headers or blank lines
        String idempotent = SubtitleTextUtil.toWebVtt(vtt, 0L);
        assertTrue(idempotent.startsWith("WEBVTT\n\n1\n00:41:10.000 --> 00:41:12.000"));
        assertEquals(7, idempotent.trim().split("\\n\\n+").length);

        // Negative shift on fully-expired early cue clamps safely to 0 without corrupting later cues
        String earlyAndLate = "1\n00:00:01,000 --> 00:00:02,000\nمقدمة\n\n2\n00:41:10,000 --> 00:41:12,000\nنهاية\n";
        String shifted = SubtitleTextUtil.toWebVtt(earlyAndLate, -5000L);
        assertTrue(shifted.contains("00:00:00.000 --> 00:00:00.000"));
        assertTrue(shifted.contains("00:41:05.000 --> 00:41:07.000"));
        assertTrue(shifted.contains("نهاية"));
    }

    @Test
    public void liveSubtitleTranslatorInFlightTrackerProtectsRepeatedCuesAndPreventsRaceClobber() {
        LiveSubtitleTranslator.InFlightTracker tracker = new LiveSubtitleTranslator.InFlightTracker();
        LiveSubtitleTranslator.Callback cb = mock(LiveSubtitleTranslator.Callback.class);
        Call callWhat = mock(Call.class);
        Call callRun = mock(Call.class);

        LiveSubtitleTranslator.InFlightEntry entryWhat = tracker.registerOrJoin("What?", 10L, cb);
        assertNotNull(entryWhat);
        entryWhat.activeCall = callWhat;

        LiveSubtitleTranslator.InFlightEntry entryRun = tracker.registerOrJoin("Run!", 11L, cb);
        assertNotNull(entryRun);
        entryRun.activeCall = callRun;

        // Cue gen=12 repeats "What?": joins existing in-flight entry and bumps maxGeneration to 12
        assertNull(tracker.registerOrJoin("What?", 12L, cb));
        assertEquals(12L, entryWhat.maxGeneration);

        // Pruning stale calls older than keepCutoff = 11 must NOT cancel "What?" or "Run!"
        List<Call> cancelled = tracker.pruneOlderThan(11L);
        assertTrue(cancelled.isEmpty());
        assertFalse(tracker.isStale(entryWhat, 12L));
        assertEquals(1, entryWhat.waiters.size());
        assertEquals(12L, entryWhat.waiters.get(0).generation);

        // Now gen=14 arrives for a different line; pruning < 13 cancels both old calls and evicts keys
        LiveSubtitleTranslator.InFlightEntry entryBye = tracker.registerOrJoin("Goodbye", 14L, cb);
        assertNotNull(entryBye);
        List<Call> cancelledLater = tracker.pruneOlderThan(13L);
        assertEquals(2, cancelledLater.size());
        assertTrue(cancelledLater.contains(callWhat));
        assertTrue(cancelledLater.contains(callRun));
        assertTrue(entryWhat.cancelled);

        // Gen=15 repeats "What?" after old entry was cancelled: starts fresh entry and old worker cannot clobber it
        LiveSubtitleTranslator.InFlightEntry freshWhat = tracker.registerOrJoin("What?", 15L, cb);
        assertNotNull(freshWhat);
        assertNotSame(entryWhat, freshWhat);
        tracker.discardIfCurrent("What?", entryWhat);
        assertSame(freshWhat, tracker.entries.get("What?"));
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void offsetTextRendererDrainsOutOfOrderLateEpisodeSamplesWithoutFreezing() throws Exception {
        long streamOffsetUs = 1_000_000_000_000L; // Real ExoPlayer INITIAL_RENDERER_POSITION_OFFSET_US
        long baseMediaUs = 40L * 60L * 1_000_000L; // 40:00
        long baseRendererUs = streamOffsetUs + baseMediaUs;

        Map<Integer, CuesWithTiming> encodedMap = new HashMap<>();
        // Out-of-order sign/layer muxed 20s ahead BEFORE current dialogue cues!
        encodedMap.put(1, new CuesWithTiming(Collections.singletonList(new Cue.Builder().setText("LaterSign").build()),
                baseRendererUs + 20_000_000L, 2_000_000L));
        encodedMap.put(2, new CuesWithTiming(Collections.singletonList(new Cue.Builder().setText("Line1").build()),
                baseRendererUs + 500_000L, 2_000_000L));
        encodedMap.put(3, new CuesWithTiming(Collections.singletonList(new Cue.Builder().setText("Line2").build()),
                baseRendererUs + 3_000_000L, 2_000_000L));

        FakeCueSampleStream stream = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(baseMediaUs + 20_000_000L, 1),
                FakeCueSampleStream.sample(baseMediaUs + 500_000L, 2),
                FakeCueSampleStream.sample(baseMediaUs + 3_000_000L, 3),
                FakeCueSampleStream.eos()
        ));

        List<List<String>> emitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> emitted.add(cueTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState(),
                        (startTimeUs, bytes, offset, length) -> {
                            int id = ByteBuffer.wrap(bytes, offset, length).getInt();
                            CuesWithTiming template = encodedMap.get(id);
                            return new CuesWithTiming(template.cues, startTimeUs, template.durationUs);
                        });

        Format fmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCodecs(MimeTypes.TEXT_SSA)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();

        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{fmt}, stream,
                baseRendererUs, false, false, baseRendererUs, streamOffsetUs, new MediaSource.MediaPeriodId("ep"));
        renderer.setCurrentStreamFinal();
        renderer.start();
        emitted.clear();

        // Must drain Line1 and Line2 immediately despite LaterSign (40:20) arriving first
        renderer.render(baseRendererUs + 1_000_000L, 0L);
        assertEquals(Collections.singletonList("Line1"), emitted.get(emitted.size() - 1));

        renderer.render(baseRendererUs + 3_500_000L, 0L);
        assertEquals(Collections.singletonList("Line2"), emitted.get(emitted.size() - 1));

        renderer.render(baseRendererUs + 20_500_000L, 0L);
        assertEquals(Collections.singletonList("LaterSign"), emitted.get(emitted.size() - 1));
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void offsetTextRendererAndResolverNeverEvictActiveCuesWhenFullEpisodeBuffered() throws Exception {
        // 1) Direct CueTimelineResolver test: 600 future cues + active cue at t=10s must NOT evict active cue when capped
        SubtitleOffsetRenderersFactory.CueTimelineResolver resolver =
                new SubtitleOffsetRenderersFactory.CueTimelineResolver(/* mergeMode= */ true);
        resolver.addCues(new CuesWithTiming(Collections.singletonList(new Cue.Builder().setText("OldFinished").build()),
                1_000_000L, 1_000_000L), 10_000_000L);
        resolver.addCues(new CuesWithTiming(Collections.singletonList(new Cue.Builder().setText("ActiveNow").build()),
                9_000_000L, 3_000_000L), 10_000_000L);
        for (int i = 0; i < 600; i++) {
            long start = 20_000_000L + i * 2_000_000L;
            resolver.addCues(new CuesWithTiming(Collections.singletonList(new Cue.Builder().setText("Future" + i).build()),
                    start, 1_500_000L), 10_000_000L);
        }
        resolver.pruneOldCues(0L, 10_000_000L, 100);
        assertEquals(Collections.singletonList("ActiveNow"), cueTexts(resolver.getCuesAtTimeUs(10_000_000L)));
        assertTrue(resolver.getCuesAtTimeUs(1_500_000L).isEmpty()); // finished cue evicted first

        // 2) Full 45-minute external SubtitleExtractor simulation: 1000 cues queued immediately from t=0 to 45:00
        long streamOffsetUs = 1_000_000_000_000L;
        List<FakeCueSampleStream.Item> items = new ArrayList<>(1001);
        for (int i = 0; i < 1000; i++) {
            long mediaStartUs = (5L + i * 2L) * 1_000_000L; // 00:05 .. 33:23
            items.add(FakeCueSampleStream.sample(mediaStartUs, i));
        }
        items.add(FakeCueSampleStream.eos());
        FakeCueSampleStream stream = new FakeCueSampleStream(items);

        List<List<String>> emitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.SubtitleOffsetState offsetState =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> emitted.add(cueTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        offsetState,
                        (startTimeUs, bytes, offset, length) -> {
                            int id = ByteBuffer.wrap(bytes, offset, length).getInt();
                            return new CuesWithTiming(
                                    Collections.singletonList(new Cue.Builder().setText("Cue#" + id).build()),
                                    startTimeUs, 1_500_000L);
                        });

        Format fmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCodecs(MimeTypes.TEXT_VTT)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();

        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{fmt}, stream,
                streamOffsetUs, false, false, streamOffsetUs, streamOffsetUs, new MediaSource.MediaPeriodId("vtt"));
        renderer.setCurrentStreamFinal();
        renderer.start();
        emitted.clear();

        // Drain all 1000 cues over ~20 ticks while playback stays near 00:05.5 — Cue#0 MUST remain active!
        for (int tick = 0; tick < 20; tick++) {
            renderer.render(streamOffsetUs + 5_500_000L + tick * 20_000L, 0L);
        }
        assertEquals(Collections.singletonList("Cue#0"), emitted.get(emitted.size() - 1));

        // Jump to minute 33 (Cue#990 at 5 + 990*2 = 1985s) at 2x speed + apply live -4s / +4s offset
        long latePosUs = streamOffsetUs + 1985_500_000L;
        renderer.render(latePosUs, 0L);
        assertEquals(Collections.singletonList("Cue#990"), emitted.get(emitted.size() - 1));

        offsetState.setOffsetMs(-4000L); // advance 4s -> queries 1989.5s -> Cue#992
        renderer.render(latePosUs, 0L);
        assertEquals(Collections.singletonList("Cue#992"), emitted.get(emitted.size() - 1));

        offsetState.setOffsetMs(4000L); // delay 4s -> queries 1981.5s -> Cue#988 (preserved in 15s retention!)
        renderer.render(latePosUs, 0L);
        assertEquals(Collections.singletonList("Cue#988"), emitted.get(emitted.size() - 1));
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void offsetTextRendererEndsAtPeriodDurationDespitePositiveOffsetOrTrailingCredits() throws Exception {
        long streamOffsetUs = 1_000_000_000_000L;
        long epDurationUs = 42L * 60L * 1_000_000L; // 42:00 episode
        Timeline vodTimeline = new SinglePeriodTimeline(
                epDurationUs, true, false, false, null, MediaItem.EMPTY);
        Object periodUid = vodTimeline.getUidOfPeriod(0);

        // Case A: +10s positive offset when last cue is 41:56..41:59 must NOT hang past 42:00
        FakeCueSampleStream streamA = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(epDurationUs - 4_000_000L, 1),
                FakeCueSampleStream.eos()
        ));
        List<List<String>> emittedA = new ArrayList<>();
        SubtitleOffsetRenderersFactory.SubtitleOffsetState offsetStateA =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        offsetStateA.setOffsetMs(10_000L);
        SubtitleOffsetRenderersFactory.OffsetTextRenderer rendererA =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> emittedA.add(cueTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        offsetStateA,
                        (startTimeUs, bytes, offset, length) -> new CuesWithTiming(
                                Collections.singletonList(new Cue.Builder().setText("LastLine").build()),
                                startTimeUs, 3_000_000L));
        Format fmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();
        rendererA.init(0, PlayerId.UNSET, Clock.DEFAULT);
        rendererA.setTimeline(vodTimeline);
        rendererA.enable(RendererConfiguration.DEFAULT, new Format[]{fmt}, streamA,
                streamOffsetUs + epDurationUs - 15_000_000L, false, false,
                streamOffsetUs + epDurationUs - 15_000_000L, streamOffsetUs,
                new MediaSource.MediaPeriodId(periodUid));
        rendererA.setCurrentStreamFinal();
        rendererA.start();

        rendererA.render(streamOffsetUs + epDurationUs - 1_000_000L, 0L);
        assertFalse(rendererA.isEnded());
        rendererA.render(streamOffsetUs + epDurationUs, 0L);
        assertTrue("Renderer must end cleanly at period duration even with +10s offset", rendererA.isEnded());

        // Case B: Trailing OpenSubtitles translator credit cue at 43:30..43:40 on a 42:00 video must NOT hang 100s
        FakeCueSampleStream streamB = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(epDurationUs + 90_000_000L, 2),
                FakeCueSampleStream.eos()
        ));
        SubtitleOffsetRenderersFactory.OffsetTextRenderer rendererB =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> {},
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState(),
                        (startTimeUs, bytes, offset, length) -> new CuesWithTiming(
                                Collections.singletonList(new Cue.Builder().setText("ترجمة فلان").build()),
                                startTimeUs, 10_000_000L));
        rendererB.init(0, PlayerId.UNSET, Clock.DEFAULT);
        rendererB.setTimeline(vodTimeline);
        rendererB.enable(RendererConfiguration.DEFAULT, new Format[]{fmt}, streamB,
                streamOffsetUs, false, false, streamOffsetUs, streamOffsetUs,
                new MediaSource.MediaPeriodId(periodUid));
        rendererB.setCurrentStreamFinal();
        rendererB.start();

        rendererB.render(streamOffsetUs + epDurationUs - 500_000L, 0L);
        assertFalse(rendererB.isEnded());
        rendererB.render(streamOffsetUs + epDurationUs, 0L);
        assertTrue("Renderer must end cleanly at period duration despite trailing credit cue at 43:30", rendererB.isEnded());
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void offsetTextRendererDoesNotCutOffLiveOrDynamicStreamsAtSlidingWindowDuration() throws Exception {
        long streamOffsetUs = 1_000_000_000_000L;
        long slidingWindowUs = 30_000_000L; // 30s live HLS sliding window

        // 1) Dynamic timeline window (isDynamic = true, liveConfiguration = null)
        Timeline dynamicTimeline = new SinglePeriodTimeline(
                slidingWindowUs, false, /* isDynamic= */ true, /* useLiveConfiguration= */ false,
                null, MediaItem.EMPTY);
        Timeline.Window dynamicWindow = new Timeline.Window();
        dynamicTimeline.getWindow(0, dynamicWindow);
        assertTrue(dynamicWindow.isDynamic);
        assertFalse(dynamicWindow.isLive());

        FakeCueSampleStream dynamicStream = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(25_000_000L, 1),
                FakeCueSampleStream.sample(35_000_000L, 2),
                FakeCueSampleStream.sample(45_000_000L, 3),
                FakeCueSampleStream.eos()
        ));
        List<List<String>> dynamicEmitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer dynamicRenderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> dynamicEmitted.add(cueTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState(),
                        (startTimeUs, bytes, offset, length) -> {
                            int id = ByteBuffer.wrap(bytes, offset, length).getInt();
                            return new CuesWithTiming(
                                    Collections.singletonList(new Cue.Builder().setText("LiveDyn#" + id).build()),
                                    startTimeUs, 4_000_000L);
                        });
        Format cuesFormat = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();
        dynamicRenderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        dynamicRenderer.setTimeline(dynamicTimeline);
        dynamicRenderer.enable(RendererConfiguration.DEFAULT, new Format[]{cuesFormat}, dynamicStream,
                streamOffsetUs, false, false, streamOffsetUs, streamOffsetUs,
                new MediaSource.MediaPeriodId(dynamicTimeline.getUidOfPeriod(0)));
        dynamicRenderer.setCurrentStreamFinal();
        dynamicRenderer.start();
        dynamicEmitted.clear();

        // Playback well past the 30s sliding window duration (36s and 46s) MUST still render cues and NOT end!
        dynamicRenderer.render(streamOffsetUs + 36_000_000L, 0L);
        assertFalse("Dynamic live window must not cut off subtitles at sliding window duration", dynamicRenderer.isEnded());
        assertEquals(Collections.singletonList("LiveDyn#2"), dynamicEmitted.get(dynamicEmitted.size() - 1));

        dynamicRenderer.render(streamOffsetUs + 46_000_000L, 0L);
        assertFalse(dynamicRenderer.isEnded());
        assertEquals(Collections.singletonList("LiveDyn#3"), dynamicEmitted.get(dynamicEmitted.size() - 1));

        // 2) Live-configured timeline window (isDynamic = false, isLive() = true)
        Timeline liveConfigTimeline = new SinglePeriodTimeline(
                slidingWindowUs, false, /* isDynamic= */ false, /* useLiveConfiguration= */ true,
                null, MediaItem.EMPTY);
        Timeline.Window liveConfigWindow = new Timeline.Window();
        liveConfigTimeline.getWindow(0, liveConfigWindow);
        assertFalse(liveConfigWindow.isDynamic);
        assertTrue(liveConfigWindow.isLive());

        FakeCueSampleStream liveConfigStream = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(35_000_000L, 10),
                FakeCueSampleStream.eos()
        ));
        List<List<String>> liveConfigEmitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer liveConfigRenderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> liveConfigEmitted.add(cueTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState(),
                        (startTimeUs, bytes, offset, length) -> new CuesWithTiming(
                                Collections.singletonList(new Cue.Builder().setText("LiveCfg#10").build()),
                                startTimeUs, 5_000_000L));
        liveConfigRenderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        liveConfigRenderer.setTimeline(liveConfigTimeline);
        liveConfigRenderer.enable(RendererConfiguration.DEFAULT, new Format[]{cuesFormat}, liveConfigStream,
                streamOffsetUs, false, false, streamOffsetUs, streamOffsetUs,
                new MediaSource.MediaPeriodId(liveConfigTimeline.getUidOfPeriod(0)));
        liveConfigRenderer.setCurrentStreamFinal();
        liveConfigRenderer.start();
        liveConfigEmitted.clear();

        liveConfigRenderer.render(streamOffsetUs + 36_000_000L, 0L);
        assertFalse("Live-configured window must not cut off subtitles at sliding window duration", liveConfigRenderer.isEnded());
        assertEquals(Collections.singletonList("LiveCfg#10"), liveConfigEmitted.get(liveConfigEmitted.size() - 1));
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void offsetTextRendererDoesNotCutOffEstimatedDurationVodWhileSamplesStillArrive() throws Exception {
        long streamOffsetUs = 1_000_000_000_000L;
        long estimatedDurationUs = 40L * 60L * 1_000_000L; // Underestimated CBR/header duration: 40:00
        Timeline vodTimeline = new SinglePeriodTimeline(
                estimatedDurationUs, true, false, false, null, MediaItem.EMPTY);
        Timeline.Window vodWindow = new Timeline.Window();
        vodTimeline.getWindow(0, vodWindow);
        assertFalse(vodWindow.isDynamic);
        assertFalse(vodWindow.isLive());

        // Stream actively delivers samples past 40:00 WITHOUT EOS yet (inputStreamEnded == false)
        FakeCueSampleStream stream = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(estimatedDurationUs - 2_000_000L, 1),
                FakeCueSampleStream.sample(estimatedDurationUs + 5_000_000L, 2)
        ));
        List<List<String>> emitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> emitted.add(cueTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState(),
                        (startTimeUs, bytes, offset, length) -> {
                            int id = ByteBuffer.wrap(bytes, offset, length).getInt();
                            return new CuesWithTiming(
                                    Collections.singletonList(new Cue.Builder().setText("VodCue#" + id).build()),
                                    startTimeUs, 3_000_000L);
                        });
        Format cuesFormat = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();

        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.setTimeline(vodTimeline);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{cuesFormat}, stream,
                streamOffsetUs + estimatedDurationUs - 10_000_000L, false, false,
                streamOffsetUs + estimatedDurationUs - 10_000_000L, streamOffsetUs,
                new MediaSource.MediaPeriodId(vodTimeline.getUidOfPeriod(0)));
        renderer.setCurrentStreamFinal();
        renderer.start();
        emitted.clear();

        // 1) Before estimated duration
        renderer.render(streamOffsetUs + estimatedDurationUs - 1_000_000L, 0L);
        assertFalse(renderer.isEnded());
        assertEquals(Collections.singletonList("VodCue#1"), emitted.get(emitted.size() - 1));

        // 2) Past estimated duration (40:06) while inputStreamEnded == false: MUST keep rendering!
        renderer.render(streamOffsetUs + estimatedDurationUs + 6_000_000L, 0L);
        assertFalse("Underestimated CBR VOD must not cut off while samples still arrive", renderer.isEnded());
        assertEquals(Collections.singletonList("VodCue#2"), emitted.get(emitted.size() - 1));

        // 3) Another late sample arrives at 42:00 (still no EOS)
        stream.append(FakeCueSampleStream.sample(estimatedDurationUs + 120_000_000L, 3));
        renderer.render(streamOffsetUs + estimatedDurationUs + 121_000_000L, 0L);
        assertFalse(renderer.isEnded());
        assertEquals(Collections.singletonList("VodCue#3"), emitted.get(emitted.size() - 1));

        // 4) Once stream finally signals EOS (with a trailing credit cue beyond actual end), renderer clears output and ends cleanly!
        stream.append(FakeCueSampleStream.sample(estimatedDurationUs + 240_000_000L, 4));
        stream.append(FakeCueSampleStream.eos());
        renderer.render(streamOffsetUs + estimatedDurationUs + 121_500_000L, 0L);
        assertTrue("Renderer must end cleanly once inputStreamEnded is true past period duration", renderer.isEnded());
        assertTrue("Active caption must be cleared upon final cutoff", emitted.get(emitted.size() - 1).isEmpty());
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void offsetTextRendererEndsCleanlyUnderRealExoPlayerStreamFinalSequencingAndDirectEofRender() throws Exception {
        long streamOffsetUs = 1_000_000_000_000L;
        long epDurationUs = 42L * 60L * 1_000_000L;
        Timeline vodTimeline = new SinglePeriodTimeline(
                epDurationUs, true, false, false, null, MediaItem.EMPTY);
        Format cuesFormat = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();

        // 1) Real ExoPlayer sequence: readSource sees EOS BEFORE setCurrentStreamFinal() is called
        //    (hasReadStreamToEnd() == true, inputStreamEnded == false), then setCurrentStreamFinal() is called at EOF.
        FakeCueSampleStream stream1 = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(epDurationUs - 12_000_000L, 1),
                FakeCueSampleStream.eos()
        ));
        List<List<String>> emitted1 = new ArrayList<>();
        SubtitleOffsetRenderersFactory.SubtitleOffsetState offsetState1 =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        offsetState1.setOffsetMs(10_000L); // +10s delay keeps cue active through 42:00..42:02
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer1 =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> emitted1.add(cueTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        offsetState1,
                        (startTimeUs, bytes, offset, length) -> new CuesWithTiming(
                                Collections.singletonList(new Cue.Builder().setText("DelayedLast").build()),
                                startTimeUs, 4_000_000L));
        renderer1.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer1.setTimeline(vodTimeline);
        renderer1.enable(RendererConfiguration.DEFAULT, new Format[]{cuesFormat}, stream1,
                streamOffsetUs + epDurationUs - 15_000_000L, false, false,
                streamOffsetUs + epDurationUs - 15_000_000L, streamOffsetUs,
                new MediaSource.MediaPeriodId(vodTimeline.getUidOfPeriod(0)));
        // Deliberately do NOT call setCurrentStreamFinal() yet — matches ExoPlayerImplInternal!
        renderer1.start();
        emitted1.clear();

        renderer1.render(streamOffsetUs + epDurationUs - 1_000_000L, 0L);
        assertTrue("BaseRenderer must report hasReadStreamToEnd() after seeing EOS", renderer1.hasReadStreamToEnd());
        assertFalse(renderer1.isEnded());
        assertEquals(Collections.singletonList("DelayedLast"), emitted1.get(emitted1.size() - 1));

        // Now ExoPlayerImplInternal sees hasReadStreamToEnd() and calls setCurrentStreamFinal()
        renderer1.setCurrentStreamFinal();
        renderer1.render(streamOffsetUs + epDurationUs, 0L);
        assertTrue("Renderer must end immediately at EOF once stream is marked final", renderer1.isEnded());
        assertTrue("Delayed caption must be cleared upon EOF cutoff", emitted1.get(emitted1.size() - 1).isEmpty());

        // 2) Direct seek to EOF: very first render() is already at epDurationUs with +10s offset
        FakeCueSampleStream stream2 = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(epDurationUs - 12_000_000L, 2),
                FakeCueSampleStream.eos()
        ));
        List<List<String>> emitted2 = new ArrayList<>();
        SubtitleOffsetRenderersFactory.SubtitleOffsetState offsetState2 =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        offsetState2.setOffsetMs(10_000L);
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer2 =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> emitted2.add(cueTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        offsetState2,
                        (startTimeUs, bytes, offset, length) -> new CuesWithTiming(
                                Collections.singletonList(new Cue.Builder().setText("NoFlash").build()),
                                startTimeUs, 4_000_000L));
        renderer2.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer2.setTimeline(vodTimeline);
        renderer2.enable(RendererConfiguration.DEFAULT, new Format[]{cuesFormat}, stream2,
                streamOffsetUs + epDurationUs, false, false,
                streamOffsetUs + epDurationUs, streamOffsetUs,
                new MediaSource.MediaPeriodId(vodTimeline.getUidOfPeriod(0)));
        renderer2.setCurrentStreamFinal();
        renderer2.start();
        emitted2.clear();

        renderer2.render(streamOffsetUs + epDurationUs, 0L);
        assertTrue("Direct render at EOF must end on the same tick after draining EOS", renderer2.isEnded());
        assertTrue("Direct render at EOF must not flash stale delayed caption", emitted2.isEmpty());
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void offsetTextRendererLegacyPathClearsStaleCaptionAtPeriodEndAndProtectsLiveStreams() throws Exception {
        long streamOffsetUs = 1_000_000_000_000L;
        long epDurationUs = 42L * 60L * 1_000_000L;
        Timeline vodTimeline = new SinglePeriodTimeline(
                epDurationUs, true, false, false, null, MediaItem.EMPTY);

        Subtitle legacySub = new Subtitle() {
            private final long[] events = new long[]{
                    streamOffsetUs + epDurationUs - 2_000_000L,
                    streamOffsetUs + epDurationUs + 8_000_000L
            };

            @Override
            public int getNextEventTimeIndex(long timeUs) {
                if (timeUs < events[0]) return 0;
                if (timeUs < events[1]) return 1;
                return C.INDEX_UNSET;
            }

            @Override
            public int getEventTimeCount() {
                return events.length;
            }

            @Override
            public long getEventTime(int index) {
                return events[index];
            }

            @Override
            public List<Cue> getCues(long timeUs) {
                if (timeUs >= events[0] && timeUs < events[1]) {
                    return Collections.singletonList(new Cue.Builder().setText("LegacyCEA").build());
                }
                return Collections.emptyList();
            }
        };

        AtomicBoolean bufferReleased = new AtomicBoolean(false);
        SubtitleOutputBuffer outBuf = new SubtitleOutputBuffer() {
            @Override
            public void release() {
                bufferReleased.set(true);
            }
        };
        outBuf.setContent(streamOffsetUs + epDurationUs - 2_000_000L, legacySub, 0L);

        SubtitleInputBuffer inBuf = new SubtitleInputBuffer();
        SubtitleDecoder mockDecoder = mock(SubtitleDecoder.class);
        when(mockDecoder.dequeueOutputBuffer()).thenReturn(outBuf, (SubtitleOutputBuffer) null);
        when(mockDecoder.dequeueInputBuffer()).thenReturn(inBuf, (SubtitleInputBuffer) null);

        SubtitleDecoderFactory mockFactory = mock(SubtitleDecoderFactory.class);
        Format ceaFormat = new Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_CEA608).build();
        when(mockFactory.supportsFormat(ceaFormat)).thenReturn(true);
        when(mockFactory.createDecoder(ceaFormat)).thenReturn(mockDecoder);

        FakeCueSampleStream stream = new FakeCueSampleStream(Collections.singletonList(
                FakeCueSampleStream.eos()
        ));

        List<List<String>> emitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> emitted.add(cueTexts(cueGroup.cues)),
                        null,
                        mockFactory,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState());

        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.setTimeline(vodTimeline);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{ceaFormat}, stream,
                streamOffsetUs + epDurationUs - 5_000_000L, false, false,
                streamOffsetUs + epDurationUs - 5_000_000L, streamOffsetUs,
                new MediaSource.MediaPeriodId(vodTimeline.getUidOfPeriod(0)));
        renderer.setCurrentStreamFinal();
        renderer.start();
        emitted.clear();

        // 1) At 41:59 legacy caption is displayed and input stream reaches EOS
        renderer.render(streamOffsetUs + epDurationUs - 1_000_000L, 0L);
        assertFalse(renderer.isEnded());
        assertEquals(Collections.singletonList("LegacyCEA"), emitted.get(emitted.size() - 1));

        // 2) At 42:00 period end, legacy branch must BOTH release buffers AND clear stale caption!
        renderer.render(streamOffsetUs + epDurationUs, 0L);
        assertTrue(renderer.isEnded());
        assertTrue("Legacy subtitle buffer must be released at period end", bufferReleased.get());
        assertTrue("Stale legacy caption must be cleared at period end", emitted.get(emitted.size() - 1).isEmpty());

        // 3) On a live/dynamic IPTV stream with finite 30s sliding window, legacy CEA-608 must NOT cut off at 30s
        long liveWindowUs = 30_000_000L;
        Timeline liveTimeline = new SinglePeriodTimeline(
                liveWindowUs, false, /* isDynamic= */ true, /* useLiveConfiguration= */ true,
                null, MediaItem.EMPTY);
        Subtitle liveLegacySub = new Subtitle() {
            private final long[] events = new long[]{
                    streamOffsetUs + 28_000_000L,
                    streamOffsetUs + 45_000_000L
            };

            @Override
            public int getNextEventTimeIndex(long timeUs) {
                if (timeUs < events[0]) return 0;
                if (timeUs < events[1]) return 1;
                return C.INDEX_UNSET;
            }

            @Override
            public int getEventTimeCount() {
                return events.length;
            }

            @Override
            public long getEventTime(int index) {
                return events[index];
            }

            @Override
            public List<Cue> getCues(long timeUs) {
                if (timeUs >= events[0] && timeUs < events[1]) {
                    return Collections.singletonList(new Cue.Builder().setText("LiveCEA").build());
                }
                return Collections.emptyList();
            }
        };
        AtomicBoolean liveBufReleased = new AtomicBoolean(false);
        SubtitleOutputBuffer liveOutBuf = new SubtitleOutputBuffer() {
            @Override
            public void release() {
                liveBufReleased.set(true);
            }
        };
        liveOutBuf.setContent(streamOffsetUs + 28_000_000L, liveLegacySub, 0L);
        SubtitleDecoder liveMockDecoder = mock(SubtitleDecoder.class);
        when(liveMockDecoder.dequeueOutputBuffer()).thenReturn(liveOutBuf, (SubtitleOutputBuffer) null);
        when(liveMockDecoder.dequeueInputBuffer()).thenReturn(new SubtitleInputBuffer(), (SubtitleInputBuffer) null);
        SubtitleDecoderFactory liveMockFactory = mock(SubtitleDecoderFactory.class);
        when(liveMockFactory.supportsFormat(ceaFormat)).thenReturn(true);
        when(liveMockFactory.createDecoder(ceaFormat)).thenReturn(liveMockDecoder);

        FakeCueSampleStream liveStream = new FakeCueSampleStream(Collections.singletonList(
                FakeCueSampleStream.eos()
        ));
        List<List<String>> liveEmitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer liveRenderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> liveEmitted.add(cueTexts(cueGroup.cues)),
                        null,
                        liveMockFactory,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState());
        liveRenderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        liveRenderer.setTimeline(liveTimeline);
        liveRenderer.enable(RendererConfiguration.DEFAULT, new Format[]{ceaFormat}, liveStream,
                streamOffsetUs + 25_000_000L, false, false,
                streamOffsetUs + 25_000_000L, streamOffsetUs,
                new MediaSource.MediaPeriodId(liveTimeline.getUidOfPeriod(0)));
        liveRenderer.setCurrentStreamFinal();
        liveRenderer.start();
        liveEmitted.clear();

        liveRenderer.render(streamOffsetUs + 35_000_000L, 0L);
        assertFalse("Live legacy CEA-608 stream must not end at sliding window duration", liveRenderer.isEnded());
        assertFalse(liveBufReleased.get());
        assertEquals(Collections.singletonList("LiveCEA"), liveEmitted.get(liveEmitted.size() - 1));
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void offsetTextRendererHandlesMidStreamFormatModeSwitchSafely() throws Exception {
        Format mergeFmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();
        Format replaceFmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE)
                .build();

        FakeCueSampleStream stream = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.format(replaceFmt),
                FakeCueSampleStream.sample(5_000_000L, 1),
                FakeCueSampleStream.sample(8_000_000L, 2),
                FakeCueSampleStream.eos()
        ));

        List<List<String>> emitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> emitted.add(cueTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState(),
                        (startTimeUs, bytes, offset, length) -> {
                            int id = ByteBuffer.wrap(bytes, offset, length).getInt();
                            if (id == 1) {
                                return new CuesWithTiming(
                                        Collections.singletonList(new Cue.Builder().setText("OpenTx3g").build()),
                                        startTimeUs, C.TIME_UNSET);
                            }
                            return new CuesWithTiming(Collections.emptyList(), startTimeUs, C.TIME_UNSET);
                        });

        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{mergeFmt}, stream,
                0L, false, false, 0L, 0L, new MediaSource.MediaPeriodId("switch"));
        renderer.setCurrentStreamFinal();
        renderer.start();
        emitted.clear();

        renderer.render(6_000_000L, 0L);
        assertEquals(Collections.singletonList("OpenTx3g"), emitted.get(emitted.size() - 1));
        renderer.render(8_500_000L, 0L);
        assertTrue(emitted.get(emitted.size() - 1).isEmpty());
        assertTrue(renderer.isEnded());
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void offsetTextRendererPreservesBufferedCuesAcrossGaplessMultiPeriodTransition() throws Exception {
        long baseOffsetUs = 1_000_000_000_000L;
        long p0DurUs = 600_000_000L; // 10:00
        long p1DurUs = 600_000_000L; // 10:00
        long p1OffsetUs = baseOffsetUs + p0DurUs;

        Timeline twoPeriodTimeline = new Timeline() {
            @Override
            public int getWindowCount() {
                return 1;
            }

            @Override
            public Window getWindow(int windowIndex, Window window, long defaultPositionProjectionUs) {
                window.set(Window.SINGLE_WINDOW_UID, MediaItem.EMPTY, null,
                        C.TIME_UNSET, C.TIME_UNSET, C.TIME_UNSET,
                        /* isSeekable= */ true, /* isDynamic= */ false, /* liveConfiguration= */ null,
                        0L, p0DurUs + p1DurUs, 0, 1, 0L);
                return window;
            }

            @Override
            public int getPeriodCount() {
                return 2;
            }

            @Override
            public Period getPeriod(int periodIndex, Period period, boolean setIds) {
                if (periodIndex == 0) {
                    return period.set("p0", "p0", 0, p0DurUs, 0L);
                }
                return period.set("p1", "p1", 0, p1DurUs, p0DurUs);
            }

            @Override
            public int getIndexOfPeriod(Object uid) {
                if ("p0".equals(uid)) return 0;
                if ("p1".equals(uid)) return 1;
                return C.INDEX_UNSET;
            }

            @Override
            public Object getUidOfPeriod(int periodIndex) {
                return periodIndex == 0 ? "p0" : "p1";
            }
        };

        // 1) MERGE mode gapless transition: Period 0 reads EOS at 585s (15s before Period 1 starts at 600s)
        Format mergeFmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();
        FakeCueSampleStream p0Stream = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(584_000_000L, 1), // 584..588s
                FakeCueSampleStream.sample(590_000_000L, 2), // 590..595s
                FakeCueSampleStream.sample(596_000_000L, 3), // 596..599s
                FakeCueSampleStream.eos()
        ));
        FakeCueSampleStream p1Stream = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(1_000_000L, 4), // Period 1: 601..605s
                FakeCueSampleStream.eos()
        ));

        List<List<String>> emitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> emitted.add(cueTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState(),
                        (startTimeUs, bytes, offset, length) -> {
                            int id = ByteBuffer.wrap(bytes, offset, length).getInt();
                            return new CuesWithTiming(
                                    Collections.singletonList(new Cue.Builder().setText("Cue#" + id).build()),
                                    startTimeUs, 4_000_000L);
                        });
        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.setTimeline(twoPeriodTimeline);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{mergeFmt}, p0Stream,
                baseOffsetUs + 580_000_000L, false, false,
                baseOffsetUs + 580_000_000L, baseOffsetUs, new MediaSource.MediaPeriodId("p0"));
        renderer.start();
        emitted.clear();

        // At 585s: drains all of Period 0 and hits EOS (hasReadStreamToEnd == true, streamIsFinal == false)
        renderer.render(baseOffsetUs + 585_000_000L, 0L);
        assertTrue(renderer.hasReadStreamToEnd());
        assertEquals(Collections.singletonList("Cue#1"), emitted.get(emitted.size() - 1));

        // ExoPlayerImplInternal advances readingPeriod to Period 1 while playback is STILL at 585s!
        renderer.replaceStream(new Format[]{mergeFmt}, p1Stream,
                p1OffsetUs, p1OffsetUs, new MediaSource.MediaPeriodId("p1"));

        // Playback continues at 585.5s, 592s, 597s — ALL remaining Period 0 cues MUST still render!
        int emissionsBefore = emitted.size();
        renderer.render(baseOffsetUs + 585_500_000L, 0L);
        assertEquals("Active Period 0 cue must not be blanked on gapless replaceStream",
                emissionsBefore, emitted.size());

        renderer.render(baseOffsetUs + 592_000_000L, 0L);
        assertEquals(Collections.singletonList("Cue#2"), emitted.get(emitted.size() - 1));

        renderer.render(baseOffsetUs + 597_000_000L, 0L);
        assertEquals(Collections.singletonList("Cue#3"), emitted.get(emitted.size() - 1));

        // Period 1 cue renders seamlessly at 602s, and final period ends cleanly at 1200s
        renderer.setCurrentStreamFinal();
        renderer.render(p1OffsetUs + 2_000_000L, 0L);
        assertEquals(Collections.singletonList("Cue#4"), emitted.get(emitted.size() - 1));
        assertFalse(renderer.isEnded());

        renderer.render(p1OffsetUs + p1DurUs, 0L);
        assertTrue(renderer.isEnded());

        // 2) REPLACE mode gapless transition: open-ended Period 0 cue MUST stay until 600s and clear at 600s
        Format replaceFmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE)
                .build();
        FakeCueSampleStream repP0 = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(596_000_000L, 10), // Open-ended TX3G cue
                FakeCueSampleStream.eos()
        ));
        FakeCueSampleStream repP1 = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(5_000_000L, 11), // Starts at 605s
                FakeCueSampleStream.eos()
        ));
        List<List<String>> repEmitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer repRenderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> repEmitted.add(cueTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState(),
                        (startTimeUs, bytes, offset, length) -> {
                            int id = ByteBuffer.wrap(bytes, offset, length).getInt();
                            return new CuesWithTiming(
                                    Collections.singletonList(new Cue.Builder().setText("Rep#" + id).build()),
                                    startTimeUs, C.TIME_UNSET);
                        });
        repRenderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        repRenderer.setTimeline(twoPeriodTimeline);
        repRenderer.enable(RendererConfiguration.DEFAULT, new Format[]{replaceFmt}, repP0,
                baseOffsetUs + 595_000_000L, false, false,
                baseOffsetUs + 595_000_000L, baseOffsetUs, new MediaSource.MediaPeriodId("p0"));
        repRenderer.start();
        repEmitted.clear();

        repRenderer.render(baseOffsetUs + 597_000_000L, 0L);
        assertEquals(Collections.singletonList("Rep#10"), repEmitted.get(repEmitted.size() - 1));
        repRenderer.replaceStream(new Format[]{replaceFmt}, repP1,
                p1OffsetUs, p1OffsetUs, new MediaSource.MediaPeriodId("p1"));

        repRenderer.render(baseOffsetUs + 598_000_000L, 0L);
        assertEquals(Collections.singletonList("Rep#10"), repEmitted.get(repEmitted.size() - 1));
        // At 600s boundary, Period 0 open-ended cue must clear instead of bleeding into Period 1
        repRenderer.render(p1OffsetUs + 1_000_000L, 0L);
        assertTrue("Open-ended REPLACE cue from Period 0 must clear at Period 1 start boundary",
                repEmitted.get(repEmitted.size() - 1).isEmpty());
        repRenderer.render(p1OffsetUs + 6_000_000L, 0L);
        assertEquals(Collections.singletonList("Rep#11"), repEmitted.get(repEmitted.size() - 1));
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void offsetTextRendererClearsOpenEndedCaptionAtPeriodEndEvenIfOutputStreamAlreadyEnded() throws Exception {
        long streamOffsetUs = 1_000_000_000_000L;
        long epDurationUs = 42L * 60L * 1_000_000L;
        Timeline vodTimeline = new SinglePeriodTimeline(
                epDurationUs, true, false, false, null, MediaItem.EMPTY);

        // 1) Modern REPLACE mode (TX3G/PGS/DVB): open-ended final cue sets outputStreamEnded=true at 41:57,
        //    then playback reaches 42:00 period end -> stale caption MUST be cleared!
        Format replaceFmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE)
                .build();
        FakeCueSampleStream tx3gStream = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(epDurationUs - 4_000_000L, 1),
                FakeCueSampleStream.eos()
        ));
        List<List<String>> tx3gEmitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer tx3gRenderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> tx3gEmitted.add(cueTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState(),
                        (startTimeUs, bytes, offset, length) -> new CuesWithTiming(
                                Collections.singletonList(new Cue.Builder().setText("OpenEndTx3g").build()),
                                startTimeUs, C.TIME_UNSET));
        tx3gRenderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        tx3gRenderer.setTimeline(vodTimeline);
        tx3gRenderer.enable(RendererConfiguration.DEFAULT, new Format[]{replaceFmt}, tx3gStream,
                streamOffsetUs + epDurationUs - 5_000_000L, false, false,
                streamOffsetUs + epDurationUs - 5_000_000L, streamOffsetUs,
                new MediaSource.MediaPeriodId(vodTimeline.getUidOfPeriod(0)));
        tx3gRenderer.setCurrentStreamFinal();
        tx3gRenderer.start();
        tx3gEmitted.clear();

        tx3gRenderer.render(streamOffsetUs + epDurationUs - 3_000_000L, 0L);
        assertEquals(Collections.singletonList("OpenEndTx3g"), tx3gEmitted.get(tx3gEmitted.size() - 1));
        assertTrue(tx3gRenderer.isEnded());

        tx3gRenderer.render(streamOffsetUs + epDurationUs, 0L);
        assertTrue("Open-ended REPLACE caption must be cleared at VOD period end even when outputStreamEnded was already true",
                tx3gEmitted.get(tx3gEmitted.size() - 1).isEmpty());

        // 2) Legacy CEA-608 path: EOS output buffer sets outputStreamEnded=true at 41:59 while caption is still on screen,
        //    then playback reaches 42:00 period end -> stale caption MUST be cleared!
        Subtitle openCeaSub = new Subtitle() {
            private final long eventTime = streamOffsetUs + epDurationUs - 2_000_000L;

            @Override
            public int getNextEventTimeIndex(long timeUs) {
                return timeUs < eventTime ? 0 : C.INDEX_UNSET;
            }

            @Override
            public int getEventTimeCount() {
                return 1;
            }

            @Override
            public long getEventTime(int index) {
                return eventTime;
            }

            @Override
            public List<Cue> getCues(long timeUs) {
                return timeUs >= eventTime
                        ? Collections.singletonList(new Cue.Builder().setText("OpenEndCea").build())
                        : Collections.emptyList();
            }
        };
        SubtitleOutputBuffer captionBuf = new SubtitleOutputBuffer() {
            @Override
            public void release() {
            }
        };
        captionBuf.setContent(streamOffsetUs + epDurationUs - 2_000_000L, openCeaSub, 0L);
        SubtitleOutputBuffer eosBuf = new SubtitleOutputBuffer() {
            @Override
            public void release() {
            }
        };
        eosBuf.setFlags(C.BUFFER_FLAG_END_OF_STREAM);

        SubtitleDecoder mockDecoder = mock(SubtitleDecoder.class);
        when(mockDecoder.dequeueOutputBuffer()).thenReturn(captionBuf, eosBuf, (SubtitleOutputBuffer) null);
        when(mockDecoder.dequeueInputBuffer()).thenReturn(new SubtitleInputBuffer(), (SubtitleInputBuffer) null);

        Format ceaFmt = new Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_CEA608).build();
        SubtitleDecoderFactory mockFactory = mock(SubtitleDecoderFactory.class);
        when(mockFactory.supportsFormat(ceaFmt)).thenReturn(true);
        when(mockFactory.createDecoder(ceaFmt)).thenReturn(mockDecoder);

        FakeCueSampleStream ceaStream = new FakeCueSampleStream(Collections.singletonList(FakeCueSampleStream.eos()));
        List<List<String>> ceaEmitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer ceaRenderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> ceaEmitted.add(cueTexts(cueGroup.cues)),
                        null,
                        mockFactory,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState());
        ceaRenderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        ceaRenderer.setTimeline(vodTimeline);
        ceaRenderer.enable(RendererConfiguration.DEFAULT, new Format[]{ceaFmt}, ceaStream,
                streamOffsetUs + epDurationUs - 3_000_000L, false, false,
                streamOffsetUs + epDurationUs - 3_000_000L, streamOffsetUs,
                new MediaSource.MediaPeriodId(vodTimeline.getUidOfPeriod(0)));
        ceaRenderer.setCurrentStreamFinal();
        ceaRenderer.start();
        ceaEmitted.clear();

        ceaRenderer.render(streamOffsetUs + epDurationUs - 1_500_000L, 0L);
        assertEquals(Collections.singletonList("OpenEndCea"), ceaEmitted.get(ceaEmitted.size() - 1));
        ceaRenderer.render(streamOffsetUs + epDurationUs - 1_000_000L, 0L);
        assertTrue(ceaRenderer.isEnded());

        ceaRenderer.render(streamOffsetUs + epDurationUs, 0L);
        assertTrue("Open-ended legacy CEA-608 caption must be cleared at VOD period end even when outputStreamEnded was already true",
                ceaEmitted.get(ceaEmitted.size() - 1).isEmpty());
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void offsetTextRendererRespectsPlaceholderWindowAndMidRollAdGroupBoundary() throws Exception {
        long streamOffsetUs = 1_000_000_000_000L;
        Format cuesFormat = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();

        // 1) Placeholder window (isPlaceholder == true) with finite synthetic duration must NOT cut off
        Timeline placeholderTimeline = new Timeline() {
            @Override
            public int getWindowCount() {
                return 1;
            }

            @Override
            public Window getWindow(int windowIndex, Window window, long defaultPositionProjectionUs) {
                window.set(Window.SINGLE_WINDOW_UID, MediaItem.EMPTY, null,
                        C.TIME_UNSET, C.TIME_UNSET, C.TIME_UNSET,
                        false, false, null, 0L, 30_000_000L, 0, 0, 0L);
                window.isPlaceholder = true;
                return window;
            }

            @Override
            public int getPeriodCount() {
                return 1;
            }

            @Override
            public Period getPeriod(int periodIndex, Period period, boolean setIds) {
                return period.set("ph", "ph", 0, 30_000_000L, 0L, AdPlaybackState.NONE, /* isPlaceholder= */ true);
            }

            @Override
            public int getIndexOfPeriod(Object uid) {
                return "ph".equals(uid) ? 0 : C.INDEX_UNSET;
            }

            @Override
            public Object getUidOfPeriod(int periodIndex) {
                return "ph";
            }
        };
        FakeCueSampleStream phStream = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(35_000_000L, 1),
                FakeCueSampleStream.eos()
        ));
        List<List<String>> phEmitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer phRenderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> phEmitted.add(cueTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState(),
                        (startTimeUs, bytes, offset, length) -> new CuesWithTiming(
                                Collections.singletonList(new Cue.Builder().setText("PlaceholderCue").build()),
                                startTimeUs, 4_000_000L));
        phRenderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        phRenderer.setTimeline(placeholderTimeline);
        phRenderer.enable(RendererConfiguration.DEFAULT, new Format[]{cuesFormat}, phStream,
                streamOffsetUs, false, false, streamOffsetUs, streamOffsetUs,
                new MediaSource.MediaPeriodId("ph"));
        phRenderer.setCurrentStreamFinal();
        phRenderer.start();
        phEmitted.clear();

        phRenderer.render(streamOffsetUs + 36_000_000L, 0L);
        assertFalse("Placeholder window must not prematurely end subtitles", phRenderer.isEnded());
        assertEquals(Collections.singletonList("PlaceholderCue"), phEmitted.get(phEmitted.size() - 1));

        // 2) Content period with mid-roll ad group at 15:00 in a 45:00 period must end cleanly at 15:00 despite +10s offset
        long fullDurUs = 45L * 60L * 1_000_000L;
        long midRollUs = 15L * 60L * 1_000_000L;
        AdPlaybackState adState = new AdPlaybackState("ads", midRollUs);
        Timeline midRollTimeline = new Timeline() {
            @Override
            public int getWindowCount() {
                return 1;
            }

            @Override
            public Window getWindow(int windowIndex, Window window, long defaultPositionProjectionUs) {
                return window.set(Window.SINGLE_WINDOW_UID, MediaItem.EMPTY, null,
                        C.TIME_UNSET, C.TIME_UNSET, C.TIME_UNSET,
                        true, false, null, 0L, fullDurUs, 0, 0, 0L);
            }

            @Override
            public int getPeriodCount() {
                return 1;
            }

            @Override
            public Period getPeriod(int periodIndex, Period period, boolean setIds) {
                return period.set("ep", "ep", 0, fullDurUs, 0L, adState, false);
            }

            @Override
            public int getIndexOfPeriod(Object uid) {
                return "ep".equals(uid) ? 0 : C.INDEX_UNSET;
            }

            @Override
            public Object getUidOfPeriod(int periodIndex) {
                return "ep";
            }
        };
        FakeCueSampleStream adBreakStream = new FakeCueSampleStream(Arrays.asList(
                FakeCueSampleStream.sample(midRollUs - 4_000_000L, 2),
                FakeCueSampleStream.eos()
        ));
        SubtitleOffsetRenderersFactory.SubtitleOffsetState offsetState =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        offsetState.setOffsetMs(10_000L);
        SubtitleOffsetRenderersFactory.OffsetTextRenderer adRenderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> {},
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        offsetState,
                        (startTimeUs, bytes, offset, length) -> new CuesWithTiming(
                                Collections.singletonList(new Cue.Builder().setText("PreAdCue").build()),
                                startTimeUs, 3_000_000L));
        adRenderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        adRenderer.setTimeline(midRollTimeline);
        adRenderer.enable(RendererConfiguration.DEFAULT, new Format[]{cuesFormat}, adBreakStream,
                streamOffsetUs + midRollUs - 15_000_000L, false, false,
                streamOffsetUs + midRollUs - 15_000_000L, streamOffsetUs,
                new MediaSource.MediaPeriodId("ep", /* windowSequenceNumber= */ 0L, /* nextAdGroupIndex= */ 0));
        adRenderer.setCurrentStreamFinal();
        adRenderer.start();

        adRenderer.render(streamOffsetUs + midRollUs - 1_000_000L, 0L);
        assertFalse(adRenderer.isEnded());
        adRenderer.render(streamOffsetUs + midRollUs, 0L);
        assertTrue("Content period before mid-roll ad must end cleanly at adGroupTimeUs despite +10s offset",
                adRenderer.isEnded());
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void offsetTextRendererLegacyPathQueuesEosUnderRealExoPlayerSequencingWithSingleEosRead() throws Exception {
        long streamOffsetUs = 1_000_000_000_000L;
        long epDurationUs = 42L * 60L * 1_000_000L;
        Timeline vodTimeline = new SinglePeriodTimeline(
                epDurationUs, true, false, false, null, MediaItem.EMPTY);

        // Stream that returns EOS once, then RESULT_NOTHING_READ on subsequent calls
        SampleStream singleShotEosStream = new SampleStream() {
            private boolean sentEos = false;

            @Override
            public boolean isReady() {
                return !sentEos;
            }

            @Override
            public void maybeThrowError() {
            }

            @Override
            public int readData(FormatHolder formatHolder, DecoderInputBuffer buffer, int readFlags) {
                if (!sentEos) {
                    sentEos = true;
                    buffer.setFlags(C.BUFFER_FLAG_END_OF_STREAM);
                    return C.RESULT_BUFFER_READ;
                }
                return C.RESULT_NOTHING_READ;
            }

            @Override
            public int skipData(long positionUs) {
                return 0;
            }
        };

        AtomicBoolean queuedEos = new AtomicBoolean(false);
        SubtitleOutputBuffer eosOut = new SubtitleOutputBuffer() {
            @Override
            public void release() {
            }
        };
        eosOut.setFlags(C.BUFFER_FLAG_END_OF_STREAM);

        SubtitleDecoder mockDecoder = mock(SubtitleDecoder.class);
        when(mockDecoder.dequeueInputBuffer()).thenReturn(new SubtitleInputBuffer(), (SubtitleInputBuffer) null);
        doAnswer(inv -> {
            SubtitleInputBuffer buf = inv.getArgument(0);
            if (buf.isEndOfStream()) {
                queuedEos.set(true);
            }
            return null;
        }).when(mockDecoder).queueInputBuffer(any(SubtitleInputBuffer.class));
        when(mockDecoder.dequeueOutputBuffer()).thenAnswer(inv -> queuedEos.get() ? eosOut : null);

        Format ceaFmt = new Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_CEA608).build();
        SubtitleDecoderFactory mockFactory = mock(SubtitleDecoderFactory.class);
        when(mockFactory.supportsFormat(ceaFmt)).thenReturn(true);
        when(mockFactory.createDecoder(ceaFmt)).thenReturn(mockDecoder);

        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> {},
                        null,
                        mockFactory,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState());
        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.setTimeline(vodTimeline);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{ceaFmt}, singleShotEosStream,
                streamOffsetUs + 10_000_000L, false, false,
                streamOffsetUs + 10_000_000L, streamOffsetUs,
                new MediaSource.MediaPeriodId(vodTimeline.getUidOfPeriod(0)));
        // Real ExoPlayer sequencing: setCurrentStreamFinal() is NOT called until after hasReadStreamToEnd()
        renderer.start();

        renderer.render(streamOffsetUs + 11_000_000L, 0L);
        assertTrue(renderer.hasReadStreamToEnd());
        assertFalse(queuedEos.get());
        assertFalse(renderer.isEnded());

        renderer.setCurrentStreamFinal();
        renderer.render(streamOffsetUs + 12_000_000L, 0L);
        assertTrue("Legacy path must queue EOS to decoder once hasReadStreamToEnd() && isCurrentStreamFinal()",
                queuedEos.get());
        renderer.render(streamOffsetUs + 13_000_000L, 0L);
        assertTrue(renderer.isEnded());
    }

    @Test
    @OptIn(markerClass = UnstableApi.class)
    public void effectiveSubtitleMimeTypeUnwrapsMedia3CuesCodecsForLabelsAndBitmapDetection() {
        Format transcodedSubrip = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCodecs(MimeTypes.APPLICATION_SUBRIP)
                .build();
        Format transcodedPgs = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCodecs(MimeTypes.APPLICATION_PGS)
                .build();
        Format transcodedDvb = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCodecs(MimeTypes.APPLICATION_DVBSUBS)
                .build();
        Format legacyCea608 = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_CEA608)
                .build();

        assertEquals(MimeTypes.APPLICATION_SUBRIP,
                SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(transcodedSubrip));
        assertFalse(EmbeddedSubtitleExtractor.isBitmapSubtitleMime(
                SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(transcodedSubrip)));

        assertEquals(MimeTypes.APPLICATION_PGS,
                SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(transcodedPgs));
        assertTrue(EmbeddedSubtitleExtractor.isBitmapSubtitleMime(
                SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(transcodedPgs)));

        assertEquals(MimeTypes.APPLICATION_DVBSUBS,
                SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(transcodedDvb));
        assertTrue(EmbeddedSubtitleExtractor.isBitmapSubtitleMime(
                SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(transcodedDvb)));

        assertEquals(MimeTypes.APPLICATION_CEA608,
                SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(legacyCea608));
        assertEquals("", SubtitleOffsetRenderersFactory.effectiveSubtitleMimeType(null));
    }

    @Test
    public void subtitleTextUtilToWebVttNormalizesSpaceAndInvisibleSeparatorLinesAndHeaderMetadata() {
        // Space-only, tab-only, NBSP-only, and RLM-only separator lines would fail TextUtils.isEmpty() in WebvttCueParser
        String srtWithDirtySeparators = "1\r\n"
                + "00:41:10,000 --> 00:41:12,000\r\n"
                + "السطر الأول\r\n"
                + "   \r\n"
                + "2\r\n"
                + "00:41:13,000 --> 00:41:15,000\r\n"
                + "السطر الثاني\r\n"
                + "\t\r\n"
                + "3\r\n"
                + "00:41:16,000 --> 00:41:18,000\r\n"
                + "السطر الثالث\r\n"
                + "\u200F\r\n"
                + "4\r\n"
                + "00:41:19,000 --> 00:41:21,000\r\n"
                + "السطر الرابع\r\n"
                + "\u00A0\r\n"
                + "5\r\n"
                + "00:41:22,000 --> 00:41:24,000\r\n"
                + "السطر الخامس\r\n";

        String vtt = SubtitleTextUtil.toWebVtt(srtWithDirtySeparators, 0L);
        String[] lines = vtt.split("\n", -1);
        for (String line : lines) {
            if (line.trim().isEmpty() || line.equals("\u200F") || line.equals("\u00A0")) {
                assertEquals("Separator line must have strict length 0 for WebvttCueParser TextUtils.isEmpty()",
                        0, line.length());
            }
        }
        String[] blocks = vtt.trim().split("\\n\\n+");
        assertEquals(6, blocks.length); // WEBVTT + 5 cleanly separated cues
        assertEquals("WEBVTT", blocks[0]);
        assertTrue(blocks[5].contains("00:41:22.000 --> 00:41:24.000"));
        assertTrue(blocks[5].contains("السطر الخامس"));

        // WebVTT with leading blank lines, bidi mark, and Kind/Language header metadata
        String vttWithMeta = "   \r\n\u200FWEBVTT - Supernatural\r\nKind: captions\r\nLanguage: ar\r\n   \r\n"
                + "00:41:10.000 --> 00:41:12.000\r\nمرحبا يا سام\r\n";
        String cleanVtt = SubtitleTextUtil.toWebVtt(vttWithMeta, 0L);
        assertTrue(cleanVtt.startsWith("WEBVTT\n\n00:41:10.000 --> 00:41:12.000\nمرحبا يا سام"));
        assertFalse(cleanVtt.contains("Kind: captions"));
        assertFalse(cleanVtt.contains("Language: ar"));
    }

    private static List<String> cueTexts(List<Cue> cues) {
        List<String> out = new ArrayList<>(cues.size());
        for (Cue c : cues) {
            out.add(c.text != null ? c.text.toString() : "");
        }
        return out;
    }

    @OptIn(markerClass = UnstableApi.class)
    private static final class FakeCueSampleStream implements SampleStream {
        static final class Item {
            final long timeUs;
            final int id;
            final boolean eos;
            final Format format;

            Item(long timeUs, int id, boolean eos, Format format) {
                this.timeUs = timeUs;
                this.id = id;
                this.eos = eos;
                this.format = format;
            }
        }

        static Item sample(long timeUs, int id) {
            return new Item(timeUs, id, false, null);
        }

        static Item format(Format format) {
            return new Item(C.TIME_UNSET, -1, false, format);
        }

        static Item eos() {
            return new Item(C.TIME_END_OF_SOURCE, -1, true, null);
        }

        private final List<Item> items;
        private int cursor = 0;

        FakeCueSampleStream(List<Item> items) {
            this.items = new ArrayList<>(items);
        }

        void append(Item item) {
            items.add(item);
        }

        void rewind() {
            cursor = 0;
        }

        @Override
        public boolean isReady() {
            return cursor < items.size();
        }

        @Override
        public void maybeThrowError() {
        }

        @Override
        public int readData(FormatHolder formatHolder, DecoderInputBuffer buffer, int readFlags) {
            if (cursor >= items.size()) {
                return C.RESULT_NOTHING_READ;
            }
            Item item = items.get(cursor);
            if (item.format != null) {
                cursor++;
                formatHolder.format = item.format;
                return C.RESULT_FORMAT_READ;
            }
            if (item.eos) {
                buffer.setFlags(C.BUFFER_FLAG_END_OF_STREAM);
                return C.RESULT_BUFFER_READ;
            }
            cursor++;
            buffer.timeUs = item.timeUs;
            buffer.ensureSpaceForWrite(4);
            buffer.data.putInt(item.id);
            return C.RESULT_BUFFER_READ;
        }

        @Override
        public int skipData(long positionUs) {
            return 0;
        }
    }
}
