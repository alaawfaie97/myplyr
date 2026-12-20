package com.myplyr.mobile;

import android.content.Context;

import com.myplyr.mobile.UnifiedSearchEngine.RecentSearchStore;
import com.myplyr.mobile.UnifiedSearchEngine.SearchResponse;
import com.myplyr.mobile.UnifiedSearchEngine.SearchResult;
import com.myplyr.mobile.UnifiedSearchEngine.SearchSource;
import com.myplyr.mobile.compose.HomeComposeHost;
import com.myplyr.mobile.compose.HomeUiState;
import com.myplyr.mobile.e2e.harness.InMemorySharedPreferences;
import com.myplyr.mobile.e2e.harness.MockContextFactory;

import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * Pure-JVM unit tests for {@link UnifiedSearchEngine} and {@link RecentSearchStore}:
 * Arabic normalization across all 5 sources, relevance ranking, source filtering,
 * AdultGate filtering, Arabic edition isolation, deduplication, result capping,
 * and recent search persistence.
 */
public class UnifiedSearchEngineTest {

    @Test
    public void arabicNormalizationMatchesDiacriticsTatweelAndLetterVariantsAcrossSources() throws Exception {
        List<JSONObject> links = Collections.singletonList(new JSONObject()
                .put("id", 1L)
                .put("name", "الْحَلْقَةُ الأُولَى — مُـسَـلْـسَـل النُّور")
                .put("url", "https://cdn.example.com/noor_e1.mp4")
                .put("pos", 120_000L)
                .put("dur", 600_000L)
                .put("ts", 1000L));

        List<JSONObject> history = Collections.singletonList(new JSONObject()
                .put("id", 2L)
                .put("title", "مؤيّد في القاهرة")
                .put("url", "https://cdn.example.com/cairo.mp4")
                .put("type", "vod")
                .put("pos", 300_000L)
                .put("dur", 600_000L)
                .put("ts", 2000L));

        List<JSONObject> downloads = Collections.singletonList(new JSONObject()
                .put("downloadId", 3L)
                .put("title", "إبراهيم الأبيض 1080p")
                .put("url", "https://cdn.example.com/ibrahim.mp4")
                .put("filePath", "/storage/emulated/0/Download/ibrahim.mp4")
                .put("status", DownloadStore.STATUS_SUCCESSFUL)
                .put("totalBytes", 524_288_000L)
                .put("addedTs", 3000L));

        List<StremioModels.MetaPreview> stremioLib = Collections.singletonList(
                new StremioModels.MetaPreview(
                        "tt999", "movie", "شاي بالنعناع", "https://img/tea.jpg",
                        "", "", "", "2024", "8.2", Collections.singletonList("Drama"), "cinemeta"));

        List<IptvModels.Item> iptvItems = Collections.singletonList(
                new IptvModels.Item("44", "أَكْشِن ومُغَامَرَة 4K", "https://img/act.jpg",
                        "ts", "live", "http://iptv.example/live/u/p/44.ts", "10", 4));

        // 1. Query with plain alef/ha matches tashkeel + tatweel + ة/أ in Saved Links
        List<SearchResult> linkHits = UnifiedSearchEngine.searchAllInMemory(
                "الحلقه الاولي", SearchSource.ALL, false, false,
                links, iptvItems, 10L, null, null, stremioLib, null, history, downloads);
        assertEquals(1, linkHits.size());
        assertEquals(SearchSource.LINKS, linkHits.get(0).source);
        assertEquals(20, linkHits.get(0).progressPct);
        assertEquals(120_000L, linkHits.get(0).resumePosMs);

        // 2. Query "مويد" matches "مؤيّد" in History
        List<SearchResult> histHits = UnifiedSearchEngine.searchAllInMemory(
                "مويد", SearchSource.ALL, false, false,
                links, iptvItems, 10L, null, null, stremioLib, null, history, downloads);
        assertEquals(1, histHits.size());
        assertEquals(SearchSource.HISTORY, histHits.get(0).source);
        assertEquals(50, histHits.get(0).progressPct);

        // 3. Query "ابراهيم" matches "إبراهيم" in Downloads
        List<SearchResult> dlHits = UnifiedSearchEngine.searchAllInMemory(
                "ابراهيم", SearchSource.ALL, false, false,
                links, iptvItems, 10L, null, null, stremioLib, null, history, downloads);
        assertEquals(1, dlHits.size());
        assertEquals(SearchSource.DOWNLOADS, dlHits.get(0).source);
        assertEquals("/storage/emulated/0/Download/ibrahim.mp4", dlHits.get(0).localPath);

        // 4. Query "شاى" (alef maksura) matches "شاي" in Stremio
        List<SearchResult> stremioHits = UnifiedSearchEngine.searchAllInMemory(
                "شاى", SearchSource.ALL, false, false,
                links, iptvItems, 10L, null, null, stremioLib, null, history, downloads);
        assertEquals(1, stremioHits.size());
        assertEquals(SearchSource.STREMIO, stremioHits.get(0).source);
        assertEquals("tt999", stremioHits.get(0).stremioMetaId);
        assertEquals("movie", stremioHits.get(0).stremioMetaType);

        // 5. Query "اكشن" matches "أَكْشِن" in IPTV
        List<SearchResult> iptvHits = UnifiedSearchEngine.searchAllInMemory(
                "اكشن", SearchSource.ALL, false, false,
                links, iptvItems, 10L, null, null, stremioLib, null, history, downloads);
        assertEquals(1, iptvHits.size());
        assertEquals(SearchSource.IPTV, iptvHits.get(0).source);
        assertEquals(10L, iptvHits.get(0).subId);
        assertEquals("44", iptvHits.get(0).channelId);
        assertEquals("live", iptvHits.get(0).iptvType);
    }

    @Test
    public void rankingOrdersPrefixBeforeTokenBeforeSubstring() throws Exception {
        List<JSONObject> links = Arrays.asList(
                new JSONObject().put("id", 1L).put("name", "نشرة الإخبارية العالمية").put("url", "https://ex/sub.mp4"),
                new JSONObject().put("id", 2L).put("name", "قناة أخبار المساء").put("url", "https://ex/tok.mp4"),
                new JSONObject().put("id", 3L).put("name", "أخبار العربية مباشر").put("url", "https://ex/pre.mp4"),
                new JSONObject().put("id", 4L).put("name", "أخبار").put("url", "https://ex/exact.mp4")
        );

        List<SearchResult> results = UnifiedSearchEngine.searchAllInMemory(
                "اخبار", SearchSource.LINKS, false, false,
                links, null, -1L, null, null, null, null, null, null);

        // "الإخبارية" -> normalized "الاخباريه" (substring of "اخبار" inside "الاخباريه")
        // Wait: "أخبار" -> exact (RANK_EXACT)
        // "أخبار العربية مباشر" -> prefix (RANK_PREFIX)
        // "قناة أخبار المساء" -> token match (RANK_TOKEN)
        // "نشرة الإخبارية العالمية" -> substring match (RANK_SUBSTRING)
        assertEquals(4, results.size());
        assertEquals("أخبار", results.get(0).title);
        assertEquals(UnifiedSearchEngine.RANK_EXACT, results.get(0).matchRank);
        assertEquals("أخبار العربية مباشر", results.get(1).title);
        assertEquals(UnifiedSearchEngine.RANK_PREFIX, results.get(1).matchRank);
        assertEquals("قناة أخبار المساء", results.get(2).title);
        assertEquals(UnifiedSearchEngine.RANK_TOKEN, results.get(2).matchRank);
        assertEquals("نشرة الإخبارية العالمية", results.get(3).title);
        assertEquals(UnifiedSearchEngine.RANK_SUBSTRING, results.get(3).matchRank);
    }

    @Test
    public void sourceFilteringAndCountsWorkAcrossAllSources() throws Exception {
        List<JSONObject> links = Collections.singletonList(
                new JSONObject().put("id", 10L).put("name", "Dune Link").put("url", "https://cdn/dune_link.mp4"));
        List<JSONObject> history = Collections.singletonList(
                new JSONObject().put("id", 20L).put("title", "Dune History").put("url", "https://cdn/dune_hist.mp4").put("pos", 10_000L).put("dur", 100_000L));
        List<JSONObject> downloads = Collections.singletonList(
                new JSONObject().put("downloadId", 30L).put("title", "Dune Download").put("url", "https://cdn/dune_dl.mp4").put("filePath", "/dl/dune.mp4").put("status", DownloadStore.STATUS_SUCCESSFUL));
        List<StremioModels.ContinueWatchingItem> stremioCw = Collections.singletonList(
                new StremioModels.ContinueWatchingItem("tt1160419", "tt1160419", "movie", "Dune", "https://img/dune.jpg", 0, 0, 45_000L, 100_000L, "", "4K HDR", 9000L));
        List<IptvModels.Item> iptv = Collections.singletonList(
                new IptvModels.Item("501", "Dune Part Two", "https://img/d2.jpg", "mp4", "vod", "http://iptv/movie/u/p/501.mp4", "12", 1));

        SearchResponse filteredStremio = UnifiedSearchEngine.searchInMemoryWithCounts(
                "dune", SearchSource.STREMIO, false, false,
                links, iptv, 7L, null, null, null, stremioCw, history, downloads);

        assertEquals(1, filteredStremio.results.size());
        assertEquals(SearchSource.STREMIO, filteredStremio.results.get(0).source);
        assertEquals(45, filteredStremio.results.get(0).progressPct);
        assertEquals(5, (int) filteredStremio.countsBySource.get(SearchSource.ALL));
        assertEquals(1, (int) filteredStremio.countsBySource.get(SearchSource.LINKS));
        assertEquals(1, (int) filteredStremio.countsBySource.get(SearchSource.IPTV));
        assertEquals(1, (int) filteredStremio.countsBySource.get(SearchSource.STREMIO));
        assertEquals(1, (int) filteredStremio.countsBySource.get(SearchSource.HISTORY));
        assertEquals(1, (int) filteredStremio.countsBySource.get(SearchSource.DOWNLOADS));

        SearchResponse blankQuery = UnifiedSearchEngine.searchInMemoryWithCounts(
                "   ", SearchSource.ALL, false, false,
                links, iptv, 7L, null, null, null, stremioCw, history, downloads);
        assertTrue(blankQuery.results.isEmpty());
        assertEquals(0, blankQuery.totalMatches);
    }

    @Test
    public void adultGateFiltersAdultCategoriesAndTitlesWhenDisabled() throws Exception {
        Set<String> adultCats = new HashSet<>(Collections.singletonList("99"));
        IptvModels.Item adultByCat = new IptvModels.Item(
                "1", "VIP Channel One", "", "ts", "live", "http://iptv/1.ts", "99", 1);
        IptvModels.Item adultByTitle = new IptvModels.Item(
                "2", "VIP XXX 18+ Channel", "", "ts", "live", "http://iptv/2.ts", "10", 2);
        IptvModels.Item normalItem = new IptvModels.Item(
                "3", "VIP Sports HD", "", "ts", "live", "http://iptv/3.ts", "10", 3);
        List<IptvModels.Item> iptv = Arrays.asList(adultByCat, adultByTitle, normalItem);

        List<JSONObject> links = Arrays.asList(
                new JSONObject().put("id", 100L).put("name", "VIP للكبار").put("url", "https://ex/adult.mp4"),
                new JSONObject().put("id", 101L).put("name", "VIP Documentary").put("url", "https://ex/doc.mp4")
        );

        // Adult mode OFF -> only non-adult items survive
        List<SearchResult> safeResults = UnifiedSearchEngine.searchAllInMemory(
                "vip", SearchSource.ALL, false, false,
                links, iptv, 5L, adultCats, null, null, null, null, null);
        assertEquals(2, safeResults.size());
        for (SearchResult r : safeResults) {
            assertFalse(r.title.contains("XXX"));
            assertFalse(r.title.contains("للكبار"));
            assertFalse("1".equals(r.iptvItemId));
        }

        // Adult mode ON -> all 5 items appear
        List<SearchResult> unrestricted = UnifiedSearchEngine.searchAllInMemory(
                "vip", SearchSource.ALL, false, true,
                links, iptv, 5L, adultCats, null, null, null, null, null);
        assertEquals(5, unrestricted.size());
    }

    @Test
    public void arabicEditionIsolationFiltersNonArabicIptvWhilePreservingArabicAndUserLibrary() throws Exception {
        Set<String> arabicCats = new HashSet<>(Collections.singletonList("cat_ar"));
        List<IptvModels.Item> iptv = Arrays.asList(
                new IptvModels.Item("10", "Action Arab TV", "", "ts", "live", "http://iptv/10.ts", "cat_ar", 1),
                new IptvModels.Item("11", "AR-SUBS - Action Hero", "", "mp4", "vod", "http://iptv/11.mp4", "cat_en", 2),
                new IptvModels.Item("12", "أكشن بالعربي", "", "mp4", "series", "", "cat_en", 3),
                new IptvModels.Item("13", "UK: Action Cinema", "", "mp4", "vod", "http://iptv/13.mp4", "cat_en", 4),
                new IptvModels.Item("14", "FR: Action Plus", "", "ts", "live", "http://iptv/14.ts", "cat_fr", 5)
        );
        List<StremioModels.MetaPreview> stremio = Collections.singletonList(
                new StremioModels.MetaPreview("tt555", "movie", "Action Movie", "", "", "", "", "2023", "7.5", null, "cinemeta"));

        List<SearchResult> arabicEditionResults = UnifiedSearchEngine.searchAllInMemory(
                "action", SearchSource.IPTV, true, false,
                null, iptv, 8L, null, arabicCats, stremio, null, null, null);

        // Expect items 10 (arabic category) and 11 (AR-SUBS mark); 13 & 14 (UK/FR) excluded
        assertEquals(2, arabicEditionResults.size());
        Set<String> ids = new HashSet<>();
        for (SearchResult r : arabicEditionResults) {
            ids.add(r.iptvItemId);
        }
        assertTrue(ids.contains("10"));
        assertTrue(ids.contains("11"));
        assertFalse(ids.contains("13"));
        assertFalse(ids.contains("14"));

        // Arabic title search also works in Arabic edition
        List<SearchResult> arabicTitleResults = UnifiedSearchEngine.searchAllInMemory(
                "اكشن", SearchSource.IPTV, true, false,
                null, iptv, 8L, null, arabicCats, null, null, null, null);
        assertEquals(1, arabicTitleResults.size());
        assertEquals("12", arabicTitleResults.get(0).iptvItemId);
        assertEquals("series", arabicTitleResults.get(0).iptvType);

        // User's Stremio library remains searchable in Arabic edition
        List<SearchResult> stremioInArabic = UnifiedSearchEngine.searchAllInMemory(
                "action", SearchSource.STREMIO, true, false,
                null, iptv, 8L, null, arabicCats, stremio, null, null, null);
        assertEquals(1, stremioInArabic.size());
    }

    @Test
    public void deduplicatesAndCapsResultsAtMaxResults() throws Exception {
        // Duplicate URL across Links & History + duplicate Stremio ID in Continue Watching & Library
        List<JSONObject> links = Collections.singletonList(
                new JSONObject().put("id", 1L).put("name", "Matrix Link").put("url", "https://cdn.example/matrix.mp4"));
        List<JSONObject> history = Collections.singletonList(
                new JSONObject().put("id", 2L).put("title", "Matrix History").put("url", "https://cdn.example/matrix.mp4/").put("pos", 50_000L).put("dur", 100_000L));

        List<StremioModels.ContinueWatchingItem> cw = Collections.singletonList(
                new StremioModels.ContinueWatchingItem("tt0133093", "tt0133093", "movie", "Matrix", "", 0, 0, 60_000L, 120_000L, "", "", 5000L));
        List<StremioModels.MetaPreview> lib = Collections.singletonList(
                new StremioModels.MetaPreview("tt0133093", "movie", "Matrix", "", "", "", "", "1999", "8.7", null, "cinemeta"));

        SearchResponse deduped = UnifiedSearchEngine.searchInMemoryWithCounts(
                "matrix", SearchSource.ALL, false, false,
                links, null, -1L, null, null, lib, cw, history, null);

        // 1 deduplicated matrix.mp4 + 1 deduplicated tt0133093 = 2 total in ALL
        assertEquals(2, deduped.results.size());
        assertEquals(1, (int) deduped.countsBySource.get(SearchSource.STREMIO));
        SearchResult stremioHit = deduped.results.stream()
                .filter(r -> r.source == SearchSource.STREMIO)
                .findFirst()
                .orElse(null);
        assertNotNull(stremioHit);
        assertEquals(50, stremioHit.progressPct); // Continue Watching progress preserved over 0% library item

        // Test cap at MAX_RESULTS (40)
        List<JSONObject> manyLinks = new ArrayList<>();
        for (int i = 1; i <= 55; i++) {
            manyLinks.add(new JSONObject()
                    .put("id", (long) i)
                    .put("name", "Episode " + i)
                    .put("url", "https://cdn.example/ep_" + i + ".mp4"));
        }
        SearchResponse capped = UnifiedSearchEngine.searchInMemoryWithCounts(
                "episode", SearchSource.ALL, false, false,
                manyLinks, null, -1L, null, null, null, null, null, null);
        assertEquals(UnifiedSearchEngine.MAX_RESULTS, capped.results.size());
        assertEquals(55, capped.totalMatches);
    }

    @Test
    public void recentSearchStoreDedupesPromotesAndCapsAtSix() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        RecentSearchStore store = RecentSearchStore.createForTesting(prefs);

        assertTrue(store.getRecent().isEmpty());
        store.add(null);
        store.add("   ");
        assertTrue(store.getRecent().isEmpty());

        store.add("one");
        store.add("two");
        store.add("three");
        store.add("four");
        store.add("five");
        store.add("six");
        store.add("seven");

        List<String> recent = store.getRecent();
        assertEquals(RecentSearchStore.MAX_RECENT, recent.size());
        assertEquals(Arrays.asList("seven", "six", "five", "four", "three", "two"), recent);

        // Re-adding "THREE" (case-insensitive) promotes it to index 0 without creating duplicate
        store.add("  THREE ");
        recent = store.getRecent();
        assertEquals(6, recent.size());
        assertEquals("THREE", recent.get(0));
        assertEquals("seven", recent.get(1));
        assertFalse(recent.contains("three"));

        // Persists across new store instances on same SharedPreferences
        RecentSearchStore reloaded = RecentSearchStore.createForTesting(prefs);
        assertEquals(recent, reloaded.getRecent());

        reloaded.remove("five");
        assertFalse(reloaded.getRecent().contains("five"));
        assertEquals(5, reloaded.getRecent().size());

        reloaded.clear();
        assertTrue(reloaded.getRecent().isEmpty());
    }

    @Test
    public void contextBackedSearchQueriesStoresAndBuildsHomeUiStateWhenLinksEmpty() throws Exception {
        HistoryStore.__testReset();
        MockContextFactory.reset();
        Context ctx = MockContextFactory.createMockContext();

        HistoryStore historyStore = HistoryStore.getInstance(ctx);
        DownloadStore downloadStore = DownloadStore.getInstance(ctx);
        RecentSearchStore recentStore = RecentSearchStore.get(ctx);
        try {
            historyStore.clearAll();
            recentStore.clear();

            historyStore.addOrUpdate(
                    "مسلسل الأمل",
                    "https://cdn.example/amal.mp4",
                    "",
                    "vod",
                    150_000L,
                    600_000L
            );
            downloadStore.addOrUpdate(
                    88L,
                    "الأمل أوفلاين",
                    "https://cdn.example/amal_dl.mp4",
                    "",
                    ctx.getFilesDir().getAbsolutePath() + "/amal.mp4",
                    DownloadStore.STATUS_SUCCESSFUL,
                    10485760L,
                    ""
            );
            StremioStore.get(ctx).toggleLibrary(new StremioModels.MetaPreview(
                    "tt777", "series", "الأمل", "https://img/amal.jpg",
                    "", "", "", "2025", "8.9", Collections.singletonList("Drama"), "cinemeta"
            ));
            recentStore.add("الأمل");

            SearchResponse response = UnifiedSearchEngine.searchWithCounts(ctx, "الامل", SearchSource.ALL);
            assertEquals(3, response.results.size());
            assertEquals(0, (int) response.countsBySource.get(SearchSource.LINKS));
            assertEquals(1, (int) response.countsBySource.get(SearchSource.HISTORY));
            assertEquals(1, (int) response.countsBySource.get(SearchSource.DOWNLOADS));
            assertEquals(1, (int) response.countsBySource.get(SearchSource.STREMIO));

            HomeUiState legacyState = HomeComposeHost.buildState(ctx, null, false);
            assertEquals(0, legacyState.getSavedCount());
            assertFalse(legacyState.isUnifiedSearchActive());

            HomeUiState searchState = HomeComposeHost.buildState(
                    ctx,
                    null,
                    false,
                    true,
                    "الامل",
                    SearchSource.ALL,
                    false,
                    response.results,
                    response.countsBySource,
                    recentStore.getRecent()
            );
            assertTrue(searchState.isUnifiedSearchActive());
            assertEquals(0, searchState.getSavedCount());
            assertTrue(searchState.getLibraryRows().isEmpty());
            assertEquals(3, searchState.getUnifiedSearchResults().size());
            assertEquals(Collections.singletonList("الأمل"), searchState.getRecentSearches());
            assertEquals(SearchSource.ALL, searchState.getUnifiedSearchFilter());
        } finally {
            try {
                downloadStore.delete(88L);
            } catch (Throwable ignored) {
            }
            try {
                StremioStore.get(ctx).removeFromLibrary("series", "tt777");
            } catch (Throwable ignored) {
            }
            try {
                recentStore.clear();
            } catch (Throwable ignored) {
            }
            historyStore.clearAll();
            HistoryStore.__testReset();
            MockContextFactory.reset();
        }
    }
}
