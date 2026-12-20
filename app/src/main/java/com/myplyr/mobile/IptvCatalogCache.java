package com.myplyr.mobile;

import android.content.ComponentCallbacks2;
import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * كاش دائم على القرص لكتالوج IPTV (v7.9).
 *
 * الهدف: بعد تحميل واحد مع VPN، تتصفّح الأقسام/المسلسلات/الأفلام بدون VPN إطلاقاً.
 * الفكرة: cache-first — يُعرض المحتوى المحفوظ فوراً ثم يُحدَّث بصمت من الشبكة.
 *
 * البنية: ملف JSON واحد في filesDir:
 *   { v, entries: { "<subId|section|catId>": { ts, base, cats[], items[], truncated } } }
 *
 * - TTL 24 ساعة: بعده يُعتبر «قديم» فنُحدّث بصمت، لكن ما نمسح المحتوى (تصفح بدون شبكة).
 * - MAX_AGE 30 يوم: حدّ أقصى للاحتفاظ (يمنع تضخم الملف).
 * - كل عنصر يحفظ base (السيرفر الشغال وقت الحفظ)؛ عند اختلاف السيرفر نعيد كتابة
 *   بادئة streamUrl حتى لا تبقى روابط لسيرفر ميت.
 * - الكتابة دائماً على خيط خلفي + ملف .tmp ثم rename (ذرّي) — نفس نمط SeriesIndexStore.
 */
public class IptvCatalogCache {

    private static final String TAG = "IptvCatalogCache";
    private static final String FILE_NAME = "myplyr_iptv_catalog.json";
    private static final String VERSION = "2";

    /** بعد هذا العمر نُحدّث من الشبكة تلقائياً (مع إبقاء النسخة القديمة معروضة). */
    public static final long TTL = 24L * 60L * 60L * 1000L;
    /** حدّ الاحتفاظ الأقصى حتى لا يتضخّم الملف بلا فايدة. */
    private static final long MAX_AGE = 30L * 24L * 60L * 60L * 1000L;
    private static final int MAX_FILE_BYTES = 12 * 1024 * 1024;
    /** سقف عدد العناصر المحفوظة لكل (قسم × فئة) — يحدّ من طلب «الكل» العملاق. */
    public static final int MAX_ITEMS_PER_ENTRY = 6000;

    private static IptvCatalogCache instance;

    private final Context app;
    private final File file;
    private final Object lock = new Object();
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "iptv-catalog-cache-io");
        t.setDaemon(true);
        return t;
    });
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Map<Long, Long> clearedSubAt = new HashMap<>();
    private long clearedAllAt = 0L;
    private boolean loaded = false;
    private boolean dirty = false;

    private IptvCatalogCache(Context ctx) {
        this.app = ctx != null ? ctx.getApplicationContext() : null;
        File dir = (this.app != null) ? this.app.getFilesDir() : null;
        this.file = (dir != null) ? new File(dir, FILE_NAME) : null;
    }

    private IptvCatalogCache(File cacheFile) {
        this.app = null;
        this.file = cacheFile;
    }

    static IptvCatalogCache createForTesting(File cacheFile) {
        return new IptvCatalogCache(cacheFile);
    }

    public static synchronized IptvCatalogCache get(Context ctx) {
        if (instance == null) {
            instance = new IptvCatalogCache(ctx);
        }
        return instance;
    }

    public static synchronized void trimMemory(int level) {
        if (instance != null && (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
                || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)) {
            instance.trimInMemoryCache();
        }
    }

    /** Releases parsed in-memory catalog entries under memory pressure (disk cache stays intact). */
    void trimInMemoryCache() {
        boolean needFlush;
        synchronized (lock) {
            if (entries.isEmpty()) {
                return;
            }
            needFlush = dirty;
            if (!needFlush) {
                entries.clear();
                loaded = false;
            }
        }
        if (needFlush && file != null) {
            io.execute(() -> {
                flushToDisk();
                synchronized (lock) {
                    if (!dirty) {
                        entries.clear();
                        loaded = false;
                    }
                }
            });
        }
    }

    // ------------------------------------------------------------------ entry

    public static class Entry {
        public long ts;
        public String base = "";
        public final List<IptvModels.Category> cats = new ArrayList<>();
        public final List<IptvModels.Item> items = new ArrayList<>();
        public boolean truncated = false;

        public boolean isFresh() {
            return ts > 0 && (System.currentTimeMillis() - ts) < TTL;
        }

        public long ageMinutes() {
            return ts <= 0 ? Long.MAX_VALUE : (System.currentTimeMillis() - ts) / 60000L;
        }

        Entry copy() {
            Entry c = new Entry();
            c.ts = this.ts;
            c.base = this.base;
            c.truncated = this.truncated;
            c.cats.addAll(this.cats);
            c.items.addAll(this.items);
            return c;
        }
    }

    private static String key(long subId, String section, String catId) {
        return subId + "|" + (section == null ? "" : section) + "|" + (catId == null ? "all" : catId);
    }

    // ------------------------------------------------------------------ read

    /** تحميل الملف مرة واحدة (غير حاجب) — نداءه مبكر من الشاشة. */
    public void preload() {
        if (loaded || file == null) return;
        io.execute(() -> {
            synchronized (lock) {
                if (!loaded) loadFromDiskLocked();
            }
        });
    }

    public List<IptvModels.Category> cachedCats(Context ctx, long subId, String section, String base) {
        if (file == null) return null;
        ensureLoadedBlocking();
        Entry e;
        synchronized (lock) {
            e = entries.get(key(subId, section, "cats"));
            if (e == null) return null;
            if (e.cats.isEmpty()) return null;
        }
        return new ArrayList<>(e.cats);
    }

    /**
     * العناصر المحفوظة. إن اختلف السيرفر عن المحفوظ نعيد كتابة بادئة الروابط
     * حتى تبقى الروابط صالحة مع السيرفر الحالي.
     */
    public List<IptvModels.Item> cachedItems(Context ctx, long subId, String section, String catId, String base) {
        if (file == null) return null;
        ensureLoadedBlocking();
        Entry e;
        synchronized (lock) {
            e = entries.get(key(subId, section, catId));
            if (e == null || e.items.isEmpty()) return null;
        }
        List<IptvModels.Item> out = new ArrayList<>(e.items.size());
        String savedBase = e.base;
        boolean baseDiffers = base != null && savedBase != null && !savedBase.isEmpty() && !base.equals(savedBase);
        for (IptvModels.Item it : e.items) {
            out.add(baseDiffers ? rebase(it, savedBase, base) : it);
        }
        return out;
    }

    public boolean isFresh(Context ctx, long subId, String section, String catId) {
        if (file == null) return false;
        ensureLoadedBlocking();
        synchronized (lock) {
            Entry e = entries.get(key(subId, section, catId));
            return e != null && e.isFresh();
        }
    }

    public long entryAgeMinutes(Context ctx, long subId, String section, String catId) {
        if (file == null) return Long.MAX_VALUE;
        ensureLoadedBlocking();
        synchronized (lock) {
            Entry e = entries.get(key(subId, section, catId));
            return (e != null) ? e.ageMinutes() : Long.MAX_VALUE;
        }
    }

    public int entryCount() {
        ensureLoadedBlocking();
        synchronized (lock) {
            return entries.size();
        }
    }

    public long fileBytes() {
        return (file != null && file.exists()) ? file.length() : 0L;
    }

    // ----------------------------------------------------------------- write

    public void putCats(long subId, String section, String base, List<IptvModels.Category> cats) {
        if (cats == null || cats.isEmpty()) return;
        String k = key(subId, section, "cats");
        List<IptvModels.Category> copy = new ArrayList<>(cats.size());
        for (IptvModels.Category c : cats) {
            if (c != null) copy.add(c);
        }
        if (copy.isEmpty()) return;
        synchronized (lock) {
            Entry e = entries.get(k);
            if (e == null) {
                e = new Entry();
                entries.put(k, e);
            }
            e.cats.clear();
            e.cats.addAll(copy);
            e.base = base != null ? base : "";
            e.ts = System.currentTimeMillis();
            dirty = true;
            pruneLocked();
        }
        if (file != null) {
            io.execute(this::flushToDisk);
        }
    }

    public void putItems(long subId, String section, String catId, String base,
                         List<IptvModels.Item> items, boolean truncated) {
        if (items == null || items.isEmpty()) return;
        String k = key(subId, section, catId);
        int n = Math.min(items.size(), MAX_ITEMS_PER_ENTRY);
        List<IptvModels.Item> copy = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            IptvModels.Item it = items.get(i);
            if (it != null) copy.add(it);
        }
        if (copy.isEmpty()) return;
        synchronized (lock) {
            Entry e = entries.get(k);
            if (e == null) {
                e = new Entry();
                entries.put(k, e);
            }
            e.items.clear();
            e.items.addAll(copy);
            e.truncated = truncated;
            e.base = base != null ? base : "";
            e.ts = System.currentTimeMillis();
            dirty = true;
            pruneLocked();
        }
        if (file != null) {
            io.execute(this::flushToDisk);
        }
    }

    public void clear(long subId) {
        final String prefix = subId + "|";
        final long now = System.currentTimeMillis();
        synchronized (lock) {
            clearedSubAt.put(subId, now);
            List<String> drop = new ArrayList<>();
            for (String k : entries.keySet()) {
                if (k.startsWith(prefix)) drop.add(k);
            }
            for (String k : drop) entries.remove(k);
            dirty = true;
        }
        if (file != null) {
            io.execute(this::flushToDisk);
        }
    }

    public void clearAll() {
        final long now = System.currentTimeMillis();
        synchronized (lock) {
            clearedAllAt = now;
            clearedSubAt.clear();
            entries.clear();
            loaded = true;
            dirty = true;
        }
        if (file != null) {
            io.execute(this::flushToDisk);
        }
    }

    /** Test-only helper to await queued background disk writes deterministically. */
    void awaitPendingWritesForTesting() {
        try {
            io.submit(() -> { }).get(5, TimeUnit.SECONDS);
        } catch (Throwable ignored) {
        }
    }

    // --------------------------------------------------------------- helpers

    private IptvModels.Item rebase(IptvModels.Item it, String oldBase, String newBase) {
        String url = it.streamUrl;
        if (url != null && !url.isEmpty() && oldBase != null && !oldBase.isEmpty() && url.startsWith(oldBase)) {
            url = newBase + url.substring(oldBase.length());
        }
        return new IptvModels.Item(it.id, it.name, it.iconUrl, it.containerExt, it.type,
                url, it.categoryId, it.num, it.rating, it.year);
    }

    private void ensureLoadedBlocking() {
        if (loaded || file == null) return;
        synchronized (lock) {
            if (!loaded) loadFromDiskLocked();
        }
    }

    private void pruneLocked() {
        long now = System.currentTimeMillis();
        List<String> drop = new ArrayList<>();
        for (Map.Entry<String, Entry> me : entries.entrySet()) {
            if (me.getValue() == null || me.getValue().ts <= 0 || (now - me.getValue().ts) > MAX_AGE) {
                drop.add(me.getKey());
            }
        }
        for (String k : drop) entries.remove(k);
    }

    // ------------------------------------------------------------ disk store

    private void loadFromDiskLocked() {
        loaded = true;
        if (file == null || !file.exists()) return;
        try {
            if (file.length() > MAX_FILE_BYTES) {
                Log.w(TAG, "catalog cache too large, ignoring: " + file.length());
                return;
            }
            String json = readAll(file);
            if (json == null || json.trim().isEmpty()) return;
            JSONObject root = new JSONObject(json);
            if (!VERSION.equals(root.optString("v"))) return;
            JSONObject map = root.optJSONObject("entries");
            if (map == null) return;
            for (java.util.Iterator<String> it = map.keys(); it.hasNext(); ) {
                String k = it.next();
                JSONObject o = map.optJSONObject(k);
                if (o == null) continue;
                Entry e = new Entry();
                e.ts = o.optLong("ts", 0L);
                if (e.ts <= 0) continue;
                if (clearedAllAt > 0 && e.ts <= clearedAllAt) continue;
                long entrySubId = parseSubIdFromKey(k);
                Long subCleared = clearedSubAt.get(entrySubId);
                if (subCleared != null && e.ts <= subCleared) continue;

                e.base = o.optString("base", "");
                e.truncated = o.optBoolean("truncated", false);
                JSONArray cats = o.optJSONArray("cats");
                if (cats != null) {
                    for (int i = 0; i < cats.length(); i++) {
                        JSONObject c = cats.optJSONObject(i);
                        if (c == null) continue;
                        IptvModels.Category cat = new IptvModels.Category(
                                c.optString("id"), c.optString("name"));
                        e.cats.add(cat);
                    }
                }
                JSONArray items = o.optJSONArray("items");
                if (items != null) {
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject oo = items.optJSONObject(i);
                        if (oo == null) continue;
                        String itemType = oo.optString("type");
                        String itemExt = oo.optString("ext");
                        String itemUrl = oo.optString("url");
                        if ("live".equalsIgnoreCase(itemType)) {
                            itemExt = LiveStreamHelper.normalizeContainerExt("live", itemExt);
                            itemUrl = LiveStreamHelper.sanitizeXtreamLiveUrl(itemUrl);
                        }
                        IptvModels.Item item = new IptvModels.Item(
                                oo.optString("id"),
                                oo.optString("name"),
                                oo.optString("icon"),
                                itemExt,
                                itemType,
                                itemUrl,
                                oo.optString("cat"),
                                oo.optInt("num", i + 1),
                                oo.optString("rating", ""),
                                oo.optString("year", ""));
                        item.plot = oo.optString("plot", "");
                        item.added = oo.optLong("added", 0L);
                        item.genre = oo.optString("genre", "");
                        e.items.add(item);
                    }
                }
                // Preserve newer in-memory entries written before preload/disk load finished.
                Entry existing = entries.get(k);
                if (existing == null || e.ts > existing.ts) {
                    entries.put(k, e);
                }
            }
            pruneLocked();
        } catch (Throwable t) {
            Log.w(TAG, "load failed: " + t);
        }
    }

    private static long parseSubIdFromKey(String k) {
        if (k == null) return Long.MIN_VALUE;
        int sep = k.indexOf('|');
        if (sep <= 0) return Long.MIN_VALUE;
        try {
            return Long.parseLong(k.substring(0, sep));
        } catch (Throwable ignored) {
            return Long.MIN_VALUE;
        }
    }

    private void flushToDisk() {
        Map<String, Entry> snapshot;
        synchronized (lock) {
            if (!loaded && file != null) {
                loadFromDiskLocked();
            }
            if (!dirty || file == null) return;
            pruneLocked();
            snapshot = new LinkedHashMap<>(entries.size());
            for (Map.Entry<String, Entry> me : entries.entrySet()) {
                if (me.getValue() != null) {
                    snapshot.put(me.getKey(), me.getValue().copy());
                }
            }
            dirty = false;
        }
        writeSnapshotToDisk(snapshot);
    }

    private void writeSnapshotToDisk(Map<String, Entry> snapshot) {
        if (file == null || snapshot == null) return;
        try {
            JSONObject root = new JSONObject();
            root.put("v", VERSION);
            JSONObject map = new JSONObject();
            long now = System.currentTimeMillis();
            for (Map.Entry<String, Entry> me : snapshot.entrySet()) {
                Entry e = me.getValue();
                if (e == null || e.ts <= 0 || (now - e.ts) > MAX_AGE) continue;
                JSONObject o = new JSONObject();
                o.put("ts", e.ts);
                o.put("base", e.base);
                o.put("truncated", e.truncated);
                JSONArray cats = new JSONArray();
                for (IptvModels.Category c : e.cats) {
                    JSONObject cj = new JSONObject();
                    cj.put("id", c.id);
                    cj.put("name", c.name);
                    cats.put(cj);
                }
                o.put("cats", cats);
                JSONArray items = new JSONArray();
                for (IptvModels.Item it : e.items) {
                    JSONObject ij = new JSONObject();
                    ij.put("id", it.id);
                    ij.put("name", it.name);
                    ij.put("icon", it.iconUrl != null ? it.iconUrl : "");
                    ij.put("ext", it.containerExt != null ? it.containerExt : "");
                    ij.put("type", it.type != null ? it.type : "");
                    ij.put("url", it.streamUrl != null ? it.streamUrl : "");
                    ij.put("cat", it.categoryId != null ? it.categoryId : "");
                    ij.put("num", it.num);
                    ij.put("added", it.added);
                    ij.put("rating", it.rating != null ? it.rating : "");
                    ij.put("year", it.year != null ? it.year : "");
                    ij.put("plot", (it.type != null && ("vod".equals(it.type) || "series".equals(it.type)) && it.plot != null ? it.plot : ""));
                    ij.put("genre", it.genre != null ? it.genre : "");
                    items.put(ij);
                }
                o.put("items", items);
                map.put(me.getKey(), o);
            }
            root.put("entries", map);
            String out = root.toString();
            if (out.length() > MAX_FILE_BYTES) {
                // ملف ضخم: نحتفظ فقط بالأقسام + أصغر الأقسام بدل الكتابة («load more» يبقي من الشبكة)
                Log.w(TAG, "catalog cache would exceed cap (" + out.length() + ") — trimming items");
                out = trimToCap(root, map);
                if (out == null) {
                    return;
                }
            }
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            File tmp = new File(parent, file.getName() + ".tmp");
            writeAll(tmp, out);
            if (!tmp.renameTo(file)) {
                // بعض الأنظمة ترفض rename فوق ملف موجود
                if (file.exists() && !file.delete()) {
                    Log.w(TAG, "cannot replace cache file");
                    return;
                }
                if (!tmp.renameTo(file)) {
                    Log.w(TAG, "rename failed");
                    return;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "save failed: " + t);
        }
    }

    /**
     * اقتطاع عند تجاوز السقف: نحتفظ بكل الأقسام، ونحذف أكبر مدخلات العناصر تدريجياً
     * (الأكبر أولاً) حتى يدخل الملف تحت السقف. المدخل المحذوف يُعاد جلبه من الشبكة
     * بتمرير صفحات (load more) بلا أثر على باقي الكاش.
     */
    private String trimToCap(JSONObject root, JSONObject map) {
        try {
            List<String> itemKeys = new ArrayList<>();
            for (java.util.Iterator<String> it = map.keys(); it.hasNext(); ) {
                String k = it.next();
                if (!k.endsWith("|cats")) itemKeys.add(k);
            }
            // من الأكبر للأصغر: نحذف أول ما ينقذ أكبر قدر من الحجم
            Collections.sort(itemKeys, new java.util.Comparator<String>() {
                @Override
                public int compare(String a, String b) {
                    return Integer.compare(sizeOf(map, b), sizeOf(map, a));
                }
            });
            for (String k : itemKeys) {
                map.remove(k);
                String candidate = root.toString();
                if (candidate.length() <= MAX_FILE_BYTES) {
                    return candidate;
                }
            }
            String last = root.toString();
            return (last.length() <= MAX_FILE_BYTES) ? last : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static int sizeOf(JSONObject map, String k) {
        JSONObject o = map.optJSONObject(k);
        if (o == null) return 0;
        JSONArray arr = o.optJSONArray("items");
        return (arr != null) ? arr.length() : 0;
    }

    private static String readAll(File f) {
        InputStream in = null;
        try {
            in = new FileInputStream(f);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toString("UTF-8");
        } catch (Throwable t) {
            return null;
        } finally {
            closeQuietly(in);
        }
    }

    private static void writeAll(File f, String content) {
        OutputStream out = null;
        try {
            out = new FileOutputStream(f);
            out.write(content.getBytes("UTF-8"));
            out.flush();
        } catch (Throwable ignored) {
        } finally {
            closeQuietly(out);
        }
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (Throwable ignored) {
        }
    }
}
