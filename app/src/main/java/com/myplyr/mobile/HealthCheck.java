package com.myplyr.mobile;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.myplyr.mobile.i18n.T;

/**
 * فحص ذاتي شامل لصحة التطبيق (v7.9) — يقرأ الحالة المحلية فقط بلا أي طلب شبكة.
 *
 * القواعد المتّبعة هنا:
 * 1) كل بند داخل try/catch خاص به: فشل بند واحد لا يُسقط الفحص كله بل يظهر كتحذير.
 * 2) الجمع كله على خيط خلفي واحد، والتسليم على الخيط الرئيسي — لا I/O على خيط الواجهة.
 * 3) لا تُطبع أبدًا بيانات حساسة (اسم مستخدم/كلمة مرور أي اشتراك) — السيرفر يُقنّع.
 * 4) لا يرمي أي استثناء إطلاقًا: حتى فشل التسليم يُبتلع بعد تسجيله.
 */
public class HealthCheck {

    private static final String TAG = "HealthCheck";

    /** مستويات البند: 0 = سليم، 1 = تحذير، 2 = خطأ. */
    public static final int LEVEL_OK = 0;
    public static final int LEVEL_WARN = 1;
    public static final int LEVEL_ERROR = 2;

    /** عدد أحرف السيرفر التي تُطبع قبل التقنيع. */
    private static final int SERVER_PREFIX = 12;

    /** أقصى عدد بايتات تُقرأ من نهاية سجل الأعطال للتحليل. */
    private static final int CRASH_TAIL_BYTES = 256 * 1024;

    /** خيط واحد لكل الفحوص — الترتيب مضمون والضغط على التخزين أقل. */
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "myplyr-health");
        t.setDaemon(true);
        return t;
    });

    /** بند واحد في تقرير التشخيص. */
    public static class Row {
        public String label = "";
        public String value = "";
        public int level = LEVEL_OK;
        public String hint = "";

        public Row() {
        }

        public Row(String label, String value, int level, String hint) {
            this.label = label != null ? label : "";
            this.value = value != null ? value : "";
            this.level = level;
            this.hint = hint != null ? hint : "";
        }
    }

    /** نتيجة الفحص تُسلَّم دائمًا على الخيط الرئيسي. */
    public interface Callback {
        void done(List<Row> rows, long at);
    }

    // ==================== نقطة الدخول ====================

    /**
     * يُشغّل الفحص على خيط خلفي داخلي، ثم ينادي {@code cb} على الخيط الرئيسي.
     * لا يرمي أي استثناء مهما حدث — أسوأ حالة: صف خطأ واحد.
     */
    public static void run(final Context ctx, final Callback cb) {
        try {
            final Context app = (ctx != null) ? ctx.getApplicationContext() : null;
            if (app == null) {
                List<Row> fallback = new ArrayList<>();
                fallback.add(new Row(T.tr("الفحص", "Check"), T.tr("تعذّر قراءة سياق التطبيق", "Could not read the app context"), LEVEL_ERROR, T.tr("أعد فتح الشاشة", "Reopen the screen")));
                deliver(cb, fallback, System.currentTimeMillis());
                return;
            }
            EXECUTOR.execute(() -> {
                List<Row> rows = new ArrayList<>();
                try {
                    rows.add(checkNetwork(app));
                    rows.add(checkIptv(app));
                    rows.add(checkStoredData(app));
                    rows.add(checkYtdlp(app));
                    rows.add(checkStorage(app));
                    rows.add(checkSync(app));
                    rows.add(checkCrashes(app));
                    rows.add(checkMySeries(app));
                } catch (Throwable t) {
                    Log.e(TAG, "فحص غير مكتمل", t);
                    rows.add(new Row(T.tr("الفحص", "Check"), T.tr("تعذّر إكمال الفحص", "Could not finish the check"), LEVEL_ERROR,
                            T.tr("أعد المحاولة، وإن تكرّر أرسل تقرير الأعطال", "Try again, and if it repeats send the crash report")));
                }
                deliver(cb, rows, System.currentTimeMillis());
            });
        } catch (Throwable t) {
            Log.e(TAG, "run فشل قبل جدولة الفحص", t);
            try {
                List<Row> fallback = new ArrayList<>();
                fallback.add(new Row(T.tr("الفحص", "Check"), T.tr("تعذّر بدء الفحص", "Could not start the check"), LEVEL_ERROR, T.tr("أعد فتح الشاشة", "Reopen the screen")));
                deliver(cb, fallback, System.currentTimeMillis());
            } catch (Throwable inner) {
                Log.e(TAG, "تعذّر حتى تسليم صف الخطأ", inner);
            }
        }
    }

    /** تسليم النتيجة على الخيط الرئيسي (أو مباشرة إن تعذّر الوصول له). */
    private static void deliver(final Callback cb, final List<Row> rows, final long at) {
        if (cb == null) return;
        try {
            Looper main = Looper.getMainLooper();
            if (main != null) {
                new Handler(main).post(() -> {
                    try {
                        cb.done(rows, at);
                    } catch (Throwable t) {
                        Log.e(TAG, "Callback.done رمى استثناء", t);
                    }
                });
            } else {
                try {
                    cb.done(rows, at);
                } catch (Throwable t) {
                    Log.e(TAG, "Callback.done رمى استثناء", t);
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "تعذّر تسليم نتيجة الفحص", t);
        }
    }

    // ==================== البنود ====================

    /** بند إضافي: حالة الاتصال (قراءة حالة فقط — بلا أي طلب شبكة). */
    private static Row checkNetwork(Context ctx) {
        final String label = T.tr("الاتصال بالشبكة", "Network connection");
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return new Row(label, T.tr("خدمة الشبكة غير متاحة", "Network service unavailable"), LEVEL_WARN, T.tr("أعد تشغيل الجهاز ثم التطبيق", "Restart the device, then the app"));
            }
            Network net = cm.getActiveNetwork();
            if (net == null) {
                return new Row(label, T.tr("لا يوجد اتصال فعّال", "No active connection"), LEVEL_ERROR, T.tr("شغّل الواي فاي أو بيانات الجوال", "Turn on Wi-Fi or mobile data"));
            }
            NetworkCapabilities caps = cm.getNetworkCapabilities(net);
            if (caps == null) {
                return new Row(label, T.tr("حالة الشبكة غير معروفة", "Network state unknown"), LEVEL_WARN, T.tr("أعد تشغيل الواي فاي ثم أعد الفحص", "Turn Wi-Fi off and on, then check again"));
            }
            boolean wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
            boolean cell = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
            boolean vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
            boolean internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
            String kind = wifi ? T.tr("واي فاي", "Wi-Fi") : (cell ? T.tr("بيانات الجوال", "Mobile data") : (vpn ? "VPN" : T.tr("شبكة أخرى", "Other network")));
            if (!internet) {
                return new Row(label, kind + T.tr(" — بلا إنترنت فعلي", " — no real internet"), LEVEL_WARN,
                        T.tr("افحص الواي فاي أو VPN؛ معظم اشتراكات IPTV تحتاج اتصالاً مستقرًا", "Check Wi-Fi or VPN; most IPTV subscriptions need a stable connection"));
            }
            return new Row(label, kind + (vpn ? T.tr(" (عبر VPN)", " (via VPN)") : ""), LEVEL_OK, "");
        } catch (Throwable t) {
            Log.w(TAG, "فحص الشبكة فشل", t);
            return new Row(label, T.tr("تعذّر فحص الشبكة", "Could not check the network"), LEVEL_WARN, T.tr("أعد الفحص", "Check again"));
        }
    }

    /** بند 1: اشتراكات IPTV — عددها وأول اشتراك بسيرفر مقنّع (بلا يوزر/باس). */
    private static Row checkIptv(Context ctx) {
        final String label = T.tr("اشتراكات IPTV", "IPTV subscriptions");
        try {
            IptvStore store = new IptvStore(ctx);
            List<JSONObject> subs = store.getAll();
            if (subs == null || subs.isEmpty()) {
                return new Row(label, T.tr("لا يوجد أي اشتراك محفوظ", "No saved subscription"), LEVEL_ERROR,
                        T.tr("افتح شاشة IPTV وأضف اشتراكاً (Xtream أو رابط m3u)", "Open IPTV and add a subscription (Xtream or m3u link)"));
            }
            JSONObject first = subs.get(0);
            String name = first != null ? first.optString("name", "").trim() : "";
            if (name.isEmpty()) name = T.tr("بدون اسم", "Unnamed");
            boolean isM3u = first != null && IptvStore.TYPE_M3U.equals(first.optString("type", ""));
            String type = isM3u ? "m3u" : "Xtream";
            int mirrors = IptvStore.getMirrors(first).size();
            int favorites = store.getFavorites().size();

            StringBuilder sb = new StringBuilder();
            sb.append(subs.size()).append(T.tr(" اشتراك", " subscription(s)"));
            sb.append(T.tr(" • الأول: ", " • First: ")).append(name).append(" (").append(type).append(")");
            String endpoint = safeEndpoint(first);
            if (!endpoint.isEmpty()) sb.append(T.tr(" • السيرفر: ", " • Server: ")).append(endpoint);
            if (mirrors > 0) sb.append(T.tr(" • مرايا محفوظة: ", " • Saved mirrors: ")).append(mirrors);
            sb.append(T.tr(" • المفضلة: ", " • Favorites: ")).append(favorites);

            String hint = "";
            if (mirrors == 0) {
                hint = T.tr("لا توجد سيرفرات بديلة محفوظة — من شاشة IPTV افتح «فحص المرايا» ليضيفها تلقائياً", "No saved fallback servers — open «Mirror check» in IPTV to add them automatically");
            }
            return new Row(label, sb.toString(), LEVEL_OK, hint);
        } catch (Throwable t) {
            Log.w(TAG, "فحص اشتراكات IPTV فشل", t);
            return new Row(label, T.tr("تعذّر قراءة الاشتراكات", "Could not read the subscriptions"), LEVEL_WARN, T.tr("أعد الفحص أو أعد فتح شاشة IPTV", "Check again or reopen IPTV"));
        }
    }

    /** بند 2: ما هو مخزّن محليًا فعلاً (عدّ محلي بحت، بلا شبكة). */
    private static Row checkStoredData(Context ctx) {
        final String label = T.tr("المخزّن محلياً", "Stored locally");
        try {
            StringBuilder sb = new StringBuilder();
            int total = 0;
            boolean any = false;

            try {
                int n = new LinkStore(ctx).getAll().size();
                sb.append(T.tr("روابط: ", "Links: ")).append(n);
                total += n;
                any = true;
            } catch (Throwable t) {
                Log.w(TAG, "عدّ الروابط فشل", t);
            }
            try {
                int n = HistoryStore.getInstance(ctx).getAll().size();
                sb.append(T.tr(" • سجل المشاهدة: ", " • Watch history: ")).append(n);
                total += n;
                any = true;
            } catch (Throwable t) {
                Log.w(TAG, "عدّ السجل فشل", t);
            }
            try {
                int n = DownloadStore.getInstance(ctx).getAll().size();
                sb.append(T.tr(" • التنزيلات: ", " • Downloads: ")).append(n);
                total += n;
                any = true;
            } catch (Throwable t) {
                Log.w(TAG, "عدّ التنزيلات فشل", t);
            }

            String tail = T.tr(" • عدد القنوات/الأفلام/المسلسلات يُجلب من السيرفر عند فتح كل قسم (لا كاش محلي كامل)", " • Channel/movie/series counts come from the server when each section opens (no full local cache)");
            if (!any) {
                return new Row(label, T.tr("تعذّر قراءة المخازن المحلية", "Could not read local storage"), LEVEL_WARN, T.tr("أعد الفحص، وإن تكرّر أعد تشغيل التطبيق", "Check again, and restart the app if it repeats"));
            }
            if (total == 0) {
                return new Row(label, sb + tail, LEVEL_WARN,
                        T.tr("لا يوجد شيء محفوظ بعد — أضف رابطاً أو اشتراكاً ليبدأ التخزين المحلي", "Nothing saved yet — add a link or a subscription to start local storage"));
            }
            return new Row(label, sb + tail, LEVEL_OK, "");
        } catch (Throwable t) {
            Log.w(TAG, "فحص المخزّن فشل", t);
            return new Row(label, T.tr("تعذّر فحص المخزّن المحلي", "Could not check local storage"), LEVEL_WARN, T.tr("أعد الفحص", "Check again"));
        }
    }

    /** بند 3: محرّك yt-dlp — النسخة من المكتبة داخل try/catch (قد لا يكون مهيّأً بعد). */
    private static Row checkYtdlp(Context ctx) {
        final String label = T.tr("محرّك yt-dlp", "yt-dlp engine");
        final String notReady = T.tr("غير مهيّأ (يُهيّأ عند أول تشغيل)", "Not set up yet (set up on first launch)");
        try {
            String v = com.yausername.youtubedl_android.YoutubeDL.getInstance().version(ctx);
            String clean = (v != null) ? v.trim() : "";
            if (clean.isEmpty() || "unknown".equalsIgnoreCase(clean) || "none".equalsIgnoreCase(clean)) {
                return new Row(label, notReady, LEVEL_WARN,
                        T.tr("اترك التطبيق مفتوحاً دقيقة على اتصال بالإنترنت ليُهيّأ المحرّك، أو أعد تشغيله", "Leave the app open for a minute on the internet so the engine can be set up, or restart it"));
            }
            return new Row(label, T.tr("النسخة: ", "Version: ") + clean, LEVEL_OK, "");
        } catch (Throwable t) {
            Log.w(TAG, "قراءة نسخة yt-dlp فشلت", t);
            return new Row(label, notReady, LEVEL_WARN,
                    T.tr("أعد تشغيل التطبيق على اتصال بالإنترنت لتتم تهيئة المحرّك وتحديثه", "Restart the app on the internet so the engine can be set up and updated"));
        }
    }

    /** بند 4: المساحة الفارغة في مجلد بيانات التطبيق. */
    private static Row checkStorage(Context ctx) {
        final String label = T.tr("التخزين", "Storage");
        try {
            File dir = ctx.getFilesDir();
            if (dir == null) dir = ctx.getCacheDir();
            if (dir == null) {
                return new Row(label, T.tr("تعذّر قراءة مسار التخزين", "Could not read the storage path"), LEVEL_WARN, T.tr("أعد تشغيل التطبيق", "Restart the app"));
            }
            StatFs sf = new StatFs(dir.getAbsolutePath());
            long freeMb = sf.getAvailableBytes() / (1024L * 1024L);
            long totalMb = sf.getTotalBytes() / (1024L * 1024L);
            String value = T.tr("متاح ", "Free ") + freeMb + T.tr(" ميجا من ", " MB of ") + totalMb + T.tr(" ميجا", " MB");
            if (freeMb < 100) {
                return new Row(label, value, LEVEL_ERROR,
                        T.tr("المساحة شبه منتهية — احذف تنزيلات أو ملفات غير ضرورية الآن", "Storage is almost full — delete downloads or unneeded files now"));
            }
            if (freeMb < 500) {
                return new Row(label, value, LEVEL_WARN,
                        T.tr("المساحة تقترب من النفاد — راجع شاشة التنزيلات", "Storage is running low — check the Downloads screen"));
            }
            return new Row(label, value, LEVEL_OK, "");
        } catch (Throwable t) {
            Log.w(TAG, "فحص التخزين فشل", t);
            return new Row(label, T.tr("تعذّر فحص المساحة", "Could not check free space"), LEVEL_WARN, T.tr("أعد الفحص", "Check again"));
        }
    }

    /** بند 5: المزامنة — آخر وقت مزامنة + عدد مفاتيح «شوهد» (API عمومي فقط). */
    private static Row checkSync(Context ctx) {
        final String label = T.tr("المزامنة", "Sync");
        try {
            SyncManager sm = new SyncManager(ctx);
            boolean on = sm.isOn();

            int watched = 0;
            try {
                JSONObject snapshot = sm.watchedSnapshot();
                if (snapshot != null) watched = snapshot.length();
            } catch (Throwable t) {
                Log.w(TAG, "لقطة «شوهد» فشلت", t);
            }

            long last = 0;
            try {
                last = sm.getLastSyncTime();
            } catch (Throwable t) {
                Log.w(TAG, "قراءة وقت آخر مزامنة فشلت", t);
            }

            StringBuilder sb = new StringBuilder();
            sb.append(T.tr("آخر مزامنة: ", "Last sync: "));
            if (last > 0) {
                sb.append(formatTime(last)).append(" (").append(humanAgo(last)).append(")");
            } else {
                sb.append(T.tr("لا يوجد", "None"));
            }
            sb.append(T.tr(" • مفاتيح «شوهد»: ", " • Watched keys: ")).append(watched);

            if (!on) {
                return new Row(label, sb + T.tr(" • المزامنة متوقّفة", " • Sync is off"), LEVEL_WARN,
                        T.tr("افتح الإعدادات وفعّل المزامنة بين الجوال والكمبيوتر", "Open Settings and enable sync between phone and computer"));
            }
            if (last <= 0) {
                return new Row(label, sb.toString(), LEVEL_WARN,
                        T.tr("افتح الإعدادات واضغط «زامن الآن» مرة واحدة", "Open Settings and tap «Sync now» once"));
            }
            long age = System.currentTimeMillis() - last;
            if (age > 7L * 24L * 60L * 60L * 1000L) {
                return new Row(label, sb.toString(), LEVEL_WARN,
                        T.tr("مرّ أكثر من أسبوع بلا مزامنة — افتح الإعدادات واضغط «زامن الآن»", "More than a week with no sync — open Settings and tap «Sync now»"));
            }
            return new Row(label, sb.toString(), LEVEL_OK, "");
        } catch (Throwable t) {
            Log.w(TAG, "فحص المزامنة فشل", t);
            return new Row(label, T.tr("تعذّر فحص المزامنة", "Could not check sync"), LEVEL_WARN, T.tr("أعد الفحص", "Check again"));
        }
    }

    /** بند 6: سجل الأعطال — الحجم وآخر عطل وعدد الأعطال. */
    private static Row checkCrashes(Context ctx) {
        final String label = T.tr("الأعطال الأخيرة", "Recent crashes");
        try {
            File log = CrashReporter.getLogFile(ctx);
            if (log == null || !log.exists() || log.length() == 0) {
                return new Row(label, T.tr("لا يوجد سجل أعطال", "No crash log"), LEVEL_OK, "");
            }
            long sizeKb = Math.max(1L, log.length() / 1024L);
            String tail = readTail(log, CRASH_TAIL_BYTES);
            int count = countOccurrences(tail, "CRASH REPORT");
            String lastTime = lastTimeStamp(tail);

            if (count <= 0) {
                return new Row(label, T.tr("سجل موجود بلا أعطال مؤكّدة • الحجم: ", "Log present with no confirmed crashes • Size: ") + sizeKb + T.tr(" كيلوبايت", " KB"),
                        LEVEL_OK, "");
            }

            String value = count + T.tr(" عطل مسجّل • آخر عطل: ", " crash(es) recorded • Last crash: ")
                    + (lastTime.isEmpty() ? T.tr("غير معروف", "Unknown") : lastTime)
                    + T.tr(" • حجم السجل: ", " • Log size: ") + sizeKb + T.tr(" كيلوبايت", " KB");

            if (count >= 5) {
                return new Row(label, value, LEVEL_ERROR,
                        T.tr("أرسل تقرير الأعطال للمطوّر من زر «أرسل تقرير الأعطال» قبل أن يتكرّر", "Send the crash report to the developer from the «Send crash report» button before it happens again"));
            }
            return new Row(label, value, LEVEL_WARN,
                    T.tr("إن تكرّر العطل أرسل التقرير من زر «أرسل تقرير الأعطال»", "If the crash repeats, send the report from the «Send crash report» button"));
        } catch (Throwable t) {
            Log.w(TAG, "فحص سجل الأعطال فشل", t);
            return new Row(label, T.tr("تعذّر قراءة سجل الأعطال", "Could not read the crash log"), LEVEL_WARN, T.tr("أعد الفحص", "Check again"));
        }
    }

    /** بند 7: «مسلسلاتي» — عدد المسلسلات/الحلقات وحجم ملف myplyr_series. */
    private static Row checkMySeries(Context ctx) {
        final String label = T.tr("مسلسلاتي", "My Series");
        try {
            SeriesPrefs prefs = new SeriesPrefs(ctx);
            List<SeriesPrefs.ManualSeries> list = prefs.getManualSeries();
            int series = (list != null) ? list.size() : 0;
            int episodes = 0;
            if (list != null) {
                for (SeriesPrefs.ManualSeries m : list) {
                    if (m != null && m.episodes != null) episodes += m.episodes.size();
                }
            }
            long bytes = prefsFileBytes(ctx, "myplyr_series");
            int sortMode = 0;
            try {
                sortMode = prefs.getSortMode();
            } catch (Throwable t) {
                Log.w(TAG, "قراءة ترتيب «مسلسلاتي» فشلت", t);
            }

            StringBuilder sb = new StringBuilder();
            sb.append(T.tr("مسلسلات مضافة: ", "Added series: ")).append(series);
            sb.append(T.tr(" • حلقات معلومة: ", " • Known episodes: ")).append(episodes);
            sb.append(T.tr(" • حجم myplyr_series: ", " • myplyr_series size: "))
                    .append(bytes < 0 ? T.tr("غير معروف", "Unknown") : (Math.max(1L, bytes / 1024L) + T.tr(" كيلوبايت", " KB")));
            sb.append(T.tr(" • الترتيب: ", " • Sort: ")).append(sortModeLabel(sortMode));

            if (series == 0) {
                return new Row(label, sb.toString(), LEVEL_WARN,
                        T.tr("افتح «مسلسلاتي» وأضف مسلسلاً أو أنمِ القائمة الأولية", "Open «My Series» and add a series or seed the starter list"));
            }
            return new Row(label, sb.toString(), LEVEL_OK, "");
        } catch (Throwable t) {
            Log.w(TAG, "فحص «مسلسلاتي» فشل", t);
            return new Row(label, T.tr("تعذّر فحص «مسلسلاتي»", "Could not check «My Series»"), LEVEL_WARN, T.tr("أعد الفحص", "Check again"));
        }
    }

    // ==================== التقرير النصي ====================

    /** تقرير نصي عربي لعدة أسطر — للنسخ أو المشاركة. لا يرمي أبدًا. */
    public static String asText(List<Row> rows) {
        StringBuilder sb = new StringBuilder();
        try {
            sb.append(T.tr("تقرير تشخيص MyPlyr\n", "MyPlyr diagnostics report\n"));
            sb.append(T.tr("الوقت: ", "Time: ")).append(formatTime(System.currentTimeMillis())).append("\n");
            sb.append(T.tr("أندرويد: ", "Android: ")).append(Build.VERSION.RELEASE)
                    .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
            sb.append(T.tr("الجهاز: ", "Device: ")).append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
            sb.append("--------------------------------\n");
            if (rows != null) {
                for (Row r : rows) {
                    if (r == null) continue;
                    sb.append("[").append(levelLabel(r.level)).append("] ")
                            .append(r.label).append(": ").append(r.value).append("\n");
                    if (r.hint != null && !r.hint.trim().isEmpty()) {
                        sb.append("      ↳ ").append(r.hint.trim()).append("\n");
                    }
                }
            }
            sb.append("--------------------------------\n");
        } catch (Throwable t) {
            Log.e(TAG, "بناء التقرير النصي فشل", t);
            return T.tr("تعذّر بناء التقرير", "Could not build the report");
        }
        return sb.toString();
    }

    /** وصف عربي لمستوى البند. */
    public static String levelLabel(int level) {
        if (level == LEVEL_OK) return T.tr("سليم", "OK");
        if (level == LEVEL_WARN) return T.tr("تحذير", "Warning");
        if (level == LEVEL_ERROR) return T.tr("خطأ", "Error");
        return T.tr("غير معروف", "Unknown");
    }

    // ==================== أدوات مساعدة ====================

    /**
     * وصف آمن لمصدر الاشتراك: يُطبع اسم المضيف فقط بعد التقنيع،
     * ولا يُطبع أي اسم مستخدم أو كلمة مرور (ولا رابط m3u كاملًا لأنه قد يحتويهما).
     */
    private static String safeEndpoint(JSONObject sub) {
        if (sub == null) return "";
        boolean isM3u = IptvStore.TYPE_M3U.equals(sub.optString("type", ""));
        if (isM3u) {
            String host = hostOf(sub.optString("url", ""));
            return host.isEmpty() ? T.tr("رابط m3u محفوظ", "Saved m3u link") : maskServer(host);
        }
        String host = hostOf(IptvStore.normalizeServerUrl(sub.optString("server", "")));
        return host.isEmpty() ? "" : maskServer(host);
    }

    /** اسم المضيف من رابط — فارغ إن تعذّر التحليل. */
    private static String hostOf(String url) {
        if (url == null) return "";
        String clean = url.trim();
        if (clean.isEmpty()) return "";
        try {
            java.net.URI uri = java.net.URI.create(clean);
            String host = uri.getHost();
            return (host != null) ? host : "";
        } catch (Throwable t) {
            return "";
        }
    }

    /** أول 12 حرفًا + «…» — بدون أي جزء من بيانات الدخول. */
    private static String maskServer(String server) {
        if (server == null) return "";
        String s = server.trim();
        if (s.isEmpty()) return "";
        if (s.length() <= SERVER_PREFIX) return s;
        return s.substring(0, SERVER_PREFIX) + "…";
    }

    /** حجم ملف تفضيلات محلي بالبايت، أو -1 إن تعذّرت القراءة. */
    private static long prefsFileBytes(Context ctx, String prefsName) {
        try {
            String dataDir = ctx.getApplicationInfo().dataDir;
            if (dataDir == null || prefsName == null || prefsName.isEmpty()) return -1;
            File f = new File(new File(dataDir, "shared_prefs"), prefsName + ".xml");
            return f.exists() ? f.length() : -1;
        } catch (Throwable t) {
            Log.w(TAG, "قياس ملف التفضيلات فشل", t);
            return -1;
        }
    }

    /** قراءة آخر جزء من ملف نصي (بالبايتات) — لا يرمي. */
    private static String readTail(File f, int maxBytes) {
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(f, "r");
            long len = raf.length();
            long start = Math.max(0L, len - maxBytes);
            int size = (int) (len - start);
            if (size <= 0) return "";
            raf.seek(start);
            byte[] buf = new byte[size];
            raf.readFully(buf);
            return new String(buf, StandardCharsets.UTF_8);
        } catch (Throwable t) {
            Log.w(TAG, "قراءة نهاية السجل فشلت", t);
            return "";
        } finally {
            if (raf != null) {
                try {
                    raf.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static int countOccurrences(String haystack, String needle) {
        if (haystack == null || needle == null || needle.isEmpty()) return 0;
        int count = 0;
        int idx = 0;
        while (true) {
            int found = haystack.indexOf(needle, idx);
            if (found < 0) break;
            count++;
            idx = found + needle.length();
        }
        return count;
    }

    /** آخر سطر «Time: …» في السجل بصيغة مختصرة (بلا أجزاء الثانية). */
    private static String lastTimeStamp(String text) {
        if (text == null || text.isEmpty()) return "";
        String[] lines = text.split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].trim();
            if (line.startsWith("Time:")) {
                String v = line.substring("Time:".length()).trim();
                return (v.length() > 19) ? v.substring(0, 19) : v;
            }
        }
        return "";
    }

    private static String sortModeLabel(int mode) {
        switch (mode) {
            case SeriesPrefs.SORT_PROGRESS:
                return T.tr("حسب التقدّم", "By progress");
            case SeriesPrefs.SORT_NAME:
                return T.tr("حسب الاسم", "By name");
            case SeriesPrefs.SORT_EPISODES:
                return T.tr("حسب عدد الحلقات", "By episode count");
            default:
                return T.tr("آخر مشاهدة", "Last watched");
        }
    }

    /** «yyyy-MM-dd HH:mm» — بالتوقيت المحلي. */
    private static String formatTime(long ts) {
        try {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(ts));
        } catch (Throwable t) {
            return String.valueOf(ts);
        }
    }

    /** وصف تقريبي بالعربية منذ وقت معيّن. */
    private static String humanAgo(long ts) {
        try {
            long diff = System.currentTimeMillis() - ts;
            if (diff < 60_000L) return T.tr("الآن", "Just now");
            long minutes = diff / 60_000L;
            if (minutes < 60L) return T.tr("قبل ", "") + minutes + T.tr(" دقيقة", " min ago");
            long hours = minutes / 60L;
            if (hours < 24L) return T.tr("قبل ", "") + hours + T.tr(" ساعة", " hr ago");
            return T.tr("قبل ", "") + (hours / 24L) + T.tr(" يوم", " days ago");
        } catch (Throwable t) {
            return "";
        }
    }
}
