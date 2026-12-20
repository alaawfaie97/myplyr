package com.myplyr.mobile;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewPropertyAnimator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.MenuItemCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.interpolator.view.animation.FastOutSlowInInterpolator;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import com.google.android.material.floatingactionbutton.FloatingActionButton;

/**
 * Shared UI polish helpers for MyPlyr's cinema design system.
 * All methods are null-safe and crash-safe across API 24-35.
 */
public final class UiPolish {

    public static final int TEXT_ON_DARK = 0xFFFFFFFF;
    public static final int TEXT_ON_LIGHT = 0xFF070A10;

    private static final double BRIGHT_BG_LUMINANCE_THRESHOLD = 0.38;
    private static final float SPRING_PRESSED_SCALE = 0.97f;
    private static final long SPRING_DOWN_MS = 90L;
    private static final long SPRING_UP_MS = 180L;
    private static final long VISIBILITY_IN_MS = 220L;
    private static final long VISIBILITY_OUT_MS = 180L;
    private static final long TAB_SWITCH_MS = 180L;
    private static final long IMAGE_FADE_MS = 200L;

    private static final Interpolator DECELERATE = new DecelerateInterpolator(1.6f);
    private static final Interpolator OVERSHOOT = new OvershootInterpolator(1.4f);
    private static final Interpolator FAST_OUT_SLOW_IN = new FastOutSlowInInterpolator();
    private static final Map<View, ObjectAnimator> ACTIVE_PULSE_ANIMATORS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static final View.OnTouchListener SPRING_TOUCH_LISTENER = new View.OnTouchListener() {
        @Override
        @SuppressLint("ClickableViewAccessibility")
        public boolean onTouch(View v, MotionEvent event) {
            if (v == null || event == null || !v.isEnabled()) {
                return false;
            }
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.animate().cancel();
                v.animate()
                        .scaleX(SPRING_PRESSED_SCALE)
                        .scaleY(SPRING_PRESSED_SCALE)
                        .setDuration(SPRING_DOWN_MS)
                        .setInterpolator(DECELERATE)
                        .start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.animate().cancel();
                v.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .setDuration(SPRING_UP_MS)
                        .setInterpolator(OVERSHOOT)
                        .start();
            }
            // Never swallow touch events so click, long-click, and ripple listeners stay intact.
            return false;
        }
    };

    private UiPolish() {
    }

    /**
     * Attaches subtle spring press/release scale feedback without swallowing clicks or ripples.
     */
    @SuppressLint("ClickableViewAccessibility")
    public static void attachSpringTouch(@Nullable View v) {
        if (v == null) {
            return;
        }
        v.setOnTouchListener(SPRING_TOUCH_LISTENER);
    }

    /**
     * Smoothly animates view visibility with alpha and vertical slide translation.
     */
    public static void animateVisibility(@Nullable View v, boolean show, int slideOffsetPx) {
        if (v == null) {
            return;
        }
        v.animate().cancel();
        if (show) {
            if (v.getVisibility() == View.VISIBLE
                    && v.getAlpha() >= 0.99f
                    && Math.abs(v.getTranslationY()) < 0.5f) {
                return;
            }
            if (v.getVisibility() != View.VISIBLE) {
                v.setAlpha(0f);
                v.setTranslationY(slideOffsetPx);
                v.setVisibility(View.VISIBLE);
            }
            v.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(VISIBILITY_IN_MS)
                    .setInterpolator(FAST_OUT_SLOW_IN)
                    .withEndAction(null)
                    .start();
        } else {
            if (v.getVisibility() == View.GONE) {
                return;
            }
            v.animate()
                    .alpha(0f)
                    .translationY(slideOffsetPx)
                    .setDuration(VISIBILITY_OUT_MS)
                    .setInterpolator(FAST_OUT_SLOW_IN)
                    .withEndAction(() -> {
                        v.setVisibility(View.GONE);
                        v.setAlpha(1f);
                        v.setTranslationY(0f);
                    })
                    .start();
        }
    }

    /**
     * Applies outline clipping and optional API 31+ RenderEffect blur on leaf backdrop views.
     * Container views with children keep crisp child rendering via outline clipping only.
     */
    public static void applyFrostedSurface(@Nullable View v, float blurRadius) {
        if (v == null) {
            return;
        }
        try {
            v.setClipToOutline(true);
        } catch (Throwable ignored) {
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                boolean isLeafOrEmpty = !(v instanceof ViewGroup)
                        || ((ViewGroup) v).getChildCount() == 0;
                if (blurRadius > 0f && isLeafOrEmpty) {
                    v.setRenderEffect(RenderEffect.createBlurEffect(
                            blurRadius, blurRadius, Shader.TileMode.CLAMP));
                } else if (blurRadius <= 0f) {
                    v.setRenderEffect(null);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Extracts a rich, non-muddy ambient accent color from a bitmap via fast 16x16 sampling.
     */
    @ColorInt
    public static int extractAmbientAccent(@Nullable Bitmap bmp, @ColorInt int fallbackColor) {
        if (bmp == null || bmp.isRecycled() || bmp.getWidth() <= 0 || bmp.getHeight() <= 0) {
            return fallbackColor;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && bmp.getConfig() == Bitmap.Config.HARDWARE) {
            return fallbackColor;
        }
        Bitmap scaled = null;
        try {
            scaled = Bitmap.createScaledBitmap(bmp, 16, 16, true);
            int w = scaled.getWidth();
            int h = scaled.getHeight();
            int[] pixels = new int[w * h];
            scaled.getPixels(pixels, 0, w, 0, 0, w, h);
            return pickVibrantColor(pixels, fallbackColor);
        } catch (Throwable ignored) {
            return fallbackColor;
        } finally {
            if (scaled != null && scaled != bmp && !scaled.isRecycled()) {
                scaled.recycle();
            }
        }
    }

    /**
     * Pure pixel-array vibrancy picker (buckets hues to avoid muddy cross-color averaging).
     */
    @ColorInt
    public static int pickVibrantColor(@Nullable int[] pixels, @ColorInt int fallbackColor) {
        if (pixels == null || pixels.length == 0) {
            return fallbackColor;
        }
        final int binCount = 12;
        float[] binWeight = new float[binCount];
        float[] binR = new float[binCount];
        float[] binG = new float[binCount];
        float[] binB = new float[binCount];
        float[] hsv = new float[3];

        for (int pixel : pixels) {
            int alpha = Color.alpha(pixel);
            if (alpha < 128) {
                continue;
            }
            Color.colorToHSV(pixel, hsv);
            float s = hsv[1];
            float v = hsv[2];
            if (v < 0.18f || s < 0.22f || (v > 0.96f && s < 0.18f)) {
                continue;
            }
            float weight = s * (0.4f + 0.6f * v);
            int bin = Math.min(binCount - 1, Math.max(0, (int) (hsv[0] / 30f)));
            binWeight[bin] += weight;
            binR[bin] += Color.red(pixel) * weight;
            binG[bin] += Color.green(pixel) * weight;
            binB[bin] += Color.blue(pixel) * weight;
        }

        int bestBin = -1;
        float maxWeight = 0f;
        for (int i = 0; i < binCount; i++) {
            if (binWeight[i] > maxWeight) {
                maxWeight = binWeight[i];
                bestBin = i;
            }
        }
        if (bestBin < 0 || maxWeight <= 0f) {
            return fallbackColor;
        }

        int r = clampChannel(Math.round(binR[bestBin] / maxWeight));
        int g = clampChannel(Math.round(binG[bestBin] / maxWeight));
        int b = clampChannel(Math.round(binB[bestBin] / maxWeight));
        int avg = Color.rgb(r, g, b);

        Color.colorToHSV(avg, hsv);
        hsv[1] = Math.max(0.45f, Math.min(0.85f, hsv[1]));
        hsv[2] = Math.max(0.45f, Math.min(0.82f, hsv[2]));
        return Color.HSVToColor(hsv);
    }

    private static int clampChannel(int c) {
        return Math.max(0, Math.min(255, c));
    }

    /**
     * Applies a soft radial ambient glow drawable behind cards or hero headers.
     */
    public static void applyAmbientGlow(@Nullable View target, @ColorInt int color) {
        if (target == null) {
            return;
        }
        int centerColor = ColorUtils.setAlphaComponent(color, 0x52);
        int midColor = ColorUtils.setAlphaComponent(color, 0x1F);
        final GradientDrawable glow = new GradientDrawable();
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setColors(new int[]{centerColor, midColor, Color.TRANSPARENT});
        glow.setGradientCenter(0.5f, 0.45f);

        int w = target.getWidth();
        int h = target.getHeight();
        if (w > 0 || h > 0) {
            glow.setGradientRadius(Math.max(w, h) * 0.65f);
        } else {
            float fallbackRadius = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 180f,
                    target.getResources().getDisplayMetrics());
            glow.setGradientRadius(fallbackRadius);
            target.post(() -> {
                int pw = target.getWidth();
                int ph = target.getHeight();
                if (pw > 0 || ph > 0) {
                    glow.setGradientRadius(Math.max(pw, ph) * 0.65f);
                }
            });
        }
        target.setBackground(glow);
    }

    /**
     * Enables tabular numerals ("tnum") so timers and percentages stay horizontally stable.
     */
    public static void enableTabularNums(@Nullable TextView... views) {
        if (views == null) {
            return;
        }
        for (TextView tv : views) {
            if (tv != null) {
                tv.setFontFeatureSettings("tnum");
            }
        }
    }

    /**
     * Starts an activity with a subtle smooth slide-and-fade transition.
     */
    public static void startSmooth(@Nullable Activity from, @Nullable Intent intent) {
        if (from == null || intent == null) {
            return;
        }
        from.startActivity(intent);
        applyTransition(from, R.anim.slide_in_right_smooth, R.anim.slide_out_left_smooth);
    }

    /**
     * Finishes an activity with a subtle smooth fade transition.
     */
    public static void finishSmooth(@Nullable Activity act) {
        if (act == null) {
            return;
        }
        act.finish();
        applyTransition(act, R.anim.fade_in_smooth, R.anim.fade_out_smooth);
    }

    @SuppressWarnings("deprecation")
    private static void applyTransition(Activity act, int enterAnim, int exitAnim) {
        try {
            act.overridePendingTransition(enterAnim, exitAnim);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Fades in an ImageView over 200ms when a bitmap finishes loading asynchronously.
     */
    public static void fadeInImage(@Nullable ImageView iv) {
        fadeInImage(iv, IMAGE_FADE_MS);
    }

    /**
     * Fades in an ImageView over the requested duration when a bitmap finishes loading.
     */
    public static void fadeInImage(@Nullable ImageView iv, long durationMs) {
        if (iv == null) {
            return;
        }
        iv.animate().cancel();
        iv.setAlpha(0f);
        iv.animate()
                .alpha(1f)
                .setDuration(Math.max(0L, durationMs))
                .setInterpolator(FAST_OUT_SLOW_IN)
                .start();
    }

    /**
     * Resolves a theme color attribute with a safe fallback if unavailable.
     */
    @ColorInt
    public static int resolveThemeColor(@Nullable Context context, int attrResId, @ColorInt int fallbackColor) {
        if (context == null) {
            return fallbackColor;
        }
        try {
            TypedValue tv = new TypedValue();
            Resources.Theme theme = context.getTheme();
            if (theme != null && theme.resolveAttribute(attrResId, tv, true)) {
                if (tv.resourceId != 0) {
                    return context.getColor(tv.resourceId);
                }
                return tv.data;
            }
        } catch (Throwable ignored) {
        }
        return fallbackColor;
    }

    /**
     * Performs a subtle tactile haptic tick (CLOCK_TICK with VIRTUAL_KEY fallback).
     */
    public static void performLightHaptic(@Nullable View v) {
        if (v == null) {
            return;
        }
        try {
            if (!v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)) {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Keeps a floating dock (paddingBottom) or FloatingActionButton (bottomMargin) clear of
     * system gesture and 3-button navigation bars without consuming sibling insets.
     */
    public static void applyBottomSystemBarInset(@Nullable View view, int baseBottomPx) {
        if (view == null) {
            return;
        }
        final int safeBase = Math.max(0, baseBottomPx);
        try {
            ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
                Insets bars = insets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                int targetBottom = safeBase + Math.max(0, bars.bottom);
                if (v instanceof FloatingActionButton) {
                    ViewGroup.LayoutParams rawLp = v.getLayoutParams();
                    if (rawLp instanceof ViewGroup.MarginLayoutParams) {
                        ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) rawLp;
                        if (mlp.bottomMargin != targetBottom) {
                            mlp.bottomMargin = targetBottom;
                            v.setLayoutParams(mlp);
                        }
                    }
                } else {
                    v.setPaddingRelative(
                            v.getPaddingStart(),
                            v.getPaddingTop(),
                            v.getPaddingEnd(),
                            targetBottom);
                }
                return insets;
            });
            if (view.isAttachedToWindow()) {
                ViewCompat.requestApplyInsets(view);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Pads the top of a toolbar or AppBarLayout above the status bar / display cutout when edge-to-edge.
     */
    public static void applyTopSystemBarInset(@Nullable View view, int baseTopPx) {
        if (view == null) {
            return;
        }
        final int safeBase = Math.max(0, baseTopPx);
        try {
            ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
                Insets bars = insets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                int targetTop = safeBase + Math.max(0, bars.top);
                v.setPaddingRelative(
                        v.getPaddingStart(),
                        targetTop,
                        v.getPaddingEnd(),
                        v.getPaddingBottom());
                return insets;
            });
            if (view.isAttachedToWindow()) {
                ViewCompat.requestApplyInsets(view);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Smoothly emphasizes the active segmented tab while gently recessing inactive tabs.
     */
    public static void animateActiveTab(@Nullable View active, @Nullable View... inactive) {
        animateTabState(active, 1.0f, 1.0f, true);
        if (inactive == null) {
            return;
        }
        for (View v : inactive) {
            if (v != null && v != active) {
                animateTabState(v, 0.72f, 0.96f, false);
            }
        }
    }

    private static void animateTabState(@Nullable View v, float alpha, float scale, boolean overshoot) {
        if (v == null) {
            return;
        }
        try {
            ViewPropertyAnimator anim = v.animate();
            if (anim != null) {
                anim.cancel();
                anim.alpha(alpha)
                        .scaleX(scale)
                        .scaleY(scale)
                        .setDuration(TAB_SWITCH_MS)
                        .setInterpolator(overshoot ? OVERSHOOT : FAST_OUT_SLOW_IN)
                        .start();
            } else {
                v.setAlpha(alpha);
                v.setScaleX(scale);
                v.setScaleY(scale);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Computes WCAG 2.1 relative luminance (0.0 = black, 1.0 = white) in pure JVM arithmetic.
     */
    public static double relativeLuminance(@ColorInt int color) {
        double r = linearizeSrgbChannel((color >> 16) & 0xFF);
        double g = linearizeSrgbChannel((color >> 8) & 0xFF);
        double b = linearizeSrgbChannel(color & 0xFF);
        return (0.2126 * r) + (0.7152 * g) + (0.0722 * b);
    }

    private static double linearizeSrgbChannel(int channel8Bit) {
        double srgb = channel8Bit / 255.0;
        return (srgb <= 0.04045)
                ? (srgb / 12.92)
                : Math.pow((srgb + 0.055) / 1.055, 2.4);
    }

    /**
     * Returns high-contrast white or deep obsidian text color based on background luminance
     * so bright/pastel Dynamic and Forest theme primaries remain crisp and legible.
     */
    @ColorInt
    public static int contrastTextColor(@ColorInt int bgColor) {
        return relativeLuminance(bgColor) > BRIGHT_BG_LUMINANCE_THRESHOLD
                ? TEXT_ON_LIGHT
                : TEXT_ON_DARK;
    }

    /**
     * Tints all icons on a programmatically built toolbar menu with the active theme's control color.
     */
    public static void tintToolbarMenuIcons(@Nullable Context context, @Nullable Menu menu) {
        if (menu == null) {
            return;
        }
        int tintColor = resolveControlNormalColor(context);
        int size = menu.size();
        for (int i = 0; i < size; i++) {
            tintMenuItemIcon(context, menu.getItem(i), tintColor);
        }
    }

    /**
     * Tints a single toolbar menu item's icon with the active theme's control color.
     */
    public static void tintMenuItemIcon(@Nullable Context context, @Nullable MenuItem item) {
        tintMenuItemIcon(context, item, resolveControlNormalColor(context));
    }

    /**
     * Tints a single toolbar menu item's icon with an explicit color (safe on Light and Dark themes).
     */
    public static void tintMenuItemIcon(@Nullable Context context, @Nullable MenuItem item, @ColorInt int tintColor) {
        if (item == null) {
            return;
        }
        try {
            Drawable icon = item.getIcon();
            if (icon != null) {
                Drawable mutated = icon.mutate();
                Drawable wrapped = DrawableCompat.wrap(mutated != null ? mutated : icon);
                if (wrapped != null) {
                    DrawableCompat.setTint(wrapped, tintColor);
                    item.setIcon(wrapped);
                }
            }
            ColorStateList tintList = ColorStateList.valueOf(tintColor);
            if (tintList != null) {
                MenuItemCompat.setIconTintList(item, tintList);
            }
        } catch (Throwable ignored) {
        }
    }

    @ColorInt
    private static int resolveControlNormalColor(@Nullable Context context) {
        int fallback = TEXT_ON_LIGHT;
        if (context != null) {
            try {
                fallback = ContextCompat.getColor(context, R.color.text);
            } catch (Throwable ignored) {
            }
        }
        return resolveThemeColor(context, androidx.appcompat.R.attr.colorControlNormal, fallback);
    }

    /**
     * Attaches a non-destructive D-pad / keyboard focus ring foreground and subtle scale emphasis
     * without overwriting the view's existing background or ripple.
     */
    public static void attachFocusRing(@Nullable View v, @ColorInt int focusColor) {
        attachFocusRing(v, focusColor, 18f);
    }

    /**
     * Attaches a non-destructive rounded D-pad / keyboard focus ring foreground with [cornerRadiusDp].
     */
    public static void attachFocusRing(@Nullable View v, @ColorInt int focusColor, float cornerRadiusDp) {
        if (v == null) {
            return;
        }
        try {
            final float density = v.getResources() != null
                    ? v.getResources().getDisplayMetrics().density
                    : 2.0f;
            final int strokePx = Math.max(2, Math.round(2f * density));
            final float radiusPx = Math.max(0f, cornerRadiusDp * density);

            final GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.RECTANGLE);
            ring.setColor(Color.TRANSPARENT);
            ring.setCornerRadius(radiusPx);
            ring.setStroke(strokePx, focusColor);

            final Drawable previousForeground = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                    ? v.getForeground()
                    : null;
            final View.OnFocusChangeListener existing = v.getOnFocusChangeListener();

            v.setOnFocusChangeListener((view, hasFocus) -> {
                if (existing != null) {
                    try {
                        existing.onFocusChange(view, hasFocus);
                    } catch (Throwable ignored) {
                    }
                }
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        view.setForeground(hasFocus ? ring : previousForeground);
                    }
                    ViewPropertyAnimator anim = view.animate();
                    if (anim != null) {
                        anim.cancel();
                        anim.scaleX(hasFocus ? 1.03f : 1.0f)
                                .scaleY(hasFocus ? 1.03f : 1.0f)
                                .setDuration(130L)
                                .setInterpolator(FAST_OUT_SLOW_IN)
                                .start();
                    }
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /**
     * Applies a theme-adaptive high-opacity frosted glass panel with top specular sheen and border
     * for XML sheets, dialogs, and HUD cards.
     */
    public static void applyThemedGlassPanel(@Nullable View v, @Nullable Context ctx, float cornerRadiusDp) {
        if (v == null) {
            return;
        }
        Context resolvedCtx = ctx != null ? ctx : v.getContext();
        if (resolvedCtx == null) {
            return;
        }
        try {
            float density = resolvedCtx.getResources().getDisplayMetrics().density;
            float radiusPx = Math.max(0f, cornerRadiusDp * density);
            int strokePx = Math.max(1, Math.round(1f * density));

            int glassBg = ContextCompat.getColor(resolvedCtx, R.color.glass_bg);
            int glassStroke = ContextCompat.getColor(resolvedCtx, R.color.glass_stroke);
            int edgeStart = ContextCompat.getColor(resolvedCtx, R.color.glass_edge_start);
            int edgeEnd = ContextCompat.getColor(resolvedCtx, R.color.glass_edge_end);

            GradientDrawable baseLayer = new GradientDrawable();
            baseLayer.setShape(GradientDrawable.RECTANGLE);
            baseLayer.setColor(glassBg);
            baseLayer.setCornerRadius(radiusPx);

            GradientDrawable sheenLayer = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{edgeStart, Color.TRANSPARENT, edgeEnd});
            sheenLayer.setShape(GradientDrawable.RECTANGLE);
            sheenLayer.setCornerRadius(radiusPx);
            sheenLayer.setStroke(strokePx, glassStroke);

            LayerDrawable layerDrawable = new LayerDrawable(new Drawable[]{baseLayer, sheenLayer});
            v.setBackground(layerDrawable);
            v.setClipToOutline(true);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Starts a gentle repeating alpha pulse on an XML placeholder/indicator view.
     */
    public static void startPulseLoading(@Nullable View v) {
        if (v == null) {
            return;
        }
        try {
            stopPulseLoading(v);
            ObjectAnimator pulse = ObjectAnimator.ofFloat(v, View.ALPHA, 1.0f, 0.42f);
            pulse.setDuration(720L);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.setRepeatMode(ValueAnimator.REVERSE);
            pulse.setInterpolator(FAST_OUT_SLOW_IN);
            ACTIVE_PULSE_ANIMATORS.put(v, pulse);
            pulse.start();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Stops any active loading pulse started by {@link #startPulseLoading(View)} and restores alpha.
     */
    public static void stopPulseLoading(@Nullable View v) {
        if (v == null) {
            return;
        }
        try {
            ObjectAnimator prev = ACTIVE_PULSE_ANIMATORS.remove(v);
            if (prev != null) {
                prev.cancel();
            }
            v.setAlpha(1.0f);
        } catch (Throwable ignored) {
        }
    }
}
