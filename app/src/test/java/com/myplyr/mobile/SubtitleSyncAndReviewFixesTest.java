package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Timeline;
import androidx.media3.common.text.Cue;
import androidx.media3.common.util.Clock;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.exoplayer.FormatHolder;
import androidx.media3.exoplayer.RendererConfiguration;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.SampleStream;
import androidx.media3.exoplayer.source.SinglePeriodTimeline;
import androidx.media3.exoplayer.text.SubtitleDecoderFactory;
import androidx.media3.extractor.text.CuesWithTiming;
import androidx.media3.extractor.text.Subtitle;
import androidx.media3.extractor.text.SubtitleDecoder;
import androidx.media3.extractor.text.SubtitleInputBuffer;
import androidx.media3.extractor.text.SubtitleOutputBuffer;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Deep unit tests for embedded & external subtitle synchronization across playback speed changes,
 * forward/backward seeks, track switches, FPS drift correction, Live AI seek/prefetch, PCM audio
 * clock stability, VOD-vs-Live classification, and privacy defaults.
 */
@OptIn(markerClass = UnstableApi.class)
public class SubtitleSyncAndReviewFixesTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void buildAudioSinkForcesPcmAndDisablesPassthroughAndTrackParams() throws Exception {
        Context mockCtx = mock(Context.class);
        when(mockCtx.getApplicationContext()).thenReturn(mockCtx);

        SubtitleOffsetRenderersFactory factory = new SubtitleOffsetRenderersFactory(
                mockCtx, new SubtitleOffsetRenderersFactory.SubtitleOffsetState());
        AudioSink sink = factory.buildAudioSink(mockCtx, true, true);
        assertNotNull("Custom PCM AudioSink must not be null", sink);

        Format pcm16Stereo = new Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setPcmEncoding(C.ENCODING_PCM_16BIT)
                .setChannelCount(2)
                .setSampleRate(48_000)
                .build();
        assertTrue("16-bit PCM must be supported for SonicAudioProcessor speed scaling",
                sink.supportsFormat(pcm16Stereo));

        java.lang.reflect.Field ctxField = sink.getClass().getDeclaredField("context");
        ctxField.setAccessible(true);
        assertNull("DefaultAudioSink context must be null so OEM HDMI/Dolby passthrough never overrides PCM",
                ctxField.get(sink));

        java.lang.reflect.Field providerField = sink.getClass().getDeclaredField("audioOutputProvider");
        providerField.setAccessible(true);
        Object audioOutputProvider = providerField.get(sink);
        java.lang.reflect.Field capsField = audioOutputProvider.getClass().getDeclaredField("audioCapabilities");
        capsField.setAccessible(true);
        assertSame("AudioCapabilities must be locked to DEFAULT_AUDIO_CAPABILITIES (16-bit PCM)",
                androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES,
                capsField.get(audioOutputProvider));

        java.lang.reflect.Field preferParamsField = sink.getClass().getDeclaredField("preferAudioOutputPlaybackParameters");
        preferParamsField.setAccessible(true);
        assertFalse("SonicAudioProcessor must handle 0.5x–3.0x speed instead of OEM AudioTrack params",
                preferParamsField.getBoolean(sink));

        java.lang.reflect.Field floatOutField = sink.getClass().getDeclaredField("enableFloatOutput");
        floatOutField.setAccessible(true);
        assertFalse("16-bit PCM output must be enforced for universal Equalizer/LoudnessEnhancer compatibility",
                floatOutField.getBoolean(sink));
    }

    @Test
    public void inPeriodEmbeddedTrackSwitchClearsOldTrackCuesWhileCrossPeriodRemainsGapless() throws Exception {
        long baseOffsetUs = 1_000_000_000L;
        long p0DurUs = 600_000_000L;
        Format enTrackFmt = new Format.Builder()
                .setId("sub-en")
                .setLanguage("en")
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();
        Format arTrackFmt = new Format.Builder()
                .setId("sub-ar")
                .setLanguage("ar")
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();

        Map<Integer, CuesWithTiming> cueTable = new HashMap<>();
        // English track cues at 10..20s and 22..30s
        cueTable.put(1, new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("EN_ACTIVE").build()),
                baseOffsetUs + 10_000_000L, 10_000_000L));
        cueTable.put(2, new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("EN_FUTURE_BLEED").build()),
                baseOffsetUs + 22_000_000L, 8_000_000L));
        // Arabic track cue at 23..28s (in same MediaPeriod "p0") + late cue at 596..600s
        cueTable.put(3, new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("AR_CLEAN").build()),
                baseOffsetUs + 23_000_000L, 5_000_000L));
        cueTable.put(4, new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("AR_PERIOD0_TAIL").build()),
                baseOffsetUs + 596_000_000L, 4_000_000L));
        // Period 1 Arabic cue at 602..606s
        long p1OffsetUs = baseOffsetUs + p0DurUs;
        cueTable.put(5, new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("AR_PERIOD1_HEAD").build()),
                p1OffsetUs + 2_000_000L, 4_000_000L));

        TestCueStream enStream = new TestCueStream(Arrays.asList(
                TestCueStream.sample(baseOffsetUs + 10_000_000L, 1),
                TestCueStream.sample(baseOffsetUs + 22_000_000L, 2),
                TestCueStream.eos()
        ));
        TestCueStream arStreamP0 = new TestCueStream(Arrays.asList(
                TestCueStream.sample(baseOffsetUs + 23_000_000L, 3),
                TestCueStream.sample(baseOffsetUs + 596_000_000L, 4),
                TestCueStream.eos()
        ));
        TestCueStream arStreamP1 = new TestCueStream(Arrays.asList(
                TestCueStream.sample(p1OffsetUs + 2_000_000L, 5),
                TestCueStream.eos()
        ));

        List<List<String>> emitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cg -> emitted.add(extractTexts(cg.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState(),
                        (startTimeUs, bytes, offset, length) -> {
                            int id = ByteBuffer.wrap(bytes, offset, length).getInt();
                            return cueTable.get(id);
                        });

        MediaSource.MediaPeriodId p0 = new MediaSource.MediaPeriodId("period-0");
        MediaSource.MediaPeriodId p1 = new MediaSource.MediaPeriodId("period-1");

        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{enTrackFmt}, enStream,
                baseOffsetUs + 12_000_000L, false, false,
                baseOffsetUs + 12_000_000L, baseOffsetUs, p0);
        renderer.start();

        renderer.render(baseOffsetUs + 15_000_000L, 0L);
        assertEquals(Collections.singletonList("EN_ACTIVE"), emitted.get(emitted.size() - 1));

        // Switch embedded subtitle track from English to Arabic inside the SAME MediaPeriod ("period-0")!
        renderer.replaceStream(new Format[]{arTrackFmt}, arStreamP0,
                baseOffsetUs + 15_000_000L, baseOffsetUs, p0);

        // Old English active cue must have been cleared immediately upon same-period track switch
        assertTrue("Switching embedded tracks in same period must clear previous track's active cue",
                emitted.get(emitted.size() - 1).isEmpty());

        // At 22.5s, EN_FUTURE_BLEED (22..30s) must NOT appear!
        renderer.render(baseOffsetUs + 22_500_000L, 0L);
        assertTrue("Old track's buffered future cues must never bleed after track switch",
                emitted.get(emitted.size() - 1).isEmpty());

        // At 24.0s, only AR_CLEAN (23..28s) appears
        renderer.render(baseOffsetUs + 24_000_000L, 0L);
        assertEquals(Collections.singletonList("AR_CLEAN"), emitted.get(emitted.size() - 1));

        // Advance to 597s and verify cross-period replaceStream ("period-0" -> "period-1") still preserves tail cue!
        renderer.render(baseOffsetUs + 597_000_000L, 0L);
        assertEquals(Collections.singletonList("AR_PERIOD0_TAIL"), emitted.get(emitted.size() - 1));

        renderer.replaceStream(new Format[]{arTrackFmt}, arStreamP1, p1OffsetUs, p1OffsetUs, p1);
        renderer.render(baseOffsetUs + 598_000_000L, 0L);
        assertEquals("Cross-period gapless transition must still preserve Period 0 tail cue",
                Collections.singletonList("AR_PERIOD0_TAIL"), emitted.get(emitted.size() - 1));

        renderer.render(p1OffsetUs + 3_000_000L, 0L);
        assertEquals(Collections.singletonList("AR_PERIOD1_HEAD"), emitted.get(emitted.size() - 1));
    }

    @Test
    public void dense6000CueEmbeddedStreamSurvivesHighSpeedSlowMoAndSeeksWithoutTruncatingEndCues() throws Exception {
        long streamOffsetUs = 500_000_000L;
        int totalCues = 6000; // Exceeds the old 4096 cap! Each cue every 2s -> 12,000s (~3h20m)
        List<TestCueStream.Item> items = new ArrayList<>(totalCues + 1);
        for (int i = 0; i < totalCues; i++) {
            // SampleStream emits period-relative timestamps; BaseRenderer.readSource adds streamOffsetUs
            long periodRelativeStartUs = (long) i * 2_000_000L;
            items.add(TestCueStream.sample(periodRelativeStartUs, i));
        }
        items.add(TestCueStream.eos());

        TestCueStream stream = new TestCueStream(items);
        List<List<String>> emitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.SubtitleOffsetState state =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cg -> emitted.add(extractTexts(cg.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        state,
                        (startTimeUs, bytes, offset, length) -> {
                            int idx = ByteBuffer.wrap(bytes, offset, length).getInt();
                            return new CuesWithTiming(
                                    Collections.singletonList(new Cue.Builder().setText("Sub#" + idx).build()),
                                    startTimeUs, 1_500_000L);
                        });

        Format fmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();
        Timeline timeline = new SinglePeriodTimeline(
                13_000_000_000L, true, false, false, null, MediaItem.EMPTY);

        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.setTimeline(timeline);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{fmt}, stream,
                streamOffsetUs, false, false, streamOffsetUs, streamOffsetUs,
                new MediaSource.MediaPeriodId(timeline.getUidOfPeriod(0)));
        renderer.setCurrentStreamFinal();
        renderer.start();

        // 1) 0.5x slow-motion ticks (5ms media steps) near start — lookahead must pause safely without consuming all 6000 cues!
        for (int t = 0; t < 40; t++) {
            renderer.render(streamOffsetUs + 500_000L + t * 5_000L, 0L);
        }
        assertEquals(Collections.singletonList("Sub#0"), emitted.get(emitted.size() - 1));
        assertTrue("Smart lookahead must not greedily drain all 6000 cues at 00:00.7",
                stream.cursorPosition() < 1000);

        // 2) 3.0x fast-forward playback simulation across 30 seconds
        for (long posSec = 2; posSec <= 32; posSec += 2) {
            renderer.render(streamOffsetUs + posSec * 1_000_000L + 400_000L, 0L);
            int expectedIdx = (int) (posSec / 2);
            assertEquals(Collections.singletonList("Sub#" + expectedIdx), emitted.get(emitted.size() - 1));
        }

        // 3) Deep forward seek to Cue#5995 (near 3h20m mark, well past old 4096 truncation point!)
        long lateCuePosUs = streamOffsetUs + 5995L * 2_000_000L + 500_000L;
        stream.seekToIndex(5980); // Container demuxer seeks to preceding keyframe near Cue#5980
        renderer.resetPosition(lateCuePosUs, true);
        renderer.render(lateCuePosUs, 0L);
        assertEquals("Immediate post-seek frame must render Cue#5995 with zero lag or truncation",
                Collections.singletonList("Sub#5995"), emitted.get(emitted.size() - 1));

        // 4) Backward seek to Cue#120 (04:00.5) even when stream starts from 0 (worst-case unindexed SRT/VTT catch-up!)
        long backPosUs = streamOffsetUs + 120L * 2_000_000L + 500_000L;
        stream.rewind();
        renderer.resetPosition(backPosUs, true);
        renderer.render(backPosUs, 0L);
        assertEquals("Backward seek must catch up across 120 past cues in a single render tick",
                Collections.singletonList("Sub#120"), emitted.get(emitted.size() - 1));
    }

    @Test
    public void fpsDriftCorrectionAndExtended60sOffsetEliminateProgressiveDesyncAcrossSeeks() throws Exception {
        long streamOffsetUs = 1_000_000_000_000L;
        // Frame #25,000 is at 1000.0s in a 25.000fps PAL video, but authored at 1042.708333s in a 23.976fps subtitle!
        // Frame #50,000 is at 2000.0s in a 25.000fps PAL video, but authored at 2085.416667s in a 23.976fps subtitle!
        long cue1PeriodRelativeUs = 1_042_708_333L;
        long cue2PeriodRelativeUs = 2_085_416_667L;

        TestCueStream stream = new TestCueStream(Arrays.asList(
                TestCueStream.sample(cue1PeriodRelativeUs, 1),
                TestCueStream.sample(cue2PeriodRelativeUs, 2),
                TestCueStream.eos()
        ));
        List<List<String>> emitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.SubtitleOffsetState state =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();

        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cg -> emitted.add(extractTexts(cg.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        state,
                        (startTimeUs, bytes, offset, length) -> {
                            int id = ByteBuffer.wrap(bytes, offset, length).getInt();
                            return new CuesWithTiming(
                                    Collections.singletonList(new Cue.Builder().setText("PAL_SYNC_" + id).build()),
                                    startTimeUs, 2_000_000L);
                        });

        Format fmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();
        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{fmt}, stream,
                streamOffsetUs, false, false, streamOffsetUs, streamOffsetUs,
                new MediaSource.MediaPeriodId("vod"));
        renderer.start();

        // At 1000.5s with default 1.0x scale, the 23.976fps cue (at 1042.7s) is 42 seconds late -> empty!
        renderer.render(streamOffsetUs + 1_000_500_000L, 0L);
        assertTrue(emitted.isEmpty() || emitted.get(emitted.size() - 1).isEmpty());

        // Enable 23.976 -> 25 fps drift scale while paused at 1000.5s -> PAL_SYNC_1 appears immediately!
        state.setScaleFactor(SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_23976_TO_25);
        renderer.render(streamOffsetUs + 1_000_500_000L, 0L);
        assertEquals(Collections.singletonList("PAL_SYNC_1"), emitted.get(emitted.size() - 1));

        // Seek forward to 2000.5s (33m20.5s): progressive drift would have been 85.4s, yet PAL_SYNC_2 is dead-on!
        renderer.render(streamOffsetUs + 2_000_500_000L, 0L);
        assertEquals(Collections.singletonList("PAL_SYNC_2"), emitted.get(emitted.size() - 1));

        // Verify extended manual offset (+35s delay) works on top of FPS scale without clamping at 10s
        state.setOffsetMs(35_000L);
        assertEquals(35_000_000L, state.getOffsetUs());
        state.setOffsetMs(999_000L);
        assertEquals(60_000_000L, state.getOffsetUs());
        // Legacy clampOffsetUs contract remains 10s
        assertEquals(10_000_000L, SubtitleOffsetRenderersFactory.clampOffsetUs(Long.MAX_VALUE));
    }

    @Test
    public void upcomingCuesListenerFeedsLookaheadWindowForFastPlaybackLiveAiPrefetch() throws Exception {
        long baseUs = 0L;
        TestCueStream stream = new TestCueStream(Arrays.asList(
                TestCueStream.sample(5_000_000L, 1),   // Past/current (5s)
                TestCueStream.sample(12_000_000L, 2),  // Upcoming within 15s horizon (12s)
                TestCueStream.sample(18_000_000L, 3),  // Upcoming within 15s horizon (18s)
                TestCueStream.sample(19_000_000L, 3),  // Duplicate text -> deduplicated
                TestCueStream.sample(45_000_000L, 4),  // Beyond 25s horizon -> excluded for now
                TestCueStream.eos()
        ));
        SubtitleOffsetRenderersFactory.SubtitleOffsetState state =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        AtomicReference<List<String>> prefetched = new AtomicReference<>(Collections.emptyList());
        state.setUpcomingCuesListener(prefetched::set);

        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cg -> {},
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        state,
                        (startTimeUs, bytes, offset, length) -> {
                            int id = ByteBuffer.wrap(bytes, offset, length).getInt();
                            return new CuesWithTiming(
                                    Collections.singletonList(new Cue.Builder().setText("Line#" + id).build()),
                                    startTimeUs, 2_000_000L);
                        });
        Format fmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();
        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{fmt}, stream,
                baseUs, false, false, baseUs, baseUs, new MediaSource.MediaPeriodId("p0"));
        renderer.start();

        renderer.render(10_000_000L, 0L);
        assertEquals(Arrays.asList("Line#2", "Line#3"), prefetched.get());
    }

    @Test
    public void liveSubtitleTranslatorOnSeekClearsDialogueContextWhileKeepingCacheHit() throws Exception {
        Context mockCtx = mock(Context.class);
        when(mockCtx.getApplicationContext()).thenReturn(mockCtx);
        when(mockCtx.getFilesDir()).thenReturn(tempFolder.newFolder("files_dir"));

        LiveSubtitleTranslator translator = new LiveSubtitleTranslator(mockCtx, "ep_sync_test");
        try {
            translator.addContextPairForTest("Where are you going? => إلى أين تذهب؟");
            translator.addContextPairForTest("Wait for me! => انتظرني!");
            translator.putCacheForTest("<i>Run now!</i>", "اهرب الآن!");

            assertEquals(2, translator.recentContextSizeForTest());
            assertEquals("اهرب الآن!", translator.getCached("Run now!"));

            // Seek occurs -> context from old scene must be wiped, but translated cache must survive!
            translator.onSeek(25L);
            assertEquals("onSeek must clear pre-seek dialogue context", 0, translator.recentContextSizeForTest());
            assertEquals("onSeek must preserve episode translation cache for instant 0ms hits",
                    "اهرب الآن!", translator.getCached("Run now!"));
            assertTrue(LiveSubtitleTranslator.isStaleGeneration(24L, 25L));
        } finally {
            translator.shutdown();
        }
    }

    @Test
    public void vodM3u8AndTsStreamsAreDistinguishedFromTrueLiveStreams() {
        // 1) Xtream VOD .ts & .m3u8 URLs must never be misclassified as live even before duration is known
        assertFalse(PlayerActivity.isEffectivelyLiveStream(
                "http://panel.example.com:8080/movie/user/pass/99881.ts",
                "iptv:vod:99881", false, C.TIME_UNSET));
        assertFalse(PlayerActivity.isEffectivelyLiveStream(
                "https://cdn.example.com/series/user/pass/44210.m3u8?token=abc",
                "series|Breaking Bad|S01E01", false, C.TIME_UNSET));
        assertFalse(PlayerActivity.isEffectivelyLiveStream(
                "file:///storage/emulated/0/Download/episode01.ts",
                null, false, C.TIME_UNSET));

        // 2) Generic .m3u8 / .ts URL once ExoPlayer parses a finite VOD duration (e.g. 45 min) & mediaItemLive=false
        assertFalse(PlayerActivity.isEffectivelyLiveStream(
                "https://cdn.host.net/hls/master.m3u8",
                null, false, 45L * 60_000L));
        assertFalse(PlayerActivity.isEffectivelyLiveStream(
                "https://cdn.host.net/stream/clip.ts",
                null, false, 120_000L));

        // 3) Genuine live IPTV channels remain classified as live
        assertTrue(PlayerActivity.isEffectivelyLiveStream(
                "http://panel.example.com:8080/live/user/pass/501.ts",
                "iptv:live:501", false, 30_000L));
        assertTrue(PlayerActivity.isEffectivelyLiveStream(
                "https://live-cdn.example.com/ch1/index.m3u8",
                null, true, 25_000L));
        assertTrue(PlayerActivity.isEffectivelyLiveStream(
                "https://live-cdn.example.com/ch1/index.m3u8",
                null, false, C.TIME_UNSET));
    }

    @Test
    public void actionMirrorsDefaultToDisabledForPrivacyAndScaleFactorClampsSafely() {
        Context mockCtx = mock(Context.class);
        when(mockCtx.getApplicationContext()).thenReturn(mockCtx);
        SharedPreferences emptySp = mock(SharedPreferences.class);
        when(mockCtx.getSharedPreferences(anyString(), anyInt())).thenReturn(emptySp);
        when(emptySp.getBoolean(anyString(), anyBoolean()))
                .thenAnswer(inv -> inv.getArgument(1));

        SettingsStore settings = new SettingsStore(mockCtx);
        assertFalse("external mirrors must be disabled by default to protect user credentials",
                settings.isActionMirrorsAllowed());

        assertEquals("public build ships no built-in mirror hosts",
                0, IptvStore.DEFAULT_MIRROR_HOSTS.length);
        assertFalse(IptvStore.isMirrorHost("http://some-provider.example.com:8080"));
        assertFalse(IptvStore.isMirrorHost(null));

        assertEquals(1.0, SubtitleOffsetRenderersFactory.SubtitleOffsetState.clampScaleFactor(Double.NaN), 1e-9);
        assertEquals(1.0, SubtitleOffsetRenderersFactory.SubtitleOffsetState.clampScaleFactor(Double.POSITIVE_INFINITY), 1e-9);
        assertEquals(1.0, SubtitleOffsetRenderersFactory.SubtitleOffsetState.clampScaleFactor(0.0), 1e-9);
        assertEquals(1.0, SubtitleOffsetRenderersFactory.SubtitleOffsetState.clampScaleFactor(-2.0), 1e-9);
        assertEquals(0.80, SubtitleOffsetRenderersFactory.SubtitleOffsetState.clampScaleFactor(0.25), 1e-9);
        assertEquals(1.25, SubtitleOffsetRenderersFactory.SubtitleOffsetState.clampScaleFactor(4.0), 1e-9);
    }

    @Test
    public void subtitleStorePersistsExtendedOffsetsAndFpsScalePerTrackIndependently() throws Exception {
        Context mockCtx = mock(Context.class);
        when(mockCtx.getApplicationContext()).thenReturn(mockCtx);
        com.myplyr.mobile.e2e.harness.InMemorySharedPreferences memPrefs =
                new com.myplyr.mobile.e2e.harness.InMemorySharedPreferences();
        when(mockCtx.getSharedPreferences(anyString(), anyInt())).thenReturn(memPrefs);

        java.lang.reflect.Constructor<SubtitleStore> ctor = SubtitleStore.class.getDeclaredConstructor(Context.class);
        ctor.setAccessible(true);
        SubtitleStore store = ctor.newInstance(mockCtx);

        java.io.File embAr = tempFolder.newFile("embedded_ar.offset");
        java.io.File embEn = tempFolder.newFile("embedded_en.offset");

        store.setOffsetMs(embAr, -32_500L);
        store.setScaleFactor(embAr, SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_23976_TO_25);

        store.setOffsetMs(embEn, 120_000L); // saturates at +60,000ms
        store.setScaleFactor(embEn, SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_25_TO_23976);

        assertEquals(-32_500L, store.getOffsetMs(embAr));
        assertEquals(SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_23976_TO_25,
                store.getScaleFactor(embAr), 1e-9);

        assertEquals(60_000L, store.getOffsetMs(embEn));
        assertEquals(SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_25_TO_23976,
                store.getScaleFactor(embEn), 1e-9);

        assertEquals(0L, store.getOffsetMs(null));
        assertEquals(1.0, store.getScaleFactor(null), 1e-9);
    }

    @Test
    public void inBufferSeekWithSampleQueueFindSampleAfterPreservesActiveDelayedAndScaledCuesWithoutDuplicates() throws Exception {
        long streamOffsetUs = 100_000_000L;
        Map<Integer, CuesWithTiming> cueMap = new HashMap<>();
        cueMap.put(1, new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("MID_CUE").build()),
                streamOffsetUs + 10_000_000L, 6_000_000L)); // 10s .. 16s
        cueMap.put(2, new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("DELAYED_CUE").build()),
                streamOffsetUs + 17_000_000L, 4_000_000L)); // 17s .. 21s
        cueMap.put(3, new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("LATER_CUE").build()),
                streamOffsetUs + 30_000_000L, 4_000_000L)); // 30s .. 34s

        TestCueStream stream = new TestCueStream(Arrays.asList(
                TestCueStream.sample(10_000_000L, 1),
                TestCueStream.sample(17_000_000L, 2),
                TestCueStream.sample(30_000_000L, 3),
                TestCueStream.eos()
        ));

        SubtitleOffsetRenderersFactory.SubtitleOffsetState state =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        List<List<String>> emitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> emitted.add(extractTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        state,
                        (startTimeUs, bytes, offset, length) -> {
                            CuesWithTiming t = cueMap.get(ByteBuffer.wrap(bytes, offset, length).getInt());
                            List<Cue> freshCues = new ArrayList<>(t.cues.size());
                            for (Cue c : t.cues) {
                                freshCues.add(new Cue.Builder().setText(c.text).build());
                            }
                            return new CuesWithTiming(freshCues, t.startTimeUs, t.durationUs);
                        });

        Format fmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();
        MediaSource.MediaPeriodId p0 = new MediaSource.MediaPeriodId("period-seek");

        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{fmt}, stream,
                streamOffsetUs + 10_500_000L, false, false,
                streamOffsetUs + 10_500_000L, streamOffsetUs, p0);
        renderer.start();

        // Initial playback drains in-buffer cues and renders MID_CUE at 10.5s
        renderer.render(streamOffsetUs + 10_500_000L, 0L);
        assertEquals(Collections.singletonList("MID_CUE"), emitted.get(emitted.size() - 1));

        // 1) In-buffer forward seek to 12.5s (still inside MID_CUE 10..16s!):
        //    Media3 SampleQueue.seekTo uses findSampleAfter(12.5s), skipping sample #1 at 10.0s!
        stream.seekLikeSampleQueue(12_500_000L);
        renderer.resetPosition(streamOffsetUs + 12_500_000L, true);
        renderer.render(streamOffsetUs + 12_500_000L, 0L);
        assertEquals("Active embedded cue must not vanish after in-buffer seek when SampleQueue skips < seekTime",
                Collections.singletonList("MID_CUE"), emitted.get(emitted.size() - 1));

        // 2) User sets +8000ms delay (subtitles were 8s early) and seeks in-buffer to 26.0s:
        //    queryPositionUs = 18.0s (inside DELAYED_CUE 17..21s), while SampleQueue seeks to 30.0s!
        state.setOffsetMs(8_000L);
        stream.seekLikeSampleQueue(26_000_000L);
        renderer.resetPosition(streamOffsetUs + 26_000_000L, true);
        renderer.render(streamOffsetUs + 26_000_000L, 0L);
        assertEquals("Delayed embedded cue must survive in-buffer seek when SampleQueue jumps past queryPositionUs",
                Collections.singletonList("DELAYED_CUE"), emitted.get(emitted.size() - 1));

        // 3) Backward seek to 11.0s (offset reset to 0) where SampleQueue re-emits sample #1..#3:
        //    CueTimelineResolver must deduplicate so MERGE mode never double-stacks ["MID_CUE", "MID_CUE"]!
        state.setOffsetMs(0L);
        stream.seekLikeSampleQueue(10_000_000L);
        renderer.resetPosition(streamOffsetUs + 11_000_000L, true);
        renderer.render(streamOffsetUs + 11_000_000L, 0L);
        assertEquals("Backward seek re-reading buffered samples must never duplicate active MERGE cues",
                Collections.singletonList("MID_CUE"), emitted.get(emitted.size() - 1));

        // 4) REPLACE mode (TX3G/PGS): unclosed TIME_UNSET cue at 10s must not stick on screen after far jump to 3000s
        SubtitleOffsetRenderersFactory.CueTimelineResolver replaceResolver =
                new SubtitleOffsetRenderersFactory.CueTimelineResolver(false);
        replaceResolver.addCues(new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("OPEN_TX3G").build()),
                10_000_000L, C.TIME_UNSET), 11_000_000L);
        replaceResolver.retainOnSeek(3_000_000_000L);
        assertTrue("Unclosed REPLACE cue must not bleed into far out-of-buffer seek target",
                replaceResolver.getCuesAtTimeUs(3_000_000_000L).isEmpty());
        assertEquals("Capped REPLACE cue must still render if user seeks back within its window",
                Collections.singletonList("OPEN_TX3G"),
                extractTexts(replaceResolver.getCuesAtTimeUs(12_000_000L)));
    }

    @Test
    public void midMovieSwitchToSlowerFpsPreset25To23976HasZeroSubtitleBlackoutAndCapsBitmapMemory() throws Exception {
        long streamOffsetUs = 0L;
        int totalCues = 1950; // 65 minutes of dialogue (1 cue every 2s)
        List<TestCueStream.Item> items = new ArrayList<>(totalCues + 1);
        for (int i = 0; i < totalCues; i++) {
            items.add(TestCueStream.sample((long) i * 2_000_000L, i));
        }
        items.add(TestCueStream.eos());

        TestCueStream stream = new TestCueStream(items);
        SubtitleOffsetRenderersFactory.SubtitleOffsetState state =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        List<List<String>> emitted = new ArrayList<>();

        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> emitted.add(extractTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        state,
                        (startTimeUs, bytes, offset, length) -> {
                            int id = ByteBuffer.wrap(bytes, offset, length).getInt();
                            return new CuesWithTiming(
                                    Collections.singletonList(new Cue.Builder().setText("Line#" + id).build()),
                                    startTimeUs,
                                    1_500_000L);
                        });

        Format fmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();

        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{fmt}, stream,
                0L, false, false, 0L, streamOffsetUs, new MediaSource.MediaPeriodId("movie-65m"));
        renderer.start();

        // Watch movie normally at 1.0x scale all the way from 00:00 to 60:00 (3600s)
        for (long sec = 0; sec <= 3600; sec += 15) {
            renderer.render(sec * 1_000_000L, 0L);
        }
        assertEquals(Collections.singletonList("Line#1800"), emitted.get(emitted.size() - 1));

        // At 60:00.5 (3600.5s), user selects FPS preset 25 -> 23.976 (0.95904096),
        // jumping queryPositionUs backward by ~147.5 seconds to 3453.02s (inside Line#1726: 3452..3453.5s)!
        state.setScaleFactor(SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_25_TO_23976);
        renderer.render(3_600_500_000L, 0L);
        assertEquals("Switching to 25->23.976 FPS preset at 60:00 must render Line#1726 immediately with zero blackout",
                Collections.singletonList("Line#1726"), emitted.get(emitted.size() - 1));

        // Verify bitmap cues (PGS/VobSub/DVBSub) still enforce tight memory cap (MAX_BUFFERED_BITMAP_CUES = 80)
        SubtitleOffsetRenderersFactory.CueTimelineResolver bitmapResolver =
                new SubtitleOffsetRenderersFactory.CueTimelineResolver(false);
        Bitmap fakeBitmap = mock(Bitmap.class);
        for (int i = 0; i < 200; i++) {
            Cue bmpCue = new Cue.Builder().setBitmap(fakeBitmap).build();
            bitmapResolver.addCues(new CuesWithTiming(
                    Collections.singletonList(bmpCue), (long) i * 1_000_000L, 800_000L), (long) i * 1_000_000L);
        }
        assertTrue(bitmapResolver.hasBitmapCues());
        bitmapResolver.pruneOldCues(190_000_000L - 65_000_000L, 190_000_000L,
                SubtitleOffsetRenderersFactory.OffsetTextRenderer.MAX_BUFFERED_BITMAP_CUES);
        assertTrue("Bitmap cues must be strictly capped to prevent Blu-ray PGS OOM",
                bitmapResolver.size() <= SubtitleOffsetRenderersFactory.OffsetTextRenderer.MAX_BUFFERED_BITMAP_CUES);
    }

    @Test
    public void multiPeriodGaplessTransitionWithFpsScaleFactorDoesNotJumpOrBleedNextPeriodCues() throws Exception {
        long p0OffsetUs = 1_000_000_000L; // 1000s
        long p1OffsetUs = 1_600_000_000L; // 1600s (Period 0 duration = 600s)

        Map<Integer, CuesWithTiming> cueMap = new HashMap<>();
        // With scale = 25 / 23.976 (~1.0427083), at video pos 1586s (586s into P0):
        // queryPos = 1000 + 586 * 1.0427083 = 1611.027s!
        cueMap.put(1, new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("P0_EARLIER_STALE").build()),
                1_585_000_000L, 4_000_000L)); // 1585..1589s (already finished before 1586s at 1.0427x!)
        cueMap.put(2, new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("P0_TAIL_ACTIVE").build()),
                1_610_000_000L, 14_000_000L)); // 1610..1624s in subtitle clock -> active near end of P0!
        cueMap.put(3, new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("P1_OPENING").build()),
                1_601_000_000L, 5_000_000L)); // 1s into Period 1!

        TestCueStream p0Stream = new TestCueStream(Arrays.asList(
                TestCueStream.sample(585_000_000L, 1),
                TestCueStream.sample(610_000_000L, 2),
                TestCueStream.eos()
        ));
        TestCueStream p1Stream = new TestCueStream(Arrays.asList(
                TestCueStream.sample(1_000_000L, 3),
                TestCueStream.eos()
        ));

        SubtitleOffsetRenderersFactory.SubtitleOffsetState state =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        state.setScaleFactor(SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_23976_TO_25);

        List<List<String>> emitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> emitted.add(extractTexts(cueGroup.cues)),
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        state,
                        (startTimeUs, bytes, offset, length) -> {
                            CuesWithTiming t = cueMap.get(ByteBuffer.wrap(bytes, offset, length).getInt());
                            List<Cue> freshCues = new ArrayList<>(t.cues.size());
                            for (Cue c : t.cues) {
                                freshCues.add(new Cue.Builder().setText(c.text).build());
                            }
                            return new CuesWithTiming(freshCues, t.startTimeUs, t.durationUs);
                        });

        Format fmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();

        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{fmt}, p0Stream,
                p0OffsetUs + 580_000_000L, false, false,
                p0OffsetUs + 580_000_000L, p0OffsetUs, new MediaSource.MediaPeriodId("p0"));
        renderer.start();

        // At 1586s (14s before P0 ends), P0_TAIL_ACTIVE is on screen and p0Stream has hit EOS
        renderer.render(p0OffsetUs + 586_000_000L, 0L);
        assertTrue(renderer.hasReadStreamToEnd());
        assertEquals(Collections.singletonList("P0_TAIL_ACTIVE"), emitted.get(emitted.size() - 1));

        // ExoPlayer advances readingPeriod to Period 1 while playback is STILL at 1586s
        renderer.replaceStream(new Format[]{fmt}, p1Stream,
                p1OffsetUs, p1OffsetUs, new MediaSource.MediaPeriodId("p1"));

        // Render at 1587s: must NOT jump backward 25s to P0_EARLIER_STALE and must NOT bleed P1_OPENING!
        renderer.render(p0OffsetUs + 587_000_000L, 0L);
        assertEquals("Period 0 tail must keep Period 0 streamOffsetUs without bleeding Period 1 cues",
                Collections.singletonList("P0_TAIL_ACTIVE"), emitted.get(emitted.size() - 1));

        // Once playback crosses 1600s into Period 1 (at 1602s), Period 1's opening cue renders cleanly!
        renderer.render(p1OffsetUs + 2_000_000L, 0L);
        assertEquals(Collections.singletonList("P1_OPENING"), emitted.get(emitted.size() - 1));
    }

    @Test
    public void legacyOffsetDecoderSupportsScaleFactorAndLivePausedOffsetUpdates() throws Exception {
        long[] events = new long[]{10_000_000L, 14_000_000L}; // 10s .. 14s
        Subtitle legacySub = new Subtitle() {
            @Override
            public int getNextEventTimeIndex(long timeUs) {
                for (int i = 0; i < events.length; i++) {
                    if (events[i] > timeUs) return i;
                }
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
                    return Collections.singletonList(new Cue.Builder().setText("CEA608_LINE").build());
                }
                return Collections.emptyList();
            }
        };

        SubtitleOutputBuffer rawBuf = new SubtitleOutputBuffer() {
            @Override
            public void release() {
            }
        };
        rawBuf.setContent(0L, legacySub, 0L);

        SubtitleDecoder delegate = mock(SubtitleDecoder.class);
        when(delegate.dequeueOutputBuffer()).thenReturn(rawBuf, (SubtitleOutputBuffer) null);
        when(delegate.dequeueInputBuffer()).thenReturn((SubtitleInputBuffer) null);

        SubtitleDecoderFactory factory = new SubtitleDecoderFactory() {
            @Override
            public boolean supportsFormat(Format format) {
                return MimeTypes.APPLICATION_CEA608.equals(format.sampleMimeType);
            }

            @Override
            public SubtitleDecoder createDecoder(Format format) {
                return new SubtitleOffsetRenderersFactory.OffsetDecoder(delegate,
                        new SubtitleOffsetRenderersFactory.SubtitleOffsetState());
            }
        };

        SubtitleOffsetRenderersFactory.SubtitleOffsetState state =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        SubtitleOffsetRenderersFactory.OffsetDecoderFactory offsetFactory =
                new SubtitleOffsetRenderersFactory.OffsetDecoderFactory(
                        new SubtitleDecoderFactory() {
                            @Override
                            public boolean supportsFormat(Format format) {
                                return factory.supportsFormat(format);
                            }

                            @Override
                            public SubtitleDecoder createDecoder(Format format) {
                                return delegate;
                            }
                        }, state);

        List<List<String>> emitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cueGroup -> emitted.add(extractTexts(cueGroup.cues)),
                        null,
                        offsetFactory,
                        state);

        Format ceaFmt = new Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_CEA608).build();
        TestCueStream emptyStream = new TestCueStream(Collections.emptyList());

        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{ceaFmt}, emptyStream,
                0L, false, false, 0L, 0L, new MediaSource.MediaPeriodId("cea"));
        renderer.start();

        // At 11.0s with offset=0, scale=1.0 -> CEA608_LINE is active
        renderer.render(11_000_000L, 0L);
        assertEquals(Collections.singletonList("CEA608_LINE"), emitted.get(emitted.size() - 1));

        // While paused at 11.0s, user sets +3000ms delay (shifts cue to 13..17s) -> immediately clears at 11.0s!
        state.setOffsetMs(3_000L);
        renderer.render(11_000_000L, 0L);
        assertTrue("Live offset update on legacy CEA-608 must take effect immediately while paused",
                emitted.get(emitted.size() - 1).isEmpty());

        // User resets offset=0 and sets scaleFactor = 0.80 -> cue 10s..14s maps to 12.5s..17.5s, still empty at 11.0s, active at 13.0s!
        state.setOffsetMs(0L);
        state.setScaleFactor(0.80);
        renderer.render(13_000_000L, 0L);
        assertEquals(Collections.singletonList("CEA608_LINE"), emitted.get(emitted.size() - 1));
    }

    @Test
    public void liveSubtitleTranslatorPrefetchFallsBackToDeepSeekChatAndCachesPreferredVariant() throws Exception {
        Context mockCtx = createTestContext();
        new SettingsStore(mockCtx).setDeepSeekApiKey("sk-test-deepseek-key");

        AtomicInteger totalHttpCalls = new AtomicInteger(0);
        OkHttpClient mockHttp = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    totalHttpCalls.incrementAndGet();
                    Buffer buf = new Buffer();
                    if (chain.request().body() != null) {
                        chain.request().body().writeTo(buf);
                    }
                    String model;
                    try {
                        JSONObject reqJson = new JSONObject(buf.readUtf8());
                        model = reqJson.optString("model", "");
                    } catch (org.json.JSONException je) {
                        throw new java.io.IOException(je);
                    }
                    if (!LiveSubtitleTranslator.DEEPSEEK_CHAT_MODEL.equals(model)) {
                        return new Response.Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(404)
                                .message("Model Not Found")
                                .body(ResponseBody.create("{\"error\":\"unknown model\"}",
                                        MediaType.parse("application/json")))
                                .build();
                    }
                    String respJson = "{\"choices\":[{\"message\":{\"content\":\"اركض بسرعة!\"}}]}";
                    return new Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(ResponseBody.create(respJson, MediaType.parse("application/json")))
                            .build();
                })
                .build();

        LiveSubtitleTranslator.setHttpClientForTest(mockHttp);
        LiveSubtitleTranslator translator = new LiveSubtitleTranslator(mockCtx, "ep-fallback-test");
        try {
            translator.prefetch(Arrays.asList("Run quickly!", "Watch out ahead!"));
            long deadline = System.currentTimeMillis() + 3_000L;
            while (System.currentTimeMillis() < deadline
                    && (translator.getCachedForTest("Run quickly!") == null
                    || translator.getCachedForTest("Watch out ahead!") == null)) {
                Thread.sleep(20L);
            }
            assertEquals("اركض بسرعة!", translator.getCachedForTest("Run quickly!"));
            assertEquals("اركض بسرعة!", translator.getCachedForTest("Watch out ahead!"));
            assertEquals("Working fallback variant (deepseek-chat = index 3) must be remembered",
                    3, translator.preferredVariantIndexForTest());
            // Cue 1 took 4 attempts (variants 0,1,2 -> 404; variant 3 -> 200); Cue 2 must take ONLY 1 attempt!
            assertEquals("Remembering preferredVariantIndex must avoid repeating 404 round-trips on subsequent cues",
                    5, totalHttpCalls.get());
        } finally {
            translator.shutdown();
            LiveSubtitleTranslator.setHttpClientForTest(null);
        }
    }

    @Test
    public void playbackPrefsPersistsAndClearsEmbeddedSubtitleTrackPerSeries() throws Exception {
        Context mockCtx = createTestContext();

        Field inst = PlaybackPrefs.class.getDeclaredField("instance");
        inst.setAccessible(true);
        inst.set(null, null);
        try {
            PlaybackPrefs prefs = PlaybackPrefs.get(mockCtx);
            assertEquals("", prefs.embeddedSubTrackFor("series:dark"));

            prefs.setEmbeddedSubTrackFor("series:dark", "ar|arabic");
            prefs.setEmbeddedSubTrackFor("series:lost", PlaybackPrefs.EMB_SUB_OFF);

            assertEquals("ar|arabic", prefs.embeddedSubTrackFor("series:dark"));
            assertEquals(PlaybackPrefs.EMB_SUB_OFF, prefs.embeddedSubTrackFor("series:lost"));

            prefs.clearFor("series:dark");
            assertEquals("", prefs.embeddedSubTrackFor("series:dark"));
            assertEquals(PlaybackPrefs.EMB_SUB_OFF, prefs.embeddedSubTrackFor("series:lost"));
        } finally {
            inst.set(null, null);
        }
    }

    @Test
    public void liveAiCueGroupSessionPreservesInFlightTranslationAcrossEmptySilenceAtHighSpeedAndCachesForRewind() throws Exception {
        Context mockCtx = createTestContext();
        new SettingsStore(mockCtx).setDeepSeekApiKey("sk-test-live-speed");

        AtomicInteger httpCalls = new AtomicInteger(0);
        OkHttpClient mockHttp = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    httpCalls.incrementAndGet();
                    Buffer buf = new Buffer();
                    if (chain.request().body() != null) {
                        chain.request().body().writeTo(buf);
                    }
                    String prompt;
                    try {
                        JSONObject req = new JSONObject(buf.readUtf8());
                        prompt = req.getJSONArray("messages").getJSONObject(1).getString("content");
                    } catch (org.json.JSONException je) {
                        throw new java.io.IOException(je);
                    }
                    // Simulate realistic 80ms network latency while video plays at 3.0x speed
                    try {
                        Thread.sleep(80L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new java.io.IOException("interrupted", ie);
                    }
                    String ar = prompt.contains("Where is he?") ? "أين هو؟" : "خلف الباب!";
                    String resp = "{\"choices\":[{\"message\":{\"content\":\"" + ar + "\"}}]}";
                    return new Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(ResponseBody.create(resp, MediaType.parse("application/json")))
                            .build();
                })
                .build();

        LiveSubtitleTranslator.setHttpClientForTest(mockHttp);
        LiveSubtitleTranslator translator = new LiveSubtitleTranslator(mockCtx, "ep-3x-silence-test");
        try {
            List<String> displayed = Collections.synchronizedList(new ArrayList<>());
            LiveSubtitleTranslator.CueGroupSession session = new LiveSubtitleTranslator.CueGroupSession(
                    translator,
                    new LiveSubtitleTranslator.CueGroupDisplayListener() {
                        @Override
                        public void onDisplayText(String text) {
                            displayed.add(text);
                        }

                        @Override
                        public void onTranslationError(String message, boolean fatalAuthError) {
                            fail("Unexpected Live AI error: " + message);
                        }
                    });

            // 1) Cue 1 arrives at 3.0x speed -> gen = 1
            session.onCueTexts(Collections.singletonList("Where is he?"));
            assertEquals(1L, session.translateGenerationForTest());
            Thread.sleep(15L); // HTTP #1 is still in flight!

            // 2) Inter-cue empty CueGroup arrives -> MUST NOT increment translateGen!
            session.onCueTexts(Collections.emptyList());
            assertEquals("Empty inter-cue CueGroup must not advance translateGen",
                    1L, session.translateGenerationForTest());
            assertEquals("", displayed.get(displayed.size() - 1));
            Thread.sleep(15L);

            // 3) Cue 2 arrives -> gen = 2 -> keepCutoff = 1 -> HTTP #1 (gen=1) MUST stay alive and cache!
            session.onCueTexts(Collections.singletonList("Behind the door!"));
            assertEquals(2L, session.translateGenerationForTest());

            long deadline = System.currentTimeMillis() + 3_000L;
            while (System.currentTimeMillis() < deadline
                    && (translator.getCachedForTest("Where is he?") == null
                    || translator.getCachedForTest("Behind the door!") == null
                    || !"خلف الباب!".equals(displayed.get(displayed.size() - 1)))) {
                Thread.sleep(20L);
            }

            assertEquals("Cue 1 in-flight HTTP call must finish and cache despite empty silence + Cue 2",
                    "أين هو؟", translator.getCachedForTest("Where is he?"));
            assertEquals("خلف الباب!", translator.getCachedForTest("Behind the door!"));
            assertEquals("خلف الباب!", displayed.get(displayed.size() - 1));

            // 4) User rewinds -10s back to Cue 1 -> instant 0ms cache hit with ZERO new HTTP calls!
            int callsBeforeRewind = httpCalls.get();
            session.onSeek();
            assertEquals(0, translator.recentContextSizeForTest());
            session.onCueTexts(Collections.singletonList("Where is he?"));
            assertEquals("أين هو؟", displayed.get(displayed.size() - 1));
            assertEquals("Rewind to already-translated cue must hit cache with 0 extra HTTP requests",
                    callsBeforeRewind, httpCalls.get());
        } finally {
            translator.shutdown();
            LiveSubtitleTranslator.setHttpClientForTest(null);
        }
    }

    @Test
    public void liveAiCueGroupSessionHandlesOverlappingMergeCuesWithoutRevertingTranslatedLine() throws Exception {
        Context mockCtx = createTestContext();
        new SettingsStore(mockCtx).setDeepSeekApiKey("sk-test-merge-cues");

        AtomicInteger httpCalls = new AtomicInteger(0);
        OkHttpClient mockHttp = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    httpCalls.incrementAndGet();
                    Buffer buf = new Buffer();
                    if (chain.request().body() != null) {
                        chain.request().body().writeTo(buf);
                    }
                    String prompt;
                    try {
                        JSONObject req = new JSONObject(buf.readUtf8());
                        prompt = req.getJSONArray("messages").getJSONObject(1).getString("content");
                    } catch (org.json.JSONException je) {
                        throw new java.io.IOException(je);
                    }
                    String ar = prompt.contains("Watch out!") ? "احترس!" : "مرحباً يا سام!";
                    String resp = "{\"choices\":[{\"message\":{\"content\":\"" + ar + "\"}}]}";
                    return new Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(ResponseBody.create(resp, MediaType.parse("application/json")))
                            .build();
                })
                .build();

        LiveSubtitleTranslator.setHttpClientForTest(mockHttp);
        LiveSubtitleTranslator translator = new LiveSubtitleTranslator(mockCtx, "ep-merge-overlap");
        try {
            translator.putCacheForTest("Hello Sam!", "مرحباً يا سام!");

            List<String> displayed = Collections.synchronizedList(new ArrayList<>());
            LiveSubtitleTranslator.CueGroupSession session = new LiveSubtitleTranslator.CueGroupSession(
                    translator,
                    new LiveSubtitleTranslator.CueGroupDisplayListener() {
                        @Override
                        public void onDisplayText(String text) {
                            displayed.add(text);
                        }

                        @Override
                        public void onTranslationError(String message, boolean fatalAuthError) {
                            fail("Unexpected error: " + message);
                        }
                    });

            // 1) Cue A is active and already translated
            session.onCueTexts(Collections.singletonList("Hello Sam!"));
            assertEquals("مرحباً يا سام!", displayed.get(displayed.size() - 1));
            assertEquals(0, httpCalls.get());

            // 2) Overlapping MERGE Cue B arrives alongside Cue A: ["Hello Sam!", "Watch out!"]
            session.onCueTexts(Arrays.asList("Hello Sam!", "Watch out!"));
            // Immediate synchronous fallback MUST keep Cue A in Arabic instead of reverting to English!
            assertEquals("Overlapping MERGE cue must preserve already-translated sibling cue in Arabic",
                    "مرحباً يا سام!\nWatch out!", displayed.get(1));

            long deadline = System.currentTimeMillis() + 2_000L;
            while (System.currentTimeMillis() < deadline
                    && !"مرحباً يا سام!\nاحترس!".equals(displayed.get(displayed.size() - 1))) {
                Thread.sleep(20L);
            }
            assertEquals("مرحباً يا سام!\nاحترس!", displayed.get(displayed.size() - 1));
            int callsAfterOverlap = httpCalls.get();

            // 3) Cue A ends leaving ["Watch out!"] -> already individually cached, 0 extra HTTP calls!
            session.onCueTexts(Collections.singletonList("Watch out!"));
            assertEquals("احترس!", displayed.get(displayed.size() - 1));
            assertEquals(callsAfterOverlap, httpCalls.get());
        } finally {
            translator.shutdown();
            LiveSubtitleTranslator.setHttpClientForTest(null);
        }
    }

    @Test
    public void liveAiReasoningFallbackUsesExpandedMaxTokensAndSkipsEmptyReasoningToDeepSeekChat() throws Exception {
        JSONObject fastBody = LiveSubtitleTranslator.buildLiveRequestBodyWithModel(
                "deepseek-flash", "Hello!", null, true);
        assertEquals(LiveSubtitleTranslator.FAST_MAX_TOKENS, fastBody.getInt("max_tokens"));

        JSONObject reasoningBody = LiveSubtitleTranslator.buildLiveRequestBodyWithModel(
                LiveSubtitleTranslator.DEEPSEEK_FALLBACK_MODEL, "Hello!", null, false);
        assertEquals("Reasoning model fallback must allocate expanded max_tokens so reasoning never starves output",
                LiveSubtitleTranslator.REASONING_FALLBACK_MAX_TOKENS, reasoningBody.getInt("max_tokens"));

        Context mockCtx = createTestContext();
        new SettingsStore(mockCtx).setDeepSeekApiKey("sk-test-reasoning");
        OkHttpClient mockHttp = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    Buffer buf = new Buffer();
                    if (chain.request().body() != null) chain.request().body().writeTo(buf);
                    String model;
                    try {
                        model = new JSONObject(buf.readUtf8()).optString("model", "");
                    } catch (org.json.JSONException je) {
                        throw new java.io.IOException(je);
                    }
                    if ("deepseek-flash".equals(model)) {
                        return new Response.Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(404)
                                .message("Not Found")
                                .body(ResponseBody.create("{}", MediaType.parse("application/json")))
                                .build();
                    }
                    if (LiveSubtitleTranslator.DEEPSEEK_FALLBACK_MODEL.equals(model)) {
                        // Simulate reasoning model exhausting tokens and returning empty content
                        return new Response.Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body(ResponseBody.create("{\"choices\":[{\"message\":{\"content\":\"\"}}]}",
                                        MediaType.parse("application/json")))
                                .build();
                    }
                    return new Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(ResponseBody.create("{\"choices\":[{\"message\":{\"content\":\"مرحباً!\"}}]}",
                                    MediaType.parse("application/json")))
                            .build();
                })
                .build();

        LiveSubtitleTranslator.setHttpClientForTest(mockHttp);
        LiveSubtitleTranslator translator = new LiveSubtitleTranslator(mockCtx, "ep-empty-reasoning");
        try {
            translator.prefetch(Collections.singletonList("Hello!"));
            long deadline = System.currentTimeMillis() + 2_000L;
            while (System.currentTimeMillis() < deadline && translator.getCachedForTest("Hello!") == null) {
                Thread.sleep(20L);
            }
            assertEquals("مرحباً!", translator.getCachedForTest("Hello!"));
            assertEquals("Must fall past empty-output reasoning variant to deepseek-chat",
                    3, translator.preferredVariantIndexForTest());
        } finally {
            translator.shutdown();
            LiveSubtitleTranslator.setHttpClientForTest(null);
        }
    }

    @Test
    public void episodeSummaryClientStartsWithFastDeepSeekFlashAndFallsBackCleanly() throws Exception {
        List<String> triedModels = Collections.synchronizedList(new ArrayList<>());
        OkHttpClient mockHttp = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    Buffer buf = new Buffer();
                    if (chain.request().body() != null) chain.request().body().writeTo(buf);
                    String model;
                    try {
                        JSONObject req = new JSONObject(buf.readUtf8());
                        model = req.optString("model", "");
                        triedModels.add(model + ":" + req.has("thinking"));
                    } catch (org.json.JSONException je) {
                        throw new java.io.IOException(je);
                    }
                    if (!EpisodeSummaryClient.DEEPSEEK_CHAT_MODEL.equals(model)) {
                        return new Response.Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(404)
                                .message("Not Found")
                                .body(ResponseBody.create("{}", MediaType.parse("application/json")))
                                .build();
                    }
                    return new Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(ResponseBody.create("{\"choices\":[{\"message\":{\"content\":\"ملخص الحلقة بالعربية.\"}}]}",
                                    MediaType.parse("application/json")))
                            .build();
                })
                .build();

        EpisodeSummaryClient.resetPreferredVariantForTest();
        try {
            EpisodeSummaryClient client = new EpisodeSummaryClient(mockHttp);
            String out = client.callDeepSeek("sk-test", "sys", "usr");
            assertEquals("ملخص الحلقة بالعربية.", out);
            assertEquals("deepseek-flash:true", triedModels.get(0));
            assertEquals(4, EpisodeSummaryClient.preferredVariantIndexForTest());

            // Second call jumps straight to remembered deepseek-chat variant in 1 HTTP call!
            triedModels.clear();
            String out2 = client.callDeepSeek("sk-test", "sys", "usr2");
            assertEquals("ملخص الحلقة بالعربية.", out2);
            assertEquals(1, triedModels.size());
            assertEquals("deepseek-chat:false", triedModels.get(0));
        } finally {
            EpisodeSummaryClient.resetPreferredVariantForTest();
        }
    }

    @Test
    public void playerLoadControlPrioritizesTimeOverSizeAndContainerSubIdxCountsUnsupportedStreams() throws Exception {
        androidx.media3.exoplayer.DefaultLoadControl stdLoad = PlayerActivity.buildPlayerLoadControl(false);
        androidx.media3.exoplayer.DefaultLoadControl saverLoad = PlayerActivity.buildPlayerLoadControl(true);
        androidx.media3.exoplayer.DefaultLoadControl localLoad = PlayerActivity.buildPlayerLoadControl(false, true);

        Field prioField = androidx.media3.exoplayer.DefaultLoadControl.class
                .getDeclaredField("prioritizeTimeOverSizeThresholds");
        prioField.setAccessible(true);
        Field bytesField = androidx.media3.exoplayer.DefaultLoadControl.class
                .getDeclaredField("targetBufferBytesOverwrite");
        bytesField.setAccessible(true);

        assertFalse("Default LoadControl must enforce byte cap so high-bitrate 4K/8K streams cannot OOM the 512MB heap",
                prioField.getBoolean(stdLoad));
        assertFalse("Data Saver LoadControl must enforce byte cap",
                prioField.getBoolean(saverLoad));
        assertFalse("Local media LoadControl must enforce byte cap",
                prioField.getBoolean(localLoad));
        assertEquals(PlayerActivity.STANDARD_TARGET_BUFFER_BYTES, bytesField.getInt(stdLoad));
        assertEquals(PlayerActivity.DATA_SAVER_TARGET_BUFFER_BYTES, bytesField.getInt(saverLoad));
        assertEquals(PlayerActivity.LOCAL_TARGET_BUFFER_BYTES, bytesField.getInt(localLoad));

        // Build Tracks where container stream #0 is an unsupported text track (text/x-unknown), external sidecar is present, and container stream #1 is English SubRip
        Format unsupportedSub0 = new Format.Builder()
                .setId("mkv-sub-0")
                .setSampleMimeType(MimeTypes.TEXT_UNKNOWN)
                .build();
        Format externalSub = new Format.Builder()
                .setId("myplyr_ext_sub")
                .setLabel("sub.srt")
                .setSampleMimeType(MimeTypes.TEXT_VTT)
                .build();
        Format englishSub1 = new Format.Builder()
                .setId("mkv-sub-1")
                .setLanguage("en")
                .setSampleMimeType(MimeTypes.APPLICATION_SUBRIP)
                .build();

        androidx.media3.common.Tracks tracks = new androidx.media3.common.Tracks(Arrays.asList(
                new androidx.media3.common.Tracks.Group(
                        new androidx.media3.common.TrackGroup("g0", unsupportedSub0),
                        false,
                        new int[]{C.FORMAT_UNSUPPORTED_SUBTYPE},
                        new boolean[]{false}),
                new androidx.media3.common.Tracks.Group(
                        new androidx.media3.common.TrackGroup("gExt", externalSub),
                        false,
                        new int[]{C.FORMAT_HANDLED},
                        new boolean[]{false}),
                new androidx.media3.common.Tracks.Group(
                        new androidx.media3.common.TrackGroup("g1", englishSub1),
                        false,
                        new int[]{C.FORMAT_HANDLED},
                        new boolean[]{true})
        ));

        int streamIdx = PlayerActivity.findBestEmbeddedTextStreamIndex(tracks, true, "sub.srt");
        assertEquals("FFmpeg -map 0:s:<idx> must count unsupported container subtitle streams while ignoring external tracks",
                1, streamIdx);
    }

    @Test
    public void mediaItemPreservesExternalSubtitleAndSubtitleTextUtilKeepsHlsXTimestampMap() throws Exception {
        // 1) External subtitle preserved in MediaItem builder for direct-URL retry & Cast local resume
        android.net.Uri mockVideoUri = mock(android.net.Uri.class);
        android.net.Uri mockSubUri = mock(android.net.Uri.class);
        MediaItem rebuilt = PlayerActivity.buildMediaItemWithExternalSubtitle(
                mockVideoUri,
                mockSubUri,
                "text/vtt",
                "Arabic.Sub.srt");
        assertNotNull(rebuilt.localConfiguration);
        assertEquals(1, rebuilt.localConfiguration.subtitleConfigurations.size());
        assertEquals("myplyr_ext_sub", rebuilt.localConfiguration.subtitleConfigurations.get(0).id);
        assertEquals("Arabic.Sub.srt", rebuilt.localConfiguration.subtitleConfigurations.get(0).label);

        // 2) HLS WebVTT X-TIMESTAMP-MAP header preserved intact across offset shifts & idempotent calls
        String hlsVtt = "WEBVTT\r\n"
                + "X-TIMESTAMP-MAP=MPEGTS:900000,LOCAL:00:00:00.000\r\n"
                + "\r\n"
                + "00:00:02.000 --> 00:00:05.000\r\n"
                + "مرحباً من بث HLS\r\n";
        String shifted = SubtitleTextUtil.toWebVtt(hlsVtt, 1500L);
        assertTrue("X-TIMESTAMP-MAP must be preserved in WebVTT header",
                shifted.startsWith("WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:900000,LOCAL:00:00:00.000\n\n"));
        assertTrue(shifted.contains("00:00:03.500 --> 00:00:06.500"));
        assertTrue(shifted.contains("مرحباً من بث HLS"));

        String roundTrip = SubtitleTextUtil.toWebVtt(shifted, 0L);
        assertEquals(shifted, roundTrip);
    }

    @Test
    public void autoSubtitleControllerPreservesAssExtensionDisplaysFpsAndSkipsWebVttConversionOnAss() throws Exception {
        // 1) FPS badge displayed cleanly when fps > 0
        AutoSubtitleController.SubtitleItem item23976 = new AutoSubtitleController.SubtitleItem(
                10L, "Movie.2024.BluRay", "Movie.2024.ass", "ar", 500, 9.0,
                true, false, false, true, false, 23.976);
        String label = AutoSubtitleController.formatItemLabel(item23976);
        assertTrue("Picker label must display FPS when provided by OpenSubtitles",
                label.contains("23.976fps"));
        assertEquals("Movie.2024.ass", item23976.fileName);

        AutoSubtitleController.SubtitleItem item25 = new AutoSubtitleController.SubtitleItem(
                11L, "Movie.PAL", "Movie.PAL.srt", "ar", 100, 8.0,
                false, false, false, false, false, 25.0);
        assertTrue(AutoSubtitleController.formatItemLabel(item25).contains("25fps"));

        // 2) Extension resolution preserves .ass, .ssa, .vtt, .srt from filename, URL, or content
        assertEquals(".ass", AutoSubtitleController.resolveSubtitleExtension(
                "Episode01.ass", "", "https://dl.opensubtitles.com/download/abc", ""));
        assertEquals(".ssa", AutoSubtitleController.resolveSubtitleExtension(
                "", "Episode01.ssa", "https://dl.opensubtitles.com/download/abc", ""));
        assertEquals(".vtt", AutoSubtitleController.resolveSubtitleExtension(
                "", "", "https://dl.opensubtitles.com/download/sub.vtt?token=123", ""));
        String sampleAss = "[Script Info]\nTitle: Anime\n[V4+ Styles]\n[Events]\nDialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,Hello\n";
        assertEquals(".ass", AutoSubtitleController.resolveSubtitleExtension(
                "", "", "https://dl.opensubtitles.com/download/opaque", sampleAss));

        // 3) convertSrtToWebVtt returns null on .ass/.ssa (and misnamed ASS content) instead of 0-cue WebVTT
        java.io.File cacheDir = tempFolder.newFolder("ass_cache");
        java.io.File assFile = new java.io.File(cacheDir, "anime.ass");
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(assFile)) {
            fos.write(sampleAss.getBytes( java.nio.charset.StandardCharsets.UTF_8));
        }
        assertNull("convertSrtToWebVtt must not mangle .ass files into empty WebVTT",
                AutoSubtitleController.convertSrtToWebVtt(assFile, cacheDir, 77L));

        java.io.File misnamedAss = new java.io.File(cacheDir, "misnamed.srt");
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(misnamedAss)) {
            fos.write(sampleAss.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        assertNull("convertSrtToWebVtt must detect ASS content even if file had .srt extension",
                AutoSubtitleController.convertSrtToWebVtt(misnamedAss, cacheDir, 78L));

        // 4) SavedSubtitleStore preserves .ass extension and name suffix
        Context mockCtx = createTestContext();
        Field inst = SavedSubtitleStore.class.getDeclaredField("instance");
        inst.setAccessible(true);
        inst.set(null, null);
        try {
            SavedSubtitleStore savedStore = SavedSubtitleStore.get(mockCtx);
            java.io.File persisted = savedStore.saveFromFile("ep:anime:s1e1", assFile, "Anime.S01E01");
            assertNotNull(persisted);
            assertTrue("SavedSubtitleStore must persist ASS file with .ass extension",
                    persisted.getName().endsWith(".ass"));
            SavedSubtitleStore.SavedEntry entry = savedStore.get("ep:anime:s1e1");
            assertNotNull(entry);
            assertTrue(SubtitleTextUtil.isAssName(entry.name));
        } finally {
            inst.set(null, null);
        }
    }

    @Test
    public void videoCompressorMapsSubtitlesToMovTextAndSupportsFallbackWithoutSubtitles() {
        List<String> withSubs = VideoCompressor.buildCommand(
                new java.io.File("/app/lib/libffmpeg.so"),
                new java.io.File("/sdcard/in.mkv"),
                new java.io.File("/sdcard/out.mp4"),
                480);
        assertTrue("Primary compression command must map optional subtitle streams 0:s?",
                withSubs.contains("0:s?"));
        assertTrue("Primary compression command must transcode text subtitles to mov_text",
                withSubs.contains("mov_text"));

        List<String> fallbackNoSubs = VideoCompressor.buildCommand(
                new java.io.File("/app/lib/libffmpeg.so"),
                new java.io.File("/sdcard/in.mkv"),
                new java.io.File("/sdcard/out.mp4"),
                480,
                false);
        assertFalse("Bitmap fallback command must omit 0:s? so PGS/VobSub MKVs still compress",
                fallbackNoSubs.contains("0:s?"));
        assertFalse(fallbackNoSubs.contains("mov_text"));
    }

    @Test
    public void syncManagerAndAutoDndDefaultToOptInFalseWhileKeepingLocalWatchStateWorking() throws Exception {
        Context mockCtx = createTestContext();

        SettingsStore settings = new SettingsStore(mockCtx);
        assertFalse("System DND during playback must be opt-in (false by default)",
                settings.isAutoDndEnabled());
        settings.setAutoDndEnabled(true);
        assertTrue(settings.isAutoDndEnabled());

        SyncManager sync = new SyncManager(mockCtx);
        assertFalse("Firebase cloud sync must default to opt-in false", sync.isOn());

        // Local watched & resume position storage must still work seamlessly while cloud sync is off!
        sync.pushWatched("Dark", "2", "5");
        sync.pushPos("ep:dark:s2e5", 125_000L, 3_000_000L);
        assertTrue("Local episode watched mark must still save when cloud sync is off",
                sync.isWatched("Dark", "2", "5"));
        JSONObject posObj = sync.getPos("ep:dark:s2e5");
        assertNotNull("Local resume position must still save when cloud sync is off", posObj);
        assertEquals(125_000L, posObj.getLong("pos"));

        sync.setOn(true);
        assertTrue(sync.isOn());
    }

    @Test
    public void liveAiHighSpeedRapidBurstPreservesFallbackAndCachesAllFourCuesWhileSeekCancelsPreSeekCalls() throws Exception {
        Context mockCtx = createTestContext();
        new SettingsStore(mockCtx).setDeepSeekApiKey("sk-test-3x-burst");

        AtomicInteger httpCalls = new AtomicInteger(0);
        AtomicInteger cancelledCalls = new AtomicInteger(0);
        OkHttpClient mockHttp = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    httpCalls.incrementAndGet();
                    Buffer buf = new Buffer();
                    if (chain.request().body() != null) {
                        chain.request().body().writeTo(buf);
                    }
                    String model;
                    String prompt;
                    try {
                        JSONObject req = new JSONObject(buf.readUtf8());
                        model = req.optString("model", "");
                        prompt = req.getJSONArray("messages").getJSONObject(1).getString("content");
                    } catch (org.json.JSONException je) {
                        throw new java.io.IOException(je);
                    }
                    try {
                        // Simulate realistic latency where next cue arrives before fallback or completion finishes
                        Thread.sleep("deepseek-chat".equals(model) ? 110L : 40L);
                    } catch (InterruptedException ie) {
                        cancelledCalls.incrementAndGet();
                        Thread.currentThread().interrupt();
                        throw new java.io.IOException("cancelled", ie);
                    }
                    if (chain.call().isCanceled()) {
                        cancelledCalls.incrementAndGet();
                        throw new java.io.IOException("cancelled");
                    }
                    if (!LiveSubtitleTranslator.DEEPSEEK_CHAT_MODEL.equals(model)) {
                        return new Response.Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(404)
                                .message("Not Found")
                                .body(ResponseBody.create("{\"error\":\"no model\"}",
                                        MediaType.parse("application/json")))
                                .build();
                    }
                    String ar;
                    if (prompt.contains("Rapid line one")) ar = "سطر سريع ١";
                    else if (prompt.contains("Rapid line two")) ar = "سطر سريع ٢";
                    else if (prompt.contains("Rapid line three")) ar = "سطر سريع ٣";
                    else if (prompt.contains("Rapid line four")) ar = "سطر سريع ٤";
                    else ar = "مشهد قبل القفز";
                    String resp = "{\"choices\":[{\"message\":{\"content\":\"" + ar + "\"}}]}";
                    return new Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(ResponseBody.create(resp, MediaType.parse("application/json")))
                            .build();
                })
                .build();

        LiveSubtitleTranslator.setHttpClientForTest(mockHttp);
        LiveSubtitleTranslator translator = new LiveSubtitleTranslator(mockCtx, "ep-3x-four-cue-burst");
        try {
            List<String> displayed = Collections.synchronizedList(new ArrayList<>());
            LiveSubtitleTranslator.CueGroupSession session = new LiveSubtitleTranslator.CueGroupSession(
                    translator,
                    new LiveSubtitleTranslator.CueGroupDisplayListener() {
                        @Override
                        public void onDisplayText(String text) {
                            displayed.add(text);
                        }

                        @Override
                        public void onTranslationError(String message, boolean fatalAuthError) {
                            fail("Unexpected error during 3x burst: " + message);
                        }
                    });

            // Fire 4 consecutive cues 20ms apart (simulating 3.0x fast dialogue) while Cue 1 is still doing 404->200 fallback!
            session.onCueTexts(Collections.singletonList("Rapid line one"));
            Thread.sleep(20L);
            session.onCueTexts(Collections.emptyList());
            session.onCueTexts(Collections.singletonList("Rapid line two"));
            Thread.sleep(20L);
            session.onCueTexts(Collections.singletonList("Rapid line three"));
            Thread.sleep(20L);
            session.onCueTexts(Collections.singletonList("Rapid line four"));

            long deadline = System.currentTimeMillis() + 4_000L;
            while (System.currentTimeMillis() < deadline
                    && (translator.getCachedForTest("Rapid line one") == null
                    || translator.getCachedForTest("Rapid line two") == null
                    || translator.getCachedForTest("Rapid line three") == null
                    || translator.getCachedForTest("Rapid line four") == null
                    || !"سطر سريع ٤".equals(displayed.get(displayed.size() - 1)))) {
                Thread.sleep(20L);
            }

            assertEquals("Cue 1 fallback must not abort when Cue 2..4 arrive during 3x playback",
                    "سطر سريع ١", translator.getCachedForTest("Rapid line one"));
            assertEquals("سطر سريع ٢", translator.getCachedForTest("Rapid line two"));
            assertEquals("سطر سريع ٣", translator.getCachedForTest("Rapid line three"));
            assertEquals("سطر سريع ٤", translator.getCachedForTest("Rapid line four"));
            assertEquals("Working fallback variant must be remembered",
                    3, translator.preferredVariantIndexForTest());
            assertEquals("سطر سريع ٤", displayed.get(displayed.size() - 1));

            // Rewind -10s across all 4 cues -> 0 extra HTTP requests!
            int callsBeforeRewind = httpCalls.get();
            session.onSeek();
            for (String cue : Arrays.asList("Rapid line one", "Rapid line two", "Rapid line three", "Rapid line four")) {
                session.onCueTexts(Collections.singletonList(cue));
            }
            assertEquals("سطر سريع ٤", displayed.get(displayed.size() - 1));
            assertEquals("Rewinding across 3x burst cues must hit cache with 0 extra HTTP calls",
                    callsBeforeRewind, httpCalls.get());

            // True seek while a pre-seek line is in-flight MUST cancel the pre-seek call immediately
            session.onCueTexts(Collections.singletonList("Slow pre-seek scene line"));
            Thread.sleep(15L);
            session.onSeek();
            Thread.sleep(160L);
            assertNull("Pre-seek in-flight request must be cancelled on seek",
                    translator.getCachedForTest("Slow pre-seek scene line"));
        } finally {
            translator.shutdown();
            LiveSubtitleTranslator.setHttpClientForTest(null);
        }
    }

    @Test
    public void replaceModeEmbeddedSubtitlesDoNotStickOnFiveSecondDoubleTapSeekOrMultiSeekJump() {
        // 1) Default +5s double-tap seek from 10.5s -> 15.5s (skipping unbuffered 12.0s clear sample):
        //    previously 15.5s <= 10.0s + 8.0s left durationUs == TIME_UNSET forever!
        SubtitleOffsetRenderersFactory.CueTimelineResolver tx3gResolver =
                new SubtitleOffsetRenderersFactory.CueTimelineResolver(false);
        tx3gResolver.addCues(new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("EARLY_TX3G").build()),
                10_000_000L, C.TIME_UNSET), 10_500_000L);
        tx3gResolver.retainOnSeek(15_500_000L); // +5s double-tap seek!
        assertTrue("Unclosed REPLACE cue must expire after fallback cap instead of sticking until next dialogue at 60s",
                tx3gResolver.getCuesAtTimeUs(19_000_000L).isEmpty());

        // 2) Multi-seek session where resolver already holds a future cue at 280s (so 50s is NOT lastIdx):
        //    seeking from 50.5s -> 150.0s must still cap 50s so 150.0s renders clean silence!
        SubtitleOffsetRenderersFactory.CueTimelineResolver pgsResolver =
                new SubtitleOffsetRenderersFactory.CueTimelineResolver(false);
        pgsResolver.addCues(new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("SCENE_50S").build()),
                50_000_000L, C.TIME_UNSET), 50_500_000L);
        pgsResolver.addCues(new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("FUTURE_280S").build()),
                280_000_000L, C.TIME_UNSET), 50_500_000L);
        pgsResolver.retainOnSeek(150_000_000L);
        assertTrue("Intermediate unclosed REPLACE cue before seek target must not stick at 150s when future cues exist",
                pgsResolver.getCuesAtTimeUs(150_000_000L).isEmpty());
        assertEquals(Collections.singletonList("SCENE_50S"),
                extractTexts(pgsResolver.getCuesAtTimeUs(52_000_000L)));
    }

    @Test
    public void mixedPgsAndTextSubtitleMkvPreservesTextStreamsInVideoCompressorAndExtractor() {
        List<String> ffmpegDump = Arrays.asList(
                "Input #0, matroska,webm, from '/sdcard/Download/Movie.1080p.BluRay.mkv':",
                "  Stream #0:0: Video: hevc (Main 10), yuv420p10le(tv), 1920x1080, 23.98 fps",
                "  Stream #0:1(jpn): Audio: eac3, 48000 Hz, 5.1(side)",
                "  Stream #0:2(eng): Subtitle: hdmv_pgs_subtitle, 1920x1080",
                "  Stream #0:3[0x120](ara): Subtitle: subrip (default)",
                "  Stream #0:4(eng): Subtitle: ass",
                "  Stream #0:5(fre): Subtitle: dvd_subtitle, 720x576",
                "Stream mapping:",
                "  Stream #0:3 -> #0:2 (subrip (srt) -> mov_text (native))",
                "Output #0, mp4, to '/sdcard/Download/Movie.comp480.mp4':",
                "  Stream #0:2(ara): Subtitle: mov_text"
        );

        List<Integer> textOrdinals = EmbeddedSubtitleExtractor.parseTextSubtitleStreamOrdinals(ffmpegDump);
        // Subtitle ordinals in Input #0: 0=PGS, 1=subrip(ara), 2=ass(eng), 3=dvd_subtitle -> text ordinals = [1, 2]
        assertEquals("Must identify exact 0:s:<idx> ordinals of text subtitles and ignore bitmap + Output #0 lines",
                Arrays.asList(1, 2), textOrdinals);

        List<String> selectiveCmd = VideoCompressor.buildCommand(
                new java.io.File("/app/lib/libffmpeg.so"),
                new java.io.File("/sdcard/in.mkv"),
                new java.io.File("/sdcard/out.mp4"),
                480,
                true,
                textOrdinals);
        assertFalse("Selective mixed-MKV retry must not map wildcard 0:s? (which pulls in PGS)",
                selectiveCmd.contains("0:s?"));
        assertTrue("Selective mixed-MKV retry must map Arabic SubRip stream 0:s:1",
                selectiveCmd.contains("0:s:1"));
        assertTrue("Selective mixed-MKV retry must map ASS stream 0:s:2",
                selectiveCmd.contains("0:s:2"));
        assertTrue("Selective mixed-MKV retry must still transcode text streams to mov_text",
                selectiveCmd.contains("mov_text"));
    }

    @Test
    public void multiTouchPointerReanchorAndStandaloneMovieTrackScopeKey() {
        // 1) When pointer index 0 lifts during 2-finger pinch/pan, anchor switches cleanly to pointer index 1
        float[] anchorAfterP0Up = PlayerActivity.computeRemainingPointerAnchor(
                0, 2, 120.0f, 300.0f, 840.0f, 510.0f, 100.0f, 200.0f);
        assertEquals(840.0f, anchorAfterP0Up[0], 1e-4f);
        assertEquals(510.0f, anchorAfterP0Up[1], 1e-4f);

        // 2) When pointer index 1 lifts during 2-finger pinch/pan, anchor stays on pointer index 0
        float[] anchorAfterP1Up = PlayerActivity.computeRemainingPointerAnchor(
                1, 2, 120.0f, 300.0f, 840.0f, 510.0f, 100.0f, 200.0f);
        assertEquals(120.0f, anchorAfterP1Up[0], 1e-4f);
        assertEquals(300.0f, anchorAfterP1Up[1], 1e-4f);

        // 3) Series scope uses syncSeries; standalone movies/MKVs (syncSeries == null) fall back to media key
        assertEquals("Supernatural",
                PlayerActivity.resolveTrackPrefScopeKey("  Supernatural  ", "ep:supernatural:s1e5"));
        assertEquals("id:99",
                PlayerActivity.resolveTrackPrefScopeKey(null, "id:99"));
        assertEquals("url:file:///sdcard/Inception.mkv",
                PlayerActivity.resolveTrackPrefScopeKey("   ", "url:file:///sdcard/Inception.mkv"));
        assertEquals("", PlayerActivity.resolveTrackPrefScopeKey(null, null));
    }

    private Context createTestContext() throws Exception {
        Context mockCtx = mock(Context.class);
        when(mockCtx.getApplicationContext()).thenReturn(mockCtx);
        when(mockCtx.getFilesDir()).thenReturn(tempFolder.newFolder());
        Map<String, SharedPreferences> stores = new HashMap<>();
        when(mockCtx.getSharedPreferences(anyString(), anyInt())).thenAnswer(inv -> {
            String name = inv.getArgument(0);
            SharedPreferences sp = stores.get(name);
            if (sp == null) {
                sp = new com.myplyr.mobile.e2e.harness.InMemorySharedPreferences();
                stores.put(name, sp);
            }
            return sp;
        });
        return mockCtx;
    }

    private static List<String> extractTexts(List<Cue> cues) {
        List<String> out = new ArrayList<>(cues.size());
        for (Cue c : cues) {
            out.add(c.text != null ? c.text.toString() : "");
        }
        return out;
    }

    private static final class TestCueStream implements SampleStream {
        static final class Item {
            final long timeUs;
            final int id;
            final boolean eos;

            Item(long timeUs, int id, boolean eos) {
                this.timeUs = timeUs;
                this.id = id;
                this.eos = eos;
            }
        }

        static Item sample(long timeUs, int id) {
            return new Item(timeUs, id, false);
        }

        static Item eos() {
            return new Item(C.TIME_END_OF_SOURCE, -1, true);
        }

        private final List<Item> items;
        private int cursor = 0;

        TestCueStream(List<Item> items) {
            this.items = new ArrayList<>(items);
        }

        int cursorPosition() {
            return cursor;
        }

        void rewind() {
            cursor = 0;
        }

        void seekToIndex(int index) {
            cursor = Math.max(0, Math.min(items.size(), index));
        }

        /** يحاكي سلوك {@code SampleQueue.seekTo -> findSampleAfter} حيث تُتخطى العينات الأقدم من موضع القفز. */
        void seekLikeSampleQueue(long targetPeriodRelativeUs) {
            cursor = items.size();
            for (int i = 0; i < items.size(); i++) {
                Item it = items.get(i);
                if (it.eos || it.timeUs >= targetPeriodRelativeUs) {
                    cursor = i;
                    break;
                }
            }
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
