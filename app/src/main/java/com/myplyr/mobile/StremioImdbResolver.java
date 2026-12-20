package com.myplyr.mobile;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves an IMDb content ID ({@code tt1234567} or {@code tt1234567:S:E}) for any non-Stremio
 * video (IPTV, local file, WebDAV, direct link) using {@link EpisodeTitleHelper} and Cinemeta search.
 * Includes a thread-safe in-memory LRU cache so reopening the in-player subtitle sheet is instant.
 */
public final class StremioImdbResolver {

    private static final int MAX_CACHE_ENTRIES = 128;

    private static final StremioModels.AddonManifest CINEMETA_ADDON = new StremioModels.AddonManifest(
            "com.linvo.cinemeta",
            "Cinemeta",
            "3.0.13",
            "",
            "",
            StremioStore.CINEMETA_MANIFEST_URL,
            "https://v3-cinemeta.strem.io",
            java.util.Arrays.asList("movie", "series"),
            Collections.singletonList("tt"),
            Collections.singletonList(new StremioModels.ResourceRule("catalog", null, null)),
            java.util.Arrays.asList(
                    new StremioModels.CatalogDef("series", "top", "Series", true, false, true, null),
                    new StremioModels.CatalogDef("movie", "top", "Movies", true, false, true, null)
            ),
            true,
            true
    );

    private static final Pattern DIRECT_IMDB_PATTERN = Pattern.compile("\\b(tt\\d{6,10})(?::(\\d{1,3}):(\\d{1,4}))?\\b");
    private static final Pattern EXT_STRIP = Pattern.compile(
            "(?i)\\.(mp4|mkv|avi|mov|flv|wmv|ts|m3u8|webm|m4v)(\\?.*)?$"
    );
    private static final Pattern QUALITY_STRIP = Pattern.compile(
            "(?i)\\b(2160p|1080p|1080i|720p|480p|360p|4k|uhd|fhd|hdrip|hdcam|camrip|tsrip|web[-._ ]?dl|webrip|web|bluray|blu[-._ ]?ray|bdrip|brrip|dvdrip|hdtv|remux|x264|x265|hevc|h264|h265|avc|10bit|hdr10\\+?|hdr|dv|dovi|aac|ac3|eac3|dts|ddp\\d?(?:\\.\\d)?|atmos|truehd|proper|repack|extended|unrated|directors[\\s._-]?cut|multi|dual|subs?|subtitles?|ar[-._ ]?subs?|nf|amzn|dsnp|atvp|hmax|yts|yify|rarbg|eztv|ettv|sparks|geckos|ntb)\\b"
    );
    private static final Pattern PAREN_YEAR = Pattern.compile("[(\\[\\s._-]*(19\\d{2}|20[0-3]\\d)[)\\]]?(?:\\s|$)");
    private static final Pattern NON_ALNUM = Pattern.compile("[^\\p{L}\\p{Nd}]+");

    private static final Map<String, ResolvedTarget> LRU_CACHE =
            new LinkedHashMap<String, ResolvedTarget>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, ResolvedTarget> eldest) {
                    return size() > MAX_CACHE_ENTRIES;
                }
            };

    private StremioImdbResolver() {
    }

    // =========================================================================
    // Result & Parsed Query Models
    // =========================================================================

    public static final class ResolvedTarget {
        @NonNull public final String imdbId;
        @NonNull public final String contentId;
        @NonNull public final String type;
        @NonNull public final String matchedTitle;
        @NonNull public final String year;
        @NonNull public final String poster;
        public final int season;
        public final int episode;
        @NonNull public final List<StremioModels.MetaPreview> candidates;

        public ResolvedTarget(@Nullable String imdbId,
                              @Nullable String contentId,
                              @Nullable String type,
                              @Nullable String matchedTitle,
                              @Nullable String year,
                              @Nullable String poster,
                              int season,
                              int episode,
                              @Nullable List<StremioModels.MetaPreview> candidates) {
            this.imdbId = StremioModels.safeStr(imdbId);
            this.type = StremioModels.safeStr(type).isEmpty() ? "movie" : StremioModels.safeStr(type);
            this.season = Math.max(0, season);
            this.episode = Math.max(0, episode);
            String cId = StremioModels.safeStr(contentId);
            this.contentId = !cId.isEmpty() ? cId : formatContentId(this.imdbId, this.type, this.season, this.episode);
            this.matchedTitle = StremioModels.safeStr(matchedTitle);
            this.year = StremioModels.safeStr(year);
            this.poster = StremioModels.safeStr(poster);
            this.candidates = candidates != null
                    ? Collections.unmodifiableList(new ArrayList<>(candidates))
                    : Collections.emptyList();
        }

        /**
         * Creates an updated {@link ResolvedTarget} when the user manually picks a different
         * candidate from the Cinemeta results inside the player subtitle sheet.
         */
        @NonNull
        public ResolvedTarget withSelectedCandidate(@NonNull StremioModels.MetaPreview chosen,
                                                    int newSeason,
                                                    int newEpisode) {
            int s = Math.max(0, newSeason);
            int e = Math.max(0, newEpisode);
            String t = !chosen.type.isEmpty() ? chosen.type : (s > 0 || e > 0 ? "series" : "movie");
            String cId = formatContentId(chosen.id, t, s, e);
            return new ResolvedTarget(
                    chosen.id,
                    cId,
                    t,
                    chosen.name,
                    chosen.extractYear(),
                    chosen.poster,
                    s,
                    e,
                    this.candidates
            );
        }

        @NonNull
        public String displayBadge() {
            StringBuilder sb = new StringBuilder();
            if (!matchedTitle.isEmpty()) {
                sb.append(matchedTitle);
            }
            if (!year.isEmpty() && !"series".equalsIgnoreCase(type)) {
                if (sb.length() > 0) sb.append(" (").append(year).append(')');
                else sb.append(year);
            }
            if ("series".equalsIgnoreCase(type) && season > 0 && episode > 0) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(String.format(Locale.US, "S%02dE%02d", season, episode));
            }
            if (!imdbId.isEmpty()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(imdbId);
            }
            return sb.toString();
        }
    }

    public static final class ParsedQuery {
        @NonNull public final String cleanTitle;
        @NonNull public final String extractedYear;
        public final int season;
        public final int episode;
        public final boolean isSeries;
        @NonNull public final String directImdbId;

        public ParsedQuery(@NonNull String cleanTitle,
                           @NonNull String extractedYear,
                           int season,
                           int episode,
                           boolean isSeries,
                           @NonNull String directImdbId) {
            this.cleanTitle = cleanTitle;
            this.extractedYear = extractedYear;
            this.season = Math.max(0, season);
            this.episode = Math.max(0, episode);
            this.isSeries = isSeries;
            this.directImdbId = directImdbId;
        }
    }

    // =========================================================================
    // Public Resolution & Search API
    // =========================================================================

    @Nullable
    public static ResolvedTarget resolve(@Nullable String rawTitle) {
        return resolve(rawTitle, null, 0, 0);
    }

    /**
     * Resolves an IMDb target from a raw video title / filename and optional explicit series/season/episode.
     * Uses in-memory LRU cache first; queries Cinemeta series & movie search catalogs when uncached.
     */
    @Nullable
    public static ResolvedTarget resolve(@Nullable String rawTitle,
                                         @Nullable String explicitSeries,
                                         int explicitSeason,
                                         int explicitEpisode) {
        ParsedQuery parsed = parseTitleForSearch(rawTitle, explicitSeries, explicitSeason, explicitEpisode);
        String cacheKey = buildCacheKey(parsed.cleanTitle, parsed.season, parsed.episode, parsed.directImdbId);

        if (!cacheKey.isEmpty()) {
            synchronized (LRU_CACHE) {
                ResolvedTarget cached = LRU_CACHE.get(cacheKey);
                if (cached != null) return cached;
            }
        }

        // Fast-path when title already contains an explicit IMDb ID (e.g. tt0903747)
        if (!parsed.directImdbId.isEmpty()) {
            String type = parsed.isSeries ? "series" : "movie";
            String cId = formatContentId(parsed.directImdbId, type, parsed.season, parsed.episode);
            ResolvedTarget direct = new ResolvedTarget(
                    parsed.directImdbId, cId, type,
                    !parsed.cleanTitle.isEmpty() ? parsed.cleanTitle : parsed.directImdbId,
                    parsed.extractedYear, "", parsed.season, parsed.episode,
                    Collections.emptyList()
            );
            putCache(cacheKey, direct);
            return direct;
        }

        if (parsed.cleanTitle.isEmpty()) return null;

        List<StremioModels.MetaPreview> candidates = searchManual(
                parsed.cleanTitle, parsed.isSeries ? "series" : "movie"
        );
        if (candidates.isEmpty()) return null;

        StremioModels.MetaPreview best = selectBestCandidate(parsed, candidates);
        if (best == null || best.id.isEmpty()) return null;

        String resolvedType = !best.type.isEmpty() ? best.type : (parsed.isSeries ? "series" : "movie");
        int season = "series".equalsIgnoreCase(resolvedType) ? parsed.season : 0;
        int episode = "series".equalsIgnoreCase(resolvedType) ? parsed.episode : 0;
        String contentId = formatContentId(best.id, resolvedType, season, episode);

        ResolvedTarget target = new ResolvedTarget(
                best.id,
                contentId,
                resolvedType,
                best.name,
                best.extractYear(),
                best.poster,
                season,
                episode,
                candidates
        );
        putCache(cacheKey, target);
        return target;
    }

    /**
     * Searches Cinemeta movie and series catalogs for manual user selection inside the player.
     */
    @NonNull
    public static List<StremioModels.MetaPreview> searchManual(@NonNull String query,
                                                               @Nullable String preferredType) {
        String q = query.trim();
        if (q.isEmpty()) return Collections.emptyList();

        List<String> typesOrder = "series".equalsIgnoreCase(preferredType)
                ? java.util.Arrays.asList("series", "movie")
                : java.util.Arrays.asList("movie", "series");

        List<StremioModels.MetaPreview> combined = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        for (String t : typesOrder) {
            try {
                List<StremioModels.MetaPreview> part = StremioClient.fetchCatalog(
                        CINEMETA_ADDON, t, "top", q, null, 0
                );
                for (StremioModels.MetaPreview m : part) {
                    if (m == null || m.id.isEmpty()) continue;
                    String key = m.type.toLowerCase(Locale.ROOT) + ":" + m.id;
                    if (seen.add(key)) {
                        combined.add(m);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return combined;
    }

    /**
     * Stores a user-confirmed manual match in the LRU cache so subsequent CC opens reuse it immediately.
     */
    public static void cacheManualSelection(@Nullable String rawTitle,
                                            @Nullable String explicitSeries,
                                            int explicitSeason,
                                            int explicitEpisode,
                                            @NonNull ResolvedTarget target) {
        ParsedQuery parsed = parseTitleForSearch(rawTitle, explicitSeries, explicitSeason, explicitEpisode);
        String cacheKey = buildCacheKey(parsed.cleanTitle, parsed.season, parsed.episode, parsed.directImdbId);
        putCache(cacheKey, target);
    }

    @Nullable
    public static ResolvedTarget getCached(@Nullable String rawTitle,
                                           @Nullable String explicitSeries,
                                           int explicitSeason,
                                           int explicitEpisode) {
        ParsedQuery parsed = parseTitleForSearch(rawTitle, explicitSeries, explicitSeason, explicitEpisode);
        String cacheKey = buildCacheKey(parsed.cleanTitle, parsed.season, parsed.episode, parsed.directImdbId);
        if (cacheKey.isEmpty()) return null;
        synchronized (LRU_CACHE) {
            return LRU_CACHE.get(cacheKey);
        }
    }

    public static void clearCache() {
        synchronized (LRU_CACHE) {
            LRU_CACHE.clear();
        }
    }

    // =========================================================================
    // Pure-Java Title Parsing, Formatting & Candidate Scoring (Unit-Testable)
    // =========================================================================

    @NonNull
    public static String formatContentId(@Nullable String imdbId,
                                         @Nullable String type,
                                         int season,
                                         int episode) {
        String id = StremioModels.safeStr(imdbId);
        if (id.isEmpty()) return "";
        if (id.indexOf(':') >= 0) return id;
        if ("series".equalsIgnoreCase(type) && season > 0 && episode > 0) {
            return id + ":" + season + ":" + episode;
        }
        return id;
    }

    @NonNull
    public static ParsedQuery parseTitleForSearch(@Nullable String rawTitle,
                                                  @Nullable String explicitSeries,
                                                  int explicitSeason,
                                                  int explicitEpisode) {
        String raw = rawTitle != null ? rawTitle.trim() : "";

        // Check for direct IMDb ID in title (e.g. tt0903747 or tt0903747:1:1)
        String directImdb = "";
        int imdbSeason = 0;
        int imdbEpisode = 0;
        Matcher imdbMatcher = DIRECT_IMDB_PATTERN.matcher(raw);
        if (imdbMatcher.find()) {
            directImdb = imdbMatcher.group(1);
            String g2 = imdbMatcher.group(2);
            String g3 = imdbMatcher.group(3);
            if (g2 != null && g3 != null) {
                try {
                    imdbSeason = Integer.parseInt(g2);
                    imdbEpisode = Integer.parseInt(g3);
                } catch (NumberFormatException ignored) {
                }
            }
        }

        String expS = explicitSeason > 0 ? String.valueOf(explicitSeason) : null;
        String expE = explicitEpisode > 0 ? String.valueOf(explicitEpisode) : null;
        EpisodeTitleHelper.EpisodeDisplay ep = EpisodeTitleHelper.resolve(raw, explicitSeries, expS, expE);

        int season = explicitSeason > 0 ? explicitSeason
                : (imdbSeason > 0 ? imdbSeason : Math.max(0, ep.seasonNum));
        int episode = explicitEpisode > 0 ? explicitEpisode
                : (imdbEpisode > 0 ? imdbEpisode : Math.max(0, ep.episodeNum));
        boolean isSeries = season > 0 || episode > 0 || ep.isEpisode;

        String working;
        if (isSeries && !ep.seriesName.isEmpty()) {
            working = ep.seriesName;
        } else if (explicitSeries != null && !explicitSeries.trim().isEmpty()) {
            working = explicitSeries.trim();
        } else {
            working = raw;
        }

        // Remove explicit IMDb token from query text
        if (!directImdb.isEmpty()) {
            working = DIRECT_IMDB_PATTERN.matcher(working).replaceAll(" ");
        }

        // Strip video extension and IPTV noise
        working = EXT_STRIP.matcher(working).replaceAll("").trim();
        String stripped = EpisodeTitleHelper.stripIptvNoise(working);
        if (!stripped.isEmpty()) working = stripped;

        // Replace dot/underscore separators common in scene filenames
        if (working.indexOf('.') >= 0 || working.indexOf('_') >= 0) {
            working = working.replace('.', ' ').replace('_', ' ');
        }

        // Extract release year (only when preceded by non-empty title text so movies like "1917" keep their name!)
        String extractedYear = "";
        Matcher ym = PAREN_YEAR.matcher(working);
        int yearStart = -1;
        int yearEnd = -1;
        while (ym.find()) {
            String before = working.substring(0, ym.start()).trim();
            if (!before.isEmpty()) {
                extractedYear = ym.group(1);
                yearStart = ym.start();
                yearEnd = ym.end();
            }
        }
        if (yearStart > 0 && yearEnd > yearStart) {
            working = (working.substring(0, yearStart) + " " + working.substring(yearEnd)).trim();
        }

        // Strip quality / codec / release group noise
        working = QUALITY_STRIP.matcher(working).replaceAll(" ");
        working = working.replaceAll("\\[[^\\]]{0,30}\\]", " ");
        working = working.replaceAll("\\(\\s*\\)", " ");
        working = working.replaceAll("^[\\s\\-_–—:|]+|[\\s\\-_–—:|]+$", "");
        working = working.replaceAll("\\s+", " ").trim();

        return new ParsedQuery(working, extractedYear, season, episode, isSeries, directImdb);
    }

    @Nullable
    public static StremioModels.MetaPreview selectBestCandidate(
            @NonNull ParsedQuery parsed,
            @Nullable List<StremioModels.MetaPreview> candidates) {
        if (candidates == null || candidates.isEmpty()) return null;

        String queryNorm = normalizeForCompare(parsed.cleanTitle);
        Set<String> queryTokens = tokenize(queryNorm);

        StremioModels.MetaPreview best = null;
        double bestScore = Double.NEGATIVE_INFINITY;

        for (int i = 0; i < candidates.size(); i++) {
            StremioModels.MetaPreview cand = candidates.get(i);
            if (cand == null || cand.id.isEmpty()) continue;

            double score = 0.0;
            String candNorm = normalizeForCompare(cand.name);

            if (!queryNorm.isEmpty() && !candNorm.isEmpty()) {
                if (candNorm.equals(queryNorm)) {
                    score += 100.0;
                } else if (candNorm.startsWith(queryNorm + " ") || queryNorm.startsWith(candNorm + " ")) {
                    score += 55.0;
                } else if (candNorm.contains(queryNorm) || queryNorm.contains(candNorm)) {
                    score += 35.0;
                }

                Set<String> candTokens = tokenize(candNorm);
                if (!queryTokens.isEmpty() && !candTokens.isEmpty()) {
                    int overlap = 0;
                    for (String tok : queryTokens) {
                        if (candTokens.contains(tok)) overlap++;
                    }
                    int union = queryTokens.size() + candTokens.size() - overlap;
                    if (union > 0) {
                        score += 40.0 * ((double) overlap / (double) union);
                    }
                }
            }

            // Type affinity
            if (parsed.isSeries) {
                if ("series".equalsIgnoreCase(cand.type)) score += 30.0;
                else score -= 15.0;
            } else {
                if ("movie".equalsIgnoreCase(cand.type)) score += 25.0;
            }

            // Year affinity
            if (!parsed.extractedYear.isEmpty()) {
                String candYear = cand.extractYear();
                if (!candYear.isEmpty()) {
                    if (parsed.extractedYear.equals(candYear)) {
                        score += 35.0;
                    } else {
                        try {
                            int diff = Math.abs(Integer.parseInt(parsed.extractedYear) - Integer.parseInt(candYear));
                            if (diff <= 1) score += 15.0;
                            else if (diff > 2) score -= 15.0;
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }

            // Prefer IMDb IDs ("tt...") since almost all subtitle addons require tt prefix
            if (cand.id.startsWith("tt")) {
                score += 25.0;
            }

            // Gentle popularity tie-breaker from Cinemeta ordering
            score += Math.max(0, 10 - i) * 0.5;

            if (score > bestScore) {
                bestScore = score;
                best = cand;
            }
        }
        return best;
    }

    @NonNull
    static String buildCacheKey(@Nullable String cleanTitle, int season, int episode, @Nullable String directImdb) {
        if (directImdb != null && !directImdb.isEmpty()) {
            return "imdb:" + directImdb + ":" + season + ":" + episode;
        }
        String norm = normalizeForCompare(cleanTitle);
        if (norm.isEmpty()) return "";
        return norm + "|s" + season + "|e" + episode;
    }

    private static void putCache(@NonNull String key, @NonNull ResolvedTarget target) {
        if (key.isEmpty()) return;
        synchronized (LRU_CACHE) {
            LRU_CACHE.put(key, target);
        }
    }

    @NonNull
    static String normalizeForCompare(@Nullable String s) {
        if (s == null) return "";
        String lower = s.trim().toLowerCase(Locale.ROOT);
        if (lower.isEmpty()) return "";
        return NON_ALNUM.matcher(lower).replaceAll(" ").replaceAll("\\s+", " ").trim();
    }

    @NonNull
    private static Set<String> tokenize(@NonNull String normalized) {
        if (normalized.isEmpty()) return Collections.emptySet();
        String[] parts = normalized.split(" ");
        Set<String> set = new HashSet<>(parts.length * 2);
        for (String p : parts) {
            if (!p.isEmpty()) set.add(p);
        }
        return set;
    }
}
