package com.myplyr.mobile;

import android.os.Handler;
import android.os.Looper;
import android.util.JsonReader;
import android.util.JsonToken;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PushbackReader;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.myplyr.mobile.i18n.T;

/**
 * ⚠️ ملاحظة صيانة (2026-11-06): أُعيد بناء أجزاء من هذا الملف من البايتكود المترجَم بعد
 * حادثة اقتطاع أثناء الجولة الثانية؛ لذلك قد تختلف بعض التعليقات/التنسيق عن الأصل.
 * المنطق مطابق للنسخة المترجمة، وأُضيفت تعليقات توضيحية موجزة للدوال العامة/الرئيسية.
 */
public class IptvApiClient {

    private static final int TIMEOUT_MS = 15000;
    private static final int FAILOVER_TIMEOUT_MS = 8000;
    /** v7.16.0: مهلة مسح الكتالوج الكامل لبناء «نزل مؤخراً» (الكتالوج يمكن أن يكون 70MB). */
    private static final int SCAN_TIMEOUT_MS = 180000;

    /**
     * v7.12.10 — سقف حجم رد الـAPI.
     *
     * صفحة واحدة (400 عنصراً) ≈600KB وأكبر رد مشروع (حلقات مسلسل) أقل من
     * 2MB، فـ24MB سقف واسع جداً. لكن لو تجاهلت لوحة &limit/&start وأرسلت
     * الكتالوج كاملاً (~100MB لمزوّد علاء الجديد، 63,705 مسلسلاً) فالقراءة
     * القديمة (readLine) تخصّص السطر كاملاً وتطلب 175MB ⇒ OutOfMemoryError
     * يقتل العملية. الآن نرفض بخطأ واضح بدل الانفجار.
     */
    private static final int MAX_RESPONSE_CHARS = 24 * 1024 * 1024;
    /**
     * v7.9: سقف زمني إجمالي لسباق الـfailover. قبل v7.9 كان يجرّب ~42 مرشّحاً × 8ث
     * = حتى 6 دقايق صمت قبل أي رسالة خطأ (سلوك «لازم أطلع وأدخل»).
     * الآن 12 ثانية إجمالاً: نبدأ بالسيرفر المُتعلَّم، ثم نختبر عدداً محدوداً من الميرورات بالتوازي.
     */
    private static final long FAILOVER_BUDGET_MS = 12000L;

    /**
     * v7.12.13: ميزانية قراءة الكتالوج الكامل.
     *
     * لوحة المزوّد تتجاهل &limit/&start وترسل الكتالوج كاملاً (96MB للمسلسلات،
     * قيس فعلياً)، فطلب القراءة الكاملة (limit=0: بناء الفهرس أو «حضّر القوائم»)
     * يستغرق دقائق على شبكة عادية. بميزانية السباق القصيرة (12 ث) كان السباق
     * يُعلن «كل السيرفرات محجوبة» ويُهمل النتيجة الناجحة ⇒ الفهرس لا يُبنى أبداً
     * (شوهد فعلياً: IptvSearchIndex finish collected=0). فنجعل الميزانية تتبع
     * حجم الطلب: نافذة صغيرة للتصفّح، وميزانية واسعة للقراءة الكاملة.
     */
    /**
     * v7.18.4: رُفعت من 10 إلى 25 دقيقة. كتالوج الأفلام عند هذا المزوّد ≈72MB،
     * وعلى بيانات الجوال قد يتجاوز 10 دقائق فينتهي السباق بالفشل ويبقى القسم
     * «غير محضّرة» رغم أن النقل كان يعمل.
     */
    private static final long STREAM_BUDGET_MS = 25L * 60L * 1000L;

    /** ميزانية السباق حسب نوع الطلب: نافذة صغيرة أو كتالوج كامل. */
    private static long budgetFor(int limit) {
        return limit > 0 ? FAILOVER_BUDGET_MS : STREAM_BUDGET_MS;
    }
    /** أقصى عدد مرشّحين يُجرَّبون في سباق واحد. */
    private static final int MAX_RACE_CANDIDATES = 6;
    public static final String USER_AGENT = LiveStreamHelper.IPTV_USER_AGENT;

    /**
     * ذاكرةCandidate: نسيّر بصمت عن مضيف رُدّ عليه 403/000 (محجوب على شبكة SAIP) لبقية الجلسة.
     * تُمسح عند تغيّر الشبكة (يستدعيها IptvBrowseActivity عبر NoteNetworkChange).
     */
    private static final java.util.Map<String, Long> BLOCKED_HOSTS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long BLOCKED_TTL_MS = 45L * 60L * 1000L;

    /** يُبلّغ عن نتيجة السيرفر لبقية التطبيق: صحيح=نجح، false=محجوب/أمرفض، null=فشل مفتوح (الوقت صفر). */
    public interface HostHealthListener {
        void onHostResult(String host, Boolean blocked, long elapsedMs);
    }

    private static volatile HostHealthListener hostHealthListener;

    /** يسجّل مستمعاً لحالة المضيفين (يُستخدم في شاشة التشخيص). */
    public static void setHostHealthListener(HostHealthListener l) {
        hostHealthListener = l;
    }

    /** يُنسى كل ما تعلّمناه عن المضيفين (يُستدعى عند تغيّر الشبكة أو تبديل VPN). */
    /** يمسح ذاكرة المضيفين المحجوبين (يُستدعى عند تغيّر الشبكة/VPN). */
    public static void resetBlockedHosts() {
        BLOCKED_HOSTS.clear();
    }

    private static boolean isHostBlocked(String hostKey) {
        if (hostKey == null || hostKey.isEmpty()) return false;
        Long ts = BLOCKED_HOSTS.get(hostKey);
        if (ts == null) return false;
        if (System.currentTimeMillis() - ts > BLOCKED_TTL_MS) {
            BLOCKED_HOSTS.remove(hostKey);
            return false;
        }
        return true;
    }

    private static void noteBlocked(String hostKey) {
        if (hostKey != null && !hostKey.isEmpty()) {
            BLOCKED_HOSTS.put(hostKey, System.currentTimeMillis());
        }
    }

    private static void reportHost(String host, Boolean blocked, long elapsed) {
        HostHealthListener l = hostHealthListener;
        if (l != null && host != null) {
            try {
                l.onHostResult(host, blocked, elapsed);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * v7.18.1 — خيط مشترك محدود بدل pool جديد لكل كائن.
     * كان كل `new IptvApiClient()` (31 نقطة إنشاء) ينشئ cached thread pool خاصاً بلا shutdown،
     * فتراكمت الخيوط وتزامنت عمليات تحليل JSON كبيرة ⇒ OutOfMemoryError.
     */
    private static final ExecutorService COORDINATOR_EXECUTOR =
            Executors.newCachedThreadPool(new java.util.concurrent.ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "myplyr-iptv-coord");
                    t.setDaemon(true);
                    return t;
                }
            });

    private static final ExecutorService SHARED_EXECUTOR =
            Executors.newFixedThreadPool(8, new java.util.concurrent.ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "myplyr-iptv-api");
                    t.setDaemon(true);
                    return t;
                }
            });

    /**
     * الحد الأقصى لحجم جسم JSON بالحروف.
     * v7.18.4: رُفع من 24M إلى 256M حرفاً — كان سقف 24M يقطع كتالوج الأفلام
     * (≈72MB ردّاً) فيُحفظ فهرس ناقص أو لا يُحفظ إطلاقاً («الأفلام: غير محضّرة»).
     * الحماية الفعلية من الردود غير-JSON تأتي من فحص أول حرف في openJsonReader،
     * والقراءة متدفّقة فلا تُحمَّل الأجسام الكبيرة في الذاكرة دفعة واحدة.
     */
    private static final long MAX_JSON_BODY_CHARS = 0x10000000L;

    private final ExecutorService executor = SHARED_EXECUTOR;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface Callback<T> {
        void onSuccess(T result);
        void onError(String error);
    }

    public interface OnServerChangeListener {
        void onServerChanged(String newWorkingServer);
    }

    public static final String ERROR_AUTH_OR_EXPIRED = "بيانات الاشتراك غير صحيحة أو منتهية الصلاحية";

    public static boolean isAuthOrExpiredError(String error) {
        return error != null && (error.contains("بيانات الاشتراك غير صحيحة") || error.contains("منتهية الصلاحية"));
    }

    public static class AuthResult {
        public final String server;
        public final JSONObject response;
        public final String status;
        public final long expDateEpochSec;
        public final int activeCons;
        public final int maxConnections;

        public AuthResult(String server, JSONObject response) {
            this(server, response,
                    response != null ? extractUserInfoStatus(response.optJSONObject("user_info")) : "",
                    response != null ? parseExpDateEpochSec(response.optJSONObject("user_info")) : 0L,
                    response != null ? parseIntSafe(response.optJSONObject("user_info"), "active_cons", 0) : 0,
                    response != null ? parseIntSafe(response.optJSONObject("user_info"), "max_connections", 0) : 0);
        }

        public AuthResult(String server, JSONObject response, String status, long expDateEpochSec) {
            this(server, response, status, expDateEpochSec,
                    response != null ? parseIntSafe(response.optJSONObject("user_info"), "active_cons", 0) : 0,
                    response != null ? parseIntSafe(response.optJSONObject("user_info"), "max_connections", 0) : 0);
        }

        public AuthResult(String server, JSONObject response, String status, long expDateEpochSec,
                          int activeCons, int maxConnections) {
            this.server = server;
            this.response = response;
            this.status = status != null ? status : "";
            this.expDateEpochSec = expDateEpochSec;
            this.activeCons = Math.max(0, activeCons);
            this.maxConnections = Math.max(0, maxConnections);
        }
    }

    static int parseIntSafe(JSONObject obj, String key, int fallback) {
        if (obj == null || key == null) return fallback;
        Object raw = obj.opt(key);
        if (raw == null || raw == JSONObject.NULL) return fallback;
        if (raw instanceof Number) return ((Number) raw).intValue();
        try {
            String s = String.valueOf(raw).trim();
            if (s.isEmpty() || "null".equalsIgnoreCase(s)) return fallback;
            return (int) Math.round(Double.parseDouble(s));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static final Map<String, String> DOH_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    /** مفتاح المضيف الموحّد (host:port) المستخدم في التخزين والفحص. */
    public static String getHostKey(String urlOrHost) {
        if (urlOrHost == null) return "";
        String s = urlOrHost.trim().toLowerCase();
        if (s.startsWith("http://")) s = s.substring(7);
        if (s.startsWith("https://")) s = s.substring(8);
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        if (s.endsWith(":80")) s = s.substring(0, s.length() - 3);
        return s;
    }

    /** يحاول تجاوز حجب DNS عبر DoH ويعيد المضيف/الـIP البديل أو null. */
    public static String resolveHostViaDoh(String host) {
        if (host == null || host.trim().isEmpty()) return null;
        String cleanHost = host.trim();
        if (cleanHost.startsWith("http://")) cleanHost = cleanHost.substring(7);
        if (cleanHost.startsWith("https://")) cleanHost = cleanHost.substring(8);
        int slash = cleanHost.indexOf('/');
        if (slash >= 0) cleanHost = cleanHost.substring(0, slash);
        int colon = cleanHost.indexOf(':');
        if (colon >= 0) cleanHost = cleanHost.substring(0, colon);
        cleanHost = cleanHost.trim().toLowerCase();

        if (cleanHost.isEmpty()) return null;

        // If host is already an IPv4 address, return it
        if (cleanHost.matches("^\\d{1,3}(\\.\\d{1,3}){3}$")) {
            return cleanHost;
        }

        if (DOH_CACHE.containsKey(cleanHost)) {
            return DOH_CACHE.get(cleanHost);
        }

        HttpURLConnection conn = null;
        BufferedReader reader = null;
        try {
            URL url = new URL("https://cloudflare-dns.com/dns-query?name=" + URLEncoder.encode(cleanHost, "UTF-8") + "&type=A");
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(3000);
            conn.setReadTimeout(3000);
            conn.setRequestProperty("Accept", "application/dns-json");
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setInstanceFollowRedirects(true);
            conn.connect();

            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_OK) {
                reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line);
                }
                JSONObject obj = new JSONObject(sb.toString());
                JSONArray answers = obj.optJSONArray("Answer");
                if (answers != null) {
                    for (int i = 0; i < answers.length(); i++) {
                        JSONObject ans = answers.optJSONObject(i);
                        if (ans != null && ans.optInt("type") == 1) {
                            String ip = ans.optString("data", "").trim();
                            if (!ip.isEmpty() && ip.matches("^\\d{1,3}(\\.\\d{1,3}){3}$")) {
                                DOH_CACHE.put(cleanHost, ip);
                                return ip;
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            try {
                if (reader != null) reader.close();
            } catch (Exception ignored) {
            }
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    /** يبني قائمة مرشّحي الاتصال: السيرفر ثم المرايا ثم بدائل DoH. */
    public static List<String> buildCandidates(String server, List<String> mirrors) {
        return buildCandidates(server, mirrors, true);
    }

    /** يبني قائمة مرشّحي الاتصال مع خيار تضمين آخر سيرفر ناجح محفوظ. */
    public static List<String> buildCandidates(String server, List<String> mirrors, boolean includeLastGood) {
        List<String> result = new ArrayList<>();
        java.util.Set<String> seenEndpoints = new java.util.LinkedHashSet<>();
        java.util.Set<String> seenDohHosts = new java.util.LinkedHashSet<>();
        mirrors = IptvStore.resolveSubscriptionMirrors(server, mirrors);

        List<String> rawList = new ArrayList<>();
        if (server != null && !server.trim().isEmpty()) {
            rawList.add(server.trim());
        }
        for (String m : mirrors) {
            if (m != null && !m.trim().isEmpty()) {
                rawList.add(m.trim());
            }
        }

        // 0. v7.9: نبدأ بالسيرفر الذي نجح آخر مرة (الخيار الأول دائماً)
        if (includeLastGood) {
            String lastGood = IptvStore.getLastGoodServer();
            if (lastGood != null && !lastGood.trim().isEmpty()) {
                String key = getHostKey(lastGood);
                String norm = IptvStore.normalizeServerUrl(lastGood);
                String epKey = norm.toLowerCase(Locale.ROOT);
                if (!key.isEmpty() && !seenEndpoints.contains(epKey) && !isHostBlocked(key)) {
                    seenEndpoints.add(epKey);
                    seenDohHosts.add(key);
                    result.add(norm);
                }
            }
        }

        // 1. Add domain forms (preserve http and https variants cleanly via endpoint key)
        for (String raw : rawList) {
            String key = getHostKey(raw);
            String norm = IptvStore.normalizeServerUrl(raw);
            String epKey = norm.toLowerCase(Locale.ROOT);
            if (!key.isEmpty() && !seenEndpoints.contains(epKey) && !isHostBlocked(key)) {
                seenEndpoints.add(epKey);
                seenDohHosts.add(key);
                result.add(norm);
            }
        }

        // 2. Add IP forms via DoH (extra no-VPN attempt for non-Cloudflare / non-vhost hosts)
        for (String raw : rawList) {
            if (result.size() >= MAX_RACE_CANDIDATES * 2) break;
            try {
                String clean = raw.trim();
                if (clean.startsWith("http://")) clean = clean.substring(7);
                if (clean.startsWith("https://")) clean = clean.substring(8);
                int slash = clean.indexOf('/');
                if (slash >= 0) clean = clean.substring(0, slash);
                String port = "";
                int colon = clean.indexOf(':');
                String domain = clean;
                if (colon >= 0) {
                    domain = clean.substring(0, colon);
                    port = clean.substring(colon + 1);
                }
                String lowerDomain = domain.toLowerCase(Locale.ROOT);
                if (lowerDomain.startsWith("cf.") || IptvStore.isWorld8kMirrorHost(lowerDomain)) {
                    // Cloudflare & vhost origin IPs reject direct IP requests (403/502) without Host SNI/header.
                    continue;
                }
                String ip = resolveHostViaDoh(domain);
                if (ip != null && !ip.isEmpty()) {
                    String ipCandidate = "http://" + ip + (port.isEmpty() || "80".equals(port) ? "" : ":" + port);
                    String ipKey = getHostKey(ipCandidate);
                    String epKey = IptvStore.normalizeServerUrl(ipCandidate).toLowerCase(Locale.ROOT);
                    if (!ipKey.isEmpty() && !seenEndpoints.contains(epKey) && !seenDohHosts.contains(ip) && !isHostBlocked(ip)) {
                        seenEndpoints.add(epKey);
                        seenDohHosts.add(ip);
                        result.add(IptvStore.normalizeServerUrl(ipCandidate));
                    }
                }
            } catch (Exception ignored) {
            }
        }

        return result;
    }

    private interface QueryBuilder {
        String buildUrl(String serverBase) throws Exception;

        /** v7.9: نسخة تدعم تمرير الصفحات (&limit/&start) لتفادي الطلبات العملاقة. */
        default String buildUrl(String serverBase, int limit, int start) throws Exception {
            return buildUrl(serverBase);
        }
    }

    private interface ResponseParser<T> {
        T parse(String workingServer, String responseBody) throws Exception;
    }

    /**
     * v7.12.12: منفّذ الجلب في السباق — يسمح باستعمال مسارين: تجميع النص
     * (للردود الصغيرة) أو قراءة متدفّقة (لكتالوج بحجم 96MB).
     */
    private interface Fetcher<T> {
        T fetch(String candidate, String urlStr, int timeoutMs) throws Exception;
    }

    /**
     * v7.12.12: مُحلّل متدفّق — يستلم الرابط ويفتح الاتصال بنفسه ليقرأ من الدفق
     * ويُغلق مبكراً بلا تجميع الرد كاملاً في الذاكرة.
     */
    private interface StreamParser<T> {
        T parse(String workingServer, String urlStr, int timeoutMs) throws Exception;
    }

    private <T> void executeWithFailover(
            String server,
            List<String> mirrors,
            QueryBuilder queryBuilder,
            ResponseParser<T> parser,
            OnServerChangeListener serverListener,
            Callback<T> callback,
            String defaultErrorMessage
    ) {
        executeWithFailover(server, mirrors, queryBuilder, parser, serverListener, callback, defaultErrorMessage, 0, 0);
    }

    private <T> void executeWithFailover(
            String server,
            List<String> mirrors,
            QueryBuilder queryBuilder,
            ResponseParser<T> parser,
            OnServerChangeListener serverListener,
            Callback<T> callback,
            String defaultErrorMessage,
            int limit,
            int start
    ) {
        raceCandidates(server, mirrors, queryBuilder, limit, start, serverListener, callback, defaultErrorMessage,
                (cand, urlStr, timeout) -> parser.parse(cand, httpGet(urlStr, timeout)));
    }

    /** v7.16.0: نفس السباق المتدفّق مع مهلة صريحة (للمسح الكامل للكتالوج). */
    private <T> void executeWithFailoverStreamLong(
            String server,
            List<String> mirrors,
            QueryBuilder queryBuilder,
            StreamParser<T> parser,
            OnServerChangeListener serverListener,
            Callback<T> callback,
            String defaultErrorMessage,
            int timeoutMs
    ) {
        raceCandidates(server, mirrors, queryBuilder, 0, 0, serverListener, callback, defaultErrorMessage,
                (cand, urlStr, timeout) -> parser.parse(cand, urlStr, timeout), timeoutMs);
    }

    /** v7.12.12: نفس السباق لكن بجلب متدفّق (يُستعمل لكتالوج العناصر). */
    private <T> void executeWithFailoverStream(
            String server,
            List<String> mirrors,
            QueryBuilder queryBuilder,
            StreamParser<T> parser,
            OnServerChangeListener serverListener,
            Callback<T> callback,
            String defaultErrorMessage,
            int limit,
            int start
    ) {
        raceCandidates(server, mirrors, queryBuilder, limit, start, serverListener, callback, defaultErrorMessage,
                (cand, urlStr, timeout) -> parser.parse(cand, urlStr, timeout));
    }

    /**
     * v7.9: سباق متوازٍ بميزانية زمنية.
     *
     * كان v7.8.x يجرّب المرشّحين بالتسلسل (حتى 42 مرشّحاً × 8ث = ~6 دقايق صمت).
     * الآن: (1) نرتّب المرشّحين (المُتعلَّم أولاً، والباقي بالترتيب)، (2) نطلق حتى
     * MAX_RACE_CANDIDATES بالتوازي، (3) أول نتيجة صالحة تفوز، (4) بعد كل الفشل ننتظر
     * موارد المرشّحات المتبقية حتى الميزانية (12 ث) ثم نُبلّغ الخطأ — لا انتظار مُتلسل.
     */
    private <T> void raceCandidates(
            String server,
            List<String> mirrors,
            QueryBuilder queryBuilder,
            int limit,
            int start,
            OnServerChangeListener serverListener,
            Callback<T> callback,
            String defaultErrorMessage,
            Fetcher<T> fetcher
    ) {
        raceCandidates(server, mirrors, queryBuilder, limit, start, serverListener, callback,
                defaultErrorMessage, fetcher, 0);
    }

    /** [overrideTimeoutMs] > 0 يفرض مهلة الطلب (المسح الكامل يحتاج أكثر من 8/15 ثانية). */
    private <T> void raceCandidates(
            String server,
            List<String> mirrors,
            QueryBuilder queryBuilder,
            int limit,
            int start,
            OnServerChangeListener serverListener,
            Callback<T> callback,
            String defaultErrorMessage,
            Fetcher<T> fetcher,
            int overrideTimeoutMs
    ) {
        COORDINATOR_EXECUTOR.execute(() -> {
            List<String> candidates = buildCandidates(server, mirrors);
            if (candidates.isEmpty() && server != null && !server.trim().isEmpty()) {
                candidates.add(IptvStore.normalizeServerUrl(server));
            }
            if (candidates.isEmpty()) {
                mainHandler.post(() -> callback.onError(defaultErrorMessage));
                return;
            }

            final java.util.concurrent.atomic.AtomicBoolean done =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            final java.util.concurrent.atomic.AtomicInteger launched =
                    new java.util.concurrent.atomic.AtomicInteger(0);
            // v7.15.1: عدّاد المنتهين — بدونه كان الحلقة تنتظر «الميزانية» كاملة حتى لو
            // كل المرشّحين فشلوا فوراً (سيرفر ميت = 12ث للصفحات و10 دقايق للأقسام).
            final java.util.concurrent.atomic.AtomicInteger finished =
                    new java.util.concurrent.atomic.AtomicInteger(0);
            final long deadline = System.currentTimeMillis() + budgetFor(limit);

            // عدد المرشّحين في الجولة الواحدة: لو في 1 أو كان طلباً للكتالوج كاملاً نحدّ من استنزاف الشبكة
            int waveSize = (candidates.size() == 1 || limit <= 0)
                    ? Math.min(2, candidates.size())
                    : Math.min(MAX_RACE_CANDIDATES, candidates.size());

            for (int i = 0; i < waveSize; i++) {
                final String cand = candidates.get(i);
                launched.incrementAndGet();
                try {
                    executor.execute(() -> {
                        if (done.get()) return;
                        long startedAt = System.currentTimeMillis();
                        try {
                            String urlStr = queryBuilder.buildUrl(cand, limit, start);
                            // v7.18.5: عند جلب الكتالوج كاملاً (limit <= 0) المهلة لا تكون 8 ثوانٍ!
                            // الكتالوج قد يصل 96MB ويحتاج وقتاً لتجهيزه ونقله.
                            int defaultTimeout = (limit <= 0)
                                    ? SCAN_TIMEOUT_MS
                                    : ((candidates.size() > 1) ? FAILOVER_TIMEOUT_MS : TIMEOUT_MS);
                            int timeout = overrideTimeoutMs > 0
                                    ? overrideTimeoutMs
                                    : defaultTimeout;
                            T result = fetcher.fetch(cand, urlStr, timeout);
                            if (result != null && done.compareAndSet(false, true)) {
                                long took = System.currentTimeMillis() - startedAt;
                                reportHost(cand, Boolean.FALSE, took);
                                IptvStore.setLastGoodServer(cand);
                                if (serverListener != null
                                        && !cand.equalsIgnoreCase(IptvStore.normalizeServerUrl(server))) {
                                    mainHandler.post(() -> serverListener.onServerChanged(cand));
                                }
                                mainHandler.post(() -> callback.onSuccess(result));
                            }
                        } catch (HttpHostBlockedException be) {
                            noteBlocked(getHostKey(cand));
                            reportHost(cand, Boolean.TRUE, System.currentTimeMillis() - startedAt);
                        } catch (Exception e) {
                            // فشل مفتوح (وقت صفر / ديسلكونكت): ما نُعلّمه كمحجوب
                            reportHost(cand, null, System.currentTimeMillis() - startedAt);
                        } finally {
                            finished.incrementAndGet();
                        }
                    });
                } catch (Exception ignored) {
                    finished.incrementAndGet();  // لم تُطلق ⇒ لا تنتظرها
                }
            }

            // ننتظر بقية المرشّحات ضمن الميزانية فقط؛ أول نجاح يوقف كل شي (done).
            // v7.15.1: نتوقف فوراً أيضاً لمّا تنتهي كل المحاولات بلا نجاح ⇒ خطأ سريع
            // بدل دوّامة تحميل طويلة (كانت تصل 10 دقايق على استدعاءات بلا حد).
            while (!done.get() && System.currentTimeMillis() < deadline
                    && finished.get() < launched.get()) {
                sleepQuietly(120L);
            }

            if (done.compareAndSet(false, true)) {
                final String finalErrorMsg = (candidates.size() > 1)
                        ? com.myplyr.mobile.i18n.T.tr("كل السيرفرات محجوبة أو غير متاحة على هذه الشبكة (حُرّك كل المضيفات خلال ثوانٍ). الحل: بدّل لشبكة الجوال أو فعّل VPN مجاني (WARP) — وستكمل التحميل تلقائياً بعد تفعيله.", "All servers are blocked or unreachable on this network (every host was tried within seconds). Fix: switch to mobile data or turn on a free VPN (WARP) — the download resumes automatically once it's on.")
                        : defaultErrorMessage;
                mainHandler.post(() -> callback.onError(finalErrorMsg));
            }
        });
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    /** استثناء داخلي: المضيف رُدّ عليه رفض صريح (403/451) = محجوب على هذه الشبكة. */
    private static class HttpHostBlockedException extends Exception {
        HttpHostBlockedException(String message) {
            super(message);
        }
    }

    /** يستخرج نص حالة المستخدم بأمان من {@code user_info}. */
    public static String extractUserInfoStatus(JSONObject userInfo) {
        if (userInfo == null || userInfo.isNull("status")) return "";
        String s = userInfo.optString("status", "");
        return s != null ? s.trim() : "";
    }

    /** يحلّل {@code exp_date} بالثواني (Unix epoch) أو يعيد {@code 0L} إذا كان غير محدّد/غير صالح. */
    public static long parseExpDateEpochSec(JSONObject userInfo) {
        if (userInfo == null || userInfo.isNull("exp_date")) return 0L;
        Object raw = userInfo.opt("exp_date");
        if (raw == null || raw == JSONObject.NULL) return 0L;
        if (raw instanceof Number) {
            long val = ((Number) raw).longValue();
            return val > 0L ? val : 0L;
        }
        String str = String.valueOf(raw).trim();
        if (str.isEmpty() || "null".equalsIgnoreCase(str)) return 0L;
        try {
            long val = Long.parseLong(str);
            return val > 0L ? val : 0L;
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    /**
     * يتحقق من انتهاء/تعطيل حساب Xtream من كائن {@code user_info}.
     * يعيد {@code true} إذا كان {@code auth == 0} أو الحالة {@code Expired}/{@code Disabled}/{@code Banned}
     * (بغض النظر عن حالة الأحرف) أو كان {@code exp_date > 0} و{@code exp_date * 1000 < nowMs}.
     */
    public static boolean isUserInfoExpired(JSONObject userInfo, long nowMs) {
        if (userInfo == null) return false;
        Object authObj = userInfo.opt("auth");
        if (authObj instanceof Boolean && !((Boolean) authObj)) {
            return true;
        }
        int auth = userInfo.optInt("auth", -1);
        if (auth == 0) {
            return true;
        }
        String status = extractUserInfoStatus(userInfo);
        if ("Expired".equalsIgnoreCase(status)
                || "Disabled".equalsIgnoreCase(status)
                || "Banned".equalsIgnoreCase(status)) {
            return true;
        }
        long expSec = parseExpDateEpochSec(userInfo);
        return expSec > 0L && expSec <= (Long.MAX_VALUE / 1000L) && (expSec * 1000L) < nowMs;
    }

    /** يتحقق من صحة بيانات اشتراك Xtream ويعيد حالة الحساب والانتهاء. */
    public void authenticateXtream(String server, List<String> mirrors, String username, String password, Callback<AuthResult> callback) {
        executor.execute(() -> {
            List<String> candidates = buildCandidates(server, mirrors, false);
            if (candidates.isEmpty() && server != null && !server.trim().isEmpty()) {
                candidates.add(IptvStore.normalizeServerUrl(server));
            }

            String lastAuthError = null;
            Exception lastException = null;

            for (String cand : candidates) {
                try {
                    String u = URLEncoder.encode(username, "UTF-8");
                    String p = URLEncoder.encode(password, "UTF-8");
                    String urlStr = cand + "/player_api.php?username=" + u + "&password=" + p;

                    int timeout = candidates.size() > 1 ? FAILOVER_TIMEOUT_MS : TIMEOUT_MS;
                    String jsonStr = httpGet(urlStr, timeout);
                    JSONObject root = new JSONObject(jsonStr);

                    JSONObject userInfo = root.optJSONObject("user_info");
                    if (userInfo != null) {
                        if (isUserInfoExpired(userInfo, System.currentTimeMillis())) {
                            lastAuthError = ERROR_AUTH_OR_EXPIRED;
                            break;
                        }
                        int auth = userInfo.optInt("auth", -1);
                        String status = extractUserInfoStatus(userInfo);
                        if (auth == 1 || "Active".equalsIgnoreCase(status) || auth == -1) {
                            long expSec = parseExpDateEpochSec(userInfo);
                            int activeCons = parseIntSafe(userInfo, "active_cons", 0);
                            int maxCons = parseIntSafe(userInfo, "max_connections", 0);
                            mainHandler.post(() -> callback.onSuccess(
                                    new AuthResult(cand, root, status, expSec, activeCons, maxCons)));
                            return;
                        } else {
                            lastAuthError = ERROR_AUTH_OR_EXPIRED;
                            break;
                        }
                    }
                } catch (Exception e) {
                    lastException = e;
                }
            }

            final String finalAuthError = lastAuthError;
            final Exception finalException = lastException;
            if (finalAuthError != null) {
                mainHandler.post(() -> callback.onError(finalAuthError));
            } else if (candidates.size() > 1) {
                mainHandler.post(() -> callback.onError(T.tr("كل السيرفرات محجوبة على هذه الشبكة. الحل: بدّل لشبكة الجوال أو فعّل VPN مجاني (WARP - تطبيق 1.1.1.1)", "All servers are blocked on this network. Fix: switch to mobile data or turn on a free VPN (WARP - the 1.1.1.1 app)")));
            } else {
                String msg = T.tr("تعذر الاتصال بالسيرفر: ", "Couldn't connect to the server: ") + (finalException != null && finalException.getMessage() != null ? finalException.getMessage() : T.tr("خطأ غير معروف", "Unknown error"));
                mainHandler.post(() -> callback.onError(msg));
            }
        });
    }

    public void authenticateXtream(String server, String username, String password, Callback<JSONObject> callback) {
        authenticateXtream(server, null, username, password, new Callback<AuthResult>() {
            @Override
            public void onSuccess(AuthResult result) {
                callback.onSuccess(result.response);
            }

            @Override
            public void onError(String error) {
                callback.onError(error);
            }
        });
    }

    public void getCategories(String server, String username, String password, String section, Callback<List<IptvModels.Category>> callback) {
        getCategories(server, null, username, password, section, null, callback);
    }

    /** يجلب فئات قسم (live/vod/series) مع تجاوز المضيفين المحجوبين تلقائياً. */
    public void getCategories(String server, List<String> mirrors, String username, String password, String section, OnServerChangeListener serverListener, Callback<List<IptvModels.Category>> callback) {
        String action = "get_live_categories";
        if ("vod".equalsIgnoreCase(section)) {
            action = "get_vod_categories";
        } else if ("series".equalsIgnoreCase(section)) {
            action = "get_series_categories";
        }
        final String finalAction = action;

        executeWithFailover(
                server,
                mirrors,
                cand -> {
                    String u = URLEncoder.encode(username, "UTF-8");
                    String p = URLEncoder.encode(password, "UTF-8");
                    return cand + "/player_api.php?username=" + u + "&password=" + p + "&action=" + finalAction;
                },
                (workingServer, jsonStr) -> {
                    List<IptvModels.Category> list = new ArrayList<>();
                    list.add(new IptvModels.Category("all", T.tr("الكل", "All")));

                    JSONArray arr = new JSONArray(jsonStr);
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject obj = arr.getJSONObject(i);
                        String id = obj.optString("category_id");
                        String name = obj.optString("category_name");
                        if (name.isEmpty()) name = "فئة " + id;
                        list.add(new IptvModels.Category(id, name));
                    }
                    // نسخة العربي: تُسقَط أقسام UK|/US|/PERSIAN… ويُحفظ ما بقي
                    // لترشيح طلب «الكل» والفهارس لاحقاً.
                    return ArabicContent.filterCategories(section, list);
                },
                serverListener,
                callback,
                T.tr("تعذر تحميل الأقسام", "Couldn't load the categories")
        );
    }

    public void getItems(String server, String username, String password, String section, String categoryId, Callback<List<IptvModels.Item>> callback) {
        getItems(server, null, username, password, section, categoryId, null, callback);
    }

    /** يجلب عناصر فئة مع ترقيم الصفحات (limit/start) وقراءة متدفّقة للردود الكبيرة. */
    public void getItems(String server, List<String> mirrors, String username, String password, String section, String categoryId, OnServerChangeListener serverListener, Callback<List<IptvModels.Item>> callback) {
        getItems(server, mirrors, username, password, section, categoryId, serverListener, callback, 0, 0);
    }

    /**
     * v7.9: تمرير صفحات. limit=0 يعني بلا حدود (سلوك قديم — يُستخدم مرة واحدة فقط
     * لطلب «الكل» المدمج). limit>0 يضيف &limit/&start فتصبح أول ظهور أسرع بكثير.
     */
    public void getItems(String server, List<String> mirrors, String username, String password, String section, String categoryId, OnServerChangeListener serverListener, Callback<List<IptvModels.Item>> callback, int limit, int start) {
        getItems(server, mirrors, username, password, section, categoryId, serverListener, callback, limit, start, true);
    }

    /**
     * v7.12.12: نفس ما سبق مع تحكّم بحقول التفاصيل.
     *
     * @param full true = نُبقي plot/genre (شاشة التصفّح)، false = نتخطّاها
     *             (الفهارس: عشرات آلاف العناصر × 0.5KB = 30MB+ زائدة بلا فائدة).
     */
    public void getItems(String server, List<String> mirrors, String username, String password, String section, String categoryId, OnServerChangeListener serverListener, Callback<List<IptvModels.Item>> callback, int limit, int start, boolean full) {
        String action = "get_live_streams";
        if ("vod".equalsIgnoreCase(section)) {
            action = "get_vod_streams";
        } else if ("series".equalsIgnoreCase(section)) {
            action = "get_series";
        }
        final String finalAction = action;

        executeWithFailoverStream(
                server,
                mirrors,
                new QueryBuilder() {
                    @Override
                    public String buildUrl(String serverBase) throws Exception {
                        // v7.12.12: بلا &limit/&start عمداً. كثير من اللوحات تتجاهلها
                        // فترسل الكتالوج كاملاً، والأخطر لو تجاهلت &start وحدها:
                        // «حمّل المزيد» والفهرسة يرجعان بنفس الصفحة الأولى أبداً.
                        // النافذة تُطبَّق على الدفق في readItemsStream بدلاً من اللوحة.
                        return buildUrl(serverBase, 0, 0);
                    }

                    @Override
                    public String buildUrl(String serverBase, int lim, int st) throws Exception {
                        String u = URLEncoder.encode(username, "UTF-8");
                        String p = URLEncoder.encode(password, "UTF-8");
                        String urlStr = serverBase + "/player_api.php?username=" + u + "&password=" + p + "&action=" + finalAction;
                        if (categoryId != null && !categoryId.isEmpty() && !"all".equalsIgnoreCase(categoryId)) {
                            urlStr += "&category_id=" + URLEncoder.encode(categoryId, "UTF-8");
                        }
                        if (lim > 0) {
                            urlStr += "&limit=" + lim + "&start=" + Math.max(0, st);
                        }
                        return urlStr;
                    }
                },
                (workingServer, urlStr, timeoutMs) -> readItemsStream(
                        urlStr, workingServer, timeoutMs, section, categoryId, limit, start, full, username, password),
                serverListener,
                callback,
                T.tr("تعذر تحميل المحتوى", "Couldn't load the content"),
                // v7.12.6: كان limit/start يُسقطان هنا فيُنادي المُحمّل بـ(0,0)،
                // وشرط `if (lim > 0)` لا يتحقق فلا يُضاف &limit/&start للرابط إطلاقاً
                // ⇒ الترقيم معطّل: «حمّل المزيد» يُلحق نفس أول صفحة مكرّرة، وأي عنصر
                // بعد الصفحة الأولى لا يمكن الوصول إليه. تمريرهما يُصلح الترقيم
                // لشاشة التصفّح وللفهرس معاً.
                limit,
                start
        );
    }

    public void getVodInfo(String server, String username, String password, String vodId, Callback<IptvModels.VodDetails> callback) {
        getVodInfo(server, null, username, password, vodId, null, callback);
    }

    /** يجلب تفاصيل فيلم (VOD) من اللوحة. */
    public void getVodInfo(String server, List<String> mirrors, String username, String password, String vodId, OnServerChangeListener serverListener, Callback<IptvModels.VodDetails> callback) {
        executeWithFailover(
                server,
                mirrors,
                cand -> {
                    String u = URLEncoder.encode(username, "UTF-8");
                    String p = URLEncoder.encode(password, "UTF-8");
                    return cand + "/player_api.php?username=" + u + "&password=" + p + "&action=get_vod_info&vod_id=" + URLEncoder.encode(vodId, "UTF-8");
                },
                (workingServer, jsonStr) -> {
                    JSONObject root = new JSONObject(jsonStr);
                    JSONObject info = root.optJSONObject("info");
                    JSONObject movieData = root.optJSONObject("movie_data");

                    String name = info != null ? info.optString("name", "") : "";
                    String image = info != null ? info.optString("movie_image", "") : "";
                    String rating = info != null ? info.optString("rating", "") : "";
                    String releaseDate = info != null ? info.optString("releasedate", info.optString("release_date", "")) : "";
                    String duration = info != null ? info.optString("duration", info.optString("episode_run_time", "")) : "";
                    String plot = info != null ? info.optString("plot", info.optString("description", "")) : "";
                    String cast = info != null ? info.optString("cast", info.optString("actors", "")) : "";
                    String director = info != null ? info.optString("director", "") : "";
                    String genre = info != null ? info.optString("genre", "") : "";
                    String containerExt = movieData != null ? movieData.optString("container_extension", "mp4") : "mp4";

                    return new IptvModels.VodDetails(vodId, name, image, rating, releaseDate, duration, plot, cast, director, genre, containerExt);
                },
                serverListener,
                callback,
                T.tr("تعذر تحميل تفاصيل الفيلم", "Couldn't load the movie details")
        );
    }


    public void getSeriesInfo(String server, String username, String password, String seriesId, Callback<List<IptvModels.Season>> callback) {
        getSeriesInfo(server, null, username, password, seriesId, null, callback);
    }

    /** يجلب مواسم/حلقات مسلسل من اللوحة. */
    public void getSeriesInfo(String server, List<String> mirrors, String username, String password, String seriesId, OnServerChangeListener serverListener, Callback<List<IptvModels.Season>> callback) {
        executeWithFailover(
                server,
                mirrors,
                cand -> {
                    String u = URLEncoder.encode(username, "UTF-8");
                    String p = URLEncoder.encode(password, "UTF-8");
                    return cand + "/player_api.php?username=" + u + "&password=" + p + "&action=get_series_info&series_id=" + URLEncoder.encode(seriesId, "UTF-8");
                },
                (workingServer, jsonStr) -> {
                    JSONObject root = new JSONObject(jsonStr);
                    Map<String, IptvModels.Season> seasonMap = new LinkedHashMap<>();

                    // Parse episodes object: {"1": [...], "2": [...]}
                    JSONObject episodesObj = root.optJSONObject("episodes");
                    if (episodesObj != null) {
                        Iterator<String> keys = episodesObj.keys();
                        while (keys.hasNext()) {
                            String sKey = keys.next();
                            JSONArray epArr = episodesObj.optJSONArray(sKey);
                            if (epArr != null) {
                                IptvModels.Season season = seasonMap.get(sKey);
                                if (season == null) {
                                    season = new IptvModels.Season(sKey, "الموسم " + sKey);
                                    seasonMap.put(sKey, season);
                                }
                                for (int i = 0; i < epArr.length(); i++) {
                                    JSONObject epObj = epArr.getJSONObject(i);
                                    String id = epObj.optString("id");
                                    String epNum = epObj.optString("episode_num", String.valueOf(i + 1));
                                    String title = epObj.optString("title", "الحلقة " + epNum);
                                    String containerExt = epObj.optString("container_extension", "mp4");
                                    if (containerExt.isEmpty()) containerExt = "mp4";
                                    String icon = epObj.optJSONObject("info") != null ? epObj.optJSONObject("info").optString("movie_image", "") : "";
                                    String streamUrl = workingServer + "/series/" + username + "/" + password + "/" + id + "." + containerExt;

                                    season.episodes.add(new IptvModels.Episode(id, epNum, title, containerExt, icon, streamUrl));
                                }
                            }
                        }
                    } else {
                        // Sometimes episodes is an array
                        JSONArray episodesArr = root.optJSONArray("episodes");
                        if (episodesArr != null) {
                            for (int i = 0; i < episodesArr.length(); i++) {
                                JSONObject epObj = episodesArr.getJSONObject(i);
                                String id = epObj.optString("id");
                                String sNum = epObj.optString("season", "1");
                                String epNum = epObj.optString("episode_num", String.valueOf(i + 1));
                                String title = epObj.optString("title", "الحلقة " + epNum);
                                String containerExt = epObj.optString("container_extension", "mp4");
                                if (containerExt.isEmpty()) containerExt = "mp4";
                                String streamUrl = workingServer + "/series/" + username + "/" + password + "/" + id + "." + containerExt;

                                IptvModels.Season season = seasonMap.get(sNum);
                                if (season == null) {
                                    season = new IptvModels.Season(sNum, "الموسم " + sNum);
                                    seasonMap.put(sNum, season);
                                }
                                season.episodes.add(new IptvModels.Episode(id, epNum, title, containerExt, "", streamUrl));
                            }
                        }
                    }

                    // v7.12.7: مضيف يجيب 200 بجسم JSON صالح لكن بلا حقل episodes
                    // إطلاقاً (شوهد فعلياً في إحدى مرايا المزوّد: تُرجع user_info فقط)
                    // ليس «مسلسلاً بلا حلقات» — بل ردّ فاشل. بلا هذا الفحص يفوز ذلك
                    // المضيف في سباق التجاوز فتُعرض «لا توجد عناصر لعرضها» بلا حلقات،
                    // رغم أن مضيفاً آخر يملك 15 موسماً و327 حلقة. نرمي استثناءً
                    // فيُستبعد هذا المضيف ويتابع السباق إلى مضيف شغّال.
                    // ملاحظة: episodes موجود بقيمة {} يعني فعلاً صفر حلقات ⇒ لا نرمي.
                    if (seasonMap.isEmpty() && !root.has("episodes")) {
                        throw new Exception(T.tr("رد المزوّد بلا حقل episodes (مضيف غير مكتمل)", "Provider response has no episodes field (incomplete host)"));
                    }

                    return new ArrayList<>(seasonMap.values());
                },
                serverListener,
                callback,
                T.tr("تعذر تحميل حلقات المسلسل", "Couldn't load the series episodes")
        );
    }

    /**
     * v7.23.0 — يقرأ أول سطور القائمة بحثاً عن x-tvg-url بلا تحميل القائمة كاملة.
     * يُستخدم للإصلاح الذاتي حين يكون اشتراك M3U بلا رابط دليل.
     */
    public void detectPlaylistEpg(String playlistUrl, Callback<String> callback) {
        executor.execute(() -> {
            HttpURLConnection conn = null;
            BufferedReader reader = null;
            String found = "";
            try {
                conn = (HttpURLConnection) new URL(playlistUrl.trim()).openConnection();
                conn.setConnectTimeout(FAILOVER_TIMEOUT_MS);
                conn.setReadTimeout(FAILOVER_TIMEOUT_MS);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", USER_AGENT);
                if (conn.getResponseCode() == HttpURLConnection.HTTP_OK) {
                    reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                    String line;
                    int lines = 0;
                    while ((line = reader.readLine()) != null && lines < 8) {
                        lines++;
                        if (IptvM3uMeta.isPlaylistHeader(line)) {
                            found = IptvM3uMeta.detectEpgUrl(line);
                            break;
                        }
                    }
                }
            } catch (Exception ignored) {
            } finally {
                try {
                    if (reader != null) reader.close();
                } catch (Exception ignored) {
                }
                if (conn != null) conn.disconnect();
            }
            final String result = found;
            mainHandler.post(() -> callback.onSuccess(result));
        });
    }

    /** v7.23.0 — يحفظ EPG المكتشف من الترويسة على اشتراك القائمة إن لم يكن له رابط. */
    private void persistDetectedEpg(String playlistUrl, String epgUrl) {
        if (epgUrl == null || epgUrl.isEmpty()) return;
        try {
            android.content.Context ctx = App.getAppContext();
            if (ctx == null) return;
            IptvStore store = new IptvStore(ctx);
            JSONObject sub = store.findM3uByUrl(playlistUrl);
            if (sub == null) return;
            if (!IptvStore.getEpgUrl(sub).isEmpty()) return;
            long id = sub.optLong("id", -1L);
            if (id > 0L) store.setEpgUrl(id, epgUrl);
        } catch (Throwable ignored) {
        }
    }

    /** v7.23.1 — يستخرج اسم القناة بعد آخر فاصلة خارج علامتي تنصيص في سطر #EXTINF. */
    private static String extractExtinfTitle(String line) {
        if (line == null) return "";
        char quote = 0;
        int lastComma = -1;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == ',') {
                lastComma = i;
            }
        }
        if (lastComma < 0) lastComma = line.lastIndexOf(',');
        if (lastComma >= 0 && lastComma < line.length() - 1) {
            return line.substring(lastComma + 1).trim();
        }
        return "";
    }

    /** يحلّل قائمة M3U ويبني الفئات وعناصرها. */
    public void parseM3uPlaylist(String playlistUrl, Callback<Map<IptvModels.Category, List<IptvModels.Item>>> callback) {
        executor.execute(() -> {
            HttpURLConnection conn = null;
            BufferedReader reader = null;
            try {
                URL url = new URL(playlistUrl.trim());
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(TIMEOUT_MS);
                conn.setReadTimeout(TIMEOUT_MS);
                conn.setRequestProperty("User-Agent", USER_AGENT);
                conn.setInstanceFollowRedirects(true);
                conn.connect();

                int responseCode = conn.getResponseCode();
                if (responseCode != HttpURLConnection.HTTP_OK) {
                    mainHandler.post(() -> callback.onError(T.tr("تعذر جلب القائمة: كود الاستجابة ", "Couldn't fetch the playlist: response code ") + responseCode));
                    return;
                }

                reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                String line;
                String currentTitle = null;
                String currentGroup = "القنوات العامة";
                String currentLogo = null;
                String currentTvgId = null;
                int channelCount = 0;
                // v7.23.0 — التقاط رابط EPG من ترويسة القائمة إن وُجد
                String detectedEpg = "";
                boolean headerSeen = false;

                Map<String, IptvModels.Category> categoryMap = new LinkedHashMap<>();
                Map<String, List<IptvModels.Item>> itemsByCategory = new LinkedHashMap<>();

                IptvModels.Category allCat = new IptvModels.Category("all", T.tr("الكل", "All"));
                categoryMap.put("all", allCat);
                itemsByCategory.put("all", new ArrayList<>());

                // v7.12.10: سقف قراءة لقائمة M3U. قائمة مزوّد علاء الجديد 380MB
                // (قيست فعلاً: Content-Length 379,904,277) — بناؤها كاملة في
                // الذاكرة يقتل العملية. نتوقف بعد 64MB ونُكمل بما قُرئ (فهرس
                // جزئي صالح) بدل OutOfMemoryError.
                long m3uBytes = 0L;
                final long M3U_MAX_BYTES = 64L * 1024 * 1024;
                while ((line = reader.readLine()) != null) {
                    m3uBytes += line.length() + 1L;
                    if (m3uBytes > M3U_MAX_BYTES) break;
                    line = line.trim();
                    if (line.isEmpty()) continue;

                    if (!headerSeen && IptvM3uMeta.isPlaylistHeader(line)) {
                        headerSeen = true;
                        detectedEpg = IptvM3uMeta.detectEpgUrl(line);
                    }

                    if (line.startsWith("#EXTINF:")) {
                        currentTvgId = null;
                        currentGroup = "القنوات العامة";
                        currentLogo = null;
                        currentTitle = "قناة " + (channelCount + 1);

                        String group = IptvM3uMeta.extractExtinfAttr(line, "group-title");
                        if (!group.isEmpty()) currentGroup = group;

                        String logo = IptvM3uMeta.extractExtinfAttr(line, "tvg-logo");
                        if (!logo.isEmpty()) currentLogo = logo;

                        String tvgId = IptvM3uMeta.extractExtinfAttr(line, "tvg-id");
                        if (!tvgId.isEmpty()) currentTvgId = tvgId;

                        String title = extractExtinfTitle(line);
                        if (!title.isEmpty()) currentTitle = title;
                    } else if (!line.startsWith("#")) {
                        // URL line
                        String lower = line.toLowerCase(Locale.ROOT);
                        if (lower.startsWith("http://") || lower.startsWith("https://")) {
                            channelCount++;
                            String streamUrl = line;
                            String catId = currentGroup.toLowerCase(Locale.ROOT);

                            IptvModels.Category cat = categoryMap.get(catId);
                            if (cat == null) {
                                cat = new IptvModels.Category(catId, currentGroup);
                                categoryMap.put(catId, cat);
                                itemsByCategory.put(catId, new ArrayList<>());
                            }

                            IptvModels.Item item = new IptvModels.Item(
                                    String.valueOf(channelCount),
                                    currentTitle,
                                    currentLogo,
                                    "m3u8",
                                    "live",
                                    streamUrl,
                                    catId,
                                    channelCount
                            );
                            if (currentTvgId != null && !currentTvgId.isEmpty()) {
                                item.epgChannelId = currentTvgId;
                            }

                            itemsByCategory.get(catId).add(item);
                            itemsByCategory.get("all").add(item);
                        }
                    }
                }

                if (channelCount == 0) {
                    mainHandler.post(() -> callback.onError(T.tr("لم يتم العثور على أي قنوات في رابط القائمة", "No channels found in the playlist link")));
                    return;
                }

                // Update category counts
                for (Map.Entry<String, IptvModels.Category> entry : categoryMap.entrySet()) {
                    List<IptvModels.Item> list = itemsByCategory.get(entry.getKey());
                    entry.getValue().count = list != null ? list.size() : 0;
                }

                Map<IptvModels.Category, List<IptvModels.Item>> result = new LinkedHashMap<>();
                for (Map.Entry<String, IptvModels.Category> entry : categoryMap.entrySet()) {
                    result.put(entry.getValue(), itemsByCategory.get(entry.getKey()));
                }

                // v7.23.0: دليل القائمة يُحفظ على اشتراكه صامتاً إن كان الحقل فارغاً
                persistDetectedEpg(playlistUrl, detectedEpg);

                mainHandler.post(() -> callback.onSuccess(result));
            } catch (Exception e) {
                mainHandler.post(() -> callback.onError(T.tr("تعذر قراءة قائمة M3U: ", "Couldn't read the M3U playlist: ") + (e.getMessage() != null ? e.getMessage() : "")));
            } finally {
                try {
                    if (reader != null) reader.close();
                } catch (Exception ignored) {
                }
                if (conn != null) conn.disconnect();
            }
        });
    }

    private static String httpGet(String urlStr) throws Exception {
        return httpGet(urlStr, TIMEOUT_MS);
    }

    /**
     * v7.12.12: فتح اتصال API مع فحص كود الاستجابة (مُستخرَج من httpGet ليعاد
     * استعماله في القراءة المتدفّقة التي تحتاج الدفق نفسه لا نصّاً مجمّعاً).
     */
    private static HttpURLConnection openApiConnection(String urlStr, int timeoutMs) throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(Math.min(timeoutMs, 30000));
        conn.setReadTimeout(timeoutMs);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setInstanceFollowRedirects(true);
        conn.connect();

        int code = conn.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK) {
            // v7.9: رفض صريح من المضيف = محجوب على هذه الشبكة (DPI/SAIP)، لا مهلة مفتوحة
            try {
                conn.disconnect();
            } catch (Exception ignored) {
            }
            if (code == 403 || code == 451 || code == 405 || code == 401) {
                throw new HttpHostBlockedException("كود الاستجابة " + code);
            }
            throw new Exception(T.tr("كود الاستجابة ", "Response code ") + code);
        }
        return conn;
    }

    /**
     * v7.18.1 — قارئ JSON محكوم على جسم الرد:
     *  1) يحدّ الحجم الأقصى (لا قراءة بلا سقف ⇒ لا StringBuilder عملاق).
     *  2) يرفض جسم الرد إذا لم يبدأ بـ `{` أو `[` — صفحة HTML أو قائمة M3U كانت تُقرأ
     *     كسلاسل واحدة ضخمة داخل JsonReader.nextString فتقتل الذاكرة (هذا سبب الانهيار المسجَّل).
     */
    private static Reader openJsonReader(HttpURLConnection conn, long maxChars) throws Exception {
        Reader limited = new LimitedReader(
                new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8), maxChars);
        PushbackReader pr = new PushbackReader(limited, 2);
        int c;
        while ((c = pr.read()) != -1) {
            if (!Character.isWhitespace((char) c)) {
                pr.unread(c);
                break;
            }
        }
        int first = pr.read();
        if (first == -1) {
            throw new IOException(T.tr("رد فارغ من السيرفر", "Empty response from the server"));
        }
        pr.unread(first);
        if (first != '{' && first != '[') {
            throw new IOException(T.tr("رد غير JSON من السيرفر (أول حرف: ", "Non-JSON response from the server (first character: ") + (char) first + ")");
        }
        return pr;
    }

    /** قارئ بسقف: يقطع القراءة بعد عدد محدد من الحروف بدل تجميع رد بلا حد. */
    private static final class LimitedReader extends Reader {
        private final Reader in;
        private long remaining;

        LimitedReader(Reader in, long maxChars) {
            this.in = in;
            this.remaining = maxChars;
        }

        @Override
        public int read(char[] buf, int off, int len) throws IOException {
            if (remaining <= 0) {
                throw new IOException(T.tr("رد المزوّد أكبر من الحد المسموح", "Provider response exceeds the allowed size"));
            }
            int n = in.read(buf, off, (int) Math.min(len, remaining));
            if (n > 0) {
                remaining -= n;
            }
            return n;
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) {
                throw new IOException(T.tr("رد المزوّد أكبر من الحد المسموح", "Provider response exceeds the allowed size"));
            }
            int c = in.read();
            if (c >= 0) {
                remaining--;
            }
            return c;
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }

    private static String httpGet(String urlStr, int timeoutMs) throws Exception {
        HttpURLConnection conn = null;
        BufferedReader reader = null;
        try {
            int n;
            conn = IptvApiClient.openApiConnection(urlStr, timeoutMs);
            reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(8192);
            char[] chunk = new char[8192];
            while ((n = reader.read(chunk)) != -1) {
                sb.append(chunk, 0, n);
                if (sb.length() <= 0x1800000) continue;
                throw new Exception("\u0631\u062f \u0627\u0644\u0645\u0632\u0648\u0651\u062f \u0623\u0643\u0628\u0631 \u0645\u0646 \u0627\u0644\u062d\u062f \u0627\u0644\u0645\u0633\u0645\u0648\u062d (24MB)");
            }
            String string = sb.toString();
            return string;
        }
        finally {
            try {
                if (reader != null) {
                    reader.close();
                }
            }
            catch (Exception exception) {}
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    private List<IptvModels.Item> readItemsStream(String urlStr, String workingServer, int timeoutMs, String section, String categoryId, int limit, int start, boolean full, String username, String password) throws Exception {
        HttpURLConnection conn = null;
        JsonReader jr = null;
        try {
            conn = IptvApiClient.openApiConnection(urlStr, timeoutMs);
            jr = new JsonReader(openJsonReader(conn, MAX_JSON_BODY_CHARS));
            jr.setLenient(true);
            ArrayList<IptvModels.Item> out = new ArrayList<IptvModels.Item>();
            int want = limit > 0 ? limit : Integer.MAX_VALUE;
            int skip = Math.max(0, start);
            if (jr.peek() == JsonToken.BEGIN_OBJECT) {
                jr.beginObject();
                boolean found = false;
                StringBuilder errBuf = new StringBuilder();
                while (jr.hasNext()) {
                    String fieldName = jr.nextName();
                    if (jr.peek() == JsonToken.BEGIN_ARRAY) {
                        found = true;
                        break;
                    }
                    if ("message".equalsIgnoreCase(fieldName) || "error".equalsIgnoreCase(fieldName)
                            || "status".equalsIgnoreCase(fieldName)) {
                        try {
                            String val = readString(jr);
                            if (val != null && !val.trim().isEmpty()) {
                                if (errBuf.length() > 0) errBuf.append(" · ");
                                errBuf.append(val.trim());
                            }
                        } catch (Throwable ignored) {
                        }
                        continue;
                    }
                    jr.skipValue();
                }
                if (!found) {
                    String msg = errBuf.length() > 0
                            ? (T.tr("رد المزوّد: ", "Provider response: ") + errBuf)
                            : T.tr("لم يتم العثور على قائمة عناصر في استجابة المزوّد", "No item list found in the provider response");
                    throw new IOException(msg);
                }
            }
            jr.beginArray();
            // v7.18.5: في الفهرسة الكاملة للكتالوج (full == false) لا نُسقط عناصر الكتالوج لمجرد أن المستخدم
            // فعّل زر «العربي فقط» في شاشة التصفّح. الفهرس المحلي يجب أن يحتوي كل عناصر الاشتراك،
            // والفلترة تكون عند العرض/البحث فقط (إلا في نسخة العربي المخصصة ARABIC_EDITION).
            boolean filterArabic = ArabicContent.enabled()
                    || (full && ArabicContent.shouldFilterItems(section, categoryId));
            int index = -1;
            int kept = 0;
            while (jr.hasNext() && out.size() < want) {
                IptvModels.Item item;
                ++index;
                if (filterArabic) {
                    item = this.readOneItem(jr, workingServer, section, index, full, username, password);
                    if (item == null || !ArabicContent.isArabicItem(section, item.categoryId, item.name) || kept++ < skip) continue;
                    out.add(item);
                    continue;
                }
                if (index < skip) {
                    jr.skipValue();
                    continue;
                }
                item = this.readOneItem(jr, workingServer, section, index, full, username, password);
                if (item == null) continue;
                out.add(item);
            }
            ArrayList<IptvModels.Item> arrayList = out;
            return arrayList;
        }
        finally {
            try {
                if (jr != null) {
                    jr.close();
                }
            }
            catch (Exception exception) {}
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private IptvModels.Item readOneItem(JsonReader jr, String workingServer, String section, int fallbackIndex, boolean full, String username, String password) throws Exception {
        String id = "";
        String name = "";
        String iconUrl = "";
        String containerExt = "";
        String catId = "";
        String rating = "";
        String year = "";
        String plot = "";
        String genre = "";
        String epgChannelId = "";
        int num = fallbackIndex + 1;
        long added = 0L;
        int tvArchive = 0;
        int tvArchiveDuration = 0;
        jr.beginObject();
        while (jr.hasNext()) {
            String f = jr.nextName();
            if (!full && ("plot".equals(f) || "description".equals(f) || "genre".equals(f))) {
                jr.skipValue();
                continue;
            }
            if (("series".equalsIgnoreCase(section) ? "series_id" : "stream_id").equals(f)) {
                id = IptvApiClient.readString(jr);
                continue;
            }
            if ("name".equals(f) || "title".equals(f)) {
                if (name.isEmpty()) {
                    name = IptvApiClient.readString(jr);
                    continue;
                }
                jr.skipValue();
                continue;
            }
            if ("cover".equals(f) || "stream_icon".equals(f)) {
                if (iconUrl.isEmpty()) {
                    iconUrl = IptvApiClient.readString(jr);
                    continue;
                }
                jr.skipValue();
                continue;
            }
            if ("container_extension".equals(f)) {
                containerExt = IptvApiClient.readString(jr);
                continue;
            }
            if ("category_id".equals(f)) {
                catId = IptvApiClient.readString(jr);
                continue;
            }
            if ("num".equals(f)) {
                int v = fallbackIndex + 1;
                try {
                    v = jr.peek() == JsonToken.NUMBER ? jr.nextInt() : Integer.parseInt(IptvApiClient.readString(jr));
                }
                catch (Exception exception) {
                    // empty catch block
                }
                num = v;
                continue;
            }
            if ("rating".equals(f) || "rating_5based".equals(f)) {
                if (rating.isEmpty()) {
                    rating = IptvApiClient.readString(jr);
                    continue;
                }
                jr.skipValue();
                continue;
            }
            if ("year".equals(f) || "releaseDate".equals(f) || "releasedate".equals(f)) {
                if (year.isEmpty()) {
                    year = IptvApiClient.readString(jr);
                    continue;
                }
                jr.skipValue();
                continue;
            }
            if ("plot".equals(f) || "description".equals(f)) {
                if (plot.isEmpty()) {
                    plot = IptvApiClient.readString(jr);
                    continue;
                }
                jr.skipValue();
                continue;
            }
            if ("genre".equals(f)) {
                genre = IptvApiClient.readString(jr);
                continue;
            }
            if ("epg_channel_id".equals(f)) {
                epgChannelId = IptvApiClient.readString(jr);
                continue;
            }
            if ("tv_archive".equals(f)) {
                tvArchive = IptvApiClient.readIntOrBool(jr);
                continue;
            }
            if ("tv_archive_duration".equals(f)) {
                tvArchiveDuration = IptvApiClient.readIntOrBool(jr);
                continue;
            }
            if ("added".equals(f) || "last_modified".equals(f)) {
                long ts = IptvApiClient.parseTimestamp(IptvApiClient.readString(jr));
                if (ts <= added) continue;
                added = ts;
                continue;
            }
            jr.skipValue();
        }
        jr.endObject();
        if (year.length() > 4) {
            try {
                year = year.substring(0, 4);
            }
            catch (Exception f) {
                // empty catch block
            }
        }
        String finalName = name.trim().isEmpty() ? ("series".equalsIgnoreCase(section) ? "\u0645\u0633\u0644\u0633\u0644" : ("vod".equalsIgnoreCase(section) ? "\u0641\u064a\u0644\u0645" : "\u0642\u0646\u0627\u0629")) : name;
        String streamUrl = null;
        String storedExt = containerExt;
        if (!"vod".equalsIgnoreCase(section) && !"series".equalsIgnoreCase(section)) {
            storedExt = LiveStreamHelper.normalizeContainerExt("live", containerExt);
        }
        if (full) {
            if ("vod".equalsIgnoreCase(section)) {
                String ext = containerExt.isEmpty() ? "mp4" : containerExt;
                streamUrl = workingServer + "/movie/" + username + "/" + password + "/" + id + "." + ext;
            } else if (!"series".equalsIgnoreCase(section)) {
                streamUrl = workingServer + "/live/" + username + "/" + password + "/" + id + "." + storedExt;
            }
        }
        IptvModels.Item item = new IptvModels.Item(id, finalName, iconUrl, storedExt, section, streamUrl, catId, num);
        item.rating = rating;
        item.year = year;
        item.plot = plot;
        item.genre = genre;
        item.added = added;
        item.epgChannelId = epgChannelId == null ? "" : epgChannelId.trim();
        item.tvArchive = tvArchive;
        item.tvArchiveDuration = tvArchiveDuration;
        return item;
    }

    private static long parseTimestamp(String raw) {
        if (raw == null) {
            return 0L;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return 0L;
        }
        try {
            long v = Long.parseLong(s);
            if (v > 100000000000L) {
                v /= 1000L;
            }
            return v;
        }
        catch (Exception v) {
            try {
                String norm = s.replace('T', ' ');
                if (norm.length() > 19) {
                    norm = norm.substring(0, 19);
                }
                SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
                f.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = f.parse(norm);
                return d == null ? 0L : d.getTime() / 1000L;
            }
            catch (Exception ignored) {
                return 0L;
            }
        }
    }

    /** يمسح الكتالوج كاملاً ويُبقي أحدث [keep] عنصراً حسب وقت الإضافة («نزل مؤخراً»). */
    public void scanTopRecent(String server, List<String> mirrors, final String username, final String password, String section, int keep, OnServerChangeListener serverListener, Callback<List<IptvModels.Item>> callback) {
        final String action = "series".equalsIgnoreCase(section) ? "get_series" : "get_vod_streams";
        this.executeWithFailoverStreamLong(server, mirrors, new QueryBuilder(){

            @Override
            public String buildUrl(String serverBase) throws Exception {
                return this.buildUrl(serverBase, 0, 0);
            }

            @Override
            public String buildUrl(String serverBase, int lim, int st) throws Exception {
                String u = URLEncoder.encode(username, "UTF-8");
                String pw = URLEncoder.encode(password, "UTF-8");
                return serverBase + "/player_api.php?username=" + u + "&password=" + pw + "&action=" + action;
            }
        }, (workingServer, urlStr, timeoutMs) -> this.readTopRecentStream(urlStr, workingServer, timeoutMs, section, keep, username, password), serverListener, callback, "\u062a\u0639\u0630\u0631 \u0628\u0646\u0627\u0621 \u0642\u0627\u0626\u0645\u0629 \u00ab\u0646\u0632\u0644 \u0645\u0624\u062e\u0631\u0627\u064b\u00bb", 180000);
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    private List<IptvModels.Item> readTopRecentStream(String urlStr, String workingServer, int timeoutMs, String section, int keep, String username, String password) throws Exception {
        HttpURLConnection conn = null;
        JsonReader jr = null;
        try {
            conn = IptvApiClient.openApiConnection(urlStr, timeoutMs);
            jr = new JsonReader(openJsonReader(conn, MAX_JSON_BODY_CHARS));
            jr.setLenient(true);
            if (jr.peek() == JsonToken.BEGIN_OBJECT) {
                jr.beginObject();
                boolean found = false;
                while (jr.hasNext()) {
                    jr.nextName();
                    if (jr.peek() == JsonToken.BEGIN_ARRAY) {
                        found = true;
                        break;
                    }
                    jr.skipValue();
                }
                if (!found) {
                    ArrayList<IptvModels.Item> arrayList = new ArrayList<IptvModels.Item>();
                    return arrayList;
                }
            }
            jr.beginArray();
            PriorityQueue<IptvModels.Item> heap = new PriorityQueue<IptvModels.Item>(Math.max(4, keep), (a, b) -> Long.compare(a.added, b.added));
            int index = -1;
            int zero = 0;
            while (jr.hasNext()) {
                IptvModels.Item item;
                if ((item = this.readOneItem(jr, workingServer, section, ++index, false, username, password)) == null || ArabicContent.filterOn() && !ArabicContent.isArabicItem(section, item.categoryId, item.name)) continue;
                if (item.added <= 0L) {
                    ++zero;
                    continue;
                }
                if (heap.size() < keep) {
                    heap.add(item);
                    continue;
                }
                if (heap.peek() == null || item.added <= ((IptvModels.Item)heap.peek()).added) continue;
                heap.poll();
                heap.add(item);
            }
            ArrayList<IptvModels.Item> out = new ArrayList<IptvModels.Item>(heap);
            out.sort((a, b) -> Long.compare(b.added, a.added));
            ArrayList<IptvModels.Item> arrayList = out;
            return arrayList;
        }
        finally {
            try {
                if (jr != null) {
                    jr.close();
                }
            }
            catch (Exception exception) {}
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String readString(JsonReader jr) throws Exception {
        switch (jr.peek()) {
            case STRING: 
            case NUMBER: {
                return jr.nextString();
            }
            case BOOLEAN: {
                return String.valueOf(jr.nextBoolean());
            }
            case NULL: {
                jr.nextNull();
                return "";
            }
        }
        jr.skipValue();
        return "";
    }

    private static int readIntOrBool(JsonReader jr) throws Exception {
        switch (jr.peek()) {
            case NUMBER: {
                return (int) Math.round(jr.nextDouble());
            }
            case BOOLEAN: {
                return jr.nextBoolean() ? 1 : 0;
            }
            case STRING: {
                String s = jr.nextString();
                if (s == null) return 0;
                s = s.trim();
                if (s.isEmpty()) return 0;
                if ("true".equalsIgnoreCase(s)) return 1;
                if ("false".equalsIgnoreCase(s)) return 0;
                try {
                    return Integer.parseInt(s);
                } catch (NumberFormatException ignored) {
                    return 0;
                }
            }
            case NULL: {
                jr.nextNull();
                return 0;
            }
        }
        jr.skipValue();
        return 0;
    }

    /** يبني رابط التشغيل من (السيرفر/المستخدم/كلمة المرور/المعرّف) حسب نوع القسم. */
    public static String buildPlayUrl(String server, String username, String password, String section, String id, String containerExt) {
        if (server == null || server.isEmpty() || id == null || id.isEmpty()) {
            return null;
        }
        String base = server;
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            base = "http://" + base;
        }
        if ("vod".equalsIgnoreCase(section)) {
            String ext = containerExt == null || containerExt.isEmpty() ? "mp4" : containerExt;
            return base + "/movie/" + username + "/" + password + "/" + id + "." + ext;
        }
        if (!"series".equalsIgnoreCase(section)) {
            String ext = LiveStreamHelper.normalizeContainerExt("live", containerExt);
            return base + "/live/" + username + "/" + password + "/" + id + "." + ext;
        }
        return null;
    }

    /**
     * Builds an Xtream Codes timeshift / catch-up playback URL:
     * {@code <server>/timeshift/<user>/<pass>/<duration>/<start>/<stream_id>.<ext>}
     * where {@code start} is formatted as {@code yyyy-MM-dd:HH-mm} (UTC) and
     * {@code duration} is in minutes.
     */
    public static String buildTimeshiftUrl(String server, String username, String password,
                                           String streamId, long startMs, int durationMinutes) {
        return buildTimeshiftUrl(server, username, password, streamId, startMs, durationMinutes, "ts");
    }

    /** Convenience overload computing duration in minutes from program start/end epoch millis. */
    public static String buildTimeshiftUrl(String server, String username, String password,
                                           String streamId, long startMs, long endMs, String containerExt) {
        if (startMs <= 0L || endMs <= startMs) {
            return null;
        }
        int durationMinutes = (int) Math.max(1L, (endMs - startMs + 59999L) / 60000L);
        return buildTimeshiftUrl(server, username, password, streamId, startMs, durationMinutes, containerExt);
    }

    /**
     * Builds an Xtream Codes timeshift / catch-up URL with explicit container extension
     * ({@code ts} or {@code m3u8}).
     */
    public static String buildTimeshiftUrl(String server, String username, String password,
                                           String streamId, long startMs, int durationMinutes,
                                           String containerExt) {
        if (server == null || server.trim().isEmpty()
                || streamId == null || streamId.trim().isEmpty()
                || startMs <= 0L) {
            return null;
        }
        String base = server.trim();
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            base = "http://" + base;
        }
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        String u = username == null ? "" : username.trim();
        String p = password == null ? "" : password.trim();
        int mins = Math.max(1, durationMinutes);

        String ext = containerExt == null ? "" : containerExt.trim().toLowerCase(Locale.ROOT);
        while (ext.startsWith(".")) {
            ext = ext.substring(1);
        }
        if ("hls".equals(ext) || "m3u8".equals(ext)) {
            ext = "m3u8";
        } else if (ext.isEmpty() || "mpegts".equals(ext)) {
            ext = "ts";
        }

        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        String startStr = fmt.format(new Date(startMs));

        return base + "/timeshift/" + u + "/" + p + "/" + mins + "/" + startStr + "/" + streamId.trim() + "." + ext;
    }

    /** يحلّ رابط البث المباشر النهائي (بعد redirect) على خيط خلفي. */
    public void resolveDirectUrl(String streamUrl, Callback<String> callback) {
        this.executor.execute(() -> {
            try {
                String resolved = IptvApiClient.resolveDirectUrlSync(streamUrl);
                this.mainHandler.post(() -> callback.onSuccess(resolved));
            }
            catch (Exception e) {
                String msg = "\u062a\u0639\u0630\u0631 \u0627\u0633\u062a\u062e\u0631\u0627\u062c \u0627\u0644\u0631\u0627\u0628\u0637 \u0627\u0644\u0645\u0628\u0627\u0634\u0631" + (e.getMessage() != null && !e.getMessage().isEmpty() ? " (" + e.getMessage() + ")" : "");
                this.mainHandler.post(() -> callback.onError(msg));
            }
        });
    }

    /** نسخة متزامنة من حلّ الرابط (تُستدعى من خيوط خلفية فقط). */
    public static String resolveDirectUrlSync(String streamUrl) throws Exception {
        if (streamUrl == null || streamUrl.trim().isEmpty()) {
            throw new Exception("\u0627\u0644\u0631\u0627\u0628\u0637 \u063a\u064a\u0631 \u0635\u0627\u0644\u062d");
        }
        String sanitized = LiveStreamHelper.sanitizeXtreamLiveUrl(streamUrl.trim());
        String currentUrl = sanitized != null ? sanitized : streamUrl.trim();
        int redirects = 0;
        int maxRedirects = 5;
        while (redirects < 5) {
            HttpURLConnection conn = null;
            int responseCode = -1;
            try {
                conn = IptvApiClient.openConnectionForDirectUrl(currentUrl, "HEAD");
                responseCode = conn.getResponseCode();
            }
            catch (Exception e) {
                responseCode = -1;
            }
            if (LiveStreamHelper.shouldRetryGetAfterHead(responseCode)) {
                if (conn != null) {
                    try {
                        conn.disconnect();
                    }
                    catch (Exception e) {
                        // empty catch block
                    }
                    conn = null;
                }
                conn = IptvApiClient.openConnectionForDirectUrl(currentUrl, "GET");
            }
            try {
                if (responseCode == -1 || LiveStreamHelper.shouldRetryGetAfterHead(responseCode)) {
                    responseCode = conn.getResponseCode();
                }
                if (responseCode == 301 || responseCode == 302 || responseCode == 303 || responseCode == 307 || responseCode == 308) {
                    String location = conn.getHeaderField("Location");
                    if (location != null && !location.trim().isEmpty()) {
                        URL base = new URL(currentUrl);
                        URL resolved = new URL(base, location.trim());
                        String nextUrl = resolved.toString();
                        if (nextUrl.equals(currentUrl)) {
                            String string = nextUrl;
                            return string;
                        }
                        currentUrl = nextUrl;
                        ++redirects;
                        continue;
                    }
                    String string = currentUrl;
                    return string;
                }
                if (responseCode >= 200 && responseCode < 400) {
                    String string = currentUrl;
                    return string;
                }
                throw new Exception("\u0643\u0648\u062f \u0627\u0644\u0627\u0633\u062a\u062c\u0627\u0628\u0629 " + responseCode);
            }
            finally {
                if (conn == null) continue;
                try {
                    conn.disconnect();
                }
                catch (Exception exception) {}
            }
        }
        return currentUrl;
    }

    private static HttpURLConnection openConnectionForDirectUrl(String urlStr, String method) throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection)url.openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestMethod(method);
        return conn;
    }

    /** يقيس صلاحية/سرعة كل مضيف بديل ويعيد ملخّصاً للوحة فحص المرايا. */
    public void probeMirrors(String server, List<String> mirrors, String username, String password, MirrorProbeCallback callback) {
        this.executor.execute(() -> {
            List<String> candidates = IptvApiClient.buildCandidates(server, mirrors);
            if (candidates.isEmpty() && server != null && !server.trim().isEmpty()) {
                candidates.add(IptvStore.normalizeServerUrl(server));
            }
            ArrayList<MirrorHostResult> allResults = new ArrayList<MirrorHostResult>();
            String firstOkHost = null;
            int total = candidates.size();
            for (int i = 0; i < total; ++i) {
                String cand = candidates.get(i);
                long t0 = System.currentTimeMillis();
                MirrorStatus status = MirrorStatus.BLOCKED_OR_DEAD;
                HttpURLConnection conn = null;
                BufferedReader reader = null;
                try {
                    String u = URLEncoder.encode(username != null ? username : "", "UTF-8");
                    String p = URLEncoder.encode(password != null ? password : "", "UTF-8");
                    String urlStr = cand + "/player_api.php?username=" + u + "&password=" + p;
                    URL url = new URL(urlStr);
                    conn = (HttpURLConnection)url.openConnection();
                    conn.setConnectTimeout(6000);
                    conn.setReadTimeout(6000);
                    conn.setRequestProperty("User-Agent", USER_AGENT);
                    conn.setInstanceFollowRedirects(true);
                    conn.connect();
                    int code = conn.getResponseCode();
                    if (code == 200) {
                        String line;
                        reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                        StringBuilder sb = new StringBuilder();
                        while ((line = reader.readLine()) != null) {
                            if (sb.length() + line.length() > 65536) {
                                sb.append(line, 0, Math.max(0, 65536 - sb.length()));
                                break;
                            }
                            sb.append(line);
                        }
                        String body = sb.toString().trim();
                        if (!body.isEmpty() && body.startsWith("{")) {
                            JSONObject root = new JSONObject(body);
                            JSONObject userInfo = root.optJSONObject("user_info");
                            if (userInfo != null) {
                                if (isUserInfoExpired(userInfo, System.currentTimeMillis())) {
                                    status = MirrorStatus.AUTH_ERROR;
                                } else {
                                    int auth = userInfo.optInt("auth", -1);
                                    String st = extractUserInfoStatus(userInfo);
                                    status = (auth == 1 || "Active".equalsIgnoreCase(st) || auth == -1)
                                            ? MirrorStatus.OK
                                            : MirrorStatus.AUTH_ERROR;
                                }
                            } else {
                                status = MirrorStatus.BLOCKED_OR_DEAD;
                            }
                        } else {
                            status = MirrorStatus.BLOCKED_OR_DEAD;
                        }
                    } else {
                        status = MirrorStatus.BLOCKED_OR_DEAD;
                    }
                }
                catch (Exception e) {
                    status = MirrorStatus.BLOCKED_OR_DEAD;
                }
                finally {
                    try {
                        if (reader != null) {
                            reader.close();
                        }
                    }
                    catch (Exception e) {}
                    if (conn != null) {
                        conn.disconnect();
                    }
                }
                long latency = Math.max(1L, System.currentTimeMillis() - t0);
                MirrorHostResult hostResult = new MirrorHostResult(cand, status, latency);
                allResults.add(hostResult);
                if (status == MirrorStatus.OK && firstOkHost == null) {
                    firstOkHost = cand;
                }
                int currentIndex = i + 1;
                if (callback == null) continue;
                this.mainHandler.post(() -> callback.onHostProbed(hostResult, currentIndex, total));
            }
            String finalFirstOk = firstOkHost;
            if (callback != null) {
                this.mainHandler.post(() -> callback.onComplete(new MirrorProbeSummary(allResults, finalFirstOk)));
            }
        });
    }

    public void probeMirrors(String server, List<String> mirrors, String username, String password, final Callback<MirrorProbeSummary> callback) {
        this.probeMirrors(server, mirrors, username, password, new MirrorProbeCallback(){

            @Override
            public void onHostProbed(MirrorHostResult hostResult, int currentIndex, int totalCount) {
            }

            @Override
            public void onComplete(MirrorProbeSummary summary) {
                if (callback != null) {
                    callback.onSuccess(summary);
                }
            }
        });
    }











    public static interface MirrorProbeCallback {
        public void onHostProbed(MirrorHostResult var1, int var2, int var3);

        public void onComplete(MirrorProbeSummary var1);
    }

    public static enum MirrorStatus {
        OK,
        BLOCKED_OR_DEAD,
        AUTH_ERROR;

    }

    public static class MirrorHostResult {
        public final String host;
        public final MirrorStatus status;
        public final long latencyMs;

        public MirrorHostResult(String host, MirrorStatus status, long latencyMs) {
            this.host = host;
            this.status = status;
            this.latencyMs = latencyMs;
        }
    }

    public static class MirrorProbeSummary {
        public final List<MirrorHostResult> results;
        public final String firstOkHost;

        public MirrorProbeSummary(List<MirrorHostResult> results, String firstOkHost) {
            this.results = results;
            this.firstOkHost = firstOkHost;
        }
    }

}
