package com.myplyr.mobile;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Timeline;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.common.util.Consumer;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.exoplayer.BaseRenderer;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.FormatHolder;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.RendererCapabilities;
import androidx.media3.exoplayer.audio.AudioCapabilities;
import androidx.media3.exoplayer.audio.AudioRendererEventListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.text.SubtitleDecoderFactory;
import androidx.media3.exoplayer.text.TextOutput;
import androidx.media3.exoplayer.video.VideoRendererEventListener;
import androidx.media3.extractor.text.CueDecoder;
import androidx.media3.extractor.text.CuesWithTiming;
import androidx.media3.extractor.text.DefaultSubtitleParserFactory;
import androidx.media3.extractor.text.Subtitle;
import androidx.media3.extractor.text.SubtitleDecoder;
import androidx.media3.extractor.text.SubtitleDecoderException;
import androidx.media3.extractor.text.SubtitleInputBuffer;
import androidx.media3.extractor.text.SubtitleOutputBuffer;
import androidx.media3.extractor.text.SubtitleParser;

import com.google.common.collect.ImmutableList;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * يطبّق إزاحة يدوية فورية ومعامل تصحيح سرعة الإطارات (FPS Drift Scale) على توقيت مسارات الترجمة
 * داخل Media3 (المسار الحديث {@code application/x-media3-cues} والمسار التقليدي لـ CEA-608/708)،
 * مع ضبط مخرج الصوت على PCM نقي لضمان دقة الساعة الزمنية عند التسريع والتبطيء والبحث.
 */
@OptIn(markerClass = UnstableApi.class)
public final class SubtitleOffsetRenderersFactory extends DefaultRenderersFactory {
    private static final String TAG = "SubtitleOffsetRenderer";

    private final SubtitleOffsetState offsetState;

    public SubtitleOffsetRenderersFactory(@NonNull Context context,
                                          @NonNull SubtitleOffsetState offsetState) {
        super(context);
        setEnableDecoderFallback(true);
        this.offsetState = offsetState;
    }

    /**
     * يُجبر Media3 على فك تشفير الصوت المضغوط (AC-3 / E-AC-3 / DTS) إلى PCM نقي بدلاً من
     * تمرير البث المضغوط (Passthrough) الذي يعطّل {@code SonicAudioProcessor} ويُحدِث انحرافاً
     * في ساعة المزامنة الرئيسية عند تغيير سرعة التشغيل (0.5x–3.0x) أو القفز للأمام والخلف.
     */
    @Nullable
    @Override
    protected AudioSink buildAudioSink(@NonNull Context context,
                                       boolean enableFloatOutput,
                                       boolean enableAudioTrackPlaybackParams) {
        return new DefaultAudioSink.Builder()
                .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                .setEnableFloatOutput(false)
                .setEnableAudioTrackPlaybackParams(false)
                .build();
    }

    @Override
    protected void buildVideoRenderers(Context context,
                                       int extensionRendererMode,
                                       MediaCodecSelector mediaCodecSelector,
                                       boolean enableDecoderFallback,
                                       Handler eventHandler,
                                       VideoRendererEventListener eventListener,
                                       long allowedVideoJoiningTimeMs,
                                       ArrayList<Renderer> out) {
        // الفيديو يستخدم فك التشفير العتادي (Hardware MediaCodec) أولاً لتفادي استهلاك المعالج وإسقاط الإطارات،
        // مع إبقاء امتداد FFmpeg كاحتياطي فقط عند تعذّر العتاد.
        int safeVideoExtMode = extensionRendererMode == EXTENSION_RENDERER_MODE_PREFER
                ? EXTENSION_RENDERER_MODE_ON
                : extensionRendererMode;
        super.buildVideoRenderers(
                context, safeVideoExtMode, mediaCodecSelector, enableDecoderFallback,
                eventHandler, eventListener, allowedVideoJoiningTimeMs, out);
    }

    @Override
    protected void buildAudioRenderers(Context context,
                                       int extensionRendererMode,
                                       MediaCodecSelector mediaCodecSelector,
                                       boolean enableDecoderFallback,
                                       AudioSink audioSink,
                                       Handler eventHandler,
                                       AudioRendererEventListener eventListener,
                                       ArrayList<Renderer> out) {
        // الصوت يفضّل FfmpegAudioRenderer لإخراج PCM دقيق زمنياً بلا انحراف بعد البحث أو التسريع.
        int preferredAudioExtMode = extensionRendererMode == EXTENSION_RENDERER_MODE_OFF
                ? EXTENSION_RENDERER_MODE_OFF
                : EXTENSION_RENDERER_MODE_PREFER;
        AudioSink trackedSink = audioSink != null
                ? new SubtitleSyncEngine.SpeechTrackingAudioSink(audioSink, offsetState.getSpeechTracker())
                : null;
        super.buildAudioRenderers(
                context, preferredAudioExtMode, mediaCodecSelector, enableDecoderFallback,
                trackedSink, eventHandler, eventListener, out);
    }

    /**
     * مصنع محلّلات ترجمة محمي ضد الاستثناءات غير المتوقعة في عينات MKV/MP4/SRT/ASS التالفة،
     * لتفادي انهيار استخراج المسار بأكمله عند وجود سطر ترجمة معطوب.
     */
    @NonNull
    public static SubtitleParser.Factory createSafeSubtitleParserFactory() {
        return new SafeSubtitleParserFactory(new DefaultSubtitleParserFactory());
    }

    @Override
    protected void buildTextRenderers(Context context,
                                      TextOutput output,
                                      Looper outputLooper,
                                      int extensionRendererMode,
                                      ArrayList<Renderer> out) {
        SubtitleDecoderFactory legacyFactory =
                new OffsetDecoderFactory(SubtitleDecoderFactory.DEFAULT, offsetState);
        out.add(new OffsetTextRenderer(output, outputLooper, legacyFactory, offsetState));
    }

    /** مستمع اختياري لاستباق ترجمة العبارات القادمة قبل عرضها (خاصة عند التسريع 1.5x–3.0x). */
    public interface UpcomingCuesListener {
        void onUpcomingCues(@NonNull List<String> upcomingCueTexts);
    }

    /** محوّل اختياري لاستبدال النص الأصلي بترجمته العربية المخزّنة مؤقتاً عند التصدير أو الدمج. */
    public interface CueTextMapper {
        @Nullable
        String mapCueText(@NonNull String rawLine);
    }

    /** الحالة مشتركة بين واجهة المشغل ومُقدّم الترجمة على خيط Media3. */
    public static final class SubtitleOffsetState {
        public static final long MAX_EXTENDED_OFFSET_MS = 60_000L;
        public static final double MIN_SCALE_FACTOR = 0.80;
        public static final double MAX_SCALE_FACTOR = 1.25;

        public static final double SCALE_DEFAULT = 1.0;
        public static final double SCALE_23976_TO_25 = 25.0 / (24000.0 / 1001.0);
        public static final double SCALE_25_TO_23976 = (24000.0 / 1001.0) / 25.0;
        public static final double SCALE_24_TO_25 = 25.0 / 24.0;
        public static final double SCALE_25_TO_24 = 24.0 / 25.0;
        public static final double SCALE_23976_TO_24 = 24.0 / (24000.0 / 1001.0);
        public static final double SCALE_24_TO_23976 = (24000.0 / 1001.0) / 24.0;

        public static final double[] FPS_PRESET_SCALES = new double[]{
                SCALE_DEFAULT,
                SCALE_23976_TO_25,
                SCALE_25_TO_23976,
                SCALE_24_TO_25,
                SCALE_25_TO_24,
                SCALE_23976_TO_24,
                SCALE_24_TO_23976
        };

        private final AtomicLong offsetUs = new AtomicLong(0L);
        private volatile double scaleFactor = SCALE_DEFAULT;
        private final AtomicReference<UpcomingCuesListener> upcomingCuesListener = new AtomicReference<>(null);
        private final SubtitleSyncEngine.SpeechActivityTracker speechTracker =
                new SubtitleSyncEngine.SpeechActivityTracker();
        private final AtomicReference<long[]> cueMediaStartTimesSnapshot = new AtomicReference<>(new long[0]);
        private final AtomicReference<CuesWithTiming[]> rawBufferedCuesSnapshot =
                new AtomicReference<>(new CuesWithTiming[0]);
        private volatile long snapshotStreamOffsetUs = 0L;
        private volatile int bufferedCueCount = 0;
        private volatile long lastRendererMediaPosUs = 0L;
        private volatile boolean bufferedTimelineComplete = false;

        public long getOffsetUs() {
            return offsetUs.get();
        }

        public void setOffsetMs(long offsetMs) {
            long safeMs = Math.max(-MAX_EXTENDED_OFFSET_MS, Math.min(MAX_EXTENDED_OFFSET_MS, offsetMs));
            offsetUs.set(safeMs * 1000L);
        }

        public double getScaleFactor() {
            return scaleFactor;
        }

        public void setScaleFactor(double factor) {
            scaleFactor = clampScaleFactor(factor);
        }

        public void resetAll() {
            offsetUs.set(0L);
            scaleFactor = SCALE_DEFAULT;
        }

        /** يصفّر جلسة الحلقة بالكامل عند فتح فيديو جديد أو إغلاق المشغل. */
        public void resetEpisodeSession() {
            resetAll();
            speechTracker.resetAll();
            clearCueDiagnostics();
        }

        void clearCueDiagnostics() {
            cueMediaStartTimesSnapshot.set(new long[0]);
            rawBufferedCuesSnapshot.set(new CuesWithTiming[0]);
            snapshotStreamOffsetUs = 0L;
            bufferedCueCount = 0;
            lastRendererMediaPosUs = 0L;
            bufferedTimelineComplete = false;
        }

        void updateCueDiagnostics(@NonNull long[] cueMediaStartsUs,
                                  @NonNull CuesWithTiming[] cuesSnapshot,
                                  long streamOffsetUs,
                                  int cueCount,
                                  long mediaPosUs,
                                  boolean timelineComplete) {
            cueMediaStartTimesSnapshot.set(cueMediaStartsUs);
            rawBufferedCuesSnapshot.set(cuesSnapshot);
            snapshotStreamOffsetUs = streamOffsetUs != C.TIME_UNSET ? streamOffsetUs : 0L;
            bufferedCueCount = cueCount;
            lastRendererMediaPosUs = Math.max(0L, mediaPosUs);
            bufferedTimelineComplete = timelineComplete && cueCount > 0;
        }

        void updateLastMediaPosUs(long mediaPosUs) {
            lastRendererMediaPosUs = Math.max(0L, mediaPosUs);
        }

        @NonNull
        public SubtitleSyncEngine.SpeechActivityTracker getSpeechTracker() {
            return speechTracker;
        }

        @NonNull
        public long[] getCueMediaStartTimesSnapshot() {
            long[] snap = cueMediaStartTimesSnapshot.get();
            return snap != null ? snap : new long[0];
        }

        public int getBufferedCueCount() {
            return bufferedCueCount;
        }

        public boolean isBufferedTimelineComplete() {
            return bufferedTimelineComplete && bufferedCueCount > 0;
        }

        public long getLastRendererMediaPosUs() {
            return lastRendererMediaPosUs;
        }

        @NonNull
        public String exportBufferedCuesAsSrt(double scaleFactor, long offsetMs) {
            return exportBufferedCuesAsSrt(scaleFactor, offsetMs, null);
        }

        @NonNull
        public String exportBufferedCuesAsSrt(double scaleFactor,
                                              long offsetMs,
                                              @Nullable CueTextMapper textMapper) {
            CuesWithTiming[] entries = rawBufferedCuesSnapshot.get();
            if (entries == null || entries.length == 0) {
                return "";
            }
            long base = snapshotStreamOffsetUs;
            StringBuilder raw = new StringBuilder(entries.length * 64);
            int idx = 1;
            for (int i = 0; i < entries.length; i++) {
                CuesWithTiming entry = entries[i];
                if (entry == null || entry.cues == null || entry.cues.isEmpty()) {
                    continue;
                }
                StringBuilder textSb = new StringBuilder();
                for (Cue c : entry.cues) {
                    if (c != null && c.text != null) {
                        String t = c.text.toString().trim();
                        if (!t.isEmpty()) {
                            if (textMapper != null) {
                                String mapped = textMapper.mapCueText(t);
                                if (mapped != null && !mapped.trim().isEmpty()) {
                                    t = mapped.trim();
                                }
                            }
                            if (textSb.length() > 0) textSb.append('\n');
                            textSb.append(t);
                        }
                    }
                }
                String payload = textSb.toString().trim();
                if (payload.isEmpty()) {
                    continue;
                }
                long startMediaUs = Math.max(0L, saturatingAdd(entry.startTimeUs, -base));
                long durUs = entry.durationUs != C.TIME_UNSET ? entry.durationUs : 3_000_000L;
                if (entry.durationUs == C.TIME_UNSET && i + 1 < entries.length && entries[i + 1] != null) {
                    long gap = entries[i + 1].startTimeUs - entry.startTimeUs;
                    if (gap > 200_000L && gap < 8_000_000L) {
                        durUs = gap;
                    }
                }
                long startMs = startMediaUs / 1000L;
                long endMs = Math.max(startMs + 500L, (startMediaUs + Math.max(500_000L, durUs)) / 1000L);
                if (raw.length() > 0) raw.append("\n\n");
                raw.append(idx++).append('\n');
                raw.append(SubtitleTextUtil.formatSrtTime(startMs))
                        .append(" --> ")
                        .append(SubtitleTextUtil.formatSrtTime(endMs))
                        .append('\n');
                raw.append(payload);
            }
            if (raw.length() == 0) {
                return "";
            }
            return SubtitleTextUtil.toCleanSrt(
                    raw.toString(),
                    scaleFactor,
                    offsetMs,
                    null);
        }

        public void setUpcomingCuesListener(@Nullable UpcomingCuesListener listener) {
            upcomingCuesListener.set(listener);
        }

        @Nullable
        public UpcomingCuesListener getUpcomingCuesListener() {
            return upcomingCuesListener.get();
        }

        public static double clampScaleFactor(double factor) {
            if (Double.isNaN(factor) || Double.isInfinite(factor) || factor <= 0.0) {
                return SCALE_DEFAULT;
            }
            return Math.max(MIN_SCALE_FACTOR, Math.min(MAX_SCALE_FACTOR, factor));
        }

        @NonNull
        public static String formatScaleFactor(double factor) {
            double clean = clampScaleFactor(factor);
            if (Math.abs(clean - SCALE_DEFAULT) < 0.0002) {
                return "1.000×";
            }
            double pct = (clean - 1.0) * 100.0;
            return String.format(Locale.US, "%+.2f%%", pct);
        }
    }

    static String buildKey(@NonNull String mediaKey, @NonNull String trackId,
                           @NonNull String language, @NonNull String label, @NonNull String mime) {
        String cleanId = trackId.trim();
        String identity = !cleanId.isEmpty()
                ? "id:" + cleanId
                : language.trim().toLowerCase(Locale.US) + "|" + SeriesPrefs.normTitle(label)
                    + "|" + mime.trim().toLowerCase(Locale.US);
        return "embedded-offset|" + mediaKey + "|" + identity;
    }

    /**
     * يعيد نوع MIME الحقيقي لمسار الترجمة حتى بعد التحويل وقت الاستخراج إلى
     * {@code application/x-media3-cues} (حيث يحفظ Media3 النوع الأصلي في {@link Format#codecs}).
     */
    @NonNull
    static String effectiveSubtitleMimeType(@Nullable Format format) {
        if (format == null) {
            return "";
        }
        if (MimeTypes.APPLICATION_MEDIA3_CUES.equals(format.sampleMimeType)
                && format.codecs != null
                && !format.codecs.trim().isEmpty()) {
            return format.codecs.trim();
        }
        return format.sampleMimeType != null ? format.sampleMimeType.trim() : "";
    }

    static long eventTimeUs(long originalUs, long offsetUs) {
        return saturatingAdd(originalUs, offsetUs);
    }

    static long clampOffsetUs(long offsetUs) {
        long cap = 10000000L;
        return Math.max(-cap, Math.min(cap, offsetUs));
    }

    static long clampRuntimeOffsetUs(long offsetUs) {
        long cap = SubtitleOffsetState.MAX_EXTENDED_OFFSET_MS * 1000L;
        return Math.max(-cap, Math.min(cap, offsetUs));
    }

    static long scaledQueryPositionUs(long positionUs,
                                      long streamOffsetUs,
                                      long offsetUs,
                                      double scaleFactor) {
        if (positionUs == C.TIME_UNSET || positionUs == C.TIME_END_OF_SOURCE) {
            return positionUs;
        }
        double safeScale = SubtitleOffsetState.clampScaleFactor(scaleFactor);
        if (Math.abs(safeScale - 1.0) < 1e-7) {
            return shiftRendererPositionUs(positionUs, offsetUs);
        }
        long base = (streamOffsetUs == C.TIME_UNSET) ? 0L : streamOffsetUs;
        long mediaPosUs = saturatingAdd(positionUs, -base);
        double scaledMedia = (double) mediaPosUs * safeScale;
        long scaledMediaUs = scaledMedia >= (double) Long.MAX_VALUE
                ? Long.MAX_VALUE
                : (scaledMedia <= (double) Long.MIN_VALUE ? Long.MIN_VALUE : Math.round(scaledMedia));
        long shiftedMediaUs = queryTimeUs(scaledMediaUs, offsetUs);
        return saturatingAdd(base, shiftedMediaUs);
    }

    static long unscaledPresentationPositionUs(long cueTimeUs,
                                               long streamOffsetUs,
                                               long offsetUs,
                                               double scaleFactor) {
        if (cueTimeUs == C.TIME_UNSET || cueTimeUs == C.TIME_END_OF_SOURCE) {
            return cueTimeUs;
        }
        double safeScale = SubtitleOffsetState.clampScaleFactor(scaleFactor);
        if (Math.abs(safeScale - 1.0) < 1e-7) {
            return shiftBufferTimeUs(cueTimeUs, offsetUs);
        }
        long base = (streamOffsetUs == C.TIME_UNSET) ? 0L : streamOffsetUs;
        long cueMediaUs = saturatingAdd(cueTimeUs, -base);
        long shiftedCueMediaUs = eventTimeUs(cueMediaUs, offsetUs);
        double unscaledMedia = (double) shiftedCueMediaUs / safeScale;
        long unscaledMediaUs = unscaledMedia >= (double) Long.MAX_VALUE
                ? Long.MAX_VALUE
                : (unscaledMedia <= (double) Long.MIN_VALUE ? Long.MIN_VALUE : Math.round(unscaledMedia));
        long out = saturatingAdd(base, unscaledMediaUs);
        return out == C.TIME_UNSET ? C.TIME_UNSET + 1L : out;
    }

    static long queryTimeUs(long playbackUs, long offsetUs) {
        if (offsetUs > 0L && playbackUs < Long.MIN_VALUE + offsetUs) return Long.MIN_VALUE;
        if (offsetUs < 0L && playbackUs > Long.MAX_VALUE + offsetUs) return Long.MAX_VALUE;
        return playbackUs - offsetUs;
    }

    static long shiftRendererPositionUs(long positionUs, long offsetUs) {
        if (offsetUs == 0L || positionUs == C.TIME_UNSET || positionUs == C.TIME_END_OF_SOURCE) {
            return positionUs;
        }
        return queryTimeUs(positionUs, offsetUs);
    }

    static long shiftBufferTimeUs(long timeUs, long offsetUs) {
        if (offsetUs == 0L || timeUs == C.TIME_UNSET || timeUs == C.TIME_END_OF_SOURCE) {
            return timeUs;
        }
        long shifted = eventTimeUs(timeUs, offsetUs);
        return shifted == C.TIME_UNSET ? C.TIME_UNSET + 1L : shifted;
    }

    private static long saturatingAdd(long a, long b) {
        if (b > 0 && a > Long.MAX_VALUE - b) return Long.MAX_VALUE;
        if (b < 0 && a < Long.MIN_VALUE - b) return Long.MIN_VALUE;
        return a + b;
    }

    // =========================================================================
    // مصنع محلّلات ترجمة مقاوم للأعطال (Extraction-time Transcoding)
    // =========================================================================

    static final class SafeSubtitleParserFactory implements SubtitleParser.Factory {
        private final SubtitleParser.Factory delegate;

        SafeSubtitleParserFactory(@NonNull SubtitleParser.Factory delegate) {
            this.delegate = delegate;
        }

        @Override
        public boolean supportsFormat(@NonNull Format format) {
            return delegate.supportsFormat(format);
        }

        @Override
        public int getCueReplacementBehavior(@NonNull Format format) {
            return delegate.getCueReplacementBehavior(format);
        }

        @NonNull
        @Override
        public SubtitleParser create(@NonNull Format format) {
            return new SafeSubtitleParser(delegate.create(format), format.sampleMimeType);
        }
    }

    private static final class SafeSubtitleParser implements SubtitleParser {
        private final SubtitleParser delegate;
        @Nullable
        private final String mimeType;

        SafeSubtitleParser(@NonNull SubtitleParser delegate, @Nullable String mimeType) {
            this.delegate = delegate;
            this.mimeType = mimeType;
        }

        @Override
        public void parse(byte[] data,
                          int offset,
                          int length,
                          @NonNull OutputOptions outputOptions,
                          @NonNull Consumer<CuesWithTiming> output) {
            if (data == null || length <= 0 || offset < 0 || offset > data.length - length) {
                return;
            }
            try {
                delegate.parse(data, offset, length, outputOptions, output);
            } catch (RuntimeException e) {
                Log.w(TAG, "Skipping malformed subtitle sample (" + mimeType + "): " + e.getMessage());
            }
        }

        @NonNull
        @Override
        public Subtitle parseToLegacySubtitle(byte[] data, int offset, int length) {
            if (data == null || length <= 0 || offset < 0 || offset > data.length - length) {
                return EmptySubtitle.INSTANCE;
            }
            try {
                return delegate.parseToLegacySubtitle(data, offset, length);
            } catch (RuntimeException e) {
                Log.w(TAG, "Skipping malformed legacy subtitle sample (" + mimeType + "): " + e.getMessage());
                return EmptySubtitle.INSTANCE;
            }
        }

        @Override
        public void reset() {
            try {
                delegate.reset();
            } catch (RuntimeException e) {
                Log.w(TAG, "SubtitleParser reset warning (" + mimeType + "): " + e.getMessage());
            }
        }

        @Override
        public int getCueReplacementBehavior() {
            return delegate.getCueReplacementBehavior();
        }
    }

    private static final class EmptySubtitle implements Subtitle {
        static final EmptySubtitle INSTANCE = new EmptySubtitle();

        @Override
        public int getNextEventTimeIndex(long timeUs) {
            return C.INDEX_UNSET;
        }

        @Override
        public int getEventTimeCount() {
            return 0;
        }

        @Override
        public long getEventTime(int index) {
            throw new IndexOutOfBoundsException("EmptySubtitle has no events");
        }

        @NonNull
        @Override
        public List<Cue> getCues(long timeUs) {
            return Collections.emptyList();
        }
    }

    // =========================================================================
    // محلّل الخط الزمني للترجمة (يدعم التداخل MERGE والاستبدال REPLACE والاحتفاظ المتدحرج)
    // =========================================================================

    static final class CueTimelineResolver {
        /** مدة احتياطية آمنة إذا وردت عينة SRT/ASS بلا مدة محددة في حاوية MKV. */
        static final long FALLBACK_UNSET_DURATION_US = 8_000_000L;

        private final boolean mergeMode;
        private final ArrayList<CuesWithTiming> cuesList = new ArrayList<>();
        private boolean hasBitmapCues;
        private long maxPrunedTimeUs = Long.MIN_VALUE;
        private boolean anyTruncated;

        CueTimelineResolver(boolean mergeMode) {
            this.mergeMode = mergeMode;
        }

        boolean isMergeMode() {
            return mergeMode;
        }

        boolean hasBitmapCues() {
            return hasBitmapCues;
        }

        boolean wasPrunedBefore(long queryTimeUs) {
            return maxPrunedTimeUs != Long.MIN_VALUE && queryTimeUs < maxPrunedTimeUs;
        }

        boolean wasAnyPruned() {
            return anyTruncated || maxPrunedTimeUs != Long.MIN_VALUE;
        }

        long maxStartTimeUs() {
            return cuesList.isEmpty() ? Long.MIN_VALUE : cuesList.get(cuesList.size() - 1).startTimeUs;
        }

        int size() {
            return cuesList.size();
        }

        void clear() {
            cuesList.clear();
            hasBitmapCues = false;
            maxPrunedTimeUs = Long.MIN_VALUE;
            anyTruncated = false;
        }

        /**
         * يحتفظ بالعينات المخزّنة مسبقاً لنفس الفترة عند البحث داخل المخزن المؤقت (لأن
         * {@code SampleQueue.seekTo} يتخطى العينات التي بدأت قبل موضع القفز)، مع سقف مدة
         * أي عينة مفتوحة النهاية في وضع {@code REPLACE} لم يصلها عينة إغلاق قبل موضع القفز
         * حتى لا تلتصق على الشاشة بعد القفز القصير (+5s/+10s) أو التنقل المتعدد.
         */
        void retainOnSeek(long targetQueryEstimateUs) {
            if (!mergeMode && !cuesList.isEmpty()) {
                for (int i = 0; i < cuesList.size(); i++) {
                    CuesWithTiming entry = cuesList.get(i);
                    if (entry.durationUs != C.TIME_UNSET
                            || entry.cues == null
                            || entry.cues.isEmpty()) {
                        continue;
                    }
                    boolean hasTimelyReplacement = false;
                    if (i + 1 < cuesList.size()) {
                        long nextStartUs = cuesList.get(i + 1).startTimeUs;
                        long gapUs = nextStartUs - entry.startTimeUs;
                        boolean closedWithinFallback = gapUs >= 0L && gapUs <= FALLBACK_UNSET_DURATION_US;
                        boolean notStraddlingSeekTarget = targetQueryEstimateUs == C.TIME_UNSET
                                || targetQueryEstimateUs == C.TIME_END_OF_SOURCE
                                || entry.startTimeUs >= targetQueryEstimateUs
                                || nextStartUs <= targetQueryEstimateUs;
                        hasTimelyReplacement = closedWithinFallback && notStraddlingSeekTarget;
                    }
                    if (!hasTimelyReplacement) {
                        cuesList.set(i, new CuesWithTiming(
                                entry.cues, entry.startTimeUs, FALLBACK_UNSET_DURATION_US));
                    }
                }
            }
        }

        /**
         * يضيف عينة ترجمة بالترتيب الزمني التصاعدي (مع منع التكرار عند إعادة قراءة المقاطع أو الرجوع للخلف)
         * ويعيد {@code true} إذا كانت قد تغيّر ما يجب عرضه عند {@code currentQueryTimeUs}.
         */
        boolean addCues(@Nullable CuesWithTiming cues, long currentQueryTimeUs) {
            if (cues == null || cues.startTimeUs == C.TIME_UNSET) {
                return false;
            }
            if (mergeMode) {
                if (cues.durationUs == C.TIME_UNSET) {
                    if (cues.cues == null || cues.cues.isEmpty()) {
                        return false;
                    }
                } else if (cues.durationUs <= 0L) {
                    return false;
                }
            } else {
                if (cues.durationUs != C.TIME_UNSET && cues.durationUs < 0L) {
                    cues = new CuesWithTiming(cues.cues, cues.startTimeUs, 0L);
                }
            }

            if (!hasBitmapCues && cues.cues != null) {
                for (int i = 0; i < cues.cues.size(); i++) {
                    Cue c = cues.cues.get(i);
                    if (c != null && c.bitmap != null) {
                        hasBitmapCues = true;
                        break;
                    }
                }
            }

            int insertIndex = cuesList.size();
            while (insertIndex > 0 && cues.startTimeUs < cuesList.get(insertIndex - 1).startTimeUs) {
                insertIndex--;
            }

            for (int k = insertIndex - 1; k >= 0 && cuesList.get(k).startTimeUs == cues.startTimeUs; k--) {
                CuesWithTiming existing = cuesList.get(k);
                if (OffsetTextRenderer.areCueListsEqual(existing.cues, cues.cues)) {
                    if (existing.durationUs == cues.durationUs) {
                        return isEntryRelevantAt(k, currentQueryTimeUs);
                    }
                    if (!mergeMode
                            && existing.durationUs == FALLBACK_UNSET_DURATION_US
                            && cues.durationUs == C.TIME_UNSET) {
                        cuesList.set(k, cues);
                        return isEntryRelevantAt(k, currentQueryTimeUs);
                    }
                }
            }

            cuesList.add(insertIndex, cues);
            return isEntryRelevantAt(insertIndex, currentQueryTimeUs);
        }

        private boolean isEntryRelevantAt(int index, long currentQueryTimeUs) {
            CuesWithTiming cues = cuesList.get(index);
            if (cues.startTimeUs > currentQueryTimeUs) {
                return false;
            }
            if (mergeMode) {
                long endUs = effectiveEndTimeUs(index);
                if (currentQueryTimeUs < endUs) {
                    return true;
                }
                // قد تقصّر هذه العينة مدة عينة سابقة كانت بلا durationUs.
                for (int i = index - 1; i >= 0; i--) {
                    CuesWithTiming prev = cuesList.get(i);
                    if (prev.durationUs == C.TIME_UNSET && prev.startTimeUs < cues.startTimeUs) {
                        return true;
                    }
                }
                return false;
            } else {
                // في وضع REPLACE، تكون العينة مؤثرة إذا لم توجد عينة لاحقة تبدأ قبل أو عند currentQueryTimeUs.
                return index == cuesList.size() - 1
                        || cuesList.get(index + 1).startTimeUs > currentQueryTimeUs;
            }
        }

        @NonNull
        ImmutableList<Cue> getCuesAtTimeUs(long timeUs) {
            if (cuesList.isEmpty() || timeUs < cuesList.get(0).startTimeUs) {
                return ImmutableList.of();
            }
            if (!mergeMode) {
                int nextIdx = indexOfFirstStartingAfter(timeUs);
                if (nextIdx == 0) {
                    return ImmutableList.of();
                }
                CuesWithTiming active = cuesList.get(nextIdx - 1);
                if (active.endTimeUs == C.TIME_UNSET || timeUs < active.endTimeUs) {
                    return active.cues;
                }
                return ImmutableList.of();
            }

            List<ActiveMergeEntry> active = null;
            for (int i = 0; i < cuesList.size(); i++) {
                CuesWithTiming entry = cuesList.get(i);
                if (entry.startTimeUs > timeUs) {
                    break;
                }
                long endUs = effectiveEndTimeUs(i);
                if (timeUs < endUs) {
                    if (active == null) {
                        active = new ArrayList<>(4);
                    }
                    long effectiveDur = endUs - entry.startTimeUs;
                    active.add(new ActiveMergeEntry(entry, effectiveDur));
                }
            }
            if (active == null || active.isEmpty()) {
                return ImmutableList.of();
            }
            if (active.size() == 1) {
                return active.get(0).cuesWithTiming.cues;
            }
            active.sort(ACTIVE_MERGE_COMPARATOR);
            ImmutableList.Builder<Cue> out = ImmutableList.builder();
            for (int i = 0; i < active.size(); i++) {
                out.addAll(active.get(i).cuesWithTiming.cues);
            }
            return out.build();
        }

        long getNextCueChangeTimeUs(long timeUs) {
            if (cuesList.isEmpty()) {
                return C.TIME_END_OF_SOURCE;
            }
            if (!mergeMode) {
                int nextIdx = indexOfFirstStartingAfter(timeUs);
                if (nextIdx == 0) {
                    return cuesList.get(0).startTimeUs;
                }
                CuesWithTiming prev = cuesList.get(nextIdx - 1);
                long nextStart = nextIdx < cuesList.size()
                        ? cuesList.get(nextIdx).startTimeUs
                        : C.TIME_END_OF_SOURCE;
                if (prev.endTimeUs != C.TIME_UNSET && timeUs < prev.endTimeUs) {
                    if (nextStart == C.TIME_END_OF_SOURCE || prev.endTimeUs < nextStart) {
                        return prev.endTimeUs;
                    }
                }
                return nextStart;
            }

            long nextChange = C.TIME_UNSET;
            for (int i = 0; i < cuesList.size(); i++) {
                CuesWithTiming entry = cuesList.get(i);
                long start = entry.startTimeUs;
                if (timeUs < start) {
                    nextChange = nextChange == C.TIME_UNSET ? start : Math.min(nextChange, start);
                    break;
                }
                long end = effectiveEndTimeUs(i);
                if (timeUs < end) {
                    nextChange = nextChange == C.TIME_UNSET ? end : Math.min(nextChange, end);
                }
            }
            return nextChange != C.TIME_UNSET ? nextChange : C.TIME_END_OF_SOURCE;
        }

        long getPreviousCueChangeTimeUs(long timeUs) {
            if (cuesList.isEmpty() || timeUs < cuesList.get(0).startTimeUs) {
                return C.TIME_UNSET;
            }
            if (!mergeMode) {
                int nextIdx = indexOfFirstStartingAfter(timeUs);
                if (nextIdx == 0) {
                    return C.TIME_UNSET;
                }
                CuesWithTiming prev = cuesList.get(nextIdx - 1);
                if (prev.endTimeUs != C.TIME_UNSET && prev.endTimeUs <= timeUs) {
                    return prev.endTimeUs;
                }
                return prev.startTimeUs;
            }

            long prevChange = cuesList.get(0).startTimeUs;
            for (int i = 0; i < cuesList.size(); i++) {
                CuesWithTiming entry = cuesList.get(i);
                if (entry.startTimeUs > timeUs) {
                    break;
                }
                prevChange = Math.max(prevChange, entry.startTimeUs);
                long end = effectiveEndTimeUs(i);
                if (end <= timeUs) {
                    prevChange = Math.max(prevChange, end);
                }
            }
            return prevChange;
        }

        /**
         * يزيل العينات الأقدم من {@code cutoffTimeUs} مع إبقاء نافذة احتفاظ متدحرجة لدعم
         * الإزاحة الحية للخلف من دون إعادة البحث أو إعادة تحميل البث.
         */
        void pruneOldCues(long cutoffTimeUs, int maxEntries) {
            pruneOldCues(cutoffTimeUs, cutoffTimeUs, maxEntries);
        }

        void pruneOldCues(long cutoffTimeUs, long activeReferenceUs, int maxEntries) {
            if (cuesList.isEmpty()) {
                return;
            }
            pruneBeforeTime(cutoffTimeUs);

            int safeMax = Math.max(1, maxEntries);
            if (cuesList.size() > safeMax && activeReferenceUs > cutoffTimeUs) {
                // عند امتلاء السعة نُخلي أولاً العينات المنتهية قبل موضع التشغيل الحالي فقط دون المساس بالنشط أو القادم.
                int excess = cuesList.size() - safeMax;
                if (!mergeMode) {
                    int maxRemovable = Math.max(0, indexOfFirstStartingAfter(activeReferenceUs) - 1);
                    int toRemove = Math.min(excess, maxRemovable);
                    if (toRemove > 0) {
                        long lastRemovedStart = cuesList.get(toRemove - 1).startTimeUs;
                        maxPrunedTimeUs = Math.max(maxPrunedTimeUs, lastRemovedStart);
                        cuesList.subList(0, toRemove).clear();
                    }
                } else {
                    int i = 0;
                    while (i < cuesList.size() && cuesList.size() > safeMax) {
                        CuesWithTiming entry = cuesList.get(i);
                        if (entry.startTimeUs >= activeReferenceUs) {
                            break;
                        }
                        long endUs = effectiveEndTimeUs(i);
                        if (endUs <= activeReferenceUs) {
                            maxPrunedTimeUs = Math.max(maxPrunedTimeUs, endUs);
                            cuesList.remove(i);
                        } else {
                            i++;
                        }
                    }
                }
            }
            if (cuesList.size() > safeMax) {
                // خط دفاع أخير ضد استنزاف الذاكرة: نُبقي العينات النشطة والأقرب زمنياً ونقتطع الأبعد مستقبلاً.
                anyTruncated = true;
                cuesList.subList(safeMax, cuesList.size()).clear();
            }
        }

        private void pruneBeforeTime(long cutoffTimeUs) {
            if (cutoffTimeUs == Long.MIN_VALUE) {
                return;
            }
            if (!mergeMode) {
                int keepIdx = indexOfFirstStartingAfter(cutoffTimeUs) - 1;
                if (keepIdx > 0) {
                    maxPrunedTimeUs = Math.max(maxPrunedTimeUs, cutoffTimeUs);
                    cuesList.subList(0, keepIdx).clear();
                }
            } else {
                int i = 0;
                while (i < cuesList.size()) {
                    CuesWithTiming entry = cuesList.get(i);
                    if (entry.startTimeUs >= cutoffTimeUs) {
                        break;
                    }
                    long endUs = effectiveEndTimeUs(i);
                    if (endUs < cutoffTimeUs) {
                        maxPrunedTimeUs = Math.max(maxPrunedTimeUs, endUs);
                        cuesList.remove(i);
                    } else {
                        i++;
                    }
                }
            }
        }

        private long effectiveEndTimeUs(int index) {
            CuesWithTiming entry = cuesList.get(index);
            if (entry.endTimeUs != C.TIME_UNSET) {
                return entry.endTimeUs;
            }
            long cap = saturatingAdd(entry.startTimeUs, FALLBACK_UNSET_DURATION_US);
            for (int j = index + 1; j < cuesList.size(); j++) {
                long nextStart = cuesList.get(j).startTimeUs;
                if (nextStart > entry.startTimeUs) {
                    return Math.min(nextStart, cap);
                }
            }
            return cap;
        }

        private int indexOfFirstStartingAfter(long timeUs) {
            int low = 0;
            int high = cuesList.size();
            while (low < high) {
                int mid = (low + high) >>> 1;
                if (cuesList.get(mid).startTimeUs <= timeUs) {
                    low = mid + 1;
                } else {
                    high = mid;
                }
            }
            return low;
        }

        @NonNull
        List<String> collectUpcomingCueTexts(long afterTimeUs, long horizonTimeUs, int maxTexts) {
            if (cuesList.isEmpty() || maxTexts <= 0 || horizonTimeUs <= afterTimeUs) {
                return Collections.emptyList();
            }
            Set<String> distinct = new LinkedHashSet<>();
            int startIdx = indexOfFirstStartingAfter(afterTimeUs);
            for (int i = startIdx; i < cuesList.size() && distinct.size() < maxTexts; i++) {
                CuesWithTiming entry = cuesList.get(i);
                if (entry.startTimeUs > horizonTimeUs) {
                    break;
                }
                if (entry.cues == null || entry.cues.isEmpty()) {
                    continue;
                }
                for (Cue c : entry.cues) {
                    if (distinct.size() >= maxTexts) {
                        break;
                    }
                    if (c != null && c.text != null) {
                        String t = c.text.toString().trim();
                        if (!t.isEmpty()) {
                            distinct.add(t);
                        }
                    }
                }
            }
            return distinct.isEmpty() ? Collections.emptyList() : new ArrayList<>(distinct);
        }

        @NonNull
        long[] extractMediaStartTimes(long streamOffsetUs) {
            if (cuesList.isEmpty()) {
                return new long[0];
            }
            long base = streamOffsetUs != C.TIME_UNSET ? streamOffsetUs : 0L;
            long[] tmp = new long[cuesList.size()];
            int count = 0;
            long prevMediaUs = Long.MIN_VALUE;
            for (int i = 0; i < cuesList.size(); i++) {
                CuesWithTiming entry = cuesList.get(i);
                if (entry.cues == null || entry.cues.isEmpty()) {
                    continue;
                }
                boolean hasNonEmptyText = false;
                for (Cue c : entry.cues) {
                    if (c != null && c.text != null && !c.text.toString().trim().isEmpty()) {
                        hasNonEmptyText = true;
                        break;
                    }
                }
                if (!hasNonEmptyText) {
                    continue;
                }
                long mediaUs = saturatingAdd(entry.startTimeUs, -base);
                if (count > 0 && Math.abs(mediaUs - prevMediaUs) < 40_000L) {
                    continue;
                }
                tmp[count++] = mediaUs;
                prevMediaUs = mediaUs;
            }
            return count == tmp.length ? tmp : java.util.Arrays.copyOf(tmp, count);
        }

        @NonNull
        CuesWithTiming[] snapshotEntries() {
            if (cuesList.isEmpty()) {
                return new CuesWithTiming[0];
            }
            return cuesList.toArray(new CuesWithTiming[0]);
        }

        private static final class ActiveMergeEntry {
            final CuesWithTiming cuesWithTiming;
            final long effectiveDurationUs;

            ActiveMergeEntry(CuesWithTiming cuesWithTiming, long effectiveDurationUs) {
                this.cuesWithTiming = cuesWithTiming;
                this.effectiveDurationUs = effectiveDurationUs;
            }
        }

        private static final Comparator<ActiveMergeEntry> ACTIVE_MERGE_COMPARATOR = (a, b) -> {
            int cmpStart = Long.compare(a.cuesWithTiming.startTimeUs, b.cuesWithTiming.startTimeUs);
            if (cmpStart != 0) {
                return cmpStart;
            }
            // مثل Media3 MergingCuesResolver: المدة الأطول أولاً لتفادي اهتزاز الترتيب الرأسي.
            return Long.compare(b.effectiveDurationUs, a.effectiveDurationUs);
        };
    }

    // =========================================================================
    // مُقدّم الترجمة المخصص (يدعم المسار الحديث + التراجع التلقائي للمسار التقليدي)
    // =========================================================================

    interface CueSampleDecoder {
        CuesWithTiming decode(long startTimeUs, byte[] bytes, int offset, int length);
    }

    static final class OffsetTextRenderer extends BaseRenderer implements Handler.Callback {
        private static final int MSG_UPDATE_OUTPUT = 1;
        private static final int MSG_UPCOMING_CUES = 2;
        private static final int REPLACEMENT_STATE_NONE = 0;
        private static final int REPLACEMENT_STATE_SIGNAL_END_OF_STREAM = 1;
        private static final int REPLACEMENT_STATE_WAIT_END_OF_STREAM = 2;

        static final int MAX_SAMPLES_PER_RENDER = 64;
        static final int MAX_OFFSET_CATCHUP_FUTURE_PER_RENDER = 256;
        static final int MAX_CATCHUP_SAMPLES_PER_RENDER = 4096;
        static final int LOOKAHEAD_PAUSE_MIN_CUES = 256;
        static final int BITMAP_LOOKAHEAD_PAUSE_MIN_CUES = 6;
        static final long CUE_LOOKAHEAD_WINDOW_US = 90_000_000L;
        static final long SHIFTED_CUE_LOOKAHEAD_WINDOW_US = 180_000_000L;
        static final long BITMAP_CUE_LOOKAHEAD_WINDOW_US = 15_000_000L;
        static final long CUE_RETAIN_WINDOW_US = 65_000_000L;
        static final long BITMAP_CUE_RETAIN_WINDOW_US = 15_000_000L;
        static final int SOFT_RETAIN_TEXT_CUES = 16384;
        static final int MAX_BUFFERED_CUES = 32768;
        static final int MAX_BUFFERED_BITMAP_CUES = 16;
        private static final long UPCOMING_PREFETCH_HORIZON_US = 25_000_000L;
        private static final long UPCOMING_PREFETCH_MIN_STEP_US = 500_000L;
        private static final int UPCOMING_PREFETCH_MAX_ITEMS = 8;

        private final TextOutput output;
        @Nullable
        private final Handler outputHandler;
        private final SubtitleDecoderFactory subtitleDecoderFactory;
        private final SubtitleOffsetState offsetState;
        private final CueSampleDecoder cueSampleDecoder;
        private final DecoderInputBuffer cueDecoderInputBuffer =
                new DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL);
        private final FormatHolder formatHolder = new FormatHolder();
        private final Timeline.Period scratchPeriod = new Timeline.Period();
        private final Timeline.Window scratchWindow = new Timeline.Window();

        @Nullable
        private CueTimelineResolver cuesResolver;
        @Nullable
        private CueTimelineResolver previousPeriodResolver;
        private long previousPeriodStreamOffsetUs = C.TIME_UNSET;
        private long activeStreamStartPositionUs = C.TIME_UNSET;
        private long activeStreamOffsetUs = C.TIME_UNSET;
        private boolean positionResetSinceLastRender;
        @Nullable
        private Format streamFormat;
        @Nullable
        private MediaSource.MediaPeriodId currentMediaPeriodId;
        private boolean inputStreamEnded;
        private boolean outputStreamEnded;
        private boolean streamDrainedFromStart;
        private boolean everCompletedWithoutPrune;
        private long lastRendererPositionUs = C.TIME_UNSET;
        private long lastQueryPositionUs = C.TIME_UNSET;
        private long lastAppliedOffsetUs = Long.MIN_VALUE;
        private double lastAppliedScaleFactor = Double.NaN;
        private long lastPrefetchQueryPositionUs = C.TIME_UNSET;
        private int lastDiagSnapshotSize = -1;
        private boolean lastDiagSnapshotComplete = false;
        @Nullable
        private ImmutableList<Cue> lastEmittedCues = null;
        @Nullable
        private IOException streamError;

        // مسار احتياطي للتنسيقات التقليدية غير المحوّلة (مثل CEA-608/708 في بث MPEG-TS المباشر).
        private boolean waitingForKeyFrame;
        private int decoderReplacementState;
        @Nullable
        private SubtitleDecoder subtitleDecoder;
        @Nullable
        private SubtitleInputBuffer nextSubtitleInputBuffer;
        @Nullable
        private SubtitleOutputBuffer subtitle;
        @Nullable
        private SubtitleOutputBuffer nextSubtitle;
        private int nextSubtitleEventIndex;

        OffsetTextRenderer(@NonNull TextOutput output,
                           @Nullable Looper outputLooper,
                           @NonNull SubtitleDecoderFactory subtitleDecoderFactory,
                           @NonNull SubtitleOffsetState offsetState) {
            this(output, outputLooper, subtitleDecoderFactory, offsetState, new CueDecoder()::decode);
        }

        OffsetTextRenderer(@NonNull TextOutput output,
                           @Nullable Looper outputLooper,
                           @NonNull SubtitleDecoderFactory subtitleDecoderFactory,
                           @NonNull SubtitleOffsetState offsetState,
                           @NonNull CueSampleDecoder cueSampleDecoder) {
            super(C.TRACK_TYPE_TEXT);
            this.output = Objects.requireNonNull(output);
            this.outputHandler = outputLooper == null ? null : Util.createHandler(outputLooper, this);
            this.subtitleDecoderFactory = Objects.requireNonNull(subtitleDecoderFactory);
            this.offsetState = Objects.requireNonNull(offsetState);
            this.cueSampleDecoder = Objects.requireNonNull(cueSampleDecoder);
        }

        @NonNull
        @Override
        public String getName() {
            return "OffsetTextRenderer";
        }

        @Override
        public int supportsFormat(@NonNull Format format) {
            if (isCuesWithTiming(format) || subtitleDecoderFactory.supportsFormat(format)) {
                return RendererCapabilities.create(
                        format.cryptoType == C.CRYPTO_TYPE_NONE
                                ? C.FORMAT_HANDLED
                                : C.FORMAT_UNSUPPORTED_DRM);
            } else if (MimeTypes.isText(format.sampleMimeType)) {
                return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_SUBTYPE);
            } else {
                return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE);
            }
        }

        @Override
        protected void onStreamChanged(@NonNull Format[] formats,
                                       long startPositionUs,
                                       long offsetUs,
                                       @NonNull MediaSource.MediaPeriodId mediaPeriodId) {
            MediaSource.MediaPeriodId prevMediaPeriodId = this.currentMediaPeriodId;
            long prevStreamOffsetUs = this.activeStreamOffsetUs;
            Format newFormat = formats[0];
            streamFormat = newFormat;
            currentMediaPeriodId = mediaPeriodId;
            activeStreamOffsetUs = offsetUs;
            streamError = null;
            inputStreamEnded = false;
            outputStreamEnded = false;
            long initMediaStartUs = (startPositionUs != C.TIME_UNSET && startPositionUs != C.TIME_END_OF_SOURCE)
                    ? (offsetUs != C.TIME_UNSET ? saturatingAdd(startPositionUs, -offsetUs) : startPositionUs)
                    : 0L;
            streamDrainedFromStart = initMediaStartUs <= 5_000_000L;
            everCompletedWithoutPrune = false;
            lastPrefetchQueryPositionUs = C.TIME_UNSET;
            lastDiagSnapshotSize = -1;
            lastDiagSnapshotComplete = false;
            offsetState.clearCueDiagnostics();
            if (!isCuesWithTiming(newFormat)) {
                cuesResolver = null;
                previousPeriodResolver = null;
                previousPeriodStreamOffsetUs = C.TIME_UNSET;
                activeStreamStartPositionUs = C.TIME_UNSET;
                lastQueryPositionUs = C.TIME_UNSET;
                lastAppliedOffsetUs = Long.MIN_VALUE;
                lastAppliedScaleFactor = Double.NaN;
                if (prevMediaPeriodId != null && prevMediaPeriodId.equals(mediaPeriodId)
                        && lastEmittedCues != null && !lastEmittedCues.isEmpty()) {
                    clearOutput();
                } else {
                    lastEmittedCues = null;
                }
                if (subtitleDecoder != null) {
                    decoderReplacementState = REPLACEMENT_STATE_SIGNAL_END_OF_STREAM;
                } else {
                    initSubtitleDecoder();
                }
            } else {
                if (subtitleDecoder != null) {
                    releaseSubtitleDecoder();
                }
                boolean mergeMode = newFormat.cueReplacementBehavior == Format.CUE_REPLACEMENT_BEHAVIOR_MERGE;
                boolean isDifferentPeriod = prevMediaPeriodId != null && !prevMediaPeriodId.equals(mediaPeriodId);
                boolean canPreservePreviousPeriod = isDifferentPeriod
                        && !positionResetSinceLastRender
                        && cuesResolver != null
                        && startPositionUs != C.TIME_UNSET
                        && startPositionUs != C.TIME_END_OF_SOURCE
                        && (lastRendererPositionUs == C.TIME_UNSET || lastRendererPositionUs < startPositionUs);
                if (canPreservePreviousPeriod) {
                    // انتقال سلس بين فترتين مختلفتين (replaceStream دون resetPosition): نعزل محلّل الفترة
                    // السابقة بإزاحتها الزمنية الخاصة حتى بلوغ startPositionUs، ونُنشئ محلّلاً مستقلاً للفترة الجديدة
                    // لمنع قفزات scaleFactor أو تسرب عبارات الفترة الجديدة مبكراً.
                    if (previousPeriodResolver == null) {
                        previousPeriodResolver = cuesResolver;
                        previousPeriodStreamOffsetUs = prevStreamOffsetUs;
                    }
                    activeStreamStartPositionUs = startPositionUs;
                    cuesResolver = new CueTimelineResolver(mergeMode);
                    lastQueryPositionUs = C.TIME_UNSET;
                } else {
                    previousPeriodResolver = null;
                    previousPeriodStreamOffsetUs = C.TIME_UNSET;
                    activeStreamStartPositionUs = C.TIME_UNSET;
                    if (prevMediaPeriodId != null && prevMediaPeriodId.equals(mediaPeriodId)
                            && lastEmittedCues != null && !lastEmittedCues.isEmpty()) {
                        // تبديل مسار ترجمة داخل نفس الفترة: امسح نص المسار القديم فوراً لمنع الاختلاط
                        clearOutput();
                    }
                    cuesResolver = new CueTimelineResolver(mergeMode);
                    lastQueryPositionUs = C.TIME_UNSET;
                    lastAppliedOffsetUs = Long.MIN_VALUE;
                    lastAppliedScaleFactor = Double.NaN;
                    lastEmittedCues = null;
                }
            }
        }

        @Override
        protected void onPositionReset(long positionUs, boolean joining, boolean sampleStreamIsResetToKeyFrame) {
            positionResetSinceLastRender = true;
            lastRendererPositionUs = positionUs;
            lastQueryPositionUs = C.TIME_UNSET;
            lastAppliedOffsetUs = Long.MIN_VALUE;
            lastAppliedScaleFactor = Double.NaN;
            lastPrefetchQueryPositionUs = C.TIME_UNSET;
            streamError = null;
            previousPeriodResolver = null;
            previousPeriodStreamOffsetUs = C.TIME_UNSET;
            activeStreamStartPositionUs = C.TIME_UNSET;
            if (outputHandler != null) {
                outputHandler.removeMessages(MSG_UPCOMING_CUES);
            }
            if (cuesResolver != null) {
                long currentOffsetUs = clampRuntimeOffsetUs(offsetState.getOffsetUs());
                double currentScale = SubtitleOffsetState.clampScaleFactor(offsetState.getScaleFactor());
                long sOffsetUs = getStreamOffsetUs();
                long targetQueryEstimateUs = scaledQueryPositionUs(
                        positionUs, sOffsetUs, currentOffsetUs, currentScale);
                cuesResolver.retainOnSeek(targetQueryEstimateUs);
                if (everCompletedWithoutPrune && !cuesResolver.wasAnyPruned()) {
                    streamDrainedFromStart = true;
                } else {
                    everCompletedWithoutPrune = false;
                    long resetMediaUs = (positionUs != C.TIME_UNSET && positionUs != C.TIME_END_OF_SOURCE)
                            ? (sOffsetUs != C.TIME_UNSET ? saturatingAdd(positionUs, -sOffsetUs) : positionUs)
                            : 0L;
                    if (resetMediaUs <= 5_000_000L) {
                        streamDrainedFromStart = true;
                    } else if (streamDrainedFromStart
                            && cuesResolver.size() > 0
                            && positionUs != C.TIME_UNSET
                            && positionUs <= cuesResolver.maxStartTimeUs()) {
                        streamDrainedFromStart = true;
                    } else {
                        streamDrainedFromStart = false;
                    }
                }
            }
            clearOutput();
            inputStreamEnded = false;
            outputStreamEnded = false;
            if (streamFormat != null && !isCuesWithTiming(streamFormat)) {
                if (decoderReplacementState != REPLACEMENT_STATE_NONE) {
                    replaceSubtitleDecoder();
                } else {
                    releaseSubtitleBuffers();
                    if (subtitleDecoder != null) {
                        subtitleDecoder.flush();
                        subtitleDecoder.setOutputStartTimeUs(getLastResetPositionUs());
                    }
                }
            }
        }

        @Override
        public void render(long positionUs, long elapsedRealtimeUs) {
            positionResetSinceLastRender = false;
            if (streamFormat == null) {
                return;
            }
            if (maybeEndAtFinalPosition(positionUs)) {
                return;
            }
            long currentOffsetUs = clampRuntimeOffsetUs(offsetState.getOffsetUs());
            double currentScale = SubtitleOffsetState.clampScaleFactor(offsetState.getScaleFactor());
            boolean offsetOrScaleChanged = currentOffsetUs != lastAppliedOffsetUs
                    || Double.isNaN(lastAppliedScaleFactor)
                    || Math.abs(currentScale - lastAppliedScaleFactor) >= 1e-7;
            if (isCuesWithTiming(streamFormat)) {
                if (outputStreamEnded) {
                    if (!offsetOrScaleChanged) {
                        return;
                    }
                    // إذا غيّر المستخدم الإزاحة أو معامل FPS بعد انتهاء عينات المسار نعيد التقييم من النافذة المحتفظ بها.
                    outputStreamEnded = false;
                }
                renderFromCuesWithTiming(positionUs);
            } else {
                if (outputStreamEnded) {
                    if (!offsetOrScaleChanged || (subtitle == null && nextSubtitle == null)) {
                        return;
                    }
                    outputStreamEnded = false;
                }
                renderFromSubtitles(positionUs);
                maybeEndAtFinalPosition(positionUs);
            }
        }

        @Override
        protected void onDisabled() {
            streamFormat = null;
            currentMediaPeriodId = null;
            activeStreamOffsetUs = C.TIME_UNSET;
            positionResetSinceLastRender = false;
            streamError = null;
            if (outputHandler != null) {
                outputHandler.removeMessages(MSG_UPCOMING_CUES);
            }
            if (previousPeriodResolver != null) {
                previousPeriodResolver.clear();
                previousPeriodResolver = null;
            }
            previousPeriodStreamOffsetUs = C.TIME_UNSET;
            activeStreamStartPositionUs = C.TIME_UNSET;
            if (cuesResolver != null) {
                cuesResolver.clear();
                cuesResolver = null;
            }
            clearOutput();
            lastRendererPositionUs = C.TIME_UNSET;
            lastQueryPositionUs = C.TIME_UNSET;
            lastAppliedOffsetUs = Long.MIN_VALUE;
            lastAppliedScaleFactor = Double.NaN;
            lastPrefetchQueryPositionUs = C.TIME_UNSET;
            streamDrainedFromStart = false;
            everCompletedWithoutPrune = false;
            lastDiagSnapshotSize = -1;
            lastDiagSnapshotComplete = false;
            offsetState.clearCueDiagnostics();
            lastEmittedCues = null;
            if (subtitleDecoder != null) {
                releaseSubtitleDecoder();
            }
        }

        @Override
        public boolean isEnded() {
            return outputStreamEnded;
        }

        @Override
        public boolean isReady() {
            if (streamFormat == null) {
                return true;
            }
            if (streamError == null) {
                try {
                    maybeThrowStreamError();
                } catch (IOException e) {
                    streamError = e;
                }
            }
            if (streamError != null) {
                if (isCuesWithTiming(streamFormat)) {
                    CueTimelineResolver activeResolver = previousPeriodResolver != null
                            ? previousPeriodResolver
                            : cuesResolver;
                    if (activeResolver == null) {
                        return false;
                    }
                    long refUs = lastQueryPositionUs != C.TIME_UNSET
                            ? lastQueryPositionUs
                            : lastRendererPositionUs;
                    if (refUs == C.TIME_UNSET) {
                        return false;
                    }
                    return activeResolver.getNextCueChangeTimeUs(refUs) != C.TIME_END_OF_SOURCE;
                } else {
                    if (outputStreamEnded
                            || (inputStreamEnded
                            && hasNoEventsAfter(subtitle, lastRendererPositionUs)
                            && hasNoEventsAfter(nextSubtitle, lastRendererPositionUs)
                            && nextSubtitleInputBuffer != null)) {
                        return false;
                    }
                }
            }
            return true;
        }

        @Override
        @SuppressWarnings("unchecked")
        public boolean handleMessage(@NonNull Message msg) {
            if (msg.what == MSG_UPDATE_OUTPUT) {
                invokeUpdateOutputInternal((CueGroup) msg.obj);
                return true;
            } else if (msg.what == MSG_UPCOMING_CUES) {
                UpcomingCuesListener listener = offsetState.getUpcomingCuesListener();
                if (listener != null && msg.obj instanceof List) {
                    listener.onUpcomingCues((List<String>) msg.obj);
                }
                return true;
            }
            throw new IllegalStateException("Unknown message: " + msg.what);
        }

        // ---- المسار الحديث: application/x-media3-cues ----

        private void renderFromCuesWithTiming(long positionUs) {
            if (this.cuesResolver == null) {
                return;
            }
            if (previousPeriodResolver != null
                    && (activeStreamStartPositionUs == C.TIME_UNSET || positionUs >= activeStreamStartPositionUs)) {
                previousPeriodResolver = null;
                previousPeriodStreamOffsetUs = C.TIME_UNSET;
                activeStreamStartPositionUs = C.TIME_UNSET;
                lastQueryPositionUs = C.TIME_UNSET;
            }

            long currentOffsetUs = clampRuntimeOffsetUs(offsetState.getOffsetUs());
            double currentScale = SubtitleOffsetState.clampScaleFactor(offsetState.getScaleFactor());
            long newStreamOffsetUs = getStreamOffsetUs();
            long drainPosUs = (previousPeriodResolver != null && activeStreamStartPositionUs != C.TIME_UNSET)
                    ? Math.max(positionUs, activeStreamStartPositionUs)
                    : positionUs;
            long drainQueryUs = scaledQueryPositionUs(drainPosUs, newStreamOffsetUs, currentOffsetUs, currentScale);

            boolean drainedRelevantToCurrent = drainCuesWithTiming(drainPosUs, drainQueryUs);
            if (this.cuesResolver == null) {
                return;
            }
            if (maybeEndAtFinalPosition(positionUs)) {
                return;
            }

            boolean usingPreviousPeriod = previousPeriodResolver != null;
            CueTimelineResolver evalResolver = usingPreviousPeriod ? previousPeriodResolver : this.cuesResolver;
            long evalStreamOffsetUs = usingPreviousPeriod ? previousPeriodStreamOffsetUs : newStreamOffsetUs;
            long queryPositionUs = scaledQueryPositionUs(
                    positionUs, evalStreamOffsetUs, currentOffsetUs, currentScale);
            boolean addedRelevantCue = !usingPreviousPeriod && drainedRelevantToCurrent;

            boolean offsetChanged = currentOffsetUs != lastAppliedOffsetUs
                    || Double.isNaN(lastAppliedScaleFactor)
                    || Math.abs(currentScale - lastAppliedScaleFactor) >= 1e-7;
            boolean positionMovedBackward = lastQueryPositionUs != C.TIME_UNSET
                    && queryPositionUs < lastQueryPositionUs;
            boolean firstEvaluation = lastQueryPositionUs == C.TIME_UNSET;

            boolean needsUpdate = addedRelevantCue || offsetChanged || positionMovedBackward || firstEvaluation;
            if (!needsUpdate) {
                long nextChangeFromLast = evalResolver.getNextCueChangeTimeUs(lastQueryPositionUs);
                if (nextChangeFromLast != C.TIME_END_OF_SOURCE && nextChangeFromLast <= queryPositionUs) {
                    needsUpdate = true;
                }
            }

            if (needsUpdate) {
                ImmutableList<Cue> cuesAtTime = evalResolver.getCuesAtTimeUs(queryPositionUs);
                if (!areCueListsEqual(cuesAtTime, lastEmittedCues)) {
                    long prevChangeUs = evalResolver.getPreviousCueChangeTimeUs(queryPositionUs);
                    long presentationBaseUs = prevChangeUs != C.TIME_UNSET
                            ? unscaledPresentationPositionUs(prevChangeUs, evalStreamOffsetUs, currentOffsetUs, currentScale)
                            : positionUs;
                    updateOutput(new CueGroup(cuesAtTime, safePresentationTimeUs(presentationBaseUs, evalStreamOffsetUs)));
                    lastEmittedCues = cuesAtTime;
                }
            }

            maybeDispatchUpcomingCues(evalResolver, queryPositionUs, needsUpdate);

            long pruneReferenceUs = Math.min(positionUs, queryPositionUs);
            long pruneCutoffUs = computeSmartPruneCutoffUs(
                    evalResolver, positionUs, evalStreamOffsetUs, pruneReferenceUs);
            int maxEntries = evalResolver.hasBitmapCues() ? MAX_BUFFERED_BITMAP_CUES : MAX_BUFFERED_CUES;
            evalResolver.pruneOldCues(pruneCutoffUs, pruneReferenceUs, maxEntries);

            long currentMediaPosUs = evalStreamOffsetUs != C.TIME_UNSET
                    ? saturatingAdd(positionUs, -evalStreamOffsetUs)
                    : positionUs;
            boolean currentPeriodStreamEnded = inputStreamEnded || hasReadStreamToEnd();
            if (!usingPreviousPeriod
                    && currentPeriodStreamEnded
                    && streamDrainedFromStart
                    && !evalResolver.wasAnyPruned()
                    && !evalResolver.hasBitmapCues()) {
                everCompletedWithoutPrune = true;
            }
            if (evalResolver.wasAnyPruned() || evalResolver.hasBitmapCues()) {
                everCompletedWithoutPrune = false;
            }
            boolean nowComplete = !usingPreviousPeriod
                    && everCompletedWithoutPrune
                    && !evalResolver.wasAnyPruned()
                    && !evalResolver.hasBitmapCues();
            int nowSize = evalResolver.size();
            if (nowSize != lastDiagSnapshotSize || nowComplete != lastDiagSnapshotComplete) {
                lastDiagSnapshotSize = nowSize;
                lastDiagSnapshotComplete = nowComplete;
                // Never pin uncompressed PGS/VobSub/DVB Bitmaps inside rawBufferedCuesSnapshot (SRT export is text-only).
                CuesWithTiming[] cuesSnapshot = evalResolver.hasBitmapCues()
                        ? new CuesWithTiming[0]
                        : evalResolver.snapshotEntries();
                offsetState.updateCueDiagnostics(
                        evalResolver.extractMediaStartTimes(evalStreamOffsetUs),
                        cuesSnapshot,
                        evalStreamOffsetUs,
                        nowSize,
                        currentMediaPosUs,
                        nowComplete);
            } else {
                offsetState.updateLastMediaPosUs(currentMediaPosUs);
            }

            if (!usingPreviousPeriod) {
                long upcomingChangeUs = evalResolver.getNextCueChangeTimeUs(queryPositionUs);
                if (inputStreamEnded && upcomingChangeUs == C.TIME_END_OF_SOURCE) {
                    outputStreamEnded = true;
                }
            }

            lastRendererPositionUs = positionUs;
            lastQueryPositionUs = queryPositionUs;
            lastAppliedOffsetUs = currentOffsetUs;
            lastAppliedScaleFactor = currentScale;
        }

        private static long computeSmartPruneCutoffUs(@NonNull CueTimelineResolver resolver,
                                                      long positionUs,
                                                      long streamOffsetUs,
                                                      long pruneReferenceUs) {
            long baseCutoffUs = pruneReferenceUs > Long.MIN_VALUE + CUE_RETAIN_WINDOW_US
                    ? pruneReferenceUs - CUE_RETAIN_WINDOW_US
                    : Long.MIN_VALUE;
            if (resolver.hasBitmapCues()) {
                return pruneReferenceUs > Long.MIN_VALUE + BITMAP_CUE_RETAIN_WINDOW_US
                        ? pruneReferenceUs - BITMAP_CUE_RETAIN_WINDOW_US
                        : Long.MIN_VALUE;
            }
            if (resolver.size() <= SOFT_RETAIN_TEXT_CUES) {
                // نحتفظ بكامل عبارات الفيلم النصية في الذاكرة (بضعة ميجابايت فقط) لضمان استجابة فورية 0ms
                // عند تغيير معامل FPS (مثل 25 -> 23.976) أو الإزاحة في منتصف أو نهاية الفيلم دون أي انقطاع.
                return Long.MIN_VALUE;
            }
            long worstCaseMinQueryUs = scaledQueryPositionUs(
                    positionUs,
                    streamOffsetUs,
                    SubtitleOffsetState.MAX_EXTENDED_OFFSET_MS * 1000L,
                    SubtitleOffsetState.MIN_SCALE_FACTOR);
            long paddedWorstCaseUs = worstCaseMinQueryUs > Long.MIN_VALUE + CUE_RETAIN_WINDOW_US
                    ? worstCaseMinQueryUs - CUE_RETAIN_WINDOW_US
                    : Long.MIN_VALUE;
            return Math.min(baseCutoffUs, paddedWorstCaseUs);
        }

        private void maybeDispatchUpcomingCues(@NonNull CueTimelineResolver resolver,
                                               long queryPositionUs,
                                               boolean forceCheck) {
            UpcomingCuesListener listener = offsetState.getUpcomingCuesListener();
            if (listener == null || queryPositionUs == C.TIME_UNSET) {
                return;
            }
            if (!forceCheck && lastPrefetchQueryPositionUs != C.TIME_UNSET
                    && queryPositionUs >= lastPrefetchQueryPositionUs
                    && (queryPositionUs - lastPrefetchQueryPositionUs) < UPCOMING_PREFETCH_MIN_STEP_US) {
                return;
            }
            lastPrefetchQueryPositionUs = queryPositionUs;
            long horizonUs = saturatingAdd(queryPositionUs, UPCOMING_PREFETCH_HORIZON_US);
            List<String> upcoming = resolver.collectUpcomingCueTexts(
                    queryPositionUs, horizonUs, UPCOMING_PREFETCH_MAX_ITEMS);
            if (upcoming.isEmpty()) {
                return;
            }
            if (outputHandler != null) {
                outputHandler.removeMessages(MSG_UPCOMING_CUES);
                outputHandler.obtainMessage(MSG_UPCOMING_CUES, upcoming).sendToTarget();
            } else {
                listener.onUpcomingCues(upcoming);
            }
        }

        private boolean drainCuesWithTiming(long positionUs, long queryPositionUs) {
            if (!inputStreamEnded && hasReadStreamToEnd() && isCurrentStreamFinal()) {
                inputStreamEnded = true;
            }
            boolean addedRelevantCue = false;
            int futureIterations = 0;
            int totalIterations = 0;
            boolean hasActiveShiftOrScale = Math.abs(positionUs - queryPositionUs) > 50_000L;
            boolean isExternalSidecar = streamFormat != null
                    && streamFormat.id != null
                    && streamFormat.id.contains("myplyr_ext_sub");
            boolean queryLagsVideo = queryPositionUs < positionUs - 50_000L;
            boolean eagerTextDrain = (isExternalSidecar || queryLagsVideo)
                    && cuesResolver != null
                    && !cuesResolver.hasBitmapCues();
            long horizonAnchorUs = Math.max(positionUs, queryPositionUs);
            long lookaheadWindowUs = hasActiveShiftOrScale
                    ? SHIFTED_CUE_LOOKAHEAD_WINDOW_US
                    : CUE_LOOKAHEAD_WINDOW_US;
            long lookaheadHorizonUs = saturatingAdd(horizonAnchorUs, lookaheadWindowUs);
            int maxFuturePerRender = eagerTextDrain
                    ? MAX_CATCHUP_SAMPLES_PER_RENDER
                    : (hasActiveShiftOrScale
                            ? MAX_OFFSET_CATCHUP_FUTURE_PER_RENDER
                            : MAX_SAMPLES_PER_RENDER);
            long pruneRefUs = Math.min(positionUs, queryPositionUs);
            long basePruneCutoffUs = pruneRefUs > Long.MIN_VALUE + CUE_RETAIN_WINDOW_US
                    ? pruneRefUs - CUE_RETAIN_WINDOW_US
                    : Long.MIN_VALUE;

            while (!inputStreamEnded
                    && futureIterations < maxFuturePerRender
                    && totalIterations < MAX_CATCHUP_SAMPLES_PER_RENDER
                    && cuesResolver != null) {
                int cap = cuesResolver.hasBitmapCues() ? MAX_BUFFERED_BITMAP_CUES : MAX_BUFFERED_CUES;
                int margin = cuesResolver.hasBitmapCues() ? 8 : 64;
                if (cuesResolver.size() >= cap - margin) {
                    long cutoff = computeSmartPruneCutoffUs(
                            cuesResolver, positionUs, getStreamOffsetUs(), pruneRefUs);
                    cuesResolver.pruneOldCues(
                            cutoff == Long.MIN_VALUE ? basePruneCutoffUs : cutoff,
                            pruneRefUs,
                            Math.max(16, cap - margin * 2));
                    if (cuesResolver.size() >= cap) {
                        break;
                    }
                }
                totalIterations++;
                cueDecoderInputBuffer.clear();
                int result = readSource(formatHolder, cueDecoderInputBuffer, /* readFlags= */ 0);
                if (result == C.RESULT_FORMAT_READ) {
                    if (formatHolder.format != null) {
                        streamFormat = formatHolder.format;
                        if (!isCuesWithTiming(streamFormat)) {
                            cuesResolver = null;
                            if (subtitleDecoder != null) {
                                decoderReplacementState = REPLACEMENT_STATE_SIGNAL_END_OF_STREAM;
                            } else {
                                initSubtitleDecoder();
                            }
                            return addedRelevantCue;
                        }
                        boolean newMergeMode =
                                streamFormat.cueReplacementBehavior == Format.CUE_REPLACEMENT_BEHAVIOR_MERGE;
                        if (cuesResolver.isMergeMode() != newMergeMode) {
                            cuesResolver = new CueTimelineResolver(newMergeMode);
                            lastEmittedCues = null;
                            addedRelevantCue = true;
                        }
                    }
                    continue;
                } else if (result == C.RESULT_NOTHING_READ) {
                    break;
                }
                if (cueDecoderInputBuffer.isEndOfStream()) {
                    inputStreamEnded = true;
                    break;
                }
                long sampleTimeUs = cueDecoderInputBuffer.timeUs;
                if (sampleTimeUs > horizonAnchorUs) {
                    futureIterations++;
                }
                cueDecoderInputBuffer.flip();
                ByteBuffer data = cueDecoderInputBuffer.data;
                if (data == null || data.remaining() == 0) {
                    cueDecoderInputBuffer.clear();
                    continue;
                }
                try {
                    byte[] bytes;
                    int offset;
                    int length = data.remaining();
                    if (data.hasArray()) {
                        bytes = data.array();
                        offset = data.arrayOffset() + data.position();
                    } else {
                        bytes = new byte[length];
                        data.get(bytes);
                        offset = 0;
                    }
                    CuesWithTiming cuesWithTiming =
                            cueSampleDecoder.decode(sampleTimeUs, bytes, offset, length);
                    if (cuesResolver.addCues(cuesWithTiming, queryPositionUs)) {
                        addedRelevantCue = true;
                    }
                } catch (RuntimeException e) {
                    Log.w(TAG, "Skipping malformed encoded cue sample at " + sampleTimeUs + "us: " + e.getMessage());
                } finally {
                    cueDecoderInputBuffer.clear();
                }

                // توقّف ذكي عن استنزاف طابور العينات المستقبلي في الحلقات كثيفة الترجمة (>256 عبارة)،
                // حتى لا تُقتطع عبارات نهاية الفيلم/الأنمي مع بقاء استجابة فورية للبحث والتسريع.
                boolean bitmapTrack = cuesResolver != null && cuesResolver.hasBitmapCues();
                int lookaheadPauseMinCues = bitmapTrack
                        ? BITMAP_LOOKAHEAD_PAUSE_MIN_CUES
                        : (eagerTextDrain ? SOFT_RETAIN_TEXT_CUES : LOOKAHEAD_PAUSE_MIN_CUES);
                long effectiveHorizonUs = bitmapTrack
                        ? saturatingAdd(horizonAnchorUs, BITMAP_CUE_LOOKAHEAD_WINDOW_US)
                        : lookaheadHorizonUs;
                if (cuesResolver != null
                        && cuesResolver.size() >= lookaheadPauseMinCues
                        && sampleTimeUs > effectiveHorizonUs) {
                    break;
                }
            }
            return addedRelevantCue;
        }

        private boolean maybeEndAtFinalPosition(long positionUs) {
            long finalEndPositionUs = resolveFinalEndPositionUs();
            if (finalEndPositionUs == C.TIME_UNSET || positionUs < finalEndPositionUs) {
                return false;
            }
            lastRendererPositionUs = positionUs;
            if (!outputStreamEnded) {
                if (!isCuesWithTiming(streamFormat)) {
                    releaseSubtitleBuffers();
                }
                outputStreamEnded = true;
            }
            if (lastEmittedCues != null && !lastEmittedCues.isEmpty()) {
                clearOutput();
            }
            return true;
        }

        private long resolveFinalEndPositionUs() {
            if (!isCurrentStreamFinal()
                    || (!inputStreamEnded && !hasReadStreamToEnd())
                    || currentMediaPeriodId == null
                    || currentMediaPeriodId.isAd()) {
                return C.TIME_UNSET;
            }
            Timeline timeline = getTimeline();
            if (timeline == null || timeline.isEmpty()) {
                return C.TIME_UNSET;
            }
            int periodIndex = timeline.getIndexOfPeriod(currentMediaPeriodId.periodUid);
            if (periodIndex == C.INDEX_UNSET) {
                return C.TIME_UNSET;
            }
            timeline.getPeriod(periodIndex, scratchPeriod);
            int windowIndex = scratchPeriod.windowIndex;
            if (windowIndex < 0 || windowIndex >= timeline.getWindowCount()) {
                return C.TIME_UNSET;
            }
            timeline.getWindow(windowIndex, scratchWindow);
            if (scratchWindow.isDynamic || scratchWindow.isLive() || scratchWindow.isPlaceholder) {
                return C.TIME_UNSET;
            }
            long durationUs = scratchPeriod.durationUs;
            if (currentMediaPeriodId.nextAdGroupIndex >= 0
                    && currentMediaPeriodId.nextAdGroupIndex < scratchPeriod.getAdGroupCount()) {
                long adGroupTimeUs = scratchPeriod.getAdGroupTimeUs(currentMediaPeriodId.nextAdGroupIndex);
                if (adGroupTimeUs != C.TIME_END_OF_SOURCE && adGroupTimeUs != C.TIME_UNSET) {
                    durationUs = adGroupTimeUs;
                }
            }
            if (durationUs == C.TIME_UNSET || durationUs == C.TIME_END_OF_SOURCE || durationUs <= 0L) {
                return C.TIME_UNSET;
            }
            long streamOffset = getStreamOffsetUs();
            if (streamOffset == C.TIME_UNSET) {
                return durationUs;
            }
            return saturatingAdd(streamOffset, durationUs);
        }

        // ---- المسار الاحتياطي التقليدي (CEA-608 / CEA-708) ----

        private void renderFromSubtitles(long positionUs) {
            lastRendererPositionUs = positionUs;
            long currentOffsetUs = clampRuntimeOffsetUs(offsetState.getOffsetUs());
            double currentScale = SubtitleOffsetState.clampScaleFactor(offsetState.getScaleFactor());
            long streamOffsetUs = getStreamOffsetUs();
            boolean offsetOrScaleChanged = currentOffsetUs != lastAppliedOffsetUs
                    || Double.isNaN(lastAppliedScaleFactor)
                    || Math.abs(currentScale - lastAppliedScaleFactor) >= 1e-7;

            if (subtitleDecoder == null) {
                initSubtitleDecoder();
            }
            if (subtitleDecoder instanceof OffsetDecoder) {
                ((OffsetDecoder) subtitleDecoder).setStreamOffsetUs(streamOffsetUs);
            }
            if (nextSubtitle == null) {
                subtitleDecoder.setPositionUs(positionUs);
                try {
                    nextSubtitle = subtitleDecoder.dequeueOutputBuffer();
                } catch (SubtitleDecoderException e) {
                    handleDecoderError(e);
                    return;
                }
            }
            if (getState() != STATE_STARTED) {
                return;
            }

            boolean textRendererNeedsUpdate = false;
            if (offsetOrScaleChanged) {
                if (subtitle != null && !subtitle.isEndOfStream()) {
                    subtitle = rewrapOutputBuffer(subtitle, currentOffsetUs, currentScale, streamOffsetUs);
                    nextSubtitleEventIndex = subtitle.getNextEventTimeIndex(positionUs);
                    textRendererNeedsUpdate = true;
                }
                if (nextSubtitle != null && !nextSubtitle.isEndOfStream()) {
                    nextSubtitle = rewrapOutputBuffer(nextSubtitle, currentOffsetUs, currentScale, streamOffsetUs);
                }
                lastAppliedOffsetUs = currentOffsetUs;
                lastAppliedScaleFactor = currentScale;
            }

            if (subtitle != null) {
                long subtitleNextEventTimeUs = getNextEventTime();
                while (subtitleNextEventTimeUs <= positionUs) {
                    nextSubtitleEventIndex++;
                    subtitleNextEventTimeUs = getNextEventTime();
                    textRendererNeedsUpdate = true;
                }
            }
            if (nextSubtitle != null) {
                SubtitleOutputBuffer next = nextSubtitle;
                if (next.isEndOfStream()) {
                    if (!textRendererNeedsUpdate && getNextEventTime() == Long.MAX_VALUE) {
                        if (decoderReplacementState == REPLACEMENT_STATE_WAIT_END_OF_STREAM) {
                            replaceSubtitleDecoder();
                        } else {
                            releaseSubtitleBuffers();
                            outputStreamEnded = true;
                        }
                    }
                } else if (next.timeUs <= positionUs) {
                    if (subtitle != null) {
                        subtitle.release();
                    }
                    nextSubtitleEventIndex = next.getNextEventTimeIndex(positionUs);
                    subtitle = next;
                    nextSubtitle = null;
                    textRendererNeedsUpdate = true;
                }
            }

            if (textRendererNeedsUpdate && subtitle != null) {
                long presentationTimeUs = safePresentationTimeUs(getCurrentEventTimeUs(positionUs));
                ImmutableList<Cue> cues = ImmutableList.copyOf(subtitle.getCues(positionUs));
                if (!areCueListsEqual(cues, lastEmittedCues)) {
                    updateOutput(new CueGroup(cues, presentationTimeUs));
                    lastEmittedCues = cues;
                }
            }

            if (decoderReplacementState == REPLACEMENT_STATE_WAIT_END_OF_STREAM) {
                return;
            }

            try {
                while (!inputStreamEnded) {
                    SubtitleInputBuffer nextInputBuffer = nextSubtitleInputBuffer;
                    if (nextInputBuffer == null) {
                        nextInputBuffer = subtitleDecoder.dequeueInputBuffer();
                        if (nextInputBuffer == null) {
                            return;
                        }
                        nextSubtitleInputBuffer = nextInputBuffer;
                    }
                    if (decoderReplacementState == REPLACEMENT_STATE_SIGNAL_END_OF_STREAM) {
                        nextInputBuffer.clear();
                        nextInputBuffer.setFlags(C.BUFFER_FLAG_END_OF_STREAM);
                        subtitleDecoder.queueInputBuffer(nextInputBuffer);
                        nextSubtitleInputBuffer = null;
                        decoderReplacementState = REPLACEMENT_STATE_WAIT_END_OF_STREAM;
                        return;
                    }
                    if (hasReadStreamToEnd() && isCurrentStreamFinal()) {
                        nextInputBuffer.clear();
                        nextInputBuffer.setFlags(C.BUFFER_FLAG_END_OF_STREAM);
                        inputStreamEnded = true;
                        waitingForKeyFrame = false;
                        subtitleDecoder.queueInputBuffer(nextInputBuffer);
                        nextSubtitleInputBuffer = null;
                        return;
                    }
                    nextInputBuffer.clear();
                    int result = readSource(formatHolder, nextInputBuffer, /* readFlags= */ 0);
                    if (result == C.RESULT_BUFFER_READ) {
                        if (nextInputBuffer.isEndOfStream()) {
                            inputStreamEnded = true;
                            waitingForKeyFrame = false;
                        } else {
                            Format format = formatHolder.format != null ? formatHolder.format : streamFormat;
                            if (format == null) {
                                return;
                            }
                            nextInputBuffer.subsampleOffsetUs = format.subsampleOffsetUs;
                            nextInputBuffer.flip();
                            waitingForKeyFrame &= !nextInputBuffer.isKeyFrame();
                        }
                        if (!waitingForKeyFrame) {
                            subtitleDecoder.queueInputBuffer(nextInputBuffer);
                            nextSubtitleInputBuffer = null;
                        }
                    } else if (result == C.RESULT_NOTHING_READ) {
                        return;
                    }
                }
            } catch (SubtitleDecoderException e) {
                handleDecoderError(e);
            }
        }

        private static SubtitleOutputBuffer rewrapOutputBuffer(@NonNull SubtitleOutputBuffer buffer,
                                                               long offsetUs,
                                                               double scaleFactor,
                                                               long streamOffsetUs) {
            SubtitleOutputBuffer raw = buffer instanceof OffsetOutputBuffer
                    ? ((OffsetOutputBuffer) buffer).delegate
                    : buffer;
            if (offsetUs == 0L && Math.abs(scaleFactor - 1.0) < 1e-7) {
                return raw;
            }
            return new OffsetOutputBuffer(raw, offsetUs, scaleFactor, streamOffsetUs);
        }

        private void initSubtitleDecoder() {
            waitingForKeyFrame = true;
            subtitleDecoder = subtitleDecoderFactory.createDecoder(Objects.requireNonNull(streamFormat));
            if (subtitleDecoder instanceof OffsetDecoder) {
                ((OffsetDecoder) subtitleDecoder).setStreamOffsetUs(getStreamOffsetUs());
            }
            subtitleDecoder.setOutputStartTimeUs(getLastResetPositionUs());
        }

        private void releaseSubtitleBuffers() {
            nextSubtitleInputBuffer = null;
            nextSubtitleEventIndex = C.INDEX_UNSET;
            if (subtitle != null) {
                subtitle.release();
                subtitle = null;
            }
            if (nextSubtitle != null) {
                nextSubtitle.release();
                nextSubtitle = null;
            }
        }

        private void releaseSubtitleDecoder() {
            releaseSubtitleBuffers();
            if (subtitleDecoder != null) {
                subtitleDecoder.release();
                subtitleDecoder = null;
            }
            decoderReplacementState = REPLACEMENT_STATE_NONE;
        }

        private void replaceSubtitleDecoder() {
            releaseSubtitleDecoder();
            initSubtitleDecoder();
        }

        private void handleDecoderError(SubtitleDecoderException e) {
            Log.e(TAG, "Subtitle decoding failed. streamFormat=" + streamFormat, e);
            clearOutput();
            replaceSubtitleDecoder();
        }

        private long getNextEventTime() {
            if (nextSubtitleEventIndex == C.INDEX_UNSET || subtitle == null) {
                return Long.MAX_VALUE;
            }
            return nextSubtitleEventIndex >= subtitle.getEventTimeCount()
                    ? Long.MAX_VALUE
                    : subtitle.getEventTime(nextSubtitleEventIndex);
        }

        private long getCurrentEventTimeUs(long positionUs) {
            if (subtitle == null) {
                return positionUs;
            }
            int nextIndex = subtitle.getNextEventTimeIndex(positionUs);
            if (nextIndex == 0 || subtitle.getEventTimeCount() == 0) {
                return subtitle.timeUs;
            }
            return nextIndex == C.INDEX_UNSET
                    ? subtitle.getEventTime(subtitle.getEventTimeCount() - 1)
                    : subtitle.getEventTime(nextIndex - 1);
        }

        private static boolean hasNoEventsAfter(@Nullable Subtitle sub, long positionUs) {
            return sub == null
                    || sub.getEventTimeCount() == 0
                    || sub.getEventTime(sub.getEventTimeCount() - 1) <= positionUs;
        }

        private void updateOutput(@NonNull CueGroup cueGroup) {
            if (outputHandler != null) {
                outputHandler.removeMessages(MSG_UPDATE_OUTPUT);
                outputHandler.obtainMessage(MSG_UPDATE_OUTPUT, cueGroup).sendToTarget();
            } else {
                invokeUpdateOutputInternal(cueGroup);
            }
        }

        private void clearOutput() {
            ImmutableList<Cue> empty = ImmutableList.of();
            updateOutput(new CueGroup(empty, safePresentationTimeUs(lastRendererPositionUs)));
            lastEmittedCues = empty;
        }

        @SuppressWarnings("deprecation")
        private void invokeUpdateOutputInternal(@NonNull CueGroup cueGroup) {
            output.onCues(cueGroup.cues);
            output.onCues(cueGroup);
        }

        private long safePresentationTimeUs(long timeUs) {
            return safePresentationTimeUs(timeUs, getStreamOffsetUs());
        }

        private long safePresentationTimeUs(long timeUs, long streamOffset) {
            if (timeUs == C.TIME_UNSET || timeUs == C.TIME_END_OF_SOURCE) {
                return 0L;
            }
            if (streamOffset == C.TIME_UNSET) {
                return Math.max(0L, timeUs);
            }
            return timeUs - streamOffset;
        }

        private static boolean areCueListsEqual(@Nullable List<Cue> a, @Nullable List<Cue> b) {
            if (a == b) {
                return true;
            }
            if (a == null || b == null || a.size() != b.size()) {
                return false;
            }
            for (int i = 0; i < a.size(); i++) {
                if (!areCuesEqual(a.get(i), b.get(i))) {
                    return false;
                }
            }
            return true;
        }

        private static boolean areCuesEqual(@Nullable Cue a, @Nullable Cue b) {
            if (a == b) {
                return true;
            }
            if (a == null || b == null) {
                return false;
            }
            if (a.equals(b)) {
                return true;
            }
            if (!charSequenceEquals(a.text, b.text)) {
                return false;
            }
            if (a.bitmap != b.bitmap) {
                if (a.bitmap == null || b.bitmap == null || !a.bitmap.sameAs(b.bitmap)) {
                    return false;
                }
            }
            return a.textAlignment == b.textAlignment
                    && a.multiRowAlignment == b.multiRowAlignment
                    && Float.compare(a.line, b.line) == 0
                    && a.lineType == b.lineType
                    && a.lineAnchor == b.lineAnchor
                    && Float.compare(a.position, b.position) == 0
                    && a.positionAnchor == b.positionAnchor
                    && Float.compare(a.size, b.size) == 0
                    && Float.compare(a.bitmapHeight, b.bitmapHeight) == 0
                    && a.windowColorSet == b.windowColorSet
                    && a.windowColor == b.windowColor
                    && a.textSizeType == b.textSizeType
                    && Float.compare(a.textSize, b.textSize) == 0
                    && a.verticalType == b.verticalType
                    && Float.compare(a.shearDegrees, b.shearDegrees) == 0;
        }

        private static boolean charSequenceEquals(@Nullable CharSequence a, @Nullable CharSequence b) {
            if (a == b) {
                return true;
            }
            if (a == null || b == null || a.length() != b.length()) {
                return false;
            }
            if (a instanceof String && b instanceof String) {
                return a.equals(b);
            }
            if (!a.getClass().equals(b.getClass()) || !(a.equals(b))) {
                for (int i = 0; i < a.length(); i++) {
                    if (a.charAt(i) != b.charAt(i)) {
                        return false;
                    }
                }
                return Objects.equals(a.toString(), b.toString())
                        && a.getClass().equals(b.getClass());
            }
            return true;
        }

        private static boolean isCuesWithTiming(@Nullable Format format) {
            return format != null && Objects.equals(format.sampleMimeType, MimeTypes.APPLICATION_MEDIA3_CUES);
        }
    }

    // =========================================================================
    // غلاف مفكّك الترجمة التقليدي (CEA-608/708 وأي مسار تقليدي)
    // =========================================================================

    static final class OffsetDecoderFactory implements SubtitleDecoderFactory {
        private final SubtitleDecoderFactory delegate;
        private final SubtitleOffsetState state;

        OffsetDecoderFactory(@NonNull SubtitleDecoderFactory delegate,
                             @NonNull SubtitleOffsetState state) {
            this.delegate = delegate;
            this.state = state;
        }

        @Override
        public boolean supportsFormat(@NonNull Format format) {
            return delegate.supportsFormat(format);
        }

        @Override
        public SubtitleDecoder createDecoder(@NonNull Format format) {
            return new OffsetDecoder(delegate.createDecoder(format), state);
        }
    }

    static final class OffsetDecoder implements SubtitleDecoder {
        private final SubtitleDecoder delegate;
        private final SubtitleOffsetState state;
        private volatile long streamOffsetUs = 0L;

        OffsetDecoder(@NonNull SubtitleDecoder delegate,
                      @NonNull SubtitleOffsetState state) {
            this.delegate = delegate;
            this.state = state;
        }

        void setStreamOffsetUs(long streamOffsetUs) {
            this.streamOffsetUs = streamOffsetUs == C.TIME_UNSET ? 0L : streamOffsetUs;
        }

        @Override
        public String getName() {
            return delegate.getName();
        }

        @Override
        public void setOutputStartTimeUs(long timeUs) {
            long offset = clampRuntimeOffsetUs(state.getOffsetUs());
            double scale = SubtitleOffsetState.clampScaleFactor(state.getScaleFactor());
            delegate.setOutputStartTimeUs(scaledQueryPositionUs(timeUs, streamOffsetUs, offset, scale));
        }

        @Override
        public void setPositionUs(long positionUs) {
            long offset = clampRuntimeOffsetUs(state.getOffsetUs());
            double scale = SubtitleOffsetState.clampScaleFactor(state.getScaleFactor());
            delegate.setPositionUs(scaledQueryPositionUs(positionUs, streamOffsetUs, offset, scale));
        }

        @Nullable
        @Override
        public SubtitleInputBuffer dequeueInputBuffer() throws SubtitleDecoderException {
            return delegate.dequeueInputBuffer();
        }

        @Override
        public void queueInputBuffer(@NonNull SubtitleInputBuffer inputBuffer) throws SubtitleDecoderException {
            delegate.queueInputBuffer(inputBuffer);
        }

        @Nullable
        @Override
        public SubtitleOutputBuffer dequeueOutputBuffer() throws SubtitleDecoderException {
            SubtitleOutputBuffer output = delegate.dequeueOutputBuffer();
            if (output == null || output.isEndOfStream()) {
                return output;
            }
            long offset = clampRuntimeOffsetUs(state.getOffsetUs());
            double scale = SubtitleOffsetState.clampScaleFactor(state.getScaleFactor());
            if (offset == 0L && Math.abs(scale - 1.0) < 1e-7) {
                return output;
            }
            return new OffsetOutputBuffer(output, offset, scale, streamOffsetUs);
        }

        @Override
        public void flush() {
            delegate.flush();
        }

        @Override
        public void release() {
            delegate.release();
        }
    }

    static final class OffsetOutputBuffer extends SubtitleOutputBuffer {
        final SubtitleOutputBuffer delegate;
        private final long offsetUs;
        private final double scaleFactor;
        private final long streamOffsetUs;

        OffsetOutputBuffer(@NonNull SubtitleOutputBuffer delegate, long offsetUs) {
            this(delegate, offsetUs, SubtitleOffsetState.SCALE_DEFAULT, 0L);
        }

        OffsetOutputBuffer(@NonNull SubtitleOutputBuffer delegate,
                           long offsetUs,
                           double scaleFactor,
                           long streamOffsetUs) {
            this.delegate = delegate;
            this.offsetUs = offsetUs;
            this.scaleFactor = SubtitleOffsetState.clampScaleFactor(scaleFactor);
            this.streamOffsetUs = streamOffsetUs == C.TIME_UNSET ? 0L : streamOffsetUs;
            this.timeUs = unscaledPresentationPositionUs(
                    delegate.timeUs, this.streamOffsetUs, offsetUs, this.scaleFactor);
            this.shouldBeSkipped = delegate.shouldBeSkipped;
            this.skippedOutputBufferCount = delegate.skippedOutputBufferCount;
        }

        @Override
        public int getEventTimeCount() {
            return delegate.getEventTimeCount();
        }

        @Override
        public long getEventTime(int index) {
            return unscaledPresentationPositionUs(
                    delegate.getEventTime(index), streamOffsetUs, offsetUs, scaleFactor);
        }

        @Override
        public int getNextEventTimeIndex(long timeUs) {
            return delegate.getNextEventTimeIndex(
                    scaledQueryPositionUs(timeUs, streamOffsetUs, offsetUs, scaleFactor));
        }

        @Override
        public List<Cue> getCues(long timeUs) {
            return delegate.getCues(
                    scaledQueryPositionUs(timeUs, streamOffsetUs, offsetUs, scaleFactor));
        }

        @Override
        public void release() {
            delegate.release();
        }

        @Override
        public void clear() {
            super.clear();
        }
    }
}
