package com.myplyr.mobile.e2e.tier1;

import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Tier 1 — Feature 12: Stream Diagnostic & Speed Test.
 * Authoritative Source: ORIGINAL_REQUEST.md §R3, PROJECT.md §12 & §Interface Contracts.
 */
public class Tier1Feature12StreamDiagnosticTest {

    @Test
    public void testDiagnosticPingPhase() {
        String url = "http://iptv.provider/live/stream.m3u8";
        ContractHarness.StreamDiagnosticResult res = ContractHarness.evaluateStreamDiagnostic(
                url, 120L, 200, null, 15.0, "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=5000000\nchunk.ts");

        assertEquals(120L, res.ttfbMs);
        assertTrue("Latency must be positive", res.ttfbMs > 0);
    }

    @Test
    public void testDiagnosticHeadersPhase() {
        Map<String, String> headers = new HashMap<>();
        headers.put("Server", "nginx/1.24");
        headers.put("Content-Type", "application/vnd.apple.mpegurl");

        ContractHarness.StreamDiagnosticResult res = ContractHarness.evaluateStreamDiagnostic(
                "http://stream.m3u8", 85L, 200, headers, 12.0, "#EXTM3U\nstream.ts");

        assertEquals(200, res.httpStatusCode);
        assertTrue(res.responseHeaders.containsKey("Server"));
        assertEquals("nginx/1.24", res.responseHeaders.get("Server"));
    }

    @Test
    public void testDiagnosticThroughputPhase() {
        ContractHarness.StreamDiagnosticResult res = ContractHarness.evaluateStreamDiagnostic(
                "http://stream.m3u8", 90L, 200, null, 25.4, "#EXTM3U\nchunk.ts");

        assertEquals(25.4, res.throughputMbps, 0.01);
        assertTrue("Throughput must be > 0", res.throughputMbps > 0);
    }

    @Test
    public void testDiagnosticHlsManifestValidation() {
        String validHls = "#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:6.0,\nseg1.ts";
        ContractHarness.StreamDiagnosticResult validRes = ContractHarness.evaluateStreamDiagnostic(
                "http://live.m3u8", 100L, 200, null, 10.0, validHls);
        assertTrue("Valid HLS playlist must be marked valid", validRes.isHlsValid);

        String invalidHls = "<html><body>Error 404</body></html>";
        ContractHarness.StreamDiagnosticResult invalidRes = ContractHarness.evaluateStreamDiagnostic(
                "http://live.m3u8", 100L, 200, null, 10.0, invalidHls);
        assertFalse("Non-HLS HTML content must be marked invalid", invalidRes.isHlsValid);
    }

    @Test
    public void testDiagnosticRecommendationHighBitrate() {
        ContractHarness.StreamDiagnosticResult res = ContractHarness.evaluateStreamDiagnostic(
                "http://stream.m3u8", 75L, 200, null, 35.0, "#EXTM3U\nstream.ts");

        assertTrue(res.isSuccess);
        assertTrue("High bitrate must recommend 4K", res.recommendation.contains("4K"));
    }
}
