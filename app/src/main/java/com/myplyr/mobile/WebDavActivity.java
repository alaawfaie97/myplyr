package com.myplyr.mobile;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.util.UnstableApi;

import com.myplyr.mobile.compose.WebDavActions;
import com.myplyr.mobile.compose.WebDavComposeController;
import com.myplyr.mobile.compose.WebDavComposeHost;
import com.myplyr.mobile.compose.WebDavCrumbUi;
import com.myplyr.mobile.compose.WebDavFolderEntryUi;
import com.myplyr.mobile.compose.WebDavUiState;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * WebDAV server manager and network folder browser hosted in Jetpack Compose Material 3.
 */
@OptIn(markerClass = UnstableApi.class)
public class WebDavActivity extends AppCompatActivity {

    private static final String PREFS_WEBDAV = "myplyr_webdav";
    private static final String KEY_SERVERS = "servers_json";

    public static class DavServer {
        public String id;
        public String name;
        public String url;
        public String username;
        public String password;

        public DavServer(String id, String name, String url, String username, String password) {
            this.id = id;
            this.name = name;
            this.url = url;
            this.username = username;
            this.password = password;
        }

        JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("id", id);
                obj.put("name", name);
                obj.put("url", url);
                obj.put("username", username != null ? username : "");
                obj.put("password", password != null ? password : "");
            } catch (Exception ignored) {
            }
            return obj;
        }

        static DavServer fromJson(JSONObject obj) {
            if (obj == null) return null;
            String url = obj.optString("url", "").trim();
            if (url.isEmpty()) return null;
            String id = obj.optString("id", "");
            if (id.isEmpty()) id = UUID.randomUUID().toString();
            String name = obj.optString("name", "").trim();
            if (name.isEmpty()) name = deriveServerName(url);
            return new DavServer(
                    id,
                    name,
                    url,
                    obj.optString("username", ""),
                    obj.optString("password", "")
            );
        }
    }

    private static final class FolderCrumb {
        final String name;
        final String url;

        FolderCrumb(String name, String url) {
            this.name = name;
            this.url = url;
        }
    }

    private SettingsStore settingsStore;
    private WebDavComposeController composeController;

    private final List<DavServer> servers = new ArrayList<>();
    private final List<FolderCrumb> crumbStack = new ArrayList<>();
    private final List<WebDavClient.DavEntry> rawFolderEntries = new ArrayList<>();
    private final List<WebDavClient.DavEntry> visibleFolderEntries = new ArrayList<>();

    private DavServer activeServer = null;
    private int activeRequestToken = 0;
    private boolean isLoading = false;
    private String errorText = null;
    private String testStatusMessage = null;
    private boolean testStatusSuccess = true;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        setTheme(settingsStore.getThemeResId());
        super.onCreate(savedInstanceState);

        loadServers();

        composeController = WebDavComposeHost.attach(
                this,
                buildUiState(),
                createActions()
        );

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                navigateBack();
            }
        });
    }

    private WebDavUiState buildUiState() {
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        boolean browsing = activeServer != null && !crumbStack.isEmpty();
        String title = browsing ? crumbStack.get(crumbStack.size() - 1).name : getString(R.string.webdav_title);
        String subtitle = browsing ? activeServer.name : getString(R.string.webdav_servers_subtitle);

        List<WebDavCrumbUi> crumbsUi = new ArrayList<>(crumbStack.size());
        for (int i = 0; i < crumbStack.size(); i++) {
            crumbsUi.add(new WebDavCrumbUi(i, crumbStack.get(i).name, i == crumbStack.size() - 1));
        }

        List<WebDavFolderEntryUi> entriesUi = new ArrayList<>(visibleFolderEntries.size());
        for (WebDavClient.DavEntry entry : visibleFolderEntries) {
            String meta;
            String sidecarBadge = null;
            if (entry.isDirectory) {
                meta = getString(R.string.webdav_folder_label);
            } else {
                String kindLabel = entry.isAudio()
                        ? getString(R.string.webdav_audio_label)
                        : getString(R.string.webdav_video_label);
                String sizeStr = entry.getFormattedSize();
                String ext = entry.getExtension().toUpperCase(Locale.ROOT);
                StringBuilder sb = new StringBuilder(kindLabel);
                if (!ext.isEmpty()) sb.append(" · ").append(ext);
                if (!sizeStr.isEmpty()) sb.append(" · ").append(sizeStr);
                meta = sb.toString();

                WebDavClient.DavEntry sidecar = WebDavClient.findMatchingSubtitle(entry, rawFolderEntries);
                if (sidecar != null) {
                    sidecarBadge = getString(R.string.webdav_subtitle_badge, sidecar.getExtension().toUpperCase(Locale.ROOT));
                }
            }
            entriesUi.add(new WebDavFolderEntryUi(
                    entry,
                    entry.name,
                    entry.isDirectory,
                    entry.isAudio(),
                    meta,
                    sidecarBadge
            ));
        }

        return new WebDavUiState(
                themeId,
                browsing,
                title,
                subtitle,
                crumbsUi,
                new ArrayList<>(servers),
                entriesUi,
                isLoading,
                errorText,
                testStatusMessage,
                testStatusSuccess
        );
    }

    private void refreshUi() {
        if (composeController != null && !isFinishing() && !isDestroyed()) {
            composeController.updateState(buildUiState());
        }
    }

    private WebDavActions createActions() {
        return new WebDavActions() {
            @Override
            public void onNavigateBack() {
                navigateBack();
            }

            @Override
            public void onRefreshFolder() {
                loadCurrentFolder();
            }

            @Override
            public void onClickCrumb(int index) {
                while (crumbStack.size() > index + 1) {
                    crumbStack.remove(crumbStack.size() - 1);
                }
                loadCurrentFolder();
            }

            @Override
            public void onOpenServer(@NonNull DavServer server) {
                openServer(server);
            }

            @Override
            public void onSaveServer(@Nullable DavServer existing, @NonNull String name, @NonNull String url,
                                     @NonNull String username, @NonNull String password) {
                if (!WebDavClient.isValidHttpUrl(url)) {
                    Toast.makeText(WebDavActivity.this, R.string.webdav_invalid_url, Toast.LENGTH_SHORT).show();
                    return;
                }
                String resolvedName = name.isEmpty() ? deriveServerName(url) : name;
                if (existing == null) {
                    servers.add(new DavServer(UUID.randomUUID().toString(), resolvedName, url, username, password));
                } else {
                    existing.name = resolvedName;
                    existing.url = url;
                    existing.username = username;
                    existing.password = password;
                }
                testStatusMessage = null;
                saveServers();
                refreshUi();
            }

            @Override
            public void onTestConnection(@NonNull String url, @NonNull String username, @NonNull String password) {
                if (!WebDavClient.isValidHttpUrl(url)) {
                    testStatusMessage = getString(R.string.webdav_invalid_url);
                    testStatusSuccess = false;
                    refreshUi();
                    return;
                }
                testStatusMessage = getString(R.string.webdav_testing);
                testStatusSuccess = true;
                refreshUi();

                WebDavClient.listDirectory(url, username, password, new WebDavClient.Callback<List<WebDavClient.DavEntry>>() {
                    @Override
                    public void onSuccess(List<WebDavClient.DavEntry> result) {
                        if (isFinishing() || isDestroyed()) return;
                        testStatusMessage = getString(R.string.webdav_test_ok, result != null ? result.size() : 0);
                        testStatusSuccess = true;
                        refreshUi();
                    }

                    @Override
                    public void onError(int httpCode, String message) {
                        if (isFinishing() || isDestroyed()) return;
                        testStatusMessage = getString(R.string.webdav_test_failed, formatDavError(httpCode, message));
                        testStatusSuccess = false;
                        refreshUi();
                    }
                });
            }

            @Override
            public void onClearTestStatus() {
                testStatusMessage = null;
                refreshUi();
            }

            @Override
            public void onDeleteServer(@NonNull DavServer server) {
                servers.remove(server);
                saveServers();
                showServerList();
            }

            @Override
            public void onOpenFolder(@NonNull WebDavClient.DavEntry entry) {
                openSubfolder(entry);
            }

            @Override
            public void onPlayMedia(@NonNull WebDavClient.DavEntry entry) {
                playMediaEntry(entry);
            }
        };
    }

    private void navigateBack() {
        if (activeServer != null) {
            if (crumbStack.size() > 1) {
                crumbStack.remove(crumbStack.size() - 1);
                loadCurrentFolder();
            } else {
                showServerList();
            }
        } else {
            finish();
        }
    }

    private void showServerList() {
        activeRequestToken++;
        activeServer = null;
        crumbStack.clear();
        rawFolderEntries.clear();
        visibleFolderEntries.clear();
        isLoading = false;
        errorText = null;
        refreshUi();
    }

    private void openServer(DavServer server) {
        if (server == null) return;
        activeServer = server;
        crumbStack.clear();
        crumbStack.add(new FolderCrumb(server.name, WebDavClient.normalizeDirectoryUrl(server.url)));
        loadCurrentFolder();
    }

    private void openSubfolder(WebDavClient.DavEntry folder) {
        if (folder == null || !folder.isDirectory || activeServer == null) return;
        crumbStack.add(new FolderCrumb(folder.name, WebDavClient.normalizeDirectoryUrl(folder.url)));
        loadCurrentFolder();
    }

    private void loadCurrentFolder() {
        if (activeServer == null || crumbStack.isEmpty()) return;
        final FolderCrumb current = crumbStack.get(crumbStack.size() - 1);
        final int requestToken = ++activeRequestToken;

        isLoading = true;
        errorText = null;
        refreshUi();

        WebDavClient.listDirectory(current.url, activeServer.username, activeServer.password,
                new WebDavClient.Callback<List<WebDavClient.DavEntry>>() {
                    @Override
                    public void onSuccess(List<WebDavClient.DavEntry> result) {
                        if (isFinishing() || isDestroyed() || requestToken != activeRequestToken) return;
                        isLoading = false;
                        errorText = null;
                        rawFolderEntries.clear();
                        if (result != null) rawFolderEntries.addAll(result);
                        visibleFolderEntries.clear();
                        visibleFolderEntries.addAll(WebDavClient.filterEntries(rawFolderEntries, false));
                        refreshUi();
                    }

                    @Override
                    public void onError(int httpCode, String message) {
                        if (isFinishing() || isDestroyed() || requestToken != activeRequestToken) return;
                        isLoading = false;
                        visibleFolderEntries.clear();
                        errorText = formatDavError(httpCode, message);
                        refreshUi();
                    }
                });
    }

    private void playMediaEntry(WebDavClient.DavEntry entry) {
        if (entry == null || activeServer == null) return;
        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putExtra("url", entry.url);
        intent.putExtra("name", entry.name);
        intent.putExtra("key", "webdav:" + entry.url);

        String authHeader = WebDavClient.buildAuthHeader(activeServer.username, activeServer.password);
        if (authHeader != null && !authHeader.isEmpty()) {
            intent.putExtra(WebDavClient.EXTRA_HTTP_AUTHORIZATION, authHeader);
        }

        WebDavClient.DavEntry sidecar = WebDavClient.findMatchingSubtitle(entry, rawFolderEntries);
        if (sidecar != null && sidecar.url != null && !sidecar.url.isEmpty()) {
            intent.putExtra(WebDavClient.EXTRA_SUBTITLE_URL, sidecar.url);
            intent.putExtra(WebDavClient.EXTRA_SUBTITLE_NAME, sidecar.name);
            intent.putExtra(WebDavClient.EXTRA_SUBTITLE_MIME, sidecar.getSubtitleMimeType());
        }

        startActivity(intent);
    }

    private void loadServers() {
        servers.clear();
        try {
            SharedPreferences sp = getSharedPreferences(PREFS_WEBDAV, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_SERVERS, "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                DavServer s = DavServer.fromJson(arr.optJSONObject(i));
                if (s != null) servers.add(s);
            }
        } catch (Exception ignored) {
        }
    }

    private void saveServers() {
        try {
            JSONArray arr = new JSONArray();
            for (DavServer s : servers) {
                arr.put(s.toJson());
            }
            getSharedPreferences(PREFS_WEBDAV, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_SERVERS, arr.toString())
                    .apply();
        } catch (Exception ignored) {
        }
    }

    private String formatDavError(int httpCode, String rawMessage) {
        if (httpCode == 401 || httpCode == 403) {
            return getString(R.string.webdav_auth_error);
        }
        if (httpCode == 404) {
            return getString(R.string.webdav_not_found);
        }
        if (httpCode >= 400) {
            return getString(R.string.webdav_http_error, httpCode);
        }
        if (rawMessage != null && !rawMessage.trim().isEmpty()) {
            return rawMessage;
        }
        return getString(R.string.webdav_network_error);
    }

    private static String deriveServerName(String url) {
        try {
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            if (host != null && !host.isEmpty()) return host;
        } catch (Exception ignored) {
        }
        return "WebDAV";
    }
}
