package com.myplyr.mobile;

import android.content.ComponentCallbacks2;
import android.content.Context;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * تخزين دائم على القرص لفهرس مسلسلات اشتراك IPTV (v7.9) — بديل ذاكرة TTL 12 ساعة فقط
 * في IptvSeriesIndexer التي كانت تفقد الفهرس عند إغلاق التطبيق وتفشل بصمت بلا إنترنت.
 *
 * الملف: filesDir/myplyr_series_index.json ببنية
 * {"v":1,"subId":..,"fetchedAt":..,"size":..,"items":[Entry,...]}
 * ملف الفهرس: المفتاح هو SeriesUtil.cleanForMatch(name) — نفس دالة المطابقة المستخدمة في
 * الفهرس/المكتبة/الإضافة اليدوية، فلا يلزم أي تطبيع إضافي عند الاستعلام.
 *
 * القواعد المتّبعة هنا:
 * - القراءة مرة واحدة وتُخزَّن خريطة ثابتة (immutable) داخل النسخة، ولا يُعاد التحميل إلا
 *   إذا تغيّر mtime/bytes الملف (أي كتابة من نسخة أخرى).
 * - الكتابة ذرّية: ملف .tmp ثم renameTo داخل نفس المجلد ⇒ لا يبقى ملف نصفه مكتوب أبداً.
 * - لا I/O على خيط الواجهة: التحميل والكتابة يجريان على خيوط عاملين، وأي استعلام من الخيط
 *   الرئيسي يعيد حالة الذاكرة الحالية فوراً بلا حجب (أول استدعاء لـget() يبدأ تحميلاً
 *   استباقياً في الخلفية، فتصبح البيانات جاهزة عادةً خلال أجزاء من الثانية).
 * - كل شيء ملفوف بـtry/catch: أي فشل يُسجَّل بـLog ولا يسقط التطبيق أبداً.
 */
public class SeriesIndexStore {

    private static final String TAG = "SeriesIndexStore";
    private static final String FILE_NAME = "myplyr_series_index.json";
    private static final int VERSION = 1;

    /** مدة صلاحية الفهرس — نفس TTL المستخدم في IptvSeriesIndexer. */
    private static final long TTL = 12L * 60L * 60L * 1000L;

    /** سقف JSON العنصر الخام — يمنع تضخم الملف؛ الحقول الأساسية (streamId/name/category) تبقى كاملة. */
    private static final int MAX_RAW_JSON = 4096;

    /** سقف حجم ملف الفهرس المقروء — حماية من ملف تالف/ضخم يستهلك الذاكرة. */
    private static final int MAX_FILE_BYTES = 8 * 1024 * 1024;

    /** خيط الكتابة: كل عمليات القرص المتعلقة بالحفظ تُرتَّب عليه (لا I/O من خيط الواجهة). */
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor();

    /** خيط التحميل الاستباقي. */
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor();

    /** single-flight للتحميل الخلفي: من ينجح بالـCAS هو من يحمّل. */
    private static final AtomicBoolean LOADING = new AtomicBoolean(false);

    /**
     * عدّاد عمليات الحفظ: أي تحميل بدأ قبل حفظ انتهى لاحقاً يُهمَل حتى لا يطمس ذاكرةً أحدث
     * (سيناريو: تحميل جارٍ من القرص بينما save() سبقه في الذاكرة).
     */
    private static final AtomicLong SAVE_SEQ = new AtomicLong(0);

    private static final Object LOCK = new Object();
    private static volatile SeriesIndexStore INSTANCE;

    // ---- الحالة داخل النسخة (cache خريطة ثابتة ⇒ قراءتها آمنة من أي خيط بلا قفل) ----
    private final Context app;
    private final File file;
    private final Object ioLock = new Object();

    private volatile Map<String, Entry> cache = Collections.emptyMap();
    private volatile long cacheFetchedAt = 0L;
    private volatile long cacheSubId = -1L;
    private volatile long cacheMtime = Long.MIN_VALUE;
    private volatile long cacheBytes = Long.MIN_VALUE;
    private volatile boolean loaded = false;

    private SeriesIndexStore(Context ctx) {
        Context c = (ctx != null) ? ctx.getApplicationContext() : null;
        app = (c != null) ? c : ctx;
        File dir = null;
        try {
            if (app != null) dir = app.getFilesDir();
        } catch (Exception e) {
            Log.w(TAG, "filesDir unavailable: " + e.getMessage());
        }
        file = (dir != null) ? new File(dir, FILE_NAME) : null;
        // تحميل استباقي في الخلفية عند أول إنشاء — الاستعلامات الأولى لا تُحجب ولا تقرأ القرص.
        if (file != null) startBackgroundLoad();
    }

    /** عنصر فهرس واحد: مسلسل من قائمة «get_series» مع مفتاح المطابقة. */
    public static class Entry {
        public long subId = -1;
        public String name = "";        // العنوان كما ورد من الاشتراك
        public String key = "";         // SeriesUtil.cleanForMatch(name)
        public String streamId = "";
        public String category = "";
        public String rawJson = "";     // JSON العنصر الخام إن توفّر (لا يتجاوز 4KB)

        public Entry() {
        }

        /** تمثيل العنصر كنص JSON — يعيد "" عند أي فشل (لا يرمي أبداً). */
        public String toJson() {
            try {
                return toJsonObject().toString();
            } catch (Exception e) {
                Log.w(TAG, "entry toJson failed: " + e.getMessage());
                return "";
            }
        }

        private JSONObject toJsonObject() {
            JSONObject o = new JSONObject();
            try {
                o.put("subId", subId);
                o.put("name", name != null ? name : "");
                o.put("key", key != null ? key : "");
                o.put("streamId", streamId != null ? streamId : "");
                o.put("category", category != null ? category : "");
                o.put("rawJson", capRaw(rawJson));
            } catch (JSONException ignored) {
            }
            return o;
        }

        /** قراءة عنصر من JSON — متسامحة مع الحقول الناقصة ومع null (لا ترمي أبداً). */
        public static Entry fromJson(JSONObject o) {
            Entry e = new Entry();
            if (o == null) return e;
            try {
                e.subId = o.optLong("subId", -1L);
                e.name = optText(o, "name");
                e.key = optText(o, "key");
                e.streamId = optText(o, "streamId");
                e.category = optText(o, "category");
                e.rawJson = capRaw(optText(o, "rawJson"));
                // مفتاح مفقود (ملف قديم/تالف جزئياً) ⇒ يُعاد حسابه من الاسم بنفس دالة التطبيع.
                if (e.key.isEmpty() && !e.name.isEmpty()) {
                    e.key = SeriesUtil.cleanForMatch(e.name);
                }
            } catch (Exception ex) {
                Log.w(TAG, "entry fromJson failed: " + ex.getMessage());
            }
            return e;
        }

        private static String optText(JSONObject o, String name) {
            try {
                String s = o.optString(name, "");
                return (s != null) ? s.trim() : "";
            } catch (Exception e) {
                return "";
            }
        }
    }

    public static void trimMemory(int level) {
        SeriesIndexStore s = INSTANCE;
        if (s != null && (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
                || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
                || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)) {
            s.trimInMemoryCache();
        }
    }

    /** Releases parsed in-memory series index under memory pressure (disk file stays intact). */
    void trimInMemoryCache() {
        cache = Collections.emptyMap();
        cacheMtime = Long.MIN_VALUE;
        cacheBytes = Long.MIN_VALUE;
        loaded = false;
    }

    /** النسخة الوحيدة لكل عملية (Application Context) — القراءة تُشارَك بين كل الشاشات. */
    public static SeriesIndexStore get(Context ctx) {
        SeriesIndexStore s = INSTANCE;
        if (s == null) {
            synchronized (LOCK) {
                s = INSTANCE;
                if (s == null) {
                    s = new SeriesIndexStore(ctx);
                    INSTANCE = s;
                }
            }
        }
        return s;
    }

    /** بناء عنصر جاهز: يحسب المفتاح من الاسم ويقصّ JSON الخام عند 4KB. */
    public static Entry build(long subId, String name, String streamId, String category, String rawJson) {
        Entry e = new Entry();
        try {
            e.subId = subId;
            e.name = (name != null) ? name.trim() : "";
            e.key = SeriesUtil.cleanForMatch(e.name);
            e.streamId = (streamId != null) ? streamId.trim() : "";
            e.category = (category != null) ? category.trim() : "";
            e.rawJson = capRaw(rawJson);
        } catch (Exception ex) {
            Log.w(TAG, "build failed: " + ex.getMessage());
        }
        return e;
    }

    /** هل يوجد فهرس مخزّن أحدث من 12 ساعة وله اشتراك معروف؟ */
    public boolean isFresh() {
        try {
            ensureLoaded();
            long ts = cacheFetchedAt;
            return !cache.isEmpty() && cacheSubId >= 0 && ts > 0 && (System.currentTimeMillis() - ts) < TTL;
        } catch (Exception e) {
            Log.w(TAG, "isFresh failed: " + e.getMessage());
            return false;
        }
    }

    /** هل الفهرس المخزّن صالح **ولهذا الاشتراك تحديداً**؟ (تغيّر الاشتراك ⇒ يُعاد الجلب) */
    public boolean isFreshFor(long subId) {
        try {
            ensureLoaded();
            return isFresh() && cacheSubId == subId;
        } catch (Exception e) {
            Log.w(TAG, "isFreshFor failed: " + e.getMessage());
            return false;
        }
    }

    /**
     * حفظ الفهرس ذرّياً مع fetchedAt = الآن.
     * حالة الذاكرة تُحدَّث فوراً على خيط المستدعي (بلا I/O)، والكتابة على القرص تُنفَّذ على
     * WRITER إن كان المستدعي على الخيط الرئيسي ⇒ لا تُحجب الواجهة ولا يحدث ANR.
     */
    public void save(java.util.Map<String, Entry> byKey, long subId) {
        try {
            final Map<String, Entry> snapshot = copyAndClean(byKey);
            final long now = System.currentTimeMillis();

            // (1) الذاكرة أولاً: isFresh() يرى الأثر مباشرة.
            SAVE_SEQ.incrementAndGet();
            cache = snapshot.isEmpty() ? Collections.<String, Entry>emptyMap()
                    : Collections.unmodifiableMap(snapshot);
            cacheFetchedAt = now;
            cacheSubId = subId;
            loaded = true;
            // ملاحظة: لا نلمس cacheMtime/cacheBytes هنا — الكتابة لم تصل القرص بعد، وبقاؤهما على
            // قيم الملف الحالي يجعل isUpToDate() صحيحاً فلا يُقرأ من القرص نسخة أقدم من الذاكرة.

            // (2) القرص بعد ذلك، على خيط عامل.
            final Runnable work = new Runnable() {
                @Override
                public void run() {
                    try {
                        synchronized (ioLock) {
                            writeAtomic(buildRootBytes(snapshot, subId, now));
                            if (file != null && file.exists()) {
                                cacheMtime = file.lastModified();
                                cacheBytes = file.length();
                            }
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "save worker failed: " + e.getMessage());
                    }
                }
            };
            if (isMainThread()) {
                WRITER.execute(work);
            } else {
                work.run();
            }
        } catch (Exception e) {
            Log.w(TAG, "save failed: " + e.getMessage());
        }
    }

    /** كل العناصر بوصفها خريطة (مفتاح صغير الحروف ← عنصر) غير قابلة للتعديل من الخارج. */
    public java.util.Map<String, Entry> loadAll() {
        try {
            ensureLoaded();
            Map<String, Entry> snap = cache;
            if (snap.isEmpty()) return Collections.emptyMap();
            return Collections.unmodifiableMap(new LinkedHashMap<>(snap));
        } catch (Exception e) {
            Log.w(TAG, "loadAll failed: " + e.getMessage());
            return Collections.emptyMap();
        }
    }

    /** بحث بعنوان المسلسل — يُطبَّع بنفس دالة المطابقة SeriesUtil.cleanForMatch. */
    public Entry find(String title) {
        try {
            ensureLoaded();
            String key = SeriesUtil.cleanForMatch(title);
            if (key.isEmpty()) return null;
            return cache.get(key);
        } catch (Exception e) {
            Log.w(TAG, "find failed: " + e.getMessage());
            return null;
        }
    }

    /** عدد العناصر المخزّنة فعلياً. */
    public int size() {
        try {
            ensureLoaded();
            return cache.size();
        } catch (Exception e) {
            Log.w(TAG, "size failed: " + e.getMessage());
            return 0;
        }
    }

    /** وقت آخر جلب ناجح (0 إن لا يوجد فهرس). */
    public long fetchedAt() {
        try {
            ensureLoaded();
            return cacheFetchedAt;
        } catch (Exception e) {
            return 0L;
        }
    }

    /** معرّف الاشتراك الذي ينتمي إليه الفهرس المخزّن (-1 إن لا يوجد). */
    public long savedSubId() {
        try {
            ensureLoaded();
            return cacheSubId;
        } catch (Exception e) {
            return -1L;
        }
    }

    /** حذف الفهرس من القرص ومن الذاكرة (مثلاً عند حذف الاشتراك). */
    public void clear() {
        try {
            SAVE_SEQ.incrementAndGet();
            synchronized (ioLock) {
                cache = Collections.emptyMap();
                cacheFetchedAt = 0L;
                cacheSubId = -1L;
                cacheMtime = -1L;
                cacheBytes = -1L;
                loaded = true;
            }
            final Runnable del = new Runnable() {
                @Override
                public void run() {
                    try {
                        if (file != null && file.exists() && !file.delete()) {
                            Log.w(TAG, "clear: could not delete " + file.getAbsolutePath());
                        }
                        if (file != null) {
                            File tmp = new File(file.getParentFile(), FILE_NAME + ".tmp");
                            if (tmp.exists()) tmp.delete();
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "clear worker failed: " + e.getMessage());
                    }
                }
            };
            if (isMainThread()) {
                WRITER.execute(del);
            } else {
                del.run();
            }
        } catch (Exception e) {
            Log.w(TAG, "clear failed: " + e.getMessage());
        }
    }

    /** حجم ملف الفهرس بالبايت (0 إن لم يوجد). */
    public long fileBytes() {
        try {
            return (file != null && file.exists()) ? file.length() : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    /** تهيئة استباقية اختيارية — تُستدعى عند فتح شاشة «مسلسلاتي» لتقليل أول قراءة. */
    public void preload() {
        ensureLoaded();
    }

    // ------------------------------------------------------------------ الوصول للقرص

    /**
     * يضمن أن الذاكرة محدّثة بالنسبة للملف.
     * على خيط عامل: يقرأ من القرص عند الحاجة. على الخيط الرئيسي: لا يقرأ شيئاً إطلاقاً،
     * بل يكتفي بإطلاق تحميل خلفي ويعيد حالة الذاكرة الحالية ⇒ لا I/O ولا حجب للواجهة.
     */
    private void ensureLoaded() {
        if (isUpToDate()) return;
        if (isMainThread()) {
            startBackgroundLoad();
            return;
        }
        synchronized (ioLock) {
            if (!isUpToDate()) loadFromDiskLocked();
        }
    }

    /** هل الذاكرة تطابق ملف القرص (نفس mtime/length)؟ */
    private boolean isUpToDate() {
        if (!loaded) return false;
        try {
            boolean exists = (file != null) && file.exists();
            long m = exists ? file.lastModified() : -1L;
            long b = exists ? file.length() : -1L;
            return m == cacheMtime && b == cacheBytes;
        } catch (Exception e) {
            return true; // فشل فحص الملف ⇒ نخدم من الذاكرة بدل تكرار القراءة
        }
    }

    private void startBackgroundLoad() {
        if (file == null) return;
        if (!LOADING.compareAndSet(false, true)) return; // يوجد تحميل جارٍ بالفعل
        LOADER.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    synchronized (ioLock) {
                        if (!isUpToDate()) loadFromDiskLocked();
                    }
                } catch (Exception e) {
                    Log.w(TAG, "background load failed: " + e.getMessage());
                } finally {
                    LOADING.set(false);
                }
            }
        });
    }

    /** قراءة الملف وبناء الخريطة — يُستدعى بشرط حجز ioLock. */
    private void loadFromDiskLocked() {
        long seq0 = SAVE_SEQ.get();
        long subId = -1L;
        long fetchedAt = 0L;
        long mtime = -1L;
        long bytes = -1L;
        Map<String, Entry> map = new LinkedHashMap<>();
        try {
            if (file == null) {
                publish(map, -1L, 0L, -1L, -1L);
                return;
            }
            boolean exists = file.exists();
            mtime = exists ? file.lastModified() : -1L;   // نُثبّت البصمة قبل القراءة،
            bytes = exists ? file.length() : -1L;         // فإن كُتب الملف أثناءها نُعيد القراءة لاحقاً.
            String raw = readRaw(file);
            if (!raw.trim().isEmpty()) {
                JSONObject root = null;
                try {
                    root = new JSONObject(raw);
                } catch (Exception ex) {
                    Log.w(TAG, "corrupt index json — attempting recovery: " + ex.getMessage());
                }
                if (root != null) {
                    subId = root.optLong("subId", -1L);
                    fetchedAt = root.optLong("fetchedAt", 0L);
                    JSONArray items = root.optJSONArray("items");
                    if (items != null) {
                        for (int i = 0; i < items.length(); i++) {
                            JSONObject o = items.optJSONObject(i);
                            if (o == null) continue;
                            try {
                                Entry e = Entry.fromJson(o);
                                if (e.key.isEmpty()) continue;
                                if (!map.containsKey(e.key)) map.put(e.key, e); // الأول يفوز (نفس سلوك الـindexer)
                            } catch (Exception ignored) {
                            }
                        }
                    }
                } else {
                    // استرجاع خفيف: التقاط كل JSONObject سليم يحمل مفتاحاً بدل فقد الفهرس بالكامل.
                    map.putAll(recover(raw));
                    if (!map.isEmpty()) {
                        fetchedAt = mtime > 0 ? mtime : System.currentTimeMillis();
                        Log.i(TAG, "recovered " + map.size() + " series entries from corrupt index");
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "load failed: " + e.getMessage());
        }

        // حفظ سبقنا على خيط آخر ⇒ الذاكرة أحدث من القرص، فلا نطمسها.
        if (SAVE_SEQ.get() != seq0) return;
        publish(map, subId, fetchedAt, mtime, bytes);
    }

    /** نشر لقطة جديدة — كل الحقول volatile فتُرى فوراً من أي خيط. */
    private void publish(Map<String, Entry> map, long subId, long fetchedAt, long mtime, long bytes) {
        cache = map.isEmpty() ? Collections.<String, Entry>emptyMap() : Collections.unmodifiableMap(map);
        cacheFetchedAt = fetchedAt;
        cacheSubId = subId;
        cacheMtime = mtime;
        cacheBytes = bytes;
        loaded = true;
    }

    private static String readRaw(File f) {
        FileInputStream in = null;
        try {
            long size = f.length();
            if (size <= 0) return "";
            if (size > MAX_FILE_BYTES) {
                Log.w(TAG, "index file too large (" + size + "B) — skipped");
                return "";
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(size, 1 << 20));
            in = new FileInputStream(f);
            byte[] buf = new byte[8192];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_FILE_BYTES) {
                    Log.w(TAG, "index file exceeded cap while reading — aborted");
                    return "";
                }
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Log.w(TAG, "read failed: " + e.getMessage());
            return "";
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception ignored) {}
            }
        }
    }

    /** كتابة ذرّية: tmp ثم renameTo داخل نفس المجلد (وإلا يبقى ملف نصفه مكتوب عند القتل). */
    private void writeAtomic(byte[] data) {
        if (file == null || data == null) return;
        File tmp = new File(file.getParentFile(), FILE_NAME + ".tmp");
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(tmp, false);
            fos.write(data);
            fos.flush();
            try {
                fos.getFD().sync();
            } catch (Exception ignored) {
            }
            fos.close();
            fos = null;
            if (!tmp.renameTo(file)) {
                // بعض الأنظمة لا تستبدل الهدف بـrenameTo ⇒ نحذف الهدف ثم نعيد المحاولة.
                if (file.exists() && !file.delete()) {
                    Log.w(TAG, "could not delete old index file before rename");
                }
                if (!tmp.renameTo(file)) {
                    Log.w(TAG, "atomic rename failed: " + file.getAbsolutePath());
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "write failed: " + e.getMessage());
        } finally {
            if (fos != null) {
                try { fos.close(); } catch (Exception ignored) {}
            }
            if (tmp.exists()) {
                try { tmp.delete(); } catch (Exception ignored) {}
            }
        }
    }

    /** بنية الملف: {"v":1,"subId":..,"fetchedAt":..,"size":..,"items":[...]}. */
    private static byte[] buildRootBytes(Map<String, Entry> byKey, long subId, long fetchedAt) {
        JSONObject root = new JSONObject();
        try {
            JSONArray items = new JSONArray();
            if (byKey != null) {
                for (Entry e : byKey.values()) {
                    if (e == null) continue;
                    items.put(e.toJsonObject());
                }
            }
            root.put("v", VERSION);
            root.put("subId", subId);
            root.put("fetchedAt", fetchedAt);
            root.put("size", items.length());
            root.put("items", items);
        } catch (JSONException e) {
            Log.w(TAG, "build root json failed: " + e.getMessage());
        }
        return root.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** نسخة نظيفة: تُسقط الفراغات وتُكمل المفاتيح الناقصة وتحذف المكرر. */
    private static Map<String, Entry> copyAndClean(Map<String, Entry> byKey) {
        Map<String, Entry> out = new LinkedHashMap<>();
        if (byKey == null || byKey.isEmpty()) return out;
        try {
            for (Map.Entry<String, Entry> m : byKey.entrySet()) {
                Entry e = m.getValue();
                if (e == null) continue;
                String k = (e.key != null && !e.key.isEmpty()) ? e.key.trim()
                        : (m.getKey() != null ? m.getKey().trim() : "");
                if (k.isEmpty() && e.name != null && !e.name.isEmpty()) {
                    k = SeriesUtil.cleanForMatch(e.name);
                }
                if (k.isEmpty()) continue;
                if (e.key == null || e.key.isEmpty()) e.key = k;
                if (out.containsKey(k)) continue;
                out.put(k, e);
            }
        } catch (Exception e) {
            Log.w(TAG, "copyAndClean failed: " + e.getMessage());
        }
        return out;
    }

    /** استرجاع عناصر من ملف تالف دون محلل JSON كامل — نفس أسلوب LinkStore. */
    private static Map<String, Entry> recover(String raw) {
        Map<String, Entry> map = new LinkedHashMap<>();
        try {
            int len = raw.length();
            int i = 0;
            while (i < len) {
                if (raw.charAt(i) != '{') {
                    i++;
                    continue;
                }
                int depth = 0;
                int end = -1;
                boolean inQuotes = false;
                boolean escape = false;
                for (int j = i; j < len; j++) {
                    char c = raw.charAt(j);
                    if (escape) {
                        escape = false;
                        continue;
                    }
                    if (c == '\\') {
                        escape = true;
                        continue;
                    }
                    if (c == '"') {
                        inQuotes = !inQuotes;
                        continue;
                    }
                    if (inQuotes) continue;
                    if (c == '{') {
                        depth++;
                    } else if (c == '}') {
                        depth--;
                        if (depth == 0) {
                            end = j;
                            break;
                        }
                    }
                }
                if (end < 0) break;
                try {
                    Entry e = Entry.fromJson(new JSONObject(raw.substring(i, end + 1)));
                    if (!e.key.isEmpty() && !map.containsKey(e.key)) map.put(e.key, e);
                } catch (Exception ignored) {
                }
                i = end + 1;
            }
        } catch (Exception e) {
            Log.w(TAG, "recover failed: " + e.getMessage());
        }
        return map;
    }

    /**
     * قصّ JSON العنصر الخام عند 4KB **بايت** (لا أحرف فقط) — يضمن أن البايتات ≤4096 ⇒ الأحرف ≤4096
     * أيضاً، فلا يتضخم الملف مع النصوص العربية. الحقول الأساسية (streamId/name/category) لا تُمسّ.
     */
    private static String capRaw(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        try {
            if (raw.length() <= MAX_RAW_JSON && raw.getBytes(StandardCharsets.UTF_8).length <= MAX_RAW_JSON) {
                return raw;
            }
            int lo = 0;
            int hi = Math.min(raw.length(), MAX_RAW_JSON);
            while (lo < hi) {
                int mid = (lo + hi + 1) >>> 1;
                if (raw.substring(0, mid).getBytes(StandardCharsets.UTF_8).length <= MAX_RAW_JSON) {
                    lo = mid;
                } else {
                    hi = mid - 1;
                }
            }
            // لا نقصّ في منتصف زوج surrogate فيبقى النص صالحاً حتى بعد القص.
            if (lo > 1 && lo < raw.length() && Character.isHighSurrogate(raw.charAt(lo - 1))) lo--;
            return raw.substring(0, lo);
        } catch (Exception e) {
            Log.w(TAG, "capRaw failed: " + e.getMessage());
            return "";
        }
    }

    private static boolean isMainThread() {
        try {
            Looper main = Looper.getMainLooper();
            return main != null && Looper.myLooper() == main;
        } catch (Exception e) {
            return false;
        }
    }
}
