package com.myplyr.mobile;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * جدولة الفحص اليومي لتنبيهات الحلقات الجديدة (v7.9) — AlarmManager فقط، بلا WorkManager
 * وبلا أي مكتبة جديدة وبلا أي API مدفوع (صفر تكلفة 100%).
 *
 * لماذا لا نستخدم منبّهات دقيقة (setExact / setExactAndAllowWhileIdle):
 * - الفحص اليومي لا يحتاج دقة الدقيقة، واستخدام المنبّهات الدقيقة على Android 12+ (API 31)
 *   يفرض إذن SCHEDULE_EXACT_ALARM وسياسات إضافية في المتجر — كل ذلك نتجنّبه هنا.
 *
 * وضعان للجدولة — استدعِ واحداً فقط ولا تخلط بينهما:
 * - {@link #scheduleDaily(Context)} (المُستحسن): منبّه واحد عبر setAndAllowWhileIdle يعمل داخل
 *   وضع Doze، ويعيد {@link EpisodeAlertReceiver} تسليحه بعد كل فحص (سلسلة يومية). أضمن وصولاً.
 * - {@link #scheduleRepeating(Context)}: setInexactRepeating كل 24 ساعة — أبسط، لكن النظام قد
 *   يؤخّره كثيراً في Doze العميق ويراكمه مع بقية منبّهات النظام.
 *
 * ملاحظات تنفيذية:
 * - كل الدوال هنا آمنة تجاه الأخطاء ولا ترمي استثناءات أبداً، وكلها خفيفة (تفضيلات + AlarmManager)
 *   فلا شبكة ولا I/O ثقيل على الخيط الرئيسي.
 * - لكل جدولة نستخدم PendingIntent واحداً ثابتاً (نفس الطلب ونفس الإجراء)، فيستبدل النظام المنبّه
 *   القديم بدل تراكم منبّهات — لذلك تكرار النداء (مثلاً في كل تشغيل للتطبيق) آمن تماماً.
 * - تخزين الجدولة في ملف تفضيلات مستقل حتى لا نلمس أي schema قائم في التطبيق.
 * - النصوص عربية مضمّنة في الكود ولا نستخدم أي مورد من res/.
 */
public final class AlertScheduler {

    private static final String TAG = "AlertScheduler";

    /** الإجراء الذي يُرسله المنبّه إلى {@link EpisodeAlertReceiver} (نفلتر به ما وصل للمستقبِل). */
    public static final String ACTION_CHECK = "com.myplyr.mobile.action.CHECK_EPISODE_ALERTS";

    /** ملف تفضيلات مستقل للجدولة (لا نلمس تخزين EpisodeAlerts ولا أي تخزين قائم). */
    private static final String PREFS = "myplyr_alert_schedule";
    private static final String KEY_HOUR = "hour_of_day";
    private static final String KEY_MODE = "mode";
    private static final String KEY_NEXT_AT = "next_at";
    private static final String KEY_SCHEDULED = "scheduled";

    /** الوضع الافتراضي: سلسلة setAndAllowWhileIdle (تعمل في Doze). */
    public static final int MODE_CHAIN = 0;
    /** الوضع البديل: setInexactRepeating كل 24 ساعة. */
    public static final int MODE_REPEATING = 1;

    /** ساعة الفحص اليومية الافتراضية (10 صباحاً بتوقيت الجهاز المحلي). */
    public static final int DEFAULT_HOUR = 10;

    /** معرّف طلب المنبّه: ثابت دائماً حتى يُستبدل المنبّه السابق لا أن يتراكم فوقه. */
    private static final int REQUEST_CODE = 7411;

    /** 24 ساعة بالميلي ثانية (لجدولة التكرار). */
    private static final long DAY_MS = 24L * 60L * 60L * 1000L;

    /** إن كانت الساعة المطلوبة قد مرّت قبل أقل من دقيقة نعتبرها «مرّت» ونؤجّل لليوم التالي. */
    private static final long GRACE_MS = 60L * 1000L;

    private AlertScheduler() {
        // أداة ساكنة فقط — لا إنشاء كائنات.
    }

    // ============================ واجهة الجدولة ============================

    /** جدولة الفحص كل يوم بالوضع المُستحسن (سلسلة setAndAllowWhileIdle). آمنة للنداء أكثر من مرة. */
    public static void scheduleDaily(Context ctx) {
        schedule(ctx, MODE_CHAIN);
    }

    /** جدولة الفحص كل يوم عبر setInexactRepeating (لا تستدعِها مع scheduleDaily). */
    public static void scheduleRepeating(Context ctx) {
        schedule(ctx, MODE_REPEATING);
    }

    /**
     * إعادة الجدولة حسب الوضع المحفوظ — تُستخدم من {@link EpisodeAlertReceiver} بعد كل فحص
     * ومن {@link BootReceiver} بعد الإقلاع/التحديث. إن كانت التنبيهات معطّلة تُلغي الجدولة.
     */
    public static void reschedule(Context ctx) {
        try {
            Context app = appCtx(ctx);
            if (app == null) return;
            if (!EpisodeAlerts.isEnabled(app)) {
                cancel(app); // لا منبّه بلا تنبيهات
                return;
            }
            // الوضع الافتراضي عند أول تشغيل = سلسلة allow-while-idle.
            int mode = prefs(app).getInt(KEY_MODE, MODE_CHAIN);
            schedule(app, mode);
        } catch (Throwable t) {
            Log.w(TAG, "reschedule: " + t.getMessage());
        }
    }

    /** إلغاء الجدولة نهائياً (يُستدعى عند تعطيل خيار التنبيهات من الإعدادات). */
    public static void cancel(Context ctx) {
        try {
            Context app = appCtx(ctx);
            if (app == null) return;
            AlarmManager am = alarmManager(app);
            PendingIntent pi = pendingIntent(app);
            if (am != null && pi != null) {
                am.cancel(pi);
            }
            if (pi != null) {
                pi.cancel(); // نحرّر الـ PendingIntent نفسه أيضاً
            }
            prefs(app).edit().putBoolean(KEY_SCHEDULED, false).putLong(KEY_NEXT_AT, 0L).apply();
            Log.i(TAG, "تم إلغاء جدولة الفحص اليومي");
        } catch (Throwable t) {
            Log.w(TAG, "cancel: " + t.getMessage());
        }
    }

    /** هل توجد جدولة مسجّلة؟ (قراءة تفضيلات فقط — لا نستعلم عن المنبّه من النظام). */
    public static boolean isScheduled(Context ctx) {
        try {
            Context app = appCtx(ctx);
            if (app == null) return false;
            return prefs(app).getBoolean(KEY_SCHEDULED, false);
        } catch (Throwable t) {
            Log.w(TAG, "isScheduled: " + t.getMessage());
            return false;
        }
    }

    /** وقت الفحص القادم بالميلي ثانية (0 = لا جدولة). */
    public static long nextRunAt(Context ctx) {
        try {
            Context app = appCtx(ctx);
            if (app == null) return 0L;
            return prefs(app).getLong(KEY_NEXT_AT, 0L);
        } catch (Throwable t) {
            Log.w(TAG, "nextRunAt: " + t.getMessage());
            return 0L;
        }
    }

    /** ساعة الفحص اليومية (0-23). */
    public static int hourOfDay(Context ctx) {
        try {
            Context app = appCtx(ctx);
            if (app == null) return DEFAULT_HOUR;
            int h = prefs(app).getInt(KEY_HOUR, DEFAULT_HOUR);
            return (h < 0 || h > 23) ? DEFAULT_HOUR : h;
        } catch (Throwable t) {
            Log.w(TAG, "hourOfDay: " + t.getMessage());
            return DEFAULT_HOUR;
        }
    }

    /** تغيير ساعة الفحص مع إعادة الجدولة فوراً (قيمة خارج 0-23 تُصحّح للافتراضي). */
    public static void setHourOfDay(Context ctx, int hour) {
        try {
            Context app = appCtx(ctx);
            if (app == null) return;
            int h = (hour < 0 || hour > 23) ? DEFAULT_HOUR : hour;
            prefs(app).edit().putInt(KEY_HOUR, h).apply();
            reschedule(app); // نعيد الجدولة على الساعة الجديدة مباشرة
        } catch (Throwable t) {
            Log.w(TAG, "setHourOfDay: " + t.getMessage());
        }
    }

    // ============================ التنفيذ الداخلي ============================

    private static void schedule(Context ctx, int mode) {
        try {
            Context app = appCtx(ctx);
            if (app == null) return;

            // لا نجدول أبداً والتنبيهات معطّلة — EpisodeAlerts لا يُظهر إشعاراً في هذه الحالة.
            if (!EpisodeAlerts.isEnabled(app)) {
                Log.d(TAG, "التنبيهات معطّلة — لا جدولة");
                cancel(app);
                return;
            }

            AlarmManager am = alarmManager(app);
            if (am == null) {
                Log.w(TAG, "AlarmManager غير متاح — لا جدولة");
                return;
            }

            // نجهّز قناة الإشعارات الآن حتى لا تفشل أول تبليغ لاحقاً (آمن للنداء أكثر من مرة).
            EpisodeAlerts.ensureChannel(app);

            long next = nextTriggerAt(hourOfDay(app));
            PendingIntent pi = pendingIntent(app);
            if (pi == null) {
                Log.w(TAG, "تعذر بناء PendingIntent — لا جدولة");
                return;
            }

            // نفس الـ PendingIntent ⇒ النظام يستبدل المنبّه القديم بالجديد (لا تكرار ولا تسريب).
            if (mode == MODE_REPEATING) {
                am.setInexactRepeating(AlarmManager.RTC_WAKEUP, next, DAY_MS, pi);
            } else {
                // setAndAllowWhileIdle: يعمل داخل Doze، والنظام يجمع المنبّهات غير الدقيقة
                // في نوافذ صيانة (تأخير متوقّع — لا يضر فحصاً يومياً).
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
            }

            prefs(app).edit()
                    .putInt(KEY_MODE, mode)
                    .putBoolean(KEY_SCHEDULED, true)
                    .putLong(KEY_NEXT_AT, next)
                    .apply();
            Log.i(TAG, "تمت الجدولة (وضع=" + mode + ") — الفحص القادم: " + format(next));
        } catch (Throwable t) {
            // فشل الجدولة لا يجب أن يُسقط التطبيق أبداً.
            Log.e(TAG, "schedule failed", t);
        }
    }

    /** أول وقت للساعة المطلوبة: اليوم إن لم تمرّ، وإلا غداً (بتوقيت الجهاز المحلي). */
    private static long nextTriggerAt(int hour) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(System.currentTimeMillis());
        c.set(Calendar.HOUR_OF_DAY, hour);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= System.currentTimeMillis() + GRACE_MS) {
            c.add(Calendar.DAY_OF_YEAR, 1); // مرّت ساعة اليوم ⇒ نؤجّل للغد
        }
        return c.getTimeInMillis();
    }

    private static AlarmManager alarmManager(Context app) {
        try {
            return (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        } catch (Throwable t) {
            Log.w(TAG, "alarmManager: " + t.getMessage());
            return null;
        }
    }

    /** PendingIntent واحد ثابت: نفس الإجراء ونفس معرّف الطلب في كل مرة. */
    private static PendingIntent pendingIntent(Context app) {
        try {
            Intent i = new Intent(app, EpisodeAlertReceiver.class);
            i.setAction(ACTION_CHECK);
            // FLAG_IMMUTABLE إلزامي عملياً من targetSdk 31+ مع PendingIntent لنفس التطبيق.
            return PendingIntent.getBroadcast(app, REQUEST_CODE, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        } catch (Throwable t) {
            Log.w(TAG, "pendingIntent: " + t.getMessage());
            return null;
        }
    }

    private static Context appCtx(Context ctx) {
        try {
            if (ctx == null) return null;
            Context app = ctx.getApplicationContext();
            return (app == null) ? ctx : app;
        } catch (Throwable t) {
            return null;
        }
    }

    private static SharedPreferences prefs(Context app) {
        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** صيغة مقروءة للوقت في السجلات. */
    private static String format(long ms) {
        try {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(ms));
        } catch (Throwable t) {
            return String.valueOf(ms);
        }
    }
}
