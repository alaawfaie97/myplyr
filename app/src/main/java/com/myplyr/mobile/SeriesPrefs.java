package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * تفضيلات قسم «مسلسلاتي» (v7.7) — قائمة «أنوي مشاهدته»، تعليم مسلسل كمكتمل،
 * تعليم حلقة كمشاهدة يدويًا، ووضع الترتيب.
 *
 * ملاحظة مهمة: هذا الملف لا يلمس أي schema قائم (LinkStore / HistoryStore / SyncManager)،
 * فهو تخزين إضافي بحت حتى لا تنكسر المزامنة مع الكمبيوتر.
 */
public class SeriesPrefs {

    private static final String PREFS = "myplyr_series";
    private static final String KEY_WATCHLIST = "watchlist";
    private static final String KEY_COMPLETED = "completed";
    private static final String KEY_EP_WATCHED = "ep_watched";
    private static final String KEY_EP_UNWATCHED = "ep_unwatched";
    private static final String KEY_SORT = "sort_mode";
    private static final String KEY_MANUAL = "manual_series";
    private static final String KEY_SEED_VERSION = "seed_version";

    public static final int SORT_LAST_WATCHED = 0;
    public static final int SORT_PROGRESS = 1;
    public static final int SORT_NAME = 2;
    public static final int SORT_EPISODES = 3;

    private final SharedPreferences sp;
    /**
     * v7.8.3 — تخزين مؤقت لمجموعات المفضّلات داخل النسخة نفسها: كانت readSet تُفكّ JSON من
     * SharedPreferences في كل نداء، وbuild() تناديها لكل مسلسل وكل حلقة (آلاف مرات على خيط الواجهة).
     * النسخة الواحدة تُعاش عادة داخل build() واحدة، فالكاش لا يخالف أي تعديل خارجي.
     */
    private final java.util.Map<String, Set<String>> setCache = new java.util.HashMap<>();

    public SeriesPrefs(Context ctx) {
        sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private Set<String> readSet(String key) {
        Set<String> cached = setCache.get(key);
        if (cached != null) return cached;
        Set<String> out = new HashSet<>();
        String raw = sp.getString(key, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String v = arr.optString(i, "");
                if (!v.isEmpty()) out.add(v);
            }
        } catch (Exception ignored) {
        }
        setCache.put(key, out);
        return out;
    }

    private void writeSet(String key, Set<String> set) {
        JSONArray arr = new JSONArray();
        for (String s : set) {
            arr.put(s);
        }
        sp.edit().putString(key, arr.toString()).apply();
        setCache.put(key, set);
    }

    private boolean contains(String key, String value) {
        return value != null && !value.isEmpty() && readSet(key).contains(value);
    }

    private void setContains(String key, String value, boolean on) {
        if (value == null || value.isEmpty()) return;
        Set<String> set = readSet(key);
        if (on) {
            set.add(value);
        } else {
            set.remove(value);
        }
        writeSet(key, set);
    }

    public boolean isInWatchlist(String seriesKey) {
        return contains(KEY_WATCHLIST, seriesKey);
    }

    public void setInWatchlist(String seriesKey, boolean on) {
        setContains(KEY_WATCHLIST, seriesKey, on);
    }

    public boolean isCompleted(String seriesKey) {
        return contains(KEY_COMPLETED, seriesKey);
    }

    public void setCompleted(String seriesKey, boolean on) {
        setContains(KEY_COMPLETED, seriesKey, on);
    }

    public boolean isEpisodeWatched(String seriesKey, int season, int episode) {
        return contains(KEY_EP_WATCHED, epKey(seriesKey, season, episode));
    }

    public void setEpisodeWatched(String seriesKey, int season, int episode, boolean on) {
        setContains(KEY_EP_WATCHED, epKey(seriesKey, season, episode), on);
    }

    public boolean isEpisodeUnwatched(String seriesKey, int season, int episode) {
        return contains(KEY_EP_UNWATCHED, epKey(seriesKey, season, episode));
    }

    public void setEpisodeUnwatched(String seriesKey, int season, int episode, boolean on) {
        setContains(KEY_EP_UNWATCHED, epKey(seriesKey, season, episode), on);
    }

    public static String epKey(String seriesKey, int season, int episode) {
        return (seriesKey == null ? "" : seriesKey) + "|S" + season + "E" + episode;
    }

    public int getSortMode() {
        return sp.getInt(KEY_SORT, SORT_LAST_WATCHED);
    }

    public void setSortMode(int mode) {
        sp.edit().putInt(KEY_SORT, mode).apply();
    }

    // ==================== مسلسلات مضافة يدويًا / قائمة أولية (v7.8) ====================

    /**
     * مسلسل مضاف يدويًا أو مُستورد من القائمة الأولية (Obsidian «متابعة»).
     */
    public static class ManualSeries {
        public String title = "";
        public String kind = "series";      // series | anime
        public boolean completed;           // شوهد بالكامل
        public boolean inProgress;          // قيد المتابعة
        public boolean fromSeed;            // جاء من القائمة الأولية
        /** حلقات معلومة: كل عنصر {season, episode} */
        public final List<int[]> episodes = new ArrayList<>();

        public String toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("t", title);
                o.put("k", kind);
                o.put("c", completed);
                o.put("p", inProgress);
                o.put("s", fromSeed);
                JSONArray eps = new JSONArray();
                for (int[] e : episodes) {
                    JSONArray one = new JSONArray();
                    one.put(e[0]);
                    one.put(e[1]);
                    eps.put(one);
                }
                o.put("e", eps);
            } catch (Exception ignored) {
            }
            return o.toString();
        }

        public static ManualSeries fromJson(JSONObject o) {
            ManualSeries m = new ManualSeries();
            if (o == null) return m;
            m.title = o.optString("t", "");
            m.kind = o.optString("k", "series");
            m.completed = o.optBoolean("c", false);
            m.inProgress = o.optBoolean("p", false);
            m.fromSeed = o.optBoolean("s", false);
            JSONArray eps = o.optJSONArray("e");
            if (eps != null) {
                for (int i = 0; i < eps.length(); i++) {
                    JSONArray one = eps.optJSONArray(i);
                    if (one == null || one.length() < 2) continue;
                    m.episodes.add(new int[]{one.optInt(0, 0), one.optInt(1, 0)});
                }
            }
            return m;
        }
    }

    public List<ManualSeries> getManualSeries() {
        List<ManualSeries> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString(KEY_MANUAL, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                ManualSeries m = ManualSeries.fromJson(arr.optJSONObject(i));
                if (!m.title.isEmpty()) out.add(m);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** يضيف مسلسلًا إن لم يكن موجودًا (نفس العنوان يتجاهل الإضافة) ويعيد true عند الإضافة. */
    public boolean addManualSeries(ManualSeries m) {
        if (m == null || m.title == null || m.title.trim().isEmpty()) return false;
        List<ManualSeries> list = getManualSeries();
        String norm = normTitle(m.title);
        for (ManualSeries x : list) {
            if (normTitle(x.title).equals(norm)) return false;
        }
        list.add(m);
        saveManual(list);
        return true;
    }

    public boolean removeManualSeries(String title) {
        if (title == null) return false;
        List<ManualSeries> list = getManualSeries();
        String norm = normTitle(title);
        boolean removed = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (normTitle(list.get(i).title).equals(norm)) {
                list.remove(i);
                removed = true;
            }
        }
        if (removed) saveManual(list);
        return removed;
    }

    public boolean hasManualSeries(String title) {
        if (title == null) return false;
        String norm = normTitle(title);
        for (ManualSeries x : getManualSeries()) {
            if (normTitle(x.title).equals(norm)) return true;
        }
        return false;
    }

    private void saveManual(List<ManualSeries> list) {
        JSONArray arr = new JSONArray();
        for (ManualSeries m : list) {
            try {
                arr.put(new JSONObject(m.toJson()));
            } catch (Exception ignored) {
            }
        }
        sp.edit().putString(KEY_MANUAL, arr.toString()).apply();
    }

    /** تطبيع عربي بسيط لمقارنة العناوين (يطابق SeriesLibrary.normalizeKey). */
    public static String normTitle(String s) {
        if (s == null) return "";
        String t = s.toLowerCase().trim()
                .replace("أ", "ا").replace("إ", "ا").replace("آ", "ا")
                .replace("ى", "ي").replace("ة", "ه")
                .replace("‌", "").replace("\u064B", "").replace("\u064C", "")
                .replace("\u064D", "").replace("\u064E", "").replace("\u064F", "")
                .replace("\u0650", "").replace("\u0651", "").replace("\u0652", "")
                .replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        return t;
    }

    public int getSeedVersion() {
        return sp.getInt(KEY_SEED_VERSION, 0);
    }

    public void setSeedVersion(int v) {
        sp.edit().putInt(KEY_SEED_VERSION, v).apply();
    }
}
