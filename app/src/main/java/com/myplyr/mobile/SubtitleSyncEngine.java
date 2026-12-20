package com.myplyr.mobile;

import android.content.Context;
import android.media.MediaScannerConnection;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.ForwardingAudioSink;

import com.yausername.ffmpeg.FFmpeg;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import com.myplyr.mobile.i18n.T;

/**
 * محرك موحّد لتشخيص ومزامنة ودمج الترجمة مع الحلقة:
 * <ul>
 *   <li>رصد لحظات بدء كلام الممثلين من موجة الصوت المفكوكة (PCM) بدقة الميلي ثانية دون تعديل الصوت.</li>
 *   <li>مطابقة تلقائية بين بدايات الكلام وبدايات جمل الترجمة (مزامنة تلقائية مع الصوت).</li>
 *   <li>قفل الانحراف التدريجي ثنائي النقطة («كانت زابطة بأول الحلقة») لحساب سرعة الترجمة والإزاحة معاً حتى نهاية الحلقة.</li>
 *   <li>تشخيص عربي واضح يبيّن للمستخدم هل المشغل سليم أم أن الانزياح من ملف الترجمة نفسه.</li>
 *   <li>دمج الترجمة المزامَنة نهائياً داخل ملف الحلقة المحلي (MP4/MKV) بدون إعادة ترميز الفيديو أو الصوت.</li>
 * </ul>
 */
@OptIn(markerClass = UnstableApi.class)
public final class SubtitleSyncEngine {

    private static final String TAG = "SubtitleSyncEngine";
    public static final long MIN_ANCHOR_SPAN_US = 30_000_000L; // 30 ثانية كحد أدنى لحساب الانحراف التدريجي بدقة
    public static final long DEFAULT_VOICE_SEARCH_LAG_MS = 15_000L;

    private static final ExecutorService MUX_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private SubtitleSyncEngine() {
    }

    // =========================================================================
    // 1) راصد بدايات الكلام البشري من عينات PCM (بدون لمس مسار الصوت)
    // =========================================================================

    public static final class OnsetSnapshot {
        public final long[] mediaTimesUs;
        public final float[] strengths;

        public OnsetSnapshot(@NonNull long[] mediaTimesUs, @NonNull float[] strengths) {
            this.mediaTimesUs = mediaTimesUs;
            this.strengths = strengths;
        }

        public int size() {
            return mediaTimesUs.length;
        }
    }

    public static final class SpeechActivityTracker {
        private static final int RING_CAPACITY = 512;
        private static final long WINDOW_DURATION_US = 40_000L; // 40ms لكل نافذة طاقة كلامية
        private static final long MIN_ONSET_GAP_US = 180_000L;  // 180ms كحد أدنى بين بدايتي جملتين
        private static final float ABS_MIN_SPEECH_RMS = 0.0038f;

        private final Object lock = new Object();
        private final long[] ringTimesUs = new long[RING_CAPACITY];
        private final float[] ringStrengths = new float[RING_CAPACITY];
        private int ringHead = 0;
        private int ringCount = 0;

        private int sampleRate = 48_000;
        private int channelCount = 2;
        private int pcmEncoding = C.ENCODING_PCM_16BIT;
        private int targetFramesPerWindow = 1920;

        // معاملات وحالات مرشح تمرير نطاق الكلام البشري (200Hz–3400Hz بكسب وحدوي 0dB)
        private float hpAlpha = 0.949f;
        private float hpGain = 0.9745f;
        private float lpAlpha = 0.589f;
        private float hp1PrevIn = 0.0f;
        private float hp1PrevOut = 0.0f;
        private float hp2PrevIn = 0.0f;
        private float hp2PrevOut = 0.0f;
        private float lpPrevOut = 0.0f;

        private double accumSqDiff = 0.0;
        private int accumFrames = 0;
        private long windowStartMediaUs = C.TIME_UNSET;
        private float prevWindowRms = 0.0f;
        private float preAttackQuietRms = 0.0f;
        private int rampWindows = 0;
        private float noiseFloorRms = 0.0025f;
        private boolean noiseInitialized = false;
        private int quietWindowsCount = 3;
        private long lastOnsetMediaTimeUs = Long.MIN_VALUE / 2;

        public SpeechActivityTracker() {
            updateFilterCoefficientsLocked();
        }

        public void configure(int sampleRate, int channelCount, int pcmEncoding) {
            synchronized (lock) {
                if (sampleRate > 0) {
                    this.sampleRate = sampleRate;
                }
                if (channelCount > 0) {
                    this.channelCount = channelCount;
                }
                this.pcmEncoding = pcmEncoding;
                this.targetFramesPerWindow = Math.max(160,
                        (int) ((long) this.sampleRate * WINDOW_DURATION_US / 1_000_000L));
                updateFilterCoefficientsLocked();
                resetEnvelopeLocked();
            }
        }

        private void updateFilterCoefficientsLocked() {
            int step = this.sampleRate >= 44_100 ? 2 : 1;
            double effFs = Math.max(8_000.0, (double) this.sampleRate / (double) step);
            double aHp = Math.exp(-2.0 * Math.PI * 200.0 / effFs);
            this.hpAlpha = (float) Math.max(0.70, Math.min(0.985, aHp));
            this.hpGain = 0.5f * (1.0f + this.hpAlpha);
            double lpCut = Math.min(3_400.0, effFs * 0.42);
            double aLp = 1.0 - Math.exp(-2.0 * Math.PI * lpCut / effFs);
            this.lpAlpha = (float) Math.max(0.15, Math.min(0.95, aLp));
        }

        public void onDiscontinuity() {
            synchronized (lock) {
                resetEnvelopeLocked();
            }
        }

        public void resetAll() {
            synchronized (lock) {
                ringHead = 0;
                ringCount = 0;
                lastOnsetMediaTimeUs = Long.MIN_VALUE / 2;
                noiseInitialized = false;
                noiseFloorRms = 0.0025f;
                resetEnvelopeLocked();
            }
        }

        private void resetEnvelopeLocked() {
            accumSqDiff = 0.0;
            accumFrames = 0;
            windowStartMediaUs = C.TIME_UNSET;
            hp1PrevIn = 0.0f;
            hp1PrevOut = 0.0f;
            hp2PrevIn = 0.0f;
            hp2PrevOut = 0.0f;
            lpPrevOut = 0.0f;
            prevWindowRms = 0.0f;
            preAttackQuietRms = 0.0f;
            rampWindows = 0;
            quietWindowsCount = 3;
        }

        public void processAcceptedPcm(@NonNull ByteBuffer buffer,
                                       long presentationTimeUs,
                                       long streamOffsetUs) {
            if (presentationTimeUs == C.TIME_UNSET || !buffer.hasRemaining()) {
                return;
            }
            long baseMediaUs = streamOffsetUs != C.TIME_UNSET
                    ? (presentationTimeUs - streamOffsetUs)
                    : presentationTimeUs;
            synchronized (lock) {
                int bytesPerSample = bytesPerSample(pcmEncoding);
                if (bytesPerSample <= 0 || channelCount <= 0 || sampleRate <= 0) {
                    return;
                }
                int frameSize = bytesPerSample * channelCount;
                int totalBytes = buffer.remaining();
                int totalFrames = totalBytes / frameSize;
                if (totalFrames <= 0) {
                    return;
                }

                // تقليص الحمل الحسابي بأخذ عينة كل خطوتين عند الترددات العالية (48kHz -> 24kHz كافٍ جداً للكلام البشري)
                int step = sampleRate >= 44_100 ? 2 : 1;
                int basePos = buffer.position();

                if (windowStartMediaUs == C.TIME_UNSET
                        || Math.abs(baseMediaUs - (windowStartMediaUs + framesToUs(accumFrames))) > 250_000L) {
                    accumSqDiff = 0.0;
                    accumFrames = 0;
                    windowStartMediaUs = baseMediaUs;
                }

                for (int f = 0; f < totalFrames; f += step) {
                    int frameByteOffset = basePos + f * frameSize;
                    float mono = extractSpeechFocusedMono(buffer, frameByteOffset, bytesPerSample, channelCount, pcmEncoding);
                    // مرشح تمرير نطاق الكلام البشري (200Hz–3400Hz بكسب وحدوي 0dB):
                    // يكبت الباص والطنين (<80Hz) بأكثر من 22dB ويكبت الصنوج (>6kHz) مع الحفاظ الكامل على صوت الممثلين (-24 LKFS)
                    float hp1 = hpGain * (mono - hp1PrevIn) + hpAlpha * hp1PrevOut;
                    hp1PrevIn = mono;
                    hp1PrevOut = hp1;
                    float hp2 = hpGain * (hp1 - hp2PrevIn) + hpAlpha * hp2PrevOut;
                    hp2PrevIn = hp1;
                    hp2PrevOut = hp2;
                    float speechBand = lpPrevOut + lpAlpha * (hp2 - lpPrevOut);
                    lpPrevOut = speechBand;

                    accumSqDiff += (double) (speechBand * speechBand) * step;
                    accumFrames += step;

                    if (accumFrames >= targetFramesPerWindow) {
                        float rms = (float) Math.sqrt(accumSqDiff / Math.max(1, accumFrames));
                        evaluateWindowLocked(windowStartMediaUs, rms);
                        windowStartMediaUs += framesToUs(accumFrames);
                        accumSqDiff = 0.0;
                        accumFrames = 0;
                    }
                }
            }
        }

        private long framesToUs(int frames) {
            return (long) frames * 1_000_000L / Math.max(1, sampleRate);
        }

        private void evaluateWindowLocked(long windowMediaUs, float rms) {
            if (!noiseInitialized) {
                noiseFloorRms = Math.max(0.0015f, Math.min(0.018f, rms));
                noiseInitialized = true;
            } else if (rms < noiseFloorRms) {
                noiseFloorRms = 0.80f * noiseFloorRms + 0.20f * Math.max(0.0012f, rms);
            } else {
                noiseFloorRms = Math.min(0.032f, noiseFloorRms * 1.0015f + 0.00004f);
            }

            float speechThreshold = Math.max(ABS_MIN_SPEECH_RMS, noiseFloorRms * 2.25f);
            float quietCeiling = speechThreshold * 0.78f;
            if (rms < quietCeiling) {
                quietWindowsCount = Math.min(25, quietWindowsCount + 1);
                preAttackQuietRms = rms;
                rampWindows = 0;
            } else if (rms < speechThreshold) {
                // مرحلة بداية الصوامت اللطيفة (Consonant Ramp 40–120ms): لا نصفر هدوء ما قبل الجملة
                if (quietWindowsCount >= 2 && rampWindows < 3) {
                    if (rampWindows == 0) {
                        preAttackQuietRms = prevWindowRms;
                    }
                    rampWindows++;
                } else {
                    quietWindowsCount = 0;
                    rampWindows = 0;
                }
            } else {
                float refRms = rampWindows > 0 ? Math.min(prevWindowRms, preAttackQuietRms) : prevWindowRms;
                boolean sharpAttack = rms >= refRms * 1.38f;
                if (quietWindowsCount >= 2
                        && sharpAttack
                        && Math.abs(windowMediaUs - lastOnsetMediaTimeUs) >= MIN_ONSET_GAP_US) {
                    long onsetTimeUs = rampWindows > 0
                            ? Math.max(0L, windowMediaUs - rampWindows * WINDOW_DURATION_US)
                            : windowMediaUs;
                    float ratio = rms / Math.max(0.002f, speechThreshold);
                    float strength = Math.max(0.25f, Math.min(3.0f, ratio));
                    recordOnsetLocked(onsetTimeUs, strength);
                    lastOnsetMediaTimeUs = onsetTimeUs;
                }
                quietWindowsCount = 0;
                rampWindows = 0;
            }
            prevWindowRms = rms;
        }

        private void recordOnsetLocked(long mediaTimeUs, float strength) {
            int writeIdx;
            if (ringCount < RING_CAPACITY) {
                writeIdx = (ringHead + ringCount) % RING_CAPACITY;
                ringCount++;
            } else {
                writeIdx = ringHead;
                ringHead = (ringHead + 1) % RING_CAPACITY;
            }
            ringTimesUs[writeIdx] = mediaTimeUs;
            ringStrengths[writeIdx] = strength;
        }

        void recordOnsetForTest(long mediaTimeUs, float strength) {
            synchronized (lock) {
                recordOnsetLocked(mediaTimeUs, strength);
            }
        }

        public int getTotalRecordedOnsets() {
            synchronized (lock) {
                return ringCount;
            }
        }

        @NonNull
        public OnsetSnapshot getRecentOnsets(long minMediaTimeUs, long maxMediaTimeUs) {
            synchronized (lock) {
                if (ringCount == 0 || maxMediaTimeUs < minMediaTimeUs) {
                    return new OnsetSnapshot(new long[0], new float[0]);
                }
                long[] tmpTimes = new long[ringCount];
                float[] tmpStrengths = new float[ringCount];
                int n = 0;
                for (int i = 0; i < ringCount; i++) {
                    int idx = (ringHead + i) % RING_CAPACITY;
                    long t = ringTimesUs[idx];
                    if (t >= minMediaTimeUs && t <= maxMediaTimeUs) {
                        tmpTimes[n] = t;
                        tmpStrengths[n] = ringStrengths[idx];
                        n++;
                    }
                }
                if (n == 0) {
                    return new OnsetSnapshot(new long[0], new float[0]);
                }
                // ترتيب زمني تصاعدي وإزالة التكرار في حال إعادة قراءة نفس المقطع بعد الرجوع للخلف
                Integer[] order = new Integer[n];
                for (int i = 0; i < n; i++) order[i] = i;
                Arrays.sort(order, (a, b) -> Long.compare(tmpTimes[a], tmpTimes[b]));

                long[] outTimes = new long[n];
                float[] outStrengths = new float[n];
                int m = 0;
                for (int i = 0; i < n; i++) {
                    long t = tmpTimes[order[i]];
                    float s = tmpStrengths[order[i]];
                    if (m > 0 && (t - outTimes[m - 1]) < 120_000L) {
                        if (s > outStrengths[m - 1]) {
                            outStrengths[m - 1] = s;
                        }
                        continue;
                    }
                    outTimes[m] = t;
                    outStrengths[m] = s;
                    m++;
                }
                return new OnsetSnapshot(Arrays.copyOf(outTimes, m), Arrays.copyOf(outStrengths, m));
            }
        }

        private static int bytesPerSample(int encoding) {
            switch (encoding) {
                case C.ENCODING_PCM_16BIT:
                    return 2;
                case C.ENCODING_PCM_24BIT:
                    return 3;
                case C.ENCODING_PCM_32BIT:
                case C.ENCODING_PCM_FLOAT:
                    return 4;
                default:
                    return -1;
            }
        }

        private static float extractSpeechFocusedMono(ByteBuffer buf,
                                                      int frameOffset,
                                                      int bytesPerSample,
                                                      int channels,
                                                      int encoding) {
            if (channels >= 6) {
                // في الصوت المحيطي 5.1/7.1 يتركز حوار الممثلين في القناة الوسطى (FC = index 2)
                float fl = readNormalizedSample(buf, frameOffset, encoding);
                float fr = readNormalizedSample(buf, frameOffset + bytesPerSample, encoding);
                float fc = readNormalizedSample(buf, frameOffset + 2 * bytesPerSample, encoding);
                return 0.64f * fc + 0.18f * (fl + fr);
            }
            if (channels == 1) {
                return readNormalizedSample(buf, frameOffset, encoding);
            }
            float left = readNormalizedSample(buf, frameOffset, encoding);
            float right = readNormalizedSample(buf, frameOffset + bytesPerSample, encoding);
            return 0.5f * (left + right);
        }

        private static float readNormalizedSample(ByteBuffer buf, int byteIndex, int encoding) {
            boolean le = buf.order() == ByteOrder.LITTLE_ENDIAN;
            switch (encoding) {
                case C.ENCODING_PCM_16BIT: {
                    short s = buf.getShort(byteIndex);
                    return s / 32768.0f;
                }
                case C.ENCODING_PCM_FLOAT: {
                    float v = buf.getFloat(byteIndex);
                    if (Float.isNaN(v) || Float.isInfinite(v)) return 0.0f;
                    return Math.max(-1.0f, Math.min(1.0f, v));
                }
                case C.ENCODING_PCM_24BIT: {
                    int b0 = buf.get(byteIndex) & 0xFF;
                    int b1 = buf.get(byteIndex + 1) & 0xFF;
                    int b2 = buf.get(byteIndex + 2) & 0xFF;
                    int val = le ? ((b2 << 24) | (b1 << 16) | (b0 << 8))
                                 : ((b0 << 24) | (b1 << 16) | (b2 << 8));
                    return (val >> 8) / 8388608.0f;
                }
                case C.ENCODING_PCM_32BIT: {
                    int s32 = buf.getInt(byteIndex);
                    return s32 / 2147483648.0f;
                }
                default:
                    return 0.0f;
            }
        }
    }

    /**
     * يغلف {@link AudioSink} لمراقبة التوقيت الفعلي لعينات الصوت المفكوكة دون تغيير أي بايت صوتي.
     */
    public static final class SpeechTrackingAudioSink extends ForwardingAudioSink {
        private final SpeechActivityTracker tracker;
        private volatile long outputStreamOffsetUs = C.TIME_UNSET;
        private int sinkSampleRate = 48_000;
        private int sinkFrameSize = 4;
        private long partialBufferPtsUs = C.TIME_UNSET;
        private long partialConsumedFrames = 0L;

        public SpeechTrackingAudioSink(@NonNull AudioSink sink,
                                       @NonNull SpeechActivityTracker tracker) {
            super(sink);
            this.tracker = tracker;
        }

        @Override
        public void configure(@NonNull Format inputFormat,
                              int specifiedBufferSize,
                              @Nullable int[] outputChannels) throws ConfigurationException {
            super.configure(inputFormat, specifiedBufferSize, outputChannels);
            try {
                int enc = inputFormat.pcmEncoding != Format.NO_VALUE
                        ? inputFormat.pcmEncoding
                        : C.ENCODING_PCM_16BIT;
                if (inputFormat.sampleRate > 0) {
                    sinkSampleRate = inputFormat.sampleRate;
                }
                int bps = SpeechActivityTracker.bytesPerSample(enc);
                int ch = Math.max(1, inputFormat.channelCount);
                sinkFrameSize = Math.max(1, (bps > 0 ? bps : 2) * ch);
                partialBufferPtsUs = C.TIME_UNSET;
                partialConsumedFrames = 0L;
                tracker.configure(inputFormat.sampleRate, inputFormat.channelCount, enc);
            } catch (Throwable ignored) {
            }
        }

        @Override
        public void setOutputStreamOffsetUs(long outputStreamOffsetUs) {
            this.outputStreamOffsetUs = outputStreamOffsetUs;
            super.setOutputStreamOffsetUs(outputStreamOffsetUs);
        }

        @Override
        public boolean handleBuffer(@NonNull ByteBuffer buffer,
                                    long presentationTimeUs,
                                    int encodedAccessUnitCount)
                throws InitializationException, WriteException {
            int posBefore = buffer.position();
            int limitBefore = buffer.limit();
            ByteOrder order = buffer.order();
            boolean handled = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount);
            int posAfter = buffer.position();
            int consumedEnd = posAfter > posBefore ? posAfter : (handled ? limitBefore : posBefore);
            if (consumedEnd > posBefore) {
                try {
                    long slicePtsUs = presentationTimeUs;
                    if (presentationTimeUs != C.TIME_UNSET) {
                        if (partialBufferPtsUs == presentationTimeUs && partialConsumedFrames > 0L) {
                            slicePtsUs = presentationTimeUs
                                    + (partialConsumedFrames * 1_000_000L / Math.max(1, sinkSampleRate));
                        } else {
                            partialBufferPtsUs = presentationTimeUs;
                            partialConsumedFrames = 0L;
                        }
                        partialConsumedFrames += (consumedEnd - posBefore) / Math.max(1, sinkFrameSize);
                    }
                    ByteBuffer dup = buffer.duplicate();
                    dup.order(order);
                    dup.position(posBefore);
                    dup.limit(consumedEnd);
                    tracker.processAcceptedPcm(dup, slicePtsUs, outputStreamOffsetUs);
                } catch (Throwable ignored) {
                }
            }
            if (handled) {
                partialBufferPtsUs = C.TIME_UNSET;
                partialConsumedFrames = 0L;
            }
            return handled;
        }

        @Override
        public void handleDiscontinuity() {
            partialBufferPtsUs = C.TIME_UNSET;
            partialConsumedFrames = 0L;
            tracker.onDiscontinuity();
            super.handleDiscontinuity();
        }

        @Override
        public void flush() {
            partialBufferPtsUs = C.TIME_UNSET;
            partialConsumedFrames = 0L;
            tracker.onDiscontinuity();
            super.flush();
        }

        @Override
        public void reset() {
            outputStreamOffsetUs = C.TIME_UNSET;
            partialBufferPtsUs = C.TIME_UNSET;
            partialConsumedFrames = 0L;
            tracker.resetAll();
            super.reset();
        }
    }

    // =========================================================================
    // 2) خوارزمية المطابقة التلقائية مع صوت الممثلين (Cross-Correlation)
    // =========================================================================

    public static final class SpeechAlignmentResult {
        public final boolean found;
        public final long recommendedOffsetMs;
        public final long deltaFromCurrentMs;
        public final int matchedPairs;
        public final float confidence;
        @NonNull
        public final String arabicMessage;

        public SpeechAlignmentResult(boolean found,
                                     long recommendedOffsetMs,
                                     long deltaFromCurrentMs,
                                     int matchedPairs,
                                     float confidence,
                                     @NonNull String arabicMessage) {
            this.found = found;
            this.recommendedOffsetMs = recommendedOffsetMs;
            this.deltaFromCurrentMs = deltaFromCurrentMs;
            this.matchedPairs = matchedPairs;
            this.confidence = confidence;
            this.arabicMessage = arabicMessage;
        }
    }

    public static final class ScaleAndOffsetAlignmentResult {
        public final boolean found;
        public final double recommendedScaleFactor;
        public final long recommendedOffsetMs;
        public final boolean scaleChanged;
        public final int matchedPairs;
        public final float confidence;
        @NonNull
        public final String arabicMessage;

        public ScaleAndOffsetAlignmentResult(boolean found,
                                             double recommendedScaleFactor,
                                             long recommendedOffsetMs,
                                             boolean scaleChanged,
                                             int matchedPairs,
                                             float confidence,
                                             @NonNull String arabicMessage) {
            this.found = found;
            this.recommendedScaleFactor = recommendedScaleFactor;
            this.recommendedOffsetMs = recommendedOffsetMs;
            this.scaleChanged = scaleChanged;
            this.matchedPairs = matchedPairs;
            this.confidence = confidence;
            this.arabicMessage = arabicMessage;
        }
    }

    /**
     * يبحث في نقرة واحدة عن كلٍّ من معامل انحراف سرعة الإطارات القياسي (23.976 &lt;-&gt; 25 / 24 &lt;-&gt; 25)
     * والإزاحة الدقيقة مع صوت الممثلين — بحيث حتى لو وصلت الحلقة للدقيقة 20+ وتراكم فرق 50 ثانية
     * لا يحتاج المستخدم للضغط اليدوي عشرات المرات.
     */
    @NonNull
    public static ScaleAndOffsetAlignmentResult alignSubtitlesToSpeechAndScale(@Nullable OnsetSnapshot onsets,
                                                                               @Nullable long[] cueMediaStartTimesUs,
                                                                               long currentMediaPosUs,
                                                                               long currentOffsetMs,
                                                                               double currentScaleFactor,
                                                                               long maxSearchLagMs) {
        double safeCurScale = SubtitleOffsetRenderersFactory.SubtitleOffsetState.clampScaleFactor(currentScaleFactor);
        SpeechAlignmentResult baseRes = alignSubtitlesToSpeech(
                onsets, cueMediaStartTimesUs, currentMediaPosUs, currentOffsetMs, safeCurScale, maxSearchLagMs);

        // قبل مرور 90 ثانية من الحلقة يكون الانحراف التدريجي صغيراً، فنكتفي بالإزاحة المباشرة
        if (currentMediaPosUs < 90_000_000L
                || onsets == null || onsets.size() < 2
                || cueMediaStartTimesUs == null || cueMediaStartTimesUs.length < 2) {
            return new ScaleAndOffsetAlignmentResult(
                    baseRes.found, safeCurScale, baseRes.recommendedOffsetMs, false,
                    baseRes.matchedPairs, baseRes.confidence, baseRes.arabicMessage);
        }

        double[] candidateScales = new double[]{
                SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT,
                SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_23976_TO_25,
                SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_25_TO_23976,
                SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_24_TO_25,
                SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_25_TO_24
        };

        double bestScale = safeCurScale;
        SpeechAlignmentResult bestRes = baseRes;
        long presetLagMs = Math.max(10_000L, Math.min(20_000L, maxSearchLagMs));

        for (double candScale : candidateScales) {
            if (Math.abs(candScale - safeCurScale) < 0.0003) {
                continue;
            }
            // عند تجربة معامل FPS قياسي تكون الإزاحة المتبقية قرب الصفر (مقدمة القناة ± بضع ثوانٍ)
            SpeechAlignmentResult rZero = alignSubtitlesToSpeech(
                    onsets, cueMediaStartTimesUs, currentMediaPosUs, 0L, candScale, presetLagMs);
            if (rZero.found && rZero.matchedPairs >= 3) {
                boolean beatsCurrent = !bestRes.found
                        || (rZero.confidence > bestRes.confidence + 0.09f)
                        || (rZero.matchedPairs > bestRes.matchedPairs && rZero.confidence >= bestRes.confidence + 0.04f);
                if (beatsCurrent) {
                    bestScale = candScale;
                    bestRes = rZero;
                }
            }
        }

        boolean scaleChanged = Math.abs(bestScale - safeCurScale) >= 0.0004;
        if (!bestRes.found) {
            return new ScaleAndOffsetAlignmentResult(
                    false, safeCurScale, currentOffsetMs, false,
                    baseRes.matchedPairs, baseRes.confidence, baseRes.arabicMessage);
        }
        if (scaleChanged) {
            String scaleStr = SubtitleOffsetRenderersFactory.SubtitleOffsetState.formatScaleFactor(bestScale);
            String msg = String.format(Locale.US,
                    T.tr("تم كشف انحراف سرعة النسخة (%s) ومطابقة الصوت تلقائياً ✓ (%s)", "Detected a release speed offset (%s) and matched the audio automatically ✓ (%s)"),
                    scaleStr, SubtitleTextUtil.formatOffset(bestRes.recommendedOffsetMs));
            return new ScaleAndOffsetAlignmentResult(
                    true, bestScale, bestRes.recommendedOffsetMs, true,
                    bestRes.matchedPairs, bestRes.confidence, msg);
        }
        return new ScaleAndOffsetAlignmentResult(
                true, bestScale, bestRes.recommendedOffsetMs, false,
                bestRes.matchedPairs, bestRes.confidence, bestRes.arabicMessage);
    }

    @NonNull
    public static SpeechAlignmentResult alignSubtitlesToSpeech(@Nullable OnsetSnapshot onsets,
                                                               @Nullable long[] cueMediaStartTimesUs,
                                                               long currentMediaPosUs,
                                                               long currentOffsetMs,
                                                               double currentScaleFactor,
                                                               long maxSearchLagMs) {
        if (onsets == null || onsets.size() == 0) {
            return new SpeechAlignmentResult(false, currentOffsetMs, 0L, 0, 0.0f,
                    T.tr("لم يُلتقط حوار صوتي كافٍ بعد — اترك الممثل يتحدث جملتين ثم اضغط مزامنة مع الصوت", "No speech captured yet — let the actor speak two lines, then tap Sync with audio"));
        }
        if (cueMediaStartTimesUs == null || cueMediaStartTimesUs.length == 0) {
            return new SpeechAlignmentResult(false, currentOffsetMs, 0L, 0, 0.0f,
                    T.tr("لا توجد جمل ترجمة نصية قريبة من هذا الموضع لمطابقتها مع الصوت", "No subtitle lines near this position to match against the audio"));
        }

        double safeScale = SubtitleOffsetRenderersFactory.SubtitleOffsetState.clampScaleFactor(currentScaleFactor);
        long safeMaxLagMs = Math.max(1_000L, Math.min(45_000L, maxSearchLagMs));

        // ضمان ترتيب بدايات الترجمة للبحث الثنائي السريع
        long[] sortedCues = cueMediaStartTimesUs.clone();
        Arrays.sort(sortedCues);

        int onsetCount = onsets.size();
        float[] onsetWeights = new float[onsetCount];
        float totalWeight = 0.0f;
        for (int i = 0; i < onsetCount; i++) {
            long ageUs = Math.max(0L, currentMediaPosUs - onsets.mediaTimesUs[i]);
            float recency = (float) Math.exp(-(double) ageUs / 35_000_000.0); // تركيز أعلى على آخر 35 ثانية
            float w = Math.max(0.2f, onsets.strengths[i]) * (0.45f + 0.55f * recency);
            onsetWeights[i] = w;
            totalWeight += w;
        }
        if (totalWeight <= 0.0f) {
            return new SpeechAlignmentResult(false, currentOffsetMs, 0L, 0, 0.0f,
                    T.tr("لم يُلتقط حوار واضح للمطابقة بعد", "No clear speech captured for matching yet"));
        }

        long minCandMs = Math.max(-SubtitleOffsetRenderersFactory.SubtitleOffsetState.MAX_EXTENDED_OFFSET_MS,
                currentOffsetMs - safeMaxLagMs);
        long maxCandMs = Math.min(SubtitleOffsetRenderersFactory.SubtitleOffsetState.MAX_EXTENDED_OFFSET_MS,
                currentOffsetMs + safeMaxLagMs);

        // المرحلة 1: مسح شبكي بخطوة 40ms
        long coarseStepMs = 40L;
        int gridLen = (int) ((maxCandMs - minCandMs) / coarseStepMs) + 1;
        double[] gridScores = new double[gridLen];
        double bestCoarseScore = -1.0;
        int bestCoarseIdx = 0;

        for (int g = 0; g < gridLen; g++) {
            long candMs = minCandMs + g * coarseStepMs;
            double score = scoreCandidateOffset(
                    onsets.mediaTimesUs, onsetWeights, sortedCues,
                    candMs, currentOffsetMs, safeMaxLagMs, safeScale);
            gridScores[g] = score;
            if (score > bestCoarseScore) {
                bestCoarseScore = score;
                bestCoarseIdx = g;
            }
        }

        // حساب ثاني أعلى قمة مستقلة (تبتعد أكثر من 650ms عن القمة الأولى) لقياس موثوقية التطابق
        double secondPeakScore = 0.0;
        for (int g = 0; g < gridLen; g++) {
            if (Math.abs((g - bestCoarseIdx) * coarseStepMs) > 650L && gridScores[g] > secondPeakScore) {
                secondPeakScore = gridScores[g];
            }
        }

        // المرحلة 2: تدقيق بدقة 10ms حول أفضل قمة
        long fineCenterMs = minCandMs + bestCoarseIdx * coarseStepMs;
        long fineMinMs = Math.max(minCandMs, fineCenterMs - 80L);
        long fineMaxMs = Math.min(maxCandMs, fineCenterMs + 80L);
        long bestOffsetMs = fineCenterMs;
        double bestFineScore = bestCoarseScore;
        for (long candMs = fineMinMs; candMs <= fineMaxMs; candMs += 10L) {
            double score = scoreCandidateOffset(
                    onsets.mediaTimesUs, onsetWeights, sortedCues,
                    candMs, currentOffsetMs, safeMaxLagMs, safeScale);
            if (score > bestFineScore) {
                bestFineScore = score;
                bestOffsetMs = candMs;
            }
        }

        int matchedPairs = countMatchedPairs(onsets.mediaTimesUs, sortedCues, bestOffsetMs, safeScale, 360_000L);
        float normalizedFit = (float) Math.min(1.0, bestFineScore / Math.max(0.25f, totalWeight * 0.65f));
        float prominence = secondPeakScore <= 1e-6
                ? 1.0f
                : (float) Math.min(1.0, Math.max(0.0, (bestFineScore - secondPeakScore) / Math.max(1e-6, bestFineScore)));
        float pairFactor = matchedPairs >= 3 ? 1.0f : (matchedPairs == 2 ? 0.82f : (matchedPairs == 1 ? 0.52f : 0.0f));
        float confidence = Math.max(0.0f, Math.min(1.0f, (0.55f * normalizedFit + 0.45f * prominence) * pairFactor));

        // اشتراط وضوح القمة (prominence) لمنع الانجراف العشوائي أثناء الأغاني أو الموسيقى الإيقاعية
        boolean distinctPeak = onsetCount <= 1 ? prominence >= 0.25f : prominence >= 0.16f;
        boolean enoughCoverage = onsetCount < 6 || normalizedFit >= 0.22f;
        boolean reliable = distinctPeak && enoughCoverage
                && ((matchedPairs >= 2 && confidence >= 0.34f)
                || (matchedPairs == 1 && onsetCount == 1 && confidence >= 0.45f));
        if (!reliable) {
            return new SpeechAlignmentResult(false, currentOffsetMs, 0L, matchedPairs, confidence,
                    T.tr("الحوار الحالي قصير أو تتخلله موسيقى — انتظر جملتين إضافيتين وجرّب مرة أخرى", "The current speech is short or has music over it — wait two more lines and try again"));
        }

        long deltaMs = bestOffsetMs - currentOffsetMs;
        String msg;
        if (Math.abs(deltaMs) <= 120L) {
            msg = T.tr("الترجمة متطابقة فعلاً مع صوت الممثلين ✓ (", "Subtitles already match the actors' voices ✓ (") + SubtitleTextUtil.formatOffset(bestOffsetMs) + ")";
        } else if (deltaMs < 0L) {
            msg = String.format(Locale.US,
                    T.tr("تمت المزامنة مع الصوت ✓ — قُدّمت الترجمة %.2f ثانية لتطابق الكلام (%s)", "Synced with the audio ✓ — subtitles advanced by %.2f seconds to match the speech (%s)"),
                    Math.abs(deltaMs) / 1000.0, SubtitleTextUtil.formatOffset(bestOffsetMs));
        } else {
            msg = String.format(Locale.US,
                    T.tr("تمت المزامنة مع الصوت ✓ — أُخّرت الترجمة %.2f ثانية لتطابق الكلام (%s)", "Synced with the audio ✓ — subtitles delayed by %.2f seconds to match the speech (%s)"),
                    deltaMs / 1000.0, SubtitleTextUtil.formatOffset(bestOffsetMs));
        }
        return new SpeechAlignmentResult(true, bestOffsetMs, deltaMs, matchedPairs, confidence, msg);
    }

    private static double scoreCandidateOffset(long[] speechTimesUs,
                                               float[] weights,
                                               long[] sortedCuesUs,
                                               long candidateOffsetMs,
                                               long currentOffsetMs,
                                               long maxLagMs,
                                               double scaleFactor) {
        long offsetUs = candidateOffsetMs * 1000L;
        double sigmaUs = 185_000.0; // نافذة غاوسية بعرض ~185ms
        double twoSigmaSq = 2.0 * sigmaUs * sigmaUs;
        double sum = 0.0;

        for (int i = 0; i < speechTimesUs.length; i++) {
            long speechUs = speechTimesUs[i];
            // نبحث عن أقرب جملة ترجمة q تحقق: (q + offsetUs) / scaleFactor ≈ speechUs
            // أي q ≈ speechUs * scaleFactor - offsetUs (غالباً تظهر الترجمة قبل الكلام بـ ~30ms أو معه)
            long targetCueUs = Math.round((double) speechUs * scaleFactor) - offsetUs - 25_000L;
            long nearestCueUs = findNearestValue(sortedCuesUs, targetCueUs);
            double presentationUs = ((double) nearestCueUs + (double) offsetUs) / scaleFactor;
            double diffUs = presentationUs - (double) speechUs;
            if (Math.abs(diffUs) <= 550_000.0) {
                sum += (double) weights[i] * Math.exp(-(diffUs * diffUs) / twoSigmaSq);
            }
        }
        // تفضيل طفيف جداً للإزاحة الأقرب عند تساوي قمتين متطابقتين
        double prior = 1.0 - 0.03 * ((double) Math.abs(candidateOffsetMs - currentOffsetMs) / Math.max(1000.0, maxLagMs));
        return sum * prior;
    }

    private static int countMatchedPairs(long[] speechTimesUs,
                                         long[] sortedCuesUs,
                                         long offsetMs,
                                         double scaleFactor,
                                         long toleranceUs) {
        long offsetUs = offsetMs * 1000L;
        int matched = 0;
        for (long speechUs : speechTimesUs) {
            long targetCueUs = Math.round((double) speechUs * scaleFactor) - offsetUs;
            long nearestCueUs = findNearestValue(sortedCuesUs, targetCueUs);
            long presentationUs = Math.round(((double) nearestCueUs + (double) offsetUs) / scaleFactor);
            if (Math.abs(presentationUs - speechUs) <= toleranceUs) {
                matched++;
            }
        }
        return matched;
    }

    private static long findNearestValue(long[] sorted, long target) {
        int idx = Arrays.binarySearch(sorted, target);
        if (idx >= 0) {
            return sorted[idx];
        }
        int ins = -idx - 1;
        if (ins <= 0) return sorted[0];
        if (ins >= sorted.length) return sorted[sorted.length - 1];
        long before = sorted[ins - 1];
        long after = sorted[ins];
        return (target - before) <= (after - target) ? before : after;
    }

    // =========================================================================
    // 3) قفل الانحراف التدريجي («كانت زابطة بأول الحلقة»)
    // =========================================================================

    public static final class DriftLockResult {
        public final boolean success;
        public final double scaleFactor;
        public final long offsetMs;
        @NonNull
        public final String arabicMessage;

        public DriftLockResult(boolean success,
                               double scaleFactor,
                               long offsetMs,
                               @NonNull String arabicMessage) {
            this.success = success;
            this.scaleFactor = scaleFactor;
            this.offsetMs = offsetMs;
            this.arabicMessage = arabicMessage;
        }
    }

    @NonNull
    public static DriftLockResult solveFromStartAnchor(long currentMediaPosUs,
                                                       double currentScaleFactor,
                                                       long currentOffsetMs) {
        return solveProgressiveDrift(0L, 0L, currentMediaPosUs, currentScaleFactor, currentOffsetMs);
    }

    @NonNull
    public static DriftLockResult solveProgressiveDrift(long anchor1MediaUs,
                                                        long anchor1CueQueryUs,
                                                        long currentMediaPosUs,
                                                        double currentScaleFactor,
                                                        long currentOffsetMs) {
        long spanUs = currentMediaPosUs - anchor1MediaUs;
        if (spanUs < MIN_ANCHOR_SPAN_US) {
            return new DriftLockResult(false, currentScaleFactor, currentOffsetMs,
                    T.tr("قدّم الفيديو لبعد أول دقيقة من الحلقة، زبط السطر الحالي، ثم اضغط التثبيت ليحسب سرعة الحلقة بدقة", "Seek the video past the first minute of the episode, align the current line, then tap Lock to compute the episode speed precisely"));
        }

        double safeCurScale = SubtitleOffsetRenderersFactory.SubtitleOffsetState.clampScaleFactor(currentScaleFactor);
        long currentCueQueryUs = Math.round((double) currentMediaPosUs * safeCurScale) - currentOffsetMs * 1000L;
        long cueSpanUs = currentCueQueryUs - anchor1CueQueryUs;
        if (cueSpanUs <= 0L) {
            return new DriftLockResult(false, currentScaleFactor, currentOffsetMs,
                    T.tr("تعذر حساب السرعة لأن نقطة المقارنة غير صالحة", "Couldn't compute the speed because the comparison point is invalid"));
        }

        double rawScale = (double) cueSpanUs / (double) spanUs;
        if (Double.isNaN(rawScale) || Double.isInfinite(rawScale)
                || rawScale < SubtitleOffsetRenderersFactory.SubtitleOffsetState.MIN_SCALE_FACTOR
                || rawScale > SubtitleOffsetRenderersFactory.SubtitleOffsetState.MAX_SCALE_FACTOR) {
            return new DriftLockResult(false, currentScaleFactor, currentOffsetMs,
                    T.tr("فرق التوقيت كبير جداً كفاصل إعلاني وليس انحرافاً تدريجياً — استعمل أزرار (− / +) أو مزامنة الصوت", "The timing difference is too large for a progressive drift (like an ad break) — use the (− / +) buttons or Sync with audio"));
        }

        // إذا كانت النسبة مطابقة تقريباً لمعاملات تحويل السينما/التلفزيون القياسية (23.976 <-> 25 أو 24 <-> 25) نلتقطها بدقة
        double snappedScale = rawScale;
        for (double preset : SubtitleOffsetRenderersFactory.SubtitleOffsetState.FPS_PRESET_SCALES) {
            if (Math.abs(rawScale - preset) <= 0.00045) {
                snappedScale = preset;
                break;
            }
        }
        double finalScale = SubtitleOffsetRenderersFactory.SubtitleOffsetState.clampScaleFactor(snappedScale);
        // نحسب الإزاحة بحيث يبقى السطر الحالي عند currentMediaPosUs مطابقاً للثانية الحالية تماماً دون أي قفزة
        long newOffsetUs = Math.round((double) currentMediaPosUs * finalScale) - currentCueQueryUs;
        long maxOffUs = SubtitleOffsetRenderersFactory.SubtitleOffsetState.MAX_EXTENDED_OFFSET_MS * 1000L;
        long clampedOffsetMs = Math.max(-maxOffUs, Math.min(maxOffUs, newOffsetUs)) / 1000L;

        String scaleStr = SubtitleOffsetRenderersFactory.SubtitleOffsetState.formatScaleFactor(finalScale);
        String msg = T.tr("تم تثبيت سرعة الترجمة لنهاية الحلقة ✓ (", "Subtitle speed locked until the end of the episode ✓ (") + scaleStr
                + T.tr(") — لن تنزاح عند التقديم أو التسريع بعد الآن", ") — it won't drift when seeking or speeding up anymore");
        return new DriftLockResult(true, finalScale, clampedOffsetMs, msg);
    }

    // =========================================================================
    // 4) التشخيص الذكي الواضح بالعربية (لمعرفة مصدر المشكلة فوراً)
    // =========================================================================

    public static final class SyncDiagnosis {
        @NonNull
        public final String badgeText;
        @NonNull
        public final String detailText;
        public final boolean playerHealthy;
        public final boolean needsVoiceSync;
        public final boolean needsDriftLock;

        public SyncDiagnosis(@NonNull String badgeText,
                             @NonNull String detailText,
                             boolean playerHealthy,
                             boolean needsVoiceSync,
                             boolean needsDriftLock) {
            this.badgeText = badgeText;
            this.detailText = detailText;
            this.playerHealthy = playerHealthy;
            this.needsVoiceSync = needsVoiceSync;
            this.needsDriftLock = needsDriftLock;
        }
    }

    @NonNull
    public static SyncDiagnosis diagnose(boolean hasActiveSubtitle,
                                         int bufferedCueCount,
                                         int droppedVideoFrames,
                                         float playbackSpeed,
                                         long currentPosMs,
                                         long currentOffsetMs,
                                         double currentScaleFactor,
                                         @Nullable SpeechAlignmentResult liveVoiceCheck) {
        boolean clockHealthy = droppedVideoFrames < 45;
        if (!hasActiveSubtitle) {
            return new SyncDiagnosis(
                    T.tr("لا توجد ترجمة مفعّلة حالياً", "No subtitle is active right now"),
                    T.tr("اختر مسار ترجمة مدمجاً أو ابحث عن ترجمة للحلقة من قائمة الترجمة.", "Pick an embedded subtitle track or search for the episode's subtitle from the subtitles list."),
                    clockHealthy, false, false);
        }
        if (!clockHealthy) {
            return new SyncDiagnosis(
                    T.tr("تنبيه: ضغط عالٍ على فك تشفير الفيديو قد يسبب تأخراً طفيفاً", "Warning: high video decoding load may cause a slight delay"),
                    T.tr("جرّب خفض الجودة أو السرعة إذا لاحظت تقطيعاً في الصورة مع الصوت.", "Try lowering the quality or speed if you notice video stutter with the audio."),
                    false, false, false);
        }

        if (liveVoiceCheck != null && liveVoiceCheck.found && liveVoiceCheck.confidence >= 0.42f) {
            long absDelta = Math.abs(liveVoiceCheck.deltaFromCurrentMs);
            if (absDelta <= 260L) {
                String speedNote = Math.abs(playbackSpeed - 1.0f) > 0.05f
                        ? String.format(Locale.US, T.tr(" (عند سرعة %.2gx)", " (at %.2gx speed)"), playbackSpeed)
                        : "";
                return new SyncDiagnosis(
                        T.tr("المشغل والترجمة متطابقان مع الصوت ✓", "Player and subtitles match the audio ✓") + speedNote,
                        T.tr("ساعة الصوت والفيديو والترجمة متزامنة بدقة.", "The audio, video and subtitle clocks are precisely in sync."),
                        true, false, false);
            }
            boolean late = liveVoiceCheck.deltaFromCurrentMs < 0L;
            String dir = late ? T.tr("متأخرة", "late") : T.tr("سابقة", "early");
            double sec = absDelta / 1000.0;
            if (currentPosMs >= 150_000L && Math.abs(currentScaleFactor - 1.0) < 0.0003) {
                return new SyncDiagnosis(
                        String.format(Locale.US, T.tr("المشغل سليم ✓ · الترجمة %s بـ %.1fث (اختلاف سرعة النسخة)", "Player is healthy ✓ · subtitles are %s by %.1fs (release speed difference)"), dir, sec),
                        (late ? T.tr("الترجمة بتطلع بعد الكلام (اضغط −)", "Subtitles appear after the speech (tap −)") : T.tr("الترجمة بتطلع قبل الكلام (اضغط +)", "Subtitles appear before the speech (tap +)"))
                                + T.tr(" — أو «🎙 مزامنة مع الصوت» ثم «🔒 ثبّتها» لقفلها لنهاية الحلقة.", " — or use “🎙 Sync with audio” then “🔒 Lock it” to lock it to the end of the episode."),
                        true, true, true);
            }
            return new SyncDiagnosis(
                    String.format(Locale.US, T.tr("المشغل سليم ✓ · ملف الترجمة %s عن الكلام بـ %.1fث", "Player is healthy ✓ · the subtitle file is %s of the speech by %.1fs"), dir, sec),
                    late
                            ? T.tr("الترجمة بتطلع بعد الكلام — اضغط «−» أو «🎙 مزامنة مع الصوت».", "Subtitles appear after the speech — tap “−” or “🎙 Sync with audio”.")
                            : T.tr("الترجمة بتطلع قبل الكلام — اضغط «+» أو «🎙 مزامنة مع الصوت».", "Subtitles appear before the speech — tap “+” or “🎙 Sync with audio”."),
                    true, true, false);
        }

        if (Math.abs(currentScaleFactor - 1.0) >= 0.0003) {
            return new SyncDiagnosis(
                    T.tr("المشغل سليم ✓ · قفل السرعة لنهاية الحلقة مفعّل (", "Player is healthy ✓ · speed lock until the end of the episode is on (")
                            + SubtitleOffsetRenderersFactory.SubtitleOffsetState.formatScaleFactor(currentScaleFactor) + ")",
                    T.tr("يتم تعويض فرق سرعة ملف الترجمة تلقائياً طوال الحلقة.", "The subtitle file's speed difference is compensated automatically throughout the episode."),
                    true, false, false);
        }

        if (bufferedCueCount == 0 && currentPosMs > 20_000L) {
            return new SyncDiagnosis(
                    T.tr("المشغل سليم ✓ · بانتظار أول جملة حوار في هذا المقطع", "Player is healthy ✓ · waiting for the first dialogue line in this segment"),
                    T.tr("لا توجد جمل في مسار الترجمة عند هذه اللحظة بعد.", "There are no cues in the subtitle track at this moment yet."),
                    true, false, false);
        }

        return new SyncDiagnosis(
                T.tr("المشغل سليم ١٠٠٪ ✓ · الساعة الصوتية مضبوطة", "Player is 100% healthy ✓ · the audio clock is in sync"),
                T.tr("تسريع الحلقة ×2 ما بيحرّك الترجمة؛ إذا انزاحت فالسبب ملف الترجمة نفسه — المزامنة التلقائية 🤖 بتصلحها، أو: بعد الكلام ← −  ·  قبل الكلام ← +", "Speeding the episode up ×2 doesn't shift the subtitles; if they drift, the subtitle file itself is the cause — auto sync 🤖 fixes it, or: after speech ← −  ·  before speech ← +"),
                true, false, false);
    }

    // =========================================================================
    // 5) دمج الترجمة المزامَنة داخل ملف الفيديو نفسه (بدون إعادة ترميز)
    // =========================================================================

    public interface MuxCallback {
        void onSuccess(@NonNull File mergedVideoFile);

        void onError(@NonNull String arabicErrorMessage);
    }

    public static final class MuxTask {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private volatile Process activeProcess;

        public void cancel() {
            if (cancelled.compareAndSet(false, true)) {
                Process p = activeProcess;
                if (p != null) {
                    try {
                        p.destroy();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        public boolean isCancelled() {
            return cancelled.get();
        }
    }

    @NonNull
    public static List<String> buildMuxCommand(@NonNull File ffmpegBin,
                                               @NonNull File inputVideo,
                                               @NonNull File syncedSrtFile,
                                               @NonNull File outputVideo,
                                               boolean mp4Container) {
        boolean tsInput = inputVideo.getName().toLowerCase(Locale.US).endsWith(".ts");
        List<String> cmd = new ArrayList<>();
        cmd.add(ffmpegBin.getAbsolutePath());
        cmd.add("-y");
        cmd.add("-i");
        cmd.add(inputVideo.getAbsolutePath());
        cmd.add("-f");
        cmd.add("srt");
        cmd.add("-i");
        cmd.add(syncedSrtFile.getAbsolutePath());
        cmd.add("-map");
        cmd.add("0:v:0");
        cmd.add("-map");
        cmd.add("0:a?");
        cmd.add("-map");
        cmd.add("1:0");
        if (!mp4Container) {
            // في حاويات MKV نحافظ أيضاً على بقية مسارات الترجمة المدمجة الأخرى إلى جانب المسار العربي المزامَن
            cmd.add("-map");
            cmd.add("0:s?");
        }
        cmd.add("-c:v");
        cmd.add("copy");
        cmd.add("-c:a");
        cmd.add("copy");
        if (mp4Container && tsInput) {
            cmd.add("-bsf:a");
            cmd.add("aac_adtstoasc");
        }
        if (mp4Container) {
            cmd.add("-c:s");
            cmd.add("mov_text");
            cmd.add("-disposition:s:0");
            cmd.add("default");
        } else {
            cmd.add("-c:s");
            cmd.add("copy");
            cmd.add("-c:s:0");
            cmd.add("srt");
            cmd.add("-disposition:s");
            cmd.add("0");
            cmd.add("-disposition:s:0");
            cmd.add("default");
        }
        cmd.add("-metadata:s:s:0");
        cmd.add("language=ara");
        cmd.add("-metadata:s:s:0");
        cmd.add("title=Arabic (Synced)");
        if (mp4Container) {
            cmd.add("-movflags");
            cmd.add("+faststart");
        }
        cmd.add(outputVideo.getAbsolutePath());
        return cmd;
    }

    public static boolean isMuxSupportedContainer(@Nullable File videoFile) {
        if (videoFile == null) return false;
        String name = videoFile.getName().toLowerCase(Locale.US);
        return name.endsWith(".mp4")
                || name.endsWith(".m4v")
                || name.endsWith(".mov")
                || name.endsWith(".mkv")
                || name.endsWith(".ts");
    }

    public static final class SyncMuxOutcome {
        @Nullable
        public final File mergedFile;
        @NonNull
        public final String errorMessage;

        private SyncMuxOutcome(@Nullable File mergedFile, @NonNull String errorMessage) {
            this.mergedFile = mergedFile;
            this.errorMessage = errorMessage;
        }
    }

    /**
     * دمج متزامن (على خيط خلفي) يُستخدم من كلٍّ من المشغل وخدمة التنزيل {@link DownloadService}،
     * مع بديل تلقائي لمجلد التطبيق {@code Download/MyPlyr} على Android 11–14 إذا منع Scoped Storage
     * تعديل ملف فيديو أصلي أنشأه تطبيق آخر.
     */
    @NonNull
    public static SyncMuxOutcome muxSyncedSubtitleIntoFileSync(@NonNull Context ctx,
                                                               @NonNull File inputVideo,
                                                               @NonNull String rawSubtitleText,
                                                               double scaleFactor,
                                                               long offsetMs,
                                                               @Nullable MuxTask task) {
        return muxSyncedSubtitleIntoFileSync(
                ctx, inputVideo, rawSubtitleText, scaleFactor, offsetMs, true, task);
    }

    @NonNull
    static SyncMuxOutcome muxSyncedSubtitleIntoFileSync(@NonNull Context ctx,
                                                        @NonNull File inputVideo,
                                                        @NonNull String rawSubtitleText,
                                                        double scaleFactor,
                                                        long offsetMs,
                                                        boolean allowInPlaceReplace,
                                                        @Nullable MuxTask task) {
        Context a = ctx.getApplicationContext();
        Context app = a != null ? a : ctx;
        File tmpSrt = null;
        File tmpOutVideo = null;
        try {
            if (!inputVideo.exists() || !inputVideo.isFile()) {
                return new SyncMuxOutcome(null, T.tr("ملف الحلقة المحلي غير موجود", "The local episode file doesn't exist"));
            }
            if (!isMuxSupportedContainer(inputVideo)) {
                return new SyncMuxOutcome(null, T.tr("صيغة ملف الفيديو لا تدعم الدمج الفوري — تم ربط الترجمة بالحلقة تلقائياً", "The video file format doesn't support direct muxing — the subtitle was linked to the episode automatically"));
            }
            String cleanSrt = SubtitleTextUtil.toCleanSrt(rawSubtitleText, scaleFactor, offsetMs);
            if (cleanSrt.trim().isEmpty()) {
                return new SyncMuxOutcome(null, T.tr("ملف الترجمة فارغ أو غير صالح للدمج", "The subtitle file is empty or invalid for muxing"));
            }

            try {
                FFmpeg.getInstance().init(app);
            } catch (Throwable t) {
                Log.w(TAG, "FFmpeg init note: " + t.getMessage());
            }

            String nativeDir = app.getApplicationInfo().nativeLibraryDir;
            File ffmpegBin = nativeDir != null ? new File(nativeDir, "libffmpeg.so") : null;
            if (ffmpegBin == null || !ffmpegBin.exists()) {
                return new SyncMuxOutcome(null, T.tr("مكتبة الدمج FFmpeg غير متاحة على هذا الجهاز", "The FFmpeg muxing library isn't available on this device"));
            }

            File cacheDir = new File(app.getCacheDir(), "subs_mux");
            if (!cacheDir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                cacheDir.mkdirs();
            }
            tmpSrt = new File(cacheDir, "mux_" + System.currentTimeMillis() + ".srt");
            try (FileOutputStream fos = new FileOutputStream(tmpSrt, false)) {
                fos.write(cleanSrt.getBytes(StandardCharsets.UTF_8));
            }

            String origName = inputVideo.getName();
            String lowerName = origName.toLowerCase(Locale.US);
            boolean mkvContainer = lowerName.endsWith(".mkv");
            boolean mp4Container = !mkvContainer;
            boolean tsInput = lowerName.endsWith(".ts");
            String ext = mkvContainer ? ".mkv" : ".mp4";

            File videoDir = inputVideo.getParentFile();
            List<File> fallbackDirs = resolveCandidateFallbackDirs(app, ext);
            File primaryFallbackDir = fallbackDirs.isEmpty() ? null : fallbackDirs.get(0);

            List<File> candidateWorkDirs = new ArrayList<>(4);
            if (allowInPlaceReplace) {
                File selectedPrimary = selectPrimaryMuxWorkDir(inputVideo, videoDir, primaryFallbackDir, ext);
                if (selectedPrimary != null) {
                    candidateWorkDirs.add(selectedPrimary);
                }
            }
            for (File fb : fallbackDirs) {
                if (fb != null && !candidateWorkDirs.contains(fb)) {
                    candidateWorkDirs.add(fb);
                }
            }
            if (candidateWorkDirs.isEmpty()) {
                return new SyncMuxOutcome(null, T.tr("مجلد الفيديو محمي ضد التعديل — تم حفظ وربط الترجمة تلقائياً بالحلقة", "The video folder is protected from modification — the subtitle was saved and linked to the episode automatically"));
            }

            long origLen = inputVideo.length();
            long minExpectedBytes = origLen < 2048L
                    ? Math.max(64L, origLen / 2L)
                    : Math.max(1024L, (long) (origLen * 0.50));

            File workDir = null;
            boolean muxOk = false;
            for (int d = 0; d < candidateWorkDirs.size(); d++) {
                File candDir = candidateWorkDirs.get(d);
                if (d > 0) {
                    Log.w(TAG, "Mux retrying in fallback workDir #" + d + ": " + candDir.getAbsolutePath());
                }
                deleteQuietly(tmpOutVideo);
                tmpOutVideo = new File(candDir, stripVideoExtension(origName) + "_muxtmp_" + System.currentTimeMillis() + ext);
                deleteQuietly(tmpOutVideo);
                muxOk = runFfmpegMuxPass(app, ffmpegBin, inputVideo, tmpSrt, tmpOutVideo, mp4Container, minExpectedBytes, task);
                if (task != null && task.isCancelled()) {
                    deleteQuietly(tmpOutVideo);
                    return new SyncMuxOutcome(null, "");
                }
                if (muxOk) {
                    workDir = candDir;
                    break;
                }
            }

            if (!muxOk || workDir == null || tmpOutVideo == null) {
                deleteQuietly(tmpOutVideo);
                return new SyncMuxOutcome(null, T.tr("تعذر دمج الترجمة داخل الحاوية — تم حفظ التوقيت وربطها بالحلقة تلقائياً", "Couldn't mux the subtitle into the container — the timing was saved and it was linked to the episode automatically"));
            }

            // 1) محاولة استبدال ذري في نفس المجلد إذا كان النظام يسمح بتعديل الملف الأصلي
            if (allowInPlaceReplace && videoDir != null && videoDir.equals(workDir)) {
                File desiredTarget = tsInput
                        ? new File(videoDir, stripVideoExtension(origName) + ".mp4")
                        : inputVideo;
                if (desiredTarget.equals(inputVideo)) {
                    File backupVideo = new File(videoDir, origName + ".bak_orig");
                    deleteQuietly(backupVideo);
                    if (!backupVideo.exists() && inputVideo.renameTo(backupVideo)) {
                        if (tmpOutVideo.renameTo(inputVideo)) {
                            deleteQuietly(backupVideo);
                            SubtitleStore.get(app).markVideoHasBakedSubtitle(inputVideo);
                            scanMediaQuietly(app, inputVideo);
                            return new SyncMuxOutcome(inputVideo, "");
                        } else {
                            //noinspection ResultOfMethodCallIgnored
                            backupVideo.renameTo(inputVideo);
                        }
                    }
                } else {
                    deleteQuietly(desiredTarget);
                    if (!desiredTarget.exists() && tmpOutVideo.renameTo(desiredTarget)) {
                        deleteQuietly(inputVideo);
                        SubtitleStore.get(app).markVideoHasBakedSubtitle(desiredTarget);
                        scanMediaQuietly(app, desiredTarget);
                        return new SyncMuxOutcome(desiredTarget, "");
                    }
                }
            }

            // 2) بديل Android 11–14 Scoped Storage: نحاول أولاً وضع النسخة المدمجة في مجلد التنزيلات العام MyPlyr،
            // وإلا في المجلد الذي نجح فيه الدمج (مثل getExternalFilesDir الخالي من قيود FUSE)
            List<File> targetDirs = new ArrayList<>(fallbackDirs.size() + 1);
            for (File fb : fallbackDirs) {
                if (fb != null && !targetDirs.contains(fb)) {
                    targetDirs.add(fb);
                }
            }
            if (!targetDirs.contains(workDir)) {
                targetDirs.add(workDir);
            }
            for (File outDir : targetDirs) {
                File fallbackTarget = resolveCollisionFreeTarget(outDir, stripVideoExtension(origName) + T.tr(" (مدمج)", " (muxed)"), ext);
                boolean moved = outDir.equals(workDir)
                        ? (tmpOutVideo.renameTo(fallbackTarget) || moveByCopy(tmpOutVideo, fallbackTarget))
                        : moveByCopy(tmpOutVideo, fallbackTarget);
                if (moved) {
                    deleteQuietly(tmpOutVideo);
                    SubtitleStore.get(app).markVideoHasBakedSubtitle(fallbackTarget);
                    scanMediaQuietly(app, fallbackTarget);
                    return new SyncMuxOutcome(fallbackTarget, "");
                }
            }

            deleteQuietly(tmpOutVideo);
            return new SyncMuxOutcome(null, T.tr("تعذر حفظ ملف الحلقة المدمج بسبب صلاحيات التخزين", "Couldn't save the muxed episode file due to storage permissions"));
        } catch (Throwable t) {
            Log.e(TAG, "muxSyncedSubtitleIntoFileSync failed: " + t.getMessage(), t);
            deleteQuietly(tmpOutVideo);
            return new SyncMuxOutcome(null, T.tr("حدث خطأ أثناء دمج الترجمة: ", "An error occurred while muxing the subtitle: ") + t.getMessage());
        } finally {
            deleteQuietly(tmpSrt);
        }
    }

    private static boolean runFfmpegMuxPass(@NonNull Context app,
                                            @NonNull File ffmpegBin,
                                            @NonNull File inputVideo,
                                            @NonNull File tmpSrt,
                                            @NonNull File tmpOutVideo,
                                            boolean mp4Container,
                                            long minExpectedBytes,
                                            @Nullable MuxTask task) {
        Process proc = null;
        try {
            List<String> cmd = buildMuxCommand(ffmpegBin, inputVideo, tmpSrt, tmpOutVideo, mp4Container);
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);

            File ytdlBase = new File(app.getNoBackupFilesDir(), "youtubedl-android");
            File ffmpegLib = new File(ytdlBase, "packages/ffmpeg/usr/lib");
            File pythonLib = new File(ytdlBase, "packages/python/usr/lib");
            Map<String, String> env = pb.environment();
            String existingLd = env.get("LD_LIBRARY_PATH");
            String ld = ffmpegLib.getAbsolutePath() + ":" + pythonLib.getAbsolutePath();
            if (existingLd != null && !existingLd.isEmpty()) {
                ld = ld + ":" + existingLd;
            }
            env.put("LD_LIBRARY_PATH", ld);

            proc = pb.start();
            if (task != null) {
                task.activeProcess = proc;
                if (task.isCancelled()) {
                    try {
                        proc.destroy();
                    } catch (Throwable ignored) {
                    }
                }
            }
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                while (reader.readLine() != null) {
                    if (task != null && task.isCancelled()) {
                        break;
                    }
                }
            }
            int exitCode = proc.waitFor();
            if (task != null) {
                task.activeProcess = null;
                if (task.isCancelled()) {
                    return false;
                }
            }
            return exitCode == 0 && tmpOutVideo.exists() && tmpOutVideo.length() >= minExpectedBytes;
        } catch (Throwable t) {
            Log.w(TAG, "runFfmpegMuxPass error in " + tmpOutVideo.getParent() + ": " + t.getMessage());
            if (task != null) {
                task.activeProcess = null;
            }
            if (proc != null) {
                try {
                    proc.destroy();
                } catch (Throwable ignored) {
                }
            }
            return false;
        }
    }

    static boolean canModifyExistingFile(@Nullable File existingFile) {
        if (existingFile == null || !existingFile.exists() || !existingFile.isFile()) {
            return false;
        }
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(existingFile, "rw")) {
            return raf.length() >= 0L;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean canActuallyCreateFileInDir(@Nullable File dir) {
        return canActuallyCreateFileInDir(dir, ".mp4");
    }

    static boolean canActuallyCreateFileInDir(@Nullable File dir, @Nullable String probeExt) {
        if (dir == null) return false;
        File probe = null;
        try {
            if (!dir.exists() && !dir.mkdirs()) {
                return false;
            }
            if (!dir.isDirectory()) {
                return false;
            }
            String safeExt = (probeExt != null && probeExt.startsWith(".") && probeExt.length() >= 2)
                    ? probeExt
                    : ".mp4";
            probe = new File(dir, "myplyr_probe_" + System.nanoTime() + safeExt);
            try (FileOutputStream fos = new FileOutputStream(probe, false)) {
                fos.write(1);
                fos.flush();
            }
            boolean ok = probe.exists() && probe.length() == 1L;
            deleteQuietly(probe);
            return ok;
        } catch (Throwable ignored) {
            deleteQuietly(probe);
            return false;
        }
    }

    @Nullable
    static File selectPrimaryMuxWorkDir(@Nullable File videoDir, @Nullable File fallbackDir) {
        if (canActuallyCreateFileInDir(videoDir)) {
            return videoDir;
        }
        if (canActuallyCreateFileInDir(fallbackDir)) {
            return fallbackDir;
        }
        return null;
    }

    @Nullable
    static File selectPrimaryMuxWorkDir(@Nullable File inputVideo,
                                        @Nullable File videoDir,
                                        @Nullable File fallbackDir,
                                        @NonNull String ext) {
        if (canModifyExistingFile(inputVideo) && canActuallyCreateFileInDir(videoDir, ext)) {
            return videoDir;
        }
        if (canActuallyCreateFileInDir(fallbackDir, ext)) {
            return fallbackDir;
        }
        return null;
    }

    @NonNull
    static File resolveCollisionFreeTarget(@NonNull File dir, @NonNull String baseStem, @NonNull String ext) {
        File primary = new File(dir, baseStem + ext);
        deleteQuietly(primary);
        if (!primary.exists()) {
            return primary;
        }
        for (int i = 2; i <= 20; i++) {
            File alt = new File(dir, baseStem + " (" + i + ")" + ext);
            deleteQuietly(alt);
            if (!alt.exists()) {
                return alt;
            }
        }
        return new File(dir, baseStem + "_" + System.currentTimeMillis() + ext);
    }

    @NonNull
    public static MuxTask muxSyncedSubtitleIntoLocalVideo(@NonNull Context ctx,
                                                          @NonNull File inputVideo,
                                                          @NonNull String rawSubtitleText,
                                                          double scaleFactor,
                                                          long offsetMs,
                                                          @NonNull MuxCallback callback) {
        MuxTask task = new MuxTask();
        Context a = ctx.getApplicationContext();
        final Context app = a != null ? a : ctx;

        MUX_EXECUTOR.execute(() -> {
            SyncMuxOutcome out = muxSyncedSubtitleIntoFileSync(
                    app, inputVideo, rawSubtitleText, scaleFactor, offsetMs, true, task);
            if (task.isCancelled()) {
                return;
            }
            if (out.mergedFile != null && out.mergedFile.exists()) {
                final File okFile = out.mergedFile;
                postMain(() -> callback.onSuccess(okFile));
            } else {
                final String err = out.errorMessage.isEmpty()
                        ? T.tr("تعذر دمج الترجمة مع ملف الحلقة", "Couldn't mux the subtitle with the episode file")
                        : out.errorMessage;
                postMain(() -> callback.onError(err));
            }
        });
        return task;
    }

    @NonNull
    public static MuxTask muxSyncedSubtitleIntoContentUri(@NonNull Context ctx,
                                                          @NonNull String contentUrl,
                                                          @Nullable String fallbackDisplayName,
                                                          @NonNull String rawSubtitleText,
                                                          double scaleFactor,
                                                          long offsetMs,
                                                          @NonNull MuxCallback callback) {
        MuxTask task = new MuxTask();
        Context a = ctx.getApplicationContext();
        final Context app = a != null ? a : ctx;

        MUX_EXECUTOR.execute(() -> {
            File staged = null;
            try {
                staged = EmbeddedSubtitleExtractor.stageContentUriToTempVideo(
                        app, contentUrl, fallbackDisplayName, task::isCancelled);
                if (task.isCancelled()) {
                    return;
                }
                if (staged == null || !staged.exists()) {
                    postMain(() -> callback.onError(T.tr("تعذر فتح ملف الفيديو المحلي للدمج", "Couldn't open the local video file for muxing")));
                    return;
                }
                SyncMuxOutcome out = muxSyncedSubtitleIntoFileSync(
                        app, staged, rawSubtitleText, scaleFactor, offsetMs, false, task);
                if (task.isCancelled()) {
                    return;
                }
                if (out.mergedFile != null && out.mergedFile.exists()) {
                    final File okFile = out.mergedFile;
                    postMain(() -> callback.onSuccess(okFile));
                } else {
                    final String err = out.errorMessage.isEmpty()
                            ? T.tr("تعذر دمج الترجمة مع ملف الحلقة", "Couldn't mux the subtitle with the episode file")
                            : out.errorMessage;
                    postMain(() -> callback.onError(err));
                }
            } finally {
                deleteQuietly(staged);
            }
        });
        return task;
    }

    @NonNull
    private static List<File> resolveCandidateFallbackDirs(@NonNull Context app, @NonNull String ext) {
        List<File> dirs = new ArrayList<>(3);
        try {
            File pubDl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (pubDl != null) {
                File myPlyrDir = new File(pubDl, "MyPlyr");
                if (canActuallyCreateFileInDir(myPlyrDir, ext)) {
                    dirs.add(myPlyrDir);
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            File extMovies = app.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
            if (canActuallyCreateFileInDir(extMovies, ext) && !dirs.contains(extMovies)) {
                dirs.add(extMovies);
            }
        } catch (Throwable ignored) {
        }
        try {
            File internalDir = new File(app.getFilesDir(), "merged_videos");
            if (canActuallyCreateFileInDir(internalDir, ext) && !dirs.contains(internalDir)) {
                dirs.add(internalDir);
            }
        } catch (Throwable ignored) {
        }
        return dirs;
    }

    private static boolean moveByCopy(@NonNull File src, @NonNull File dst) {
        try (java.io.FileInputStream fis = new java.io.FileInputStream(src);
             FileOutputStream fos = new FileOutputStream(dst, false)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = fis.read(buf)) != -1) {
                if (n > 0) fos.write(buf, 0, n);
            }
            fos.flush();
            return dst.exists() && dst.length() == src.length();
        } catch (Throwable t) {
            deleteQuietly(dst);
            return false;
        }
    }

    private static String stripVideoExtension(@Nullable String name) {
        if (name == null || name.isEmpty()) return "episode";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static void scanMediaQuietly(@NonNull Context app, @NonNull File file) {
        try {
            MediaScannerConnection.scanFile(app, new String[]{file.getAbsolutePath()}, null, null);
        } catch (Throwable ignored) {
        }
    }

    private static void deleteQuietly(@Nullable File f) {
        if (f != null && f.exists()) {
            try {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void postMain(@NonNull Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
        } else {
            MAIN_HANDLER.post(r);
        }
    }
}
