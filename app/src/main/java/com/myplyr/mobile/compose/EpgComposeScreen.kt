package com.myplyr.mobile.compose

import androidx.appcompat.app.AppCompatActivity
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.myplyr.mobile.EpgParser
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.UiPolish
import org.json.JSONObject
import com.myplyr.mobile.i18n.T

data class EpgChannelUi(
    val channelId: String,
    val name: String,
    val catchUpBadge: String?,
    val nowTitle: String?,
    val nowMeta: String?,
    val progressPct: Int,
    val nowDesc: String?,
    val nextLine: String?,
    val hasNextProgram: Boolean,
    val isReminderSet: Boolean,
    val noEpgHint: String?,
    val noEpgHighlight: Boolean
)

data class EpgScheduleEntryUi(
    val program: EpgParser.Program,
    val timeAndStateLine: String,
    val title: String,
    val desc: String,
    val isFuture: Boolean,
    val isPast: Boolean,
    val isCatchUpPlayable: Boolean,
    val actionLabel: String,
    val isActionActive: Boolean
)

data class EpgScheduleSheetData(
    val channelId: String,
    val title: String,
    val entries: List<EpgScheduleEntryUi>
)

data class EpgUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val subtitle: String = "",
    val statusText: String = "",
    val query: String = "",
    val onlyWithEpg: Boolean = false,
    val isLoading: Boolean = false,
    val loadingMessage: String = "",
    val emptyMessage: String? = null,
    val subscriptionReady: Boolean = false,
    val channels: List<EpgChannelUi> = emptyList(),
    val subscriptionPickerChoices: List<Pair<JSONObject, String>>? = null,
    val scheduleSheetData: EpgScheduleSheetData? = null
)

interface EpgActions {
    fun onBack()
    fun onQueryChange(query: String)
    fun onFilterChange(onlyWithEpg: Boolean)
    fun onRefreshEpg()
    fun onOpenReminders(): List<String>
    fun onCancelAllReminders()
    fun onConfirmClearEpg()
    fun onChannelClick(channelId: String)
    fun onReminderToggle(channelId: String)
    fun onPlayChannel(channelId: String)
    fun onScheduleRowClick(channelId: String, entry: EpgScheduleEntryUi)
    fun onDismissScheduleSheet()
    fun onPickSubscription(subJson: JSONObject)
    fun onCancelSubscriptionPicker()
}

class EpgComposeController internal constructor(
    private val uiState: MutableState<EpgUiState>
) {
    fun updateState(newState: EpgUiState) {
        uiState.value = newState
    }
}

object EpgComposeHost {

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: EpgUiState,
        actions: EpgActions
    ): EpgComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                EpgComposeScreen(state = state, actions = actions)
            }
        }
        return EpgComposeController(uiState)
    }
}

@Composable
private fun EpgComposeScreen(
    state: EpgUiState,
    actions: EpgActions
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    var showOverflow by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var remindersDialogList by remember { mutableStateOf<List<String>?>(null) }

    MyPlyrCinemaScreenBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
        ) {
            MyPlyrTopBar(
                title = stringResource(R.string.epg_screen_title),
                subtitle = state.subtitle.takeIf { it.isNotEmpty() },
                onBack = actions::onBack,
                isGlass = true,
                showBottomDivider = true,
                actions = {
                    MyPlyrCircleIconButton(
                        iconRes = R.drawable.ic_refresh,
                        contentDescription = stringResource(R.string.iptv_refresh),
                        onClick = actions::onRefreshEpg
                    )
                    MyPlyrCircleIconButton(
                        iconRes = R.drawable.ic_star_filled,
                        contentDescription = stringResource(R.string.epg_reminder_set),
                        onClick = { remindersDialogList = actions.onOpenReminders() }
                    )
                    Box {
                        Surface(
                            shape = CircleShape,
                            color = colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, colorScheme.outlineVariant),
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .clickable {
                                    UiPolish.performLightHaptic(hostView)
                                    showOverflow = true
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = stringResource(R.string.epg_clear_dialog_title),
                                    tint = colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showOverflow,
                            onDismissRequest = { showOverflow = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.epg_clear_dialog_title)) },
                                onClick = {
                                    showOverflow = false
                                    showClearConfirm = true
                                }
                            )
                        }
                    }
                }
            )

            MyPlyrSearchBar(
                query = state.query,
                onQueryChange = actions::onQueryChange,
                placeholder = stringResource(R.string.epg_search_hint),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )

            MyPlyrSegmentedTabs(
                items = listOf(
                    false to stringResource(R.string.epg_tab_all),
                    true to stringResource(R.string.epg_tab_with_epg)
                ),
                selected = state.onlyWithEpg,
                onSelect = actions::onFilterChange,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
            )

            if (state.statusText.isNotEmpty()) {
                Surface(
                    shape = CircleShape,
                    color = colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, colorScheme.outlineVariant),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = state.statusText,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }

            when {
                state.isLoading -> {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (state.loadingMessage.isNotEmpty()) {
                            Text(
                                text = state.loadingMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                        MyPlyrShimmerListPlaceholder(rowCount = 5)
                    }
                }

                state.channels.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .imePadding()
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        MyPlyrEmptyStateCard(
                            iconRes = R.drawable.ic_live,
                            title = state.emptyMessage ?: stringResource(R.string.epg_empty_title),
                            subtitle = if (state.emptyMessage == null) stringResource(R.string.epg_empty_subtitle) else "",
                            primaryLabel = if (state.subscriptionReady) stringResource(R.string.iptv_refresh) else null,
                            onPrimaryClick = if (state.subscriptionReady) actions::onRefreshEpg else null
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .widthIn(max = 860.dp)
                            .align(Alignment.CenterHorizontally)
                            .imePadding(),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(
                            items = state.channels,
                            key = { idx, ch -> "epg_ch_${ch.channelId}_$idx" }
                        ) { _, ch ->
                            EpgChannelCard(
                                ch = ch,
                                onClick = { actions.onChannelClick(ch.channelId) },
                                onLongClick = { actions.onReminderToggle(ch.channelId) },
                                onReminderClick = { actions.onReminderToggle(ch.channelId) }
                            )
                        }
                        item(key = "nav_spacer") {
                            Spacer(modifier = Modifier.navigationBarsPadding())
                        }
                    }
                }
            }
        }
    }

    // Subscription Picker Sheet
    val subChoices = state.subscriptionPickerChoices
    if (!subChoices.isNullOrEmpty()) {
        EpgModalSheet(onDismiss = actions::onCancelSubscriptionPicker) {
            MyPlyrGlassSheetContainer(
                title = stringResource(R.string.epg_pick_subscription_title),
                onClose = actions::onCancelSubscriptionPicker
            ) {
                Column(
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    subChoices.forEach { (json, label) ->
                        MyPlyrMediaListCard(
                            title = label,
                            onClick = { actions.onPickSubscription(json) },
                            leadingContent = {
                                Surface(
                                    shape = CircleShape,
                                    color = colorScheme.primary.copy(alpha = 0.14f),
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_tv),
                                            contentDescription = null,
                                            tint = colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            },
                            trailingContent = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_chevron_end),
                                    contentDescription = null,
                                    tint = colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }
            }
        }
    }

    // Channel Schedule Timeline Sheet
    val sched = state.scheduleSheetData
    if (sched != null) {
        EpgModalSheet(onDismiss = actions::onDismissScheduleSheet) {
            MyPlyrGlassSheetContainer(
                title = sched.title.ifEmpty { stringResource(R.string.epg_schedule_title_fallback) },
                onClose = actions::onDismissScheduleSheet
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                    ) {
                        itemsIndexed(sched.entries) { _, row ->
                            val stripeColor = when {
                                row.isActionActive -> colorScheme.primary
                                row.isCatchUpPlayable -> extras.success
                                row.isPast -> extras.textTertiary
                                else -> colorScheme.outlineVariant
                            }
                            MyPlyrMediaListCard(
                                title = row.title,
                                subtitle = row.desc.takeIf { it.isNotEmpty() },
                                metaLine = bidiLtr(row.timeAndStateLine),
                                accentStripeColor = stripeColor,
                                isSelected = row.isActionActive,
                                onClick = { actions.onScheduleRowClick(sched.channelId, row) },
                                trailingContent = {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (row.isActionActive) {
                                            colorScheme.primary
                                        } else if (row.isCatchUpPlayable) {
                                            extras.successContainer
                                        } else {
                                            colorScheme.surfaceContainerHigh
                                        }
                                    ) {
                                        Text(
                                            text = row.actionLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = if (row.isActionActive) {
                                                contrastForegroundFor(colorScheme.primary)
                                            } else if (row.isCatchUpPlayable) {
                                                extras.success
                                            } else {
                                                colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            )
                        }
                    }

                    Button(
                        onClick = { actions.onPlayChannel(sched.channelId) },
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
                            painter = painterResource(R.drawable.ic_play),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.epg_play_channel),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }
        }
    }

    // Reminders Summary Dialog
    val remList = remindersDialogList
    if (remList != null) {
        MyPlyrFormDialog(
            title = if (remList.isEmpty()) T.tr("التذكيرات", "Reminders") else "التذكيرات القادمة (${bidiLtr("${remList.size}")})",
            confirmText = if (remList.isEmpty()) stringResource(R.string.ok) else T.tr("إلغاء الكل", "Cancel all"),
            isDestructive = remList.isNotEmpty(),
            dismissText = stringResource(R.string.iptv_close),
            onConfirm = {
                if (remList.isEmpty()) {
                    remindersDialogList = null
                } else {
                    remindersDialogList = null
                    actions.onCancelAllReminders()
                }
            },
            onDismiss = { remindersDialogList = null }
        ) {
            Text(
                text = if (remList.isEmpty()) {
                    T.tr("لا توجد تذكيرات قادمة.\nاضغط «تذكير» على أي قناة لضبط تنبيه قبل البرنامج التالي بـ5 دقائق.", "No upcoming reminders.\nTap “Remind” on any channel to set an alert 5 minutes before the next program.")
                } else {
                    remList.joinToString("\n")
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
            )
        }
    }

    // Confirm Clear EPG
    if (showClearConfirm) {
        MyPlyrConfirmDialog(
            title = stringResource(R.string.epg_clear_dialog_title),
            message = stringResource(R.string.epg_clear_dialog_body),
            confirmText = stringResource(R.string.epg_clear_dialog_title),
            dismissText = stringResource(R.string.cancel),
            isDestructive = true,
            onConfirm = {
                showClearConfirm = false
                actions.onConfirmClearEpg()
            },
            onDismiss = { showClearConfirm = false }
        )
    }
}

@Composable
private fun EpgModalSheet(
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
private fun EpgChannelCard(
    ch: EpgChannelUi,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onReminderClick: () -> Unit
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val hasLiveProgram = ch.noEpgHint == null && !ch.nowTitle.isNullOrEmpty()

    MyPlyrPressableCard(
        onClick = onClick,
        onLongClick = onLongClick,
        containerColor = colorScheme.surfaceContainerLow,
        borderColor = if (hasLiveProgram) colorScheme.outlineVariant else colorScheme.outlineVariant.copy(alpha = 0.6f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Channel Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (hasLiveProgram) extras.liveBadgeBg else colorScheme.surfaceContainerHigh,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(if (hasLiveProgram) R.drawable.ic_live else R.drawable.ic_tv),
                            contentDescription = null,
                            tint = if (hasLiveProgram) extras.liveBadgeText else colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
                Text(
                    text = ch.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                ch.catchUpBadge?.let { badge ->
                    MyPlyrBadgePill(
                        text = badge,
                        containerColor = extras.successContainer,
                        contentColor = extras.success
                    )
                }
                if (ch.hasNextProgram) {
                    Surface(
                        shape = CircleShape,
                        color = if (ch.isReminderSet) colorScheme.primary else colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            1.dp,
                            if (ch.isReminderSet) colorScheme.primary else colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                UiPolish.performLightHaptic(hostView)
                                onReminderClick()
                            }
                    ) {
                        Text(
                            text = stringResource(
                                if (ch.isReminderSet) R.string.epg_reminder_active else R.string.epg_reminder_set
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (ch.isReminderSet) contrastForegroundFor(colorScheme.primary) else colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            if (ch.noEpgHint != null) {
                Text(
                    text = ch.noEpgHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ch.noEpgHighlight) colorScheme.primary else colorScheme.onSurfaceVariant
                )
            } else {
                // Highlighted "Now Playing" Timeline Container
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = blendSurfaceColor(colorScheme.surfaceContainer, colorScheme.primary, 0.08f),
                    border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.22f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MyPlyrBadgePill(
                                text = stringResource(R.string.epg_live_badge),
                                containerColor = extras.liveBadgeBg,
                                contentColor = extras.liveBadgeText
                            )
                            ch.nowMeta?.let { meta ->
                                Text(
                                    text = bidiLtr(meta),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        ch.nowTitle?.let { nowT ->
                            Text(
                                text = nowT,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                color = colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (ch.progressPct > 0) {
                            MyPlyrProgressBar(
                                progress = (ch.progressPct / 100f).coerceIn(0f, 1f),
                                height = 5.dp,
                                color = colorScheme.primary
                            )
                        }
                        ch.nowDesc?.takeIf { it.isNotEmpty() }?.let { desc ->
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                ch.nextLine?.let { next ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        MyPlyrBadgePill(
                            text = stringResource(R.string.epg_next_prefix),
                            containerColor = colorScheme.surfaceContainerHigh,
                            contentColor = colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = next,
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}
