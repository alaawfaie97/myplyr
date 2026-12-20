package com.myplyr.mobile;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.google.android.material.color.DynamicColors;
import com.myplyr.mobile.compose.ThemePickerComposeSheet;

/**
 * ورقة سفلية لاختيار ثيم التطبيق بمعاينة لونية ثلاثية (الخلفية + السطح + التمييز).
 * تُعرَض الآن عبر واجهة Jetpack Compose Material 3 مع الحفاظ على التوافق الكامل مع مستدعي Java.
 */
public final class ThemePickerSheet {

    public interface Listener {
        void onThemeChanged(String theme);
    }

    /** Alias kept for Java/Kotlin callers referencing the selection callback type. */
    public interface OnThemeSelectedListener extends Listener {
    }

    private ThemePickerSheet() {
    }

    public static void show(@NonNull Context context, @NonNull Listener listener) {
        String current = new SettingsStore(context).getAppTheme();
        ThemePickerComposeSheet.show(context, current, listener);
    }

    public static int[] resolveThemePalette(@NonNull Context ctx, @NonNull String theme) {
        int bgColor;
        int surfaceColor;
        int accentColor;
        switch (theme) {
            case SettingsStore.THEME_LIGHT:
                bgColor = ContextCompat.getColor(ctx, R.color.light_bg);
                surfaceColor = ContextCompat.getColor(ctx, R.color.light_surface_3);
                accentColor = ContextCompat.getColor(ctx, R.color.light_accent);
                break;
            case SettingsStore.THEME_AMOLED:
                bgColor = ContextCompat.getColor(ctx, R.color.amoled_bg);
                surfaceColor = ContextCompat.getColor(ctx, R.color.amoled_surface_2);
                accentColor = ContextCompat.getColor(ctx, R.color.accent);
                break;
            case SettingsStore.THEME_OCEAN:
                bgColor = ContextCompat.getColor(ctx, R.color.dark_bg);
                surfaceColor = ContextCompat.getColor(ctx, R.color.dark_card_elevated);
                accentColor = ContextCompat.getColor(ctx, R.color.theme_ocean);
                break;
            case SettingsStore.THEME_CYBERPUNK:
                bgColor = ContextCompat.getColor(ctx, R.color.cyber_bg);
                surfaceColor = ContextCompat.getColor(ctx, R.color.cyber_surface_2);
                accentColor = ContextCompat.getColor(ctx, R.color.theme_cyberpunk);
                break;
            case SettingsStore.THEME_MIDNIGHT:
                bgColor = ContextCompat.getColor(ctx, R.color.theme_midnight_bg);
                surfaceColor = ContextCompat.getColor(ctx, R.color.midnight_surface_2);
                accentColor = ContextCompat.getColor(ctx, R.color.theme_midnight);
                break;
            case SettingsStore.THEME_SUNSET:
                bgColor = ContextCompat.getColor(ctx, R.color.theme_sunset_bg);
                surfaceColor = ContextCompat.getColor(ctx, R.color.sunset_surface_2);
                accentColor = ContextCompat.getColor(ctx, R.color.theme_sunset);
                break;
            case SettingsStore.THEME_FOREST:
                bgColor = ContextCompat.getColor(ctx, R.color.theme_forest_bg);
                surfaceColor = ContextCompat.getColor(ctx, R.color.forest_surface_2);
                accentColor = ContextCompat.getColor(ctx, R.color.theme_forest);
                break;
            case SettingsStore.THEME_DYNAMIC:
                bgColor = ContextCompat.getColor(ctx, R.color.dark_surface_0);
                surfaceColor = ContextCompat.getColor(ctx, R.color.dark_surface_2);
                accentColor = ContextCompat.getColor(ctx, R.color.theme_preview_dynamic);
                try {
                    if (DynamicColors.isDynamicColorAvailable()) {
                        Context dynCtx = DynamicColors.wrapContextIfAvailable(
                                ctx,
                                com.google.android.material.R.style.ThemeOverlay_Material3_DynamicColors_Dark);
                        bgColor = UiPolish.resolveThemeColor(dynCtx, android.R.attr.colorBackground, bgColor);
                        surfaceColor = UiPolish.resolveThemeColor(
                                dynCtx, com.google.android.material.R.attr.colorSurfaceContainer, surfaceColor);
                        accentColor = UiPolish.resolveThemeColor(
                                dynCtx, com.google.android.material.R.attr.colorPrimary, accentColor);
                    }
                } catch (Throwable ignored) {
                }
                break;
            default:
                bgColor = ContextCompat.getColor(ctx, R.color.dark_surface_0);
                surfaceColor = ContextCompat.getColor(ctx, R.color.dark_surface_2);
                accentColor = ContextCompat.getColor(ctx, R.color.accent);
                break;
        }
        return new int[]{bgColor, surfaceColor, accentColor};
    }
}
