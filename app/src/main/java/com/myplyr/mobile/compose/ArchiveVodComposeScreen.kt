package com.myplyr.mobile.compose

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.myplyr.mobile.ArchiveVod
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.UiPolish
import kotlinx.coroutines.launch

/**
 * v7.23.1 — شاشة أفلام ومسلسلات مجانية من أرشيف الإنترنت.
 *
 * الكتالوج يعتمد بحث Archive.org (mediatype:movies) ويعرض البوسترات من
 * services/img، والضغط على عنصر يحلّ ملف MP4 ويعرضه في المشغّل مباشرة.
 */
data class ArchiveVodUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val presetId: String = "series_ar",
    val query: String = "",
    val items: List<ArchiveVod.Item> = emptyList(),
    val presets: List<ArchiveVod.Preset> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val statusText: String = "",
    val canLoadMore: Boolean = false
)

interface ArchiveVodActions {
    fun onBack()
    fun onQueryChange(query: String)
    fun onSubmitSearch()
    fun onSelectPreset(presetId: String)
    fun onLoadMore()
    fun onOpen(item: ArchiveVod.Item)
}

class ArchiveVodComposeController internal constructor(
    private val uiState: MutableState<ArchiveVodUiState>
) {
    fun updateState(newState: ArchiveVodUiState) {
        uiState.value = newState
    }
}

object ArchiveVodComposeHost {

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: ArchiveVodUiState,
        actions: ArchiveVodActions
    ): ArchiveVodComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                ArchiveVodComposeScreen(state = state, actions = actions)
            }
        }
        return ArchiveVodComposeController(uiState)
    }

    @JvmStatic
    fun buildState(
        context: Context,
        themeId: String,
        presetId: String,
        query: String,
        items: List<ArchiveVod.Item>?,
        loading: Boolean,
        loadingMore: Boolean,
        statusText: String?,
        canLoadMore: Boolean
    ): ArchiveVodUiState = ArchiveVodUiState(
        themeId = MyPlyrComposeThemeDefaults.normalizeThemeId(themeId),
        presetId = presetId,
        query = query,
        items = items.orEmpty(),
        presets = ArchiveVod.presets(),
        loading = loading,
        loadingMore = loadingMore,
        statusText = statusText.orEmpty(),
        canLoadMore = canLoadMore
    )
}

@Composable
private fun ArchiveVodComposeScreen(
    state: ArchiveVodUiState,
    actions: ArchiveVodActions
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val showScrollTop by remember {
        derivedStateOf { gridState.firstVisibleItemIndex >= 6 }
    }

    MyPlyrCinemaScreenBackground(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                MyPlyrTopBar(
                    title = stringResource(R.string.archive_vod_title),
                    subtitle = stringResource(R.string.archive_vod_subtitle),
                    onBack = actions::onBack,
                    isGlass = true,
                    showBottomDivider = true
                )

                MyPlyrSearchBar(
                    query = state.query,
                    onQueryChange = actions::onQueryChange,
                    placeholder = stringResource(R.string.archive_vod_search_hint),
                    onSearchAction = actions::onSubmitSearch,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                )

                if (state.presets.isNotEmpty()) {
                    MyPlyrFilterChipRow(
                        items = state.presets.map { it.id to it.label },
                        selected = state.presetId,
                        onSelect = actions::onSelectPreset,
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                }

                if (state.loading || state.loadingMore) {
                    MyPlyrProgressBar(
                        progress = if (state.loading) 0.45f else 0.75f,
                        height = 3.dp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (state.statusText.isNotBlank()) {
                    Text(
                        text = state.statusText,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }

                when {
                    state.loading && state.items.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            MyPlyrShimmerPosterRow(itemCount = 2, cardWidth = 170.dp, aspectRatio = 16f / 10f)
                            MyPlyrShimmerPosterRow(itemCount = 2, cardWidth = 170.dp, aspectRatio = 16f / 10f)
                        }
                    }

                    state.items.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .imePadding()
                                .padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            MyPlyrEmptyStateCard(
                                iconRes = R.drawable.ic_movie,
                                title = stringResource(R.string.archive_vod_empty_headline),
                                subtitle = stringResource(R.string.archive_vod_empty_hint),
                                primaryLabel = stringResource(R.string.archive_vod_retry),
                                onPrimaryClick = actions::onSubmitSearch
                            )
                        }
                    }

                    else -> {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Adaptive(minSize = 162.dp),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .imePadding(),
                            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 36.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            gridItems(state.items, key = { it.id }) { item ->
                                ArchiveVodCard(item = item, onClick = { actions.onOpen(item) })
                            }
                            if (state.canLoadMore) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "archive_load_more") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 8.dp),
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        OutlinedButton(
                                            onClick = actions::onLoadMore,
                                            enabled = !state.loadingMore,
                                            shape = CircleShape
                                        ) {
                                            if (state.loadingMore) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp
                                                )
                                            } else {
                                                Text(stringResource(R.string.archive_vod_more))
                                            }
                                        }
                                    }
                                }
                            }
                            item(span = { GridItemSpan(maxLineSpan) }, key = "archive_nav_pad") {
                                Spacer(modifier = Modifier.navigationBarsPadding())
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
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
                            scope.launch { gridState.animateScrollToItem(0) }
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

@Composable
private fun ArchiveVodCard(item: ArchiveVod.Item, onClick: () -> Unit) {
    val sub = item.subtitle()
    MyPlyrPosterCard(
        title = item.title,
        subtitle = if (sub.isNotBlank()) bidiLtr(sub) else null,
        imageUrl = item.poster,
        seriesTitleFallback = item.title,
        aspectRatio = 16f / 10f,
        placeholderRes = R.drawable.ic_movie,
        overlayTitle = true,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    )
}
