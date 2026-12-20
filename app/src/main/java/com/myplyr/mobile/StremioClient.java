package com.myplyr.mobile;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import com.myplyr.mobile.i18n.T;

/**
 * OkHttp-based Stremio Addon Protocol v3 client supporting manifest loading, catalogs,
 * metadata, parallel fault-isolated stream & subtitle fan-out, subtitle caching with
 * Arabic Windows-1256 / UTF-8 / GZIP handling, and Stremio account addon sync.
 */
public final class StremioClient {

    private static final String STREMIO_API_BASE = "https://api.strem.io/api";
    private static final String CINEMETA_BASE = "https://v3-cinemeta.strem.io";
    private static final String SUB_CACHE_DIR = "stremio_subs";
    private static final int MAX_SUB_CACHE_FILES = 40;
    private static final int MAX_SUBTITLE_BYTES = 10 * 1024 * 1024; // 10 MB
    private static final MediaType JSON_MEDIA_TYPE = MediaType.get("application/json; charset=utf-8");

    private static final OkHttpClient HTTP_CLIENT = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build();

    private static final OkHttpClient FANOUT_CLIENT = HTTP_CLIENT.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(9, TimeUnit.SECONDS)
            .build();

    private static final OkHttpClient LOOPBACK_CLIENT = HTTP_CLIENT.newBuilder()
            .connectTimeout(1500, TimeUnit.MILLISECONDS)
            .readTimeout(1500, TimeUnit.MILLISECONDS)
            .callTimeout(1500, TimeUnit.MILLISECONDS)
            .build();

    private static final OkHttpClient HEALTH_CLIENT = HTTP_CLIENT.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build();

    private static final long DEFAULT_HEALTH_SLOW_THRESHOLD_MS = 2500L;

    private static final ExecutorService FANOUT_EXECUTOR = Executors.newFixedThreadPool(16, r -> {
        Thread t = new Thread(r, "myplyr-stremio-io");
        t.setDaemon(true);
        return t;
    });

    /**
     * Progress callback for parallel addon stream fetching.
     * Note: invoked on background worker threads; UI callers must marshal to main thread.
     */
    public interface ProgressCallback {
        void onAddonComplete(@NonNull StremioModels.AddonManifest addon,
                             @NonNull List<StremioModels.StreamItem> streams,
                             @Nullable String error,
                             int completedAddons,
                             int totalAddons);
    }

    private StremioClient() {
    }

    @NonNull
    private static String userAgent() {
        String v = "";
        try {
            v = BuildConfig.VERSION_NAME;
        } catch (Throwable ignored) {
        }
        return "MyPlyr/" + (v != null && !v.isEmpty() ? v : "7.21.0") + " (Android; Stremio)";
    }

    /**
     * Returns {@code true} when {@code url} targets a local loopback host ({@code 127.0.0.1},
     * {@code localhost}, {@code ::1}) so unreachable local addons fail quickly (1.5s).
     */
    public static boolean isLoopbackUrl(@Nullable String url) {
        if (url == null || url.trim().isEmpty()) return false;
        try {
            URI uri = URI.create(url.trim());
            String host = uri.getHost();
            if (host == null) return false;
            String h = host.toLowerCase(Locale.ROOT);
            return "localhost".equals(h)
                    || "127.0.0.1".equals(h)
                    || h.startsWith("127.")
                    || "::1".equals(h)
                    || "[::1]".equals(h);
        } catch (Throwable ignored) {
            String lower = url.trim().toLowerCase(Locale.ROOT);
            return lower.contains("://127.0.0.1")
                    || lower.contains("://localhost")
                    || lower.contains("://[::1]");
        }
    }

    @NonNull
    private static OkHttpClient clientForFanout(@NonNull String url) {
        return isLoopbackUrl(url) ? LOOPBACK_CLIENT : FANOUT_CLIENT;
    }

    // =========================================================================
    // URL Normalization & Protocol v3 Resource URL Builder
    // =========================================================================

    /**
     * Normalizes a Stremio addon URL:
     * - Converts {@code stremio://} to {@code https://} (handling double-prefixed {@code stremio://https://...})
     * - Trims whitespace and drops fragments
     * - Appends {@code /manifest.json} if missing while preserving path configs (e.g. Torrentio) and query strings.
     */
    @NonNull
    public static String normalizeManifestUrl(@Nullable String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";

        // Strip fragment
        int hashIdx = s.indexOf('#');
        if (hashIdx >= 0) {
            s = s.substring(0, hashIdx).trim();
        }
        if (s.isEmpty()) return "";

        // Handle stremio:// scheme (including accidental stremio://https://... or stremio://http://...)
        if (s.regionMatches(true, 0, "stremio://", 0, "stremio://".length())) {
            String rest = s.substring("stremio://".length()).trim();
            if (rest.regionMatches(true, 0, "http://", 0, 7)
                    || rest.regionMatches(true, 0, "https://", 0, 8)) {
                s = rest;
            } else {
                s = "https://" + rest;
            }
        } else if (!s.regionMatches(true, 0, "http://", 0, 7)
                && !s.regionMatches(true, 0, "https://", 0, 8)) {
            s = "https://" + s;
        }

        String query = "";
        int qIdx = s.indexOf('?');
        if (qIdx >= 0) {
            query = s.substring(qIdx); // includes '?'
            s = s.substring(0, qIdx);
        }

        // Remove trailing slashes from path part
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }

        String lower = s.toLowerCase(Locale.ROOT);
        if (!lower.endsWith("/manifest.json")) {
            s = s + "/manifest.json";
        }

        return s + query;
    }

    /**
     * Extracts the base resource URL from a manifest URL, preserving path-encoded addon configs
     * (such as Torrentio {@code /sort=quality|realdebrid=KEY}) and optional query parameters.
     */
    @NonNull
    public static String extractBaseUrl(@Nullable String manifestUrl) {
        String norm = normalizeManifestUrl(manifestUrl);
        if (norm.isEmpty()) return "";

        String query = "";
        String pathPart = norm;
        int qIdx = norm.indexOf('?');
        if (qIdx >= 0) {
            query = norm.substring(qIdx);
            pathPart = norm.substring(0, qIdx);
        }

        String suffix = "/manifest.json";
        if (pathPart.length() > suffix.length()
                && pathPart.regionMatches(true, pathPart.length() - suffix.length(), suffix, 0, suffix.length())) {
            pathPart = pathPart.substring(0, pathPart.length() - suffix.length());
        }
        while (pathPart.endsWith("/")) {
            pathPart = pathPart.substring(0, pathPart.length() - 1);
        }
        return pathPart + query;
    }

    /**
     * Builds a Stremio Addon Protocol v3 resource URL:
     * {@code {basePath}/{resource}/{type}/{encodedId}.json}
     * or {@code {basePath}/{resource}/{type}/{encodedId}/{k1}={v1}&{k2}={v2}.json}
     * re-attaching any query parameters originally present on {@code baseUrl}.
     */
    @NonNull
    public static String buildResourceUrl(@NonNull String baseUrl,
                                          @NonNull String resource,
                                          @NonNull String type,
                                          @NonNull String id,
                                          @Nullable Map<String, String> extra) {
        String base = baseUrl.trim();
        String query = "";
        int qIdx = base.indexOf('?');
        if (qIdx >= 0) {
            query = base.substring(qIdx); // includes '?'
            base = base.substring(0, qIdx);
        }
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }

        StringBuilder sb = new StringBuilder(base.length() + 96);
        sb.append(base)
                .append('/').append(encodeUriComponent(resource.trim()))
                .append('/').append(encodeUriComponent(type.trim()))
                .append('/').append(encodeUriComponent(id.trim()));

        if (extra != null && !extra.isEmpty()) {
            StringBuilder exSb = new StringBuilder();
            for (Map.Entry<String, String> entry : extra.entrySet()) {
                String k = entry.getKey();
                String v = entry.getValue();
                if (k == null || k.trim().isEmpty() || v == null || v.trim().isEmpty()) {
                    continue;
                }
                if (exSb.length() > 0) exSb.append('&');
                exSb.append(encodeUriComponent(k.trim()))
                        .append('=')
                        .append(encodeUriComponent(v.trim()));
            }
            if (exSb.length() > 0) {
                sb.append('/').append(exSb);
            }
        }

        sb.append(".json");
        if (!query.isEmpty()) {
            sb.append(query);
        }
        return sb.toString();
    }

    /**
     * RFC 3986 / JavaScript {@code encodeURIComponent} compliant percent-encoder.
     * Encodes spaces as {@code %20}, colons as {@code %3A}, slashes as {@code %2F}, etc.
     */
    @NonNull
    public static String encodeUriComponent(@Nullable String value) {
        if (value == null || value.isEmpty()) return "";
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte raw : bytes) {
            int b = raw & 0xFF;
            if ((b >= 'A' && b <= 'Z')
                    || (b >= 'a' && b <= 'z')
                    || (b >= '0' && b <= '9')
                    || b == '-' || b == '_' || b == '.' || b == '!'
                    || b == '~' || b == '*' || b == '\'' || b == '(' || b == ')') {
                sb.append((char) b);
            } else {
                sb.append('%');
                sb.append(Character.toUpperCase(Character.forDigit((b >> 4) & 0xF, 16)));
                sb.append(Character.toUpperCase(Character.forDigit(b & 0xF, 16)));
            }
        }
        return sb.toString();
    }

    // =========================================================================
    // Manifest, Catalog, and Meta API Calls
    // =========================================================================

    @NonNull
    public static StremioModels.AddonManifest fetchManifest(@NonNull String url) throws IOException {
        String normalized = normalizeManifestUrl(url);
        if (normalized.isEmpty()) {
            throw new IOException(T.tr("رابط الإضافة فارغ أو غير صالح", "Add-on URL is empty or invalid"));
        }
        String body = httpGetString(HTTP_CLIENT, normalized);
        try {
            JSONObject obj = new JSONObject(body);
            StremioModels.AddonManifest manifest = StremioModels.AddonManifest.fromJson(obj, normalized, true);
            if (manifest == null) {
                throw new IOException(T.tr("ملف manifest.json غير صالح", "manifest.json is invalid"));
            }
            return manifest;
        } catch (JSONException e) {
            throw new IOException(T.tr("تعذر قراءة manifest.json: ", "Couldn't read manifest.json: ") + e.getMessage(), e);
        }
    }

    @NonNull
    public static List<StremioModels.MetaPreview> fetchCatalog(@NonNull StremioModels.AddonManifest addon,
                                                               @NonNull String type,
                                                               @NonNull String catalogId,
                                                               @Nullable String search,
                                                               @Nullable String genre,
                                                               int skip) throws IOException {
        Map<String, String> extra = new LinkedHashMap<>();
        if (search != null && !search.trim().isEmpty()) {
            extra.put("search", search.trim());
        }
        if (genre != null && !genre.trim().isEmpty()) {
            extra.put("genre", genre.trim());
        }
        if (skip > 0) {
            extra.put("skip", String.valueOf(skip));
        }

        String url = buildResourceUrl(addon.baseUrl, "catalog", type, catalogId, extra);
        String body = httpGetString(HTTP_CLIENT, url);
        return parseCatalogResponse(body, type, addon.id);
    }

    @NonNull
    public static List<StremioModels.MetaPreview> parseCatalogResponse(@Nullable String json,
                                                                       @Nullable String fallbackType,
                                                                       @Nullable String addonId) {
        if (json == null || json.trim().isEmpty()) return Collections.emptyList();
        List<StremioModels.MetaPreview> out = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(json);
            JSONArray metas = root.optJSONArray("metas");
            if (metas == null) return out;
            for (int i = 0; i < metas.length(); i++) {
                JSONObject item = metas.optJSONObject(i);
                if (item == null) continue;
                StremioModels.MetaPreview preview = StremioModels.MetaPreview.fromJson(item, addonId);
                if (preview != null) {
                    if (preview.type.isEmpty() && fallbackType != null && !fallbackType.trim().isEmpty()) {
                        preview = new StremioModels.MetaPreview(
                                preview.id, fallbackType.trim(), preview.name,
                                preview.poster, preview.background, preview.logo,
                                preview.description, preview.releaseInfo, preview.imdbRating,
                                preview.genres, preview.addonId
                        );
                    }
                    out.add(preview);
                }
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    /**
     * Searches across all enabled search-capable catalogs in parallel, deduplicating results by type+id.
     */
    @NonNull
    public static List<StremioModels.MetaPreview> searchCatalogsParallel(
            @Nullable List<StremioModels.AddonManifest> addons,
            @Nullable String typeFilter,
            @NonNull String query) {
        String q = query.trim();
        if (q.isEmpty() || addons == null || addons.isEmpty()) return Collections.emptyList();

        List<CatalogTaskSpec> specs = new ArrayList<>();
        for (StremioModels.AddonManifest addon : addons) {
            if (addon == null || !addon.enabled || addon.baseUrl.isEmpty()) continue;
            for (StremioModels.CatalogDef cat : addon.catalogs) {
                if (!cat.supportsSearch) continue;
                if (typeFilter != null && !typeFilter.trim().isEmpty()
                        && !typeFilter.trim().equalsIgnoreCase(cat.type)) {
                    continue;
                }
                specs.add(new CatalogTaskSpec(addon, cat));
            }
        }
        if (specs.isEmpty()) return Collections.emptyList();

        List<Future<List<StremioModels.MetaPreview>>> futures = new ArrayList<>(specs.size());
        for (CatalogTaskSpec spec : specs) {
            futures.add(FANOUT_EXECUTOR.submit(() -> {
                try {
                    Map<String, String> extra = new LinkedHashMap<>();
                    extra.put("search", q);
                    String url = buildResourceUrl(spec.addon.baseUrl, "catalog", spec.catalog.type, spec.catalog.id, extra);
                    String body = httpGetString(clientForFanout(url), url);
                    return parseCatalogResponse(body, spec.catalog.type, spec.addon.id);
                } catch (Throwable ignored) {
                    return Collections.emptyList();
                }
            }));
        }

        List<StremioModels.MetaPreview> merged = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Future<List<StremioModels.MetaPreview>> f : futures) {
            try {
                List<StremioModels.MetaPreview> part = f.get(10, TimeUnit.SECONDS);
                if (part == null) continue;
                for (StremioModels.MetaPreview item : part) {
                    String key = item.type.toLowerCase(Locale.ROOT) + ":" + item.id;
                    if (seen.add(key)) {
                        merged.add(item);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return merged;
    }

    private static final class CatalogTaskSpec {
        final StremioModels.AddonManifest addon;
        final StremioModels.CatalogDef catalog;

        CatalogTaskSpec(StremioModels.AddonManifest addon, StremioModels.CatalogDef catalog) {
            this.addon = addon;
            this.catalog = catalog;
        }
    }

    /**
     * Fetches full metadata for {@code (type, id)} trying matching enabled meta addons first,
     * then falling back to Cinemeta.
     */
    @NonNull
    public static StremioModels.MetaDetail fetchMeta(@Nullable List<StremioModels.AddonManifest> addons,
                                                     @NonNull String type,
                                                     @NonNull String id) throws IOException {
        List<String> candidateBases = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        if (addons != null) {
            for (StremioModels.AddonManifest a : addons) {
                if (a == null || !a.enabled || a.baseUrl.isEmpty()) continue;
                if (a.supportsResource("meta", type, id)) {
                    String key = a.baseUrl.toLowerCase(Locale.ROOT);
                    if (seen.add(key)) {
                        candidateBases.add(a.baseUrl);
                    }
                }
            }
        }
        if (seen.add(CINEMETA_BASE.toLowerCase(Locale.ROOT))) {
            candidateBases.add(CINEMETA_BASE);
        }

        IOException lastErr = null;
        for (String base : candidateBases) {
            try {
                String url = buildResourceUrl(base, "meta", type, id, null);
                String body = httpGetString(HTTP_CLIENT, url);
                JSONObject obj = new JSONObject(body);
                StremioModels.MetaDetail detail = StremioModels.MetaDetail.fromJson(obj);
                if (detail != null && (!detail.name.isEmpty() || !detail.videos.isEmpty())) {
                    return detail;
                }
            } catch (IOException e) {
                lastErr = e;
            } catch (JSONException e) {
                lastErr = new IOException(T.tr("تعذر قراءة بيانات المحتوى", "Couldn't read the content data"), e);
            }
        }
        if (lastErr != null) throw lastErr;
        throw new IOException(T.tr("لم يتم العثور على تفاصيل لهذا المحتوى", "No details found for this content"));
    }

    // =========================================================================
    // Parallel Stream Fan-Out
    // =========================================================================

    /**
     * Queries all enabled stream-capable addons in parallel with per-addon timeout and fault isolation.
     * Results preserve the user's configured addon order.
     */
    @NonNull
    public static List<StremioModels.StreamItem> fetchStreamsFromAddons(
            @Nullable List<StremioModels.AddonManifest> addons,
            @NonNull String type,
            @NonNull String id,
            @Nullable ProgressCallback cb) {
        if (addons == null || addons.isEmpty()) return Collections.emptyList();

        List<StremioModels.AddonManifest> eligible = new ArrayList<>();
        for (StremioModels.AddonManifest a : addons) {
            if (a == null || !a.enabled || a.baseUrl.isEmpty()) continue;
            if (a.supportsResource("stream", type, id)) {
                eligible.add(a);
            }
        }
        if (eligible.isEmpty()) return Collections.emptyList();

        final int total = eligible.size();
        final AtomicInteger completed = new AtomicInteger(0);
        List<Future<List<StremioModels.StreamItem>>> futures = new ArrayList<>(total);

        for (StremioModels.AddonManifest addon : eligible) {
            futures.add(FANOUT_EXECUTOR.submit(() -> {
                List<StremioModels.StreamItem> addonStreams = Collections.emptyList();
                String errMsg = null;
                try {
                    String url = buildResourceUrl(addon.baseUrl, "stream", type, id, null);
                    String body = httpGetString(clientForFanout(url), url);
                    addonStreams = parseStreamsResponse(body, addon.id, addon.name);
                } catch (Throwable t) {
                    errMsg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                }
                int doneCount = completed.incrementAndGet();
                if (cb != null) {
                    try {
                        cb.onAddonComplete(addon, addonStreams, errMsg, doneCount, total);
                    } catch (Throwable ignored) {
                    }
                }
                return addonStreams;
            }));
        }

        List<StremioModels.StreamItem> combined = new ArrayList<>();
        for (Future<List<StremioModels.StreamItem>> f : futures) {
            try {
                List<StremioModels.StreamItem> part = f.get(10, TimeUnit.SECONDS);
                if (part != null && !part.isEmpty()) {
                    combined.addAll(part);
                }
            } catch (Throwable ignored) {
            }
        }
        return combined;
    }

    // =========================================================================
    // Addon Health Check & Binge-Next Helpers
    // =========================================================================

    /**
     * Probes every addon's manifest URL in parallel (1.5s timeout for loopback hosts, 6s for remote)
     * and returns results in the exact input manifest order.
     */
    @NonNull
    public static List<StremioModels.AddonHealthResult> checkAddonsHealth(
            @Nullable List<StremioModels.AddonManifest> addons) {
        return checkAddonsHealth(addons, DEFAULT_HEALTH_SLOW_THRESHOLD_MS);
    }

    @VisibleForTesting
    @NonNull
    static List<StremioModels.AddonHealthResult> checkAddonsHealth(
            @Nullable List<StremioModels.AddonManifest> addons,
            long slowThresholdMs) {
        if (addons == null || addons.isEmpty()) return Collections.emptyList();
        final long effectiveSlowMs = Math.max(1L, slowThresholdMs);

        List<Future<StremioModels.AddonHealthResult>> futures = new ArrayList<>(addons.size());
        for (StremioModels.AddonManifest addon : addons) {
            if (addon == null) continue;
            futures.add(FANOUT_EXECUTOR.submit(() -> probeSingleAddonHealth(addon, effectiveSlowMs)));
        }

        List<StremioModels.AddonHealthResult> results = new ArrayList<>(futures.size());
        int idx = 0;
        for (StremioModels.AddonManifest addon : addons) {
            if (addon == null) continue;
            Future<StremioModels.AddonHealthResult> f = futures.get(idx++);
            try {
                StremioModels.AddonHealthResult r = f.get(7, TimeUnit.SECONDS);
                if (r != null) {
                    results.add(r);
                } else {
                    results.add(new StremioModels.AddonHealthResult(
                            addon.transportUrl, addon.id, addon.name,
                            StremioModels.AddonHealthResult.STATUS_DEAD, 0L, "No response"
                    ));
                }
            } catch (Throwable t) {
                results.add(new StremioModels.AddonHealthResult(
                        addon.transportUrl, addon.id, addon.name,
                        StremioModels.AddonHealthResult.STATUS_DEAD, 0L,
                        t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName()
                ));
            }
        }
        return results;
    }

    @NonNull
    private static StremioModels.AddonHealthResult probeSingleAddonHealth(
            @NonNull StremioModels.AddonManifest addon,
            long slowThresholdMs) {
        String url = !addon.transportUrl.isEmpty()
                ? addon.transportUrl
                : (!addon.baseUrl.isEmpty() ? addon.baseUrl + "/manifest.json" : "");
        if (url.isEmpty()) {
            return new StremioModels.AddonHealthResult(
                    addon.transportUrl, addon.id, addon.name,
                    StremioModels.AddonHealthResult.STATUS_DEAD, 0L, "Empty manifest URL"
            );
        }

        long startNs = System.nanoTime();
        OkHttpClient client = isLoopbackUrl(url) ? LOOPBACK_CLIENT : HEALTH_CLIENT;
        Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", userAgent())
                .header("Accept", "application/json")
                .build();

        try (Response response = client.newCall(req).execute()) {
            long latencyMs = Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
            int code = response.code();
            if (code == 404 || code == 410) {
                return new StremioModels.AddonHealthResult(
                        addon.transportUrl, addon.id, addon.name,
                        StremioModels.AddonHealthResult.STATUS_DEPRECATED, latencyMs, "HTTP " + code
                );
            }
            if (!response.isSuccessful()) {
                return new StremioModels.AddonHealthResult(
                        addon.transportUrl, addon.id, addon.name,
                        StremioModels.AddonHealthResult.STATUS_DEAD, latencyMs, "HTTP " + code
                );
            }
            ResponseBody body = response.body();
            String text = body != null ? body.string() : "";
            JSONObject obj = new JSONObject(text);
            String mId = StremioModels.safeStr(obj.optString("id", ""));
            String mName = StremioModels.safeStr(obj.optString("name", ""));
            String mDesc = StremioModels.safeStr(obj.optString("description", ""));
            if (mId.isEmpty() && mName.isEmpty()) {
                return new StremioModels.AddonHealthResult(
                        addon.transportUrl, addon.id, addon.name,
                        StremioModels.AddonHealthResult.STATUS_DEAD, latencyMs, "Invalid manifest JSON"
                );
            }
            String combined = (mName + " " + mDesc).toLowerCase(Locale.ROOT);
            if (combined.contains("deprecated")
                    || combined.contains("discontinued")
                    || combined.contains("shut down")
                    || combined.contains("shutdown")
                    || combined.contains("no longer maintained")
                    || combined.contains("no longer available")) {
                return new StremioModels.AddonHealthResult(
                        addon.transportUrl, addon.id, addon.name,
                        StremioModels.AddonHealthResult.STATUS_DEPRECATED, latencyMs, "Addon deprecated"
                );
            }
            String status = latencyMs > slowThresholdMs
                    ? StremioModels.AddonHealthResult.STATUS_SLOW
                    : StremioModels.AddonHealthResult.STATUS_OK;
            return new StremioModels.AddonHealthResult(
                    addon.transportUrl, addon.id, addon.name, status, latencyMs, ""
            );
        } catch (JSONException e) {
            long latencyMs = Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
            return new StremioModels.AddonHealthResult(
                    addon.transportUrl, addon.id, addon.name,
                    StremioModels.AddonHealthResult.STATUS_DEAD, latencyMs, "Invalid JSON"
            );
        } catch (Throwable t) {
            long latencyMs = Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
            String msg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
            return new StremioModels.AddonHealthResult(
                    addon.transportUrl, addon.id, addon.name,
                    StremioModels.AddonHealthResult.STATUS_DEAD, latencyMs, msg
            );
        }
    }

    /**
     * Finds the next episode after {@code (currentSeason, currentEpisode)} within {@code meta}:
     * first looking for the next episode in the same season, then rolling over to the first
     * episode of the next available season.
     */
    @Nullable
    public static StremioModels.VideoEpisode findNextEpisode(@Nullable StremioModels.MetaDetail meta,
                                                             int currentSeason,
                                                             int currentEpisode) {
        if (meta == null || meta.videos.isEmpty()) return null;

        List<StremioModels.VideoEpisode> sameSeason = meta.getEpisodesForSeason(currentSeason);
        for (StremioModels.VideoEpisode ep : sameSeason) {
            if (ep.episode > currentEpisode) {
                return ep;
            }
        }

        List<Integer> seasons = meta.getSeasons();
        for (int s : seasons) {
            if (s <= currentSeason) continue;
            List<StremioModels.VideoEpisode> nextSeasonEps = meta.getEpisodesForSeason(s);
            for (StremioModels.VideoEpisode ep : nextSeasonEps) {
                if (ep.episode > 0) {
                    return ep;
                }
            }
            if (!nextSeasonEps.isEmpty()) {
                return nextSeasonEps.get(0);
            }
        }
        return null;
    }

    /**
     * Picks the best stream for seamless binge-watching transition, prioritizing:
     * <ol>
     *     <li>Exact {@code bingeGroup} (+ {@code addonId} if provided)</li>
     *     <li>Exact {@code bingeGroup} from any addon</li>
     *     <li>Same {@code addonId} + same {@code resolution} (Debrid/Direct preferred, then seeders)</li>
     *     <li>Same {@code addonId} (Debrid/Direct preferred, then seeders)</li>
     *     <li>Same {@code resolution} (Debrid/Direct preferred, then seeders)</li>
     *     <li>Best playable Debrid/Direct stream, else first playable stream</li>
     * </ol>
     * Never selects external-only links ({@code isExternalOnly()}); returns {@code null} if none playable.
     */
    @Nullable
    public static StremioModels.StreamItem pickBingeStream(@Nullable List<StremioModels.StreamItem> streams,
                                                           @Nullable String bingeGroup,
                                                           @Nullable String addonId,
                                                           @Nullable String resolution) {
        if (streams == null || streams.isEmpty()) return null;

        List<StremioModels.StreamItem> playable = new ArrayList<>(streams.size());
        for (StremioModels.StreamItem s : streams) {
            if (s != null && !s.isExternalOnly()
                    && (s.isDirectPlayable() || s.isTorrent() || s.isYoutube())) {
                playable.add(s);
            }
        }
        if (playable.isEmpty()) return null;

        String targetBinge = StremioModels.safeStr(bingeGroup);
        String targetAddon = StremioModels.safeStr(addonId);
        String targetRes = StremioModels.safeStr(resolution).toLowerCase(Locale.ROOT);

        // 1. Exact bingeGroup + addonId
        if (!targetBinge.isEmpty() && !targetAddon.isEmpty()) {
            for (StremioModels.StreamItem s : playable) {
                if (targetBinge.equalsIgnoreCase(s.bingeGroup)
                        && targetAddon.equalsIgnoreCase(s.addonId)) {
                    return s;
                }
            }
        }

        // 2. Exact bingeGroup (any addon)
        if (!targetBinge.isEmpty()) {
            for (StremioModels.StreamItem s : playable) {
                if (targetBinge.equalsIgnoreCase(s.bingeGroup)) {
                    return s;
                }
            }
        }

        // 3. Same addonId + resolution
        if (!targetAddon.isEmpty() && !targetRes.isEmpty()) {
            StremioModels.StreamItem best = pickBestCandidate(playable,
                    s -> targetAddon.equalsIgnoreCase(s.addonId)
                            && targetRes.equalsIgnoreCase(s.extractResolution()));
            if (best != null) return best;
        }

        // 4. Same addonId
        if (!targetAddon.isEmpty()) {
            StremioModels.StreamItem best = pickBestCandidate(playable,
                    s -> targetAddon.equalsIgnoreCase(s.addonId));
            if (best != null) return best;
        }

        // 5. Same resolution
        if (!targetRes.isEmpty()) {
            StremioModels.StreamItem best = pickBestCandidate(playable,
                    s -> targetRes.equalsIgnoreCase(s.extractResolution()));
            if (best != null) return best;
        }

        // 6. Fallback: Debrid/Direct first, then highest seeders / original order
        return pickBestCandidate(playable, s -> true);
    }

    private interface StreamPredicate {
        boolean test(@NonNull StremioModels.StreamItem item);
    }

    @Nullable
    private static StremioModels.StreamItem pickBestCandidate(
            @NonNull List<StremioModels.StreamItem> playable,
            @NonNull StreamPredicate predicate) {
        StremioModels.StreamItem best = null;
        int bestScore = Integer.MIN_VALUE;
        for (StremioModels.StreamItem s : playable) {
            if (!predicate.test(s)) continue;
            int score = (s.isDebridOrDirect() ? 1_000_000 : 0) + Math.min(500_000, s.extractSeeders());
            if (best == null || score > bestScore) {
                best = s;
                bestScore = score;
            }
        }
        return best;
    }

    @NonNull
    public static List<StremioModels.StreamItem> parseStreamsResponse(@Nullable String json,
                                                                      @Nullable String addonId,
                                                                      @Nullable String addonName) {
        if (json == null || json.trim().isEmpty()) return Collections.emptyList();
        List<StremioModels.StreamItem> out = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(json);
            JSONArray arr = root.optJSONArray("streams");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                StremioModels.StreamItem item = StremioModels.StreamItem.fromJson(
                        arr.optJSONObject(i), addonId, addonName
                );
                if (item != null) out.add(item);
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    // =========================================================================
    // Parallel Subtitle Fan-Out + Arabic-First Sorting
    // =========================================================================

    /**
     * Queries all enabled subtitle addons in parallel, merges any inline stream subtitles,
     * deduplicates by URL, and sorts Arabic first, then English, then all other languages
     * while preserving addon priority order within each language tier.
     */
    @NonNull
    public static List<StremioModels.StremioSubtitle> fetchSubtitlesFromAddons(
            @Nullable List<StremioModels.AddonManifest> addons,
            @NonNull String type,
            @NonNull String id,
            @Nullable String videoHash,
            long videoSize,
            @Nullable String filename,
            @Nullable List<StremioModels.StremioSubtitle> inlineSubs) {

        List<StremioModels.AddonManifest> eligible = new ArrayList<>();
        if (addons != null && !id.trim().isEmpty()) {
            for (StremioModels.AddonManifest a : addons) {
                if (a == null || !a.enabled || a.baseUrl.isEmpty()) continue;
                if (a.supportsResource("subtitles", type, id)) {
                    eligible.add(a);
                }
            }
        }

        Map<String, String> extra = new LinkedHashMap<>();
        if (videoHash != null && !videoHash.trim().isEmpty()) {
            extra.put("videoHash", videoHash.trim());
        }
        if (videoSize > 0L) {
            extra.put("videoSize", String.valueOf(videoSize));
        }
        if (filename != null && !filename.trim().isEmpty()) {
            extra.put("filename", filename.trim());
        }

        List<Future<List<StremioModels.StremioSubtitle>>> futures = new ArrayList<>(eligible.size());
        for (StremioModels.AddonManifest addon : eligible) {
            futures.add(FANOUT_EXECUTOR.submit(() -> {
                try {
                    String url = buildResourceUrl(addon.baseUrl, "subtitles", type, id, extra);
                    String body = httpGetString(clientForFanout(url), url);
                    List<StremioModels.StremioSubtitle> parsed = parseSubtitlesResponse(body, addon.id, addon.name);
                    // Fallback without extra hints if an addon rejects extra segments
                    if (parsed.isEmpty() && !extra.isEmpty()) {
                        String fallbackUrl = buildResourceUrl(addon.baseUrl, "subtitles", type, id, null);
                        String fallbackBody = httpGetString(clientForFanout(fallbackUrl), fallbackUrl);
                        parsed = parseSubtitlesResponse(fallbackBody, addon.id, addon.name);
                    }
                    return parsed;
                } catch (Throwable ignored) {
                    if (!extra.isEmpty()) {
                        try {
                            String fallbackUrl = buildResourceUrl(addon.baseUrl, "subtitles", type, id, null);
                            String fallbackBody = httpGetString(clientForFanout(fallbackUrl), fallbackUrl);
                            return parseSubtitlesResponse(fallbackBody, addon.id, addon.name);
                        } catch (Throwable ignored2) {
                        }
                    }
                    return Collections.emptyList();
                }
            }));
        }

        List<StremioModels.StremioSubtitle> addonSubs = new ArrayList<>();
        for (Future<List<StremioModels.StremioSubtitle>> f : futures) {
            try {
                List<StremioModels.StremioSubtitle> part = f.get(10, TimeUnit.SECONDS);
                if (part != null && !part.isEmpty()) {
                    addonSubs.addAll(part);
                }
            } catch (Throwable ignored) {
            }
        }

        return mergeAndSortSubtitles(inlineSubs, addonSubs);
    }

    @NonNull
    public static List<StremioModels.StremioSubtitle> parseSubtitlesResponse(@Nullable String json,
                                                                             @Nullable String addonId,
                                                                             @Nullable String addonName) {
        if (json == null || json.trim().isEmpty()) return Collections.emptyList();
        List<StremioModels.StremioSubtitle> out = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(json);
            JSONArray arr = root.optJSONArray("subtitles");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                StremioModels.StremioSubtitle sub = StremioModels.StremioSubtitle.fromJson(
                        arr.optJSONObject(i), addonId, addonName, false
                );
                if (sub != null) out.add(sub);
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    /**
     * Merges inline + addon subtitles, deduplicates by URL (case-preserving trim), and sorts:
     * Tier 0: Arabic ({@code ar})
     * Tier 1: English ({@code en})
     * Tier 2: All other languages
     * Preserves original relative order (inline first, then addon priority order) within each tier.
     */
    @NonNull
    public static List<StremioModels.StremioSubtitle> mergeAndSortSubtitles(
            @Nullable List<StremioModels.StremioSubtitle> inlineSubs,
            @Nullable List<StremioModels.StremioSubtitle> addonSubs) {
        List<StremioModels.StremioSubtitle> deduped = new ArrayList<>();
        Set<String> seenUrls = new LinkedHashSet<>();

        if (inlineSubs != null) {
            for (StremioModels.StremioSubtitle sub : inlineSubs) {
                if (sub == null || sub.url.isEmpty()) continue;
                String key = sub.url.trim();
                if (seenUrls.add(key)) {
                    deduped.add(sub);
                }
            }
        }
        if (addonSubs != null) {
            for (StremioModels.StremioSubtitle sub : addonSubs) {
                if (sub == null || sub.url.isEmpty()) continue;
                String key = sub.url.trim();
                if (seenUrls.add(key)) {
                    deduped.add(sub);
                }
            }
        }

        // Java List.sort is TimSort (guaranteed stable), preserving addon order within each tier
        Map<StremioModels.StremioSubtitle, Integer> indexMap = new HashMap<>(deduped.size() * 2);
        for (int i = 0; i < deduped.size(); i++) {
            indexMap.put(deduped.get(i), i);
        }
        deduped.sort((a, b) -> {
            int tierA = subtitleLanguageTier(a);
            int tierB = subtitleLanguageTier(b);
            if (tierA != tierB) return Integer.compare(tierA, tierB);
            Integer idxA = indexMap.get(a);
            Integer idxB = indexMap.get(b);
            return Integer.compare(idxA != null ? idxA : 0, idxB != null ? idxB : 0);
        });
        return deduped;
    }

    private static int subtitleLanguageTier(@NonNull StremioModels.StremioSubtitle sub) {
        if (sub.isArabic()) return 0;
        if (sub.isEnglish()) return 1;
        return 2;
    }

    /**
     * Extracts unique Arabic subtitles (deduplicated by trimmed URL) preserving input order.
     */
    @NonNull
    public static List<StremioModels.StremioSubtitle> filterArabicSubtitles(
            @Nullable List<StremioModels.StremioSubtitle> subs) {
        if (subs == null || subs.isEmpty()) return Collections.emptyList();
        List<StremioModels.StremioSubtitle> out = new ArrayList<>();
        Set<String> seenUrls = new LinkedHashSet<>();
        for (StremioModels.StremioSubtitle sub : subs) {
            if (sub == null || !sub.isArabic()) continue;
            String key = sub.url.trim();
            if (!key.isEmpty() && !seenUrls.add(key)) continue;
            out.add(sub);
        }
        return out;
    }

    // =========================================================================
    // Subtitle Download & Caching (GZIP + Arabic Windows-1256 / UTF-8 Decoding)
    // =========================================================================

    /**
     * Downloads a Stremio subtitle to app cache, decompressing raw GZIP if needed,
     * decoding via {@link SubtitleTextUtil#decode(byte[])} (supporting Windows-1256 Arabic & UTF-8),
     * validating non-empty cue content, and writing clean UTF-8 ready for {@code PlayerActivity}.
     */
    @NonNull
    public static File downloadSubtitleToCache(@NonNull Context ctx,
                                               @NonNull StremioModels.StremioSubtitle sub,
                                               long entryId) throws IOException {
        if (sub.url.isEmpty()) {
            throw new IOException(T.tr("رابط الترجمة فارغ", "Subtitle URL is empty"));
        }
        Request req = new Request.Builder()
                .url(sub.url)
                .header("User-Agent", userAgent())
                .header("Accept", "*/*")
                .build();

        byte[] rawBytes;
        try (Response response = HTTP_CLIENT.newCall(req).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException(T.tr("فشل تحميل الترجمة (HTTP ", "Subtitle download failed (HTTP ") + response.code() + ")");
            }
            ResponseBody body = response.body();
            if (body == null) {
                throw new IOException(T.tr("محتوى الترجمة فارغ", "Subtitle content is empty"));
            }
            rawBytes = readLimitedBytes(body.byteStream(), MAX_SUBTITLE_BYTES);
        }

        if (rawBytes.length == 0) {
            throw new IOException(T.tr("ملف الترجمة فارغ", "Subtitle file is empty"));
        }

        // Decompress raw .gz payload if server did not send Content-Encoding: gzip
        if (isGzipBytes(rawBytes)) {
            rawBytes = gunzipLimited(rawBytes, MAX_SUBTITLE_BYTES);
        }

        String decoded = SubtitleTextUtil.decode(rawBytes);
        if (!isValidSubtitleContent(decoded)) {
            throw new IOException(T.tr("الملف المحمّل ليس ترجمة صالحة", "The downloaded file isn't a valid subtitle"));
        }

        String ext = detectSubtitleExtension(sub.url, sub.label, decoded);
        File cacheDir = new File(ctx.getCacheDir(), SUB_CACHE_DIR);
        if (!cacheDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            cacheDir.mkdirs();
        }
        pruneSubtitleCache(cacheDir);

        String hash = shortSha256(sub.url);
        String prefix = entryId > 0L ? ("stremio_" + entryId + "_") : "stremio_";
        File outFile = new File(cacheDir, prefix + hash + ext);
        File tmpFile = new File(cacheDir, prefix + hash + ext + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmpFile, false)) {
            fos.write(decoded.getBytes(StandardCharsets.UTF_8));
            fos.flush();
        }
        if (outFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            outFile.delete();
        }
        if (!tmpFile.renameTo(outFile)) {
            try (FileOutputStream fos = new FileOutputStream(outFile, false)) {
                fos.write(decoded.getBytes(StandardCharsets.UTF_8));
                fos.flush();
            }
            //noinspection ResultOfMethodCallIgnored
            tmpFile.delete();
        }
        return outFile;
    }

    /**
     * Validates that decoded text looks like real subtitle content (SRT, VTT, ASS/SSA, or SUB)
     * and not an HTML error page or empty response.
     */
    public static boolean isValidSubtitleContent(@Nullable String text) {
        if (text == null) return false;
        String trimmed = text.trim();
        if (trimmed.length() < 8) return false;
        String head = trimmed.substring(0, Math.min(trimmed.length(), 256)).toLowerCase(Locale.ROOT);
        if (head.startsWith("<!doctype html") || head.startsWith("<html") || head.contains("<head>")) {
            return false;
        }
        if (SubtitleTextUtil.isAssContent(trimmed)) return true;
        if (trimmed.contains("-->") || trimmed.contains("->")) return true;
        if (head.startsWith("webvtt")) return true;
        // MicroDVD {123}{456}
        return trimmed.startsWith("{") && trimmed.contains("}{");
    }

    @NonNull
    public static String detectSubtitleExtension(@Nullable String url,
                                                 @Nullable String label,
                                                 @Nullable String decodedContent) {
        if (SubtitleTextUtil.isAssContent(decodedContent)) return ".ass";
        String[] candidates = new String[]{label, stripQueryAndFragment(url)};
        for (String c : candidates) {
            if (c == null || c.trim().isEmpty()) continue;
            String lower = c.trim().toLowerCase(Locale.ROOT);
            if (lower.endsWith(".ass")) return ".ass";
            if (lower.endsWith(".ssa")) return ".ssa";
            if (lower.endsWith(".vtt") || lower.endsWith(".webvtt")) return ".vtt";
            if (lower.endsWith(".srt")) return ".srt";
        }
        if (decodedContent != null && decodedContent.trim().startsWith("WEBVTT")) {
            return ".vtt";
        }
        return ".srt";
    }

    // =========================================================================
    // Stremio Account Login & Addon Collection Sync
    // =========================================================================

    /**
     * Authenticates with Stremio API ({@code /api/login}) and fetches the user's installed addon
     * collection ({@code /api/addonCollectionGet}). Password is used transiently and never persisted.
     */
    @NonNull
    public static List<StremioModels.AddonManifest> loginAndFetchUserAddons(
            @NonNull String email,
            @NonNull String password) throws IOException {
        String cleanEmail = email.trim();
        if (cleanEmail.isEmpty() || password.isEmpty()) {
            throw new IOException(T.tr("أدخل البريد الإلكتروني وكلمة المرور", "Enter the email and password"));
        }

        // 1. Login
        JSONObject loginPayload = new JSONObject();
        try {
            loginPayload.put("type", "Login");
            loginPayload.put("email", cleanEmail);
            loginPayload.put("password", password);
        } catch (JSONException e) {
            throw new IOException(e.getMessage(), e);
        }

        String loginBody = httpPostJson(STREMIO_API_BASE + "/login", loginPayload.toString());
        String authKey;
        try {
            JSONObject loginRoot = new JSONObject(loginBody);
            String apiErr = extractStremioApiError(loginRoot);
            if (!apiErr.isEmpty()) {
                throw new IOException(apiErr);
            }
            JSONObject result = loginRoot.optJSONObject("result");
            authKey = result != null ? StremioModels.safeStr(result.optString("authKey", "")) : "";
            if (authKey.isEmpty()) {
                throw new IOException(T.tr("فشل تسجيل الدخول إلى حساب Stremio", "Couldn't sign in to the Stremio account"));
            }
        } catch (JSONException e) {
            throw new IOException(T.tr("استجابة غير صالحة من خادم Stremio", "Invalid response from the Stremio server"), e);
        }

        // 2. Fetch Addon Collection
        JSONObject colPayload = new JSONObject();
        try {
            colPayload.put("type", "AddonCollectionGet");
            colPayload.put("authKey", authKey);
            colPayload.put("update", true);
        } catch (JSONException e) {
            throw new IOException(e.getMessage(), e);
        }

        String colBody = httpPostJson(STREMIO_API_BASE + "/addonCollectionGet", colPayload.toString());
        return parseAddonCollectionResponse(colBody);
    }

    @NonNull
    public static List<StremioModels.AddonManifest> parseAddonCollectionResponse(@Nullable String json)
            throws IOException {
        if (json == null || json.trim().isEmpty()) {
            throw new IOException(T.tr("استجابة فارغة من خادم Stremio", "Empty response from the Stremio server"));
        }
        try {
            JSONObject root = new JSONObject(json);
            String apiErr = extractStremioApiError(root);
            if (!apiErr.isEmpty()) {
                throw new IOException(apiErr);
            }
            JSONObject result = root.optJSONObject("result");
            JSONArray addonsArr = result != null ? result.optJSONArray("addons") : root.optJSONArray("addons");
            if (addonsArr == null) return Collections.emptyList();

            List<StremioModels.AddonManifest> out = new ArrayList<>(addonsArr.length());
            for (int i = 0; i < addonsArr.length(); i++) {
                JSONObject entry = addonsArr.optJSONObject(i);
                if (entry == null) continue;
                String transportUrl = StremioModels.safeStr(entry.optString("transportUrl", ""));
                JSONObject manifestObj = entry.optJSONObject("manifest");
                if (manifestObj == null || transportUrl.isEmpty()) continue;
                StremioModels.AddonManifest m = StremioModels.AddonManifest.fromJson(
                        manifestObj, transportUrl, true
                );
                if (m != null) out.add(m);
            }
            return out;
        } catch (JSONException e) {
            throw new IOException(T.tr("تعذر قراءة قائمة إضافات Stremio: ", "Couldn't read the Stremio add-on list: ") + e.getMessage(), e);
        }
    }

    // =========================================================================
    // Low-Level HTTP & Binary Helpers
    // =========================================================================

    @NonNull
    private static String httpGetString(@NonNull OkHttpClient client, @NonNull String url) throws IOException {
        Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", userAgent())
                .header("Accept", "application/json")
                .build();
        try (Response response = client.newCall(req).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("HTTP " + response.code() + " (" + url + ")");
            }
            ResponseBody body = response.body();
            if (body == null) {
                throw new IOException("Empty response body");
            }
            return body.string();
        }
    }

    @NonNull
    private static String httpPostJson(@NonNull String url, @NonNull String jsonBody) throws IOException {
        Request req = new Request.Builder()
                .url(url)
                .post(RequestBody.create(jsonBody, JSON_MEDIA_TYPE))
                .header("User-Agent", userAgent())
                .header("Accept", "application/json")
                .build();
        try (Response response = HTTP_CLIENT.newCall(req).execute()) {
            ResponseBody body = response.body();
            String text = body != null ? body.string() : "";
            if (!response.isSuccessful() && text.isEmpty()) {
                throw new IOException("HTTP " + response.code());
            }
            return text;
        }
    }

    @NonNull
    private static String extractStremioApiError(@NonNull JSONObject root) {
        Object err = root.opt("error");
        if (err == null || err == JSONObject.NULL) return "";
        if (err instanceof JSONObject) {
            String msg = StremioModels.safeStr(((JSONObject) err).optString("message", ""));
            if (!msg.isEmpty()) return msg;
            int code = ((JSONObject) err).optInt("code", 0);
            return code != 0 ? ("Stremio API error " + code) : "";
        }
        return StremioModels.safeStr(String.valueOf(err));
    }

    private static boolean isGzipBytes(@NonNull byte[] data) {
        return data.length >= 2 && (data[0] & 0xFF) == 0x1F && (data[1] & 0xFF) == 0x8B;
    }

    @NonNull
    private static byte[] gunzipLimited(@NonNull byte[] compressed, int maxBytes) throws IOException {
        try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            return readLimitedBytes(gis, maxBytes);
        }
    }

    @NonNull
    private static byte[] readLimitedBytes(@NonNull InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(8192);
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            if (n == 0) continue;
            total += n;
            if (total > maxBytes) {
                throw new IOException(T.tr("حجم ملف الترجمة يتجاوز الحد المسموح", "Subtitle file size exceeds the allowed limit"));
            }
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    private static void pruneSubtitleCache(@NonNull File dir) {
        File[] files = dir.listFiles();
        if (files == null || files.length <= MAX_SUB_CACHE_FILES) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        int toDelete = files.length - MAX_SUB_CACHE_FILES;
        for (int i = 0; i < toDelete; i++) {
            try {
                //noinspection ResultOfMethodCallIgnored
                files[i].delete();
            } catch (Throwable ignored) {
            }
        }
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

    @NonNull
    private static String shortSha256(@NonNull String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < 8 && i < digest.length; i++) {
                sb.append(String.format(Locale.US, "%02x", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }
}
