package com.myplyr.mobile;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import com.myplyr.mobile.i18n.T;

/**
 * Pure-Java helper for grouping watch-history items by series ("وين وصلت؟"),
 * cleaning episode titles, formatting remaining progress, and filtering.
 */
public final class HistoryGroupingHelper {

    public static final class HistoryGroup {
        public final String groupKey;
        public final boolean isSeries;
        public final boolean isLive;
        public final String displayTitle;
        public final JSONObject latestItem;
        public final EpisodeTitleHelper.EpisodeDisplay latestEpisode;
        public final List<JSONObject> episodes;
        public final int watchedCount;
        public final int completedCount;
        public final long lastWatchedTs;
        public final boolean isCompleted;
        public final long pos;
        public final long dur;
        public final int percent;

        public HistoryGroup(String groupKey, boolean isSeries, boolean isLive,
                            String displayTitle, JSONObject latestItem,
                            EpisodeTitleHelper.EpisodeDisplay latestEpisode,
                            List<JSONObject> episodes, int completedCount,
                            long lastWatchedTs, boolean isCompleted,
                            long pos, long dur, int percent) {
            this.groupKey = groupKey;
            this.isSeries = isSeries;
            this.isLive = isLive;
            this.displayTitle = displayTitle != null ? displayTitle : "";
            this.latestItem = latestItem;
            this.latestEpisode = latestEpisode;
            this.episodes = episodes != null ? episodes : Collections.emptyList();
            this.watchedCount = this.episodes.size();
            this.completedCount = completedCount;
            this.lastWatchedTs = lastWatchedTs;
            this.isCompleted = isCompleted;
            this.pos = pos;
            this.dur = dur;
            this.percent = percent;
        }

        public String badgeText() {
            if (isLive) return T.tr("مباشر", "Live");
            if (isSeries && latestEpisode != null) {
                String badge = latestEpisode.arabicBadge();
                if (!badge.isEmpty()) return badge;
                return T.tr("مسلسل", "Series");
            }
            return "";
        }

        public String progressText() {
            if (isLive) return T.tr("بث مباشر", "Live stream");
            if (isCompleted) {
                if (isSeries && latestEpisode != null) {
                    String badge = latestEpisode.arabicBadge();
                    if (!badge.isEmpty()) {
                        return T.tr("✓ خلّصت ", "✓ Finished ") + badge;
                    }
                }
                return T.tr("✓ تمت المشاهدة", "✓ Watched");
            }
            String summary = EpisodeTitleHelper.formatProgressSummary(pos, dur);
            if (!summary.isEmpty()) {
                return T.tr("وصلت ", "Reached ") + summary;
            }
            return "";
        }

        public List<Long> allItemIds() {
            List<Long> ids = new ArrayList<>(episodes.size());
            for (JSONObject o : episodes) {
                if (o == null) continue;
                long id = o.optLong("id", 0L);
                if (id > 0L) ids.add(id);
            }
            return ids;
        }
    }

    private HistoryGroupingHelper() {
    }

    public static List<HistoryGroup> groupByWhereILeftOff(List<JSONObject> items) {
        if (items == null || items.isEmpty()) return Collections.emptyList();

        List<JSONObject> sorted = sortedCopy(items);
        Map<String, List<JSONObject>> buckets = new LinkedHashMap<>();
        Map<String, Boolean> bucketIsSeries = new LinkedHashMap<>();
        Map<String, Boolean> bucketIsLive = new LinkedHashMap<>();
        Map<String, EpisodeTitleHelper.EpisodeDisplay> bucketLatestDisp = new LinkedHashMap<>();
        Map<String, String> bucketTitle = new LinkedHashMap<>();

        int standaloneIdx = 0;
        for (JSONObject item : sorted) {
            if (item == null) continue;
            EpisodeTitleHelper.EpisodeDisplay disp = resolveItem(item);
            String url = item.optString("url", "");
            String type = item.optString("type", "vod");
            boolean isLive = isLiveItem(type, url, disp);
            boolean isSeries = !isLive && disp.isEpisode && !disp.seriesName.isEmpty();

            String key;
            if (isSeries) {
                String norm = SeriesUtil.cleanForMatch(disp.seriesName);
                if (norm.isEmpty()) norm = disp.seriesName.toLowerCase(Locale.ROOT);
                key = "series:" + norm;
            } else {
                key = "item:" + (standaloneIdx++);
            }

            List<JSONObject> list = buckets.get(key);
            if (list == null) {
                list = new ArrayList<>();
                buckets.put(key, list);
                bucketIsSeries.put(key, isSeries);
                bucketIsLive.put(key, isLive);
                bucketLatestDisp.put(key, disp);
                String title = isSeries
                        ? disp.seriesName
                        : (!disp.playerTitle().isEmpty() ? disp.playerTitle() : item.optString("title", T.tr("فيديو", "Video")));
                bucketTitle.put(key, title);
            }
            list.add(item);
        }

        List<HistoryGroup> out = new ArrayList<>(buckets.size());
        for (Map.Entry<String, List<JSONObject>> e : buckets.entrySet()) {
            String key = e.getKey();
            List<JSONObject> eps = e.getValue();
            if (eps.isEmpty()) continue;
            out.add(buildGroup(
                    key,
                    Boolean.TRUE.equals(bucketIsSeries.get(key)),
                    Boolean.TRUE.equals(bucketIsLive.get(key)),
                    bucketTitle.get(key),
                    bucketLatestDisp.get(key),
                    eps
            ));
        }
        return out;
    }

    public static List<HistoryGroup> asFlatList(List<JSONObject> items) {
        if (items == null || items.isEmpty()) return Collections.emptyList();
        List<JSONObject> sorted = sortedCopy(items);
        List<HistoryGroup> out = new ArrayList<>(sorted.size());
        int idx = 0;
        for (JSONObject item : sorted) {
            if (item == null) continue;
            EpisodeTitleHelper.EpisodeDisplay disp = resolveItem(item);
            String url = item.optString("url", "");
            String type = item.optString("type", "vod");
            boolean isLive = isLiveItem(type, url, disp);
            boolean isSeries = !isLive && disp.isEpisode && !disp.seriesName.isEmpty();
            String displayTitle = isSeries
                    ? disp.seriesName
                    : (!disp.playerTitle().isEmpty() ? disp.playerTitle() : item.optString("title", T.tr("فيديو", "Video")));
            out.add(buildGroup(
                    "flat:" + (idx++),
                    isSeries,
                    isLive,
                    displayTitle,
                    disp,
                    Collections.singletonList(item)
            ));
        }
        return out;
    }

    public static List<HistoryGroup> filterByQuery(List<HistoryGroup> groups, String query) {
        if (groups == null || groups.isEmpty()) return Collections.emptyList();
        String normQ = normalizeSearch(query);
        if (normQ.isEmpty()) return groups;

        List<HistoryGroup> out = new ArrayList<>();
        for (HistoryGroup g : groups) {
            if (g == null) continue;
            String hay = normalizeSearch(g.displayTitle)
                    + " " + normalizeSearch(g.badgeText())
                    + " " + normalizeSearch(g.latestEpisode != null ? g.latestEpisode.shortCode() : "")
                    + " " + normalizeSearch(g.latestEpisode != null ? g.latestEpisode.episodeName : "")
                    + " " + normalizeSearch(g.latestItem != null ? g.latestItem.optString("title", "") : "");
            if (hay.contains(normQ)) {
                out.add(g);
            }
        }
        return out;
    }

    public static EpisodeTitleHelper.EpisodeDisplay resolveItem(JSONObject item) {
        if (item == null) {
            return EpisodeTitleHelper.resolve("", null, null, null);
        }
        String rawTitle = item.optString("title", "");
        String url = item.optString("url", "");
        String source = !rawTitle.trim().isEmpty() ? rawTitle : url;
        return EpisodeTitleHelper.resolve(
                source,
                item.optString("series", null),
                item.optString("season", null),
                item.optString("epNum", null)
        );
    }

    public static boolean isItemCompleted(long pos, long dur) {
        return dur > 0L && pos >= (long) (dur * 0.90);
    }

    private static HistoryGroup buildGroup(String key, boolean isSeries, boolean isLive,
                                           String displayTitle,
                                           EpisodeTitleHelper.EpisodeDisplay latestDisp,
                                           List<JSONObject> eps) {
        JSONObject latest = eps.get(0);
        long pos = Math.max(0L, latest.optLong("pos", 0L));
        long dur = Math.max(0L, latest.optLong("dur", 0L));
        long ts = latest.optLong("ts", 0L);
        boolean completed = !isLive && isItemCompleted(pos, dur);
        int pct = dur > 0L ? (int) Math.min(100L, Math.round((pos * 100.0) / dur)) : 0;

        int completedCount = 0;
        for (JSONObject o : eps) {
            if (o != null && isItemCompleted(o.optLong("pos", 0L), o.optLong("dur", 0L))) {
                completedCount++;
            }
        }

        return new HistoryGroup(
                key,
                isSeries,
                isLive,
                displayTitle,
                latest,
                latestDisp,
                eps,
                completedCount,
                ts,
                completed,
                pos,
                dur,
                pct
        );
    }

    private static boolean isLiveItem(String type, String url, EpisodeTitleHelper.EpisodeDisplay disp) {
        if ("live".equalsIgnoreCase(type)) return true;
        if (disp != null && disp.isEpisode) return false;
        return url != null && (url.contains("/live/") || url.endsWith(".m3u8"));
    }

    private static List<JSONObject> sortedCopy(List<JSONObject> items) {
        List<JSONObject> copy = new ArrayList<>(items.size());
        for (JSONObject o : items) {
            if (o != null) copy.add(o);
        }
        Collections.sort(copy, (a, b) -> Long.compare(b.optLong("ts", 0L), a.optLong("ts", 0L)));
        return copy;
    }

    private static String normalizeSearch(String s) {
        if (s == null) return "";
        String t = s.trim().toLowerCase(Locale.ROOT);
        t = t.replaceAll("[\\u064B-\\u065F\\u0670\\u06D6-\\u06ED]", "");
        t = t.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ٱ', 'ا');
        t = t.replace('ى', 'ي').replace('ة', 'ه').replace("ـ", "");
        return t.replaceAll("\\s+", " ");
    }
}
