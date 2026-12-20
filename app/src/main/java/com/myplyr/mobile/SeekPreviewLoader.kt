package com.myplyr.mobile

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * Lazy, memory-bounded video frame thumbnail extractor for Netflix/YouTube-style seekbar and
 * gesture scrubbing previews. Coalesces rapid drags to the latest bucket and falls back
 * gracefully for live/HLS/DASH streams without blocking playback.
 */
class SeekPreviewLoader {

    fun interface FrameCallback {
        fun onFrameReady(positionMs: Long, bitmap: Bitmap?)
    }

    private data class PendingRequest(
        val gen: Int,
        val bucketMs: Long,
        val positionMs: Long,
        val callback: FrameCallback
    )

    companion object {
        private const val MEMORY_CACHE_MAX_KB = 4096
        private const val THUMB_WIDTH_PX = 320
        private const val THUMB_HEIGHT_PX = 180
        private const val SHORT_VIDEO_MS = 300_000L
        private const val MEDIUM_VIDEO_MS = 1_800_000L
        private const val DEFAULT_HTTP_UA = "MyPlyr/7.22 (Android; ExoPlayer)"

        private val BLOCKED_EXTENSIONS = arrayOf(".m3u8", ".mpd", ".ism", ".f4m")
        private val BLOCKED_SCHEMES = arrayOf(
            "rtmp://", "rtmps://", "rtsp://", "udp://", "rtp://", "magnet:"
        )

        /**
         * Returns true when [url] represents a seekable non-live VOD or local source suitable
         * for frame extraction (excludes live streams, HLS/DASH manifests, and P2P magnets).
         */
        @JvmStatic
        fun isSourceSupportedForPreview(url: String?, durationMs: Long, isLive: Boolean): Boolean {
            if (isLive || durationMs <= 0L || url.isNullOrBlank()) {
                return false
            }
            val lower = url.trim().lowercase(Locale.ROOT)
            for (scheme in BLOCKED_SCHEMES) {
                if (lower.startsWith(scheme)) {
                    return false
                }
            }
            val pathOnly = lower.substringBefore('?').substringBefore('#')
            for (ext in BLOCKED_EXTENSIONS) {
                if (pathOnly.endsWith(ext)) {
                    return false
                }
            }
            return true
        }

        /**
         * Quantizes [positionMs] into a cache-friendly bucket step based on total [durationMs].
         */
        @JvmStatic
        fun computeBucketMs(positionMs: Long, durationMs: Long): Long {
            val safeDur = durationMs.coerceAtLeast(0L)
            val clamped = positionMs.coerceIn(0L, safeDur)
            val step = bucketStepMs(safeDur)
            return (clamped / step) * step
        }

        private fun bucketStepMs(durationMs: Long): Long = when {
            durationMs <= SHORT_VIDEO_MS -> 2_000L
            durationMs <= MEDIUM_VIDEO_MS -> 5_000L
            else -> 10_000L
        }

        /**
         * Formats a signed scrub offset such as `+00:15`, `-01:30`, or `+1:05:00`.
         * Returns empty string when the offset magnitude is under 1 second.
         */
        @JvmStatic
        fun formatSignedDelta(deltaMs: Long): String {
            if (abs(deltaMs) < 1000L) {
                return ""
            }
            val sign = if (deltaMs >= 0L) "+" else "-"
            val totalSeconds = abs(deltaMs) / 1000L
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0L) {
                String.format(Locale.US, "%s%d:%02d:%02d", sign, hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%s%02d:%02d", sign, minutes, seconds)
            }
        }

        /**
         * Computes horizontal translation X for a preview card inside its container so the card
         * stays centered over the SeekBar thumb without clipping past left or right container edges.
         */
        @JvmStatic
        fun computeClampedPreviewX(
            seekBarLeftInContainer: Float,
            seekBarPaddingStart: Int,
            seekBarPaddingEnd: Int,
            seekBarWidth: Int,
            progress: Int,
            max: Int,
            cardWidth: Int,
            containerWidth: Int,
            isRtl: Boolean
        ): Float {
            val safeMax = max.coerceAtLeast(1)
            val ratio = (progress.toFloat() / safeMax.toFloat()).coerceIn(0f, 1f)
            val leftInset = (if (isRtl) seekBarPaddingEnd else seekBarPaddingStart).coerceAtLeast(0)
            val rightInset = (if (isRtl) seekBarPaddingStart else seekBarPaddingEnd).coerceAtLeast(0)
            val avail = (seekBarWidth - leftInset - rightInset).coerceAtLeast(0)
            val directionalRatio = if (isRtl) 1f - ratio else ratio
            val thumbCenterX = seekBarLeftInContainer + leftInset + directionalRatio * avail
            val rawLeft = thumbCenterX - cardWidth / 2f
            val maxLeft = (containerWidth - cardWidth).coerceAtLeast(0).toFloat()
            return rawLeft.coerceIn(0f, maxLeft)
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val memoryCache = object : LruCache<Long, Bitmap>(MEMORY_CACHE_MAX_KB) {
        override fun sizeOf(key: Long, value: Bitmap): Int {
            return if (value.isRecycled) 1 else (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "myplyr-seek-preview").apply { isDaemon = true }
    }

    private val sourceGen = AtomicInteger(0)
    private val drainScheduled = AtomicBoolean(false)
    private val latestPendingRequest = AtomicReference<PendingRequest?>(null)

    @Volatile
    private var released = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var currentUrl: String? = null

    @Volatile
    private var currentHeaders: Map<String, String>? = null

    @Volatile
    private var currentDurationMs: Long = 0L

    @Volatile
    private var sourceUnsupported: Boolean = true

    // Accessed only on worker thread or via release task
    private var workerRetriever: MediaMetadataRetriever? = null
    private var workerRetrieverGen: Int = -1

    /**
     * Binds or updates the active video source. Resets cached frames cleanly when the URL changes.
     */
    fun configureSource(
        context: Context?,
        url: String?,
        headers: Map<String, String>?,
        durationMs: Long,
        isLive: Boolean
    ) {
        if (released) return
        val normalizedUrl = url?.trim()
        val sameSource = normalizedUrl == currentUrl &&
            ((durationMs > 0L && durationMs == currentDurationMs) || durationMs <= 0L)
        if (sameSource && !sourceUnsupported == isSourceSupportedForPreview(normalizedUrl, durationMs, isLive)) {
            if (durationMs > 0L) {
                currentDurationMs = durationMs
            }
            return
        }

        val urlChanged = normalizedUrl != currentUrl
        if (urlChanged) {
            sourceGen.incrementAndGet()
            latestPendingRequest.set(null)
            memoryCache.evictAll()
        }

        appContext = context?.applicationContext
        currentUrl = normalizedUrl
        currentHeaders = headers?.let { HashMap(it) }
        currentDurationMs = durationMs.coerceAtLeast(0L)
        sourceUnsupported = !isSourceSupportedForPreview(normalizedUrl, currentDurationMs, isLive)

        if (urlChanged) {
            scheduleWorkerReleaseOnly()
        }
    }

    /**
     * Returns true if thumbnail extraction is currently eligible for the configured source.
     */
    fun isPreviewAvailable(): Boolean {
        return !released && !sourceUnsupported && !currentUrl.isNullOrBlank() && currentDurationMs > 0L
    }

    /**
     * Returns an already-decoded cached frame near [positionMs] (exact bucket or +/- 1 step).
     */
    fun getCachedFrame(positionMs: Long, durationMs: Long): Bitmap? {
        if (!isPreviewAvailable()) return null
        val safeDur = if (durationMs > 0L) durationMs else currentDurationMs
        if (safeDur <= 0L) return null
        val bucket = computeBucketMs(positionMs, safeDur)
        getLiveBitmap(bucket)?.let { return it }
        val step = bucketStepMs(safeDur)
        val nextBucket = computeBucketMs(bucket + step, safeDur)
        if (nextBucket != bucket) {
            getLiveBitmap(nextBucket)?.let { return it }
        }
        val prevBucket = computeBucketMs((bucket - step).coerceAtLeast(0L), safeDur)
        if (prevBucket != bucket) {
            getLiveBitmap(prevBucket)?.let { return it }
        }
        return null
    }

    private fun getLiveBitmap(bucketMs: Long): Bitmap? {
        val bmp = memoryCache.get(bucketMs) ?: return null
        if (bmp.isRecycled) {
            memoryCache.remove(bucketMs)
            return null
        }
        return bmp
    }

    /**
     * Requests a thumbnail frame around [positionMs], coalescing rapid drags to the latest target.
     */
    fun requestFrame(positionMs: Long, durationMs: Long, callback: FrameCallback) {
        if (!isPreviewAvailable()) {
            postResult(callback, positionMs, null)
            return
        }
        val safeDur = if (durationMs > 0L) durationMs else currentDurationMs
        val bucketMs = computeBucketMs(positionMs, safeDur)
        getLiveBitmap(bucketMs)?.let { cached ->
            postResult(callback, positionMs, cached)
            return
        }

        val req = PendingRequest(
            gen = sourceGen.get(),
            bucketMs = bucketMs,
            positionMs = positionMs,
            callback = callback
        )
        latestPendingRequest.set(req)
        if (drainScheduled.compareAndSet(false, true)) {
            try {
                executor.execute { drainLoop() }
            } catch (_: Throwable) {
                drainScheduled.set(false)
            }
        }
    }

    private fun drainLoop() {
        try {
            while (!released) {
                val req = latestPendingRequest.getAndSet(null)
                if (req == null) {
                    drainScheduled.set(false)
                    if (latestPendingRequest.get() == null || released) {
                        return
                    }
                    if (!drainScheduled.compareAndSet(false, true)) {
                        return
                    }
                    continue
                }
                if (req.gen != sourceGen.get()) {
                    continue
                }
                val cached = getLiveBitmap(req.bucketMs)
                if (cached != null) {
                    postResult(req.callback, req.positionMs, cached)
                    continue
                }
                val bmp = decodeFrameSafely(req)
                if (!released && req.gen == sourceGen.get()) {
                    postResult(req.callback, req.positionMs, bmp)
                }
            }
        } finally {
            drainScheduled.set(false)
        }
    }

    private fun decodeFrameSafely(req: PendingRequest): Bitmap? {
        if (released || req.gen != sourceGen.get() || sourceUnsupported) {
            return null
        }
        val url = currentUrl ?: return null
        try {
            val retriever = ensureRetrieverForGen(req.gen, url) ?: return null
            if (released || req.gen != sourceGen.get()) {
                return null
            }
            val timeUs = req.bucketMs * 1000L
            val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    THUMB_WIDTH_PX,
                    THUMB_HEIGHT_PX
                )
            } else {
                retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
            if (raw == null || raw.isRecycled) {
                return null
            }
            val scaled = if (raw.width > THUMB_WIDTH_PX || raw.height > THUMB_HEIGHT_PX) {
                val ratio = minOf(
                    THUMB_WIDTH_PX.toFloat() / raw.width.toFloat(),
                    THUMB_HEIGHT_PX.toFloat() / raw.height.toFloat()
                )
                val targetW = (raw.width * ratio).toInt().coerceAtLeast(1)
                val targetH = (raw.height * ratio).toInt().coerceAtLeast(1)
                val down = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
                if (down !== raw) {
                    raw.recycle()
                }
                down
            } else {
                raw
            }
            if (!released && req.gen == sourceGen.get() && !scaled.isRecycled) {
                memoryCache.put(req.bucketMs, scaled)
                return scaled
            }
            return null
        } catch (_: Throwable) {
            releaseWorkerRetriever()
            if (req.gen == sourceGen.get()) {
                sourceUnsupported = true
            }
            return null
        }
    }

    private fun ensureRetrieverForGen(gen: Int, url: String): MediaMetadataRetriever? {
        if (workerRetriever != null && workerRetrieverGen == gen) {
            return workerRetriever
        }
        releaseWorkerRetriever()
        val retriever = MediaMetadataRetriever()
        try {
            val lower = url.lowercase(Locale.ROOT)
            when {
                lower.startsWith("content://") -> {
                    val ctx = appContext ?: throw IllegalStateException("Missing context")
                    retriever.setDataSource(ctx, Uri.parse(url))
                }
                lower.startsWith("file://") -> {
                    val path = Uri.parse(url).path
                    if (!path.isNullOrEmpty()) {
                        retriever.setDataSource(path)
                    } else {
                        val ctx = appContext ?: throw IllegalStateException("Missing context")
                        retriever.setDataSource(ctx, Uri.parse(url))
                    }
                }
                lower.startsWith("/") -> retriever.setDataSource(url)
                lower.startsWith("http://") || lower.startsWith("https://") -> {
                    val headerMap = HashMap<String, String>()
                    currentHeaders?.forEach { (k, v) ->
                        if (k.isNotBlank()) headerMap[k] = v
                    }
                    val hasUa = headerMap.keys.any { it.equals("User-Agent", ignoreCase = true) }
                    if (!hasUa) {
                        headerMap["User-Agent"] = DEFAULT_HTTP_UA
                    }
                    retriever.setDataSource(url, headerMap)
                }
                else -> {
                    val ctx = appContext ?: throw IllegalStateException("Missing context")
                    retriever.setDataSource(ctx, Uri.parse(url))
                }
            }
            workerRetriever = retriever
            workerRetrieverGen = gen
            return retriever
        } catch (t: Throwable) {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
            throw t
        }
    }

    private fun releaseWorkerRetriever() {
        val r = workerRetriever
        workerRetriever = null
        workerRetrieverGen = -1
        if (r != null) {
            try {
                r.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun scheduleWorkerReleaseOnly() {
        if (released) return
        try {
            executor.execute { releaseWorkerRetriever() }
        } catch (_: Throwable) {
        }
    }

    private fun postResult(callback: FrameCallback, positionMs: Long, bitmap: Bitmap?) {
        if (released) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            callback.onFrameReady(positionMs, bitmap)
        } else {
            mainHandler.post {
                if (!released) {
                    callback.onFrameReady(positionMs, bitmap)
                }
            }
        }
    }

    /**
     * Cancels any queued unstarted thumbnail decode request when scrubbing stops.
     */
    fun cancelPending() {
        latestPendingRequest.set(null)
    }

    /**
     * Evicts decoded thumbnail bitmaps under system memory pressure.
     */
    fun trimMemory() {
        memoryCache.evictAll()
    }

    /**
     * Permanently releases decoder resources and background executor on player destroy.
     */
    fun release() {
        released = true
        sourceGen.incrementAndGet()
        latestPendingRequest.set(null)
        memoryCache.evictAll()
        try {
            executor.execute { releaseWorkerRetriever() }
        } catch (_: Throwable) {
        }
        executor.shutdownNow()
    }
}
