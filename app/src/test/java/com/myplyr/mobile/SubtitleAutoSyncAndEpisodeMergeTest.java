package com.myplyr.mobile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.provider.MediaStore;
import android.provider.OpenableColumns;

import com.myplyr.mobile.e2e.harness.InMemorySharedPreferences;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.AuxEffectInfo;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.exoplayer.RendererConfiguration;
import androidx.media3.common.text.Cue;
import androidx.media3.common.util.Clock;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.exoplayer.FormatHolder;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.SampleStream;
import androidx.media3.exoplayer.text.SubtitleDecoderFactory;
import androidx.media3.extractor.text.CuesWithTiming;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

/**
 * اختبارات شاملة لمحرك المزامنة التلقائية مع الصوت، وقفل الانحراف التدريجي ثنائي النقطة،
 * وحماية البحث العكسي في مسارات MP4/tx3g، والاستباق الديناميكي عند الإزاحة الكبيرة، ودمج الترجمة بالحلقة.
 */
public class SubtitleAutoSyncAndEpisodeMergeTest {

    @Test
    public void pcmSpeechTrackerDetectsRealVoiceBurstsAndIgnoresSilenceAndLowBassNoise() {
        SubtitleSyncEngine.SpeechActivityTracker tracker = new SubtitleSyncEngine.SpeechActivityTracker();
        int sampleRate = 48_000;
        int channels = 2;
        tracker.configure(sampleRate, channels, C.ENCODING_PCM_16BIT);

        long streamOffsetUs = 1_000_000_000L; // محاكاة streamOffset غير صفري في ExoPlayer

        // 0.0s .. 2.0s: صمت رقمي تام
        feedStereo16Segment(tracker, streamOffsetUs, 0L, 2_000_000L, sampleRate, 0.0, 0.0);
        assertEquals("Digital silence must never trigger speech onsets",
                0, tracker.getTotalRecordedOnsets());

        // 2.0s .. 4.0s: طنين باص منخفض التردد ومستمر (55Hz)
        feedStereo16Segment(tracker, streamOffsetUs, 2_000_000L, 2_000_000L, sampleRate, 55.0, 0.04);
        int afterBass = tracker.getTotalRecordedOnsets();

        // 3 جمل حوار واضحة عند 5.00s و 9.20s و 14.60s تتخللها فترات هدوء طبيعية
        feedStereo16Segment(tracker, streamOffsetUs, 4_000_000L, 1_000_000L, sampleRate, 0.0, 0.002);
        feedStereo16Segment(tracker, streamOffsetUs, 5_000_000L, 1_200_000L, sampleRate, 1100.0, 0.45);
        feedStereo16Segment(tracker, streamOffsetUs, 6_200_000L, 3_000_000L, sampleRate, 0.0, 0.002);
        feedStereo16Segment(tracker, streamOffsetUs, 9_200_000L, 1_100_000L, sampleRate, 1350.0, 0.50);
        feedStereo16Segment(tracker, streamOffsetUs, 10_300_000L, 4_300_000L, sampleRate, 0.0, 0.002);
        feedStereo16Segment(tracker, streamOffsetUs, 14_600_000L, 1_400_000L, sampleRate, 950.0, 0.48);

        SubtitleSyncEngine.OnsetSnapshot snap = tracker.getRecentOnsets(4_500_000L, 16_000_000L);
        assertTrue("Expected at least 3 speech onsets in [4.5s..16s], got " + snap.size() + " (afterBass=" + afterBass + ")",
                snap.size() >= 3);
        assertNearUs(5_000_000L, snap.mediaTimesUs[0], 100_000L);
        assertNearUs(9_200_000L, snap.mediaTimesUs[1], 100_000L);
        assertNearUs(14_600_000L, snap.mediaTimesUs[2], 100_000L);
    }

    @Test
    public void surround51CenterChannelDialogueIsDetectedCleanlyAndRejectedBuffersAreNotDoubleCounted() throws Exception {
        SubtitleSyncEngine.SpeechActivityTracker tracker = new SubtitleSyncEngine.SpeechActivityTracker();
        StubAudioSink stubSink = new StubAudioSink();
        SubtitleSyncEngine.SpeechTrackingAudioSink wrapped =
                new SubtitleSyncEngine.SpeechTrackingAudioSink(stubSink, tracker);

        Format surround51 = new Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setPcmEncoding(C.ENCODING_PCM_16BIT)
                .setSampleRate(48_000)
                .setChannelCount(6)
                .build();
        wrapped.configure(surround51, 0, null);
        wrapped.setOutputStreamOffsetUs(500_000_000L);

        // صمت 500ms لتأسيس أرضية الضجيج
        ByteBuffer quietBuf = buildSurround51CenterBuffer(48_000, 500_000L, 0.0, 0.001);
        stubSink.acceptNextBuffer = true;
        assertTrue(wrapped.handleBuffer(quietBuf, 500_000_000L, 1));

        // عينة كلام مرفوضة مؤقتاً لأن مخرج الصوت ممتلئ (handleBuffer == false) -> يجب ألا تُحتسب ولا يتغير position!
        ByteBuffer speechBuf = buildSurround51CenterBuffer(48_000, 600_000L, 1200.0, 0.55);
        int origPos = speechBuf.position();
        int origLimit = speechBuf.limit();
        stubSink.acceptNextBuffer = false;
        assertFalse(wrapped.handleBuffer(speechBuf, 502_000_000L, 1));
        assertEquals(origPos, speechBuf.position());
        assertEquals(origLimit, speechBuf.limit());
        assertEquals("Rejected audio buffer must not trigger speech onset", 0, tracker.getTotalRecordedOnsets());

        // المحاولة التالية تنجح (handleBuffer == true) عند الثانية 2.00s من الحلقة
        stubSink.acceptNextBuffer = true;
        assertTrue(wrapped.handleBuffer(speechBuf, 502_000_000L, 1));
        assertEquals("Caller buffer position must follow underlying AudioSink consumption", origLimit, speechBuf.position());

        SubtitleSyncEngine.OnsetSnapshot snap = tracker.getRecentOnsets(0L, 5_000_000L);
        assertEquals(1, snap.size());
        assertNearUs(2_000_000L, snap.mediaTimesUs[0], 100_000L);

        // flush (عند القفز داخل نفس الحلقة) يحافظ على البدايات المكتشفة، بينما reset (تغيير الحلقة) يمسحها
        wrapped.flush();
        assertEquals(1, tracker.getTotalRecordedOnsets());
        wrapped.reset();
        assertEquals(0, tracker.getTotalRecordedOnsets());
    }

    @Test
    public void voiceAutoSyncAlignsBothDelayedAndEarlySubtitlesAndHandlesEdgeCases() {
        long[] speechUs = new long[]{
                10_000_000L, 14_300_000L, 19_800_000L, 26_100_000L, 33_400_000L
        };
        float[] strengths = new float[]{1.2f, 1.5f, 1.1f, 1.6f, 1.4f};
        SubtitleSyncEngine.OnsetSnapshot onsets = new SubtitleSyncEngine.OnsetSnapshot(speechUs, strengths);

        // 1) الترجمة متأخرة بـ 2.40 ثانية عن الصوت (مكتوبة عند t + 2.40s -> تحتاج تقديم -2400ms)
        long[] lateCuesUs = new long[speechUs.length + 2];
        lateCuesUs[0] = 3_000_000L;
        for (int i = 0; i < speechUs.length; i++) {
            lateCuesUs[i + 1] = speechUs[i] + 2_400_000L;
        }
        lateCuesUs[speechUs.length + 1] = 48_000_000L;

        SubtitleSyncEngine.SpeechAlignmentResult lateRes = SubtitleSyncEngine.alignSubtitlesToSpeech(
                onsets, lateCuesUs, 35_000_000L, 0L, 1.0, 15_000L);
        assertTrue(lateRes.found);
        assertEquals(-2400.0, (double) lateRes.recommendedOffsetMs, 80.0);
        assertTrue(lateRes.matchedPairs >= 4);

        // تحقق أن تطبيق الإزاحة المستنتجة يجعل كل جملة تظهر بالضبط مع كلام الممثل!
        for (int i = 0; i < speechUs.length; i++) {
            long q = SubtitleOffsetRenderersFactory.scaledQueryPositionUs(
                    speechUs[i], 0L, lateRes.recommendedOffsetMs * 1000L, 1.0);
            assertNearUs(lateCuesUs[i + 1], q, 80_000L);
        }

        // 2) الترجمة سابقة بـ 3.15 ثانية قبل الصوت (مكتوبة عند t - 3.15s -> تحتاج تأخير +3150ms)
        long[] earlyCuesUs = new long[speechUs.length];
        for (int i = 0; i < speechUs.length; i++) {
            earlyCuesUs[i] = speechUs[i] - 3_150_000L;
        }
        SubtitleSyncEngine.SpeechAlignmentResult earlyRes = SubtitleSyncEngine.alignSubtitlesToSpeech(
                onsets, earlyCuesUs, 35_000_000L, 0L, 1.0, 15_000L);
        assertTrue(earlyRes.found);
        assertEquals(3150.0, (double) earlyRes.recommendedOffsetMs, 80.0);

        // 3) مدخلات فارغة -> تراجع آمن بدون استثناءات
        assertFalse(SubtitleSyncEngine.alignSubtitlesToSpeech(
                new SubtitleSyncEngine.OnsetSnapshot(new long[0], new float[0]),
                earlyCuesUs, 20_000_000L, 500L, 1.0, 15_000L).found);
        assertFalse(SubtitleSyncEngine.alignSubtitlesToSpeech(
                onsets, new long[0], 20_000_000L, 500L, 1.0, 15_000L).found);
    }

    @Test
    public void progressiveDriftLockSolvesSyncedAtStartAndTwoPointAnchorsToEndOfEpisode() {
        // السيناريو الواقعي تماماً: الحلقة متزامنة أولها (00:00)، وعند الدقيقة 20:00 (1200s) تأخرت الترجمة 51.25 ثانية
        // لأن الفيديو 25fps والترجمة 23.976fps!
        long pos20mUs = 1_200_000_000L;
        long manualFixAt20mMs = -51_250L; // المستخدم قدّم الترجمة -51.25s لتطابق الدقيقة 20:00

        SubtitleSyncEngine.DriftLockResult lock = SubtitleSyncEngine.solveFromStartAnchor(
                pos20mUs, 1.0, manualFixAt20mMs);
        assertTrue(lock.success);
        assertEquals(SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_23976_TO_25,
                lock.scaleFactor, 1e-5);
        assertEquals(0L, lock.offsetMs);

        // عند الدقيقة 45:00 (2700s — نهاية الحلقة!) كان الانحراف سيتفاقم إلى 115.3 ثانية،
        // لكن بعد القفل تصبح الجملة المكتوبة عند 2815.3125s معروضة بالضبط عند 2700.000s!
        long authoredCueAt45mUs = Math.round(2_700_000_000.0 * (25.0 / (24000.0 / 1001.0)));
        long queryAt45mUs = SubtitleOffsetRenderersFactory.scaledQueryPositionUs(
                2_700_000_000L, 0L, lock.offsetMs * 1000L, lock.scaleFactor);
        assertNearUs(authoredCueAt45mUs, queryAt45mUs, 15_000L);

        // اختبار نقطتي ارتكاز مع مقدمة قناة (2.5 ثانية عند الدقيقة 1:00) + انحراف FPS عند الدقيقة 21:00
        double trueScale = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_23976_TO_25;
        long introShiftUs = -2_500_000L;
        long t1Us = 60_000_000L;
        long q1Us = Math.round(t1Us * trueScale) - introShiftUs;
        long t2Us = 1_260_000_000L;
        long q2Us = Math.round(t2Us * trueScale) - introShiftUs;
        // عند t2 بضبط يدوي مؤقت (scale=1.0): q2 = t2 - curOffsetUs => curOffsetUs = t2 - q2
        long tempOffsetAtT2Ms = (t2Us - q2Us) / 1000L;

        SubtitleSyncEngine.DriftLockResult twoPoint = SubtitleSyncEngine.solveProgressiveDrift(
                t1Us, q1Us, t2Us, 1.0, tempOffsetAtT2Ms);
        assertTrue(twoPoint.success);
        assertEquals(trueScale, twoPoint.scaleFactor, 1e-5);
        assertNearUs(q1Us, SubtitleOffsetRenderersFactory.scaledQueryPositionUs(
                t1Us, 0L, twoPoint.offsetMs * 1000L, twoPoint.scaleFactor), 20_000L);
        assertNearUs(q2Us, SubtitleOffsetRenderersFactory.scaledQueryPositionUs(
                t2Us, 0L, twoPoint.offsetMs * 1000L, twoPoint.scaleFactor), 20_000L);

        // حماية المدة القصيرة جداً (< 30s) وحماية القيم الشاذة
        assertFalse(SubtitleSyncEngine.solveFromStartAnchor(10_000_000L, 1.0, -500L).success);
        assertFalse(SubtitleSyncEngine.solveFromStartAnchor(60_000_000L, 1.0, -40_000L).success);
    }

    @Test
    public void replaceModeBackwardSeekAndHoleSeekNeverLeakOpenEndedTx3gCues() {
        SubtitleOffsetRenderersFactory.CueTimelineResolver tx3g =
                new SubtitleOffsetRenderersFactory.CueTimelineResolver(false);

        // المستخدم شاهد عند الدقيقة 21:58 (عينة مفتوحة TIME_UNSET) ثم رجع للخلف إلى 05:00!
        tx3g.addCues(new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("LATE_21M58S").build()),
                1_318_000_000L, C.TIME_UNSET), 1_318_500_000L);
        tx3g.retainOnSeek(300_000_000L); // رجوع للخلف إلى 05:00

        // عند الوصول لاحقاً إلى الدقيقة 25:00 يجب ألا تكون عينة 21:58 عالقة على الشاشة!
        assertTrue("Backward seek must cap open-ended future REPLACE cues",
                tx3g.getCuesAtTimeUs(1_500_000_000L).isEmpty());

        // الآن تُضاف عينة مفتوحة عند 05:59 ثم يقفز المستخدم فوق فجوة غير محمّلة إلى 22:05، ثم يرجع إلى 14:00!
        tx3g.addCues(new CuesWithTiming(
                Collections.singletonList(new Cue.Builder().setText("EARLY_05M59S").build()),
                359_000_000L, C.TIME_UNSET), 359_500_000L);
        tx3g.retainOnSeek(1_325_000_000L); // قفز للأمام إلى 22:05 (حيث توجد عينة 21:58 بينهما!)
        assertTrue("Open-ended REPLACE cue before an unbuffered seek hole must not stick at 14:00",
                tx3g.getCuesAtTimeUs(840_000_000L).isEmpty());
    }

    @Test
    public void dynamicShiftedLookaheadPreventsSampleQueueStarvationWhenQueryLagsVideoClock() throws Exception {
        // 400 عينة ترجمة كثيفة (واحدة كل ثانية من 0s إلى 399s) مع إزاحة موجبة كبيرة (+45s) ومعامل تبطيء 25->23.976
        List<SimpleCueStream.Entry> entries = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            entries.add(new SimpleCueStream.Entry(i * 1_000_000L, i, false));
        }
        entries.add(new SimpleCueStream.Entry(C.TIME_END_OF_SOURCE, -1, true));

        SimpleCueStream stream = new SimpleCueStream(entries);
        SubtitleOffsetRenderersFactory.SubtitleOffsetState state =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        state.setOffsetMs(45_000L);
        state.setScaleFactor(SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_25_TO_23976);

        List<String> lastTexts = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cg -> {
                            lastTexts.clear();
                            for (Cue c : cg.cues) {
                                if (c.text != null) lastTexts.add(c.text.toString());
                            }
                        },
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        state,
                        (startTimeUs, bytes, offset, length) -> {
                            int id = ByteBuffer.wrap(bytes, offset, length).getInt();
                            return new CuesWithTiming(
                                    Collections.singletonList(new Cue.Builder().setText("C#" + id).build()),
                                    startTimeUs, 900_000L);
                        });

        Format fmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();
        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{fmt}, stream,
                0L, false, false, 0L, 0L, new MediaSource.MediaPeriodId("vod-shift"));
        renderer.start();

        // تشغيل عند الثانية 300s (حيث queryPositionUs ≈ 242.7s، متأخر بـ 57.3s خلف ساعة الفيديو 300s!)
        for (int tick = 0; tick < 4; tick++) {
            renderer.render(300_000_000L + tick * 50_000L, 0L);
        }

        // يقفز المستخدم +10s إلى 310.2s: SampleQueue.seekTo(310.2s) يتخطى كل العينات قبل 310s!
        // بفضل الاستباق الديناميكي المرتكز على max(positionUs, queryPositionUs)، العينة المطلوبة (~252s) محفوظة مسبقاً!
        long jumpPosUs = 310_200_000L;
        stream.seekLikeSampleQueue(jumpPosUs);
        renderer.resetPosition(jumpPosUs, true);
        renderer.render(jumpPosUs, 0L);

        long expectedQueryUs = SubtitleOffsetRenderersFactory.scaledQueryPositionUs(
                jumpPosUs, 0L, state.getOffsetUs(), state.getScaleFactor());
        int expectedId = (int) (expectedQueryUs / 1_000_000L);
        assertEquals(Collections.singletonList("C#" + expectedId), lastTexts);
    }

    @Test
    public void cleanSrtBakingAndMuxAndUrlExtractCommandsHandleSrtVttAssMp4AndMkv() {
        double scale = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_23976_TO_25;
        // عبارة عند 1042.708s بـ 23.976fps + إزاحة +2000ms => (1042708 + 2000) / 1.042708333 = 1001918ms (00:16:41,918)
        String vtt = "WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:90000,LOCAL:00:00:00.000\n\n"
                + "00:17:22.708 --> 00:17:25.708 align:middle\nمرحباً بالعالم\n";
        String bakedSrt = SubtitleTextUtil.toCleanSrt(vtt, scale, 2000L);
        assertTrue("Clean SRT must use standard comma timestamps and sequential numbering",
                bakedSrt.startsWith("1\n00:16:41,9"));
        assertTrue(bakedSrt.contains("مرحباً بالعالم"));
        assertFalse(bakedSrt.contains("WEBVTT"));
        assertFalse(bakedSrt.contains("align:middle"));

        // تحويل ASS إلى SRT نظيف مع حذف وسوم التنسيق وتطبيق السرعة والإزاحة
        String ass = "[Script Info]\nTitle: Test\n[V4+ Styles]\nStyle: Default\n[Events]\n"
                + "Dialogue: 0,0:00:10.00,0:00:13.00,Default,,0,0,0,,{\\an8}سطر أول\\Nسطر ثان\n";
        String assSrt = SubtitleTextUtil.toCleanSrt(ass, 1.0, -1500L);
        assertTrue(assSrt.contains("00:00:08,500 --> 00:00:11,500"));
        assertTrue(assSrt.contains("سطر أول\nسطر ثان"));
        assertFalse(assSrt.contains("{\\an8}"));

        // فحص أوامر دمج MP4 و MKV
        List<String> mp4Mux = SubtitleSyncEngine.buildMuxCommand(
                new File("/lib/libffmpeg.so"),
                new File("/sdcard/ep01.mp4"),
                new File("/cache/sub.srt"),
                new File("/sdcard/ep01.mux_tmp.mp4"),
                true);
        assertTrue(mp4Mux.contains("copy"));
        assertTrue(mp4Mux.contains("mov_text"));
        assertTrue(mp4Mux.contains("+faststart"));

        List<String> mkvMux = SubtitleSyncEngine.buildMuxCommand(
                new File("/lib/libffmpeg.so"),
                new File("/sdcard/ep01.mkv"),
                new File("/cache/sub.srt"),
                new File("/sdcard/ep01.mux_tmp.mkv"),
                false);
        assertTrue(mkvMux.contains("srt"));
        assertFalse(mkvMux.contains("+faststart"));

        // فحص استخراج الترجمة المدمجة من روابط VOD عبر HTTP مع الترويسات المخصصة
        assertTrue(EmbeddedSubtitleExtractor.isExtractableMediaUrl("https://cdn.example.com/series/ep1.mkv", false));
        assertFalse(EmbeddedSubtitleExtractor.isExtractableMediaUrl("https://cdn.example.com/live/ch1.ts", true));
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", "MyPlyr/7.19");
        List<String> httpExtract = EmbeddedSubtitleExtractor.buildExtractUrlCommand(
                new File("/lib/libffmpeg.so"),
                "https://cdn.example.com/series/ep1.mkv",
                headers,
                2,
                new File("/cache/out.srt"));
        assertTrue(httpExtract.contains("-reconnect"));
        assertTrue(httpExtract.contains("-headers"));
        assertTrue(httpExtract.contains("0:s:2"));
    }

    @Test
    public void quietBroadcastHumanVoiceWithConsonantRampAndPartialAudioTrackWritesAreDetectedAccurately() throws Exception {
        SubtitleSyncEngine.SpeechActivityTracker tracker = new SubtitleSyncEngine.SpeechActivityTracker();
        StubAudioSink stubSink = new StubAudioSink();
        SubtitleSyncEngine.SpeechTrackingAudioSink wrapped =
                new SubtitleSyncEngine.SpeechTrackingAudioSink(stubSink, tracker);

        Format stereo48k = new Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setPcmEncoding(C.ENCODING_PCM_16BIT)
                .setSampleRate(48_000)
                .setChannelCount(2)
                .build();
        wrapped.configure(stereo48k, 0, null);
        wrapped.setOutputStreamOffsetUs(0L);

        // 0.0s .. 1.0s: أرضية ضجيج غرفة طبيعية منخفضة (-58 dBFS)
        ByteBuffer roomNoise = buildHumanSpeechRampBuffer(48_000, 1_000_000L, 0L, 0L, 0.0012);
        stubSink.acceptNextBuffer = true;
        assertTrue(wrapped.handleBuffer(roomNoise, 0L, 1));

        // 1.0s .. 2.2s: صوت بشري واقعي بمستوى البث القياسي (-26 dBFS ≈ 0.048) وترددات صوتية 260Hz + 520Hz
        // مع تدرّج صامت->حرف ساكن->حرف علة خلال 80ms، وكتابة جزئية في AudioTrack (نصف المخزن المؤقت فقط في المحاولة الأولى!)
        ByteBuffer realisticVoice = buildHumanSpeechRampBuffer(48_000, 1_200_000L, 320_000L, 80_000L, 0.048);
        int halfBytes = (realisticVoice.remaining() / 8) * 4;
        stubSink.partialConsumeBytes = halfBytes; // يستهلك النصف ويعيد false كما يفعل DefaultAudioSink غير الحاجز!
        assertFalse(wrapped.handleBuffer(realisticVoice, 1_000_000L, 1));
        assertEquals(halfBytes, realisticVoice.position());

        // المحاولة الثانية تستهلك النصف المتبقي مع نفس presentationTimeUs الأصلي دون مضاعفة أو إزاحة خاطئة!
        stubSink.partialConsumeBytes = -1;
        stubSink.acceptNextBuffer = true;
        long secondCallPtsUs = 1_000_000L;
        assertTrue(wrapped.handleBuffer(realisticVoice, secondCallPtsUs, 1));

        SubtitleSyncEngine.OnsetSnapshot snap = tracker.getRecentOnsets(0L, 3_000_000L);
        assertEquals("Quiet -26 dBFS 260Hz/520Hz human voice with 80ms consonant ramp must be detected",
                1, snap.size());
        // بداية الكلام الحقيقية عند 1.00s + 0.32s = 1.32s (مع هامش التدرج 80ms => ~1.36s..1.40s)
        assertNearUs(1_360_000L, snap.mediaTimesUs[0], 110_000L);
    }

    @Test
    public void oneTapJointVoiceAndScaleSolverLocks51SecondMidEpisodeDriftAndRejectsRhythmicSongTies() {
        // 1) عند الدقيقة 20:00 (1200s): الفيديو 25fps والترجمة 23.976fps + مقدمة قناة -1.20s => فرق متراكم ~52.45 ثانية!
        double trueScale = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_23976_TO_25;
        long trueOffsetMs = -1200L;
        long[] actorSpeechUs = new long[]{
                1_168_000_000L, 1_173_400_000L, 1_179_900_000L, 1_187_200_000L, 1_195_600_000L
        };
        float[] strengths = new float[]{1.3f, 1.5f, 1.2f, 1.6f, 1.4f};
        SubtitleSyncEngine.OnsetSnapshot onsets = new SubtitleSyncEngine.OnsetSnapshot(actorSpeechUs, strengths);

        long[] cuesUs = new long[actorSpeechUs.length + 2];
        cuesUs[0] = 600_000_000L;
        for (int i = 0; i < actorSpeechUs.length; i++) {
            cuesUs[i + 1] = Math.round(actorSpeechUs[i] * trueScale) - (trueOffsetMs * 1000L);
        }
        cuesUs[actorSpeechUs.length + 1] = 1_800_000_000L;

        // بنقرة واحدة فقط ومن وضع البداية (scale=1.0, offset=0) يكشف كلاً من معامل 23.976->25 والإزاحة -1200ms!
        SubtitleSyncEngine.ScaleAndOffsetAlignmentResult joint =
                SubtitleSyncEngine.alignSubtitlesToSpeechAndScale(
                        onsets, cuesUs, 1_200_000_000L, 0L, 1.0,
                        SubtitleSyncEngine.DEFAULT_VOICE_SEARCH_LAG_MS);
        assertTrue("Joint 1-tap solver must lock 52.45s cumulative FPS drift at 20:00", joint.found);
        assertTrue(joint.scaleChanged);
        assertEquals(trueScale, joint.recommendedScaleFactor, 1e-5);
        assertEquals((double) trueOffsetMs, (double) joint.recommendedOffsetMs, 80.0);

        // 2) إيقاع موسيقي متكرر كل 2.00s بالضبط مقابل جمل منتظمة كل 2.00s يولّد قمم ارتباط متساوية => يُرفض بأمان!
        long[] rhythmicBeats = new long[]{10_000_000L, 12_000_000L, 14_000_000L, 16_000_000L};
        float[] beatStrengths = new float[]{1.0f, 1.0f, 1.0f, 1.0f};
        long[] periodicCues = new long[]{
                6_000_000L, 8_000_000L, 10_000_000L, 12_000_000L, 14_000_000L,
                16_000_000L, 18_000_000L, 20_000_000L, 22_000_000L
        };
        SubtitleSyncEngine.SpeechAlignmentResult songTie = SubtitleSyncEngine.alignSubtitlesToSpeech(
                new SubtitleSyncEngine.OnsetSnapshot(rhythmicBeats, beatStrengths),
                periodicCues, 17_000_000L, 0L, 1.0, 10_000L);
        assertFalse("Ambiguous periodic song beats with zero prominence must not shift subtitles", songTie.found);
    }

    @Test
    public void bufferedTimelineCompletenessBlocksPartialStreamOverwriteAndExportsMappedCompleteTimeline() throws Exception {
        // 1) بث سحابي متشابك لم يُحمّل منه سوى أول عبارتين (دون EOS) => غير مكتمل!
        List<SimpleCueStream.Entry> partialEntries = Arrays.asList(
                new SimpleCueStream.Entry(1_000_000L, 1, false),
                new SimpleCueStream.Entry(4_000_000L, 2, false)
        );
        SimpleCueStream partialStream = new SimpleCueStream(partialEntries);
        SubtitleOffsetRenderersFactory.SubtitleOffsetState partialState =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer r1 = createSimpleTestRenderer(partialState);
        Format embFmt = new Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();
        r1.init(0, PlayerId.UNSET, Clock.DEFAULT);
        r1.enable(RendererConfiguration.DEFAULT, new Format[]{embFmt}, partialStream,
                0L, false, false, 0L, 0L, new MediaSource.MediaPeriodId("remote-partial"));
        r1.start();
        r1.render(2_000_000L, 0L);
        assertEquals(2, partialState.getBufferedCueCount());
        assertFalse("Partial HTTP buffer without EOS must NEVER be marked complete",
                partialState.isBufferedTimelineComplete());

        // 2) قفز فوق فجوة غير محمّلة (من 00:02 إلى 25:00) ثم وصول EOS => يظل غير مكتمل لأن الوسط مفقود!
        List<SimpleCueStream.Entry> gappedEntries = Arrays.asList(
                new SimpleCueStream.Entry(1_000_000L, 1, false),
                new SimpleCueStream.Entry(600_000_000L, 2, false),
                new SimpleCueStream.Entry(1_505_000_000L, 3, false),
                new SimpleCueStream.Entry(C.TIME_END_OF_SOURCE, -1, true)
        );
        SimpleCueStream gappedStream = new SimpleCueStream(gappedEntries);
        gappedStream.maxReadableIndex = 1; // فقط العبارة الأولى محمّلة قبل القفز
        SubtitleOffsetRenderersFactory.SubtitleOffsetState gappedState =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer r2 = createSimpleTestRenderer(gappedState);
        r2.init(0, PlayerId.UNSET, Clock.DEFAULT);
        r2.enable(RendererConfiguration.DEFAULT, new Format[]{embFmt}, gappedStream,
                0L, false, false, 0L, 0L, new MediaSource.MediaPeriodId("remote-gapped"));
        r2.start();
        r2.render(1_000_000L, 0L);
        assertFalse(gappedState.isBufferedTimelineComplete());

        // المستخدم يقفز إلى 25:00 (1500s) فيتخطى العبارة الثانية عند 10:00 (600s) ثم يصل EOS!
        gappedStream.maxReadableIndex = gappedEntries.size();
        gappedStream.seekLikeSampleQueue(1_500_000_000L);
        r2.resetPosition(1_500_000_000L, true);
        r2.render(1_506_000_000L, 0L);
        assertFalse("Stream that skipped unbuffered middle cues on seek must NOT be marked complete at EOS",
                gappedState.isBufferedTimelineComplete());

        // 3) مسار مستنزف بالكامل من 00:00 إلى EOS دون اقتطاع => مكتمل + يدعم تحويل نصوص AI المترجمة!
        List<SimpleCueStream.Entry> fullEntries = Arrays.asList(
                new SimpleCueStream.Entry(2_000_000L, 10, false),
                new SimpleCueStream.Entry(6_000_000L, 20, false),
                new SimpleCueStream.Entry(C.TIME_END_OF_SOURCE, -1, true)
        );
        SimpleCueStream fullStream = new SimpleCueStream(fullEntries);
        SubtitleOffsetRenderersFactory.SubtitleOffsetState fullState =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer r3 = createSimpleTestRenderer(fullState);
        r3.init(0, PlayerId.UNSET, Clock.DEFAULT);
        r3.enable(RendererConfiguration.DEFAULT, new Format[]{embFmt}, fullStream,
                0L, false, false, 0L, 0L, new MediaSource.MediaPeriodId("full-complete"));
        r3.start();
        r3.render(2_500_000L, 0L);
        assertTrue("Stream drained cleanly from 00:00 to EOS must be marked complete",
                fullState.isBufferedTimelineComplete());
        String aiExported = fullState.exportBufferedCuesAsSrt(1.0, 0L,
                orig -> "C#10".equals(orig) ? "مرحباً" : ("C#20".equals(orig) ? "وداعاً" : null));
        assertTrue(aiExported.contains("مرحباً"));
        assertTrue(aiExported.contains("وداعاً"));
    }

    @Test
    public void farSeekToMinute25HasZeroSubtitleBlackoutOnExternalSidecarAndLaggingScaledStreams() throws Exception {
        // 1800 عبارة (30 دقيقة كاملة، عبارة كل ثانية) مع معامل 25->23.976 (تأخر ~61.5 ثانية عند الدقيقة 25:00!)
        List<SimpleCueStream.Entry> entries = new ArrayList<>(1802);
        for (int i = 0; i < 1800; i++) {
            entries.add(new SimpleCueStream.Entry(i * 1_000_000L, i, false));
        }
        entries.add(new SimpleCueStream.Entry(C.TIME_END_OF_SOURCE, -1, true));

        SimpleCueStream stream = new SimpleCueStream(entries);
        SubtitleOffsetRenderersFactory.SubtitleOffsetState state =
                new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
        state.setScaleFactor(SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_25_TO_23976);

        List<String> emitted = new ArrayList<>();
        SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer =
                new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                        cg -> {
                            emitted.clear();
                            for (Cue c : cg.cues) {
                                if (c.text != null) emitted.add(c.text.toString());
                            }
                        },
                        null,
                        SubtitleDecoderFactory.DEFAULT,
                        state,
                        (startTimeUs, bytes, offset, length) -> {
                            int id = ByteBuffer.wrap(bytes, offset, length).getInt();
                            return new CuesWithTiming(
                                    Collections.singletonList(new Cue.Builder().setText("C#" + id).build()),
                                    startTimeUs, 900_000L);
                        });

        Format extFmt = new Format.Builder()
                .setId("myplyr_ext_sub")
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                .build();
        renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
        renderer.enable(RendererConfiguration.DEFAULT, new Format[]{extFmt}, stream,
                0L, false, false, 0L, 0L, new MediaSource.MediaPeriodId("ext-30m"));
        renderer.start();

        // يبدأ التشغيل عند الدقيقة 01:00 ثم يقفز المستخدم مباشرة إلى الدقيقة 25:00 (1500s)!
        renderer.render(60_000_000L, 0L);
        long seekTargetUs = 1_500_000_000L;
        stream.seekLikeSampleQueue(seekTargetUs);
        renderer.resetPosition(seekTargetUs, true);
        renderer.render(seekTargetUs, 0L);

        long expectedQueryUs = SubtitleOffsetRenderersFactory.scaledQueryPositionUs(
                seekTargetUs, 0L, 0L, state.getScaleFactor());
        int expectedId = (int) (expectedQueryUs / 1_000_000L);
        assertEquals("Immediate post-seek render at 25:00 must emit exact cue (~1438s) with zero blackout",
                Collections.singletonList("C#" + expectedId), emitted);
    }

    @Test
    public void toCleanSrtGuaranteesMonotonicDtsForFfmpegMovTextAndMuxCommandProtectsCoverArtAndTsAudio() {
        // 1) تقديم سالب (-5000ms) يدفع أول عبارتين إلى ما قبل الصفر -> يجب حذفهما بدل إنتاج 00:00:00,000 مكررة تكسر mov_text!
        String earlySrt = "1\n00:00:01,000 --> 00:00:02,000\nمبكرة 1\n\n"
                + "2\n00:00:02,500 --> 00:00:04,000\nمبكرة 2\n\n"
                + "3\n00:00:08,000 --> 00:00:10,000\nصالحة\n";
        String cleanNeg = SubtitleTextUtil.toCleanSrt(earlySrt, 1.0, -5000L);
        assertFalse("Pre-zero cues must be dropped in clean SRT", cleanNeg.contains("مبكرة"));
        assertFalse(cleanNeg.contains("00:00:00,000 --> 00:00:00,000"));
        assertTrue(cleanNeg.startsWith("1\n00:00:03,000 --> 00:00:05,000\nصالحة"));

        // 2) ملف ASS غير مرتب زمنياً (لافتة عند الدقيقة 15:00 مكتوبة قبل حوار الدقيقة 00:05!) => يُفرز تصاعدياً لـ FFmpeg!
        String unsortedAss = "[Script Info]\nTitle: Anime\n[V4+ Styles]\nStyle: Default\n[Events]\n"
                + "Dialogue: 0,0:15:00.00,0:15:04.00,Sign,,0,0,0,,لافتة المتجر\n"
                + "Dialogue: 0,0:00:05.00,0:00:08.00,Default,,0,0,0,,أهلاً بك\n"
                + "Dialogue: 0,0:00:07.00,0:00:10.00,Default,,0,0,0,,تداخل حواري\n";
        String sortedSrt = SubtitleTextUtil.toCleanSrt(unsortedAss, 1.0, 0L);
        int idxHello = sortedSrt.indexOf("أهلاً بك");
        int idxOverlap = sortedSrt.indexOf("تداخل حواري");
        int idxSign = sortedSrt.indexOf("لافتة المتجر");
        assertTrue(idxHello > 0 && idxHello < idxOverlap && idxOverlap < idxSign);
        // التحقق من قصّ التداخل حتى لا تتجاوز نهاية الأولى بداية الثانية في mov_text
        assertTrue(sortedSrt.contains("00:00:05,000 --> 00:00:07,000"));

        // 3) التحقق من حماية 0:v:0 ضد صور الغلاف PNG، والاحتفاظ بمسارات 0:s? في MKV، وفلتر aac_adtstoasc لملفات .ts
        List<String> tsToMp4 = SubtitleSyncEngine.buildMuxCommand(
                new File("/lib/libffmpeg.so"),
                new File("/sdcard/Download/ep05.ts"),
                new File("/cache/sub.srt"),
                new File("/sdcard/Download/ep05.mux_tmp.mp4"),
                true);
        assertTrue(tsToMp4.contains("0:v:0"));
        assertFalse(tsToMp4.contains("0:v"));
        assertTrue(tsToMp4.contains("aac_adtstoasc"));

        List<String> mkvKeepSubs = SubtitleSyncEngine.buildMuxCommand(
                new File("/lib/libffmpeg.so"),
                new File("/sdcard/Download/ep05.mkv"),
                new File("/cache/sub.srt"),
                new File("/sdcard/Download/ep05.mux_tmp.mkv"),
                false);
        assertTrue(mkvKeepSubs.contains("0:v:0"));
        assertTrue(mkvKeepSubs.contains("0:s?"));
        assertTrue(mkvKeepSubs.contains("-c:s:0"));
        assertTrue(mkvKeepSubs.contains("-disposition:s:0"));
    }

    @Test
    public void savedSubtitleDownloadLookupAndBakedVideoMarkerPreventDoubleScaling() throws Exception {
        File tmpDir = new File(System.getProperty("java.io.tmpdir"),
                "myplyr_sub_sync_test_" + System.nanoTime());
        assertTrue(tmpDir.mkdirs());
        java.lang.reflect.Field savedInstField = SavedSubtitleStore.class.getDeclaredField("instance");
        savedInstField.setAccessible(true);
        Object prevSavedInst = savedInstField.get(null);

        java.lang.reflect.Field subInstField = SubtitleStore.class.getDeclaredField("instance");
        subInstField.setAccessible(true);
        Object prevSubInst = subInstField.get(null);

        try {
            savedInstField.set(null, null);
            subInstField.set(null, null);

            Map<String, InMemorySharedPreferences> prefsMap = new java.util.HashMap<>();
            Context ctx = mock(Context.class);
            when(ctx.getApplicationContext()).thenReturn(ctx);
            when(ctx.getFilesDir()).thenReturn(tmpDir);
            when(ctx.getSharedPreferences(anyString(), anyInt())).thenAnswer(inv -> {
                String name = inv.getArgument(0);
                return prefsMap.computeIfAbsent(name, k -> new InMemorySharedPreferences());
            });

            SavedSubtitleStore savedStore = SavedSubtitleStore.get(ctx);
            EpisodeTitleHelper.EpisodeDisplay ep = EpisodeTitleHelper.resolve(
                    "Severance S01E05", "Severance", "1", "5");
            String epKey = SavedSubtitleStore.buildKey(ep, "http://server1.example/series/55.mkv", 0L);
            File savedSrt = savedStore.saveFromText(
                    epKey,
                    "1\n00:00:02,000 --> 00:00:05,000\nسطر متزامن\n",
                    "Severance_S01E05_ar.srt");
            assertNotNull(savedSrt);
            assertTrue(savedSrt.exists());

            // عند تنزيل الحلقة لاحقاً حتى لو تغيّر رابط المرآة (server2)، يجد DownloadService الترجمة المحفوظة ويدمجها!
            SavedSubtitleStore.SavedEntry foundForDl = savedStore.findForDownload(
                    "Severance - S01E05", "Severance", "5", "http://server2.example/series/55.mkv", 0L);
            assertNotNull("DownloadService lookup must match saved episode subtitle across IPTV mirrors", foundForDl);
            assertEquals(savedSrt.getAbsolutePath(), foundForDl.file.getAbsolutePath());

            // حفظ معامل 1.000x صراحةً على الملف المحفوظ + علامة الفيديو المدمج يمنعان مضاعفة معامل المسلسل (1.0427^2)!
            SubtitleStore subStore = SubtitleStore.get(ctx);
            File seriesScaleFile = new File(tmpDir, "series_sub_scale_severance.offset");
            subStore.setScaleFactor(seriesScaleFile,
                    SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_23976_TO_25);
            subStore.setScaleFactor(savedSrt, 1.0);
            assertTrue(subStore.hasSavedScaleFactor(savedSrt));
            assertEquals(1.0, subStore.getScaleFactor(savedSrt), 1e-6);

            File muxedLocalVideo = new File(tmpDir, "Severance S01E05.mp4");
            assertFalse(subStore.hasVideoBakedSubtitle(muxedLocalVideo));
            subStore.markVideoHasBakedSubtitle(muxedLocalVideo);
            assertTrue("Muxed video marker must prevent series scale from double-scaling baked video",
                    subStore.hasVideoBakedSubtitle(muxedLocalVideo));
        } finally {
            savedInstField.set(null, prevSavedInst);
            subInstField.set(null, prevSubInst);
            File[] children = tmpDir.listFiles();
            if (children != null) {
                for (File c : children) {
                    if (c.isDirectory()) {
                        File[] sub = c.listFiles();
                        if (sub != null) {
                            for (File s : sub) s.delete();
                        }
                    }
                    c.delete();
                }
            }
            tmpDir.delete();
        }
    }

    @Test
    public void liveAiCachedMapperTransformsExtractedSrtVttAndAssPayloadsIncludingMultilineAndHtmlTags() {
        File tmpDir = new File(System.getProperty("java.io.tmpdir"),
                "myplyr_ai_mux_test_" + System.nanoTime());
        assertTrue(tmpDir.mkdirs());
        try {
            Map<String, InMemorySharedPreferences> prefsMap = new java.util.HashMap<>();
            Context ctx = mock(Context.class);
            when(ctx.getApplicationContext()).thenReturn(ctx);
            when(ctx.getFilesDir()).thenReturn(tmpDir);
            when(ctx.getSharedPreferences(anyString(), anyInt())).thenAnswer(inv -> {
                String name = inv.getArgument(0);
                return prefsMap.computeIfAbsent(name, k -> new InMemorySharedPreferences());
            });

            LiveSubtitleTranslator translator = new LiveSubtitleTranslator(ctx, "iptv:ep:991");
            translator.putCacheForTest("Where is everyone?", "أين الجميع؟");
            translator.putCacheForTest("Wait for me!", "انتظروني!");
            translator.putCacheForTest("First speaker.", "المتحدث الأول.");
            translator.putCacheForTest("Second speaker.", "المتحدث الثاني.");

            String extractedFfmpegSrt =
                    "1\n00:00:02,000 --> 00:00:04,500\n<i>Where is everyone?</i>\n\n"
                    + "2\n00:00:06,000 --> 00:00:08,500\n<font color=\"#ffffff\">First speaker.</font>\nSecond speaker.\n\n"
                    + "3\n00:00:10,000 --> 00:00:12,500\nUncached line later in episode.\n";

            String mappedSrt = SubtitleTextUtil.toCleanSrt(
                    extractedFfmpegSrt, 1.0, -500L, translator::getCached);

            assertTrue("HTML-wrapped cached cue must map to Arabic", mappedSrt.contains("أين الجميع؟"));
            assertFalse(mappedSrt.contains("Where is everyone?"));
            assertTrue("Split multi-line cues cached separately must map line-by-line",
                    mappedSrt.contains("المتحدث الأول.\nالمتحدث الثاني."));
            assertTrue("Uncached future cues must remain intact without data loss",
                    mappedSrt.contains("Uncached line later in episode."));
            assertTrue("Offset -500ms must also be baked cleanly",
                    mappedSrt.contains("00:00:01,500 --> 00:00:04,000"));

            String assInput = "[Script Info]\nTitle: Ep\n[V4+ Styles]\nStyle: Default\n[Events]\n"
                    + "Dialogue: 0,0:00:05.00,0:00:07.50,Default,,0,0,0,,{\\i1}Wait for me!{\\i0}\n";
            String mappedAss = SubtitleTextUtil.toCleanSrt(assInput, 1.0, 0L, translator::getCached);
            assertTrue(mappedAss.contains("انتظروني!"));
            assertFalse(mappedAss.contains("Wait for me!"));

            translator.shutdown();
        } finally {
            File[] children = tmpDir.listFiles();
            if (children != null) {
                for (File c : children) {
                    if (c.isDirectory()) {
                        File[] sub = c.listFiles();
                        if (sub != null) {
                            for (File s : sub) s.delete();
                        }
                    }
                    c.delete();
                }
            }
            tmpDir.delete();
        }
    }

    @Test
    public void scopedStorageFuseWriteProbeSelectsAppFallbackDirWhenPrimaryDirBlocksFileCreationAndHandlesTargetCollisions() throws Exception {
        File rootTmp = new File(System.getProperty("java.io.tmpdir"),
                "myplyr_fuse_probe_" + System.nanoTime());
        File fallbackDir = new File(rootTmp, "MyPlyr");
        assertTrue(fallbackDir.mkdirs());

        // محاكاة مجلد خارجي يعيد canWrite() == true على مستوى POSIX لكن نواة FUSE في Android 11–14 ترفض إنشاء الملفات بداخله
        File fakeBlockedFile = new File(rootTmp, "foreign_collection_blocker");
        try ( java.io.FileOutputStream fos = new java.io.FileOutputStream(fakeBlockedFile) ) {
            fos.write(42);
        }
        File posixLyingDir = new File(fakeBlockedFile, "subdir_blocked_by_fuse") {
            @Override
            public boolean canWrite() {
                return true;
            }
        };

        try {
            assertTrue("Simulated FUSE folder reports POSIX canWrite()==true", posixLyingDir.canWrite());
            assertFalse("Real file-creation probe must catch FUSE EACCES/ENOTDIR block",
                    SubtitleSyncEngine.canActuallyCreateFileInDir(posixLyingDir));
            assertTrue(SubtitleSyncEngine.canActuallyCreateFileInDir(fallbackDir));

            File selected = SubtitleSyncEngine.selectPrimaryMuxWorkDir(posixLyingDir, fallbackDir);
            assertEquals("Mux engine must skip FUSE-blocked videoDir and select app-writable fallbackDir",
                    fallbackDir.getAbsolutePath(), selected != null ? selected.getAbsolutePath() : "");

            // محاكاة ملف قديم في المجلد الاحتياطي بملكية UID سابق يرفض الحذف تحت Scoped Storage
            File lockedExisting = new File(fallbackDir, "Ep01 (مدمج).mp4");
            try ( java.io.FileOutputStream fos = new java.io.FileOutputStream(lockedExisting) ) {
                fos.write(99);
            }
            File unremovableDir = new File(fallbackDir.getAbsolutePath()) {
                // نختبر مباشرة سلوك التصادم عندما يبقى الملف الأول موجوداً على القرص
            };
            assertNotNull(unremovableDir);
            File normalTarget = SubtitleSyncEngine.resolveCollisionFreeTarget(fallbackDir, "Ep01 (مدمج)", ".mp4");
            assertEquals("Deletable target reuses clean primary name",
                    new File(fallbackDir, "Ep01 (مدمج).mp4").getAbsolutePath(),
                    normalTarget.getAbsolutePath());

            // إذا كان الهدف عبارة عن مجلد فرعي غير فارغ لا يمكن لـ delete() إزالته، يختار اللاحقة (2) تلقائياً دون فشل!
            File undeletableCollision = new File(fallbackDir, "Ep02 (مدمج).mp4");
            assertTrue(undeletableCollision.mkdirs());
            try ( java.io.FileOutputStream inner = new File(undeletableCollision, "lock").exists()
                    ? null : new java.io.FileOutputStream(new File(undeletableCollision, "lock")) ) {
                if (inner != null) inner.write(1);
            }
            File collisionSafe = SubtitleSyncEngine.resolveCollisionFreeTarget(fallbackDir, "Ep02 (مدمج)", ".mp4");
            assertEquals(new File(fallbackDir, "Ep02 (مدمج) (2).mp4").getAbsolutePath(),
                    collisionSafe.getAbsolutePath());
        } finally {
            deleteRecursivelyForTest(rootTmp);
        }
    }

    @Test
    public void ytdlpSubtitleFlagsAndPostCompressionOrdinalFallbackProtectSocialDownloadsAndShiftedStreams() {
        // 1) التحميل الصوتي فقط أو التحميل المزوّد بملف ترجمة متزامن مسبقاً لا يمرر --embed-subs
        assertTrue(DownloadService.buildSafeSubtitleYtdlpOptions(true, false, false, "https://youtu.be/abc").isEmpty());
        assertTrue(DownloadService.buildSafeSubtitleYtdlpOptions(false, true, false, "http://iptv.local/ep1.mkv").isEmpty());

        // 2) التحميل العادي يفلتر اللغات (عربي/إنجليزي بدون live_chat) ويحوّل الصيغ إلى srt لتفادي أخطاء mov_text و429
        List<String> vodOpts = DownloadService.buildSafeSubtitleYtdlpOptions(
                false, false, false, "https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        assertTrue(vodOpts.contains("--embed-subs"));
        assertTrue(vodOpts.contains("--convert-subs"));
        assertTrue(vodOpts.contains("srt"));
        assertTrue(vodOpts.contains("--sub-langs"));
        assertFalse("Must NEVER request --sub-langs all (triggers YouTube HTTP 429)", vodOpts.contains("all"));
        assertTrue(vodOpts.contains(DownloadService.SAFE_YTDLP_SUB_LANGS));
        assertTrue(DownloadService.SAFE_YTDLP_SUB_LANGS.contains("-live_chat"));

        // 3) عند إعادة المحاولة على منصات التواصل، نتخطى تضمين الترجمة حتى لا يفشل تنزيل الفيديو بسبب مسار معطوب
        assertTrue(DownloadService.buildSafeSubtitleYtdlpOptions(
                false, false, true, "https://www.youtube.com/watch?v=dQw4w9WgXcQ").isEmpty());
        assertFalse("VOD/IPTV retry still keeps safe subtitle options",
                DownloadService.buildSafeSubtitleYtdlpOptions(
                        false, false, true, "http://cdn.iptv-server.org:8080/series/u/p/101.mkv").isEmpty());

        // 4) انزياح رقم المسار النصي من 0:s:1 إلى 0:s:0 بعد حذف VideoCompressor لمسار PGS الصوري 0:s:0
        List<String> compressedMp4Probe = Arrays.asList(
                "Input #0, mov,mp4,m4a,3gp,3g2,mj2, from '/sdcard/Download/MyPlyr/Ep01.mp4':",
                "  Stream #0:0[0x1](und): Video: h264 (High), yuv420p, 1280x720, 1450 kb/s, 25 fps",
                "  Stream #0:1[0x2](eng): Audio: aac (LC), 48000 Hz, stereo, fltp, 128 kb/s",
                "  Stream #0:2[0x3](ara): Subtitle: mov_text (tx3g / 0x67337874)",
                "Stream mapping:",
                "Stream map '0:s:1' matches no streams."
        );
        assertEquals("Shifted post-compression text track must fall back from 0:s:1 to 0:s:0",
                0, EmbeddedSubtitleExtractor.resolveFallbackTextStreamOrdinal(compressedMp4Probe, 1));
        assertEquals("Empty probe output with failedOrdinal > 0 must still fall back to 0:s:0",
                0, EmbeddedSubtitleExtractor.resolveFallbackTextStreamOrdinal(Collections.emptyList(), 2));
        assertEquals("Single-track failure on 0:s:0 with no other text stream must stop cleanly (-1)",
                -1, EmbeddedSubtitleExtractor.resolveFallbackTextStreamOrdinal(compressedMp4Probe, 0));
    }

    @Test
    public void syncBarFeedbackHoldAndOverlayBackNavigationPrecedenceBehaveDeterministically() {
        // 1) نافذة تثبيت رسائل التأكيد والتوجيه في شريط المزامنة الحي لا تُمسح بواسطة التحديث الدوري كل 1.5 ثانية
        assertFalse(PlayerActivity.isSyncFeedbackHoldActive(5_000L, 0L));
        assertTrue(PlayerActivity.isSyncFeedbackHoldActive(5_000L, 9_500L));
        assertTrue(PlayerActivity.isSyncFeedbackHoldActive(6_500L, 9_500L)); // بعد مرور 1500ms تظل الرسالة مثبتة!
        assertFalse(PlayerActivity.isSyncFeedbackHoldActive(9_500L, 9_500L));
        assertFalse(PlayerActivity.isSyncFeedbackHoldActive(10_200L, 9_500L));

        // 2) إيماءة الرجوع (Back Gesture / Hardware Back) تغلق شريط المزامنة بدلاً من الخروج من المشغل
        assertEquals(PlayerActivity.BACK_ACTION_HIDE_SUBTITLE_SYNC_BAR,
                PlayerActivity.resolveOverlayBackAction(false, false, true, false, false, false));
        assertEquals(PlayerActivity.BACK_ACTION_HIDE_SUBTITLE_SYNC_BAR,
                PlayerActivity.resolveOverlayBackAction(false, false, true, false, false, true));

        // 3) ترتيب الأولويات الكامل للطبقات العائمة
        assertEquals(PlayerActivity.BACK_ACTION_HIDE_CHANNEL_DRAWER,
                PlayerActivity.resolveOverlayBackAction(true, true, true, true, false, true));
        assertEquals(PlayerActivity.BACK_ACTION_CANCEL_AUTO_NEXT,
                PlayerActivity.resolveOverlayBackAction(false, true, true, true, false, true));
        assertEquals(PlayerActivity.BACK_ACTION_EXIT_AUDIO_ONLY,
                PlayerActivity.resolveOverlayBackAction(false, false, false, true, false, false));
        assertEquals(PlayerActivity.BACK_ACTION_HIDE_CONTROLS,
                PlayerActivity.resolveOverlayBackAction(false, false, false, false, false, true));
        assertEquals(PlayerActivity.BACK_ACTION_EXIT_PLAYER,
                PlayerActivity.resolveOverlayBackAction(false, false, false, false, false, false));
    }

    @Test
    public void contentMediaUriResolvesDirectMediaStoreFileAndStagesOpaqueProviderStreamForLocalMux() throws Exception {
        File tmpRoot = new File(System.getProperty("java.io.tmpdir"),
                "myplyr_content_uri_test_" + System.nanoTime());
        assertTrue(tmpRoot.mkdirs());
        try {
            String mediaStoreUrl = "content://media/external/video/media/42";
            assertFalse("Legacy isLocalMediaUrl(String) contract must stay false for content://",
                    EmbeddedSubtitleExtractor.isLocalMediaUrl(mediaStoreUrl));
            assertTrue(EmbeddedSubtitleExtractor.isContentMediaUri(mediaStoreUrl));
            assertTrue("content:// local videos must be recognized as extractable when not live",
                    EmbeddedSubtitleExtractor.isExtractableMediaUrl(mediaStoreUrl, false));
            assertFalse("Live streams must never be extractable",
                    EmbeddedSubtitleExtractor.isExtractableMediaUrl(mediaStoreUrl, true));

            File realMovie = new File(tmpRoot, "Series_S01E03.mp4");
            try (FileOutputStream fos = new FileOutputStream(realMovie)) {
                fos.write("fake-mp4-container-bytes".getBytes(StandardCharsets.UTF_8));
            }

            // 1) تمرير المسار المحلي الصريح (local_path من LocalMediaActivity) يحل الملف فوراً
            File viaExplicit = EmbeddedSubtitleExtractor.resolveLocalMediaFile(
                    null, mediaStoreUrl, realMovie.getAbsolutePath());
            assertNotNull(viaExplicit);
            assertEquals(realMovie.getAbsolutePath(), viaExplicit.getAbsolutePath());
            assertTrue(SubtitleSyncEngine.isMuxSupportedContainer(viaExplicit));

            // 2) فتح content:// من تطبيق خارجي بدون local_path يحل المسار عبر ContentResolver (_data)
            Context ctx = mock(Context.class);
            ContentResolver resolver = mock(ContentResolver.class);
            Cursor dataCursor = mock(Cursor.class);
            when(ctx.getApplicationContext()).thenReturn(ctx);
            when(ctx.getCacheDir()).thenReturn(new File(tmpRoot, "cache"));
            when(ctx.getContentResolver()).thenReturn(resolver);
            when(dataCursor.moveToFirst()).thenReturn(true);
            when(dataCursor.getColumnIndex(MediaStore.MediaColumns.DATA)).thenReturn(0);
            when(dataCursor.getString(0)).thenReturn(realMovie.getAbsolutePath());
            when(resolver.query(any(), any(), any(), any(), any())).thenReturn(dataCursor);

            File viaMediaStore = EmbeddedSubtitleExtractor.resolveLocalMediaFile(
                    ctx, mediaStoreUrl, null);
            assertNotNull("MediaStore content:// URI must resolve to local File for container muxing",
                    viaMediaStore);
            assertEquals(realMovie.getAbsolutePath(), viaMediaStore.getAbsolutePath());

            // 3) مزود ملفات مغلق (مثل Telegram FileProvider بدون مسار مباشر) يُنسخ مؤقتاً مع الحفاظ على امتداد الحاوية .mkv
            Cursor nameCursor = mock(Cursor.class);
            when(nameCursor.moveToFirst()).thenReturn(true);
            when(nameCursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)).thenReturn(0);
            when(nameCursor.getString(0)).thenReturn("Anime_Ep07.mkv");
            when(resolver.query(any(), any(), any(), any(), any())).thenReturn(nameCursor);
            byte[] mkvPayload = "matroska-stream-payload-for-staging".getBytes(StandardCharsets.UTF_8);
            when(resolver.openInputStream(any())).thenReturn(new ByteArrayInputStream(mkvPayload));

            File staged = EmbeddedSubtitleExtractor.stageContentUriToTempVideo(
                    ctx,
                    "content://org.telegram.messenger.provider/media/9981",
                    "Fallback Title",
                    () -> false);
            assertNotNull(staged);
            assertTrue(staged.exists());
            assertEquals("Anime_Ep07.mkv", staged.getName());
            assertEquals(mkvPayload.length, staged.length());
            assertTrue("Staged .mkv must be accepted by SubtitleSyncEngine.isMuxSupportedContainer",
                    SubtitleSyncEngine.isMuxSupportedContainer(staged));
        } finally {
            deleteRecursivelyForTest(tmpRoot);
        }
    }

    @Test
    public void scopedStorageReadOnlyInputAndTypedVideoProbeSelectFallbackWithoutWastingInPlaceMux() throws Exception {
        File rootTmp = new File(System.getProperty("java.io.tmpdir"),
                "myplyr_foreign_uid_probe_" + System.nanoTime());
        File telegramDir = new File(rootTmp, "Telegram");
        File fallbackDir = new File(rootTmp, "MyPlyr");
        assertTrue(telegramDir.mkdirs());
        assertTrue(fallbackDir.mkdirs());
        try {
            // محاكاة مجلد Download/Telegram: يسمح بإنشاء ملفات جديدة لكن الملف الأصلي مملوك لتطبيق آخر (Read-Only / EACCES عند الفتح للكتابة)
            File foreignInput = new File(telegramDir, "Foreign_Episode.mp4");
            try (FileOutputStream fos = new FileOutputStream(foreignInput)) {
                fos.write("video-bytes".getBytes(StandardCharsets.UTF_8));
            }
            boolean madeReadOnly = foreignInput.setReadOnly();
            if (madeReadOnly) {
                assertFalse("Read-only / foreign-UID file must fail RandomAccessFile('rw') check",
                        SubtitleSyncEngine.canModifyExistingFile(foreignInput));
                assertTrue("Directory itself still allows creating new .mp4 files",
                        SubtitleSyncEngine.canActuallyCreateFileInDir(telegramDir, ".mp4"));
                File chosen = SubtitleSyncEngine.selectPrimaryMuxWorkDir(
                        foreignInput, telegramDir, fallbackDir, ".mp4");
                assertEquals("Must jump straight to fallbackDir instead of wasting a full mux inside foreign-UID dir",
                        fallbackDir.getAbsolutePath(), chosen != null ? chosen.getAbsolutePath() : "");
            }

            // عندما يكون الملف الأصلي قابلاً للتعديل في مجلده الخاص، يختار نفس المجلد للاستبدال الذري في مكانه
            File ownedDir = new File(rootTmp, "OwnedMovies");
            assertTrue(ownedDir.mkdirs());
            File ownedInput = new File(ownedDir, "My_Episode.mkv");
            try (FileOutputStream fos = new FileOutputStream(ownedInput)) {
                fos.write("mkv-bytes".getBytes(StandardCharsets.UTF_8));
            }
            assertTrue(SubtitleSyncEngine.canModifyExistingFile(ownedInput));
            assertTrue(SubtitleSyncEngine.canActuallyCreateFileInDir(ownedDir, ".mkv"));
            File ownedChosen = SubtitleSyncEngine.selectPrimaryMuxWorkDir(
                    ownedInput, ownedDir, fallbackDir, ".mkv");
            assertEquals(ownedDir.getAbsolutePath(),
                    ownedChosen != null ? ownedChosen.getAbsolutePath() : "");
        } finally {
            File[] walk = telegramDir.listFiles();
            if (walk != null) {
                for (File f : walk) f.setWritable(true);
            }
            deleteRecursivelyForTest(rootTmp);
        }
    }

    @Test
    public void liveAiMultiCuePrefetchMatchesPerCueCacheKeysAndRemainingForeignBatchSkipsCachedArabic() throws Exception {
        File tmpDir = new File(System.getProperty("java.io.tmpdir"),
                "myplyr_multicue_ai_" + System.nanoTime());
        assertTrue(tmpDir.mkdirs());
        try {
            // 1) فحص التطابق التام لمفاتيح الاستباق (Prefetch) عند وجود متحدثين في نفس اللحظة الزمنية بسرعة 2.0x
            SubtitleOffsetRenderersFactory.SubtitleOffsetState state =
                    new SubtitleOffsetRenderersFactory.SubtitleOffsetState();
            List<String> prefetchedItems = new ArrayList<>();
            state.setUpcomingCuesListener(prefetchedItems::addAll);

            SubtitleOffsetRenderersFactory.OffsetTextRenderer renderer = createMultiCueTestRenderer(state);
            Format fmt = new Format.Builder()
                    .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                    .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_MERGE)
                    .build();
            SimpleCueStream multiStream = new SimpleCueStream(Arrays.asList(
                    new SimpleCueStream.Entry(4_000_000L, 1, false),
                    new SimpleCueStream.Entry(C.TIME_END_OF_SOURCE, -1, true)));
            renderer.init(0, PlayerId.UNSET, Clock.DEFAULT);
            renderer.enable(RendererConfiguration.DEFAULT,
                    new Format[]{fmt},
                    multiStream,
                    0L, false, false, 0L, 0L,
                    new MediaSource.MediaPeriodId("multi-cue-prefetch"));
            renderer.start();
            renderer.setPlaybackSpeed(2.0f, 2.0f);
            renderer.render(500_000L, 0L);

            assertTrue("Multi-cue CuesWithTiming must emit first Cue individually for LiveSubtitleTranslator cache hit",
                    prefetchedItems.contains("Watch out above!"));
            assertTrue("Multi-cue CuesWithTiming must emit second Cue individually (not joined with newline)",
                    prefetchedItems.contains("Get down now!"));
            assertFalse("Must NOT join separate Cue objects into one un-queryable cache key",
                    prefetchedItems.contains("Watch out above!\nGet down now!"));

            // 2) تنظيف وسوم التموضع {\an8} في مسارات SubRip وتصدير الذاكرة مع تطبيق مترجم الكاش
            String srtWithStrayAssTag = "1\n00:00:01,000 --> 00:00:03,000\n{\\an8}Watch out above!\n";
            String cleaned = SubtitleTextUtil.toCleanSrt(srtWithStrayAssTag, 1.0, 0L,
                    raw -> "Watch out above!".equals(raw) ? "انتبه للأعلى!" : null);
            assertTrue(cleaned.contains("انتبه للأعلى!"));
            assertFalse("Stray ASS override tag {\\an8} must not leak into MP4 mov_text SRT",
                    cleaned.contains("{\\an8}"));

            // 3) إكمال ترجمة الجمل المتبقية من الحلقة قبل الدمج يتخطى العربي المترجم مسبقاً ويترجم الإنجليزي المتبقي فقط!
            Map<String, InMemorySharedPreferences> prefsMap = new java.util.HashMap<>();
            Context ctx = mock(Context.class);
            when(ctx.getApplicationContext()).thenReturn(ctx);
            when(ctx.getFilesDir()).thenReturn(tmpDir);
            when(ctx.getCacheDir()).thenReturn(new File(tmpDir, "cache"));
            when(ctx.getSharedPreferences(anyString(), anyInt())).thenAnswer(inv -> {
                String name = inv.getArgument(0);
                return prefsMap.computeIfAbsent(name, k -> new InMemorySharedPreferences());
            });
            prefsMap.computeIfAbsent("myplyr_settings", k -> new InMemorySharedPreferences())
                    .edit().putString(SettingsStore.KEY_DEEPSEEK_API_KEY, "sk-test-deepseek-key").apply();

            String partiallyTranslatedEpisodeSrt =
                    "1\n00:00:02,000 --> 00:00:04,500\nأين الجميع؟\n\n"
                    + "2\n00:00:05,000 --> 00:00:07,000\nانتظروني هنا!\n\n"
                    + "3\n00:20:10,000 --> 00:20:13,000\nWe finally reached the castle.\n\n"
                    + "4\n00:20:14,000 --> 00:20:16,500\nOpen the main gate!\n";

            assertEquals("Only the 2 uncached English cues should count as remaining foreign cues",
                    2, SrtAiTranslator.countForeignTranslatableCues(partiallyTranslatedEpisodeSrt));

            AtomicReference<String> capturedPromptBody = new AtomicReference<>("");
            OkHttpClient fakeClient = new OkHttpClient.Builder()
                    .addInterceptor(chain -> {
                        Buffer buf = new Buffer();
                        if (chain.request().body() != null) {
                            chain.request().body().writeTo(buf);
                        }
                        capturedPromptBody.set(buf.readUtf8());

                        JSONObject respJson = new JSONObject();
                        try {
                            JSONObject msg = new JSONObject();
                            msg.put("role", "assistant");
                            msg.put("content", "[1] لقد وصلنا أخيراً إلى القلعة.\n[2] افتحوا البوابة الرئيسية!");
                            JSONObject choice = new JSONObject();
                            choice.put("message", msg);
                            respJson.put("choices", new JSONArray().put(choice));
                        } catch (Exception e) {
                            throw new java.io.IOException(e);
                        }

                        return new Response.Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body(ResponseBody.create(
                                        respJson.toString(),
                                        MediaType.parse("application/json")))
                                .build();
                    })
                    .build();

            SrtAiTranslator.resetStateForTest(0L);
            SrtAiTranslator.setHttpClientForTest(fakeClient);
            try {
                CountDownLatch latch = new CountDownLatch(1);
                AtomicReference<String> mergedArabicSrt = new AtomicReference<>("");
                AtomicReference<String> errorRef = new AtomicReference<>(null);
                SrtAiTranslator.translateRemainingForeignCues(
                        ctx,
                        partiallyTranslatedEpisodeSrt,
                        "ep_mux_partial_test",
                        new SrtAiTranslator.Callback() {
                            @Override
                            public void onProgress(int translatedCues, int totalCues) {
                            }

                            @Override
                            public void onSuccess(File translatedSrtFile, String translatedSrtContent) {
                                mergedArabicSrt.set(translatedSrtContent);
                                latch.countDown();
                            }

                            @Override
                            public void onError(String message) {
                                errorRef.set(message);
                                latch.countDown();
                            }
                        });
                assertTrue("Async remaining-cues translation should complete promptly",
                        latch.await(5, TimeUnit.SECONDS));
                assertEquals(null, errorRef.get());

                String sentBody = capturedPromptBody.get();
                assertFalse("Already-cached Arabic cues must NOT be re-sent to DeepSeek API",
                        sentBody.contains("أين الجميع"));
                assertTrue("Remaining foreign cue #3 must be sent",
                        sentBody.contains("We finally reached the castle."));
                assertTrue("Remaining foreign cue #4 must be sent",
                        sentBody.contains("Open the main gate!"));

                String finalSrt = mergedArabicSrt.get();
                assertTrue(finalSrt.contains("أين الجميع؟"));
                assertTrue(finalSrt.contains("انتظروني هنا!"));
                assertTrue(finalSrt.contains("لقد وصلنا أخيراً إلى القلعة."));
                assertTrue(finalSrt.contains("افتحوا البوابة الرئيسية!"));
                assertEquals("Completed SRT must have 0 remaining foreign cues before container muxing",
                        0, SrtAiTranslator.countForeignTranslatableCues(finalSrt));
            } finally {
                SrtAiTranslator.setHttpClientForTest(null);
            }
        } finally {
            deleteRecursivelyForTest(tmpDir);
        }
    }

    @Test
    public void ytdlpSubLangSelectorMatchesRegionalArabicAndEnglishWithoutArmenianOvermatch() {
        String spec = DownloadService.SAFE_YTDLP_SUB_LANGS;
        assertEquals("ar,ara,ar-.*,en,eng,en-.*,-live_chat", spec);

        List<String> positiveTokens = new ArrayList<>();
        for (String part : spec.split(",")) {
            if (!part.startsWith("-")) {
                positiveTokens.add(part);
            }
        }
        assertTrue(matchesAnyYtDlpLangPattern("ar", positiveTokens));
        assertTrue(matchesAnyYtDlpLangPattern("ara", positiveTokens));
        assertTrue(matchesAnyYtDlpLangPattern("ar-SA", positiveTokens));
        assertTrue(matchesAnyYtDlpLangPattern("ar-EG", positiveTokens));
        assertTrue(matchesAnyYtDlpLangPattern("en", positiveTokens));
        assertTrue(matchesAnyYtDlpLangPattern("eng", positiveTokens));
        assertTrue(matchesAnyYtDlpLangPattern("en-US", positiveTokens));
        assertFalse("Must NOT accidentally match Armenian ('arm')",
                matchesAnyYtDlpLangPattern("arm", positiveTokens));
        assertFalse("Must NOT accidentally match Aragonese ('arg')",
                matchesAnyYtDlpLangPattern("arg", positiveTokens));
        assertFalse("Must NOT accidentally match Middle English ('enm')",
                matchesAnyYtDlpLangPattern("enm", positiveTokens));
    }

    @Test
    public void preferredEmbeddedTrackSelectorPrefersArabicTextAndSkipsBitmapStreams() {
        List<String> mkvStreams = Arrays.asList(
                "Input #0, matroska,webm, from '/sdcard/Download/MyPlyr/ep1.mkv':",
                "  Stream #0:0: Video: h264, 1920x1080",
                "  Stream #0:1(eng): Audio: aac, 48000 Hz, stereo",
                "  Stream #0:2(eng): Subtitle: subrip",
                "  Stream #0:3(jpn): Subtitle: hdmv_pgs_subtitle",
                "  Stream #0:4(ara): Subtitle: ass",
                "Output #0, mp4, to '/sdcard/Download/MyPlyr/out.mp4':",
                "  Stream #0:2(eng): Subtitle: mov_text"
        );
        assertEquals(2, EmbeddedSubtitleExtractor.resolvePreferredArabicOrFirstTextStreamOrdinal(mkvStreams));

        List<String> noArabicStreams = Arrays.asList(
                "  Stream #0:1(eng): Subtitle: hdmv_pgs_subtitle",
                "  Stream #0:2(fre): Subtitle: subrip"
        );
        assertEquals(1, EmbeddedSubtitleExtractor.resolvePreferredArabicOrFirstTextStreamOrdinal(noArabicStreams));

        List<String> bitmapOnly = Arrays.asList(
                "  Stream #0:1(ara): Subtitle: dvd_subtitle"
        );
        assertEquals(-1, EmbeddedSubtitleExtractor.resolvePreferredArabicOrFirstTextStreamOrdinal(bitmapOnly));
    }

    @Test
    public void findOutputFileInDirIgnoresSubtitleSidecarsAndPartials() throws Exception {
        File tmpDir = File.createTempFile("myplyr-dlfind-", "");
        assertTrue(tmpDir.delete());
        assertTrue(tmpDir.mkdirs());
        try {
            long id = 424242L;
            File srt = new File(tmpDir, "Show S01E01 [" + id + "].ar.srt");
            File vtt = new File(tmpDir, "Show S01E01 [" + id + "].en.vtt");
            File json = new File(tmpDir, "Show S01E01 [" + id + "].info.json");
            File part = new File(tmpDir, "Show S01E01 [" + id + "].mkv.part");
            File mkv = new File(tmpDir, "Show S01E01 [" + id + "].mkv");
            for (File f : Arrays.asList(srt, vtt, json, part, mkv)) {
                try (FileOutputStream fos = new FileOutputStream(f)) {
                    fos.write(new byte[]{1, 2, 3, 4});
                }
            }
            File picked = DownloadService.findOutputFileInDir(tmpDir, id, "Show S01E01");
            assertNotNull(picked);
            assertEquals(mkv.getName(), picked.getName());
        } finally {
            deleteRecursivelyForTest(tmpDir);
        }
    }

    private static boolean matchesAnyYtDlpLangPattern(String langCode, List<String> patterns) {
        for (String p : patterns) {
            if (langCode.matches("^" + p + "$")) {
                return true;
            }
        }
        return false;
    }

    private static SubtitleOffsetRenderersFactory.OffsetTextRenderer createMultiCueTestRenderer(
            SubtitleOffsetRenderersFactory.SubtitleOffsetState state) {
        return new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                cg -> {},
                null,
                SubtitleDecoderFactory.DEFAULT,
                state,
                (startTimeUs, bytes, offset, length) -> {
                    Cue topSpeaker = new Cue.Builder().setText("Watch out above!").build();
                    Cue bottomSpeaker = new Cue.Builder().setText("Get down now!").build();
                    return new CuesWithTiming(Arrays.asList(topSpeaker, bottomSpeaker), startTimeUs, 2_000_000L);
                });
    }

    private static void deleteRecursivelyForTest(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) {
                    deleteRecursivelyForTest(c);
                }
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static SubtitleOffsetRenderersFactory.OffsetTextRenderer createSimpleTestRenderer(
            SubtitleOffsetRenderersFactory.SubtitleOffsetState state) {
        return new SubtitleOffsetRenderersFactory.OffsetTextRenderer(
                cg -> {},
                null,
                SubtitleDecoderFactory.DEFAULT,
                state,
                (startTimeUs, bytes, offset, length) -> {
                    int id = ByteBuffer.wrap(bytes, offset, length).getInt();
                    return new CuesWithTiming(
                            Collections.singletonList(new Cue.Builder().setText("C#" + id).build()),
                            startTimeUs, 1_500_000L);
                });
    }

    private static ByteBuffer buildHumanSpeechRampBuffer(int sampleRate,
                                                         long totalDurationUs,
                                                         long speechStartUs,
                                                         long rampDurationUs,
                                                         double peakAmp) {
        int totalFrames = (int) (sampleRate * totalDurationUs / 1_000_000L);
        int speechStartFrame = (int) (sampleRate * speechStartUs / 1_000_000L);
        int rampFrames = Math.max(1, (int) (sampleRate * rampDurationUs / 1_000_000L));
        ByteBuffer buf = ByteBuffer.allocate(totalFrames * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int f = 0; f < totalFrames; f++) {
            double sample;
            if (speechStartUs == 0L && rampDurationUs == 0L) {
                sample = peakAmp * Math.sin(2.0 * Math.PI * 410.0 * f / sampleRate);
            } else if (f < speechStartFrame) {
                sample = 0.0012 * Math.sin(2.0 * Math.PI * 390.0 * f / sampleRate);
            } else {
                int intoSpeech = f - speechStartFrame;
                double env = intoSpeech < rampFrames ? ((double) intoSpeech / (double) rampFrames) : 1.0;
                // مركّبتا F0/F1 للصوت البشري الطبيعي (260Hz + 520Hz)
                double voice = 0.65 * Math.sin(2.0 * Math.PI * 260.0 * f / sampleRate)
                        + 0.35 * Math.sin(2.0 * Math.PI * 520.0 * f / sampleRate);
                sample = peakAmp * env * voice;
            }
            short s = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(sample * 32767.0)));
            buf.putShort(s);
            buf.putShort(s);
        }
        buf.flip();
        return buf;
    }

    private static void assertNearUs(long expectedUs, long actualUs, long toleranceUs) {
        assertTrue("Expected ~" + expectedUs + "us (±" + toleranceUs + "us), but got " + actualUs + "us",
                Math.abs(expectedUs - actualUs) <= toleranceUs);
    }

    private static void feedStereo16Segment(SubtitleSyncEngine.SpeechActivityTracker tracker,
                                            long streamOffsetUs,
                                            long mediaStartUs,
                                            long durationUs,
                                            int sampleRate,
                                            double freqHz,
                                            double amplitude) {
        long chunkUs = 100_000L; // 100ms chunks
        int framesPerChunk = (int) (sampleRate * chunkUs / 1_000_000L);
        long elapsedUs = 0L;
        long sampleIndex = 0L;
        while (elapsedUs < durationUs) {
            ByteBuffer buf = ByteBuffer.allocate(framesPerChunk * 4).order(ByteOrder.LITTLE_ENDIAN);
            for (int f = 0; f < framesPerChunk; f++) {
                double val = freqHz <= 0.0
                        ? (amplitude * ((sampleIndex & 1L) == 0L ? 1.0 : -1.0))
                        : (amplitude * Math.sin(2.0 * Math.PI * freqHz * sampleIndex / sampleRate));
                short s = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(val * 32767.0)));
                buf.putShort(s);
                buf.putShort(s);
                sampleIndex++;
            }
            buf.flip();
            tracker.processAcceptedPcm(buf, streamOffsetUs + mediaStartUs + elapsedUs, streamOffsetUs);
            elapsedUs += chunkUs;
        }
    }

    private static ByteBuffer buildSurround51CenterBuffer(int sampleRate,
                                                          long durationUs,
                                                          double centerFreqHz,
                                                          double centerAmp) {
        int frames = (int) (sampleRate * durationUs / 1_000_000L);
        ByteBuffer buf = ByteBuffer.allocate(frames * 6 * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int f = 0; f < frames; f++) {
            double cVal = centerFreqHz <= 0.0
                    ? centerAmp
                    : (centerAmp * Math.sin(2.0 * Math.PI * centerFreqHz * f / sampleRate));
            short center = (short) Math.round(cVal * 32767.0);
            buf.putShort((short) 20); // FL quiet
            buf.putShort((short) 20); // FR quiet
            buf.putShort(center);     // FC actor voice!
            buf.putShort((short) 0);  // LFE
            buf.putShort((short) 10); // BL
            buf.putShort((short) 10); // BR
        }
        buf.flip();
        return buf;
    }

    private static final class SimpleCueStream implements SampleStream {
        static final class Entry {
            final long timeUs;
            final int id;
            final boolean eos;

            Entry(long timeUs, int id, boolean eos) {
                this.timeUs = timeUs;
                this.id = id;
                this.eos = eos;
            }
        }

        private final List<Entry> items;
        private int cursor = 0;
        int maxReadableIndex = Integer.MAX_VALUE;

        SimpleCueStream(List<Entry> items) {
            this.items = items;
        }

        void seekLikeSampleQueue(long targetUs) {
            cursor = items.size();
            for (int i = 0; i < items.size(); i++) {
                Entry e = items.get(i);
                if (e.eos || e.timeUs >= targetUs) {
                    cursor = i;
                    break;
                }
            }
        }

        @Override
        public boolean isReady() {
            return cursor < Math.min(items.size(), maxReadableIndex);
        }

        @Override
        public void maybeThrowError() {
        }

        @Override
        public int readData(FormatHolder formatHolder, DecoderInputBuffer buffer, int readFlags) {
            if (cursor >= Math.min(items.size(), maxReadableIndex)) return C.RESULT_NOTHING_READ;
            Entry e = items.get(cursor);
            if (e.eos) {
                buffer.setFlags(C.BUFFER_FLAG_END_OF_STREAM);
                return C.RESULT_BUFFER_READ;
            }
            cursor++;
            buffer.timeUs = e.timeUs;
            buffer.ensureSpaceForWrite(4);
            buffer.data.putInt(e.id);
            return C.RESULT_BUFFER_READ;
        }

        @Override
        public int skipData(long positionUs) {
            return 0;
        }
    }

    private static final class StubAudioSink implements AudioSink {
        boolean acceptNextBuffer = true;
        int partialConsumeBytes = -1;

        @Override public void setListener(Listener listener) {}
        @Override public boolean supportsFormat(Format format) { return true; }
        @Override public int getFormatSupport(Format format) { return SINK_FORMAT_SUPPORTED_DIRECTLY; }
        @Override public long getCurrentPositionUs(boolean sourceEnded) { return 0; }
        @Override public void configure(Format inputFormat, int specifiedBufferSize, int[] outputChannels) {}
        @Override public void play() {}
        @Override public void handleDiscontinuity() {}
        @Override
        public boolean handleBuffer(ByteBuffer buffer, long presentationTimeUs, int encodedAccessUnitCount) {
            if (partialConsumeBytes > 0) {
                int step = Math.min(partialConsumeBytes, buffer.remaining());
                buffer.position(buffer.position() + step);
                return false;
            }
            if (!acceptNextBuffer) return false;
            buffer.position(buffer.limit());
            return true;
        }
        @Override public void playToEndOfStream() {}
        @Override public boolean isEnded() { return false; }
        @Override public boolean hasPendingData() { return false; }
        @Override public void setPlaybackParameters(PlaybackParameters playbackParameters) {}
        @Override public PlaybackParameters getPlaybackParameters() { return PlaybackParameters.DEFAULT; }
        @Override public void setSkipSilenceEnabled(boolean skipSilenceEnabled) {}
        @Override public boolean getSkipSilenceEnabled() { return false; }
        @Override public long getAudioTrackBufferSizeUs() { return C.TIME_UNSET; }
        @Override public void setAudioAttributes(AudioAttributes audioAttributes) {}
        @Override public AudioAttributes getAudioAttributes() { return AudioAttributes.DEFAULT; }
        @Override public void setAudioSessionId(int audioSessionId) {}
        @Override public void setAuxEffectInfo(AuxEffectInfo auxEffectInfo) {}
        @Override public void enableTunnelingV21() {}
        @Override public void disableTunneling() {}
        @Override public void setVolume(float volume) {}
        @Override public void pause() {}
        @Override public void flush() {}
        @Override public void reset() {}
    }
}
