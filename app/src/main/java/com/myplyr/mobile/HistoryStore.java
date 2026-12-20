package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * سجل المشاهدة.
 *
 * v2 (قابل للنمو): لم يعد ملف الـprefs يُكتب كاملاً في كل تحديث موضع (كل ثوانٍ أثناء التشغيل).
 * التخزين الفعلي: سجل JSONL إضافي في filesDir + فهرس بالذاكرة + كتابة مؤجلة مجمّعة + ضغط دوري:
 *   {"o":{...العنصر...}}   إضافة/تعديل
 *   {"__del":&lt;id&gt;}          حذف
 *   {"__clear":1}          تفريغ
 * السقف السلوكي كما هو: أُحدث MAX_HISTORY_ITEMS عنصراً فقط (يُحذف الأقدم زمناً)،
 * ويُطبَّق السقف نفسه عند التحميل فلا "تبعث" العناصر المُزاحة من السجل.
 *
 * التوافق: الواجهة العامة لم تتغيّر (getInstance/getAll/addOrUpdate×2/updatePosition/delete/clearAll).
 * الترحيل: يُقرأ "history_list" القديم ويُكتب JSONL ويُتحقّق من قراءته وتُحفظ نسخة أصلية
 * بايتية في myplyr_history_legacy.json، ولا يُحذف المفتاح القديم إلا بعد نجاح كل ذلك.
 */
public class HistoryStore {

    private static final String TAG = "HistoryStore";
    private static final String PREFS_NAME = "myplyr_history";
    private static final String KEY_HISTORY = "history_list";
    private static final int MAX_HISTORY_ITEMS = 200;

    // ---------------- v2: تخزين قابل للنمو ----------------
    private static final String FILE_NAME = "myplyr_history.jsonl";
    private static final String TMP_NAME = "myplyr_history.jsonl.tmp";
    private static final String LEGACY_BACKUP_NAME = "myplyr_history_legacy.json";
    private static final String LEGACY_EXTRA_NAME = "myplyr_history_legacy_restored.json";
    private static final String OP_CLEAR = "{\"__clear\":1}";
    private static final long FLUSH_DELAY_MS = 200L;
    private static final int HARD_FLUSH_OPS = 256;
    private static final int COMPACT_MIN_LINES = 1000;
    private static final int COMPACT_FACTOR = 3;
    // لا انتظار لتحميل خيط خلفي في مسار القراءة: انتظار خيط الواجهة كان يسبب ANR
    // ("failed to complete startup") عند أول قراءة على جهاز مشغول بالـI/O.
    // التحميل يجري مرة واحدة على خيط المستدعي الأول، ثم يبقى الفهرس كاملًا بالذاكرة.
    private static final int MAX_WRITE_RETRIES = 8;

    private static HistoryStore instance;
    private final SharedPreferences sp;
    private final Engine engine;
    private volatile boolean useLegacy = false;

    private HistoryStore(Context context) {
        Context app = context.getApplicationContext();
        sp = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        engine = openEngine(app);
    }

    public static synchronized HistoryStore getInstance(Context context) {
        if (instance == null) {
            instance = new HistoryStore(context);
        }
        return instance;
    }

    public synchronized List<JSONObject> getAll() {
        Engine e = liveEngine();
        if (e != null) return e.snapshot();
        return legacyGetAll();
    }

    public synchronized void addOrUpdate(String title, String url, String iconUrl, String type, long pos, long dur) {
        addOrUpdate(title, url, iconUrl, type, pos, dur, null, null, null, null);
    }

    public synchronized void addOrUpdate(String title, String url, String iconUrl, String type, long pos, long dur, String key) {
        addOrUpdate(title, url, iconUrl, type, pos, dur, key, null, null, null);
    }

    public synchronized void addOrUpdate(String title, String url, String iconUrl, String type, long pos, long dur,
                                         String key, String series, String season, String epNum) {
        if (url == null || url.trim().isEmpty()) return;
        String cleanUrl = url.trim();
        Engine e = liveEngine();
        if (e != null) {
            e.addOrUpdate(title, cleanUrl, iconUrl, type, pos, dur, key, series, season, epNum);
            return;
        }
        legacyAddOrUpdate(title, cleanUrl, iconUrl, type, pos, dur, key, series, season, epNum);
    }

    public synchronized void updatePosition(String url, long pos, long dur) {
        if (url == null || url.trim().isEmpty()) return;
        String cleanUrl = url.trim();
        Engine e = liveEngine();
        if (e != null) {
            e.updatePosition(cleanUrl, pos, dur);
            return;
        }
        List<JSONObject> list = legacyGetAll();
        for (JSONObject o : list) {
            if (cleanUrl.equals(o.optString("url"))) {
                try {
                    o.put("pos", pos);
                    if (dur > 0) o.put("dur", dur);
                    o.put("ts", System.currentTimeMillis());
                } catch (JSONException ignored) {
                }
                saveAll(list);
                break;
            }
        }
    }

    public synchronized void delete(long id) {
        Engine e = liveEngine();
        if (e != null) {
            e.delete(id);
            return;
        }
        List<JSONObject> list = legacyGetAll();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).optLong("id") == id) {
                list.remove(i);
                break;
            }
        }
        saveAll(list);
    }

    public synchronized void deleteMany(List<Long> ids) {
        if (ids == null || ids.isEmpty()) return;
        Engine e = liveEngine();
        if (e != null) {
            e.deleteMany(ids);
            return;
        }
        java.util.Set<Long> idSet = new java.util.HashSet<>(ids);
        List<JSONObject> list = legacyGetAll();
        boolean changed = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (idSet.contains(list.get(i).optLong("id"))) {
                list.remove(i);
                changed = true;
            }
        }
        if (changed) saveAll(list);
    }

    /**
     * إحصاءات سجل المشاهدة (غير قابلة للتعديل).
     */
    public static final class WatchStats {
        public final int totalItems;
        public final int completedCount;
        public final int inProgressCount;
        public final long totalWatchedMs;

        public WatchStats(int totalItems, int completedCount, int inProgressCount, long totalWatchedMs) {
            this.totalItems = Math.max(0, totalItems);
            this.completedCount = Math.max(0, completedCount);
            this.inProgressCount = Math.max(0, inProgressCount);
            this.totalWatchedMs = Math.max(0L, totalWatchedMs);
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof WatchStats)) return false;
            WatchStats other = (WatchStats) obj;
            return totalItems == other.totalItems
                    && completedCount == other.completedCount
                    && inProgressCount == other.inProgressCount
                    && totalWatchedMs == other.totalWatchedMs;
        }

        @Override
        public int hashCode() {
            int result = totalItems;
            result = 31 * result + completedCount;
            result = 31 * result + inProgressCount;
            result = 31 * result + (int) (totalWatchedMs ^ (totalWatchedMs >>> 32));
            return result;
        }

        @Override
        public String toString() {
            return "WatchStats{totalItems=" + totalItems
                    + ", completedCount=" + completedCount
                    + ", inProgressCount=" + inProgressCount
                    + ", totalWatchedMs=" + totalWatchedMs + '}';
        }
    }

    static boolean isEntryCompleted(JSONObject o) {
        if (o == null) return false;
        long dur = o.optLong("dur", 0L);
        long pos = o.optLong("pos", 0L);
        if (dur <= 0L || pos <= 0L) return false;
        if (pos >= dur) return true;
        if (pos <= Long.MAX_VALUE / 100L) {
            return (pos * 100L / dur) >= 90L;
        }
        return (pos * 100.0 / dur) >= 90.0;
    }

    /**
     * يحذف العناصر المكتملة (dur > 0 و (pos * 100 / dur) >= 90) ويعيد عدد العناصر المحذوفة.
     */
    public synchronized int deleteCompleted() {
        Engine e = liveEngine();
        if (e != null) {
            return e.deleteCompleted();
        }
        List<JSONObject> list = legacyGetAll();
        int removed = 0;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (isEntryCompleted(list.get(i))) {
                list.remove(i);
                removed++;
            }
        }
        if (removed > 0) {
            saveAll(list);
        }
        return removed;
    }

    /**
     * يحسب إحصاءات المشاهدة الإجمالية من السجل الحالي بأمان.
     */
    public synchronized WatchStats computeStats() {
        List<JSONObject> items = getAll();
        int totalItems = 0;
        int completedCount = 0;
        int inProgressCount = 0;
        long totalWatchedMs = 0L;
        for (JSONObject o : items) {
            if (o == null) continue;
            totalItems++;
            long pos = o.optLong("pos", 0L);
            long dur = o.optLong("dur", 0L);
            String type = o.optString("type", "");
            String key = o.optString("key", "");
            boolean isLive = "live".equalsIgnoreCase(type) || key.startsWith("iptv:live:");
            if (isEntryCompleted(o)) {
                completedCount++;
            } else if (!isLive && dur > 0L && pos > 0L) {
                inProgressCount++;
            }
            if (pos > 0L) {
                totalWatchedMs += (dur > 0L) ? Math.min(pos, dur) : pos;
            }
        }
        return new WatchStats(totalItems, completedCount, inProgressCount, totalWatchedMs);
    }

    public synchronized void clearAll() {
        Engine e = liveEngine();
        if (e != null) {
            e.clearAll();
        } else {
            sp.edit().remove(KEY_HISTORY).apply();
        }
        // تنظيف المفتاح القديم دائماً (لم يعد مصدر الحقيقة)
        try {
            sp.edit().remove(KEY_HISTORY).apply();
        } catch (Throwable ignored) {
        }
    }

    // ============================================================ legacy path

    private List<JSONObject> legacyGetAll() {
        List<JSONObject> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString(KEY_HISTORY, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                list.add(arr.getJSONObject(i));
            }
        } catch (JSONException ignored) {
        }
        Collections.sort(list, (a, b) -> Long.compare(b.optLong("ts"), a.optLong("ts")));
        return list;
    }

    private void saveAll(List<JSONObject> list) {
        if (list == null) return;
        Engine e = liveEngine();
        if (e != null) {
            e.replaceAll(list);
            return;
        }
        if (list.size() > MAX_HISTORY_ITEMS) {
            list = list.subList(0, MAX_HISTORY_ITEMS);
        }
        JSONArray arr = new JSONArray();
        for (JSONObject o : list) {
            arr.put(o);
        }
        sp.edit().putString(KEY_HISTORY, arr.toString()).apply();
    }

    private void legacyAddOrUpdate(String title, String cleanUrl, String iconUrl, String type, long pos, long dur,
                                     String key, String series, String season, String epNum) {
        List<JSONObject> list = legacyGetAll();
        JSONObject existing = null;
        String cleanKey = (key != null && !key.trim().isEmpty()) ? key.trim() : null;

        for (JSONObject o : list) {
            if (cleanUrl.equals(o.optString("url"))
                    || (cleanKey != null && cleanKey.startsWith("iptv:ep:") && cleanKey.equals(o.optString("key")))) {
                existing = o;
                break;
            }
        }

        long now = System.currentTimeMillis();
        if (existing != null) {
            try {
                existing.put("url", cleanUrl);
                if (title != null && !title.trim().isEmpty()) existing.put("title", title.trim());
                if (iconUrl != null && !iconUrl.trim().isEmpty()) existing.put("iconUrl", iconUrl.trim());
                if (type != null && !type.trim().isEmpty()) existing.put("type", type.trim());
                if (pos >= 0) existing.put("pos", pos);
                if (dur > 0) existing.put("dur", dur);
                if (cleanKey != null) existing.put("key", cleanKey);
                if (series != null && !series.trim().isEmpty()) existing.put("series", series.trim());
                if (season != null && !season.trim().isEmpty()) existing.put("season", season.trim());
                if (epNum != null && !epNum.trim().isEmpty()) existing.put("epNum", epNum.trim());
                existing.put("ts", now);
            } catch (JSONException ignored) {
            }
        } else {
            JSONObject o = new JSONObject();
            try {
                o.put("id", now);
                o.put("title", (title != null && !title.trim().isEmpty()) ? title.trim() : LinkStore.autoName(cleanUrl));
                o.put("url", cleanUrl);
                o.put("iconUrl", iconUrl != null ? iconUrl.trim() : "");
                o.put("type", type != null ? type.trim() : "vod");
                o.put("pos", Math.max(0, pos));
                o.put("dur", Math.max(0, dur));
                if (cleanKey != null) o.put("key", cleanKey);
                if (series != null && !series.trim().isEmpty()) o.put("series", series.trim());
                if (season != null && !season.trim().isEmpty()) o.put("season", season.trim());
                if (epNum != null && !epNum.trim().isEmpty()) o.put("epNum", epNum.trim());
                o.put("ts", now);
                list.add(0, o);
            } catch (JSONException ignored) {
            }
        }
        saveAll(list);
    }

    // ================================================================ internals

    private Engine openEngine(Context app) {
        try {
            File dir = app.getFilesDir();
            if (dir == null) return null;
            Engine e = new Engine(app, sp, dir, MAX_HISTORY_ITEMS);
            return e;
        } catch (Throwable t) {
            Log.e(TAG, "openEngine failed — using prefs fallback", t);
            return null;
        }
    }

    private Engine liveEngine() {
        Engine e = engine;
        if (e == null || useLegacy) return null;
        if (e.ensureLoadedUsable()) return e;
        useLegacy = true;
        Log.w(TAG, "growing store unavailable — prefs fallback (no data loss)");
        return null;
    }

    /** للاختبارات فقط: إفراغ ما هو معلّق على القرص. */
    static synchronized void __testFlush() {
        if (instance != null && instance.engine != null) instance.engine.flushNow();
    }

    /** للاختبارات فقط: إفراغ + إسقاط النسخة (محاكاة إعادة تشغيل العملية). */
    static synchronized void __testReset() {
        if (instance != null && instance.engine != null) {
            instance.engine.flushNow();
            instance.engine.shutdown();
        }
        instance = null;
    }

    // =================================================================== Engine

    /**
     * محرك السجل الإضافي لسجل المشاهدة: فهرس بالذاكرة + كتابة مؤجلة + سقف 200 عنصر + ضغط.
     */
    private static final class Engine {

        private final File file;
        private final File tmp;
        private final File legacyBackup;
        private final File legacyExtra;
        private final SharedPreferences sp;
        private final int maxItems;
        private final Object lock = new Object();
        private final LinkedHashMap<Long, JSONObject> index = new LinkedHashMap<>();
        private final ArrayList<String> pending = new ArrayList<>();
        private final ScheduledExecutorService io;

        private long syntheticKey = -1L;
        private long logLines = 0L;
        private boolean loaded = false;
        private boolean usable = false;
        private boolean needCompact = false;
        private ScheduledFuture<?> flushFuture = null;
        private int writeFailures = 0;

        Engine(Context app, SharedPreferences sp, File dir, int maxItems) {
            this.sp = sp;
            this.maxItems = maxItems;
            this.file = new File(dir, FILE_NAME);
            this.tmp = new File(dir, TMP_NAME);
            this.legacyBackup = new File(dir, LEGACY_BACKUP_NAME);
            this.legacyExtra = new File(dir, LEGACY_EXTRA_NAME);
            this.io = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "HistoryStore-io");
                t.setDaemon(true);
                return t;
            });
        }

        // ------------------------------------------------------------ lifecycle

        private void submit(Runnable r) {
            try {
                io.execute(r);
            } catch (Throwable t) {
                Log.e(TAG, "io submit failed", t);
            }
        }

        /**
         * يضمن التحميل ثم يعيد صلاحية المحرك. التحميل يجري على خيط المستدعي نفسه مرة واحدة
         * (قراءة ملف أو ترحيل) — بلا أي انتظار لخيط خلفي: الانتظار هنا كان يحجز خيط الواجهة
         * ثواني عند الإقلاع على جهاز مشغول بالـI/O فيولّد ANR (عطل «failed to complete startup»).
         */
        boolean ensureLoadedUsable() {
            synchronized (lock) {
                if (!loaded) loadLocked();
                return usable;
            }
        }

        void flushNow() {
            synchronized (lock) {
                if (!loaded) loadLocked();
                drainLocked();
            }
        }

        void shutdown() {
            synchronized (lock) {
                cancelFlushLocked();
            }
            try {
                io.shutdownNow();
            } catch (Throwable ignored) {
            }
        }

        // -------------------------------------------------------------- reading

        private void loadLocked() {
            if (loaded) return;
            try {
                recoverOldFileLocked();
                if (file.exists() && file.length() > 0L) {
                    logLines = readLogLocked(file);
                    usable = true;
                    loaded = true;
                    deleteQuietly(tmp);
                    trimLocked(false);
                    if (logLines > compactThreshold()) needCompact = true;
                    final boolean compact = needCompact || legacyBlobPresent();
                    if (compact) {
                        submit(() -> {
                            synchronized (lock) {
                                if (legacyBlobPresent()) cleanupLegacyAfterLoadLocked();
                                if (needCompact && pending.isEmpty()) compactLocked();
                            }
                        });
                    }
                    return;
                }
                usable = migrateOrStartLocked();
            } catch (Throwable t) {
                Log.e(TAG, "load failed: " + file, t);
                // إن وُجد الملف أصلاً فلا نرجع إلى prefs أبداً (الملف هو المصدر)
                usable = file.exists() && file.length() > 0L;
            } finally {
                loaded = true;
                lock.notifyAll();
            }
        }

        private long compactThreshold() {
            return Math.max(COMPACT_MIN_LINES, (long) index.size() * COMPACT_FACTOR);
        }

        private long readLogLocked(File f) {
            FileInputStream in = null;
            long lines = 0L;
            long lastGoodEnd = 0L;
            long consumed = 0L;
            byte[] buf = new byte[1 << 16];
            byte[] line = new byte[1 << 13];
            int lineLen = 0;
            int n;
            try {
                in = new FileInputStream(f);
                while ((n = in.read(buf)) > 0) {
                    for (int i = 0; i < n; i++) {
                        byte b = buf[i];
                        consumed++;
                        if (b == '\n') {
                            lines++;
                            applyLineBytesLocked(line, lineLen);
                            lineLen = 0;
                            lastGoodEnd = consumed;
                        } else if (b != '\r') {
                            if (lineLen == line.length) {
                                byte[] bigger = new byte[lineLen * 2];
                                System.arraycopy(line, 0, bigger, 0, lineLen);
                                line = bigger;
                            }
                            line[lineLen++] = b;
                        }
                    }
                }
                if (lastGoodEnd < consumed) {
                    Log.w(TAG, "dropping torn tail: keep=" + lastGoodEnd + " of=" + consumed);
                    truncateTo(f, lastGoodEnd);
                }
            } catch (Throwable t) {
                Log.e(TAG, "read store failed: " + f, t);
            } finally {
                closeQuietly(in);
            }
            return lines;
        }

        private void applyLineBytesLocked(byte[] line, int len) {
            if (len <= 0) return;
            try {
                String s = new String(line, 0, len, StandardCharsets.UTF_8).trim();
                if (s.isEmpty()) return;
                applyRecordLocked(new JSONObject(s), false);
            } catch (Throwable t) {
                Log.w(TAG, "skipping bad store line: " + t.getMessage());
            }
        }

        private static void truncateTo(File f, long length) {
            RandomAccessFile raf = null;
            try {
                raf = new RandomAccessFile(f, "rw");
                raf.setLength(Math.max(0L, length));
            } catch (Throwable t) {
                Log.e(TAG, "truncate tail failed", t);
            } finally {
                closeQuietly(raf);
            }
        }

        private void applyRecordLocked(JSONObject rec, boolean requeue) {
            if (rec.optInt("__clear", 0) == 1) {
                index.clear();
                if (requeue) enqueueLocked(OP_CLEAR);
                return;
            }
            if (rec.has("__del")) {
                long id = rec.optLong("__del", 0L);
                removeKeyLocked(id);
                if (requeue) enqueueLocked(delOp(id));
                return;
            }
            JSONObject o = rec.optJSONObject("o");
            if (o == null) return;
            long key = rec.optLong("k", Long.MIN_VALUE);
            long id = o.optLong("id", 0L);
            long mapKey = (key != Long.MIN_VALUE) ? key : (id > 0L ? id : (syntheticKey--));
            index.put(mapKey, o);
            if (requeue) enqueueLocked(upsertOp(o, mapKey));
        }

        List<JSONObject> snapshot() {
            synchronized (lock) {
                List<JSONObject> list = new ArrayList<>(index.values());
                Collections.sort(list, (a, b) -> Long.compare(b.optLong("ts"), a.optLong("ts")));
                if (!pending.isEmpty()) hurryFlushLocked();
                return list;
            }
        }

        /** إفراغ على خيط io الآن بدل انتظار المؤقّت. */
        private void hurryFlushLocked() {
            if (pending.isEmpty()) return;
            cancelFlushLocked();
            submit(this::drainTask);
        }

        // ------------------------------------------------------------ mutations

        void addOrUpdate(String title, String cleanUrl, String iconUrl, String type, long pos, long dur,
                         String key, String series, String season, String epNum) {
            synchronized (lock) {
                ensureLoadedLocked();
                long now = System.currentTimeMillis();
                String cleanKey = (key != null && !key.trim().isEmpty()) ? key.trim() : null;
                JSONObject existing = null;
                for (JSONObject o : index.values()) {
                    if (cleanUrl.equals(o.optString("url"))
                            || (cleanKey != null && cleanKey.startsWith("iptv:ep:") && cleanKey.equals(o.optString("key")))) {
                        existing = o;
                        break;
                    }
                }

                if (existing != null) {
                    try {
                        existing.put("url", cleanUrl);
                        if (title != null && !title.trim().isEmpty()) existing.put("title", title.trim());
                        if (iconUrl != null && !iconUrl.trim().isEmpty()) existing.put("iconUrl", iconUrl.trim());
                        if (type != null && !type.trim().isEmpty()) existing.put("type", type.trim());
                        if (pos >= 0) existing.put("pos", pos);
                        if (dur > 0) existing.put("dur", dur);
                        if (cleanKey != null) existing.put("key", cleanKey);
                        if (series != null && !series.trim().isEmpty()) existing.put("series", series.trim());
                        if (season != null && !season.trim().isEmpty()) existing.put("season", season.trim());
                        if (epNum != null && !epNum.trim().isEmpty()) existing.put("epNum", epNum.trim());
                        existing.put("ts", now);
                    } catch (JSONException ignored) {
                    }
                    long mkey = keyOfLocked(existing);
                    enqueueLocked(upsertOp(existing, mkey));
                    trimLocked(true);
                    return;
                }

                JSONObject o = new JSONObject();
                try {
                    o.put("id", now);
                    o.put("title", (title != null && !title.trim().isEmpty()) ? title.trim() : LinkStore.autoName(cleanUrl));
                    o.put("url", cleanUrl);
                    o.put("iconUrl", iconUrl != null ? iconUrl.trim() : "");
                    o.put("type", type != null ? type.trim() : "vod");
                    o.put("pos", Math.max(0, pos));
                    o.put("dur", Math.max(0, dur));
                    if (cleanKey != null) o.put("key", cleanKey);
                    if (series != null && !series.trim().isEmpty()) o.put("series", series.trim());
                    if (season != null && !season.trim().isEmpty()) o.put("season", season.trim());
                    if (epNum != null && !epNum.trim().isEmpty()) o.put("epNum", epNum.trim());
                    o.put("ts", now);
                } catch (JSONException ignored) {
                }

                long id = o.optLong("id", 0L);
                long mapKey;
                if (id > 0L) {
                    if (index.containsKey(id)) {
                        long cand = id;
                        while (index.containsKey(cand)) cand++;
                        try {
                            o.put("id", cand);
                        } catch (JSONException ignored) {
                        }
                        id = cand;
                    }
                    mapKey = id;
                } else {
                    mapKey = syntheticKey--;
                }
                index.put(mapKey, o);
                enqueueLocked(upsertOp(o, mapKey));
                trimLocked(true);
            }
        }

        void updatePosition(String cleanUrl, long pos, long dur) {
            synchronized (lock) {
                for (JSONObject o : index.values()) {
                    if (cleanUrl.equals(o.optString("url"))) {
                        try {
                            o.put("pos", pos);
                            if (dur > 0) o.put("dur", dur);
                            o.put("ts", System.currentTimeMillis());
                        } catch (JSONException ignored) {
                        }
                        enqueueLocked(upsertOp(o, keyOfLocked(o)));
                        return;
                    }
                }
            }
        }

        void delete(long id) {
            synchronized (lock) {
                ensureLoadedLocked();
                if (!removeKeyLocked(id)) return;
                enqueueLocked(delOp(id));
            }
        }

        void deleteMany(List<Long> ids) {
            if (ids == null || ids.isEmpty()) return;
            synchronized (lock) {
                ensureLoadedLocked();
                for (Long idObj : ids) {
                    if (idObj == null) continue;
                    long id = idObj;
                    if (removeKeyLocked(id)) {
                        enqueueLocked(delOp(id));
                    }
                }
            }
        }

        int deleteCompleted() {
            synchronized (lock) {
                ensureLoadedLocked();
                int removed = 0;
                boolean needCompactionOnly = false;
                Iterator<Map.Entry<Long, JSONObject>> it = index.entrySet().iterator();
                while (it.hasNext()) {
                    Map.Entry<Long, JSONObject> e = it.next();
                    JSONObject o = e.getValue();
                    if (isEntryCompleted(o)) {
                        it.remove();
                        removed++;
                        long id = o != null ? o.optLong("id", 0L) : 0L;
                        if (id > 0L) {
                            enqueueLocked(delOp(id));
                        } else {
                            needCompactionOnly = true;
                        }
                    }
                }
                if (needCompactionOnly) {
                    needCompact = true;
                    if (pending.isEmpty()) {
                        submit(this::drainTask);
                    }
                }
                return removed;
            }
        }

        void clearAll() {
            synchronized (lock) {
                ensureLoadedLocked();
                index.clear();
                enqueueLocked(OP_CLEAR);
            }
        }

        void replaceAll(List<JSONObject> list) {
            synchronized (lock) {
                ensureLoadedLocked();
                index.clear();
                enqueueLocked(OP_CLEAR);
                for (JSONObject o : list) {
                    if (o == null) continue;
                    long id = o.optLong("id", 0L);
                    long key = id > 0L ? id : (syntheticKey--);
                    index.put(key, o);
                    enqueueLocked(upsertOp(o, key));
                }
                trimLocked(true);
            }
        }

        /** يبقي أحدث maxItems عنصراً؛ tombstone=true يسجّل حذفاً نهائياً للمُزاح. */
        private void trimLocked(boolean tombstone) {
            if (maxItems <= 0 || index.size() <= maxItems) return;
            List<Map.Entry<Long, JSONObject>> entries = new ArrayList<>(index.entrySet());
            Collections.sort(entries, (a, b) -> Long.compare(b.getValue().optLong("ts", 0L), a.getValue().optLong("ts", 0L)));
            for (int i = maxItems; i < entries.size(); i++) {
                Map.Entry<Long, JSONObject> e = entries.get(i);
                index.remove(e.getKey());
                long id = e.getValue().optLong("id", 0L);
                if (tombstone && id > 0L) {
                    enqueueLocked(delOp(id));
                } else if (!tombstone) {
                    needCompact = true;
                }
            }
        }

        private long keyOfLocked(JSONObject o) {
            if (o == null) return Long.MIN_VALUE;
            long id = o.optLong("id", 0L);
            if (id > 0L && index.get(id) == o) return id;
            for (Map.Entry<Long, JSONObject> e : index.entrySet()) {
                if (e.getValue() == o) return e.getKey();
            }
            return id > 0L ? id : Long.MIN_VALUE;
        }

        private boolean removeKeyLocked(long id) {
            if (id > 0L) {
                boolean removed = index.remove(id) != null;
                if (removed) return true;
            }
            Iterator<Map.Entry<Long, JSONObject>> it = index.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Long, JSONObject> e = it.next();
                if (e.getValue().optLong("id", 0L) == id) {
                    it.remove();
                    return true;
                }
            }
            return false;
        }

        private boolean ensureLoadedLocked() {
            if (loaded) return usable;
            loadLocked();
            return usable;
        }

        // ------------------------------------------------------- migration / v2

        private boolean migrateOrStartLocked() {
            String raw = null;
            try {
                raw = (sp != null) ? sp.getString(KEY_HISTORY, null) : null;
            } catch (Throwable t) {
                Log.e(TAG, "reading legacy history failed", t);
            }
            boolean hasLegacy = raw != null && !raw.trim().isEmpty() && !raw.trim().equals("[]");
            if (!hasLegacy) {
                logLines = 0L;
                return true;
            }

            List<JSONObject> items = new ArrayList<>();
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) items.add(o);
                }
            } catch (Throwable t) {
                Log.e(TAG, "corrupt history JSON during migration", t);
            }

            index.clear();
            for (JSONObject o : items) {
                if (o == null) continue;
                long id = o.optLong("id", 0L);
                index.put(id > 0L ? id : (syntheticKey--), o);
            }
            trimLocked(false);

            if (!writeLegacyBackupLocked(raw)) {
                Log.e(TAG, "migration: could not keep legacy backup — staying on prefs");
                index.clear();
                return false;
            }
            if (!writeSnapshotVerifiedLocked()) {
                Log.e(TAG, "migration: new store write/verify failed — staying on prefs");
                index.clear();
                return false;
            }
            try {
                if (sp != null) sp.edit().remove(KEY_HISTORY).apply();
            } catch (Throwable t) {
                Log.e(TAG, "legacy key removal failed (harmless)", t);
            }
            logLines = index.size();
            Log.i(TAG, "migrated " + logLines + " history items to append-only store");
            return true;
        }

        private boolean legacyBlobPresent() {
            try {
                String raw = (sp != null) ? sp.getString(KEY_HISTORY, null) : null;
                return raw != null && !raw.trim().isEmpty() && !raw.trim().equals("[]");
            } catch (Throwable t) {
                return false;
            }
        }

        /**
         * بعد تحميل ناجح من الملف: الملف هو المصدر، ولا نحذف مفتاح prefs القديم هنا أبداً
         * (قد يكون استعادة نسخة احتياطية كتبته للتو). نكتفي بحفظ نسخة أصلية بايتية إن لم توجد.
         */
        private void cleanupLegacyAfterLoadLocked() {
            try {
                String raw = (sp != null) ? sp.getString(KEY_HISTORY, null) : null;
                if (raw == null || raw.trim().isEmpty() || raw.trim().equals("[]")) return;
                if (!legacyBackup.exists() || legacyBackup.length() == 0L) {
                    writeLegacyBackupLocked(raw);
                }
                // أي حمولة قديمة تظهر بعد الترحيل تُحفظ بايتياً أيضاً — لا تُفقد أبداً
                if (!sameContent(legacyExtra, raw)) {
                    writeBytesVerified(legacyExtra, raw.getBytes(StandardCharsets.UTF_8));
                }
                Log.i(TAG, "legacy prefs blob present while store file is authoritative (kept, not migrated)");
            } catch (Throwable t) {
                Log.e(TAG, "legacy cleanup failed", t);
            }
        }

        private static boolean sameContent(File f, String raw) {
            try {
                if (f == null || !f.exists()) return false;
                return Arrays.equals(readAllBytes(f), raw.getBytes(StandardCharsets.UTF_8));
            } catch (Throwable t) {
                return false;
            }
        }

        private boolean writeLegacyBackupLocked(String raw) {
            return writeBytesVerified(legacyBackup, raw.getBytes(StandardCharsets.UTF_8));
        }

        /** يكتب بايتات ثم يتحقق بقراءتها ومقارنتها قبل اعتبارها ناجحة. */
        private boolean writeBytesVerified(File target, byte[] bytes) {
            FileOutputStream fos = null;
            try {
                ensureParent();
                fos = new FileOutputStream(target, false);
                fos.write(bytes);
                fos.flush();
                fos.getFD().sync();
                fos.close();
                fos = null;
                if (target.length() != bytes.length) {
                    Log.e(TAG, "backup length mismatch: " + target.getName());
                    return false;
                }
                return Arrays.equals(readAllBytes(target), bytes);
            } catch (Throwable t) {
                Log.e(TAG, "backup write failed: " + target.getName(), t);
                return false;
            } finally {
                closeQuietly(fos);
            }
        }

        private boolean writeSnapshotVerifiedLocked() {
            FileOutputStream fos = null;
            OutputStreamWriter w = null;
            try {
                ensureParent();
                fos = new FileOutputStream(tmp, false);
                w = new OutputStreamWriter(fos, StandardCharsets.UTF_8);
                long expected = 0L;
                for (Map.Entry<Long, JSONObject> e : index.entrySet()) {
                    String line = upsertOp(e.getValue(), e.getKey());
                    if (line == null) return false;
                    w.write(line);
                    w.write('\n');
                    expected++;
                }
                w.flush();
                fos.getFD().sync();
                w.close();
                w = null;
                fos = null;

                if (!verifySnapshotFile(tmp, expected)) {
                    Log.e(TAG, "migration: snapshot verify failed");
                    deleteQuietly(tmp);
                    return false;
                }
                if (!replaceFile(tmp, file)) {
                    Log.e(TAG, "migration: snapshot rename failed");
                    deleteQuietly(tmp);
                    return false;
                }
                logLines = expected;
                return true;
            } catch (Throwable t) {
                Log.e(TAG, "snapshot write failed", t);
                deleteQuietly(tmp);
                return false;
            } finally {
                closeQuietly(w);
            }
        }

        private boolean verifySnapshotFile(File f, long expectedLines) {
            BufferedReader r = null;
            long lines = 0L;
            LinkedHashMap<Long, JSONObject> check = new LinkedHashMap<>();
            try {
                r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8), 1 << 16);
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.isEmpty()) continue;
                    lines++;
                    JSONObject rec = new JSONObject(line);
                    JSONObject o = rec.optJSONObject("o");
                    if (o == null) return false;
                    long key = rec.optLong("k", Long.MIN_VALUE);
                    long id = o.optLong("id", 0L);
                    check.put(key != Long.MIN_VALUE ? key : (id > 0L ? id : (Long.MIN_VALUE + lines)), o);
                }
            } catch (Throwable t) {
                Log.e(TAG, "snapshot verify read failed", t);
                return false;
            } finally {
                closeQuietly(r);
            }
            if (lines != expectedLines || check.size() != index.size()) return false;
            for (Long k : index.keySet()) {
                if (!check.containsKey(k)) return false;
            }
            return true;
        }

        // --------------------------------------------------------- write-behind

        private void enqueueLocked(String line) {
            if (line == null) return;
            pending.add(line);
            scheduleFlushLocked();
        }

        private void scheduleFlushLocked() {
            if (pending.isEmpty()) return;
            if (pending.size() >= HARD_FLUSH_OPS) {
                cancelFlushLocked();
                submit(this::drainTask);
                return;
            }
            if (flushFuture == null || flushFuture.isDone()) {
                try {
                    flushFuture = io.schedule(this::drainTask, FLUSH_DELAY_MS, TimeUnit.MILLISECONDS);
                } catch (Throwable t) {
                    Log.e(TAG, "flush scheduling failed", t);
                    flushFuture = null;
                }
            }
        }

        private void cancelFlushLocked() {
            if (flushFuture != null) {
                try {
                    flushFuture.cancel(false);
                } catch (Throwable ignored) {
                }
                flushFuture = null;
            }
        }

        private void drainTask() {
            synchronized (lock) {
                drainLocked();
            }
        }

        private void drainLocked() {
            flushFuture = null;
            if (!loaded) loadLocked();
            if (pending.isEmpty()) {
                if (needCompact) maybeCompactLocked();
                return;
            }
            ArrayList<String> ops = new ArrayList<>(pending);
            pending.clear();
            if (appendOpsLocked(ops)) {
                writeFailures = 0;
                maybeCompactLocked();
            } else {
                writeFailures++;
                pending.addAll(0, ops); // لا نفقد شيئاً: نعيد الطابور ونعيد المحاولة
                if (writeFailures <= MAX_WRITE_RETRIES) {
                    try {
                        flushFuture = io.schedule(this::drainTask, 2000L * writeFailures, TimeUnit.MILLISECONDS);
                    } catch (Throwable t) {
                        flushFuture = null;
                    }
                }
            }
        }

        private boolean appendOpsLocked(List<String> ops) {
            FileOutputStream fos = null;
            OutputStreamWriter w = null;
            try {
                ensureParent();
                fos = new FileOutputStream(file, true);
                w = new OutputStreamWriter(fos, StandardCharsets.UTF_8);
                for (int i = 0; i < ops.size(); i++) {
                    String op = ops.get(i);
                    if (OP_CLEAR.equals(op)) {
                        w.flush();
                        fos.getFD().sync();
                        w.close();
                        w = null;
                        fos = null;
                        truncateLocked();
                        logLines = 0L;
                        fos = new FileOutputStream(file, true);
                        w = new OutputStreamWriter(fos, StandardCharsets.UTF_8);
                        continue;
                    }
                    w.write(op);
                    w.write('\n');
                    logLines++;
                }
                w.flush();
                fos.getFD().sync();
                return true;
            } catch (Throwable t) {
                Log.e(TAG, "append failed for " + ops.size() + " ops", t);
                return false;
            } finally {
                closeQuietly(w);
            }
        }

        private void maybeCompactLocked() {
            if (pending.size() > 0) return;
            if (needCompact || logLines > compactThreshold()) {
                compactLocked();
            }
        }

        private void compactLocked() {
            long live = index.size();
            FileOutputStream fos = null;
            OutputStreamWriter w = null;
            try {
                ensureParent();
                fos = new FileOutputStream(tmp, false);
                w = new OutputStreamWriter(fos, StandardCharsets.UTF_8);
                for (Map.Entry<Long, JSONObject> e : index.entrySet()) {
                    String line = upsertOp(e.getValue(), e.getKey());
                    if (line == null) {
                        deleteQuietly(tmp);
                        return;
                    }
                    w.write(line);
                    w.write('\n');
                }
                w.flush();
                fos.getFD().sync();
                w.close();
                w = null;
                fos = null;
                if (!verifySnapshotFile(tmp, live)) {
                    Log.e(TAG, "compaction verify failed — keeping append log");
                    deleteQuietly(tmp);
                    return;
                }
                if (!replaceFile(tmp, file)) {
                    Log.e(TAG, "compaction rename failed — keeping append log");
                    deleteQuietly(tmp);
                    return;
                }
                logLines = live;
                needCompact = false;
            } catch (Throwable t) {
                Log.e(TAG, "compaction failed", t);
                deleteQuietly(tmp);
            } finally {
                closeQuietly(w);
            }
        }

        // ---------------------------------------------------------- small utils

        private void ensureParent() {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
        }

        private void truncateLocked() {
            FileOutputStream fos = null;
            try {
                fos = new FileOutputStream(file, false);
                fos.flush();
            } catch (Throwable t) {
                Log.e(TAG, "truncate failed", t);
            } finally {
                closeQuietly(fos);
            }
        }

        private static String upsertOp(JSONObject o, long key) {
            if (o == null) return null;
            try {
                JSONObject rec = new JSONObject();
                rec.put("o", o);
                if (o.optLong("id", 0L) <= 0L && key != Long.MIN_VALUE) {
                    rec.put("k", key);
                }
                return rec.toString();
            } catch (Throwable t) {
                Log.e(TAG, "serialize record failed", t);
                return null;
            }
        }

        private static String delOp(long id) {
            return "{\"__del\":" + id + "}";
        }

        private static void deleteQuietly(File f) {
            if (f == null) return;
            try {
                if (f.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            } catch (Throwable ignored) {
            }
        }

        private File oldFile() {
            return new File(file.getAbsolutePath() + ".old");
        }

        /** استبدال ذرّي متوافق مع كل الأنظمة (مع استرجاع .old عند الانقطاع). */
        private boolean replaceFile(File from, File to) {
            try {
                if (from.renameTo(to)) return true;
            } catch (Throwable ignored) {
            }
            File bak = oldFile();
            deleteQuietly(bak);
            boolean movedOld = !to.exists() || to.renameTo(bak);
            if (movedOld && from.renameTo(to)) {
                deleteQuietly(bak);
                return true;
            }
            if (!to.exists() && bak.exists()) {
                //noinspection ResultOfMethodCallIgnored
                bak.renameTo(to);
            }
            return false;
        }

        private void recoverOldFileLocked() {
            try {
                File bak = oldFile();
                if (!bak.exists() || bak.length() == 0L) {
                    deleteQuietly(bak);
                    return;
                }
                if (!file.exists() || file.length() == 0L) {
                    if (bak.renameTo(file)) {
                        Log.w(TAG, "restored store file from interrupted replace");
                        return;
                    }
                    Log.e(TAG, "could not restore store file from .old");
                    return;
                }
                deleteQuietly(bak);
            } catch (Throwable t) {
                Log.e(TAG, "recoverOldFile failed", t);
            }
        }

        private static byte[] readAllBytes(File f) throws Exception {
            FileInputStream in = null;
            try {
                in = new FileInputStream(f);
                ByteArrayOutputStream bos = new ByteArrayOutputStream(Math.max(64, (int) f.length()));
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                return bos.toByteArray();
            } finally {
                closeQuietly(in);
            }
        }
    }

    static void closeQuietly(java.io.Closeable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (Throwable ignored) {
        }
    }
}
