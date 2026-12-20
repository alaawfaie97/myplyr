package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * v7.23.0 — كتالوج مصادر IPTV المجانية (بث علني) + فحص صحّتها.
 *
 * الفكرة: لو خلص اشتراك المستخدم يبقى عنده بديل جاهز بدل أن يفتح التطبيق على
 * لا شيء. المصادر مأخوذة من مشروعين مفتوحين (iptv-org و Free-TV) لا VOD فيهما،
 * أي أنها بديل «قنوات مباشرة» لا بديل مكتبة أفلام.
 *
 * قواعد الالتزام في هذا الملف:
 * 1) لا شبكة على خيط الواجهة: كل جلب/فحص على executor داخلي، والنتيجة على main.
 * 2) الكتالوج المدمج يظل يعمل بلا شبكة إطلاقاً (assets) والفحص تحسين اختياري.
 * 3) الفحوص محدودة العدد والحجم (عيّنة 8 روابط، سقف قراءة 4MB) حتى لا تأكل بيانات المستخدم.
 * 4) أي فشل يُبتلع: مصدر تعذّر فحصه يظهر «غير مفحوص» ولا يُحذف من الكتالوج.
 */
public final class FreeSources {

    private static final String TAG = "FreeSources";
    private static final String ASSET = "free_sources.json";
    private static final String PREFS = "myplyr_free_sources";
    private static final String KEY_STATS = "stats_v1";
    private static final String KEY_FETCHED_AT = "fetched_at";

    private static final Object SCAN_LOCK = new Object();
    private static boolean fullScanRunning = false;
    private static final List<Callback> FULL_SCAN_LISTENERS = new ArrayList<>();

    /** صلاحية الإحصاءات: أسبوع — بعدها يُعاد الفحص تلقائياً عند فتح الشاشة. */
    public static final long STALE_MS = 7L * 24L * 60L * 60L * 1000L;

    /** نسبة النجاح الدنيا التي يُعتبر المصدر تحتها «ضعيفاً». */
    public static final float MIN_HEALTHY_RATIO = 0.40f;

    private static final int SAMPLE_SIZE = 8;
    private static final int TIMEOUT_MS = 9000;
    private static final int PROBE_TIMEOUT_MS = 6000;
    private static final long MAX_PLAYLIST_BYTES = 4L * 1024L * 1024L;
    private static final String USER_AGENT = "MyPlyr/7.23 (Android)";

    private FreeSources() {
    }

    /** مصدر واحد مع إحصاءات فحصه (إن وُجدت). */
    public static final class Source {
        public String id = "";
        public String name = "";
        public String category = "";
        public String url = "";
        public String epg = "";
        public String note = "";
        public boolean arabic;

        /** عدد القنوات المقيس حديثاً (0 = غير معروف). */
        public int channels;
        /** نسبة القنوات الشغّالة في العيّنة (−1 = غير مفحوص). */
        public float ratio = -1f;
        /** وقت آخر فحص لهذا المصدر (0 = أبداً). */
        public long checkedAt;

        public boolean isChecked() {
            return ratio >= 0f;
        }

        public boolean isHealthy() {
            return ratio >= MIN_HEALTHY_RATIO;
        }

        public int okPercent() {
            return ratio < 0f ? -1 : Math.round(ratio * 100f);
        }
    }

    /** يُقرأ الكتالوج المدمج مع إحصاءات مخزّنة إن وُجدت. */
    public static List<Source> load(Context ctx) {
        List<Source> list = new ArrayList<>();
        if (ctx == null) return list;
        JSONObject stats = readStats(ctx);
        try (InputStream in = ctx.getAssets().open(ASSET)) {
            String raw = readAll(in, 1024L * 1024L);
            parseCatalog(raw, stats, list);
        } catch (Exception e) {
            Log.w(TAG, "تعذّر قراءة كتالوج المصادر المجانية", e);
        }
        sort(list);
        return list;
    }

    /** يُحلّل كتالوجاً نصياً (مكشوف للاختبار). */
    static void parseCatalog(String raw, JSONObject stats, List<Source> out) {
        if (raw == null || raw.trim().isEmpty()) return;
        try {
            JSONObject doc = new JSONObject(raw);
            JSONArray arr = doc.optJSONArray("sources");
            if (arr == null) return;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Source s = new Source();
                s.id = o.optString("id", "");
                s.name = o.optString("name", "");
                s.category = o.optString("category", "");
                s.url = IptvM3uMeta.normalize(o.optString("url", ""));
                s.epg = IptvM3uMeta.normalize(o.optString("epg", ""));
                s.note = o.optString("note", "");
                s.arabic = o.optBoolean("arabic", false);
                if (s.url.isEmpty() || s.id.isEmpty()) continue;
                applyStats(s, stats.optJSONObject(s.id));
                out.add(s);
            }
        } catch (JSONException e) {
            Log.w(TAG, "كتالوج المصادر تالف", e);
        }
    }

    private static void applyStats(Source s, JSONObject st) {
        if (st == null || s == null) return;
        s.channels = Math.max(0, st.optInt("channels", 0));
        double ratio = st.optDouble("ratio", -1d);
        s.ratio = (ratio < 0d) ? -1f : (float) Math.max(0d, Math.min(1d, ratio));
        s.checkedAt = st.optLong("at", 0L);
    }

    /** العربي أولاً ثم حسب التصنيف ثم الاسم. */
    private static void sort(List<Source> list) {
        Collections.sort(list, new Comparator<Source>() {
            @Override
            public int compare(Source a, Source b) {
                if (a.arabic != b.arabic) return a.arabic ? -1 : 1;
                int cat = a.category.compareTo(b.category);
                if (cat != 0) return cat;
                return a.name.compareTo(b.name);
            }
        });
    }

    /** يحذف غير الشغّال (المفحوص فقط) ويُبقي غير المفحوص. */
    public static List<Source> filterHealthy(List<Source> all, boolean onlyHealthy) {
        if (all == null || !onlyHealthy) return all == null ? new ArrayList<Source>() : all;
        List<Source> out = new ArrayList<>();
        for (Source s : all) {
            if (!s.isChecked() || s.isHealthy()) out.add(s);
        }
        return out;
    }

    public static boolean isStale(Context ctx) {
        if (ctx == null) return true;
        long at = prefs(ctx).getLong(KEY_FETCHED_AT, 0L);
        return at <= 0L || (System.currentTimeMillis() - at) > STALE_MS;
    }

    public static long lastFetchedAt(Context ctx) {
        return ctx == null ? 0L : prefs(ctx).getLong(KEY_FETCHED_AT, 0L);
    }

    /** مجموعة روابط M3U المطبّعة (أحرف صغيرة) المضافة حالياً في المتجر. */
    public static Set<String> includedNormalizedUrls(Context ctx) {
        Set<String> out = new HashSet<>();
        if (ctx == null) return out;
        for (JSONObject sub : new IptvStore(ctx).getAll()) {
            if (!IptvStore.TYPE_M3U.equalsIgnoreCase(sub.optString("type", ""))) continue;
            String norm = IptvM3uMeta.normalize(sub.optString("url", ""));
            if (!norm.isEmpty()) out.add(norm.toLowerCase(Locale.ROOT));
        }
        return out;
    }

    /** هل المصدر مُضاف مسبقاً كاشتراك؟ (منع التكرار بالرابط المطبَّع) */
    public static boolean isIncluded(Context ctx, String url) {
        String normalized = IptvM3uMeta.normalize(url);
        if (normalized.isEmpty() || ctx == null) return false;
        return includedNormalizedUrls(ctx).contains(normalized.toLowerCase(Locale.ROOT));
    }

    /** هل فحص الكتالوج الكامل جارٍ حالياً؟ */
    public static boolean isScanning() {
        synchronized (SCAN_LOCK) {
            return fullScanRunning;
        }
    }

    /**
     * إذا كان الفحص الكامل جارياً، يضيف المستمع لقائمة الانتظار ويعيد true؛
     * وإلا يعيد false.
     */
    public static boolean attachIfScanning(Callback cb) {
        synchronized (SCAN_LOCK) {
            if (!fullScanRunning) return false;
            if (cb != null) FULL_SCAN_LISTENERS.add(cb);
            return true;
        }
    }

    /** يُضيف مصدراً كاشتراك M3U مع رابط EPG الخاص به. يعيد معرّف الاشتراك أو −1. */
    public static long add(Context ctx, Source source, String displayName) {
        if (ctx == null || source == null || source.url.isEmpty()) return -1L;
        if (isIncluded(ctx, source.url)) return -2L;
        String name = (displayName == null || displayName.trim().isEmpty()) ? source.name : displayName.trim();
        return new IptvStore(ctx).addM3u(name, source.url, source.epg);
    }

    /** تشغيل الفحص الكامل (خيط خلفي + تسليم على main). */
    public static void refresh(Context ctx, Callback cb) {
        runRefresh(ctx, null, cb);
    }

    /** فحص مصدر واحد فقط. */
    public static void refreshOne(Context ctx, Source source, Callback cb) {
        runRefresh(ctx, source, cb);
    }

    public interface Callback {
        void done(int checked, int healthy);
    }

    private static ExecutorService newExecutor() {
        return Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "myplyr-free-src");
            t.setDaemon(true);
            return t;
        });
    }

    private static void runRefresh(final Context ctx, final Source single, final Callback cb) {
        final Context app = ctx != null ? ctx.getApplicationContext() : null;
        if (app == null) return;
        final boolean isFull = (single == null);
        if (isFull) {
            synchronized (SCAN_LOCK) {
                if (fullScanRunning) {
                    if (cb != null) FULL_SCAN_LISTENERS.add(cb);
                    return;
                }
                fullScanRunning = true;
                if (cb != null) FULL_SCAN_LISTENERS.add(cb);
            }
        }

        final Handler main = new Handler(Looper.getMainLooper());
        final ExecutorService pool = newExecutor();
        final AtomicInteger checked = new AtomicInteger();
        final AtomicInteger healthy = new AtomicInteger();
        final AtomicBoolean busy = new AtomicBoolean(true);
        final Object statsLock = new Object();

        Runnable job = () -> {
            try {
                List<Source> targets = single != null
                        ? Collections.singletonList(single)
                        : load(app);
                final JSONObject stats = readStats(app);
                final AtomicInteger pending = new AtomicInteger(targets.size());
                final List<Runnable> tasks = new ArrayList<>();
                for (final Source s : targets) {
                    tasks.add(() -> {
                        try {
                            if (probe(s, stats, statsLock)) {
                                checked.incrementAndGet();
                                if (s.isHealthy()) healthy.incrementAndGet();
                            }
                        } catch (Throwable t) {
                            Log.w(TAG, "فحص مصدر فشل: " + s.id, t);
                        } finally {
                            if (pending.decrementAndGet() == 0) {
                                finish(app, stats, statsLock, isFull, checked, healthy, busy, main, cb, pool);
                            }
                        }
                    });
                }
                if (tasks.isEmpty()) {
                    finish(app, stats, statsLock, isFull, checked, healthy, busy, main, cb, pool);
                    return;
                }
                for (Runnable t : tasks) pool.execute(t);
            } catch (Throwable t) {
                Log.e(TAG, "تعذّر بدء الفحص", t);
                finish(app, readStats(app), statsLock, isFull, checked, healthy, busy, main, cb, pool);
            }
        };
        try {
            Thread starter = new Thread(job, "myplyr-free-src-start");
            starter.setDaemon(true);
            starter.start();
        } catch (Throwable t) {
            Log.e(TAG, "تعذّر إنشاء خيط الفحص", t);
            finish(app, readStats(app), statsLock, isFull, checked, healthy, busy, main, cb, pool);
        }
    }

    private static void finish(final Context app, final JSONObject stats, final Object statsLock,
                               final boolean isFull, final AtomicInteger checked,
                               final AtomicInteger healthy, final AtomicBoolean busy,
                               final Handler main, final Callback cb, final ExecutorService pool) {
        if (!busy.compareAndSet(true, false)) return;
        final int c = checked.get();
        final int h = healthy.get();
        if (c > 0) {
            try {
                String serialized;
                synchronized (statsLock) {
                    serialized = stats.toString();
                }
                SharedPreferences.Editor ed = prefs(app).edit().putString(KEY_STATS, serialized);
                if (isFull) {
                    ed.putLong(KEY_FETCHED_AT, System.currentTimeMillis());
                }
                ed.apply();
            } catch (Throwable ignored) {
            }
        }
        try {
            pool.shutdown();
        } catch (Throwable ignored) {
        }
        final List<Callback> listeners;
        if (isFull) {
            synchronized (SCAN_LOCK) {
                fullScanRunning = false;
                listeners = new ArrayList<>(FULL_SCAN_LISTENERS);
                FULL_SCAN_LISTENERS.clear();
            }
        } else {
            listeners = cb != null ? Collections.singletonList(cb) : Collections.emptyList();
        }
        main.post(() -> {
            for (Callback listener : listeners) {
                if (listener == null) continue;
                try {
                    listener.done(c, h);
                } catch (Throwable t) {
                    Log.w(TAG, "callback الفحص", t);
                }
            }
        });
    }

    /** ينزّل القائمة ويقيس عدد القنوات ونسبة الشغّال منها. */
    private static boolean probe(Source s, JSONObject stats, Object statsLock) {
        List<String> streams = new ArrayList<>();
        int channels = fetchPlaylist(s.url, streams);
        if (channels <= 0) return false;
        List<String> sample = sampleStreams(streams, SAMPLE_SIZE);
        if (sample.isEmpty()) return false;
        int ok = 0;
        for (String stream : sample) {
            if (isStreamAlive(stream)) ok++;
        }
        s.channels = channels;
        s.ratio = (float) ok / (float) sample.size();
        s.checkedAt = System.currentTimeMillis();
        synchronized (statsLock) {
            try {
                JSONObject one = new JSONObject();
                one.put("channels", channels);
                one.put("ratio", s.ratio);
                one.put("at", s.checkedAt);
                stats.put(s.id, one);
            } catch (JSONException ignored) {
            }
        }
        return true;
    }

    private static List<String> sampleStreams(List<String> all, int max) {
        List<String> out = new ArrayList<>();
        if (all.isEmpty()) return out;
        int step = Math.max(1, all.size() / max);
        for (int i = 0; i < all.size() && out.size() < max; i += step) {
            String u = all.get(i);
            if (u != null && !u.isEmpty()) out.add(u);
        }
        return out;
    }

    /** يعيد عدد القنوات ويجمع روابط البث (سقف 4MB). */
    private static int fetchPlaylist(String url, List<String> streams) {
        HttpURLConnection conn = null;
        BufferedReader reader = null;
        int count = 0;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) return 0;
            reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
            String line;
            long bytes = 0L;
            while ((line = reader.readLine()) != null) {
                bytes += line.length() + 1L;
                if (bytes > MAX_PLAYLIST_BYTES) break;
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                if (trimmed.startsWith("#EXTINF")) {
                    count++;
                } else if (!trimmed.startsWith("#")) {
                    String lower = trimmed.toLowerCase(Locale.ROOT);
                    if (lower.startsWith("http://") || lower.startsWith("https://")) {
                        streams.add(trimmed);
                    }
                }
            }
            return count;
        } catch (Exception e) {
            return 0;
        } finally {
            try {
                if (reader != null) reader.close();
            } catch (Exception ignored) {
            }
            if (conn != null) conn.disconnect();
        }
    }

    private static boolean isRejectedContentType(String lower) {
        return lower.contains("html") || lower.contains("json") || lower.contains("xml");
    }

    /** يتحقق من نوع المحتوى أو ترويسة البيانات الفعلية لبث صالح (مكشوف للاختبار). */
    static boolean isAlivePayload(String contentType, byte[] buf, int n) {
        String lower = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        if (isRejectedContentType(lower)) return false;
        if (lower.contains("mpegurl") || lower.contains("octet-stream")
                || lower.contains("mp4") || lower.contains("mpeg")
                || lower.contains("video/") || lower.contains("mp2t")
                || lower.contains("flv")) {
            return true;
        }
        if (buf == null || n <= 0) return false;
        String head = new String(buf, 0, n, StandardCharsets.UTF_8);
        if (head.contains("#EXTM3U")) return true;
        if (lower.contains("text/plain")) return false;
        if (buf[0] == 0x47) return true;
        if (n >= 8 && buf[4] == 'f' && buf[5] == 't' && buf[6] == 'y' && buf[7] == 'p') return true;
        if (n >= 3 && buf[0] == 'F' && buf[1] == 'L' && buf[2] == 'V') return true;
        if (n >= 4 && (buf[0] & 0xFF) == 0x1A && (buf[1] & 0xFF) == 0x45
                && (buf[2] & 0xFF) == 0xDF && (buf[3] & 0xFF) == 0xA3) return true;
        return false;
    }

    /** فحص رشيق: Range صغير يكفي لمعرفة أن البث يستجيب. */
    private static boolean isStreamAlive(String streamUrl) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(streamUrl).openConnection();
            conn.setConnectTimeout(PROBE_TIMEOUT_MS);
            conn.setReadTimeout(PROBE_TIMEOUT_MS);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Range", "bytes=0-1024");
            conn.setRequestMethod("GET");
            int code = conn.getResponseCode();
            if (code != 200 && code != 206) return false;
            String type = conn.getContentType();
            String lower = type == null ? "" : type.toLowerCase(Locale.ROOT);
            if (isRejectedContentType(lower)) return false;
            if (isAlivePayload(type, null, 0)) return true;
            try (InputStream in = conn.getInputStream()) {
                byte[] buf = new byte[256];
                int n = in.read(buf);
                return isAlivePayload(type, buf, n);
            }
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static JSONObject readStats(Context ctx) {
        try {
            String raw = prefs(ctx).getString(KEY_STATS, "{}");
            if (raw == null || raw.trim().isEmpty()) return new JSONObject();
            return new JSONObject(raw);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static String readAll(InputStream in, long max) throws Exception {
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[4096];
        long total = 0L;
        try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            int n;
            while ((n = r.read(buf)) > 0) {
                sb.append(buf, 0, n);
                total += n;
                if (total > max) break;
            }
        }
        return sb.toString();
    }
}
