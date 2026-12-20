package com.myplyr.mobile.compose

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myplyr.mobile.FreeSources
import com.myplyr.mobile.IptvM3uMeta
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.UiPolish
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.myplyr.mobile.i18n.T;

/**
 * v7.23.0 — شاشة المصادر المجانية.
 * تعرض كتالوج بث علني مع نسبة صحة مقيسة، وتُضيف المصدر كاشتراك M3U برابط EPG.
 */
data class FreeSourcesUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val sources: List<FreeSources.Source> = emptyList(),
    val includedUrls: Set<String> = emptySet(),
    val onlyHealthy: Boolean = true,
    val scanning: Boolean = false,
    val statusText: String = "",
    val checkedAt: Long = 0L
)

interface FreeSourcesActions {
    fun onBack()
    fun onToggleHealthy(value: Boolean)
    fun onRefresh()
    fun onAdd(source: FreeSources.Source)
    fun onOpenArchiveVod()
    fun onOpenStremio()
}

class FreeSourcesComposeController internal constructor(
    private val uiState: MutableState<FreeSourcesUiState>
) {
    fun updateState(newState: FreeSourcesUiState) {
        uiState.value = newState
    }
}

object FreeSourcesComposeHost {

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: FreeSourcesUiState,
        actions: FreeSourcesActions
    ): FreeSourcesComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                FreeSourcesComposeScreen(state = state, actions = actions)
            }
        }
        return FreeSourcesComposeController(uiState)
    }

    @JvmStatic
    fun buildState(
        context: Context,
        themeId: String,
        onlyHealthy: Boolean,
        scanning: Boolean,
        statusText: String?,
        checkedAt: Long
    ): FreeSourcesUiState {
        val all = FreeSources.load(context)
        return FreeSourcesUiState(
            themeId = MyPlyrComposeThemeDefaults.normalizeThemeId(themeId),
            sources = FreeSources.filterHealthy(all, onlyHealthy),
            includedUrls = FreeSources.includedNormalizedUrls(context),
            onlyHealthy = onlyHealthy,
            scanning = scanning,
            statusText = statusText.orEmpty(),
            checkedAt = checkedAt
        )
    }
}

@Composable
private fun FreeSourcesComposeScreen(
    state: FreeSourcesUiState,
    actions: FreeSourcesActions
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    MyPlyrCinemaScreenBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
        ) {
            MyPlyrTopBar(
                title = stringResource(R.string.free_sources_title),
                subtitle = stringResource(R.string.free_sources_subtitle),
                onBack = actions::onBack,
                isGlass = true,
                showBottomDivider = true,
                actions = {
                    MyPlyrCircleIconButton(
                        iconRes = R.drawable.ic_refresh,
                        contentDescription = stringResource(R.string.free_sources_refresh),
                        onClick = {
                            UiPolish.performLightHaptic(hostView)
                            actions.onRefresh()
                        }
                    )
                }
            )

            if (state.scanning) {
                MyPlyrProgressBar(
                    progress = 0.6f,
                    height = 3.dp,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 840.dp)
                    .align(Alignment.CenterHorizontally),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "vod_header") {
                    MyPlyrSectionHeader(
                        title = stringResource(R.string.free_sources_vod_header),
                        iconRes = R.drawable.ic_movie,
                        showTrailingChevron = false
                    )
                }

                item(key = "vod_archive") {
                    VodEntryCard(
                        title = stringResource(R.string.free_sources_vod_archive),
                        subtitle = stringResource(R.string.free_sources_vod_archive_desc),
                        iconRes = R.drawable.ic_movie,
                        badge = "MP4",
                        accentColor = colorScheme.primary,
                        onClick = {
                            UiPolish.performLightHaptic(hostView)
                            actions.onOpenArchiveVod()
                        }
                    )
                }

                item(key = "vod_stremio") {
                    VodEntryCard(
                        title = stringResource(R.string.free_sources_vod_stremio),
                        subtitle = stringResource(R.string.free_sources_vod_stremio_desc),
                        iconRes = R.drawable.ic_stremio,
                        badge = "P2P",
                        accentColor = extras.info,
                        onClick = {
                            UiPolish.performLightHaptic(hostView)
                            actions.onOpenStremio()
                        }
                    )
                }

                item(key = "live_header") {
                    MyPlyrSectionHeader(
                        title = stringResource(R.string.free_sources_live_header),
                        iconRes = R.drawable.ic_live,
                        trailingText = if (state.sources.isNotEmpty()) bidiLtr("${state.sources.size}") else null,
                        showTrailingChevron = false,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                item(key = "note") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = extras.warningContainer.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, extras.warning.copy(alpha = 0.32f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.free_sources_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurface,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }

                item(key = "controls") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(R.string.free_sources_only_healthy),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colorScheme.onSurface
                                )
                                if (state.checkedAt > 0L) {
                                    Text(
                                        text = stringResource(
                                            R.string.free_sources_checked_at,
                                            bidiLtr(SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date(state.checkedAt)))
                                        ),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = state.onlyHealthy,
                                onCheckedChange = { actions.onToggleHealthy(it) }
                            )
                        }
                    }
                }

                if (state.statusText.isNotBlank()) {
                    item(key = "status") {
                        Text(
                            text = state.statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }

                if (state.scanning && state.sources.isEmpty()) {
                    item(key = "scanning_shimmer") {
                        MyPlyrShimmerListPlaceholder(rowCount = 4)
                    }
                } else if (state.sources.isEmpty()) {
                    item(key = "empty") {
                        MyPlyrEmptyStateCard(
                            iconRes = R.drawable.ic_free_tv,
                            title = stringResource(R.string.free_sources_empty_title),
                            subtitle = stringResource(R.string.free_sources_empty_hint),
                            primaryLabel = stringResource(R.string.free_sources_refresh),
                            onPrimaryClick = actions::onRefresh
                        )
                    }
                }

                items(state.sources, key = { it.id }) { source ->
                    val norm = IptvM3uMeta.normalize(source.url).lowercase(Locale.ROOT)
                    val isAdded = norm.isNotEmpty() && norm in state.includedUrls
                    FreeSourceRow(
                        source = source,
                        isAdded = isAdded,
                        onAdd = { actions.onAdd(source) }
                    )
                }

                item(key = "nav_pad") {
                    Spacer(modifier = Modifier.navigationBarsPadding())
                }
            }
        }
    }
}

@Composable
private fun VodEntryCard(
    title: String,
    subtitle: String,
    iconRes: Int,
    badge: String,
    accentColor: Color,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    MyPlyrMediaListCard(
        title = title,
        subtitle = subtitle,
        accentStripeColor = accentColor,
        onClick = onClick,
        leadingContent = {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = accentColor.copy(alpha = 0.16f),
                modifier = Modifier.size(46.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        },
        trailingContent = {
            MyPlyrBadgePill(
                text = bidiLtr(badge),
                containerColor = extras.successContainer,
                contentColor = extras.success
            )
            Icon(
                painter = painterResource(R.drawable.ic_chevron_end),
                contentDescription = null,
                tint = colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FreeSourceRow(
    source: FreeSources.Source,
    isAdded: Boolean,
    onAdd: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val percent = source.okPercent()
    val healthColor = when {
        percent < 0 -> colorScheme.onSurfaceVariant
        percent >= 70 -> extras.success
        percent >= FreeSources.MIN_HEALTHY_RATIO * 100 -> extras.warning
        else -> extras.danger
    }

    MyPlyrMediaListCard(
        title = source.name,
        subtitle = source.note.takeIf { it.isNotBlank() },
        accentStripeColor = healthColor,
        progressFraction = if (percent >= 0) (percent / 100f).coerceIn(0f, 1f) else null,
        onClick = { if (!isAdded) onAdd() },
        leadingContent = {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = healthColor.copy(alpha = 0.14f),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_free_tv),
                        contentDescription = null,
                        tint = healthColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        },
        badgesContent = {
            if (source.arabic) {
                MyPlyrBadgePill(
                    text = T.tr("عربي", "Arabic"),
                    containerColor = extras.arabicBadgeBg,
                    contentColor = extras.arabicBadgeText
                )
            }
            if (source.channels > 0) {
                MyPlyrBadgePill(
                    text = bidiLtr(stringResource(R.string.free_sources_channels, source.channels)),
                    containerColor = colorScheme.surfaceContainerHigh,
                    contentColor = colorScheme.onSurfaceVariant
                )
            }
            MyPlyrBadgePill(
                text = if (percent < 0) {
                    stringResource(R.string.free_sources_never_checked)
                } else {
                    bidiLtr(stringResource(R.string.free_sources_health, percent))
                },
                containerColor = healthColor.copy(alpha = 0.14f),
                contentColor = healthColor
            )
            if (source.epg.isNotEmpty()) {
                MyPlyrBadgePill(
                    text = "EPG",
                    containerColor = extras.infoContainer,
                    contentColor = extras.info
                )
            }
        },
        trailingContent = {
            if (isAdded) {
                MyPlyrBadgePill(
                    text = stringResource(R.string.free_sources_added_badge),
                    containerColor = extras.successContainer,
                    contentColor = extras.success
                )
            } else {
                Button(
                    onClick = onAdd,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.primary,
                        contentColor = contrastForegroundFor(colorScheme.primary)
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.free_sources_add),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
    )
}
