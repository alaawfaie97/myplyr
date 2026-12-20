package com.myplyr.mobile;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.util.UnstableApi;

import com.myplyr.mobile.compose.HistoryComposeController;
import com.myplyr.mobile.compose.HistoryComposeHost;
import com.myplyr.mobile.compose.HistoryFilterHelper;
import com.myplyr.mobile.compose.HistoryScreenActions;
import com.myplyr.mobile.compose.HistoryUiState;

import org.json.JSONObject;

import java.util.List;

@OptIn(markerClass = UnstableApi.class)
public class HistoryActivity extends AppCompatActivity {

    private HistoryStore store;
    private SettingsStore settingsStore;
    private HistoryComposeController composeController;

    private boolean groupedMode = true;
    private String searchQuery = "";
    private String typeFilter = HistoryFilterHelper.TYPE_ALL;
    private String statusFilter = HistoryFilterHelper.STATUS_ALL;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        setTheme(settingsStore.getThemeResId());
        super.onCreate(savedInstanceState);

        store = HistoryStore.getInstance(this);
        composeController = HistoryComposeHost.attach(
                this,
                buildUiState(),
                createActions()
        );
    }

    private HistoryUiState buildUiState() {
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        return HistoryComposeHost.buildState(this, themeId, groupedMode, searchQuery, typeFilter, statusFilter);
    }

    private void refresh() {
        if (composeController != null && !isFinishing() && !isDestroyed()) {
            composeController.updateState(buildUiState());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private HistoryScreenActions createActions() {
        return new HistoryScreenActions() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onGroupedModeChange(boolean grouped) {
                if (groupedMode != grouped) {
                    groupedMode = grouped;
                    refresh();
                }
            }

            @Override
            public void onSearchQueryChange(@NonNull String query) {
                searchQuery = query;
                refresh();
            }

            @Override
            public void onTypeFilterChange(@NonNull String filter) {
                String normalized = HistoryFilterHelper.normalizeTypeFilter(filter);
                if (!typeFilter.equals(normalized)) {
                    typeFilter = normalized;
                    refresh();
                }
            }

            @Override
            public void onStatusFilterChange(@NonNull String filter) {
                String normalized = HistoryFilterHelper.normalizeStatusFilter(filter);
                if (!statusFilter.equals(normalized)) {
                    statusFilter = normalized;
                    refresh();
                }
            }

            @Override
            public void onResumeGroup(@NonNull HistoryGroupingHelper.HistoryGroup group) {
                if (group.latestItem == null) return;
                playHistoryItem(group.latestItem, group.isCompleted);
            }

            @Override
            public void onPlayEpisode(@NonNull JSONObject episodeJson, boolean isCompleted) {
                playHistoryItem(episodeJson, isCompleted);
            }

            @Override
            public void onDeleteGroup(@NonNull HistoryGroupingHelper.HistoryGroup group) {
                List<Long> ids = group.allItemIds();
                if (!ids.isEmpty()) {
                    store.deleteMany(ids);
                } else if (group.latestItem != null) {
                    store.delete(group.latestItem.optLong("id"));
                }
                refresh();
            }

            @Override
            public void onClearCompleted() {
                int removed = store.deleteCompleted();
                if (removed > 0) {
                    if (HistoryFilterHelper.STATUS_COMPLETED.equals(statusFilter)) {
                        statusFilter = HistoryFilterHelper.STATUS_ALL;
                    }
                    Toast.makeText(
                            HistoryActivity.this,
                            getString(R.string.history_clear_completed_done, removed),
                            Toast.LENGTH_SHORT
                    ).show();
                }
                refresh();
            }

            @Override
            public void onClearAllHistory() {
                store.clearAll();
                typeFilter = HistoryFilterHelper.TYPE_ALL;
                statusFilter = HistoryFilterHelper.STATUS_ALL;
                refresh();
            }
        };
    }

    private void playHistoryItem(JSONObject item, boolean restartFromBeginning) {
        if (item == null) return;
        String url = item.optString("url");
        String rawTitle = item.optString("title");
        long pos = restartFromBeginning ? 0L : item.optLong("pos", -1L);
        String key = item.optString("key");

        EpisodeTitleHelper.EpisodeDisplay disp = HistoryGroupingHelper.resolveItem(item);
        String cleanTitle = !disp.canonicalTitle().isEmpty() ? disp.canonicalTitle() : rawTitle;

        String playUrl = MediaPlayResolver.resolveLocalPlayUrl(this, url, rawTitle);
        if ((playUrl == null || playUrl.isEmpty()) && !cleanTitle.equals(rawTitle)) {
            playUrl = MediaPlayResolver.resolveLocalPlayUrl(this, url, cleanTitle);
        }
        if (playUrl == null || playUrl.isEmpty()) {
            playUrl = url;
        }

        if (playUrl != null && !playUrl.isEmpty()) {
            Intent intent = new Intent(this, PlayerActivity.class);
            intent.putExtra("url", playUrl);
            intent.putExtra("name", cleanTitle);
            if (pos >= 0L) {
                intent.putExtra("pos", pos);
            }
            if (key != null && !key.isEmpty()) {
                intent.putExtra("key", key);
            }
            String series = item.optString("series", "");
            if (series.isEmpty() && !disp.seriesName.isEmpty()) series = disp.seriesName;
            if (!series.isEmpty()) intent.putExtra("series", series);

            String season = item.optString("season", "");
            if (season.isEmpty() && disp.seasonNum > 0) season = String.valueOf(disp.seasonNum);
            if (!season.isEmpty()) intent.putExtra("season", season);

            String epNum = item.optString("epNum", "");
            if (epNum.isEmpty() && disp.episodeNum > 0) epNum = String.valueOf(disp.episodeNum);
            if (!epNum.isEmpty()) intent.putExtra("ep_num", epNum);

            startActivity(intent);
        }
    }
}
