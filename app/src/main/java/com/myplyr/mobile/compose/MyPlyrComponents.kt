package com.myplyr.mobile.compose

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myplyr.mobile.IptvImageLoader
import com.myplyr.mobile.LocalMediaItem
import com.myplyr.mobile.LocalMediaScanner
import com.myplyr.mobile.PosterResolver
import com.myplyr.mobile.R
import com.myplyr.mobile.UiPolish
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * High-contrast foreground color (white or obsidian) for arbitrary accent backgrounds.
 */
fun contrastForegroundFor(background: Color): Color {
    return if (background.luminance() > 0.38f) Color(0xFF070A10) else Color.White
}

/**
 * Blends [base] toward [overlay] by [ratio] (0f..1f) without alpha loss.
 */
fun blendSurfaceColor(base: Color, overlay: Color, ratio: Float): Color {
    val clamped = ratio.coerceIn(0f, 1f)
    val inv = 1f - clamped
    return Color(
        red = base.red * inv + overlay.red * clamped,
        green = base.green * inv + overlay.green * clamped,
        blue = base.blue * inv + overlay.blue * clamped,
        alpha = 1f
    )
}

/**
 * Wraps LTR tokens (URLs, episode codes, ratios, percentages, file sizes) with Unicode LRI/PDI
 * isolation so mixed Arabic RTL strings never invert punctuation or digits.
 */
fun bidiLtr(text: String): String {
    if (text.isEmpty()) return text
    return "\u2066$text\u2069"
}

/**
 * Applies a smooth D-pad / keyboard focus ring and gentle scale emphasis for Android TV & tablet UX.
 */
fun Modifier.cinemaFocusRing(
    focused: Boolean,
    shape: Shape = RoundedCornerShape(20.dp),
    ringColor: Color? = null,
    scaleOnFocus: Float = 1.02f
): Modifier = composed {
    val activeColor = ringColor ?: MyPlyrThemeExtras.colors.focusRing
    val borderWidth by animateDpAsState(
        targetValue = if (focused) 2.dp else 0.dp,
        animationSpec = tween(150),
        label = "cinemaFocusWidth"
    )
    val scale by animateFloatAsState(
        targetValue = if (focused) scaleOnFocus else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "cinemaFocusScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(
            if (borderWidth > 0.dp) {
                Modifier.border(width = borderWidth, color = activeColor, shape = shape)
            } else {
                Modifier
            }
        )
}

/**
 * Suspends while loading a bitmap via [IptvImageLoader] with memory + disk + network cache.
 */
private suspend fun awaitImageBitmap(
    context: android.content.Context,
    url: String
): Pair<Bitmap?, Boolean> = suspendCancellableCoroutine { cont ->
    val cancel = IptvImageLoader.getInstance().loadBitmapCancellable(context, url) { bmp, fromMem ->
        if (cont.isActive) {
            cont.resume(bmp to fromMem)
        }
    }
    cont.invokeOnCancellation { cancel.run() }
}

/**
 * Suspends while resolving a series poster URL via [PosterResolver].
 */
private suspend fun awaitSeriesPosterUrl(
    context: android.content.Context,
    title: String
): String = suspendCancellableCoroutine { cont ->
    PosterResolver.get(context).resolvePosterUrl(title) { url ->
        if (cont.isActive) {
            cont.resume(url ?: "")
        }
    }
}

/**
 * Animated cinema shimmer placeholder surface.
 */
@Composable
fun MyPlyrShimmerBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp)
) {
    val extras = MyPlyrThemeExtras.colors
    val transition = rememberInfiniteTransition(label = "myplyrShimmer")
    val shift by transition.animateFloat(
        initialValue = -300f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerOffset"
    )
    val brush = Brush.linearGradient(
        colors = listOf(
            extras.shimmerBase,
            extras.shimmerHighlight,
            extras.shimmerBase
        ),
        start = Offset(shift, 0f),
        end = Offset(shift + 360f, 180f)
    )
    Box(
        modifier = modifier
            .clip(shape)
            .background(brush)
    )
}

/**
 * Horizontal shimmer skeleton strip for poster shelves while loading catalogs.
 */
@Composable
fun MyPlyrShimmerPosterRow(
    itemCount: Int = 4,
    cardWidth: Dp = 136.dp,
    aspectRatio: Float = 2f / 3f,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        userScrollEnabled = false
    ) {
        items(itemCount) {
            MyPlyrShimmerBox(
                modifier = Modifier
                    .width(cardWidth)
                    .aspectRatio(aspectRatio),
                shape = RoundedCornerShape(18.dp)
            )
        }
    }
}

/**
 * Vertical shimmer skeleton rows for library, streams, or channel lists while loading.
 */
@Composable
fun MyPlyrShimmerListPlaceholder(
    rowCount: Int = 5,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        repeat(rowCount) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MyPlyrShimmerBox(
                        modifier = Modifier.size(54.dp),
                        shape = RoundedCornerShape(14.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MyPlyrShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth(0.72f)
                                .height(14.dp),
                            shape = CircleShape
                        )
                        MyPlyrShimmerBox(
                            modifier = Modifier
                                .fillMaxWidth(0.45f)
                                .height(11.dp),
                            shape = CircleShape
                        )
                    }
                }
            }
        }
    }
}

/**
 * Asynchronous Compose image backed by [IptvImageLoader], with memory-hit instant display,
 * smooth network fade-in, shimmer while fetching, rich atmospheric fallback artwork when empty/missing,
 * and optional bitmap callback for ambient color extraction.
 */
@Composable
fun MyPlyrNetworkImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    @DrawableRes placeholderRes: Int = R.drawable.ic_movie,
    placeholderTint: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
    placeholderContainerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    onBitmapLoaded: ((Bitmap) -> Unit)? = null,
    showShimmerWhileLoading: Boolean = true
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val trimmed = remember(url) { url?.trim().orEmpty() }
    val memoryBmp = remember(trimmed) {
        if (trimmed.isNotEmpty()) IptvImageLoader.getInstance().getMemoryCachedBitmap(trimmed) else null
    }

    var loadedBmp by remember(trimmed) { mutableStateOf(memoryBmp) }
    var shouldFade by remember(trimmed) { mutableStateOf(false) }
    var isFetching by remember(trimmed) { mutableStateOf(trimmed.isNotEmpty() && memoryBmp == null) }

    LaunchedEffect(trimmed) {
        if (trimmed.isEmpty()) {
            loadedBmp = null
            isFetching = false
            return@LaunchedEffect
        }
        val mem = IptvImageLoader.getInstance().getMemoryCachedBitmap(trimmed)
        if (mem != null && !mem.isRecycled) {
            loadedBmp = mem
            shouldFade = false
            isFetching = false
            onBitmapLoaded?.invoke(mem)
            return@LaunchedEffect
        }
        isFetching = true
        val (bmp, fromMem) = awaitImageBitmap(context, trimmed)
        isFetching = false
        if (bmp != null && !bmp.isRecycled) {
            shouldFade = !fromMem
            loadedBmp = bmp
            onBitmapLoaded?.invoke(bmp)
        }
    }

    val imageAlpha by animateFloatAsState(
        targetValue = if (loadedBmp != null) 1f else 0f,
        animationSpec = tween(durationMillis = if (shouldFade) 220 else 0),
        label = "networkImageAlpha"
    )

    val imageBitmap: ImageBitmap? = remember(loadedBmp) {
        val b = loadedBmp
        if (b != null && !b.isRecycled) {
            try {
                b.asImageBitmap()
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
    }

    val topTone = remember(placeholderContainerColor, colorScheme.primary) {
        blendSurfaceColor(placeholderContainerColor, colorScheme.primary, 0.14f)
    }
    val bottomTone = remember(placeholderContainerColor, colorScheme.surfaceContainerLowest) {
        blendSurfaceColor(placeholderContainerColor, colorScheme.surfaceContainerLowest, 0.55f)
    }

    Box(
        modifier = modifier.background(
            Brush.verticalGradient(
                colors = listOf(topTone, placeholderContainerColor, bottomTone)
            )
        ),
        contentAlignment = Alignment.Center
    ) {
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(imageAlpha)
            )
        } else {
            if (isFetching && showShimmerWhileLoading) {
                MyPlyrShimmerBox(
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(0.dp)
                )
            } else {
                // Soft ambient radial bloom behind fallback emblem so empty artwork looks editorial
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
            }
            if (placeholderRes != 0) {
                Surface(
                    modifier = Modifier.size(50.dp),
                    shape = CircleShape,
                    color = colorScheme.surfaceContainer.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.7f))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(placeholderRes),
                            contentDescription = contentDescription,
                            tint = placeholderTint,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Resolves and renders a series poster by title via [PosterResolver] + [IptvImageLoader].
 */
@Composable
fun MyPlyrSeriesPosterImage(
    seriesTitle: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    @DrawableRes placeholderRes: Int = R.drawable.ic_series,
    onBitmapLoaded: ((Bitmap) -> Unit)? = null
) {
    val context = LocalContext.current
    val cleanTitle = remember(seriesTitle) { seriesTitle?.trim().orEmpty() }
    val cachedUrl = remember(cleanTitle) {
        if (cleanTitle.isNotEmpty()) PosterResolver.get(context).getCachedUrl(cleanTitle) else null
    }
    var resolvedUrl by remember(cleanTitle) { mutableStateOf(cachedUrl.orEmpty()) }

    LaunchedEffect(cleanTitle) {
        if (cleanTitle.isEmpty()) {
            resolvedUrl = ""
            return@LaunchedEffect
        }
        val immediate = PosterResolver.get(context).getCachedUrl(cleanTitle)
        if (!immediate.isNullOrEmpty()) {
            resolvedUrl = immediate
        } else {
            resolvedUrl = awaitSeriesPosterUrl(context, cleanTitle)
        }
    }

    MyPlyrNetworkImage(
        url = resolvedUrl,
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale,
        placeholderRes = placeholderRes,
        onBitmapLoaded = onBitmapLoaded
    )
}

/**
 * Convenience cinema poster image: displays [imageUrl] directly or resolves via [seriesTitleFallback].
 */
@Composable
fun MyPlyrPosterImage(
    imageUrl: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    seriesTitleFallback: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
    @DrawableRes placeholderRes: Int = R.drawable.ic_movie,
    onBitmapLoaded: ((Bitmap) -> Unit)? = null
) {
    val hasDirectUrl = !imageUrl.isNullOrBlank()
    if (hasDirectUrl || seriesTitleFallback.isNullOrBlank()) {
        MyPlyrNetworkImage(
            url = imageUrl,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale,
            placeholderRes = placeholderRes,
            onBitmapLoaded = onBitmapLoaded
        )
    } else {
        MyPlyrSeriesPosterImage(
            seriesTitle = seriesTitleFallback,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale,
            placeholderRes = placeholderRes,
            onBitmapLoaded = onBitmapLoaded
        )
    }
}

/**
 * Loads local video/audio thumbnails asynchronously via [LocalMediaScanner].
 */
@Composable
fun MyPlyrLocalMediaThumb(
    item: LocalMediaItem,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val memThumb = remember(item.id, item.path) { LocalMediaScanner.getCachedThumbnail(item) }
    var loadedBmp by remember(item.id, item.path) { mutableStateOf(memThumb) }

    LaunchedEffect(item.id, item.path, item.isVideo) {
        if (!item.isVideo) {
            loadedBmp = null
            return@LaunchedEffect
        }
        val cached = LocalMediaScanner.getCachedThumbnail(item)
        if (cached != null && !cached.isRecycled) {
            loadedBmp = cached
            return@LaunchedEffect
        }
        val bmp = suspendCancellableCoroutine<Bitmap?> { cont ->
            LocalMediaScanner.loadThumbnailBitmap(context, item) { b ->
                if (cont.isActive) cont.resume(b)
            }
        }
        if (bmp != null && !bmp.isRecycled) {
            loadedBmp = bmp
        }
    }

    val imageBitmap = remember(loadedBmp) {
        val b = loadedBmp
        if (b != null && !b.isRecycled) {
            try { b.asImageBitmap() } catch (_: Throwable) { null }
        } else null
    }

    val topTone = remember(colorScheme.surfaceContainerHigh, colorScheme.primary) {
        blendSurfaceColor(colorScheme.surfaceContainerHigh, colorScheme.primary, 0.14f)
    }

    Box(
        modifier = modifier.background(
            Brush.verticalGradient(
                colors = listOf(topTone, colorScheme.surfaceContainer)
            )
        ),
        contentAlignment = Alignment.Center
    ) {
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                painter = painterResource(if (item.isVideo) R.drawable.ic_video else R.drawable.ic_audio),
                contentDescription = item.title,
                tint = colorScheme.primary,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

/**
 * Full-screen atmospheric cinema backdrop with a clean, subtle ceiling bloom (avoiding muddy color wash).
 */
@Composable
fun MyPlyrCinemaScreenBackground(
    accentColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val isLight = MyPlyrThemeExtras.colors.isLight
    val glowAlpha = if (isLight) 0.07f else 0.10f
    val secondaryAlpha = if (isLight) 0.025f else 0.04f
    val animatedAccent by animateColorAsState(
        targetValue = accentColor,
        animationSpec = tween(durationMillis = 450),
        label = "screenAmbientAccent"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colorScheme.background)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(250.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            animatedAccent.copy(alpha = glowAlpha),
                            animatedAccent.copy(alpha = secondaryAlpha),
                            Color.Transparent
                        )
                    )
                )
        )
        content()
    }
}

/**
 * Alias for [MyPlyrCinemaScreenBackground] for semantic clarity across screens.
 */
@Composable
fun MyPlyrAmbientBackdrop(
    accentColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    MyPlyrCinemaScreenBackground(
        accentColor = accentColor,
        modifier = modifier,
        content = content
    )
}

/**
 * Smooth, RTL-aware rounded cinema progress bar.
 */
@Composable
fun MyPlyrProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 4.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
) {
    val clamped = progress.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clamped,
        animationSpec = tween(durationMillis = 240),
        label = "cinemaProgress"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(trackColor)
    ) {
        if (animatedProgress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(animatedProgress)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

/**
 * Material 3 surface with subtle spring press scaling, TV D-pad focus ring, and tactile haptic feedback.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MyPlyrPressableCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    shape: RoundedCornerShape = RoundedCornerShape(20.dp),
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    borderWidth: Dp = 1.dp,
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    enabled: Boolean = true,
    enableFocusRing: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val hostView = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.975f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "pressScale"
    )

    Surface(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (enableFocusRing) {
                    Modifier
                        .onFocusChanged { isFocused = it.isFocused }
                        .cinemaFocusRing(focused = isFocused && enabled, shape = shape)
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .combinedClickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(color = MaterialTheme.colorScheme.primary),
                onClick = {
                    UiPolish.performLightHaptic(hostView)
                    onClick()
                },
                onLongClick = onLongClick?.let { longAction ->
                    {
                        UiPolish.performLightHaptic(hostView)
                        longAction()
                    }
                }
            ),
        shape = shape,
        color = containerColor,
        border = if (borderWidth > 0.dp && !(enableFocusRing && isFocused)) {
            BorderStroke(borderWidth, borderColor)
        } else null,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation
    ) {
        Column(content = content)
    }
}

/**
 * Circular tonal/glass icon button (40dp–44dp comfortable touch target with TV focus ring).
 */
@Composable
fun MyPlyrCircleIconButton(
    @DrawableRes iconRes: Int,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    enableFocusRing: Boolean = true
) {
    val hostView = LocalView.current
    var isFocused by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier
            .size(size)
            .then(
                if (enableFocusRing) {
                    Modifier
                        .onFocusChanged { isFocused = it.isFocused }
                        .cinemaFocusRing(focused = isFocused, shape = CircleShape, scaleOnFocus = 1.06f)
                } else {
                    Modifier
                }
            )
            .clip(CircleShape)
            .clickable(
                indication = ripple(color = MaterialTheme.colorScheme.primary),
                interactionSource = remember { MutableInteractionSource() },
                role = Role.Button
            ) {
                UiPolish.performLightHaptic(hostView)
                onClick()
            },
        shape = CircleShape,
        color = containerColor,
        border = if (!(enableFocusRing && isFocused)) BorderStroke(1.dp, borderColor) else null
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * Unified top bar with safe status bar padding, optional glass mode, back navigation, subtitle, and actions.
 */
@Composable
fun MyPlyrTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    containerColor: Color = Color.Transparent,
    isGlass: Boolean = false,
    showBottomDivider: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val resolvedBg = if (isGlass && containerColor == Color.Transparent) {
        extras.glassSurface
    } else {
        containerColor
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = resolvedBg
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    MyPlyrCircleIconButton(
                        iconRes = R.drawable.ic_back,
                        contentDescription = stringResource(R.string.back),
                        onClick = onBack,
                        containerColor = colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = actions
                )
            }
            if (showBottomDivider) {
                HorizontalDivider(thickness = 1.dp, color = colorScheme.outline)
            }
        }
    }
}

/**
 * Modern pill search bar with animated focus stroke, RTL alignment, clear button, and optional trailing slot.
 */
@Composable
fun MyPlyrSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearchAction: (() -> Unit)? = null,
    trailingSlot: (@Composable RowScope.() -> Unit)? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val hostView = LocalView.current
    var focused by remember { mutableStateOf(false) }

    val borderColor by animateColorAsState(
        targetValue = if (focused) colorScheme.primary else colorScheme.outlineVariant,
        animationSpec = tween(180),
        label = "searchBorderColor"
    )
    val bgColor by animateColorAsState(
        targetValue = if (focused) {
            blendSurfaceColor(colorScheme.surfaceContainerHigh, colorScheme.primary, 0.08f)
        } else {
            colorScheme.surfaceContainerHigh
        },
        animationSpec = tween(180),
        label = "searchBgColor"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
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
                        text = placeholder,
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
                    keyboardActions = KeyboardActions(onSearch = { onSearchAction?.invoke() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused }
                )
            }
            if (trailingSlot != null) {
                Spacer(modifier = Modifier.width(6.dp))
                trailingSlot()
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

/**
 * Rounded cinema text field with RTL-safe BiDi support ([isLtrValue] for URLs/hosts/ports).
 */
@Composable
fun MyPlyrTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    isLtrValue: Boolean = false,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 4,
    @DrawableRes leadingIconRes: Int? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailingContent: (@Composable RowScope.() -> Unit)? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }

    val borderColor by animateColorAsState(
        targetValue = if (focused) colorScheme.primary else colorScheme.outlineVariant,
        animationSpec = tween(180),
        label = "fieldBorderColor"
    )
    val bgColor by animateColorAsState(
        targetValue = if (focused) {
            blendSurfaceColor(colorScheme.surfaceContainerHigh, colorScheme.primary, 0.06f)
        } else {
            colorScheme.surfaceContainerHigh
        },
        animationSpec = tween(180),
        label = "fieldBgColor"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (focused) colorScheme.primary else colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
            )
        }
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            shape = RoundedCornerShape(16.dp),
            color = bgColor,
            border = BorderStroke(if (focused) 1.5.dp else 1.dp, borderColor)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (leadingIconRes != null) {
                    Icon(
                        painter = painterResource(leadingIconRes),
                        contentDescription = null,
                        tint = if (focused) colorScheme.primary else colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                textDirection = if (isLtrValue) TextDirection.Ltr else TextDirection.Content
                            ),
                            color = colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = singleLine,
                        maxLines = maxLines,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = colorScheme.onSurface,
                            textDirection = if (isLtrValue) TextDirection.Ltr else TextDirection.Content
                        ),
                        cursorBrush = SolidColor(colorScheme.primary),
                        keyboardOptions = keyboardOptions,
                        keyboardActions = keyboardActions,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focused = it.isFocused }
                    )
                }
                if (trailingContent != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    trailingContent()
                }
            }
        }
    }
}

/**
 * Compact capsule badge with optional tabular numerals and icon.
 */
@Composable
fun MyPlyrBadgePill(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    borderColor: Color? = null,
    @DrawableRes iconRes: Int? = null
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        border = borderColor?.let { BorderStroke(1.dp, it) }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (iconRes != null) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(12.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Section header with colored accent bar and optional trailing link/pill + auto-mirrored chevron.
 */
@Composable
fun MyPlyrSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    @DrawableRes iconRes: Int? = null,
    trailingText: String? = null,
    onTrailingClick: (() -> Unit)? = null,
    showTrailingChevron: Boolean = true
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.5.dp)
                .height(16.dp)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        listOf(colorScheme.primary, colorScheme.secondary)
                    )
                )
        )
        Spacer(modifier = Modifier.width(8.dp))
        if (iconRes != null) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = colorScheme.onBackground,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!trailingText.isNullOrBlank()) {
            val hostView = LocalView.current
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .then(
                        if (onTrailingClick != null) {
                            Modifier.clickable {
                                UiPolish.performLightHaptic(hostView)
                                onTrailingClick()
                            }
                        } else Modifier
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = trailingText,
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.primary
                )
                if (onTrailingClick != null && showTrailingChevron) {
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_end),
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

/**
 * Segmented capsule tab bar for 2–4 equal-weight views with TV focus ring and tab semantics.
 */
@Composable
fun <T> MyPlyrSegmentedTabs(
    items: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val hostView = LocalView.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CircleShape,
        color = colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items.forEach { (key, label) ->
                val active = key == selected
                var focused by remember { mutableStateOf(false) }
                val bg by animateColorAsState(
                    targetValue = if (active) colorScheme.primary else Color.Transparent,
                    animationSpec = tween(200),
                    label = "segBg"
                )
                val fg by animateColorAsState(
                    targetValue = if (active) contrastForegroundFor(colorScheme.primary) else colorScheme.onSurfaceVariant,
                    animationSpec = tween(200),
                    label = "segFg"
                )
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .onFocusChanged { focused = it.isFocused }
                        .cinemaFocusRing(focused = focused, shape = CircleShape, scaleOnFocus = 1.015f)
                        .clip(CircleShape)
                        .semantics {
                            role = Role.Tab
                            this.selected = active
                        }
                        .clickable {
                            if (!active) {
                                UiPolish.performLightHaptic(hostView)
                                onSelect(key)
                            }
                        },
                    shape = CircleShape,
                    color = bg
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold
                            ),
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Scrollable horizontal filter chips row with optional leading icons and TV focus ring.
 */
@Composable
fun <T> MyPlyrFilterChipRow(
    items: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    leadingIcons: Map<T, Int> = emptyMap()
) {
    val colorScheme = MaterialTheme.colorScheme
    val hostView = LocalView.current
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(items, key = { it.first.toString() }) { (key, label) ->
            val active = key == selected
            var focused by remember { mutableStateOf(false) }
            val bg by animateColorAsState(
                targetValue = if (active) {
                    blendSurfaceColor(colorScheme.surfaceContainerHigh, colorScheme.primary, 0.22f)
                } else {
                    colorScheme.surfaceContainerLow
                },
                animationSpec = tween(180),
                label = "chipBg"
            )
            val border by animateColorAsState(
                targetValue = when {
                    focused -> MyPlyrThemeExtras.colors.focusRing
                    active -> colorScheme.primary
                    else -> colorScheme.outlineVariant
                },
                animationSpec = tween(180),
                label = "chipBorder"
            )
            val textColor by animateColorAsState(
                targetValue = if (active) colorScheme.primary else colorScheme.onSurfaceVariant,
                animationSpec = tween(180),
                label = "chipText"
            )
            val iconRes = leadingIcons[key]
            Surface(
                modifier = Modifier
                    .height(38.dp)
                    .onFocusChanged { focused = it.isFocused }
                    .clip(CircleShape)
                    .semantics {
                        role = Role.Tab
                        this.selected = active
                    }
                    .clickable {
                        UiPolish.performLightHaptic(hostView)
                        onSelect(key)
                    },
                shape = CircleShape,
                color = bg,
                border = BorderStroke(if (focused) 2.dp else if (active) 1.25.dp else 1.dp, border)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 14.dp)
                ) {
                    if (iconRes != null) {
                        Icon(
                            painter = painterResource(iconRes),
                            contentDescription = null,
                            tint = textColor,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = textColor,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Flagship seamless cinema Hero Spotlight Card with ambient radial glow, multi-stop scrim,
 * circular play CTA, and optional progress bar.
 */
@Composable
fun MyPlyrHeroSpotlightCard(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    imageUrl: String? = null,
    seriesTitleFallback: String? = null,
    badgeText: String? = null,
    progressFraction: Float? = null,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    onAccentExtracted: ((Color) -> Unit)? = null,
    actionContentDescription: String? = null,
    @DrawableRes actionIconRes: Int = R.drawable.ic_play,
    height: Dp = 196.dp,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val fallbackArgb = colorScheme.primary.toArgb()

    MyPlyrPressableCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        containerColor = colorScheme.surfaceContainer,
        borderColor = accentColor.copy(alpha = 0.45f),
        borderWidth = 1.25.dp,
        shadowElevation = 8.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
        ) {
            MyPlyrPosterImage(
                imageUrl = imageUrl,
                seriesTitleFallback = seriesTitleFallback,
                contentDescription = title,
                placeholderRes = R.drawable.ic_movie,
                modifier = Modifier.fillMaxSize(),
                onBitmapLoaded = onAccentExtracted?.let { cb ->
                    { bmp ->
                        val extracted = UiPolish.extractAmbientAccent(bmp, fallbackArgb)
                        cb(Color(extracted))
                    }
                }
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.24f),
                                Color.Transparent
                            )
                        )
                    )
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to extras.scrimLight,
                            0.45f to extras.scrimMid,
                            1.0f to extras.scrimDark
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        if (!badgeText.isNullOrBlank()) {
                            Surface(
                                shape = CircleShape,
                                color = accentColor.copy(alpha = 0.24f),
                                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f))
                            ) {
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extras.onScrimText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            color = extras.onScrimText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (subtitle.isNotBlank()) {
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = extras.onScrimSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Surface(
                        modifier = Modifier.size(50.dp),
                        shape = CircleShape,
                        color = colorScheme.primary,
                        shadowElevation = 6.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(actionIconRes),
                                contentDescription = actionContentDescription ?: title,
                                tint = contrastForegroundFor(colorScheme.primary),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                if (progressFraction != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    MyPlyrProgressBar(
                        progress = progressFraction,
                        height = 4.dp,
                        color = colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.24f)
                    )
                }
            }
        }
    }
}

/**
 * Flagship seamless cinema Poster Card supporting 2:3 movie/series posters and 16:10 live/continue cards.
 */
@Composable
fun MyPlyrPosterCard(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    imageUrl: String? = null,
    seriesTitleFallback: String? = null,
    subtitle: String? = null,
    rating: String? = null,
    badgeText: String? = null,
    badgeContainerColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.90f),
    badgeContentColor: Color = contrastForegroundFor(MaterialTheme.colorScheme.primary),
    isWatched: Boolean = false,
    isFavorite: Boolean = false,
    progressFraction: Float? = null,
    aspectRatio: Float = 2f / 3f,
    contentScale: ContentScale = ContentScale.Crop,
    @DrawableRes placeholderRes: Int = R.drawable.ic_movie,
    overlayTitle: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    topStartExtra: (@Composable BoxScope.() -> Unit)? = null,
    topEndExtra: (@Composable BoxScope.() -> Unit)? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors

    MyPlyrPressableCard(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        containerColor = colorScheme.surfaceContainerLow,
        borderColor = colorScheme.outlineVariant.copy(alpha = 0.65f),
        shadowElevation = 4.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
        ) {
            MyPlyrPosterImage(
                imageUrl = imageUrl,
                seriesTitleFallback = seriesTitleFallback,
                contentDescription = title,
                placeholderRes = placeholderRes,
                contentScale = contentScale,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (contentScale == ContentScale.Fit) Modifier.padding(12.dp) else Modifier)
            )

            // Smooth full-bleed multi-stop scrim keeping corners subtle and title footer ultra-legible
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to extras.scrimLight,
                            0.48f to Color.Transparent,
                            0.74f to extras.scrimMid,
                            1.0f to extras.scrimDark
                        )
                    )
            )

            // Top-start rating pill or custom slot
            if (!rating.isNullOrBlank()) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xD90A0E17),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(7.dp)
                ) {
                    Text(
                        text = bidiLtr("★ $rating"),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = extras.gold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp)
                    )
                }
            } else if (topStartExtra != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(7.dp),
                    content = topStartExtra
                )
            }

            // Top-end status indicators (watched / favorite / extra slot)
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isWatched) {
                    Surface(
                        shape = CircleShape,
                        color = extras.successContainer.copy(alpha = 0.92f),
                        border = BorderStroke(1.dp, extras.success.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = "✓",
                            style = MaterialTheme.typography.labelSmall,
                            color = extras.success,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                if (isFavorite) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xCC0A0E17),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                        modifier = Modifier.size(24.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_star_filled),
                                contentDescription = stringResource(R.string.a11y_favorite),
                                tint = colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
                if (topEndExtra != null) {
                    Box(content = topEndExtra)
                }
            }

            if (overlayTitle) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (!badgeText.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = badgeContainerColor
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeContentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                        color = extras.onScrimText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = extras.onScrimSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (progressFraction != null) {
                        Spacer(modifier = Modifier.height(2.dp))
                        MyPlyrProgressBar(
                            progress = progressFraction,
                            height = 3.dp,
                            color = colorScheme.primary,
                            trackColor = Color.White.copy(alpha = 0.25f)
                        )
                    }
                }
            } else if (progressFraction != null) {
                MyPlyrProgressBar(
                    progress = progressFraction,
                    height = 3.dp,
                    color = colorScheme.primary,
                    trackColor = Color.White.copy(alpha = 0.25f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                )
            }
        }

        if (!overlayTitle) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 11.sp,
                            fontFeatureSettings = "tnum"
                        ),
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Unified list/action card for library items, IPTV channels/servers, history, downloads, local media, and EPG rows.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MyPlyrMediaListCard(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    metaLine: String? = null,
    progressFraction: Float? = null,
    accentStripeColor: Color? = null,
    isSelected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    badgesContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val cardBg = if (isSelected) {
        blendSurfaceColor(colorScheme.surfaceContainer, colorScheme.primary, 0.12f)
    } else {
        colorScheme.surfaceContainer
    }
    val borderColor = if (isSelected) colorScheme.primary else colorScheme.outlineVariant

    MyPlyrPressableCard(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        containerColor = cardBg,
        borderColor = borderColor,
        borderWidth = if (isSelected) 1.5.dp else 1.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (accentStripeColor != null) {
                    Box(
                        modifier = Modifier
                            .width(3.5.dp)
                            .height(36.dp)
                            .clip(CircleShape)
                            .background(accentStripeColor)
                    )
                }
                if (leadingContent != null) {
                    leadingContent()
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!metaLine.isNullOrBlank()) {
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.5.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = MyPlyrThemeExtras.colors.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (badgesContent != null) {
                        Spacer(modifier = Modifier.height(2.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            badgesContent()
                        }
                    }
                }
                if (trailingContent != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        content = trailingContent
                    )
                }
            }
            if (progressFraction != null) {
                MyPlyrProgressBar(
                    progress = progressFraction,
                    height = 3.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 10.dp)
                )
            }
        }
    }
}

/**
 * Expressive centered empty/error card with optional primary & secondary buttons.
 */
@Composable
fun MyPlyrEmptyStateCard(
    @DrawableRes iconRes: Int,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    primaryLabel: String? = null,
    onPrimaryClick: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondaryClick: (() -> Unit)? = null
) {
    val colorScheme = MaterialTheme.colorScheme
    val hostView = LocalView.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        shape = RoundedCornerShape(26.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(
                        Brush.radialGradient(
                            listOf(colorScheme.primary.copy(alpha = 0.22f), Color.Transparent)
                        ),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.size(60.dp),
                    shape = CircleShape,
                    color = colorScheme.primary.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.30f))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(iconRes),
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            if (subtitle.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            if (!primaryLabel.isNullOrBlank() && onPrimaryClick != null) {
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = {
                        UiPolish.performLightHaptic(hostView)
                        onPrimaryClick()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.primary,
                        contentColor = contrastForegroundFor(colorScheme.primary)
                    ),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = primaryLabel,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            if (!secondaryLabel.isNullOrBlank() && onSecondaryClick != null) {
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = {
                        UiPolish.performLightHaptic(hostView)
                        onSecondaryClick()
                    }
                ) {
                    Text(
                        text = secondaryLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = colorScheme.primary
                    )
                }
            }
        }
    }
}

enum class HomeNavDestination {
    HOME, SERIES, IPTV, LOCAL, HISTORY
}

data class HomeNavItem(
    val destination: HomeNavDestination,
    val labelRes: Int,
    @DrawableRes val iconRes: Int
)

/**
 * Floating frosted cinema dock navigation bar shared on Home:
 * high-opacity frosted backdrop preventing text bleed-through, top specular highlight rim,
 * active tonal capsule, TV focus ring, and proper tab semantics.
 */
@Composable
fun MyPlyrFloatingBottomBar(
    selected: HomeNavDestination,
    showSeriesAndLocal: Boolean,
    onSelect: (HomeNavDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val hostView = LocalView.current

    val navItems = remember(showSeriesAndLocal) {
        buildList {
            add(HomeNavItem(HomeNavDestination.HOME, R.string.tab_home, R.drawable.ic_home))
            if (showSeriesAndLocal) {
                add(HomeNavItem(HomeNavDestination.SERIES, R.string.tab_series, R.drawable.ic_series))
            }
            add(HomeNavItem(HomeNavDestination.IPTV, R.string.tab_iptv, R.drawable.ic_tv))
            if (showSeriesAndLocal) {
                add(HomeNavItem(HomeNavDestination.LOCAL, R.string.tab_local_media, R.drawable.ic_folder))
            }
            add(HomeNavItem(HomeNavDestination.HISTORY, R.string.history_title, R.drawable.ic_history))
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = extras.glassSurface,
            border = BorderStroke(1.2.dp, extras.glassStroke),
            shadowElevation = 18.dp
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                // Top specular glass edge reflection
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(22.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    extras.glassHighlight,
                                    Color.Transparent
                                )
                            )
                        )
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    navItems.forEach { item ->
                        val isSelected = item.destination == selected
                        var focused by remember { mutableStateOf(false) }
                        val pillColor by animateColorAsState(
                            targetValue = if (isSelected) {
                                colorScheme.primary.copy(alpha = if (extras.isLight) 0.14f else 0.22f)
                            } else {
                                Color.Transparent
                            },
                            animationSpec = tween(220),
                            label = "navPillColor"
                        )
                        val contentColor by animateColorAsState(
                            targetValue = if (isSelected) colorScheme.primary else colorScheme.onSurfaceVariant,
                            animationSpec = tween(220),
                            label = "navContentColor"
                        )
                        val iconScale by animateFloatAsState(
                            targetValue = if (isSelected) 1.08f else 1f,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                            label = "navIconScale"
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .onFocusChanged { focused = it.isFocused }
                                .cinemaFocusRing(
                                    focused = focused,
                                    shape = RoundedCornerShape(22.dp),
                                    scaleOnFocus = 1.03f
                                )
                                .clip(RoundedCornerShape(22.dp))
                                .background(pillColor)
                                .then(
                                    if (isSelected && !focused) {
                                        Modifier.border(
                                            width = 1.dp,
                                            color = colorScheme.primary.copy(alpha = 0.26f),
                                            shape = RoundedCornerShape(22.dp)
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .semantics {
                                    role = Role.Tab
                                    this.selected = isSelected
                                }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = ripple(color = colorScheme.primary)
                                ) {
                                    UiPolish.performLightHaptic(hostView)
                                    onSelect(item.destination)
                                }
                                .padding(vertical = 7.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                painter = painterResource(item.iconRes),
                                contentDescription = stringResource(item.labelRes),
                                tint = contentColor,
                                modifier = Modifier
                                    .size(20.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = stringResource(item.labelRes),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = contentColor,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Shared glass modal bottom sheet container with top specular sheen, drag handle,
 * optional title/subtitle/close header, and navigation bar padding inside the solid surface.
 */
@Composable
fun MyPlyrGlassSheetContainer(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    onClose: (() -> Unit)? = null,
    maxHeightFraction: Float = 0.88f,
    headerActions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    val config = LocalConfiguration.current
    val maxSheetHeight = (config.screenHeightDp * maxHeightFraction.coerceIn(0.4f, 0.96f)).dp
        .coerceAtLeast(280.dp)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .heightIn(max = maxSheetHeight),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, extras.glassStroke),
        tonalElevation = 0.dp
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                extras.glassHighlight.copy(alpha = 0.16f),
                                Color.Transparent
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(top = 12.dp, bottom = 18.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(40.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colorScheme.onSurfaceVariant.copy(alpha = 0.36f))
                )

                if (!title.isNullOrBlank() || onClose != null || headerActions != null) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            if (!title.isNullOrBlank()) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!subtitle.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (headerActions != null) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                content = headerActions
                            )
                        }
                        if (onClose != null) {
                            MyPlyrCircleIconButton(
                                iconRes = R.drawable.ic_close,
                                contentDescription = stringResource(R.string.a11y_close),
                                onClick = onClose,
                                size = 38.dp,
                                iconSize = 18.dp
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                } else {
                    Spacer(modifier = Modifier.height(12.dp))
                }

                content()
            }
        }
    }
}

/**
 * Reusable Material 3 Compose confirmation dialog matching the app's rounded cinema aesthetic.
 */
@Composable
fun MyPlyrConfirmDialog(
    title: String?,
    message: String,
    confirmText: String,
    dismissText: String = stringResource(R.string.cancel),
    isDestructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(26.dp),
        containerColor = colorScheme.surfaceContainerLow,
        title = title?.let {
            {
                Text(
                    text = it,
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.onSurface
                )
            }
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDestructive) extras.danger else colorScheme.primary,
                    contentColor = if (isDestructive) Color.White else contrastForegroundFor(colorScheme.primary)
                )
            ) {
                Text(text = confirmText, style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = dismissText,
                    style = MaterialTheme.typography.labelLarge,
                    color = colorScheme.onSurfaceVariant
                )
            }
        }
    )
}

/**
 * Reusable Material 3 Compose form/input dialog matching the cinema design system.
 */
@Composable
fun MyPlyrFormDialog(
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dismissText: String = stringResource(R.string.cancel),
    confirmEnabled: Boolean = true,
    isDestructive: Boolean = false,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val extras = MyPlyrThemeExtras.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        shape = RoundedCornerShape(26.dp),
        containerColor = colorScheme.surfaceContainerLow,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.onSurface
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = confirmEnabled,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDestructive) extras.danger else colorScheme.primary,
                    contentColor = if (isDestructive) Color.White else contrastForegroundFor(colorScheme.primary)
                )
            ) {
                Text(text = confirmText, style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = dismissText,
                    style = MaterialTheme.typography.labelLarge,
                    color = colorScheme.onSurfaceVariant
                )
            }
        }
    )
}
