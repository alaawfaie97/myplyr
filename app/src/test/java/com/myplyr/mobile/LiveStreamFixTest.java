package com.myplyr.mobile;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Pure-JVM tests for Live IPTV playback & mirror failover fixes
 * (World 8K {@code bexa593.xyz} / {@code cf.bexa593.xyz}, {@code .ts} &lt;-&gt; {@code .m3u8},
 * HEAD 502 fallback, User-Agent selection, and provider isolation).
 */
public class LiveStreamFixTest {

    @Test
    public void world8kMirrorResolutionAddsCloudflareHttpAndHttpsWithoutLeakingActionMirrors() {
        assertTrue(IptvStore.isWorld8kMirrorHost("http://bexa593.xyz"));
        assertTrue(IptvStore.isWorld8kMirrorHost("https://cf.bexa593.xyz:443/"));
        assertTrue(IptvStore.isWorld8kMirrorHost("sena845.xyz"));
        assertFalse(IptvStore.isWorld8kMirrorHost("http://alico20.top"));

        List<String> resolved = IptvStore.resolveSubscriptionMirrors(
                "http://bexa593.xyz",
                Arrays.asList("bexa593.xyz", "sena845.xyz"));
        assertTrue(resolved.contains("https://cf.bexa593.xyz"));
        assertTrue(resolved.contains("http://cf.bexa593.xyz"));
        assertTrue(resolved.contains("http://bexa593.xyz"));
        assertFalse("World 8K mirrors must never include ACTION TV hosts",
                resolved.contains("tg7080.top:80") || resolved.contains("alico20.top:80"));

        // Private unrelated provider must not receive World 8K or ACTION TV mirrors
        List<String> privateMirrors = IptvStore.resolveSubscriptionMirrors(
                "http://private.myhost.example:8080", Collections.emptyList());
        assertTrue(privateMirrors.isEmpty());
    }

    @Test
    public void buildCandidatesPreservesHttpsAndHttpCloudflareAndSkipsWorld8kRawIps() {
        List<String> candidates = IptvApiClient.buildCandidates(
                "http://bexa593.xyz",
                Collections.emptyList(),
                false);
        assertTrue(candidates.contains("http://bexa593.xyz"));
        assertTrue(candidates.contains("https://cf.bexa593.xyz"));
        assertTrue(candidates.contains("http://cf.bexa593.xyz"));
        for (String cand : candidates) {
            assertFalse("Must not emit raw IP candidates for Cloudflare/vhost hosts: " + cand,
                    cand.matches("^https?://\\d+\\.\\d+\\.\\d+\\.\\d+.*"));
        }
    }

    @Test
    public void toggleLiveFormatSwitchesTsAndM3u8SafelyForXtreamLiveOnly() {
        assertEquals(
                "http://bexa593.xyz/live/user/pass/2283.m3u8",
                LiveStreamHelper.toggleLiveFormat("http://bexa593.xyz/live/user/pass/2283.ts"));
        assertEquals(
                "https://cf.bexa593.xyz/live/user/pass/2283.ts?token=abc",
                LiveStreamHelper.toggleLiveFormat("https://cf.bexa593.xyz/live/user/pass/2283.m3u8?token=abc"));
        assertEquals(
                "http://bexa593.xyz/live/user/pass/2283.m3u8",
                LiveStreamHelper.toggleLiveFormat("http://bexa593.xyz/live/user/pass/2283"));

        // Must never rewrite VOD, series, catch-up timeshift, or local files
        assertNull(LiveStreamHelper.toggleLiveFormat("http://bexa593.xyz/movie/user/pass/99.ts"));
        assertNull(LiveStreamHelper.toggleLiveFormat("http://bexa593.xyz/series/user/pass/99.m3u8"));
        assertNull(LiveStreamHelper.toggleLiveFormat("http://bexa593.xyz/timeshift/u/p/60/2026-01-01:00-00/2283.ts"));
        assertNull(LiveStreamHelper.toggleLiveFormat("file:///sdcard/Download/clip.ts"));
    }

    @Test
    public void buildLiveFallbackUrlsPrioritizesFormatOrMirrorsAndDeprioritizesDeadSenaHost() {
        String current = "http://bexa593.xyz/live/e7afb8b94382/7a2ed95bfe/2283.ts";
        List<String> mirrors = Arrays.asList("bexa593.xyz", "sena845.xyz");

        // On playback/format/EOF error: try same-host .m3u8 first, then cf.bexa593.xyz mirrors
        List<String> formatFirst = LiveStreamHelper.buildLiveFallbackUrls(
                current, "http://cf.bexa593.xyz", mirrors, false);
        assertFalse(formatFirst.contains(current));
        assertEquals("http://bexa593.xyz/live/e7afb8b94382/7a2ed95bfe/2283.m3u8", formatFirst.get(0));
        assertTrue(formatFirst.contains("https://cf.bexa593.xyz/live/e7afb8b94382/7a2ed95bfe/2283.ts"));
        assertTrue(formatFirst.contains("https://cf.bexa593.xyz/live/e7afb8b94382/7a2ed95bfe/2283.m3u8"));
        assertTrue(formatFirst.contains("http://cf.bexa593.xyz/live/e7afb8b94382/7a2ed95bfe/2283.ts"));

        // On HTTP/network error: switch host to Cloudflare mirror immediately before retrying bexa593.xyz
        List<String> hostFirst = LiveStreamHelper.buildLiveFallbackUrls(
                current, "http://cf.bexa593.xyz", mirrors, true);
        assertFalse(hostFirst.contains(current));
        assertTrue("First fallback on HTTP failure should switch away from bexa593.xyz to cf.bexa593.xyz",
                hostFirst.get(0).contains("cf.bexa593.xyz"));
        int cfIdx = indexContaining(hostFirst, "cf.bexa593.xyz");
        int senaIdx = indexContaining(hostFirst, "sena845.xyz");
        assertTrue(cfIdx >= 0);
        assertTrue("cf.bexa593.xyz must appear before dead sena845.xyz",
                senaIdx < 0 || cfIdx < senaIdx);
        assertTrue(hostFirst.size() <= LiveStreamHelper.MAX_LIVE_FALLBACK_CANDIDATES);
    }

    @Test
    public void userAgentSelectionSuppliesIptvAgentWithoutOverridingCustomHeadersOrYoutube() {
        assertEquals(LiveStreamHelper.IPTV_USER_AGENT,
                LiveStreamHelper.selectInitialLiveUserAgent(
                        "http://bexa593.xyz/live/u/p/2283.ts", Collections.emptyMap()));
        assertEquals(LiveStreamHelper.IPTV_USER_AGENT,
                LiveStreamHelper.selectInitialLiveUserAgent(
                        "https://cf.bexa593.xyz/movie/u/p/10.mp4", null));

        Map<String, String> custom = new LinkedHashMap<>();
        custom.put("user-agent", "CustomPlayer/1.0");
        assertNull("Must preserve caller's explicit User-Agent (case-insensitive)",
                LiveStreamHelper.selectInitialLiveUserAgent("http://bexa593.xyz/live/u/p/2283.ts", custom));

        assertNull(LiveStreamHelper.selectInitialLiveUserAgent(
                "https://rr3---sn-abc.googlevideo.com/videoplayback?id=1", null));
        assertNull(LiveStreamHelper.selectInitialLiveUserAgent(
                "file:///storage/emulated/0/video.mp4", null));
    }

    @Test
    public void head502FallsBackToGetAndResolvesRedirectInResolveDirectUrlSync() throws Exception {
        assertTrue(LiveStreamHelper.shouldRetryGetAfterHead(502));
        assertTrue(LiveStreamHelper.shouldRetryGetAfterHead(500));
        assertTrue(LiveStreamHelper.shouldRetryGetAfterHead(405));
        assertTrue(LiveStreamHelper.shouldRetryGetAfterHead(-1));
        assertFalse(LiveStreamHelper.shouldRetryGetAfterHead(200));
        assertFalse(LiveStreamHelper.shouldRetryGetAfterHead(302));

        try (ServerSocket server = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))) {
            int port = server.getLocalPort();
            Thread t = new Thread(() -> {
                for (int i = 0; i < 4; i++) {
                    try (Socket s = server.accept()) {
                        BufferedReader br = new BufferedReader(
                                new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                        String reqLine = br.readLine();
                        String line;
                        while ((line = br.readLine()) != null && !line.isEmpty()) {
                            // consume headers
                        }
                        OutputStream os = s.getOutputStream();
                        if (reqLine != null && reqLine.startsWith("HEAD ")) {
                            os.write(("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                                    .getBytes(StandardCharsets.US_ASCII));
                        } else if (reqLine != null && reqLine.contains("/live/u/p/2283.ts")) {
                            String loc = "http://127.0.0.1:" + port + "/live/play/tok/2283";
                            os.write(("HTTP/1.1 302 Found\r\nLocation: " + loc
                                    + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                                    .getBytes(StandardCharsets.US_ASCII));
                        } else {
                            os.write(("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                                    .getBytes(StandardCharsets.US_ASCII));
                        }
                        os.flush();
                    } catch (Exception ignored) {
                    }
                }
            }, "head-502-test-server");
            t.setDaemon(true);
            t.start();

            String resolved = IptvApiClient.resolveDirectUrlSync(
                    "http://127.0.0.1:" + port + "/live/u/p/2283.ts");
            assertEquals("http://127.0.0.1:" + port + "/live/play/tok/2283", resolved);
        }
    }

    @Test
    public void liveStreamsNeverDefaultToOrEmitMp4InBuildPlayUrlOrSearchIndex() throws Exception {
        assertEquals("ts", LiveStreamHelper.normalizeContainerExt("live", null));
        assertEquals("ts", LiveStreamHelper.normalizeContainerExt("live", ""));
        assertEquals("ts", LiveStreamHelper.normalizeContainerExt("live", "mp4"));
        assertEquals("m3u8", LiveStreamHelper.normalizeContainerExt("live", "m3u8"));
        assertEquals("mp4", LiveStreamHelper.normalizeContainerExt("vod", ""));
        assertEquals("mkv", LiveStreamHelper.normalizeContainerExt("series", "mkv"));

        assertEquals(
                "http://bexa593.xyz/live/u/p/2283.ts",
                IptvApiClient.buildPlayUrl("http://bexa593.xyz", "u", "p", "live", "2283", null));
        assertEquals(
                "http://bexa593.xyz/live/u/p/2283.ts",
                IptvApiClient.buildPlayUrl("http://bexa593.xyz", "u", "p", "live", "2283", ""));
        assertEquals(
                "http://bexa593.xyz/live/u/p/2283.ts",
                IptvApiClient.buildPlayUrl("http://bexa593.xyz", "u", "p", "live", "2283", "mp4"));
        assertEquals(
                "http://bexa593.xyz/live/u/p/2283.m3u8",
                IptvApiClient.buildPlayUrl("http://bexa593.xyz", "u", "p", "live", "2283", "m3u8"));
        assertEquals(
                "http://bexa593.xyz/movie/u/p/99.mp4",
                IptvApiClient.buildPlayUrl("http://bexa593.xyz", "u", "p", "vod", "99", ""));

        File liveIdx = File.createTempFile("iptv_idx_live_", ".json");
        File vodIdx = File.createTempFile("iptv_idx_vod_", ".json");
        try {
            String liveJson = "{\"section\":\"live\",\"items\":["
                    + "[\"2283\",\"AR: MBC 1 HD\",\"\",\"mp4\",\"237\",1,\"\",\"\"],"
                    + "[\"2284\",\"AR: MBC 2 HD\",\"\",\"\",\"237\",2,\"\",\"\"]"
                    + "]}";
            try (FileOutputStream fos = new FileOutputStream(liveIdx)) {
                fos.write(liveJson.getBytes(StandardCharsets.UTF_8));
            }
            List<IptvModels.Item> liveItems = IptvSearchIndex.loadCategoryFromFile(liveIdx, "live", "all", 10);
            assertEquals(2, liveItems.size());
            assertEquals("ts", liveItems.get(0).containerExt);
            assertEquals("ts", liveItems.get(1).containerExt);

            String vodJson = "{\"section\":\"vod\",\"items\":["
                    + "[\"99\",\"Movie 1\",\"\",\"\",\"10\",1,\"8.0\",\"2025\"]"
                    + "]}";
            try (FileOutputStream fos = new FileOutputStream(vodIdx)) {
                fos.write(vodJson.getBytes(StandardCharsets.UTF_8));
            }
            List<IptvModels.Item> vodItems = IptvSearchIndex.loadCategoryFromFile(vodIdx, "vod", "all", 10);
            assertEquals(1, vodItems.size());
            assertEquals("mp4", vodItems.get(0).containerExt);
        } finally {
            liveIdx.delete();
            vodIdx.delete();
        }
    }

    @Test
    public void cachedMp4LiveUrlSanitizesAndFallsBackToM3u8AndTsWithoutLoopingMp4() {
        assertEquals(
                "http://bexa593.xyz/live/e7afb8b94382/7a2ed95bfe/2283.ts?t=1",
                LiveStreamHelper.sanitizeXtreamLiveUrl(
                        "http://bexa593.xyz/live/e7afb8b94382/7a2ed95bfe/2283.mp4?t=1"));
        assertEquals(
                "http://bexa593.xyz/movie/u/p/99.mp4",
                LiveStreamHelper.sanitizeXtreamLiveUrl("http://bexa593.xyz/movie/u/p/99.mp4"));
        assertEquals(
                "file:///sdcard/live/video.mp4",
                LiveStreamHelper.sanitizeXtreamLiveUrl("file:///sdcard/live/video.mp4"));

        String staleMp4Live = "http://bexa593.xyz/live/e7afb8b94382/7a2ed95bfe/2283.mp4";
        assertEquals(
                "http://bexa593.xyz/live/e7afb8b94382/7a2ed95bfe/2283.m3u8",
                LiveStreamHelper.toggleLiveFormat(staleMp4Live));
        assertEquals(
                "https://cf.bexa593.xyz/live/u/p/2283.m3u8?k=v",
                LiveStreamHelper.toggleLiveFormat("https://cf.bexa593.xyz/live/u/p/2283.mp4?k=v"));

        List<String> mirrors = Arrays.asList("bexa593.xyz", "sena845.xyz");
        List<String> hostFirst = LiveStreamHelper.buildLiveFallbackUrls(
                staleMp4Live, "http://cf.bexa593.xyz", mirrors, true);
        assertFalse(hostFirst.isEmpty());
        for (String cand : hostFirst) {
            assertFalse("Live fallback must never retry .mp4 on any mirror: " + cand,
                    cand.endsWith(".mp4"));
        }
        assertTrue(hostFirst.get(0).contains("cf.bexa593.xyz"));
        assertTrue(hostFirst.contains("https://cf.bexa593.xyz/live/e7afb8b94382/7a2ed95bfe/2283.m3u8"));
        assertTrue(hostFirst.contains("https://cf.bexa593.xyz/live/e7afb8b94382/7a2ed95bfe/2283.ts"));
        assertTrue(hostFirst.contains("http://bexa593.xyz/live/e7afb8b94382/7a2ed95bfe/2283.m3u8"));

        List<String> formatFirst = LiveStreamHelper.buildLiveFallbackUrls(
                staleMp4Live, "http://cf.bexa593.xyz", mirrors, false);
        assertEquals("http://bexa593.xyz/live/e7afb8b94382/7a2ed95bfe/2283.m3u8", formatFirst.get(0));
        assertEquals("http://bexa593.xyz/live/e7afb8b94382/7a2ed95bfe/2283.ts", formatFirst.get(1));
        for (String cand : formatFirst) {
            assertFalse("Live fallback must never retry .mp4: " + cand, cand.endsWith(".mp4"));
        }
    }

    private static int indexContaining(List<String> list, String needle) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).contains(needle)) return i;
        }
        return -1;
    }
}
