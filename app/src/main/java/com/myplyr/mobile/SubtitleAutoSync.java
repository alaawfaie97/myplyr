package com.myplyr.mobile;

import androidx.annotation.NonNull;

/**
 * محرك المزامنة التلقائية المستمرة للترجمة مع صوت الممثلين.
 * يعمل على ساعة الميديا (mediaPosUs) المستقلة تماماً عن سرعة التشغيل (1× أو ×2 أو ×3)،
 * ويطلب تأكيدين متتاليين قبل أي تصحيح لتفادي القفزات العشوائية، كما يميز بين
 * القفزات المفاجئة (مقدمة/فواصل إعلانية) والانحراف التدريجي (اختلاف 23.976 ↔ 25 fps).
 */
public final class SubtitleAutoSync {
    public static final long CHECK_INTERVAL_MEDIA_US = 12_000_000L;
    public static final long MIN_START_MEDIA_US = 25_000_000L;
    public static final long VOICE_SEARCH_LAG_MS = 12_000L;
    public static final float MIN_CONFIDENCE = 0.50f;
    public static final int MIN_PAIRS = 4;
    public static final long IN_SYNC_MS = 150L;
    public static final long MIN_CORRECTION_MS = 280L;
    public static final long MAX_AUTO_JUMP_MS = 12_000L;
    public static final long GRADUAL_MAX_DELTA_MS = 1_500L;
    public static final long MIN_SCALE_SPAN_US = 120_000_000L;
    public static final long STALE_ANCHOR_SPAN_US = 900_000_000L;
    public static final long USER_SUSPEND_MEDIA_US = 180_000_000L;

    public static final int ACTION_NONE = 0;
    public static final int ACTION_OFFSET = 1;
    public static final int ACTION_SCALE_AND_OFFSET = 2;

    static final double[] AUTO_SCALE_CANDIDATES = new double[]{
            SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT,
            SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_23976_TO_25,
            SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_25_TO_23976,
            SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_24_TO_25,
            SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_25_TO_24
    };

    public static final class Decision {
        public static final Decision NONE = new Decision(ACTION_NONE, 0L, 1.0, 0L);

        public final int action;
        public final long engineOffsetMs;
        public final double scaleFactor;
        public final long deltaMs;

        public Decision(int action, long engineOffsetMs, double scaleFactor, long deltaMs) {
            this.action = action;
            this.engineOffsetMs = engineOffsetMs;
            this.scaleFactor = scaleFactor;
            this.deltaMs = deltaMs;
        }
    }

    private long lastCheckMediaUs = Long.MIN_VALUE;
    private int pendingSign = 0;
    private long suspendUntilMediaUs = Long.MIN_VALUE;
    private boolean hasAnchor = false;
    private long anchorMediaUs = 0L;
    private long anchorQueryUs = 0L;
    private int lastCorrectionSign = 0;
    private int sameSignCorrections = 0;
    private int appliedCount = 0;

    /** إعادة ضبط حالة الجلسة عند فتح حلقة جديدة أو تبديل مسار الترجمة. */
    public synchronized void reset() {
        lastCheckMediaUs = Long.MIN_VALUE;
        pendingSign = 0;
        suspendUntilMediaUs = Long.MIN_VALUE;
        hasAnchor = false;
        anchorMediaUs = 0L;
        anchorQueryUs = 0L;
        lastCorrectionSign = 0;
        sameSignCorrections = 0;
        appliedCount = 0;
    }

    /** إعادة ضبط مؤقت الفحص وتأكيد الإشارة عند التقديم/الترجيع مع الحفاظ على المرساة الزمنية. */
    public synchronized void onSeek(long mediaPosUs) {
        lastCheckMediaUs = mediaPosUs;
        pendingSign = 0;
    }

    /** إيقاف التدخل التلقائي مؤقتاً عندما يعدّل المستخدم التوقيت يدوياً. */
    public synchronized void suspendByUser(long mediaPosUs) {
        suspendUntilMediaUs = mediaPosUs + USER_SUSPEND_MEDIA_US;
        pendingSign = 0;
        hasAnchor = false;
        sameSignCorrections = 0;
        lastCorrectionSign = 0;
        lastCheckMediaUs = mediaPosUs;
    }

    /** التحقق من وجود تعليق مؤقت بعد تعديل يدوي من المستخدم. */
    public synchronized boolean isSuspended(long mediaPosUs) {
        return mediaPosUs < suspendUntilMediaUs;
    }

    /** عدد التصحيحات التلقائية المطبّقة في الجلسة الحالية. */
    public synchronized int getAppliedCount() {
        return appliedCount;
    }

    /** تحديد ما إذا حان موعد فحص المزامنة الصوتية عند موضع الميديا الحالي. */
    public synchronized boolean shouldCheck(long mediaPosUs) {
        if (mediaPosUs < MIN_START_MEDIA_US || isSuspended(mediaPosUs)) {
            return false;
        }
        if (lastCheckMediaUs == Long.MIN_VALUE
                || mediaPosUs < lastCheckMediaUs
                || mediaPosUs - lastCheckMediaUs >= CHECK_INTERVAL_MEDIA_US) {
            lastCheckMediaUs = mediaPosUs;
            return true;
        }
        return false;
    }

    /**
     * تقييم نتيجة مطابقة الصوت الحالية وإصدار قرار بتعديل الإزاحة أو تصحيح سرعة الإطارات.
     */
    @NonNull
    public synchronized Decision evaluate(long mediaPosUs,
                                           boolean found,
                                           long recommendedOffsetMs,
                                           int matchedPairs,
                                           float confidence,
                                           long currentOffsetMs,
                                           double currentScale) {
        if (!found || matchedPairs < MIN_PAIRS || confidence < MIN_CONFIDENCE) {
            pendingSign = 0;
            return Decision.NONE;
        }

        double scale = SubtitleOffsetRenderersFactory.SubtitleOffsetState.clampScaleFactor(currentScale);
        long deltaMs = recommendedOffsetMs - currentOffsetMs;
        long correctedQueryUs = Math.round((double) mediaPosUs * scale) - recommendedOffsetMs * 1000L;
        long absDelta = Math.abs(deltaMs);

        if (absDelta <= IN_SYNC_MS) {
            pendingSign = 0;
            if (!hasAnchor) {
                hasAnchor = true;
                anchorMediaUs = mediaPosUs;
                anchorQueryUs = correctedQueryUs;
            }
            return Decision.NONE;
        }

        if (absDelta < MIN_CORRECTION_MS || absDelta > MAX_AUTO_JUMP_MS) {
            pendingSign = 0;
            return Decision.NONE;
        }

        int sign = deltaMs > 0L ? 1 : -1;
        if (pendingSign != sign) {
            // ننتظر تأكيداً ثانياً متتالياً في نفس الاتجاه لتجنب التأثر بجملة عابرة
            pendingSign = sign;
            return Decision.NONE;
        }
        pendingSign = 0;

        if (hasAnchor) {
            long absSpan = Math.abs(mediaPosUs - anchorMediaUs);
            if (absSpan >= MIN_SCALE_SPAN_US
                    && sameSignCorrections >= 2
                    && sign == lastCorrectionSign
                    && absDelta <= GRADUAL_MAX_DELTA_MS) {
                double raw = (double) (correctedQueryUs - anchorQueryUs) / (double) (mediaPosUs - anchorMediaUs);
                double tol = Math.min(0.004, 250_000.0 / (double) absSpan);
                double best = Double.NaN;
                double bestDiff = Double.MAX_VALUE;
                for (double cand : AUTO_SCALE_CANDIDATES) {
                    double diff = Math.abs(raw - cand);
                    if (diff <= tol && diff < bestDiff) {
                        bestDiff = diff;
                        best = cand;
                    }
                }
                if (!Double.isNaN(best) && Math.abs(best - scale) >= 0.0004) {
                    long maxOffUs = SubtitleOffsetRenderersFactory.SubtitleOffsetState.MAX_EXTENDED_OFFSET_MS * 1000L;
                    long newOffsetUs = Math.round((double) mediaPosUs * best) - correctedQueryUs;
                    long clampedUs = Math.max(-maxOffUs, Math.min(maxOffUs, newOffsetUs));
                    long newOffsetMs = clampedUs / 1000L;
                    sameSignCorrections = 0;
                    lastCorrectionSign = 0;
                    appliedCount++;
                    return new Decision(ACTION_SCALE_AND_OFFSET, newOffsetMs, best, deltaMs);
                }
                if (absSpan >= STALE_ANCHOR_SPAN_US) {
                    anchorMediaUs = mediaPosUs;
                    anchorQueryUs = correctedQueryUs;
                    sameSignCorrections = 0;
                }
            }
        }

        if (!hasAnchor || absDelta > GRADUAL_MAX_DELTA_MS) {
            hasAnchor = true;
            anchorMediaUs = mediaPosUs;
            anchorQueryUs = correctedQueryUs;
            sameSignCorrections = 1;
            lastCorrectionSign = sign;
        } else if (sign == lastCorrectionSign) {
            sameSignCorrections++;
        } else {
            sameSignCorrections = 1;
            lastCorrectionSign = sign;
        }

        appliedCount++;
        return new Decision(ACTION_OFFSET, recommendedOffsetMs, scale, deltaMs);
    }
}
