package com.myplyr.mobile.compose

import androidx.annotation.DrawableRes
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myplyr.mobile.HealthCheck
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.myplyr.mobile.i18n.T

data class DiagnosticsRowUi(
    val label: String,
    val level: Int,
    val levelLabel: String,
    val value: String,
    val hint: String
)

data class DiagnosticsUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val isChecking: Boolean = true,
    val progressText: String? = null,
    val summaryHeadline: String = T.tr("جارٍ الفحص…", "Running checks…"),
    val summaryStatsLine: String = "",
    val rows: List<DiagnosticsRowUi> = emptyList(),
    val okCount: Int = 0,
    val warnCount: Int = 0,
    val errorCount: Int = 0,
    val lastCheckFormatted: String = ""
)

interface DiagnosticsActions {
    fun onBack()
    fun onRefresh()
    fun onCopyReport()
    fun onSendCrashReport()
    fun onClearCrashLog()
}

class DiagnosticsComposeController internal constructor(
    private val uiState: MutableState<DiagnosticsUiState>
) {
    fun updateState(newState: DiagnosticsUiState) {
        uiState.value = newState
    }
}

object DiagnosticsComposeHost {

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: DiagnosticsUiState,
        actions: DiagnosticsActions
    ): DiagnosticsComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                DiagnosticsComposeScreen(state = state, actions = actions)
            }
        }
        return DiagnosticsComposeController(uiState)
    }

    @JvmStatic
    fun buildState(
        themeId: String,
        isChecking: Boolean,
        progressText: String?,
        rows: @JvmSuppressWildcards List<HealthCheck.Row?>?,
        lastCheckAt: Long
    ): DiagnosticsUiState {
        var ok = 0
        var warn = 0
        var error = 0
        val mapped = ArrayList<DiagnosticsRowUi>()
        if (rows != null) {
            for (r in rows) {
                if (r == null) continue
                when (r.level) {
                    HealthCheck.LEVEL_ERROR -> error++
                    HealthCheck.LEVEL_WARN -> warn++
                    else -> ok++
                }
                mapped.add(
                    DiagnosticsRowUi(
                        label = r.label.orEmpty(),
                        level = r.level,
                        levelLabel = HealthCheck.levelLabel(r.level),
                        value = r.value.orEmpty(),
                        hint = r.hint?.trim().orEmpty()
                    )
                )
            }
        }

        val headline = when {
            isChecking -> T.tr("جارٍ الفحص…", "Running checks…")
            error > 0 -> "يوجد $error بند بحاجة إصلاح"
            warn > 0 -> "التطبيق يعمل مع $warn تنبيه"
            else -> T.tr("كل الفحوص سليمة", "All checks passed")
        }
        val ts = if (lastCheckAt > 0L) {
            try {
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(lastCheckAt))
            } catch (_: Throwable) {
                ""
            }
        } else ""

        val statsLine = if (lastCheckAt > 0L) {
            "سليم: $ok  •  تحذير: $warn  •  خطأ: $error\nآخر فحص: $ts"
        } else {
            ""
        }

        return DiagnosticsUiState(
            themeId = MyPlyrComposeThemeDefaults.normalizeThemeId(themeId),
            isChecking = isChecking,
            progressText = progressText,
            summaryHeadline = headline,
            summaryStatsLine = statsLine,
            rows = mapped,
            okCount = ok,
            warnCount = warn,
            errorCount = error,
            lastCheckFormatted = ts
        )
    }
}

@DrawableRes
private fun subsystemIconFor(label: String): Int {
    val l = label.lowercase(Locale.ROOT)
    return when {
        l.contains("شبك") || l.contains("اتصال") -> R.drawable.ic_stats
        l.contains("iptv") || l.contains("بث") -> R.drawable.ic_tv
        l.contains("مسلسل") -> R.drawable.ic_series
        l.contains("مزامن") -> R.drawable.ic_refresh
        l.contains("عطل") || l.contains("أعطال") -> R.drawable.ic_summary
        l.contains("تخزين") || l.contains("مساح") || l.contains("بيان") -> R.drawable.ic_folder
        l.contains("تحميل") || l.contains("yt") -> R.drawable.ic_download
        else -> R.drawable.ic_stats
    }
}

@Composable
private fun DiagnosticsComposeScreen(
    state: DiagnosticsUiState,
    actions: DiagnosticsActions
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val config = LocalConfiguration.current
    val spanCount = homeUxGridSpan(config.screenWidthDp)
    val isCompactVerticalDock = config.screenWidthDp >= 600 || config.screenHeightDp < 520

    var showClearCrashConfirm by remember { mutableStateOf(false) }

    MyPlyrCinemaScreenBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .homeUxCutoutHorizontal()
        ) {
            MyPlyrTopBar(
                title = stringResource(R.string.settings_diag_title),
                onBack = actions::onBack,
                actions = {
                    MyPlyrCircleIconButton(
                        iconRes = R.drawable.ic_refresh,
                        contentDescription = stringResource(R.string.diag_refresh),
                        onClick = { if (!state.isChecking) actions.onRefresh() }
                    )
                }
            )

            LazyVerticalGrid(
                columns = GridCells.Fixed(spanCount),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Scrollable Summary Telemetry Hero (never crushes list on landscape)
                item(span = { GridItemSpan(spanCount) }, key = "diag_summary_hero") {
                    DiagnosticsSummaryHeroCard(state = state)
                }

                if (state.isChecking && state.rows.isEmpty()) {
                    item(span = { GridItemSpan(spanCount) }, key = "diag_shimmer") {
                        MyPlyrShimmerListPlaceholder(rowCount = 5)
                    }
                } else if (!state.isChecking && state.rows.isEmpty()) {
                    item(span = { GridItemSpan(spanCount) }, key = "diag_empty") {
                        MyPlyrEmptyStateCard(
                            iconRes = R.drawable.ic_stats,
                            title = stringResource(R.string.diag_empty_title),
                            subtitle = "",
                            primaryLabel = stringResource(R.string.diag_refresh),
                            onPrimaryClick = actions::onRefresh
                        )
                    }
                } else {
                    itemsIndexed(
                        items = state.rows,
                        key = { idx, row -> "diag_${row.label}_$idx" }
                    ) { _, row ->
                        DiagnosticsTelemetryCard(row = row)
                    }
                }
            }

            // Adaptive Bottom Action Dock (1 compact row in wide/landscape, 2 tidy rows in portrait)
            Surface(
                color = extras.glassSurface,
                border = BorderStroke(1.dp, extras.glassStroke),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isCompactVerticalDock) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = actions::onRefresh,
                                enabled = !state.isChecking,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colorScheme.primary,
                                    contentColor = contrastForegroundFor(colorScheme.primary)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                            ) {
                                Text(stringResource(R.string.diag_refresh), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = actions::onCopyReport,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                            ) {
                                Text(stringResource(R.string.diag_copy_report), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = actions::onSendCrashReport,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                            ) {
                                Text(stringResource(R.string.diag_send_crash), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(
                                onClick = { showClearCrashConfirm = true },
                                modifier = Modifier.height(42.dp)
                            ) {
                                Text(
                                    stringResource(R.string.diag_clear_crash),
                                    color = extras.danger,
                                    maxLines = 1
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = actions::onRefresh,
                                enabled = !state.isChecking,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colorScheme.primary,
                                    contentColor = contrastForegroundFor(colorScheme.primary)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                Text(stringResource(R.string.diag_refresh))
                            }
                            OutlinedButton(
                                onClick = actions::onCopyReport,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                Text(stringResource(R.string.diag_copy_report))
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = actions::onSendCrashReport,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                            ) {
                                Text(stringResource(R.string.diag_send_crash))
                            }
                            TextButton(
                                onClick = { showClearCrashConfirm = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                            ) {
                                Text(stringResource(R.string.diag_clear_crash), color = extras.danger)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearCrashConfirm) {
        MyPlyrConfirmDialog(
            title = stringResource(R.string.diag_clear_crash),
            message = stringResource(R.string.diag_clear_crash_confirm),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            isDestructive = true,
            onConfirm = {
                showClearCrashConfirm = false
                actions.onClearCrashLog()
            },
            onDismiss = { showClearCrashConfirm = false }
        )
    }
}

@Composable
private fun DiagnosticsSummaryHeroCard(state: DiagnosticsUiState) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    val (toneBg, toneFg, toneIcon) = when {
        state.isChecking -> Triple(colorScheme.primary.copy(alpha = 0.14f), colorScheme.primary, R.drawable.ic_stats)
        state.errorCount > 0 -> Triple(extras.dangerContainer, extras.danger, R.drawable.ic_close)
        state.warnCount > 0 -> Triple(extras.warningContainer, extras.warning, R.drawable.ic_stats)
        else -> Triple(extras.successContainer, extras.success, R.drawable.ic_check)
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = blendSurfaceColor(colorScheme.surfaceContainerHigh, toneFg, 0.06f),
        border = BorderStroke(1.dp, toneFg.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = toneBg,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (state.isChecking) {
                            CircularProgressIndicator(
                                color = toneFg,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(22.dp)
                            )
                        } else {
                            Icon(
                                painter = painterResource(toneIcon),
                                contentDescription = null,
                                tint = toneFg,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = bidiLtr(state.summaryHeadline),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colorScheme.onSurface
                    )
                    if (state.lastCheckFormatted.isNotEmpty()) {
                        Text(
                            text = "${stringResource(R.string.diag_last_check_prefix)}: ${bidiLtr(state.lastCheckFormatted)}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (state.rows.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HomeUxStatTile(
                        value = state.okCount.toString(),
                        label = stringResource(R.string.diag_stat_ok),
                        iconRes = R.drawable.ic_check,
                        accentColor = extras.success,
                        modifier = Modifier.weight(1f)
                    )
                    HomeUxStatTile(
                        value = state.warnCount.toString(),
                        label = stringResource(R.string.diag_stat_warn),
                        iconRes = R.drawable.ic_stats,
                        accentColor = extras.warning,
                        modifier = Modifier.weight(1f)
                    )
                    HomeUxStatTile(
                        value = state.errorCount.toString(),
                        label = stringResource(R.string.diag_stat_error),
                        iconRes = R.drawable.ic_close,
                        accentColor = extras.danger,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            AnimatedVisibility(visible = state.isChecking || state.progressText != null, enter = fadeIn(), exit = fadeOut()) {
                Text(
                    text = state.progressText ?: state.summaryHeadline,
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun DiagnosticsTelemetryCard(row: DiagnosticsRowUi) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val (bg, fg) = when (row.level) {
        HealthCheck.LEVEL_ERROR -> extras.dangerContainer to extras.danger
        HealthCheck.LEVEL_WARN -> extras.warningContainer to extras.warning
        else -> extras.successContainer to extras.success
    }

    MyPlyrMediaListCard(
        title = row.label,
        subtitle = bidiLtr(row.value),
        accentStripeColor = fg,
        onClick = {},
        leadingContent = {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = bg,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(subsystemIconFor(row.label)),
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        },
        badgesContent = {
            MyPlyrBadgePill(
                text = row.levelLabel,
                containerColor = bg,
                contentColor = fg
            )
            if (row.hint.isNotEmpty()) {
                MyPlyrBadgePill(
                    text = row.hint,
                    iconRes = R.drawable.ic_summary,
                    containerColor = colorScheme.primary.copy(alpha = 0.12f),
                    contentColor = colorScheme.primary
                )
            }
        }
    )
}
