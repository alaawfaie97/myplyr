package com.myplyr.mobile;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.util.UnstableApi;

import com.myplyr.mobile.compose.IptvFavoritesActions;
import com.myplyr.mobile.compose.IptvFavoritesComposeController;
import com.myplyr.mobile.compose.IptvFavoritesComposeHost;
import com.myplyr.mobile.compose.IptvFavoritesUiState;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@OptIn(markerClass = UnstableApi.class)
public class IptvFavoritesActivity extends AppCompatActivity {

    private static final int FILTER_ALL = 0;
    private static final int FILTER_LIVE = 1;
    private static final int FILTER_MOVIES = 2;
    private static final int FILTER_SERIES = 3;

    private static final int SORT_NEWEST = 0;
    private static final int SORT_NAME = 1;
    private static final int SORT_TYPE = 2;

    private IptvStore store;
    private SettingsStore settingsStore;
    private SharedPreferences prefs;
    private IptvFavoritesComposeController composeController;

    private final List<JSONObject> allFavorites = new ArrayList<>();
    private final List<JSONObject> filteredFavorites = new ArrayList<>();

    private int currentFilter = FILTER_ALL;
    private String currentQuery = "";
    private int currentSort = SORT_NEWEST;
    private boolean isResolvingUrl = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        setTheme(settingsStore.getThemeResId());
        super.onCreate(savedInstanceState);

        store = new IptvStore(this);
        prefs = getSharedPreferences("myplyr_iptv", MODE_PRIVATE);
        currentSort = prefs.getInt("fav_sort", SORT_NEWEST);

        composeController = IptvFavoritesComposeHost.attach(
                this,
                buildUiState(),
                createActions()
        );
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        allFavorites.clear();
        allFavorites.addAll(store.getFavorites());
        applyFilterAndSort();
    }

    private IptvFavoritesUiState buildUiState() {
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        String subName = "";
        try {
            if (store != null) subName = store.currentSubName();
        } catch (Throwable ignored) {
        }
        return IptvFavoritesComposeHost.buildState(
                this,
                themeId,
                subName,
                currentQuery,
                currentFilter,
                currentSort,
                allFavorites.size(),
                new ArrayList<>(filteredFavorites),
                isResolvingUrl
        );
    }

    private void updateComposeUi() {
        if (composeController != null && !isFinishing() && !isDestroyed()) {
            composeController.updateState(buildUiState());
        }
    }

    private IptvFavoritesActions createActions() {
        return new IptvFavoritesActions() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onQueryChange(@NonNull String query) {
                currentQuery = query;
                applyFilterAndSort();
            }

            @Override
            public void onFilterChange(int filter) {
                currentFilter = filter;
                applyFilterAndSort();
            }

            @Override
            public void onCycleSort() {
                cycleSort();
            }

            @Override
            public void onFavoriteClick(@NonNull JSONObject item) {
                handleFavoriteClick(item);
            }

            @Override
            public void onCopyLink(@NonNull JSONObject item) {
                copyLink(item);
            }

            @Override
            public void onDeleteFavorite(@NonNull JSONObject item) {
                performDeleteWithUndo(item);
            }

            @Override
            public void onDeleteAllFiltered() {
                performDeleteAllFiltered();
            }

            @Override
            public void onUndoDeleted(@NonNull JSONObject item) {
                restoreDeletedFavorite(item);
            }
        };
    }

    private void cycleSort() {
        currentSort = (currentSort + 1) % 3;
        prefs.edit().putInt("fav_sort", currentSort).apply();

        String sortName;
        if (currentSort == SORT_NAME) {
            sortName = getString(R.string.fav_sort_name);
        } else if (currentSort == SORT_TYPE) {
            sortName = getString(R.string.fav_sort_type);
        } else {
            sortName = getString(R.string.fav_sort_newest);
        }
        Toast.makeText(this, getString(R.string.fav_sort_toast, sortName), Toast.LENGTH_SHORT).show();
        applyFilterAndSort();
    }

    private static int getTypeOrder(String type) {
        switch (type) {
            case "live": return 0;
            case "movie": return 1;
            case "series": return 2;
            case "episode": return 3;
            default: return 4;
        }
    }

    private void applyFilterAndSort() {
        filteredFavorites.clear();
        String q = currentQuery.toLowerCase();

        for (JSONObject item : allFavorites) {
            String type = IptvFavoriteAdapter.getItemType(item);

            if (currentFilter == FILTER_LIVE && !"live".equals(type)) continue;
            if (currentFilter == FILTER_MOVIES && !"movie".equals(type)) continue;
            if (currentFilter == FILTER_SERIES && !("series".equals(type) || "episode".equals(type))) continue;

            if (!q.isEmpty()) {
                String name = item.optString("name", "").toLowerCase();
                if (!name.contains(q)) continue;
            }
            filteredFavorites.add(item);
        }

        if (currentSort == SORT_NAME) {
            Collections.sort(filteredFavorites, (a, b) -> a.optString("name", "").compareToIgnoreCase(b.optString("name", "")));
        } else if (currentSort == SORT_TYPE) {
            Collections.sort(filteredFavorites, (a, b) -> {
                int orderA = getTypeOrder(IptvFavoriteAdapter.getItemType(a));
                int orderB = getTypeOrder(IptvFavoriteAdapter.getItemType(b));
                if (orderA != orderB) return Integer.compare(orderA, orderB);
                return a.optString("name", "").compareToIgnoreCase(b.optString("name", ""));
            });
        } else {
            Collections.sort(filteredFavorites, (a, b) -> Long.compare(b.optLong("ts"), a.optLong("ts")));
        }

        updateComposeUi();
    }

    private void handleFavoriteClick(JSONObject item) {
        if (item == null) return;
        String type = IptvFavoriteAdapter.getItemType(item);
        String name = item.optString("name");

        if ("series".equals(type) || "series".equalsIgnoreCase(item.optString("type"))) {
            String server = item.optString("server");
            String username = item.optString("username");
            String password = item.optString("password");
            String seriesId = item.optString("series_id");
            if (server.isEmpty() || seriesId.isEmpty()) {
                Toast.makeText(this, R.string.play_error, Toast.LENGTH_SHORT).show();
                return;
            }
            Intent intent = new Intent(this, IptvSeriesActivity.class);
            intent.putExtra("id", -1L);
            intent.putExtra("server", server);
            ArrayList<String> mirrors = new ArrayList<>();
            try {
                IptvStore st = new IptvStore(this);
                for (JSONObject s : st.getAll()) {
                    if (s == null) continue;
                    if (!server.trim().equalsIgnoreCase(s.optString("server", "").trim())) continue;
                    JSONArray ms = s.optJSONArray("mirrors");
                    if (ms != null) {
                        for (int i = 0; i < ms.length(); i++) {
                            String m = ms.optString(i, "").trim();
                            if (!m.isEmpty()) mirrors.add(m);
                        }
                    }
                    break;
                }
            } catch (Exception ignored) {
            }
            if (!mirrors.isEmpty()) {
                intent.putStringArrayListExtra("mirrors", mirrors);
            }
            intent.putExtra("username", username);
            intent.putExtra("password", password);
            intent.putExtra("series_id", seriesId);
            intent.putExtra("name", name);
            String cover = item.optString("cover");
            if (!cover.isEmpty()) {
                intent.putExtra("cover", cover);
            }
            startActivity(intent);
            return;
        }

        if ("live".equals(type)) {
            String playUrl = item.optString("direct_url");
            if (playUrl.isEmpty()) playUrl = item.optString("url");
            playUrl = LiveStreamHelper.sanitizeXtreamLiveUrl(playUrl);
            if (playUrl != null && !playUrl.isEmpty()) {
                openPlayer(playUrl, name, item);
            } else {
                Toast.makeText(this, R.string.play_error, Toast.LENGTH_SHORT).show();
            }
            return;
        }

        String directUrl = item.optString("direct_url");
        if (!directUrl.isEmpty()) {
            openPlayer(directUrl, name, item);
            return;
        }

        final String rawUrl = item.optString("url");
        if (rawUrl.isEmpty()) {
            Toast.makeText(this, R.string.play_error, Toast.LENGTH_SHORT).show();
            return;
        }

        isResolvingUrl = true;
        updateComposeUi();

        new Thread(() -> {
            String resolved = null;
            try {
                resolved = IptvApiClient.resolveDirectUrlSync(rawUrl);
            } catch (Exception ignored) {
            }
            final String finalResolved = resolved;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                isResolvingUrl = false;
                updateComposeUi();
                if (finalResolved != null && !finalResolved.isEmpty()) {
                    store.addFavorite(name, rawUrl, finalResolved, item.optString("ckey"), item.optString("cover"));
                    openPlayer(finalResolved, name, item);
                } else {
                    Toast.makeText(IptvFavoritesActivity.this, R.string.fav_resolve_failed, Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    private void openPlayer(String url, String name, JSONObject item) {
        if (url == null || url.isEmpty()) return;
        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putExtra("url", url);
        intent.putExtra("name", name);
        String ckey = item.optString("ckey");
        if (!ckey.isEmpty()) {
            if (ckey.startsWith("ep_")) {
                intent.putExtra("key", "iptv:ep:" + ckey.substring(3));
            } else if (ckey.startsWith("vod_")) {
                intent.putExtra("key", "iptv:vod:" + ckey.substring(4));
            } else {
                intent.putExtra("key", ckey);
            }
        }
        startActivity(intent);
    }

    private void copyLink(JSONObject item) {
        if (item == null) return;
        String url = item.optString("direct_url");
        if (url.isEmpty()) url = item.optString("url");
        if (!url.isEmpty()) {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("IPTV Link", url));
                Toast.makeText(this, R.string.iptv_link_copied, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void performDeleteAllFiltered() {
        if (filteredFavorites.isEmpty()) return;
        List<JSONObject> toDelete = new ArrayList<>(filteredFavorites);
        if (toDelete.isEmpty()) return;

        SyncManager.recordLocalFavDelete(this);
        SyncManager syncManager = new SyncManager(this);

        for (JSONObject it : toDelete) {
            removeSingleFavorite(it, syncManager);
        }

        refresh();
        JSONObject lastItem = toDelete.get(toDelete.size() - 1);
        if (composeController != null) {
            composeController.showUndoSnackbar(lastItem);
        }
    }

    private void performDeleteWithUndo(JSONObject item) {
        if (item == null) return;
        SyncManager.recordLocalFavDelete(this);
        removeSingleFavorite(item, new SyncManager(this));
        refresh();
        if (composeController != null) {
            composeController.showUndoSnackbar(item);
        }
    }

    private void removeSingleFavorite(JSONObject item, SyncManager syncManager) {
        String url = item.optString("url", "");
        String ck = item.optString("ckey", "");
        if (ck == null || ck.isEmpty()) {
            String found = store.getFavoriteCkey(url);
            ck = (found == null) ? "" : found;
        }
        if (ck == null) ck = "";

        int countBefore = store.getFavorites().size();
        store.removeFavorite(url);
        if (!ck.isEmpty()) {
            store.removeFavoriteByCkey(ck);
            syncManager.pushFav(ck, null, true);
        }
        int countAfter = store.getFavorites().size();
        if (countAfter >= countBefore) {
            String name = item.optString("name", "");
            String type = item.optString("type", "");
            long ts = item.optLong("ts", 0);
            boolean removed = store.removeFavoriteLoose(name, url, type, ts);
            if (!removed) {
                store.removeFavoriteLoose(name, url);
            }
        }
    }

    private void restoreDeletedFavorite(JSONObject item) {
        String url = item.optString("url", "");
        String ck = item.optString("ckey", "");
        if (ck == null || ck.isEmpty()) {
            String found = store.getFavoriteCkey(url);
            ck = (found == null) ? "" : found;
        }
        if ("series".equalsIgnoreCase(item.optString("type"))) {
            store.addSeriesFavorite(
                    item.optString("name"),
                    item.optString("series_id"),
                    item.optString("server"),
                    item.optString("username"),
                    item.optString("password"),
                    item.optString("cover")
            );
        } else {
            store.addFavorite(
                    item.optString("name"),
                    url,
                    item.optString("direct_url"),
                    item.optString("ckey"),
                    item.optString("cover")
            );
        }
        if (ck != null && !ck.isEmpty()) {
            new SyncManager(this).pushFav(ck, item.optString("name"), false);
        }
        refresh();
    }
}
