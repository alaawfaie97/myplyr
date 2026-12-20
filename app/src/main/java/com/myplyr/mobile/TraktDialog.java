package com.myplyr.mobile;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import com.myplyr.mobile.i18n.T;

/**
 * Optional Trakt.tv OAuth Device Code & Watched History Sync bottom-sheet dialog:
 * - Disconnected: Client ID + optional Client Secret -> displays user_code + "Open trakt.tv/activate"
 *   button + auto-polls {@link TraktClient#pollDeviceToken(String)} until authorized (cancels cleanly on dismiss).
 * - Connected: shows username, watched movies/episodes counts, "Sync Now", and "Disconnect".
 */
public final class TraktDialog {

    private final Activity activity;
    private final TraktClient trakt;
    @Nullable private final Runnable onUpdated;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "myplyr-trakt-ui");
        t.setDaemon(true);
        return t;
    });

    private final AtomicBoolean dismissed = new AtomicBoolean(false);
    private final AtomicInteger pollToken = new AtomicInteger(0);
    private boolean busyAction = false;

    private BottomSheetDialog dialog;
    private View panelDisconnected;
    private EditText etClientId;
    private EditText etClientSecret;
    private TextView btnConnect;
    private View cardActivation;
    private TextView tvUserCode;
    private TextView btnOpenActivate;
    private TextView btnCopyCode;
    private ProgressBar pbPoll;
    private TextView tvPollStatus;

    private View panelConnected;
    private TextView tvUsername;
    private TextView tvStats;
    private View layoutSyncing;
    private TextView btnSyncNow;
    private TextView btnDisconnect;

    @NonNull private String currentUserCode = "";
    @NonNull private String currentVerificationUrl = "https://trakt.tv/activate";

    private TraktDialog(@NonNull Activity activity, @Nullable Runnable onUpdated) {
        this.activity = activity;
        this.trakt = TraktClient.get(activity);
        this.onUpdated = onUpdated;
    }

    public static void show(@NonNull Activity activity, @Nullable Runnable onUpdated) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        new TraktDialog(activity, onUpdated).open();
    }

    private void open() {
        dialog = new BottomSheetDialog(activity);
        View content = LayoutInflater.from(activity).inflate(R.layout.dialog_trakt, null);
        dialog.setContentView(content);

        dialog.setOnShowListener(d -> {
            FrameLayout sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) {
                sheet.setBackgroundResource(android.R.color.transparent);
                ViewGroup.LayoutParams lp = sheet.getLayoutParams();
                if (lp != null) {
                    lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                    sheet.setLayoutParams(lp);
                }
                BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(sheet);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);
                behavior.setMaxWidth(Math.round(600f * activity.getResources().getDisplayMetrics().density));
            }
        });

        View scrollView = content.findViewById(R.id.scroll_trakt);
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

        attachAutoDismiss(activity, dialog, this::cleanup);

        ImageButton btnClose = content.findViewById(R.id.btn_close_trakt);
        btnClose.setOnClickListener(v -> safeDismiss(dialog));
        UiPolish.attachSpringTouch(btnClose);
        UiPolish.attachFocusRing(btnClose, primaryColor, 20f);

        panelDisconnected = content.findViewById(R.id.panel_trakt_disconnected);
        etClientId = content.findViewById(R.id.et_trakt_client_id);
        etClientSecret = content.findViewById(R.id.et_trakt_client_secret);
        btnConnect = content.findViewById(R.id.btn_trakt_connect);
        cardActivation = content.findViewById(R.id.card_trakt_activation);
        tvUserCode = content.findViewById(R.id.tv_trakt_user_code);
        btnOpenActivate = content.findViewById(R.id.btn_trakt_open_activate);
        btnCopyCode = content.findViewById(R.id.btn_trakt_copy_code);
        pbPoll = content.findViewById(R.id.pb_trakt_poll);
        tvPollStatus = content.findViewById(R.id.tv_trakt_poll_status);

        panelConnected = content.findViewById(R.id.panel_trakt_connected);
        tvUsername = content.findViewById(R.id.tv_trakt_username);
        tvStats = content.findViewById(R.id.tv_trakt_stats);
        layoutSyncing = content.findViewById(R.id.layout_trakt_syncing);
        btnSyncNow = content.findViewById(R.id.btn_trakt_sync_now);
        btnDisconnect = content.findViewById(R.id.btn_trakt_disconnect);

        UiPolish.enableTabularNums(tvUserCode, tvStats);
        UiPolish.attachSpringTouch(btnConnect);
        UiPolish.attachSpringTouch(btnOpenActivate);
        UiPolish.attachSpringTouch(btnCopyCode);
        UiPolish.attachSpringTouch(btnSyncNow);
        UiPolish.attachSpringTouch(btnDisconnect);
        UiPolish.attachFocusRing(etClientId, primaryColor, 22f);
        UiPolish.attachFocusRing(etClientSecret, primaryColor, 22f);
        UiPolish.attachFocusRing(btnConnect, primaryColor, 20f);
        UiPolish.attachFocusRing(btnOpenActivate, primaryColor, 20f);
        UiPolish.attachFocusRing(btnCopyCode, primaryColor, 20f);
        UiPolish.attachFocusRing(btnSyncNow, primaryColor, 20f);
        UiPolish.attachFocusRing(btnDisconnect, primaryColor, 16f);

        String savedId = trakt.getClientId();
        if (!savedId.isEmpty()) etClientId.setText(savedId);
        String savedSecret = trakt.getClientSecret();
        if (!savedSecret.isEmpty()) etClientSecret.setText(savedSecret);

        btnConnect.setOnClickListener(v -> startDeviceAuthFlow());
        btnOpenActivate.setOnClickListener(v -> openActivateUrl());
        btnCopyCode.setOnClickListener(v -> copyUserCode());
        btnSyncNow.setOnClickListener(v -> runSyncNow());
        btnDisconnect.setOnClickListener(v -> disconnectAccount());

        refreshUiState();
        dialog.show();
    }

    private void refreshUiState() {
        if (trakt.isConnected()) {
            pollToken.incrementAndGet();
            panelDisconnected.setVisibility(View.GONE);
            panelConnected.setVisibility(View.VISIBLE);

            String user = trakt.getUsername();
            if (user.isEmpty()) user = "Trakt";
            tvUsername.setText(activity.getString(R.string.stremio_trakt_user_label, user));

            int movies = trakt.getWatchedMoviesCount();
            int episodes = trakt.getWatchedEpisodesCount();
            int total = trakt.getWatchedCount();
            tvStats.setText(activity.getString(R.string.stremio_trakt_stats_detail, total, movies, episodes));
        } else {
            panelConnected.setVisibility(View.GONE);
            panelDisconnected.setVisibility(View.VISIBLE);
        }
    }

    private void startDeviceAuthFlow() {
        if (busyAction || isUiGone()) return;
        String clientId = etClientId.getText() != null ? etClientId.getText().toString().trim() : "";
        String clientSecret = etClientSecret.getText() != null ? etClientSecret.getText().toString().trim() : "";
        if (clientId.isEmpty()) {
            Toast.makeText(activity, R.string.stremio_trakt_missing_client_id, Toast.LENGTH_SHORT).show();
            return;
        }

        final int session = pollToken.incrementAndGet();
        busyAction = true;
        btnConnect.setEnabled(false);
        btnConnect.setAlpha(0.55f);
        btnConnect.setText(R.string.stremio_trakt_connecting);
        cardActivation.setVisibility(View.GONE);

        executor.execute(() -> {
            TraktClient.DeviceAuthCode auth = trakt.startDeviceAuth(clientId, clientSecret);
            mainHandler.post(() -> {
                if (isUiGone() || session != pollToken.get()) return;
                busyAction = false;
                btnConnect.setEnabled(true);
                btnConnect.setAlpha(1.0f);
                btnConnect.setText(R.string.stremio_trakt_connect_btn);

                if (!auth.ok || auth.userCode.isEmpty() || auth.deviceCode.isEmpty()) {
                    String err = !auth.error.isEmpty() ? auth.error : "HTTP Error";
                    Toast.makeText(activity,
                            activity.getString(R.string.stremio_trakt_error, err),
                            Toast.LENGTH_LONG).show();
                    return;
                }

                currentUserCode = auth.userCode;
                currentVerificationUrl = !auth.verificationUrl.isEmpty()
                        ? auth.verificationUrl
                        : "https://trakt.tv/activate";

                tvUserCode.setText(currentUserCode);
                pbPoll.setVisibility(View.VISIBLE);
                tvPollStatus.setText(R.string.stremio_trakt_waiting_auth);
                cardActivation.setVisibility(View.VISIBLE);

                long deadlineMs = SystemClock.elapsedRealtime()
                        + Math.max(60L, auth.expiresInSec) * 1000L;
                long intervalMs = Math.max(5L, auth.intervalSec) * 1000L;
                scheduleNextPoll(session, auth.deviceCode, intervalMs, deadlineMs);
            });
        });
    }

    private void scheduleNextPoll(int session,
                                  @NonNull String deviceCode,
                                  long delayMs,
                                  long deadlineMs) {
        if (isUiGone() || session != pollToken.get()) return;
        mainHandler.postDelayed(() -> {
            if (isUiGone() || session != pollToken.get()) return;
            if (SystemClock.elapsedRealtime() >= deadlineMs) {
                pbPoll.setVisibility(View.GONE);
                tvPollStatus.setText(activity.getString(R.string.stremio_trakt_error, T.tr("انتهت صلاحية الرمز", "The code expired")));
                return;
            }
            executor.execute(() -> {
                TraktClient.TokenPollResult res = trakt.pollDeviceToken(deviceCode);
                if (res.authorized) {
                    // Immediately sync watched list so badges appear right away
                    trakt.syncWatched();
                }
                mainHandler.post(() -> {
                    if (isUiGone() || session != pollToken.get()) return;
                    if (res.authorized) {
                        cardActivation.setVisibility(View.GONE);
                        refreshUiState();
                        String user = !res.username.isEmpty() ? res.username : trakt.getUsername();
                        if (user.isEmpty()) user = "Trakt";
                        Toast.makeText(activity,
                                activity.getString(R.string.stremio_trakt_connected_toast, user),
                                Toast.LENGTH_LONG).show();
                        notifyUpdated();
                        return;
                    }
                    if (res.pending) {
                        long nextInterval = res.slowDown ? (delayMs + 2000L) : delayMs;
                        scheduleNextPoll(session, deviceCode, Math.min(nextInterval, 15_000L), deadlineMs);
                        return;
                    }
                    pbPoll.setVisibility(View.GONE);
                    String err = !res.error.isEmpty() ? res.error : T.tr("فشل الربط", "Linking failed");
                    tvPollStatus.setText(activity.getString(R.string.stremio_trakt_error, err));
                    Toast.makeText(activity,
                            activity.getString(R.string.stremio_trakt_error, err),
                            Toast.LENGTH_LONG).show();
                });
            });
        }, delayMs);
    }

    private void openActivateUrl() {
        try {
            Intent viewIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(currentVerificationUrl));
            activity.startActivity(viewIntent);
        } catch (Throwable t) {
            Toast.makeText(activity, R.string.play_error, Toast.LENGTH_SHORT).show();
        }
    }

    private void copyUserCode() {
        if (currentUserCode.isEmpty()) return;
        try {
            ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Trakt Code", currentUserCode));
                Toast.makeText(activity, R.string.stremio_trakt_code_copied, Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable ignored) {
        }
    }

    private void runSyncNow() {
        if (busyAction || isUiGone()) return;
        busyAction = true;
        layoutSyncing.setVisibility(View.VISIBLE);
        btnSyncNow.setEnabled(false);
        btnSyncNow.setAlpha(0.55f);

        executor.execute(() -> {
            TraktClient.SyncResult res = trakt.syncWatched();
            mainHandler.post(() -> {
                if (isUiGone()) return;
                busyAction = false;
                layoutSyncing.setVisibility(View.GONE);
                btnSyncNow.setEnabled(true);
                btnSyncNow.setAlpha(1.0f);
                if (res.ok) {
                    refreshUiState();
                    Toast.makeText(activity,
                            activity.getString(R.string.stremio_trakt_synced_toast, trakt.getWatchedCount()),
                            Toast.LENGTH_SHORT).show();
                    notifyUpdated();
                } else {
                    String err = !res.error.isEmpty() ? res.error : "HTTP Error";
                    Toast.makeText(activity,
                            activity.getString(R.string.stremio_trakt_error, err),
                            Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void disconnectAccount() {
        pollToken.incrementAndGet();
        trakt.disconnect();
        cardActivation.setVisibility(View.GONE);
        refreshUiState();
        Toast.makeText(activity, R.string.stremio_trakt_disconnected_toast, Toast.LENGTH_SHORT).show();
        notifyUpdated();
    }

    private void notifyUpdated() {
        if (onUpdated != null) {
            onUpdated.run();
        }
    }

    private void cleanup() {
        if (!dismissed.compareAndSet(false, true)) return;
        pollToken.incrementAndGet();
        mainHandler.removeCallbacksAndMessages(null);
        executor.shutdownNow();
    }

    private boolean isUiGone() {
        return dismissed.get() || activity.isFinishing() || activity.isDestroyed()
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
}
