package com.myplyr.mobile;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.MediaMetadataRetriever;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;

import com.yausername.ffmpeg.FFmpeg;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import com.yausername.youtubedl_android.YoutubeDLResponse;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import kotlin.Unit;
import kotlin.jvm.functions.Function3;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import com.myplyr.mobile.i18n.T;

/**
 * Universal background download service powered by yt-dlp & bundled FFmpeg.
 * Provides foreground progress notifications, pause/resume, and automatic MediaStore indexing.
 */
@OptIn(markerClass = UnstableApi.class)
public class DownloadService extends Service {

    private static final String TAG = "DownloadService";

    public static final String ACTION_START_DOWNLOAD = "com.myplyr.mobile.action.START_DOWNLOAD";
    public static final String ACTION_PAUSE = "com.myplyr.mobile.action.PAUSE_DOWNLOAD";
    public static final String ACTION_RESUME = "com.myplyr.mobile.action.RESUME_DOWNLOAD";
    public static final String ACTION_CANCEL = "com.myplyr.mobile.action.CANCEL_DOWNLOAD";
    public static final String ACTION_COMPRESS = "com.myplyr.mobile.action.COMPRESS_DOWNLOAD";

    public static final String EXTRA_ID = "id";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_FORMAT = "format";
    public static final String EXTRA_AUDIO_ONLY = "audio_only";
    public static final String EXTRA_ICON = "icon";
    public static final String EXTRA_SERIES = "series";
    public static final String EXTRA_EP = "ep";
    public static final String EXTRA_TARGET_QUALITY = "target_quality";
    public static final String EXTRA_SYNCED_SUB_PATH = "synced_sub_path";
    public static final String EXTRA_EMB_SUB_ORDINAL = "emb_sub_ordinal";
    public static final String EXTRA_EMB_SUB_SCALE = "emb_sub_scale";
    public static final String EXTRA_EMB_SUB_OFFSET_MS = "emb_sub_offset_ms";
    public static final String EXTRA_HTTP_HEADERS_JSON = "http_headers_json";
    public static final String EXTRA_HTTP_HEADERS = "http_headers";

    private static final String CHANNEL_ID = "downloads";
    private static final int NOTIF_ID_FOREGROUND = 1001;

    public static final Set<Long> activeIds = Collections.synchronizedSet(new HashSet<>());
    private final Map<Long, DownloadTask> runningTasks = new ConcurrentHashMap<>();
    /**
     * v7.18.0: سقف التحميلات المتزامنة بدل cachedThreadPool غير المحدود.
     * خطوط IPTV غالباً max_connections = 1، فتحميل 5 حلقات معاً يجعل السيرفر يحظر الـIP مؤقتاً.
     */
    private static final int MAX_PARALLEL_DOWNLOADS = 2;
    private final Object serviceStateLock = new Object();
    private final ExecutorService executor = createDownloadExecutor();

    private static ExecutorService createDownloadExecutor() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(
                MAX_PARALLEL_DOWNLOADS, MAX_PARALLEL_DOWNLOADS, 60L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>());
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    private PowerManager.WakeLock wakeLock;
    private boolean isForegroundStarted = false;

    private static final Pattern PROGRESS_SIZE_PATTERN = Pattern.compile("of\\s+~?\\s*([0-9.]+\\s*[KMGTP]?i?B)", Pattern.CASE_INSENSITIVE);

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            checkStopService();
            return START_NOT_STICKY;
        }

        String action = intent.getAction();
        // v7.18.0: الخدمة تُشغَّل بـ startForegroundService، فيجب startForeground خلال 5 ثوانٍ
        // حتى في مسارات الخروج المبكر — وإلا ForegroundServiceDidNotStartInTimeException.
        if (ACTION_START_DOWNLOAD.equals(action) || ACTION_RESUME.equals(action) || ACTION_COMPRESS.equals(action)) {
            ensureForeground("MyPlyr", getString(R.string.download_status_downloading, 0));
        }
        if (ACTION_START_DOWNLOAD.equals(action)) {
            handleStartDownload(intent);
        } else if (ACTION_PAUSE.equals(action)) {
            handlePauseDownload(intent);
        } else if (ACTION_RESUME.equals(action)) {
            handleResumeDownload(intent);
        } else if (ACTION_CANCEL.equals(action)) {
            handleCancelDownload(intent);
        } else if (ACTION_COMPRESS.equals(action)) {
            handleCompressDownload(intent);
        }

        return START_NOT_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onTimeout(int startId, int fgsType) {
        Log.w(TAG, "DownloadService reached Android 15 dataSync timeout; pausing active downloads");
        synchronized (serviceStateLock) {
            for (Map.Entry<Long, DownloadTask> entry : new ArrayList<>(runningTasks.entrySet())) {
                long id = entry.getKey();
                DownloadTask task = entry.getValue();
                if (task != null) {
                    task.cancelOrPause();
                }
                activeIds.remove(id);
                try {
                    JSONObject obj = DownloadStore.getInstance(this).get(id);
                    if (obj != null) {
                        DownloadStore.getInstance(this).updateProgress(
                                id,
                                DownloadStore.STATUS_PAUSED,
                                obj.optLong("downloadedBytes", 0L),
                                obj.optLong("totalBytes", 0L),
                                obj.optString("localUri"),
                                obj.optString("filePath")
                        );
                    }
                } catch (Throwable ignored) {
                }
            }
            runningTasks.clear();
            forceReleaseWakeLock();
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
            isForegroundStarted = false;
        }
        stopSelf(startId);
    }

    @Override
    public void onDestroy() {
        synchronized (serviceStateLock) {
            for (Map.Entry<Long, DownloadTask> entry : new ArrayList<>(runningTasks.entrySet())) {
                activeIds.remove(entry.getKey());
                if (entry.getValue() != null) {
                    entry.getValue().cancelOrPause();
                }
            }
            runningTasks.clear();
            forceReleaseWakeLock();
            isForegroundStarted = false;
        }
        executor.shutdownNow();
        super.onDestroy();
    }

    private void handleStartDownload(Intent intent) {
        String url = intent.getStringExtra(EXTRA_URL);
        if (url == null || url.trim().isEmpty()) {
            checkStopService();
            return;
        }

        String title = intent.getStringExtra(EXTRA_TITLE);
        String format = intent.getStringExtra(EXTRA_FORMAT);
        boolean audioOnly = intent.getBooleanExtra(EXTRA_AUDIO_ONLY, false);
        String iconUrl = intent.getStringExtra(EXTRA_ICON);
        long explicitId = intent.getLongExtra(EXTRA_ID, 0L);
        String targetQuality = intent.getStringExtra(EXTRA_TARGET_QUALITY);
        if (targetQuality == null || targetQuality.trim().isEmpty()) {
            targetQuality = new SettingsStore(this).getDownloadQuality();
        }

        long id = (explicitId > 0) ? explicitId : System.currentTimeMillis();
        if (runningTasks.containsKey(id)) {
            return;
        }

        String displayTitle = (title != null && !title.trim().isEmpty()) ? title.trim() : T.tr("فيديو", "Video");
        File dir = getDownloadsDir();

        DownloadStore.getInstance(this).addOrUpdate(
                id,
                displayTitle,
                url,
                "",
                new File(dir, sanitizeFilename(displayTitle) + (audioOnly ? ".m4a" : ".mp4")).getAbsolutePath(),
                DownloadStore.STATUS_RUNNING,
                0L,
                iconUrl
        );

        if (format != null && !format.isEmpty()) {
            DownloadStore.getInstance(this).setMeta(id, "format", format);
        }
        DownloadStore.getInstance(this).setMeta(id, "audioOnly", String.valueOf(audioOnly));
        DownloadStore.getInstance(this).setMeta(id, "targetQuality", targetQuality);
        DownloadStore.getInstance(this).setMeta(id, "stage", null);
        String series = intent.getStringExtra(EXTRA_SERIES);
        String ep = intent.getStringExtra(EXTRA_EP);
        if (series != null && !series.isEmpty()) {
            DownloadStore.getInstance(this).setMeta(id, "series", series);
        }
        if (ep != null && !ep.isEmpty()) {
            DownloadStore.getInstance(this).setMeta(id, "ep", ep);
        }
        String syncedSubPath = intent.getStringExtra(EXTRA_SYNCED_SUB_PATH);
        if (syncedSubPath != null && !syncedSubPath.isEmpty()) {
            DownloadStore.getInstance(this).setMeta(id, "syncedSubPath", syncedSubPath);
        }
        int embSubOrdinal = intent.getIntExtra(EXTRA_EMB_SUB_ORDINAL, -1);
        double embSubScale = intent.getDoubleExtra(EXTRA_EMB_SUB_SCALE, 1.0);
        long embSubOffsetMs = intent.getLongExtra(EXTRA_EMB_SUB_OFFSET_MS, 0L);
        if (embSubOrdinal >= 0) {
            DownloadStore.getInstance(this).setMeta(id, "embSubOrdinal", String.valueOf(embSubOrdinal));
        }
        if (Math.abs(embSubScale - 1.0) >= 0.0001) {
            DownloadStore.getInstance(this).setMeta(id, "embSubScale", String.valueOf(embSubScale));
        }
        if (embSubOffsetMs != 0L) {
            DownloadStore.getInstance(this).setMeta(id, "embSubOffsetMs", String.valueOf(embSubOffsetMs));
        }
        Map<String, String> httpHeaders = extractSanitizedHeadersFromIntent(intent);
        if (!httpHeaders.isEmpty()) {
            String serializedHeaders = DownloadHelper.serializeHttpHeadersJson(httpHeaders);
            if (!serializedHeaders.isEmpty()) {
                DownloadStore.getInstance(this).setMeta(id, "httpHeaders", serializedHeaders);
            }
        }

        ensureForeground(displayTitle, getString(R.string.download_status_downloading, 0));

        DownloadTask task = new DownloadTask(id, displayTitle, url, format, audioOnly, iconUrl, targetQuality, httpHeaders, null, dir);
        synchronized (serviceStateLock) {
            runningTasks.put(id, task);
            activeIds.add(id);
            acquireWakeLock();
            executor.execute(task);
        }
    }

    private void handlePauseDownload(Intent intent) {
        long id = intent.getLongExtra(EXTRA_ID, 0L);
        if (id <= 0) {
            checkStopService();
            return;
        }

        DownloadTask task;
        synchronized (serviceStateLock) {
            task = runningTasks.remove(id);
            activeIds.remove(id);
        }
        if (task != null) {
            task.cancelOrPause();
        }

        JSONObject obj = DownloadStore.getInstance(this).get(id);
        if (obj != null) {
            long currentDownloaded = obj.optLong("downloadedBytes", 0);
            long total = obj.optLong("totalBytes", 0);
            DownloadStore.getInstance(this).updateProgress(
                    id,
                    DownloadStore.STATUS_PAUSED,
                    currentDownloaded,
                    total,
                    obj.optString("localUri"),
                    obj.optString("filePath")
            );
        }
        checkStopService();
    }

    private void handleResumeDownload(Intent intent) {
        long id = intent.getLongExtra(EXTRA_ID, 0L);
        if (id <= 0) {
            checkStopService();
            return;
        }

        synchronized (serviceStateLock) {
            if (runningTasks.containsKey(id)) {
                return;
            }
        }

        JSONObject obj = DownloadStore.getInstance(this).get(id);
        if (obj == null) {
            checkStopService();
            return;
        }

        String url = obj.optString("url");
        if (url == null || url.trim().isEmpty()) {
            checkStopService();
            return;
        }

        String title = obj.optString("title", T.tr("فيديو محمل", "Downloaded video"));
        String format = obj.optString("format", null);
        boolean audioOnly = "true".equalsIgnoreCase(obj.optString("audioOnly", "false"));
        String iconUrl = obj.optString("iconUrl");
        String targetQuality = obj.optString("targetQuality", SettingsStore.DL_QUALITY_ORIGINAL);
        Map<String, String> httpHeaders = DownloadHelper.parseHttpHeadersJson(obj.optString("httpHeaders", ""));

        ensureForeground(title, getString(R.string.download_status_downloading, 0));

        DownloadTask task = new DownloadTask(id, title, url, format, audioOnly, iconUrl, targetQuality, httpHeaders, null, getDownloadsDir());
        synchronized (serviceStateLock) {
            runningTasks.put(id, task);
            activeIds.add(id);
            acquireWakeLock();
            executor.execute(task);
        }
    }

    private void handleCompressDownload(Intent intent) {
        long id = intent.getLongExtra(EXTRA_ID, 0L);
        if (id <= 0 || runningTasks.containsKey(id)) {
            checkStopService();
            return;
        }
        JSONObject obj = DownloadStore.getInstance(this).get(id);
        if (obj == null) {
            checkStopService();
            return;
        }
        String filePath = obj.optString("filePath");
        File f = (filePath != null && !filePath.isEmpty()) ? new File(filePath) : null;
        if (f == null || !f.exists() || f.length() <= 0L) {
            checkStopService();
            return;
        }
        String title = obj.optString("title", T.tr("فيديو محمل", "Downloaded video"));
        String url = obj.optString("url", "");
        String iconUrl = obj.optString("iconUrl", "");
        String targetQuality = intent.getStringExtra(EXTRA_TARGET_QUALITY);
        if (SettingsStore.parseTargetHeight(targetQuality) <= 0) {
            targetQuality = SettingsStore.DL_QUALITY_480;
        }

        DownloadStore.getInstance(this).updateProgress(
                id, DownloadStore.STATUS_RUNNING, 0L, f.length(), obj.optString("localUri"), f.getAbsolutePath());
        DownloadStore.getInstance(this).setMeta(id, "targetQuality", targetQuality);
        DownloadStore.getInstance(this).setMeta(id, "stage", "compressing");
        DownloadStore.getInstance(this).setMeta(id, "pct", "0");

        ensureForeground(title, T.tr("جاري الضغط إلى ", "Compressing to ") + targetQuality + "p...");

        DownloadTask task = new DownloadTask(id, title, url, null, false, iconUrl, targetQuality, Collections.emptyMap(), f, getDownloadsDir());
        synchronized (serviceStateLock) {
            runningTasks.put(id, task);
            activeIds.add(id);
            acquireWakeLock();
            executor.execute(task);
        }
    }

    private void handleCancelDownload(Intent intent) {
        long id = intent.getLongExtra(EXTRA_ID, 0L);
        if (id <= 0) {
            checkStopService();
            return;
        }

        DownloadTask task;
        synchronized (serviceStateLock) {
            task = runningTasks.remove(id);
            activeIds.remove(id);
        }
        if (task != null) {
            task.cancelOrPause();
        }

        DownloadStore.getInstance(this).delete(id);
        checkStopService();
    }

    private class DownloadTask implements Runnable {
        private final long id;
        private final String title;
        private final String url;
        private final String format;
        private final boolean audioOnly;
        private final String iconUrl;
        private final String targetQuality;
        private final Map<String, String> httpHeaders;
        private final File compressOnlyFile;
        private final File dir;
        private final String procId;
        private final AtomicReference<Process> activeFfmpegProcess = new AtomicReference<>();
        private volatile boolean isCancelled = false;
        private long lastProgressUpdate = 0L;

        DownloadTask(long id, String title, String url, String format, boolean audioOnly, String iconUrl, String targetQuality, @Nullable Map<String, String> httpHeaders, File compressOnlyFile, File dir) {
            this.id = id;
            this.title = title;
            this.url = url;
            this.format = format;
            this.audioOnly = audioOnly;
            this.iconUrl = iconUrl;
            this.targetQuality = targetQuality != null ? targetQuality : SettingsStore.DL_QUALITY_ORIGINAL;
            this.httpHeaders = DownloadHelper.sanitizeHttpHeaders(httpHeaders);
            this.compressOnlyFile = compressOnlyFile;
            this.dir = dir;
            this.procId = "dl_" + id;
        }

        public void cancelOrPause() {
            isCancelled = true;
            try {
                YoutubeDL.getInstance().destroyProcessById(procId);
            } catch (Exception ignored) {
            }
            Process p = activeFfmpegProcess.getAndSet(null);
            if (p != null) {
                try {
                    if (android.os.Build.VERSION.SDK_INT >= 26) {
                        p.destroyForcibly();
                    } else {
                        p.destroy();
                    }
                } catch (Throwable ignored) {
                }
            }
        }

        @Override
        public void run() {
            try {
                if (isCancelled) return;

                if (compressOnlyFile != null) {
                    executeStandaloneCompression();
                    return;
                }

                boolean success = executeDownload(false);
                if (!success && !isCancelled) {
                    Log.w(TAG, "Download attempt 1 failed. Updating yt-dlp binary from GitHub and retrying...");
                    YtdlpUpdater.updateSync(DownloadService.this);
                    if (!isCancelled) {
                        executeDownload(true);
                    }
                }
            } finally {
                synchronized (serviceStateLock) {
                    activeIds.remove(id);
                    runningTasks.remove(id);
                    releaseWakeLock();
                    checkStopService();
                }
            }
        }

        private void executeStandaloneCompression() {
            int targetH = SettingsStore.parseTargetHeight(targetQuality);
            File finalFile = compressOnlyFile;
            File preExtractedSub = null;
            File checkSub = null;
            try {
                if (targetH > 0) {
                    File cacheSubs = new File(getCacheDir(), "subs_dl_extract");
                    if (!cacheSubs.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        cacheSubs.mkdirs();
                    }
                    File candPre = new File(cacheSubs, "comp_pre_emb_" + id + ".srt");
                    if (EmbeddedSubtitleExtractor.extractToSrtSync(
                            DownloadService.this, compressOnlyFile, -1, candPre,
                            activeFfmpegProcess, () -> isCancelled)) {
                        preExtractedSub = candPre;
                    }
                    finalFile = compressFileWithProgress(compressOnlyFile, targetH, true);
                    if (finalFile == null) finalFile = compressOnlyFile;
                    if (!isCancelled
                            && preExtractedSub != null
                            && preExtractedSub.exists()
                            && finalFile.exists()
                            && !finalFile.equals(compressOnlyFile)) {
                        checkSub = new File(cacheSubs, "comp_chk_emb_" + id + ".srt");
                        boolean keptTextSub = EmbeddedSubtitleExtractor.extractToSrtSync(
                                DownloadService.this, finalFile, 0, checkSub,
                                activeFfmpegProcess, () -> isCancelled);
                        if (!keptTextSub && !isCancelled) {
                            String rawSub = SubtitleTextUtil.readFile(preExtractedSub);
                            if (rawSub != null && !rawSub.trim().isEmpty()) {
                                SubtitleSyncEngine.SyncMuxOutcome muxOut =
                                        SubtitleSyncEngine.muxSyncedSubtitleIntoFileSync(
                                                DownloadService.this, finalFile, rawSub, 1.0, 0L, null);
                                if (muxOut.mergedFile != null && muxOut.mergedFile.exists()) {
                                    finalFile = muxOut.mergedFile;
                                }
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "Standalone compression subtitle preservation note: " + t.getMessage());
            } finally {
                if (preExtractedSub != null && preExtractedSub.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    preExtractedSub.delete();
                }
                if (checkSub != null && checkSub.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    checkSub.delete();
                }
            }
            DownloadStore.getInstance(DownloadService.this).setMeta(id, "stage", null);
            if (isCancelled) {
                return;
            }
            if (finalFile.exists()) {
                long size = finalFile.length();
                String finalPath = finalFile.getAbsolutePath();
                Uri uri = Uri.fromFile(finalFile);
                DownloadStore.getInstance(DownloadService.this).updateProgress(
                        id, DownloadStore.STATUS_SUCCESSFUL, size, size, uri.toString(), finalPath);
                DownloadStore.getInstance(DownloadService.this).setMeta(id, "error", null);
                MediaScannerConnection.scanFile(DownloadService.this, new String[]{finalPath}, null, null);
                showCompletionNotification(id, title, finalFile);
            }
        }

        private File compressFileWithProgress(File input, int targetH, boolean forceIfUnknownDuration) {
            if (input == null || !input.exists() || targetH <= 0 || isCancelled) return input;
            int videoH = 0;
            long durMs = 0L;
            MediaMetadataRetriever mmr = null;
            try {
                mmr = new MediaMetadataRetriever();
                mmr.setDataSource(input.getAbsolutePath());
                String hStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                String dStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (hStr != null) videoH = Integer.parseInt(hStr.trim());
                if (dStr != null) durMs = Long.parseLong(dStr.trim());
            } catch (Throwable t) {
                Log.w(TAG, "MediaMetadataRetriever probe failed: " + t.getMessage());
            } finally {
                if (mmr != null) {
                    try {
                        mmr.release();
                    } catch (Throwable ignored) {
                    }
                }
            }

            boolean should = VideoCompressor.shouldCompress(videoH, input.length(), durMs, targetH);
            if (!should && forceIfUnknownDuration && durMs <= 0L && input.length() > 150L * 1024L * 1024L) {
                should = true;
            }
            if (!should) {
                return input;
            }

            DownloadStore.getInstance(DownloadService.this).setMeta(id, "stage", "compressing");
            DownloadStore.getInstance(DownloadService.this).setMeta(id, "pct", "0");
            updateNotificationCompressionProgress(title, targetH, 0);

            File compressed = VideoCompressor.compress(
                    DownloadService.this,
                    input,
                    targetH,
                    durMs,
                    pct -> {
                        if (isCancelled) return;
                        DownloadStore.getInstance(DownloadService.this).setMeta(id, "pct", String.valueOf(pct));
                        updateNotificationCompressionProgress(title, targetH, pct);
                    },
                    activeFfmpegProcess
            );
            DownloadStore.getInstance(DownloadService.this).setMeta(id, "stage", null);
            return (compressed != null && compressed.exists()) ? compressed : input;
        }

        private boolean executeDownload(boolean isRetry) {
            try {
                if (isCancelled) return false;

                try {
                    YoutubeDL.getInstance().init(getApplicationContext());
                } catch (Exception ignored) {
                }
                try {
                    FFmpeg.getInstance().init(getApplicationContext());
                } catch (Throwable ignored) {
                }

                String safeTitle = sanitizeFilename(title);
                String template = dir.getAbsolutePath() + "/" + safeTitle + " [" + id + "].%(ext)s";

                YoutubeDLRequest req = new YoutubeDLRequest(url);
                req.addOption("-o", template);
                req.addOption("--no-mtime");
                req.addOption("--no-playlist");
                req.addOption("--newline");
                req.addOption("--continue");
                req.addOption("--no-update");
                req.addOption("--ignore-errors");
                req.addOption("--extractor-args", "youtube:player_client=ios,web,mweb,android");
                req.addOption("--concurrent-fragments", "4");

                int targetH = SettingsStore.parseTargetHeight(targetQuality);
                if (audioOnly) {
                    req.addOption("-f", "bestaudio[ext=m4a]/bestaudio/best");
                    req.addOption("-x");
                    req.addOption("--audio-format", "m4a");
                    req.addOption("--embed-metadata");
                } else if (format != null && !format.isEmpty()) {
                    req.addOption("-f", format + "+bestaudio/best/" + format);
                    req.addOption("--merge-output-format", "mp4");
                } else if (targetH > 0) {
                    req.addOption("-f", "(bestvideo[ext=mp4][height<=" + targetH + "]+bestaudio[ext=m4a])/(bestvideo[height<=" + targetH + "]+bestaudio)/best[height<=" + targetH + "]/best");
                    req.addOption("--merge-output-format", "mp4");
                } else {
                    // Universal best video (up to 4K) + best audio merged to MP4 via bundled ffmpeg
                    req.addOption("-f", "(bestvideo[ext=mp4][height<=2160]+bestaudio[ext=m4a])/(bestvideo+bestaudio)/best");
                    req.addOption("--merge-output-format", "mp4");
                }
                List<String> subOpts = buildSafeSubtitleYtdlpOptions(
                        audioOnly, hasExplicitSyncedSubPending(), isRetry, url);
                applySubtitleOptionsToRequest(req, subOpts);
                applyHttpHeadersToRequest(req, httpHeaders);

                Log.d(TAG, "Starting yt-dlp download (retry=" + isRetry + "): " + url + " [procId=" + procId + "]");

                YoutubeDLResponse resp = YoutubeDL.getInstance().execute(req, procId, new Function3<Float, Long, String, Unit>() {
                    @Override
                    public Unit invoke(Float progress, Long eta, String line) {
                        if (isCancelled) return Unit.INSTANCE;

                        long now = System.currentTimeMillis();
                        if (now - lastProgressUpdate >= 500) {
                            lastProgressUpdate = now;
                            int p = (progress != null) ? Math.round(progress) : 0;
                            p = Math.max(0, Math.min(100, p));

                            // v7.18.0: كان يُمرَّر p (0..100) مكان البايتات و100L مكان الحجم الكلي،
                            // فيقسمها المحوّل على 1024 ⇒ «(0 KB / 0 KB)» دائماً. الآن نقرأ الحجم الكلي
                            // من سطر yt-dlp ونحسب البايتات المحمّلة فعلياً، ولو لم يتوفر الحجم نحفظ النسبة.
                            long totalBytes = parseTotalBytes(line);
                            long downloadedBytes = (totalBytes > 0) ? (totalBytes * p / 100L) : 0L;

                            updateNotificationProgress(title, p);

                            DownloadStore.getInstance(DownloadService.this).updateProgress(
                                    id,
                                    DownloadStore.STATUS_RUNNING,
                                    downloadedBytes,
                                    totalBytes,
                                    "",
                                    ""
                            );
                            DownloadStore.getInstance(DownloadService.this).setMeta(id, "pct", String.valueOf(p));
                        }
                        return Unit.INSTANCE;
                    }
                });

                if (isCancelled) return false;

                // Find the downloaded file
                File outputFile = findOutputFile(dir, id, safeTitle);
                if (outputFile != null && outputFile.exists() && outputFile.length() > 0) {
                    File preExtractedEmbSub = null;
                    try {
                        if (!audioOnly && targetH > 0 && !isCancelled) {
                            preExtractedEmbSub = maybePreExtractEmbeddedSubBeforeCompression(outputFile);
                            outputFile = compressFileWithProgress(outputFile, targetH, false);
                        }
                        if (!audioOnly && !isCancelled && outputFile != null && outputFile.exists()) {
                            outputFile = maybeEmbedSyncedSubtitleIntoOutput(outputFile, preExtractedEmbSub);
                        }
                    } finally {
                        if (preExtractedEmbSub != null && preExtractedEmbSub.exists()) {
                            //noinspection ResultOfMethodCallIgnored
                            preExtractedEmbSub.delete();
                        }
                    }
                    if (isCancelled) return false;

                    long size = outputFile.length();
                    String finalPath = outputFile.getAbsolutePath();
                    Uri uri = Uri.fromFile(outputFile);

                    DownloadStore.getInstance(DownloadService.this).updateProgress(
                            id,
                            DownloadStore.STATUS_SUCCESSFUL,
                            size,
                            size,
                            uri.toString(),
                            finalPath
                    );
                    DownloadStore.getInstance(DownloadService.this).setMeta(id, "error", null);

                    // Scan file so it appears immediately in the gallery and player
                    MediaScannerConnection.scanFile(DownloadService.this,
                            new String[]{finalPath}, null, null);

                    showCompletionNotification(id, title, outputFile);
                    Log.i(TAG, "Download completed successfully: " + finalPath + " (" + size + " bytes)");
                    return true;
                } else if (isRetry) {
                    fail(T.tr("تعذر العثور على الملف المحمل", "Couldn't find the downloaded file"));
                }
                return false;

            } catch (YoutubeDL.CanceledException e) {
                Log.d(TAG, "Download canceled or paused: " + id);
                return true;
            } catch (Exception e) {
                Log.e(TAG, "Download failed (retry=" + isRetry + "): " + e.getMessage(), e);
                if (isRetry) {
                    String msg = e.getMessage() != null ? e.getMessage() : T.tr("خطأ غير معروف", "Unknown error");
                    if (msg.contains("Sign in")) {
                        msg = T.tr("الفيديو يتطلب تسجيل الدخول أو تأكيد العمر", "The video requires signing in or age verification");
                    }
                    fail(msg);
                }
                return false;
            }
        }

        private boolean hasExplicitSyncedSubPending() {
            try {
                JSONObject meta = DownloadStore.getInstance(DownloadService.this).get(id);
                if (meta != null) {
                    String syncedSubPath = meta.optString("syncedSubPath", null);
                    if (syncedSubPath != null && !syncedSubPath.trim().isEmpty()) {
                        File f = new File(syncedSubPath.trim());
                        if (f.exists() && f.length() > 0L) {
                            return true;
                        }
                    }
                    String series = meta.optString("series", null);
                    String ep = meta.optString("ep", null);
                    SavedSubtitleStore.SavedEntry saved = SavedSubtitleStore.get(DownloadService.this)
                            .findForDownload(title, series, ep, url, 0L);
                    if (saved != null && saved.file.exists() && saved.file.length() > 0L) {
                        return true;
                    }
                }
            } catch (Throwable ignored) {
            }
            return false;
        }

        @Nullable
        private File maybePreExtractEmbeddedSubBeforeCompression(@NonNull File rawDownloadedVideo) {
            try {
                if (hasExplicitSyncedSubPending()) {
                    return null;
                }
                JSONObject meta = DownloadStore.getInstance(DownloadService.this).get(id);
                int embOrdinal = -1;
                if (meta != null) {
                    try {
                        embOrdinal = Integer.parseInt(meta.optString("embSubOrdinal", "-1"));
                    } catch (Throwable ignored) {
                    }
                }
                int targetOrdinal = embOrdinal >= 0 ? embOrdinal : -1;
                File cacheSubs = new File(getCacheDir(), "subs_dl_extract");
                if (!cacheSubs.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    cacheSubs.mkdirs();
                }
                File preSrt = new File(cacheSubs, "dl_pre_emb_" + id + ".srt");
                boolean ok = EmbeddedSubtitleExtractor.extractToSrtSync(
                        DownloadService.this,
                        rawDownloadedVideo,
                        targetOrdinal,
                        preSrt,
                        activeFfmpegProcess,
                        () -> isCancelled);
                return (ok && preSrt.exists() && preSrt.length() > 10L) ? preSrt : null;
            } catch (Throwable ignored) {
                return null;
            }
        }

        @NonNull
        private File maybeEmbedSyncedSubtitleIntoOutput(@NonNull File outputFile,
                                                        @Nullable File preExtractedSrt) {
            File tempExtractSrt = null;
            try {
                JSONObject meta = DownloadStore.getInstance(DownloadService.this).get(id);
                String series = meta != null ? meta.optString("series", null) : null;
                String ep = meta != null ? meta.optString("ep", null) : null;
                String syncedSubPath = meta != null ? meta.optString("syncedSubPath", null) : null;
                int embOrdinal = -1;
                double embScale = 1.0;
                long embOffsetMs = 0L;
                if (meta != null) {
                    try {
                        String ordStr = meta.optString("embSubOrdinal", "-1");
                        if (ordStr != null && !ordStr.isEmpty()) embOrdinal = Integer.parseInt(ordStr);
                    } catch (Throwable ignored) {
                    }
                    try {
                        String scStr = meta.optString("embSubScale", "1.0");
                        if (scStr != null && !scStr.isEmpty()) embScale = Double.parseDouble(scStr);
                    } catch (Throwable ignored) {
                    }
                    try {
                        String offStr = meta.optString("embSubOffsetMs", "0");
                        if (offStr != null && !offStr.isEmpty()) embOffsetMs = Long.parseLong(offStr);
                    } catch (Throwable ignored) {
                    }
                }

                String rawSubText = null;
                double muxScale = 1.0;
                long muxOffsetMs = 0L;
                File tempPendingSubToClean = null;

                if (syncedSubPath != null && !syncedSubPath.trim().isEmpty()) {
                    File subFile = new File(syncedSubPath.trim());
                    if (subFile.exists() && subFile.length() > 0L) {
                        rawSubText = SubtitleTextUtil.readFile(subFile);
                        muxScale = embScale;
                        muxOffsetMs = embOffsetMs;
                        if (subFile.getAbsolutePath().contains("pending_dl_subs")) {
                            tempPendingSubToClean = subFile;
                        }
                    }
                }

                if (rawSubText == null || rawSubText.trim().isEmpty()) {
                    SavedSubtitleStore.SavedEntry saved = SavedSubtitleStore.get(DownloadService.this)
                            .findForDownload(title, series, ep, url, 0L);
                    if (saved != null && saved.file.exists() && saved.file.length() > 0L) {
                        rawSubText = SubtitleTextUtil.readFile(saved.file);
                        SubtitleStore subStore = SubtitleStore.get(DownloadService.this);
                        muxOffsetMs = subStore.getOffsetMs(saved.file);
                        muxScale = subStore.getScaleFactor(saved.file);
                    }
                }

                if ((rawSubText == null || rawSubText.trim().isEmpty())
                        && preExtractedSrt != null
                        && preExtractedSrt.exists()
                        && preExtractedSrt.length() > 10L) {
                    boolean explicitTimingOrSelection = embOrdinal >= 0
                            || Math.abs(embScale - 1.0) >= 0.0003
                            || Math.abs(embOffsetMs) >= 80L;
                    boolean shouldMuxPreExtracted = explicitTimingOrSelection;
                    if (!shouldMuxPreExtracted) {
                        File probeChk = new File(preExtractedSrt.getParentFile(), "dl_chk_emb_" + id + ".srt");
                        try {
                            boolean stillHasTextSub = EmbeddedSubtitleExtractor.extractToSrtSync(
                                    DownloadService.this, outputFile, 0, probeChk,
                                    activeFfmpegProcess, () -> isCancelled);
                            shouldMuxPreExtracted = !stillHasTextSub && !isCancelled;
                        } finally {
                            if (probeChk.exists()) {
                                //noinspection ResultOfMethodCallIgnored
                                probeChk.delete();
                            }
                        }
                    }
                    if (shouldMuxPreExtracted) {
                        rawSubText = SubtitleTextUtil.readFile(preExtractedSrt);
                        muxScale = embScale;
                        muxOffsetMs = embOffsetMs;
                    }
                }

                if ((rawSubText == null || rawSubText.trim().isEmpty())
                        && embOrdinal >= 0
                        && (Math.abs(embScale - 1.0) >= 0.0003 || Math.abs(embOffsetMs) >= 80L)) {
                    File cacheSubs = new File(getCacheDir(), "subs_dl_extract");
                    if (!cacheSubs.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        cacheSubs.mkdirs();
                    }
                    tempExtractSrt = new File(cacheSubs, "dl_emb_" + id + ".srt");
                    boolean extracted = EmbeddedSubtitleExtractor.extractToSrtSync(
                            DownloadService.this,
                            outputFile,
                            embOrdinal,
                            tempExtractSrt,
                            activeFfmpegProcess,
                            () -> isCancelled);
                    if (extracted && tempExtractSrt.exists() && tempExtractSrt.length() > 0L) {
                        rawSubText = SubtitleTextUtil.readFile(tempExtractSrt);
                        muxScale = embScale;
                        muxOffsetMs = embOffsetMs;
                    }
                }

                if (rawSubText != null && !rawSubText.trim().isEmpty() && !isCancelled) {
                    updateNotificationMessage(title, T.tr("جاري دمج الترجمة المتزامنة مع الحلقة...", "Muxing the synced subtitle into the episode..."));
                    SubtitleSyncEngine.SyncMuxOutcome muxOut = SubtitleSyncEngine.muxSyncedSubtitleIntoFileSync(
                            DownloadService.this,
                            outputFile,
                            rawSubText,
                            muxScale,
                            muxOffsetMs,
                            null);
                    if (tempPendingSubToClean != null) {
                        //noinspection ResultOfMethodCallIgnored
                        tempPendingSubToClean.delete();
                    }
                    if (muxOut.mergedFile != null && muxOut.mergedFile.exists()) {
                        return muxOut.mergedFile;
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "Auto-mux subtitle into download skipped: " + t.getMessage());
            } finally {
                if (tempExtractSrt != null && tempExtractSrt.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    tempExtractSrt.delete();
                }
            }
            return outputFile;
        }

        private void fail(String errorMsg) {
            if (isCancelled) {
                DownloadStore.getInstance(DownloadService.this).delete(id);
                return;
            }
            DownloadStore.getInstance(DownloadService.this).updateProgress(
                    id,
                    DownloadStore.STATUS_FAILED,
                    0L,
                    0L,
                    "",
                    ""
            );
            DownloadStore.getInstance(DownloadService.this).setMeta(id, "error", errorMsg);
            updateNotificationMessage(title, errorMsg);
        }
    }

    static final String SAFE_YTDLP_SUB_LANGS = "ar,ara,ar-.*,en,eng,en-.*,-live_chat";

    static boolean isSocialPlatformUrl(@Nullable String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return false;
        String lower = rawUrl.trim().toLowerCase(Locale.US);
        return lower.contains("youtube.com/")
                || lower.contains("youtu.be/")
                || lower.contains("tiktok.com/")
                || lower.contains("instagram.com/")
                || lower.contains("twitter.com/")
                || lower.contains("x.com/")
                || lower.contains("facebook.com/")
                || lower.contains("fb.watch/")
                || lower.contains("snapchat.com/")
                || lower.contains("threads.net/");
    }

    @NonNull
    static List<String> buildSafeSubtitleYtdlpOptions(boolean audioOnly,
                                                      boolean hasExplicitSyncedSub,
                                                      boolean isRetry,
                                                      @Nullable String url) {
        if (audioOnly || hasExplicitSyncedSub) {
            return Collections.emptyList();
        }
        if (isRetry && isSocialPlatformUrl(url)) {
            return Collections.emptyList();
        }
        List<String> opts = new ArrayList<>(5);
        opts.add("--embed-subs");
        opts.add("--convert-subs");
        opts.add("srt");
        opts.add("--sub-langs");
        opts.add(SAFE_YTDLP_SUB_LANGS);
        return opts;
    }

    private static void applySubtitleOptionsToRequest(@NonNull YoutubeDLRequest req,
                                                      @NonNull List<String> opts) {
        int i = 0;
        while (i < opts.size()) {
            String flag = opts.get(i);
            if (i + 1 < opts.size() && !opts.get(i + 1).startsWith("--")) {
                req.addOption(flag, opts.get(i + 1));
                i += 2;
            } else {
                req.addOption(flag);
                i++;
            }
        }
    }

    @NonNull
    static Map<String, String> extractSanitizedHeadersFromIntent(@Nullable Intent intent) {
        if (intent == null) {
            return Collections.emptyMap();
        }
        java.util.LinkedHashMap<String, String> merged = new java.util.LinkedHashMap<>();
        try {
            android.os.Bundle bundle = intent.getBundleExtra(EXTRA_HTTP_HEADERS);
            if (bundle != null) {
                for (String key : bundle.keySet()) {
                    if (key != null) {
                        String val = bundle.getString(key);
                        if (val != null) {
                            merged.put(key, val);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            String json = intent.getStringExtra(EXTRA_HTTP_HEADERS_JSON);
            if (json != null && !json.trim().isEmpty()) {
                merged.putAll(DownloadHelper.parseHttpHeadersJson(json));
            }
        } catch (Throwable ignored) {
        }
        return DownloadHelper.sanitizeHttpHeaders(merged);
    }

    @NonNull
    static List<String> buildSafeHeaderYtdlpOptions(@Nullable Map<String, String> httpHeaders) {
        Map<String, String> clean = DownloadHelper.sanitizeHttpHeaders(httpHeaders);
        if (clean.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> opts = new ArrayList<>(clean.size() * 2);
        for (Map.Entry<String, String> entry : clean.entrySet()) {
            opts.add("--add-header");
            opts.add(entry.getKey() + ": " + entry.getValue());
        }
        return opts;
    }

    private static void applyHttpHeadersToRequest(@NonNull YoutubeDLRequest req,
                                                  @Nullable Map<String, String> httpHeaders) {
        List<String> headerOpts = buildSafeHeaderYtdlpOptions(httpHeaders);
        for (int i = 0; i + 1 < headerOpts.size(); i += 2) {
            req.addOption(headerOpts.get(i), headerOpts.get(i + 1));
        }
    }

    /**
     * يستخرج الحجم الكلي من سطر تقدّم yt-dlp، مثال:
     * {@code [download]  12.3% of  1.20GiB at 5.2MiB/s ETA 00:12} ⇒ بايتات 1.20GiB.
     * 0 عند عدم توفر الحجم (بعض السيرفرات لا ترسل Content-Length).
     */
    private static long parseTotalBytes(String line) {
        if (line == null || line.isEmpty()) return 0L;
        try {
            Matcher m = PROGRESS_SIZE_PATTERN.matcher(line);
            if (!m.find()) return 0L;
            String size = m.group(1).replace(" ", "").toUpperCase(Locale.US);
            int unitStart = 0;
            while (unitStart < size.length()
                    && (Character.isDigit(size.charAt(unitStart)) || size.charAt(unitStart) == '.')) {
                unitStart++;
            }
            if (unitStart == 0) return 0L;
            double value = Double.parseDouble(size.substring(0, unitStart));
            String unit = size.substring(unitStart).replace("IB", "B");
            long factor;
            switch (unit) {
                case "KB":
                    factor = 1024L;
                    break;
                case "MB":
                    factor = 1024L * 1024L;
                    break;
                case "GB":
                    factor = 1024L * 1024L * 1024L;
                    break;
                case "TB":
                    factor = 1024L * 1024L * 1024L * 1024L;
                    break;
                case "PB":
                    factor = 1024L * 1024L * 1024L * 1024L * 1024L;
                    break;
                default:
                    factor = 1L;
            }
            return (long) (value * factor);
        } catch (Exception e) {
            return 0L;
        }
    }

    private File findOutputFile(File dir, long id, String safeTitle) {
        return findOutputFileInDir(dir, id, safeTitle);
    }

    private static boolean isIgnoredDownloadSidecarOrPartial(@NonNull String lowerName) {
        return lowerName.endsWith(".part")
                || lowerName.endsWith(".ytdl")
                || lowerName.endsWith(".temp")
                || lowerName.endsWith(".srt")
                || lowerName.endsWith(".vtt")
                || lowerName.endsWith(".ass")
                || lowerName.endsWith(".ssa")
                || lowerName.endsWith(".sub")
                || lowerName.endsWith(".ttml")
                || lowerName.endsWith(".lrc")
                || lowerName.endsWith(".srv1")
                || lowerName.endsWith(".srv2")
                || lowerName.endsWith(".srv3")
                || lowerName.endsWith(".json")
                || lowerName.endsWith(".jpg")
                || lowerName.endsWith(".jpeg")
                || lowerName.endsWith(".png")
                || lowerName.endsWith(".webp");
    }

    private static boolean isKnownMediaFileName(@NonNull String lowerName) {
        return lowerName.endsWith(".mkv")
                || lowerName.endsWith(".mp4")
                || lowerName.endsWith(".m4v")
                || lowerName.endsWith(".webm")
                || lowerName.endsWith(".mov")
                || lowerName.endsWith(".ts")
                || lowerName.endsWith(".avi")
                || lowerName.endsWith(".m4a")
                || lowerName.endsWith(".mp3")
                || lowerName.endsWith(".opus")
                || lowerName.endsWith(".ogg")
                || lowerName.endsWith(".aac")
                || lowerName.endsWith(".flac");
    }

    @Nullable
    static File findOutputFileInDir(@Nullable File dir, long id, @Nullable String safeTitle) {
        if (dir == null) return null;
        File[] files = dir.listFiles();
        if (files == null) return null;

        File byId = findBestOutputCandidate(files, "[" + id + "]", false);
        if (byId != null) {
            return byId;
        }
        if (safeTitle != null && !safeTitle.isEmpty()) {
            return findBestOutputCandidate(files, safeTitle, true);
        }
        return null;
    }

    @Nullable
    private static File findBestOutputCandidate(@NonNull File[] files,
                                                @NonNull String token,
                                                boolean prefixMatch) {
        File fallbackMatch = null;
        for (File f : files) {
            if (f == null || !f.isFile()) continue;
            String name = f.getName();
            String lower = name.toLowerCase(Locale.US);
            if (isIgnoredDownloadSidecarOrPartial(lower)) continue;
            boolean matches = prefixMatch ? name.startsWith(token) : name.contains(token);
            if (matches) {
                if (isKnownMediaFileName(lower)) {
                    return f;
                }
                if (fallbackMatch == null) {
                    fallbackMatch = f;
                }
            }
        }
        return fallbackMatch;
    }

    private File getDownloadsDir() {
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "MyPlyr");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private static String sanitizeFilename(String name) {
        if (name == null) return "video";
        return name.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
    }

    private synchronized void acquireWakeLock() {
        if (wakeLock == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MyPlyr:DownloadWakeLock");
                wakeLock.acquire(45 * 60 * 1000L); // 45 min timeout
            }
        }
    }

    private synchronized void releaseWakeLock() {
        if (runningTasks.isEmpty() && wakeLock != null && wakeLock.isHeld()) {
            try {
                wakeLock.release();
            } catch (Exception ignored) {
            }
            wakeLock = null;
        }
    }

    private synchronized void forceReleaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            try {
                wakeLock.release();
            } catch (Exception ignored) {
            }
        }
        wakeLock = null;
    }

    private void checkStopService() {
        synchronized (serviceStateLock) {
            if (runningTasks.isEmpty()) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
                isForegroundStarted = false;
                stopSelf();
            }
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.download_channel_name),
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription(getString(R.string.download_channel_desc));
            channel.enableVibration(false);
            channel.setSound(null, null);

            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.createNotificationChannel(channel);
            }
        }
    }

    private void ensureForeground(String title, String content) {
        Intent intent = new Intent(this, DownloadsActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Notification notif = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(content)
                .setSmallIcon(R.drawable.ic_download)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();

        if (!isForegroundStarted) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIF_ID_FOREGROUND, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
                } else {
                    startForeground(NOTIF_ID_FOREGROUND, notif);
                }
                isForegroundStarted = true;
            } catch (Exception e) {
                Log.e(TAG, "Failed to start foreground notification", e);
            }
        } else {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(NOTIF_ID_FOREGROUND, notif);
            }
        }
    }

    private void updateNotificationProgress(String title, int progress) {
        Intent intent = new Intent(this, DownloadsActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(progress > 0 ? getString(R.string.download_status_downloading, progress) : T.tr("جاري التحميل...", "Downloading..."))
                .setSmallIcon(R.drawable.ic_download)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, progress, progress <= 0);

        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_ID_FOREGROUND, builder.build());
        }
    }

    private void updateNotificationCompressionProgress(String title, int targetH, int progress) {
        Intent intent = new Intent(this, DownloadsActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(T.tr("جاري الضغط إلى ", "Compressing to ") + targetH + "p... " + Math.max(0, progress) + "%")
                .setSmallIcon(R.drawable.ic_download)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, Math.max(0, Math.min(100, progress)), progress <= 0);

        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_ID_FOREGROUND, builder.build());
        }
    }

    private void updateNotificationMessage(String title, String message) {
        Intent intent = new Intent(this, DownloadsActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(message)
                .setSmallIcon(R.drawable.ic_download)
                .setContentIntent(pi)
                .setOngoing(false)
                .setAutoCancel(true);

        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify((int) System.currentTimeMillis(), builder.build());
        }
    }

    private void showCompletionNotification(long id, String title, File file) {
        Intent playIntent = new Intent(this, PlayerActivity.class);
        playIntent.putExtra("url", Uri.fromFile(file).toString());
        playIntent.putExtra("name", title);

        // تسجيل المشاهدة المتزامنة إذا كان العنصر حلقة مسلسل معروفة
        try {
            String sSeries = DownloadStore.getInstance(this).getMeta(id, "series");
            String sEp = DownloadStore.getInstance(this).getMeta(id, "ep");
            if ((sSeries == null || sSeries.isEmpty() || sEp == null || sEp.isEmpty()) && title != null) {
                if (title.contains(" - ")) {
                    String[] parts = title.split(" - ", 2);
                    sSeries = parts[0].trim();
                    sEp = parts[1].trim().replace("الحلقة", "").replace("حلقة", "").replace("Episode", "").replace("Ep", "").trim();
                } else {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.*?)_S\\d+E(\\d+)").matcher(title);
                    if (m.find()) {
                        sSeries = m.group(1).replace("_", " ").trim();
                        sEp = m.group(2);
                    }
                }
            }
            if (sSeries != null && !sSeries.isEmpty() && sEp != null && !sEp.isEmpty()) {
                // v7.18.0: كان pushWatched هنا يعلّم الحلقة «شوهدت» فور انتهاء تحميلها في الخلفية
                // قبل أن تُفتح أصلاً. أُزيل — المشاهدة تُسجَّل من المشغل فقط عند التشغيل الفعلي.
                playIntent.putExtra("series", sSeries);
                playIntent.putExtra("ep_num", sEp);
                playIntent.putExtra("key", sSeries + "|" + sEp);
            }
        } catch (Exception ignored) {
        }

        PendingIntent pi = PendingIntent.getActivity(
                this, (int) id, playIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Notification notif = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(getString(R.string.download_completed))
                .setSmallIcon(R.drawable.ic_download)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();

        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify((int) (id & 0x7FFFFFFF), notif);
        }
    }
}
