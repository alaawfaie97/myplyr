package com.myplyr.mobile;

import android.content.ComponentCallbacks2;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.util.UnstableApi;

import com.myplyr.mobile.compose.IptvBrowseActions;
import com.myplyr.mobile.compose.IptvBrowseBadgeSnapshot;
import com.myplyr.mobile.compose.IptvBrowseBouquetUi;
import com.myplyr.mobile.compose.IptvBrowseCategoryChipUi;
import com.myplyr.mobile.compose.IptvBrowseComposeController;
import com.myplyr.mobile.compose.IptvBrowseComposeHost;
import com.myplyr.mobile.compose.IptvBrowseItemUi;
import com.myplyr.mobile.compose.IptvBrowsePinPromptUi;
import com.myplyr.mobile.compose.IptvBrowseStatePanelUi;
import com.myplyr.mobile.compose.IptvBrowseUiState;

import org.json.JSONObject;

import java.text.CollationKey;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * شاشة تصفّح IPTV — مستضافة الآن عبر Jetpack Compose + Material 3 مع الحفاظ الكامل على
 * الكاش الذكي، الفيلوفر/المرايا، الفهرس المحلي، البحث الشامل (FTS5)، الفرز، الباقات، والوضع الشبكي/القائمة.
 */
@OptIn(markerClass = UnstableApi.class)
public class IptvBrowseActivity extends AppCompatActivity {

    static final String RECENT_ID = "__recent__";

    private static final int SORT_DEFAULT = IptvBrowseComposeHost.SORT_DEFAULT;
    private static final int SORT_NEWEST = IptvBrowseComposeHost.SORT_NEWEST;
    private static final int SORT_RATING = IptvBrowseComposeHost.SORT_RATING;
    private static final int SORT_NAME = IptvBrowseComposeHost.SORT_NAME;

    private static final int DISPLAY_CACHE_MAX_SIZE = 512;

    private SettingsStore settingsStore;
    private IptvApiClient apiClient;
    private IptvStore store;
    private IptvCatalogCache cache;
    private IptvBrowseComposeController composeController;

    private long subId = -1L;
    private List<String> mirrors;
    private String subType;
    private String server;
    private String username;
    private String password;
    private String m3uUrl;
    private String subName;

    private String currentSection = "live"; // "live", "vod", "series"
    private String currentCategoryId = "all";
    private boolean isGridMode = false;
    private boolean lastLoadFailed = false;
    @Nullable private String lastErrorReason = null;
    private boolean loadingNow = false;
    private String loadingText = "";
    private int loadToken = 0;
    private boolean prefetchStarted = false;
    private final int pageLimit = 400;
    private boolean recentScanRunning = false;
    private int loadedCount = 0;
    private boolean moreAvailable = false;
    private boolean appendingPage = false;
    private int indexOffset = 0;
    private boolean servingFromLocalIndex = false;
    private int currentSort = SORT_DEFAULT;
    private boolean hasLocalIndex = false;
    private int scrollToTopSeq = 0;

    // البحث الشامل
    private final List<IptvModels.Item> searchPool = new ArrayList<>();
    private final List<IptvModels.Item> searchResultsList = new ArrayList<>();
    private boolean indexBuilding = false;
    private boolean searchMode = false;
    private boolean searchLoadInFlight = false;
    private String pendingSearchQuery = null;
    private String searchQuery = "";
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingSearchRunnable = null;
    private int searchGen = 0;
    private final ExecutorService searchExecutor = Executors.newSingleThreadExecutor();
    private boolean searchAllSections = false;

    private long lastItemClickTime = 0L;
    private int loadAllJobId = -1;

    private final List<IptvModels.Category> categoriesList = new ArrayList<>();
    private final List<IptvModels.Category> stripList = new ArrayList<>();
    private final List<IptvModels.Item> baseItemsList = new ArrayList<>();
    private final List<IptvModels.Item> currentItemsList = new ArrayList<>();
    private Map<IptvModels.Category, List<IptvModels.Item>> m3uData;

    private final LinkedHashMap<String, IptvTitleFormatter.DisplayInfo> displayInfoCache =
            new LinkedHashMap<String, IptvTitleFormatter.DisplayInfo>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, IptvTitleFormatter.DisplayInfo> eldest) {
                    return size() > DISPLAY_CACHE_MAX_SIZE;
                }
            };
    private IptvBrowseBadgeSnapshot badgeSnapshot;
    private List<IptvBrowseItemUi> cachedMappedItems = Collections.emptyList();

    @Nullable private IptvBrowseStatePanelUi explicitStatePanel = null;
    @Nullable private IptvModels.Category heavyAllConfirmCategory = null;
    private int pinPromptSeq = 0;
    private boolean pinDialogOpen = false;
    private String pinPromptCategoryName = "";
    @Nullable private Runnable pendingPinAction = null;
    @Nullable private IptvModels.Item itemOptionsTarget = null;

    private ConnectivityManager.NetworkCallback netCallback;
    private boolean pendingAutoRetry = false;

    private final IptvApiClient.OnServerChangeListener serverChangeListener = newWorkingServer -> {
        server = newWorkingServer;
        if (ArabicContent.enabled()) return;
        if (subId > 0 && store != null) {
            store.updateServer(subId, newWorkingServer);
        }
        refreshComposeUi();
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        setTheme(settingsStore.getThemeResId());
        super.onCreate(savedInstanceState);

        store = new IptvStore(this);
        apiClient = new IptvApiClient();
        cache = IptvCatalogCache.get(this);
        cache.preload();

        subId = getIntent().getLongExtra("id", -1L);
        IptvStore.setCurrentSubId(this, subId);
        subType = getIntent().getStringExtra("type");
        if (subType == null) subType = IptvStore.TYPE_XTREAM;
        server = getIntent().getStringExtra("server");
        username = getIntent().getStringExtra("username");
        password = getIntent().getStringExtra("password");
        m3uUrl = getIntent().getStringExtra("url");
        subName = getIntent().getStringExtra("name");

        mirrors = getIntent().getStringArrayListExtra("mirrors");
        if ((mirrors == null || mirrors.isEmpty()) && subId > 0) {
            mirrors = store.getMirrors(subId);
        }
        mirrors = IptvStore.resolveSubscriptionMirrors(server, mirrors);

        currentSort = loadSortPref(currentSection);
        if (IptvStore.TYPE_M3U.equalsIgnoreCase(subType)) {
            searchAllSections = false;
        }
        badgeSnapshot = IptvBrowseComposeHost.loadBadgeSnapshot(this, categoriesList);
        hasLocalIndex = computeHasLocalIndex();

        composeController = IptvBrowseComposeHost.attach(
                this,
                buildUiState(),
                createActions()
        );

        registerNetworkWatcher();

        if (IptvStore.TYPE_M3U.equalsIgnoreCase(subType)) {
            loadM3uContent();
        } else {
            loadXtreamSection(currentSection);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshBadgesAndUi();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && composeController != null && !isFinishing() && !isDestroyed()) {
            refreshBadgesAndUi();
        }
    }

    private void refreshBadgesAndUi() {
        badgeSnapshot = IptvBrowseComposeHost.loadBadgeSnapshot(this, categoriesList);
        hasLocalIndex = computeHasLocalIndex();
        rebuildMappedItems();
        refreshComposeUi();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        boolean critical = level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE
                || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL;
        if (critical || (!searchMode && (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
                || level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))) {
            searchPool.clear();
            displayInfoCache.clear();
        }
    }

    @Override
    protected void onDestroy() {
        unregisterNetworkWatcher();
        if (loadAllJobId > 0) {
            IptvBulkLoader.cancel(loadAllJobId);
        }
        mainHandler.removeCallbacksAndMessages(null);
        searchHandler.removeCallbacksAndMessages(null);
        searchExecutor.shutdownNow();
        searchPool.clear();
        searchResultsList.clear();
        baseItemsList.clear();
        currentItemsList.clear();
        categoriesList.clear();
        stripList.clear();
        displayInfoCache.clear();
        cachedMappedItems = Collections.emptyList();
        m3uData = null;
        super.onDestroy();
    }

    private IptvBrowseUiState buildUiState() {
        boolean isM3u = IptvStore.TYPE_M3U.equalsIgnoreCase(subType);
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        String title = (subName != null && !subName.trim().isEmpty()) ? subName : getString(R.string.iptv_title);
        String subtitle = isM3u ? getString(R.string.iptv_type_m3u) : (server != null ? server : "");
        boolean arabicFilterActive = !ArabicContent.enabled() && ArabicContent.filterOn(this);

        CategoryPrivacyStore privacy = CategoryPrivacyStore.getInstance(this);
        String sSub = String.valueOf(subId);
        List<IptvBrowseCategoryChipUi> chipModels = new ArrayList<>(stripList.size());
        for (IptvModels.Category c : stripList) {
            if (c == null) continue;
            String cid = c.id != null ? c.id : "";
            boolean selected = currentCategoryId != null && currentCategoryId.equals(cid);
            boolean locked = !cid.startsWith("bouquet_") && privacy.isLocked(sSub, cid);
            chipModels.add(new IptvBrowseCategoryChipUi(
                    c,
                    cid,
                    c.name != null ? c.name : "",
                    selected,
                    locked
            ));
        }

        List<BouquetStore.CustomBouquet> rawBouquets = BouquetStore.getBouquets(this, subId);
        List<IptvBrowseBouquetUi> bouquetModels = new ArrayList<>(rawBouquets.size());
        for (BouquetStore.CustomBouquet b : rawBouquets) {
            if (b == null) continue;
            bouquetModels.add(new IptvBrowseBouquetUi(b.id, b.name, b.channelIds.size()));
        }

        String activeBouquetId = (currentCategoryId != null && currentCategoryId.startsWith("bouquet_"))
                ? currentCategoryId.substring("bouquet_".length())
                : null;

        IptvBrowsePinPromptUi pinUi = pinDialogOpen
                ? new IptvBrowsePinPromptUi(pinPromptSeq, pinPromptCategoryName)
                : null;

        return new IptvBrowseUiState(
                themeId,
                title,
                subtitle,
                isM3u,
                ArabicContent.enabled(),
                arabicFilterActive,
                currentSection,
                isGridMode,
                searchQuery,
                searchAllSections,
                searchMode,
                categoriesList.size(),
                chipModels,
                currentSort,
                hasLocalIndex,
                cachedMappedItems,
                loadingNow,
                loadingText,
                moreAvailable,
                appendingPage,
                servingFromLocalIndex,
                explicitStatePanel,
                scrollToTopSeq,
                heavyAllConfirmCategory,
                pinUi,
                itemOptionsTarget,
                activeBouquetId,
                bouquetModels
        );
    }

    private void refreshComposeUi() {
        if (composeController != null && !isFinishing() && !isDestroyed()) {
            composeController.updateState(buildUiState());
        }
    }

    private List<IptvModels.Item> activeDisplayItems() {
        return searchMode ? searchResultsList : currentItemsList;
    }

    private void rebuildMappedItems() {
        if (badgeSnapshot == null) {
            badgeSnapshot = IptvBrowseComposeHost.loadBadgeSnapshot(this, categoriesList);
        }
        cachedMappedItems = IptvBrowseComposeHost.mapItems(
                this,
                activeDisplayItems(),
                badgeSnapshot,
                displayInfoCache
        );
    }

    private boolean computeHasLocalIndex() {
        return !IptvStore.TYPE_M3U.equalsIgnoreCase(subType)
                && IptvSearchIndex.exists(this, subId, currentSection);
    }

    private void updateIndexBadge() {
        hasLocalIndex = computeHasLocalIndex();
        refreshComposeUi();
    }

    private IptvBrowseActions createActions() {
        return new IptvBrowseActions() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onLaunchMultiView() {
                launchMultiView();
            }

            @Override
            public void onToggleGridMode() {
                toggleLayoutMode();
            }

            @Override
            public void onToggleArabicFilter() {
                toggleArabicOnly();
            }

            @Override
            public void onOpenPrepDialog() {
                openPrepDialog();
            }

            @Override
            public void onConfirmLoadAll() {
                startLoadAll();
            }

            @Override
            public void onRefreshSection() {
                if (IptvStore.TYPE_M3U.equalsIgnoreCase(subType)) {
                    loadM3uContent();
                } else {
                    forceRefreshSection(currentSection);
                }
            }

            @Override
            public void onSearchQueryChange(@NonNull String query) {
                handleSearchInputChanged(query);
            }

            @Override
            public void onSearchSubmit(@NonNull String query) {
                if (pendingSearchRunnable != null) {
                    searchHandler.removeCallbacks(pendingSearchRunnable);
                    pendingSearchRunnable = null;
                }
                if (!query.trim().isEmpty()) {
                    runGlobalSearch(query);
                }
            }

            @Override
            public void onToggleSearchScope() {
                if (IptvStore.TYPE_M3U.equalsIgnoreCase(subType)) return;
                searchAllSections = !searchAllSections;
                refreshComposeUi();
                if (!searchQuery.trim().isEmpty()) {
                    runGlobalSearch(searchQuery);
                }
            }

            @Override
            public void onSelectSection(@NonNull String section) {
                selectSection(section);
            }

            @Override
            public void onOpenCategoriesSheet() {
                openCategoriesSheet();
            }

            @Override
            public void onSelectCategory(@NonNull IptvModels.Category category) {
                onCategorySelected(category);
            }

            @Override
            public void onToggleCategoryPin(@NonNull IptvModels.Category category) {
                toggleCategoryPin(category);
            }

            @Override
            public void onSelectSort(int sortMode) {
                if (sortMode != currentSort) {
                    currentSort = sortMode;
                    saveSortPref(currentSection, sortMode);
                    applySortInMemory(true);
                } else {
                    refreshComposeUi();
                }
            }

            @Override
            public void onItemClick(@NonNull IptvModels.Item item) {
                onItemClicked(item);
            }

            @Override
            public void onItemLongClick(@NonNull IptvModels.Item item) {
                itemOptionsTarget = item;
                refreshComposeUi();
            }

            @Override
            public void onToggleFavorite(@NonNull IptvModels.Item item) {
                toggleItemFavorite(item);
            }

            @Override
            public void onLoadMore() {
                loadNextPage();
            }

            @Override
            public void onStatePrimary() {
                IptvBrowseActivity.this.onStatePrimary();
            }

            @Override
            public void onStateSecondary() {
                IptvBrowseActivity.this.onStateSecondary();
            }

            @Override
            public void onConfirmHeavyAll(@NonNull IptvModels.Category category) {
                heavyAllConfirmCategory = null;
                applyCategorySelection(category);
            }

            @Override
            public void onDismissHeavyAll() {
                heavyAllConfirmCategory = null;
                refreshComposeUi();
            }

            @Override
            public void onSubmitPin(@NonNull String pin) {
                pinDialogOpen = false;
                Runnable action = pendingPinAction;
                pendingPinAction = null;
                if (CategoryPrivacyStore.getInstance(IptvBrowseActivity.this).unlockSession(pin)) {
                    Toast.makeText(IptvBrowseActivity.this, R.string.cat_privacy_session_unlocked, Toast.LENGTH_SHORT).show();
                    rebuildStrip();
                    refreshComposeUi();
                    if (action != null) action.run();
                } else {
                    refreshComposeUi();
                    Toast.makeText(IptvBrowseActivity.this, R.string.cat_privacy_pin_incorrect, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onDismissPin() {
                pinDialogOpen = false;
                pendingPinAction = null;
                refreshComposeUi();
            }

            @Override
            public void onDismissItemOptions() {
                itemOptionsTarget = null;
                refreshComposeUi();
            }

            @Override
            public void onDiagnoseItem(@NonNull IptvModels.Item item) {
                ensurePlayUrl(item);
                if (item.streamUrl != null && !item.streamUrl.trim().isEmpty()) {
                    StreamDiagnosticSheet.show(getSupportFragmentManager(), item.streamUrl, item.name);
                } else {
                    Toast.makeText(IptvBrowseActivity.this, R.string.stream_diagnostic_no_url, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onDirectLinkItem(@NonNull IptvModels.Item item) {
                ensurePlayUrl(item);
                if (item.streamUrl != null && !item.streamUrl.trim().isEmpty()) {
                    IptvDirectLinkHelper.showDirectLinkDialog(IptvBrowseActivity.this, apiClient, item.name, item.streamUrl);
                } else {
                    Toast.makeText(IptvBrowseActivity.this, R.string.bad_url, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onRemoveFromBouquet(@NonNull IptvModels.Item item) {
                if (currentCategoryId == null || !currentCategoryId.startsWith("bouquet_")) return;
                String bouquetId = currentCategoryId.substring("bouquet_".length());
                BouquetStore.removeChannelFromBouquet(IptvBrowseActivity.this, subId, bouquetId, item.id);
                loadBouquetChannels(bouquetId);
                Toast.makeText(IptvBrowseActivity.this, R.string.bouquet_channel_removed, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onMoveInBouquet(@NonNull IptvModels.Item item, int delta) {
                if (currentCategoryId == null || !currentCategoryId.startsWith("bouquet_")) return;
                String bouquetId = currentCategoryId.substring("bouquet_".length());
                int idx = -1;
                for (int i = 0; i < currentItemsList.size(); i++) {
                    if (item.id != null && item.id.equals(currentItemsList.get(i).id)) {
                        idx = i;
                        break;
                    }
                }
                int target = idx + delta;
                if (idx >= 0 && target >= 0 && target < currentItemsList.size()) {
                    BouquetStore.reorderChannels(IptvBrowseActivity.this, subId, bouquetId, idx, target);
                    loadBouquetChannels(bouquetId);
                }
            }

            @Override
            public void onAddToBouquet(@NonNull IptvModels.Item item, @NonNull String bouquetId) {
                boolean added = BouquetStore.addChannelToBouquet(IptvBrowseActivity.this, subId, bouquetId, item.id);
                rebuildStrip();
                refreshComposeUi();
                Toast.makeText(
                        IptvBrowseActivity.this,
                        added ? R.string.bouquet_channel_added : R.string.bouquet_channel_removed,
                        Toast.LENGTH_SHORT
                ).show();
            }

            @Override
            public void onCreateAndAddBouquet(@NonNull IptvModels.Item item, @NonNull String bouquetName) {
                String clean = bouquetName.trim();
                if (clean.isEmpty()) return;
                BouquetStore.createBouquet(IptvBrowseActivity.this, subId, clean);
                List<BouquetStore.CustomBouquet> updated = BouquetStore.getBouquets(IptvBrowseActivity.this, subId);
                if (!updated.isEmpty()) {
                    BouquetStore.CustomBouquet last = updated.get(updated.size() - 1);
                    BouquetStore.addChannelToBouquet(IptvBrowseActivity.this, subId, last.id, item.id);
                    Toast.makeText(IptvBrowseActivity.this, R.string.bouquet_channel_added, Toast.LENGTH_SHORT).show();
                }
                rebuildStrip();
                refreshComposeUi();
            }
        };
    }

    private void openPrepDialog() {
        if (IptvStore.TYPE_M3U.equalsIgnoreCase(subType)) return;
        try {
            JSONObject sub = new JSONObject();
            sub.put("id", subId);
            sub.put("type", subType);
            sub.put("server", server);
            sub.put("username", username);
            sub.put("password", password);
            sub.put("name", subName);
            IptvPrepDialog.show(this, apiClient, sub);
        } catch (Throwable ignored) {
        }
    }

    private int loadSortPref(String section) {
        String key = "iptv_sort_" + (section == null ? "live" : section);
        int saved = getSharedPreferences("myplyr_settings", MODE_PRIVATE).getInt(key, SORT_DEFAULT);
        return (saved < SORT_DEFAULT || saved > SORT_NAME) ? SORT_DEFAULT : saved;
    }

    private void saveSortPref(String section, int sort) {
        String key = "iptv_sort_" + (section == null ? "live" : section);
        getSharedPreferences("myplyr_settings", MODE_PRIVATE).edit().putInt(key, sort).apply();
    }

    private static final class SortEntry {
        final IptvModels.Item item;
        final int index;
        final int year;
        final double rating;
        final CollationKey nameKey;

        SortEntry(IptvModels.Item item, int index, int year, double rating, CollationKey nameKey) {
            this.item = item;
            this.index = index;
            this.year = year;
            this.rating = rating;
            this.nameKey = nameKey;
        }
    }

    private static int parseYearInt(IptvModels.Item it) {
        if (it == null) return 0;
        if (it.year != null) {
            String y = it.year.trim();
            if (y.length() == 4) {
                try {
                    int val = Integer.parseInt(y);
                    if (val >= 1900 && val <= 2099) return val;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        IptvTitleFormatter.DisplayInfo info = IptvTitleFormatter.format(it.name, it.year, null);
        if (info != null && info.year != null && info.year.length() == 4) {
            try {
                int val = Integer.parseInt(info.year);
                if (val >= 1900 && val <= 2099) return val;
            } catch (NumberFormatException ignored) {
            }
        }
        return 0;
    }

    private static double parseRatingDouble(IptvModels.Item it) {
        if (it == null || it.rating == null || it.rating.trim().isEmpty()) return -1.0;
        String fmt = IptvTitleFormatter.formatRating(it.rating);
        if (fmt == null || fmt.isEmpty()) return -1.0;
        try {
            return Double.parseDouble(fmt);
        } catch (NumberFormatException ignored) {
            return -1.0;
        }
    }

    /** يرتّب baseItemsList داخل الذاكرة إلى currentItemsList دون أي استدعاء شبكة. */
    private void applySortToCurrentList() {
        currentItemsList.clear();
        if (baseItemsList.isEmpty()) return;
        if (currentSort == SORT_DEFAULT) {
            currentItemsList.addAll(baseItemsList);
            return;
        }
        final int n = baseItemsList.size();
        List<SortEntry> entries = new ArrayList<>(n);
        if (currentSort == SORT_NEWEST) {
            for (int i = 0; i < n; i++) {
                IptvModels.Item it = baseItemsList.get(i);
                entries.add(new SortEntry(it, i, parseYearInt(it), -1.0, null));
            }
            Collections.sort(entries, (a, b) -> {
                int cmp = Integer.compare(b.year, a.year);
                if (cmp != 0) return cmp;
                long addedA = a.item != null ? a.item.added : 0L;
                long addedB = b.item != null ? b.item.added : 0L;
                cmp = Long.compare(addedB, addedA);
                if (cmp != 0) return cmp;
                return Integer.compare(a.index, b.index);
            });
        } else if (currentSort == SORT_RATING) {
            for (int i = 0; i < n; i++) {
                IptvModels.Item it = baseItemsList.get(i);
                entries.add(new SortEntry(it, i, parseYearInt(it), parseRatingDouble(it), null));
            }
            Collections.sort(entries, (a, b) -> {
                int cmp = Double.compare(b.rating, a.rating);
                if (cmp != 0) return cmp;
                cmp = Integer.compare(b.year, a.year);
                if (cmp != 0) return cmp;
                return Integer.compare(a.index, b.index);
            });
        } else {
            Collator collator = Collator.getInstance(new Locale("ar"));
            collator.setStrength(Collator.PRIMARY);
            for (int i = 0; i < n; i++) {
                IptvModels.Item it = baseItemsList.get(i);
                String title = "";
                if (it != null) {
                    if ("live".equalsIgnoreCase(it.type)) {
                        title = it.name != null ? it.name.trim() : "";
                    } else {
                        IptvTitleFormatter.DisplayInfo info = IptvTitleFormatter.format(it.name, it.year, null);
                        title = (info != null && info.cleanTitle != null)
                                ? info.cleanTitle.trim()
                                : (it.name != null ? it.name.trim() : "");
                    }
                }
                CollationKey key = title.isEmpty() ? null : collator.getCollationKey(title);
                entries.add(new SortEntry(it, i, 0, -1.0, key));
            }
            Collections.sort(entries, (a, b) -> {
                if (a.nameKey == null && b.nameKey == null) return Integer.compare(a.index, b.index);
                if (a.nameKey == null) return 1;
                if (b.nameKey == null) return -1;
                int cmp = a.nameKey.compareTo(b.nameKey);
                if (cmp != 0) return cmp;
                return Integer.compare(a.index, b.index);
            });
        }
        for (SortEntry e : entries) {
            if (e.item != null) currentItemsList.add(e.item);
        }
    }

    private void applySortInMemory(boolean scrollToTop) {
        applySortToCurrentList();
        loadedCount = currentItemsList.size();
        if (!searchMode) {
            rebuildMappedItems();
            if (scrollToTop && !currentItemsList.isEmpty()) {
                scrollToTopSeq++;
            }
        }
        refreshComposeUi();
    }

    private void toggleArabicOnly() {
        boolean on = ArabicContent.toggleFilter(this);
        try {
            if (cache != null) cache.clear(subId);
        } catch (Exception ignored) {
        }
        Toast.makeText(this, on ? R.string.arabic_only_on_toast : R.string.arabic_only_off_toast,
                Toast.LENGTH_SHORT).show();
        if (IptvStore.TYPE_M3U.equalsIgnoreCase(subType)) {
            loadM3uContent();
        } else {
            loadXtreamSection(currentSection);
        }
    }

    private void toggleLayoutMode() {
        isGridMode = !isGridMode;
        refreshComposeUi();
    }

    private void handleSearchInputChanged(String query) {
        searchQuery = query != null ? query : "";
        if (searchQuery.trim().isEmpty()) {
            if (pendingSearchRunnable != null) {
                searchHandler.removeCallbacks(pendingSearchRunnable);
                pendingSearchRunnable = null;
            }
            exitSearchMode();
        } else {
            refreshComposeUi();
            if (pendingSearchRunnable != null) {
                searchHandler.removeCallbacks(pendingSearchRunnable);
            }
            final String delayedQuery = searchQuery;
            pendingSearchRunnable = () -> {
                pendingSearchRunnable = null;
                runGlobalSearch(delayedQuery);
            };
            searchHandler.postDelayed(pendingSearchRunnable, 220L);
        }
    }

    private void clearSearchTextQuietly() {
        if (pendingSearchRunnable != null) {
            searchHandler.removeCallbacks(pendingSearchRunnable);
            pendingSearchRunnable = null;
        }
        searchGen++;
        searchQuery = "";
        searchMode = false;
        searchPool.clear();
        searchResultsList.clear();
    }

    // ---------------------------------------------------------------- مراقب الشبكة

    private void registerNetworkWatcher() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return;
            netCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    onNetworkChanged();
                }
            };
            NetworkRequest req = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
            cm.registerNetworkCallback(req, netCallback);
        } catch (Throwable ignored) {
        }
    }

    private void unregisterNetworkWatcher() {
        if (netCallback == null) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm != null) cm.unregisterNetworkCallback(netCallback);
        } catch (Throwable ignored) {
        }
        netCallback = null;
    }

    private void onNetworkChanged() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(this::onNetworkChanged);
            return;
        }
        IptvApiClient.resetBlockedHosts();
        if (pendingAutoRetry) {
            pendingAutoRetry = false;
            retryAfterNetworkFix();
        }
    }

    private void markWaitingForNetwork(String reason) {
        pendingAutoRetry = true;
        showNetworkError(reason);
    }

    private void retryAfterNetworkFix() {
        if (IptvStore.TYPE_M3U.equalsIgnoreCase(subType)) {
            loadM3uContent();
        } else {
            loadXtreamSection(currentSection);
        }
        Toast.makeText(this, R.string.iptv_auto_retry_after_vpn, Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- الأقسام

    private void selectSection(String section) {
        if (currentSection.equals(section)) {
            forceRefreshCurrentCategory();
            return;
        }
        currentSection = section;
        clearSearchTextQuietly();
        loadedCount = 0;
        moreAvailable = false;
        appendingPage = false;
        indexOffset = 0;
        servingFromLocalIndex = false;
        currentSort = loadSortPref(section);
        hasLocalIndex = computeHasLocalIndex();
        isGridMode = "vod".equals(section) || "series".equals(section);
        scrollToTopSeq++;
        loadXtreamSection(section);
    }

    private IptvModels.Category categoryById(String id) {
        if (id == null || id.isEmpty()) return null;
        if (id.startsWith("bouquet_")) {
            String bId = id.substring("bouquet_".length());
            BouquetStore.CustomBouquet b = BouquetStore.getBouquet(this, subId, bId);
            if (b != null) {
                IptvModels.Category bc = new IptvModels.Category(id, "📁 " + b.name);
                bc.count = b.channelIds.size();
                return bc;
            }
        }
        for (IptvModels.Category c : categoriesList) {
            if (c != null && id.equals(c.id)) return c;
        }
        return null;
    }

    private IptvModels.Category categoryAll() {
        IptvModels.Category all = categoryById("all");
        return all != null ? all : new IptvModels.Category("all", getString(R.string.iptv_all_categories));
    }

    private static boolean containsId(List<IptvModels.Category> list, String id) {
        if (id == null) return false;
        for (IptvModels.Category c : list) {
            if (c != null && id.equals(c.id)) return true;
        }
        return false;
    }

    private void rebuildStrip() {
        stripList.clear();
        stripList.add(categoryAll());
        if (prefersSingleCategory(currentSection)) {
            stripList.add(new IptvModels.Category(RECENT_ID, getString(R.string.iptv_recent_chip)));
        }

        CategoryPrivacyStore privacy = CategoryPrivacyStore.getInstance(this);
        String sSub = String.valueOf(subId);

        for (String id : IptvCatPrefs.pins(this, subId, currentSection)) {
            if (privacy.isHidden(sSub, id) && !privacy.isShowHiddenEnabled()) continue;
            IptvModels.Category c = categoryById(id);
            if (c != null && !containsId(stripList, c.id)) stripList.add(c);
        }
        IptvModels.Category lastCat = categoryById(IptvCatPrefs.last(this, subId, currentSection));
        if (lastCat != null && !containsId(stripList, lastCat.id)) {
            if (!privacy.isHidden(sSub, lastCat.id) || privacy.isShowHiddenEnabled()) {
                stripList.add(lastCat);
            }
        }
        List<BouquetStore.CustomBouquet> bouquets = BouquetStore.getBouquets(this, subId);
        for (BouquetStore.CustomBouquet b : bouquets) {
            String bCatId = "bouquet_" + b.id;
            IptvModels.Category bc = new IptvModels.Category(bCatId, "📁 " + b.name);
            bc.count = b.channelIds.size();
            if (!containsId(stripList, bc.id)) stripList.add(bc);
        }

        IptvModels.Category cur = categoryById(currentCategoryId);
        if (cur != null && !containsId(stripList, cur.id)) stripList.add(cur);

        for (int i = 0; i < stripList.size(); i++) {
            IptvModels.Category c = stripList.get(i);
            if (c != null && c.id != null && !c.id.startsWith("bouquet_")) {
                if (privacy.isLocked(sSub, c.id) && (c.name == null || !c.name.startsWith("🔒 "))) {
                    IptvModels.Category lockedCat = new IptvModels.Category(c.id, "🔒 " + (c.name != null ? c.name : ""));
                    lockedCat.count = c.count;
                    stripList.set(i, lockedCat);
                }
            }
        }

        badgeSnapshot = IptvBrowseComposeHost.loadBadgeSnapshot(this, categoriesList);
        refreshComposeUi();
    }

    @Nullable
    private String resolveCategoryName(@Nullable String categoryId) {
        if (categoryId == null) return null;
        String target = categoryId.trim();
        if (target.isEmpty()) return null;
        for (IptvModels.Category c : categoriesList) {
            if (c != null && c.id != null && target.equals(c.id.trim())) {
                return c.name;
            }
        }
        return null;
    }

    private void toggleCategoryPin(IptvModels.Category c) {
        if (c == null || c.id == null) return;
        boolean pinned = IptvCatPrefs.togglePin(this, subId, currentSection, c.id);
        Toast.makeText(this, pinned ? getString(R.string.iptv_cat_pin_done, c.name)
                : getString(R.string.iptv_cat_unpin_done, c.name), Toast.LENGTH_SHORT).show();
        rebuildStrip();
    }

    private void openCategoriesSheet() {
        if (categoriesList.isEmpty()) {
            Toast.makeText(this, R.string.iptv_categories_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        IptvCategoriesSheet.show(this, subId, currentSection, new ArrayList<>(categoriesList),
                new IptvCategoriesSheet.Listener() {
                    @Override
                    public void onCategoryPicked(IptvModels.Category category) {
                        if (category == null) return;
                        currentCategoryId = category.id;
                        rebuildStrip();
                        onCategorySelected(category);
                    }

                    @Override
                    public void onPinsChanged() {
                        rebuildStrip();
                    }
                });
    }

    private String preferredCategoryId() {
        String last = IptvCatPrefs.last(this, subId, currentSection);
        if (last != null && !last.isEmpty() && categoryById(last) != null) return last;
        for (IptvModels.Category c : categoriesList) {
            if (c == null || c.id == null) continue;
            if ("all".equalsIgnoreCase(c.id)) continue;
            if (ArabicContent.enabled() && !ArabicContent.isArabicCategory(c.name)) continue;
            return c.id;
        }
        return "all";
    }

    private boolean prefersSingleCategory(String section) {
        return "vod".equals(section) || "series".equals(section);
    }

    private void renderSectionItems(String section, String catId, List<IptvModels.Item> rawItems, int pageCap) {
        List<IptvModels.Item> shown = new ArrayList<>(ArabicContent.filterItems(section, catId,
                rawItems != null ? rawItems : Collections.emptyList()));
        AdultGate.filterItems(this, shown);
        for (IptvModels.Item it : shown) {
            ensurePlayUrl(it);
        }
        baseItemsList.clear();
        baseItemsList.addAll(shown);
        applySortToCurrentList();
        loadedCount = currentItemsList.size();
        boolean hitPageCap = pageCap > 0 && rawItems != null && rawItems.size() >= pageCap
                && (servingFromLocalIndex || "all".equalsIgnoreCase(catId) || shown.size() >= pageCap);
        moreAvailable = shown.size() >= IptvCatalogCache.MAX_ITEMS_PER_ENTRY || hitPageCap;
        rebuildMappedItems();
        checkEmptyState();
    }

    private void loadLocalIndexFirstPage(final String section,
                                         final String catId,
                                         final int token,
                                         final boolean updateCacheAndRefresh,
                                         final boolean refreshCatsOnSuccess,
                                         final boolean mergeRecent,
                                         final boolean fallbackToNetworkItems) {
        final String safeCat = (catId == null || catId.isEmpty()) ? "all" : catId;
        final int limit = pageLimit;
        IptvSearchIndex.loadCategoryPageAsync(getApplicationContext(), subId, section, safeCat, 0, limit, indexed -> {
            if (token != loadToken || isFinishing() || isDestroyed()) return;
            loadingNow = false;
            loadingText = "";
            if (indexed != null && !indexed.isEmpty()) {
                int rawBatchSize = indexed.size();
                if (refreshCatsOnSuccess) {
                    currentCategoryId = safeCat;
                    rebuildStrip();
                }
                if (updateCacheAndRefresh) {
                    cache.putItems(subId, section, safeCat, server, indexed, rawBatchSize >= limit);
                }
                servingFromLocalIndex = true;
                indexOffset = rawBatchSize;
                renderSectionItems(section, safeCat, indexed, limit);
                moreAvailable = rawBatchSize >= limit;
                if (mergeRecent) {
                    IptvRecentStore.merge(IptvBrowseActivity.this, subId, section, currentItemsList);
                }
                lastLoadFailed = false;
                lastErrorReason = null;
                hasLocalIndex = computeHasLocalIndex();

                if (currentItemsList.isEmpty() && moreAvailable) {
                    explicitStatePanel = null;
                    appendingPage = true;
                    refreshComposeUi();
                    loadNextLocalIndexPage(token, 1);
                } else {
                    refreshComposeUi();
                }

                if (refreshCatsOnSuccess) {
                    refreshCategoriesQuietly(section, token);
                } else if (updateCacheAndRefresh && !IptvSearchIndex.isFresh(IptvBrowseActivity.this, subId, section)) {
                    if (fallbackToNetworkItems) {
                        fetchItemsPage(section, safeCat, 0, true, false, token);
                    } else {
                        loadXtreamItems(section, safeCat, true, token);
                    }
                }
            } else {
                servingFromLocalIndex = false;
                indexOffset = 0;
                if (refreshCatsOnSuccess) {
                    loadXtreamItems(section, null, false, token);
                } else if (fallbackToNetworkItems) {
                    fetchItemsPage(section, safeCat, 0, false, false, token);
                } else {
                    loadXtreamItems(section, safeCat, false, token);
                }
            }
        });
    }

    private void refreshCategoriesQuietly(final String section, final int token) {
        apiClient.getCategories(server, mirrors, username, password, section, serverChangeListener,
                new IptvApiClient.Callback<List<IptvModels.Category>>() {
                    @Override
                    public void onSuccess(List<IptvModels.Category> categories) {
                        if (token != loadToken || isFinishing() || isDestroyed()) return;
                        if (categories == null || categories.isEmpty()) return;
                        AdultGate.noteCategories(IptvBrowseActivity.this, categories);
                        cache.putCats(subId, section, server, categories);
                        categoriesList.clear();
                        categoriesList.addAll(categories);
                        AdultGate.filterCategories(IptvBrowseActivity.this, categoriesList);
                        rebuildStrip();
                        if (currentItemsList.isEmpty() && IptvSearchIndex.exists(IptvBrowseActivity.this, subId, section)) {
                            String prefCat = preferredCategoryId();
                            if (prefCat != null && !prefCat.isEmpty() && !"all".equalsIgnoreCase(prefCat)) {
                                currentCategoryId = prefCat;
                                rebuildStrip();
                                final int limit = pageLimit;
                                IptvSearchIndex.loadCategoryPageAsync(getApplicationContext(), subId, section, prefCat,
                                        0, limit, catItems -> {
                                            if (token != loadToken || isFinishing() || isDestroyed()) return;
                                            if (catItems != null && !catItems.isEmpty()) {
                                                int rawBatchSize = catItems.size();
                                                cache.putItems(subId, section, prefCat, server, catItems,
                                                        rawBatchSize >= limit);
                                                servingFromLocalIndex = true;
                                                indexOffset = rawBatchSize;
                                                renderSectionItems(section, prefCat, catItems, limit);
                                                moreAvailable = rawBatchSize >= limit;
                                                lastLoadFailed = false;
                                                lastErrorReason = null;
                                                refreshComposeUi();
                                            }
                                        });
                            }
                        }
                    }

                    @Override
                    public void onError(String error) {
                    }
                });
    }

    private void loadXtreamSection(String section) {
        currentSection = section;
        currentCategoryId = null;
        loadedCount = 0;
        moreAvailable = false;
        appendingPage = false;
        indexOffset = 0;
        servingFromLocalIndex = false;
        final int token = ++loadToken;
        hasLocalIndex = computeHasLocalIndex();
        scrollToTopSeq++;

        List<IptvModels.Category> cachedCats = cache.cachedCats(this, subId, section, server);

        if (cachedCats != null && !cachedCats.isEmpty()) {
            categoriesList.clear();
            categoriesList.addAll(cachedCats);
            AdultGate.filterCategories(this, categoriesList);
            if (currentCategoryId == null) currentCategoryId = preferredCategoryId();
            rebuildStrip();
            final String catId = currentCategoryId;
            final boolean hasLocalIdx = IptvSearchIndex.exists(this, subId, section);

            List<IptvModels.Item> cachedItems = cache.cachedItems(this, subId, section, catId, server);
            if ((cachedItems == null || cachedItems.isEmpty())
                    && !hasLocalIdx
                    && catId != null && !catId.isEmpty() && !"all".equalsIgnoreCase(catId)) {
                List<IptvModels.Item> allCached = cache.cachedItems(this, subId, section, "all", server);
                if (allCached != null && !allCached.isEmpty()) {
                    List<IptvModels.Item> narrowed = new ArrayList<>();
                    for (IptvModels.Item it : allCached) {
                        if (it != null && catId.equals(it.categoryId)) narrowed.add(it);
                    }
                    if (!narrowed.isEmpty()) cachedItems = narrowed;
                }
            }
            if (cachedItems != null && !cachedItems.isEmpty()) {
                servingFromLocalIndex = hasLocalIdx;
                indexOffset = hasLocalIdx ? cachedItems.size() : 0;
                int cap = hasLocalIdx ? pageLimit : IptvCatalogCache.MAX_ITEMS_PER_ENTRY;
                renderSectionItems(section, catId, cachedItems, cap);
                if (hasLocalIdx) {
                    moreAvailable = cachedItems.size() >= pageLimit;
                    refreshComposeUi();
                }
                if (cache.isFresh(this, subId, section, catId) || IptvSearchIndex.isFresh(this, subId, section)) {
                    lastLoadFailed = false;
                    lastErrorReason = null;
                    refreshComposeUi();
                    return;
                }
                loadXtreamItems(section, catId, true, token);
                return;
            }
            if (hasLocalIdx) {
                baseItemsList.clear();
                currentItemsList.clear();
                rebuildMappedItems();
                lastLoadFailed = false;
                lastErrorReason = null;
                showLoading(true, getString(R.string.iptv_loading));
                loadLocalIndexFirstPage(section, catId, token, true, false, false, false);
                return;
            }
        } else if (IptvSearchIndex.exists(this, subId, section)) {
            categoriesList.clear();
            rebuildStrip();
            baseItemsList.clear();
            currentItemsList.clear();
            rebuildMappedItems();
            lastLoadFailed = false;
            lastErrorReason = null;
            showLoading(true, getString(R.string.iptv_loading));
            loadLocalIndexFirstPage(section, "all", token, false, true, false, false);
            return;
        }

        categoriesList.clear();
        rebuildStrip();
        baseItemsList.clear();
        currentItemsList.clear();
        rebuildMappedItems();
        lastLoadFailed = false;
        lastErrorReason = null;
        loadXtreamItems(section, currentCategoryId, false, token);
    }

    private void loadXtreamItems(String section, String categoryId, boolean quiet, int token) {
        boolean showOverlay = !quiet || currentItemsList.isEmpty();
        if (showOverlay) {
            showLoading(true, quiet ? getString(R.string.iptv_refreshing_quietly) : getString(R.string.iptv_loading));
        } else {
            refreshComposeUi();
        }

        apiClient.getCategories(server, mirrors, username, password, section, serverChangeListener,
                new IptvApiClient.Callback<List<IptvModels.Category>>() {
                    @Override
                    public void onSuccess(List<IptvModels.Category> categories) {
                        if (token != loadToken || isFinishing() || isDestroyed()) return;
                        if (categories != null && !categories.isEmpty()) {
                            AdultGate.noteCategories(IptvBrowseActivity.this, categories);
                            cache.putCats(subId, section, server, categories);
                            if (categoriesList.isEmpty()) {
                                categoriesList.clear();
                                categoriesList.addAll(categories);
                                AdultGate.filterCategories(IptvBrowseActivity.this, categoriesList);
                                rebuildStrip();
                            }
                        }
                        String cat = categoryId;
                        if (cat == null) {
                            cat = preferredCategoryId();
                            currentCategoryId = cat;
                            IptvCatPrefs.setLast(IptvBrowseActivity.this, subId, section, cat);
                            rebuildStrip();
                        }
                        fetchItemsPage(section, cat, 0, quiet, false, token);
                    }

                    @Override
                    public void onError(String error) {
                        if (token != loadToken || isFinishing() || isDestroyed()) return;
                        showLoading(false, "");
                        lastLoadFailed = true;
                        lastErrorReason = error;
                        if (currentItemsList.isEmpty()) {
                            markWaitingForNetwork(error);
                        } else {
                            announceStale();
                        }
                    }
                });
    }

    private void fetchItemsPage(String section, String categoryId, int start, boolean quiet,
                                boolean isAppend, int token) {
        final int limit = pageLimit;
        if (!quiet && !isAppend && currentItemsList.isEmpty() && !loadingNow) {
            showLoading(true, getString(R.string.iptv_loading));
        }
        apiClient.getItems(server, mirrors, username, password, section, categoryId, serverChangeListener,
                new IptvApiClient.Callback<List<IptvModels.Item>>() {
                    @Override
                    public void onSuccess(List<IptvModels.Item> items) {
                        if (token != loadToken || isFinishing() || isDestroyed()) return;
                        loadingNow = false;
                        loadingText = "";
                        appendingPage = false;
                        if (items == null) {
                            refreshComposeUi();
                            return;
                        }

                        if (isAppend) {
                            baseItemsList.addAll(items);
                            if (currentSort == SORT_DEFAULT) {
                                currentItemsList.addAll(items);
                                loadedCount = currentItemsList.size();
                            } else {
                                applySortToCurrentList();
                                loadedCount = currentItemsList.size();
                            }
                        } else {
                            servingFromLocalIndex = false;
                            indexOffset = 0;
                            baseItemsList.clear();
                            baseItemsList.addAll(items);
                            applySortToCurrentList();
                            loadedCount = currentItemsList.size();
                        }
                        moreAvailable = items.size() >= limit;
                        cache.putItems(subId, section, categoryId, server, baseItemsList, moreAvailable);
                        IptvRecentStore.merge(IptvBrowseActivity.this, subId, section, items);
                        lastLoadFailed = false;
                        lastErrorReason = null;
                        if (!searchMode) {
                            rebuildMappedItems();
                        }
                        checkEmptyState();
                        if (!isAppend) prefetchOtherSections();
                    }

                    @Override
                    public void onError(String error) {
                        if (token != loadToken || isFinishing() || isDestroyed()) return;
                        loadingNow = false;
                        loadingText = "";
                        appendingPage = false;
                        lastLoadFailed = true;
                        lastErrorReason = error;
                        if (currentItemsList.isEmpty()) {
                            markWaitingForNetwork(error);
                        } else {
                            refreshComposeUi();
                            announceStale();
                        }
                    }
                }, limit, start);
    }

    private void prefetchOtherSections() {
        if (prefetchStarted || subId <= 0 || server == null || server.isEmpty()) return;
        prefetchStarted = true;
        final String[] sections = {"live", "vod", "series"};
        final String srv = server;
        new Thread(() -> {
            for (String sec : sections) {
                if (sec.equals(currentSection)) continue;
                try {
                    warmSection(sec, srv);
                } catch (Throwable ignored) {
                }
            }
        }, "iptv-prefetch").start();
    }

    private void warmSection(final String sec, final String srv) {
        final boolean indexFresh = IptvSearchIndex.isFresh(this, subId, sec);
        List<IptvModels.Category> cachedCats = cache.cachedCats(this, subId, sec, srv);
        if (cachedCats != null && !cachedCats.isEmpty()) {
            if (indexFresh) return;
            List<IptvModels.Category> filtered = new ArrayList<>(cachedCats);
            AdultGate.filterCategories(this, filtered);
            String ready = firstContentCategoryId(filtered);
            if (ready != null && cache.isFresh(this, subId, sec, ready)
                    && cache.cachedItems(this, subId, sec, ready, srv) != null) {
                return;
            }
        }
        apiClient.getCategories(srv, mirrors, username, password, sec, null,
                new IptvApiClient.Callback<List<IptvModels.Category>>() {
                    @Override
                    public void onSuccess(List<IptvModels.Category> list) {
                        if (list == null || list.isEmpty()) return;
                        cache.putCats(subId, sec, srv, list);
                        if (IptvSearchIndex.isFresh(IptvBrowseActivity.this, subId, sec)) return;
                        List<IptvModels.Category> filtered = new ArrayList<>(list);
                        AdultGate.filterCategories(IptvBrowseActivity.this, filtered);
                        final String catId = firstContentCategoryId(filtered);
                        if (catId == null) return;
                        if (cache.isFresh(IptvBrowseActivity.this, subId, sec, catId)
                                && cache.cachedItems(IptvBrowseActivity.this, subId, sec, catId, srv) != null) {
                            return;
                        }
                        apiClient.getItems(srv, mirrors, username, password, sec, catId, null,
                                new IptvApiClient.Callback<List<IptvModels.Item>>() {
                                    @Override
                                    public void onSuccess(List<IptvModels.Item> items) {
                                        if (items == null || items.isEmpty()) return;
                                        boolean more = items.size() >= pageLimit;
                                        cache.putItems(subId, sec, catId, srv, items, more);
                                    }

                                    @Override
                                    public void onError(String error) {
                                    }
                                }, pageLimit, 0, false);
                    }

                    @Override
                    public void onError(String error) {
                    }
                });
    }

    private String firstContentCategoryId(List<IptvModels.Category> list) {
        if (list == null) return null;
        for (IptvModels.Category c : list) {
            if (c == null || c.id == null || c.id.isEmpty()) continue;
            if ("all".equalsIgnoreCase(c.id)) continue;
            if (ArabicContent.enabled() && !ArabicContent.isArabicCategory(c.name)) continue;
            return c.id;
        }
        return "all";
    }

    private void loadNextPage() {
        if (appendingPage || loadingNow || !moreAvailable || searchMode) return;
        appendingPage = true;
        refreshComposeUi();
        if (servingFromLocalIndex && IptvSearchIndex.exists(this, subId, currentSection)) {
            loadNextLocalIndexPage(loadToken, 0);
            return;
        }
        fetchItemsPage(currentSection, currentCategoryId, loadedCount, true, true, loadToken);
    }

    private void loadNextLocalIndexPage(final int token, final int emptyHops) {
        final String sec = currentSection;
        final String catId = (currentCategoryId == null || currentCategoryId.isEmpty()) ? "all" : currentCategoryId;
        final int offset = indexOffset;
        final int limit = pageLimit;
        IptvSearchIndex.loadCategoryPageAsync(getApplicationContext(), subId, sec, catId, offset, limit, nextItems -> {
            if (token != loadToken || isFinishing() || isDestroyed()) {
                return;
            }
            int rawCount = nextItems != null ? nextItems.size() : 0;
            indexOffset = offset + rawCount;
            moreAvailable = rawCount >= limit;

            List<IptvModels.Item> shownNext = new ArrayList<>(ArabicContent.filterItems(sec, catId,
                    nextItems != null ? nextItems : Collections.emptyList()));
            AdultGate.filterItems(IptvBrowseActivity.this, shownNext);
            for (IptvModels.Item it : shownNext) {
                ensurePlayUrl(it);
            }

            if (shownNext.isEmpty() && moreAvailable && emptyHops < 8) {
                loadNextLocalIndexPage(token, emptyHops + 1);
                return;
            }

            appendingPage = false;

            if (!shownNext.isEmpty()) {
                baseItemsList.addAll(shownNext);
                if (currentSort == SORT_DEFAULT) {
                    currentItemsList.addAll(shownNext);
                    loadedCount = currentItemsList.size();
                } else {
                    applySortToCurrentList();
                    loadedCount = currentItemsList.size();
                }
                if (!searchMode) {
                    rebuildMappedItems();
                }
            }
            checkEmptyState();
        });
    }

    private void forceRefreshCurrentCategory() {
        if (RECENT_ID.equals(currentCategoryId)) {
            renderRecent(true);
            Toast.makeText(this, R.string.iptv_refreshing_quietly, Toast.LENGTH_SHORT).show();
            return;
        }
        if (loadingNow) {
            Toast.makeText(this, R.string.iptv_refreshing_quietly, Toast.LENGTH_SHORT).show();
            return;
        }
        String cat = currentCategoryId == null ? "all" : currentCategoryId;
        loadedCount = 0;
        moreAvailable = false;
        appendingPage = false;
        indexOffset = 0;
        servingFromLocalIndex = false;
        refreshComposeUi();
        Toast.makeText(this, R.string.iptv_refreshing_quietly, Toast.LENGTH_SHORT).show();
        fetchItemsPage(currentSection, cat, 0, true, false, ++loadToken);
    }

    private void renderRecent(boolean forceScan) {
        boolean stale = (System.currentTimeMillis() - recentStamp()) > 6L * 60L * 60L * 1000L;
        final boolean scanNeeded = forceScan || stale;
        IptvRecentStore.listAsync(this, subId, currentSection, items -> {
            if (isFinishing() || isDestroyed()) return;
            if (items.isEmpty() || scanNeeded) {
                if (!recentScanRunning) {
                    startRecentScan();
                } else {
                    showLoading(true, getString(R.string.iptv_recent_scanning));
                }
                if (items.isEmpty()) return;
            }
            servingFromLocalIndex = false;
            indexOffset = 0;
            baseItemsList.clear();
            baseItemsList.addAll(items);
            applySortToCurrentList();
            loadedCount = currentItemsList.size();
            moreAvailable = false;
            rebuildMappedItems();
            lastLoadFailed = false;
            lastErrorReason = null;
            checkEmptyState();
            showRecentAgeToast(items);
        });
    }

    private long recentStamp() {
        return getSharedPreferences("myplyr_settings", MODE_PRIVATE)
                .getLong("recent_ts_" + subId + "_" + currentSection, 0L);
    }

    private void setRecentStamp(long ts) {
        getSharedPreferences("myplyr_settings", MODE_PRIVATE).edit()
                .putLong("recent_ts_" + subId + "_" + currentSection, ts).apply();
    }

    private void showRecentAgeToast(List<IptvModels.Item> items) {
        if (items == null || items.isEmpty()) {
            Toast.makeText(this, R.string.iptv_recent_empty, Toast.LENGTH_LONG).show();
            return;
        }
        long newest = items.get(0).added;
        if (newest > 0) {
            String when = android.text.format.DateFormat.format("dd/MM/yyyy", newest * 1000L).toString();
            Toast.makeText(this, getString(R.string.iptv_recent_newest, when, items.size()), Toast.LENGTH_SHORT).show();
        }
    }

    private void startRecentScan() {
        final String targetSection = currentSection;
        recentScanRunning = true;
        showLoading(true, getString(R.string.iptv_recent_scanning));
        apiClient.scanTopRecent(server, mirrors, username, password, targetSection, 300, serverChangeListener,
                new IptvApiClient.Callback<List<IptvModels.Item>>() {
                    @Override
                    public void onSuccess(List<IptvModels.Item> items) {
                        if (isFinishing() || isDestroyed()) return;
                        recentScanRunning = false;
                        showLoading(false, "");
                        IptvRecentStore.replace(IptvBrowseActivity.this, subId, targetSection, items);
                        if (!targetSection.equals(currentSection)) {
                            Toast.makeText(IptvBrowseActivity.this,
                                    getString(R.string.iptv_recent_built, items == null ? 0 : items.size()),
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        setRecentStamp(System.currentTimeMillis());
                        if (RECENT_ID.equals(currentCategoryId) && items != null && !items.isEmpty()) {
                            servingFromLocalIndex = false;
                            indexOffset = 0;
                            baseItemsList.clear();
                            baseItemsList.addAll(items);
                            applySortToCurrentList();
                            loadedCount = currentItemsList.size();
                            rebuildMappedItems();
                            checkEmptyState();
                            showRecentAgeToast(items);
                        } else {
                            Toast.makeText(IptvBrowseActivity.this,
                                    getString(R.string.iptv_recent_built, items == null ? 0 : items.size()),
                                    Toast.LENGTH_LONG).show();
                        }
                    }

                    @Override
                    public void onError(String error) {
                        if (isFinishing() || isDestroyed()) return;
                        recentScanRunning = false;
                        showLoading(false, "");
                        lastLoadFailed = true;
                        lastErrorReason = error;
                        if (currentItemsList.isEmpty()) markWaitingForNetwork(error);
                        else Toast.makeText(IptvBrowseActivity.this, error, Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void forceRefreshSection(String section) {
        loadedCount = 0;
        moreAvailable = false;
        appendingPage = false;
        indexOffset = 0;
        servingFromLocalIndex = false;
        categoriesList.clear();
        baseItemsList.clear();
        currentItemsList.clear();
        rebuildStrip();
        rebuildMappedItems();
        hideState();
        loadXtreamItems(section, "all", false, ++loadToken);
    }

    private void startLoadAll() {
        if (IptvBulkLoader.isRunning()) {
            Toast.makeText(this, R.string.iptv_load_already_running, Toast.LENGTH_SHORT).show();
            return;
        }
        final String[][] jobs = {
                {"live", "all"},
                {"vod", "all"},
                {"series", "all"}
        };
        Toast.makeText(this, R.string.iptv_load_all_started, Toast.LENGTH_LONG).show();
        showLoading(true, getString(R.string.iptv_load_all_progress));

        loadAllJobId = IptvBulkLoader.start(this, apiClient, subId, server, mirrors, username, password, jobs,
                new IptvBulkLoader.Listener() {
                    @Override
                    public void onFinished(int entries, long bytes) {
                        if (loadAllJobId > 0) loadAllJobId = -1;
                        if (isFinishing() || isDestroyed()) return;
                        showLoading(false, "");
                        Toast.makeText(IptvBrowseActivity.this,
                                getString(R.string.iptv_load_all_done, entries, Math.max(1, bytes / 1024 / 1024)),
                                Toast.LENGTH_LONG).show();
                        loadXtreamSection(currentSection);
                    }

                    @Override
                    public void onFailed(String error) {
                        if (loadAllJobId > 0) loadAllJobId = -1;
                        if (isFinishing() || isDestroyed()) return;
                        showLoading(false, "");
                        Toast.makeText(IptvBrowseActivity.this, error, Toast.LENGTH_LONG).show();
                    }
                });
    }

    // ---------------------------------------------------------------- M3U

    private void loadM3uContent() {
        showLoading(true, getString(R.string.iptv_loading));
        apiClient.parseM3uPlaylist(m3uUrl, new IptvApiClient.Callback<Map<IptvModels.Category, List<IptvModels.Item>>>() {
            @Override
            public void onSuccess(Map<IptvModels.Category, List<IptvModels.Item>> data) {
                if (isFinishing() || isDestroyed()) return;
                loadingNow = false;
                loadingText = "";
                m3uData = data;
                categoriesList.clear();
                if (data != null) categoriesList.addAll(data.keySet());
                AdultGate.filterCategories(IptvBrowseActivity.this, categoriesList);
                rebuildStrip();

                if (!categoriesList.isEmpty() && m3uData != null) {
                    IptvModels.Category firstCat = categoriesList.get(0);
                    currentCategoryId = firstCat.id;
                    rebuildStrip();
                    List<IptvModels.Item> items = m3uData.get(firstCat);
                    servingFromLocalIndex = false;
                    indexOffset = 0;
                    baseItemsList.clear();
                    if (items != null) baseItemsList.addAll(items);
                    applySortToCurrentList();
                    loadedCount = currentItemsList.size();
                    rebuildMappedItems();
                } else {
                    baseItemsList.clear();
                    currentItemsList.clear();
                    rebuildMappedItems();
                }
                lastLoadFailed = false;
                lastErrorReason = null;
                checkEmptyState();
            }

            @Override
            public void onError(String error) {
                if (isFinishing() || isDestroyed()) return;
                showLoading(false, "");
                lastLoadFailed = true;
                lastErrorReason = error;
                markWaitingForNetwork(error);
            }
        });
    }

    private void onCategorySelected(IptvModels.Category category) {
        if (category == null) return;
        CategoryPrivacyStore privacy = CategoryPrivacyStore.getInstance(this);
        String sSub = String.valueOf(subId);
        if (privacy.isLocked(sSub, category.id) && !privacy.isAccessible(sSub, category.id)) {
            promptCategoryPin(category, () -> applyCategorySelection(category));
            return;
        }
        if ("all".equalsIgnoreCase(category.id) && prefersSingleCategory(currentSection)
                && !"all".equalsIgnoreCase(currentCategoryId)) {
            List<IptvModels.Item> cachedAll = cache != null
                    ? cache.cachedItems(this, subId, currentSection, "all", server)
                    : null;
            boolean hasLocalAll = IptvSearchIndex.exists(this, subId, currentSection)
                    || (cachedAll != null && !cachedAll.isEmpty());
            if (!hasLocalAll) {
                heavyAllConfirmCategory = category;
                refreshComposeUi();
                return;
            }
        }
        applyCategorySelection(category);
    }

    private void applyCategorySelection(IptvModels.Category category) {
        indexOffset = 0;
        servingFromLocalIndex = false;
        appendingPage = false;
        scrollToTopSeq++;

        if (RECENT_ID.equals(category.id)) {
            currentCategoryId = RECENT_ID;
            rebuildStrip();
            clearSearchTextQuietly();
            loadedCount = 0;
            moreAvailable = false;
            renderRecent(false);
            return;
        }
        if (category.id != null && category.id.startsWith("bouquet_")) {
            currentCategoryId = category.id;
            rebuildStrip();
            clearSearchTextQuietly();
            loadedCount = 0;
            moreAvailable = false;
            loadBouquetChannels(category.id.substring("bouquet_".length()));
            return;
        }
        currentCategoryId = category.id;
        IptvCatPrefs.setLast(this, subId, currentSection, category.id);
        rebuildStrip();
        clearSearchTextQuietly();
        loadedCount = 0;
        moreAvailable = false;
        final int token = ++loadToken;

        if (IptvStore.TYPE_M3U.equalsIgnoreCase(subType)) {
            if (m3uData != null) {
                List<IptvModels.Item> items = m3uData.get(category);
                if (items == null && category.id != null) {
                    for (Map.Entry<IptvModels.Category, List<IptvModels.Item>> entry : m3uData.entrySet()) {
                        if (entry.getKey() != null && category.id.equals(entry.getKey().id)) {
                            items = entry.getValue();
                            break;
                        }
                    }
                }
                baseItemsList.clear();
                if (items != null) baseItemsList.addAll(items);
                applySortToCurrentList();
                loadedCount = currentItemsList.size();
                rebuildMappedItems();
                checkEmptyState();
            }
            return;
        }

        final boolean hasLocalIdx = IptvSearchIndex.exists(this, subId, currentSection);
        List<IptvModels.Item> cached = cache.cachedItems(this, subId, currentSection, category.id, server);
        if ((cached == null || cached.isEmpty()) && !hasLocalIdx
                && category.id != null && !"all".equalsIgnoreCase(category.id)) {
            List<IptvModels.Item> allCached = cache.cachedItems(this, subId, currentSection, "all", server);
            if (allCached != null && !allCached.isEmpty()) {
                List<IptvModels.Item> narrowed = new ArrayList<>();
                for (IptvModels.Item it : allCached) {
                    if (it != null && category.id.equals(it.categoryId)) narrowed.add(it);
                }
                if (!narrowed.isEmpty()) cached = narrowed;
            }
        }
        if (cached != null && !cached.isEmpty()) {
            servingFromLocalIndex = hasLocalIdx;
            indexOffset = hasLocalIdx ? cached.size() : 0;
            int cap = hasLocalIdx ? pageLimit : IptvCatalogCache.MAX_ITEMS_PER_ENTRY;
            renderSectionItems(currentSection, category.id, cached, cap);
            if (hasLocalIdx) {
                moreAvailable = cached.size() >= pageLimit;
                refreshComposeUi();
            }
            IptvRecentStore.merge(this, subId, currentSection, currentItemsList);
            lastLoadFailed = false;
            lastErrorReason = null;
            if (!cache.isFresh(this, subId, currentSection, category.id)
                    && !IptvSearchIndex.isFresh(this, subId, currentSection)) {
                fetchItemsPage(currentSection, category.id, 0, true, false, token);
            }
            return;
        }
        if (hasLocalIdx) {
            baseItemsList.clear();
            currentItemsList.clear();
            rebuildMappedItems();
            lastLoadFailed = false;
            lastErrorReason = null;
            showLoading(true, getString(R.string.iptv_loading));
            final String sec = currentSection;
            final String catId = category.id == null ? "all" : category.id;
            loadLocalIndexFirstPage(sec, catId, token, true, false, true, true);
            return;
        }
        baseItemsList.clear();
        currentItemsList.clear();
        rebuildMappedItems();
        lastLoadFailed = false;
        lastErrorReason = null;
        fetchItemsPage(currentSection, category.id, 0, false, false, token);
    }

    // ---------------------------------------------------------------- العناصر

    private void ensurePlayUrl(IptvModels.Item item) {
        if (item == null) return;
        boolean isLiveSection = !"vod".equalsIgnoreCase(item.type) && !"series".equalsIgnoreCase(item.type);
        String safeExt = isLiveSection
                ? LiveStreamHelper.normalizeContainerExt("live", item.containerExt)
                : item.containerExt;
        if (item.streamUrl != null && !item.streamUrl.trim().isEmpty()) {
            if (isLiveSection) {
                item.streamUrl = LiveStreamHelper.sanitizeXtreamLiveUrl(item.streamUrl);
            }
            return;
        }
        String url = IptvApiClient.buildPlayUrl(server, username, password,
                item.type, item.id, safeExt);
        if (url != null && !url.isEmpty()) item.streamUrl = url;
    }

    private void prepareSearchPool() {
        if (searchPool.isEmpty()) return;
        for (IptvModels.Item it : searchPool) ensurePlayUrl(it);
        AdultGate.filterItems(this, searchPool);
    }

    private void onItemClicked(IptvModels.Item item) {
        ensurePlayUrl(item);
        CategoryPrivacyStore privacy = CategoryPrivacyStore.getInstance(this);
        String sSub = String.valueOf(subId);
        String catId = item.categoryId != null ? item.categoryId : currentCategoryId;
        if (catId != null && !catId.startsWith("bouquet_") && privacy.isLocked(sSub, catId) && !privacy.isAccessible(sSub, catId)) {
            promptCategoryPin(categoryById(catId), () -> onItemClicked(item));
            return;
        }
        if ("vod".equalsIgnoreCase(item.type) || "series".equalsIgnoreCase(item.type)) {
            IptvDetailsDialog.show(this, apiClient, store, item, server, mirrors, username, password,
                    this::openSeriesEpisodes, resolveCategoryName(catId));
        } else if (item.streamUrl != null && !item.streamUrl.isEmpty()) {
            long now = SystemClock.elapsedRealtime();
            if (now - lastItemClickTime < 1200L) {
                return;
            }
            lastItemClickTime = now;
            Intent intent = new Intent(this, PlayerActivity.class);
            intent.putExtra("url", item.streamUrl);
            intent.putExtra("name", item.name);
            intent.putExtra("key", "iptv:" + item.type + ":" + item.id);
            intent.putExtra("sub_id", subId);
            intent.putExtra("cat_id", currentCategoryId);
            intent.putExtra("channel_id", item.id);
            if (item.epgChannelId != null) {
                intent.putExtra("epg_id", item.epgChannelId);
            }
            if (server != null && !server.trim().isEmpty()) {
                intent.putExtra("server", server.trim());
            }
            if (mirrors != null && !mirrors.isEmpty()) {
                intent.putStringArrayListExtra("mirrors", new ArrayList<>(mirrors));
            }
            startActivity(intent);
        } else {
            Toast.makeText(this, R.string.play_error, Toast.LENGTH_SHORT).show();
        }
    }

    private void toggleItemFavorite(IptvModels.Item item) {
        if (item == null || "series".equalsIgnoreCase(item.type)) return;
        ensurePlayUrl(item);
        String url = item.streamUrl != null ? item.streamUrl.trim() : "";
        if (url.isEmpty()) return;

        String itemCkey = (item.type != null ? item.type : "") + "_" + (item.id != null ? item.id.trim() : "");
        boolean nowFav = store.isFavorite(url);
        if (nowFav) {
            String ck = store.getFavoriteCkey(url);
            store.removeFavorite(url);
            if (ck != null && !ck.isEmpty()) {
                new SyncManager(this).pushFav(ck, null, true);
            }
        } else {
            IptvStore.addFavoriteResolved(this, item.name, url, itemCkey, item.iconUrl, () -> {
                if (!isFinishing() && !isDestroyed()) refreshBadgesAndUi();
            });
            new SyncManager(this).pushFav(itemCkey, item.name, false);
        }
        refreshBadgesAndUi();
    }

    private void launchMultiView() {
        Intent intent = new Intent(this, MultiViewActivity.class);
        intent.putExtra("sub_id", subId);
        intent.putExtra("server", server);
        intent.putExtra("username", username);
        intent.putExtra("password", password);
        intent.putExtra("type", subType);
        intent.putExtra("cat_id", currentCategoryId);
        if (!currentItemsList.isEmpty()) {
            ArrayList<String> urls = new ArrayList<>();
            ArrayList<String> names = new ArrayList<>();
            ArrayList<String> ids = new ArrayList<>();
            int count = 0;
            for (IptvModels.Item it : currentItemsList) {
                if (it.streamUrl != null && !it.streamUrl.isEmpty()) {
                    urls.add(it.streamUrl);
                    names.add(it.name != null ? it.name : "");
                    ids.add(it.id != null ? it.id : "");
                    count++;
                    if (count >= 100) break;
                }
            }
            intent.putStringArrayListExtra("initial_urls", urls);
            intent.putStringArrayListExtra("initial_names", names);
            intent.putStringArrayListExtra("initial_ids", ids);
        }
        startActivity(intent);
    }

    private void openSeriesEpisodes(IptvModels.Item seriesItem) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastItemClickTime < 1200L) {
            return;
        }
        lastItemClickTime = now;
        Intent intent = new Intent(this, IptvSeriesActivity.class);
        intent.putExtra("id", subId);
        intent.putExtra("server", server);
        if (mirrors != null) {
            intent.putStringArrayListExtra("mirrors", new ArrayList<>(mirrors));
        }
        intent.putExtra("username", username);
        intent.putExtra("password", password);
        intent.putExtra("series_id", seriesItem.id);
        intent.putExtra("name", seriesItem.name);
        if (seriesItem.iconUrl != null) {
            intent.putExtra("cover", seriesItem.iconUrl);
        }
        startActivity(intent);
    }

    private void loadBouquetChannels(String bouquetId) {
        BouquetStore.CustomBouquet b = BouquetStore.getBouquet(this, subId, bouquetId);
        if (b == null) {
            baseItemsList.clear();
            currentItemsList.clear();
            rebuildMappedItems();
            checkEmptyState();
            return;
        }
        List<IptvModels.Item> pool = new ArrayList<>();
        if (!searchPool.isEmpty()) {
            pool.addAll(searchPool);
        } else {
            List<IptvModels.Item> cached = cache.cachedItems(this, subId, currentSection, "all", server);
            if (cached != null) pool.addAll(cached);
        }
        List<IptvModels.Item> resolved = new ArrayList<>();
        for (String cid : b.channelIds) {
            IptvModels.Item matched = null;
            for (IptvModels.Item it : pool) {
                if (cid.equals(it.id) || (it.streamUrl != null && cid.equals(it.streamUrl))) {
                    matched = it;
                    break;
                }
            }
            if (matched != null) {
                ensurePlayUrl(matched);
                resolved.add(matched);
            } else {
                IptvModels.Item placeholder = new IptvModels.Item(cid, cid, "", "", "live", "", "bouquet_" + bouquetId, 0);
                ensurePlayUrl(placeholder);
                resolved.add(placeholder);
            }
        }
        servingFromLocalIndex = false;
        indexOffset = 0;
        baseItemsList.clear();
        baseItemsList.addAll(resolved);
        applySortToCurrentList();
        loadedCount = currentItemsList.size();
        moreAvailable = false;
        rebuildMappedItems();
        checkEmptyState();
    }

    private void promptCategoryPin(@Nullable IptvModels.Category cat, @Nullable Runnable onUnlocked) {
        pinPromptSeq++;
        pinPromptCategoryName = (cat != null && cat.name != null) ? cat.name : "";
        pendingPinAction = onUnlocked;
        pinDialogOpen = true;
        refreshComposeUi();
    }

    // ---------------------------------------------------------------- حالات التحميل والفراغ والبحث

    private void showLoading(boolean show, String text) {
        loadingNow = show;
        loadingText = show && text != null ? text : "";
        if (show) {
            explicitStatePanel = null;
        }
        refreshComposeUi();
    }

    private void showState(int iconRes, String title, String body, @Nullable String primary, @Nullable String secondary) {
        explicitStatePanel = new IptvBrowseStatePanelUi(
                iconRes,
                title != null ? title : "",
                body != null ? body : "",
                (primary != null && !primary.isEmpty()) ? primary : null,
                (secondary != null && !secondary.isEmpty()) ? secondary : null
        );
        refreshComposeUi();
    }

    private void hideState() {
        explicitStatePanel = null;
        refreshComposeUi();
    }

    private void showNetworkError(@Nullable String reason) {
        String body = getString(R.string.iptv_net_err_body) + (reason == null ? "" : "\n\n" + reason);
        showState(R.drawable.ic_tv,
                getString(R.string.iptv_net_err_title),
                body,
                getString(R.string.iptv_retry_probe),
                getString(R.string.iptv_enable_warp));
    }

    private void showNoResults() {
        showState(R.drawable.ic_iptv_empty,
                getString(R.string.iptv_empty_title),
                getString(R.string.iptv_empty_body),
                getString(R.string.iptv_retry_probe),
                null);
    }

    private void announceStale() {
        long ageMin = cache.entryAgeMinutes(this, subId, currentSection, currentCategoryId);
        String body = ageMin == Long.MAX_VALUE
                ? getString(R.string.iptv_stale_body_unknown)
                : getString(R.string.iptv_stale_body, Math.max(1L, ageMin / 60L));
        Toast.makeText(this, body, Toast.LENGTH_LONG).show();
    }

    private void onStatePrimary() {
        IptvApiClient.resetBlockedHosts();
        pendingAutoRetry = false;
        hideState();
        if (IptvStore.TYPE_M3U.equalsIgnoreCase(subType)) {
            loadM3uContent();
        } else {
            forceRefreshSection(currentSection);
        }
    }

    private void onStateSecondary() {
        IptvWarp.toggle(this);
        Toast.makeText(this, R.string.iptv_waiting_for_vpn, Toast.LENGTH_LONG).show();
    }

    private void checkEmptyState() {
        if (loadingNow) {
            hideState();
            return;
        }
        if (activeDisplayItems().isEmpty()) {
            if (indexBuilding) {
                refreshComposeUi();
                return;
            }
            if (searchMode) {
                showState(R.drawable.ic_search,
                        getString(R.string.iptv_search_none_title),
                        getString(R.string.iptv_search_none_body),
                        null,
                        null);
            } else if (lastLoadFailed) {
                showNetworkError(lastErrorReason);
            } else {
                showNoResults();
            }
        } else {
            hideState();
        }
    }

    private void showSearchHint(String text) {
        showState(R.drawable.ic_search, getString(R.string.iptv_search_title), text, null, null);
    }

    private void exitSearchMode() {
        searchGen++;
        searchMode = false;
        searchPool.clear();
        searchResultsList.clear();
        explicitStatePanel = null;
        rebuildMappedItems();
        checkEmptyState();
    }

    private void runGlobalSearch(String query) {
        if (IptvStore.TYPE_M3U.equalsIgnoreCase(subType)) {
            if (searchPool.isEmpty()) {
                if (m3uData != null && !m3uData.isEmpty()) {
                    List<IptvModels.Item> allList = null;
                    for (Map.Entry<IptvModels.Category, List<IptvModels.Item>> e : m3uData.entrySet()) {
                        if (e.getKey() != null && "all".equalsIgnoreCase(e.getKey().id)) {
                            allList = e.getValue();
                            break;
                        }
                    }
                    if (allList != null && !allList.isEmpty()) {
                        searchPool.addAll(allList);
                    } else {
                        for (List<IptvModels.Item> list : m3uData.values()) {
                            if (list != null) searchPool.addAll(list);
                        }
                    }
                } else if (!baseItemsList.isEmpty()) {
                    searchPool.addAll(baseItemsList);
                }
                prepareSearchPool();
            }
            if (searchPool.isEmpty()) {
                searchMode = true;
                searchResultsList.clear();
                rebuildMappedItems();
                checkEmptyState();
                return;
            }
            applySearch(query);
            return;
        }
        String sec = currentSection;
        IptvFtsStore fts = IptvFtsStore.getInstance(this);
        boolean hasAnyFts = fts.hasSection(subId, sec)
                || (searchAllSections && (fts.hasSection(subId, "live")
                || fts.hasSection(subId, "vod")
                || fts.hasSection(subId, "series")));
        if (fts.isAvailable() && hasAnyFts) {
            applyFtsSearch(query, sec, searchAllSections);
            return;
        }
        if (!searchPool.isEmpty()) {
            applySearch(query);
            return;
        }
        if (searchLoadInFlight) {
            pendingSearchQuery = query;
            return;
        }
        if (IptvSearchIndex.exists(this, subId, sec)) {
            boolean complete = IptvSearchIndex.isFresh(this, subId, sec);
            searchLoadInFlight = true;
            searchMode = true;
            showSearchHint(getString(complete ? R.string.iptv_search_opening : R.string.iptv_search_partial));
            IptvSearchIndex.loadAsync(getApplicationContext(), subId, sec, items -> {
                searchLoadInFlight = false;
                if (isFinishing() || isDestroyed() || !sec.equals(currentSection)) {
                    pendingSearchQuery = null;
                    return;
                }
                if (searchQuery.trim().isEmpty()) {
                    pendingSearchQuery = null;
                    exitSearchMode();
                    return;
                }
                if (items != null && !items.isEmpty()) {
                    searchPool.clear();
                    searchPool.addAll(items);
                    prepareSearchPool();
                    applySearch(searchQuery);
                }
                String queued = pendingSearchQuery;
                pendingSearchQuery = null;
                if (queued != null && queued.trim().isEmpty()) {
                    queued = null;
                }
                if (!complete) {
                    startIndexBuild();
                } else if (queued != null && searchPool.isEmpty()) {
                    runGlobalSearch(queued);
                }
            });
            return;
        }
        startIndexBuild();
    }

    private void applyFtsSearch(String query, String sec, boolean allSections) {
        searchMode = true;
        final int gen = ++searchGen;
        final String q = query;
        try {
            searchExecutor.execute(() -> {
                IptvFtsStore fts = IptvFtsStore.getInstance(getApplicationContext());
                List<IptvModels.Item> rawHits = allSections
                        ? fts.searchAllSections(subId, q, 500)
                        : fts.search(subId, sec, q, 500);
                for (IptvModels.Item it : rawHits) {
                    ensurePlayUrl(it);
                }
                AdultGate.filterItems(this, rawHits);
                final List<IptvModels.Item> hits;
                if (allSections) {
                    List<IptvModels.Item> filteredAll = new ArrayList<>(rawHits.size());
                    for (IptvModels.Item it : rawHits) {
                        String itemSec = (it.type != null && !it.type.isEmpty()) ? it.type : sec;
                        if ("movie".equalsIgnoreCase(itemSec)) itemSec = "vod";
                        List<IptvModels.Item> checked = ArabicContent.filterItems(itemSec, null, Collections.singletonList(it));
                        if (!checked.isEmpty()) filteredAll.add(it);
                    }
                    hits = filteredAll;
                } else {
                    hits = ArabicContent.filterItems(sec, null, rawHits);
                }
                mainHandler.post(() -> {
                    if (gen != searchGen || isFinishing() || isDestroyed()) {
                        return;
                    }
                    searchResultsList.clear();
                    searchResultsList.addAll(hits);
                    rebuildMappedItems();
                    checkEmptyState();
                });
            });
        } catch (Exception ignored) {
        }
    }

    private void applySearch(String query) {
        if (searchPool.isEmpty()) {
            return;
        }
        searchMode = true;
        final int gen = ++searchGen;
        final String q = query;
        final List<IptvModels.Item> poolSnapshot = new ArrayList<>(searchPool);
        final String secSnapshot = currentSection;
        try {
            searchExecutor.execute(() -> {
                final List<IptvModels.Item> rawHits = IptvSearchIndex.filter(poolSnapshot, q);
                final List<IptvModels.Item> hits = ArabicContent.filterItems(secSnapshot, null, rawHits);
                mainHandler.post(() -> {
                    if (gen != searchGen || isFinishing() || isDestroyed()) {
                        return;
                    }
                    searchResultsList.clear();
                    searchResultsList.addAll(hits);
                    rebuildMappedItems();
                    checkEmptyState();
                });
            });
        } catch (Exception ignored) {
        }
    }

    private void startIndexBuild() {
        if (indexBuilding) {
            return;
        }
        indexBuilding = true;
        searchMode = true;
        final String sec = currentSection;
        showSearchHint(getString(R.string.iptv_search_building, 0));
        IptvSearchIndex.buildAsync(getApplicationContext(), subId, apiClient, server, mirrors, username, password, sec,
                new IptvSearchIndex.BuildListener() {
                    @Override
                    public void onProgress(int loaded, int pages) {
                        if (isFinishing() || isDestroyed() || !searchMode || !sec.equals(currentSection)) return;
                        showSearchHint(getString(R.string.iptv_search_building, loaded));
                    }

                    @Override
                    public void onDone(int total, String error) {
                        indexBuilding = false;
                        if (isFinishing() || isDestroyed()) return;
                        if (total <= 0) {
                            if (searchMode && sec.equals(currentSection)) {
                                showState(R.drawable.ic_search,
                                        getString(R.string.iptv_search_failed_title),
                                        getString(R.string.iptv_search_failed_body) + (error == null ? "" : "\n\n" + error),
                                        getString(R.string.iptv_retry_probe),
                                        null);
                            }
                            return;
                        }
                        if (sec.equals(currentSection)) {
                            updateIndexBadge();
                        }
                        if (!searchMode || !sec.equals(currentSection)) return;
                        IptvSearchIndex.loadAsync(getApplicationContext(), subId, sec, items -> {
                            if (isFinishing() || isDestroyed() || !sec.equals(currentSection)) return;
                            searchPool.clear();
                            if (items != null) searchPool.addAll(items);
                            prepareSearchPool();
                            if (searchQuery.trim().isEmpty()) {
                                exitSearchMode();
                            } else {
                                applySearch(searchQuery);
                            }
                        });
                    }
                });
    }
}
