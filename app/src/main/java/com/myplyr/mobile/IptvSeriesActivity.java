package com.myplyr.mobile;

import android.content.ComponentCallbacks2;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.util.UnstableApi;

import com.myplyr.mobile.compose.IptvSeriesActions;
import com.myplyr.mobile.compose.IptvSeriesComposeController;
import com.myplyr.mobile.compose.IptvSeriesComposeHost;
import com.myplyr.mobile.compose.IptvSeriesUiState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@OptIn(markerClass = UnstableApi.class)
public class IptvSeriesActivity extends AppCompatActivity {

    private static final int MAX_SERIES_CACHE_ENTRIES = 20;
    private static final Map<String, List<IptvModels.Season>> SERIES_CACHE =
            Collections.synchronizedMap(
                    new LinkedHashMap<String, List<IptvModels.Season>>(16, 0.75f, true) {
                        @Override
                        protected boolean removeEldestEntry(Map.Entry<String, List<IptvModels.Season>> eldest) {
                            return size() > MAX_SERIES_CACHE_ENTRIES;
                        }
                    });

    public static void trimMemory(int level) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
                || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            SERIES_CACHE.clear();
        }
    }

    private IptvApiClient apiClient;
    private IptvStore store;
    private SettingsStore settingsStore;
    private IptvSeriesComposeController composeController;

    private long subId = -1;
    private List<String> mirrors;
    private long lastEpisodeClickTime = 0;

    private String server;
    private String username;
    private String password;
    private String seriesId;
    private String seriesName;
    private String seriesCover;

    private List<IptvModels.Season> loadedSeasons = new ArrayList<>();
    private IptvModels.Season currentSeason;
    private int selectedSeasonIndex = 0;
    private boolean isLoading = true;
    private String errorText = null;

    private final IptvApiClient.OnServerChangeListener serverChangeListener = newWorkingServer -> {
        server = newWorkingServer;
        if (subId > 0 && store != null) {
            store.updateServer(subId, newWorkingServer);
        }
    };

    private String seriesCacheKey() {
        String u = (username == null) ? "" : username.trim().toLowerCase();
        String s = (server == null) ? "" : server.trim().toLowerCase();
        String id = (seriesId == null) ? "" : seriesId.trim();
        return u + "@" + s + "#" + id;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        setTheme(settingsStore.getThemeResId());
        super.onCreate(savedInstanceState);

        store = new IptvStore(this);
        apiClient = new IptvApiClient();

        subId = getIntent().getLongExtra("id", -1);
        IptvStore.setCurrentSubId(this, subId);
        server = getIntent().getStringExtra("server");
        username = getIntent().getStringExtra("username");
        password = getIntent().getStringExtra("password");
        seriesId = getIntent().getStringExtra("series_id");
        seriesName = getIntent().getStringExtra("name");
        seriesCover = getIntent().getStringExtra("cover");

        mirrors = getIntent().getStringArrayListExtra("mirrors");
        if ((mirrors == null || mirrors.isEmpty()) && subId > 0) {
            mirrors = store.getMirrors(subId);
        }
        if ((mirrors == null || mirrors.isEmpty()) && server != null && (server.contains("alico20") || server.contains("tg7080"))) {
            mirrors = IptvStore.defaultMirrors();
        }

        composeController = IptvSeriesComposeHost.attach(
                this,
                buildUiState(),
                createActions()
        );

        loadSeriesInfo();
    }

    private IptvSeriesUiState buildUiState() {
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        return IptvSeriesComposeHost.buildState(
                this,
                themeId,
                seriesId,
                seriesName,
                seriesCover,
                isLoading,
                errorText,
                loadedSeasons,
                selectedSeasonIndex
        );
    }

    private void refreshUi() {
        if (composeController != null && !isFinishing() && !isDestroyed()) {
            composeController.updateState(buildUiState());
        }
    }

    private IptvSeriesActions createActions() {
        return new IptvSeriesActions() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onRetry() {
                loadSeriesInfo();
            }

            @Override
            public void onSelectSeason(int index) {
                if (index >= 0 && index < loadedSeasons.size()) {
                    selectedSeasonIndex = index;
                    currentSeason = loadedSeasons.get(index);
                    refreshUi();
                }
            }

            @Override
            public void onToggleSeriesFavorite() {
                toggleSeriesFavorite();
            }

            @Override
            public void onConfirmBatchDownload() {
                if (currentSeason == null || currentSeason.episodes == null || currentSeason.episodes.isEmpty()) {
                    Toast.makeText(IptvSeriesActivity.this, R.string.iptv_no_episodes_for_season, Toast.LENGTH_SHORT).show();
                    return;
                }
                DownloadHelper.startBatchDownload(IptvSeriesActivity.this, currentSeason.episodes, seriesName, apiClient);
            }

            @Override
            public void onExportBatchLinks() {
                exportCurrentSeasonLinks();
            }

            @Override
            public void onEpisodeClick(@NonNull IptvModels.Episode episode) {
                long now = SystemClock.elapsedRealtime();
                if (now - lastEpisodeClickTime < 1200) return;
                lastEpisodeClickTime = now;

                Intent intent = new Intent(IptvSeriesActivity.this, PlayerActivity.class);
                intent.putExtra("url", episode.streamUrl);
                String seasonNum = currentSeason != null ? currentSeason.seasonNumber : null;
                String title = EpisodeTitleHelper.buildIptvEpisodeTitle(
                        seriesName, seasonNum, episode.episodeNum, episode.title);
                intent.putExtra("name", title);
                if (seriesName != null) intent.putExtra("series", seriesName);
                intent.putExtra("ep_num", episode.episodeNum);
                intent.putExtra("key", "iptv:ep:" + episode.id);
                intent.putExtra("ep_id", episode.id);
                if (seasonNum != null) {
                    intent.putExtra("season", seasonNum);
                }
                passSeasonPlaylist(intent, episode);
                startActivity(intent);
            }

            @Override
            public void onEpisodeLinkClick(@NonNull IptvModels.Episode episode) {
                String seasonNum = currentSeason != null ? currentSeason.seasonNumber : null;
                String title = EpisodeTitleHelper.buildIptvEpisodeTitle(
                        seriesName, seasonNum, episode.episodeNum, episode.title);
                IptvDirectLinkHelper.showDirectLinkDialog(IptvSeriesActivity.this, apiClient, title, episode.streamUrl);
            }

            @Override
            public void onEpisodeDownloadClick(@NonNull IptvModels.Episode episode) {
                String seasonNum = currentSeason != null ? currentSeason.seasonNumber : null;
                String title = EpisodeTitleHelper.buildIptvEpisodeTitle(
                        seriesName, seasonNum, episode.episodeNum, episode.title);
                DownloadHelper.showQualityPickerAndDownload(
                        IptvSeriesActivity.this, apiClient, title, episode.streamUrl,
                        episode.iconUrl, seriesName, episode.episodeNum, null);
            }

            @Override
            public void onToggleEpisodeFavorite(@NonNull IptvModels.Episode episode) {
                if (episode.streamUrl == null || episode.streamUrl.trim().isEmpty()) return;
                SyncManager syncManager = new SyncManager(IptvSeriesActivity.this);
                boolean nowFav = store.isFavorite(episode.streamUrl);
                if (nowFav) {
                    String ck = store.getFavoriteCkey(episode.streamUrl);
                    store.removeFavorite(episode.streamUrl);
                    if (ck != null && !ck.isEmpty()) {
                        syncManager.pushFav(ck, null, true);
                    }
                    Toast.makeText(IptvSeriesActivity.this, R.string.iptv_fav_removed, Toast.LENGTH_SHORT).show();
                } else {
                    IptvStore.addFavoriteResolved(IptvSeriesActivity.this, episode.title, episode.streamUrl, "ep_" + episode.id, episode.iconUrl, () -> {
                        if (!isFinishing() && !isDestroyed()) refreshUi();
                    });
                    syncManager.pushFav("ep_" + episode.id, episode.title, false);
                }
                refreshUi();
            }
        };
    }

    private void toggleSeriesFavorite() {
        if (seriesId == null) return;
        String ckey = "series_" + seriesId;
        if (store.isFavoriteSeries(seriesId)) {
            store.removeFavoriteByCkey(ckey);
            new SyncManager(this).pushFav(ckey, null, true);
            Toast.makeText(this, R.string.iptv_fav_removed, Toast.LENGTH_SHORT).show();
        } else {
            store.addSeriesFavorite(seriesName, seriesId, server, username, password, seriesCover);
            new SyncManager(this).pushFav(ckey, seriesName, false);
            Toast.makeText(this, R.string.iptv_fav_added, Toast.LENGTH_SHORT).show();
        }
        refreshUi();
    }

    private void loadSeriesInfo() {
        String ckey = seriesCacheKey();
        if (seriesId != null && SERIES_CACHE.containsKey(ckey)) {
            List<IptvModels.Season> cached = SERIES_CACHE.get(ckey);
            if (cached != null && !cached.isEmpty()) {
                isLoading = false;
                errorText = null;
                applySeasonsPreservingSelection(cached);
                apiClient.getSeriesInfo(server, mirrors, username, password, seriesId, serverChangeListener, new IptvApiClient.Callback<List<IptvModels.Season>>() {
                    @Override
                    public void onSuccess(List<IptvModels.Season> seasons) {
                        if (isFinishing() || isDestroyed()) return;
                        if (seasons != null && !seasons.isEmpty()) {
                            SERIES_CACHE.put(ckey, seasons);
                            isLoading = false;
                            errorText = null;
                            applySeasonsPreservingSelection(seasons);
                        }
                    }

                    @Override
                    public void onError(String error) {
                    }
                });
                return;
            }
        }

        isLoading = true;
        errorText = null;
        refreshUi();

        apiClient.getSeriesInfo(server, mirrors, username, password, seriesId, serverChangeListener, new IptvApiClient.Callback<List<IptvModels.Season>>() {
            @Override
            public void onSuccess(List<IptvModels.Season> seasons) {
                if (isFinishing() || isDestroyed()) return;
                isLoading = false;
                if (seasons == null || seasons.isEmpty()) {
                    loadedSeasons = new ArrayList<>();
                    currentSeason = null;
                    errorText = null;
                    refreshUi();
                    return;
                }
                if (seriesId != null) {
                    SERIES_CACHE.put(seriesCacheKey(), seasons);
                }
                errorText = null;
                applySeasonsPreservingSelection(seasons);
            }

            @Override
            public void onError(String error) {
                if (isFinishing() || isDestroyed()) return;
                isLoading = false;
                errorText = error;
                refreshUi();
                Toast.makeText(IptvSeriesActivity.this, error, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void applySeasonsPreservingSelection(List<IptvModels.Season> seasons) {
        loadedSeasons = new ArrayList<>(seasons);
        int targetIdx = 0;
        if (currentSeason != null) {
            for (int i = 0; i < loadedSeasons.size(); i++) {
                if (sameSeason(loadedSeasons.get(i), currentSeason)) {
                    targetIdx = i;
                    break;
                }
            }
        }
        selectedSeasonIndex = targetIdx;
        currentSeason = loadedSeasons.isEmpty() ? null : loadedSeasons.get(targetIdx);
        refreshUi();
    }

    private static boolean sameSeason(IptvModels.Season a, IptvModels.Season b) {
        if (a == null || b == null) return false;
        String na = a.seasonNumber == null ? "" : a.seasonNumber.trim();
        String nb = b.seasonNumber == null ? "" : b.seasonNumber.trim();
        if (!na.isEmpty() || !nb.isEmpty()) return na.equals(nb);
        return a.name != null && a.name.equals(b.name);
    }

    private void passSeasonPlaylist(Intent intent, IptvModels.Episode current) {
        if (currentSeason == null || currentSeason.episodes == null || currentSeason.episodes.isEmpty()) return;
        ArrayList<String> urls = new ArrayList<>();
        ArrayList<String> names = new ArrayList<>();
        ArrayList<String> ids = new ArrayList<>();
        ArrayList<String> nums = new ArrayList<>();
        int index = -1;
        for (int i = 0; i < currentSeason.episodes.size(); i++) {
            IptvModels.Episode ep = currentSeason.episodes.get(i);
            if (ep == null) continue;
            urls.add(ep.streamUrl == null ? "" : ep.streamUrl);
            names.add(EpisodeTitleHelper.buildIptvEpisodeTitle(
                    seriesName, currentSeason.seasonNumber, ep.episodeNum, ep.title));
            ids.add(ep.id == null ? "" : ep.id);
            nums.add(ep.episodeNum == null ? "" : ep.episodeNum);
            if (current != null && ep == current) index = i;
        }
        intent.putStringArrayListExtra("ep_urls", urls);
        intent.putStringArrayListExtra("ep_names", names);
        intent.putStringArrayListExtra("ep_ids", ids);
        intent.putStringArrayListExtra("ep_nums", nums);
        if (index >= 0) intent.putExtra("ep_index", index);
    }

    private void exportCurrentSeasonLinks() {
        if (currentSeason == null || currentSeason.episodes == null || currentSeason.episodes.isEmpty()) {
            Toast.makeText(this, R.string.iptv_no_episodes_for_season, Toast.LENGTH_SHORT).show();
            return;
        }
        IptvDirectLinkHelper.showBatchSeasonLinksDialog(this, seriesName, currentSeason);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshUi();
    }
}
