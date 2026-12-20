package com.myplyr.mobile.compose

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.myplyr.mobile.R
import com.myplyr.mobile.SettingsStore

/**
 * Three-color preview swatch matching MyPlyr's cinema theme palette (background, elevated surface, accent).
 */
data class MyPlyrThemePalette(
    val background: Color,
    val surface: Color,
    val accent: Color
)

/**
 * Full Compose theme specification for one of MyPlyr's 9 theme IDs.
 */
data class MyPlyrThemeSpec(
    val id: String,
    val isLight: Boolean,
    val palette: MyPlyrThemePalette,
    val colorScheme: ColorScheme
)

/**
 * Pure-JVM & Android theme mapper translating all 9 [SettingsStore.ALL_THEMES] identifiers
 * into Material 3 [ColorScheme]s and 3-color preview palettes.
 */
object MyPlyrComposeThemeDefaults {

    private val LightTextPrimary = Color(0xFF0F172A)
    private val LightTextSecondary = Color(0xFF475569)
    private val DarkTextPrimary = Color(0xFFEEF2F7)
    private val DarkTextSecondary = Color(0xFFA6B2C3)
    private val DarkError = Color(0xFFF85149)
    private val DarkOnError = Color(0xFF070A10)
    private val DarkErrorContainer = Color(0xFF3B1B20)
    private val DarkOnErrorContainer = Color(0xFFFFDAD6)
    private val LightError = Color(0xFFDC2626)
    private val LightErrorContainer = Color(0xFFFEE2E2)
    private val LightOnErrorContainer = Color(0xFF7F1D1D)

    private val DefaultColorScheme = darkColorScheme(
        primary = Color(0xFFFF6D2E),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF3D1D10),
        onPrimaryContainer = Color(0xFFFFD8C8),
        secondary = Color(0xFFFF8F50),
        onSecondary = Color(0xFF070A10),
        secondaryContainer = Color(0xFF2B1811),
        onSecondaryContainer = Color(0xFFFFE1D2),
        tertiary = Color(0xFF38BDF8),
        onTertiary = Color(0xFF070A10),
        tertiaryContainer = Color(0xFF0E2A3F),
        onTertiaryContainer = Color(0xFFBAE6FD),
        background = Color(0xFF070A10),
        onBackground = DarkTextPrimary,
        surface = Color(0xFF0E1420),
        onSurface = DarkTextPrimary,
        surfaceVariant = Color(0xFF1B263B),
        onSurfaceVariant = DarkTextSecondary,
        surfaceDim = Color(0xFF05070B),
        surfaceBright = Color(0xFF23314B),
        surfaceContainerLowest = Color(0xFF070A10),
        surfaceContainerLow = Color(0xFF0E1420),
        surfaceContainer = Color(0xFF141D2E),
        surfaceContainerHigh = Color(0xFF1B263B),
        surfaceContainerHighest = Color(0xFF23314B),
        inverseSurface = DarkTextPrimary,
        inverseOnSurface = Color(0xFF070A10),
        inversePrimary = Color(0xFFEA580C),
        outline = Color(0x1FFFFFFF),
        outlineVariant = Color(0x33FFFFFF),
        error = DarkError,
        onError = DarkOnError,
        errorContainer = DarkErrorContainer,
        onErrorContainer = DarkOnErrorContainer,
        scrim = Color(0xCC05070B)
    )

    private val LightColorScheme = lightColorScheme(
        primary = Color(0xFFEA580C),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFEDD5),
        onPrimaryContainer = Color(0xFF7C2D12),
        secondary = Color(0xFFF97316),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFFF1E6),
        onSecondaryContainer = Color(0xFF7C2D12),
        tertiary = Color(0xFF0284C7),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFE0F2FE),
        onTertiaryContainer = Color(0xFF0C4A6E),
        background = Color(0xFFF4F6FA),
        onBackground = LightTextPrimary,
        surface = Color(0xFFFFFFFF),
        onSurface = LightTextPrimary,
        surfaceVariant = Color(0xFFEEF2F8),
        onSurfaceVariant = LightTextSecondary,
        surfaceDim = Color(0xFFE2E8F2),
        surfaceBright = Color(0xFFFFFFFF),
        surfaceContainerLowest = Color(0xFFF4F6FA),
        surfaceContainerLow = Color(0xFFFFFFFF),
        surfaceContainer = Color(0xFFFFFFFF),
        surfaceContainerHigh = Color(0xFFEEF2F8),
        surfaceContainerHighest = Color(0xFFE2E8F2),
        inverseSurface = Color(0xFF0E1420),
        inverseOnSurface = DarkTextPrimary,
        inversePrimary = Color(0xFFFF8F50),
        outline = Color(0x1F0F172A),
        outlineVariant = Color(0x330F172A),
        error = LightError,
        onError = Color.White,
        errorContainer = LightErrorContainer,
        onErrorContainer = LightOnErrorContainer,
        scrim = Color(0x800F172A)
    )

    private val AmoledColorScheme = darkColorScheme(
        primary = Color(0xFFFF6D2E),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF3D1D10),
        onPrimaryContainer = Color(0xFFFFD8C8),
        secondary = Color(0xFFFF8F50),
        onSecondary = Color(0xFF000000),
        secondaryContainer = Color(0xFF28140C),
        onSecondaryContainer = Color(0xFFFFD8C8),
        tertiary = Color(0xFF38BDF8),
        onTertiary = Color(0xFF000000),
        tertiaryContainer = Color(0xFF0B2233),
        onTertiaryContainer = Color(0xFFBAE6FD),
        background = Color(0xFF000000),
        onBackground = DarkTextPrimary,
        surface = Color(0xFF0B0B0D),
        onSurface = DarkTextPrimary,
        surfaceVariant = Color(0xFF1D1D20),
        onSurfaceVariant = DarkTextSecondary,
        surfaceDim = Color(0xFF000000),
        surfaceBright = Color(0xFF27272B),
        surfaceContainerLowest = Color(0xFF000000),
        surfaceContainerLow = Color(0xFF0B0B0D),
        surfaceContainer = Color(0xFF141416),
        surfaceContainerHigh = Color(0xFF1D1D20),
        surfaceContainerHighest = Color(0xFF27272B),
        inverseSurface = DarkTextPrimary,
        inverseOnSurface = Color(0xFF000000),
        inversePrimary = Color(0xFFEA580C),
        outline = Color(0x26FFFFFF),
        outlineVariant = Color(0x3DFFFFFF),
        error = DarkError,
        onError = DarkOnError,
        errorContainer = DarkErrorContainer,
        onErrorContainer = DarkOnErrorContainer,
        scrim = Color(0xD9000000)
    )

    private val OceanColorScheme = darkColorScheme(
        primary = Color(0xFF0284C7),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF0C2E45),
        onPrimaryContainer = Color(0xFFBAE6FD),
        secondary = Color(0xFF38BDF8),
        onSecondary = Color(0xFF070A10),
        secondaryContainer = Color(0xFF0F293D),
        onSecondaryContainer = Color(0xFFE0F2FE),
        tertiary = Color(0xFF2DD4BF),
        onTertiary = Color(0xFF070A10),
        tertiaryContainer = Color(0xFF0F2E2B),
        onTertiaryContainer = Color(0xFFCCFBF1),
        background = Color(0xFF070A10),
        onBackground = DarkTextPrimary,
        surface = Color(0xFF111826),
        onSurface = DarkTextPrimary,
        surfaceVariant = Color(0xFF22304A),
        onSurfaceVariant = DarkTextSecondary,
        surfaceDim = Color(0xFF05070B),
        surfaceBright = Color(0xFF2A3C5C),
        surfaceContainerLowest = Color(0xFF070A10),
        surfaceContainerLow = Color(0xFF111826),
        surfaceContainer = Color(0xFF182236),
        surfaceContainerHigh = Color(0xFF22304A),
        surfaceContainerHighest = Color(0xFF2A3C5C),
        inverseSurface = DarkTextPrimary,
        inverseOnSurface = Color(0xFF070A10),
        inversePrimary = Color(0xFF0369A1),
        outline = Color(0x1FFFFFFF),
        outlineVariant = Color(0x33FFFFFF),
        error = DarkError,
        onError = DarkOnError,
        errorContainer = DarkErrorContainer,
        onErrorContainer = DarkOnErrorContainer,
        scrim = Color(0xCC05070B)
    )

    private val CyberpunkColorScheme = darkColorScheme(
        primary = Color(0xFFA855F7),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF321652),
        onPrimaryContainer = Color(0xFFF3E8FF),
        secondary = Color(0xFFE879F9),
        onSecondary = Color(0xFF0D0614),
        secondaryContainer = Color(0xFF3B154A),
        onSecondaryContainer = Color(0xFFFAE8FF),
        tertiary = Color(0xFF22D3EE),
        onTertiary = Color(0xFF0D0614),
        tertiaryContainer = Color(0xFF123240),
        onTertiaryContainer = Color(0xFFCFFAFE),
        background = Color(0xFF0D0614),
        onBackground = DarkTextPrimary,
        surface = Color(0xFF1A0F2E),
        onSurface = DarkTextPrimary,
        surfaceVariant = Color(0xFF2C184B),
        onSurfaceVariant = DarkTextSecondary,
        surfaceDim = Color(0xFF08040D),
        surfaceBright = Color(0xFF361E5A),
        surfaceContainerLowest = Color(0xFF0D0614),
        surfaceContainerLow = Color(0xFF1A0F2E),
        surfaceContainer = Color(0xFF23133D),
        surfaceContainerHigh = Color(0xFF2C184B),
        surfaceContainerHighest = Color(0xFF361E5A),
        inverseSurface = DarkTextPrimary,
        inverseOnSurface = Color(0xFF0D0614),
        inversePrimary = Color(0xFF9333EA),
        outline = Color(0x22FFFFFF),
        outlineVariant = Color(0x38FFFFFF),
        error = DarkError,
        onError = DarkOnError,
        errorContainer = DarkErrorContainer,
        onErrorContainer = DarkOnErrorContainer,
        scrim = Color(0xCC08040D)
    )

    private val MidnightColorScheme = darkColorScheme(
        primary = Color(0xFF8B7CF6),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF2A245E),
        onPrimaryContainer = Color(0xFFE9E5FF),
        secondary = Color(0xFFB3A8FA),
        onSecondary = Color(0xFF0D0B1A),
        secondaryContainer = Color(0xFF252052),
        onSecondaryContainer = Color(0xFFF0EDFF),
        tertiary = Color(0xFF60A5FA),
        onTertiary = Color(0xFF0D0B1A),
        tertiaryContainer = Color(0xFF15294A),
        onTertiaryContainer = Color(0xFFDBEAFE),
        background = Color(0xFF0D0B1A),
        onBackground = DarkTextPrimary,
        surface = Color(0xFF171430),
        onSurface = DarkTextPrimary,
        surfaceVariant = Color(0xFF262154),
        onSurfaceVariant = DarkTextSecondary,
        surfaceDim = Color(0xFF090712),
        surfaceBright = Color(0xFF2F2966),
        surfaceContainerLowest = Color(0xFF0D0B1A),
        surfaceContainerLow = Color(0xFF171430),
        surfaceContainer = Color(0xFF1E1A3D),
        surfaceContainerHigh = Color(0xFF262154),
        surfaceContainerHighest = Color(0xFF2F2966),
        inverseSurface = DarkTextPrimary,
        inverseOnSurface = Color(0xFF0D0B1A),
        inversePrimary = Color(0xFF6D28D9),
        outline = Color(0x24FFFFFF),
        outlineVariant = Color(0x38FFFFFF),
        error = DarkError,
        onError = DarkOnError,
        errorContainer = DarkErrorContainer,
        onErrorContainer = DarkOnErrorContainer,
        scrim = Color(0xCC090712)
    )

    private val SunsetColorScheme = darkColorScheme(
        primary = Color(0xFFFF5C8A),
        onPrimary = Color.White,
        primaryContainer = Color(0xFF4A182B),
        onPrimaryContainer = Color(0xFFFFD9E3),
        secondary = Color(0xFFFFA5B8),
        onSecondary = Color(0xFF18101A),
        secondaryContainer = Color(0xFF3E1828),
        onSecondaryContainer = Color(0xFFFFE4EA),
        tertiary = Color(0xFFFF8F50),
        onTertiary = Color(0xFF18101A),
        tertiaryContainer = Color(0xFF47211A),
        onTertiaryContainer = Color(0xFFFFDFD1),
        background = Color(0xFF18101A),
        onBackground = DarkTextPrimary,
        surface = Color(0xFF2A1620),
        onSurface = DarkTextPrimary,
        surfaceVariant = Color(0xFF3D2230),
        onSurfaceVariant = DarkTextSecondary,
        surfaceDim = Color(0xFF110B12),
        surfaceBright = Color(0xFF472839),
        surfaceContainerLowest = Color(0xFF18101A),
        surfaceContainerLow = Color(0xFF2A1620),
        surfaceContainer = Color(0xFF331B27),
        surfaceContainerHigh = Color(0xFF3D2230),
        surfaceContainerHighest = Color(0xFF472839),
        inverseSurface = DarkTextPrimary,
        inverseOnSurface = Color(0xFF18101A),
        inversePrimary = Color(0xFFE11D48),
        outline = Color(0x22FFFFFF),
        outlineVariant = Color(0x36FFFFFF),
        error = DarkError,
        onError = DarkOnError,
        errorContainer = DarkErrorContainer,
        onErrorContainer = DarkOnErrorContainer,
        scrim = Color(0xCC110B12)
    )

    private val ForestColorScheme = darkColorScheme(
        primary = Color(0xFF4ADE80),
        onPrimary = Color(0xFF0B120D),
        primaryContainer = Color(0xFF173D24),
        onPrimaryContainer = Color(0xFFBBF7D0),
        secondary = Color(0xFF86EFAC),
        onSecondary = Color(0xFF0B120D),
        secondaryContainer = Color(0xFF163521),
        onSecondaryContainer = Color(0xFFDCFCE7),
        tertiary = Color(0xFFFBBF24),
        onTertiary = Color(0xFF0B120D),
        tertiaryContainer = Color(0xFF382C16),
        onTertiaryContainer = Color(0xFFFEF3C7),
        background = Color(0xFF0B120D),
        onBackground = DarkTextPrimary,
        surface = Color(0xFF132318),
        onSurface = DarkTextPrimary,
        surfaceVariant = Color(0xFF1E3826),
        onSurfaceVariant = DarkTextSecondary,
        surfaceDim = Color(0xFF070C08),
        surfaceBright = Color(0xFF25442E),
        surfaceContainerLowest = Color(0xFF0B120D),
        surfaceContainerLow = Color(0xFF132318),
        surfaceContainer = Color(0xFF182E1F),
        surfaceContainerHigh = Color(0xFF1E3826),
        surfaceContainerHighest = Color(0xFF25442E),
        inverseSurface = DarkTextPrimary,
        inverseOnSurface = Color(0xFF0B120D),
        inversePrimary = Color(0xFF15803D),
        outline = Color(0x22FFFFFF),
        outlineVariant = Color(0x36FFFFFF),
        error = DarkError,
        onError = DarkOnError,
        errorContainer = DarkErrorContainer,
        onErrorContainer = DarkOnErrorContainer,
        scrim = Color(0xCC070C08)
    )

    private val DynamicFallbackColorScheme = darkColorScheme(
        primary = Color(0xFFA3E635),
        onPrimary = Color(0xFF070A10),
        primaryContainer = Color(0xFF293811),
        onPrimaryContainer = Color(0xFFECFCCB),
        secondary = Color(0xFFBEF264),
        onSecondary = Color(0xFF070A10),
        secondaryContainer = Color(0xFF23300E),
        onSecondaryContainer = Color(0xFFF7FEE7),
        tertiary = Color(0xFF38BDF8),
        onTertiary = Color(0xFF070A10),
        tertiaryContainer = Color(0xFF0E2A3F),
        onTertiaryContainer = Color(0xFFBAE6FD),
        background = Color(0xFF070A10),
        onBackground = DarkTextPrimary,
        surface = Color(0xFF0E1420),
        onSurface = DarkTextPrimary,
        surfaceVariant = Color(0xFF1B263B),
        onSurfaceVariant = DarkTextSecondary,
        surfaceDim = Color(0xFF05070B),
        surfaceBright = Color(0xFF23314B),
        surfaceContainerLowest = Color(0xFF070A10),
        surfaceContainerLow = Color(0xFF0E1420),
        surfaceContainer = Color(0xFF141D2E),
        surfaceContainerHigh = Color(0xFF1B263B),
        surfaceContainerHighest = Color(0xFF23314B),
        inverseSurface = DarkTextPrimary,
        inverseOnSurface = Color(0xFF070A10),
        inversePrimary = Color(0xFF4D7C0F),
        outline = Color(0x1FFFFFFF),
        outlineVariant = Color(0x33FFFFFF),
        error = DarkError,
        onError = DarkOnError,
        errorContainer = DarkErrorContainer,
        onErrorContainer = DarkOnErrorContainer,
        scrim = Color(0xCC05070B)
    )

    /**
     * Resolves the normalized theme identifier (falling back to [SettingsStore.THEME_DEFAULT]).
     */
    @JvmStatic
    fun normalizeThemeId(themeId: String?): String = when (themeId) {
        SettingsStore.THEME_LIGHT,
        SettingsStore.THEME_AMOLED,
        SettingsStore.THEME_OCEAN,
        SettingsStore.THEME_CYBERPUNK,
        SettingsStore.THEME_MIDNIGHT,
        SettingsStore.THEME_SUNSET,
        SettingsStore.THEME_FOREST,
        SettingsStore.THEME_DYNAMIC,
        SettingsStore.THEME_DEFAULT -> themeId
        else -> SettingsStore.THEME_DEFAULT
    }

    /**
     * Resolves the 3-color preview palette for [themeId], preserving dark previews for all 8 dark themes.
     */
    @JvmStatic
    @JvmOverloads
    fun paletteFor(themeId: String?, context: Context? = null): MyPlyrThemePalette {
        val scheme = colorSchemeFor(themeId, context)
        return when (normalizeThemeId(themeId)) {
            SettingsStore.THEME_LIGHT -> MyPlyrThemePalette(
                background = scheme.background,
                surface = scheme.surfaceContainerHigh,
                accent = scheme.primary
            )
            else -> MyPlyrThemePalette(
                background = scheme.background,
                surface = scheme.surfaceContainer,
                accent = scheme.primary
            )
        }
    }

    /**
     * Resolves the Material 3 [ColorScheme] for [themeId].
     * Uses Android 12+ [dynamicDarkColorScheme] for [SettingsStore.THEME_DYNAMIC] when available.
     */
    @JvmStatic
    @JvmOverloads
    fun colorSchemeFor(themeId: String?, context: Context? = null): ColorScheme {
        return when (normalizeThemeId(themeId)) {
            SettingsStore.THEME_LIGHT -> LightColorScheme
            SettingsStore.THEME_AMOLED -> AmoledColorScheme
            SettingsStore.THEME_OCEAN -> OceanColorScheme
            SettingsStore.THEME_CYBERPUNK -> CyberpunkColorScheme
            SettingsStore.THEME_MIDNIGHT -> MidnightColorScheme
            SettingsStore.THEME_SUNSET -> SunsetColorScheme
            SettingsStore.THEME_FOREST -> ForestColorScheme
            SettingsStore.THEME_DYNAMIC -> resolveDynamicDarkScheme(context)
            else -> DefaultColorScheme
        }
    }

    /**
     * Resolves a complete [MyPlyrThemeSpec] including [isLight], preview palette, and Material 3 [ColorScheme].
     */
    @JvmStatic
    @JvmOverloads
    fun specFor(themeId: String?, context: Context? = null): MyPlyrThemeSpec {
        val normalized = normalizeThemeId(themeId)
        val scheme = colorSchemeFor(normalized, context)
        return MyPlyrThemeSpec(
            id = normalized,
            isLight = SettingsStore.isLightTheme(normalized),
            palette = paletteFor(normalized, context),
            colorScheme = scheme
        )
    }

    /**
     * Maps a theme ID to its description string resource in `strings.xml`.
     */
    @JvmStatic
    @StringRes
    fun themeDescriptionRes(themeId: String?): Int = when (normalizeThemeId(themeId)) {
        SettingsStore.THEME_LIGHT -> R.string.theme_desc_light
        SettingsStore.THEME_AMOLED -> R.string.theme_desc_amoled
        SettingsStore.THEME_OCEAN -> R.string.theme_desc_ocean
        SettingsStore.THEME_CYBERPUNK -> R.string.theme_desc_cyberpunk
        SettingsStore.THEME_MIDNIGHT -> R.string.theme_desc_midnight
        SettingsStore.THEME_SUNSET -> R.string.theme_desc_sunset
        SettingsStore.THEME_FOREST -> R.string.theme_desc_forest
        SettingsStore.THEME_DYNAMIC -> R.string.theme_desc_dynamic
        else -> R.string.theme_desc_default
    }

    private fun resolveDynamicDarkScheme(context: Context?): ColorScheme {
        if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                return dynamicDarkColorScheme(context)
            } catch (_: Throwable) {
                // Fall back safely on unsupported/mock contexts
            }
        }
        return DynamicFallbackColorScheme
    }
}

/**
 * Extended cinema-design tokens layered alongside Material 3 [ColorScheme].
 */
@Immutable
data class MyPlyrExtendedColors(
    val isLight: Boolean,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val gold: Color,
    val glassSurface: Color,
    val glassStroke: Color,
    val arabicBadgeBg: Color,
    val arabicBadgeText: Color,
    val scrimDark: Color,
    val scrimMid: Color,
    val info: Color = if (isLight) Color(0xFF0284C7) else Color(0xFF38BDF8),
    val infoContainer: Color = if (isLight) Color(0xFFE0F2FE) else Color(0xFF102A40),
    val glassHighlight: Color = if (isLight) Color(0x99FFFFFF) else Color(0x26FFFFFF),
    val glassElevated: Color = if (isLight) Color(0xFAFFFFFF) else Color(0xF51B263B),
    val textTertiary: Color = if (isLight) Color(0xFF64748B) else Color(0xFF7D8A9E),
    val accentGradientStart: Color = Color(0xFFFF6D2E),
    val accentGradientEnd: Color = Color(0xFFFF8F50),
    val focusRing: Color = Color(0xFFFF6D2E),
    val focusGlow: Color = Color(0x4DFF6D2E),
    val shimmerBase: Color = if (isLight) Color(0xFFE2E8F2) else Color(0xFF1B263B),
    val shimmerHighlight: Color = if (isLight) Color(0xFFF8FAFC) else Color(0xFF283754),
    val scrimLight: Color = if (isLight) Color(0x2405070B) else Color(0x3805070B),
    val onScrimText: Color = Color(0xFFF8FAFC),
    val onScrimSecondary: Color = Color(0xFFCBD5E1),
    val liveBadgeBg: Color = if (isLight) Color(0xFFFEE2E2) else Color(0xFF3E161B),
    val liveBadgeText: Color = if (isLight) Color(0xFFB91C1C) else Color(0xFFFCA5A5),
    val seriesAccent: Color = if (isLight) Color(0xFFA21CAF) else Color(0xFFD946EF),
    val movieAccent: Color = if (isLight) Color(0xFFEA580C) else Color(0xFFFF6D2E),
    val episodeAccent: Color = if (isLight) Color(0xFF0284C7) else Color(0xFF38BDF8)
)

private val DarkExtendedColors = MyPlyrExtendedColors(
    isLight = false,
    success = Color(0xFF3FB950),
    successContainer = Color(0xFF163322),
    warning = Color(0xFFE3B341),
    warningContainer = Color(0xFF382C16),
    danger = Color(0xFFF85149),
    dangerContainer = Color(0xFF3B1B20),
    gold = Color(0xFFFFD54F),
    glassSurface = Color(0xF0121A2A),
    glassStroke = Color(0x2EFFFFFF),
    arabicBadgeBg = Color(0xFF113527),
    arabicBadgeText = Color(0xFF6EE7B7),
    scrimDark = Color(0xF005070B),
    scrimMid = Color(0x8F05070B),
    info = Color(0xFF38BDF8),
    infoContainer = Color(0xFF102A40),
    glassHighlight = Color(0x24FFFFFF),
    glassElevated = Color(0xF51B263B),
    textTertiary = Color(0xFF7D8A9E),
    accentGradientStart = Color(0xFFFF6D2E),
    accentGradientEnd = Color(0xFFFF8F50),
    focusRing = Color(0xFFFF6D2E),
    focusGlow = Color(0x4DFF6D2E),
    shimmerBase = Color(0xFF1B263B),
    shimmerHighlight = Color(0xFF283754),
    scrimLight = Color(0x3805070B),
    onScrimText = Color(0xFFF8FAFC),
    onScrimSecondary = Color(0xFFCBD5E1),
    liveBadgeBg = Color(0xFF3E161B),
    liveBadgeText = Color(0xFFFCA5A5),
    seriesAccent = Color(0xFFD946EF),
    movieAccent = Color(0xFFFF6D2E),
    episodeAccent = Color(0xFF38BDF8)
)

private val LightExtendedColors = MyPlyrExtendedColors(
    isLight = true,
    success = Color(0xFF15803D),
    successContainer = Color(0xFFDCFCE7),
    warning = Color(0xFFB45309),
    warningContainer = Color(0xFFFEF3C7),
    danger = Color(0xFFDC2626),
    dangerContainer = Color(0xFFFEE2E2),
    gold = Color(0xFFD97706),
    glassSurface = Color(0xF5FFFFFF),
    glassStroke = Color(0x260F172A),
    arabicBadgeBg = Color(0xFFDCFCE7),
    arabicBadgeText = Color(0xFF166534),
    scrimDark = Color(0xF005070B),
    scrimMid = Color(0x8805070B),
    info = Color(0xFF0284C7),
    infoContainer = Color(0xFFE0F2FE),
    glassHighlight = Color(0xB3FFFFFF),
    glassElevated = Color(0xFAFFFFFF),
    textTertiary = Color(0xFF64748B),
    accentGradientStart = Color(0xFFEA580C),
    accentGradientEnd = Color(0xFFF97316),
    focusRing = Color(0xFFEA580C),
    focusGlow = Color(0x3DEA580C),
    shimmerBase = Color(0xFFE2E8F2),
    shimmerHighlight = Color(0xFFF8FAFC),
    scrimLight = Color(0x2805070B),
    onScrimText = Color(0xFFF8FAFC),
    onScrimSecondary = Color(0xFFCBD5E1),
    liveBadgeBg = Color(0xFFFEE2E2),
    liveBadgeText = Color(0xFFB91C1C),
    seriesAccent = Color(0xFFA21CAF),
    movieAccent = Color(0xFFEA580C),
    episodeAccent = Color(0xFF0284C7)
)

val LocalMyPlyrExtendedColors = staticCompositionLocalOf { DarkExtendedColors }

object MyPlyrThemeExtras {
    val colors: MyPlyrExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalMyPlyrExtendedColors.current
}

/**
 * Standardized Material 3 shape hierarchy aligned with `res/values/dimens.xml`.
 */
val MyPlyrShapes: Shapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

/**
 * Shared layout spacing & clearance tokens across screens and components.
 */
object MyPlyrSpacing {
    val xs: Dp = 6.dp
    val sm: Dp = 8.dp
    val card: Dp = 12.dp
    val md: Dp = 16.dp
    val lg: Dp = 24.dp
    val xl: Dp = 32.dp
    val bottomDockClearance: Dp = 104.dp
    val touchMin: Dp = 48.dp
    val touchCompact: Dp = 40.dp
}

/**
 * Arabic-safe Material 3 typography scale: zero letter-spacing everywhere so connected Arabic glyphs stay crisp.
 */
val MyPlyrTypography: Typography = Typography(
    displayLarge = TextStyle(fontSize = 57.sp, lineHeight = 64.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    displayMedium = TextStyle(fontSize = 45.sp, lineHeight = 52.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    displaySmall = TextStyle(fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    headlineLarge = TextStyle(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    headlineMedium = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    headlineSmall = TextStyle(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    bodyLarge = TextStyle(fontSize = 15.5.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
)

/**
 * Configures transparent edge-to-edge system bars with high-contrast status/navigation icons for [themeId].
 */
fun configureComposeEdgeToEdge(activity: Activity, themeId: String) {
    val window = activity.window ?: return
    val isLight = SettingsStore.isLightTheme(MyPlyrComposeThemeDefaults.normalizeThemeId(themeId))
    try {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = AndroidColor.TRANSPARENT
            window.navigationBarColor = AndroidColor.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = isLight
        controller.isAppearanceLightNavigationBars = isLight
    } catch (_: Throwable) {
    }
}

/**
 * Hosts a reactive Compose UI inside an [AppCompatActivity] with proper lifecycle strategy and edge-to-edge bars.
 */
fun attachComposeContent(
    activity: AppCompatActivity,
    content: @Composable () -> Unit
): ComposeView {
    val composeView = ComposeView(activity).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent(content)
    }
    activity.setContentView(composeView)
    return composeView
}

/**
 * Material 3 Compose theme wrapper matching MyPlyr's 9 theme variants and system layout direction.
 */
@Composable
fun MyPlyrComposeTheme(
    themeId: String = SettingsStore.THEME_DEFAULT,
    layoutDirection: LayoutDirection = LocalLayoutDirection.current,
    typography: Typography = MyPlyrTypography,
    shapes: Shapes = MyPlyrShapes,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val isInspection = LocalInspectionMode.current
    val normalized = MyPlyrComposeThemeDefaults.normalizeThemeId(themeId)
    val hostActivity = remember(context) { context.findHostActivity() }
    if (!isInspection && hostActivity != null && view.rootView === hostActivity.window?.decorView) {
        LaunchedEffect(hostActivity, normalized) {
            configureComposeEdgeToEdge(hostActivity, normalized)
        }
    }
    val colorScheme = MyPlyrComposeThemeDefaults.colorSchemeFor(normalized, context)
    val isLight = SettingsStore.isLightTheme(normalized)
    val extendedColors = if (isLight) {
        LightExtendedColors.copy(
            accentGradientStart = colorScheme.primary,
            accentGradientEnd = colorScheme.secondary,
            focusRing = colorScheme.primary,
            focusGlow = colorScheme.primary.copy(alpha = 0.24f),
            movieAccent = colorScheme.primary
        )
    } else {
        val frostedBase = blendColorRatio(colorScheme.surfaceContainerLow, colorScheme.surfaceContainerHigh, 0.55f)
        val elevatedBase = blendColorRatio(colorScheme.surfaceContainer, colorScheme.surfaceContainerHigh, 0.65f)
        val shimmerPeak = blendColorRatio(colorScheme.surfaceContainerHighest, colorScheme.onSurface, 0.08f)
        DarkExtendedColors.copy(
            glassSurface = frostedBase.copy(alpha = 0.94f),
            glassElevated = elevatedBase.copy(alpha = 0.96f),
            glassStroke = colorScheme.outlineVariant,
            accentGradientStart = colorScheme.primary,
            accentGradientEnd = colorScheme.secondary,
            focusRing = colorScheme.primary,
            focusGlow = colorScheme.primary.copy(alpha = 0.30f),
            shimmerBase = colorScheme.surfaceContainerHigh,
            shimmerHighlight = shimmerPeak,
            movieAccent = colorScheme.primary
        )
    }
    CompositionLocalProvider(
        LocalLayoutDirection provides layoutDirection,
        LocalMyPlyrExtendedColors provides extendedColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = shapes,
            content = content
        )
    }
}

private fun blendColorRatio(base: Color, overlay: Color, ratio: Float): Color {
    val clamped = ratio.coerceIn(0f, 1f)
    val inv = 1f - clamped
    return Color(
        red = base.red * inv + overlay.red * clamped,
        green = base.green * inv + overlay.green * clamped,
        blue = base.blue * inv + overlay.blue * clamped,
        alpha = 1f
    )
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.findHostActivity()
    else -> null
}
