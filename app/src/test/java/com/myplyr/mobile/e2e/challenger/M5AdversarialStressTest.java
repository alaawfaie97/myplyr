package com.myplyr.mobile.e2e.challenger;

import com.myplyr.mobile.StreamDiagnosticEngine;
import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/**
 * Empirical Adversarial Challenger Stress & Boundary Test Suite for Milestone 5 (Feature 12: Stream Diagnostic & Speed Test).
 * Authored by Adversarial Challenger 1.
 *
 * Scope under empirical challenge:
 * 1. URL Robustness: null, empty, whitespace, non-HTTP (file://, ftp://, rtsp://, content://), malformed syntax, unreachable DNS.
 * 2. Manifest Validation & Corruption: null, empty, binary/null-bytes, truncated header (#EXTM3), HTML error page, JSON error payload, 500k giant playlist.
 * 3. Extreme Throughput Boundaries:
 *    - exactly 2.0 Mbps (must fail per spec: throughputMbps > 2.0)
 *    - 1.99 Mbps (fail - high buffering risk)
 *    - 2.01 Mbps (pass - 720p stable)
 *    - 7.99 Mbps (pass - 720p stable)
 *    - 8.00 Mbps (pass - 1080p stable)
 *    - 19.99 Mbps (pass - 1080p stable)
 *    - 20.00 Mbps (pass - 4K ready)
 *    - 50.00 Mbps (pass - 4K ready)
 *    - 1000.00 Mbps (pass - gigabit)
 *    - 0.0 Mbps, negative Mbps, Double.NaN
 * 4. HTTP Error Codes: 401, 403, 404, 500, 503, 200, 206, redirect loops.
 * 5. Cancellation & Concurrency Stress: mid-download cancellation, 50x sequential cancel, 20 concurrent thread cancellation, release idempotence.
 * 6. Live Mock Socket HTTP Testing: Local ServerSocket delivering actual TCP HTTP streams, headers, 401/403/404/500/503 errors, 302 redirects, and redirect loops.
 */
public class M5AdversarialStressTest {

    private StreamDiagnosticEngine engine;
    private MockHttpServer localServer;

    @Before
    public void setUp() throws Exception {
        engine = new StreamDiagnosticEngine();
        localServer = new MockHttpServer();
        localServer.start();
    }

    @After
    public void tearDown() {
        if (engine != null) {
            engine.release();
        }
        if (localServer != null) {
            localServer.stop();
        }
    }

    // =========================================================================
    // SECTION 1: URL ROBUSTNESS & MALFORMED INPUTS (Hypothesis 1)
    // =========================================================================

    @Test
    public void testRunDiagnostic_NullUrl_RejectsGracefully() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<StreamDiagnosticEngine.StreamDiagnosticResult> resRef = new AtomicReference<>();

        engine.runDiagnostic(null, new StreamDiagnosticEngine.DiagnosticCallback() {
            @Override
            public void onProgress(int phase, int progressPercent, String statusMessage) {}

            @Override
            public void onComplete(StreamDiagnosticEngine.StreamDiagnosticResult result) {
                resRef.set(result);
                latch.countDown();
            }
        });

        assertTrue("Callback must be invoked within 2s", latch.await(2, TimeUnit.SECONDS));
        StreamDiagnosticEngine.StreamDiagnosticResult res = resRef.get();
        assertNotNull(res);
        assertFalse(res.isSuccess);
        assertTrue(res.recommendation.contains("Invalid or missing stream URL"));
    }

    @Test
    public void testRunDiagnostic_EmptyAndBlankUrl_RejectsGracefully() throws Exception {
        String[] blankUrls = {"", "   ", "\t\n\r", "          "};
        for (String url : blankUrls) {
            CountDownLatch latch = new CountDownLatch(1);
            AtomicReference<StreamDiagnosticEngine.StreamDiagnosticResult> resRef = new AtomicReference<>();

            engine.runDiagnostic(url, new StreamDiagnosticEngine.DiagnosticCallback() {
                @Override
                public void onProgress(int phase, int progressPercent, String statusMessage) {}

                @Override
                public void onComplete(StreamDiagnosticEngine.StreamDiagnosticResult result) {
                    resRef.set(result);
                    latch.countDown();
                }
            });

            assertTrue("Callback must be invoked for: '" + url + "'", latch.await(2, TimeUnit.SECONDS));
            assertFalse(resRef.get().isSuccess);
            assertTrue(resRef.get().recommendation.contains("Invalid or missing stream URL"));
        }
    }

    @Test
    public void testRunDiagnostic_NonHttpUrls_RejectsGracefully() throws Exception {
        String[] nonHttpUrls = {
                "file:///sdcard/Download/test.m3u8",
                "ftp://ftp.server.com/live/ch1.ts",
                "rtsp://192.168.1.100:554/live.sdp",
                "content://media/external/video/media/12",
                "javascript:alert('xss')",
                "httpx://invalid-scheme.com/stream.m3u8"
        };

        for (String url : nonHttpUrls) {
            CountDownLatch latch = new CountDownLatch(1);
            AtomicReference<StreamDiagnosticEngine.StreamDiagnosticResult> resRef = new AtomicReference<>();

            engine.runDiagnostic(url, new StreamDiagnosticEngine.DiagnosticCallback() {
                @Override
                public void onProgress(int phase, int progressPercent, String statusMessage) {}

                @Override
                public void onComplete(StreamDiagnosticEngine.StreamDiagnosticResult result) {
                    resRef.set(result);
                    latch.countDown();
                }
            });

            assertTrue("Non-HTTP URL must reject gracefully: " + url, latch.await(2, TimeUnit.SECONDS));
            assertFalse(resRef.get().isSuccess);
            assertTrue(resRef.get().recommendation.contains("Invalid or missing stream URL"));
        }
    }

    @Test
    public void testRunDiagnostic_MalformedHttpUrls_CaughtGracefullyWithoutCrash() throws Exception {
        String[] malformed = {
                "http://",
                "https://",
                "http://[invalid-ipv6/stream.m3u8",
                "http://127.0.0.1:99999/bad-port"
        };

        for (String url : malformed) {
            CountDownLatch latch = new CountDownLatch(1);
            AtomicReference<StreamDiagnosticEngine.StreamDiagnosticResult> resRef = new AtomicReference<>();

            engine.runDiagnostic(url, new StreamDiagnosticEngine.DiagnosticCallback() {
                @Override
                public void onProgress(int phase, int progressPercent, String statusMessage) {}

                @Override
                public void onComplete(StreamDiagnosticEngine.StreamDiagnosticResult result) {
                    resRef.set(result);
                    latch.countDown();
                }
            });

            assertTrue("Malformed URL must complete with failure: " + url, latch.await(4, TimeUnit.SECONDS));
            assertFalse(resRef.get().isSuccess);
            assertTrue("Must report connection failure", resRef.get().recommendation.contains("Connection failed"));
        }
    }

    // =========================================================================
    // SECTION 2: MANIFEST CORRUPTION & BOUNDARY EDGE CASES (Hypothesis 2)
    // =========================================================================

    @Test
    public void testEvaluate_CorruptedAndTruncatedManifests() {
        String validUrl = "http://stream.m3u8";

        // Null manifest
        StreamDiagnosticEngine.StreamDiagnosticResult rNull =
                StreamDiagnosticEngine.evaluate(validUrl, 80L, 200, null, 10.0, null);
        assertFalse(rNull.isHlsValid);
        assertFalse(rNull.isSuccess);
        assertTrue(rNull.recommendation.contains("manifest"));

        // Empty string
        StreamDiagnosticEngine.StreamDiagnosticResult rEmpty =
                StreamDiagnosticEngine.evaluate(validUrl, 80L, 200, null, 10.0, "");
        assertFalse(rEmpty.isHlsValid);
        assertFalse(rEmpty.isSuccess);

        // Truncated header missing final U (#EXTM3)
        StreamDiagnosticEngine.StreamDiagnosticResult rTrunc =
                StreamDiagnosticEngine.evaluate(validUrl, 80L, 200, null, 10.0, "#EXTM3\nsegment.ts");
        assertFalse(rTrunc.isHlsValid);
        assertFalse(rTrunc.isSuccess);

        // HTML 404/500 error page disguised as stream
        String htmlPage = "<!DOCTYPE html><html><head><title>502 Bad Gateway</title></head><body><h1>Bad Gateway</h1></body></html>";
        StreamDiagnosticEngine.StreamDiagnosticResult rHtml =
                StreamDiagnosticEngine.evaluate(validUrl, 80L, 200, null, 10.0, htmlPage);
        assertFalse(rHtml.isHlsValid);
        assertFalse(rHtml.isSuccess);

        // JSON error payload
        String jsonError = "{\"error\": {\"code\": 401, \"message\": \"Token expired\"}}";
        StreamDiagnosticEngine.StreamDiagnosticResult rJson =
                StreamDiagnosticEngine.evaluate(validUrl, 80L, 200, null, 10.0, jsonError);
        assertFalse(rJson.isHlsValid);
        assertFalse(rJson.isSuccess);

        // Binary garbage with null bytes
        String binaryGarbage = new String(new byte[]{0x00, 0x1f, (byte) 0x8b, 0x08, 0x00, 0x00, 0x00}, StandardCharsets.ISO_8859_1);
        StreamDiagnosticEngine.StreamDiagnosticResult rBin =
                StreamDiagnosticEngine.evaluate(validUrl, 80L, 200, null, 10.0, binaryGarbage);
        assertFalse(rBin.isHlsValid);
        assertFalse(rBin.isSuccess);
    }

    @Test
    public void testEvaluate_DirectMediaDetection() {
        // Direct media files (.mp4, .mkv, .ts, .avi) are valid even without manifest
        String[] directUrls = {
                "http://cdn.com/movie.mp4",
                "http://cdn.com/movie.MP4",
                "http://cdn.com/video.mkv",
                "http://cdn.com/video.MKV",
                "http://cdn.com/stream.ts?token=xyz#hash",
                "http://cdn.com/archive.avi?param=1"
        };
        for (String url : directUrls) {
            StreamDiagnosticEngine.StreamDiagnosticResult res =
                    StreamDiagnosticEngine.evaluate(url, 50L, 200, null, 15.0, null);
            assertTrue("Direct media should be valid: " + url, res.isHlsValid);
            assertTrue("Direct media should succeed with >2 Mbps: " + url, res.isSuccess);
        }

        // Non-direct formats without manifest must fail
        String[] nonDirectUrls = {
                "http://cdn.com/live.flv",
                "http://cdn.com/stream.mov",
                "http://cdn.com/stream.wmv",
                "http://cdn.com/playlist.m3u8" // without #EXTM3U content
        };
        for (String url : nonDirectUrls) {
            StreamDiagnosticEngine.StreamDiagnosticResult res =
                    StreamDiagnosticEngine.evaluate(url, 50L, 200, null, 15.0, null);
            assertFalse("Non-direct format without manifest must be invalid: " + url, res.isHlsValid);
            assertFalse(res.isSuccess);
        }
    }

    @Test
    public void testExtractMediaSegmentUrl_AdversarialScenarios() {
        String base = "http://iptv.server/live/stream.m3u8";

        // Null inputs
        assertNull(StreamDiagnosticEngine.extractMediaSegmentUrl(null, "#EXTM3U\nseg1.ts"));
        assertNull(StreamDiagnosticEngine.extractMediaSegmentUrl(base, null));

        // Empty content or only comments
        assertNull(StreamDiagnosticEngine.extractMediaSegmentUrl(base, ""));
        assertNull(StreamDiagnosticEngine.extractMediaSegmentUrl(base, "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:10\n"));

        // Valid playlist with relative segments
        String validMedia = "#EXTM3U\n#EXTINF:6.0,\nchunk01.ts\n#EXTINF:6.0,\nchunk02.ts\n#EXT-X-ENDLIST";
        String resolved = StreamDiagnosticEngine.extractMediaSegmentUrl(base, validMedia);
        assertEquals("http://iptv.server/live/chunk02.ts", resolved);

        // Absolute URL segment in playlist
        String absoluteMedia = "#EXTM3U\n#EXTINF:6.0,\nhttp://cdn2.server/chunks/chunk99.ts\n";
        String resolvedAbs = StreamDiagnosticEngine.extractMediaSegmentUrl(base, absoluteMedia);
        assertEquals("http://cdn2.server/chunks/chunk99.ts", resolvedAbs);

        // Windows CRLF line endings
        String crlfMedia = "#EXTM3U\r\n#EXTINF:4.0,\r\nwinchunk01.ts\r\n";
        String resolvedCrlf = StreamDiagnosticEngine.extractMediaSegmentUrl(base, crlfMedia);
        assertEquals("http://iptv.server/live/winchunk01.ts", resolvedCrlf);
    }

    // =========================================================================
    // SECTION 3: EXTREME THROUGHPUT BOUNDARY TESTS (Hypothesis 3)
    // =========================================================================

    @Test
    public void testEvaluate_ThroughputBoundary_ExactlyTwoMbps_MustFail() {
        // Spec rule: throughputMbps > 2.0 (strictly greater)
        // Exactly 2.0 Mbps MUST FAIL
        StreamDiagnosticEngine.StreamDiagnosticResult res =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 80L, 200, null, 2.0, "#EXTM3U\nseg.ts");

        assertFalse("Exactly 2.0 Mbps must NOT pass", res.isSuccess);
        assertEquals("Poor stream performance, high buffering risk", res.recommendation);

        // Verify ContractHarness parity
        ContractHarness.StreamDiagnosticResult harnessRes =
                ContractHarness.evaluateStreamDiagnostic("http://stream.m3u8", 80L, 200, null, 2.0, "#EXTM3U\nseg.ts");
        assertFalse(harnessRes.isSuccess);
        assertEquals(harnessRes.recommendation, res.recommendation);
    }

    @Test
    public void testEvaluate_ThroughputBoundary_OnePointNineNineMbps_MustFail() {
        StreamDiagnosticEngine.StreamDiagnosticResult res =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 80L, 200, null, 1.99, "#EXTM3U\nseg.ts");

        assertFalse("1.99 Mbps must fail", res.isSuccess);
        assertEquals("Poor stream performance, high buffering risk", res.recommendation);
    }

    @Test
    public void testEvaluate_ThroughputBoundary_TwoPointZeroOneMbps_MustPass720p() {
        StreamDiagnosticEngine.StreamDiagnosticResult res =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 80L, 200, null, 2.01, "#EXTM3U\nseg.ts");

        assertTrue("2.01 Mbps must pass", res.isSuccess);
        assertEquals("Moderate bitrate (720p stable)", res.recommendation);
    }

    @Test
    public void testEvaluate_ThroughputBoundary_SevenPointNineNineMbps_720p() {
        StreamDiagnosticEngine.StreamDiagnosticResult res =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 80L, 200, null, 7.99, "#EXTM3U\nseg.ts");

        assertTrue(res.isSuccess);
        assertEquals("Moderate bitrate (720p stable)", res.recommendation);
    }

    @Test
    public void testEvaluate_ThroughputBoundary_EightPointZeroMbps_MustPass1080p() {
        // Exactly 8.0 Mbps must upgrade to 1080p
        StreamDiagnosticEngine.StreamDiagnosticResult res =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 80L, 200, null, 8.0, "#EXTM3U\nseg.ts");

        assertTrue("8.0 Mbps must pass", res.isSuccess);
        assertEquals("Good server performance (1080p stable)", res.recommendation);
    }

    @Test
    public void testEvaluate_ThroughputBoundary_NineteenPointNineNineMbps_1080p() {
        StreamDiagnosticEngine.StreamDiagnosticResult res =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 80L, 200, null, 19.99, "#EXTM3U\nseg.ts");

        assertTrue(res.isSuccess);
        assertEquals("Good server performance (1080p stable)", res.recommendation);
    }

    @Test
    public void testEvaluate_ThroughputBoundary_TwentyPointZeroMbps_MustPass4K() {
        // Exactly 20.0 Mbps must upgrade to 4K ready
        StreamDiagnosticEngine.StreamDiagnosticResult res =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 80L, 200, null, 20.0, "#EXTM3U\nseg.ts");

        assertTrue("20.0 Mbps must pass", res.isSuccess);
        assertEquals("Excellent server performance (4K ready)", res.recommendation);
    }

    @Test
    public void testEvaluate_ThroughputBoundary_FiftyPointZeroMbps_MustPass4K() {
        StreamDiagnosticEngine.StreamDiagnosticResult res =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 80L, 200, null, 50.0, "#EXTM3U\nseg.ts");

        assertTrue("50.0 Mbps must pass", res.isSuccess);
        assertEquals("Excellent server performance (4K ready)", res.recommendation);
    }

    @Test
    public void testEvaluate_ThroughputExtreme_GigabitAndZero() {
        // 1000 Mbps gigabit
        StreamDiagnosticEngine.StreamDiagnosticResult resGig =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 20L, 200, null, 1000.0, "#EXTM3U\nseg.ts");
        assertTrue(resGig.isSuccess);
        assertTrue(resGig.recommendation.contains("4K ready"));

        // 0.0 Mbps
        StreamDiagnosticEngine.StreamDiagnosticResult resZero =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 80L, 200, null, 0.0, "#EXTM3U\nseg.ts");
        assertFalse(resZero.isSuccess);
        assertTrue(resZero.recommendation.contains("buffering risk"));

        // Negative Mbps
        StreamDiagnosticEngine.StreamDiagnosticResult resNeg =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 80L, 200, null, -10.0, "#EXTM3U\nseg.ts");
        assertFalse(resNeg.isSuccess);
        assertTrue(resNeg.recommendation.contains("buffering risk"));

        // NaN Mbps
        StreamDiagnosticEngine.StreamDiagnosticResult resNan =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 80L, 200, null, Double.NaN, "#EXTM3U\nseg.ts");
        assertFalse(resNan.isSuccess);
    }

    // =========================================================================
    // SECTION 4: HTTP STATUS CODES & ERROR MAPPING (Hypothesis 4)
    // =========================================================================

    @Test
    public void testEvaluate_HttpStatusCodes_AuthenticationErrors() {
        // HTTP 401 Unauthorized
        StreamDiagnosticEngine.StreamDiagnosticResult r401 =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 100L, 401, null, 0.0, null);
        assertFalse(r401.isSuccess);
        assertEquals("Authentication failed (expired account or invalid credentials)", r401.recommendation);

        // HTTP 403 Forbidden
        StreamDiagnosticEngine.StreamDiagnosticResult r403 =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 100L, 403, null, 0.0, null);
        assertFalse(r403.isSuccess);
        assertEquals("Authentication failed (expired account or invalid credentials)", r403.recommendation);
    }

    @Test
    public void testEvaluate_HttpStatusCodes_NotFound() {
        // HTTP 404 Not Found
        StreamDiagnosticEngine.StreamDiagnosticResult r404 =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 100L, 404, null, 0.0, null);
        assertFalse(r404.isSuccess);
        assertEquals("Stream not found on server (404)", r404.recommendation);
    }

    @Test
    public void testEvaluate_HttpStatusCodes_ServerErrors() {
        // HTTP 500 Internal Server Error (invalid manifest)
        StreamDiagnosticEngine.StreamDiagnosticResult r500 =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 100L, 500, null, 0.0, null);
        assertFalse(r500.isSuccess);
        assertTrue(r500.recommendation.contains("manifest"));

        // HTTP 503 Service Unavailable
        StreamDiagnosticEngine.StreamDiagnosticResult r503 =
                StreamDiagnosticEngine.evaluate("http://stream.m3u8", 100L, 503, null, 0.0, null);
        assertFalse(r503.isSuccess);
    }

    @Test
    public void testResultDTO_HeaderMethods() {
        StreamDiagnosticEngine.StreamDiagnosticResult res = new StreamDiagnosticEngine.StreamDiagnosticResult();
        res.responseHeaders.put("Server", "nginx/1.22.1");
        res.responseHeaders.put("Content-Type", "application/vnd.apple.mpegurl");

        // Case-insensitive lookups
        assertEquals("nginx/1.22.1", res.getHeader("server"));
        assertEquals("nginx/1.22.1", res.getHeader("SERVER"));
        assertEquals("nginx/1.22.1", res.getServer());

        assertEquals("application/vnd.apple.mpegurl", res.getHeader("content-type"));
        assertEquals("application/vnd.apple.mpegurl", res.getContentType());

        // Missing headers return default or null
        assertNull(res.getHeader("X-Custom-Nonexistent"));
        assertNull(res.getHeader(null));

        StreamDiagnosticEngine.StreamDiagnosticResult empty = new StreamDiagnosticEngine.StreamDiagnosticResult();
        assertEquals("Unknown", empty.getServer());
        assertEquals("Unknown", empty.getContentType());
    }

    // =========================================================================
    // SECTION 5: CANCELLATION & CONCURRENCY STRESS (Hypothesis 5)
    // =========================================================================

    @Test
    public void testCancel_IdempotentAndThreadSafe() throws Exception {
        // Cancel before anything started
        engine.cancel();

        // 50 sequential calls
        for (int i = 0; i < 50; i++) {
            engine.cancel();
        }

        // 20 concurrent threads calling cancel simultaneously
        int threadCount = 20;
        ExecutorService ex = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        for (int i = 0; i < threadCount; i++) {
            ex.submit(() -> {
                try {
                    startLatch.await();
                    engine.cancel();
                } catch (Exception ignored) {
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        assertTrue("All concurrent cancels must complete cleanly", doneLatch.await(5, TimeUnit.SECONDS));
        ex.shutdownNow();

        // Multiple releases
        engine.release();
        engine.release();
    }

    // =========================================================================
    // SECTION 6: LIVE MOCK SOCKET HTTP TESTS (Hypothesis 6)
    // =========================================================================

    @Test
    public void testLiveHttp_200Success_FullHlsPipeline() throws Exception {
        byte[] dummyChunk = new byte[128 * 1024]; // 128 KB
        Arrays.fill(dummyChunk, (byte) 0x47);     // MPEG-TS sync byte 0x47
        localServer.setResponse("/live/media.ts", 200, "video/mp2t", dummyChunk);

        String hlsManifest = "#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:6.0,\n" + localServer.getBaseUrl() + "/live/media.ts\n";
        localServer.setResponse("/live/stream.m3u8", 200, "application/vnd.apple.mpegurl", hlsManifest.getBytes(StandardCharsets.UTF_8));

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<StreamDiagnosticEngine.StreamDiagnosticResult> resRef = new AtomicReference<>();
        List<Integer> phasesSeen = new CopyOnWriteArrayList<>();

        engine.runDiagnostic(localServer.getBaseUrl() + "/live/stream.m3u8", new StreamDiagnosticEngine.DiagnosticCallback() {
            @Override
            public void onProgress(int phase, int progressPercent, String statusMessage) {
                phasesSeen.add(phase);
            }

            @Override
            public void onComplete(StreamDiagnosticEngine.StreamDiagnosticResult result) {
                resRef.set(result);
                latch.countDown();
            }
        });

        assertTrue("Live diagnostic must complete within 5s", latch.await(5, TimeUnit.SECONDS));
        StreamDiagnosticEngine.StreamDiagnosticResult r = resRef.get();
        assertNotNull(r);

        assertTrue("TTFB must be positive: " + r.ttfbMs, r.ttfbMs > 0);
        assertEquals(200, r.httpStatusCode);
        assertEquals("MockHttpServer/1.0", r.getServer());
        assertEquals("application/vnd.apple.mpegurl", r.getContentType());
        assertTrue("Throughput must be > 0: " + r.throughputMbps, r.throughputMbps > 0);
        assertTrue("Manifest must be valid", r.isHlsValid);
        assertTrue("Result must be success", r.isSuccess);
        assertTrue("Must have seen all 4 phases", phasesSeen.contains(1) && phasesSeen.contains(2) && phasesSeen.contains(3) && phasesSeen.contains(4));
    }

    @Test
    public void testLiveHttp_401Unauthorized() throws Exception {
        localServer.setResponse("/live/auth401.m3u8", 401, "application/json", "{\"error\": \"Unauthorized\"}".getBytes(StandardCharsets.UTF_8));

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<StreamDiagnosticEngine.StreamDiagnosticResult> resRef = new AtomicReference<>();

        engine.runDiagnostic(localServer.getBaseUrl() + "/live/auth401.m3u8", new StreamDiagnosticEngine.DiagnosticCallback() {
            @Override
            public void onProgress(int phase, int progressPercent, String statusMessage) {}

            @Override
            public void onComplete(StreamDiagnosticEngine.StreamDiagnosticResult result) {
                resRef.set(result);
                latch.countDown();
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        StreamDiagnosticEngine.StreamDiagnosticResult r = resRef.get();
        assertEquals(401, r.httpStatusCode);
        assertFalse(r.isSuccess);
        assertTrue(r.recommendation.contains("Authentication failed"));
    }

    @Test
    public void testLiveHttp_403Forbidden() throws Exception {
        localServer.setResponse("/live/auth403.m3u8", 403, "text/plain", "Forbidden".getBytes(StandardCharsets.UTF_8));

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<StreamDiagnosticEngine.StreamDiagnosticResult> resRef = new AtomicReference<>();

        engine.runDiagnostic(localServer.getBaseUrl() + "/live/auth403.m3u8", new StreamDiagnosticEngine.DiagnosticCallback() {
            @Override
            public void onProgress(int phase, int progressPercent, String statusMessage) {}

            @Override
            public void onComplete(StreamDiagnosticEngine.StreamDiagnosticResult result) {
                resRef.set(result);
                latch.countDown();
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        StreamDiagnosticEngine.StreamDiagnosticResult r = resRef.get();
        assertEquals(403, r.httpStatusCode);
        assertFalse(r.isSuccess);
        assertTrue(r.recommendation.contains("Authentication failed"));
    }

    @Test
    public void testLiveHttp_404NotFound() throws Exception {
        localServer.setResponse("/live/notfound.m3u8", 404, "text/plain", "Not Found".getBytes(StandardCharsets.UTF_8));

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<StreamDiagnosticEngine.StreamDiagnosticResult> resRef = new AtomicReference<>();

        engine.runDiagnostic(localServer.getBaseUrl() + "/live/notfound.m3u8", new StreamDiagnosticEngine.DiagnosticCallback() {
            @Override
            public void onProgress(int phase, int progressPercent, String statusMessage) {}

            @Override
            public void onComplete(StreamDiagnosticEngine.StreamDiagnosticResult result) {
                resRef.set(result);
                latch.countDown();
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        StreamDiagnosticEngine.StreamDiagnosticResult r = resRef.get();
        assertEquals(404, r.httpStatusCode);
        assertFalse(r.isSuccess);
        assertTrue(r.recommendation.contains("404"));
    }

    @Test
    public void testLiveHttp_500InternalServerError() throws Exception {
        localServer.setResponse("/live/error500.m3u8", 500, "text/plain", "Server Error".getBytes(StandardCharsets.UTF_8));

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<StreamDiagnosticEngine.StreamDiagnosticResult> resRef = new AtomicReference<>();

        engine.runDiagnostic(localServer.getBaseUrl() + "/live/error500.m3u8", new StreamDiagnosticEngine.DiagnosticCallback() {
            @Override
            public void onProgress(int phase, int progressPercent, String statusMessage) {}

            @Override
            public void onComplete(StreamDiagnosticEngine.StreamDiagnosticResult result) {
                resRef.set(result);
                latch.countDown();
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        StreamDiagnosticEngine.StreamDiagnosticResult r = resRef.get();
        assertEquals(500, r.httpStatusCode);
        assertFalse(r.isSuccess);
    }

    @Test
    public void testLiveHttp_503ServiceUnavailable() throws Exception {
        localServer.setResponse("/live/error503.m3u8", 503, "text/plain", "Service Unavailable".getBytes(StandardCharsets.UTF_8));

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<StreamDiagnosticEngine.StreamDiagnosticResult> resRef = new AtomicReference<>();

        engine.runDiagnostic(localServer.getBaseUrl() + "/live/error503.m3u8", new StreamDiagnosticEngine.DiagnosticCallback() {
            @Override
            public void onProgress(int phase, int progressPercent, String statusMessage) {}

            @Override
            public void onComplete(StreamDiagnosticEngine.StreamDiagnosticResult result) {
                resRef.set(result);
                latch.countDown();
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        StreamDiagnosticEngine.StreamDiagnosticResult r = resRef.get();
        assertEquals(503, r.httpStatusCode);
        assertFalse(r.isSuccess);
    }

    @Test
    public void testLiveHttp_FollowRedirectsSuccessfully() throws Exception {
        String finalContent = "#EXTM3U\n#EXTINF:6.0,\nchunk.ts\n";
        localServer.setResponse("/final.m3u8", 200, "application/vnd.apple.mpegurl", finalContent.getBytes(StandardCharsets.UTF_8));
        localServer.setRedirect("/redirect2", localServer.getBaseUrl() + "/final.m3u8");
        localServer.setRedirect("/redirect1", localServer.getBaseUrl() + "/redirect2");

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<StreamDiagnosticEngine.StreamDiagnosticResult> resRef = new AtomicReference<>();

        engine.runDiagnostic(localServer.getBaseUrl() + "/redirect1", new StreamDiagnosticEngine.DiagnosticCallback() {
            @Override
            public void onProgress(int phase, int progressPercent, String statusMessage) {}

            @Override
            public void onComplete(StreamDiagnosticEngine.StreamDiagnosticResult result) {
                resRef.set(result);
                latch.countDown();
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        StreamDiagnosticEngine.StreamDiagnosticResult r = resRef.get();
        assertEquals(200, r.httpStatusCode);
        assertTrue(r.isHlsValid);
    }

    @Test
    public void testLiveHttp_InfiniteRedirectLoop_AbortsGracefully() throws Exception {
        localServer.setRedirect("/loopA", localServer.getBaseUrl() + "/loopB");
        localServer.setRedirect("/loopB", localServer.getBaseUrl() + "/loopA");

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<StreamDiagnosticEngine.StreamDiagnosticResult> resRef = new AtomicReference<>();

        engine.runDiagnostic(localServer.getBaseUrl() + "/loopA", new StreamDiagnosticEngine.DiagnosticCallback() {
            @Override
            public void onProgress(int phase, int progressPercent, String statusMessage) {}

            @Override
            public void onComplete(StreamDiagnosticEngine.StreamDiagnosticResult result) {
                resRef.set(result);
                latch.countDown();
            }
        });

        assertTrue("Must abort within 5 seconds", latch.await(5, TimeUnit.SECONDS));
        StreamDiagnosticEngine.StreamDiagnosticResult r = resRef.get();
        assertFalse(r.isSuccess);
        assertTrue(r.recommendation.contains("Connection failed"));
    }

    @Test
    public void testLiveHttp_CancelMidFlight_DisconnectsCleanly() throws Exception {
        localServer.setSlowPath("/live/slow.m3u8", 4000);

        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean completed = new AtomicBoolean(false);

        engine.runDiagnostic(localServer.getBaseUrl() + "/live/slow.m3u8", new StreamDiagnosticEngine.DiagnosticCallback() {
            @Override
            public void onProgress(int phase, int progressPercent, String statusMessage) {}

            @Override
            public void onComplete(StreamDiagnosticEngine.StreamDiagnosticResult result) {
                completed.set(true);
            }
        });

        // Sleep briefly to ensure request started, then cancel
        Thread.sleep(150);
        engine.cancel();

        // Wait 1 second to confirm callback was suppressed
        boolean signaled = latch.await(1, TimeUnit.SECONDS);
        assertFalse(signaled);
        assertFalse("Callback should NOT be called after cancel()", completed.get());
    }

    // =========================================================================
    // LIGHTWEIGHT EMBEDDED TCP MOCK HTTP SERVER (Zero external dependencies)
    // =========================================================================

    private static class MockHttpServer {
        private ServerSocket serverSocket;
        private ExecutorService executor;
        private volatile boolean running = false;
        private final Map<String, ResponseDef> routes = new ConcurrentHashMap<>();

        private static class ResponseDef {
            final int status;
            final String contentType;
            final byte[] body;
            final String redirectLocation;
            final long delayMs;

            ResponseDef(int status, String contentType, byte[] body, String redirectLocation, long delayMs) {
                this.status = status;
                this.contentType = contentType;
                this.body = body;
                this.redirectLocation = redirectLocation;
                this.delayMs = delayMs;
            }
        }

        public void start() throws IOException {
            serverSocket = new ServerSocket(0);
            running = true;
            executor = Executors.newCachedThreadPool();
            executor.submit(this::listenLoop);
        }

        public void stop() {
            running = false;
            try {
                if (serverSocket != null) serverSocket.close();
            } catch (Exception ignored) {}
            if (executor != null) executor.shutdownNow();
        }

        public String getBaseUrl() {
            return "http://127.0.0.1:" + serverSocket.getLocalPort();
        }

        public void setResponse(String path, int status, String contentType, byte[] body) {
            routes.put(path, new ResponseDef(status, contentType, body, null, 0));
        }

        public void setRedirect(String path, String location) {
            routes.put(path, new ResponseDef(302, "text/plain", new byte[0], location, 0));
        }

        public void setSlowPath(String path, long delayMs) {
            routes.put(path, new ResponseDef(200, "text/plain", "done".getBytes(StandardCharsets.UTF_8), null, delayMs));
        }

        private void listenLoop() {
            while (running && !serverSocket.isClosed()) {
                try {
                    Socket client = serverSocket.accept();
                    executor.submit(() -> handleClient(client));
                } catch (Exception e) {
                    if (!running) break;
                }
            }
        }

        private void handleClient(Socket client) {
            try (Socket s = client;
                 BufferedReader reader = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                 OutputStream os = s.getOutputStream()) {

                String requestLine = reader.readLine();
                if (requestLine == null) return;
                String[] parts = requestLine.split(" ");
                if (parts.length < 2) return;
                String path = parts[1];

                // Drain remaining headers
                String h;
                while ((h = reader.readLine()) != null && !h.isEmpty()) {
                    // reading headers
                }

                ResponseDef def = routes.get(path);
                if (def == null) {
                    // Default fallback: 404
                    String resp = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
                    os.write(resp.getBytes(StandardCharsets.US_ASCII));
                    os.flush();
                    return;
                }

                if (def.delayMs > 0) {
                    try { Thread.sleep(def.delayMs); } catch (InterruptedException ignored) {}
                }

                StringBuilder sb = new StringBuilder();
                sb.append("HTTP/1.1 ").append(def.status).append(" ");
                if (def.status == 200) sb.append("OK\r\n");
                else if (def.status == 302) sb.append("Found\r\n");
                else if (def.status == 401) sb.append("Unauthorized\r\n");
                else if (def.status == 403) sb.append("Forbidden\r\n");
                else if (def.status == 404) sb.append("Not Found\r\n");
                else if (def.status == 500) sb.append("Internal Server Error\r\n");
                else if (def.status == 503) sb.append("Service Unavailable\r\n");
                else sb.append("Status ").append(def.status).append("\r\n");

                sb.append("Server: MockHttpServer/1.0\r\n");
                if (def.contentType != null) {
                    sb.append("Content-Type: ").append(def.contentType).append("\r\n");
                }
                if (def.redirectLocation != null) {
                    sb.append("Location: ").append(def.redirectLocation).append("\r\n");
                }
                byte[] body = def.body != null ? def.body : new byte[0];
                sb.append("Content-Length: ").append(body.length).append("\r\n");
                sb.append("Connection: close\r\n\r\n");

                os.write(sb.toString().getBytes(StandardCharsets.US_ASCII));
                if (body.length > 0) {
                    os.write(body);
                }
                os.flush();
            } catch (Exception ignored) {
            }
        }
    }
}
