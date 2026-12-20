package com.myplyr.mobile;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.media3.common.util.UnstableApi;

import com.myplyr.mobile.compose.LocalMediaActions;
import com.myplyr.mobile.compose.LocalMediaComposeController;
import com.myplyr.mobile.compose.LocalMediaComposeHost;
import com.myplyr.mobile.compose.LocalMediaUiState;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

@OptIn(markerClass = UnstableApi.class)
public class LocalMediaActivity extends AppCompatActivity {

    public static final int SORT_NEWEST = 0;
    public static final int SORT_OLDEST = 1;
    public static final int SORT_SIZE_DESC = 2;
    public static final int SORT_SIZE_ASC = 3;
    public static final int SORT_DURATION_DESC = 4;
    public static final int SORT_NAME_ASC = 5;

    private static final String PREFS_NAME = "local_media_prefs";
    private static final String KEY_SORT = "local_media_sort";

    private SettingsStore settingsStore;
    private SharedPreferences prefs;
    private LocalMediaComposeController composeController;

    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();
    private final AtomicInteger scanGeneration = new AtomicInteger(0);
    private final AtomicBoolean launchingPlayback = new AtomicBoolean(false);
    private final ConcurrentHashMap<String, Boolean> subtitlePresenceByPath = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, File> sidecarFileCache = new ConcurrentHashMap<>();

    private volatile List<JSONObject> cachedHistory = Collections.emptyList();
    private LocalMediaScanner.ScanResult currentScanResult;
    private String currentTab = "videos";
    private int currentSort = SORT_NEWEST;
    private String currentFolder = null;
    private String currentQuery = "";
    private boolean hasPerm = true;
    private boolean isLoading = false;

    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                boolean allGranted = true;
                for (Boolean granted : result.values()) {
                    if (!Boolean.TRUE.equals(granted)) {
                        allGranted = false;
                        break;
                    }
                }
                if (allGranted || hasPermissions()) {
                    hasPerm = true;
                    loadMedia();
                } else {
                    hasPerm = false;
                    isLoading = false;
                    refreshUi();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        setTheme(settingsStore.getThemeResId());
        super.onCreate(savedInstanceState);

        prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        currentSort = prefs.getInt(KEY_SORT, SORT_NEWEST);
        hasPerm = hasPermissions();
        isLoading = hasPerm;
        cachedHistory = safeLoadHistory();

        composeController = LocalMediaComposeHost.attach(
                this,
                buildUiState(),
                createActions()
        );

        if (hasPerm) {
            loadMedia();
        } else {
            requestPermissions();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        launchingPlayback.set(false);
        if (!hasPerm && hasPermissions()) {
            hasPerm = true;
            loadMedia();
        } else {
            cachedHistory = safeLoadHistory();
            refreshUi();
            if (currentScanResult != null) {
                precomputeSidecarsAsync(currentScanResult, scanGeneration.get());
            }
        }
    }

    @Override
    protected void onDestroy() {
        scanGeneration.incrementAndGet();
        bgExecutor.shutdownNow();
        super.onDestroy();
    }

    private LocalMediaUiState buildUiState() {
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        return LocalMediaComposeHost.buildState(
                this,
                themeId,
                hasPerm,
                isLoading,
                getCurrentTabBaseItems(),
                currentQuery,
                currentTab,
                currentSort,
                currentFolder,
                cachedHistory,
                subtitlePresenceByPath
        );
    }

    private void refreshUi() {
        if (composeController != null && !isFinishing() && !isDestroyed()) {
            composeController.updateState(buildUiState());
        }
    }

    private List<JSONObject> safeLoadHistory() {
        try {
            List<JSONObject> list = HistoryStore.getInstance(this).getAll();
            return list != null ? list : Collections.emptyList();
        } catch (Throwable ignored) {
            return Collections.emptyList();
        }
    }

    private LocalMediaActions createActions() {
        return new LocalMediaActions() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onRequestPermissions() {
                requestPermissions();
            }

            @Override
            public void onQueryChange(@NonNull String query) {
                currentQuery = query;
                refreshUi();
            }

            @Override
            public void onTabChange(@NonNull String tab) {
                if (currentTab.equals(tab)) return;
                currentTab = tab;
                currentFolder = null;
                currentQuery = "";
                refreshUi();
            }

            @Override
            public void onSortChange(int sort) {
                if (currentSort == sort) return;
                currentSort = sort;
                prefs.edit().putInt(KEY_SORT, currentSort).apply();
                refreshUi();
            }

            @Override
            public void onFolderSelect(String folderKey) {
                currentFolder = folderKey;
                refreshUi();
            }

            @Override
            public void onRescan() {
                if (!hasPermissions()) {
                    hasPerm = false;
                    refreshUi();
                    requestPermissions();
                    return;
                }
                loadMedia();
            }

            @Override
            public void onMediaClick(@NonNull LocalMediaItem item) {
                launchLocalMediaItem(item);
            }

            @Override
            public void onMediaShare(@NonNull LocalMediaItem item) {
                try {
                    Uri shareUri = item.contentUri;
                    if (shareUri != null && "file".equals(shareUri.getScheme()) && item.path != null) {
                        File f = new File(item.path);
                        if (f.exists()) {
                            shareUri = FileProvider.getUriForFile(LocalMediaActivity.this, getPackageName() + ".fileprovider", f);
                        }
                    }
                    if (shareUri == null) return;

                    Intent shareIntent = new Intent(Intent.ACTION_SEND);
                    shareIntent.setType(item.isVideo ? "video/*" : "audio/*");
                    shareIntent.putExtra(Intent.EXTRA_STREAM, shareUri);
                    shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(shareIntent, getString(R.string.iptv_share)));
                } catch (Exception e) {
                    Toast.makeText(LocalMediaActivity.this, getString(R.string.ui_failed_share_file), Toast.LENGTH_SHORT).show();
                }
            }
        };
    }

    private void launchLocalMediaItem(@NonNull LocalMediaItem item) {
        if (item.contentUri == null) return;
        if (!launchingPlayback.compareAndSet(false, true)) return;

        final Intent intent = new Intent(LocalMediaActivity.this, PlayerActivity.class);
        intent.putExtra("url", item.contentUri.toString());
        intent.putExtra("name", item.title);
        final String path = item.path != null ? item.path.trim() : "";
        if (!path.isEmpty()) {
            intent.putExtra("local_path", path);
        }

        List<JSONObject> history = safeLoadHistory();
        cachedHistory = history;
        long resumePosMs = LocalMediaComposeHost.resolveResumePositionMs(item, history);
        if (resumePosMs > 0L) {
            intent.putExtra("pos", resumePosMs);
        }

        if (!item.isVideo || path.isEmpty()) {
            launchingPlayback.set(false);
            startActivity(intent);
            return;
        }

        final String normKey = LocalMediaComposeHost.normalizePath(path);
        if (subtitlePresenceByPath.containsKey(normKey)) {
            File cachedSub = sidecarFileCache.get(normKey);
            if (cachedSub != null && cachedSub.exists() && cachedSub.isFile()) {
                LocalSubtitleMatcher.attachToPlayerIntent(intent, cachedSub);
            }
            launchingPlayback.set(false);
            startActivity(intent);
            return;
        }

        try {
            bgExecutor.execute(() -> {
                File matched = LocalSubtitleMatcher.findBestSidecarSubtitle(path);
                runOnUiThread(() -> {
                    launchingPlayback.set(false);
                    if (isFinishing() || isDestroyed()) return;
                    if (matched != null && matched.exists() && matched.isFile()) {
                        sidecarFileCache.put(normKey, matched);
                        subtitlePresenceByPath.put(normKey, Boolean.TRUE);
                        LocalSubtitleMatcher.attachToPlayerIntent(intent, matched);
                    } else {
                        subtitlePresenceByPath.put(normKey, Boolean.FALSE);
                    }
                    startActivity(intent);
                });
            });
        } catch (Throwable ignored) {
            launchingPlayback.set(false);
            startActivity(intent);
        }
    }

    private void precomputeSidecarsAsync(@NonNull LocalMediaScanner.ScanResult result, int gen) {
        try {
            bgExecutor.execute(() -> {
                if (gen != scanGeneration.get()) return;
                List<LocalMediaItem> videos = result.videos != null ? new ArrayList<>(result.videos) : Collections.emptyList();
                Map<String, List<File>> dirSubsCache = new HashMap<>();

                for (LocalMediaItem item : videos) {
                    if (gen != scanGeneration.get()) return;
                    if (item == null || !item.isVideo || item.path == null || item.path.trim().isEmpty()) {
                        continue;
                    }
                    File videoFile = new File(item.path.trim());
                    File parent = videoFile.getParentFile();
                    if (parent == null) continue;
                    String parentKey = LocalMediaComposeHost.normalizePath(parent.getAbsolutePath());
                    List<File> dirSubs = dirSubsCache.get(parentKey);
                    if (dirSubs == null) {
                        if (parent.isDirectory() && parent.canRead()) {
                            dirSubs = LocalSubtitleMatcher.collectSubtitleFiles(parent.listFiles());
                        } else {
                            dirSubs = Collections.emptyList();
                        }
                        dirSubsCache.put(parentKey, dirSubs);
                    }

                    String itemKey = LocalMediaComposeHost.normalizePath(item.path);
                    File matched = LocalSubtitleMatcher.findBestSidecarSubtitleFromList(videoFile.getName(), dirSubs);
                    if (matched != null) {
                        sidecarFileCache.put(itemKey, matched);
                        subtitlePresenceByPath.put(itemKey, Boolean.TRUE);
                    } else {
                        sidecarFileCache.remove(itemKey);
                        subtitlePresenceByPath.put(itemKey, Boolean.FALSE);
                    }
                }

                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && gen == scanGeneration.get()) {
                        refreshUi();
                    }
                });
            });
        } catch (Throwable ignored) {
        }
    }

    private List<LocalMediaItem> getCurrentTabBaseItems() {
        if (currentScanResult == null) return new ArrayList<>();
        if ("audio".equals(currentTab)) {
            return currentScanResult.audios;
        } else if ("all".equals(currentTab)) {
            return currentScanResult.all;
        } else {
            return currentScanResult.videos;
        }
    }

    public static String normalizeSearch(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.getDefault())
                .replace('أ', 'ا')
                .replace('إ', 'ا')
                .replace('آ', 'ا')
                .replace('ة', 'ه')
                .replace('ى', 'ي')
                .trim();
    }

    private boolean hasPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
                    || ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED;
        } else {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
    }

    private void requestPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionLauncher.launch(new String[]{
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_AUDIO
            });
        } else {
            permissionLauncher.launch(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE
            });
        }
    }

    private void loadMedia() {
        hasPerm = true;
        isLoading = true;
        final int gen = scanGeneration.incrementAndGet();
        sidecarFileCache.clear();
        subtitlePresenceByPath.clear();
        refreshUi();

        LocalMediaScanner.scanMediaAsync(this, result -> {
            if (isFinishing() || isDestroyed() || gen != scanGeneration.get()) return;
            isLoading = false;
            currentScanResult = result;
            cachedHistory = safeLoadHistory();
            refreshUi();
            precomputeSidecarsAsync(result, gen);
        });
    }
}
