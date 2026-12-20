package com.myplyr.mobile;

import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.media3.common.util.UnstableApi;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.myplyr.mobile.compose.HomeComposeController;
import com.myplyr.mobile.compose.HomeComposeHost;
import com.myplyr.mobile.compose.HomeHeroModel;
import com.myplyr.mobile.compose.HomeNavDestination;
import com.myplyr.mobile.compose.HomeScreenActions;
import com.myplyr.mobile.compose.HomeUiState;
import com.myplyr.mobile.compose.MyPlyrComposeThemeKt;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@OptIn(markerClass = UnstableApi.class)
public class MainActivity extends AppCompatActivity implements LinkAdapter.Listener {

    private static final long UNIFIED_SEARCH_DEBOUNCE_MS = 220L;

    private LinkStore store;
    private SettingsStore settingsStore;
    private HomeComposeController composeController;
    private UnifiedSearchEngine.RecentSearchStore recentSearchStore;

    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService searchExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "myplyr-home-search");
        t.setDaemon(true);
        return t;
    });
    private final AtomicInteger searchGeneration = new AtomicInteger(0);
    @Nullable private Runnable pendingSearchRunnable;

    private boolean isUnifiedSearchActive = false;
    private String unifiedSearchQuery = "";
    private UnifiedSearchEngine.SearchSource unifiedSearchFilter = UnifiedSearchEngine.SearchSource.ALL;
    private boolean isUnifiedSearching = false;
    private List<UnifiedSearchEngine.SearchResult> unifiedSearchResults = Collections.emptyList();
    private Map<UnifiedSearchEngine.SearchSource, Integer> unifiedSearchCounts = Collections.emptyMap();
    private List<String> recentSearches = Collections.emptyList();

    private String activeClipboardUrl = null;
    private static final String PREFS_CLIPBOARD = "myplyr_clipboard";
    private static final String KEY_DISMISSED_URLS = "dismissed_urls";

    private static final Set<String> MEDIA_EXTENSIONS = new HashSet<>(Arrays.asList(
            ".mp4", ".mkv", ".m3u8", ".mpd", ".ts", ".avi", ".mov", ".webm",
            ".flv", ".m4v", ".wmv", ".3gp", ".mp3", ".aac", ".flac", ".ogg",
            ".opus", ".m4a"
    ));

    private static final Set<String> SOCIAL_MEDIA_DOMAINS = new HashSet<>(Arrays.asList(
            "youtube.com", "youtu.be", "youtube-nocookie.com",
            "tiktok.com", "instagram.com", "instagr.am",
            "facebook.com", "fb.watch", "fb.com",
            "twitter.com", "x.com", "t.co",
            "reddit.com", "v.redd.it",
            "vimeo.com", "dailymotion.com", "dai.ly",
            "twitch.tv", "snapchat.com", "threads.net",
            "kick.com", "bilibili.com", "b23.tv",
            "rumble.com", "streamable.com",
            "pinterest.com", "pin.it",
            "soundcloud.com", "vk.com", "ok.ru"
    ));

    private boolean syncReceiverRegistered = false;
    private String appliedTheme = null;
    private final BroadcastReceiver syncReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refresh();
        }
    };

    private final HomeScreenActions homeActions = new HomeScreenActions() {
        @Override
        public void onNavSelect(@NonNull HomeNavDestination dest) {
            if (dest == HomeNavDestination.SERIES) {
                UiPolish.startSmooth(MainActivity.this, new Intent(MainActivity.this, MySeriesActivity.class));
            } else if (dest == HomeNavDestination.IPTV) {
                UiPolish.startSmooth(MainActivity.this, new Intent(MainActivity.this, IptvActivity.class));
            } else if (dest == HomeNavDestination.LOCAL) {
                UiPolish.startSmooth(MainActivity.this, new Intent(MainActivity.this, LocalMediaActivity.class));
            } else if (dest == HomeNavDestination.HISTORY) {
                UiPolish.startSmooth(MainActivity.this, new Intent(MainActivity.this, HistoryActivity.class));
            }
        }

        @Override
        public void onOpenStremio() {
            UiPolish.startSmooth(MainActivity.this, new Intent(MainActivity.this, StremioActivity.class));
        }

        @Override
        public void onOpenSocialDownload() {
            UiPolish.startSmooth(MainActivity.this, new Intent(MainActivity.this, SocialDownloadActivity.class));
        }

        @Override
        public void onOpenWebDav() {
            UiPolish.startSmooth(MainActivity.this, new Intent(MainActivity.this, WebDavActivity.class));
        }

        @Override
        public void onOpenDownloads() {
            UiPolish.startSmooth(MainActivity.this, new Intent(MainActivity.this, DownloadsActivity.class));
        }

        @Override
        public void onSyncNow() {
            Toast.makeText(MainActivity.this, R.string.sync_in_progress, Toast.LENGTH_SHORT).show();
            new SyncManager(MainActivity.this).syncNow((ok, last) -> {
                String timeStr = (last > 0)
                        ? new java.text.SimpleDateFormat("yyyy/MM/dd • HH:mm", Locale.getDefault()).format(new java.util.Date(last))
                        : "—";
                String msg = ok ? getString(R.string.sync_success, timeStr) : getString(R.string.sync_failed, timeStr);
                Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
            });
        }

        @Override
        public void onOpenThemePicker() {
            ThemePickerSheet.show(MainActivity.this, theme -> {
                appliedTheme = theme;
                MyPlyrComposeThemeKt.configureComposeEdgeToEdge(MainActivity.this, theme);
                refresh();
            });
        }

        @Override
        public void onOpenSettings() {
            UiPolish.startSmooth(MainActivity.this, new Intent(MainActivity.this, SettingsActivity.class));
        }

        @Override
        public void onClipboardPlay(@NonNull String url) {
            dismissClipboardPill(url);
            if (!url.isEmpty()) {
                saveAndPlay(LinkStore.autoName(url), url);
            }
        }

        @Override
        public void onClipboardDownload(@NonNull String url) {
            dismissClipboardPill(url);
            if (!url.isEmpty() && !BuildConfig.ARABIC_EDITION) {
                Intent intent = new Intent(MainActivity.this, SocialDownloadActivity.class);
                intent.putExtra("url", url);
                UiPolish.startSmooth(MainActivity.this, intent);
            }
        }

        @Override
        public void onClipboardDismiss(@NonNull String url) {
            dismissClipboardPill(url);
        }

        @Override
        public void onHeroPlay(@NonNull HomeHeroModel hero) {
            StremioHistoryTarget stremioTarget = parseStremioHistoryTarget(
                    hero.getKey(), hero.getUrl(), hero.getTitle(), hero.getPosMs(),
                    hero.getExplicitSeries(), hero.getExplicitSeason(), hero.getExplicitEp());
            if (stremioTarget != null) {
                openStremioDetailsFromHistory(stremioTarget);
                return;
            }
            if (StremioClient.isLoopbackUrl(hero.getUrl())) {
                if (tryOpenStremioByTitleOrBrowse(hero.getTitle(), hero.getPosMs())) {
                    return;
                }
            }
            String playUrl = MediaPlayResolver.resolveLocalPlayUrl(MainActivity.this, hero.getUrl(), hero.getTitle());
            if (playUrl == null || playUrl.isEmpty()) playUrl = hero.getUrl();
            if (playUrl == null || playUrl.isEmpty()) return;

            EpisodeTitleHelper.EpisodeDisplay disp = hero.getDisplay();
            Intent intent = new Intent(MainActivity.this, PlayerActivity.class);
            intent.putExtra("url", playUrl);
            String canonical = !disp.canonicalTitle().isEmpty() ? disp.canonicalTitle() : hero.getTitle();
            intent.putExtra("name", canonical);
            intent.putExtra("pos", hero.getPosMs());
            if (!hero.getKey().isEmpty()) intent.putExtra("key", hero.getKey());
            String ser = (hero.getExplicitSeries() != null && !hero.getExplicitSeries().isEmpty())
                    ? hero.getExplicitSeries() : disp.seriesName;
            if (ser != null && !ser.isEmpty()) intent.putExtra("series", ser);
            String sea = (hero.getExplicitSeason() != null && !hero.getExplicitSeason().isEmpty())
                    ? hero.getExplicitSeason() : (disp.seasonNum > 0 ? String.valueOf(disp.seasonNum) : "");
            if (!sea.isEmpty()) intent.putExtra("season", sea);
            String ep = (hero.getExplicitEp() != null && !hero.getExplicitEp().isEmpty())
                    ? hero.getExplicitEp() : (disp.episodeNum > 0 ? String.valueOf(disp.episodeNum) : "");
            if (!ep.isEmpty()) intent.putExtra("ep_num", ep);
            UiPolish.startSmooth(MainActivity.this, intent);
        }

        @Override
        public void onContinueItemClick(@NonNull JSONObject target) {
            String url = target.optString("url");
            String title = target.optString("title");
            long pos = target.optLong("pos", 0);
            String key = target.optString("key");
            String ser = target.optString("series", "");
            String sea = target.optString("season", "");
            String ep = target.optString("epNum", "");

            StremioHistoryTarget stremioTarget = parseStremioHistoryTarget(
                    key, url, title, pos, ser, sea, ep);
            if (stremioTarget != null) {
                openStremioDetailsFromHistory(stremioTarget);
                return;
            }
            if (StremioClient.isLoopbackUrl(url)) {
                if (tryOpenStremioByTitleOrBrowse(title, pos)) {
                    return;
                }
            }

            EpisodeTitleHelper.EpisodeDisplay d = EpisodeTitleHelper.resolve(title, ser, sea, ep);
            String cleanName = !d.canonicalTitle().isEmpty() ? d.canonicalTitle() : title;

            String playUrl = MediaPlayResolver.resolveLocalPlayUrl(MainActivity.this, url, title);
            if (playUrl == null || playUrl.isEmpty()) {
                playUrl = url;
            }

            if (playUrl != null && !playUrl.isEmpty()) {
                Intent intent = new Intent(MainActivity.this, PlayerActivity.class);
                intent.putExtra("url", playUrl);
                intent.putExtra("name", cleanName);
                intent.putExtra("pos", pos);
                if (key != null && !key.isEmpty()) {
                    intent.putExtra("key", key);
                }
                if (ser.isEmpty() && !d.seriesName.isEmpty()) ser = d.seriesName;
                if (!ser.isEmpty()) intent.putExtra("series", ser);
                if (sea.isEmpty() && d.seasonNum > 0) sea = String.valueOf(d.seasonNum);
                if (!sea.isEmpty()) intent.putExtra("season", sea);
                if (ep.isEmpty() && d.episodeNum > 0) ep = String.valueOf(d.episodeNum);
                if (!ep.isEmpty()) intent.putExtra("ep_num", ep);
                UiPolish.startSmooth(MainActivity.this, intent);
            }
        }

        @Override
        public void onPlayEntry(@NonNull JSONObject entry, long posMs) {
            startPlayer(entry, posMs);
        }

        @Override
        public void onOpenSummary(@NonNull JSONObject entry) {
            onSummary(entry);
        }

        @Override
        public void onAddLinkSubmit(@NonNull String name, @NonNull String url) {
            if (!(url.startsWith("http://") || url.startsWith("https://"))) {
                Toast.makeText(MainActivity.this, R.string.bad_url, Toast.LENGTH_LONG).show();
                return;
            }
            String finalName = name.isEmpty() ? LinkStore.autoName(url) : name;
            saveAndPlay(finalName, url);
        }

        @Override
        public void onRenameEntry(@NonNull JSONObject entry, @NonNull String newName) {
            if (!newName.isEmpty()) {
                store.rename(entry.optLong("id"), newName);
                refresh();
            }
        }

        @Override
        public void onDeleteEntry(@NonNull JSONObject entry) {
            performDeleteEntry(entry);
        }

        @Override
        public void onKeepOnly(@NonNull List<JSONObject> entries, @NonNull String label) {
            keepOnlyAndRefresh(entries, label);
        }

        @Override
        public void onWipeLibrary() {
            int count = 0;
            try {
                List<JSONObject> all = store.getAll();
                count = all == null ? 0 : all.size();
            } catch (Exception ignored) {
            }
            if (count == 0) {
                Toast.makeText(MainActivity.this, R.string.wipe_nothing, Toast.LENGTH_SHORT).show();
                return;
            }
            int removed = store.deleteAll();
            HistoryStore.getInstance(MainActivity.this).clearAll();
            refresh();
            Toast.makeText(MainActivity.this, getString(R.string.wipe_done, removed), Toast.LENGTH_LONG).show();
        }

        @Nullable
        @Override
        public String extractUrlFromText(@NonNull String text) {
            return extractUrl(text);
        }

        @Override
        public void onUnifiedSearchToggle(boolean active) {
            handleUnifiedSearchToggle(active);
        }

        @Override
        public void onUnifiedSearchQueryChange(@NonNull String query) {
            handleUnifiedSearchQueryChange(query);
        }

        @Override
        public void onUnifiedSearchSubmit(@NonNull String query) {
            handleUnifiedSearchSubmit(query);
        }

        @Override
        public void onUnifiedSearchFilterChange(@NonNull UnifiedSearchEngine.SearchSource filter) {
            handleUnifiedSearchFilterChange(filter);
        }

        @Override
        public void onUnifiedSearchResultClick(@NonNull UnifiedSearchEngine.SearchResult result) {
            handleUnifiedSearchResultClick(result);
        }

        @Override
        public void onRecentSearchClick(@NonNull String query) {
            String trimmed = query.trim();
            if (trimmed.isEmpty()) return;
            isUnifiedSearchActive = true;
            handleUnifiedSearchSubmit(trimmed);
        }

        @Override
        public void onClearRecentSearches() {
            if (recentSearchStore != null) {
                recentSearchStore.clear();
                recentSearches = Collections.emptyList();
            }
            refresh();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        setTheme(settingsStore.getThemeResId());
        appliedTheme = settingsStore.getAppTheme();
        super.onCreate(savedInstanceState);

        if (!ArabicContent.enabled()) new SyncManager(this).schedule();
        IptvPreset.applyIfNeeded(this);
        store = new LinkStore(this);
        recentSearchStore = UnifiedSearchEngine.RecentSearchStore.get(this);
        recentSearches = recentSearchStore.getRecent();
        registerSyncReceiver();

        HomeUiState initialState = buildCurrentHomeState();
        composeController = HomeComposeHost.attach(this, initialState, homeActions);

        handleIncomingIntent(getIntent());
        CrashReporter.checkAndPromptCrash(this);
        checkCorruptedLinksRecovery();
    }

    private void checkCorruptedLinksRecovery() {
        if (LinkStore.hasRecoveredBackup(this)) {
            File backupFile = LinkStore.getRecoveredBackupFile(this);
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.recovery_dialog_title)
                    .setMessage(R.string.recovery_dialog_msg)
                    .setPositiveButton(R.string.recovery_dialog_share, (dialog, which) -> {
                        LinkStore.clearRecoveredBackupFlag(this);
                        if (backupFile != null && backupFile.exists()) {
                            try {
                                Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", backupFile);
                                Intent intent = new Intent(Intent.ACTION_SEND);
                                intent.setType("text/plain");
                                intent.putExtra(Intent.EXTRA_STREAM, uri);
                                intent.putExtra(Intent.EXTRA_SUBJECT, "MyPlyr Recovered Links");
                                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                startActivity(Intent.createChooser(intent, getString(R.string.recovery_dialog_share)));
                            } catch (Exception e) {
                                android.util.Log.e("MainActivity", "Failed to share recovered backup", e);
                            }
                        }
                    })
                    .setNegativeButton(R.string.iptv_close, (dialog, which) ->
                            LinkStore.clearRecoveredBackupFlag(this))
                    .show();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_VIEW.equals(action) && intent.getData() != null) {
            String scheme = intent.getData().getScheme();
            if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                String url = intent.getData().toString();
                saveAndPlay(LinkStore.autoName(url), url);
            }
        } else if (Intent.ACTION_SEND.equals(action) && "text/plain".equals(intent.getType())) {
            String url = extractUrl(intent.getStringExtra(Intent.EXTRA_TEXT));
            if (url != null && composeController != null) {
                composeController.showAddLinkDialog(url);
            }
        }
        setIntent(new Intent());
    }

    private void saveAndPlay(String name, String url) {
        Toast.makeText(this, R.string.resolving_direct, Toast.LENGTH_SHORT).show();
        IptvApiClient apiClient = new IptvApiClient();
        apiClient.resolveDirectUrl(url, new IptvApiClient.Callback<String>() {
            @Override
            public void onSuccess(String resolvedUrl) {
                String finalUrl = (resolvedUrl != null && !resolvedUrl.isEmpty()) ? resolvedUrl : url;
                long id = store.add(name, finalUrl);
                startPlayer(id, -1);
            }

            @Override
            public void onError(String error) {
                long id = store.add(name, url);
                startPlayer(id, -1);
            }
        });
    }

    private static String extractUrl(String text) {
        if (text == null) return null;
        Matcher m = Pattern.compile("https?://[^\\s<>\"']+").matcher(text);
        return m.find() ? m.group() : null;
    }

    @Override
    public void onContinue(JSONObject entry) {
        startPlayer(entry, -1);
    }

    @Override
    public void onRestart(JSONObject entry) {
        startPlayer(entry, 0);
    }

    @Override
    public void onDelete(JSONObject entry) {
        performDeleteEntry(entry);
    }

    private void performDeleteEntry(JSONObject entry) {
        if (entry == null) return;
        long id = entry.optLong("id", -1);
        if (id <= 0) {
            Toast.makeText(this, R.string.delete_failed_refresh, Toast.LENGTH_SHORT).show();
            return;
        }
        boolean deleted = store.delete(id);
        boolean stillExists = false;
        for (JSONObject o : store.getAll()) {
            if (o != null && o.optLong("id") == id) {
                stillExists = true;
                break;
            }
        }
        if (!deleted || stillExists) {
            Toast.makeText(MainActivity.this, R.string.delete_failed, Toast.LENGTH_SHORT).show();
        } else {
            refresh();
        }
    }

    @Override
    public void onSummary(JSONObject entry) {
        if (entry == null) return;
        String name = entry.optString("name", "");
        if (name.isEmpty()) name = entry.optString("url", "");

        SeriesUtil.ExtractedInfo info = SeriesUtil.extract(name);
        String seriesTitle = (info != null && info.seriesTitle != null && !info.seriesTitle.isEmpty())
                ? info.seriesTitle : name;
        int season = (info != null) ? info.seasonNum : -1;
        int episode = (info != null) ? info.episodeNum : -1;

        EpisodeSummarySheet.newInstance(seriesTitle, season, episode, name)
                .show(getSupportFragmentManager(), "episode_summary");
    }

    @Override
    public void onRename(JSONObject entry) {
        if (entry == null) return;
        keepOnlyAndRefresh(Collections.singletonList(entry), entry.optString("name", ""));
    }

    @Override
    public void onKeepOnlySeries(List<JSONObject> episodes) {
        if (episodes == null || episodes.isEmpty()) return;
        String label = "";
        SeriesUtil.ExtractedInfo info = SeriesUtil.extract(episodes.get(0).optString("name", ""));
        if (info != null && info.seriesTitle != null && !info.seriesTitle.isEmpty()) label = info.seriesTitle;
        if (label.isEmpty()) label = episodes.get(0).optString("name", "");
        keepOnlyAndRefresh(episodes, label);
    }

    private void keepOnlyAndRefresh(List<JSONObject> keepEntries, String label) {
        try {
            Set<Long> keepIds = new HashSet<>();
            Map<String, JSONObject> keepByUrl = new LinkedHashMap<>();
            for (JSONObject o : keepEntries) {
                if (o == null) continue;
                keepIds.add(o.optLong("id", 0L));
                String u = o.optString("url", "");
                if (!u.isEmpty()) keepByUrl.put(u, o);
            }

            Map<String, String> syncKeys = new HashMap<>();
            HistoryStore hs = HistoryStore.getInstance(this);
            for (JSONObject o : hs.getAll()) {
                if (o == null) continue;
                String u = o.optString("url", "");
                String k = o.optString("key", "");
                if (!u.isEmpty() && k != null && !k.isEmpty()) syncKeys.put(u, k);
            }

            store.deleteAllExcept(keepIds);
            hs.clearAll();

            for (Map.Entry<String, JSONObject> e : keepByUrl.entrySet()) {
                JSONObject o = e.getValue();
                long pos = o.optLong("pos", 0);
                long dur = o.optLong("dur", 0);
                if (pos <= 0) continue;
                hs.addOrUpdate(o.optString("name", ""), e.getKey(), null, "video", pos, dur > 0 ? dur : -1L, syncKeys.get(e.getKey()));
            }

            refresh();
            android.util.Log.i("MainActivity", "keep-only done: kept=" + keepIds.size() + " label=" + label);
            Toast.makeText(this, getString(R.string.keep_only_done, label), Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            android.util.Log.e("MainActivity", "keepOnly failed", e);
            Toast.makeText(this, getString(R.string.refresh_exception,
                    e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()),
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void startPlayer(long id, long pos) {
        JSONObject entry = store.get(id);
        if (entry != null) {
            startPlayer(entry, pos);
        } else {
            Intent i = new Intent(this, PlayerActivity.class);
            i.putExtra("id", id);
            if (pos >= 0) i.putExtra("pos", pos);
            UiPolish.startSmooth(this, i);
        }
    }

    private void startPlayer(JSONObject entry, long pos) {
        if (entry == null) return;
        long id = entry.optLong("id", -1);
        String name = entry.optString("name", "");
        String url = entry.optString("url", "");
        String key = entry.optString("key", "");
        long resumeMs = pos >= 0 ? pos : Math.max(0L, entry.optLong("pos", 0L));

        StremioHistoryTarget stremioTarget = parseStremioHistoryTarget(
                key, url, name, resumeMs,
                entry.optString("series", null),
                entry.optString("season", null),
                entry.optString("epNum", null));
        if (stremioTarget != null) {
            openStremioDetailsFromHistory(stremioTarget);
            return;
        }
        if (StremioClient.isLoopbackUrl(url)) {
            if (tryOpenStremioByTitleOrBrowse(name, resumeMs)) {
                return;
            }
        }

        String localUrl = MediaPlayResolver.resolveLocalPlayUrl(this, url, name);

        Intent i = new Intent(this, PlayerActivity.class);
        if (id > 0) i.putExtra("id", id);
        if (localUrl != null && !localUrl.isEmpty()) {
            i.putExtra("url", localUrl);
        } else if (url != null && !url.isEmpty()) {
            i.putExtra("url", url);
        }
        if (!name.isEmpty()) i.putExtra("name", name);
        if (pos >= 0) {
            i.putExtra("pos", pos);
        } else {
            long p = entry.optLong("pos", -1);
            if (p > 0) i.putExtra("pos", p);
        }
        UiPolish.startSmooth(this, i);
    }

    private HomeUiState buildCurrentHomeState() {
        return HomeComposeHost.buildState(
                this,
                activeClipboardUrl,
                isCompactHeight(),
                isUnifiedSearchActive,
                unifiedSearchQuery,
                unifiedSearchFilter,
                isUnifiedSearching,
                unifiedSearchResults,
                unifiedSearchCounts,
                recentSearches
        );
    }

    private void refresh() {
        try {
            if (composeController != null) {
                composeController.updateState(buildCurrentHomeState());
            }
        } catch (Exception e) {
            android.util.Log.e("MainActivity", "Exception during refresh()", e);
            String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            Toast.makeText(this, getString(R.string.refresh_exception, msg), Toast.LENGTH_SHORT).show();
        }
    }

    private void cancelPendingUnifiedSearch() {
        if (pendingSearchRunnable != null) {
            searchHandler.removeCallbacks(pendingSearchRunnable);
            pendingSearchRunnable = null;
        }
    }

    private void handleUnifiedSearchToggle(boolean active) {
        isUnifiedSearchActive = active;
        if (!active) {
            cancelPendingUnifiedSearch();
            searchGeneration.incrementAndGet();
            unifiedSearchQuery = "";
            unifiedSearchFilter = UnifiedSearchEngine.SearchSource.ALL;
            isUnifiedSearching = false;
            unifiedSearchResults = Collections.emptyList();
            unifiedSearchCounts = Collections.emptyMap();
        } else {
            if (recentSearchStore != null) {
                recentSearches = recentSearchStore.getRecent();
            }
            if (!unifiedSearchQuery.trim().isEmpty()) {
                isUnifiedSearching = true;
                int gen = searchGeneration.incrementAndGet();
                executeUnifiedSearch(gen, unifiedSearchQuery, unifiedSearchFilter);
            }
        }
        refresh();
    }

    private void handleUnifiedSearchQueryChange(@Nullable String query) {
        String clean = query != null ? query : "";
        if (clean.equals(unifiedSearchQuery)) {
            return;
        }
        unifiedSearchQuery = clean;
        cancelPendingUnifiedSearch();

        if (clean.trim().isEmpty()) {
            searchGeneration.incrementAndGet();
            isUnifiedSearching = false;
            unifiedSearchResults = Collections.emptyList();
            unifiedSearchCounts = Collections.emptyMap();
            if (recentSearchStore != null) {
                recentSearches = recentSearchStore.getRecent();
            }
            refresh();
            return;
        }

        isUnifiedSearching = true;
        refresh();
        final int gen = searchGeneration.incrementAndGet();
        final String qSnapshot = clean;
        final UnifiedSearchEngine.SearchSource filterSnapshot = unifiedSearchFilter;
        pendingSearchRunnable = () -> {
            pendingSearchRunnable = null;
            executeUnifiedSearch(gen, qSnapshot, filterSnapshot);
        };
        searchHandler.postDelayed(pendingSearchRunnable, UNIFIED_SEARCH_DEBOUNCE_MS);
    }

    private void handleUnifiedSearchSubmit(@Nullable String query) {
        String raw = query != null ? query : "";
        String trimmed = raw.trim();
        cancelPendingUnifiedSearch();
        unifiedSearchQuery = raw;

        if (trimmed.isEmpty()) {
            searchGeneration.incrementAndGet();
            isUnifiedSearching = false;
            unifiedSearchResults = Collections.emptyList();
            unifiedSearchCounts = Collections.emptyMap();
            if (recentSearchStore != null) {
                recentSearches = recentSearchStore.getRecent();
            }
            refresh();
            return;
        }

        if (recentSearchStore != null) {
            recentSearchStore.add(trimmed);
            recentSearches = recentSearchStore.getRecent();
        }
        isUnifiedSearching = true;
        refresh();
        final int gen = searchGeneration.incrementAndGet();
        executeUnifiedSearch(gen, trimmed, unifiedSearchFilter);
    }

    private void handleUnifiedSearchFilterChange(@Nullable UnifiedSearchEngine.SearchSource filter) {
        UnifiedSearchEngine.SearchSource next = filter != null ? filter : UnifiedSearchEngine.SearchSource.ALL;
        if (next == unifiedSearchFilter) {
            return;
        }
        unifiedSearchFilter = next;
        if (unifiedSearchQuery.trim().isEmpty()) {
            refresh();
            return;
        }
        cancelPendingUnifiedSearch();
        isUnifiedSearching = true;
        refresh();
        final int gen = searchGeneration.incrementAndGet();
        executeUnifiedSearch(gen, unifiedSearchQuery, next);
    }

    private void executeUnifiedSearch(final int gen,
                                      @NonNull final String query,
                                      @NonNull final UnifiedSearchEngine.SearchSource filter) {
        try {
            searchExecutor.execute(() -> {
                if (gen != searchGeneration.get() || isFinishing() || isDestroyed()) {
                    return;
                }
                final UnifiedSearchEngine.SearchResponse response =
                        UnifiedSearchEngine.searchWithCounts(getApplicationContext(), query, filter);
                searchHandler.post(() -> {
                    if (gen != searchGeneration.get() || isFinishing() || isDestroyed()) {
                        return;
                    }
                    isUnifiedSearching = false;
                    unifiedSearchResults = response.results;
                    unifiedSearchCounts = response.countsBySource;
                    refresh();
                });
            });
        } catch (Throwable t) {
            isUnifiedSearching = false;
            refresh();
        }
    }

    private void handleUnifiedSearchResultClick(@NonNull UnifiedSearchEngine.SearchResult result) {
        String trimmedQ = unifiedSearchQuery != null ? unifiedSearchQuery.trim() : "";
        if (!trimmedQ.isEmpty() && recentSearchStore != null) {
            recentSearchStore.add(trimmedQ);
            recentSearches = recentSearchStore.getRecent();
        }

        switch (result.source) {
            case IPTV:
                launchIptvSearchResult(result);
                break;
            case STREMIO:
                launchStremioSearchResult(result);
                break;
            case LINKS:
            case HISTORY:
            case DOWNLOADS:
            default:
                launchMediaSearchResult(result);
                break;
        }
    }

    private void launchIptvSearchResult(@NonNull UnifiedSearchEngine.SearchResult result) {
        if ("series".equalsIgnoreCase(result.iptvType)
                && !result.iptvServer.isEmpty()
                && !result.iptvItemId.isEmpty()) {
            if (result.subId > 0L) {
                IptvStore.setCurrentSubId(this, result.subId);
            }
            Intent intent = new Intent(this, IptvSeriesActivity.class);
            intent.putExtra("id", result.subId);
            intent.putExtra("server", result.iptvServer);
            if (!result.mirrors.isEmpty()) {
                intent.putStringArrayListExtra("mirrors", new ArrayList<>(result.mirrors));
            }
            intent.putExtra("username", result.iptvUsername);
            intent.putExtra("password", result.iptvPassword);
            intent.putExtra("series_id", result.iptvItemId);
            intent.putExtra("name", result.title);
            if (!result.posterUrl.isEmpty()) {
                intent.putExtra("cover", result.posterUrl);
            }
            UiPolish.startSmooth(this, intent);
            return;
        }

        String playUrl = result.url;
        if (playUrl.isEmpty() && !result.iptvServer.isEmpty() && !result.iptvItemId.isEmpty()) {
            String sec = result.iptvType.isEmpty() ? "live" : result.iptvType;
            String safeExt = LiveStreamHelper.normalizeContainerExt(sec, "");
            String built = IptvApiClient.buildPlayUrl(
                    result.iptvServer, result.iptvUsername, result.iptvPassword, sec, result.iptvItemId, safeExt);
            if (built != null) playUrl = built;
        }
        if (playUrl.isEmpty()) {
            Toast.makeText(this, R.string.play_error, Toast.LENGTH_SHORT).show();
            return;
        }
        if (result.subId > 0L) {
            IptvStore.setCurrentSubId(this, result.subId);
        }

        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putExtra("url", playUrl);
        if (!result.title.isEmpty()) intent.putExtra("name", result.title);
        String key = !result.historyKey.isEmpty()
                ? result.historyKey
                : (!result.iptvItemId.isEmpty()
                ? ("iptv:" + (result.iptvType.isEmpty() ? "live" : result.iptvType) + ":" + result.iptvItemId)
                : "");
        if (!key.isEmpty()) intent.putExtra("key", key);
        if (result.subId > 0L) intent.putExtra("sub_id", result.subId);
        if (!result.categoryId.isEmpty()) intent.putExtra("cat_id", result.categoryId);
        if (!result.channelId.isEmpty()) {
            intent.putExtra("channel_id", result.channelId);
        } else if (!result.iptvItemId.isEmpty()) {
            intent.putExtra("channel_id", result.iptvItemId);
        }
        if (!result.epgId.isEmpty()) intent.putExtra("epg_id", result.epgId);
        if (!result.iptvServer.isEmpty()) intent.putExtra("server", result.iptvServer);
        if (!result.mirrors.isEmpty()) {
            intent.putStringArrayListExtra("mirrors", new ArrayList<>(result.mirrors));
        }
        if (result.resumePosMs > 0L) intent.putExtra("pos", result.resumePosMs);
        UiPolish.startSmooth(this, intent);
    }

    private void launchStremioSearchResult(@NonNull UnifiedSearchEngine.SearchResult result) {
        if (result.stremioMetaId.isEmpty()) {
            UiPolish.startSmooth(this, new Intent(this, StremioActivity.class));
            return;
        }
        Intent details = new Intent(this, StremioDetailsActivity.class);
        details.putExtra(StremioModels.EXTRA_STREMIO_TYPE,
                result.stremioMetaType.isEmpty() ? "movie" : result.stremioMetaType);
        details.putExtra(StremioModels.EXTRA_STREMIO_ID, result.stremioMetaId);
        if (!result.title.isEmpty()) {
            details.putExtra(StremioModels.EXTRA_STREMIO_TITLE, result.title);
        }
        if (!result.posterUrl.isEmpty()) {
            details.putExtra(StremioModels.EXTRA_STREMIO_POSTER, result.posterUrl);
        }
        if (result.stremioSeason > 0) {
            details.putExtra(StremioModels.EXTRA_STREMIO_SEASON, result.stremioSeason);
        }
        if (result.stremioEpisode > 0) {
            details.putExtra(StremioModels.EXTRA_STREMIO_EPISODE, result.stremioEpisode);
        }
        if (result.resumePosMs > 0L) {
            details.putExtra(StremioModels.EXTRA_STREMIO_RESUME_MS, result.resumePosMs);
        }
        UiPolish.startSmooth(this, details);
    }

    private void launchMediaSearchResult(@NonNull UnifiedSearchEngine.SearchResult result) {
        if (result.source == UnifiedSearchEngine.SearchSource.HISTORY) {
            StremioHistoryTarget stremioTarget = parseStremioHistoryTarget(
                    result.historyKey,
                    result.url,
                    result.title,
                    result.resumePosMs,
                    result.seriesName.isEmpty() ? null : result.seriesName,
                    result.seasonStr.isEmpty() ? null : result.seasonStr,
                    result.epNumStr.isEmpty() ? null : result.epNumStr);
            if (stremioTarget != null) {
                openStremioDetailsFromHistory(stremioTarget);
                return;
            }
            if (StremioClient.isLoopbackUrl(result.url)) {
                if (tryOpenStremioByTitleOrBrowse(result.title, result.resumePosMs)) {
                    return;
                }
            }
        }

        String playUrl = null;
        if (!result.localPath.isEmpty()) {
            File localFile = new File(result.localPath);
            if (localFile.exists() && localFile.length() > 0L) {
                playUrl = Uri.fromFile(localFile).toString();
            }
        }
        if ((playUrl == null || playUrl.isEmpty()) && !result.url.isEmpty()) {
            String resolvedLocal = MediaPlayResolver.resolveLocalPlayUrl(this, result.url, result.title);
            playUrl = (resolvedLocal != null && !resolvedLocal.isEmpty()) ? resolvedLocal : result.url;
        }
        if (playUrl == null || playUrl.isEmpty()) {
            int msgRes = result.source == UnifiedSearchEngine.SearchSource.DOWNLOADS
                    ? R.string.download_file_not_found
                    : R.string.play_error;
            Toast.makeText(this, msgRes, Toast.LENGTH_SHORT).show();
            return;
        }

        Intent intent = new Intent(this, PlayerActivity.class);
        if (result.linkEntryId > 0L) intent.putExtra("id", result.linkEntryId);
        intent.putExtra("url", playUrl);
        if (!result.localPath.isEmpty()) intent.putExtra("local_path", result.localPath);
        if (!result.title.isEmpty()) intent.putExtra("name", result.title);
        if (result.resumePosMs > 0L) intent.putExtra("pos", result.resumePosMs);
        if (!result.historyKey.isEmpty()) intent.putExtra("key", result.historyKey);
        if (!result.seriesName.isEmpty()) intent.putExtra("series", result.seriesName);
        if (!result.seasonStr.isEmpty()) intent.putExtra("season", result.seasonStr);
        if (!result.epNumStr.isEmpty()) intent.putExtra("ep_num", result.epNumStr);
        UiPolish.startSmooth(this, intent);
    }

    private boolean isCompactHeight() {
        android.content.res.Configuration cfg = getResources().getConfiguration();
        return cfg.screenHeightDp < 520;
    }

    /** Parsed Stremio target extracted from a History / Continue Watching entry. */
    public static final class StremioHistoryTarget {
        @NonNull public final String type;
        @NonNull public final String baseId;
        @NonNull public final String fullId;
        @NonNull public final String title;
        public final int season;
        public final int episode;
        public final long resumeMs;

        public StremioHistoryTarget(@NonNull String type,
                                    @NonNull String baseId,
                                    @NonNull String fullId,
                                    @NonNull String title,
                                    int season,
                                    int episode,
                                    long resumeMs) {
            this.type = type;
            this.baseId = baseId;
            this.fullId = fullId;
            this.title = title;
            this.season = Math.max(0, season);
            this.episode = Math.max(0, episode);
            this.resumeMs = Math.max(0L, resumeMs);
        }
    }

    @Nullable
    public static StremioHistoryTarget parseStremioHistoryTarget(@Nullable String key,
                                                                 @Nullable String url,
                                                                 @Nullable String title,
                                                                 long posMs,
                                                                 @Nullable String explicitSeries,
                                                                 @Nullable String explicitSeason,
                                                                 @Nullable String explicitEp) {
        String source = null;
        if (key != null && key.trim().regionMatches(true, 0, "stremio:", 0, 8)) {
            source = key.trim().substring(8).trim();
        } else if (url != null && url.trim().regionMatches(true, 0, "stremio:", 0, 8)) {
            source = url.trim().substring(8).trim();
        }
        if (source == null || source.isEmpty()) {
            return null;
        }

        String type = "";
        String fullId = source;
        if (source.regionMatches(true, 0, "movie:", 0, 6)) {
            type = "movie";
            fullId = source.substring(6).trim();
        } else if (source.regionMatches(true, 0, "series:", 0, 7)) {
            type = "series";
            fullId = source.substring(7).trim();
        } else if (source.regionMatches(true, 0, "anime:", 0, 6)) {
            type = "anime";
            fullId = source.substring(6).trim();
        }
        if (fullId.isEmpty()) {
            return null;
        }

        String baseId = fullId;
        int season = EpisodeTitleHelper.parsePositiveInt(explicitSeason);
        int episode = EpisodeTitleHelper.parsePositiveInt(explicitEp);
        String[] parts = fullId.split(":");
        if (parts.length >= 3) {
            baseId = parts[0].trim();
            try {
                int parsedS = Integer.parseInt(parts[1].trim());
                int parsedE = Integer.parseInt(parts[2].trim());
                if (season <= 0 && parsedS >= 0) season = parsedS;
                if (episode <= 0 && parsedE > 0) episode = parsedE;
            } catch (NumberFormatException ignored) {
            }
        } else if (parts.length == 2 && !parts[0].trim().isEmpty()) {
            baseId = parts[0].trim();
        }
        if (baseId.isEmpty()) {
            return null;
        }

        if (type.isEmpty()) {
            type = (parts.length >= 3 || season > 0 || episode > 0) ? "series" : "movie";
        }
        String cleanTitle = (explicitSeries != null && !explicitSeries.trim().isEmpty() && "series".equalsIgnoreCase(type))
                ? explicitSeries.trim()
                : (title != null ? title.trim() : "");

        return new StremioHistoryTarget(type, baseId, fullId, cleanTitle, season, episode, Math.max(0L, posMs));
    }

    private void openStremioDetailsFromHistory(@NonNull StremioHistoryTarget target) {
        Intent details = new Intent(this, StremioDetailsActivity.class);
        details.putExtra(StremioModels.EXTRA_STREMIO_TYPE, target.type);
        details.putExtra(StremioModels.EXTRA_STREMIO_ID, target.baseId);
        if (!target.title.isEmpty()) {
            details.putExtra(StremioModels.EXTRA_STREMIO_TITLE, target.title);
        }
        if (target.season > 0) {
            details.putExtra(StremioModels.EXTRA_STREMIO_SEASON, target.season);
        }
        if (target.episode > 0) {
            details.putExtra(StremioModels.EXTRA_STREMIO_EPISODE, target.episode);
        }
        if (target.resumeMs > 0L) {
            details.putExtra(StremioModels.EXTRA_STREMIO_RESUME_MS, target.resumeMs);
        }
        try {
            for (StremioModels.ContinueWatchingItem cw : StremioStore.get(this).getContinueWatching()) {
                if (cw != null && (target.fullId.equalsIgnoreCase(cw.stremioId)
                        || target.baseId.equalsIgnoreCase(cw.imdbId))) {
                    if (!cw.poster.isEmpty()) {
                        details.putExtra(StremioModels.EXTRA_STREMIO_POSTER, cw.poster);
                    }
                    if (target.title.isEmpty() && !cw.title.isEmpty()) {
                        details.putExtra(StremioModels.EXTRA_STREMIO_TITLE, cw.title);
                    }
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
        UiPolish.startSmooth(this, details);
    }

    private boolean tryOpenStremioByTitleOrBrowse(@Nullable String title, long posMs) {
        try {
            String needle = title != null ? title.trim().toLowerCase(Locale.ROOT) : "";
            for (StremioModels.ContinueWatchingItem cw : StremioStore.get(this).getContinueWatching()) {
                if (cw == null || cw.imdbId.isEmpty()) continue;
                String cwTitle = cw.title.trim().toLowerCase(Locale.ROOT);
                if (!needle.isEmpty() && !cwTitle.isEmpty()
                        && (needle.contains(cwTitle) || cwTitle.contains(needle))) {
                    openStremioDetailsFromHistory(new StremioHistoryTarget(
                            cw.type, cw.imdbId, cw.stremioId, cw.title,
                            cw.season, cw.episode, posMs > 0L ? posMs : cw.posMs));
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        UiPolish.startSmooth(this, new Intent(this, StremioActivity.class));
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        try {
            String currentTheme = new SettingsStore(this).getAppTheme();
            if (appliedTheme != null && !appliedTheme.equals(currentTheme)) {
                appliedTheme = currentTheme;
                MyPlyrComposeThemeKt.configureComposeEdgeToEdge(this, currentTheme);
            }
        } catch (Exception ignored) {
        }
        if (recentSearchStore != null) {
            recentSearches = recentSearchStore.getRecent();
        }
        refresh();
        if (isUnifiedSearchActive && !unifiedSearchQuery.trim().isEmpty()) {
            executeUnifiedSearch(searchGeneration.incrementAndGet(), unifiedSearchQuery, unifiedSearchFilter);
        }
        scheduleClipboardInspection();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            inspectClipboardIfReady();
        }
    }

    private void scheduleClipboardInspection() {
        if (getWindow() != null && getWindow().getDecorView() != null) {
            getWindow().getDecorView().post(this::inspectClipboardIfReady);
        }
    }

    private void inspectClipboardIfReady() {
        if (isFinishing() || isDestroyed() || !hasWindowFocus()) {
            return;
        }
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) {
                return;
            }
            ClipDescription desc = cm.getPrimaryClipDescription();
            if (desc != null
                    && !desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)
                    && !desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)) {
                return;
            }
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) {
                return;
            }
            ClipData.Item item = clip.getItemAt(0);
            if (item == null) {
                return;
            }
            CharSequence rawSeq = item.getText();
            if (rawSeq == null) {
                rawSeq = item.coerceToText(this);
            }
            String detectedUrl = extractSmartClipboardUrl(rawSeq != null ? rawSeq.toString() : null);
            if (detectedUrl == null || isClipboardUrlDismissed(detectedUrl)) {
                return;
            }
            if (!detectedUrl.equals(activeClipboardUrl)) {
                activeClipboardUrl = detectedUrl;
                refresh();
            }
        } catch (Throwable ignored) {
        }
    }

    private void dismissClipboardPill(String url) {
        if (url != null && !url.isEmpty()) {
            markClipboardUrlDismissed(url);
        }
        activeClipboardUrl = null;
        refresh();
    }

    private boolean isClipboardUrlDismissed(String url) {
        if (url == null || url.isEmpty()) return true;
        try {
            SharedPreferences sp = getSharedPreferences(PREFS_CLIPBOARD, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_DISMISSED_URLS, "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                if (url.equals(arr.optString(i, ""))) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private void markClipboardUrlDismissed(String url) {
        if (url == null || url.isEmpty()) return;
        try {
            SharedPreferences sp = getSharedPreferences(PREFS_CLIPBOARD, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_DISMISSED_URLS, "[]");
            JSONArray oldArr = new JSONArray(raw);
            JSONArray newArr = new JSONArray();
            newArr.put(url);
            for (int i = 0; i < oldArr.length() && newArr.length() < 30; i++) {
                String existing = oldArr.optString(i, "");
                if (!existing.isEmpty() && !url.equals(existing)) {
                    newArr.put(existing);
                }
            }
            sp.edit().putString(KEY_DISMISSED_URLS, newArr.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public static String extractSmartClipboardUrl(String rawText) {
        if (rawText == null) return null;
        String url = extractUrl(rawText.trim());
        if (url == null) return null;
        while (url.length() > 8 && ".,;:!?)]}'\"".indexOf(url.charAt(url.length() - 1)) >= 0) {
            url = url.substring(0, url.length() - 1);
        }
        return isSmartMediaOrSocialUrl(url) ? url : null;
    }

    public static boolean isSmartMediaOrSocialUrl(String url) {
        if (url == null) return false;
        String trimmed = url.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (!(lower.startsWith("http://") || lower.startsWith("https://"))) {
            return false;
        }
        try {
            URI uri = URI.create(trimmed);
            String host = uri.getHost();
            if (host == null || host.isEmpty()) return false;
            host = host.toLowerCase(Locale.ROOT);
            if (host.startsWith("www.")) host = host.substring(4);

            for (String domain : SOCIAL_MEDIA_DOMAINS) {
                if (host.equals(domain) || host.endsWith("." + domain)) {
                    return true;
                }
            }

            String path = uri.getPath() != null ? uri.getPath().toLowerCase(Locale.ROOT) : "";
            for (String ext : MEDIA_EXTENSIONS) {
                if (path.endsWith(ext)) {
                    return true;
                }
            }

            String query = uri.getQuery() != null ? uri.getQuery().toLowerCase(Locale.ROOT) : "";
            return path.contains("/live/")
                    || path.contains("/movie/")
                    || path.contains("/series/")
                    || path.contains("/timeshift/")
                    || query.contains("output=m3u8")
                    || query.contains("output=ts")
                    || (path.endsWith("/get.php") && query.contains("username="));
        } catch (Exception e) {
            return false;
        }
    }

    private void registerSyncReceiver() {
        try {
            IntentFilter filter = new IntentFilter(SyncManager.ACTION_SYNC_COMPLETED);
            androidx.core.content.ContextCompat.registerReceiver(
                    this,
                    syncReceiver,
                    filter,
                    androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
            syncReceiverRegistered = true;
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        cancelPendingUnifiedSearch();
        searchHandler.removeCallbacksAndMessages(null);
        searchExecutor.shutdownNow();
        if (syncReceiverRegistered) {
            try {
                unregisterReceiver(syncReceiver);
            } catch (Exception ignored) {
            }
            syncReceiverRegistered = false;
        }
        super.onDestroy();
    }
}
