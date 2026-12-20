package com.myplyr.mobile.compose

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.ThemePickerSheet
import com.myplyr.mobile.UiPolish

/**
 * Jetpack Compose Material 3 Theme Picker bottom sheet, callable directly from Java activities.
 */
object ThemePickerComposeSheet {

    /**
     * Opens the Material 3 Compose Theme Picker inside a [com.google.android.material.bottomsheet.BottomSheetDialog].
     * Persists via [SettingsStore.setAppTheme], updates night mode via [SettingsStore.applyNightMode],
     * and notifies [listener] only when Activity recreation is not already triggered by night-mode switch.
     */
    @JvmStatic
    @JvmOverloads
    fun show(
        context: Context,
        currentTheme: String = SettingsStore(context).appTheme,
        listener: ThemePickerSheet.Listener?
    ) {
        val resolvedCurrent = MyPlyrComposeThemeDefaults.normalizeThemeId(currentTheme)
        ComposeSheetHost.showBottomSheet(
            context = context,
            themeId = resolvedCurrent,
            cancelable = true
        ) { dialog ->
            ThemePickerSheetContent(
                currentTheme = resolvedCurrent,
                onClose = { dialog.dismiss() },
                onThemePicked = { pickedTheme ->
                    SettingsStore(context).setAppTheme(pickedTheme)
                    dialog.dismiss()
                    val nightChanged = SettingsStore.applyNightMode(context)
                    if (!nightChanged) {
                        listener?.onThemeChanged(pickedTheme)
                    }
                }
            )
        }
    }
}

@Composable
internal fun ThemePickerSheetContent(
    currentTheme: String,
    onThemePicked: (String) -> Unit,
    onClose: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val themes = remember { SettingsStore.ALL_THEMES.toList() }

    MyPlyrGlassSheetContainer(
        title = stringResource(R.string.theme_picker_title),
        subtitle = stringResource(R.string.theme_picker_subtitle),
        onClose = onClose,
        maxHeightFraction = 0.88f
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 8.dp)
        ) {
            items(items = themes, key = { it }) { themeId ->
                val spec = remember(themeId, context) {
                    MyPlyrComposeThemeDefaults.specFor(themeId, context)
                }
                ThemeOptionCard(
                    themeId = themeId,
                    spec = spec,
                    selected = themeId == currentTheme,
                    onClick = {
                        UiPolish.performLightHaptic(hostView)
                        onThemePicked(themeId)
                    }
                )
            }
        }
    }
}

@Composable
private fun ThemeOptionCard(
    themeId: String,
    spec: MyPlyrThemeSpec,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.975f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "themeCardScale"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            focused -> MyPlyrThemeExtras.colors.focusRing
            selected -> colorScheme.primary
            else -> colorScheme.outlineVariant
        },
        animationSpec = tween(durationMillis = 200),
        label = "themeCardBorderColor"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (selected || focused) 2.dp else 1.dp,
        animationSpec = tween(durationMillis = 200),
        label = "themeCardBorderWidth"
    )
    val cardBackground by animateColorAsState(
        targetValue = if (selected) {
            blendSurfaceColor(colorScheme.surfaceContainer, colorScheme.primary, 0.14f)
        } else {
            colorScheme.surfaceContainer
        },
        animationSpec = tween(durationMillis = 200),
        label = "themeCardBackground"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(18.dp))
            .semantics { this.selected = selected }
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = colorScheme.primary),
                role = Role.RadioButton,
                onClick = onClick
            ),
        shape = RoundedCornerShape(18.dp),
        color = cardBackground,
        border = BorderStroke(borderWidth, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ThreeColorSwatchPill(
                palette = spec.palette,
                isLightPreview = spec.isLight
            )

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(SettingsStore.themeNameRes(themeId)),
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(MyPlyrComposeThemeDefaults.themeDescriptionRes(themeId)),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            SelectionBadge(selected = selected)
        }
    }
}

@Composable
private fun ThreeColorSwatchPill(
    palette: MyPlyrThemePalette,
    isLightPreview: Boolean
) {
    // Keep all 8 dark theme previews dark even when Light Theme is active
    val capsuleFill = if (isLightPreview) {
        Color(0xFFE2E8F2)
    } else {
        Color(0xFF0A0E17)
    }
    val capsuleBorder = if (isLightPreview) {
        Color(0x330F172A)
    } else {
        Color(0x38FFFFFF)
    }

    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(capsuleFill)
            .border(width = 1.dp, color = capsuleBorder, shape = CircleShape)
            .padding(horizontal = 7.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SwatchCircle(color = palette.background)
        SwatchCircle(color = palette.surface)
        SwatchCircle(color = palette.accent)
    }
}

@Composable
private fun SwatchCircle(color: Color) {
    val ringColor = if (color.luminance() > 0.6f) {
        Color(0x330F172A)
    } else {
        Color(0x45FFFFFF)
    }
    Box(
        modifier = Modifier
            .size(16.dp)
            .clip(CircleShape)
            .background(color)
            .border(width = 1.dp, color = ringColor, shape = CircleShape)
    )
}

@Composable
private fun SelectionBadge(selected: Boolean) {
    val colorScheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier.size(26.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .border(
                    width = 1.5.dp,
                    color = if (selected) colorScheme.primary else colorScheme.outlineVariant,
                    shape = CircleShape
                )
        )
        AnimatedVisibility(
            visible = selected,
            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.6f, animationSpec = tween(180)),
            exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.6f, animationSpec = tween(120))
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = stringResource(R.string.theme_preview_cd),
                    tint = colorScheme.onPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
