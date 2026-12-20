package com.myplyr.mobile;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure-JVM regression tests verifying the final audit fixes across Stremio ID parsing,
 * WatchParty XSS escaping, atomic binary backup encryption, IPTV mirror isolation,
 * and LanSyncServer pre-body PIN verification / brute-force lockout.
 */
public class FinalAuditFixesTest {

    @Test
    public void stremioColonIdsPreserveImdbAndNonImdbNamespaces() {
        StremioModels.ParsedContentId imdbEp = StremioModels.parseContentId("tt0903747:1:3");
        assertEquals("tt0903747", imdbEp.baseId);
        assertEquals(1, imdbEp.season);
        assertEquals(3, imdbEp.episode);

        StremioModels.ParsedContentId imdbMovie = StremioModels.parseContentId("tt1375666");
        assertEquals("tt1375666", imdbMovie.baseId);
        assertEquals(-1, imdbMovie.season);
        assertEquals(-1, imdbMovie.episode);

        StremioModels.ParsedContentId tmdbEp = StremioModels.parseContentId("tmdb:1399:1:1");
        assertEquals("tmdb:1399", tmdbEp.baseId);
        assertEquals(1, tmdbEp.season);
        assertEquals(1, tmdbEp.episode);

        StremioModels.ParsedContentId tmdbShow = StremioModels.parseContentId("tmdb:1399");
        assertEquals("tmdb:1399", tmdbShow.baseId);
        assertEquals(-1, tmdbShow.season);
        assertEquals(-1, tmdbShow.episode);

        StremioModels.ParsedContentId kitsuEp = StremioModels.parseContentId("kitsu:1234:5");
        assertEquals("kitsu:1234", kitsuEp.baseId);
        assertEquals(-1, kitsuEp.season);
        assertEquals(5, kitsuEp.episode);

        assertEquals("tmdb:1399", PlayerActivity.extractBaseImdbId("tmdb:1399:1:1"));
        assertEquals("kitsu:1234", PlayerActivity.extractBaseImdbId("kitsu:1234:5"));
        assertEquals("tt0903747", PlayerActivity.extractBaseImdbId("tt0903747:1:3"));

        StremioModels.ContinueWatchingItem cw = new StremioModels.ContinueWatchingItem(
                "tmdb:1399:1:1", null, "series", "Test", null, 1, 1, 1000L, 60000L, null, null, 123L);
        assertEquals("tmdb:1399", cw.imdbId);
    }

    @Test
    public void watchPartyHtmlEscapesHtmlAndJsInjection() {
        String evilRoom = "R1';alert(1);//</script><img src=x onerror=alert(2)>";
        String evilUrl = "https://example.com/a.m3u8?x=';alert('xss');//</script>";
        String evilTitle = "Show </title><script>alert(3)</script> ' \" &";

        String html = WatchPartyWebPlayer.getSelfContainedHtml(evilRoom, evilUrl, evilTitle);
        assertFalse(html.contains("<script>alert(3)</script>"));
        assertFalse(html.contains("<img src=x onerror=alert(2)>"));
        assertFalse(html.contains("';alert('xss');"));
        assertFalse(html.contains("</script><img"));
        assertTrue(html.contains("&lt;script&gt;alert(3)&lt;/script&gt;"));
        assertTrue(html.contains("\\u003c\\/script\\u003e"));
    }

    @Test
    public void encryptedBackupPreservesBinaryBytesAndWritesAtomically() throws Exception {
        File dir = new File(System.getProperty("java.io.tmpdir"), "myplyr_enc_test_" + System.nanoTime());
        assertTrue(dir.mkdirs());
        File target = new File(dir, "backup.myplyr");
        File tmp = new File(dir, "backup.myplyr.tmp");
        try {
            byte[] first = new byte[]{0x01, 0x02, 0x03};
            EncryptedBackupHelper.writeEncryptedFile(first, "secret123", target);

            // Non-UTF-8 binary payload (including invalid UTF-8 sequences 0xFF, 0xFE, 0x00, 0x80)
            byte[] binary = new byte[]{(byte) 0xFF, (byte) 0xFE, 0x00, (byte) 0x80, 0x41, (byte) 0xC3};
            EncryptedBackupHelper.writeEncryptedFile(binary, "secret123", target);

            assertFalse("Temp file must not remain after atomic replace", tmp.exists());
            byte[] fileBytes = readAllBytes(target);
            byte[] decrypted = EncryptedBackupHelper.decrypt(fileBytes, "secret123".toCharArray());
            assertArrayEquals(binary, decrypted);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            //noinspection ResultOfMethodCallIgnored
            target.delete();
            //noinspection ResultOfMethodCallIgnored
            dir.delete();
        }
    }

    @Test
    public void privateIptvCandidatesNeverInjectActionMirrors() {
        List<String> resolved = IptvStore.resolveSubscriptionMirrors(
                "http://private.myserver.invalid:8080", Collections.emptyList());
        assertTrue(resolved.isEmpty());

        List<String> candidates = IptvApiClient.buildCandidates(
                "http://private.myserver.invalid:8080", Collections.emptyList(), false);
        // the public build ships no built-in mirrors, so nothing provider-specific can leak in
        assertEquals(0, IptvStore.DEFAULT_ACTION_TV_MIRRORS.length);
        assertEquals(0, IptvStore.DEFAULT_WORLD8K_MIRRORS.length);
    }

    @Test
    public void lanSyncRejectsInvalidPinBeforeBodyAllocationAndLocksOutAfterFiveFailures() throws Exception {
        LanSyncServer.SyncBridge fakeBridge = new LanSyncServer.SyncBridge() {
            @Override
            public org.json.JSONObject buildExportPayload() {
                return new org.json.JSONObject();
            }

            @Override
            public org.json.JSONObject applyImportPayload(org.json.JSONObject payload) {
                return new org.json.JSONObject();
            }

            @Override
            public org.json.JSONObject getCounts() {
                return new org.json.JSONObject();
            }
        };

        try (LanSyncServer server = new LanSyncServer(fakeBridge, 30_000L)) {
            server.startLoopbackOnly();
            int port = server.getPort();
            assertTrue(port > 0);

            // 1..4 invalid PIN attempts declaring 16MB Content-Length without sending body
            for (int i = 0; i < 4; i++) {
                String resp = sendPinProbe(port, "000000", 16 * 1024 * 1024);
                assertTrue("Expected 401 on attempt " + (i + 1) + ", got: " + resp, resp.startsWith("HTTP/1.1 401"));
            }

            // 5th failure triggers 429 lockout
            String resp5 = sendPinProbe(port, "000000", 16 * 1024 * 1024);
            assertTrue("Expected 429 lockout on 5th failed attempt, got: " + resp5, resp5.startsWith("HTTP/1.1 429"));

            // Subsequent request even with real PIN is locked out with 429 during lockout window
            String respLocked = sendPinProbe(port, server.getPin(), 0);
            assertTrue("Expected 429 during lockout window, got: " + respLocked, respLocked.startsWith("HTTP/1.1 429"));
        }
    }

    private static String sendPinProbe(int port, String pin, int declaredLength) throws Exception {
        try (Socket s = new Socket("127.0.0.1", port)) {
            s.setSoTimeout(3000);
            OutputStream out = s.getOutputStream();
            String req = "POST /sync/v1/import HTTP/1.1\r\n"
                    + "Host: 127.0.0.1\r\n"
                    + LanSyncServer.HEADER_PIN + ": " + pin + "\r\n"
                    + "Content-Length: " + declaredLength + "\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(req.getBytes(StandardCharsets.US_ASCII));
            out.flush();

            InputStream in = s.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static byte[] readAllBytes(File file) throws Exception {
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        }
    }
}
