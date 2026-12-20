package com.myplyr.mobile.compose

import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.YtdlpExtractor
import java.util.Locale

data class SocialDownloadUiState(
    val themeId: String = SettingsStore.THEME_DEFAULT,
    val urlInput: String = "",
    val isResolving: Boolean = false,
    val errorMessage: String? = null,
    val media: YtdlpExtractor.MediaInfo? = null,
    val postDownloadVisible: Boolean = false,
    val showQualityPickerRequestSeq: Int = 0
)

interface SocialDownloadActions {
    fun onBack()
    fun onUrlChange(url: String)
    fun onClear()
    fun onPaste()
    fun onResolve(url: String)
    fun onStartDownload(title: String, url: String, formatId: String?, audioOnly: Boolean)
    fun onViewDownloads()
}

class SocialDownloadComposeController internal constructor(
    private val uiState: MutableState<SocialDownloadUiState>
) {
    fun updateState(newState: SocialDownloadUiState) {
        uiState.value = newState
    }
}

object SocialDownloadComposeHost {

    @JvmStatic
    fun attach(
        activity: AppCompatActivity,
        initialState: SocialDownloadUiState,
        actions: SocialDownloadActions
    ): SocialDownloadComposeController {
        configureComposeEdgeToEdge(activity, initialState.themeId)
        val uiState = mutableStateOf(initialState)
        attachComposeContent(activity) {
            val state = uiState.value
            MyPlyrComposeTheme(themeId = state.themeId) {
                SocialDownloadComposeScreen(state = state, actions = actions)
            }
        }
        return SocialDownloadComposeController(uiState)
    }
}

private fun formatDurationSeconds(totalSeconds: Long): String {
    if (totalSeconds <= 0L) return ""
    val h = totalSeconds / 3600L
    val m = (totalSeconds % 3600L) / 60L
    val s = totalSeconds % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

@Composable
private fun SocialDownloadComposeScreen(
    state: SocialDownloadUiState,
    actions: SocialDownloadActions
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val config = LocalConfiguration.current
    val isTwoPane = config.screenWidthDp >= 720

    var qualityPickerOpenForMedia by remember { mutableStateOf<YtdlpExtractor.MediaInfo?>(null) }
    var lastHandledSeq by remember { mutableIntStateOf(0) }

    LaunchedEffect(state.showQualityPickerRequestSeq, state.media) {
        if (state.showQualityPickerRequestSeq > lastHandledSeq && state.media != null) {
            lastHandledSeq = state.showQualityPickerRequestSeq
            qualityPickerOpenForMedia = state.media
        }
    }

    MyPlyrCinemaScreenBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .homeUxCutoutHorizontal()
        ) {
            MyPlyrTopBar(
                title = stringResource(R.string.social_download_title),
                onBack = actions::onBack
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (isTwoPane) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            SocialInputStudioCard(state = state, actions = actions)
                        }
                        Column(
                            modifier = Modifier.weight(1.1f),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            SocialResultSection(
                                state = state,
                                actions = actions,
                                onOpenQualityPicker = { qualityPickerOpenForMedia = it }
                            )
                        }
                    }
                } else {
                    SocialInputStudioCard(state = state, actions = actions)
                    SocialResultSection(
                        state = state,
                        actions = actions,
                        onOpenQualityPicker = { qualityPickerOpenForMedia = it }
                    )
                }

                Spacer(modifier = Modifier.navigationBarsPadding())
            }
        }
    }

    val qpMedia = qualityPickerOpenForMedia
    if (qpMedia != null) {
        val audioSuffix = stringResource(R.string.social_audio_suffix)
        SocialQualityPickerSheet(
            media = qpMedia,
            onDismiss = { qualityPickerOpenForMedia = null },
            onSelectAuto = {
                qualityPickerOpenForMedia = null
                actions.onStartDownload(qpMedia.title, qpMedia.webpageUrl, null, false)
            },
            onSelectFormat = { fmt ->
                qualityPickerOpenForMedia = null
                val suffix = if (fmt.isAudioOnly) " $audioSuffix" else " [${fmt.displayQuality}]"
                actions.onStartDownload(qpMedia.title + suffix, qpMedia.webpageUrl, fmt.formatId, fmt.isAudioOnly)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SocialInputStudioCard(
    state: SocialDownloadUiState,
    actions: SocialDownloadActions
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val platforms = listOf(
        R.string.social_platform_instagram,
        R.string.social_platform_tiktok,
        R.string.social_platform_x,
        R.string.social_platform_facebook,
        R.string.social_platform_generic
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = blendSurfaceColor(colorScheme.surfaceContainer, colorScheme.primary, 0.04f),
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colorScheme.primary.copy(alpha = 0.14f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_download),
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.social_card_header),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.social_supported_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                platforms.forEach { resId ->
                    MyPlyrBadgePill(
                        text = stringResource(resId),
                        containerColor = colorScheme.surfaceContainerHigh,
                        contentColor = colorScheme.onSurfaceVariant,
                        borderColor = colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                }
            }

            MyPlyrTextField(
                value = state.urlInput,
                onValueChange = actions::onUrlChange,
                placeholder = stringResource(R.string.social_url_hint),
                isLtrValue = true,
                singleLine = false,
                maxLines = 3,
                leadingIconRes = R.drawable.ic_copy_link,
                trailingContent = {
                    if (state.urlInput.isNotEmpty()) {
                        MyPlyrCircleIconButton(
                            iconRes = R.drawable.ic_close,
                            contentDescription = stringResource(R.string.social_clear),
                            onClick = actions::onClear,
                            size = 34.dp,
                            iconSize = 15.dp,
                            containerColor = colorScheme.surfaceContainerHighest
                        )
                    }
                }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = actions::onPaste,
                    enabled = !state.isResolving,
                    shape = CircleShape,
                    modifier = Modifier.height(46.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_copy),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.social_paste))
                }

                Button(
                    onClick = { actions.onResolve(state.urlInput) },
                    enabled = !state.isResolving,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.primary,
                        contentColor = contrastForegroundFor(colorScheme.primary)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_search),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.social_btn_resolve))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SocialResultSection(
    state: SocialDownloadUiState,
    actions: SocialDownloadActions,
    onOpenQualityPicker: (YtdlpExtractor.MediaInfo) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    AnimatedVisibility(visible = state.isResolving, enter = fadeIn(), exit = fadeOut()) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.3f)),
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
                    CircularProgressIndicator(color = colorScheme.primary, modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                    Text(
                        text = stringResource(R.string.social_resolving),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurface
                    )
                }
                MyPlyrShimmerBox(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f),
                    shape = RoundedCornerShape(14.dp)
                )
            }
        }
    }

    val err = state.errorMessage
    if (err != null) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = extras.dangerContainer,
            border = BorderStroke(1.dp, extras.danger.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = extras.danger.copy(alpha = 0.2f),
                        modifier = Modifier.size(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close),
                                contentDescription = null,
                                tint = extras.danger,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodyMedium,
                        color = extras.danger,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (state.urlInput.isNotBlank()) {
                    OutlinedButton(
                        onClick = { actions.onResolve(state.urlInput) },
                        shape = CircleShape,
                        border = BorderStroke(1.dp, extras.danger.copy(alpha = 0.5f)),
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_refresh),
                            contentDescription = null,
                            tint = extras.danger,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.social_retry), color = extras.danger)
                    }
                }
            }
        }
    }

    val media = state.media
    if (media != null) {
        val durationText = remember(media.durationSeconds) { formatDurationSeconds(media.durationSeconds) }
        val hasMultipleFormats = !media.videoFormats.isNullOrEmpty()
        val audioSuffix = stringResource(R.string.social_audio_suffix)

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MyPlyrBadgePill(
                        text = media.platformName,
                        containerColor = colorScheme.primary.copy(alpha = 0.16f),
                        contentColor = colorScheme.primary
                    )
                    if (!media.uploader.isNullOrBlank()) {
                        MyPlyrBadgePill(
                            text = media.uploader,
                            containerColor = colorScheme.surfaceContainerHigh,
                            contentColor = colorScheme.onSurfaceVariant
                        )
                    }
                    MyPlyrBadgePill(
                        text = stringResource(R.string.social_extracted_ready),
                        iconRes = R.drawable.ic_check,
                        containerColor = extras.successContainer,
                        contentColor = extras.success
                    )
                }

                if (!media.thumbnailUrl.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            MyPlyrNetworkImage(
                                url = media.thumbnailUrl,
                                contentDescription = media.title,
                                placeholderRes = R.drawable.ic_video,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (durationText.isNotEmpty()) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xCC05070B),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        text = bidiLtr(durationText),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = extras.onScrimText,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Text(
                    text = media.title.orEmpty(),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )

                Button(
                    onClick = {
                        if (hasMultipleFormats) {
                            onOpenQualityPicker(media)
                        } else {
                            actions.onStartDownload(media.title, media.webpageUrl, null, false)
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.primary,
                        contentColor = contrastForegroundFor(colorScheme.primary)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_download),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            if (hasMultipleFormats) R.string.ui_download_video_choose_quality else R.string.social_download_video
                        ),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = {
                        actions.onStartDownload("${media.title} $audioSuffix", media.webpageUrl, null, true)
                    },
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_audio),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.social_download_audio))
                }

                AnimatedVisibility(visible = state.postDownloadVisible, enter = fadeIn(), exit = fadeOut()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = extras.successContainer.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, extras.success.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_check),
                                    contentDescription = null,
                                    tint = extras.success,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.social_download_bg_started),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = extras.success
                                )
                            }
                            FilledTonalButton(
                                onClick = actions::onViewDownloads,
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.social_view_downloads))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SocialQualityPickerSheet(
    media: YtdlpExtractor.MediaInfo,
    onDismiss: () -> Unit,
    onSelectAuto: () -> Unit,
    onSelectFormat: (YtdlpExtractor.FormatItem) -> Unit
) {
    val videoFormats = media.videoFormats.orEmpty()
    val audioFormats = media.audioFormats.orEmpty()

    HomeUxModalSheet(
        title = stringResource(R.string.social_quality_title),
        subtitle = media.title,
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HomeUxSheetActionRow(
                label = stringResource(R.string.social_best_auto_title),
                subtitle = stringResource(R.string.social_best_auto_sub),
                iconRes = R.drawable.ic_star_filled,
                isSelected = true,
                onClick = onSelectAuto
            )

            if (videoFormats.isNotEmpty()) {
                MyPlyrSectionHeader(
                    title = stringResource(R.string.social_section_video_formats),
                    iconRes = R.drawable.ic_video
                )
                videoFormats.forEach { f ->
                    val size = f.formattedSize
                    val badge = if (size.isNotEmpty()) bidiLtr("${f.ext.uppercase(Locale.US)} · $size") else f.ext.uppercase(Locale.US)
                    HomeUxSheetActionRow(
                        label = bidiLtr(f.displayQuality),
                        subtitle = if (!f.hasAudio) stringResource(R.string.social_no_audio_pill) else null,
                        iconRes = R.drawable.ic_video,
                        trailingBadge = badge,
                        onClick = { onSelectFormat(f) }
                    )
                }
            }

            if (audioFormats.isNotEmpty()) {
                MyPlyrSectionHeader(
                    title = stringResource(R.string.social_section_audio_formats),
                    iconRes = R.drawable.ic_audio
                )
                audioFormats.forEach { f ->
                    val size = f.formattedSize
                    HomeUxSheetActionRow(
                        label = bidiLtr(f.displayQuality),
                        iconRes = R.drawable.ic_audio,
                        trailingBadge = size.takeIf { it.isNotEmpty() }?.let { bidiLtr(it) },
                        onClick = { onSelectFormat(f) }
                    )
                }
            }
        }
    }
}
