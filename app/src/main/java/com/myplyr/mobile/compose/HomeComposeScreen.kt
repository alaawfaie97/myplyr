package com.myplyr.mobile.compose

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myplyr.mobile.ArabicContent
import com.myplyr.mobile.BuildConfig
import com.myplyr.mobile.EpisodeTitleHelper
import com.myplyr.mobile.HistoryStore
import com.myplyr.mobile.LinkAdapter
import com.myplyr.mobile.LinkStore
import com.myplyr.mobile.MediaPlayResolver
import com.myplyr.mobile.R
import com.myplyr.mobile.SeriesLibrary
import com.myplyr.mobile.SeriesUtil
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.StremioStore
import com.myplyr.mobile.UiPolish
import com.myplyr.mobile.UnifiedSearchEngine
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URI
import java.util.Collections
import java.util.LinkedHashMap
import java.util.Locale
import com.myplyr.mobile.i18n.T

data class HomeHeroModel(
    val raw: JSONObject,
    val url: String,
    val title: String,
    val cleanTitle: String,
    val seriesTitle: String,
    val metaLine: String,
    val percent: Int,
    val posMs: Long,
    val durMs: Long,
    val key: String,
    val explicitSeries: String?,
    val explicitSeason: String?,
    val explicitEp: String?,
    val display: EpisodeTitleHelper.EpisodeDisplay
)

data class HomeContinueModel(
    val raw: JSONObject,
    val cardTitle: String,
    val seriesKey: String,
    val sourceText: String,
    val percent: Int,
    val progressFraction: Float
)

data class HomeEpisodeRowModel(
    val raw: JSONObject,
    val id: Long,
    val title: String,
    val smartInfo: String,
    val pct: Int,
    val progressFraction: Float,
    val downloaded: Boolean
)

sealed interface HomeLibraryRow {
    val stableKey: String

    data class SeriesGroupRow(
        val key: String,
        val title: String,
        val rawEpisodes: List<JSONObject>,
        val episodeRows: List<HomeEpisodeRowModel>,
        val targetEpisode: JSONObject?,
        val lastWatchedLine: String,
        val continueLabel: String,
        val progressFraction: Float
    ) : HomeLibraryRow {
        override val stableKey: String get() = "series_$key"
    }

    data class SingleLinkRow(
        val raw: JSONObject,
        val id: Long,
        val name: String,
        val url: String,
        val smartInfo: String,
        val pct: Int,
        val progressFraction: Float,
        val isDone: Boolean,
        val downloaded: Boolean,
        val qualityBadge: String?,
        val watermarkIconRes: Int
    ) : HomeLibraryRow {
        override val stableKey: String get() = "link_${id}_$url"
    }
}

data class HomeUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val isArabicEdition: Boolean = ArabicContent.enabled(),
    val isCompactHeight: Boolean = false,
    val savedCount: Int = 0,
    val stremioAddonsCount: Int = 0,
    val clipboardUrl: String? = null,
    val hero: HomeHeroModel? = null,
    val continueWatching: List<HomeContinueModel> = emptyList(),
    val libraryRows: List<HomeLibraryRow> = emptyList(),
    val isUnifiedSearchActive: Boolean = false,
    val unifiedSearchQuery: String = "",
    val unifiedSearchFilter: UnifiedSearchEngine.SearchSource = UnifiedSearchEngine.SearchSource.ALL,
    val isUnifiedSearching: Boolean = false,
    val unifiedSearchResults: List<UnifiedSearchEngine.SearchResult> = emptyList(),
    val unifiedSearchCounts: Map<UnifiedSearchEngine.SearchSource, Int> = emptyMap(),
    val recentSearches: List<String> = emptyList()
)

interface HomeScreenActions {
    fun onNavSelect(dest: HomeNavDestination)
    fun onOpenStremio()
    fun onOpenSocialDownload()
    fun onOpenWebDav()
    fun onOpenDownloads()
    fun onSyncNow()
    fun onOpenThemePicker()
    fun onOpenSettings()
    fun onClipboardPlay(url: String)
    fun onClipboardDownload(url: String)
    fun onClipboardDismiss(url: String)
    fun onHeroPlay(hero: HomeHeroModel)
    fun onContinueItemClick(item: JSONObject)
    fun onPlayEntry(entry: JSONObject, posMs: Long)
    fun onOpenSummary(entry: JSONObject)
    fun onAddLinkSubmit(name: String, url: String)
    fun onRenameEntry(entry: JSONObject, newName: String)
    fun onDeleteEntry(entry: JSONObject)
    fun onKeepOnly(entries: @JvmSuppressWildcards List<JSONObject>, label: String)
    fun onWipeLibrary()
    fun extractUrlFromText(text: String): String?

    fun onUnifiedSearchToggle(active: Boolean) {}
    fun onUnifiedSearchQueryChange(query: String) {}
    fun onUnifiedSearchSubmit(query: String) {}
    fun onUnifiedSearchFilterChange(filter: UnifiedSearchEngine.SearchSource) {}
    fun onUnifiedSearchResultClick(result: UnifiedSearchEngine.SearchResult) {}
    fun onRecentSearchClick(query: String) {}
    fun onClearRecentSearches() {}
}

// ---------------------------------------------------------------------------
// Shared internal UI/Layout helpers reused cleanly across Home/Library/Utility screens
// ---------------------------------------------------------------------------

internal fun homeUxGridSpan(screenWidthDp: Int): Int = if (screenWidthDp >= 600) 2 else 1

@Composable
internal fun Modifier.homeUxCutoutHorizontal(): Modifier =
    windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeUxModalSheet(
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    headerActions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = 620.dp,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        scrimColor = MaterialTheme.colorScheme.scrim,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        MyPlyrGlassSheetContainer(
            title = title,
            subtitle = subtitle,
            onClose = onDismiss,
            headerActions = headerActions,
            content = content
        )
    }
}

@Composable
internal fun HomeUxSheetActionRow(
    label: String,
    @DrawableRes iconRes: Int,
    onClick: () -> Unit,
    subtitle: String? = null,
    isDestructive: Boolean = false,
    isSelected: Boolean = false,
    trailingBadge: String? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val hostView = LocalView.current
    var focused by remember { mutableStateOf(false) }

    val fg = when {
        isDestructive -> extras.danger
        isSelected -> colorScheme.primary
        else -> colorScheme.onSurface
    }
    val iconBg = when {
        isDestructive -> extras.dangerContainer
        isSelected -> colorScheme.primary.copy(alpha = 0.16f)
        else -> colorScheme.surfaceContainerHigh
    }
    val rowBg = when {
        isSelected -> blendSurfaceColor(colorScheme.surfaceContainer, colorScheme.primary, 0.10f)
        isDestructive -> blendSurfaceColor(colorScheme.surfaceContainer, extras.danger, 0.05f)
        else -> colorScheme.surfaceContainer
    }
    val borderColor = when {
        focused -> extras.focusRing
        isSelected -> colorScheme.primary.copy(alpha = 0.55f)
        isDestructive -> extras.danger.copy(alpha = 0.35f)
        else -> colorScheme.outlineVariant.copy(alpha = 0.45f)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = rowBg,
        border = BorderStroke(if (focused) 2.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button) {
                UiPolish.performLightHaptic(hostView)
                onClick()
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = iconBg,
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = if (isDestructive) extras.danger else colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                    ),
                    color = fg,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!trailingBadge.isNullOrBlank()) {
                MyPlyrBadgePill(
                    text = trailingBadge,
                    containerColor = colorScheme.primary.copy(alpha = 0.14f),
                    contentColor = colorScheme.primary
                )
            }
            if (isSelected) {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
internal fun HomeUxSheetRadioList(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    colorSwatches: List<Color>? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val hostView = LocalView.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        options.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            var focused by remember { mutableStateOf(false) }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (selected) {
                    blendSurfaceColor(colorScheme.surfaceContainer, colorScheme.primary, 0.12f)
                } else {
                    colorScheme.surfaceContainer
                },
                border = BorderStroke(
                    if (focused) 2.dp else 1.dp,
                    when {
                        focused -> MyPlyrThemeExtras.colors.focusRing
                        selected -> colorScheme.primary.copy(alpha = 0.55f)
                        else -> colorScheme.outlineVariant.copy(alpha = 0.35f)
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(role = Role.RadioButton) {
                        UiPolish.performLightHaptic(hostView)
                        onSelect(idx)
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selected,
                        onClick = {
                            UiPolish.performLightHaptic(hostView)
                            onSelect(idx)
                        }
                    )
                    if (colorSwatches != null && idx < colorSwatches.size) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(colorSwatches[idx])
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = bidiLtr(label),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (selected) colorScheme.primary else colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
internal fun HomeUxStatTile(
    value: String,
    label: String,
    @DrawableRes iconRes: Int,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.24f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = accentColor.copy(alpha = 0.14f),
                modifier = Modifier.size(30.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Text(
                text = bidiLtr(value),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = colorScheme.onSurface,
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

@Composable
internal fun HomeUxOverflowIconButton(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 40.dp
) {
    val colorScheme = MaterialTheme.colorScheme
    val hostView = LocalView.current
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier
            .size(size)
            .onFocusChanged { focused = it.isFocused }
            .cinemaFocusRing(focused = focused, shape = CircleShape, scaleOnFocus = 1.06f)
            .clip(CircleShape)
            .clickable(role = Role.Button) {
                UiPolish.performLightHaptic(hostView)
                onClick()
            },
        shape = CircleShape,
        color = colorScheme.surfaceContainerHigh,
        border = if (!focused) BorderStroke(1.dp, colorScheme.outlineVariant) else null
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = contentDescription,
                tint = colorScheme.onSurface,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@JvmOverloads
fun buildHomeUiState(
    context: Context,
    clipboardUrl: String?,
    isCompactHeight: Boolean,
    isUnifiedSearchActive: Boolean = false,
    unifiedSearchQuery: String = "",
    unifiedSearchFilter: UnifiedSearchEngine.SearchSource = UnifiedSearchEngine.SearchSource.ALL,
    isUnifiedSearching: Boolean = false,
    unifiedSearchResults: List<UnifiedSearchEngine.SearchResult> = emptyList(),
    unifiedSearchCounts: Map<UnifiedSearchEngine.SearchSource, Int> = emptyMap(),
    recentSearches: List<String> = emptyList()
): HomeUiState {
    val themeId = SettingsStore(context).appTheme
    val linkItems = try { LinkStore(context).all } catch (_: Throwable) { emptyList() }
    val historyItems = try { HistoryStore.getInstance(context).all } catch (_: Throwable) { emptyList() }
    val addonsCount = try { StremioStore.get(context).enabledAddons.size } catch (_: Throwable) { 0 }

    // 1. Hero
    var heroModel: HomeHeroModel? = null
    var heroUrl: String? = null
    var heroEpisodeKey: String? = null

    if (!isCompactHeight) {
        val best = historyItems.firstOrNull { o ->
            if (o == null) return@firstOrNull false
            val pos = o.optLong("pos", 0L)
            val dur = o.optLong("dur", 0L)
            val u = o.optString("url", "")
            pos > 0L && !(dur > 0L && pos >= dur * 0.95) && u.isNotEmpty()
        }
        if (best != null) {
            val url = best.optString("url", "")
            val title = best.optString("title", "")
            val pos = best.optLong("pos", 0L)
            val dur = best.optLong("dur", 0L)
            val key = best.optString("key", "")
            val explicitSeries = best.optString("series", "").ifEmpty { null }
            val explicitSeason = best.optString("season", "").ifEmpty { null }
            val explicitEp = best.optString("epNum", "").ifEmpty { null }
            val percent = if (dur > 0L) Math.min(100, Math.round(pos * 100.0 / dur).toInt()) else 0

            val disp = EpisodeTitleHelper.resolve(title, explicitSeries, explicitSeason, explicitEp)
            val seriesTitle = when {
                disp.seriesName.isNotEmpty() -> disp.seriesName
                disp.playerTitle().isNotEmpty() -> disp.playerTitle()
                else -> title
            }
            val cleanHeroTitle = when {
                disp.isEpisode && disp.seriesName.isNotEmpty() -> disp.seriesName
                disp.playerTitle().isNotEmpty() -> disp.playerTitle()
                else -> title
            }
            val epLabel = if (disp.isEpisode) disp.arabicBadge() else ""
            val left = epLabel.ifEmpty {
                SeriesLibrary.relativeTime(best.optLong("ts", 0L)).orEmpty().ifEmpty { "$percent%" }
            }
            val timePart = if (pos > 0L) {
                EpisodeTitleHelper.formatTimeCompact(pos) + " · $percent%"
            } else {
                "$percent%"
            }

            heroUrl = url
            heroEpisodeKey = episodeDedupKey(best)
            heroModel = HomeHeroModel(
                raw = best,
                url = url,
                title = title,
                cleanTitle = cleanHeroTitle,
                seriesTitle = seriesTitle,
                metaLine = "$left · $timePart",
                percent = percent,
                posMs = pos,
                durMs = dur,
                key = key,
                explicitSeries = explicitSeries,
                explicitSeason = explicitSeason,
                explicitEp = explicitEp,
                display = disp
            )
        }
    }

    // 2. Continue watching shelf
    val continueModels = mutableListOf<HomeContinueModel>()
    if (!isCompactHeight) {
        val seenKeys = mutableSetOf<String>()
        if (!heroEpisodeKey.isNullOrEmpty()) seenKeys.add(heroEpisodeKey)

        for (o in historyItems) {
            if (o == null) continue
            val pos = o.optLong("pos", 0L)
            val dur = o.optLong("dur", 0L)
            if (pos <= 0L || (dur > 0L && pos >= dur * 0.95)) continue
            val u = o.optString("url", "")
            if (!heroUrl.isNullOrEmpty() && heroUrl == u) continue
            val epKey = episodeDedupKey(o)
            if (!epKey.isNullOrEmpty() && !seenKeys.add(epKey)) continue

            val title = o.optString("title", T.tr("فيديو", "Video"))
            val disp = EpisodeTitleHelper.resolve(
                title,
                o.optString("series", "").ifEmpty { null },
                o.optString("season", "").ifEmpty { null },
                o.optString("epNum", "").ifEmpty { null }
            )
            val pct = if (dur > 0L) Math.min(100, Math.round(pos * 100.0 / dur).toInt()) else 0
            val cardTitle = when {
                disp.isEpisode && disp.seriesName.isNotEmpty() -> disp.seriesName
                disp.playerTitle().isNotEmpty() -> disp.playerTitle()
                else -> title
            }
            val seriesKey = disp.seriesName.ifEmpty { cardTitle }
            val sourceText = when {
                MediaPlayResolver.isDownloaded(context, u, title) ->
                    context.getString(R.string.continue_watching_source_download)
                disp.isEpisode -> {
                    val badge = disp.arabicBadge().ifEmpty { disp.shortCode() }
                    if (pos > 0L) "$badge · ${EpisodeTitleHelper.formatTimeCompact(pos)}" else badge
                }
                else -> context.getString(R.string.continue_watching_source_link)
            }
            continueModels.add(
                HomeContinueModel(
                    raw = o,
                    cardTitle = cardTitle,
                    seriesKey = seriesKey,
                    sourceText = sourceText,
                    percent = pct,
                    progressFraction = if (dur > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
                )
            )
            if (continueModels.size >= 10) break
        }
    }

    // 3. Saved Links & Grouped Series
    val groups = LinkedHashMap<String, LinkAdapter.SeriesGroup>()
    for (item in linkItems) {
        if (item == null) continue
        val name = item.optString("name", "")
        val info = SeriesUtil.extract(name)
        var key = info?.seriesKey.orEmpty()
        if (key.isEmpty()) key = item.optString("url", "")
        var g = groups[key]
        if (g == null) {
            val groupTitle = if (info != null && !info.seriesTitle.isNullOrEmpty()) info.seriesTitle else name
            g = LinkAdapter.SeriesGroup(key, groupTitle)
            groups[key] = g
        }
        g.episodes.add(item)
    }

    val libraryRows = mutableListOf<HomeLibraryRow>()
    for (g in groups.values) {
        if (g.episodes.size >= 2) {
            Collections.sort(g.episodes) { a, b ->
                val ia = SeriesUtil.extract(a.optString("name"))
                val ib = SeriesUtil.extract(b.optString("name"))
                if (ia != null && ib != null && ia.episodeNum > 0 && ib.episodeNum > 0) {
                    if (ia.seasonNum > 0 && ib.seasonNum > 0 && ia.seasonNum != ib.seasonNum) {
                        return@sort ia.seasonNum.compareTo(ib.seasonNum)
                    }
                    return@sort ia.episodeNum.compareTo(ib.episodeNum)
                }
                a.optLong("ts").compareTo(b.optLong("ts"))
            }

            var targetEp: JSONObject? = null
            var maxTs = -1L
            for (ep in g.episodes) {
                val pos = ep.optLong("pos", 0L)
                val dur = ep.optLong("dur", 0L)
                val ts = ep.optLong("ts", 0L)
                val done = dur > 0L && pos >= dur * 0.95
                if (pos > 0L && !done && ts > maxTs) {
                    maxTs = ts
                    targetEp = ep
                }
            }
            if (targetEp == null) {
                targetEp = g.episodes.firstOrNull { it.optLong("pos", 0L) <= 0L } ?: g.episodes.firstOrNull()
            }

            var lastLine = ""
            var continueLabel = context.getString(R.string.series_continue_btn)
            var progFraction = 0f
            if (targetEp != null) {
                val pos = targetEp.optLong("pos", 0L)
                val dur = targetEp.optLong("dur", 0L)
                val pct = if (dur > 0L) Math.min(100, Math.round(pos * 100.0 / dur).toInt()) else 0
                val info = SeriesUtil.extract(targetEp.optString("name"))
                val epLabel = if (info != null && info.episodeNum > 0) {
                    context.getString(R.string.home_episode_fmt, info.episodeNum)
                } else {
                    targetEp.optString("name")
                }
                lastLine = context.getString(R.string.series_last_watched_fmt, epLabel, pct)
                progFraction = if (dur > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
                continueLabel = if (info != null && info.episodeNum > 0) {
                    context.getString(R.string.series_continue_ep, info.episodeNum)
                } else {
                    context.getString(R.string.series_continue_btn)
                }
            }

            val epRows = g.episodes.mapIndexed { idx, ep ->
                val eName = ep.optString("name", "")
                val eUrl = ep.optString("url", "")
                val pos = ep.optLong("pos", 0L)
                val dur = ep.optLong("dur", 0L)
                val info = SeriesUtil.extract(eName)
                val epTitle = if (info != null && info.episodeNum > 0) {
                    context.getString(R.string.home_episode_fmt, info.episodeNum)
                } else {
                    eName.ifEmpty { context.getString(R.string.home_episode_fmt, idx + 1) }
                }
                val pct = if (dur > 0L) Math.min(100, Math.round(pos * 100.0 / dur).toInt()) else 0
                HomeEpisodeRowModel(
                    raw = ep,
                    id = ep.optLong("id", idx.toLong()),
                    title = epTitle,
                    smartInfo = LinkAdapter.formatSmartInfo(context, eName, pos, dur),
                    pct = pct,
                    progressFraction = if (dur > 0L && pos > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f,
                    downloaded = MediaPlayResolver.isDownloaded(context, eUrl, eName)
                )
            }

            libraryRows.add(
                HomeLibraryRow.SeriesGroupRow(
                    key = g.key.orEmpty(),
                    title = g.title.orEmpty(),
                    rawEpisodes = g.episodes.toList(),
                    episodeRows = epRows,
                    targetEpisode = targetEp,
                    lastWatchedLine = lastLine,
                    continueLabel = continueLabel,
                    progressFraction = progFraction
                )
            )
        } else if (g.episodes.size == 1) {
            val e = g.episodes[0]
            val name = e.optString("name", "")
            val url = e.optString("url", "")
            val pos = e.optLong("pos", 0L)
            val dur = e.optLong("dur", 0L)
            val pct = if (dur > 0L) Math.min(100, Math.round(pos * 100.0 / dur).toInt()) else 0
            val done = dur > 0L && pos >= dur - 1000L
            libraryRows.add(
                HomeLibraryRow.SingleLinkRow(
                    raw = e,
                    id = e.optLong("id", -1L),
                    name = name,
                    url = url,
                    smartInfo = LinkAdapter.formatSmartInfo(context, name, pos, dur),
                    pct = pct,
                    progressFraction = when {
                        done -> 1f
                        pos > 0L && dur > 0L -> (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                        else -> 0f
                    },
                    isDone = done,
                    downloaded = MediaPlayResolver.isDownloaded(context, url, name),
                    qualityBadge = LinkAdapter.getQualityBadge(name, url),
                    watermarkIconRes = LinkAdapter.getWatermarkIcon(name, url)
                )
            )
        }
    }

    return HomeUiState(
        themeId = themeId,
        isArabicEdition = ArabicContent.enabled(),
        isCompactHeight = isCompactHeight,
        savedCount = linkItems.size,
        stremioAddonsCount = addonsCount,
        clipboardUrl = clipboardUrl,
        hero = heroModel,
        continueWatching = continueModels,
        libraryRows = libraryRows,
        isUnifiedSearchActive = isUnifiedSearchActive,
        unifiedSearchQuery = unifiedSearchQuery,
        unifiedSearchFilter = unifiedSearchFilter,
        isUnifiedSearching = isUnifiedSearching,
        unifiedSearchResults = unifiedSearchResults,
        unifiedSearchCounts = unifiedSearchCounts,
        recentSearches = recentSearches
    )
}

private fun episodeDedupKey(item: JSONObject?): String? {
    if (item == null) return null
    val d = EpisodeTitleHelper.resolve(
        item.optString("title", ""),
        item.optString("series", "").ifEmpty { null },
        item.optString("season", "").ifEmpty { null },
        item.optString("epNum", "").ifEmpty { null }
    )
    if (d.isEpisode && d.seriesName.isNotEmpty() && d.episodeNum > 0) {
        val sNorm = SeriesUtil.cleanForMatch(d.seriesName)
        if (!sNorm.isNullOrEmpty()) {
            return "$sNorm|S${Math.max(0, d.seasonNum)}E${d.episodeNum}"
        }
    }
    val u = item.optString("url", "").trim()
    return u.ifEmpty { null }
}

class HomeComposeController internal constructor(
    private val uiState: MutableState<HomeUiState>,
    private val addLinkPrefill: MutableState<String?>
) {
    fun updateState(newState: HomeUiState) {
        uiState.value = newState
    }

    fun showAddLinkDialog(prefill: String?) {
        addLinkPrefill.value = prefill ?: ""
    }
}

object HomeComposeHost {
    @JvmStatic
    @JvmOverloads
    fun buildState(
        context: Context,
        clipboardUrl: String?,
        isCompactHeight: Boolean,
        isUnifiedSearchActive: Boolean = false,
        unifiedSearchQuery: String = "",
        unifiedSearchFilter: UnifiedSearchEngine.SearchSource = UnifiedSearchEngine.SearchSource.ALL,
        isUnifiedSearching: Boolean = false,
        unifiedSearchResults: @JvmSuppressWildcards List<UnifiedSearchEngine.SearchResult> = emptyList(),
        unifiedSearchCounts: @JvmSuppressWildcards Map<UnifiedSearchEngine.SearchSource, Int> = emptyMap(),
        recentSearches: @JvmSuppressWildcards List<String> = emptyList()
    ): HomeUiState = buildHomeUiState(
        context = context,
        clipboardUrl = clipboardUrl,
        isCompactHeight = isCompactHeight,
        isUnifiedSearchActive = isUnifiedSearchActive,
        unifiedSearchQuery = unifiedSearchQuery,
        unifiedSearchFilter = unifiedSearchFilter,
        isUnifiedSearching = isUnifiedSearching,
        unifiedSearchResults = unifiedSearchResults,
        unifiedSearchCounts = unifiedSearchCounts,
        recentSearches = recentSearches
    )

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: HomeUiState,
        actions: HomeScreenActions
    ): HomeComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        val addPrefill = mutableStateOf<String?>(null)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                HomeComposeScreen(
                    state = state,
                    actions = actions,
                    externalAddLinkPrefill = addPrefill.value,
                    onClearExternalAddLinkPrefill = { addPrefill.value = null }
                )
            }
        }
        return HomeComposeController(uiState, addPrefill)
    }
}

private enum class HomeLibraryFilter { ALL, SERIES, LINKS }

@Composable
fun HomeComposeScreen(
    state: HomeUiState,
    actions: HomeScreenActions,
    externalAddLinkPrefill: String?,
    onClearExternalAddLinkPrefill: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val config = LocalConfiguration.current
    val spanCount = homeUxGridSpan(config.screenWidthDp)
    val gridState = rememberLazyGridState()
    val coroutineScope = rememberCoroutineScope()
    val hostView = LocalView.current

    val expandedSeries = remember { mutableStateMapOf<String, Boolean>() }
    var menuExpanded by remember { mutableStateOf(false) }

    var libraryFilter by remember { mutableStateOf(HomeLibraryFilter.ALL) }
    var showLibrarySearch by remember { mutableStateOf(false) }
    var libraryQuery by remember { mutableStateOf("") }

    var showAddDialog by remember { mutableStateOf(false) }
    var addDialogPrefill by remember { mutableStateOf<String?>(null) }

    var optionsEntry by remember { mutableStateOf<JSONObject?>(null) }
    var renameEntry by remember { mutableStateOf<JSONObject?>(null) }
    var deleteEntry by remember { mutableStateOf<JSONObject?>(null) }
    var keepOnlyTarget by remember { mutableStateOf<Pair<List<JSONObject>, String>?>(null) }
    var showWipeConfirm by remember { mutableStateOf(false) }

    BackHandler(enabled = state.isUnifiedSearchActive) {
        actions.onUnifiedSearchToggle(false)
    }

    LaunchedEffect(state.isUnifiedSearchActive) {
        if (state.isUnifiedSearchActive) {
            gridState.scrollToItem(0)
        }
    }

    LaunchedEffect(externalAddLinkPrefill) {
        if (externalAddLinkPrefill != null) {
            addDialogPrefill = externalAddLinkPrefill
            showAddDialog = true
            onClearExternalAddLinkPrefill()
        }
    }

    var heroAccentColor by remember(state.hero?.seriesTitle, state.themeId) {
        mutableStateOf(colorScheme.primary)
    }

    val isFabExpanded by remember {
        derivedStateOf {
            gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset < 80
        }
    }

    val filteredLibraryRows = remember(state.libraryRows, libraryFilter, libraryQuery) {
        val q = libraryQuery.trim().lowercase(Locale.ROOT)
        state.libraryRows.filter { row ->
            val kindOk = when (libraryFilter) {
                HomeLibraryFilter.ALL -> true
                HomeLibraryFilter.SERIES -> row is HomeLibraryRow.SeriesGroupRow
                HomeLibraryFilter.LINKS -> row is HomeLibraryRow.SingleLinkRow
            }
            if (!kindOk) return@filter false
            if (q.isEmpty()) return@filter true
            when (row) {
                is HomeLibraryRow.SeriesGroupRow ->
                    row.title.lowercase(Locale.ROOT).contains(q) ||
                        row.episodeRows.any { it.title.lowercase(Locale.ROOT).contains(q) }
                is HomeLibraryRow.SingleLinkRow ->
                    row.name.lowercase(Locale.ROOT).contains(q) ||
                        row.url.lowercase(Locale.ROOT).contains(q)
            }
        }
    }

    MyPlyrCinemaScreenBackground(accentColor = heroAccentColor) {
        Box(modifier = Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(spanCount),
                modifier = Modifier
                    .fillMaxSize()
                    .homeUxCutoutHorizontal(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Streamlined Cinema Header
                item(span = { GridItemSpan(spanCount) }, key = "home_top_bar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(top = 10.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineSmall,
                                color = colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            MyPlyrBadgePill(
                                text = bidiLtr(stringResource(R.string.saved_count, state.savedCount)),
                                containerColor = colorScheme.surfaceContainerHigh,
                                contentColor = colorScheme.onSurfaceVariant,
                                borderColor = colorScheme.outlineVariant.copy(alpha = 0.6f)
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MyPlyrCircleIconButton(
                                iconRes = R.drawable.ic_download,
                                contentDescription = stringResource(R.string.downloads),
                                onClick = actions::onOpenDownloads
                            )
                            MyPlyrCircleIconButton(
                                iconRes = R.drawable.ic_palette,
                                contentDescription = stringResource(R.string.theme_picker_title),
                                onClick = actions::onOpenThemePicker
                            )
                            MyPlyrCircleIconButton(
                                iconRes = R.drawable.ic_settings,
                                contentDescription = stringResource(R.string.settings),
                                onClick = actions::onOpenSettings
                            )

                            if (!state.isArabicEdition) {
                                Box {
                                    HomeUxOverflowIconButton(
                                        contentDescription = stringResource(R.string.home_more_options),
                                        onClick = { menuExpanded = true }
                                    )
                                    DropdownMenu(
                                        expanded = menuExpanded,
                                        onDismissRequest = { menuExpanded = false },
                                        containerColor = colorScheme.surfaceContainerHigh
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.sync_now)) },
                                            leadingIcon = {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_refresh),
                                                    contentDescription = null,
                                                    tint = colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                actions.onSyncNow()
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    stringResource(R.string.wipe_library),
                                                    color = extras.danger
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_delete),
                                                    contentDescription = null,
                                                    tint = extras.danger,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                showWipeConfirm = true
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Unified Global Search Bar (Entry pill or Active Search input)
                item(span = { GridItemSpan(spanCount) }, key = "unified_search_bar") {
                    if (state.isUnifiedSearchActive) {
                        UnifiedSearchActiveBar(
                            query = state.unifiedSearchQuery,
                            onQueryChange = actions::onUnifiedSearchQueryChange,
                            onSearchSubmit = { actions.onUnifiedSearchSubmit(state.unifiedSearchQuery) },
                            onClose = { actions.onUnifiedSearchToggle(false) }
                        )
                    } else {
                        UnifiedSearchEntryBar(
                            onClick = { actions.onUnifiedSearchToggle(true) }
                        )
                    }
                }

                if (state.isUnifiedSearchActive) {
                    if (state.unifiedSearchQuery.isBlank()) {
                        if (state.recentSearches.isNotEmpty()) {
                            item(span = { GridItemSpan(spanCount) }, key = "unified_recent_searches") {
                                UnifiedRecentSearchesSection(
                                    recentSearches = state.recentSearches,
                                    onRecentClick = actions::onRecentSearchClick,
                                    onClearRecent = actions::onClearRecentSearches
                                )
                            }
                        } else {
                            item(span = { GridItemSpan(spanCount) }, key = "unified_recent_empty") {
                                MyPlyrEmptyStateCard(
                                    iconRes = R.drawable.ic_search,
                                    title = stringResource(R.string.unified_search_recent_empty_title),
                                    subtitle = stringResource(R.string.unified_search_recent_empty_sub)
                                )
                            }
                        }
                    } else {
                        item(span = { GridItemSpan(spanCount) }, key = "unified_source_filters") {
                            UnifiedSearchFilterRow(
                                selected = state.unifiedSearchFilter,
                                counts = state.unifiedSearchCounts,
                                onSelect = actions::onUnifiedSearchFilterChange
                            )
                        }

                        if (state.isUnifiedSearching && state.unifiedSearchResults.isEmpty()) {
                            item(span = { GridItemSpan(spanCount) }, key = "unified_search_loading") {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = stringResource(R.string.unified_search_searching),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                    MyPlyrShimmerListPlaceholder(rowCount = 4)
                                }
                            }
                        } else if (!state.isUnifiedSearching && state.unifiedSearchResults.isEmpty()) {
                            item(span = { GridItemSpan(spanCount) }, key = "unified_search_empty") {
                                val totalAll = state.unifiedSearchCounts[UnifiedSearchEngine.SearchSource.ALL] ?: 0
                                val canResetFilter = state.unifiedSearchFilter != UnifiedSearchEngine.SearchSource.ALL && totalAll > 0
                                val filterName = stringResource(unifiedSourceLabelRes(state.unifiedSearchFilter))
                                MyPlyrEmptyStateCard(
                                    iconRes = R.drawable.ic_search,
                                    title = stringResource(R.string.unified_search_empty_title, state.unifiedSearchQuery.trim()),
                                    subtitle = if (canResetFilter) {
                                        stringResource(R.string.unified_search_empty_filter_sub, filterName)
                                    } else {
                                        stringResource(R.string.unified_search_empty_sub)
                                    },
                                    primaryLabel = if (canResetFilter) {
                                        stringResource(R.string.unified_search_reset_filter)
                                    } else {
                                        stringResource(R.string.unified_search_clear_query)
                                    },
                                    onPrimaryClick = {
                                        if (canResetFilter) {
                                            actions.onUnifiedSearchFilterChange(UnifiedSearchEngine.SearchSource.ALL)
                                        } else {
                                            actions.onUnifiedSearchQueryChange("")
                                        }
                                    }
                                )
                            }
                        } else {
                            item(span = { GridItemSpan(spanCount) }, key = "unified_results_header") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    MyPlyrSectionHeader(
                                        title = bidiLtr(
                                            stringResource(
                                                R.string.unified_search_results_count,
                                                state.unifiedSearchResults.size
                                            )
                                        ),
                                        iconRes = R.drawable.ic_search,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (state.isUnifiedSearching) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = colorScheme.primary
                                        )
                                    }
                                }
                            }

                            itemsIndexed(
                                items = state.unifiedSearchResults,
                                key = { idx, item -> "${idx}_${item.source.name}_${item.id}" }
                            ) { _, result ->
                                UnifiedSearchResultCard(
                                    result = result,
                                    onClick = { actions.onUnifiedSearchResultClick(result) },
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }
                    }
                } else {
                    // Smart Clipboard Pill
                    val clipUrl = state.clipboardUrl
                    if (!clipUrl.isNullOrBlank()) {
                        item(span = { GridItemSpan(spanCount) }, key = "clipboard_pill") {
                            SmartClipboardCard(
                                url = clipUrl,
                                showDownload = !BuildConfig.ARABIC_EDITION,
                                onPlay = { actions.onClipboardPlay(clipUrl) },
                                onDownload = { actions.onClipboardDownload(clipUrl) },
                                onDismiss = { actions.onClipboardDismiss(clipUrl) }
                            )
                        }
                    }

                    // Hero Continue Watching
                    val hero = state.hero
                    if (hero != null) {
                        item(span = { GridItemSpan(spanCount) }, key = "hero_continue") {
                            MyPlyrHeroSpotlightCard(
                                title = hero.cleanTitle,
                                subtitle = bidiLtr(hero.metaLine),
                                badgeText = stringResource(R.string.hero_label),
                                seriesTitleFallback = hero.seriesTitle,
                                progressFraction = (hero.percent / 100f).coerceIn(0f, 1f),
                                accentColor = heroAccentColor,
                                onAccentExtracted = { heroAccentColor = it },
                                actionContentDescription = stringResource(R.string.series_continue),
                                height = if (spanCount > 1) 216.dp else 196.dp,
                                onClick = { actions.onHeroPlay(hero) }
                            )
                        }
                    }

                    // Quick-Access Cinema Bento (Stremio Spotlight + Social Download + WebDAV)
                    item(span = { GridItemSpan(spanCount) }, key = "quick_access_bento") {
                        HomeQuickAccessBento(
                            addonsCount = state.stremioAddonsCount,
                            showSocial = !state.isArabicEdition,
                            showWebDav = !BuildConfig.ARABIC_EDITION,
                            showSync = !state.isArabicEdition,
                            onOpenStremio = actions::onOpenStremio,
                            onOpenSocial = actions::onOpenSocialDownload,
                            onOpenWebDav = actions::onOpenWebDav,
                            onSyncNow = actions::onSyncNow
                        )
                    }

                    // Continue Watching Horizontal Shelf
                    if (state.continueWatching.isNotEmpty()) {
                        item(span = { GridItemSpan(spanCount) }, key = "continue_watching_shelf") {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                MyPlyrSectionHeader(
                                    title = stringResource(R.string.continue_watching),
                                    iconRes = R.drawable.ic_history
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    items(
                                        count = state.continueWatching.size,
                                        key = { idx ->
                                            val cw = state.continueWatching[idx]
                                            "${idx}_${cw.raw.optString("url", "")}_${cw.cardTitle}"
                                        }
                                    ) { idx ->
                                        val cw = state.continueWatching[idx]
                                        ContinueWatchingPosterCard(
                                            item = cw,
                                            onClick = { actions.onContinueItemClick(cw.raw) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Library Section Header or Empty State
                    if (state.libraryRows.isEmpty()) {
                        item(span = { GridItemSpan(spanCount) }, key = "empty_links") {
                            MyPlyrEmptyStateCard(
                                iconRes = R.drawable.ic_movie,
                                title = stringResource(R.string.empty_links_title),
                                subtitle = stringResource(R.string.empty_hint),
                                primaryLabel = stringResource(R.string.add_link),
                                onPrimaryClick = {
                                    addDialogPrefill = null
                                    showAddDialog = true
                                }
                            )
                        }
                    } else {
                        item(span = { GridItemSpan(spanCount) }, key = "library_header") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    MyPlyrSectionHeader(
                                        title = stringResource(R.string.home_library_title),
                                        iconRes = R.drawable.ic_video,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (state.libraryRows.size >= 3) {
                                        MyPlyrCircleIconButton(
                                            iconRes = R.drawable.ic_search,
                                            contentDescription = stringResource(R.string.search),
                                            onClick = {
                                                if (showLibrarySearch) {
                                                    showLibrarySearch = false
                                                    libraryQuery = ""
                                                } else {
                                                    showLibrarySearch = true
                                                }
                                            },
                                            size = 38.dp,
                                            iconSize = 18.dp,
                                            containerColor = if (showLibrarySearch) colorScheme.primary.copy(alpha = 0.16f) else colorScheme.surfaceContainerHigh,
                                            iconTint = if (showLibrarySearch) colorScheme.primary else colorScheme.onSurface
                                        )
                                    }
                                }

                                AnimatedVisibility(
                                    visible = showLibrarySearch,
                                    enter = fadeIn() + expandVertically(),
                                    exit = fadeOut() + shrinkVertically()
                                ) {
                                    MyPlyrSearchBar(
                                        query = libraryQuery,
                                        onQueryChange = { libraryQuery = it },
                                        placeholder = stringResource(R.string.home_library_search_hint)
                                    )
                                }

                                val hasSeries = state.libraryRows.any { it is HomeLibraryRow.SeriesGroupRow }
                                val hasLinks = state.libraryRows.any { it is HomeLibraryRow.SingleLinkRow }
                                if (hasSeries && hasLinks) {
                                    MyPlyrFilterChipRow(
                                        items = listOf(
                                            HomeLibraryFilter.ALL to stringResource(R.string.home_filter_all),
                                            HomeLibraryFilter.SERIES to stringResource(R.string.home_filter_series),
                                            HomeLibraryFilter.LINKS to stringResource(R.string.home_filter_links)
                                        ),
                                        selected = libraryFilter,
                                        onSelect = { libraryFilter = it },
                                        contentPadding = PaddingValues(0.dp)
                                    )
                                }
                            }
                        }

                        if (filteredLibraryRows.isEmpty()) {
                            item(span = { GridItemSpan(spanCount) }, key = "library_search_empty") {
                                MyPlyrEmptyStateCard(
                                    iconRes = R.drawable.ic_search,
                                    title = stringResource(R.string.home_no_search_results),
                                    subtitle = "",
                                    primaryLabel = stringResource(R.string.home_clear_search),
                                    onPrimaryClick = {
                                        libraryQuery = ""
                                        libraryFilter = HomeLibraryFilter.ALL
                                    }
                                )
                            }
                        } else {
                            items(
                                items = filteredLibraryRows,
                                key = { it.stableKey }
                            ) { row ->
                                when (row) {
                                    is HomeLibraryRow.SeriesGroupRow -> {
                                        val isExpanded = expandedSeries[row.key] == true
                                        HomeSeriesGroupCard(
                                            group = row,
                                            expanded = isExpanded,
                                            onToggleExpand = { expandedSeries[row.key] = !isExpanded },
                                            onContinue = {
                                                row.targetEpisode?.let { actions.onPlayEntry(it, -1L) }
                                            },
                                            onLongClick = {
                                                val label = row.title.ifEmpty {
                                                    row.rawEpisodes.firstOrNull()?.optString("name", "").orEmpty()
                                                }
                                                keepOnlyTarget = row.rawEpisodes to label
                                            },
                                            onEpisodeClick = { ep -> actions.onPlayEntry(ep, -1L) },
                                            onEpisodeRestart = { ep -> actions.onPlayEntry(ep, 0L) },
                                            onEpisodeOptions = { ep -> optionsEntry = ep },
                                            onEpisodeDelete = { ep -> deleteEntry = ep },
                                            modifier = Modifier.animateItem()
                                        )
                                    }

                                    is HomeLibraryRow.SingleLinkRow -> {
                                        HomeSingleLinkCard(
                                            item = row,
                                            onClick = { actions.onPlayEntry(row.raw, -1L) },
                                            onLongClick = { optionsEntry = row.raw },
                                            onSummary = { actions.onOpenSummary(row.raw) },
                                            onMore = { optionsEntry = row.raw },
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom dock clearance + navigation bar + optional FAB clearance
                item(span = { GridItemSpan(spanCount) }, key = "home_bottom_spacer") {
                    Spacer(
                        modifier = Modifier
                            .navigationBarsPadding()
                            .height(
                                MyPlyrSpacing.bottomDockClearance +
                                    if (!state.isUnifiedSearchActive && state.libraryRows.isNotEmpty()) 56.dp else 0.dp
                            )
                    )
                }
            }

            // Floating Action Button — shown when library has rows and unified search is closed
            AnimatedVisibility(
                visible = !state.isUnifiedSearchActive && state.libraryRows.isNotEmpty(),
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .homeUxCutoutHorizontal()
                    .navigationBarsPadding()
                    .padding(end = 18.dp, bottom = 92.dp)
            ) {
                FloatingActionButton(
                    onClick = {
                        UiPolish.performLightHaptic(hostView)
                        addDialogPrefill = null
                        showAddDialog = true
                    },
                    shape = RoundedCornerShape(18.dp),
                    containerColor = colorScheme.primary,
                    contentColor = contrastForegroundFor(colorScheme.primary),
                    elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = if (isFabExpanded) 16.dp else 0.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_add),
                            contentDescription = stringResource(R.string.add_link),
                            modifier = Modifier.size(22.dp)
                        )
                        AnimatedVisibility(visible = isFabExpanded) {
                            Row {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.add_link),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }

            // Floating Frosted Bottom Navigation Bar
            MyPlyrFloatingBottomBar(
                selected = HomeNavDestination.HOME,
                showSeriesAndLocal = !state.isArabicEdition,
                onSelect = { dest ->
                    if (dest == HomeNavDestination.HOME) {
                        if (state.isUnifiedSearchActive) {
                            actions.onUnifiedSearchToggle(false)
                        } else {
                            coroutineScope.launch { gridState.animateScrollToItem(0) }
                        }
                    } else {
                        actions.onNavSelect(dest)
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .homeUxCutoutHorizontal()
            )
        }
    }

    // Dialogs & Modal Sheets
    if (showAddDialog) {
        HomeAddLinkDialog(
            initialUrl = addDialogPrefill.orEmpty(),
            extractUrl = actions::extractUrlFromText,
            onDismiss = {
                showAddDialog = false
                addDialogPrefill = null
            },
            onSubmit = { name, url ->
                showAddDialog = false
                addDialogPrefill = null
                actions.onAddLinkSubmit(name, url)
            }
        )
    }

    optionsEntry?.let { entry ->
        HomeEntryOptionsSheet(
            title = entry.optString("name", ""),
            onDismiss = { optionsEntry = null },
            onRestart = {
                optionsEntry = null
                actions.onPlayEntry(entry, 0L)
            },
            onSummary = {
                optionsEntry = null
                actions.onOpenSummary(entry)
            },
            onRename = {
                optionsEntry = null
                renameEntry = entry
            },
            onKeepOnly = {
                optionsEntry = null
                keepOnlyTarget = listOf(entry) to entry.optString("name", "")
            },
            onDelete = {
                optionsEntry = null
                deleteEntry = entry
            }
        )
    }

    renameEntry?.let { entry ->
        HomeRenameDialog(
            initialName = entry.optString("name", ""),
            onDismiss = { renameEntry = null },
            onConfirm = { newName ->
                renameEntry = null
                actions.onRenameEntry(entry, newName)
            }
        )
    }

    deleteEntry?.let { entry ->
        MyPlyrConfirmDialog(
            title = entry.optString("name", "").ifEmpty { null },
            message = stringResource(R.string.delete_confirm),
            confirmText = stringResource(R.string.delete),
            isDestructive = true,
            onConfirm = {
                deleteEntry = null
                actions.onDeleteEntry(entry)
            },
            onDismiss = { deleteEntry = null }
        )
    }

    keepOnlyTarget?.let { (entries, label) ->
        val totalToDelete = Math.max(0, state.savedCount - entries.size)
        MyPlyrConfirmDialog(
            title = stringResource(R.string.keep_only_this),
            message = stringResource(R.string.keep_only_confirm, totalToDelete, label),
            confirmText = stringResource(R.string.delete),
            isDestructive = true,
            onConfirm = {
                keepOnlyTarget = null
                actions.onKeepOnly(entries, label)
            },
            onDismiss = { keepOnlyTarget = null }
        )
    }

    if (showWipeConfirm) {
        MyPlyrConfirmDialog(
            title = stringResource(R.string.wipe_library),
            message = stringResource(R.string.wipe_library_confirm, state.savedCount),
            confirmText = stringResource(R.string.delete),
            isDestructive = true,
            onConfirm = {
                showWipeConfirm = false
                actions.onWipeLibrary()
            },
            onDismiss = { showWipeConfirm = false }
        )
    }
}

@Composable
private fun HomeQuickAccessBento(
    addonsCount: Int,
    showSocial: Boolean,
    showWebDav: Boolean,
    showSync: Boolean,
    onOpenStremio: () -> Unit,
    onOpenSocial: () -> Unit,
    onOpenWebDav: () -> Unit,
    onSyncNow: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val stremioSubtitle = if (addonsCount > 0) {
        stringResource(R.string.home_quick_stremio_sub) + " · " +
            bidiLtr(stringResource(R.string.stremio_installed_addons_header, addonsCount))
    } else {
        stringResource(R.string.stremio_subtitle_cinema)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MyPlyrPressableCard(
            onClick = onOpenStremio,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            containerColor = blendSurfaceColor(colorScheme.surfaceContainerHigh, colorScheme.primary, 0.10f),
            borderColor = colorScheme.primary.copy(alpha = 0.34f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = colorScheme.primary.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.30f))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_stremio),
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.stremio_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stremioSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                MyPlyrBadgePill(
                    text = stringResource(R.string.stremio_tab_discover),
                    containerColor = colorScheme.primary.copy(alpha = 0.16f),
                    contentColor = colorScheme.primary,
                    borderColor = colorScheme.primary.copy(alpha = 0.35f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_end),
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (showSocial || showWebDav) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (showSocial) {
                    HomeBentoTile(
                        title = stringResource(R.string.social_download_title),
                        subtitle = stringResource(R.string.home_quick_social_sub),
                        iconRes = R.drawable.ic_movie,
                        accentColor = colorScheme.secondary,
                        onClick = onOpenSocial,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (showWebDav) {
                    HomeBentoTile(
                        title = stringResource(R.string.webdav_title),
                        subtitle = stringResource(R.string.home_quick_webdav_sub),
                        iconRes = R.drawable.ic_folder,
                        accentColor = extras.info,
                        onClick = onOpenWebDav,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (showSync && (!showSocial || !showWebDav)) {
                    HomeBentoTile(
                        title = stringResource(R.string.sync_now),
                        subtitle = stringResource(R.string.home_quick_sync_sub),
                        iconRes = R.drawable.ic_refresh,
                        accentColor = extras.success,
                        onClick = onSyncNow,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeBentoTile(
    title: String,
    subtitle: String,
    @DrawableRes iconRes: Int,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    MyPlyrPressableCard(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        containerColor = colorScheme.surfaceContainerLow,
        borderColor = colorScheme.outlineVariant.copy(alpha = 0.6f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                modifier = Modifier.size(36.dp),
                shape = RoundedCornerShape(11.dp),
                color = accentColor.copy(alpha = 0.14f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SmartClipboardCard(
    url: String,
    showDownload: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onDismiss: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val parsedHost = remember(url) {
        try {
            URI.create(url.trim()).host?.removePrefix("www.").orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }
    val isSocialHost = remember(parsedHost) {
        val h = parsedHost.lowercase(Locale.ROOT)
        h.contains("youtube") || h.contains("youtu.be") || h.contains("tiktok") ||
            h.contains("instagram") || h == "x.com" || h.contains("twitter") ||
            h.contains("facebook") || h.contains("fb.watch")
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = blendSurfaceColor(colorScheme.surfaceContainerHigh, colorScheme.primary, 0.08f),
        border = BorderStroke(1.25.dp, colorScheme.primary.copy(alpha = 0.65f)),
        shadowElevation = 6.dp
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.size(38.dp),
                    shape = CircleShape,
                    color = colorScheme.primary.copy(alpha = 0.16f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_copy_link),
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.clipboard_pill_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = colorScheme.onSurface
                        )
                        MyPlyrBadgePill(
                            text = stringResource(
                                if (isSocialHost) R.string.home_clipboard_social_badge else R.string.home_clipboard_stream_badge
                            ),
                            containerColor = if (isSocialHost) extras.infoContainer else colorScheme.primaryContainer,
                            contentColor = if (isSocialHost) extras.info else colorScheme.onPrimaryContainer
                        )
                    }
                    Text(
                        text = bidiLtr(if (parsedHost.isNotEmpty()) "$parsedHost · $url" else url),
                        style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                MyPlyrCircleIconButton(
                    iconRes = R.drawable.ic_close,
                    contentDescription = stringResource(R.string.clipboard_dismiss),
                    onClick = onDismiss,
                    size = 40.dp,
                    iconSize = 16.dp,
                    containerColor = colorScheme.surfaceContainerHighest
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showDownload) {
                    OutlinedButton(
                        onClick = onDownload,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.height(38.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_download),
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.clipboard_download),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Button(
                    onClick = onPlay,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.primary,
                        contentColor = contrastForegroundFor(colorScheme.primary)
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    modifier = Modifier.height(38.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_play),
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.clipboard_play_now),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun ContinueWatchingPosterCard(
    item: HomeContinueModel,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val isLive = item.raw.optString("type", "") == "live"
    MyPlyrPosterCard(
        title = item.cardTitle,
        subtitle = bidiLtr(item.sourceText),
        seriesTitleFallback = item.seriesKey,
        progressFraction = item.progressFraction,
        aspectRatio = 0.72f,
        placeholderRes = if (isLive) R.drawable.ic_tv else R.drawable.ic_movie,
        overlayTitle = true,
        topStartExtra = {
            Surface(
                shape = CircleShape,
                color = colorScheme.primary.copy(alpha = 0.92f),
                modifier = Modifier.size(26.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_play),
                        contentDescription = null,
                        tint = contrastForegroundFor(colorScheme.primary),
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        },
        topEndExtra = {
            if (item.percent in 1..99) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xCC0A0E17),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                ) {
                    Text(
                        text = bidiLtr("${item.percent}%"),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = extras.onScrimText,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp)
                    )
                }
            }
        },
        onClick = onClick,
        modifier = Modifier.width(142.dp)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeSeriesGroupCard(
    group: HomeLibraryRow.SeriesGroupRow,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onContinue: () -> Unit,
    onLongClick: () -> Unit,
    onEpisodeClick: (JSONObject) -> Unit,
    onEpisodeRestart: (JSONObject) -> Unit,
    onEpisodeOptions: (JSONObject) -> Unit,
    onEpisodeDelete: (JSONObject) -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val hostView = LocalView.current
    val chevronAngle by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(220),
        label = "seriesChevron"
    )
    val cardColor by animateColorAsState(
        targetValue = if (expanded) {
            blendSurfaceColor(colorScheme.surfaceContainer, colorScheme.primary, 0.08f)
        } else {
            colorScheme.surfaceContainerLow
        },
        animationSpec = tween(220),
        label = "seriesCardBg"
    )

    MyPlyrPressableCard(
        onClick = onToggleExpand,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        containerColor = cardColor,
        borderColor = if (expanded) colorScheme.primary.copy(alpha = 0.45f) else colorScheme.outlineVariant
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier
                        .width(52.dp)
                        .aspectRatio(2f / 3f),
                    shape = RoundedCornerShape(12.dp),
                    color = colorScheme.surfaceContainerHigh
                ) {
                    MyPlyrSeriesPosterImage(
                        seriesTitle = group.title,
                        contentDescription = group.title,
                        placeholderRes = R.drawable.ic_series,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = group.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        MyPlyrBadgePill(
                            text = bidiLtr(stringResource(R.string.series_episodes_count, group.rawEpisodes.size)),
                            containerColor = colorScheme.primaryContainer,
                            contentColor = colorScheme.onPrimaryContainer
                        )
                        if (group.lastWatchedLine.isNotEmpty()) {
                            Text(
                                text = bidiLtr(group.lastWatchedLine),
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    painter = painterResource(R.drawable.ic_expand_more),
                    contentDescription = if (expanded) stringResource(R.string.a11y_collapse) else stringResource(R.string.a11y_expand),
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer { rotationZ = chevronAngle }
                )
            }

            if (group.progressFraction > 0f) {
                Spacer(modifier = Modifier.height(10.dp))
                MyPlyrProgressBar(
                    progress = group.progressFraction,
                    height = 3.5.dp
                )
            }

            if (group.targetEpisode != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        UiPolish.performLightHaptic(hostView)
                        onContinue()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.primary,
                        contentColor = contrastForegroundFor(colorScheme.primary)
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier.height(38.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_play),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = bidiLtr(group.continueLabel),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(200)) + expandVertically(),
                exit = fadeOut(tween(150)) + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = colorScheme.outlineVariant)
                    group.episodeRows.forEach { ep ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.6f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .clickable {
                                        UiPolish.performLightHaptic(hostView)
                                        onEpisodeClick(ep.raw)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = ep.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (ep.pct in 1..99) {
                                                MyPlyrBadgePill(
                                                    text = bidiLtr("${ep.pct}%"),
                                                    containerColor = colorScheme.primary.copy(alpha = 0.16f),
                                                    contentColor = colorScheme.primary
                                                )
                                            }
                                            if (ep.downloaded) {
                                                MyPlyrBadgePill(
                                                    text = stringResource(R.string.badge_downloaded),
                                                    containerColor = MyPlyrThemeExtras.colors.successContainer,
                                                    contentColor = MyPlyrThemeExtras.colors.success
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = bidiLtr(ep.smartInfo),
                                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                            color = colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    MyPlyrCircleIconButton(
                                        iconRes = R.drawable.ic_restart,
                                        contentDescription = stringResource(R.string.restart),
                                        onClick = { onEpisodeRestart(ep.raw) },
                                        size = 38.dp,
                                        iconSize = 16.dp,
                                        containerColor = colorScheme.surfaceContainer
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    HomeUxOverflowIconButton(
                                        contentDescription = stringResource(R.string.home_more_options),
                                        onClick = { onEpisodeOptions(ep.raw) },
                                        size = 38.dp
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    MyPlyrCircleIconButton(
                                        iconRes = R.drawable.ic_delete,
                                        contentDescription = stringResource(R.string.delete),
                                        onClick = { onEpisodeDelete(ep.raw) },
                                        size = 38.dp,
                                        iconSize = 16.dp,
                                        iconTint = MyPlyrThemeExtras.colors.danger,
                                        containerColor = colorScheme.surfaceContainer
                                    )
                                }
                                if (ep.progressFraction > 0f) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    MyPlyrProgressBar(
                                        progress = ep.progressFraction,
                                        height = 3.dp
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

@Composable
private fun HomeSingleLinkCard(
    item: HomeLibraryRow.SingleLinkRow,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSummary: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    MyPlyrMediaListCard(
        title = item.name,
        subtitle = bidiLtr(item.smartInfo),
        progressFraction = item.progressFraction.takeIf { it > 0f },
        accentStripeColor = if (item.isDone) extras.success else colorScheme.primary,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.alpha(if (item.isDone) 0.84f else 1f),
        leadingContent = {
            Surface(
                modifier = Modifier.size(width = 46.dp, height = 62.dp),
                shape = RoundedCornerShape(12.dp),
                color = colorScheme.surfaceContainerHigh
            ) {
                MyPlyrPosterImage(
                    imageUrl = null,
                    seriesTitleFallback = item.name,
                    contentDescription = item.name,
                    placeholderRes = item.watermarkIconRes,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        },
        badgesContent = {
            if (item.pct in 1..99) {
                MyPlyrBadgePill(
                    text = bidiLtr("${item.pct}%"),
                    containerColor = colorScheme.primaryContainer,
                    contentColor = colorScheme.onPrimaryContainer
                )
            }
            item.qualityBadge?.let { q ->
                MyPlyrBadgePill(
                    text = bidiLtr(q),
                    containerColor = colorScheme.surfaceContainerHighest,
                    contentColor = colorScheme.onSurfaceVariant
                )
            }
            if (item.downloaded) {
                MyPlyrBadgePill(
                    text = stringResource(R.string.badge_downloaded),
                    containerColor = extras.successContainer,
                    contentColor = extras.success
                )
            }
        },
        trailingContent = {
            MyPlyrCircleIconButton(
                iconRes = R.drawable.ic_summary,
                contentDescription = stringResource(R.string.summary_title),
                onClick = onSummary,
                size = 40.dp,
                iconSize = 18.dp,
                iconTint = colorScheme.primary
            )
            HomeUxOverflowIconButton(
                contentDescription = stringResource(R.string.home_more_options),
                onClick = onMore,
                size = 40.dp
            )
        }
    )
}

@Composable
private fun HomeAddLinkDialog(
    initialUrl: String,
    extractUrl: (String) -> String?,
    onDismiss: () -> Unit,
    onSubmit: (String, String) -> Unit
) {
    val context = LocalContext.current
    var url by remember(initialUrl) { mutableStateOf(initialUrl) }
    var name by remember { mutableStateOf("") }

    MyPlyrFormDialog(
        title = stringResource(R.string.add_link),
        confirmText = stringResource(R.string.add),
        confirmEnabled = url.trim().isNotEmpty(),
        onConfirm = { onSubmit(name.trim(), url.trim()) },
        onDismiss = onDismiss
    ) {
        MyPlyrTextField(
            value = url,
            onValueChange = { url = it },
            label = stringResource(R.string.url_hint),
            placeholder = "https://...",
            isLtrValue = true,
            leadingIconRes = R.drawable.ic_copy_link
        )
        MyPlyrTextField(
            value = name,
            onValueChange = { name = it },
            label = stringResource(R.string.name_hint),
            leadingIconRes = R.drawable.ic_video
        )
        OutlinedButton(
            onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clip = if (cm?.hasPrimaryClip() == true) cm.primaryClip else null
                if (clip != null && clip.itemCount > 0) {
                    val raw = clip.getItemAt(0)?.text?.toString()?.trim().orEmpty()
                    if (raw.isNotEmpty()) {
                        url = extractUrl(raw) ?: raw
                    }
                }
            },
            shape = CircleShape,
            modifier = Modifier.align(Alignment.End)
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_copy_link),
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.paste))
        }
    }
}

@Composable
private fun HomeEntryOptionsSheet(
    title: String,
    onDismiss: () -> Unit,
    onRestart: () -> Unit,
    onSummary: () -> Unit,
    onRename: () -> Unit,
    onKeepOnly: () -> Unit,
    onDelete: () -> Unit
) {
    HomeUxModalSheet(
        title = title.ifBlank { stringResource(R.string.home_more_options) },
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HomeUxSheetActionRow(
                label = stringResource(R.string.restart),
                iconRes = R.drawable.ic_restart,
                onClick = onRestart
            )
            HomeUxSheetActionRow(
                label = stringResource(R.string.summary_title),
                iconRes = R.drawable.ic_summary,
                onClick = onSummary
            )
            HomeUxSheetActionRow(
                label = stringResource(R.string.rename),
                iconRes = R.drawable.ic_copy,
                onClick = onRename
            )
            HomeUxSheetActionRow(
                label = stringResource(R.string.keep_only_this),
                iconRes = R.drawable.ic_star_filled,
                onClick = onKeepOnly,
                isDestructive = true
            )
            HomeUxSheetActionRow(
                label = stringResource(R.string.delete),
                iconRes = R.drawable.ic_delete,
                onClick = onDelete,
                isDestructive = true
            )
        }
    }
}

@Composable
private fun HomeRenameDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    MyPlyrFormDialog(
        title = stringResource(R.string.rename),
        confirmText = stringResource(R.string.save),
        confirmEnabled = name.trim().isNotEmpty(),
        onConfirm = { onConfirm(name.trim()) },
        onDismiss = onDismiss
    ) {
        MyPlyrTextField(
            value = name,
            onValueChange = { name = it },
            label = stringResource(R.string.name_hint)
        )
    }
}

// ---------------------------------------------------------------------------
// Unified Global Search UI Components (v7.24.0)
// ---------------------------------------------------------------------------

@Composable
private fun UnifiedSearchEntryBar(
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val hostView = LocalView.current
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .onFocusChanged { focused = it.isFocused }
            .cinemaFocusRing(focused = focused, shape = CircleShape, scaleOnFocus = 1.01f)
            .clip(CircleShape)
            .clickable(role = Role.Button) {
                UiPolish.performLightHaptic(hostView)
                onClick()
            },
        shape = CircleShape,
        color = colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            width = if (focused) 1.5.dp else 1.dp,
            color = if (focused) colorScheme.primary else colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_search),
                contentDescription = stringResource(R.string.unified_search_open_cd),
                tint = colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(R.string.unified_search_entry_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun UnifiedSearchActiveBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onClose: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val hostView = LocalView.current
    val focusRequester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
        } catch (_: Throwable) {
        }
    }

    val borderColor by animateColorAsState(
        targetValue = if (focused) colorScheme.primary else colorScheme.outlineVariant,
        animationSpec = tween(180),
        label = "unifiedSearchBorder"
    )
    val bgColor by animateColorAsState(
        targetValue = if (focused) {
            blendSurfaceColor(colorScheme.surfaceContainerHigh, colorScheme.primary, 0.08f)
        } else {
            colorScheme.surfaceContainerHigh
        },
        animationSpec = tween(180),
        label = "unifiedSearchBg"
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MyPlyrCircleIconButton(
            iconRes = R.drawable.ic_back,
            contentDescription = stringResource(R.string.unified_search_close_cd),
            onClick = onClose,
            size = 46.dp,
            iconSize = 19.dp
        )

        Surface(
            modifier = Modifier
                .weight(1f)
                .height(48.dp),
            shape = CircleShape,
            color = bgColor,
            border = BorderStroke(if (focused) 1.5.dp else 1.dp, borderColor)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_search),
                    contentDescription = stringResource(R.string.a11y_search_icon),
                    tint = if (focused) colorScheme.primary else colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.unified_search_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = colorScheme.onSurface,
                            textDirection = TextDirection.Content
                        ),
                        cursorBrush = SolidColor(colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .onFocusChanged { focused = it.isFocused }
                    )
                }
                if (query.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) {
                                UiPolish.performLightHaptic(hostView)
                                onQueryChange("")
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            modifier = Modifier.size(26.dp),
                            shape = CircleShape,
                            color = colorScheme.surfaceContainerHighest
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_close),
                                    contentDescription = stringResource(R.string.a11y_clear_search),
                                    tint = colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp)
                                )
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
private fun UnifiedRecentSearchesSection(
    recentSearches: List<String>,
    onRecentClick: (String) -> Unit,
    onClearRecent: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val hostView = LocalView.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MyPlyrSectionHeader(
            title = stringResource(R.string.unified_search_recent_header),
            iconRes = R.drawable.ic_history,
            trailingText = stringResource(R.string.unified_search_recent_clear),
            onTrailingClick = onClearRecent,
            showTrailingChevron = false
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            recentSearches.forEach { query ->
                var focused by remember { mutableStateOf(false) }
                Surface(
                    shape = CircleShape,
                    color = colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        if (focused) 1.5.dp else 1.dp,
                        if (focused) colorScheme.primary else colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .onFocusChanged { focused = it.isFocused }
                        .cinemaFocusRing(focused = focused, shape = CircleShape, scaleOnFocus = 1.03f)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) {
                            UiPolish.performLightHaptic(hostView)
                            onRecentClick(query)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_history),
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = query,
                            style = MaterialTheme.typography.labelMedium.copy(
                                textDirection = TextDirection.Content
                            ),
                            color = colorScheme.onSurface,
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
private fun UnifiedSearchFilterRow(
    selected: UnifiedSearchEngine.SearchSource,
    counts: Map<UnifiedSearchEngine.SearchSource, Int>,
    onSelect: (UnifiedSearchEngine.SearchSource) -> Unit
) {
    val sources = UnifiedSearchEngine.SearchSource.values()
    val items = sources.map { src ->
        val baseLabel = stringResource(unifiedSourceLabelRes(src))
        val count = counts[src] ?: 0
        val chipLabel = bidiLtr(stringResource(R.string.unified_search_filter_count_fmt, baseLabel, count))
        src to chipLabel
    }
    val icons = mapOf(
        UnifiedSearchEngine.SearchSource.ALL to R.drawable.ic_search,
        UnifiedSearchEngine.SearchSource.LINKS to R.drawable.ic_video,
        UnifiedSearchEngine.SearchSource.IPTV to R.drawable.ic_tv,
        UnifiedSearchEngine.SearchSource.STREMIO to R.drawable.ic_stremio,
        UnifiedSearchEngine.SearchSource.HISTORY to R.drawable.ic_history,
        UnifiedSearchEngine.SearchSource.DOWNLOADS to R.drawable.ic_download
    )
    MyPlyrFilterChipRow(
        items = items,
        selected = selected,
        onSelect = onSelect,
        contentPadding = PaddingValues(0.dp),
        leadingIcons = icons
    )
}

private data class UnifiedSourceStyle(
    val accent: Color,
    val containerColor: Color,
    val contentColor: Color,
    @DrawableRes val iconRes: Int,
    val labelRes: Int
)

@Composable
private fun unifiedSourceStyle(source: UnifiedSearchEngine.SearchSource): UnifiedSourceStyle {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    return when (source) {
        UnifiedSearchEngine.SearchSource.LINKS -> UnifiedSourceStyle(
            accent = colorScheme.primary,
            containerColor = colorScheme.primaryContainer,
            contentColor = colorScheme.onPrimaryContainer,
            iconRes = R.drawable.ic_video,
            labelRes = R.string.unified_search_badge_links
        )
        UnifiedSearchEngine.SearchSource.IPTV -> UnifiedSourceStyle(
            accent = extras.info,
            containerColor = extras.infoContainer,
            contentColor = extras.info,
            iconRes = R.drawable.ic_tv,
            labelRes = R.string.unified_search_badge_iptv
        )
        UnifiedSearchEngine.SearchSource.STREMIO -> UnifiedSourceStyle(
            accent = extras.seriesAccent,
            containerColor = colorScheme.secondaryContainer,
            contentColor = colorScheme.onSecondaryContainer,
            iconRes = R.drawable.ic_stremio,
            labelRes = R.string.unified_search_badge_stremio
        )
        UnifiedSearchEngine.SearchSource.HISTORY -> UnifiedSourceStyle(
            accent = extras.warning,
            containerColor = extras.warningContainer,
            contentColor = extras.warning,
            iconRes = R.drawable.ic_history,
            labelRes = R.string.unified_search_badge_history
        )
        UnifiedSearchEngine.SearchSource.DOWNLOADS -> UnifiedSourceStyle(
            accent = extras.success,
            containerColor = extras.successContainer,
            contentColor = extras.success,
            iconRes = R.drawable.ic_download,
            labelRes = R.string.unified_search_badge_downloads
        )
        UnifiedSearchEngine.SearchSource.ALL -> UnifiedSourceStyle(
            accent = colorScheme.primary,
            containerColor = colorScheme.primaryContainer,
            contentColor = colorScheme.onPrimaryContainer,
            iconRes = R.drawable.ic_search,
            labelRes = R.string.unified_search_filter_all
        )
    }
}

private fun unifiedSourceLabelRes(source: UnifiedSearchEngine.SearchSource): Int = when (source) {
    UnifiedSearchEngine.SearchSource.ALL -> R.string.unified_search_filter_all
    UnifiedSearchEngine.SearchSource.LINKS -> R.string.unified_search_filter_links
    UnifiedSearchEngine.SearchSource.IPTV -> R.string.unified_search_filter_iptv
    UnifiedSearchEngine.SearchSource.STREMIO -> R.string.unified_search_filter_stremio
    UnifiedSearchEngine.SearchSource.HISTORY -> R.string.unified_search_filter_history
    UnifiedSearchEngine.SearchSource.DOWNLOADS -> R.string.unified_search_filter_downloads
}

private fun unifiedResultPlaceholderRes(result: UnifiedSearchEngine.SearchResult): Int {
    return when (result.source) {
        UnifiedSearchEngine.SearchSource.IPTV -> when {
            "series".equals(result.iptvType, ignoreCase = true) -> R.drawable.ic_series
            "vod".equals(result.iptvType, ignoreCase = true) -> R.drawable.ic_movie
            else -> R.drawable.ic_tv
        }
        UnifiedSearchEngine.SearchSource.STREMIO ->
            if ("series".equals(result.stremioMetaType, ignoreCase = true)) R.drawable.ic_series else R.drawable.ic_movie
        UnifiedSearchEngine.SearchSource.DOWNLOADS -> R.drawable.ic_download
        UnifiedSearchEngine.SearchSource.HISTORY -> R.drawable.ic_history
        else -> R.drawable.ic_video
    }
}

@Composable
private fun UnifiedSearchResultCard(
    result: UnifiedSearchEngine.SearchResult,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val style = unifiedSourceStyle(result.source)
    val sourceLabel = stringResource(style.labelRes)
    val posterFallback = when {
        result.posterUrl.isNotBlank() -> null
        result.source == UnifiedSearchEngine.SearchSource.STREMIO -> result.title
        result.source == UnifiedSearchEngine.SearchSource.IPTV && "series".equals(result.iptvType, ignoreCase = true) -> result.title
        result.seriesName.isNotBlank() -> result.seriesName
        else -> null
    }

    MyPlyrMediaListCard(
        title = result.title,
        subtitle = result.subtitle.takeIf { it.isNotBlank() }?.let { bidiLtr(it) },
        progressFraction = (result.progressPct / 100f).takeIf { result.progressPct > 0 },
        accentStripeColor = style.accent,
        onClick = onClick,
        modifier = modifier,
        leadingContent = {
            Surface(
                modifier = Modifier.size(width = 48.dp, height = 64.dp),
                shape = RoundedCornerShape(12.dp),
                color = colorScheme.surfaceContainerHigh
            ) {
                MyPlyrPosterImage(
                    imageUrl = result.posterUrl.ifBlank { null },
                    seriesTitleFallback = posterFallback,
                    contentDescription = result.title,
                    placeholderRes = unifiedResultPlaceholderRes(result),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        },
        badgesContent = {
            MyPlyrBadgePill(
                text = sourceLabel,
                containerColor = style.containerColor,
                contentColor = style.contentColor,
                iconRes = style.iconRes
            )
            if (result.badge.isNotBlank() && !result.badge.equals(sourceLabel, ignoreCase = true)) {
                MyPlyrBadgePill(
                    text = bidiLtr(result.badge),
                    containerColor = colorScheme.surfaceContainerHighest,
                    contentColor = colorScheme.onSurfaceVariant
                )
            }
            if (result.progressPct in 1..99) {
                MyPlyrBadgePill(
                    text = bidiLtr("${result.progressPct}%"),
                    containerColor = colorScheme.primaryContainer,
                    contentColor = colorScheme.onPrimaryContainer
                )
            }
        },
        trailingContent = {
            MyPlyrCircleIconButton(
                iconRes = R.drawable.ic_play,
                contentDescription = stringResource(R.string.a11y_play),
                onClick = onClick,
                size = 38.dp,
                iconSize = 16.dp,
                containerColor = style.containerColor,
                iconTint = style.contentColor
            )
        }
    )
}
