package com.myplyr.mobile;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import com.myplyr.mobile.i18n.T;

/**
 * In-player Stremio Stream Switcher sheet for {@link PlayerActivity} (v7.21.0).
 *
 * <p>Matches {@link StremioSubtitleSheet}'s translucent dark cinema aesthetic: portrait
 * BottomSheet and landscape/TV right-anchored side-sheet. Fetches streams progressively via
 * {@link StremioClient#fetchStreamsFromAddons} with instant filter chips
 * ({@code الكل / 4K / 1080p / ⚡ Debrid / 🧲 الأكثر Seeders}), seeders badges, and active stream
 * highlight, switching live inside {@link PlayerActivity} while preserving playback position.
 */
public final class StremioStreamSwitchSheet {

    // =========================================================================
    // Pure Data Models & Helpers (JVM-Testable)
    // =========================================================================

    /** Breakdown of stream counts across the filter chips. */
    public static final class FilterCounts {
        public final int allCount;
        public final int uhd4kCount;
        public final int fhd1080Count;
        public final int debridCount;

        public FilterCounts(int allCount, int uhd4kCount, int fhd1080Count, int debridCount) {
            this.allCount = Math.max(0, allCount);
            this.uhd4kCount = Math.max(0, uhd4kCount);
            this.fhd1080Count = Math.max(0, fhd1080Count);
            this.debridCount = Math.max(0, debridCount);
        }
    }

    /** Bridge contract between {@link StremioStreamSwitchSheet} and {@link PlayerActivity}. */
    public interface Host {
        boolean isHostAlive();

        @NonNull
        Activity hostActivity();

        @NonNull
        String targetType();

        @NonNull
        String targetId();

        @NonNull
        String headerSubtitle();

        @Nullable
        String activeStreamUrl();

        @Nullable
        String activeInfoHash();

        int activeFileIdx();

        @Nullable
        String activeStreamName();

        void onStreamSelected(@NonNull StremioModels.StreamItem stream);

        void onSheetDismissed();
    }

    @NonNull
    public static FilterCounts countByFilter(@Nullable List<StremioModels.StreamItem> streams) {
        if (streams == null || streams.isEmpty()) {
            return new FilterCounts(0, 0, 0, 0);
        }
        int all = 0;
        int uhd = 0;
        int fhd = 0;
        int debrid = 0;
        for (StremioModels.StreamItem item : streams) {
            if (item == null) continue;
            all++;
            String res = item.extractResolution();
            if ("4k".equals(res)) {
                uhd++;
            } else if ("1080p".equals(res)) {
                fhd++;
            }
            if (item.isDebridOrDirect()) {
                debrid++;
            }
        }
        return new FilterCounts(all, uhd, fhd, debrid);
    }

    @NonNull
    public static List<StremioModels.StreamItem> filterStreams(
            @Nullable List<StremioModels.StreamItem> streams,
            @Nullable StremioModels.StreamFilter filter) {
        return StremioModels.filterAndSortStreams(streams, filter);
    }

    /**
     * Returns {@code true} when {@code candidate} matches the currently playing stream
     * (by direct HTTP URL, torrent infoHash + optional fileIdx, YouTube ID, or stream name fallback).
     */
    public static boolean isStreamActive(@Nullable StremioModels.StreamItem candidate,
                                         @Nullable String activeUrl,
                                         @Nullable String activeInfoHash,
                                         int activeFileIdx,
                                         @Nullable String activeStreamName) {
        if (candidate == null) return false;

        String cleanUrl = activeUrl != null ? activeUrl.trim() : "";
        String cleanHash = activeInfoHash != null ? activeInfoHash.trim().toLowerCase(Locale.ROOT) : "";
        String cleanName = activeStreamName != null ? activeStreamName.trim() : "";

        // 1. Direct URL match (ignore loopback torrent server URLs)
        if (!candidate.url.isEmpty() && !cleanUrl.isEmpty() && !StremioClient.isLoopbackUrl(cleanUrl)) {
            if (candidate.url.trim().equals(cleanUrl)) {
                return true;
            }
        }

        // 2. Torrent infoHash (+ fileIdx when both sides specify one)
        if (!candidate.infoHash.isEmpty() && !cleanHash.isEmpty()) {
            if (candidate.infoHash.equalsIgnoreCase(cleanHash)) {
                if (candidate.fileIdx >= 0 && activeFileIdx >= 0) {
                    return candidate.fileIdx == activeFileIdx;
                }
                return true;
            }
        }

        // 3. YouTube ID match
        if (!candidate.ytId.isEmpty() && !cleanUrl.isEmpty()) {
            if (cleanUrl.contains(candidate.ytId)) {
                return true;
            }
        }

        // 4. Fallback name match only when no stronger URL/hash identity is active
        if (cleanHash.isEmpty() && (cleanUrl.isEmpty() || StremioClient.isLoopbackUrl(cleanUrl))
                && !cleanName.isEmpty()) {
            return cleanName.equalsIgnoreCase(candidate.displayTitle());
        }

        return false;
    }

    @NonNull
    public static String formatChipLabel(@NonNull String baseLabel, int count) {
        return count > 0 ? (baseLabel + " (" + count + ")") : baseLabel;
    }

    @NonNull
    public static String formatSeedersBadge(int seeders) {
        return seeders > 0 ? ("👤 " + seeders) : "";
    }

    @NonNull
    public static String formatSourceTypeBadge(@NonNull StremioModels.StreamItem stream) {
        if (stream.isExternalOnly()) return T.tr("خارجي", "External");
        if (stream.isDirectPlayable()) {
            return stream.isDebridOrDirect() && stream.extractQualityBadge().contains("Cached")
                    ? "⚡ Debrid"
                    : T.tr("⚡ مباشر", "⚡ Direct");
        }
        if (stream.isYoutube()) return "YouTube";
        if (stream.isTorrent()) return "🧲 P2P";
        return T.tr("بث", "Stream");
    }

    // =========================================================================
    // Instance State & Lifecycle
    // =========================================================================

    private static final ExecutorService FETCH_EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "myplyr-stremio-streams-sheet");
        t.setDaemon(true);
        return t;
    });

    private final Host host;
    @Nullable private final List<StremioModels.StreamItem> preloadedStreams;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicInteger fetchGen = new AtomicInteger(0);

    @Nullable private Dialog dialog;
    private boolean dismissed = false;
    private boolean isSideSheet = false;

    private TextView tvSubtitle;
    private ProgressBar pbLoading;
    private TextView tvStatus;
    private TextView chipAll;
    private TextView chip4k;
    private TextView chip1080p;
    private TextView chipDebrid;
    private TextView chipSeeders;
    private RecyclerView rvStreams;
    private View layoutEmpty;
    private TextView tvEmptyTitle;
    private TextView tvEmptyHint;
    private StreamListAdapter adapter;

    @NonNull private StremioModels.StreamFilter activeFilter = StremioModels.StreamFilter.ALL;
    @NonNull private final List<StremioModels.StreamItem> allStreams = new ArrayList<>();
    private boolean loading = false;
    private int completedAddons = 0;
    private int totalAddons = 0;
    private boolean noStreamAddonsInstalled = false;

    public StremioStreamSwitchSheet(@NonNull Host host) {
        this(host, null);
    }

    public StremioStreamSwitchSheet(@NonNull Host host,
                                    @Nullable List<StremioModels.StreamItem> preloadedStreams) {
        this.host = host;
        this.preloadedStreams = preloadedStreams != null
                ? new ArrayList<>(preloadedStreams)
                : null;
    }

    public boolean isShowing() {
        return !dismissed && dialog != null && dialog.isShowing();
    }

    public void dismiss() {
        dismissed = true;
        fetchGen.incrementAndGet();
        mainHandler.removeCallbacksAndMessages(null);
        if (dialog != null) {
            try {
                if (dialog.isShowing()) {
                    dialog.dismiss();
                }
            } catch (Throwable ignored) {
            }
            dialog = null;
        }
    }

    public void show() {
        Activity activity = host.hostActivity();
        if (!host.isHostAlive() || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }

        Configuration cfg = activity.getResources().getConfiguration();
        this.isSideSheet = cfg.orientation == Configuration.ORIENTATION_LANDSCAPE || cfg.screenWidthDp >= 600;

        View rootView = LayoutInflater.from(activity).inflate(R.layout.sheet_stremio_streams, null);
        View sheetContainer = rootView.findViewById(R.id.stremio_streams_sheet_root);
        View dragHandle = rootView.findViewById(R.id.stremio_streams_drag_handle);
        if (dragHandle != null) {
            dragHandle.setVisibility(isSideSheet ? View.GONE : View.VISIBLE);
        }
        applyTranslucentCinemaBackground(activity, sheetContainer, isSideSheet);

        bindViews(activity, rootView);

        Dialog dlg = isSideSheet
                ? buildSideSheetDialog(activity, rootView)
                : buildPortraitBottomSheet(activity, rootView);
        this.dialog = dlg;

        dlg.setOnDismissListener(d -> {
            dismissed = true;
            fetchGen.incrementAndGet();
            mainHandler.removeCallbacksAndMessages(null);
            host.onSheetDismissed();
        });

        Window w = dlg.getWindow();
        if (w != null) {
            w.setFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
        dlg.show();
        if (w != null) {
            hideSystemBarsOnWindow(w);
            w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }

        if (preloadedStreams != null && !preloadedStreams.isEmpty()) {
            allStreams.clear();
            allStreams.addAll(preloadedStreams);
            loading = false;
            renderState();
        } else {
            startFetchStreams();
        }
    }

    private boolean isAliveAndShowing() {
        return !dismissed && host.isHostAlive() && dialog != null && dialog.isShowing();
    }

    // =========================================================================
    // Dialog Builders (Portrait BottomSheet & Landscape/TV Side-Sheet)
    // =========================================================================

    @NonNull
    private Dialog buildPortraitBottomSheet(@NonNull Activity activity, @NonNull View contentView) {
        BottomSheetDialog bsd = new BottomSheetDialog(activity);
        bsd.setContentView(contentView);

        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        int targetHeight = (int) (dm.heightPixels * 0.78f);

        bsd.setOnShowListener(di -> {
            FrameLayout bottomSheet = bsd.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
                ViewGroup.LayoutParams lp = bottomSheet.getLayoutParams();
                if (lp != null) {
                    lp.height = targetHeight;
                    bottomSheet.setLayoutParams(lp);
                }
                BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(bottomSheet);
                behavior.setSkipCollapsed(true);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setPeekHeight(targetHeight);
                behavior.setMaxWidth(dpToPx(activity, 600));
            }
        });

        Window w = bsd.getWindow();
        if (w != null) {
            w.setDimAmount(0.42f);
        }
        return bsd;
    }

    @NonNull
    private Dialog buildSideSheetDialog(@NonNull Activity activity, @NonNull View contentView) {
        Dialog dlg = new Dialog(activity);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(contentView);
        dlg.setCanceledOnTouchOutside(true);

        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            DisplayMetrics dm = activity.getResources().getDisplayMetrics();
            int maxDpPx = dpToPx(activity, 410);
            int minDpPx = dpToPx(activity, 320);
            int width = Math.max(minDpPx, Math.min(maxDpPx, (int) (dm.widthPixels * 0.48f)));
            if (width > dm.widthPixels) {
                width = dm.widthPixels;
            }
            WindowManager.LayoutParams params = w.getAttributes();
            params.width = width;
            params.height = WindowManager.LayoutParams.MATCH_PARENT;
            params.gravity = Gravity.END;
            params.dimAmount = 0.34f;
            w.setAttributes(params);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        return dlg;
    }

    private static void hideSystemBarsOnWindow(@NonNull Window w) {
        try {
            WindowCompat.setDecorFitsSystemWindows(w, false);
            WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(w, w.getDecorView());
            if (controller != null) {
                controller.hide(WindowInsetsCompat.Type.systemBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void applyTranslucentCinemaBackground(@NonNull Context ctx,
                                                         @Nullable View target,
                                                         boolean sideSheet) {
        if (target == null) return;
        float r = dpToPx(ctx, sideSheet ? 20 : 22);
        int surfaceColor = UiPolish.resolveThemeColor(ctx,
                com.google.android.material.R.attr.colorSurfaceContainerLow,
                ContextCompat.getColor(ctx, R.color.surface_1));
        int strokeColor = UiPolish.resolveThemeColor(ctx,
                com.google.android.material.R.attr.colorOutlineVariant,
                ContextCompat.getColor(ctx, R.color.glass_stroke));
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(withAlpha(surfaceColor, 0xEB));
        bg.setStroke(dpToPx(ctx, 1), strokeColor);
        if (sideSheet) {
            bg.setCornerRadii(new float[]{r, r, r, r, r, r, r, r});
        } else {
            bg.setCornerRadii(new float[]{r, r, r, r, 0f, 0f, 0f, 0f});
        }
        target.setBackground(bg);
    }

    // =========================================================================
    // View Binding & Progressive Fetching
    // =========================================================================

    private void bindViews(@NonNull Activity activity, @NonNull View root) {
        tvSubtitle = root.findViewById(R.id.tv_stremio_streams_subtitle);
        ImageButton btnRefresh = root.findViewById(R.id.btn_stremio_streams_refresh);
        ImageButton btnClose = root.findViewById(R.id.btn_stremio_streams_close);
        pbLoading = root.findViewById(R.id.pb_stremio_streams_loading);
        tvStatus = root.findViewById(R.id.tv_stremio_streams_status);

        chipAll = root.findViewById(R.id.chip_stream_filter_all);
        chip4k = root.findViewById(R.id.chip_stream_filter_4k);
        chip1080p = root.findViewById(R.id.chip_stream_filter_1080p);
        chipDebrid = root.findViewById(R.id.chip_stream_filter_debrid);
        chipSeeders = root.findViewById(R.id.chip_stream_filter_seeders);

        rvStreams = root.findViewById(R.id.rv_stremio_streams);
        layoutEmpty = root.findViewById(R.id.layout_stremio_streams_empty);
        tvEmptyTitle = root.findViewById(R.id.tv_stremio_streams_empty_title);
        tvEmptyHint = root.findViewById(R.id.tv_stremio_streams_empty_hint);
        View btnOpenAddons = root.findViewById(R.id.btn_stremio_streams_open_addons);

        String subtitle = host.headerSubtitle();
        if (tvSubtitle != null) {
            if (!subtitle.trim().isEmpty()) {
                tvSubtitle.setText(subtitle.trim());
                tvSubtitle.setVisibility(View.VISIBLE);
            } else {
                tvSubtitle.setVisibility(View.GONE);
            }
        }

        adapter = new StreamListAdapter(activity);
        rvStreams.setLayoutManager(new LinearLayoutManager(activity));
        rvStreams.setAdapter(adapter);
        rvStreams.setItemAnimator(null);

        btnClose.setOnClickListener(v -> {
            performLightHaptic(v);
            dismiss();
        });
        btnRefresh.setOnClickListener(v -> {
            performLightHaptic(v);
            startFetchStreams();
        });
        int primaryColor = resolvePrimaryColor(activity);
        UiPolish.attachSpringTouch(btnClose);
        UiPolish.attachSpringTouch(btnRefresh);
        UiPolish.attachFocusRing(btnClose, primaryColor, 20f);
        UiPolish.attachFocusRing(btnRefresh, primaryColor, 20f);
        UiPolish.enableTabularNums(tvStatus);

        chipAll.setOnClickListener(v -> {
            performLightHaptic(v);
            selectFilter(StremioModels.StreamFilter.ALL);
        });
        chip4k.setOnClickListener(v -> {
            performLightHaptic(v);
            selectFilter(StremioModels.StreamFilter.UHD_4K);
        });
        chip1080p.setOnClickListener(v -> {
            performLightHaptic(v);
            selectFilter(StremioModels.StreamFilter.FHD_1080P);
        });
        chipDebrid.setOnClickListener(v -> {
            performLightHaptic(v);
            selectFilter(StremioModels.StreamFilter.DEBRID_DIRECT);
        });
        chipSeeders.setOnClickListener(v -> {
            performLightHaptic(v);
            selectFilter(StremioModels.StreamFilter.MOST_SEEDERS);
        });
        UiPolish.attachSpringTouch(chipAll);
        UiPolish.attachSpringTouch(chip4k);
        UiPolish.attachSpringTouch(chip1080p);
        UiPolish.attachSpringTouch(chipDebrid);
        UiPolish.attachSpringTouch(chipSeeders);
        UiPolish.attachFocusRing(chipAll, primaryColor, 18f);
        UiPolish.attachFocusRing(chip4k, primaryColor, 18f);
        UiPolish.attachFocusRing(chip1080p, primaryColor, 18f);
        UiPolish.attachFocusRing(chipDebrid, primaryColor, 18f);
        UiPolish.attachFocusRing(chipSeeders, primaryColor, 18f);

        if (btnOpenAddons != null) {
            UiPolish.attachSpringTouch(btnOpenAddons);
            UiPolish.attachFocusRing(btnOpenAddons, primaryColor, 20f);
            btnOpenAddons.setOnClickListener(v -> {
                performLightHaptic(v);
                Activity act = host.hostActivity();
                if (!host.isHostAlive() || act.isFinishing() || act.isDestroyed()) return;
                StremioAddonsDialog.show(act, () -> {
                    if (isAliveAndShowing()) {
                        startFetchStreams();
                    }
                });
            });
        }
    }

    private void selectFilter(@NonNull StremioModels.StreamFilter filter) {
        if (filter == activeFilter) return;
        activeFilter = filter;
        renderState();
    }

    private void startFetchStreams() {
        Activity activity = host.hostActivity();
        if (!host.isHostAlive() || activity.isFinishing() || activity.isDestroyed()) return;

        final int gen = fetchGen.incrementAndGet();
        final String type = host.targetType();
        final String targetId = host.targetId();
        final Context appCtx = activity.getApplicationContext();

        List<StremioModels.AddonManifest> enabledAddons = StremioStore.get(appCtx).getEnabledAddons();
        int eligible = 0;
        for (StremioModels.AddonManifest a : enabledAddons) {
            if (a != null && a.enabled && !a.baseUrl.isEmpty()
                    && a.supportsResource("stream", type, targetId)) {
                eligible++;
            }
        }

        allStreams.clear();
        completedAddons = 0;
        totalAddons = eligible;
        noStreamAddonsInstalled = (eligible == 0);
        loading = (eligible > 0);
        renderState();

        if (eligible == 0) {
            return;
        }

        FETCH_EXECUTOR.execute(() -> {
            List<StremioModels.StreamItem> finalStreams = StremioClient.fetchStreamsFromAddons(
                    enabledAddons,
                    type,
                    targetId,
                    (addon, streams, error, completed, total) -> mainHandler.post(() -> {
                        if (gen != fetchGen.get() || !isAliveAndShowing()) return;
                        completedAddons = completed;
                        totalAddons = Math.max(totalAddons, total);
                        if (!streams.isEmpty()) {
                            allStreams.addAll(streams);
                        }
                        renderState();
                    }));

            mainHandler.post(() -> {
                if (gen != fetchGen.get() || !isAliveAndShowing()) return;
                loading = false;
                completedAddons = totalAddons;
                allStreams.clear();
                allStreams.addAll(finalStreams);
                renderState();
            });
        });
    }

    // =========================================================================
    // Rendering Chips, Status & Stream Rows
    // =========================================================================

    private void renderState() {
        if (dismissed || !host.isHostAlive() || dialog == null) return;
        Activity activity = host.hostActivity();

        FilterCounts counts = countByFilter(allStreams);
        updateChipUi(activity, chipAll,
                formatChipLabel(activity.getString(R.string.stremio_stream_filter_all), counts.allCount),
                activeFilter == StremioModels.StreamFilter.ALL);
        updateChipUi(activity, chip4k,
                formatChipLabel(activity.getString(R.string.stremio_stream_filter_4k), counts.uhd4kCount),
                activeFilter == StremioModels.StreamFilter.UHD_4K);
        updateChipUi(activity, chip1080p,
                formatChipLabel(activity.getString(R.string.stremio_stream_filter_1080p), counts.fhd1080Count),
                activeFilter == StremioModels.StreamFilter.FHD_1080P);
        updateChipUi(activity, chipDebrid,
                formatChipLabel(activity.getString(R.string.stremio_stream_filter_debrid), counts.debridCount),
                activeFilter == StremioModels.StreamFilter.DEBRID_DIRECT);
        updateChipUi(activity, chipSeeders,
                activity.getString(R.string.stremio_stream_filter_seeders),
                activeFilter == StremioModels.StreamFilter.MOST_SEEDERS);

        List<StremioModels.StreamItem> visible = filterStreams(allStreams, activeFilter);

        if (pbLoading != null) {
            pbLoading.setVisibility(loading ? View.VISIBLE : View.GONE);
        }
        if (tvStatus != null) {
            if (loading) {
                if (totalAddons > 0) {
                    tvStatus.setText(activity.getString(R.string.stremio_streams_loading_progress,
                            completedAddons, totalAddons, allStreams.size()));
                } else {
                    tvStatus.setText(R.string.stremio_streams_loading_initial);
                }
            } else if (noStreamAddonsInstalled) {
                tvStatus.setText(R.string.stremio_streams_empty_no_addons);
            } else if (activeFilter != StremioModels.StreamFilter.ALL
                    && activeFilter != StremioModels.StreamFilter.MOST_SEEDERS) {
                tvStatus.setText(activity.getString(R.string.stremio_streams_filtered_count,
                        visible.size(), allStreams.size()));
            } else {
                tvStatus.setText(activity.getString(R.string.stremio_streams_found_count, allStreams.size()));
            }
        }

        adapter.setItems(visible,
                host.activeStreamUrl(),
                host.activeInfoHash(),
                host.activeFileIdx(),
                host.activeStreamName());

        boolean showEmpty = visible.isEmpty() && !loading;
        if (layoutEmpty != null) {
            layoutEmpty.setVisibility(showEmpty ? View.VISIBLE : View.GONE);
        }
        if (rvStreams != null) {
            rvStreams.setVisibility(showEmpty ? View.GONE : View.VISIBLE);
        }
        if (showEmpty && tvEmptyTitle != null && tvEmptyHint != null) {
            if (noStreamAddonsInstalled) {
                tvEmptyTitle.setText(R.string.stremio_streams_empty_no_addons);
                tvEmptyHint.setText(R.string.stremio_streams_empty_hint);
            } else {
                tvEmptyTitle.setText(R.string.stremio_streams_empty_title);
                tvEmptyHint.setText(R.string.stremio_streams_empty_hint);
            }
        }
    }

    private void updateChipUi(@NonNull Activity activity,
                              @Nullable TextView chip,
                              @NonNull String label,
                              boolean selected) {
        if (chip == null) return;
        chip.setText(label);
        if (selected) {
            int primary = resolvePrimaryColor(activity);
            chip.setBackgroundResource(R.drawable.bg_hold_indicator);
            chip.setTextColor(primary);
        } else {
            chip.setBackgroundResource(R.drawable.bg_glass_pill);
            chip.setTextColor(ContextCompat.getColor(activity, R.color.text_secondary));
        }
    }

    // =========================================================================
    // RecyclerView Adapter (Programmatic Cinema Dark Glass Rows)
    // =========================================================================

    private final class StreamListAdapter extends RecyclerView.Adapter<StreamListAdapter.StreamVH> {
        private final Activity activity;
        private List<StremioModels.StreamItem> items = Collections.emptyList();
        @Nullable private String activeUrl;
        @Nullable private String activeHash;
        private int activeFileIdx = -1;
        @Nullable private String activeStreamName;

        StreamListAdapter(@NonNull Activity activity) {
            this.activity = activity;
        }

        void setItems(@NonNull List<StremioModels.StreamItem> next,
                      @Nullable String activeUrl,
                      @Nullable String activeHash,
                      int activeFileIdx,
                      @Nullable String activeStreamName) {
            this.items = new ArrayList<>(next);
            this.activeUrl = activeUrl;
            this.activeHash = activeHash;
            this.activeFileIdx = activeFileIdx;
            this.activeStreamName = activeStreamName;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public StreamVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            float d = activity.getResources().getDisplayMetrics().density;
            int padH = Math.round(12 * d);
            int padV = Math.round(10 * d);

            LinearLayout card = new LinearLayout(activity);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Math.round(4 * d);
            lp.bottomMargin = Math.round(4 * d);
            card.setLayoutParams(lp);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(padH, padV, padH, padV);
            card.setClickable(true);
            card.setFocusable(true);
            card.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);

            // Top Badges Row
            LinearLayout badgeRow = new LinearLayout(activity);
            badgeRow.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            badgeRow.setOrientation(LinearLayout.HORIZONTAL);
            badgeRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView tvQuality = makePill(activity, 10.5f, true);
            TextView tvType = makePill(activity, 10f, true);
            TextView tvSeeders = makePill(activity, 10f, true);
            TextView tvSize = makePill(activity, 10f, false);

            TextView tvAddon = new TextView(activity);
            LinearLayout.LayoutParams addonLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tvAddon.setLayoutParams(addonLp);
            tvAddon.setSingleLine(true);
            tvAddon.setEllipsize(TextUtils.TruncateAt.END);
            tvAddon.setGravity(Gravity.END);
            tvAddon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            tvAddon.setTextColor(ContextCompat.getColor(activity, R.color.text_tertiary));

            badgeRow.addView(tvQuality);
            badgeRow.addView(tvType);
            badgeRow.addView(tvSeeders);
            badgeRow.addView(tvSize);
            badgeRow.addView(tvAddon);
            card.addView(badgeRow);

            // Title + Active Pill Row
            LinearLayout titleRow = new LinearLayout(activity);
            LinearLayout.LayoutParams titleRowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            titleRowLp.topMargin = Math.round(5 * d);
            titleRow.setLayoutParams(titleRowLp);
            titleRow.setOrientation(LinearLayout.HORIZONTAL);
            titleRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView tvTitle = new TextView(activity);
            tvTitle.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tvTitle.setMaxLines(2);
            tvTitle.setEllipsize(TextUtils.TruncateAt.END);
            tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            tvTitle.setTypeface(null, Typeface.BOLD);
            tvTitle.setTextColor(ContextCompat.getColor(activity, R.color.text));

            TextView tvActiveBadge = makePill(activity, 10f, true);
            tvActiveBadge.setText(R.string.stremio_streams_active_badge);

            titleRow.addView(tvTitle);
            titleRow.addView(tvActiveBadge);
            card.addView(titleRow);

            // Subtitle / Release Details
            TextView tvDesc = new TextView(activity);
            LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            descLp.topMargin = Math.round(3 * d);
            tvDesc.setLayoutParams(descLp);
            tvDesc.setMaxLines(3);
            tvDesc.setEllipsize(TextUtils.TruncateAt.END);
            tvDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            tvDesc.setTextColor(ContextCompat.getColor(activity, R.color.text_secondary));
            card.addView(tvDesc);

            return new StreamVH(card, tvQuality, tvType, tvSeeders, tvSize, tvAddon, tvTitle, tvActiveBadge, tvDesc);
        }

        @Override
        public void onBindViewHolder(@NonNull StreamVH h, int position) {
            StremioModels.StreamItem stream = items.get(position);
            boolean active = isStreamActive(stream, activeUrl, activeHash, activeFileIdx, activeStreamName);
            int primary = resolvePrimaryColor(activity);
            int onPrimary = UiPolish.resolveThemeColor(activity,
                    com.google.android.material.R.attr.colorOnPrimary, Color.WHITE);
            int surfaceContainer = UiPolish.resolveThemeColor(activity,
                    com.google.android.material.R.attr.colorSurfaceContainer,
                    ContextCompat.getColor(activity, R.color.surface_2));
            int surfaceHigh = UiPolish.resolveThemeColor(activity,
                    com.google.android.material.R.attr.colorSurfaceContainerHigh,
                    surfaceContainer);
            int outlineColor = UiPolish.resolveThemeColor(activity,
                    com.google.android.material.R.attr.colorOutlineVariant,
                    ContextCompat.getColor(activity, R.color.glass_stroke));
            int okBg = ContextCompat.getColor(activity, R.color.status_ok_bg);
            int okText = ContextCompat.getColor(activity, R.color.status_ok_text);
            int warnBg = ContextCompat.getColor(activity, R.color.status_auth_bg);
            int warnText = ContextCompat.getColor(activity, R.color.status_auth_text);
            int infoBg = ContextCompat.getColor(activity, R.color.info_bg);
            int infoText = ContextCompat.getColor(activity, R.color.info_text);

            // Card container styling with ripple + D-Pad focus highlight
            GradientDrawable cardBg = new GradientDrawable();
            cardBg.setShape(GradientDrawable.RECTANGLE);
            cardBg.setCornerRadius(dpToPx(activity, 12));
            if (active) {
                cardBg.setColor(withAlpha(primary, 36));
                cardBg.setStroke(dpToPx(activity, 1), primary);
            } else {
                cardBg.setColor(withAlpha(surfaceContainer, 0xD8));
                cardBg.setStroke(dpToPx(activity, 1), outlineColor);
            }
            RippleDrawable cardRipple = new RippleDrawable(
                    ColorStateList.valueOf(withAlpha(primary, 48)),
                    cardBg,
                    null);
            h.itemView.setBackground(cardRipple);
            h.itemView.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) {
                    GradientDrawable focusBg = new GradientDrawable();
                    focusBg.setShape(GradientDrawable.RECTANGLE);
                    focusBg.setCornerRadius(dpToPx(activity, 12));
                    focusBg.setColor(withAlpha(primary, 52));
                    focusBg.setStroke(dpToPx(activity, 2), primary);
                    v.setBackground(focusBg);
                } else {
                    v.setBackground(cardRipple);
                }
            });

            // Quality badge
            String quality = stream.extractQualityBadge();
            if (!quality.isEmpty()) {
                h.tvQuality.setText(quality);
                stylePill(activity, h.tvQuality, withAlpha(primary, 38), withAlpha(primary, 130), primary);
                h.tvQuality.setVisibility(View.VISIBLE);
            } else {
                h.tvQuality.setVisibility(View.GONE);
            }

            // Source type badge
            String typeLabel = formatSourceTypeBadge(stream);
            h.tvType.setText(typeLabel);
            if (stream.isDirectPlayable()) {
                stylePill(activity, h.tvType, okBg, withAlpha(okText, 110), okText);
            } else if (stream.isTorrent()) {
                stylePill(activity, h.tvType, warnBg, withAlpha(warnText, 110), warnText);
            } else {
                stylePill(activity, h.tvType, surfaceHigh, outlineColor,
                        ContextCompat.getColor(activity, R.color.text_secondary));
            }
            h.tvType.setVisibility(View.VISIBLE);

            // Seeders badge
            int seeders = stream.extractSeeders();
            if (seeders > 0) {
                h.tvSeeders.setText("↑ " + seeders);
                stylePill(activity, h.tvSeeders, infoBg, withAlpha(infoText, 110), infoText);
                h.tvSeeders.setVisibility(View.VISIBLE);
            } else {
                h.tvSeeders.setVisibility(View.GONE);
            }

            // File size badge
            String sizeStr = stream.formatFileSize();
            if (!sizeStr.isEmpty()) {
                h.tvSize.setText(sizeStr);
                stylePill(activity, h.tvSize, surfaceHigh, outlineColor,
                        ContextCompat.getColor(activity, R.color.text_secondary));
                h.tvSize.setVisibility(View.VISIBLE);
            } else {
                h.tvSize.setVisibility(View.GONE);
            }

            // Addon name
            h.tvAddon.setText(stream.addonName);

            // Title + Active pill
            h.tvTitle.setText(stream.displayTitle());
            if (active) {
                stylePill(activity, h.tvActiveBadge, primary, primary, onPrimary);
                h.tvActiveBadge.setVisibility(View.VISIBLE);
            } else {
                h.tvActiveBadge.setVisibility(View.GONE);
            }

            // Subtitle
            String sub = stream.displaySubtitle();
            if (!sub.isEmpty() && !sub.equals(stream.displayTitle())) {
                h.tvDesc.setText(sub);
                h.tvDesc.setVisibility(View.VISIBLE);
            } else {
                h.tvDesc.setVisibility(View.GONE);
            }

            h.itemView.setOnClickListener(v -> {
                performLightHaptic(v);
                dismiss();
                host.onStreamSelected(stream);
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class StreamVH extends RecyclerView.ViewHolder {
            final TextView tvQuality;
            final TextView tvType;
            final TextView tvSeeders;
            final TextView tvSize;
            final TextView tvAddon;
            final TextView tvTitle;
            final TextView tvActiveBadge;
            final TextView tvDesc;

            StreamVH(@NonNull View itemView,
                     @NonNull TextView tvQuality,
                     @NonNull TextView tvType,
                     @NonNull TextView tvSeeders,
                     @NonNull TextView tvSize,
                     @NonNull TextView tvAddon,
                     @NonNull TextView tvTitle,
                     @NonNull TextView tvActiveBadge,
                     @NonNull TextView tvDesc) {
                super(itemView);
                this.tvQuality = tvQuality;
                this.tvType = tvType;
                this.tvSeeders = tvSeeders;
                this.tvSize = tvSize;
                this.tvAddon = tvAddon;
                this.tvTitle = tvTitle;
                this.tvActiveBadge = tvActiveBadge;
                this.tvDesc = tvDesc;
                UiPolish.attachSpringTouch(itemView);
                UiPolish.enableTabularNums(tvQuality, tvSeeders, tvSize);
            }
        }
    }

    // =========================================================================
    // Styling Helpers
    // =========================================================================

    @NonNull
    private static TextView makePill(@NonNull Context ctx, float sp, boolean bold) {
        TextView tv = new TextView(ctx);
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(Math.round(5 * d));
        tv.setLayoutParams(lp);
        tv.setPadding(Math.round(7 * d), Math.round(2 * d), Math.round(7 * d), Math.round(2 * d));
        tv.setSingleLine(true);
        tv.setLetterSpacing(0f);
        tv.setIncludeFontPadding(false);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) {
            tv.setTypeface(null, Typeface.BOLD);
        }
        return tv;
    }

    private static void stylePill(@NonNull Context ctx,
                                  @NonNull TextView pill,
                                  int fillColor,
                                  int strokeColor,
                                  int textColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setCornerRadius(dpToPx(ctx, 8));
        gd.setColor(fillColor);
        gd.setStroke(Math.max(1, dpToPx(ctx, 1)), strokeColor);
        pill.setBackground(gd);
        pill.setTextColor(textColor);
    }

    private static int resolvePrimaryColor(@NonNull Context ctx) {
        TypedValue tv = new TypedValue();
        if (ctx.getTheme().resolveAttribute(com.google.android.material.R.attr.colorPrimary, tv, true)) {
            return tv.data;
        }
        return ContextCompat.getColor(ctx, R.color.accent);
    }

    private static int withAlpha(int color, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0x00FFFFFF);
    }

    private static int dpToPx(@NonNull Context ctx, int dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    private static void performLightHaptic(@Nullable View v) {
        StremioAdapters.performLightHaptic(v);
    }
}
