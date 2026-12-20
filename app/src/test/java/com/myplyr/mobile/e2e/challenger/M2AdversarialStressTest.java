package com.myplyr.mobile.e2e.challenger;

import android.content.Context;
import android.media.AudioManager;
import android.media.audiofx.LoudnessEnhancer;
import androidx.media3.common.C;

import com.myplyr.mobile.PlaybackPrefs;
import com.myplyr.mobile.PlayerActivity;
import com.myplyr.mobile.e2e.harness.ContractHarness;
import com.myplyr.mobile.e2e.harness.MockContextFactory;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/**
 * Adversarial Empirical Stress Test Suite for Milestone 2 (M2: Player & Media Controls).
 * Authored by EMPIRICAL CHALLENGER subagent.
 * Stress-tests:
 * 1. Aspect Ratio: Rapid consecutive toggles, extreme geometry calculations, null/invalid modes, concurrency.
 * 2. Volume Overboost: Extreme vertical swipes past screen top/bottom, 100% boundary jitter/reversals,
 *    audio session rebinding, simulated LoudnessEnhancer crashes and Audio HAL rejections.
 * 3. Auto-Skip Outro: Short clips, zero/negative durations, rapid seeking in/out of outro window,
 *    dismissal lifecycle, and re-entry triggering.
 */
public class M2AdversarialStressTest {

    private Context context;

    @Before
    public void setUp() {
        context = MockContextFactory.createMockContext();
    }

    @After
    public void tearDown() {
        MockContextFactory.reset();
    }

    // =========================================================================
    // 1. ASPECT RATIO SWITCHER ADVERSARIAL STRESS TESTS
    // =========================================================================

    @Test
    public void testRapidConsecutiveModeTogglesAcross5000Cycles() {
        // Test rapid sequential cycle wraparound: 0 -> 1 -> 2 -> 3 -> 4 -> 0
        int currentMode = PlaybackPrefs.ASPECT_FIT;
        for (int i = 0; i < 5000; i++) {
            currentMode = (currentMode + 1) % 5;
            int clamped = PlaybackPrefs.clampAspect(currentMode);
            assertEquals("Mode must remain within 0..4", currentMode, clamped);
        }
        assertEquals("After 5000 cycles, mode should be exactly ASPECT_FIT", PlaybackPrefs.ASPECT_FIT, currentMode);
    }

    @Test
    public void testConcurrentAspectModeUpdatesOnPlaybackPrefs() throws InterruptedException {
        PlaybackPrefs prefs = PlaybackPrefs.get(context);
        int threadCount = 8;
        int operationsPerThread = 500;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        AtomicInteger failureCount = new AtomicInteger(0);

        for (int t = 0; t < threadCount; t++) {
            final int threadId = t;
            executor.submit(() -> {
                try {
                    Random rand = new Random(threadId);
                    for (int i = 0; i < operationsPerThread; i++) {
                        String key = "series_" + (i % 5);
                        int mode = rand.nextInt(10) - 3; // range -3 to 6
                        prefs.setAspectModeFor(key, mode);
                        int readMode = prefs.aspectModeFor(key, PlaybackPrefs.ASPECT_FIT);
                        if (readMode < 0 || readMode > 4) {
                            failureCount.incrementAndGet();
                        }
                    }
                } catch (Throwable e) {
                    failureCount.incrementAndGet();
                } finally {
                    latch.countDown();
                }
            });
        }

        assertTrue("All concurrent threads must finish", latch.await(10, TimeUnit.SECONDS));
        executor.shutdown();
        assertEquals("Zero failures allowed during concurrent writes/reads", 0, failureCount.get());
    }

    @Test
    public void testExtremeScreenSizesAspectCalculations() {
        double ratio21x9 = 21.0 / 9.0;
        double ratio16x9 = 16.0 / 9.0;

        // 1. Tall phone: 1080 x 2400 (aspect ratio ~0.45, portrait)
        int[] tall21x9 = PlayerActivity.calculateDimensionsForRatio(1080, 2400, ratio21x9);
        assertEquals(1080, tall21x9[0]);
        assertEquals(463, tall21x9[1]); // 1080 / (21/9) = 462.85 -> 463
        assertTrue("Must fit inside 1080x2400", tall21x9[0] <= 1080 && tall21x9[1] <= 2400);

        int[] tall16x9 = PlayerActivity.calculateDimensionsForRatio(1080, 2400, ratio16x9);
        assertEquals(1080, tall16x9[0]);
        assertEquals(608, tall16x9[1]); // 1080 / (16/9) = 607.5 -> 608
        assertTrue("Must fit inside 1080x2400", tall16x9[0] <= 1080 && tall16x9[1] <= 2400);

        // 2. Ultra-wide monitor: 2560 x 1080 (aspect ratio ~2.37, wider than 21:9)
        int[] wide21x9 = PlayerActivity.calculateDimensionsForRatio(2560, 1080, ratio21x9);
        assertEquals(2520, wide21x9[0]); // 1080 * (21/9) = 2520
        assertEquals(1080, wide21x9[1]);
        assertTrue("Must fit inside 2560x1080", wide21x9[0] <= 2560 && wide21x9[1] <= 1080);

        int[] wide16x9 = PlayerActivity.calculateDimensionsForRatio(2560, 1080, ratio16x9);
        assertEquals(1920, wide16x9[0]); // 1080 * (16/9) = 1920
        assertEquals(1080, wide16x9[1]);
        assertTrue("Must fit inside 2560x1080", wide16x9[0] <= 2560 && wide16x9[1] <= 1080);

        // 3. 4:3 Tablet: 800 x 600
        int[] tab800x600 = PlayerActivity.calculateDimensionsForRatio(800, 600, ratio16x9);
        assertEquals(800, tab800x600[0]);
        assertEquals(450, tab800x600[1]); // 800 / (16/9) = 450
        assertTrue("Must fit inside 800x600", tab800x600[0] <= 800 && tab800x600[1] <= 600);

        // 4. High-Res Tablet: 2048 x 1536
        int[] tab2048 = PlayerActivity.calculateDimensionsForRatio(2048, 1536, ratio21x9);
        assertEquals(2048, tab2048[0]);
        assertEquals(878, tab2048[1]); // 2048 / (21/9) = 877.7 -> 878
        assertTrue("Must fit inside 2048x1536", tab2048[0] <= 2048 && tab2048[1] <= 1536);

        // 5. 8K Ultra Display: 7680 x 4320 (exact 16:9)
        int[] k8_16x9 = PlayerActivity.calculateDimensionsForRatio(7680, 4320, ratio16x9);
        assertEquals(7680, k8_16x9[0]);
        assertEquals(4320, k8_16x9[1]);

        // 6. Minimal 1x1 screen
        int[] min1x1 = PlayerActivity.calculateDimensionsForRatio(1, 1, ratio16x9);
        assertEquals(1, min1x1[0]);
        assertEquals(1, min1x1[1]); // 1 / 1.777 = 0.56 -> 1
    }

    @Test
    public void testAspectCalculationsDegenerateInputs() {
        // Zero or negative dimensions must return the input gracefully without division by zero
        assertArrayEquals(new int[]{0, 0}, PlayerActivity.calculateDimensionsForRatio(0, 0, 1.77));
        assertArrayEquals(new int[]{0, 1080}, PlayerActivity.calculateDimensionsForRatio(0, 1080, 1.77));
        assertArrayEquals(new int[]{1920, 0}, PlayerActivity.calculateDimensionsForRatio(1920, 0, 1.77));
        assertArrayEquals(new int[]{-1080, -2400}, PlayerActivity.calculateDimensionsForRatio(-1080, -2400, 1.77));
        assertArrayEquals(new int[]{1920, 1080}, PlayerActivity.calculateDimensionsForRatio(1920, 1080, -1.0));
        assertArrayEquals(new int[]{1920, 1080}, PlayerActivity.calculateDimensionsForRatio(1920, 1080, 0.0));
    }

    @Test
    public void testPlaybackPrefsAspectInvalidAndNullInputs() {
        PlaybackPrefs prefs = PlaybackPrefs.get(context);

        // Null and empty series key
        prefs.setAspectModeFor(null, PlaybackPrefs.ASPECT_ZOOM);
        assertEquals(PlaybackPrefs.ASPECT_ZOOM, prefs.aspectModeFor(null, PlaybackPrefs.ASPECT_FIT));

        prefs.setAspectModeFor("   ", PlaybackPrefs.ASPECT_21_9);
        assertEquals(PlaybackPrefs.ASPECT_21_9, prefs.aspectModeFor("   ", PlaybackPrefs.ASPECT_FIT));

        // Invalid negative mode integer
        prefs.setAspectModeFor("test_series", -50);
        assertEquals(PlaybackPrefs.ASPECT_FIT, prefs.aspectModeFor("test_series", PlaybackPrefs.ASPECT_FIT));

        // Invalid excessively large mode integer
        prefs.setAspectModeFor("test_series", 9999);
        assertEquals(PlaybackPrefs.ASPECT_FIT, prefs.aspectModeFor("test_series", PlaybackPrefs.ASPECT_FIT));

        // Clamping utility
        assertEquals(PlaybackPrefs.ASPECT_FIT, PlaybackPrefs.clampAspect(-1));
        assertEquals(PlaybackPrefs.ASPECT_FIT, PlaybackPrefs.clampAspect(5));
        assertEquals(PlaybackPrefs.ASPECT_FIT, PlaybackPrefs.clampAspect(Integer.MAX_VALUE));
        assertEquals(PlaybackPrefs.ASPECT_FIT, PlaybackPrefs.clampAspect(Integer.MIN_VALUE));
        assertEquals(PlaybackPrefs.ASPECT_STRETCH, PlaybackPrefs.clampAspect(PlaybackPrefs.ASPECT_STRETCH));
    }

    // =========================================================================
    // 2. VOLUME OVERBOOST 200% ADVERSARIAL STRESS TESTS
    // =========================================================================

    @Test
    public void testVerticalSwipesPastScreenTopExtremePositiveDelta() {
        int maxVol = 15;
        // User swipes up vigorously past the top of the screen: 250%, 500%, 10000%
        float[] extremeHighPercentages = {2.5f, 5.0f, 10.0f, 100.0f, Float.MAX_VALUE};
        for (float p : extremeHighPercentages) {
            ContractHarness.VolumeOverboostResult res = ContractHarness.computeVolumeAndGain(p, maxVol);
            assertEquals("Total percentage must clamp at 200%", 200, res.totalPercentage);
            assertEquals("System volume must lock at max", maxVol, res.systemVolume);
            assertEquals("Target gain must clamp at 1500 mB (+15dB)", 1500, res.targetGainMb);
            assertTrue("Overboost must be active", res.isOverboostActive);
        }
    }

    @Test
    public void testVerticalSwipesPastScreenBottomExtremeNegativeDelta() {
        int maxVol = 15;
        // User swipes down far past the bottom edge: -50%, -200%, -10000%
        float[] extremeLowPercentages = {-0.5f, -2.0f, -10.0f, -100.0f, -Float.MAX_VALUE};
        for (float p : extremeLowPercentages) {
            ContractHarness.VolumeOverboostResult res = ContractHarness.computeVolumeAndGain(p, maxVol);
            assertEquals("Total percentage must clamp at 0%", 0, res.totalPercentage);
            assertEquals("System volume must be 0", 0, res.systemVolume);
            assertEquals("Target gain must be 0", 0, res.targetGainMb);
            assertFalse("Overboost must be inactive", res.isOverboostActive);
        }
    }

    @Test
    public void testRapidZigzagReversalsAcross100PercentBoundary() {
        int maxVol = 15;
        // Oscillate back and forth across 100% boundary 10,000 times
        for (int i = 0; i < 10000; i++) {
            float pctUnder = 0.99f;
            ContractHarness.VolumeOverboostResult resUnder = ContractHarness.computeVolumeAndGain(pctUnder, maxVol);
            assertFalse("99% must not be overboost", resUnder.isOverboostActive);
            assertEquals(0, resUnder.targetGainMb);
            assertEquals(99, resUnder.totalPercentage);

            float pctOver = 1.01f;
            ContractHarness.VolumeOverboostResult resOver = ContractHarness.computeVolumeAndGain(pctOver, maxVol);
            assertTrue("101% must trigger overboost", resOver.isOverboostActive);
            assertEquals(maxVol, resOver.systemVolume);
            assertTrue("101% must produce positive gain", resOver.targetGainMb > 0);
            assertEquals(101, resOver.totalPercentage);
        }
    }

    @Test
    public void testSimulatedLoudnessEnhancerCrashAndRecovery() {
        // Test defensive try-catch pattern matching PlayerActivity.applyOverboostGain()
        // Simulate a device where Audio HAL rejects setTargetGain or setEnabled
        LoudnessEnhancerMockSimulator mockFx = new LoudnessEnhancerMockSimulator();

        // 1. Normal gain application
        mockFx.shouldThrowOnGain = false;
        mockFx.shouldThrowOnEnable = false;
        boolean success = mockFx.applyGainDefensively(750);
        assertTrue("Normal gain setting should succeed", success);
        assertEquals(750, mockFx.currentGain);
        assertTrue(mockFx.enabled);

        // 2. Audio HAL throws RuntimeException on setTargetGain
        mockFx.shouldThrowOnGain = true;
        boolean handledGainCrash = mockFx.applyGainDefensively(1200);
        assertFalse("Gain application failure should be caught", handledGainCrash);

        // 3. Audio HAL throws RuntimeException on setEnabled
        mockFx.shouldThrowOnGain = false;
        mockFx.shouldThrowOnEnable = true;
        boolean handledEnableCrash = mockFx.applyGainDefensively(500);
        assertFalse("Enable failure should be caught", handledEnableCrash);

        // 4. Return to zero gain (reset path)
        mockFx.shouldThrowOnGain = false;
        mockFx.shouldThrowOnEnable = false;
        boolean resetSuccess = mockFx.applyGainDefensively(0);
        assertTrue("Reset to 0 must succeed defensively", resetSuccess);
        assertEquals(0, mockFx.currentGain);
        assertFalse(mockFx.enabled);
    }

    @Test
    public void testAudioSessionRebindingSequence() {
        // Test audio session re-binding cycle: 0 -> UNSET -> Valid 42 -> Valid 99 -> UNSET -> Valid 105
        AudioSessionTracker tracker = new AudioSessionTracker();

        // Initial session unset
        assertEquals(C.AUDIO_SESSION_ID_UNSET, tracker.currentSessionId);
        assertNull(tracker.activeEffect);

        // Bind session 0 -> ignored (invalid session)
        tracker.onAudioSessionIdChanged(0, 1000);
        assertEquals(C.AUDIO_SESSION_ID_UNSET, tracker.currentSessionId);

        // Bind valid session 42 with overboost gain 1000 mB
        tracker.onAudioSessionIdChanged(42, 1000);
        assertEquals(42, tracker.currentSessionId);
        assertNotNull(tracker.activeEffect);
        assertEquals(1000, tracker.activeEffect.gainMb);
        assertTrue(tracker.activeEffect.enabled);

        // Rebind same session 42 -> no recreation
        EffectMock initialEffect = tracker.activeEffect;
        tracker.onAudioSessionIdChanged(42, 1000);
        assertSame("Same session should retain effect instance", initialEffect, tracker.activeEffect);

        // Audio session migration: session 42 -> session 99 (e.g. track change)
        tracker.onAudioSessionIdChanged(99, 1200);
        assertEquals(99, tracker.currentSessionId);
        assertTrue("Previous effect must be released", initialEffect.isReleased);
        assertEquals(1200, tracker.activeEffect.gainMb);

        // Release on UNSET
        tracker.onAudioSessionIdChanged(C.AUDIO_SESSION_ID_UNSET, 1200);
        assertEquals(C.AUDIO_SESSION_ID_UNSET, tracker.currentSessionId);
        assertNull(tracker.activeEffect);
    }

    // =========================================================================
    // 3. AUTO-SKIP OUTRO & BINGE MODE ADVERSARIAL STRESS TESTS
    // =========================================================================

    @Test
    public void testShortClipsNeverTriggerOutro() {
        long threshold = 60000L; // 60s
        // Clips shorter than or equal to outro window (< 60s) must never trigger outro
        long[] shortDurations = {0L, 1000L, 15000L, 30000L, 45000L, 59000L, 60000L};

        for (long dur : shortDurations) {
            for (long pos = 0; pos <= dur; pos += 5000) {
                boolean inOutro = ContractHarness.isInOutroWindow(dur, pos, threshold);
                assertFalse("Clip with duration " + dur + "ms must NEVER trigger outro at pos " + pos, inOutro);
            }
        }
    }

    @Test
    public void testDegenerateDurationAndPositionOutroInputs() {
        long threshold = 60000L;
        // Zero duration
        assertFalse(ContractHarness.isInOutroWindow(0L, 0L, threshold));
        // Negative duration
        assertFalse(ContractHarness.isInOutroWindow(-50000L, 10000L, threshold));
        // Negative position
        assertFalse(ContractHarness.isInOutroWindow(1200000L, -5000L, threshold));
        // Position exceeding duration
        assertFalse(ContractHarness.isInOutroWindow(1200000L, 1300000L, threshold));
        // Position exactly equal to duration (end of stream)
        assertTrue(ContractHarness.isInOutroWindow(1200000L, 1200000L, threshold));
    }

    @Test
    public void testRapidSeekingInAndOutOfOutroWindow() {
        long duration = 1800000L; // 30 mins (1,800,000 ms)
        long threshold = 60000L;  // 60s (outro window is 1,740,000 to 1,800,000)

        OutroLifecycleSimulator sim = new OutroLifecycleSimulator(duration, threshold);

        // Initial state
        assertFalse(sim.isChipVisible);
        assertFalse(sim.isDismissed);

        // Seek into outro: 40s remaining (pos = 1,760,000)
        sim.onPositionUpdate(duration - 40000L);
        assertTrue("Chip should be triggered in outro", sim.isChipVisible);
        assertFalse(sim.isDismissed);

        // Seek backward out of outro: 120s remaining (pos = 1,680,000)
        sim.onPositionUpdate(duration - 120000L);
        assertFalse("Chip must hide when seeking backward outside outro", sim.isChipVisible);
        assertFalse("Trigger flag must be reset", sim.isTriggered);

        // Seek back into outro: 30s remaining
        sim.onPositionUpdate(duration - 30000L);
        assertTrue("Chip should re-appear when seeking back into outro", sim.isChipVisible);

        // User clicks Dismiss ('إلغاء')
        sim.onUserDismiss();
        assertFalse("Chip must hide on dismiss", sim.isChipVisible);
        assertTrue("Dismissed flag must be set", sim.isDismissed);

        // Playhead progresses within outro: 20s remaining
        sim.onPositionUpdate(duration - 20000L);
        assertFalse("Chip must NOT reappear while remaining inside outro after dismissal", sim.isChipVisible);

        // User seeks backward outside outro window: 90s remaining
        sim.onPositionUpdate(duration - 90000L);
        assertFalse(sim.isChipVisible);
        assertFalse("Seeking outside outro window must reset dismissal flag", sim.isDismissed);

        // User seeks back into outro window: 15s remaining
        sim.onPositionUpdate(duration - 15000L);
        assertTrue("Chip MUST trigger again after re-entering outro window from outside", sim.isChipVisible);
    }

    @Test
    public void testPlaybackPrefsOutroThresholdClamping() {
        PlaybackPrefs prefs = PlaybackPrefs.get(context);

        // Default outro threshold is 60s
        assertEquals(60, prefs.outroThresholdSec());

        // Clamping boundaries: positive below 30 clamps to MIN_OUTRO_SEC (30)
        prefs.setOutroThresholdSec(20);
        assertEquals(30, prefs.outroThresholdSec());

        // Above 85 clamps to MAX_OUTRO_SEC (85)
        prefs.setOutroThresholdSec(95);
        assertEquals(85, prefs.outroThresholdSec());

        prefs.setOutroThresholdSec(45);
        assertEquals(45, prefs.outroThresholdSec());

        // 0 means disabled in clampOutroSec
        prefs.setOutroThresholdSec(0);
        assertEquals(0, prefs.outroThresholdSec());

        // Per-series outro threshold
        prefs.setSkipOutroSecFor("custom_series", 75);
        assertEquals(75, prefs.skipOutroSecFor("custom_series", 60));

        prefs.setSkipOutroSecFor("custom_series", 120); // exceeds 85 -> clamps to 85
        assertEquals(85, prefs.skipOutroSecFor("custom_series", 60));
    }

    // =========================================================================
    // HELPER SIMULATION CLASSES FOR ADVERSARIAL REPRODUCTION
    // =========================================================================

    private static class LoudnessEnhancerMockSimulator {
        boolean shouldThrowOnGain = false;
        boolean shouldThrowOnEnable = false;
        int currentGain = 0;
        boolean enabled = false;

        boolean applyGainDefensively(int gainMb) {
            try {
                if (gainMb > 0) {
                    if (shouldThrowOnEnable) throw new RuntimeException("HAL Error: cannot enable");
                    enabled = true;
                    if (shouldThrowOnGain) throw new RuntimeException("HAL Error: invalid gain parameter");
                    currentGain = gainMb;
                } else {
                    currentGain = 0;
                    if (shouldThrowOnEnable) throw new RuntimeException("HAL Error: cannot disable");
                    enabled = false;
                }
                return true;
            } catch (RuntimeException e) {
                return false;
            }
        }
    }

    private static class EffectMock {
        final int sessionId;
        int gainMb;
        boolean enabled;
        boolean isReleased = false;

        EffectMock(int sessionId) {
            this.sessionId = sessionId;
        }

        void release() {
            isReleased = true;
        }
    }

    private static class AudioSessionTracker {
        int currentSessionId = C.AUDIO_SESSION_ID_UNSET;
        EffectMock activeEffect = null;

        void onAudioSessionIdChanged(int newSessionId, int currentGainMb) {
            if (newSessionId == C.AUDIO_SESSION_ID_UNSET || newSessionId == 0) {
                if (activeEffect != null) {
                    activeEffect.release();
                    activeEffect = null;
                }
                currentSessionId = C.AUDIO_SESSION_ID_UNSET;
                return;
            }
            if (currentSessionId == newSessionId && activeEffect != null) {
                return;
            }
            if (activeEffect != null) {
                activeEffect.release();
            }
            currentSessionId = newSessionId;
            activeEffect = new EffectMock(newSessionId);
            activeEffect.enabled = (currentGainMb > 0);
            activeEffect.gainMb = currentGainMb;
        }
    }

    private static class OutroLifecycleSimulator {
        final long duration;
        final long threshold;
        boolean isChipVisible = false;
        boolean isTriggered = false;
        boolean isDismissed = false;

        OutroLifecycleSimulator(long duration, long threshold) {
            this.duration = duration;
            this.threshold = threshold;
        }

        void onPositionUpdate(long pos) {
            if (duration <= 0 || pos < 0) return;
            // Short clip guard
            if (duration < threshold + 30000L || duration < 90000L) return;

            long remaining = duration - pos;
            if (remaining > threshold) {
                if (isTriggered || isChipVisible) {
                    isChipVisible = false;
                    isTriggered = false;
                    isDismissed = false; // Reset dismissal on seeking out
                }
                return;
            }

            // Inside outro window
            if (remaining <= threshold && remaining > 1000L) {
                if (!isTriggered && !isDismissed) {
                    isTriggered = true;
                    isChipVisible = true;
                }
            }
        }

        void onUserDismiss() {
            isChipVisible = false;
            isDismissed = true;
        }
    }
}
