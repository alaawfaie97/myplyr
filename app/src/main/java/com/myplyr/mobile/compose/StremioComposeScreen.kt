package com.myplyr.mobile.compose

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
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
import com.myplyr.mobile.StremioAdapters
import com.myplyr.mobile.StremioModels
import com.myplyr.mobile.TraktClient
import com.myplyr.mobile.UiPolish
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

data class StremioPosterUi(
    val meta: StremioModels.MetaPreview,
    val title: String,
    val posterUrl: String,
    val year: String,
    val rating: String,
    val isSeries: Boolean,
    val isWatched: Boolean
)

data class StremioContinueUi(
    val item: StremioModels.ContinueWatchingItem,
    val title: String,
    val posterUrl: String,
    val epCode: String,
    val progressPct: Int,
    val isSeries: Boolean
)

data class StremioShelfUi(
    val shelf: StremioAdapters.ShelfItem,
    val title: String,
    val subtitle: String,
    val items: List<StremioPosterUi>
)

data class StremioChipUi(
    val id: String,
    val label: String
)

data class StremioStatePanelUi(
    val iconRes: Int,
    val title: String,
    val body: String,
    val primaryLabel: String?,
    val secondaryLabel: String?
)

data class StremioSettingsSnapshot(
    val streamingServerUrl: String = "",
    val p2pEnabled: Boolean = true,
    val autoFetchSubsEnabled: Boolean = true,
    val preferredSubLang: String = "ar",
    val torrentCacheMaxMb: Int = 2048,
    val cacheUsageText: String = "..."
)

data class StremioUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val mode: String = "discover", // "discover", "movie", "series", "library"
    val inSearchMode: Boolean = false,
    val searchQueryInput: String = "",
    val searchHeaderText: String = "",
    val continueWatching: List<StremioContinueUi> = emptyList(),
    val shelves: List<StremioShelfUi> = emptyList(),
    val catalogChips: List<StremioChipUi> = emptyList(),
    val activeCatalogKey: String = "",
    val genreChips: List<StremioChipUi> = emptyList(),
    val activeGenre: String = "",
    val showTypeBadgeInGrid: Boolean = false,
    val gridItems: List<StremioPosterUi> = emptyList(),
    val canLoadMore: Boolean = false,
    val isLoadingCenter: Boolean = false,
    val loadingCenterText: String = "",
    val isLoadingMore: Boolean = false,
    val statePanel: StremioStatePanelUi? = null,
    val settingsSnapshot: StremioSettingsSnapshot = StremioSettingsSnapshot()
)

interface StremioScreenActions {
    fun onBack()
    fun onOpenAddons()
    fun onOpenLanSync()
    fun onOpenTrakt()
    fun onRefresh()
    fun onSearchInputChanged(query: String)
    fun onSearchSubmitted(query: String)
    fun onSelectMode(mode: String)
    fun onSelectCatalog(catalogKey: String)
    fun onSelectGenre(genre: String)
    fun onSeeAllShelf(shelf: StremioAdapters.ShelfItem)
    fun onPosterClick(item: StremioModels.MetaPreview)
    fun onContinueClick(item: StremioModels.ContinueWatchingItem)
    fun onRemoveContinueWatching(item: StremioModels.ContinueWatchingItem)
    fun onLoadMore()
    fun onStatePrimaryAction()
    fun onStateSecondaryAction()
    fun onSaveStremioSettings(
        serverUrl: String,
        p2pEnabled: Boolean,
        autoSubs: Boolean,
        preferredLang: String,
        torrentCacheMaxMb: Int
    )
    fun onClearTorrentCache()
    fun onRefreshTorrentCacheUsage()
}

class StremioComposeController internal constructor(
    private val uiState: MutableState<StremioUiState>
) {
    fun updateState(newState: StremioUiState) {
        uiState.value = newState
    }
}

object StremioComposeHost {

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: StremioUiState,
        actions: StremioScreenActions
    ): StremioComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                StremioComposeScreen(state = state, actions = actions)
            }
        }
        return StremioComposeController(uiState)
    }

    @JvmStatic
    fun mapPosters(
        context: Context,
        list: @JvmSuppressWildcards List<StremioModels.MetaPreview>
    ): List<StremioPosterUi> {
        val trakt = TraktClient.get(context)
        val connected = trakt.isConnected
        return list.map { m ->
            val rawRating = m.imdbRating.trim()
            val validRating = if (rawRating.isNotEmpty() && rawRating != "0" && rawRating != "0.0" && !rawRating.equals("n/a", true)) {
                rawRating
            } else ""
            StremioPosterUi(
                meta = m,
                title = m.name,
                posterUrl = m.poster,
                year = m.extractYear(),
                rating = validRating,
                isSeries = "series".equals(m.type, ignoreCase = true),
                isWatched = connected && trakt.isWatched(m.type, m.id)
            )
        }
    }

    @JvmStatic
    fun mapContinueWatching(
        list: @JvmSuppressWildcards List<StremioModels.ContinueWatchingItem>
    ): List<StremioContinueUi> = list.map { cw ->
        StremioContinueUi(
            item = cw,
            title = cw.title.ifEmpty { cw.stremioId },
            posterUrl = cw.poster,
            epCode = cw.shortEpisodeCode(),
            progressPct = cw.progressPercent(),
            isSeries = "series".equals(cw.type, ignoreCase = true)
        )
    }
}

@Composable
private fun StremioComposeScreen(
    state: StremioUiState,
    actions: StremioScreenActions
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val config = LocalConfiguration.current
    val scope = rememberCoroutineScope()

    val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
    val spanCount = when {
        config.screenWidthDp >= 840 -> 6
        isLandscape || config.screenWidthDp >= 600 -> 5
        else -> 3
    }

    val discoverListState = rememberLazyListState()
    val gridState = rememberLazyGridState()

    val showDiscoverScrollTop by remember {
        derivedStateOf { discoverListState.firstVisibleItemIndex >= 2 }
    }
    val showGridScrollTop by remember(spanCount) {
        derivedStateOf { gridState.firstVisibleItemIndex >= spanCount * 2 }
    }
    val isDiscoverVisible = state.mode == "discover" && !state.inSearchMode
    val showScrollTop = if (isDiscoverVisible) showDiscoverScrollTop else showGridScrollTop

    // Infinite scroll trigger for catalog grid
    LaunchedEffect(gridState, state.canLoadMore, state.isLoadingMore, state.gridItems.size, state.inSearchMode) {
        if (state.inSearchMode || !state.canLoadMore || state.isLoadingMore || state.gridItems.isEmpty()) {
            return@LaunchedEffect
        }
        snapshotFlow {
            val layoutInfo = gridState.layoutInfo
            val total = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 4
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd) {
                actions.onLoadMore()
            }
        }
    }

    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var removeCwConfirmItem by remember { mutableStateOf<StremioModels.ContinueWatchingItem?>(null) }

    val heroItem = remember(state.shelves) {
        state.shelves.firstOrNull { it.items.isNotEmpty() }?.items?.firstOrNull()
    }
    var heroAccent by remember(heroItem?.meta?.id, colorScheme.primary) {
        mutableStateOf(colorScheme.primary)
    }

    MyPlyrCinemaScreenBackground(accentColor = heroAccent, modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                MyPlyrTopBar(
                    title = stringResource(R.string.stremio_title),
                    subtitle = stringResource(R.string.stremio_subtitle_cinema),
                    onBack = actions::onBack,
                    isGlass = true,
                    showBottomDivider = true,
                    actions = {
                        MyPlyrCircleIconButton(
                            iconRes = R.drawable.ic_stremio_addon,
                            contentDescription = stringResource(R.string.stremio_addons),
                            onClick = actions::onOpenAddons
                        )
                        MyPlyrCircleIconButton(
                            iconRes = R.drawable.ic_settings,
                            contentDescription = stringResource(R.string.stremio_settings),
                            onClick = {
                                actions.onRefreshTorrentCacheUsage()
                                showSettingsDialog = true
                            }
                        )
                        Box {
                            var menuFocused by remember { mutableStateOf(false) }
                            Surface(
                                shape = CircleShape,
                                color = colorScheme.surfaceContainerHigh,
                                border = BorderStroke(
                                    if (menuFocused) 2.dp else 1.dp,
                                    if (menuFocused) extras.focusRing else colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .size(40.dp)
                                    .onFocusChanged { menuFocused = it.isFocused }
                                    .clip(CircleShape)
                                    .clickable {
                                        UiPolish.performLightHaptic(hostView)
                                        showOverflowMenu = true
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = stringResource(R.string.stremio_menu_overflow_desc),
                                        tint = colorScheme.onSurface,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.stremio_menu_lan_sync)) },
                                    onClick = {
                                        showOverflowMenu = false
                                        actions.onOpenLanSync()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.stremio_menu_trakt)) },
                                    onClick = {
                                        showOverflowMenu = false
                                        actions.onOpenTrakt()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.iptv_refresh)) },
                                    onClick = {
                                        showOverflowMenu = false
                                        actions.onRefresh()
                                    }
                                )
                            }
                        }
                    }
                )

                MyPlyrSearchBar(
                    query = state.searchQueryInput,
                    onQueryChange = actions::onSearchInputChanged,
                    placeholder = stringResource(R.string.stremio_search_hint),
                    onSearchAction = { actions.onSearchSubmitted(state.searchQueryInput.trim()) },
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                )

                MyPlyrSegmentedTabs(
                    items = listOf(
                        "discover" to stringResource(R.string.stremio_tab_discover),
                        "movie" to stringResource(R.string.stremio_tab_movies),
                        "series" to stringResource(R.string.stremio_tab_series),
                        "library" to stringResource(R.string.stremio_tab_library)
                    ),
                    selected = state.mode,
                    onSelect = actions::onSelectMode,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                )

                if (!state.inSearchMode && (state.mode == "movie" || state.mode == "series") && state.catalogChips.isNotEmpty()) {
                    MyPlyrFilterChipRow(
                        items = state.catalogChips.map { it.id to it.label },
                        selected = state.activeCatalogKey,
                        onSelect = actions::onSelectCatalog,
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        modifier = Modifier.padding(vertical = 3.dp)
                    )
                    if (state.genreChips.isNotEmpty()) {
                        MyPlyrFilterChipRow(
                            items = state.genreChips.map { it.id to it.label },
                            selected = state.activeGenre,
                            onSelect = actions::onSelectGenre,
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            modifier = Modifier.padding(vertical = 3.dp)
                        )
                    }
                }

                if (state.inSearchMode && state.searchHeaderText.isNotEmpty()) {
                    Text(
                        text = state.searchHeaderText,
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    when {
                        state.isLoadingCenter && state.shelves.isEmpty() && state.gridItems.isEmpty() -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                MyPlyrShimmerPosterRow(itemCount = 3, cardWidth = 132.dp)
                                MyPlyrShimmerPosterRow(itemCount = 3, cardWidth = 132.dp)
                            }
                        }

                        state.statePanel != null -> {
                            val sp = state.statePanel
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .navigationBarsPadding()
                                    .imePadding()
                                    .padding(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                MyPlyrEmptyStateCard(
                                    iconRes = sp.iconRes,
                                    title = sp.title,
                                    subtitle = sp.body,
                                    primaryLabel = sp.primaryLabel,
                                    onPrimaryClick = sp.primaryLabel?.let { actions::onStatePrimaryAction },
                                    secondaryLabel = sp.secondaryLabel,
                                    onSecondaryClick = sp.secondaryLabel?.let { actions::onStateSecondaryAction }
                                )
                            }
                        }

                        isDiscoverVisible -> {
                            LazyColumn(
                                state = discoverListState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .imePadding(),
                                contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp)
                            ) {
                                // Discover Hero Spotlight Banner
                                if (heroItem != null) {
                                    item(key = "discover_hero_spotlight") {
                                        val heroTypeLabel = stringResource(
                                            if (heroItem.isSeries) R.string.stremio_type_series else R.string.stremio_type_movie
                                        )
                                        val heroSubParts = buildList {
                                            add(heroTypeLabel)
                                            if (heroItem.year.isNotEmpty()) add(bidiLtr(heroItem.year))
                                            add(stringResource(R.string.stremio_hero_watch_now))
                                        }.joinToString(" • ")
                                        val heroBadge = if (heroItem.rating.isNotEmpty()) {
                                            "${stringResource(R.string.stremio_hero_featured)}  ${bidiLtr("★ ${heroItem.rating}")}"
                                        } else {
                                            stringResource(R.string.stremio_hero_featured)
                                        }
                                        MyPlyrHeroSpotlightCard(
                                            title = heroItem.title,
                                            subtitle = heroSubParts,
                                            imageUrl = heroItem.meta.background.ifEmpty { heroItem.posterUrl },
                                            seriesTitleFallback = heroItem.title,
                                            badgeText = heroBadge,
                                            accentColor = heroAccent,
                                            onAccentExtracted = { heroAccent = it },
                                            actionContentDescription = stringResource(R.string.stremio_hero_watch_now),
                                            height = if (isLandscape) 172.dp else 204.dp,
                                            onClick = { actions.onPosterClick(heroItem.meta) },
                                            modifier = Modifier.padding(horizontal = 14.dp)
                                        )
                                    }
                                }

                                if (state.continueWatching.isNotEmpty()) {
                                    item(key = "cw_shelf") {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            val cleanCwTitle = stringResource(R.string.stremio_continue_watching_title)
                                                .removePrefix("▶")
                                                .trim()
                                            MyPlyrSectionHeader(
                                                title = cleanCwTitle,
                                                iconRes = R.drawable.ic_play,
                                                showTrailingChevron = false,
                                                modifier = Modifier.padding(horizontal = 14.dp)
                                            )
                                            LazyRow(
                                                contentPadding = PaddingValues(horizontal = 14.dp),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                itemsIndexed(
                                                    items = state.continueWatching,
                                                    key = { idx, cw -> "cw_${cw.item.stremioId}_$idx" }
                                                ) { _, cwUi ->
                                                    StremioContinueCard(
                                                        item = cwUi,
                                                        onClick = { actions.onContinueClick(cwUi.item) },
                                                        onLongClick = { removeCwConfirmItem = cwUi.item },
                                                        onQuickRemove = { actions.onRemoveContinueWatching(cwUi.item) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                itemsIndexed(
                                    items = state.shelves,
                                    key = { idx, sh -> "shelf_${sh.shelf.addon.transportUrl}_${sh.shelf.catalog.id}_$idx" }
                                ) { _, shelfUi ->
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Column(modifier = Modifier.padding(horizontal = 14.dp)) {
                                            MyPlyrSectionHeader(
                                                title = shelfUi.title,
                                                trailingText = stringResource(R.string.stremio_see_all),
                                                onTrailingClick = { actions.onSeeAllShelf(shelfUi.shelf) }
                                            )
                                            if (shelfUi.subtitle.isNotEmpty()) {
                                                Text(
                                                    text = shelfUi.subtitle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = extras.textTertiary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(start = 10.dp)
                                                )
                                            }
                                        }
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 14.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            itemsIndexed(
                                                items = shelfUi.items,
                                                key = { idx, p -> "sh_p_${p.meta.id}_$idx" }
                                            ) { _, posterUi ->
                                                StremioPosterCard(
                                                    item = posterUi,
                                                    showTypeBadge = false,
                                                    onClick = { actions.onPosterClick(posterUi.meta) },
                                                    modifier = Modifier.width(132.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                item(key = "discover_nav") {
                                    Spacer(modifier = Modifier.navigationBarsPadding())
                                }
                            }
                        }

                        else -> {
                            LazyVerticalGrid(
                                state = gridState,
                                columns = GridCells.Fixed(spanCount),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .imePadding(),
                                contentPadding = PaddingValues(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = 6.dp,
                                    bottom = 96.dp
                                ),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                itemsIndexed(
                                    items = state.gridItems,
                                    key = { idx, p -> "grid_${p.meta.type}_${p.meta.id}_$idx" }
                                ) { _, posterUi ->
                                    StremioPosterCard(
                                        item = posterUi,
                                        showTypeBadge = state.showTypeBadgeInGrid,
                                        onClick = { actions.onPosterClick(posterUi.meta) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                if (state.canLoadMore) {
                                    item(span = { GridItemSpan(spanCount) }, key = "load_more_btn") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            OutlinedButton(
                                                onClick = actions::onLoadMore,
                                                enabled = !state.isLoadingMore,
                                                shape = CircleShape
                                            ) {
                                                Text(stringResource(R.string.stremio_load_more))
                                                if (state.isLoadingMore) {
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(16.dp),
                                                        strokeWidth = 2.dp
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                item(span = { GridItemSpan(spanCount) }, key = "grid_nav_pad") {
                                    Spacer(modifier = Modifier.navigationBarsPadding())
                                }
                            }
                        }
                    }

                    // Centered Glass Loading Overlay
                    androidx.compose.animation.AnimatedVisibility(
                        visible = state.isLoadingCenter,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = extras.glassElevated,
                            border = BorderStroke(1.dp, extras.glassStroke),
                            shadowElevation = 10.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = colorScheme.primary,
                                    strokeWidth = 2.6.dp,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = state.loadingCenterText.ifEmpty { stringResource(R.string.stremio_loading_discover) },
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colorScheme.onSurface
                                )
                            }
                        }
                    }

                    // Scroll-to-Top Floating Pill
                    androidx.compose.animation.AnimatedVisibility(
                        visible = showScrollTop,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(18.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = extras.glassElevated,
                            border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.55f)),
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .clickable {
                                    UiPolish.performLightHaptic(hostView)
                                    scope.launch {
                                        if (isDiscoverVisible) {
                                            discoverListState.animateScrollToItem(0)
                                        } else {
                                            gridState.animateScrollToItem(0)
                                        }
                                    }
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_stremio_arrow_up),
                                    contentDescription = stringResource(R.string.stremio_scroll_top_desc),
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Long-press Continue Watching Remove Confirmation
    val cwRem = removeCwConfirmItem
    if (cwRem != null) {
        val label = cwRem.title.ifEmpty { cwRem.stremioId }
        MyPlyrConfirmDialog(
            title = stringResource(R.string.stremio_continue_remove_title),
            message = stringResource(R.string.stremio_continue_remove_msg, label),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            isDestructive = true,
            onConfirm = {
                removeCwConfirmItem = null
                actions.onRemoveContinueWatching(cwRem)
            },
            onDismiss = { removeCwConfirmItem = null }
        )
    }

    // Stremio Settings Sheet
    if (showSettingsDialog) {
        StremioSettingsComposeDialog(
            snapshot = state.settingsSnapshot,
            onDismiss = { showSettingsDialog = false },
            onSave = { srv, p2p, subs, lang, maxMb ->
                showSettingsDialog = false
                actions.onSaveStremioSettings(srv, p2p, subs, lang, maxMb)
            },
            onClearCache = actions::onClearTorrentCache,
            onOpenLanSync = {
                showSettingsDialog = false
                actions.onOpenLanSync()
            },
            onOpenTrakt = {
                showSettingsDialog = false
                actions.onOpenTrakt()
            }
        )
    }
}

@Composable
private fun StremioContinueCard(
    item: StremioContinueUi,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onQuickRemove: () -> Unit
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val placeholderRes = if (item.isSeries) R.drawable.ic_series else R.drawable.ic_movie
    val epChip = remember(item.epCode) {
        if (item.epCode.isNotEmpty()) bidiLtr(item.epCode) else null
    }
    val pctBadge = remember(item.progressPct) { bidiLtr("${item.progressPct}%") }

    MyPlyrPosterCard(
        title = item.title,
        subtitle = pctBadge,
        imageUrl = item.posterUrl,
        seriesTitleFallback = item.title,
        badgeText = epChip,
        progressFraction = (item.progressPct / 100f).coerceIn(0f, 1f),
        aspectRatio = 16f / 10f,
        placeholderRes = placeholderRes,
        overlayTitle = true,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier.width(208.dp),
        topEndExtra = {
            MyPlyrCircleIconButton(
                iconRes = R.drawable.ic_close,
                contentDescription = stringResource(R.string.delete),
                onClick = {
                    UiPolish.performLightHaptic(hostView)
                    onQuickRemove()
                },
                containerColor = Color.Black.copy(alpha = 0.62f),
                iconTint = Color.White,
                borderColor = Color.White.copy(alpha = 0.25f),
                size = 34.dp,
                iconSize = 15.dp
            )
        }
    )
}

@Composable
private fun StremioPosterCard(
    item: StremioPosterUi,
    showTypeBadge: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val placeholderRes = if (item.isSeries) R.drawable.ic_series else R.drawable.ic_movie

    MyPlyrPosterCard(
        title = item.title,
        subtitle = if (item.year.isNotEmpty()) bidiLtr(item.year) else null,
        imageUrl = item.posterUrl,
        seriesTitleFallback = item.title,
        rating = item.rating.takeIf { it.isNotEmpty() },
        badgeText = if (showTypeBadge) {
            stringResource(if (item.isSeries) R.string.stremio_type_series else R.string.stremio_type_movie)
        } else null,
        badgeContainerColor = if (item.isSeries) extras.seriesAccent.copy(alpha = 0.90f) else colorScheme.primary.copy(alpha = 0.90f),
        isWatched = item.isWatched,
        aspectRatio = 2f / 3f,
        contentScale = ContentScale.Crop,
        placeholderRes = placeholderRes,
        overlayTitle = true,
        onClick = onClick,
        modifier = modifier
    )
}

@Composable
private fun StremioSettingsComposeDialog(
    snapshot: StremioSettingsSnapshot,
    onDismiss: () -> Unit,
    onSave: (serverUrl: String, p2p: Boolean, autoSubs: Boolean, lang: String, maxMb: Int) -> Unit,
    onClearCache: () -> Unit,
    onOpenLanSync: () -> Unit,
    onOpenTrakt: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    var serverUrl by remember(snapshot.streamingServerUrl) { mutableStateOf(snapshot.streamingServerUrl) }
    var p2pEnabled by remember(snapshot.p2pEnabled) { mutableStateOf(snapshot.p2pEnabled) }
    var autoSubs by remember(snapshot.autoFetchSubsEnabled) { mutableStateOf(snapshot.autoFetchSubsEnabled) }
    var prefLang by remember(snapshot.preferredSubLang) { mutableStateOf(snapshot.preferredSubLang) }
    var maxMb by remember(snapshot.torrentCacheMaxMb) { mutableIntStateOf(snapshot.torrentCacheMaxMb) }

    val langs = listOf(
        "ar" to stringResource(R.string.stremio_settings_lang_ar),
        "en" to stringResource(R.string.stremio_settings_lang_en),
        "fr" to stringResource(R.string.stremio_settings_lang_fr),
        "tr" to stringResource(R.string.stremio_settings_lang_tr),
        "all" to stringResource(R.string.stremio_settings_lang_all)
    )
    val cacheOptions = listOf(
        512 to bidiLtr("512 MB"),
        1024 to bidiLtr("1 GB"),
        2048 to bidiLtr("2 GB"),
        4096 to bidiLtr("4 GB"),
        8192 to bidiLtr("8 GB")
    )
    val closestCacheMb = (cacheOptions.minByOrNull { kotlin.math.abs(it.first - maxMb) } ?: cacheOptions[2]).first

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.48f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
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
                    title = stringResource(R.string.stremio_settings_title),
                    onClose = onDismiss
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .imePadding(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MyPlyrTextField(
                            value = serverUrl,
                            onValueChange = { serverUrl = it },
                            label = stringResource(R.string.stremio_settings_server_label),
                            placeholder = "http://127.0.0.1:11470",
                            isLtrValue = true,
                            leadingIconRes = R.drawable.ic_copy_link
                        )

                        // Toggle Card: P2P Engine
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            stringResource(R.string.stremio_settings_p2p_label),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colorScheme.onSurface
                                        )
                                        Text(
                                            stringResource(R.string.stremio_settings_p2p_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(checked = p2pEnabled, onCheckedChange = { p2pEnabled = it })
                                }

                                HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.55f))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            stringResource(R.string.stremio_settings_auto_subs_label),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colorScheme.onSurface
                                        )
                                        Text(
                                            stringResource(R.string.stremio_settings_auto_subs_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(checked = autoSubs, onCheckedChange = { autoSubs = it })
                                }
                            }
                        }

                        // Preferred Language Chip Strip
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                stringResource(R.string.stremio_settings_sub_lang_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = colorScheme.onSurface
                            )
                            MyPlyrFilterChipRow(
                                items = langs,
                                selected = langs.firstOrNull { it.first.equals(prefLang, true) }?.first ?: "ar",
                                onSelect = { prefLang = it },
                                contentPadding = PaddingValues(horizontal = 0.dp)
                            )
                        }

                        // Cache Limit Chip Strip & Clear Cache
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    stringResource(R.string.stremio_settings_cache_label),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colorScheme.onSurface
                                )
                                MyPlyrFilterChipRow(
                                    items = cacheOptions,
                                    selected = closestCacheMb,
                                    onSelect = { maxMb = it },
                                    contentPadding = PaddingValues(horizontal = 0.dp)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.stremio_settings_cache_current,
                                            bidiLtr(snapshot.cacheUsageText)
                                        ),
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        color = colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Surface(
                                        shape = CircleShape,
                                        color = extras.dangerContainer,
                                        border = BorderStroke(1.dp, extras.danger.copy(alpha = 0.45f)),
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable(onClick = onClearCache)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.stremio_settings_cache_clear)
                                                .removePrefix("🧹")
                                                .trim(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = extras.danger,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Sync & Account Shortcuts
                        Text(
                            stringResource(R.string.stremio_settings_tools_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onOpenLanSync,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = stringResource(R.string.stremio_menu_lan_sync)
                                        .removePrefix("📱")
                                        .trim(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = onOpenTrakt,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = stringResource(R.string.stremio_menu_trakt)
                                        .removePrefix("📺")
                                        .trim(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Button(
                            onClick = { onSave(serverUrl.trim(), p2pEnabled, autoSubs, prefLang, maxMb) },
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colorScheme.primary,
                                contentColor = contrastForegroundFor(colorScheme.primary)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.save),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}
