package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * v8.1 — مرشّح «النسخة العربية» (flavor: arabic).
 *
 * الهدف: نفس التطبيق لكن بعرض المحتوى العربي فقط، أو المحتوى الأجنبي المترجم/المدبلج
 * للعربية. لوحة World 8K تعلن العربية بثلاث طرق:
 *
 *  1) أقسام بادئتها "AR|" (بث مباشر) أو أسماؤها بالحروف العربية (أفلام/مسلسلات).
 *  2) بادئة AR في اسم العنصر نفسه: "AR-SUBS - …" ، "4K-AR - …" ، "AR 4K: …" ،
 *     "TOP - AR - …" ، "SO-AR - …" — وهي العلامة التي يقصدها المستخدم بـ«جنب الاسم ar».
 *  3) أقسام إنجليزية لكن محتواها مترجم للعربية: "(MULTI-SUBS)" / "(MULTI)" مع
 *     ترجمة عربية داخلية، أو "ARABIC" / "MENA" بالاسم، أو قوائم معيّنة مثل
 *     "4K| 24/7" التي كل قنواتها "AR 4K: …".
 *
 * الفارسية والكردية تكتبان بحروف عربية، لذا تُستثنى أقسامهما صراحةً.
 *
 * كل الدوال تُعيد السلوك الأصلي حين BuildConfig.ARABIC_EDITION = false.
 */
public final class ArabicContent {

    private ArabicContent() {
    }

    /** هل نحن في نسخة العربي؟ (flavor arabic) */
    public static boolean enabled() {
        return BuildConfig.ARABIC_EDITION;
    }

    // ------------------------------------------------ فلتر العربي وقت التشغيل
    /**
     * v7.18.2 — زر «العربي فقط» في النسخة الكاملة:
     * الفلترة نفسها المستخدمة في نسخة العربي، لكنها تُشغَّل/تُطفأ من الشاشة
     * وتُحفظ بين الجلسات. نسخة العربي تبقى مفعّلة دائماً.
     */
    private static final String PREFS_FILTER = "myplyr_arabic_filter";
    private static final String KEY_ONLY_ARABIC = "only_arabic";
    private static volatile boolean sRuntimeFilter = false;

    /** هل الفلترة العربية فعّالة الآن؟ (نسخة العربي دائماً، والكاملة بحسب الزر) */
    public static boolean filterOn() {
        return BuildConfig.ARABIC_EDITION || sRuntimeFilter;
    }

    /** يقرأ الحالة المحفوظة (عند فتح الشاشات) ويعيد الفعّالية الحالية. */
    public static boolean filterOn(Context ctx) {
        if (ctx != null) {
            sRuntimeFilter = ctx.getSharedPreferences(PREFS_FILTER, Context.MODE_PRIVATE)
                    .getBoolean(KEY_ONLY_ARABIC, false);
        }
        return filterOn();
    }

    /** يقلب الفلتر ويحفظ الحالة، ويعيد الفعّالية الجديدة. */
    public static boolean toggleFilter(Context ctx) {
        boolean now = !filterOn(ctx);
        if (ctx != null) {
            ctx.getSharedPreferences(PREFS_FILTER, Context.MODE_PRIVATE).edit()
                    .putBoolean(KEY_ONLY_ARABIC, now).apply();
        }
        sRuntimeFilter = now;
        return filterOn();
    }

    private static final String PREFS = "myplyr_arabic_edition";
    private static final String KEY_ARABIC = "cats_arabic_";
    private static final String KEY_MULTI = "cats_multi_";
    private static final String KEY_MARKER = "cats_marker_";

    /**
     * حروف عربية فقط — بلا التشكيل (U+064B–U+065F, U+0670).
     * السبب: لوحة World 8K تضيف أحياناً كسرة خفية أول اسم قناة أجنبية
     * ("ِAL: RTV ILIRIDA")، فيبدو الاسم «عربياً» وهو ألباني.
     */
    private static final Pattern ARABIC_LETTERS = Pattern.compile(
            "[\\u0621-\\u064A\\u066E-\\u06D3\\u06FA-\\u06FF\\uFB50-\\uFDFF\\uFE70-\\uFEFF]");

    /** بصمات الأقسام الفارسية/الكردية (تكتب بالحروف العربية) — تُستثنى. */
    private static final Pattern PERSIAN = Pattern.compile(
            "(?iu)(persian|farsi|فارسی|پارسی|ایران|kurdish|sorani|badini|kurdi)");

    /**
     * داخل بادئة "AR|" القياسية وضعت اللوحة أقساماً لأمريكا اللاتينية
     * ("AR| ARGENTINA ᴿᴬᵂ") — محتواها إسباني لا عربي، فتُستثنى بالاسم.
     */
    private static final Pattern NON_ARAB_BUCKET = Pattern.compile(
            "(?iu)\\b(argentina|brazil|brasil|mexico|méxico|colombia|peru|perú|chile|uruguay|paraguay|venezuela|ecuador|bolivia|latin|latin[ao]|fanatiz)\\b");

    /** أقسام إنجليزية محتواها متعدد الترجمات (منها العربية). */
    private static final Pattern MULTI_LIST = Pattern.compile(
            "(?iu)(multi[-\\s]?subs?|(^|[^a-z])multi([^a-z]|$))");

    /** أقسام إنجليزية تُعلن العربية بالاسم. */
    private static final Pattern ARABIC_LIST = Pattern.compile("(?iu)(arabic|mena)");

    /** علامة AR داخل اسم العنصر: "AR-SUBS - …" ، "TOP - AR - …" ، "AR 4K: …" ، "SO-AR - …". */
    private static final Pattern AR_MARK = Pattern.compile("(^|[-\\s(\\[])AR(?=[\\s\\-:)\\].,]|$)");

    /**
     * قوائم إنجليزية معيّنة محتواها عربي بالكامل (لا يدلّ اسمها على ذلك).
     * تُطابَق ببداية الاسم (حروف صغيرة).
     */
    private static final String[] EXTRA_ARABIC_LISTS = new String[]{
            "4k| 24/7"
    };

    /** ذاكرة معرّفات الأقسام لكل قسم (live/vod/series). */
    private static final Map<String, Set<String>> ARABIC_CATS = new HashMap<>();
    private static final Map<String, Set<String>> MULTI_CATS = new HashMap<>();
    private static final Map<String, Set<String>> MARKER_CATS = new HashMap<>();

    // ---------------------------------------------------------------- تصنيف

    /** هل اسم القسم عربي (أو محتواه عربي)؟ */
    public static boolean isArabicCategory(String name) {
        if (name == null) return false;
        String n = name.trim();
        if (n.isEmpty()) return false;
        if (PERSIAN.matcher(n).find()) return false;
        if (n.regionMatches(true, 0, "AR|", 0, 3) || n.regionMatches(true, 0, "AR:", 0, 3)) {
            return !NON_ARAB_BUCKET.matcher(n.substring(3)).find();
        }
        return ARABIC_LETTERS.matcher(n).find();
    }

    /** قسم إنجليزي متعدد الترجمات (تشمل العربية عادةً) ⇒ يُعرض كاملاً. */
    public static boolean isMultiCategory(String name) {
        if (name == null) return false;
        String n = name.trim();
        if (n.isEmpty() || PERSIAN.matcher(n).find()) return false;
        return MULTI_LIST.matcher(n).find();
    }

    /** قسم إنجليزي يُعلن العربية بالاسم، أو قائمة معروفة محتواها عربي ⇒ تُرشَّح عناصرها. */
    public static boolean isMarkerCategory(String name) {
        if (name == null) return false;
        String n = name.trim();
        if (n.isEmpty() || PERSIAN.matcher(n).find()) return false;
        if (ARABIC_LIST.matcher(n).find()) return true;
        String lower = n.toLowerCase(Locale.ROOT);
        for (String extra : EXTRA_ARABIC_LISTS) {
            if (lower.startsWith(extra)) return true;
        }
        return false;
    }

    /** علامة AR داخل اسم العنصر (بداية كلمة AR متبوعة بفاصل). */
    public static boolean hasArabicMark(String name) {
        return name != null && AR_MARK.matcher(name).find();
    }

    // ------------------------------------------------------------ الأقسام

    /**
     * يُرشّح قائمة الأقسام ويحفظ معرّفات كل نوع (عربي/متعدد الترجمات/مُعلَن)
     * لترشيح العناصر لاحقاً على مستوى كل قسم.
     */
    public static List<IptvModels.Category> filterCategories(String section,
                                                            List<IptvModels.Category> all) {
        if (!filterOn() || all == null) return all;
        List<IptvModels.Category> kept = new ArrayList<>();
        Set<String> arabic = new HashSet<>();
        Set<String> multi = new HashSet<>();
        Set<String> marker = new HashSet<>();

        for (IptvModels.Category c : all) {
            if (c == null) continue;
            if (c.id != null && "all".equalsIgnoreCase(c.id)) {
                kept.add(c);
                continue;
            }
            String name = c.name == null ? "" : c.name;
            if (isArabicCategory(name)) {
                kept.add(c);
                arabic.add(c.id);
            } else if (isMultiCategory(name)) {
                kept.add(c);
                multi.add(c.id);
            } else if (isMarkerCategory(name)) {
                kept.add(c);
                marker.add(c.id);
            }
        }

        // الأقسام العربية أولاً كي يكون القسم الافتراضي عند فتح التبويب عربياً
        // (القوائم الإنجليزية المترجمة تبقى متاحة لكن لا تتصدّر).
        List<IptvModels.Category> ordered = new ArrayList<>(kept.size());
        for (IptvModels.Category c : kept) {
            if (c.id != null && ("all".equalsIgnoreCase(c.id) || arabic.contains(c.id))) ordered.add(c);
        }
        for (IptvModels.Category c : kept) {
            if (c.id == null || (!"all".equalsIgnoreCase(c.id) && !arabic.contains(c.id))) ordered.add(c);
        }

        saveIds(section, KEY_ARABIC, arabic);
        saveIds(section, KEY_MULTI, multi);
        saveIds(section, KEY_MARKER, marker);
        synchronized (ARABIC_CATS) { ARABIC_CATS.put(key(section), arabic); }
        synchronized (MULTI_CATS) { MULTI_CATS.put(key(section), multi); }
        synchronized (MARKER_CATS) { MARKER_CATS.put(key(section), marker); }
        return ordered;
    }

    private static String key(String section) {
        return (section == null || section.isEmpty()) ? "live" : section;
    }

    private static void saveIds(String section, String keyPrefix, Set<String> ids) {
        Context ctx = App.getAppContext();
        if (ctx == null) return;
        try {
            JSONArray arr = new JSONArray();
            for (String id : ids) arr.put(id);
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(keyPrefix + key(section), arr.toString())
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    private static Set<String> loadIds(String section, String keyPrefix, Map<String, Set<String>> cache) {
        String k = key(section);
        synchronized (cache) {
            Set<String> cached = cache.get(k);
            if (cached != null) return cached;
        }
        Set<String> ids = new HashSet<>();
        Context ctx = App.getAppContext();
        if (ctx != null) {
            try {
                SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                String raw = sp.getString(keyPrefix + k, "");
                if (raw != null && !raw.isEmpty()) {
                    JSONArray arr = new JSONArray(raw);
                    for (int i = 0; i < arr.length(); i++) {
                        String id = arr.optString(i, "");
                        if (!id.isEmpty()) ids.add(id);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        synchronized (cache) { cache.put(k, ids); }
        return ids;
    }

    public static Set<String> arabicCategoryIds(String section) {
        return loadIds(section, KEY_ARABIC, ARABIC_CATS);
    }

    // ------------------------------------------------------------ العناصر

    /** معرّفات الأقسام التي تُعرض كاملة (متعدد الترجمات). */
    public static boolean isFullListCategory(String section, String categoryId) {
        if (!filterOn() || categoryId == null || categoryId.isEmpty()) return false;
        return loadIds(section, KEY_MULTI, MULTI_CATS).contains(categoryId);
    }

    /**
     * هل نُرشّح عناصر هذا الطلب؟
     * «الكل» + أقسام «العربية المُعلنة» + القوائم المعروفة فقط.
     */
    public static boolean shouldFilterItems(String section, String categoryId) {
        if (!filterOn()) return false;
        if (categoryId == null || categoryId.isEmpty() || "all".equalsIgnoreCase(categoryId)) {
            return true;
        }
        if (isFullListCategory(section, categoryId)) return false;
        if (loadIds(section, KEY_ARABIC, ARABIC_CATS).contains(categoryId)) return false;
        return loadIds(section, KEY_MARKER, MARKER_CATS).contains(categoryId);
    }

    /**
     * v7.18.3 — ترشيح قائمة عناصر محمّلة من الكاش/الفهرس.
     * السبب: `IptvSearchIndex` يُحفظ **قبل** الفلترة، وكاش الكتالوج قد يكون مليئاً
     * قبل تشغيل الزر، فكان المسار «كاش/فهرس» يعرض كل العناصر بينما الفلتر شغّال
     * (عَرَضه: زر «العربي فقط» يُقلَب بلا أي تغيير في القائمة).
     */
    public static List<IptvModels.Item> filterItems(String section, String categoryId,
                                                    List<IptvModels.Item> items) {
        if (!filterOn() || items == null || items.isEmpty()) return items;
        if (!shouldFilterItems(section, categoryId)) return items;
        List<IptvModels.Item> kept = new ArrayList<>(items.size());
        for (IptvModels.Item it : items) {
            if (it == null) continue;
            if (isArabicItem(section, it.categoryId, it.name)) kept.add(it);
        }
        return kept;
    }

    /**
     * هل نُبقي هذا العنصر؟
     *  - عنوان عربي، أو علامة AR بجانب الاسم، أو كلمة ARABIC،
     *  - أو ينتمي لقسم عربي معروف (الأدق حين تكون الأسماء إنجليزية).
     */
    public static boolean isArabicItem(String section, String categoryId, String name) {
        if (!filterOn()) return true;
        String n = name == null ? "" : name.trim();
        if (!n.isEmpty()) {
            if (ARABIC_LETTERS.matcher(n).find()) return true;
            if (hasArabicMark(n)) return true;
            String up = n.toUpperCase(Locale.ROOT);
            if (up.startsWith("AR ") || up.startsWith("AR:") || up.startsWith("AR-")
                    || up.startsWith("AR|") || up.startsWith("4K-AR") || up.startsWith("8K-AR")) {
                return true;
            }
            if (up.contains(" ARABIC")) return true;
        }
        return categoryId != null && !categoryId.isEmpty()
                && arabicCategoryIds(section).contains(categoryId);
    }
}
