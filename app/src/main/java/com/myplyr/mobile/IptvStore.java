package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Toast;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class IptvStore {

    private static final String PREFS_NAME = "myplyr_iptv";
    private static final String KEY_SUBSCRIPTIONS = "subscriptions";
    private static final String KEY_FAVORITES = "favorites";
    /**
     * v7.9: آخر سيرفر نجح فعلاً. يُجرَّب أولاً دائماً في سباق الـfailover،
     * فلا نضيع ثوانٍ على 20 ميرور محجوب قبل الوصول للشغّال.
     */
    private static final String KEY_LAST_GOOD_SERVER = "last_good_server";

    /**
     * v8.0 — عزل المفضّلة لكل اشتراك.
     * سبب العطل: معرّفات series_id/stream_id تأتي من المزوّد نفسه، فرقم واحد قد يشير
     * إلى محتوى مختلف عند اشتراكين (لوحة متشابهة). القائمة كانت عامة بمفتاح
     * "series_<id>"، فتظهر مفضّلة اشتراك داخل اشتراك آخر وتفتح محتوى غلط.
     * الحل: دلو تخزين لكل اشتراك (favorites_sub_<id>) ونقل القديم مرة واحدة.
     */
    private static final String KEY_LAST_SUB_ID = "last_sub_id";
    private static final String KEY_FAV_MIGRATED = "fav_buckets_v1";
    private static volatile long currentSubId = -1L;

    /**
     * v7.18.0: آخر سيرفر ناجح صار معزولاً لكل اشتراك.
     * كان مفتاحاً عاماً واحداً، فسيرفر اشتراك «أ» يُجرَّب أولاً داخل اشتراك «ب»
     * (مضيف مختلف ⇒ فشل تلقائي وتأخير في كل فتح).
     */
    private static final java.util.Map<String, String> lastGoodCache = new java.util.concurrent.ConcurrentHashMap<>();

    private static String lastGoodKeyForSub() {
        long id = currentSubId();
        return id > 0 ? KEY_LAST_GOOD_SERVER + "_" + id : KEY_LAST_GOOD_SERVER;
    }

    public static void setLastGoodServer(String server) {
        if (server == null || server.trim().isEmpty()) return;
        String norm = normalizeServerUrl(server.trim());
        String key = lastGoodKeyForSub();
        lastGoodCache.put(key, norm);
        try {
            Context app = App.getAppContext();
            if (app != null) {
                app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putString(key, norm)
                        .apply();
            }
        } catch (Throwable ignored) {
        }
    }

    public static String getLastGoodServer() {
        String key = lastGoodKeyForSub();
        String cached = lastGoodCache.get(key);
        if (cached != null) return cached;
        try {
            Context app = App.getAppContext();
            if (app != null) {
                String v = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getString(key, "");
                if (v != null && !v.trim().isEmpty()) {
                    lastGoodCache.put(key, v);
                    return v;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** يُنادى من كل شاشة اشتراك بعد قراءة معرّفه: يثبّت الدلو الحالي وينقل المفضّلة القديمة مرة واحدة. */
    public static void setCurrentSubId(Context ctx, long subId) {
        if (subId <= 0) return;
        currentSubId = subId;
        try {
            Context app = (ctx != null) ? ctx.getApplicationContext() : App.getAppContext();
            if (app != null) {
                SharedPreferences p = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                p.edit().putLong(KEY_LAST_SUB_ID, subId).apply();
                migrateFavoritesToBuckets(p, subId);
            }
        } catch (Throwable ignored) {
        }
    }

    public static long currentSubId() {
        if (currentSubId > 0) return currentSubId;
        try {
            Context app = App.getAppContext();
            if (app != null) {
                currentSubId = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getLong(KEY_LAST_SUB_ID, -1L);
            }
        } catch (Throwable ignored) {
        }
        return currentSubId;
    }

    /** مفتاح دلو المفضّلة لاشتراك معيّن. */
    public static String favoritesKeyForSub(long subId) {
        return subId > 0 ? KEY_FAVORITES + "_sub_" + subId : KEY_FAVORITES;
    }

    private String favKey() {
        long id = currentSubId();
        return favoritesKeyForSub(id);
    }

    /** نقل المفضّلة القديمة (العامة) إلى دلو الاشتراك الحالي — مرة واحدة فقط. */
    private static synchronized void migrateFavoritesToBuckets(SharedPreferences p, long subId) {
        if (p.getBoolean(KEY_FAV_MIGRATED, false)) return;
        if (subId <= 0) return;
        String legacy = p.getString(KEY_FAVORITES, "");
        String bucket = favoritesKeyForSub(subId);
        try {
            JSONArray bucketArr = new JSONArray(p.getString(bucket, "[]"));
            if (legacy == null || legacy.trim().isEmpty() || "[]".equals(legacy.trim())) {
                p.edit().putBoolean(KEY_FAV_MIGRATED, true).apply();
                return;
            }
            JSONArray legacyArr = new JSONArray(legacy);
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (int i = 0; i < bucketArr.length(); i++) {
                JSONObject o = bucketArr.optJSONObject(i);
                if (o != null) seen.add(o.optString("url"));
            }
            for (int i = 0; i < legacyArr.length(); i++) {
                JSONObject o = legacyArr.optJSONObject(i);
                if (o == null) continue;
                if (!seen.add(o.optString("url"))) continue;
                bucketArr.put(o);
            }
            p.edit().putString(bucket, bucketArr.toString())
                    .putString(KEY_FAVORITES, "[]")
                    .putBoolean(KEY_FAV_MIGRATED, true)
                    .apply();
        } catch (JSONException ignored) {
        }
    }

    /** اسم الاشتراك الحالي — لعرضه في شاشة المفضّلة فيزول أي لبس. */
    public synchronized String currentSubName() {
        long id = currentSubId();
        if (id <= 0) return "";
        JSONObject o = get(id);
        return o != null ? o.optString("name", "") : "";
    }

    public static final String TYPE_XTREAM = "xtream";
    public static final String TYPE_M3U = "m3u";

    public static final String[] DEFAULT_ACTION_TV_MIRRORS = new String[]{
            "tg7080.top:80",
            "top1tv.is:2095",
            "vux8.top:80",
            "hq-iptv.net",
            "ebtiger.site:80",
            "bellhtop.com:8080",
            "at566.net",
            "s1.u-on.to:2095",
            "ali5g30.top:80",
            "toytcl.xyz:8080",
            "riding12660.cdn-24.me",
            "sawa2026.vip:80",
            "istar1.pro:80",
            "fal2.xyz:80",
            "yshoots.com:80",
            "alico20.top:80",
            "belltv.org:80",
            "b1718o.top:80",
            "saromatv.org:80",
            "teratv.online:80"
    };

    /**
     * مرايا ACTION TV المدمجة معطّلة افتراضياً لحماية خصوصية الاشتراكات الخاصة
     * ومنع إرسال بيانات الدخول لخوادم خارجية ما لم يفعّلها المستخدم صراحة من الإعدادات.
     */
    public static java.util.List<String> defaultMirrors() {
        try {
            Context app = App.getAppContext();
            if (app == null || !new SettingsStore(app).isActionMirrorsAllowed()) {
                return java.util.Collections.emptyList();
            }
        } catch (Throwable ignored) {
            return java.util.Collections.emptyList();
        }
        return java.util.Arrays.asList(DEFAULT_ACTION_TV_MIRRORS);
    }

    public static boolean isActionTvMirrorHost(String serverOrHost) {
        if (serverOrHost == null || serverOrHost.trim().isEmpty()) return false;
        String key = IptvApiClient.getHostKey(normalizeServerUrl(serverOrHost.trim()));
        if (key.isEmpty()) return false;
        for (String mirror : DEFAULT_ACTION_TV_MIRRORS) {
            String mKey = IptvApiClient.getHostKey(normalizeServerUrl(mirror));
            if (key.equalsIgnoreCase(mKey)) {
                return true;
            }
        }
        return false;
    }

    public static final String[] DEFAULT_WORLD8K_MIRRORS = new String[]{
            "https://cf.bexa593.xyz",
            "http://cf.bexa593.xyz",
            "http://bexa593.xyz"
    };

    /** Returns true if {@code serverOrHost} belongs to the built-in World 8K mirror cluster. */
    public static boolean isWorld8kMirrorHost(String serverOrHost) {
        if (serverOrHost == null || serverOrHost.trim().isEmpty()) return false;
        String key = IptvApiClient.getHostKey(normalizeServerUrl(serverOrHost.trim()));
        int colon = key.indexOf(':');
        if (colon >= 0) {
            key = key.substring(0, colon);
        }
        return "bexa593.xyz".equalsIgnoreCase(key)
                || "cf.bexa593.xyz".equalsIgnoreCase(key)
                || "sena845.xyz".equalsIgnoreCase(key);
    }

    /**
     * Resolves provider-safe mirrors for an IPTV subscription without leaking credentials across
     * unrelated providers:
     * <ul>
     *   <li>For World 8K ({@code bexa593.xyz} / {@code cf.bexa593.xyz}), guarantees Cloudflare HTTP+HTTPS
     *       and origin mirrors are available even when {@code existingMirrors} is missing or partial.</li>
     *   <li>For ACTION TV hosts ({@code alico20} / {@code tg7080}), attaches {@link #defaultMirrors()}
     *       only when {@code existingMirrors} is empty and user preference allows it.</li>
     * </ul>
     */
    public static java.util.List<String> resolveSubscriptionMirrors(String server, java.util.List<String> existingMirrors) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        boolean isWorld8k = isWorld8kMirrorHost(server);
        if (existingMirrors != null) {
            for (String m : existingMirrors) {
                if (m == null) continue;
                String trimmed = m.trim();
                if (!trimmed.isEmpty()) {
                    out.add(trimmed);
                    if (isWorld8kMirrorHost(trimmed)) {
                        isWorld8k = true;
                    }
                }
            }
        }
        if (isWorld8k) {
            for (String m : DEFAULT_WORLD8K_MIRRORS) {
                out.add(m);
            }
            return new ArrayList<>(out);
        }
        if (out.isEmpty() && server != null) {
            String lower = server.toLowerCase(java.util.Locale.ROOT);
            if (isActionTvMirrorHost(server) || lower.contains("alico20") || lower.contains("tg7080")) {
                out.addAll(defaultMirrors());
            }
        }
        return new ArrayList<>(out);
    }

    private final Context context;
    private final SharedPreferences sp;

    public IptvStore(Context ctx) {
        context = ctx != null ? ctx.getApplicationContext() : null;
        sp = (context != null) ? context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                : ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        // v8.0: ترحيل المفضّلة القديمة إلى دلو الاشتراك عند أول استخدام (حتى لو لم تُفتح شاشة اشتراك)
        try {
            long last = sp.getLong(KEY_LAST_SUB_ID, -1L);
            if (last > 0) {
                if (currentSubId <= 0) currentSubId = last;
                migrateFavoritesToBuckets(sp, last);
            }
        } catch (Throwable ignored) {
        }
    }

    public synchronized List<JSONObject> getAll() {
        List<JSONObject> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString(KEY_SUBSCRIPTIONS, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                list.add(arr.getJSONObject(i));
            }
        } catch (JSONException ignored) {
        }
        Collections.sort(list, (a, b) -> Long.compare(b.optLong("ts"), a.optLong("ts")));
        return list;
    }

    private synchronized void saveAll(List<JSONObject> list) {
        JSONArray arr = new JSONArray();
        for (JSONObject o : list) {
            arr.put(o);
        }
        sp.edit().putString(KEY_SUBSCRIPTIONS, arr.toString()).apply();
    }

    public synchronized JSONObject get(long id) {
        for (JSONObject o : getAll()) {
            if (o.optLong("id") == id) {
                return o;
            }
        }
        return null;
    }

    public synchronized long addXtream(String name, String server, String username, String password) {
        return addXtream(name, server, username, password, Collections.emptyList());
    }

    /**
     * v7.18.0: معرّف فريد مضمون.
     * كان المعرّف = System.currentTimeMillis()، وإضافة اشتراكين في حلقة سريعة (بذرة/استيراد)
     * تمنحهما نفس الملّي ثانية ⇒ نفس المعرّف ⇒ يختلط أمرهما (تعديل/حذف/مفضلة).
     */
    private synchronized long nextSubscriptionId() {
        long id = System.currentTimeMillis();
        while (get(id) != null) {
            id++;
        }
        return id;
    }

    public synchronized long addXtream(String name, String server, String username, String password, List<String> mirrors) {
        long id = nextSubscriptionId();
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("type", TYPE_XTREAM);
            o.put("name", (name != null && !name.trim().isEmpty()) ? name.trim() : normalizeServerName(server));
            o.put("server", normalizeServerUrl(server));
            o.put("username", username != null ? username.trim() : "");
            o.put("password", password != null ? password.trim() : "");
            o.put("url", "");
            JSONArray mArr = new JSONArray();
            if (mirrors != null) {
                for (String m : mirrors) {
                    if (m != null && !m.trim().isEmpty()) {
                        mArr.put(m.trim());
                    }
                }
            }
            o.put("mirrors", mArr);
            o.put("ts", id);
        } catch (JSONException ignored) {
        }
        List<JSONObject> list = getAll();
        list.add(o);
        saveAll(list);
        return id;
    }

    public synchronized void setMirrors(long id, List<String> hosts) {
        List<JSONObject> list = getAll();
        for (JSONObject o : list) {
            if (o.optLong("id") == id) {
                try {
                    JSONArray arr = new JSONArray();
                    if (hosts != null) {
                        for (String h : hosts) {
                            if (h != null && !h.trim().isEmpty()) {
                                arr.put(h.trim());
                            }
                        }
                    }
                    o.put("mirrors", arr);
                } catch (JSONException ignored) {
                }
                break;
            }
        }
        saveAll(list);
    }

    public static List<String> getMirrors(JSONObject sub) {
        List<String> list = new ArrayList<>();
        if (sub == null) return list;
        JSONArray arr = sub.optJSONArray("mirrors");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String m = arr.optString(i, "").trim();
                if (!m.isEmpty()) {
                    list.add(m);
                }
            }
        }
        return list;
    }

    public synchronized List<String> getMirrors(long id) {
        return getMirrors(get(id));
    }

    public synchronized void updateServer(long id, String server) {
        if (server == null || server.trim().isEmpty()) return;
        String normalized = normalizeServerUrl(server);
        List<JSONObject> list = getAll();
        for (JSONObject o : list) {
            if (o.optLong("id") == id) {
                try {
                    o.put("server", normalized);
                } catch (JSONException ignored) {
                }
                break;
            }
        }
        saveAll(list);
    }

    public synchronized void updateSubscriptionMeta(
            long id,
            String status,
            long expDateEpochSec,
            int activeCons,
            int maxConnections
    ) {
        List<JSONObject> list = getAll();
        boolean changed = false;
        for (JSONObject o : list) {
            if (o.optLong("id") == id) {
                try {
                    if (status != null) o.put("sub_status", status.trim());
                    o.put("exp_date", Math.max(0L, expDateEpochSec));
                    o.put("active_cons", Math.max(0, activeCons));
                    o.put("max_connections", Math.max(0, maxConnections));
                    o.put("last_auth_ms", System.currentTimeMillis());
                    changed = true;
                } catch (JSONException ignored) {
                }
                break;
            }
        }
        if (changed) saveAll(list);
    }

    public static boolean isSubscriptionExpired(long expDateEpochSec, String status, long nowMs) {
        if (status != null) {
            String s = status.trim();
            if ("Expired".equalsIgnoreCase(s)
                    || "Disabled".equalsIgnoreCase(s)
                    || "Banned".equalsIgnoreCase(s)) {
                return true;
            }
        }
        return expDateEpochSec > 0L && expDateEpochSec <= (Long.MAX_VALUE / 1000L)
                && (expDateEpochSec * 1000L) < nowMs;
    }

    public static boolean isSubscriptionExpiringSoon(long expDateEpochSec, long nowMs) {
        if (expDateEpochSec <= 0L || expDateEpochSec > (Long.MAX_VALUE / 1000L)) return false;
        long diffMs = (expDateEpochSec * 1000L) - nowMs;
        return diffMs >= 0L && diffMs <= 7L * 86_400_000L;
    }

    public static String formatExpiryBadge(long expDateEpochSec, String status, long nowMs) {
        if (isSubscriptionExpired(expDateEpochSec, status, nowMs)) {
            return "منتهي الصلاحية";
        }
        if (expDateEpochSec <= 0L) {
            if (status != null && !status.trim().isEmpty()) {
                return "نشط • غير محدود";
            }
            return "";
        }
        long diffMs = (expDateEpochSec * 1000L) - nowMs;
        long days = diffMs / 86_400_000L;
        if (days == 0L) {
            long hours = Math.max(1L, diffMs / 3_600_000L);
            return "ينتهي خلال " + hours + " س";
        }
        return "متبقي " + days + " يوم";
    }

    public static String formatConnectionsBadge(int activeCons, int maxConnections) {
        if (maxConnections <= 0) return "";
        return Math.max(0, activeCons) + " / " + maxConnections + " أجهزة";
    }

    public synchronized long addM3u(String name, String url) {
        return addM3u(name, url, null);
    }

    /**
     * v7.23.0 — قائمة M3U مع رابط دليل برامج (EPG) اختياري.
     * القوائم العامة تحمل اختبار الترويسة x-tvg-url، وبدون حفظه يجيء
     * المشغّل بدليل فارغ رغم توفّره. الرابط يُحفظ في حقل epg_url.
     */
    public synchronized long addM3u(String name, String url, String epgUrl) {
        long id = nextSubscriptionId();
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("type", TYPE_M3U);
            o.put("name", (name != null && !name.trim().isEmpty()) ? name.trim() : LinkStore.autoName(url));
            o.put("server", "");
            o.put("username", "");
            o.put("password", "");
            o.put("url", url != null ? url.trim() : "");
            o.put("epg_url", epgUrl != null ? epgUrl.trim() : "");
            o.put("mirrors", new JSONArray());
            o.put("ts", id);
        } catch (JSONException ignored) {
        }
        List<JSONObject> list = getAll();
        list.add(o);
        saveAll(list);
        return id;
    }

    /** رابط EPG المخزّن لاشتراك M3U (أو ""). */
    public static String getEpgUrl(JSONObject sub) {
        if (sub == null) return "";
        String v = sub.optString("epg_url", "");
        return v != null ? v.trim() : "";
    }

    /** يحفظ/يعدّل رابط EPG لاشتراك M3U — يتجاهل الفراغ. */
    public synchronized void setEpgUrl(long id, String epgUrl) {
        String clean = (epgUrl != null) ? epgUrl.trim() : "";
        List<JSONObject> list = getAll();
        for (JSONObject o : list) {
            if (o.optLong("id", -1L) != id) continue;
            try {
                o.put("epg_url", clean);
            } catch (JSONException ignored) {
            }
            saveAll(list);
            return;
        }
    }

    /** أول اشتراك M3U يطابق الرابط (لربط دليل مكتشف من الترويسة باشتراكه). */
    public synchronized JSONObject findM3uByUrl(String url) {
        String target = IptvM3uMeta.normalize(url);
        if (target.isEmpty()) return null;
        for (JSONObject o : getAll()) {
            if (!TYPE_M3U.equalsIgnoreCase(o.optString("type", ""))) continue;
            if (target.equalsIgnoreCase(IptvM3uMeta.normalize(o.optString("url", "")))) return o;
        }
        return null;
    }

    /** هل الاشتراك M3U؟ */
    public static boolean isM3u(JSONObject sub) {
        return sub != null && TYPE_M3U.equalsIgnoreCase(sub.optString("type", ""));
    }

    public synchronized void delete(long id) {
        List<JSONObject> list = getAll();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).optLong("id") == id) {
                list.remove(i);
                break;
            }
        }
        // v8.0: لا نترك مفضّلة اشتراك محذوف معلّقة في التخزين
        try {
            sp.edit().remove(favoritesKeyForSub(id)).apply();
        } catch (Throwable ignored) {
        }
        saveAll(list);
    }

    public synchronized List<JSONObject> getFavorites() {
        List<JSONObject> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString(favKey(), "[]"));
            for (int i = 0; i < arr.length(); i++) {
                list.add(arr.getJSONObject(i));
            }
        } catch (JSONException ignored) {
        }
        Collections.sort(list, (a, b) -> Long.compare(b.optLong("ts"), a.optLong("ts")));
        return list;
    }

    private synchronized void saveFavorites(List<JSONObject> list) {
        JSONArray arr = new JSONArray();
        for (JSONObject o : list) {
            arr.put(o);
        }
        sp.edit().putString(favKey(), arr.toString()).apply();
    }

    public synchronized void addFavorite(String name, String url) {
        addFavorite(name, url, null, null, null);
    }

    public synchronized void addFavorite(String name, String url, String directUrl) {
        addFavorite(name, url, directUrl, null, null);
    }

    public synchronized void addFavorite(String name, String url, String directUrl, String ckey) {
        addFavorite(name, url, directUrl, ckey, null);
    }

    public synchronized void addFavorite(String name, String url, String directUrl, String ckey, String cover) {
        if (url == null || url.trim().isEmpty()) return;
        String cleanUrl = url.trim();
        List<JSONObject> list = getFavorites();
        JSONObject existing = null;
        for (JSONObject o : list) {
            if (cleanUrl.equals(o.optString("url"))) {
                existing = o;
                break;
            }
        }
        long now = System.currentTimeMillis();
        if (existing != null) {
            try {
                if (name != null && !name.trim().isEmpty()) {
                    existing.put("name", name.trim());
                }
                if (directUrl != null && !directUrl.trim().isEmpty()) {
                    existing.put("direct_url", directUrl.trim());
                }
                if (ckey != null && !ckey.trim().isEmpty()) {
                    existing.put("ckey", ckey.trim());
                }
                if (cover != null && !cover.trim().isEmpty()) {
                    existing.put("cover", cover.trim());
                }
                existing.put("ts", now);
            } catch (JSONException ignored) {
            }
        } else {
            JSONObject o = new JSONObject();
            try {
                o.put("name", (name != null && !name.trim().isEmpty()) ? name.trim() : LinkStore.autoName(cleanUrl));
                o.put("url", cleanUrl);
                if (directUrl != null && !directUrl.trim().isEmpty()) {
                    o.put("direct_url", directUrl.trim());
                }
                if (ckey != null && !ckey.trim().isEmpty()) {
                    o.put("ckey", ckey.trim());
                }
                if (cover != null && !cover.trim().isEmpty()) {
                    o.put("cover", cover.trim());
                }
                o.put("ts", now);
                list.add(o);
            } catch (JSONException ignored) {
            }
        }
        saveFavorites(list);
    }

    public synchronized String getFavoriteCkey(String url) {
        if (url == null || url.trim().isEmpty()) return "";
        String cleanUrl = url.trim();
        for (JSONObject o : getFavorites()) {
            String itemUrl = o.optString("url", "").trim();
            if (cleanUrl.equalsIgnoreCase(itemUrl)) {
                String ck = o.optString("ckey", "");
                return (ck != null) ? ck.trim() : "";
            }
        }
        return "";
    }

    public static void addFavoriteResolved(final Context ctx, final String name, final String streamUrl) {
        addFavoriteResolved(ctx, name, streamUrl, null, null);
    }

    public static void addFavoriteResolved(final Context ctx, final String name, final String streamUrl, final String ckey) {
        addFavoriteResolved(ctx, name, streamUrl, ckey, null);
    }

    public static void addFavoriteResolved(final Context ctx, final String name, final String streamUrl, final String ckey, final String cover) {
        addFavoriteResolved(ctx, name, streamUrl, ckey, cover, null);
    }

    public static void addFavoriteResolved(final Context ctx, final String name, final String streamUrl, final String ckey, final String cover, @Nullable final Runnable onComplete) {
        if (ctx == null) return;
        final Context appCtx = ctx.getApplicationContext();
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        new IptvApiClient().resolveDirectUrl(streamUrl, new IptvApiClient.Callback<String>() {
            @Override
            public void onSuccess(String resolvedUrl) {
                String direct = (resolvedUrl != null && !resolvedUrl.isEmpty()) ? resolvedUrl : "";
                new IptvStore(appCtx).addFavorite(name, streamUrl, direct, ckey, cover);
                main.post(() -> {
                    try {
                        Toast.makeText(appCtx, appCtx.getString(R.string.fav_added_direct), Toast.LENGTH_SHORT).show();
                    } catch (Exception ignored) {
                    }
                    if (onComplete != null) onComplete.run();
                });
            }

            @Override
            public void onError(String error) {
                new IptvStore(appCtx).addFavorite(name, streamUrl, "", ckey, cover);
                main.post(() -> {
                    try {
                        Toast.makeText(appCtx, appCtx.getString(R.string.fav_added), Toast.LENGTH_SHORT).show();
                    } catch (Exception ignored) {
                    }
                    if (onComplete != null) onComplete.run();
                });
            }
        });
    }

    public synchronized boolean removeFavorite(String url) {
        if (url == null) return false;
        String cleanUrl = url.trim();
        List<JSONObject> list = getFavorites();
        boolean removed = false;
        for (int i = 0; i < list.size(); i++) {
            if (cleanUrl.equals(list.get(i).optString("url"))) {
                list.remove(i);
                removed = true;
                break;
            }
        }
        if (!removed) {
            for (int i = 0; i < list.size(); i++) {
                String u = list.get(i).optString("url", "").trim();
                if (cleanUrl.equalsIgnoreCase(u)) {
                    list.remove(i);
                    removed = true;
                    break;
                }
            }
        }
        if (removed) {
            saveFavorites(list);
            if (context != null) SyncManager.recordLocalFavDelete(context);
        }
        return removed;
    }

    public synchronized boolean removeFavoriteLoose(String name, String url) {
        return removeFavoriteLoose(name, url, null, 0);
    }

    public synchronized boolean removeFavoriteLoose(String name, String url, String type, long ts) {
        String cleanUrl = (url != null) ? url.trim() : "";
        String cleanName = (name != null) ? name.trim() : "";
        if (cleanUrl.isEmpty() && cleanName.isEmpty()) return false;

        List<JSONObject> list = getFavorites();
        int bestIdx = -1;
        long minTsDiff = Long.MAX_VALUE;

        for (int i = 0; i < list.size(); i++) {
            JSONObject o = list.get(i);
            String oUrl = o.optString("url", "").trim();
            String oDirect = o.optString("direct_url", "").trim();
            String oName = o.optString("name", "").trim();
            String oType = o.optString("type", "").trim();
            long oTs = o.optLong("ts", 0);

            // 1. Loose URL match
            if (!cleanUrl.isEmpty()) {
                if (cleanUrl.equalsIgnoreCase(oUrl) || (!oDirect.isEmpty() && cleanUrl.equalsIgnoreCase(oDirect))) {
                    bestIdx = i;
                    break;
                }
            }

            // 2. Name + type + close ts match
            if (!cleanName.isEmpty() && cleanName.equalsIgnoreCase(oName)) {
                boolean typeMatches = (type == null || type.isEmpty() || oType.isEmpty() || type.equalsIgnoreCase(oType));
                if (typeMatches) {
                    long diff = (ts > 0 && oTs > 0) ? Math.abs(ts - oTs) : 0;
                    if (diff < minTsDiff) {
                        minTsDiff = diff;
                        bestIdx = i;
                        if (diff <= 10 * 60 * 1000L) {
                            break;
                        }
                    }
                }
            }
        }

        if (bestIdx != -1) {
            list.remove(bestIdx);
            saveFavorites(list);
            if (context != null) SyncManager.recordLocalFavDelete(context);
            return true;
        }
        return false;
    }

    public synchronized boolean isFavorite(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        String cleanUrl = url.trim();
        for (JSONObject o : getFavorites()) {
            if (cleanUrl.equals(o.optString("url"))) {
                return true;
            }
        }
        return false;
    }

    /** Favorite a whole series (no stream URL): identified by ckey "series_<id>". */
    public synchronized void addSeriesFavorite(String name, String seriesId, String server, String username, String password) {
        addSeriesFavorite(name, seriesId, server, username, password, null);
    }

    public synchronized void addSeriesFavorite(String name, String seriesId, String server, String username, String password, String cover) {
        if (seriesId == null || seriesId.trim().isEmpty()) return;
        String ckey = "series_" + seriesId.trim();
        List<JSONObject> list = getFavorites();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (ckey.equals(list.get(i).optString("ckey"))) {
                list.remove(i);
            }
        }
        JSONObject o = new JSONObject();
        try {
            o.put("name", (name != null && !name.trim().isEmpty()) ? name.trim() : ("مسلسل " + seriesId));
            o.put("url", "series:" + seriesId.trim());
            o.put("type", "series");
            o.put("series_id", seriesId.trim());
            o.put("server", server == null ? "" : server.trim());
            o.put("username", username == null ? "" : username.trim());
            o.put("password", password == null ? "" : password.trim());
            o.put("ckey", ckey);
            if (cover != null && !cover.trim().isEmpty()) {
                o.put("cover", cover.trim());
            }
            o.put("ts", System.currentTimeMillis());
            list.add(o);
        } catch (JSONException ignored) {
        }
        saveFavorites(list);
    }

    public synchronized boolean isFavoriteSeries(String seriesId) {
        if (seriesId == null || seriesId.trim().isEmpty()) return false;
        String ckey = "series_" + seriesId.trim();
        for (JSONObject o : getFavorites()) {
            if (ckey.equals(o.optString("ckey"))) return true;
        }
        return false;
    }

    public synchronized void removeFavoriteByCkey(String ckey) {
        if (ckey == null || ckey.trim().isEmpty()) return;
        List<JSONObject> list = getFavorites();
        boolean removed = false;
        for (int i = 0; i < list.size(); i++) {
            if (ckey.equals(list.get(i).optString("ckey"))) {
                list.remove(i);
                removed = true;
                break;
            }
        }
        if (removed) {
            saveFavorites(list);
            if (context != null) SyncManager.recordLocalFavDelete(context);
        }
    }

    public static String normalizeServerUrl(String server) {
        if (server == null) return "";
        String s = server.trim();
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = "http://" + s;
        }
        if (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    public static String normalizeServerName(String server) {
        String normalized = normalizeServerUrl(server);
        return LinkStore.autoName(normalized);
    }
}
