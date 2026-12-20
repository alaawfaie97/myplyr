package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import com.myplyr.mobile.i18n.T;

/**
 * Unified local & indexed global search engine for the Home screen.
 *
 * <p>Searches across Saved Links ({@link LinkStore}), active IPTV FTS5 catalogs
 * ({@link IptvFtsStore} + {@link IptvStore}), Stremio Continue Watching &amp; Watchlist
 * ({@link StremioStore}), Watch History ({@link HistoryStore}), and Downloads
 * ({@link DownloadStore}) with consistent Arabic normalization, AdultGate filtering,
 * Arabic edition isolation, relevance ranking, deduplication, and result capping.</p>
 */
public final class UnifiedSearchEngine {

    public static final int MAX_RESULTS = 40;
    public static final int IPTV_FETCH_PER_SUB_LIMIT = 80;

    public static final int RANK_EXACT = 0;
    public static final int RANK_PREFIX = 1;
    public static final int RANK_TOKEN = 2;
    public static final int RANK_SUBSTRING = 3;
    public static final int RANK_SECONDARY = 4;
    public static final int RANK_NO_MATCH = -1;

    private static final String PREFS_ADULT = "myplyr_adult";
    private static final String KEY_ADULT_CATS = "adult_cat_ids";
    private static final Pattern ARABIC_LETTERS = Pattern.compile(
            "[\\u0621-\\u064A\\u066E-\\u06D3\\u06FA-\\u06FF\\uFB50-\\uFDFF\\uFE70-\\uFEFF]");

    private UnifiedSearchEngine() {
    }

    /** Supported source filters for unified Home search. */
    public enum SearchSource {
        ALL,
        LINKS,
        IPTV,
        STREMIO,
        HISTORY,
        DOWNLOADS
    }

    /** Immutable search hit carrying display metadata and 1-tap launch fields. */
    public static final class SearchResult {
        @NonNull public final String id;
        @NonNull public final SearchSource source;
        @NonNull public final String title;
        @NonNull public final String subtitle;
        @NonNull public final String badge;
        @NonNull public final String posterUrl;
        public final int progressPct;

        @NonNull public final String url;
        @NonNull public final String localPath;
        public final long resumePosMs;
        public final long subId;
        @NonNull public final String channelId;
        @NonNull public final String epgId;
        @NonNull public final String iptvType;
        @NonNull public final String iptvItemId;
        @NonNull public final String stremioMetaId;
        @NonNull public final String stremioMetaType;

        public final long linkEntryId;
        @NonNull public final String categoryId;
        @NonNull public final String iptvServer;
        @NonNull public final String iptvUsername;
        @NonNull public final String iptvPassword;
        @NonNull public final List<String> mirrors;
        public final int stremioSeason;
        public final int stremioEpisode;
        @NonNull public final String historyKey;
        @NonNull public final String seriesName;
        @NonNull public final String seasonStr;
        @NonNull public final String epNumStr;
        public final long timestampMs;
        public final int matchRank;

        private SearchResult(@NonNull Builder b) {
            this.id = nonNull(b.id);
            this.source = b.source != null ? b.source : SearchSource.LINKS;
            this.title = nonNull(b.title);
            this.subtitle = nonNull(b.subtitle);
            this.badge = nonNull(b.badge);
            this.posterUrl = nonNull(b.posterUrl);
            this.progressPct = clampPct(b.progressPct);
            this.url = nonNull(b.url);
            this.localPath = nonNull(b.localPath);
            this.resumePosMs = Math.max(0L, b.resumePosMs);
            this.subId = b.subId;
            this.channelId = nonNull(b.channelId);
            this.epgId = nonNull(b.epgId);
            this.iptvType = nonNull(b.iptvType);
            this.iptvItemId = nonNull(b.iptvItemId);
            this.stremioMetaId = nonNull(b.stremioMetaId);
            this.stremioMetaType = nonNull(b.stremioMetaType);
            this.linkEntryId = b.linkEntryId;
            this.categoryId = nonNull(b.categoryId);
            this.iptvServer = nonNull(b.iptvServer);
            this.iptvUsername = nonNull(b.iptvUsername);
            this.iptvPassword = nonNull(b.iptvPassword);
            this.mirrors = b.mirrors == null || b.mirrors.isEmpty()
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(b.mirrors));
            this.stremioSeason = Math.max(0, b.stremioSeason);
            this.stremioEpisode = Math.max(0, b.stremioEpisode);
            this.historyKey = nonNull(b.historyKey);
            this.seriesName = nonNull(b.seriesName);
            this.seasonStr = nonNull(b.seasonStr);
            this.epNumStr = nonNull(b.epNumStr);
            this.timestampMs = Math.max(0L, b.timestampMs);
            this.matchRank = b.matchRank;
        }

        @NonNull
        public SearchResult withMatchRank(int newRank) {
            return new Builder(this).matchRank(newRank).build();
        }

        public static final class Builder {
            private String id;
            private SearchSource source;
            private String title;
            private String subtitle = "";
            private String badge = "";
            private String posterUrl = "";
            private int progressPct = 0;
            private String url = "";
            private String localPath = "";
            private long resumePosMs = 0L;
            private long subId = -1L;
            private String channelId = "";
            private String epgId = "";
            private String iptvType = "";
            private String iptvItemId = "";
            private String stremioMetaId = "";
            private String stremioMetaType = "";
            private long linkEntryId = -1L;
            private String categoryId = "";
            private String iptvServer = "";
            private String iptvUsername = "";
            private String iptvPassword = "";
            private List<String> mirrors = Collections.emptyList();
            private int stremioSeason = 0;
            private int stremioEpisode = 0;
            private String historyKey = "";
            private String seriesName = "";
            private String seasonStr = "";
            private String epNumStr = "";
            private long timestampMs = 0L;
            private int matchRank = RANK_SUBSTRING;

            public Builder(@NonNull String id, @NonNull SearchSource source, @NonNull String title) {
                this.id = id;
                this.source = source;
                this.title = title;
            }

            public Builder(@NonNull SearchResult other) {
                this.id = other.id;
                this.source = other.source;
                this.title = other.title;
                this.subtitle = other.subtitle;
                this.badge = other.badge;
                this.posterUrl = other.posterUrl;
                this.progressPct = other.progressPct;
                this.url = other.url;
                this.localPath = other.localPath;
                this.resumePosMs = other.resumePosMs;
                this.subId = other.subId;
                this.channelId = other.channelId;
                this.epgId = other.epgId;
                this.iptvType = other.iptvType;
                this.iptvItemId = other.iptvItemId;
                this.stremioMetaId = other.stremioMetaId;
                this.stremioMetaType = other.stremioMetaType;
                this.linkEntryId = other.linkEntryId;
                this.categoryId = other.categoryId;
                this.iptvServer = other.iptvServer;
                this.iptvUsername = other.iptvUsername;
                this.iptvPassword = other.iptvPassword;
                this.mirrors = other.mirrors;
                this.stremioSeason = other.stremioSeason;
                this.stremioEpisode = other.stremioEpisode;
                this.historyKey = other.historyKey;
                this.seriesName = other.seriesName;
                this.seasonStr = other.seasonStr;
                this.epNumStr = other.epNumStr;
                this.timestampMs = other.timestampMs;
                this.matchRank = other.matchRank;
            }

            public Builder subtitle(@Nullable String val) { this.subtitle = nonNull(val); return this; }
            public Builder badge(@Nullable String val) { this.badge = nonNull(val); return this; }
            public Builder posterUrl(@Nullable String val) { this.posterUrl = nonNull(val); return this; }
            public Builder progressPct(int val) { this.progressPct = clampPct(val); return this; }
            public Builder url(@Nullable String val) { this.url = nonNull(val); return this; }
            public Builder localPath(@Nullable String val) { this.localPath = nonNull(val); return this; }
            public Builder resumePosMs(long val) { this.resumePosMs = Math.max(0L, val); return this; }
            public Builder subId(long val) { this.subId = val; return this; }
            public Builder channelId(@Nullable String val) { this.channelId = nonNull(val); return this; }
            public Builder epgId(@Nullable String val) { this.epgId = nonNull(val); return this; }
            public Builder iptvType(@Nullable String val) { this.iptvType = nonNull(val); return this; }
            public Builder iptvItemId(@Nullable String val) { this.iptvItemId = nonNull(val); return this; }
            public Builder stremioMetaId(@Nullable String val) { this.stremioMetaId = nonNull(val); return this; }
            public Builder stremioMetaType(@Nullable String val) { this.stremioMetaType = nonNull(val); return this; }
            public Builder linkEntryId(long val) { this.linkEntryId = val; return this; }
            public Builder categoryId(@Nullable String val) { this.categoryId = nonNull(val); return this; }
            public Builder iptvServer(@Nullable String val) { this.iptvServer = nonNull(val); return this; }
            public Builder iptvUsername(@Nullable String val) { this.iptvUsername = nonNull(val); return this; }
            public Builder iptvPassword(@Nullable String val) { this.iptvPassword = nonNull(val); return this; }
            public Builder mirrors(@Nullable List<String> val) {
                this.mirrors = val != null ? new ArrayList<>(val) : Collections.emptyList();
                return this;
            }
            public Builder stremioSeason(int val) { this.stremioSeason = val; return this; }
            public Builder stremioEpisode(int val) { this.stremioEpisode = val; return this; }
            public Builder historyKey(@Nullable String val) { this.historyKey = nonNull(val); return this; }
            public Builder seriesName(@Nullable String val) { this.seriesName = nonNull(val); return this; }
            public Builder seasonStr(@Nullable String val) { this.seasonStr = nonNull(val); return this; }
            public Builder epNumStr(@Nullable String val) { this.epNumStr = nonNull(val); return this; }
            public Builder timestampMs(long val) { this.timestampMs = Math.max(0L, val); return this; }
            public Builder matchRank(int val) { this.matchRank = val; return this; }

            @NonNull
            public SearchResult build() {
                return new SearchResult(this);
            }
        }
    }

    /** Immutable search response containing filtered results and per-source match counts. */
    public static final class SearchResponse {
        @NonNull public final List<SearchResult> results;
        @NonNull public final Map<SearchSource, Integer> countsBySource;
        public final int totalMatches;

        public SearchResponse(@NonNull List<SearchResult> results,
                              @NonNull Map<SearchSource, Integer> countsBySource) {
            this.results = Collections.unmodifiableList(new ArrayList<>(results));
            EnumMap<SearchSource, Integer> map = new EnumMap<>(SearchSource.class);
            for (SearchSource s : SearchSource.values()) {
                Integer c = countsBySource.get(s);
                map.put(s, c != null ? Math.max(0, c) : 0);
            }
            this.countsBySource = Collections.unmodifiableMap(map);
            Integer allCount = this.countsBySource.get(SearchSource.ALL);
            this.totalMatches = allCount != null ? allCount : 0;
        }

        @NonNull
        public static SearchResponse empty() {
            EnumMap<SearchSource, Integer> emptyCounts = new EnumMap<>(SearchSource.class);
            for (SearchSource s : SearchSource.values()) {
                emptyCounts.put(s, 0);
            }
            return new SearchResponse(Collections.emptyList(), emptyCounts);
        }
    }

    /**
     * Persistent store for up to 6 recent Home search queries, deduped and ordered most-recent first.
     */
    public static final class RecentSearchStore {
        public static final String PREFS_NAME = "myplyr_home_search";
        public static final int MAX_RECENT = 6;
        private static final String KEY_RECENT_QUERIES = "recent_queries";

        private static volatile RecentSearchStore instance;
        private final SharedPreferences prefs;

        private RecentSearchStore(@NonNull SharedPreferences prefs) {
            this.prefs = prefs;
        }

        @NonNull
        public static RecentSearchStore get(@NonNull Context context) {
            Context app = context.getApplicationContext();
            Context target = app != null ? app : context;
            SharedPreferences sp = target.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            RecentSearchStore local = instance;
            if (local == null || local.prefs != sp) {
                synchronized (RecentSearchStore.class) {
                    local = instance;
                    if (local == null || local.prefs != sp) {
                        local = new RecentSearchStore(sp);
                        instance = local;
                    }
                }
            }
            return local;
        }

        @NonNull
        public static RecentSearchStore createForTesting(@NonNull SharedPreferences prefs) {
            return new RecentSearchStore(prefs);
        }

        @NonNull
        public synchronized List<String> getRecent() {
            List<String> out = new ArrayList<>();
            String raw = prefs.getString(KEY_RECENT_QUERIES, "[]");
            if (raw == null || raw.trim().isEmpty()) {
                return Collections.emptyList();
            }
            try {
                JSONArray arr = new JSONArray(raw);
                Set<String> seenLower = new HashSet<>();
                for (int i = 0; i < arr.length() && out.size() < MAX_RECENT; i++) {
                    String q = arr.optString(i, "").trim();
                    if (!q.isEmpty() && seenLower.add(q.toLowerCase(Locale.ROOT))) {
                        out.add(q);
                    }
                }
            } catch (Throwable ignored) {
            }
            return Collections.unmodifiableList(out);
        }

        public synchronized void add(@Nullable String query) {
            if (query == null) return;
            String trimmed = query.trim();
            if (trimmed.isEmpty()) return;

            List<String> next = new ArrayList<>(MAX_RECENT);
            next.add(trimmed);
            String targetLower = trimmed.toLowerCase(Locale.ROOT);
            for (String existing : getRecent()) {
                if (next.size() >= MAX_RECENT) break;
                if (!existing.toLowerCase(Locale.ROOT).equals(targetLower)) {
                    next.add(existing);
                }
            }
            saveLocked(next);
        }

        public synchronized void remove(@Nullable String query) {
            if (query == null) return;
            String trimmed = query.trim();
            if (trimmed.isEmpty()) return;
            String targetLower = trimmed.toLowerCase(Locale.ROOT);

            List<String> current = getRecent();
            List<String> next = new ArrayList<>(current.size());
            boolean changed = false;
            for (String existing : current) {
                if (existing.toLowerCase(Locale.ROOT).equals(targetLower)) {
                    changed = true;
                } else {
                    next.add(existing);
                }
            }
            if (changed) {
                saveLocked(next);
            }
        }

        public synchronized void clear() {
            prefs.edit().putString(KEY_RECENT_QUERIES, "[]").apply();
        }

        private void saveLocked(@NonNull List<String> queries) {
            JSONArray arr = new JSONArray();
            for (String q : queries) {
                arr.put(q);
            }
            prefs.edit().putString(KEY_RECENT_QUERIES, arr.toString()).apply();
        }
    }

    // =========================================================================
    // Public Search Entry Points (Context-backed)
    // =========================================================================

    @NonNull
    public static List<SearchResult> search(@NonNull Context context,
                                            @Nullable String query,
                                            @Nullable SearchSource filter) {
        return searchWithCounts(context, query, filter).results;
    }

    @NonNull
    public static SearchResponse searchWithCounts(@NonNull Context context,
                                                  @Nullable String query,
                                                  @Nullable SearchSource filter) {
        String normQ = normalizeText(query);
        if (normQ.isEmpty()) {
            return SearchResponse.empty();
        }

        boolean arabicEdition = ArabicContent.enabled();
        boolean adultEnabled = false;
        try {
            adultEnabled = AdultGate.isOn(context);
        } catch (Throwable ignored) {
        }

        List<JSONObject> linkItems = safeLoadLinks(context);
        List<JSONObject> historyItems = safeLoadHistory(context);
        List<JSONObject> downloadItems = safeLoadDownloads(context);

        List<StremioModels.MetaPreview> stremioLibrary = Collections.emptyList();
        List<StremioModels.ContinueWatchingItem> stremioCw = Collections.emptyList();
        try {
            StremioStore stremioStore = StremioStore.get(context);
            stremioLibrary = stremioStore.getLibrary();
            stremioCw = stremioStore.getContinueWatching();
        } catch (Throwable ignored) {
        }

        Map<String, HistoryProgressRef> historyProgressMap = buildHistoryProgressMap(historyItems);

        List<SearchResult> linkHits = collectLinkHits(query, adultEnabled, linkItems);
        List<SearchResult> historyHits = collectHistoryHits(query, adultEnabled, historyItems);
        List<SearchResult> downloadHits = collectDownloadHits(query, adultEnabled, downloadItems, historyProgressMap);
        List<SearchResult> stremioHits = collectStremioHits(query, adultEnabled, stremioLibrary, stremioCw);
        List<SearchResult> iptvHits = collectIptvHitsFromStore(
                context, query, arabicEdition, adultEnabled, historyProgressMap);

        return assembleResponse(
                filter != null ? filter : SearchSource.ALL,
                linkHits,
                iptvHits,
                stremioHits,
                historyHits,
                downloadHits,
                MAX_RESULTS
        );
    }

    // =========================================================================
    // Pure In-Memory Search Helpers (Deterministic & JVM Unit-Testable)
    // =========================================================================

    @NonNull
    public static List<SearchResult> searchAllInMemory(
            @Nullable String query,
            @Nullable SearchSource filter,
            boolean arabicEditionOnly,
            boolean adultEnabled,
            @Nullable List<JSONObject> linkItems,
            @Nullable List<IptvModels.Item> iptvItems,
            long iptvSubId,
            @Nullable Set<String> adultCategoryIds,
            @Nullable Set<String> arabicCategoryIds,
            @Nullable List<StremioModels.MetaPreview> stremioLibrary,
            @Nullable List<StremioModels.ContinueWatchingItem> stremioContinueWatching,
            @Nullable List<JSONObject> historyItems,
            @Nullable List<JSONObject> downloadItems) {
        return searchInMemoryWithCounts(
                query, filter, arabicEditionOnly, adultEnabled,
                linkItems, iptvItems, iptvSubId, adultCategoryIds, arabicCategoryIds,
                stremioLibrary, stremioContinueWatching, historyItems, downloadItems
        ).results;
    }

    @NonNull
    public static SearchResponse searchInMemoryWithCounts(
            @Nullable String query,
            @Nullable SearchSource filter,
            boolean arabicEditionOnly,
            boolean adultEnabled,
            @Nullable List<JSONObject> linkItems,
            @Nullable List<IptvModels.Item> iptvItems,
            long iptvSubId,
            @Nullable Set<String> adultCategoryIds,
            @Nullable Set<String> arabicCategoryIds,
            @Nullable List<StremioModels.MetaPreview> stremioLibrary,
            @Nullable List<StremioModels.ContinueWatchingItem> stremioContinueWatching,
            @Nullable List<JSONObject> historyItems,
            @Nullable List<JSONObject> downloadItems) {
        String normQ = normalizeText(query);
        if (normQ.isEmpty()) {
            return SearchResponse.empty();
        }

        Map<String, HistoryProgressRef> historyProgressMap = buildHistoryProgressMap(historyItems);

        List<SearchResult> linkHits = collectLinkHits(query, adultEnabled, linkItems);
        List<SearchResult> historyHits = collectHistoryHits(query, adultEnabled, historyItems);
        List<SearchResult> downloadHits = collectDownloadHits(query, adultEnabled, downloadItems, historyProgressMap);
        List<SearchResult> stremioHits = collectStremioHits(query, adultEnabled, stremioLibrary, stremioContinueWatching);
        List<SearchResult> iptvHits = collectIptvHitsInMemory(
                query, arabicEditionOnly, adultEnabled, iptvItems, iptvSubId,
                "", "", "", "", Collections.emptyList(),
                adultCategoryIds, arabicCategoryIds, historyProgressMap
        );

        return assembleResponse(
                filter != null ? filter : SearchSource.ALL,
                linkHits,
                iptvHits,
                stremioHits,
                historyHits,
                downloadHits,
                MAX_RESULTS
        );
    }

    // =========================================================================
    // Normalization, Adult / Arabic Isolation & Ranking
    // =========================================================================

    @NonNull
    public static String normalizeText(@Nullable String s) {
        return IptvFtsStore.normalizeText(s);
    }

    public static boolean isAdult(@Nullable Context ctx,
                                  @Nullable String title,
                                  @Nullable String categoryId,
                                  long subId) {
        if (AdultGate.isAdultName(title)) {
            return true;
        }
        if (ctx != null && categoryId != null && !categoryId.trim().isEmpty()) {
            String cat = categoryId.trim();
            if (AdultGate.isAdultCategory(ctx, cat)) {
                return true;
            }
            if (subId > 0L) {
                try {
                    SharedPreferences sp = ctx.getApplicationContext()
                            .getSharedPreferences(PREFS_ADULT, Context.MODE_PRIVATE);
                    Set<String> set = sp.getStringSet(KEY_ADULT_CATS + "_" + subId, null);
                    if (set != null && set.contains(cat)) {
                        return true;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return false;
    }

    public static boolean isAdult(@Nullable String title,
                                  @Nullable String categoryId,
                                  @Nullable Set<String> adultCategoryIds) {
        if (AdultGate.isAdultName(title)) {
            return true;
        }
        if (categoryId != null && adultCategoryIds != null) {
            return adultCategoryIds.contains(categoryId.trim());
        }
        return false;
    }

    public static boolean isArabicItemForEdition(@Nullable String section,
                                                 @Nullable String categoryId,
                                                 @Nullable String name,
                                                 @Nullable Set<String> arabicCategoryIds) {
        String n = name == null ? "" : name.trim();
        if (!n.isEmpty()) {
            if (ARABIC_LETTERS.matcher(n).find()) return true;
            if (ArabicContent.hasArabicMark(n)) return true;
            String up = n.toUpperCase(Locale.ROOT);
            if (up.startsWith("AR ") || up.startsWith("AR:") || up.startsWith("AR-")
                    || up.startsWith("AR|") || up.startsWith("4K-AR") || up.startsWith("8K-AR")) {
                return true;
            }
            if (up.contains(" ARABIC")) return true;
        }
        if (categoryId != null && !categoryId.isEmpty()) {
            if (arabicCategoryIds != null && arabicCategoryIds.contains(categoryId)) {
                return true;
            }
            try {
                if (ArabicContent.enabled() && ArabicContent.arabicCategoryIds(section).contains(categoryId)) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    /**
     * Computes deterministic relevance rank for an item against {@code query}:
     * <ol>
     *   <li>{@link #RANK_EXACT} (0): normalized title equals normalized query</li>
     *   <li>{@link #RANK_PREFIX} (1): normalized title starts with normalized query</li>
     *   <li>{@link #RANK_TOKEN} (2): every query token starts a word/token in title</li>
     *   <li>{@link #RANK_SUBSTRING} (3): normalized title contains normalized query</li>
     *   <li>{@link #RANK_SECONDARY} (4): subtitle or extra URL matches query</li>
     *   <li>{@link #RANK_NO_MATCH} (-1): no match</li>
     * </ol>
     */
    public static int computeMatchRank(@Nullable String rawTitle,
                                       @Nullable String cleanTitle,
                                       @Nullable String subtitle,
                                       @Nullable String extraUrl,
                                       @Nullable String query) {
        String normQ = collapseSpaces(normalizeText(query));
        if (normQ.isEmpty()) {
            return RANK_NO_MATCH;
        }
        List<String> qTokens = tokenizeNormalized(normQ);
        String joinedQ = joinTokens(qTokens);

        int bestTitleRank = RANK_NO_MATCH;
        String[] titleCandidates = new String[]{cleanTitle, rawTitle};
        for (String candidate : titleCandidates) {
            if (candidate == null || candidate.trim().isEmpty()) continue;
            int r = computeSingleTextRank(candidate, normQ, qTokens, joinedQ);
            if (r != RANK_NO_MATCH && (bestTitleRank == RANK_NO_MATCH || r < bestTitleRank)) {
                bestTitleRank = r;
                if (bestTitleRank == RANK_EXACT) {
                    return RANK_EXACT;
                }
            }
        }
        if (bestTitleRank != RANK_NO_MATCH) {
            return bestTitleRank;
        }

        if (subtitle != null && !subtitle.trim().isEmpty()) {
            if (computeSingleTextRank(subtitle, normQ, qTokens, joinedQ) != RANK_NO_MATCH) {
                return RANK_SECONDARY;
            }
        }
        if (extraUrl != null && !extraUrl.trim().isEmpty()) {
            String normUrl = collapseSpaces(normalizeText(extraUrl));
            if (normUrl.contains(normQ)) {
                return RANK_SECONDARY;
            }
        }
        return RANK_NO_MATCH;
    }

    private static int computeSingleTextRank(@NonNull String text,
                                             @NonNull String normQ,
                                             @NonNull List<String> qTokens,
                                             @NonNull String joinedQ) {
        String normT = collapseSpaces(normalizeText(text));
        if (normT.isEmpty()) return RANK_NO_MATCH;

        List<String> tTokens = tokenizeNormalized(normT);
        String joinedT = joinTokens(tTokens);

        if (normT.equals(normQ) || (!joinedQ.isEmpty() && joinedT.equals(joinedQ))) {
            return RANK_EXACT;
        }
        if (normT.startsWith(normQ) || (!joinedQ.isEmpty() && joinedT.startsWith(joinedQ))) {
            return RANK_PREFIX;
        }
        if (!qTokens.isEmpty() && allQueryTokensMatchWordPrefixes(qTokens, tTokens)) {
            return RANK_TOKEN;
        }
        if (normT.contains(normQ) || (!joinedQ.isEmpty() && joinedT.contains(joinedQ))) {
            return RANK_SUBSTRING;
        }
        return RANK_NO_MATCH;
    }

    private static boolean allQueryTokensMatchWordPrefixes(@NonNull List<String> qTokens,
                                                           @NonNull List<String> tTokens) {
        if (tTokens.isEmpty()) return false;
        for (String qt : qTokens) {
            boolean matched = false;
            for (String tt : tTokens) {
                if (tt.startsWith(qt)) {
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                return false;
            }
        }
        return true;
    }

    @NonNull
    public static List<SearchResult> rankAndDeduplicate(@Nullable List<SearchResult> candidates,
                                                        int maxResults) {
        if (candidates == null || candidates.isEmpty() || maxResults <= 0) {
            return Collections.emptyList();
        }
        List<SearchResult> sorted = new ArrayList<>(candidates);
        sortSearchResultsInPlace(sorted);

        Map<String, SearchResult> deduped = new LinkedHashMap<>(sorted.size());
        for (SearchResult item : sorted) {
            if (item == null) continue;
            String key = crossSourceDedupKey(item);
            SearchResult existing = deduped.get(key);
            if (existing == null || shouldPreferDuplicate(item, existing)) {
                deduped.put(key, item);
            }
            if (deduped.size() >= maxResults) {
                break;
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(deduped.values()));
    }

    // =========================================================================
    // Source Collectors
    // =========================================================================

    @NonNull
    private static List<SearchResult> collectLinkHits(@Nullable String query,
                                                      boolean adultEnabled,
                                                      @Nullable List<JSONObject> linkItems) {
        if (linkItems == null || linkItems.isEmpty()) return Collections.emptyList();
        List<SearchResult> out = new ArrayList<>();
        for (int i = 0; i < linkItems.size(); i++) {
            JSONObject o = linkItems.get(i);
            if (o == null) continue;
            String rawName = o.optString("name", "").trim();
            String url = o.optString("url", "").trim();
            String displayName = !rawName.isEmpty() ? rawName : LinkStore.autoName(url);
            if (displayName.isEmpty() && url.isEmpty()) continue;
            if (!adultEnabled && isAdult(displayName, null, (Set<String>) null)) continue;

            EpisodeTitleHelper.EpisodeDisplay disp = EpisodeTitleHelper.resolve(displayName, null, null, null);
            String cleanTitle = !disp.canonicalTitle().isEmpty() ? disp.canonicalTitle() : displayName;

            long pos = Math.max(0L, o.optLong("pos", 0L));
            long dur = Math.max(0L, o.optLong("dur", 0L));
            int pct = computeProgressPct(pos, dur);
            String quality = LinkAdapter.getQualityBadge(displayName, url);
            String subtitle = buildProgressSubtitle(pos, dur, pct, hostOf(url));

            int rank = computeMatchRank(displayName, cleanTitle, subtitle, url, query);
            if (rank == RANK_NO_MATCH) continue;

            long id = o.optLong("id", -1L);
            String idKey = id > 0L ? String.valueOf(id) : ("idx_" + i);
            String badge = (quality != null && !quality.isEmpty())
                    ? quality
                    : (disp.isEpisode ? T.tr("مسلسل", "Series") : "");

            out.add(new SearchResult.Builder("link_" + idKey, SearchSource.LINKS, displayName)
                    .subtitle(subtitle)
                    .badge(badge)
                    .progressPct(pct)
                    .url(url)
                    .resumePosMs(pos)
                    .linkEntryId(id)
                    .seriesName(disp.seriesName)
                    .seasonStr(disp.seasonNum > 0 ? String.valueOf(disp.seasonNum) : "")
                    .epNumStr(disp.episodeNum > 0 ? String.valueOf(disp.episodeNum) : "")
                    .timestampMs(o.optLong("ts", 0L))
                    .matchRank(rank)
                    .build());
        }
        return deduplicateWithinSource(out);
    }

    @NonNull
    private static List<SearchResult> collectHistoryHits(@Nullable String query,
                                                         boolean adultEnabled,
                                                         @Nullable List<JSONObject> historyItems) {
        if (historyItems == null || historyItems.isEmpty()) return Collections.emptyList();
        List<SearchResult> out = new ArrayList<>();
        for (int i = 0; i < historyItems.size(); i++) {
            JSONObject o = historyItems.get(i);
            if (o == null) continue;
            String rawTitle = o.optString("title", "").trim();
            String url = o.optString("url", "").trim();
            if (rawTitle.isEmpty() && url.isEmpty()) continue;

            String series = o.optString("series", "").trim();
            String season = o.optString("season", "").trim();
            String epNum = o.optString("epNum", "").trim();
            String key = o.optString("key", "").trim();
            String type = o.optString("type", "video").trim();

            EpisodeTitleHelper.EpisodeDisplay disp = EpisodeTitleHelper.resolve(rawTitle, series, season, epNum);
            String cleanTitle = !disp.canonicalTitle().isEmpty() ? disp.canonicalTitle()
                    : (!rawTitle.isEmpty() ? rawTitle : LinkStore.autoName(url));

            if (!adultEnabled && (isAdult(rawTitle, null, (Set<String>) null)
                    || isAdult(cleanTitle, null, (Set<String>) null))) {
                continue;
            }

            long pos = Math.max(0L, o.optLong("pos", 0L));
            long dur = Math.max(0L, o.optLong("dur", 0L));
            int pct = computeProgressPct(pos, dur);

            String subtitle;
            if ("live".equalsIgnoreCase(type)) {
                subtitle = T.tr("بث مباشر", "Live stream");
            } else {
                String epBadge = disp.arabicBadge();
                String progSub = buildProgressSubtitle(pos, dur, pct, "");
                subtitle = joinNonEmpty(epBadge, progSub);
                if (subtitle.isEmpty()) {
                    subtitle = hostOf(url);
                }
            }

            int rank = computeMatchRank(rawTitle, cleanTitle, joinNonEmpty(series, subtitle), url, query);
            if (rank == RANK_NO_MATCH) continue;

            long id = o.optLong("id", -1L);
            String idKey = id > 0L ? String.valueOf(id) : ("idx_" + i);
            String badge = "";
            if ("live".equalsIgnoreCase(type)) badge = T.tr("مباشر", "Live");
            else if ("series".equalsIgnoreCase(type) || disp.isEpisode) badge = T.tr("مسلسل", "Series");
            else if ("vod".equalsIgnoreCase(type)) badge = T.tr("فيلم", "Movie");

            out.add(new SearchResult.Builder("hist_" + idKey, SearchSource.HISTORY, cleanTitle)
                    .subtitle(subtitle)
                    .badge(badge)
                    .posterUrl(o.optString("iconUrl", "").trim())
                    .progressPct(pct)
                    .url(url)
                    .resumePosMs(pos)
                    .historyKey(key)
                    .seriesName(!series.isEmpty() ? series : disp.seriesName)
                    .seasonStr(!season.isEmpty() ? season : (disp.seasonNum > 0 ? String.valueOf(disp.seasonNum) : ""))
                    .epNumStr(!epNum.isEmpty() ? epNum : (disp.episodeNum > 0 ? String.valueOf(disp.episodeNum) : ""))
                    .timestampMs(o.optLong("ts", 0L))
                    .matchRank(rank)
                    .build());
        }
        return deduplicateWithinSource(out);
    }

    @NonNull
    private static List<SearchResult> collectDownloadHits(@Nullable String query,
                                                          boolean adultEnabled,
                                                          @Nullable List<JSONObject> downloadItems,
                                                          @NonNull Map<String, HistoryProgressRef> historyProgressMap) {
        if (downloadItems == null || downloadItems.isEmpty()) return Collections.emptyList();
        List<SearchResult> out = new ArrayList<>();
        for (int i = 0; i < downloadItems.size(); i++) {
            JSONObject o = downloadItems.get(i);
            if (o == null) continue;
            String title = o.optString("title", "").trim();
            String url = o.optString("url", "").trim();
            String localUri = o.optString("localUri", "").trim();
            String filePath = o.optString("filePath", "").trim();
            if (title.isEmpty() && url.isEmpty() && filePath.isEmpty()) continue;
            if (title.isEmpty()) title = LinkStore.autoName(url);
            if (!adultEnabled && isAdult(title, null, (Set<String>) null)) continue;

            int status = o.optInt("status", DownloadStore.STATUS_PENDING);
            long totalBytes = Math.max(0L, o.optLong("totalBytes", 0L));
            long downloadedBytes = Math.max(0L, o.optLong("downloadedBytes", 0L));
            String series = o.optString("series", "").trim();
            String ep = o.optString("ep", "").trim();

            String statusText;
            String badge;
            if (status == DownloadStore.STATUS_SUCCESSFUL) {
                badge = T.tr("مكتمل", "Complete");
                statusText = totalBytes > 0L ? formatBytes(totalBytes) : T.tr("جاهز أوفلاين", "Ready offline");
            } else if (status == DownloadStore.STATUS_PAUSED) {
                badge = T.tr("متوقف", "Paused");
                statusText = T.tr("متوقف مؤقتاً", "Temporarily paused");
            } else if (status == DownloadStore.STATUS_FAILED) {
                badge = T.tr("فشل", "Failed");
                statusText = T.tr("فشل التحميل", "Download failed");
            } else {
                badge = T.tr("نشط", "Active");
                int dlPct = o.optInt("pct", -1);
                if (dlPct < 0 && totalBytes > 0L && downloadedBytes > 0L) {
                    dlPct = (int) Math.min(100L, (downloadedBytes * 100L) / totalBytes);
                }
                statusText = dlPct >= 0 ? (T.tr("جاري التحميل ", "Downloading ") + dlPct + "%") : T.tr("جاري التحميل", "Downloading");
            }

            HistoryProgressRef prog = findDownloadHistoryProgress(historyProgressMap, url, localUri, filePath);
            int watchPct = (status == DownloadStore.STATUS_SUCCESSFUL && prog != null) ? prog.progressPct : 0;
            long resumePos = (status == DownloadStore.STATUS_SUCCESSFUL && prog != null) ? prog.resumePosMs : 0L;

            String subtitle = joinNonEmpty(statusText, watchPct > 0 ? (watchPct + T.tr("% مشاهدة", "% watched")) : "");
            int rank = computeMatchRank(title, title, joinNonEmpty(series, subtitle), url, query);
            if (rank == RANK_NO_MATCH) continue;

            long dlId = o.optLong("downloadId", o.optLong("id", -1L));
            String idKey = dlId > 0L ? String.valueOf(dlId) : ("idx_" + i);
            String playUrl = !localUri.isEmpty() ? localUri : url;

            out.add(new SearchResult.Builder("dl_" + idKey, SearchSource.DOWNLOADS, title)
                    .subtitle(subtitle)
                    .badge(badge)
                    .posterUrl(o.optString("iconUrl", "").trim())
                    .progressPct(watchPct)
                    .url(playUrl)
                    .localPath(filePath)
                    .resumePosMs(resumePos)
                    .seriesName(series)
                    .epNumStr(ep)
                    .historyKey((!series.isEmpty() && !ep.isEmpty()) ? (series + "|" + ep) : "")
                    .timestampMs(Math.max(o.optLong("updatedTs", 0L), o.optLong("addedTs", 0L)))
                    .matchRank(rank)
                    .build());
        }
        return deduplicateWithinSource(out);
    }

    @NonNull
    private static List<SearchResult> collectStremioHits(
            @Nullable String query,
            boolean adultEnabled,
            @Nullable List<StremioModels.MetaPreview> stremioLibrary,
            @Nullable List<StremioModels.ContinueWatchingItem> stremioCw) {
        List<SearchResult> out = new ArrayList<>();

        // Process Continue Watching first so watch progress & resume position win on dedup.
        if (stremioCw != null) {
            for (StremioModels.ContinueWatchingItem cw : stremioCw) {
                if (cw == null) continue;
                String title = !cw.title.isEmpty() ? cw.title : cw.stremioId;
                if (title.isEmpty()) continue;
                if (!adultEnabled && isAdult(title, null, (Set<String>) null)) continue;

                int pct = cw.progressPercent();
                String epCode = cw.shortEpisodeCode();
                String progText = pct > 0 ? (pct + "%") : "";
                String subtitle = joinNonEmpty(epCode, progText, cw.streamName);
                if (subtitle.isEmpty()) {
                    subtitle = "series".equalsIgnoreCase(cw.type) ? T.tr("مسلسل", "Series") : T.tr("فيلم", "Movie");
                }

                int rank = computeMatchRank(title, title, subtitle, "", query);
                if (rank == RANK_NO_MATCH) continue;

                String metaId = !cw.imdbId.isEmpty()
                        ? cw.imdbId
                        : StremioModels.parseContentId(cw.stremioId).baseId;
                String metaType = !cw.type.isEmpty() ? cw.type : "movie";
                String badge = "series".equalsIgnoreCase(metaType) ? T.tr("مسلسل", "Series") : T.tr("فيلم", "Movie");

                out.add(new SearchResult.Builder(
                        "stremio_" + metaType + "_" + metaId,
                        SearchSource.STREMIO,
                        title)
                        .subtitle(subtitle)
                        .badge(badge)
                        .posterUrl(cw.poster)
                        .progressPct(pct)
                        .resumePosMs(cw.posMs)
                        .stremioMetaId(metaId)
                        .stremioMetaType(metaType)
                        .stremioSeason(cw.season)
                        .stremioEpisode(cw.episode)
                        .timestampMs(cw.updatedAtMs)
                        .matchRank(rank)
                        .build());
            }
        }

        if (stremioLibrary != null) {
            for (StremioModels.MetaPreview meta : stremioLibrary) {
                if (meta == null) continue;
                String title = !meta.name.isEmpty() ? meta.name : meta.id;
                if (title.isEmpty()) continue;
                if (!adultEnabled && isAdult(title, null, (Set<String>) null)) continue;

                String year = meta.extractYear();
                String rating = formatValidRating(meta.imdbRating);
                String ratingPart = !rating.isEmpty() ? ("★ " + rating) : "";
                String genrePart = meta.genres.isEmpty() ? "" : meta.genres.get(0);
                String subtitle = joinNonEmpty(year, ratingPart, genrePart);
                if (subtitle.isEmpty()) {
                    subtitle = T.tr("في المكتبة", "In library");
                }

                int rank = computeMatchRank(title, title, joinNonEmpty(subtitle, joinTokens(meta.genres)), "", query);
                if (rank == RANK_NO_MATCH) continue;

                String metaType = !meta.type.isEmpty() ? meta.type : "movie";
                String badge = "series".equalsIgnoreCase(metaType) ? T.tr("مسلسل", "Series") : T.tr("فيلم", "Movie");

                out.add(new SearchResult.Builder(
                        "stremio_" + metaType + "_" + meta.id,
                        SearchSource.STREMIO,
                        title)
                        .subtitle(subtitle)
                        .badge(badge)
                        .posterUrl(meta.poster)
                        .stremioMetaId(meta.id)
                        .stremioMetaType(metaType)
                        .matchRank(rank)
                        .build());
            }
        }

        return deduplicateWithinSource(out);
    }

    @NonNull
    private static List<SearchResult> collectIptvHitsFromStore(
            @NonNull Context context,
            @Nullable String query,
            boolean arabicEdition,
            boolean adultEnabled,
            @NonNull Map<String, HistoryProgressRef> historyProgressMap) {
        IptvFtsStore fts = IptvFtsStore.getInstance(context);
        if (fts == null || !fts.isAvailable()) {
            return Collections.emptyList();
        }
        List<JSONObject> subs;
        try {
            subs = new IptvStore(context).getAll();
        } catch (Throwable t) {
            return Collections.emptyList();
        }
        if (subs == null || subs.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> seenSubIds = new HashSet<>();
        List<SearchResult> allHits = new ArrayList<>();
        for (JSONObject sub : subs) {
            if (sub == null) continue;
            long subId = sub.optLong("id", -1L);
            if (subId <= 0L || !seenSubIds.add(subId)) continue;

            List<IptvModels.Item> rawItems;
            try {
                rawItems = fts.searchAllSections(subId, query, IPTV_FETCH_PER_SUB_LIMIT);
            } catch (Throwable t) {
                rawItems = Collections.emptyList();
            }
            if (rawItems == null || rawItems.isEmpty()) continue;

            String subName = sub.optString("name", "").trim();
            String server = sub.optString("server", "").trim();
            String username = sub.optString("username", "").trim();
            String password = sub.optString("password", "");
            List<String> mirrors = IptvStore.resolveSubscriptionMirrors(server, IptvStore.getMirrors(sub));

            Set<String> adultCatIds = loadAdultCatIdsForSub(context, subId);
            allHits.addAll(collectIptvHitsInMemory(
                    query, arabicEdition, adultEnabled, rawItems, subId,
                    subName, server, username, password, mirrors,
                    adultCatIds, null, historyProgressMap
            ));
        }
        return deduplicateWithinSource(allHits);
    }

    @NonNull
    private static List<SearchResult> collectIptvHitsInMemory(
            @Nullable String query,
            boolean arabicEditionOnly,
            boolean adultEnabled,
            @Nullable List<IptvModels.Item> items,
            long subId,
            @NonNull String subName,
            @NonNull String server,
            @NonNull String username,
            @NonNull String password,
            @NonNull List<String> mirrors,
            @Nullable Set<String> adultCategoryIds,
            @Nullable Set<String> arabicCategoryIds,
            @NonNull Map<String, HistoryProgressRef> historyProgressMap) {
        if (items == null || items.isEmpty()) return Collections.emptyList();
        List<SearchResult> out = new ArrayList<>();

        for (int i = 0; i < items.size(); i++) {
            IptvModels.Item item = items.get(i);
            if (item == null || item.name == null || item.name.trim().isEmpty()) continue;

            String section = (item.type != null && !item.type.trim().isEmpty())
                    ? item.type.trim().toLowerCase(Locale.ROOT)
                    : "live";
            if ("movie".equals(section)) section = "vod";

            if (!adultEnabled) {
                if (isAdult(item.name, item.categoryId, adultCategoryIds)) {
                    continue;
                }
            }

            if (arabicEditionOnly) {
                if (!isArabicItemForEdition(section, item.categoryId, item.name, arabicCategoryIds)) {
                    continue;
                }
            }

            IptvTitleFormatter.DisplayInfo fmt = IptvTitleFormatter.format(
                    item.name, item.year, item.rating, null);
            String cleanTitle = !fmt.cleanTitle.isEmpty() ? fmt.cleanTitle : item.name.trim();

            String typeLabel;
            if ("series".equals(section)) {
                typeLabel = T.tr("مسلسل", "Series");
            } else if ("vod".equals(section)) {
                typeLabel = T.tr("فيلم", "Movie");
            } else {
                typeLabel = T.tr("مباشر", "Live");
            }

            String ratingPart = !fmt.formattedRating.isEmpty() ? ("★ " + fmt.formattedRating) : "";
            String subtitle = joinNonEmpty(subName, fmt.year, ratingPart, fmt.tagBadge);
            if (subtitle.isEmpty()) {
                subtitle = typeLabel;
            }

            int rank = computeMatchRank(item.name, cleanTitle, subtitle, item.streamUrl, query);
            if (rank == RANK_NO_MATCH) continue;

            String resolvedUrl = resolveIptvPlayUrl(item, section, server, username, password);
            HistoryProgressRef prog = findIptvHistoryProgress(historyProgressMap, section, item.id, resolvedUrl);
            int pct = prog != null ? prog.progressPct : 0;
            long resumeMs = prog != null ? prog.resumePosMs : 0L;

            String badge = (!fmt.arabicBadge.isEmpty() && !"live".equals(section))
                    ? (typeLabel + " · " + fmt.arabicBadge)
                    : typeLabel;

            String safeItemId = item.id != null ? item.id.trim() : ("idx_" + i);
            out.add(new SearchResult.Builder(
                    "iptv_" + subId + "_" + section + "_" + safeItemId,
                    SearchSource.IPTV,
                    cleanTitle)
                    .subtitle(subtitle)
                    .badge(badge)
                    .posterUrl(item.iconUrl)
                    .progressPct(pct)
                    .url(resolvedUrl)
                    .resumePosMs(resumeMs)
                    .subId(subId)
                    .channelId(safeItemId)
                    .epgId(item.epgChannelId)
                    .iptvType(section)
                    .iptvItemId(safeItemId)
                    .categoryId(item.categoryId)
                    .iptvServer(server)
                    .iptvUsername(username)
                    .iptvPassword(password)
                    .mirrors(mirrors)
                    .historyKey("iptv:" + section + ":" + safeItemId)
                    .timestampMs(item.added > 0L ? item.added * 1000L : 0L)
                    .matchRank(rank)
                    .build());
        }
        return deduplicateWithinSource(out);
    }

    // =========================================================================
    // Response Assembly, Sorting, Deduplication & Formatting Helpers
    // =========================================================================

    @NonNull
    private static SearchResponse assembleResponse(@NonNull SearchSource filter,
                                                   @NonNull List<SearchResult> linkHits,
                                                   @NonNull List<SearchResult> iptvHits,
                                                   @NonNull List<SearchResult> stremioHits,
                                                   @NonNull List<SearchResult> historyHits,
                                                   @NonNull List<SearchResult> downloadHits,
                                                   int cap) {
        List<SearchResult> combined = new ArrayList<>(
                linkHits.size() + iptvHits.size() + stremioHits.size()
                        + historyHits.size() + downloadHits.size());
        combined.addAll(linkHits);
        combined.addAll(iptvHits);
        combined.addAll(stremioHits);
        combined.addAll(historyHits);
        combined.addAll(downloadHits);

        List<SearchResult> allDeduped = rankAndDeduplicate(combined, Integer.MAX_VALUE);

        EnumMap<SearchSource, Integer> counts = new EnumMap<>(SearchSource.class);
        counts.put(SearchSource.ALL, allDeduped.size());
        counts.put(SearchSource.LINKS, linkHits.size());
        counts.put(SearchSource.IPTV, iptvHits.size());
        counts.put(SearchSource.STREMIO, stremioHits.size());
        counts.put(SearchSource.HISTORY, historyHits.size());
        counts.put(SearchSource.DOWNLOADS, downloadHits.size());

        List<SearchResult> selected;
        switch (filter) {
            case LINKS:
                selected = sortedCappedCopy(linkHits, cap);
                break;
            case IPTV:
                selected = sortedCappedCopy(iptvHits, cap);
                break;
            case STREMIO:
                selected = sortedCappedCopy(stremioHits, cap);
                break;
            case HISTORY:
                selected = sortedCappedCopy(historyHits, cap);
                break;
            case DOWNLOADS:
                selected = sortedCappedCopy(downloadHits, cap);
                break;
            case ALL:
            default:
                selected = allDeduped.size() > cap
                        ? new ArrayList<>(allDeduped.subList(0, cap))
                        : allDeduped;
                break;
        }
        return new SearchResponse(selected, counts);
    }

    @NonNull
    private static List<SearchResult> sortedCappedCopy(@NonNull List<SearchResult> list, int cap) {
        if (list.isEmpty() || cap <= 0) return Collections.emptyList();
        List<SearchResult> copy = new ArrayList<>(list);
        sortSearchResultsInPlace(copy);
        if (copy.size() > cap) {
            return new ArrayList<>(copy.subList(0, cap));
        }
        return copy;
    }

    @NonNull
    private static List<SearchResult> deduplicateWithinSource(@NonNull List<SearchResult> list) {
        if (list.size() <= 1) return list;
        List<SearchResult> sorted = new ArrayList<>(list);
        sortSearchResultsInPlace(sorted);
        Map<String, SearchResult> deduped = new LinkedHashMap<>(sorted.size());
        for (SearchResult item : sorted) {
            String key = withinSourceDedupKey(item);
            SearchResult existing = deduped.get(key);
            if (existing == null || shouldPreferDuplicate(item, existing)) {
                deduped.put(key, item);
            }
        }
        return new ArrayList<>(deduped.values());
    }

    private static void sortSearchResultsInPlace(@NonNull List<SearchResult> list) {
        Collections.sort(list, new Comparator<SearchResult>() {
            @Override
            public int compare(SearchResult a, SearchResult b) {
                int rankCmp = Integer.compare(a.matchRank, b.matchRank);
                if (rankCmp != 0) return rankCmp;

                int lenCmp = Integer.compare(a.title.length(), b.title.length());
                if (lenCmp != 0) return lenCmp;

                int tsCmp = Long.compare(b.timestampMs, a.timestampMs);
                if (tsCmp != 0) return tsCmp;

                int titleCmp = a.title.compareToIgnoreCase(b.title);
                if (titleCmp != 0) return titleCmp;

                return Integer.compare(a.source.ordinal(), b.source.ordinal());
            }
        });
    }

    @NonNull
    private static String withinSourceDedupKey(@NonNull SearchResult r) {
        if (r.source == SearchSource.STREMIO && !r.stremioMetaId.isEmpty()) {
            return "stremio:" + r.stremioMetaType.toLowerCase(Locale.ROOT)
                    + ":" + r.stremioMetaId.toLowerCase(Locale.ROOT);
        }
        if (r.source == SearchSource.IPTV && !r.iptvItemId.isEmpty()) {
            return "iptv:" + r.subId + ":" + r.iptvType.toLowerCase(Locale.ROOT) + ":" + r.iptvItemId;
        }
        if (!r.url.isEmpty()) {
            return "url:" + normalizeUrlForDedup(r.url);
        }
        if (!r.localPath.isEmpty()) {
            return "path:" + r.localPath.toLowerCase(Locale.ROOT);
        }
        return r.source.name() + ":" + r.id;
    }

    @NonNull
    private static String crossSourceDedupKey(@NonNull SearchResult r) {
        if (r.source == SearchSource.STREMIO && !r.stremioMetaId.isEmpty()) {
            return "stremio:" + r.stremioMetaType.toLowerCase(Locale.ROOT)
                    + ":" + r.stremioMetaId.toLowerCase(Locale.ROOT);
        }
        if (r.source == SearchSource.HISTORY && r.historyKey.toLowerCase(Locale.ROOT).startsWith("stremio:")) {
            String[] parts = r.historyKey.substring("stremio:".length()).trim().split(":", -1);
            if (parts.length >= 2 && !parts[1].trim().isEmpty()) {
                return "stremio:" + parts[0].trim().toLowerCase(Locale.ROOT)
                        + ":" + parts[1].trim().toLowerCase(Locale.ROOT);
            }
        }
        if (r.source == SearchSource.IPTV && !r.iptvItemId.isEmpty()) {
            return "iptv:" + r.subId + ":" + r.iptvType.toLowerCase(Locale.ROOT) + ":" + r.iptvItemId;
        }
        if (!r.url.isEmpty() && !r.url.regionMatches(true, 0, "stremio:", 0, 8)) {
            return "url:" + normalizeUrlForDedup(r.url);
        }
        if (!r.localPath.isEmpty()) {
            return "path:" + r.localPath.toLowerCase(Locale.ROOT);
        }
        return r.source.name() + ":" + r.id;
    }

    private static boolean shouldPreferDuplicate(@NonNull SearchResult candidate,
                                                 @NonNull SearchResult existing) {
        if (candidate.matchRank != existing.matchRank) {
            return candidate.matchRank < existing.matchRank;
        }
        if (candidate.progressPct != existing.progressPct) {
            return candidate.progressPct > existing.progressPct;
        }
        if (!candidate.localPath.isEmpty() && existing.localPath.isEmpty()) {
            return true;
        }
        return candidate.timestampMs > existing.timestampMs;
    }

    @NonNull
    private static String normalizeUrlForDedup(@NonNull String url) {
        String u = url.trim();
        while (u.length() > 1 && u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        return u.toLowerCase(Locale.ROOT);
    }

    @NonNull
    private static String resolveIptvPlayUrl(@NonNull IptvModels.Item item,
                                               @NonNull String section,
                                               @NonNull String server,
                                               @NonNull String username,
                                               @NonNull String password) {
        if ("series".equals(section)) {
            return "";
        }
        boolean isLive = !"vod".equals(section);
        String rawUrl = item.streamUrl != null ? item.streamUrl.trim() : "";
        if (!rawUrl.isEmpty()) {
            return isLive ? LiveStreamHelper.sanitizeXtreamLiveUrl(rawUrl) : rawUrl;
        }
        if (server.isEmpty() || item.id == null || item.id.trim().isEmpty()) {
            return "";
        }
        String safeExt = isLive
                ? LiveStreamHelper.normalizeContainerExt("live", item.containerExt)
                : LiveStreamHelper.normalizeContainerExt("vod", item.containerExt);
        String built = IptvApiClient.buildPlayUrl(server, username, password, section, item.id.trim(), safeExt);
        return built != null ? built : "";
    }

    private static final class HistoryProgressRef {
        final int progressPct;
        final long resumePosMs;

        HistoryProgressRef(int progressPct, long resumePosMs) {
            this.progressPct = progressPct;
            this.resumePosMs = resumePosMs;
        }
    }

    @NonNull
    private static Map<String, HistoryProgressRef> buildHistoryProgressMap(@Nullable List<JSONObject> historyItems) {
        if (historyItems == null || historyItems.isEmpty()) return Collections.emptyMap();
        Map<String, HistoryProgressRef> map = new HashMap<>(historyItems.size() * 2);
        for (JSONObject o : historyItems) {
            if (o == null) continue;
            long pos = Math.max(0L, o.optLong("pos", 0L));
            long dur = Math.max(0L, o.optLong("dur", 0L));
            if (pos <= 0L) continue;
            int pct = computeProgressPct(pos, dur);
            HistoryProgressRef ref = new HistoryProgressRef(pct, pos);

            String key = o.optString("key", "").trim();
            if (!key.isEmpty()) {
                map.putIfAbsent("k:" + key.toLowerCase(Locale.ROOT), ref);
            }
            String url = o.optString("url", "").trim();
            if (!url.isEmpty()) {
                map.putIfAbsent("u:" + normalizeUrlForDedup(url), ref);
            }
        }
        return map;
    }

    @Nullable
    private static HistoryProgressRef findDownloadHistoryProgress(@NonNull Map<String, HistoryProgressRef> map,
                                                                  @NonNull String url,
                                                                  @NonNull String localUri,
                                                                  @NonNull String filePath) {
        if (map.isEmpty()) return null;
        if (!localUri.isEmpty()) {
            HistoryProgressRef r = map.get("u:" + normalizeUrlForDedup(localUri));
            if (r != null) return r;
        }
        if (!filePath.isEmpty()) {
            HistoryProgressRef r = map.get("u:" + normalizeUrlForDedup("file://" + filePath));
            if (r != null) return r;
        }
        if (!url.isEmpty()) {
            return map.get("u:" + normalizeUrlForDedup(url));
        }
        return null;
    }

    @Nullable
    private static HistoryProgressRef findIptvHistoryProgress(@NonNull Map<String, HistoryProgressRef> map,
                                                              @NonNull String section,
                                                              @Nullable String itemId,
                                                              @NonNull String url) {
        if (map.isEmpty() || "live".equals(section)) return null;
        if (itemId != null && !itemId.trim().isEmpty()) {
            HistoryProgressRef r = map.get(("k:iptv:" + section + ":" + itemId.trim()).toLowerCase(Locale.ROOT));
            if (r != null) return r;
        }
        if (!url.isEmpty()) {
            return map.get("u:" + normalizeUrlForDedup(url));
        }
        return null;
    }

    @NonNull
    private static List<JSONObject> safeLoadLinks(@NonNull Context context) {
        try {
            List<JSONObject> list = new LinkStore(context).getAll();
            return list != null ? list : Collections.emptyList();
        } catch (Throwable ignored) {
            return Collections.emptyList();
        }
    }

    @NonNull
    private static List<JSONObject> safeLoadHistory(@NonNull Context context) {
        try {
            List<JSONObject> list = HistoryStore.getInstance(context).getAll();
            return list != null ? list : Collections.emptyList();
        } catch (Throwable ignored) {
            return Collections.emptyList();
        }
    }

    @NonNull
    private static List<JSONObject> safeLoadDownloads(@NonNull Context context) {
        try {
            List<JSONObject> list = DownloadStore.getInstance(context).getAll();
            return list != null ? list : Collections.emptyList();
        } catch (Throwable ignored) {
            return Collections.emptyList();
        }
    }

    @Nullable
    private static Set<String> loadAdultCatIdsForSub(@NonNull Context context, long subId) {
        if (subId <= 0L) return null;
        try {
            SharedPreferences sp = context.getApplicationContext()
                    .getSharedPreferences(PREFS_ADULT, Context.MODE_PRIVATE);
            return sp.getStringSet(KEY_ADULT_CATS + "_" + subId, null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @NonNull
    private static List<String> tokenizeNormalized(@NonNull String norm) {
        List<String> tokens = new ArrayList<>(4);
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < norm.length(); i++) {
            char c = norm.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                cur.append(c);
            } else if (cur.length() > 0) {
                tokens.add(cur.toString());
                cur.setLength(0);
                if (tokens.size() >= 16) break;
            }
        }
        if (cur.length() > 0 && tokens.size() < 16) {
            tokens.add(cur.toString());
        }
        return tokens;
    }

    @NonNull
    private static String joinTokens(@NonNull List<String> tokens) {
        if (tokens.isEmpty()) return "";
        if (tokens.size() == 1) return tokens.get(0);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tokens.size(); i++) {
            if (i > 0) sb.append(' ');
            sb.append(tokens.get(i));
        }
        return sb.toString();
    }

    @NonNull
    private static String collapseSpaces(@Nullable String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        boolean prevSpace = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                if (!prevSpace && sb.length() > 0) {
                    sb.append(' ');
                    prevSpace = true;
                }
            } else {
                sb.append(c);
                prevSpace = false;
            }
        }
        int len = sb.length();
        if (len > 0 && sb.charAt(len - 1) == ' ') {
            sb.setLength(len - 1);
        }
        return sb.toString();
    }

    private static int computeProgressPct(long posMs, long durMs) {
        if (posMs <= 0L || durMs <= 0L) return 0;
        if (posMs >= durMs - 1000L) return 100;
        return clampPct((int) Math.round(posMs * 100.0 / durMs));
    }

    private static int clampPct(int pct) {
        return Math.max(0, Math.min(100, pct));
    }

    @NonNull
    private static String buildProgressSubtitle(long posMs, long durMs, int pct, @NonNull String fallbackHost) {
        if (posMs > 0L && durMs > 0L) {
            return EpisodeTitleHelper.formatTimeCompact(posMs)
                    + " / " + EpisodeTitleHelper.formatTimeCompact(durMs)
                    + " · " + pct + "%";
        }
        if (posMs > 0L) {
            return EpisodeTitleHelper.formatTimeCompact(posMs);
        }
        return fallbackHost;
    }

    @NonNull
    private static String hostOf(@Nullable String url) {
        if (url == null) return "";
        String trimmed = url.trim();
        if (trimmed.isEmpty()) return "";
        try {
            java.net.URI uri = java.net.URI.create(trimmed);
            String host = uri.getHost();
            if (host != null && !host.isEmpty()) {
                return host.startsWith("www.") ? host.substring(4) : host;
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    @NonNull
    private static String formatValidRating(@Nullable String raw) {
        if (raw == null) return "";
        String r = raw.trim();
        if (r.isEmpty() || "0".equals(r) || "0.0".equals(r) || "n/a".equalsIgnoreCase(r)) {
            return "";
        }
        return r;
    }

    @NonNull
    private static String formatBytes(long bytes) {
        if (bytes <= 0L) return "";
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        }
        if (bytes < 1024L * 1024L * 1024L) {
            return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        }
        return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    @NonNull
    private static String joinNonEmpty(@Nullable String... parts) {
        if (parts == null || parts.length == 0) return "";
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null) continue;
            String t = p.trim();
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(t);
        }
        return sb.toString();
    }

    @NonNull
    private static String nonNull(@Nullable String s) {
        return s == null ? "" : s;
    }
}
