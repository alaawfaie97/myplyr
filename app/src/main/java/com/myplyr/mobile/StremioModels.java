package com.myplyr.mobile;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.myplyr.mobile.i18n.T;

/**
 * Pure-Java data models and Intent extra constants for Stremio Addon Protocol v3 integration.
 */
public final class StremioModels {

    // =========================================================================
    // Intent Extra Keys (shared across Stremio UI, PlayerActivity, and SubtitleSheet)
    // =========================================================================

    public static final String EXTRA_STREMIO_ID = "stremio_id";
    public static final String EXTRA_STREMIO_TYPE = "stremio_type";
    public static final String EXTRA_STREMIO_TITLE = "stremio_title";
    public static final String EXTRA_STREMIO_SEASON = "stremio_season";
    public static final String EXTRA_STREMIO_EPISODE = "stremio_episode";
    public static final String EXTRA_STREMIO_VIDEO_HASH = "stremio_video_hash";
    public static final String EXTRA_STREMIO_VIDEO_SIZE = "stremio_video_size";
    public static final String EXTRA_STREMIO_FILENAME = "stremio_filename";
    public static final String EXTRA_STREMIO_INLINE_SUBS = "stremio_inline_subs";
    public static final String EXTRA_STREMIO_INFO_HASH = "stremio_info_hash";
    public static final String EXTRA_STREMIO_FILE_IDX = "stremio_file_idx";
    public static final String EXTRA_STREMIO_SOURCES = "stremio_sources";
    public static final String EXTRA_STREMIO_STREAM_NAME = "stremio_stream_name";
    public static final String EXTRA_STREMIO_POSTER = "stremio_poster";
    public static final String EXTRA_STREMIO_BACKGROUND = "stremio_background";
    public static final String EXTRA_STREMIO_OPEN_ADDONS = "stremio_open_addons";
    public static final String EXTRA_STREMIO_BINGE_GROUP = "stremio_binge_group";
    public static final String EXTRA_STREMIO_RESUME_MS = "stremio_resume_ms";
    public static final String EXTRA_STREMIO_NEXT_ID = "stremio_next_id";
    public static final String EXTRA_STREMIO_NEXT_TITLE = "stremio_next_title";
    public static final String EXTRA_STREMIO_NEXT_SEASON = "stremio_next_season";
    public static final String EXTRA_STREMIO_NEXT_EPISODE = "stremio_next_episode";

    private static final Pattern YEAR_PATTERN = Pattern.compile("(19\\d{2}|20\\d{2})");
    private static final Pattern P_4K = Pattern.compile("(?i)(?:^|[^a-z0-9])(4k|2160p|uhd)(?:[^a-z0-9]|$)");
    private static final Pattern P_1080 = Pattern.compile("(?i)(?:^|[^a-z0-9])(1080p|1080i|fhd)(?:[^a-z0-9]|$)");
    private static final Pattern P_720 = Pattern.compile("(?i)(?:^|[^a-z0-9])(720p)(?:[^a-z0-9]|$)");
    private static final Pattern P_480 = Pattern.compile("(?i)(?:^|[^a-z0-9])(480p|sd)(?:[^a-z0-9]|$)");
    private static final Pattern P_DV = Pattern.compile("(?i)(?:^|[^a-z0-9])(dv|dovi|dolby[\\s._-]*vision)(?:[^a-z0-9]|$)");
    private static final Pattern P_HDR = Pattern.compile("(?i)(?:^|[^a-z0-9])(hdr10\\+?|hdr)(?:[^a-z0-9]|$)");
    private static final Pattern P_CACHED = Pattern.compile(
            "(?i)(⚡|\\[(?:RD|AD|PM|DL|TB|ED|OC|PK)\\+\\]|(?:^|[^a-z0-9])(?:rd\\+|ad\\+|pm\\+|tb\\+|cached|instant)(?:[^a-z0-9]|$))"
    );
    private static final Pattern P_SEEDERS_EMOJI = Pattern.compile("(?:👤|👥|🌱)\\s*(\\d[\\d,]*)");
    private static final Pattern P_SEEDERS_WORD = Pattern.compile("(?i)(?:^|[^a-z0-9])(?:seeders?|seeds)\\s*[:=]?\\s*(\\d[\\d,]*)");
    private static final Pattern P_SEEDERS_SHORT = Pattern.compile("(?i)(?:^|[^a-z0-9])S\\s*:\\s*(\\d[\\d,]*)");

    private StremioModels() {
    }

    // =========================================================================
    // CatalogDef
    // =========================================================================

    public static final class CatalogDef {
        @NonNull public final String type;
        @NonNull public final String id;
        @NonNull public final String name;
        public final boolean supportsSearch;
        public final boolean searchRequired;
        public final boolean supportsSkip;
        @NonNull public final List<String> genres;

        public CatalogDef(@Nullable String type,
                          @Nullable String id,
                          @Nullable String name,
                          boolean supportsSearch,
                          boolean searchRequired,
                          boolean supportsSkip,
                          @Nullable List<String> genres) {
            this.type = safeStr(type);
            this.id = safeStr(id);
            String n = safeStr(name);
            this.name = n.isEmpty() ? this.id : n;
            this.supportsSearch = supportsSearch;
            this.searchRequired = searchRequired;
            this.supportsSkip = supportsSkip;
            this.genres = immutableStringList(genres);
        }

        @NonNull
        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("type", type);
                obj.put("id", id);
                obj.put("name", name);
                JSONArray extra = new JSONArray();
                if (supportsSearch) {
                    JSONObject s = new JSONObject();
                    s.put("name", "search");
                    if (searchRequired) s.put("isRequired", true);
                    extra.put(s);
                }
                if (supportsSkip) {
                    JSONObject sk = new JSONObject();
                    sk.put("name", "skip");
                    extra.put(sk);
                }
                if (!genres.isEmpty()) {
                    JSONObject g = new JSONObject();
                    g.put("name", "genre");
                    g.put("options", toJsonArray(genres));
                    extra.put(g);
                }
                if (extra.length() > 0) {
                    obj.put("extra", extra);
                }
                if (!genres.isEmpty()) {
                    obj.put("genres", toJsonArray(genres));
                }
            } catch (JSONException ignored) {
            }
            return obj;
        }

        @Nullable
        public static CatalogDef fromJson(@Nullable JSONObject obj) {
            if (obj == null) return null;
            String type = safeStr(obj.optString("type", ""));
            String id = safeStr(obj.optString("id", ""));
            if (type.isEmpty() || id.isEmpty()) return null;
            String name = safeStr(obj.optString("name", ""));
            if (name.isEmpty()) name = id;

            boolean supportsSearch = false;
            boolean searchRequired = false;
            boolean supportsSkip = false;
            List<String> genres = new ArrayList<>();

            // Modern Stremio v3 `extra` array
            JSONArray extraArr = obj.optJSONArray("extra");
            if (extraArr != null) {
                for (int i = 0; i < extraArr.length(); i++) {
                    JSONObject ex = extraArr.optJSONObject(i);
                    if (ex == null) continue;
                    String exName = safeStr(ex.optString("name", "")).toLowerCase(Locale.US);
                    boolean req = ex.optBoolean("isRequired", false);
                    if ("search".equals(exName)) {
                        supportsSearch = true;
                        if (req) searchRequired = true;
                    } else if ("skip".equals(exName)) {
                        supportsSkip = true;
                    } else if ("genre".equals(exName)) {
                        JSONArray opts = ex.optJSONArray("options");
                        if (opts != null) {
                            for (int j = 0; j < opts.length(); j++) {
                                String g = safeStr(opts.optString(j, ""));
                                if (!g.isEmpty() && !genres.contains(g)) {
                                    genres.add(g);
                                }
                            }
                        }
                    }
                }
            }

            // Legacy Stremio v3 `extraSupported`, `extraRequired`, `genres`
            JSONArray extraSupported = obj.optJSONArray("extraSupported");
            if (extraSupported != null) {
                for (int i = 0; i < extraSupported.length(); i++) {
                    String exName = safeStr(extraSupported.optString(i, "")).toLowerCase(Locale.US);
                    if ("search".equals(exName)) supportsSearch = true;
                    else if ("skip".equals(exName)) supportsSkip = true;
                }
            }
            JSONArray extraRequired = obj.optJSONArray("extraRequired");
            if (extraRequired != null) {
                for (int i = 0; i < extraRequired.length(); i++) {
                    String exName = safeStr(extraRequired.optString(i, "")).toLowerCase(Locale.US);
                    if ("search".equals(exName)) {
                        supportsSearch = true;
                        searchRequired = true;
                    }
                }
            }
            JSONArray legacyGenres = obj.optJSONArray("genres");
            if (legacyGenres != null) {
                for (int i = 0; i < legacyGenres.length(); i++) {
                    String g = safeStr(legacyGenres.optString(i, ""));
                    if (!g.isEmpty() && !genres.contains(g)) {
                        genres.add(g);
                    }
                }
            }

            return new CatalogDef(type, id, name, supportsSearch, searchRequired, supportsSkip, genres);
        }
    }

    // =========================================================================
    // ResourceRule
    // =========================================================================

    public static final class ResourceRule {
        @NonNull public final String name;
        @NonNull public final List<String> types;
        @NonNull public final List<String> idPrefixes;

        public ResourceRule(@Nullable String name,
                            @Nullable List<String> types,
                            @Nullable List<String> idPrefixes) {
            this.name = safeStr(name);
            this.types = immutableStringList(types);
            this.idPrefixes = immutableStringList(idPrefixes);
        }

        public boolean matches(@NonNull String resource,
                               @Nullable String type,
                               @Nullable String contentId,
                               @NonNull List<String> manifestTypes,
                               @NonNull List<String> manifestIdPrefixes) {
            if (this.name.isEmpty() || !this.name.equalsIgnoreCase(resource)) {
                return false;
            }
            List<String> effectiveTypes = !this.types.isEmpty() ? this.types : manifestTypes;
            if (type != null && !type.trim().isEmpty() && !effectiveTypes.isEmpty()) {
                if (!containsIgnoreCase(effectiveTypes, type.trim())) {
                    return false;
                }
            }
            List<String> effectivePrefixes = !this.idPrefixes.isEmpty() ? this.idPrefixes : manifestIdPrefixes;
            if (contentId != null && !contentId.trim().isEmpty() && !effectivePrefixes.isEmpty()) {
                String cid = contentId.trim();
                boolean prefixMatched = false;
                for (String prefix : effectivePrefixes) {
                    if (!prefix.isEmpty() && cid.startsWith(prefix)) {
                        prefixMatched = true;
                        break;
                    }
                }
                if (!prefixMatched) {
                    return false;
                }
            }
            return true;
        }

        @NonNull
        public Object toJson() {
            if (types.isEmpty() && idPrefixes.isEmpty()) {
                return name;
            }
            JSONObject obj = new JSONObject();
            try {
                obj.put("name", name);
                if (!types.isEmpty()) {
                    obj.put("types", toJsonArray(types));
                }
                if (!idPrefixes.isEmpty()) {
                    obj.put("idPrefixes", toJsonArray(idPrefixes));
                }
            } catch (JSONException ignored) {
            }
            return obj;
        }

        @Nullable
        public static ResourceRule fromJson(@Nullable Object raw) {
            if (raw == null || raw == JSONObject.NULL) return null;
            if (raw instanceof String) {
                String n = safeStr((String) raw);
                return n.isEmpty() ? null : new ResourceRule(n, null, null);
            }
            if (raw instanceof JSONObject) {
                JSONObject obj = (JSONObject) raw;
                String n = safeStr(obj.optString("name", ""));
                if (n.isEmpty()) return null;
                List<String> types = parseStringArray(obj.optJSONArray("types"));
                List<String> prefixes = parseStringArray(obj.optJSONArray("idPrefixes"));
                if (prefixes.isEmpty()) {
                    prefixes = parseStringArray(obj.optJSONArray("idPrefix"));
                }
                return new ResourceRule(n, types, prefixes);
            }
            return null;
        }
    }

    // =========================================================================
    // AddonManifest
    // =========================================================================

    public static final class AddonManifest {
        @NonNull public final String id;
        @NonNull public final String name;
        @NonNull public final String version;
        @NonNull public final String description;
        @NonNull public final String logo;
        @NonNull public final String transportUrl;
        @NonNull public final String baseUrl;
        @NonNull public final List<String> types;
        @NonNull public final List<String> idPrefixes;
        @NonNull public final List<ResourceRule> resources;
        @NonNull public final List<CatalogDef> catalogs;
        public boolean enabled;
        public final boolean isDefault;

        public AddonManifest(@Nullable String id,
                             @Nullable String name,
                             @Nullable String version,
                             @Nullable String description,
                             @Nullable String logo,
                             @Nullable String transportUrl,
                             @Nullable String baseUrl,
                             @Nullable List<String> types,
                             @Nullable List<String> idPrefixes,
                             @Nullable List<ResourceRule> resources,
                             @Nullable List<CatalogDef> catalogs,
                             boolean enabled,
                             boolean isDefault) {
            this.id = safeStr(id);
            String n = safeStr(name);
            this.name = n.isEmpty() ? this.id : n;
            this.version = safeStr(version);
            this.description = safeStr(description);
            this.logo = safeStr(logo);
            String normTransport = StremioClient.normalizeManifestUrl(transportUrl);
            this.transportUrl = !normTransport.isEmpty() ? normTransport : safeStr(transportUrl);
            String b = safeStr(baseUrl);
            this.baseUrl = !b.isEmpty() ? b : StremioClient.extractBaseUrl(this.transportUrl);
            this.types = immutableStringList(types);
            this.idPrefixes = immutableStringList(idPrefixes);
            this.resources = resources != null
                    ? Collections.unmodifiableList(new ArrayList<>(resources))
                    : Collections.emptyList();
            this.catalogs = catalogs != null
                    ? Collections.unmodifiableList(new ArrayList<>(catalogs))
                    : Collections.emptyList();
            this.enabled = enabled;
            this.isDefault = isDefault;
        }

        @NonNull
        public AddonManifest withEnabled(boolean newEnabled) {
            return new AddonManifest(
                    id, name, version, description, logo, transportUrl, baseUrl,
                    types, idPrefixes, resources, catalogs, newEnabled, isDefault
            );
        }

        @NonNull
        public AddonManifest withDefault(boolean newDefault) {
            return new AddonManifest(
                    id, name, version, description, logo, transportUrl, baseUrl,
                    types, idPrefixes, resources, catalogs, enabled, newDefault
            );
        }

        public boolean supportsResource(@Nullable String resource,
                                        @Nullable String type,
                                        @Nullable String contentId) {
            if (resource == null || resource.trim().isEmpty()) return false;
            String res = resource.trim();
            boolean hasExplicitCatalogRule = false;
            for (ResourceRule rule : resources) {
                if ("catalog".equalsIgnoreCase(rule.name)) {
                    hasExplicitCatalogRule = true;
                }
                if (rule.matches(res, type, contentId, types, idPrefixes)) {
                    return true;
                }
            }
            // Some Stremio addons declare catalogs[] without listing "catalog" in resources[]
            if ("catalog".equalsIgnoreCase(res) && !hasExplicitCatalogRule && !catalogs.isEmpty()) {
                if (type == null || type.trim().isEmpty()) return true;
                for (CatalogDef c : catalogs) {
                    if (type.trim().equalsIgnoreCase(c.type)) return true;
                }
            }
            return false;
        }

        public boolean supportsSubtitles() {
            return supportsResource("subtitles", null, null);
        }

        public boolean supportsStreams() {
            return supportsResource("stream", null, null);
        }

        public boolean supportsCatalogs() {
            return !catalogs.isEmpty();
        }

        public boolean supportsMeta() {
            return supportsResource("meta", null, null);
        }

        @NonNull
        public List<CatalogDef> getSearchCatalogs() {
            List<CatalogDef> out = new ArrayList<>();
            for (CatalogDef c : catalogs) {
                if (c.supportsSearch) out.add(c);
            }
            return out;
        }

        @NonNull
        public List<CatalogDef> getBrowsableCatalogs(@Nullable String typeFilter) {
            List<CatalogDef> out = new ArrayList<>();
            for (CatalogDef c : catalogs) {
                if (c.searchRequired) continue;
                if (typeFilter != null && !typeFilter.trim().isEmpty()
                        && !typeFilter.trim().equalsIgnoreCase(c.type)) {
                    continue;
                }
                out.add(c);
            }
            return out;
        }

        @NonNull
        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("id", id);
                obj.put("name", name);
                obj.put("version", version);
                obj.put("description", description);
                obj.put("logo", logo);
                obj.put("transportUrl", transportUrl);
                obj.put("baseUrl", baseUrl);
                obj.put("types", toJsonArray(types));
                if (!idPrefixes.isEmpty()) {
                    obj.put("idPrefixes", toJsonArray(idPrefixes));
                }
                JSONArray resArr = new JSONArray();
                for (ResourceRule r : resources) {
                    resArr.put(r.toJson());
                }
                obj.put("resources", resArr);
                JSONArray catArr = new JSONArray();
                for (CatalogDef c : catalogs) {
                    catArr.put(c.toJson());
                }
                obj.put("catalogs", catArr);
                obj.put("enabled", enabled);
                obj.put("isDefault", isDefault);
            } catch (JSONException ignored) {
            }
            return obj;
        }

        @Nullable
        public static AddonManifest fromJson(@Nullable JSONObject obj,
                                             @Nullable String transportUrl,
                                             boolean enabled) {
            if (obj == null) return null;
            boolean def = obj.optBoolean("isDefault", false);
            return fromJson(obj, transportUrl, enabled, def);
        }

        @Nullable
        public static AddonManifest fromJson(@Nullable JSONObject obj,
                                             @Nullable String transportUrl,
                                             boolean enabled,
                                             boolean isDefault) {
            if (obj == null) return null;
            String id = safeStr(obj.optString("id", ""));
            String name = safeStr(obj.optString("name", ""));
            if (id.isEmpty() && name.isEmpty()) return null;
            if (id.isEmpty()) id = name;
            if (name.isEmpty()) name = id;

            String version = safeStr(obj.optString("version", ""));
            String description = safeStr(obj.optString("description", ""));
            String logo = safeStr(obj.optString("logo", ""));
            if (logo.isEmpty()) {
                logo = safeStr(obj.optString("icon", ""));
            }

            String effectiveTransport = safeStr(transportUrl);
            if (effectiveTransport.isEmpty()) {
                effectiveTransport = safeStr(obj.optString("transportUrl", ""));
            }
            effectiveTransport = StremioClient.normalizeManifestUrl(effectiveTransport);
            String baseUrl = StremioClient.extractBaseUrl(effectiveTransport);
            if (baseUrl.isEmpty()) {
                baseUrl = safeStr(obj.optString("baseUrl", ""));
            }

            List<String> types = parseStringArray(obj.optJSONArray("types"));
            List<String> idPrefixes = parseStringArray(obj.optJSONArray("idPrefixes"));
            if (idPrefixes.isEmpty()) {
                idPrefixes = parseStringArray(obj.optJSONArray("idPrefix"));
            }

            List<ResourceRule> resources = new ArrayList<>();
            JSONArray resArr = obj.optJSONArray("resources");
            if (resArr != null) {
                for (int i = 0; i < resArr.length(); i++) {
                    ResourceRule rule = ResourceRule.fromJson(resArr.opt(i));
                    if (rule != null) resources.add(rule);
                }
            }

            List<CatalogDef> catalogs = new ArrayList<>();
            JSONArray catArr = obj.optJSONArray("catalogs");
            if (catArr != null) {
                for (int i = 0; i < catArr.length(); i++) {
                    CatalogDef cat = CatalogDef.fromJson(catArr.optJSONObject(i));
                    if (cat != null) catalogs.add(cat);
                }
            }

            return new AddonManifest(
                    id, name, version, description, logo,
                    effectiveTransport, baseUrl,
                    types, idPrefixes, resources, catalogs,
                    enabled, isDefault
            );
        }
    }

    // =========================================================================
    // MetaPreview
    // =========================================================================

    public static final class MetaPreview {
        @NonNull public final String id;
        @NonNull public final String type;
        @NonNull public final String name;
        @NonNull public final String poster;
        @NonNull public final String background;
        @NonNull public final String logo;
        @NonNull public final String description;
        @NonNull public final String releaseInfo;
        @NonNull public final String imdbRating;
        @NonNull public final List<String> genres;
        @NonNull public final String addonId;

        public MetaPreview(@Nullable String id,
                           @Nullable String type,
                           @Nullable String name,
                           @Nullable String poster,
                           @Nullable String background,
                           @Nullable String logo,
                           @Nullable String description,
                           @Nullable String releaseInfo,
                           @Nullable String imdbRating,
                           @Nullable List<String> genres,
                           @Nullable String addonId) {
            this.id = safeStr(id);
            this.type = safeStr(type);
            this.name = safeStr(name);
            this.poster = safeStr(poster);
            this.background = safeStr(background);
            this.logo = safeStr(logo);
            this.description = safeStr(description);
            this.releaseInfo = safeStr(releaseInfo);
            this.imdbRating = safeStr(imdbRating);
            this.genres = immutableStringList(genres);
            this.addonId = safeStr(addonId);
        }

        @NonNull
        public String extractYear() {
            if (releaseInfo.isEmpty()) return "";
            Matcher m = YEAR_PATTERN.matcher(releaseInfo);
            return m.find() ? m.group(1) : "";
        }

        @NonNull
        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("id", id);
                obj.put("type", type);
                obj.put("name", name);
                obj.put("poster", poster);
                obj.put("background", background);
                obj.put("logo", logo);
                obj.put("description", description);
                obj.put("releaseInfo", releaseInfo);
                obj.put("imdbRating", imdbRating);
                obj.put("genres", toJsonArray(genres));
                obj.put("addonId", addonId);
            } catch (JSONException ignored) {
            }
            return obj;
        }

        @Nullable
        public static MetaPreview fromJson(@Nullable JSONObject obj) {
            return fromJson(obj, null);
        }

        @Nullable
        public static MetaPreview fromJson(@Nullable JSONObject obj, @Nullable String fallbackAddonId) {
            if (obj == null) return null;
            String id = safeStr(obj.optString("id", ""));
            if (id.isEmpty()) id = safeStr(obj.optString("imdb_id", ""));
            String name = safeStr(obj.optString("name", ""));
            if (id.isEmpty() && name.isEmpty()) return null;
            String type = safeStr(obj.optString("type", ""));
            String poster = safeStr(obj.optString("poster", ""));
            String background = safeStr(obj.optString("background", ""));
            String logo = safeStr(obj.optString("logo", ""));
            String description = safeStr(obj.optString("description", ""));
            String releaseInfo = safeStr(obj.optString("releaseInfo", ""));
            if (releaseInfo.isEmpty()) {
                releaseInfo = safeStr(obj.optString("year", ""));
            }
            String imdbRating = safeStr(obj.optString("imdbRating", ""));
            List<String> genres = parseStringArray(obj.optJSONArray("genres"));
            if (genres.isEmpty()) {
                genres = parseStringArray(obj.optJSONArray("genre"));
            }
            String addonId = safeStr(obj.optString("addonId", ""));
            if (addonId.isEmpty()) addonId = safeStr(fallbackAddonId);
            return new MetaPreview(
                    id, type, name, poster, background, logo,
                    description, releaseInfo, imdbRating, genres, addonId
            );
        }
    }

    // =========================================================================
    // VideoEpisode
    // =========================================================================

    public static final class VideoEpisode {
        @NonNull public final String id;
        @NonNull public final String title;
        public final int season;
        public final int episode;
        @NonNull public final String released;
        @NonNull public final String thumbnail;
        @NonNull public final String overview;

        public VideoEpisode(@Nullable String id,
                            @Nullable String title,
                            int season,
                            int episode,
                            @Nullable String released,
                            @Nullable String thumbnail,
                            @Nullable String overview) {
            this.id = safeStr(id);
            this.title = safeStr(title);
            this.season = season;
            this.episode = episode;
            this.released = safeStr(released);
            this.thumbnail = safeStr(thumbnail);
            this.overview = safeStr(overview);
        }

        @NonNull
        public String shortCode() {
            if (season >= 0 && episode > 0) {
                return String.format(Locale.US, "S%02dE%02d", season, episode);
            }
            if (episode > 0) {
                return "E" + episode;
            }
            return "";
        }

        @NonNull
        public String releasedDateShort() {
            if (released.length() >= 10 && released.charAt(4) == '-' && released.charAt(7) == '-') {
                return released.substring(0, 10);
            }
            return released;
        }

        @NonNull
        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("id", id);
                obj.put("title", title);
                obj.put("season", season);
                obj.put("episode", episode);
                obj.put("released", released);
                obj.put("thumbnail", thumbnail);
                obj.put("overview", overview);
            } catch (JSONException ignored) {
            }
            return obj;
        }

        @Nullable
        public static VideoEpisode fromJson(@Nullable JSONObject obj) {
            if (obj == null) return null;
            String id = safeStr(obj.optString("id", ""));
            String title = safeStr(obj.optString("title", ""));
            if (title.isEmpty()) {
                title = safeStr(obj.optString("name", ""));
            }
            int season = obj.has("season") && !obj.isNull("season") ? obj.optInt("season", 0) : 0;
            int episode = obj.has("episode") && !obj.isNull("episode")
                    ? obj.optInt("episode", 0)
                    : obj.optInt("number", 0);
            if (id.isEmpty() && title.isEmpty() && episode <= 0) return null;
            String released = safeStr(obj.optString("released", ""));
            String thumbnail = safeStr(obj.optString("thumbnail", ""));
            String overview = safeStr(obj.optString("overview", ""));
            if (overview.isEmpty()) {
                overview = safeStr(obj.optString("description", ""));
            }
            return new VideoEpisode(id, title, season, episode, released, thumbnail, overview);
        }
    }

    // =========================================================================
    // MetaDetail
    // =========================================================================

    public static final class MetaDetail {
        @NonNull public final String id;
        @NonNull public final String type;
        @NonNull public final String name;
        @NonNull public final String poster;
        @NonNull public final String background;
        @NonNull public final String logo;
        @NonNull public final String description;
        @NonNull public final String releaseInfo;
        @NonNull public final String imdbRating;
        @NonNull public final String runtime;
        @NonNull public final List<String> genres;
        @NonNull public final List<String> cast;
        @NonNull public final List<String> director;
        @NonNull public final String country;
        @NonNull public final List<VideoEpisode> videos;

        public MetaDetail(@Nullable String id,
                          @Nullable String type,
                          @Nullable String name,
                          @Nullable String poster,
                          @Nullable String background,
                          @Nullable String logo,
                          @Nullable String description,
                          @Nullable String releaseInfo,
                          @Nullable String imdbRating,
                          @Nullable String runtime,
                          @Nullable List<String> genres,
                          @Nullable List<String> cast,
                          @Nullable List<String> director,
                          @Nullable String country,
                          @Nullable List<VideoEpisode> videos) {
            this.id = safeStr(id);
            this.type = safeStr(type);
            this.name = safeStr(name);
            this.poster = safeStr(poster);
            this.background = safeStr(background);
            this.logo = safeStr(logo);
            this.description = safeStr(description);
            this.releaseInfo = safeStr(releaseInfo);
            this.imdbRating = safeStr(imdbRating);
            this.runtime = safeStr(runtime);
            this.genres = immutableStringList(genres);
            this.cast = immutableStringList(cast);
            this.director = immutableStringList(director);
            this.country = safeStr(country);
            this.videos = videos != null
                    ? Collections.unmodifiableList(new ArrayList<>(videos))
                    : Collections.emptyList();
        }

        /**
         * Returns sorted distinct non-negative season numbers across all episodes.
         */
        @NonNull
        public List<Integer> getSeasons() {
            Set<Integer> seasons = new TreeSet<>();
            for (VideoEpisode v : videos) {
                if (v.season >= 0) {
                    seasons.add(v.season);
                }
            }
            return new ArrayList<>(seasons);
        }

        /**
         * Returns episodes for the given season sorted by episode number ascending.
         */
        @NonNull
        public List<VideoEpisode> getEpisodesForSeason(int season) {
            List<VideoEpisode> list = new ArrayList<>();
            for (VideoEpisode v : videos) {
                if (v.season == season) {
                    list.add(v);
                }
            }
            list.sort(Comparator.comparingInt(ep -> ep.episode));
            return list;
        }

        @NonNull
        public MetaPreview toPreview(@Nullable String addonId) {
            return new MetaPreview(
                    id, type, name, poster, background, logo,
                    description, releaseInfo, imdbRating, genres, addonId
            );
        }

        @NonNull
        public String extractYear() {
            if (releaseInfo.isEmpty()) return "";
            Matcher m = YEAR_PATTERN.matcher(releaseInfo);
            return m.find() ? m.group(1) : "";
        }

        @Nullable
        public static MetaDetail fromJson(@Nullable JSONObject raw) {
            if (raw == null) return null;
            JSONObject obj = raw.optJSONObject("meta");
            if (obj == null) obj = raw;

            String id = safeStr(obj.optString("id", ""));
            if (id.isEmpty()) id = safeStr(obj.optString("imdb_id", ""));
            String name = safeStr(obj.optString("name", ""));
            if (id.isEmpty() && name.isEmpty()) return null;

            String type = safeStr(obj.optString("type", ""));
            String poster = safeStr(obj.optString("poster", ""));
            String background = safeStr(obj.optString("background", ""));
            String logo = safeStr(obj.optString("logo", ""));
            String description = safeStr(obj.optString("description", ""));
            String releaseInfo = safeStr(obj.optString("releaseInfo", ""));
            if (releaseInfo.isEmpty()) {
                releaseInfo = safeStr(obj.optString("year", ""));
            }
            String imdbRating = safeStr(obj.optString("imdbRating", ""));
            String runtime = safeStr(obj.optString("runtime", ""));

            List<String> genres = parseStringArray(obj.optJSONArray("genres"));
            if (genres.isEmpty()) genres = parseStringArray(obj.optJSONArray("genre"));

            List<String> cast = parseStringArrayOrString(obj.opt("cast"));
            List<String> director = parseStringArrayOrString(obj.opt("director"));
            String country = safeStr(obj.optString("country", ""));

            List<VideoEpisode> videos = new ArrayList<>();
            JSONArray vidArr = obj.optJSONArray("videos");
            if (vidArr != null) {
                for (int i = 0; i < vidArr.length(); i++) {
                    VideoEpisode ep = VideoEpisode.fromJson(vidArr.optJSONObject(i));
                    if (ep != null) videos.add(ep);
                }
            }

            return new MetaDetail(
                    id, type, name, poster, background, logo,
                    description, releaseInfo, imdbRating, runtime,
                    genres, cast, director, country, videos
            );
        }
    }

    // =========================================================================
    // StremioSubtitle
    // =========================================================================

    public static final class StremioSubtitle {
        @NonNull public final String id;
        @NonNull public final String url;
        @NonNull public final String lang;
        @NonNull public final String addonId;
        @NonNull public final String addonName;
        @NonNull public final String label;
        public final boolean isInline;

        public StremioSubtitle(@Nullable String id,
                               @Nullable String url,
                               @Nullable String lang,
                               @Nullable String addonId,
                               @Nullable String addonName,
                               @Nullable String label,
                               boolean isInline) {
            this.id = safeStr(id);
            this.url = safeStr(url);
            this.lang = safeStr(lang);
            this.addonId = safeStr(addonId);
            this.addonName = safeStr(addonName);
            this.label = safeStr(label);
            this.isInline = isInline;
        }

        @NonNull
        public String normalizedLangCode() {
            return normalizeLanguageCode(lang);
        }

        public boolean isArabic() {
            return "ar".equals(normalizedLangCode());
        }

        public boolean isEnglish() {
            return "en".equals(normalizedLangCode());
        }

        @NonNull
        public String displayLanguageArabic() {
            return languageNameArabic(lang);
        }

        @NonNull
        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("id", id);
                obj.put("url", url);
                obj.put("lang", lang);
                obj.put("addonId", addonId);
                obj.put("addonName", addonName);
                obj.put("label", label);
                obj.put("isInline", isInline);
            } catch (JSONException ignored) {
            }
            return obj;
        }

        @Nullable
        public static StremioSubtitle fromJson(@Nullable JSONObject obj) {
            if (obj == null) return null;
            return fromJson(
                    obj,
                    safeStr(obj.optString("addonId", "")),
                    safeStr(obj.optString("addonName", "")),
                    obj.optBoolean("isInline", false)
            );
        }

        @Nullable
        public static StremioSubtitle fromJson(@Nullable JSONObject obj,
                                               @Nullable String addonId,
                                               @Nullable String addonName,
                                               boolean isInline) {
            if (obj == null) return null;
            String url = safeStr(obj.optString("url", ""));
            if (url.isEmpty()) return null;
            String id = safeStr(obj.optString("id", ""));
            if (id.isEmpty()) id = url;
            String lang = safeStr(obj.optString("lang", ""));
            if (lang.isEmpty()) lang = safeStr(obj.optString("language", ""));
            String label = safeStr(obj.optString("label", ""));
            if (label.isEmpty()) label = safeStr(obj.optString("SubFileName", ""));
            if (label.isEmpty()) label = safeStr(obj.optString("name", ""));
            String aId = safeStr(addonId);
            if (aId.isEmpty()) aId = safeStr(obj.optString("addonId", ""));
            String aName = safeStr(addonName);
            if (aName.isEmpty()) aName = safeStr(obj.optString("addonName", ""));
            return new StremioSubtitle(id, url, lang, aId, aName, label, isInline);
        }

        @NonNull
        public static String normalizeLanguageCode(@Nullable String rawLang) {
            if (rawLang == null) return "";
            String s = rawLang.trim().toLowerCase(Locale.ROOT);
            if (s.isEmpty()) return "";
            if (s.equals("ar") || s.equals("ara") || s.equals("arb") || s.equals("arabic")
                    || s.startsWith("ar-") || s.startsWith("ar_") || s.contains("عرب")) {
                return "ar";
            }
            if (s.equals("en") || s.equals("eng") || s.equals("english")
                    || s.startsWith("en-") || s.startsWith("en_")) {
                return "en";
            }
            if (s.equals("fr") || s.equals("fra") || s.equals("fre") || s.equals("french")
                    || s.startsWith("fr-") || s.startsWith("fr_")) {
                return "fr";
            }
            if (s.equals("es") || s.equals("spa") || s.equals("spanish") || s.equals("esp")
                    || s.startsWith("es-") || s.startsWith("es_")) {
                return "es";
            }
            if (s.equals("de") || s.equals("deu") || s.equals("ger") || s.equals("german")
                    || s.startsWith("de-") || s.startsWith("de_")) {
                return "de";
            }
            if (s.equals("tr") || s.equals("tur") || s.equals("turkish")
                    || s.startsWith("tr-") || s.startsWith("tr_")) {
                return "tr";
            }
            if (s.equals("it") || s.equals("ita") || s.equals("italian")
                    || s.startsWith("it-") || s.startsWith("it_")) {
                return "it";
            }
            if (s.equals("pt") || s.equals("por") || s.equals("pob") || s.equals("portuguese")
                    || s.startsWith("pt-") || s.startsWith("pt_")) {
                return "pt";
            }
            if (s.equals("ru") || s.equals("rus") || s.equals("russian")
                    || s.startsWith("ru-") || s.startsWith("ru_")) {
                return "ru";
            }
            if (s.equals("ko") || s.equals("kor") || s.equals("korean")
                    || s.startsWith("ko-") || s.startsWith("ko_")) {
                return "ko";
            }
            if (s.equals("ja") || s.equals("jpn") || s.equals("japanese")
                    || s.startsWith("ja-") || s.startsWith("ja_")) {
                return "ja";
            }
            if (s.equals("zh") || s.equals("zho") || s.equals("chi") || s.equals("chs") || s.equals("cht")
                    || s.equals("chinese") || s.startsWith("zh-") || s.startsWith("zh_")) {
                return "zh";
            }
            if (s.equals("hi") || s.equals("hin") || s.equals("hindi")) return "hi";
            if (s.equals("fa") || s.equals("fas") || s.equals("per") || s.equals("persian") || s.equals("farsi")) {
                return "fa";
            }
            if (s.equals("nl") || s.equals("nld") || s.equals("dut") || s.equals("dutch")) return "nl";
            if (s.equals("pl") || s.equals("pol") || s.equals("polish")) return "pl";
            if (s.equals("sv") || s.equals("swe") || s.equals("swedish")) return "sv";
            if (s.equals("id") || s.equals("ind") || s.equals("indonesian")) return "id";
            if (s.equals("ms") || s.equals("msa") || s.equals("may") || s.equals("malay")) return "ms";
            if (s.equals("ur") || s.equals("urd") || s.equals("urdu")) return "ur";
            if (s.equals("he") || s.equals("heb") || s.equals("iw") || s.equals("hebrew")) return "he";
            if (s.equals("el") || s.equals("ell") || s.equals("gre") || s.equals("greek")) return "el";
            if (s.equals("ro") || s.equals("ron") || s.equals("rum") || s.equals("romanian")) return "ro";
            if (s.equals("cs") || s.equals("ces") || s.equals("cze") || s.equals("czech")) return "cs";
            if (s.equals("hu") || s.equals("hun") || s.equals("hungarian")) return "hu";
            if (s.equals("uk") || s.equals("ukr") || s.equals("ukrainian")) return "uk";
            if (s.equals("vi") || s.equals("vie") || s.equals("vietnamese")) return "vi";
            if (s.equals("th") || s.equals("tha") || s.equals("thai")) return "th";
            if (s.equals("no") || s.equals("nor") || s.equals("nob") || s.equals("norwegian")) return "no";
            if (s.equals("da") || s.equals("dan") || s.equals("danish")) return "da";
            if (s.equals("fi") || s.equals("fin") || s.equals("finnish")) return "fi";
            if (s.equals("bg") || s.equals("bul") || s.equals("bulgarian")) return "bg";
            if (s.equals("hr") || s.equals("hrv") || s.equals("croatian")) return "hr";
            if (s.equals("sr") || s.equals("srp") || s.equals("serbian")) return "sr";

            int sep = s.indexOf('-');
            if (sep < 0) sep = s.indexOf('_');
            if (sep == 2) {
                return s.substring(0, 2);
            }
            return s;
        }

        @NonNull
        public static String languageNameArabic(@Nullable String rawLang) {
            String code = normalizeLanguageCode(rawLang);
            switch (code) {
                case "ar": return T.tr("العربية", "Arabic");
                case "en": return T.tr("الإنجليزية", "English");
                case "fr": return T.tr("الفرنسية", "French");
                case "es": return T.tr("الإسبانية", "Spanish");
                case "de": return T.tr("الألمانية", "German");
                case "tr": return T.tr("التركية", "Turkish");
                case "it": return T.tr("الإيطالية", "Italian");
                case "pt": return T.tr("البرتغالية", "Portuguese");
                case "ru": return T.tr("الروسية", "Russian");
                case "ko": return T.tr("الكورية", "Korean");
                case "ja": return T.tr("اليابانية", "Japanese");
                case "zh": return T.tr("الصينية", "Chinese");
                case "hi": return T.tr("الهندية", "Hindi");
                case "fa": return T.tr("الفارسية", "Persian");
                case "nl": return T.tr("الهولندية", "Dutch");
                case "pl": return T.tr("البولندية", "Polish");
                case "sv": return T.tr("السويدية", "Swedish");
                case "id": return T.tr("الإندونيسية", "Indonesian");
                case "ms": return T.tr("الماليزية", "Malay");
                case "ur": return T.tr("الأردية", "Urdu");
                case "he": return T.tr("العبرية", "Hebrew");
                case "el": return T.tr("اليونانية", "Greek");
                case "ro": return T.tr("الرومانية", "Romanian");
                case "cs": return T.tr("التشيكية", "Czech");
                case "hu": return T.tr("المجرية", "Hungarian");
                case "uk": return T.tr("الأوكرانية", "Ukrainian");
                case "vi": return T.tr("الفيتنامية", "Vietnamese");
                case "th": return T.tr("التايلاندية", "Thai");
                case "no": return T.tr("النرويجية", "Norwegian");
                case "da": return T.tr("الدنماركية", "Danish");
                case "fi": return T.tr("الفنلندية", "Finnish");
                case "bg": return T.tr("البلغارية", "Bulgarian");
                case "hr": return T.tr("الكرواتية", "Croatian");
                case "sr": return T.tr("الصربية", "Serbian");
                default:
                    if (rawLang == null || rawLang.trim().isEmpty()) return "غير محدد";
                    return rawLang.trim().toUpperCase(Locale.ROOT);
            }
        }
    }

    // =========================================================================
    // StreamItem
    // =========================================================================

    public static final class StreamItem {
        @NonNull public final String name;
        @NonNull public final String title;
        @NonNull public final String description;
        @NonNull public final String url;
        @NonNull public final String externalUrl;
        @NonNull public final String ytId;
        @NonNull public final String infoHash;
        public final int fileIdx;
        @NonNull public final List<String> sources;
        @NonNull public final String filename;
        @NonNull public final String videoHash;
        public final long videoSize;
        @NonNull public final String bingeGroup;
        public final boolean notWebReady;
        @NonNull public final Map<String, String> requestHeaders;
        @NonNull public final List<StremioSubtitle> inlineSubtitles;
        @NonNull public final String addonId;
        @NonNull public final String addonName;

        public StreamItem(@Nullable String name,
                          @Nullable String title,
                          @Nullable String description,
                          @Nullable String url,
                          @Nullable String externalUrl,
                          @Nullable String ytId,
                          @Nullable String infoHash,
                          int fileIdx,
                          @Nullable List<String> sources,
                          @Nullable String filename,
                          @Nullable String videoHash,
                          long videoSize,
                          @Nullable String bingeGroup,
                          boolean notWebReady,
                          @Nullable Map<String, String> requestHeaders,
                          @Nullable List<StremioSubtitle> inlineSubtitles,
                          @Nullable String addonId,
                          @Nullable String addonName) {
            this.name = safeStr(name);
            this.title = safeStr(title);
            this.description = safeStr(description);
            this.url = safeStr(url);
            this.externalUrl = safeStr(externalUrl);
            this.ytId = safeStr(ytId);
            this.infoHash = safeStr(infoHash).toLowerCase(Locale.ROOT);
            this.fileIdx = fileIdx;
            this.sources = immutableStringList(sources);
            this.filename = safeStr(filename);
            this.videoHash = safeStr(videoHash);
            this.videoSize = Math.max(0L, videoSize);
            this.bingeGroup = safeStr(bingeGroup);
            this.notWebReady = notWebReady;
            if (requestHeaders != null && !requestHeaders.isEmpty()) {
                this.requestHeaders = Collections.unmodifiableMap(new LinkedHashMap<>(requestHeaders));
            } else {
                this.requestHeaders = Collections.emptyMap();
            }
            this.inlineSubtitles = inlineSubtitles != null
                    ? Collections.unmodifiableList(new ArrayList<>(inlineSubtitles))
                    : Collections.emptyList();
            this.addonId = safeStr(addonId);
            this.addonName = safeStr(addonName);
        }

        public boolean isDirectPlayable() {
            return !url.isEmpty();
        }

        public boolean isTorrent() {
            return !infoHash.isEmpty();
        }

        public boolean isYoutube() {
            return !ytId.isEmpty();
        }

        public boolean isExternalOnly() {
            return !isDirectPlayable() && !isTorrent() && !isYoutube() && !externalUrl.isEmpty();
        }

        @NonNull
        public String buildMagnetUri() {
            if (infoHash.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            sb.append("magnet:?xt=urn:btih:").append(infoHash);
            String dn = !filename.isEmpty() ? filename : displayTitle();
            if (!dn.isEmpty()) {
                sb.append("&dn=").append(StremioClient.encodeUriComponent(dn));
            }
            for (String src : sources) {
                if (src == null) continue;
                String s = src.trim();
                if (s.isEmpty()) continue;
                String tracker = null;
                if (s.regionMatches(true, 0, "tracker:", 0, "tracker:".length())) {
                    tracker = s.substring("tracker:".length()).trim();
                } else if (s.startsWith("udp://") || s.startsWith("http://")
                        || s.startsWith("https://") || s.startsWith("wss://")) {
                    tracker = s;
                }
                if (tracker != null && !tracker.isEmpty()) {
                    sb.append("&tr=").append(StremioClient.encodeUriComponent(tracker));
                }
            }
            return sb.toString();
        }

        @NonNull
        public String displayTitle() {
            if (!name.isEmpty()) {
                return name.replace('\n', ' ').replaceAll("\\s+", " ").trim();
            }
            if (!addonName.isEmpty()) return addonName;
            if (!filename.isEmpty()) return filename;
            if (!title.isEmpty()) {
                int nl = title.indexOf('\n');
                return (nl > 0 ? title.substring(0, nl) : title).trim();
            }
            return isTorrent() ? "P2P Torrent" : "Stream";
        }

        @NonNull
        public String displaySubtitle() {
            if (!title.isEmpty()) return title;
            if (!description.isEmpty()) return description;
            if (!filename.isEmpty()) return filename;
            return "";
        }

        @NonNull
        public String extractQualityBadge() {
            String combined = name + " " + title + " " + description + " " + filename;
            List<String> tags = new ArrayList<>();
            if (P_4K.matcher(combined).find()) {
                tags.add("4K");
            } else if (P_1080.matcher(combined).find()) {
                tags.add("1080p");
            } else if (P_720.matcher(combined).find()) {
                tags.add("720p");
            } else if (P_480.matcher(combined).find()) {
                tags.add("480p");
            }

            if (P_DV.matcher(combined).find()) {
                tags.add("DV");
            }
            if (P_HDR.matcher(combined).find()) {
                tags.add("HDR");
            }

            if (P_CACHED.matcher(combined).find()) {
                tags.add("Cached⚡");
            } else if (isTorrent() && !isDirectPlayable()) {
                tags.add("P2P");
            } else if (isYoutube() && !isDirectPlayable()) {
                tags.add("YouTube");
            }

            if (tags.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < tags.size(); i++) {
                if (i > 0) sb.append(" · ");
                sb.append(tags.get(i));
            }
            return sb.toString();
        }

        /**
         * Extracts the peer/seeder count from stream metadata ({@code 👤 142}, {@code Seeds: 142},
         * {@code S: 142}, {@code 🌱 142}). Returns {@code 0} when unknown.
         */
        public int extractSeeders() {
            String combined = name + " " + title + " " + description;
            int n = matchPositiveInt(P_SEEDERS_EMOJI, combined);
            if (n > 0) return n;
            n = matchPositiveInt(P_SEEDERS_WORD, combined);
            if (n > 0) return n;
            return matchPositiveInt(P_SEEDERS_SHORT, combined);
        }

        /**
         * Extracts normalized resolution token: {@code "4k"}, {@code "1080p"}, {@code "720p"},
         * {@code "480p"}, or {@code ""} if unknown.
         */
        @NonNull
        public String extractResolution() {
            String combined = name + " " + title + " " + description + " " + filename;
            if (P_4K.matcher(combined).find()) return "4k";
            if (P_1080.matcher(combined).find()) return "1080p";
            if (P_720.matcher(combined).find()) return "720p";
            if (P_480.matcher(combined).find()) return "480p";
            return "";
        }

        /**
         * Returns {@code true} for direct HTTP/HTTPS streams or Debrid/cached instant streams
         * ({@code [RD+]}, {@code [TB+]}, {@code [AD+]}, {@code [PM+]}, {@code ⚡}, etc.).
         */
        public boolean isDebridOrDirect() {
            if (url.regionMatches(true, 0, "http://", 0, 7)
                    || url.regionMatches(true, 0, "https://", 0, 8)) {
                return true;
            }
            String combined = name + " " + title + " " + description;
            return P_CACHED.matcher(combined).find();
        }

        private static int matchPositiveInt(@NonNull Pattern pattern, @NonNull String input) {
            Matcher m = pattern.matcher(input);
            if (!m.find()) return 0;
            String raw = m.group(1);
            if (raw == null || raw.isEmpty()) return 0;
            try {
                int parsed = Integer.parseInt(raw.replace(",", ""));
                return Math.max(0, parsed);
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }

        @NonNull
        public String formatFileSize() {
            if (videoSize <= 0L) return "";
            if (videoSize < 1024L * 1024L) {
                return String.format(Locale.US, "%.1f KB", videoSize / 1024.0);
            }
            if (videoSize < 1024L * 1024L * 1024L) {
                return String.format(Locale.US, "%.0f MB", videoSize / (1024.0 * 1024.0));
            }
            return String.format(Locale.US, "%.2f GB", videoSize / (1024.0 * 1024.0 * 1024.0));
        }

        @NonNull
        public String inlineSubtitlesToJson() {
            if (inlineSubtitles.isEmpty()) return "";
            JSONArray arr = new JSONArray();
            for (StremioSubtitle sub : inlineSubtitles) {
                arr.put(sub.toJson());
            }
            return arr.toString();
        }

        @NonNull
        public static List<StremioSubtitle> parseInlineSubtitlesJson(@Nullable String json) {
            if (json == null || json.trim().isEmpty()) return Collections.emptyList();
            List<StremioSubtitle> out = new ArrayList<>();
            try {
                JSONArray arr = new JSONArray(json);
                for (int i = 0; i < arr.length(); i++) {
                    StremioSubtitle sub = StremioSubtitle.fromJson(arr.optJSONObject(i));
                    if (sub != null) out.add(sub);
                }
            } catch (JSONException ignored) {
            }
            return out;
        }

        @Nullable
        public static StreamItem fromJson(@Nullable JSONObject obj,
                                          @Nullable String addonId,
                                          @Nullable String addonName) {
            if (obj == null) return null;
            String url = safeStr(obj.optString("url", ""));
            String externalUrl = safeStr(obj.optString("externalUrl", ""));
            String ytId = safeStr(obj.optString("ytId", ""));
            String infoHash = safeStr(obj.optString("infoHash", ""));
            if (url.isEmpty() && externalUrl.isEmpty() && ytId.isEmpty() && infoHash.isEmpty()) {
                return null;
            }

            String name = safeStr(obj.optString("name", ""));
            String title = safeStr(obj.optString("title", ""));
            String description = safeStr(obj.optString("description", ""));
            int fileIdx = obj.has("fileIdx") && !obj.isNull("fileIdx") ? obj.optInt("fileIdx", -1) : -1;
            List<String> sources = parseStringArray(obj.optJSONArray("sources"));

            String filename = "";
            String videoHash = "";
            long videoSize = 0L;
            String bingeGroup = "";
            boolean notWebReady = false;
            Map<String, String> reqHeaders = new LinkedHashMap<>();

            JSONObject hints = obj.optJSONObject("behaviorHints");
            if (hints != null) {
                filename = safeStr(hints.optString("filename", ""));
                videoHash = safeStr(hints.optString("videoHash", ""));
                videoSize = Math.max(0L, hints.optLong("videoSize", 0L));
                bingeGroup = safeStr(hints.optString("bingeGroup", ""));
                notWebReady = hints.optBoolean("notWebReady", false);

                JSONObject proxyHeaders = hints.optJSONObject("proxyHeaders");
                if (proxyHeaders != null) {
                    JSONObject reqObj = proxyHeaders.optJSONObject("request");
                    if (reqObj != null) {
                        Iterator<String> keys = reqObj.keys();
                        while (keys.hasNext()) {
                            String k = keys.next();
                            if (k != null && !k.trim().isEmpty() && !reqObj.isNull(k)) {
                                String v = safeStr(reqObj.optString(k, ""));
                                if (!v.isEmpty()) {
                                    reqHeaders.put(k.trim(), v);
                                }
                            }
                        }
                    }
                }
            }

            List<StremioSubtitle> inlineSubs = new ArrayList<>();
            JSONArray subArr = obj.optJSONArray("subtitles");
            if (subArr != null) {
                for (int i = 0; i < subArr.length(); i++) {
                    StremioSubtitle sub = StremioSubtitle.fromJson(
                            subArr.optJSONObject(i), addonId, addonName, true
                    );
                    if (sub != null) inlineSubs.add(sub);
                }
            }

            return new StreamItem(
                    name, title, description, url, externalUrl, ytId,
                    infoHash, fileIdx, sources,
                    filename, videoHash, videoSize, bingeGroup, notWebReady,
                    reqHeaders, inlineSubs, addonId, addonName
            );
        }
    }

    // =========================================================================
    // AddonPreset
    // =========================================================================

    public static final class AddonPreset {
        @NonNull public final String name;
        @NonNull public final String description;
        @NonNull public final String manifestUrl;
        @NonNull public final String category;

        public AddonPreset(@Nullable String name,
                           @Nullable String description,
                           @Nullable String manifestUrl,
                           @Nullable String category) {
            this.name = safeStr(name);
            this.description = safeStr(description);
            this.manifestUrl = StremioClient.normalizeManifestUrl(manifestUrl);
            this.category = safeStr(category);
        }
    }

    // =========================================================================
    // AddonHealthResult
    // =========================================================================

    public static final class AddonHealthResult {
        public static final String STATUS_OK = "ok";
        public static final String STATUS_SLOW = "slow";
        public static final String STATUS_DEAD = "dead";
        public static final String STATUS_DEPRECATED = "deprecated";

        @NonNull public final String transportUrl;
        @NonNull public final String addonId;
        @NonNull public final String addonName;
        @NonNull public final String status;
        public final long latencyMs;
        @NonNull public final String error;

        public AddonHealthResult(@Nullable String transportUrl,
                                 @Nullable String addonId,
                                 @Nullable String addonName,
                                 @Nullable String status,
                                 long latencyMs,
                                 @Nullable String error) {
            this.transportUrl = safeStr(transportUrl);
            this.addonId = safeStr(addonId);
            this.addonName = safeStr(addonName);
            String st = safeStr(status).toLowerCase(Locale.ROOT);
            this.status = st.isEmpty() ? STATUS_DEAD : st;
            this.latencyMs = Math.max(0L, latencyMs);
            this.error = safeStr(error);
        }

        public boolean isUnhealthy() {
            return STATUS_DEAD.equals(status) || STATUS_DEPRECATED.equals(status);
        }
    }

    // =========================================================================
    // ContinueWatchingItem
    // =========================================================================

    public static final class ContinueWatchingItem {
        @NonNull public final String stremioId;
        @NonNull public final String imdbId;
        @NonNull public final String type;
        @NonNull public final String title;
        @NonNull public final String poster;
        public final int season;
        public final int episode;
        public final long posMs;
        public final long durMs;
        @NonNull public final String bingeGroup;
        @NonNull public final String streamName;
        public final long updatedAtMs;

        public ContinueWatchingItem(@Nullable String stremioId,
                                    @Nullable String imdbId,
                                    @Nullable String type,
                                    @Nullable String title,
                                    @Nullable String poster,
                                    int season,
                                    int episode,
                                    long posMs,
                                    long durMs,
                                    @Nullable String bingeGroup,
                                    @Nullable String streamName,
                                    long updatedAtMs) {
            this.stremioId = safeStr(stremioId);
            String cleanImdb = safeStr(imdbId);
            if (cleanImdb.isEmpty() && !this.stremioId.isEmpty()) {
                cleanImdb = parseContentId(this.stremioId).baseId;
            }
            this.imdbId = cleanImdb;
            String cleanType = safeStr(type).toLowerCase(Locale.ROOT);
            this.type = cleanType.isEmpty() ? (episode > 0 ? "series" : "movie") : cleanType;
            this.title = safeStr(title);
            this.poster = safeStr(poster);
            this.season = Math.max(0, season);
            this.episode = Math.max(0, episode);
            this.posMs = Math.max(0L, posMs);
            this.durMs = Math.max(0L, durMs);
            this.bingeGroup = safeStr(bingeGroup);
            this.streamName = safeStr(streamName);
            this.updatedAtMs = Math.max(0L, updatedAtMs);
        }

        public int progressPercent() {
            if (durMs <= 0L) return 0;
            long pct = (posMs * 100L) / durMs;
            return (int) Math.max(0L, Math.min(100L, pct));
        }

        @NonNull
        public String shortEpisodeCode() {
            if ("series".equalsIgnoreCase(type) && episode > 0) {
                if (season >= 0) {
                    return String.format(Locale.US, "S%02dE%02d", season, episode);
                }
                return "E" + episode;
            }
            return "";
        }

        @NonNull
        public ContinueWatchingItem withUpdatedAtMs(long newUpdatedAtMs) {
            return new ContinueWatchingItem(
                    stremioId, imdbId, type, title, poster,
                    season, episode, posMs, durMs, bingeGroup, streamName, newUpdatedAtMs
            );
        }

        @NonNull
        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("stremioId", stremioId);
                obj.put("imdbId", imdbId);
                obj.put("type", type);
                obj.put("title", title);
                obj.put("poster", poster);
                obj.put("season", season);
                obj.put("episode", episode);
                obj.put("posMs", posMs);
                obj.put("durMs", durMs);
                // Cross-device MYPLYR_SYNC_V1 fields (seconds + pct + updatedAt)
                obj.put("pos", posMs / 1000.0);
                obj.put("dur", durMs / 1000.0);
                obj.put("pct", progressPercent());
                obj.put("bingeGroup", bingeGroup);
                obj.put("streamName", streamName);
                obj.put("updatedAtMs", updatedAtMs);
                obj.put("updatedAt", updatedAtMs);
            } catch (JSONException ignored) {
            }
            return obj;
        }

        @Nullable
        public static ContinueWatchingItem fromJson(@Nullable JSONObject obj) {
            if (obj == null) return null;
            String stremioId = safeStr(obj.optString("stremioId", ""));
            if (stremioId.isEmpty()) return null;
            String imdbId = safeStr(obj.optString("imdbId", ""));
            String type = safeStr(obj.optString("type", ""));
            String title = safeStr(obj.optString("title", ""));
            String poster = safeStr(obj.optString("poster", ""));
            int season = obj.optInt("season", 0);
            int episode = obj.optInt("episode", 0);

            long posMs;
            if (obj.has("posMs") && !obj.isNull("posMs")) {
                posMs = obj.optLong("posMs", 0L);
            } else if (obj.has("pos") && !obj.isNull("pos")) {
                double sec = obj.optDouble("pos", 0.0);
                posMs = Double.isNaN(sec) || Double.isInfinite(sec) ? 0L : Math.round(sec * 1000.0);
            } else {
                posMs = 0L;
            }

            long durMs;
            if (obj.has("durMs") && !obj.isNull("durMs")) {
                durMs = obj.optLong("durMs", 0L);
            } else if (obj.has("dur") && !obj.isNull("dur")) {
                double sec = obj.optDouble("dur", 0.0);
                durMs = Double.isNaN(sec) || Double.isInfinite(sec) ? 0L : Math.round(sec * 1000.0);
            } else {
                durMs = 0L;
            }

            String bingeGroup = safeStr(obj.optString("bingeGroup", ""));
            String streamName = safeStr(obj.optString("streamName", ""));
            long updatedAtMs = obj.has("updatedAtMs") && !obj.isNull("updatedAtMs")
                    ? obj.optLong("updatedAtMs", 0L)
                    : obj.optLong("updatedAt", 0L);

            return new ContinueWatchingItem(
                    stremioId, imdbId, type, title, poster,
                    season, episode, posMs, durMs, bingeGroup, streamName, updatedAtMs
            );
        }
    }

    // =========================================================================
    // StreamFilter & Pure Filter/Sort Helper
    // =========================================================================

    public enum StreamFilter {
        ALL,
        UHD_4K,
        FHD_1080P,
        DEBRID_DIRECT,
        MOST_SEEDERS
    }

    /**
     * Filters and/or sorts streams according to {@code filter} without mutating {@code streams}.
     */
    @NonNull
    public static List<StreamItem> filterAndSortStreams(@Nullable List<StreamItem> streams,
                                                        @Nullable StreamFilter filter) {
        if (streams == null || streams.isEmpty()) return Collections.emptyList();
        StreamFilter effective = filter != null ? filter : StreamFilter.ALL;
        List<StreamItem> out = new ArrayList<>(streams.size());
        for (StreamItem item : streams) {
            if (item == null) continue;
            switch (effective) {
                case UHD_4K:
                    if ("4k".equals(item.extractResolution())) out.add(item);
                    break;
                case FHD_1080P:
                    if ("1080p".equals(item.extractResolution())) out.add(item);
                    break;
                case DEBRID_DIRECT:
                    if (item.isDebridOrDirect()) out.add(item);
                    break;
                case MOST_SEEDERS:
                case ALL:
                default:
                    out.add(item);
                    break;
            }
        }
        if (effective == StreamFilter.MOST_SEEDERS) {
            out.sort((a, b) -> Integer.compare(b.extractSeeders(), a.extractSeeders()));
        }
        return out;
    }

    // =========================================================================
    // Content ID Parsing (IMDb + TMDB / Kitsu / MAL / TVDB colon IDs)
    // =========================================================================

    public static final class ParsedContentId {
        @NonNull public final String baseId;
        public final int season;
        public final int episode;

        ParsedContentId(@NonNull String baseId, int season, int episode) {
            this.baseId = baseId;
            this.season = season;
            this.episode = episode;
        }
    }

    @NonNull
    public static ParsedContentId parseContentId(@Nullable String rawId) {
        String s = safeStr(rawId);
        if (s.isEmpty() || !s.contains(":")) {
            return new ParsedContentId(s, -1, -1);
        }
        String[] parts = s.split(":", -1);
        int len = parts.length;
        boolean isImdb = parts[0].trim().toLowerCase(Locale.ROOT).startsWith("tt");
        if (len >= 4) {
            int season = parseNonNegativeInt(parts[len - 2]);
            int ep = parseNonNegativeInt(parts[len - 1]);
            if (season >= 0 && ep >= 0) {
                StringBuilder base = new StringBuilder();
                for (int i = 0; i < len - 2; i++) {
                    if (i > 0) base.append(':');
                    base.append(parts[i].trim());
                }
                if (base.length() > 0) {
                    return new ParsedContentId(base.toString(), season, ep);
                }
            }
        }
        if (len == 3) {
            if (isImdb) {
                int season = parseNonNegativeInt(parts[1]);
                int ep = parseNonNegativeInt(parts[2]);
                if (!parts[0].trim().isEmpty()) {
                    return new ParsedContentId(parts[0].trim(), season, ep);
                }
            } else {
                int ep = parseNonNegativeInt(parts[2]);
                if (ep >= 0 && !parts[0].trim().isEmpty() && !parts[1].trim().isEmpty()) {
                    return new ParsedContentId(parts[0].trim() + ":" + parts[1].trim(), -1, ep);
                }
            }
        }
        if (len == 2 && isImdb) {
            int ep = parseNonNegativeInt(parts[1]);
            if (ep >= 0 && !parts[0].trim().isEmpty()) {
                return new ParsedContentId(parts[0].trim(), -1, ep);
            }
        }
        return new ParsedContentId(s, -1, -1);
    }

    private static int parseNonNegativeInt(@Nullable String s) {
        if (s == null) return -1;
        String t = s.trim();
        if (t.isEmpty()) return -1;
        try {
            int v = Integer.parseInt(t);
            return v >= 0 ? v : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    // =========================================================================
    // Internal JSON / Collection Utilities
    // =========================================================================

    @NonNull
    static String safeStr(@Nullable String s) {
        if (s == null) return "";
        String t = s.trim();
        return "null".equalsIgnoreCase(t) ? "" : t;
    }

    @NonNull
    static List<String> immutableStringList(@Nullable List<String> src) {
        if (src == null || src.isEmpty()) return Collections.emptyList();
        List<String> copy = new ArrayList<>(src.size());
        for (String item : src) {
            String s = safeStr(item);
            if (!s.isEmpty()) copy.add(s);
        }
        return copy.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(copy);
    }

    @NonNull
    static List<String> parseStringArray(@Nullable JSONArray arr) {
        if (arr == null || arr.length() == 0) return Collections.emptyList();
        List<String> out = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            if (arr.isNull(i)) continue;
            String v = safeStr(arr.optString(i, ""));
            if (!v.isEmpty()) out.add(v);
        }
        return out;
    }

    @NonNull
    static List<String> parseStringArrayOrString(@Nullable Object raw) {
        if (raw == null || raw == JSONObject.NULL) return Collections.emptyList();
        if (raw instanceof JSONArray) {
            return parseStringArray((JSONArray) raw);
        }
        if (raw instanceof String) {
            String s = safeStr((String) raw);
            if (s.isEmpty()) return Collections.emptyList();
            String[] parts = s.split(",");
            List<String> out = new ArrayList<>(parts.length);
            for (String p : parts) {
                String t = safeStr(p);
                if (!t.isEmpty()) out.add(t);
            }
            return out;
        }
        return Collections.emptyList();
    }

    @NonNull
    static JSONArray toJsonArray(@Nullable List<String> list) {
        JSONArray arr = new JSONArray();
        if (list != null) {
            for (String s : list) {
                if (s != null) arr.put(s);
            }
        }
        return arr;
    }

    private static boolean containsIgnoreCase(@NonNull List<String> list, @NonNull String target) {
        for (String item : list) {
            if (target.equalsIgnoreCase(item)) return true;
        }
        return false;
    }
}
