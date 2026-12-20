package com.myplyr.mobile;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import com.myplyr.mobile.i18n.T;

/**
 * Cross-device LAN / QR Sync bottom-sheet dialog ({@code MYPLYR_SYNC_V1}, PC <-> Android):
 * - Tab 1 (Host): starts {@link LanSyncServer}, renders QR bitmap + LAN URL + 6-digit PIN + Copy URI,
 *   and automatically stops the server on dialog dismiss or Activity destroy.
 * - Tab 2 (Connect): accepts pasted {@code myplyr-sync://...} URI or {@code IP:PORT} + 6-digit PIN
 *   with 1-tap Pull, Push, and Bidirectional Merge actions.
 */
public final class LanSyncDialog {

    private static final int MODE_PULL = 1;
    private static final int MODE_PUSH = 2;
    private static final int MODE_MERGE = 3;

    private final Activity activity;
    private final Context appContext;
    @Nullable private final Runnable onSynced;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "myplyr-lansync-ui");
        t.setDaemon(true);
        return t;
    });

    private final Object serverLock = new Object();
    @Nullable private LanSyncServer server;
    @Nullable private Bitmap qrBitmap;
    private final AtomicBoolean dismissed = new AtomicBoolean(false);
    private boolean hostStarted = false;
    private boolean busySyncing = false;
    @NonNull private String currentPairingUri = "";

    private BottomSheetDialog dialog;
    private TextView tabHost;
    private TextView tabConnect;
    private View panelHost;
    private View panelConnect;

    private View layoutHostLoading;
    private ProgressBar pbHost;
    private TextView tvHostStatus;
    private View layoutHostReady;
    private ImageView ivQr;
    private TextView tvPin;
    private TextView tvUrl;
    private TextView btnCopyUri;

    private EditText etTarget;
    private EditText etPin;
    private View layoutSyncing;
    private TextView btnMerge;
    private TextView btnPull;
    private TextView btnPush;

    private LanSyncDialog(@NonNull Activity activity, @Nullable Runnable onSynced) {
        this.activity = activity;
        Context app = activity.getApplicationContext();
        this.appContext = app != null ? app : activity;
        this.onSynced = onSynced;
    }

    public static void show(@NonNull Activity activity, @Nullable Runnable onSynced) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        new LanSyncDialog(activity, onSynced).open();
    }

    private void open() {
        dialog = new BottomSheetDialog(activity);
        View content = LayoutInflater.from(activity).inflate(R.layout.dialog_lan_sync, null);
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

        View scrollView = content.findViewById(R.id.scroll_lan_sync);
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
                activity, com.google.android.material.R.attr.colorPrimary,
                ContextCompat.getColor(activity, R.color.accent));

        attachAutoDismiss(activity, dialog, this::cleanup);

        ImageButton btnClose = content.findViewById(R.id.btn_close_lan_sync);
        btnClose.setOnClickListener(v -> safeDismiss(dialog));
        UiPolish.attachSpringTouch(btnClose);
        UiPolish.attachFocusRing(btnClose, primaryColor, 20f);

        tabHost = content.findViewById(R.id.tab_lan_host);
        tabConnect = content.findViewById(R.id.tab_lan_connect);
        panelHost = content.findViewById(R.id.panel_lan_host);
        panelConnect = content.findViewById(R.id.panel_lan_connect);

        layoutHostLoading = content.findViewById(R.id.layout_lan_host_loading);
        pbHost = content.findViewById(R.id.pb_lan_host);
        tvHostStatus = content.findViewById(R.id.tv_lan_host_status);
        layoutHostReady = content.findViewById(R.id.layout_lan_host_ready);
        ivQr = content.findViewById(R.id.iv_lan_qr);
        tvPin = content.findViewById(R.id.tv_lan_pin);
        tvUrl = content.findViewById(R.id.tv_lan_url);
        btnCopyUri = content.findViewById(R.id.btn_copy_pairing_uri);

        etTarget = content.findViewById(R.id.et_lan_target);
        TextView btnPaste = content.findViewById(R.id.btn_lan_paste);
        etPin = content.findViewById(R.id.et_lan_pin);
        layoutSyncing = content.findViewById(R.id.layout_lan_syncing);
        btnMerge = content.findViewById(R.id.btn_lan_merge);
        btnPull = content.findViewById(R.id.btn_lan_pull);
        btnPush = content.findViewById(R.id.btn_lan_push);

        UiPolish.enableTabularNums(tvPin, tvUrl, etPin);
        UiPolish.attachSpringTouch(tabHost);
        UiPolish.attachSpringTouch(tabConnect);
        UiPolish.attachSpringTouch(btnCopyUri);
        UiPolish.attachSpringTouch(btnPaste);
        UiPolish.attachSpringTouch(btnMerge);
        UiPolish.attachSpringTouch(btnPull);
        UiPolish.attachSpringTouch(btnPush);
        UiPolish.attachFocusRing(tabHost, primaryColor, 18f);
        UiPolish.attachFocusRing(tabConnect, primaryColor, 18f);
        UiPolish.attachFocusRing(btnCopyUri, primaryColor, 20f);
        UiPolish.attachFocusRing(etTarget, primaryColor, 22f);
        UiPolish.attachFocusRing(btnPaste, primaryColor, 20f);
        UiPolish.attachFocusRing(etPin, primaryColor, 22f);
        UiPolish.attachFocusRing(btnMerge, primaryColor, 20f);
        UiPolish.attachFocusRing(btnPull, primaryColor, 20f);
        UiPolish.attachFocusRing(btnPush, primaryColor, 20f);

        tabHost.setOnClickListener(v -> selectTab(true));
        tabConnect.setOnClickListener(v -> selectTab(false));

        btnCopyUri.setOnClickListener(v -> copyPairingUri());
        btnPaste.setOnClickListener(v -> pasteClipboardToTarget());
        btnMerge.setOnClickListener(v -> runPeerSync(MODE_MERGE));
        btnPull.setOnClickListener(v -> runPeerSync(MODE_PULL));
        btnPush.setOnClickListener(v -> runPeerSync(MODE_PUSH));

        selectTab(true);
        dialog.show();
    }

    private void selectTab(boolean showHost) {
        int activeColor = UiPolish.resolveThemeColor(activity,
                com.google.android.material.R.attr.colorPrimary,
                ContextCompat.getColor(activity, R.color.accent));
        int inactiveColor = ContextCompat.getColor(activity, R.color.text_secondary);

        tabHost.setBackgroundResource(showHost ? R.drawable.bg_hold_indicator : 0);
        tabHost.setTextColor(showHost ? activeColor : inactiveColor);
        tabConnect.setBackgroundResource(showHost ? 0 : R.drawable.bg_hold_indicator);
        tabConnect.setTextColor(showHost ? inactiveColor : activeColor);

        panelHost.setVisibility(showHost ? View.VISIBLE : View.GONE);
        panelConnect.setVisibility(showHost ? View.GONE : View.VISIBLE);

        if (showHost && !hostStarted) {
            startHostServer();
        }
    }

    private void startHostServer() {
        hostStarted = true;
        layoutHostLoading.setVisibility(View.VISIBLE);
        pbHost.setVisibility(View.VISIBLE);
        tvHostStatus.setText(R.string.stremio_lan_host_starting);
        layoutHostReady.setVisibility(View.GONE);

        executor.execute(() -> {
            LanSyncServer srv = new LanSyncServer(appContext);
            try {
                srv.setRemoteSyncListener(mergedJson -> {
                    LanSyncClient.SyncCounts counts = LanSyncClient.SyncCounts.fromJson(mergedJson);
                    mainHandler.post(() -> {
                        if (isUiGone()) return;
                        String summary = formatCounts(counts);
                        Toast.makeText(activity,
                                activity.getString(R.string.stremio_lan_pull_done, summary),
                                Toast.LENGTH_LONG).show();
                        notifySynced();
                    });
                });
                srv.start();

                synchronized (serverLock) {
                    if (dismissed.get()) {
                        srv.stop();
                        return;
                    }
                    server = srv;
                }

                String pairingUri = srv.getPairingUri();
                String baseUrl = srv.getBaseUrl();
                String pin = srv.getPin();
                Bitmap bmp = LanSyncServer.renderQrBitmap(pairingUri, 512);

                mainHandler.post(() -> {
                    if (isUiGone()) {
                        if (bmp != null && !bmp.isRecycled()) bmp.recycle();
                        return;
                    }
                    if (qrBitmap != null && !qrBitmap.isRecycled()) {
                        qrBitmap.recycle();
                    }
                    qrBitmap = bmp;
                    currentPairingUri = pairingUri;

                    layoutHostLoading.setVisibility(View.GONE);
                    layoutHostReady.setVisibility(View.VISIBLE);
                    if (bmp != null) {
                        ivQr.setImageBitmap(bmp);
                    }
                    tvPin.setText(pin);
                    tvUrl.setText(baseUrl);
                });
            } catch (Throwable t) {
                try {
                    srv.stop();
                } catch (Throwable ignored) {
                }
                String msg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                mainHandler.post(() -> {
                    if (isUiGone()) return;
                    hostStarted = false;
                    pbHost.setVisibility(View.GONE);
                    tvHostStatus.setText(activity.getString(R.string.stremio_lan_host_error, msg));
                    layoutHostLoading.setVisibility(View.VISIBLE);
                    layoutHostReady.setVisibility(View.GONE);
                });
            }
        });
    }

    private void copyPairingUri() {
        if (currentPairingUri.isEmpty()) return;
        try {
            ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("MyPlyr Sync", currentPairingUri));
                Toast.makeText(activity, R.string.stremio_lan_copied_uri, Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable ignored) {
        }
    }

    private void pasteClipboardToTarget() {
        try {
            ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData clip = cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    CharSequence text = clip.getItemAt(0).coerceToText(activity);
                    if (text != null && !text.toString().trim().isEmpty()) {
                        String val = text.toString().trim();
                        etTarget.setText(val);
                        etTarget.setSelection(val.length());
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        Toast.makeText(activity, R.string.stremio_addon_clipboard_empty, Toast.LENGTH_SHORT).show();
    }

    private void runPeerSync(int mode) {
        if (busySyncing || isUiGone()) return;
        String rawTarget = etTarget.getText() != null ? etTarget.getText().toString().trim() : "";
        String fallbackPin = etPin.getText() != null ? etPin.getText().toString().trim() : "";
        if (rawTarget.isEmpty()) {
            Toast.makeText(activity, R.string.stremio_lan_input_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        LanSyncClient.PairingTarget target = LanSyncClient.parsePairingInput(rawTarget, fallbackPin);
        if (target == null) {
            Toast.makeText(activity,
                    activity.getString(R.string.stremio_lan_sync_error, T.tr("رابط أو رمز PIN غير صالح", "Invalid link or PIN code")),
                    Toast.LENGTH_LONG).show();
            return;
        }

        setConnectBusy(true);
        executor.execute(() -> {
            try {
                String toastMessage;
                boolean localChanged = false;
                if (mode == MODE_PULL) {
                    JSONObject remotePayload = LanSyncClient.pullFromPeer(target);
                    LanSyncClient.SyncCounts pulled = LanSyncClient.applySyncPayload(appContext, remotePayload);
                    localChanged = true;
                    toastMessage = activity.getString(R.string.stremio_lan_pull_done, formatCounts(pulled));
                } else if (mode == MODE_PUSH) {
                    JSONObject localPayload = LanSyncClient.buildLocalSyncPayload(appContext);
                    LanSyncClient.SyncCounts pushed = LanSyncClient.pushToPeer(target, localPayload);
                    toastMessage = activity.getString(R.string.stremio_lan_push_done, formatCounts(pushed));
                } else {
                    LanSyncClient.SyncResult res = LanSyncClient.syncBidirectional(appContext, target);
                    localChanged = true;
                    LanSyncClient.SyncCounts combined = new LanSyncClient.SyncCounts(
                            res.pulled.iptv + res.pushed.iptv,
                            res.pulled.stremioAddons + res.pushed.stremioAddons,
                            res.pulled.stremioLibrary + res.pushed.stremioLibrary,
                            res.pulled.continueWatching + res.pushed.continueWatching,
                            res.pulled.history + res.pushed.history
                    );
                    toastMessage = activity.getString(R.string.stremio_lan_merge_done, formatCounts(combined));
                }

                final String finalMsg = toastMessage;
                final boolean didChange = localChanged;
                mainHandler.post(() -> {
                    if (isUiGone()) return;
                    setConnectBusy(false);
                    Toast.makeText(activity, finalMsg, Toast.LENGTH_LONG).show();
                    if (didChange) {
                        notifySynced();
                    }
                });
            } catch (Throwable t) {
                String msg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                mainHandler.post(() -> {
                    if (isUiGone()) return;
                    setConnectBusy(false);
                    Toast.makeText(activity,
                            activity.getString(R.string.stremio_lan_sync_error, msg),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void setConnectBusy(boolean busy) {
        busySyncing = busy;
        if (layoutSyncing != null) {
            layoutSyncing.setVisibility(busy ? View.VISIBLE : View.GONE);
        }
        float alpha = busy ? 0.5f : 1.0f;
        if (btnMerge != null) {
            btnMerge.setEnabled(!busy);
            btnMerge.setAlpha(alpha);
        }
        if (btnPull != null) {
            btnPull.setEnabled(!busy);
            btnPull.setAlpha(alpha);
        }
        if (btnPush != null) {
            btnPush.setEnabled(!busy);
            btnPush.setAlpha(alpha);
        }
    }

    @NonNull
    private String formatCounts(@NonNull LanSyncClient.SyncCounts c) {
        return activity.getString(R.string.stremio_lan_sync_counts,
                c.stremioAddons, c.stremioLibrary, c.continueWatching, c.iptv, c.history);
    }

    private void notifySynced() {
        if (onSynced != null) {
            onSynced.run();
        }
    }

    private void cleanup() {
        if (!dismissed.compareAndSet(false, true)) return;
        mainHandler.removeCallbacksAndMessages(null);
        LanSyncServer toStop;
        synchronized (serverLock) {
            toStop = server;
            server = null;
        }
        if (toStop != null) {
            try {
                toStop.stop();
            } catch (Throwable ignored) {
            }
        }
        if (ivQr != null) {
            ivQr.setImageDrawable(null);
        }
        if (qrBitmap != null && !qrBitmap.isRecycled()) {
            qrBitmap.recycle();
            qrBitmap = null;
        }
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
