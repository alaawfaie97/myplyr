package com.myplyr.mobile;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import com.myplyr.mobile.i18n.T;

/**
 * v7.14.4 — قياس سرعة الاتصال باشتراك IPTV.
 *
 * <p>يقيس لكل مضيف/مرآة: زمن أول بايت (TTFB) + معدل النقل الفعلي (Mbps) على نفس مسار الوسائط
 * الذي يشغّله المشغّل الآن — أي يقيس ما تجلبه اللوحة/CDN فعلاً لا سرعة الإنترنت العامة.
 * يدعم الملفات المباشرة (.mp4/.mkv) وقوائم HLS (.m3u8) بأخذ سيغمنت حقيقي.</p>
 */
public final class SubSpeedTest {

    public static final String UA = "Mozilla/5.0 (Linux; Android 14; SM-S928B) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36";

    private SubSpeedTest() {
    }

    /** نتيجة قياس مضيف واحد. */
    public static class Result {
        public String host;
        public long ttfbMs = -1;
        public double mbps = -1;
        public long bytes = 0;
        public long millis = 0;
        public String error;
        public String note;
    }

    /** يستخرج المضيف (host[:port]) من رابط أو خادم. */
    public static String hostOf(String urlOrHost) {
        if (urlOrHost == null) return null;
        String s = urlOrHost.trim();
        if (s.isEmpty()) return null;
        if (s.startsWith("http://")) s = s.substring(7);
        else if (s.startsWith("https://")) s = s.substring(8);
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        if (s.isEmpty()) return null;
        if (s.endsWith(":80")) s = s.substring(0, s.length() - 3);
        return s;
    }

    /** قائمة المضيفين المُرَشّحين للقياس: مضيف التشغيل الحالي ثم خادم الاشتراك ومراياه. */
    public static List<String> candidateHosts(Context ctx, String currentUrl, int max) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        String cur = hostOf(currentUrl);
        if (cur != null) out.add(cur);
        try {
            IptvStore store = new IptvStore(ctx);
            long id = IptvStore.currentSubId();
            org.json.JSONObject sub = id > 0 ? store.get(id) : null;
            if (sub != null) {
                String srv = hostOf(sub.optString("server", ""));
                if (srv != null) out.add(srv);
                for (String m : IptvStore.getMirrors(sub)) {
                    String mh = hostOf(m);
                    if (mh != null) out.add(mh);
                }
            }
        } catch (Exception ignored) {
        }
        List<String> list = new ArrayList<>(out);
        return list.size() > max ? new ArrayList<>(list.subList(0, max)) : list;
    }

    /** يحوّل مضيفاً + مساراً إلى رابط كامل. */
    private static String buildUrl(String host, String pathAndQuery, String scheme) {
        String sch = (scheme == null || scheme.isEmpty()) ? "http" : scheme;
        String p = pathAndQuery;
        if (p == null || p.isEmpty()) p = "/";
        if (!p.startsWith("/")) p = "/" + p;
        return sch + "://" + host + p;
    }

    /**
     * يقيس مضيفاً واحداً.
     *
     * @param host          مضيف (host[:port])
     * @param pathAndQuery  مسار الوسائط كما في رابط التشغيل (مثال: /series/user/pass/123.mkv)
     * @param scheme        http أو https
     * @param maxSeconds    أقصى مدة قياس
     * @param maxBytes      أقصى بايتات تُنزَّل
     */
    public static Result measure(String host, String pathAndQuery, String scheme,
                                 int maxSeconds, long maxBytes) {
        Result r = new Result();
        r.host = host;
        HttpURLConnection c = null;
        InputStream in = null;
        try {
            String url = buildUrl(host, pathAndQuery, scheme);
            long t0 = System.currentTimeMillis();
            c = open(url, host, scheme);
            int code = c.getResponseCode();
            r.ttfbMs = System.currentTimeMillis() - t0;
            if (code >= 400) {
                r.error = "HTTP " + code;
                return r;
            }
            in = c.getInputStream();

            // HLS: القائمة نفسها صغيرة ⇒ نأخذ سيغمنت حقيقي من آخر سطر
            if (pathAndQuery != null && pathAndQuery.toLowerCase().contains(".m3u8")) {
                String playlist = readText(in, 512 * 1024, 10000);
                close(in);
                close(c);
                in = null;
                c = null;
                String seg = pickSegment(playlist, url);
                if (seg == null) {
                    r.error = T.tr("قائمة HLS بلا سيغمنت", "HLS playlist has no segments");
                    return r;
                }
                c = open(seg, host, scheme);
                long t1 = System.currentTimeMillis();
                int code2 = c.getResponseCode();
                r.ttfbMs = System.currentTimeMillis() - t1;
                if (code2 >= 400) {
                    r.error = "HTTP " + code2 + T.tr(" (سيغمنت)", " (segment)");
                    return r;
                }
                in = c.getInputStream();
            }

            byte[] buf = new byte[64 * 1024];
            long start = System.currentTimeMillis();
            long total = 0;
            while (true) {
                int n = in.read(buf);
                if (n < 0) break;
                total += n;
                long el = System.currentTimeMillis() - start;
                if (el >= maxSeconds * 1000L || total >= maxBytes) break;
            }
            r.millis = Math.max(150, System.currentTimeMillis() - start);
            r.bytes = total;
            r.mbps = total * 8.0 / (r.millis / 1000.0) / 1000000.0;
            if (total < 500L * 1024) {
                r.note = T.tr("عيّنة صغيرة — الرقم تقديري", "Small sample — the number is an estimate");
            }
        } catch (Exception e) {
            r.error = e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
        } finally {
            close(in);
            close(c);
        }
        return r;
    }

    private static HttpURLConnection open(String url, String host, String scheme) throws Exception {
        String sch = (scheme == null || scheme.isEmpty()) ? "http" : scheme;
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "*/*");
        c.setRequestProperty("Referer", sch + "://" + host + "/");
        return c;
    }

    /** آخر سطر غير تعليق في قائمة HLS = أحدث سيغمنت. */
    private static String pickSegment(String playlist, String playlistUrl) {
        if (playlist == null) return null;
        String last = null;
        for (String line : playlist.split("\\r?\\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            last = t;
        }
        if (last == null) return null;
        try {
            return new URL(new URL(playlistUrl), last).toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static String readText(InputStream in, int maxBytes, int maxMs) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        long start = System.currentTimeMillis();
        while (bos.size() < maxBytes && System.currentTimeMillis() - start < maxMs) {
            int n = in.read(buf);
            if (n < 0) break;
            bos.write(buf, 0, n);
        }
        return bos.toString("UTF-8");
    }

    private static void close(InputStream in) {
        if (in != null) try {
            in.close();
        } catch (Exception ignored) {
        }
    }

    private static void close(HttpURLConnection c) {
        if (c != null) try {
            c.disconnect();
        } catch (Exception ignored) {
        }
    }

    /** أعلى جودة يمكن تشغيلها بسلاسة عند سرعة معيّنة. */
    public static String suggestFor(double mbps) {
        if (mbps >= 40) return T.tr("4K مريح", "4K smooth");
        if (mbps >= 22) return T.tr("4K على الحد", "4K borderline");
        if (mbps >= 11) return T.tr("1080p مريح", "1080p smooth");
        if (mbps >= 6) return T.tr("720p مريح", "720p smooth");
        if (mbps >= 2.5) return "480p";
        return T.tr("SD فقط", "SD only");
    }
}
