package com.myplyr.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for Netflix/YouTube-style seekbar thumbnail preview helpers.
 */
class SeekPreviewLoaderTest {

    @Test
    fun isSourceSupportedForPreviewFiltersLiveManifestsAndAcceptsVodOrLocal() {
        assertFalse(SeekPreviewLoader.isSourceSupportedForPreview(null, 60_000L, false))
        assertFalse(SeekPreviewLoader.isSourceSupportedForPreview("   ", 60_000L, false))
        assertFalse(SeekPreviewLoader.isSourceSupportedForPreview("https://cdn.example.com/v.mp4", 0L, false))
        assertFalse(SeekPreviewLoader.isSourceSupportedForPreview("https://cdn.example.com/v.mp4", -1L, false))
        assertFalse(SeekPreviewLoader.isSourceSupportedForPreview("https://cdn.example.com/live/ch.ts", 60_000L, true))

        // Live/adaptive manifests and streaming protocols must be skipped cleanly
        assertFalse(SeekPreviewLoader.isSourceSupportedForPreview("https://cdn.example.com/master.m3u8?token=abc", 120_000L, false))
        assertFalse(SeekPreviewLoader.isSourceSupportedForPreview("https://cdn.example.com/stream.MPD#frag", 120_000L, false))
        assertFalse(SeekPreviewLoader.isSourceSupportedForPreview("rtmp://live.example.com/app/key", 120_000L, false))
        assertFalse(SeekPreviewLoader.isSourceSupportedForPreview("rtsp://cam.example.com/feed", 120_000L, false))
        assertFalse(SeekPreviewLoader.isSourceSupportedForPreview("magnet:?xt=urn:btih:123456", 120_000L, false))

        // Local files and direct VOD streams are eligible
        assertTrue(SeekPreviewLoader.isSourceSupportedForPreview("/storage/emulated/0/Movies/film.mkv", 5_400_000L, false))
        assertTrue(SeekPreviewLoader.isSourceSupportedForPreview("content://media/external/video/media/42", 180_000L, false))
        assertTrue(SeekPreviewLoader.isSourceSupportedForPreview("file:///sdcard/Download/ep01.mp4", 2_700_000L, false))
        assertTrue(SeekPreviewLoader.isSourceSupportedForPreview("https://cdn.example.com/movies/sample.mp4?hd=1", 5_400_000L, false))
        assertTrue(SeekPreviewLoader.isSourceSupportedForPreview("http://127.0.0.1:49200/stream/0", 5_400_000L, false))
    }

    @Test
    fun computeBucketMsQuantizesByDurationTierAndClampsBounds() {
        // <= 5 min -> 2s buckets
        assertEquals(0L, SeekPreviewLoader.computeBucketMs(-500L, 120_000L))
        assertEquals(4_000L, SeekPreviewLoader.computeBucketMs(5_750L, 120_000L))
        assertEquals(120_000L, SeekPreviewLoader.computeBucketMs(999_000L, 120_000L))

        // <= 30 min -> 5s buckets
        assertEquals(15_000L, SeekPreviewLoader.computeBucketMs(19_999L, 1_200_000L))

        // > 30 min -> 10s buckets
        assertEquals(120_000L, SeekPreviewLoader.computeBucketMs(129_500L, 5_400_000L))
    }

    @Test
    fun formatSignedDeltaFormatsZeroSecondsMinutesAndHours() {
        assertEquals("", SeekPreviewLoader.formatSignedDelta(0L))
        assertEquals("", SeekPreviewLoader.formatSignedDelta(999L))
        assertEquals("", SeekPreviewLoader.formatSignedDelta(-999L))

        assertEquals("+00:15", SeekPreviewLoader.formatSignedDelta(15_200L))
        assertEquals("-01:30", SeekPreviewLoader.formatSignedDelta(-90_400L))
        assertEquals("+1:05:00", SeekPreviewLoader.formatSignedDelta(3_900_000L))
        assertEquals("-1:00:02", SeekPreviewLoader.formatSignedDelta(-3_602_000L))
    }

    @Test
    fun computeClampedPreviewXHandlesLtrAndRtlBounds() {
        val cardW = 240
        val containerW = 1000
        val sbLeft = 80f
        val sbWidth = 840
        val padStart = 20
        val padEnd = 20

        // LTR: card half (120) exceeds edge distance (100), so ends clamp cleanly at [0f, 760f]
        assertEquals(
            0f,
            SeekPreviewLoader.computeClampedPreviewX(sbLeft, padStart, padEnd, sbWidth, 0, 1000, cardW, containerW, false),
            0.01f
        )
        assertEquals(
            380f, // thumb center = 500 -> 500 - 120 = 380
            SeekPreviewLoader.computeClampedPreviewX(sbLeft, padStart, padEnd, sbWidth, 500, 1000, cardW, containerW, false),
            0.01f
        )
        assertEquals(
            760f, // thumb center = 900 -> 900 - 120 = 780 -> clamped to containerW - cardW (760)
            SeekPreviewLoader.computeClampedPreviewX(sbLeft, padStart, padEnd, sbWidth, 1000, 1000, cardW, containerW, false),
            0.01f
        )

        // Unclamped narrow card stays directly centered on thumb endpoints
        assertEquals(
            20f,
            SeekPreviewLoader.computeClampedPreviewX(sbLeft, padStart, padEnd, sbWidth, 0, 1000, 160, containerW, false),
            0.01f
        )
        assertEquals(
            820f,
            SeekPreviewLoader.computeClampedPreviewX(sbLeft, padStart, padEnd, sbWidth, 1000, 1000, 160, containerW, false),
            0.01f
        )

        // RTL: progress = 0 starts on the right edge (clamped 760f), progress = 1000 ends on the left (clamped 0f)
        assertEquals(
            760f,
            SeekPreviewLoader.computeClampedPreviewX(sbLeft, padStart, padEnd, sbWidth, 0, 1000, cardW, containerW, true),
            0.01f
        )
        assertEquals(
            0f,
            SeekPreviewLoader.computeClampedPreviewX(sbLeft, padStart, padEnd, sbWidth, 1000, 1000, cardW, containerW, true),
            0.01f
        )
    }
}
