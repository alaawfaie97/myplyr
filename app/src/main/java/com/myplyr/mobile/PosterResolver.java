package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.widget.ImageView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * جالب بوسترات المسلسلات (v7.7) — يسأل TVmaze عن عنوان المسلسل ويرجّع رابط البوستر،
 * ويخزّن النتيجة (بما فيها الفشل) في SharedPreferences حتى لا نكرر الطلبات.
 * تحميل الصورة نفسها يتم عبر IptvImageLoader (ذاكرة LruCache) لتجنّب مكتبات خارجية.
 */
public class PosterResolver {

    private static final String PREFS = "myplyr_posters";
    private static final String TVMAZE = "https://api.tvmaze.com/singlesearch/shows?q=";

    private static PosterResolver instance;

    /** فشل البوستر يُعاد تحاولته بعد يومين (بدل تخزينه للأبد). */
    private static final long FAIL_TTL = 2L * 24L * 60L * 60L * 1000L;
    /** مهلة تهدئة بين طلبات TVmaze — حتى لا يُصب 42 طلبًا دفعة واحدة عند أول فتح. */
    private static final long STAGGER_MS = 700L;
    /** جدولة فتحات الطلبات: وقت آخر فتحة + قفل بسيط (المقارنة نسبية فلا نتيجة سالبة). */
    private static final Object schedLock = new Object();
    private static long lastSlotAt = 0L;
    /** بادئة مفاتيح وقت الفشل في SharedPreferences (منفصلة تمامًا عن مفاتيح البوسترات الناجحة). */
    private static final String FAIL_PREFIX = "fail:";

    private final SharedPreferences cache;
    /** قراءات خيط الواجهة + كتابات خيط الـexecutor ⇒ لازم خرائط آمنة للخيوط. */
    private final Map<String, String> mem = new ConcurrentHashMap<>();
    private final Map<String, Long> failAt = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newFixedThreadPool(1);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private PosterResolver(Context ctx) {
        cache = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized PosterResolver get(Context ctx) {
        if (instance == null) {
            instance = new PosterResolver(ctx);
        }
        return instance;
    }

    /** يرجع الرابط المخزّن فورًا إن وُجد، أو null إذا لم يُحلّ بعد. */
    public String getCachedUrl(String title) {
        String key = normalize(title);
        if (key.isEmpty()) return null;
        String v = mem.get(key);
        if (v == null) {
            v = cache.getString(key, null);
            if (v != null) mem.put(key, v);
        }
        return v;
    }

    /** وقت الفشل المخزّن على القرص (مفتاح منفصل ببادئة fail:) — نتجاهل أي قيمة قديمة باطلة. */
    private long storedFailAt(String key) {
        try {
            return cache.getLong(FAIL_PREFIX + key, 0L);
        } catch (Exception bad) {
            cache.edit().remove(FAIL_PREFIX + key).apply();
            return 0L;
        }
    }

    /** تنظيف مدخلات الفشل المنتهية حتى لا تكبر الخريطة بلا حدّ. */
    private void pruneFails(long now) {
        failAt.entrySet().removeIf(e -> (now - e.getValue()) >= FAIL_TTL);
    }

    public interface UrlCallback {
        void onResolved(String url);
    }

    /**
     * يبحث عن رابط البوستر لمسلسل ويعيد النتيجة عبر الـcallback على خيط الواجهة (لـCompose وغيره).
     */
    public void resolvePosterUrl(final String title, final UrlCallback callback) {
        if (callback == null) return;
        final String key = normalize(title);
        if (key.isEmpty()) {
            callback.onResolved("");
            return;
        }
        String cachedUrl = getCachedUrl(title);
        if (cachedUrl != null && !cachedUrl.isEmpty()) {
            callback.onResolved(cachedUrl);
            return;
        }
        Long t = failAt.get(key);
        if (t == null) t = storedFailAt(key);
        if (t != null && t > 0L && (System.currentTimeMillis() - t) < FAIL_TTL) {
            callback.onResolved("");
            return;
        }
        executor.execute(() -> {
            try {
                long wait;
                synchronized (schedLock) {
                    long now = System.currentTimeMillis();
                    long next = Math.max(now, lastSlotAt + STAGGER_MS);
                    lastSlotAt = next;
                    wait = next - now;
                }
                if (wait > 0) Thread.sleep(wait);
            } catch (InterruptedException ignored) {
            }
            final String url = fetchPosterUrl(title);
            if (url.isEmpty()) {
                long now = System.currentTimeMillis();
                failAt.put(key, now);
                if (failAt.size() > 64) pruneFails(now);
                cache.edit().putLong(FAIL_PREFIX + key, now).apply();
            } else {
                failAt.remove(key);
                mem.put(key, url);
                cache.edit().putString(key, url).remove(FAIL_PREFIX + key).apply();
            }
            mainHandler.post(() -> callback.onResolved(url));
        });
    }

    /**
     * يحمّل البوستر داخل ImageView. يضع placeholderResId فورًا، ثم يستبدلها عند وصول الصورة.
     * آمن مع RecyclerView (يتحقّق أن الصورة ما زالت لنفس العنصر قبل الإسناد).
     */
    public void loadInto(final ImageView imageView, final String title, final int placeholderResId) {
        if (imageView == null) return;
        final String key = normalize(title);
        imageView.setTag(R.id.tag_poster_key, key);

        if (key.isEmpty()) {
            if (placeholderResId != 0) imageView.setImageResource(placeholderResId);
            return;
        }

        String cachedUrl = getCachedUrl(title);
        if (cachedUrl != null && !cachedUrl.isEmpty()) {
            IptvImageLoader.getInstance().load(imageView, cachedUrl, placeholderResId);
            return;
        }
        // فشل سابق داخل مدة الصلاحية → لا إعادة محاولة (الكبح يعتمد على الوقت فقط، لا على الرابط)
        Long t = failAt.get(key);
        if (t == null) t = storedFailAt(key);
        if (t != null && t > 0L && (System.currentTimeMillis() - t) < FAIL_TTL) {
            if (placeholderResId != 0) imageView.setImageResource(placeholderResId);
            return;
        }

        if (placeholderResId != 0) imageView.setImageResource(placeholderResId);

        executor.execute(() -> {
            // كتم الطلبات: كل طلب يحجز فتحة بعد آخر فتحة — الحساب نسبي فـwait دائمًا ≥ 0
            try {
                long wait;
                synchronized (schedLock) {
                    long now = System.currentTimeMillis();
                    long next = Math.max(now, lastSlotAt + STAGGER_MS);
                    lastSlotAt = next;
                    wait = next - now;
                }
                if (wait > 0) Thread.sleep(wait);
            } catch (InterruptedException ignored) {
            }
            final String url = fetchPosterUrl(title);
            if (url.isEmpty()) {
                long now = System.currentTimeMillis();
                failAt.put(key, now);
                if (failAt.size() > 64) pruneFails(now);
                cache.edit().putLong(FAIL_PREFIX + key, now).apply();
            } else {
                failAt.remove(key);
                mem.put(key, url);
                cache.edit().putString(key, url).remove(FAIL_PREFIX + key).apply();
            }
            if (url.isEmpty()) return;
            mainHandler.post(() -> {
                Object tag = imageView.getTag(R.id.tag_poster_key);
                if (key.equals(tag)) {
                    IptvImageLoader.getInstance().load(imageView, url, placeholderResId);
                }
            });
        });
    }

    /** عنوان البحث: نشيل الزوائد مثل الموسم/الجودة/السنة قبل ما نسأل TVmaze. */
    static String normalize(String title) {
        if (title == null) return "";
        String t = title.trim().toLowerCase(java.util.Locale.ROOT);
        t = t.replaceAll("\\s+", " ");
        return t;
    }

    private String cleanQuery(String title) {
        if (title == null) return "";
        String q = title.trim();
        q = q.replaceAll("(?i)\\b(s\\d{1,2}\\s*e\\d{1,3}|season\\s*\\d+|الموسم\\s*\\S+|الحلقة\\s*\\d+|حلقة\\s*\\d+)\\b", " ");
        q = q.replaceAll("(?i)\\b(1080p|720p|480p|4k|2160p|web[-._]?dl|bluray|hdtv|x264|x265|hevc|aac|dts)\\b", " ");
        q = q.replaceAll("\\((\\d{4})\\)", " ");
        q = q.replaceAll("[\\[\\](){}]", " ");
        q = q.replaceAll("\\s+", " ").trim();
        return q.isEmpty() ? title.trim() : q;
    }

    private String fetchPosterUrl(String title) {
        HttpURLConnection conn = null;
        InputStream is = null;
        try {
            String urlStr = TVMAZE + URLEncoder.encode(cleanQuery(title), "UTF-8");
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "MyPlyr/7.7 (Android)");
            conn.setInstanceFollowRedirects(true);

            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return "";
            }

            is = conn.getInputStream();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int read;
            while ((read = is.read(buf)) != -1) {
                baos.write(buf, 0, read);
            }
            String body = baos.toString("UTF-8");
            JSONObject obj = new JSONObject(body);
            JSONObject image = obj.optJSONObject("image");
            if (image == null) return "";
            String medium = image.optString("medium", "");
            if (medium.isEmpty()) medium = image.optString("original", "");
            return medium;
        } catch (Exception ignored) {
            return "";
        } finally {
            try {
                if (is != null) is.close();
            } catch (Exception ignored) {
            }
            if (conn != null) conn.disconnect();
        }
    }
}
