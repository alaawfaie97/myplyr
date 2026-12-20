package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * أقسام الاشتراك: المثبّتة في الشريط العلوي + آخر قسم استُخدم — لكل اشتراك وقسم (بث/أفلام/مسلسلات) بذاته.
 * مفاتيح الاشتراك مقيّدة بـ subId لأن معرّفات الأقسام مرتبطة باللوحة لا بالتطبيق.
 */
public final class IptvCatPrefs {

    private static final String PREF = "myplyr_settings";

    private IptvCatPrefs() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static String pinKey(long subId, String section) {
        return "cat_pins_" + subId + "_" + section;
    }

    private static String lastKey(long subId, String section) {
        return "cat_last_" + subId + "_" + section;
    }

    public static List<String> pins(Context ctx, long subId, String section) {
        List<String> out = new ArrayList<>();
        String raw = prefs(ctx).getString(pinKey(subId, section), "");
        if (raw == null || raw.isEmpty()) return out;
        for (String s : raw.split(",")) {
            String t = s.trim();
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
        }
        return out;
    }

    public static void setPins(Context ctx, long subId, String section, List<String> ids) {
        StringBuilder sb = new StringBuilder();
        for (String id : ids) {
            if (id == null || id.isEmpty()) continue;
            if (sb.indexOf(id) >= 0) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(id);
        }
        prefs(ctx).edit().putString(pinKey(subId, section), sb.toString()).apply();
    }

    /** يرجّع true إذا صار مثبّتًا بعد التبديل. */
    public static boolean togglePin(Context ctx, long subId, String section, String categoryId) {
        List<String> ids = pins(ctx, subId, section);
        boolean pinnedNow;
        if (ids.contains(categoryId)) {
            ids.remove(categoryId);
            pinnedNow = false;
        } else {
            ids.add(categoryId);
            pinnedNow = true;
        }
        setPins(ctx, subId, section, ids);
        return pinnedNow;
    }

    public static String last(Context ctx, long subId, String section) {
        return prefs(ctx).getString(lastKey(subId, section), "");
    }

    public static void setLast(Context ctx, long subId, String section, String categoryId) {
        prefs(ctx).edit().putString(lastKey(subId, section), categoryId == null ? "" : categoryId).apply();
    }
}
