package com.myplyr.mobile;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import com.myplyr.mobile.compose.DiagnosticsActions;
import com.myplyr.mobile.compose.DiagnosticsComposeController;
import com.myplyr.mobile.compose.DiagnosticsComposeHost;
import com.myplyr.mobile.compose.DiagnosticsUiState;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.myplyr.mobile.i18n.T;

/**
 * شاشة التشخيص الذاتي (v7.9) — مستضافة الآن عبر Jetpack Compose + Material 3.
 */
public class DiagnosticsActivity extends AppCompatActivity {

    private static final String TAG = "DiagnosticsActivity";

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "myplyr-diag-io");
        t.setDaemon(true);
        return t;
    });

    private SettingsStore settingsStore;
    private DiagnosticsComposeController composeController;

    private List<HealthCheck.Row> lastRows;
    private long lastCheckAt;
    private boolean isChecking = true;
    private String progressText = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        setTheme(settingsStore.getThemeResId());
        super.onCreate(savedInstanceState);

        composeController = DiagnosticsComposeHost.attach(
                this,
                buildUiState(),
                createActions()
        );

        startCheck();
    }

    private DiagnosticsUiState buildUiState() {
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        return DiagnosticsComposeHost.buildState(themeId, isChecking, progressText, lastRows, lastCheckAt);
    }

    private void refreshUi() {
        if (composeController != null && !isFinishing() && !isDestroyed()) {
            composeController.updateState(buildUiState());
        }
    }

    private DiagnosticsActions createActions() {
        return new DiagnosticsActions() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onRefresh() {
                startCheck();
            }

            @Override
            public void onCopyReport() {
                copyReport();
            }

            @Override
            public void onSendCrashReport() {
                sendCrashReport();
            }

            @Override
            public void onClearCrashLog() {
                clearCrashLog();
            }
        };
    }

    private void startCheck() {
        try {
            isChecking = true;
            progressText = getString(R.string.ui_loading_check);
            refreshUi();

            HealthCheck.run(getApplicationContext(), (rows, at) -> {
                try {
                    if (isFinishing()) return;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && isDestroyed()) {
                        return;
                    }
                    lastRows = rows;
                    lastCheckAt = at;
                    isChecking = false;
                    progressText = null;
                    refreshUi();
                } catch (Throwable t) {
                    Log.e(TAG, "عرض نتيجة الفحص فشل", t);
                    isChecking = false;
                    progressText = getString(R.string.ui_show_result_refresh_check);
                    refreshUi();
                }
            });
        } catch (Throwable t) {
            Log.e(TAG, "بدء الفحص فشل", t);
            isChecking = false;
            progressText = null;
            refreshUi();
            toast(T.tr("تعذّر بدء الفحص", "Couldn't start the check"));
        }
    }

    private void copyReport() {
        try {
            if (lastRows == null) {
                toast(T.tr("انتظر انتهاء الفحص ثم أعد النسخ", "Wait for the check to finish, then copy again"));
                return;
            }
            String text = HealthCheck.asText(lastRows);
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) {
                toast(T.tr("تعذّر الوصول إلى الحافظة", "Couldn't access the clipboard"));
                return;
            }
            cm.setPrimaryClip(ClipData.newPlainText("MyPlyr Diagnostics", text));
            toast(T.tr("تم نسخ التقرير", "Report copied"));
        } catch (Throwable t) {
            Log.e(TAG, "نسخ التقرير فشل", t);
            toast(T.tr("تعذّر نسخ التقرير", "Couldn't copy the report"));
        }
    }

    private void sendCrashReport() {
        try {
            final Context appCtx = getApplicationContext();
            IO.execute(() -> {
                File found = null;
                try {
                    File logFile = CrashReporter.getLogFile(appCtx);
                    if (logFile != null && logFile.exists() && logFile.length() > 0) {
                        found = logFile;
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "فحص ملف الأعطال فشل", t);
                }
                final File file = found;
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        shareReport(file);
                    }
                });
            });
        } catch (Throwable t) {
            Log.e(TAG, "جدولة إرسال التقرير فشلت", t);
            toast(T.tr("تعذّر فتح تطبيق المشاركة", "Couldn't open the share app"));
        }
    }

    private void clearCrashLog() {
        try {
            IO.execute(() -> {
                CrashReporter.clearLog(this);
                runOnUiThread(() -> {
                    toast(T.tr("تم مسح سجل الأعطال ✓", "Crash log cleared ✓"));
                    startCheck();
                });
            });
        } catch (Throwable t) {
            Log.e(TAG, "مسح سجل الأعطال فشل", t);
            toast(T.tr("تعذّر مسح سجل الأعطال", "Couldn't clear the crash log"));
        }
    }

    private void shareReport(File crashLog) {
        try {
            if (crashLog != null) {
                try {
                    Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", crashLog);
                    Intent intent = new Intent(Intent.ACTION_SEND);
                    intent.setType("text/plain");
                    intent.putExtra(Intent.EXTRA_SUBJECT, T.tr("MyPlyr — تقرير الأعطال", "MyPlyr — crash report"));
                    intent.putExtra(Intent.EXTRA_STREAM, uri);
                    intent.putExtra(Intent.EXTRA_TEXT, HealthCheck.asText(lastRows));
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(intent, T.tr("أرسل تقرير الأعطال", "Send crash report")));
                    return;
                } catch (Throwable t) {
                    Log.w(TAG, "مشاركة ملف الأعطال فشلت — سيُرسل النص فقط", t);
                }
            }

            Intent textIntent = new Intent(Intent.ACTION_SEND);
            textIntent.setType("text/plain");
            textIntent.putExtra(Intent.EXTRA_SUBJECT, T.tr("MyPlyr — تقرير التشخيص", "MyPlyr — diagnostics report"));
            textIntent.putExtra(Intent.EXTRA_TEXT,
                    HealthCheck.asText(lastRows)
                            + (crashLog == null ? T.tr("\n(لا يوجد ملف أعطال محفوظ)", "\n(no saved crash log)") : ""));
            startActivity(Intent.createChooser(textIntent, T.tr("أرسل تقرير الأعطال", "Send crash report")));
        } catch (Throwable t) {
            Log.e(TAG, "إرسال التقرير فشل", t);
            toast(T.tr("تعذّر فتح تطبيق المشاركة", "Couldn't open the share app"));
        }
    }

    private void toast(String msg) {
        try {
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Log.w(TAG, "toast فشل", t);
        }
    }
}
