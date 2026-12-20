package com.myplyr.mobile;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full Stremio Addons Manager bottom sheet dialog:
 * - Install addon by URL (https://.../manifest.json or stremio://...) with clipboard paste & manifest preview
 * - 1-tap Sync from Stremio Account (email + password -> imports full user addon collection)
 * - Installed addons management (enable/disable, reorder priority up/down, delete)
 * - Recommended / curated built-in presets
 */
public final class StremioAddonsDialog {

    private final Activity activity;
    private final StremioStore store;
    @Nullable private final Runnable onAddonsChanged;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "myplyr-stremio-addons");
        t.setDaemon(true);
        return t;
    });

    private BottomSheetDialog dialog;
    @Nullable private AlertDialog activeSubDialog;
    private EditText etAddonUrl;
    private ProgressBar pbInstallUrl;
    private TextView btnInstallUrl;
    private TextView tvAccountStatus;
    private TextView tvInstalledHeader;
    private TextView tvInstalledEmpty;
    private View btnCheckHealth;
    private ProgressBar pbHealthCheck;
    private TextView tvCheckHealthLabel;
    private TextView btnDisableDead;
    private StremioAdapters.InstalledAddonAdapter installedAdapter;
    private StremioAdapters.PresetAddonAdapter presetAdapter;
    private final List<String> deadEnabledAddonUrls = new ArrayList<>();
    private boolean healthChecking = false;
    private boolean dismissed = false;

    private StremioAddonsDialog(@NonNull Activity activity, @Nullable Runnable onAddonsChanged) {
        this.activity = activity;
        this.store = StremioStore.get(activity);
        this.onAddonsChanged = onAddonsChanged;
    }

    public static void show(@NonNull Activity activity, @Nullable Runnable onAddonsChanged) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        new StremioAddonsDialog(activity, onAddonsChanged).open();
    }

    /**
     * Standalone manifest fetch & confirmation dialog used by {@link StremioActivity}
     * when launched via a {@code stremio://.../manifest.json} or {@code https://.../manifest.json} deep link.
     */
    public static void fetchAndConfirmInstall(@NonNull Activity activity,
                                              @NonNull String rawUrl,
                                              @Nullable Runnable onInstalled) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        final String normalized = StremioClient.normalizeManifestUrl(rawUrl);
        if (normalized.isEmpty()) {
            Toast.makeText(activity, R.string.stremio_addon_url_empty, Toast.LENGTH_SHORT).show();
            return;
        }

        final AlertDialog loadingDialog = createProgressDialog(
                activity, activity.getString(R.string.stremio_deeplink_fetching));
        final ExecutorService single = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "myplyr-stremio-deeplink");
            t.setDaemon(true);
            return t;
        });
        final Handler handler = new Handler(Looper.getMainLooper());
        attachAutoDismiss(activity, loadingDialog, () -> {
            handler.removeCallbacksAndMessages(null);
            single.shutdownNow();
        });
        loadingDialog.show();

        single.execute(() -> {
            try {
                StremioModels.AddonManifest manifest = StremioClient.fetchManifest(normalized);
                handler.post(() -> {
                    safeDismiss(loadingDialog);
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    showManifestConfirmDialog(activity, manifest, () -> {
                        StremioStore.get(activity).addOrUpdateAddon(manifest);
                        Toast.makeText(activity,
                                activity.getString(R.string.stremio_deeplink_installed, manifest.name),
                                Toast.LENGTH_SHORT).show();
                        if (onInstalled != null) onInstalled.run();
                    });
                });
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                handler.post(() -> {
                    safeDismiss(loadingDialog);
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    Toast.makeText(activity,
                            activity.getString(R.string.stremio_deeplink_failed, msg),
                            Toast.LENGTH_LONG).show();
                });
            } finally {
                single.shutdown();
            }
        });
    }

    private void open() {
        dialog = new BottomSheetDialog(activity);
        View content = LayoutInflater.from(activity).inflate(R.layout.dialog_stremio_addons, null);
        dialog.setContentView(content);

        dialog.setOnShowListener(d -> {
            FrameLayout sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) {
                sheet.setBackgroundResource(android.R.color.transparent);
                ViewGroup.LayoutParams lp = sheet.getLayoutParams();
                int screenH = activity.getResources().getDisplayMetrics().heightPixels;
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                lp.height = (int) (screenH * 0.90f);
                sheet.setLayoutParams(lp);
                BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(sheet);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);
                behavior.setMaxWidth(Math.round(600f * activity.getResources().getDisplayMetrics().density));
            }
        });

        View scrollView = content.findViewById(R.id.scroll_stremio_addons);
        if (scrollView != null) {
            final int baseBottom = scrollView.getPaddingBottom();
            ViewCompat.setOnApplyWindowInsetsListener(scrollView, (v, insets) -> {
                int bottomInset = insets.getInsets(
                        WindowInsetsCompat.Type.navigationBars() | WindowInsetsCompat.Type.ime()).bottom;
                v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(),
                        baseBottom + bottomInset);
                return insets;
            });
        }
        final int primaryColor = UiPolish.resolveThemeColor(
                activity, com.google.android.material.R.attr.colorPrimary, 0xFFE65100);

        Runnable cleanup = () -> {
            dismissed = true;
            safeDismiss(activeSubDialog);
            activeSubDialog = null;
            mainHandler.removeCallbacksAndMessages(null);
            executor.shutdownNow();
        };
        attachAutoDismiss(activity, dialog, cleanup);

        ImageButton btnClose = content.findViewById(R.id.btn_close_addons);
        btnClose.setOnClickListener(v -> {
            performLightHaptic(v);
            safeDismiss(dialog);
        });
        UiPolish.attachSpringTouch(btnClose);
        UiPolish.attachFocusRing(btnClose, primaryColor, 20f);

        View cardAccountSync = content.findViewById(R.id.card_account_sync);
        View btnSyncAccount = content.findViewById(R.id.btn_sync_account);
        tvAccountStatus = content.findViewById(R.id.tv_account_status);
        UiPolish.enableTabularNums(tvAccountStatus);
        View.OnClickListener openSync = v -> {
            performLightHaptic(v);
            showAccountSyncDialog();
        };
        cardAccountSync.setOnClickListener(openSync);
        btnSyncAccount.setOnClickListener(openSync);
        UiPolish.attachSpringTouch(cardAccountSync);
        UiPolish.attachSpringTouch(btnSyncAccount);
        UiPolish.attachFocusRing(cardAccountSync, primaryColor, 16f);
        UiPolish.attachFocusRing(btnSyncAccount, primaryColor, 20f);

        etAddonUrl = content.findViewById(R.id.et_addon_url);
        pbInstallUrl = content.findViewById(R.id.pb_install_url);
        TextView btnPasteUrl = content.findViewById(R.id.btn_paste_url);
        btnInstallUrl = content.findViewById(R.id.btn_install_url);

        UiPolish.attachSpringTouch(btnPasteUrl);
        UiPolish.attachSpringTouch(btnInstallUrl);
        UiPolish.attachFocusRing(etAddonUrl, primaryColor, 22f);
        UiPolish.attachFocusRing(btnPasteUrl, primaryColor, 20f);
        UiPolish.attachFocusRing(btnInstallUrl, primaryColor, 20f);

        btnPasteUrl.setOnClickListener(v -> {
            performLightHaptic(v);
            pasteClipboardToUrl();
        });
        btnInstallUrl.setOnClickListener(v -> {
            performLightHaptic(v);
            installFromInputUrl();
        });
        etAddonUrl.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                installFromInputUrl();
                return true;
            }
            return false;
        });

        tvInstalledHeader = content.findViewById(R.id.tv_installed_header);
        tvInstalledEmpty = content.findViewById(R.id.tv_installed_empty);
        btnCheckHealth = content.findViewById(R.id.btn_check_addons_health);
        pbHealthCheck = content.findViewById(R.id.pb_health_check);
        tvCheckHealthLabel = content.findViewById(R.id.tv_check_health_label);
        btnDisableDead = content.findViewById(R.id.btn_disable_dead_addons);
        UiPolish.enableTabularNums(tvInstalledHeader);
        UiPolish.attachSpringTouch(btnCheckHealth);
        UiPolish.attachSpringTouch(btnDisableDead);
        UiPolish.attachFocusRing(btnCheckHealth, primaryColor, 18f);
        UiPolish.attachFocusRing(btnDisableDead, primaryColor, 16f);
        btnCheckHealth.setOnClickListener(v -> {
            performLightHaptic(v);
            runAddonsHealthCheck();
        });
        btnDisableDead.setOnClickListener(v -> {
            performLightHaptic(v);
            disableDeadAddons();
        });

        RecyclerView recyclerInstalled = content.findViewById(R.id.recycler_installed_addons);
        recyclerInstalled.setLayoutManager(new LinearLayoutManager(activity));
        installedAdapter = new StremioAdapters.InstalledAddonAdapter(new StremioAdapters.InstalledAddonAdapter.Listener() {
            @Override
            public void onToggleEnabled(@NonNull StremioModels.AddonManifest addon, boolean enabled) {
                store.setAddonEnabled(addon.transportUrl, enabled);
                refreshLists();
                notifyChanged();
            }

            @Override
            public void onMoveUp(int position) {
                if (store.moveAddon(position, position - 1)) {
                    refreshLists();
                    notifyChanged();
                }
            }

            @Override
            public void onMoveDown(int position) {
                if (store.moveAddon(position, position + 1)) {
                    refreshLists();
                    notifyChanged();
                }
            }

            @Override
            public void onDelete(@NonNull StremioModels.AddonManifest addon) {
                confirmDeleteAddon(addon);
            }
        });
        recyclerInstalled.setAdapter(installedAdapter);

        RecyclerView recyclerRecommended = content.findViewById(R.id.recycler_recommended_addons);
        recyclerRecommended.setLayoutManager(new LinearLayoutManager(activity));
        presetAdapter = new StremioAdapters.PresetAddonAdapter(preset -> fetchAndInstallUrl(preset.manifestUrl, false));
        recyclerRecommended.setAdapter(presetAdapter);

        refreshAccountStatus();
        refreshLists();
        dialog.show();
    }

    private void refreshAccountStatus() {
        if (tvAccountStatus == null) return;
        String email = store.getAccountEmail();
        if (!email.isEmpty()) {
            tvAccountStatus.setText(activity.getString(R.string.stremio_account_synced_label, email));
            tvAccountStatus.setVisibility(View.VISIBLE);
        } else {
            tvAccountStatus.setVisibility(View.GONE);
        }
    }

    private void refreshLists() {
        List<StremioModels.AddonManifest> installed = store.getAddons();
        if (tvInstalledHeader != null) {
            tvInstalledHeader.setText(activity.getString(R.string.stremio_installed_addons_header, installed.size()));
        }
        if (tvInstalledEmpty != null) {
            tvInstalledEmpty.setVisibility(installed.isEmpty() ? View.VISIBLE : View.GONE);
        }
        if (installedAdapter != null) {
            installedAdapter.setAddons(installed);
        }
        if (presetAdapter != null) {
            presetAdapter.update(StremioStore.getCuratedPresets(), installed);
        }
        syncDeadButtonWithInstalled(installed);
    }

    private void runAddonsHealthCheck() {
        if (healthChecking || isUiGone()) return;
        List<StremioModels.AddonManifest> installed = store.getAddons();
        if (installed.isEmpty()) {
            Toast.makeText(activity, R.string.stremio_installed_addons_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        healthChecking = true;
        if (pbHealthCheck != null) pbHealthCheck.setVisibility(View.VISIBLE);
        if (tvCheckHealthLabel != null) tvCheckHealthLabel.setText(R.string.stremio_health_checking);
        if (btnCheckHealth != null) {
            btnCheckHealth.setEnabled(false);
            btnCheckHealth.setAlpha(0.65f);
        }
        if (btnDisableDead != null) btnDisableDead.setVisibility(View.GONE);

        executor.execute(() -> {
            List<StremioModels.AddonHealthResult> results = StremioClient.checkAddonsHealth(installed);
            mainHandler.post(() -> {
                if (isUiGone()) return;
                healthChecking = false;
                if (pbHealthCheck != null) pbHealthCheck.setVisibility(View.GONE);
                if (tvCheckHealthLabel != null) tvCheckHealthLabel.setText(R.string.stremio_health_check_btn);
                if (btnCheckHealth != null) {
                    btnCheckHealth.setEnabled(true);
                    btnCheckHealth.setAlpha(1.0f);
                }

                if (installedAdapter != null) {
                    installedAdapter.setHealthResults(results);
                }

                int okCount = 0;
                int unhealthyCount = 0;
                deadEnabledAddonUrls.clear();
                List<StremioModels.AddonManifest> latest = store.getAddons();
                for (StremioModels.AddonHealthResult r : results) {
                    if (r == null) continue;
                    if (r.isUnhealthy()) {
                        unhealthyCount++;
                        if (isAddonCurrentlyEnabled(latest, r.transportUrl)) {
                            deadEnabledAddonUrls.add(r.transportUrl);
                        }
                    } else {
                        okCount++;
                    }
                }
                updateDisableDeadButton();
                Toast.makeText(activity,
                        activity.getString(R.string.stremio_health_done_toast,
                                results.size(), okCount, unhealthyCount),
                        Toast.LENGTH_LONG).show();
            });
        });
    }

    private void disableDeadAddons() {
        if (deadEnabledAddonUrls.isEmpty() || isUiGone()) return;
        int disabled = store.disableAddonsByUrls(deadEnabledAddonUrls);
        deadEnabledAddonUrls.clear();
        updateDisableDeadButton();
        refreshLists();
        notifyChanged();
        Toast.makeText(activity,
                activity.getString(R.string.stremio_health_disabled_toast, disabled),
                Toast.LENGTH_SHORT).show();
    }

    private void syncDeadButtonWithInstalled(@NonNull List<StremioModels.AddonManifest> installed) {
        if (deadEnabledAddonUrls.isEmpty()) {
            updateDisableDeadButton();
            return;
        }
        List<String> stillEnabled = new ArrayList<>();
        for (String url : deadEnabledAddonUrls) {
            if (isAddonCurrentlyEnabled(installed, url)) {
                stillEnabled.add(url);
            }
        }
        deadEnabledAddonUrls.clear();
        deadEnabledAddonUrls.addAll(stillEnabled);
        updateDisableDeadButton();
    }

    private void updateDisableDeadButton() {
        if (btnDisableDead == null) return;
        if (deadEnabledAddonUrls.isEmpty()) {
            btnDisableDead.setVisibility(View.GONE);
        } else {
            btnDisableDead.setText(activity.getString(
                    R.string.stremio_health_disable_dead_btn, deadEnabledAddonUrls.size()));
            btnDisableDead.setVisibility(View.VISIBLE);
        }
    }

    private static boolean isAddonCurrentlyEnabled(@NonNull List<StremioModels.AddonManifest> addons,
                                                   @NonNull String transportUrl) {
        String key = StremioClient.normalizeManifestUrl(transportUrl).toLowerCase(java.util.Locale.ROOT);
        if (key.isEmpty()) return false;
        for (StremioModels.AddonManifest a : addons) {
            if (a != null && a.enabled
                    && key.equals(StremioClient.normalizeManifestUrl(a.transportUrl)
                    .toLowerCase(java.util.Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private void notifyChanged() {
        if (onAddonsChanged != null) {
            onAddonsChanged.run();
        }
    }

    private void pasteClipboardToUrl() {
        try {
            ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData clip = cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    CharSequence text = clip.getItemAt(0).coerceToText(activity);
                    if (text != null && text.toString().trim().length() > 0) {
                        etAddonUrl.setText(text.toString().trim());
                        etAddonUrl.setSelection(etAddonUrl.getText().length());
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        Toast.makeText(activity, R.string.stremio_addon_clipboard_empty, Toast.LENGTH_SHORT).show();
    }

    private void installFromInputUrl() {
        String raw = etAddonUrl.getText() != null ? etAddonUrl.getText().toString().trim() : "";
        if (raw.isEmpty()) {
            Toast.makeText(activity, R.string.stremio_addon_url_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        fetchAndInstallUrl(raw, true);
    }

    private void fetchAndInstallUrl(@NonNull String rawUrl, boolean showPreviewConfirm) {
        final String normalized = StremioClient.normalizeManifestUrl(rawUrl);
        if (normalized.isEmpty()) {
            Toast.makeText(activity, R.string.stremio_addon_url_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        setUrlInstallBusy(true);
        executor.execute(() -> {
            try {
                StremioModels.AddonManifest manifest = StremioClient.fetchManifest(normalized);
                mainHandler.post(() -> {
                    if (isUiGone()) return;
                    setUrlInstallBusy(false);
                    if (showPreviewConfirm) {
                        showManifestConfirmDialog(activity, manifest, () -> {
                            store.addOrUpdateAddon(manifest);
                            etAddonUrl.setText("");
                            refreshLists();
                            notifyChanged();
                            Toast.makeText(activity,
                                    activity.getString(R.string.stremio_deeplink_installed, manifest.name),
                                    Toast.LENGTH_SHORT).show();
                        });
                    } else {
                        store.addOrUpdateAddon(manifest);
                        refreshLists();
                        notifyChanged();
                        Toast.makeText(activity,
                                activity.getString(R.string.stremio_deeplink_installed, manifest.name),
                                Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                mainHandler.post(() -> {
                    if (isUiGone()) return;
                    setUrlInstallBusy(false);
                    Toast.makeText(activity,
                            activity.getString(R.string.stremio_deeplink_failed, msg),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void setUrlInstallBusy(boolean busy) {
        if (pbInstallUrl != null) {
            pbInstallUrl.setVisibility(busy ? View.VISIBLE : View.GONE);
        }
        if (btnInstallUrl != null) {
            btnInstallUrl.setEnabled(!busy);
            btnInstallUrl.setAlpha(busy ? 0.5f : 1.0f);
        }
    }

    private void confirmDeleteAddon(@NonNull StremioModels.AddonManifest addon) {
        if (isUiGone()) return;
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.stremio_addon_delete_title)
                .setMessage(activity.getString(R.string.stremio_addon_delete_msg, addon.name))
                .setPositiveButton(R.string.delete, (d, which) -> {
                    store.removeAddon(addon.transportUrl);
                    refreshLists();
                    notifyChanged();
                    Toast.makeText(activity, R.string.stremio_addon_deleted_toast, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showAccountSyncDialog() {
        if (isUiGone()) return;
        float d = activity.getResources().getDisplayMetrics().density;
        int pad = Math.round(18f * d);
        int fieldH = Math.round(46f * d);
        int fieldPad = Math.round(14f * d);

        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(pad, Math.round(10f * d), pad, Math.round(4f * d));

        EditText etEmail = new EditText(activity);
        etEmail.setHint(R.string.stremio_account_email_hint);
        etEmail.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        etEmail.setSingleLine(true);
        etEmail.setTextDirection(View.TEXT_DIRECTION_LTR);
        etEmail.setBackgroundResource(R.drawable.bg_pill_indicator);
        etEmail.setPadding(fieldPad, 0, fieldPad, 0);
        String savedEmail = store.getAccountEmail();
        if (!savedEmail.isEmpty()) {
            etEmail.setText(savedEmail);
        }
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, fieldH);
        etEmail.setLayoutParams(lp1);
        form.addView(etEmail);

        EditText etPassword = new EditText(activity);
        etPassword.setHint(R.string.stremio_account_password_hint);
        etPassword.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etPassword.setSingleLine(true);
        etPassword.setTextDirection(View.TEXT_DIRECTION_LTR);
        etPassword.setBackgroundResource(R.drawable.bg_pill_indicator);
        etPassword.setPadding(fieldPad, 0, fieldPad, 0);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, fieldH);
        lp2.topMargin = Math.round(10f * d);
        etPassword.setLayoutParams(lp2);
        form.addView(etPassword);

        AlertDialog loginDialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.stremio_account_sync_title)
                .setMessage(R.string.stremio_account_sync_desc)
                .setView(form)
                .setPositiveButton(R.string.stremio_account_sync_btn, null)
                .setNegativeButton(R.string.cancel, null)
                .create();

        loginDialog.setOnShowListener(dlg -> {
            android.widget.Button positive = loginDialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (positive != null) {
                positive.setOnClickListener(v -> {
                    String email = etEmail.getText() != null ? etEmail.getText().toString().trim() : "";
                    String pass = etPassword.getText() != null ? etPassword.getText().toString() : "";
                    if (email.isEmpty() || pass.isEmpty()) {
                        Toast.makeText(activity, R.string.stremio_account_missing_fields, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    safeDismiss(loginDialog);
                    runAccountSync(email, pass);
                });
            }
        });
        activeSubDialog = loginDialog;
        attachAutoDismiss(activity, loginDialog, () -> {
            if (activeSubDialog == loginDialog) activeSubDialog = null;
        });
        loginDialog.show();
    }

    private void runAccountSync(@NonNull String email, @NonNull String password) {
        if (isUiGone()) return;
        AlertDialog progress = createProgressDialog(activity, activity.getString(R.string.stremio_account_syncing));
        activeSubDialog = progress;
        attachAutoDismiss(activity, progress, () -> {
            if (activeSubDialog == progress) activeSubDialog = null;
        });
        progress.show();

        executor.execute(() -> {
            try {
                List<StremioModels.AddonManifest> fetched = StremioClient.loginAndFetchUserAddons(email, password);
                int imported = store.importAddons(fetched, true);
                store.setAccountEmail(email);
                mainHandler.post(() -> {
                    safeDismiss(progress);
                    if (isUiGone()) return;
                    refreshAccountStatus();
                    refreshLists();
                    notifyChanged();
                    if (imported > 0) {
                        Toast.makeText(activity,
                                activity.getString(R.string.stremio_account_sync_success, imported),
                                Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(activity, R.string.stremio_account_sync_empty, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                mainHandler.post(() -> {
                    safeDismiss(progress);
                    if (isUiGone()) return;
                    Toast.makeText(activity,
                            activity.getString(R.string.stremio_account_sync_error, msg),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private static void showManifestConfirmDialog(@NonNull Activity activity,
                                                  @NonNull StremioModels.AddonManifest manifest,
                                                  @NonNull Runnable onConfirm) {
        List<String> resNames = new ArrayList<>();
        if (manifest.supportsCatalogs()) resNames.add(activity.getString(R.string.stremio_res_catalog));
        if (manifest.supportsStreams()) resNames.add(activity.getString(R.string.stremio_res_stream));
        if (manifest.supportsSubtitles()) resNames.add(activity.getString(R.string.stremio_res_subtitles));
        if (manifest.supportsMeta()) resNames.add(activity.getString(R.string.stremio_res_meta));
        String resSummary = resNames.isEmpty() ? "-" : android.text.TextUtils.join(" · ", resNames);
        String ver = manifest.version.isEmpty() ? "v1" : ("v" + manifest.version);
        String desc = manifest.description.isEmpty() ? manifest.transportUrl : manifest.description;

        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.stremio_deeplink_title)
                .setMessage(activity.getString(R.string.stremio_deeplink_confirm_body,
                        manifest.name, ver, desc, resSummary))
                .setPositiveButton(R.string.stremio_deeplink_install_btn, (d, which) -> onConfirm.run())
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    @NonNull
    private static AlertDialog createProgressDialog(@NonNull Activity activity, @NonNull String message) {
        float d = activity.getResources().getDisplayMetrics().density;
        int pad = Math.round(20f * d);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(pad, pad, pad, pad);

        ProgressBar pb = new ProgressBar(activity);
        int pbSize = Math.round(28f * d);
        row.addView(pb, new LinearLayout.LayoutParams(pbSize, pbSize));

        TextView tv = new TextView(activity);
        tv.setText(message);
        tv.setTextSize(14f);
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tvLp.setMarginStart(Math.round(14f * d));
        row.addView(tv, tvLp);

        return new MaterialAlertDialogBuilder(activity)
                .setView(row)
                .setCancelable(false)
                .create();
    }

    private boolean isUiGone() {
        return dismissed || activity.isFinishing() || activity.isDestroyed()
                || (dialog != null && !dialog.isShowing());
    }

    private static void attachAutoDismiss(@NonNull Activity activity,
                                          @NonNull android.app.Dialog dlg,
                                          @Nullable Runnable onDismissCleanup) {
        final LifecycleEventObserver[] observerRef = new LifecycleEventObserver[1];
        if (activity instanceof LifecycleOwner) {
            Lifecycle lifecycle = ((LifecycleOwner) activity).getLifecycle();
            observerRef[0] = (source, event) -> {
                if (event == Lifecycle.Event.ON_DESTROY) {
                    safeDismiss(dlg);
                    if (onDismissCleanup != null) onDismissCleanup.run();
                }
            };
            lifecycle.addObserver(observerRef[0]);
        }
        dlg.setOnDismissListener(d -> {
            if (activity instanceof LifecycleOwner && observerRef[0] != null) {
                ((LifecycleOwner) activity).getLifecycle().removeObserver(observerRef[0]);
            }
            if (onDismissCleanup != null) onDismissCleanup.run();
        });
    }

    private static void safeDismiss(@Nullable android.app.Dialog d) {
        if (d != null && d.isShowing()) {
            try {
                d.dismiss();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void performLightHaptic(@Nullable View v) {
        StremioAdapters.performLightHaptic(v);
    }
}
