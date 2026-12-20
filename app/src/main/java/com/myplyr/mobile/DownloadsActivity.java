package com.myplyr.mobile;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.media3.common.util.UnstableApi;

import com.myplyr.mobile.compose.DownloadsComposeController;
import com.myplyr.mobile.compose.DownloadsComposeHost;
import com.myplyr.mobile.compose.DownloadsScreenActions;
import com.myplyr.mobile.compose.DownloadsUiState;

import org.json.JSONObject;

import java.io.File;
import java.util.List;
import com.myplyr.mobile.i18n.T;

@OptIn(markerClass = UnstableApi.class)
public class DownloadsActivity extends AppCompatActivity {

    private static final long POLL_INTERVAL_MS = 1200L;
    private static final long SERVICE_SETTLE_CHECK_MS = 450L;

    private DownloadStore store;
    private SettingsStore settingsStore;
    private DownloadsComposeController composeController;

    private String currentFilter = DownloadsComposeHost.FILTER_ALL;
    private String currentQuery = "";
    private boolean isResumed = false;

    private final Handler pollHandler = new Handler(Looper.getMainLooper());
    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            if (!isResumed || isFinishing() || isDestroyed()) {
                return;
            }
            List<JSONObject> rawItems = store.getAll();
            refreshList(rawItems);
            if (DownloadsComposeHost.hasActiveWork(rawItems)) {
                pollHandler.postDelayed(this, POLL_INTERVAL_MS);
            }
        }
    };

    private final Runnable serviceSettleCheckTask = new Runnable() {
        @Override
        public void run() {
            if (!isResumed || isFinishing() || isDestroyed()) {
                return;
            }
            pollHandler.removeCallbacks(pollTask);
            pollHandler.post(pollTask);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        setTheme(settingsStore.getThemeResId());
        super.onCreate(savedInstanceState);

        store = DownloadStore.getInstance(this);
        composeController = DownloadsComposeHost.attach(
                this,
                buildUiState(store.getAll()),
                createActions()
        );
    }

    private DownloadsUiState buildUiState(List<JSONObject> rawItems) {
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        return DownloadsComposeHost.buildState(
                this,
                themeId,
                rawItems,
                currentFilter,
                currentQuery
        );
    }

    private void refreshList() {
        if (store != null) {
            refreshList(store.getAll());
        }
    }

    private void refreshList(List<JSONObject> rawItems) {
        if (composeController != null && !isFinishing() && !isDestroyed()) {
            composeController.updateState(buildUiState(rawItems));
        }
    }

    private void triggerPollingImmediate() {
        pollHandler.removeCallbacks(pollTask);
        pollHandler.removeCallbacks(serviceSettleCheckTask);
        if (isResumed && !isFinishing() && !isDestroyed()) {
            pollHandler.post(pollTask);
        }
    }

    private void triggerPollingAfterServiceAction() {
        refreshList();
        pollHandler.removeCallbacks(pollTask);
        pollHandler.removeCallbacks(serviceSettleCheckTask);
        if (isResumed && !isFinishing() && !isDestroyed()) {
            pollHandler.post(pollTask);
            pollHandler.postDelayed(serviceSettleCheckTask, SERVICE_SETTLE_CHECK_MS);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isResumed = true;
        triggerPollingImmediate();
    }

    @Override
    protected void onPause() {
        isResumed = false;
        pollHandler.removeCallbacks(pollTask);
        pollHandler.removeCallbacks(serviceSettleCheckTask);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        pollHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private DownloadsScreenActions createActions() {
        return new DownloadsScreenActions() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onPlay(@NonNull JSONObject item) {
                playDownloadItem(item);
            }

            @Override
            public void onPause(long downloadId) {
                DownloadHelper.pauseDownload(DownloadsActivity.this, downloadId);
                triggerPollingAfterServiceAction();
            }

            @Override
            public void onResume(long downloadId) {
                DownloadHelper.resumeDownload(DownloadsActivity.this, downloadId);
                triggerPollingAfterServiceAction();
            }

            @Override
            public void onCompress(long downloadId, @NonNull String targetQuality) {
                DownloadHelper.compressExistingDownload(DownloadsActivity.this, downloadId, targetQuality);
                Toast.makeText(DownloadsActivity.this,
                        getString(R.string.download_compress_started, targetQuality),
                        Toast.LENGTH_SHORT).show();
                triggerPollingAfterServiceAction();
            }

            @Override
            public void onShare(@NonNull JSONObject item) {
                shareDownloadItem(item);
            }

            @Override
            public void onDelete(@NonNull JSONObject item) {
                long downloadId = getDownloadId(item);
                DownloadHelper.cancelDownload(DownloadsActivity.this, downloadId);
                store.delete(downloadId);
                refreshList();
            }

            @Override
            public void onQueryChange(@NonNull String query) {
                currentQuery = query;
                refreshList();
            }

            @Override
            public void onFilterChange(@NonNull String filter) {
                String normalized = DownloadsComposeHost.normalizeFilter(filter);
                if (currentFilter.equals(normalized)) return;
                currentFilter = normalized;
                refreshList();
            }

            @Override
            public void onPauseAll() {
                List<JSONObject> items = store.getAll();
                int count = 0;
                for (JSONObject item : items) {
                    if (item == null) continue;
                    int status = item.optInt("status", DownloadStore.STATUS_PENDING);
                    if (status == DownloadStore.STATUS_RUNNING || status == DownloadStore.STATUS_PENDING) {
                        long id = getDownloadId(item);
                        if (id > 0L) {
                            DownloadHelper.pauseDownload(DownloadsActivity.this, id);
                            count++;
                        }
                    }
                }
                if (count > 0) {
                    Toast.makeText(DownloadsActivity.this, R.string.downloads_paused_all_toast, Toast.LENGTH_SHORT).show();
                }
                triggerPollingAfterServiceAction();
            }

            @Override
            public void onResumeAll() {
                List<JSONObject> items = store.getAll();
                int count = 0;
                for (JSONObject item : items) {
                    if (item == null) continue;
                    int status = item.optInt("status", DownloadStore.STATUS_PENDING);
                    if (status == DownloadStore.STATUS_PAUSED || status == DownloadStore.STATUS_FAILED) {
                        long id = getDownloadId(item);
                        if (id > 0L) {
                            DownloadHelper.resumeDownload(DownloadsActivity.this, id);
                            count++;
                        }
                    }
                }
                if (count > 0) {
                    Toast.makeText(DownloadsActivity.this, R.string.downloads_resumed_all_toast, Toast.LENGTH_SHORT).show();
                }
                triggerPollingAfterServiceAction();
            }

            @Override
            public void onClearFailed() {
                List<JSONObject> items = store.getAll();
                int cleared = 0;
                for (JSONObject item : items) {
                    if (item == null) continue;
                    int status = item.optInt("status", DownloadStore.STATUS_PENDING);
                    if (status == DownloadStore.STATUS_FAILED) {
                        long id = getDownloadId(item);
                        if (id > 0L) {
                            store.delete(id);
                            cleared++;
                        }
                    }
                }
                if (cleared > 0) {
                    Toast.makeText(DownloadsActivity.this, R.string.downloads_cleared_failed_toast, Toast.LENGTH_SHORT).show();
                }
                refreshList();
            }
        };
    }

    private static long getDownloadId(JSONObject item) {
        if (item == null) return 0L;
        long id = item.optLong("downloadId", 0L);
        if (id <= 0) {
            id = item.optLong("id", 0L);
        }
        return id;
    }

    private void playDownloadItem(JSONObject item) {
        String filePath = item.optString("filePath");
        String localUri = item.optString("localUri");
        String title = item.optString("title", T.tr("فيديو محمل", "Downloaded video"));
        String series = item.optString("series", "");
        String ep = item.optString("ep", "");

        File f = (filePath != null && !filePath.isEmpty()) ? new File(filePath) : null;
        if (f != null && f.exists() && f.length() > 0) {
            Intent intent = new Intent(this, PlayerActivity.class);
            intent.putExtra("url", Uri.fromFile(f).toString());
            intent.putExtra("name", title);
            attachEpisodeSyncExtras(intent, series, ep);
            startActivity(intent);
        } else if (localUri != null && !localUri.isEmpty()) {
            Intent intent = new Intent(this, PlayerActivity.class);
            intent.putExtra("url", localUri);
            intent.putExtra("name", title);
            attachEpisodeSyncExtras(intent, series, ep);
            startActivity(intent);
        } else {
            Toast.makeText(this, R.string.download_file_not_found, Toast.LENGTH_SHORT).show();
        }
    }

    private static void attachEpisodeSyncExtras(Intent intent, String series, String ep) {
        if (series != null && !series.trim().isEmpty()) {
            intent.putExtra("series", series.trim());
        }
        if (ep != null && !ep.trim().isEmpty()) {
            intent.putExtra("ep_num", ep.trim());
        }
        if (series != null && !series.trim().isEmpty() && ep != null && !ep.trim().isEmpty()) {
            intent.putExtra("key", series.trim() + "|" + ep.trim());
        }
    }

    private void shareDownloadItem(JSONObject item) {
        String filePath = item.optString("filePath");
        if (filePath != null && !filePath.isEmpty()) {
            File f = new File(filePath);
            if (f.exists()) {
                try {
                    Uri contentUri = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
                            ? FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f)
                            : Uri.fromFile(f);

                    Intent shareIntent = new Intent(Intent.ACTION_SEND);
                    shareIntent.setType("video/*");
                    shareIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
                    shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(shareIntent, getString(R.string.iptv_share)));
                    return;
                } catch (Exception ignored) {
                }
            }
        }
        String url = item.optString("url");
        if (!url.isEmpty()) {
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_TEXT, url);
            startActivity(Intent.createChooser(intent, getString(R.string.iptv_share)));
        }
    }
}
