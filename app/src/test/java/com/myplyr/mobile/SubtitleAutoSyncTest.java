package com.myplyr.mobile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SubtitleAutoSyncTest {

    @Test
    public void constantLateSubtitleRequiresTwoConfirmationsThenAppliesOffset() {
        SubtitleAutoSync autoSync = new SubtitleAutoSync();

        SubtitleAutoSync.Decision first = autoSync.evaluate(
                30_000_000L, true, -2000L, 6, 0.8f, 0L, 1.0);
        assertEquals(SubtitleAutoSync.ACTION_NONE, first.action);

        SubtitleAutoSync.Decision second = autoSync.evaluate(
                42_000_000L, true, -2000L, 6, 0.8f, 0L, 1.0);
        assertEquals(SubtitleAutoSync.ACTION_OFFSET, second.action);
        assertEquals(-2000L, second.engineOffsetMs);
        assertEquals(-2000L, second.deltaMs);
        assertEquals(1, autoSync.getAppliedCount());
    }

    @Test
    public void alternatingSignsNeverTriggerCorrection() {
        SubtitleAutoSync autoSync = new SubtitleAutoSync();
        long[] recs = new long[]{600L, -600L, 600L, -600L, 600L, -600L};
        for (int i = 0; i < recs.length; i++) {
            SubtitleAutoSync.Decision d = autoSync.evaluate(
                    (30L + i * 12L) * 1_000_000L, true, recs[i], 6, 0.8f, 0L, 1.0);
            assertEquals(SubtitleAutoSync.ACTION_NONE, d.action);
        }
        assertEquals(0, autoSync.getAppliedCount());
    }

    @Test
    public void lowConfidenceOrFewPairsResetPendingConfirmation() {
        SubtitleAutoSync autoSync = new SubtitleAutoSync();

        // أولاً: ثقة منخفضة أو أزواج قليلة بمفردها لا تصدر قراراً
        assertEquals(SubtitleAutoSync.ACTION_NONE,
                autoSync.evaluate(30_000_000L, true, 1200L, 6, 0.3f, 0L, 1.0).action);
        assertEquals(SubtitleAutoSync.ACTION_NONE,
                autoSync.evaluate(42_000_000L, true, 1200L, 2, 0.8f, 0L, 1.0).action);

        // ثانياً: مكالمة صالحة ثم ثقة منخفضة ثم صالحة -> تُلغى الإشارة المعلقة على الثالثة
        assertEquals(SubtitleAutoSync.ACTION_NONE,
                autoSync.evaluate(54_000_000L, true, 1200L, 6, 0.8f, 0L, 1.0).action);
        assertEquals(SubtitleAutoSync.ACTION_NONE,
                autoSync.evaluate(66_000_000L, true, 1200L, 6, 0.3f, 0L, 1.0).action);
        assertEquals(SubtitleAutoSync.ACTION_NONE,
                autoSync.evaluate(78_000_000L, true, 1200L, 6, 0.8f, 0L, 1.0).action);

        // ثالثاً: بعد انخفاض الأزواج عن الحد الأدنى تُلغى أيضاً الإشارة المعلقة
        assertEquals(SubtitleAutoSync.ACTION_NONE,
                autoSync.evaluate(90_000_000L, true, 1200L, 2, 0.8f, 0L, 1.0).action);
        assertEquals(SubtitleAutoSync.ACTION_NONE,
                autoSync.evaluate(102_000_000L, true, 1200L, 6, 0.8f, 0L, 1.0).action);
        assertEquals(0, autoSync.getAppliedCount());
    }

    @Test
    public void deltaOutOfRangeIsIgnored() {
        SubtitleAutoSync autoSync = new SubtitleAutoSync();

        // أكبر من الحد الأقصى (12000ms)
        assertEquals(SubtitleAutoSync.ACTION_NONE,
                autoSync.evaluate(30_000_000L, true, 12_500L, 6, 0.9f, 0L, 1.0).action);
        assertEquals(SubtitleAutoSync.ACTION_NONE,
                autoSync.evaluate(42_000_000L, true, 12_500L, 6, 0.9f, 0L, 1.0).action);

        // ضمن المنطقة الميتة بين 150ms و 280ms
        assertEquals(SubtitleAutoSync.ACTION_NONE,
                autoSync.evaluate(54_000_000L, true, 220L, 6, 0.9f, 0L, 1.0).action);
        assertEquals(SubtitleAutoSync.ACTION_NONE,
                autoSync.evaluate(66_000_000L, true, 220L, 6, 0.9f, 0L, 1.0).action);
        assertEquals(SubtitleAutoSync.ACTION_NONE,
                autoSync.evaluate(78_000_000L, true, -200L, 6, 0.9f, 0L, 1.0).action);
        assertEquals(SubtitleAutoSync.ACTION_NONE,
                autoSync.evaluate(90_000_000L, true, -200L, 6, 0.9f, 0L, 1.0).action);
        assertEquals(0, autoSync.getAppliedCount());
    }

    @Test
    public void shouldCheckRespectsStartDelayIntervalSeekAndUserSuspend() {
        SubtitleAutoSync autoSync = new SubtitleAutoSync();

        assertFalse(autoSync.shouldCheck(0L));
        assertFalse(autoSync.shouldCheck(24_999_999L));

        assertTrue(autoSync.shouldCheck(25_000_000L));
        assertFalse(autoSync.shouldCheck(30_000_000L));
        assertTrue(autoSync.shouldCheck(37_000_000L));

        autoSync.onSeek(100_000_000L);
        assertFalse(autoSync.shouldCheck(105_000_000L));
        assertTrue(autoSync.shouldCheck(112_000_000L));

        autoSync.suspendByUser(200_000_000L);
        assertTrue(autoSync.isSuspended(200_000_000L));
        assertTrue(autoSync.isSuspended(379_999_999L));
        assertFalse(autoSync.shouldCheck(250_000_000L));
        assertFalse(autoSync.shouldCheck(379_999_999L));
        assertFalse(autoSync.isSuspended(380_000_000L));
        assertTrue(autoSync.shouldCheck(392_000_000L));
    }

    @Test
    public void realistic25To23976DriftLocksExactScaleOnce() {
        SubtitleAutoSync autoSync = new SubtitleAutoSync();
        double truthScale = SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_25_TO_23976;
        long oTrueUs = Math.round(30_000_000.0 * truthScale) - 30_000_000L;

        double curScale = 1.0;
        long curOffMs = 0L;
        int scaleActions = 0;

        for (long m = 30_000_000L; m <= 600_000_000L; m += 12_000_000L) {
            long q = Math.round((double) m * truthScale) - oTrueUs;
            long rec = Math.round(((double) m * curScale - (double) q) / 1000.0);
            SubtitleAutoSync.Decision d = autoSync.evaluate(m, true, rec, 8, 0.8f, curOffMs, curScale);
            if (d.action == SubtitleAutoSync.ACTION_OFFSET) {
                curOffMs = d.engineOffsetMs;
            } else if (d.action == SubtitleAutoSync.ACTION_SCALE_AND_OFFSET) {
                curScale = d.scaleFactor;
                curOffMs = d.engineOffsetMs;
                scaleActions++;
            }
        }

        assertEquals(truthScale, curScale, 1e-9);
        assertTrue("Final offset should match truth within 20ms, actual=" + curOffMs + "ms, truth=" + (oTrueUs / 1000.0) + "ms",
                Math.abs(curOffMs * 1000L - oTrueUs) <= 20_000L);
        assertEquals(1, scaleActions);
    }

    @Test
    public void adBreakJumpCorrectsOffsetWithoutChangingScale() {
        SubtitleAutoSync autoSync = new SubtitleAutoSync();
        double curScale = 1.0;
        long curOffMs = 0L;
        int scaleActions = 0;

        for (long m = 30_000_000L; m <= 500_000_000L; m += 12_000_000L) {
            long q = m <= 200_000_000L ? m : (m - 5_000_000L);
            long rec = Math.round(((double) m * curScale - (double) q) / 1000.0);
            SubtitleAutoSync.Decision d = autoSync.evaluate(m, true, rec, 8, 0.8f, curOffMs, curScale);
            if (d.action == SubtitleAutoSync.ACTION_OFFSET) {
                curOffMs = d.engineOffsetMs;
            } else if (d.action == SubtitleAutoSync.ACTION_SCALE_AND_OFFSET) {
                curScale = d.scaleFactor;
                curOffMs = d.engineOffsetMs;
                scaleActions++;
            }
        }

        assertEquals(1.0, curScale, 1e-9);
        assertTrue("Final offset should be within ±20ms of +5000ms, actual=" + curOffMs,
                Math.abs(curOffMs - 5000L) <= 20L);
        assertEquals(0, scaleActions);
    }

    @Test
    public void diagnoseLateSubtitleProvidesPlainArabicDirectionHint() {
        SubtitleSyncEngine.SpeechAlignmentResult voiceCheck =
                new SubtitleSyncEngine.SpeechAlignmentResult(true, -1200L, -1200L, 6, 0.8f, "msg");
        SubtitleSyncEngine.SyncDiagnosis diag = SubtitleSyncEngine.diagnose(
                true, 100, 0, 1.0f, 60_000L, 0L, 1.0, voiceCheck);
        assertTrue(diag.detailText.contains("−"));
        assertTrue(diag.detailText.contains("بعد الكلام"));
    }
}
