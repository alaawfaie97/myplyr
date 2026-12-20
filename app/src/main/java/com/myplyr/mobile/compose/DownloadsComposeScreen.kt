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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myplyr.mobile.DownloadHelper
import com.myplyr.mobile.DownloadStore
import com.myplyr.mobile.LocalMediaActivity
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.UiPolish
import org.json.JSONObject
import java.io.File
import java.util.Locale
import com.myplyr.mobile.i18n.T

enum class DownloadTone {
    SUCCESS,
    FAILED,
    PAUSED,
    ACTIVE
}

data class DownloadItemUi(
    val json: JSONObject,
    val downloadId: Long,
    val title: String,
    val iconUrl: String,
    val status: Int,
    val statusText: String,
    val tone: DownloadTone,
    val showProgress: Boolean,
    val indeterminateProgress: Boolean,
    val progressFraction: Float,
    val canShare: Boolean,
    val errorText: String
)

data class DownloadsUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val subtitle: String = "",
    val hasPausedItems: Boolean = false,
    val items: List<DownloadItemUi> = emptyList(),
    val activeCount: Int = 0,
    val completedCount: Int = 0,
    val pausedCount: Int = 0,
    val failedCount: Int = 0,
    val totalCompletedBytes: Long = 0L,
    val formattedCompletedSize: String = "",
    val selectedFilter: String = DownloadsComposeHost.FILTER_ALL,
    val searchQuery: String = "",
    val filteredItems: List<DownloadItemUi> = items
)

interface DownloadsScreenActions {
    fun onBack()
    fun onPlay(item: JSONObject)
    fun onPause(downloadId: Long)
    fun onResume(downloadId: Long)
    fun onCompress(downloadId: Long, targetQuality: String)
    fun onShare(item: JSONObject)
    fun onDelete(item: JSONObject)
    fun onQueryChange(query: String) {}
    fun onFilterChange(filter: String) {}
    fun onPauseAll() {}
    fun onResumeAll() {}
    fun onClearFailed() {}
}

class DownloadsComposeController internal constructor(
    private val uiState: MutableState<DownloadsUiState>
) {
    fun updateState(newState: DownloadsUiState) {
        uiState.value = newState
    }
}

object DownloadsComposeHost {

    const val FILTER_ALL = "all"
    const val FILTER_ACTIVE = "active"
    const val FILTER_COMPLETED = "completed"
    const val FILTER_PAUSED = "paused"
    const val FILTER_FAILED = "failed"

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: DownloadsUiState,
        actions: DownloadsScreenActions
    ): DownloadsComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                DownloadsComposeScreen(state = state, actions = actions)
            }
        }
        return DownloadsComposeController(uiState)
    }

    /**
     * Returns true only when at least one download item is actively downloading, queued/pending,
     * or compressing so polling can stop completely when idle.
     */
    @JvmStatic
    fun hasActiveWork(rawItems: @JvmSuppressWildcards List<JSONObject?>?): Boolean {
        if (rawItems.isNullOrEmpty()) return false
        for (item in rawItems) {
            if (item == null) continue
            val status = item.optInt("status", DownloadStore.STATUS_PENDING)
            if (status == DownloadStore.STATUS_RUNNING || status == DownloadStore.STATUS_PENDING) {
                return true
            }
            val stage = item.optString("stage", "")
            if ("compressing".equals(stage, ignoreCase = true)
                && status != DownloadStore.STATUS_SUCCESSFUL
                && status != DownloadStore.STATUS_FAILED
                && status != DownloadStore.STATUS_PAUSED
            ) {
                return true
            }
        }
        return false
    }

    /**
     * Computes total downloaded bytes across completed items.
     */
    @JvmStatic
    fun computeCompletedBytes(rawItems: @JvmSuppressWildcards List<JSONObject?>?): Long {
        if (rawItems.isNullOrEmpty()) return 0L
        var sum = 0L
        for (item in rawItems) {
            if (item == null) continue
            val status = item.optInt("status", DownloadStore.STATUS_PENDING)
            if (status != DownloadStore.STATUS_SUCCESSFUL) continue
            val total = item.optLong("totalBytes", 0L)
            val downloaded = item.optLong("downloadedBytes", 0L)
            val size = when {
                total > 0L -> total
                downloaded > 0L -> downloaded
                else -> {
                    val filePath = item.optString("filePath", "").trim()
                    if (filePath.isNotEmpty()) {
                        val f = File(filePath)
                        if (f.exists() && f.isFile) f.length() else 0L
                    } else {
                        0L
                    }
                }
            }
            if (size > 0L) {
                sum += size
            }
        }
        return sum
    }

    @JvmStatic
    fun normalizeFilter(filter: String?): String {
        return when (filter?.trim()?.lowercase(Locale.ROOT)) {
            FILTER_ACTIVE -> FILTER_ACTIVE
            FILTER_COMPLETED -> FILTER_COMPLETED
            FILTER_PAUSED -> FILTER_PAUSED
            FILTER_FAILED -> FILTER_FAILED
            else -> FILTER_ALL
        }
    }

    @JvmStatic
    @JvmOverloads
    fun filterItems(
        items: @JvmSuppressWildcards List<DownloadItemUi>?,
        selectedFilter: String? = FILTER_ALL,
        searchQuery: String? = ""
    ): List<DownloadItemUi> {
        if (items.isNullOrEmpty()) return emptyList()
        val normFilter = normalizeFilter(selectedFilter)
        val normQuery = LocalMediaActivity.normalizeSearch(searchQuery)

        return items.filter { item ->
            val matchesFilter = when (normFilter) {
                FILTER_ACTIVE -> item.tone == DownloadTone.ACTIVE
                FILTER_COMPLETED -> item.tone == DownloadTone.SUCCESS
                FILTER_PAUSED -> item.tone == DownloadTone.PAUSED
                FILTER_FAILED -> item.tone == DownloadTone.FAILED
                else -> true
            }
            if (!matchesFilter) return@filter false
            if (normQuery.isEmpty()) return@filter true

            val matchTitle = LocalMediaActivity.normalizeSearch(item.title).contains(normQuery)
            val matchError = item.errorText.isNotEmpty() &&
                LocalMediaActivity.normalizeSearch(item.errorText).contains(normQuery)
            val series = item.json.optString("series", "")
            val matchSeries = series.isNotEmpty() &&
                LocalMediaActivity.normalizeSearch(series).contains(normQuery)
            matchTitle || matchError || matchSeries
        }
    }

    @JvmStatic
    @JvmOverloads
    fun buildState(
        context: Context,
        themeId: String,
        rawItems: @JvmSuppressWildcards List<JSONObject?>,
        selectedFilter: String = FILTER_ALL,
        searchQuery: String = ""
    ): DownloadsUiState {
        var hasPaused = false
        var activeCount = 0
        var completedCount = 0
        var pausedCount = 0
        var failedCount = 0

        val mapped = rawItems.mapNotNull { item ->
            if (item == null) return@mapNotNull null
            val status = item.optInt("status", DownloadStore.STATUS_PENDING)
            if (status == DownloadStore.STATUS_PAUSED) hasPaused = true

            val title = item.optString("title", T.tr("فيديو محمل", "Downloaded video"))
            val downloaded = item.optLong("downloadedBytes", 0L)
            val total = item.optLong("totalBytes", 0L)
            val storedPct = item.optInt("pct", -1)
            val iconUrl = item.optString("iconUrl", "")
            var dlId = item.optLong("downloadId", 0L)
            if (dlId <= 0L) dlId = item.optLong("id", 0L)
            val err = item.optString("error", "").trim()

            when (status) {
                DownloadStore.STATUS_SUCCESSFUL -> {
                    completedCount++
                    val sizeStr = if (total > 0L) " • ${DownloadHelper.formatFileSize(total)}" else ""
                    DownloadItemUi(
                        json = item,
                        downloadId = dlId,
                        title = title,
                        iconUrl = iconUrl,
                        status = status,
                        statusText = safeGetString(context, R.string.download_status_completed) + sizeStr,
                        tone = DownloadTone.SUCCESS,
                        showProgress = false,
                        indeterminateProgress = false,
                        progressFraction = 1f,
                        canShare = true,
                        errorText = err
                    )
                }
                DownloadStore.STATUS_FAILED -> {
                    failedCount++
                    DownloadItemUi(
                        json = item,
                        downloadId = dlId,
                        title = title,
                        iconUrl = iconUrl,
                        status = status,
                        statusText = safeGetString(context, R.string.download_status_failed),
                        tone = DownloadTone.FAILED,
                        showProgress = false,
                        indeterminateProgress = false,
                        progressFraction = 0f,
                        canShare = false,
                        errorText = err
                    )
                }
                DownloadStore.STATUS_PAUSED -> {
                    pausedCount++
                    val sizeStr = if (downloaded > 0L) " (${DownloadHelper.formatFileSize(downloaded)})" else ""
                    val frac = when {
                        total > 0L -> (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        storedPct >= 0 -> (storedPct / 100f).coerceIn(0f, 1f)
                        else -> 0f
                    }
                    DownloadItemUi(
                        json = item,
                        downloadId = dlId,
                        title = title,
                        iconUrl = iconUrl,
                        status = status,
                        statusText = safeGetString(context, R.string.download_status_paused) + sizeStr,
                        tone = DownloadTone.PAUSED,
                        showProgress = true,
                        indeterminateProgress = false,
                        progressFraction = frac,
                        canShare = false,
                        errorText = err
                    )
                }
                else -> {
                    activeCount++
                    val stage = item.optString("stage", "")
                    if ("compressing" == stage) {
                        val pct = maxOf(0, storedPct)
                        val q = item.optString("targetQuality", SettingsStore.DL_QUALITY_480)
                        DownloadItemUi(
                            json = item,
                            downloadId = dlId,
                            title = title,
                            iconUrl = iconUrl,
                            status = status,
                            statusText = safeGetString(context, R.string.download_status_compressing, q, pct),
                            tone = DownloadTone.ACTIVE,
                            showProgress = true,
                            indeterminateProgress = pct <= 0,
                            progressFraction = (pct / 100f).coerceIn(0f, 1f),
                            canShare = false,
                            errorText = err
                        )
                    } else {
                        val pct = if (total > 0L) (downloaded * 100 / total).toInt() else maxOf(0, storedPct)
                        var text = safeGetString(context, R.string.download_status_downloading, pct)
                        if (total > 0L) {
                            text += " (${DownloadHelper.formatFileSize(downloaded)} / ${DownloadHelper.formatFileSize(total)})"
                        } else if (downloaded > 0L) {
                            text += " (${DownloadHelper.formatFileSize(downloaded)})"
                        }
                        val (indet, frac) = when {
                            total > 0L -> false to (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                            storedPct >= 0 -> false to (storedPct / 100f).coerceIn(0f, 1f)
                            else -> true to 0f
                        }
                        DownloadItemUi(
                            json = item,
                            downloadId = dlId,
                            title = title,
                            iconUrl = iconUrl,
                            status = status,
                            statusText = text,
                            tone = DownloadTone.ACTIVE,
                            showProgress = true,
                            indeterminateProgress = indet,
                            progressFraction = frac,
                            canShare = false,
                            errorText = err
                        )
                    }
                }
            }
        }

        val totalCompletedBytes = computeCompletedBytes(rawItems)
        val formattedCompletedSize = DownloadHelper.formatFileSize(totalCompletedBytes)
        val normFilter = normalizeFilter(selectedFilter)
        val filtered = filterItems(mapped, normFilter, searchQuery)

        return DownloadsUiState(
            themeId = MyPlyrComposeThemeDefaults.normalizeThemeId(themeId),
            subtitle = safeGetString(context, R.string.downloads_count, mapped.size),
            hasPausedItems = hasPaused,
            items = mapped,
            activeCount = activeCount,
            completedCount = completedCount,
            pausedCount = pausedCount,
            failedCount = failedCount,
            totalCompletedBytes = totalCompletedBytes,
            formattedCompletedSize = formattedCompletedSize,
            selectedFilter = normFilter,
            searchQuery = searchQuery,
            filteredItems = filtered
        )
    }

    private fun safeGetString(context: Context, resId: Int, vararg args: Any): String {
        return try {
            if (args.isEmpty()) {
                context.getString(resId) ?: ""
            } else {
                context.getString(resId, *args) ?: ""
            }
        } catch (_: Throwable) {
            ""
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadsComposeScreen(
    state: DownloadsUiState,
    actions: DownloadsScreenActions
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val config = LocalConfiguration.current
    val hostView = LocalView.current
    val spanCount = homeUxGridSpan(config.screenWidthDp)

    var showSearch by remember { mutableStateOf(state.searchQuery.isNotEmpty()) }
    var selectedMenuItem by remember { mutableStateOf<DownloadItemUi?>(null) }
    var compressTarget by remember { mutableStateOf<DownloadItemUi?>(null) }
    var deleteConfirmTarget by remember { mutableStateOf<DownloadItemUi?>(null) }
    var showClearFailedConfirm by remember { mutableStateOf(false) }

    val filterChipItems = listOf(
        DownloadsComposeHost.FILTER_ALL to stringResource(R.string.downloads_filter_all),
        DownloadsComposeHost.FILTER_ACTIVE to formatFilterLabel(
            stringResource(R.string.downloads_filter_active),
            state.activeCount
        ),
        DownloadsComposeHost.FILTER_COMPLETED to formatFilterLabel(
            stringResource(R.string.downloads_filter_completed),
            state.completedCount
        ),
        DownloadsComposeHost.FILTER_PAUSED to formatFilterLabel(
            stringResource(R.string.downloads_filter_paused),
            state.pausedCount
        ),
        DownloadsComposeHost.FILTER_FAILED to formatFilterLabel(
            stringResource(R.string.downloads_filter_failed),
            state.failedCount
        )
    )

    MyPlyrCinemaScreenBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .homeUxCutoutHorizontal()
        ) {
            MyPlyrTopBar(
                title = stringResource(R.string.downloads_title),
                subtitle = bidiLtr(state.subtitle),
                onBack = actions::onBack,
                actions = {
                    if (state.items.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (state.activeCount > 0) {
                                MyPlyrBadgePill(
                                    text = bidiLtr(stringResource(R.string.downloads_stat_active, state.activeCount)),
                                    containerColor = colorScheme.primary.copy(alpha = 0.16f),
                                    contentColor = colorScheme.primary
                                )
                            }
                            MyPlyrCircleIconButton(
                                iconRes = R.drawable.ic_search,
                                contentDescription = stringResource(R.string.search),
                                onClick = {
                                    if (showSearch || state.searchQuery.isNotEmpty()) {
                                        showSearch = false
                                        actions.onQueryChange("")
                                    } else {
                                        showSearch = true
                                    }
                                },
                                containerColor = if (showSearch || state.searchQuery.isNotEmpty()) {
                                    colorScheme.primary.copy(alpha = 0.16f)
                                } else {
                                    colorScheme.surfaceContainerHigh
                                },
                                iconTint = if (showSearch || state.searchQuery.isNotEmpty()) {
                                    colorScheme.primary
                                } else {
                                    colorScheme.onSurface
                                }
                            )
                        }
                    }
                }
            )

            if (state.items.isNotEmpty()) {
                AnimatedVisibility(
                    visible = showSearch || state.searchQuery.isNotEmpty(),
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    MyPlyrSearchBar(
                        query = state.searchQuery,
                        onQueryChange = actions::onQueryChange,
                        placeholder = stringResource(R.string.downloads_search_hint),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                    )
                }

                // Compact storage summary & batch actions bar
                Surface(
                    color = colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_download),
                                contentDescription = null,
                                tint = extras.success,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = bidiLtr(
                                    stringResource(
                                        R.string.downloads_storage_summary,
                                        state.completedCount,
                                        state.formattedCompletedSize.ifEmpty { "0 MB" }
                                    )
                                ),
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                color = colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (state.activeCount > 0 || state.pausedCount > 0 || state.failedCount > 0) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (state.activeCount > 0) {
                                    BatchActionChip(
                                        label = stringResource(R.string.downloads_action_pause_all),
                                        iconRes = R.drawable.ic_pause,
                                        containerColor = colorScheme.primary.copy(alpha = 0.14f),
                                        contentColor = colorScheme.primary,
                                        borderColor = colorScheme.primary.copy(alpha = 0.35f),
                                        onClick = {
                                            UiPolish.performLightHaptic(hostView)
                                            actions.onPauseAll()
                                        }
                                    )
                                }
                                if (state.pausedCount > 0 || state.failedCount > 0) {
                                    BatchActionChip(
                                        label = stringResource(R.string.downloads_action_resume_all),
                                        iconRes = R.drawable.ic_play,
                                        containerColor = extras.warningContainer,
                                        contentColor = extras.warning,
                                        borderColor = extras.warning.copy(alpha = 0.38f),
                                        onClick = {
                                            UiPolish.performLightHaptic(hostView)
                                            actions.onResumeAll()
                                        }
                                    )
                                }
                                if (state.failedCount > 0) {
                                    BatchActionChip(
                                        label = stringResource(R.string.downloads_action_clear_failed),
                                        iconRes = R.drawable.ic_delete,
                                        containerColor = extras.dangerContainer,
                                        contentColor = extras.danger,
                                        borderColor = extras.danger.copy(alpha = 0.40f),
                                        onClick = {
                                            UiPolish.performLightHaptic(hostView)
                                            showClearFailedConfirm = true
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = state.hasPausedItems, enter = fadeIn(), exit = fadeOut()) {
                Surface(
                    color = colorScheme.primary.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.32f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_refresh),
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.download_resuming_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.primary
                        )
                    }
                }
            }

            if (state.items.isNotEmpty()) {
                MyPlyrFilterChipRow(
                    items = filterChipItems,
                    selected = state.selectedFilter,
                    onSelect = actions::onFilterChange,
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier.padding(vertical = 6.dp)
                )
            }

            if (state.items.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    MyPlyrEmptyStateCard(
                        iconRes = R.drawable.ic_download,
                        title = stringResource(R.string.downloads_empty_title),
                        subtitle = stringResource(R.string.downloads_empty)
                    )
                }
            } else if (state.filteredItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    MyPlyrEmptyStateCard(
                        iconRes = R.drawable.ic_download,
                        title = stringResource(R.string.downloads_empty_filtered_title),
                        subtitle = "",
                        primaryLabel = stringResource(R.string.downloads_filter_all),
                        onPrimaryClick = {
                            showSearch = false
                            actions.onQueryChange("")
                            actions.onFilterChange(DownloadsComposeHost.FILTER_ALL)
                        }
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(spanCount),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(
                        items = state.filteredItems,
                        key = { idx, it -> "dl_${it.downloadId}_$idx" }
                    ) { _, itemUi ->
                        DownloadItemCard(
                            item = itemUi,
                            onClick = {
                                if (itemUi.status == DownloadStore.STATUS_SUCCESSFUL) {
                                    actions.onPlay(itemUi.json)
                                } else {
                                    selectedMenuItem = itemUi
                                }
                            },
                            onLongClick = { selectedMenuItem = itemUi },
                            onPause = { actions.onPause(itemUi.downloadId) },
                            onResume = { actions.onResume(itemUi.downloadId) },
                            onShare = { actions.onShare(itemUi.json) },
                            onMore = { selectedMenuItem = itemUi },
                            onDelete = { deleteConfirmTarget = itemUi },
                            modifier = Modifier.animateItem()
                        )
                    }

                    item(span = { GridItemSpan(spanCount) }, key = "nav_spacer") {
                        Spacer(modifier = Modifier.navigationBarsPadding())
                    }
                }
            }
        }
    }

    // Item Options Sheet
    val menuTarget = selectedMenuItem
    if (menuTarget != null) {
        HomeUxModalSheet(
            title = menuTarget.title,
            subtitle = bidiLtr(menuTarget.statusText),
            onDismiss = { selectedMenuItem = null }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if ((menuTarget.status == DownloadStore.STATUS_PAUSED || menuTarget.status == DownloadStore.STATUS_FAILED) &&
                    menuTarget.errorText.isNotEmpty()
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = extras.warningContainer,
                        border = BorderStroke(1.dp, extras.warning.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = menuTarget.errorText,
                            style = MaterialTheme.typography.bodySmall,
                            color = extras.warning,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }

                when (menuTarget.status) {
                    DownloadStore.STATUS_SUCCESSFUL -> {
                        HomeUxSheetActionRow(
                            label = stringResource(R.string.iptv_play_btn),
                            iconRes = R.drawable.ic_play,
                            onClick = {
                                selectedMenuItem = null
                                actions.onPlay(menuTarget.json)
                            }
                        )
                        HomeUxSheetActionRow(
                            label = stringResource(R.string.iptv_share),
                            iconRes = R.drawable.ic_share,
                            onClick = {
                                selectedMenuItem = null
                                actions.onShare(menuTarget.json)
                            }
                        )
                        HomeUxSheetActionRow(
                            label = stringResource(R.string.download_compress_action),
                            iconRes = R.drawable.ic_stats,
                            onClick = {
                                selectedMenuItem = null
                                compressTarget = menuTarget
                            }
                        )
                        HomeUxSheetActionRow(
                            label = stringResource(R.string.delete),
                            iconRes = R.drawable.ic_delete,
                            isDestructive = true,
                            onClick = {
                                selectedMenuItem = null
                                deleteConfirmTarget = menuTarget
                            }
                        )
                    }
                    DownloadStore.STATUS_RUNNING, DownloadStore.STATUS_PENDING -> {
                        HomeUxSheetActionRow(
                            label = stringResource(R.string.download_pause),
                            iconRes = R.drawable.ic_pause,
                            onClick = {
                                selectedMenuItem = null
                                actions.onPause(menuTarget.downloadId)
                            }
                        )
                        HomeUxSheetActionRow(
                            label = stringResource(R.string.download_cancel),
                            iconRes = R.drawable.ic_delete,
                            isDestructive = true,
                            onClick = {
                                selectedMenuItem = null
                                deleteConfirmTarget = menuTarget
                            }
                        )
                    }
                    else -> {
                        HomeUxSheetActionRow(
                            label = stringResource(R.string.download_resume),
                            iconRes = R.drawable.ic_play,
                            onClick = {
                                selectedMenuItem = null
                                actions.onResume(menuTarget.downloadId)
                            }
                        )
                        HomeUxSheetActionRow(
                            label = stringResource(R.string.delete),
                            iconRes = R.drawable.ic_delete,
                            isDestructive = true,
                            onClick = {
                                selectedMenuItem = null
                                deleteConfirmTarget = menuTarget
                            }
                        )
                    }
                }
            }
        }
    }

    // Compress Quality Picker Sheet
    val cmp = compressTarget
    if (cmp != null && cmp.downloadId > 0L) {
        val options = listOf(
            SettingsStore.DL_QUALITY_LABELS[1] to SettingsStore.DL_QUALITY_720,
            SettingsStore.DL_QUALITY_LABELS[2] to SettingsStore.DL_QUALITY_480,
            SettingsStore.DL_QUALITY_LABELS[3] to SettingsStore.DL_QUALITY_360
        )
        HomeUxModalSheet(
            title = stringResource(R.string.download_compress_picker_title, cmp.title),
            onDismiss = { compressTarget = null }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { (label, quality) ->
                    HomeUxSheetActionRow(
                        label = bidiLtr(label),
                        iconRes = R.drawable.ic_video,
                        trailingBadge = bidiLtr("${quality}p"),
                        onClick = {
                            compressTarget = null
                            actions.onCompress(cmp.downloadId, quality)
                        }
                    )
                }
            }
        }
    }

    // Delete Confirm Dialog
    val del = deleteConfirmTarget
    if (del != null) {
        MyPlyrConfirmDialog(
            title = del.title,
            message = stringResource(R.string.download_delete_confirm),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            isDestructive = true,
            onConfirm = {
                deleteConfirmTarget = null
                actions.onDelete(del.json)
            },
            onDismiss = { deleteConfirmTarget = null }
        )
    }

    // Clear Failed Confirm Dialog
    if (showClearFailedConfirm && state.failedCount > 0) {
        MyPlyrConfirmDialog(
            title = stringResource(R.string.downloads_action_clear_failed),
            message = stringResource(R.string.downloads_clear_failed_confirm, state.failedCount),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            isDestructive = true,
            onConfirm = {
                showClearFailedConfirm = false
                actions.onClearFailed()
            },
            onDismiss = { showClearFailedConfirm = false }
        )
    }
}

private fun formatFilterLabel(base: String, count: Int): String {
    return if (count > 0) bidiLtr("$base ($count)") else base
}

@Composable
private fun BatchActionChip(
    label: String,
    iconRes: Int,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadItemCard(
    item: DownloadItemUi,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onShare: () -> Unit,
    onMore: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    val statusColor = when (item.tone) {
        DownloadTone.SUCCESS -> extras.success
        DownloadTone.FAILED -> extras.danger
        DownloadTone.PAUSED -> extras.warning
        DownloadTone.ACTIVE -> colorScheme.primary
    }

    MyPlyrPressableCard(
        onClick = onClick,
        onLongClick = onLongClick,
        containerColor = colorScheme.surfaceContainerLow,
        borderColor = statusColor.copy(alpha = if (item.tone == DownloadTone.FAILED) 0.55f else 0.30f),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = statusColor.copy(alpha = 0.14f),
                    modifier = Modifier.size(width = 72.dp, height = 52.dp)
                ) {
                    if (item.iconUrl.isNotEmpty()) {
                        MyPlyrNetworkImage(
                            url = item.iconUrl,
                            contentDescription = item.title,
                            placeholderRes = R.drawable.ic_download,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            Icon(
                                painter = painterResource(
                                    when (item.tone) {
                                        DownloadTone.SUCCESS -> R.drawable.ic_check
                                        DownloadTone.PAUSED -> R.drawable.ic_pause
                                        DownloadTone.FAILED -> R.drawable.ic_close
                                        DownloadTone.ACTIVE -> R.drawable.ic_download
                                    }
                                ),
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = bidiLtr(item.statusText),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = statusColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if ((item.tone == DownloadTone.PAUSED || item.tone == DownloadTone.FAILED) &&
                        item.errorText.isNotEmpty()
                    ) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MyPlyrBadgePill(
                                text = item.errorText,
                                containerColor = if (item.tone == DownloadTone.FAILED) extras.dangerContainer else extras.warningContainer,
                                contentColor = statusColor
                            )
                        }
                    }
                }

                when (item.tone) {
                    DownloadTone.ACTIVE -> {
                        if (item.downloadId > 0L) {
                            MyPlyrCircleIconButton(
                                iconRes = R.drawable.ic_pause,
                                contentDescription = stringResource(R.string.download_pause),
                                onClick = onPause,
                                containerColor = colorScheme.primary.copy(alpha = 0.14f),
                                iconTint = colorScheme.primary,
                                borderColor = colorScheme.primary.copy(alpha = 0.35f),
                                size = 40.dp,
                                iconSize = 18.dp
                            )
                        }
                    }
                    DownloadTone.PAUSED, DownloadTone.FAILED -> {
                        if (item.downloadId > 0L) {
                            MyPlyrCircleIconButton(
                                iconRes = if (item.tone == DownloadTone.FAILED) R.drawable.ic_refresh else R.drawable.ic_play,
                                contentDescription = stringResource(
                                    if (item.tone == DownloadTone.FAILED) R.string.downloads_retry else R.string.download_resume
                                ),
                                onClick = onResume,
                                containerColor = statusColor.copy(alpha = 0.14f),
                                iconTint = statusColor,
                                borderColor = statusColor.copy(alpha = 0.35f),
                                size = 40.dp,
                                iconSize = 18.dp
                            )
                        }
                    }
                    DownloadTone.SUCCESS -> {
                        if (item.canShare) {
                            MyPlyrCircleIconButton(
                                iconRes = R.drawable.ic_share,
                                contentDescription = stringResource(R.string.iptv_share),
                                onClick = onShare,
                                containerColor = colorScheme.surfaceContainerHigh,
                                iconTint = colorScheme.primary,
                                size = 40.dp,
                                iconSize = 18.dp
                            )
                        }
                        HomeUxOverflowIconButton(
                            contentDescription = stringResource(R.string.home_more_options),
                            onClick = onMore,
                            size = 40.dp
                        )
                    }
                }

                MyPlyrCircleIconButton(
                    iconRes = R.drawable.ic_delete,
                    contentDescription = stringResource(R.string.delete),
                    onClick = onDelete,
                    containerColor = colorScheme.surfaceContainerHigh,
                    iconTint = extras.danger,
                    size = 40.dp,
                    iconSize = 18.dp
                )
            }

            if (item.showProgress) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 10.dp)
                ) {
                    if (item.indeterminateProgress) {
                        LinearProgressIndicator(
                            color = statusColor,
                            trackColor = colorScheme.surfaceContainerHighest,
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.5.dp)
                                .clip(CircleShape)
                        )
                    } else {
                        MyPlyrProgressBar(
                            progress = item.progressFraction,
                            height = 3.5.dp,
                            color = statusColor
                        )
                    }
                }
            }
        }
    }
}
