package com.myplyr.mobile;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Pure JVM unit tests for {@link StremioSubtitleSheet} pure helper logic:
 * - Language counting & default chip selection (Arabic -> All fallback, English preference)
 * - Stable per-language numbering (#1, #2, ...) across Arabic / English / All filters
 * - Active state matching across Off, Embedded ExoPlayer tracks, and Stremio external URLs
 * - Fallback title, source pill, format/label detail formatting, and saved display name
 * - Per-media session cache key computation
 */
public class StremioSubtitleSheetTest {

    private static StremioModels.StremioSubtitle makeSub(String id,
                                                         String url,
                                                         String lang,
                                                         String addonId,
                                                         String addonName,
                                                         String label,
                                                         boolean inline) {
        return new StremioModels.StremioSubtitle(id, url, lang, addonId, addonName, label, inline);
    }

    @Test
    public void countByLanguageAndDefaultFilterPrioritizeArabicWithAllFallback() {
        List<StremioModels.StremioSubtitle> mixed = Arrays.asList(
                makeSub("1", "https://subs.example/ar1.srt", "ara", "os3", "OpenSubtitles v3", "", false),
                makeSub("2", "https://subs.example/ar2.srt", "ar-SA", "subdl", "SubDL", "", false),
                makeSub("3", "https://subs.example/en1.srt", "eng", "os3", "OpenSubtitles v3", "", false),
                makeSub("4", "https://subs.example/fr1.srt", "fra", "os3", "OpenSubtitles v3", "", false),
                makeSub("bad", "", "ara", "os3", "OpenSubtitles v3", "", false) // empty URL ignored
        );

        StremioSubtitleSheet.LanguageCounts counts = StremioSubtitleSheet.countByLanguage(mixed);
        assertEquals(2, counts.arabicCount);
        assertEquals(1, counts.englishCount);
        assertEquals(4, counts.totalCount);

        assertEquals(StremioSubtitleSheet.FILTER_AR,
                StremioSubtitleSheet.chooseDefaultFilter(mixed, "ar"));
        assertEquals(StremioSubtitleSheet.FILTER_AR,
                StremioSubtitleSheet.chooseDefaultFilter(mixed, null));
        assertEquals(StremioSubtitleSheet.FILTER_EN,
                StremioSubtitleSheet.chooseDefaultFilter(mixed, "en"));
        assertEquals(StremioSubtitleSheet.FILTER_ALL,
                StremioSubtitleSheet.chooseDefaultFilter(mixed, "all"));

        // When no Arabic subtitles exist, default falls back to All
        List<StremioModels.StremioSubtitle> noArabic = Arrays.asList(
                makeSub("3", "https://subs.example/en1.srt", "eng", "os3", "OpenSubtitles v3", "", false),
                makeSub("4", "https://subs.example/tr1.srt", "tur", "os3", "OpenSubtitles v3", "", false)
        );
        assertEquals(StremioSubtitleSheet.FILTER_ALL,
                StremioSubtitleSheet.chooseDefaultFilter(noArabic, "ar"));
        assertEquals(StremioSubtitleSheet.FILTER_EN,
                StremioSubtitleSheet.chooseDefaultFilter(noArabic, "en"));

        // Empty list safely falls back to All
        StremioSubtitleSheet.LanguageCounts emptyCounts = StremioSubtitleSheet.countByLanguage(Collections.emptyList());
        assertEquals(0, emptyCounts.totalCount);
        assertEquals(StremioSubtitleSheet.FILTER_ALL,
                StremioSubtitleSheet.chooseDefaultFilter(Collections.emptyList(), "ar"));
    }

    @Test
    public void filterAndNumberSubtitlesAssignsStablePerLanguageRanks() {
        List<StremioModels.StremioSubtitle> subs = Arrays.asList(
                makeSub("a1", "https://subs.example/ar1.srt", "ara", "os3", "OpenSubtitles v3", "", false),
                makeSub("a2", "https://subs.example/ar2.srt", "ar", "ospro", "OpenSubtitles Pro", "", false),
                makeSub("e1", "https://subs.example/en1.srt", "eng", "os3", "OpenSubtitles v3", "", false),
                makeSub("e2", "https://subs.example/en2.srt", "en-US", "os3", "OpenSubtitles v3", "", false),
                makeSub("f1", "https://subs.example/fr1.srt", "fre", "os3", "OpenSubtitles v3", "", false)
        );

        List<StremioSubtitleSheet.NumberedSubtitle> arOnly =
                StremioSubtitleSheet.filterAndNumberSubtitles(subs, StremioSubtitleSheet.FILTER_AR);
        assertEquals(2, arOnly.size());
        assertEquals("#1", arOnly.get(0).badgeText());
        assertEquals("a1", arOnly.get(0).subtitle.id);
        assertEquals("#2", arOnly.get(1).badgeText());
        assertEquals("a2", arOnly.get(1).subtitle.id);

        List<StremioSubtitleSheet.NumberedSubtitle> enOnly =
                StremioSubtitleSheet.filterAndNumberSubtitles(subs, StremioSubtitleSheet.FILTER_EN);
        assertEquals(2, enOnly.size());
        assertEquals("#1", enOnly.get(0).badgeText());
        assertEquals("e1", enOnly.get(0).subtitle.id);
        assertEquals("#2", enOnly.get(1).badgeText());
        assertEquals("e2", enOnly.get(1).subtitle.id);

        // In "All" view, each language keeps its own #1, #2 numbering consistently
        List<StremioSubtitleSheet.NumberedSubtitle> all =
                StremioSubtitleSheet.filterAndNumberSubtitles(subs, StremioSubtitleSheet.FILTER_ALL);
        assertEquals(5, all.size());
        assertEquals("#1", all.get(0).badgeText()); // ar #1
        assertEquals("#2", all.get(1).badgeText()); // ar #2
        assertEquals("#1", all.get(2).badgeText()); // en #1
        assertEquals("#2", all.get(3).badgeText()); // en #2
        assertEquals("#1", all.get(4).badgeText()); // fr #1
    }

    @Test
    public void activeTrackMatchingDistinguishesOffEmbeddedAndStremioExternal() {
        StremioModels.StremioSubtitle stremioAr1 =
                makeSub("a1", "https://subs.example/ar1.srt", "ara", "os3", "OpenSubtitles v3", "", false);
        StremioModels.StremioSubtitle stremioAr2 =
                makeSub("a2", "https://subs.example/ar2.srt", "ara", "os3", "OpenSubtitles v3", "", false);

        StremioSubtitleSheet.EmbeddedTrackItem embAr =
                new StremioSubtitleSheet.EmbeddedTrackItem(0, 0, 0, "عربي (SubRip)", "ara", true, false, null);
        StremioSubtitleSheet.EmbeddedTrackItem embEn =
                new StremioSubtitleSheet.EmbeddedTrackItem(0, 1, 1, "إنجليزي (SubRip)", "eng", false, false, null);

        // Case 1: Embedded Arabic track active (no external Stremio subtitle)
        assertTrue(StremioSubtitleSheet.isEmbeddedTrackActive(embAr, false, false));
        assertFalse(StremioSubtitleSheet.isEmbeddedTrackActive(embEn, false, false));
        assertFalse(StremioSubtitleSheet.isStremioSubtitleActive(stremioAr1, stremioAr1.url, false, false));
        assertFalse(StremioSubtitleSheet.isOffActive(false, false, true, false));

        // Case 2: Switched to Stremio subtitle #1 (external selected)
        assertTrue(StremioSubtitleSheet.isStremioSubtitleActive(
                stremioAr1, "  https://subs.example/ar1.srt  ", false, true));
        assertFalse(StremioSubtitleSheet.isStremioSubtitleActive(
                stremioAr2, stremioAr1.url, false, true));
        assertFalse(StremioSubtitleSheet.isEmbeddedTrackActive(embAr, false, true));
        assertFalse(StremioSubtitleSheet.isOffActive(false, false, false, true));
        assertTrue(StremioSubtitleSheet.matchesAnyStremioSubtitle(
                Arrays.asList(stremioAr1, stremioAr2), stremioAr1.url));
        assertFalse(StremioSubtitleSheet.matchesAnyStremioSubtitle(
                Arrays.asList(stremioAr1, stremioAr2), "https://other.example/x.srt"));

        // Case 3: Subtitles disabled (Off)
        assertTrue(StremioSubtitleSheet.isOffActive(true, false, false, false));
        assertFalse(StremioSubtitleSheet.isStremioSubtitleActive(stremioAr1, stremioAr1.url, true, true));
        assertFalse(StremioSubtitleSheet.isEmbeddedTrackActive(embAr, true, false));

        // Case 4: Live AI translation active -> Off is NOT active
        assertFalse(StremioSubtitleSheet.isOffActive(true, true, false, false));
    }

    @Test
    public void fallbackLabelsSourcePillsAndDetailFormattingAreClean() {
        StremioModels.StremioSubtitle addonSub = makeSub(
                "1", "https://subs.example/Breaking.Bad.S01E01.srt?dl=1", "ara",
                "org.stremio.opensubtitlesv3", "OpenSubtitles v3", "Breaking.Bad.S01E01.WEB-DL", false
        );
        assertEquals("العربية", StremioSubtitleSheet.formatSubtitleTitle(addonSub));
        assertEquals("OpenSubtitles v3", StremioSubtitleSheet.formatSubtitleSourcePill(addonSub, "مرفق بالبث"));
        assertEquals("SRT · Breaking.Bad.S01E01.WEB-DL", StremioSubtitleSheet.formatSubtitleDetail(addonSub));
        assertEquals("العربية #1 · OpenSubtitles v3",
                StremioSubtitleSheet.formatSavedDisplayName(addonSub, 1, "مرفق بالبث"));

        // Inline stream subtitle with empty addonName and redundant language label
        StremioModels.StremioSubtitle inlineSub = makeSub(
                "2", "https://cdn.example/track.vtt#frag", "eng", "", "", "English", true
        );
        assertEquals("الإنجليزية", StremioSubtitleSheet.formatSubtitleTitle(inlineSub));
        assertEquals("مرفق بالبث", StremioSubtitleSheet.formatSubtitleSourcePill(inlineSub, "مرفق بالبث"));
        assertEquals("VTT", StremioSubtitleSheet.formatSubtitleDetail(inlineSub));

        // Unknown language falls back to label, and ASS format detected without duplicating "ASS"
        StremioModels.StremioSubtitle unknownLangAss = makeSub(
                "3", "https://cdn.example/anime.ass", "", "com.subsource", "", "Fansub ASS", false
        );
        assertEquals("Fansub ASS", StremioSubtitleSheet.formatSubtitleTitle(unknownLangAss));
        assertEquals("com.subsource", StremioSubtitleSheet.formatSubtitleSourcePill(unknownLangAss, "مرفق بالبث"));
        assertEquals("Fansub ASS", StremioSubtitleSheet.formatSubtitleDetail(unknownLangAss));

        // Completely empty language & label -> fallback "ترجمة" and "Stremio"
        StremioModels.StremioSubtitle bare = makeSub("4", "https://cdn.example/sub", "", "", "", "", false);
        assertEquals("ترجمة", StremioSubtitleSheet.formatSubtitleTitle(bare));
        assertEquals("Stremio", StremioSubtitleSheet.formatSubtitleSourcePill(bare, "مرفق بالبث"));
        assertEquals("", StremioSubtitleSheet.formatSubtitleDetail(bare));
    }

    @Test
    public void sessionCacheKeyAndChipLabelFormattingAreDeterministic() {
        // Stremio ID takes top priority (case-normalized)
        assertEquals("stremio:tt0903747:1:1",
                StremioSubtitleSheet.computeSessionCacheKey("TT0903747:1:1", "http://127.0.0.1:45123/v.mkv", "Breaking Bad", 1, 1));

        // IPTV / Local episode uses normalized series + S/E so mirror URL changes keep cache hit
        assertEquals("ep:breaking bad:s1e5",
                StremioSubtitleSheet.computeSessionCacheKey(null, "http://mirror1/ep5.mp4", "  Breaking   Bad ", 1, 5));

        // Movie / direct URL without S/E falls back to media URL
        assertEquals("url:https://cdn.example/interstellar.mkv",
                StremioSubtitleSheet.computeSessionCacheKey("", "https://cdn.example/interstellar.mkv", "Interstellar", 0, 0));

        // Title-only fallback when URL is empty
        assertEquals("title:inception",
                StremioSubtitleSheet.computeSessionCacheKey(null, "", "Inception", 0, 0));

        assertEquals("", StremioSubtitleSheet.computeSessionCacheKey(null, null, null, 0, 0));

        assertEquals("العربية (14)", StremioSubtitleSheet.formatChipLabel("العربية", 14));
        assertEquals("العربية", StremioSubtitleSheet.formatChipLabel("العربية", 0));
    }
}
