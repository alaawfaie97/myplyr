package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * بوابة محتوى البالغين (v7.17.0).
 *
 * القسم مخفي افتراضياً: لا فئات ولا تبويب. يظهر فقط عند تشغيل الخيار من
 * بطاقة «علاء» في الإعدادات بعد إدخال الرمز.
 *
 * التعرّف على الفئات بالنمط لا بالمعرّف لأن البانلات تسمّيها بأشكال مختلفة
 * (ADULT / XXX / FOR ADULTS / للكبار ...).
 */
public final class AdultGate {

    private static final String PREFS = "myplyr_adult";
    private static final String KEY_ON = "adult_on";
    private static final String KEY_PIN = "adult_pin";
    private static final String KEY_CATS = "adult_cat_ids";

    /** الرمز الافتراضي — يُغيَّر من داخل البطاقة. */
    public static final String DEFAULT_PIN = "9630";

    private static final Pattern ADULT_RE = Pattern.compile(
            "(adult|xxx|for[\\s_]*adults|erotic|brazz|\\bporn|للكبار|للکبار|اباح|إباح|18\\s*\\+)",
            Pattern.CASE_INSENSITIVE);

    /**
     * v7.18.0: معرّفات فئات البالغين معزولة لكل اشتراك.
     * معرّفات الفئات تأتي من المزوّد، فمعرّف «محتوى عائلي» في اشتراك قد يكون معرّف
     * فئة بالغين في اشتراك آخر ⇒ كان يمكن حجب قسم عادي أو إظهار قسم محجوب.
     */
    private static final java.util.Map<String, Set<String>> catCache = new java.util.concurrent.ConcurrentHashMap<>();

    private static String catsKey() {
        long id = IptvStore.currentSubId();
        return id > 0 ? KEY_CATS + "_" + id : KEY_CATS;
    }

    private AdultGate() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** هل أظهر المستخدم محتوى البالغين؟ الافتراضي: لا. */
    public static boolean isOn(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ON, false);
    }

    public static void setOn(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(KEY_ON, on).apply();
    }

    public static String pin(Context ctx) {
        String p = prefs(ctx).getString(KEY_PIN, "");
        if (p == null || p.trim().isEmpty()) return DEFAULT_PIN;
        return p.trim();
    }

    public static boolean checkPin(Context ctx, String input) {
        return input != null && input.trim().equals(pin(ctx));
    }

    public static void setPin(Context ctx, String newPin) {
        if (newPin == null) return;
        String p = newPin.trim();
        if (p.length() < 3 || p.length() > 8) return;
        prefs(ctx).edit().putString(KEY_PIN, p).apply();
    }

    /** هل اسم هذه الفئة من فئات البالغين؟ */
    public static boolean isAdultName(String name) {
        return name != null && ADULT_RE.matcher(name).find();
    }

    /**
     * يسجّل معرّفات فئات البالغين المكتشفة — يُستدعى كل مرة تُجلب فيها الفئات
     * من البانل، فتُعرف لاحقاً عند فلترة نتائج البحث التي لا تحمل إلا categoryId.
     */
    public static void noteCategories(Context ctx, List<IptvModels.Category> cats) {
        if (cats == null || cats.isEmpty()) return;
        Set<String> ids = new HashSet<>();
        for (IptvModels.Category c : cats) {
            if (c != null && isAdultName(c.name)) ids.add(String.valueOf(c.id));
        }
        if (ids.isEmpty()) return;
        Set<String> merged = new HashSet<>(catIds(ctx));
        merged.addAll(ids);
        String key = catsKey();
        prefs(ctx).edit().putStringSet(key, merged).apply();
        catCache.put(key, merged);
    }

    private static Set<String> catIds(Context ctx) {
        String key = catsKey();
        Set<String> cached = catCache.get(key);
        if (cached == null) {
            Set<String> s = prefs(ctx).getStringSet(key, null);
            cached = (s == null) ? new HashSet<>() : new HashSet<>(s);
            catCache.put(key, cached);
        }
        return cached;
    }

    public static boolean isAdultCategory(Context ctx, String categoryId) {
        return categoryId != null && catIds(ctx).contains(categoryId);
    }

    /** فئة بالغين، أو عنصر تابع لفئة بالغين. */
    public static boolean isAdultItem(Context ctx, IptvModels.Item it) {
        return it != null && isAdultCategory(ctx, it.categoryId);
    }

    /** يُسقط فئات البالغين من قائمة الفئات عندما تكون البوابة مغلقة. */
    public static void filterCategories(Context ctx, List<IptvModels.Category> cats) {
        if (cats == null || cats.isEmpty()) return;
        noteCategories(ctx, cats);
        if (isOn(ctx)) return;
        for (int i = cats.size() - 1; i >= 0; i--) {
            IptvModels.Category c = cats.get(i);
            if (c != null && isAdultCategory(ctx, c.id)) cats.remove(i);
        }
    }

    /** يُسقط عناصر البالغين من قائمة (نتائج بحث / كتالوج) عندما تكون البوابة مغلقة. */
    public static void filterItems(Context ctx, List<IptvModels.Item> items) {
        if (items == null || items.isEmpty() || isOn(ctx)) return;
        for (int i = items.size() - 1; i >= 0; i--) {
            if (isAdultItem(ctx, items.get(i))) items.remove(i);
        }
    }
}
