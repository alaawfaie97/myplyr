package com.myplyr.mobile.compose

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.util.UnstableApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myplyr.mobile.ArabicContent
import com.myplyr.mobile.DownloadHelper
import com.myplyr.mobile.IptvApiClient
import com.myplyr.mobile.IptvDetailsDialog
import com.myplyr.mobile.IptvDirectLinkHelper
import com.myplyr.mobile.IptvModels
import com.myplyr.mobile.IptvStore
import com.myplyr.mobile.IptvTitleFormatter
import com.myplyr.mobile.PlayerActivity
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.SyncManager
import com.myplyr.mobile.UiPolish
import com.myplyr.mobile.WatchPartyConfig
import com.myplyr.mobile.WatchPartyDialog

data class IptvDetailsUiState(
    val title: String,
    val isSeries: Boolean,
    val backdropUrl: String? = null,
    val posterUrl: String? = null,
    val rating: String? = null,
    val year: String? = null,
    val duration: String? = null,
    val arabicBadge: String? = null,
    val genre: String? = null,
    val plot: String? = null,
    val cast: String? = null,
    val isLoadingDetails: Boolean = false,
    val isFavorite: Boolean = false,
    val canFavorite: Boolean = false,
    val showWatchParty: Boolean = false,
    val hasStreamUrl: Boolean = false
)

object IptvDetailsComposeSheet {

    @JvmStatic
    @androidx.annotation.OptIn(UnstableApi::class)
    fun show(
        context: Context,
        apiClient: IptvApiClient?,
        store: IptvStore?,
        item: IptvModels.Item,
        server: String?,
        mirrors: List<String>?,
        username: String?,
        password: String?,
        seriesListener: IptvDetailsDialog.OnSeriesClickListener?,
        categoryName: String?
    ) {
        val iptvStore = store ?: IptvStore(context)
        val isSeries = "series".equals(item.type, ignoreCase = true)
        val hasUrl = !item.streamUrl.isNullOrBlank()
        val canFavorite = hasUrl || isSeries
        val initialFav = when {
            hasUrl -> iptvStore.isFavorite(item.streamUrl)
            isSeries -> iptvStore.isFavoriteSeries(item.id)
            else -> false
        }

        val fmtInfo = IptvTitleFormatter.format(item.name, item.year, item.rating, categoryName)
        val arabicBadge = if (!"live".equals(item.type, ignoreCase = true) && fmtInfo.arabicBadge.isNotEmpty()) {
            fmtInfo.arabicBadge
        } else {
            null
        }

        val initialRating = formatValidRating(item.rating)
        val uiState = mutableStateOf(
            IptvDetailsUiState(
                title = item.name.orEmpty(),
                isSeries = isSeries,
                backdropUrl = item.iconUrl,
                posterUrl = item.iconUrl,
                rating = initialRating,
                year = item.year?.trim()?.takeIf { it.isNotEmpty() },
                duration = null,
                arabicBadge = arabicBadge,
                genre = item.genre?.trim()?.takeIf { it.isNotEmpty() },
                plot = item.plot?.trim()?.takeIf { it.isNotEmpty() },
                cast = null,
                isLoadingDetails = false,
                isFavorite = initialFav,
                canFavorite = canFavorite,
                showWatchParty = !isSeries && !ArabicContent.enabled() && WatchPartyConfig.ENABLED,
                hasStreamUrl = hasUrl
            )
        )

        val mainHandler = Handler(Looper.getMainLooper())
        var loadingRunnable: Runnable? = null

        val dialog = ComposeSheetHost.showBottomSheet(
            context = context,
            themeId = SettingsStore(context).appTheme
        ) { sheetDialog ->
            var lastPlayElapsed by remember { mutableLongStateOf(0L) }
            IptvDetailsSheetContent(
                state = uiState.value,
                onClose = { sheetDialog.dismiss() },
                onPlay = {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastPlayElapsed < 1200L) return@IptvDetailsSheetContent
                    lastPlayElapsed = now
                    val url = item.streamUrl
                    if (!url.isNullOrEmpty()) {
                        val intent = Intent(context, PlayerActivity::class.java).apply {
                            putExtra("url", url)
                            putExtra("name", item.name)
                            putExtra("key", "iptv:${item.type}:${item.id}")
                        }
                        context.startActivity(intent)
                        sheetDialog.dismiss()
                    } else {
                        Toast.makeText(context, R.string.play_error, Toast.LENGTH_SHORT).show()
                    }
                },
                onDownload = {
                    val url = item.streamUrl
                    if (!url.isNullOrEmpty()) {
                        DownloadHelper.startDownload(context, apiClient, item.name, url, item.iconUrl, null)
                        sheetDialog.dismiss()
                    } else {
                        Toast.makeText(context, R.string.download_failed, Toast.LENGTH_SHORT).show()
                    }
                },
                onDirectLink = {
                    val url = item.streamUrl
                    if (!url.isNullOrEmpty()) {
                        IptvDirectLinkHelper.showDirectLinkDialog(context, apiClient, item.name, url)
                    }
                },
                onWatchParty = {
                    if (!WatchPartyConfig.ENABLED) return@IptvDetailsSheetContent
                    val url = item.streamUrl
                    if (!url.isNullOrEmpty()) {
                        WatchPartyDialog.show(context, url, item.name, null)
                    }
                },
                onViewEpisodes = {
                    sheetDialog.dismiss()
                    seriesListener?.onSeriesClick(item)
                },
                onToggleFavorite = {
                    if (hasUrl) {
                        val url = item.streamUrl!!
                        val nowFav = iptvStore.isFavorite(url)
                        if (nowFav) {
                            val ck = iptvStore.getFavoriteCkey(url)
                            iptvStore.removeFavorite(url)
                            if (!ck.isNullOrEmpty()) {
                                SyncManager(context).pushFav(ck, null, true)
                            }
                            uiState.value = uiState.value.copy(isFavorite = false)
                            Toast.makeText(context, R.string.iptv_fav_removed, Toast.LENGTH_SHORT).show()
                        } else {
                            val ckey = "${item.type}_${item.id}"
                            iptvStore.addFavorite(item.name, url, null, ckey, item.iconUrl)
                            SyncManager(context).pushFav(ckey, item.name, false)
                            uiState.value = uiState.value.copy(isFavorite = true)
                            Toast.makeText(context, R.string.iptv_fav_added, Toast.LENGTH_SHORT).show()
                        }
                    } else if (isSeries) {
                        val seriesCkey = "series_${item.id}"
                        val nowFav = iptvStore.isFavoriteSeries(item.id)
                        if (nowFav) {
                            iptvStore.removeFavoriteByCkey(seriesCkey)
                            SyncManager(context).pushFav(seriesCkey, null, true)
                            uiState.value = uiState.value.copy(isFavorite = false)
                            Toast.makeText(context, R.string.iptv_fav_removed, Toast.LENGTH_SHORT).show()
                        } else {
                            iptvStore.addSeriesFavorite(item.name, item.id, server, username, password, item.iconUrl)
                            SyncManager(context).pushFav(seriesCkey, item.name, false)
                            uiState.value = uiState.value.copy(isFavorite = true)
                            Toast.makeText(context, R.string.iptv_fav_added, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            )
        }

        dialog.setOnDismissListener {
            loadingRunnable?.let { mainHandler.removeCallbacks(it) }
        }

        if ("vod".equals(item.type, ignoreCase = true) && apiClient != null && !server.isNullOrEmpty()) {
            val showProg = Runnable {
                if (dialog.isShowing) {
                    uiState.value = uiState.value.copy(isLoadingDetails = true)
                }
            }
            loadingRunnable = showProg
            mainHandler.postDelayed(showProg, 600L)

            apiClient.getVodInfo(
                server,
                mirrors,
                username,
                password,
                item.id,
                null,
                object : IptvApiClient.Callback<IptvModels.VodDetails> {
                    override fun onSuccess(details: IptvModels.VodDetails?) {
                        mainHandler.removeCallbacks(showProg)
                        if (!dialog.isShowing || details == null) return
                        val cur = uiState.value
                        val resolvedRating = formatValidRating(details.rating) ?: cur.rating
                        val resolvedYear = details.releaseDate
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { if (it.length > 4) it.substring(0, 4) else it }
                            ?: cur.year
                        val resolvedDuration = details.duration?.trim()?.takeIf { it.isNotEmpty() } ?: cur.duration
                        val resolvedGenre = details.genre?.trim()?.takeIf { it.isNotEmpty() } ?: cur.genre
                        val resolvedPlot = details.plot?.trim()?.takeIf { it.isNotEmpty() } ?: cur.plot
                        val resolvedCast = details.cast?.trim()?.takeIf { it.isNotEmpty() } ?: cur.cast
                        val resolvedImage = details.image?.trim()?.takeIf { it.isNotEmpty() }
                        uiState.value = cur.copy(
                            isLoadingDetails = false,
                            rating = resolvedRating,
                            year = resolvedYear,
                            duration = resolvedDuration,
                            genre = resolvedGenre,
                            plot = resolvedPlot,
                            cast = resolvedCast,
                            backdropUrl = resolvedImage ?: cur.backdropUrl,
                            posterUrl = resolvedImage ?: cur.posterUrl
                        )
                    }

                    override fun onError(error: String?) {
                        mainHandler.removeCallbacks(showProg)
                        if (!dialog.isShowing) return
                        uiState.value = uiState.value.copy(isLoadingDetails = false)
                    }
                }
            )
        }
    }

    private fun formatValidRating(raw: String?): String? {
        val fmt = IptvTitleFormatter.formatRating(raw)
        if (fmt.isNotEmpty()) return fmt
        val trimmed = raw?.trim().orEmpty()
        return if (trimmed.isNotEmpty() && trimmed != "0" && trimmed != "0.0") trimmed else null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IptvDetailsSheetContent(
    state: IptvDetailsUiState,
    onClose: () -> Unit,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onDirectLink: () -> Unit,
    onWatchParty: () -> Unit,
    onViewEpisodes: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val config = LocalConfiguration.current
    val maxSheetHeight = (config.screenHeightDp * 0.90f).dp.coerceAtLeast(320.dp)

    val fallbackAccent = colorScheme.primary.toArgb()
    var ambientAccentArgb by remember { mutableIntStateOf(fallbackAccent) }
    val posterUrl = state.posterUrl
    LaunchedEffect(posterUrl, fallbackAccent) {
        ambientAccentArgb = fallbackAccent
    }
    val animatedGlowColor by animateColorAsState(
        targetValue = Color(ambientAccentArgb),
        animationSpec = tween(durationMillis = 360),
        label = "detailsAmbientGlow"
    )

    val placeholderRes = if (state.isSeries) R.drawable.ic_series else R.drawable.ic_movie

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, extras.glassStroke)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .verticalScroll(rememberScrollState())
        ) {
            // Hero Backdrop + Drag Handle + Close Button + Poster
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 228.dp)
            ) {
                MyPlyrPosterImage(
                    imageUrl = state.backdropUrl,
                    seriesTitleFallback = state.title,
                    contentDescription = state.title,
                    placeholderRes = placeholderRes,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        .alpha(0.55f)
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    animatedGlowColor.copy(alpha = 0.34f),
                                    Color.Transparent
                                )
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to extras.scrimLight,
                                0.32f to colorScheme.surfaceContainerLow.copy(alpha = 0.68f),
                                0.66f to colorScheme.surfaceContainerLow.copy(alpha = 0.94f),
                                1.0f to colorScheme.surfaceContainerLow
                            )
                        )
                )

                // Top drag handle
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                        .width(40.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colorScheme.onSurfaceVariant.copy(alpha = 0.38f))
                )

                // Close button
                MyPlyrCircleIconButton(
                    iconRes = R.drawable.ic_close,
                    contentDescription = stringResource(R.string.a11y_close),
                    onClick = {
                        UiPolish.performLightHaptic(hostView)
                        onClose()
                    },
                    containerColor = colorScheme.surfaceContainerHigh.copy(alpha = 0.84f),
                    iconTint = colorScheme.onSurface,
                    borderColor = extras.glassStroke,
                    size = 40.dp,
                    iconSize = 18.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 14.dp, end = 14.dp)
                )

                // Poster + Primary Info overlapping bottom of backdrop
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, top = 56.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.5.dp, animatedGlowColor.copy(alpha = 0.6f)),
                        shadowElevation = 10.dp,
                        modifier = Modifier
                            .width(96.dp)
                            .aspectRatio(2f / 3f)
                    ) {
                        MyPlyrPosterImage(
                            imageUrl = state.posterUrl,
                            seriesTitleFallback = state.title,
                            contentDescription = state.title,
                            placeholderRes = placeholderRes,
                            contentScale = ContentScale.Crop,
                            onBitmapLoaded = { bmp ->
                                ambientAccentArgb = UiPolish.extractAmbientAccent(bmp, fallbackAccent)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = state.title,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = colorScheme.onSurface,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.rating?.let { rating ->
                                MyPlyrBadgePill(
                                    text = bidiLtr("★ $rating"),
                                    containerColor = extras.gold.copy(alpha = 0.20f),
                                    contentColor = extras.gold,
                                    borderColor = extras.gold.copy(alpha = 0.45f)
                                )
                            }
                            state.year?.let { year ->
                                MyPlyrBadgePill(
                                    text = bidiLtr(year),
                                    containerColor = colorScheme.surfaceContainerHighest,
                                    contentColor = colorScheme.onSurfaceVariant,
                                    borderColor = colorScheme.outlineVariant.copy(alpha = 0.55f)
                                )
                            }
                            state.duration?.let { dur ->
                                MyPlyrBadgePill(
                                    text = bidiLtr(dur),
                                    containerColor = colorScheme.surfaceContainerHighest,
                                    contentColor = colorScheme.onSurfaceVariant,
                                    borderColor = colorScheme.outlineVariant.copy(alpha = 0.55f)
                                )
                            }
                            state.arabicBadge?.let { ar ->
                                MyPlyrBadgePill(
                                    text = "✓ $ar",
                                    containerColor = extras.arabicBadgeBg,
                                    contentColor = extras.arabicBadgeText
                                )
                            }
                            AnimatedVisibility(visible = state.isLoadingDetails, enter = fadeIn(), exit = fadeOut()) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            // Primary Cinema Actions + Discoverable Secondary Utility Pills
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.isSeries) {
                        Button(
                            onClick = {
                                UiPolish.performLightHaptic(hostView)
                                onViewEpisodes()
                            },
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colorScheme.primary,
                                contentColor = contrastForegroundFor(colorScheme.primary)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_series),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.details_view_episodes),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Button(
                            onClick = {
                                UiPolish.performLightHaptic(hostView)
                                onPlay()
                            },
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colorScheme.primary,
                                contentColor = contrastForegroundFor(colorScheme.primary)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_play),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.iptv_play_btn),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FilledTonalButton(
                            onClick = {
                                UiPolish.performLightHaptic(hostView)
                                onDownload()
                            },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_download),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.download_action),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Balanced Labeled Secondary Action Strip (replaces cryptic wrapped icon circles)
                val hasSecondary = state.canFavorite || !state.isSeries || state.showWatchParty
                if (hasSecondary) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (state.canFavorite) {
                            DetailsActionPill(
                                iconRes = if (state.isFavorite) R.drawable.ic_star_filled else R.drawable.ic_star_outline,
                                label = stringResource(R.string.iptv_favorites),
                                active = state.isFavorite,
                                accentColor = colorScheme.primary,
                                onClick = onToggleFavorite
                            )
                        }
                        if (!state.isSeries) {
                            DetailsActionPill(
                                iconRes = R.drawable.ic_copy_link,
                                label = stringResource(R.string.iptv_direct_link),
                                active = false,
                                accentColor = extras.info,
                                onClick = onDirectLink
                            )
                        }
                        if (state.showWatchParty) {
                            DetailsActionPill(
                                iconRes = R.drawable.ic_watch_party,
                                label = stringResource(R.string.watch_party),
                                active = true,
                                accentColor = colorScheme.primary,
                                onClick = onWatchParty
                            )
                        }
                    }
                }
            }

            // Details: Genre Chips + Plot + Cast
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, bottom = 22.dp, top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                state.genre?.let { genreRaw ->
                    val genreTags = remember(genreRaw) {
                        genreRaw.split(',', '،', '/', '•')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .take(6)
                    }
                    if (genreTags.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            genreTags.forEach { tag ->
                                MyPlyrBadgePill(
                                    text = tag,
                                    containerColor = colorScheme.primary.copy(alpha = 0.12f),
                                    contentColor = colorScheme.primary,
                                    borderColor = colorScheme.primary.copy(alpha = 0.28f)
                                )
                            }
                        }
                    }
                }

                val plotText = state.plot?.takeIf { it.isNotEmpty() }
                    ?: stringResource(R.string.details_no_plot)
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.details_plot),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = colorScheme.onSurface
                        )
                        Text(
                            text = plotText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }

                state.cast?.let { castRaw ->
                    val castMembers = remember(castRaw) {
                        castRaw.split(',', '،')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .take(10)
                    }
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.details_cast),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = colorScheme.onSurface
                            )
                            if (castMembers.size > 1) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    castMembers.forEach { member ->
                                        MyPlyrBadgePill(
                                            text = member,
                                            containerColor = colorScheme.surfaceContainerHigh,
                                            contentColor = colorScheme.onSurfaceVariant,
                                            borderColor = colorScheme.outlineVariant.copy(alpha = 0.5f)
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = castRaw,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.navigationBarsPadding())
            }
        }
    }
}

@Composable
private fun DetailsActionPill(
    iconRes: Int,
    label: String,
    active: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    val hostView = LocalView.current
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (active) accentColor.copy(alpha = 0.14f) else colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            1.dp,
            if (active) accentColor.copy(alpha = 0.45f) else colorScheme.outlineVariant
        ),
        modifier = Modifier
            .height(38.dp)
            .clip(CircleShape)
            .clickable {
                UiPolish.performLightHaptic(hostView)
                onClick()
            }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = if (active) accentColor else colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = if (active) accentColor else colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
