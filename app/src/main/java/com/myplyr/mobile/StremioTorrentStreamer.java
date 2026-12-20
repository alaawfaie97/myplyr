package com.myplyr.mobile;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import org.libtorrent4j.AlertListener;
import org.libtorrent4j.FileStorage;
import org.libtorrent4j.LibTorrent;
import org.libtorrent4j.Priority;
import org.libtorrent4j.SessionHandle;
import org.libtorrent4j.SessionManager;
import org.libtorrent4j.SessionParams;
import org.libtorrent4j.SettingsPack;
import org.libtorrent4j.TorrentFlags;
import org.libtorrent4j.TorrentHandle;
import org.libtorrent4j.TorrentInfo;
import org.libtorrent4j.TorrentStatus;
import org.libtorrent4j.alerts.AddTorrentAlert;
import org.libtorrent4j.alerts.Alert;
import org.libtorrent4j.alerts.AlertType;
import org.libtorrent4j.alerts.FileErrorAlert;
import org.libtorrent4j.alerts.MetadataReceivedAlert;
import org.libtorrent4j.alerts.TorrentErrorAlert;
import org.libtorrent4j.swig.settings_pack;
import org.libtorrent4j.swig.torrent_flags_t;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import com.myplyr.mobile.i18n.T;

/**
 * Embedded Stremio Torrent streaming engine for MyPlyr (v7.20.0).
 *
 * <p>Supports two modes:
 * <ol>
 *     <li><b>External Stremio Streaming Server</b>: when a non-empty {@code streamingServerUrl}
 *         is provided, resolves and verifies {@code http://host:11470/{infoHash}/{fileIdx}}
 *         immediately without starting a P2P session.</li>
 *     <li><b>Embedded P2P Engine (libtorrent4j)</b>: downloads torrent metadata, selects the
 *         target video file (honoring {@code fileIdx} or auto-picking the largest non-sample
 *         video), prioritizes initial header + tail (MP4 moov / MKV cues) + sequential lookahead
 *         pieces, and serves the file over a loopback-only HTTP/1.1 server ({@code 127.0.0.1})
 *         with full {@code GET}, {@code HEAD}, and {@code Range: bytes=start-end} (206 Partial
 *         Content) support and dynamic seek reprioritization for ExoPlayer.</li>
 * </ol>
 */
public final class StremioTorrentStreamer {

    private static final String TAG = "StremioTorrent";
    static final String CACHE_DIR_NAME = "stremio_torrents";

    /** Target sequential lookahead window ahead of current read offset (16 MB). */
    public static final long DEFAULT_LOOKAHEAD_BYTES = 16L * 1024L * 1024L;
    /** Target initial buffer bytes before firing onStreamReady (3 MB). */
    private static final long INITIAL_BUFFER_TARGET_BYTES = 3L * 1024L * 1024L;
    /** Maximum bytes for a companion subtitle file inside a torrent (5 MB). */
    private static final long MAX_SIDECAR_SUBTITLE_BYTES = 5L * 1024L * 1024L;
    /** Metadata discovery timeout (60s). */
    private static final long METADATA_TIMEOUT_MS = 60_000L;
    /** Grace period after lead pieces are ready before allowing playback without tail pieces. */
    private static final long TAIL_GRACE_MS = 8_000L;
    /** Maximum time an HTTP reader waits for a single missing piece before aborting. */
    private static final long PIECE_WAIT_TIMEOUT_MS = 90_000L;
    /** HTTP read buffer size (64 KB). */
    private static final int STREAM_CHUNK_BYTES = 64 * 1024;
    /** Max concurrent HTTP streaming sockets (ExoPlayer typically opens 1-3). */
    private static final int MAX_HTTP_WORKERS = 6;

    private static final Set<String> VIDEO_EXTENSIONS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            ".mkv", ".mp4", ".avi", ".webm", ".mov", ".m4v", ".ts", ".m2ts",
            ".wmv", ".flv", ".mpg", ".mpeg", ".3gp", ".ogv"
    )));

    private static final Set<String> SUBTITLE_EXTENSIONS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            ".srt", ".vtt", ".ass", ".ssa"
    )));

    private static final Set<String> NON_MEDIA_EXTENSIONS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            ".nfo", ".txt", ".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp",
            ".srt", ".sub", ".idx", ".vtt", ".ass", ".ssa", ".url", ".html",
            ".htm", ".sfv", ".md5", ".sha1", ".exe", ".bat", ".sh", ".torrent",
            ".zip", ".rar", ".7z", ".pdf", ".xml", ".json"
    )));

    private static final List<String> DEFAULT_PUBLIC_TRACKERS = Collections.unmodifiableList(Arrays.asList(
            "udp://tracker.opentrackr.org:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.openbittorrent.com:6969/announce",
            "udp://open.demonii.com:1337/announce",
            "udp://exodus.desync.com:6969/announce",
            "udp://tracker.torrent.eu.org:451/announce",
            "udp://explodie.org:6969/announce",
            "https://tracker.tamersunion.org:443/announce"
    ));

    private static volatile StremioTorrentStreamer instance;
    private static volatile Boolean cachedEngineAvailable;

    /** Default max torrent cache budget (2048 MB = 2 GB), clamped 256..16384 MB. */
    public static final int DEFAULT_MAX_CACHE_MB = 2048;
    public static final int MIN_MAX_CACHE_MB = 256;
    public static final int MAX_MAX_CACHE_MB = 16384;
    private static volatile long maxCacheBytes = DEFAULT_MAX_CACHE_MB * 1024L * 1024L;
    private static volatile boolean maxCacheExplicitlySet = false;

    // -------------------------------------------------------------------------
    // Public Callback & Snapshot Types
    // -------------------------------------------------------------------------

    /**
     * Live playback preparation and buffering callbacks.
     * All methods are dispatched on the Android main thread when available.
     */
    public interface Listener {
        /** Called while discovering peers and downloading torrent metadata (.torrent info). */
        void onMetadataProgress(@NonNull String statusText, int peers);

        /** Called while buffering initial pieces or re-buffering after a seek. */
        void onBuffering(int percent, int peers, long downloadRateBps, @NonNull String statusText);

        /** Called once the local HTTP URL (or external server URL) is ready for ExoPlayer. */
        void onStreamReady(@NonNull String localHttpUrl,
                           @NonNull String fileName,
                           long fileSize,
                           @Nullable String subtitleSidecarPath);

        /** Called on unrecoverable stream error or timeout. */
        void onError(@NonNull String message);
    }

    /** Immutable snapshot of the current torrent/streaming session. */
    public static final class StreamStats {
        public final boolean active;
        public final boolean ready;
        public final boolean usingExternalServer;
        @NonNull public final String infoHash;
        @NonNull public final String fileName;
        public final long fileSize;
        public final int bufferPercent;
        public final int totalProgressPercent;
        public final int peers;
        public final int seeds;
        public final long downloadRateBps;
        public final long uploadRateBps;
        public final long downloadedBytes;
        @NonNull public final String statusText;
        @Nullable public final String localHttpUrl;

        public StreamStats(boolean active,
                           boolean ready,
                           boolean usingExternalServer,
                           @NonNull String infoHash,
                           @NonNull String fileName,
                           long fileSize,
                           int bufferPercent,
                           int totalProgressPercent,
                           int peers,
                           int seeds,
                           long downloadRateBps,
                           long uploadRateBps,
                           long downloadedBytes,
                           @NonNull String statusText,
                           @Nullable String localHttpUrl) {
            this.active = active;
            this.ready = ready;
            this.usingExternalServer = usingExternalServer;
            this.infoHash = infoHash;
            this.fileName = fileName;
            this.fileSize = fileSize;
            this.bufferPercent = bufferPercent;
            this.totalProgressPercent = totalProgressPercent;
            this.peers = peers;
            this.seeds = seeds;
            this.downloadRateBps = downloadRateBps;
            this.uploadRateBps = uploadRateBps;
            this.downloadedBytes = downloadedBytes;
            this.statusText = statusText;
            this.localHttpUrl = localHttpUrl;
        }

        @NonNull
        public static StreamStats inactive() {
            return new StreamStats(false, false, false, "", "", 0L,
                    0, 0, 0, 0, 0L, 0L, 0L, "", null);
        }

        @NonNull
        public String formattedDownloadSpeed() {
            return formatSpeed(downloadRateBps);
        }

        @NonNull
        public String formattedFileSize() {
            return formatFileSize(fileSize);
        }
    }

    /** Parsed HTTP RFC 7233 single byte range. */
    public static final class ByteRange {
        public final long start;
        public final long end;
        public final long totalLength;
        public final boolean isPartial;
        public final boolean isValid;

        public ByteRange(long start, long end, long totalLength, boolean isPartial, boolean isValid) {
            this.start = start;
            this.end = end;
            this.totalLength = totalLength;
            this.isPartial = isPartial;
            this.isValid = isValid;
        }

        public int statusCode() {
            if (!isValid) return 416;
            return isPartial ? 206 : 200;
        }

        public long contentLength() {
            if (!isValid || end < start) return 0L;
            return (end - start) + 1L;
        }
    }

    /** Pure metadata descriptor for a single file inside a torrent (used for selection & tests). */
    public static final class TorrentFileEntry {
        public final int index;
        @NonNull public final String path;
        public final long size;
        public final boolean isPadFile;

        public TorrentFileEntry(int index, @NonNull String path, long size, boolean isPadFile) {
            this.index = index;
            this.path = path;
            this.size = size;
            this.isPadFile = isPadFile;
        }
    }

    /** Computed piece prioritization plan around a byte seek position. */
    public static final class PieceWindow {
        public final int fileStartPiece;
        public final int fileEndPiece;
        public final int currentPiece;
        public final int windowEndPiece;
        public final int tailStartPiece;
        @NonNull public final List<Integer> urgentPieces;
        @NonNull public final List<Integer> lookaheadPieces;

        public PieceWindow(int fileStartPiece,
                           int fileEndPiece,
                           int currentPiece,
                           int windowEndPiece,
                           int tailStartPiece,
                           @NonNull List<Integer> urgentPieces,
                           @NonNull List<Integer> lookaheadPieces) {
            this.fileStartPiece = fileStartPiece;
            this.fileEndPiece = fileEndPiece;
            this.currentPiece = currentPiece;
            this.windowEndPiece = windowEndPiece;
            this.tailStartPiece = tailStartPiece;
            this.urgentPieces = Collections.unmodifiableList(urgentPieces);
            this.lookaheadPieces = Collections.unmodifiableList(lookaheadPieces);
        }
    }

    /** Data source abstraction used by the embedded loopback HTTP/1.1 streaming server. */
    interface StreamDataProvider {
        long getFileSize();
        @NonNull String getFileName();
        boolean isActive();
        void onSeek(long byteOffset);
        boolean waitForBytes(long byteOffset, int length, long timeoutMs);
        @Nullable File getBackingFile();
    }

    /** Snapshot of detached engine resources torn down outside {@code engineLock}. */
    private static final class DetachedEngine {
        @Nullable final SessionManager sessionManager;
        @Nullable final AlertListener alertListener;
        @Nullable final TorrentHandle activeHandle;
        @Nullable final File saveDir;
        @Nullable final LocalHttpServer httpServer;
        @Nullable final ScheduledExecutorService monitorExecutor;

        DetachedEngine(@Nullable SessionManager sessionManager,
                       @Nullable AlertListener alertListener,
                       @Nullable TorrentHandle activeHandle,
                       @Nullable File saveDir,
                       @Nullable LocalHttpServer httpServer,
                       @Nullable ScheduledExecutorService monitorExecutor) {
            this.sessionManager = sessionManager;
            this.alertListener = alertListener;
            this.activeHandle = activeHandle;
            this.saveDir = saveDir;
            this.httpServer = httpServer;
            this.monitorExecutor = monitorExecutor;
        }
    }

    // -------------------------------------------------------------------------
    // Instance State
    // -------------------------------------------------------------------------

    /**
     * Lock ordering: {@code teardownLock -> engineLock}.
     * {@code teardownLock} serializes blocking SessionManager start/stop & cache cleanup and is
     * NEVER acquired by libtorrent's alertsLoop thread, preventing AB-BA deadlocks with
     * {@code SessionManager.stop()}. {@code engineLock} is strictly short-held for state swaps.
     */
    private final Object teardownLock = new Object();
    private final Object engineLock = new Object();
    /** Serializes monitor-thread native handle calls against SessionManager.stop() (never acquired on alertsLoop). */
    private final Object nativeCallLock = new Object();
    private final Object pieceWaitLock = new Object();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private final AtomicLong sessionSeq = new AtomicLong(0L);
    private final AtomicInteger blockedReaderCount = new AtomicInteger(0);
    private final OkHttpClient probeClient;

    private volatile Listener activeListener;
    private volatile StreamStats currentStats = StreamStats.inactive();
    private volatile boolean activeFlag;

    // Guarded by engineLock
    private long engineSessionId = 0L;
    @Nullable private SessionManager sessionManager;
    @Nullable private AlertListener alertListener;
    @Nullable private TorrentHandle activeHandle;
    @Nullable private File activeSaveDir;
    @Nullable private LocalHttpServer httpServer;
    @Nullable private ScheduledExecutorService monitorExecutor;

    // Active torrent file metadata (volatile / synchronized on engineLock)
    private final AtomicBoolean metadataHandled = new AtomicBoolean(false);
    private final AtomicBoolean readyEmitted = new AtomicBoolean(false);
    private volatile long sessionStartMs;
    private volatile long leadReadySinceMs;
    private volatile String activeInfoHash = "";
    private volatile int requestedFileIdx = -1;
    private volatile int selectedFileIdx = -1;
    private volatile int sidecarSubtitleFileIdx = -1;
    @Nullable private volatile File selectedVideoFile;
    @Nullable private volatile File sidecarSubtitleFile;
    private volatile String selectedFileName = "";
    private volatile long selectedFileSize = 0L;
    private volatile long selectedFileOffset = 0L;
    private volatile int pieceLength = 0;
    private volatile int totalPieces = 0;
    private volatile int fileStartPiece = 0;
    private volatile int fileEndPiece = 0;
    private volatile int initialLeadEndPiece = 0;
    private volatile int tailStartPiece = 0;
    private volatile int lastPrioritizedPiece = -1;

    private StremioTorrentStreamer() {
        this.probeClient = new OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .followRedirects(true)
                .build();
    }

    @NonNull
    public static StremioTorrentStreamer getInstance() {
        if (instance == null) {
            synchronized (StremioTorrentStreamer.class) {
                if (instance == null) {
                    instance = new StremioTorrentStreamer();
                }
            }
        }
        return instance;
    }

    // -------------------------------------------------------------------------
    // Public Lifecycle API
    // -------------------------------------------------------------------------

    /**
     * Starts streaming a Stremio torrent via an optional external Stremio Streaming Server
     * or via the embedded libtorrent4j P2P engine + local loopback HTTP/1.1 server.
     *
     * <p>Any previously active stream is stopped cleanly before starting the new one.
     * Never holds an Activity context reference (uses application context cache dir only).
     */
    public void startStream(@NonNull Context context,
                            @NonNull String infoHash,
                            int fileIdx,
                            @Nullable List<String> sources,
                            @Nullable String streamingServerUrl,
                            @NonNull Listener listener) {
        final String normalizedHash = normalizeInfoHash(infoHash);
        if (!isValidInfoHash(normalizedHash)) {
            postToMain(() -> listener.onError(T.tr("معرّف التورنت (infoHash) غير صالح", "Invalid torrent infoHash")));
            return;
        }

        final Context appContext = context.getApplicationContext();
        if (!maxCacheExplicitlySet) {
            try {
                int storedMb = StremioStore.get(appContext).getTorrentCacheMaxMb();
                maxCacheBytes = clampCacheMb(storedMb) * 1024L * 1024L;
            } catch (Throwable ignored) {
            }
        }
        final File cacheRoot = new File(appContext.getCacheDir(), CACHE_DIR_NAME);
        final List<String> safeSources = sources != null
                ? new ArrayList<>(sources)
                : Collections.emptyList();
        final String trimmedServerUrl = streamingServerUrl != null ? streamingServerUrl.trim() : "";

        final long mySessionId = sessionSeq.incrementAndGet();
        activeListener = listener;
        activeFlag = true;
        activeInfoHash = normalizedHash;
        requestedFileIdx = fileIdx;
        metadataHandled.set(false);
        readyEmitted.set(false);
        sessionStartMs = System.currentTimeMillis();
        leadReadySinceMs = 0L;
        lastPrioritizedPiece = -1;
        blockedReaderCount.set(0);

        wakePieceWaiters();

        // External Stremio Streaming Server mode (no P2P needed)
        if (!trimmedServerUrl.isEmpty()) {
            updateStats(new StreamStats(
                    true, false, true, normalizedHash, "", 0L,
                    0, 0, 0, 0, 0L, 0L, 0L,
                    T.tr("جاري الاتصال بخادم Stremio...", "Connecting to Stremio server..."), null
            ));
            dispatchMetadataProgress(mySessionId, T.tr("جاري الاتصال بخادم Stremio...", "Connecting to Stremio server..."), 0);

            Thread serverThread = new Thread(() -> {
                detachAndTeardown(mySessionId - 1L);
                synchronized (engineLock) {
                    if (sessionSeq.get() != mySessionId) return;
                    engineSessionId = mySessionId;
                }
                startExternalServerStream(mySessionId, trimmedServerUrl, normalizedHash, fileIdx);
            }, "StremioTorrent-External");
            serverThread.setDaemon(true);
            serverThread.start();
            return;
        }

        // Embedded P2P mode
        updateStats(new StreamStats(
                true, false, false, normalizedHash, "", 0L,
                0, 0, 0, 0, 0L, 0L, 0L,
                T.tr("جاري تهيئة محرك التورنت...", "Initializing the torrent engine..."), null
        ));
        dispatchMetadataProgress(mySessionId, T.tr("جاري تهيئة محرك التورنت...", "Initializing the torrent engine..."), 0);

        Thread p2pThread = new Thread(
                () -> startP2pSession(mySessionId, cacheRoot, normalizedHash, fileIdx, safeSources),
                "StremioTorrent-Start"
        );
        p2pThread.setDaemon(true);
        p2pThread.start();
    }

    /**
     * Immediately invalidates the active stream, closes sockets/executors, wakes blocked readers,
     * and asynchronously tears down libtorrent4j + deletes temporary torrent cache files.
     * Safe to call from the UI thread (e.g. {@code Activity.onDestroy()}).
     */
    public void stop() {
        final long stopGeneration = sessionSeq.incrementAndGet();
        activeListener = null;
        activeFlag = false;
        blockedReaderCount.set(0);
        currentStats = StreamStats.inactive();
        wakePieceWaiters();

        // Fast non-blocking shutdown of HTTP server & monitor executor so sockets close immediately
        final LocalHttpServer serverToClose;
        final ScheduledExecutorService monitorToClose;
        synchronized (engineLock) {
            serverToClose = httpServer;
            httpServer = null;
            monitorToClose = monitorExecutor;
            monitorExecutor = null;
        }
        closeQuietly(serverToClose);
        if (monitorToClose != null) {
            monitorToClose.shutdownNow();
        }

        Thread cleanupThread = new Thread(
                () -> detachAndTeardown(stopGeneration),
                "StremioTorrent-Stop"
        );
        cleanupThread.setDaemon(true);
        cleanupThread.start();
    }

    public boolean isActive() {
        return activeFlag;
    }

    @NonNull
    public StreamStats getCurrentStats() {
        return currentStats;
    }

    // -------------------------------------------------------------------------
    // External Stremio Streaming Server Mode
    // -------------------------------------------------------------------------

    private void startExternalServerStream(long mySessionId,
                                           @NonNull String serverBaseUrl,
                                           @NonNull String normalizedHash,
                                           int fileIdx) {
        final String streamUrl = buildStreamingServerUrl(serverBaseUrl, normalizedHash, fileIdx);
        if (streamUrl == null) {
            failSession(mySessionId, T.tr("رابط خادم Stremio غير صالح", "Invalid Stremio server link"));
            return;
        }

        Response headResp = null;
        try {
            Request headReq = new Request.Builder()
                    .url(streamUrl)
                    .head()
                    .build();
            headResp = probeClient.newCall(headReq).execute();
            int code = headResp.code();

            long fileSize = parseContentLengthHeader(headResp.header("Content-Length"));
            String fileName = parseFilenameFromHeaders(headResp.header("Content-Disposition"), normalizedHash);

            // Some streaming server versions reject HEAD with 405/501; probe with 1-byte Range GET
            if (code == 405 || code == 501) {
                closeQuietly(headResp);
                headResp = null;
                Request rangeReq = new Request.Builder()
                        .url(streamUrl)
                        .header("Range", "bytes=0-0")
                        .get()
                        .build();
                headResp = probeClient.newCall(rangeReq).execute();
                code = headResp.code();
                if (fileSize <= 0L) {
                    fileSize = parseTotalLengthFromContentRange(headResp.header("Content-Range"));
                }
                if (fileSize <= 0L) {
                    fileSize = parseContentLengthHeader(headResp.header("Content-Length"));
                }
                fileName = parseFilenameFromHeaders(headResp.header("Content-Disposition"), normalizedHash);
            }

            if (sessionSeq.get() != mySessionId) {
                return;
            }

            if (code >= 200 && code < 300) {
                updateStats(new StreamStats(
                        true, true, true, normalizedHash, fileName, Math.max(0L, fileSize),
                        100, 100, 0, 0, 0L, 0L, 0L,
                        T.tr("متصل بخادم Stremio", "Connected to Stremio server"), streamUrl
                ));
                dispatchStreamReady(mySessionId, streamUrl, fileName, Math.max(0L, fileSize), null);
            } else {
                failSession(mySessionId, T.tr("تعذر تشغيل البث من خادم Stremio (HTTP ", "Could not start streaming from Stremio server (HTTP ") + code + ")");
            }
        } catch (IOException e) {
            if (sessionSeq.get() == mySessionId) {
                failSession(mySessionId, T.tr("تعذر الاتصال بخادم Stremio: ", "Could not connect to Stremio server: ") + safeErrorDetail(e));
            }
        } finally {
            closeQuietly(headResp);
        }
    }

    // -------------------------------------------------------------------------
    // Embedded libtorrent4j P2P Mode
    // -------------------------------------------------------------------------

    private void startP2pSession(long mySessionId,
                                 @NonNull File cacheRoot,
                                 @NonNull String normalizedHash,
                                 int fileIdx,
                                 @NonNull List<String> sources) {
        synchronized (teardownLock) {
            DetachedEngine prev;
            synchronized (engineLock) {
                prev = detachEngineLocked(mySessionId - 1L);
            }
            teardownDetachedLocked(prev);

            if (sessionSeq.get() != mySessionId) return;

            if (!isP2pEngineAvailable()) {
                failSession(mySessionId,
                        T.tr("محرك التورنت المدمج غير مدعوم على معمارية هذا الجهاز — يمكنك استخدام Debrid أو خادم Stremio خارجي", "The built-in torrent engine is not supported on this device architecture — you can use Debrid or an external Stremio server"));
                return;
            }

            SessionManager sm = null;
            AlertListener listener = null;
            File saveDir = null;
            ScheduledExecutorService monitor = null;
            try {
                // Unique per-session subdirectory prevents async teardown of an earlier session
                // for the same infoHash from racing with and deleting the new session's files.
                String sessionDirName = normalizedHash + "_" + mySessionId;
                pruneCacheDirToBudget(cacheRoot, maxCacheBytes, sessionDirName);
                saveDir = new File(cacheRoot, sessionDirName);
                if (!saveDir.exists() && !saveDir.mkdirs()) {
                    failSession(mySessionId, T.tr("تعذر إنشاء مجلد التخزين المؤقت للتورنت", "Could not create the torrent cache folder"));
                    return;
                }

                SettingsPack sp = SettingsPack.defaultSettings();
                sp.setEnableDht(true);
                sp.setEnableLsd(true);
                sp.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), true);
                sp.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), true);
                sp.setBoolean(settings_pack.bool_types.announce_to_all_trackers.swigValue(), true);
                sp.setBoolean(settings_pack.bool_types.announce_to_all_tiers.swigValue(), true);
                sp.connectionsLimit(120);
                sp.activeDownloads(4);
                sp.activeSeeds(2);
                sp.maxQueuedDiskBytes(16 * 1024 * 1024);
                sp.listenInterfaces("0.0.0.0:0,[::]:0");
                sp.stopTrackerTimeout(2);

                SessionParams params = new SessionParams(sp);
                // Critical on Android: avoid mmap disk I/O crashes / virtual address exhaustion
                params.setPosixDiskIO();

                sm = new SessionManager();
                listener = createAlertListener(mySessionId);
                sm.addListener(listener);
                sm.start(params);

                monitor = Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread t = new Thread(r, "StremioTorrent-Monitor");
                    t.setDaemon(true);
                    return t;
                });

                boolean attached;
                synchronized (engineLock) {
                    if (sessionSeq.get() != mySessionId) {
                        attached = false;
                    } else {
                        engineSessionId = mySessionId;
                        sessionManager = sm;
                        alertListener = listener;
                        activeSaveDir = saveDir;
                        monitorExecutor = monitor;
                        selectedFileIdx = -1;
                        sidecarSubtitleFileIdx = -1;
                        selectedVideoFile = null;
                        sidecarSubtitleFile = null;
                        selectedFileName = "";
                        selectedFileSize = 0L;
                        selectedFileOffset = 0L;
                        pieceLength = 0;
                        totalPieces = 0;
                        fileStartPiece = 0;
                        fileEndPiece = 0;
                        initialLeadEndPiece = 0;
                        tailStartPiece = 0;
                        lastPrioritizedPiece = -1;
                        attached = true;
                    }
                }
                if (!attached) {
                    teardownDetachedLocked(new DetachedEngine(sm, listener, null, saveDir, null, monitor));
                    return;
                }

                String magnetUri = buildMagnetUri(normalizedHash, null, sources);
                // Start with DEFAULT_DONT_DOWNLOAD so unwanted files in multi-file torrents are never fetched
                torrent_flags_t flags = TorrentFlags.DEFAULT_DONT_DOWNLOAD.or_(TorrentFlags.SEQUENTIAL_DOWNLOAD);
                sm.download(magnetUri, saveDir, flags);

                monitor.scheduleWithFixedDelay(
                        () -> pollSessionState(mySessionId),
                        500L, 500L, TimeUnit.MILLISECONDS
                );

                dispatchMetadataProgress(mySessionId, T.tr("جاري البحث عن النظراء وبيانات التورنت...", "Looking for peers and torrent metadata..."), 0);
            } catch (Throwable t) {
                Log.e(TAG, "Failed to start P2P session", t);
                DetachedEngine detached;
                synchronized (engineLock) {
                    detached = detachEngineLocked(mySessionId);
                }
                if (detached != null) {
                    teardownDetachedLocked(detached);
                } else {
                    teardownDetachedLocked(new DetachedEngine(sm, listener, null, saveDir, null, monitor));
                }
                failSession(mySessionId, T.tr("تعذر تشغيل محرك التورنت: ", "Could not start the torrent engine: ") + safeErrorDetail(t));
            }
        }
    }

    @NonNull
    private AlertListener createAlertListener(long mySessionId) {
        final int[] alertTypes = new int[]{
                AlertType.ADD_TORRENT.swig(),
                AlertType.METADATA_RECEIVED.swig(),
                AlertType.METADATA_FAILED.swig(),
                AlertType.PIECE_FINISHED.swig(),
                AlertType.TORRENT_ERROR.swig(),
                AlertType.FILE_ERROR.swig(),
                AlertType.TORRENT_FINISHED.swig()
        };
        return new AlertListener() {
            @Override
            public int[] types() {
                return alertTypes;
            }

            @Override
            public void alert(Alert<?> alert) {
                if (sessionSeq.get() != mySessionId || alert == null) return;
                AlertType type = alert.type();
                if (type == AlertType.ADD_TORRENT) {
                    AddTorrentAlert a = (AddTorrentAlert) alert;
                    if (a.error() != null && a.error().isError()) {
                        failSession(mySessionId, T.tr("فشل إضافة التورنت: ", "Failed to add the torrent: ") + a.error().getMessage());
                        return;
                    }
                    TorrentHandle h = a.handle();
                    if (h != null && h.isValid()) {
                        synchronized (engineLock) {
                            if (engineSessionId != mySessionId) return;
                            activeHandle = h;
                        }
                        try {
                            h.forceReannounce();
                            h.forceDHTAnnounce();
                            if (h.torrentFile() != null) {
                                handleMetadataAvailable(mySessionId, h);
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                } else if (type == AlertType.METADATA_RECEIVED) {
                    TorrentHandle h = ((MetadataReceivedAlert) alert).handle();
                    if (h != null && h.isValid()) {
                        synchronized (engineLock) {
                            if (engineSessionId != mySessionId) return;
                            activeHandle = h;
                        }
                        handleMetadataAvailable(mySessionId, h);
                    }
                } else if (type == AlertType.PIECE_FINISHED) {
                    wakePieceWaiters();
                    if (metadataHandled.get() && !readyEmitted.get()) {
                        checkInitialBufferReady(mySessionId);
                    }
                } else if (type == AlertType.TORRENT_FINISHED) {
                    wakePieceWaiters();
                    if (metadataHandled.get() && !readyEmitted.get()) {
                        checkInitialBufferReady(mySessionId);
                    }
                } else if (type == AlertType.TORRENT_ERROR) {
                    TorrentErrorAlert err = (TorrentErrorAlert) alert;
                    if (err.error() != null && err.error().isError()) {
                        failSession(mySessionId, T.tr("خطأ في التورنت: ", "Torrent error: ") + err.error().getMessage());
                    }
                } else if (type == AlertType.FILE_ERROR) {
                    FileErrorAlert err = (FileErrorAlert) alert;
                    if (err.error() != null && err.error().isError()) {
                        failSession(mySessionId, T.tr("خطأ في تخزين ملف التورنت: ", "Error caching the torrent file: ") + err.error().getMessage());
                    }
                }
                // Note: METADATA_FAILED can fire for individual peers; let metadata timeout decide failure.
            }
        };
    }

    private void handleMetadataAvailable(long mySessionId, @NonNull TorrentHandle handle) {
        if (sessionSeq.get() != mySessionId) return;
        if (!metadataHandled.compareAndSet(false, true)) return;

        try {
            TorrentInfo ti = handle.torrentFile();
            if (ti == null || !ti.isValid()) {
                metadataHandled.set(false);
                return;
            }
            FileStorage fs = ti.files();
            int numFiles = fs.numFiles();
            List<TorrentFileEntry> entries = new ArrayList<>(numFiles);
            for (int i = 0; i < numFiles; i++) {
                entries.add(new TorrentFileEntry(i, fs.filePath(i), fs.fileSize(i), fs.padFileAt(i)));
            }

            int videoIdx = selectVideoFileIndex(entries, requestedFileIdx);
            if (videoIdx < 0) {
                failSession(mySessionId, T.tr("لم يتم العثور على ملف فيديو صالح داخل التورنت", "No playable video file found inside the torrent"));
                return;
            }

            int subIdx = selectSubtitleSidecarIndex(entries, videoIdx);

            File saveDir;
            synchronized (engineLock) {
                if (engineSessionId != mySessionId || activeSaveDir == null) return;
                saveDir = activeSaveDir;
            }

            File videoFile = resolveSafeFile(saveDir, fs.filePath(videoIdx));
            if (videoFile == null) {
                failSession(mySessionId, T.tr("مسار ملف الفيديو داخل التورنت غير آمن", "The video file path inside the torrent is unsafe"));
                return;
            }
            File subFile = (subIdx >= 0) ? resolveSafeFile(saveDir, fs.filePath(subIdx)) : null;

            long fSize = fs.fileSize(videoIdx);
            long fOffset = fs.fileOffset(videoIdx);
            int pLen = Math.max(1, ti.pieceLength());
            int nPieces = Math.max(1, ti.numPieces());

            int startP = calculatePieceIndex(fOffset, 0L, pLen, nPieces);
            int endP = calculatePieceIndex(fOffset, Math.max(0L, fSize - 1L), pLen, nPieces);
            int filePieceCount = Math.max(1, endP - startP + 1);

            int leadPieces = (int) Math.ceil((double) Math.min(fSize, INITIAL_BUFFER_TARGET_BYTES) / pLen);
            leadPieces = Math.max(1, Math.min(leadPieces, Math.min(12, filePieceCount)));
            int leadEndP = Math.min(endP, startP + leadPieces - 1);

            int tailCount = Math.min(2, filePieceCount);
            int tailStartP = Math.max(startP, endP - tailCount + 1);

            // Configure file priorities: IGNORE everything except target video (and optional small sidecar sub)
            Priority[] filePrios = new Priority[numFiles];
            Arrays.fill(filePrios, Priority.IGNORE);
            filePrios[videoIdx] = Priority.DEFAULT;
            if (subIdx >= 0 && subIdx != videoIdx) {
                filePrios[subIdx] = Priority.SIX;
            }

            selectedFileIdx = videoIdx;
            sidecarSubtitleFileIdx = subIdx;
            selectedVideoFile = videoFile;
            sidecarSubtitleFile = subFile;
            selectedFileName = extractBaseName(fs.fileName(videoIdx));
            selectedFileSize = fSize;
            selectedFileOffset = fOffset;
            pieceLength = pLen;
            totalPieces = nPieces;
            fileStartPiece = startP;
            fileEndPiece = endP;
            initialLeadEndPiece = leadEndP;
            tailStartPiece = tailStartP;

            // Start loopback HTTP/1.1 streaming server now that file metadata is known
            LocalHttpServer server = new LocalHttpServer(createDataProvider(mySessionId));
            server.start();

            synchronized (engineLock) {
                if (engineSessionId != mySessionId) {
                    closeQuietly(server);
                    return;
                }
                httpServer = server;
                if (activeHandle != null && activeHandle.isValid()) {
                    activeHandle.prioritizeFiles(filePrios);
                    activeHandle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD);
                    activeHandle.resume();
                }
            }

            // Immediately prioritize header + tail + initial sequential window
            applySeekPriorities(mySessionId, 0L, true);

            String status = T.tr("جاري تحميل البداية المؤقتة للملف...", "Loading the temporary head of the file...");
            updateStats(new StreamStats(
                    true, false, false, activeInfoHash, selectedFileName, fSize,
                    0, 0, 0, 0, 0L, 0L, 0L, status, server.getStreamUrl()
            ));
            dispatchBuffering(mySessionId, 0, 0, 0L, status);
            checkInitialBufferReady(mySessionId);
        } catch (Throwable t) {
            Log.e(TAG, "Error handling torrent metadata", t);
            failSession(mySessionId, T.tr("خطأ أثناء تجهيز ملف التورنت: ", "Error while preparing the torrent file: ") + safeErrorDetail(t));
        }
    }

    private void applySeekPriorities(long mySessionId, long byteOffsetInFile, boolean forceReset) {
        if (sessionSeq.get() != mySessionId || !metadataHandled.get()) return;
        int pLen = pieceLength;
        int nPieces = totalPieces;
        if (pLen <= 0 || nPieces <= 0) return;

        PieceWindow window = computeSeekWindow(
                selectedFileOffset, selectedFileSize, byteOffsetInFile,
                pLen, nPieces, DEFAULT_LOOKAHEAD_BYTES
        );

        int prev = lastPrioritizedPiece;
        boolean jumped = forceReset || prev < 0 || Math.abs(window.currentPiece - prev) > 3;
        if (!jumped && window.currentPiece == prev) {
            return;
        }
        lastPrioritizedPiece = window.currentPiece;

        synchronized (engineLock) {
            if (engineSessionId != mySessionId || activeHandle == null || !activeHandle.isValid()) {
                return;
            }
            try {
                if (jumped) {
                    activeHandle.clearPieceDeadlines();
                }
                int deadlineMs = 50;
                for (int p : window.urgentPieces) {
                    if (!activeHandle.havePiece(p)) {
                        activeHandle.piecePriority(p, Priority.TOP_PRIORITY);
                        activeHandle.setPieceDeadline(p, deadlineMs);
                        deadlineMs += 50;
                    }
                }
                int lookaheadDeadline = 600;
                for (int p : window.lookaheadPieces) {
                    if (!activeHandle.havePiece(p)) {
                        activeHandle.piecePriority(p, Priority.SIX);
                        activeHandle.setPieceDeadline(p, lookaheadDeadline);
                        lookaheadDeadline += 100;
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "Failed applying piece priorities", t);
            }
        }
    }

    private void pollSessionState(long mySessionId) {
        if (sessionSeq.get() != mySessionId) return;

        synchronized (nativeCallLock) {
            if (sessionSeq.get() != mySessionId) return;
            TorrentHandle handle;
            LocalHttpServer server;
            synchronized (engineLock) {
                if (engineSessionId != mySessionId || sessionSeq.get() != mySessionId) return;
                handle = activeHandle;
                server = httpServer;
            }

            if (handle == null || !handle.isValid()) {
                long elapsed = System.currentTimeMillis() - sessionStartMs;
                if (elapsed > METADATA_TIMEOUT_MS) {
                    failSession(mySessionId, T.tr("انتهت مهلة الاتصال بالنظراء — حاول اختيار مصدر تورنت آخر", "Peer connection timed out — try choosing another torrent source"));
                }
                return;
            }

            try {
                TorrentStatus st = handle.status();
                int peers = st != null ? st.numPeers() : 0;
                int seeds = st != null ? st.numSeeds() : 0;
                long downRate = st != null ? Math.max(0L, st.downloadPayloadRate()) : 0L;
                long upRate = st != null ? Math.max(0L, st.uploadPayloadRate()) : 0L;
                long wantedDone = st != null ? Math.max(0L, st.totalWantedDone()) : 0L;
                long wantedTotal = st != null ? Math.max(0L, st.totalWanted()) : 0L;
                int totalPct = (wantedTotal > 0L)
                        ? (int) Math.min(100L, (wantedDone * 100L) / wantedTotal)
                        : (st != null ? Math.round(st.progress() * 100f) : 0);

                if (!metadataHandled.get()) {
                    if (st != null && st.hasMetadata()) {
                        handleMetadataAvailable(mySessionId, handle);
                        return;
                    }
                    long elapsed = System.currentTimeMillis() - sessionStartMs;
                    if (elapsed > METADATA_TIMEOUT_MS) {
                        failSession(mySessionId, T.tr("انتهت مهلة جلب بيانات التورنت — لا يوجد مصدرون متاحون حالياً", "Torrent metadata timed out — no sources are available right now"));
                        return;
                    }
                    String msg = peers > 0
                            ? T.tr("جاري جلب بيانات التورنت (", "Fetching torrent metadata (") + peers + T.tr(" نظير)...", " peers)...")
                            : T.tr("جاري البحث عن النظراء (DHT / Trackers)...", "Searching for peers (DHT / Trackers)...");
                    updateStats(new StreamStats(
                            true, false, false, activeInfoHash, "", 0L,
                            0, 0, peers, seeds, downRate, upRate, wantedDone, msg, null
                    ));
                    dispatchMetadataProgress(mySessionId, msg, peers);
                    return;
                }

                // Metadata is ready
                int bufferPct = computeInitialBufferPercent(handle);
                String streamUrl = server != null ? server.getStreamUrl() : null;

                if (!readyEmitted.get()) {
                    String msg = T.tr("جاري التخزين المؤقت ", "Buffering ") + bufferPct + "% · "
                            + peers + T.tr(" نظير · ", " peers · ") + formatSpeed(downRate);
                    updateStats(new StreamStats(
                            true, false, false, activeInfoHash, selectedFileName, selectedFileSize,
                            bufferPct, totalPct, peers, seeds, downRate, upRate, wantedDone, msg, streamUrl
                    ));
                    dispatchBuffering(mySessionId, bufferPct, peers, downRate, msg);
                    checkInitialBufferReady(mySessionId);
                } else {
                    boolean isBlocked = blockedReaderCount.get() > 0;
                    String status = isBlocked
                            ? T.tr("جاري تحميل المقطع... · ", "Loading segment... · ") + peers + T.tr(" نظير · ", " peers · ") + formatSpeed(downRate)
                            : T.tr("قيد البث · ", "Streaming · ") + peers + T.tr(" نظير · ", " peers · ") + formatSpeed(downRate);
                    updateStats(new StreamStats(
                            true, true, false, activeInfoHash, selectedFileName, selectedFileSize,
                            isBlocked ? bufferPct : 100,
                            totalPct, peers, seeds, downRate, upRate, wantedDone, status, streamUrl
                    ));
                    if (isBlocked) {
                        dispatchBuffering(mySessionId, bufferPct, peers, downRate, status);
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "Error polling torrent status", t);
            }
        }
    }

    private int computeInitialBufferPercent(@NonNull TorrentHandle handle) {
        if (!handle.isValid() || !metadataHandled.get()) return 0;
        int leadCount = Math.max(1, initialLeadEndPiece - fileStartPiece + 1);
        int tailCount = (tailStartPiece > initialLeadEndPiece)
                ? (fileEndPiece - tailStartPiece + 1)
                : 0;
        int totalRequired = leadCount + tailCount;
        int haveCount = 0;

        for (int p = fileStartPiece; p <= initialLeadEndPiece; p++) {
            if (handle.havePiece(p)) haveCount++;
        }
        if (tailCount > 0) {
            for (int p = tailStartPiece; p <= fileEndPiece; p++) {
                if (handle.havePiece(p)) haveCount++;
            }
        }
        return Math.min(100, (haveCount * 100) / Math.max(1, totalRequired));
    }

    private void checkInitialBufferReady(long mySessionId) {
        if (sessionSeq.get() != mySessionId || !metadataHandled.get() || readyEmitted.get()) return;

        TorrentHandle handle;
        LocalHttpServer server;
        synchronized (engineLock) {
            if (engineSessionId != mySessionId) return;
            handle = activeHandle;
            server = httpServer;
        }
        if (handle == null || !handle.isValid() || server == null) return;

        File videoFile = selectedVideoFile;
        if (videoFile == null || !videoFile.exists() || videoFile.length() <= 0L) return;

        // Require all initial lead pieces
        for (int p = fileStartPiece; p <= initialLeadEndPiece; p++) {
            if (sessionSeq.get() != mySessionId || !handle.isValid() || !handle.havePiece(p)) return;
        }

        // Check tail pieces (needed for MP4 moov / MKV cues); allow grace fallback after TAIL_GRACE_MS
        boolean tailReady = true;
        if (tailStartPiece > initialLeadEndPiece) {
            for (int p = tailStartPiece; p <= fileEndPiece; p++) {
                if (sessionSeq.get() != mySessionId || !handle.isValid()) return;
                if (!handle.havePiece(p)) {
                    tailReady = false;
                    break;
                }
            }
        }

        if (!tailReady) {
            long now = System.currentTimeMillis();
            if (leadReadySinceMs == 0L) {
                leadReadySinceMs = now;
                return;
            }
            if (now - leadReadySinceMs < TAIL_GRACE_MS) {
                return;
            }
        }

        if (!readyEmitted.compareAndSet(false, true)) return;

        String sidecarPath = resolveReadySidecarPath(handle);
        String streamUrl = server.getStreamUrl();
        StreamStats prev = currentStats;
        updateStats(new StreamStats(
                true, true, false, activeInfoHash, selectedFileName, selectedFileSize,
                100, prev.totalProgressPercent, prev.peers, prev.seeds,
                prev.downloadRateBps, prev.uploadRateBps, prev.downloadedBytes,
                T.tr("جاهز للتشغيل", "Ready to play"), streamUrl
        ));
        dispatchStreamReady(mySessionId, streamUrl, selectedFileName, selectedFileSize, sidecarPath);
    }

    @Nullable
    private String resolveReadySidecarPath(@NonNull TorrentHandle handle) {
        int subIdx = sidecarSubtitleFileIdx;
        File subFile = sidecarSubtitleFile;
        if (subIdx < 0 || subFile == null || !subFile.exists() || subFile.length() <= 0L) {
            return null;
        }
        try {
            TorrentInfo ti = handle.torrentFile();
            if (ti == null) return null;
            FileStorage fs = ti.files();
            int firstP = fs.pieceIndexAtFile(subIdx);
            int lastP = fs.lastPieceIndexAtFile(subIdx);
            for (int p = firstP; p <= lastP; p++) {
                if (!handle.havePiece(p)) return null;
            }
            return subFile.getAbsolutePath();
        } catch (Throwable ignored) {
            return null;
        }
    }

    @NonNull
    private StreamDataProvider createDataProvider(long mySessionId) {
        return new StreamDataProvider() {
            @Override
            public long getFileSize() {
                return selectedFileSize;
            }

            @NonNull
            @Override
            public String getFileName() {
                return selectedFileName;
            }

            @Override
            public boolean isActive() {
                return sessionSeq.get() == mySessionId && activeFlag;
            }

            @Override
            public void onSeek(long byteOffset) {
                applySeekPriorities(mySessionId, byteOffset, false);
            }

            @Override
            public boolean waitForBytes(long byteOffset, int length, long timeoutMs) {
                if (!isActive()) return false;
                int pLen = pieceLength;
                int nPieces = totalPieces;
                if (pLen <= 0 || nPieces <= 0) return false;

                long endByte = byteOffset + Math.max(1, length) - 1L;
                int startPiece = calculatePieceIndex(selectedFileOffset, byteOffset, pLen, nPieces);
                int endPiece = calculatePieceIndex(selectedFileOffset, endByte, pLen, nPieces);

                long deadline = System.currentTimeMillis() + Math.max(1000L, timeoutMs);
                boolean markedWaiting = false;
                try {
                    while (isActive()) {
                        boolean allHave = true;
                        synchronized (engineLock) {
                            if (engineSessionId != mySessionId || activeHandle == null || !activeHandle.isValid()) {
                                return false;
                            }
                            for (int p = startPiece; p <= endPiece; p++) {
                                if (!activeHandle.havePiece(p)) {
                                    allHave = false;
                                    try {
                                        activeHandle.piecePriority(p, Priority.TOP_PRIORITY);
                                        activeHandle.setPieceDeadline(p, 0);
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }
                        }
                        if (allHave) {
                            return true;
                        }
                        if (!markedWaiting) {
                            markedWaiting = true;
                            blockedReaderCount.incrementAndGet();
                            applySeekPriorities(mySessionId, byteOffset, true);
                        }
                        long remaining = deadline - System.currentTimeMillis();
                        if (remaining <= 0L) {
                            return false;
                        }
                        synchronized (pieceWaitLock) {
                            if (!isActive()) return false;
                            try {
                                pieceWaitLock.wait(Math.min(250L, remaining));
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                return false;
                            }
                        }
                    }
                    return false;
                } finally {
                    if (markedWaiting) {
                        blockedReaderCount.updateAndGet(v -> Math.max(0, v - 1));
                    }
                }
            }

            @Nullable
            @Override
            public File getBackingFile() {
                return selectedVideoFile;
            }
        };
    }

    /**
     * Detaches engine references under {@code engineLock} and performs blocking teardown
     * ({@code SessionManager.stop()}, socket shutdown, file deletion) under {@code teardownLock}
     * without holding {@code engineLock}.
     */
    private void detachAndTeardown(long upToSessionId) {
        synchronized (teardownLock) {
            DetachedEngine detached;
            synchronized (engineLock) {
                detached = detachEngineLocked(upToSessionId);
            }
            teardownDetachedLocked(detached);
        }
    }

    // Must be called with engineLock held; never performs blocking I/O or SessionManager.stop()
    @Nullable
    private DetachedEngine detachEngineLocked(long upToSessionId) {
        if (engineSessionId > upToSessionId && engineSessionId != 0L) {
            return null;
        }
        DetachedEngine detached = new DetachedEngine(
                sessionManager,
                alertListener,
                activeHandle,
                activeSaveDir,
                httpServer,
                monitorExecutor
        );
        sessionManager = null;
        alertListener = null;
        activeHandle = null;
        activeSaveDir = null;
        httpServer = null;
        monitorExecutor = null;
        selectedVideoFile = null;
        sidecarSubtitleFile = null;
        engineSessionId = 0L;
        return detached;
    }

    // Must be called with teardownLock held and engineLock NOT held
    private void teardownDetachedLocked(@Nullable DetachedEngine detached) {
        if (detached == null) return;
        if (detached.httpServer != null) {
            closeQuietly(detached.httpServer);
        }
        if (detached.monitorExecutor != null) {
            detached.monitorExecutor.shutdownNow();
            try {
                detached.monitorExecutor.awaitTermination(600L, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
        }
        if (detached.sessionManager != null) {
            synchronized (nativeCallLock) {
                try {
                    if (detached.alertListener != null) {
                        detached.sessionManager.removeListener(detached.alertListener);
                    }
                } catch (Throwable ignored) {
                }
                try {
                    if (detached.sessionManager.isRunning()) {
                        detached.sessionManager.stop();
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Error stopping SessionManager", t);
                }
            }
        }
        if (detached.saveDir != null) {
            deleteRecursively(detached.saveDir);
            File parent = detached.saveDir.getParentFile();
            if (parent != null && CACHE_DIR_NAME.equals(parent.getName())) {
                pruneCacheDirToBudget(parent, maxCacheBytes, getActiveSaveDirName());
            }
        }
    }

    @Nullable
    private String getActiveSaveDirName() {
        synchronized (engineLock) {
            return activeSaveDir != null ? activeSaveDir.getName() : null;
        }
    }

    private void failSession(long mySessionId, @NonNull String message) {
        final Listener l;
        synchronized (engineLock) {
            if (!sessionSeq.compareAndSet(mySessionId, mySessionId + 1L)) return;
            activeFlag = false;
            blockedReaderCount.set(0);
            updateStats(new StreamStats(
                    false, false, currentStats.usingExternalServer, activeInfoHash,
                    selectedFileName, selectedFileSize, 0, 0, 0, 0, 0L, 0L, 0L, message, null
            ));
            l = activeListener;
            activeListener = null;
        }
        wakePieceWaiters();

        Thread cleanup = new Thread(
                () -> detachAndTeardown(mySessionId),
                "StremioTorrent-FailCleanup"
        );
        cleanup.setDaemon(true);
        cleanup.start();

        if (l != null) {
            postToMain(() -> l.onError(message));
        }
    }

    private void dispatchMetadataProgress(long mySessionId, @NonNull String statusText, int peers) {
        final Listener l = activeListener;
        if (l == null || sessionSeq.get() != mySessionId) return;
        postToMain(() -> {
            if (sessionSeq.get() == mySessionId && activeListener == l) {
                l.onMetadataProgress(statusText, peers);
            }
        });
    }

    private void dispatchBuffering(long mySessionId, int percent, int peers,
                                   long downloadRateBps, @NonNull String statusText) {
        final Listener l = activeListener;
        if (l == null || sessionSeq.get() != mySessionId) return;
        postToMain(() -> {
            if (sessionSeq.get() == mySessionId && activeListener == l) {
                l.onBuffering(percent, peers, downloadRateBps, statusText);
            }
        });
    }

    private void dispatchStreamReady(long mySessionId, @NonNull String localHttpUrl,
                                     @NonNull String fileName, long fileSize,
                                     @Nullable String subtitleSidecarPath) {
        final Listener l = activeListener;
        if (l == null || sessionSeq.get() != mySessionId) return;
        postToMain(() -> {
            if (sessionSeq.get() == mySessionId && activeListener == l) {
                l.onStreamReady(localHttpUrl, fileName, fileSize, subtitleSidecarPath);
            }
        });
    }

    private void updateStats(@NonNull StreamStats stats) {
        currentStats = stats;
    }

    private void wakePieceWaiters() {
        synchronized (pieceWaitLock) {
            pieceWaitLock.notifyAll();
        }
    }

    private static void postToMain(@NonNull Runnable action) {
        Looper main = Looper.getMainLooper();
        if (main != null) {
            if (Looper.myLooper() == main) {
                action.run();
            } else {
                MAIN_HANDLER.post(action);
            }
        } else {
            action.run();
        }
    }

    // -------------------------------------------------------------------------
    // Embedded Loopback HTTP/1.1 Streaming Server (GET / HEAD / Range 206)
    // -------------------------------------------------------------------------

    @VisibleForTesting
    static final class LocalHttpServer implements Closeable {
        private final StreamDataProvider provider;
        private final String sessionToken;
        private final ExecutorService workerPool;
        private final Set<Socket> activeClients = Collections.newSetFromMap(new ConcurrentHashMap<>());
        private volatile ServerSocket serverSocket;
        private volatile Thread acceptThread;
        private volatile boolean running;
        private volatile int boundPort = -1;

        LocalHttpServer(@NonNull StreamDataProvider provider) {
            this.provider = provider;
            this.sessionToken = UUID.randomUUID().toString().replace("-", "");
            this.workerPool = Executors.newFixedThreadPool(MAX_HTTP_WORKERS, r -> {
                Thread t = new Thread(r, "StremioTorrent-Http");
                t.setDaemon(true);
                return t;
            });
        }

        void start() throws IOException {
            InetAddress loopback = InetAddress.getByName("127.0.0.1");
            serverSocket = new ServerSocket(0, 16, loopback);
            boundPort = serverSocket.getLocalPort();
            running = true;
            acceptThread = new Thread(this::acceptLoop, "StremioTorrent-Accept");
            acceptThread.setDaemon(true);
            acceptThread.start();
        }

        @NonNull
        String getStreamUrl() {
            String safeName = urlEncodeSegment(
                    provider.getFileName().isEmpty() ? "video.mkv" : provider.getFileName()
            );
            return "http://127.0.0.1:" + boundPort + "/stream/" + sessionToken + "/" + safeName;
        }

        int getPort() {
            return boundPort;
        }

        @Override
        public void close() {
            running = false;
            ServerSocket ss = serverSocket;
            serverSocket = null;
            if (ss != null) {
                try {
                    ss.close();
                } catch (IOException ignored) {
                }
            }
            for (Socket client : new ArrayList<>(activeClients)) {
                closeQuietly(client);
            }
            activeClients.clear();
            workerPool.shutdownNow();
        }

        private void acceptLoop() {
            while (running) {
                ServerSocket ss = serverSocket;
                if (ss == null || ss.isClosed()) break;
                try {
                    Socket client = ss.accept();
                    if (!running) {
                        closeQuietly(client);
                        break;
                    }
                    activeClients.add(client);
                    try {
                        workerPool.execute(() -> handleClient(client));
                    } catch (RejectedExecutionException ree) {
                        activeClients.remove(client);
                        closeQuietly(client);
                        break;
                    }
                } catch (IOException e) {
                    if (running) {
                        Log.w(TAG, "HTTP accept error", e);
                    }
                    break;
                }
            }
        }

        private void handleClient(@NonNull Socket socket) {
            try {
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(15_000);
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII)
                );
                OutputStream out = socket.getOutputStream();

                String requestLine = reader.readLine();
                if (requestLine == null || requestLine.trim().isEmpty()) {
                    return;
                }

                String[] parts = requestLine.trim().split("\\s+");
                if (parts.length < 2) {
                    writeSimpleResponse(out, 400, "Bad Request", null);
                    return;
                }
                String method = parts[0].toUpperCase(Locale.US);
                String path = parts[1];

                String rangeHeader = null;
                String line;
                int headerCount = 0;
                while ((line = reader.readLine()) != null && !line.isEmpty() && headerCount < 64) {
                    headerCount++;
                    int colon = line.indexOf(':');
                    if (colon > 0) {
                        String key = line.substring(0, colon).trim();
                        if ("Range".equalsIgnoreCase(key)) {
                            rangeHeader = line.substring(colon + 1).trim();
                        }
                    }
                }

                if (!"GET".equals(method) && !"HEAD".equals(method)) {
                    writeSimpleResponse(out, 405, "Method Not Allowed", "Allow: GET, HEAD\r\n");
                    return;
                }

                String expectedPrefix = "/stream/" + sessionToken + "/";
                if (!path.startsWith(expectedPrefix) || !provider.isActive()) {
                    writeSimpleResponse(out, 404, "Not Found", null);
                    return;
                }

                long fileSize = provider.getFileSize();
                if (fileSize <= 0L) {
                    writeSimpleResponse(out, 503, "Service Unavailable", null);
                    return;
                }

                ByteRange range = parseRangeHeader(rangeHeader, fileSize);
                if (!range.isValid) {
                    writeSimpleResponse(out, 416, "Range Not Satisfiable",
                            "Content-Range: bytes */" + fileSize + "\r\n");
                    return;
                }

                String mime = guessMimeType(provider.getFileName());
                StringBuilder headers = new StringBuilder(256);
                if (range.isPartial) {
                    headers.append("HTTP/1.1 206 Partial Content\r\n");
                    headers.append("Content-Range: bytes ")
                            .append(range.start).append('-').append(range.end)
                            .append('/').append(fileSize).append("\r\n");
                } else {
                    headers.append("HTTP/1.1 200 OK\r\n");
                }
                headers.append("Content-Type: ").append(mime).append("\r\n");
                headers.append("Content-Length: ").append(range.contentLength()).append("\r\n");
                headers.append("Accept-Ranges: bytes\r\n");
                headers.append("Cache-Control: no-store\r\n");
                headers.append("Connection: close\r\n\r\n");

                out.write(headers.toString().getBytes(StandardCharsets.US_ASCII));
                out.flush();

                if ("HEAD".equals(method)) {
                    return;
                }

                // Trigger dynamic seek prioritization immediately on GET
                provider.onSeek(range.start);
                streamRangeBody(out, range.start, range.end);
            } catch (IOException ignored) {
                // Normal when ExoPlayer cancels/closes a connection on seek or stop
            } catch (Throwable t) {
                Log.w(TAG, "HTTP handler error", t);
            } finally {
                activeClients.remove(socket);
                closeQuietly(socket);
            }
        }

        private void streamRangeBody(@NonNull OutputStream out, long start, long end) throws IOException {
            byte[] buffer = new byte[STREAM_CHUNK_BYTES];
            long pos = start;
            RandomAccessFile raf = null;

            try {
                while (pos <= end && running && provider.isActive()) {
                    int toRead = (int) Math.min(buffer.length, (end - pos) + 1L);

                    if (!provider.waitForBytes(pos, toRead, PIECE_WAIT_TIMEOUT_MS)) {
                        return;
                    }

                    if (raf == null) {
                        File backing = provider.getBackingFile();
                        if (backing == null || !backing.exists()) {
                            return;
                        }
                        raf = new RandomAccessFile(backing, "r");
                    }

                    int read = readWithFlushRetry(raf, pos, buffer, toRead);
                    if (read <= 0) {
                        return;
                    }
                    out.write(buffer, 0, read);
                    pos += read;
                    provider.onSeek(pos);
                }
                out.flush();
            } finally {
                closeQuietly(raf);
            }
        }

        private int readWithFlushRetry(@NonNull RandomAccessFile raf,
                                       long pos,
                                       @NonNull byte[] buf,
                                       int len) throws IOException {
            for (int attempt = 0; attempt < 20; attempt++) {
                raf.seek(pos);
                int r = raf.read(buf, 0, len);
                if (r > 0) return r;
                if (!running || !provider.isActive()) return -1;
                try {
                    Thread.sleep(50L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return -1;
                }
            }
            return -1;
        }

        private static void writeSimpleResponse(@NonNull OutputStream out,
                                                int status,
                                                @NonNull String reason,
                                                @Nullable String extraHeaders) throws IOException {
            StringBuilder sb = new StringBuilder();
            sb.append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n");
            if (extraHeaders != null) {
                sb.append(extraHeaders);
            }
            sb.append("Content-Length: 0\r\n");
            sb.append("Connection: close\r\n\r\n");
            out.write(sb.toString().getBytes(StandardCharsets.US_ASCII));
            out.flush();
        }
    }

    // -------------------------------------------------------------------------
    // Public Static Pure Helpers (Reusable by UI/Player & Unit Tested)
    // -------------------------------------------------------------------------

    /** Returns true if native libtorrent4j is available on this device/runtime. */
    public static boolean isP2pEngineAvailable() {
        Boolean cached = cachedEngineAvailable;
        if (cached != null) return cached;
        try {
            String ver = LibTorrent.version();
            boolean ok = ver != null && !ver.isEmpty();
            cachedEngineAvailable = ok;
            return ok;
        } catch (Throwable t) {
            cachedEngineAvailable = false;
            return false;
        }
    }

    /**
     * Configures the maximum cache budget for {@code cacheDir/stremio_torrents} in megabytes
     * (clamped to 256..16384 MB, default 2048 MB).
     */
    public static void setMaxCacheMb(int mb) {
        int clamped = clampCacheMb(mb);
        maxCacheBytes = clamped * 1024L * 1024L;
        maxCacheExplicitlySet = true;
    }

    public static int getMaxCacheMb() {
        return (int) (maxCacheBytes / (1024L * 1024L));
    }

    public static long getMaxCacheBytes() {
        return maxCacheBytes;
    }

    private static int clampCacheMb(int mb) {
        return Math.max(MIN_MAX_CACHE_MB, Math.min(MAX_MAX_CACHE_MB, mb));
    }

    /**
     * Clears cached Stremio torrent files from {@code cacheDir/stremio_torrents}, safely skipping
     * the currently active streaming session directory (if any).
     */
    public static void clearCache(@NonNull Context context) {
        clearCacheAndReturnFreedBytes(context);
    }

    /**
     * Clears inactive Stremio torrent cache entries and returns total freed bytes.
     */
    public static long clearCacheAndReturnFreedBytes(@NonNull Context context) {
        Context app = context.getApplicationContext();
        File root = new File((app != null ? app : context).getCacheDir(), CACHE_DIR_NAME);
        String activeName = (instance != null) ? instance.getActiveSaveDirName() : null;
        return clearCacheInDir(root, activeName);
    }

    /**
     * Returns current disk space consumed by inactive entries in {@code cacheDir/stremio_torrents},
     * safely skipping any currently active session directory.
     */
    public static long getCacheSizeBytes(@NonNull Context context) {
        Context app = context.getApplicationContext();
        File root = new File((app != null ? app : context).getCacheDir(), CACHE_DIR_NAME);
        String activeName = (instance != null) ? instance.getActiveSaveDirName() : null;
        return getCacheSizeBytesInDir(root, activeName);
    }

    @VisibleForTesting
    static long getCacheSizeBytesInDir(@Nullable File cacheRoot, @Nullable String skipDirName) {
        if (cacheRoot == null || !cacheRoot.exists() || !cacheRoot.isDirectory()) return 0L;
        File[] children = cacheRoot.listFiles();
        if (children == null) return 0L;
        long total = 0L;
        for (File child : children) {
            if (skipDirName != null && skipDirName.equals(child.getName())) {
                continue;
            }
            total += computeDirectorySize(child);
        }
        return total;
    }

    @VisibleForTesting
    static long clearCacheInDir(@Nullable File cacheRoot, @Nullable String skipDirName) {
        if (cacheRoot == null || !cacheRoot.exists() || !cacheRoot.isDirectory()) return 0L;
        File[] children = cacheRoot.listFiles();
        if (children == null) return 0L;
        long freed = 0L;
        for (File child : children) {
            if (skipDirName != null && skipDirName.equals(child.getName())) {
                continue;
            }
            freed += computeDirectorySize(child);
            deleteRecursively(child);
        }
        return freed;
    }

    @VisibleForTesting
    static long pruneCacheDirToBudget(@Nullable File cacheRoot,
                                      long maxBytes,
                                      @Nullable String skipDirName) {
        if (cacheRoot == null || !cacheRoot.exists() || !cacheRoot.isDirectory()) return 0L;
        File[] children = cacheRoot.listFiles();
        if (children == null || children.length == 0) return 0L;

        List<File> inactive = new ArrayList<>();
        long total = 0L;
        for (File child : children) {
            if (skipDirName != null && skipDirName.equals(child.getName())) {
                continue;
            }
            inactive.add(child);
            total += computeDirectorySize(child);
        }
        long budget = Math.max(0L, maxBytes);
        if (total <= budget) return 0L;

        // Evict oldest inactive sessions first until within budget
        inactive.sort((a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        long freed = 0L;
        for (File victim : inactive) {
            if (total <= budget) break;
            long sz = computeDirectorySize(victim);
            deleteRecursively(victim);
            total = Math.max(0L, total - sz);
            freed += sz;
        }
        return freed;
    }

    /** Normalizes an infoHash (trims whitespace, strips {@code urn:btih:}, lowercases). */
    @NonNull
    public static String normalizeInfoHash(@Nullable String rawHash) {
        if (rawHash == null) return "";
        String s = rawHash.trim();
        if (s.regionMatches(true, 0, "urn:btih:", 0, 9)) {
            s = s.substring(9).trim();
        }
        return s.toLowerCase(Locale.US);
    }

    /** Validates a BitTorrent v1 infoHash (40 hex chars or 32 base32 chars). */
    public static boolean isValidInfoHash(@Nullable String rawHash) {
        String h = normalizeInfoHash(rawHash);
        if (h.length() == 40) {
            for (int i = 0; i < 40; i++) {
                char c = h.charAt(i);
                boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
                if (!hex) return false;
            }
            return true;
        }
        if (h.length() == 32) {
            for (int i = 0; i < 32; i++) {
                char c = h.charAt(i);
                boolean b32 = (c >= 'a' && c <= 'z') || (c >= '2' && c <= '7');
                if (!b32) return false;
            }
            return true;
        }
        return false;
    }

    /**
     * Builds a Stremio Streaming Server HTTP URL ({@code http://host:11470/{infoHash}/{fileIdx}}).
     * Returns {@code null} if {@code serverBaseUrl} or {@code infoHash} is empty/invalid.
     */
    @Nullable
    public static String buildStreamingServerUrl(@Nullable String serverBaseUrl,
                                                 @Nullable String infoHash,
                                                 int fileIdx) {
        if (serverBaseUrl == null) return null;
        String base = serverBaseUrl.trim();
        if (base.isEmpty()) return null;

        String hash = normalizeInfoHash(infoHash);
        if (!isValidInfoHash(hash)) return null;

        if (!base.regionMatches(true, 0, "http://", 0, 7)
                && !base.regionMatches(true, 0, "https://", 0, 8)) {
            base = "http://" + base;
        }
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.equalsIgnoreCase("http:") || base.equalsIgnoreCase("https:")) {
            return null;
        }

        int safeIdx = Math.max(0, fileIdx);
        return base + "/" + hash + "/" + safeIdx;
    }

    /**
     * Constructs a full magnet URI from {@code infoHash}, optional display name, Stremio
     * {@code sources} ({@code tracker:...}, raw tracker URLs, {@code url:...}/{@code ws:...}),
     * plus reliable public fallback trackers.
     */
    @NonNull
    public static String buildMagnetUri(@NonNull String infoHash,
                                        @Nullable String displayName,
                                        @Nullable List<String> sources) {
        String hash = normalizeInfoHash(infoHash);
        StringBuilder sb = new StringBuilder("magnet:?xt=urn:btih:").append(hash);

        if (displayName != null && !displayName.trim().isEmpty()) {
            sb.append("&dn=").append(urlEncodeQueryValue(displayName.trim()));
        }

        Set<String> trackers = new LinkedHashSet<>();
        Set<String> webSeeds = new LinkedHashSet<>();

        if (sources != null) {
            for (String raw : sources) {
                if (raw == null) continue;
                String s = raw.trim();
                if (s.isEmpty()) continue;

                if (s.regionMatches(true, 0, "tracker:", 0, 8)) {
                    String tr = s.substring(8).trim();
                    if (isSupportedTrackerUrl(tr)) {
                        trackers.add(tr);
                    }
                } else if (s.regionMatches(true, 0, "dht:", 0, 4)) {
                    // Stremio DHT hint — not a tracker URL
                } else if (s.regionMatches(true, 0, "url:", 0, 4)) {
                    String ws = s.substring(4).trim();
                    if (ws.startsWith("http://") || ws.startsWith("https://")) {
                        webSeeds.add(ws);
                    }
                } else if (s.regionMatches(true, 0, "ws:", 0, 3)) {
                    String ws = s.substring(3).trim();
                    if (ws.startsWith("http://") || ws.startsWith("https://")) {
                        webSeeds.add(ws);
                    }
                } else if (isSupportedTrackerUrl(s)) {
                    trackers.add(s);
                }
            }
        }

        trackers.addAll(DEFAULT_PUBLIC_TRACKERS);

        for (String tr : trackers) {
            sb.append("&tr=").append(urlEncodeQueryValue(tr));
        }
        for (String ws : webSeeds) {
            sb.append("&ws=").append(urlEncodeQueryValue(ws));
        }
        return sb.toString();
    }

    /**
     * Parses an HTTP {@code Range} header against {@code contentLength} per RFC 7233.
     * Supports {@code bytes=start-end}, {@code bytes=start-}, and {@code bytes=-suffixLength}.
     */
    @NonNull
    public static ByteRange parseRangeHeader(@Nullable String rangeHeader, long contentLength) {
        if (contentLength <= 0L) {
            return new ByteRange(0L, -1L, Math.max(0L, contentLength), false, false);
        }
        if (rangeHeader == null || rangeHeader.trim().isEmpty()) {
            return new ByteRange(0L, contentLength - 1L, contentLength, false, true);
        }

        String h = rangeHeader.trim();
        if (!h.regionMatches(true, 0, "bytes=", 0, 6)) {
            return new ByteRange(0L, -1L, contentLength, true, false);
        }
        String spec = h.substring(6).trim();
        // Multi-range or empty spec is not supported for sequential video streaming
        if (spec.isEmpty() || spec.contains(",")) {
            return new ByteRange(0L, -1L, contentLength, true, false);
        }

        int dash = spec.indexOf('-');
        if (dash < 0 || spec.indexOf('-', dash + 1) >= 0) {
            return new ByteRange(0L, -1L, contentLength, true, false);
        }

        String startStr = spec.substring(0, dash).trim();
        String endStr = spec.substring(dash + 1).trim();

        if (startStr.isEmpty() && endStr.isEmpty()) {
            return new ByteRange(0L, -1L, contentLength, true, false);
        }

        try {
            if (startStr.isEmpty()) {
                // Suffix byte range: bytes=-500 (last 500 bytes)
                long suffix = Long.parseLong(endStr);
                if (suffix <= 0L) {
                    return new ByteRange(0L, -1L, contentLength, true, false);
                }
                long start = Math.max(0L, contentLength - suffix);
                return new ByteRange(start, contentLength - 1L, contentLength, true, true);
            }

            long start = Long.parseLong(startStr);
            if (start < 0L || start >= contentLength) {
                return new ByteRange(0L, -1L, contentLength, true, false);
            }

            long end;
            if (endStr.isEmpty()) {
                // Open-ended byte range: bytes=500-
                end = contentLength - 1L;
            } else {
                end = Long.parseLong(endStr);
                if (end < start) {
                    return new ByteRange(0L, -1L, contentLength, true, false);
                }
                if (end >= contentLength) {
                    end = contentLength - 1L;
                }
            }
            return new ByteRange(start, end, contentLength, true, true);
        } catch (NumberFormatException e) {
            return new ByteRange(0L, -1L, contentLength, true, false);
        }
    }

    /**
     * Selects the target video file index inside a torrent.
     *
     * <p>Honors an explicit {@code requestedFileIdx >= 0} if it refers to a valid non-pad file
     * with positive size; otherwise picks the largest non-sample video file
     * ({@code .mkv/.mp4/.avi/.webm/.mov/.m4v/.ts/...}), ignoring {@code .nfo/.txt/samples}.
     */
    public static int selectVideoFileIndex(@NonNull List<TorrentFileEntry> files, int requestedFileIdx) {
        if (files.isEmpty()) return -1;

        if (requestedFileIdx >= 0 && requestedFileIdx < files.size()) {
            TorrentFileEntry explicit = files.get(requestedFileIdx);
            if (explicit != null && !explicit.isPadFile && explicit.size > 0L) {
                return requestedFileIdx;
            }
        }

        int bestNonSampleVideo = -1;
        long bestNonSampleSize = -1L;

        int bestSampleVideo = -1;
        long bestSampleSize = -1L;

        int bestFallback = -1;
        long bestFallbackSize = -1L;

        for (int i = 0; i < files.size(); i++) {
            TorrentFileEntry entry = files.get(i);
            if (entry == null || entry.isPadFile || entry.size <= 0L) continue;

            if (isVideoFileName(entry.path)) {
                if (!isSampleFilePath(entry.path)) {
                    if (entry.size > bestNonSampleSize) {
                        bestNonSampleSize = entry.size;
                        bestNonSampleVideo = i;
                    }
                } else {
                    if (entry.size > bestSampleSize) {
                        bestSampleSize = entry.size;
                        bestSampleVideo = i;
                    }
                }
            } else if (!isNonMediaFileName(entry.path) && !isSampleFilePath(entry.path)) {
                if (entry.size > bestFallbackSize) {
                    bestFallbackSize = entry.size;
                    bestFallback = i;
                }
            }
        }

        if (bestNonSampleVideo >= 0) return bestNonSampleVideo;
        if (bestSampleVideo >= 0) return bestSampleVideo;
        return bestFallback;
    }

    /**
     * Selects an optional small companion subtitle file inside the torrent, preferring Arabic,
     * then matching the video base filename, then English. Returns {@code -1} if none exists.
     */
    public static int selectSubtitleSidecarIndex(@NonNull List<TorrentFileEntry> files, int selectedVideoIdx) {
        if (files.isEmpty()) return -1;
        String videoBase = "";
        if (selectedVideoIdx >= 0 && selectedVideoIdx < files.size()) {
            videoBase = stripExtension(extractBaseName(files.get(selectedVideoIdx).path))
                    .toLowerCase(Locale.US);
        }

        int bestIdx = -1;
        int bestScore = -1;

        for (int i = 0; i < files.size(); i++) {
            if (i == selectedVideoIdx) continue;
            TorrentFileEntry entry = files.get(i);
            if (entry == null || entry.isPadFile || entry.size <= 0L || entry.size > MAX_SIDECAR_SUBTITLE_BYTES) {
                continue;
            }
            if (!isSubtitleFileName(entry.path)) continue;

            String lower = entry.path.toLowerCase(Locale.US);
            int score = 1;
            if (lower.contains("arabic") || lower.contains(".ara.") || lower.contains(".ar.")
                    || lower.contains("_ar.") || lower.contains("_ara.") || lower.contains("عرب")) {
                score += 100;
            } else if (lower.contains("english") || lower.contains(".eng.") || lower.contains(".en.")) {
                score += 20;
            }
            if (!videoBase.isEmpty() && lower.contains(videoBase)) {
                score += 40;
            }
            if (lower.endsWith(".srt")) {
                score += 5;
            }

            if (score > bestScore) {
                bestScore = score;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    /**
     * Calculates the 0-based torrent piece index covering {@code byteOffsetInFile} inside a file
     * starting at {@code fileOffsetInTorrent}.
     */
    public static int calculatePieceIndex(long fileOffsetInTorrent,
                                          long byteOffsetInFile,
                                          int pieceLength,
                                          int totalPieces) {
        if (pieceLength <= 0 || totalPieces <= 0) return 0;
        long safeFileOffset = Math.max(0L, fileOffsetInTorrent);
        long safeByteOffset = Math.max(0L, byteOffsetInFile);
        long piece = (safeFileOffset + safeByteOffset) / pieceLength;
        if (piece < 0L) return 0;
        if (piece >= totalPieces) return totalPieces - 1;
        return (int) piece;
    }

    /**
     * Computes the sequential piece prioritization plan for a given byte seek offset,
     * keeping urgent immediate pieces + tail pieces (for MP4 moov / MKV cues) at top priority
     * and filling a sequential lookahead window ahead of the read cursor.
     */
    @NonNull
    public static PieceWindow computeSeekWindow(long fileOffsetInTorrent,
                                                long fileSize,
                                                long seekByteOffset,
                                                int pieceLength,
                                                int totalPieces,
                                                long targetWindowBytes) {
        if (pieceLength <= 0 || totalPieces <= 0 || fileSize <= 0L) {
            return new PieceWindow(0, 0, 0, 0, 0, Collections.emptyList(), Collections.emptyList());
        }

        int startP = calculatePieceIndex(fileOffsetInTorrent, 0L, pieceLength, totalPieces);
        int endP = calculatePieceIndex(fileOffsetInTorrent, Math.max(0L, fileSize - 1L), pieceLength, totalPieces);
        int filePieces = Math.max(1, endP - startP + 1);

        long clampedSeek = Math.max(0L, Math.min(seekByteOffset, Math.max(0L, fileSize - 1L)));
        int curP = calculatePieceIndex(fileOffsetInTorrent, clampedSeek, pieceLength, totalPieces);
        curP = Math.max(startP, Math.min(curP, endP));

        long effectiveWindowBytes = targetWindowBytes > 0L ? targetWindowBytes : DEFAULT_LOOKAHEAD_BYTES;
        int windowCount = (int) Math.ceil((double) effectiveWindowBytes / pieceLength);
        windowCount = Math.max(4, Math.min(32, windowCount));
        int winEndP = Math.min(endP, curP + windowCount - 1);

        int tailCount = Math.min(2, filePieces);
        int tailStartP = Math.max(startP, endP - tailCount + 1);

        int urgentCount = Math.min(4, (winEndP - curP) + 1);
        Set<Integer> urgentSet = new LinkedHashSet<>();
        for (int i = 0; i < urgentCount; i++) {
            urgentSet.add(curP + i);
        }
        // Always ensure tail pieces (moov atom / MKV cues) are included in urgent set
        for (int p = tailStartP; p <= endP; p++) {
            urgentSet.add(p);
        }

        List<Integer> lookahead = new ArrayList<>();
        for (int p = curP + urgentCount; p <= winEndP; p++) {
            if (!urgentSet.contains(p)) {
                lookahead.add(p);
            }
        }

        return new PieceWindow(
                startP, endP, curP, winEndP, tailStartP,
                new ArrayList<>(urgentSet), lookahead
        );
    }

    public static boolean isVideoFileName(@Nullable String path) {
        String ext = extractExtensionLower(path);
        return !ext.isEmpty() && VIDEO_EXTENSIONS.contains(ext);
    }

    public static boolean isSubtitleFileName(@Nullable String path) {
        String ext = extractExtensionLower(path);
        return !ext.isEmpty() && SUBTITLE_EXTENSIONS.contains(ext);
    }

    public static boolean isSampleFilePath(@Nullable String path) {
        if (path == null || path.isEmpty()) return false;
        String normalized = path.replace('\\', '/').toLowerCase(Locale.US);
        String[] segments = normalized.split("/");
        for (String seg : segments) {
            if (seg.equals("sample") || seg.equals("samples")
                    || seg.equals("extras") || seg.equals("featurettes")
                    || seg.equals("trailers") || seg.equals("bonus")) {
                return true;
            }
        }
        String base = stripExtension(extractBaseName(normalized));
        // Split filename into alphanumeric tokens to avoid false positives on movie titles
        String[] tokens = base.split("[^a-z0-9]+");
        for (String tok : tokens) {
            if (tok.equals("sample") || tok.equals("trailer")
                    || tok.equals("featurette") || tok.equals("bonus")) {
                return true;
            }
        }
        return false;
    }

    @NonNull
    public static String guessMimeType(@Nullable String fileName) {
        String ext = extractExtensionLower(fileName);
        switch (ext) {
            case ".mp4":
            case ".m4v":
                return "video/mp4";
            case ".mkv":
                return "video/x-matroska";
            case ".webm":
                return "video/webm";
            case ".avi":
                return "video/x-msvideo";
            case ".mov":
                return "video/quicktime";
            case ".ts":
            case ".m2ts":
                return "video/mp2t";
            case ".wmv":
                return "video/x-ms-wmv";
            case ".flv":
                return "video/x-flv";
            case ".3gp":
                return "video/3gpp";
            case ".mpg":
            case ".mpeg":
                return "video/mpeg";
            default:
                return "application/octet-stream";
        }
    }

    @NonNull
    public static String formatSpeed(long bytesPerSec) {
        if (bytesPerSec <= 0L) return "0 KB/s";
        if (bytesPerSec < 1024L * 1024L) {
            long kb = Math.max(1L, bytesPerSec / 1024L);
            return kb + " KB/s";
        }
        double mb = bytesPerSec / (1024.0 * 1024.0);
        return String.format(Locale.US, "%.1f MB/s", mb);
    }

    @NonNull
    public static String formatFileSize(long bytes) {
        if (bytes <= 0L) return "0 B";
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        }
        if (bytes < 1024L * 1024L * 1024L) {
            return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        }
        return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    // -------------------------------------------------------------------------
    // Internal Utilities
    // -------------------------------------------------------------------------

    private static boolean isNonMediaFileName(@Nullable String path) {
        String ext = extractExtensionLower(path);
        return !ext.isEmpty() && NON_MEDIA_EXTENSIONS.contains(ext);
    }

    private static boolean isSupportedTrackerUrl(@Nullable String url) {
        if (url == null || url.isEmpty()) return false;
        String lower = url.toLowerCase(Locale.US);
        return lower.startsWith("udp://")
                || lower.startsWith("http://")
                || lower.startsWith("https://")
                || lower.startsWith("wss://");
    }

    @NonNull
    private static String extractExtensionLower(@Nullable String path) {
        if (path == null || path.isEmpty()) return "";
        String base = extractBaseName(path);
        int dot = base.lastIndexOf('.');
        if (dot <= 0 || dot == base.length() - 1) return "";
        return base.substring(dot).toLowerCase(Locale.US);
    }

    @NonNull
    private static String extractBaseName(@Nullable String path) {
        if (path == null || path.isEmpty()) return "";
        String norm = path.replace('\\', '/');
        int slash = norm.lastIndexOf('/');
        return slash >= 0 ? norm.substring(slash + 1) : norm;
    }

    @NonNull
    private static String stripExtension(@NonNull String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    @NonNull
    private static String urlEncodeQueryValue(@NonNull String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return value;
        }
    }

    @NonNull
    private static String urlEncodeSegment(@NonNull String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return "video.mkv";
        }
    }

    @Nullable
    private static File resolveSafeFile(@NonNull File rootDir, @Nullable String relativePath) {
        if (relativePath == null || relativePath.trim().isEmpty()) return null;
        try {
            File target = new File(rootDir, relativePath);
            String rootCanonical = rootDir.getCanonicalPath();
            String targetCanonical = target.getCanonicalPath();
            if (!targetCanonical.startsWith(rootCanonical + File.separator)
                    && !targetCanonical.equals(rootCanonical)) {
                return null;
            }
            return target;
        } catch (IOException e) {
            return null;
        }
    }

    private static void deleteRecursively(@Nullable File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    private static long computeDirectorySize(@Nullable File file) {
        if (file == null || !file.exists()) return 0L;
        if (file.isFile()) return file.length();
        File[] children = file.listFiles();
        if (children == null) return 0L;
        long total = 0L;
        for (File child : children) {
            total += computeDirectorySize(child);
        }
        return total;
    }

    private static long parseContentLengthHeader(@Nullable String header) {
        if (header == null || header.trim().isEmpty()) return 0L;
        try {
            return Math.max(0L, Long.parseLong(header.trim()));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static long parseTotalLengthFromContentRange(@Nullable String contentRange) {
        if (contentRange == null) return 0L;
        int slash = contentRange.lastIndexOf('/');
        if (slash < 0 || slash == contentRange.length() - 1) return 0L;
        String total = contentRange.substring(slash + 1).trim();
        if ("*".equals(total)) return 0L;
        try {
            return Math.max(0L, Long.parseLong(total));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    @NonNull
    private static String parseFilenameFromHeaders(@Nullable String contentDisposition,
                                                   @NonNull String fallbackHash) {
        if (contentDisposition != null && !contentDisposition.isEmpty()) {
            // Try RFC 5987 filename*=UTF-8''...
            int starIdx = contentDisposition.toLowerCase(Locale.US).indexOf("filename*=");
            if (starIdx >= 0) {
                String part = contentDisposition.substring(starIdx + 10).trim();
                int semi = part.indexOf(';');
                if (semi >= 0) part = part.substring(0, semi).trim();
                int ticks = part.indexOf("''");
                if (ticks >= 0) part = part.substring(ticks + 2);
                part = stripQuotes(part);
                try {
                    String decoded = URLDecoder.decode(part, "UTF-8").trim();
                    if (!decoded.isEmpty()) return extractBaseName(decoded);
                } catch (Exception ignored) {
                }
            }
            int fnIdx = contentDisposition.toLowerCase(Locale.US).indexOf("filename=");
            if (fnIdx >= 0) {
                String part = contentDisposition.substring(fnIdx + 9).trim();
                int semi = part.indexOf(';');
                if (semi >= 0) part = part.substring(0, semi).trim();
                part = stripQuotes(part);
                if (!part.isEmpty()) return extractBaseName(part);
            }
        }
        return fallbackHash + ".mkv";
    }

    @NonNull
    private static String stripQuotes(@NonNull String s) {
        String out = s.trim();
        if (out.length() >= 2 && out.startsWith("\"") && out.endsWith("\"")) {
            return out.substring(1, out.length() - 1);
        }
        return out;
    }

    @NonNull
    private static String safeErrorDetail(@Nullable Throwable t) {
        if (t == null) return T.tr("خطأ غير معروف", "Unknown error");
        String msg = t.getMessage();
        return (msg != null && !msg.trim().isEmpty()) ? msg.trim() : t.getClass().getSimpleName();
    }

    private static void closeQuietly(@Nullable Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
            }
        }
    }
}
