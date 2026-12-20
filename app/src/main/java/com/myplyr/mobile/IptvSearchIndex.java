package com.myplyr.mobile;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import com.myplyr.mobile.i18n.T;

/**
 * v7.12.6: فهرس بحث شامل للكتالوج (IPTV).
 *
 * المشكلة المُعالجة: شاشة التصفّح تجلب صفحة واحدة (400 عنصر) والبحث يفلتر
 * المعروض فقط. مع مزوّد فيه 13,561 مسلسلاً، أي مسلسل ترتيبه فوق 400
 * (مثل Supernatural رقم 4,945) لا يمكن الوصول إليه بالبحث إطلاقاً.
 *
 * الحل: فهرس خفيف على القرص يحتوي (المعرّف · الاسم · الصورة · التصنيف · الترتيب)
 * لكل عنصر في الكتالوج، فيصير البحث فورياً على الكل بدل المعروض فقط.
 * الفهرس لا يخزّن الروابط ولا الحبكات، فحجمه جزء صغير من حجم كتالوج المزوّد
 * (≈1MB لكل 13,500 مسلسل مقابل 12.5MB لقائمة المزوّد الكاملة) — لذلك لا يصطدم
 * بسقف كاش الكتالوج (12MB).
 */
public class IptvSearchIndex {

    private static final String TAG = "IptvSearchIndex";

    /** حجم الصفحة عند البناء — نفس حجم صفحة شاشة التصفّح. */
    private static final int PAGE = 400;
    /**
     * v7.12.8: كان 150 ⇒ سقف صامت عند 60,000 عنصراً. الاشتراك القديم
     * (13,561 مسلسلاً = 34 صفحة) لم يكشفه، أما كتالوج فيه 63,705 مسلسلاً
     * فتوقّف الفهرس عند 60,000 وضاعت 3,705 (5.8%) بلا أي إشارة.
     * التوقّف الطبيعي هو نهاية الكتالوج (صفحة أقصر من PAGE)؛ وهذا الحد
     * شبكة أمان ضد لوحة تُرجع دفعات كاملة إلى ما لا نهاية.
     */
    private static final int MAX_PAGES = 1000;
    /**
     * سقف الحجم الحقيقي: القياس الفعلي ≈134 بايت للعنصر، فـ80,000 عنصر
     * ≈10.7MB أي تحت سقف التخزين (12MB). عند بلوغه يُكتب الفهرس ويُعلَّم
     * «ناقص» (partialMarker) بدل أن يبدو كاملاً وهو ليس كذلك.
     */
    /**
     * v7.12.14: سقف العناصر بالفهرس الواحد.
     *
     * كان 80,000 من زمن الترقيم (صفحة×صفحات). صار الجلب طلباً واحداً يقرأ
     * الكتالوج كاملاً، فسقف 80,000 يجعل قسم الأفلام (157,960 فيلم عند مزوّد
     * علاء) يُعلَّم «ناقصاً» مع أنه نُزّل كاملاً — إنذار كاذب يُجبر على إعادة
     * البناء كل مرة. 250,000 يغطّي الواقع بهامش ويمنع أي كتالوج شاذ من أكل
     * الذاكرة (المقاس الفعلي: مسلسلات 8.5MB · أفلام 21.8MB · قنوات 2.8MB).
     */
    private static final int MAX_ITEMS = 500000;
    /** عدد محاولات الصفحة الواحدة — ميزانية تجاوز الحظر داخل العميل 12 ثانية،
     *  فقد تُستنفد قبل أن ينجح المرشّح الصحيح؛ إعادة المحاولة تنجح غالباً. */
    private static final int MAX_RETRIES = 2;
    private static final long RETRY_DELAY_MS = 1500L;

    /** عمر الفهرس: بعده يُعاد بناؤه تلقائياً (المزوّد يضيف مسلسلات). */
    private static final long MAX_AGE_MS = 14L * 24L * 60L * 60L * 1000L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<String> IN_FLIGHT_BACKFILL = ConcurrentHashMap.newKeySet();
    private static final java.util.concurrent.ExecutorService INDEX_IO =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "iptv-index-io");
                t.setDaemon(true);
                return t;
            });

    private static long resolveSubId(long subId) {
        long id = subId > 0 ? subId : IptvStore.currentSubId();
        return id > 0 ? id : 0L;
    }

    public interface BuildListener {
        /** loaded = عدد العناصر المجمّعة حتى الآن، pages = عدد الصفحات المطلوبة. */
        void onProgress(int loaded, int pages);

        /** total = عدد العناصر النهائي، error = null عند النجاح. */
        void onDone(int total, String error);
    }

    private IptvSearchIndex() {
    }

    // ------------------------------------------------------------ الملف

    private static String safeSection(String section) {
        if (section == null || section.isEmpty()) return "all";
        return section.replaceAll("[^a-zA-Z0-9_]", "");
    }

    /**
     * v7.18.0: عزل الفهرس لكل اشتراك.
     * كان الملف iptv_search_&lt;section&gt;.json مشتركاً، فمعرّفات اشتراك «أ» تُطابق
     * محتوى اشتراك «ب» (المعرّفات تأتي من المزوّد لا من التطبيق) ⇒ نتائج بحث خاطئة/روابط ميتة.
     */
    private static String subTag(long subId) {
        long id = subId > 0 ? subId : IptvStore.currentSubId();
        return id > 0 ? ("s" + id + "_") : "";
    }

    private static String subTag() {
        return subTag(IptvStore.currentSubId());
    }

    private static String fileBase(Context ctx, long subId, String section) {
        return "iptv_search_" + subTag(subId) + safeSection(section);
    }

    private static String fileBase(Context ctx, String section) {
        return fileBase(ctx, IptvStore.currentSubId(), section);
    }

    public static File fileFor(Context ctx, long subId, String section) {
        File f = new File(ctx.getFilesDir(), fileBase(ctx, subId, section) + ".json");
        if (!f.exists() && subId > 0) {
            // توافق تراجعي: لو كان الفهرس مبنياً قبل عزل الاشتراكات (iptv_search_<section>.json)
            File legacy = new File(ctx.getFilesDir(), "iptv_search_" + safeSection(section) + ".json");
            if (legacy.exists() && legacy.length() > 4) {
                if (legacy.renameTo(f)) {
                    File legacyMeta = new File(ctx.getFilesDir(), "iptv_search_" + safeSection(section) + ".meta");
                    if (legacyMeta.exists()) {
                        legacyMeta.renameTo(metaFile(ctx, subId, section));
                    }
                }
            }
        }
        return f;
    }

    public static File fileFor(Context ctx, String section) {
        return fileFor(ctx, IptvStore.currentSubId(), section);
    }

    public static boolean exists(Context ctx, long subId, String section) {
        File f = fileFor(ctx, subId, section);
        if (f.exists() && f.length() > 4) return true;
        try {
            IptvFtsStore fts = IptvFtsStore.getInstance(ctx);
            return fts != null && fts.hasSection(resolveSubId(subId), safeSection(section));
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean exists(Context ctx, String section) {
        return exists(ctx, IptvStore.currentSubId(), section);
    }

    /** عمر الفهرس بالدقائق، أو Long.MAX_VALUE إن لم يوجد. */
    public static long ageMinutes(Context ctx, long subId, String section) {
        File f = fileFor(ctx, subId, section);
        if (!f.exists()) return Long.MAX_VALUE;
        long ts = f.lastModified();
        if (ts <= 0) return Long.MAX_VALUE;
        return (System.currentTimeMillis() - ts) / 60000L;
    }

    public static long ageMinutes(Context ctx, String section) {
        return ageMinutes(ctx, IptvStore.currentSubId(), section);
    }

    public static boolean isFresh(Context ctx, long subId, String section) {
        long age = ageMinutes(ctx, subId, section);
        if (age == Long.MAX_VALUE || age * 60000L > MAX_AGE_MS) return false;
        return !partialMarker(ctx, subId, section).exists();
    }

    public static boolean isFresh(Context ctx, String section) {
        return isFresh(ctx, IptvStore.currentSubId(), section);
    }

    /** علامة وجود فهرس ناقص يستحق إعادة البناء. */
    private static File partialMarker(Context ctx, long subId, String section) {
        return new File(ctx.getFilesDir(), fileBase(ctx, subId, section) + ".partial");
    }

    private static File partialMarker(Context ctx, String section) {
        return partialMarker(ctx, IptvStore.currentSubId(), section);
    }

    public static boolean isPartial(Context ctx, long subId, String section) {
        return partialMarker(ctx, subId, section).exists();
    }

    public static boolean isPartial(Context ctx, String section) {
        return isPartial(ctx, IptvStore.currentSubId(), section);
    }

    public static void delete(Context ctx, long subId, String section) {
        File f = fileFor(ctx, subId, section);
        if (f.exists() && !f.delete()) Log.w(TAG, "could not delete " + f);
        partialMarker(ctx, subId, section).delete();
        metaFile(ctx, subId, section).delete();
        try {
            IptvFtsStore fts = IptvFtsStore.getInstance(ctx);
            if (fts != null) {
                fts.deleteSection(resolveSubId(subId), safeSection(section));
            }
        } catch (Throwable t) {
            Log.w(TAG, "FTS5 delete failed: " + t.getMessage());
        }
    }

    public static void delete(Context ctx, String section) {
        delete(ctx, IptvStore.currentSubId(), section);
    }

    // -------------------------------------------------- v7.12.13: حصيلة الفهرس

    /**
     * ملف صغير بحصيلة الفهرس (العدد + وقت البناء) ليُعرض في الواجهة فوراً بلا
     * تحميل فهرس من 8MB. يُكتب في نهاية كل بناء ناجح.
     */
    private static File metaFile(Context ctx, long subId, String section) {
        return new File(ctx.getFilesDir(), fileBase(ctx, subId, section) + ".meta");
    }

    private static File metaFile(Context ctx, String section) {
        return metaFile(ctx, IptvStore.currentSubId(), section);
    }

    /** عدد عناصر الفهرس المخزَّن (0 لو ما في). */
    public static int metaCount(Context ctx, long subId, String section) {
        JSONObject o = readMeta(ctx, subId, section);
        return o == null ? 0 : o.optInt("count", 0);
    }

    public static int metaCount(Context ctx, String section) {
        return metaCount(ctx, IptvStore.currentSubId(), section);
    }

    /** وقت آخر بناء ناجح (ms) أو 0. */
    public static long metaBuiltAt(Context ctx, long subId, String section) {
        JSONObject o = readMeta(ctx, subId, section);
        return o == null ? 0L : o.optLong("builtAt", 0L);
    }

    public static long metaBuiltAt(Context ctx, String section) {
        return metaBuiltAt(ctx, IptvStore.currentSubId(), section);
    }

    private static JSONObject readMeta(Context ctx, long subId, String section) {
        if (ctx == null) return null;
        File f = metaFile(ctx, subId, section);
        if (!f.exists()) return null;
        try {
            byte[] buf = new byte[(int) Math.min(f.length(), 4096L)];
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                int n = in.read(buf);
                if (n <= 0) return null;
                return new JSONObject(new String(buf, 0, n, java.nio.charset.StandardCharsets.UTF_8));
            }
        } catch (Throwable t) {
            return null;
        }
    }

    private static JSONObject readMeta(Context ctx, String section) {
        return readMeta(ctx, IptvStore.currentSubId(), section);
    }

    private static void writeMeta(Context ctx, long subId, String section, int count) {
        if (ctx == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("count", count);
            o.put("builtAt", System.currentTimeMillis());
            try (FileOutputStream fos = new FileOutputStream(metaFile(ctx, subId, section))) {
                fos.write(o.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        } catch (Throwable t) {
            Log.w(TAG, "meta write failed: " + t);
        }
    }

    private static void writeMeta(Context ctx, String section, int count) {
        writeMeta(ctx, IptvStore.currentSubId(), section, count);
    }

    // ------------------------------------------------------------ القراءة

    /**
     * يقرأ الفهرس من القرص بتدفق JsonReader لتجنّب استهلاك الذاكرة. **يجب نداؤه من خيط خلفي**.
     */
    public static List<IptvModels.Item> load(Context ctx, long subId, String section) {
        List<IptvModels.Item> out = new ArrayList<>();
        File f = fileFor(ctx, subId, section);
        String sec = safeSection(section);
        long resolvedSub = resolveSubId(subId);
        if (!f.exists() || f.length() < 4) {
            try {
                IptvFtsStore fts = IptvFtsStore.getInstance(ctx);
                if (fts != null && fts.hasSection(resolvedSub, sec)) {
                    return fts.loadSection(resolvedSub, sec);
                }
            } catch (Throwable ignored) {
            }
            return out;
        }
        try (android.util.JsonReader jr = new android.util.JsonReader(
                new java.io.InputStreamReader(new java.io.FileInputStream(f), StandardCharsets.UTF_8))) {
            jr.beginObject();
            String rootSection = section;
            while (jr.hasNext()) {
                String key = jr.nextName();
                if ("section".equals(key)) {
                    rootSection = jr.nextString();
                } else if ("items".equals(key)) {
                    jr.beginArray();
                    while (jr.hasNext()) {
                        jr.beginArray();
                        String id = jr.hasNext() ? jr.nextString() : "";
                        String name = jr.hasNext() ? jr.nextString() : "";
                        String icon = jr.hasNext() ? jr.nextString() : "";
                        String ext = jr.hasNext() ? jr.nextString() : "";
                        String catId = jr.hasNext() ? jr.nextString() : "";
                        int num = 0;
                        if (jr.hasNext()) {
                            try {
                                num = jr.nextInt();
                            } catch (Throwable ignored) {
                                try { jr.skipValue(); } catch (Throwable ignore2) {}
                            }
                        }
                        String rating = jr.hasNext() ? jr.nextString() : "";
                        String year = jr.hasNext() ? jr.nextString() : "";
                        String savedUrl = jr.hasNext() ? jr.nextString() : null;
                        while (jr.hasNext()) {
                            try { jr.skipValue(); } catch (Throwable ignored) { break; }
                        }
                        jr.endArray();

                        if (!id.isEmpty() && !name.isEmpty()) {
                            String normExt = LiveStreamHelper.normalizeContainerExt(rootSection, ext);
                            String safeSavedUrl = (savedUrl != null && !savedUrl.isEmpty())
                                    ? LiveStreamHelper.sanitizeXtreamLiveUrl(savedUrl)
                                    : null;
                            IptvModels.Item it = new IptvModels.Item(
                                    id,
                                    name,
                                    icon,
                                    normExt,
                                    rootSection,
                                    safeSavedUrl,
                                    catId,
                                    num);
                            it.rating = rating;
                            it.year = year;
                            out.add(it);
                        }
                    }
                    jr.endArray();
                } else {
                    jr.skipValue();
                }
            }
            jr.endObject();
        } catch (Throwable t) {
            Log.w(TAG, "streaming load failed: " + t);
        }
        if (!out.isEmpty()) {
            backfillFtsIfNeeded(ctx, resolvedSub, sec, out);
        }
        return out;
    }

    private static void backfillFtsIfNeeded(Context ctx, long subId, String section, List<IptvModels.Item> items) {
        if (ctx == null || items == null || items.isEmpty()) return;
        try {
            final IptvFtsStore fts = IptvFtsStore.getInstance(ctx);
            if (fts == null || !fts.isAvailable() || fts.hasSection(subId, section)) return;
            final String key = subId + ":" + section;
            if (!IN_FLIGHT_BACKFILL.add(key)) return;
            final List<IptvModels.Item> copy = new ArrayList<>(items);
            new Thread(() -> {
                try {
                    fts.replaceSection(subId, section, copy);
                } catch (Throwable t) {
                    Log.w(TAG, "FTS5 backfill failed: " + t.getMessage());
                } finally {
                    IN_FLIGHT_BACKFILL.remove(key);
                }
            }, "iptv-fts-backfill").start();
        } catch (Throwable ignored) {
        }
    }

    public static List<IptvModels.Item> load(Context ctx, String section) {
        return load(ctx, IptvStore.currentSubId(), section);
    }

    /** يقرأ الفهرس في خيط خلفي ويسلّمه على الخيط الرئيسي. */
    public static void loadAsync(final Context appCtx, final long subId, final String section,
                                 final LoadListener listener) {
        INDEX_IO.execute(() -> {
            final List<IptvModels.Item> items = load(appCtx, subId, section);
            MAIN.post(() -> listener.onLoaded(items));
        });
    }

    public static void loadAsync(final Context appCtx, final String section,
                                 final LoadListener listener) {
        loadAsync(appCtx, IptvStore.currentSubId(), section, listener);
    }

    /**
     * يحمّل عناصر قسم/فئة محددة على خيط خلفي (يفضّل FTS5 ثم المسح المتدفّق للملف
     * بدون تحميل 150+ ألف عنصر للذاكرة أو حجب خيط الواجهة).
     */
    public static List<IptvModels.Item> loadCategory(Context ctx, long subId, String section,
                                                     String categoryId, int maxItems) {
        return loadCategoryPage(ctx, subId, section, categoryId, 0, maxItems);
    }

    /**
     * يحمّل صفحة محددة (offset + limit) من عناصر قسم/فئة محلياً عبر FTS5 أو المسح المتدفّق للملف.
     */
    public static List<IptvModels.Item> loadCategoryPage(Context ctx, long subId, String section,
                                                         String categoryId, int offset, int limit) {
        int safeOffset = Math.max(0, offset);
        long resolvedSub = resolveSubId(subId);
        String sec = safeSection(section);
        try {
            IptvFtsStore fts = IptvFtsStore.getInstance(ctx);
            if (fts != null && fts.isAvailable() && fts.hasSection(resolvedSub, sec)) {
                return fts.loadCategory(resolvedSub, sec, categoryId, limit, safeOffset);
            }
        } catch (Throwable ignored) {
        }
        File f = fileFor(ctx, subId, section);
        return loadCategoryPageFromFile(f, section, categoryId, safeOffset, limit);
    }

    /** يقرأ فئة محددة (أو "all" بسقف maxItems) من ملف الفهرس دون android.util.JsonReader. */
    static List<IptvModels.Item> loadCategoryFromFile(File f, String section, String categoryId, int maxItems) {
        return loadCategoryPageFromFile(f, section, categoryId, 0, maxItems);
    }

    /**
     * يقرأ صفحة (يتخطّى أول {@code offset} عناصر مطابقة ثم يجمع حتى {@code limit} عنصر ويتوقف فوراً)
     * من ملف الفهرس بتدفّق مباشر دون {@code android.util.JsonReader}.
     */
    static List<IptvModels.Item> loadCategoryPageFromFile(File f, String section, String categoryId,
                                                          int offset, int limit) {
        List<IptvModels.Item> out = new ArrayList<>();
        if (f == null || !f.exists() || f.length() < 4) return out;
        int safeOffset = Math.max(0, offset);
        int matched = 0;
        String targetCat = categoryId == null ? "" : categoryId.trim();
        boolean allCats = targetCat.isEmpty() || "all".equalsIgnoreCase(targetCat);
        String rootSection = section;
        try (java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.InputStreamReader(new java.io.FileInputStream(f), StandardCharsets.UTF_8), 1 << 16)) {
            int ch = skipWs(br);
            if (ch != '{') return out;
            while (true) {
                ch = skipWs(br);
                if (ch == -1 || ch == '}') break;
                if (ch == ',') continue;
                if (ch != '"') break;
                String key = readJsonString(br);
                if (skipWs(br) != ':') break;
                if ("section".equals(key)) {
                    int v = skipWs(br);
                    if (v == '"') rootSection = readJsonString(br);
                    else skipJsonValue(br, v);
                } else if ("items".equals(key)) {
                    int arr = skipWs(br);
                    if (arr != '[') {
                        skipJsonValue(br, arr);
                        continue;
                    }
                    while (true) {
                        int itemCh = skipWs(br);
                        if (itemCh == -1 || itemCh == ']') break;
                        if (itemCh == ',') continue;
                        if (itemCh != '[') {
                            skipJsonValue(br, itemCh);
                            continue;
                        }
                        IptvModels.Item parsed = readCompactItemRow(br, rootSection, allCats, targetCat);
                        if (parsed != null) {
                            if (matched < safeOffset) {
                                matched++;
                                continue;
                            }
                            matched++;
                            out.add(parsed);
                            if (limit > 0 && out.size() >= limit) {
                                return out;
                            }
                        }
                    }
                } else {
                    int v = skipWs(br);
                    skipJsonValue(br, v);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "loadCategoryPageFromFile failed: " + t);
        }
        return out;
    }

    public static void loadCategoryAsync(final Context appCtx, final long subId, final String section,
                                         final String categoryId, final int maxItems,
                                         final LoadListener listener) {
        loadCategoryPageAsync(appCtx, subId, section, categoryId, 0, maxItems, listener);
    }

    public static void loadCategoryPageAsync(final Context appCtx, final long subId, final String section,
                                             final String categoryId, final int offset, final int limit,
                                             final LoadListener listener) {
        if (listener == null) return;
        final Context safeCtx = appCtx != null ? appCtx.getApplicationContext() : App.getAppContext();
        INDEX_IO.execute(() -> {
            final List<IptvModels.Item> items = loadCategoryPage(safeCtx, subId, section, categoryId, offset, limit);
            MAIN.post(() -> listener.onLoaded(items));
        });
    }

    private static IptvModels.Item readCompactItemRow(java.io.BufferedReader br, String rootSection,
                                                      boolean allCats, String targetCat) throws java.io.IOException {
        String id = "", name = "", icon = "", ext = "", catId = "", rating = "", year = "", savedUrl = null;
        int num = 0;
        int idx = 0;
        while (true) {
            int ch = skipWs(br);
            if (ch == -1 || ch == ']') break;
            if (ch == ',') continue;
            if (idx == 5) {
                num = readJsonInt(br, ch);
            } else if (ch == '"') {
                String val = readJsonString(br);
                switch (idx) {
                    case 0: id = val; break;
                    case 1: name = val; break;
                    case 2: icon = val; break;
                    case 3: ext = val; break;
                    case 4: catId = val; break;
                    case 6: rating = val; break;
                    case 7: year = val; break;
                    case 8: savedUrl = val; break;
                    default: break;
                }
            } else {
                skipJsonValue(br, ch);
            }
            idx++;
        }
        if (id.isEmpty() || name.isEmpty()) return null;
        if (!allCats && !targetCat.equals(catId)) return null;
        String normExt = LiveStreamHelper.normalizeContainerExt(rootSection, ext);
        String safeSavedUrl = (savedUrl != null && !savedUrl.isEmpty())
                ? LiveStreamHelper.sanitizeXtreamLiveUrl(savedUrl)
                : null;
        IptvModels.Item it = new IptvModels.Item(
                id,
                name,
                icon,
                normExt,
                rootSection,
                safeSavedUrl,
                catId,
                num);
        it.rating = rating;
        it.year = year;
        return it;
    }

    private static int skipWs(java.io.BufferedReader br) throws java.io.IOException {
        int c;
        while ((c = br.read()) != -1) {
            if (c != ' ' && c != '\t' && c != '\n' && c != '\r') return c;
        }
        return -1;
    }

    private static String readJsonString(java.io.BufferedReader br) throws java.io.IOException {
        StringBuilder sb = new StringBuilder(32);
        while (true) {
            int c = br.read();
            if (c == -1 || c == '"') break;
            if (c == '\\') {
                int esc = br.read();
                if (esc == -1) break;
                switch (esc) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u': {
                        char[] hex = new char[4];
                        int n = 0;
                        while (n < 4) {
                            int r = br.read();
                            if (r == -1) break;
                            hex[n++] = (char) r;
                        }
                        if (n == 4) {
                            try {
                                sb.append((char) Integer.parseInt(new String(hex), 16));
                            } catch (Throwable ignored) {
                            }
                        }
                        break;
                    }
                    default: sb.append((char) esc); break;
                }
            } else {
                sb.append((char) c);
            }
        }
        return sb.toString();
    }

    private static int readJsonInt(java.io.BufferedReader br, int firstChar) throws java.io.IOException {
        if (firstChar == '"') {
            String s = readJsonString(br);
            try { return Integer.parseInt(s.trim()); } catch (Throwable ignored) { return 0; }
        }
        if (firstChar != '-' && (firstChar < '0' || firstChar > '9')) {
            skipJsonValue(br, firstChar);
            return 0;
        }
        StringBuilder sb = new StringBuilder(12);
        sb.append((char) firstChar);
        while (true) {
            br.mark(1);
            int c = br.read();
            if (c >= '0' && c <= '9') {
                sb.append((char) c);
            } else if (c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') {
                sb.append((char) c);
            } else {
                if (c != -1) br.reset();
                break;
            }
        }
        try {
            String str = sb.toString();
            if (str.indexOf('.') >= 0 || str.indexOf('e') >= 0 || str.indexOf('E') >= 0) {
                return (int) Double.parseDouble(str);
            }
            return Integer.parseInt(str);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static void skipJsonValue(java.io.BufferedReader br, int firstChar) throws java.io.IOException {
        if (firstChar == -1) return;
        if (firstChar == '"') {
            readJsonString(br);
            return;
        }
        if (firstChar == '{' || firstChar == '[') {
            int depth = 1;
            while (depth > 0) {
                int c = br.read();
                if (c == -1) break;
                if (c == '"') {
                    readJsonString(br);
                } else if (c == '{' || c == '[') {
                    depth++;
                } else if (c == '}' || c == ']') {
                    depth--;
                }
            }
            return;
        }
        while (true) {
            br.mark(1);
            int c = br.read();
            if (c == -1 || c == ',' || c == ']' || c == '}' || c <= ' ') {
                if (c != -1) br.reset();
                break;
            }
        }
    }

    public interface LoadListener {
        void onLoaded(List<IptvModels.Item> items);
    }

    // ------------------------------------------------------------ البناء

    /**
     * يبني الفهرس بجلب كل الصفحات تباعاً (يستعمل نفس مسار الشاشة، فيرث
     * تجاوز الحظر وتجربة المضيف العامل). يبلّغ بالتقدّم ثم بالنتيجة.
     */
    public static void buildAsync(final Context ctx,
                                  final long subId,
                                  final IptvApiClient client,
                                  final String server,
                                  final List<String> mirrors,
                                  final String username,
                                  final String password,
                                  final String section,
                                  final BuildListener listener) {

        final List<IptvModels.Item> acc = new ArrayList<>();
        final String[] host = {server};
        final boolean[] finished = {false};

        // يتتبّع تجاوز المضيف المحجوب كما تفعل الشاشة
        final IptvApiClient.OnServerChangeListener follow = newServer -> {
            if (newServer != null && !newServer.isEmpty()) host[0] = newServer;
        };

        // نحفظ التصنيفات لكلتا النسختين (الكاملة والعربية) أثناء تحضير الفهرس حتى
        // لا تضطر شاشة التصفح لإعادة طلب الشبكة أو تجاهل الفهرس عند أول دخول.
        final Context appCtx = ctx != null ? ctx.getApplicationContext() : App.getAppContext();
        client.getCategories(host[0], mirrors, username, password, section, follow,
                new IptvApiClient.Callback<List<IptvModels.Category>>() {
                    @Override
                    public void onSuccess(List<IptvModels.Category> categories) {
                        if (appCtx != null && categories != null && !categories.isEmpty()) {
                            try {
                                AdultGate.noteCategories(appCtx, categories);
                                IptvCatalogCache.get(appCtx).putCats(subId, section, host[0], categories);
                            } catch (Throwable ignored) {
                            }
                        }
                        step(ctx, subId, client, host, follow, mirrors, username, password, section, acc,
                                listener, 0, 0, finished);
                    }

                    @Override
                    public void onError(String error) {
                        step(ctx, subId, client, host, follow, mirrors, username, password, section, acc,
                                listener, 0, 0, finished);
                    }
                });
    }

    public static void buildAsync(final Context ctx,
                                  final IptvApiClient client,
                                  final String server,
                                  final List<String> mirrors,
                                  final String username,
                                  final String password,
                                  final String section,
                                  final BuildListener listener) {
        buildAsync(ctx, IptvStore.currentSubId(), client, server, mirrors, username, password, section, listener);
    }

    private static void step(final Context ctx,
                             final long subId,
                             final IptvApiClient client,
                             final String[] host,
                             final IptvApiClient.OnServerChangeListener follow,
                             final List<String> mirrors,
                             final String username,
                             final String password,
                             final String section,
                             final List<IptvModels.Item> acc,
                             final BuildListener listener,
                             final int pageIndex,
                             final int retries,
                             final boolean[] finished) {

        if (finished[0]) return;
        if (pageIndex >= MAX_PAGES) {
            Log.w(TAG, "page ceiling (" + MAX_PAGES + ") — partial index");
            finish(ctx, subId, section, acc, listener, finished,
                    T.tr("توقف بناء الفهرس عند ", "Index build stopped at ") + MAX_PAGES + T.tr(" صفحة", " pages"), false);
            return;
        }
        Log.i(TAG, "page=" + pageIndex + " retry=" + retries + " host=" + host[0]
                + " acc=" + acc.size());

        client.getItems(host[0], mirrors, username, password, section, "all", follow,
                new IptvApiClient.Callback<List<IptvModels.Item>>() {
                    @Override
                    public void onSuccess(List<IptvModels.Item> items) {
                        if (finished[0]) return;
                        if (items == null || items.isEmpty()) {
                            finish(ctx, subId, section, acc, listener, finished,
                                    acc.isEmpty() ? T.tr("لم يُرجع السيرفر أي عناصر", "The server returned no items") : null);
                            return;
                        }
                        // v7.18.4: الفهرس لا يخزّن هذه الحقول (الرابط يُعاد بناؤه عند
                        // التحميل، والوصف/النوع لا يُفهرسان) ⇒ نُفرغها فوراً لتقليل
                        // ذروة الذاكرة عند فهرسة كتالوج الأفلام (~158 ألف عنصر).
                        for (IptvModels.Item it : items) {
                            if (it == null) continue;
                            it.plot = null;
                            it.genre = null;
                            it.cast = null;
                            it.director = null;
                            it.duration = null;
                            it.streamUrl = null;
                        }
                        acc.addAll(items);
                        Log.i(TAG, "page=" + pageIndex + " ok items=" + items.size()
                                + " acc=" + acc.size());
                        listener.onProgress(acc.size(), pageIndex + 1);

                        // v7.12.8: سقف الحجم الحقيقي. نكتب ما جمعناه ونعلّم
                        // الفهرس ناقصاً (partialMarker) فيُعاد بناؤه لاحقاً —
                        // بدل أن يبدو كاملاً وهو ناقص فيضيع بحث جزء من الكتالوج.
                        if (acc.size() >= MAX_ITEMS) {
                            Log.w(TAG, "item ceiling (" + acc.size() + ") — partial index");
                            finish(ctx, subId, section, acc, listener, finished,
                                    T.tr("بلغ الفهرس سقف الحجم", "The index reached the size limit"), false);
                            return;
                        }

                        // صفحة أقصر من الحد ⇒ آخر صفحة. وأيضاً: لو رجع المضيف
                        // الدفعة كاملة رغم &start (لا يدعم الترقيم) نتوقف فوراً
                        // كي لا نكرّر نفس العناصر 150 مرة.
                        // v7.12.12: طلب واحد يجلب الكتالوج كاملاً بقراءة متدفّقة.
                        // كان ترقيماً بصفحات 400 — واللوحة التي تتجاهل &start كانت
                        // تُعيد نفس البداية، فيلزمها 160 طلباً كلٌّ منها يُنزّل
                        // الكتالوج كاملاً من أوله (≈15GB) بلا فائدة تُذكر.
                        finish(ctx, subId, section, acc, listener, finished, null);
                    }

                    @Override
                    public void onError(String error) {
                        if (finished[0]) return;
                        Log.w(TAG, "page=" + pageIndex + " error (retry=" + retries + "): "
                                + error + " acc=" + acc.size());
                        if (retries < MAX_RETRIES) {
                            // ميزانية تجاوز الحظر داخل العميل (12 ثانية) قد تُستنفد
                            // قبل نجاح المرشّح الصحيح — نعيد نفس الصفحة بدل إهدار
                            // الفهرس كله أو حفظ فهرس ناقص.
                            new Thread(() -> {
                                try {
                                    Thread.sleep(RETRY_DELAY_MS * (retries + 1));
                                } catch (InterruptedException ignored) {
                                }
                                step(ctx, subId, client, host, follow, mirrors, username, password,
                                        section, acc, listener, pageIndex, retries + 1, finished);
                            }, "iptv-index-retry").start();
                            return;
                        }
                        // ما جمعناه صالح — نحفظه ونبلّغ عن النقص بدل إهدار العمل.
                        // v7.18.4: كان الخطأ يُبتلع عندما acc غير فارغ ويُحفظ الفهرس
                        // بعلامة «مكتمل» — فيظهر قسم «محضّر» وهو مقطوع. الآن يُحفظ
                        // مع partialMarker ليُعاد بناؤه لاحقاً.
                        finish(ctx, subId, section, acc, listener, finished,
                                error == null ? "unknown" : error);
                    }
                }, 0, 0, false);
    }

    private static void finish(Context ctx, long subId, String section, List<IptvModels.Item> acc,
                               BuildListener listener, boolean[] finished, String error) {
        finish(ctx, subId, section, acc, listener, finished, error, error == null);
    }

    private static void finish(Context ctx, long subId, String section, List<IptvModels.Item> acc,
                               BuildListener listener, boolean[] finished, String error,
                               boolean complete) {
        if (finished[0]) return;
        finished[0] = true;
        int total = 0;
        if (!acc.isEmpty()) {
            total = save(ctx, subId, section, acc);
            writeMeta(ctx, subId, section, total);
            File marker = partialMarker(ctx, subId, section);
            if (complete) {
                if (marker.exists() && !marker.delete()) Log.w(TAG, "partial marker not cleared");
            } else {
                try {
                    if (!marker.createNewFile()) marker.setLastModified(System.currentTimeMillis());
                } catch (Throwable t) {
                    Log.w(TAG, "could not write partial marker: " + t);
                }
            }
        }
        Log.i(TAG, "finish collected=" + acc.size() + " saved=" + total + " err=" + error);
        final int n = total;
        final String err = error;
        MAIN.post(() -> listener.onDone(n, err));
    }

    private static void finish(Context ctx, String section, List<IptvModels.Item> acc,
                               BuildListener listener, boolean[] finished, String error) {
        finish(ctx, IptvStore.currentSubId(), section, acc, listener, finished, error);
    }

    private static void finish(Context ctx, String section, List<IptvModels.Item> acc,
                               BuildListener listener, boolean[] finished, String error,
                               boolean complete) {
        finish(ctx, IptvStore.currentSubId(), section, acc, listener, finished, error, complete);
    }

    /** كتابة ذرّية (tmp + rename). يُرجع عدد العناصر المكتوبة. */
    private static int save(Context ctx, long subId, String section, List<IptvModels.Item> items) {
        File dst = fileFor(ctx, subId, section);
        File tmp = new File(dst.getParentFile(), dst.getName() + ".tmp");
        try {
            // إزالة التكرار بالمعرّف: لو تجاهلت اللوحة &start وأعادت الصفحة نفسها
            // (ما كان يحدث قبل إصلاح تمرير limit/start)، لا نبني فهرساً فيه العنصر
            // نفسه مكرراً مئات المرات.
            java.util.LinkedHashMap<String, IptvModels.Item> uniq =
                    new java.util.LinkedHashMap<>();
            for (IptvModels.Item it : items) {
                if (it == null || it.id == null || it.name == null) continue;
                if (!uniq.containsKey(it.id)) uniq.put(it.id, it);
            }
            if (uniq.size() != items.size()) {
                Log.i(TAG, "dedupe: collected=" + items.size() + " unique=" + uniq.size());
            }
            // v7.18.3: كتابة متدفّقة بدل بناء JSONArray + String واحد لكل الكتالوج.
            // النسخة السابقة كانت تحمل العناصر في الذاكرة، ثم تبني مصفوفة JSON كاملة،
            // ثم String واحداً منها ⇒ ذروة ذاكرة تُضاعف الحجم وتسبّب OutOfMemoryError
            // عند تحضير «المسلسلات» (~63 ألف عنصر).
            try (java.io.BufferedWriter w = new java.io.BufferedWriter(
                    new java.io.OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8),
                    1 << 16)) {
                w.write("{\"section\":");
                w.write(JSONObject.quote(safeSection(section)));
                w.write(",\"built_at\":");
                w.write(Long.toString(System.currentTimeMillis()));
                w.write(",\"count\":");
                w.write(Integer.toString(uniq.size()));
                w.write(",\"items\":[");
                boolean firstItem = true;
                for (IptvModels.Item it : uniq.values()) {
                    if (!firstItem) w.write(',');
                    firstItem = false;
                    // كتابة متدفّقة مباشرة بدلاً من بناء 240,000 كائن JSONArray في الذاكرة
                    w.write('[');
                    w.write(JSONObject.quote(it.id));
                    w.write(',');
                    w.write(JSONObject.quote(it.name));
                    w.write(',');
                    w.write(JSONObject.quote(it.iconUrl == null ? "" : it.iconUrl));
                    w.write(',');
                    w.write(JSONObject.quote(LiveStreamHelper.normalizeContainerExt(safeSection(section), it.containerExt)));
                    w.write(',');
                    w.write(JSONObject.quote(it.categoryId == null ? "" : it.categoryId));
                    w.write(',');
                    w.write(Integer.toString(it.num));
                    w.write(',');
                    w.write(JSONObject.quote(it.rating == null ? "" : it.rating));
                    w.write(',');
                    w.write(JSONObject.quote(it.year == null ? "" : it.year));
                    w.write(']');
                }
                w.write("]}");
                w.flush();
            }
            final int savedCount = uniq.size();
            try {
                IptvFtsStore fts = IptvFtsStore.getInstance(ctx);
                if (fts != null && fts.isAvailable()) {
                    fts.replaceSection(resolveSubId(subId), safeSection(section), uniq.values());
                }
            } catch (Throwable t) {
                Log.w(TAG, "FTS5 index update failed (JSON index preserved): " + t.getMessage());
            }
            uniq.clear();
            if (dst.exists() && !dst.delete()) Log.w(TAG, "old index not deleted");
            if (!tmp.renameTo(dst)) {
                Log.w(TAG, "rename failed — index not persisted");
                tmp.delete();
                return 0;
            }
            Log.i(TAG, "search index saved: " + savedCount + " items, "
                    + dst.length() + " bytes");
            return savedCount;
        } catch (Throwable t) {
            Log.w(TAG, "save failed: " + t);
            tmp.delete();
            return 0;
        }
    }

    // ------------------------------------------------------------ البحث

    /**
     * تطبيع للبحث: حروف صغيرة + توحيد الألف/الهاء/الياء العربية، حتى يجد
     * «اليس» ≡ «أليس» و«انمى» ≡ «أنمي».
     */
    private static String norm(String s) {
        return IptvFtsStore.normalizeText(s);
    }

    /**
     * يبحث مباشرة عبر SQLite FTS5 (&lt;5ms) مع تراجع آمن إلى الفهرس النصي/الذاكرة
     * إذا كان جدول FTS5 فارغاً أو غير مدعوم على الجهاز.
     */
    public static List<IptvModels.Item> search(Context ctx, long subId, String section, String query, int limit) {
        String q = norm(query);
        if (q.isEmpty()) return new ArrayList<>();
        int cap = limit > 0 ? limit : 500;
        long sid = resolveSubId(subId);
        String sec = safeSection(section);

        if (ctx != null) {
            try {
                IptvFtsStore fts = IptvFtsStore.getInstance(ctx);
                if (fts != null && fts.isAvailable() && fts.hasSection(sid, sec)) {
                    return fts.search(sid, sec, query, cap);
                }
            } catch (Throwable t) {
                Log.w(TAG, "FTS5 query fallback: " + t.getMessage());
            }

            List<IptvModels.Item> fallbackPool;
            if ("all".equalsIgnoreCase(sec)) {
                fallbackPool = new ArrayList<>();
                for (String s : new String[]{"live", "vod", "series"}) {
                    if (exists(ctx, sid, s)) {
                        fallbackPool.addAll(load(ctx, sid, s));
                    }
                }
            } else {
                fallbackPool = load(ctx, sid, sec);
            }
            List<IptvModels.Item> hits = filterInMemory(fallbackPool, query);
            if (hits.size() > cap) {
                return new ArrayList<>(hits.subList(0, cap));
            }
            return hits;
        }
        return new ArrayList<>();
    }

    public static List<IptvModels.Item> search(Context ctx, long subId, String section, String query) {
        return search(ctx, subId, section, query, 500);
    }

    public static List<IptvModels.Item> search(Context ctx, String section, String query) {
        return search(ctx, IptvStore.currentSubId(), section, query, 500);
    }

    public static List<IptvModels.Item> searchAllSections(Context ctx, long subId, String query, int limit) {
        return search(ctx, subId, "all", query, limit);
    }

    /** يبحث في خيط خلفي (FTS5 أولاً ثم التراجع) ويسلّم النتائج على الخيط الرئيسي. */
    public static void searchAsync(final Context ctx, final long subId, final String section,
                                   final String query, final int limit, final LoadListener listener) {
        if (listener == null) return;
        final Context app = ctx != null ? ctx.getApplicationContext() : App.getAppContext();
        new Thread(() -> {
            final List<IptvModels.Item> hits = search(app, subId, section, query, limit);
            MAIN.post(() -> listener.onLoaded(hits));
        }, "iptv-fts-search").start();
    }

    /**
     * يفلتر مجموعة العناصر. يستعمل FTS5 أولاً عندما يكون الفهرس متاحاً ومطابقاً للمجموعة،
     * ويتراجع بسلاسة إلى المسح الخطي في الذاكرة عند غياب FTS5 أو فراغه.
     */
    public static List<IptvModels.Item> filter(List<IptvModels.Item> pool, String query) {
        if (pool == null || pool.isEmpty()) return new ArrayList<>();
        String q = norm(query);
        if (q.isEmpty()) return new ArrayList<>();

        try {
            Context app = App.getAppContext();
            if (app != null) {
                String sec = inferPoolSection(pool);
                if (sec != null) {
                    IptvFtsStore fts = IptvFtsStore.getInstance(app);
                    long sid = resolveSubId(-1L);
                    if (fts != null && fts.isAvailable()) {
                        int ftsCount = fts.count(sid, sec);
                        if (ftsCount > 0 && pool.size() >= Math.max(1, (int) (ftsCount * 0.7))) {
                            List<IptvModels.Item> hits = fts.search(sid, sec, query, 500);
                            AdultGate.filterItems(app, hits);
                            return hits;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "FTS5 filter fallback: " + t.getMessage());
        }
        return filterInMemory(pool, query);
    }

    private static String inferPoolSection(List<IptvModels.Item> pool) {
        String firstType = null;
        int n = pool.size();
        for (int i = 0; i < Math.min(n, 5); i++) {
            IptvModels.Item it = pool.get(i);
            if (it != null && it.type != null && !it.type.isEmpty()) {
                firstType = safeSection(it.type);
                break;
            }
        }
        if (firstType == null || firstType.isEmpty()) return null;
        IptvModels.Item tail = pool.get(n - 1);
        if (tail != null && tail.type != null && !tail.type.isEmpty()
                && !firstType.equals(safeSection(tail.type))) {
            return null;
        }
        return firstType;
    }

    /** المسح الخطي الاحتياطي في الذاكرة عند عدم توفر FTS5 أو خلوّه. */
    private static List<IptvModels.Item> filterInMemory(List<IptvModels.Item> pool, String query) {
        List<IptvModels.Item> out = new ArrayList<>();
        if (pool == null || pool.isEmpty()) return out;
        String q = norm(query);
        if (q.isEmpty()) return out;

        String[] tokens = q.split("\\s+");
        List<int[]> ranks = new ArrayList<>();
        List<IptvModels.Item> hits = new ArrayList<>();

        for (IptvModels.Item it : pool) {
            if (it == null || it.name == null) continue;
            String n = norm(it.name);
            boolean all = true;
            for (String t : tokens) {
                if (!n.contains(t)) {
                    all = false;
                    break;
                }
            }
            if (!all) continue;
            int rank = n.startsWith(q) ? 0 : (n.contains(" " + tokens[0]) ? 1 : 2);
            hits.add(it);
            ranks.add(new int[]{rank, hits.size() - 1});
        }

        // ترتيب مستقر: الرتبة ثم الاسم
        final List<IptvModels.Item> uniq = hits;
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < uniq.size(); i++) order.add(i);
        Collections.sort(order, (a, b) -> {
            int ra = ranks.get(a)[0], rb = ranks.get(b)[0];
            if (ra != rb) return ra - rb;
            String na = norm(uniq.get(a).name), nb = norm(uniq.get(b).name);
            int c = na.compareTo(nb);
            if (c != 0) return c;
            return na.length() - nb.length();
        });
        for (int idx : order) out.add(uniq.get(idx));

        // حماية من عرض ثقيل: سقف نتائج معروضة
        if (out.size() > 500) return new ArrayList<>(out.subList(0, 500));
        return out;
    }
}
