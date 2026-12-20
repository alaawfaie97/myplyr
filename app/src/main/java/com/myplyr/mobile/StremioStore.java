package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import com.myplyr.mobile.i18n.T;

/**
 * Persistent SharedPreferences store for Stremio installed addons, library watchlist,
 * curated presets, settings, and LibraryBackup JSON export/import.
 */
public final class StremioStore {

    public static final String PREFS_NAME = "myplyr_stremio";
    public static final String CINEMETA_MANIFEST_URL = "https://v3-cinemeta.strem.io/manifest.json";
    public static final String OPENSUBTITLES_V3_MANIFEST_URL = "https://opensubtitles-v3.strem.io/manifest.json";
    public static final String OPENSUBTITLES_PRO_MANIFEST_URL = "https://opensubtitlesv3-pro.dexter21767.com/manifest.json";
    public static final String WATCHHUB_MANIFEST_URL = "https://watchhub.strem.io/manifest.json";
    public static final String CHANNELS_MANIFEST_URL = "https://v3-channels.strem.io/manifest.json";

    private static final String KEY_SEEDED = "stremio_seeded_v1";
    private static final String KEY_ADDONS = "stremio_addons";
    private static final String KEY_LIBRARY = "stremio_library";
    private static final String KEY_CONTINUE_WATCHING = "stremio_continue_watching";
    private static final String KEY_STREAMING_SERVER_URL = "stremio_streaming_server_url";
    private static final String KEY_P2P_ENABLED = "stremio_p2p_enabled";
    private static final String KEY_PREFERRED_SUB_LANG = "stremio_preferred_sub_lang";
    private static final String KEY_AUTO_FETCH_SUBS = "stremio_auto_fetch_subs";
    private static final String KEY_ACCOUNT_EMAIL = "stremio_account_email";
    private static final String KEY_TORRENT_CACHE_MAX_MB = "stremio_torrent_cache_max_mb";

    private static final int MAX_LIBRARY_ITEMS = 500;
    public static final int MAX_CONTINUE_WATCHING_ITEMS = 60;
    public static final int DEFAULT_TORRENT_CACHE_MAX_MB = 2048;
    public static final int MIN_TORRENT_CACHE_MAX_MB = 256;
    public static final int MAX_TORRENT_CACHE_MAX_MB = 16384;

    private static volatile StremioStore instance;

    private final SharedPreferences prefs;
    private final Object lock = new Object();

    private StremioStore(@NonNull SharedPreferences prefs) {
        this.prefs = prefs;
        ensureSeededLocked();
    }

    @NonNull
    public static StremioStore get(@NonNull Context context) {
        Context app = context.getApplicationContext();
        Context c = app != null ? app : context;
        SharedPreferences currentPrefs = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        StremioStore s = instance;
        if (s == null || s.prefs != currentPrefs) {
            synchronized (StremioStore.class) {
                s = instance;
                if (s == null || s.prefs != currentPrefs) {
                    s = new StremioStore(currentPrefs);
                    instance = s;
                }
            }
        }
        return s;
    }

    /**
     * Creates an isolated instance backed by the provided SharedPreferences for JVM unit tests.
     */
    @NonNull
    public static StremioStore createForTesting(@NonNull SharedPreferences prefs) {
        return new StremioStore(prefs);
    }

    private void ensureSeededLocked() {
        synchronized (lock) {
            if (prefs.getBoolean(KEY_SEEDED, false)) {
                return;
            }
            List<StremioModels.AddonManifest> defaults = createDefaultAddons();
            saveAddonsLocked(defaults);
            prefs.edit().putBoolean(KEY_SEEDED, true).apply();
        }
    }

    @NonNull
    public static List<StremioModels.AddonManifest> createDefaultAddons() {
        List<String> movieGenres = Arrays.asList(
                "Action", "Adventure", "Animation", "Biography", "Comedy", "Crime",
                "Documentary", "Drama", "Family", "Fantasy", "History", "Horror",
                "Mystery", "Romance", "Sci-Fi", "Thriller", "War"
        );
        List<String> seriesGenres = Arrays.asList(
                "Action", "Adventure", "Animation", "Comedy", "Crime",
                "Documentary", "Drama", "Family", "Fantasy", "Horror",
                "Mystery", "Romance", "Sci-Fi", "Thriller"
        );

        StremioModels.AddonManifest cinemeta = new StremioModels.AddonManifest(
                "com.linvo.cinemeta",
                "Cinemeta",
                "3.0.13",
                T.tr("الكتالوج الرسمي للأفلام والمسلسلات ومعلومات IMDb من Stremio", "The official movie and series catalog with IMDb info from Stremio"),
                "https://v3-cinemeta.strem.io/logo.png",
                CINEMETA_MANIFEST_URL,
                "https://v3-cinemeta.strem.io",
                Arrays.asList("movie", "series"),
                Collections.singletonList("tt"),
                Arrays.asList(
                        new StremioModels.ResourceRule("catalog", null, null),
                        new StremioModels.ResourceRule("meta", Arrays.asList("movie", "series"), Collections.singletonList("tt"))
                ),
                Arrays.asList(
                        new StremioModels.CatalogDef("movie", "top", T.tr("أفلام شائعة", "Popular movies"), true, false, true, movieGenres),
                        new StremioModels.CatalogDef("series", "top", T.tr("مسلسلات شائعة", "Popular series"), true, false, true, seriesGenres),
                        new StremioModels.CatalogDef("movie", "imdbRating", T.tr("الأعلى تقييماً — أفلام", "Top rated — movies"), false, false, true, movieGenres),
                        new StremioModels.CatalogDef("series", "imdbRating", T.tr("الأعلى تقييماً — مسلسلات", "Top rated — series"), false, false, true, seriesGenres)
                ),
                true,
                true
        );

        StremioModels.AddonManifest openSubsV3 = new StremioModels.AddonManifest(
                "org.stremio.opensubtitlesv3",
                "OpenSubtitles v3",
                "1.0.0",
                T.tr("ترجمات عربية وعالمية مجانية مباشرة من OpenSubtitles بدون الحاجة لمفتاح API", "Free Arabic and international subtitles straight from OpenSubtitles, no API key needed"),
                "",
                OPENSUBTITLES_V3_MANIFEST_URL,
                "https://opensubtitles-v3.strem.io",
                Arrays.asList("movie", "series"),
                Collections.singletonList("tt"),
                Collections.singletonList(
                        new StremioModels.ResourceRule("subtitles", Arrays.asList("movie", "series"), Collections.singletonList("tt"))
                ),
                Collections.emptyList(),
                true,
                true
        );

        return Arrays.asList(cinemeta, openSubsV3);
    }

    @NonNull
    public static List<StremioModels.AddonPreset> getCuratedPresets() {
        List<StremioModels.AddonPreset> presets = new ArrayList<>();
        presets.add(new StremioModels.AddonPreset(
                T.tr("Cinemeta (الكتالوج الرسمي)", "Cinemeta (official catalog)"),
                T.tr("كتالوج الأفلام والمسلسلات الرسمي ومعلومات IMDb والتقييمات والمواسم", "The official movie and series catalog with IMDb info, ratings and seasons"),
                CINEMETA_MANIFEST_URL,
                "catalog"
        ));
        presets.add(new StremioModels.AddonPreset(
                T.tr("OpenSubtitles v3 (ترجمات مجانية)", "OpenSubtitles v3 (free subtitles)"),
                T.tr("مكتبة ضخمة من الترجمات العربية والإنجليزية مجاناً بدون تسجيل أو API Key", "A huge library of Arabic and English subtitles for free, with no signup or API key"),
                OPENSUBTITLES_V3_MANIFEST_URL,
                "subtitles"
        ));
        presets.add(new StremioModels.AddonPreset(
                T.tr("OpenSubtitles Pro (ترجمات بديلة)", "OpenSubtitles Pro (alternative subtitles)"),
                T.tr("خادم ترجمات بديل وسريع بدعم ممتاز للغة العربية ومسلسلات الأنمي والدراما", "A fast alternative subtitle server with excellent Arabic support plus anime and drama series"),
                OPENSUBTITLES_PRO_MANIFEST_URL,
                "subtitles"
        ));
        presets.add(new StremioModels.AddonPreset(
                T.tr("WatchHub (روابط رسمية)", "WatchHub (official links)"),
                T.tr("يعرض توفر الأفلام والمسلسلات على منصات المشاهدة الرسمية", "Shows where movies and series are available on official streaming platforms"),
                WATCHHUB_MANIFEST_URL,
                "streams"
        ));
        presets.add(new StremioModels.AddonPreset(
                T.tr("Stremio Channels (قنوات يوتيوب)", "Stremio Channels (YouTube channels)"),
                T.tr("كتالوج قنوات ومحتوى عام مفتوح من Stremio", "An open catalog of channels and public content from Stremio"),
                CHANNELS_MANIFEST_URL,
                "catalog"
        ));
        return Collections.unmodifiableList(presets);
    }

    // =========================================================================
    // Addons CRUD
    // =========================================================================

    @NonNull
    public List<StremioModels.AddonManifest> getAddons() {
        synchronized (lock) {
            return readAddonsLocked();
        }
    }

    @NonNull
    public List<StremioModels.AddonManifest> getEnabledAddons() {
        synchronized (lock) {
            List<StremioModels.AddonManifest> all = readAddonsLocked();
            List<StremioModels.AddonManifest> enabled = new ArrayList<>(all.size());
            for (StremioModels.AddonManifest a : all) {
                if (a.enabled) enabled.add(a);
            }
            return enabled;
        }
    }

    public boolean hasAddon(@Nullable String transportUrl) {
        String norm = normalizeUrlKey(transportUrl);
        if (norm.isEmpty()) return false;
        synchronized (lock) {
            for (StremioModels.AddonManifest a : readAddonsLocked()) {
                if (norm.equals(normalizeUrlKey(a.transportUrl))) {
                    return true;
                }
            }
            return false;
        }
    }

    public boolean hasEnabledStreamAddon() {
        synchronized (lock) {
            for (StremioModels.AddonManifest a : readAddonsLocked()) {
                if (a.enabled && a.supportsStreams()) return true;
            }
            return false;
        }
    }

    public void addOrUpdateAddon(@NonNull StremioModels.AddonManifest addon) {
        String targetKey = normalizeUrlKey(addon.transportUrl);
        if (targetKey.isEmpty()) return;
        synchronized (lock) {
            List<StremioModels.AddonManifest> list = readAddonsLocked();
            int existingIdx = -1;
            for (int i = 0; i < list.size(); i++) {
                if (targetKey.equals(normalizeUrlKey(list.get(i).transportUrl))) {
                    existingIdx = i;
                    break;
                }
            }
            if (existingIdx >= 0) {
                StremioModels.AddonManifest prev = list.get(existingIdx);
                StremioModels.AddonManifest merged = addon.withDefault(prev.isDefault || addon.isDefault);
                list.set(existingIdx, merged);
            } else {
                list.add(addon);
            }
            saveAddonsLocked(list);
        }
    }

    public boolean removeAddon(@Nullable String transportUrl) {
        String targetKey = normalizeUrlKey(transportUrl);
        if (targetKey.isEmpty()) return false;
        synchronized (lock) {
            List<StremioModels.AddonManifest> list = readAddonsLocked();
            boolean removed = false;
            for (int i = list.size() - 1; i >= 0; i--) {
                if (targetKey.equals(normalizeUrlKey(list.get(i).transportUrl))) {
                    list.remove(i);
                    removed = true;
                }
            }
            if (removed) {
                saveAddonsLocked(list);
            }
            return removed;
        }
    }

    public boolean setAddonEnabled(@Nullable String transportUrl, boolean enabled) {
        String targetKey = normalizeUrlKey(transportUrl);
        if (targetKey.isEmpty()) return false;
        synchronized (lock) {
            List<StremioModels.AddonManifest> list = readAddonsLocked();
            for (int i = 0; i < list.size(); i++) {
                StremioModels.AddonManifest cur = list.get(i);
                if (targetKey.equals(normalizeUrlKey(cur.transportUrl))) {
                    if (cur.enabled != enabled) {
                        list.set(i, cur.withEnabled(enabled));
                        saveAddonsLocked(list);
                    }
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Disables all currently enabled addons matching any URL in {@code transportUrls}.
     *
     * @return number of addons transitioned from enabled to disabled.
     */
    public int disableAddonsByUrls(@Nullable Collection<String> transportUrls) {
        if (transportUrls == null || transportUrls.isEmpty()) return 0;
        Set<String> targetKeys = new HashSet<>();
        for (String u : transportUrls) {
            String key = normalizeUrlKey(u);
            if (!key.isEmpty()) targetKeys.add(key);
        }
        if (targetKeys.isEmpty()) return 0;

        synchronized (lock) {
            List<StremioModels.AddonManifest> list = readAddonsLocked();
            int disabledCount = 0;
            for (int i = 0; i < list.size(); i++) {
                StremioModels.AddonManifest cur = list.get(i);
                if (cur.enabled && targetKeys.contains(normalizeUrlKey(cur.transportUrl))) {
                    list.set(i, cur.withEnabled(false));
                    disabledCount++;
                }
            }
            if (disabledCount > 0) {
                saveAddonsLocked(list);
            }
            return disabledCount;
        }
    }

    public boolean moveAddon(int fromIndex, int toIndex) {
        synchronized (lock) {
            List<StremioModels.AddonManifest> list = readAddonsLocked();
            if (fromIndex < 0 || fromIndex >= list.size()
                    || toIndex < 0 || toIndex >= list.size()
                    || fromIndex == toIndex) {
                return false;
            }
            StremioModels.AddonManifest item = list.remove(fromIndex);
            list.add(toIndex, item);
            saveAddonsLocked(list);
            return true;
        }
    }

    public int importAddons(@Nullable List<StremioModels.AddonManifest> addons, boolean merge) {
        if (addons == null) return 0;
        synchronized (lock) {
            List<StremioModels.AddonManifest> current = merge ? readAddonsLocked() : new ArrayList<>();
            int imported = 0;
            for (StremioModels.AddonManifest incoming : addons) {
                if (incoming == null) continue;
                String key = normalizeUrlKey(incoming.transportUrl);
                if (key.isEmpty()) continue;
                int existingIdx = -1;
                for (int i = 0; i < current.size(); i++) {
                    if (key.equals(normalizeUrlKey(current.get(i).transportUrl))) {
                        existingIdx = i;
                        break;
                    }
                }
                if (existingIdx >= 0) {
                    StremioModels.AddonManifest prev = current.get(existingIdx);
                    current.set(existingIdx, incoming.withDefault(prev.isDefault || incoming.isDefault));
                } else {
                    current.add(incoming);
                }
                imported++;
            }
            if (!merge || imported > 0) {
                saveAddonsLocked(current);
            }
            return imported;
        }
    }

    // =========================================================================
    // Stremio Library (Watchlist)
    // =========================================================================

    @NonNull
    public List<StremioModels.MetaPreview> getLibrary() {
        synchronized (lock) {
            return readLibraryLocked();
        }
    }

    public boolean isInLibrary(@Nullable String type, @Nullable String id) {
        String key = libraryItemKey(type, id);
        if (key.isEmpty()) return false;
        synchronized (lock) {
            for (StremioModels.MetaPreview item : readLibraryLocked()) {
                if (key.equals(libraryItemKey(item.type, item.id))) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Toggles membership of {@code item} in the Stremio library.
     *
     * @return {@code true} if the item is now in the library, {@code false} if removed.
     */
    public boolean toggleLibrary(@NonNull StremioModels.MetaPreview item) {
        String key = libraryItemKey(item.type, item.id);
        if (key.isEmpty()) return false;
        synchronized (lock) {
            List<StremioModels.MetaPreview> list = readLibraryLocked();
            for (int i = 0; i < list.size(); i++) {
                if (key.equals(libraryItemKey(list.get(i).type, list.get(i).id))) {
                    list.remove(i);
                    saveLibraryLocked(list);
                    return false;
                }
            }
            list.add(0, item);
            if (list.size() > MAX_LIBRARY_ITEMS) {
                list = new ArrayList<>(list.subList(0, MAX_LIBRARY_ITEMS));
            }
            saveLibraryLocked(list);
            return true;
        }
    }

    public boolean removeFromLibrary(@Nullable String type, @Nullable String id) {
        String key = libraryItemKey(type, id);
        if (key.isEmpty()) return false;
        synchronized (lock) {
            List<StremioModels.MetaPreview> list = readLibraryLocked();
            boolean removed = false;
            for (int i = list.size() - 1; i >= 0; i--) {
                if (key.equals(libraryItemKey(list.get(i).type, list.get(i).id))) {
                    list.remove(i);
                    removed = true;
                }
            }
            if (removed) saveLibraryLocked(list);
            return removed;
        }
    }

    // =========================================================================
    // Continue Watching (capped at 60, newest first)
    // =========================================================================

    @NonNull
    public List<StremioModels.ContinueWatchingItem> getContinueWatching() {
        synchronized (lock) {
            return readContinueWatchingLocked();
        }
    }

    public void upsertContinueWatching(@Nullable StremioModels.ContinueWatchingItem item) {
        if (item == null || item.stremioId.isEmpty()) return;
        StremioModels.ContinueWatchingItem stamped = item.updatedAtMs > 0L
                ? item
                : item.withUpdatedAtMs(System.currentTimeMillis());
        String key = stamped.stremioId.toLowerCase(Locale.ROOT);
        synchronized (lock) {
            List<StremioModels.ContinueWatchingItem> list = readContinueWatchingLocked();
            for (int i = list.size() - 1; i >= 0; i--) {
                if (key.equals(list.get(i).stremioId.toLowerCase(Locale.ROOT))) {
                    list.remove(i);
                }
            }
            list.add(0, stamped);
            list.sort((a, b) -> Long.compare(b.updatedAtMs, a.updatedAtMs));
            if (list.size() > MAX_CONTINUE_WATCHING_ITEMS) {
                list = new ArrayList<>(list.subList(0, MAX_CONTINUE_WATCHING_ITEMS));
            }
            saveContinueWatchingLocked(list);
        }
    }

    public boolean removeContinueWatching(@Nullable String stremioId) {
        String key = StremioModels.safeStr(stremioId).toLowerCase(Locale.ROOT);
        if (key.isEmpty()) return false;
        synchronized (lock) {
            List<StremioModels.ContinueWatchingItem> list = readContinueWatchingLocked();
            boolean removed = false;
            for (int i = list.size() - 1; i >= 0; i--) {
                if (key.equals(list.get(i).stremioId.toLowerCase(Locale.ROOT))) {
                    list.remove(i);
                    removed = true;
                }
            }
            if (removed) {
                saveContinueWatchingLocked(list);
            }
            return removed;
        }
    }

    // =========================================================================
    // Settings
    // =========================================================================

    @NonNull
    public String getStreamingServerUrl() {
        synchronized (lock) {
            return StremioModels.safeStr(prefs.getString(KEY_STREAMING_SERVER_URL, ""));
        }
    }

    public void setStreamingServerUrl(@Nullable String url) {
        String clean = StremioModels.safeStr(url);
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1).trim();
        }
        synchronized (lock) {
            prefs.edit().putString(KEY_STREAMING_SERVER_URL, clean).apply();
        }
    }

    public boolean isP2pEnabled() {
        synchronized (lock) {
            return prefs.getBoolean(KEY_P2P_ENABLED, true);
        }
    }

    public void setP2pEnabled(boolean enabled) {
        synchronized (lock) {
            prefs.edit().putBoolean(KEY_P2P_ENABLED, enabled).apply();
        }
    }

    @NonNull
    public String getPreferredSubLang() {
        synchronized (lock) {
            String lang = StremioModels.safeStr(prefs.getString(KEY_PREFERRED_SUB_LANG, "ar"));
            return lang.isEmpty() ? "ar" : lang;
        }
    }

    public void setPreferredSubLang(@Nullable String lang) {
        String norm = StremioModels.StremioSubtitle.normalizeLanguageCode(lang);
        if (norm.isEmpty()) norm = "ar";
        synchronized (lock) {
            prefs.edit().putString(KEY_PREFERRED_SUB_LANG, norm).apply();
        }
    }

    public boolean isAutoFetchSubsEnabled() {
        synchronized (lock) {
            return prefs.getBoolean(KEY_AUTO_FETCH_SUBS, true);
        }
    }

    public void setAutoFetchSubsEnabled(boolean enabled) {
        synchronized (lock) {
            prefs.edit().putBoolean(KEY_AUTO_FETCH_SUBS, enabled).apply();
        }
    }

    @NonNull
    public String getAccountEmail() {
        synchronized (lock) {
            return StremioModels.safeStr(prefs.getString(KEY_ACCOUNT_EMAIL, ""));
        }
    }

    /**
     * Stores display email of the last synced Stremio account (never stores password).
     */
    public void setAccountEmail(@Nullable String email) {
        synchronized (lock) {
            prefs.edit().putString(KEY_ACCOUNT_EMAIL, StremioModels.safeStr(email)).apply();
        }
    }

    public int getTorrentCacheMaxMb() {
        synchronized (lock) {
            int raw = prefs.getInt(KEY_TORRENT_CACHE_MAX_MB, DEFAULT_TORRENT_CACHE_MAX_MB);
            return clampTorrentCacheMb(raw);
        }
    }

    public void setTorrentCacheMaxMb(int mb) {
        int clamped = clampTorrentCacheMb(mb);
        synchronized (lock) {
            prefs.edit().putInt(KEY_TORRENT_CACHE_MAX_MB, clamped).apply();
        }
    }

    private static int clampTorrentCacheMb(int mb) {
        return Math.max(MIN_TORRENT_CACHE_MAX_MB, Math.min(MAX_TORRENT_CACHE_MAX_MB, mb));
    }

    // =========================================================================
    // LibraryBackup Export / Import JSON
    // =========================================================================

    @NonNull
    public JSONObject exportJson() {
        synchronized (lock) {
            JSONObject root = new JSONObject();
            try {
                JSONArray addonsArr = new JSONArray();
                for (StremioModels.AddonManifest a : readAddonsLocked()) {
                    addonsArr.put(a.toJson());
                }
                root.put("addons", addonsArr);

                JSONArray libArr = new JSONArray();
                for (StremioModels.MetaPreview m : readLibraryLocked()) {
                    libArr.put(m.toJson());
                }
                root.put("library", libArr);

                JSONArray cwArr = new JSONArray();
                for (StremioModels.ContinueWatchingItem cw : readContinueWatchingLocked()) {
                    cwArr.put(cw.toJson());
                }
                root.put("continueWatching", cwArr);

                JSONObject settings = new JSONObject();
                settings.put("streamingServerUrl", getStreamingServerUrl());
                settings.put("p2pEnabled", isP2pEnabled());
                settings.put("preferredSubLang", getPreferredSubLang());
                settings.put("autoFetchSubs", isAutoFetchSubsEnabled());
                settings.put("accountEmail", getAccountEmail());
                settings.put("torrentCacheMaxMb", getTorrentCacheMaxMb());
                root.put("settings", settings);
            } catch (JSONException ignored) {
            }
            return root;
        }
    }

    /**
     * Restores addons, library, continueWatching, and settings from a backup JSON object
     * produced by {@link #exportJson()}. Safe to call with {@code null} or partial JSON.
     *
     * @return total number of addons + library + continueWatching items imported.
     */
    public int importJson(@Nullable JSONObject obj, boolean merge) {
        if (obj == null) return 0;
        int totalImported = 0;

        JSONArray addonsArr = obj.optJSONArray("addons");
        if (addonsArr != null) {
            List<StremioModels.AddonManifest> parsed = new ArrayList<>();
            for (int i = 0; i < addonsArr.length(); i++) {
                JSONObject aObj = addonsArr.optJSONObject(i);
                if (aObj == null) continue;
                String tUrl = aObj.optString("transportUrl", "");
                boolean en = aObj.optBoolean("enabled", true);
                boolean def = aObj.optBoolean("isDefault", false);
                StremioModels.AddonManifest m = StremioModels.AddonManifest.fromJson(aObj, tUrl, en, def);
                if (m != null && !m.transportUrl.isEmpty()) {
                    parsed.add(m);
                }
            }
            if (!merge || !parsed.isEmpty()) {
                totalImported += importAddons(parsed, merge);
            }
        }

        synchronized (lock) {
            JSONArray libArr = obj.optJSONArray("library");
            if (libArr != null) {
                List<StremioModels.MetaPreview> list = merge ? readLibraryLocked() : new ArrayList<>();
                for (int i = 0; i < libArr.length(); i++) {
                    StremioModels.MetaPreview item = StremioModels.MetaPreview.fromJson(libArr.optJSONObject(i));
                    if (item == null) continue;
                    String key = libraryItemKey(item.type, item.id);
                    if (key.isEmpty()) continue;
                    boolean exists = false;
                    for (StremioModels.MetaPreview existing : list) {
                        if (key.equals(libraryItemKey(existing.type, existing.id))) {
                            exists = true;
                            break;
                        }
                    }
                    if (!exists) {
                        list.add(item);
                        totalImported++;
                    }
                }
                if (list.size() > MAX_LIBRARY_ITEMS) {
                    list = new ArrayList<>(list.subList(0, MAX_LIBRARY_ITEMS));
                }
                saveLibraryLocked(list);
            }

            JSONArray cwArr = obj.optJSONArray("continueWatching");
            if (cwArr != null) {
                List<StremioModels.ContinueWatchingItem> list = merge
                        ? readContinueWatchingLocked()
                        : new ArrayList<>();
                for (int i = 0; i < cwArr.length(); i++) {
                    StremioModels.ContinueWatchingItem incoming =
                            StremioModels.ContinueWatchingItem.fromJson(cwArr.optJSONObject(i));
                    if (incoming == null) continue;
                    String key = incoming.stremioId.toLowerCase(Locale.ROOT);
                    int existingIdx = -1;
                    for (int j = 0; j < list.size(); j++) {
                        if (key.equals(list.get(j).stremioId.toLowerCase(Locale.ROOT))) {
                            existingIdx = j;
                            break;
                        }
                    }
                    if (existingIdx >= 0) {
                        if (incoming.updatedAtMs > list.get(existingIdx).updatedAtMs) {
                            list.set(existingIdx, incoming);
                            totalImported++;
                        }
                    } else {
                        list.add(incoming);
                        totalImported++;
                    }
                }
                list.sort((a, b) -> Long.compare(b.updatedAtMs, a.updatedAtMs));
                if (list.size() > MAX_CONTINUE_WATCHING_ITEMS) {
                    list = new ArrayList<>(list.subList(0, MAX_CONTINUE_WATCHING_ITEMS));
                }
                saveContinueWatchingLocked(list);
            }

            JSONObject settings = obj.optJSONObject("settings");
            if (settings != null) {
                SharedPreferences.Editor ed = prefs.edit();
                if (settings.has("streamingServerUrl")) {
                    String sUrl = StremioModels.safeStr(settings.optString("streamingServerUrl", ""));
                    while (sUrl.endsWith("/")) {
                        sUrl = sUrl.substring(0, sUrl.length() - 1).trim();
                    }
                    if (!merge || !sUrl.isEmpty()) {
                        ed.putString(KEY_STREAMING_SERVER_URL, sUrl);
                    }
                }
                if (settings.has("p2pEnabled")) {
                    ed.putBoolean(KEY_P2P_ENABLED, settings.optBoolean("p2pEnabled", true));
                }
                if (settings.has("preferredSubLang")) {
                    String lang = StremioModels.StremioSubtitle.normalizeLanguageCode(
                            settings.optString("preferredSubLang", "ar"));
                    if (!lang.isEmpty()) {
                        ed.putString(KEY_PREFERRED_SUB_LANG, lang);
                    }
                }
                if (settings.has("autoFetchSubs")) {
                    ed.putBoolean(KEY_AUTO_FETCH_SUBS, settings.optBoolean("autoFetchSubs", true));
                }
                if (settings.has("accountEmail")) {
                    String email = StremioModels.safeStr(settings.optString("accountEmail", ""));
                    if (!merge || !email.isEmpty()) {
                        ed.putString(KEY_ACCOUNT_EMAIL, email);
                    }
                }
                if (settings.has("torrentCacheMaxMb") && !settings.isNull("torrentCacheMaxMb")) {
                    int maxMb = settings.optInt("torrentCacheMaxMb", DEFAULT_TORRENT_CACHE_MAX_MB);
                    ed.putInt(KEY_TORRENT_CACHE_MAX_MB, clampTorrentCacheMb(maxMb));
                }
                ed.apply();
            }
        }
        return totalImported;
    }

    // =========================================================================
    // Internal Persistence
    // =========================================================================

    @NonNull
    private List<StremioModels.AddonManifest> readAddonsLocked() {
        List<StremioModels.AddonManifest> out = new ArrayList<>();
        String raw = prefs.getString(KEY_ADDONS, "[]");
        if (raw == null || raw.trim().isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String tUrl = o.optString("transportUrl", "");
                boolean en = o.optBoolean("enabled", true);
                boolean def = o.optBoolean("isDefault", false);
                StremioModels.AddonManifest m = StremioModels.AddonManifest.fromJson(o, tUrl, en, def);
                if (m != null) out.add(m);
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    private void saveAddonsLocked(@NonNull List<StremioModels.AddonManifest> list) {
        JSONArray arr = new JSONArray();
        for (StremioModels.AddonManifest a : list) {
            arr.put(a.toJson());
        }
        prefs.edit().putString(KEY_ADDONS, arr.toString()).apply();
    }

    @NonNull
    private List<StremioModels.MetaPreview> readLibraryLocked() {
        List<StremioModels.MetaPreview> out = new ArrayList<>();
        String raw = prefs.getString(KEY_LIBRARY, "[]");
        if (raw == null || raw.trim().isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                StremioModels.MetaPreview m = StremioModels.MetaPreview.fromJson(arr.optJSONObject(i));
                if (m != null) out.add(m);
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    private void saveLibraryLocked(@NonNull List<StremioModels.MetaPreview> list) {
        JSONArray arr = new JSONArray();
        for (StremioModels.MetaPreview m : list) {
            arr.put(m.toJson());
        }
        prefs.edit().putString(KEY_LIBRARY, arr.toString()).apply();
    }

    @NonNull
    private List<StremioModels.ContinueWatchingItem> readContinueWatchingLocked() {
        List<StremioModels.ContinueWatchingItem> out = new ArrayList<>();
        String raw = prefs.getString(KEY_CONTINUE_WATCHING, "[]");
        if (raw == null || raw.trim().isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                StremioModels.ContinueWatchingItem cw =
                        StremioModels.ContinueWatchingItem.fromJson(arr.optJSONObject(i));
                if (cw != null) out.add(cw);
            }
        } catch (JSONException ignored) {
        }
        out.sort((a, b) -> Long.compare(b.updatedAtMs, a.updatedAtMs));
        return out;
    }

    private void saveContinueWatchingLocked(@NonNull List<StremioModels.ContinueWatchingItem> list) {
        JSONArray arr = new JSONArray();
        for (StremioModels.ContinueWatchingItem cw : list) {
            arr.put(cw.toJson());
        }
        prefs.edit().putString(KEY_CONTINUE_WATCHING, arr.toString()).apply();
    }

    @NonNull
    private static String normalizeUrlKey(@Nullable String url) {
        return StremioClient.normalizeManifestUrl(url).toLowerCase(Locale.ROOT);
    }

    @NonNull
    private static String libraryItemKey(@Nullable String type, @Nullable String id) {
        String t = StremioModels.safeStr(type).toLowerCase(Locale.ROOT);
        String i = StremioModels.safeStr(id);
        if (i.isEmpty()) return "";
        return t + ":" + i;
    }
}
