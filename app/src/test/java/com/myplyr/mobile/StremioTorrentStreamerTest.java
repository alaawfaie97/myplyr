package com.myplyr.mobile;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.myplyr.mobile.StremioTorrentStreamer.ByteRange;
import com.myplyr.mobile.StremioTorrentStreamer.LocalHttpServer;
import com.myplyr.mobile.StremioTorrentStreamer.PieceWindow;
import com.myplyr.mobile.StremioTorrentStreamer.StreamDataProvider;
import com.myplyr.mobile.StremioTorrentStreamer.TorrentFileEntry;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Unit tests for {@link StremioTorrentStreamer}:
 * - HTTP RFC 7233 Range parsing (200 / 206 / 416)
 * - Piece index calculation & sequential seek window prioritization (including tail moov/cues)
 * - Video file & subtitle sidecar auto-selection
 * - Stremio Streaming Server URL builder
 * - Magnet URI construction from infoHash + sources + trackers
 * - End-to-end loopback HTTP/1.1 streaming server (GET, HEAD, Range 206, 416, 404, seek callback)
 */
public class StremioTorrentStreamerTest {

    private static final String SAMPLE_HASH = "0123456789abcdef0123456789abcdef01234567";

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    // =========================================================================
    // 1. HTTP Range Header Parsing (200 vs 206 vs 416)
    // =========================================================================

    @Test
    public void parseRange_noHeader_returns200FullRange() {
        ByteRange r = StremioTorrentStreamer.parseRangeHeader(null, 10_000L);
        assertTrue(r.isValid);
        assertFalse(r.isPartial);
        assertEquals(200, r.statusCode());
        assertEquals(0L, r.start);
        assertEquals(9_999L, r.end);
        assertEquals(10_000L, r.contentLength());

        ByteRange empty = StremioTorrentStreamer.parseRangeHeader("   ", 10_000L);
        assertEquals(200, empty.statusCode());
        assertEquals(10_000L, empty.contentLength());
    }

    @Test
    public void parseRange_explicitStartEnd_returns206() {
        ByteRange r = StremioTorrentStreamer.parseRangeHeader("bytes=0-1023", 10_000L);
        assertTrue(r.isValid);
        assertTrue(r.isPartial);
        assertEquals(206, r.statusCode());
        assertEquals(0L, r.start);
        assertEquals(1023L, r.end);
        assertEquals(1024L, r.contentLength());
    }

    @Test
    public void parseRange_endBeyondContentLength_clampsToEndOfFile() {
        ByteRange r = StremioTorrentStreamer.parseRangeHeader("bytes=9000-50000", 10_000L);
        assertTrue(r.isValid);
        assertTrue(r.isPartial);
        assertEquals(206, r.statusCode());
        assertEquals(9000L, r.start);
        assertEquals(9999L, r.end);
        assertEquals(1000L, r.contentLength());
    }

    @Test
    public void parseRange_openEnded_returns206ToEnd() {
        ByteRange r = StremioTorrentStreamer.parseRangeHeader("bytes=500-", 2000L);
        assertTrue(r.isValid);
        assertTrue(r.isPartial);
        assertEquals(206, r.statusCode());
        assertEquals(500L, r.start);
        assertEquals(1999L, r.end);
        assertEquals(1500L, r.contentLength());
    }

    @Test
    public void parseRange_suffixRange_returnsLastNBytes() {
        ByteRange r = StremioTorrentStreamer.parseRangeHeader("bytes=-500", 2000L);
        assertTrue(r.isValid);
        assertTrue(r.isPartial);
        assertEquals(206, r.statusCode());
        assertEquals(1500L, r.start);
        assertEquals(1999L, r.end);
        assertEquals(500L, r.contentLength());

        // Suffix larger than file clamps start to 0
        ByteRange oversized = StremioTorrentStreamer.parseRangeHeader("bytes=-5000", 2000L);
        assertTrue(oversized.isValid);
        assertEquals(206, oversized.statusCode());
        assertEquals(0L, oversized.start);
        assertEquals(1999L, oversized.end);
        assertEquals(2000L, oversized.contentLength());
    }

    @Test
    public void parseRange_invalidRanges_return416() {
        String[] invalidHeaders = new String[]{
                "items=0-100",
                "bytes=abc-def",
                "bytes=-",
                "bytes=-0",
                "bytes=500-100",
                "bytes=2000-",
                "bytes=2500-3000",
                "bytes=0-10,20-30",
                "bytes=--50",
                "bytes="
        };
        for (String h : invalidHeaders) {
            ByteRange r = StremioTorrentStreamer.parseRangeHeader(h, 2000L);
            assertFalse("Expected invalid for: " + h, r.isValid);
            assertEquals("Expected 416 for: " + h, 416, r.statusCode());
            assertEquals(0L, r.contentLength());
        }

        ByteRange zeroContent = StremioTorrentStreamer.parseRangeHeader("bytes=0-0", 0L);
        assertEquals(416, zeroContent.statusCode());
    }

    // =========================================================================
    // 2. Piece Index Calculation & Sequential Seek Window Prioritization
    // =========================================================================

    @Test
    public void calculatePieceIndex_handlesFileOffsetsAndClamping() {
        int pieceLength = 1024 * 1024; // 1 MB
        int totalPieces = 500;
        long fileOffset = 10L * 1024 * 1024 + 512 * 1024; // 10.5 MB into torrent

        assertEquals(10, StremioTorrentStreamer.calculatePieceIndex(fileOffset, 0L, pieceLength, totalPieces));
        assertEquals(10, StremioTorrentStreamer.calculatePieceIndex(fileOffset, 512 * 1024 - 1, pieceLength, totalPieces));
        assertEquals(11, StremioTorrentStreamer.calculatePieceIndex(fileOffset, 512 * 1024, pieceLength, totalPieces));
        assertEquals(20, StremioTorrentStreamer.calculatePieceIndex(fileOffset, 10L * 1024 * 1024, pieceLength, totalPieces));

        // Clamping at boundaries
        assertEquals(0, StremioTorrentStreamer.calculatePieceIndex(0L, -100L, pieceLength, totalPieces));
        assertEquals(499, StremioTorrentStreamer.calculatePieceIndex(fileOffset, 999L * 1024 * 1024, pieceLength, totalPieces));
    }

    @Test
    public void computeSeekWindow_prioritizesStartTailAndLookahead() {
        int pieceLength = 1024 * 1024; // 1 MB pieces
        long fileOffset = 5L * 1024 * 1024; // starts at piece 5
        long fileSize = 100L * 1024 * 1024; // 100 MB -> pieces 5..104
        int totalPieces = 120;

        PieceWindow startWin = StremioTorrentStreamer.computeSeekWindow(
                fileOffset, fileSize, 0L, pieceLength, totalPieces, 10L * 1024 * 1024
        );
        assertEquals(5, startWin.fileStartPiece);
        assertEquals(104, startWin.fileEndPiece);
        assertEquals(5, startWin.currentPiece);
        assertEquals(14, startWin.windowEndPiece); // 10 pieces: 5..14
        assertEquals(103, startWin.tailStartPiece); // last 2 pieces: 103, 104

        // Urgent must include first 4 pieces (5,6,7,8) AND tail pieces (103,104) for moov/cues
        assertEquals(Arrays.asList(5, 6, 7, 8, 103, 104), startWin.urgentPieces);
        // Lookahead covers remaining pieces 9..14 in sequential order
        assertEquals(Arrays.asList(9, 10, 11, 12, 13, 14), startWin.lookaheadPieces);
    }

    @Test
    public void computeSeekWindow_midFileSeek_shiftsWindowToSeekTarget() {
        int pieceLength = 2 * 1024 * 1024; // 2 MB pieces
        long fileOffset = 0L;
        long fileSize = 200L * 1024 * 1024; // 100 pieces: 0..99
        int totalPieces = 100;

        // Seek to 50% (100 MB -> piece 50)
        PieceWindow midWin = StremioTorrentStreamer.computeSeekWindow(
                fileOffset, fileSize, 100L * 1024 * 1024, pieceLength, totalPieces, 16L * 1024 * 1024
        );
        assertEquals(50, midWin.currentPiece);
        assertEquals(57, midWin.windowEndPiece); // 8 pieces (16 MB / 2 MB)
        assertTrue(midWin.urgentPieces.containsAll(Arrays.asList(50, 51, 52, 53, 98, 99)));
        assertEquals(Arrays.asList(54, 55, 56, 57), midWin.lookaheadPieces);

        // Seek near very end of file -> no out-of-bounds or duplicate pieces
        PieceWindow endWin = StremioTorrentStreamer.computeSeekWindow(
                fileOffset, fileSize, 198L * 1024 * 1024, pieceLength, totalPieces, 16L * 1024 * 1024
        );
        assertEquals(99, endWin.currentPiece);
        assertEquals(99, endWin.windowEndPiece);
        assertEquals(Arrays.asList(99, 98), endWin.urgentPieces);
        assertTrue(endWin.lookaheadPieces.isEmpty());
    }

    // =========================================================================
    // 3. Video File & Subtitle Sidecar Selection
    // =========================================================================

    @Test
    public void selectVideoFileIndex_honorsExplicitFileIdx() {
        List<TorrentFileEntry> files = Arrays.asList(
                new TorrentFileEntry(0, "Show/S01E01.mkv", 1_500_000_000L, false),
                new TorrentFileEntry(1, "Show/S01E02.mkv", 1_200_000_000L, false),
                new TorrentFileEntry(2, "Show/S01E03.mkv", 1_800_000_000L, false)
        );
        assertEquals(1, StremioTorrentStreamer.selectVideoFileIndex(files, 1));
    }

    @Test
    public void selectVideoFileIndex_autoSelectsLargestNonSampleVideoIgnoringMetadataAndSamples() {
        List<TorrentFileEntry> files = Arrays.asList(
                new TorrentFileEntry(0, "Movie.2024/README.txt", 4_000L, false),
                new TorrentFileEntry(1, "Movie.2024/Movie.nfo", 8_000L, false),
                new TorrentFileEntry(2, "Movie.2024/Sample/movie-sample.mkv", 95_000_000L, false),
                new TorrentFileEntry(3, "Movie.2024/Movie.2024.Trailer.mp4", 120_000_000L, false),
                new TorrentFileEntry(4, "Movie.2024/Movie.2024.1080p.BluRay.mkv", 2_400_000_000L, false),
                new TorrentFileEntry(5, "Movie.2024/Movie.2024.1080p.BluRay.ar.srt", 85_000L, false),
                new TorrentFileEntry(6, "Movie.2024/.pad/pad0", 4_000_000_000L, true)
        );
        assertEquals(4, StremioTorrentStreamer.selectVideoFileIndex(files, -1));
        assertEquals(4, StremioTorrentStreamer.selectVideoFileIndex(files, 99)); // out of bounds falls back
    }

    @Test
    public void selectVideoFileIndex_prefersRealVideoOverLargerSampleFile() {
        List<TorrentFileEntry> files = Arrays.asList(
                new TorrentFileEntry(0, "Pack/Movie.Sample.mkv", 500_000_000L, false),
                new TorrentFileEntry(1, "Pack/Movie.Main.mp4", 400_000_000L, false)
        );
        assertEquals(1, StremioTorrentStreamer.selectVideoFileIndex(files, -1));
    }

    @Test
    public void selectSubtitleSidecarIndex_prefersArabicOverEnglish() {
        List<TorrentFileEntry> files = Arrays.asList(
                new TorrentFileEntry(0, "Film/Film.2024.mkv", 2_000_000_000L, false),
                new TorrentFileEntry(1, "Film/Subs/Film.2024.eng.srt", 90_000L, false),
                new TorrentFileEntry(2, "Film/Subs/Film.2024.ara.srt", 88_000L, false)
        );
        assertEquals(2, StremioTorrentStreamer.selectSubtitleSidecarIndex(files, 0));
    }

    // =========================================================================
    // 4. Stremio Streaming Server URL Builder
    // =========================================================================

    @Test
    public void buildStreamingServerUrl_formatsProperly() {
        assertEquals(
                "http://192.168.1.5:11470/" + SAMPLE_HASH + "/2",
                StremioTorrentStreamer.buildStreamingServerUrl("http://192.168.1.5:11470", SAMPLE_HASH, 2)
        );
        assertEquals(
                "http://192.168.1.5:11470/" + SAMPLE_HASH + "/0",
                StremioTorrentStreamer.buildStreamingServerUrl("192.168.1.5:11470/", SAMPLE_HASH.toUpperCase(), -1)
        );
        assertEquals(
                "https://stremio.myhome.lan/" + SAMPLE_HASH + "/3",
                StremioTorrentStreamer.buildStreamingServerUrl("https://stremio.myhome.lan///", "urn:btih:" + SAMPLE_HASH, 3)
        );
        assertNull(StremioTorrentStreamer.buildStreamingServerUrl("", SAMPLE_HASH, 0));
        assertNull(StremioTorrentStreamer.buildStreamingServerUrl("http://192.168.1.5:11470", "invalid-hash", 0));
    }

    // =========================================================================
    // 5. Magnet URI Construction
    // =========================================================================

    @Test
    public void buildMagnetUri_includesInfoHashDisplayNameSourcesAndFallbackTrackers() {
        List<String> sources = Arrays.asList(
                "tracker:udp://custom.tracker.example:1337/announce",
                "dht:" + SAMPLE_HASH,
                "https://direct.tracker.example/announce",
                "url:https://webseed.example/file.mkv",
                "tracker:udp://custom.tracker.example:1337/announce" // duplicate
        );
        String magnet = StremioTorrentStreamer.buildMagnetUri(
                SAMPLE_HASH.toUpperCase(),
                "My Movie 2024",
                sources
        );

        assertTrue(magnet.startsWith("magnet:?xt=urn:btih:" + SAMPLE_HASH));
        assertTrue(magnet.contains("&dn=My%20Movie%202024"));
        assertTrue(magnet.contains("&tr=udp%3A%2F%2Fcustom.tracker.example%3A1337%2Fannounce"));
        assertTrue(magnet.contains("&tr=https%3A%2F%2Fdirect.tracker.example%2Fannounce"));
        assertTrue(magnet.contains("&ws=https%3A%2F%2Fwebseed.example%2Ffile.mkv"));
        // DHT hint must NOT appear as a tracker
        assertFalse(magnet.contains("dht%3A"));
        // Default fallback tracker included
        assertTrue(magnet.contains("tracker.opentrackr.org"));

        // Ensure custom tracker was deduplicated (only once)
        String encodedCustom = "udp%3A%2F%2Fcustom.tracker.example%3A1337%2Fannounce";
        int first = magnet.indexOf(encodedCustom);
        int second = magnet.indexOf(encodedCustom, first + 1);
        assertEquals(-1, second);
    }

    @Test
    public void buildMagnetUri_worksWithEmptySources() {
        String magnet = StremioTorrentStreamer.buildMagnetUri(SAMPLE_HASH, null, Collections.emptyList());
        assertTrue(magnet.startsWith("magnet:?xt=urn:btih:" + SAMPLE_HASH));
        assertFalse(magnet.contains("&dn="));
        assertTrue(magnet.contains("&tr="));
    }

    // =========================================================================
    // 6. Embedded Loopback HTTP/1.1 Server Integration Test
    // =========================================================================

    @Test
    public void localHttpServer_supportsGetHeadRange206And416AndSeekCallback() throws Exception {
        byte[] payload = new byte[4096];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) (i & 0xFF);
        }
        File tempVideo = tempFolder.newFile("sample_movie.mp4");
        try (FileOutputStream fos = new FileOutputStream(tempVideo)) {
            fos.write(payload);
        }

        AtomicLong lastSeekOffset = new AtomicLong(-1L);
        StreamDataProvider provider = new StreamDataProvider() {
            @Override public long getFileSize() { return payload.length; }
            @NonNull @Override public String getFileName() { return "sample_movie.mp4"; }
            @Override public boolean isActive() { return true; }
            @Override public void onSeek(long byteOffset) { lastSeekOffset.set(byteOffset); }
            @Override public boolean waitForBytes(long byteOffset, int length, long timeoutMs) { return true; }
            @Nullable @Override public File getBackingFile() { return tempVideo; }
        };

        try (LocalHttpServer server = new LocalHttpServer(provider)) {
            server.start();
            String streamUrl = server.getStreamUrl();
            assertNotNull(streamUrl);
            assertTrue(streamUrl.startsWith("http://127.0.0.1:"));
            assertTrue(streamUrl.endsWith("/sample_movie.mp4"));

            // HEAD request
            HttpURLConnection headConn = (HttpURLConnection) new URL(streamUrl).openConnection();
            headConn.setRequestMethod("HEAD");
            assertEquals(200, headConn.getResponseCode());
            assertEquals("bytes", headConn.getHeaderField("Accept-Ranges"));
            assertEquals("video/mp4", headConn.getHeaderField("Content-Type"));
            assertEquals("4096", headConn.getHeaderField("Content-Length"));
            headConn.disconnect();

            // GET full (200 OK)
            HttpURLConnection fullConn = (HttpURLConnection) new URL(streamUrl).openConnection();
            assertEquals(200, fullConn.getResponseCode());
            byte[] fullBody = readAll(fullConn.getInputStream());
            assertArrayEquals(payload, fullBody);
            fullConn.disconnect();

            // GET Range 206 Partial Content
            HttpURLConnection rangeConn = (HttpURLConnection) new URL(streamUrl).openConnection();
            rangeConn.setRequestProperty("Range", "bytes=1000-1499");
            assertEquals(206, rangeConn.getResponseCode());
            assertEquals("bytes 1000-1499/4096", rangeConn.getHeaderField("Content-Range"));
            assertEquals("500", rangeConn.getHeaderField("Content-Length"));
            byte[] partialBody = readAll(rangeConn.getInputStream());
            assertEquals(500, partialBody.length);
            byte[] expectedSlice = Arrays.copyOfRange(payload, 1000, 1500);
            assertArrayEquals(expectedSlice, partialBody);
            assertTrue(lastSeekOffset.get() >= 1000L);
            rangeConn.disconnect();

            // GET Invalid Range (416)
            HttpURLConnection badRangeConn = (HttpURLConnection) new URL(streamUrl).openConnection();
            badRangeConn.setRequestProperty("Range", "bytes=99999-");
            assertEquals(416, badRangeConn.getResponseCode());
            assertEquals("bytes */4096", badRangeConn.getHeaderField("Content-Range"));
            badRangeConn.disconnect();

            // Wrong token returns 404
            String badUrl = "http://127.0.0.1:" + server.getPort() + "/stream/wrongtoken/sample_movie.mp4";
            HttpURLConnection notFoundConn = (HttpURLConnection) new URL(badUrl).openConnection();
            assertEquals(404, notFoundConn.getResponseCode());
            notFoundConn.disconnect();
        }
    }

    @Test
    public void formattingAndMimeHelpers_workAsExpected() {
        assertEquals("0 KB/s", StremioTorrentStreamer.formatSpeed(0L));
        assertEquals("512 KB/s", StremioTorrentStreamer.formatSpeed(512L * 1024L));
        assertEquals("2.5 MB/s", StremioTorrentStreamer.formatSpeed((long) (2.5 * 1024 * 1024)));

        assertEquals("video/x-matroska", StremioTorrentStreamer.guessMimeType("Movie.2024.MKV"));
        assertEquals("video/mp4", StremioTorrentStreamer.guessMimeType("Clip.mp4"));
        assertEquals("application/octet-stream", StremioTorrentStreamer.guessMimeType("unknown.bin"));
    }

    @Test
    public void infoHashValidationAndNativeProbe_neverCrashOnJvm() {
        assertTrue(StremioTorrentStreamer.isValidInfoHash(SAMPLE_HASH));
        assertTrue(StremioTorrentStreamer.isValidInfoHash("urn:btih:" + SAMPLE_HASH.toUpperCase()));
        assertTrue(StremioTorrentStreamer.isValidInfoHash("ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"));
        assertFalse(StremioTorrentStreamer.isValidInfoHash(""));
        assertFalse(StremioTorrentStreamer.isValidInfoHash("not-a-valid-hash"));
        assertFalse(StremioTorrentStreamer.isValidInfoHash("0123456789abcdef"));

        // Must never throw LinkageError / UnsatisfiedLinkError on non-Android JVM
        assertFalse(StremioTorrentStreamer.isP2pEngineAvailable());
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int r;
        while ((r = in.read(buf)) != -1) {
            bos.write(buf, 0, r);
        }
        in.close();
        return bos.toByteArray();
    }
}
