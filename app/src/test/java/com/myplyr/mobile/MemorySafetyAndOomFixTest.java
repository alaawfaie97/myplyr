package com.myplyr.mobile;

import android.content.ComponentCallbacks2;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Pure-JVM unit tests for v7.22.3 crash & memory-safety fixes:
 * - Dialog text sanitization, UTF-16 surrogate safety, display truncation, and bounded track lists
 * - Batch link export preview bounding
 * - Bitmap/thumbnail memory cache caps under largeHeap (512MB) and ComponentCallbacks2 trim levels
 * - IptvCatalogCache memory-pressure eviction without losing unflushed writes
 */
@OptIn(markerClass = UnstableApi.class)
public class MemorySafetyAndOomFixTest {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void sanitizeDialogFieldStripsControlCharsAndCapsLength() {
        assertEquals("", PlayerActivity.sanitizeDialogField(null, 100));
        assertEquals("", PlayerActivity.sanitizeDialogField("\u0000\u0007\n\t  ", 100));

        String dirty = "  مسلسل\u0000\u0008\n  تجريبي   \t  1080p\u007F  ";
        assertEquals("مسلسل تجريبي 1080p", PlayerActivity.sanitizeDialogField(dirty, 100));

        // Ensure truncation preserves valid UTF-16 surrogate pairs
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            sb.append("\uD83C\uDFAC"); // 2-char surrogate pair each
        }
        String capped = PlayerActivity.sanitizeDialogField(sb.toString(), 10);
        assertTrue(capped.length() <= 10);
        assertTrue(capped.endsWith("…"));
        char beforeEllipsis = capped.charAt(capped.length() - 2);
        assertFalse("Must not leave dangling high surrogate before ellipsis",
                Character.isHighSurrogate(beforeEllipsis));
    }

    @Test
    public void capDialogDisplayTextBoundsLargeStringsAndPreservesShortStrings() {
        String shortInfo = "▶ الملف\nالمصدر: example.com\nالدقة: 1920×1080";
        assertEquals(shortInfo, PlayerActivity.capDialogDisplayText(
                shortInfo,
                PlayerActivity.MAX_VIDEO_INFO_DISPLAY_CHARS,
                PlayerActivity.VIDEO_INFO_TRUNCATED_FOOTER));

        StringBuilder huge = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            huge.append("سطر رقم ").append(i).append(" — تفاصيل المسار الطويل جداً\n");
        }
        String rawHuge = huge.toString();
        assertTrue(rawHuge.length() > PlayerActivity.MAX_VIDEO_INFO_DISPLAY_CHARS);

        String displayCapped = PlayerActivity.capDialogDisplayText(
                rawHuge,
                PlayerActivity.MAX_VIDEO_INFO_DISPLAY_CHARS,
                PlayerActivity.VIDEO_INFO_TRUNCATED_FOOTER);
        assertTrue(displayCapped.length() <= PlayerActivity.MAX_VIDEO_INFO_DISPLAY_CHARS);
        assertTrue(displayCapped.endsWith(PlayerActivity.VIDEO_INFO_TRUNCATED_FOOTER));

        // Copy text retains full content up to copy cap
        String copyCapped = PlayerActivity.capCopyText(rawHuge, PlayerActivity.MAX_VIDEO_INFO_COPY_CHARS);
        assertEquals(rawHuge, copyCapped);

        String superHuge = rawHuge + rawHuge + rawHuge;
        String copyBounded = PlayerActivity.capCopyText(superHuge, PlayerActivity.MAX_VIDEO_INFO_COPY_CHARS);
        assertTrue(copyBounded.length() <= PlayerActivity.MAX_VIDEO_INFO_COPY_CHARS);
        assertTrue(copyBounded.endsWith("…"));
    }

    @Test
    public void formatBoundedTrackListDeduplicatesAndCapsLargeTrackSets() {
        List<String> repeated = Arrays.asList("العربية", "الإنجليزية", "العربية", "   ", "\u0000", "الإنجليزية");
        assertEquals("العربية · الإنجليزية",
                PlayerActivity.formatBoundedTrackList(repeated, PlayerActivity.MAX_VIDEO_INFO_LIST_ITEMS, " · "));

        List<String> manyTracks = new ArrayList<>();
        for (int i = 1; i <= 100; i++) {
            manyTracks.add("Track-" + i);
        }
        String bounded = PlayerActivity.formatBoundedTrackList(
                manyTracks, PlayerActivity.MAX_VIDEO_INFO_LIST_ITEMS, " · ");
        assertTrue(bounded.startsWith("Track-1 · Track-2"));
        assertTrue(bounded.endsWith("(+84)"));
        assertFalse(bounded.contains("Track-17"));
    }

    @Test
    public void batchLinksPreviewIsBoundedWhileCopyPayloadPreserved() {
        StringBuilder batch = new StringBuilder();
        for (int i = 1; i <= 250; i++) {
            batch.append(String.format("S01E%03d - Episode %d\nhttps://cdn.example.com/series/ep_%03d_1080p.mkv\n\n", i, i, i));
        }
        String full = batch.toString();
        assertTrue(full.length() > IptvDirectLinkHelper.MAX_BATCH_PREVIEW_CHARS);

        String preview = IptvDirectLinkHelper.capBatchPreviewText(full, IptvDirectLinkHelper.MAX_BATCH_PREVIEW_CHARS);
        assertTrue(preview.length() <= IptvDirectLinkHelper.MAX_BATCH_PREVIEW_CHARS);
        assertTrue(preview.endsWith(IptvDirectLinkHelper.BATCH_TRUNCATED_FOOTER));

        String copyPayload = PlayerActivity.capCopyText(full, IptvDirectLinkHelper.MAX_BATCH_COPY_CHARS);
        assertEquals(full, copyPayload);
    }

    @Test
    public void imageAndThumbMemoryCapsStayBoundedUnderLargeHeap() {
        long heap512Mb = 512L * 1024L * 1024L;
        long heap128Mb = 128L * 1024L * 1024L;
        long heap16Mb = 16L * 1024L * 1024L;

        // Under 512MB largeHeap (SM-S938B), image cache must be capped at 36MB (not 64MB)
        assertEquals(IptvImageLoader.MAX_MEM_CACHE_KB, IptvImageLoader.computeMemoryCacheSizeKb(heap512Mb));
        assertTrue(IptvImageLoader.computeMemoryCacheSizeKb(heap512Mb) <= 48 * 1024);
        assertEquals(16 * 1024, IptvImageLoader.computeMemoryCacheSizeKb(heap128Mb));
        assertEquals(IptvImageLoader.MIN_MEM_CACHE_KB, IptvImageLoader.computeMemoryCacheSizeKb(heap16Mb));
        assertEquals(IptvImageLoader.MIN_MEM_CACHE_KB, IptvImageLoader.computeMemoryCacheSizeKb(0L));

        // Thumbnail cache is KB-bounded (max 16MB under 512MB heap)
        assertEquals(LocalMediaScanner.MAX_THUMB_CACHE_KB, LocalMediaScanner.computeThumbCacheSizeKb(heap512Mb));
        assertEquals(8 * 1024, LocalMediaScanner.computeThumbCacheSizeKb(heap128Mb));
        assertEquals(LocalMediaScanner.MIN_THUMB_CACHE_KB, LocalMediaScanner.computeThumbCacheSizeKb(heap16Mb));
    }

    @Test
    public void computeTrimTargetSizeRespectsAllAndroidMemoryTrimLevels() {
        int max = 36 * 1024;
        assertEquals(max, IptvImageLoader.computeTrimTargetSize(max, 0));
        assertEquals(max / 2, IptvImageLoader.computeTrimTargetSize(max, ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE));
        assertEquals(max / 4, IptvImageLoader.computeTrimTargetSize(max, ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW));
        assertEquals(0, IptvImageLoader.computeTrimTargetSize(max, ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL));
        assertEquals(max / 2, IptvImageLoader.computeTrimTargetSize(max, ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN));
        assertEquals(max / 4, IptvImageLoader.computeTrimTargetSize(max, ComponentCallbacks2.TRIM_MEMORY_BACKGROUND));
        assertEquals(0, IptvImageLoader.computeTrimTargetSize(max, ComponentCallbacks2.TRIM_MEMORY_MODERATE));
        assertEquals(0, IptvImageLoader.computeTrimTargetSize(max, ComponentCallbacks2.TRIM_MEMORY_COMPLETE));
        assertEquals(0, IptvImageLoader.computeTrimTargetSize(0, ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW));
    }

    @Test
    public void memoryTrimDispatchAndCatalogCacheTrimPreserveDiskDataSafely() {
        // Static trim calls must never throw when called from App.onTrimMemory / onLowMemory
        App.dispatchTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
        App.dispatchTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE);

        File cacheFile = new File(tmp.getRoot(), "trim_catalog.json");
        IptvCatalogCache cache = IptvCatalogCache.createForTesting(cacheFile);
        List<IptvModels.Item> items = Collections.singletonList(
                new IptvModels.Item("c1", "Channel 1", "", "ts", "live", "http://srv/1.ts", "1", 1));

        // Trim while dirty: must flush before clearing memory so data is never lost
        cache.putItems(7L, "live", "1", "http://srv", items, false);
        cache.trimInMemoryCache();
        cache.awaitPendingWritesForTesting();

        List<IptvModels.Item> reloadedAfterDirtyTrim = cache.cachedItems(null, 7L, "live", "1", "http://srv");
        assertNotNull(reloadedAfterDirtyTrim);
        assertEquals(1, reloadedAfterDirtyTrim.size());
        assertEquals("c1", reloadedAfterDirtyTrim.get(0).id);

        // Trim while clean: clears in-memory entryCount and transparently reloads from disk
        cache.trimInMemoryCache();
        List<IptvModels.Item> reloadedAfterCleanTrim = cache.cachedItems(null, 7L, "live", "1", "http://srv");
        assertNotNull(reloadedAfterCleanTrim);
        assertEquals(1, reloadedAfterCleanTrim.size());
        assertEquals("c1", reloadedAfterCleanTrim.get(0).id);
    }

    @Test
    public void loadControlsEnforceHardByteCapsForLocalStandardDataSaverAndMultiView() throws Exception {
        assertTrue(PlayerActivity.isLocalMediaSource("content://media/external/video/media/42", null));
        assertTrue(PlayerActivity.isLocalMediaSource("file:///storage/emulated/0/DCIM/Camera/8k.mp4", null));
        assertTrue(PlayerActivity.isLocalMediaSource("/storage/emulated/0/Movies/remux.mkv", null));
        assertTrue(PlayerActivity.isLocalMediaSource(null, "/storage/emulated/0/Movies/remux.mkv"));
        assertFalse(PlayerActivity.isLocalMediaSource("https://cdn.example.com/movie.mkv", "/storage/emulated/0/old.mkv"));
        assertFalse(PlayerActivity.isLocalMediaSource("http://127.0.0.1:44555/stream/abc/video.mkv", null));

        java.lang.reflect.Field prioField = androidx.media3.exoplayer.DefaultLoadControl.class
                .getDeclaredField("prioritizeTimeOverSizeThresholds");
        prioField.setAccessible(true);
        java.lang.reflect.Field bytesField = androidx.media3.exoplayer.DefaultLoadControl.class
                .getDeclaredField("targetBufferBytesOverwrite");
        bytesField.setAccessible(true);
        java.lang.reflect.Field maxBufField = androidx.media3.exoplayer.DefaultLoadControl.class
                .getDeclaredField("maxBufferUs");
        maxBufField.setAccessible(true);

        androidx.media3.exoplayer.DefaultLoadControl std = PlayerActivity.buildPlayerLoadControl(false, false);
        androidx.media3.exoplayer.DefaultLoadControl local = PlayerActivity.buildPlayerLoadControl(false, true);
        androidx.media3.exoplayer.DefaultLoadControl saver = PlayerActivity.buildPlayerLoadControl(true, false);
        androidx.media3.exoplayer.DefaultLoadControl tile = MultiViewActivity.buildTileLoadControl();

        assertFalse(prioField.getBoolean(std));
        assertFalse(prioField.getBoolean(local));
        assertFalse(prioField.getBoolean(saver));
        assertFalse(prioField.getBoolean(tile));

        assertEquals(PlayerActivity.STANDARD_TARGET_BUFFER_BYTES, bytesField.getInt(std));
        assertEquals(PlayerActivity.LOCAL_TARGET_BUFFER_BYTES, bytesField.getInt(local));
        assertEquals(PlayerActivity.DATA_SAVER_TARGET_BUFFER_BYTES, bytesField.getInt(saver));
        assertEquals(MultiViewActivity.TILE_TARGET_BUFFER_BYTES, bytesField.getInt(tile));

        // 4 simultaneous MultiView tiles must stay well below 64MB combined
        assertTrue(MultiViewActivity.TILE_TARGET_BUFFER_BYTES * 4 <= 64 * 1024 * 1024);
        // Local high-bitrate video max buffer stays <= 8s so UFS 4.0 never floods the 512MB heap
        assertTrue(maxBufField.getLong(local) <= 8_000_000L);
        // Bitmap subtitle cap stays tight and lookahead pause threshold can actually trigger
        assertTrue(SubtitleOffsetRenderersFactory.OffsetTextRenderer.MAX_BUFFERED_BITMAP_CUES <= 16);
        assertTrue(SubtitleOffsetRenderersFactory.OffsetTextRenderer.BITMAP_LOOKAHEAD_PAUSE_MIN_CUES
                < SubtitleOffsetRenderersFactory.OffsetTextRenderer.MAX_BUFFERED_BITMAP_CUES);
    }
}
