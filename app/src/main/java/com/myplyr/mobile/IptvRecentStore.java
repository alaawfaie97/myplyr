package com.myplyr.mobile;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * v7.16.0: فهرس «نزل مؤخراً» — يحفظ أحدث العناصر المضافَة لكل اشتراك/قسم حسب وقت الإضافة
 * الذي يعلنه المزوّد (حقل added / last_modified).
 *
 * لماذا فهرس محلي؟ لأن لوحات Xtream لا تدعم الترتيب ولا &start (World 8K مثلاً تُرجِع
 * 185,933 فيلماً = 72MB في كل طلب بلا فرز) ⇒ «الأحدث» لا يُستخرج إلا بقراءة الكتالوج
 * كاملاً مرة واحدة. الفهرس يُبنى بـ(IptvApiClient.scanTopRecent) مرة واحدة ثم يُحدَّث
 * تلقائياً من أي قسم يتصفّحه المستخدم بلا تنزيل إضافي.
 *
 * المفتاح: subId + section (معرّفات المزوّد لا تصلح كأساس مشترك بين الاشتراكات).
 */
public final class IptvRecentStore {

    private static final String FILE_NAME = "myplyr_iptv_recent.json";
    private static final int MAX_PER_KEY = 300;
    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();

    private IptvRecentStore() {
    }

    private static String key(long subId, String section) {
        return subId + "|" + (section == null ? "" : section);
    }

    /** إضافة/تحديث عناصر — يحتفظ بالأحدث فقط (بلا حجب الواجهة). */
    public static void merge(Context ctx, long subId, String section, List<IptvModels.Item> items) {
        if (ctx == null || items == null || items.isEmpty()) return;
        final Context app = ctx.getApplicationContext();
        final List<IptvModels.Item> copy = new ArrayList<>(items);
        io.execute(() -> {
            synchronized (LOCK) {
                Map<String, List<IptvModels.Item>> all = load(app);
                String k = key(subId, section);
                List<IptvModels.Item> cur = all.get(k);
                if (cur == null) cur = new ArrayList<>();
                LinkedHashMap<String, IptvModels.Item> byId = new LinkedHashMap<>();
                for (IptvModels.Item it : cur) {
                    if (it != null && it.id != null) byId.put(it.id, it);
                }
                for (IptvModels.Item it : copy) {
                    if (it == null || it.id == null || it.id.isEmpty() || it.added <= 0) continue;
                    IptvModels.Item prev = byId.get(it.id);
                    if (prev == null || it.added > prev.added) byId.put(it.id, it);
                }
                List<IptvModels.Item> merged = new ArrayList<>(byId.values());
                merged.sort((a, b) -> Long.compare(b.added, a.added));
                if (merged.size() > MAX_PER_KEY) merged = new ArrayList<>(merged.subList(0, MAX_PER_KEY));
                all.put(k, merged);
                save(app, all);
            }
        });
    }

    /** استبدال كامل (بعد مسح كامل للكتالوج). */
    public static void replace(Context ctx, long subId, String section, List<IptvModels.Item> items) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext();
        final List<IptvModels.Item> copy = items == null ? new ArrayList<>() : new ArrayList<>(items);
        io.execute(() -> {
            synchronized (LOCK) {
                Map<String, List<IptvModels.Item>> all = load(app);
                List<IptvModels.Item> keepOnly = new ArrayList<>();
                for (IptvModels.Item it : copy) {
                    if (it != null && it.id != null && !it.id.isEmpty() && it.added > 0) keepOnly.add(it);
                }
                keepOnly.sort((a, b) -> Long.compare(b.added, a.added));
                if (keepOnly.size() > MAX_PER_KEY) keepOnly = new ArrayList<>(keepOnly.subList(0, MAX_PER_KEY));
                all.put(key(subId, section), keepOnly);
                save(app, all);
            }
        });
    }

    /** قراءة متزامنة سريعة (ملف صغير) — تُستدعى من خيط خلفي عادة. */
    public static List<IptvModels.Item> list(Context ctx, long subId, String section) {
        if (ctx == null) return new ArrayList<>();
        Map<String, List<IptvModels.Item>> all = load(ctx.getApplicationContext());
        List<IptvModels.Item> out = all.get(key(subId, section));
        return out == null ? new ArrayList<>() : new ArrayList<>(out);
    }

    /** نسخة غير حاجبة للواجهة. */
    public static void listAsync(Context ctx, long subId, String section, java.util.function.Consumer<List<IptvModels.Item>> cb) {
        if (ctx == null) {
            if (cb != null) cb.accept(new ArrayList<>());
            return;
        }
        final Context app = ctx.getApplicationContext();
        io.execute(() -> {
            List<IptvModels.Item> res = list(app, subId, section);
            if (cb != null) ui.post(() -> cb.accept(res));
        });
    }

    /** آخر وقت تحديث الفهرس (0 = لا يوجد). */
    public static long updatedAt(Context ctx, long subId, String section) {
        File f = new File(ctx.getApplicationContext().getFilesDir(), FILE_NAME);
        if (!f.exists()) return 0L;
        return f.lastModified();
    }

    public static void clearAll(Context ctx) {
        File f = new File(ctx.getApplicationContext().getFilesDir(), FILE_NAME);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    // ------------------------------------------------------------------ ملف

    private static Map<String, List<IptvModels.Item>> load(Context ctx) {
        Map<String, List<IptvModels.Item>> out = new LinkedHashMap<>();
        File f = new File(ctx.getFilesDir(), FILE_NAME);
        if (!f.exists()) return out;
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            byte[] buf = new byte[(int) Math.min(raf.length(), 8L * 1024 * 1024)];
            raf.readFully(buf);
            JSONObject root = new JSONObject(new String(buf, StandardCharsets.UTF_8));
            java.util.Iterator<String> keys = root.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                JSONArray arr = root.optJSONArray(k);
                List<IptvModels.Item> items = new ArrayList<>();
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        IptvModels.Item it = new IptvModels.Item(
                                o.optString("id"),
                                o.optString("name"),
                                o.optString("icon", ""),
                                o.optString("ext", ""),
                                o.optString("type", ""),
                                o.optString("stream", ""),
                                o.optString("cat", ""),
                                o.optInt("num", i + 1),
                                o.optString("rating", ""),
                                o.optString("year", ""));
                        it.added = o.optLong("added", 0L);
                        items.add(it);
                    }
                }
                out.put(k, items);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void save(Context ctx, Map<String, List<IptvModels.Item>> all) {
        JSONObject root = new JSONObject();
        try {
            for (Map.Entry<String, List<IptvModels.Item>> e : all.entrySet()) {
                JSONArray arr = new JSONArray();
                List<IptvModels.Item> items = e.getValue();
                if (items == null) items = Collections.emptyList();
                for (IptvModels.Item it : items) {
                    if (it == null) continue;
                    JSONObject o = new JSONObject();
                    o.put("id", it.id != null ? it.id : "");
                    o.put("name", it.name != null ? it.name : "");
                    o.put("icon", it.iconUrl != null ? it.iconUrl : "");
                    o.put("ext", it.containerExt != null ? it.containerExt : "");
                    o.put("type", it.type != null ? it.type : "");
                    o.put("stream", it.streamUrl != null ? it.streamUrl : "");
                    o.put("cat", it.categoryId != null ? it.categoryId : "");
                    o.put("num", it.num);
                    o.put("rating", it.rating != null ? it.rating : "");
                    o.put("year", it.year != null ? it.year : "");
                    o.put("added", it.added);
                    arr.put(o);
                }
                root.put(e.getKey(), arr);
            }
            File f = new File(ctx.getFilesDir(), FILE_NAME);
            File tmp = new File(ctx.getFilesDir(), FILE_NAME + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(root.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(f)) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                //noinspection ResultOfMethodCallIgnored
                tmp.renameTo(f);
            }
        } catch (Exception ignored) {
        }
    }
}
