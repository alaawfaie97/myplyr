package com.myplyr.mobile;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.util.UnstableApi;

import com.myplyr.mobile.compose.ArabicSubStatus;
import com.myplyr.mobile.compose.StremioDetailsActions;
import com.myplyr.mobile.compose.StremioDetailsComposeController;
import com.myplyr.mobile.compose.StremioDetailsComposeHost;
import com.myplyr.mobile.compose.StremioDetailsUiState;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Stremio Movie & Series detail screen hosted in Jetpack Compose Material 3.
 */
@OptIn(markerClass = UnstableApi.class)
public class StremioDetailsActivity extends AppCompatActivity {

    private StremioStore store;
    private SettingsStore settingsStore;
    private StremioDetailsComposeController composeController;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "myplyr-stremio-details");
        t.setDaemon(true);
        return t;
    });

    private String contentType = "movie";
    private String contentId = "";
    private String contentTitle = "";
    private String posterUrl = "";
    private String backgroundUrl = "";
    @Nullable private StremioModels.MetaDetail currentMeta;

    private int activeSeason = -1;
    private int activeEpisode = -1;
    private String activeStreamTargetId = "";
    @Nullable private StremioModels.VideoEpisode activeEpisodeObj;

    private int resumeSeason = -1;
    private int resumeEpisode = -1;
    private long resumePosMs = 0L;

    private final List<StremioModels.StreamItem> rawStreams = new ArrayList<>();
    @NonNull private StremioModels.StreamFilter activeStreamFilter = StremioModels.StreamFilter.ALL;

    private int metaLoadToken = 0;
    private int streamLoadToken = 0;
    private int subtitleCheckToken = 0;
    private long lastStreamClickTime = 0L;

    private boolean isMetaLoading = true;
    private boolean isStreamsLoading = false;
    private int streamsLoadingRemaining = 0;
    private boolean hasEligibleStreamAddons = true;

    private final Map<String, List<StremioModels.StremioSubtitle>> subtitleCheckCache = new HashMap<>();
    private String activeSubtitleTargetKey = "";
    private boolean subtitleCheckHasAddons = false;
    private boolean subtitleCheckFinished = false;
    @NonNull private List<StremioModels.StremioSubtitle> activeArabicSubs = Collections.emptyList();
    @NonNull private ArabicSubStatus arabicSubStatus = ArabicSubStatus.CHECKING;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        settingsStore = new SettingsStore(this);
        setTheme(settingsStore.getThemeResId());
        super.onCreate(savedInstanceState);

        store = StremioStore.get(this);
        parseIntent(getIntent());

        if (contentId.isEmpty()) {
            finish();
            return;
        }

        composeController = StremioDetailsComposeHost.attach(
                this,
                buildUiState(),
                createActions()
        );

        loadMetaDetail();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshUi();
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        executor.shutdownNow();
        super.onDestroy();
    }

    private void parseIntent(@Nullable Intent intent) {
        if (intent == null) return;
        contentType = firstNonEmpty(
                intent.getStringExtra(StremioModels.EXTRA_STREMIO_TYPE),
                intent.getStringExtra("type"),
                "movie");
        contentId = firstNonEmpty(
                intent.getStringExtra(StremioModels.EXTRA_STREMIO_ID),
                intent.getStringExtra("id"),
                "");
        contentTitle = firstNonEmpty(
                intent.getStringExtra(StremioModels.EXTRA_STREMIO_TITLE),
                intent.getStringExtra("name"),
                "");
        posterUrl = firstNonEmpty(
                intent.getStringExtra(StremioModels.EXTRA_STREMIO_POSTER),
                intent.getStringExtra("poster"),
                "");
        backgroundUrl = firstNonEmpty(
                intent.getStringExtra(StremioModels.EXTRA_STREMIO_BACKGROUND),
                intent.getStringExtra("background"),
                "");

        resumeSeason = intent.getIntExtra(StremioModels.EXTRA_STREMIO_SEASON, -1);
        resumeEpisode = intent.getIntExtra(StremioModels.EXTRA_STREMIO_EPISODE, -1);
        resumePosMs = Math.max(0L, intent.getLongExtra(StremioModels.EXTRA_STREMIO_RESUME_MS, 0L));

        if (isSeriesType() && contentId.contains(":")) {
            StremioModels.ParsedContentId parsed = StremioModels.parseContentId(contentId);
            if (!parsed.baseId.isEmpty()) {
                contentId = parsed.baseId;
                if (resumeSeason < 0 && parsed.season >= 0) resumeSeason = parsed.season;
                if (resumeEpisode <= 0 && parsed.episode > 0) resumeEpisode = parsed.episode;
            }
        }
    }

    private StremioDetailsUiState buildUiState() {
        String themeId = settingsStore != null ? settingsStore.getAppTheme() : SettingsStore.THEME_DEFAULT;
        boolean inLib = store != null && store.isInLibrary(contentType, contentId);
        return StremioDetailsComposeHost.buildState(
                this,
                themeId,
                contentType,
                contentId,
                contentTitle,
                posterUrl,
                backgroundUrl,
                inLib,
                isMetaLoading,
                currentMeta,
                activeSeason,
                activeEpisodeObj,
                arabicSubStatus,
                activeArabicSubs,
                new ArrayList<>(rawStreams),
                activeStreamFilter,
                isStreamsLoading,
                streamsLoadingRemaining,
                hasEligibleStreamAddons
        );
    }

    private void refreshUi() {
        if (composeController != null && !isFinishing() && !isDestroyed()) {
            composeController.updateState(buildUiState());
        }
    }

    private StremioDetailsActions createActions() {
        return new StremioDetailsActions() {
            @Override
            public void onBack() {
                UiPolish.finishSmooth(StremioDetailsActivity.this);
            }

            @Override
            public void onToggleLibrary() {
                toggleLibrary();
            }

            @Override
            public void onOpenAddons() {
                openAddonsManager();
            }

            @Override
            public void onRefreshStreams() {
                reloadActiveStreams();
            }

            @Override
            public void onSelectSeason(int season) {
                selectSeason(season, false);
            }

            @Override
            public void onSelectEpisode(@NonNull StremioModels.VideoEpisode episode) {
                onEpisodeSelected(episode);
            }

            @Override
            public void onSelectStreamFilter(@NonNull StremioModels.StreamFilter filter) {
                activeStreamFilter = filter;
                refreshUi();
            }

            @Override
            public void onStreamPlay(@NonNull StremioModels.StreamItem stream) {
                onStreamClicked(stream);
            }

            @Override
            public void onConfirmExternalStream(@NonNull StremioModels.StreamItem stream) {
                try {
                    Intent viewIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(stream.externalUrl));
                    startActivity(viewIntent);
                } catch (Throwable t) {
                    Toast.makeText(StremioDetailsActivity.this, R.string.play_error, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onStreamDownload(@NonNull StremioModels.StreamItem stream, boolean mergeArabicSub) {
                startOfflineStreamDownload(stream, mergeArabicSub);
            }
        };
    }

    private void toggleLibrary() {
        StremioModels.MetaPreview preview;
        if (currentMeta != null) {
            preview = currentMeta.toPreview("");
        } else {
            preview = new StremioModels.MetaPreview(
                    contentId, contentType, contentTitle, posterUrl, backgroundUrl,
                    "", "", "", "", null, "");
        }
        boolean saved = store.toggleLibrary(preview);
        refreshUi();
        Toast.makeText(this,
                saved ? R.string.stremio_library_added_toast : R.string.stremio_library_removed_toast,
                Toast.LENGTH_SHORT).show();
    }

    private void loadMetaDetail() {
        final int token = ++metaLoadToken;
        isMetaLoading = true;
        refreshUi();

        if (!isSeriesType()) {
            activeSeason = -1;
            activeEpisode = -1;
            activeEpisodeObj = null;
            activeStreamTargetId = contentId;
            loadStreams(contentType, contentId);
        }

        final List<StremioModels.AddonManifest> addons = store.getEnabledAddons();
        executor.execute(() -> {
            try {
                StremioModels.MetaDetail detail = StremioClient.fetchMeta(addons, contentType, contentId);
                mainHandler.post(() -> {
                    if (token != metaLoadToken || isFinishing() || isDestroyed()) return;
                    isMetaLoading = false;
                    bindMetaDetail(detail);
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    if (token != metaLoadToken || isFinishing() || isDestroyed()) return;
                    isMetaLoading = false;
                    if (isSeriesType() && activeStreamTargetId.isEmpty()) {
                        if (resumeSeason >= 0 && resumeEpisode > 0) {
                            activeSeason = resumeSeason;
                            activeEpisode = resumeEpisode;
                            activeStreamTargetId = contentId + ":" + resumeSeason + ":" + resumeEpisode;
                        } else {
                            activeStreamTargetId = contentId;
                        }
                        loadStreams(contentType, activeStreamTargetId);
                    } else {
                        refreshUi();
                    }
                });
            }
        });
    }

    private void bindMetaDetail(@NonNull StremioModels.MetaDetail meta) {
        currentMeta = meta;
        if (!meta.name.isEmpty()) {
            contentTitle = meta.name;
        }
        if (!meta.poster.isEmpty() && !meta.poster.equals(posterUrl)) {
            posterUrl = meta.poster;
        }
        String bg = !meta.background.isEmpty() ? meta.background : (!backgroundUrl.isEmpty() ? backgroundUrl : posterUrl);
        if (!bg.isEmpty()) {
            backgroundUrl = bg;
        }

        if (isSeriesType() && !meta.videos.isEmpty()) {
            bindSeriesSeasons(meta);
        } else if (isSeriesType()) {
            activeStreamTargetId = contentId;
            refreshUi();
            loadStreams(contentType, contentId);
        } else {
            refreshUi();
        }
    }

    private void bindSeriesSeasons(@NonNull StremioModels.MetaDetail meta) {
        List<Integer> seasons = meta.getSeasons();
        if (seasons.isEmpty()) {
            activeStreamTargetId = contentId;
            refreshUi();
            loadStreams(contentType, contentId);
            return;
        }

        int defaultSeason = seasons.get(0);
        if (resumeSeason >= 0 && seasons.contains(resumeSeason)) {
            defaultSeason = resumeSeason;
        } else {
            for (int s : seasons) {
                if (s > 0) {
                    defaultSeason = s;
                    break;
                }
            }
        }
        selectSeason(defaultSeason, true);
    }

    private void selectSeason(int season, boolean autoSelectEpisode) {
        if (currentMeta == null) return;
        activeSeason = season;
        List<StremioModels.VideoEpisode> eps = currentMeta.getEpisodesForSeason(season);

        if (autoSelectEpisode && !eps.isEmpty()) {
            StremioModels.VideoEpisode targetEp = eps.get(0);
            if (season == resumeSeason && resumeEpisode > 0) {
                for (StremioModels.VideoEpisode ep : eps) {
                    if (ep.episode == resumeEpisode) {
                        targetEp = ep;
                        break;
                    }
                }
            }
            onEpisodeSelected(targetEp);
        } else {
            refreshUi();
        }
    }

    private void onEpisodeSelected(@NonNull StremioModels.VideoEpisode episode) {
        if (resumePosMs > 0L && (episode.season != resumeSeason || episode.episode != resumeEpisode)) {
            resumePosMs = 0L;
        }
        activeEpisodeObj = episode;
        activeSeason = episode.season;
        activeEpisode = episode.episode;

        String epStreamId = !episode.id.isEmpty()
                ? episode.id
                : (contentId + ":" + episode.season + ":" + episode.episode);
        activeStreamTargetId = epStreamId;

        loadStreams(contentType, epStreamId);
    }

    private void reloadActiveStreams() {
        String targetId = !activeStreamTargetId.isEmpty() ? activeStreamTargetId : contentId;
        loadStreams(contentType, targetId, true);
    }

    private void loadStreams(@NonNull String type, @NonNull String targetId) {
        loadStreams(type, targetId, false);
    }

    private void loadStreams(@NonNull String type, @NonNull String targetId, boolean forceSubRefresh) {
        final int token = ++streamLoadToken;
        rawStreams.clear();
        checkArabicSubtitles(type, targetId, forceSubRefresh);

        List<StremioModels.AddonManifest> enabledAddons = store.getEnabledAddons();
        int eligibleCount = 0;
        for (StremioModels.AddonManifest a : enabledAddons) {
            if (a != null && a.enabled && !a.baseUrl.isEmpty()
                    && a.supportsResource("stream", type, targetId)) {
                eligibleCount++;
            }
        }

        if (eligibleCount == 0) {
            hasEligibleStreamAddons = false;
            isStreamsLoading = false;
            streamsLoadingRemaining = 0;
            refreshUi();
            return;
        }

        hasEligibleStreamAddons = true;
        isStreamsLoading = true;
        streamsLoadingRemaining = eligibleCount;
        refreshUi();

        final int totalAddons = eligibleCount;
        executor.execute(() -> {
            List<StremioModels.StreamItem> allStreams = StremioClient.fetchStreamsFromAddons(
                    enabledAddons, type, targetId,
                    (addon, streams, error, completedAddons, total) -> mainHandler.post(() -> {
                        if (token != streamLoadToken || isFinishing() || isDestroyed()) return;
                        if (streams != null && !streams.isEmpty()) {
                            rawStreams.addAll(streams);
                            refreshArabicSubsWithInline();
                        }
                        streamsLoadingRemaining = Math.max(0, totalAddons - completedAddons);
                        refreshUi();
                    }));

            mainHandler.post(() -> {
                if (token != streamLoadToken || isFinishing() || isDestroyed()) return;
                isStreamsLoading = false;
                streamsLoadingRemaining = 0;
                rawStreams.clear();
                if (allStreams != null) {
                    rawStreams.addAll(allStreams);
                }
                refreshArabicSubsWithInline();
                refreshUi();
            });
        });
    }

    private void checkArabicSubtitles(@NonNull String type, @NonNull String targetId, boolean forceRefresh) {
        final int token = ++subtitleCheckToken;
        final String cacheKey = type + ":" + targetId;
        activeSubtitleTargetKey = cacheKey;
        subtitleCheckFinished = false;

        if (forceRefresh) {
            subtitleCheckCache.remove(cacheKey);
        }

        List<StremioModels.AddonManifest> enabledAddons = store.getEnabledAddons();
        int subAddonsCount = 0;
        for (StremioModels.AddonManifest a : enabledAddons) {
            if (a != null && a.enabled && !a.baseUrl.isEmpty()
                    && a.supportsResource("subtitles", type, targetId)) {
                subAddonsCount++;
            }
        }

        if (subAddonsCount == 0) {
            subtitleCheckHasAddons = false;
            subtitleCheckFinished = true;
            updateArabicSubState(Collections.emptyList(), collectInlineArabicSubs());
            return;
        }

        subtitleCheckHasAddons = true;
        List<StremioModels.StremioSubtitle> cached = subtitleCheckCache.get(cacheKey);
        if (!forceRefresh && cached != null) {
            subtitleCheckFinished = true;
            updateArabicSubState(cached, collectInlineArabicSubs());
            return;
        }

        activeArabicSubs = Collections.emptyList();
        arabicSubStatus = ArabicSubStatus.CHECKING;
        refreshUi();

        executor.execute(() -> {
            List<StremioModels.StremioSubtitle> fetched = Collections.emptyList();
            try {
                List<StremioModels.StremioSubtitle> all = StremioClient.fetchSubtitlesFromAddons(
                        enabledAddons, type, targetId, null, 0L, null, null);
                fetched = StremioClient.filterArabicSubtitles(all);
            } catch (Throwable ignored) {
            }
            final List<StremioModels.StremioSubtitle> arSubs = fetched;
            mainHandler.post(() -> {
                if (token != subtitleCheckToken || isFinishing() || isDestroyed()) return;
                subtitleCheckCache.put(cacheKey, arSubs);
                subtitleCheckFinished = true;
                updateArabicSubState(arSubs, collectInlineArabicSubs());
                refreshUi();
            });
        });
    }

    @NonNull
    private List<StremioModels.StremioSubtitle> collectInlineArabicSubs() {
        if (rawStreams.isEmpty()) return Collections.emptyList();
        List<StremioModels.StremioSubtitle> inlineAll = new ArrayList<>();
        for (StremioModels.StreamItem s : rawStreams) {
            if (s != null && !s.inlineSubtitles.isEmpty()) {
                inlineAll.addAll(s.inlineSubtitles);
            }
        }
        return StremioClient.filterArabicSubtitles(inlineAll);
    }

    private void refreshArabicSubsWithInline() {
        List<StremioModels.StremioSubtitle> inlineAr = collectInlineArabicSubs();
        if (!subtitleCheckFinished) {
            if (!inlineAr.isEmpty()) {
                updateArabicSubState(Collections.emptyList(), inlineAr);
            }
            return;
        }
        List<StremioModels.StremioSubtitle> cached = subtitleCheckCache.get(activeSubtitleTargetKey);
        updateArabicSubState(cached != null ? cached : Collections.emptyList(), inlineAr);
    }

    private void updateArabicSubState(@NonNull List<StremioModels.StremioSubtitle> addonAr,
                                      @NonNull List<StremioModels.StremioSubtitle> inlineAr) {
        List<StremioModels.StremioSubtitle> combined = new ArrayList<>(addonAr.size() + inlineAr.size());
        combined.addAll(addonAr);
        combined.addAll(inlineAr);
        List<StremioModels.StremioSubtitle> merged = StremioClient.filterArabicSubtitles(combined);
        activeArabicSubs = merged;

        if (!merged.isEmpty()) {
            arabicSubStatus = ArabicSubStatus.AVAILABLE;
        } else if (!subtitleCheckHasAddons) {
            arabicSubStatus = ArabicSubStatus.NO_ADDONS;
        } else {
            arabicSubStatus = ArabicSubStatus.NONE;
        }
    }

    private void openAddonsManager() {
        StremioAddonsDialog.show(this, () -> {
            if (!isFinishing() && !isDestroyed()) {
                subtitleCheckCache.clear();
                reloadActiveStreams();
            }
        });
    }

    private void startOfflineStreamDownload(@NonNull StremioModels.StreamItem stream,
                                            boolean mergeArabicSubtitle) {
        if (!stream.isDirectPlayable() || isFinishing() || isDestroyed()) return;
        final Context appCtx = getApplicationContext();
        final String displayTitle = buildPlayerDisplayTitle();
        final String seriesName = isSeriesType() ? contentTitle : null;
        final String epCode = (isSeriesType() && activeEpisodeObj != null) ? activeEpisodeObj.shortCode() : null;
        final Map<String, String> headers = stream.requestHeaders.isEmpty() ? null : stream.requestHeaders;
        final String targetId = !activeStreamTargetId.isEmpty() ? activeStreamTargetId : contentId;

        if (!mergeArabicSubtitle) {
            DownloadHelper.startDownload(appCtx, null, displayTitle, stream.url, posterUrl,
                    seriesName, epCode, null, null, headers, null);
            return;
        }

        Toast.makeText(this, R.string.stremio_download_fetching_sub, Toast.LENGTH_SHORT).show();
        final List<StremioModels.AddonManifest> addons = store.getEnabledAddons();
        final String reqType = contentType;
        executor.execute(() -> {
            File downloadedSub = null;
            try {
                List<StremioModels.StremioSubtitle> subs = StremioClient.fetchSubtitlesFromAddons(
                        addons, reqType, targetId,
                        stream.videoHash, stream.videoSize, stream.filename, stream.inlineSubtitles);
                int attempts = 0;
                for (StremioModels.StremioSubtitle sub : subs) {
                    if (sub == null || !sub.isArabic()) continue;
                    attempts++;
                    try {
                        downloadedSub = StremioClient.downloadSubtitleToCache(
                                appCtx, sub, System.currentTimeMillis());
                        if (downloadedSub.exists() && downloadedSub.length() > 0L) {
                            break;
                        }
                        downloadedSub = null;
                    } catch (Throwable ignored) {
                        downloadedSub = null;
                    }
                    if (attempts >= 3) break;
                }
            } catch (Throwable ignored) {
            }

            final DownloadHelper.SubtitleMergeSpec subSpec = (downloadedSub != null)
                    ? new DownloadHelper.SubtitleMergeSpec(downloadedSub.getAbsolutePath(), -1, 1.0, 0L)
                    : null;

            mainHandler.post(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    Toast.makeText(StremioDetailsActivity.this,
                            subSpec != null
                                    ? R.string.stremio_download_sub_attached
                                    : R.string.stremio_download_no_ar_sub,
                            Toast.LENGTH_SHORT).show();
                }
                DownloadHelper.startDownload(appCtx, null, displayTitle, stream.url, posterUrl,
                        seriesName, epCode, null, subSpec, headers, null);
            });
        });
    }

    private void onStreamClicked(@NonNull StremioModels.StreamItem stream) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastStreamClickTime < 800L) return;
        lastStreamClickTime = now;

        if (!stream.isDirectPlayable() && !stream.isYoutube() && stream.isTorrent()) {
            boolean hasServer = !store.getStreamingServerUrl().isEmpty();
            if (!store.isP2pEnabled() && !hasServer) {
                Toast.makeText(this, R.string.stremio_torrent_disabled_toast, Toast.LENGTH_LONG).show();
                return;
            }
        }

        Intent intent = new Intent(this, PlayerActivity.class);

        if (stream.isDirectPlayable()) {
            intent.putExtra("url", stream.url);
        } else if (stream.isYoutube()) {
            intent.putExtra("url", "https://www.youtube.com/watch?v=" + stream.ytId);
        }

        if (!stream.requestHeaders.isEmpty()) {
            Bundle headersBundle = new Bundle();
            for (Map.Entry<String, String> entry : stream.requestHeaders.entrySet()) {
                headersBundle.putString(entry.getKey(), entry.getValue());
            }
            intent.putExtra("http_headers", headersBundle);
        }

        String targetId = !activeStreamTargetId.isEmpty() ? activeStreamTargetId : contentId;
        String displayTitle = buildPlayerDisplayTitle();
        intent.putExtra("name", displayTitle);
        intent.putExtra("key", "stremio:" + contentType + ":" + targetId);

        if (isSeriesType()) {
            intent.putExtra("series", contentTitle);
            if (activeSeason >= 0) {
                intent.putExtra("season", String.valueOf(activeSeason));
            }
            if (activeEpisode > 0) {
                intent.putExtra("ep_num", String.valueOf(activeEpisode));
            }
        }

        intent.putExtra(StremioModels.EXTRA_STREMIO_ID, targetId);
        intent.putExtra(StremioModels.EXTRA_STREMIO_TYPE, contentType);
        intent.putExtra(StremioModels.EXTRA_STREMIO_TITLE, contentTitle);
        intent.putExtra(StremioModels.EXTRA_STREMIO_SEASON, activeSeason);
        intent.putExtra(StremioModels.EXTRA_STREMIO_EPISODE, activeEpisode);
        intent.putExtra(StremioModels.EXTRA_STREMIO_VIDEO_HASH, stream.videoHash);
        intent.putExtra(StremioModels.EXTRA_STREMIO_VIDEO_SIZE, stream.videoSize);
        intent.putExtra(StremioModels.EXTRA_STREMIO_FILENAME, stream.filename);
        intent.putExtra(StremioModels.EXTRA_STREMIO_INLINE_SUBS, stream.inlineSubtitlesToJson());
        intent.putExtra(StremioModels.EXTRA_STREMIO_INFO_HASH, stream.infoHash);
        intent.putExtra(StremioModels.EXTRA_STREMIO_FILE_IDX, stream.fileIdx);
        intent.putStringArrayListExtra(StremioModels.EXTRA_STREMIO_SOURCES, new ArrayList<>(stream.sources));
        intent.putExtra(StremioModels.EXTRA_STREMIO_STREAM_NAME, stream.displayTitle());
        intent.putExtra(StremioModels.EXTRA_STREMIO_POSTER, posterUrl);

        if (!stream.bingeGroup.isEmpty()) {
            intent.putExtra(StremioModels.EXTRA_STREMIO_BINGE_GROUP, stream.bingeGroup);
        }
        if (resumePosMs > 0L) {
            intent.putExtra(StremioModels.EXTRA_STREMIO_RESUME_MS, resumePosMs);
        }

        if (isSeriesType() && currentMeta != null && activeSeason >= 0 && activeEpisode > 0) {
            StremioModels.VideoEpisode nextEp =
                    StremioClient.findNextEpisode(currentMeta, activeSeason, activeEpisode);
            if (nextEp != null) {
                String nextId = !nextEp.id.isEmpty()
                        ? nextEp.id
                        : (contentId + ":" + nextEp.season + ":" + nextEp.episode);
                intent.putExtra(StremioModels.EXTRA_STREMIO_NEXT_ID, nextId);
                intent.putExtra(StremioModels.EXTRA_STREMIO_NEXT_TITLE, buildEpisodeDisplayTitle(nextEp));
                intent.putExtra(StremioModels.EXTRA_STREMIO_NEXT_SEASON, nextEp.season);
                intent.putExtra(StremioModels.EXTRA_STREMIO_NEXT_EPISODE, nextEp.episode);
            }
        }

        startActivity(intent);
    }

    @NonNull
    private String buildPlayerDisplayTitle() {
        if (isSeriesType() && activeEpisodeObj != null) {
            return buildEpisodeDisplayTitle(activeEpisodeObj);
        }
        return contentTitle;
    }

    @NonNull
    private String buildEpisodeDisplayTitle(@NonNull StremioModels.VideoEpisode ep) {
        String code = ep.shortCode();
        StringBuilder sb = new StringBuilder(contentTitle);
        if (!code.isEmpty()) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(code);
        }
        if (!ep.title.isEmpty() && !ep.title.equalsIgnoreCase(contentTitle)) {
            sb.append(" — ").append(ep.title);
        }
        return sb.toString();
    }

    private boolean isSeriesType() {
        return "series".equalsIgnoreCase(contentType);
    }

    @NonNull
    private static String firstNonEmpty(@Nullable String... values) {
        if (values == null) return "";
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return "";
    }
}
