package com.myplyr.mobile

import com.myplyr.mobile.compose.EdgeToEdgeHelper
import com.myplyr.mobile.compose.EdgeToEdgeHelper.InsetBox
import com.myplyr.mobile.compose.EdgeToEdgeHelper.PaddingBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [EdgeToEdgeHelper] activity routing and root inset math.
 */
class EdgeToEdgeHelperTest {

    @Test
    fun excludedActivitiesAreSkippedWhileSecondaryActivitiesAreHandled() {
        val excluded = listOf(
            "com.myplyr.mobile.MainActivity",
            "com.myplyr.mobile.PlayerActivity",
            "com.myplyr.mobile.MultiViewActivity",
            "com.myplyr.mobile.DownloadsActivity",
            "com.myplyr.mobile.SettingsActivity",
            "com.myplyr.mobile.StremioDetailsActivity",
            "MainActivity",
            null,
            "",
            "   "
        )
        for (name in excluded) {
            assertFalse("Expected excluded: $name", EdgeToEdgeHelper.shouldApplyEdgeToEdge(name))
        }

        val secondary = listOf(
            "com.myplyr.mobile.IptvActivity",
            "com.myplyr.mobile.IptvFavoritesActivity",
            "com.myplyr.mobile.IptvBrowseActivity",
            "com.myplyr.mobile.IptvSeriesActivity",
            "com.myplyr.mobile.StremioActivity",
            "com.myplyr.mobile.MySeriesActivity",
            "com.myplyr.mobile.HistoryActivity",
            "com.myplyr.mobile.DiagnosticsActivity",
            "com.myplyr.mobile.EpgActivity",
            "com.myplyr.mobile.LocalMediaActivity",
            "com.myplyr.mobile.WebDavActivity",
            "com.myplyr.mobile.SocialDownloadActivity"
        )
        for (name in secondary) {
            assertTrue("Expected handled: $name", EdgeToEdgeHelper.shouldApplyEdgeToEdge(name))
        }
    }

    @Test
    fun computeRootInsetsUsesMaxOfSysBarAndImeBottomAndPreservesBasePadding() {
        val base = PaddingBox(left = 8, top = 4, right = 12, bottom = 16)
        val sysBars = InsetBox(left = 48, top = 96, right = 0, bottom = 64)
        val imeClosed = InsetBox(left = 0, top = 0, right = 0, bottom = 0)

        assertEquals(
            PaddingBox(left = 56, top = 100, right = 12, bottom = 80),
            EdgeToEdgeHelper.computeRootInsets(base, sysBars, imeClosed)
        )

        val imeOpen = InsetBox(left = 0, top = 0, right = 0, bottom = 720)
        assertEquals(
            PaddingBox(left = 56, top = 100, right = 12, bottom = 736),
            EdgeToEdgeHelper.computeRootInsets(base, sysBars, imeOpen)
        )

        // Negative values must never reduce initial base padding
        val negative = InsetBox(left = -10, top = -5, right = -1, bottom = -20)
        assertEquals(base, EdgeToEdgeHelper.computeRootInsets(base, negative, negative))
    }
}
