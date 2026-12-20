package com.myplyr.mobile.compose

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myplyr.mobile.ArabicContent
import com.myplyr.mobile.CacheStatsHelper
import com.myplyr.mobile.EpgStore
import com.myplyr.mobile.LibraryBackup
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.StremioStore
import com.myplyr.mobile.SyncManager
import com.myplyr.mobile.TraktClient
import com.myplyr.mobile.UiPolish
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.myplyr.mobile.i18n.T

data class SettingsUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val isArabicEdition: Boolean = ArabicContent.enabled(),
    val statsWatchedText: String = "",
    val statsWatchTimeText: String = T.tr("0 د", "0m"),
    val cacheSummaryText: String = "",
    val isCleaningCache: Boolean = false,
    val defaultSpeed: Float = 1.0f,
    val downloadQuality: String = SettingsStore.DL_QUALITY_ORIGINAL,
    val dataSaverEnabled: Boolean = false,
    val longPressEnabled: Boolean = true,
    val longPressSpeed: Float = 2.0f,
    val longPressSticky: Boolean = true,
    val pipEnabled: Boolean = true,
    val adminUnlocked: Boolean = false,
    val adultEnabled: Boolean = false,
    val autoNextEnabled: Boolean = true,
    val autoDndEnabled: Boolean = false,
    val actionMirrorsAllowed: Boolean = false,
    val doubleTapEnabled: Boolean = true,
    val doubleTapSeconds: Int = 5,
    val brightnessGestureEnabled: Boolean = true,
    val volumeGestureEnabled: Boolean = true,
    val scrubEnabled: Boolean = true,
    val scrubWindowSeconds: Int = 120,
    val subSizeSp: Int = 19,
    val subColorInt: Int = 0xFFFFFFFF.toInt(),
    val subBgAlpha: Int = 128,
    val openSubsApiKey: String = "",
    val openSubsAccountStatus: String = "",
    val openSubsLoggedIn: Boolean = false,
    val openSubsUsername: String = "",
    val openSubsPassword: String = "",
    val openSubsAutoLoad: Boolean = false,
    val deepSeekApiKey: String = "",
    val cloudSyncEnabled: Boolean = false,
    val lastSyncText: String = "",
    val stremioAddonsValue: String = "",
    val traktValue: String = "",
    val epgValue: String = "",
    val episodeAlertsEnabled: Boolean = false,
    val backupSummaryValue: String = "",
    val ytdlpVersion: String = "?"
)

sealed interface SettingsDialogEvent {
    data class EncryptedDecryptPrompt(val rawBytes: ByteArray) : SettingsDialogEvent
    data class RestoreConfirmation(val root: JSONObject, val counts: LibraryBackup.Counts) : SettingsDialogEvent
    data object CrcIntegrityError : SettingsDialogEvent
}

interface SettingsScreenActions {
    fun onBack()
    fun onCleanCache()
    fun onOpenThemePicker()
    fun onSetDefaultSpeed(speed: Float)
    fun onSetDownloadQuality(quality: String)
    fun onSetLongPressEnabled(enabled: Boolean)
    fun onSetLongPressSpeed(speed: Float)
    fun onSetLongPressSticky(sticky: Boolean)
    fun onSetDataSaver(enabled: Boolean)
    fun onSetPipEnabled(enabled: Boolean)
    fun onCheckAdminPin(pin: String): Boolean
    fun onSetAdultEnabled(enabled: Boolean)
    fun onSetAutoNext(enabled: Boolean)
    fun onSetAutoDnd(enabled: Boolean)
    fun onSetActionMirrors(allowed: Boolean)
    fun onSetDoubleTapEnabled(enabled: Boolean)
    fun onSetDoubleTapSeconds(seconds: Int)
    fun onSetBrightnessGesture(enabled: Boolean)
    fun onSetVolumeGesture(enabled: Boolean)
    fun onSetScrubEnabled(enabled: Boolean)
    fun onSetScrubWindowSeconds(seconds: Int)
    fun onSetSubSize(sp: Int)
    fun onSetSubColor(color: Int)
    fun onSetSubBgAlpha(alpha: Int)
    fun onSetOpenSubsApiKey(key: String)
    fun onOpenSubsLogin(user: String, password: String)
    fun onOpenSubsLogout()
    fun onSetOpenSubsAutoLoad(enabled: Boolean)
    fun onSetDeepSeekApiKey(key: String)
    fun onSetCloudSyncEnabled(enabled: Boolean)
    fun onSyncNow(enableFirst: Boolean)
    fun onOpenStremioAddons()
    fun onOpenLanSync()
    fun onOpenTrakt()
    fun onOpenDiagnostics()
    fun onOpenEpg()
    fun onSetEpisodeAlerts(enabled: Boolean)
    fun onExportBackupSaf()
    fun onRestoreBackupSaf()
    fun onExportEncryptedSaf(password: String)
    fun onDecryptBackupWithPassword(rawBytes: ByteArray, password: String)
    fun onConfirmRestoreBackup(root: JSONObject, merge: Boolean)
    fun onUpdateYtdlp()
}

class SettingsComposeController internal constructor(
    private val uiState: MutableState<SettingsUiState>,
    private val dialogEvent: MutableState<SettingsDialogEvent?>
) {
    fun updateState(newState: SettingsUiState) {
        uiState.value = newState
    }

    fun showEncryptedDecryptPrompt(rawBytes: ByteArray) {
        dialogEvent.value = SettingsDialogEvent.EncryptedDecryptPrompt(rawBytes)
    }

    fun showRestoreConfirmation(root: JSONObject, counts: LibraryBackup.Counts) {
        dialogEvent.value = SettingsDialogEvent.RestoreConfirmation(root, counts)
    }

    fun showCrcError() {
        dialogEvent.value = SettingsDialogEvent.CrcIntegrityError
    }
}

object SettingsComposeHost {
    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: SettingsUiState,
        actions: SettingsScreenActions
    ): SettingsComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        val dialogEvent = mutableStateOf<SettingsDialogEvent?>(null)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                SettingsComposeScreen(
                    state = state,
                    actions = actions,
                    externalDialogEvent = dialogEvent.value,
                    onConsumeDialogEvent = { dialogEvent.value = null }
                )
            }
        }
        return SettingsComposeController(uiState, dialogEvent)
    }

    @JvmStatic
    fun buildState(
        context: Context,
        store: SettingsStore,
        adminUnlocked: Boolean,
        adultEnabled: Boolean,
        ytdlpVersion: String?,
        statsSnapshot: CacheStatsHelper.StatsSnapshot?,
        isCleaningCache: Boolean
    ): SettingsUiState {
        val openSubsUser = store.openSubsUsername
        val openSubsToken = store.openSubsToken
        val openSubsLoggedIn = openSubsToken.isNotEmpty() && openSubsUser.isNotEmpty()
        val openSubsAccountText = if (openSubsLoggedIn) {
            buildString {
                append(openSubsUser)
                if (store.isOpenSubsVip) append(" (VIP)")
                val rem = store.openSubsRemaining
                val allowed = store.openSubsAllowed
                if (rem >= 0 && allowed > 0) {
                    append(" · ").append(rem).append('/').append(allowed)
                } else if (allowed > 0) {
                    append(" · ").append(allowed).append(T.tr("/يوم", "/day"))
                }
            }
        } else {
            context.getString(R.string.settings_opensubs_not_logged_in)
        }

        val sm = SyncManager(context)
        val lastSync = sm.lastSyncTime
        val lastSyncText = if (lastSync > 0L) {
            T.tr("آخر مزامنة: ", "Last sync: ") + SimpleDateFormat("yyyy/MM/dd • HH:mm", Locale.getDefault()).format(Date(lastSync))
        } else {
            context.getString(R.string.ui_sync)
        }

        val stremioAddonsVal = try {
            val enabled = StremioStore.get(context).enabledAddons.size
            context.getString(R.string.stremio_installed_addons_header, enabled) +
                " · " + context.getString(R.string.stremio_addons_subtitle)
        } catch (_: Throwable) {
            context.getString(R.string.stremio_addons_subtitle)
        }

        val traktVal = try {
            val tc = TraktClient.get(context)
            if (tc.isConnected) {
                val u = tc.username
                context.getString(
                    R.string.settings_trakt_subtitle_connected,
                    if (!u.isNullOrEmpty()) u else "Trakt"
                )
            } else {
                context.getString(R.string.settings_trakt_subtitle_disconnected)
            }
        } catch (_: Throwable) {
            context.getString(R.string.settings_trakt_subtitle_disconnected)
        }

        val epgVal = try {
            val epg = EpgStore.get(context)
            val count = epg.programCount()
            val at = epg.fetchedAt()
            if (count <= 0 || at <= 0L) {
                context.getString(R.string.settings_epg_value_none)
            } else {
                val fmt = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(at))
                context.getString(R.string.settings_epg_value, count, fmt)
            }
        } catch (_: Throwable) {
            context.getString(R.string.settings_epg_value_none)
        }

        val lastBackup = LibraryBackup.lastBackupTime(context)
        val backupVal = if (lastBackup > 0L) {
            val fmt = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(lastBackup))
            context.getString(R.string.settings_backup_value, fmt)
        } else {
            context.getString(R.string.settings_backup_value_none)
        }

        val watchedText = if (statsSnapshot != null) {
            context.getString(
                R.string.settings_stats_watched_val,
                statsSnapshot.watchedItemsCount,
                statsSnapshot.subscriptionsCount
            )
        } else "..."
        val watchTimeText = if (statsSnapshot != null) {
            CacheStatsHelper.formatWatchTime(statsSnapshot.totalWatchMs)
        } else T.tr("0 د", "0m")
        val cacheText = if (statsSnapshot != null) {
            context.getString(
                R.string.settings_cache_summary_val,
                CacheStatsHelper.formatBytes(statsSnapshot.cleanableBytes()),
                CacheStatsHelper.formatBytes(statsSnapshot.ftsDbBytes + statsSnapshot.epgCatalogBytes)
            )
        } else "..."

        return SettingsUiState(
            themeId = store.appTheme,
            isArabicEdition = ArabicContent.enabled(),
            statsWatchedText = watchedText,
            statsWatchTimeText = watchTimeText,
            cacheSummaryText = cacheText,
            isCleaningCache = isCleaningCache,
            defaultSpeed = store.defaultSpeed,
            downloadQuality = store.downloadQuality,
            dataSaverEnabled = store.isDataSaverBufferEnabled,
            longPressEnabled = store.isLongPressEnabled,
            longPressSpeed = store.longPressSpeed,
            longPressSticky = store.isLongPressSticky,
            pipEnabled = store.isPipEnabled,
            adminUnlocked = adminUnlocked,
            adultEnabled = adultEnabled,
            autoNextEnabled = store.isAutoNextEnabled,
            autoDndEnabled = store.isAutoDndEnabled,
            actionMirrorsAllowed = store.isActionMirrorsAllowed,
            doubleTapEnabled = store.isDoubleTapEnabled,
            doubleTapSeconds = store.doubleTapSeconds,
            brightnessGestureEnabled = store.isBrightnessGestureEnabled,
            volumeGestureEnabled = store.isVolumeGestureEnabled,
            scrubEnabled = store.isScrubEnabled,
            scrubWindowSeconds = store.scrubWindowSeconds,
            subSizeSp = store.subTextSizeSp,
            subColorInt = store.subTextColor,
            subBgAlpha = store.subBgAlpha,
            openSubsApiKey = store.openSubsApiKey,
            openSubsAccountStatus = openSubsAccountText,
            openSubsLoggedIn = openSubsLoggedIn,
            openSubsUsername = openSubsUser,
            openSubsPassword = store.openSubsPassword,
            openSubsAutoLoad = store.isOpenSubsAutoLoadEnabled,
            deepSeekApiKey = store.deepSeekApiKey,
            cloudSyncEnabled = sm.isOn,
            lastSyncText = lastSyncText,
            stremioAddonsValue = stremioAddonsVal,
            traktValue = traktVal,
            epgValue = epgVal,
            episodeAlertsEnabled = EpisodeAlertsSafe.isEnabled(context),
            backupSummaryValue = backupVal,
            ytdlpVersion = ytdlpVersion?.takeIf { it.isNotBlank() } ?: "?"
        )
    }
}

private object EpisodeAlertsSafe {
    fun isEnabled(context: Context): Boolean = try {
        com.myplyr.mobile.EpisodeAlerts.isEnabled(context)
    } catch (_: Throwable) {
        false
    }
}

internal fun normalizeSettingsSearch(raw: String?): String {
    if (raw == null) return ""
    val trimmed = raw.trim().lowercase(Locale.ROOT)
    if (trimmed.isEmpty()) return ""
    val out = StringBuilder(trimmed.length)
    for (ch in trimmed) {
        if ((ch in '\u064B'..'\u065F') || ch == '\u0670' || ch == '\u0640') continue
        out.append(
            when (ch) {
                'أ', 'إ', 'آ' -> 'ا'
                'ة' -> 'ه'
                'ى' -> 'ي'
                else -> ch
            }
        )
    }
    return out.toString()
}

private data class SettingsRowDef(
    val key: String,
    val title: String,
    val summary: String,
    val valueText: String = "",
    @DrawableRes val iconRes: Int,
    val enabled: Boolean = true,
    val isSwitch: Boolean = false,
    val checked: Boolean = false,
    val colorDot: Color? = null,
    val onClick: () -> Unit = {},
    val onCheckedChange: ((Boolean) -> Unit)? = null
)

private enum class ActiveSingleChoicePicker {
    DEFAULT_SPEED, DOWNLOAD_QUALITY, LONG_PRESS_SPEED,
    DOUBLE_TAP_SECONDS, SCRUB_WINDOW, SUB_SIZE, SUB_COLOR, SUB_BG
}

private enum class ActiveTextPrompt {
    DEEPSEEK_KEY, OPENSUBS_KEY, ADMIN_PIN
}

private enum class SettingsCategory {
    ALL, APPEARANCE, PLAYBACK, GESTURES, SUBTITLES, SYNC_TOOLS
}

@Composable
fun SettingsComposeScreen(
    state: SettingsUiState,
    actions: SettingsScreenActions,
    externalDialogEvent: SettingsDialogEvent?,
    onConsumeDialogEvent: () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val config = LocalConfiguration.current
    val spanCount = homeUxGridSpan(config.screenWidthDp)

    var searchQuery by remember { mutableStateOf("") }
    val normQuery = remember(searchQuery) { normalizeSettingsSearch(searchQuery) }
    var selectedCategory by remember { mutableStateOf(SettingsCategory.ALL) }

    var activePicker by remember { mutableStateOf<ActiveSingleChoicePicker?>(null) }
    var activeTextPrompt by remember { mutableStateOf<ActiveTextPrompt?>(null) }
    var showOpenSubsAccountDialog by remember { mutableStateOf(false) }
    var showBackupSheet by remember { mutableStateOf(false) }
    var showEncExportDialog by remember { mutableStateOf(false) }
    var showYtdlpDialog by remember { mutableStateOf(false) }
    var showEnableSyncDialog by remember { mutableStateOf(false) }

    var activeDecryptBytes by remember { mutableStateOf<ByteArray?>(null) }
    var activeRestoreConfirm by remember { mutableStateOf<Pair<JSONObject, LibraryBackup.Counts>?>(null) }
    var showCrcError by remember { mutableStateOf(false) }

    LaunchedEffect(externalDialogEvent) {
        when (externalDialogEvent) {
            is SettingsDialogEvent.EncryptedDecryptPrompt -> {
                activeDecryptBytes = externalDialogEvent.rawBytes
                onConsumeDialogEvent()
            }
            is SettingsDialogEvent.RestoreConfirmation -> {
                activeRestoreConfirm = externalDialogEvent.root to externalDialogEvent.counts
                onConsumeDialogEvent()
            }
            is SettingsDialogEvent.CrcIntegrityError -> {
                showCrcError = true
                onConsumeDialogEvent()
            }
            null -> Unit
        }
    }

    fun matches(vararg parts: String): Boolean {
        if (normQuery.isEmpty()) return true
        val combined = normalizeSettingsSearch(parts.joinToString(" "))
        return combined.contains(normQuery)
    }

    fun categoryVisible(cat: SettingsCategory): Boolean =
        normQuery.isNotEmpty() || selectedCategory == SettingsCategory.ALL || selectedCategory == cat

    val statsMatches = categoryVisible(SettingsCategory.ALL) && (normQuery.isEmpty() || matches(
        stringResource(R.string.settings_stats_title),
        stringResource(R.string.settings_stats_watch_time_label),
        stringResource(R.string.settings_stats_library_label),
        stringResource(R.string.settings_cache_clean_btn),
        state.statsWatchedText,
        state.statsWatchTimeText,
        state.cacheSummaryText
    ))

    val themeNameStr = stringResource(SettingsStore.themeNameRes(state.themeId))
    val themeDescStr = stringResource(MyPlyrComposeThemeDefaults.themeDescriptionRes(state.themeId))
    val appearanceMatches = categoryVisible(SettingsCategory.APPEARANCE) && matches(
        stringResource(R.string.home_settings_theme_title),
        stringResource(R.string.settings_theme_title),
        stringResource(R.string.settings_theme_summary),
        themeNameStr,
        themeDescStr
    )

    val playbackRows = if (!categoryVisible(SettingsCategory.PLAYBACK)) emptyList() else buildList {
        add(
            SettingsRowDef(
                key = "default_speed",
                title = stringResource(R.string.settings_default_speed),
                summary = stringResource(R.string.settings_default_speed_summary),
                valueText = SettingsStore.formatSpeed(state.defaultSpeed),
                iconRes = R.drawable.ic_speed,
                onClick = { activePicker = ActiveSingleChoicePicker.DEFAULT_SPEED }
            )
        )
        add(
            SettingsRowDef(
                key = "download_quality",
                title = stringResource(R.string.settings_download_quality),
                summary = stringResource(R.string.settings_download_quality_summary),
                valueText = SettingsStore.formatDownloadQuality(state.downloadQuality),
                iconRes = R.drawable.ic_download,
                onClick = { activePicker = ActiveSingleChoicePicker.DOWNLOAD_QUALITY }
            )
        )
        add(
            SettingsRowDef(
                key = "data_saver",
                title = stringResource(R.string.settings_data_saver),
                summary = stringResource(R.string.settings_data_saver_summary),
                iconRes = R.drawable.ic_stats,
                isSwitch = true,
                checked = state.dataSaverEnabled,
                onCheckedChange = actions::onSetDataSaver
            )
        )
        add(
            SettingsRowDef(
                key = "long_press_enable",
                title = stringResource(R.string.settings_long_press_enable),
                summary = stringResource(R.string.settings_long_press_summary),
                iconRes = R.drawable.ic_fast_forward,
                isSwitch = true,
                checked = state.longPressEnabled,
                onCheckedChange = actions::onSetLongPressEnabled
            )
        )
        add(
            SettingsRowDef(
                key = "long_press_speed",
                title = stringResource(R.string.settings_long_press_speed),
                summary = stringResource(R.string.settings_long_press_summary),
                valueText = SettingsStore.formatSpeed(state.longPressSpeed),
                iconRes = R.drawable.ic_speed,
                enabled = state.longPressEnabled,
                onClick = { if (state.longPressEnabled) activePicker = ActiveSingleChoicePicker.LONG_PRESS_SPEED }
            )
        )
        add(
            SettingsRowDef(
                key = "long_press_sticky",
                title = stringResource(R.string.settings_long_press_sticky),
                summary = stringResource(R.string.settings_long_press_sticky_summary),
                iconRes = R.drawable.ic_loop,
                enabled = state.longPressEnabled,
                isSwitch = true,
                checked = state.longPressSticky,
                onCheckedChange = actions::onSetLongPressSticky
            )
        )
        add(
            SettingsRowDef(
                key = "pip",
                title = stringResource(R.string.settings_pip_enable),
                summary = stringResource(R.string.settings_pip_summary),
                iconRes = R.drawable.ic_pip,
                isSwitch = true,
                checked = state.pipEnabled,
                onCheckedChange = actions::onSetPipEnabled
            )
        )
        if (!state.isArabicEdition) {
            add(
                SettingsRowDef(
                    key = "admin",
                    title = stringResource(R.string.settings_admin_title),
                    summary = stringResource(R.string.settings_admin_summary),
                    iconRes = R.drawable.ic_lock,
                    onClick = { activeTextPrompt = ActiveTextPrompt.ADMIN_PIN }
                )
            )
            if (state.adminUnlocked) {
                add(
                    SettingsRowDef(
                        key = "adult_toggle",
                        title = stringResource(R.string.settings_adult_show),
                        summary = stringResource(R.string.settings_adult_show_summary),
                        iconRes = R.drawable.ic_lock,
                        isSwitch = true,
                        checked = state.adultEnabled,
                        onCheckedChange = actions::onSetAdultEnabled
                    )
                )
            }
        }
        add(
            SettingsRowDef(
                key = "auto_next",
                title = stringResource(R.string.auto_next_title),
                summary = stringResource(R.string.auto_next_summary),
                iconRes = R.drawable.ic_next_episode,
                isSwitch = true,
                checked = state.autoNextEnabled,
                onCheckedChange = actions::onSetAutoNext
            )
        )
        add(
            SettingsRowDef(
                key = "auto_dnd",
                title = stringResource(R.string.auto_dnd_title),
                summary = stringResource(R.string.auto_dnd_summary),
                iconRes = R.drawable.ic_sleep,
                isSwitch = true,
                checked = state.autoDndEnabled,
                onCheckedChange = actions::onSetAutoDnd
            )
        )
        add(
            SettingsRowDef(
                key = "action_mirrors",
                title = stringResource(R.string.settings_action_mirrors),
                summary = stringResource(R.string.settings_action_mirrors_summary),
                iconRes = R.drawable.ic_vpn,
                isSwitch = true,
                checked = state.actionMirrorsAllowed,
                onCheckedChange = actions::onSetActionMirrors
            )
        )
    }.filter { matches(it.title, it.summary, it.valueText) }

    val gestureRows = if (!categoryVisible(SettingsCategory.GESTURES)) emptyList() else listOf(
        SettingsRowDef(
            key = "double_tap_enable",
            title = stringResource(R.string.settings_double_tap_enable),
            summary = stringResource(R.string.settings_double_tap_summary),
            iconRes = R.drawable.ic_forward_10,
            isSwitch = true,
            checked = state.doubleTapEnabled,
            onCheckedChange = actions::onSetDoubleTapEnabled
        ),
        SettingsRowDef(
            key = "double_tap_seconds",
            title = stringResource(R.string.settings_double_tap_seconds),
            summary = stringResource(R.string.settings_double_tap_summary),
            valueText = SettingsStore.formatSeconds(state.doubleTapSeconds),
            iconRes = R.drawable.ic_rewind_10,
            enabled = state.doubleTapEnabled,
            onClick = { if (state.doubleTapEnabled) activePicker = ActiveSingleChoicePicker.DOUBLE_TAP_SECONDS }
        ),
        SettingsRowDef(
            key = "brightness_gesture",
            title = stringResource(R.string.settings_brightness_gesture),
            summary = stringResource(R.string.settings_brightness_gesture_summary),
            iconRes = R.drawable.ic_brightness,
            isSwitch = true,
            checked = state.brightnessGestureEnabled,
            onCheckedChange = actions::onSetBrightnessGesture
        ),
        SettingsRowDef(
            key = "volume_gesture",
            title = stringResource(R.string.settings_volume_gesture),
            summary = stringResource(R.string.settings_volume_gesture_summary),
            iconRes = R.drawable.ic_audio,
            isSwitch = true,
            checked = state.volumeGestureEnabled,
            onCheckedChange = actions::onSetVolumeGesture
        ),
        SettingsRowDef(
            key = "scrub_enable",
            title = stringResource(R.string.settings_scrub_enable),
            summary = stringResource(R.string.settings_scrub_summary),
            iconRes = R.drawable.ic_fast_forward,
            isSwitch = true,
            checked = state.scrubEnabled,
            onCheckedChange = actions::onSetScrubEnabled
        ),
        SettingsRowDef(
            key = "scrub_window",
            title = stringResource(R.string.settings_scrub_window),
            summary = stringResource(R.string.settings_scrub_window_summary),
            valueText = SettingsStore.formatScrubWindow(state.scrubWindowSeconds),
            iconRes = R.drawable.ic_speed,
            enabled = state.scrubEnabled,
            onClick = { if (state.scrubEnabled) activePicker = ActiveSingleChoicePicker.SCRUB_WINDOW }
        )
    ).filter { matches(it.title, it.summary, it.valueText) }

    val subStyleRows = if (!categoryVisible(SettingsCategory.SUBTITLES)) emptyList() else listOf(
        SettingsRowDef(
            key = "sub_size",
            title = stringResource(R.string.settings_sub_size),
            summary = "",
            valueText = SettingsStore.formatSubSize(state.subSizeSp),
            iconRes = R.drawable.ic_subtitle,
            onClick = { activePicker = ActiveSingleChoicePicker.SUB_SIZE }
        ),
        SettingsRowDef(
            key = "sub_color",
            title = stringResource(R.string.settings_sub_color),
            summary = "",
            valueText = SettingsStore.formatSubColor(state.subColorInt),
            iconRes = R.drawable.ic_palette,
            colorDot = Color(state.subColorInt),
            onClick = { activePicker = ActiveSingleChoicePicker.SUB_COLOR }
        ),
        SettingsRowDef(
            key = "sub_bg",
            title = stringResource(R.string.settings_sub_bg),
            summary = "",
            valueText = SettingsStore.formatSubBgAlpha(state.subBgAlpha),
            iconRes = R.drawable.ic_subtitle,
            onClick = { activePicker = ActiveSingleChoicePicker.SUB_BG }
        )
    ).filter { matches(it.title, it.valueText) }

    val openSubsMasked = if (state.openSubsApiKey.isNotEmpty()) {
        if (state.openSubsApiKey.length > 6) state.openSubsApiKey.substring(0, 4) + "..." else state.openSubsApiKey
    } else stringResource(R.string.ui_unset)

    val deepSeekMasked = if (state.deepSeekApiKey.isNotEmpty()) {
        if (state.deepSeekApiKey.length > 6) state.deepSeekApiKey.substring(0, 4) + "..." else state.deepSeekApiKey
    } else stringResource(R.string.ui_unset)

    val subtitleRows = if (state.isArabicEdition || !categoryVisible(SettingsCategory.SUBTITLES)) emptyList() else listOf(
        SettingsRowDef(
            key = "opensubs_key",
            title = stringResource(R.string.settings_opensubs_key_title),
            summary = stringResource(R.string.settings_opensubs_key_summary),
            valueText = openSubsMasked,
            iconRes = R.drawable.ic_subtitle,
            onClick = { activeTextPrompt = ActiveTextPrompt.OPENSUBS_KEY }
        ),
        SettingsRowDef(
            key = "opensubs_account",
            title = stringResource(R.string.settings_opensubs_account_title),
            summary = stringResource(R.string.settings_opensubs_account_summary),
            valueText = state.openSubsAccountStatus,
            iconRes = R.drawable.ic_stremio_account,
            onClick = {
                if (state.openSubsApiKey.trim().isEmpty()) {
                    activeTextPrompt = ActiveTextPrompt.OPENSUBS_KEY
                } else {
                    showOpenSubsAccountDialog = true
                }
            }
        ),
        SettingsRowDef(
            key = "opensubs_autoload",
            title = stringResource(R.string.settings_opensubs_autoload_title),
            summary = stringResource(R.string.settings_opensubs_autoload_summary),
            iconRes = R.drawable.ic_subtitle,
            isSwitch = true,
            checked = state.openSubsAutoLoad,
            onCheckedChange = actions::onSetOpenSubsAutoLoad
        ),
        SettingsRowDef(
            key = "deepseek_key",
            title = stringResource(R.string.settings_deepseek_key),
            summary = stringResource(R.string.settings_deepseek_key_summary),
            valueText = deepSeekMasked,
            iconRes = R.drawable.ic_summary,
            onClick = { activeTextPrompt = ActiveTextPrompt.DEEPSEEK_KEY }
        )
    ).filter { matches(it.title, it.summary, it.valueText) }

    val syncRows = if (state.isArabicEdition || !categoryVisible(SettingsCategory.SYNC_TOOLS)) emptyList() else listOf(
        SettingsRowDef(
            key = "cloud_sync",
            title = stringResource(R.string.cloud_sync_enable_title),
            summary = stringResource(R.string.cloud_sync_enable_summary),
            iconRes = R.drawable.ic_refresh,
            isSwitch = true,
            checked = state.cloudSyncEnabled,
            onCheckedChange = actions::onSetCloudSyncEnabled
        ),
        SettingsRowDef(
            key = "sync_now",
            title = stringResource(R.string.sync_now),
            summary = state.lastSyncText,
            iconRes = R.drawable.ic_refresh,
            onClick = {
                if (!state.cloudSyncEnabled) {
                    showEnableSyncDialog = true
                } else {
                    actions.onSyncNow(false)
                }
            }
        )
    ).filter { matches(it.title, it.summary) }

    val toolsRows = if (!categoryVisible(SettingsCategory.SYNC_TOOLS)) emptyList() else buildList {
        add(
            SettingsRowDef(
                key = "stremio_addons",
                title = stringResource(R.string.stremio_addons_title),
                summary = state.stremioAddonsValue,
                iconRes = R.drawable.ic_stremio,
                onClick = actions::onOpenStremioAddons
            )
        )
        add(
            SettingsRowDef(
                key = "lan_sync",
                title = stringResource(R.string.settings_lan_sync_title),
                summary = stringResource(R.string.settings_lan_sync_subtitle),
                iconRes = R.drawable.ic_refresh,
                onClick = actions::onOpenLanSync
            )
        )
        add(
            SettingsRowDef(
                key = "trakt",
                title = stringResource(R.string.settings_trakt_title),
                summary = state.traktValue,
                iconRes = R.drawable.ic_tv,
                onClick = actions::onOpenTrakt
            )
        )
        add(
            SettingsRowDef(
                key = "diagnostics",
                title = stringResource(R.string.settings_diag_title),
                summary = stringResource(R.string.settings_diag_summary),
                iconRes = R.drawable.ic_stats,
                onClick = actions::onOpenDiagnostics
            )
        )
        if (!state.isArabicEdition) {
            add(
                SettingsRowDef(
                    key = "epg",
                    title = stringResource(R.string.settings_epg_title),
                    summary = state.epgValue,
                    iconRes = R.drawable.ic_live,
                    onClick = actions::onOpenEpg
                )
            )
            add(
                SettingsRowDef(
                    key = "episode_alerts",
                    title = stringResource(R.string.settings_alerts_title),
                    summary = stringResource(R.string.settings_alerts_summary),
                    iconRes = R.drawable.ic_series,
                    isSwitch = true,
                    checked = state.episodeAlertsEnabled,
                    onCheckedChange = actions::onSetEpisodeAlerts
                )
            )
        }
        add(
            SettingsRowDef(
                key = "backup",
                title = stringResource(R.string.settings_backup_title),
                summary = state.backupSummaryValue,
                iconRes = R.drawable.ic_download,
                onClick = { showBackupSheet = true }
            )
        )
        add(
            SettingsRowDef(
                key = "backup_enc_export",
                title = stringResource(R.string.settings_backup_enc_export_title),
                summary = stringResource(R.string.settings_backup_enc_export_summary),
                iconRes = R.drawable.ic_lock,
                onClick = { showEncExportDialog = true }
            )
        )
        add(
            SettingsRowDef(
                key = "backup_enc_restore",
                title = stringResource(R.string.settings_backup_enc_restore_title),
                summary = stringResource(R.string.settings_backup_enc_restore_summary),
                iconRes = R.drawable.ic_lock,
                onClick = actions::onRestoreBackupSaf
            )
        )
        if (!state.isArabicEdition) {
            add(
                SettingsRowDef(
                    key = "ytdlp",
                    title = stringResource(R.string.settings_ytdlp_title),
                    summary = stringResource(R.string.settings_ytdlp_summary),
                    valueText = state.ytdlpVersion,
                    iconRes = R.drawable.ic_refresh,
                    onClick = { showYtdlpDialog = true }
                )
            )
        }
    }.filter { matches(it.title, it.summary, it.valueText) }

    val anyVisible = statsMatches || appearanceMatches || playbackRows.isNotEmpty() ||
        gestureRows.isNotEmpty() || subStyleRows.isNotEmpty() || subtitleRows.isNotEmpty() ||
        syncRows.isNotEmpty() || toolsRows.isNotEmpty()

    MyPlyrCinemaScreenBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .homeUxCutoutHorizontal()
        ) {
            MyPlyrTopBar(
                title = stringResource(R.string.settings),
                onBack = actions::onBack
            )

            Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                MyPlyrSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = stringResource(R.string.settings_search_hint)
                )
            }

            AnimatedVisibility(visible = normQuery.isEmpty()) {
                MyPlyrFilterChipRow(
                    items = listOf(
                        SettingsCategory.ALL to stringResource(R.string.settings_cat_all),
                        SettingsCategory.APPEARANCE to stringResource(R.string.settings_cat_appearance),
                        SettingsCategory.PLAYBACK to stringResource(R.string.settings_cat_playback),
                        SettingsCategory.GESTURES to stringResource(R.string.settings_cat_gestures),
                        SettingsCategory.SUBTITLES to stringResource(R.string.settings_cat_subtitles),
                        SettingsCategory.SYNC_TOOLS to stringResource(R.string.settings_cat_sync_tools)
                    ),
                    selected = selectedCategory,
                    onSelect = { selectedCategory = it },
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier.padding(vertical = 6.dp)
                )
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(spanCount),
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding(),
                contentPadding = PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    top = 6.dp,
                    bottom = 24.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (statsMatches) {
                    item(span = { GridItemSpan(spanCount) }, key = "stats_dashboard") {
                        SettingsStatsDashboardCard(
                            watchTimeText = state.statsWatchTimeText,
                            watchedText = state.statsWatchedText,
                            cacheSummaryText = state.cacheSummaryText,
                            isCleaning = state.isCleaningCache,
                            onCleanCache = actions::onCleanCache
                        )
                    }
                }

                if (appearanceMatches) {
                    item(span = { GridItemSpan(spanCount) }, key = "sec_appearance") {
                        SettingsThemeShowcaseSection(
                            themeId = state.themeId,
                            themeName = themeNameStr,
                            themeDescription = themeDescStr,
                            onOpenPicker = actions::onOpenThemePicker
                        )
                    }
                }

                if (playbackRows.isNotEmpty()) {
                    item(key = "sec_playback") {
                        SettingsSectionCard(
                            title = stringResource(R.string.settings_section_playback),
                            rows = playbackRows
                        )
                    }
                }

                if (gestureRows.isNotEmpty()) {
                    item(key = "sec_gestures") {
                        SettingsSectionCard(
                            title = stringResource(R.string.settings_section_gestures),
                            rows = gestureRows
                        )
                    }
                }

                if (subStyleRows.isNotEmpty()) {
                    item(key = "sec_sub_style") {
                        SettingsSectionCard(
                            title = stringResource(R.string.settings_section_subtitle_style),
                            rows = subStyleRows,
                            headerContent = {
                                SubtitleLivePreviewBox(
                                    sizeSp = state.subSizeSp,
                                    textColor = Color(state.subColorInt),
                                    bgAlpha = state.subBgAlpha
                                )
                            }
                        )
                    }
                }

                if (subtitleRows.isNotEmpty()) {
                    item(key = "sec_subtitles") {
                        SettingsSectionCard(
                            title = stringResource(R.string.subtitle_title),
                            rows = subtitleRows
                        )
                    }
                }

                if (syncRows.isNotEmpty()) {
                    item(key = "sec_sync") {
                        SettingsSectionCard(
                            title = stringResource(R.string.settings_section_sync),
                            rows = syncRows
                        )
                    }
                }

                if (toolsRows.isNotEmpty()) {
                    item(key = "sec_tools") {
                        SettingsSectionCard(
                            title = stringResource(R.string.settings_section_tools),
                            rows = toolsRows
                        )
                    }
                }

                if (!anyVisible) {
                    item(span = { GridItemSpan(spanCount) }, key = "search_empty") {
                        MyPlyrEmptyStateCard(
                            iconRes = R.drawable.ic_search,
                            title = stringResource(R.string.settings_search_empty),
                            subtitle = "",
                            primaryLabel = stringResource(R.string.home_clear_search),
                            onPrimaryClick = {
                                searchQuery = ""
                                selectedCategory = SettingsCategory.ALL
                            }
                        )
                    }
                }

                item(span = { GridItemSpan(spanCount) }, key = "nav_spacer") {
                    Spacer(modifier = Modifier.navigationBarsPadding())
                }
            }
        }
    }

    // Single-Choice Pickers via Modern Modal Bottom Sheet
    when (activePicker) {
        ActiveSingleChoicePicker.DEFAULT_SPEED -> {
            val idx = SettingsStore.SPEED_OPTIONS.indexOfFirst {
                kotlin.math.abs(it - state.defaultSpeed) < 0.01f
            }.let { if (it >= 0) it else 2 }
            SettingsRadioPickerSheet(
                title = stringResource(R.string.settings_default_speed),
                labels = SettingsStore.SPEED_LABELS.toList(),
                selectedIndex = idx,
                onSelect = { i ->
                    actions.onSetDefaultSpeed(SettingsStore.SPEED_OPTIONS[i])
                    activePicker = null
                },
                onDismiss = { activePicker = null }
            )
        }
        ActiveSingleChoicePicker.DOWNLOAD_QUALITY -> {
            val idx = SettingsStore.DL_QUALITY_OPTIONS.indexOfFirst {
                it == state.downloadQuality
            }.coerceAtLeast(0)
            SettingsRadioPickerSheet(
                title = stringResource(R.string.settings_download_quality),
                labels = SettingsStore.DL_QUALITY_LABELS.toList(),
                selectedIndex = idx,
                onSelect = { i ->
                    actions.onSetDownloadQuality(SettingsStore.DL_QUALITY_OPTIONS[i])
                    activePicker = null
                },
                onDismiss = { activePicker = null }
            )
        }
        ActiveSingleChoicePicker.LONG_PRESS_SPEED -> {
            val idx = SettingsStore.SPEED_OPTIONS.indexOfFirst {
                kotlin.math.abs(it - state.longPressSpeed) < 0.01f
            }.let { if (it >= 0) it else 5 }
            SettingsRadioPickerSheet(
                title = stringResource(R.string.settings_long_press_speed),
                labels = SettingsStore.SPEED_LABELS.toList(),
                selectedIndex = idx,
                onSelect = { i ->
                    actions.onSetLongPressSpeed(SettingsStore.SPEED_OPTIONS[i])
                    activePicker = null
                },
                onDismiss = { activePicker = null }
            )
        }
        ActiveSingleChoicePicker.DOUBLE_TAP_SECONDS -> {
            val idx = SettingsStore.SEEK_SECONDS_OPTIONS.indexOfFirst {
                it == state.doubleTapSeconds
            }.let { if (it >= 0) it else 1 }
            SettingsRadioPickerSheet(
                title = stringResource(R.string.settings_double_tap_seconds),
                labels = SettingsStore.SEEK_SECONDS_LABELS.toList(),
                selectedIndex = idx,
                onSelect = { i ->
                    actions.onSetDoubleTapSeconds(SettingsStore.SEEK_SECONDS_OPTIONS[i])
                    activePicker = null
                },
                onDismiss = { activePicker = null }
            )
        }
        ActiveSingleChoicePicker.SCRUB_WINDOW -> {
            val idx = SettingsStore.SCRUB_WINDOW_OPTIONS.indexOfFirst {
                it == state.scrubWindowSeconds
            }.let { if (it >= 0) it else 1 }
            SettingsRadioPickerSheet(
                title = stringResource(R.string.settings_scrub_window),
                labels = SettingsStore.SCRUB_WINDOW_LABELS.toList(),
                selectedIndex = idx,
                onSelect = { i ->
                    actions.onSetScrubWindowSeconds(SettingsStore.SCRUB_WINDOW_OPTIONS[i])
                    activePicker = null
                },
                onDismiss = { activePicker = null }
            )
        }
        ActiveSingleChoicePicker.SUB_SIZE -> {
            val idx = SettingsStore.SUB_SIZE_OPTIONS.indexOfFirst {
                it == state.subSizeSp
            }.let { if (it >= 0) it else 1 }
            SettingsRadioPickerSheet(
                title = stringResource(R.string.settings_sub_size),
                labels = SettingsStore.SUB_SIZE_LABELS.toList(),
                selectedIndex = idx,
                onSelect = { i ->
                    actions.onSetSubSize(SettingsStore.SUB_SIZE_OPTIONS[i])
                    activePicker = null
                },
                onDismiss = { activePicker = null }
            )
        }
        ActiveSingleChoicePicker.SUB_COLOR -> {
            val idx = SettingsStore.SUB_COLOR_OPTIONS.indexOfFirst {
                it == state.subColorInt
            }.coerceAtLeast(0)
            SettingsRadioPickerSheet(
                title = stringResource(R.string.settings_sub_color),
                labels = SettingsStore.SUB_COLOR_LABELS.toList(),
                selectedIndex = idx,
                colorSwatches = SettingsStore.SUB_COLOR_OPTIONS.map { Color(it) },
                onSelect = { i ->
                    actions.onSetSubColor(SettingsStore.SUB_COLOR_OPTIONS[i])
                    activePicker = null
                },
                onDismiss = { activePicker = null }
            )
        }
        ActiveSingleChoicePicker.SUB_BG -> {
            val idx = SettingsStore.SUB_BG_ALPHA_OPTIONS.indexOfFirst {
                it == state.subBgAlpha
            }.let { if (it >= 0) it else 1 }
            SettingsRadioPickerSheet(
                title = stringResource(R.string.settings_sub_bg),
                labels = SettingsStore.SUB_BG_ALPHA_LABELS.toList(),
                selectedIndex = idx,
                onSelect = { i ->
                    actions.onSetSubBgAlpha(SettingsStore.SUB_BG_ALPHA_OPTIONS[i])
                    activePicker = null
                },
                onDismiss = { activePicker = null }
            )
        }
        null -> Unit
    }

    // Text Prompts
    when (activeTextPrompt) {
        ActiveTextPrompt.DEEPSEEK_KEY -> {
            SettingsTextInputDialog(
                title = stringResource(R.string.settings_deepseek_key),
                message = stringResource(R.string.settings_deepseek_key_summary),
                initialValue = state.deepSeekApiKey,
                hint = "sk-...",
                confirmLabel = stringResource(R.string.save),
                onConfirm = { valStr ->
                    actions.onSetDeepSeekApiKey(valStr)
                    activeTextPrompt = null
                },
                onDismiss = { activeTextPrompt = null }
            )
        }
        ActiveTextPrompt.OPENSUBS_KEY -> {
            SettingsTextInputDialog(
                title = stringResource(R.string.settings_opensubs_key_title),
                message = stringResource(R.string.settings_opensubs_key_summary),
                initialValue = state.openSubsApiKey,
                hint = stringResource(R.string.settings_opensubs_key_hint),
                confirmLabel = stringResource(R.string.save),
                onConfirm = { valStr ->
                    actions.onSetOpenSubsApiKey(valStr)
                    activeTextPrompt = null
                },
                onDismiss = { activeTextPrompt = null }
            )
        }
        ActiveTextPrompt.ADMIN_PIN -> {
            SettingsTextInputDialog(
                title = stringResource(R.string.settings_admin_title),
                message = null,
                initialValue = "",
                hint = "••••",
                isNumericPassword = true,
                confirmLabel = stringResource(R.string.admin_open),
                dismissLabel = stringResource(R.string.admin_cancel),
                onConfirm = { pin ->
                    actions.onCheckAdminPin(pin)
                    activeTextPrompt = null
                },
                onDismiss = { activeTextPrompt = null }
            )
        }
        null -> Unit
    }

    if (showOpenSubsAccountDialog) {
        OpenSubsAccountDialog(
            initialUser = state.openSubsUsername,
            initialPass = state.openSubsPassword,
            hasSession = state.openSubsLoggedIn || state.openSubsUsername.isNotEmpty(),
            onLogin = { u, p ->
                showOpenSubsAccountDialog = false
                actions.onOpenSubsLogin(u, p)
            },
            onLogout = {
                showOpenSubsAccountDialog = false
                actions.onOpenSubsLogout()
            },
            onDismiss = { showOpenSubsAccountDialog = false }
        )
    }

    if (showBackupSheet) {
        HomeUxModalSheet(
            title = stringResource(R.string.backup_dialog_title),
            subtitle = bidiLtr(state.backupSummaryValue),
            onDismiss = { showBackupSheet = false }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.settings_backup_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant
                )
                HomeUxSheetActionRow(
                    label = stringResource(R.string.backup_export_saf),
                    iconRes = R.drawable.ic_download,
                    onClick = {
                        showBackupSheet = false
                        actions.onExportBackupSaf()
                    }
                )
                HomeUxSheetActionRow(
                    label = stringResource(R.string.backup_restore_saf),
                    iconRes = R.drawable.ic_refresh,
                    onClick = {
                        showBackupSheet = false
                        actions.onRestoreBackupSaf()
                    }
                )
            }
        }
    }

    if (showEncExportDialog) {
        EncryptedExportPasswordDialog(
            onConfirm = { pw ->
                showEncExportDialog = false
                actions.onExportEncryptedSaf(pw)
            },
            onDismiss = { showEncExportDialog = false }
        )
    }

    activeDecryptBytes?.let { bytes ->
        SettingsTextInputDialog(
            title = stringResource(R.string.backup_enc_restore_dialog_title),
            message = null,
            initialValue = "",
            hint = stringResource(R.string.backup_enc_password_hint),
            isPassword = true,
            confirmLabel = stringResource(R.string.backup_enc_unlock_ok),
            dismissLabel = stringResource(R.string.backup_cancel),
            onConfirm = { pw ->
                if (pw.isNotEmpty()) {
                    activeDecryptBytes = null
                    actions.onDecryptBackupWithPassword(bytes, pw)
                }
            },
            onDismiss = { activeDecryptBytes = null }
        )
    }

    activeRestoreConfirm?.let { (root, c) ->
        val summary = buildString {
            append(T.tr("محتوى النسخة (صيغة ", "Backup content (format ")).append(root.optInt("format", 2)).append("):\n")
            append(T.tr("• الاشتراكات: ", "• Subscriptions: ")).append(c.subscriptions).append('\n')
            append(T.tr("• المفضلة: ", "• Favorites: ")).append(c.favorites + c.favoritesBySub).append('\n')
            append(T.tr("• السجل: ", "• History: ")).append(c.history).append('\n')
            append(T.tr("• الباقات المخصصة: ", "• Custom bouquets: ")).append(c.bouquets).append('\n')
            append(T.tr("• الروابط: ", "• Links: ")).append(c.links)
            if (c.stremioAddons > 0 || c.stremioLibrary > 0) {
                append("\n• Stremio: ").append(c.stremioAddons).append(T.tr(" إضافات / ", " addons / "))
                    .append(c.stremioLibrary).append(T.tr(" مكتبة", " library"))
            }
        }
        AlertDialog(
            onDismissRequest = { activeRestoreConfirm = null },
            shape = RoundedCornerShape(26.dp),
            containerColor = colorScheme.surfaceContainerLow,
            title = { Text(stringResource(R.string.backup_restore_confirm_title), style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(summary, style = MaterialTheme.typography.bodyMedium, color = colorScheme.onSurfaceVariant)
                    Button(
                        onClick = {
                            activeRestoreConfirm = null
                            actions.onConfirmRestoreBackup(root, true)
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colorScheme.primary,
                            contentColor = contrastForegroundFor(colorScheme.primary)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.backup_restore_mode_merge))
                    }
                    OutlinedButton(
                        onClick = {
                            activeRestoreConfirm = null
                            actions.onConfirmRestoreBackup(root, false)
                        },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.backup_restore_mode_replace), color = extras.danger)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activeRestoreConfirm = null }) {
                    Text(stringResource(R.string.backup_cancel))
                }
            }
        )
    }

    if (showCrcError) {
        AlertDialog(
            onDismissRequest = { showCrcError = false },
            shape = RoundedCornerShape(26.dp),
            containerColor = colorScheme.surfaceContainerLow,
            title = { Text(stringResource(R.string.backup_crc_fail_title), style = MaterialTheme.typography.titleMedium) },
            text = { Text(stringResource(R.string.backup_crc_fail_message), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                Button(onClick = { showCrcError = false }, shape = CircleShape) {
                    Text(stringResource(android.R.string.ok))
                }
            }
        )
    }

    if (showEnableSyncDialog) {
        MyPlyrConfirmDialog(
            title = stringResource(R.string.cloud_sync_enable_title),
            message = stringResource(R.string.cloud_sync_disabled_prompt),
            confirmText = stringResource(android.R.string.ok),
            onConfirm = {
                showEnableSyncDialog = false
                actions.onSyncNow(true)
            },
            onDismiss = { showEnableSyncDialog = false }
        )
    }

    if (showYtdlpDialog) {
        MyPlyrConfirmDialog(
            title = stringResource(R.string.settings_ytdlp_title),
            message = stringResource(R.string.settings_ytdlp_dialog_msg, bidiLtr(state.ytdlpVersion)),
            confirmText = stringResource(R.string.settings_ytdlp_update_now),
            onConfirm = {
                showYtdlpDialog = false
                actions.onUpdateYtdlp()
            },
            onDismiss = { showYtdlpDialog = false }
        )
    }
}

@Composable
private fun SettingsStatsDashboardCard(
    watchTimeText: String,
    watchedText: String,
    cacheSummaryText: String,
    isCleaning: Boolean,
    onCleanCache: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val hostView = LocalView.current

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = blendSurfaceColor(colorScheme.surfaceContainerHigh, colorScheme.primary, 0.08f),
        border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.28f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_stats_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = !isCleaning) {
                            UiPolish.performLightHaptic(hostView)
                            onCleanCache()
                        },
                    shape = CircleShape,
                    color = colorScheme.primary.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.38f))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .alpha(if (isCleaning) 0.7f else 1f)
                            .padding(horizontal = 13.dp, vertical = 7.dp)
                    ) {
                        if (isCleaning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(13.dp),
                                strokeWidth = 2.dp,
                                color = colorScheme.primary
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_delete),
                                contentDescription = null,
                                tint = colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = stringResource(
                                if (isCleaning) R.string.settings_cache_cleaning else R.string.settings_cache_clean_btn
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.primary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HomeUxStatTile(
                    value = watchTimeText,
                    label = stringResource(R.string.settings_stats_watch_time_label),
                    iconRes = R.drawable.ic_history,
                    accentColor = colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                HomeUxStatTile(
                    value = watchedText,
                    label = stringResource(R.string.settings_stats_library_label),
                    iconRes = R.drawable.ic_series,
                    accentColor = extras.info,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_stats),
                        contentDescription = null,
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = bidiLtr(cacheSummaryText),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsThemeShowcaseSection(
    themeId: String,
    themeName: String,
    themeDescription: String,
    onOpenPicker: () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val spec = remember(themeId, context) {
        MyPlyrComposeThemeDefaults.specFor(themeId, context)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        MyPlyrSectionHeader(
            title = stringResource(R.string.settings_section_appearance),
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        MyPlyrPressableCard(
            onClick = onOpenPicker,
            shape = RoundedCornerShape(22.dp),
            containerColor = colorScheme.surfaceContainerLow,
            borderColor = colorScheme.primary.copy(alpha = 0.35f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Miniature live theme UI card preview
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = spec.palette.background,
                    border = BorderStroke(1.dp, spec.palette.accent.copy(alpha = 0.6f)),
                    modifier = Modifier.size(width = 76.dp, height = 56.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(7.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(16.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(spec.palette.surface)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(7.dp)
                                    .clip(CircleShape)
                                    .background(spec.palette.surface)
                            )
                            Box(
                                modifier = Modifier
                                    .size(width = 20.dp, height = 10.dp)
                                    .clip(CircleShape)
                                    .background(spec.palette.accent)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.home_settings_theme_title),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = colorScheme.onSurface
                        )
                        MyPlyrBadgePill(
                            text = stringResource(R.string.settings_theme_active_badge),
                            containerColor = colorScheme.primary.copy(alpha = 0.14f),
                            contentColor = colorScheme.primary
                        )
                    }
                    Text(
                        text = "$themeName · $themeDescription",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Icon(
                    painter = painterResource(R.drawable.ic_chevron_end),
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun SubtitleLivePreviewBox(
    sizeSp: Int,
    textColor: Color,
    bgAlpha: Int
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val alphaPct = ((bgAlpha.coerceIn(0, 255) * 100f) / 255f).toInt()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .aspectRatio(16f / 7.5f)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF0A101D),
                        Color(0xFF152238),
                        Color(0xFF090D16)
                    )
                )
            )
            .border(1.dp, colorScheme.outlineVariant, RoundedCornerShape(18.dp))
    ) {
        // Subtle cinema spotlight glow inside preview frame
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            colorScheme.primary.copy(alpha = 0.16f),
                            Color.Transparent
                        )
                    )
                )
        )

        Surface(
            shape = CircleShape,
            color = Color(0xAA070A10),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
        ) {
            Text(
                text = bidiLtr(stringResource(R.string.settings_sub_preview_chip, sizeSp, alphaPct)),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = extras.onScrimSecondary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }

        Surface(
            shape = RoundedCornerShape(8.dp),
            color = Color.Black.copy(alpha = (bgAlpha / 255f).coerceIn(0f, 1f)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 12.dp, vertical = 14.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_sub_preview_sample),
                color = textColor,
                fontSize = sizeSp.coerceIn(13, 24).sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    rows: List<SettingsRowDef>,
    headerContent: (@Composable () -> Unit)? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        MyPlyrSectionHeader(
            title = title,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (headerContent != null) {
                    headerContent()
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = colorScheme.outlineVariant
                    )
                }
                rows.forEachIndexed { index, row ->
                    SettingsRowItem(row = row)
                    if (index < rows.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = colorScheme.outlineVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsRowItem(row: SettingsRowDef) {
    val colorScheme = MaterialTheme.colorScheme
    val hostView = LocalView.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (row.enabled) 1f else 0.45f)
            .clickable(enabled = row.enabled) {
                UiPolish.performLightHaptic(hostView)
                if (row.isSwitch) {
                    row.onCheckedChange?.invoke(!row.checked)
                } else {
                    row.onClick()
                }
            }
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            modifier = Modifier.size(38.dp),
            shape = RoundedCornerShape(11.dp),
            color = colorScheme.surfaceContainerHigh
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(row.iconRes),
                    contentDescription = null,
                    tint = colorScheme.primary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.title,
                style = MaterialTheme.typography.titleSmall,
                color = colorScheme.onSurface
            )
            if (row.summary.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = bidiLtr(row.summary),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.width(10.dp))

        if (row.isSwitch) {
            Switch(
                checked = row.checked,
                onCheckedChange = if (row.enabled) { checked ->
                    UiPolish.performLightHaptic(hostView)
                    row.onCheckedChange?.invoke(checked)
                } else null,
                enabled = row.enabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = contrastForegroundFor(colorScheme.primary),
                    checkedTrackColor = colorScheme.primary
                )
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row.colorDot?.let { dot ->
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(dot)
                            .border(
                                1.dp,
                                if (dot.luminance() > 0.6f) Color(0x440F172A) else Color(0x55FFFFFF),
                                CircleShape
                            )
                    )
                }
                if (row.valueText.isNotEmpty()) {
                    Surface(
                        shape = CircleShape,
                        color = colorScheme.primary.copy(alpha = 0.12f),
                        modifier = Modifier.widthIn(max = 156.dp)
                    ) {
                        Text(
                            text = bidiLtr(row.valueText),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_end),
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingsRadioPickerSheet(
    title: String,
    labels: List<String>,
    selectedIndex: Int,
    colorSwatches: List<Color>? = null,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    HomeUxModalSheet(
        title = title,
        onDismiss = onDismiss
    ) {
        HomeUxSheetRadioList(
            options = labels,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            colorSwatches = colorSwatches
        )
    }
}

@Composable
private fun SettingsTextInputDialog(
    title: String,
    message: String?,
    initialValue: String,
    hint: String,
    isPassword: Boolean = false,
    isNumericPassword: Boolean = false,
    confirmLabel: String,
    dismissLabel: String = stringResource(R.string.cancel),
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember(initialValue) { mutableStateOf(initialValue) }
    MyPlyrFormDialog(
        title = title,
        subtitle = message,
        confirmText = confirmLabel,
        dismissText = dismissLabel,
        onConfirm = { onConfirm(text.trim()) },
        onDismiss = onDismiss
    ) {
        if (!isPassword && !isNumericPassword) {
            MyPlyrTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = hint,
                isLtrValue = true
            )
        } else {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(hint) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                shape = RoundedCornerShape(16.dp),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = if (isNumericPassword) {
                    KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                } else {
                    KeyboardOptions.Default
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun OpenSubsAccountDialog(
    initialUser: String,
    initialPass: String,
    hasSession: Boolean,
    onLogin: (String, String) -> Unit,
    onLogout: () -> Unit,
    onDismiss: () -> Unit
) {
    var user by remember(initialUser) { mutableStateOf(initialUser) }
    var pass by remember(initialPass) { mutableStateOf(initialPass) }

    MyPlyrFormDialog(
        title = stringResource(R.string.settings_opensubs_account_title),
        subtitle = stringResource(R.string.settings_opensubs_account_summary),
        confirmText = stringResource(R.string.settings_opensubs_login_btn),
        onConfirm = { onLogin(user.trim(), pass) },
        onDismiss = onDismiss
    ) {
        MyPlyrTextField(
            value = user,
            onValueChange = { user = it },
            label = stringResource(R.string.settings_opensubs_username_hint),
            isLtrValue = true,
            leadingIconRes = R.drawable.ic_stremio_account
        )
        OutlinedTextField(
            value = pass,
            onValueChange = { pass = it },
            label = { Text(stringResource(R.string.settings_opensubs_password_hint)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
            visualTransformation = PasswordVisualTransformation(),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        if (hasSession) {
            TextButton(onClick = onLogout) {
                Text(
                    text = stringResource(R.string.settings_opensubs_logout_btn),
                    color = MyPlyrThemeExtras.colors.danger
                )
            }
        }
    }
}

@Composable
private fun EncryptedExportPasswordDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var pw by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }

    val errEmpty = stringResource(R.string.backup_enc_password_empty)
    val errShort = stringResource(R.string.backup_enc_password_short)
    val errMismatch = stringResource(R.string.backup_enc_password_mismatch)

    MyPlyrFormDialog(
        title = stringResource(R.string.backup_enc_export_dialog_title),
        confirmText = stringResource(R.string.backup_enc_export_ok),
        dismissText = stringResource(R.string.backup_cancel),
        onConfirm = {
            when {
                pw.isEmpty() -> err = errEmpty
                pw.length < 4 -> err = errShort
                pw != confirm -> err = errMismatch
                else -> onConfirm(pw)
            }
        },
        onDismiss = onDismiss
    ) {
        OutlinedTextField(
            value = pw,
            onValueChange = {
                pw = it
                err = null
            },
            label = { Text(stringResource(R.string.backup_enc_password_hint)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
            visualTransformation = PasswordVisualTransformation(),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = confirm,
            onValueChange = {
                confirm = it
                err = null
            },
            label = { Text(stringResource(R.string.backup_enc_password_confirm_hint)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
            visualTransformation = PasswordVisualTransformation(),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        AnimatedVisibility(visible = err != null, enter = fadeIn(), exit = fadeOut()) {
            Text(
                text = err.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MyPlyrThemeExtras.colors.danger
            )
        }
    }
}
