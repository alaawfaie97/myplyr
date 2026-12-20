package com.myplyr.mobile;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.myplyr.mobile.i18n.T;

/**
 * Pure-Java helper for cleaning noisy IPTV episode/series titles and formatting
 * clear Arabic player headers, details, and progress summaries.
 */
public final class EpisodeTitleHelper {

    public static final class EpisodeDisplay {
        public final String seriesName;
        public final int seasonNum;
        public final int episodeNum;
        public final String episodeName;
        public final boolean isEpisode;
        public final String rawTitle;

        public EpisodeDisplay(String seriesName, int seasonNum, int episodeNum,
                              String episodeName, boolean isEpisode, String rawTitle) {
            this.seriesName = seriesName != null ? seriesName.trim() : "";
            this.seasonNum = seasonNum;
            this.episodeNum = episodeNum;
            this.episodeName = episodeName != null ? episodeName.trim() : "";
            this.isEpisode = isEpisode;
            this.rawTitle = rawTitle != null ? rawTitle.trim() : "";
        }

        public String shortCode() {
            if (seasonNum > 0 && episodeNum > 0) {
                return String.format(Locale.US, "S%02dE%02d", seasonNum, episodeNum);
            }
            if (episodeNum > 0) {
                return T.tr("الحلقة ", "Episode ") + episodeNum;
            }
            if (seasonNum > 0) {
                return T.tr("الموسم ", "Season ") + seasonNum;
            }
            return "";
        }

        public String arabicBadge() {
            if (seasonNum > 0 && episodeNum > 0) {
                return T.tr("الموسم ", "Season ") + seasonNum + T.tr(" · الحلقة ", " · Episode ") + episodeNum;
            }
            if (episodeNum > 0) {
                return T.tr("الحلقة ", "Episode ") + episodeNum;
            }
            if (seasonNum > 0) {
                return T.tr("الموسم ", "Season ") + seasonNum;
            }
            return "";
        }

        public String arabicBadgeWithCode() {
            if (seasonNum > 0 && episodeNum > 0) {
                return T.tr("الموسم ", "Season ") + seasonNum + T.tr(" · الحلقة ", " · Episode ") + episodeNum + " (" + shortCode() + ")";
            }
            return arabicBadge();
        }

        public String playerTitle() {
            if (isEpisode && !seriesName.isEmpty()) {
                return seriesName;
            }
            String cleaned = stripIptvNoise(rawTitle);
            if (!cleaned.isEmpty()) return cleaned;
            return rawTitle;
        }

        public String playerSubtitle(String fallbackHost) {
            if (isEpisode) {
                if (!episodeName.isEmpty()) {
                    String badge = arabicBadge();
                    return badge.isEmpty() ? episodeName : (badge + " · " + episodeName);
                }
                return arabicBadgeWithCode();
            }
            return fallbackHost != null ? fallbackHost : "";
        }

        public String canonicalTitle() {
            if (!isEpisode) {
                String cleaned = stripIptvNoise(rawTitle);
                return !cleaned.isEmpty() ? cleaned : rawTitle;
            }
            String code = shortCode();
            StringBuilder sb = new StringBuilder();
            if (!seriesName.isEmpty()) {
                sb.append(seriesName);
                if (!code.isEmpty()) {
                    sb.append(" — ").append(code);
                }
            } else {
                String badge = arabicBadge();
                if (!badge.isEmpty()) sb.append(badge);
            }
            if (!episodeName.isEmpty()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(episodeName);
            }
            if (sb.length() == 0) {
                String cleaned = stripIptvNoise(rawTitle);
                return !cleaned.isEmpty() ? cleaned : rawTitle;
            }
            return sb.toString();
        }
    }

    private static final Pattern EXT_PATTERN = Pattern.compile(
            "(?i)\\.(mp4|mkv|avi|webm|flv|ts|m3u8|mov|wmv|m4v)(\\?.*)?$"
    );

    private static final Pattern BRACKET_PREFIX = Pattern.compile(
            "^\\[[^\\]]{1,28}\\]\\s*"
    );

    private static final Pattern PIPE_PREFIX = Pattern.compile(
            "^[A-Za-z0-9_-]{2,14}\\s*\\|\\s*"
    );

    private static final Pattern TAG_HYPHEN_PREFIX = Pattern.compile(
            "(?i)^(?:AR|EN|FR|TR|DE|ES|RU|IN|KR|JP|GR|IT|PT|NL|PL|SE|NO|DK|FI|CZ|HU|RO|BG|UA|UK|US|CA|AU|BR|MX|LA|AL|RS|HR|MK|BE|CH|AT|IE|FA|HE|KU|MULTI|SUB|SUBS|DUB|ARABIC|ENGLISH|TURKISH|KOREAN|ANIME|NETFLIX|SHAHID|OSN|APPLE|DISNEY|PRIME|HBO|4K|UHD|FHD|HD|SD|HEVC|H265|VIP)(?:[\\s_-]+(?:SUB|SUBS|DUB|VIP|4K|UHD|FHD|HD|SD|AR|EN))*\\s*[-–—:]+\\s*"
    );

    private static final Pattern STANDALONE_NOISE_SEGMENT = Pattern.compile(
            "(?i)^(?:AR|EN|FR|TR|DE|ES|RU|IN|KR|JP|GR|IT|PT|NL|PL|SE|NO|DK|FI|CZ|HU|RO|BG|UA|UK|US|CA|AU|BR|MX|LA|AL|RS|HR|MK|BE|CH|AT|IE|FA|HE|KU|MULTI|SUB|SUBS|DUB|ARABIC|ENGLISH|TURKISH|KOREAN|ANIME|NETFLIX|SHAHID|OSN|APPLE|DISNEY|PRIME|HBO|4K|UHD|FHD|HD|SD|HEVC|H265|VIP)(?:[\\s_-]+(?:SUB|SUBS|DUB|VIP|4K|UHD|FHD|HD|SD|AR|EN))*$"
    );

    private static final Pattern QUALITY_TOKENS = Pattern.compile(
            "(?i)\\b(4k|2160p|1080p|720p|480p|360p|web[-._]?dl|webrip|bluray|bdrip|hdrip|hdtv|x264|x265|hevc|h264|h265|aac|dts|multi|subs?|ar[-_]?subs?)\\b"
    );

    private static final Pattern S_E_PATTERN = Pattern.compile(
            "(?i)(?:^|[\\s._\\-–—\\[(]+)[sS](\\d{1,2})[\\s._\\-–—]*[eE](\\d{1,4})(?:[\\s._\\-–—\\])]|$)"
    );

    private static final Pattern X_EP_PATTERN = Pattern.compile(
            "(?i)(?:^|[\\s._\\-–—\\[(]+)(\\d{1,2})[xX](\\d{1,4})(?:[\\s._\\-–—\\])]|$)"
    );

    private static final Pattern SEASON_ANY_PATTERN = Pattern.compile(
            "(?i)(?:الموسم|موسم|season)\\s*[:：\\-–—.]?\\s*(\\d{1,2})"
    );

    private static final Pattern ARABIC_EP_PATTERN = Pattern.compile(
            "(?:[\\s._\\-–—\\[(]+|^)(?:الحلقة|حلقة|ح)\\s*\\.?\\s*(\\d{1,4})(?:[\\s._\\-–—\\])]|$)"
    );

    private static final Pattern ENG_EP_PATTERN = Pattern.compile(
            "(?i)(?:[\\s._\\-–—\\[(]+|^)(?:episode|ep)\\s*\\.?\\s*(\\d{1,4})(?:[\\s._\\-–—\\])]|$)"
    );

    private static final Pattern STANDALONE_E_PATTERN = Pattern.compile(
            "(?i)(?<![a-zA-Z0-9])[eE](\\d{1,4})(?![a-zA-Z0-9])"
    );

    private static final Pattern TRAILING_NUM_PATTERN = Pattern.compile(
            "[._\\-–—]+\\s*(\\d{1,3})\\s*$"
    );

    private static final Pattern GENERIC_EP_NAME = Pattern.compile(
            "(?i)^(?:(?:episode|ep|الحلقة|حلقة|ح)\\.?\\s*\\d*|s\\d+(?:\\s*e\\d+)?|e\\d+|\\d+)$"
    );

    private static final Pattern POSITIVE_INT_PATTERN = Pattern.compile("(\\d+)");

    private EpisodeTitleHelper() {
    }

    public static int parsePositiveInt(String s) {
        if (s == null) return -1;
        String t = s.trim();
        if (t.isEmpty()) return -1;
        try {
            int direct = Integer.parseInt(t);
            return direct > 0 ? direct : -1;
        } catch (NumberFormatException ignored) {
        }
        Matcher m = POSITIVE_INT_PATTERN.matcher(t);
        if (m.find()) {
            try {
                int v = Integer.parseInt(m.group(1));
                return v > 0 ? v : -1;
            } catch (NumberFormatException ignored) {
            }
        }
        return -1;
    }

    public static String stripIptvNoise(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";

        Matcher ext = EXT_PATTERN.matcher(s);
        if (ext.find()) {
            String withoutExt = s.substring(0, ext.start()).trim();
            if (!withoutExt.isEmpty()) {
                s = withoutExt;
            }
        }

        s = stripLeadingTagsSafe(s);

        // Deduplicate segments separated by " - " / " | " / " — " / " – "
        String[] parts = s.split("\\s+[-–—|]+\\s+");
        if (parts.length > 1) {
            List<String> cleaned = new ArrayList<>(parts.length);
            for (String part : parts) {
                String seg = stripLeadingTagsSafe(part == null ? "" : part.trim());
                if (seg.isEmpty() || STANDALONE_NOISE_SEGMENT.matcher(seg).matches()) {
                    continue;
                }
                cleaned.add(seg);
            }
            if (!cleaned.isEmpty()) {
                List<String> deduped = new ArrayList<>(cleaned.size());
                for (int i = 0; i < cleaned.size(); i++) {
                    String cur = cleaned.get(i);
                    String curNorm = SeriesPrefs.normTitle(cur);
                    if (deduped.isEmpty()) {
                        deduped.add(cur);
                        continue;
                    }
                    String prev = deduped.get(deduped.size() - 1);
                    String prevNorm = SeriesPrefs.normTitle(prev);
                    if (!curNorm.isEmpty() && curNorm.equals(prevNorm)) {
                        continue;
                    }
                    if (i == 1 && !prevNorm.isEmpty() && curNorm.startsWith(prevNorm + " ")) {
                        // Replace redundant series-only prefix with the segment containing series + SxxExx
                        deduped.set(deduped.size() - 1, cur);
                        continue;
                    }
                    deduped.add(cur);
                }
                StringBuilder joined = new StringBuilder();
                for (String seg : deduped) {
                    if (joined.length() > 0) joined.append(" - ");
                    joined.append(seg);
                }
                if (joined.length() > 0) {
                    s = joined.toString();
                }
            }
        }

        s = s.replaceAll("^[\\s\\-_–—:|]+|[\\s\\-_–—:|]+$", "").trim();
        return s.replaceAll("\\s+", " ");
    }

    private static String stripLeadingTagsSafe(String input) {
        String s = input == null ? "" : input.trim();
        if (s.isEmpty() || STANDALONE_NOISE_SEGMENT.matcher(s).matches()) {
            return s;
        }
        for (int iter = 0; iter < 6 && !s.isEmpty(); iter++) {
            String next = s;
            Matcher m1 = BRACKET_PREFIX.matcher(next);
            if (m1.find()) {
                String cand = next.substring(m1.end()).trim();
                if (!cand.isEmpty() && !STANDALONE_NOISE_SEGMENT.matcher(cand).matches()) next = cand;
            }
            Matcher m2 = PIPE_PREFIX.matcher(next);
            if (m2.find()) {
                String cand = next.substring(m2.end()).trim();
                if (!cand.isEmpty() && !STANDALONE_NOISE_SEGMENT.matcher(cand).matches()) next = cand;
            }
            Matcher m3 = TAG_HYPHEN_PREFIX.matcher(next);
            if (m3.find()) {
                String cand = next.substring(m3.end()).trim();
                if (!cand.isEmpty() && !STANDALONE_NOISE_SEGMENT.matcher(cand).matches()) next = cand;
            }
            if (next.equals(s)) break;
            s = next;
        }
        return s;
    }

    public static EpisodeDisplay resolve(String rawTitle, String explicitSeries,
                                         String explicitSeason, String explicitEp) {
        String working = rawTitle != null ? rawTitle.trim() : "";
        if (working.startsWith("http://") || working.startsWith("https://") || working.contains("://")) {
            working = autoNameFromUrl(working);
        }

        String cleaned = stripIptvNoise(working);
        if (cleaned.isEmpty()) {
            cleaned = working;
        }

        int regexSeason = -1;
        int regexEp = -1;
        int matchStart = -1;
        int matchEnd = -1;

        Matcher mSE = S_E_PATTERN.matcher(cleaned);
        if (mSE.find()) {
            regexSeason = safeInt(mSE.group(1));
            regexEp = safeInt(mSE.group(2));
            matchStart = mSE.start(1) - 1;
            if (matchStart < 0) matchStart = mSE.start();
            matchEnd = mSE.end(2);
        }

        if (regexEp <= 0) {
            Matcher mX = X_EP_PATTERN.matcher(cleaned);
            if (mX.find()) {
                regexSeason = safeInt(mX.group(1));
                regexEp = safeInt(mX.group(2));
                matchStart = mX.start(1);
                matchEnd = mX.end(2);
            }
        }

        if (regexEp <= 0) {
            Matcher mAr = ARABIC_EP_PATTERN.matcher(cleaned);
            if (mAr.find()) {
                regexEp = safeInt(mAr.group(1));
                matchStart = mAr.start();
                matchEnd = mAr.end(1);
            }
        }

        if (regexEp <= 0) {
            Matcher mEn = ENG_EP_PATTERN.matcher(cleaned);
            if (mEn.find()) {
                regexEp = safeInt(mEn.group(1));
                matchStart = mEn.start();
                matchEnd = mEn.end(1);
            }
        }

        if (regexEp <= 0) {
            Matcher mE = STANDALONE_E_PATTERN.matcher(cleaned);
            if (mE.find()) {
                regexEp = safeInt(mE.group(1));
                matchStart = mE.start();
                matchEnd = mE.end(1);
            }
        }

        if (regexEp <= 0) {
            Matcher mTr = TRAILING_NUM_PATTERN.matcher(cleaned);
            if (mTr.find()) {
                regexEp = safeInt(mTr.group(1));
                matchStart = mTr.start();
                matchEnd = mTr.end();
            }
        }

        if (regexSeason <= 0) {
            Matcher mSeason = SEASON_ANY_PATTERN.matcher(cleaned);
            if (mSeason.find()) {
                regexSeason = safeInt(mSeason.group(1));
            }
        }

        if (regexEp <= 0 && !cleaned.isEmpty()) {
            SeriesUtil.ExtractedInfo su = SeriesUtil.extract(cleaned);
            if (su != null && su.isEpisode) {
                if (regexSeason <= 0 && su.seasonNum > 0) regexSeason = su.seasonNum;
                if (su.episodeNum > 0) regexEp = su.episodeNum;
            }
        }

        int expSeason = parsePositiveInt(explicitSeason);
        int expEp = parsePositiveInt(explicitEp);
        int finalSeason = expSeason > 0 ? expSeason : regexSeason;
        int finalEp = expEp > 0 ? expEp : regexEp;

        String before = cleaned;
        String after = "";
        if (matchStart >= 0 && matchEnd >= matchStart && matchEnd <= cleaned.length()) {
            before = cleaned.substring(0, matchStart);
            after = cleaned.substring(matchEnd);
        }

        // Remove any standalone Season marker left inside `before`
        before = SEASON_ANY_PATTERN.matcher(before).replaceAll(" ");
        before = cleanSegmentName(before, true);

        String cleanExplicitSeries = cleanExplicitSeriesName(explicitSeries);
        String seriesName = !cleanExplicitSeries.isEmpty() ? cleanExplicitSeries : before;
        if (seriesName.isEmpty() && finalEp <= 0 && finalSeason <= 0) {
            seriesName = cleanSegmentName(cleaned, false);
        }

        String episodeName = cleanEpisodeSubtitle(after, seriesName);

        boolean isEpisode = finalEp > 0 || finalSeason > 0;
        return new EpisodeDisplay(seriesName, finalSeason, finalEp, episodeName, isEpisode, rawTitle);
    }

    public static String buildIptvEpisodeTitle(String seriesName, String seasonNumber,
                                               String episodeNum, String episodeRawTitle) {
        String cleanSeries = cleanExplicitSeriesName(seriesName);
        String cleanEpRaw = stripIptvNoise(episodeRawTitle);

        String combined;
        if (!cleanEpRaw.isEmpty()) {
            String normSeries = SeriesPrefs.normTitle(cleanSeries);
            String normEp = SeriesPrefs.normTitle(cleanEpRaw);
            if (!cleanSeries.isEmpty() && !normSeries.isEmpty() && !normEp.contains(normSeries)) {
                combined = cleanSeries + " - " + cleanEpRaw;
            } else {
                combined = cleanEpRaw;
            }
        } else {
            combined = cleanSeries;
        }

        EpisodeDisplay disp = resolve(combined, cleanSeries, seasonNumber, episodeNum);
        String canonical = disp.canonicalTitle();
        if (!canonical.isEmpty()) return canonical;
        if (!cleanSeries.isEmpty()) return cleanSeries;
        return episodeRawTitle != null ? episodeRawTitle : "";
    }

    public static String formatTimeCompact(long ms) {
        if (ms <= 0L) return "00:00";
        long totalSec = ms / 1000L;
        long h = totalSec / 3600L;
        long m = (totalSec % 3600L) / 60L;
        long s = totalSec % 60L;
        if (h > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    public static String formatRemainingArabic(long remainingMs) {
        if (remainingMs <= 0L) return T.tr("أقل من دقيقة", "Less than a minute");
        long totalMin = remainingMs / 60000L;
        if (totalMin < 1L) return T.tr("أقل من دقيقة", "Less than a minute");
        long hours = totalMin / 60L;
        long mins = totalMin % 60L;
        if (hours > 0L) {
            if (mins > 0L) return hours + T.tr(" س ", " h ") + mins + T.tr(" د", " min");
            return hours + T.tr(" س", " h");
        }
        return totalMin + T.tr(" د", " min");
    }

    public static String formatProgressSummary(long posMs, long durMs) {
        if (durMs > 0L && posMs >= (long) (durMs * 0.90)) {
            return T.tr("✓ مكتمل", "✓ Completed");
        }
        if (durMs > 0L && posMs > 0L) {
            long rem = Math.max(0L, durMs - posMs);
            return formatTimeCompact(posMs) + " / " + formatTimeCompact(durMs)
                    + T.tr(" · متبقي ", " · remaining ") + formatRemainingArabic(rem);
        }
        if (posMs > 0L) {
            return T.tr("عند ", "At ") + formatTimeCompact(posMs);
        }
        return "";
    }

    private static String cleanExplicitSeriesName(String explicitSeries) {
        if (explicitSeries == null) return "";
        String s = stripIptvNoise(explicitSeries);
        if (s.isEmpty()) return "";
        Matcher m = S_E_PATTERN.matcher(s);
        if (m.find() && m.start() > 0) {
            String trimmed = s.substring(0, m.start()).trim();
            if (!trimmed.isEmpty()) s = trimmed;
        }
        return cleanSegmentName(s, false);
    }

    private static String cleanSegmentName(String s, boolean replaceDots) {
        if (s == null) return "";
        String out = s.trim();
        if (replaceDots && !out.contains(" ") && out.contains(".")) {
            out = out.replace('.', ' ');
        }
        out = out.replace('_', ' ');
        out = stripIptvNoise(out);
        out = out.replaceAll("^[\\s\\-_–—:|·]+|[\\s\\-_–—:|·]+$", "").trim();
        out = stripUnmatchedEdgeBrackets(out);
        return out.replaceAll("\\s+", " ");
    }

    private static String cleanEpisodeSubtitle(String after, String seriesName) {
        if (after == null || after.trim().isEmpty()) return "";
        String s = after.trim();
        Matcher ext = EXT_PATTERN.matcher(s);
        if (ext.find()) {
            s = s.substring(0, ext.start()).trim();
        }
        s = QUALITY_TOKENS.matcher(s).replaceAll(" ");
        s = s.replace('_', ' ');
        s = stripIptvNoise(s);
        s = s.replaceAll("^[\\s\\-_–—:|·.,]+|[\\s\\-_–—:|·.,]+$", "").trim();
        s = stripUnmatchedEdgeBrackets(s);
        s = s.replaceAll("^[\\s\\-_–—:|·.,]+|[\\s\\-_–—:|·.,]+$", "").trim();
        s = s.replaceAll("\\s+", " ");
        if (s.isEmpty()) return "";
        if (GENERIC_EP_NAME.matcher(s).matches()) return "";
        String sNorm = SeriesPrefs.normTitle(s);
        String seriesNorm = SeriesPrefs.normTitle(seriesName);
        if (!seriesNorm.isEmpty() && sNorm.equals(seriesNorm)) return "";
        return s;
    }

    private static String stripUnmatchedEdgeBrackets(String input) {
        if (input == null || input.isEmpty()) return "";
        String s = input.trim();
        for (int iter = 0; iter < 6 && !s.isEmpty(); iter++) {
            String next = s;
            if (next.startsWith(")") || next.startsWith("]")) {
                next = next.substring(1).trim();
            }
            if (next.endsWith("(") || next.endsWith("[")) {
                next = next.substring(0, next.length() - 1).trim();
            }
            if (next.startsWith("(") && next.endsWith(")") && isOuterWrappedPair(next, '(', ')')) {
                next = next.substring(1, next.length() - 1).trim();
            } else if (next.startsWith("[") && next.endsWith("]") && isOuterWrappedPair(next, '[', ']')) {
                next = next.substring(1, next.length() - 1).trim();
            } else {
                int openP = countChar(next, '(');
                int closeP = countChar(next, ')');
                if (next.startsWith("(") && openP > closeP) {
                    next = next.substring(1).trim();
                } else if (next.endsWith(")") && closeP > openP) {
                    next = next.substring(0, next.length() - 1).trim();
                }
                int openB = countChar(next, '[');
                int closeB = countChar(next, ']');
                if (next.startsWith("[") && openB > closeB) {
                    next = next.substring(1).trim();
                } else if (next.endsWith("]") && closeB > openB) {
                    next = next.substring(0, next.length() - 1).trim();
                }
            }
            next = next.replaceAll("^[\\s\\-_–—:|·]+|[\\s\\-_–—:|·]+$", "").trim();
            if (next.equals(s)) break;
            s = next;
        }
        return s;
    }

    private static boolean isOuterWrappedPair(String s, char open, char close) {
        if (s.length() < 2 || s.charAt(0) != open || s.charAt(s.length() - 1) != close) return false;
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == open) depth++;
            else if (c == close) depth--;
            if (depth == 0 && i < s.length() - 1) return false;
        }
        return depth == 0;
    }

    private static int countChar(String s, char target) {
        int c = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == target) c++;
        }
        return c;
    }

    private static int safeInt(String digits) {
        if (digits == null) return -1;
        try {
            int v = Integer.parseInt(digits.trim());
            return v > 0 ? v : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String autoNameFromUrl(String url) {
        if (url == null) return "";
        try {
            String noQuery = url;
            int q = noQuery.indexOf('?');
            if (q >= 0) noQuery = noQuery.substring(0, q);
            int f = noQuery.indexOf('#');
            if (f >= 0) noQuery = noQuery.substring(0, f);
            while (noQuery.endsWith("/") && noQuery.length() > 1) {
                noQuery = noQuery.substring(0, noQuery.length() - 1);
            }
            int slash = noQuery.lastIndexOf('/');
            String seg = (slash >= 0 && slash + 1 < noQuery.length()) ? noQuery.substring(slash + 1) : noQuery;
            seg = URLDecoder.decode(seg, StandardCharsets.UTF_8.name());
            int dot = seg.lastIndexOf('.');
            if (dot > 0) seg = seg.substring(0, dot);
            seg = seg.replace('_', ' ').replace('-', ' ').replaceAll("\\s+", " ").trim();
            if (!seg.isEmpty()) return seg;
        } catch (Exception ignored) {
        }
        return url;
    }
}
