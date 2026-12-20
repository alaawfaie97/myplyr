package com.myplyr.mobile.compose

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import com.myplyr.mobile.EpisodeTitleHelper
import com.myplyr.mobile.HistoryGroupingHelper
import com.myplyr.mobile.HistoryStore
import com.myplyr.mobile.MediaPlayResolver
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.UiPolish
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import com.myplyr.mobile.i18n.T

data class HistoryGroupUi(
    val group: HistoryGroupingHelper.HistoryGroup,
    val title: String,
    val badge: String,
    val isDownloaded: Boolean,
    val progressLine: String,
    val dateLine: String,
    val progressFraction: Float,
    val showProgressBar: Boolean,
    val iconUrl: String,
    val episodesChipText: String?,
    val sourceBadge: String? = null
)

data class HistoryEpisodeChoiceUi(
    val json: JSONObject,
    val badge: String,
    val label: String,
    val isCompleted: Boolean
)

data class HistoryUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val groupedMode: Boolean = true,
    val searchQuery: String = "",
    val subtitle: String = "",
    val items: List<HistoryGroupUi> = emptyList(),
    val typeFilter: String = HistoryFilterHelper.TYPE_ALL,
    val statusFilter: String = HistoryFilterHelper.STATUS_ALL,
    val stats: HistoryStore.WatchStats = HistoryStore.WatchStats(0, 0, 0, 0L),
    val formattedWatchTime: String = HistoryFilterHelper.formatWatchTimeArabic(0L)
)

interface HistoryScreenActions {
    fun onBack()
    fun onGroupedModeChange(grouped: Boolean)
    fun onSearchQueryChange(query: String)
    fun onTypeFilterChange(typeFilter: String)
    fun onStatusFilterChange(statusFilter: String)
    fun onResumeGroup(group: HistoryGroupingHelper.HistoryGroup)
    fun onPlayEpisode(episodeJson: JSONObject, isCompleted: Boolean)
    fun onDeleteGroup(group: HistoryGroupingHelper.HistoryGroup)
    fun onClearCompleted()
    fun onClearAllHistory()
}

/**
 * Pure-JVM helpers for history type/status classification, filtering, and Arabic watch-time formatting.
 */
object HistoryFilterHelper {
    const val TYPE_ALL = "all"
    const val TYPE_MOVIE = "movie"
    const val TYPE_SERIES = "series"
    const val TYPE_LIVE = "live"
    const val TYPE_STREMIO = "stremio"
    const val TYPE_LOCAL = "local"

    const val STATUS_ALL = "all"
    const val STATUS_IN_PROGRESS = "in_progress"
    const val STATUS_COMPLETED = "completed"

    @JvmStatic
    fun normalizeTypeFilter(raw: String?): String {
        return when (raw?.trim()?.lowercase(Locale.ROOT)) {
            TYPE_MOVIE -> TYPE_MOVIE
            TYPE_SERIES -> TYPE_SERIES
            TYPE_LIVE -> TYPE_LIVE
            TYPE_STREMIO -> TYPE_STREMIO
            TYPE_LOCAL -> TYPE_LOCAL
            else -> TYPE_ALL
        }
    }

    @JvmStatic
    fun normalizeStatusFilter(raw: String?): String {
        return when (raw?.trim()?.lowercase(Locale.ROOT)) {
            STATUS_IN_PROGRESS -> STATUS_IN_PROGRESS
            STATUS_COMPLETED -> STATUS_COMPLETED
            else -> STATUS_ALL
        }
    }

    private fun latestOrFirst(group: HistoryGroupingHelper.HistoryGroup): JSONObject? {
        return group.latestItem ?: group.episodes.firstOrNull { it != null }
    }

    @JvmStatic
    fun isLiveGroup(group: HistoryGroupingHelper.HistoryGroup?): Boolean {
        if (group == null) return false
        if (group.isLive) return true
        val item = latestOrFirst(group) ?: return false
        val type = item.optString("type", "").trim()
        val key = item.optString("key", "").trim()
        return "live".equals(type, ignoreCase = true) ||
            key.startsWith("iptv:live:", ignoreCase = true)
    }

    @JvmStatic
    fun isStremioGroup(group: HistoryGroupingHelper.HistoryGroup?): Boolean {
        if (group == null) return false
        val checkItem: (JSONObject?) -> Boolean = { item ->
            if (item == null) {
                false
            } else {
                val url = item.optString("url", "").trim()
                val key = item.optString("key", "").trim()
                val type = item.optString("type", "").trim()
                url.startsWith("stremio:", ignoreCase = true) ||
                    key.startsWith("stremio:", ignoreCase = true) ||
                    "stremio".equals(type, ignoreCase = true)
            }
        }
        if (checkItem(group.latestItem)) return true
        return group.episodes.any { checkItem(it) }
    }

    @JvmStatic
    fun isLocalGroup(group: HistoryGroupingHelper.HistoryGroup?): Boolean {
        if (group == null) return false
        val item = latestOrFirst(group) ?: return false
        val url = item.optString("url", "").trim()
        val key = item.optString("key", "").trim()
        val type = item.optString("type", "").trim()
        return "local".equals(type, ignoreCase = true) ||
            "audio".equals(type, ignoreCase = true) ||
            url.startsWith("content://", ignoreCase = true) ||
            url.startsWith("file://", ignoreCase = true) ||
            url.startsWith("/") ||
            key.startsWith("local:", ignoreCase = true)
    }

    @JvmStatic
    fun isSeriesGroup(group: HistoryGroupingHelper.HistoryGroup?): Boolean {
        if (group == null || isLiveGroup(group)) return false
        if (group.isSeries) return true
        val item = latestOrFirst(group) ?: return false
        val url = item.optString("url", "").trim()
        val key = item.optString("key", "").trim()
        val type = item.optString("type", "").trim()
        val seriesField = item.optString("series", "").trim()
        return "series".equals(type, ignoreCase = true) ||
            key.startsWith("iptv:ep:", ignoreCase = true) ||
            key.startsWith("stremio:series:", ignoreCase = true) ||
            url.startsWith("stremio:series:", ignoreCase = true) ||
            url.contains("/series/", ignoreCase = true) ||
            seriesField.isNotEmpty()
    }

    @JvmStatic
    fun isMovieGroup(group: HistoryGroupingHelper.HistoryGroup?): Boolean {
        if (group == null || isLiveGroup(group)) return false
        val item = latestOrFirst(group)
        val type = item?.optString("type", "")?.trim().orEmpty()
        if ("movie".equals(type, ignoreCase = true) || "vod".equals(type, ignoreCase = true)) {
            return !isSeriesGroup(group)
        }
        if ("stremio".equals(type, ignoreCase = true)) return false
        return !isSeriesGroup(group) && !isLocalGroup(group)
    }

    @JvmStatic
    fun matchesType(group: HistoryGroupingHelper.HistoryGroup?, typeFilter: String?): Boolean {
        if (group == null) return false
        return when (normalizeTypeFilter(typeFilter)) {
            TYPE_MOVIE -> isMovieGroup(group)
            TYPE_SERIES -> isSeriesGroup(group)
            TYPE_LIVE -> isLiveGroup(group)
            TYPE_STREMIO -> isStremioGroup(group)
            TYPE_LOCAL -> isLocalGroup(group)
            else -> true
        }
    }

    @JvmStatic
    fun matchesStatus(group: HistoryGroupingHelper.HistoryGroup?, statusFilter: String?): Boolean {
        if (group == null) return false
        return when (normalizeStatusFilter(statusFilter)) {
            STATUS_COMPLETED -> group.isCompleted
            STATUS_IN_PROGRESS -> {
                !isLiveGroup(group) &&
                    !group.isCompleted &&
                    (group.pos > 0L || (isSeriesGroup(group) && group.watchedCount > 1))
            }
            else -> true
        }
    }

    @JvmStatic
    @JvmOverloads
    fun filterGroups(
        groups: List<HistoryGroupingHelper.HistoryGroup>?,
        query: String? = "",
        typeFilter: String? = TYPE_ALL,
        statusFilter: String? = STATUS_ALL
    ): List<HistoryGroupingHelper.HistoryGroup> {
        if (groups.isNullOrEmpty()) return emptyList()
        val queried = HistoryGroupingHelper.filterByQuery(groups, query.orEmpty())
        val normType = normalizeTypeFilter(typeFilter)
        val normStatus = normalizeStatusFilter(statusFilter)
        if (normType == TYPE_ALL && normStatus == STATUS_ALL) return queried
        return queried.filter { g ->
            matchesType(g, normType) && matchesStatus(g, normStatus)
        }
    }

    @JvmStatic
    fun formatWatchTimeArabic(totalWatchedMs: Long): String {
        if (totalWatchedMs <= 0L) return T.tr("0 د", "0m")
        val totalMin = totalWatchedMs / 60_000L
        if (totalMin < 1L) return T.tr("أقل من دقيقة", "Less than a minute")
        val hours = totalMin / 60L
        val mins = totalMin % 60L
        return when {
            hours > 0L && mins > 0L -> "$hours س $mins د"
            hours > 0L -> "$hours س"
            else -> "$mins د"
        }
    }
}

class HistoryComposeController internal constructor(
    private val uiState: MutableState<HistoryUiState>
) {
    fun updateState(newState: HistoryUiState) {
        uiState.value = newState
    }
}

object HistoryComposeHost {

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: HistoryUiState,
        actions: HistoryScreenActions
    ): HistoryComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                HistoryComposeScreen(state = state, actions = actions)
            }
        }
        return HistoryComposeController(uiState)
    }

    @JvmOverloads
    @JvmStatic
    fun buildState(
        context: Context,
        themeId: String,
        groupedMode: Boolean,
        searchQuery: String,
        typeFilter: String = HistoryFilterHelper.TYPE_ALL,
        statusFilter: String = HistoryFilterHelper.STATUS_ALL
    ): HistoryUiState {
        val store = HistoryStore.getInstance(context)
        val raw = store.all
        val stats = store.computeStats()
        val normType = HistoryFilterHelper.normalizeTypeFilter(typeFilter)
        val normStatus = HistoryFilterHelper.normalizeStatusFilter(statusFilter)
        val groups = if (groupedMode) {
            HistoryGroupingHelper.groupByWhereILeftOff(raw)
        } else {
            HistoryGroupingHelper.asFlatList(raw)
        }
        val filtered = HistoryFilterHelper.filterGroups(groups, searchQuery, normType, normStatus)

        val items = filtered.map { g ->
            val latest = g.latestItem
            val rawTitle = latest?.optString("title", T.tr("فيديو", "Video")) ?: g.displayTitle
            val url = latest?.optString("url", "").orEmpty()
            val iconUrl = latest?.optString("iconUrl", "").orEmpty()
            val downloaded = MediaPlayResolver.isDownloaded(context, url, rawTitle) ||
                MediaPlayResolver.isDownloaded(context, url, g.displayTitle)
            val showProg = !g.isLive && g.dur > 0L && g.pos > 0L
            val frac = if (showProg) (g.pos.toFloat() / g.dur.toFloat()).coerceIn(0f, 1f) else 0f
            val epChip = if (g.watchedCount > 1) {
                context.getString(R.string.history_episodes_count_chip, g.watchedCount) ?: "${g.watchedCount}"
            } else {
                null
            }
            val srcBadge = when {
                HistoryFilterHelper.isStremioGroup(g) -> "Stremio"
                HistoryFilterHelper.isLocalGroup(g) -> context.getString(R.string.history_chip_local) ?: T.tr("محلي", "Local")
                else -> null
            }
            HistoryGroupUi(
                group = g,
                title = g.displayTitle,
                badge = g.badgeText(),
                isDownloaded = downloaded,
                progressLine = g.progressText(),
                dateLine = formatRelativeDate(g.lastWatchedTs),
                progressFraction = frac,
                showProgressBar = showProg,
                iconUrl = iconUrl,
                episodesChipText = epChip,
                sourceBadge = srcBadge
            )
        }

        val subtitle = context.getString(
            if (groupedMode) R.string.history_grouped_count else R.string.history_count,
            items.size
        ) ?: items.size.toString()

        return HistoryUiState(
            themeId = MyPlyrComposeThemeDefaults.normalizeThemeId(themeId),
            groupedMode = groupedMode,
            searchQuery = searchQuery,
            subtitle = subtitle,
            items = items,
            typeFilter = normType,
            statusFilter = normStatus,
            stats = stats,
            formattedWatchTime = HistoryFilterHelper.formatWatchTimeArabic(stats.totalWatchedMs)
        )
    }

    private fun formatRelativeDate(ts: Long): String {
        if (ts <= 0L) return ""
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val fullFmt = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
        val now = Calendar.getInstance()
        val cal = Calendar.getInstance().apply { timeInMillis = ts }
        val isToday = now.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR)
        now.add(Calendar.DAY_OF_YEAR, -1)
        val isYesterday = now.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR)
        return when {
            isToday -> "اليوم • ${timeFmt.format(Date(ts))}"
            isYesterday -> "أمس • ${timeFmt.format(Date(ts))}"
            else -> fullFmt.format(Date(ts))
        }
    }
}

private enum class HistoryDateBucket { TODAY, YESTERDAY, EARLIER }

private fun classifyHistoryBucket(ts: Long): HistoryDateBucket {
    if (ts <= 0L) return HistoryDateBucket.EARLIER
    val now = Calendar.getInstance()
    val cal = Calendar.getInstance().apply { timeInMillis = ts }
    if (now.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR)
    ) {
        return HistoryDateBucket.TODAY
    }
    now.add(Calendar.DAY_OF_YEAR, -1)
    if (now.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR)
    ) {
        return HistoryDateBucket.YESTERDAY
    }
    return HistoryDateBucket.EARLIER
}

@Composable
private fun HistoryComposeScreen(
    state: HistoryUiState,
    actions: HistoryScreenActions
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val config = LocalConfiguration.current
    val spanCount = homeUxGridSpan(config.screenWidthDp)

    var showSearch by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showClearCompletedConfirm by remember { mutableStateOf(false) }
    var deleteGroupCandidate by remember { mutableStateOf<HistoryGroupingHelper.HistoryGroup?>(null) }
    var episodesGroupCandidate by remember { mutableStateOf<HistoryGroupingHelper.HistoryGroup?>(null) }

    val hasActiveFilter = state.typeFilter != HistoryFilterHelper.TYPE_ALL ||
        state.statusFilter != HistoryFilterHelper.STATUS_ALL

    val bucketedItems = remember(state.items) {
        val grouped = linkedMapOf<HistoryDateBucket, MutableList<HistoryGroupUi>>()
        for (item in state.items) {
            val bucket = classifyHistoryBucket(item.group.lastWatchedTs)
            grouped.getOrPut(bucket) { mutableListOf() }.add(item)
        }
        grouped.entries.toList()
    }

    MyPlyrCinemaScreenBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .homeUxCutoutHorizontal()
        ) {
            MyPlyrTopBar(
                title = stringResource(R.string.history_title),
                subtitle = bidiLtr(state.subtitle),
                onBack = actions::onBack,
                actions = {
                    MyPlyrCircleIconButton(
                        iconRes = R.drawable.ic_search,
                        contentDescription = stringResource(R.string.history_search_action),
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
                    if (state.stats.totalItems > 0 || state.items.isNotEmpty()) {
                        MyPlyrCircleIconButton(
                            iconRes = R.drawable.ic_delete,
                            contentDescription = stringResource(R.string.history_clear_all),
                            onClick = { showClearConfirm = true },
                            iconTint = extras.danger
                        )
                    }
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
                    placeholder = stringResource(R.string.history_search_hint),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                )
            }

            MyPlyrSegmentedTabs(
                items = listOf(
                    true to stringResource(R.string.history_tab_where_left_off),
                    false to stringResource(R.string.history_tab_all_episodes)
                ),
                selected = state.groupedMode,
                onSelect = actions::onGroupedModeChange,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
            )

            if (state.stats.totalItems > 0) {
                HistoryInsightsBanner(
                    stats = state.stats,
                    formattedWatchTime = state.formattedWatchTime,
                    onClearCompletedClick = { showClearCompletedConfirm = true },
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                )
            }

            if (state.stats.totalItems > 0 || hasActiveFilter) {
                HistoryFilterChipRow(
                    typeFilter = state.typeFilter,
                    statusFilter = state.statusFilter,
                    onTypeFilterChange = actions::onTypeFilterChange,
                    onStatusFilterChange = actions::onStatusFilterChange,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }

            if (state.items.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .imePadding()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (state.searchQuery.isNotBlank()) {
                        MyPlyrEmptyStateCard(
                            iconRes = R.drawable.ic_search,
                            title = stringResource(R.string.history_search_empty_title),
                            subtitle = stringResource(R.string.history_search_empty_sub),
                            primaryLabel = stringResource(R.string.home_clear_search),
                            onPrimaryClick = { actions.onSearchQueryChange("") }
                        )
                    } else if (hasActiveFilter && state.stats.totalItems > 0) {
                        MyPlyrEmptyStateCard(
                            iconRes = R.drawable.ic_history,
                            title = stringResource(R.string.history_filter_empty_title),
                            subtitle = stringResource(R.string.history_filter_empty_sub),
                            primaryLabel = stringResource(R.string.history_reset_filters_btn),
                            onPrimaryClick = {
                                actions.onStatusFilterChange(HistoryFilterHelper.STATUS_ALL)
                                actions.onTypeFilterChange(HistoryFilterHelper.TYPE_ALL)
                            }
                        )
                    } else {
                        MyPlyrEmptyStateCard(
                            iconRes = R.drawable.ic_history,
                            title = stringResource(R.string.history_empty),
                            subtitle = ""
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(spanCount),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .imePadding(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    bucketedItems.forEach { (bucket, groupList) ->
                        val headerTitleRes = when (bucket) {
                            HistoryDateBucket.TODAY -> R.string.history_group_today
                            HistoryDateBucket.YESTERDAY -> R.string.history_group_yesterday
                            HistoryDateBucket.EARLIER -> R.string.history_group_earlier
                        }
                        item(
                            span = { GridItemSpan(spanCount) },
                            key = "hist_hdr_${bucket.name}"
                        ) {
                            MyPlyrSectionHeader(
                                title = stringResource(headerTitleRes),
                                iconRes = R.drawable.ic_history,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }

                        itemsIndexed(
                            items = groupList,
                            key = { idx, item -> "hist_${bucket.name}_${item.title}_${item.group.lastWatchedTs}_$idx" }
                        ) { _, itemUi ->
                            HistoryItemCard(
                                item = itemUi,
                                onResume = { actions.onResumeGroup(itemUi.group) },
                                onShowEpisodes = { episodesGroupCandidate = itemUi.group },
                                onDelete = { deleteGroupCandidate = itemUi.group },
                                modifier = Modifier.animateItem()
                            )
                        }
                    }

                    item(span = { GridItemSpan(spanCount) }, key = "nav_spacer") {
                        Spacer(modifier = Modifier.navigationBarsPadding())
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        MyPlyrConfirmDialog(
            title = stringResource(R.string.history_clear_all),
            message = stringResource(R.string.history_clear_confirm),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            isDestructive = true,
            onConfirm = {
                showClearConfirm = false
                actions.onClearAllHistory()
            },
            onDismiss = { showClearConfirm = false }
        )
    }

    if (showClearCompletedConfirm && state.stats.completedCount > 0) {
        MyPlyrConfirmDialog(
            title = stringResource(R.string.history_clear_completed_confirm_title),
            message = stringResource(R.string.history_clear_completed_confirm_msg, state.stats.completedCount),
            confirmText = stringResource(R.string.history_clear_completed_btn),
            dismissText = stringResource(R.string.cancel),
            isDestructive = true,
            onConfirm = {
                showClearCompletedConfirm = false
                actions.onClearCompleted()
            },
            onDismiss = { showClearCompletedConfirm = false }
        )
    }

    val delGroup = deleteGroupCandidate
    if (delGroup != null) {
        val msg = if (delGroup.watchedCount > 1) {
            stringResource(R.string.history_delete_series_confirm, delGroup.displayTitle, delGroup.watchedCount)
        } else {
            stringResource(R.string.history_delete_confirm)
        }
        MyPlyrConfirmDialog(
            title = delGroup.displayTitle,
            message = msg,
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            isDestructive = true,
            onConfirm = {
                deleteGroupCandidate = null
                actions.onDeleteGroup(delGroup)
            },
            onDismiss = { deleteGroupCandidate = null }
        )
    }

    val epGroup = episodesGroupCandidate
    if (epGroup != null) {
        val doneStr = stringResource(R.string.history_episode_done)
        val choices = remember(epGroup, doneStr) {
            epGroup.episodes.mapNotNull { ep ->
                if (ep == null) return@mapNotNull null
                val disp = HistoryGroupingHelper.resolveItem(ep)
                val badge = disp.arabicBadge().ifEmpty { disp.shortCode().ifEmpty { disp.playerTitle() } }
                val epLabel = if (disp.episodeName.isNotEmpty()) "$badge — ${disp.episodeName}" else badge
                val p = maxOf(0L, ep.optLong("pos", 0L))
                val du = maxOf(0L, ep.optLong("dur", 0L))
                val completed = HistoryGroupingHelper.isItemCompleted(p, du)
                val prog = if (completed) doneStr else EpisodeTitleHelper.formatProgressSummary(p, du)
                HistoryEpisodeChoiceUi(
                    json = ep,
                    badge = badge,
                    label = epLabel,
                    isCompleted = completed
                ) to prog
            }
        }
        HomeUxModalSheet(
            title = epGroup.displayTitle,
            subtitle = bidiLtr(stringResource(R.string.history_episodes_count_chip, epGroup.watchedCount)),
            onDismiss = { episodesGroupCandidate = null }
        ) {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
            ) {
                itemsIndexed(choices) { _, (ch, prog) ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colorScheme.surfaceContainer,
                        border = BorderStroke(
                            1.dp,
                            if (ch.isCompleted) extras.success.copy(alpha = 0.4f)
                            else colorScheme.outlineVariant.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                UiPolish.performLightHaptic(hostView)
                                episodesGroupCandidate = null
                                actions.onPlayEpisode(ch.json, ch.isCompleted)
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (ch.isCompleted) extras.successContainer else colorScheme.primary.copy(alpha = 0.14f),
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(
                                            if (ch.isCompleted) R.drawable.ic_check else R.drawable.ic_play
                                        ),
                                        contentDescription = null,
                                        tint = if (ch.isCompleted) extras.success else colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = bidiLtr(ch.label),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (prog.isNotEmpty()) {
                                    Text(
                                        text = bidiLtr(prog),
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        color = if (ch.isCompleted) extras.success else colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryItemCard(
    item: HistoryGroupUi,
    onResume: () -> Unit,
    onShowEpisodes: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val placeholderRes = if (item.group.isLive) R.drawable.ic_tv else R.drawable.ic_movie

    MyPlyrPressableCard(
        onClick = onResume,
        containerColor = colorScheme.surfaceContainerLow,
        borderColor = colorScheme.outlineVariant.copy(alpha = 0.5f),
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
                        .width(66.dp)
                        .aspectRatio(2f / 3f)
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        MyPlyrPosterImage(
                            imageUrl = item.iconUrl,
                            seriesTitleFallback = if (!item.group.isLive) item.title else null,
                            contentDescription = item.title,
                            placeholderRes = placeholderRes,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (item.group.isCompleted) {
                            Surface(
                                shape = CircleShape,
                                color = extras.successContainer.copy(alpha = 0.94f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(20.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_check),
                                        contentDescription = null,
                                        tint = extras.success,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        } else if (item.group.isLive) {
                            Surface(
                                shape = CircleShape,
                                color = extras.liveBadgeBg,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(4.dp)
                                    .size(8.dp)
                            ) {}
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
                        if (item.badge.isNotEmpty()) {
                            MyPlyrBadgePill(
                                text = bidiLtr(item.badge),
                                containerColor = if (item.group.isLive) extras.liveBadgeBg else colorScheme.primary.copy(alpha = 0.14f),
                                contentColor = if (item.group.isLive) extras.liveBadgeText else colorScheme.primary
                            )
                        }
                        if (!item.sourceBadge.isNullOrBlank()) {
                            MyPlyrBadgePill(
                                text = bidiLtr(item.sourceBadge),
                                containerColor = colorScheme.surfaceContainerHigh,
                                contentColor = colorScheme.onSurfaceVariant,
                                borderColor = colorScheme.outlineVariant.copy(alpha = 0.45f)
                            )
                        }
                        if (item.isDownloaded) {
                            MyPlyrBadgePill(
                                text = stringResource(R.string.download_status_completed),
                                containerColor = extras.successContainer,
                                contentColor = extras.success
                            )
                        }
                        if (item.episodesChipText != null) {
                            MyPlyrBadgePill(
                                text = bidiLtr(item.episodesChipText),
                                containerColor = colorScheme.surfaceContainerHigh,
                                contentColor = colorScheme.onSurfaceVariant,
                                borderColor = colorScheme.outlineVariant.copy(alpha = 0.55f),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        UiPolish.performLightHaptic(hostView)
                                        onShowEpisodes()
                                    }
                            )
                        }
                    }

                    if (item.progressLine.isNotEmpty()) {
                        Text(
                            text = bidiLtr(item.progressLine),
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = if (item.group.isCompleted) extras.success else colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (item.dateLine.isNotEmpty()) {
                        Text(
                            text = bidiLtr(item.dateLine),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        Button(
                            onClick = {
                                UiPolish.performLightHaptic(hostView)
                                onResume()
                            },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colorScheme.primary,
                                contentColor = contrastForegroundFor(colorScheme.primary)
                            ),
                            modifier = Modifier.height(38.dp)
                        ) {
                            Icon(
                                painter = painterResource(if (item.group.isCompleted) R.drawable.ic_restart else R.drawable.ic_play),
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = stringResource(
                                    if (item.group.isCompleted) R.string.history_replay_btn else R.string.history_continue_btn
                                ),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        MyPlyrCircleIconButton(
                            iconRes = R.drawable.ic_delete,
                            contentDescription = stringResource(R.string.delete),
                            onClick = {
                                UiPolish.performLightHaptic(hostView)
                                onDelete()
                            },
                            containerColor = colorScheme.surfaceContainerHigh,
                            iconTint = extras.danger,
                            size = 40.dp,
                            iconSize = 18.dp
                        )
                    }
                }
            }

            if (item.showProgressBar && item.progressFraction > 0f) {
                MyPlyrProgressBar(
                    progress = item.progressFraction,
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
private fun HistoryInsightsBanner(
    stats: HistoryStore.WatchStats,
    formattedWatchTime: String,
    onClearCompletedClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_stats),
                    contentDescription = null,
                    tint = colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = stringResource(R.string.history_insights_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (stats.completedCount > 0) {
                    var focused by remember { mutableStateOf(false) }
                    Surface(
                        shape = CircleShape,
                        color = extras.dangerContainer.copy(alpha = 0.78f),
                        border = BorderStroke(
                            width = if (focused) 1.5.dp else 1.dp,
                            color = if (focused) extras.focusRing else extras.danger.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier
                            .onFocusChanged { focused = it.isFocused }
                            .cinemaFocusRing(focused = focused, shape = CircleShape, scaleOnFocus = 1.02f)
                            .clip(CircleShape)
                            .semantics { role = Role.Button }
                            .clickable {
                                UiPolish.performLightHaptic(hostView)
                                onClearCompletedClick()
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_delete),
                                contentDescription = null,
                                tint = extras.danger,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = bidiLtr(stringResource(R.string.history_clear_completed_pill, stats.completedCount)),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = extras.danger,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HistoryInsightMetric(
                    value = stats.totalItems.toString(),
                    label = stringResource(R.string.history_insights_total_label),
                    accentColor = colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                HistoryInsightMetric(
                    value = stats.inProgressCount.toString(),
                    label = stringResource(R.string.history_insights_in_progress_label),
                    accentColor = extras.info,
                    modifier = Modifier.weight(1f)
                )
                HistoryInsightMetric(
                    value = formattedWatchTime,
                    label = stringResource(R.string.history_insights_watch_time_label),
                    accentColor = extras.gold,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun HistoryInsightMetric(
    value: String,
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = bidiLtr(value),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private data class HistoryFilterChipSpec(
    val id: String,
    val label: String,
    val iconRes: Int?,
    val isSelected: Boolean,
    val onClick: () -> Unit
)

@Composable
private fun HistoryFilterChipRow(
    typeFilter: String,
    statusFilter: String,
    onTypeFilterChange: (String) -> Unit,
    onStatusFilterChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val hostView = LocalView.current

    val statusChips = listOf(
        HistoryFilterChipSpec(
            id = "all",
            label = stringResource(R.string.history_chip_all),
            iconRes = null,
            isSelected = typeFilter == HistoryFilterHelper.TYPE_ALL &&
                statusFilter == HistoryFilterHelper.STATUS_ALL,
            onClick = {
                onStatusFilterChange(HistoryFilterHelper.STATUS_ALL)
                onTypeFilterChange(HistoryFilterHelper.TYPE_ALL)
            }
        ),
        HistoryFilterChipSpec(
            id = "status_in_progress",
            label = stringResource(R.string.history_chip_in_progress),
            iconRes = R.drawable.ic_play,
            isSelected = statusFilter == HistoryFilterHelper.STATUS_IN_PROGRESS,
            onClick = {
                val next = if (statusFilter == HistoryFilterHelper.STATUS_IN_PROGRESS) {
                    HistoryFilterHelper.STATUS_ALL
                } else {
                    HistoryFilterHelper.STATUS_IN_PROGRESS
                }
                onStatusFilterChange(next)
            }
        ),
        HistoryFilterChipSpec(
            id = "status_completed",
            label = stringResource(R.string.history_chip_completed),
            iconRes = R.drawable.ic_check,
            isSelected = statusFilter == HistoryFilterHelper.STATUS_COMPLETED,
            onClick = {
                val next = if (statusFilter == HistoryFilterHelper.STATUS_COMPLETED) {
                    HistoryFilterHelper.STATUS_ALL
                } else {
                    HistoryFilterHelper.STATUS_COMPLETED
                }
                onStatusFilterChange(next)
            }
        )
    )

    val typeChips = listOf(
        HistoryFilterChipSpec(
            id = "type_series",
            label = stringResource(R.string.history_chip_series),
            iconRes = R.drawable.ic_series,
            isSelected = typeFilter == HistoryFilterHelper.TYPE_SERIES,
            onClick = {
                onTypeFilterChange(
                    if (typeFilter == HistoryFilterHelper.TYPE_SERIES) HistoryFilterHelper.TYPE_ALL
                    else HistoryFilterHelper.TYPE_SERIES
                )
            }
        ),
        HistoryFilterChipSpec(
            id = "type_movie",
            label = stringResource(R.string.history_chip_movies),
            iconRes = R.drawable.ic_movie,
            isSelected = typeFilter == HistoryFilterHelper.TYPE_MOVIE,
            onClick = {
                onTypeFilterChange(
                    if (typeFilter == HistoryFilterHelper.TYPE_MOVIE) HistoryFilterHelper.TYPE_ALL
                    else HistoryFilterHelper.TYPE_MOVIE
                )
            }
        ),
        HistoryFilterChipSpec(
            id = "type_live",
            label = stringResource(R.string.history_chip_live),
            iconRes = R.drawable.ic_tv,
            isSelected = typeFilter == HistoryFilterHelper.TYPE_LIVE,
            onClick = {
                onTypeFilterChange(
                    if (typeFilter == HistoryFilterHelper.TYPE_LIVE) HistoryFilterHelper.TYPE_ALL
                    else HistoryFilterHelper.TYPE_LIVE
                )
            }
        ),
        HistoryFilterChipSpec(
            id = "type_stremio",
            label = stringResource(R.string.history_chip_stremio),
            iconRes = R.drawable.ic_stremio,
            isSelected = typeFilter == HistoryFilterHelper.TYPE_STREMIO,
            onClick = {
                onTypeFilterChange(
                    if (typeFilter == HistoryFilterHelper.TYPE_STREMIO) HistoryFilterHelper.TYPE_ALL
                    else HistoryFilterHelper.TYPE_STREMIO
                )
            }
        ),
        HistoryFilterChipSpec(
            id = "type_local",
            label = stringResource(R.string.history_chip_local),
            iconRes = R.drawable.ic_folder,
            isSelected = typeFilter == HistoryFilterHelper.TYPE_LOCAL,
            onClick = {
                onTypeFilterChange(
                    if (typeFilter == HistoryFilterHelper.TYPE_LOCAL) HistoryFilterHelper.TYPE_ALL
                    else HistoryFilterHelper.TYPE_LOCAL
                )
            }
        )
    )

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        itemsIndexed(statusChips, key = { _, chip -> chip.id }) { _, chip ->
            HistoryFilterChip(chip = chip, onHaptic = { UiPolish.performLightHaptic(hostView) })
        }
        item(key = "filter_divider") {
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(20.dp)
                    .background(colorScheme.outlineVariant.copy(alpha = 0.65f))
            )
        }
        itemsIndexed(typeChips, key = { _, chip -> chip.id }) { _, chip ->
            HistoryFilterChip(chip = chip, onHaptic = { UiPolish.performLightHaptic(hostView) })
        }
    }
}

@Composable
private fun HistoryFilterChip(
    chip: HistoryFilterChipSpec,
    onHaptic: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val bg by animateColorAsState(
        targetValue = if (chip.isSelected) {
            blendSurfaceColor(colorScheme.surfaceContainerHigh, colorScheme.primary, 0.22f)
        } else {
            colorScheme.surfaceContainerLow
        },
        animationSpec = tween(180),
        label = "histChipBg"
    )
    val border by animateColorAsState(
        targetValue = when {
            focused -> MyPlyrThemeExtras.colors.focusRing
            chip.isSelected -> colorScheme.primary
            else -> colorScheme.outlineVariant
        },
        animationSpec = tween(180),
        label = "histChipBorder"
    )
    val textColor by animateColorAsState(
        targetValue = if (chip.isSelected) colorScheme.primary else colorScheme.onSurfaceVariant,
        animationSpec = tween(180),
        label = "histChipText"
    )

    Surface(
        modifier = Modifier
            .height(36.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(CircleShape)
            .semantics {
                role = Role.Tab
                this.selected = chip.isSelected
            }
            .clickable {
                onHaptic()
                chip.onClick()
            },
        shape = CircleShape,
        color = bg,
        border = BorderStroke(if (focused) 2.dp else if (chip.isSelected) 1.25.dp else 1.dp, border)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 12.dp)
        ) {
            if (chip.iconRes != null) {
                Icon(
                    painter = painterResource(chip.iconRes),
                    contentDescription = null,
                    tint = textColor,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = chip.label,
                style = MaterialTheme.typography.labelMedium,
                color = textColor,
                maxLines = 1
            )
        }
    }
}
