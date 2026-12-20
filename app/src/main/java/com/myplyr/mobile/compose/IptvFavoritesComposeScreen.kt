package com.myplyr.mobile.compose

import android.content.Context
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.myplyr.mobile.HistoryStore
import com.myplyr.mobile.IptvFavoriteAdapter
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.UiPolish
import org.json.JSONObject

data class IptvFavoriteItemUi(
    val json: JSONObject,
    val name: String,
    val type: String,
    val coverUrl: String,
    val timeAgo: String,
    val watchPercent: Int
)

data class IptvFavoritesUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val subtitle: String = "",
    val query: String = "",
    val filter: Int = 0, // 0=All, 1=Live, 2=Movies, 3=Series
    val sortMode: Int = 0, // 0=Newest, 1=Name, 2=Type
    val allFavoritesCount: Int = 0,
    val items: List<IptvFavoriteItemUi> = emptyList(),
    val isResolvingUrl: Boolean = false
)

interface IptvFavoritesActions {
    fun onBack()
    fun onQueryChange(query: String)
    fun onFilterChange(filter: Int)
    fun onCycleSort()
    fun onFavoriteClick(item: JSONObject)
    fun onCopyLink(item: JSONObject)
    fun onDeleteFavorite(item: JSONObject)
    fun onDeleteAllFiltered()
    fun onUndoDeleted(item: JSONObject)
}

class IptvFavoritesComposeController internal constructor(
    private val uiState: MutableState<IptvFavoritesUiState>,
    private val undoEvent: MutableState<Pair<Int, JSONObject>?>
) {
    private var seq = 0

    fun updateState(newState: IptvFavoritesUiState) {
        uiState.value = newState
    }

    fun showUndoSnackbar(deletedItem: JSONObject) {
        seq++
        undoEvent.value = seq to deletedItem
    }
}

object IptvFavoritesComposeHost {

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: IptvFavoritesUiState,
        actions: IptvFavoritesActions
    ): IptvFavoritesComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        val undoEvent = mutableStateOf<Pair<Int, JSONObject>?>(null)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                IptvFavoritesComposeScreen(
                    state = state,
                    actions = actions,
                    undoEvent = undoEvent.value,
                    onConsumeUndo = { undoEvent.value = null }
                )
            }
        }
        return IptvFavoritesComposeController(uiState, undoEvent)
    }

    @JvmStatic
    fun buildState(
        context: Context,
        themeId: String,
        subName: String?,
        query: String,
        filter: Int,
        sortMode: Int,
        allFavoritesCount: Int,
        filteredFavorites: @JvmSuppressWildcards List<JSONObject?>,
        isResolvingUrl: Boolean
    ): IptvFavoritesUiState {
        val historyCache = HistoryStore.getInstance(context).all
        val items = filteredFavorites.mapNotNull { item ->
            if (item == null) return@mapNotNull null
            val type = IptvFavoriteAdapter.getItemType(item)
            IptvFavoriteItemUi(
                json = item,
                name = item.optString("name", ""),
                type = type,
                coverUrl = item.optString("cover", "").trim(),
                timeAgo = IptvFavoriteAdapter.formatRelativeTime(context, item.optLong("ts", 0L)),
                watchPercent = IptvFavoriteAdapter.getWatchPercent(context, item, historyCache)
            )
        }

        val countSub = context.getString(R.string.iptv_items_count, items.size)
        val trimmedSub = subName?.trim().orEmpty()
        val subtitle = if (trimmedSub.isNotEmpty()) "$trimmedSub · $countSub" else countSub

        return IptvFavoritesUiState(
            themeId = MyPlyrComposeThemeDefaults.normalizeThemeId(themeId),
            subtitle = subtitle,
            query = query,
            filter = filter,
            sortMode = sortMode,
            allFavoritesCount = allFavoritesCount,
            items = items,
            isResolvingUrl = isResolvingUrl
        )
    }
}

@Composable
private fun IptvFavoritesComposeScreen(
    state: IptvFavoritesUiState,
    actions: IptvFavoritesActions,
    undoEvent: Pair<Int, JSONObject>?,
    onConsumeUndo: () -> Unit
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val snackbarHostState = remember { SnackbarHostState() }

    val deletedMsg = stringResource(R.string.fav_deleted)
    val undoLabel = stringResource(R.string.fav_undo)

    LaunchedEffect(undoEvent?.first) {
        val ev = undoEvent ?: return@LaunchedEffect
        val res = snackbarHostState.showSnackbar(
            message = deletedMsg,
            actionLabel = undoLabel,
            duration = SnackbarDuration.Short
        )
        if (res == SnackbarResult.ActionPerformed) {
            actions.onUndoDeleted(ev.second)
        }
        onConsumeUndo()
    }

    var menuItem by remember { mutableStateOf<IptvFavoriteItemUi?>(null) }
    var deleteItem by remember { mutableStateOf<IptvFavoriteItemUi?>(null) }
    var showDeleteAllConfirm by remember { mutableStateOf(false) }

    val sortLabel = stringResource(
        when (state.sortMode) {
            1 -> R.string.fav_sort_name
            2 -> R.string.fav_sort_type
            else -> R.string.fav_sort_newest
        }
    )

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.navigationBarsPadding()
            )
        }
    ) { innerPadding ->
        MyPlyrCinemaScreenBackground(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .displayCutoutPadding()
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    MyPlyrTopBar(
                        title = stringResource(R.string.iptv_favorites_title),
                        subtitle = state.subtitle,
                        onBack = actions::onBack,
                        isGlass = true,
                        showBottomDivider = true,
                        actions = {
                            MyPlyrCircleIconButton(
                                iconRes = R.drawable.ic_sort,
                                contentDescription = sortLabel,
                                onClick = actions::onCycleSort
                            )
                            if (state.items.isNotEmpty()) {
                                MyPlyrCircleIconButton(
                                    iconRes = R.drawable.ic_delete,
                                    contentDescription = stringResource(R.string.fav_menu_delete_all),
                                    onClick = { showDeleteAllConfirm = true },
                                    iconTint = MyPlyrThemeExtras.colors.danger
                                )
                            }
                        }
                    )

                    MyPlyrSearchBar(
                        query = state.query,
                        onQueryChange = actions::onQueryChange,
                        placeholder = stringResource(R.string.fav_search_hint),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                    )

                    MyPlyrSegmentedTabs(
                        items = listOf(
                            0 to stringResource(R.string.fav_filter_all),
                            1 to stringResource(R.string.fav_filter_live),
                            2 to stringResource(R.string.fav_filter_movies),
                            3 to stringResource(R.string.fav_filter_series)
                        ),
                        selected = state.filter,
                        onSelect = actions::onFilterChange,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )

                    // Active Sort Indicator Pill (tappable to cycle sort cleanly)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, colorScheme.outlineVariant),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    UiPolish.performLightHaptic(hostView)
                                    actions.onCycleSort()
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_sort),
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = stringResource(R.string.iptv_fav_sort_label, sortLabel),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (state.items.isNotEmpty()) {
                            Text(
                                text = bidiLtr("${state.items.size}"),
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = colorScheme.primary
                            )
                        }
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
                            MyPlyrEmptyStateCard(
                                iconRes = R.drawable.ic_star_outline,
                                title = stringResource(
                                    if (state.allFavoritesCount == 0) R.string.iptv_favorites_empty else R.string.iptv_no_items
                                ),
                                subtitle = ""
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .widthIn(max = 840.dp)
                                .align(Alignment.CenterHorizontally)
                                .imePadding(),
                            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(
                                items = state.items,
                                key = { idx, item -> "fav_${item.name}_${item.type}_$idx" }
                            ) { _, itemUi ->
                                FavoriteItemCard(
                                    item = itemUi,
                                    onClick = { actions.onFavoriteClick(itemUi.json) },
                                    onOpenMenu = { menuItem = itemUi }
                                )
                            }
                            item(key = "nav_spacer") {
                                Spacer(modifier = Modifier.navigationBarsPadding())
                            }
                        }
                    }
                }

                // Blocking Direct URL Resolving Overlay
                AnimatedVisibility(
                    visible = state.isResolvingUrl,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.matchParentSize()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MyPlyrThemeExtras.colors.glassElevated,
                            border = BorderStroke(1.dp, MyPlyrThemeExtras.colors.glassStroke),
                            shadowElevation = 10.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                CircularProgressIndicator(color = colorScheme.primary, modifier = Modifier.size(24.dp))
                                Text(
                                    text = stringResource(R.string.fav_resolving),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val mTarget = menuItem
    if (mTarget != null) {
        val extras = MyPlyrThemeExtras.colors
        Dialog(
            onDismissRequest = { menuItem = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.48f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { menuItem = null }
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
                        title = mTarget.name,
                        subtitle = mTarget.timeAgo.takeIf { it.isNotEmpty() },
                        onClose = { menuItem = null }
                    ) {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FavSheetActionRow(
                                iconRes = R.drawable.ic_play,
                                label = stringResource(R.string.fav_menu_play),
                                accent = colorScheme.primary,
                                onClick = {
                                    menuItem = null
                                    actions.onFavoriteClick(mTarget.json)
                                }
                            )
                            FavSheetActionRow(
                                iconRes = R.drawable.ic_copy_link,
                                label = stringResource(R.string.fav_menu_copy),
                                accent = extras.info,
                                onClick = {
                                    menuItem = null
                                    actions.onCopyLink(mTarget.json)
                                }
                            )
                            FavSheetActionRow(
                                iconRes = R.drawable.ic_delete,
                                label = stringResource(R.string.fav_menu_delete),
                                accent = extras.danger,
                                destructive = true,
                                onClick = {
                                    menuItem = null
                                    deleteItem = mTarget
                                }
                            )
                            FavSheetActionRow(
                                iconRes = R.drawable.ic_delete,
                                label = stringResource(R.string.fav_menu_delete_all),
                                accent = extras.danger,
                                destructive = true,
                                onClick = {
                                    menuItem = null
                                    showDeleteAllConfirm = true
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    val dTarget = deleteItem
    if (dTarget != null) {
        MyPlyrConfirmDialog(
            title = dTarget.name,
            message = stringResource(R.string.iptv_fav_delete_confirm),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            isDestructive = true,
            onConfirm = {
                deleteItem = null
                actions.onDeleteFavorite(dTarget.json)
            },
            onDismiss = { deleteItem = null }
        )
    }

    if (showDeleteAllConfirm) {
        MyPlyrConfirmDialog(
            title = stringResource(R.string.fav_menu_delete_all),
            message = stringResource(R.string.fav_delete_all_confirm),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            isDestructive = true,
            onConfirm = {
                showDeleteAllConfirm = false
                actions.onDeleteAllFiltered()
            },
            onDismiss = { showDeleteAllConfirm = false }
        )
    }
}

@Composable
private fun FavSheetActionRow(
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

@Composable
private fun FavoriteItemCard(
    item: IptvFavoriteItemUi,
    onClick: () -> Unit,
    onOpenMenu: () -> Unit
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    val isLive = item.type == "live"
    val isSeries = item.type == "series"
    val (badgeTextRes, badgeFg, placeholderRes) = when (item.type) {
        "series" -> Triple(R.string.fav_type_series, extras.seriesAccent, R.drawable.ic_series)
        "movie" -> Triple(R.string.fav_type_movie, extras.movieAccent, R.drawable.ic_movie)
        "episode" -> Triple(R.string.fav_type_episode, extras.episodeAccent, R.drawable.ic_movie)
        else -> Triple(R.string.fav_type_live, extras.liveBadgeText, R.drawable.ic_live)
    }

    MyPlyrMediaListCard(
        title = item.name,
        metaLine = item.timeAgo.takeIf { it.isNotEmpty() },
        accentStripeColor = badgeFg,
        progressFraction = if (item.watchPercent in 1..99) item.watchPercent / 100f else null,
        onClick = onClick,
        onLongClick = onOpenMenu,
        leadingContent = {
            Surface(
                shape = RoundedCornerShape(if (isLive) 14.dp else 12.dp),
                color = colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = if (isLive) Modifier.size(54.dp) else Modifier.width(52.dp).height(76.dp)
            ) {
                MyPlyrPosterImage(
                    imageUrl = item.coverUrl,
                    seriesTitleFallback = item.name,
                    contentDescription = item.name,
                    placeholderRes = placeholderRes,
                    contentScale = if (isLive) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (isLive) Modifier.padding(6.dp) else Modifier)
                )
            }
        },
        badgesContent = {
            MyPlyrBadgePill(
                text = stringResource(badgeTextRes),
                containerColor = if (isLive) extras.liveBadgeBg else badgeFg.copy(alpha = 0.14f),
                contentColor = badgeFg
            )
            if (item.watchPercent > 0) {
                MyPlyrBadgePill(
                    text = bidiLtr("${item.watchPercent}%"),
                    containerColor = colorScheme.primary.copy(alpha = 0.14f),
                    contentColor = colorScheme.primary
                )
            }
        },
        trailingContent = {
            Surface(
                shape = CircleShape,
                color = colorScheme.primary.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(if (isSeries) R.drawable.ic_chevron_end else R.drawable.ic_play),
                        contentDescription = stringResource(R.string.fav_menu_play),
                        tint = colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, colorScheme.outlineVariant),
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable {
                        UiPolish.performLightHaptic(hostView)
                        onOpenMenu()
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.iptv_fav_menu_title),
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    )
}
