package com.myplyr.mobile;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SeriesUtil {

    public static class ExtractedInfo {
        public final String seriesKey;     // Normalized key for grouping, e.g. "supernatural"
        public final String seriesTitle;   // Clean display title, e.g. "Supernatural"
        public final int seasonNum;        // e.g. 2, or -1 if not found
        public final int episodeNum;       // e.g. 18, or -1 if not found
        public final boolean isEpisode;    // true if season/episode pattern detected

        public ExtractedInfo(String seriesKey, String seriesTitle, int seasonNum, int episodeNum, boolean isEpisode) {
            this.seriesKey = seriesKey;
            this.seriesTitle = seriesTitle;
            this.seasonNum = seasonNum;
            this.episodeNum = episodeNum;
            this.isEpisode = isEpisode;
        }
    }

    private static final Pattern EXTENSION_PATTERN = Pattern.compile(
            "(?i)\\.(mp4|mkv|avi|webm|flv|ts|m3u8|mov|wmv|m4v)(\\?.*)?$"
    );

    /**
     * v7.12.14: بادئة اللغة/التصنيف في أسماء لوحات IPTV.
     *
     * اللوحات تُسمّي المسلسل «AR| Supernatural» أو «EN| Supernatural» أو
     * «[MULTI-LANG] NETFLIX»، فمفتاح المطابقة يصير «ar supernatural» بينما
     * ما يحفظه المستخدم (وما كتبه في البحث) «supernatural» ⇒ لا مطابقة إطلاقاً،
     * فيرجع التطبيق لمعرّف محفوظ من اشتراك قديم. والمعرّف 12580 كان «Supernatural»
     * عند المزوّد القديم وصار «أحلام زينب» بموسم واحد عند الجديد (شوهد فعلياً).
     *
     * نقتصر على «رمز بحروف كبيرة + |» و«[وسم]» عمداً: لو سمحنا بالنقطتين لقصّنا
     * عناوين حقيقية مثل «CSI: Miami».
     */
    private static final Pattern LANG_PATTERN = Pattern.compile(
            "^\\s*(?:\\[[^\\]]{1,28}\\]|[A-Z]{2,4})\\s*\\|\\s*|^\\s*\\[[^\\]]{1,28}\\]\\s+"
    );

    /** هل الاسم مُوسَم كعربي في اللوحة («AR| …» أو «عربي»/«مترجم»)؟ */
    public static boolean isArabicName(String raw) {
        if (raw == null) return false;
        String s = raw.trim().toUpperCase(Locale.US);
        return s.startsWith("AR|") || s.startsWith("AR |") || s.startsWith("[AR")
                || raw.contains("عربي") || raw.contains("مترجم");
    }

    private static final Pattern QUALITY_PATTERN = Pattern.compile(
            "(?i)\\b(4k|2160p|1080p|720p|480p|360p|web[-._]?dl|bluray|bdrip|hdrip|hdtv|x264|x265|hevc|h264|h265|aac|dts)\\b"
    );

    // Pattern 1: S01E02 / s1e2 / S01 - E02 / S1.E2
    private static final Pattern S_E_PATTERN = Pattern.compile(
            "(?i)[\\s._\\-–—\\[(]+[sS](\\d+)[\\s._\\-–—]*[eE](\\d+)[\\s._\\-–—\\])]*"
    );

    // Pattern 2: E02 / Ep 02 / Ep. 02 / Episode 02
    private static final Pattern EP_PATTERN = Pattern.compile(
            "(?i)[\\s._\\-–—\\[(]+(?:episode|ep)\\.?\\s*(\\d+)[\\s._\\-–—\\])]*"
    );

    // Pattern 3: Arabic: الحلقة 5 / حلقة 5 / ح 5 / ح.5
    private static final Pattern ARABIC_EP_PATTERN = Pattern.compile(
            "(?:[\\s._\\-–—\\[(]+|^)(?:الحلقة|حلقة|ح)\\.?\\s*(\\d+)[\\s._\\-–—\\])]*"
    );

    // Pattern 4: Trailing episode number: e.g. "Series - 05" or "Series _ 5"
    // v7.18.0: كان يقبل الفاصلة المسافة أيضاً، فكانت أفلام مثل "John Wick 4" و"Blade Runner 2049"
    // تُصنَّف حلقات مسلسلات وتظهر في «مسلسلاتي». صار يشترط فاصلاً صريحاً (- _ .) ورقماً من 1-3 خانات.
    private static final Pattern TRAILING_NUM_PATTERN = Pattern.compile(
            "[._\\-–—]+\\s*(\\d{1,3})\\s*$"
    );

    // بادئات مواقع المشاهدة — تُنظف في cleanForMatch فقط (مفتاح التجميع)، لا على عنوان العرض
    // حدّ الكلمة هنا lookahead يونيكودي صريح (?![\p{L}\p{N}]) بدل \b: يعمل على العربية بنفس
    // الكفاءة بلا أي علم إضافي، ويمنع القص الجزئي: Watchmen لا تصبح "men" ولا Downloads تصبح "s".
    // (لا تستخدم (?U) داخل النمط: ICU على أندرويد يرفضها بـ PatternSyntaxException عند تحميل الصنف)
    private static final Pattern PREFIX_PATTERN = Pattern.compile(
            "^((watch|download|شاهد|مشاهدة|تحميل|مترجم)(?![\\p{L}\\p{N}])\\s*[:：\\-–—|>»]*\\s*)+",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    /** مفتاح المطابقة مع فهرس الاشتراك: تطبيع عربي + حذف بادئات + حذف (سنة/جودة/علامات). */
    public static String cleanForMatch(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        String noiseStripped = EpisodeTitleHelper.stripIptvNoise(s);
        if (!noiseStripped.isEmpty()) s = noiseStripped;
        String before;
        do {
            before = s;
            s = LANG_PATTERN.matcher(s).replaceFirst("").trim();
            s = PREFIX_PATTERN.matcher(s).replaceFirst(" ").trim();
        } while (!s.equals(before));
        s = EXTENSION_PATTERN.matcher(s).replaceFirst(" ").trim();
        s = QUALITY_PATTERN.matcher(s).replaceAll(" ").trim();
        s = s.replaceAll("(?i)\\b(s\\d{1,2}\\s*e\\d{1,3}|season\\s*\\d+|الموسم\\s*\\S+|الحلقة\\s*\\d+|حلقة\\s*\\d+)\\b", " ").trim();
        s = s.replaceAll("\\((\\d{4})\\)", " ").trim();
        s = s.replaceAll("[\\[\\](){}:：|,،]+", " ").trim();
        s = s.replaceAll("\\s+", " ");
        String key = SeriesPrefs.normTitle(s);
        return key != null ? key : "";
    }

    public static ExtractedInfo extract(String rawName) {
        if (rawName == null || rawName.trim().isEmpty()) {
            return new ExtractedInfo("", "", -1, -1, false);
        }

        String name = rawName.trim();

        // If it starts with http/https or contains url slashes, get auto name
        if (name.startsWith("http://") || name.startsWith("https://") || name.contains("://")) {
            name = LinkStore.autoName(name);
        }

        // 1. Strip file extension
        Matcher extMatcher = EXTENSION_PATTERN.matcher(name);
        if (extMatcher.find()) {
            name = name.substring(0, extMatcher.start()).trim();
        }

        // 2. Strip quality / codec tokens
        name = QUALITY_PATTERN.matcher(name).replaceAll(" ").trim();

        int season = -1;
        int episode = -1;
        boolean found = false;
        // عنوان العرض = الاسم بعد إزالة الامتداد/الجودة فقط؛ لا يُقصّ منه بادئة الموقع (watch/شاهد)
        // لأن ذلك كان يشوّه أسماء حقيقية تُدفع للمزامنة عبر pushWatched. القص يبقى في cleanForMatch للمفتاح.
        String base = name;

        // Try SxxExx first
        Matcher m1 = S_E_PATTERN.matcher(name);
        if (m1.find()) {
            try {
                season = Integer.parseInt(m1.group(1));
                episode = Integer.parseInt(m1.group(2));
                base = name.substring(0, m1.start()).trim();
                found = true;
            } catch (NumberFormatException ignored) {}
        }

        // Try Arabic episode markers next
        if (!found) {
            Matcher m3 = ARABIC_EP_PATTERN.matcher(name);
            if (m3.find()) {
                try {
                    episode = Integer.parseInt(m3.group(1));
                    base = name.substring(0, m3.start()).trim();
                    found = true;
                } catch (NumberFormatException ignored) {}
            }
        }

        // Try Ep/Episode
        if (!found) {
            Matcher m2 = EP_PATTERN.matcher(name);
            if (m2.find()) {
                try {
                    episode = Integer.parseInt(m2.group(1));
                    base = name.substring(0, m2.start()).trim();
                    found = true;
                } catch (NumberFormatException ignored) {}
            }
        }

        // Try trailing number
        if (!found) {
            Matcher m4 = TRAILING_NUM_PATTERN.matcher(name);
            if (m4.find()) {
                try {
                    episode = Integer.parseInt(m4.group(1));
                    base = name.substring(0, m4.start()).trim();
                    found = true;
                } catch (NumberFormatException ignored) {}
            }
        }

        // Clean up base: replace dots and underscores with spaces
        base = base.replace('.', ' ').replace('_', ' ');
        // Strip leading/trailing dashes, colons, brackets, spaces
        base = base.replaceAll("^[\\s\\-_–—:\\[\\](){}]+|[\\s\\-_–—:\\[\\](){}]+$", "").trim();
        base = base.replaceAll("\\s+", " ").trim();

        if (base.isEmpty()) {
            base = name.replaceAll("\\s+", " ").trim();
        }

        // 3. مفتاح التجميع الموحّد: نفس دالة مطابقة فهرس الاشتراك/المكتبة/الإضافة اليدوية
        String key = cleanForMatch(base);
        if (key.isEmpty()) key = base.toLowerCase(Locale.ROOT);

        return new ExtractedInfo(key, base, season, episode, found);
    }
}
