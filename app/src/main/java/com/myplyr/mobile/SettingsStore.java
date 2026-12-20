package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;

import java.util.Locale;
import com.myplyr.mobile.i18n.T;

public class SettingsStore {

    private static final String PREFS_NAME = "myplyr_settings";

    public static final String KEY_DEFAULT_SPEED = "default_speed";
    public static final String KEY_LONG_PRESS_SPEED = "long_press_speed";
    public static final String KEY_LONG_PRESS_ENABLED = "long_press_enabled";
    public static final String KEY_LONG_PRESS_STICKY = "long_press_sticky";
    public static final String KEY_SUBTITLE_AUTO_SYNC = "subtitle_auto_sync";
    public static final String KEY_DOUBLE_TAP_SECONDS = "double_tap_seconds";
    public static final String KEY_DOUBLE_TAP_ENABLED = "double_tap_enabled";
    public static final String KEY_BRIGHTNESS_GESTURE_ENABLED = "brightness_gesture_enabled";
    public static final String KEY_VOLUME_GESTURE_ENABLED = "volume_gesture_enabled";
    public static final String KEY_SCRUB_ENABLED = "scrub_enabled";
    public static final String KEY_SCRUB_WINDOW_SECONDS = "scrub_window_seconds";
    public static final String KEY_PIP_ENABLED = "pip_enabled";
    public static final String KEY_THEME = "app_theme";
    public static final String KEY_AUTO_NEXT_ENABLED = "auto_next_enabled";
    public static final String KEY_AUTO_DND_ENABLED = "auto_dnd_enabled";
    public static final String KEY_EQ_ENABLED = "eq_enabled";
    public static final String KEY_EQ_PRESET = "eq_preset";
    public static final String KEY_EQ_BAND_PREFIX = "eq_band_";
    public static final String KEY_EQ_BOOST = "eq_boost";
    public static final String KEY_EQ_BOOST_ENABLED = "eq_boost_enabled";
    public static final String KEY_OPENSUBS_API_KEY = "opensubs_api_key";
    public static final String KEY_OPENSUBS_USERNAME = "opensubs_username";
    public static final String KEY_OPENSUBS_PASSWORD = "opensubs_password";
    public static final String KEY_OPENSUBS_TOKEN = "opensubs_jwt_token";
    public static final String KEY_OPENSUBS_BASE_URL = "opensubs_base_url";
    public static final String KEY_OPENSUBS_REMAINING = "opensubs_quota_remaining";
    public static final String KEY_OPENSUBS_ALLOWED = "opensubs_quota_allowed";
    public static final String KEY_OPENSUBS_RESET_TIME = "opensubs_quota_reset";
    public static final String KEY_OPENSUBS_VIP = "opensubs_is_vip";
    public static final String KEY_OPENSUBS_AUTO_LOAD = "opensubs_auto_load";
    public static final String KEY_DEEPSEEK_API_KEY = "deepseek_api_key";
    public static final String KEY_NIGHT_MODE = "audio_night_mode";
    public static final String KEY_SUB_SIZE_SP = "subtitle_size_sp";
    public static final String KEY_SUB_COLOR = "subtitle_text_color";
    public static final String KEY_SUB_BG_ALPHA = "subtitle_bg_alpha";
    public static final String KEY_DATA_SAVER_BUFFER = "data_saver_buffer";
    public static final String KEY_DOWNLOAD_QUALITY = "download_quality";

    public static final String DL_QUALITY_ORIGINAL = "original";
    public static final String DL_QUALITY_720 = "720";
    public static final String DL_QUALITY_480 = "480";
    public static final String DL_QUALITY_360 = "360";
    public static final String[] DL_QUALITY_OPTIONS = new String[]{
            DL_QUALITY_ORIGINAL, DL_QUALITY_720, DL_QUALITY_480, DL_QUALITY_360
    };
    public static final String[] DL_QUALITY_LABELS = new String[]{
            T.tr("الأصلية (بدون ضغط — الأسرع)", "Original (no compression — fastest)"),
            T.tr("720p مضغوط (توفير ~50% مساحة)", "720p compressed (~50% space saved)"),
            T.tr("480p مضغوط (توفير ~75% مساحة — موصى به)", "480p compressed (~75% space saved — recommended)"),
            T.tr("360p اقتصادي (توفير ~85% مساحة)", "360p economy (~85% space saved)")
    };

    public static final int[] SUB_SIZE_OPTIONS = new int[]{15, 19, 23, 28};
    public static final String[] SUB_SIZE_LABELS = new String[]{T.tr("صغير (15)", "Small (15)"), T.tr("متوسط (19)", "Medium (19)"), T.tr("كبير (23)", "Large (23)"), T.tr("ضخم (28)", "Extra large (28)")};
    public static final int[] SUB_COLOR_OPTIONS = new int[]{0xFFFFFFFF, 0xFFFFE066, 0xFF7DD3FC, 0xFF86EFAC};
    public static final String[] SUB_COLOR_LABELS = new String[]{T.tr("أبيض ناصع", "Pure white"), T.tr("أصفر سينمائي", "Cinematic yellow"), T.tr("سماوي هادئ", "Soft sky blue"), T.tr("أخضر نعناعي", "Mint green")};
    public static final int[] SUB_BG_ALPHA_OPTIONS = new int[]{0, 128, 210};
    public static final String[] SUB_BG_ALPHA_LABELS = new String[]{T.tr("بدون خلفية", "No background"), T.tr("شفاف ناعم", "Soft translucent"), T.tr("داكن عالي التباين", "Dark high contrast")};
    /**
     * v7.18.0: السماح بإرسال بيانات الاشتراك إلى مرايا ACTION TV المدمجة.
     * كانت تُحقن تلقائياً عند فراغ قائمة المرايا — والأفضل أن تكون قراراً صريحاً منك.
     */
    public static final String KEY_ACTION_MIRRORS = "action_mirrors_allowed";

    public static final String THEME_DEFAULT = "default";
    public static final String THEME_LIGHT = "light";
    public static final String THEME_AMOLED = "amoled";
    public static final String THEME_OCEAN = "ocean";
    public static final String THEME_CYBERPUNK = "cyberpunk";
    /** Material You — ألوان مستخرجة من خلفية الجهاز (أندرويد 12+). */
    public static final String THEME_DYNAMIC = "dynamic";
    public static final String THEME_MIDNIGHT = "midnight";
    public static final String THEME_SUNSET = "sunset";
    public static final String THEME_FOREST = "forest";

    /** كل الثيمات بترتيب العرض في المبدّل. */
    public static final String[] ALL_THEMES = {
            THEME_DEFAULT, THEME_LIGHT, THEME_AMOLED, THEME_OCEAN, THEME_CYBERPUNK,
            THEME_MIDNIGHT, THEME_SUNSET, THEME_FOREST, THEME_DYNAMIC
    };

    /** لون المعاينة لكل ثيم (للمبدّل المرئي). */
    public static int themePreviewColor(Context ctx, String theme) {
        int id;
        switch (theme) {
            case THEME_LIGHT:     id = R.color.theme_preview_light; break;
            case THEME_AMOLED:    id = R.color.theme_preview_amoled; break;
            case THEME_OCEAN:     id = R.color.theme_preview_ocean; break;
            case THEME_CYBERPUNK: id = R.color.theme_preview_cyberpunk; break;
            case THEME_MIDNIGHT:  id = R.color.theme_preview_midnight; break;
            case THEME_SUNSET:    id = R.color.theme_preview_sunset; break;
            case THEME_FOREST:    id = R.color.theme_preview_forest; break;
            case THEME_DYNAMIC:   id = R.color.theme_preview_dynamic; break;
            default:              id = R.color.theme_preview_default; break;
        }
        return ContextCompat.getColor(ctx, id);
    }

    /** اسم العرض لكل ثيم (مورد نص). */
    public static int themeNameRes(String theme) {
        switch (theme) {
            case THEME_LIGHT:     return R.string.theme_name_light;
            case THEME_AMOLED:    return R.string.theme_name_amoled;
            case THEME_OCEAN:     return R.string.theme_name_ocean;
            case THEME_CYBERPUNK: return R.string.theme_name_cyberpunk;
            case THEME_MIDNIGHT:  return R.string.theme_name_midnight;
            case THEME_SUNSET:    return R.string.theme_name_sunset;
            case THEME_FOREST:    return R.string.theme_name_forest;
            case THEME_DYNAMIC:   return R.string.theme_name_dynamic;
            default:              return R.string.theme_name_default;
        }
    }

    public static final float[] SPEED_OPTIONS = new float[]{0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f};
    public static final String[] SPEED_LABELS = new String[]{"0.5×", "0.75×", "1×", "1.25×", "1.5×", "2×", "2.5×", "3×"};

    public static final int[] SEEK_SECONDS_OPTIONS = new int[]{3, 5, 10, 15, 20, 30};
    public static final String[] SEEK_SECONDS_LABELS = new String[]{T.tr("3 ثوانٍ", "3 seconds"), T.tr("5 ثوانٍ", "5 seconds"), T.tr("10 ثوانٍ", "10 seconds"), T.tr("15 ثانية", "15 seconds"), T.tr("20 ثانية", "20 seconds"), T.tr("30 ثانية", "30 seconds")};

    public static final int[] SCRUB_WINDOW_OPTIONS = new int[]{30, 60, 120, 300, 600};
    public static final String[] SCRUB_WINDOW_LABELS = new String[]{T.tr("30 ثانية", "30 seconds"), T.tr("60 ثانية (دقيقة)", "60 seconds (1 minute)"), T.tr("120 ثانية (دقيقتان)", "120 seconds (2 minutes)"), T.tr("300 ثانية (5 دقائق)", "300 seconds (5 minutes)"), T.tr("600 ثانية (10 دقائق)", "600 seconds (10 minutes)")};

    private final SharedPreferences sp;

    public SettingsStore(Context context) {
        sp = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public float getDefaultSpeed() {
        return sp.getFloat(KEY_DEFAULT_SPEED, 1.0f);
    }

    public void setDefaultSpeed(float speed) {
        sp.edit().putFloat(KEY_DEFAULT_SPEED, speed).apply();
    }

    public float getLongPressSpeed() {
        return sp.getFloat(KEY_LONG_PRESS_SPEED, 2.0f);
    }

    public void setLongPressSpeed(float speed) {
        sp.edit().putFloat(KEY_LONG_PRESS_SPEED, speed).apply();
    }

    public boolean isLongPressEnabled() {
        return sp.getBoolean(KEY_LONG_PRESS_ENABLED, true);
    }

    public void setLongPressEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_LONG_PRESS_ENABLED, enabled).apply();
    }

    /**
     * وضع التسريع بالضغط المطول:
     * true  = مثبّت (Toggle) — الضغط المطول يثبّت السرعة وتكمل بعد رفع الإصبع (افتراضي)
     * false = مؤقت (Hold)  — السرعة ترجع حال رفع الإصبع (السلوك القديم)
     */
    public boolean isLongPressSticky() {
        return sp.getBoolean(KEY_LONG_PRESS_STICKY, true);
    }

    public void setLongPressSticky(boolean sticky) {
        sp.edit().putBoolean(KEY_LONG_PRESS_STICKY, sticky).apply();
    }

    /** تفعيل المزامنة التلقائية المستمرة للترجمة مع صوت الممثلين (افتراضياً: مفعّلة). */
    public boolean isSubtitleAutoSyncEnabled() {
        return sp.getBoolean(KEY_SUBTITLE_AUTO_SYNC, true);
    }

    public void setSubtitleAutoSyncEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_SUBTITLE_AUTO_SYNC, enabled).apply();
    }

    /**
     * مفتاح DeepSeek API — يُدخله المستخدم من الإعدادات.
     * يُقرأ من SharedPreferences الخاصة بالتطبيق عبر سياق عام.
     */
    public static String getDeepSeekKey(android.content.Context ctx) {
        android.content.SharedPreferences p =
                ctx.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE);
        return p.getString(KEY_DEEPSEEK_API_KEY, "");
    }

    public int getDoubleTapSeconds() {
        return sp.getInt(KEY_DOUBLE_TAP_SECONDS, 5);
    }

    public void setDoubleTapSeconds(int seconds) {
        sp.edit().putInt(KEY_DOUBLE_TAP_SECONDS, seconds).apply();
    }

    public boolean isDoubleTapEnabled() {
        return sp.getBoolean(KEY_DOUBLE_TAP_ENABLED, true);
    }

    public void setDoubleTapEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_DOUBLE_TAP_ENABLED, enabled).apply();
    }

    public boolean isBrightnessGestureEnabled() {
        return sp.getBoolean(KEY_BRIGHTNESS_GESTURE_ENABLED, true);
    }

    public void setBrightnessGestureEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_BRIGHTNESS_GESTURE_ENABLED, enabled).apply();
    }

    public boolean isVolumeGestureEnabled() {
        return sp.getBoolean(KEY_VOLUME_GESTURE_ENABLED, true);
    }

    public void setVolumeGestureEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_VOLUME_GESTURE_ENABLED, enabled).apply();
    }

    public boolean isScrubEnabled() {
        return sp.getBoolean(KEY_SCRUB_ENABLED, true);
    }

    public void setScrubEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_SCRUB_ENABLED, enabled).apply();
    }

    public int getScrubWindowSeconds() {
        return sp.getInt(KEY_SCRUB_WINDOW_SECONDS, 120);
    }

    public void setScrubWindowSeconds(int seconds) {
        sp.edit().putInt(KEY_SCRUB_WINDOW_SECONDS, seconds).apply();
    }

    public boolean isPipEnabled() {
        return sp.getBoolean(KEY_PIP_ENABLED, true);
    }

    public void setPipEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_PIP_ENABLED, enabled).apply();
    }

    public String getAppTheme() {
        return sp.getString(KEY_THEME, THEME_DEFAULT);
    }

    public void setAppTheme(String theme) {
        sp.edit().putString(KEY_THEME, theme).apply();
    }

    public boolean isActionMirrorsAllowed() {
        return sp.getBoolean(KEY_ACTION_MIRRORS, false);
    }

    public void setActionMirrorsAllowed(boolean allowed) {
        sp.edit().putBoolean(KEY_ACTION_MIRRORS, allowed).apply();
    }

    public int getThemeResId() {
        String theme = getAppTheme();
        if (THEME_LIGHT.equals(theme)) {
            return R.style.Theme_MyPlyr_Light;
        } else if (THEME_AMOLED.equals(theme)) {
            return R.style.Theme_MyPlyr_Amoled;
        } else if (THEME_OCEAN.equals(theme)) {
            return R.style.Theme_MyPlyr_Ocean;
        } else if (THEME_CYBERPUNK.equals(theme)) {
            return R.style.Theme_MyPlyr_Cyberpunk;
        } else if (THEME_MIDNIGHT.equals(theme)) {
            return R.style.Theme_MyPlyr_Midnight;
        } else if (THEME_SUNSET.equals(theme)) {
            return R.style.Theme_MyPlyr_Sunset;
        } else if (THEME_FOREST.equals(theme)) {
            return R.style.Theme_MyPlyr_Forest;
        } else if (THEME_DYNAMIC.equals(theme)) {
            return R.style.Theme_MyPlyr_Dynamic;
        }
        return R.style.Theme_MyPlyr;
    }

    public boolean isLightTheme() {
        return isLightTheme(getAppTheme());
    }

    public static boolean isLightTheme(String theme) {
        return THEME_LIGHT.equals(theme);
    }

    /**
     * يحافظ على المشغّل بالوضع السينمائي الداكن حتى عند اختيار الثيم الفاتح.
     */
    public int getPlayerThemeResId() {
        return isLightTheme() ? R.style.Theme_MyPlyr : getThemeResId();
    }

    /**
     * يضبط وضع الليل/النهار على مستوى التطبيق بحسب الثيم المختار.
     * يُرجع true إذا تغيّر الوضع الافتراضي ليُعاد بناء الأنشطة تلقائياً.
     */
    public static boolean applyNightMode(Context ctx) {
        if (ctx == null) {
            return false;
        }
        try {
            int target = isLightTheme(new SettingsStore(ctx).getAppTheme())
                    ? AppCompatDelegate.MODE_NIGHT_NO
                    : AppCompatDelegate.MODE_NIGHT_YES;
            int current = AppCompatDelegate.getDefaultNightMode();
            if (current != target) {
                AppCompatDelegate.setDefaultNightMode(target);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** هل الثيم المختار هو الديناميكي (يحتاج معاملة خاصة على API 31+)؟ */
    public boolean isDynamicTheme() {
        return THEME_DYNAMIC.equals(getAppTheme());
    }

    public boolean isAutoNextEnabled() {
        return sp.getBoolean(KEY_AUTO_NEXT_ENABLED, true);
    }

    public void setAutoNextEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_AUTO_NEXT_ENABLED, enabled).apply();
    }

    public boolean isAutoDndEnabled() {
        return sp.getBoolean(KEY_AUTO_DND_ENABLED, false);
    }

    public void setAutoDndEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_AUTO_DND_ENABLED, enabled).apply();
    }

    public boolean isEqEnabled() {
        return sp.getBoolean(KEY_EQ_ENABLED, false);
    }

    public void setEqEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_EQ_ENABLED, enabled).apply();
    }

    public int getEqPreset() {
        return sp.getInt(KEY_EQ_PRESET, 0);
    }

    public void setEqPreset(int preset) {
        sp.edit().putInt(KEY_EQ_PRESET, preset).apply();
    }

    public int getEqBand(int band) {
        return sp.getInt(KEY_EQ_BAND_PREFIX + band, 0);
    }

    public void setEqBand(int band, int levelMb) {
        sp.edit().putInt(KEY_EQ_BAND_PREFIX + band, levelMb).apply();
    }

    public int getEqBoost() {
        return sp.getInt(KEY_EQ_BOOST, 0);
    }

    public void setEqBoost(int boostMb) {
        sp.edit().putInt(KEY_EQ_BOOST, boostMb).apply();
    }

    public boolean isEqBoostEnabled() {
        return sp.getBoolean(KEY_EQ_BOOST_ENABLED, false);
    }

    public void setEqBoostEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_EQ_BOOST_ENABLED, enabled).apply();
    }

    public String getOpenSubsApiKey() {
        return sp.getString(KEY_OPENSUBS_API_KEY, "");
    }

    public void setOpenSubsApiKey(String key) {
        sp.edit().putString(KEY_OPENSUBS_API_KEY, key != null ? key.trim() : "").apply();
    }

    public String getOpenSubsUsername() {
        return sp.getString(KEY_OPENSUBS_USERNAME, "");
    }

    public void setOpenSubsUsername(String username) {
        sp.edit().putString(KEY_OPENSUBS_USERNAME, username != null ? username.trim() : "").apply();
    }

    public String getOpenSubsPassword() {
        return sp.getString(KEY_OPENSUBS_PASSWORD, "");
    }

    public void setOpenSubsPassword(String password) {
        sp.edit().putString(KEY_OPENSUBS_PASSWORD, password != null ? password : "").apply();
    }

    public String getOpenSubsToken() {
        return sp.getString(KEY_OPENSUBS_TOKEN, "");
    }

    public void setOpenSubsToken(String token) {
        sp.edit().putString(KEY_OPENSUBS_TOKEN, token != null ? token.trim() : "").apply();
    }

    public String getOpenSubsBaseUrl() {
        return sp.getString(KEY_OPENSUBS_BASE_URL, "");
    }

    public void setOpenSubsBaseUrl(String baseUrl) {
        sp.edit().putString(KEY_OPENSUBS_BASE_URL, baseUrl != null ? baseUrl.trim() : "").apply();
    }

    public int getOpenSubsRemaining() {
        return sp.getInt(KEY_OPENSUBS_REMAINING, -1);
    }

    public int getOpenSubsAllowed() {
        return sp.getInt(KEY_OPENSUBS_ALLOWED, -1);
    }

    public String getOpenSubsResetTime() {
        return sp.getString(KEY_OPENSUBS_RESET_TIME, "");
    }

    public void setOpenSubsQuota(int remaining, int allowed, String resetTime) {
        SharedPreferences.Editor ed = sp.edit();
        if (remaining >= 0) ed.putInt(KEY_OPENSUBS_REMAINING, remaining);
        if (allowed > 0) ed.putInt(KEY_OPENSUBS_ALLOWED, allowed);
        if (resetTime != null && !resetTime.trim().isEmpty()) {
            ed.putString(KEY_OPENSUBS_RESET_TIME, resetTime.trim());
        }
        ed.apply();
    }

    public boolean isOpenSubsVip() {
        return sp.getBoolean(KEY_OPENSUBS_VIP, false);
    }

    public void setOpenSubsVip(boolean vip) {
        sp.edit().putBoolean(KEY_OPENSUBS_VIP, vip).apply();
    }

    public void clearOpenSubsAccount() {
        sp.edit()
                .remove(KEY_OPENSUBS_USERNAME)
                .remove(KEY_OPENSUBS_PASSWORD)
                .remove(KEY_OPENSUBS_TOKEN)
                .remove(KEY_OPENSUBS_BASE_URL)
                .remove(KEY_OPENSUBS_REMAINING)
                .remove(KEY_OPENSUBS_ALLOWED)
                .remove(KEY_OPENSUBS_RESET_TIME)
                .remove(KEY_OPENSUBS_VIP)
                .apply();
    }

    public boolean isOpenSubsAutoLoadEnabled() {
        return sp.getBoolean(KEY_OPENSUBS_AUTO_LOAD, false);
    }

    public void setOpenSubsAutoLoadEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_OPENSUBS_AUTO_LOAD, enabled).apply();
    }

    public String getDeepSeekApiKey() {
        return sp.getString(KEY_DEEPSEEK_API_KEY, "");
    }

    public void setDeepSeekApiKey(String key) {
        sp.edit().putString(KEY_DEEPSEEK_API_KEY, key != null ? key.trim() : "").apply();
    }

    public boolean isNightModeEnabled() {
        return sp.getBoolean(KEY_NIGHT_MODE, false);
    }

    public void setNightModeEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_NIGHT_MODE, enabled).apply();
    }

    public int getSubTextSizeSp() {
        return sp.getInt(KEY_SUB_SIZE_SP, 19);
    }

    public void setSubTextSizeSp(int sizeSp) {
        sp.edit().putInt(KEY_SUB_SIZE_SP, Math.max(12, Math.min(36, sizeSp))).apply();
    }

    public int getSubTextColor() {
        return sp.getInt(KEY_SUB_COLOR, 0xFFFFFFFF);
    }

    public void setSubTextColor(int color) {
        sp.edit().putInt(KEY_SUB_COLOR, color).apply();
    }

    public int getSubBgAlpha() {
        return sp.getInt(KEY_SUB_BG_ALPHA, 128);
    }

    public void setSubBgAlpha(int alpha) {
        sp.edit().putInt(KEY_SUB_BG_ALPHA, Math.max(0, Math.min(255, alpha))).apply();
    }

    public boolean isDataSaverBufferEnabled() {
        return sp.getBoolean(KEY_DATA_SAVER_BUFFER, false);
    }

    public void setDataSaverBufferEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_DATA_SAVER_BUFFER, enabled).apply();
    }

    public String getDownloadQuality() {
        String q = sp.getString(KEY_DOWNLOAD_QUALITY, DL_QUALITY_ORIGINAL);
        for (String opt : DL_QUALITY_OPTIONS) {
            if (opt.equals(q)) return q;
        }
        return DL_QUALITY_ORIGINAL;
    }

    public void setDownloadQuality(String quality) {
        String chosen = DL_QUALITY_ORIGINAL;
        if (quality != null) {
            for (String opt : DL_QUALITY_OPTIONS) {
                if (opt.equals(quality)) {
                    chosen = opt;
                    break;
                }
            }
        }
        sp.edit().putString(KEY_DOWNLOAD_QUALITY, chosen).apply();
    }

    public static String formatDownloadQuality(String quality) {
        if (quality != null) {
            for (int i = 0; i < DL_QUALITY_OPTIONS.length; i++) {
                if (DL_QUALITY_OPTIONS[i].equals(quality)) {
                    return DL_QUALITY_LABELS[i];
                }
            }
        }
        return DL_QUALITY_LABELS[0];
    }

    public static int parseTargetHeight(String downloadQuality) {
        if (DL_QUALITY_720.equals(downloadQuality)) return 720;
        if (DL_QUALITY_480.equals(downloadQuality)) return 480;
        if (DL_QUALITY_360.equals(downloadQuality)) return 360;
        return 0;
    }

    public static int maxBitrateForHeight(int height) {
        if (height <= 0) return Integer.MAX_VALUE;
        if (height <= 360) return 800_000;
        if (height <= 480) return 1_500_000;
        if (height <= 720) return 3_000_000;
        if (height <= 1080) return 6_000_000;
        return Integer.MAX_VALUE;
    }

    public static String formatSubSize(int spVal) {
        for (int i = 0; i < SUB_SIZE_OPTIONS.length; i++) {
            if (SUB_SIZE_OPTIONS[i] == spVal) return SUB_SIZE_LABELS[i];
        }
        return spVal + " sp";
    }

    public static String formatSubColor(int color) {
        for (int i = 0; i < SUB_COLOR_OPTIONS.length; i++) {
            if (SUB_COLOR_OPTIONS[i] == color) return SUB_COLOR_LABELS[i];
        }
        return SUB_COLOR_LABELS[0];
    }

    public static String formatSubBgAlpha(int alpha) {
        for (int i = 0; i < SUB_BG_ALPHA_OPTIONS.length; i++) {
            if (SUB_BG_ALPHA_OPTIONS[i] == alpha) return SUB_BG_ALPHA_LABELS[i];
        }
        return SUB_BG_ALPHA_LABELS[1];
    }

    public static String formatSpeed(float speed) {
        if (speed == (int) speed) {
            return String.format(Locale.US, "%d×", (int) speed);
        } else {
            String str = String.valueOf(speed);
            if (str.endsWith(".0")) {
                str = str.substring(0, str.length() - 2);
            }
            return String.format(Locale.US, "%s×", str);
        }
    }

    public static String formatSeconds(int seconds) {
        for (int i = 0; i < SEEK_SECONDS_OPTIONS.length; i++) {
            if (SEEK_SECONDS_OPTIONS[i] == seconds) {
                return SEEK_SECONDS_LABELS[i];
            }
        }
        return seconds + T.tr(" ثوانٍ", " seconds");
    }

    public static String formatScrubWindow(int seconds) {
        for (int i = 0; i < SCRUB_WINDOW_OPTIONS.length; i++) {
            if (SCRUB_WINDOW_OPTIONS[i] == seconds) {
                return SCRUB_WINDOW_LABELS[i];
            }
        }
        return seconds + T.tr(" ثانية", " seconds");
    }

    public static float getNextSpeed(float currentSpeed) {
        int currentIndex = -1;
        float minDiff = Float.MAX_VALUE;
        for (int i = 0; i < SPEED_OPTIONS.length; i++) {
            float diff = Math.abs(SPEED_OPTIONS[i] - currentSpeed);
            if (diff < minDiff) {
                minDiff = diff;
                currentIndex = i;
            }
        }
        int nextIndex = (currentIndex + 1) % SPEED_OPTIONS.length;
        return SPEED_OPTIONS[nextIndex];
    }
}
