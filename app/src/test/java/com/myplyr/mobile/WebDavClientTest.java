package com.myplyr.mobile;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

/**
 * Unit tests for WebDavClient PROPFIND XML parsing, entry filtering,
 * Basic Auth header formatting, and sidecar subtitle matching.
 */
public class WebDavClientTest {

    @Test
    public void parsePropfindXmlParsesDirectoriesVideosSubtitlesAndSkipsSelfAnd404Propstats() throws Exception {
        String baseUrl = "https://nas.local/media/Movies/";
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<D:multistatus xmlns:D=\"DAV:\">\n"
                + "  <D:response>\n"
                + "    <D:href>/media/Movies/</D:href>\n"
                + "    <D:propstat>\n"
                + "      <D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop>\n"
                + "      <D:status>HTTP/1.1 200 OK</D:status>\n"
                + "    </D:propstat>\n"
                + "  </D:response>\n"
                + "  <D:response>\n"
                + "    <D:href>/media/Movies/Action%20Films/</D:href>\n"
                + "    <D:propstat>\n"
                + "      <D:prop>\n"
                + "        <D:displayname>Action Films</D:displayname>\n"
                + "        <D:resourcetype><D:collection/></D:resourcetype>\n"
                + "      </D:prop>\n"
                + "      <D:status>HTTP/1.1 200 OK</D:status>\n"
                + "    </D:propstat>\n"
                + "  </D:response>\n"
                + "  <D:response>\n"
                + "    <D:href>/media/Movies/Inception%202010.mkv</D:href>\n"
                + "    <D:propstat>\n"
                + "      <D:prop>\n"
                + "        <D:getcontentlength>4294967296</D:getcontentlength>\n"
                + "        <D:getcontenttype>video/x-matroska</D:getcontenttype>\n"
                + "        <D:resourcetype/>\n"
                + "      </D:prop>\n"
                + "      <D:status>HTTP/1.1 200 OK</D:status>\n"
                + "    </D:propstat>\n"
                + "    <D:propstat>\n"
                + "      <D:prop><D:displayname>WRONG_404_NAME</D:displayname></D:prop>\n"
                + "      <D:status>HTTP/1.1 404 Not Found</D:status>\n"
                + "    </D:propstat>\n"
                + "  </D:response>\n"
                + "  <D:response>\n"
                + "    <D:href>/media/Movies/Inception%202010.ar.srt</D:href>\n"
                + "    <D:propstat>\n"
                + "      <D:prop><D:getcontentlength>51200</D:getcontentlength><D:resourcetype/></D:prop>\n"
                + "      <D:status>HTTP/1.1 200 OK</D:status>\n"
                + "    </D:propstat>\n"
                + "  </D:response>\n"
                + "  <D:response>\n"
                + "    <D:href>/media/Movies/Inception%202010.en.srt</D:href>\n"
                + "    <D:propstat>\n"
                + "      <D:prop><D:getcontentlength>49000</D:getcontentlength><D:resourcetype/></D:prop>\n"
                + "      <D:status>HTTP/1.1 200 OK</D:status>\n"
                + "    </D:propstat>\n"
                + "  </D:response>\n"
                + "  <D:response>\n"
                + "    <D:href>/media/Movies/poster.jpg</D:href>\n"
                + "    <D:propstat>\n"
                + "      <D:prop><D:getcontentlength>12000</D:getcontentlength><D:contenttype>image/jpeg</D:contenttype></D:prop>\n"
                + "      <D:status>HTTP/1.1 200 OK</D:status>\n"
                + "    </D:propstat>\n"
                + "  </D:response>\n"
                + "</D:multistatus>";

        List<WebDavClient.DavEntry> all = WebDavClient.parsePropfindXml(xml, baseUrl);
        // Self directory /media/Movies/ must be excluded -> 5 entries
        assertEquals(5, all.size());

        // Directories sorted first
        WebDavClient.DavEntry dir = all.get(0);
        assertTrue(dir.isDirectory);
        assertEquals("Action Films", dir.name);
        assertEquals("https://nas.local/media/Movies/Action%20Films/", dir.url);

        List<WebDavClient.DavEntry> mediaOnly = WebDavClient.filterEntries(all, false);
        assertEquals(2, mediaOnly.size()); // dir + mkv (excludes subtitles & poster.jpg)
        WebDavClient.DavEntry video = mediaOnly.get(1);
        assertEquals("Inception 2010.mkv", video.name);
        assertTrue(video.isVideo());
        assertEquals(4294967296L, video.size);

        // Sidecar subtitle matcher prefers .ar.srt over .en.srt
        WebDavClient.DavEntry matchedSub = WebDavClient.findMatchingSubtitle(video, all);
        assertNotNull(matchedSub);
        assertEquals("Inception 2010.ar.srt", matchedSub.name);
        assertEquals("application/x-subrip", matchedSub.getSubtitleMimeType());
    }

    @Test
    public void buildAuthHeaderAndNormalizeUrlHandleEdgeCases() throws Exception {
        assertNull(WebDavClient.buildAuthHeader(null, null));
        assertNull(WebDavClient.buildAuthHeader("", ""));

        String header = WebDavClient.buildAuthHeader("admin", "pass123");
        assertNotNull(header);
        assertTrue(header.startsWith("Basic "));

        assertEquals("https://dav.host/files/", WebDavClient.normalizeDirectoryUrl("  https://dav.host/files "));
        assertEquals("https://dav.host/files/", WebDavClient.normalizeDirectoryUrl("https://dav.host/files/"));
        assertTrue(WebDavClient.parsePropfindXml("   ", "https://dav.host/").isEmpty());
    }
}
