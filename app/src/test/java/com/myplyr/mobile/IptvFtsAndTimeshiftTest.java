package com.myplyr.mobile;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Unit tests for FTS5 text normalization, search fallback filtering,
 * catch-up model flags, and Xtream timeshift URL construction.
 */
public class IptvFtsAndTimeshiftTest {

    @Test
    public void normalizeTextStripsArabicDiacriticsAndUnifiesLetters() {
        assertEquals("", IptvFtsStore.normalizeText(null));
        assertEquals("", IptvFtsStore.normalizeText("   "));
        // Strips tashkeel + tatweel and unifies alef forms (أ إ آ -> ا), ى/ئ -> ي, ة -> ه, ؤ -> و
        assertEquals("المساء الجديده", IptvFtsStore.normalizeText("  المَسَــاءُ الْجَدِيدَة  "));
        assertEquals("اكشن ومغامره", IptvFtsStore.normalizeText("أكْشِن ومُغَامَرَة"));
        assertEquals("إبراهيم".replace('إ', 'ا'), IptvFtsStore.normalizeText("إبراهيم"));
        assertEquals("اخر ليله", IptvFtsStore.normalizeText("آخر ليلة"));
        assertEquals("مويد", IptvFtsStore.normalizeText("مؤيّد"));
        assertEquals("شاي", IptvFtsStore.normalizeText("شاى"));
        assertEquals("hbo max 4k", IptvFtsStore.normalizeText("  HBO Max 4K "));
    }

    @Test
    public void itemHasCatchUpRequiresBothFlagAndPositiveDuration() {
        IptvModels.Item disabled = new IptvModels.Item(
                "1", "beIN 1", "", "ts", "live", "http://x/1.ts", "10", 1);
        assertFalse(disabled.hasCatchUp());

        disabled.tvArchive = 1;
        disabled.tvArchiveDuration = 0;
        assertFalse(disabled.hasCatchUp());

        disabled.tvArchive = 0;
        disabled.tvArchiveDuration = 7;
        assertFalse(disabled.hasCatchUp());

        disabled.tvArchive = 1;
        disabled.tvArchiveDuration = 7;
        assertTrue(disabled.hasCatchUp());
    }

    @Test
    public void buildTimeshiftUrlFormatsUtcTimestampAndExtensionCorrectly() {
        // 2026-03-15T18:05:00Z = 1773597900000L
        long startMs = 1773597900000L;
        String url = IptvApiClient.buildTimeshiftUrl(
                "https://tv.example.com:8443/",
                "alice",
                "s3cr3t",
                "4567",
                startMs,
                90
        );
        assertEquals(
                "https://tv.example.com:8443/timeshift/alice/s3cr3t/90/2026-03-15:18-05/4567.ts",
                url
        );
    }

    @Test
    public void buildTimeshiftUrlSupportsEndMillisAndHlsExtension() {
        long startMs = 1773597900000L; // 2026-03-15 18:05 UTC
        long endMs = startMs + (45L * 60_000L) + 1_000L; // rounds up to 46 minutes
        String hlsUrl = IptvApiClient.buildTimeshiftUrl(
                "tv.example.com",
                "bob",
                "pw",
                "99",
                startMs,
                endMs,
                ".m3u8"
        );
        assertEquals(
                "http://tv.example.com/timeshift/bob/pw/46/2026-03-15:18-05/99.m3u8",
                hlsUrl
        );

        String hlsAliasUrl = IptvApiClient.buildTimeshiftUrl(
                "http://tv.example.com",
                "bob",
                "pw",
                "99",
                startMs,
                30,
                "HLS"
        );
        assertEquals(
                "http://tv.example.com/timeshift/bob/pw/30/2026-03-15:18-05/99.m3u8",
                hlsAliasUrl
        );
    }

    @Test
    public void buildTimeshiftUrlRejectsInvalidInputs() {
        assertNull(IptvApiClient.buildTimeshiftUrl(null, "u", "p", "1", 1000L, 10));
        assertNull(IptvApiClient.buildTimeshiftUrl("http://x", "u", "p", "", 1000L, 10));
        assertNull(IptvApiClient.buildTimeshiftUrl("http://x", "u", "p", "1", 0L, 10));
        assertNull(IptvApiClient.buildTimeshiftUrl("http://x", "u", "p", "1", 5000L, 4000L, "ts"));
    }

    @Test
    public void searchIndexFilterMatchesArabicAndEnglishAndRanksPrefixesFirst() {
        IptvModels.Item a = new IptvModels.Item("1", "أخبار العربية", "", "ts", "live", "http://x/1", "1", 1);
        IptvModels.Item b = new IptvModels.Item("2", "قناة الأخبار الأولى", "", "ts", "live", "http://x/2", "1", 2);
        IptvModels.Item c = new IptvModels.Item("3", "MBC Action HD", "", "ts", "live", "http://x/3", "1", 3);

        List<IptvModels.Item> pool = Arrays.asList(b, a, c);

        List<IptvModels.Item> arHits = IptvSearchIndex.filter(pool, "اخبار");
        assertEquals(2, arHits.size());
        assertEquals("1", arHits.get(0).id); // prefix match ranks before mid-string match
        assertEquals("2", arHits.get(1).id);

        List<IptvModels.Item> enHits = IptvSearchIndex.filter(pool, "mbc action");
        assertEquals(1, enHits.size());
        assertEquals("3", enHits.get(0).id);

        assertTrue(IptvSearchIndex.filter(Collections.emptyList(), "test").isEmpty());
        assertTrue(IptvSearchIndex.filter(pool, "   ").isEmpty());
    }
}
