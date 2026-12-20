package com.myplyr.mobile;

import androidx.annotation.Nullable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java IPTV title & metadata formatter (v7.22.1).
 *
 * <p>Strips noisy IPTV provider prefixes (e.g. {@code AR-AS-S -}, {@code AR-SUBS -},
 * {@code NF -}, {@code AMZ -}, {@code IL -}, {@code 4K | AR |}) into a crisp display title,
 * a compact source/quality/region {@code tagBadge}, and a permanent non-overridden
 * {@code arabicBadge} ({@code عربي} / {@code مترجم} / {@code مدبلج}), extracts/deduplicates
 * release years and trailing country tags, and formats numeric ratings without ever mutating
 * the underlying {@link IptvModels.Item}.
 */
public final class IptvTitleFormatter {

    /** Immutable formatted presentation info for a single IPTV card/row. */
    public static final class DisplayInfo {
        public final String cleanTitle;
        public final String tagBadge;
        public final String arabicBadge;
        public final String year;
        public final String formattedRating;

        public DisplayInfo(String cleanTitle, String tagBadge, String year, String formattedRating) {
            this(cleanTitle, tagBadge, "", year, formattedRating);
        }

        public DisplayInfo(String cleanTitle, String tagBadge, String arabicBadge, String year, String formattedRating) {
            this.cleanTitle = cleanTitle == null ? "" : cleanTitle;
            this.tagBadge = tagBadge == null ? "" : tagBadge;
            this.arabicBadge = arabicBadge == null ? "" : arabicBadge;
            this.year = year == null ? "" : year;
            this.formattedRating = formattedRating == null ? "" : formattedRating;
        }
    }

    private static final class BadgeSpec {
        final String label;
        final int priority;

        BadgeSpec(String label, int priority) {
            this.label = label;
            this.priority = priority;
        }
    }

    private static final class PrefixFlags {
        boolean hasAr;
        boolean hasForeignLang;
        boolean hasSub;
        boolean hasMulti;
        boolean hasDub;
        boolean hasArabicWordSub;
        boolean hasArabicWordDub;

        void merge(@Nullable PrefixFlags other) {
            if (other == null) return;
            hasAr |= other.hasAr;
            hasForeignLang |= other.hasForeignLang;
            hasSub |= other.hasSub;
            hasMulti |= other.hasMulti;
            hasDub |= other.hasDub;
            hasArabicWordSub |= other.hasArabicWordSub;
            hasArabicWordDub |= other.hasArabicWordDub;
        }
    }

    // Priority tiers (higher wins when multiple non-Arabic prefix tokens appear, e.g. "4K | NF |" -> "4K")
    private static final int PRIO_QUALITY = 50;
    private static final int PRIO_BRAND = 40;
    private static final int PRIO_REGION_GENRE = 30;

    private static final Map<String, BadgeSpec> BADGE_TOKENS = new HashMap<>();
    private static final Set<String> AR_MARKER_TOKENS = new HashSet<>();
    private static final Set<String> SUB_TOKENS = new HashSet<>();
    private static final Set<String> AR_WORD_SUB_TOKENS = new HashSet<>();
    private static final Set<String> DUB_TOKENS = new HashSet<>();
    private static final Set<String> AR_WORD_DUB_TOKENS = new HashSet<>();
    private static final Set<String> MULTI_TOKENS = new HashSet<>();
    private static final Set<String> FOREIGN_LANG_TOKENS = new HashSet<>();
    private static final Set<String> NEUTRAL_PREFIX_TOKENS = new HashSet<>();
    private static final Set<String> COLON_SAFE_SINGLE_TOKENS = new HashSet<>();
    private static final Set<String> TRAILING_COUNTRY_TAGS = new HashSet<>();
    private static final Set<String> TRAILING_QUALITY_TAGS = new HashSet<>();
    private static final Set<String> TRAILING_SUB_LANG_TAGS = new HashSet<>();

    static {
        // Ultra-HD quality badges
        putBadge("8K", "8K", PRIO_QUALITY);
        putBadge("4K", "4K", PRIO_QUALITY);
        putBadge("UHD", "4K", PRIO_QUALITY);
        putBadge("2160P", "4K", PRIO_QUALITY);

        // Streaming brands
        putBadge("NF", "NF", PRIO_BRAND);
        putBadge("NETFLIX", "NF", PRIO_BRAND);
        putBadge("AMZ", "AMZ", PRIO_BRAND);
        putBadge("AMZN", "AMZ", PRIO_BRAND);
        putBadge("AMAZON", "AMZ", PRIO_BRAND);
        putBadge("PRIME", "AMZ", PRIO_BRAND);
        putBadge("DSNP", "DSNP", PRIO_BRAND);
        putBadge("DISNEY", "Disney", PRIO_BRAND);
        putBadge("DISNEY+", "Disney", PRIO_BRAND);
        putBadge("D+", "Disney", PRIO_BRAND);
        putBadge("HBO", "HBO", PRIO_BRAND);
        putBadge("HBOMAX", "HBO", PRIO_BRAND);
        putBadge("SHAHID", "شاهد", PRIO_BRAND);
        putBadge("شاهد", "شاهد", PRIO_BRAND);
        putBadge("OSN", "OSN", PRIO_BRAND);
        putBadge("OSN+", "OSN", PRIO_BRAND);
        putBadge("APPLE", "Apple", PRIO_BRAND);
        putBadge("APPLE+", "Apple", PRIO_BRAND);
        putBadge("ATV", "Apple", PRIO_BRAND);
        putBadge("ATV+", "Apple", PRIO_BRAND);
        putBadge("APPLETV", "Apple", PRIO_BRAND);
        putBadge("APPLETV+", "Apple", PRIO_BRAND);
        putBadge("HULU", "Hulu", PRIO_BRAND);
        putBadge("PARAMOUNT", "P+", PRIO_BRAND);
        putBadge("PARAMOUNT+", "P+", PRIO_BRAND);
        putBadge("PMTP", "P+", PRIO_BRAND);
        putBadge("P+", "P+", PRIO_BRAND);
        putBadge("STARZ", "Starz", PRIO_BRAND);
        putBadge("STARZPLAY", "Starz", PRIO_BRAND);
        putBadge("VIU", "Viu", PRIO_BRAND);
        putBadge("WATCHIT", "WatchIt", PRIO_BRAND);
        putBadge("TOD", "TOD", PRIO_BRAND);
        putBadge("MBC", "MBC", PRIO_BRAND);

        // Regional & genre badges (Arabic-friendly compact pills)
        putBadge("TR", "تركي", PRIO_REGION_GENRE);
        putBadge("TUR", "تركي", PRIO_REGION_GENRE);
        putBadge("TURK", "تركي", PRIO_REGION_GENRE);
        putBadge("TURKISH", "تركي", PRIO_REGION_GENRE);
        putBadge("تركي", "تركي", PRIO_REGION_GENRE);
        putBadge("تركية", "تركي", PRIO_REGION_GENRE);

        putBadge("KR", "كوري", PRIO_REGION_GENRE);
        putBadge("KOR", "كوري", PRIO_REGION_GENRE);
        putBadge("KOREAN", "كوري", PRIO_REGION_GENRE);
        putBadge("KDRAMA", "كوري", PRIO_REGION_GENRE);
        putBadge("كوري", "كوري", PRIO_REGION_GENRE);
        putBadge("كورية", "كوري", PRIO_REGION_GENRE);

        putBadge("AS", "آسيوي", PRIO_REGION_GENRE);
        putBadge("ASIA", "آسيوي", PRIO_REGION_GENRE);
        putBadge("ASIAN", "آسيوي", PRIO_REGION_GENRE);
        putBadge("آسيوي", "آسيوي", PRIO_REGION_GENRE);
        putBadge("اسيوي", "آسيوي", PRIO_REGION_GENRE);

        putBadge("AN", "أنمي", PRIO_REGION_GENRE);
        putBadge("ANIME", "أنمي", PRIO_REGION_GENRE);
        putBadge("أنمي", "أنمي", PRIO_REGION_GENRE);
        putBadge("انمي", "أنمي", PRIO_REGION_GENRE);

        putBadge("IN", "هندي", PRIO_REGION_GENRE);
        putBadge("IND", "هندي", PRIO_REGION_GENRE);
        putBadge("INDIA", "هندي", PRIO_REGION_GENRE);
        putBadge("INDIAN", "هندي", PRIO_REGION_GENRE);
        putBadge("BOLLYWOOD", "هندي", PRIO_REGION_GENRE);
        putBadge("هندي", "هندي", PRIO_REGION_GENRE);
        putBadge("هندية", "هندي", PRIO_REGION_GENRE);

        putBadge("DOC", "وثائقي", PRIO_REGION_GENRE);
        putBadge("DOCS", "وثائقي", PRIO_REGION_GENRE);
        putBadge("DOCUMENTARY", "وثائقي", PRIO_REGION_GENRE);
        putBadge("وثائقي", "وثائقي", PRIO_REGION_GENRE);

        putBadge("KIDS", "أطفال", PRIO_REGION_GENRE);
        putBadge("KID", "أطفال", PRIO_REGION_GENRE);
        putBadge("CARTOON", "أطفال", PRIO_REGION_GENRE);
        putBadge("ANIMATION", "أطفال", PRIO_REGION_GENRE);
        putBadge("أطفال", "أطفال", PRIO_REGION_GENRE);
        putBadge("اطفال", "أطفال", PRIO_REGION_GENRE);

        putBadge("RAMADAN", "رمضان", PRIO_REGION_GENRE);
        putBadge("رمضان", "رمضان", PRIO_REGION_GENRE);

        putBadge("EG", "مصري", PRIO_REGION_GENRE);
        putBadge("EGY", "مصري", PRIO_REGION_GENRE);
        putBadge("مصري", "مصري", PRIO_REGION_GENRE);

        putBadge("KH", "خليجي", PRIO_REGION_GENRE);
        putBadge("GULF", "خليجي", PRIO_REGION_GENRE);
        putBadge("خليجي", "خليجي", PRIO_REGION_GENRE);

        putBadge("SY", "شامي", PRIO_REGION_GENRE);
        putBadge("SHAM", "شامي", PRIO_REGION_GENRE);
        putBadge("شامي", "شامي", PRIO_REGION_GENRE);

        // Dedicated Arabic / Subbed / Dubbed token classification (never overwritten by tagBadge)
        Collections.addAll(AR_MARKER_TOKENS, "AR", "ARA", "ARB", "ARAB", "ARABIC");
        Collections.addAll(SUB_TOKENS, "SUB", "SUBS", "SUBTITLED", "MULTISUB", "MULTISUBS");
        Collections.addAll(AR_WORD_SUB_TOKENS, "مترجم", "مترجمة", "MTRJM");
        Collections.addAll(DUB_TOKENS, "DUB", "DUBS", "DUBBED");
        Collections.addAll(AR_WORD_DUB_TOKENS, "مدبلج", "مدبلجة", "MDBLJ");
        Collections.addAll(MULTI_TOKENS, "MULTI");
        Collections.addAll(FOREIGN_LANG_TOKENS,
                "IL", "EN", "ENG", "ENGLISH", "US", "USA", "UK", "GB",
                "FR", "FRE", "FRENCH", "DE", "GER", "GERMAN", "ES", "ESP", "SPA",
                "IT", "ITA", "NL", "BE", "PL", "RU", "RUS", "PT", "POR", "BR",
                "SE", "NO", "DK", "FI", "GR", "RO", "BG",
                "CZ", "HU", "HR", "RS", "AL", "ALB", "EXYU", "EX", "YU",
                "PK", "PH", "JP", "JPN", "CN", "CHN", "TH", "VN", "ID", "MY",
                "IR", "FA", "PERSIAN", "AF", "LA", "LAT", "LATINO", "MX", "CA", "AU",
                "VOSTFR", "VOST", "VF", "SUBFR");

        // Neutral IPTV bucket/catalog/format tokens (stripped silently without adding badge clutter)
        Collections.addAll(NEUTRAL_PREFIX_TOKENS,
                "SO", "SWE", "NOR", "DEN",
                "INT", "INTL", "WORLD",
                "TOP", "NEW", "HOT", "VIP", "RAW", "ALL", "3D",
                "HD", "FHD", "SD", "HEVC", "H265", "H264", "HDR", "HDR10", "DV",
                "DOLBY", "ATMOS", "1080P", "720P", "WEB", "WEBDL", "BLURAY", "CAM", "TS",
                "VOD", "MOV", "MOVIE", "MOVIES", "SER", "SERIES", "SHOW", "SHOWS",
                "TV", "TV+", "PLUS", "VIDEO", "PLAY", "BOX", "MAX",
                "S", "M", "D", "C", "L");

        // Single tokens safe to strip before ": " (excludes English words like IT, US, IN, AS, AN, MAX, TOP, NEW)
        Collections.addAll(COLON_SAFE_SINGLE_TOKENS,
                "8K", "4K", "UHD", "2160P", "FHD",
                "AR", "ARA", "ARB", "ARAB", "ARABIC",
                "NF", "NETFLIX", "AMZ", "AMZN", "DSNP", "DISNEY", "DISNEY+",
                "HBO", "HBOMAX", "SHAHID", "شاهد", "OSN", "OSN+",
                "APPLE", "APPLE+", "ATV+", "HULU", "STARZ", "VIU", "WATCHIT",
                "SUB", "SUBS", "SUBTITLED", "DUB", "DUBS", "DUBBED",
                "ANIME", "TR", "KR", "MTRJM", "MDBLJ", "مترجم", "مترجمة", "مدبلج", "مدبلجة");

        // Trailing country codes in parens/brackets e.g. "(US)", "(KR)", "(UK)", "(TR)"
        Collections.addAll(TRAILING_COUNTRY_TAGS,
                "US", "USA", "UK", "GB", "KR", "TR", "JP", "CN", "TW", "HK",
                "FR", "DE", "ES", "IT", "CA", "AU", "IN", "MX", "BR", "RU",
                "SE", "NO", "DK", "FI", "NL", "BE", "PL", "IL", "TH", "ID",
                "PH", "PK", "IR", "EG", "SA", "SY", "LB", "AE", "KW", "MA",
                "TN", "DZ", "IQ", "JO", "EN", "AR", "MULTI", "SUB", "SUBS", "DUB");

        Collections.addAll(TRAILING_QUALITY_TAGS,
                "8K", "4K", "UHD", "2160P", "FHD", "HD", "SD", "HEVC", "H265", "HDR", "DV", "1080P", "720P");

        Collections.addAll(TRAILING_SUB_LANG_TAGS,
                "AR", "ARABIC", "MULTI", "MULTI-SUB", "MULTI-SUBS", "MULTISUB", "MULTISUBS",
                "SUB", "SUBS", "DUB", "DUBS");
    }

    private static void putBadge(String token, String label, int priority) {
        BADGE_TOKENS.put(token, new BadgeSpec(label, priority));
    }

    // Leading prefix patterns
    private static final Pattern LEAD_PIPE_WRAPPED =
            Pattern.compile("^\\|\\s*([^|]{1,28}?)\\s*\\|\\s*(.+)$");
    private static final Pattern LEAD_BRACKETED =
            Pattern.compile("^[\\[\\(【]\\s*([^\\]\\)】]{1,28}?)\\s*[\\]\\)】]\\s*(?:[-–—|:]\\s*)?(.+)$");
    private static final Pattern LEAD_PIPE_SEP =
            Pattern.compile("^([^|]{1,28}?)\\s*\\|\\s*(.+)$");
    private static final Pattern LEAD_DASH_SEP =
            Pattern.compile("^(.{1,28}?)\\s+[-–—]\\s+(.+)$");
    private static final Pattern LEAD_COLON_SEP =
            Pattern.compile("^([^:]{1,24}?)\\s*:\\s+(.+)$");

    // Token splitter inside a prefix segment
    private static final Pattern PREFIX_TOKEN_SPLIT = Pattern.compile("[\\s\\-_/+]+");

    // Arabic / Persian / subtitle / dubbing detection patterns
    private static final Pattern ARABIC_SCRIPT_STRICT = Pattern.compile("[\\u0621-\\u064A]");
    private static final Pattern PERSIAN_URDU_LETTERS =
            Pattern.compile("[\\u067E\\u0686\\u0698\\u06AF\\u06A9\\u06CC]");
    private static final Pattern PERSIAN_PATTERN = Pattern.compile(
            "(?iu)(persian|farsi|فارسی|پارسی|ایران|kurdish|sorani|badini|kurdi)");
    private static final Pattern NON_ARAB_BUCKET = Pattern.compile(
            "(?iu)\\b(argentina|brazil|brasil|mexico|méxico|colombia|peru|perú|chile|uruguay|paraguay|venezuela|ecuador|bolivia|latin|latin[ao]|fanatiz)\\b");
    private static final Pattern AR_MARK_PATTERN =
            Pattern.compile("(^|[-\\s(\\[])AR(?=[\\s\\-:)\\]]|$)");
    private static final Pattern WORD_ARABIC_PATTERN =
            Pattern.compile("(?iu)\\bARABIC\\b");
    private static final Pattern CAT_ARABIC_MENA_PATTERN =
            Pattern.compile("(?iu)\\b(ARABIC|MENA)\\b");
    private static final Pattern MULTI_SUB_PATTERN =
            Pattern.compile("(?iu)(^|[^a-z])multi[-\\s]?subs?([^a-z]|$)");
    private static final Pattern CAT_MULTI_PATTERN =
            Pattern.compile("(?iu)(multi[-\\s]?subs?|\\bmulti\\b)");
    private static final Pattern CAT_DUB_WORD_PATTERN =
            Pattern.compile("(?iu)\\b(DUB|DUBS|DUBBED)\\b");
    private static final Pattern CAT_SUB_WORD_PATTERN =
            Pattern.compile("(?iu)\\b(SUB|SUBS|SUBTITLED)\\b");
    private static final Pattern ARABIC_WORD_SUB =
            Pattern.compile("(?<![\\u0621-\\u064A])مترجم[ة]?(?![\\u0621-\\u064A])");
    private static final Pattern ARABIC_WORD_DUB =
            Pattern.compile("(?<![\\u0621-\\u064A])مدبلج[ة]?(?![\\u0621-\\u064A])");

    // Year extraction: 1900..2099
    private static final Pattern RAW_YEAR_PATTERN = Pattern.compile("(?:^|\\D)((?:19|20)\\d{2})(?:\\D|$)");
    private static final Pattern ANY_PAREN_YEAR = Pattern.compile("[\\(\\[]((?:19|20)\\d{2})[\\)\\]]");
    private static final Pattern TRAILING_PAREN_YEAR = Pattern.compile("\\s*[\\(\\[]((?:19|20)\\d{2})[\\)\\]]\\s*$");
    private static final Pattern TRAILING_PAREN_TAG = Pattern.compile("\\s*[\\(\\[]([A-Za-z0-9+\\-]{2,12})[\\)\\]]\\s*$");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s{2,}");
    private static final Pattern RATING_SLASH_TEN = Pattern.compile("^\\s*([0-9]+(?:[.,][0-9]+)?)\\s*/\\s*10\\s*$");

    private IptvTitleFormatter() {
    }

    /**
     * Formats an IPTV movie/series title and metadata into clean card presentation strings.
     * Pure Java, thread-safe, never returns null or null fields.
     */
    public static DisplayInfo format(@Nullable String rawTitle, @Nullable String rawYear, @Nullable String rawRating) {
        return formatWithCategoryBadge(rawTitle, rawYear, rawRating, null);
    }

    /**
     * Formats an IPTV movie/series title and metadata alongside its enclosing category name
     * so Arabic/subtitled status can also be inferred from categories like {@code AR | NETFLIX}
     * or {@code NETFLIX (MULTI-SUBS)}.
     */
    public static DisplayInfo format(@Nullable String rawTitle, @Nullable String rawYear,
                                     @Nullable String rawRating, @Nullable String categoryName) {
        return formatWithCategoryBadge(rawTitle, rawYear, rawRating, classifyCategoryArabicBadge(categoryName));
    }

    /**
     * Precomputed-category variant used during 120Hz scrolling so category classification runs
     * once per category instead of once per item.
     */
    public static DisplayInfo formatWithCategoryBadge(@Nullable String rawTitle, @Nullable String rawYear,
                                                      @Nullable String rawRating,
                                                      @Nullable String categoryArabicBadge) {
        String formattedRating = formatRating(rawRating);
        String year = extractValidYear(rawYear);
        String catBadge = categoryArabicBadge == null ? "" : categoryArabicBadge.trim();

        if (rawTitle == null) {
            return new DisplayInfo("", "", catBadge, year, formattedRating);
        }
        String rawTrimmed = rawTitle.trim();
        if (rawTrimmed.isEmpty()) {
            return new DisplayInfo("", "", catBadge, year, formattedRating);
        }

        String work = rawTrimmed;
        String bestBadge = "";
        int bestBadgePrio = -1;
        boolean prefixStripped = false;
        PrefixFlags flags = new PrefixFlags();

        // 1. Strip up to 5 leading IPTV prefix segments ("4K | AR | ...", "AR-AS-S - ...", "8K-AR: ...")
        for (int iter = 0; iter < 5; iter++) {
            PrefixMatch pm = matchLeadingPrefix(work);
            if (pm == null) {
                break;
            }
            String remainder = pm.remainder.trim();
            if (remainder.isEmpty()) {
                break;
            }
            if (pm.badge != null && pm.badge.priority > bestBadgePrio) {
                bestBadge = pm.badge.label;
                bestBadgePrio = pm.badge.priority;
            }
            flags.merge(pm.flags);
            work = remainder;
            prefixStripped = true;
        }

        // 2. Strip trailing (YYYY) / [YYYY] and trailing country/quality/sub tags like (KR), (US), [4K], (MULTI-SUBS)
        boolean hasEmbeddedYear = ANY_PAREN_YEAR.matcher(work).find();
        boolean yearStripped = false;
        for (int iter = 0; iter < 5; iter++) {
            Matcher ym = TRAILING_PAREN_YEAR.matcher(work);
            if (ym.find()) {
                String foundYear = ym.group(1);
                String before = work.substring(0, ym.start()).trim();
                if (!before.isEmpty()) {
                    if (year.isEmpty()) {
                        year = foundYear;
                    }
                    work = before;
                    yearStripped = true;
                    continue;
                }
            }

            Matcher tm = TRAILING_PAREN_TAG.matcher(work);
            if (tm.find()) {
                String tagUpper = tm.group(1).toUpperCase(Locale.ROOT);
                String before = work.substring(0, tm.start()).trim();
                if (!before.isEmpty()) {
                    if (TRAILING_QUALITY_TAGS.contains(tagUpper)) {
                        BadgeSpec qSpec = BADGE_TOKENS.get(tagUpper);
                        if (qSpec != null && qSpec.priority > bestBadgePrio) {
                            bestBadge = qSpec.label;
                            bestBadgePrio = qSpec.priority;
                        }
                        work = before;
                        yearStripped = true;
                        continue;
                    }
                    if (TRAILING_SUB_LANG_TAGS.contains(tagUpper)) {
                        collectTokenFlags(tagUpper, flags);
                        work = before;
                        yearStripped = true;
                        continue;
                    }
                    boolean allowCountryStrip = !year.isEmpty() || prefixStripped || hasEmbeddedYear;
                    if (allowCountryStrip && TRAILING_COUNTRY_TAGS.contains(tagUpper)) {
                        work = before;
                        yearStripped = true;
                        continue;
                    }
                }
            }
            break;
        }

        // 3. Handle embedded (YYYY) / [YYYY] inside title:
        //    e.g. "Kod Adı: Kırlangıç (2023) اسم الريح" -> "Kod Adı: Kırlangıç · اسم الريح"
        //    e.g. "Ozark (2017) אוזרק" -> "Ozark"
        Matcher embedded = ANY_PAREN_YEAR.matcher(work);
        int matchStart = -1;
        int matchEnd = -1;
        String matchYear = null;
        while (embedded.find()) {
            matchStart = embedded.start();
            matchEnd = embedded.end();
            matchYear = embedded.group(1);
        }
        if (matchStart >= 0 && matchYear != null) {
            String before = trimOuterSeparators(work.substring(0, matchStart));
            String after = trimOuterSeparators(work.substring(matchEnd));
            if (!before.isEmpty()) {
                if (year.isEmpty()) {
                    year = matchYear;
                }
                yearStripped = true;
                if (after.isEmpty()) {
                    work = before;
                } else {
                    boolean beforeHasLatin = containsLatin(before);
                    boolean beforeHasArabic = containsArabic(before);
                    boolean afterHasLatin = containsLatin(after);
                    boolean afterHasArabic = containsArabic(after);

                    if ((beforeHasLatin || beforeHasArabic) && !afterHasLatin && !afterHasArabic) {
                        // Drop duplicate non-Arabic, non-Latin secondary transliteration (e.g. Hebrew "אוזרק")
                        work = before;
                    } else if ((beforeHasLatin && afterHasArabic) || (beforeHasArabic && afterHasLatin)) {
                        // Bilingual title (e.g. Turkish/English + Arabic) -> clean middle dot
                        work = before + " · " + after;
                    } else {
                        work = before + " " + after;
                    }
                }
            }
        }

        // 4. Final cleanup (only normalize separators if we actually stripped noise)
        if (prefixStripped || yearStripped) {
            work = trimOuterSeparators(work);
            work = MULTI_SPACE.matcher(work).replaceAll(" ").trim();
        }

        if (work.isEmpty()) {
            work = rawTrimmed;
        }

        String arabicBadge = resolveArabicBadge(flags, rawTrimmed, catBadge);
        return new DisplayInfo(work, bestBadge, arabicBadge, year, formattedRating);
    }

    /**
     * Classifies an IPTV category name into a permanent Arabic/subbed badge
     * ({@code ""}, {@code "عربي"}, {@code "مترجم"}, or {@code "مدبلج"}).
     */
    public static String classifyCategoryArabicBadge(@Nullable String categoryName) {
        if (categoryName == null) return "";
        String n = categoryName.trim();
        if (n.isEmpty()) return "";
        if (PERSIAN_PATTERN.matcher(n).find()) return "";

        boolean startsArPipeOrColon = n.regionMatches(true, 0, "AR|", 0, 3)
                || n.regionMatches(true, 0, "AR:", 0, 3);
        if (startsArPipeOrColon && NON_ARAB_BUCKET.matcher(n.substring(3)).find()) {
            return "";
        }
        boolean hasPersianLetters = PERSIAN_URDU_LETTERS.matcher(n).find();
        boolean hasArabicLetters = !hasPersianLetters && ARABIC_SCRIPT_STRICT.matcher(n).find();
        boolean hasArabicSignal = startsArPipeOrColon
                || AR_MARK_PATTERN.matcher(n).find()
                || CAT_ARABIC_MENA_PATTERN.matcher(n).find()
                || hasArabicLetters
                || n.toLowerCase(Locale.ROOT).startsWith("4k| 24/7");

        if (ARABIC_WORD_DUB.matcher(n).find()
                || (hasArabicSignal && CAT_DUB_WORD_PATTERN.matcher(n).find())) {
            return "مدبلج";
        }
        if (ARABIC_WORD_SUB.matcher(n).find()
                || CAT_MULTI_PATTERN.matcher(n).find()
                || (hasArabicSignal && CAT_SUB_WORD_PATTERN.matcher(n).find())) {
            return "مترجم";
        }
        if (hasArabicSignal) {
            return "عربي";
        }
        return "";
    }

    private static String resolveArabicBadge(PrefixFlags flags, String rawTrimmed, String catBadge) {
        String badge = "";

        // 1. From stripped prefix / trailing tokens
        if (flags.hasArabicWordDub || (flags.hasDub && (flags.hasAr || !flags.hasForeignLang))) {
            badge = "مدبلج";
        } else if (flags.hasArabicWordSub
                || ((flags.hasSub || flags.hasMulti) && (flags.hasAr || !flags.hasForeignLang))) {
            badge = "مترجم";
        } else if (flags.hasAr) {
            badge = "عربي";
        }

        // 2. From raw title body (with Persian/Kurdish & Latin AR-bucket false-positive guards)
        boolean blockedNonArab = PERSIAN_PATTERN.matcher(rawTrimmed).find()
                || PERSIAN_URDU_LETTERS.matcher(rawTrimmed).find()
                || NON_ARAB_BUCKET.matcher(rawTrimmed).find();
        if (!blockedNonArab) {
            if (ARABIC_WORD_DUB.matcher(rawTrimmed).find()) {
                badge = "مدبلج";
            } else if (!"مدبلج".equals(badge) && ARABIC_WORD_SUB.matcher(rawTrimmed).find()) {
                badge = "مترجم";
            } else if (badge.isEmpty()) {
                if (AR_MARK_PATTERN.matcher(rawTrimmed).find()
                        || WORD_ARABIC_PATTERN.matcher(rawTrimmed).find()
                        || ARABIC_SCRIPT_STRICT.matcher(rawTrimmed).find()) {
                    badge = "عربي";
                } else if (!flags.hasForeignLang && MULTI_SUB_PATTERN.matcher(rawTrimmed).find()) {
                    badge = "مترجم";
                }
            }
        }

        // 3. Merge category-level badge (fills missing badge, or upgrades generic "عربي" -> "مترجم"/"مدبلج")
        if (badge.isEmpty()) {
            badge = catBadge;
        } else if ("عربي".equals(badge) && ("مترجم".equals(catBadge) || "مدبلج".equals(catBadge))) {
            badge = catBadge;
        }
        return badge;
    }

    private static void collectTokenFlags(String tagUpper, PrefixFlags flags) {
        String[] parts = PREFIX_TOKEN_SPLIT.split(tagUpper);
        for (String p : parts) {
            if (p != null && !p.isEmpty()) {
                classifyToken(p.toUpperCase(Locale.ROOT), flags);
            }
        }
    }

    private static boolean classifyToken(String upper, PrefixFlags flags) {
        boolean matched = false;
        if (AR_MARKER_TOKENS.contains(upper)) {
            flags.hasAr = true;
            matched = true;
        }
        if (SUB_TOKENS.contains(upper)) {
            flags.hasSub = true;
            matched = true;
        }
        if (AR_WORD_SUB_TOKENS.contains(upper)) {
            flags.hasArabicWordSub = true;
            matched = true;
        }
        if (DUB_TOKENS.contains(upper)) {
            flags.hasDub = true;
            matched = true;
        }
        if (AR_WORD_DUB_TOKENS.contains(upper)) {
            flags.hasArabicWordDub = true;
            matched = true;
        }
        if (MULTI_TOKENS.contains(upper)) {
            flags.hasMulti = true;
            matched = true;
        }
        if (FOREIGN_LANG_TOKENS.contains(upper)) {
            flags.hasForeignLang = true;
            matched = true;
        }
        if (NEUTRAL_PREFIX_TOKENS.contains(upper)) {
            matched = true;
        }
        return matched;
    }

    /**
     * Formats numeric rating into a crisp 1-decimal string (e.g. {@code "8.5"}, {@code "6.0"}),
     * or returns {@code ""} when missing, non-numeric, NaN, {@code <= 0}, or {@code > 10}.
     */
    public static String formatRating(@Nullable String rawRating) {
        if (rawRating == null) return "";
        String s = rawRating.trim();
        if (s.isEmpty()) return "";

        Matcher slash = RATING_SLASH_TEN.matcher(s);
        if (slash.matches()) {
            s = slash.group(1);
        }

        s = s.replace(',', '.');
        try {
            BigDecimal bd = new BigDecimal(s);
            if (bd.compareTo(BigDecimal.ZERO) <= 0 || bd.compareTo(BigDecimal.TEN) > 0) {
                return "";
            }
            BigDecimal rounded = bd.setScale(1, RoundingMode.HALF_UP);
            if (rounded.compareTo(BigDecimal.ZERO) <= 0 || rounded.compareTo(BigDecimal.TEN) > 0) {
                return "";
            }
            return rounded.toPlainString();
        } catch (NumberFormatException e) {
            return "";
        }
    }

    private static String extractValidYear(@Nullable String rawYear) {
        if (rawYear == null) return "";
        String s = rawYear.trim();
        if (s.isEmpty()) return "";
        Matcher m = RAW_YEAR_PATTERN.matcher(s);
        return m.find() ? m.group(1) : "";
    }

    private static final class PrefixMatch {
        final String remainder;
        final BadgeSpec badge;
        final PrefixFlags flags;

        PrefixMatch(String remainder, BadgeSpec badge, PrefixFlags flags) {
            this.remainder = remainder;
            this.badge = badge;
            this.flags = flags;
        }
    }

    @Nullable
    private static PrefixMatch matchLeadingPrefix(String text) {
        Matcher m;

        m = LEAD_PIPE_WRAPPED.matcher(text);
        if (m.matches()) {
            PrefixMatch parsed = validatePrefixSegment(m.group(1), m.group(2), false);
            if (parsed != null) return parsed;
        }

        m = LEAD_BRACKETED.matcher(text);
        if (m.matches()) {
            PrefixMatch parsed = validatePrefixSegment(m.group(1), m.group(2), false);
            if (parsed != null) return parsed;
        }

        m = LEAD_PIPE_SEP.matcher(text);
        if (m.matches()) {
            PrefixMatch parsed = validatePrefixSegment(m.group(1), m.group(2), false);
            if (parsed != null) return parsed;
        }

        m = LEAD_DASH_SEP.matcher(text);
        if (m.matches()) {
            PrefixMatch parsed = validatePrefixSegment(m.group(1), m.group(2), false);
            if (parsed != null) return parsed;
        }

        m = LEAD_COLON_SEP.matcher(text);
        if (m.matches()) {
            PrefixMatch parsed = validatePrefixSegment(m.group(1), m.group(2), true);
            if (parsed != null) return parsed;
        }

        return null;
    }

    @Nullable
    private static PrefixMatch validatePrefixSegment(String segment, String remainder, boolean isColonSep) {
        String trimmedSeg = segment.trim();
        if (trimmedSeg.isEmpty()) return null;

        PrefixFlags flags = new PrefixFlags();

        // First check whole normalized token (preserves "+" in "DISNEY+", "OSN+", "APPLE+")
        String wholeUpper = trimmedSeg.toUpperCase(Locale.ROOT);
        if (wholeUpper.indexOf(' ') < 0 && wholeUpper.indexOf('-') < 0
                && wholeUpper.indexOf('_') < 0 && wholeUpper.indexOf('/') < 0) {
            if (isColonSep && !COLON_SAFE_SINGLE_TOKENS.contains(wholeUpper)) {
                return null;
            }
            BadgeSpec spec = BADGE_TOKENS.get(wholeUpper);
            boolean classified = classifyToken(wholeUpper, flags);
            if (spec != null || classified) {
                return new PrefixMatch(remainder, spec, flags);
            }
            return null;
        }

        // Split compound segment like "AR-AS-S", "AR-SUBS", "8K-AR", "APPLE TV+", "SHAHID VIP"
        String[] rawParts = PREFIX_TOKEN_SPLIT.split(trimmedSeg);
        if (rawParts.length == 0) return null;

        int validCount = 0;
        BadgeSpec best = null;
        boolean hasPlus = trimmedSeg.indexOf('+') >= 0;

        // Also try space-only split if '+' was attached to a brand like "APPLE TV+"
        String[] parts = hasPlus ? trimmedSeg.split("[\\s\\-_/]+") : rawParts;
        for (String part : parts) {
            if (part == null || part.isEmpty()) continue;
            String upper = part.toUpperCase(Locale.ROOT);
            BadgeSpec spec = BADGE_TOKENS.get(upper);
            boolean classified = classifyToken(upper, flags);
            if (spec != null) {
                validCount++;
                if (best == null || spec.priority > best.priority) {
                    best = spec;
                }
            } else if (classified) {
                validCount++;
            } else {
                // Unknown word inside segment -> not an IPTV prefix (protects real titles like "Spider-Man:")
                return null;
            }
        }
        if (validCount == 0) return null;
        if (isColonSep && validCount == 1) {
            // Single token with trailing punctuation before ':'
            String only = Arrays.stream(parts)
                    .filter(p -> p != null && !p.isEmpty())
                    .findFirst()
                    .orElse("")
                    .toUpperCase(Locale.ROOT);
            if (!COLON_SAFE_SINGLE_TOKENS.contains(only)) {
                return null;
            }
        }
        return new PrefixMatch(remainder, best, flags);
    }

    private static String trimOuterSeparators(String s) {
        if (s == null) return "";
        int start = 0;
        int end = s.length();
        while (start < end && isTrimSeparator(s.charAt(start))) {
            start++;
        }
        while (end > start && isTrimSeparator(s.charAt(end - 1))) {
            end--;
        }
        return s.substring(start, end);
    }

    private static boolean isTrimSeparator(char c) {
        return Character.isWhitespace(c) || c == '-' || c == '–' || c == '—' || c == '|' || c == '·';
    }

    private static boolean containsArabic(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= '\u0600' && c <= '\u06FF')
                    || (c >= '\u0750' && c <= '\u077F')
                    || (c >= '\u08A0' && c <= '\u08FF')
                    || (c >= '\uFB50' && c <= '\uFDFF')
                    || (c >= '\uFE70' && c <= '\uFEFF')) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsLatin(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'A' && c <= 'Z')
                    || (c >= 'a' && c <= 'z')
                    || (c >= '\u00C0' && c <= '\u024F')
                    || (c >= '\u1E00' && c <= '\u1EFF')) {
                return true;
            }
        }
        return false;
    }
}
