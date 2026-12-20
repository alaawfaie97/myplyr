package com.myplyr.mobile.compose

import android.content.Context
import android.os.SystemClock
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myplyr.mobile.EpisodeTitleHelper
import com.myplyr.mobile.HistoryGroupingHelper
import com.myplyr.mobile.HistoryStore
import com.myplyr.mobile.IptvModels
import com.myplyr.mobile.IptvStore
import com.myplyr.mobile.R
import com.myplyr.mobile.SeriesUtil
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.SyncManager
import com.myplyr.mobile.UiPolish
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class IptvSeriesEpisodeUi(
    val episode: IptvModels.Episode,
    val title: String,
    val badgeText: String,
    val watched: Boolean,
    val inProgress: Boolean,
    val progressPct: Int,
    val isFavorite: Boolean
)

data class IptvSeriesSeasonUi(
    val season: IptvModels.Season,
    val label: String,
    val seasonNumber: String,
    val episodes: List<IptvSeriesEpisodeUi>
)

data class IptvSeriesUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val seriesName: String = "",
    val seriesCover: String? = null,
    val isSeriesFavorite: Boolean = false,
    val isLoading: Boolean = true,
    val errorText: String? = null,
    val seasons: List<IptvSeriesSeasonUi> = emptyList(),
    val selectedSeasonIndex: Int = 0
)

interface IptvSeriesActions {
    fun onBack()
    fun onRetry()
    fun onSelectSeason(index: Int)
    fun onToggleSeriesFavorite()
    fun onConfirmBatchDownload()
    fun onExportBatchLinks()
    fun onEpisodeClick(episode: IptvModels.Episode)
    fun onEpisodeLinkClick(episode: IptvModels.Episode)
    fun onEpisodeDownloadClick(episode: IptvModels.Episode)
    fun onToggleEpisodeFavorite(episode: IptvModels.Episode)
}

class IptvSeriesComposeController internal constructor(
    private val uiState: MutableState<IptvSeriesUiState>
) {
    fun updateState(newState: IptvSeriesUiState) {
        uiState.value = newState
    }
}

object IptvSeriesComposeHost {

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: IptvSeriesUiState,
        actions: IptvSeriesActions
    ): IptvSeriesComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                IptvSeriesComposeScreen(state = state, actions = actions)
            }
        }
        return IptvSeriesComposeController(uiState)
    }

    @JvmStatic
    fun buildState(
        context: Context,
        themeId: String,
        seriesId: String?,
        seriesName: String?,
        seriesCover: String?,
        isLoading: Boolean,
        errorText: String?,
        seasons: @JvmSuppressWildcards List<IptvModels.Season>?,
        selectedSeasonIndex: Int
    ): IptvSeriesUiState {
        val appCtx = context.applicationContext
        val iptvStore = IptvStore(appCtx)
        val syncManager = SyncManager(appCtx)
        val isSeriesFav = !seriesId.isNullOrEmpty() && iptvStore.isFavoriteSeries(seriesId)

        val rawSeasons = seasons.orEmpty()
        if (rawSeasons.isEmpty()) {
            return IptvSeriesUiState(
                themeId = MyPlyrComposeThemeDefaults.normalizeThemeId(themeId),
                seriesName = seriesName?.takeIf { it.isNotBlank() } ?: context.getString(R.string.iptv_section_series),
                seriesCover = seriesCover,
                isSeriesFavorite = isSeriesFav,
                isLoading = isLoading,
                errorText = errorText,
                seasons = emptyList(),
                selectedSeasonIndex = 0
            )
        }

        // Index history once for fast lookups across all episodes
        val cleanTargetSeries = EpisodeTitleHelper.resolve("", seriesName, null, null).seriesName
        val targetSeriesNorm = SeriesUtil.cleanForMatch(cleanTargetSeries.ifEmpty { seriesName })
        val historyByUrl = HashMap<String, Pair<Long, Long>>()
        val historyByEpKey = HashMap<String, Pair<Long, Long>>()
        for (item in HistoryStore.getInstance(appCtx).all) {
            val pos = maxOf(0L, item.optLong("pos", 0L))
            val dur = maxOf(0L, item.optLong("dur", 0L))
            if (pos <= 0L && dur <= 0L) continue
            val pair = pos to dur
            val url = item.optString("url", "").trim()
            if (url.isNotEmpty() && !historyByUrl.containsKey(url)) {
                historyByUrl[url] = pair
            }
            val disp = HistoryGroupingHelper.resolveItem(item)
            if (disp.isEpisode && disp.seasonNum > 0 && disp.episodeNum > 0) {
                val sNorm = SeriesUtil.cleanForMatch(disp.seriesName)
                if (sNorm.isNotEmpty() && (targetSeriesNorm.isEmpty() || sNorm == targetSeriesNorm)) {
                    val key = "$sNorm|S${disp.seasonNum}E${disp.episodeNum}"
                    if (!historyByEpKey.containsKey(key)) {
                        historyByEpKey[key] = pair
                    }
                }
            }
        }

        val seasonModels = rawSeasons.map { season ->
            val seasonNum = season.seasonNumber.orEmpty()
            val label = season.name?.takeIf { it.isNotBlank() }
                ?: if (seasonNum.isNotEmpty()) context.getString(R.string.iptv_season_number, seasonNum) else ""
            val epModels = season.episodes.orEmpty().mapNotNull { ep ->
                if (ep == null) return@mapNotNull null
                val disp = EpisodeTitleHelper.resolve(ep.title, seriesName, seasonNum, ep.episodeNum)
                var sNum = EpisodeTitleHelper.parsePositiveInt(seasonNum)
                if (sNum <= 0) sNum = disp.seasonNum
                val eNum = if (disp.episodeNum > 0) disp.episodeNum else EpisodeTitleHelper.parsePositiveInt(ep.episodeNum)

                var hp = ep.streamUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { historyByUrl[it] }
                if (hp == null && sNum > 0 && eNum > 0) {
                    val baseSeries = disp.seriesName.ifEmpty { seriesName }
                    val sNorm = SeriesUtil.cleanForMatch(baseSeries)
                    if (sNorm.isNotEmpty()) {
                        hp = historyByEpKey["$sNorm|S${sNum}E$eNum"]
                    }
                }

                val historyCompleted = hp != null && HistoryGroupingHelper.isItemCompleted(hp.first, hp.second)
                val historyInProgress = hp != null && !historyCompleted && hp.second > 0L && hp.first > 0L
                val syncWatched = (!seriesName.isNullOrEmpty() && syncManager.isWatched(seriesName, seasonNum, ep.episodeNum)) ||
                    (disp.seriesName.isNotEmpty() && syncManager.isWatched(disp.seriesName, seasonNum, ep.episodeNum))
                val watched = historyCompleted || (!historyInProgress && syncWatched)

                val cleanTitle = when {
                    disp.episodeNum > 0 -> "الحلقة ${disp.episodeNum}" + if (disp.episodeName.isNotEmpty()) " — ${disp.episodeName}" else ""
                    disp.episodeName.isNotEmpty() -> disp.episodeName
                    disp.playerTitle().isNotEmpty() -> disp.playerTitle()
                    else -> ep.title.orEmpty()
                }
                val baseBadge = if (disp.shortCode().isNotEmpty()) {
                    disp.shortCode()
                } else {
                    context.getString(R.string.iptv_episode_number, ep.episodeNum.orEmpty(), cleanTitle)
                }

                val pct = if (historyInProgress) {
                    minOf(99, kotlin.math.round(hp.first * 100.0 / hp.second).toInt())
                } else {
                    0
                }
                val finalBadge = when {
                    watched -> "$baseBadge · مكتمل"
                    historyInProgress -> "$baseBadge · $pct%"
                    else -> baseBadge
                }

                IptvSeriesEpisodeUi(
                    episode = ep,
                    title = cleanTitle,
                    badgeText = finalBadge,
                    watched = watched,
                    inProgress = historyInProgress,
                    progressPct = pct,
                    isFavorite = !ep.streamUrl.isNullOrEmpty() && iptvStore.isFavorite(ep.streamUrl)
                )
            }
            IptvSeriesSeasonUi(
                season = season,
                label = label,
                seasonNumber = seasonNum,
                episodes = epModels
            )
        }

        val clampedSeason = selectedSeasonIndex.coerceIn(0, (seasonModels.size - 1).coerceAtLeast(0))
        return IptvSeriesUiState(
            themeId = MyPlyrComposeThemeDefaults.normalizeThemeId(themeId),
            seriesName = seriesName?.takeIf { it.isNotBlank() } ?: context.getString(R.string.iptv_section_series),
            seriesCover = seriesCover,
            isSeriesFavorite = isSeriesFav,
            isLoading = isLoading,
            errorText = errorText,
            seasons = seasonModels,
            selectedSeasonIndex = clampedSeason
        )
    }
}

@Composable
private fun IptvSeriesComposeScreen(
    state: IptvSeriesUiState,
    actions: IptvSeriesActions
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    var showBatchConfirm by remember { mutableStateOf(false) }

    val selectedSeason = state.seasons.getOrNull(state.selectedSeasonIndex)
    val episodes = selectedSeason?.episodes.orEmpty()
    val watchedCount = remember(episodes) { episodes.count { it.watched } }
    val nextOrResumeEp = remember(episodes) {
        episodes.firstOrNull { it.inProgress }
            ?: episodes.firstOrNull { !it.watched }
            ?: episodes.firstOrNull()
    }

    MyPlyrCinemaScreenBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
        ) {
            MyPlyrTopBar(
                title = state.seriesName,
                subtitle = if (selectedSeason != null && selectedSeason.label.isNotEmpty()) {
                    selectedSeason.label
                } else null,
                onBack = actions::onBack,
                isGlass = true,
                showBottomDivider = true,
                actions = {
                    MyPlyrCircleIconButton(
                        iconRes = if (state.isSeriesFavorite) R.drawable.ic_star_filled else R.drawable.ic_star_outline,
                        contentDescription = stringResource(R.string.a11y_favorite),
                        onClick = actions::onToggleSeriesFavorite,
                        containerColor = if (state.isSeriesFavorite) colorScheme.primary.copy(alpha = 0.16f) else colorScheme.surfaceContainerHigh,
                        iconTint = if (state.isSeriesFavorite) colorScheme.primary else colorScheme.onSurfaceVariant,
                        borderColor = if (state.isSeriesFavorite) colorScheme.primary.copy(alpha = 0.45f) else colorScheme.outlineVariant
                    )
                    if (episodes.isNotEmpty()) {
                        MyPlyrCircleIconButton(
                            iconRes = R.drawable.ic_copy_link,
                            contentDescription = stringResource(R.string.iptv_all_season_links),
                            onClick = actions::onExportBatchLinks
                        )
                        MyPlyrCircleIconButton(
                            iconRes = R.drawable.ic_download,
                            contentDescription = stringResource(R.string.iptv_download_season),
                            onClick = { showBatchConfirm = true },
                            containerColor = colorScheme.primary.copy(alpha = 0.14f),
                            iconTint = colorScheme.primary,
                            borderColor = colorScheme.primary.copy(alpha = 0.35f)
                        )
                    }
                }
            )

            when {
                state.isLoading && state.seasons.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MyPlyrShimmerListPlaceholder(rowCount = 5)
                    }
                }

                state.seasons.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        MyPlyrEmptyStateCard(
                            iconRes = R.drawable.ic_series,
                            title = state.errorText ?: stringResource(R.string.iptv_no_items),
                            subtitle = "",
                            primaryLabel = if (state.errorText != null) stringResource(R.string.iptv_retry) else null,
                            onPrimaryClick = if (state.errorText != null) actions::onRetry else null
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .widthIn(max = 840.dp)
                            .align(Alignment.CenterHorizontally),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Cinema Hero Banner with Season Progress & Continue CTA
                        item(key = "hero_banner") {
                            SeriesHeroBanner(
                                title = state.seriesName,
                                coverUrl = state.seriesCover,
                                seasonsCount = state.seasons.size,
                                currentSeasonEpisodesCount = episodes.size,
                                watchedCount = watchedCount,
                                primaryEp = nextOrResumeEp,
                                onPrimaryClick = nextOrResumeEp?.let { ep -> { actions.onEpisodeClick(ep.episode) } }
                            )
                        }

                        // Seasons header + chips
                        item(key = "seasons_strip") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                MyPlyrSectionHeader(
                                    title = stringResource(R.string.iptv_seasons),
                                    iconRes = R.drawable.ic_series,
                                    trailingText = bidiLtr("${state.seasons.size}"),
                                    showTrailingChevron = false
                                )
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(vertical = 2.dp)
                                ) {
                                    itemsIndexed(
                                        items = state.seasons,
                                        key = { idx, season -> "season_${season.seasonNumber}_$idx" }
                                    ) { idx, season ->
                                        val selected = idx == state.selectedSeasonIndex
                                        var focused by remember { mutableStateOf(false) }
                                        val bg by animateColorAsState(
                                            targetValue = if (selected) colorScheme.primary else colorScheme.surfaceContainerHigh,
                                            animationSpec = tween(200),
                                            label = "seasonPillBg"
                                        )
                                        val fg = if (selected) contrastForegroundFor(colorScheme.primary) else colorScheme.onSurfaceVariant
                                        Surface(
                                            shape = CircleShape,
                                            color = bg,
                                            border = BorderStroke(
                                                if (focused) 2.dp else 1.dp,
                                                when {
                                                    focused -> extras.focusRing
                                                    selected -> colorScheme.primary
                                                    else -> colorScheme.outlineVariant
                                                }
                                            ),
                                            modifier = Modifier
                                                .onFocusChanged { focused = it.isFocused }
                                                .clip(CircleShape)
                                                .clickable {
                                                    UiPolish.performLightHaptic(hostView)
                                                    actions.onSelectSeason(idx)
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = season.label,
                                                    style = MaterialTheme.typography.labelLarge.copy(
                                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                                    ),
                                                    color = fg
                                                )
                                                Text(
                                                    text = bidiLtr("${season.episodes.size}"),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                    color = fg.copy(alpha = 0.85f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Episodes header
                        item(key = "episodes_header") {
                            MyPlyrSectionHeader(
                                title = stringResource(R.string.iptv_episodes),
                                iconRes = R.drawable.ic_play,
                                trailingText = bidiLtr("${episodes.size}"),
                                showTrailingChevron = false,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }

                        if (episodes.isEmpty()) {
                            item(key = "episodes_empty") {
                                MyPlyrEmptyStateCard(
                                    iconRes = R.drawable.ic_series,
                                    title = stringResource(R.string.iptv_no_episodes_for_season),
                                    subtitle = ""
                                )
                            }
                        } else {
                            itemsIndexed(
                                items = episodes,
                                key = { idx, ep -> "${ep.episode.id}_$idx" }
                            ) { _, epUi ->
                                SeriesEpisodeCard(
                                    item = epUi,
                                    onClick = { actions.onEpisodeClick(epUi.episode) },
                                    onToggleFavorite = { actions.onToggleEpisodeFavorite(epUi.episode) },
                                    onCopyLink = { actions.onEpisodeLinkClick(epUi.episode) },
                                    onDownload = { actions.onEpisodeDownloadClick(epUi.episode) },
                                    statusOkBg = extras.successContainer,
                                    statusOkText = extras.success
                                )
                            }
                        }

                        item(key = "nav_spacer") {
                            Spacer(modifier = Modifier.navigationBarsPadding())
                        }
                    }
                }
            }
        }
    }

    if (showBatchConfirm && episodes.isNotEmpty()) {
        MyPlyrConfirmDialog(
            title = stringResource(R.string.iptv_download_season),
            message = stringResource(R.string.iptv_download_season_prompt, episodes.size),
            confirmText = stringResource(R.string.iptv_download_season_confirm),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                showBatchConfirm = false
                actions.onConfirmBatchDownload()
            },
            onDismiss = { showBatchConfirm = false }
        )
    }
}

@Composable
private fun SeriesHeroBanner(
    title: String,
    coverUrl: String?,
    seasonsCount: Int,
    currentSeasonEpisodesCount: Int,
    watchedCount: Int,
    primaryEp: IptvSeriesEpisodeUi?,
    onPrimaryClick: (() -> Unit)?
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val fallbackArgb = colorScheme.primary.toArgb()
    var ambientColor by remember(coverUrl, fallbackArgb) { mutableStateOf(Color(fallbackArgb)) }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, ambientColor.copy(alpha = 0.42f)),
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            MyPlyrPosterImage(
                imageUrl = coverUrl,
                seriesTitleFallback = title,
                contentDescription = title,
                placeholderRes = R.drawable.ic_series,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .alpha(0.24f),
                onBitmapLoaded = { bmp ->
                    ambientColor = Color(UiPolish.extractAmbientAccent(bmp, fallbackArgb))
                }
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                ambientColor.copy(alpha = 0.22f),
                                Color.Transparent
                            )
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                colorScheme.surfaceContainer.copy(alpha = 0.94f),
                                colorScheme.surfaceContainerHigh.copy(alpha = 0.78f)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.25.dp, ambientColor.copy(alpha = 0.5f)),
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .width(74.dp)
                            .aspectRatio(2f / 3f)
                    ) {
                        MyPlyrPosterImage(
                            imageUrl = coverUrl,
                            seriesTitleFallback = title,
                            contentDescription = title,
                            placeholderRes = R.drawable.ic_series,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MyPlyrBadgePill(
                                text = "${bidiLtr("$seasonsCount")} ${stringResource(R.string.iptv_seasons)}",
                                containerColor = colorScheme.primary.copy(alpha = 0.14f),
                                contentColor = colorScheme.primary
                            )
                            MyPlyrBadgePill(
                                text = "${bidiLtr("$currentSeasonEpisodesCount")} ${stringResource(R.string.iptv_episodes)}",
                                containerColor = colorScheme.surfaceContainerHighest,
                                contentColor = colorScheme.onSurfaceVariant,
                                borderColor = colorScheme.outlineVariant
                            )
                        }
                        if (currentSeasonEpisodesCount > 0) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = stringResource(
                                        R.string.iptv_series_progress_summary,
                                        watchedCount,
                                        currentSeasonEpisodesCount
                                    ),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = if (watchedCount > 0) extras.success else colorScheme.onSurfaceVariant
                                )
                                MyPlyrProgressBar(
                                    progress = watchedCount.toFloat() / currentSeasonEpisodesCount.toFloat(),
                                    height = 5.dp,
                                    color = if (watchedCount == currentSeasonEpisodesCount) extras.success else colorScheme.primary
                                )
                            }
                        }
                    }
                }

                if (primaryEp != null && onPrimaryClick != null) {
                    val ctaLabel = if (primaryEp.inProgress) {
                        stringResource(R.string.iptv_series_continue_ep, primaryEp.title)
                    } else {
                        stringResource(R.string.iptv_series_start_ep, primaryEp.title)
                    }
                    Button(
                        onClick = {
                            UiPolish.performLightHaptic(hostView)
                            onPrimaryClick()
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colorScheme.primary,
                            contentColor = contrastForegroundFor(colorScheme.primary)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_play),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = ctaLabel,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesEpisodeCard(
    item: IptvSeriesEpisodeUi,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onCopyLink: () -> Unit,
    onDownload: () -> Unit,
    statusOkBg: Color,
    statusOkText: Color
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var launching by remember { mutableStateOf(false) }

    val safeBadge = remember(item.badgeText) {
        Regex("S\\d+E\\d+|\\d+%").replace(item.badgeText) { bidiLtr(it.value) }
    }

    MyPlyrMediaListCard(
        title = item.title,
        metaLine = safeBadge,
        accentStripeColor = when {
            item.watched -> statusOkText
            item.inProgress -> colorScheme.primary
            else -> null
        },
        progressFraction = if (item.inProgress && item.progressPct > 0) {
            (item.progressPct / 100f).coerceIn(0f, 1f)
        } else null,
        onClick = {
            launching = true
            scope.launch {
                delay(1200L)
                launching = false
            }
            onClick()
        },
        leadingContent = {
            Surface(
                shape = CircleShape,
                color = if (item.watched) statusOkBg else colorScheme.primary.copy(alpha = 0.14f),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (launching) {
                        CircularProgressIndicator(
                            color = colorScheme.primary,
                            strokeWidth = 2.2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(
                            painter = painterResource(if (item.watched) R.drawable.ic_check else R.drawable.ic_play),
                            contentDescription = null,
                            tint = if (item.watched) statusOkText else colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        },
        trailingContent = {
            MyPlyrCircleIconButton(
                iconRes = if (item.isFavorite) R.drawable.ic_star_filled else R.drawable.ic_star_outline,
                contentDescription = stringResource(R.string.a11y_favorite),
                onClick = {
                    UiPolish.performLightHaptic(hostView)
                    onToggleFavorite()
                },
                containerColor = Color.Transparent,
                iconTint = if (item.isFavorite) colorScheme.primary else colorScheme.onSurfaceVariant,
                borderColor = Color.Transparent,
                size = 38.dp,
                iconSize = 18.dp
            )

            MyPlyrCircleIconButton(
                iconRes = R.drawable.ic_copy_link,
                contentDescription = stringResource(R.string.iptv_direct_link),
                onClick = {
                    UiPolish.performLightHaptic(hostView)
                    onCopyLink()
                },
                containerColor = Color.Transparent,
                iconTint = colorScheme.onSurfaceVariant,
                borderColor = Color.Transparent,
                size = 38.dp,
                iconSize = 18.dp
            )

            MyPlyrCircleIconButton(
                iconRes = R.drawable.ic_download,
                contentDescription = stringResource(R.string.download_action),
                onClick = {
                    UiPolish.performLightHaptic(hostView)
                    onDownload()
                },
                containerColor = colorScheme.surfaceContainerHigh,
                iconTint = colorScheme.primary,
                borderColor = colorScheme.outlineVariant,
                size = 38.dp,
                iconSize = 18.dp
            )
        }
    )
}
