package com.myplyr.mobile;

import android.annotation.SuppressLint;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import com.myplyr.mobile.i18n.T;

/**
 * تذكيرات دليل البرامج (EPG) — ملف جديد بالكامل (v7.9).
 *
 * الوظيفة: تذكير المستخدم قبل بداية برنامج بـ«5 دقائق بالضبط» (LEAD_MS) عبر AlarmManager،
 * ثم نشر إشعار يفتح القناة مباشرة عند اللمس.
 *
 * قواعد الالتزام:
 * - لا شبكة إطلاقًا، ولا I/O على خيط الواجهة بشكل حاجب: الجدولة والإلغاء عمليات سريعة
 *   (SharedPreferences.apply + AlarmManager)، والتخزين ملف JSON صغير في SharedPreferences.
 * - لا نعتمد على androidx.preference ولا على أي مكتبة جديدة.
 * - لا نلمس res/values/strings.xml: القيم العربية مكتوبة هنا مباشرة (نفس أسلوب EpisodeAlerts).
 * - الأنيفست يجب أن يسجّل المستقبل: com.myplyr.mobile.EpgReminder$Receiver
 *   (انظر مقتطف الأنيفست المطلوب — بدونه لا يصل الإشعار بعد قتل العملية).
 *
 * آلية الوقت:
 * - وقت التنبيه = startMs - LEAD_MS. لو صار هذا الوقت في الماضي والبرنامج لم يبدأ بعد
 *   (مثال: المستخدم ضغط «تذكير» قبل أقل من 5 دقائق) ⇒ نجدول تنبيهًا فوريًا بعد ~3 ثوانٍ.
 * - لو كان البرنامج قد بدأ/انتهى ⇒ لا جدولة (نرجع false).
 * - الدقة: setExactAndAllowWhileIdle عند توفّر الصلاحية/الإصدار، وإلا setAndAllowWhileIdle
 *   (لا انهيار أبدًا لو لم تُضف SCHEDULE_EXACT_ALARM للأنيفست).
 */
@OptIn(markerClass = UnstableApi.class)
public class EpgReminder {

    private static final String TAG = "EpgReminder";

    /** action البث الذي يصل إلى المستقبل. */
    public static final String ACTION_REMIND = "com.myplyr.mobile.action.EPG_REMIND";
    /** التذكير يسبق بداية البرنامج بهذا القدر: 5 دقائق. */
    public static final long LEAD_MS = 5L * 60L * 1000L;
    /** أقل من هذا القدر قبل البداية ⇒ تنبيه فوري (بدل تخطي التذكير). */
    private static final long IMMEDIATE_MS = 3000L;

    private static final String PREFS = "myplyr_epg_reminders";
    private static final String KEY_ITEMS = "items";

    private static final String CHANNEL_ID = "epg_reminders";
    private static final String CHANNEL_NAME = T.tr("تذكيرات دليل البرامج", "EPG reminders");
    private static final String CHANNEL_DESC = T.tr("تنبيه قبل بداية البرنامج بخمس دقائق", "Alert 5 minutes before a program starts");

    private static final int NOTIF_ID_BASE = 5100;
    private static final String GROUP_KEY = "com.myplyr.mobile.EPG_REMINDERS";

    private static final String EX_KEY = "key";
    private static final String EX_CHANNEL_ID = "channel_id";
    private static final String EX_CHANNEL_NAME = "channel_name";
    private static final String EX_TITLE = "title";
    private static final String EX_STREAM_URL = "stream_url";
    private static final String EX_START_MS = "start_ms";

    private static final int MAX_ITEMS = 200;

    /** ذاكرة مؤقتة للقراءة السريعة من الواجهة (نتفادى تحليل JSON لكل صف في القائمة). */
    private static volatile List<Reminder> cache;

    private EpgReminder() {
    }

    // ====================== النموذج ======================

    /** تذكير واحد: برنامج على قناة. */
    public static class Reminder {
        public String key = "";
        public String channelId = "";
        public String channelName = "";
        public String title = "";
        public String streamUrl = "";
        public long startMs;
        public long endMs;

        /** وقت التنبيه الفعلي (startMs - 5 دقائق). */
        public long triggerMs() {
            return startMs - LEAD_MS;
        }
    }

    // ====================== الواجهة العامة ======================

    /**
     * يضبط تذكيرًا لبرنامج (يستبدل تذكيرًا سابقًا لنفس القناة/نفس وقت البداية).
     *
     * @return true إذا جُدول فعلاً، false لو أن البرنامج بدأ بالفعل أو تعذّرت الجدولة.
     */
    public static boolean set(Context ctx, String channelId, String channelName, String title,
                              long startMs, long endMs, String streamUrl) {
        try {
            Context app = appOf(ctx);
            if (app == null) return false;
            long now = System.currentTimeMillis();
            if (startMs <= now) return false;

            Reminder r = new Reminder();
            r.key = keyOf(channelId, startMs);
            r.channelId = safe(channelId);
            r.channelName = safe(channelName);
            r.title = safe(title).isEmpty() ? T.tr("برنامج", "Program") : safe(title);
            r.streamUrl = safe(streamUrl);
            r.startMs = startMs;
            r.endMs = endMs > startMs ? endMs : (startMs + 60L * 60L * 1000L);

            long trigger = r.triggerMs();
            if (trigger <= now) trigger = now + IMMEDIATE_MS; // أقل من 5 دقائق ⇒ فورًا

            upsert(app, r);
            ensureChannel(app);
            boolean scheduled = scheduleAlarm(app, r, trigger);
            Log.i(TAG, (scheduled ? "جُدول" : "تعذّرت جدولة") + " تذكير: " + r.title + " @ " + r.startMs);
            return scheduled;
        } catch (Throwable t) {
            Log.e(TAG, "set failed", t);
            return false;
        }
    }

    /** هل يوجد تذكير لنفس القناة/وقت البداية؟ */
    public static boolean isSet(Context ctx, String channelId, long startMs) {
        try {
            String key = keyOf(channelId, startMs);
            for (Reminder r : all(appOf(ctx))) {
                if (r.key.equals(key)) return true;
            }
        } catch (Throwable t) {
            Log.w(TAG, "isSet: " + t.getMessage());
        }
        return false;
    }

    /** يلغي تذكيرًا واحدًا (يحذفه من التخزين ويلغي منبّهه). */
    public static synchronized boolean cancel(Context ctx, String channelId, long startMs) {
        try {
            Context app = appOf(ctx);
            if (app == null) return false;
            String key = keyOf(channelId, startMs);
            List<Reminder> list = load(app);
            boolean removed = false;
            for (int i = list.size() - 1; i >= 0; i--) {
                if (list.get(i).key.equals(key)) {
                    Reminder r = list.remove(i);
                    cancelAlarm(app, r);
                    removed = true;
                }
            }
            if (removed) {
                save(app, list);
                cache = null;
            }
            return removed;
        } catch (Throwable t) {
            Log.e(TAG, "cancel failed", t);
            return false;
        }
    }

    /** يلغي كل التذكيرات ويرجع عددها. */
    public static synchronized int cancelAll(Context ctx) {
        try {
            Context app = appOf(ctx);
            if (app == null) return 0;
            List<Reminder> list = load(app);
            for (Reminder r : list) {
                cancelAlarm(app, r);
            }
            save(app, new ArrayList<Reminder>());
            cache = null;
            Log.i(TAG, "أُلغي " + list.size() + " تذكير");
            return list.size();
        } catch (Throwable t) {
            Log.e(TAG, "cancelAll failed", t);
            return 0;
        }
    }

    /** التذكيرات القادمة فقط (مرتبة زمنيًا). */
    public static List<Reminder> pending(Context ctx) {
        List<Reminder> out = new ArrayList<>();
        try {
            long now = System.currentTimeMillis();
            for (Reminder r : all(appOf(ctx))) {
                if (r.startMs > now) out.add(r);
            }
            Collections.sort(out, (a, b) -> Long.compare(a.startMs, b.startMs));
        } catch (Throwable t) {
            Log.w(TAG, "pending: " + t.getMessage());
        }
        return out;
    }

    /** عدد التذكيرات القادمة. */
    public static int pendingCount(Context ctx) {
        return pending(ctx).size();
    }

    /**
     * يعيد جدولة كل التذكيرات القادمة. المنبّهات تُفقد بعد إعادة تشغيل الجهاز أو قتل العملية،
     * فمن المستحسن نداؤها من App.onCreate (اختياري — لا نلمس App.java من هنا).
     */
    public static int rescheduleAll(Context ctx) {
        int n = 0;
        try {
            Context app = appOf(ctx);
            if (app == null) return 0;
            long now = System.currentTimeMillis();
            for (Reminder r : load(app)) {
                if (r.startMs <= now) continue;
                long trigger = Math.max(now + IMMEDIATE_MS, r.triggerMs());
                if (scheduleAlarm(app, r, trigger)) n++;
            }
            Log.i(TAG, "أُعيدت جدولة " + n + " تذكير");
        } catch (Throwable t) {
            Log.e(TAG, "rescheduleAll failed", t);
        }
        return n;
    }

    /** معرّف قناة الإشعارات (للتشخيص/الاختبار). */
    public static String channelId() {
        return CHANNEL_ID;
    }

    /** إنشاء قناة الإشعارات — آمن للنداء أكثر من مرة. */
    public static void ensureChannel(Context ctx) {
        try {
            if (ctx == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
            NotificationManager nm = (NotificationManager) ctx.getApplicationContext()
                    .getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null || nm.getNotificationChannel(CHANNEL_ID) != null) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription(CHANNEL_DESC);
            nm.createNotificationChannel(ch);
        } catch (Throwable t) {
            Log.w(TAG, "ensureChannel: " + t.getMessage());
        }
    }

    // ====================== المنبّه ======================

    /**
     * FLAG_IMMUTABLE متاح من API 23 وminSdk=24، فالفرع الاحتياطي بلا العلم غير قابل للوصول فعليًا
     * على أي جهاز مدعوم — لكن lint يفحص النداء الحرفي داخل catch فيُبلّغ عنه (إيجابية كاذبة).
     */
    @SuppressLint("UnspecifiedImmutableFlag")
    private static boolean scheduleAlarm(Context app, Reminder r, long triggerMs) {
        AlarmManager am = null;
        try {
            am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        } catch (Throwable t) {
            Log.w(TAG, "لا يوجد AlarmManager: " + t.getMessage());
        }
        if (am == null) return false;

        Intent intent = new Intent(app, Receiver.class);
        intent.setAction(ACTION_REMIND);
        intent.putExtra(EX_KEY, r.key);
        intent.putExtra(EX_CHANNEL_ID, r.channelId);
        intent.putExtra(EX_CHANNEL_NAME, r.channelName);
        intent.putExtra(EX_TITLE, r.title);
        intent.putExtra(EX_STREAM_URL, r.streamUrl);
        intent.putExtra(EX_START_MS, r.startMs);

        PendingIntent pi = null;
        try {
            pi = PendingIntent.getBroadcast(app, requestCodeOf(r.key), intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        } catch (Throwable t) {
            // إصدارات قديمة لا تعرف FLAG_IMMUTABLE — نحاول مرة أخرى بدونه
            try {
                pi = PendingIntent.getBroadcast(app, requestCodeOf(r.key), intent, PendingIntent.FLAG_UPDATE_CURRENT);
            } catch (Throwable t2) {
                Log.e(TAG, "تعذّر بناء PendingIntent", t2);
            }
        }
        if (pi == null) return false;

        boolean exact = true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                exact = am.canScheduleExactAlarms();
            } catch (Throwable t) {
                exact = false;
            }
        }
        try {
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi);
            }
            return true;
        } catch (SecurityException se) {
            // بلا صلاحية SCHEDULE_EXACT_ALARM: نكمل بمنبّه غير دقيق بدل الانهيار
            Log.w(TAG, "لا صلاحية للمنبّه الدقيق ⇒ نستخدم غير الدقيق");
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi);
                return true;
            } catch (Throwable t) {
                Log.e(TAG, "تعذّرت الجدولة", t);
                return false;
            }
        } catch (Throwable t) {
            Log.e(TAG, "تعذّرت الجدولة", t);
            return false;
        }
    }

    /** نفس سبب scheduleAlarm: الفرع الاحتياطي غير قابل للوصول على minSdk=24 (FLAG_IMMUTABLE من API 23). */
    @SuppressLint("UnspecifiedImmutableFlag")
    private static void cancelAlarm(Context app, Reminder r) {
        try {
            AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent intent = new Intent(app, Receiver.class);
            intent.setAction(ACTION_REMIND);
            PendingIntent pi = null;
            try {
                pi = PendingIntent.getBroadcast(app, requestCodeOf(r.key), intent,
                        PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
            } catch (Throwable t) {
                pi = PendingIntent.getBroadcast(app, requestCodeOf(r.key), intent, PendingIntent.FLAG_NO_CREATE);
            }
            if (pi != null) {
                am.cancel(pi);
                pi.cancel();
            }
        } catch (Throwable t) {
            Log.w(TAG, "cancelAlarm: " + t.getMessage());
        }
    }

    private static int requestCodeOf(String key) {
        if (key == null) key = "";
        return key.hashCode() & 0x7fffffff;
    }

    // ====================== المستقبل (يُسجَّل في الأنيفست) ======================

    /**
     * مستقبل المنبّه: يعرض إشعار «بعد 5 دقائق يبدأ …» ويفتح القناة عند اللمس.
     * اسمه في الأنيفست: com.myplyr.mobile.EpgReminder$Receiver
     */
    public static class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            try {
                if (context == null || intent == null) return;
                Context app = context.getApplicationContext();
                String action = intent.getAction();

                if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                        || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
                    // اختياري: يحتاج RECEIVE_BOOT_COMPLETED في الأنيفست
                    rescheduleAll(app);
                    return;
                }
                if (app == null || !ACTION_REMIND.equals(action)) return;

                String key = intent.getStringExtra(EX_KEY);
                String channelId = safe(intent.getStringExtra(EX_CHANNEL_ID));
                String channelName = safe(intent.getStringExtra(EX_CHANNEL_NAME));
                String title = safe(intent.getStringExtra(EX_TITLE));
                String streamUrl = safe(intent.getStringExtra(EX_STREAM_URL));
                long startMs = intent.getLongExtra(EX_START_MS, 0L);

                // التذكير انطلق ⇒ نحذفه من التخزين حتى لا يتكرر
                removeByKey(app, key, channelId, startMs);

                notifyNow(app, key, channelName, title, streamUrl, startMs);
            } catch (Throwable t) {
                Log.e(TAG, "onReceive failed", t);
            }
        }
    }

    private static void notifyNow(Context app, String key, String channelName, String title,
                                  String streamUrl, long startMs) {
        try {
            boolean allowed = true;
            try {
                allowed = NotificationManagerCompat.from(app).areNotificationsEnabled();
            } catch (Throwable ignored) {
            }
            if (!allowed) {
                Log.w(TAG, "الإشعارات معطّلة على مستوى النظام — تجاهلنا التذكير");
                return;
            }
            ensureChannel(app);
            NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            String head = title.isEmpty() ? T.tr("برنامج", "Program") : title;
            String body = (channelName.isEmpty() ? T.tr("قناة", "Channel") : channelName) + T.tr(" • يبدأ ", " • starts ") + fmtTime(startMs);

            int id = NOTIF_ID_BASE + (((key == null ? "" : key).hashCode() & 0x7fffffff) % 400);
            Notification n = new NotificationCompat.Builder(app, CHANNEL_ID)
                    .setContentTitle(T.tr("بعد 5 دقائق: ", "In 5 minutes: ") + head)
                    .setContentText(body)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .setGroup(GROUP_KEY)
                    .setContentIntent(contentIntent(app, streamUrl, channelName, key))
                    .build();
            nm.notify(id, n);
            Log.i(TAG, "أُرسل تذكير: " + head + " (" + body + ")");
        } catch (Throwable t) {
            Log.e(TAG, "notifyNow failed", t);
        }
    }

    private static PendingIntent contentIntent(Context app, String streamUrl, String channelName, String key) {
        try {
            Intent open;
            if (!streamUrl.isEmpty()) {
                open = new Intent(app, PlayerActivity.class);
                open.putExtra("url", streamUrl);
                open.putExtra("name", channelName);
            } else {
                open = new Intent(app, MainActivity.class);
            }
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int code = 6000 + (((key == null ? "" : key).hashCode() & 0x7fffffff) % 400);
            return PendingIntent.getActivity(app, code, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        } catch (Throwable t) {
            Log.w(TAG, "contentIntent: " + t.getMessage());
            return null;
        }
    }

    // ====================== التخزين ======================

    private static synchronized List<Reminder> all(Context app) {
        List<Reminder> local = cache;
        if (local == null) {
            local = load(app);
            cache = local;
        }
        return new ArrayList<>(local);
    }

    private static synchronized List<Reminder> load(Context app) {
        List<Reminder> list = new ArrayList<>();
        if (app == null) return list;
        try {
            SharedPreferences sp = prefs(app);
            String raw = sp.getString(KEY_ITEMS, "[]");
            JSONArray arr = new JSONArray(raw == null ? "[]" : raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Reminder r = new Reminder();
                r.key = safe(o.optString("key", ""));
                r.channelId = safe(o.optString("channel_id", ""));
                r.channelName = safe(o.optString("channel_name", ""));
                r.title = safe(o.optString("title", ""));
                r.streamUrl = safe(o.optString("stream_url", ""));
                r.startMs = o.optLong("start_ms", 0L);
                r.endMs = o.optLong("end_ms", 0L);
                if (r.startMs <= 0L) continue;
                if (r.key.isEmpty()) r.key = keyOf(r.channelId, r.startMs);
                list.add(r);
            }
        } catch (Throwable t) {
            Log.w(TAG, "load: " + t.getMessage());
        }
        return list;
    }

    private static synchronized void save(Context app, List<Reminder> list) {
        try {
            JSONArray arr = new JSONArray();
            if (list != null) {
                for (int i = 0; i < list.size(); i++) {
                    Reminder r = list.get(i);
                    if (r == null) continue;
                    JSONObject o = new JSONObject();
                    o.put("key", safe(r.key));
                    o.put("channel_id", safe(r.channelId));
                    o.put("channel_name", safe(r.channelName));
                    o.put("title", safe(r.title));
                    o.put("stream_url", safe(r.streamUrl));
                    o.put("start_ms", r.startMs);
                    o.put("end_ms", r.endMs);
                    arr.put(o);
                    if (arr.length() >= MAX_ITEMS) break;
                }
            }
            prefs(app).edit().putString(KEY_ITEMS, arr.toString()).apply();
        } catch (Throwable t) {
            Log.w(TAG, "save: " + t.getMessage());
        }
    }

    /** إضافة/استبدال تذكير + تنظيف المنتهي (نحفظ بحد أقصى MAX_ITEMS). */
    private static synchronized void upsert(Context app, Reminder r) {
        List<Reminder> list = load(app);
        long now = System.currentTimeMillis();
        List<Reminder> out = new ArrayList<>();
        for (Reminder old : list) {
            if (old.endMs > 0L && old.endMs < now) continue;   // انتهى
            if (old.key.equals(r.key)) continue;               // نستبدله بالجديد
            out.add(old);
        }
        out.add(r);
        save(app, out);
        cache = out;
    }

    private static synchronized void removeByKey(Context app, String key, String channelId, long startMs) {
        try {
            String k = safe(key);
            if (k.isEmpty()) k = keyOf(channelId, startMs);
            List<Reminder> list = load(app);
            List<Reminder> out = new ArrayList<>();
            for (Reminder r : list) {
                if (r.key.equals(k)) continue;
                out.add(r);
            }
            save(app, out);
            cache = null;
        } catch (Throwable t) {
            Log.w(TAG, "removeByKey: " + t.getMessage());
        }
    }

    // ====================== أدوات ======================

    private static SharedPreferences prefs(Context app) {
        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static Context appOf(Context ctx) {
        try {
            return ctx == null ? null : ctx.getApplicationContext();
        } catch (Throwable t) {
            return null;
        }
    }

    /** مفتاح ثابت للتذكير = معرّف القناة + وقت البداية. */
    public static String keyOf(String channelId, long startMs) {
        return safe(channelId) + "@" + startMs;
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }

    private static String fmtTime(long ms) {
        try {
            if (ms <= 0L) return "--:--";
            return new SimpleDateFormat("HH:mm", Locale.US).format(new Date(ms));
        } catch (Throwable t) {
            return "--:--";
        }
    }
}
