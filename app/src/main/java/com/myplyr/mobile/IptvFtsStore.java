package com.myplyr.mobile;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.util.Log;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * SQLite + FTS5 instant search store for IPTV catalogs (Live / VOD / Series).
 *
 * Indexes (subId, section, itemId, name, categoryId, streamUrl, poster, extraJson)
 * along with a normalized searchable text column (normName) for fast (<5ms)
 * Arabic & English prefix/token search.
 *
 * Safely degrades if the device SQLite build lacks FTS5 support or the table is empty.
 */
public class IptvFtsStore extends SQLiteOpenHelper {

    private static final String TAG = "IptvFtsStore";
    private static final String DB_NAME = "iptv_fts.db";
    private static final int DB_VERSION = 1;

    public static final String TABLE_FTS = "iptv_fts";
    public static final String TABLE_META = "iptv_fts_meta";
    public static final int DEFAULT_LIMIT = 500;
    private static final int MAX_QUERY_TOKENS = 8;

    private static volatile IptvFtsStore instance;

    private final Object writeLock = new Object();
    private volatile Boolean fts5Available;

    public static IptvFtsStore getInstance(Context ctx) {
        Context app = ctx != null ? ctx.getApplicationContext() : App.getAppContext();
        if (app == null) return null;
        IptvFtsStore local = instance;
        if (local == null) {
            synchronized (IptvFtsStore.class) {
                local = instance;
                if (local == null) {
                    local = new IptvFtsStore(app);
                    instance = local;
                }
            }
        }
        return local;
    }

    public IptvFtsStore(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        try {
            db.enableWriteAheadLogging();
        } catch (Throwable t) {
            Log.w(TAG, "WAL not enabled: " + t.getMessage());
        }
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        try {
            db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_META + " ("
                    + "subId INTEGER NOT NULL, "
                    + "section TEXT NOT NULL, "
                    + "itemCount INTEGER NOT NULL DEFAULT 0, "
                    + "builtAt INTEGER NOT NULL DEFAULT 0, "
                    + "PRIMARY KEY (subId, section))");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to create meta table: " + t.getMessage());
        }
        createFtsTable(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        onCreate(db);
    }

    private boolean createFtsTable(SQLiteDatabase db) {
        try {
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS " + TABLE_FTS + " USING fts5("
                    + "subId UNINDEXED, "
                    + "section UNINDEXED, "
                    + "itemId UNINDEXED, "
                    + "name, "
                    + "normName, "
                    + "categoryId UNINDEXED, "
                    + "streamUrl UNINDEXED, "
                    + "poster UNINDEXED, "
                    + "extraJson UNINDEXED, "
                    + "tokenize='unicode61', "
                    + "prefix='2 3')");
            fts5Available = Boolean.TRUE;
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "FTS5 unavailable on this device: " + t.getMessage());
            fts5Available = Boolean.FALSE;
            return false;
        }
    }

    /** Returns true if SQLite FTS5 is supported and the virtual table is ready. */
    public boolean isAvailable() {
        Boolean cached = fts5Available;
        if (cached != null) return cached;
        synchronized (writeLock) {
            if (fts5Available != null) return fts5Available;
            try {
                SQLiteDatabase db = getWritableDatabase();
                if (db == null) {
                    fts5Available = Boolean.FALSE;
                    return false;
                }
                if (tableExists(db, TABLE_FTS)) {
                    fts5Available = Boolean.TRUE;
                    return true;
                }
                return createFtsTable(db);
            } catch (Throwable t) {
                Log.w(TAG, "FTS5 availability check failed: " + t.getMessage());
                fts5Available = Boolean.FALSE;
                return false;
            }
        }
    }

    private static boolean tableExists(SQLiteDatabase db, String tableName) {
        try (Cursor c = db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
                new String[]{tableName})) {
            return c != null && c.moveToFirst();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Replaces all indexed items for a given (subId, section) inside a single transaction.
     *
     * @return number of unique items indexed, or 0 on error/unavailability.
     */
    public int replaceSection(long subId, String section, Collection<IptvModels.Item> items) {
        if (!isAvailable()) return 0;
        final long sid = normalizeSubId(subId);
        final String sec = safeSection(section);
        synchronized (writeLock) {
            SQLiteDatabase db = null;
            try {
                db = getWritableDatabase();
                if (db == null) return 0;
                db.beginTransactionNonExclusive();
                db.delete(TABLE_FTS, "subId = ? AND section = ?",
                        new String[]{String.valueOf(sid), sec});

                int count = 0;
                if (items != null && !items.isEmpty()) {
                    String sql = "INSERT INTO " + TABLE_FTS
                            + "(subId, section, itemId, name, normName, categoryId, streamUrl, poster, extraJson) "
                            + "VALUES (?,?,?,?,?,?,?,?,?)";
                    SQLiteStatement stmt = db.compileStatement(sql);
                    Set<String> seenIds = new HashSet<>(Math.min(items.size(), 65536));
                    StringBuilder extraBuf = new StringBuilder(128);
                    try {
                        for (IptvModels.Item it : items) {
                            if (it == null || it.id == null || it.id.isEmpty()
                                    || it.name == null || it.name.isEmpty()) {
                                continue;
                            }
                            if (!seenIds.add(it.id)) continue;

                            String norm = normalizeText(it.name);
                            String extra = buildExtraJson(it, extraBuf);

                            stmt.clearBindings();
                            stmt.bindLong(1, sid);
                            stmt.bindString(2, sec);
                            stmt.bindString(3, it.id);
                            stmt.bindString(4, it.name);
                            stmt.bindString(5, norm);
                            stmt.bindString(6, it.categoryId == null ? "" : it.categoryId);
                            stmt.bindString(7, it.streamUrl == null ? "" : it.streamUrl);
                            stmt.bindString(8, it.iconUrl == null ? "" : it.iconUrl);
                            stmt.bindString(9, extra);
                            stmt.executeInsert();
                            count++;
                        }
                    } finally {
                        try {
                            stmt.close();
                        } catch (Throwable ignored) {
                        }
                    }
                }

                SQLiteStatement metaStmt = db.compileStatement(
                        "INSERT OR REPLACE INTO " + TABLE_META
                                + "(subId, section, itemCount, builtAt) VALUES (?,?,?,?)");
                try {
                    metaStmt.bindLong(1, sid);
                    metaStmt.bindString(2, sec);
                    metaStmt.bindLong(3, count);
                    metaStmt.bindLong(4, System.currentTimeMillis());
                    metaStmt.executeInsert();
                } finally {
                    try {
                        metaStmt.close();
                    } catch (Throwable ignored) {
                    }
                }

                db.setTransactionSuccessful();
                return count;
            } catch (Throwable t) {
                Log.w(TAG, "replaceSection failed (" + sec + "): " + t.getMessage());
                return 0;
            } finally {
                if (db != null) {
                    try {
                        if (db.inTransaction()) db.endTransaction();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    /** Removes all indexed entries for a single (subId, section). */
    public boolean deleteSection(long subId, String section) {
        if (!isAvailable()) return false;
        final long sid = normalizeSubId(subId);
        final String sec = safeSection(section);
        synchronized (writeLock) {
            SQLiteDatabase db = null;
            try {
                db = getWritableDatabase();
                if (db == null) return false;
                db.beginTransactionNonExclusive();
                db.delete(TABLE_FTS, "subId = ? AND section = ?",
                        new String[]{String.valueOf(sid), sec});
                db.delete(TABLE_META, "subId = ? AND section = ?",
                        new String[]{String.valueOf(sid), sec});
                db.setTransactionSuccessful();
                return true;
            } catch (Throwable t) {
                Log.w(TAG, "deleteSection failed: " + t.getMessage());
                return false;
            } finally {
                if (db != null) {
                    try {
                        if (db.inTransaction()) db.endTransaction();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    /** Removes all indexed entries across all sections for a subscription. */
    public boolean deleteSubscription(long subId) {
        if (!isAvailable()) return false;
        final long sid = normalizeSubId(subId);
        synchronized (writeLock) {
            SQLiteDatabase db = null;
            try {
                db = getWritableDatabase();
                if (db == null) return false;
                db.beginTransactionNonExclusive();
                db.delete(TABLE_FTS, "subId = ?", new String[]{String.valueOf(sid)});
                db.delete(TABLE_META, "subId = ?", new String[]{String.valueOf(sid)});
                db.setTransactionSuccessful();
                return true;
            } catch (Throwable t) {
                Log.w(TAG, "deleteSubscription failed: " + t.getMessage());
                return false;
            } finally {
                if (db != null) {
                    try {
                        if (db.inTransaction()) db.endTransaction();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    /** Returns indexed item count for (subId, section), or sum across sections if section is null/all. */
    public int count(long subId, String section) {
        if (!isAvailable()) return 0;
        long sid = normalizeSubId(subId);
        boolean allSections = isAllSection(section);
        try {
            SQLiteDatabase db = getReadableDatabase();
            if (db == null) return 0;
            String sql = allSections
                    ? "SELECT COALESCE(SUM(itemCount), 0) FROM " + TABLE_META + " WHERE subId = ?"
                    : "SELECT COALESCE(itemCount, 0) FROM " + TABLE_META + " WHERE subId = ? AND section = ?";
            String[] args = allSections
                    ? new String[]{String.valueOf(sid)}
                    : new String[]{String.valueOf(sid), safeSection(section)};
            try (Cursor c = db.rawQuery(sql, args)) {
                if (c != null && c.moveToFirst()) {
                    return c.getInt(0);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "count failed: " + t.getMessage());
        }
        return 0;
    }

    /** Returns true if FTS5 is available and has at least one indexed item for (subId, section). */
    public boolean hasSection(long subId, String section) {
        return count(subId, section) > 0;
    }

    /**
     * Instant FTS5 search across one section (live/vod/series) or all sections (null/empty/"all").
     *
     * @param subId   subscription ID (or &lt; 0 to search across all subscriptions)
     * @param section "live", "vod", "series", or "all"/null for cross-section search
     * @param query   user search string (Arabic or English)
     * @param limit   maximum results (&lt;= 0 defaults to {@link #DEFAULT_LIMIT})
     */
    public List<IptvModels.Item> search(long subId, String section, String query, int limit) {
        if (!isAvailable()) return Collections.emptyList();
        String normQ = normalizeText(query);
        if (normQ.isEmpty()) return Collections.emptyList();

        List<String> tokens = tokenizeQuery(normQ);
        if (tokens.isEmpty()) return Collections.emptyList();

        String matchExpr = buildMatchQuery(tokens);
        int cap = limit > 0 ? Math.min(limit, 2000) : DEFAULT_LIMIT;
        boolean filterSub = subId >= 0L;
        boolean allSections = isAllSection(section);
        String sec = allSections ? "" : safeSection(section);
        boolean skipBm25 = tokens.size() == 1 && tokens.get(0).length() < 3;

        StringBuilder sql = new StringBuilder(192);
        sql.append("SELECT subId, section, itemId, name, categoryId, streamUrl, poster, extraJson FROM ")
                .append(TABLE_FTS)
                .append(" WHERE ")
                .append(TABLE_FTS)
                .append(" MATCH ?");
        List<String> argList = new ArrayList<>(4);
        argList.add(matchExpr);
        if (filterSub) {
            sql.append(" AND subId = ?");
            argList.add(String.valueOf(subId));
        }
        if (!allSections) {
            sql.append(" AND section = ?");
            argList.add(sec);
        }
        if (!skipBm25) {
            sql.append(" ORDER BY bm25(").append(TABLE_FTS).append(")");
        }
        sql.append(" LIMIT ?");
        argList.add(String.valueOf(cap));

        List<IptvModels.Item> out = new ArrayList<>();
        try {
            SQLiteDatabase db = getReadableDatabase();
            if (db == null) return out;
            try (Cursor c = db.rawQuery(sql.toString(), argList.toArray(new String[0]))) {
                if (c != null) {
                    while (c.moveToNext()) {
                        IptvModels.Item item = cursorToItem(c);
                        if (item != null) out.add(item);
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "FTS5 search failed: " + t.getMessage());
            return Collections.emptyList();
        }

        if (out.size() > 1) {
            rankHitsInPlace(out, normQ, tokens.get(0));
        }
        return out;
    }

    /** Convenience method to search across Live, VOD, and Series for a subscription. */
    public List<IptvModels.Item> searchAllSections(long subId, String query, int limit) {
        return search(subId, "all", query, limit);
    }

    /** Loads all items stored in FTS5 for a section (fallback when JSON cache is absent). */
    public List<IptvModels.Item> loadSection(long subId, String section) {
        return loadCategory(subId, section, null, 0);
    }

    /**
     * Loads items stored in FTS5 for a section and optional categoryId
     * (empty or {@code "all"} loads across all categories, optionally capped by {@code limit}).
     */
    public List<IptvModels.Item> loadCategory(long subId, String section, String categoryId, int limit) {
        return loadCategory(subId, section, categoryId, limit, 0);
    }

    /**
     * Loads a paginated slice of items stored in FTS5 for a section and optional categoryId
     * (empty or {@code "all"} loads across all categories, with optional {@code limit} and {@code offset}).
     */
    public List<IptvModels.Item> loadCategory(long subId, String section, String categoryId, int limit, int offset) {
        if (!isAvailable()) return Collections.emptyList();
        long sid = normalizeSubId(subId);
        String sec = safeSection(section);
        String cat = categoryId == null ? "" : categoryId.trim();
        boolean allCats = cat.isEmpty() || "all".equalsIgnoreCase(cat);
        int safeOffset = Math.max(0, offset);
        List<IptvModels.Item> out = new ArrayList<>();
        try {
            SQLiteDatabase db = getReadableDatabase();
            if (db == null) return out;
            StringBuilder sql = new StringBuilder(180);
            sql.append("SELECT subId, section, itemId, name, categoryId, streamUrl, poster, extraJson FROM ")
                    .append(TABLE_FTS)
                    .append(" WHERE subId = ? AND section = ?");
            List<String> args = new ArrayList<>(5);
            args.add(String.valueOf(sid));
            args.add(sec);
            if (!allCats) {
                sql.append(" AND categoryId = ?");
                args.add(cat);
            }
            if (limit > 0) {
                sql.append(" LIMIT ? OFFSET ?");
                args.add(String.valueOf(limit));
                args.add(String.valueOf(safeOffset));
            } else if (safeOffset > 0) {
                sql.append(" LIMIT -1 OFFSET ?");
                args.add(String.valueOf(safeOffset));
            }
            try (Cursor c = db.rawQuery(sql.toString(), args.toArray(new String[0]))) {
                if (c != null) {
                    while (c.moveToNext()) {
                        IptvModels.Item item = cursorToItem(c);
                        if (item != null) out.add(item);
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "loadCategory failed: " + t.getMessage());
        }
        return out;
    }

    // ------------------------------------------------------------ Helpers

    /**
     * Normalizes Arabic and English text consistently for both indexing and querying:
     * lowercases, removes Arabic diacritics/tatweel, and unifies alef/ya/ta-marbuta/hamza forms.
     */
    public static String normalizeText(String s) {
        if (s == null || s.isEmpty()) return "";
        String lower = s.toLowerCase(Locale.ROOT).trim();
        if (lower.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            // Strip Arabic tashkeel / harakat and tatweel
            if ((c >= '\u064B' && c <= '\u065F') || c == '\u0670' || c == '\u0640') {
                continue;
            }
            switch (c) {
                case 'أ':
                case 'إ':
                case 'آ':
                    sb.append('ا');
                    break;
                case 'ى':
                case 'ئ':
                    sb.append('ي');
                    break;
                case 'ة':
                    sb.append('ه');
                    break;
                case 'ؤ':
                    sb.append('و');
                    break;
                default:
                    sb.append(c);
                    break;
            }
        }
        return sb.toString().trim();
    }

    private static List<String> tokenizeQuery(String normQuery) {
        List<String> tokens = new ArrayList<>(4);
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < normQuery.length(); i++) {
            char c = normQuery.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                cur.append(c);
            } else if (cur.length() > 0) {
                tokens.add(cur.toString());
                cur.setLength(0);
                if (tokens.size() >= MAX_QUERY_TOKENS) break;
            }
        }
        if (cur.length() > 0 && tokens.size() < MAX_QUERY_TOKENS) {
            tokens.add(cur.toString());
        }
        return tokens;
    }

    private static String buildMatchQuery(List<String> tokens) {
        StringBuilder sb = new StringBuilder(tokens.size() * 14 + 12);
        sb.append("normName : ");
        for (int i = 0; i < tokens.size(); i++) {
            if (i > 0) sb.append(' ');
            String tok = tokens.get(i).replace("\"", "\"\"");
            sb.append('"').append(tok).append("\"*");
        }
        return sb.toString();
    }

    private static void rankHitsInPlace(List<IptvModels.Item> hits, final String normQ, final String firstTok) {
        final String wordPrefix = " " + firstTok;
        Collections.sort(hits, new Comparator<IptvModels.Item>() {
            @Override
            public int compare(IptvModels.Item a, IptvModels.Item b) {
                String na = normalizeText(a.name);
                String nb = normalizeText(b.name);
                int ra = rankFor(na, normQ, wordPrefix);
                int rb = rankFor(nb, normQ, wordPrefix);
                if (ra != rb) return ra - rb;
                int c = na.compareTo(nb);
                if (c != 0) return c;
                return na.length() - nb.length();
            }
        });
    }

    private static int rankFor(String normName, String normQ, String wordPrefix) {
        if (normName.startsWith(normQ)) return 0;
        if (normName.contains(wordPrefix)) return 1;
        return 2;
    }

    private static IptvModels.Item cursorToItem(Cursor c) {
        String section = c.getString(1);
        String id = c.getString(2);
        String name = c.getString(3);
        if (id == null || id.isEmpty() || name == null || name.isEmpty()) return null;
        String categoryId = c.getString(4);
        String streamUrl = c.getString(5);
        String poster = c.getString(6);
        String extraJson = c.getString(7);

        String ext = LiveStreamHelper.normalizeContainerExt(section, "");
        int num = 0;
        String rating = "";
        String year = "";
        long added = 0L;
        String epgChannelId = "";
        int tvArchive = 0;
        int tvArchiveDuration = 0;

        if (extraJson != null && !extraJson.isEmpty()) {
            try {
                JSONObject o = new JSONObject(extraJson);
                ext = LiveStreamHelper.normalizeContainerExt(section, o.optString("ext", ""));
                num = o.optInt("num", 0);
                rating = o.optString("rating", "");
                year = o.optString("year", "");
                added = o.optLong("added", 0L);
                epgChannelId = o.optString("epg", "");
                tvArchive = o.optInt("tv_archive", 0);
                tvArchiveDuration = o.optInt("tv_archive_duration", 0);
            } catch (Throwable ignored) {
            }
        }

        IptvModels.Item item = new IptvModels.Item(
                id,
                name,
                poster == null ? "" : poster,
                ext,
                section == null ? "" : section,
                (streamUrl != null && !streamUrl.isEmpty()) ? streamUrl : null,
                categoryId == null ? "" : categoryId,
                num);
        item.rating = rating;
        item.year = year;
        item.added = added;
        item.epgChannelId = epgChannelId;
        item.tvArchive = tvArchive;
        item.tvArchiveDuration = tvArchiveDuration;
        return item;
    }

    private static String buildExtraJson(IptvModels.Item it, StringBuilder sb) {
        sb.setLength(0);
        sb.append('{');
        boolean any = false;
        if (it.containerExt != null && !it.containerExt.isEmpty()) {
            appendJsonString(sb, "ext", it.containerExt, any);
            any = true;
        }
        if (it.num != 0) {
            appendJsonInt(sb, "num", it.num, any);
            any = true;
        }
        if (it.rating != null && !it.rating.isEmpty()) {
            appendJsonString(sb, "rating", it.rating, any);
            any = true;
        }
        if (it.year != null && !it.year.isEmpty()) {
            appendJsonString(sb, "year", it.year, any);
            any = true;
        }
        if (it.added > 0L) {
            if (any) sb.append(',');
            sb.append("\"added\":").append(it.added);
            any = true;
        }
        if (it.epgChannelId != null && !it.epgChannelId.isEmpty()) {
            appendJsonString(sb, "epg", it.epgChannelId, any);
            any = true;
        }
        if (it.tvArchive > 0) {
            appendJsonInt(sb, "tv_archive", it.tvArchive, any);
            any = true;
        }
        if (it.tvArchiveDuration > 0) {
            appendJsonInt(sb, "tv_archive_duration", it.tvArchiveDuration, any);
            any = true;
        }
        sb.append('}');
        return any ? sb.toString() : "";
    }

    private static void appendJsonString(StringBuilder sb, String key, String val, boolean comma) {
        if (comma) sb.append(',');
        sb.append('"').append(key).append("\":").append(JSONObject.quote(val));
    }

    private static void appendJsonInt(StringBuilder sb, String key, int val, boolean comma) {
        if (comma) sb.append(',');
        sb.append('"').append(key).append("\":").append(val);
    }

    private static long normalizeSubId(long subId) {
        return subId > 0L ? subId : 0L;
    }

    private static boolean isAllSection(String section) {
        return section == null || section.trim().isEmpty() || "all".equalsIgnoreCase(section.trim());
    }

    private static String safeSection(String section) {
        if (section == null || section.isEmpty()) return "all";
        return section.replaceAll("[^a-zA-Z0-9_]", "").toLowerCase(Locale.ROOT);
    }
}
