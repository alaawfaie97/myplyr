package com.myplyr.mobile.compose

import android.content.Context
import android.text.TextUtils
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.StremioModels
import com.myplyr.mobile.TraktClient
import com.myplyr.mobile.UiPolish
import kotlinx.coroutines.launch
import com.myplyr.mobile.i18n.T

enum class ArabicSubStatus {
    CHECKING,
    AVAILABLE,
    NO_ADDONS,
    NONE
}

data class StremioEpisodeUi(
    val episode: StremioModels.VideoEpisode,
    val code: String,
    val title: String,
    val date: String,
    val overview: String,
    val thumbnail: String,
    val watched: Boolean,
    val selected: Boolean
)

data class StremioStreamUi(
    val stream: StremioModels.StreamItem,
    val addonName: String,
    val title: String,
    val subtitle: String,
    val qualityBadge: String,
    val seeders: Int,
    val isDirectPlayable: Boolean,
    val isTorrent: Boolean,
    val isYoutube: Boolean
)

data class StremioDetailsUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val contentType: String = "movie",
    val contentId: String = "",
    val title: String = "",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val isSeries: Boolean = false,
    val isInLibrary: Boolean = false,
    val isMetaLoading: Boolean = true,
    val rating: String = "",
    val year: String = "",
    val runtime: String = "",
    val isContentWatched: Boolean = false,
    val arabicSubStatus: ArabicSubStatus = ArabicSubStatus.CHECKING,
    val arabicSubs: List<StremioModels.StremioSubtitle> = emptyList(),
    val genres: List<String> = emptyList(),
    val description: String = "",
    val directorText: String = "",
    val castText: String = "",
    val seasons: List<Int> = emptyList(),
    val selectedSeason: Int = -1,
    val episodes: List<StremioEpisodeUi> = emptyList(),
    val streamsHeaderText: String = "",
    val streamsCountText: String = "",
    val isStreamsLoading: Boolean = false,
    val streamsLoadingRemaining: Int = 0,
    val hasEligibleStreamAddons: Boolean = true,
    val activeStreamFilter: StremioModels.StreamFilter = StremioModels.StreamFilter.ALL,
    val totalRawStreamsCount: Int = 0,
    val filteredStreams: List<StremioStreamUi> = emptyList()
)

interface StremioDetailsActions {
    fun onBack()
    fun onToggleLibrary()
    fun onOpenAddons()
    fun onRefreshStreams()
    fun onSelectSeason(season: Int)
    fun onSelectEpisode(episode: StremioModels.VideoEpisode)
    fun onSelectStreamFilter(filter: StremioModels.StreamFilter)
    fun onStreamPlay(stream: StremioModels.StreamItem)
    fun onConfirmExternalStream(stream: StremioModels.StreamItem)
    fun onStreamDownload(stream: StremioModels.StreamItem, mergeArabicSub: Boolean)
}

class StremioDetailsComposeController internal constructor(
    private val uiState: MutableState<StremioDetailsUiState>
) {
    fun updateState(newState: StremioDetailsUiState) {
        uiState.value = newState
    }
}

object StremioDetailsComposeHost {

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: StremioDetailsUiState,
        actions: StremioDetailsActions
    ): StremioDetailsComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                StremioDetailsComposeScreen(state = state, actions = actions)
            }
        }
        return StremioDetailsComposeController(uiState)
    }

    @JvmStatic
    fun buildState(
        context: Context,
        themeId: String,
        contentType: String,
        contentId: String,
        contentTitle: String,
        posterUrl: String,
        backdropUrl: String,
        isInLibrary: Boolean,
        isMetaLoading: Boolean,
        meta: StremioModels.MetaDetail?,
        activeSeason: Int,
        activeEpisodeObj: StremioModels.VideoEpisode?,
        arabicSubStatus: ArabicSubStatus,
        arabicSubs: @JvmSuppressWildcards List<StremioModels.StremioSubtitle>,
        rawStreams: @JvmSuppressWildcards List<StremioModels.StreamItem>,
        activeStreamFilter: StremioModels.StreamFilter,
        isStreamsLoading: Boolean,
        streamsLoadingRemaining: Int,
        hasEligibleStreamAddons: Boolean
    ): StremioDetailsUiState {
        val isSeries = "series".equals(contentType, ignoreCase = true)
        val trakt = TraktClient.get(context)
        val isContentWatched = trakt.isConnected && trakt.isWatched(contentType, contentId)

        val resolvedTitle = meta?.name?.takeIf { it.isNotEmpty() } ?: contentTitle
        val resolvedPoster = meta?.poster?.takeIf { it.isNotEmpty() } ?: posterUrl
        val resolvedBg = listOfNotNull(
            meta?.background?.takeIf { it.isNotEmpty() },
            backdropUrl.takeIf { it.isNotEmpty() },
            resolvedPoster.takeIf { it.isNotEmpty() }
        ).firstOrNull().orEmpty()

        val rawRating = meta?.imdbRating?.trim().orEmpty()
        val rating = if (rawRating.isNotEmpty() && rawRating != "0" && rawRating != "0.0" && !rawRating.equals("n/a", true)) {
            rawRating
        } else ""

        val year = meta?.extractYear().orEmpty()
        val runtime = meta?.runtime.orEmpty()
        val genres = meta?.genres.orEmpty()
        val description = meta?.description?.trim().orEmpty()

        val directorText = if (meta != null && meta.director.isNotEmpty()) {
            context.getString(R.string.stremio_director_prefix, TextUtils.join(T.tr("، ", ", "), meta.director))
        } else ""

        val castText = if (meta != null && meta.cast.isNotEmpty()) {
            val cap = minOf(meta.cast.size, 6)
            context.getString(R.string.stremio_cast_prefix, TextUtils.join(T.tr("، ", ", "), meta.cast.subList(0, cap)))
        } else ""

        val seasons = if (isSeries && meta != null) meta.seasons else emptyList()
        val effectiveSeason = when {
            activeSeason >= 0 && seasons.contains(activeSeason) -> activeSeason
            seasons.isNotEmpty() -> seasons.first()
            else -> -1
        }
        val activeEpId = activeEpisodeObj?.id.orEmpty()
        val episodes = if (isSeries && meta != null && effectiveSeason >= 0) {
            meta.getEpisodesForSeason(effectiveSeason).map { ep ->
                val code = ep.shortCode().ifEmpty {
                    if (ep.episode > 0) context.getString(R.string.stremio_episode_code, maxOf(0, ep.season), ep.episode) else ""
                }
                val epTitle = ep.title.ifEmpty {
                    context.getString(R.string.stremio_episode_default_title, maxOf(1, ep.episode))
                }
                val epKey = ep.id.ifEmpty {
                    if (contentId.isNotEmpty() && ep.episode > 0) "$contentId:${ep.season}:${ep.episode}" else ""
                }
                val epWatched = epKey.isNotEmpty() && trakt.isConnected && trakt.isWatched("series", epKey)
                StremioEpisodeUi(
                    episode = ep,
                    code = code,
                    title = epTitle,
                    date = ep.releasedDateShort(),
                    overview = ep.overview,
                    thumbnail = ep.thumbnail,
                    watched = epWatched,
                    selected = activeEpId.isNotEmpty() && activeEpId == ep.id
                )
            }
        } else emptyList()

        val streamsHeader = if (isSeries && activeEpisodeObj != null && activeEpisodeObj.season >= 0 && activeEpisodeObj.episode > 0) {
            context.getString(R.string.stremio_streams_for_episode, activeEpisodeObj.season, activeEpisodeObj.episode)
        } else {
            context.getString(R.string.stremio_streams_header)
        }

        val filteredRaw = StremioModels.filterAndSortStreams(rawStreams, activeStreamFilter)
        val filteredStreams = filteredRaw.map { stream ->
            var sub = stream.displaySubtitle()
            val sizeStr = stream.formatFileSize()
            if (sizeStr.isNotEmpty() && !sub.contains(sizeStr)) {
                sub = if (sub.isEmpty()) sizeStr else "$sub\n💾 $sizeStr"
            }
            StremioStreamUi(
                stream = stream,
                addonName = stream.addonName,
                title = stream.displayTitle(),
                subtitle = sub,
                qualityBadge = stream.extractQualityBadge(),
                seeders = stream.extractSeeders(),
                isDirectPlayable = stream.isDirectPlayable,
                isTorrent = stream.isTorrent,
                isYoutube = stream.isYoutube
            )
        }

        val streamsCountText = when {
            rawStreams.isEmpty() -> ""
            activeStreamFilter == StremioModels.StreamFilter.ALL ||
                activeStreamFilter == StremioModels.StreamFilter.MOST_SEEDERS ->
                context.getString(R.string.stremio_streams_count, rawStreams.size)
            else ->
                context.getString(R.string.stremio_streams_filter_count, filteredStreams.size, rawStreams.size)
        }

        return StremioDetailsUiState(
            themeId = MyPlyrComposeThemeDefaults.normalizeThemeId(themeId),
            contentType = contentType,
            contentId = contentId,
            title = resolvedTitle,
            posterUrl = resolvedPoster,
            backdropUrl = resolvedBg,
            isSeries = isSeries,
            isInLibrary = isInLibrary,
            isMetaLoading = isMetaLoading,
            rating = rating,
            year = year,
            runtime = runtime,
            isContentWatched = isContentWatched,
            arabicSubStatus = arabicSubStatus,
            arabicSubs = arabicSubs,
            genres = genres,
            description = description,
            directorText = directorText,
            castText = castText,
            seasons = seasons,
            selectedSeason = effectiveSeason,
            episodes = episodes,
            streamsHeaderText = streamsHeader,
            streamsCountText = streamsCountText,
            isStreamsLoading = isStreamsLoading,
            streamsLoadingRemaining = streamsLoadingRemaining,
            hasEligibleStreamAddons = hasEligibleStreamAddons,
            activeStreamFilter = activeStreamFilter,
            totalRawStreamsCount = rawStreams.size,
            filteredStreams = filteredStreams
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StremioDetailsComposeScreen(
    state: StremioDetailsUiState,
    actions: StremioDetailsActions
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var synopsisExpanded by remember { mutableStateOf(false) }
    var showSubsPreviewDialog by remember { mutableStateOf(false) }
    var downloadDialogStream by remember { mutableStateOf<StremioModels.StreamItem?>(null) }
    var externalDialogStream by remember { mutableStateOf<StremioModels.StreamItem?>(null) }

    val fallbackAccent = colorScheme.primary.toArgb()
    var ambientAccentArgb by remember { mutableIntStateOf(fallbackAccent) }
    LaunchedEffect(state.posterUrl, fallbackAccent) {
        ambientAccentArgb = fallbackAccent
    }
    val animatedGlow by animateColorAsState(
        targetValue = Color(ambientAccentArgb),
        animationSpec = tween(durationMillis = 400),
        label = "stremioAmbientGlow"
    )

    val showStickyToolbar by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 220
        }
    }
    val toolbarAlpha by animateColorAsState(
        targetValue = if (showStickyToolbar) colorScheme.background.copy(alpha = 0.94f) else Color.Transparent,
        animationSpec = tween(200),
        label = "stickyTopBarBg"
    )

    val placeholderRes = if (state.isSeries) R.drawable.ic_series else R.drawable.ic_movie
    val streamsSectionIndex = remember(
        state.isSeries,
        state.seasons.size,
        state.episodes.size,
        state.genres.size,
        state.description,
        state.directorText,
        state.castText
    ) {
        computeStremioStreamsSectionIndex(state)
    }

    val bestPlayableStream = remember(state.filteredStreams) {
        state.filteredStreams.firstOrNull { !it.stream.isExternalOnly }
    }

    MyPlyrCinemaScreenBackground(accentColor = animatedGlow, modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 880.dp)
                    .align(Alignment.TopCenter),
                contentPadding = PaddingValues(bottom = 32.dp)
            ) {
                // 0. Hero Backdrop + Poster + Badges + Actions + Primary Play CTA
                item(key = "hero_header") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 320.dp)
                        ) {
                            MyPlyrPosterImage(
                                imageUrl = state.backdropUrl,
                                seriesTitleFallback = state.title,
                                contentDescription = state.title,
                                placeholderRes = placeholderRes,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .matchParentSize()
                                    .alpha(0.86f)
                            )
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .background(
                                        Brush.radialGradient(
                                            colors = listOf(animatedGlow.copy(alpha = 0.36f), Color.Transparent)
                                        )
                                    )
                            )
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Black.copy(alpha = 0.36f),
                                                colorScheme.background.copy(alpha = 0.58f),
                                                colorScheme.background
                                            )
                                        )
                                    )
                            )

                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .statusBarsPadding()
                                    .padding(start = 16.dp, end = 16.dp, top = 56.dp, bottom = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = colorScheme.surfaceContainerHigh,
                                    border = BorderStroke(1.5.dp, animatedGlow.copy(alpha = 0.6f)),
                                    shadowElevation = 12.dp,
                                    modifier = Modifier
                                        .width(104.dp)
                                        .aspectRatio(2f / 3f)
                                ) {
                                    MyPlyrPosterImage(
                                        imageUrl = state.posterUrl,
                                        seriesTitleFallback = state.title,
                                        contentDescription = state.title,
                                        placeholderRes = placeholderRes,
                                        contentScale = ContentScale.Crop,
                                        onBitmapLoaded = { bmp ->
                                            ambientAccentArgb = UiPolish.extractAmbientAccent(bmp, fallbackAccent)
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = state.title,
                                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                        color = colorScheme.onBackground,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (state.rating.isNotEmpty()) {
                                            MyPlyrBadgePill(
                                                text = bidiLtr("★ ${state.rating}"),
                                                containerColor = extras.gold.copy(alpha = 0.22f),
                                                contentColor = extras.gold,
                                                borderColor = extras.gold.copy(alpha = 0.45f)
                                            )
                                        }
                                        if (state.year.isNotEmpty()) {
                                            MyPlyrBadgePill(
                                                text = bidiLtr(state.year),
                                                containerColor = colorScheme.surfaceContainerHigh,
                                                contentColor = colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (state.runtime.isNotEmpty()) {
                                            MyPlyrBadgePill(
                                                text = bidiLtr(state.runtime),
                                                containerColor = colorScheme.surfaceContainerHigh,
                                                contentColor = colorScheme.onSurfaceVariant
                                            )
                                        }
                                        MyPlyrBadgePill(
                                            text = stringResource(if (state.isSeries) R.string.stremio_type_series else R.string.stremio_type_movie),
                                            containerColor = colorScheme.primary.copy(alpha = 0.16f),
                                            contentColor = colorScheme.primary
                                        )
                                        if (state.isContentWatched) {
                                            MyPlyrBadgePill(
                                                text = stringResource(R.string.stremio_watched_badge),
                                                containerColor = extras.successContainer,
                                                contentColor = extras.success
                                            )
                                        }
                                    }

                                    // Live Arabic Subtitles Status Pill
                                    ArabicSubStatusBadge(
                                        status = state.arabicSubStatus,
                                        count = state.arabicSubs.size,
                                        onClick = {
                                            if (state.arabicSubStatus == ArabicSubStatus.AVAILABLE && state.arabicSubs.isNotEmpty()) {
                                                showSubsPreviewDialog = true
                                            } else {
                                                actions.onOpenAddons()
                                            }
                                        }
                                    )

                                    // Library & Quick Addons Row
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = if (state.isInLibrary) colorScheme.primary.copy(alpha = 0.18f) else colorScheme.surfaceContainerHigh,
                                            border = BorderStroke(
                                                1.dp,
                                                if (state.isInLibrary) colorScheme.primary else colorScheme.outlineVariant
                                            ),
                                            modifier = Modifier
                                                .height(40.dp)
                                                .clip(CircleShape)
                                                .clickable {
                                                    UiPolish.performLightHaptic(hostView)
                                                    actions.onToggleLibrary()
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 14.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    painter = painterResource(if (state.isInLibrary) R.drawable.ic_star_filled else R.drawable.ic_star_outline),
                                                    contentDescription = null,
                                                    tint = if (state.isInLibrary) colorScheme.primary else colorScheme.onSurface,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                                Text(
                                                    text = stringResource(
                                                        if (state.isInLibrary) R.string.stremio_library_saved else R.string.stremio_library_add
                                                    ),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = if (state.isInLibrary) colorScheme.primary else colorScheme.onSurface
                                                )
                                            }
                                        }

                                        MyPlyrCircleIconButton(
                                            iconRes = R.drawable.ic_stremio_addon,
                                            contentDescription = stringResource(R.string.stremio_addons),
                                            onClick = {
                                                UiPolish.performLightHaptic(hostView)
                                                actions.onOpenAddons()
                                            },
                                            size = 40.dp,
                                            iconSize = 19.dp
                                        )

                                        AnimatedVisibility(visible = state.isMetaLoading, enter = fadeIn(), exit = fadeOut()) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(20.dp),
                                                strokeWidth = 2.dp,
                                                color = colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Primary Watch / Jump-to-Streams Hero CTA Row (kept inside hero_header to preserve LazyColumn item indices!)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (bestPlayableStream != null) {
                                Button(
                                    onClick = {
                                        UiPolish.performLightHaptic(hostView)
                                        actions.onStreamPlay(bestPlayableStream.stream)
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colorScheme.primary,
                                        contentColor = contrastForegroundFor(colorScheme.primary)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_play),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.stremio_play_best_stream),
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (bestPlayableStream.qualityBadge.isNotEmpty()) {
                                        val firstTag = bestPlayableStream.qualityBadge
                                            .split("·")
                                            .firstOrNull()
                                            ?.trim()
                                            .orEmpty()
                                        if (firstTag.isNotEmpty()) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Surface(
                                                shape = CircleShape,
                                                color = contrastForegroundFor(colorScheme.primary).copy(alpha = 0.18f)
                                            ) {
                                                Text(
                                                    text = bidiLtr(firstTag),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = contrastForegroundFor(colorScheme.primary),
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            FilledTonalButton(
                                onClick = {
                                    UiPolish.performLightHaptic(hostView)
                                    scope.launch {
                                        listState.animateScrollToItem(streamsSectionIndex)
                                    }
                                },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .then(if (bestPlayableStream == null) Modifier.fillMaxWidth() else Modifier)
                                    .height(48.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_stremio_bolt),
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.stremio_streams_quick_cta),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // 1. Genres & Synopsis & Cast/Director Block
                if (state.genres.isNotEmpty() || state.description.isNotEmpty() ||
                    state.directorText.isNotEmpty() || state.castText.isNotEmpty()
                ) {
                    item(key = "meta_details_block") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (state.genres.isNotEmpty()) {
                                val uniqueGenres = remember(state.genres) { state.genres.distinct() }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    itemsIndexed(
                                        items = uniqueGenres,
                                        key = { idx, genre -> "${idx}_$genre" }
                                    ) { _, genre ->
                                        MyPlyrBadgePill(
                                            text = genre,
                                            containerColor = colorScheme.surfaceContainer,
                                            contentColor = colorScheme.onSurfaceVariant,
                                            borderColor = colorScheme.outlineVariant.copy(alpha = 0.45f)
                                        )
                                    }
                                }
                            }

                            if (state.description.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.35f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .clickable { synopsisExpanded = !synopsisExpanded }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = state.description,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colorScheme.onSurfaceVariant,
                                            maxLines = if (synopsisExpanded) Int.MAX_VALUE else 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (state.description.length > 130) {
                                            Text(
                                                text = stringResource(
                                                    if (synopsisExpanded) R.string.stremio_synopsis_less else R.string.stremio_synopsis_more
                                                ),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }

                            if (state.directorText.isNotEmpty()) {
                                Text(
                                    text = state.directorText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant
                                )
                            }
                            if (state.castText.isNotEmpty()) {
                                Text(
                                    text = state.castText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // 2. Series Seasons & Episodes Section
                if (state.isSeries && state.seasons.isNotEmpty()) {
                    item(key = "seasons_strip") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MyPlyrSectionHeader(
                                title = stringResource(R.string.stremio_seasons_header),
                                trailingText = "${state.seasons.size}"
                            )
                            val seasonOptions = state.seasons.map { s ->
                                val lbl = if (s == 0) {
                                    context.getString(R.string.stremio_season_specials)
                                } else {
                                    context.getString(R.string.stremio_season_label, s)
                                }
                                s to lbl
                            }
                            MyPlyrFilterChipRow(
                                items = seasonOptions,
                                selected = state.selectedSeason,
                                onSelect = actions::onSelectSeason,
                                contentPadding = PaddingValues(horizontal = 0.dp)
                            )
                        }
                    }

                    item(key = "episodes_header") {
                        MyPlyrSectionHeader(
                            title = stringResource(R.string.stremio_episodes_header),
                            trailingText = "${state.episodes.size}",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }

                    itemsIndexed(
                        items = state.episodes,
                        key = { idx, ep -> "stremio_ep_${ep.episode.id}_${ep.episode.season}_${ep.episode.episode}_$idx" }
                    ) { _, epUi ->
                        StremioEpisodeCard(
                            item = epUi,
                            onClick = {
                                actions.onSelectEpisode(epUi.episode)
                                scope.launch {
                                    listState.animateScrollToItem(streamsSectionIndex)
                                }
                            },
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                        )
                    }
                }

                // 3. Streams Section Header & Filters
                item(key = "streams_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = state.streamsHeaderText.ifEmpty { stringResource(R.string.stremio_streams_header) },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (state.streamsCountText.isNotEmpty()) {
                                MyPlyrBadgePill(
                                    text = state.streamsCountText,
                                    containerColor = colorScheme.surfaceContainerHigh,
                                    contentColor = colorScheme.onSurfaceVariant
                                )
                            }
                            MyPlyrCircleIconButton(
                                iconRes = R.drawable.ic_refresh,
                                contentDescription = stringResource(R.string.stremio_streams_refresh),
                                onClick = {
                                    UiPolish.performLightHaptic(hostView)
                                    actions.onRefreshStreams()
                                },
                                size = 38.dp,
                                iconSize = 18.dp
                            )
                        }

                        if (state.totalRawStreamsCount > 0) {
                            val filterItems = listOf(
                                StremioModels.StreamFilter.ALL to stringResource(R.string.stremio_filter_all),
                                StremioModels.StreamFilter.UHD_4K to stringResource(R.string.stremio_filter_4k),
                                StremioModels.StreamFilter.FHD_1080P to stringResource(R.string.stremio_filter_1080p),
                                StremioModels.StreamFilter.DEBRID_DIRECT to stringResource(R.string.stremio_filter_debrid),
                                StremioModels.StreamFilter.MOST_SEEDERS to stringResource(R.string.stremio_filter_seeders)
                            )
                            MyPlyrFilterChipRow(
                                items = filterItems,
                                selected = state.activeStreamFilter,
                                onSelect = actions::onSelectStreamFilter,
                                contentPadding = PaddingValues(horizontal = 0.dp)
                            )
                        }
                    }
                }

                // Streams Loading Banner + Shimmer Skeletons
                if (state.isStreamsLoading) {
                    item(key = "streams_loading") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, colorScheme.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.2.dp,
                                        color = colorScheme.primary
                                    )
                                    Text(
                                        text = stringResource(R.string.stremio_streams_loading, maxOf(1, state.streamsLoadingRemaining)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (state.filteredStreams.isEmpty()) {
                                MyPlyrShimmerListPlaceholder(rowCount = 3)
                            }
                        }
                    }
                }

                // Stream Items / Empty States
                when {
                    state.filteredStreams.isNotEmpty() -> {
                        itemsIndexed(
                            items = state.filteredStreams,
                            key = { idx, item -> "stream_${item.addonName}_${item.title}_$idx" }
                        ) { _, streamUi ->
                            StremioStreamCard(
                                item = streamUi,
                                onPlay = {
                                    if (streamUi.stream.isExternalOnly) {
                                        externalDialogStream = streamUi.stream
                                    } else {
                                        actions.onStreamPlay(streamUi.stream)
                                    }
                                },
                                onDownload = { downloadDialogStream = streamUi.stream },
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                            )
                        }
                    }

                    state.totalRawStreamsCount > 0 -> {
                        item(key = "streams_filter_empty") {
                            MyPlyrEmptyStateCard(
                                iconRes = R.drawable.ic_stremio_addon,
                                title = stringResource(R.string.stremio_streams_filter_empty),
                                subtitle = "",
                                primaryLabel = stringResource(R.string.stremio_filter_all),
                                onPrimaryClick = { actions.onSelectStreamFilter(StremioModels.StreamFilter.ALL) }
                            )
                        }
                    }

                    !state.isStreamsLoading -> {
                        item(key = "streams_empty") {
                            MyPlyrEmptyStateCard(
                                iconRes = R.drawable.ic_stremio_addon,
                                title = stringResource(
                                    if (!state.hasEligibleStreamAddons) {
                                        R.string.stremio_streams_empty_no_addons_title
                                    } else {
                                        R.string.stremio_streams_empty_none_title
                                    }
                                ),
                                subtitle = stringResource(
                                    if (!state.hasEligibleStreamAddons) {
                                        R.string.stremio_streams_empty_no_addons_body
                                    } else {
                                        R.string.stremio_streams_empty_none_body
                                    }
                                ),
                                primaryLabel = stringResource(
                                    if (!state.hasEligibleStreamAddons) {
                                        R.string.stremio_install_stream_addons_btn
                                    } else {
                                        R.string.stremio_open_addons
                                    }
                                ),
                                onPrimaryClick = actions::onOpenAddons
                            )
                        }
                    }
                }

                item(key = "bottom_nav_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding())
                }
            }

            // Floating Scroll-Linked Top Bar
            Surface(
                color = toolbarAlpha,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MyPlyrCircleIconButton(
                            iconRes = R.drawable.ic_back,
                            contentDescription = stringResource(R.string.back),
                            onClick = {
                                UiPolish.performLightHaptic(hostView)
                                actions.onBack()
                            },
                            containerColor = if (showStickyToolbar) colorScheme.surfaceContainerHigh else Color.Black.copy(alpha = 0.45f),
                            iconTint = if (showStickyToolbar) colorScheme.onSurface else Color.White,
                            borderColor = if (showStickyToolbar) colorScheme.outlineVariant else Color.White.copy(alpha = 0.2f)
                        )
                        AnimatedVisibility(visible = showStickyToolbar, enter = fadeIn(), exit = fadeOut()) {
                            Text(
                                text = state.title,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (showStickyToolbar) {
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.45f))
                    }
                }
            }
        }
    }

    // Arabic Subtitles Preview Sheet
    if (showSubsPreviewDialog) {
        val previewLines = remember(state.arabicSubs) {
            state.arabicSubs.take(12).mapIndexed { i, sub ->
                val addon = sub.addonName.ifEmpty { sub.addonId.ifEmpty { "Stremio" } }
                val label = sub.label.ifEmpty { "العربية #${i + 1}" }
                addon to label
            }
        }
        Dialog(
            onDismissRequest = { showSubsPreviewDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.48f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { showSubsPreviewDialog = false }
                    ),
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 620.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                ) {
                    MyPlyrGlassSheetContainer(
                        title = stringResource(R.string.stremio_subs_preview_title, state.arabicSubs.size),
                        onClose = { showSubsPreviewDialog = false }
                    ) {
                        Column(
                            modifier = Modifier
                                .heightIn(max = 360.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            previewLines.forEach { (addon, label) ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = colorScheme.surfaceContainer,
                                    border = BorderStroke(1.dp, colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        MyPlyrBadgePill(
                                            text = addon,
                                            containerColor = extras.arabicBadgeBg,
                                            contentColor = extras.arabicBadgeText
                                        )
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    showSubsPreviewDialog = false
                                    actions.onOpenAddons()
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.stremio_subs_preview_open_addons))
                            }
                        }
                    }
                }
            }
        }
    }

    // Offline Stream Download Sheet
    val dlStream = downloadDialogStream
    if (dlStream != null) {
        val displayName = buildString {
            append(state.title)
            if (state.isSeries) {
                val selectedEp = state.episodes.firstOrNull { it.selected }
                if (selectedEp != null && selectedEp.code.isNotEmpty()) {
                    append(" · ").append(bidiLtr(selectedEp.code))
                }
            }
        }
        MyPlyrFormDialog(
            title = stringResource(R.string.stremio_download_dialog_title),
            confirmText = stringResource(R.string.stremio_download_with_ar_sub)
                .removePrefix("⬇️")
                .trim(),
            onConfirm = {
                downloadDialogStream = null
                actions.onStreamDownload(dlStream, true)
            },
            onDismiss = { downloadDialogStream = null }
        ) {
            Text(
                text = stringResource(R.string.stremio_download_dialog_msg, displayName),
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = {
                    downloadDialogStream = null
                    actions.onStreamDownload(dlStream, false)
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.stremio_download_video_only))
            }
        }
    }

    // External Stream Link Confirmation Dialog
    val extStream = externalDialogStream
    if (extStream != null) {
        MyPlyrConfirmDialog(
            title = stringResource(R.string.stremio_external_confirm_title),
            message = stringResource(R.string.stremio_external_confirm_body, extStream.externalUrl),
            confirmText = stringResource(R.string.stremio_external_open),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                externalDialogStream = null
                actions.onConfirmExternalStream(extStream)
            },
            onDismiss = { externalDialogStream = null }
        )
    }
}

@Composable
private fun ArabicSubStatusBadge(
    status: ArabicSubStatus,
    count: Int,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val (text, bg, fg) = when (status) {
        ArabicSubStatus.CHECKING -> Triple(
            stringResource(R.string.stremio_subs_checking),
            colorScheme.surfaceContainerHigh,
            colorScheme.onSurfaceVariant
        )
        ArabicSubStatus.AVAILABLE -> Triple(
            stringResource(R.string.stremio_subs_ar_available, count),
            extras.arabicBadgeBg,
            extras.arabicBadgeText
        )
        ArabicSubStatus.NO_ADDONS -> Triple(
            stringResource(R.string.stremio_subs_no_addons),
            colorScheme.surfaceContainerHigh,
            colorScheme.onSurfaceVariant
        )
        ArabicSubStatus.NONE -> Triple(
            stringResource(R.string.stremio_subs_ar_none),
            colorScheme.surfaceContainerHigh,
            colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
        )
    }
    Surface(
        shape = CircleShape,
        color = bg,
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun StremioEpisodeCard(
    item: StremioEpisodeUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    MyPlyrPressableCard(
        onClick = onClick,
        containerColor = if (item.selected) {
            blendSurfaceColor(colorScheme.surfaceContainerHigh, colorScheme.primary, 0.14f)
        } else {
            colorScheme.surfaceContainerLow
        },
        borderColor = if (item.selected) colorScheme.primary else colorScheme.outlineVariant.copy(alpha = 0.4f),
        borderWidth = if (item.selected) 1.5.dp else 1.dp,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .width(104.dp)
                    .aspectRatio(16f / 9f)
            ) {
                MyPlyrNetworkImage(
                    url = item.thumbnail,
                    contentDescription = item.title,
                    placeholderRes = R.drawable.ic_series,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.code.isNotEmpty()) {
                        MyPlyrBadgePill(
                            text = bidiLtr(item.code),
                            containerColor = colorScheme.primary.copy(alpha = 0.14f),
                            contentColor = colorScheme.primary
                        )
                    }
                    if (item.watched) {
                        MyPlyrBadgePill(
                            text = stringResource(R.string.stremio_watched_badge),
                            containerColor = extras.successContainer,
                            contentColor = extras.success
                        )
                    }
                    if (item.date.isNotEmpty()) {
                        Text(
                            text = bidiLtr(item.date),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.overview.isNotEmpty()) {
                    Text(
                        text = item.overview,
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StremioStreamCard(
    item: StremioStreamUi,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    val (iconRes, typeLabelRes, badgeBg, badgeFg) = when {
        item.isDirectPlayable -> Quadruple(
            R.drawable.ic_stremio_bolt,
            R.string.stremio_badge_direct,
            extras.successContainer,
            extras.success
        )
        item.isTorrent -> Quadruple(
            R.drawable.ic_stremio_torrent,
            R.string.stremio_badge_torrent,
            extras.warningContainer,
            extras.warning
        )
        item.isYoutube -> Quadruple(
            R.drawable.ic_play,
            R.string.stremio_badge_youtube,
            extras.dangerContainer,
            extras.danger
        )
        else -> Quadruple(
            R.drawable.ic_stremio_external,
            R.string.stremio_badge_external,
            colorScheme.surfaceContainerHighest,
            colorScheme.onSurfaceVariant
        )
    }

    val qualityTokens = remember(item.qualityBadge, item.isTorrent) {
        item.qualityBadge
            .split("·")
            .map { it.trim() }
            .filter { token ->
                token.isNotEmpty() &&
                    !(item.isTorrent && token.equals("P2P", ignoreCase = true))
            }
    }
    val fileSizeText = remember(item.stream) { item.stream.formatFileSize() }
    val cleanSubtitle = remember(item.subtitle, fileSizeText) {
        if (fileSizeText.isNotEmpty()) {
            item.subtitle
                .replace("\n💾 $fileSizeText", "")
                .replace("💾 $fileSizeText", "")
                .trim()
        } else {
            item.subtitle.trim()
        }
    }

    MyPlyrMediaListCard(
        title = item.title,
        subtitle = cleanSubtitle.takeIf { it.isNotEmpty() },
        metaLine = item.addonName.takeIf { it.isNotEmpty() },
        accentStripeColor = badgeFg,
        onClick = onPlay,
        modifier = modifier,
        leadingContent = {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = badgeBg,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = badgeFg,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
        },
        badgesContent = {
            MyPlyrBadgePill(
                text = stringResource(typeLabelRes),
                containerColor = badgeBg,
                contentColor = badgeFg
            )
            qualityTokens.forEach { token ->
                val lower = token.lowercase()
                val (qBg, qFg) = when {
                    lower.contains("4k") || lower.contains("2160") ->
                        extras.gold.copy(alpha = 0.20f) to extras.gold
                    lower.contains("dv") || lower.contains("hdr") || lower.contains("atmos") ->
                        extras.seriesAccent.copy(alpha = 0.16f) to extras.seriesAccent
                    lower.contains("cached") ->
                        extras.successContainer to extras.success
                    else ->
                        colorScheme.primary.copy(alpha = 0.14f) to colorScheme.primary
                }
                MyPlyrBadgePill(
                    text = bidiLtr(token),
                    containerColor = qBg,
                    contentColor = qFg
                )
            }
            if (fileSizeText.isNotEmpty()) {
                MyPlyrBadgePill(
                    text = bidiLtr(fileSizeText),
                    containerColor = colorScheme.surfaceContainerHigh,
                    contentColor = colorScheme.onSurfaceVariant,
                    borderColor = colorScheme.outlineVariant
                )
            }
            if (item.seeders > 0) {
                MyPlyrBadgePill(
                    text = bidiLtr(stringResource(R.string.stremio_seeders_fmt, item.seeders)),
                    containerColor = extras.infoContainer,
                    contentColor = extras.info
                )
            }
        },
        trailingContent = {
            if (item.isDirectPlayable) {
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
                    size = 40.dp,
                    iconSize = 18.dp
                )
            } else {
                Surface(
                    shape = CircleShape,
                    color = colorScheme.primary.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_play),
                            contentDescription = stringResource(R.string.a11y_play),
                            tint = colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    )
}

internal fun computeStremioStreamsSectionIndex(state: StremioDetailsUiState): Int {
    var idx = 1 // hero_header
    val hasMetaDetails = state.genres.isNotEmpty() ||
        state.description.isNotEmpty() ||
        state.directorText.isNotEmpty() ||
        state.castText.isNotEmpty()
    if (hasMetaDetails) idx++
    if (state.isSeries && state.seasons.isNotEmpty()) {
        idx++ // seasons_strip
        idx += 1 + state.episodes.size // episodes_header + episode items
    }
    return idx
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
