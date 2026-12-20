package com.myplyr.mobile;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.util.List;
import java.util.Locale;
import com.myplyr.mobile.i18n.T;

/**
 * Pure helper for calculating app viewing statistics and disk cache footprint,
 * plus safe one-tap cleanup of temporary caches without touching user libraries/backups.
 */
public final class CacheStatsHelper {

    public static final class StatsSnapshot {
        public final long imageCacheBytes;
        public final long subsCacheBytes;
        public final long ftsDbBytes;
        public final long epgCatalogBytes;
        public final int watchedItemsCount;
        public final long totalWatchMs;
        public final int savedLinksCount;
        public final int subscriptionsCount;

        public StatsSnapshot(
                long imageCacheBytes,
                long subsCacheBytes,
                long ftsDbBytes,
                long epgCatalogBytes,
                int watchedItemsCount,
                long totalWatchMs,
                int savedLinksCount,
                int subscriptionsCount
        ) {
            this.imageCacheBytes = Math.max(0L, imageCacheBytes);
            this.subsCacheBytes = Math.max(0L, subsCacheBytes);
            this.ftsDbBytes = Math.max(0L, ftsDbBytes);
            this.epgCatalogBytes = Math.max(0L, epgCatalogBytes);
            this.watchedItemsCount = Math.max(0, watchedItemsCount);
            this.totalWatchMs = Math.max(0L, totalWatchMs);
            this.savedLinksCount = Math.max(0, savedLinksCount);
            this.subscriptionsCount = Math.max(0, subscriptionsCount);
        }

        public long cleanableBytes() {
            return imageCacheBytes + subsCacheBytes;
        }

        public long totalStorageBytes() {
            return imageCacheBytes + subsCacheBytes + ftsDbBytes + epgCatalogBytes;
        }
    }

    private CacheStatsHelper() {
    }

    public static StatsSnapshot computeStats(Context context) {
        if (context == null) {
            return new StatsSnapshot(0L, 0L, 0L, 0L, 0, 0L, 0, 0);
        }
        Context app = context.getApplicationContext();

        File cacheDir = app.getCacheDir();
        File filesDir = app.getFilesDir();

        long imgBytes = dirBytes(new File(cacheDir, "imgcache"));
        long subsBytes = dirBytes(new File(cacheDir, "subs")) + dirBytes(new File(cacheDir, "subs_ai"));

        long ftsBytes = 0L;
        try {
            File db = app.getDatabasePath("iptv_fts.db");
            if (db != null) {
                ftsBytes += safeLen(db);
                ftsBytes += safeLen(new File(db.getPath() + "-wal"));
                ftsBytes += safeLen(new File(db.getPath() + "-shm"));
            }
        } catch (Throwable ignored) {
        }

        long epgCatBytes = 0L;
        if (filesDir != null && filesDir.exists()) {
            File[] children = filesDir.listFiles();
            if (children != null) {
                for (File f : children) {
                    String n = f.getName();
                    if (n.startsWith("myplyr_epg") || n.startsWith("iptv_catalog")
                            || n.startsWith("iptv_search") || n.startsWith("myplyr_history")) {
                        epgCatBytes += safeLen(f);
                    }
                }
            }
        }
        if (cacheDir != null && cacheDir.exists()) {
            File[] children = cacheDir.listFiles();
            if (children != null) {
                for (File f : children) {
                    String n = f.getName();
                    if (n.startsWith("iptv_search") || n.startsWith("iptv_catalog")) {
                        epgCatBytes += f.isDirectory() ? dirBytes(f) : safeLen(f);
                    }
                }
            }
        }

        int watchedCount = 0;
        long totalWatchMs = 0L;
        try {
            List<JSONObject> hist = HistoryStore.getInstance(app).getAll();
            watchedCount = hist.size();
            for (JSONObject o : hist) {
                long pos = o.optLong("pos", 0L);
                if (pos > 0L) totalWatchMs += pos;
            }
        } catch (Throwable ignored) {
        }

        int linksCount = 0;
        try {
            linksCount = new LinkStore(app).getAll().size();
        } catch (Throwable ignored) {
        }

        int subsCount = 0;
        try {
            subsCount = new IptvStore(app).getAll().size();
        } catch (Throwable ignored) {
        }

        return new StatsSnapshot(
                imgBytes,
                subsBytes,
                ftsBytes,
                epgCatBytes,
                watchedCount,
                totalWatchMs,
                linksCount,
                subsCount
        );
    }

    /** Clears temporary poster & subtitle caches while keeping favorites, history, subscriptions, and backups intact. */
    public static long clearTempCaches(Context context) {
        if (context == null) return 0L;
        Context app = context.getApplicationContext();
        long freed = 0L;
        try {
            File cacheDir = app.getCacheDir();
            freed += dirBytes(new File(cacheDir, "imgcache"));
            freed += dirBytes(new File(cacheDir, "subs"));
            freed += dirBytes(new File(cacheDir, "subs_ai"));

            IptvImageLoader.getInstance().clearDiskCache(app);
            deleteChildren(new File(cacheDir, "subs"));
            deleteChildren(new File(cacheDir, "subs_ai"));
        } catch (Throwable ignored) {
        }
        return freed;
    }

    public static long dirBytes(File dir) {
        if (dir == null || !dir.exists()) return 0L;
        if (dir.isFile()) return safeLen(dir);
        File[] files = dir.listFiles();
        if (files == null) return 0L;
        long sum = 0L;
        for (File f : files) {
            sum += f.isDirectory() ? dirBytes(f) : safeLen(f);
        }
        return sum;
    }

    private static void deleteChildren(File dir) {
        if (dir == null || !dir.exists()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                deleteChildren(f);
            }
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    private static long safeLen(File f) {
        try {
            return (f != null && f.isFile()) ? Math.max(0L, f.length()) : 0L;
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    public static String formatBytes(long bytes) {
        if (bytes <= 0L) return "0 MB";
        double kb = bytes / 1024.0;
        if (kb < 1024.0) {
            return String.format(Locale.US, "%.0f KB", Math.max(1.0, kb));
        }
        double mb = kb / 1024.0;
        if (mb < 1024.0) {
            return String.format(Locale.US, "%.1f MB", mb);
        }
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    public static String formatWatchTime(long totalMs) {
        if (totalMs <= 0L) return T.tr("0 د", "0m");
        long totalMin = totalMs / 60_000L;
        if (totalMin <= 0L) return T.tr("أقل من دقيقة", "Less than a minute");
        long hours = totalMin / 60L;
        long mins = totalMin % 60L;
        if (hours == 0L) {
            return mins + T.tr(" د", "m");
        }
        if (mins == 0L) {
            return hours + T.tr(" س", "h");
        }
        return hours + T.tr(" س ", "h ") + mins + T.tr(" د", "m");
    }
}
