package com.myplyr.mobile;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Pure-JVM unit tests for MyPlyr Mobile v7.22.0 UX engine upgrades:
 * <ul>
 *   <li>{@link IptvTitleFormatter}: real World 8K server prefixes, brand/quality/region badges,
 *       duplicate year &amp; trailing country tag stripping, bilingual/foreign script handling,
 *       clean Arabic preservation, and rating formatting edge cases.</li>
 *   <li>{@link IptvSearchIndex#loadCategoryPageFromFile}: streaming offset + limit pagination
 *       for both {@code "all"} and specific category IDs, plus beyond-end / edge offsets.</li>
 * </ul>
 */
public class IptvUxV722Test {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    // ------------------------------------------------------------ IptvTitleFormatter

    @Test
    public void formatStripsWorld8kCompoundPrefixesAndExtractsBadges() {
        IptvTitleFormatter.DisplayInfo asian =
                IptvTitleFormatter.format("AR-AS-S - Siren's Kiss (2026) (KR)", null, "8.45");
        assertEquals("Siren's Kiss", asian.cleanTitle);
        assertEquals("آسيوي", asian.tagBadge);
        assertEquals("عربي", asian.arabicBadge);
        assertEquals("2026", asian.year);
        assertEquals("8.5", asian.formattedRating);

        IptvTitleFormatter.DisplayInfo subs =
                IptvTitleFormatter.format("AR-SUBS - Toos: The Van der Valk Kidnapping (2026)", "", "7");
        assertEquals("Toos: The Van der Valk Kidnapping", subs.cleanTitle);
        assertEquals("", subs.tagBadge);
        assertEquals("مترجم", subs.arabicBadge);
        assertEquals("2026", subs.year);
        assertEquals("7.0", subs.formattedRating);

        IptvTitleFormatter.DisplayInfo amz =
                IptvTitleFormatter.format("AMZ - Siren's Kiss (2026) (KR)", "2026", "0.0");
        assertEquals("Siren's Kiss", amz.cleanTitle);
        assertEquals("AMZ", amz.tagBadge);
        assertEquals("", amz.arabicBadge);
        assertEquals("2026", amz.year);
        assertEquals("", amz.formattedRating);

        IptvTitleFormatter.DisplayInfo nf =
                IptvTitleFormatter.format("NF - Toos: The Van der Valk Kidnapping (2026)", null, "8,2");
        assertEquals("Toos: The Van der Valk Kidnapping", nf.cleanTitle);
        assertEquals("NF", nf.tagBadge);
        assertEquals("", nf.arabicBadge);
        assertEquals("2026", nf.year);
        assertEquals("8.2", nf.formattedRating);
    }

    @Test
    public void formatHandlesBilingualTurkishArabicAndDropsHebrewBucketDuplicate() {
        IptvTitleFormatter.DisplayInfo tr =
                IptvTitleFormatter.format("AR-TR-S - Kod Adı: Kırlangıç (2023) اسم الريح", null, "7.8");
        assertEquals("Kod Adı: Kırlangıç · اسم الريح", tr.cleanTitle);
        assertEquals("تركي", tr.tagBadge);
        assertEquals("عربي", tr.arabicBadge);
        assertEquals("2023", tr.year);
        assertEquals("7.8", tr.formattedRating);

        IptvTitleFormatter.DisplayInfo il =
                IptvTitleFormatter.format("IL - Ozark (2017) אוזרק (US)", null, "8.5");
        assertEquals("Ozark", il.cleanTitle);
        assertEquals("", il.tagBadge);
        assertEquals("", il.arabicBadge);
        assertEquals("2017", il.year);
        assertEquals("8.5", il.formattedRating);
    }

    @Test
    public void formatHandlesQualityPipesColonsAndStreamingBrands() {
        IptvTitleFormatter.DisplayInfo uhdPipe =
                IptvTitleFormatter.format("4K | AR | Inception (2010)", null, "8.8");
        assertEquals("Inception", uhdPipe.cleanTitle);
        assertEquals("4K", uhdPipe.tagBadge);
        assertEquals("عربي", uhdPipe.arabicBadge);
        assertEquals("2010", uhdPipe.year);

        IptvTitleFormatter.DisplayInfo eightKColon =
                IptvTitleFormatter.format("8K-AR: Interstellar (2014)", null, "8.7");
        assertEquals("Interstellar", eightKColon.cleanTitle);
        assertEquals("8K", eightKColon.tagBadge);
        assertEquals("عربي", eightKColon.arabicBadge);
        assertEquals("2014", eightKColon.year);

        IptvTitleFormatter.DisplayInfo shahid = IptvTitleFormatter.format("SHAHID - العتاولة (2024)", null, null);
        assertEquals("شاهد", shahid.tagBadge);
        assertEquals("العتاولة", shahid.cleanTitle);
        assertEquals("عربي", shahid.arabicBadge);
        assertEquals("OSN", IptvTitleFormatter.format("OSN - Succession (2018)", null, null).tagBadge);
        assertEquals("Apple", IptvTitleFormatter.format("APPLE - Severance (2022)", null, null).tagBadge);
        assertEquals("Apple", IptvTitleFormatter.format("APPLE TV+ - Silo (2023)", null, null).tagBadge);
        assertEquals("Disney", IptvTitleFormatter.format("DISNEY - Encanto (2021)", null, null).tagBadge);
        assertEquals("DSNP", IptvTitleFormatter.format("DSNP - Andor (2022)", null, null).tagBadge);
        assertEquals("HBO", IptvTitleFormatter.format("HBO - Chernobyl (2019)", null, null).tagBadge);

        IptvTitleFormatter.DisplayInfo kr = IptvTitleFormatter.format("AR-KR-S - Squid Game (2021)", null, null);
        assertEquals("كوري", kr.tagBadge);
        assertEquals("عربي", kr.arabicBadge);

        IptvTitleFormatter.DisplayInfo anime = IptvTitleFormatter.format("AR-AN-S - Attack on Titan (2013)", null, null);
        assertEquals("أنمي", anime.tagBadge);
        assertEquals("عربي", anime.arabicBadge);
    }

    @Test
    public void formatExtractsPermanentArabicBadgeAcrossServerPrefixesAndScripts() {
        IptvTitleFormatter.DisplayInfo uhdSub =
                IptvTitleFormatter.format("4K | AR-SUBS | Dune: Part Two (2024)", null, null);
        assertEquals("Dune: Part Two", uhdSub.cleanTitle);
        assertEquals("4K", uhdSub.tagBadge);
        assertEquals("مترجم", uhdSub.arabicBadge);
        assertEquals("2024", uhdSub.year);

        IptvTitleFormatter.DisplayInfo trDub =
                IptvTitleFormatter.format("AR-TR-DUB - المؤسس عثمان", null, null);
        assertEquals("المؤسس عثمان", trDub.cleanTitle);
        assertEquals("تركي", trDub.tagBadge);
        assertEquals("مدبلج", trDub.arabicBadge);

        IptvTitleFormatter.DisplayInfo topAr =
                IptvTitleFormatter.format("TOP - AR - Oppenheimer (2023)", null, null);
        assertEquals("Oppenheimer", topAr.cleanTitle);
        assertEquals("", topAr.tagBadge);
        assertEquals("عربي", topAr.arabicBadge);

        IptvTitleFormatter.DisplayInfo soAr =
                IptvTitleFormatter.format("SO-AR - The Batman (2022)", null, null);
        assertEquals("The Batman", soAr.cleanTitle);
        assertEquals("", soAr.tagBadge);
        assertEquals("عربي", soAr.arabicBadge);

        IptvTitleFormatter.DisplayInfo nfMulti =
                IptvTitleFormatter.format("NF | MULTI-SUBS | Dark (2017)", null, null);
        assertEquals("Dark", nfMulti.cleanTitle);
        assertEquals("NF", nfMulti.tagBadge);
        assertEquals("مترجم", nfMulti.arabicBadge);

        IptvTitleFormatter.DisplayInfo trailingMulti =
                IptvTitleFormatter.format("Movie Name (2024) (MULTI-SUBS)", null, null);
        assertEquals("Movie Name", trailingMulti.cleanTitle);
        assertEquals("مترجم", trailingMulti.arabicBadge);
        assertEquals("2024", trailingMulti.year);

        assertEquals("مترجم", IptvTitleFormatter.format("فيلم رائع مترجم", null, null).arabicBadge);
        assertEquals("مدبلج", IptvTitleFormatter.format("مسلسل تاريخي مدبلج", null, null).arabicBadge);
    }

    @Test
    public void formatRejectsForeignAndPersianFalsePositives() {
        assertEquals("", IptvTitleFormatter.format("FR-SUBS - Lupin (2021)", null, null).arabicBadge);
        assertEquals("", IptvTitleFormatter.format("VOSTFR - Le Bureau (2015)", null, null).arabicBadge);
        assertEquals("", IptvTitleFormatter.format("EN-SUBS - Spirited Away (2001)", null, null).arabicBadge);
        assertEquals("", IptvTitleFormatter.format("DE-DUB - Babylon Berlin (2017)", null, null).arabicBadge);
        // Persian script uses \u06CC and must not be tagged Arabic
        assertEquals("", IptvTitleFormatter.format("\u0641\u06CC\u0644\u0645 \u062C\u062F\u06CC\u062F", null, null).arabicBadge);
        assertEquals("", IptvTitleFormatter.format("NF - Boca Juniors", null, null, "AR| ARGENTINA").arabicBadge);
        assertEquals("", IptvTitleFormatter.format("Tehran", null, null, "PERSIAN MOVIES").arabicBadge);
        assertEquals("", IptvTitleFormatter.format("The Matrix", null, null, "EN | MOVIES").arabicBadge);
    }

    @Test
    public void formatUsesCategoryArabicInferenceAndUpgrade() {
        IptvTitleFormatter.DisplayInfo arNf =
                IptvTitleFormatter.format("NF - Dark (2017)", null, null, "AR | NETFLIX");
        assertEquals("Dark", arNf.cleanTitle);
        assertEquals("NF", arNf.tagBadge);
        assertEquals("عربي", arNf.arabicBadge);

        assertEquals("مترجم",
                IptvTitleFormatter.format("Dark (2017)", null, null, "NETFLIX (MULTI-SUBS)").arabicBadge);
        assertEquals("مترجم",
                IptvTitleFormatter.format("Yargı (2021)", null, null, "مسلسلات تركية مترجمة").arabicBadge);
        assertEquals("مدبلج",
                IptvTitleFormatter.format("AR - Ertugrul (2014)", null, null, "مسلسلات تركية مدبلجة").arabicBadge);

        assertEquals("عربي", IptvTitleFormatter.classifyCategoryArabicBadge("4K| 24/7"));
        assertEquals("", IptvTitleFormatter.classifyCategoryArabicBadge("AR| ARGENTINA"));
    }

    @Test
    public void stremioClientFiltersAndDeduplicatesArabicSubtitles() {
        List<StremioModels.StremioSubtitle> input = java.util.Arrays.asList(
                new StremioModels.StremioSubtitle("1", "https://sub.example/en.srt", "en", "os", "OpenSubtitles", "EN", false),
                new StremioModels.StremioSubtitle("2", "https://sub.example/ar1.srt", "ar", "os", "OpenSubtitles", "AR 1", false),
                new StremioModels.StremioSubtitle("3", " https://sub.example/ar1.srt ", "ara", "os", "OpenSubtitles", "AR 1 dup", false),
                new StremioModels.StremioSubtitle("4", "https://sub.example/ar2.srt", "arabic", "os", "OpenSubtitles", "AR 2", false),
                new StremioModels.StremioSubtitle("5", "https://sub.example/ar3.srt", "ar-SA", "os", "OpenSubtitles", "AR SA", true),
                new StremioModels.StremioSubtitle("6", "https://sub.example/fr.srt", "fr", "os", "OpenSubtitles", "FR", false),
                new StremioModels.StremioSubtitle("7", "https://sub.example/tr.srt", "tr", "os", "OpenSubtitles", "TR", false)
        );
        List<StremioModels.StremioSubtitle> filtered = StremioClient.filterArabicSubtitles(input);
        assertEquals(3, filtered.size());
        assertEquals("https://sub.example/ar1.srt", filtered.get(0).url);
        assertEquals("https://sub.example/ar2.srt", filtered.get(1).url);
        assertEquals("https://sub.example/ar3.srt", filtered.get(2).url);
        assertTrue(StremioClient.filterArabicSubtitles(null).isEmpty());
        assertTrue(StremioClient.filterArabicSubtitles(java.util.Collections.emptyList()).isEmpty());
    }

    @Test
    public void formatPreservesCleanArabicAndRealTitlesWithColonsOrNumbers() {
        IptvTitleFormatter.DisplayInfo arabic =
                IptvTitleFormatter.format("سوبر ماما", "", "");
        assertEquals("سوبر ماما", arabic.cleanTitle);
        assertEquals("", arabic.tagBadge);
        assertEquals("", arabic.year);
        assertEquals("", arabic.formattedRating);

        // Must NOT corrupt legitimate titles with colons, dashes, or numeric names
        IptvTitleFormatter.DisplayInfo itChapter =
                IptvTitleFormatter.format("IT: Chapter Two (2019)", null, "6.5");
        assertEquals("IT: Chapter Two", itChapter.cleanTitle);
        assertEquals("", itChapter.tagBadge);
        assertEquals("2019", itChapter.year);

        IptvTitleFormatter.DisplayInfo spiderMan =
                IptvTitleFormatter.format("Spider-Man: No Way Home (2021)", "2021-12-17", "8.2");
        assertEquals("Spider-Man: No Way Home", spiderMan.cleanTitle);
        assertEquals("2021", spiderMan.year);

        IptvTitleFormatter.DisplayInfo bladeRunner =
                IptvTitleFormatter.format("Blade Runner 2049 [2017]", null, "8.0");
        assertEquals("Blade Runner 2049", bladeRunner.cleanTitle);
        assertEquals("2017", bladeRunner.year);

        IptvTitleFormatter.DisplayInfo movie1917 =
                IptvTitleFormatter.format("1917", "2019", "8.3");
        assertEquals("1917", movie1917.cleanTitle);
        assertEquals("2019", movie1917.year);

        // Fallback guarantees cleanTitle is never null or empty for non-empty raw title
        IptvTitleFormatter.DisplayInfo emptyNull = IptvTitleFormatter.format(null, null, null);
        assertEquals("", emptyNull.cleanTitle);
        assertEquals("", emptyNull.tagBadge);
        assertEquals("", emptyNull.year);
        assertEquals("", emptyNull.formattedRating);

        IptvTitleFormatter.DisplayInfo prefixOnly = IptvTitleFormatter.format("AR - ", null, null);
        assertEquals("AR -", prefixOnly.cleanTitle);
    }

    @Test
    public void formatRatingHandlesValidAndInvalidEdgeCases() {
        assertEquals("8.5", IptvTitleFormatter.formatRating("8.45"));
        assertEquals("6.0", IptvTitleFormatter.formatRating("6"));
        assertEquals("8.2", IptvTitleFormatter.formatRating("8,2"));
        assertEquals("10.0", IptvTitleFormatter.formatRating("10"));
        assertEquals("7.4", IptvTitleFormatter.formatRating(" 7.4 / 10 "));
        assertEquals("", IptvTitleFormatter.formatRating(null));
        assertEquals("", IptvTitleFormatter.formatRating(""));
        assertEquals("", IptvTitleFormatter.formatRating("   "));
        assertEquals("", IptvTitleFormatter.formatRating("0"));
        assertEquals("", IptvTitleFormatter.formatRating("0.0"));
        assertEquals("", IptvTitleFormatter.formatRating("0.04"));
        assertEquals("", IptvTitleFormatter.formatRating("-3.5"));
        assertEquals("", IptvTitleFormatter.formatRating("10.1"));
        assertEquals("", IptvTitleFormatter.formatRating("N/A"));
        assertEquals("", IptvTitleFormatter.formatRating("NaN"));
        assertEquals("", IptvTitleFormatter.formatRating("Infinity"));
    }

    // ------------------------------------------------------------ IptvSearchIndex offset pagination

    private File writeSampleIndexFile() throws Exception {
        File idxFile = new File(tmp.getRoot(), "iptv_search_s7_vod.json");
        String json = "{"
                + "\"section\":\"vod\","
                + "\"built_at\":1700000000000,"
                + "\"count\":8,"
                + "\"items\":["
                + "[\"1\",\"Movie One\",\"http://p/1.jpg\",\"mp4\",\"10\",1,\"8.1\",\"2026\"],"
                + "[\"2\",\"Movie Two\",\"http://p/2.jpg\",\"mp4\",\"20\",2,\"7.5\",\"2025\"],"
                + "[\"3\",\"Movie Three\",\"http://p/3.jpg\",\"mp4\",\"10\",3,\"8.9\",\"2024\"],"
                + "[\"4\",\"Movie Four\",\"http://p/4.jpg\",\"mkv\",\"30\",4,\"6.4\",\"2023\"],"
                + "[\"5\",\"Movie Five\",\"http://p/5.jpg\",\"mp4\",\"10\",5,\"7.0\",\"2022\"],"
                + "[\"6\",\"Movie Six\",\"http://p/6.jpg\",\"mp4\",\"20\",6,\"8.3\",\"2021\"],"
                + "[\"7\",\"Movie Seven\",\"http://p/7.jpg\",\"mp4\",\"10\",7,\"9.1\",\"2020\"],"
                + "[\"8\",\"Movie Eight\",\"http://p/8.jpg\",\"mp4\",\"10\",8,\"7.7\",\"2019\"]"
                + "]}";
        try (FileOutputStream fos = new FileOutputStream(idxFile)) {
            fos.write(json.getBytes(StandardCharsets.UTF_8));
        }
        return idxFile;
    }

    @Test
    public void loadCategoryPageFromFilePaginatesAllCategoriesCleanly() throws Exception {
        File idxFile = writeSampleIndexFile();

        List<IptvModels.Item> page1 = IptvSearchIndex.loadCategoryPageFromFile(idxFile, "vod", "all", 0, 3);
        assertEquals(3, page1.size());
        assertEquals("1", page1.get(0).id);
        assertEquals("2", page1.get(1).id);
        assertEquals("3", page1.get(2).id);

        List<IptvModels.Item> page2 = IptvSearchIndex.loadCategoryPageFromFile(idxFile, "vod", "all", 3, 3);
        assertEquals(3, page2.size());
        assertEquals("4", page2.get(0).id);
        assertEquals("5", page2.get(1).id);
        assertEquals("6", page2.get(2).id);

        List<IptvModels.Item> page3 = IptvSearchIndex.loadCategoryPageFromFile(idxFile, "vod", "all", 6, 3);
        assertEquals(2, page3.size());
        assertEquals("7", page3.get(0).id);
        assertEquals("8", page3.get(1).id);

        // Beyond-end offset returns empty cleanly
        assertTrue(IptvSearchIndex.loadCategoryPageFromFile(idxFile, "vod", "all", 8, 3).isEmpty());
        assertTrue(IptvSearchIndex.loadCategoryPageFromFile(idxFile, "vod", "all", 999, 10).isEmpty());

        // Negative offset clamps safely to 0
        List<IptvModels.Item> negOffset = IptvSearchIndex.loadCategoryPageFromFile(idxFile, "vod", "all", -5, 2);
        assertEquals(2, negOffset.size());
        assertEquals("1", negOffset.get(0).id);
        assertEquals("2", negOffset.get(1).id);
    }

    @Test
    public void loadCategoryPageFromFilePaginatesSpecificCategoryCleanly() throws Exception {
        File idxFile = writeSampleIndexFile();
        // Category "10" contains item IDs: 1, 3, 5, 7, 8

        List<IptvModels.Item> p1 = IptvSearchIndex.loadCategoryPageFromFile(idxFile, "vod", "10", 0, 2);
        assertEquals(2, p1.size());
        assertEquals("1", p1.get(0).id);
        assertEquals("3", p1.get(1).id);

        List<IptvModels.Item> p2 = IptvSearchIndex.loadCategoryPageFromFile(idxFile, "vod", "10", 2, 2);
        assertEquals(2, p2.size());
        assertEquals("5", p2.get(0).id);
        assertEquals("7", p2.get(1).id);

        List<IptvModels.Item> p3 = IptvSearchIndex.loadCategoryPageFromFile(idxFile, "vod", "10", 4, 2);
        assertEquals(1, p3.size());
        assertEquals("8", p3.get(0).id);

        // Beyond-end for this specific category returns empty cleanly
        assertTrue(IptvSearchIndex.loadCategoryPageFromFile(idxFile, "vod", "10", 5, 2).isEmpty());

        // Limit <= 0 with positive offset returns all remaining items for category
        List<IptvModels.Item> rest = IptvSearchIndex.loadCategoryPageFromFile(idxFile, "vod", "10", 2, 0);
        assertEquals(3, rest.size());
        assertEquals("5", rest.get(0).id);
        assertEquals("7", rest.get(1).id);
        assertEquals("8", rest.get(2).id);

        // Backward-compatible 4-arg loadCategoryFromFile delegates with offset = 0
        List<IptvModels.Item> legacy = IptvSearchIndex.loadCategoryFromFile(idxFile, "vod", "10", 3);
        assertEquals(3, legacy.size());
        assertEquals("1", legacy.get(0).id);
        assertEquals("3", legacy.get(1).id);
        assertEquals("5", legacy.get(2).id);
    }
}
