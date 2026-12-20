package com.myplyr.mobile;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.util.UnstableApi;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.myplyr.mobile.compose.MySeriesActions;
import com.myplyr.mobile.compose.MySeriesComposeController;
import com.myplyr.mobile.compose.MySeriesComposeHost;
import com.myplyr.mobile.compose.MySeriesUiState;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * «مسلسلاتي» — عبر Jetpack Compose + Material 3 مع الحفاظ على منطق SeriesLibrary/SeriesEpisodesSheet.
 */
@OptIn(markerClass = UnstableApi.class)
public class MySeriesActivity extends AppCompatActivity implements SeriesEpisodesSheet.Host {

    private static final int FILTER_ALL = 0;

    private SeriesPrefs prefs;
    private SettingsStore settingsStore;
    private MySeriesComposeController composeController;

    private List<SeriesLibrary.Series> allSeries = new ArrayList<>();
    private SeriesLibrary.Stats currentStats;
    private int filterMode = FILTER_ALL;
    private int kindMode = 0;
    private String query = "";
    private boolean dataReady = false;
    private String waitingIptvMessage = null;
    private int reloadGen = 0;
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        setTheme(settingsStore.getThemeResId());
        super.onCreate(savedInstanceState);

        prefs = new SeriesPrefs(this);

        int imported = SeriesSeed.applyIfNeeded(this);
        if (imported > 0) {
            Toast.makeText(this,
                    getString(R.string.series_seed_imported, imported),
                    Toast.LENGTH_LONG).show();
        }

        composeController = MySeriesComposeHost.attach(
                this,
                buildUiState(),
                createActions()
        );
    }

    private MySeriesUiState buildUiState() {
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        int sortMode = prefs != null ? prefs.getSortMode() : SeriesPrefs.SORT_LAST_WATCHED;
        return MySeriesComposeHost.buildState(
                this,
                themeId,
                dataReady,
                allSeries,
                currentStats,
                filterMode,
                kindMode,
                sortMode,
                query,
                waitingIptvMessage
        );
    }

    private void refreshUi() {
        if (composeController != null && !isFinishing() && !isDestroyed()) {
            composeController.updateState(buildUiState());
        }
    }

    private MySeriesActions createActions() {
        return new MySeriesActions() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onSearchQueryChange(@NonNull String q) {
                query = q;
                refreshUi();
            }

            @Override
            public void onFilterChange(int mode) {
                filterMode = mode;
                refreshUi();
            }

            @Override
            public void onKindChange(int mode) {
                kindMode = mode;
                refreshUi();
            }

            @Override
            public void onSortChange(int sortMode) {
                prefs.setSortMode(sortMode);
                refreshUi();
            }

            @Override
            public void onContinue(@NonNull SeriesLibrary.Series series) {
                SeriesLibrary.Episode target = series.nextEpisode;
                if (target == null) {
                    target = series.lastEpisode != null ? series.lastEpisode
                            : (series.episodes.isEmpty() ? null : series.episodes.get(series.episodes.size() - 1));
                }
                if (target == null) return;
                long pos = series.nextEpisode == null ? 0 : Math.max(0, target.pos);
                play(series, target, pos);
            }

            @Override
            public void onOpenEpisodes(@NonNull SeriesLibrary.Series series) {
                openSeriesEpisodes(series);
            }

            @Override
            public void onToggleCompleted(@NonNull SeriesLibrary.Series series) {
                boolean completed = series.status == SeriesLibrary.STATUS_COMPLETED;
                prefs.setCompleted(series.key, !completed);
                reload();
            }

            @Override
            public void onToggleWatchlist(@NonNull SeriesLibrary.Series series) {
                prefs.setInWatchlist(series.key, !series.inWatchlist);
                reload();
            }

            @Override
            public void onRemoveManual(@NonNull SeriesLibrary.Series series) {
                prefs.removeManualSeries(series.title);
                reload();
            }

            @Override
            public void onAddManualSeries(@NonNull String title, boolean isAnime, boolean completed) {
                SeriesPrefs.ManualSeries m = new SeriesPrefs.ManualSeries();
                m.title = title;
                m.kind = isAnime ? "anime" : "series";
                m.completed = completed;
                m.inProgress = !completed;
                if (prefs.addManualSeries(m)) {
                    Toast.makeText(MySeriesActivity.this, R.string.series_added, Toast.LENGTH_SHORT).show();
                    reload();
                }
            }
        };
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    protected void onDestroy() {
        reloadGen++;
        try {
            bg.shutdownNow();
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    private void reload() {
        final int gen = ++reloadGen;
        try {
            bg.execute(() -> {
                final List<SeriesLibrary.Series> built;
                final SeriesLibrary.Stats stats;
                try {
                    built = SeriesLibrary.build(this);
                    stats = SeriesLibrary.stats(built);
                } catch (Throwable t) {
                    return;
                }
                runOnUiThread(() -> {
                    if (gen != reloadGen || isFinishing() || isDestroyed()) return;
                    allSeries = built;
                    currentStats = stats;
                    dataReady = true;
                    refreshUi();
                });
            });
        } catch (RejectedExecutionException ignored) {
        }
    }

    private void openSeriesEpisodes(SeriesLibrary.Series series) {
        int localCount = 0;
        for (SeriesLibrary.Episode e : series.episodes) {
            if (e.url != null && !e.url.isEmpty()) localCount++;
        }
        final boolean hasLocal = localCount > 0;
        if (localCount > 1) {
            SeriesEpisodesSheet sheet = SeriesEpisodesSheet.newInstance(series.key);
            sheet.show(getSupportFragmentManager(), "series_episodes");
            return;
        }
        waitingIptvMessage = getString(R.string.series_search_iptv);
        refreshUi();

        IptvSeriesIndexer.findSeries(this, series.title, result -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            waitingIptvMessage = null;
            refreshUi();
            if (result != null && result.item != null) {
                Intent intent = new Intent(this, IptvSeriesActivity.class);
                intent.putExtra("id", result.subId);
                intent.putExtra("server", result.server);
                if (result.mirrors != null) {
                    intent.putStringArrayListExtra("mirrors", new ArrayList<>(result.mirrors));
                }
                intent.putExtra("username", result.username);
                intent.putExtra("password", result.password);
                intent.putExtra("series_id", result.item.id);
                intent.putExtra("name", result.item.name);
                if (result.item.iconUrl != null) intent.putExtra("cover", result.item.iconUrl);
                startActivity(intent);
            } else if (hasLocal) {
                SeriesEpisodesSheet sheet = SeriesEpisodesSheet.newInstance(series.key);
                sheet.show(getSupportFragmentManager(), "series_episodes");
            } else {
                String msg = result != null && result.error != null && "no_sub".equals(result.error)
                        ? getString(R.string.series_no_iptv_sub)
                        : getString(R.string.series_not_in_iptv);
                new MaterialAlertDialogBuilder(this)
                        .setTitle(series.title)
                        .setMessage(msg)
                        .setPositiveButton(R.string.ok, null)
                        .show();
            }
        }));
    }

    @Override
    public void onPlayEpisode(SeriesLibrary.Series series, SeriesLibrary.Episode episode) {
        play(series, episode, Math.max(0, episode.pos));
    }

    @Override
    public void onToggleEpisodeWatched(SeriesLibrary.Series series, SeriesLibrary.Episode episode) {
        boolean nowWatched = !episode.watched;
        prefs.setEpisodeWatched(series.key, episode.season, episode.episode, nowWatched);
        prefs.setEpisodeUnwatched(series.key, episode.season, episode.episode, !nowWatched);
        episode.watched = nowWatched;
        episode.manualWatched = nowWatched;
        SeriesEpisodesSheet sheet = (SeriesEpisodesSheet) getSupportFragmentManager()
                .findFragmentByTag("series_episodes");
        if (sheet != null && sheet.getDialog() != null) {
            sheet.dismiss();
            SeriesEpisodesSheet fresh = SeriesEpisodesSheet.newInstance(series.key);
            fresh.show(getSupportFragmentManager(), "series_episodes");
        }
        reload();
    }

    private void play(SeriesLibrary.Series series, SeriesLibrary.Episode episode, long pos) {
        if (episode == null || episode.url == null || episode.url.isEmpty()) return;

        String playUrl = MediaPlayResolver.resolveLocalPlayUrl(this, episode.url, episode.name);
        if (playUrl == null || playUrl.isEmpty()) playUrl = episode.url;

        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putExtra("url", playUrl);
        intent.putExtra("name", episode.name);
        if (pos > 0) intent.putExtra("pos", pos);
        intent.putExtra("series", series.title);
        if (episode.episode > 0) {
            intent.putExtra("ep_num", String.valueOf(episode.episode));
            intent.putExtra("key", series.title + "|" + episode.episode);
        }
        startActivity(intent);
    }

    static String normalizeArabic(String text) {
        return MySeriesComposeHost.normalizeArabic(text);
    }
}
