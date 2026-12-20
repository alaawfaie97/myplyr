package com.myplyr.mobile;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.myplyr.mobile.compose.StremioChipUi;
import com.myplyr.mobile.compose.StremioComposeController;
import com.myplyr.mobile.compose.StremioComposeHost;
import com.myplyr.mobile.compose.StremioContinueUi;
import com.myplyr.mobile.compose.StremioPosterUi;
import com.myplyr.mobile.compose.StremioScreenActions;
import com.myplyr.mobile.compose.StremioSettingsSnapshot;
import com.myplyr.mobile.compose.StremioShelfUi;
import com.myplyr.mobile.compose.StremioStatePanelUi;
import com.myplyr.mobile.compose.StremioUiState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import com.myplyr.mobile.i18n.T;

/**
 * Main Stremio catalog browser hosted in Jetpack Compose Material 3.
 */
public class StremioActivity extends AppCompatActivity {

    public static final String EXTRA_OPEN_ADDONS = "open_addons";

    private static final String MODE_DISCOVER = "discover";
    private static final String MODE_MOVIES = "movie";
    private static final String MODE_SERIES = "series";
    private static final String MODE_LIBRARY = "library";

    private static final int MAX_DISCOVER_SHELVES = 10;
    private static final long SEARCH_DEBOUNCE_MS = 350L;

    private static final class CatalogRef {
        @NonNull final StremioModels.AddonManifest addon;
        @NonNull final StremioModels.CatalogDef catalog;
        @NonNull final String key;

        CatalogRef(@NonNull StremioModels.AddonManifest addon,
                   @NonNull StremioModels.CatalogDef catalog) {
            this.addon = addon;
            this.catalog = catalog;
            this.key = addon.transportUrl + "|" + catalog.type + "|" + catalog.id;
        }
    }

    private StremioStore store;
    private SettingsStore settingsStore;
    private StremioComposeController composeController;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "myplyr-stremio-ui");
        t.setDaemon(true);
        return t;
    });

    private String currentMode = MODE_DISCOVER;
    private boolean inSearchMode = false;
    private String searchQueryInput = "";
    private String lastSearchQuery = "";
    @Nullable private Runnable pendingSearchRunnable;

    private final List<CatalogRef> currentCatalogRefs = new ArrayList<>();
    @Nullable private CatalogRef activeCatalogRef;
    private String activeGenre = "";
    private int currentSkip = 0;
    private boolean canLoadMore = false;
    private boolean isLoadingPage = false;
    private int loadToken = 0;

    private List<StremioModels.ContinueWatchingItem> continueItems = new ArrayList<>();
    private final List<StremioAdapters.ShelfItem> discoverShelves = new ArrayList<>();
    private final List<StremioModels.MetaPreview> rawGridItems = new ArrayList<>();
    private final Set<String> seenGridKeys = new LinkedHashSet<>();

    private boolean showTypeBadgeInGrid = false;
    private String searchHeaderText = "";
    private boolean isLoadingCenter = false;
    private String loadingCenterText = "";
    @Nullable private StremioStatePanelUi statePanel = null;
    @Nullable private Runnable statePrimaryAction = null;
    @Nullable private Runnable stateSecondaryAction = null;
    private String torrentCacheUsageText = "...";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        setTheme(settingsStore.getThemeResId());
        super.onCreate(savedInstanceState);

        store = StremioStore.get(this);

        composeController = StremioComposeHost.attach(
                this,
                buildUiState(),
                createActions()
        );

        loadCurrentMode();
        handleIncomingIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshContinueWatching();
        if (!inSearchMode && MODE_LIBRARY.equals(currentMode)) {
            loadLibraryMode();
        } else {
            refreshUi();
        }
    }

    @Override
    protected void onDestroy() {
        if (pendingSearchRunnable != null) {
            mainHandler.removeCallbacks(pendingSearchRunnable);
            pendingSearchRunnable = null;
        }
        mainHandler.removeCallbacksAndMessages(null);
        executor.shutdownNow();
        super.onDestroy();
    }

    private StremioUiState buildUiState() {
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        List<StremioContinueUi> cwUi = StremioComposeHost.mapContinueWatching(continueItems);

        List<StremioShelfUi> shelvesUi = new ArrayList<>(discoverShelves.size());
        for (StremioAdapters.ShelfItem s : discoverShelves) {
            shelvesUi.add(new StremioShelfUi(
                    s,
                    s.title,
                    s.subtitle,
                    StremioComposeHost.mapPosters(this, s.items)
            ));
        }

        List<StremioChipUi> catChips = new ArrayList<>(currentCatalogRefs.size());
        boolean multiAddons = hasMultipleCatalogAddons(currentCatalogRefs);
        for (CatalogRef ref : currentCatalogRefs) {
            String label = formatCatalogTitle(ref.catalog);
            if (multiAddons && !ref.addon.name.isEmpty()) {
                label = label + " · " + ref.addon.name;
            }
            catChips.add(new StremioChipUi(ref.key, label));
        }

        List<StremioChipUi> genreChips = new ArrayList<>();
        if (activeCatalogRef != null && !activeCatalogRef.catalog.genres.isEmpty()) {
            genreChips.add(new StremioChipUi("", getString(R.string.stremio_genre_all)));
            for (String g : activeCatalogRef.catalog.genres) {
                genreChips.add(new StremioChipUi(g, g));
            }
        }

        List<StremioPosterUi> gridUi = StremioComposeHost.mapPosters(this, rawGridItems);

        StremioSettingsSnapshot settingsSnap = store != null
                ? new StremioSettingsSnapshot(
                        store.getStreamingServerUrl(),
                        store.isP2pEnabled(),
                        store.isAutoFetchSubsEnabled(),
                        store.getPreferredSubLang(),
                        store.getTorrentCacheMaxMb(),
                        torrentCacheUsageText
                )
                : new StremioSettingsSnapshot();

        return new StremioUiState(
                themeId,
                currentMode,
                inSearchMode,
                searchQueryInput,
                searchHeaderText,
                cwUi,
                shelvesUi,
                catChips,
                activeCatalogRef != null ? activeCatalogRef.key : "",
                genreChips,
                activeGenre,
                showTypeBadgeInGrid,
                gridUi,
                canLoadMore,
                isLoadingCenter,
                loadingCenterText,
                isLoadingPage,
                statePanel,
                settingsSnap
        );
    }

    private void refreshUi() {
        if (composeController != null && !isFinishing() && !isDestroyed()) {
            composeController.updateState(buildUiState());
        }
    }

    private StremioScreenActions createActions() {
        return new StremioScreenActions() {
            @Override
            public void onBack() {
                UiPolish.finishSmooth(StremioActivity.this);
            }

            @Override
            public void onOpenAddons() {
                openAddonsDialog();
            }

            @Override
            public void onOpenLanSync() {
                LanSyncDialog.show(StremioActivity.this, StremioActivity.this::onExternalDataChanged);
            }

            @Override
            public void onOpenTrakt() {
                TraktDialog.show(StremioActivity.this, StremioActivity.this::onExternalDataChanged);
            }

            @Override
            public void onRefresh() {
                if (inSearchMode && !lastSearchQuery.isEmpty()) {
                    executeSearch(lastSearchQuery);
                } else {
                    loadCurrentMode();
                }
            }

            @Override
            public void onSearchInputChanged(@NonNull String query) {
                searchQueryInput = query;
                if (pendingSearchRunnable != null) {
                    mainHandler.removeCallbacks(pendingSearchRunnable);
                    pendingSearchRunnable = null;
                }
                if (query.trim().isEmpty()) {
                    if (inSearchMode) {
                        exitSearchMode();
                    } else {
                        refreshUi();
                    }
                } else {
                    refreshUi();
                    final String trimmed = query.trim();
                    pendingSearchRunnable = () -> {
                        pendingSearchRunnable = null;
                        executeSearch(trimmed);
                    };
                    mainHandler.postDelayed(pendingSearchRunnable, SEARCH_DEBOUNCE_MS);
                }
            }

            @Override
            public void onSearchSubmitted(@NonNull String query) {
                if (query.isEmpty()) return;
                if (pendingSearchRunnable != null) {
                    mainHandler.removeCallbacks(pendingSearchRunnable);
                    pendingSearchRunnable = null;
                }
                executeSearch(query);
            }

            @Override
            public void onSelectMode(@NonNull String mode) {
                switchMode(mode, null);
            }

            @Override
            public void onSelectCatalog(@NonNull String catalogKey) {
                for (CatalogRef ref : currentCatalogRefs) {
                    if (ref.key.equals(catalogKey)) {
                        activeCatalogRef = ref;
                        activeGenre = "";
                        loadActiveCatalogPage(true);
                        break;
                    }
                }
            }

            @Override
            public void onSelectGenre(@NonNull String genre) {
                if (!genre.equals(activeGenre)) {
                    activeGenre = genre;
                    loadActiveCatalogPage(true);
                }
            }

            @Override
            public void onSeeAllShelf(@NonNull StremioAdapters.ShelfItem shelf) {
                expandShelfToGrid(shelf);
            }

            @Override
            public void onPosterClick(@NonNull StremioModels.MetaPreview item) {
                openDetails(item);
            }

            @Override
            public void onContinueClick(@NonNull StremioModels.ContinueWatchingItem item) {
                openContinueWatchingItem(item);
            }

            @Override
            public void onRemoveContinueWatching(@NonNull StremioModels.ContinueWatchingItem item) {
                store.removeContinueWatching(item.stremioId);
                refreshContinueWatching();
                Toast.makeText(StremioActivity.this, R.string.stremio_continue_removed_toast, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onLoadMore() {
                if (!inSearchMode && canLoadMore && !isLoadingPage) {
                    loadActiveCatalogPage(false);
                }
            }

            @Override
            public void onStatePrimaryAction() {
                if (statePrimaryAction != null) statePrimaryAction.run();
            }

            @Override
            public void onStateSecondaryAction() {
                if (stateSecondaryAction != null) stateSecondaryAction.run();
            }

            @Override
            public void onSaveStremioSettings(@NonNull String serverUrl, boolean p2pEnabled,
                                              boolean autoSubs, @NonNull String preferredLang,
                                              int torrentCacheMaxMb) {
                store.setStreamingServerUrl(serverUrl);
                store.setP2pEnabled(p2pEnabled);
                store.setAutoFetchSubsEnabled(autoSubs);
                store.setPreferredSubLang(preferredLang);
                store.setTorrentCacheMaxMb(torrentCacheMaxMb);
                StremioTorrentStreamer.setMaxCacheMb(torrentCacheMaxMb);
                refreshUi();
                Toast.makeText(StremioActivity.this, R.string.stremio_settings_saved, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onClearTorrentCache() {
                final android.content.Context appCtx = getApplicationContext();
                executor.execute(() -> {
                    long freed = StremioTorrentStreamer.clearCacheAndReturnFreedBytes(appCtx);
                    long remaining = StremioTorrentStreamer.getCacheSizeBytes(appCtx);
                    mainHandler.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        torrentCacheUsageText = DownloadHelper.formatFileSize(remaining);
                        refreshUi();
                        if (freed > 0L) {
                            Toast.makeText(StremioActivity.this,
                                    getString(R.string.stremio_settings_cache_cleared,
                                            DownloadHelper.formatFileSize(freed)),
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(StremioActivity.this,
                                    R.string.stremio_settings_cache_already_empty,
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
                });
            }

            @Override
            public void onRefreshTorrentCacheUsage() {
                final android.content.Context appCtx = getApplicationContext();
                executor.execute(() -> {
                    long bytes = StremioTorrentStreamer.getCacheSizeBytes(appCtx);
                    mainHandler.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        torrentCacheUsageText = DownloadHelper.formatFileSize(bytes);
                        refreshUi();
                    });
                });
            }
        };
    }

    private void handleIncomingIntent(@Nullable Intent intent) {
        if (intent == null) return;

        boolean openAddons = intent.getBooleanExtra(EXTRA_OPEN_ADDONS, false)
                || intent.getBooleanExtra(StremioModels.EXTRA_STREMIO_OPEN_ADDONS, false);
        if (openAddons) {
            intent.removeExtra(EXTRA_OPEN_ADDONS);
            intent.removeExtra(StremioModels.EXTRA_STREMIO_OPEN_ADDONS);
            mainHandler.post(this::openAddonsDialog);
        }

        Uri data = intent.getData();
        if (data != null) {
            String raw = data.toString().trim();
            String lower = raw.toLowerCase(Locale.ROOT);
            boolean isStremioScheme = "stremio".equalsIgnoreCase(data.getScheme());
            boolean isManifestHttp = (lower.startsWith("http://") || lower.startsWith("https://"))
                    && lower.contains("manifest.json");
            if (isStremioScheme || isManifestHttp) {
                intent.setData(null);
                mainHandler.post(() -> StremioAddonsDialog.fetchAndConfirmInstall(
                        StremioActivity.this, raw, this::onAddonsChanged));
            }
        }
    }

    private void switchMode(@NonNull String mode, @Nullable String preselectCatalogKey) {
        if (inSearchMode) {
            inSearchMode = false;
            lastSearchQuery = "";
            searchQueryInput = "";
            searchHeaderText = "";
            if (pendingSearchRunnable != null) {
                mainHandler.removeCallbacks(pendingSearchRunnable);
                pendingSearchRunnable = null;
            }
        }
        currentMode = mode;
        if (preselectCatalogKey != null) {
            prepareCatalogMode(mode, preselectCatalogKey);
        } else {
            loadCurrentMode();
        }
    }

    private void loadCurrentMode() {
        if (MODE_DISCOVER.equals(currentMode)) {
            loadDiscoverMode();
        } else if (MODE_MOVIES.equals(currentMode) || MODE_SERIES.equals(currentMode)) {
            prepareCatalogMode(currentMode, activeCatalogRef != null ? activeCatalogRef.key : null);
        } else if (MODE_LIBRARY.equals(currentMode)) {
            loadLibraryMode();
        }
    }

    private void expandShelfToGrid(@NonNull StremioAdapters.ShelfItem shelf) {
        String targetMode = "series".equalsIgnoreCase(shelf.catalog.type) ? MODE_SERIES : MODE_MOVIES;
        String key = shelf.addon.transportUrl + "|" + shelf.catalog.type + "|" + shelf.catalog.id;
        switchMode(targetMode, key);
    }

    private void loadDiscoverMode() {
        final int token = ++loadToken;
        inSearchMode = false;
        canLoadMore = false;
        isLoadingPage = false;
        searchHeaderText = "";
        hideStatePanel();

        continueItems = new ArrayList<>(store.getContinueWatching());
        discoverShelves.clear();

        List<CatalogRef> refs = collectBrowsableCatalogs(null);
        if (refs.isEmpty()) {
            isLoadingCenter = false;
            if (!continueItems.isEmpty()) {
                hideStatePanel();
            } else {
                showStatePanel(R.drawable.ic_stremio_addon,
                        getString(R.string.stremio_addons),
                        getString(R.string.stremio_empty_catalogs_installed),
                        getString(R.string.stremio_open_addons), this::openAddonsDialog,
                        null, null);
            }
            refreshUi();
            return;
        }

        int shelfCount = Math.min(refs.size(), MAX_DISCOVER_SHELVES);
        List<CatalogRef> targets = refs.subList(0, shelfCount);
        boolean multipleAddons = hasMultipleCatalogAddons(targets);

        if (continueItems.isEmpty()) {
            isLoadingCenter = true;
            loadingCenterText = getString(R.string.stremio_loading_discover);
        } else {
            isLoadingCenter = false;
        }
        refreshUi();

        final AtomicInteger completed = new AtomicInteger(0);
        final AtomicInteger populated = new AtomicInteger(0);

        for (int i = 0; i < targets.size(); i++) {
            final int shelfOrder = i;
            final CatalogRef ref = targets.get(i);
            executor.execute(() -> {
                List<StremioModels.MetaPreview> fetched = null;
                try {
                    fetched = StremioClient.fetchCatalog(ref.addon, ref.catalog.type, ref.catalog.id, null, null, 0);
                } catch (Throwable ignored) {
                }
                final List<StremioModels.MetaPreview> result = fetched;
                int done = completed.incrementAndGet();
                mainHandler.post(() -> {
                    if (isUiStale(token)) return;
                    if (result != null && !result.isEmpty()) {
                        populated.incrementAndGet();
                        isLoadingCenter = false;
                        String title = formatCatalogTitle(ref.catalog);
                        String subtitle = multipleAddons ? ref.addon.name : "";
                        upsertDiscoverShelf(new StremioAdapters.ShelfItem(
                                shelfOrder, ref.addon, ref.catalog, title, subtitle, result));
                    }
                    if (done >= targets.size()) {
                        isLoadingCenter = false;
                        if (populated.get() == 0 && continueItems.isEmpty()) {
                            showStatePanel(R.drawable.ic_stremio,
                                    getString(R.string.stremio_error_load_title),
                                    getString(R.string.stremio_error_load_body),
                                    getString(R.string.stremio_retry), this::loadDiscoverMode,
                                    getString(R.string.stremio_open_addons), this::openAddonsDialog);
                        }
                    }
                    refreshUi();
                });
            });
        }
    }

    private void upsertDiscoverShelf(@NonNull StremioAdapters.ShelfItem shelf) {
        String key = shelf.addon.transportUrl + "|" + shelf.catalog.type + "|" + shelf.catalog.id;
        for (int i = 0; i < discoverShelves.size(); i++) {
            StremioAdapters.ShelfItem cur = discoverShelves.get(i);
            String curKey = cur.addon.transportUrl + "|" + cur.catalog.type + "|" + cur.catalog.id;
            if (key.equals(curKey)) {
                discoverShelves.set(i, shelf);
                return;
            }
        }
        int insertPos = discoverShelves.size();
        for (int i = 0; i < discoverShelves.size(); i++) {
            if (shelf.orderIndex < discoverShelves.get(i).orderIndex) {
                insertPos = i;
                break;
            }
        }
        discoverShelves.add(insertPos, shelf);
    }

    private void prepareCatalogMode(@NonNull String type, @Nullable String preferredKey) {
        searchHeaderText = "";
        showTypeBadgeInGrid = false;
        hideStatePanel();

        currentCatalogRefs.clear();
        currentCatalogRefs.addAll(collectBrowsableCatalogs(type));

        if (currentCatalogRefs.isEmpty()) {
            rawGridItems.clear();
            seenGridKeys.clear();
            canLoadMore = false;
            isLoadingCenter = false;
            showStatePanel(R.drawable.ic_stremio_addon,
                    getString(R.string.stremio_addons),
                    getString(R.string.stremio_empty_catalogs_installed),
                    getString(R.string.stremio_open_addons), this::openAddonsDialog,
                    null, null);
            refreshUi();
            return;
        }

        CatalogRef chosen = currentCatalogRefs.get(0);
        if (preferredKey != null) {
            for (CatalogRef ref : currentCatalogRefs) {
                if (preferredKey.equals(ref.key)) {
                    chosen = ref;
                    break;
                }
            }
        }
        activeCatalogRef = chosen;
        activeGenre = "";
        loadActiveCatalogPage(true);
    }

    private void loadActiveCatalogPage(boolean reset) {
        if (activeCatalogRef == null) return;
        final CatalogRef target = activeCatalogRef;
        final String genre = activeGenre;

        if (reset) {
            currentSkip = 0;
            canLoadMore = false;
            isLoadingPage = true;
            rawGridItems.clear();
            seenGridKeys.clear();
            hideStatePanel();
            isLoadingCenter = true;
            loadingCenterText = getString(R.string.stremio_loading_catalog);
            refreshUi();
        } else {
            if (isLoadingPage || !canLoadMore) return;
            isLoadingPage = true;
            refreshUi();
        }

        final int token = reset ? ++loadToken : loadToken;
        final int reqSkip = currentSkip;

        executor.execute(() -> {
            try {
                List<StremioModels.MetaPreview> items = StremioClient.fetchCatalog(
                        target.addon,
                        target.catalog.type,
                        target.catalog.id,
                        null,
                        genre.isEmpty() ? null : genre,
                        reqSkip);
                mainHandler.post(() -> {
                    if (isUiStale(token)) return;
                    isLoadingPage = false;
                    isLoadingCenter = false;

                    if (reset) {
                        setGridItems(items);
                    } else {
                        int added = appendGridItems(items);
                        if (added == 0) {
                            canLoadMore = false;
                            refreshUi();
                            return;
                        }
                    }

                    currentSkip = rawGridItems.size();
                    canLoadMore = target.catalog.supportsSkip && items != null && items.size() >= 15;

                    if (rawGridItems.isEmpty()) {
                        showStatePanel(R.drawable.ic_stremio,
                                getString(R.string.stremio_empty_catalog),
                                "",
                                getString(R.string.stremio_retry), () -> loadActiveCatalogPage(true),
                                null, null);
                    } else {
                        hideStatePanel();
                    }
                    refreshUi();
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    if (isUiStale(token)) return;
                    isLoadingPage = false;
                    isLoadingCenter = false;
                    if (reset && rawGridItems.isEmpty()) {
                        canLoadMore = false;
                        showStatePanel(R.drawable.ic_stremio,
                                getString(R.string.stremio_error_load_title),
                                getString(R.string.stremio_error_load_body),
                                getString(R.string.stremio_retry), () -> loadActiveCatalogPage(true),
                                getString(R.string.stremio_open_addons), this::openAddonsDialog);
                    } else {
                        canLoadMore = false;
                    }
                    refreshUi();
                });
            }
        });
    }

    private void loadLibraryMode() {
        ++loadToken;
        inSearchMode = false;
        canLoadMore = false;
        isLoadingPage = false;
        isLoadingCenter = false;
        searchHeaderText = "";

        List<StremioModels.MetaPreview> lib = store.getLibrary();
        showTypeBadgeInGrid = true;
        setGridItems(lib);

        if (lib.isEmpty()) {
            showStatePanel(R.drawable.ic_star_outline,
                    getString(R.string.stremio_tab_library),
                    getString(R.string.stremio_empty_library),
                    getString(R.string.stremio_tab_discover), () -> switchMode(MODE_DISCOVER, null),
                    null, null);
        } else {
            hideStatePanel();
        }
        refreshUi();
    }

    private void executeSearch(@NonNull String query) {
        final int token = ++loadToken;
        inSearchMode = true;
        lastSearchQuery = query;
        canLoadMore = false;
        isLoadingPage = false;
        hideStatePanel();

        showTypeBadgeInGrid = true;
        setGridItems(Collections.emptyList());
        searchHeaderText = "";
        isLoadingCenter = true;
        loadingCenterText = getString(R.string.stremio_loading_search);
        refreshUi();

        final List<StremioModels.AddonManifest> enabledAddons = store.getEnabledAddons();
        executor.execute(() -> {
            List<StremioModels.MetaPreview> results =
                    StremioClient.searchCatalogsParallel(enabledAddons, null, query);
            mainHandler.post(() -> {
                if (isUiStale(token)) return;
                isLoadingCenter = false;
                if (results.isEmpty()) {
                    searchHeaderText = "";
                    showStatePanel(R.drawable.ic_search,
                            getString(R.string.stremio_search_empty, query),
                            "",
                            getString(R.string.stremio_retry), () -> executeSearch(query),
                            getString(R.string.stremio_open_addons), this::openAddonsDialog);
                } else {
                    hideStatePanel();
                    searchHeaderText = getString(R.string.stremio_search_results_header, query, results.size());
                    setGridItems(results);
                }
                refreshUi();
            });
        });
    }

    private void exitSearchMode() {
        inSearchMode = false;
        lastSearchQuery = "";
        searchHeaderText = "";
        loadCurrentMode();
    }

    private void setGridItems(@Nullable List<StremioModels.MetaPreview> list) {
        rawGridItems.clear();
        seenGridKeys.clear();
        appendGridItems(list);
    }

    private int appendGridItems(@Nullable List<StremioModels.MetaPreview> more) {
        if (more == null || more.isEmpty()) return 0;
        int added = 0;
        for (StremioModels.MetaPreview m : more) {
            if (m == null) continue;
            String key = m.type.toLowerCase(Locale.ROOT) + ":" + m.id;
            if (seenGridKeys.add(key)) {
                rawGridItems.add(m);
                added++;
            }
        }
        return added;
    }

    private void openDetails(@NonNull StremioModels.MetaPreview item) {
        Intent intent = new Intent(this, StremioDetailsActivity.class);
        intent.putExtra(StremioModels.EXTRA_STREMIO_TYPE, item.type);
        intent.putExtra(StremioModels.EXTRA_STREMIO_ID, item.id);
        intent.putExtra(StremioModels.EXTRA_STREMIO_TITLE, item.name);
        intent.putExtra(StremioModels.EXTRA_STREMIO_POSTER, item.poster);
        intent.putExtra(StremioModels.EXTRA_STREMIO_BACKGROUND, item.background);
        UiPolish.startSmooth(this, intent);
    }

    private void refreshContinueWatching() {
        if (store == null) return;
        continueItems = new ArrayList<>(store.getContinueWatching());
        refreshUi();
    }

    private void openContinueWatchingItem(@NonNull StremioModels.ContinueWatchingItem item) {
        String targetId = !item.imdbId.isEmpty() ? item.imdbId : item.stremioId;
        Intent intent = new Intent(this, StremioDetailsActivity.class);
        intent.putExtra(StremioModels.EXTRA_STREMIO_TYPE, item.type);
        intent.putExtra(StremioModels.EXTRA_STREMIO_ID, targetId);
        intent.putExtra(StremioModels.EXTRA_STREMIO_TITLE, item.title);
        intent.putExtra(StremioModels.EXTRA_STREMIO_POSTER, item.poster);
        intent.putExtra(StremioModels.EXTRA_STREMIO_RESUME_MS, item.posMs);
        if (!item.bingeGroup.isEmpty()) {
            intent.putExtra(StremioModels.EXTRA_STREMIO_BINGE_GROUP, item.bingeGroup);
        }
        if ("series".equalsIgnoreCase(item.type) && item.episode > 0) {
            intent.putExtra(StremioModels.EXTRA_STREMIO_SEASON, item.season);
            intent.putExtra(StremioModels.EXTRA_STREMIO_EPISODE, item.episode);
        }
        UiPolish.startSmooth(this, intent);
    }

    private void onExternalDataChanged() {
        if (isFinishing() || isDestroyed()) return;
        continueItems = new ArrayList<>(store.getContinueWatching());
        if (inSearchMode && !lastSearchQuery.isEmpty()) {
            executeSearch(lastSearchQuery);
        } else {
            loadCurrentMode();
        }
    }

    private void openAddonsDialog() {
        StremioAddonsDialog.show(this, this::onAddonsChanged);
    }

    private void onAddonsChanged() {
        if (isFinishing() || isDestroyed()) return;
        if (inSearchMode && !lastSearchQuery.isEmpty()) {
            executeSearch(lastSearchQuery);
        } else {
            loadCurrentMode();
        }
    }

    @NonNull
    private List<CatalogRef> collectBrowsableCatalogs(@Nullable String typeFilter) {
        List<CatalogRef> out = new ArrayList<>();
        for (StremioModels.AddonManifest addon : store.getEnabledAddons()) {
            if (addon.baseUrl.isEmpty()) continue;
            for (StremioModels.CatalogDef cat : addon.getBrowsableCatalogs(typeFilter)) {
                out.add(new CatalogRef(addon, cat));
            }
        }
        return out;
    }

    private static boolean hasMultipleCatalogAddons(@NonNull List<CatalogRef> refs) {
        String first = null;
        for (CatalogRef r : refs) {
            if (first == null) {
                first = r.addon.transportUrl;
            } else if (!first.equals(r.addon.transportUrl)) {
                return true;
            }
        }
        return false;
    }

    @NonNull
    private String formatCatalogTitle(@NonNull StremioModels.CatalogDef cat) {
        if ("top".equalsIgnoreCase(cat.id) && "Popular".equalsIgnoreCase(cat.name)) {
            return "series".equalsIgnoreCase(cat.type) ? T.tr("مسلسلات شائعة", "Popular series") : T.tr("أفلام شائعة", "Popular movies");
        }
        if ("imdbRating".equalsIgnoreCase(cat.id) && "Featured".equalsIgnoreCase(cat.name)) {
            return "series".equalsIgnoreCase(cat.type) ? T.tr("الأعلى تقييماً — مسلسلات", "Top rated — series") : T.tr("الأعلى تقييماً — أفلام", "Top rated — movies");
        }
        String typeSuffix = "series".equalsIgnoreCase(cat.type)
                ? getString(R.string.stremio_type_series)
                : ("movie".equalsIgnoreCase(cat.type) ? getString(R.string.stremio_type_movie) : cat.type);
        if (cat.name.isEmpty()) return typeSuffix;
        if (cat.name.contains("أفلام") || cat.name.contains("مسلسلات")
                || cat.name.toLowerCase(Locale.ROOT).contains("movie")
                || cat.name.toLowerCase(Locale.ROOT).contains("series")) {
            return cat.name;
        }
        return cat.name + " · " + typeSuffix;
    }

    private void showStatePanel(int iconRes,
                                @NonNull String title,
                                @NonNull String body,
                                @Nullable String primaryLabel,
                                @Nullable Runnable primaryAction,
                                @Nullable String secondaryLabel,
                                @Nullable Runnable secondaryAction) {
        statePanel = new StremioStatePanelUi(iconRes, title, body, primaryLabel, secondaryLabel);
        statePrimaryAction = primaryAction;
        stateSecondaryAction = secondaryAction;
    }

    private void hideStatePanel() {
        statePanel = null;
        statePrimaryAction = null;
        stateSecondaryAction = null;
    }

    private boolean isUiStale(int token) {
        return token != loadToken || isFinishing() || isDestroyed();
    }
}
