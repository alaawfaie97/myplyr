package com.myplyr.mobile;

import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** v7.23.1 — اختبارات كتالوج أفلام ومسلسلات أرشيف الإنترنت. */
public class ArchiveVodTest {

    @Test
    public void buildSearchUrlEncodesQueryAndPage() {
        String url = ArchiveVod.buildSearchUrl("title:(مسلسل) AND mediatype:movies", 3);
        assertTrue(url.startsWith("https://archive.org/advancedsearch.php?q="));
        assertTrue(url.contains("&page=3"));
        assertTrue(url.contains("&rows=" + ArchiveVod.PAGE_SIZE));
        assertTrue(url.contains("output=json"));
        // العربية مُرمّزة لا خام
        assertFalse(url.contains("مسلسل"));

        String fallback = ArchiveVod.buildSearchUrl("   ", 1);
        assertTrue(fallback.contains("q=mediatype%3Amovies"));

        String titled = ArchiveVod.buildSearchUrl("title:(مسلسل)", 1, ArchiveVod.SORT_TITLE);
        assertTrue(titled.contains("sort%5B%5D=titleSorter+asc"));
    }

    @Test
    public void parseSearchHandlesArrayAndScalarFields() throws Exception {
        JSONObject doc1 = new JSONObject()
                .put("identifier", "ep1")
                .put("title", new org.json.JSONArray().put("مسلسل باب الحارة - الحلقة 1"))
                .put("year", "2006")
                .put("description", new org.json.JSONArray().put("وصف   طويل    بمسافات"))
                .put("mediatype", "movies");
        JSONObject doc2 = new JSONObject()
                .put("identifier", "ep2")
                .put("title", "Green Acres")
                .put("mediatype", "movies");
        JSONObject docBroken = new JSONObject().put("title", "بلا معرّف");
        JSONObject root = new JSONObject().put("response",
                new JSONObject().put("numFound", 2)
                        .put("docs", new org.json.JSONArray().put(doc1).put(doc2).put(docBroken)));

        List<ArchiveVod.Item> items = ArchiveVod.parseSearch(root.toString());
        assertEquals(2, items.size());
        assertEquals("ep1", items.get(0).id);
        assertEquals("مسلسل باب الحارة - الحلقة 1", items.get(0).title);
        assertEquals("2006", items.get(0).subtitle());
        assertEquals("وصف طويل بمسافات", items.get(0).description);
        assertEquals("https://archive.org/services/img/ep1", items.get(0).poster);
        assertEquals("ep2", items.get(1).id);
    }

    @Test
    public void parseSearchToleratesGarbage() {
        assertTrue(ArchiveVod.parseSearch(null).isEmpty());
        assertTrue(ArchiveVod.parseSearch("").isEmpty());
        assertTrue(ArchiveVod.parseSearch("not json").isEmpty());
        assertTrue(ArchiveVod.parseSearch("{\"response\":{}}").isEmpty());
        assertTrue(ArchiveVod.parseSearch("{\"response\":{\"docs\":[]}}").isEmpty());
    }

    @Test
    public void pickPlayableFilePrefersH264Mp4AndKeepsArabicName() throws Exception {
        JSONObject meta = new JSONObject().put("identifier", "nmjuvc").put("dir", "/99/items/nmjuvc");
        org.json.JSONArray files = new org.json.JSONArray()
                .put(new JSONObject().put("name", "thumb.jpg").put("format", "Thumbnail").put("size", "9000"))
                .put(new JSONObject().put("name", "movie.mkv").put("format", "Matroska").put("size", "999999999"))
                .put(new JSONObject().put("name", "نسخة.mp4").put("format", "h.264").put("size", "28820387"))
                .put(new JSONObject().put("name", "small.mp4").put("format", "MPEG4").put("size", "1000"));
        meta.put("files", files);

        String url = ArchiveVod.pickPlayableFile(meta.toString());
        assertEquals("https://archive.org/download/nmjuvc/%D9%86%D8%B3%D8%AE%D8%A9.mp4", url);
    }

    @Test
    public void pickPlayableFileFallsBackToBiggestSameScore() throws Exception {
        JSONObject meta = new JSONObject().put("identifier", "x1");
        org.json.JSONArray files = new org.json.JSONArray()
                .put(new JSONObject().put("name", "a.mp4").put("format", "h.264").put("size", "100"))
                .put(new JSONObject().put("name", "b.mp4").put("format", "h.264").put("size", "5000"));
        meta.put("files", files);
        assertTrue(ArchiveVod.pickPlayableFile(meta.toString()).endsWith("/b.mp4"));
    }

    @Test
    public void pickPlayableFileReturnsEmptyWithoutVideos() throws Exception {
        JSONObject meta = new JSONObject().put("identifier", "x2");
        meta.put("files", new org.json.JSONArray()
                .put(new JSONObject().put("name", "cover.png").put("format", "PNG"))
                .put(new JSONObject().put("name", "text.txt").put("format", "Text")));
        assertEquals("", ArchiveVod.pickPlayableFile(meta.toString()));
        assertEquals("", ArchiveVod.pickPlayableFile(null));
        assertEquals("", ArchiveVod.pickPlayableFile("{}"));
    }

    @Test
    public void presetsAreUniqueAndSeriesFirst() {
        List<ArchiveVod.Preset> presets = ArchiveVod.presets();
        assertFalse(presets.isEmpty());
        assertEquals("series_ar", presets.get(0).id);
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (ArchiveVod.Preset p : presets) {
            assertTrue("duplicate id " + p.id, ids.add(p.id));
            assertFalse(p.label.isEmpty());
            assertFalse(p.query.isEmpty());
        }
    }

    @Test
    public void itemSubtitleFallsBackToMediaType() {
        ArchiveVod.Item item = new ArchiveVod.Item();
        item.mediatype = "movies";
        assertEquals("فيلم", item.subtitle());
        item.mediatype = "etree";
        assertEquals("صوت", item.subtitle());
        item.mediatype = "";
        assertEquals("", item.subtitle());
    }
}
