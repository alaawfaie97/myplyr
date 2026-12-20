package com.myplyr.mobile;

import android.content.Context;
import android.util.Log;

import androidx.annotation.Nullable;

import com.yausername.ffmpeg.FFmpeg;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compresses large downloaded videos (e.g. 2-3 GB 1080p/high-bitrate IPTV MKV/MP4)
 * down to 720p/480p/360p MP4 using the bundled {@code libffmpeg.so} ({@code libx264}).
 */
public final class VideoCompressor {

    private static final String TAG = "VideoCompressor";

    public interface ProgressListener {
        void onProgress(int percent);
    }

    private static final Pattern TIME_PATTERN = Pattern.compile(
            "time=(\\d+):(\\d{2}):(\\d{2}(?:\\.\\d+)?)"
    );

    private VideoCompressor() {
    }

    public static long maxAllowedBitrateForTarget(int targetHeight) {
        if (targetHeight <= 360) return 900_000L;
        if (targetHeight <= 480) return 1_600_000L;
        if (targetHeight <= 720) return 2_800_000L;
        return 4_500_000L;
    }

    public static boolean shouldCompress(int videoHeight, long fileSizeBytes, long durationMs, int targetHeight) {
        if (targetHeight <= 0) return false;
        if (videoHeight > targetHeight) return true;
        if (durationMs > 5000L && fileSizeBytes > 0L) {
            long avgBitrateBps = (fileSizeBytes * 8000L) / durationMs;
            return avgBitrateBps > maxAllowedBitrateForTarget(targetHeight);
        }
        return false;
    }

    public static List<String> buildCommand(File ffmpegBin, File input, File output, int targetHeight) {
        return buildCommand(ffmpegBin, input, output, targetHeight, true);
    }

    public static List<String> buildCommand(File ffmpegBin,
                                            File input,
                                            File output,
                                            int targetHeight,
                                            boolean includeSubtitles) {
        return buildCommand(ffmpegBin, input, output, targetHeight, includeSubtitles, null);
    }

    public static List<String> buildCommand(File ffmpegBin,
                                            File input,
                                            File output,
                                            int targetHeight,
                                            boolean includeSubtitles,
                                            @Nullable List<Integer> explicitSubtitleOrdinals) {
        int h = targetHeight <= 360 ? 360 : (targetHeight <= 480 ? 480 : 720);
        String crf;
        String maxrate;
        String bufsize;
        String audioBitrate;
        if (h == 360) {
            crf = "30";
            maxrate = "650k";
            bufsize = "1300k";
            audioBitrate = "64k";
        } else if (h == 480) {
            crf = "28";
            maxrate = "1100k";
            bufsize = "2200k";
            audioBitrate = "96k";
        } else {
            crf = "26";
            maxrate = "1800k";
            bufsize = "3600k";
            audioBitrate = "128k";
        }

        boolean mapExplicitSubs = includeSubtitles
                && explicitSubtitleOrdinals != null
                && !explicitSubtitleOrdinals.isEmpty();

        List<String> cmd = new ArrayList<>();
        cmd.add(ffmpegBin.getAbsolutePath());
        cmd.add("-y");
        cmd.add("-i");
        cmd.add(input.getAbsolutePath());
        cmd.add("-map");
        cmd.add("0:v:0");
        cmd.add("-map");
        cmd.add("0:a?");
        if (mapExplicitSubs) {
            for (Integer ord : explicitSubtitleOrdinals) {
                if (ord != null && ord >= 0) {
                    cmd.add("-map");
                    cmd.add("0:s:" + ord);
                }
            }
        } else if (includeSubtitles) {
            cmd.add("-map");
            cmd.add("0:s?");
        }
        cmd.add("-vf");
        cmd.add("scale=-2:'min(" + h + ",ih)'");
        cmd.add("-c:v");
        cmd.add("libx264");
        cmd.add("-preset");
        cmd.add("veryfast");
        cmd.add("-crf");
        cmd.add(crf);
        cmd.add("-maxrate");
        cmd.add(maxrate);
        cmd.add("-bufsize");
        cmd.add(bufsize);
        cmd.add("-pix_fmt");
        cmd.add("yuv420p");
        cmd.add("-c:a");
        cmd.add("aac");
        cmd.add("-b:a");
        cmd.add(audioBitrate);
        cmd.add("-ac");
        cmd.add("2");
        if (includeSubtitles) {
            cmd.add("-c:s");
            cmd.add("mov_text");
        }
        cmd.add("-movflags");
        cmd.add("+faststart");
        cmd.add("-progress");
        cmd.add("pipe:1");
        cmd.add("-nostats");
        cmd.add(output.getAbsolutePath());
        return cmd;
    }

    /**
     * Parses FFmpeg progress lines (`out_time_us=`, `out_time_ms=` which FFmpeg reports in
     * microseconds, or `time=HH:MM:SS.xx`) into milliseconds, or -1 if the line has no timestamp.
     */
    public static long parseOutTimeMs(String line) {
        if (line == null || line.isEmpty()) return -1L;
        String t = line.trim();
        if (t.startsWith("out_time_us=")) {
            return parseMicrosToMillis(t.substring("out_time_us=".length()));
        }
        if (t.startsWith("out_time_ms=")) {
            return parseMicrosToMillis(t.substring("out_time_ms=".length()));
        }
        Matcher m = TIME_PATTERN.matcher(t);
        if (m.find()) {
            try {
                long h = Long.parseLong(m.group(1));
                long min = Long.parseLong(m.group(2));
                double sec = Double.parseDouble(m.group(3));
                long totalMs = Math.round(((h * 3600.0) + (min * 60.0) + sec) * 1000.0);
                return totalMs >= 0L ? totalMs : -1L;
            } catch (Exception ignored) {
                return -1L;
            }
        }
        return -1L;
    }

    private static long parseMicrosToMillis(String raw) {
        try {
            long us = Long.parseLong(raw.trim());
            return us >= 0L ? (us / 1000L) : -1L;
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    /**
     * Compresses {@code input} to {@code targetHeight}p MP4.
     *
     * @return the final compressed file on success (with original removed), or {@code null} on failure/skip.
     */
    public static File compress(Context ctx, File input, int targetHeight, long durationMs,
                                ProgressListener listener, AtomicReference<Process> activeProcessRef) {
        if (ctx == null || input == null || !input.exists() || targetHeight <= 0) {
            return null;
        }
        Context app = ctx.getApplicationContext();
        try {
            FFmpeg.getInstance().init(app);
        } catch (Throwable t) {
            Log.w(TAG, "FFmpeg init warning: " + t.getMessage());
        }

        String nativeDir = app.getApplicationInfo().nativeLibraryDir;
        if (nativeDir == null) return null;
        File ffmpegBin = new File(nativeDir, "libffmpeg.so");
        if (!ffmpegBin.exists()) {
            Log.e(TAG, "Bundled libffmpeg.so missing at " + ffmpegBin.getAbsolutePath());
            return null;
        }

        File parent = input.getParentFile();
        if (parent == null) return null;
        String baseName = stripExtension(input.getName());
        File tempOut = new File(parent, baseName + ".comp" + targetHeight + ".mp4");
        if (tempOut.exists()) {
            //noinspection ResultOfMethodCallIgnored
            tempOut.delete();
        }

        try {
            List<String> pass1HeaderLines = new ArrayList<>();
            FfmpegPassResult pass1 = runFfmpegPass(
                    app, ffmpegBin, input, tempOut, targetHeight, true, null,
                    durationMs, listener, activeProcessRef, pass1HeaderLines);
            int exitCode = pass1.exitCode;
            boolean cancelled = pass1.externallyCancelled || Thread.currentThread().isInterrupted();
            if (exitCode != 0 && !cancelled) {
                List<Integer> textOrdinals =
                        EmbeddedSubtitleExtractor.parseTextSubtitleStreamOrdinals(pass1HeaderLines);
                if (!textOrdinals.isEmpty()) {
                    Log.i(TAG, "Retrying compression mapping text subtitle streams " + textOrdinals);
                    deleteQuietly(tempOut);
                    FfmpegPassResult passTextOnly = runFfmpegPass(
                            app, ffmpegBin, input, tempOut, targetHeight, true, textOrdinals,
                            durationMs, listener, activeProcessRef, null);
                    exitCode = passTextOnly.exitCode;
                    cancelled = passTextOnly.externallyCancelled || Thread.currentThread().isInterrupted();
                }
                if (exitCode != 0 && !cancelled) {
                    Log.i(TAG, "Retrying compression without subtitle transcode after exit code " + exitCode);
                    deleteQuietly(tempOut);
                    FfmpegPassResult passNoSubs = runFfmpegPass(
                            app, ffmpegBin, input, tempOut, targetHeight, false, null,
                            durationMs, listener, activeProcessRef, null);
                    exitCode = passNoSubs.exitCode;
                    cancelled = passNoSubs.externallyCancelled || Thread.currentThread().isInterrupted();
                }
            }
            if (cancelled || exitCode != 0 || !tempOut.exists() || tempOut.length() <= 0L) {
                Log.w(TAG, "Compression exited with code " + exitCode + " (cancelled=" + cancelled + ")");
                deleteQuietly(tempOut);
                return null;
            }

            if (tempOut.length() >= input.length()) {
                Log.i(TAG, "Compressed output (" + tempOut.length() + ") >= input (" + input.length() + "), keeping original");
                deleteQuietly(tempOut);
                return null;
            }

            File finalOut = new File(parent, baseName + ".mp4");
            if (finalOut.equals(input)) {
                File backup = new File(parent, baseName + ".orig.bak");
                deleteQuietly(backup);
                if (!input.renameTo(backup)) {
                    deleteQuietly(tempOut);
                    return null;
                }
                if (tempOut.renameTo(finalOut)) {
                    deleteQuietly(backup);
                    if (listener != null) listener.onProgress(100);
                    return finalOut;
                } else {
                    //noinspection ResultOfMethodCallIgnored
                    backup.renameTo(input);
                    deleteQuietly(tempOut);
                    return null;
                }
            } else {
                if (finalOut.exists()) {
                    deleteQuietly(finalOut);
                }
                if (tempOut.renameTo(finalOut)) {
                    deleteQuietly(input);
                    if (listener != null) listener.onProgress(100);
                    return finalOut;
                } else {
                    deleteQuietly(tempOut);
                    return null;
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "Compression failed: " + t.getMessage(), t);
            deleteQuietly(tempOut);
            return null;
        }
    }

    private static final class FfmpegPassResult {
        final int exitCode;
        final boolean externallyCancelled;

        FfmpegPassResult(int exitCode, boolean externallyCancelled) {
            this.exitCode = exitCode;
            this.externallyCancelled = externallyCancelled;
        }
    }

    private static FfmpegPassResult runFfmpegPass(Context app,
                                                  File ffmpegBin,
                                                  File input,
                                                  File tempOut,
                                                  int targetHeight,
                                                  boolean includeSubtitles,
                                                  @Nullable List<Integer> explicitSubtitleOrdinals,
                                                  long durationMs,
                                                  ProgressListener listener,
                                                  AtomicReference<Process> activeProcessRef,
                                                  @Nullable List<String> capturedHeaderLines) throws Exception {
        Process proc = null;
        boolean externallyCancelled = false;
        try {
            List<String> cmd = buildCommand(
                    ffmpegBin, input, tempOut, targetHeight, includeSubtitles, explicitSubtitleOrdinals);
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);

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

            proc = pb.start();
            if (activeProcessRef != null) {
                activeProcessRef.set(proc);
            }

            long lastReport = 0L;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (capturedHeaderLines != null && capturedHeaderLines.size() < 250) {
                        capturedHeaderLines.add(line);
                    }
                    if (durationMs > 0L && listener != null) {
                        long outMs = parseOutTimeMs(line);
                        if (outMs >= 0L) {
                            long now = System.currentTimeMillis();
                            if (now - lastReport >= 500L) {
                                lastReport = now;
                                int pct = (int) Math.max(0L, Math.min(99L, (outMs * 100L) / durationMs));
                                listener.onProgress(pct);
                            }
                        }
                    }
                }
            }

            int code = proc.waitFor();
            if (activeProcessRef != null) {
                externallyCancelled = !activeProcessRef.compareAndSet(proc, null);
            }
            return new FfmpegPassResult(code, externallyCancelled);
        } finally {
            if (activeProcessRef != null && proc != null) {
                activeProcessRef.compareAndSet(proc, null);
            }
            if (proc != null) {
                try {
                    proc.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String stripExtension(String name) {
        if (name == null) return "video";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static void deleteQuietly(File f) {
        if (f != null && f.exists()) {
            try {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            } catch (Throwable ignored) {
            }
        }
    }
}
