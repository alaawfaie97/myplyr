package com.myplyr.mobile;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import com.myplyr.mobile.i18n.T;

/**
 * Stremio-style unified in-player subtitle selector panel for {@link PlayerActivity}.
 *
 * <p>Renders as a translucent dark cinema BottomSheet in portrait and a right/end-anchored
 * side sheet in landscape & Android TV without leaving the video. Combines:
 * <ol>
 *     <li>Off (إيقاف الترجمة)</li>
 *     <li>Internal / Embedded ExoPlayer text tracks (الترجمات الداخلية)</li>
 *     <li>Stremio addon subtitles + inline stream subtitles (ترجمات إضافات Stremio)
 *         with instant Arabic / English / All filtering and 1-tap download & apply</li>
 *     <li>Quick Tools footer preserving Sync, DeepSeek AI, Styling, Local File,
 *         OpenSubtitles API, and Stremio Addons Manager</li>
 * </ol>
 */
@UnstableApi
public final class StremioSubtitleSheet {

    public static final String FILTER_AR = "ar";
    public static final String FILTER_EN = "en";
    public static final String FILTER_ALL = "all";

    private static final Pattern LANG_ONLY_PATTERN = Pattern.compile(
            "(?i)^(?:ar|ara|arb|arabic|en|eng|english|fr|fra|fre|french|es|spa|spanish|de|deu|ger|german|"
                    + "tr|tur|turkish|it|ita|italian|pt|por|portuguese|ru|rus|russian|ko|kor|korean|"
                    + "ja|jpn|japanese|zh|chi|zho|chinese|fa|per|fas|persian|hi|hin|hindi|"
                    + "عربي|العربية|انجليزي|إنجليزي|الإنجليزية|فرنسي|الفرنسية|تركي|التركية|"
                    + "sub|subs|subtitle|subtitles|default|forced|sdh|hi|cc|full)$"
    );

    // =========================================================================
    // Pure Data Models (JVM-Testable)
    // =========================================================================

    /** Represents one embedded ExoPlayer text track inside the current media container. */
    public static final class EmbeddedTrackItem {
        public final int groupIndex;
        public final int trackIndex;
        public final int streamOrdinal;
        @NonNull public final String label;
        @NonNull public final String rawLang;
        @NonNull public final String langCode;
        public final boolean selected;
        public final boolean isBitmap;
        @Nullable public final Tracks.Group mediaGroup;

        public EmbeddedTrackItem(int groupIndex,
                                 int trackIndex,
                                 int streamOrdinal,
                                 @Nullable String label,
                                 @Nullable String rawLang,
                                 boolean selected,
                                 boolean isBitmap,
                                 @Nullable Tracks.Group mediaGroup) {
            this.groupIndex = groupIndex;
            this.trackIndex = trackIndex;
            this.streamOrdinal = streamOrdinal;
            this.label = label != null ? label.trim() : "";
            this.rawLang = rawLang != null ? rawLang.trim() : "";
            this.langCode = StremioModels.StremioSubtitle.normalizeLanguageCode(this.rawLang);
            this.selected = selected;
            this.isBitmap = isBitmap;
            this.mediaGroup = mediaGroup;
        }
    }

    /** Pairs a Stremio addon/inline subtitle with its stable 1-based rank within its language. */
    public static final class NumberedSubtitle {
        @NonNull public final StremioModels.StremioSubtitle subtitle;
        public final int languageRank;

        public NumberedSubtitle(@NonNull StremioModels.StremioSubtitle subtitle, int languageRank) {
            this.subtitle = subtitle;
            this.languageRank = Math.max(1, languageRank);
        }

        @NonNull
        public String badgeText() {
            return "#" + languageRank;
        }
    }

    /** Count breakdown for the language filter chips. */
    public static final class LanguageCounts {
        public final int arabicCount;
        public final int englishCount;
        public final int totalCount;

        public LanguageCounts(int arabicCount, int englishCount, int totalCount) {
            this.arabicCount = Math.max(0, arabicCount);
            this.englishCount = Math.max(0, englishCount);
            this.totalCount = Math.max(0, totalCount);
        }
    }

    /** Per-media cached Stremio resolution + subtitle list inside the active PlayerActivity session. */
    public static final class SessionCacheEntry {
        @NonNull public final String cacheKey;
        @Nullable public final StremioImdbResolver.ResolvedTarget resolvedTarget;
        @NonNull public final List<StremioModels.StremioSubtitle> subtitles;
        public final boolean addonsFetched;
        @Nullable public final String errorMessage;

        public SessionCacheEntry(@NonNull String cacheKey,
                                 @Nullable StremioImdbResolver.ResolvedTarget resolvedTarget,
                                 @Nullable List<StremioModels.StremioSubtitle> subtitles,
                                 boolean addonsFetched,
                                 @Nullable String errorMessage) {
            this.cacheKey = cacheKey;
            this.resolvedTarget = resolvedTarget;
            this.subtitles = subtitles != null
                    ? Collections.unmodifiableList(new ArrayList<>(subtitles))
                    : Collections.emptyList();
            this.addonsFetched = addonsFetched;
            this.errorMessage = errorMessage;
        }
    }

    /** Snapshot of the player's current subtitle state passed into the sheet. */
    public static final class PlayerSubtitleState {
        public final boolean subtitlesDisabled;
        public final boolean liveAiEnabled;
        public final boolean hasExternalSubtitle;
        public final boolean externalTrackSelected;
        public final boolean canTranslateExternalWithAi;
        public final boolean canExtractEmbeddedWithAi;
        public final int bestEmbeddedStreamIndex;
        @NonNull public final String bestEmbeddedLabel;
        @Nullable public final String activeExternalName;
        @Nullable public final String activeStremioSubUrl;
        @NonNull public final List<EmbeddedTrackItem> embeddedTracks;

        public PlayerSubtitleState(boolean subtitlesDisabled,
                                   boolean liveAiEnabled,
                                   boolean hasExternalSubtitle,
                                   boolean externalTrackSelected,
                                   boolean canTranslateExternalWithAi,
                                   boolean canExtractEmbeddedWithAi,
                                   int bestEmbeddedStreamIndex,
                                   @Nullable String bestEmbeddedLabel,
                                   @Nullable String activeExternalName,
                                   @Nullable String activeStremioSubUrl,
                                   @Nullable List<EmbeddedTrackItem> embeddedTracks) {
            this.subtitlesDisabled = subtitlesDisabled;
            this.liveAiEnabled = liveAiEnabled;
            this.hasExternalSubtitle = hasExternalSubtitle;
            this.externalTrackSelected = externalTrackSelected;
            this.canTranslateExternalWithAi = canTranslateExternalWithAi;
            this.canExtractEmbeddedWithAi = canExtractEmbeddedWithAi;
            this.bestEmbeddedStreamIndex = bestEmbeddedStreamIndex;
            this.bestEmbeddedLabel = bestEmbeddedLabel != null ? bestEmbeddedLabel : "";
            this.activeExternalName = activeExternalName;
            this.activeStremioSubUrl = activeStremioSubUrl;
            this.embeddedTracks = embeddedTracks != null
                    ? Collections.unmodifiableList(new ArrayList<>(embeddedTracks))
                    : Collections.emptyList();
        }
    }

    /** Bridge contract between {@link StremioSubtitleSheet} and {@link PlayerActivity}. */
    public interface Host {
        boolean isHostAlive();

        @NonNull
        Activity hostActivity();

        long entryId();

        @NonNull
        String currentRawTitle();

        @Nullable
        String currentSeriesName();

        int currentSeason();

        int currentEpisode();

        @Nullable
        String currentStremioType();

        @NonNull
        PlayerSubtitleState readSubtitleState();

        @Nullable
        SessionCacheEntry currentSessionCache();

        boolean isPrefetchInFlight();

        void requestRefreshStremioSubtitles(boolean forceRefresh, @Nullable Runnable onStateUpdated);

        void onManualTargetSelected(@NonNull StremioImdbResolver.ResolvedTarget target,
                                    @Nullable Runnable onStateUpdated);

        void onDisableSubtitles();

        void onSelectEmbeddedTrack(@NonNull EmbeddedTrackItem track);

        void onApplyStremioSubtitle(@NonNull File downloadedFile,
                                    @NonNull StremioModels.StremioSubtitle subtitle,
                                    @NonNull String displayName);

        void onOpenSyncBar();

        void onOpenSubtitleStyling();

        void onOpenLocalFilePicker();

        void onOpenOpenSubtitlesApiSearch();

        void onTranslateExternalSubtitleWithAi();

        void onToggleLiveAiTranslation();

        void onExtractAndTranslateEmbedded(int streamOrdinal, @NonNull String trackLabel);

        void onSheetDismissed();
    }

    // =========================================================================
    // Pure-Java Static Helpers (Tested by StremioSubtitleSheetTest)
    // =========================================================================

    /** Counts Arabic, English, and total Stremio subtitles. */
    @NonNull
    public static LanguageCounts countByLanguage(@Nullable List<StremioModels.StremioSubtitle> subs) {
        if (subs == null || subs.isEmpty()) {
            return new LanguageCounts(0, 0, 0);
        }
        int ar = 0;
        int en = 0;
        int total = 0;
        for (StremioModels.StremioSubtitle sub : subs) {
            if (sub == null || sub.url.isEmpty()) continue;
            total++;
            if (sub.isArabic()) {
                ar++;
            } else if (sub.isEnglish()) {
                en++;
            }
        }
        return new LanguageCounts(ar, en, total);
    }

    /**
     * Picks the default language chip:
     * - Arabic when Arabic subtitles exist (unless user explicitly preferred English or All)
     * - Fallback to All when preferred language has 0 matches.
     */
    @NonNull
    public static String chooseDefaultFilter(@Nullable List<StremioModels.StremioSubtitle> subs,
                                             @Nullable String preferredLang) {
        LanguageCounts counts = countByLanguage(subs);
        String pref = preferredLang != null ? preferredLang.trim().toLowerCase(Locale.ROOT) : FILTER_AR;
        if (FILTER_ALL.equals(pref)) {
            return FILTER_ALL;
        }
        if (FILTER_EN.equals(pref) || "eng".equals(pref)) {
            return counts.englishCount > 0 ? FILTER_EN : (counts.arabicCount > 0 ? FILTER_AR : FILTER_ALL);
        }
        return counts.arabicCount > 0 ? FILTER_AR : FILTER_ALL;
    }

    /**
     * Assigns stable 1-based numbering per normalized language across the entire list
     * (e.g. Arabic #1, #2...; English #1, #2...) and filters by the active chip.
     */
    @NonNull
    public static List<NumberedSubtitle> filterAndNumberSubtitles(
            @Nullable List<StremioModels.StremioSubtitle> subs,
            @Nullable String filter) {
        if (subs == null || subs.isEmpty()) {
            return Collections.emptyList();
        }
        String f = filter != null ? filter.trim().toLowerCase(Locale.ROOT) : FILTER_ALL;
        Map<String, Integer> langCounters = new HashMap<>();
        List<NumberedSubtitle> out = new ArrayList<>();
        for (StremioModels.StremioSubtitle sub : subs) {
            if (sub == null || sub.url.isEmpty()) continue;
            String code = sub.normalizedLangCode();
            if (code.isEmpty()) code = "und";
            Integer prev = langCounters.get(code);
            int rank = (prev != null ? prev : 0) + 1;
            langCounters.put(code, rank);

            if (FILTER_AR.equals(f)) {
                if (!sub.isArabic()) continue;
            } else if (FILTER_EN.equals(f)) {
                if (!sub.isEnglish()) continue;
            }
            out.add(new NumberedSubtitle(sub, rank));
        }
        return out;
    }

    /** Returns true when Off row should show the active checkmark. */
    public static boolean isOffActive(boolean subtitlesDisabled,
                                      boolean liveAiEnabled,
                                      boolean hasActiveEmbedded,
                                      boolean hasActiveExternal) {
        if (liveAiEnabled) return false;
        if (subtitlesDisabled) return true;
        return !hasActiveEmbedded && !hasActiveExternal;
    }

    /** Returns true when a specific Stremio addon/inline subtitle row is the currently active subtitle. */
    public static boolean isStremioSubtitleActive(@Nullable StremioModels.StremioSubtitle candidate,
                                                  @Nullable String activeStremioSubUrl,
                                                  boolean subtitlesDisabled,
                                                  boolean externalTrackSelected) {
        if (subtitlesDisabled || !externalTrackSelected || candidate == null || candidate.url.isEmpty()) {
            return false;
        }
        if (activeStremioSubUrl == null || activeStremioSubUrl.trim().isEmpty()) {
            return false;
        }
        return candidate.url.trim().equals(activeStremioSubUrl.trim());
    }

    /** Returns true when an embedded ExoPlayer track row should show the active checkmark. */
    public static boolean isEmbeddedTrackActive(@Nullable EmbeddedTrackItem track,
                                                boolean subtitlesDisabled,
                                                boolean externalTrackSelected) {
        return !subtitlesDisabled && !externalTrackSelected && track != null && track.selected;
    }

    /** Checks whether the active external subtitle URL matches any entry in the Stremio list. */
    public static boolean matchesAnyStremioSubtitle(@Nullable List<StremioModels.StremioSubtitle> subs,
                                                    @Nullable String activeStremioSubUrl) {
        if (subs == null || subs.isEmpty() || activeStremioSubUrl == null || activeStremioSubUrl.trim().isEmpty()) {
            return false;
        }
        String target = activeStremioSubUrl.trim();
        for (StremioModels.StremioSubtitle s : subs) {
            if (s != null && target.equals(s.url.trim())) {
                return true;
            }
        }
        return false;
    }

    /** Primary display label for a Stremio subtitle row (Arabic language name with fallback). */
    @NonNull
    public static String formatSubtitleTitle(@NonNull StremioModels.StremioSubtitle sub) {
        String langAr = sub.displayLanguageArabic();
        if (!langAr.isEmpty() && !"غير محدد".equals(langAr)) {
            return langAr;
        }
        if (!sub.label.isEmpty()) {
            return sub.label;
        }
        return T.tr("ترجمة", "Subtitle");
    }

    /** Source pill text (e.g. "OpenSubtitles v3" or "مرفق بالبث"). */
    @NonNull
    public static String formatSubtitleSourcePill(@NonNull StremioModels.StremioSubtitle sub,
                                                  @NonNull String inlineFallback) {
        if (!sub.addonName.isEmpty()) {
            return sub.addonName;
        }
        if (sub.isInline) {
            return inlineFallback;
        }
        if (!sub.addonId.isEmpty()) {
            return sub.addonId;
        }
        return "Stremio";
    }

    /** Optional secondary detail line (cleaned label + format hint like SRT/ASS/VTT). */
    @NonNull
    public static String formatSubtitleDetail(@NonNull StremioModels.StremioSubtitle sub) {
        String formatHint = extractFormatHint(sub.url, sub.label);
        String cleanLabel = cleanSubtitleLabel(sub.label);
        if (!cleanLabel.isEmpty() && !formatHint.isEmpty()) {
            if (cleanLabel.toUpperCase(Locale.ROOT).contains(formatHint)) {
                return cleanLabel;
            }
            return formatHint + " · " + cleanLabel;
        }
        if (!cleanLabel.isEmpty()) {
            return cleanLabel;
        }
        return formatHint;
    }

    /** Extracts a short subtitle format tag (ASS / VTT / SRT) from URL or filename label. */
    @NonNull
    public static String extractFormatHint(@Nullable String url, @Nullable String label) {
        String[] candidates = new String[]{label, stripQueryAndFragment(url)};
        for (String c : candidates) {
            if (c == null || c.trim().isEmpty()) continue;
            String lower = c.trim().toLowerCase(Locale.ROOT);
            if (lower.endsWith(".ass") || lower.endsWith(".ssa")) return "ASS";
            if (lower.endsWith(".vtt") || lower.endsWith(".webvtt")) return "VTT";
            if (lower.endsWith(".srt")) return "SRT";
        }
        return "";
    }

    /** Filters out redundant labels that only repeat the language name. */
    @NonNull
    public static String cleanSubtitleLabel(@Nullable String label) {
        if (label == null) return "";
        String t = label.trim();
        if (t.isEmpty()) return "";
        if (LANG_ONLY_PATTERN.matcher(t).matches()) return "";
        return t;
    }

    /** Builds a clean Arabic display name saved in SavedSubtitleStore and shown in toasts. */
    @NonNull
    public static String formatSavedDisplayName(@NonNull StremioModels.StremioSubtitle sub,
                                                int languageRank,
                                                @NonNull String inlineFallback) {
        String title = formatSubtitleTitle(sub);
        String source = formatSubtitleSourcePill(sub, inlineFallback);
        int safeRank = Math.max(1, languageRank);
        if (!source.isEmpty()) {
            return title + " #" + safeRank + " · " + source;
        }
        return title + " #" + safeRank;
    }

    /**
     * Computes a stable per-media session cache key so reopening CC in the same PlayerActivity
     * session is 0ms instant while switching episodes or videos gets a fresh entry.
     */
    @NonNull
    public static String computeSessionCacheKey(@Nullable String stremioContentId,
                                                @Nullable String mediaUrl,
                                                @Nullable String displayTitle,
                                                int season,
                                                int episode) {
        if (stremioContentId != null && !stremioContentId.trim().isEmpty()) {
            return "stremio:" + stremioContentId.trim().toLowerCase(Locale.ROOT);
        }
        String normTitle = normalizeKeyTitle(displayTitle);
        if (!normTitle.isEmpty() && season > 0 && episode > 0) {
            return "ep:" + normTitle + ":s" + season + "e" + episode;
        }
        if (mediaUrl != null && !mediaUrl.trim().isEmpty()) {
            return "url:" + mediaUrl.trim();
        }
        if (!normTitle.isEmpty()) {
            return "title:" + normTitle;
        }
        return "";
    }

    /** Formats chip label with count badge, e.g. "العربية (12)" or "العربية". */
    @NonNull
    public static String formatChipLabel(@NonNull String baseLabel, int count) {
        return count > 0 ? (baseLabel + " (" + count + ")") : baseLabel;
    }

    @NonNull
    private static String normalizeKeyTitle(@Nullable String title) {
        if (title == null) return "";
        String s = title.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        return s;
    }

    @NonNull
    private static String stripQueryAndFragment(@Nullable String url) {
        if (url == null) return "";
        int q = url.indexOf('?');
        int h = url.indexOf('#');
        int cut = -1;
        if (q >= 0 && h >= 0) cut = Math.min(q, h);
        else if (q >= 0) cut = q;
        else if (h >= 0) cut = h;
        return cut >= 0 ? url.substring(0, cut) : url;
    }

    // =========================================================================
    // Sheet Instance State
    // =========================================================================

    private static final ExecutorService IO_EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "myplyr-stremio-sub-sheet");
        t.setDaemon(true);
        return t;
    });

    private final Host host;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicInteger downloadGen = new AtomicInteger(0);
    private final AtomicInteger searchGen = new AtomicInteger(0);

    @Nullable private Dialog dialog;
    @Nullable private AlertDialog manualMatchDialog;
    private boolean dismissed = false;
    private boolean isSideSheet = false;

    private TextView tvMatchBadge;
    private ProgressBar pbMatch;
    private TextView chipAr;
    private TextView chipEn;
    private TextView chipAll;
    private TextView btnToolAi;
    private TextView btnToolOpenSubs;
    private RecyclerView rvSubtitles;
    private SubtitleListAdapter adapter;

    @NonNull private String activeFilter = FILTER_AR;
    private boolean userPickedFilter = false;
    @Nullable private String downloadingSubtitleUrl = null;

    public StremioSubtitleSheet(@NonNull Host host) {
        this.host = host;
    }

    public boolean isShowing() {
        return !dismissed && dialog != null && dialog.isShowing();
    }

    public void dismiss() {
        dismissed = true;
        downloadGen.incrementAndGet();
        searchGen.incrementAndGet();
        mainHandler.removeCallbacksAndMessages(null);
        if (manualMatchDialog != null) {
            try {
                if (manualMatchDialog.isShowing()) {
                    manualMatchDialog.dismiss();
                }
            } catch (Throwable ignored) {
            }
            manualMatchDialog = null;
        }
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

        View rootView = LayoutInflater.from(activity).inflate(R.layout.sheet_stremio_subtitles, null);
        View sheetContainer = rootView.findViewById(R.id.stremio_sub_sheet_root);
        View dragHandle = rootView.findViewById(R.id.stremio_sub_drag_handle);
        if (dragHandle != null) {
            dragHandle.setVisibility(isSideSheet ? View.GONE : View.VISIBLE);
        }
        applyTranslucentCinemaBackground(activity, sheetContainer, isSideSheet);

        bindViews(activity, rootView);

        Dialog dlg;
        if (isSideSheet) {
            dlg = buildSideSheetDialog(activity, rootView);
        } else {
            dlg = buildPortraitBottomSheet(activity, rootView);
        }
        this.dialog = dlg;

        dlg.setOnDismissListener(d -> {
            dismissed = true;
            downloadGen.incrementAndGet();
            searchGen.incrementAndGet();
            mainHandler.removeCallbacksAndMessages(null);
            if (manualMatchDialog != null) {
                try {
                    if (manualMatchDialog.isShowing()) manualMatchDialog.dismiss();
                } catch (Throwable ignored) {
                }
                manualMatchDialog = null;
            }
            host.onSheetDismissed();
        });

        // Pick default filter based on any already-cached results
        SessionCacheEntry initialCache = host.currentSessionCache();
        if (initialCache != null && initialCache.addonsFetched) {
            String prefLang = StremioStore.get(activity).getPreferredSubLang();
            activeFilter = chooseDefaultFilter(initialCache.subtitles, prefLang);
        } else {
            activeFilter = FILTER_AR;
        }

        renderState();

        // Trigger load if not cached yet (or attach callback if prefetch already running)
        if (initialCache == null || !initialCache.addonsFetched) {
            host.requestRefreshStremioSubtitles(false, this::onHostDataUpdated);
        }

        // Show while keeping player fullscreen immersive without flashing system bars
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
    }

    /** Called by host when background prefetch/refresh finishes while the sheet is visible. */
    public void onHostDataUpdated() {
        mainHandler.post(() -> {
            if (!isAliveAndShowing()) return;
            SessionCacheEntry cache = host.currentSessionCache();
            if (!userPickedFilter && cache != null && cache.addonsFetched) {
                String prefLang = StremioStore.get(host.hostActivity()).getPreferredSubLang();
                activeFilter = chooseDefaultFilter(cache.subtitles, prefLang);
            }
            renderState();
        });
    }

    private boolean isAliveAndShowing() {
        return !dismissed && host.isHostAlive() && dialog != null && dialog.isShowing();
    }

    // =========================================================================
    // Dialog Builders (Portrait BottomSheet & Landscape/TV Right Side-Sheet)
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
            int maxDpPx = dpToPx(activity, 390);
            int minDpPx = dpToPx(activity, 310);
            int width = Math.max(minDpPx, Math.min(maxDpPx, (int) (dm.widthPixels * 0.46f)));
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
            // Rounded on the inner edge facing the video
            bg.setCornerRadii(new float[]{r, r, r, r, r, r, r, r});
        } else {
            bg.setCornerRadii(new float[]{r, r, r, r, 0f, 0f, 0f, 0f});
        }
        target.setBackground(bg);
    }

    // =========================================================================
    // View Binding & User Interactions
    // =========================================================================

    private void bindViews(@NonNull Activity activity, @NonNull View root) {
        ImageButton btnRefresh = root.findViewById(R.id.btn_stremio_sub_refresh);
        ImageButton btnClose = root.findViewById(R.id.btn_stremio_sub_close);
        View btnChangeMatch = root.findViewById(R.id.btn_stremio_sub_change_match);

        tvMatchBadge = root.findViewById(R.id.tv_stremio_match_badge);
        pbMatch = root.findViewById(R.id.pb_stremio_match);
        chipAr = root.findViewById(R.id.chip_sub_lang_ar);
        chipEn = root.findViewById(R.id.chip_sub_lang_en);
        chipAll = root.findViewById(R.id.chip_sub_lang_all);
        rvSubtitles = root.findViewById(R.id.rv_stremio_subtitles);

        TextView btnToolSync = root.findViewById(R.id.btn_tool_sync);
        btnToolAi = root.findViewById(R.id.btn_tool_ai);
        TextView btnToolStyle = root.findViewById(R.id.btn_tool_style);
        TextView btnToolFile = root.findViewById(R.id.btn_tool_file);
        btnToolOpenSubs = root.findViewById(R.id.btn_tool_opensubs);
        TextView btnToolAddons = root.findViewById(R.id.btn_tool_addons);

        adapter = new SubtitleListAdapter(activity);
        rvSubtitles.setLayoutManager(new LinearLayoutManager(activity));
        rvSubtitles.setAdapter(adapter);
        rvSubtitles.setItemAnimator(null);

        btnClose.setOnClickListener(v -> {
            performLightHaptic(v);
            dismiss();
        });
        btnRefresh.setOnClickListener(v -> {
            performLightHaptic(v);
            userPickedFilter = false;
            downloadingSubtitleUrl = null;
            host.requestRefreshStremioSubtitles(true, this::onHostDataUpdated);
            renderState();
        });
        int primaryColor = resolvePrimaryColor(activity);
        UiPolish.enableTabularNums(tvMatchBadge);
        UiPolish.attachSpringTouch(btnClose);
        UiPolish.attachSpringTouch(btnRefresh);
        UiPolish.attachFocusRing(btnClose, primaryColor, 20f);
        UiPolish.attachFocusRing(btnRefresh, primaryColor, 20f);

        btnChangeMatch.setOnClickListener(v -> {
            performLightHaptic(v);
            showManualMatchDialog();
        });
        UiPolish.attachSpringTouch(btnChangeMatch);
        UiPolish.attachFocusRing(btnChangeMatch, primaryColor, 18f);

        chipAr.setOnClickListener(v -> {
            performLightHaptic(v);
            selectFilter(FILTER_AR);
        });
        chipEn.setOnClickListener(v -> {
            performLightHaptic(v);
            selectFilter(FILTER_EN);
        });
        chipAll.setOnClickListener(v -> {
            performLightHaptic(v);
            selectFilter(FILTER_ALL);
        });
        UiPolish.attachSpringTouch(chipAr);
        UiPolish.attachSpringTouch(chipEn);
        UiPolish.attachSpringTouch(chipAll);
        UiPolish.attachFocusRing(chipAr, primaryColor, 18f);
        UiPolish.attachFocusRing(chipEn, primaryColor, 18f);
        UiPolish.attachFocusRing(chipAll, primaryColor, 18f);

        btnToolSync.setOnClickListener(v -> {
            performLightHaptic(v);
            dismiss();
            host.onOpenSyncBar();
        });
        UiPolish.attachSpringTouch(btnToolSync);
        UiPolish.attachFocusRing(btnToolSync, primaryColor, 18f);

        if (ArabicContent.enabled()) {
            btnToolAi.setVisibility(View.GONE);
            btnToolOpenSubs.setVisibility(View.GONE);
        } else {
            UiPolish.attachSpringTouch(btnToolAi);
            UiPolish.attachSpringTouch(btnToolOpenSubs);
            UiPolish.attachFocusRing(btnToolAi, primaryColor, 18f);
            UiPolish.attachFocusRing(btnToolOpenSubs, primaryColor, 18f);
            btnToolAi.setOnClickListener(v -> {
                performLightHaptic(v);
                handleAiToolClicked();
            });
            btnToolOpenSubs.setOnClickListener(v -> {
                performLightHaptic(v);
                dismiss();
                host.onOpenOpenSubtitlesApiSearch();
            });
        }

        UiPolish.attachSpringTouch(btnToolStyle);
        UiPolish.attachFocusRing(btnToolStyle, primaryColor, 18f);
        btnToolStyle.setOnClickListener(v -> {
            performLightHaptic(v);
            dismiss();
            host.onOpenSubtitleStyling();
        });

        UiPolish.attachSpringTouch(btnToolFile);
        UiPolish.attachFocusRing(btnToolFile, primaryColor, 18f);
        btnToolFile.setOnClickListener(v -> {
            performLightHaptic(v);
            dismiss();
            host.onOpenLocalFilePicker();
        });

        UiPolish.attachSpringTouch(btnToolAddons);
        UiPolish.attachFocusRing(btnToolAddons, primaryColor, 18f);
        btnToolAddons.setOnClickListener(v -> {
            performLightHaptic(v);
            Activity act = host.hostActivity();
            if (!host.isHostAlive() || act.isFinishing() || act.isDestroyed()) return;
            StremioAddonsDialog.show(act, () -> {
                if (!host.isHostAlive()) return;
                userPickedFilter = false;
                host.requestRefreshStremioSubtitles(true, this::onHostDataUpdated);
                if (isAliveAndShowing()) {
                    renderState();
                }
            });
        });
    }

    private void selectFilter(@NonNull String filter) {
        if (filter.equals(activeFilter)) return;
        activeFilter = filter;
        userPickedFilter = true;
        renderState();
    }

    // =========================================================================
    // Rendering Unified List & Chips
    // =========================================================================

    private void renderState() {
        if (dismissed || !host.isHostAlive() || dialog == null) return;
        Activity activity = host.hostActivity();
        PlayerSubtitleState state = host.readSubtitleState();
        SessionCacheEntry cache = host.currentSessionCache();
        boolean loading = host.isPrefetchInFlight() || (cache != null && !cache.addonsFetched);

        // 1. Update resolved match badge
        if (pbMatch != null) {
            pbMatch.setVisibility(loading ? View.VISIBLE : View.GONE);
        }
        if (tvMatchBadge != null) {
            if (cache != null && cache.resolvedTarget != null && !cache.resolvedTarget.displayBadge().isEmpty()) {
                tvMatchBadge.setText(cache.resolvedTarget.displayBadge());
                tvMatchBadge.setTextColor(ContextCompat.getColor(activity, R.color.text));
            } else if (loading) {
                tvMatchBadge.setText(R.string.stremio_sub_match_searching);
                tvMatchBadge.setTextColor(ContextCompat.getColor(activity, R.color.text_secondary));
            } else {
                tvMatchBadge.setText(R.string.stremio_sub_match_none);
                tvMatchBadge.setTextColor(ContextCompat.getColor(activity, R.color.text_tertiary));
            }
        }

        // 2. Update AI button label if Live AI is currently active
        if (btnToolAi != null && btnToolAi.getVisibility() == View.VISIBLE) {
            int primary = resolvePrimaryColor(activity);
            if (state.liveAiEnabled) {
                btnToolAi.setText("✨ " + activity.getString(R.string.stremio_sub_tool_ai_live_stop));
                btnToolAi.setTextColor(primary);
            } else {
                btnToolAi.setText("✨ " + activity.getString(R.string.stremio_sub_tool_ai));
                btnToolAi.setTextColor(ContextCompat.getColor(activity, R.color.text));
            }
        }

        // 3. Language filter chips + counts
        List<StremioModels.StremioSubtitle> allStremioSubs =
                cache != null ? cache.subtitles : Collections.emptyList();
        LanguageCounts counts = countByLanguage(allStremioSubs);
        updateChipUi(activity, chipAr,
                formatChipLabel(activity.getString(R.string.stremio_sub_filter_ar), counts.arabicCount),
                FILTER_AR.equals(activeFilter));
        updateChipUi(activity, chipEn,
                formatChipLabel(activity.getString(R.string.stremio_sub_filter_en), counts.englishCount),
                FILTER_EN.equals(activeFilter));
        updateChipUi(activity, chipAll,
                formatChipLabel(activity.getString(R.string.stremio_sub_filter_all), counts.totalCount),
                FILTER_ALL.equals(activeFilter));

        // 4. Build unified RecyclerView rows
        List<RowItem> rows = new ArrayList<>();

        boolean hasActiveEmbedded = false;
        for (EmbeddedTrackItem emb : state.embeddedTracks) {
            if (isEmbeddedTrackActive(emb, state.subtitlesDisabled, state.externalTrackSelected)) {
                hasActiveEmbedded = true;
                break;
            }
        }
        boolean hasActiveExternal = !state.subtitlesDisabled && state.externalTrackSelected && state.hasExternalSubtitle;
        boolean offActive = isOffActive(state.subtitlesDisabled, state.liveAiEnabled, hasActiveEmbedded, hasActiveExternal);

        // Section 1: Off
        rows.add(RowItem.off(
                activity.getString(R.string.stremio_sub_off_title),
                activity.getString(R.string.stremio_sub_off_desc),
                offActive
        ));

        // Active non-Stremio external subtitle (if local / OpenSubtitles API / AI / sidecar)
        if (hasActiveExternal
                && !matchesAnyStremioSubtitle(allStremioSubs, state.activeStremioSubUrl)
                && state.activeExternalName != null
                && !state.activeExternalName.trim().isEmpty()) {
            rows.add(RowItem.activeExternal(
                    state.activeExternalName.trim(),
                    activity.getString(R.string.stremio_sub_external_pill),
                    activity.getString(R.string.stremio_sub_active_external_title)
            ));
        }

        // Section 2: Internal / Embedded Tracks
        if (!state.embeddedTracks.isEmpty()) {
            rows.add(RowItem.header(activity.getString(
                    R.string.stremio_sub_section_embedded, state.embeddedTracks.size())));
            String embPill = activity.getString(R.string.stremio_sub_embedded_pill);
            for (int i = 0; i < state.embeddedTracks.size(); i++) {
                EmbeddedTrackItem emb = state.embeddedTracks.get(i);
                boolean active = isEmbeddedTrackActive(emb, state.subtitlesDisabled, state.externalTrackSelected);
                rows.add(RowItem.embedded(emb, "#" + (i + 1), embPill, active));
            }
        }

        // Section 3: Stremio Addon Subtitles
        List<NumberedSubtitle> filteredStremio = filterAndNumberSubtitles(allStremioSubs, activeFilter);
        if (counts.totalCount > 0) {
            rows.add(RowItem.header(activity.getString(
                    R.string.stremio_sub_section_addons, filteredStremio.size())));
        } else {
            rows.add(RowItem.header(activity.getString(R.string.stremio_sub_section_addons_plain)));
        }

        if (filteredStremio.isEmpty()) {
            if (loading) {
                rows.add(RowItem.status(
                        activity.getString(R.string.stremio_sub_addons_loading), null, true));
            } else if (!hasAnyEnabledSubtitleAddon(activity) && counts.totalCount == 0) {
                rows.add(RowItem.status(
                        activity.getString(R.string.stremio_sub_addons_none_installed), null, false));
            } else if (cache != null && cache.errorMessage != null && !cache.errorMessage.isEmpty() && counts.totalCount == 0) {
                rows.add(RowItem.status(
                        activity.getString(R.string.stremio_sub_addons_error), cache.errorMessage, false));
            } else {
                rows.add(RowItem.status(
                        activity.getString(R.string.stremio_sub_addons_empty),
                        activity.getString(R.string.stremio_sub_addons_empty_hint),
                        false));
            }
        } else {
            String inlineFallback = activity.getString(R.string.stremio_sub_inline_source);
            for (NumberedSubtitle ns : filteredStremio) {
                boolean active = isStremioSubtitleActive(
                        ns.subtitle,
                        state.activeStremioSubUrl,
                        state.subtitlesDisabled,
                        state.externalTrackSelected
                );
                boolean isRowLoading = downloadingSubtitleUrl != null
                        && downloadingSubtitleUrl.equals(ns.subtitle.url.trim());
                rows.add(RowItem.stremio(ns, inlineFallback, active, isRowLoading));
            }
            if (loading) {
                rows.add(RowItem.status(
                        activity.getString(R.string.stremio_sub_addons_loading), null, true));
            }
        }

        adapter.submitRows(rows);
    }

    private static boolean hasAnyEnabledSubtitleAddon(@NonNull Context ctx) {
        try {
            for (StremioModels.AddonManifest a : StremioStore.get(ctx).getEnabledAddons()) {
                if (a.supportsSubtitles()) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void updateChipUi(@NonNull Context ctx,
                                     @Nullable TextView chip,
                                     @NonNull String label,
                                     boolean selected) {
        if (chip == null) return;
        chip.setText(label);
        if (selected) {
            int primary = resolvePrimaryColor(ctx);
            chip.setBackgroundResource(R.drawable.bg_hold_indicator);
            chip.setTextColor(primary);
        } else {
            chip.setBackgroundResource(R.drawable.bg_glass_pill);
            chip.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
        }
    }

    // =========================================================================
    // 1-Tap Stremio Subtitle Download & Apply
    // =========================================================================

    private void onStremioRowClicked(@NonNull NumberedSubtitle item) {
        Activity activity = host.hostActivity();
        if (!host.isHostAlive()) return;
        String url = item.subtitle.url.trim();
        if (url.isEmpty()) return;

        final int gen = downloadGen.incrementAndGet();
        this.downloadingSubtitleUrl = url;
        renderState();

        final Context appCtx = activity.getApplicationContext();
        final long entryId = host.entryId();
        final String inlineFallback = activity.getString(R.string.stremio_sub_inline_source);
        final String displayName = formatSavedDisplayName(item.subtitle, item.languageRank, inlineFallback);

        IO_EXECUTOR.execute(() -> {
            try {
                File downloaded = StremioClient.downloadSubtitleToCache(appCtx, item.subtitle, entryId);
                mainHandler.post(() -> {
                    if (gen != downloadGen.get() || !host.isHostAlive()) return;
                    downloadingSubtitleUrl = null;
                    host.onApplyStremioSubtitle(downloaded, item.subtitle, displayName);
                    if (isAliveAndShowing()) {
                        renderState();
                    }
                    Toast.makeText(host.hostActivity(),
                            host.hostActivity().getString(R.string.stremio_sub_applied_toast, displayName),
                            Toast.LENGTH_SHORT).show();
                    // Dismiss cleanly after apply so subtitles appear unobstructed on the video;
                    // session cache ensures reopening CC to try #2 is 0ms instant!
                    mainHandler.postDelayed(() -> {
                        if (isAliveAndShowing()) {
                            dismiss();
                        }
                    }, 110L);
                });
            } catch (Throwable t) {
                final String err = (t.getMessage() != null && !t.getMessage().trim().isEmpty())
                        ? t.getMessage().trim()
                        : t.getClass().getSimpleName();
                mainHandler.post(() -> {
                    if (gen != downloadGen.get() || !host.isHostAlive()) return;
                    downloadingSubtitleUrl = null;
                    if (isAliveAndShowing()) {
                        renderState();
                    }
                    // Keep panel open on download error so user can pick the next subtitle in 1 tap!
                    Toast.makeText(host.hostActivity(),
                            host.hostActivity().getString(R.string.stremio_sub_download_failed, err),
                            Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    // =========================================================================
    // Quick Tool: DeepSeek AI Translation Menu
    // =========================================================================

    private void handleAiToolClicked() {
        Activity activity = host.hostActivity();
        if (!host.isHostAlive()) return;
        PlayerSubtitleState state = host.readSubtitleState();

        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        if (state.canTranslateExternalWithAi) {
            labels.add(activity.getString(R.string.player_pro_ai_translate_sub));
            actions.add(() -> {
                dismiss();
                host.onTranslateExternalSubtitleWithAi();
            });
        }
        boolean hasEmbeddedText = false;
        for (EmbeddedTrackItem t : state.embeddedTracks) {
            if (!t.isBitmap) {
                hasEmbeddedText = true;
                break;
            }
        }
        if (hasEmbeddedText || state.liveAiEnabled) {
            labels.add(activity.getString(state.liveAiEnabled
                    ? R.string.subtitle_live_ai_stop
                    : R.string.subtitle_live_ai_start));
            actions.add(() -> {
                dismiss();
                host.onToggleLiveAiTranslation();
            });
            if (state.canExtractEmbeddedWithAi && state.bestEmbeddedStreamIndex >= 0) {
                labels.add(activity.getString(R.string.subtitle_extract_embed_ai));
                actions.add(() -> {
                    dismiss();
                    host.onExtractAndTranslateEmbedded(state.bestEmbeddedStreamIndex, state.bestEmbeddedLabel);
                });
            }
        }

        if (labels.isEmpty()) {
            Toast.makeText(activity, R.string.stremio_sub_ai_no_source, Toast.LENGTH_SHORT).show();
            return;
        }
        if (labels.size() == 1) {
            actions.get(0).run();
            return;
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.stremio_sub_ai_choose_title)
                .setItems(labels.toArray(new CharSequence[0]), (d, which) -> {
                    if (which >= 0 && which < actions.size()) {
                        actions.get(which).run();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // =========================================================================
    // Manual Title / Cinemeta Candidate Search Dialog (Right Inside Player!)
    // =========================================================================

    private void showManualMatchDialog() {
        Activity activity = host.hostActivity();
        if (!host.isHostAlive()) return;

        SessionCacheEntry cache = host.currentSessionCache();
        StremioImdbResolver.ResolvedTarget currentTarget = cache != null ? cache.resolvedTarget : null;

        int pad = dpToPx(activity, 18);
        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);
        container.setPadding(pad, dpToPx(activity, 10), pad, dpToPx(activity, 6));

        String prefillQuery = "";
        if (currentTarget != null && !currentTarget.matchedTitle.isEmpty()) {
            prefillQuery = currentTarget.matchedTitle;
        } else {
            StremioImdbResolver.ParsedQuery parsed = StremioImdbResolver.parseTitleForSearch(
                    host.currentRawTitle(), host.currentSeriesName(), host.currentSeason(), host.currentEpisode());
            prefillQuery = !parsed.cleanTitle.isEmpty() ? parsed.cleanTitle : host.currentRawTitle();
        }

        EditText etQuery = new EditText(activity);
        etQuery.setHint(R.string.stremio_sub_manual_search_hint);
        etQuery.setText(prefillQuery);
        etQuery.setSingleLine(true);
        etQuery.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        etQuery.setTextColor(ContextCompat.getColor(activity, R.color.text));
        etQuery.setHintTextColor(ContextCompat.getColor(activity, R.color.text_tertiary));
        container.addView(etQuery);

        LinearLayout seRow = new LinearLayout(activity);
        seRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams seRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        seRowLp.topMargin = dpToPx(activity, 8);
        seRow.setLayoutParams(seRowLp);

        int initSeason = currentTarget != null && currentTarget.season > 0
                ? currentTarget.season : host.currentSeason();
        int initEp = currentTarget != null && currentTarget.episode > 0
                ? currentTarget.episode : host.currentEpisode();

        EditText etSeason = new EditText(activity);
        etSeason.setHint(R.string.stremio_sub_manual_season_hint);
        etSeason.setInputType(InputType.TYPE_CLASS_NUMBER);
        etSeason.setSingleLine(true);
        etSeason.setTextColor(ContextCompat.getColor(activity, R.color.text));
        etSeason.setHintTextColor(ContextCompat.getColor(activity, R.color.text_tertiary));
        if (initSeason > 0) etSeason.setText(String.valueOf(initSeason));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sLp.setMarginEnd(dpToPx(activity, 8));
        etSeason.setLayoutParams(sLp);
        seRow.addView(etSeason);

        EditText etEpisode = new EditText(activity);
        etEpisode.setHint(R.string.stremio_sub_manual_episode_hint);
        etEpisode.setInputType(InputType.TYPE_CLASS_NUMBER);
        etEpisode.setSingleLine(true);
        etEpisode.setTextColor(ContextCompat.getColor(activity, R.color.text));
        etEpisode.setHintTextColor(ContextCompat.getColor(activity, R.color.text_tertiary));
        if (initEp > 0) etEpisode.setText(String.valueOf(initEp));
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        etEpisode.setLayoutParams(eLp);
        seRow.addView(etEpisode);

        container.addView(seRow);

        Runnable doSearch = () -> {
            String q = etQuery.getText() != null ? etQuery.getText().toString().trim() : "";
            if (q.isEmpty()) return;
            int s = parsePositiveIntSafe(etSeason.getText() != null ? etSeason.getText().toString() : "");
            int e = parsePositiveIntSafe(etEpisode.getText() != null ? etEpisode.getText().toString() : "");
            runManualCinemetaSearch(q, s, e);
        };

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.stremio_sub_manual_search_title)
                .setView(container)
                .setPositiveButton(R.string.stremio_sub_manual_search_btn, (d, which) -> doSearch.run())
                .setNegativeButton(R.string.cancel, null);

        // If Cinemeta already returned alternate candidates during auto-resolve, offer 1-tap picker!
        if (currentTarget != null && currentTarget.candidates.size() > 1) {
            builder.setNeutralButton(R.string.stremio_sub_manual_candidates_title, (d, which) -> {
                int s = parsePositiveIntSafe(etSeason.getText() != null ? etSeason.getText().toString() : "");
                int e = parsePositiveIntSafe(etEpisode.getText() != null ? etEpisode.getText().toString() : "");
                showCandidatePickerDialog(currentTarget.candidates, s, e);
            });
        }

        if (manualMatchDialog != null && manualMatchDialog.isShowing()) {
            try {
                manualMatchDialog.dismiss();
            } catch (Throwable ignored) {
            }
        }
        manualMatchDialog = builder.create();
        etQuery.setOnEditorActionListener((tv, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                if (manualMatchDialog != null) manualMatchDialog.dismiss();
                doSearch.run();
                return true;
            }
            return false;
        });
        manualMatchDialog.show();
    }

    private void runManualCinemetaSearch(@NonNull String query, int season, int episode) {
        Activity activity = host.hostActivity();
        if (!host.isHostAlive()) return;

        final int gen = searchGen.incrementAndGet();
        Toast.makeText(activity, R.string.stremio_sub_manual_searching, Toast.LENGTH_SHORT).show();
        final String preferredType = (season > 0 || episode > 0 || "series".equalsIgnoreCase(host.currentStremioType()))
                ? "series"
                : "movie";

        IO_EXECUTOR.execute(() -> {
            List<StremioModels.MetaPreview> candidates = StremioImdbResolver.searchManual(query, preferredType);
            mainHandler.post(() -> {
                if (gen != searchGen.get() || !host.isHostAlive()) return;
                if (candidates.isEmpty()) {
                    Toast.makeText(host.hostActivity(),
                            R.string.stremio_sub_manual_no_results, Toast.LENGTH_SHORT).show();
                    return;
                }
                showCandidatePickerDialog(candidates, season, episode);
            });
        });
    }

    private void showCandidatePickerDialog(@NonNull List<StremioModels.MetaPreview> candidates,
                                           int season,
                                           int episode) {
        Activity activity = host.hostActivity();
        if (!host.isHostAlive() || candidates.isEmpty()) return;

        int limit = Math.min(candidates.size(), 12);
        CharSequence[] items = new CharSequence[limit];
        for (int i = 0; i < limit; i++) {
            StremioModels.MetaPreview m = candidates.get(i);
            String year = m.extractYear();
            String typeLabel = "series".equalsIgnoreCase(m.type)
                    ? activity.getString(R.string.stremio_type_series)
                    : activity.getString(R.string.stremio_type_movie);
            StringBuilder sb = new StringBuilder(m.name);
            if (!year.isEmpty()) sb.append(" (").append(year).append(")");
            sb.append(" · ").append(typeLabel);
            if (!m.id.isEmpty()) sb.append(" · ").append(m.id);
            items[i] = sb.toString();
        }

        if (manualMatchDialog != null && manualMatchDialog.isShowing()) {
            try {
                manualMatchDialog.dismiss();
            } catch (Throwable ignored) {
            }
        }
        manualMatchDialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.stremio_sub_manual_candidates_title)
                .setItems(items, (d, which) -> {
                    if (which < 0 || which >= limit) return;
                    StremioModels.MetaPreview chosen = candidates.get(which);
                    String resolvedType = !chosen.type.isEmpty()
                            ? chosen.type
                            : (season > 0 || episode > 0 ? "series" : "movie");
                    int s = "series".equalsIgnoreCase(resolvedType) ? Math.max(0, season) : 0;
                    int e = "series".equalsIgnoreCase(resolvedType) ? Math.max(0, episode) : 0;
                    String contentId = StremioImdbResolver.formatContentId(chosen.id, resolvedType, s, e);
                    StremioImdbResolver.ResolvedTarget newTarget = new StremioImdbResolver.ResolvedTarget(
                            chosen.id,
                            contentId,
                            resolvedType,
                            chosen.name,
                            chosen.extractYear(),
                            chosen.poster,
                            s,
                            e,
                            candidates
                    );
                    StremioImdbResolver.cacheManualSelection(
                            host.currentRawTitle(),
                            host.currentSeriesName(),
                            host.currentSeason(),
                            host.currentEpisode(),
                            newTarget
                    );
                    userPickedFilter = false;
                    host.onManualTargetSelected(newTarget, this::onHostDataUpdated);
                    Toast.makeText(activity,
                            activity.getString(R.string.stremio_sub_manual_matched, newTarget.displayBadge()),
                            Toast.LENGTH_SHORT).show();
                    if (isAliveAndShowing()) {
                        renderState();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private static int parsePositiveIntSafe(@Nullable String raw) {
        if (raw == null) return 0;
        String t = raw.trim();
        if (t.isEmpty()) return 0;
        try {
            int v = Integer.parseInt(t);
            return Math.max(0, v);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    // =========================================================================
    // Unified RecyclerView Adapter (Headers, Off, Embedded, Stremio, Status)
    // =========================================================================

    private static final int VIEW_TYPE_HEADER = 0;
    private static final int VIEW_TYPE_ROW = 1;
    private static final int VIEW_TYPE_STATUS = 2;

    private static final class RowItem {
        static final int KIND_HEADER = 0;
        static final int KIND_OFF = 1;
        static final int KIND_ACTIVE_EXTERNAL = 2;
        static final int KIND_EMBEDDED = 3;
        static final int KIND_STREMIO = 4;
        static final int KIND_STATUS = 5;

        final int kind;
        @NonNull final String badge;
        @NonNull final String title;
        @NonNull final String sourcePill;
        @NonNull final String detail;
        final boolean active;
        final boolean loading;
        @Nullable final EmbeddedTrackItem embeddedTrack;
        @Nullable final NumberedSubtitle numberedSubtitle;

        private RowItem(int kind,
                        @Nullable String badge,
                        @Nullable String title,
                        @Nullable String sourcePill,
                        @Nullable String detail,
                        boolean active,
                        boolean loading,
                        @Nullable EmbeddedTrackItem embeddedTrack,
                        @Nullable NumberedSubtitle numberedSubtitle) {
            this.kind = kind;
            this.badge = badge != null ? badge : "";
            this.title = title != null ? title : "";
            this.sourcePill = sourcePill != null ? sourcePill : "";
            this.detail = detail != null ? detail : "";
            this.active = active;
            this.loading = loading;
            this.embeddedTrack = embeddedTrack;
            this.numberedSubtitle = numberedSubtitle;
        }

        static RowItem header(@NonNull String title) {
            return new RowItem(KIND_HEADER, "", title, "", "", false, false, null, null);
        }

        static RowItem off(@NonNull String title, @NonNull String desc, boolean active) {
            return new RowItem(KIND_OFF, "✕", title, "", desc, active, false, null, null);
        }

        static RowItem activeExternal(@NonNull String name, @NonNull String pill, @NonNull String desc) {
            return new RowItem(KIND_ACTIVE_EXTERNAL, "★", name, pill, desc, true, false, null, null);
        }

        static RowItem embedded(@NonNull EmbeddedTrackItem track,
                                @NonNull String badge,
                                @NonNull String pill,
                                boolean active) {
            return new RowItem(KIND_EMBEDDED, badge, track.label, pill, "", active, false, track, null);
        }

        static RowItem stremio(@NonNull NumberedSubtitle ns,
                               @NonNull String inlineFallback,
                               boolean active,
                               boolean loading) {
            return new RowItem(
                    KIND_STREMIO,
                    ns.badgeText(),
                    formatSubtitleTitle(ns.subtitle),
                    formatSubtitleSourcePill(ns.subtitle, inlineFallback),
                    formatSubtitleDetail(ns.subtitle),
                    active,
                    loading,
                    null,
                    ns
            );
        }

        static RowItem status(@NonNull String primary, @Nullable String secondary, boolean loading) {
            return new RowItem(KIND_STATUS, "", primary, "", secondary, false, loading, null, null);
        }
    }

    private final class SubtitleListAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        private final Context ctx;
        private final List<RowItem> items = new ArrayList<>();

        SubtitleListAdapter(@NonNull Context ctx) {
            this.ctx = ctx;
        }

        void submitRows(@NonNull List<RowItem> newRows) {
            items.clear();
            items.addAll(newRows);
            notifyDataSetChanged();
        }

        @Override
        public int getItemViewType(int position) {
            int kind = items.get(position).kind;
            if (kind == RowItem.KIND_HEADER) return VIEW_TYPE_HEADER;
            if (kind == RowItem.KIND_STATUS) return VIEW_TYPE_STATUS;
            return VIEW_TYPE_ROW;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == VIEW_TYPE_HEADER) {
                TextView tv = new TextView(ctx);
                RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tv.setLayoutParams(lp);
                tv.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);
                tv.setPadding(dpToPx(ctx, 16), dpToPx(ctx, 12), dpToPx(ctx, 16), dpToPx(ctx, 4));
                tv.setTextColor(ContextCompat.getColor(ctx, R.color.text_tertiary));
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                tv.setLetterSpacing(0f);
                tv.setTypeface(tv.getTypeface(), android.graphics.Typeface.BOLD);
                return new HeaderVH(tv);
            }
            if (viewType == VIEW_TYPE_STATUS) {
                LinearLayout box = new LinearLayout(ctx);
                box.setLayoutParams(new RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                box.setOrientation(LinearLayout.VERTICAL);
                box.setGravity(Gravity.CENTER);
                box.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);
                box.setPadding(dpToPx(ctx, 20), dpToPx(ctx, 18), dpToPx(ctx, 20), dpToPx(ctx, 18));

                ProgressBar pb = new ProgressBar(ctx, null, android.R.attr.progressBarStyleSmall);
                pb.setIndeterminate(true);
                LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                        dpToPx(ctx, 22), dpToPx(ctx, 22));
                pbLp.bottomMargin = dpToPx(ctx, 8);
                pb.setLayoutParams(pbLp);
                box.addView(pb);

                TextView tvMain = new TextView(ctx);
                tvMain.setGravity(Gravity.CENTER);
                tvMain.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
                tvMain.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                tvMain.setTypeface(tvMain.getTypeface(), android.graphics.Typeface.BOLD);
                box.addView(tvMain);

                TextView tvSub = new TextView(ctx);
                tvSub.setGravity(Gravity.CENTER);
                tvSub.setTextColor(ContextCompat.getColor(ctx, R.color.text_tertiary));
                tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                subLp.topMargin = dpToPx(ctx, 4);
                tvSub.setLayoutParams(subLp);
                box.addView(tvSub);

                return new StatusVH(box, pb, tvMain, tvSub);
            }
            View v = LayoutInflater.from(ctx).inflate(R.layout.item_stremio_subtitle, parent, false);
            return new SubRowVH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            RowItem row = items.get(position);
            if (holder instanceof HeaderVH) {
                ((HeaderVH) holder).tv.setText(row.title);
                return;
            }
            if (holder instanceof StatusVH) {
                StatusVH vh = (StatusVH) holder;
                vh.pb.setVisibility(row.loading ? View.VISIBLE : View.GONE);
                vh.tvMain.setText(row.title);
                if (!row.detail.isEmpty()) {
                    vh.tvSub.setText(row.detail);
                    vh.tvSub.setVisibility(View.VISIBLE);
                } else {
                    vh.tvSub.setVisibility(View.GONE);
                }
                return;
            }
            SubRowVH vh = (SubRowVH) holder;
            int primary = resolvePrimaryColor(ctx);

            vh.tvBadge.setText(row.badge);
            vh.tvTitle.setText(row.title);

            if (!row.sourcePill.isEmpty()) {
                vh.tvSourcePill.setText(row.sourcePill);
                vh.tvSourcePill.setVisibility(View.VISIBLE);
            } else {
                vh.tvSourcePill.setVisibility(View.GONE);
            }

            if (!row.detail.isEmpty()) {
                vh.tvDetail.setText(row.detail);
                vh.tvDetail.setVisibility(View.VISIBLE);
            } else {
                vh.tvDetail.setVisibility(View.GONE);
            }

            // Active & loading styling
            if (row.loading) {
                vh.pbLoading.setVisibility(View.VISIBLE);
                vh.ivCheck.setVisibility(View.GONE);
            } else if (row.active) {
                vh.pbLoading.setVisibility(View.GONE);
                vh.ivCheck.setVisibility(View.VISIBLE);
            } else {
                vh.pbLoading.setVisibility(View.GONE);
                vh.ivCheck.setVisibility(View.GONE);
            }

            int surfaceContainer = UiPolish.resolveThemeColor(ctx,
                    com.google.android.material.R.attr.colorSurfaceContainer,
                    ContextCompat.getColor(ctx, R.color.surface_2));
            int outlineSoft = UiPolish.resolveThemeColor(ctx,
                    com.google.android.material.R.attr.colorOutlineVariant,
                    ContextCompat.getColor(ctx, R.color.glass_stroke));
            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setShape(GradientDrawable.RECTANGLE);
            rowBg.setCornerRadius(dpToPx(ctx, 12));
            if (row.active || row.loading) {
                rowBg.setColor(withAlpha(primary, 36));
                rowBg.setStroke(dpToPx(ctx, 1), withAlpha(primary, 160));
                vh.tvTitle.setTextColor(primary);
                vh.tvBadge.setTextColor(primary);
            } else {
                rowBg.setColor(withAlpha(surfaceContainer, 0xD8));
                rowBg.setStroke(dpToPx(ctx, 1), outlineSoft);
                vh.tvTitle.setTextColor(ContextCompat.getColor(ctx, R.color.text));
                vh.tvBadge.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary));
            }
            RippleDrawable rowRipple = new RippleDrawable(
                    ColorStateList.valueOf(withAlpha(primary, 48)),
                    rowBg,
                    null);
            vh.root.setBackground(rowRipple);

            // D-Pad focus ring for Android TV
            vh.root.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) {
                    GradientDrawable focusBg = new GradientDrawable();
                    focusBg.setShape(GradientDrawable.RECTANGLE);
                    focusBg.setCornerRadius(dpToPx(ctx, 12));
                    focusBg.setColor(withAlpha(primary, 54));
                    focusBg.setStroke(dpToPx(ctx, 2), primary);
                    v.setBackground(focusBg);
                } else {
                    v.setBackground(rowRipple);
                }
            });

            vh.root.setOnClickListener(v -> {
                performLightHaptic(v);
                if (row.kind == RowItem.KIND_OFF) {
                    downloadGen.incrementAndGet();
                    downloadingSubtitleUrl = null;
                    host.onDisableSubtitles();
                    dismiss();
                } else if (row.kind == RowItem.KIND_EMBEDDED && row.embeddedTrack != null) {
                    downloadGen.incrementAndGet();
                    downloadingSubtitleUrl = null;
                    host.onSelectEmbeddedTrack(row.embeddedTrack);
                    Toast.makeText(ctx,
                            ctx.getString(R.string.stremio_sub_embedded_switched_toast, row.embeddedTrack.label),
                            Toast.LENGTH_SHORT).show();
                    dismiss();
                } else if (row.kind == RowItem.KIND_STREMIO && row.numberedSubtitle != null) {
                    onStremioRowClicked(row.numberedSubtitle);
                } else if (row.kind == RowItem.KIND_ACTIVE_EXTERNAL) {
                    dismiss();
                }
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }

    private static final class HeaderVH extends RecyclerView.ViewHolder {
        final TextView tv;

        HeaderVH(@NonNull TextView tv) {
            super(tv);
            this.tv = tv;
        }
    }

    private static final class StatusVH extends RecyclerView.ViewHolder {
        final ProgressBar pb;
        final TextView tvMain;
        final TextView tvSub;

        StatusVH(@NonNull View root, @NonNull ProgressBar pb,
                 @NonNull TextView tvMain, @NonNull TextView tvSub) {
            super(root);
            this.pb = pb;
            this.tvMain = tvMain;
            this.tvSub = tvSub;
        }
    }

    private static final class SubRowVH extends RecyclerView.ViewHolder {
        final View root;
        final TextView tvBadge;
        final TextView tvTitle;
        final TextView tvSourcePill;
        final TextView tvDetail;
        final ImageView ivCheck;
        final ProgressBar pbLoading;

        SubRowVH(@NonNull View itemView) {
            super(itemView);
            this.root = itemView.findViewById(R.id.item_stremio_sub_root);
            this.tvBadge = itemView.findViewById(R.id.tv_sub_badge);
            this.tvTitle = itemView.findViewById(R.id.tv_sub_title);
            this.tvSourcePill = itemView.findViewById(R.id.tv_sub_source_pill);
            this.tvDetail = itemView.findViewById(R.id.tv_sub_detail);
            this.ivCheck = itemView.findViewById(R.id.iv_sub_check);
            this.pbLoading = itemView.findViewById(R.id.pb_sub_loading);
            UiPolish.attachSpringTouch(this.root);
            UiPolish.enableTabularNums(this.tvBadge);
        }
    }

    // =========================================================================
    // UI Color & Dimension Utilities
    // =========================================================================

    private static int resolvePrimaryColor(@NonNull Context ctx) {
        int fallback = ContextCompat.getColor(ctx, R.color.accent);
        return UiPolish.resolveThemeColor(ctx, com.google.android.material.R.attr.colorPrimary, fallback);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((Math.max(0, Math.min(255, alpha))) << 24);
    }

    private static int dpToPx(@NonNull Context ctx, int dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    private static void performLightHaptic(@Nullable View v) {
        StremioAdapters.performLightHaptic(v);
    }
}
