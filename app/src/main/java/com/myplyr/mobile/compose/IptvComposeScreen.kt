package com.myplyr.mobile.compose

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.myplyr.mobile.ArabicContent
import com.myplyr.mobile.DownloadStore
import com.myplyr.mobile.HistoryStore
import com.myplyr.mobile.IptvStore
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.UiPolish
import org.json.JSONObject

data class IptvSubscriptionUi(
    val json: JSONObject,
    val id: Long,
    val name: String,
    val isM3u: Boolean,
    val subtitle: String,
    val expiryBadge: String,
    val isExpired: Boolean,
    val isExpiringSoon: Boolean,
    val connectionsBadge: String,
    val activeCons: Int = 0,
    val maxCons: Int = 0,
    val serverHost: String = ""
)

data class IptvHubUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val isArabicEdition: Boolean = ArabicContent.enabled(),
    val subtitle: String = "",
    val favoritesSummary: String = "",
    val historySummary: String = "",
    val downloadsSummary: String = "",
    val subscriptions: List<IptvSubscriptionUi> = emptyList(),
    val progressMessage: String? = null,
    val expiredCleanupCandidates: List<JSONObject>? = null
)

interface IptvHubActions {
    fun onBack()
    fun onToggleTunnel()
    fun onOpenEpg()
    fun onCleanExpired()
    fun onCancelProgress()
    fun onConfirmDeleteExpired(candidates: @JvmSuppressWildcards List<JSONObject>)
    fun onDismissExpiredDialog()
    fun onOpenFavorites()
    fun onOpenHistory()
    fun onOpenDownloads()
    fun onOpenSubscription(subscription: JSONObject)
    fun onDeleteSubscription(subscription: JSONObject)
    fun onPrepCatalog(subscription: JSONObject)
    fun onDiagnoseMirrors(subscription: JSONObject)
    fun onAddXtream(name: String, server: String, username: String, password: String, isPreset: Boolean)
    fun onAddM3u(name: String, url: String, epgUrl: String)
    fun onUpdateM3uEpg(subscription: JSONObject, epgUrl: String)
    fun onOpenFreeSources()
}

class IptvComposeController internal constructor(
    private val uiState: MutableState<IptvHubUiState>
) {
    fun updateState(newState: IptvHubUiState) {
        uiState.value = newState
    }
}

object IptvComposeHost {

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: IptvHubUiState,
        actions: IptvHubActions
    ): IptvComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                IptvHubComposeScreen(state = state, actions = actions)
            }
        }
        return IptvComposeController(uiState)
    }

    @JvmStatic
    fun buildState(
        context: Context,
        themeId: String,
        store: IptvStore,
        progressMessage: String?,
        expiredCleanupCandidates: @JvmSuppressWildcards List<JSONObject>?
    ): IptvHubUiState {
        val rawSubs = store.all.orEmpty()
        val nowMs = System.currentTimeMillis()
        val subs = rawSubs.mapNotNull { sub ->
            if (sub == null) return@mapNotNull null
            val type = sub.optString("type", IptvStore.TYPE_XTREAM)
            val isM3u = IptvStore.TYPE_M3U.equals(type, ignoreCase = true)
            val server = sub.optString("server", "")
            val username = sub.optString("username", "")
            val url = sub.optString("url", "")
            val displayName = sub.optString("name", "").trim().ifEmpty {
                if (server.isNotBlank()) IptvStore.normalizeServerName(server) else "IPTV"
            }
            val subLine = if (isM3u) {
                url
            } else {
                server + if (username.isEmpty()) "" else " ($username)"
            }
            val expSec = sub.optLong("exp_date", 0L)
            val status = sub.optString("sub_status", "")
            val activeCons = sub.optInt("active_cons", 0)
            val maxCons = sub.optInt("max_connections", 0)
            val serverHost = if (isM3u) {
                url
            } else {
                server.trim().ifEmpty { IptvStore.normalizeServerName(server) }
            }
            IptvSubscriptionUi(
                json = sub,
                id = sub.optLong("id", -1L),
                name = displayName,
                isM3u = isM3u,
                subtitle = subLine,
                expiryBadge = if (isM3u) "" else IptvStore.formatExpiryBadge(expSec, status, nowMs),
                isExpired = !isM3u && IptvStore.isSubscriptionExpired(expSec, status, nowMs),
                isExpiringSoon = !isM3u && IptvStore.isSubscriptionExpiringSoon(expSec, nowMs),
                connectionsBadge = if (isM3u) "" else IptvStore.formatConnectionsBadge(activeCons, maxCons),
                activeCons = activeCons.coerceAtLeast(0),
                maxCons = maxCons.coerceAtLeast(0),
                serverHost = serverHost
            )
        }

        val subtitle = if (ArabicContent.enabled()) {
            context.getString(R.string.iptv_arabic_edition_subtitle)
        } else {
            context.getString(R.string.iptv_subscriptions_count, subs.size)
        }

        val favCount = store.favorites.size
        val histCount = HistoryStore.getInstance(context).all.size
        val dlCount = DownloadStore.getInstance(context).all.size

        return IptvHubUiState(
            themeId = MyPlyrComposeThemeDefaults.normalizeThemeId(themeId),
            isArabicEdition = ArabicContent.enabled(),
            subtitle = subtitle,
            favoritesSummary = context.getString(R.string.iptv_favorites_count, favCount),
            historySummary = context.getString(R.string.history_count, histCount),
            downloadsSummary = context.getString(R.string.downloads_count, dlCount),
            subscriptions = subs,
            progressMessage = progressMessage,
            expiredCleanupCandidates = expiredCleanupCandidates
        )
    }
}

@Composable
private fun IptvHubComposeScreen(
    state: IptvHubUiState,
    actions: IptvHubActions
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    var showAddDialog by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<IptvSubscriptionUi?>(null) }
    var optionsCandidate by remember { mutableStateOf<IptvSubscriptionUi?>(null) }

    MyPlyrCinemaScreenBackground(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .displayCutoutPadding()
            ) {
                MyPlyrTopBar(
                    title = stringResource(R.string.iptv_title),
                    subtitle = state.subtitle,
                    onBack = actions::onBack,
                    isGlass = true,
                    showBottomDivider = true,
                    actions = {
                        MyPlyrCircleIconButton(
                            iconRes = R.drawable.ic_vpn,
                            contentDescription = stringResource(R.string.tunnel_toggle),
                            onClick = actions::onToggleTunnel
                        )
                        if (!state.isArabicEdition && state.subscriptions.isNotEmpty()) {
                            MyPlyrCircleIconButton(
                                iconRes = R.drawable.ic_delete,
                                contentDescription = stringResource(R.string.iptv_clean_expired_menu),
                                onClick = actions::onCleanExpired,
                                iconTint = extras.danger
                            )
                        }
                    }
                )

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .widthIn(max = 840.dp)
                        .align(Alignment.CenterHorizontally),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 10.dp,
                        bottom = if (state.isArabicEdition) 28.dp else 96.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "quick_tools_header") {
                        MyPlyrSectionHeader(
                            title = stringResource(R.string.iptv_quick_tools_title),
                            iconRes = R.drawable.ic_home,
                            showTrailingChevron = false
                        )
                    }

                    // Bento Quick-Tools Grid: Favorites & Live EPG
                    item(key = "hub_bento_primary") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HubBentoTile(
                                iconRes = R.drawable.ic_star_filled,
                                title = stringResource(R.string.iptv_favorites),
                                subtitle = state.favoritesSummary,
                                accentColor = colorScheme.primary,
                                highlighted = true,
                                onClick = actions::onOpenFavorites,
                                modifier = Modifier.weight(1f)
                            )
                            HubBentoTile(
                                iconRes = R.drawable.ic_live,
                                title = stringResource(R.string.settings_epg_title),
                                subtitle = stringResource(R.string.iptv_epg_card_subtitle),
                                accentColor = extras.info,
                                highlighted = false,
                                onClick = actions::onOpenEpg,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Bento Quick-Tools Row 2: History & Downloads
                    item(key = "hub_bento_secondary") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HubBentoTile(
                                iconRes = R.drawable.ic_history,
                                title = stringResource(R.string.history),
                                subtitle = state.historySummary,
                                accentColor = extras.episodeAccent,
                                highlighted = false,
                                onClick = actions::onOpenHistory,
                                modifier = Modifier.weight(1f)
                            )
                            HubBentoTile(
                                iconRes = R.drawable.ic_download,
                                title = stringResource(R.string.downloads),
                                subtitle = state.downloadsSummary,
                                accentColor = extras.gold,
                                highlighted = false,
                                onClick = actions::onOpenDownloads,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Free TV & Archive VOD Gateway Card
                    item(key = "hub_free_sources_banner") {
                        MyPlyrMediaListCard(
                            title = stringResource(R.string.free_sources_title),
                            subtitle = stringResource(R.string.iptv_free_sources_card_subtitle),
                            accentStripeColor = extras.success,
                            onClick = actions::onOpenFreeSources,
                            leadingContent = {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = extras.successContainer,
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_free_tv),
                                            contentDescription = null,
                                            tint = extras.success,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            },
                            trailingContent = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_chevron_end),
                                    contentDescription = null,
                                    tint = colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        )
                    }

                    // Servers & Subscriptions Section (distinct from TopBar title)
                    item(key = "subs_header") {
                        MyPlyrSectionHeader(
                            title = stringResource(R.string.iptv_servers_section_title),
                            iconRes = R.drawable.ic_tv,
                            trailingText = if (state.subscriptions.isEmpty()) null else bidiLtr("${state.subscriptions.size}"),
                            showTrailingChevron = false,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }

                    if (state.subscriptions.isEmpty()) {
                        item(key = "subs_empty") {
                            MyPlyrEmptyStateCard(
                                iconRes = R.drawable.ic_iptv_empty,
                                title = stringResource(R.string.iptv_empty_hint),
                                subtitle = "",
                                primaryLabel = if (!state.isArabicEdition) stringResource(R.string.iptv_add_title) else null,
                                onPrimaryClick = if (!state.isArabicEdition) { { showAddDialog = true } } else null
                            )
                        }
                    } else {
                        items(
                            items = state.subscriptions,
                            key = { "sub_${it.id}_${it.name}" }
                        ) { subUi ->
                            IptvSubscriptionCard(
                                item = subUi,
                                isArabicEdition = state.isArabicEdition,
                                onClick = { actions.onOpenSubscription(subUi.json) },
                                onOpenOptions = {
                                    if (!state.isArabicEdition || subUi.isM3u) {
                                        optionsCandidate = subUi
                                    }
                                }
                            )
                        }
                    }

                    item(key = "nav_pad") {
                        Spacer(modifier = Modifier.navigationBarsPadding())
                    }
                }
            }

            if (!state.isArabicEdition) {
                FloatingActionButton(
                    onClick = {
                        UiPolish.performLightHaptic(hostView)
                        showAddDialog = true
                    },
                    containerColor = colorScheme.primary,
                    contentColor = contrastForegroundFor(colorScheme.primary),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .displayCutoutPadding()
                        .navigationBarsPadding()
                        .padding(18.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = stringResource(R.string.iptv_add_title),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }

    // Add Subscription Dialog (Full flavor)
    if (showAddDialog) {
        AddIptvSubscriptionDialog(
            onDismiss = { showAddDialog = false },
            onSubmitXtream = { name, server, user, pass, preset ->
                showAddDialog = false
                actions.onAddXtream(name, server, user, pass, preset)
            },
            onSubmitM3u = { name, url, epg ->
                showAddDialog = false
                actions.onAddM3u(name, url, epg)
            }
        )
    }

    // Overflow / Long-Press Subscription Options Glass Sheet
    val optSub = optionsCandidate
    if (optSub != null) {
        IptvSubscriptionOptionsSheet(
            item = optSub,
            onDismiss = { optionsCandidate = null },
            onOpen = {
                optionsCandidate = null
                actions.onOpenSubscription(optSub.json)
            },
            onPrepCatalog = {
                optionsCandidate = null
                actions.onPrepCatalog(optSub.json)
            },
            onDiagnoseMirrors = {
                optionsCandidate = null
                actions.onDiagnoseMirrors(optSub.json)
            },
            onSaveM3uEpg = { newEpg ->
                optionsCandidate = null
                actions.onUpdateM3uEpg(optSub.json, newEpg)
            },
            onDelete = {
                optionsCandidate = null
                deleteCandidate = optSub
            }
        )
    }

    // Single delete confirm
    val delSub = deleteCandidate
    if (delSub != null) {
        MyPlyrConfirmDialog(
            title = delSub.name,
            message = stringResource(R.string.iptv_delete_confirm),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            isDestructive = true,
            onConfirm = {
                deleteCandidate = null
                actions.onDeleteSubscription(delSub.json)
            },
            onDismiss = { deleteCandidate = null }
        )
    }

    // Auth / Expiry Sweep Progress Dialog
    val prog = state.progressMessage
    if (prog != null) {
        AlertDialog(
            onDismissRequest = actions::onCancelProgress,
            shape = RoundedCornerShape(26.dp),
            containerColor = colorScheme.surfaceContainerLow,
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(
                        color = colorScheme.primary,
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.8.dp
                    )
                    Text(
                        text = prog,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurface
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = actions::onCancelProgress) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Confirm Deleting Expired Accounts
    val expired = state.expiredCleanupCandidates
    if (!expired.isNullOrEmpty()) {
        val namesList = remember(expired) {
            expired.joinToString("\n") { sub ->
                val n = sub.optString("name", "").trim()
                val srv = sub.optString("server", "").trim()
                "• " + n.ifEmpty { if (srv.isEmpty()) "IPTV" else IptvStore.normalizeServerName(srv) }
            }
        }
        MyPlyrConfirmDialog(
            title = stringResource(R.string.iptv_clean_expired_confirm_title, expired.size),
            message = stringResource(R.string.iptv_clean_expired_confirm_body, namesList),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            isDestructive = true,
            onConfirm = { actions.onConfirmDeleteExpired(expired) },
            onDismiss = actions::onDismissExpiredDialog
        )
    }
}

@Composable
private fun HubBentoTile(
    iconRes: Int,
    title: String,
    subtitle: String,
    accentColor: Color,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    MyPlyrPressableCard(
        onClick = onClick,
        containerColor = if (highlighted) {
            blendSurfaceColor(colorScheme.surfaceContainer, accentColor, 0.09f)
        } else {
            colorScheme.surfaceContainer
        },
        borderColor = if (highlighted) accentColor.copy(alpha = 0.36f) else colorScheme.outlineVariant.copy(alpha = 0.6f),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = RoundedCornerShape(13.dp),
                    color = accentColor.copy(alpha = 0.16f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(iconRes),
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_end),
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IptvSubscriptionCard(
    item: IptvSubscriptionUi,
    isArabicEdition: Boolean,
    onClick: () -> Unit,
    onOpenOptions: () -> Unit
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    val statusColor = when {
        item.isExpired -> extras.danger
        item.isExpiringSoon -> extras.warning
        item.isM3u -> colorScheme.primary
        else -> extras.success
    }
    val canOpenOptions = !isArabicEdition || item.isM3u

    val safeConnectionsText = remember(item.connectionsBadge) {
        if (item.connectionsBadge.isEmpty()) {
            ""
        } else {
            Regex("\\d+\\s*/\\s*\\d+").replace(item.connectionsBadge) { match ->
                bidiLtr(match.value.trim())
            }
        }
    }
    val hostDisplay = remember(item.serverHost, item.subtitle) {
        bidiLtr(item.serverHost.ifEmpty { item.subtitle })
    }

    MyPlyrMediaListCard(
        title = item.name,
        subtitle = hostDisplay.takeIf { it.isNotEmpty() },
        accentStripeColor = statusColor,
        onClick = onClick,
        onLongClick = if (canOpenOptions) onOpenOptions else null,
        leadingContent = {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = statusColor.copy(alpha = 0.14f),
                modifier = Modifier.size(46.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_tv),
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        },
        badgesContent = {
            MyPlyrBadgePill(
                text = stringResource(if (item.isM3u) R.string.iptv_type_m3u else R.string.iptv_type_xtream),
                containerColor = colorScheme.primary.copy(alpha = 0.14f),
                contentColor = colorScheme.primary
            )
            if (item.expiryBadge.isNotEmpty()) {
                val (bg, fg) = when {
                    item.isExpired -> extras.dangerContainer to extras.danger
                    item.isExpiringSoon -> extras.warningContainer to extras.warning
                    else -> extras.successContainer to extras.success
                }
                MyPlyrBadgePill(
                    text = item.expiryBadge,
                    containerColor = bg,
                    contentColor = fg
                )
            }
            if (safeConnectionsText.isNotEmpty()) {
                MyPlyrBadgePill(
                    text = safeConnectionsText,
                    containerColor = colorScheme.surfaceContainerHigh,
                    contentColor = colorScheme.onSurfaceVariant,
                    borderColor = colorScheme.outlineVariant.copy(alpha = 0.6f)
                )
            }
        },
        progressFraction = if (!item.isM3u && item.maxCons > 0) {
            (item.activeCons.toFloat() / item.maxCons.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        },
        trailingContent = {
            if (canOpenOptions) {
                Surface(
                    shape = CircleShape,
                    color = colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, colorScheme.outlineVariant),
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable {
                            UiPolish.performLightHaptic(hostView)
                            onOpenOptions()
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.iptv_server_actions),
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    )
}

@Composable
private fun IptvSubscriptionOptionsSheet(
    item: IptvSubscriptionUi,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onPrepCatalog: () -> Unit,
    onDiagnoseMirrors: () -> Unit,
    onSaveM3uEpg: (String) -> Unit,
    onDelete: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    var editedEpg by remember(item.id) { mutableStateOf(IptvStore.getEpgUrl(item.json)) }

    IptvModalSheetOverlay(onDismiss = onDismiss) {
        MyPlyrGlassSheetContainer(
            title = item.name,
            subtitle = bidiLtr(item.subtitle),
            onClose = onDismiss
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                IptvSheetActionRow(
                    iconRes = R.drawable.ic_play,
                    title = stringResource(R.string.iptv_open_browse),
                    accentColor = colorScheme.primary,
                    onClick = onOpen
                )

                if (item.isM3u) {
                    MyPlyrTextField(
                        value = editedEpg,
                        onValueChange = { editedEpg = it },
                        label = stringResource(R.string.free_sources_edit_epg),
                        placeholder = stringResource(R.string.free_sources_epg_hint),
                        isLtrValue = true,
                        leadingIconRes = R.drawable.ic_live
                    )
                    Button(
                        onClick = { onSaveM3uEpg(editedEpg) },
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
                } else {
                    IptvSheetActionRow(
                        iconRes = R.drawable.ic_refresh,
                        title = stringResource(R.string.iptv_prep_catalog),
                        accentColor = extras.info,
                        onClick = onPrepCatalog
                    )
                    IptvSheetActionRow(
                        iconRes = R.drawable.ic_vpn,
                        title = stringResource(R.string.iptv_diagnose_mirrors),
                        accentColor = extras.warning,
                        onClick = onDiagnoseMirrors
                    )
                }

                IptvSheetActionRow(
                    iconRes = R.drawable.ic_delete,
                    title = stringResource(R.string.delete),
                    accentColor = extras.danger,
                    isDestructive = true,
                    onClick = onDelete
                )
            }
        }
    }
}

@Composable
private fun IptvSheetActionRow(
    iconRes: Int,
    title: String,
    accentColor: Color,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    MyPlyrPressableCard(
        onClick = {
            UiPolish.performLightHaptic(hostView)
            onClick()
        },
        shape = RoundedCornerShape(18.dp),
        containerColor = if (isDestructive) {
            MyPlyrThemeExtras.colors.dangerContainer.copy(alpha = 0.65f)
        } else {
            colorScheme.surfaceContainer
        },
        borderColor = if (isDestructive) {
            accentColor.copy(alpha = 0.45f)
        } else {
            colorScheme.outlineVariant
        },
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
                color = accentColor.copy(alpha = 0.16f),
                modifier = Modifier.size(38.dp)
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
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = if (isDestructive) accentColor else colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Icon(
                painter = painterResource(R.drawable.ic_chevron_end),
                contentDescription = null,
                tint = if (isDestructive) accentColor.copy(alpha = 0.75f) else colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun IptvModalSheetOverlay(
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
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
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
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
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
private fun AddIptvSubscriptionDialog(
    onDismiss: () -> Unit,
    onSubmitXtream: (name: String, server: String, username: String, password: String, isPreset: Boolean) -> Unit,
    onSubmitM3u: (name: String, url: String, epgUrl: String) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val hostView = LocalView.current
    var isXtream by remember { mutableStateOf(true) }
    var name by remember { mutableStateOf("") }
    var server by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var m3uUrl by remember { mutableStateOf("") }
    var epgUrl by remember { mutableStateOf("") }
    var isPresetSelected by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val presetName = stringResource(R.string.iptv_preset_name)
    val errMissing = stringResource(R.string.iptv_missing_fields)

    MyPlyrFormDialog(
        title = stringResource(R.string.iptv_add_title),
        confirmText = stringResource(R.string.add),
        onConfirm = {
            val trimName = name.trim()
            if (isXtream) {
                val srv = server.trim()
                val usr = username.trim()
                val pwd = password.trim()
                if (srv.isEmpty() || usr.isEmpty() || pwd.isEmpty()) {
                    validationError = errMissing
                } else {
                    onSubmitXtream(trimName, srv, usr, pwd, isPresetSelected)
                }
            } else {
                var u = m3uUrl.trim()
                if (u.isEmpty()) {
                    validationError = errMissing
                } else {
                    if (!u.startsWith("http://") && !u.startsWith("https://")) {
                        u = "http://$u"
                    }
                    onSubmitM3u(trimName, u, epgUrl.trim())
                }
            }
        },
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MyPlyrSegmentedTabs(
                items = listOf(
                    true to stringResource(R.string.iptv_type_xtream),
                    false to stringResource(R.string.iptv_type_m3u)
                ),
                selected = isXtream,
                onSelect = {
                    isXtream = it
                    validationError = null
                }
            )

            if (isXtream) {
            }

            MyPlyrTextField(
                value = name,
                onValueChange = { name = it },
                label = stringResource(R.string.iptv_name_hint),
                placeholder = stringResource(R.string.iptv_name_hint),
                leadingIconRes = R.drawable.ic_tv
            )

            if (isXtream) {
                MyPlyrTextField(
                    value = server,
                    onValueChange = {
                        server = it
                        isPresetSelected = false
                        validationError = null
                    },
                    label = stringResource(R.string.iptv_server_hint),
                    placeholder = "http://host:port",
                    isLtrValue = true,
                    leadingIconRes = R.drawable.ic_copy_link,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
                MyPlyrTextField(
                    value = username,
                    onValueChange = {
                        username = it
                        validationError = null
                    },
                    label = stringResource(R.string.iptv_username_hint),
                    placeholder = stringResource(R.string.iptv_username_hint),
                    isLtrValue = true,
                    leadingIconRes = R.drawable.ic_stremio_account
                )
                IptvPasswordField(
                    value = password,
                    onValueChange = {
                        password = it
                        validationError = null
                    },
                    label = stringResource(R.string.iptv_password_hint),
                    visible = passwordVisible,
                    onToggleVisible = { passwordVisible = !passwordVisible }
                )
            } else {
                MyPlyrTextField(
                    value = m3uUrl,
                    onValueChange = {
                        m3uUrl = it
                        validationError = null
                    },
                    label = stringResource(R.string.iptv_m3u_url_hint),
                    placeholder = "https://example.com/playlist.m3u",
                    isLtrValue = true,
                    leadingIconRes = R.drawable.ic_copy_link,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
                MyPlyrTextField(
                    value = epgUrl,
                    onValueChange = { epgUrl = it },
                    label = stringResource(R.string.free_sources_epg_hint),
                    placeholder = "https://example.com/epg.xml",
                    isLtrValue = true,
                    leadingIconRes = R.drawable.ic_live,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
            }

            AnimatedVisibility(visible = validationError != null, enter = fadeIn(), exit = fadeOut()) {
                Text(
                    text = validationError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MyPlyrThemeExtras.colors.danger
                )
            }
        }
    }
}

@Composable
private fun IptvPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    onToggleVisible: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (focused) colorScheme.primary else colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
        )
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            shape = RoundedCornerShape(16.dp),
            color = colorScheme.surfaceContainerHigh,
            border = BorderStroke(
                if (focused) 1.5.dp else 1.dp,
                if (focused) colorScheme.primary else colorScheme.outlineVariant
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lock),
                    contentDescription = null,
                    tint = if (focused) colorScheme.primary else colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                            color = colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = true,
                        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = colorScheme.onSurface,
                            textDirection = TextDirection.Ltr
                        ),
                        cursorBrush = SolidColor(colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focused = it.isFocused }
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = CircleShape,
                    color = colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, colorScheme.outlineVariant),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onToggleVisible)
                ) {
                    Text(
                        text = stringResource(if (visible) R.string.iptv_password_hide else R.string.iptv_password_show),
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}
