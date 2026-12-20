package com.myplyr.mobile;

import android.widget.TextView;

import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Unit tests for UiPolish fallback and null-safety behavior.
 */
public class UiPolishTest {

    @Test
    public void pickVibrantColorAndExtractAmbientAccentReturnFallbackOnEmptyOrNull() {
        int fallback = 0xFF1E88E5;
        assertEquals(fallback, UiPolish.pickVibrantColor(null, fallback));
        assertEquals(fallback, UiPolish.pickVibrantColor(new int[0], fallback));
        assertEquals(fallback, UiPolish.extractAmbientAccent(null, fallback));
    }

    @Test
    public void uiPolishHelpersHandleNullInputsSafely() {
        UiPolish.attachSpringTouch(null);
        UiPolish.animateVisibility(null, true, 16);
        UiPolish.animateVisibility(null, false, 16);
        UiPolish.applyFrostedSurface(null, 12f);
        UiPolish.applyAmbientGlow(null, 0xFF1E88E5);
        UiPolish.enableTabularNums((TextView[]) null);
        UiPolish.enableTabularNums((TextView) null);
        UiPolish.startSmooth(null, null);
        UiPolish.finishSmooth(null);
        UiPolish.fadeInImage(null);
        assertEquals(0xFFABCDEF, UiPolish.resolveThemeColor(null, 0, 0xFFABCDEF));
    }
}
