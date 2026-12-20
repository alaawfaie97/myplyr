package com.myplyr.mobile;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Unit tests for v7.21.1 fixes:
 *  - IptvCatalogCache synchronous in-memory visibility before background disk flush
 *  - IptvCatalogCache disk roundtrip and preload preservation of newer in-memory entries
 *  - IptvSearchIndex.loadCategoryFromFile streaming category filter and early cap
 */
public class IptvIndexOpenFixTest {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void putCatsAndPutItemsAreImmediatelyVisibleInMemoryAndFresh() {
        File cacheFile = new File(tmp.getRoot(), "catalog_cache.json");
        IptvCatalogCache cache = IptvCatalogCache.createForTesting(cacheFile);

        List<IptvModels.Category> cats = Arrays.asList(
                new IptvModels.Category("10", "مسلسلات عربية"),
                new IptvModels.Category("20", "Drama")
        );
        List<IptvModels.Item> items = Arrays.asList(
                new IptvModels.Item("s1", "مسلسل الاختبار", "http://img/1.jpg", "mp4", "series", null, "10", 1),
                new IptvModels.Item("s2", "Test Show", "http://img/2.jpg", "mp4", "series", null, "10", 2)
        );

        cache.putCats(5L, "series", "http://srv.example", cats);
        cache.putItems(5L, "series", "10", "http://srv.example", items, false);

        // Must be immediately readable before awaiting async disk flush
        List<IptvModels.Category> gotCats = cache.cachedCats(null, 5L, "series", "http://srv.example");
        assertNotNull(gotCats);
        assertEquals(2, gotCats.size());
        assertEquals("10", gotCats.get(0).id);

        List<IptvModels.Item> gotItems = cache.cachedItems(null, 5L, "series", "10", "http://srv.example");
        assertNotNull(gotItems);
        assertEquals(2, gotItems.size());
        assertEquals("s1", gotItems.get(0).id);
        assertTrue(cache.isFresh(null, 5L, "series", "10"));

        // Ensure async disk flush succeeds and persists across reload
        cache.awaitPendingWritesForTesting();
        assertTrue(cacheFile.exists() && cacheFile.length() > 10);

        IptvCatalogCache reloaded = IptvCatalogCache.createForTesting(cacheFile);
        List<IptvModels.Category> diskCats = reloaded.cachedCats(null, 5L, "series", "http://srv.example");
        assertNotNull(diskCats);
        assertEquals(2, diskCats.size());
        List<IptvModels.Item> diskItems = reloaded.cachedItems(null, 5L, "series", "10", "http://srv.example");
        assertNotNull(diskItems);
        assertEquals(2, diskItems.size());
        assertTrue(reloaded.isFresh(null, 5L, "series", "10"));
    }

    @Test
    public void preloadDoesNotClobberNewerInMemoryCategories() {
        File cacheFile = new File(tmp.getRoot(), "catalog_race.json");
        IptvCatalogCache initial = IptvCatalogCache.createForTesting(cacheFile);
        initial.putCats(1L, "series", "http://old.srv",
                Collections.singletonList(new IptvModels.Category("1", "Old Cat")));
        initial.awaitPendingWritesForTesting();

        // Backdate disk entry timestamp slightly by re-reading and simulating newer write in memory
        IptvCatalogCache raced = IptvCatalogCache.createForTesting(cacheFile);
        List<IptvModels.Category> newerCats = Arrays.asList(
                new IptvModels.Category("101", "New Cat A"),
                new IptvModels.Category("102", "New Cat B")
        );
        try {
            Thread.sleep(5L);
        } catch (InterruptedException ignored) {
        }
        raced.putCats(1L, "series", "http://new.srv", newerCats);
        raced.preload();
        raced.awaitPendingWritesForTesting();

        List<IptvModels.Category> resolved = raced.cachedCats(null, 1L, "series", "http://new.srv");
        assertNotNull(resolved);
        assertEquals(2, resolved.size());
        assertEquals("101", resolved.get(0).id);
    }

    @Test
    public void loadCategoryFromFileStreamsFiltersAndRespectsCap() throws Exception {
        File idxFile = new File(tmp.getRoot(), "iptv_search_s5_series.json");
        String json = "{"
                + "\"section\":\"series\","
                + "\"built_at\":1700000000000,"
                + "\"count\":5,"
                + "\"items\":["
                + "[\"1\",\"مسلسل \\\"الأول\\\"\",\"http://p/1.jpg\",\"mp4\",\"10\",1,\"8.5\",\"2025\"],"
                + "[\"2\",\"English Show\",\"http://p/2.jpg\",\"mkv\",\"20\",2,\"7.9\",\"2024\"],"
                + "[\"3\",\"مسلسل الثاني\",\"http://p/3.jpg\",\"mp4\",\"10\",3,\"9.0\",\"2026\"],"
                + "[\"4\",\"Third Drama\",\"http://p/4.jpg\",\"mp4\",\"30\",4,\"6.5\",\"2023\"],"
                + "[\"5\",\"مسلسل الثالث\",\"http://p/5.jpg\",\"mp4\",\"10\",5,\"8.1\",\"2025\"]"
                + "]}";
        try (FileOutputStream fos = new FileOutputStream(idxFile)) {
            fos.write(json.getBytes(StandardCharsets.UTF_8));
        }

        // Exact category filter
        List<IptvModels.Item> cat10 = IptvSearchIndex.loadCategoryFromFile(idxFile, "series", "10", 100);
        assertEquals(3, cat10.size());
        assertEquals("1", cat10.get(0).id);
        assertEquals("مسلسل \"الأول\"", cat10.get(0).name);
        assertEquals("8.5", cat10.get(0).rating);
        assertEquals("2025", cat10.get(0).year);
        assertEquals("3", cat10.get(1).id);
        assertEquals("5", cat10.get(2).id);

        // "all" with maxItems cap stops early
        List<IptvModels.Item> capped = IptvSearchIndex.loadCategoryFromFile(idxFile, "series", "all", 2);
        assertEquals(2, capped.size());
        assertEquals("1", capped.get(0).id);
        assertEquals("2", capped.get(1).id);

        // Non-matching category returns empty cleanly
        assertTrue(IptvSearchIndex.loadCategoryFromFile(idxFile, "series", "999", 50).isEmpty());
        // Missing file returns empty cleanly
        assertTrue(IptvSearchIndex.loadCategoryFromFile(new File(tmp.getRoot(), "missing.json"), "series", "10", 50).isEmpty());
    }
}
