package com.myplyr.mobile.compose

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myplyr.mobile.R
import com.myplyr.mobile.SeriesLibrary
import com.myplyr.mobile.SeriesPrefs
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.UiPolish

data class SeriesItemUi(
    val series: SeriesLibrary.Series,
    val title: String,
    val isAnime: Boolean,
    val statusBadge: String?,
    val isCompleted: Boolean,
    val isWatchlist: Boolean,
    val metaLine: String,
    val countLine: String,
    val percent: Int, // -1 if unknown total
    val continueLabel: String?,
    val seeded: Boolean
)

data class MySeriesUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val dataReady: Boolean = false,
    val subtitle: String = "",
    val statSeries: String = "0",
    val statEpisodes: String = "0/0",
    val statHours: String = "0",
    val filterMode: Int = 0, // 0=All, 1=InProgress, 2=Completed, 3=NotStarted
    val kindMode: Int = 0,   // 0=All, 1=Series, 2=Anime
    val sortMode: Int = SeriesPrefs.SORT_LAST_WATCHED,
    val searchQuery: String = "",
    val totalSeriesCount: Int = 0,
    val items: List<SeriesItemUi> = emptyList(),
    val waitingIptvMessage: String? = null
)

interface MySeriesActions {
    fun onBack()
    fun onSearchQueryChange(query: String)
    fun onFilterChange(filterMode: Int)
    fun onKindChange(kindMode: Int)
    fun onSortChange(sortMode: Int)
    fun onContinue(series: SeriesLibrary.Series)
    fun onOpenEpisodes(series: SeriesLibrary.Series)
    fun onToggleCompleted(series: SeriesLibrary.Series)
    fun onToggleWatchlist(series: SeriesLibrary.Series)
    fun onRemoveManual(series: SeriesLibrary.Series)
    fun onAddManualSeries(title: String, isAnime: Boolean, completed: Boolean)
}

class MySeriesComposeController internal constructor(
    private val uiState: MutableState<MySeriesUiState>
) {
    fun updateState(newState: MySeriesUiState) {
        uiState.value = newState
    }
}

object MySeriesComposeHost {

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: MySeriesUiState,
        actions: MySeriesActions
    ): MySeriesComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                MySeriesComposeScreen(state = state, actions = actions)
            }
        }
        return MySeriesComposeController(uiState)
    }

    @JvmStatic
    fun buildState(
        context: Context,
        themeId: String,
        dataReady: Boolean,
        allSeries: @JvmSuppressWildcards List<SeriesLibrary.Series>,
        stats: SeriesLibrary.Stats?,
        filterMode: Int,
        kindMode: Int,
        sortMode: Int,
        searchQuery: String,
        waitingIptvMessage: String?
    ): MySeriesUiState {
        val normQ = normalizeArabic(searchQuery).trim()
        val filtered = ArrayList<SeriesLibrary.Series>()
        for (s in allSeries) {
            if (filterMode == 1 && s.status != SeriesLibrary.STATUS_IN_PROGRESS) continue
            if (filterMode == 2 && s.status != SeriesLibrary.STATUS_COMPLETED) continue
            if (filterMode == 3 && s.status != SeriesLibrary.STATUS_NOT_STARTED) continue
            if (kindMode == 1 && s.isAnime()) continue
            if (kindMode == 2 && !s.isAnime()) continue
            if (normQ.isNotEmpty() && !normalizeArabic(s.title).contains(normQ)) continue
            filtered.add(s)
        }
        SeriesLibrary.sort(filtered, sortMode)

        val mapped = filtered.map { series ->
            val statusBadge = when {
                series.status == SeriesLibrary.STATUS_COMPLETED -> context.getString(R.string.series_badge_completed)
                series.inWatchlist -> context.getString(R.string.series_badge_watchlist)
                series.status == SeriesLibrary.STATUS_NOT_STARTED -> context.getString(R.string.series_badge_new)
                else -> null
            }

            val lastLabel = series.lastEpisode?.label().orEmpty()
            val rel = SeriesLibrary.relativeTime(series.lastWatchedTs)
            val metaLine = when {
                lastLabel.isNotEmpty() && rel.isNotEmpty() -> context.getString(R.string.series_meta_last, lastLabel, rel)
                lastLabel.isNotEmpty() -> lastLabel
                series.nextEpisode != null -> context.getString(R.string.series_meta_next, series.nextEpisode!!.label())
                series.seeded -> context.getString(
                    if (series.status == SeriesLibrary.STATUS_COMPLETED) R.string.series_watched_badge else R.string.series_meta_seeded
                )
                else -> ""
            }

            val pct = series.percent()
            val countLine = if (pct < 0) {
                if (series.watchedCount > 0) {
                    context.getString(R.string.series_count_unknown, series.watchedCount)
                } else {
                    context.getString(R.string.series_meta_seeded)
                }
            } else {
                context.getString(R.string.series_count_fmt, series.watchedCount, series.total(), pct)
            }

            val playNext = series.playableNext()
            val playAny = playNext ?: series.playableAny()
            val continueLabel = if (playAny != null) {
                if (playNext != null) {
                    context.getString(R.string.series_continue_ep_label, playNext.label())
                } else {
                    context.getString(R.string.series_watch_again)
                }
            } else null

            SeriesItemUi(
                series = series,
                title = series.title.orEmpty(),
                isAnime = series.isAnime(),
                statusBadge = statusBadge,
                isCompleted = series.status == SeriesLibrary.STATUS_COMPLETED,
                isWatchlist = series.inWatchlist,
                metaLine = metaLine,
                countLine = countLine,
                percent = pct,
                continueLabel = continueLabel,
                seeded = series.seeded
            )
        }

        return MySeriesUiState(
            themeId = MyPlyrComposeThemeDefaults.normalizeThemeId(themeId),
            dataReady = dataReady,
            subtitle = if (dataReady) context.getString(R.string.series_count_subtitle, mapped.size, allSeries.size) else "",
            statSeries = (stats?.seriesCount ?: 0).toString(),
            statEpisodes = if (stats != null) "${stats.watchedEpisodes}/${stats.totalEpisodes}" else "0/0",
            statHours = if (stats != null) SeriesLibrary.formatHours(stats.watchedMillis) else "0",
            filterMode = filterMode,
            kindMode = kindMode,
            sortMode = sortMode,
            searchQuery = searchQuery,
            totalSeriesCount = allSeries.size,
            items = mapped,
            waitingIptvMessage = waitingIptvMessage
        )
    }

    @JvmStatic
    fun normalizeArabic(text: String?): String {
        if (text == null) return ""
        var s = text.trim().lowercase(java.util.Locale.ROOT)
        s = s.replace(Regex("[\\u064B-\\u065F\\u0670\\u06D6-\\u06ED]"), "")
        s = s.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ٱ', 'ا')
        s = s.replace('ى', 'ي').replace('ئ', 'ي').replace('ؤ', 'و').replace('ة', 'ه')
        s = s.replace("ـ", "")
        s = s.replace(Regex("\\s+"), " ")
        return s
    }
}

@Composable
private fun MySeriesComposeScreen(
    state: MySeriesUiState,
    actions: MySeriesActions
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val config = LocalConfiguration.current
    val spanCount = homeUxGridSpan(config.screenWidthDp)

    var showSearch by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var longPressTarget by remember { mutableStateOf<SeriesItemUi?>(null) }

    MyPlyrCinemaScreenBackground(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .homeUxCutoutHorizontal()
            ) {
                MyPlyrTopBar(
                    title = stringResource(R.string.series_title),
                    subtitle = state.subtitle.takeIf { it.isNotEmpty() }?.let { bidiLtr(it) },
                    onBack = actions::onBack,
                    actions = {
                        MyPlyrCircleIconButton(
                            iconRes = R.drawable.ic_search,
                            contentDescription = stringResource(R.string.search),
                            onClick = {
                                if (showSearch) {
                                    showSearch = false
                                    actions.onSearchQueryChange("")
                                } else {
                                    showSearch = true
                                }
                            },
                            containerColor = if (showSearch) colorScheme.primary.copy(alpha = 0.16f) else colorScheme.surfaceContainerHigh,
                            iconTint = if (showSearch) colorScheme.primary else colorScheme.onSurface
                        )
                        MyPlyrCircleIconButton(
                            iconRes = R.drawable.ic_sort,
                            contentDescription = stringResource(R.string.series_sort_title),
                            onClick = { showSortSheet = true }
                        )
                        MyPlyrCircleIconButton(
                            iconRes = R.drawable.ic_add,
                            contentDescription = stringResource(R.string.series_add_manual),
                            onClick = { showAddDialog = true },
                            containerColor = colorScheme.primary.copy(alpha = 0.14f),
                            iconTint = colorScheme.primary,
                            borderColor = colorScheme.primary.copy(alpha = 0.35f)
                        )
                    }
                )

                AnimatedVisibility(
                    visible = showSearch,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    MyPlyrSearchBar(
                        query = state.searchQuery,
                        onQueryChange = actions::onSearchQueryChange,
                        placeholder = stringResource(R.string.series_search_hint),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                    )
                }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(spanCount),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .imePadding(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 3-tile Statistics Dashboard
                    item(span = { GridItemSpan(spanCount) }, key = "stats_row") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HomeUxStatTile(
                                value = state.statSeries,
                                label = stringResource(R.string.series_stat_series),
                                iconRes = R.drawable.ic_series,
                                accentColor = colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            HomeUxStatTile(
                                value = state.statEpisodes,
                                label = stringResource(R.string.series_stat_episodes),
                                iconRes = R.drawable.ic_check,
                                accentColor = extras.success,
                                modifier = Modifier.weight(1f)
                            )
                            HomeUxStatTile(
                                value = state.statHours,
                                label = stringResource(R.string.series_stat_hours),
                                iconRes = R.drawable.ic_history,
                                accentColor = extras.info,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Primary Status Tabs + Secondary Kind Filter Chips
                    item(span = { GridItemSpan(spanCount) }, key = "filters_block") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            MyPlyrSegmentedTabs(
                                items = listOf(
                                    0 to stringResource(R.string.series_filter_all),
                                    1 to stringResource(R.string.series_filter_in_progress),
                                    2 to stringResource(R.string.series_filter_completed),
                                    3 to stringResource(R.string.series_filter_not_started)
                                ),
                                selected = state.filterMode,
                                onSelect = actions::onFilterChange
                            )
                            MyPlyrFilterChipRow(
                                items = listOf(
                                    0 to stringResource(R.string.series_filter_kind_all),
                                    1 to stringResource(R.string.series_filter_kind_series),
                                    2 to stringResource(R.string.series_filter_kind_anime)
                                ),
                                selected = state.kindMode,
                                onSelect = actions::onKindChange,
                                contentPadding = PaddingValues(0.dp)
                            )
                        }
                    }

                    when {
                        !state.dataReady -> {
                            item(span = { GridItemSpan(spanCount) }, key = "loading_state") {
                                MyPlyrShimmerListPlaceholder(
                                    rowCount = 5,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                        }
                        state.items.isEmpty() -> {
                            item(span = { GridItemSpan(spanCount) }, key = "empty_state") {
                                MyPlyrEmptyStateCard(
                                    iconRes = R.drawable.ic_series,
                                    title = stringResource(
                                        if (state.totalSeriesCount == 0) R.string.series_empty_title else R.string.series_empty_filtered_title
                                    ),
                                    subtitle = stringResource(
                                        if (state.totalSeriesCount == 0) R.string.series_empty_subtitle else R.string.series_empty_filtered_subtitle
                                    ),
                                    primaryLabel = stringResource(R.string.series_add_manual),
                                    onPrimaryClick = { showAddDialog = true }
                                )
                            }
                        }
                        else -> {
                            itemsIndexed(
                                items = state.items,
                                key = { idx, item -> "series_${item.series.key}_$idx" }
                            ) { _, itemUi ->
                                MySeriesCard(
                                    item = itemUi,
                                    onContinue = { actions.onContinue(itemUi.series) },
                                    onEpisodes = { actions.onOpenEpisodes(itemUi.series) },
                                    onMore = { longPressTarget = itemUi },
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }
                    }

                    item(span = { GridItemSpan(spanCount) }, key = "nav_spacer") {
                        Spacer(modifier = Modifier.navigationBarsPadding())
                    }
                }
            }

            if (state.waitingIptvMessage != null) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(colorScheme.scrim),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, extras.glassStroke)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator(color = colorScheme.primary, modifier = Modifier.size(26.dp))
                            Text(
                                text = state.waitingIptvMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }

    // Sort Modal Bottom Sheet
    if (showSortSheet) {
        val sortOptions = listOf(
            SeriesPrefs.SORT_LAST_WATCHED to stringResource(R.string.series_sort_last),
            SeriesPrefs.SORT_PROGRESS to stringResource(R.string.series_sort_progress),
            SeriesPrefs.SORT_NAME to stringResource(R.string.series_sort_name),
            SeriesPrefs.SORT_EPISODES to stringResource(R.string.series_sort_episodes)
        )
        val selectedIdx = sortOptions.indexOfFirst { it.first == state.sortMode }.coerceAtLeast(0)
        HomeUxModalSheet(
            title = stringResource(R.string.series_sort_title),
            onDismiss = { showSortSheet = false }
        ) {
            HomeUxSheetRadioList(
                options = sortOptions.map { it.second },
                selectedIndex = selectedIdx,
                onSelect = { idx ->
                    showSortSheet = false
                    actions.onSortChange(sortOptions[idx].first)
                }
            )
        }
    }

    // Manual Add Series/Anime Dialog
    if (showAddDialog) {
        AddManualSeriesDialog(
            onDismiss = { showAddDialog = false },
            onSave = { title, isAnime, completed ->
                showAddDialog = false
                actions.onAddManualSeries(title, isAnime, completed)
            }
        )
    }

    // Series Actions Modal Sheet
    val lp = longPressTarget
    if (lp != null) {
        HomeUxModalSheet(
            title = lp.title,
            subtitle = bidiLtr(lp.countLine),
            onDismiss = { longPressTarget = null }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HomeUxSheetActionRow(
                    label = stringResource(
                        if (lp.isCompleted) R.string.series_mark_unfinished else R.string.series_mark_completed
                    ),
                    iconRes = R.drawable.ic_check,
                    isSelected = lp.isCompleted,
                    onClick = {
                        longPressTarget = null
                        actions.onToggleCompleted(lp.series)
                    }
                )
                HomeUxSheetActionRow(
                    label = stringResource(
                        if (lp.isWatchlist) R.string.series_remove_watchlist else R.string.series_add_watchlist
                    ),
                    iconRes = if (lp.isWatchlist) R.drawable.ic_star_filled else R.drawable.ic_star_outline,
                    isSelected = lp.isWatchlist,
                    onClick = {
                        longPressTarget = null
                        actions.onToggleWatchlist(lp.series)
                    }
                )
                HomeUxSheetActionRow(
                    label = stringResource(R.string.series_episodes),
                    iconRes = R.drawable.ic_series,
                    onClick = {
                        longPressTarget = null
                        actions.onOpenEpisodes(lp.series)
                    }
                )
                if (lp.seeded) {
                    HomeUxSheetActionRow(
                        label = stringResource(R.string.series_remove_manual),
                        iconRes = R.drawable.ic_delete,
                        isDestructive = true,
                        onClick = {
                            longPressTarget = null
                            actions.onRemoveManual(lp.series)
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MySeriesCard(
    item: SeriesItemUi,
    onContinue: () -> Unit,
    onEpisodes: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    MyPlyrPressableCard(
        onClick = onEpisodes,
        onLongClick = onMore,
        containerColor = colorScheme.surfaceContainerLow,
        borderColor = colorScheme.outlineVariant.copy(alpha = 0.48f),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .width(74.dp)
                        .aspectRatio(2f / 3f)
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        MyPlyrSeriesPosterImage(
                            seriesTitle = item.title,
                            contentDescription = item.title,
                            placeholderRes = R.drawable.ic_series,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (item.percent in 0..100) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xCC070A10),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                            ) {
                                Text(
                                    text = bidiLtr("${item.percent}%"),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = extras.onScrimText,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (item.isAnime) {
                            MyPlyrBadgePill(
                                text = stringResource(R.string.series_kind_anime),
                                containerColor = extras.seriesAccent.copy(alpha = 0.16f),
                                contentColor = extras.seriesAccent
                            )
                        }
                        item.statusBadge?.let { st ->
                            MyPlyrBadgePill(
                                text = st,
                                containerColor = if (item.isCompleted) extras.successContainer else colorScheme.primary.copy(alpha = 0.14f),
                                contentColor = if (item.isCompleted) extras.success else colorScheme.primary
                            )
                        }
                    }

                    if (item.metaLine.isNotEmpty()) {
                        Text(
                            text = bidiLtr(item.metaLine),
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        text = bidiLtr(item.countLine),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = if (item.isCompleted) extras.success else colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        if (item.continueLabel != null) {
                            Button(
                                onClick = {
                                    UiPolish.performLightHaptic(hostView)
                                    onContinue()
                                },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colorScheme.primary,
                                    contentColor = contrastForegroundFor(colorScheme.primary)
                                ),
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .height(38.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_play),
                                    contentDescription = null,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = bidiLtr(item.continueLabel),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                UiPolish.performLightHaptic(hostView)
                                onEpisodes()
                            },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(38.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.series_episodes),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }

                        HomeUxOverflowIconButton(
                            contentDescription = stringResource(R.string.home_more_options),
                            onClick = onMore,
                            size = 38.dp
                        )
                    }
                }
            }

            if (item.percent in 1..99) {
                MyPlyrProgressBar(
                    progress = (item.percent / 100f).coerceIn(0f, 1f),
                    height = 3.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun AddManualSeriesDialog(
    onDismiss: () -> Unit,
    onSave: (title: String, isAnime: Boolean, completed: Boolean) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var isAnime by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(true) }

    MyPlyrFormDialog(
        title = stringResource(R.string.series_dialog_title),
        confirmText = stringResource(R.string.series_dialog_save),
        dismissText = stringResource(R.string.series_dialog_cancel),
        confirmEnabled = title.trim().isNotEmpty(),
        onConfirm = {
            val t = title.trim()
            if (t.isNotEmpty()) onSave(t, isAnime, completed)
        },
        onDismiss = onDismiss
    ) {
        MyPlyrTextField(
            value = title,
            onValueChange = { title = it },
            label = stringResource(R.string.series_dialog_hint),
            leadingIconRes = R.drawable.ic_series
        )
        MyPlyrSegmentedTabs(
            items = listOf(
                false to stringResource(R.string.series_kind_series),
                true to stringResource(R.string.series_kind_anime)
            ),
            selected = isAnime,
            onSelect = { isAnime = it }
        )
        MyPlyrSegmentedTabs(
            items = listOf(
                true to stringResource(R.string.series_dialog_completed),
                false to stringResource(R.string.series_dialog_in_progress)
            ),
            selected = completed,
            onSelect = { completed = it }
        )
    }
}
