package com.myplyr.mobile;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure-JVM helpers for Live IPTV playback resilience:
 * <ul>
 *   <li>Builds ordered failover URLs across format (.ts &lt;-&gt; .m3u8), HTTPS/HTTP, and subscription mirrors.</li>
 *   <li>Selects an IPTV-compatible User-Agent when callers do not specify one.</li>
 *   <li>Handles HEAD fallback on servers (such as nginx/Cloudflare) that return 502/5xx on HEAD.</li>
 * </ul>
 */
public final class LiveStreamHelper {

    public static final String IPTV_USER_AGENT = "IPTVSmartersPro/3.1.5 (Android; Mobile)";
    public static final int MAX_LIVE_FALLBACK_CANDIDATES = 10;

    private LiveStreamHelper() {
    }

    /** Returns true when {@code url} looks like an Xtream {@code /live/<user>/<pass>/<id>} stream. */
    public static boolean isXtreamLiveUrl(@Nullable String url) {
        if (url == null) return false;
        String lower = url.trim().toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return false;
        }
        try {
            URI uri = URI.create(url.trim());
            String path = uri.getRawPath();
            return path != null && path.toLowerCase(Locale.ROOT).contains("/live/");
        } catch (Exception ignored) {
            return lower.contains("/live/");
        }
    }

    /** Returns true when {@code url} is an HTTP(S) IPTV stream (live/VOD/timeshift/HLS/TS). */
    public static boolean isIptvUrl(@Nullable String url) {
        if (url == null) return false;
        String lower = url.trim().toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return false;
        }
        if (lower.contains("googlevideo.com") || lower.contains("youtube.com") || lower.contains("youtu.be")) {
            return false;
        }
        return lower.contains("/live/")
                || lower.contains("/movie/")
                || lower.contains("/series/")
                || lower.contains("/timeshift/")
                || lower.endsWith(".ts")
                || lower.contains(".ts?")
                || lower.endsWith(".m3u8")
                || lower.contains(".m3u8?");
    }

    /**
     * Returns true when {@code resolveDirectUrlSync} should fall back from {@code HEAD} to {@code GET}.
     * Many IPTV edge proxies (including CDN-fronted hosts) return HTTP 502
     * on {@code HEAD} while responding normally to {@code GET}.
     */
    public static boolean shouldRetryGetAfterHead(int headResponseCode) {
        return headResponseCode < 200 || headResponseCode >= 400;
    }

    /**
     * Picks a User-Agent for Media3's {@code DefaultHttpDataSource} when the caller did not supply one.
     * Returns {@code null} if {@code customHeaders} already specifies {@code User-Agent} (case-insensitive)
     * or if the URL is a non-IPTV web/YouTube URL that should keep Media3's default agent.
     */
    @Nullable
    public static String selectInitialLiveUserAgent(@Nullable String url,
                                                    @Nullable Map<String, String> customHeaders) {
        if (hasHeaderIgnoreCase(customHeaders, "User-Agent")) {
            return null;
        }
        if (isIptvUrl(url)) {
            return IPTV_USER_AGENT;
        }
        return null;
    }

    static boolean hasHeaderIgnoreCase(@Nullable Map<String, String> headers, @Nullable String targetKey) {
        if (headers == null || headers.isEmpty() || targetKey == null) return false;
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() != null
                    && targetKey.equalsIgnoreCase(entry.getKey().trim())
                    && entry.getValue() != null
                    && !entry.getValue().trim().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Normalizes an IPTV item's {@code containerExt} by section so live streams never default to or
     * preserve {@code "mp4"} (which Xtream panels reject with HTTP 407 Proxy Auth Required).
     */
    @NonNull
    public static String normalizeContainerExt(@Nullable String section, @Nullable String containerExt) {
        String ext = containerExt == null ? "" : containerExt.trim();
        if ("vod".equalsIgnoreCase(section) || "series".equalsIgnoreCase(section)) {
            return ext.isEmpty() ? "mp4" : ext;
        }
        if (ext.isEmpty() || "mp4".equalsIgnoreCase(ext)) {
            return "ts";
        }
        return ext;
    }

    /**
     * Rewrites malformed Xtream {@code /live/.../<id>.mp4} URLs to {@code .ts} while preserving
     * query parameters and leaving VOD, series, timeshift, local, {@code .ts}, and {@code .m3u8} URLs untouched.
     */
    @Nullable
    public static String sanitizeXtreamLiveUrl(@Nullable String url) {
        if (url == null) return null;
        String trimmed = url.trim();
        if (!isXtreamLiveUrl(trimmed)) return url;
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.contains("/movie/")
                || lower.contains("/series/")
                || lower.contains("/vod/")
                || lower.contains("/timeshift/")) {
            return url;
        }
        int qIdx = trimmed.indexOf('?');
        String basePart = qIdx >= 0 ? trimmed.substring(0, qIdx) : trimmed;
        String queryPart = qIdx >= 0 ? trimmed.substring(qIdx) : "";
        if (basePart.toLowerCase(Locale.ROOT).endsWith(".mp4")) {
            return basePart.substring(0, basePart.length() - 4) + ".ts" + queryPart;
        }
        return url;
    }

    static boolean hasUnsupportedLiveExtension(@NonNull String cleanUrl) {
        if (!isXtreamLiveUrl(cleanUrl)) return false;
        int qIdx = cleanUrl.indexOf('?');
        String basePart = qIdx >= 0 ? cleanUrl.substring(0, qIdx) : cleanUrl;
        String baseLower = basePart.toLowerCase(Locale.ROOT);
        if (baseLower.endsWith(".ts") || baseLower.endsWith(".m3u8")) {
            return false;
        }
        int lastSlash = basePart.lastIndexOf('/');
        String tail = lastSlash >= 0 ? basePart.substring(lastSlash + 1) : basePart;
        int dot = tail.lastIndexOf('.');
        return dot > 0 && dot < tail.length() - 1;
    }

    /**
     * Toggles an Xtream live stream URL between {@code .ts} and {@code .m3u8} (or repairs an
     * unsupported live container extension such as {@code .mp4} to {@code .m3u8}) while preserving
     * scheme, host, port, credentials, stream ID, and query string.
     */
    @Nullable
    public static String toggleLiveFormat(@Nullable String url) {
        if (url == null) return null;
        String trimmed = url.trim();
        if (trimmed.isEmpty()) return null;
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("file://")
                || lower.startsWith("content://")
                || lower.contains("/movie/")
                || lower.contains("/series/")
                || lower.contains("/vod/")
                || lower.contains("/timeshift/")) {
            return null;
        }
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return null;
        }

        int qIdx = trimmed.indexOf('?');
        String basePart = qIdx >= 0 ? trimmed.substring(0, qIdx) : trimmed;
        String queryPart = qIdx >= 0 ? trimmed.substring(qIdx) : "";
        String baseLower = basePart.toLowerCase(Locale.ROOT);

        if (baseLower.endsWith(".ts")) {
            return basePart.substring(0, basePart.length() - 3) + ".m3u8" + queryPart;
        }
        if (baseLower.endsWith(".m3u8")) {
            return basePart.substring(0, basePart.length() - 5) + ".ts" + queryPart;
        }
        if (isXtreamLiveUrl(trimmed)) {
            int lastSlash = basePart.lastIndexOf('/');
            String tail = lastSlash >= 0 ? basePart.substring(lastSlash + 1) : basePart;
            if (!tail.isEmpty()) {
                int dot = tail.lastIndexOf('.');
                if (dot < 0) {
                    return basePart + ".m3u8" + queryPart;
                }
                if (dot > 0) {
                    String stem = basePart.substring(0, lastSlash + 1 + dot);
                    return stem + ".m3u8" + queryPart;
                }
            }
        }
        return null;
    }

    /**
     * Rewrites {@code url}'s scheme + authority (host[:port]) to {@code targetServerBase},
     * keeping the original path and query intact.
     */
    @Nullable
    public static String rewriteServerBase(@Nullable String url, @Nullable String targetServerBase) {
        if (url == null || targetServerBase == null) return null;
        String trimmedUrl = url.trim();
        String normTarget = normalizeBaseUrl(targetServerBase);
        if (trimmedUrl.isEmpty() || normTarget.isEmpty()) return null;

        try {
            URI src = URI.create(trimmedUrl);
            if (src.getHost() == null || src.getHost().isEmpty()) return null;
            String rawPath = src.getRawPath();
            if (rawPath == null || rawPath.isEmpty()) rawPath = "/";
            String rawQuery = src.getRawQuery();
            StringBuilder out = new StringBuilder(normTarget).append(rawPath);
            if (rawQuery != null && !rawQuery.isEmpty()) {
                out.append('?').append(rawQuery);
            }
            return out.toString();
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * Builds an ordered, deduplicated list of fallback stream URLs for live playback recovery.
     *
     * <p>The returned list excludes {@code currentUrl} itself and prioritizes:
     * <ol>
     *   <li>If {@code prioritizeHostSwitch} is true (HTTP/TCP failure), other healthy mirrors first
     *       (e.g., a Cloudflare-proxied HTTP &amp; HTTPS mirror) before same-host format switches.</li>
     *   <li>Otherwise, alternate format on the current host ({@code .ts &lt;-&gt; .m3u8}) first,
     *       followed by mirrors in both original and alternate formats.</li>
     * </ol>
     */
    @NonNull
    public static List<String> buildLiveFallbackUrls(@Nullable String currentUrl,
                                                     @Nullable String subscriptionServer,
                                                     @Nullable List<String> mirrors,
                                                     boolean prioritizeHostSwitch) {
        List<String> out = new ArrayList<>();
        if (currentUrl == null) return out;
        String cleanCurrent = currentUrl.trim();
        if (cleanCurrent.isEmpty()) return out;

        String lowerCurrent = cleanCurrent.toLowerCase(Locale.ROOT);
        if (!lowerCurrent.startsWith("http://") && !lowerCurrent.startsWith("https://")) {
            return out;
        }

        Set<String> seen = new LinkedHashSet<>();
        seen.add(cleanCurrent);

        boolean unsupportedLiveExt = hasUnsupportedLiveExtension(cleanCurrent);
        String altFormatUrl = toggleLiveFormat(cleanCurrent);
        String secondLiveUrl = (unsupportedLiveExt && altFormatUrl != null)
                ? toggleLiveFormat(altFormatUrl)
                : null;
        List<String> orderedMirrorBases = collectOrderedMirrorBases(cleanCurrent, subscriptionServer, mirrors);

        if (unsupportedLiveExt) {
            if (!prioritizeHostSwitch) {
                addUnique(out, seen, altFormatUrl);
                addUnique(out, seen, secondLiveUrl);
            }
            boolean currentHostAdded = !prioritizeHostSwitch;
            for (String mirrorBase : orderedMirrorBases) {
                if (out.size() >= MAX_LIVE_FALLBACK_CANDIDATES) break;
                if (!currentHostAdded && isDeprioritizedMirror(mirrorBase)) {
                    addUnique(out, seen, altFormatUrl);
                    addUnique(out, seen, secondLiveUrl);
                    currentHostAdded = true;
                    if (out.size() >= MAX_LIVE_FALLBACK_CANDIDATES) break;
                }
                if (altFormatUrl != null) {
                    addUnique(out, seen, rewriteServerBase(altFormatUrl, mirrorBase));
                }
                if (out.size() >= MAX_LIVE_FALLBACK_CANDIDATES) break;
                if (secondLiveUrl != null) {
                    addUnique(out, seen, rewriteServerBase(secondLiveUrl, mirrorBase));
                }
            }
            if (!currentHostAdded && out.size() < MAX_LIVE_FALLBACK_CANDIDATES) {
                addUnique(out, seen, altFormatUrl);
                addUnique(out, seen, secondLiveUrl);
            }
            return out;
        }

        if (!prioritizeHostSwitch && altFormatUrl != null) {
            addUnique(out, seen, altFormatUrl);
        }

        for (String mirrorBase : orderedMirrorBases) {
            if (out.size() >= MAX_LIVE_FALLBACK_CANDIDATES) break;
            String sameFormatMirror = rewriteServerBase(cleanCurrent, mirrorBase);
            addUnique(out, seen, sameFormatMirror);
            if (out.size() >= MAX_LIVE_FALLBACK_CANDIDATES) break;
            if (altFormatUrl != null) {
                String altFormatMirror = rewriteServerBase(altFormatUrl, mirrorBase);
                addUnique(out, seen, altFormatMirror);
            }
        }

        if (prioritizeHostSwitch && altFormatUrl != null && out.size() < MAX_LIVE_FALLBACK_CANDIDATES) {
            addUnique(out, seen, altFormatUrl);
        }

        return out;
    }

    /** Hosts tried last. Empty in the public build: add your own hosts here. */
    private static final String[] DEPRIORITIZED_HOSTS = new String[]{};

    private static boolean isDeprioritizedMirror(@Nullable String baseUrl) {
        if (baseUrl == null) return false;
        String hk = IptvApiClient.getHostKey(baseUrl);
        for (String h : DEPRIORITIZED_HOSTS) {
            if (hk.equalsIgnoreCase(h)) return true;
        }
        return false;
    }

    @NonNull
    public static List<String> buildLiveFallbackUrls(@Nullable String currentUrl,
                                                     @Nullable String subscriptionServer,
                                                     @Nullable List<String> mirrors) {
        return buildLiveFallbackUrls(currentUrl, subscriptionServer, mirrors, false);
    }

    private static List<String> collectOrderedMirrorBases(String currentUrl,
                                                          @Nullable String subscriptionServer,
                                                          @Nullable List<String> mirrors) {
        String currentBase = extractBaseUrl(currentUrl);
        String currentHostKey = IptvApiClient.getHostKey(currentUrl);

        List<String> raw = new ArrayList<>();
        if (subscriptionServer != null && !subscriptionServer.trim().isEmpty()) {
            raw.add(subscriptionServer.trim());
        }
        List<String> resolved = IptvStore.resolveSubscriptionMirrors(
                (subscriptionServer != null && !subscriptionServer.trim().isEmpty()) ? subscriptionServer : currentUrl,
                mirrors);
        for (String m : resolved) {
            if (m != null && !m.trim().isEmpty()) {
                raw.add(m.trim());
            }
        }

        // If the current URL itself is on a cf.* host over HTTP, also include its HTTPS endpoint (and vice versa).
        if (!currentBase.isEmpty() && currentHostKey.startsWith("cf.")) {
            if (currentBase.startsWith("http://")) {
                raw.add("https://" + currentBase.substring(7));
            } else if (currentBase.startsWith("https://")) {
                raw.add("http://" + currentBase.substring(8));
            }
        }

        List<String> cloudflarePreferred = new ArrayList<>();
        List<String> standardMirrors = new ArrayList<>();
        List<String> deprioritized = new ArrayList<>();
        Set<String> seenBases = new LinkedHashSet<>();

        for (String entry : raw) {
            String norm = normalizeBaseUrl(entry);
            if (norm.isEmpty()) continue;
            if (!seenBases.add(norm.toLowerCase(Locale.ROOT))) continue;

            String hk = IptvApiClient.getHostKey(norm);
            if (norm.equalsIgnoreCase(currentBase)) {
                // Keep currentBase only as a same-host target if no mirror exists (handled via altFormatUrl)
                continue;
            }
            if (isDeprioritizedMirror(norm)) {
                deprioritized.add(norm);
            } else if (hk.startsWith("cf.")) {
                cloudflarePreferred.add(norm);
            } else {
                standardMirrors.add(norm);
            }
        }

        List<String> ordered = new ArrayList<>(
                cloudflarePreferred.size() + standardMirrors.size() + deprioritized.size());
        ordered.addAll(cloudflarePreferred);
        ordered.addAll(standardMirrors);
        ordered.addAll(deprioritized);
        return ordered;
    }

    static String normalizeBaseUrl(@Nullable String serverOrUrl) {
        if (serverOrUrl == null) return "";
        String s = serverOrUrl.trim();
        if (s.isEmpty()) return "";
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = "http://" + s;
        }
        try {
            URI uri = URI.create(s);
            if (uri.getScheme() != null && uri.getHost() != null && !uri.getHost().isEmpty()) {
                String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
                String host = uri.getHost().toLowerCase(Locale.ROOT);
                int port = uri.getPort();
                boolean omitPort = port <= 0
                        || ("http".equals(scheme) && port == 80)
                        || ("https".equals(scheme) && port == 443);
                return scheme + "://" + host + (omitPort ? "" : (":" + port));
            }
        } catch (Exception ignored) {
        }
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    private static String extractBaseUrl(@Nullable String url) {
        if (url == null) return "";
        try {
            URI uri = URI.create(url.trim());
            if (uri.getScheme() == null || uri.getHost() == null) return "";
            String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            int port = uri.getPort();
            boolean omitPort = port <= 0
                    || ("http".equals(scheme) && port == 80)
                    || ("https".equals(scheme) && port == 443);
            return scheme + "://" + host + (omitPort ? "" : (":" + port));
        } catch (Exception ignored) {
            return "";
        }
    }

    private static void addUnique(List<String> out, Set<String> seen, @Nullable String candidate) {
        if (candidate == null || candidate.trim().isEmpty()) return;
        if (out.size() >= MAX_LIVE_FALLBACK_CANDIDATES) return;
        if (seen.add(candidate)) {
            out.add(candidate);
        }
    }
}
