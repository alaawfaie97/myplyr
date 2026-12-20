package com.myplyr.mobile;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** v7.23.0 — اختبارات استخراج رابط EPG من ترويسة M3U. */
public class IptvM3uMetaTest {

    @Test
    public void extractsSingleXtvUrl() {
        List<String> urls = IptvM3uMeta.extractEpgUrls("#EXTM3U x-tvg-url=\"https://host/guide.xml.gz\"");
        assertEquals(1, urls.size());
        assertEquals("https://host/guide.xml.gz", urls.get(0));
    }

    @Test
    public void extractsUrlTvgAlias() {
        List<String> urls = IptvM3uMeta.extractEpgUrls("#EXTM3U url-tvg=\"http://cdn/a.xml\"");
        assertEquals(1, urls.size());
        assertEquals("http://cdn/a.xml", urls.get(0));
    }

    @Test
    public void splitsCommaSeparatedGuidesAndDeduplicates() {
        String header = "#EXTM3U x-tvg-url=\"https://a/1.xml, https://a/2.xml https://a/1.xml\"";
        List<String> urls = IptvM3uMeta.extractEpgUrls(header);
        assertEquals(2, urls.size());
    }

    @Test
    public void prefersArabicGuideOverAllSources() {
        List<String> urls = Arrays.asList(
                "https://epgshare01.online/epgshare01/epg_ripper_ALL_SOURCES1.xml.gz",
                "https://epgshare01.online/epgshare01/epg_ripper_AL1.xml.gz",
                "https://epgshare01.online/epgshare01/epg_ripper_AR1.xml.gz");
        assertEquals("https://epgshare01.online/epgshare01/epg_ripper_AR1.xml.gz",
                IptvM3uMeta.pickBestEpgUrl(urls));
    }

    @Test
    public void fallsBackToFirstNonAllSourcesGuide() {
        List<String> urls = Arrays.asList(
                "https://epgshare01.online/epgshare01/epg_ripper_ALL_SOURCES1.xml.gz",
                "https://epgshare01.online/epgshare01/epg_ripper_FR1.xml.gz");
        assertEquals("https://epgshare01.online/epgshare01/epg_ripper_FR1.xml.gz",
                IptvM3uMeta.pickBestEpgUrl(urls));
    }

    @Test
    public void usesAllSourcesWhenItIsTheOnlyOne() {
        List<String> urls = Arrays.asList("https://host/epg_ripper_ALL_SOURCES1.xml.gz");
        assertEquals("https://host/epg_ripper_ALL_SOURCES1.xml.gz", IptvM3uMeta.pickBestEpgUrl(urls));
    }

    @Test
    public void detectReturnsEmptyForHeaderWithoutGuide() {
        assertEquals("", IptvM3uMeta.detectEpgUrl("#EXTM3U"));
        assertEquals("", IptvM3uMeta.detectEpgUrl(null));
    }

    @Test
    public void normalizeKeepsOnlyHttpUrls() {
        assertEquals("https://h/x.xml", IptvM3uMeta.normalize("\"https://h/x.xml\","));
        assertEquals("", IptvM3uMeta.normalize("ftp://h/x.xml"));
        assertEquals("", IptvM3uMeta.normalize(""));
        assertEquals("", IptvM3uMeta.normalize(null));
    }

    @Test
    public void isPlaylistHeaderDetectsExtm3u() {
        assertTrue(IptvM3uMeta.isPlaylistHeader("#EXTM3U x-tvg-url=\"https://a/b.xml\""));
        assertTrue(IptvM3uMeta.isPlaylistHeader("\uFEFF#EXTM3U x-tvg-url=\"https://a/b.xml\""));
        assertTrue(IptvM3uMeta.isPlaylistHeader("  #extm3u"));
        assertFalse(IptvM3uMeta.isPlaylistHeader("#EXTINF:-1,name"));
        assertFalse(IptvM3uMeta.isPlaylistHeader(null));
    }

    @Test
    public void extractExtinfAttrHandlesAnyOrderQuotesAndBoundary() {
        String line = "#EXTINF:-1 x-tvg-id=\"wrong.id\" tvg-logo='https://cdn/logo.png' tvg-id=\"AlJazeera.qa\" group-title=\"أخبار\",الجزيرة";
        assertEquals("AlJazeera.qa", IptvM3uMeta.extractExtinfAttr(line, "tvg-id"));
        assertEquals("https://cdn/logo.png", IptvM3uMeta.extractExtinfAttr(line, "tvg-logo"));
        assertEquals("أخبار", IptvM3uMeta.extractExtinfAttr(line, "group-title"));
        assertEquals("", IptvM3uMeta.extractExtinfAttr(line, "tvg-name"));
        assertEquals("", IptvM3uMeta.extractExtinfAttr(null, "tvg-id"));

        String onlyX = "#EXTINF:-1 x-tvg-id=\"wrong.id\",قناة";
        assertEquals("", IptvM3uMeta.extractExtinfAttr(onlyX, "tvg-id"));
    }

    @Test
    public void extractFromGarbageDoesNotThrow() {
        assertTrue(IptvM3uMeta.extractEpgUrls("x-tvg-url=").isEmpty());
        assertTrue(IptvM3uMeta.extractEpgUrls("#EXTM3U url-tvg=\'http://a/b.xml\'").size() == 1);
    }
}
