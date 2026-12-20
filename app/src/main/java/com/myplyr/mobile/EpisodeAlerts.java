package com.myplyr.mobile;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import com.myplyr.mobile.i18n.T;

/**
 * تنبيهات الحلقات الجديدة (v7.9).
 *
 * يفحص عناوين «مسلسلاتي» على TVmaze المجاني (https://api.tvmaze.com) ويعرض إشعاراً
 * عند نزول/بثّ حلقة جديدة. الفحص كله يجري على خيط خلفي داخلي — لا شبكة ولا I/O على خيط
 * الواجهة، ولا حجب للمستدعي أبداً (checkNow تُعيد فوراً والنتيجة تأتي عبر Callback).
 *
 * ملاحظات مهمة:
 * - هذا الملف لا يستدعي AlarmManager ولا يسجّل أي BroadcastReceiver: الجدولة مسؤولية
 *   الأب (الأنيفست/أي جدولة). هنا فقط «افحص الآن» + دوال الحالة (enabled/lastCheck).
 * - لا موارد res/ ولا سلاسل من strings.xml (وكلاء آخرون يعملون عليها بالتوازي)،
 *   لذلك قناة الإشعارات والنصوص العربية مكتوبة هنا مباشرة، وأيقونة الإشعار من موارد
 *   النظام الآمنة (android.R.drawable.ic_dialog_info) فلا نعتمد على R.drawable.
 * - لا تُعرض أي إشعارات إطلاقاً إذا كان الخيار غير مفعّل (isEnabled == false).
 */
public class EpisodeAlerts {

    private static final String TAG = "EpisodeAlerts";

    /** تخزين مستقل تماماً حتى لا نلمس أي schema قائم (LinkStore/HistoryStore/SeriesPrefs). */
    private static final String PREFS = "myplyr_episode_alerts";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_LAST_CHECK = "last_check_at";
    private static final String KEY_LAST_NEW_COUNT = "last_new_count";
    /** لكل عنوان: بصمة آخر حلقة أُبلغ عنها = airdate + season×number */
    private static final String KEY_TITLE_PREFIX = "ep_";

    /** معرّف قناة الإشعارات (يفتحها ensureChannel). */
    private static final String CHANNEL_ID = "episode_alerts";
    private static final String CHANNEL_NAME = T.tr("حلقات جديدة", "New episodes");
    private static final String CHANNEL_DESC = T.tr("إشعار عند نزول حلقة جديدة لمسلسلاتك", "Notify me when a new episode of my series airs");

    private static final String TVMAZE_SEARCH = "https://api.tvmaze.com/singlesearch/shows?q=";
    private static final String USER_AGENT = "MyPlyr/7.9 (Android)";
    private static final int TIMEOUT_MS = 8000;          // connect + read
    private static final int MAX_TITLES = 40;            // حد أقصى للعناوين في الفحص الواحد
    private static final int MAX_NOTIFS = 5;             // حد أقصى للإشعارات في الفحص الواحد
    private static final int THROTTLE_MS = 300;          // تهدئة بين طلبات TVmaze

    private static final int NOTIF_ID_BASE = 4200;
    private static final int NOTIF_ID_SUMMARY = 4199;
    private static final String GROUP_KEY = "com.myplyr.mobile.EPISODE_ALERTS";

    /** خيط خلفي واحد فقط: لا يتزاحم فحصان، ولا نلمس الواجهة. */
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "episode-alerts");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** يمنع تشغيل فحصين متوازيين (خصوصاً لو الأب استدعى checkNow من مكانين). */
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);

    public interface Callback {
        /** يعمل على الخيط الرئيسي. error = null عند النجاح. */
        void done(int newEpisodes, int checkedSeries, String error);
    }

    // ============================ الواجهة العامة ============================

    /**
     * تشغيل الفحص على خيط خلفي داخلي ولا تحجب المستدعي أبداً.
     *
     * @param seriesTitles عناوين «مسلسلاتي» (يُهمل ما بعد 40 عنواناً في الفحص الواحد).
     */
    public static void checkNow(Context ctx, java.util.List<String> seriesTitles, Callback cb) {
        Context app;
        try {
            app = (ctx == null) ? null : ctx.getApplicationContext();
        } catch (Throwable t) {
            app = null;
        }
        if (app == null) {
            postDone(cb, 0, 0, T.tr("سياق غير صالح", "Invalid context"));
            return;
        }
        final Context appCtx = app;

        if (!RUNNING.compareAndSet(false, true)) {
            postDone(cb, 0, 0, T.tr("فحص قيد التنفيذ", "A check is already running"));
            return;
        }

        final List<String> titles;
        try {
            titles = normalizeTitles(seriesTitles);
        } catch (Throwable t) {
            RUNNING.set(false);
            postDone(cb, 0, 0, T.tr("قائمة عناوين غير صالحة", "Invalid list of titles"));
            return;
        }

        try {
            EXECUTOR.execute(() -> {
                int checked = 0;
                int newCount = 0;
                String error = null;
                try {
                    // كل القراءة/الشبكة هنا على الخيط الخلفي — ولا شيء منها على خيط الواجهة.
                    Result r = runCheck(appCtx, titles);
                    checked = r.checked;
                    newCount = r.newCount;
                    error = r.error;
                } catch (Throwable t) {
                    error = T.tr("خطأ غير متوقع: ", "Unexpected error: ") + t.getClass().getSimpleName();
                    Log.e(TAG, "checkNow failed", t);
                } finally {
                    saveLastState(appCtx, newCount);
                    RUNNING.set(false);
                }
                final int fChecked = checked;
                final int fNew = newCount;
                final String fErr = error;
                // الإشعارات ثم الرد — كلاهما على الخيط الرئيسي بنفس الترتيب.
                postDone(cb, fNew, fChecked, fErr);
            });
        } catch (Throwable t) {
            RUNNING.set(false);
            Log.e(TAG, "cannot start check thread", t);
            postDone(cb, 0, 0, T.tr("تعذر بدء الفحص", "Could not start the check"));
        }
    }

    /** هل التنبيهات مفعّلة من الإعدادات؟ (مفعّلة افتراضياً مثل باقي مزايا التشغيل — تُعطّل من الإعدادات). */
    public static boolean isEnabled(Context ctx) {
        try {
            return prefs(ctx).getBoolean(KEY_ENABLED, true);
        } catch (Throwable t) {
            Log.w(TAG, "isEnabled: " + t.getMessage());
            return false;
        }
    }

    /** تفعيل/تعطيل التنبيهات (يفتح قناة الإشعارات عند التفعيل). */
    public static void setEnabled(Context ctx, boolean on) {
        try {
            prefs(ctx).edit().putBoolean(KEY_ENABLED, on).apply();
            if (on) {
                ensureChannel(ctx);
            }
        } catch (Throwable t) {
            Log.w(TAG, "setEnabled: " + t.getMessage());
        }
    }

    /** وقت آخر فحص (ميلي ثانية، 0 = لم يُفحص بعد). */
    public static long lastCheckAt(Context ctx) {
        try {
            return prefs(ctx).getLong(KEY_LAST_CHECK, 0L);
        } catch (Throwable t) {
            Log.w(TAG, "lastCheckAt: " + t.getMessage());
            return 0L;
        }
    }

    /** عدد الحلقات الجديدة التي أُبلغ عنها في آخر فحص. */
    public static int lastNewCount(Context ctx) {
        try {
            return prefs(ctx).getInt(KEY_LAST_NEW_COUNT, 0);
        } catch (Throwable t) {
            Log.w(TAG, "lastNewCount: " + t.getMessage());
            return 0;
        }
    }

    /** معرّف قناة الإشعارات. */
    public static String channelId() {
        return CHANNEL_ID;
    }

    /** إنشاء قناة الإشعارات (آمن للنداء أكثر من مرة). */
    public static void ensureChannel(Context ctx) {
        try {
            if (ctx == null) return;
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return; // السلسلة نفسها تُستخدم قبل O
            NotificationManager nm = (NotificationManager) ctx.getApplicationContext()
                    .getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return;

            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription(CHANNEL_DESC);
            nm.createNotificationChannel(channel);
            Log.d(TAG, "notification channel created: " + CHANNEL_ID);
        } catch (Throwable t) {
            Log.w(TAG, "ensureChannel: " + t.getMessage());
        }
    }

    // ============================ منطق الفحص ============================

    private static final class Result {
        int checked;
        int newCount;
        String error;
    }

    private static final class NewEpisode {
        String title;
        int season;
        int number;
        String name;
        String airdate;
    }

    private static Result runCheck(Context appCtx, List<String> titles) {
        Result r = new Result();
        if (titles.isEmpty()) {
            r.error = null;
            return r;
        }

        SharedPreferences sp;
        try {
            sp = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        } catch (Throwable t) {
            r.error = T.tr("تعذر فتح التخزين", "Could not open storage");
            Log.e(TAG, "prefs open failed", t);
            return r;
        }

        // نتحقق من التفعيل داخل الخيط الخلفي أيضاً: setEnabled قد تُغيّر بين النداء والتنفيذ.
        if (!sp.getBoolean(KEY_ENABLED, true)) {
            Log.d(TAG, "check skipped: alerts disabled");
            return r;
        }

        ensureChannel(appCtx);

        List<NewEpisode> fresh = new ArrayList<>();
        int failures = 0;
        int okResponses = 0;

        for (int i = 0; i < titles.size(); i++) {
            if (Thread.currentThread().isInterrupted()) break;
            if (i > 0) {
                try {
                    Thread.sleep(THROTTLE_MS); // تهدئة بين الطلبات (TVmaze مجاني — نحترم الخدمة)
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }

            String title = titles.get(i);
            r.checked++;

            JSONObject show = null;
            try {
                show = fetchShow(title);
            } catch (Throwable t) {
                failures++;
                Log.w(TAG, "TVmaze request failed for '" + title + "': " + t.getMessage());
            }
            if (show == null) continue;
            okResponses++;

            try {
                // v7.18.0: الأفضلية لآخر حلقة عُرضت (previousepisode). «nextepisode» حلقة مستقبلية
                // دائماً، وكان الشرط أدناه (airEpochMs > now ⇒ تجاهل) يمنع أي إشعار عملياً.
                JSONObject shownEpisode = previousEpisode(show);
                boolean fromPrevious = shownEpisode != null;
                JSONObject next = fromPrevious ? shownEpisode : nextEpisode(show);
                if (next == null) continue; // لا حلقة معلنة لهذا المسلسل

                int season = next.optInt("season", 0);
                int number = next.optInt("number", 0);
                if (season <= 0 || number <= 0) continue;

                String airdate = safeStr(next, "airdate");
                if (airdate.isEmpty()) continue; // بلا تاريخ لا نستطيع تحديد هل نزلت فعلاً

                long airEpochMs = episodeAirMs(next, airdate);
                if (airEpochMs <= 0) continue;

                String fp = fingerprint(airdate, season, number);
                String storedKey = KEY_TITLE_PREFIX + storageKey(title);
                String stored = sp.getString(storedKey, "");

                // البصمة نفسها = بلّغنا سابقاً ⇒ لا تكرار لنفس الحلقة.
                if (fp.equals(stored)) continue;

                // حلقة قادمة لم تُبَثّ بعد ⇒ لا إشعار الآن (تُغطّى عند الفحص التالي)
                if (airEpochMs > System.currentTimeMillis()) continue;
                // v7.18.0: لا ننبّه على حلقة قديمة جداً (أكثر من 30 يوماً) عند أول تشغيل
                if (fromPrevious && System.currentTimeMillis() - airEpochMs > 30L * 24L * 60L * 60L * 1000L) continue;

                // بثّت فعلاً وبصمتها غير مسجّلة ⇒ هذه حلقة جديدة للمستخدم.
                NewEpisode ne = new NewEpisode();
                ne.title = title;
                ne.season = season;
                ne.number = number;
                ne.name = safeStr(next, "name");
                ne.airdate = airdate;
                fresh.add(ne);

                // نسجّل البصمة فوراً حتى لا يتكرر الإشعار لو تكرر الفحص.
                sp.edit().putString(storedKey, fp).apply();
            } catch (Throwable t) {
                Log.w(TAG, "parse failed for '" + title + "': " + t.getMessage());
            }
        }

        r.newCount = fresh.size();
        if (fresh.size() > 0 && sp.getBoolean(KEY_ENABLED, true)) {
            postNotifications(appCtx, fresh);
        }
        if (okResponses == 0 && failures > 0) {
            r.error = T.tr("تعذر الوصول إلى TVmaze", "Could not reach TVmaze");
        }
        Log.i(TAG, "check done: checked=" + r.checked + " new=" + r.newCount
                + " failures=" + failures + " error=" + r.error);
        return r;
    }

    /** GET /singlesearch/shows?q=…&embed=nextepisode — الاتصال يُغلق دائماً في finally. */
    private static JSONObject fetchShow(String title) throws Exception {
        HttpURLConnection conn = null;
        InputStream is = null;
        try {
            String urlStr = TVMAZE_SEARCH
                    + URLEncoder.encode(cleanQuery(title), "UTF-8")
                    // v7.18.0: نطلب أيضاً previousepisode — «nextepisode» يعيد دائماً الحلقة القادمة
                    // في المستقبل، فكان فلتر «لم تُبَثّ بعد» يمنع الإشعار إلى الأبد.
                    + "&embed[]=nextepisode&embed[]=previousepisode";
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept", "application/json");
            conn.setInstanceFollowRedirects(true);

            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                // 404 شائع حين لا يعرف TVmaze المسلسل — ليس خطأ نُسجّله ضد المستخدم.
                if (code != 404) {
                    Log.d(TAG, "HTTP " + code + " for '" + title + "'");
                }
                return null;
            }

            is = conn.getInputStream();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int read;
            int total = 0;
            while ((read = is.read(buf)) != -1) {
                baos.write(buf, 0, read);
                total += read;
                if (total > 512 * 1024) break; // سقف أمان
            }
            return new JSONObject(baos.toString("UTF-8"));
        } finally {
            try {
                if (is != null) is.close();
            } catch (Exception ignored) {
            }
            try {
                if (conn != null) conn.disconnect();
            } catch (Exception ignored) {
            }
        }
    }

    private static JSONObject nextEpisode(JSONObject show) {
        JSONObject embedded = show.optJSONObject("_embedded");
        if (embedded == null) return null;
        return embedded.optJSONObject("nextepisode");
    }

    /** v7.18.0: آخر حلقة عُرضت فعلاً (TVmaze: _embedded.previousepisode). */
    private static JSONObject previousEpisode(JSONObject show) {
        JSONObject embedded = show.optJSONObject("_embedded");
        if (embedded == null) return null;
        return embedded.optJSONObject("previousepisode");
    }

    /** بصمة الحلقة = airdate + season×number (كما في المتطلب: تمنع تكرار الإشعار). */
    private static String fingerprint(String airdate, int season, int number) {
        return airdate + "|S" + season + "E" + number;
    }

    /** org.json تُعيد السلسلة "null" لقيم JSONObject.NULL — نقطعها هنا. */
    private static String safeStr(JSONObject o, String key) {
        try {
            String v = o.optString(key, "");
            if (v == null) return "";
            v = v.trim();
            if (v.isEmpty() || "null".equalsIgnoreCase(v)) return "";
            return v;
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * وقت بثّ الحلقة بالميلي ثانية: airstimestamp (ثواني) إن وُجد، ثم airstamp (ISO 8601)،
     * ثم airdate (yyyy-MM-dd على UTC). ملاحظة: embed=nextepisode يعيد airstamp وليس airstimestamp.
     */
    private static long episodeAirMs(JSONObject ep, String airdate) {
        try {
            long ts = ep.optLong("airtimestamp", 0L);
            if (ts > 0) return ts * 1000L;
            String stamp = safeStr(ep, "airstamp");
            if (!stamp.isEmpty()) {
                long ms = parseStamp(stamp);
                if (ms > 0) return ms;
            }
        } catch (Throwable ignored) {
        }
        return parseAirdate(airdate);
    }

    /** تحويل airstamp (مثال: 2026-09-27T20:00:00+00:00) إلى ميلي ثانية. */
    private static long parseStamp(String stamp) {
        String[] patterns = {"yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ssZ", "yyyy-MM-dd'T'HH:mm:ss"};
        for (String p : patterns) {
            try {
                SimpleDateFormat fmt = new SimpleDateFormat(p, Locale.US);
                fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = fmt.parse(stamp);
                if (d != null) return d.getTime();
            } catch (Throwable ignored) {
            }
        }
        return 0L;
    }

    /** تحويل airdate (yyyy-MM-dd) إلى ميلي ثانية (UTC) حين لا يوجد airstimestamp. */
    private static long parseAirdate(String airdate) {
        try {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d = fmt.parse(airdate);
            return (d == null) ? 0L : d.getTime();
        } catch (Throwable t) {
            return 0L;
        }
    }

    /** عنوان البحث: نشيل الموسم/الحلقة/الجودة/السنة قبل ما نسأل TVmaze (نفس أسلوب PosterResolver). */
    private static String cleanQuery(String title) {
        String q = (title == null) ? "" : title.trim();
        try {
            q = q.replaceAll("(?i)\\b(s\\d{1,2}\\s*e\\d{1,3}|season\\s*\\d+|الموسم\\s*\\S+|الحلقة\\s*\\d+|حلقة\\s*\\d+)\\b", " ");
            q = q.replaceAll("(?i)\\b(1080p|720p|480p|4k|2160p|web[-._]?dl|bluray|hdtv|x264|x265|hevc|aac|dts)\\b", " ");
            q = q.replaceAll("\\((\\d{4})\\)", " ");
            q = q.replaceAll("[\\[\\](){}]", " ");
            q = q.replaceAll("\\s+", " ").trim();
        } catch (Throwable ignored) {
        }
        return q.isEmpty() ? ((title == null) ? "" : title.trim()) : q;
    }

    /** مفتاح تخزين ثابت للعنوان (حروف صغيرة + مسافات مفردة) حتى لا تنكسر البصمة بين الجلسات. */
    private static String storageKey(String title) {
        String k = (title == null) ? "" : title.trim().toLowerCase(Locale.ROOT);
        k = k.replaceAll("\\s+", " ");
        return k;
    }

    /** تنظيف القائمة: بلا فراغات/تكرار، وبحد أقصى 40 عنواناً في الفحص الواحد. */
    private static List<String> normalizeTitles(List<String> src) {
        List<String> out = new ArrayList<>();
        if (src == null) return out;
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (String t : src) {
            if (t == null) continue;
            String title = t.trim();
            if (title.isEmpty()) continue;
            String key = storageKey(title);
            if (key.isEmpty() || seen.containsKey(key)) continue;
            seen.put(key, Boolean.TRUE);
            out.add(title);
            if (out.size() >= MAX_TITLES) break; // لا نُثقل TVmaze: 40 عنواناً كحد أقصى
        }
        return out;
    }

    // ============================ الإشعارات ============================

    /** إشعار لكل عنوان بحد أقصى 5 إشعارات، وإشعار مجمّع واحد عند وجود أكثر من حلقة جديدة. */
    private static void postNotifications(Context appCtx, List<NewEpisode> fresh) {
        try {
            if (notificationsBlocked(appCtx)) {
                Log.d(TAG, "notifications disabled at system level — skip");
                return;
            }
            ensureChannel(appCtx);
            NotificationManager nm = (NotificationManager) appCtx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            int limit = Math.min(fresh.size(), MAX_NOTIFS);
            for (int i = 0; i < limit; i++) {
                NewEpisode e = fresh.get(i);
                Notification n = buildNotification(appCtx, e, fresh.size() > 1);
                int id = NOTIF_ID_BASE + ((storageKey(e.title).hashCode() & 0x7fffffff) % 500);
                nm.notify(id, n);
            }

            if (fresh.size() > 1) {
                nm.notify(NOTIF_ID_SUMMARY, buildSummary(appCtx, fresh, limit));
            }
            Log.i(TAG, "posted " + limit + " episode notification(s), total new=" + fresh.size());
        } catch (Throwable t) {
            // فشل الإشعار لا يجب أن يُسقط التطبيق أبداً.
            Log.e(TAG, "postNotifications failed", t);
        }
    }

    private static boolean notificationsBlocked(Context appCtx) {
        try {
            return !NotificationManagerCompat.from(appCtx).areNotificationsEnabled();
        } catch (Throwable t) {
            return false; // لا نمنع الإشعار بسبب فشل الفحص نفسه
        }
    }

    private static Notification buildNotification(Context appCtx, NewEpisode e, boolean grouped) {
        NotificationCompat.Builder b = new NotificationCompat.Builder(appCtx, CHANNEL_ID)
                .setContentTitle(T.tr("حلقة جديدة: ", "New episode: ") + e.title)
                .setContentText(formatEpisode(e))
                .setSmallIcon(android.R.drawable.ic_dialog_info) // مورد نظام آمن (لا نلمس res/)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(contentIntent(appCtx));
        if (grouped) {
            // أكثر من حلقة في الفحص ⇒ إشعارات مجموعة + ملخّص واحد.
            b.setGroup(GROUP_KEY).setGroupSummary(false);
        }
        return b.build();
    }

    private static Notification buildSummary(Context appCtx, List<NewEpisode> fresh, int limit) {
        NotificationCompat.InboxStyle style = new NotificationCompat.InboxStyle();
        for (int i = 0; i < limit; i++) {
            NewEpisode e = fresh.get(i);
            style.addLine(e.title + " — " + formatEpisode(e));
        }
        if (fresh.size() > limit) {
            style.addLine("+" + (fresh.size() - limit) + T.tr(" حلقات أخرى", " more episodes"));
        }
        return new NotificationCompat.Builder(appCtx, CHANNEL_ID)
                .setContentTitle(T.tr("حلقات جديدة: ", "New episodes: ") + fresh.size())
                .setContentText(T.tr("مسلسلاتك فيها حلقات نزلت حديثاً", "Your series have newly aired episodes"))
                .setStyle(style)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setGroup(GROUP_KEY)
                .setGroupSummary(true)
                .setContentIntent(contentIntent(appCtx))
                .build();
    }

    /** نص الحلقة: «S02E05 — اسم الحلقة». */
    private static String formatEpisode(NewEpisode e) {
        String code = String.format(Locale.US, "S%02dE%02d", e.season, e.number);
        String name = (e.name == null) ? "" : e.name.trim();
        return name.isEmpty() ? code : (code + " — " + name);
    }

    private static PendingIntent contentIntent(Context appCtx) {
        try {
            Intent intent = new Intent(appCtx, MainActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            return PendingIntent.getActivity(appCtx, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        } catch (Throwable t) {
            Log.w(TAG, "contentIntent: " + t.getMessage());
            return null;
        }
    }

    // ============================ أدوات ============================

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void saveLastState(Context ctx, int newCount) {
        try {
            prefs(ctx).edit()
                    .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
                    .putInt(KEY_LAST_NEW_COUNT, newCount)
                    .apply();
        } catch (Throwable t) {
            Log.w(TAG, "saveLastState: " + t.getMessage());
        }
    }

    private static void postDone(final Callback cb, final int newEpisodes, final int checkedSeries, final String error) {
        if (cb == null) return;
        try {
            MAIN.post(() -> {
                try {
                    cb.done(newEpisodes, checkedSeries, error);
                } catch (Throwable t) {
                    Log.w(TAG, "callback threw: " + t.getMessage());
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "postDone: " + t.getMessage());
        }
    }
}
