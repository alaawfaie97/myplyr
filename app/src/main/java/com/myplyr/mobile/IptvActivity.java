package com.myplyr.mobile;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.myplyr.mobile.compose.IptvComposeController;
import com.myplyr.mobile.compose.IptvComposeHost;
import com.myplyr.mobile.compose.IptvHubActions;
import com.myplyr.mobile.compose.IptvHubUiState;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class IptvActivity extends AppCompatActivity {

    private IptvStore store;
    private SettingsStore settingsStore;
    private IptvApiClient apiClient;
    private IptvComposeController composeController;

    private boolean autoOpenedOnce = false;
    private boolean telemetryRefreshedOnce = false;
    private String activeProgressMessage = null;
    private AtomicBoolean activeCancelFlag = null;
    private List<JSONObject> expiredCleanupCandidates = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        setTheme(settingsStore.getThemeResId());
        super.onCreate(savedInstanceState);

        store = new IptvStore(this);
        apiClient = new IptvApiClient();

        if (ArabicContent.enabled()) {
            IptvPreset.applyIfNeeded(this);
        }

        composeController = IptvComposeHost.attach(
                this,
                buildUiState(),
                createActions()
        );
    }

    private IptvHubUiState buildUiState() {
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        return IptvComposeHost.buildState(
                this,
                themeId,
                store,
                activeProgressMessage,
                expiredCleanupCandidates
        );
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
        refreshTelemetryIfStale();
        autoOpenSingleSubscription();
    }

    private IptvHubActions createActions() {
        return new IptvHubActions() {
            @Override
            public void onBack() {
                finish();
            }

            @Override
            public void onToggleTunnel() {
                toggleTunnel();
            }

            @Override
            public void onOpenEpg() {
                startActivity(new Intent(IptvActivity.this, EpgActivity.class));
            }

            @Override
            public void onCleanExpired() {
                cleanExpiredAccounts();
            }

            @Override
            public void onCancelProgress() {
                if (activeCancelFlag != null) {
                    activeCancelFlag.set(true);
                }
                activeProgressMessage = null;
                refresh();
            }

            @Override
            public void onConfirmDeleteExpired(@NonNull List<JSONObject> candidates) {
                int deletedCount = 0;
                for (JSONObject sub : candidates) {
                    long subId = sub.optLong("id", -1L);
                    if (subId > 0L) {
                        store.delete(subId);
                        IptvPreset.deleteSearchIndexForSubscription(IptvActivity.this, subId);
                        deletedCount++;
                    }
                }
                expiredCleanupCandidates = null;
                refresh();
                Toast.makeText(
                        IptvActivity.this,
                        getString(R.string.iptv_clean_expired_deleted, deletedCount),
                        Toast.LENGTH_SHORT
                ).show();
            }

            @Override
            public void onDismissExpiredDialog() {
                expiredCleanupCandidates = null;
                refresh();
            }

            @Override
            public void onOpenFavorites() {
                startActivity(new Intent(IptvActivity.this, IptvFavoritesActivity.class));
            }

            @Override
            public void onOpenHistory() {
                startActivity(new Intent(IptvActivity.this, HistoryActivity.class));
            }

            @Override
            public void onOpenDownloads() {
                startActivity(new Intent(IptvActivity.this, DownloadsActivity.class));
            }

            @Override
            public void onOpenSubscription(@NonNull JSONObject subscription) {
                openSubscription(subscription);
            }

            @Override
            public void onDeleteSubscription(@NonNull JSONObject subscription) {
                if (ArabicContent.enabled() && !IptvStore.isM3u(subscription)) return;
                long subId = subscription.optLong("id", -1L);
                store.delete(subId);
                IptvPreset.deleteSearchIndexForSubscription(IptvActivity.this, subId);
                refresh();
            }

            @Override
            public void onPrepCatalog(@NonNull JSONObject subscription) {
                if (ArabicContent.enabled()) return;
                IptvPrepDialog.show(IptvActivity.this, apiClient, subscription);
            }

            @Override
            public void onDiagnoseMirrors(@NonNull JSONObject subscription) {
                if (ArabicContent.enabled()) return;
                IptvMirrorCheckDialog.show(IptvActivity.this, apiClient, store, subscription, IptvActivity.this::refresh);
            }

            @Override
            public void onAddXtream(@NonNull String name, @NonNull String server, @NonNull String username, @NonNull String password, boolean isPreset) {
                if (ArabicContent.enabled()) return;
                List<String> mirrors = new ArrayList<>();
                if (isPreset || server.toLowerCase().contains("alico20") || server.toLowerCase().contains("tg7080")) {
                    mirrors.addAll(IptvStore.defaultMirrors());
                }
                verifyAndAddXtream(name, server, username, password, mirrors);
            }

            @Override
            public void onAddM3u(@NonNull String name, @NonNull String url, @NonNull String epgUrl) {
                if (ArabicContent.enabled()) return;
                long id = store.addM3u(name, url, epgUrl);
                refresh();
                openSubscription(store.get(id));
            }

            @Override
            public void onUpdateM3uEpg(@NonNull JSONObject subscription, @NonNull String epgUrl) {
                if (ArabicContent.enabled() && !IptvStore.isM3u(subscription)) return;
                String trimmed = epgUrl.trim();
                String normalized = "";
                if (!trimmed.isEmpty()) {
                    normalized = IptvM3uMeta.normalize(trimmed);
                    if (normalized.isEmpty()) {
                        Toast.makeText(IptvActivity.this, R.string.free_sources_epg_invalid, Toast.LENGTH_SHORT).show();
                        return;
                    }
                }
                long subId = subscription.optLong("id", -1L);
                if (subId > 0L) {
                    store.setEpgUrl(subId, normalized);
                    refresh();
                    Toast.makeText(IptvActivity.this, R.string.free_sources_epg_saved, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onOpenFreeSources() {
                startActivity(new Intent(IptvActivity.this, FreeSourcesActivity.class));
            }
        };
    }

    private void refreshTelemetryIfStale() {
        if (telemetryRefreshedOnce) return;
        telemetryRefreshedOnce = true;
        long now = System.currentTimeMillis();
        long staleCutoffMs = 6L * 60L * 60L * 1000L;
        List<JSONObject> subs = store.getAll();
        for (JSONObject sub : subs) {
            if (!IptvStore.TYPE_XTREAM.equalsIgnoreCase(sub.optString("type"))) continue;
            long lastAuth = sub.optLong("last_auth_ms", 0L);
            if (lastAuth > 0L && (now - lastAuth) < staleCutoffMs) continue;
            long subId = sub.optLong("id", -1L);
            String server = sub.optString("server", "").trim();
            String username = sub.optString("username", "").trim();
            String password = sub.optString("password", "");
            if (server.isEmpty() || username.isEmpty()) continue;
            apiClient.authenticateXtream(server, IptvStore.getMirrors(sub), username, password,
                    new IptvApiClient.Callback<IptvApiClient.AuthResult>() {
                        @Override
                        public void onSuccess(IptvApiClient.AuthResult result) {
                            if (result == null || isFinishing() || isDestroyed()) return;
                            store.updateSubscriptionMeta(subId, result.status,
                                    result.expDateEpochSec, result.activeCons, result.maxConnections);
                            refresh();
                        }

                        @Override
                        public void onError(String error) {
                            if (isFinishing() || isDestroyed()) return;
                            if (IptvApiClient.isAuthOrExpiredError(error)) {
                                long existingExp = sub.optLong("exp_date", 0L);
                                store.updateSubscriptionMeta(subId, "Expired", existingExp, 0, 0);
                                refresh();
                            }
                        }
                    });
        }
    }

    private void autoOpenSingleSubscription() {
        if (!ArabicContent.enabled() || autoOpenedOnce) return;
        List<JSONObject> subs = store.getAll();
        if (subs == null || subs.size() != 1) return;
        autoOpenedOnce = true;
        openSubscription(subs.get(0));
    }

    private void verifyAndAddXtream(String name, String server, String username, String password, List<String> mirrors) {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        activeCancelFlag = cancelled;
        activeProgressMessage = getString(R.string.iptv_authenticating);
        refresh();

        apiClient.authenticateXtream(server, mirrors, username, password, new IptvApiClient.Callback<IptvApiClient.AuthResult>() {
            @Override
            public void onSuccess(IptvApiClient.AuthResult result) {
                if (isFinishing() || isDestroyed() || cancelled.get()) return;
                activeProgressMessage = null;
                activeCancelFlag = null;
                String workingServer = (result != null && result.server != null) ? result.server : server;
                long id = store.addXtream(name, workingServer, username, password, mirrors);
                if (result != null) {
                    store.updateSubscriptionMeta(id, result.status, result.expDateEpochSec,
                            result.activeCons, result.maxConnections);
                }
                refresh();
                openSubscription(store.get(id));
            }

            @Override
            public void onError(String error) {
                if (isFinishing() || isDestroyed() || cancelled.get()) return;
                activeProgressMessage = null;
                activeCancelFlag = null;
                refresh();

                boolean isAuthError = IptvApiClient.isAuthOrExpiredError(error);
                if (isAuthError) {
                    new MaterialAlertDialogBuilder(IptvActivity.this)
                            .setTitle(R.string.iptv_add_title)
                            .setMessage(error + "\n\n" + getString(R.string.save_anyway_confirm))
                            .setPositiveButton(R.string.save, (d, w) -> {
                                long id = store.addXtream(name, server, username, password, mirrors);
                                refresh();
                                openSubscription(store.get(id));
                            })
                            .setNegativeButton(R.string.cancel, null)
                            .show();
                } else {
                    IptvMirrorCheckDialog.showBlockedDialog(
                            IptvActivity.this,
                            () -> verifyAndAddXtream(name, server, username, password, mirrors),
                            () -> {
                                long id = store.addXtream(name, server, username, password, mirrors);
                                refresh();
                                openSubscription(store.get(id));
                            }
                    );
                }
            }
        });
    }

    private void openSubscription(JSONObject sub) {
        if (sub == null) return;
        Intent intent = new Intent(this, IptvBrowseActivity.class);
        intent.putExtra("id", sub.optLong("id"));
        intent.putExtra("name", sub.optString("name"));
        intent.putExtra("type", sub.optString("type"));
        intent.putExtra("server", sub.optString("server"));
        intent.putExtra("username", sub.optString("username"));
        intent.putExtra("password", sub.optString("password"));
        intent.putExtra("url", sub.optString("url"));
        ArrayList<String> existingMirrors = new ArrayList<>(IptvStore.getMirrors(sub));
        ArrayList<String> mirrors = new ArrayList<>(
                IptvStore.resolveSubscriptionMirrors(sub.optString("server"), existingMirrors));
        if (!mirrors.isEmpty() && !mirrors.equals(existingMirrors)) {
            store.setMirrors(sub.optLong("id"), mirrors);
        }
        intent.putStringArrayListExtra("mirrors", mirrors);
        startActivity(intent);
    }

    private void toggleTunnel() {
        if (!IptvWarp.isInstalled(this)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.tunnel_not_installed_title)
                    .setMessage(R.string.tunnel_not_installed_msg)
                    .setPositiveButton(R.string.tunnel_open_store, (d, w) -> IptvWarp.toggle(this))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }
        if (IptvWarp.isVpnActive(this)) {
            Toast.makeText(this, R.string.tunnel_active, Toast.LENGTH_SHORT).show();
            return;
        }
        IptvWarp.toggle(this);
    }

    private void cleanExpiredAccounts() {
        if (ArabicContent.enabled()) return;

        List<JSONObject> allSubs = store.getAll();
        List<JSONObject> xtreamSubs = new ArrayList<>();
        if (allSubs != null) {
            for (JSONObject sub : allSubs) {
                if (sub == null) continue;
                String type = sub.optString("type", IptvStore.TYPE_XTREAM);
                if (!IptvStore.TYPE_XTREAM.equalsIgnoreCase(type)) continue;
                String server = sub.optString("server", "").trim();
                String username = sub.optString("username", "").trim();
                if (server.isEmpty() || username.isEmpty()) continue;
                xtreamSubs.add(sub);
            }
        }

        if (xtreamSubs.isEmpty()) {
            Toast.makeText(this, R.string.iptv_clean_expired_none_to_check, Toast.LENGTH_SHORT).show();
            return;
        }

        AtomicBoolean cancelled = new AtomicBoolean(false);
        activeCancelFlag = cancelled;
        List<JSONObject> expiredSubs = new ArrayList<>();
        int[] networkErrorCount = new int[]{0};
        checkNextSubscriptionForExpiry(0, xtreamSubs, expiredSubs, networkErrorCount, cancelled);
    }

    private void checkNextSubscriptionForExpiry(
            int index,
            List<JSONObject> xtreamSubs,
            List<JSONObject> expiredSubs,
            int[] networkErrorCount,
            AtomicBoolean cancelled
    ) {
        if (cancelled.get() || isFinishing() || isDestroyed()) {
            activeProgressMessage = null;
            activeCancelFlag = null;
            refresh();
            return;
        }
        if (index >= xtreamSubs.size()) {
            activeProgressMessage = null;
            activeCancelFlag = null;
            showExpiredCleanupResult(expiredSubs, networkErrorCount[0]);
            return;
        }

        JSONObject sub = xtreamSubs.get(index);
        String displayName = displaySubscriptionName(sub);
        activeProgressMessage = getString(
                R.string.iptv_clean_expired_progress,
                index + 1,
                xtreamSubs.size(),
                displayName);
        refresh();

        String server = sub.optString("server", "").trim();
        String username = sub.optString("username", "").trim();
        String password = sub.optString("password", "");
        List<String> mirrors = IptvStore.getMirrors(sub);

        apiClient.authenticateXtream(server, mirrors, username, password, new IptvApiClient.Callback<IptvApiClient.AuthResult>() {
            @Override
            public void onSuccess(IptvApiClient.AuthResult result) {
                if (result != null) {
                    store.updateSubscriptionMeta(sub.optLong("id", -1L), result.status,
                            result.expDateEpochSec, result.activeCons, result.maxConnections);
                }
                checkNextSubscriptionForExpiry(index + 1, xtreamSubs, expiredSubs, networkErrorCount, cancelled);
            }

            @Override
            public void onError(String error) {
                if (IptvApiClient.isAuthOrExpiredError(error)) {
                    store.updateSubscriptionMeta(sub.optLong("id", -1L), "Expired", 0L, 0, 0);
                    expiredSubs.add(sub);
                } else {
                    networkErrorCount[0]++;
                }
                checkNextSubscriptionForExpiry(index + 1, xtreamSubs, expiredSubs, networkErrorCount, cancelled);
            }
        });
    }

    private void showExpiredCleanupResult(List<JSONObject> expiredSubs, int skippedNetworkCount) {
        if (isFinishing() || isDestroyed()) return;
        if (expiredSubs.isEmpty()) {
            expiredCleanupCandidates = null;
            refresh();
            if (skippedNetworkCount > 0) {
                Toast.makeText(
                        this,
                        getString(R.string.iptv_clean_expired_none_found_with_skipped, skippedNetworkCount),
                        Toast.LENGTH_LONG
                ).show();
            } else {
                Toast.makeText(this, R.string.iptv_clean_expired_none_found, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        expiredCleanupCandidates = new ArrayList<>(expiredSubs);
        refresh();
    }

    private static String displaySubscriptionName(JSONObject sub) {
        if (sub == null) return "IPTV";
        String name = sub.optString("name", "").trim();
        if (!name.isEmpty()) return name;
        String server = sub.optString("server", "").trim();
        return server.isEmpty() ? "IPTV" : IptvStore.normalizeServerName(server);
    }
}
