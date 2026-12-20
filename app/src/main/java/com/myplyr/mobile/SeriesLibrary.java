package com.myplyr.mobile;

import android.content.Context;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import com.myplyr.mobile.i18n.T;

/**
 * مكتبة «مسلسلاتي» (v7.7) — تجميع المسلسلات من البيانات الموجودة أصلاً:
 *   • LinkStore  (الروابط المحفوظة: name/url/pos/dur/ts)
 *   • HistoryStore (سجل المشاهدة: title/url/pos/dur/ts)
 *   • SyncManager (خريطة «شوهد» المتزامنة مع الكمبيوتر: series|ep)
 *   • SeriesPrefs (تعليمات يدوية: مكتمل / حلقة مشاهدة / قائمة النية)
 *
 * لا يكتب في أي من المخازن القديمة — قراءة فقط — فالنسخ الاحتياطي والمزامنة ما ينكسران.
 */
public class SeriesLibrary {

    public static final int STATUS_NOT_STARTED = 0;
    public static final int STATUS_IN_PROGRESS = 1;
    public static final int STATUS_COMPLETED = 2;

    // ---------------------------------------------------------------- Episode

    public static class Episode {
        public final String name;
        public final String url;
        public final int season;
        public final int episode;
        public long pos;
        public long dur;
        public long ts;
        public long linkId = -1;
        public boolean watched;
        public boolean manualWatched;
        public boolean fromLinks;      // جاء من روابط/سجل (موسمه موثوق) — يستخدم في المطابقة المرنة
        public boolean seededWatched;   // حلقة من القائمة الأولية (بلا رابط)
        public boolean unwatchedOverride; // إلغاء يدوي — يتقدم على «شوهد» من المزامنة

        Episode(String name, String url, int season, int episode, long pos, long dur, long ts) {
            this.name = name != null ? name : "";
            this.url = url != null ? url : "";
            this.season = season;
            this.episode = episode;
            this.pos = pos;
            this.dur = dur;
            this.ts = ts;
        }

        /** "S02E05" أو "الحلقة 5" أو اسم الملف كاملاً. */
        public String label() {
            if (season > 0 && episode > 0) {
                return String.format(Locale.US, "S%02dE%02d", season, episode);
            }
            if (episode > 0) {
                return T.tr("الحلقة ", "Episode ") + episode;
            }
            return name;
        }

        public int percent() {
            if (dur > 0) {
                int p = (int) Math.round(pos * 100.0 / dur);
                if (p < 0) p = 0;
                if (p > 100) p = 100;
                return p;
            }
            return pos > 0 ? 1 : 0;
        }

        public boolean hasProgress() {
            return pos > 0 && !watched;
        }
    }

    // ----------------------------------------------------------------- Series

    public static class Series {
        public final String key;
        public String title;
        public final List<Episode> episodes = new ArrayList<>();
        public int watchedCount;
        public long lastWatchedTs;
        public long watchedMillis;
        public Episode nextEpisode;
        public Episode lastEpisode;
        public int status = STATUS_NOT_STARTED;
        public boolean completedManual;
        public boolean inWatchlist;
        public String kind = "series";      // series | anime
        public boolean totalUnknown;        // عدد الحلقات غير معروف (قائمة أولية/يدوية)
        public boolean forceInProgress;     // «قيد المتابعة» يدويًا حتى لو انتهت الحلقات المعلومة
        public boolean seeded;              // جاء من القائمة الأولية أو الإضافة اليدوية

        Series(String key, String title) {
            this.key = key;
            this.title = title;
        }

        public int total() {
            return episodes.size();
        }

        /** -1 = غير معروف (لا شريط تقدم). */
        public int percent() {
            if (totalUnknown) return -1;
            if (episodes.isEmpty()) return 0;
            if (status == STATUS_COMPLETED) return 100;
            return (int) Math.round(watchedCount * 100.0 / episodes.size());
        }

        public boolean isAnime() {
            return "anime".equalsIgnoreCase(kind);
        }

        public boolean isCompleted() {
            return status == STATUS_COMPLETED;
        }

        /** حلقة قابلة للتشغيل (لها رابط) — القائمة الأولية بلا روابط. */
        public Episode playableNext() {
            for (Episode ep : episodes) {
                if (!ep.watched && !ep.url.isEmpty()) return ep;
            }
            return null;
        }

        public Episode playableAny() {
            for (Episode ep : episodes) {
                if (!ep.url.isEmpty()) return ep;
            }
            return null;
        }
    }

    // ------------------------------------------------------------------ build

    public static List<Series> build(Context ctx) {
        SeriesSeed.applyIfNeeded(ctx);

        Map<String, Series> byKey = new LinkedHashMap<>();
        Map<String, Episode> bySeriesUrl = new HashMap<>();

        // 1) الروابط المحفوظة
        try {
            LinkStore linkStore = new LinkStore(ctx);
            for (JSONObject o : linkStore.getAll()) {
                String name = o.optString("name", "");
                String url = o.optString("url", "");
                if (url.isEmpty()) continue;
                SeriesUtil.ExtractedInfo info = SeriesUtil.extract(name);
                if (!info.isEpisode || info.seriesKey.isEmpty()) continue;

                Series series = getOrCreate(byKey, info.seriesKey, info.seriesTitle);
                String urlKey = info.seriesKey + "|" + url;
                Episode ep = bySeriesUrl.get(urlKey);
                if (ep == null) {
                    ep = new Episode(name, url, info.seasonNum, info.episodeNum,
                            o.optLong("pos", 0), o.optLong("dur", 0), o.optLong("ts", 0));
                    ep.linkId = o.optLong("id", -1);
                    ep.fromLinks = true;
                    bySeriesUrl.put(urlKey, ep);
                    series.episodes.add(ep);
                } else {
                    if (o.optLong("pos", 0) > ep.pos) ep.pos = o.optLong("pos", 0);
                    if (o.optLong("dur", 0) > ep.dur) ep.dur = o.optLong("dur", 0);
                    if (o.optLong("ts", 0) > ep.ts) ep.ts = o.optLong("ts", 0);
                }
            }
        } catch (Exception ignored) {
        }

        // 2) سجل المشاهدة (يغطي الحلقات المشغّلة بدون حفظ)
        try {
            HistoryStore history = HistoryStore.getInstance(ctx);
            for (JSONObject o : history.getAll()) {
                String title = o.optString("title", "");
                String url = o.optString("url", "");
                if (url.isEmpty()) continue;
                SeriesUtil.ExtractedInfo info = SeriesUtil.extract(title);
                if (!info.isEpisode || info.seriesKey.isEmpty()) continue;

                Series series = getOrCreate(byKey, info.seriesKey, info.seriesTitle);
                String urlKey = info.seriesKey + "|" + url;
                Episode ep = bySeriesUrl.get(urlKey);
                if (ep == null) {
                    ep = new Episode(title, url, info.seasonNum, info.episodeNum,
                            o.optLong("pos", 0), o.optLong("dur", 0), o.optLong("ts", 0));
                    ep.fromLinks = false;
                    bySeriesUrl.put(urlKey, ep);
                    series.episodes.add(ep);
                } else {
                    if (o.optLong("pos", 0) > ep.pos) ep.pos = o.optLong("pos", 0);
                    if (o.optLong("dur", 0) > ep.dur) ep.dur = o.optLong("dur", 0);
                    if (o.optLong("ts", 0) > ep.ts) ep.ts = o.optLong("ts", 0);
                }
            }
        } catch (Exception ignored) {
        }

        SeriesPrefs prefs = new SeriesPrefs(ctx);
        SyncManager sync = new SyncManager(ctx);
        JSONObject watchedSnapshot = null;
        java.util.Set<String> watchedLower = null;
        try {
            watchedSnapshot = sync.watchedSnapshot();
        } catch (Exception ignored) {
        }
        // v7.8.3: نسخة واحدة صغيرة الحروف من مفاتيح «شوهد» — تُبنى مرة واحدة بدل مسحها لكل حلقة.
        if (watchedSnapshot != null) {
            try {
                watchedLower = new HashSet<>();
                Iterator<String> kit = watchedSnapshot.keys();
                while (kit.hasNext()) {
                    String k = kit.next();
                    if (k != null) watchedLower.add(k.toLowerCase(Locale.ROOT));
                }
            } catch (Exception ignored) {
                watchedLower = null;
            }
        }

        // 3) مسلسلات القائمة الأولية/اليدوية (بلا روابط) — تُدمج مع ما وُجد بالاسم نفسه
        try {
            for (SeriesPrefs.ManualSeries m : prefs.getManualSeries()) {
                String key = SeriesPrefs.normTitle(m.title);
                if (key.isEmpty()) continue;
                Series series = byKey.get(key);
                if (series == null) {
                    series = new Series(key, m.title);
                    series.seeded = true;
                    series.totalUnknown = true;
                    byKey.put(key, series);
                }
                series.kind = (m.kind == null || m.kind.isEmpty()) ? series.kind : m.kind;
                if (m.completed) series.completedManual = true;
                if (m.inProgress) series.forceInProgress = true;
                for (int[] se : m.episodes) {
                    int season = se[0];
                    int num = se[1];
                    if (num <= 0) continue;
                    Episode match = findEpisode(series, season, num);
                    if (match != null) {
                        match.seededWatched = true;
                        continue;
                    }
                    Episode ep = new Episode(T.tr("الحلقة ", "Episode ") + num, "", season, num, 0, 0, 0);
                    ep.seededWatched = true;
                    series.episodes.add(ep);
                }
            }
        } catch (Exception ignored) {
        }

        List<Series> result = new ArrayList<>();
        for (Series series : byKey.values()) {
            series.completedManual = series.completedManual || prefs.isCompleted(series.key);
            series.inWatchlist = prefs.isInWatchlist(series.key);

            Collections.sort(series.episodes, new Comparator<Episode>() {
                @Override
                public int compare(Episode a, Episode b) {
                    if (a.season != b.season) return Integer.compare(a.season, b.season);
                    if (a.episode != b.episode) return Integer.compare(a.episode, b.episode);
                    return Long.compare(a.ts, b.ts);
                }
            });

            int watched = 0;
            List<String> titleVariants = watchedTitleVariants(series.title);
            for (Episode ep : series.episodes) {
                ep.manualWatched = prefs.isEpisodeWatched(series.key, ep.season, ep.episode) || ep.seededWatched;
                ep.unwatchedOverride = prefs.isEpisodeUnwatched(series.key, ep.season, ep.episode);
                ep.watched = isWatched(watchedSnapshot, watchedLower, series, ep, titleVariants);
                if (ep.watched) {
                    watched++;
                    if (ep.dur > 0) series.watchedMillis += Math.min(Math.max(ep.pos, 0), ep.dur);
                }
                if (ep.ts > series.lastWatchedTs) {
                    series.lastWatchedTs = ep.ts;
                    series.lastEpisode = ep;
                }
            }
            series.watchedCount = watched;

            if (series.completedManual) {
                series.status = STATUS_COMPLETED;
            } else if (series.forceInProgress) {
                series.status = STATUS_IN_PROGRESS;
            } else if (!series.episodes.isEmpty() && watched == series.episodes.size()) {
                series.status = STATUS_COMPLETED;
            } else if (watched > 0) {
                series.status = STATUS_IN_PROGRESS;
            } else {
                series.status = STATUS_NOT_STARTED;
            }

            series.nextEpisode = series.status == STATUS_COMPLETED ? null : series.playableNext();

            result.add(series);
        }

        return result;
    }

    private static Series getOrCreate(Map<String, Series> byKey, String key, String title) {
        Series s = byKey.get(key);
        if (s == null) {
            s = new Series(key, title != null && !title.trim().isEmpty() ? title.trim() : key);
            byKey.put(key, s);
        } else if (title != null) {
            String t = title.trim();
            if (!t.isEmpty() && t.length() > s.title.length()) s.title = t;
        }
        return s;
    }

    /** مطابقة حلقة مرنة: الموسم 0/-1 في القائمة الأولية يطابق أي موسم موجود فعليًا. */
    private static Episode findEpisode(Series series, int season, int num) {
        for (Episode ep : series.episodes) {
            if (ep.episode != num) continue;
            if (season > 0) {
                if (ep.season == season || ep.season <= 0) return ep;
            } else {
                if (ep.season <= 0 || season <= 0 || ep.fromLinks || ep.seededWatched) return ep;
            }
        }
        return null;
    }

    private static boolean isWatched(JSONObject snapshot, java.util.Set<String> snapshotLower,
                                     Series series, Episode ep, List<String> titleVariants) {
        if (ep.unwatchedOverride) return false;
        if (ep.manualWatched) return true;
        if (ep.dur > 0 && ep.pos >= (long) (ep.dur * 0.95)) return true;

        if (ep.episode > 0) {
            List<String> candidates = new ArrayList<>(2);
            if (ep.season > 0) {
                candidates.add(String.format(Locale.US, "S%02dE%02d", ep.season, ep.episode));
                candidates.add(String.format(Locale.US, "S%dE%d", ep.season, ep.episode));
            } else {
                candidates.add(String.valueOf(ep.episode));
                candidates.add(String.format(Locale.US, "%02d", ep.episode));
            }
            if (snapshot == null) return false;
            // v7.8.3: بحث O(1) في مجموعة مفاتيح صغيرة الحروف + عدة صيغ لعنوان المسلسل،
            // بدل مسح كل مفاتيح خريطة «شوهد» مرة لكل مرشّح لكل حلقة.
            for (String variant : titleVariants) {
                String prefix = variant + "|";
                String prefixLower = prefix.toLowerCase(Locale.ROOT);
                for (String c : candidates) {
                    try {
                        if (snapshot.has(prefix + c)) return true;
                        if (snapshotLower != null && snapshotLower.contains(prefixLower + c.toLowerCase(Locale.ROOT))) return true;
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return false;
    }

    /** صيغ عنوان المسلسل التي قد تظهر بها مفاتيح «شوهد» القديمة (مع/بدون سنة بين قوسين). */
    private static List<String> watchedTitleVariants(String title) {
        List<String> out = new ArrayList<>(2);
        if (title == null || title.isEmpty()) return out;
        String t = title.trim();
        if (!t.isEmpty()) out.add(t);
        String noYear = t.replaceAll("\\((\\d{4})\\)", " ").replaceAll("\\s+", " ").trim();
        if (!noYear.isEmpty() && !noYear.equals(t)) out.add(noYear);
        return out;
    }

    // ------------------------------------------------------------------ sort

    public static void sort(List<Series> list, final int mode) {
        Collections.sort(list, new Comparator<Series>() {
            @Override
            public int compare(Series a, Series b) {
                switch (mode) {
                    case SeriesPrefs.SORT_PROGRESS:
                        if (a.percent() != b.percent()) return Integer.compare(b.percent(), a.percent());
                        return Long.compare(b.lastWatchedTs, a.lastWatchedTs);
                    case SeriesPrefs.SORT_NAME:
                        return a.title.compareToIgnoreCase(b.title);
                    case SeriesPrefs.SORT_EPISODES:
                        if (a.total() != b.total()) return Integer.compare(b.total(), a.total());
                        return a.title.compareToIgnoreCase(b.title);
                    case SeriesPrefs.SORT_LAST_WATCHED:
                    default:
                        if (a.lastWatchedTs != b.lastWatchedTs) return Long.compare(b.lastWatchedTs, a.lastWatchedTs);
                        return a.title.compareToIgnoreCase(b.title);
                }
            }
        });
    }

    // ------------------------------------------------------------------ stats

    public static class Stats {
        public int seriesCount;
        public int completedCount;
        public int watchedEpisodes;
        public int totalEpisodes;
        public long watchedMillis;
    }

    public static Stats stats(List<Series> list) {
        Stats s = new Stats();
        for (Series series : list) {
            s.seriesCount++;
            if (series.status == STATUS_COMPLETED) s.completedCount++;
            s.watchedEpisodes += series.watchedCount;
            s.totalEpisodes += series.total();
            s.watchedMillis += series.watchedMillis;
        }
        return s;
    }

    public static String formatHours(long millis) {
        long minutes = Math.max(0, millis) / 60000L;
        if (minutes < 60) return minutes + T.tr(" د", " min");
        long hours = minutes / 60;
        long rem = minutes % 60;
        if (rem == 0) return hours + T.tr(" س", " hr");
        return hours + T.tr(" س ", " hr ") + rem + T.tr(" د", " min");
    }

    /** "قبل 3 أيام" — نص عربي مختصر بدون مكتبات إضافية. */
    public static String relativeTime(long ts) {
        if (ts <= 0) return "";
        long diff = System.currentTimeMillis() - ts;
        if (diff < 60000L) return T.tr("الآن", "Just now");
        long minutes = diff / 60000L;
        if (minutes < 60) return T.tr("قبل ", "") + minutes + T.tr(" د", " min ago");
        long hours = minutes / 60;
        if (hours < 24) return T.tr("قبل ", "") + hours + T.tr(" س", " hr ago");
        long days = hours / 24;
        if (days == 1) return T.tr("أمس", "Yesterday");
        if (days < 30) return T.tr("قبل ", "") + days + T.tr(" يوم", " days ago");
        long months = days / 30;
        if (months < 12) return T.tr("قبل ", "") + months + T.tr(" شهر", " mo ago");
        return T.tr("قبل ", "") + (months / 12) + T.tr(" سنة", " yr ago");
    }
}
