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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.myplyr.mobile.DownloadHelper
import com.myplyr.mobile.HistoryStore
import com.myplyr.mobile.LocalMediaActivity
import com.myplyr.mobile.LocalMediaItem
import com.myplyr.mobile.PlayerActivity
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.UiPolish
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.text.Collator
import java.util.Locale
import java.util.TreeMap
import kotlin.math.roundToInt

data class LocalMediaItemUi(
    val item: LocalMediaItem,
    val title: String,
    val folderBadge: String,
    val durationText: String,
    val infoLine: String,
    val prominentSizeText: String?,
    val watchPercent: Int = 0,
    val isWatched: Boolean = false,
    val hasSidecarSubtitle: Boolean = false
)

data class FolderChipUi(
    val key: String?,
    val label: String
)

data class LocalMediaUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val hasPermission: Boolean = true,
    val isLoading: Boolean = true,
    val subtitle: String = "",
    val query: String = "",
    val currentTab: String = "videos", // "videos", "audio", "all"
    val currentSort: Int = LocalMediaActivity.SORT_NEWEST,
    val selectedFolder: String? = null,
    val folderChips: List<FolderChipUi> = emptyList(),
    val itemsCountLabel: String = "",
    val items: List<LocalMediaItemUi> = emptyList()
)

interface LocalMediaActions {
    fun onBack()
    fun onRequestPermissions()
    fun onQueryChange(query: String)
    fun onTabChange(tab: String)
    fun onSortChange(sort: Int)
    fun onFolderSelect(folderKey: String?)
    fun onMediaClick(item: LocalMediaItem)
    fun onMediaShare(item: LocalMediaItem)
    fun onRescan() {}
}

class LocalMediaComposeController internal constructor(
    private val uiState: MutableState<LocalMediaUiState>
) {
    fun updateState(newState: LocalMediaUiState) {
        uiState.value = newState
    }
}

data class LocalHistoryMatch(
    val posMs: Long,
    val durMs: Long,
    val watchPercent: Int,
    val isWatched: Boolean
)

object LocalMediaComposeHost {

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: LocalMediaUiState,
        actions: LocalMediaActions
    ): LocalMediaComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                LocalMediaComposeScreen(state = state, actions = actions)
            }
        }
        return LocalMediaComposeController(uiState)
    }

    @JvmStatic
    fun normalizePath(rawPath: String?): String {
        if (rawPath.isNullOrBlank()) return ""
        var p = rawPath.trim().replace('\\', '/')
        if (p.length >= 3 && p[0] == '/' && p[1].isLetter() && p[2] == ':') {
            p = p.substring(1)
        }
        return p.lowercase(Locale.ROOT)
    }

    @JvmStatic
    fun buildHistoryIndex(historyItems: @JvmSuppressWildcards List<JSONObject?>?): Map<String, JSONObject> {
        if (historyItems.isNullOrEmpty()) return emptyMap()
        val index = HashMap<String, JSONObject>(historyItems.size * 2)
        for (entry in historyItems) {
            if (entry == null) continue
            val type = entry.optString("type", "").trim()
            if ("live".equals(type, ignoreCase = true)) continue
            val url = entry.optString("url", "").trim()
            if (url.isEmpty()) continue
            val entryTs = entry.optLong("ts", 0L)

            putNewest(index, url, entry, entryTs)
            val decodedPath = extractFilePathFromHistoryUrl(url)
            if (decodedPath.isNotEmpty()) {
                putNewest(index, "path:${normalizePath(decodedPath)}", entry, entryTs)
            }
        }
        return index
    }

    private fun putNewest(
        index: MutableMap<String, JSONObject>,
        key: String,
        candidate: JSONObject,
        candidateTs: Long
    ) {
        val existing = index[key]
        if (existing == null || candidateTs > existing.optLong("ts", 0L)) {
            index[key] = candidate
        }
    }

    private fun extractFilePathFromHistoryUrl(url: String): String {
        if (url.startsWith("/")) return url
        if (url.startsWith("file://", ignoreCase = true)) {
            try {
                val parsedPath = URI.create(url).path
                if (!parsedPath.isNullOrBlank()) {
                    return parsedPath
                }
            } catch (_: Throwable) {
            }
            var stripped = url.substring("file://".length)
            if (stripped.startsWith("localhost/", ignoreCase = true)) {
                stripped = stripped.substring("localhost".length)
            }
            return try {
                if (stripped.contains('%')) {
                    URLDecoder.decode(stripped.replace("+", "%2B"), "UTF-8")
                } else {
                    stripped
                }
            } catch (_: Throwable) {
                stripped
            }
        }
        if (url.length >= 3 && url[1] == ':' && (url[2] == '\\' || url[2] == '/')) {
            return url
        }
        return ""
    }

    @JvmStatic
    fun matchHistory(
        item: LocalMediaItem?,
        historyIndex: Map<String, JSONObject>?
    ): LocalHistoryMatch? {
        if (item == null || historyIndex.isNullOrEmpty()) return null

        var matched: JSONObject? = null
        val contentUriStr = item.contentUri?.toString()?.trim().orEmpty()
        if (contentUriStr.isNotEmpty()) {
            matched = historyIndex[contentUriStr]
        }
        val rawPath = item.path?.trim().orEmpty()
        if (matched == null && rawPath.isNotEmpty()) {
            matched = historyIndex["path:${normalizePath(rawPath)}"]
                ?: historyIndex[rawPath]
                ?: historyIndex["file://$rawPath"]
        }
        if (matched == null) return null

        val pos = matched.optLong("pos", 0L)
        if (pos <= 0L) return null
        val histDur = matched.optLong("dur", 0L)
        val dur = if (histDur > 0L) histDur else item.durationMs
        if (dur <= 0L) {
            return LocalHistoryMatch(posMs = pos, durMs = 0L, watchPercent = 0, isWatched = false)
        }
        val rounded = ((pos * 100.0) / dur).roundToInt()
        val pct = if (pos >= 3000L && rounded == 0) 1 else rounded.coerceIn(0, 100)
        val watched = pct >= 90
        return LocalHistoryMatch(posMs = pos, durMs = dur, watchPercent = pct, isWatched = watched)
    }

    @JvmStatic
    fun resolveResumePositionMs(
        item: LocalMediaItem?,
        historyItems: @JvmSuppressWildcards List<JSONObject?>?
    ): Long {
        if (item == null || historyItems.isNullOrEmpty()) return 0L
        val match = matchHistory(item, buildHistoryIndex(historyItems)) ?: return 0L
        if (match.posMs <= 0L) return 0L
        if (match.durMs > 0L && match.posMs >= (match.durMs * 0.95).toLong()) {
            return 0L
        }
        return match.posMs
    }

    @JvmStatic
    @JvmOverloads
    @androidx.annotation.OptIn(UnstableApi::class)
    fun buildState(
        context: Context,
        themeId: String,
        hasPermission: Boolean,
        isLoading: Boolean,
        tabItems: @JvmSuppressWildcards List<LocalMediaItem>,
        query: String,
        currentTab: String,
        currentSort: Int,
        selectedFolder: String?,
        historyItems: @JvmSuppressWildcards List<JSONObject?>? = null,
        subtitlePresenceByPath: Map<String, Boolean>? = null
    ): LocalMediaUiState {
        if (!hasPermission || isLoading) {
            return LocalMediaUiState(
                themeId = MyPlyrComposeThemeDefaults.normalizeThemeId(themeId),
                hasPermission = hasPermission,
                isLoading = isLoading,
                currentTab = currentTab,
                currentSort = currentSort
            )
        }

        val folderCounts = TreeMap<String, Int>(String.CASE_INSENSITIVE_ORDER)
        for (item in tabItems) {
            val f = item.folderName?.trim()?.takeIf { it.isNotEmpty() }
                ?: safeGetString(
                    context,
                    if (item.isVideo) R.string.local_media_folder_video_default else R.string.local_media_folder_audio_default
                )
            folderCounts[f] = (folderCounts[f] ?: 0) + 1
        }
        val chips = ArrayList<FolderChipUi>(folderCounts.size + 1)
        chips.add(
            FolderChipUi(
                null,
                "${safeGetString(context, R.string.local_media_folder_all)} (${toArabicDigits(tabItems.size)})"
            )
        )
        for ((folder, cnt) in folderCounts) {
            chips.add(FolderChipUi(folder, "$folder (${toArabicDigits(cnt)})"))
        }

        val normQ = LocalMediaActivity.normalizeSearch(query)
        val filtered = ArrayList<LocalMediaItem>()
        for (item in tabItems) {
            if (!selectedFolder.isNullOrEmpty()) {
                val f = item.folderName
                if (f == null || !f.equals(selectedFolder, ignoreCase = true)) continue
            }
            if (normQ.isNotEmpty()) {
                val matchTitle = item.title != null && LocalMediaActivity.normalizeSearch(item.title).contains(normQ)
                val matchFolder = item.folderName != null && LocalMediaActivity.normalizeSearch(item.folderName).contains(normQ)
                val matchArtist = item.artist != null && LocalMediaActivity.normalizeSearch(item.artist).contains(normQ)
                if (!matchTitle && !matchFolder && !matchArtist) continue
            }
            filtered.add(item)
        }

        sortItems(filtered, currentSort)

        val resolvedHistory = historyItems ?: safeLoadHistory(context)
        val historyIndex = buildHistoryIndex(resolvedHistory)

        val mapped = filtered.map { item ->
            val folderBadge = item.folderName?.trim()?.takeIf { it.isNotEmpty() }
                ?: safeGetString(
                    context,
                    if (item.isVideo) R.string.local_media_folder_video_default else R.string.local_media_folder_audio_default
                )
            val durStr = if (item.durationMs > 0L) PlayerActivity.formatTime(item.durationMs) else ""
            val info = StringBuilder()
            if (durStr.isNotEmpty()) info.append(durStr)
            if (!item.isVideo && !item.artist.isNullOrEmpty() && !"<unknown>".equals(item.artist, ignoreCase = true)) {
                if (info.isNotEmpty()) info.append(" • ")
                info.append(item.artist)
            }
            val sizeStr = if (item.sizeBytes > 0L) DownloadHelper.formatFileSize(item.sizeBytes) else ""
            val isSizeSort = currentSort == LocalMediaActivity.SORT_SIZE_DESC || currentSort == LocalMediaActivity.SORT_SIZE_ASC
            val prominentSize = if (isSizeSort && sizeStr.isNotEmpty()) sizeStr else null
            if (!isSizeSort && sizeStr.isNotEmpty()) {
                if (info.isNotEmpty()) info.append(" • ")
                info.append(sizeStr)
            }

            val historyMatch = matchHistory(item, historyIndex)
            val watchPct = historyMatch?.watchPercent ?: 0
            val isWatched = historyMatch?.isWatched ?: false
            val hasSub = if (item.isVideo && !item.path.isNullOrBlank() && subtitlePresenceByPath != null) {
                subtitlePresenceByPath[normalizePath(item.path)] == true ||
                    subtitlePresenceByPath[item.path] == true
            } else {
                false
            }

            LocalMediaItemUi(
                item = item,
                title = item.title.orEmpty(),
                folderBadge = folderBadge,
                durationText = durStr,
                infoLine = info.toString(),
                prominentSizeText = prominentSize,
                watchPercent = watchPct,
                isWatched = isWatched,
                hasSidecarSubtitle = hasSub
            )
        }

        return LocalMediaUiState(
            themeId = MyPlyrComposeThemeDefaults.normalizeThemeId(themeId),
            hasPermission = true,
            isLoading = false,
            subtitle = safeGetString(context, R.string.local_media_count, mapped.size),
            query = query,
            currentTab = currentTab,
            currentSort = currentSort,
            selectedFolder = selectedFolder,
            folderChips = chips,
            itemsCountLabel = safeGetString(context, R.string.local_media_count_items, toArabicDigits(mapped.size)),
            items = mapped
        )
    }

    private fun safeLoadHistory(context: Context): List<JSONObject> {
        return try {
            HistoryStore.getInstance(context).all ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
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

    private fun sortItems(list: MutableList<LocalMediaItem>, sortMode: Int) {
        if (list.size <= 1) return
        val collator = Collator.getInstance(Locale("ar")).apply { strength = Collator.SECONDARY }
        list.sortWith { a, b ->
            when (sortMode) {
                LocalMediaActivity.SORT_OLDEST -> {
                    val cmp = a.dateModified.compareTo(b.dateModified)
                    if (cmp != 0) cmp else collator.compare(a.title.orEmpty(), b.title.orEmpty())
                }
                LocalMediaActivity.SORT_SIZE_DESC -> {
                    val cmp = b.sizeBytes.compareTo(a.sizeBytes)
                    if (cmp != 0) cmp else b.dateModified.compareTo(a.dateModified)
                }
                LocalMediaActivity.SORT_SIZE_ASC -> {
                    val cmp = a.sizeBytes.compareTo(b.sizeBytes)
                    if (cmp != 0) cmp else b.dateModified.compareTo(a.dateModified)
                }
                LocalMediaActivity.SORT_DURATION_DESC -> {
                    val cmp = b.durationMs.compareTo(a.durationMs)
                    if (cmp != 0) cmp else b.sizeBytes.compareTo(a.sizeBytes)
                }
                LocalMediaActivity.SORT_NAME_ASC -> collator.compare(a.title.orEmpty(), b.title.orEmpty())
                else -> {
                    val cmp = b.dateModified.compareTo(a.dateModified)
                    if (cmp != 0) cmp else collator.compare(a.title.orEmpty(), b.title.orEmpty())
                }
            }
        }
    }

    private fun toArabicDigits(number: Int): String {
        val arabicDigits = charArrayOf('٠', '١', '٢', '٣', '٤', '٥', '٦', '٧', '٨', '٩')
        return buildString {
            for (c in number.toString()) {
                append(if (c in '0'..'9') arabicDigits[c - '0'] else c)
            }
        }
    }
}

private fun extractFileExtension(item: LocalMediaItem): String? {
    val src = item.path?.takeIf { it.isNotBlank() } ?: item.title ?: return null
    val dot = src.lastIndexOf('.')
    if (dot < 0 || dot >= src.length - 1) return null
    val ext = src.substring(dot + 1).trim().uppercase(Locale.ROOT)
    return if (ext.length in 2..5 && ext.all { it.isLetterOrDigit() }) ext else null
}

@Composable
private fun LocalMediaComposeScreen(
    state: LocalMediaUiState,
    actions: LocalMediaActions
) {
    val colorScheme = MaterialTheme.colorScheme
    val hostView = LocalView.current
    val config = LocalConfiguration.current
    val spanCount = homeUxGridSpan(config.screenWidthDp)

    var showSearch by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }

    val sortOptions = listOf(
        LocalMediaActivity.SORT_NEWEST to stringResource(R.string.local_media_sort_newest),
        LocalMediaActivity.SORT_OLDEST to stringResource(R.string.local_media_sort_oldest),
        LocalMediaActivity.SORT_SIZE_DESC to stringResource(R.string.local_media_sort_size_desc),
        LocalMediaActivity.SORT_SIZE_ASC to stringResource(R.string.local_media_sort_size_asc),
        LocalMediaActivity.SORT_DURATION_DESC to stringResource(R.string.local_media_sort_duration_desc),
        LocalMediaActivity.SORT_NAME_ASC to stringResource(R.string.local_media_sort_name)
    )
    val activeSortLabel = sortOptions.firstOrNull { it.first == state.currentSort }?.second.orEmpty()

    MyPlyrCinemaScreenBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .homeUxCutoutHorizontal()
        ) {
            MyPlyrTopBar(
                title = stringResource(R.string.local_media_title),
                subtitle = state.subtitle.takeIf { it.isNotEmpty() }?.let { bidiLtr(it) },
                onBack = actions::onBack,
                actions = {
                    if (state.hasPermission && !state.isLoading) {
                        MyPlyrCircleIconButton(
                            iconRes = R.drawable.ic_refresh,
                            contentDescription = stringResource(R.string.local_media_rescan),
                            onClick = actions::onRescan
                        )
                        MyPlyrCircleIconButton(
                            iconRes = R.drawable.ic_search,
                            contentDescription = stringResource(R.string.search),
                            onClick = {
                                if (showSearch || state.query.isNotEmpty()) {
                                    showSearch = false
                                    actions.onQueryChange("")
                                } else {
                                    showSearch = true
                                }
                            },
                            containerColor = if (showSearch || state.query.isNotEmpty()) colorScheme.primary.copy(alpha = 0.16f) else colorScheme.surfaceContainerHigh,
                            iconTint = if (showSearch || state.query.isNotEmpty()) colorScheme.primary else colorScheme.onSurface
                        )
                        MyPlyrCircleIconButton(
                            iconRes = R.drawable.ic_sort,
                            contentDescription = stringResource(R.string.local_media_sort_title),
                            onClick = { showSortSheet = true }
                        )
                    }
                }
            )

            when {
                !state.hasPermission -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        MyPlyrEmptyStateCard(
                            iconRes = R.drawable.ic_folder,
                            title = stringResource(R.string.local_media_permission_needed),
                            subtitle = stringResource(R.string.local_media_permission_sub),
                            primaryLabel = stringResource(R.string.local_media_grant_permission),
                            onPrimaryClick = actions::onRequestPermissions
                        )
                    }
                }

                state.isLoading -> {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.local_media_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        MyPlyrShimmerListPlaceholder(rowCount = 6)
                    }
                }

                else -> {
                    AnimatedVisibility(
                        visible = showSearch || state.query.isNotEmpty(),
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        MyPlyrSearchBar(
                            query = state.query,
                            onQueryChange = actions::onQueryChange,
                            placeholder = stringResource(R.string.local_media_search_hint),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                        )
                    }

                    MyPlyrSegmentedTabs(
                        items = listOf(
                            "videos" to stringResource(R.string.local_media_videos),
                            "audio" to stringResource(R.string.local_media_audio),
                            "all" to stringResource(R.string.local_media_all)
                        ),
                        selected = state.currentTab,
                        onSelect = actions::onTabChange,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )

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
                        if (state.folderChips.size > 1) {
                            item(span = { GridItemSpan(spanCount) }, key = "folder_chips_row") {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(state.folderChips, key = { it.key ?: "__all__" }) { chip ->
                                        val active = (chip.key == null && state.selectedFolder == null) ||
                                            (chip.key != null && chip.key.equals(state.selectedFolder, ignoreCase = true))
                                        Surface(
                                            onClick = {
                                                UiPolish.performLightHaptic(hostView)
                                                actions.onFolderSelect(chip.key)
                                            },
                                            shape = CircleShape,
                                            color = if (active) colorScheme.primary else colorScheme.surfaceContainerHigh,
                                            border = if (!active) BorderStroke(1.dp, colorScheme.outlineVariant) else null
                                        ) {
                                            Text(
                                                text = bidiLtr(chip.label),
                                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                color = if (active) contrastForegroundFor(colorScheme.primary) else colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item(span = { GridItemSpan(spanCount) }, key = "meta_bar") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = bidiLtr(state.itemsCountLabel),
                                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                    color = colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                if (!state.selectedFolder.isNullOrEmpty()) {
                                    MyPlyrBadgePill(
                                        text = state.selectedFolder,
                                        iconRes = R.drawable.ic_folder,
                                        containerColor = colorScheme.primary.copy(alpha = 0.14f),
                                        contentColor = colorScheme.primary
                                    )
                                }
                                if (activeSortLabel.isNotEmpty()) {
                                    MyPlyrBadgePill(
                                        text = activeSortLabel,
                                        iconRes = R.drawable.ic_sort,
                                        containerColor = colorScheme.surfaceContainerHigh,
                                        contentColor = colorScheme.onSurfaceVariant,
                                        borderColor = colorScheme.outlineVariant.copy(alpha = 0.6f),
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable {
                                                UiPolish.performLightHaptic(hostView)
                                                showSortSheet = true
                                            }
                                    )
                                }
                            }
                        }

                        if (state.items.isEmpty()) {
                            item(span = { GridItemSpan(spanCount) }, key = "empty_state") {
                                val hasActiveFilters = state.query.isNotBlank() || !state.selectedFolder.isNullOrEmpty()
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (hasActiveFilters) {
                                        MyPlyrEmptyStateCard(
                                            iconRes = R.drawable.ic_search,
                                            title = stringResource(R.string.local_media_empty_filtered_title),
                                            subtitle = "",
                                            primaryLabel = stringResource(R.string.local_media_reset_filters),
                                            onPrimaryClick = {
                                                actions.onQueryChange("")
                                                actions.onFolderSelect(null)
                                            }
                                        )
                                    } else {
                                        MyPlyrEmptyStateCard(
                                            iconRes = if (state.currentTab == "audio") R.drawable.ic_audio else R.drawable.ic_video,
                                            title = stringResource(
                                                when (state.currentTab) {
                                                    "audio" -> R.string.local_media_empty_audio
                                                    "videos" -> R.string.local_media_empty_videos
                                                    else -> R.string.local_media_empty
                                                }
                                            ),
                                            subtitle = ""
                                        )
                                    }
                                }
                            }
                        } else {
                            itemsIndexed(
                                items = state.items,
                                key = { idx, it -> "lm_${it.item.id}_$idx" }
                            ) { _, itemUi ->
                                LocalMediaCard(
                                    item = itemUi,
                                    onPlay = { actions.onMediaClick(itemUi.item) },
                                    onShare = { actions.onMediaShare(itemUi.item) },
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
    }

    if (showSortSheet) {
        val selectedIdx = sortOptions.indexOfFirst { it.first == state.currentSort }.coerceAtLeast(0)
        HomeUxModalSheet(
            title = stringResource(R.string.local_media_sort_title),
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalMediaCard(
    item: LocalMediaItemUi,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val extBadge = remember(item.item.path, item.title) { extractFileExtension(item.item) }

    MyPlyrPressableCard(
        onClick = onPlay,
        containerColor = colorScheme.surfaceContainerLow,
        borderColor = colorScheme.outlineVariant.copy(alpha = 0.48f),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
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
                    border = if (!item.item.isVideo) BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.25f)) else null,
                    modifier = if (item.item.isVideo) {
                        Modifier.size(width = 96.dp, height = 58.dp)
                    } else {
                        Modifier.size(56.dp)
                    }
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        MyPlyrLocalMediaThumb(
                            item = item.item,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (item.item.isVideo && item.durationText.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xC405070B),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp)
                            ) {
                                Text(
                                    text = bidiLtr(item.durationText),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = extras.onScrimText,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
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

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        MyPlyrBadgePill(
                            text = item.folderBadge,
                            containerColor = colorScheme.primary.copy(alpha = 0.14f),
                            contentColor = colorScheme.primary
                        )
                        if (extBadge != null) {
                            MyPlyrBadgePill(
                                text = bidiLtr(extBadge),
                                containerColor = colorScheme.surfaceContainerHighest,
                                contentColor = colorScheme.onSurfaceVariant
                            )
                        }
                        if (item.prominentSizeText != null) {
                            MyPlyrBadgePill(
                                text = bidiLtr(item.prominentSizeText),
                                containerColor = extras.infoContainer,
                                contentColor = extras.info
                            )
                        }
                        if (item.hasSidecarSubtitle) {
                            MyPlyrBadgePill(
                                text = stringResource(R.string.local_media_cc_badge),
                                iconRes = R.drawable.ic_subtitle,
                                containerColor = extras.infoContainer,
                                contentColor = extras.info
                            )
                        }
                        if (item.isWatched) {
                            MyPlyrBadgePill(
                                text = stringResource(R.string.local_media_watched_badge),
                                containerColor = extras.successContainer,
                                contentColor = extras.success
                            )
                        } else if (item.watchPercent > 0) {
                            MyPlyrBadgePill(
                                text = bidiLtr(stringResource(R.string.local_media_resume_pct, item.watchPercent)),
                                containerColor = colorScheme.primaryContainer,
                                contentColor = colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    if (item.infoLine.isNotEmpty()) {
                        Text(
                            text = bidiLtr(item.infoLine),
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                MyPlyrCircleIconButton(
                    iconRes = R.drawable.ic_share,
                    contentDescription = stringResource(R.string.iptv_share),
                    onClick = onShare,
                    containerColor = colorScheme.surfaceContainerHigh,
                    iconTint = colorScheme.onSurfaceVariant,
                    size = 40.dp,
                    iconSize = 18.dp
                )

                MyPlyrCircleIconButton(
                    iconRes = R.drawable.ic_play,
                    contentDescription = stringResource(R.string.iptv_play_btn),
                    onClick = onPlay,
                    containerColor = colorScheme.primary.copy(alpha = 0.14f),
                    iconTint = colorScheme.primary,
                    borderColor = colorScheme.primary.copy(alpha = 0.35f),
                    size = 40.dp,
                    iconSize = 18.dp
                )
            }

            if (item.watchPercent > 0) {
                MyPlyrProgressBar(
                    progress = (item.watchPercent / 100f).coerceIn(0f, 1f),
                    height = 3.dp,
                    color = if (item.isWatched) extras.success else colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .padding(bottom = 8.dp)
                )
            }
        }
    }
}
