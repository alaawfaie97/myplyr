package com.myplyr.mobile.e2e.tier1;

import android.content.Context;
import com.myplyr.mobile.e2e.harness.ContractHarness;
import com.myplyr.mobile.e2e.harness.MockContextFactory;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Tier 1 — Feature 6: Aspect Ratio Switcher.
 * Authoritative Source: ORIGINAL_REQUEST.md §R2, PROJECT.md §6 & §Interface Contracts.
 */
public class Tier1Feature06AspectRatioTest {

    private Context context;

    @Before
    public void setUp() {
        context = MockContextFactory.createMockContext();
    }

    @After
    public void tearDown() {
        MockContextFactory.reset();
    }

    @Test
    public void testAspectRatioCycleOrder() {
        ContractHarness.AspectRatioMode mode = ContractHarness.AspectRatioMode.FIT;
        mode = ContractHarness.cycleAspectRatio(mode);
        assertEquals("Fit must transition to Zoom", ContractHarness.AspectRatioMode.ZOOM, mode);

        mode = ContractHarness.cycleAspectRatio(mode);
        assertEquals("Zoom must transition to Stretch", ContractHarness.AspectRatioMode.STRETCH, mode);

        mode = ContractHarness.cycleAspectRatio(mode);
        assertEquals("Stretch must transition to 21:9", ContractHarness.AspectRatioMode.RATIO_21_9, mode);

        mode = ContractHarness.cycleAspectRatio(mode);
        assertEquals("21:9 must transition to 16:9", ContractHarness.AspectRatioMode.RATIO_16_9, mode);

        mode = ContractHarness.cycleAspectRatio(mode);
        assertEquals("16:9 must cycle back to Fit", ContractHarness.AspectRatioMode.FIT, mode);
    }

    @Test
    public void testAspectRatioDimensions21x9On16x9Screen() {
        // Display: 1920 x 1080 (16:9 = 1.777)
        // Target: 21:9 = 2.333
        int screenW = 1920;
        int screenH = 1080;
        double targetRatio = 21.0 / 9.0;
        int[] dims = ContractHarness.calculateDimensionsForRatio(screenW, screenH, targetRatio);

        assertEquals("Width should occupy full screen width", screenW, dims[0]);
        assertTrue("Height should be letterboxed (< 1080)", dims[1] < screenH);
        assertEquals(823, dims[1]); // 1920 / (21/9) = 822.8 -> 823
    }

    @Test
    public void testAspectRatioDimensions16x9OnUltraWideScreen() {
        // Display: 2560 x 1080 (21:9 = 2.37)
        // Target: 16:9 = 1.777
        int screenW = 2560;
        int screenH = 1080;
        double targetRatio = 16.0 / 9.0;
        int[] dims = ContractHarness.calculateDimensionsForRatio(screenW, screenH, targetRatio);

        assertEquals("Height should occupy full screen height", screenH, dims[1]);
        assertTrue("Width should be pillarboxed (< 2560)", dims[0] < screenW);
        assertEquals(1920, dims[0]); // 1080 * (16/9) = 1920
    }

    @Test
    public void testAspectRatioModeLabels() {
        assertEquals("Fit", ContractHarness.AspectRatioMode.FIT.label);
        assertEquals("Zoom", ContractHarness.AspectRatioMode.ZOOM.label);
        assertEquals("Stretch", ContractHarness.AspectRatioMode.STRETCH.label);
        assertEquals("21:9", ContractHarness.AspectRatioMode.RATIO_21_9.label);
        assertEquals("16:9", ContractHarness.AspectRatioMode.RATIO_16_9.label);
    }

    @Test
    public void testPlaybackPrefsStorageOfAspectRatio() {
        android.content.SharedPreferences sp = context.getSharedPreferences("myplyr_playback_prefs", Context.MODE_PRIVATE);
        sp.edit().putInt("aspect_ratio_mode", ContractHarness.AspectRatioMode.RATIO_21_9.id).apply();

        int stored = sp.getInt("aspect_ratio_mode", 0);
        assertEquals("Persisted aspect ratio mode must match", ContractHarness.AspectRatioMode.RATIO_21_9.id, stored);
    }
}
