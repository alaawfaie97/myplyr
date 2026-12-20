package com.myplyr.mobile

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.myplyr.mobile.compose.MyPlyrComposeThemeDefaults
import com.myplyr.mobile.compose.MyPlyrShapes
import com.myplyr.mobile.compose.MyPlyrSpacing
import com.myplyr.mobile.compose.MyPlyrThemePalette
import com.myplyr.mobile.compose.MyPlyrTypography
import com.myplyr.mobile.compose.bidiLtr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-JVM unit tests verifying Material 3 Compose color schemes, 3-color preview palettes,
 * light/dark classification, and WCAG contrast across all 9 themes in [SettingsStore.ALL_THEMES].
 */
class MyPlyrComposeThemeTest {

    @Test
    fun allNineThemesProduceValidDistinctPalettesAndSchemes() {
        val themes = SettingsStore.ALL_THEMES
        assertEquals(9, themes.size)

        val seenPalettes = mutableSetOf<MyPlyrThemePalette>()
        val seenSchemes = mutableSetOf<androidx.compose.material3.ColorScheme>()

        for (themeId in themes) {
            val spec = MyPlyrComposeThemeDefaults.specFor(themeId)
            assertEquals(themeId, spec.id)

            assertNotEquals(Color.Unspecified, spec.palette.background)
            assertNotEquals(Color.Unspecified, spec.palette.surface)
            assertNotEquals(Color.Unspecified, spec.palette.accent)
            assertTrue("Duplicate palette for $themeId", seenPalettes.add(spec.palette))
            assertTrue("Duplicate colorScheme for $themeId", seenSchemes.add(spec.colorScheme))

            assertTrue(
                "Missing name string res for $themeId",
                SettingsStore.themeNameRes(themeId) != 0
            )
            assertTrue(
                "Missing description string res for $themeId",
                MyPlyrComposeThemeDefaults.themeDescriptionRes(themeId) != 0
            )
        }
    }

    @Test
    fun lightThemeIsLightAndAllEightDarkThemesStayDark() {
        val lightSpec = MyPlyrComposeThemeDefaults.specFor(SettingsStore.THEME_LIGHT)
        assertTrue(lightSpec.isLight)
        assertTrue(
            "Light theme background must have high luminance",
            lightSpec.colorScheme.background.luminance() > 0.7f
        )
        assertTrue(
            "Light theme onSurface must stay dark for contrast",
            lightSpec.colorScheme.onSurface.luminance() < 0.1f
        )

        val darkThemes = SettingsStore.ALL_THEMES.filter { it != SettingsStore.THEME_LIGHT }
        assertEquals(8, darkThemes.size)

        for (themeId in darkThemes) {
            val spec = MyPlyrComposeThemeDefaults.specFor(themeId)
            assertFalse("$themeId must stay dark", spec.isLight)
            assertTrue(
                "$themeId background must remain dark",
                spec.colorScheme.background.luminance() < 0.08f
            )
            assertTrue(
                "$themeId surface preview must remain dark even when Light Theme is active",
                spec.palette.surface.luminance() < 0.12f
            )
            assertTrue(
                "$themeId onSurface must remain light for legibility",
                spec.colorScheme.onSurface.luminance() > 0.7f
            )
        }
    }

    @Test
    fun amoledIsPureBlackAndSurfacesHaveHighTextContrast() {
        val amoled = MyPlyrComposeThemeDefaults.specFor(SettingsStore.THEME_AMOLED)
        assertEquals(Color.Black, amoled.colorScheme.background)
        assertEquals(Color.Black, amoled.palette.background)

        for (themeId in SettingsStore.ALL_THEMES) {
            val scheme = MyPlyrComposeThemeDefaults.colorSchemeFor(themeId)
            val surfaceContrast = contrastRatio(scheme.onSurface, scheme.surface)
            val bgContrast = contrastRatio(scheme.onBackground, scheme.background)
            assertTrue(
                "$themeId onSurface/surface contrast too low: $surfaceContrast",
                surfaceContrast >= 7.0f
            )
            assertTrue(
                "$themeId onBackground/background contrast too low: $bgContrast",
                bgContrast >= 7.0f
            )
        }
    }

    @Test
    fun unknownAndNullThemesFallbackToDefault() {
        val defaultSpec = MyPlyrComposeThemeDefaults.specFor(SettingsStore.THEME_DEFAULT)
        assertEquals(defaultSpec, MyPlyrComposeThemeDefaults.specFor(null))
        assertEquals(defaultSpec, MyPlyrComposeThemeDefaults.specFor(""))
        assertEquals(defaultSpec, MyPlyrComposeThemeDefaults.specFor("non_existent_theme"))
    }

    @Test
    fun amoledOutlineIsDistinctSunsetIsRoseAndTokensRespectContracts() {
        val amoled = MyPlyrComposeThemeDefaults.colorSchemeFor(SettingsStore.THEME_AMOLED)
        assertNotEquals(
            "AMOLED outlineVariant must remain visible against surfaceContainerHigh",
            amoled.surfaceContainerHigh,
            amoled.outlineVariant
        )
        assertNotEquals(amoled.surfaceContainer, amoled.outline)

        val defaultScheme = MyPlyrComposeThemeDefaults.colorSchemeFor(SettingsStore.THEME_DEFAULT)
        val sunsetScheme = MyPlyrComposeThemeDefaults.colorSchemeFor(SettingsStore.THEME_SUNSET)
        assertNotEquals(
            "Sunset primary must stay distinct from Default orange",
            defaultScheme.primary,
            sunsetScheme.primary
        )

        assertTrue(MyPlyrTypography.displaySmall.fontSize > MyPlyrTypography.headlineLarge.fontSize)
        assertEquals(0, MyPlyrTypography.bodyMedium.letterSpacing.value.toInt())
        assertEquals("", bidiLtr(""))
        assertEquals("\u20661080p\u2069", bidiLtr("1080p"))
        assertTrue(MyPlyrSpacing.bottomDockClearance.value >= 96f)
        assertNotEquals(MyPlyrShapes.small, MyPlyrShapes.large)
    }

    private fun contrastRatio(fg: Color, bg: Color): Float {
        val l1 = fg.luminance()
        val l2 = bg.luminance()
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05f) / (darker + 0.05f)
    }
}
