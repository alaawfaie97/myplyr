package com.myplyr.mobile;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.myplyr.mobile.i18n.T;

/**
 * v7.23.1 — كتالوج أفلام ومسلسلات مجانية من أرشيف الإنترنت (archive.org).
 *
 * لماذا الأرشيف: المستخدم يريد «مسلسلات وأفلام» لا قنوات مباشرة. الأرشيف
 * يجمع أفلاماً كلاسيكية وعربية ومسلسلات قديمة بترخيص عام، ويعطي ملفات MP4
 * مباشرة تدعم Range ⇒ تعمل مع ExoPlayer بلا أي وسيط أو حساب.
 *
 * قواعد الالتزام:
 * - لا شبكة على خيط الواجهة (executor داخلي + تسليم على main).
 * - التحليل دوال نقية مستقلة (قابلة لاختبار JVM) — الشبكة خارجها.
 * - أي فشل شبكي/تحليلي يُعيد رسالة عربية واضحة ولا يرمي استثناءً.
 */
public final class ArchiveVod {

    private static final String TAG = "ArchiveVod";
    private static final String SEARCH_ENDPOINT = "https://archive.org/advancedsearch.php";
    private static final String METADATA_ENDPOINT = "https://archive.org/metadata/";
    private static final String DOWNLOAD_ENDPOINT = "https://archive.org/download/";
    private static final String IMG_ENDPOINT = "https://archive.org/services/img/";
    private static final String USER_AGENT = "MyPlyr/7.23 (Android)";
    private static final int TIMEOUT_MS = 15000;
    /** حجم الصفحة — مكشوف للواجهة لتعرف هل يوجد المزيد. */
    public static final int PAGE_SIZE = 24;

    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "myplyr-archive");
        t.setDaemon(true);
        return t;
    });

    private ArchiveVod() {
    }

    /** عنصر واحد في نتائج البحث. */
    public static final class Item {
        public String id = "";
        public String title = "";
        public String year = "";
        public String description = "";
        public String mediatype = "";
        public String poster = "";

        public String subtitle() {
            String y = year != null ? year.trim() : "";
            if (!y.isEmpty() && !"null".equalsIgnoreCase(y)) return y;
            if ("movies".equalsIgnoreCase(mediatype)) return T.tr("فيلم", "Movie");
            if ("etree".equalsIgnoreCase(mediatype)) return T.tr("صوت", "Audio");
            return mediatype != null ? mediatype : "";
        }
    }

    /** تصنيف جاهز يظهر كزر في الشاشة. */
    public static final class Preset {
        public final String id;
        public final String label;
        public final String query;
        /** ترتيب الأرشيف: "titleSorter asc" للمسلسلات (يجمع الحلقات) و"downloads desc" للأفلام. */
        public final String sort;

        public Preset(String id, String label, String query) {
            this(id, label, query, "downloads desc");
        }

        public Preset(String id, String label, String query, String sort) {
            this.id = id;
            this.label = label;
            this.query = query;
            this.sort = sort;
        }
    }

    /** ترتيب افتراضي للبحث الحر. */
    public static final String SORT_POPULAR = "downloads desc";
    /** ترتيب الحلقات: أبجدي حتى تتجاور حلقات المسلسل الواحد. */
    public static final String SORT_TITLE = "titleSorter asc";

    /** كتالوجات جاهزة: كلها mediatype:movies (أفلام + مسلسلات مسجّلة). */
    public static List<Preset> presets() {
        List<Preset> list = new ArrayList<>();
        list.add(new Preset("series_ar", T.tr("مسلسلات عربية", "Arabic series"), "title:(مسلسل) AND mediatype:movies", SORT_TITLE));
        list.add(new Preset("movies_ar", T.tr("أفلام عربية", "Arabic movies"), "language:(Arabic) AND mediatype:movies"));
        list.add(new Preset("series_old", T.tr("مسلسلات قديمة", "Classic series"), "collection:(classic_tv) AND mediatype:movies", SORT_TITLE));
        list.add(new Preset("movies_hd", T.tr("أفلام عالمية", "World movies"), "collection:(moviesandfilms) AND mediatype:movies"));
        list.add(new Preset("animation", T.tr("أنيميشن", "Animation"), "collection:(animationandcartoons) AND mediatype:movies"));
        return list;
    }

    /** رابط البحث (مكشوف للاختبار) — ترتيب شعبي افتراضي. */
    public static String buildSearchUrl(String query, int page) {
        return buildSearchUrl(query, page, SORT_POPULAR);
    }

    /** رابط البحث مع ترتيب صريح. */
    public static String buildSearchUrl(String query, int page, String sort) {
        String q = (query == null || query.trim().isEmpty()) ? "mediatype:movies" : query.trim();
        int safePage = Math.max(1, page);
        String safeSort = (sort == null || sort.trim().isEmpty()) ? SORT_POPULAR : sort.trim();
        return SEARCH_ENDPOINT
                + "?q=" + enc(q)
                + "&fl%5B%5D=identifier"
                + "&fl%5B%5D=title"
                + "&fl%5B%5D=year"
                + "&fl%5B%5D=description"
                + "&fl%5B%5D=mediatype"
                + "&sort%5B%5D=" + enc(safeSort)
                + "&rows=" + PAGE_SIZE
                + "&page=" + safePage
                + "&output=json";
    }

    /** يحلّل رد البحث إلى عناصر (مكشوف للاختبار). */
    public static List<Item> parseSearch(String json) {
        List<Item> out = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) return out;
        try {
            JSONObject root = new JSONObject(json);
            JSONObject response = root.optJSONObject("response");
            if (response == null) return out;
            JSONArray docs = response.optJSONArray("docs");
            if (docs == null) return out;
            for (int i = 0; i < docs.length(); i++) {
                JSONObject d = docs.optJSONObject(i);
                if (d == null) continue;
                Item item = new Item();
                item.id = d.optString("identifier", "").trim();
                if (item.id.isEmpty()) continue;
                item.title = cleanTitle(firstOf(d.opt("title")));
                if (item.title.isEmpty()) item.title = item.id;
                item.year = firstOf(d.opt("year"));
                item.description = snippet(firstOf(d.opt("description")), 240);
                item.mediatype = d.optString("mediatype", "");
                item.poster = posterUrl(item.id);
                out.add(item);
            }
        } catch (Exception e) {
            Log.w(TAG, "رد بحث الأرشيف غير مفهوم", e);
        }
        return out;
    }

    /** بعض الحقول ترجع مصفوفة أو نصاً — نوحّدها. */
    private static String firstOf(Object value) {
        if (value == null) return "";
        if (value instanceof JSONArray) {
            JSONArray arr = (JSONArray) value;
            return arr.length() > 0 ? String.valueOf(arr.opt(0)) : "";
        }
        String s = String.valueOf(value);
        return "null".equals(s) ? "" : s;
    }

    private static String cleanTitle(String raw) {
        if (raw == null) return "";
        String t = raw.replaceAll("\\s+", " ").trim();
        return t.length() > 160 ? t.substring(0, 160) : t;
    }

    private static String snippet(String raw, int max) {
        if (raw == null) return "";
        String t = raw.replaceAll("\\s+", " ").trim();
        if (t.length() > max) t = t.substring(0, max) + "…";
        return t;
    }

    public static String posterUrl(String identifier) {
        return IMG_ENDPOINT + enc(identifier == null ? "" : identifier.trim());
    }

    /**
     * يختار ملف فيديو قابلاً للتشغيل من رد metadata (مكشوف للاختبار).
     * الترتيب: h.264 MP4 ← MP4 ← MKV ← WEBM ← أول صيغة فيديو أخرى.
     */
    public static String pickPlayableFile(String metadataJson) {
        if (metadataJson == null || metadataJson.trim().isEmpty()) return "";
        try {
            JSONObject root = new JSONObject(metadataJson);
            String identifier = "";
            JSONObject meta = root.optJSONObject("metadata");
            if (meta != null) identifier = meta.optString("identifier", "");
            JSONArray files = root.optJSONArray("files");
            if (files == null) return "";
            String best = "";
            int bestScore = -1;
            long bestSize = -1L;
            for (int i = 0; i < files.length(); i++) {
                JSONObject f = files.optJSONObject(i);
                if (f == null) continue;
                String name = f.optString("name", "");
                if (name.isEmpty()) continue;
                String lower = name.toLowerCase(Locale.ROOT);
                if (!lower.endsWith(".mp4") && !lower.endsWith(".m4v")
                        && !lower.endsWith(".mkv") && !lower.endsWith(".webm")) continue;
                if (lower.contains("thumb")) continue;
                String format = f.optString("format", "").toLowerCase(Locale.ROOT);
                int score = scoreFor(lower, format);
                long size = parseSize(f.optString("size", "0"));
                if (score > bestScore || (score == bestScore && size > bestSize)) {
                    bestScore = score;
                    bestSize = size;
                    best = name;
                }
            }
            if (best.isEmpty()) return "";
            String fileId = identifier;
            if (fileId.isEmpty()) fileId = root.optString("identifier", "");
            if (fileId.isEmpty()) {
                // احتياط أخير: dir قد يكون "/0/items/<id>" أو "<id>"
                String dir = root.optString("dir", "");
                int idx = dir.lastIndexOf("items/");
                fileId = idx >= 0 ? dir.substring(idx + 6) : dir;
            }
            fileId = fileId.trim();
            if (fileId.isEmpty()) return "";
            return DOWNLOAD_ENDPOINT + enc(fileId) + "/" + encPath(best);
        } catch (Exception e) {
            return "";
        }
    }

    private static int scoreFor(String lowerName, String format) {
        boolean h264 = format.contains("h.264") || format.contains("h264") || format.contains("mpeg4");
        if (lowerName.endsWith(".mp4") || lowerName.endsWith(".m4v")) return h264 ? 3 : 2;
        if (lowerName.endsWith(".mkv")) return 1;
        if (lowerName.endsWith(".webm")) return 0;
        return -1;
    }

    private static long parseSize(String raw) {
        try {
            return Long.parseLong(raw.trim());
        } catch (Exception e) {
            return 0L;
        }
    }

    private static String enc(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    /** ترميز المسار مع إبقاء الشرطات — بعض أسماء الأرشيف تحتوي مسافات/عربية. */
    private static String encPath(String path) {
        String[] parts = path.split("/");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append('/');
            sb.append(enc(parts[i]).replace("+", "%20"));
        }
        return sb.toString();
    }

    // ==================== الشبكة ====================

    public interface SearchCallback {
        void onSuccess(List<Item> items);

        void onError(String error);
    }

    public interface ResolveCallback {
        void onSuccess(String streamUrl, String title);

        void onError(String error);
    }

    /** بحث في الأرشيف (خيط خلفي). */
    public static void search(Context ctx, final String query, final int page, final SearchCallback cb) {
        search(ctx, query, SORT_POPULAR, page, cb);
    }

    /** بحث مع ترتيب صريح. */
    public static void search(Context ctx, final String query, final String sort, final int page, final SearchCallback cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        EXECUTOR.execute(() -> {
            String body = null;
            try {
                body = fetch(buildSearchUrl(query, page, sort));
            } catch (Exception e) {
                Log.w(TAG, "بحث الأرشيف فشل", e);
            }
            final String payload = body;
            main.post(() -> {
                if (cb == null) return;
                if (payload == null) {
                    cb.onError(T.tr("تعذّر الوصول إلى أرشيف الإنترنت — تحقق من الشبكة", "Could not reach the Internet Archive — check your connection"));
                    return;
                }
                List<Item> items = parseSearch(payload);
                if (items.isEmpty()) {
                    cb.onError(T.tr("لا نتائج مطابقة", "No matching results"));
                } else {
                    cb.onSuccess(items);
                }
            });
        });
    }

    /** يحوّل معرّف عنصر إلى رابط بث مباشر (خيط خلفي). */
    public static void resolve(Context ctx, final String identifier, final ResolveCallback cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        EXECUTOR.execute(() -> {
            String url = "";
            String title = identifier;
            try {
                String metaJson = fetch(METADATA_ENDPOINT + enc(identifier));
                if (metaJson != null) {
                    url = pickPlayableFile(metaJson);
                    try {
                        JSONObject meta = new JSONObject(metaJson).optJSONObject("metadata");
                        if (meta != null) {
                            String t = meta.optString("title", "");
                            if (!t.trim().isEmpty()) title = t.trim();
                        }
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "حل ملف الأرشيف فشل", e);
            }
            final String stream = url;
            final String safeTitle = title;
            main.post(() -> {
                if (cb == null) return;
                if (stream.isEmpty()) {
                    cb.onError(T.tr("هذا العنصر بلا ملف فيديو قابل للتشغيل", "This item has no playable video file"));
                } else {
                    cb.onSuccess(stream, safeTitle);
                }
            });
        });
    }

    private static String fetch(String url) {
        HttpURLConnection conn = null;
        BufferedReader reader = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while ((n = reader.read(buf)) > 0) {
                sb.append(buf, 0, n);
                if (sb.length() > 4_000_000) break;
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            try {
                if (reader != null) reader.close();
            } catch (Exception ignored) {
            }
            if (conn != null) conn.disconnect();
        }
    }
}
