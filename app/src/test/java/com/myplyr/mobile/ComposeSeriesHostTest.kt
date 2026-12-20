package com.myplyr.mobile

import android.content.Context
import android.content.res.Resources
import com.myplyr.mobile.compose.MySeriesComposeHost
import com.myplyr.mobile.e2e.harness.InMemorySharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito

/**
 * Unit tests for [MySeriesComposeHost.buildState] filtering, kind segmentation,
 * Arabic normalized query matching, and stats formatting.
 */
class ComposeSeriesHostTest {

    @Test
    fun buildStateFiltersByStatusKindAndArabicNormalizedSearch() {
        val ctx = mockStringContext()

        val s1 = SeriesLibrary.Series("k1", "الأبطال المغامرون").apply {
            status = SeriesLibrary.STATUS_IN_PROGRESS
            kind = "series"
            watchedCount = 3
            lastWatchedTs = 1000L
            episodes.add(SeriesLibrary.Episode("E1", "https://ex.com/1", 1, 1, 10L, 100L, 100L).apply { watched = true })
            episodes.add(SeriesLibrary.Episode("E2", "https://ex.com/2", 1, 2, 10L, 100L, 200L))
            nextEpisode = episodes[1]
        }
        val s2 = SeriesLibrary.Series("k2", "أنمي الفجر").apply {
            status = SeriesLibrary.STATUS_COMPLETED
            kind = "anime"
            watchedCount = 12
            totalUnknown = true
            seeded = true
        }
        val s3 = SeriesLibrary.Series("k3", "مسلسل جديد").apply {
            status = SeriesLibrary.STATUS_NOT_STARTED
            kind = "series"
            inWatchlist = true
        }

        val stats = SeriesLibrary.Stats().apply {
            seriesCount = 3
            watchedEpisodes = 15
            totalEpisodes = 15
            watchedMillis = 7_200_000L
        }

        val allState = MySeriesComposeHost.buildState(
            context = ctx,
            themeId = SettingsStore.THEME_FOREST,
            dataReady = true,
            allSeries = listOf(s1, s2, s3),
            stats = stats,
            filterMode = 0,
            kindMode = 0,
            sortMode = SeriesPrefs.SORT_LAST_WATCHED,
            searchQuery = "",
            waitingIptvMessage = "syncing"
        )
        assertEquals(SettingsStore.THEME_FOREST, allState.themeId)
        assertEquals(3, allState.items.size)
        assertEquals("3", allState.statSeries)
        assertEquals("15/15", allState.statEpisodes)
        assertEquals("syncing", allState.waitingIptvMessage)

        val animeOnly = MySeriesComposeHost.buildState(
            context = ctx,
            themeId = SettingsStore.THEME_DEFAULT,
            dataReady = true,
            allSeries = listOf(s1, s2, s3),
            stats = stats,
            filterMode = 2,
            kindMode = 2,
            sortMode = SeriesPrefs.SORT_LAST_WATCHED,
            searchQuery = "انمي", // without hamza, matches "أنمي"
            waitingIptvMessage = null
        )
        assertEquals(1, animeOnly.items.size)
        assertTrue(animeOnly.items[0].isAnime)
        assertEquals(-1, animeOnly.items[0].percent)

        val inProgressArabicSearch = MySeriesComposeHost.buildState(
            context = ctx,
            themeId = SettingsStore.THEME_DEFAULT,
            dataReady = true,
            allSeries = listOf(s1, s2, s3),
            stats = null,
            filterMode = 1,
            kindMode = 1,
            sortMode = SeriesPrefs.SORT_LAST_WATCHED,
            searchQuery = "الابطال",
            waitingIptvMessage = null
        )
        assertEquals(1, inProgressArabicSearch.items.size)
        assertEquals("الأبطال المغامرون", inProgressArabicSearch.items[0].title)
    }

    private fun mockStringContext(): Context {
        val ctx = Mockito.mock(Context::class.java)
        val app = Mockito.mock(Context::class.java)
        val prefs = InMemorySharedPreferences()
        val res = Mockito.mock(Resources::class.java)
        Mockito.`when`(ctx.applicationContext).thenReturn(app)
        Mockito.`when`(app.applicationContext).thenReturn(app)
        Mockito.`when`(ctx.getSharedPreferences(anyString(), anyInt())).thenReturn(prefs)
        Mockito.`when`(app.getSharedPreferences(anyString(), anyInt())).thenReturn(prefs)
        Mockito.`when`(ctx.resources).thenReturn(res)
        Mockito.`when`(app.resources).thenReturn(res)
        Mockito.`when`(ctx.getString(anyInt())).thenAnswer { inv -> "s_${inv.arguments[0]}" }
        Mockito.`when`(ctx.getString(anyInt(), any())).thenAnswer { inv -> "sf_${inv.arguments[0]}" }
        return ctx
    }
}
