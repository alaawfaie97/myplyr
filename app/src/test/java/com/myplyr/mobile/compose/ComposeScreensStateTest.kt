package com.myplyr.mobile.compose

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Resources
import androidx.compose.ui.unit.sp
import com.myplyr.mobile.ArabicContent
import com.myplyr.mobile.DownloadStore
import com.myplyr.mobile.HealthCheck
import com.myplyr.mobile.HistoryStore
import com.myplyr.mobile.IptvModels
import com.myplyr.mobile.IptvStore
import com.myplyr.mobile.IptvTitleFormatter
import com.myplyr.mobile.LinkStore
import com.myplyr.mobile.LocalMediaActivity
import com.myplyr.mobile.LocalMediaItem
import com.myplyr.mobile.MainActivity
import com.myplyr.mobile.SettingsStore
import com.myplyr.mobile.StremioModels
import com.myplyr.mobile.SyncManager
import com.myplyr.mobile.WebDavClient
import com.myplyr.mobile.e2e.harness.InMemorySharedPreferences
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap

/**
 * Unit tests for Compose screen state builders, Arabic normalization helpers,
 * typography letter-spacing invariants, and null-safe Java interop bridges.
 */
class ComposeScreensStateTest {

    private lateinit var tempDir: File
    private lateinit var prefsMap: ConcurrentHashMap<String, SharedPreferences>
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("myplyr_compose_test").toFile()
        prefsMap = ConcurrentHashMap()
        ctx = createIsolatedMockContext(tempDir, prefsMap)
        HistoryStore.getInstance(ctx).clearAll()
    }

    @After
    fun tearDown() {
        try {
            HistoryStore.getInstance(ctx).clearAll()
        } catch (_: Throwable) {
        }
        tempDir.deleteRecursively()
    }

    @Test
    fun typographyUsesZeroLetterSpacingForArabicScriptLegibility() {
        val styles = listOf(
            MyPlyrTypography.displayLarge,
            MyPlyrTypography.displayMedium,
            MyPlyrTypography.displaySmall,
            MyPlyrTypography.headlineLarge,
            MyPlyrTypography.headlineMedium,
            MyPlyrTypography.headlineSmall,
            MyPlyrTypography.titleLarge,
            MyPlyrTypography.titleMedium,
            MyPlyrTypography.titleSmall,
            MyPlyrTypography.bodyLarge,
            MyPlyrTypography.bodyMedium,
            MyPlyrTypography.bodySmall,
            MyPlyrTypography.labelLarge,
            MyPlyrTypography.labelMedium,
            MyPlyrTypography.labelSmall
        )
        for ((index, style) in styles.withIndex()) {
            assertEquals(
                "Typography style index $index must keep 0.sp letterSpacing for connected Arabic glyphs",
                0.sp,
                style.letterSpacing
            )
        }
    }

    @Test
    fun arabicSearchNormalizationHandlesNullDiacriticsTatweelAndHamzaVariants() {
        assertEquals("", MySeriesComposeHost.normalizeArabic(null))
        assertEquals("", MySeriesComposeHost.normalizeArabic("   "))
        assertEquals("", normalizeSettingsSearch(null))
        assertEquals("", normalizeSettingsSearch("   "))

        assertEquals(
            "الحلقه الاولي",
            MySeriesComposeHost.normalizeArabic("  الْحَلْقَةُ   الأُولَىٰ  ")
        )
        assertEquals(
            "مسلسل ابطال اوف",
            MySeriesComposeHost.normalizeArabic("مـسـلسـل أبطال إوف آٱ ئ ؤ".replace(" ", " "))
                .let { MySeriesComposeHost.normalizeArabic("مُـسَـلْـسَـل أَبْـطَال أُوف") }
        )
        assertEquals(
            "ا ا ا ا ي ي و ه",
            MySeriesComposeHost.normalizeArabic("أ إ آ ٱ ى ئ ؤ ة")
        )

        assertEquals(
            "اعدادات الشبكه والترجمه opensubtitles",
            normalizeSettingsSearch("إِعْـدَادَاتُ الشَّبَكَةِ وَالتَّرْجَمَةِ OpenSubtitles")
        )
    }

    @Test
    fun diagnosticsBuildStateAggregatesCountsAndResilience() {
        val checking = DiagnosticsComposeHost.buildState(
            themeId = "unknown_theme",
            isChecking = true,
            progressText = "فحص الشبكة...",
            rows = null,
            lastCheckAt = 0L
        )
        assertEquals(SettingsStore.THEME_DEFAULT, checking.themeId)
        assertTrue(checking.isChecking)
        assertEquals("جارٍ الفحص…", checking.summaryHeadline)
        assertEquals("", checking.summaryStatsLine)
        assertTrue(checking.rows.isEmpty())

        val okOnly = DiagnosticsComposeHost.buildState(
            themeId = SettingsStore.THEME_LIGHT,
            isChecking = false,
            progressText = null,
            rows = listOf(HealthCheck.Row("الشبكة", "متصل", HealthCheck.LEVEL_OK, "  ")),
            lastCheckAt = 1_700_000_000_000L
        )
        assertEquals(SettingsStore.THEME_LIGHT, okOnly.themeId)
        assertEquals("كل الفحوص سليمة", okOnly.summaryHeadline)
        assertTrue(okOnly.summaryStatsLine.startsWith("سليم: 1  •  تحذير: 0  •  خطأ: 0\nآخر فحص: "))
        assertEquals("", okOnly.rows[0].hint)

        val warnAndError = DiagnosticsComposeHost.buildState(
            themeId = SettingsStore.THEME_AMOLED,
            isChecking = false,
            progressText = null,
            rows = listOf(
                null, // simulates defensive Java null element
                HealthCheck.Row("التخزين", "مساحة محدودة", HealthCheck.LEVEL_WARN, "  امسح الكاش  "),
                HealthCheck.Row("الشبكة", "منقطع", HealthCheck.LEVEL_ERROR, "تحقق من الواي فاي"),
                HealthCheck.Row("المزامنة", "متوقفة", HealthCheck.LEVEL_WARN, "")
            ),
            lastCheckAt = 1_700_000_000_000L
        )
        assertEquals("يوجد 1 بند بحاجة إصلاح", warnAndError.summaryHeadline)
        assertTrue(warnAndError.summaryStatsLine.contains("سليم: 0  •  تحذير: 2  •  خطأ: 1"))
        assertEquals(3, warnAndError.rows.size)
        assertEquals("امسح الكاش", warnAndError.rows[0].hint)

        val warnOnly = DiagnosticsComposeHost.buildState(
            themeId = SettingsStore.THEME_OCEAN,
            isChecking = false,
            progressText = null,
            rows = listOf(
                HealthCheck.Row("أ", "1", HealthCheck.LEVEL_WARN, ""),
                HealthCheck.Row("ب", "2", HealthCheck.LEVEL_WARN, "")
            ),
            lastCheckAt = 0L
        )
        assertEquals("التطبيق يعمل مع 2 تنبيه", warnOnly.summaryHeadline)
        assertEquals("", warnOnly.summaryStatsLine)
    }

    @Test
    fun downloadsBuildStateHandlesAllStatusesPausedFlagAndNullElements() {
        val completed = JSONObject().apply {
            put("downloadId", 11L)
            put("title", "فيلم مكتمل")
            put("status", DownloadStore.STATUS_SUCCESSFUL)
            put("totalBytes", 1048576L)
        }
        val failed = JSONObject().apply {
            put("id", 22L)
            put("title", "فيلم فشل")
            put("status", DownloadStore.STATUS_FAILED)
            put("error", "  انتهى وقت الاتصال  ")
        }
        val paused = JSONObject().apply {
            put("downloadId", 33L)
            put("title", "حلقة متوقفة")
            put("status", DownloadStore.STATUS_PAUSED)
            put("downloadedBytes", 500L)
            put("totalBytes", 1000L)
        }
        val compressing = JSONObject().apply {
            put("downloadId", 44L)
            put("title", "ضغط فيديو")
            put("status", DownloadStore.STATUS_RUNNING)
            put("stage", "compressing")
            put("pct", 45)
        }
        val indeterminate = JSONObject().apply {
            put("downloadId", 55L)
            put("title", "بدء التحميل")
            put("status", DownloadStore.STATUS_PENDING)
            put("downloadedBytes", 0L)
            put("totalBytes", 0L)
            put("pct", -1)
        }

        val state = DownloadsComposeHost.buildState(
            context = ctx,
            themeId = SettingsStore.THEME_CYBERPUNK,
            rawItems = listOf(completed, null, failed, paused, compressing, indeterminate)
        )

        assertEquals(SettingsStore.THEME_CYBERPUNK, state.themeId)
        assertTrue(state.hasPausedItems)
        assertEquals(5, state.items.size)

        assertEquals(DownloadTone.SUCCESS, state.items[0].tone)
        assertTrue(state.items[0].canShare)
        assertFalse(state.items[0].showProgress)

        assertEquals(DownloadTone.FAILED, state.items[1].tone)
        assertEquals(22L, state.items[1].downloadId)
        assertEquals("انتهى وقت الاتصال", state.items[1].errorText)

        assertEquals(DownloadTone.PAUSED, state.items[2].tone)
        assertTrue(state.items[2].showProgress)
        assertEquals(0.5f, state.items[2].progressFraction, 0.01f)

        assertEquals(DownloadTone.ACTIVE, state.items[3].tone)
        assertEquals(0.45f, state.items[3].progressFraction, 0.01f)
        assertFalse(state.items[3].indeterminateProgress)

        assertEquals(DownloadTone.ACTIVE, state.items[4].tone)
        assertTrue(state.items[4].indeterminateProgress)

        val emptyState = DownloadsComposeHost.buildState(ctx, "invalid", emptyList())
        assertEquals(SettingsStore.THEME_DEFAULT, emptyState.themeId)
        assertFalse(emptyState.hasPausedItems)
        assertTrue(emptyState.items.isEmpty())
    }

    @Test
    fun homeAndHistoryBuildersSelectHeroFilterCompletedAndGroupSeriesCorrectly() {
        val history = HistoryStore.getInstance(ctx)
        history.addOrUpdate(
            "مسلسل النور S01E02",
            "https://example.com/noor_e2.mp4",
            "",
            "video",
            120_000L,
            600_000L,
            "k1",
            "مسلسل النور",
            "1",
            "2"
        )
        history.addOrUpdate(
            "فيلم منتهي",
            "https://example.com/done.mp4",
            "",
            "video",
            590_000L,
            600_000L
        )
        history.addOrUpdate(
            "فيلم منتصف المشاهدة",
            "https://example.com/half.mp4",
            "",
            "video",
            250_000L,
            1_000_000L
        )

        val links = LinkStore(ctx)
        links.add("مسلسل الوادي الحلقة 1", "https://example.com/w1.mp4")
        links.add("مسلسل الوادي الحلقة 2", "https://example.com/w2.mp4")
        links.add("فيلم منفرد 1080p", "https://example.com/movie.mp4")

        val compact = buildHomeUiState(
            context = ctx,
            clipboardUrl = "https://example.com/clip.mp4",
            isCompactHeight = true
        )
        assertNull("Compact height should suppress Hero card", compact.hero)
        assertTrue("Compact height should suppress Continue Watching", compact.continueWatching.isEmpty())
        assertEquals("https://example.com/clip.mp4", compact.clipboardUrl)
        assertEquals(2, compact.libraryRows.size)
        assertTrue(compact.libraryRows.any { it is HomeLibraryRow.SeriesGroupRow && it.episodeRows.size == 2 })
        assertTrue(compact.libraryRows.any { it is HomeLibraryRow.SingleLinkRow && it.qualityBadge == "1080p" })

        val regular = buildHomeUiState(
            context = ctx,
            clipboardUrl = null,
            isCompactHeight = false
        )
        assertNotNull(regular.hero)
        val heroUrl = regular.hero!!.url
        assertTrue("Hero must pick unfinished item", heroUrl != "https://example.com/done.mp4")
        assertFalse(
            "Continue Watching must not repeat hero URL",
            regular.continueWatching.any { it.raw.optString("url") == heroUrl }
        )
        assertFalse(
            "Continue Watching must exclude >=95% completed videos",
            regular.continueWatching.any { it.raw.optString("url") == "https://example.com/done.mp4" }
        )

        val historyFlat = HistoryComposeHost.buildState(
            context = ctx,
            themeId = SettingsStore.THEME_SUNSET,
            groupedMode = false,
            searchQuery = ""
        )
        assertEquals(SettingsStore.THEME_SUNSET, historyFlat.themeId)
        assertEquals(3, historyFlat.items.size)

        val historySearch = HistoryComposeHost.buildState(
            context = ctx,
            themeId = "bogus_theme",
            groupedMode = false,
            searchQuery = "منتصف"
        )
        assertEquals(SettingsStore.THEME_DEFAULT, historySearch.themeId)
        assertEquals(1, historySearch.items.size)
    }

    @Test
    fun stremioMappersNormalizeRatingsAndFallbacks() {
        val posters = StremioComposeHost.mapPosters(
            ctx,
            listOf(
                StremioModels.MetaPreview("tt1", "Series", "Show A", "p1", "", "", "", "2022", "8.6", emptyList(), "a"),
                StremioModels.MetaPreview("tt2", "movie", "Film B", "p2", "", "", "", "2020", "0.0", emptyList(), "a"),
                StremioModels.MetaPreview("tt3", "movie", "Film C", "p3", "", "", "", "2019", "N/A", emptyList(), "a")
            )
        )
        assertEquals(3, posters.size)
        assertTrue(posters[0].isSeries)
        assertEquals("8.6", posters[0].rating)
        assertFalse(posters[1].isSeries)
        assertEquals("", posters[1].rating)
        assertEquals("", posters[2].rating)

        val cw = StremioComposeHost.mapContinueWatching(
            listOf(
                StremioModels.ContinueWatchingItem("tt99", "tt99", "series", "", "p", 2, 5, 300_000L, 600_000L, "b", "s", 1L)
            )
        )
        assertEquals(1, cw.size)
        assertEquals("tt99", cw[0].title)
        assertTrue(cw[0].isSeries)
        assertEquals(50, cw[0].progressPct)
    }

    @Test
    fun iptvComposeHostBuildsSubscriptionsCountsAndExpiryBadges() {
        val store = IptvStore(ctx)
        val expId = store.addXtream("باقة منتهية", "http://panel.example:8080", "user1", "pass1")
        store.updateSubscriptionMeta(expId, "Expired", 1_000L, 1, 2)

        val futureSec = (System.currentTimeMillis() / 1000L) + 20 * 86_400L
        val activeId = store.addXtream("باقة نشطة", "http://active.example:8080", "user2", "pass2")
        store.updateSubscriptionMeta(activeId, "Active", futureSec, 0, 3)

        store.addM3u("قائمة خارجية", "https://cdn.example.com/list.m3u")

        val state = IptvComposeHost.buildState(
            context = ctx,
            themeId = "nonexistent_theme",
            store = store,
            progressMessage = null,
            expiredCleanupCandidates = null
        )

        assertEquals(SettingsStore.THEME_DEFAULT, state.themeId)
        assertEquals(ArabicContent.enabled(), state.isArabicEdition)
        assertEquals(3, state.subscriptions.size)
        if (ArabicContent.enabled()) {
            assertTrue(state.subtitle.startsWith("s_"))
        } else {
            assertTrue(state.subtitle.startsWith("sf_"))
        }

        val expiredUi = state.subscriptions.first { it.id == expId }
        assertFalse(expiredUi.isM3u)
        assertTrue(expiredUi.isExpired)
        assertFalse(expiredUi.isExpiringSoon)
        assertEquals("1 / 2 أجهزة", expiredUi.connectionsBadge)
        assertEquals("http://panel.example:8080 (user1)", expiredUi.subtitle)

        val activeUi = state.subscriptions.first { it.id == activeId }
        assertFalse(activeUi.isExpired)
        assertTrue(activeUi.expiryBadge.isNotEmpty())

        val m3uUi = state.subscriptions.first { it.isM3u }
        assertEquals("قائمة خارجية", m3uUi.name)
        assertEquals("https://cdn.example.com/list.m3u", m3uUi.subtitle)
        assertEquals("", m3uUi.expiryBadge)
        assertEquals("", m3uUi.connectionsBadge)
    }

    @Test
    fun iptvFavoritesComposeHostHandlesNullEntriesAndSubName() {
        val liveFav = JSONObject().apply {
            put("name", "بي إن سبورت")
            put("url", "http://panel.example/live/u/p/101.ts")
            put("ckey", "live_101")
            put("ts", System.currentTimeMillis())
        }
        val vodFav = JSONObject().apply {
            put("name", "فيلم السهرة")
            put("url", "http://panel.example/movie/u/p/202.mp4")
            put("ckey", "vod_202")
            put("cover", "  https://img.example/poster.jpg  ")
            put("ts", 0L)
        }

        val state = IptvFavoritesComposeHost.buildState(
            context = ctx,
            themeId = SettingsStore.THEME_OCEAN,
            subName = " اشتراك رئيسي ",
            query = "فيلم",
            filter = 0,
            sortMode = 1,
            allFavoritesCount = 5,
            filteredFavorites = listOf(null, liveFav, vodFav),
            isResolvingUrl = true
        )

        assertEquals(SettingsStore.THEME_OCEAN, state.themeId)
        assertTrue(state.subtitle.startsWith("اشتراك رئيسي · "))
        assertTrue(state.isResolvingUrl)
        assertEquals(2, state.items.size)
        assertEquals("live", state.items[0].type)
        assertEquals("movie", state.items[1].type)
        assertEquals("https://img.example/poster.jpg", state.items[1].coverUrl)

        val noSubState = IptvFavoritesComposeHost.buildState(
            context = ctx,
            themeId = SettingsStore.THEME_DEFAULT,
            subName = "  ",
            query = "",
            filter = 0,
            sortMode = 0,
            allFavoritesCount = 0,
            filteredFavorites = emptyList(),
            isResolvingUrl = false
        )
        assertFalse(noSubState.subtitle.contains("·"))
    }

    @Test
    fun iptvSeriesComposeHostHandlesEmptyClampsSeasonAndTracksProgress() {
        val emptyState = IptvSeriesComposeHost.buildState(
            context = ctx,
            themeId = SettingsStore.THEME_LIGHT,
            seriesId = "s_1",
            seriesName = "  ",
            seriesCover = null,
            isLoading = true,
            errorText = null,
            seasons = null,
            selectedSeasonIndex = 4
        )
        assertEquals(SettingsStore.THEME_LIGHT, emptyState.themeId)
        assertTrue(emptyState.seriesName.isNotBlank())
        assertTrue(emptyState.isLoading)
        assertEquals(0, emptyState.selectedSeasonIndex)
        assertTrue(emptyState.seasons.isEmpty())

        HistoryStore.getInstance(ctx).addOrUpdate(
            "مسلسل القمة S01E01",
            "http://iptv.example/series/1/ep1.mp4",
            "",
            "video",
            500_000L,
            1_000_000L,
            "series_1",
            "مسلسل القمة",
            "1",
            "1"
        )
        SyncManager(ctx).pushWatched("مسلسل القمة", "2", "1")

        val s1 = IptvModels.Season("1", "الموسم الأول").apply {
            episodes.add(
                IptvModels.Episode(
                    "e1",
                    "1",
                    "البداية",
                    "mp4",
                    "",
                    "http://iptv.example/series/1/ep1.mp4"
                )
            )
            episodes.add(
                IptvModels.Episode(
                    "e2",
                    "2",
                    "التصعيد",
                    "mp4",
                    "",
                    "http://iptv.example/series/1/ep2.mp4"
                )
            )
        }
        val s2 = IptvModels.Season("2", "الموسم الثاني").apply {
            episodes.add(
                IptvModels.Episode(
                    "e3",
                    "1",
                    "العودة",
                    "mp4",
                    "",
                    "http://iptv.example/series/2/ep1.mp4"
                )
            )
        }

        val populated = IptvSeriesComposeHost.buildState(
            context = ctx,
            themeId = SettingsStore.THEME_FOREST,
            seriesId = "s_1",
            seriesName = "مسلسل القمة",
            seriesCover = "https://img/cover.jpg",
            isLoading = false,
            errorText = null,
            seasons = listOf(s1, s2),
            selectedSeasonIndex = 99
        )

        assertEquals(1, populated.selectedSeasonIndex)
        assertEquals(2, populated.seasons.size)

        val ep1 = populated.seasons[0].episodes[0]
        assertTrue(ep1.inProgress)
        assertFalse(ep1.watched)
        assertEquals(50, ep1.progressPct)
        assertTrue(ep1.badgeText.contains("50%"))

        val ep2 = populated.seasons[0].episodes[1]
        assertFalse(ep2.inProgress)
        assertFalse(ep2.watched)

        val s2Ep1 = populated.seasons[1].episodes[0]
        assertTrue(s2Ep1.watched)
        assertTrue(s2Ep1.badgeText.contains("مكتمل"))
    }

    @Test
    fun stremioDetailsComposeHostAndSectionIndexComputeAccurateState() {
        assertEquals(
            1,
            computeStremioStreamsSectionIndex(
                StremioDetailsUiState(isSeries = false, description = "")
            )
        )
        assertEquals(
            2,
            computeStremioStreamsSectionIndex(
                StremioDetailsUiState(isSeries = false, directorText = "مخرج: فلان")
            )
        )
        assertEquals(
            "Series with seasons but 0 loaded episodes must not overcount by 1",
            4,
            computeStremioStreamsSectionIndex(
                StremioDetailsUiState(
                    isSeries = true,
                    description = "وصف",
                    seasons = listOf(1, 2),
                    episodes = emptyList()
                )
            )
        )
        val dummyEp = StremioEpisodeUi(
            episode = StremioModels.VideoEpisode("e1", "Ep 1", 1, 1, "", "", ""),
            code = "S01E01",
            title = "Ep 1",
            date = "",
            overview = "",
            thumbnail = "",
            watched = false,
            selected = false
        )
        assertEquals(
            6,
            computeStremioStreamsSectionIndex(
                StremioDetailsUiState(
                    isSeries = true,
                    genres = listOf("Drama"),
                    seasons = listOf(1),
                    episodes = listOf(dummyEp, dummyEp)
                )
            )
        )

        val episodes = listOf(
            StremioModels.VideoEpisode("tt1:1:1", "Pilot", 1, 1, "2024-01-01T00:00:00Z", "", "First"),
            StremioModels.VideoEpisode("tt1:2:1", "Season Two", 2, 1, "2025-01-01T00:00:00Z", "", "Next")
        )
        val meta = StremioModels.MetaDetail(
            "tt1", "series", "Show Title", "https://p.jpg", "https://bg.jpg", "",
            "Plot text", "2024-2025", "8.7", "45 min",
            listOf("Drama", "Sci-Fi"), emptyList(), emptyList(), "US", episodes
        )
        val stream = StremioModels.StreamItem(
            "Torrentio", "Show.S01E01.1080p.WEB", "", "https://stream.example/1.mkv",
            "", "", "", 0, emptyList(), "Show.S01E01.1080p.WEB.mkv",
            "", 1_500_000_000L, "", false, null, emptyList(), "torrentio", "Torrentio"
        )

        val detailsState = StremioDetailsComposeHost.buildState(
            context = ctx,
            themeId = SettingsStore.THEME_MIDNIGHT,
            contentType = "series",
            contentId = "tt1",
            contentTitle = "Fallback",
            posterUrl = "",
            backdropUrl = "",
            isInLibrary = true,
            isMetaLoading = false,
            meta = meta,
            activeSeason = 99,
            activeEpisodeObj = episodes[0],
            arabicSubStatus = ArabicSubStatus.AVAILABLE,
            arabicSubs = emptyList(),
            rawStreams = listOf(stream),
            activeStreamFilter = StremioModels.StreamFilter.ALL,
            isStreamsLoading = false,
            streamsLoadingRemaining = 0,
            hasEligibleStreamAddons = true
        )

        assertEquals(SettingsStore.THEME_MIDNIGHT, detailsState.themeId)
        assertEquals("Show Title", detailsState.title)
        assertEquals("8.7", detailsState.rating)
        assertEquals("2024", detailsState.year)
        assertEquals(listOf(1, 2), detailsState.seasons)
        assertEquals(1, detailsState.selectedSeason)
        assertEquals(1, detailsState.episodes.size)
        assertEquals(1, detailsState.filteredStreams.size)
        assertTrue(detailsState.filteredStreams[0].qualityBadge.contains("1080p"))
    }

    @Test
    fun localMediaComposeHostFiltersSortsAndHandlesPermissionStates() {
        val noPerm = LocalMediaComposeHost.buildState(
            context = ctx,
            themeId = SettingsStore.THEME_DEFAULT,
            hasPermission = false,
            isLoading = false,
            tabItems = listOf(
                LocalMediaItem(1L, "A", "/a.mp4", null, 1000L, 1000L, 1L, "Movies", "", true)
            ),
            query = "",
            currentTab = "videos",
            currentSort = LocalMediaActivity.SORT_NEWEST,
            selectedFolder = null
        )
        assertFalse(noPerm.hasPermission)
        assertTrue(noPerm.items.isEmpty())

        val items = listOf(
            LocalMediaItem(1L, "فيلم أحمد الأول", "/m/1.mp4", null, 65_000L, 1_000L, 100L, "Movies", "", true),
            LocalMediaItem(2L, "أكبر ملف حجمًا", "/m/2.mp4", null, 120_000L, 50_000_000L, 50L, "Movies", "", true),
            LocalMediaItem(3L, "مقطع آخر", "/c/3.mp4", null, 30_000L, 5_000_000L, 200L, "Camera", "", true)
        )

        val sortedBySize = LocalMediaComposeHost.buildState(
            context = ctx,
            themeId = SettingsStore.THEME_LIGHT,
            hasPermission = true,
            isLoading = false,
            tabItems = items,
            query = "",
            currentTab = "videos",
            currentSort = LocalMediaActivity.SORT_SIZE_DESC,
            selectedFolder = "movies"
        )

        assertTrue(sortedBySize.hasPermission)
        assertEquals(3, sortedBySize.folderChips.size)
        assertEquals(2, sortedBySize.items.size)
        assertEquals(2L, sortedBySize.items[0].item.id)
        assertNotNull(sortedBySize.items[0].prominentSizeText)

        val arabicQuery = LocalMediaComposeHost.buildState(
            context = ctx,
            themeId = SettingsStore.THEME_DEFAULT,
            hasPermission = true,
            isLoading = false,
            tabItems = items,
            query = "احمد",
            currentTab = "videos",
            currentSort = LocalMediaActivity.SORT_NAME_ASC,
            selectedFolder = null
        )
        assertEquals(1, arabicQuery.items.size)
        assertEquals(1L, arabicQuery.items[0].item.id)
    }

    @Test
    fun iptvBrowseComposeHostMapsLiveVodSeriesBadgesFavoritesAndProgress() {
        val store = IptvStore(ctx)
        store.addFavorite(
            "AR: MBC 1 HD",
            "http://srv/live/u/p/101.ts",
            null,
            "live_101",
            "http://img/mbc.png"
        )
        store.addSeriesFavorite("Breaking Bad", "s_99", "http://srv", "u", "p", "http://img/bb.jpg")

        val history = HistoryStore.getInstance(ctx)
        history.addOrUpdate(
            "Inception",
            "http://srv/movie/u/p/202.mp4",
            "",
            "vod",
            500_000L,
            1_000_000L,
            "iptv:vod:202"
        )
        history.addOrUpdate(
            "Breaking Bad S01E01",
            "http://srv/series/u/p/9001.mp4",
            "",
            "series",
            950_000L,
            1_000_000L,
            "iptv:ep:9001",
            "Breaking Bad",
            "1",
            "1"
        )

        val categories = listOf(
            IptvModels.Category("10", "AR | NETFLIX"),
            IptvModels.Category("20", "قنوات الرياضة")
        )
        val snapshot = IptvBrowseComposeHost.loadBadgeSnapshot(ctx, categories)
        assertEquals("عربي", snapshot.categoryArabicBadges["10"])

        val live = IptvModels.Item("101", "AR: MBC 1 HD", "http://img/mbc.png", "ts", "live", "http://srv/live/u/p/101.ts", "20", 12).apply {
            epgChannelId = "mbc1.ar"
            tvArchive = 1
            tvArchiveDuration = 3
        }
        val vod = IptvModels.Item("202", "NF - Inception (2010)", "http://img/inc.jpg", "mp4", "vod", "http://srv/movie/u/p/202.mp4", "10", 1, "8.8", "2010")
        val series = IptvModels.Item("s_99", "AR-TR-S - Breaking Bad (2008)", "http://img/bb.jpg", "mp4", "series", "", "10", 2, "9.5", "2008")

        val cache = HashMap<String, IptvTitleFormatter.DisplayInfo>()
        val mapped = IptvBrowseComposeHost.mapItems(ctx, listOf(null, live, vod, series), snapshot, cache)
        assertEquals(3, mapped.size)

        val liveUi = mapped[0]
        assertTrue(liveUi.isLive)
        assertEquals("AR: MBC 1 HD", liveUi.title)
        assertEquals("#12", liveUi.subtitle)
        assertTrue(liveUi.isFavorite)
        assertTrue(liveUi.canFavoriteInRow)
        assertTrue(liveUi.hasEpg)
        assertNotNull(liveUi.catchUpBadge)
        assertEquals(-1, liveUi.watchPercent)

        val vodUi = mapped[1]
        assertFalse(vodUi.isLive)
        assertFalse(vodUi.isSeries)
        assertEquals("Inception", vodUi.title)
        assertEquals("NF", vodUi.tagBadge)
        assertEquals("عربي", vodUi.arabicBadge)
        assertEquals("2010", vodUi.subtitle)
        assertEquals("8.8", vodUi.rating)
        assertEquals(50, vodUi.watchPercent)
        assertFalse(vodUi.isWatched)
        assertTrue(vodUi.canFavoriteInRow)
        assertFalse(vodUi.isFavorite)

        val seriesUi = mapped[2]
        assertTrue(seriesUi.isSeries)
        assertFalse(seriesUi.canFavoriteInRow)
        assertTrue(seriesUi.isFavorite)
        assertEquals("Breaking Bad", seriesUi.title)
        assertEquals(95, seriesUi.watchPercent)
        assertTrue(seriesUi.isWatched)

        assertTrue(IptvBrowseComposeHost.mapItems(ctx, null, snapshot, cache).isEmpty())
    }

    @Test
    fun webDavUrlValidationAndSmartClipboardExtractionWork() {
        assertFalse(WebDavClient.isValidHttpUrl(null))
        assertFalse(WebDavClient.isValidHttpUrl(""))
        assertFalse(WebDavClient.isValidHttpUrl("https://"))
        assertFalse(WebDavClient.isValidHttpUrl("http://"))
        assertFalse(WebDavClient.isValidHttpUrl("ftp://nas.local/media"))
        assertTrue(WebDavClient.isValidHttpUrl("https://nas.local/webdav"))
        assertTrue(WebDavClient.isValidHttpUrl("  HTTP://192.168.1.50:8080/share  "))

        assertEquals(
            "https://youtube.com/watch?v=dQw4w9WgXcQ",
            MainActivity.extractSmartClipboardUrl("شاهد هذا https://youtube.com/watch?v=dQw4w9WgXcQ!")
        )
        assertEquals(
            "https://cdn.example.com/live/stream.m3u8",
            MainActivity.extractSmartClipboardUrl("https://cdn.example.com/live/stream.m3u8.")
        )
        assertNull(MainActivity.extractSmartClipboardUrl("https://google.com/search?q=test"))
        assertNull(MainActivity.extractSmartClipboardUrl("نص عادي بدون روابط"))
    }

    @Test
    fun settingsComposeHostHandlesNullYtdlpVersionSafely() {
        val store = SettingsStore(ctx)
        val nullVerState = SettingsComposeHost.buildState(
            ctx,
            store,
            false,
            false,
            null,
            null,
            false
        )
        assertEquals("?", nullVerState.ytdlpVersion)

        val blankVerState = SettingsComposeHost.buildState(
            ctx,
            store,
            false,
            false,
            "   ",
            null,
            false
        )
        assertEquals("?", blankVerState.ytdlpVersion)

        val validVerState = SettingsComposeHost.buildState(
            ctx,
            store,
            false,
            false,
            "2025.03.31",
            null,
            false
        )
        assertEquals("2025.03.31", validVerState.ytdlpVersion)
    }

    private fun createIsolatedMockContext(
        rootDir: File,
        prefs: ConcurrentHashMap<String, SharedPreferences>
    ): Context {
        val context = Mockito.mock(Context::class.java)
        val appContext = Mockito.mock(Context::class.java)

        Mockito.`when`(context.applicationContext).thenReturn(appContext)
        Mockito.`when`(appContext.applicationContext).thenReturn(appContext)
        Mockito.`when`(context.filesDir).thenReturn(rootDir)
        Mockito.`when`(appContext.filesDir).thenReturn(rootDir)
        Mockito.`when`(context.cacheDir).thenReturn(rootDir)
        Mockito.`when`(appContext.cacheDir).thenReturn(rootDir)
        Mockito.`when`(context.packageName).thenReturn("com.myplyr.mobile")
        Mockito.`when`(appContext.packageName).thenReturn("com.myplyr.mobile")

        Mockito.`when`(context.getSharedPreferences(anyString(), anyInt())).thenAnswer { inv ->
            prefs.computeIfAbsent(inv.getArgument(0)) { InMemorySharedPreferences() }
        }
        Mockito.`when`(appContext.getSharedPreferences(anyString(), anyInt())).thenAnswer { inv ->
            prefs.computeIfAbsent(inv.getArgument(0)) { InMemorySharedPreferences() }
        }

        val resources = Mockito.mock(Resources::class.java)
        Mockito.`when`(context.resources).thenReturn(resources)
        Mockito.`when`(appContext.resources).thenReturn(resources)
        Mockito.`when`(resources.getString(anyInt())).thenReturn("Str")
        Mockito.`when`(resources.getString(anyInt(), any())).thenReturn("StrFmt")
        Mockito.`when`(context.getString(anyInt())).thenAnswer { inv -> "s_${inv.arguments[0]}" }
        Mockito.`when`(context.getString(anyInt(), any())).thenAnswer { inv -> "sf_${inv.arguments[0]}" }
        Mockito.`when`(appContext.getString(anyInt())).thenAnswer { inv -> "s_${inv.arguments[0]}" }
        Mockito.`when`(appContext.getString(anyInt(), any())).thenAnswer { inv -> "sf_${inv.arguments[0]}" }

        return context
    }
}
