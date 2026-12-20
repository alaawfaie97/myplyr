package com.myplyr.mobile.compose

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.myplyr.mobile.ArabicContent
import com.myplyr.mobile.HistoryStore
import com.myplyr.mobile.IptvModels
import com.myplyr.mobile.IptvStore
import com.myplyr.mobile.IptvTitleFormatter
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.UiPolish
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.Locale

@Immutable
data class IptvBrowseCategoryChipUi(
    val category: IptvModels.Category,
    val id: String,
    val label: String,
    val selected: Boolean,
    val locked: Boolean
)

@Immutable
data class IptvBrowseBouquetUi(
    val id: String,
    val name: String,
    val count: Int
)

@Immutable
data class IptvBrowsePinPromptUi(
    val requestSeq: Int,
    val categoryName: String
)

@Immutable
data class IptvBrowseItemUi(
    val item: IptvModels.Item,
    val title: String,
    val subtitle: String,
    val rating: String,
    val tagBadge: String,
    val arabicBadge: String,
    val isLive: Boolean,
    val isSeries: Boolean,
    val isFavorite: Boolean,
    val canFavoriteInRow: Boolean,
    val watchPercent: Int,
    val isWatched: Boolean,
    val hasEpg: Boolean,
    val catchUpBadge: String?,
    val iconUrl: String,
    val placeholderRes: Int
)

@Immutable
data class IptvBrowseStatePanelUi(
    val iconRes: Int,
    val title: String,
    val body: String,
    val primaryLabel: String?,
    val secondaryLabel: String?
)

@Immutable
data class IptvBrowseUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val title: String = "",
    val subtitle: String = "",
    val isM3u: Boolean = false,
    val isArabicEdition: Boolean = ArabicContent.enabled(),
    val arabicFilterActive: Boolean = false,
    val currentSection: String = "live",
    val isGridMode: Boolean = false,
    val searchQuery: String = "",
    val searchAllSections: Boolean = false,
    val inSearchMode: Boolean = false,
    val categoriesCount: Int = 0,
    val categoryStrip: List<IptvBrowseCategoryChipUi> = emptyList(),
    val currentSort: Int = 0,
    val hasLocalIndex: Boolean = false,
    val items: List<IptvBrowseItemUi> = emptyList(),
    val isLoading: Boolean = false,
    val loadingText: String = "",
    val moreAvailable: Boolean = false,
    val isAppendingPage: Boolean = false,
    val shouldAutoPrefetchMore: Boolean = false,
    val statePanel: IptvBrowseStatePanelUi? = null,
    val scrollToTopSeq: Int = 0,
    val heavyAllConfirmCategory: IptvModels.Category? = null,
    val pinPrompt: IptvBrowsePinPromptUi? = null,
    val itemOptionsTarget: IptvModels.Item? = null,
    val activeBouquetId: String? = null,
    val bouquets: List<IptvBrowseBouquetUi> = emptyList()
)

class IptvBrowseBadgeSnapshot(
    val favoriteUrls: Set<String>,
    val favoriteSeriesIds: Set<String>,
    val favoriteCkeys: Set<String>,
    val watchProgressPct: Map<String, Int>,
    val hasSeriesProgress: Boolean,
    val categoryArabicBadges: Map<String, String>
) {
    fun isFavorite(item: IptvModels.Item?): Boolean {
        if (item == null) return false
        if ("series".equals(item.type, ignoreCase = true)) {
            val sid = item.id?.trim().orEmpty()
            return sid.isNotEmpty() && favoriteSeriesIds.contains(sid)
        }
        val url = item.streamUrl?.trim().orEmpty()
        if (url.isNotEmpty() && favoriteUrls.contains(url)) {
            return true
        }
        val id = item.id?.trim().orEmpty()
        val type = item.type?.trim().orEmpty()
        if (id.isNotEmpty() && type.isNotEmpty()) {
            val keyLower = type.lowercase(Locale.ROOT) + "_" + id
            if (favoriteCkeys.contains(keyLower)) {
                return true
            }
        }
        return false
    }

    fun resolveWatchProgress(
        item: IptvModels.Item?,
        info: IptvTitleFormatter.DisplayInfo?
    ): Int {
        if (item == null || watchProgressPct.isEmpty()) return -1
        val url = item.streamUrl?.trim().orEmpty()
        if (url.isNotEmpty()) {
            watchProgressPct[url]?.let { return it }
        }
        val id = item.id?.trim().orEmpty()
        val type = item.type?.trim().orEmpty()
        if (id.isNotEmpty() && type.isNotEmpty()) {
            val typeLower = type.lowercase(Locale.ROOT)
            watchProgressPct["iptv:$typeLower:$id"]?.let { return it }
            if (typeLower == "movie") {
                watchProgressPct["iptv:vod:$id"]?.let { return it }
            }
        }
        if (hasSeriesProgress && "series".equals(item.type, ignoreCase = true)) {
            val nameTrim = item.name?.trim().orEmpty()
            if (nameTrim.isNotEmpty()) {
                watchProgressPct["series:${nameTrim.lowercase(Locale.ROOT)}"]?.let { return it }
            }
            if (info != null && info.cleanTitle.isNotEmpty()) {
                watchProgressPct["series_clean:${info.cleanTitle.lowercase(Locale.ROOT)}"]?.let { return it }
            }
        }
        return -1
    }
}

interface IptvBrowseActions {
    fun onBack()
    fun onLaunchMultiView()
    fun onToggleGridMode()
    fun onToggleArabicFilter()
    fun onOpenPrepDialog()
    fun onConfirmLoadAll()
    fun onRefreshSection()
    fun onSearchQueryChange(query: String)
    fun onSearchSubmit(query: String)
    fun onToggleSearchScope()
    fun onSelectSection(section: String)
    fun onOpenCategoriesSheet()
    fun onSelectCategory(category: IptvModels.Category)
    fun onToggleCategoryPin(category: IptvModels.Category)
    fun onSelectSort(sortMode: Int)
    fun onItemClick(item: IptvModels.Item)
    fun onItemLongClick(item: IptvModels.Item)
    fun onToggleFavorite(item: IptvModels.Item)
    fun onLoadMore()
    fun onStatePrimary()
    fun onStateSecondary()
    fun onConfirmHeavyAll(category: IptvModels.Category)
    fun onDismissHeavyAll()
    fun onSubmitPin(pin: String)
    fun onDismissPin()
    fun onDismissItemOptions()
    fun onDiagnoseItem(item: IptvModels.Item)
    fun onDirectLinkItem(item: IptvModels.Item)
    fun onRemoveFromBouquet(item: IptvModels.Item)
    fun onMoveInBouquet(item: IptvModels.Item, delta: Int)
    fun onAddToBouquet(item: IptvModels.Item, bouquetId: String)
    fun onCreateAndAddBouquet(item: IptvModels.Item, bouquetName: String)
}

class IptvBrowseComposeController internal constructor(
    private val uiState: MutableState<IptvBrowseUiState>
) {
    fun updateState(newState: IptvBrowseUiState) {
        uiState.value = newState
    }
}

object IptvBrowseComposeHost {

    const val SORT_DEFAULT = 0
    const val SORT_NEWEST = 1
    const val SORT_RATING = 2
    const val SORT_NAME = 3

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: IptvBrowseUiState,
        actions: IptvBrowseActions
    ): IptvBrowseComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                IptvBrowseComposeScreen(state = state, actions = actions)
            }
        }
        return IptvBrowseComposeController(uiState)
    }

    @JvmStatic
    fun loadBadgeSnapshot(
        context: Context,
        categories: @JvmSuppressWildcards List<IptvModels.Category>?
    ): IptvBrowseBadgeSnapshot {
        val app = context.applicationContext ?: context

        val favUrls = HashSet<String>()
        val favSeriesIds = HashSet<String>()
        val favCkeys = HashSet<String>()
        try {
            val favs = IptvStore(app).favorites
            if (favs != null) {
                for (fav in favs) {
                    if (fav == null) continue
                    val url = fav.optString("url", "").trim()
                    val directUrl = fav.optString("direct_url", "").trim()
                    val ckey = fav.optString("ckey", "").trim()
                    val seriesId = fav.optString("series_id", "").trim()

                    if (url.isNotEmpty()) {
                        if (url.startsWith("series:")) {
                            val sid = url.substring("series:".length).trim()
                            if (sid.isNotEmpty()) favSeriesIds.add(sid)
                        } else {
                            favUrls.add(url)
                        }
                    }
                    if (directUrl.isNotEmpty()) favUrls.add(directUrl)
                    if (seriesId.isNotEmpty()) favSeriesIds.add(seriesId)
                    if (ckey.isNotEmpty()) {
                        favCkeys.add(ckey)
                        favCkeys.add(ckey.lowercase(Locale.ROOT))
                        if (ckey.startsWith("series_")) {
                            val sid = ckey.substring("series_".length).trim()
                            if (sid.isNotEmpty()) favSeriesIds.add(sid)
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }

        val progressMap = HashMap<String, Int>()
        var hasSeriesProg = false
        try {
            val history = HistoryStore.getInstance(app).all
            if (history != null) {
                for (h in history) {
                    if (h == null) continue
                    val hType = h.optString("type", "").trim()
                    if ("live".equals(hType, ignoreCase = true)) continue
                    val pos = h.optLong("pos", 0L)
                    val dur = h.optLong("dur", 0L)
                    if (pos <= 0L || dur <= 0L) continue
                    val pct = kotlin.math.round((pos * 100.0) / dur).toInt().coerceIn(0, 100)
                    if (pct <= 0) continue

                    val hUrl = h.optString("url", "").trim()
                    if (hUrl.isNotEmpty() && !progressMap.containsKey(hUrl)) {
                        progressMap[hUrl] = pct
                    }
                    val hKey = h.optString("key", "").trim()
                    if (hKey.isNotEmpty() && !progressMap.containsKey(hKey)) {
                        progressMap[hKey] = pct
                    }
                    val hSeries = h.optString("series", "").trim()
                    if (hSeries.isNotEmpty()) {
                        hasSeriesProg = true
                        val rawKey = "series:${hSeries.lowercase(Locale.ROOT)}"
                        if (!progressMap.containsKey(rawKey)) {
                            progressMap[rawKey] = pct
                        }
                        val cleanSeries = IptvTitleFormatter.format(hSeries, null, null).cleanTitle
                            .trim().lowercase(Locale.ROOT)
                        if (cleanSeries.isNotEmpty()) {
                            val cleanKey = "series_clean:$cleanSeries"
                            if (!progressMap.containsKey(cleanKey)) {
                                progressMap[cleanKey] = pct
                            }
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }

        val catBadges = HashMap<String, String>()
        if (categories != null) {
            for (c in categories) {
                val id = c?.id?.trim().orEmpty()
                if (id.isEmpty() || "all".equals(id, ignoreCase = true)) continue
                val badge = IptvTitleFormatter.classifyCategoryArabicBadge(c.name)
                if (badge.isNotEmpty()) {
                    catBadges[id] = badge
                }
            }
        }

        return IptvBrowseBadgeSnapshot(
            favoriteUrls = favUrls,
            favoriteSeriesIds = favSeriesIds,
            favoriteCkeys = favCkeys,
            watchProgressPct = progressMap,
            hasSeriesProgress = hasSeriesProg,
            categoryArabicBadges = catBadges
        )
    }

    @JvmStatic
    @JvmOverloads
    fun mapItems(
        context: Context,
        rawItems: @JvmSuppressWildcards List<IptvModels.Item?>?,
        badges: IptvBrowseBadgeSnapshot,
        displayCache: MutableMap<String, IptvTitleFormatter.DisplayInfo>? = null
    ): List<IptvBrowseItemUi> {
        if (rawItems.isNullOrEmpty()) return emptyList()
        val out = ArrayList<IptvBrowseItemUi>(rawItems.size)
        for (item in rawItems) {
            if (item == null) continue
            val isLive = "live".equals(item.type, ignoreCase = true)
            val isSeries = "series".equals(item.type, ignoreCase = true)
            val isVod = "vod".equals(item.type, ignoreCase = true) || "movie".equals(item.type, ignoreCase = true)

            val placeholderRes = when {
                isVod -> R.drawable.ic_movie
                isSeries -> R.drawable.ic_series
                else -> R.drawable.ic_tv
            }

            val info: IptvTitleFormatter.DisplayInfo? = if (isLive) {
                null
            } else {
                val rawName = item.name.orEmpty()
                val rawYear = item.year.orEmpty()
                val rawRating = item.rating.orEmpty()
                val catBadge = item.categoryId?.trim()?.let { badges.categoryArabicBadges[it] }.orEmpty()
                val cacheKey = "$rawName\u0000$rawYear\u0000$rawRating\u0000$catBadge"
                val cached = displayCache?.get(cacheKey)
                if (cached != null) {
                    cached
                } else {
                    val computed = IptvTitleFormatter.formatWithCategoryBadge(rawName, rawYear, rawRating, catBadge)
                    displayCache?.put(cacheKey, computed)
                    computed
                }
            }

            val title = if (isLive) item.name.orEmpty() else info?.cleanTitle.orEmpty()
            val subtitle = when {
                isSeries -> info?.year.orEmpty()
                item.num > 0 && isLive -> String.format(Locale.US, "#%d", item.num)
                info != null && info.year.isNotEmpty() -> info.year
                !item.year.isNullOrBlank() -> item.year.trim()
                else -> ""
            }
            val rating = if (isLive) {
                IptvTitleFormatter.formatRating(item.rating)
            } else {
                info?.formattedRating.orEmpty()
            }
            val tagBadge = if (isLive) "" else info?.tagBadge.orEmpty()
            val arabicBadge = if (isLive) "" else info?.arabicBadge.orEmpty()

            val watchPct = if (isLive) -1 else badges.resolveWatchProgress(item, info)
            val isWatched = watchPct >= 90
            val hasEpg = isLive && !item.epgChannelId.isNullOrBlank()
            val catchUpBadge = if (isLive && item.hasCatchUp()) {
                context.getString(R.string.epg_catchup_badge, item.tvArchiveDuration)
            } else {
                null
            }
            val canFavRow = !isSeries && !item.streamUrl.isNullOrBlank()
            val isFav = badges.isFavorite(item)

            out.add(
                IptvBrowseItemUi(
                    item = item,
                    title = title,
                    subtitle = subtitle,
                    rating = rating,
                    tagBadge = tagBadge,
                    arabicBadge = arabicBadge,
                    isLive = isLive,
                    isSeries = isSeries,
                    isFavorite = isFav,
                    canFavoriteInRow = canFavRow,
                    watchPercent = watchPct,
                    isWatched = isWatched,
                    hasEpg = hasEpg,
                    catchUpBadge = catchUpBadge,
                    iconUrl = item.iconUrl.orEmpty(),
                    placeholderRes = placeholderRes
                )
            )
        }
        return out
    }
}

@Composable
private fun IptvBrowseComposeScreen(
    state: IptvBrowseUiState,
    actions: IptvBrowseActions
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val config = LocalConfiguration.current
    val scope = rememberCoroutineScope()

    val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
    val isLiveGrid = state.isGridMode && state.currentSection == "live"
    val spanCount = when {
        isLiveGrid && config.screenWidthDp >= 840 -> 4
        isLiveGrid && (isLandscape || config.screenWidthDp >= 600) -> 3
        isLiveGrid -> 2
        config.screenWidthDp >= 840 -> 6
        isLandscape || config.screenWidthDp >= 600 -> 5
        else -> 3
    }

    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()

    val showScrollTop by remember(state.isGridMode, spanCount) {
        derivedStateOf {
            if (state.isGridMode) {
                gridState.firstVisibleItemIndex >= spanCount * 4
            } else {
                listState.firstVisibleItemIndex >= 12
            }
        }
    }

    LaunchedEffect(state.scrollToTopSeq, state.isGridMode) {
        if (state.scrollToTopSeq > 0) {
            if (state.isGridMode) {
                gridState.scrollToPositionSafe(0)
            } else {
                listState.scrollToPositionSafe(0)
            }
        }
    }

    // Infinite scroll trigger when serving from local FTS/JSON index
    LaunchedEffect(
        listState,
        gridState,
        state.isGridMode,
        state.shouldAutoPrefetchMore,
        state.moreAvailable,
        state.isAppendingPage,
        state.isLoading,
        state.inSearchMode,
        spanCount
    ) {
        if (!state.shouldAutoPrefetchMore || !state.moreAvailable || state.isAppendingPage || state.isLoading || state.inSearchMode) {
            return@LaunchedEffect
        }
        snapshotFlow {
            if (state.isGridMode) {
                val info = gridState.layoutInfo
                val total = info.totalItemsCount
                val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                total > 0 && lastVisible >= total - (spanCount * 4)
            } else {
                val info = listState.layoutInfo
                val total = info.totalItemsCount
                val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                total > 0 && lastVisible >= total - 12
            }
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd) {
                actions.onLoadMore()
            }
        }
    }

    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSortDialog by remember { mutableStateOf(false) }
    var showLoadAllConfirm by remember { mutableStateOf(false) }
    var bouquetPickerItem by remember { mutableStateOf<IptvModels.Item?>(null) }
    var createBouquetItem by remember { mutableStateOf<IptvModels.Item?>(null) }

    val sortLabelRes = when (state.currentSort) {
        IptvBrowseComposeHost.SORT_NEWEST -> R.string.iptv_sort_newest
        IptvBrowseComposeHost.SORT_RATING -> R.string.iptv_sort_rating
        IptvBrowseComposeHost.SORT_NAME -> R.string.iptv_sort_name
        else -> R.string.iptv_sort_default
    }

    MyPlyrCinemaScreenBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
        ) {
            MyPlyrTopBar(
                title = state.title.ifEmpty { stringResource(R.string.iptv_title) },
                subtitle = state.subtitle.takeIf { it.isNotEmpty() },
                onBack = actions::onBack,
                isGlass = true,
                showBottomDivider = true,
                actions = {
                    MyPlyrCircleIconButton(
                        iconRes = R.drawable.ic_tv,
                        contentDescription = stringResource(R.string.iptv_multiview_title),
                        onClick = actions::onLaunchMultiView,
                        size = 40.dp,
                        iconSize = 19.dp
                    )
                    MyPlyrCircleIconButton(
                        iconRes = if (state.isGridMode) R.drawable.ic_list else R.drawable.ic_grid,
                        contentDescription = stringResource(if (state.isGridMode) R.string.toggle_list else R.string.toggle_grid),
                        onClick = actions::onToggleGridMode,
                        size = 40.dp,
                        iconSize = 19.dp
                    )
                    Box {
                        var overflowFocused by remember { mutableStateOf(false) }
                        Surface(
                            shape = CircleShape,
                            color = colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, colorScheme.outlineVariant),
                            modifier = Modifier
                                .size(40.dp)
                                .cinemaFocusRing(focused = overflowFocused, shape = CircleShape)
                                .onFocusChanged { overflowFocused = it.isFocused }
                                .clip(CircleShape)
                                .clickable {
                                    UiPolish.performLightHaptic(hostView)
                                    showOverflowMenu = true
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = stringResource(R.string.iptv_browse_filters),
                                    tint = colorScheme.onSurface,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            if (!state.isM3u) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.iptv_prep_catalog)) },
                                    onClick = {
                                        showOverflowMenu = false
                                        actions.onOpenPrepDialog()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.iptv_load_all_now)) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showLoadAllConfirm = true
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.iptv_refresh)) },
                                onClick = {
                                    showOverflowMenu = false
                                    actions.onRefreshSection()
                                }
                            )
                            if (!state.isArabicEdition) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(
                                                if (state.arabicFilterActive) R.string.arabic_only_active else R.string.arabic_only
                                            ),
                                            color = if (state.arabicFilterActive) colorScheme.primary else colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        actions.onToggleArabicFilter()
                                    }
                                )
                            }
                        }
                    }
                }
            )

            // Search bar with embedded scope pill (Section / All)
            MyPlyrSearchBar(
                query = state.searchQuery,
                onQueryChange = actions::onSearchQueryChange,
                placeholder = stringResource(R.string.iptv_search_hint),
                onSearchAction = {
                    val trimmed = state.searchQuery.trim()
                    if (trimmed.isNotEmpty()) actions.onSearchSubmit(trimmed)
                },
                trailingSlot = if (!state.isM3u) {
                    {
                        Surface(
                            shape = CircleShape,
                            color = if (state.searchAllSections) colorScheme.primary.copy(alpha = 0.16f) else colorScheme.surfaceContainerHighest,
                            border = BorderStroke(
                                1.dp,
                                if (state.searchAllSections) colorScheme.primary.copy(alpha = 0.45f) else colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .height(30.dp)
                                .clip(CircleShape)
                                .clickable {
                                    UiPolish.performLightHaptic(hostView)
                                    actions.onToggleSearchScope()
                                }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 10.dp)
                            ) {
                                Text(
                                    text = stringResource(
                                        if (state.searchAllSections) R.string.iptv_search_scope_all else R.string.iptv_search_scope_section
                                    ),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (state.searchAllSections) colorScheme.primary else colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else null,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp)
            )

            // Section Tabs (Live / VOD / Series) for Xtream
            if (!state.isM3u) {
                MyPlyrSegmentedTabs(
                    items = listOf(
                        "live" to stringResource(R.string.iptv_section_live),
                        "vod" to stringResource(R.string.iptv_section_vod),
                        "series" to stringResource(R.string.iptv_section_series)
                    ),
                    selected = state.currentSection,
                    onSelect = actions::onSelectSection,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }

            // Unified Streamlined Strip: All Categories + Sort + Arabic Filter + Local Index + Category Chips
            val sortActive = state.currentSort != IptvBrowseComposeHost.SORT_DEFAULT
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 6.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item(key = "ctrl_categories") {
                    var focused by remember { mutableStateOf(false) }
                    Surface(
                        shape = CircleShape,
                        color = colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            if (focused) 2.dp else 1.dp,
                            if (focused) extras.focusRing else colorScheme.primary.copy(alpha = 0.42f)
                        ),
                        modifier = Modifier
                            .height(36.dp)
                            .onFocusChanged { focused = it.isFocused }
                            .clip(CircleShape)
                            .clickable {
                                UiPolish.performLightHaptic(hostView)
                                actions.onOpenCategoriesSheet()
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 13.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_folder),
                                contentDescription = null,
                                tint = colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = if (state.categoriesCount > 0) {
                                    stringResource(R.string.iptv_categories_button, state.categoriesCount)
                                } else {
                                    stringResource(R.string.iptv_categories_short)
                                },
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = colorScheme.primary,
                                maxLines = 1
                            )
                        }
                    }
                }

                item(key = "ctrl_sort") {
                    var focused by remember { mutableStateOf(false) }
                    Surface(
                        shape = CircleShape,
                        color = if (sortActive) {
                            blendSurfaceColor(colorScheme.surfaceContainerHigh, colorScheme.primary, 0.2f)
                        } else {
                            colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            if (focused) 2.dp else 1.dp,
                            when {
                                focused -> extras.focusRing
                                sortActive -> colorScheme.primary
                                else -> colorScheme.outlineVariant
                            }
                        ),
                        modifier = Modifier
                            .height(36.dp)
                            .onFocusChanged { focused = it.isFocused }
                            .clip(CircleShape)
                            .clickable {
                                UiPolish.performLightHaptic(hostView)
                                showSortDialog = true
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_sort),
                                contentDescription = null,
                                tint = if (sortActive) colorScheme.primary else colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(sortLabelRes),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (sortActive) colorScheme.primary else colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }

                if (!state.isArabicEdition && !state.isM3u) {
                    item(key = "ctrl_arabic") {
                        var focused by remember { mutableStateOf(false) }
                        Surface(
                            shape = CircleShape,
                            color = if (state.arabicFilterActive) extras.arabicBadgeBg else colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                if (focused) 2.dp else 1.dp,
                                when {
                                    focused -> extras.focusRing
                                    state.arabicFilterActive -> extras.arabicBadgeText.copy(alpha = 0.55f)
                                    else -> colorScheme.outlineVariant
                                }
                            ),
                            modifier = Modifier
                                .height(36.dp)
                                .onFocusChanged { focused = it.isFocused }
                                .clip(CircleShape)
                                .clickable {
                                    UiPolish.performLightHaptic(hostView)
                                    actions.onToggleArabicFilter()
                                }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            ) {
                                Text(
                                    text = stringResource(
                                        if (state.arabicFilterActive) R.string.arabic_only_active else R.string.arabic_only
                                    ),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = if (state.arabicFilterActive) extras.arabicBadgeText else colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                if (state.hasLocalIndex) {
                    item(key = "ctrl_local_index") {
                        val cleanLabel = stringResource(R.string.iptv_index_local_badge)
                            .removePrefix("⚡")
                            .trim()
                        Surface(
                            shape = CircleShape,
                            color = extras.successContainer,
                            border = BorderStroke(1.dp, extras.success.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .height(36.dp)
                                .clip(CircleShape)
                                .clickable {
                                    UiPolish.performLightHaptic(hostView)
                                    actions.onOpenPrepDialog()
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(horizontal = 11.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_stremio_bolt),
                                    contentDescription = null,
                                    tint = extras.success,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = cleanLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = extras.success,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                itemsIndexed(
                    items = state.categoryStrip,
                    key = { idx, c -> "cat_${c.id}_$idx" }
                ) { _, chip ->
                    IptvCategoryChip(
                        chip = chip,
                        onClick = { actions.onSelectCategory(chip.category) },
                        onLongClick = { actions.onToggleCategoryPin(chip.category) }
                    )
                }
            }

            // Main Content Area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val bottomOverlayPad = if (state.moreAvailable && !state.inSearchMode) 88.dp else 24.dp

                when {
                    state.isLoading && state.items.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (state.isGridMode) {
                                MyPlyrShimmerPosterRow(
                                    itemCount = if (isLiveGrid) 2 else 3,
                                    cardWidth = if (isLiveGrid) 168.dp else 116.dp,
                                    aspectRatio = if (isLiveGrid) 16f / 10f else 2f / 3f
                                )
                                MyPlyrShimmerPosterRow(
                                    itemCount = if (isLiveGrid) 2 else 3,
                                    cardWidth = if (isLiveGrid) 168.dp else 116.dp,
                                    aspectRatio = if (isLiveGrid) 16f / 10f else 2f / 3f
                                )
                            } else {
                                MyPlyrShimmerListPlaceholder(rowCount = 6)
                            }
                        }
                    }

                    state.statePanel != null -> {
                        val sp = state.statePanel
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .navigationBarsPadding()
                                .imePadding()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            MyPlyrEmptyStateCard(
                                iconRes = sp.iconRes,
                                title = sp.title,
                                subtitle = sp.body,
                                primaryLabel = sp.primaryLabel,
                                onPrimaryClick = sp.primaryLabel?.let { actions::onStatePrimary },
                                secondaryLabel = sp.secondaryLabel,
                                onSecondaryClick = sp.secondaryLabel?.let { actions::onStateSecondary }
                            )
                        }
                    }

                    state.isGridMode -> {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(spanCount),
                            modifier = Modifier
                                .fillMaxSize()
                                .imePadding(),
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 12.dp,
                                top = 4.dp,
                                bottom = bottomOverlayPad
                            ),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(
                                items = state.items,
                                key = { idx, ui -> "grid_${ui.item.type}_${ui.item.id}_$idx" }
                            ) { _, itemUi ->
                                IptvBrowsePosterCard(
                                    item = itemUi,
                                    onClick = { actions.onItemClick(itemUi.item) },
                                    onLongClick = { actions.onItemLongClick(itemUi.item) }
                                )
                            }
                            item(span = { GridItemSpan(spanCount) }, key = "grid_nav_spacer") {
                                Spacer(modifier = Modifier.navigationBarsPadding())
                            }
                        }
                    }

                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .imePadding(),
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 12.dp,
                                top = 4.dp,
                                bottom = bottomOverlayPad
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(
                                items = state.items,
                                key = { idx, ui -> "list_${ui.item.type}_${ui.item.id}_$idx" }
                            ) { _, itemUi ->
                                IptvBrowseListCard(
                                    item = itemUi,
                                    onClick = { actions.onItemClick(itemUi.item) },
                                    onLongClick = { actions.onItemLongClick(itemUi.item) },
                                    onToggleFavorite = { actions.onToggleFavorite(itemUi.item) }
                                )
                            }
                            item(key = "list_nav_spacer") {
                                Spacer(modifier = Modifier.navigationBarsPadding())
                            }
                        }
                    }
                }

                // Centered Glass Loading Overlay
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.isLoading,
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
                                text = state.loadingText.ifEmpty { stringResource(R.string.iptv_loading) },
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colorScheme.onSurface
                            )
                        }
                    }
                }

                // Floating Load More Pill
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.moreAvailable && !state.inSearchMode && state.statePanel == null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 14.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = extras.glassSurface,
                        border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.45f)),
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !state.isAppendingPage) {
                                UiPolish.performLightHaptic(hostView)
                                actions.onLoadMore()
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.iptv_load_more),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = colorScheme.onSurface
                            )
                            if (state.isAppendingPage) {
                                CircularProgressIndicator(
                                    color = colorScheme.primary,
                                    strokeWidth = 2.2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // Floating Scroll-to-Top Pill
                androidx.compose.animation.AnimatedVisibility(
                    visible = showScrollTop && state.statePanel == null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 16.dp, bottom = if (state.moreAvailable && !state.inSearchMode) 68.dp else 16.dp)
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
                                    if (state.isGridMode) {
                                        if (gridState.firstVisibleItemIndex > spanCount * 12) {
                                            gridState.scrollToItem(spanCount * 6)
                                        }
                                        gridState.animateScrollToItem(0)
                                    } else {
                                        if (listState.firstVisibleItemIndex > 36) {
                                            listState.scrollToItem(18)
                                        }
                                        listState.animateScrollToItem(0)
                                    }
                                }
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_stremio_arrow_up),
                                contentDescription = stringResource(R.string.iptv_scroll_top_desc),
                                tint = colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // 1. Sort Picker Sheet
    if (showSortDialog) {
        val options = listOf(
            IptvBrowseComposeHost.SORT_DEFAULT to stringResource(R.string.iptv_sort_default),
            IptvBrowseComposeHost.SORT_NEWEST to stringResource(R.string.iptv_sort_newest),
            IptvBrowseComposeHost.SORT_RATING to stringResource(R.string.iptv_sort_rating),
            IptvBrowseComposeHost.SORT_NAME to stringResource(R.string.iptv_sort_name)
        )
        IptvBrowseModalSheet(onDismiss = { showSortDialog = false }) {
            MyPlyrGlassSheetContainer(
                title = stringResource(R.string.iptv_sort_dialog_title),
                onClose = { showSortDialog = false }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { (mode, label) ->
                        val active = state.currentSort == mode
                        MyPlyrPressableCard(
                            onClick = {
                                showSortDialog = false
                                actions.onSelectSort(mode)
                            },
                            shape = RoundedCornerShape(16.dp),
                            containerColor = if (active) {
                                blendSurfaceColor(colorScheme.surfaceContainer, colorScheme.primary, 0.14f)
                            } else {
                                colorScheme.surfaceContainer
                            },
                            borderColor = if (active) colorScheme.primary else colorScheme.outlineVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (active) colorScheme.primary else colorScheme.onSurface
                                )
                                if (active) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 2. Load All Confirmation Dialog
    if (showLoadAllConfirm) {
        MyPlyrConfirmDialog(
            title = stringResource(R.string.iptv_load_all_now),
            message = stringResource(R.string.iptv_load_all_desc),
            confirmText = stringResource(R.string.iptv_load_all_start),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                showLoadAllConfirm = false
                actions.onConfirmLoadAll()
            },
            onDismiss = { showLoadAllConfirm = false }
        )
    }

    // 3. Heavy "All" Category Confirmation Dialog
    val heavyCat = state.heavyAllConfirmCategory
    if (heavyCat != null) {
        MyPlyrConfirmDialog(
            title = stringResource(R.string.iptv_all_heavy_title),
            message = stringResource(R.string.iptv_all_heavy_msg),
            confirmText = stringResource(R.string.iptv_all_heavy_yes),
            dismissText = stringResource(R.string.cancel),
            onConfirm = { actions.onConfirmHeavyAll(heavyCat) },
            onDismiss = actions::onDismissHeavyAll
        )
    }

    // 4. Category Privacy PIN Dialog
    val pinReq = state.pinPrompt
    if (pinReq != null) {
        var pinInput by remember(pinReq.requestSeq) { mutableStateOf("") }
        val titleBase = stringResource(R.string.cat_privacy_pin_title)
        val fullTitle = if (pinReq.categoryName.isNotEmpty()) "$titleBase (${pinReq.categoryName})" else titleBase
        MyPlyrFormDialog(
            title = fullTitle,
            confirmText = stringResource(R.string.ok),
            onConfirm = { actions.onSubmitPin(pinInput.trim()) },
            onDismiss = actions::onDismissPin,
            confirmEnabled = pinInput.isNotBlank()
        ) {
            var pinFocused by remember { mutableStateOf(false) }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colorScheme.surfaceContainerHigh,
                border = BorderStroke(
                    if (pinFocused) 1.5.dp else 1.dp,
                    if (pinFocused) colorScheme.primary else colorScheme.outlineVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lock),
                        contentDescription = null,
                        tint = if (pinFocused) colorScheme.primary else colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (pinInput.isEmpty()) {
                            Text(
                                text = stringResource(R.string.cat_privacy_pin_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                            )
                        }
                        BasicTextField(
                            value = pinInput,
                            onValueChange = { pinInput = it },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.NumberPassword,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { actions.onSubmitPin(pinInput.trim()) }),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = colorScheme.onSurface,
                                textDirection = TextDirection.Ltr
                            ),
                            cursorBrush = SolidColor(colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { pinFocused = it.isFocused }
                        )
                    }
                }
            }
        }
    }

    // 5. Long-Press Item Options Sheet
    val optItem = state.itemOptionsTarget
    if (optItem != null) {
        val inBouquet = !state.activeBouquetId.isNullOrEmpty()
        IptvBrowseModalSheet(onDismiss = actions::onDismissItemOptions) {
            MyPlyrGlassSheetContainer(
                title = optItem.name.orEmpty(),
                onClose = actions::onDismissItemOptions
            ) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IptvBrowseSheetActionRow(
                        iconRes = R.drawable.ic_stats,
                        label = stringResource(R.string.stream_diagnostic_action_diagnose),
                        accent = extras.info,
                        onClick = {
                            actions.onDismissItemOptions()
                            actions.onDiagnoseItem(optItem)
                        }
                    )

                    if (inBouquet) {
                        IptvBrowseSheetActionRow(
                            iconRes = R.drawable.ic_stremio_arrow_up,
                            label = stringResource(R.string.bouquet_move_up),
                            accent = colorScheme.primary,
                            onClick = {
                                actions.onDismissItemOptions()
                                actions.onMoveInBouquet(optItem, -1)
                            }
                        )
                        IptvBrowseSheetActionRow(
                            iconRes = R.drawable.ic_stremio_arrow_down,
                            label = stringResource(R.string.bouquet_move_down),
                            accent = colorScheme.primary,
                            onClick = {
                                actions.onDismissItemOptions()
                                actions.onMoveInBouquet(optItem, 1)
                            }
                        )
                        IptvBrowseSheetActionRow(
                            iconRes = R.drawable.ic_delete,
                            label = stringResource(R.string.bouquet_remove_channel),
                            accent = extras.danger,
                            destructive = true,
                            onClick = {
                                actions.onDismissItemOptions()
                                actions.onRemoveFromBouquet(optItem)
                            }
                        )
                    } else {
                        IptvBrowseSheetActionRow(
                            iconRes = R.drawable.ic_folder,
                            label = stringResource(R.string.bouquet_add_channel),
                            accent = colorScheme.primary,
                            onClick = {
                                actions.onDismissItemOptions()
                                bouquetPickerItem = optItem
                            }
                        )
                    }

                    IptvBrowseSheetActionRow(
                        iconRes = R.drawable.ic_copy_link,
                        label = stringResource(R.string.bouquet_direct_link),
                        accent = extras.success,
                        onClick = {
                            actions.onDismissItemOptions()
                            actions.onDirectLinkItem(optItem)
                        }
                    )
                }
            }
        }
    }

    // 6. Add to Custom Bouquet Picker Sheet
    val bpItem = bouquetPickerItem
    if (bpItem != null) {
        IptvBrowseModalSheet(onDismiss = { bouquetPickerItem = null }) {
            MyPlyrGlassSheetContainer(
                title = stringResource(R.string.bouquet_add_channel),
                subtitle = bpItem.name,
                onClose = { bouquetPickerItem = null }
            ) {
                Column(
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            bouquetPickerItem = null
                            createBouquetItem = bpItem
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colorScheme.primary,
                            contentColor = contrastForegroundFor(colorScheme.primary)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_add),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.bouquet_create),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    state.bouquets.forEach { b ->
                        IptvBrowseSheetActionRow(
                            iconRes = R.drawable.ic_folder,
                            label = "${b.name} (${bidiLtr("${b.count}")})",
                            accent = colorScheme.primary,
                            onClick = {
                                bouquetPickerItem = null
                                actions.onAddToBouquet(bpItem, b.id)
                            }
                        )
                    }
                }
            }
        }
    }

    // 7. Create Bouquet Dialog
    val cbItem = createBouquetItem
    if (cbItem != null) {
        var bouquetName by remember { mutableStateOf("") }
        MyPlyrFormDialog(
            title = stringResource(R.string.bouquet_create),
            confirmText = stringResource(R.string.ok),
            confirmEnabled = bouquetName.trim().isNotEmpty(),
            onConfirm = {
                val trimmed = bouquetName.trim()
                if (trimmed.isNotEmpty()) {
                    createBouquetItem = null
                    actions.onCreateAndAddBouquet(cbItem, trimmed)
                }
            },
            onDismiss = { createBouquetItem = null }
        ) {
            MyPlyrTextField(
                value = bouquetName,
                onValueChange = { bouquetName = it },
                label = stringResource(R.string.bouquet_name_hint),
                placeholder = stringResource(R.string.bouquet_name_hint),
                leadingIconRes = R.drawable.ic_folder
            )
        }
    }
}

@Composable
private fun IptvBrowseModalSheet(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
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
                content()
            }
        }
    }
}

@Composable
private fun IptvBrowseSheetActionRow(
    iconRes: Int,
    label: String,
    accent: Color,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    MyPlyrPressableCard(
        onClick = {
            UiPolish.performLightHaptic(hostView)
            onClick()
        },
        shape = RoundedCornerShape(16.dp),
        containerColor = if (destructive) {
            MyPlyrThemeExtras.colors.dangerContainer.copy(alpha = 0.65f)
        } else {
            colorScheme.surfaceContainer
        },
        borderColor = if (destructive) accent.copy(alpha = 0.45f) else colorScheme.outlineVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = accent.copy(alpha = 0.16f),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = if (destructive) accent else colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                painter = painterResource(R.drawable.ic_chevron_end),
                contentDescription = null,
                tint = if (destructive) accent.copy(alpha = 0.75f) else colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun IptvCategoryChip(
    chip: IptvBrowseCategoryChipUi,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val hostView = LocalView.current
    var focused by remember { mutableStateOf(false) }

    val (iconRes, cleanLabel) = remember(chip.label, chip.locked, chip.id) {
        val raw = chip.label
        when {
            raw.startsWith("🔒 ") -> R.drawable.ic_lock to raw.removePrefix("🔒 ").trim()
            raw.startsWith("🔒") -> R.drawable.ic_lock to raw.removePrefix("🔒").trim()
            raw.startsWith("📁 ") -> R.drawable.ic_folder to raw.removePrefix("📁 ").trim()
            raw.startsWith("📁") -> R.drawable.ic_folder to raw.removePrefix("📁").trim()
            chip.locked -> R.drawable.ic_lock to raw
            else -> null to raw
        }
    }

    val bg by animateColorAsState(
        targetValue = if (chip.selected) {
            blendSurfaceColor(colorScheme.surfaceContainerHigh, colorScheme.primary, 0.22f)
        } else {
            colorScheme.surfaceContainerLow
        },
        animationSpec = tween(180),
        label = "catChipBg"
    )
    val border by animateColorAsState(
        targetValue = when {
            focused -> extras.focusRing
            chip.selected -> colorScheme.primary
            else -> colorScheme.outlineVariant
        },
        animationSpec = tween(180),
        label = "catChipBorder"
    )
    val textColor by animateColorAsState(
        targetValue = if (chip.selected) colorScheme.primary else colorScheme.onSurfaceVariant,
        animationSpec = tween(180),
        label = "catChipText"
    )
    Surface(
        modifier = Modifier
            .height(36.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(CircleShape)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = colorScheme.primary),
                onClick = {
                    UiPolish.performLightHaptic(hostView)
                    onClick()
                },
                onLongClick = {
                    UiPolish.performLightHaptic(hostView)
                    onLongClick()
                }
            ),
        shape = CircleShape,
        color = bg,
        border = BorderStroke(if (focused) 2.dp else if (chip.selected) 1.25.dp else 1.dp, border)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 13.dp)
        ) {
            if (iconRes != null) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = textColor,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = cleanLabel,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (chip.selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IptvBrowseListCard(
    item: IptvBrowseItemUi,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    MyPlyrMediaListCard(
        title = item.title,
        subtitle = item.subtitle.takeIf { it.isNotEmpty() }?.let { bidiLtr(it) },
        accentStripeColor = if (item.isLive) extras.liveBadgeText else null,
        onClick = onClick,
        onLongClick = onLongClick,
        progressFraction = if (item.watchPercent in 5..89) item.watchPercent / 100f else null,
        leadingContent = {
            Surface(
                shape = RoundedCornerShape(if (item.isLive) 12.dp else 10.dp),
                color = colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = if (item.isLive) Modifier.size(50.dp) else Modifier.width(48.dp).height(70.dp)
            ) {
                MyPlyrPosterImage(
                    imageUrl = item.iconUrl,
                    contentDescription = item.title,
                    placeholderRes = item.placeholderRes,
                    contentScale = if (item.isLive) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (item.isLive) Modifier.padding(5.dp) else Modifier)
                )
            }
        },
        badgesContent = {
            if (item.isLive) {
                MyPlyrBadgePill(
                    text = stringResource(R.string.iptv_live_channel_badge),
                    containerColor = extras.liveBadgeBg,
                    contentColor = extras.liveBadgeText
                )
            }
            if (item.rating.isNotEmpty()) {
                MyPlyrBadgePill(
                    text = bidiLtr("★ ${item.rating}"),
                    containerColor = extras.gold.copy(alpha = 0.18f),
                    contentColor = extras.gold,
                    borderColor = extras.gold.copy(alpha = 0.45f)
                )
            }
            if (item.arabicBadge.isNotEmpty()) {
                MyPlyrBadgePill(
                    text = item.arabicBadge,
                    containerColor = extras.arabicBadgeBg,
                    contentColor = extras.arabicBadgeText
                )
            }
            if (item.tagBadge.isNotEmpty()) {
                MyPlyrBadgePill(
                    text = item.tagBadge,
                    containerColor = colorScheme.primaryContainer,
                    contentColor = colorScheme.onPrimaryContainer
                )
            }
            if (item.isWatched) {
                MyPlyrBadgePill(
                    text = "✓",
                    containerColor = extras.successContainer,
                    contentColor = extras.success
                )
            }
            if (item.hasEpg) {
                MyPlyrBadgePill(
                    text = "EPG",
                    containerColor = extras.infoContainer,
                    contentColor = extras.info
                )
            }
            if (item.catchUpBadge != null) {
                MyPlyrBadgePill(
                    text = item.catchUpBadge,
                    containerColor = extras.successContainer,
                    contentColor = extras.success
                )
            }
        },
        trailingContent = {
            if (item.canFavoriteInRow) {
                MyPlyrCircleIconButton(
                    iconRes = if (item.isFavorite) R.drawable.ic_star_filled else R.drawable.ic_star_outline,
                    contentDescription = stringResource(R.string.iptv_favorites),
                    onClick = {
                        UiPolish.performLightHaptic(hostView)
                        onToggleFavorite()
                    },
                    containerColor = if (item.isFavorite) colorScheme.primary.copy(alpha = 0.14f) else colorScheme.surfaceContainerHigh,
                    iconTint = if (item.isFavorite) colorScheme.primary else colorScheme.onSurfaceVariant,
                    borderColor = if (item.isFavorite) colorScheme.primary.copy(alpha = 0.4f) else colorScheme.outlineVariant,
                    size = 40.dp,
                    iconSize = 18.dp
                )
            }
            Surface(
                shape = CircleShape,
                color = colorScheme.primary.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(if (item.isSeries) R.drawable.ic_chevron_end else R.drawable.ic_play),
                        contentDescription = stringResource(R.string.a11y_play),
                        tint = colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun IptvBrowsePosterCard(
    item: IptvBrowseItemUi,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    if (item.isLive) {
        // Purpose-built 16:10 Live TV Channel Card (avoids portrait crop/empty vertical void)
        val hostView = LocalView.current
        var focused by remember { mutableStateOf(false) }
        val interactionSource = remember { MutableInteractionSource() }
        val isPressed by interactionSource.collectIsPressedAsState()
        val scale by animateFloatAsState(
            targetValue = if (isPressed) 0.97f else 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            ),
            label = "liveGridScale"
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .cinemaFocusRing(focused = focused, shape = RoundedCornerShape(18.dp))
                .onFocusChanged { focused = it.isFocused }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(RoundedCornerShape(18.dp))
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = ripple(color = colorScheme.primary),
                    onClick = {
                        UiPolish.performLightHaptic(hostView)
                        onClick()
                    },
                    onLongClick = {
                        UiPolish.performLightHaptic(hostView)
                        onLongClick()
                    }
                ),
            shape = RoundedCornerShape(18.dp),
            color = colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.7f)),
            shadowElevation = 4.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    colorScheme.primary.copy(alpha = 0.14f),
                                    colorScheme.surfaceContainerLow
                                )
                            )
                        )
                )
                MyPlyrPosterImage(
                    imageUrl = item.iconUrl,
                    seriesTitleFallback = item.title,
                    contentDescription = item.title,
                    placeholderRes = item.placeholderRes,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 14.dp, end = 14.dp, top = 22.dp, bottom = 36.dp)
                )

                // Top-start LIVE / Channel number pill
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(7.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = extras.liveBadgeBg,
                        border = BorderStroke(1.dp, extras.liveBadgeText.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = if (item.subtitle.isNotEmpty()) bidiLtr(item.subtitle) else stringResource(R.string.iptv_live_channel_badge),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = extras.liveBadgeText,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }

                // Top-end EPG / Catch-up / Favorite
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.hasEpg) {
                        Surface(
                            shape = CircleShape,
                            color = extras.infoContainer
                        ) {
                            Text(
                                text = "EPG",
                                style = MaterialTheme.typography.labelSmall,
                                color = extras.info,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (item.catchUpBadge != null) {
                        Surface(
                            shape = CircleShape,
                            color = extras.successContainer
                        ) {
                            Text(
                                text = item.catchUpBadge,
                                style = MaterialTheme.typography.labelSmall,
                                color = extras.success,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (item.isFavorite) {
                        Surface(
                            shape = CircleShape,
                            color = colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(22.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_star_filled),
                                    contentDescription = stringResource(R.string.a11y_favorite),
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                }

                // Smooth bottom scrim + Channel name
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.45f to extras.scrimMid,
                                1.0f to extras.scrimDark
                            )
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                        color = extras.onScrimText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        return
    }

    // VOD & Series: Seamless 2:3 Cinema Poster Card
    val primaryBadge = item.arabicBadge.ifEmpty { item.tagBadge }.ifEmpty { null }
    val primaryBadgeBg = if (item.arabicBadge.isNotEmpty()) {
        extras.arabicBadgeBg
    } else {
        colorScheme.primaryContainer
    }
    val primaryBadgeFg = if (item.arabicBadge.isNotEmpty()) {
        extras.arabicBadgeText
    } else {
        colorScheme.onPrimaryContainer
    }
    val secondaryTag = if (item.arabicBadge.isNotEmpty() && item.tagBadge.isNotEmpty()) item.tagBadge else null

    MyPlyrPosterCard(
        title = item.title,
        subtitle = item.subtitle.takeIf { it.isNotEmpty() }?.let { bidiLtr(it) },
        imageUrl = item.iconUrl,
        seriesTitleFallback = item.title,
        rating = item.rating.takeIf { it.isNotEmpty() },
        badgeText = primaryBadge,
        badgeContainerColor = primaryBadgeBg,
        badgeContentColor = primaryBadgeFg,
        isWatched = item.isWatched,
        isFavorite = item.isFavorite,
        progressFraction = if (item.watchPercent in 5..89) item.watchPercent / 100f else null,
        aspectRatio = 2f / 3f,
        contentScale = ContentScale.Crop,
        placeholderRes = item.placeholderRes,
        overlayTitle = true,
        onClick = onClick,
        onLongClick = onLongClick,
        topEndExtra = secondaryTag?.let { tag ->
            {
                Surface(
                    shape = CircleShape,
                    color = colorScheme.primaryContainer.copy(alpha = 0.92f)
                ) {
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    )
}

private suspend fun androidx.compose.foundation.lazy.LazyListState.scrollToPositionSafe(index: Int) {
    try {
        scrollToItem(index)
    } catch (_: Throwable) {
    }
}

private suspend fun androidx.compose.foundation.lazy.grid.LazyGridState.scrollToPositionSafe(index: Int) {
    try {
        scrollToItem(index)
    } catch (_: Throwable) {
    }
}
