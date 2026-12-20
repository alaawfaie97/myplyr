package com.myplyr.mobile;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.yausername.ffmpeg.FFmpeg;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.myplyr.mobile.i18n.T;

/**
 * يستخرج مسارات الترجمة النصية المدمجة (SRT/ASS/WebVTT) من ملفات الفيديو المحلية/المحمّلة
 * باستخدام {@code libffmpeg.so} المدمجة في التطبيق، تمهيداً لترجمتها الكاملة بالذكاء الاصطناعي.
 */
public final class EmbeddedSubtitleExtractor {

    private static final String TAG = "EmbeddedSubExtractor";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final Pattern INPUT_SUBTITLE_STREAM_PATTERN = Pattern.compile(
            "^\\s*Stream\\s+#0:\\d+(?:[^\\n]*?):\\s*Subtitle:\\s*([A-Za-z0-9_]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern INPUT_SUBTITLE_LANG_AND_CODEC_PATTERN = Pattern.compile(
            "^\\s*Stream\\s+#0:\\d+(?:\\[[^\\]]*\\])?(?:\\(([^)]*)\\))?\\s*:\\s*Subtitle:\\s*([A-Za-z0-9_]+)",
            Pattern.CASE_INSENSITIVE);

    public interface Callback {
        void onSuccess(@NonNull File srtFile);

        void onError(@NonNull String message);

        default void onCancelled() {
        }
    }

    public static final class ExtractionTask {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final AtomicBoolean terminalNotified = new AtomicBoolean(false);
        private final AtomicReference<Process> activeProcess = new AtomicReference<>();
        private volatile Callback callback;

        void setCallback(@Nullable Callback cb) {
            this.callback = cb;
        }

        void attachProcess(@Nullable Process p) {
            activeProcess.set(p);
            if (cancelled.get() && p != null) {
                destroyProcess(p);
            }
        }

        void clearProcess() {
            activeProcess.set(null);
        }

        public boolean isCancelled() {
            return cancelled.get();
        }

        boolean markTerminal() {
            return terminalNotified.compareAndSet(false, true);
        }

        public void cancel() {
            if (cancelled.compareAndSet(false, true)) {
                Process p = activeProcess.getAndSet(null);
                if (p != null) {
                    destroyProcess(p);
                }
                notifyCancelledOnce();
            }
        }

        void notifyCancelledOnce() {
            if (markTerminal() && callback != null) {
                Callback cb = callback;
                postMain(cb::onCancelled);
            }
        }

        private static void destroyProcess(@NonNull Process p) {
            try {
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    p.destroyForcibly();
                } else {
                    p.destroy();
                }
            } catch (Throwable ignored) {
                try {
                    p.destroy();
                } catch (Throwable ignored2) {
                }
            }
        }
    }

    private EmbeddedSubtitleExtractor() {
    }

    // =========================================================================
    // دوال مساعدة نقية (قابلة للاختبار)
    // =========================================================================

    public static boolean isBitmapSubtitleMime(@Nullable String mime) {
        if (mime == null || mime.trim().isEmpty()) return false;
        String lower = mime.trim().toLowerCase(Locale.US);
        return lower.contains("pgs")
                || lower.contains("hdmv")
                || lower.contains("dvd_sub")
                || lower.contains("vobsub")
                || lower.contains("dvbsubs");
    }

    /** يتحقق مما إذا كان اسم ترميز FFmpeg لمسار الترجمة نصياً قابلاً للتحويل إلى SRT / mov_text. */
    public static boolean isTranscodableTextSubtitleCodec(@Nullable String ffmpegCodec) {
        if (ffmpegCodec == null || ffmpegCodec.trim().isEmpty()) return false;
        String c = ffmpegCodec.trim().toLowerCase(Locale.US);
        switch (c) {
            case "subrip":
            case "srt":
            case "ass":
            case "ssa":
            case "webvtt":
            case "vtt":
            case "mov_text":
            case "text":
            case "utf8":
            case "jacosub":
            case "microdvd":
            case "mpl2":
            case "pjs":
            case "realtext":
            case "sami":
            case "subviewer":
            case "subviewer1":
            case "vplayer":
            case "stl":
            case "ttml":
                return true;
            default:
                return false;
        }
    }

    /**
     * يستخرج أرقام مسارات الترجمة النصية (0:s:&lt;idx&gt;) من مخرجات فحص FFmpeg للمدخل الأول (#0)،
     * متجاهلاً مسارات الصور (PGS / VobSub / DVB) ومخرجات Output #0.
     */
    @NonNull
    public static List<Integer> parseTextSubtitleStreamOrdinals(@Nullable List<String> ffmpegLines) {
        List<Integer> textOrdinals = new ArrayList<>();
        if (ffmpegLines == null || ffmpegLines.isEmpty()) return textOrdinals;
        int subtitleOrdinal = 0;
        for (String line : ffmpegLines) {
            if (line == null) continue;
            String trimmed = line.trim();
            if (trimmed.startsWith("Output #")
                    || trimmed.startsWith("Stream mapping:")
                    || trimmed.startsWith("Input #1")) {
                break;
            }
            Matcher m = INPUT_SUBTITLE_STREAM_PATTERN.matcher(line);
            if (m.find()) {
                String codec = m.group(1);
                if (isTranscodableTextSubtitleCodec(codec)) {
                    textOrdinals.add(subtitleOrdinal);
                }
                subtitleOrdinal++;
            }
        }
        return textOrdinals;
    }

    /**
     * يختار أول مسار ترجمة نصي عربي ({@code ar}/{@code ara}/{@code arb}) من مخرجات FFmpeg،
     * وإلا أول مسار نصي متاح متجاهلاً مسارات الصور (PGS/VobSub/DVB).
     */
    public static int resolvePreferredArabicOrFirstTextStreamOrdinal(@Nullable List<String> ffmpegLines) {
        if (ffmpegLines == null || ffmpegLines.isEmpty()) return -1;
        int subtitleOrdinal = 0;
        int firstTextOrdinal = -1;
        for (String line : ffmpegLines) {
            if (line == null) continue;
            String trimmed = line.trim();
            if (trimmed.startsWith("Output #")
                    || trimmed.startsWith("Stream mapping:")
                    || trimmed.startsWith("Input #1")) {
                break;
            }
            Matcher m = INPUT_SUBTITLE_LANG_AND_CODEC_PATTERN.matcher(line);
            if (m.find()) {
                String lang = m.group(1) != null ? m.group(1).trim().toLowerCase(Locale.US) : "";
                String codec = m.group(2);
                if (isTranscodableTextSubtitleCodec(codec)) {
                    if ("ar".equals(lang) || "ara".equals(lang) || "arb".equals(lang) || lang.startsWith("ar-")) {
                        return subtitleOrdinal;
                    }
                    if (firstTextOrdinal < 0) {
                        firstTextOrdinal = subtitleOrdinal;
                    }
                }
                subtitleOrdinal++;
            }
        }
        return firstTextOrdinal;
    }

    /**
     * يحسب رقم مسار الترجمة النصي البديل إذا فشل المسار المطلوب (مثلاً بعد ضغط الفيديو وحذف مسار PGS
     * حيث ينزاح المسار النصي من {@code 0:s:1} إلى {@code 0:s:0}).
     */
    public static int resolveFallbackTextStreamOrdinal(@Nullable List<String> ffmpegLines, int failedOrdinal) {
        List<Integer> textOrdinals = parseTextSubtitleStreamOrdinals(ffmpegLines);
        for (Integer cand : textOrdinals) {
            if (cand != null && cand >= 0 && cand != failedOrdinal) {
                return cand;
            }
        }
        if (textOrdinals.isEmpty() && failedOrdinal > 0) {
            return 0;
        }
        return -1;
    }

    public static boolean isLocalMediaUrl(@Nullable String url) {
        if (url == null) return false;
        String t = url.trim();
        if (t.isEmpty()) return false;
        String lower = t.toLowerCase(Locale.US);
        if (lower.startsWith("http://")
                || lower.startsWith("https://")
                || lower.startsWith("rtmp://")
                || lower.startsWith("rtsp://")
                || lower.startsWith("content://")) {
            return false;
        }
        return lower.startsWith("file:/") || t.startsWith("/");
    }

    public static boolean isContentMediaUri(@Nullable String url) {
        if (url == null) return false;
        return url.trim().toLowerCase(Locale.US).startsWith("content://");
    }

    /**
     * يتحقق مما إذا كان المصدر يدعم استخراج الترجمة المدمجة عبر FFmpeg (سواء كان ملفاً محلياً،
     * أو معرف MediaStore/SAF بصيغة {@code content://}، أو رابط حلقة/فيلم VOD عبر HTTP/HTTPS، باستثناء البث الحي المباشر).
     */
    public static boolean isExtractableMediaUrl(@Nullable String url, boolean isLiveStream) {
        if (isLiveStream || url == null) return false;
        String t = url.trim();
        if (t.isEmpty()) return false;
        if (isLocalMediaUrl(t) || isContentMediaUri(t)) return true;
        String lower = t.toLowerCase(Locale.US);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    @NonNull
    public static List<String> buildExtractUrlCommand(@NonNull File ffmpegBin,
                                                      @NonNull String inputUrl,
                                                      @Nullable Map<String, String> httpHeaders,
                                                      int subtitleStreamIndex,
                                                      @NonNull File outputSrt) {
        int safeIdx = Math.max(0, subtitleStreamIndex);
        List<String> cmd = new ArrayList<>();
        cmd.add(ffmpegBin.getAbsolutePath());
        cmd.add("-y");
        String lower = inputUrl.trim().toLowerCase(Locale.US);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            cmd.add("-reconnect");
            cmd.add("1");
            cmd.add("-reconnect_streamed");
            cmd.add("1");
            cmd.add("-reconnect_delay_max");
            cmd.add("5");
            if (httpHeaders != null && !httpHeaders.isEmpty()) {
                StringBuilder hb = new StringBuilder();
                for (Map.Entry<String, String> e : httpHeaders.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null && !e.getKey().trim().isEmpty()) {
                        hb.append(e.getKey().trim()).append(": ")
                                .append(e.getValue().replace("\r", "").replace("\n", ""))
                                .append("\r\n");
                    }
                }
                if (hb.length() > 0) {
                    cmd.add("-headers");
                    cmd.add(hb.toString());
                }
            }
        }
        cmd.add("-i");
        cmd.add(inputUrl.trim());
        cmd.add("-vn");
        cmd.add("-an");
        cmd.add("-map");
        cmd.add("0:s:" + safeIdx);
        cmd.add("-c:s");
        cmd.add("srt");
        cmd.add(outputSrt.getAbsolutePath());
        return cmd;
    }

    @Nullable
    public static File resolveLocalMediaFile(@Nullable String url) {
        if (!isLocalMediaUrl(url)) return null;
        String raw = url.trim();
        try {
            if (raw.startsWith("/")) {
                File f = new File(raw);
                return (f.exists() && f.isFile()) ? f : null;
            }
            if (raw.toLowerCase(Locale.US).startsWith("file:/")) {
                try {
                    File f = new File(URI.create(raw));
                    if (f.exists() && f.isFile()) return f;
                } catch (Throwable ignored) {
                }
                String pathPart = raw.toLowerCase(Locale.US).startsWith("file://")
                        ? raw.substring("file://".length())
                        : raw.substring("file:".length());
                try {
                    pathPart = URLDecoder.decode(pathPart, "UTF-8");
                } catch (Throwable ignored) {
                }
                File f = new File(pathPart);
                if (f.exists() && f.isFile()) return f;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Nullable
    public static File resolveLocalMediaFile(@Nullable Context ctx,
                                             @Nullable String url,
                                             @Nullable String explicitLocalPath) {
        if (explicitLocalPath != null && !explicitLocalPath.trim().isEmpty()) {
            try {
                File exp = new File(explicitLocalPath.trim());
                if (exp.exists() && exp.isFile() && exp.canRead()) {
                    return exp;
                }
            } catch (Throwable ignored) {
            }
        }
        File direct = resolveLocalMediaFile(url);
        if (direct != null) {
            return direct;
        }
        if (ctx == null || !isContentMediaUri(url)) {
            return null;
        }
        try {
            Uri uri = Uri.parse(url.trim());
            try (Cursor cursor = ctx.getContentResolver().query(
                    uri, new String[]{MediaStore.MediaColumns.DATA}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int col = cursor.getColumnIndex(MediaStore.MediaColumns.DATA);
                    if (col >= 0) {
                        String dataPath = cursor.getString(col);
                        if (dataPath != null && !dataPath.trim().isEmpty()) {
                            File f = new File(dataPath.trim());
                            if (f.exists() && f.isFile() && f.canRead()) {
                                return f;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            if (DocumentsContract.isDocumentUri(ctx, uri)
                    && "com.android.externalstorage.documents".equals(uri.getAuthority())) {
                String docId = DocumentsContract.getDocumentId(uri);
                if (docId != null && docId.startsWith("primary:")) {
                    String rel = docId.substring("primary:".length());
                    File extRoot = Environment.getExternalStorageDirectory();
                    if (extRoot != null && !rel.isEmpty()) {
                        File f = new File(extRoot, rel);
                        if (f.exists() && f.isFile() && f.canRead()) {
                            return f;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Nullable
    public static File stageContentUriToTempVideo(@NonNull Context ctx,
                                                  @NonNull String contentUrl,
                                                  @Nullable String fallbackDisplayName,
                                                  @Nullable java.util.function.BooleanSupplier cancelledCheck) {
        if (!isContentMediaUri(contentUrl)) return null;
        Context a = ctx.getApplicationContext();
        Context app = a != null ? a : ctx;
        File staged = null;
        try {
            Uri uri = Uri.parse(contentUrl.trim());
            String displayName = null;
            try (Cursor c = app.getContentResolver().query(
                    uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0) displayName = c.getString(idx);
                }
            } catch (Throwable ignored) {
            }
            if (displayName == null || displayName.trim().isEmpty()) {
                displayName = fallbackDisplayName;
            }
            String safeBase = inferCleanStageFileName(displayName, uri);
            File stageDir = new File(app.getCacheDir(), "subs_stage");
            if (!stageDir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                stageDir.mkdirs();
            }
            staged = new File(stageDir, safeBase);
            deleteQuietly(staged);
            try (InputStream in = app.getContentResolver().openInputStream(uri);
                 FileOutputStream fos = new FileOutputStream(staged, false)) {
                if (in == null) {
                    deleteQuietly(staged);
                    return null;
                }
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (cancelledCheck != null && cancelledCheck.getAsBoolean()) {
                        deleteQuietly(staged);
                        return null;
                    }
                    if (n > 0) fos.write(buf, 0, n);
                }
                fos.flush();
            }
            return (staged.exists() && staged.length() > 0L) ? staged : null;
        } catch (Throwable t) {
            Log.w(TAG, "stageContentUriToTempVideo failed: " + t.getMessage());
            deleteQuietly(staged);
            return null;
        }
    }

    @NonNull
    static String inferCleanStageFileName(@Nullable String displayName, @Nullable Uri uri) {
        String candidate = (displayName != null && !displayName.trim().isEmpty())
                ? displayName.trim()
                : (uri != null ? uri.getLastPathSegment() : null);
        if (candidate == null || candidate.trim().isEmpty()) {
            candidate = "episode.mp4";
        }
        String sanitized = candidate.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        String lower = sanitized.toLowerCase(Locale.US);
        boolean hasSupportedExt = lower.endsWith(".mp4")
                || lower.endsWith(".mkv")
                || lower.endsWith(".m4v")
                || lower.endsWith(".mov")
                || lower.endsWith(".ts");
        if (!hasSupportedExt) {
            sanitized = sanitized + ".mp4";
        }
        return sanitized;
    }

    @NonNull
    public static List<String> buildExtractCommand(@NonNull File ffmpegBin,
                                                   @NonNull File inputVideo,
                                                   int subtitleStreamIndex,
                                                   @NonNull File outputSrt) {
        int safeIdx = Math.max(0, subtitleStreamIndex);
        List<String> cmd = new ArrayList<>();
        cmd.add(ffmpegBin.getAbsolutePath());
        cmd.add("-y");
        cmd.add("-i");
        cmd.add(inputVideo.getAbsolutePath());
        cmd.add("-vn");
        cmd.add("-an");
        cmd.add("-map");
        cmd.add("0:s:" + safeIdx);
        cmd.add("-c:s");
        cmd.add("srt");
        cmd.add(outputSrt.getAbsolutePath());
        return cmd;
    }

    // =========================================================================
    // التنفيذ
    // =========================================================================

    @NonNull
    public static ExtractionTask extractToSrt(@NonNull Context ctx,
                                              @NonNull File inputVideo,
                                              int subtitleStreamIndex,
                                              @NonNull File outputSrt,
                                              @NonNull Callback cb) {
        ExtractionTask task = new ExtractionTask();
        task.setCallback(cb);

        if (!inputVideo.exists() || !inputVideo.isFile()) {
            notifyError(task, cb, T.tr("ملف الفيديو المحلي غير موجود", "Local video file not found"));
            return task;
        }

        Context a = ctx.getApplicationContext();
        final Context app = a != null ? a : ctx;

        EXECUTOR.execute(() -> {
            if (task.isCancelled()) {
                task.notifyCancelledOnce();
                return;
            }
            try {
                try {
                    FFmpeg.getInstance().init(app);
                } catch (Throwable t) {
                    Log.w(TAG, "FFmpeg init warning: " + t.getMessage());
                }

                String nativeDir = app.getApplicationInfo().nativeLibraryDir;
                if (nativeDir == null) {
                    notifyError(task, cb, T.tr("مكتبة FFmpeg غير متاحة", "FFmpeg library unavailable"));
                    return;
                }
                File ffmpegBin = new File(nativeDir, "libffmpeg.so");
                if (!ffmpegBin.exists()) {
                    notifyError(task, cb, T.tr("مكتبة FFmpeg غير متوفرة للاستخراج", "FFmpeg library not available for extraction"));
                    return;
                }

                File parent = outputSrt.getParentFile();
                if (parent != null && !parent.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    parent.mkdirs();
                }

                int requestedIdx = Math.max(0, subtitleStreamIndex);
                List<String> probeLines = new ArrayList<>();
                boolean ok = runFfmpegExtract(app, ffmpegBin, inputVideo, requestedIdx, outputSrt, task, probeLines);
                if (!ok && !task.isCancelled()) {
                    int fallbackIdx = resolveFallbackTextStreamOrdinal(probeLines, requestedIdx);
                    if (fallbackIdx >= 0) {
                        Log.i(TAG, "Retrying extraction with text stream index " + fallbackIdx
                                + " after failure on 0:s:" + requestedIdx);
                        ok = runFfmpegExtract(app, ffmpegBin, inputVideo, fallbackIdx, outputSrt, task, null);
                    }
                }

                if (task.isCancelled()) {
                    deleteQuietly(outputSrt);
                    task.notifyCancelledOnce();
                    return;
                }

                if (ok && outputSrt.exists() && outputSrt.length() > 10L) {
                    if (task.markTerminal()) {
                        postMain(() -> cb.onSuccess(outputSrt));
                    }
                } else {
                    deleteQuietly(outputSrt);
                    notifyError(task, cb, T.tr("تعذر استخراج مسار نصي للترجمة من هذا الملف", "Couldn't extract a text subtitle track from this file"));
                }
            } catch (Throwable t) {
                Log.e(TAG, "extractToSrt failed: " + t.getMessage(), t);
                deleteQuietly(outputSrt);
                if (task.isCancelled()) {
                    task.notifyCancelledOnce();
                } else {
                    notifyError(task, cb, T.tr("تعذر استخراج الترجمة: ", "Couldn't extract the subtitle: ") + t.getMessage());
                }
            }
        });
        return task;
    }

    @NonNull
    public static ExtractionTask extractFromMediaUrlToSrt(@NonNull Context ctx,
                                                          @Nullable String mediaUrl,
                                                          @Nullable Map<String, String> httpHeaders,
                                                          int subtitleStreamIndex,
                                                          @NonNull File outputSrt,
                                                          @NonNull Callback cb) {
        File localFile = resolveLocalMediaFile(ctx, mediaUrl, null);
        if (localFile != null) {
            return extractToSrt(ctx, localFile, subtitleStreamIndex, outputSrt, cb);
        }
        ExtractionTask task = new ExtractionTask();
        task.setCallback(cb);
        if (!isExtractableMediaUrl(mediaUrl, false)) {
            notifyError(task, cb, T.tr("هذا الرابط لا يدعم استخراج الترجمة المدمجة", "This link doesn't support embedded subtitle extraction"));
            return task;
        }

        final String cleanUrl = mediaUrl.trim();
        Context a = ctx.getApplicationContext();
        final Context app = a != null ? a : ctx;

        EXECUTOR.execute(() -> {
            if (task.isCancelled()) {
                task.notifyCancelledOnce();
                return;
            }
            File stagedContentVideo = null;
            try {
                try {
                    FFmpeg.getInstance().init(app);
                } catch (Throwable t) {
                    Log.w(TAG, "FFmpeg init warning: " + t.getMessage());
                }

                String nativeDir = app.getApplicationInfo().nativeLibraryDir;
                if (nativeDir == null) {
                    notifyError(task, cb, T.tr("مكتبة FFmpeg غير متاحة", "FFmpeg library unavailable"));
                    return;
                }
                File ffmpegBin = new File(nativeDir, "libffmpeg.so");
                if (!ffmpegBin.exists()) {
                    notifyError(task, cb, T.tr("مكتبة FFmpeg غير متوفرة للاستخراج", "FFmpeg library not available for extraction"));
                    return;
                }

                File parent = outputSrt.getParentFile();
                if (parent != null && !parent.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    parent.mkdirs();
                }

                int requestedIdx = Math.max(0, subtitleStreamIndex);
                List<String> probeLines = new ArrayList<>();
                boolean ok;
                if (isContentMediaUri(cleanUrl)) {
                    stagedContentVideo = stageContentUriToTempVideo(app, cleanUrl, null, task::isCancelled);
                    if (task.isCancelled()) {
                        deleteQuietly(outputSrt);
                        task.notifyCancelledOnce();
                        return;
                    }
                    if (stagedContentVideo == null || !stagedContentVideo.exists()) {
                        notifyError(task, cb, T.tr("تعذر فتح ملف الفيديو المحلي للاستخراج", "Couldn't open the local video file for extraction"));
                        return;
                    }
                    ok = runFfmpegExtract(app, ffmpegBin, stagedContentVideo, requestedIdx, outputSrt, task, probeLines);
                    if (!ok && !task.isCancelled()) {
                        int fallbackIdx = resolveFallbackTextStreamOrdinal(probeLines, requestedIdx);
                        if (fallbackIdx >= 0) {
                            ok = runFfmpegExtract(app, ffmpegBin, stagedContentVideo, fallbackIdx, outputSrt, task, null);
                        }
                    }
                } else {
                    ok = runFfmpegExtractCmd(app,
                            buildExtractUrlCommand(ffmpegBin, cleanUrl, httpHeaders, requestedIdx, outputSrt),
                            outputSrt, task, probeLines);
                    if (!ok && !task.isCancelled()) {
                        int fallbackIdx = resolveFallbackTextStreamOrdinal(probeLines, requestedIdx);
                        if (fallbackIdx >= 0) {
                            ok = runFfmpegExtractCmd(app,
                                    buildExtractUrlCommand(ffmpegBin, cleanUrl, httpHeaders, fallbackIdx, outputSrt),
                                    outputSrt, task, null);
                        }
                    }
                }

                if (task.isCancelled()) {
                    deleteQuietly(outputSrt);
                    task.notifyCancelledOnce();
                    return;
                }

                if (ok && outputSrt.exists() && outputSrt.length() > 10L) {
                    if (task.markTerminal()) {
                        postMain(() -> cb.onSuccess(outputSrt));
                    }
                } else {
                    deleteQuietly(outputSrt);
                    notifyError(task, cb, T.tr("تعذر استخراج مسار الترجمة المدمج من البث", "Couldn't extract the embedded subtitle track from the stream"));
                }
            } catch (Throwable t) {
                Log.e(TAG, "extractFromMediaUrlToSrt failed: " + t.getMessage(), t);
                deleteQuietly(outputSrt);
                if (task.isCancelled()) {
                    task.notifyCancelledOnce();
                } else {
                    notifyError(task, cb, T.tr("تعذر استخراج الترجمة: ", "Couldn't extract the subtitle: ") + t.getMessage());
                }
            } finally {
                deleteQuietly(stagedContentVideo);
            }
        });
        return task;
    }

    /**
     * يفحص مسارات الترجمة في ملف الفيديو عبر FFmpeg ويعيد رقم المسار العربي أو أول مسار نصي، أو -1.
     */
    public static int probePreferredSubtitleOrdinalSync(@NonNull Context ctx,
                                                        @NonNull File inputVideo,
                                                        @Nullable AtomicReference<Process> activeProcessRef,
                                                        @Nullable java.util.function.BooleanSupplier cancelledCheck) {
        if (!inputVideo.exists() || !inputVideo.isFile()) {
            return -1;
        }
        Context a = ctx.getApplicationContext();
        Context app = a != null ? a : ctx;
        Process proc = null;
        try {
            try {
                FFmpeg.getInstance().init(app);
            } catch (Throwable ignored) {
            }
            String nativeDir = app.getApplicationInfo().nativeLibraryDir;
            File ffmpegBin = nativeDir != null ? new File(nativeDir, "libffmpeg.so") : null;
            if (ffmpegBin == null || !ffmpegBin.exists()) {
                return -1;
            }
            List<String> cmd = new ArrayList<>(4);
            cmd.add(ffmpegBin.getAbsolutePath());
            cmd.add("-hide_banner");
            cmd.add("-i");
            cmd.add(inputVideo.getAbsolutePath());
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            configureFfmpegLibraryPath(app, pb);
            proc = pb.start();
            if (activeProcessRef != null) {
                activeProcessRef.set(proc);
            }
            List<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (lines.size() < 250) {
                        lines.add(line);
                    }
                    if (cancelledCheck != null && cancelledCheck.getAsBoolean()) {
                        break;
                    }
                }
            }
            proc.waitFor();
            if (cancelledCheck != null && cancelledCheck.getAsBoolean()) {
                return -1;
            }
            return resolvePreferredArabicOrFirstTextStreamOrdinal(lines);
        } catch (Throwable t) {
            Log.w(TAG, "probePreferredSubtitleOrdinalSync failed: " + t.getMessage());
            return -1;
        } finally {
            if (activeProcessRef != null && proc != null) {
                activeProcessRef.compareAndSet(proc, null);
            }
            if (proc != null) {
                ExtractionTask.destroyProcess(proc);
            }
        }
    }

    /**
     * استخراج متزامن لمسار الترجمة النصي المدمج (يُستخدم في {@link DownloadService})
     * مع بديل تلقائي لـ {@link #resolveFallbackTextStreamOrdinal} إذا تغيّر ترتيب المسارات بعد الضغط.
     */
    public static boolean extractToSrtSync(@NonNull Context ctx,
                                           @NonNull File inputVideo,
                                           int subtitleStreamIndex,
                                           @NonNull File outputSrt,
                                           @Nullable AtomicReference<Process> activeProcessRef,
                                           @Nullable java.util.function.BooleanSupplier cancelledCheck) {
        if (!inputVideo.exists() || !inputVideo.isFile()) {
            return false;
        }
        Context a = ctx.getApplicationContext();
        Context app = a != null ? a : ctx;
        try {
            try {
                FFmpeg.getInstance().init(app);
            } catch (Throwable ignored) {
            }
            String nativeDir = app.getApplicationInfo().nativeLibraryDir;
            File ffmpegBin = nativeDir != null ? new File(nativeDir, "libffmpeg.so") : null;
            if (ffmpegBin == null || !ffmpegBin.exists()) {
                return false;
            }
            File parent = outputSrt.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            int requestedIdx = subtitleStreamIndex;
            if (requestedIdx < 0) {
                int probed = probePreferredSubtitleOrdinalSync(app, inputVideo, activeProcessRef, cancelledCheck);
                if (cancelledCheck != null && cancelledCheck.getAsBoolean()) {
                    deleteQuietly(outputSrt);
                    return false;
                }
                requestedIdx = probed >= 0 ? probed : 0;
            }
            List<String> probeLines = new ArrayList<>();
            boolean ok = runSyncExtractPass(app, ffmpegBin, inputVideo, requestedIdx, outputSrt,
                    activeProcessRef, cancelledCheck, probeLines);
            boolean isCanc = cancelledCheck != null && cancelledCheck.getAsBoolean();
            if (!ok && !isCanc) {
                int fallbackIdx = resolveFallbackTextStreamOrdinal(probeLines, requestedIdx);
                if (fallbackIdx >= 0) {
                    Log.i(TAG, "extractToSrtSync retrying with text stream index " + fallbackIdx
                            + " after failure on 0:s:" + requestedIdx);
                    ok = runSyncExtractPass(app, ffmpegBin, inputVideo, fallbackIdx, outputSrt,
                            activeProcessRef, cancelledCheck, null);
                }
            }
            if (cancelledCheck != null && cancelledCheck.getAsBoolean()) {
                deleteQuietly(outputSrt);
                return false;
            }
            if (ok && outputSrt.exists() && outputSrt.length() > 10L) {
                return true;
            }
            deleteQuietly(outputSrt);
            return false;
        } catch (Throwable t) {
            Log.w(TAG, "extractToSrtSync failed: " + t.getMessage());
            deleteQuietly(outputSrt);
            return false;
        }
    }

    private static void configureFfmpegLibraryPath(@NonNull Context app, @NonNull ProcessBuilder pb) {
        File ytdlBase = new File(app.getNoBackupFilesDir(), "youtubedl-android");
        File ffmpegLib = new File(ytdlBase, "packages/ffmpeg/usr/lib");
        File pythonLib = new File(ytdlBase, "packages/python/usr/lib");
        Map<String, String> env = pb.environment();
        String existingLd = env.get("LD_LIBRARY_PATH");
        String ld = ffmpegLib.getAbsolutePath() + ":" + pythonLib.getAbsolutePath();
        if (existingLd != null && !existingLd.isEmpty()) {
            ld = ld + ":" + existingLd;
        }
        env.put("LD_LIBRARY_PATH", ld);
    }

    private static boolean runSyncExtractPass(@NonNull Context app,
                                              @NonNull File ffmpegBin,
                                              @NonNull File inputVideo,
                                              int streamIdx,
                                              @NonNull File outputSrt,
                                              @Nullable AtomicReference<Process> activeProcessRef,
                                              @Nullable java.util.function.BooleanSupplier cancelledCheck,
                                              @Nullable List<String> capturedHeaderLines) throws Exception {
        deleteQuietly(outputSrt);
        ProcessBuilder pb = new ProcessBuilder(buildExtractCommand(ffmpegBin, inputVideo, streamIdx, outputSrt));
        pb.redirectErrorStream(true);
        configureFfmpegLibraryPath(app, pb);

        Process proc = pb.start();
        if (activeProcessRef != null) {
            activeProcessRef.set(proc);
        }
        try {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (capturedHeaderLines != null && capturedHeaderLines.size() < 250) {
                        capturedHeaderLines.add(line);
                    }
                    if (cancelledCheck != null && cancelledCheck.getAsBoolean()) {
                        break;
                    }
                }
            }
            int exitCode = proc.waitFor();
            return exitCode == 0 && outputSrt.exists() && outputSrt.length() > 10L;
        } finally {
            if (activeProcessRef != null) {
                activeProcessRef.compareAndSet(proc, null);
            }
            ExtractionTask.destroyProcess(proc);
        }
    }

    private static boolean runFfmpegExtract(Context app,
                                            File ffmpegBin,
                                            File inputVideo,
                                            int streamIdx,
                                            File outputSrt,
                                            ExtractionTask task,
                                            @Nullable List<String> capturedHeaderLines) throws Exception {
        return runFfmpegExtractCmd(app,
                buildExtractCommand(ffmpegBin, inputVideo, streamIdx, outputSrt),
                outputSrt, task, capturedHeaderLines);
    }

    private static boolean runFfmpegExtractCmd(Context app,
                                               List<String> cmd,
                                               File outputSrt,
                                               ExtractionTask task,
                                               @Nullable List<String> capturedHeaderLines) throws Exception {
        deleteQuietly(outputSrt);
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        configureFfmpegLibraryPath(app, pb);

        Process proc = pb.start();
        task.attachProcess(proc);
        try {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (capturedHeaderLines != null && capturedHeaderLines.size() < 250) {
                        capturedHeaderLines.add(line);
                    }
                    if (task.isCancelled()) {
                        break;
                    }
                }
            }
            int exitCode = proc.waitFor();
            return exitCode == 0 && outputSrt.exists() && outputSrt.length() > 10L;
        } finally {
            task.clearProcess();
            ExtractionTask.destroyProcess(proc);
        }
    }

    private static void deleteQuietly(@Nullable File f) {
        if (f != null && f.exists()) {
            try {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void notifyError(ExtractionTask task, Callback cb, String message) {
        if (!task.isCancelled() && task.markTerminal()) {
            postMain(() -> cb.onError(message));
        }
    }

    private static void postMain(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
        } else {
            MAIN_HANDLER.post(r);
        }
    }
}
