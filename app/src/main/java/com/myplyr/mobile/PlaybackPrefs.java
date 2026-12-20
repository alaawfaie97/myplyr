package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.HashSet;
import java.util.Set;

/**
 * تفضيلات التشغيل لكل مسلسل (v7.9) — سرعة التشغيل، تخطي المقدمة، ملف الترجمة،
 * المسار الصوتي المختار، الجودة، والتشغيل التلقائي للحلقة التالية.
 *
 * <p>تخزين معزول تمامًا في ملف {@value #PREFS} — لا يلمس {@link SettingsStore} ولا
 * {@link SeriesPrefs} ولا أي schema قائم، فالمزامنة مع الكمبيوتر والنسخ الاحتياطي ما ينكسران.
 *
 * <p>عقد السلامة: كل الدوال محصّنة بـ try/catch ولا ترمي استثناءً أبدًا، حتى مع
 * مفاتيح فارغة أو null أو قيم محفوظة تالفة (تُقصّ حدودها المنطقية تلقائيًا).
 * القراءة والكتابة ذرّية على الذاكرة عبر {@code apply()} غير المعطِّلة — لا I/O ثقيل على خيط الواجهة.
 */
public class PlaybackPrefs {

    private static final String TAG = "PlaybackPrefs";

    /** ملف التخزين المعزول لتفضيلات التشغيل. */
    private static final String PREFS = "myplyr_playback_prefs";

    /** حدود السرعة المنطقية: 0.5× إلى 3.0×. */
    public static final float MIN_SPEED = 0.5f;
    public static final float MAX_SPEED = 3.0f;
    public static final float DEFAULT_SPEED = 1.0f;

    /** حدود تخطي المقدمة: 0 إلى 600 ثانية. */
    public static final int MIN_SKIP_INTRO_SEC = 0;
    public static final int MAX_SKIP_INTRO_SEC = 600;

    // Feature 6: Aspect Ratio Switcher modes (matches ContractHarness.AspectRatioMode)
    public static final int ASPECT_FIT = 0;
    public static final int ASPECT_ZOOM = 1;
    public static final int ASPECT_STRETCH = 2;
    public static final int ASPECT_21_9 = 3;
    public static final int ASPECT_16_9 = 4;
    public static final int DEFAULT_ASPECT = ASPECT_FIT;
    public static final String KEY_ASPECT_RATIO_MODE = "aspect_ratio_mode";

    // Feature 8: Auto-Skip Outro
    public static final String KEY_OUTRO_THRESHOLD = "outro_threshold_seconds";
    public static final int DEFAULT_OUTRO_SEC = 60;
    public static final int MIN_OUTRO_SEC = 30;
    public static final int MAX_OUTRO_SEC = 85;

    // Player Pro v7.24: Global Skip Silence & Eye-Care Warm Tint
    public static final String KEY_SKIP_SILENCE = "skip_silence_enabled";
    public static final String KEY_EYE_CARE_LEVEL = "eye_care_level";
    public static final int MIN_EYE_CARE_LEVEL = 0;
    public static final int MAX_EYE_CARE_LEVEL = 3;
    public static final int DEFAULT_EYE_CARE_LEVEL = 0;

    // بادئات الحقول داخل الملف — تُستخدم أيضًا في clearFor لمسح مفتاح مسلسل واحد
    private static final String P_SPEED = "spd";
    private static final String P_SKIP = "skip";
    private static final String P_SUB = "sub";
    private static final String P_EMB_SUB = "embsub";
    private static final String P_AUDIO = "aud";
    private static final String P_QUALITY = "qlt";
    private static final String P_AUTONEXT = "autonext";
    private static final String P_ASPECT = "aspect";
    private static final String P_OUTRO = "outro";

    /** قيمة محفوظة تعني أن المستخدم أوقف الترجمة المدمجة صراحةً لهذا المسلسل. */
    public static final String EMB_SUB_OFF = "__off__";

    /** مفتاح بديل عند تمرير seriesKey فارغ/null — يبقي القراءة والكتابة متوافقتين. */
    private static final String FALLBACK_KEY = "__default__";

    private static volatile PlaybackPrefs instance;

    private final SharedPreferences sp;

    private PlaybackPrefs(SharedPreferences sp) {
        this.sp = sp;
    }

    /**
     * نسخة واحدة للتطبيق (سياق التطبيق — لا تسريب). إذا لم يتوفر تخزين (ctx = null) نُعيد
     * نسخة صالحة للاستعمال لا تحفظ شيئًا، ولا نخزّنها في الوحدة الثابتة.
     */
    public static PlaybackPrefs get(Context ctx) {
        SharedPreferences p = null;
        try {
            Context app = ctx != null ? ctx.getApplicationContext() : null;
            if (app == null) app = ctx;
            if (app != null) {
                p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            }
        } catch (Exception e) {
            Log.e(TAG, "get: فشل فتح التخزين", e);
        }
        if (p == null) {
            // لا نخزّن نسخة معطوبة — قد يُمرَّر سياق صالح لاحقًا
            return new PlaybackPrefs(null);
        }
        PlaybackPrefs local = instance;
        if (local != null && local.sp == p) return local;
        synchronized (PlaybackPrefs.class) {
            if (instance == null || instance.sp != p) {
                instance = new PlaybackPrefs(p);
            }
            return instance;
        }
    }

    // ------------------------------------------------------------- السرعة

    /** سرعة التشغيل المحفوظة للمسلسل، أو fallback (مقيّدًا) إن لا توجد قيمة. */
    public float speedFor(String seriesKey, float fallback) {
        try {
            if (sp == null) return safeSpeed(fallback);
            return clampSpeed(sp.getFloat(key(P_SPEED, seriesKey), safeSpeed(fallback)));
        } catch (Exception e) {
            Log.e(TAG, "speedFor فشل: " + seriesKey, e);
            return safeSpeed(fallback);
        }
    }

    /** يحفظ سرعة التشغيل بعد تقييدها بين 0.5 و3.0 (قيمة غير منطقية تُتجاهل). */
    public void setSpeedFor(String seriesKey, float speed) {
        try {
            if (sp == null) return;
            if (Float.isNaN(speed) || speed <= 0f) {
                Log.w(TAG, "setSpeedFor: سرعة غير صالحة تُتجاهل: " + speed);
                return;
            }
            sp.edit().putFloat(key(P_SPEED, seriesKey), clampSpeed(speed)).apply();
        } catch (Exception e) {
            Log.e(TAG, "setSpeedFor فشل: " + seriesKey, e);
        }
    }

    // -------------------------------------------------------- تخطي المقدمة

    /** ثواني تخطي المقدمة للمسلسل، أو fallback (مقيّدًا) إن لا توجد قيمة. */
    public int skipIntroSecFor(String seriesKey, int fallback) {
        try {
            if (sp == null) return clampSec(fallback);
            return clampSec(sp.getInt(key(P_SKIP, seriesKey), clampSec(fallback)));
        } catch (Exception e) {
            Log.e(TAG, "skipIntroSecFor فشل: " + seriesKey, e);
            return clampSec(fallback);
        }
    }

    /** يحفظ ثواني تخطي المقدمة بعد تقييدها بين 0 و600. */
    public void setSkipIntroSecFor(String seriesKey, int sec) {
        try {
            if (sp == null) return;
            sp.edit().putInt(key(P_SKIP, seriesKey), clampSec(sec)).apply();
        } catch (Exception e) {
            Log.e(TAG, "setSkipIntroSecFor فشل: " + seriesKey, e);
        }
    }

    // -------------------------------------------------------------- الترجمة

    /** مسار ملف الترجمة المختار للمسلسل — "" إذا لا يوجد (لا يُعيد null أبدًا). */
    public String subtitlePathFor(String seriesKey) {
        try {
            if (sp == null) return "";
            String v = sp.getString(key(P_SUB, seriesKey), "");
            return v == null ? "" : v;
        } catch (Exception e) {
            Log.e(TAG, "subtitlePathFor فشل: " + seriesKey, e);
            return "";
        }
    }

    /** يحفظ مسار الترجمة — قيمة null/فارغة تمسح الاختيار. */
    public void setSubtitlePathFor(String seriesKey, String path) {
        putOrRemove(P_SUB, seriesKey, path);
    }

    /** لغة/حالة مسار الترجمة المدمج المختار (مثل "ar" أو "en|sdh" أو "__off__") — "" إذا لا يوجد. */
    public String embeddedSubTrackFor(String seriesKey) {
        try {
            if (sp == null) return "";
            String v = sp.getString(key(P_EMB_SUB, seriesKey), "");
            return v == null ? "" : v;
        } catch (Exception e) {
            Log.e(TAG, "embeddedSubTrackFor فشل: " + seriesKey, e);
            return "";
        }
    }

    /** يحفظ تفضيل مسار الترجمة المدمج للمسلسل — قيمة null/فارغة تمسح الاختيار. */
    public void setEmbeddedSubTrackFor(String seriesKey, String track) {
        putOrRemove(P_EMB_SUB, seriesKey, track);
    }

    // ------------------------------------------------------------ المسار الصوتي

    /** مفتاح المسار الصوتي المختار (مثل "ar" أو رقم كسلسلة) — "" إذا لا يوجد. */
    public String audioTrackFor(String seriesKey) {
        try {
            if (sp == null) return "";
            String v = sp.getString(key(P_AUDIO, seriesKey), "");
            return v == null ? "" : v;
        } catch (Exception e) {
            Log.e(TAG, "audioTrackFor فشل: " + seriesKey, e);
            return "";
        }
    }

    /** يحفظ المسار الصوتي — قيمة null/فارغة تمسح الاختيار. */
    public void setAudioTrackFor(String seriesKey, String track) {
        putOrRemove(P_AUDIO, seriesKey, track);
    }

    // --------------------------------------------------------------- الجودة

    /** الجودة المختارة للمسلسل (مثل "1080p") — "" إذا لا يوجد. */
    public String qualityFor(String seriesKey) {
        try {
            if (sp == null) return "";
            String v = sp.getString(key(P_QUALITY, seriesKey), "");
            return v == null ? "" : v;
        } catch (Exception e) {
            Log.e(TAG, "qualityFor فشل: " + seriesKey, e);
            return "";
        }
    }

    /** يحفظ الجودة — قيمة null/فارغة تمسح الاختيار. */
    public void setQualityFor(String seriesKey, String quality) {
        putOrRemove(P_QUALITY, seriesKey, quality);
    }

    // ------------------------------------------------------- التشغيل التلقائي

    /** هل يُشغَّل التالي تلقائيًا لهذا المسلسل؟ fallback إن لا توجد قيمة محفوظة. */
    public boolean autoNextFor(String seriesKey, boolean fallback) {
        try {
            if (sp == null) return fallback;
            return sp.getBoolean(key(P_AUTONEXT, seriesKey), fallback);
        } catch (Exception e) {
            Log.e(TAG, "autoNextFor فشل: " + seriesKey, e);
            return fallback;
        }
    }

    /** يحفظ حالة التشغيل التلقائي. */
    public void setAutoNextFor(String seriesKey, boolean on) {
        try {
            if (sp == null) return;
            sp.edit().putBoolean(key(P_AUTONEXT, seriesKey), on).apply();
        } catch (Exception e) {
            Log.e(TAG, "setAutoNextFor فشل: " + seriesKey, e);
        }
    }

    // ----------------------------------------------------------- أبعاد الشاشة

    /** وضع أبعاد الشاشة العام المحفوظ، أو fallback إن لا توجد قيمة. */
    public int aspectMode() {
        try {
            if (sp == null) return DEFAULT_ASPECT;
            return clampAspect(sp.getInt(KEY_ASPECT_RATIO_MODE, DEFAULT_ASPECT));
        } catch (Exception e) {
            Log.e(TAG, "aspectMode فشل", e);
            return DEFAULT_ASPECT;
        }
    }

    /** يحفظ وضع أبعاد الشاشة العام. */
    public void setAspectMode(int mode) {
        try {
            if (sp == null) return;
            sp.edit().putInt(KEY_ASPECT_RATIO_MODE, clampAspect(mode)).apply();
        } catch (Exception e) {
            Log.e(TAG, "setAspectMode فشل", e);
        }
    }

    /** وضع أبعاد الشاشة لمسلسل معين، أو fallback إن لا توجد قيمة. */
    public int aspectModeFor(String seriesKey, int fallback) {
        try {
            if (sp == null) return clampAspect(fallback);
            return clampAspect(sp.getInt(key(P_ASPECT, seriesKey), clampAspect(fallback)));
        } catch (Exception e) {
            Log.e(TAG, "aspectModeFor فشل: " + seriesKey, e);
            return clampAspect(fallback);
        }
    }

    /** يحفظ وضع أبعاد الشاشة لمسلسل ويحدث القيمة العامة بالتوازي. */
    public void setAspectModeFor(String seriesKey, int mode) {
        try {
            if (sp == null) return;
            int clamped = clampAspect(mode);
            sp.edit()
                    .putInt(key(P_ASPECT, seriesKey), clamped)
                    .putInt(KEY_ASPECT_RATIO_MODE, clamped)
                    .apply();
        } catch (Exception e) {
            Log.e(TAG, "setAspectModeFor فشل: " + seriesKey, e);
        }
    }

    public static int clampAspect(int mode) {
        if (mode < ASPECT_FIT || mode > ASPECT_16_9) return DEFAULT_ASPECT;
        return mode;
    }

    // -------------------------------------------------------- تخطي شارة النهاية

    /** عتبة تخطي شارة النهاية العامة (بالثواني، الافتراضي 60). */
    public int outroThresholdSec() {
        try {
            if (sp == null) return DEFAULT_OUTRO_SEC;
            return clampOutroSec(sp.getInt(KEY_OUTRO_THRESHOLD, DEFAULT_OUTRO_SEC));
        } catch (Exception e) {
            Log.e(TAG, "outroThresholdSec فشل", e);
            return DEFAULT_OUTRO_SEC;
        }
    }

    /** حفظ عتبة تخطي شارة النهاية العامة. */
    public void setOutroThresholdSec(int sec) {
        try {
            if (sp == null) return;
            sp.edit().putInt(KEY_OUTRO_THRESHOLD, clampOutroSec(sec)).apply();
        } catch (Exception e) {
            Log.e(TAG, "setOutroThresholdSec فشل", e);
        }
    }

    /** ثواني تخطي شارة النهاية للمسلسل، أو fallback إن لا توجد قيمة. */
    public int skipOutroSecFor(String seriesKey, int fallback) {
        try {
            if (sp == null) return clampOutroSec(fallback);
            return clampOutroSec(sp.getInt(key(P_OUTRO, seriesKey), clampOutroSec(fallback)));
        } catch (Exception e) {
            Log.e(TAG, "skipOutroSecFor فشل: " + seriesKey, e);
            return clampOutroSec(fallback);
        }
    }

    /** يحفظ ثواني تخطي شارة النهاية للمسلسل. */
    public void setSkipOutroSecFor(String seriesKey, int sec) {
        try {
            if (sp == null) return;
            sp.edit().putInt(key(P_OUTRO, seriesKey), clampOutroSec(sec)).apply();
        } catch (Exception e) {
            Log.e(TAG, "setSkipOutroSecFor فشل: " + seriesKey, e);
        }
    }

    public static int clampOutroSec(int sec) {
        if (sec <= 0) return 0;
        if (sec < MIN_OUTRO_SEC) return MIN_OUTRO_SEC;
        if (sec > MAX_OUTRO_SEC) return MAX_OUTRO_SEC;
        return sec;
    }

    // --------------------------------------------------- تخطي الصمت وراحة العين

    /** هل ميزة تخطي الصمت مفعّلة عالمياً؟ */
    public boolean isSkipSilenceEnabled() {
        try {
            if (sp == null) return false;
            return sp.getBoolean(KEY_SKIP_SILENCE, false);
        } catch (Exception e) {
            Log.e(TAG, "isSkipSilenceEnabled فشل", e);
            return false;
        }
    }

    /** يحفظ حالة تخطي الصمت عالمياً. */
    public void setSkipSilenceEnabled(boolean enabled) {
        try {
            if (sp == null) return;
            sp.edit().putBoolean(KEY_SKIP_SILENCE, enabled).apply();
        } catch (Exception e) {
            Log.e(TAG, "setSkipSilenceEnabled فشل", e);
        }
    }

    /** مستوى فلتر راحة العين الليلي (0..3). */
    public int getEyeCareLevel() {
        try {
            if (sp == null) return DEFAULT_EYE_CARE_LEVEL;
            return clampEyeCareLevel(sp.getInt(KEY_EYE_CARE_LEVEL, DEFAULT_EYE_CARE_LEVEL));
        } catch (Exception e) {
            Log.e(TAG, "getEyeCareLevel فشل", e);
            return DEFAULT_EYE_CARE_LEVEL;
        }
    }

    /** يحفظ مستوى فلتر راحة العين الليلي مقيّداً بين 0 و3. */
    public void setEyeCareLevel(int level) {
        try {
            if (sp == null) return;
            sp.edit().putInt(KEY_EYE_CARE_LEVEL, clampEyeCareLevel(level)).apply();
        } catch (Exception e) {
            Log.e(TAG, "setEyeCareLevel فشل", e);
        }
    }

    public static int clampEyeCareLevel(int level) {
        if (level < MIN_EYE_CARE_LEVEL) return MIN_EYE_CARE_LEVEL;
        if (level > MAX_EYE_CARE_LEVEL) return MAX_EYE_CARE_LEVEL;
        return level;
    }

    // ---------------------------------------------------------------- المسح

    /** يمسح كل تفضيلات مسلسل واحد (لا يمس مسلسلًا آخر). */
    public void clearFor(String seriesKey) {
        try {
            if (sp == null) return;
            String k = normKey(seriesKey);
            Set<String> mine = new HashSet<>();
            mine.add(P_SPEED + "|" + k);
            mine.add(P_SKIP + "|" + k);
            mine.add(P_SUB + "|" + k);
            mine.add(P_EMB_SUB + "|" + k);
            mine.add(P_AUDIO + "|" + k);
            mine.add(P_QUALITY + "|" + k);
            mine.add(P_AUTONEXT + "|" + k);
            mine.add(P_ASPECT + "|" + k);
            mine.add(P_OUTRO + "|" + k);

            SharedPreferences.Editor ed = sp.edit();
            boolean any = false;
            for (String existing : sp.getAll().keySet()) {
                if (existing != null && mine.contains(existing)) {
                    ed.remove(existing);
                    any = true;
                }
            }
            if (any) ed.apply();
        } catch (Exception e) {
            Log.e(TAG, "clearFor فشل: " + seriesKey, e);
        }
    }

    /** يمسح كل تفضيلات التشغيل لكل المسلسلات (الملف المعزول فقط). */
    public void clearAll() {
        try {
            if (sp == null) return;
            sp.edit().clear().apply();
        } catch (Exception e) {
            Log.e(TAG, "clearAll فشل", e);
        }
    }

    // -------------------------------------------------------------- أدوات

    /** يحفظ النص أو يمسح المفتاح إذا كانت القيمة null/فارغة. */
    private void putOrRemove(String field, String seriesKey, String value) {
        try {
            if (sp == null) return;
            String k = key(field, seriesKey);
            String v = value == null ? "" : value.trim();
            if (v.isEmpty()) {
                sp.edit().remove(k).apply();
            } else {
                sp.edit().putString(k, v).apply();
            }
        } catch (Exception e) {
            Log.e(TAG, "putOrRemove فشل: " + field, e);
        }
    }

    private static String key(String field, String seriesKey) {
        return field + "|" + normKey(seriesKey);
    }

    /** تطبيع مفتاح المسلسل — فارغ/null يأخذ المفتاح البديل. */
    private static String normKey(String seriesKey) {
        try {
            String k = seriesKey == null ? "" : seriesKey.trim();
            return k.isEmpty() ? FALLBACK_KEY : k;
        } catch (Exception e) {
            return FALLBACK_KEY;
        }
    }

    private static float clampSpeed(float speed) {
        if (Float.isNaN(speed)) return DEFAULT_SPEED;
        if (speed < MIN_SPEED) return MIN_SPEED;
        if (speed > MAX_SPEED) return MAX_SPEED;
        return speed;
    }

    /** fallback صالح دائمًا: NaN/غير موجب → 1.0×، وما عدا ذلك مقيّد بين 0.5 و3.0. */
    private static float safeSpeed(float fallback) {
        if (Float.isNaN(fallback) || fallback <= 0f) return DEFAULT_SPEED;
        return clampSpeed(fallback);
    }

    private static int clampSec(int sec) {
        if (sec < MIN_SKIP_INTRO_SEC) return MIN_SKIP_INTRO_SEC;
        if (sec > MAX_SKIP_INTRO_SEC) return MAX_SKIP_INTRO_SEC;
        return sec;
    }
}
