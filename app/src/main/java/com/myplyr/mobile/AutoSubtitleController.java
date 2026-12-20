package com.myplyr.mobile;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.text.InputType;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import com.myplyr.mobile.i18n.T;

/**
 * v7.19.0 — مُتحكِّم الترجمة التلقائية (OpenSubtitles REST API v1).
 *
 * <p>يدعم البحث الدقيق بالمسلسل/الموسم/الحلقة (عبر {@link EpisodeTitleHelper})، وبصمة
 * الملف ({@code moviehash}) للملفات المحلية، وتسجيل الدخول بحساب OpenSubtitles لرفع
 * الحصة اليومية ومتابعتها، وتعديل البحث يدوياً، ودمج الترجمة عبر DeepSeek بضغطة واحدة.</p>
 */
public final class AutoSubtitleController {

    /** الجسر بين المُتحكِّم والنشاط. */
    public interface Host {
        boolean isHostAlive();

        @NonNull
        Context hostContext();

        @NonNull
        String currentTitle();

        long entryId();

        void setLoading(boolean visible, @Nullable String message);

        void onSubtitleApplied(@NonNull File srtFile, @Nullable File vttFile, @NonNull String releaseName);

        void onSubtitleError(@Nullable String reason);

        @Nullable
        default EpisodeTitleHelper.EpisodeDisplay currentEpisodeDisplay() {
            return null;
        }

        @Nullable
        default String currentMediaUrl() {
            return null;
        }

        default boolean canAiTranslate() {
            return false;
        }

        default void onSubtitleReadyForAiTranslation(@NonNull File srtFile, @NonNull String releaseName) {
        }
    }

    public static final class SearchQuery {
        @NonNull
        public final String query;
        public final int seasonNumber;
        public final int episodeNumber;
        @NonNull
        public final String type;
        @NonNull
        public final String moviehash;
        @NonNull
        public final String languages;

        public SearchQuery(@Nullable String query,
                           int seasonNumber,
                           int episodeNumber,
                           @Nullable String type,
                           @Nullable String moviehash,
                           @Nullable String languages) {
            this.query = query != null ? query.trim() : "";
            this.seasonNumber = Math.max(0, seasonNumber);
            this.episodeNumber = Math.max(0, episodeNumber);
            this.type = type != null ? type.trim() : "";
            this.moviehash = moviehash != null ? moviehash.trim() : "";
            this.languages = (languages != null && !languages.trim().isEmpty()) ? languages.trim() : "ar,en";
        }

        @NonNull
        public String shortEpisodeCode() {
            if (seasonNumber > 0 && episodeNumber > 0) {
                return String.format(Locale.US, "S%02dE%02d", seasonNumber, episodeNumber);
            }
            if (episodeNumber > 0) {
                return "E" + episodeNumber;
            }
            return "";
        }
    }

    public static final class SubtitleItem {
        public final long fileId;
        @NonNull
        public final String release;
        @NonNull
        public final String fileName;
        @NonNull
        public final String language;
        public final int downloadCount;
        public final double ratings;
        public final boolean fromTrusted;
        public final boolean aiTranslated;
        public final boolean machineTranslated;
        public final boolean moviehashMatch;
        public final boolean hearingImpaired;
        public final double fps;

        public SubtitleItem(long fileId,
                            @NonNull String release,
                            @NonNull String language,
                            int downloadCount,
                            double ratings,
                            boolean fromTrusted,
                            boolean aiTranslated,
                            boolean machineTranslated,
                            boolean moviehashMatch,
                            boolean hearingImpaired,
                            double fps) {
            this(fileId, release, "", language, downloadCount, ratings,
                    fromTrusted, aiTranslated, machineTranslated, moviehashMatch, hearingImpaired, fps);
        }

        public SubtitleItem(long fileId,
                            @NonNull String release,
                            @Nullable String fileName,
                            @NonNull String language,
                            int downloadCount,
                            double ratings,
                            boolean fromTrusted,
                            boolean aiTranslated,
                            boolean machineTranslated,
                            boolean moviehashMatch,
                            boolean hearingImpaired,
                            double fps) {
            this.fileId = fileId;
            this.release = release;
            this.fileName = fileName != null ? fileName.trim() : "";
            this.language = language;
            this.downloadCount = Math.max(0, downloadCount);
            this.ratings = ratings;
            this.fromTrusted = fromTrusted;
            this.aiTranslated = aiTranslated;
            this.machineTranslated = machineTranslated;
            this.moviehashMatch = moviehashMatch;
            this.hearingImpaired = hearingImpaired;
            this.fps = fps;
        }
    }

    public static final class LoginResult {
        @NonNull
        public final String token;
        @NonNull
        public final String baseUrl;
        public final int allowedDownloads;
        public final boolean isVip;

        public LoginResult(@NonNull String token,
                           @NonNull String baseUrl,
                           int allowedDownloads,
                           boolean isVip) {
            this.token = token;
            this.baseUrl = baseUrl;
            this.allowedDownloads = allowedDownloads;
            this.isVip = isVip;
        }
    }

    public interface LoginCallback {
        void onSuccess(@NonNull LoginResult result);

        void onError(@NonNull String message);
    }

    private static final String DEFAULT_BASE_URL = "https://api.opensubtitles.com";
    private static final int HASH_CHUNK_SIZE = 65536;
    private static final long MIN_HASH_FILE_SIZE = 131072L;
    private static final int MAX_RANKED_RESULTS = 20;

    private static final Pattern EXT_STRIP = Pattern.compile(
            "(?i)\\.(mp4|mkv|avi|mov|flv|wmv|ts|m3u8|webm|m4v)(\\?.*)?$"
    );
    private static final Pattern QUALITY_STRIP = Pattern.compile(
            "(?i)\\b(2160p|1080p|720p|480p|360p|4k|uhd|fhd|hdrip|hdcam|web[-._ ]?dl|webrip|web|bluray|blu[-._ ]?ray|bdrip|brrip|dvdrip|hdtv|x264|x265|hevc|h264|h265|avc|aac|ac3|eac3|dts|ddp\\d?(?:\\.\\d)?|atmos|truehd|proper|repack|multi|subs?|subtitles?|ar[-._ ]?subs?)\\b"
    );

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();

    private final Host host;

    public AutoSubtitleController(@NonNull Host host) {
        this.host = host;
    }

    @NonNull
    private static String userAgent() {
        String v = BuildConfig.VERSION_NAME;
        return "MyPlyr v" + (v != null && !v.isEmpty() ? v : "7.18");
    }

    // =========================================================================
    // دوال مساعدة نقية (قابلة للاختبار)
    // =========================================================================

    @NonNull
    public static String normalizeBaseUrl(@Nullable String rawBaseUrl) {
        if (rawBaseUrl == null) return DEFAULT_BASE_URL;
        String s = rawBaseUrl.trim();
        if (s.isEmpty()) return DEFAULT_BASE_URL;
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = "https://" + s;
        }
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        if (s.endsWith("/api/v1")) {
            s = s.substring(0, s.length() - "/api/v1".length());
            while (s.endsWith("/")) {
                s = s.substring(0, s.length() - 1);
            }
        }
        return s.isEmpty() ? DEFAULT_BASE_URL : s;
    }

    @NonNull
    public static SearchQuery buildSearchQuery(@Nullable EpisodeTitleHelper.EpisodeDisplay ep,
                                               @Nullable String rawTitle,
                                               @Nullable String moviehash) {
        EpisodeTitleHelper.EpisodeDisplay resolved = (ep != null && ep.isEpisode)
                ? ep
                : EpisodeTitleHelper.resolve(rawTitle, null, null, null);

        if (resolved != null && resolved.isEpisode) {
            String baseSeries = !resolved.seriesName.isEmpty()
                    ? resolved.seriesName
                    : (!resolved.rawTitle.isEmpty() ? resolved.rawTitle : (rawTitle != null ? rawTitle : ""));
            String cleanSeries = cleanQueryText(baseSeries);
            return new SearchQuery(
                    cleanSeries,
                    resolved.seasonNum,
                    resolved.episodeNum,
                    "episode",
                    moviehash,
                    "ar,en"
            );
        }

        String raw = rawTitle != null ? rawTitle : "";
        String noExt = EXT_STRIP.matcher(raw).replaceAll("").trim();
        String stripped = EpisodeTitleHelper.stripIptvNoise(noExt);
        if (stripped.isEmpty()) stripped = noExt;
        String clean = cleanQueryText(stripped);
        return new SearchQuery(clean, 0, 0, "", moviehash, "ar,en");
    }

    @NonNull
    private static String cleanQueryText(@Nullable String text) {
        if (text == null) return "";
        String s = EXT_STRIP.matcher(text.trim()).replaceAll("").trim();
        s = EpisodeTitleHelper.stripIptvNoise(s);
        // تحويل النقاط والشرطات السفلية في أسماء الأفلام إلى مسافات (مثل Inception.2010.1080p)
        if (s.indexOf('.') >= 0 || s.indexOf('_') >= 0) {
            s = s.replace('.', ' ').replace('_', ' ');
        }
        s = QUALITY_STRIP.matcher(s).replaceAll(" ");
        s = s.replaceAll("\\[[^\\]]{0,24}\\]", " ");
        s = s.replaceAll("\\(\\s*\\)", " ");
        s = s.replaceAll("^[\\s\\-_–—:|]+|[\\s\\-_–—:|]+$", "");
        return s.replaceAll("\\s+", " ").trim();
    }

    @NonNull
    public static String buildSearchUrl(@Nullable String baseUrl, @NonNull SearchQuery q) {
        String base = normalizeBaseUrl(baseUrl);
        StringBuilder sb = new StringBuilder(base).append("/api/v1/subtitles?");
        sb.append("languages=").append(urlEncode(q.languages));
        sb.append("&order_by=download_count&order_direction=desc");
        if (!q.query.isEmpty()) {
            sb.append("&query=").append(urlEncode(q.query));
        }
        if (q.seasonNumber > 0) {
            sb.append("&season_number=").append(q.seasonNumber);
        }
        if (q.episodeNumber > 0) {
            sb.append("&episode_number=").append(q.episodeNumber);
        }
        if (!q.type.isEmpty()) {
            sb.append("&type=").append(urlEncode(q.type));
        }
        if (!q.moviehash.isEmpty()) {
            sb.append("&moviehash=").append(urlEncode(q.moviehash));
        }
        return sb.toString();
    }

    @NonNull
    public static String computeMovieHash(@Nullable File file) {
        if (file == null || !file.exists() || !file.isFile()) return "";
        long size = file.length();
        if (size < MIN_HASH_FILE_SIZE) return "";
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long hash = size;
            byte[] buf = new byte[HASH_CHUNK_SIZE];

            raf.seek(0L);
            raf.readFully(buf);
            hash += sumChunkLittleEndian(buf);

            raf.seek(size - HASH_CHUNK_SIZE);
            raf.readFully(buf);
            hash += sumChunkLittleEndian(buf);

            return String.format(Locale.US, "%016x", hash);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static long sumChunkLittleEndian(byte[] buf) {
        ByteBuffer bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);
        long sum = 0L;
        int longs = buf.length / 8;
        for (int i = 0; i < longs; i++) {
            sum += bb.getLong();
        }
        return sum;
    }

    @NonNull
    public static List<SubtitleItem> parseAndRankResults(@Nullable JSONArray data) {
        List<SubtitleItem> list = new ArrayList<>();
        if (data == null || data.length() == 0) return list;

        for (int i = 0; i < data.length(); i++) {
            JSONObject item = data.optJSONObject(i);
            if (item == null) continue;
            JSONObject attrs = item.optJSONObject("attributes");
            if (attrs == null) continue;

            String release = attrs.optString("release", "").trim();
            String lang = attrs.optString("language", "").trim().toLowerCase(Locale.US);
            int downloadCount = attrs.optInt("download_count", 0);
            double ratings = attrs.optDouble("ratings", 0.0);
            boolean fromTrusted = attrs.optBoolean("from_trusted", false);
            boolean aiTranslated = attrs.optBoolean("ai_translated", false);
            boolean machineTranslated = attrs.optBoolean("machine_translated", false);
            boolean moviehashMatch = attrs.optBoolean("moviehash_match", false);
            boolean hearingImpaired = attrs.optBoolean("hearing_impaired", false);
            double fps = attrs.optDouble("fps", 0.0);

            long fileId = -1L;
            String fileName = "";
            JSONArray files = attrs.optJSONArray("files");
            if (files != null && files.length() > 0) {
                JSONObject fileObj = files.optJSONObject(0);
                if (fileObj != null) {
                    fileId = fileObj.optLong("file_id", -1L);
                    fileName = fileObj.optString("file_name", "").trim();
                }
            }
            if (fileId <= 0L) continue;

            if (release.isEmpty()) {
                release = !fileName.isEmpty() ? fileName : ("Subtitle #" + (list.size() + 1));
            }
            list.add(new SubtitleItem(
                    fileId,
                    release,
                    fileName,
                    lang,
                    downloadCount,
                    ratings,
                    fromTrusted,
                    aiTranslated,
                    machineTranslated,
                    moviehashMatch,
                    hearingImpaired,
                    fps
            ));
        }

        list.sort((a, b) -> {
            int arCmp = Boolean.compare("ar".equalsIgnoreCase(b.language), "ar".equalsIgnoreCase(a.language));
            if (arCmp != 0) return arCmp;

            int hashCmp = Boolean.compare(b.moviehashMatch, a.moviehashMatch);
            if (hashCmp != 0) return hashCmp;

            boolean aHuman = !a.aiTranslated && !a.machineTranslated;
            boolean bHuman = !b.aiTranslated && !b.machineTranslated;
            int humanCmp = Boolean.compare(bHuman, aHuman);
            if (humanCmp != 0) return humanCmp;

            int trustedCmp = Boolean.compare(b.fromTrusted, a.fromTrusted);
            if (trustedCmp != 0) return trustedCmp;

            int dlCmp = Integer.compare(b.downloadCount, a.downloadCount);
            if (dlCmp != 0) return dlCmp;

            return Double.compare(b.ratings, a.ratings);
        });

        if (list.size() > MAX_RANKED_RESULTS) {
            return new ArrayList<>(list.subList(0, MAX_RANKED_RESULTS));
        }
        return list;
    }

    @NonNull
    public static String formatItemLabel(@NonNull SubtitleItem item) {
        String langTag = "ar".equalsIgnoreCase(item.language)
                ? T.tr("[عربي]", "[Arabic]")
                : ("[" + (item.language.isEmpty() ? "SUB" : item.language.toUpperCase(Locale.US)) + "]");

        StringBuilder badges = new StringBuilder();
        if (item.moviehashMatch) badges.append(" 🎯");
        if (item.fromTrusted) badges.append(" ✅");
        if (item.aiTranslated || item.machineTranslated) badges.append(" 🤖");
        if (item.hearingImpaired) badges.append(" 🦻");

        StringBuilder sb = new StringBuilder();
        sb.append(langTag).append(badges).append(' ').append(item.release);
        if (item.fps > 0.0 && !Double.isNaN(item.fps) && !Double.isInfinite(item.fps)) {
            sb.append(" · ").append(formatFps(item.fps));
        }
        if (item.downloadCount > 0) {
            sb.append(" · ⬇ ")
                    .append(NumberFormat.getIntegerInstance(Locale.US).format(item.downloadCount));
        }
        return sb.toString();
    }

    @NonNull
    static String formatFps(double fps) {
        if (Math.abs(fps - Math.rint(fps)) < 0.0005) {
            return String.format(Locale.US, "%dfps", Math.round(fps));
        }
        String raw = String.format(Locale.US, "%.3f", fps);
        while (raw.indexOf('.') >= 0 && (raw.endsWith("0") || raw.endsWith("."))) {
            raw = raw.substring(0, raw.length() - 1);
        }
        return raw + "fps";
    }

    @NonNull
    static String resolveSubtitleExtension(@Nullable String itemFileName,
                                           @Nullable String responseFileName,
                                           @Nullable String downloadLink,
                                           @Nullable String decodedContent) {
        String[] candidates = new String[]{responseFileName, itemFileName, stripQueryAndFragment(downloadLink)};
        for (String c : candidates) {
            if (c == null || c.trim().isEmpty()) continue;
            String lower = c.trim().toLowerCase(Locale.US);
            if (lower.endsWith(".ass")) return ".ass";
            if (lower.endsWith(".ssa")) return ".ssa";
            if (lower.endsWith(".vtt") || lower.endsWith(".webvtt")) return ".vtt";
            if (lower.endsWith(".srt")) return ".srt";
        }
        if (SubtitleTextUtil.isAssContent(decodedContent)) {
            return ".ass";
        }
        if (decodedContent != null && decodedContent.trim().startsWith("WEBVTT")) {
            return ".vtt";
        }
        return ".srt";
    }

    @NonNull
    private static String stripQueryAndFragment(@Nullable String url) {
        if (url == null) return "";
        int q = url.indexOf('?');
        int h = url.indexOf('#');
        int cut = -1;
        if (q >= 0 && h >= 0) cut = Math.min(q, h);
        else if (q >= 0) cut = q;
        else if (h >= 0) cut = h;
        return cut >= 0 ? url.substring(0, cut) : url;
    }

    // =========================================================================
    // تسجيل الدخول بحساب OpenSubtitles
    // =========================================================================

    public static void login(@NonNull Context ctx,
                             @NonNull String apiKey,
                             @NonNull String username,
                             @NonNull String password,
                             @NonNull LoginCallback cb) {
        final String key = apiKey.trim();
        final String user = username.trim();
        final String pass = password;
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

        if (key.isEmpty()) {
            main.post(() -> cb.onError(T.tr("أدخل مفتاح OpenSubtitles API أولاً", "Enter the OpenSubtitles API key first")));
            return;
        }
        if (user.isEmpty() || pass.isEmpty()) {
            main.post(() -> cb.onError(T.tr("أدخل اسم المستخدم وكلمة المرور", "Enter the username and password")));
            return;
        }

        EXECUTOR.execute(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(DEFAULT_BASE_URL + "/api/v1/login").openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("Api-Key", key);
                conn.setRequestProperty("User-Agent", userAgent());
                conn.setRequestProperty("Accept", "application/json");
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setDoOutput(true);

                JSONObject payload = new JSONObject();
                payload.put("username", user);
                payload.put("password", pass);
                try (java.io.OutputStream os = conn.getOutputStream()) {
                    os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
                    os.flush();
                }

                int code = conn.getResponseCode();
                String body = readStreamSafe(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
                if (code == 401) {
                    main.post(() -> cb.onError(T.tr("اسم المستخدم أو كلمة المرور غير صحيحة", "Incorrect username or password")));
                    return;
                }
                if (code < 200 || code >= 300) {
                    String errMsg = extractApiErrorMessage(body);
                    main.post(() -> cb.onError(errMsg.isEmpty() ? (T.tr("فشل تسجيل الدخول (", "Login failed (") + code + ")") : errMsg));
                    return;
                }

                JSONObject json = new JSONObject(body);
                String token = json.optString("token", "").trim();
                if (token.isEmpty()) {
                    main.post(() -> cb.onError(T.tr("لم يُرجع الخادم رمز المصادقة", "The server did not return an auth token")));
                    return;
                }
                String baseUrl = normalizeBaseUrl(json.optString("base_url", ""));
                JSONObject userObj = json.optJSONObject("user");
                int allowed = userObj != null ? userObj.optInt("allowed_downloads", 20) : 20;
                boolean vip = userObj != null && userObj.optBoolean("vip", false);

                LoginResult result = new LoginResult(token, baseUrl, allowed, vip);
                main.post(() -> cb.onSuccess(result));
            } catch (Exception e) {
                main.post(() -> cb.onError(T.tr("تعذر الاتصال بـ OpenSubtitles: ", "Could not connect to OpenSubtitles: ") + e.getMessage()));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    @Nullable
    private static LoginResult loginSync(@NonNull String apiKey,
                                         @NonNull String username,
                                         @NonNull String password) {
        if (apiKey.trim().isEmpty() || username.trim().isEmpty() || password.isEmpty()) return null;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(DEFAULT_BASE_URL + "/api/v1/login").openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(12000);
            conn.setRequestProperty("Api-Key", apiKey.trim());
            conn.setRequestProperty("User-Agent", userAgent());
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setDoOutput(true);

            JSONObject payload = new JSONObject();
            payload.put("username", username.trim());
            payload.put("password", password);
            try (java.io.OutputStream os = conn.getOutputStream()) {
                os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
                os.flush();
            }
            if (conn.getResponseCode() != 200) return null;
            JSONObject json = new JSONObject(readStreamSafe(conn.getInputStream()));
            String token = json.optString("token", "").trim();
            if (token.isEmpty()) return null;
            String baseUrl = normalizeBaseUrl(json.optString("base_url", ""));
            JSONObject userObj = json.optJSONObject("user");
            int allowed = userObj != null ? userObj.optInt("allowed_downloads", 20) : 20;
            boolean vip = userObj != null && userObj.optBoolean("vip", false);
            return new LoginResult(token, baseUrl, allowed, vip);
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // =========================================================================
    // البحث والتحميل (تفاعلي وصامت)
    // =========================================================================

    public void search(@NonNull String apiKey) {
        final String key = apiKey.trim();
        if (key.isEmpty()) {
            showNoKeyDialog();
            return;
        }

        final EpisodeTitleHelper.EpisodeDisplay ep = host.currentEpisodeDisplay();
        final String rawTitle = host.currentTitle();
        final String mediaUrl = host.currentMediaUrl();

        SearchQuery initial = buildSearchQuery(ep, rawTitle, "");
        if (initial.query.isEmpty() && !EmbeddedSubtitleExtractor.isLocalMediaUrl(mediaUrl)) {
            showNoResultsDialog(initial);
            return;
        }

        runSearchAsync(key, ep, rawTitle, mediaUrl, null, false);
    }

    public void searchWithCustomQuery(@NonNull String apiKey, @NonNull String customText) {
        final String key = apiKey.trim();
        if (key.isEmpty()) {
            showNoKeyDialog();
            return;
        }
        final String trimmed = customText.trim();
        if (trimmed.isEmpty()) {
            toast(R.string.subtitle_auto_error);
            return;
        }
        runSearchAsync(key, null, trimmed, host.currentMediaUrl(), trimmed, false);
    }

    /**
     * يحاول جلب أفضل ترجمة عربية بصمت عند بدء الحلقة (عند تفعيل الخيار بالإعدادات).
     */
    public void autoLoadArabic(@NonNull String apiKey) {
        final String key = apiKey.trim();
        if (key.isEmpty()) return;

        final SettingsStore settings = new SettingsStore(host.hostContext());
        if (settings.getOpenSubsRemaining() == 0) {
            return;
        }

        final EpisodeTitleHelper.EpisodeDisplay ep = host.currentEpisodeDisplay();
        final String rawTitle = host.currentTitle();
        final String mediaUrl = host.currentMediaUrl();
        runSearchAsync(key, ep, rawTitle, mediaUrl, null, true);
    }

    private void runSearchAsync(@NonNull String apiKey,
                                @Nullable EpisodeTitleHelper.EpisodeDisplay ep,
                                @Nullable String rawTitle,
                                @Nullable String mediaUrl,
                                @Nullable String manualQueryText,
                                boolean silentAutoMode) {
        if (!silentAutoMode) {
            host.setLoading(true, host.hostContext().getString(R.string.subtitle_auto_searching));
        }

        EXECUTOR.execute(() -> {
            try {
                SettingsStore settings = new SettingsStore(host.hostContext());
                File localFile = EmbeddedSubtitleExtractor.resolveLocalMediaFile(mediaUrl);
                String hash = localFile != null ? computeMovieHash(localFile) : "";

                SearchQuery query;
                if (manualQueryText != null) {
                    EpisodeTitleHelper.EpisodeDisplay parsedManual = EpisodeTitleHelper.resolve(manualQueryText, null, null, null);
                    if (parsedManual.isEpisode && parsedManual.seasonNum > 0 && parsedManual.episodeNum > 0
                            && !parsedManual.seriesName.isEmpty()) {
                        query = new SearchQuery(
                                cleanQueryText(parsedManual.seriesName),
                                parsedManual.seasonNum,
                                parsedManual.episodeNum,
                                "",
                                hash,
                                "ar,en"
                        );
                    } else {
                        query = new SearchQuery(manualQueryText, 0, 0, "", hash, "ar,en");
                    }
                } else {
                    query = buildSearchQuery(ep, rawTitle, hash);
                }

                if (query.query.isEmpty() && query.moviehash.isEmpty()) {
                    if (!silentAutoMode) {
                        ui(() -> {
                            host.setLoading(false, null);
                            if (host.isHostAlive()) showNoResultsDialog(query);
                        });
                    }
                    return;
                }

                SearchOutcome outcome = executeSearchRequest(settings, apiKey, query);
                if (outcome.authFailed) {
                    if (!silentAutoMode) {
                        ui(() -> {
                            host.setLoading(false, null);
                            toastLong(R.string.subtitle_auto_invalid_key);
                        });
                    }
                    return;
                }
                if (outcome.rateLimited) {
                    if (!silentAutoMode) {
                        ui(() -> {
                            if (!host.isHostAlive()) return;
                            host.setLoading(false, null);
                            Toast.makeText(host.hostContext(),
                                    R.string.subtitle_auto_rate_limited, Toast.LENGTH_LONG).show();
                        });
                    }
                    return;
                }

                List<SubtitleItem> ranked = outcome.items;
                // إن كان البحث بنوع الحلقة ولم يرجع نتائج، نحاول مرة واحدة بصيغة نصية مبسطة S01E05
                if ((ranked == null || ranked.isEmpty()) && !outcome.httpError && query.seasonNumber > 0) {
                    String shortCode = query.shortEpisodeCode();
                    String fallbackQ = !shortCode.isEmpty() ? (query.query + " " + shortCode).trim() : query.query;
                    SearchQuery fallback = new SearchQuery(fallbackQ, 0, 0, "", hash, "ar,en");
                    SearchOutcome outcome2 = executeSearchRequest(settings, apiKey, fallback);
                    if (!outcome2.authFailed && !outcome2.rateLimited && outcome2.items != null && !outcome2.items.isEmpty()) {
                        ranked = outcome2.items;
                    }
                }

                if (outcome.httpError && (ranked == null || ranked.isEmpty())) {
                    if (!silentAutoMode) {
                        ui(() -> host.setLoading(false, null));
                        fail();
                    }
                    return;
                }

                if (ranked == null || ranked.isEmpty()) {
                    if (!silentAutoMode) {
                        ui(() -> {
                            host.setLoading(false, null);
                            if (host.isHostAlive()) showNoResultsDialog(query);
                        });
                    }
                    return;
                }

                if (silentAutoMode) {
                    SubtitleItem top = ranked.get(0);
                    if ("ar".equalsIgnoreCase(top.language)) {
                        downloadSync(settings, top.fileId, top.release, top.fileName, apiKey, false, true);
                    }
                    return;
                }

                final List<SubtitleItem> finalItems = ranked;
                ui(() -> {
                    host.setLoading(false, null);
                    if (!host.isHostAlive()) return;
                    showPicker(apiKey, query, finalItems);
                });
            } catch (Exception e) {
                if (!silentAutoMode) {
                    ui(() -> {
                        host.setLoading(false, null);
                        toast(R.string.subtitle_auto_error);
                    });
                }
            }
        });
    }

    private static final class SearchOutcome {
        List<SubtitleItem> items;
        boolean authFailed;
        boolean rateLimited;
        boolean httpError;
    }

    @NonNull
    private SearchOutcome executeSearchRequest(@NonNull SettingsStore settings,
                                               @NonNull String apiKey,
                                               @NonNull SearchQuery query) throws Exception {
        SearchOutcome out = new SearchOutcome();
        String baseUrl = normalizeBaseUrl(settings.getOpenSubsBaseUrl());
        String token = settings.getOpenSubsToken();

        int code = performGetSearch(baseUrl, apiKey, token, query, out);
        if (code == 401 && !token.isEmpty()) {
            // محاولة تجديد التوكن أو المحاولة بدون توكن منتهي
            LoginResult refreshed = loginSync(apiKey, settings.getOpenSubsUsername(), settings.getOpenSubsPassword());
            if (refreshed != null) {
                settings.setOpenSubsToken(refreshed.token);
                settings.setOpenSubsBaseUrl(refreshed.baseUrl);
                settings.setOpenSubsVip(refreshed.isVip);
                code = performGetSearch(refreshed.baseUrl, apiKey, refreshed.token, query, out);
            } else {
                settings.setOpenSubsToken("");
                code = performGetSearch(DEFAULT_BASE_URL, apiKey, "", query, out);
            }
        }

        if (code == 401) {
            out.authFailed = true;
        } else if (code == 429) {
            out.rateLimited = true;
        } else if (code != 200) {
            out.httpError = true;
        }
        return out;
    }

    private int performGetSearch(@NonNull String baseUrl,
                                 @NonNull String apiKey,
                                 @NonNull String token,
                                 @NonNull SearchQuery query,
                                 @NonNull SearchOutcome out) throws Exception {
        HttpURLConnection conn = null;
        try {
            String endpoint = buildSearchUrl(baseUrl, query);
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("Api-Key", apiKey);
            conn.setRequestProperty("User-Agent", userAgent());
            conn.setRequestProperty("Accept", "application/json");
            if (!token.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + token);
            }
            conn.setInstanceFollowRedirects(true);

            int code = conn.getResponseCode();
            if (code == 200) {
                String body = readStreamSafe(conn.getInputStream());
                JSONObject root = new JSONObject(body);
                JSONArray data = root.optJSONArray("data");
                out.items = parseAndRankResults(data);
            }
            return code;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void download(long fileId,
                          @NonNull String releaseName,
                          @NonNull String itemFileName,
                          @NonNull String apiKey,
                          boolean translateAfterDownload) {
        host.setLoading(true, host.hostContext().getString(R.string.subtitle_auto_download));
        EXECUTOR.execute(() -> {
            SettingsStore settings = new SettingsStore(host.hostContext());
            downloadSync(settings, fileId, releaseName, itemFileName, apiKey, translateAfterDownload, false);
        });
    }

    private void downloadSync(@NonNull SettingsStore settings,
                              long fileId,
                              @NonNull String releaseName,
                              @NonNull String itemFileName,
                              @NonNull String apiKey,
                              boolean translateAfterDownload,
                              boolean silentAutoMode) {
        try {
            String baseUrl = normalizeBaseUrl(settings.getOpenSubsBaseUrl());
            String token = settings.getOpenSubsToken();

            DownloadResponse res = performPostDownload(baseUrl, apiKey, token, fileId);
            if (res.code == 401 && !token.isEmpty()) {
                LoginResult refreshed = loginSync(apiKey, settings.getOpenSubsUsername(), settings.getOpenSubsPassword());
                if (refreshed != null) {
                    settings.setOpenSubsToken(refreshed.token);
                    settings.setOpenSubsBaseUrl(refreshed.baseUrl);
                    settings.setOpenSubsVip(refreshed.isVip);
                    res = performPostDownload(refreshed.baseUrl, apiKey, refreshed.token, fileId);
                } else {
                    settings.setOpenSubsToken("");
                    res = performPostDownload(DEFAULT_BASE_URL, apiKey, "", fileId);
                }
            }

            if (res.code == 401) {
                if (!silentAutoMode) {
                    ui(() -> {
                        host.setLoading(false, null);
                        toastLong(R.string.subtitle_auto_invalid_key);
                    });
                }
                return;
            }

            if (res.code == 406) {
                String resetTime = "";
                try {
                    if (!res.body.isEmpty()) {
                        JSONObject errJson = new JSONObject(res.body);
                        resetTime = errJson.optString("reset_time", "");
                    }
                } catch (Throwable ignored) {
                }
                settings.setOpenSubsQuota(0, settings.getOpenSubsAllowed(), resetTime);
                if (!silentAutoMode) {
                    final String finalReset = resetTime;
                    ui(() -> {
                        host.setLoading(false, null);
                        if (host.isHostAlive()) showQuotaExceededDialog(settings, finalReset);
                    });
                }
                return;
            }

            if (res.code == 429) {
                if (!silentAutoMode) {
                    ui(() -> {
                        if (!host.isHostAlive()) return;
                        host.setLoading(false, null);
                        Toast.makeText(host.hostContext(),
                                R.string.subtitle_auto_rate_limited, Toast.LENGTH_LONG).show();
                    });
                }
                return;
            }

            if (res.code != 200 || res.body.isEmpty()) {
                if (!silentAutoMode) {
                    ui(() -> host.setLoading(false, null));
                    fail();
                }
                return;
            }

            JSONObject resp = new JSONObject(res.body);
            String link = resp.optString("link", "").trim();
            String respFileName = resp.optString("file_name", "").trim();
            int remaining = resp.optInt("remaining", -1);
            int requests = resp.optInt("requests", -1);
            String resetTime = resp.optString("reset_time", "");
            int allowed = (remaining >= 0 && requests >= 0) ? (remaining + requests) : settings.getOpenSubsAllowed();
            if (remaining >= 0) {
                settings.setOpenSubsQuota(remaining, allowed, resetTime);
            }

            if (link.isEmpty()) {
                if (!silentAutoMode) {
                    ui(() -> {
                        host.setLoading(false, null);
                        toast(R.string.subtitle_auto_error);
                    });
                }
                return;
            }

            File subFile = downloadSubtitleFile(link, itemFileName, respFileName);
            boolean isAss = SubtitleTextUtil.isAssName(subFile.getName());
            String effectiveReleaseName = releaseName;
            if (isAss && !SubtitleTextUtil.isAssName(effectiveReleaseName)) {
                effectiveReleaseName = effectiveReleaseName + ".ass";
            }

            if (translateAfterDownload && !isAss) {
                final String finalReleaseForAi = effectiveReleaseName;
                ui(() -> {
                    host.setLoading(false, null);
                    if (!host.isHostAlive()) return;
                    host.onSubtitleReadyForAiTranslation(subFile, finalReleaseForAi);
                });
                return;
            }

            final File vttFile = isAss
                    ? null
                    : convertSrtToWebVtt(subFile, host.hostContext().getCacheDir(), host.entryId());
            if (!isAss && (vttFile == null || !vttFile.exists())) {
                if (!silentAutoMode) {
                    ui(() -> {
                        host.setLoading(false, null);
                        toast(R.string.subtitle_auto_error);
                    });
                }
                return;
            }

            final int finalRemaining = remaining;
            final String finalReleaseName = effectiveReleaseName;
            ui(() -> {
                host.setLoading(false, null);
                if (!host.isHostAlive()) return;
                host.onSubtitleApplied(subFile, vttFile, finalReleaseName);
                if (silentAutoMode) {
                    Toast.makeText(host.hostContext(),
                            R.string.subtitle_autoload_applied, Toast.LENGTH_SHORT).show();
                } else if (finalRemaining >= 0) {
                    Toast.makeText(host.hostContext(),
                            host.hostContext().getString(R.string.subtitle_auto_done_quota, finalRemaining),
                            Toast.LENGTH_SHORT).show();
                } else {
                    toast(R.string.subtitle_auto_done);
                }
            });
        } catch (Exception e) {
            if (!silentAutoMode) {
                ui(() -> {
                    host.setLoading(false, null);
                    toast(R.string.subtitle_auto_error);
                });
            }
        }
    }

    private static final class DownloadResponse {
        final int code;
        @NonNull
        final String body;

        DownloadResponse(int code, @NonNull String body) {
            this.code = code;
            this.body = body;
        }
    }

    @NonNull
    private DownloadResponse performPostDownload(@NonNull String baseUrl,
                                                 @NonNull String apiKey,
                                                 @NonNull String token,
                                                 long fileId) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(normalizeBaseUrl(baseUrl) + "/api/v1/download").openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("Api-Key", apiKey);
            conn.setRequestProperty("User-Agent", userAgent());
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            if (!token.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + token);
            }
            conn.setDoOutput(true);

            String jsonBody = "{\"file_id\":" + fileId + "}";
            try (java.io.OutputStream os = conn.getOutputStream()) {
                os.write(jsonBody.getBytes(StandardCharsets.UTF_8));
                os.flush();
            }

            int code = conn.getResponseCode();
            String body = readStreamSafe(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
            return new DownloadResponse(code, body);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    @NonNull
    private File downloadSubtitleFile(@NonNull String link,
                                      @Nullable String itemFileName,
                                      @Nullable String responseFileName) throws Exception {
        HttpURLConnection fileConn = null;
        try {
            fileConn = (HttpURLConnection) new URL(link).openConnection();
            fileConn.setRequestMethod("GET");
            fileConn.setConnectTimeout(15000);
            fileConn.setReadTimeout(15000);
            fileConn.setRequestProperty("User-Agent", userAgent());
            fileConn.setInstanceFollowRedirects(true);

            byte[] rawBytes;
            try (InputStream in = fileConn.getInputStream()) {
                rawBytes = SubtitleTextUtil.readAll(in);
            }
            if (rawBytes.length == 0) {
                throw new java.io.IOException("Empty subtitle payload");
            }
            String decodedSample = SubtitleTextUtil.decode(rawBytes);
            String ext = resolveSubtitleExtension(itemFileName, responseFileName, link, decodedSample);
            File outFile = new File(host.hostContext().getCacheDir(),
                    "subs_" + System.currentTimeMillis() + ext);
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                fos.write(rawBytes);
                fos.flush();
            }
            return outFile;
        } finally {
            if (fileConn != null) fileConn.disconnect();
        }
    }

    // =========================================================================
    // حوارات الاختيار وتعديل البحث والحصة
    // =========================================================================

    private void showPicker(@NonNull String apiKey,
                            @NonNull SearchQuery query,
                            @NonNull List<SubtitleItem> items) {
        Context ctx = host.hostContext();
        String[] labels = new String[items.size()];
        for (int i = 0; i < items.size(); i++) {
            labels[i] = formatItemLabel(items.get(i));
        }

        StringBuilder title = new StringBuilder();
        String qDisplay = query.query;
        String code = query.shortEpisodeCode();
        if (!qDisplay.isEmpty() && !code.isEmpty()) {
            title.append(qDisplay).append(' ').append(code);
        } else if (!qDisplay.isEmpty()) {
            title.append(qDisplay);
        } else {
            title.append(ctx.getString(R.string.subtitle_auto_search_title));
        }
        int remaining = new SettingsStore(ctx).getOpenSubsRemaining();
        if (remaining >= 0) {
            title.append(" (").append(ctx.getString(R.string.subtitle_auto_remaining_short, remaining)).append(')');
        }

        new MaterialAlertDialogBuilder(ctx)
                .setTitle(title.toString())
                .setItems(labels, (dialog, which) -> {
                    SubtitleItem selected = items.get(which);
                    onItemChosen(apiKey, selected);
                })
                .setNeutralButton(R.string.subtitle_auto_edit_search, (d, w) -> showManualSearchDialog(apiKey, query))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void onItemChosen(@NonNull String apiKey, @NonNull SubtitleItem selected) {
        if (!"ar".equalsIgnoreCase(selected.language)
                && !SubtitleTextUtil.isAssName(selected.fileName)
                && host.canAiTranslate()) {
            Context ctx = host.hostContext();
            String langUpper = selected.language.isEmpty() ? "EN" : selected.language.toUpperCase(Locale.US);
            new MaterialAlertDialogBuilder(ctx)
                    .setTitle(selected.release)
                    .setMessage(ctx.getString(R.string.subtitle_auto_non_ar_prompt, langUpper))
                    .setPositiveButton(R.string.subtitle_auto_download_and_ai, (d, w) ->
                            download(selected.fileId, selected.release, selected.fileName, apiKey, true))
                    .setNeutralButton(ctx.getString(R.string.subtitle_auto_download_as_is, langUpper), (d, w) ->
                            download(selected.fileId, selected.release, selected.fileName, apiKey, false))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }
        download(selected.fileId, selected.release, selected.fileName, apiKey, false);
    }

    private void showNoResultsDialog(@NonNull SearchQuery query) {
        Context ctx = host.hostContext();
        String apiKey = new SettingsStore(ctx).getOpenSubsApiKey();
        String qText = (query.query + " " + query.shortEpisodeCode()).trim();
        new MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.subtitle_auto_search_title)
                .setMessage(ctx.getString(R.string.subtitle_auto_no_results, qText.isEmpty() ? "—" : qText))
                .setPositiveButton(R.string.subtitle_auto_edit_search, (d, w) -> showManualSearchDialog(apiKey, query))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showManualSearchDialog(@NonNull String apiKey, @NonNull SearchQuery currentQuery) {
        Context ctx = host.hostContext();
        final EditText input = new EditText(ctx);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint(R.string.subtitle_auto_manual_hint);

        String prefill = (currentQuery.query + " " + currentQuery.shortEpisodeCode()).trim();
        input.setText(prefill);
        input.setSelection(prefill.length());

        FrameLayout container = new FrameLayout(ctx);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
        );
        int margin = (int) (20 * ctx.getResources().getDisplayMetrics().density);
        params.leftMargin = margin;
        params.rightMargin = margin;
        input.setLayoutParams(params);
        container.addView(input);

        new MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.subtitle_auto_edit_search)
                .setView(container)
                .setPositiveButton(R.string.search, (dialog, which) -> {
                    String entered = input.getText() != null ? input.getText().toString().trim() : "";
                    if (!entered.isEmpty()) {
                        searchWithCustomQuery(apiKey, entered);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showQuotaExceededDialog(@NonNull SettingsStore settings, @NonNull String resetTime) {
        Context ctx = host.hostContext();
        boolean loggedIn = !settings.getOpenSubsToken().isEmpty();
        StringBuilder msg = new StringBuilder();
        msg.append(ctx.getString(R.string.subtitle_auto_quota_exceeded));
        if (!resetTime.isEmpty()) {
            msg.append("\n\n").append(ctx.getString(R.string.subtitle_auto_quota_reset, resetTime));
        }
        if (!loggedIn) {
            msg.append("\n\n").append(ctx.getString(R.string.subtitle_auto_quota_login_tip));
        }

        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.subtitle_auto_search_title)
                .setMessage(msg.toString())
                .setNegativeButton(android.R.string.ok, null);
        if (!loggedIn && ctx instanceof Activity) {
            b.setPositiveButton(R.string.settings, (d, w) ->
                    ctx.startActivity(new Intent(ctx, SettingsActivity.class)));
        }
        b.show();
    }

    private void showNoKeyDialog() {
        Context ctx = host.hostContext();
        new MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.subtitle_auto_search_title)
                .setMessage(R.string.subtitle_auto_no_key)
                .setPositiveButton(R.string.settings, (dialog, which) -> {
                    if (ctx instanceof Activity) {
                        ctx.startActivity(new Intent(ctx, SettingsActivity.class));
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // =========================================================================
    // أدوات مساعدة
    // =========================================================================

    @NonNull
    private static String urlEncode(@NonNull String val) {
        try {
            return URLEncoder.encode(val, "UTF-8");
        } catch (Exception e) {
            return val;
        }
    }

    @NonNull
    private static String readStreamSafe(@Nullable InputStream in) {
        if (in == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
        } catch (Throwable ignored) {
        }
        return sb.toString();
    }

    @NonNull
    private static String extractApiErrorMessage(@Nullable String body) {
        if (body == null || body.trim().isEmpty()) return "";
        try {
            JSONObject obj = new JSONObject(body);
            String m = obj.optString("message", "").trim();
            if (!m.isEmpty()) return m;
            return obj.optString("error", "").trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * يحوّل SRT/VTT إلى WebVTT (ويرجع null لملفات ASS/SSA حتى تُمرَّر كـ text/x-ssa مباشرة).
     */
    @Nullable
    public static File convertSrtToWebVtt(@Nullable File srtFile, @NonNull File cacheDir, long entryId) {
        if (srtFile == null || !srtFile.exists()) return null;
        if (SubtitleTextUtil.isAssName(srtFile.getName())) return null;
        try {
            String text = SubtitleTextUtil.readFile(srtFile);
            if (SubtitleTextUtil.isAssContent(text)) return null;

            File subsDir = new File(cacheDir, "subs");
            if (!subsDir.exists()) subsDir.mkdirs();
            File outFile = new File(subsDir,
                    "sub_" + (entryId > 0 ? entryId : System.currentTimeMillis()) + ".vtt");

            String vtt = SubtitleTextUtil.toWebVtt(text, 0L);
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                fos.write(vtt.getBytes(StandardCharsets.UTF_8));
                fos.flush();
            }
            return outFile;
        } catch (Exception e) {
            return null;
        }
    }

    private void fail() {
        ui(() -> {
            host.onSubtitleError("search_or_download_failed");
            if (host.isHostAlive()) {
                Toast.makeText(host.hostContext(), R.string.subtitle_auto_error, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void ui(@NonNull Runnable r) {
        final Context ctx = host.hostContext();
        if (ctx instanceof Activity) {
            ((Activity) ctx).runOnUiThread(r);
        } else {
            r.run();
        }
    }

    private void toast(int resId) {
        ui(() -> {
            if (host.isHostAlive()) {
                Toast.makeText(host.hostContext(), resId, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void toastLong(int resId) {
        ui(() -> {
            if (host.isHostAlive()) {
                Toast.makeText(host.hostContext(), resId, Toast.LENGTH_LONG).show();
            }
        });
    }
}
