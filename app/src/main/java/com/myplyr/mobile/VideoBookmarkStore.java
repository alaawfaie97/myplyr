package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Thread-safe SharedPreferences JSON store ("myplyr_bookmarks") for per-video
 * timestamped bookmarks, keyed by normalized media key (posKey / url).
 *
 * <p>Enforces up to {@value #MAX_BOOKMARKS_PER_MEDIA} bookmarks per media (sorted
 * ascending by {@code positionMs}) and up to {@value #MAX_MEDIA_KEYS} media keys
 * with deterministic LRU eviction. Supports full JSON export and merge/replace import.
 */
public final class VideoBookmarkStore {

    public static final String PREFS_NAME = "myplyr_bookmarks";
    private static final String KEY_DATA = "bookmarks_v1";
    private static final int EXPORT_VERSION = 1;

    public static final int MAX_BOOKMARKS_PER_MEDIA = 50;
    public static final int MAX_MEDIA_KEYS = 200;

    public static final class Bookmark {
        @NonNull
        public final String id;
        public final long positionMs;
        @NonNull
        public final String label;
        public final long createdAtMs;

        public Bookmark(@NonNull String id, long positionMs, @Nullable String label, long createdAtMs) {
            String cleanId = id == null ? "" : id.trim();
            this.id = cleanId.isEmpty() ? UUID.randomUUID().toString() : cleanId;
            this.positionMs = Math.max(0L, positionMs);
            this.label = label == null ? "" : label.trim();
            this.createdAtMs = createdAtMs > 0L ? createdAtMs : System.currentTimeMillis();
        }

        @NonNull
        public Bookmark withLabel(@Nullable String newLabel) {
            return new Bookmark(this.id, this.positionMs, newLabel, this.createdAtMs);
        }

        @NonNull
        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("id", id);
                obj.put("positionMs", positionMs);
                obj.put("label", label);
                obj.put("createdAtMs", createdAtMs);
            } catch (JSONException ignored) {
            }
            return obj;
        }

        @Nullable
        public static Bookmark fromJson(@Nullable JSONObject obj) {
            if (obj == null) {
                return null;
            }
            String id = obj.optString("id", "").trim();
            if (id.isEmpty()) {
                return null;
            }
            long posMs = obj.has("positionMs")
                    ? obj.optLong("positionMs", -1L)
                    : obj.optLong("pos", -1L);
            if (posMs < 0L) {
                return null;
            }
            String label = obj.optString("label", "");
            long createdAt = obj.has("createdAtMs")
                    ? obj.optLong("createdAtMs", 0L)
                    : obj.optLong("createdAt", 0L);
            return new Bookmark(id, posMs, label, createdAt);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Bookmark)) return false;
            Bookmark other = (Bookmark) o;
            return positionMs == other.positionMs
                    && createdAtMs == other.createdAtMs
                    && id.equals(other.id)
                    && label.equals(other.label);
        }

        @Override
        public int hashCode() {
            return Objects.hash(id, positionMs, label, createdAtMs);
        }
    }

    private static final Comparator<Bookmark> POSITION_COMPARATOR = (a, b) -> {
        int cmp = Long.compare(a.positionMs, b.positionMs);
        if (cmp != 0) return cmp;
        cmp = Long.compare(a.createdAtMs, b.createdAtMs);
        if (cmp != 0) return cmp;
        return a.id.compareTo(b.id);
    };

    private static final class MediaRecord {
        final List<Bookmark> sorted = new ArrayList<>();
        final List<String> createdOrderIds = new ArrayList<>();
    }

    private static volatile VideoBookmarkStore instance;

    private final SharedPreferences prefs;
    private final Object lock = new Object();
    private final LinkedHashMap<String, MediaRecord> cache = new LinkedHashMap<>(16, 0.75f, false);

    private VideoBookmarkStore(@NonNull SharedPreferences prefs) {
        this.prefs = prefs;
        loadLocked();
    }

    @NonNull
    public static VideoBookmarkStore get(@NonNull Context context) {
        Context app = context.getApplicationContext();
        Context c = app != null ? app : context;
        SharedPreferences currentPrefs = c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        VideoBookmarkStore s = instance;
        if (s == null || s.prefs != currentPrefs) {
            synchronized (VideoBookmarkStore.class) {
                s = instance;
                if (s == null || s.prefs != currentPrefs) {
                    s = new VideoBookmarkStore(currentPrefs);
                    instance = s;
                }
            }
        }
        return s;
    }

    /**
     * Creates an isolated store backed by the provided {@link SharedPreferences} for JVM unit tests.
     */
    @NonNull
    public static VideoBookmarkStore createForTesting(@NonNull SharedPreferences prefs) {
        return new VideoBookmarkStore(prefs);
    }

    /**
     * Normalizes a media key (posKey or stream/file URL) so trivial whitespace and HTTP(S)
     * scheme/host casing differences map to the same bookmark bucket.
     */
    @NonNull
    public static String normalizeMediaKey(@Nullable String rawKey) {
        if (rawKey == null) {
            return "";
        }
        String trimmed = rawKey.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            try {
                URI uri = URI.create(trimmed);
                String scheme = uri.getScheme();
                String authority = uri.getRawAuthority();
                if (scheme != null && authority != null) {
                    StringBuilder sb = new StringBuilder();
                    sb.append(scheme.toLowerCase(Locale.ROOT)).append("://");
                    sb.append(authority.toLowerCase(Locale.ROOT));
                    String path = uri.getRawPath();
                    if (path != null) {
                        sb.append(path);
                    }
                    String query = uri.getRawQuery();
                    if (query != null) {
                        sb.append('?').append(query);
                    }
                    String fragment = uri.getRawFragment();
                    if (fragment != null) {
                        sb.append('#').append(fragment);
                    }
                    return sb.toString();
                }
            } catch (Exception ignored) {
                int schemeEnd = trimmed.indexOf("://");
                if (schemeEnd > 0) {
                    String scheme = trimmed.substring(0, schemeEnd).toLowerCase(Locale.ROOT);
                    int restStart = schemeEnd + 3;
                    int slash = trimmed.indexOf('/', restStart);
                    if (slash >= 0) {
                        String hostPart = trimmed.substring(restStart, slash).toLowerCase(Locale.ROOT);
                        return scheme + "://" + hostPart + trimmed.substring(slash);
                    }
                    return scheme + "://" + trimmed.substring(restStart).toLowerCase(Locale.ROOT);
                }
            }
        }
        return trimmed;
    }

    /**
     * Resolves the effective normalized media key from {@code posKey}, falling back to {@code fallbackUrl}.
     */
    @NonNull
    public static String resolveMediaKey(@Nullable String posKey, @Nullable String fallbackUrl) {
        String key = normalizeMediaKey(posKey);
        return !key.isEmpty() ? key : normalizeMediaKey(fallbackUrl);
    }

    @Nullable
    public Bookmark add(@Nullable String mediaKey, long positionMs, @Nullable String label) {
        String key = normalizeMediaKey(mediaKey);
        if (key.isEmpty() || positionMs < 0L) {
            return null;
        }
        long now = System.currentTimeMillis();
        Bookmark created = new Bookmark(UUID.randomUUID().toString(), positionMs, label, now);

        synchronized (lock) {
            MediaRecord rec = cache.get(key);
            if (rec == null) {
                rec = new MediaRecord();
            }
            touchKeyLocked(key, rec);

            while (rec.sorted.size() >= MAX_BOOKMARKS_PER_MEDIA) {
                evictOldestBookmarkLocked(rec);
            }
            rec.sorted.add(created);
            rec.createdOrderIds.add(created.id);
            rec.sorted.sort(POSITION_COMPARATOR);

            enforceMaxMediaKeysLocked();
            saveLocked();
        }
        return created;
    }

    public boolean updateLabel(@Nullable String mediaKey, @Nullable String bookmarkId, @Nullable String newLabel) {
        String key = normalizeMediaKey(mediaKey);
        String cleanId = bookmarkId == null ? "" : bookmarkId.trim();
        if (key.isEmpty() || cleanId.isEmpty()) {
            return false;
        }
        synchronized (lock) {
            MediaRecord rec = cache.get(key);
            if (rec == null) {
                return false;
            }
            for (int i = 0; i < rec.sorted.size(); i++) {
                Bookmark cur = rec.sorted.get(i);
                if (cur.id.equals(cleanId)) {
                    rec.sorted.set(i, cur.withLabel(newLabel));
                    rec.sorted.sort(POSITION_COMPARATOR);
                    touchKeyLocked(key, rec);
                    saveLocked();
                    return true;
                }
            }
            return false;
        }
    }

    public boolean delete(@Nullable String mediaKey, @Nullable String bookmarkId) {
        String key = normalizeMediaKey(mediaKey);
        String cleanId = bookmarkId == null ? "" : bookmarkId.trim();
        if (key.isEmpty() || cleanId.isEmpty()) {
            return false;
        }
        synchronized (lock) {
            MediaRecord rec = cache.get(key);
            if (rec == null) {
                return false;
            }
            boolean removed = false;
            for (int i = rec.sorted.size() - 1; i >= 0; i--) {
                if (rec.sorted.get(i).id.equals(cleanId)) {
                    rec.sorted.remove(i);
                    removed = true;
                }
            }
            if (!removed) {
                return false;
            }
            rec.createdOrderIds.remove(cleanId);
            if (rec.sorted.isEmpty()) {
                cache.remove(key);
            } else {
                touchKeyLocked(key, rec);
            }
            saveLocked();
            return true;
        }
    }

    @NonNull
    public List<Bookmark> getForMedia(@Nullable String mediaKey) {
        String key = normalizeMediaKey(mediaKey);
        if (key.isEmpty()) {
            return Collections.emptyList();
        }
        synchronized (lock) {
            MediaRecord rec = cache.get(key);
            if (rec == null || rec.sorted.isEmpty()) {
                return Collections.emptyList();
            }
            touchKeyLocked(key, rec);
            return Collections.unmodifiableList(new ArrayList<>(rec.sorted));
        }
    }

    public int getCountForMedia(@Nullable String mediaKey) {
        String key = normalizeMediaKey(mediaKey);
        if (key.isEmpty()) {
            return 0;
        }
        synchronized (lock) {
            MediaRecord rec = cache.get(key);
            return rec == null ? 0 : rec.sorted.size();
        }
    }

    public int getMediaKeyCount() {
        synchronized (lock) {
            return cache.size();
        }
    }

    public boolean clearForMedia(@Nullable String mediaKey) {
        String key = normalizeMediaKey(mediaKey);
        if (key.isEmpty()) {
            return false;
        }
        synchronized (lock) {
            MediaRecord removed = cache.remove(key);
            if (removed == null) {
                return false;
            }
            saveLocked();
            return true;
        }
    }

    public void clearAll() {
        synchronized (lock) {
            cache.clear();
            saveLocked();
        }
    }

    /**
     * Exports all bookmarks and LRU order as a portable JSON object for backup support.
     */
    @NonNull
    public JSONObject exportJson() {
        synchronized (lock) {
            return serializeLocked();
        }
    }

    /**
     * Imports bookmarks from an exported JSON payload.
     *
     * @param obj   JSON produced by {@link #exportJson()}
     * @param merge {@code true} to merge into existing bookmarks (deduplicating by id);
     *              {@code false} to replace all existing bookmarks
     * @return number of bookmarks imported
     */
    public int importJson(@Nullable JSONObject obj, boolean merge) {
        if (obj == null) {
            return 0;
        }
        JSONObject mediaObj = obj.optJSONObject("media");
        if (mediaObj == null) {
            return 0;
        }
        JSONArray orderArr = obj.optJSONArray("order");

        synchronized (lock) {
            if (!merge) {
                cache.clear();
            }

            Set<String> orderedKeys = new LinkedHashSet<>();
            if (orderArr != null) {
                for (int i = 0; i < orderArr.length(); i++) {
                    String k = orderArr.optString(i, "");
                    if (!k.trim().isEmpty()) {
                        orderedKeys.add(k);
                    }
                }
            }
            Iterator<String> extraKeys = mediaObj.keys();
            while (extraKeys.hasNext()) {
                orderedKeys.add(extraKeys.next());
            }

            int importedCount = 0;
            for (String rawKey : orderedKeys) {
                JSONArray arr = mediaObj.optJSONArray(rawKey);
                if (arr == null) {
                    continue;
                }
                String normKey = normalizeMediaKey(rawKey);
                if (normKey.isEmpty()) {
                    continue;
                }

                List<Bookmark> incomingList = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    Bookmark bm = Bookmark.fromJson(arr.optJSONObject(i));
                    if (bm != null) {
                        incomingList.add(bm);
                    }
                }
                if (incomingList.isEmpty()) {
                    continue;
                }

                MediaRecord rec = merge ? cache.get(normKey) : null;
                if (rec == null) {
                    rec = new MediaRecord();
                }

                for (Bookmark incoming : incomingList) {
                    int existingIdx = -1;
                    for (int i = 0; i < rec.sorted.size(); i++) {
                        if (rec.sorted.get(i).id.equals(incoming.id)) {
                            existingIdx = i;
                            break;
                        }
                    }
                    if (existingIdx >= 0) {
                        Bookmark prev = rec.sorted.get(existingIdx);
                        if (!prev.equals(incoming)) {
                            rec.sorted.set(existingIdx, incoming);
                            importedCount++;
                        }
                    } else {
                        while (rec.sorted.size() >= MAX_BOOKMARKS_PER_MEDIA) {
                            evictOldestBookmarkLocked(rec);
                        }
                        rec.sorted.add(incoming);
                        rec.createdOrderIds.add(incoming.id);
                        importedCount++;
                    }
                }

                if (!rec.sorted.isEmpty()) {
                    rec.sorted.sort(POSITION_COMPARATOR);
                    touchKeyLocked(normKey, rec);
                }
            }

            enforceMaxMediaKeysLocked();
            saveLocked();
            return importedCount;
        }
    }

    // =========================================================================
    // Internal Persistence & Eviction Helpers
    // =========================================================================

    private void touchKeyLocked(@NonNull String key, @NonNull MediaRecord rec) {
        cache.remove(key);
        cache.put(key, rec);
    }

    private void enforceMaxMediaKeysLocked() {
        while (cache.size() > MAX_MEDIA_KEYS) {
            Iterator<String> it = cache.keySet().iterator();
            if (!it.hasNext()) {
                break;
            }
            it.next();
            it.remove();
        }
    }

    private void evictOldestBookmarkLocked(@NonNull MediaRecord rec) {
        if (rec.sorted.isEmpty()) {
            return;
        }
        String victimId = null;
        if (!rec.createdOrderIds.isEmpty()) {
            victimId = rec.createdOrderIds.remove(0);
        }
        if (victimId != null) {
            for (int i = 0; i < rec.sorted.size(); i++) {
                if (rec.sorted.get(i).id.equals(victimId)) {
                    rec.sorted.remove(i);
                    return;
                }
            }
        }
        // Fallback: drop bookmark with lowest createdAtMs
        int oldestIdx = 0;
        long minCreated = rec.sorted.get(0).createdAtMs;
        for (int i = 1; i < rec.sorted.size(); i++) {
            if (rec.sorted.get(i).createdAtMs < minCreated) {
                minCreated = rec.sorted.get(i).createdAtMs;
                oldestIdx = i;
            }
        }
        rec.sorted.remove(oldestIdx);
    }

    private void loadLocked() {
        cache.clear();
        String raw = prefs.getString(KEY_DATA, "");
        if (raw == null || raw.trim().isEmpty()) {
            return;
        }
        try {
            JSONObject root = new JSONObject(raw);
            JSONObject mediaObj = root.optJSONObject("media");
            if (mediaObj == null) {
                return;
            }
            JSONArray orderArr = root.optJSONArray("order");
            Set<String> orderedKeys = new LinkedHashSet<>();
            if (orderArr != null) {
                for (int i = 0; i < orderArr.length(); i++) {
                    String k = orderArr.optString(i, "");
                    if (!k.trim().isEmpty()) {
                        orderedKeys.add(k);
                    }
                }
            }
            Iterator<String> extraKeys = mediaObj.keys();
            while (extraKeys.hasNext()) {
                orderedKeys.add(extraKeys.next());
            }

            for (String rawKey : orderedKeys) {
                String normKey = normalizeMediaKey(rawKey);
                if (normKey.isEmpty()) {
                    continue;
                }
                JSONArray arr = mediaObj.optJSONArray(rawKey);
                if (arr == null) {
                    continue;
                }
                MediaRecord rec = cache.get(normKey);
                if (rec == null) {
                    rec = new MediaRecord();
                }
                for (int i = 0; i < arr.length(); i++) {
                    Bookmark bm = Bookmark.fromJson(arr.optJSONObject(i));
                    if (bm != null) {
                        boolean dup = false;
                        for (Bookmark existing : rec.sorted) {
                            if (existing.id.equals(bm.id)) {
                                dup = true;
                                break;
                            }
                        }
                        if (!dup) {
                            while (rec.sorted.size() >= MAX_BOOKMARKS_PER_MEDIA) {
                                evictOldestBookmarkLocked(rec);
                            }
                            rec.sorted.add(bm);
                            rec.createdOrderIds.add(bm.id);
                        }
                    }
                }
                if (!rec.sorted.isEmpty()) {
                    rec.sorted.sort(POSITION_COMPARATOR);
                    touchKeyLocked(normKey, rec);
                }
            }
            enforceMaxMediaKeysLocked();
        } catch (JSONException ignored) {
        }
    }

    @NonNull
    private JSONObject serializeLocked() {
        JSONObject root = new JSONObject();
        JSONArray orderArr = new JSONArray();
        JSONObject mediaObj = new JSONObject();
        try {
            for (Map.Entry<String, MediaRecord> entry : cache.entrySet()) {
                String key = entry.getKey();
                MediaRecord rec = entry.getValue();
                if (rec == null || rec.sorted.isEmpty()) {
                    continue;
                }
                orderArr.put(key);
                JSONArray arr = new JSONArray();
                for (Bookmark bm : rec.sorted) {
                    arr.put(bm.toJson());
                }
                mediaObj.put(key, arr);
            }
            root.put("version", EXPORT_VERSION);
            root.put("order", orderArr);
            root.put("media", mediaObj);
        } catch (JSONException ignored) {
        }
        return root;
    }

    private void saveLocked() {
        JSONObject payload = serializeLocked();
        prefs.edit().putString(KEY_DATA, payload.toString()).apply();
    }
}
