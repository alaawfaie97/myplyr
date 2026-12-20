package com.myplyr.mobile;

import android.content.Context;
import android.graphics.Bitmap;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lightweight LAN HTTP/1.1 sync host implementing the cross-device {@code MYPLYR_SYNC_V1}
 * protocol (PC &lt;-&gt; Android) with random 6-digit PIN, constant-time {@code X-Sync-Pin}
 * verification, 10-minute auto-expiry, and a zero-dependency ISO/IEC 18004 Byte-mode QR code
 * encoder.
 */
public final class LanSyncServer implements Closeable {

    public static final String FORMAT_V1 = "myplyr_sync_v1";
    public static final String HEADER_PIN = "X-Sync-Pin";
    public static final int MAX_BODY_BYTES = 16 * 1024 * 1024;
    public static final long DEFAULT_TTL_MS = 10L * 60L * 1000L;

    private static final int MAX_HEADER_BYTES = 16 * 1024;
    private static final int SOCKET_TIMEOUT_MS = 15_000;

    /**
     * Storage bridge connecting {@link LanSyncServer} to local app stores or test fakes.
     */
    public interface SyncBridge {
        @NonNull JSONObject buildExportPayload();

        @NonNull JSONObject applyImportPayload(@NonNull JSONObject payload);

        @NonNull JSONObject getCounts();
    }

    /**
     * Optional notification invoked on a background thread when a peer pushes data into this host.
     */
    public interface RemoteSyncListener {
        void onRemoteImport(@NonNull JSONObject mergedCounts);
    }

    private final SyncBridge bridge;
    private final long ttlMs;
    private final SecureRandom secureRandom = new SecureRandom();

    private volatile boolean running;
    private volatile ServerSocket serverSocket;
    private volatile ExecutorService workerPool;
    private volatile ScheduledExecutorService expiryScheduler;
    private volatile Thread acceptThread;
    private volatile String hostIp = "127.0.0.1";
    private volatile int port = -1;
    private volatile String pin = "";
    private volatile long expiresAtMs = 0L;
    private final AtomicInteger failedPinAttempts = new AtomicInteger(0);
    private volatile long pinLockoutUntilMs = 0L;
    @Nullable private volatile RemoteSyncListener remoteSyncListener;

    private static final int MAX_FAILED_PIN_ATTEMPTS = 5;
    private static final long PIN_LOCKOUT_MS = 60_000L;

    public LanSyncServer(@NonNull Context context) {
        this(createContextBridge(context), DEFAULT_TTL_MS);
    }

    public LanSyncServer(@NonNull SyncBridge bridge) {
        this(bridge, DEFAULT_TTL_MS);
    }

    public LanSyncServer(@NonNull SyncBridge bridge, long ttlMs) {
        this.bridge = bridge;
        this.ttlMs = Math.max(5_000L, ttlMs);
    }

    public void setRemoteSyncListener(@Nullable RemoteSyncListener listener) {
        this.remoteSyncListener = listener;
    }

    /**
     * Starts listening on an ephemeral LAN port ({@code 0.0.0.0:0}) with a fresh 6-digit PIN
     * and schedules automatic shutdown after 10 minutes.
     */
    public synchronized void start() throws IOException {
        startInternal(false);
    }

    @VisibleForTesting
    synchronized void startLoopbackOnly() throws IOException {
        startInternal(true);
    }

    private void startInternal(boolean loopbackOnly) throws IOException {
        if (running) return;
        ServerSocket ss = loopbackOnly
                ? new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
                : new ServerSocket(0, 16);
        try {
            this.serverSocket = ss;
            this.port = ss.getLocalPort();
            this.hostIp = loopbackOnly ? "127.0.0.1" : detectLanIpv4();
            this.pin = generatePin(secureRandom);
            this.expiresAtMs = System.currentTimeMillis() + ttlMs;
            this.running = true;

            this.workerPool = Executors.newFixedThreadPool(4, r -> {
                Thread t = new Thread(r, "myplyr-lansync-worker");
                t.setDaemon(true);
                return t;
            });
            this.expiryScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "myplyr-lansync-expiry");
                t.setDaemon(true);
                return t;
            });
            this.expiryScheduler.schedule(this::stop, ttlMs, TimeUnit.MILLISECONDS);

            this.acceptThread = new Thread(this::acceptLoop, "myplyr-lansync-accept");
            this.acceptThread.setDaemon(true);
            this.acceptThread.start();
        } catch (Throwable t) {
            closeQuietly(ss);
            stop();
            if (t instanceof IOException) throw (IOException) t;
            throw new IOException("Failed to start LAN sync server: " + t.getMessage(), t);
        }
    }

    public synchronized void stop() {
        running = false;
        ServerSocket ss = serverSocket;
        serverSocket = null;
        closeQuietly(ss);

        ScheduledExecutorService sched = expiryScheduler;
        expiryScheduler = null;
        if (sched != null) {
            sched.shutdownNow();
        }

        ExecutorService pool = workerPool;
        workerPool = null;
        if (pool != null) {
            pool.shutdownNow();
        }
        expiresAtMs = 0L;
    }

    @Override
    public void close() {
        stop();
    }

    public boolean isRunning() {
        return running && serverSocket != null && !serverSocket.isClosed();
    }

    @NonNull
    public String getHostIp() {
        return hostIp;
    }

    public int getPort() {
        return port;
    }

    @NonNull
    public String getPin() {
        return pin;
    }

    @NonNull
    public String getBaseUrl() {
        if (port <= 0) return "";
        return "http://" + hostIp + ":" + port;
    }

    @NonNull
    public String getPairingUri() {
        if (port <= 0 || pin.isEmpty()) return "";
        return "myplyr-sync://v1?url=" + getBaseUrl() + "&pin=" + pin;
    }

    public long getExpiresAtMs() {
        return expiresAtMs;
    }

    public long getRemainingSeconds() {
        if (!running || expiresAtMs <= 0L) return 0L;
        return Math.max(0L, (expiresAtMs - System.currentTimeMillis()) / 1000L);
    }

    @NonNull
    public JSONObject getCounts() {
        try {
            return bridge.getCounts();
        } catch (Throwable ignored) {
            return new JSONObject();
        }
    }

    // =========================================================================
    // HTTP/1.1 Server Loop & Route Handlers
    // =========================================================================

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
                ExecutorService pool = workerPool;
                if (pool != null && !pool.isShutdown()) {
                    try {
                        pool.execute(() -> handleClient(client));
                    } catch (RejectedExecutionException ignored) {
                        closeQuietly(client);
                        break;
                    }
                } else {
                    closeQuietly(client);
                }
            } catch (IOException ignored) {
                if (!running) break;
            }
        }
    }

    private void handleClient(@NonNull Socket socket) {
        try {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(SOCKET_TIMEOUT_MS);
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();

            HttpRequest req = readHttpHeaders(in);
            if (req == null) return;
            if (req.badRequest) {
                writeJsonResponse(out, 400, "Bad Request", errorJson("Malformed HTTP request"));
                return;
            }

            // Strip query string from path
            String path = req.path;
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);

            if (!path.startsWith("/sync/v1/")) {
                writeJsonResponse(out, 404, "Not Found", errorJson("Not found"));
                return;
            }

            long nowMs = System.currentTimeMillis();
            if (nowMs < pinLockoutUntilMs) {
                writeJsonResponse(out, 429, "Too Many Requests", errorJson("Too many invalid PIN attempts; try again later"));
                return;
            }

            // Constant-time PIN verification on every /sync/v1/* endpoint BEFORE allocating body memory
            String providedPin = req.headers.get(HEADER_PIN.toLowerCase(Locale.ROOT));
            if (!verifyPinConstantTime(pin, providedPin)) {
                int fails = failedPinAttempts.incrementAndGet();
                if (fails >= MAX_FAILED_PIN_ATTEMPTS) {
                    pinLockoutUntilMs = nowMs + PIN_LOCKOUT_MS;
                    failedPinAttempts.set(0);
                    writeJsonResponse(out, 429, "Too Many Requests", errorJson("Too many invalid PIN attempts; locked for 60s"));
                } else {
                    writeJsonResponse(out, 401, "Unauthorized", errorJson("Invalid PIN"));
                }
                return;
            }
            failedPinAttempts.set(0);

            req = readHttpBody(in, req);
            if (req.payloadTooLarge) {
                writeJsonResponse(out, 413, "Payload Too Large",
                        errorJson("Payload exceeds 16 MB limit"));
                return;
            }
            if (req.badRequest) {
                writeJsonResponse(out, 400, "Bad Request", errorJson("Malformed HTTP request"));
                return;
            }

            if ("/sync/v1/info".equals(path)) {
                if (!"GET".equals(req.method)) {
                    writeJsonResponse(out, 405, "Method Not Allowed", errorJson("Use GET"));
                    return;
                }
                JSONObject info = new JSONObject();
                info.put("ok", true);
                info.put("appName", "MyPlyr Mobile");
                info.put("platform", "android");
                info.put("version", appVersion());
                info.put("counts", bridge.getCounts());
                writeJsonResponse(out, 200, "OK", info);
                return;
            }

            if ("/sync/v1/export".equals(path)) {
                if (!"GET".equals(req.method)) {
                    writeJsonResponse(out, 405, "Method Not Allowed", errorJson("Use GET"));
                    return;
                }
                JSONObject payload = bridge.buildExportPayload();
                if (!payload.has("format")) payload.put("format", FORMAT_V1);
                if (!payload.has("exportedAt")) payload.put("exportedAt", System.currentTimeMillis());
                if (!payload.has("platform")) payload.put("platform", "android");
                writeJsonResponse(out, 200, "OK", payload);
                return;
            }

            if ("/sync/v1/import".equals(path)) {
                if (!"POST".equals(req.method)) {
                    writeJsonResponse(out, 405, "Method Not Allowed", errorJson("Use POST"));
                    return;
                }
                String bodyStr = new String(req.body, StandardCharsets.UTF_8).trim();
                if (bodyStr.isEmpty()) {
                    writeJsonResponse(out, 400, "Bad Request", errorJson("Empty body"));
                    return;
                }
                JSONObject incoming;
                try {
                    incoming = new JSONObject(bodyStr);
                } catch (JSONException e) {
                    writeJsonResponse(out, 400, "Bad Request", errorJson("Invalid JSON payload"));
                    return;
                }
                String fmt = incoming.optString("format", "");
                if (!fmt.isEmpty() && !FORMAT_V1.equals(fmt)) {
                    writeJsonResponse(out, 400, "Bad Request",
                            errorJson("Unsupported sync format: " + fmt));
                    return;
                }
                JSONObject merged = bridge.applyImportPayload(incoming);
                RemoteSyncListener listener = remoteSyncListener;
                if (listener != null) {
                    try {
                        listener.onRemoteImport(merged);
                    } catch (Throwable ignored) {
                    }
                }
                JSONObject resp = new JSONObject();
                resp.put("ok", true);
                resp.put("merged", merged);
                writeJsonResponse(out, 200, "OK", resp);
                return;
            }

            writeJsonResponse(out, 404, "Not Found", errorJson("Not found"));
        } catch (Throwable ignored) {
        } finally {
            closeQuietly(socket);
        }
    }

    private static final class HttpRequest {
        final String method;
        final String path;
        final Map<String, String> headers;
        final byte[] body;
        final boolean badRequest;
        final boolean payloadTooLarge;

        HttpRequest(String method, String path, Map<String, String> headers, byte[] body,
                    boolean badRequest, boolean payloadTooLarge) {
            this.method = method;
            this.path = path;
            this.headers = headers;
            this.body = body;
            this.badRequest = badRequest;
            this.payloadTooLarge = payloadTooLarge;
        }
    }

    @Nullable
    private static HttpRequest readHttpHeaders(@NonNull InputStream in) throws IOException {
        ByteArrayOutputStream headerBuf = new ByteArrayOutputStream(512);
        int prev3 = 0, prev2 = 0, prev1 = 0;
        boolean foundEnd = false;
        while (headerBuf.size() < MAX_HEADER_BYTES) {
            int b = in.read();
            if (b == -1) {
                if (headerBuf.size() == 0) return null;
                break;
            }
            headerBuf.write(b);
            if (prev3 == '\r' && prev2 == '\n' && prev1 == '\r' && b == '\n') {
                foundEnd = true;
                break;
            }
            prev3 = prev2;
            prev2 = prev1;
            prev1 = b;
        }
        if (!foundEnd) {
            return new HttpRequest("", "", new HashMap<>(), new byte[0], true, false);
        }

        String headerText = new String(headerBuf.toByteArray(), StandardCharsets.ISO_8859_1);
        String[] lines = headerText.split("\r\n");
        if (lines.length == 0 || lines[0].trim().isEmpty()) {
            return new HttpRequest("", "", new HashMap<>(), new byte[0], true, false);
        }

        String[] reqParts = lines[0].trim().split("\\s+");
        if (reqParts.length < 2) {
            return new HttpRequest("", "", new HashMap<>(), new byte[0], true, false);
        }
        String method = reqParts[0].toUpperCase(Locale.ROOT);
        String path = reqParts[1];

        Map<String, String> headers = new HashMap<>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (line.isEmpty()) break;
            int colon = line.indexOf(':');
            if (colon > 0) {
                String k = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String v = line.substring(colon + 1).trim();
                headers.put(k, v);
            }
        }
        return new HttpRequest(method, path, headers, new byte[0], false, false);
    }

    @NonNull
    private static HttpRequest readHttpBody(@NonNull InputStream in, @NonNull HttpRequest headerReq) throws IOException {
        int contentLength = 0;
        String clHeader = headerReq.headers.get("content-length");
        if (clHeader != null && !clHeader.isEmpty()) {
            try {
                long parsed = Long.parseLong(clHeader);
                if (parsed < 0L) {
                    return new HttpRequest(headerReq.method, headerReq.path, headerReq.headers, new byte[0], true, false);
                }
                if (parsed > MAX_BODY_BYTES) {
                    return new HttpRequest(headerReq.method, headerReq.path, headerReq.headers, new byte[0], false, true);
                }
                contentLength = (int) parsed;
            } catch (NumberFormatException e) {
                return new HttpRequest(headerReq.method, headerReq.path, headerReq.headers, new byte[0], true, false);
            }
        }

        byte[] body = new byte[contentLength];
        int offset = 0;
        while (offset < contentLength) {
            int n = in.read(body, offset, contentLength - offset);
            if (n < 0) {
                return new HttpRequest(headerReq.method, headerReq.path, headerReq.headers, new byte[0], true, false);
            }
            offset += n;
        }
        return new HttpRequest(headerReq.method, headerReq.path, headerReq.headers, body, false, false);
    }

    private static void writeJsonResponse(@NonNull OutputStream out,
                                          int statusCode,
                                          @NonNull String reason,
                                          @NonNull JSONObject payload) throws IOException {
        byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder(256);
        sb.append("HTTP/1.1 ").append(statusCode).append(' ').append(reason).append("\r\n");
        sb.append("Content-Type: application/json; charset=utf-8\r\n");
        sb.append("Content-Length: ").append(body.length).append("\r\n");
        sb.append("Cache-Control: no-store\r\n");
        sb.append("Connection: close\r\n\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    @NonNull
    private static JSONObject errorJson(@NonNull String message) {
        JSONObject obj = new JSONObject();
        try {
            obj.put("ok", false);
            obj.put("error", message);
        } catch (JSONException ignored) {
        }
        return obj;
    }

    /**
     * Constant-time PIN check using {@link MessageDigest#isEqual(byte[], byte[])} over SHA-256
     * digests (eliminates both content and length timing leaks).
     */
    public static boolean verifyPinConstantTime(@Nullable String expectedPin,
                                                @Nullable String providedPin) {
        if (expectedPin == null || expectedPin.isEmpty() || providedPin == null) {
            return false;
        }
        String trimmed = providedPin.trim();
        if (trimmed.isEmpty()) return false;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] a = md.digest(expectedPin.getBytes(StandardCharsets.UTF_8));
            md.reset();
            byte[] b = md.digest(trimmed.getBytes(StandardCharsets.UTF_8));
            return MessageDigest.isEqual(a, b);
        } catch (Throwable ignored) {
            return MessageDigest.isEqual(
                    expectedPin.getBytes(StandardCharsets.UTF_8),
                    trimmed.getBytes(StandardCharsets.UTF_8)
            );
        }
    }

    @NonNull
    private static String generatePin(@NonNull SecureRandom rng) {
        int code = 100_000 + rng.nextInt(900_000);
        return String.format(Locale.US, "%06d", code);
    }

    /**
     * Detects the primary non-loopback LAN IPv4 address (preferring Wi-Fi/Ethernet site-local
     * RFC1918 addresses, with UDP routing probe fallback and {@code 127.0.0.1} final fallback).
     */
    @NonNull
    public static String detectLanIpv4() {
        String siteLocalPreferred = null;
        String anySiteLocal = null;
        String anyIpv4 = null;

        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface nif = ifaces.nextElement();
                if (!nif.isUp() || nif.isLoopback() || nif.isVirtual()) continue;
                String name = nif.getName() != null ? nif.getName().toLowerCase(Locale.ROOT) : "";
                boolean isWifiOrEth = name.startsWith("wlan") || name.startsWith("eth")
                        || name.startsWith("en") || name.startsWith("ap");

                Enumeration<InetAddress> addrs = nif.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (!(addr instanceof Inet4Address)) continue;
                    if (addr.isLoopbackAddress() || addr.isLinkLocalAddress()) continue;
                    String host = addr.getHostAddress();
                    if (host == null || host.isEmpty()) continue;

                    if (addr.isSiteLocalAddress()) {
                        if (isWifiOrEth && siteLocalPreferred == null) {
                            siteLocalPreferred = host;
                        } else if (anySiteLocal == null) {
                            anySiteLocal = host;
                        }
                    } else if (anyIpv4 == null) {
                        anyIpv4 = host;
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        if (siteLocalPreferred != null) return siteLocalPreferred;
        if (anySiteLocal != null) return anySiteLocal;

        // Fallback: UDP connect trick (no packets sent) to query OS default route interface
        try (DatagramSocket ds = new DatagramSocket()) {
            ds.connect(InetAddress.getByName("8.8.8.8"), 80);
            InetAddress local = ds.getLocalAddress();
            if (local instanceof Inet4Address && !local.isLoopbackAddress() && !local.isAnyLocalAddress()) {
                String h = local.getHostAddress();
                if (h != null && !h.isEmpty() && !"0.0.0.0".equals(h)) {
                    return h;
                }
            }
        } catch (Throwable ignored) {
        }

        return anyIpv4 != null ? anyIpv4 : "127.0.0.1";
    }

    @NonNull
    private static String appVersion() {
        try {
            String v = BuildConfig.VERSION_NAME;
            if (v != null && !v.isEmpty()) return v;
        } catch (Throwable ignored) {
        }
        return "7.21.0";
    }

    @NonNull
    private static SyncBridge createContextBridge(@NonNull Context context) {
        final Context app = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        return new SyncBridge() {
            @NonNull
            @Override
            public JSONObject buildExportPayload() {
                return LanSyncClient.buildLocalSyncPayload(app);
            }

            @NonNull
            @Override
            public JSONObject applyImportPayload(@NonNull JSONObject payload) {
                return LanSyncClient.applySyncPayload(app, payload).toJson();
            }

            @NonNull
            @Override
            public JSONObject getCounts() {
                return LanSyncClient.getLocalSyncCounts(app).toJson();
            }
        };
    }

    private static void closeQuietly(@Nullable Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
            }
        }
    }

    // =========================================================================
    // Pure-Java ISO/IEC 18004 Byte-Mode QR Code Encoder (Versions 1..9, ECC-L)
    // =========================================================================

    // Per-version ECC-L table: {totalDataCodewords, numBlocks, ecCodewordsPerBlock}
    private static final int[][] QR_EC_L_TABLE = new int[][]{
            null,               // 0 (unused)
            {19, 1, 7},         // V1 (21x21)  max 17 bytes
            {34, 1, 10},        // V2 (25x25)  max 32 bytes
            {55, 1, 15},        // V3 (29x29)  max 53 bytes
            {80, 1, 20},        // V4 (33x33)  max 78 bytes
            {108, 1, 26},       // V5 (37x37)  max 106 bytes
            {136, 2, 18},       // V6 (41x41)  max 134 bytes
            {156, 2, 20},       // V7 (45x45)  max 154 bytes
            {194, 2, 24},       // V8 (49x49)  max 192 bytes
            {232, 2, 30}        // V9 (53x53)  max 230 bytes
    };

    private static final int[][] QR_ALIGN_CENTERS = new int[][]{
            null,
            {},                 // V1
            {6, 18},            // V2
            {6, 22},            // V3
            {6, 26},            // V4
            {6, 30},            // V5
            {6, 34},            // V6
            {6, 22, 38},        // V7
            {6, 24, 42},        // V8
            {6, 26, 46}         // V9
    };

    /**
     * Generates a standards-compliant ISO/IEC 18004 Byte-mode QR code boolean matrix
     * ({@code matrix[row][col] == true} for dark modules) for UTF-8 strings up to 230 bytes.
     *
     * @throws IllegalArgumentException if {@code text} is empty or exceeds 230 UTF-8 bytes.
     */
    @NonNull
    public static boolean[][] generateQrMatrix(@NonNull String text) {
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        if (payload.length == 0) {
            throw new IllegalArgumentException("QR input text must not be empty");
        }

        int version = -1;
        for (int v = 1; v < QR_EC_L_TABLE.length; v++) {
            int maxPayloadBytes = QR_EC_L_TABLE[v][0] - 2; // 4-bit mode + 8-bit len + 4-bit term = 2 bytes
            if (payload.length <= maxPayloadBytes) {
                version = v;
                break;
            }
        }
        if (version < 0) {
            throw new IllegalArgumentException("QR input exceeds maximum supported 230 UTF-8 bytes");
        }

        int totalDataCw = QR_EC_L_TABLE[version][0];
        int numBlocks = QR_EC_L_TABLE[version][1];
        int ecPerBlock = QR_EC_L_TABLE[version][2];

        // 1. Build bit stream: Byte mode (0100) + 8-bit length + payload + terminator + padding
        int totalDataBits = totalDataCw * 8;
        byte[] dataCw = new byte[totalDataCw];
        int bitPos = 0;
        bitPos = writeBits(dataCw, bitPos, 0b0100, 4);
        bitPos = writeBits(dataCw, bitPos, payload.length, 8);
        for (byte b : payload) {
            bitPos = writeBits(dataCw, bitPos, b & 0xFF, 8);
        }
        int termBits = Math.min(4, totalDataBits - bitPos);
        bitPos = writeBits(dataCw, bitPos, 0, termBits);
        int remBits = bitPos & 7;
        if (remBits != 0) {
            bitPos += (8 - remBits);
        }
        int cwIdx = bitPos / 8;
        boolean alt = true;
        while (cwIdx < totalDataCw) {
            dataCw[cwIdx++] = (byte) (alt ? 0xEC : 0x11);
            alt = !alt;
        }

        // 2. Split into RS blocks, compute EC codewords, and interleave
        int dataPerBlock = totalDataCw / numBlocks;
        byte[][] dataBlocks = new byte[numBlocks][dataPerBlock];
        byte[][] ecBlocks = new byte[numBlocks][ecPerBlock];
        int[] gen = rsGeneratorPoly(ecPerBlock);
        for (int b = 0; b < numBlocks; b++) {
            System.arraycopy(dataCw, b * dataPerBlock, dataBlocks[b], 0, dataPerBlock);
            ecBlocks[b] = rsRemainder(dataBlocks[b], gen, ecPerBlock);
        }

        byte[] allCodewords = new byte[totalDataCw + numBlocks * ecPerBlock];
        int outIdx = 0;
        for (int i = 0; i < dataPerBlock; i++) {
            for (int b = 0; b < numBlocks; b++) {
                allCodewords[outIdx++] = dataBlocks[b][i];
            }
        }
        for (int i = 0; i < ecPerBlock; i++) {
            for (int b = 0; b < numBlocks; b++) {
                allCodewords[outIdx++] = ecBlocks[b][i];
            }
        }

        // 3. Draw function patterns & reserve format/version strips
        int size = 17 + 4 * version;
        boolean[][] baseModules = new boolean[size][size];
        boolean[][] isFunction = new boolean[size][size];
        drawFunctionPatterns(baseModules, isFunction, version, size);

        // 4. Place interleaved data + EC bits in zigzag columns
        drawCodewords(baseModules, isFunction, allCodewords, size);

        // 5. Evaluate all 8 ISO masks and pick the lowest penalty
        int bestMask = 0;
        int bestPenalty = Integer.MAX_VALUE;
        boolean[][] bestMatrix = null;

        for (int mask = 0; mask < 8; mask++) {
            boolean[][] candidate = copyMatrix(baseModules);
            applyMask(candidate, isFunction, mask, size);
            drawFormatBits(candidate, mask, size);
            int penalty = computeMaskPenalty(candidate, size);
            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                bestMask = mask;
                bestMatrix = candidate;
            }
        }

        if (bestMatrix == null) {
            bestMatrix = copyMatrix(baseModules);
            applyMask(bestMatrix, isFunction, bestMask, size);
            drawFormatBits(bestMatrix, bestMask, size);
        }
        return bestMatrix;
    }

    /**
     * Renders a crisp, scanner-ready QR {@link Bitmap} with a 4-module white quiet zone.
     * Returns {@code null} if {@code text} is empty or exceeds the maximum supported payload.
     */
    @Nullable
    public static Bitmap renderQrBitmap(@Nullable String text, int sizePx) {
        if (text == null || text.isEmpty()) return null;
        boolean[][] matrix;
        try {
            matrix = generateQrMatrix(text);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        int clampedSize = Math.max(128, Math.min(2048, sizePx));
        int dim = matrix.length;
        int quiet = 4;
        int totalModules = dim + 2 * quiet;
        int scale = Math.max(1, clampedSize / totalModules);
        int outSize = totalModules * scale;
        int offset = (clampedSize - outSize) / 2;

        int[] pixels = new int[clampedSize * clampedSize];
        java.util.Arrays.fill(pixels, 0xFFFFFFFF);

        for (int r = 0; r < dim; r++) {
            for (int c = 0; c < dim; c++) {
                if (!matrix[r][c]) continue;
                int startY = offset + (r + quiet) * scale;
                int startX = offset + (c + quiet) * scale;
                for (int dy = 0; dy < scale; dy++) {
                    int rowOffset = (startY + dy) * clampedSize + startX;
                    for (int dx = 0; dx < scale; dx++) {
                        pixels[rowOffset + dx] = 0xFF000000;
                    }
                }
            }
        }

        Bitmap bmp = Bitmap.createBitmap(clampedSize, clampedSize, Bitmap.Config.ARGB_8888);
        if (bmp != null) {
            bmp.setPixels(pixels, 0, clampedSize, 0, 0, clampedSize, clampedSize);
        }
        return bmp;
    }

    private static int writeBits(@NonNull byte[] dest, int bitPos, int value, int bitCount) {
        for (int i = bitCount - 1; i >= 0; i--) {
            if (((value >>> i) & 1) != 0) {
                dest[bitPos >>> 3] |= (byte) (1 << (7 - (bitPos & 7)));
            }
            bitPos++;
        }
        return bitPos;
    }

    private static int gfMul(int a, int b) {
        int res = 0;
        for (int i = 0; i < 8; i++) {
            if ((b & 1) != 0) res ^= a;
            boolean hi = (a & 0x80) != 0;
            a = (a << 1) & 0xFF;
            if (hi) a ^= 0x1D;
            b >>>= 1;
        }
        return res;
    }

    @NonNull
    private static int[] rsGeneratorPoly(int degree) {
        int[] poly = new int[]{1};
        int root = 1;
        for (int i = 0; i < degree; i++) {
            int[] next = new int[poly.length + 1];
            next[0] = poly[0];
            for (int j = 1; j < poly.length; j++) {
                next[j] = poly[j] ^ gfMul(poly[j - 1], root);
            }
            next[poly.length] = gfMul(poly[poly.length - 1], root);
            poly = next;
            root = gfMul(root, 2);
        }
        return poly;
    }

    @NonNull
    private static byte[] rsRemainder(@NonNull byte[] data, @NonNull int[] gen, int ecCount) {
        byte[] rem = new byte[ecCount];
        for (byte b : data) {
            int factor = (b & 0xFF) ^ (rem[0] & 0xFF);
            System.arraycopy(rem, 1, rem, 0, ecCount - 1);
            rem[ecCount - 1] = 0;
            for (int j = 0; j < ecCount; j++) {
                rem[j] = (byte) ((rem[j] & 0xFF) ^ gfMul(gen[j + 1], factor));
            }
        }
        return rem;
    }

    private static void drawFunctionPatterns(@NonNull boolean[][] m,
                                             @NonNull boolean[][] fn,
                                             int version,
                                             int size) {
        // Timing patterns
        for (int i = 0; i < size; i++) {
            boolean dark = (i % 2) == 0;
            setFn(m, fn, 6, i, dark);
            setFn(m, fn, i, 6, dark);
        }

        // 3 Finder patterns + 1-module white separators
        drawFinderPattern(m, fn, 3, 3, size);
        drawFinderPattern(m, fn, 3, size - 4, size);
        drawFinderPattern(m, fn, size - 4, 3, size);

        // Alignment patterns (V2+)
        int[] centers = QR_ALIGN_CENTERS[version];
        for (int cy : centers) {
            for (int cx : centers) {
                if ((cy <= 8 && cx <= 8)
                        || (cy <= 8 && cx >= size - 8)
                        || (cy >= size - 8 && cx <= 8)) {
                    continue;
                }
                drawAlignmentPattern(m, fn, cy, cx);
            }
        }

        // Reserve format info strips + fixed dark module
        for (int i = 0; i <= 8; i++) {
            if (i != 6) {
                setFn(m, fn, 8, i, false);
                setFn(m, fn, i, 8, false);
            }
        }
        for (int i = 0; i < 8; i++) {
            setFn(m, fn, 8, size - 1 - i, false);
        }
        for (int i = 0; i < 7; i++) {
            setFn(m, fn, size - 1 - i, 8, false);
        }
        setFn(m, fn, size - 8, 8, true);

        // Version info (V7+)
        if (version >= 7) {
            int rem = version;
            for (int i = 0; i < 12; i++) {
                rem = (rem << 1) ^ (((rem >>> 11) & 1) * 0x1F25);
            }
            int bits = (version << 12) | rem;
            for (int i = 0; i < 18; i++) {
                boolean dark = ((bits >>> i) & 1) != 0;
                int a = size - 11 + (i % 3);
                int b = i / 3;
                setFn(m, fn, a, b, dark);
                setFn(m, fn, b, a, dark);
            }
        }
    }

    private static void drawFinderPattern(@NonNull boolean[][] m,
                                          @NonNull boolean[][] fn,
                                          int cy,
                                          int cx,
                                          int size) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int y = cy + dy;
                int x = cx + dx;
                if (y < 0 || y >= size || x < 0 || x >= size) continue;
                int dist = Math.max(Math.abs(dy), Math.abs(dx));
                boolean dark = dist != 2 && dist != 4;
                setFn(m, fn, y, x, dark);
            }
        }
    }

    private static void drawAlignmentPattern(@NonNull boolean[][] m,
                                             @NonNull boolean[][] fn,
                                             int cy,
                                             int cx) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                int dist = Math.max(Math.abs(dy), Math.abs(dx));
                setFn(m, fn, cy + dy, cx + dx, dist != 1);
            }
        }
    }

    private static void setFn(@NonNull boolean[][] m,
                              @NonNull boolean[][] fn,
                              int r,
                              int c,
                              boolean dark) {
        m[r][c] = dark;
        fn[r][c] = true;
    }

    private static void drawCodewords(@NonNull boolean[][] m,
                                      @NonNull boolean[][] fn,
                                      @NonNull byte[] codewords,
                                      int size) {
        int bitIdx = 0;
        int totalBits = codewords.length * 8;
        boolean upward = true;

        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5; // skip vertical timing column
            for (int step = 0; step < size; step++) {
                int row = upward ? (size - 1 - step) : step;
                for (int j = 0; j < 2; j++) {
                    int col = right - j;
                    if (!fn[row][col]) {
                        boolean dark = false;
                        if (bitIdx < totalBits) {
                            dark = (((codewords[bitIdx >>> 3] & 0xFF) >>> (7 - (bitIdx & 7))) & 1) != 0;
                            bitIdx++;
                        }
                        m[row][col] = dark;
                    }
                }
            }
            upward = !upward;
        }
    }

    private static void applyMask(@NonNull boolean[][] m,
                                  @NonNull boolean[][] fn,
                                  int mask,
                                  int size) {
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                if (fn[r][c]) continue;
                boolean invert;
                switch (mask) {
                    case 0: invert = ((r + c) % 2) == 0; break;
                    case 1: invert = (r % 2) == 0; break;
                    case 2: invert = (c % 3) == 0; break;
                    case 3: invert = ((r + c) % 3) == 0; break;
                    case 4: invert = (((r / 2) + (c / 3)) % 2) == 0; break;
                    case 5: invert = (((r * c) % 2) + ((r * c) % 3)) == 0; break;
                    case 6: invert = ((((r * c) % 2) + ((r * c) % 3)) % 2) == 0; break;
                    case 7: invert = ((((r + c) % 2) + ((r * c) % 3)) % 2) == 0; break;
                    default: invert = false; break;
                }
                if (invert) m[r][c] = !m[r][c];
            }
        }
    }

    private static void drawFormatBits(@NonNull boolean[][] m, int mask, int size) {
        int data5 = (0b01 << 3) | (mask & 7); // ECC-L = 01
        int rem = data5;
        for (int i = 0; i < 10; i++) {
            rem = (rem << 1) ^ (((rem >>> 9) & 1) * 0x537);
        }
        int bits = ((data5 << 10) | rem) ^ 0x5412;

        // First copy (top-left)
        for (int i = 0; i <= 5; i++) m[i][8] = ((bits >>> i) & 1) != 0;
        m[7][8] = ((bits >>> 6) & 1) != 0;
        m[8][8] = ((bits >>> 7) & 1) != 0;
        m[8][7] = ((bits >>> 8) & 1) != 0;
        for (int i = 9; i < 15; i++) m[8][14 - i] = ((bits >>> i) & 1) != 0;

        // Second copy (top-right & bottom-left)
        for (int i = 0; i < 8; i++) m[8][size - 1 - i] = ((bits >>> i) & 1) != 0;
        for (int i = 8; i < 15; i++) m[size - 15 + i][8] = ((bits >>> i) & 1) != 0;
        m[size - 8][8] = true; // fixed dark module
    }

    private static int computeMaskPenalty(@NonNull boolean[][] m, int size) {
        int penalty = 0;
        // Rule 1: 5+ consecutive same-color modules in rows & columns
        for (int r = 0; r < size; r++) {
            int runLen = 1;
            for (int c = 1; c < size; c++) {
                if (m[r][c] == m[r][c - 1]) {
                    runLen++;
                    if (runLen == 5) penalty += 3;
                    else if (runLen > 5) penalty += 1;
                } else {
                    runLen = 1;
                }
            }
        }
        for (int c = 0; c < size; c++) {
            int runLen = 1;
            for (int r = 1; r < size; r++) {
                if (m[r][c] == m[r - 1][c]) {
                    runLen++;
                    if (runLen == 5) penalty += 3;
                    else if (runLen > 5) penalty += 1;
                } else {
                    runLen = 1;
                }
            }
        }
        // Rule 2: 2x2 blocks of same color
        for (int r = 0; r < size - 1; r++) {
            for (int c = 0; c < size - 1; c++) {
                boolean v = m[r][c];
                if (v == m[r][c + 1] && v == m[r + 1][c] && v == m[r + 1][c + 1]) {
                    penalty += 3;
                }
            }
        }
        // Rule 3: Finder-like 1:1:3:1:1 patterns with 4 light modules on either side
        for (int r = 0; r < size; r++) {
            for (int c = 0; c <= size - 11; c++) {
                if (matchesFinderLikeRow(m, r, c)) penalty += 40;
            }
        }
        for (int c = 0; c < size; c++) {
            for (int r = 0; r <= size - 11; r++) {
                if (matchesFinderLikeCol(m, r, c)) penalty += 40;
            }
        }
        // Rule 4: Dark module ratio balance
        int dark = 0;
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                if (m[r][c]) dark++;
            }
        }
        int total = size * size;
        int k = Math.abs(dark * 20 - total * 10) / total;
        penalty += k * 10;
        return penalty;
    }

    private static boolean matchesFinderLikeRow(@NonNull boolean[][] m, int r, int c) {
        boolean p1 = m[r][c] && !m[r][c + 1] && m[r][c + 2] && m[r][c + 3] && m[r][c + 4]
                && !m[r][c + 5] && m[r][c + 6] && !m[r][c + 7] && !m[r][c + 8] && !m[r][c + 9] && !m[r][c + 10];
        boolean p2 = !m[r][c] && !m[r][c + 1] && !m[r][c + 2] && !m[r][c + 3] && m[r][c + 4]
                && !m[r][c + 5] && m[r][c + 6] && m[r][c + 7] && m[r][c + 8] && !m[r][c + 9] && m[r][c + 10];
        return p1 || p2;
    }

    private static boolean matchesFinderLikeCol(@NonNull boolean[][] m, int r, int c) {
        boolean p1 = m[r][c] && !m[r + 1][c] && m[r + 2][c] && m[r + 3][c] && m[r + 4][c]
                && !m[r + 5][c] && m[r + 6][c] && !m[r + 7][c] && !m[r + 8][c] && !m[r + 9][c] && !m[r + 10][c];
        boolean p2 = !m[r][c] && !m[r + 1][c] && !m[r + 2][c] && !m[r + 3][c] && m[r + 4][c]
                && !m[r + 5][c] && m[r + 6][c] && m[r + 7][c] && m[r + 8][c] && !m[r + 9][c] && m[r + 10][c];
        return p1 || p2;
    }

    @NonNull
    private static boolean[][] copyMatrix(@NonNull boolean[][] src) {
        boolean[][] out = new boolean[src.length][];
        for (int i = 0; i < src.length; i++) {
            out[i] = src[i].clone();
        }
        return out;
    }
}
