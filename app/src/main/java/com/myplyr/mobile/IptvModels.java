package com.myplyr.mobile;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

public class IptvModels {

    public static class Category implements Serializable {
        public final String id;
        public final String name;
        public int count = 0;

        public Category(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    public static class Item implements Serializable {
        public final String id;
        public final String name;
        public final String iconUrl;
        public final String containerExt;
        public final String type; // "live", "vod", "series"
        /** v7.17.0: لم يبقَ final — عناصر فهرس البحث تُحمَّل بلا رابط ثم يُعاد بناؤه. */
        public String streamUrl; // Pre-calculated or for M3U
        public final String categoryId;
        public final int num;
        public String rating;
        public String year;
        public String plot;
        public String genre;
        public String cast;
        public String director;
        public String duration;
        /** v7.16.0: وقت الإضافة كما يعلنه المزوّد (unix seconds) — أساس قائمة «نزل مؤخراً». */
        public long added;
        /**
         * v7.18.0: معرّف القناة في دليل XMLTV (epg_channel_id).
         * كان دليل البرامج يطابق بـ stream_id الرقمي، وهو لا يطابق معرّف XMLTV النصي
         * في أشهر لوحات Xtream ⇒ تفشل مطابقة معظم القنوات ويظهر الدليل فارغاً.
         */
        public String epgChannelId;
        /** Xtream catch-up / timeshift flag (1 = enabled, 0 = disabled). */
        public int tvArchive;
        /** Xtream catch-up archive retention window in days (tv_archive_duration). */
        public int tvArchiveDuration;

        public Item(String id, String name, String iconUrl, String containerExt, String type, String streamUrl, String categoryId, int num) {
            this.id = id;
            this.name = name;
            this.iconUrl = iconUrl;
            this.containerExt = containerExt;
            this.type = type;
            this.streamUrl = streamUrl;
            this.categoryId = categoryId;
            this.num = num;
        }

        public Item(String id, String name, String iconUrl, String containerExt, String type, String streamUrl, String categoryId, int num, String rating, String year) {
            this(id, name, iconUrl, containerExt, type, streamUrl, categoryId, num);
            this.rating = rating;
            this.year = year;
        }

        /** Returns true when catch-up/timeshift is enabled with a positive archive window (days). */
        public boolean hasCatchUp() {
            return tvArchive > 0 && tvArchiveDuration > 0;
        }
    }

    public static class VodDetails implements Serializable {
        public final String id;
        public final String name;
        public final String image;
        public final String rating;
        public final String releaseDate;
        public final String duration;
        public final String plot;
        public final String cast;
        public final String director;
        public final String genre;
        public final String containerExt;

        public VodDetails(String id, String name, String image, String rating, String releaseDate, String duration, String plot, String cast, String director, String genre, String containerExt) {
            this.id = id;
            this.name = name;
            this.image = image;
            this.rating = rating;
            this.releaseDate = releaseDate;
            this.duration = duration;
            this.plot = plot;
            this.cast = cast;
            this.director = director;
            this.genre = genre;
            this.containerExt = containerExt;
        }
    }

    public static class Season implements Serializable {
        public final String seasonNumber;
        public final String name;
        public final List<Episode> episodes = new ArrayList<>();

        public Season(String seasonNumber, String name) {
            this.seasonNumber = seasonNumber;
            this.name = name;
        }

        // v7.18.0: بلا equals() كانت المقارنة بالهوية فقط، فتحديث الخلفية الصامت في
        // IptvSeriesActivity يعتبر الموسم المختار «غير موجود» ويعيد المستخدم للموسم الأول.
        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Season)) return false;
            Season other = (Season) o;
            String a = seasonNumber == null ? "" : seasonNumber.trim();
            String b = other.seasonNumber == null ? "" : other.seasonNumber.trim();
            if (!a.isEmpty() || !b.isEmpty()) return a.equals(b);
            return name != null && name.equals(other.name);
        }

        @Override
        public int hashCode() {
            String a = seasonNumber == null ? "" : seasonNumber.trim();
            return a.isEmpty() ? (name == null ? 0 : name.hashCode()) : a.hashCode();
        }
    }

    public static class Episode implements Serializable {
        public final String id;
        public final String episodeNum;
        public final String title;
        public final String containerExt;
        public final String iconUrl;
        public final String streamUrl;

        public Episode(String id, String episodeNum, String title, String containerExt, String iconUrl, String streamUrl) {
            this.id = id;
            this.episodeNum = episodeNum;
            this.title = title;
            this.containerExt = containerExt;
            this.iconUrl = iconUrl;
            this.streamUrl = streamUrl;
        }
    }
}
