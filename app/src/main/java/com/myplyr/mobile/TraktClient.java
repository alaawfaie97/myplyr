package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import com.myplyr.mobile.i18n.T;

/**
 * Optional Trakt.tv API v2 client supporting Device Code OAuth, token refresh,
 * watched movies/episodes synchronization, and marking items watched.
 */
public final class TraktClient {

    public static final String PREFS_NAME = "myplyr_trakt";
    public static final String DEFAULT_API_BASE = "https://api.trakt.tv";

    private static final String KEY_CLIENT_ID = "trakt_client_id";
    private static final String KEY_CLIENT_SECRET = "trakt_client_secret";
    private static final String KEY_ACCESS_TOKEN = "trakt_access_token";
    private static final String KEY_REFRESH_TOKEN = "trakt_refresh_token";
    private static final String KEY_EXPIRES_AT_SEC = "trakt_expires_at_sec";
    private static final String KEY_USERNAME = "trakt_username";
    private static final String KEY_WATCHED_MOVIES = "trakt_watched_movies";
    private static final String KEY_WATCHED_EPISODES = "trakt_watched_episodes";
    private static final String KEY_LAST_SYNC_MS = "trakt_last_sync_ms";

    private static final MediaType JSON_MEDIA_TYPE = MediaType.get("application/json; charset=utf-8");

    private static final OkHttpClient HTTP_CLIENT = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build();

    private static volatile TraktClient instance;

    private final SharedPreferences prefs;
    private final String apiBase;
    private final Object lock = new Object();

    @Nullable private Map<String, String> watchedMoviesCache;
    @Nullable private Map<String, String> watchedEpisodesCache;

    private TraktClient(@NonNull SharedPreferences prefs, @NonNull String apiBase) {
        this.prefs = prefs;
        String base = apiBase.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        this.apiBase = base.isEmpty() ? DEFAULT_API_BASE : base;
    }

    @NonNull
    public static TraktClient get(@NonNull Context context) {
        Context app = context.getApplicationContext();
        Context c = app != null ? app : context;
        SharedPreferences currentPrefs = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        TraktClient t = instance;
        if (t == null || t.prefs != currentPrefs) {
            synchronized (TraktClient.class) {
                t = instance;
                if (t == null || t.prefs != currentPrefs) {
                    t = new TraktClient(currentPrefs, DEFAULT_API_BASE);
                    instance = t;
                }
            }
        }
        return t;
    }

    @NonNull
    public static TraktClient createForTesting(@NonNull SharedPreferences prefs) {
        return new TraktClient(prefs, DEFAULT_API_BASE);
    }

    @VisibleForTesting
    @NonNull
    static TraktClient createForTesting(@NonNull SharedPreferences prefs, @NonNull String apiBaseUrl) {
        return new TraktClient(prefs, apiBaseUrl);
    }

    // =========================================================================
    // Result Types
    // =========================================================================

    public static final class DeviceAuthCode {
        public final boolean ok;
        @NonNull public final String deviceCode;
        @NonNull public final String userCode;
        @NonNull public final String verificationUrl;
        public final int expiresInSec;
        public final int intervalSec;
        @NonNull public final String error;

        public DeviceAuthCode(boolean ok,
                              @Nullable String deviceCode,
                              @Nullable String userCode,
                              @Nullable String verificationUrl,
                              int expiresInSec,
                              int intervalSec,
                              @Nullable String error) {
            this.ok = ok;
            this.deviceCode = StremioModels.safeStr(deviceCode);
            this.userCode = StremioModels.safeStr(userCode);
            this.verificationUrl = StremioModels.safeStr(verificationUrl);
            this.expiresInSec = Math.max(0, expiresInSec);
            this.intervalSec = Math.max(1, intervalSec);
            this.error = StremioModels.safeStr(error);
        }
    }

    public static final class TokenPollResult {
        public final boolean authorized;
        public final boolean pending;
        public final boolean expired;
        public final boolean denied;
        public final boolean slowDown;
        @NonNull public final String username;
        @NonNull public final String error;

        public TokenPollResult(boolean authorized,
                               boolean pending,
                               boolean expired,
                               boolean denied,
                               boolean slowDown,
                               @Nullable String username,
                               @Nullable String error) {
            this.authorized = authorized;
            this.pending = pending;
            this.expired = expired;
            this.denied = denied;
            this.slowDown = slowDown;
            this.username = StremioModels.safeStr(username);
            this.error = StremioModels.safeStr(error);
        }
    }

    public static final class SyncResult {
        public final boolean ok;
        public final int moviesCount;
        public final int episodesCount;
        public final long syncedAtMs;
        @NonNull public final String error;

        public SyncResult(boolean ok,
                          int moviesCount,
                          int episodesCount,
                          long syncedAtMs,
                          @Nullable String error) {
            this.ok = ok;
            this.moviesCount = Math.max(0, moviesCount);
            this.episodesCount = Math.max(0, episodesCount);
            this.syncedAtMs = Math.max(0L, syncedAtMs);
            this.error = StremioModels.safeStr(error);
        }
    }

    // =========================================================================
    // OAuth Device Code Flow
    // =========================================================================

    @NonNull
    public DeviceAuthCode startDeviceAuth(@NonNull String clientId, @Nullable String clientSecret) {
        String cleanId = StremioModels.safeStr(clientId);
        String cleanSecret = StremioModels.safeStr(clientSecret);
        if (cleanId.isEmpty()) {
            return new DeviceAuthCode(false, "", "", "", 0, 5, T.tr("أدخل Trakt Client ID", "Enter the Trakt Client ID"));
        }
        synchronized (lock) {
            prefs.edit()
                    .putString(KEY_CLIENT_ID, cleanId)
                    .putString(KEY_CLIENT_SECRET, cleanSecret)
                    .apply();
        }

        JSONObject body = new JSONObject();
        try {
            body.put("client_id", cleanId);
        } catch (JSONException ignored) {
        }

        Request req = new Request.Builder()
                .url(apiBase + "/oauth/device/code")
                .post(RequestBody.create(body.toString(), JSON_MEDIA_TYPE))
                .header("Content-Type", "application/json")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", cleanId)
                .build();

        try (Response resp = HTTP_CLIENT.newCall(req).execute()) {
            ResponseBody rb = resp.body();
            String text = rb != null ? rb.string() : "";
            if (!resp.isSuccessful()) {
                return new DeviceAuthCode(false, "", "", "", 0, 5,
                        T.tr("تعذر بدء ربط Trakt (HTTP ", "Could not start Trakt linking (HTTP ") + resp.code() + ")");
            }
            JSONObject obj = new JSONObject(text);
            String deviceCode = StremioModels.safeStr(obj.optString("device_code", ""));
            String userCode = StremioModels.safeStr(obj.optString("user_code", ""));
            String verificationUrl = StremioModels.safeStr(obj.optString("verification_url", "https://trakt.tv/activate"));
            int expiresIn = obj.optInt("expires_in", 600);
            int interval = obj.optInt("interval", 5);
            if (deviceCode.isEmpty() || userCode.isEmpty()) {
                return new DeviceAuthCode(false, "", "", "", 0, 5, T.tr("استجابة غير صالحة من Trakt", "Invalid response from Trakt"));
            }
            return new DeviceAuthCode(true, deviceCode, userCode, verificationUrl, expiresIn, interval, "");
        } catch (Throwable t) {
            return new DeviceAuthCode(false, "", "", "", 0, 5,
                    t.getMessage() != null ? t.getMessage() : T.tr("خطأ في الاتصال بـ Trakt", "Error connecting to Trakt"));
        }
    }

    @NonNull
    public TokenPollResult pollDeviceToken(@NonNull String deviceCode) {
        String code = StremioModels.safeStr(deviceCode);
        String clientId = getClientId();
        String clientSecret = getClientSecret();
        if (code.isEmpty() || clientId.isEmpty()) {
            return new TokenPollResult(false, false, false, false, false, "", T.tr("بيانات الربط ناقصة", "Linking details are incomplete"));
        }

        JSONObject body = new JSONObject();
        try {
            body.put("code", code);
            body.put("client_id", clientId);
            body.put("client_secret", clientSecret);
        } catch (JSONException ignored) {
        }

        Request req = new Request.Builder()
                .url(apiBase + "/oauth/device/token")
                .post(RequestBody.create(body.toString(), JSON_MEDIA_TYPE))
                .header("Content-Type", "application/json")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", clientId)
                .build();

        try (Response resp = HTTP_CLIENT.newCall(req).execute()) {
            int httpCode = resp.code();
            ResponseBody rb = resp.body();
            String text = rb != null ? rb.string() : "";

            if (httpCode == 400) {
                return new TokenPollResult(false, true, false, false, false, "", "");
            }
            if (httpCode == 429) {
                return new TokenPollResult(false, true, false, false, true, "", "");
            }
            if (httpCode == 410) {
                return new TokenPollResult(false, false, true, false, false, "", T.tr("انتهت صلاحية رمز التفعيل", "The activation code has expired"));
            }
            if (httpCode == 418) {
                return new TokenPollResult(false, false, false, true, false, "", T.tr("تم رفض الربط من حساب Trakt", "Linking was denied by the Trakt account"));
            }
            if (httpCode == 404) {
                return new TokenPollResult(false, false, false, false, false, "", T.tr("رمز التفعيل غير صالح", "Invalid activation code"));
            }
            if (httpCode == 409) {
                return new TokenPollResult(false, false, false, false, false, "", T.tr("تم استخدام الرمز مسبقاً", "The code has already been used"));
            }
            if (!resp.isSuccessful()) {
                return new TokenPollResult(false, false, false, false, false, "", "HTTP " + httpCode);
            }

            JSONObject obj = new JSONObject(text);
            String accessToken = StremioModels.safeStr(obj.optString("access_token", ""));
            String refreshToken = StremioModels.safeStr(obj.optString("refresh_token", ""));
            long expiresIn = obj.optLong("expires_in", 0L);
            long createdAt = obj.optLong("created_at", System.currentTimeMillis() / 1000L);
            if (accessToken.isEmpty()) {
                return new TokenPollResult(false, false, false, false, false, "", T.tr("لم يتم استلام رمز الوصول", "No access token was received"));
            }
            long expiresAtSec = expiresIn > 0L ? (createdAt + expiresIn) : 0L;

            String username = fetchUsername(clientId, accessToken);
            synchronized (lock) {
                prefs.edit()
                        .putString(KEY_ACCESS_TOKEN, accessToken)
                        .putString(KEY_REFRESH_TOKEN, refreshToken)
                        .putLong(KEY_EXPIRES_AT_SEC, expiresAtSec)
                        .putString(KEY_USERNAME, username)
                        .apply();
            }
            return new TokenPollResult(true, false, false, false, false, username, "");
        } catch (Throwable t) {
            return new TokenPollResult(false, false, false, false, false, "",
                    t.getMessage() != null ? t.getMessage() : T.tr("خطأ أثناء التحقق من التفعيل", "Error while checking activation"));
        }
    }

    @NonNull
    private String fetchUsername(@NonNull String clientId, @NonNull String accessToken) {
        Request req = new Request.Builder()
                .url(apiBase + "/users/me")
                .get()
                .header("Authorization", "Bearer " + accessToken)
                .header("trakt-api-version", "2")
                .header("trakt-api-key", clientId)
                .build();
        try (Response resp = HTTP_CLIENT.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return "";
            JSONObject obj = new JSONObject(resp.body().string());
            String u = StremioModels.safeStr(obj.optString("username", ""));
            if (!u.isEmpty()) return u;
            return StremioModels.safeStr(obj.optString("name", ""));
        } catch (Throwable ignored) {
            return "";
        }
    }

    public boolean refreshTokenIfNeeded() {
        String clientId;
        String clientSecret;
        String accessToken;
        String refreshToken;
        long expiresAtSec;
        synchronized (lock) {
            clientId = StremioModels.safeStr(prefs.getString(KEY_CLIENT_ID, ""));
            clientSecret = StremioModels.safeStr(prefs.getString(KEY_CLIENT_SECRET, ""));
            accessToken = StremioModels.safeStr(prefs.getString(KEY_ACCESS_TOKEN, ""));
            refreshToken = StremioModels.safeStr(prefs.getString(KEY_REFRESH_TOKEN, ""));
            expiresAtSec = prefs.getLong(KEY_EXPIRES_AT_SEC, 0L);
        }
        if (accessToken.isEmpty() || clientId.isEmpty()) return false;
        long nowSec = System.currentTimeMillis() / 1000L;
        if (expiresAtSec <= 0L || nowSec < expiresAtSec - 300L) {
            return true; // still valid
        }
        if (refreshToken.isEmpty()) return false;

        JSONObject body = new JSONObject();
        try {
            body.put("refresh_token", refreshToken);
            body.put("client_id", clientId);
            body.put("client_secret", clientSecret);
            body.put("redirect_uri", "urn:ietf:wg:oauth:2.0:oob");
            body.put("grant_type", "refresh_token");
        } catch (JSONException ignored) {
        }

        Request req = new Request.Builder()
                .url(apiBase + "/oauth/token")
                .post(RequestBody.create(body.toString(), JSON_MEDIA_TYPE))
                .header("Content-Type", "application/json")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", clientId)
                .build();

        try (Response resp = HTTP_CLIENT.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return false;
            JSONObject obj = new JSONObject(resp.body().string());
            String newAccess = StremioModels.safeStr(obj.optString("access_token", ""));
            String newRefresh = StremioModels.safeStr(obj.optString("refresh_token", ""));
            long expIn = obj.optLong("expires_in", 0L);
            long createdAt = obj.optLong("created_at", nowSec);
            if (newAccess.isEmpty()) return false;
            synchronized (lock) {
                prefs.edit()
                        .putString(KEY_ACCESS_TOKEN, newAccess)
                        .putString(KEY_REFRESH_TOKEN, newRefresh.isEmpty() ? refreshToken : newRefresh)
                        .putLong(KEY_EXPIRES_AT_SEC, expIn > 0L ? (createdAt + expIn) : 0L)
                        .apply();
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    // =========================================================================
    // Watched Sync & Mark Watched
    // =========================================================================

    @NonNull
    public SyncResult syncWatched() {
        if (!isConnected()) {
            return new SyncResult(false, 0, 0, 0L, T.tr("حساب Trakt غير مرتبط", "Trakt account is not connected"));
        }
        refreshTokenIfNeeded();
        String clientId = getClientId();
        String accessToken = getAccessToken();
        if (clientId.isEmpty() || accessToken.isEmpty()) {
            return new SyncResult(false, 0, 0, 0L, T.tr("حساب Trakt غير مرتبط", "Trakt account is not connected"));
        }

        try {
            String moviesJson = authedGet(apiBase + "/sync/watched/movies", clientId, accessToken);
            String showsJson = authedGet(apiBase + "/sync/watched/shows", clientId, accessToken);

            Map<String, String> movies = parseWatchedMoviesJson(moviesJson);
            Map<String, String> episodes = parseWatchedShowsJson(showsJson);
            long now = System.currentTimeMillis();

            synchronized (lock) {
                watchedMoviesCache = new LinkedHashMap<>(movies);
                watchedEpisodesCache = new LinkedHashMap<>(episodes);
                prefs.edit()
                        .putString(KEY_WATCHED_MOVIES, mapToJson(movies).toString())
                        .putString(KEY_WATCHED_EPISODES, mapToJson(episodes).toString())
                        .putLong(KEY_LAST_SYNC_MS, now)
                        .apply();
            }
            return new SyncResult(true, movies.size(), episodes.size(), now, "");
        } catch (Throwable t) {
            return new SyncResult(false, 0, 0, 0L,
                    t.getMessage() != null ? t.getMessage() : T.tr("فشل مزامنة سجل Trakt", "Failed to sync the Trakt history"));
        }
    }

    /**
     * Marks a movie or series episode as watched on Trakt and updates the local watched cache
     * immediately. Accepts either base IMDb ID ({@code "tt0903747"} + season/episode) or compound
     * Stremio ID ({@code "tt0903747:1:2"}).
     */
    public boolean markWatched(@NonNull String type,
                               @NonNull String imdbId,
                               int season,
                               int episode) {
        if (!isConnected()) return false;
        String cleanId = StremioModels.safeStr(imdbId);
        if (cleanId.isEmpty()) return false;

        String baseImdb = cleanId;
        int effSeason = season;
        int effEpisode = episode;

        if (cleanId.contains(":")) {
            String[] parts = cleanId.split(":");
            baseImdb = parts[0].trim();
            if (parts.length >= 3 && (effSeason <= 0 || effEpisode <= 0)) {
                try {
                    effSeason = Integer.parseInt(parts[1].trim());
                    effEpisode = Integer.parseInt(parts[2].trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        String normImdb = baseImdb.toLowerCase(Locale.ROOT);
        if (normImdb.isEmpty()) return false;

        boolean isSeries = "series".equalsIgnoreCase(type) || "episode".equalsIgnoreCase(type)
                || (effSeason > 0 && effEpisode > 0);
        String watchedAtIso = nowIsoUtc();

        // Update local cache immediately
        synchronized (lock) {
            ensureCachesLoadedLocked();
            if (isSeries && effEpisode > 0) {
                String epKey = normImdb + ":" + Math.max(0, effSeason) + ":" + effEpisode;
                watchedEpisodesCache.put(epKey, watchedAtIso);
                prefs.edit().putString(KEY_WATCHED_EPISODES, mapToJson(watchedEpisodesCache).toString()).apply();
            } else {
                watchedMoviesCache.put(normImdb, watchedAtIso);
                prefs.edit().putString(KEY_WATCHED_MOVIES, mapToJson(watchedMoviesCache).toString()).apply();
            }
        }

        // Send to Trakt /sync/history
        refreshTokenIfNeeded();
        String clientId = getClientId();
        String accessToken = getAccessToken();
        if (clientId.isEmpty() || accessToken.isEmpty()) return false;

        JSONObject payload = new JSONObject();
        try {
            if (isSeries && effEpisode > 0) {
                JSONObject epObj = new JSONObject();
                epObj.put("number", effEpisode);
                epObj.put("watched_at", watchedAtIso);
                JSONObject seasonObj = new JSONObject();
                seasonObj.put("number", Math.max(0, effSeason));
                seasonObj.put("episodes", new JSONArray().put(epObj));
                JSONObject showObj = new JSONObject();
                showObj.put("ids", new JSONObject().put("imdb", normImdb));
                showObj.put("seasons", new JSONArray().put(seasonObj));
                payload.put("shows", new JSONArray().put(showObj));
            } else {
                JSONObject movieObj = new JSONObject();
                movieObj.put("watched_at", watchedAtIso);
                movieObj.put("ids", new JSONObject().put("imdb", normImdb));
                payload.put("movies", new JSONArray().put(movieObj));
            }
        } catch (JSONException ignored) {
            return false;
        }

        Request req = new Request.Builder()
                .url(apiBase + "/sync/history")
                .post(RequestBody.create(payload.toString(), JSON_MEDIA_TYPE))
                .header("Authorization", "Bearer " + accessToken)
                .header("Content-Type", "application/json")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", clientId)
                .build();
        try (Response resp = HTTP_CLIENT.newCall(req).execute()) {
            return resp.isSuccessful();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Checks local Trakt watched cache in O(1):
     * - For movies: {@code isWatched("movie", "tt1375666")}
     * - For episodes: {@code isWatched("series", "tt0903747:1:2")}
     */
    public boolean isWatched(@Nullable String type, @Nullable String contentId) {
        String id = StremioModels.safeStr(contentId).toLowerCase(Locale.ROOT);
        if (id.isEmpty()) return false;
        synchronized (lock) {
            ensureCachesLoadedLocked();
            if (id.contains(":")) {
                return watchedEpisodesCache.containsKey(id);
            }
            if ("series".equalsIgnoreCase(type) || "episode".equalsIgnoreCase(type)) {
                return watchedEpisodesCache.containsKey(id);
            }
            return watchedMoviesCache.containsKey(id);
        }
    }

    // =========================================================================
    // Status, Accessors & Disconnect
    // =========================================================================

    public boolean isConnected() {
        synchronized (lock) {
            return !StremioModels.safeStr(prefs.getString(KEY_ACCESS_TOKEN, "")).isEmpty()
                    && !StremioModels.safeStr(prefs.getString(KEY_CLIENT_ID, "")).isEmpty();
        }
    }

    @NonNull
    public String getClientId() {
        synchronized (lock) {
            return StremioModels.safeStr(prefs.getString(KEY_CLIENT_ID, ""));
        }
    }

    @NonNull
    public String getClientSecret() {
        synchronized (lock) {
            return StremioModels.safeStr(prefs.getString(KEY_CLIENT_SECRET, ""));
        }
    }

    @NonNull
    private String getAccessToken() {
        synchronized (lock) {
            return StremioModels.safeStr(prefs.getString(KEY_ACCESS_TOKEN, ""));
        }
    }

    @NonNull
    public String getUsername() {
        synchronized (lock) {
            return StremioModels.safeStr(prefs.getString(KEY_USERNAME, ""));
        }
    }

    public long getLastSyncMs() {
        synchronized (lock) {
            return prefs.getLong(KEY_LAST_SYNC_MS, 0L);
        }
    }

    public int getWatchedMoviesCount() {
        synchronized (lock) {
            ensureCachesLoadedLocked();
            return watchedMoviesCache.size();
        }
    }

    public int getWatchedEpisodesCount() {
        synchronized (lock) {
            ensureCachesLoadedLocked();
            return watchedEpisodesCache.size();
        }
    }

    public int getWatchedCount() {
        synchronized (lock) {
            ensureCachesLoadedLocked();
            return watchedMoviesCache.size() + watchedEpisodesCache.size();
        }
    }

    @NonNull
    public Map<String, String> getWatchedMovies() {
        synchronized (lock) {
            ensureCachesLoadedLocked();
            return Collections.unmodifiableMap(new LinkedHashMap<>(watchedMoviesCache));
        }
    }

    @NonNull
    public Map<String, String> getWatchedEpisodes() {
        synchronized (lock) {
            ensureCachesLoadedLocked();
            return Collections.unmodifiableMap(new LinkedHashMap<>(watchedEpisodesCache));
        }
    }

    public void disconnect() {
        synchronized (lock) {
            watchedMoviesCache = new LinkedHashMap<>();
            watchedEpisodesCache = new LinkedHashMap<>();
            prefs.edit()
                    .remove(KEY_ACCESS_TOKEN)
                    .remove(KEY_REFRESH_TOKEN)
                    .remove(KEY_EXPIRES_AT_SEC)
                    .remove(KEY_USERNAME)
                    .remove(KEY_WATCHED_MOVIES)
                    .remove(KEY_WATCHED_EPISODES)
                    .remove(KEY_LAST_SYNC_MS)
                    .apply();
        }
    }

    // =========================================================================
    // Pure JSON Parsers (Unit-Testable)
    // =========================================================================

    @NonNull
    public static Map<String, String> parseWatchedMoviesJson(@Nullable String json) {
        Map<String, String> out = new LinkedHashMap<>();
        if (json == null || json.trim().isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject entry = arr.optJSONObject(i);
                if (entry == null) continue;
                JSONObject movie = entry.optJSONObject("movie");
                JSONObject ids = movie != null ? movie.optJSONObject("ids") : null;
                String imdb = ids != null ? StremioModels.safeStr(ids.optString("imdb", "")).toLowerCase(Locale.ROOT) : "";
                if (imdb.isEmpty()) continue;
                String watchedAt = StremioModels.safeStr(entry.optString("last_watched_at", ""));
                out.put(imdb, watchedAt);
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    @NonNull
    public static Map<String, String> parseWatchedShowsJson(@Nullable String json) {
        Map<String, String> out = new LinkedHashMap<>();
        if (json == null || json.trim().isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject entry = arr.optJSONObject(i);
                if (entry == null) continue;
                JSONObject show = entry.optJSONObject("show");
                JSONObject ids = show != null ? show.optJSONObject("ids") : null;
                String imdb = ids != null ? StremioModels.safeStr(ids.optString("imdb", "")).toLowerCase(Locale.ROOT) : "";
                if (imdb.isEmpty()) continue;

                JSONArray seasons = entry.optJSONArray("seasons");
                if (seasons == null) continue;
                for (int s = 0; s < seasons.length(); s++) {
                    JSONObject seasonObj = seasons.optJSONObject(s);
                    if (seasonObj == null) continue;
                    int seasonNum = seasonObj.optInt("number", -1);
                    if (seasonNum < 0) continue;
                    JSONArray episodes = seasonObj.optJSONArray("episodes");
                    if (episodes == null) continue;
                    for (int e = 0; e < episodes.length(); e++) {
                        JSONObject epObj = episodes.optJSONObject(e);
                        if (epObj == null) continue;
                        int epNum = epObj.optInt("number", -1);
                        if (epNum <= 0) continue;
                        String watchedAt = StremioModels.safeStr(epObj.optString("last_watched_at", ""));
                        out.put(imdb + ":" + seasonNum + ":" + epNum, watchedAt);
                    }
                }
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    // =========================================================================
    // Internals
    // =========================================================================

    @NonNull
    private String authedGet(@NonNull String url,
                             @NonNull String clientId,
                             @NonNull String accessToken) throws IOException {
        Request req = new Request.Builder()
                .url(url)
                .get()
                .header("Authorization", "Bearer " + accessToken)
                .header("trakt-api-version", "2")
                .header("trakt-api-key", clientId)
                .build();
        try (Response resp = HTTP_CLIENT.newCall(req).execute()) {
            if (!resp.isSuccessful()) {
                throw new IOException("Trakt HTTP " + resp.code());
            }
            ResponseBody rb = resp.body();
            return rb != null ? rb.string() : "[]";
        }
    }

    private void ensureCachesLoadedLocked() {
        if (watchedMoviesCache == null) {
            watchedMoviesCache = jsonToMap(prefs.getString(KEY_WATCHED_MOVIES, "{}"));
        }
        if (watchedEpisodesCache == null) {
            watchedEpisodesCache = jsonToMap(prefs.getString(KEY_WATCHED_EPISODES, "{}"));
        }
    }

    @NonNull
    private static JSONObject mapToJson(@NonNull Map<String, String> map) {
        JSONObject obj = new JSONObject();
        for (Map.Entry<String, String> entry : map.entrySet()) {
            try {
                obj.put(entry.getKey(), entry.getValue());
            } catch (JSONException ignored) {
            }
        }
        return obj;
    }

    @NonNull
    private static Map<String, String> jsonToMap(@Nullable String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        try {
            JSONObject obj = new JSONObject(raw);
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if (k != null && !k.isEmpty()) {
                    out.put(k, StremioModels.safeStr(obj.optString(k, "")));
                }
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    @NonNull
    private static String nowIsoUtc() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(new Date());
    }
}
