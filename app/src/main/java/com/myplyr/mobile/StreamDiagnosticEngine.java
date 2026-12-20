package com.myplyr.mobile;

import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Milestone 5 — Feature 12: Stream Diagnostic & Speed Test Engine.
 *
 * Implements a genuine 4-phase diagnostic workflow:
 * 1. Ping / TTFB measurement (latency to server handshake)
 * 2. HTTP status code & response headers extraction (Server, Content-Type, etc.)
 * 3. Throughput measurement (download bitrate in Mbps)
 * 4. HLS manifest & format validation (#EXTM3U, .mp4, .mkv)
 */
public class StreamDiagnosticEngine {

    public static final String DEFAULT_USER_AGENT = "IPTVSmartersPro/3.1.5 (Android; Mobile)";
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 10000;
    private static final int MAX_REDIRECT_DEPTH = 3;
    private static final long MAX_TEST_DURATION_NS = 5000L * 1_000_000L; // 5.0 seconds
    private static final long MAX_DOWNLOAD_BYTES = 30L * 1024 * 1024;    // 30 MB

    // ==========================================
    // RESULT DTO (Matches ContractHarness)
    // ==========================================
    public static class StreamDiagnosticResult {
        public String streamUrl;
        public long ttfbMs = -1;
        public int httpStatusCode = -1;
        public Map<String, String> responseHeaders = new LinkedHashMap<>();
        public double throughputMbps = 0.0;
        public boolean isHlsValid = false;
        public String recommendation = "";
        public boolean isSuccess = false;

        public String getHeader(String key) {
            if (responseHeaders == null || key == null) return null;
            for (Map.Entry<String, String> e : responseHeaders.entrySet()) {
                if (key.equalsIgnoreCase(e.getKey())) return e.getValue();
            }
            return null;
        }

        public String getServer() {
            String s = getHeader("Server");
            return s != null ? s : "Unknown";
        }

        public String getContentType() {
            String ct = getHeader("Content-Type");
            return ct != null ? ct : "Unknown";
        }
    }

    // ==========================================
    // CALLBACK INTERFACE
    // ==========================================
    public interface DiagnosticCallback {
        /**
         * Dispatched when starting or advancing through diagnostic phases:
         * 1: Ping / TTFB
         * 2: Server Headers & Status
         * 3: Throughput Bitrate
         * 4: Manifest & Health
         */
        default void onProgress(int phase, String statusMessage) {
            onProgress(phase, phase * 25, statusMessage);
        }

        void onProgress(int phase, int progressPercent, String statusMessage);

        void onComplete(StreamDiagnosticResult result);
    }

    // ==========================================
    // THREADING & LIFECYCLE
    // ==========================================
    private final ExecutorService executor;
    private final Handler mainHandler;
    private final AtomicBoolean isCancelled = new AtomicBoolean(false);
    private volatile HttpURLConnection activeConnection;
    private volatile Future<?> activeFuture;

    public StreamDiagnosticEngine() {
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "StreamDiagWorker");
            t.setDaemon(true);
            return t;
        });
        Handler h = null;
        try {
            if (Looper.getMainLooper() != null) {
                h = new Handler(Looper.getMainLooper());
            }
        } catch (Exception ignored) {
        }
        this.mainHandler = h;
    }

    /**
     * Runs the 4-phase diagnostic asynchronously on the background thread.
     */
    public void runDiagnostic(final String streamUrl, final DiagnosticCallback callback) {
        cancel();
        isCancelled.set(false);

        activeFuture = executor.submit(() -> {
            StreamDiagnosticResult result = new StreamDiagnosticResult();
            result.streamUrl = streamUrl;

            if (streamUrl == null || streamUrl.trim().isEmpty() ||
                    (!streamUrl.startsWith("http://") && !streamUrl.startsWith("https://"))) {
                result.isSuccess = false;
                result.recommendation = "Invalid or missing stream URL";
                postComplete(callback, result);
                return;
            }

            HttpURLConnection conn = null;
            InputStream in = null;
            String manifestContent = null;
            String targetMediaUrl = streamUrl;

            try {
                // ----------------------------------------------------
                // Phase 1: Ping / TTFB Measurement
                // ----------------------------------------------------
                postProgress(callback, 1, 15, "Phase 1/4: Measuring latency (TTFB)…");
                long startMs = System.currentTimeMillis();
                conn = openConnectionWithRedirects(streamUrl, 0);
                activeConnection = conn;

                int code = conn.getResponseCode();
                long ttfb = System.currentTimeMillis() - startMs;
                result.ttfbMs = Math.max(1L, ttfb);
                result.httpStatusCode = code;

                if (isCancelled.get()) return;

                // ----------------------------------------------------
                // Phase 2: Response Headers Extraction
                // ----------------------------------------------------
                postProgress(callback, 2, 40, "Phase 2/4: Reading server headers and status…");
                Map<String, List<String>> rawHeaders = conn.getHeaderFields();
                if (rawHeaders != null) {
                    for (Map.Entry<String, List<String>> entry : rawHeaders.entrySet()) {
                        String key = entry.getKey();
                        if (key != null && entry.getValue() != null && !entry.getValue().isEmpty()) {
                            result.responseHeaders.put(key, String.join(", ", entry.getValue()));
                        }
                    }
                }

                if (isCancelled.get()) return;

                // Check if connection succeeded
                if (code >= 200 && code < 400) {
                    boolean direct = isDirectMedia(streamUrl);
                    if (!direct) {
                        // Read manifest content for HLS validation & segment extraction
                        in = conn.getInputStream();
                        manifestContent = readText(in, 512 * 1024, 8000);
                        closeQuietly(in);
                        in = null;
                        closeConnection(conn);
                        conn = null;
                        activeConnection = null;

                        // Check if multivariant master playlist or media playlist
                        if (manifestContent != null && manifestContent.contains("#EXTM3U")) {
                            String seg = extractMediaSegmentUrl(streamUrl, manifestContent);
                            if (seg != null && !seg.isEmpty()) {
                                targetMediaUrl = seg;
                            }
                        }
                    }
                } else {
                    // Non-2xx/3xx status: read error body if available
                    try {
                        InputStream err = conn.getErrorStream();
                        if (err != null) {
                            manifestContent = readText(err, 64 * 1024, 3000);
                            closeQuietly(err);
                        }
                    } catch (Exception ignored) {}
                }

                if (isCancelled.get()) return;

                // ----------------------------------------------------
                // Phase 3: Download Throughput Measurement
                // ----------------------------------------------------
                postProgress(callback, 3, 65, "Phase 3/4: Measuring download throughput…");
                double throughput = 0.0;
                if (result.httpStatusCode >= 200 && result.httpStatusCode < 300) {
                    throughput = measureThroughput(targetMediaUrl);
                }
                result.throughputMbps = throughput;

                if (isCancelled.get()) return;

                // ----------------------------------------------------
                // Phase 4: Manifest Validation & Recommendation
                // ----------------------------------------------------
                postProgress(callback, 4, 90, "Phase 4/4: Validating stream manifest and segments…");

                StreamDiagnosticResult evaluated = evaluate(
                        streamUrl, result.ttfbMs, result.httpStatusCode,
                        result.responseHeaders, result.throughputMbps, manifestContent);

                if (!isCancelled.get()) {
                    postProgress(callback, 4, 100, "Diagnostic completed successfully");
                    postComplete(callback, evaluated);
                }

            } catch (Exception e) {
                if (!isCancelled.get()) {
                    result.isSuccess = false;
                    result.recommendation = "Connection failed: " +
                            (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                    postComplete(callback, result);
                }
            } finally {
                closeQuietly(in);
                closeConnection(conn);
                activeConnection = null;
            }
        });
    }

    public void cancel() {
        isCancelled.set(true);
        if (activeFuture != null) {
            activeFuture.cancel(true);
        }
        HttpURLConnection conn = activeConnection;
        if (conn != null) {
            new Thread(() -> {
                try { conn.disconnect(); } catch (Exception ignored) {}
            }, "DiagDisconnect").start();
        }
    }

    public void release() {
        cancel();
        executor.shutdownNow();
    }

    // ==========================================
    // CANONICAL EVALUATION LOGIC (Matches ContractHarness verbatim)
    // ==========================================
    public static StreamDiagnosticResult evaluate(
            String streamUrl, long ttfbMs, int httpStatusCode,
            Map<String, String> headers, double throughputMbps, String manifestContent) {
        StreamDiagnosticResult res = new StreamDiagnosticResult();
        res.streamUrl = streamUrl;
        res.ttfbMs = ttfbMs;
        res.httpStatusCode = httpStatusCode;
        if (headers != null) res.responseHeaders.putAll(headers);
        res.throughputMbps = throughputMbps;

        if (manifestContent != null && manifestContent.contains("#EXTM3U")) {
            res.isHlsValid = true;
        } else if (streamUrl != null && (streamUrl.endsWith(".mp4") || streamUrl.endsWith(".mkv") || isDirectMedia(streamUrl))) {
            res.isHlsValid = true; // non-HLS direct media
        } else {
            res.isHlsValid = false;
        }

        if (httpStatusCode >= 200 && httpStatusCode < 300 && res.isHlsValid && throughputMbps > 2.0) {
            res.isSuccess = true;
            if (throughputMbps >= 20.0) {
                res.recommendation = "Excellent server performance (4K ready)";
            } else if (throughputMbps >= 8.0) {
                res.recommendation = "Good server performance (1080p stable)";
            } else {
                res.recommendation = "Moderate bitrate (720p stable)";
            }
        } else {
            res.isSuccess = false;
            if (httpStatusCode == 401 || httpStatusCode == 403) {
                res.recommendation = "Authentication failed (expired account or invalid credentials)";
            } else if (httpStatusCode == 404) {
                res.recommendation = "Stream not found on server (404)";
            } else if (!res.isHlsValid) {
                res.recommendation = "Invalid or corrupted HLS manifest";
            } else {
                res.recommendation = "Poor stream performance, high buffering risk";
            }
        }
        return res;
    }

    public static StreamDiagnosticResult evaluateStreamDiagnostic(
            String streamUrl, long ttfbMs, int httpStatusCode,
            Map<String, String> headers, double throughputMbps, String manifestContent) {
        return evaluate(streamUrl, ttfbMs, httpStatusCode, headers, throughputMbps, manifestContent);
    }

    // ==========================================
    // INTERNAL HELPERS
    // ==========================================
    public static boolean isDirectMedia(String url) {
        if (url == null) return false;
        String clean = url.toLowerCase();
        int q = clean.indexOf('?');
        if (q != -1) clean = clean.substring(0, q);
        int h = clean.indexOf('#');
        if (h != -1) clean = clean.substring(0, h);
        return clean.endsWith(".mp4") || clean.endsWith(".mkv") || clean.endsWith(".ts") || clean.endsWith(".avi");
    }

    private HttpURLConnection openConnectionWithRedirects(String urlStr, int depth) throws Exception {
        if (depth > MAX_REDIRECT_DEPTH) {
            throw new IllegalStateException("Too many redirects: " + depth);
        }
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", DEFAULT_USER_AGENT);
        conn.setRequestProperty("Accept", "*/*");
        conn.setRequestProperty("Connection", "keep-alive");

        int code = conn.getResponseCode();
        if ((code == 301 || code == 302 || code == 303 || code == 307 || code == 308) && depth < MAX_REDIRECT_DEPTH) {
            String loc = conn.getHeaderField("Location");
            if (loc != null && !loc.trim().isEmpty()) {
                conn.disconnect();
                URL base = new URL(urlStr);
                URL resolved = new URL(base, loc);
                return openConnectionWithRedirects(resolved.toString(), depth + 1);
            }
        }
        return conn;
    }

    private double measureThroughput(String downloadUrl) {
        if (downloadUrl == null || downloadUrl.isEmpty() || isCancelled.get()) {
            return 0.0;
        }
        HttpURLConnection mediaConn = null;
        InputStream in = null;
        try {
            mediaConn = openConnectionWithRedirects(downloadUrl, 0);
            activeConnection = mediaConn;
            int code = mediaConn.getResponseCode();
            if (code < 200 || code >= 400 || isCancelled.get()) {
                return 0.0;
            }
            in = mediaConn.getInputStream();
            byte[] buffer = new byte[64 * 1024];
            long totalBytes = 0;
            long startNano = System.nanoTime();

            while (!isCancelled.get()) {
                int read = in.read(buffer);
                if (read < 0) break;
                totalBytes += read;
                long elapsedNano = System.nanoTime() - startNano;
                if (elapsedNano >= MAX_TEST_DURATION_NS || totalBytes >= MAX_DOWNLOAD_BYTES) {
                    break;
                }
            }
            long elapsedNano = System.nanoTime() - startNano;
            double elapsedSec = Math.max(0.05, elapsedNano / 1_000_000_000.0);
            double mbps = (totalBytes * 8.0) / (elapsedSec * 1_000_000.0);
            return Math.round(mbps * 100.0) / 100.0;
        } catch (Exception ignored) {
            return 0.0;
        } finally {
            closeQuietly(in);
            closeConnection(mediaConn);
        }
    }

    public static String extractMediaSegmentUrl(String playlistUrl, String playlistContent) {
        if (playlistContent == null || playlistUrl == null) return null;

        // If Master multivariant playlist with child streams
        if (playlistContent.contains("#EXT-X-STREAM-INF")) {
            String variantUrl = null;
            for (String line : playlistContent.split("\\r?\\n")) {
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("#")) continue;
                variantUrl = t;
                break; // Use the first available variant stream
            }
            if (variantUrl != null) {
                try {
                    String fullVariant = new URL(new URL(playlistUrl), variantUrl).toString();
                    HttpURLConnection varConn = (HttpURLConnection) new URL(fullVariant).openConnection();
                    varConn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                    varConn.setReadTimeout(READ_TIMEOUT_MS);
                    varConn.setRequestProperty("User-Agent", DEFAULT_USER_AGENT);
                    int c = varConn.getResponseCode();
                    if (c >= 200 && c < 300) {
                        InputStream vin = varConn.getInputStream();
                        String varContent = readText(vin, 256 * 1024, 5000);
                        closeQuietly(vin);
                        varConn.disconnect();
                        return extractMediaSegmentUrl(fullVariant, varContent);
                    }
                } catch (Exception ignored) {}
            }
        }

        // Media playlist: find the last non-comment segment
        String last = null;
        for (String line : playlistContent.split("\\r?\\n")) {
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
        if (in == null) return "";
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

    private void postProgress(DiagnosticCallback cb, int phase, int progressPercent, String message) {
        if (cb == null) return;
        dispatch(() -> cb.onProgress(phase, progressPercent, message));
    }

    private void postComplete(DiagnosticCallback cb, StreamDiagnosticResult result) {
        if (cb == null) return;
        dispatch(() -> cb.onComplete(result));
    }

    private void dispatch(Runnable r) {
        if (mainHandler != null) {
            try {
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    r.run();
                } else {
                    mainHandler.post(r);
                }
            } catch (Exception ignored) {
                r.run();
            }
        } else {
            r.run();
        }
    }

    private static void closeQuietly(InputStream in) {
        if (in != null) {
            try { in.close(); } catch (Exception ignored) {}
        }
    }

    private static void closeConnection(HttpURLConnection c) {
        if (c != null) {
            try { c.disconnect(); } catch (Exception ignored) {}
        }
    }
}
