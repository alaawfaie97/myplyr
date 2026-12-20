package com.myplyr.mobile;

import android.content.Context;

import com.myplyr.mobile.e2e.harness.MockContextFactory;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** v7.23.0 — اختبارات كتالوج المصادر المجانية والفلترة والإضافة. */
public class FreeSourcesTest {

    private Context ctx;

    @Before
    public void setUp() {
        MockContextFactory.reset();
        ctx = MockContextFactory.createMockContext();
    }

    @After
    public void tearDown() {
        MockContextFactory.reset();
    }

    private static String catalog(String... pairs) {
        StringBuilder sb = new StringBuilder("{\"version\":1,\"sources\":[");
        for (int i = 0; i < pairs.length; i += 4) {
            if (i > 0) sb.append(',');
            sb.append("{\"id\":\"").append(pairs[i])
              .append("\",\"name\":\"").append(pairs[i + 1])
              .append("\",\"url\":\"").append(pairs[i + 2])
              .append("\",\"epg\":\"").append(pairs[i + 3])
              .append("\",\"arabic\":true}");
        }
        return sb.append("]}").toString();
    }

    @Test
    public void parsesValidSourcesAndSkipsBrokenOnes() throws Exception {
        String raw = catalog(
                "a", "الأولى", "https://h/a.m3u", "https://h/a.xml",
                "b", "بلا رابط", "", "https://h/b.xml",
                "c", "الثالثة", "https://h/c.m3u", "not-a-url");
        List<FreeSources.Source> out = new ArrayList<>();
        FreeSources.parseCatalog(raw, new JSONObject(), out);

        assertEquals(2, out.size());
        assertEquals("a", out.get(0).id);
        assertEquals("https://h/a.m3u", out.get(0).url);
        assertEquals("https://h/a.xml", out.get(0).epg);
        // رابط EPG غير الصالح يُسقط بلا إسقاط المصدر
        assertEquals("", out.get(1).epg);
        assertTrue(out.get(0).arabic);
    }

    @Test
    public void parseToleratesGarbage() {
        List<FreeSources.Source> out = new ArrayList<>();
        FreeSources.parseCatalog("not json", new JSONObject(), out);
        assertTrue(out.isEmpty());
        FreeSources.parseCatalog(null, new JSONObject(), out);
        assertTrue(out.isEmpty());
        FreeSources.parseCatalog("{\"sources\":[]}", new JSONObject(), out);
        assertTrue(out.isEmpty());
    }

    @Test
    public void appliesStoredStatsToMatchingId() throws Exception {
        JSONObject stats = new JSONObject("{\"a\":{\"channels\":120,\"ratio\":0.8,\"at\":123}}");
        List<FreeSources.Source> out = new ArrayList<>();
        FreeSources.parseCatalog(catalog("a", "الأولى", "https://h/a.m3u", ""), stats, out);

        assertEquals(1, out.size());
        assertEquals(120, out.get(0).channels);
        assertEquals(80, out.get(0).okPercent());
        assertTrue(out.get(0).isHealthy());
        assertTrue(out.get(0).isChecked());
    }

    @Test
    public void unhealthyAndUncheckedSemantics() {
        FreeSources.Source unchecked = new FreeSources.Source();
        assertFalse(unchecked.isChecked());
        assertFalse(unchecked.isHealthy());
        assertEquals(-1, unchecked.okPercent());

        FreeSources.Source weak = new FreeSources.Source();
        weak.ratio = 0.2f;
        assertTrue(weak.isChecked());
        assertFalse(weak.isHealthy());

        FreeSources.Source strong = new FreeSources.Source();
        strong.ratio = FreeSources.MIN_HEALTHY_RATIO;
        assertTrue(strong.isHealthy());
    }

    @Test
    public void filterHealthyKeepsUncheckedAndDropsWeak() {
        FreeSources.Source good = new FreeSources.Source();
        good.ratio = 0.9f;
        FreeSources.Source bad = new FreeSources.Source();
        bad.ratio = 0.1f;
        FreeSources.Source unknown = new FreeSources.Source();
        List<FreeSources.Source> all = new ArrayList<>();
        all.add(good);
        all.add(bad);
        all.add(unknown);

        List<FreeSources.Source> filtered = FreeSources.filterHealthy(all, true);
        assertEquals(2, filtered.size());
        assertTrue(filtered.contains(good));
        assertTrue(filtered.contains(unknown));
        assertFalse(filtered.contains(bad));

        assertEquals(3, FreeSources.filterHealthy(all, false).size());
    }

    @Test
    public void addsM3uSubscriptionWithEpgAndRejectsDuplicates() {
        FreeSources.Source s = new FreeSources.Source();
        s.id = "ar";
        s.name = "قائمة عربية";
        s.url = "https://h/ar.m3u";
        s.epg = "https://h/ar.xml";

        long id = FreeSources.add(ctx, s, null);
        assertTrue(id > 0L);

        IptvStore store = new IptvStore(ctx);
        JSONObject sub = store.get(id);
        assertEquals(IptvStore.TYPE_M3U, sub.optString("type"));
        assertEquals("https://h/ar.xml", IptvStore.getEpgUrl(sub));
        assertEquals("قائمة عربية", sub.optString("name"));

        // نفس الرابط ثانية (ولو بمسافات) لا يتكرر
        s.url = "  https://h/ar.m3u  ";
        assertEquals(-2L, FreeSources.add(ctx, s, null));
        assertTrue(FreeSources.isIncluded(ctx, "https://h/ar.m3u"));
    }

    @Test
    public void addRejectsEmptySource() {
        assertEquals(-1L, FreeSources.add(ctx, null, null));
        FreeSources.Source empty = new FreeSources.Source();
        assertEquals(-1L, FreeSources.add(ctx, empty, null));
    }

    @Test
    public void isAlivePayloadAcceptsMediaAndRejectsErrorText() {
        byte[] m3u = "#EXTM3U\n#EXT-X-VERSION:3\n".getBytes(StandardCharsets.UTF_8);
        assertTrue(FreeSources.isAlivePayload("text/plain", m3u, m3u.length));

        byte[] ts = new byte[188];
        ts[0] = 0x47;
        assertTrue(FreeSources.isAlivePayload("application/binary", ts, ts.length));

        byte[] mp4 = new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};
        assertTrue(FreeSources.isAlivePayload(null, mp4, mp4.length));

        assertTrue(FreeSources.isAlivePayload("application/vnd.apple.mpegurl", null, 0));
        assertTrue(FreeSources.isAlivePayload("video/mp2t", null, 0));

        byte[] longErr = "Access denied or stream offline for this region right now!".getBytes(StandardCharsets.UTF_8);
        assertFalse(FreeSources.isAlivePayload("text/html", m3u, m3u.length));
        assertFalse(FreeSources.isAlivePayload("application/json", longErr, longErr.length));
        assertFalse(FreeSources.isAlivePayload("text/plain", longErr, longErr.length));
    }

    @Test
    public void includedNormalizedUrlsIncludesOnlyM3uLowercase() {
        IptvStore store = new IptvStore(ctx);
        store.addXtream("Xtream", "http://xtream.local:8080", "u", "p");
        store.addM3u("Free", "HTTPS://Host.Example/List.m3u");

        Set<String> urls = FreeSources.includedNormalizedUrls(ctx);
        assertEquals(1, urls.size());
        assertTrue(urls.contains("https://host.example/list.m3u"));
        assertFalse(FreeSources.isIncluded(ctx, "http://xtream.local:8080"));
        assertTrue(FreeSources.isIncluded(ctx, "https://host.example/list.m3u"));
    }
}
