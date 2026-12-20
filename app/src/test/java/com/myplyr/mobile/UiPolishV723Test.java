package com.myplyr.mobile;

import android.graphics.drawable.Drawable;
import android.view.HapticFeedbackConstants;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import com.google.android.material.floatingactionbutton.FloatingActionButton;

import org.junit.Test;
import org.mockito.Mockito;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/**
 * Pure-JVM unit tests for v7.23 UiPolish utilities:
 * WCAG contrast luminance helper, null/mock safety for haptics, insets, and tab animations.
 */
public class UiPolishV723Test {

    @Test
    public void relativeLuminanceMatchesW3cEndpointsAndChannelWeights() {
        assertEquals(0.0, UiPolish.relativeLuminance(0xFF000000), 1e-6);
        assertEquals(1.0, UiPolish.relativeLuminance(0xFFFFFFFF), 1e-6);

        double lumG = UiPolish.relativeLuminance(0xFF00FF00);
        double lumR = UiPolish.relativeLuminance(0xFFFF0000);
        double lumB = UiPolish.relativeLuminance(0xFF0000FF);
        assertTrue(lumG > lumR);
        assertTrue(lumR > lumB);

        // Alpha channel does not affect relative luminance
        assertEquals(
                UiPolish.relativeLuminance(0xFF4ADE80),
                UiPolish.relativeLuminance(0x404ADE80),
                1e-9);
    }

    @Test
    public void contrastTextColorHandlesDarkAndBrightThemePrimaries() {
        // Dark backgrounds and saturated cinema primaries keep crisp white foreground
        assertEquals(UiPolish.TEXT_ON_DARK, UiPolish.contrastTextColor(0xFF000000));
        assertEquals(UiPolish.TEXT_ON_DARK, UiPolish.contrastTextColor(0xFF070A10));
        assertEquals(UiPolish.TEXT_ON_DARK, UiPolish.contrastTextColor(0xFF0284C7)); // Ocean
        assertEquals(UiPolish.TEXT_ON_DARK, UiPolish.contrastTextColor(0xFFA855F7)); // Cyberpunk
        assertEquals(UiPolish.TEXT_ON_DARK, UiPolish.contrastTextColor(0xFF8B7CF6)); // Midnight
        assertEquals(UiPolish.TEXT_ON_DARK, UiPolish.contrastTextColor(0xFFFF6D2E)); // Default / Sunset

        // Bright Forest & Material You dynamic pastel primaries switch to dark obsidian foreground
        assertEquals(UiPolish.TEXT_ON_LIGHT, UiPolish.contrastTextColor(0xFFFFFFFF));
        assertEquals(UiPolish.TEXT_ON_LIGHT, UiPolish.contrastTextColor(0xFF4ADE80)); // Forest
        assertEquals(UiPolish.TEXT_ON_LIGHT, UiPolish.contrastTextColor(0xFFA3E635)); // Dynamic Lime
        assertEquals(UiPolish.TEXT_ON_LIGHT, UiPolish.contrastTextColor(0xFF38BDF8)); // Bright Sky
        assertEquals(UiPolish.TEXT_ON_LIGHT, UiPolish.contrastTextColor(0xFFD0BCFF)); // Dynamic Lilac
        assertEquals(UiPolish.TEXT_ON_LIGHT, UiPolish.contrastTextColor(0xFFFFE066)); // Bright Gold
    }

    @Test
    public void performLightHapticTriesClockTickAndFallsBackToVirtualKey() {
        UiPolish.performLightHaptic(null);

        View clockSupported = Mockito.mock(View.class);
        when(clockSupported.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)).thenReturn(true);
        UiPolish.performLightHaptic(clockSupported);
        verify(clockSupported).performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        verify(clockSupported, never()).performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);

        View fallbackView = Mockito.mock(View.class);
        when(fallbackView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)).thenReturn(false);
        UiPolish.performLightHaptic(fallbackView);
        verify(fallbackView).performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        verify(fallbackView).performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    @Test
    public void insetsAndTabAnimationsHandleNullAndMockViewsSafely() {
        UiPolish.applyBottomSystemBarInset(null, 24);
        UiPolish.applyBottomSystemBarInset(null, -12);
        UiPolish.applyTopSystemBarInset(null, 16);
        UiPolish.applyTopSystemBarInset(null, -8);

        View mockDock = Mockito.mock(View.class);
        FloatingActionButton mockFab = Mockito.mock(FloatingActionButton.class);
        UiPolish.applyBottomSystemBarInset(mockDock, 16);
        UiPolish.applyBottomSystemBarInset(mockFab, 80);
        UiPolish.applyTopSystemBarInset(mockDock, 0);

        UiPolish.animateActiveTab(null);
        UiPolish.animateActiveTab(null, (View[]) null);
        UiPolish.animateActiveTab(null, null, null);

        View activeTab = Mockito.mock(View.class);
        View inactiveTab = Mockito.mock(View.class);
        // Passing active inside inactive too must keep active emphasized (alpha=1.0f)
        UiPolish.animateActiveTab(activeTab, activeTab, inactiveTab, null);
        verify(activeTab).setAlpha(1.0f);
        verify(activeTab).setScaleX(1.0f);
        verify(activeTab).setScaleY(1.0f);
        verify(activeTab, never()).setAlpha(0.72f);

        verify(inactiveTab).setAlpha(0.72f);
        verify(inactiveTab).setScaleX(0.96f);
        verify(inactiveTab).setScaleY(0.96f);
    }

    @Test
    public void tintToolbarMenuIconsAndItemIconHandleNullsAndMocksSafely() {
        UiPolish.tintToolbarMenuIcons(null, null);
        UiPolish.tintMenuItemIcon(null, null);
        UiPolish.tintMenuItemIcon(null, null, 0xFF0F172A);

        Menu mockMenu = Mockito.mock(Menu.class);
        MenuItem emptyItem = Mockito.mock(MenuItem.class);
        MenuItem drawableItem = Mockito.mock(MenuItem.class);
        Drawable mockDrawable = Mockito.mock(Drawable.class);

        when(mockMenu.size()).thenReturn(2);
        when(mockMenu.getItem(0)).thenReturn(emptyItem);
        when(mockMenu.getItem(1)).thenReturn(drawableItem);
        when(emptyItem.getIcon()).thenReturn(null);
        when(drawableItem.getIcon()).thenReturn(mockDrawable);

        UiPolish.tintToolbarMenuIcons(null, mockMenu);

        verify(mockMenu).getItem(0);
        verify(mockMenu).getItem(1);
        verify(emptyItem).getIcon();
        verify(drawableItem).getIcon();
    }

    @Test
    public void focusRingGlassPanelAndPulseLoadingHandleNullAndMocksSafely() {
        UiPolish.attachFocusRing(null, 0xFFFF6D2E);
        UiPolish.attachFocusRing(null, 0xFFFF6D2E, 16f);
        UiPolish.applyThemedGlassPanel(null, null, 20f);
        UiPolish.startPulseLoading(null);
        UiPolish.stopPulseLoading(null);

        View mockView = Mockito.mock(View.class);
        UiPolish.attachFocusRing(mockView, 0xFFFF6D2E, 18f);
        UiPolish.applyThemedGlassPanel(mockView, null, 20f);
        UiPolish.startPulseLoading(mockView);
        UiPolish.stopPulseLoading(mockView);
    }
}
