package com.myplyr.mobile;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.util.Log;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Global uncaught exception reporter.
 * Logs crash details to crash_log.txt (capped at 128KB) and prompts the user on startup.
 */
public class CrashReporter {

    private static final String TAG = "CrashReporter";
    private static final String PREFS_NAME = "crash_reporter_prefs";
    private static final String KEY_SHOWN_TS = "crash_shown_ts";
    private static final String KEY_MODIFIED_TS = "crash_last_modified_ts";
    private static final String KEY_SHOW_COUNT = "crash_show_count";
    private static final String LOG_FILENAME = "crash_log.txt";
    private static final String ISSUES_FILENAME = "issues_log.txt";
    private static final long MAX_FILE_SIZE = 128 * 1024; // 128KB
    private static final long THREE_DAYS_MS = 3L * 24 * 60 * 60 * 1000L;

    private static Context appContext;
    private static final AtomicBoolean INITIALIZED = new AtomicBoolean(false);

    public static void init(Context context) {
        if (context == null) return;
        appContext = context.getApplicationContext();
        if (!INITIALIZED.compareAndSet(false, true)) return;

        final Thread.UncaughtExceptionHandler defaultHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                recordCrash(appContext, thread, throwable);
            } catch (Throwable t) {
                Log.e(TAG, "Error logging crash", t);
            } finally {
                if (defaultHandler != null) {
                    defaultHandler.uncaughtException(thread, throwable);
                }
            }
        });
    }

    private static synchronized void recordCrash(Context context, Thread thread, Throwable throwable) {
        if (context == null) return;
        File logFile = getLogFile(context);
        if (logFile == null) return;

        String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
        String versionName = "";
        long versionCode = 0;
        try {
            PackageInfo pi = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            versionName = pi.versionName;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                versionCode = pi.getLongVersionCode();
            } else {
                versionCode = pi.versionCode;
            }
        } catch (Exception ignored) {
        }

        StringBuilder sb = new StringBuilder();
        sb.append("\n==================== CRASH REPORT ====================\n");
        sb.append("Time: ").append(timestamp).append("\n");
        sb.append("App Version: ").append(versionName).append(" (versionCode: ").append(versionCode).append(")\n");
        sb.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                .append(" (Android ").append(Build.VERSION.RELEASE).append(", API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("Thread: ").append(thread != null ? thread.getName() : "unknown")
                .append(" (ID: ").append(thread != null ? thread.getId() : -1).append(")\n");
        sb.append("Exception: ").append(throwable != null ? throwable.toString() : "null").append("\n");
        sb.append("StackTrace:\n").append(Log.getStackTraceString(throwable)).append("\n");
        sb.append("======================================================\n");

        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(logFile, true);
            fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (Exception e) {
            Log.e(TAG, "Failed writing crash log", e);
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (Exception ignored) {}
            }
        }

        trimLogFileIfNeeded(logFile, MAX_FILE_SIZE);
    }

    private static void trimLogFileIfNeeded(File file, long maxBytes) {
        if (file == null || !file.exists() || file.length() <= maxBytes) {
            return;
        }
        FileInputStream fis = null;
        FileOutputStream fos = null;
        try {
            int fileLen = (int) file.length();
            byte[] bytes = new byte[fileLen];
            fis = new FileInputStream(file);
            int read = fis.read(bytes);
            fis.close();
            fis = null;

            if (read <= maxBytes) return;

            int cutOffset = (int) (read - maxBytes);
            // Advance to next newline to avoid broken lines
            while (cutOffset < read && bytes[cutOffset] != '\n') {
                cutOffset++;
            }
            if (cutOffset < read) {
                cutOffset++; // skip newline itself
            }

            fos = new FileOutputStream(file, false);
            if (cutOffset < read) {
                fos.write(bytes, cutOffset, read - cutOffset);
            }
            fos.flush();
        } catch (Exception e) {
            Log.e(TAG, "Failed trimming crash log", e);
        } finally {
            if (fis != null) {
                try { fis.close(); } catch (Exception ignored) {}
            }
            if (fos != null) {
                try { fos.close(); } catch (Exception ignored) {}
            }
        }
    }

    public static File getLogFile(Context context) {
        if (context == null) return null;
        File dir = context.getExternalFilesDir(null);
        if (dir == null) {
            dir = context.getFilesDir();
        }
        return new File(dir, LOG_FILENAME);
    }

    /**
     * يمسح سجل الأعطال المحفوظ نهائيًا ويصفّر بصمات التنبيه (حتى لا يظهر حوار التقرير من جديد).
     * يُستدعى من شاشة التشخيص أو من المستخدم — أي فشل يُلتقط ولا يُسقط التطبيق.
     */
    public static void clearLog(Context context) {
        if (context == null) return;
        try {
            File f = getLogFile(context);
            if (f != null && f.exists()) {
                boolean deleted = f.delete();
                if (!deleted) {
                    // احتياط: اقتطاع المحتوى إن رفض النظام الحذف
                    try (java.io.FileOutputStream fos = new java.io.FileOutputStream(f, false)) {
                        fos.flush();
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to clear crash log", t);
        }
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .remove(KEY_SHOWN_TS)
                    .remove(KEY_MODIFIED_TS)
                    .remove(KEY_SHOW_COUNT)
                    .apply();
        } catch (Throwable t) {
            Log.w(TAG, "Failed to reset crash prompt fingerprints", t);
        }
    }

    /**
     * Checks if a recent crash occurred and prompts user via lightweight dialog.
     * Throttled to once every 3 days and max 3 times per crash file state.
     */
    public static void checkAndPromptCrash(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        File logFile = getLogFile(activity);
        if (logFile == null || !logFile.exists() || logFile.length() == 0) {
            return;
        }

        SharedPreferences sp = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        long lastModified = logFile.lastModified();
        long lastCheckedModified = sp.getLong(KEY_MODIFIED_TS, 0);
        long lastShownTs = sp.getLong(KEY_SHOWN_TS, 0);
        int showCount = sp.getInt(KEY_SHOW_COUNT, 0);
        long now = System.currentTimeMillis();

        // If file has not been modified since last check, don't show
        if (lastModified <= lastCheckedModified) {
            return;
        }

        // Check 3-day interval
        if (now - lastShownTs < THREE_DAYS_MS) {
            return;
        }

        // Limit to 3 displays
        if (showCount >= 3) {
            return;
        }

        // Record display state
        sp.edit()
                .putLong(KEY_SHOWN_TS, now)
                .putLong(KEY_MODIFIED_TS, lastModified)
                .putInt(KEY_SHOW_COUNT, showCount + 1)
                .apply();

        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.crash_dialog_title)
                .setMessage(R.string.crash_dialog_msg)
                .setPositiveButton(R.string.crash_dialog_share, (dialog, which) -> {
                    shareCrashLog(activity, logFile);
                })
                .setNeutralButton(R.string.crash_dialog_report_issue, (dialog, which) -> {
                    saveToIssuesFile(activity, logFile);
                })
                .setNegativeButton(R.string.crash_dialog_dismiss, null)
                .show();
    }

    private static void shareCrashLog(Activity activity, File logFile) {
        try {
            Uri contentUri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".fileprovider", logFile);
            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("text/plain");
            shareIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
            shareIntent.putExtra(Intent.EXTRA_SUBJECT, "MyPlyr Crash Log");
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(shareIntent, activity.getString(R.string.crash_dialog_share)));
        } catch (Exception e) {
            Log.e(TAG, "Failed sharing crash log", e);
            Toast.makeText(activity, activity.getString(R.string.ui_failed_share_log), Toast.LENGTH_SHORT).show();
        }
    }

    private static void saveToIssuesFile(Activity activity, File logFile) {
        try {
            File issuesFile = new File(logFile.getParentFile(), ISSUES_FILENAME);
            try (FileInputStream fis = new FileInputStream(logFile);
                 FileOutputStream fos = new FileOutputStream(issuesFile, true)) {
                byte[] buf = new byte[4096];
                int len;
                while ((len = fis.read(buf)) != -1) {
                    if (len > 0) fos.write(buf, 0, len);
                }
                fos.flush();
            }
            Toast.makeText(activity, activity.getString(R.string.ui_done_log, ISSUES_FILENAME), Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e(TAG, "Failed copying to issues file", e);
            Toast.makeText(activity, activity.getString(R.string.ui_failed_log), Toast.LENGTH_SHORT).show();
        }
    }
}
