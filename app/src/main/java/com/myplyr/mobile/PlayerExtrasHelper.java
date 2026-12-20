package com.myplyr.mobile;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.PlayerView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import com.myplyr.mobile.i18n.T;

/**
 * Cinema-grade Player Pro helpers:
 * - Finish-time clock calculation & Arabic formatting (speed-aware)
 * - A-B loop state machine
 * - Live channel recall tracker (A <-> B)
 * - Clean video-surface screenshot capture via PixelCopy + MediaStore
 * - HTTP headers / sidecar subtitle Intent extraction
 */
@UnstableApi
public final class PlayerExtrasHelper {

    public static final long MIN_AB_LOOP_DURATION_MS = 500L;

    private PlayerExtrasHelper() {
    }

    // =========================================================================
    // 1. Finish-Time Clock (speed-aware)
    // =========================================================================

    /**
     * Computes real wall-clock remaining duration in milliseconds, adjusted for playback speed.
     * Returns -1 if duration is unknown/live or inputs are invalid.
     */
    public static long computeRemainingRealMs(long positionMs, long durationMs, float speed) {
        if (durationMs <= 0L || positionMs < 0L) {
            return -1L;
        }
        long mediaRemainingMs = Math.max(0L, durationMs - positionMs);
        float safeSpeed = (speed > 0.05f && !Float.isNaN(speed) && !Float.isInfinite(speed))
                ? speed
                : 1.0f;
        return Math.round((double) mediaRemainingMs / (double) safeSpeed);
    }

    /**
     * Computes estimated local finish epoch timestamp (ms), adjusted for playback speed.
     * Returns -1 if duration is unknown/live.
     */
    public static long computeFinishEpochMs(long nowEpochMs, long positionMs, long durationMs, float speed) {
        long remainingRealMs = computeRemainingRealMs(positionMs, durationMs, speed);
        if (remainingRealMs < 0L) {
            return -1L;
        }
        return nowEpochMs + remainingRealMs;
    }

    /**
     * Formats an epoch timestamp into 12-hour Arabic clock format like "11:45 م" or "9:05 ص".
     */
    @NonNull
    public static String formatClockArabic(long epochMs) {
        return formatClockArabic(epochMs, TimeZone.getDefault());
    }

    @NonNull
    public static String formatClockArabic(long epochMs, @NonNull TimeZone timeZone) {
        Calendar cal = Calendar.getInstance(timeZone, Locale.US);
        cal.setTimeInMillis(epochMs);
        int hour24 = cal.get(Calendar.HOUR_OF_DAY);
        int minute = cal.get(Calendar.MINUTE);
        boolean isPm = hour24 >= 12;
        int hour12 = hour24 % 12;
        if (hour12 == 0) {
            hour12 = 12;
        }
        return String.format(Locale.US, "%d:%02d %s", hour12, minute, isPm ? T.tr("م", "PM") : T.tr("ص", "AM"));
    }

    /**
     * Formats duration in ms as "MM:SS" or "H:MM:SS" (using US digits for crisp UI).
     */
    @NonNull
    public static String formatDurationCompact(long ms) {
        if (ms <= 0L) {
            return "00:00";
        }
        long totalSec = ms / 1000L;
        long h = totalSec / 3600L;
        long m = (totalSec % 3600L) / 60L;
        long s = totalSec % 60L;
        if (h > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    /**
     * Builds the combined remaining + finish time summary string, e.g. "متبقٍ 23:10 · ينتهي 11:45 م".
     * Returns empty string if duration is invalid/live.
     */
    @NonNull
    public static String formatFinishSummary(long nowEpochMs, long positionMs, long durationMs, float speed) {
        return formatFinishSummary(nowEpochMs, positionMs, durationMs, speed, TimeZone.getDefault());
    }

    @NonNull
    public static String formatFinishSummary(long nowEpochMs, long positionMs, long durationMs,
                                             float speed, @NonNull TimeZone timeZone) {
        long remainingRealMs = computeRemainingRealMs(positionMs, durationMs, speed);
        if (remainingRealMs < 0L) {
            return "";
        }
        long finishEpochMs = nowEpochMs + remainingRealMs;
        return T.tr("متبقٍ ", "Remaining ") + formatDurationCompact(remainingRealMs)
                + T.tr(" · ينتهي ", " · ends ") + formatClockArabic(finishEpochMs, timeZone);
    }

    /**
     * Formats local 24h time and optional battery percentage for the player top bar,
     * e.g. "22:45 · 🔋 84%" (or "22:45" when batteryPct < 0).
     */
    @NonNull
    public static String formatClockAndBattery(long epochMs, int batteryPct) {
        return formatClockAndBattery(epochMs, batteryPct, TimeZone.getDefault());
    }

    @NonNull
    public static String formatClockAndBattery(long epochMs, int batteryPct, @NonNull TimeZone timeZone) {
        Calendar cal = Calendar.getInstance(timeZone, Locale.US);
        cal.setTimeInMillis(epochMs);
        int hour24 = cal.get(Calendar.HOUR_OF_DAY);
        int minute = cal.get(Calendar.MINUTE);
        String timeStr = String.format(Locale.US, "%02d:%02d", hour24, minute);
        if (batteryPct >= 0) {
            int clamped = Math.max(0, Math.min(100, batteryPct));
            return timeStr + " · 🔋 " + clamped + "%";
        }
        return timeStr;
    }

    /**
     * Reads current device battery percentage [0..100], or -1 if unavailable.
     */
    public static int getBatteryPercentage(@Nullable Context context) {
        if (context == null) {
            return -1;
        }
        try {
            Intent status = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (status != null) {
                int level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                if (level >= 0 && scale > 0) {
                    return Math.max(0, Math.min(100, Math.round((level * 100.0f) / scale)));
                }
            }
            BatteryManager bm = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
            if (bm != null) {
                int cap = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                if (cap >= 0 && cap <= 100) {
                    return cap;
                }
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    // =========================================================================
    // 2. A-B Loop State Machine
    // =========================================================================

    public static final class AbLoopState {
        private long pointAMs = -1L;
        private long pointBMs = -1L;

        public void setA(long posMs) {
            this.pointAMs = Math.max(0L, posMs);
            if (this.pointBMs >= 0L && this.pointBMs < this.pointAMs + MIN_AB_LOOP_DURATION_MS) {
                this.pointBMs = -1L;
            }
        }

        /**
         * Sets point B. If A is unset, defaults A to 0.
         * Returns false if posMs is not at least MIN_AB_LOOP_DURATION_MS after A.
         */
        public boolean setB(long posMs) {
            long candidateB = Math.max(0L, posMs);
            long baseA = this.pointAMs >= 0L ? this.pointAMs : 0L;
            if (candidateB < baseA + MIN_AB_LOOP_DURATION_MS) {
                return false;
            }
            this.pointAMs = baseA;
            this.pointBMs = candidateB;
            return true;
        }

        public void clear() {
            this.pointAMs = -1L;
            this.pointBMs = -1L;
        }

        public boolean hasA() {
            return this.pointAMs >= 0L;
        }

        public boolean hasB() {
            return this.pointBMs >= 0L;
        }

        public boolean isActive() {
            return this.pointAMs >= 0L && this.pointBMs >= this.pointAMs + MIN_AB_LOOP_DURATION_MS;
        }

        public long getPointAMs() {
            return this.pointAMs;
        }

        public long getPointBMs() {
            return this.pointBMs;
        }

        /**
         * Returns true when playback has reached or passed B while A-B loop is active.
         */
        public boolean shouldLoopBack(long currentPosMs) {
            return isActive() && currentPosMs >= this.pointBMs;
        }

        @NonNull
        public String formatPillText() {
            if (isActive()) {
                return "🔁 " + formatDurationCompact(pointAMs) + " ↔ " + formatDurationCompact(pointBMs);
            }
            if (hasA()) {
                return "🔁 A " + formatDurationCompact(pointAMs);
            }
            return "";
        }
    }

    // =========================================================================
    // 3. Live Channel Recall Tracker
    // =========================================================================

    public static final class ChannelEntry {
        @Nullable public final String id;
        @Nullable public final String name;
        @NonNull public final String streamUrl;
        @Nullable public final String epgChannelId;
        public final int index;

        public ChannelEntry(@Nullable String id, @Nullable String name,
                            @NonNull String streamUrl, @Nullable String epgChannelId, int index) {
            this.id = id;
            this.name = name;
            this.streamUrl = streamUrl;
            this.epgChannelId = epgChannelId;
            this.index = index;
        }
    }

    public static final class ChannelRecallTracker {
        @Nullable private ChannelEntry current;
        @Nullable private ChannelEntry previous;

        public void onChannelTuned(@Nullable ChannelEntry next) {
            if (next == null || next.streamUrl.isEmpty()) {
                return;
            }
            if (this.current != null && !isSameChannel(this.current, next)) {
                this.previous = this.current;
            }
            this.current = next;
        }

        public boolean canRecall() {
            return this.previous != null && !this.previous.streamUrl.isEmpty();
        }

        @Nullable
        public ChannelEntry getPrevious() {
            return this.previous;
        }

        @Nullable
        public ChannelEntry getCurrent() {
            return this.current;
        }

        public void reset() {
            this.current = null;
            this.previous = null;
        }

        public static boolean isSameChannel(@Nullable ChannelEntry a, @Nullable ChannelEntry b) {
            if (a == null || b == null) {
                return false;
            }
            if (a.id != null && !a.id.isEmpty() && b.id != null && !b.id.isEmpty()) {
                return a.id.equals(b.id);
            }
            return a.streamUrl.equals(b.streamUrl);
        }
    }

    // =========================================================================
    // 4. Clean Frame Screenshot (PixelCopy + MediaStore)
    // =========================================================================

    public interface ScreenshotCallback {
        void onSuccess(@NonNull String displayPath);
        void onError(@NonNull String message);
        void onUnsupported();
    }

    public static void captureVideoSurface(@NonNull Activity activity,
                                           @NonNull PlayerView playerView,
                                           @NonNull ScreenshotCallback callback) {
        View videoSurface = playerView.getVideoSurfaceView();
        Handler mainHandler = new Handler(Looper.getMainLooper());

        if (videoSurface instanceof TextureView) {
            TextureView tv = (TextureView) videoSurface;
            if (!tv.isAvailable() || tv.getWidth() <= 0 || tv.getHeight() <= 0) {
                callback.onError("Video surface not ready");
                return;
            }
            Bitmap bmp = tv.getBitmap();
            if (bmp == null) {
                callback.onError("Failed to capture TextureView bitmap");
                return;
            }
            saveBitmapAsync(activity.getApplicationContext(), bmp, mainHandler, callback);
            return;
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            callback.onUnsupported();
            return;
        }

        if (!(videoSurface instanceof SurfaceView)) {
            callback.onError("No video surface found");
            return;
        }

        SurfaceView sv = (SurfaceView) videoSurface;
        int width = sv.getWidth();
        int height = sv.getHeight();
        SurfaceHolder holder = sv.getHolder();
        Surface surface = holder != null ? holder.getSurface() : null;
        if (width <= 0 || height <= 0 || surface == null || !surface.isValid()) {
            callback.onError("Video surface not ready");
            return;
        }

        final Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(sv, bitmap, copyResult -> {
                if (copyResult == PixelCopy.SUCCESS) {
                    saveBitmapAsync(activity.getApplicationContext(), bitmap, mainHandler, callback);
                } else {
                    bitmap.recycle();
                    callback.onError("PixelCopy failed: " + copyResult);
                }
            }, mainHandler);
        } catch (Throwable t) {
            bitmap.recycle();
            callback.onError(t.getMessage() != null ? t.getMessage() : "PixelCopy error");
        }
    }

    private static void saveBitmapAsync(@NonNull Context appContext,
                                        @NonNull Bitmap bitmap,
                                        @NonNull Handler mainHandler,
                                        @NonNull ScreenshotCallback callback) {
        new Thread(() -> {
            try {
                String savedPath = savePngToPicturesMyPlyr(appContext, bitmap);
                mainHandler.post(() -> callback.onSuccess(savedPath));
            } catch (Throwable t) {
                String msg = t.getMessage() != null ? t.getMessage() : "Save failed";
                mainHandler.post(() -> callback.onError(msg));
            } finally {
                if (!bitmap.isRecycled()) {
                    bitmap.recycle();
                }
            }
        }, "player-pro-screenshot").start();
    }

    @NonNull
    private static String savePngToPicturesMyPlyr(@NonNull Context context, @NonNull Bitmap bitmap) throws Exception {
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String fileName = "MyPlyr_" + ts + ".png";

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = context.getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
            values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/MyPlyr");
            values.put(MediaStore.Images.Media.IS_PENDING, 1);

            Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                throw new IllegalStateException("MediaStore insert returned null");
            }
            try (OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null || !bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw new IllegalStateException("Failed to write PNG stream");
                }
            } catch (Exception e) {
                resolver.delete(uri, null, null);
                throw e;
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            resolver.update(uri, values, null, null);
            return "Pictures/MyPlyr/" + fileName;
        }

        File picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
        File targetDir = new File(picturesDir, "MyPlyr");
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            File fallbackBase = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
            if (fallbackBase == null) {
                fallbackBase = context.getFilesDir();
            }
            targetDir = new File(fallbackBase, "MyPlyr");
            targetDir.mkdirs();
        }
        File outFile = new File(targetDir, fileName);
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                throw new IllegalStateException("Failed to compress PNG");
            }
        }
        MediaScannerConnection.scanFile(context, new String[]{outFile.getAbsolutePath()},
                new String[]{"image/png"}, null);
        return outFile.getAbsolutePath();
    }

    // =========================================================================
    // 5. Intent HTTP Headers & Sidecar Subtitle Parsing
    // =========================================================================

    /**
     * Extracts optional HTTP headers from an Intent (supports Bundle extra, Authorization extra,
     * and common WebDAV header extras).
     */
    @NonNull
    public static Map<String, String> extractHttpHeaders(@Nullable Intent intent) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (intent == null) {
            return headers;
        }
        Bundle hdrBundle = intent.getBundleExtra("http_headers");
        if (hdrBundle == null) {
            hdrBundle = intent.getBundleExtra("headers");
        }
        if (hdrBundle != null) {
            for (String key : hdrBundle.keySet()) {
                String val = hdrBundle.getString(key);
                if (key != null && !key.trim().isEmpty() && val != null && !val.isEmpty()) {
                    headers.put(key.trim(), val);
                }
            }
        }
        String auth = intent.getStringExtra(WebDavClient.EXTRA_HTTP_AUTHORIZATION);
        if (auth == null || auth.isEmpty()) {
            auth = intent.getStringExtra("auth_header");
        }
        if (auth == null || auth.isEmpty()) {
            auth = intent.getStringExtra("Authorization");
        }
        if (auth == null || auth.isEmpty()) {
            auth = intent.getStringExtra("authorization");
        }
        if (auth != null && !auth.trim().isEmpty()) {
            headers.put("Authorization", auth.trim());
        }
        String ua = intent.getStringExtra("user_agent");
        if (ua != null && !ua.trim().isEmpty()) {
            headers.put("User-Agent", ua.trim());
        }
        return headers;
    }

    @Nullable
    public static String extractSidecarSubtitleUrl(@Nullable Intent intent) {
        if (intent == null) {
            return null;
        }
        String subUrl = intent.getStringExtra(WebDavClient.EXTRA_SUBTITLE_URL);
        if (subUrl == null || subUrl.trim().isEmpty()) {
            subUrl = intent.getStringExtra("sub_url");
        }
        return (subUrl != null && !subUrl.trim().isEmpty()) ? subUrl.trim() : null;
    }

    @Nullable
    public static String extractSidecarSubtitleName(@Nullable Intent intent) {
        if (intent == null) {
            return null;
        }
        String name = intent.getStringExtra(WebDavClient.EXTRA_SUBTITLE_NAME);
        return (name != null && !name.trim().isEmpty()) ? name.trim() : null;
    }

    @Nullable
    public static String extractSidecarSubtitleMime(@Nullable Intent intent) {
        if (intent == null) {
            return null;
        }
        String mime = intent.getStringExtra(WebDavClient.EXTRA_SUBTITLE_MIME);
        return (mime != null && !mime.trim().isEmpty()) ? mime.trim() : null;
    }

    @NonNull
    public static String inferSubtitleMimeType(@NonNull String urlOrName) {
        String lower = urlOrName.toLowerCase(Locale.ROOT);
        int q = lower.indexOf('?');
        if (q >= 0) {
            lower = lower.substring(0, q);
        }
        if (lower.endsWith(".vtt")) {
            return "text/vtt";
        }
        if (lower.endsWith(".ass") || lower.endsWith(".ssa")) {
            return "text/x-ssa";
        }
        return "application/x-subrip";
    }
}
