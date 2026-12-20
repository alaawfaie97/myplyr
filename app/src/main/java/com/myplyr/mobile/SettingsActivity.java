package com.myplyr.mobile;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.myplyr.mobile.compose.SettingsComposeController;
import com.myplyr.mobile.compose.SettingsComposeHost;
import com.myplyr.mobile.compose.SettingsScreenActions;
import com.myplyr.mobile.compose.SettingsUiState;
import com.yausername.youtubedl_android.YoutubeDL;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.myplyr.mobile.i18n.T;

public class SettingsActivity extends AppCompatActivity {

    private static final String STATE_PENDING_ENC_PW = "state_pending_enc_pw";

    private SettingsStore store;
    private SettingsComposeController composeController;
    private CacheStatsHelper.StatsSnapshot latestStats;
    private boolean adminUnlocked = false;
    private boolean cleaningCache = false;
    private String pendingEncryptedExportPassword;

    private ActivityResultLauncher<Intent> exportSafLauncher;
    private ActivityResultLauncher<Intent> restoreSafLauncher;
    private ActivityResultLauncher<Intent> exportEncryptedSafLauncher;

    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        store = new SettingsStore(this);
        setTheme(store.getThemeResId());
        super.onCreate(savedInstanceState);

        if (savedInstanceState != null) {
            pendingEncryptedExportPassword = savedInstanceState.getString(STATE_PENDING_ENC_PW, null);
        }

        initBackupSafLaunchers();

        composeController = SettingsComposeHost.attach(
                this,
                buildCurrentState(),
                createActions()
        );

        refreshStatsAsync();
    }

    private SettingsUiState buildCurrentState() {
        return SettingsComposeHost.buildState(
                this,
                store,
                adminUnlocked,
                AdultGate.isOn(this),
                getYtdlpVersion(),
                latestStats,
                cleaningCache
        );
    }

    private void refreshUi() {
        if (composeController != null && !isFinishing() && !isDestroyed()) {
            composeController.updateState(buildCurrentState());
        }
    }

    private SettingsScreenActions createActions() {
        return new SettingsScreenActions() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onCleanCache() {
                cleanTempCache();
            }

            @Override
            public void onOpenThemePicker() {
                ThemePickerSheet.show(SettingsActivity.this, theme -> {
                    refreshUi();
                    recreate();
                });
            }

            @Override
            public void onSetDefaultSpeed(float speed) {
                store.setDefaultSpeed(speed);
                refreshUi();
            }

            @Override
            public void onSetDownloadQuality(@NonNull String quality) {
                store.setDownloadQuality(quality);
                refreshUi();
            }

            @Override
            public void onSetDataSaver(boolean enabled) {
                store.setDataSaverBufferEnabled(enabled);
                refreshUi();
            }

            @Override
            public void onSetLongPressEnabled(boolean enabled) {
                store.setLongPressEnabled(enabled);
                refreshUi();
            }

            @Override
            public void onSetLongPressSpeed(float speed) {
                store.setLongPressSpeed(speed);
                refreshUi();
            }

            @Override
            public void onSetLongPressSticky(boolean sticky) {
                store.setLongPressSticky(sticky);
                refreshUi();
            }

            @Override
            public void onSetPipEnabled(boolean enabled) {
                store.setPipEnabled(enabled);
                refreshUi();
            }

            @Override
            public boolean onCheckAdminPin(@NonNull String pin) {
                if (AdultGate.checkPin(SettingsActivity.this, pin)) {
                    adminUnlocked = true;
                    refreshUi();
                    Toast.makeText(SettingsActivity.this, R.string.settings_adult_show, Toast.LENGTH_SHORT).show();
                    return true;
                }
                Toast.makeText(SettingsActivity.this, R.string.admin_pin_wrong, Toast.LENGTH_SHORT).show();
                return false;
            }

            @Override
            public void onSetAdultEnabled(boolean enabled) {
                AdultGate.setOn(SettingsActivity.this, enabled);
                refreshUi();
                Toast.makeText(SettingsActivity.this, R.string.settings_adult_show, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onSetAutoNext(boolean enabled) {
                store.setAutoNextEnabled(enabled);
                refreshUi();
            }

            @Override
            public void onSetAutoDnd(boolean enabled) {
                store.setAutoDndEnabled(enabled);
                refreshUi();
            }

            @Override
            public void onSetActionMirrors(boolean allowed) {
                store.setActionMirrorsAllowed(allowed);
                refreshUi();
            }

            @Override
            public void onSetDoubleTapEnabled(boolean enabled) {
                store.setDoubleTapEnabled(enabled);
                refreshUi();
            }

            @Override
            public void onSetDoubleTapSeconds(int seconds) {
                store.setDoubleTapSeconds(seconds);
                refreshUi();
            }

            @Override
            public void onSetBrightnessGesture(boolean enabled) {
                store.setBrightnessGestureEnabled(enabled);
                refreshUi();
            }

            @Override
            public void onSetVolumeGesture(boolean enabled) {
                store.setVolumeGestureEnabled(enabled);
                refreshUi();
            }

            @Override
            public void onSetScrubEnabled(boolean enabled) {
                store.setScrubEnabled(enabled);
                refreshUi();
            }

            @Override
            public void onSetScrubWindowSeconds(int seconds) {
                store.setScrubWindowSeconds(seconds);
                refreshUi();
            }

            @Override
            public void onSetSubSize(int sp) {
                store.setSubTextSizeSp(sp);
                refreshUi();
            }

            @Override
            public void onSetSubColor(int color) {
                store.setSubTextColor(color);
                refreshUi();
            }

            @Override
            public void onSetSubBgAlpha(int alpha) {
                store.setSubBgAlpha(alpha);
                refreshUi();
            }

            @Override
            public void onSetOpenSubsApiKey(@NonNull String key) {
                store.setOpenSubsApiKey(key.trim());
                refreshUi();
            }

            @Override
            public void onOpenSubsLogin(@NonNull String user, @NonNull String password) {
                String apiKey = store.getOpenSubsApiKey();
                if (apiKey == null || apiKey.trim().isEmpty()) {
                    Toast.makeText(SettingsActivity.this, R.string.settings_opensubs_need_api_key, Toast.LENGTH_LONG).show();
                    return;
                }
                Toast.makeText(SettingsActivity.this, R.string.settings_opensubs_login_progress, Toast.LENGTH_SHORT).show();
                AutoSubtitleController.login(SettingsActivity.this, apiKey, user.trim(), password, new AutoSubtitleController.LoginCallback() {
                    @Override
                    public void onSuccess(AutoSubtitleController.LoginResult result) {
                        if (isFinishing() || isDestroyed()) return;
                        store.setOpenSubsUsername(user.trim());
                        store.setOpenSubsPassword(password);
                        store.setOpenSubsToken(result.token);
                        store.setOpenSubsBaseUrl(result.baseUrl);
                        store.setOpenSubsVip(result.isVip);
                        store.setOpenSubsQuota(result.allowedDownloads, result.allowedDownloads, "");
                        refreshUi();
                        Toast.makeText(SettingsActivity.this,
                                getString(R.string.settings_opensubs_login_ok, result.allowedDownloads),
                                Toast.LENGTH_LONG).show();
                    }

                    @Override
                    public void onError(String message) {
                        if (isFinishing() || isDestroyed()) return;
                        Toast.makeText(SettingsActivity.this, message, Toast.LENGTH_LONG).show();
                    }
                });
            }

            @Override
            public void onOpenSubsLogout() {
                store.clearOpenSubsAccount();
                refreshUi();
                Toast.makeText(SettingsActivity.this, R.string.settings_opensubs_logged_out, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onSetOpenSubsAutoLoad(boolean enabled) {
                store.setOpenSubsAutoLoadEnabled(enabled);
                refreshUi();
            }

            @Override
            public void onSetDeepSeekApiKey(@NonNull String key) {
                store.setDeepSeekApiKey(key.trim());
                refreshUi();
            }

            @Override
            public void onSetCloudSyncEnabled(boolean enabled) {
                new SyncManager(SettingsActivity.this).setOn(enabled);
                refreshUi();
            }

            @Override
            public void onSyncNow(boolean enableFirst) {
                SyncManager sm = new SyncManager(SettingsActivity.this);
                if (enableFirst) {
                    sm.setOn(true);
                    refreshUi();
                }
                triggerManualSyncNow(sm);
            }

            @Override
            public void onOpenStremioAddons() {
                Intent intent = new Intent(SettingsActivity.this, StremioActivity.class);
                intent.putExtra(StremioModels.EXTRA_STREMIO_OPEN_ADDONS, true);
                intent.putExtra(StremioActivity.EXTRA_OPEN_ADDONS, true);
                UiPolish.startSmooth(SettingsActivity.this, intent);
            }

            @Override
            public void onOpenLanSync() {
                LanSyncDialog.show(SettingsActivity.this, () -> {
                    refreshStatsAsync();
                    refreshUi();
                });
            }

            @Override
            public void onOpenTrakt() {
                TraktDialog.show(SettingsActivity.this, SettingsActivity.this::refreshUi);
            }

            @Override
            public void onOpenDiagnostics() {
                UiPolish.startSmooth(SettingsActivity.this, new Intent(SettingsActivity.this, DiagnosticsActivity.class));
            }

            @Override
            public void onOpenEpg() {
                UiPolish.startSmooth(SettingsActivity.this, new Intent(SettingsActivity.this, EpgActivity.class));
            }

            @Override
            public void onSetEpisodeAlerts(boolean enabled) {
                applyEpisodeAlerts(enabled);
            }

            @Override
            public void onExportBackupSaf() {
                launchSafExport();
            }

            @Override
            public void onRestoreBackupSaf() {
                launchSafRestore();
            }

            @Override
            public void onExportEncryptedSaf(@NonNull String password) {
                pendingEncryptedExportPassword = password;
                launchEncryptedSafExport();
            }

            @Override
            public void onDecryptBackupWithPassword(@NonNull byte[] rawBytes, @NonNull String password) {
                decryptAndPreviewBackup(rawBytes, password);
            }

            @Override
            public void onConfirmRestoreBackup(@NonNull JSONObject root, boolean merge) {
                applyRestoreJson(root, merge);
            }

            @Override
            public void onUpdateYtdlp() {
                performYtdlpUpdate();
            }
        };
    }

    private void refreshStatsAsync() {
        ioExecutor.execute(() -> {
            CacheStatsHelper.StatsSnapshot snap = CacheStatsHelper.computeStats(getApplicationContext());
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                latestStats = snap;
                refreshUi();
            });
        });
    }

    private void cleanTempCache() {
        cleaningCache = true;
        refreshUi();
        ioExecutor.execute(() -> {
            long freed = CacheStatsHelper.clearTempCaches(getApplicationContext());
            runOnUiThread(() -> {
                cleaningCache = false;
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(this,
                        getString(R.string.settings_cache_cleaned, CacheStatsHelper.formatBytes(freed)),
                        Toast.LENGTH_SHORT).show();
                refreshStatsAsync();
                refreshUi();
            });
        });
    }

    private void triggerManualSyncNow(SyncManager sm) {
        Toast.makeText(this, R.string.sync_in_progress, Toast.LENGTH_SHORT).show();
        sm.syncNow((ok, last) -> {
            refreshUi();
            String timeStr = (last > 0)
                    ? new SimpleDateFormat("yyyy/MM/dd • HH:mm", Locale.getDefault()).format(new Date(last))
                    : "—";
            String msg = ok ? getString(R.string.sync_success, timeStr) : getString(R.string.sync_failed, timeStr);
            Toast.makeText(SettingsActivity.this, msg, Toast.LENGTH_SHORT).show();
        });
    }

    private void applyEpisodeAlerts(boolean on) {
        try {
            EpisodeAlerts.ensureChannel(this);
            EpisodeAlerts.setEnabled(this, on);
            if (on) {
                AlertScheduler.scheduleDaily(this);
            } else {
                AlertScheduler.cancel(this);
            }
            refreshUi();
            Toast.makeText(this, on ? R.string.settings_alerts_on : R.string.settings_alerts_off,
                    Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            refreshUi();
            Toast.makeText(this, R.string.backup_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void performYtdlpUpdate() {
        Toast.makeText(this, R.string.settings_ytdlp_updating, Toast.LENGTH_SHORT).show();
        ioExecutor.execute(() -> {
            try {
                YoutubeDL.UpdateStatus st = YoutubeDL.getInstance()
                        .updateYoutubeDL(getApplicationContext(), YoutubeDL.UpdateChannel._STABLE);
                String newVer = getYtdlpVersion();
                runOnUiThread(() -> {
                    if (st == YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE) {
                        Toast.makeText(this, getString(R.string.settings_ytdlp_up_to_date) + " (" + newVer + ")", Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, getString(R.string.settings_ytdlp_updated) + " (" + newVer + ")", Toast.LENGTH_LONG).show();
                    }
                    refreshUi();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    String err = e.getMessage() != null ? e.getMessage() : T.tr("خطأ غير معروف", "Unknown error");
                    Toast.makeText(this, getString(R.string.settings_ytdlp_error, err), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private String getYtdlpVersion() {
        try {
            String ver = YoutubeDL.getInstance().version(getApplicationContext());
            return (ver != null && !ver.trim().isEmpty()) ? ver : "?";
        } catch (Exception e) {
            return "?";
        }
    }

    private void initBackupSafLaunchers() {
        exportSafLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null && result.getData().getData() != null) {
                        handleSafExportUri(result.getData().getData());
                    }
                }
        );

        restoreSafLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null && result.getData().getData() != null) {
                        handleSafRestoreUri(result.getData().getData());
                    }
                }
        );

        exportEncryptedSafLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null && result.getData().getData() != null) {
                        handleSafEncryptedExportUri(result.getData().getData());
                    } else {
                        pendingEncryptedExportPassword = null;
                    }
                }
        );
    }

    private void launchSafExport() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
        intent.putExtra(Intent.EXTRA_TITLE, "myplyr_backup_" + stamp + ".json");
        exportSafLauncher.launch(intent);
    }

    private void launchSafRestore() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain", "application/octet-stream", "*/*"});
        restoreSafLauncher.launch(intent);
    }

    private void launchEncryptedSafExport() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/octet-stream");
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
        intent.putExtra(Intent.EXTRA_TITLE, "myplyr_backup_" + stamp + ".myplyr");
        exportEncryptedSafLauncher.launch(intent);
    }

    private void handleSafExportUri(Uri uri) {
        Toast.makeText(this, R.string.backup_working, Toast.LENGTH_SHORT).show();
        ioExecutor.execute(() -> {
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new IOException("Cannot open output stream");
                LibraryBackup.Counts c = new LibraryBackup(SettingsActivity.this).exportToStream(os);
                runOnUiThread(() -> {
                    Toast.makeText(SettingsActivity.this, getString(R.string.backup_exported) + " (" + c.total() + ")", Toast.LENGTH_LONG).show();
                    refreshUi();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(SettingsActivity.this, getString(R.string.backup_failed) + ": " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void handleSafRestoreUri(Uri uri) {
        Toast.makeText(this, R.string.backup_working, Toast.LENGTH_SHORT).show();
        ioExecutor.execute(() -> {
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) throw new IOException("Cannot open input stream");
                byte[] rawBytes = LibraryBackup.readAllBytes(is);
                if (EncryptedBackupHelper.isEncryptedBackup(rawBytes)) {
                    runOnUiThread(() -> {
                        if (composeController != null) {
                            composeController.showEncryptedDecryptPrompt(rawBytes);
                        }
                    });
                    return;
                }

                String raw = new String(rawBytes, StandardCharsets.UTF_8);
                if (!raw.isEmpty() && raw.charAt(0) == '\uFEFF') raw = raw.substring(1);
                JSONObject root = new JSONObject(raw);

                if (!LibraryBackup.validateBackupIntegrity(root)) {
                    runOnUiThread(() -> {
                        if (composeController != null) {
                            composeController.showCrcError();
                        }
                    });
                    return;
                }

                LibraryBackup.Counts previewCounts = LibraryBackup.countsOf(root);
                runOnUiThread(() -> {
                    if (composeController != null) {
                        composeController.showRestoreConfirmation(root, previewCounts);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(SettingsActivity.this, getString(R.string.backup_failed) + ": " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void handleSafEncryptedExportUri(Uri uri) {
        final String password = pendingEncryptedExportPassword;
        pendingEncryptedExportPassword = null;
        if (password == null || password.isEmpty()) {
            Toast.makeText(this, R.string.backup_enc_password_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, R.string.backup_working, Toast.LENGTH_SHORT).show();
        ioExecutor.execute(() -> {
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new IOException("Cannot open output stream");
                LibraryBackup.Counts c = new LibraryBackup(SettingsActivity.this)
                        .exportEncryptedToStream(os, password);
                runOnUiThread(() -> {
                    Toast.makeText(SettingsActivity.this,
                            getString(R.string.backup_enc_exported) + " (" + c.total() + ")",
                            Toast.LENGTH_LONG).show();
                    refreshUi();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(SettingsActivity.this,
                        getString(R.string.backup_failed) + ": " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        });
    }

    private void decryptAndPreviewBackup(final byte[] encryptedBytes, final String password) {
        Toast.makeText(this, R.string.backup_working, Toast.LENGTH_SHORT).show();
        ioExecutor.execute(() -> {
            try {
                JSONObject root = new LibraryBackup(SettingsActivity.this)
                        .decryptEncryptedBytes(encryptedBytes, password);
                LibraryBackup.Counts previewCounts = LibraryBackup.countsOf(root);
                runOnUiThread(() -> {
                    if (composeController != null) {
                        composeController.showRestoreConfirmation(root, previewCounts);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(SettingsActivity.this,
                        getString(R.string.backup_enc_decrypt_failed),
                        Toast.LENGTH_LONG).show());
            }
        });
    }

    private void applyRestoreJson(JSONObject root, boolean merge) {
        Toast.makeText(this, R.string.backup_working, Toast.LENGTH_SHORT).show();
        ioExecutor.execute(() -> {
            try {
                LibraryBackup.Counts applied = new LibraryBackup(SettingsActivity.this).importFromJson(root, merge);
                runOnUiThread(() -> {
                    Toast.makeText(SettingsActivity.this, getString(R.string.backup_imported) + " (" + applied.total() + ")", Toast.LENGTH_LONG).show();
                    refreshStatsAsync();
                    refreshUi();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(SettingsActivity.this, getString(R.string.backup_failed) + ": " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (pendingEncryptedExportPassword != null) {
            outState.putString(STATE_PENDING_ENC_PW, pendingEncryptedExportPassword);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatsAsync();
        refreshUi();
    }

    @Override
    protected void onPause() {
        super.onPause();
        adminUnlocked = false;
        refreshUi();
    }

    @Override
    protected void onDestroy() {
        ioExecutor.shutdownNow();
        super.onDestroy();
    }
}
