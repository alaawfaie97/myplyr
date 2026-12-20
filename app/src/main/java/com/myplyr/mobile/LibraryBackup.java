package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import com.myplyr.mobile.i18n.T;

/**
 * نسخ احتياطي/استعادة لمكتبة التطبيق كاملة في ملف JSON واحد + نسخة أسبوعية تلقائية.
 * ترقية الصيغة إلى FORMAT = 2 (Milestone 4 - Feature 9).
 *
 * <p>المحتوى المُصدَّر (٨ أقسام أساسية):
 * 1. links (الروابط المحفوظة / المفضلة)
 * 2. history (سجل المشاهدة)
 * 3. favorites (مفضلة قنوات IPTV العامة ولكل اشتراك)
 * 4. series (بيانات وتفضيلات المسلسلات: قائمة المشاهدة، المكتمل، الحلقات، الترتيب)
 * 5. subscriptions (اشتراكات IPTV: قائمة الخوادم، بيانات الاعتماد، المرايا)
 * 6. settings (إعدادات التطبيق وتفضيلات التشغيل)
 * 7. custom_bouquets (الباقات وقوائم القنوات المخصصة)
 * 8. category_privacy (إعدادات قفل وإخفاء الأقسام برمز PIN)
 * 9. stremio (اختياري: إضافات ومكتبة وإعدادات Stremio)
 * 10. bookmarks (اختياري: الإشارات المرجعية للفيديو)
 *
 * <p>التحقق من سلامة النسخة:
 * يتم حساب وفحص بصمة CRC32 على كتلة data.
 * التوافق العكسي: يدعم استيراد نسخ FORMAT = 1 القديمة بسلاسة دون فقدان البيانات.
 */
public final class LibraryBackup {

    private static final String TAG = "LibraryBackup";

    /** إصدار صيغة الملف الحالي — يدعم قراءة FORMAT 1 و FORMAT 2. */
    public static final int FORMAT = 2;
    public static final int FORMAT_LEGACY_1 = 1;

    private static final String APP_ID = "com.myplyr.mobile";

    private static final long WEEK_MS = 7L * 24L * 60L * 60L * 1000L;
    private static final long RETRY_MS = 60L * 60L * 1000L;
    private static final int KEEP_AUTO = 5;
    private static final int KEEP_PREIMPORT = 3;
    private static final int MAX_FILE_BYTES = 64 * 1024 * 1024;
    private static final int HISTORY_MAX = 200;   // نفس سقف HistoryStore.MAX_HISTORY_ITEMS
    private static final int MAP_MAX = 20000;     // نفس سقف SyncManager
    private static final String AUTO_PREFIX = "library-";
    private static final String PREIMPORT_PREFIX = "preimport-";

    // ---- مفاتيح التخزين الفعلية ----
    private static final String P_LINKS = "myplyr_prefs";
    private static final String K_LINKS = "links";
    private static final String P_HISTORY = "myplyr_history";
    private static final String K_HISTORY = "history_list";
    private static final String P_SERIES = "myplyr_series";
    private static final String K_WATCHLIST = "watchlist";
    private static final String K_COMPLETED = "completed";
    private static final String K_EP_WATCHED = "ep_watched";
    private static final String K_EP_UNWATCHED = "ep_unwatched";
    private static final String K_SORT = "sort_mode";
    private static final String K_MANUAL = "manual_series";
    private static final String K_SEED = "seed_version";
    private static final String P_SYNC = "myplyr_sync";
    private static final String K_WATCHED = "watched";
    private static final String K_POS = "pos";
    private static final String K_FAV = "fav";
    private static final String P_IPTV = "myplyr_iptv";
    private static final String K_FAVORITES = "favorites";
    private static final String K_FAVORITES_BY_SUB = "favorites_by_sub";
    private static final String K_FAVORITES_SUB_PREFIX = "favorites_sub_";
    private static final String K_SUBSCRIPTIONS = "subscriptions";

    // ---- مفاتيح جديدة في FORMAT 2 ----
    private static final String P_SETTINGS = "myplyr_settings";
    private static final String P_BOUQUETS = "myplyr_bouquets";
    private static final String K_BOUQUETS = "bouquets";
    private static final String P_ADULT = "myplyr_adult";
    private static final String K_PIN = "adult_pin";
    private static final String K_LOCKED_CATS = "locked_categories";
    private static final String K_HIDDEN_CATS = "hidden_categories";

    // ---- تفضيلات هذا الصنف ----
    private static final String P_SELF = "myplyr_library_backup";
    private static final String S_LAST_OK = "last_ok_ts";
    private static final String S_LAST_ATTEMPT = "last_attempt_ts";
    private static final String S_LAST_FILE = "last_file";
    private static final String S_LAST_ERROR = "last_error";
    private static final String S_LAST_EXPORT_TS = "last_export_ts";
    private static final String S_LAST_EXPORT_FILE = "last_export_file";
    private static final String S_LAST_IMPORT_TS = "last_import_ts";
    private static final String S_LAST_IMPORT_SRC = "last_import_src";
    private static final String S_LAST_IMPORT_MODE = "last_import_mode";
    private static final String S_LAST_IMPORT_COUNTS = "last_import_counts";
    private static final String S_LAST_IMPORT_WARN = "last_import_warning";

    private final Context app;
    private final String appVersionOverride;

    public LibraryBackup(Context ctx) {
        this(ctx, null);
    }

    public LibraryBackup(Context ctx, String appVersionOverride) {
        if (ctx == null) throw new IllegalArgumentException("ctx == null");
        Context c = ctx.getApplicationContext();
        this.app = (c != null) ? c : ctx;
        this.appVersionOverride = appVersionOverride;
    }

    // =========================================================================================
    //  التحقق من صحة وبصمة النسخة (CRC32 Engine)
    // =========================================================================================

    /**
     * حساب قيمة CRC32 لنص JSON الخاص بكتلة data.
     */
    public static long calculateCrc32(String dataJsonString) {
        if (dataJsonString == null) return 0L;
        CRC32 crc = new CRC32();
        crc.update(dataJsonString.getBytes(StandardCharsets.UTF_8));
        return crc.getValue();
    }

    /**
     * التحقق من سلامة وصحة النسخة الاحتياطية وتطابق بصمة CRC32.
     * يُقبل FORMAT 1 و FORMAT 2، ويُرفض أي إصدار أعلى من FORMAT.
     */
    public static boolean validateBackupIntegrity(JSONObject root) {
        if (root == null) return false;
        try {
            int format = root.getInt("format");
            if (format > FORMAT) return false;
            if (!root.has("data")) return false;
            JSONObject data = root.getJSONObject("data");
            
            // في FORMAT 1 إن لم توجد crc32 نعتمد سلامة بنية data
            if (!root.has("crc32")) {
                return format == FORMAT_LEGACY_1;
            }
            
            long expectedCrc = root.getLong("crc32");
            long calculatedCrc = calculateCrc32(data.toString());
            return expectedCrc == calculatedCrc;
        } catch (Exception e) {
            return false;
        }
    }

    // =========================================================================================
    //  النتيجة (أعداد)
    // =========================================================================================

    public static class Counts {
        public int links;
        public int history;
        public int favorites;
        public int favoritesBySub;
        public int watchlist;
        public int completed;
        public int epWatchedFlags;
        public int epUnwatchedFlags;
        public int manualSeries;
        public int watched;
        public int positions;
        public int syncFav;
        public int subscriptions;
        public int settingsKeys;
        public int bouquets;
        public int lockedCategories;
        public int hiddenCategories;
        public int stremioAddons;
        public int stremioLibrary;
        public int bookmarks;
        public int skipped;
        public long bytes;

        public int total() {
            return links + history + favorites + favoritesBySub + watchlist + completed
                    + epWatchedFlags + epUnwatchedFlags + manualSeries
                    + watched + positions + syncFav
                    + subscriptions + bouquets + lockedCategories + hiddenCategories
                    + stremioAddons + stremioLibrary + bookmarks;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("links", links);
                o.put("history", history);
                o.put("favorites", favorites + favoritesBySub);
                o.put("watchlist", watchlist);
                o.put("completed", completed);
                o.put("ep_watched_flags", epWatchedFlags);
                o.put("ep_unwatched_flags", epUnwatchedFlags);
                o.put("manual_series", manualSeries);
                o.put("watched", watched);
                o.put("positions", positions);
                o.put("sync_fav", syncFav);
                o.put("subscriptions", subscriptions);
                o.put("settings_keys", settingsKeys);
                o.put("bouquets", bouquets);
                o.put("locked_categories", lockedCategories);
                o.put("hidden_categories", hiddenCategories);
                if (stremioAddons > 0) o.put("stremio_addons", stremioAddons);
                if (stremioLibrary > 0) o.put("stremio_library", stremioLibrary);
                if (bookmarks > 0) o.put("bookmarks", bookmarks);
                o.put("skipped", skipped);
                o.put("bytes", bytes);
            } catch (JSONException ignored) {
            }
            return o;
        }

        @Override
        public String toString() {
            return T.tr("اشتراكات ", "Subscriptions ") + subscriptions
                    + T.tr(" | روابط ", " | Links ") + links + T.tr(" | سجل ", " | History ") + history + T.tr(" | مفضلة ", " | Favorites ") + (favorites + favoritesBySub)
                    + T.tr(" | باقات ", " | Bouquets ") + bouquets
                    + T.tr(" | أقسام مقفلة ", " | Locked categories ") + lockedCategories
                    + T.tr(" | أنوي مشاهدته ", " | Watchlist ") + watchlist + T.tr(" | مكتمل ", " | Completed ") + completed
                    + T.tr(" | شوهد(مزامنة) ", " | Watched (sync) ") + watched + T.tr(" | مواضع ", " | Positions ") + positions
                    + (stremioAddons > 0 || stremioLibrary > 0
                            ? " | Stremio " + stremioAddons + "/" + stremioLibrary : "")
                    + (bookmarks > 0 ? T.tr(" | إشارات ", " | Bookmarks ") + bookmarks : "")
                    + (skipped > 0 ? T.tr(" | متجاهَل ", " | Skipped ") + skipped : "")
                    + (bytes > 0 ? " | " + bytes + T.tr(" بايت", " bytes") : "");
        }
    }

    public interface Callback {
        void onDone(Counts counts, Exception error);
    }

    // =========================================================================================
    //  التصدير
    // =========================================================================================

    public Counts currentCounts() {
        Plan p = Plan.ofDevice(app);
        return p.counts();
    }

    public Counts exportTo(File out) throws IOException {
        guardWorkerThread("exportTo");
        return writeSnapshot(out, true);
    }

    public void exportAsync(final File out, final Callback cb) {
        new Thread(() -> {
            Counts c = null;
            Exception err = null;
            try {
                c = exportTo(out);
            } catch (Exception e) {
                err = e;
            }
            postToMain(cb, c, err);
        }, "myplyr-backup-export").start();
    }

    /**
     * تصدير النسخة مباشرة عبر OutputStream (مناسب لـ Storage Access Framework SAF).
     */
    public Counts exportToStream(OutputStream out) throws IOException {
        guardWorkerThread("exportToStream");
        if (out == null) throw new IOException("OutputStream is null");
        long started = System.currentTimeMillis();

        JSONObject root = buildSnapshot();
        Counts counts = countsOf(root);
        byte[] bytes = root.toString().getBytes(StandardCharsets.UTF_8);

        out.write(bytes);
        out.flush();
        counts.bytes = bytes.length;

        SharedPreferences sp = self();
        sp.edit()
                .putString(S_LAST_ERROR, "")
                .putLong(S_LAST_EXPORT_TS, started)
                .putString(S_LAST_EXPORT_FILE, "SAF_EXPORT")
                .apply();

        Log.i(TAG, "exportToStream ok — " + counts);
        return counts;
    }

    public void exportToStreamAsync(final OutputStream out, final Callback cb) {
        new Thread(() -> {
            Counts c = null;
            Exception err = null;
            try {
                c = exportToStream(out);
            } catch (Exception e) {
                err = e;
            } finally {
                if (out != null) {
                    try {
                        out.close();
                    } catch (IOException ignored) {}
                }
            }
            postToMain(cb, c, err);
        }, "myplyr-backup-export-stream").start();
    }

    // =========================================================================================
    //  النسخة الاحتياطية المشفّرة (AES-256-GCM + PBKDF2WithHmacSHA256)
    // =========================================================================================

    /**
     * تصدير نسخة احتياطية كاملة مشفّرة بكلمة مرور إلى ملف (PBKDF2 + AES-256-GCM).
     */
    public Counts exportEncryptedTo(File out, String password) throws IOException {
        guardWorkerThread("exportEncryptedTo");
        if (out == null) throw new IOException(T.tr("مسار الملف فارغ", "File path is empty"));
        if (password == null || password.isEmpty()) throw new IOException(T.tr("كلمة المرور مطلوبة", "Password is required"));
        long started = System.currentTimeMillis();

        JSONObject root = buildSnapshot();
        Counts counts = countsOf(root);
        byte[] encrypted;
        try {
            encrypted = EncryptedBackupHelper.encrypt(root.toString(), password);
        } catch (Exception e) {
            throw new IOException(T.tr("فشل التشفير: ", "Encryption failed: ") + e.getMessage(), e);
        }

        File dir = out.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException(T.tr("تعذّر إنشاء المجلد: ", "Could not create the folder: ") + dir.getAbsolutePath());
        }
        File tmp = new File(dir, out.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp, false)) {
            fos.write(encrypted);
            fos.flush();
            try {
                fos.getFD().sync();
            } catch (Exception ignored) {
            }
        } catch (IOException e) {
            deleteQuietly(tmp);
            throw new IOException(T.tr("فشل كتابة النسخة المشفّرة: ", "Failed to write the encrypted backup: ") + e.getMessage(), e);
        }

        if (!moveIntoPlace(tmp, out)) {
            deleteQuietly(tmp);
            throw new IOException(T.tr("تعذّر استبدال الملف الهدف: ", "Could not replace the target file: ") + out.getAbsolutePath());
        }
        counts.bytes = out.length();

        self().edit()
                .putString(S_LAST_ERROR, "")
                .putLong(S_LAST_EXPORT_TS, started)
                .putString(S_LAST_EXPORT_FILE, out.getAbsolutePath())
                .apply();
        Log.i(TAG, "exportEncryptedTo ok: " + out.getAbsolutePath() + " — " + counts);
        return counts;
    }

    public void exportEncryptedAsync(final File out, final String password, final Callback cb) {
        new Thread(() -> {
            Counts c = null;
            Exception err = null;
            try {
                c = exportEncryptedTo(out, password);
            } catch (Exception e) {
                err = e;
            }
            postToMain(cb, c, err);
        }, "myplyr-backup-export-enc").start();
    }

    /**
     * تصدير نسخة احتياطية كاملة مشفّرة بكلمة مرور عبر OutputStream (مناسب لـ SAF).
     */
    public Counts exportEncryptedToStream(OutputStream out, String password) throws IOException {
        guardWorkerThread("exportEncryptedToStream");
        if (out == null) throw new IOException("OutputStream is null");
        if (password == null || password.isEmpty()) throw new IOException(T.tr("كلمة المرور مطلوبة", "Password is required"));
        long started = System.currentTimeMillis();

        JSONObject root = buildSnapshot();
        Counts counts = countsOf(root);
        byte[] encrypted;
        try {
            encrypted = EncryptedBackupHelper.encrypt(root.toString(), password);
        } catch (Exception e) {
            throw new IOException(T.tr("فشل التشفير: ", "Encryption failed: ") + e.getMessage(), e);
        }

        out.write(encrypted);
        out.flush();
        counts.bytes = encrypted.length;

        self().edit()
                .putString(S_LAST_ERROR, "")
                .putLong(S_LAST_EXPORT_TS, started)
                .putString(S_LAST_EXPORT_FILE, "SAF_ENC_EXPORT")
                .apply();
        Log.i(TAG, "exportEncryptedToStream ok — " + counts);
        return counts;
    }

    public void exportEncryptedToStreamAsync(final OutputStream out, final String password, final Callback cb) {
        new Thread(() -> {
            Counts c = null;
            Exception err = null;
            try {
                c = exportEncryptedToStream(out, password);
            } catch (Exception e) {
                err = e;
            } finally {
                if (out != null) {
                    try {
                        out.close();
                    } catch (IOException ignored) {
                    }
                }
            }
            postToMain(cb, c, err);
        }, "myplyr-backup-export-enc-stream").start();
    }

    private Counts writeSnapshot(File out, boolean recordAsExport) throws IOException {
        if (out == null) throw new IOException(T.tr("مسار الملف فارغ", "File path is empty"));
        long started = System.currentTimeMillis();

        JSONObject root = buildSnapshot();
        Counts counts = countsOf(root);

        File dir = out.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException(T.tr("تعذّر إنشاء المجلد: ", "Could not create the folder: ") + dir.getAbsolutePath());
        }

        byte[] bytes = root.toString().getBytes(StandardCharsets.UTF_8);

        File tmp = new File(dir, out.getName() + ".tmp");
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(tmp, false);
            fos.write(bytes);
            fos.flush();
            try {
                fos.getFD().sync();
            } catch (Exception ignored) {
            }
        } catch (IOException e) {
            deleteQuietly(tmp);
            throw new IOException(T.tr("فشل كتابة النسخة المؤقتة: ", "Failed to write the temporary backup: ") + e.getMessage(), e);
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (IOException ignored) {
                }
            }
        }

        // التحقق من الملف المؤقت قبل استبدال الهدف
        try {
            JSONObject check = new JSONObject(readAll(tmp));
            if (!validateBackupIntegrity(check)) {
                throw new IOException(T.tr("فشل التحقق من صحة النسخة المكتوبة (CRC32)", "Verification of the written backup failed (CRC32)"));
            }
        } catch (JSONException e) {
            deleteQuietly(tmp);
            throw new IOException(T.tr("فشل التحقق من النسخة المكتوبة: ", "Failed to verify the written backup: ") + e.getMessage(), e);
        } catch (IOException e) {
            deleteQuietly(tmp);
            throw e;
        }

        if (!moveIntoPlace(tmp, out)) {
            deleteQuietly(tmp);
            throw new IOException(T.tr("تعذّر استبدال الملف الهدف: ", "Could not replace the target file: ") + out.getAbsolutePath());
        }

        counts.bytes = out.length();

        SharedPreferences sp = self();
        SharedPreferences.Editor ed = sp.edit().putString(S_LAST_ERROR, "");
        if (recordAsExport) {
            ed.putLong(S_LAST_EXPORT_TS, started).putString(S_LAST_EXPORT_FILE, out.getAbsolutePath());
        }
        ed.apply();

        Log.i(TAG, "export ok: " + out.getAbsolutePath() + " — " + counts);
        return counts;
    }

    /**
     * يبني JSON النسخة الاحتياطية الكاملة بصيغة FORMAT = 2.
     * يحتوي على المفاتيح الـ 8 الأساسية مع حساب CRC32 الدقيق.
     */
    public JSONObject buildSnapshot() throws IOException {
        JSONObject root = new JSONObject();
        JSONObject data = new JSONObject();
        JSONObject rawFallbacks = new JSONObject();
        List<String> issues = new ArrayList<>();
        try {
            long now = System.currentTimeMillis();
            root.put("app", APP_ID);
            root.put("format", FORMAT); // 2
            root.put("timestamp", now); // Explicit format 2 requirement
            root.put("created_at", now);
            root.put("app_version", appVersion());
            root.put("generator", "LibraryBackup/" + FORMAT);

            // 1. روابط
            data.put("links", storeAwareArray(false, P_LINKS, K_LINKS, rawFallbacks, issues));
            
            // 2. سجل
            data.put("history", storeAwareArray(true, P_HISTORY, K_HISTORY, rawFallbacks, issues));
            
            // 3. مفضلة IPTV
            data.put("favorites", safeArray(P_IPTV, K_FAVORITES, rawFallbacks, issues));
            JSONObject favBySub = exportFavoritesBySub(rawFallbacks, issues);
            if (favBySub.length() > 0) data.put(K_FAVORITES_BY_SUB, favBySub);

            // 4. تفضيلات المسلسلات
            JSONObject series = new JSONObject();
            series.put("watchlist", safeArray(P_SERIES, K_WATCHLIST, rawFallbacks, issues));
            series.put("completed", safeArray(P_SERIES, K_COMPLETED, rawFallbacks, issues));
            series.put("ep_watched", safeArray(P_SERIES, K_EP_WATCHED, rawFallbacks, issues));
            series.put("ep_unwatched", safeArray(P_SERIES, K_EP_UNWATCHED, rawFallbacks, issues));
            series.put("manual_series", safeArray(P_SERIES, K_MANUAL, rawFallbacks, issues));
            series.put("sort_mode", prefInt(P_SERIES, K_SORT, 0));
            series.put("seed_version", prefInt(P_SERIES, K_SEED, 0));
            data.put("series", series);

            // 5. اشتراكات IPTV
            data.put(K_SUBSCRIPTIONS, safeArray(P_IPTV, K_SUBSCRIPTIONS, rawFallbacks, issues));

            // 6. إعدادات التطبيق
            data.put("settings", exportSettings(rawFallbacks, issues));

            // 7. الباقات المخصصة
            data.put("custom_bouquets", exportBouquets(rawFallbacks, issues));

            // 8. خصوصية الأقسام ورمز PIN
            data.put("category_privacy", exportCategoryPrivacy(rawFallbacks, issues));

            // مزامنة الملحقات (watched, pos, fav)
            JSONObject sync = new JSONObject();
            sync.put("watched", safeObject(P_SYNC, K_WATCHED, rawFallbacks, issues));
            sync.put("pos", safeObject(P_SYNC, K_POS, rawFallbacks, issues));
            sync.put("fav", safeObject(P_SYNC, K_FAV, rawFallbacks, issues));
            data.put("sync", sync);

            // 9. بيانات Stremio (اختياري: الإضافات والمكتبة والإعدادات)
            JSONObject stremioData = exportStremio(issues);
            if (stremioData != null && stremioData.length() > 0) {
                data.put("stremio", stremioData);
            }

            // 10. الإشارات المرجعية للفيديو (اختياري)
            JSONObject bookmarksData = exportBookmarks(issues);
            if (countBookmarks(bookmarksData) > 0) {
                data.put("bookmarks", bookmarksData);
            }

            // حساب CRC32 الدقيق على data
            String dataStr = data.toString();
            long crc32Val = calculateCrc32(dataStr);
            root.put("crc32", crc32Val);
            root.put("data", data);

            if (rawFallbacks.length() > 0) {
                root.put("raw_fallbacks", rawFallbacks);
                Log.w(TAG, "export: unreadable sections kept raw: " + issues);
            }
            root.put("counts", countsOf(root).toJson());
            root.put("checksum", checksumOf(data));
        } catch (JSONException e) {
            throw new IOException(T.tr("فشل قراءة المكتبة: ", "Failed to read the library: ") + e.getMessage(), e);
        }
        return root;
    }

    private JSONObject exportSettings(JSONObject rawFallbacks, List<String> issues) {
        JSONObject out = new JSONObject();
        try {
            SharedPreferences sp = app.getSharedPreferences(P_SETTINGS, Context.MODE_PRIVATE);
            Map<String, ?> all = sp.getAll();
            if (all != null) {
                for (Map.Entry<String, ?> entry : all.entrySet()) {
                    String k = entry.getKey();
                    Object v = entry.getValue();
                    if (k != null && v != null) {
                        out.put(k, v);
                    }
                }
            }
        } catch (Exception e) {
            issues.add("settings: " + e.getMessage());
        }
        return out;
    }

    private JSONArray exportBouquets(JSONObject rawFallbacks, List<String> issues) {
        try {
            JSONArray arr = BouquetStore.exportAllBouquetsJson(app);
            if (arr != null && arr.length() > 0) return arr;
        } catch (Exception ignored) {}
        String raw = prefString(P_BOUQUETS, K_BOUQUETS, "[]");
        try {
            return new JSONArray(raw);
        } catch (JSONException e) {
            issues.add("custom_bouquets");
            return new JSONArray();
        }
    }

    private JSONObject exportCategoryPrivacy(JSONObject rawFallbacks, List<String> issues) {
        try {
            JSONObject obj = CategoryPrivacyStore.getInstance(app).exportPrivacyConfigJson();
            if (obj != null && obj.length() > 0) return obj;
        } catch (Exception ignored) {}
        JSONObject out = new JSONObject();
        try {
            SharedPreferences spAdult = app.getSharedPreferences(P_ADULT, Context.MODE_PRIVATE);
            String pin = spAdult.getString(K_PIN, AdultGate.DEFAULT_PIN);
            out.put("pin", (pin != null && !pin.isEmpty()) ? pin : AdultGate.DEFAULT_PIN);

            Set<String> locked = spAdult.getStringSet(K_LOCKED_CATS, Collections.emptySet());
            JSONArray lockedArr = new JSONArray();
            if (locked != null) {
                for (String s : locked) lockedArr.put(s);
            }
            out.put("locked", lockedArr);

            Set<String> hidden = spAdult.getStringSet(K_HIDDEN_CATS, Collections.emptySet());
            JSONArray hiddenArr = new JSONArray();
            if (hidden != null) {
                for (String s : hidden) hiddenArr.put(s);
            }
            out.put("hidden", hiddenArr);
        } catch (Exception e) {
            issues.add("category_privacy: " + e.getMessage());
        }
        return out;
    }

    private JSONObject exportStremio(List<String> issues) {
        try {
            return StremioStore.get(app).exportJson();
        } catch (Throwable t) {
            issues.add("stremio: " + t.getMessage());
            return null;
        }
    }

    private JSONObject exportBookmarks(List<String> issues) {
        try {
            return VideoBookmarkStore.get(app).exportJson();
        } catch (Throwable t) {
            issues.add("bookmarks: " + t.getMessage());
            return null;
        }
    }

    private JSONArray safeArray(String prefs, String key, JSONObject rawFallbacks, List<String> issues) {
        String raw = prefString(prefs, key, "[]");
        try {
            return new JSONArray(raw);
        } catch (JSONException e) {
            issues.add(key);
            try {
                rawFallbacks.put(key, raw);
            } catch (JSONException ignored) {
            }
            return new JSONArray();
        }
    }

    private JSONObject safeObject(String prefs, String key, JSONObject rawFallbacks, List<String> issues) {
        String raw = prefString(prefs, key, "{}");
        try {
            return new JSONObject(raw);
        } catch (JSONException e) {
            issues.add(key);
            try {
                rawFallbacks.put(key, raw);
            } catch (JSONException ignored) {
            }
            return new JSONObject();
        }
    }

    private JSONObject exportFavoritesBySub(JSONObject rawFallbacks, List<String> issues) {
        JSONObject out = new JSONObject();
        try {
            SharedPreferences sp = app.getSharedPreferences(P_IPTV, Context.MODE_PRIVATE);
            Map<String, ?> all = sp.getAll();
            if (all == null) return out;
            for (Map.Entry<String, ?> entry : all.entrySet()) {
                String key = entry.getKey();
                if (key == null || !key.startsWith(K_FAVORITES_SUB_PREFIX)) continue;
                Object value = entry.getValue();
                if (!(value instanceof String)) continue;
                String subId = key.substring(K_FAVORITES_SUB_PREFIX.length());
                if (subId.isEmpty()) continue;
                try {
                    JSONArray arr = new JSONArray((String) value);
                    if (arr.length() > 0) out.put(subId, arr);
                } catch (JSONException ex) {
                    issues.add(key);
                    try {
                        rawFallbacks.put(key, value);
                    } catch (JSONException ignored) {
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    // =========================================================================================
    //  الاستيراد (dry-run ثم تطبيق)
    // =========================================================================================

    public Counts dryRun(File in) throws IOException {
        guardWorkerThread("dryRun");
        return plan(in).counts();
    }

    public Counts dryRunJson(JSONObject root) throws IOException {
        guardWorkerThread("dryRunJson");
        return planFromJson(root).counts();
    }

    public Counts importFrom(File in, boolean merge) throws IOException {
        guardWorkerThread("importFrom");
        Plan p = plan(in);
        if (!merge) snapshotBeforeReplace();
        Counts c = apply(p, merge);
        SharedPreferences.Editor ed = self().edit()
                .putLong(S_LAST_IMPORT_TS, System.currentTimeMillis())
                .putString(S_LAST_IMPORT_SRC, in != null ? in.getName() : "")
                .putString(S_LAST_IMPORT_MODE, merge ? "merge" : "replace")
                .putString(S_LAST_IMPORT_COUNTS, c.toString())
                .putString(S_LAST_IMPORT_WARN, p.warning == null ? "" : p.warning)
                .putString(S_LAST_ERROR, "");
        ed.apply();
        Log.i(TAG, "import ok (" + (merge ? "merge" : "replace") + "): " + c);
        return c;
    }

    public void importAsync(final File in, final boolean merge, final Callback cb) {
        new Thread(() -> {
            Counts c = null;
            Exception err = null;
            try {
                c = importFrom(in, merge);
            } catch (Exception e) {
                err = e;
            }
            postToMain(cb, c, err);
        }, "myplyr-backup-import").start();
    }

    public Counts importFromStream(InputStream in, boolean merge) throws IOException {
        guardWorkerThread("importFromStream");
        if (in == null) throw new IOException("InputStream is null");
        String raw = readAll(in);
        try {
            JSONObject root = new JSONObject(raw);
            return importFromJson(root, merge);
        } catch (JSONException e) {
            throw new IOException(T.tr("JSON غير صالح: ", "Invalid JSON: ") + e.getMessage(), e);
        }
    }

    public void importFromStreamAsync(final InputStream in, final boolean merge, final Callback cb) {
        new Thread(() -> {
            Counts c = null;
            Exception err = null;
            try {
                c = importFromStream(in, merge);
            } catch (Exception e) {
                err = e;
            } finally {
                if (in != null) {
                    try {
                        in.close();
                    } catch (IOException ignored) {}
                }
            }
            postToMain(cb, c, err);
        }, "myplyr-backup-import-stream").start();
    }

    public Counts importFromJson(JSONObject root, boolean merge) throws IOException {
        guardWorkerThread("importFromJson");
        Plan p = planFromJson(root);
        if (!merge) snapshotBeforeReplace();
        Counts c = apply(p, merge);
        SharedPreferences.Editor ed = self().edit()
                .putLong(S_LAST_IMPORT_TS, System.currentTimeMillis())
                .putString(S_LAST_IMPORT_SRC, "JSON_ROOT")
                .putString(S_LAST_IMPORT_MODE, merge ? "merge" : "replace")
                .putString(S_LAST_IMPORT_COUNTS, c.toString())
                .putString(S_LAST_IMPORT_WARN, p.warning == null ? "" : p.warning)
                .putString(S_LAST_ERROR, "");
        ed.apply();
        return c;
    }

    /** يفكّ تشفير بايتات نسخة {@code MYPLYR_ENC_V1} ويتحقق من سلامة JSON وبصمة CRC32. */
    public JSONObject decryptEncryptedBytes(byte[] rawBytes, String password) throws IOException {
        guardWorkerThread("decryptEncryptedBytes");
        if (rawBytes == null || rawBytes.length == 0) throw new IOException(T.tr("ملف النسخة فارغ", "Backup file is empty"));
        if (rawBytes.length > MAX_FILE_BYTES) throw new IOException(T.tr("ملف النسخة أكبر من الحد المسموح (64MB)", "Backup file exceeds the allowed limit (64MB)"));
        if (password == null || password.isEmpty()) throw new IOException(T.tr("كلمة المرور مطلوبة", "Password is required"));
        try {
            String jsonStr = EncryptedBackupHelper.decryptToString(rawBytes, password);
            if (!jsonStr.isEmpty() && jsonStr.charAt(0) == '\uFEFF') {
                jsonStr = jsonStr.substring(1);
            }
            JSONObject root = new JSONObject(jsonStr);
            if (!validateBackupIntegrity(root)) {
                throw new IOException(T.tr("بصمة الملف (CRC32) لا تطابق المحتوى — النسخة تالفة", "File checksum (CRC32) does not match the content — the backup is corrupt"));
            }
            return root;
        } catch (IOException e) {
            throw e;
        } catch (JSONException e) {
            throw new IOException(T.tr("JSON غير صالح بعد فك التشفير: ", "Invalid JSON after decryption: ") + e.getMessage(), e);
        } catch (Exception e) {
            throw new IOException(e.getMessage() != null ? e.getMessage() : T.tr("فشل فك التشفير", "Decryption failed"), e);
        }
    }

    /** يفكّ تشفير تدفق نسخة {@code MYPLYR_ENC_V1} ويتحقق من سلامتها. */
    public JSONObject decryptEncryptedStream(InputStream in, String password) throws IOException {
        guardWorkerThread("decryptEncryptedStream");
        if (in == null) throw new IOException("InputStream is null");
        byte[] bytes = readAllBytes(in);
        return decryptEncryptedBytes(bytes, password);
    }

    public Counts importEncryptedFrom(File in, String password, boolean merge) throws IOException {
        guardWorkerThread("importEncryptedFrom");
        if (in == null || !in.exists() || !in.isFile()) throw new IOException(T.tr("ملف النسخة غير موجود", "Backup file not found"));
        if (in.length() <= 0) throw new IOException(T.tr("ملف النسخة فارغ", "Backup file is empty"));
        if (in.length() > MAX_FILE_BYTES) throw new IOException(T.tr("ملف النسخة أكبر من الحد المسموح (64MB)", "Backup file exceeds the allowed limit (64MB)"));
        byte[] bytes;
        try (FileInputStream fis = new FileInputStream(in)) {
            bytes = readAllBytes(fis);
        }
        JSONObject root = decryptEncryptedBytes(bytes, password);
        return importFromJson(root, merge);
    }

    public void importEncryptedAsync(final File in, final String password, final boolean merge, final Callback cb) {
        new Thread(() -> {
            Counts c = null;
            Exception err = null;
            try {
                c = importEncryptedFrom(in, password, merge);
            } catch (Exception e) {
                err = e;
            }
            postToMain(cb, c, err);
        }, "myplyr-backup-import-enc").start();
    }

    public Counts importEncryptedFromStream(InputStream in, String password, boolean merge) throws IOException {
        guardWorkerThread("importEncryptedFromStream");
        JSONObject root = decryptEncryptedStream(in, password);
        return importFromJson(root, merge);
    }

    public void importEncryptedFromStreamAsync(final InputStream in, final String password, final boolean merge, final Callback cb) {
        new Thread(() -> {
            Counts c = null;
            Exception err = null;
            try {
                c = importEncryptedFromStream(in, password, merge);
            } catch (Exception e) {
                err = e;
            } finally {
                if (in != null) {
                    try {
                        in.close();
                    } catch (IOException ignored) {
                    }
                }
            }
            postToMain(cb, c, err);
        }, "myplyr-backup-import-enc-stream").start();
    }

    private Plan plan(File in) throws IOException {
        if (in == null || !in.exists() || !in.isFile()) throw new IOException(T.tr("ملف النسخة غير موجود", "Backup file not found"));
        if (in.length() <= 0) throw new IOException(T.tr("ملف النسخة فارغ", "Backup file is empty"));
        if (in.length() > MAX_FILE_BYTES) throw new IOException(T.tr("ملف النسخة أكبر من الحد المسموح (64MB)", "Backup file exceeds the allowed limit (64MB)"));

        String raw = readAll(in);
        JSONObject root;
        try {
            root = new JSONObject(raw);
        } catch (JSONException e) {
            throw new IOException(T.tr("JSON غير صالح: ", "Invalid JSON: ") + e.getMessage(), e);
        }
        return planFromJson(root);
    }

    private Plan planFromJson(JSONObject root) throws IOException {
        if (root == null) throw new IOException(T.tr("بنية فارغة", "Empty structure"));

        int fmt = root.optInt("format", -1);
        if (fmt < 1) throw new IOException(T.tr("الملف لا يحتوي على رقم صيغة صالح — ليس نسخة مكتبة", "The file has no valid format number — it is not a library backup"));
        if (fmt > FORMAT) {
            throw new IOException(T.tr("النسخة بصيغة أحدث (", "The backup uses a newer format (") + fmt + T.tr(") من المدعوم في هذا الإصدار (", ") than supported in this version (") + FORMAT + T.tr(") — حدّث التطبيق أولًا", ") — update the app first"));
        }
        JSONObject data = root.optJSONObject("data");
        if (data == null) throw new IOException(T.tr("بنية غير صالحة: لا توجد كتلة data", "Invalid structure: no data block"));

        // التحقق من البصمة CRC32
        if (!validateBackupIntegrity(root)) {
            throw new IOException(T.tr("بصمة الملف (CRC32) لا تطابق المحتوى — النسخة الاحتياطية تالفة أو تم التعديل عليها", "File checksum (CRC32) does not match the content — the backup is corrupt or was modified"));
        }

        Plan p = new Plan();
        p.format = fmt;
        p.appVersion = root.optString("app_version", "");
        p.createdAt = root.optLong("timestamp", root.optLong("created_at", 0));

        // 1. روابط
        if (data.has("links")) {
            p.links = readObjectArray(data, "links", p.c, o -> !o.optString("url", "").trim().isEmpty());
        }

        // 2. سجل
        if (data.has("history")) {
            p.history = readObjectArray(data, "history", p.c, o -> !o.optString("url", "").trim().isEmpty());
            if (p.history != null && p.history.size() > HISTORY_MAX) {
                p.history = capByTs(p.history, HISTORY_MAX);
            }
        }

        // 3. مفضلة IPTV
        if (data.has("favorites")) {
            p.favorites = readObjectArray(data, "favorites", p.c, o -> !o.optString("url", "").trim().isEmpty());
        }
        if (data.has(K_FAVORITES_BY_SUB)) {
            JSONObject bySub = data.optJSONObject(K_FAVORITES_BY_SUB);
            if (bySub == null) throw new IOException(T.tr("بنية غير صالحة: favorites_by_sub ليست كائنًا", "Invalid structure: favorites_by_sub is not an object"));
            JSONObject out = new JSONObject();
            Iterator<String> subIt = bySub.keys();
            while (subIt.hasNext()) {
                String subId = subIt.next();
                if (subId == null || subId.trim().isEmpty()) {
                    p.c.skipped++;
                    continue;
                }
                List<JSONObject> rows = readObjectArray(bySub, subId, p.c, o -> !o.optString("url", "").trim().isEmpty());
                try {
                    out.put(subId, new JSONArray(rows));
                } catch (JSONException ignored) {
                    p.c.skipped++;
                }
            }
            p.favoritesBySub = out;
        }

        // 4. تفضيلات المسلسلات
        if (data.has("series")) {
            JSONObject series = data.optJSONObject("series");
            if (series == null) throw new IOException(T.tr("بنية غير صالحة: series ليست كائنًا", "Invalid structure: series is not an object"));
            if (series.has("watchlist")) p.watchlist = readStringArray(series, "watchlist");
            if (series.has("completed")) p.completed = readStringArray(series, "completed");
            if (series.has("ep_watched")) p.epWatched = readStringArray(series, "ep_watched");
            if (series.has("ep_unwatched")) p.epUnwatched = readStringArray(series, "ep_unwatched");
            if (series.has("manual_series")) {
                p.manual = readObjectArray(series, "manual_series", p.c, o -> !o.optString("t", "").trim().isEmpty() || !o.optString("title", "").trim().isEmpty());
            }
            if (series.has("sort_mode")) p.sortMode = series.optInt("sort_mode", 0);
            if (series.has("seed_version")) p.seedVersion = series.optInt("seed_version", 0);
        }

        // 5. اشتراكات IPTV (جديد)
        if (data.has("subscriptions")) {
            p.subscriptions = readObjectArray(data, "subscriptions", p.c, o -> true);
        }

        // 6. الإعدادات (جديد)
        if (data.has("settings")) {
            p.settings = data.optJSONObject("settings");
        }

        // 7. الباقات المخصصة (جديد)
        if (data.has("custom_bouquets")) {
            p.customBouquets = readObjectArray(data, "custom_bouquets", p.c, o -> o.has("name") || o.has("id"));
        }

        // 8. خصوصية الأقسام (جديد)
        if (data.has("category_privacy")) {
            p.categoryPrivacy = data.optJSONObject("category_privacy");
        }

        // المزامنة القديمة
        if (data.has("sync")) {
            JSONObject sync = data.optJSONObject("sync");
            if (sync == null) throw new IOException(T.tr("بنية غير صالحة: sync ليست كائنًا", "Invalid structure: sync is not an object"));
            if (sync.has("watched")) p.watched = sanitizeTsMap(sync, "watched", p.c);
            if (sync.has("pos")) p.positions = sanitizePosMap(sync, "pos", p.c);
            if (sync.has("fav")) p.fav = sanitizeTsMap(sync, "fav", p.c);
        }

        // 9. بيانات Stremio (اختياري — التوافق العكسي مع النسخ القديمة بدون هذا المفتاح)
        if (data.has("stremio")) {
            JSONObject st = data.optJSONObject("stremio");
            if (st != null) {
                p.stremio = st;
            }
        }

        // 10. الإشارات المرجعية للفيديو (اختياري — التوافق العكسي مع النسخ القديمة بدون هذا المفتاح)
        if (data.has("bookmarks")) {
            JSONObject bm = data.optJSONObject("bookmarks");
            if (bm != null) {
                p.bookmarks = bm;
            }
        }

        return p;
    }

    private Counts apply(Plan p, boolean merge) throws IOException {
        List<String> failed = new ArrayList<>();
        Counts c = p.counts();

        // 1. روابط
        if (p.links != null) {
            try {
                List<JSONObject> cur = merge ? readRows(app, false, P_LINKS, K_LINKS) : Collections.emptyList();
                List<JSONObject> out = merge ? mergeByUrl(cur, p.links, true) : capByTs(p.links, Integer.MAX_VALUE);
                if (!merge) renumberIds(out, Collections.emptySet());
                writeLinks(out, failed);
            } catch (Exception e) {
                failed.add(T.tr("روابط: ", "Links: ") + e.getMessage());
            }
        }

        // 2. سجل
        if (p.history != null) {
            try {
                List<JSONObject> cur = merge ? readRows(app, true, P_HISTORY, K_HISTORY) : Collections.emptyList();
                List<JSONObject> out = merge ? mergeByUrl(cur, p.history, true) : capByTs(p.history, HISTORY_MAX);
                if (!merge) renumberIds(out, Collections.emptySet());
                out = capByTs(out, HISTORY_MAX);
                writeHistory(out, failed);
            } catch (Exception e) {
                failed.add(T.tr("سجل: ", "History: ") + e.getMessage());
            }
        }

        // 3. مفضلة IPTV
        if (p.favorites != null) {
            try {
                List<JSONObject> cur = merge ? parseObjects(prefString(P_IPTV, K_FAVORITES, "[]")) : Collections.emptyList();
                List<JSONObject> out = merge ? mergeByUrl(cur, p.favorites, false) : capByTs(p.favorites, Integer.MAX_VALUE);
                putPref(P_IPTV, new JSONArray(out).toString(), K_FAVORITES, failed, T.tr("مفضلة IPTV", "IPTV favorites"));
            } catch (Exception e) {
                failed.add(T.tr("مفضلة IPTV: ", "IPTV favorites: ") + e.getMessage());
            }
        }
        if (p.favoritesBySub != null) {
            try {
                Iterator<String> subIt = p.favoritesBySub.keys();
                while (subIt.hasNext()) {
                    String subId = subIt.next();
                    JSONArray arr = p.favoritesBySub.optJSONArray(subId);
                    List<JSONObject> incoming = new ArrayList<>();
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o != null) incoming.add(o);
                        }
                    }
                    String prefKey = K_FAVORITES_SUB_PREFIX + subId;
                    List<JSONObject> cur = merge ? parseObjects(prefString(P_IPTV, prefKey, "[]")) : Collections.emptyList();
                    List<JSONObject> out = merge ? mergeByUrl(cur, incoming, false) : capByTs(incoming, Integer.MAX_VALUE);
                    putPref(P_IPTV, new JSONArray(out).toString(), prefKey, failed, T.tr("مفضلة IPTV", "IPTV favorites"));
                }
            } catch (Exception e) {
                failed.add(T.tr("مفضلة IPTV (لكل اشتراك): ", "IPTV favorites (per subscription): ") + e.getMessage());
            }
        }

        // 4. المسلسلات
        writeSet(P_SERIES, K_WATCHLIST, p.watchlist, merge, failed, T.tr("أنوي مشاهدته", "Watchlist"));
        writeSet(P_SERIES, K_COMPLETED, p.completed, merge, failed, T.tr("مكتمل", "Completed"));
        writeSet(P_SERIES, K_EP_WATCHED, p.epWatched, merge, failed, T.tr("حلقات شوهد", "Watched episodes"));
        writeSet(P_SERIES, K_EP_UNWATCHED, p.epUnwatched, merge, failed, T.tr("حلقات غير مشاهد", "Unwatched episodes"));

        if (p.manual != null) {
            try {
                List<JSONObject> out = p.manual;
                if (merge) {
                    List<JSONObject> cur = parseObjects(prefString(P_SERIES, K_MANUAL, "[]"));
                    Set<String> seen = new HashSet<>();
                    for (JSONObject o : cur) seen.add(SeriesPrefs.normTitle(titleOf(o)));
                    out = new ArrayList<>(cur);
                    for (JSONObject o : p.manual) {
                        String k = SeriesPrefs.normTitle(titleOf(o));
                        if (k.isEmpty() || seen.contains(k)) continue;
                        seen.add(k);
                        out.add(o);
                    }
                }
                putPref(P_SERIES, new JSONArray(out).toString(), K_MANUAL, failed, T.tr("مسلسلات يدوية", "Manual series"));
            } catch (Exception e) {
                failed.add(T.tr("مسلسلات يدوية: ", "Manual series: ") + e.getMessage());
            }
        }
        try {
            if (p.sortMode != null && !merge) {
                app.getSharedPreferences(P_SERIES, Context.MODE_PRIVATE).edit().putInt(K_SORT, p.sortMode).apply();
            }
            if (p.seedVersion != null) {
                int cur = prefInt(P_SERIES, K_SEED, 0);
                int val = merge ? Math.max(cur, p.seedVersion) : p.seedVersion;
                app.getSharedPreferences(P_SERIES, Context.MODE_PRIVATE).edit().putInt(K_SEED, val).apply();
            }
        } catch (Exception e) {
            failed.add(T.tr("تفضيلات المسلسلات: ", "Series preferences: ") + e.getMessage());
        }

        // 5. اشتراكات IPTV (جديد)
        if (p.subscriptions != null) {
            try {
                List<JSONObject> cur = merge ? parseObjects(prefString(P_IPTV, K_SUBSCRIPTIONS, "[]")) : Collections.emptyList();
                List<JSONObject> out = merge ? mergeSubscriptions(cur, p.subscriptions) : p.subscriptions;
                putPref(P_IPTV, new JSONArray(out).toString(), K_SUBSCRIPTIONS, failed, T.tr("الاشتراكات", "Subscriptions"));
                if (!out.isEmpty()) {
                    long curId = IptvStore.currentSubId();
                    if (curId <= 0) {
                        IptvStore.setCurrentSubId(app, out.get(0).optLong("id", -1L));
                    }
                }
            } catch (Exception e) {
                failed.add(T.tr("الاشتراكات: ", "Subscriptions: ") + e.getMessage());
            }
        }

        // 6. الإعدادات (جديد)
        if (p.settings != null) {
            try {
                SharedPreferences.Editor ed = app.getSharedPreferences(P_SETTINGS, Context.MODE_PRIVATE).edit();
                Iterator<String> it = p.settings.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    Object v = p.settings.opt(k);
                    if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
                    else if (v instanceof Integer) ed.putInt(k, (Integer) v);
                    else if (v instanceof Long) ed.putLong(k, (Long) v);
                    else if (v instanceof Float || v instanceof Double) ed.putFloat(k, ((Number) v).floatValue());
                    else if (v instanceof String) ed.putString(k, (String) v);
                }
                ed.apply();
            } catch (Exception e) {
                failed.add(T.tr("الإعدادات: ", "Settings: ") + e.getMessage());
            }
        }

        // 7. الباقات المخصصة (جديد)
        if (p.customBouquets != null) {
            try {
                List<JSONObject> cur = merge ? parseObjects(prefString(P_BOUQUETS, K_BOUQUETS, "[]")) : Collections.emptyList();
                List<JSONObject> out = merge ? mergeBouquets(cur, p.customBouquets) : p.customBouquets;
                JSONArray outArr = new JSONArray(out);
                BouquetStore.importAllBouquetsJson(app, outArr);
                putPref(P_BOUQUETS, outArr.toString(), K_BOUQUETS, failed, T.tr("الباقات المخصصة", "Custom bouquets"));
            } catch (Exception e) {
                failed.add(T.tr("الباقات المخصصة: ", "Custom bouquets: ") + e.getMessage());
            }
        }

        // 8. خصوصية الأقسام (جديد)
        if (p.categoryPrivacy != null) {
            try {
                CategoryPrivacyStore.getInstance(app).importPrivacyConfigJson(p.categoryPrivacy, merge);
            } catch (Exception e) {
                failed.add(T.tr("خصوصية الفئات: ", "Category privacy: ") + e.getMessage());
            }
            try {
                String pin = p.categoryPrivacy.optString("pin", "");
                if (!pin.isEmpty()) {
                    AdultGate.setPin(app, pin);
                }
                JSONArray lockedArr = p.categoryPrivacy.optJSONArray("locked");
                if (lockedArr != null) {
                    Set<String> set = new HashSet<>();
                    if (merge) {
                        Set<String> cur = app.getSharedPreferences(P_ADULT, Context.MODE_PRIVATE)
                                .getStringSet(K_LOCKED_CATS, Collections.emptySet());
                        if (cur != null) set.addAll(cur);
                    }
                    for (int i = 0; i < lockedArr.length(); i++) set.add(lockedArr.getString(i));
                    app.getSharedPreferences(P_ADULT, Context.MODE_PRIVATE).edit()
                            .putStringSet(K_LOCKED_CATS, set).apply();
                }
                JSONArray hiddenArr = p.categoryPrivacy.optJSONArray("hidden");
                if (hiddenArr != null) {
                    Set<String> set = new HashSet<>();
                    if (merge) {
                        Set<String> cur = app.getSharedPreferences(P_ADULT, Context.MODE_PRIVATE)
                                .getStringSet(K_HIDDEN_CATS, Collections.emptySet());
                        if (cur != null) set.addAll(cur);
                    }
                    for (int i = 0; i < hiddenArr.length(); i++) set.add(hiddenArr.getString(i));
                    app.getSharedPreferences(P_ADULT, Context.MODE_PRIVATE).edit()
                            .putStringSet(K_HIDDEN_CATS, set).apply();
                }
            } catch (Exception e) {
                failed.add(T.tr("خصوصية الفئات (البالغين): ", "Category privacy (adult): ") + e.getMessage());
            }
        }

        // المزامنة القديمة
        try {
            if (p.watched != null) {
                JSONObject out = merge ? mergeByTs(prefObj(P_SYNC, K_WATCHED), p.watched, true) : capMap(p.watched, MAP_MAX);
                putPref(P_SYNC, out.toString(), K_WATCHED, failed, T.tr("شوهد", "Watched"));
            }
            if (p.positions != null) {
                JSONObject out = merge ? mergeByTs(prefObj(P_SYNC, K_POS), p.positions, false) : capMap(p.positions, MAP_MAX);
                putPref(P_SYNC, out.toString(), K_POS, failed, T.tr("مواضع التوقف", "Resume positions"));
            }
            if (p.fav != null) {
                JSONObject out = merge ? mergeByTs(prefObj(P_SYNC, K_FAV), p.fav, false) : capMap(p.fav, MAP_MAX);
                putPref(P_SYNC, out.toString(), K_FAV, failed, T.tr("مفضلة المزامنة", "Sync favorites"));
            }
        } catch (Exception e) {
            failed.add(T.tr("المزامنة: ", "Sync: ") + e.getMessage());
        }

        // 9. بيانات Stremio (اختياري)
        if (p.stremio != null) {
            try {
                StremioStore.get(app).importJson(p.stremio, merge);
            } catch (Exception e) {
                failed.add("Stremio: " + e.getMessage());
            }
        }

        // 10. الإشارات المرجعية للفيديو (اختياري)
        if (p.bookmarks != null) {
            try {
                VideoBookmarkStore.get(app).importJson(p.bookmarks, merge);
            } catch (Exception e) {
                failed.add("Bookmarks: " + e.getMessage());
            }
        }

        if (!failed.isEmpty()) {
            String msg = T.tr("اكتمل الاستيراد جزئيًا — أقسام فشلت: ", "Import completed partially — failed sections: ") + failed;
            self().edit().putString(S_LAST_ERROR, msg).apply();
            throw new IOException(msg);
        }
        return c;
    }

    private static List<JSONObject> mergeSubscriptions(List<JSONObject> base, List<JSONObject> incoming) {
        List<JSONObject> out = new ArrayList<>(base);
        Set<String> seen = new HashSet<>();
        for (JSONObject o : base) {
            seen.add(subKey(o));
        }
        for (JSONObject in : incoming) {
            String k = subKey(in);
            if (!k.isEmpty() && seen.contains(k)) continue;
            seen.add(k);
            out.add(in);
        }
        return out;
    }

    private static String subKey(JSONObject o) {
        if (o == null) return "";
        long id = o.optLong("id", 0);
        String server = norm(o.optString("server", ""));
        String user = norm(o.optString("username", ""));
        if (!server.isEmpty() && !user.isEmpty()) return server + "/" + user;
        if (id > 0) return String.valueOf(id);
        return norm(o.optString("url", ""));
    }

    private static List<JSONObject> mergeBouquets(List<JSONObject> base, List<JSONObject> incoming) {
        List<JSONObject> out = new ArrayList<>(base);
        Set<String> seen = new HashSet<>();
        for (JSONObject o : base) {
            seen.add(o.optString("id", "") + "_" + o.optString("subId", "") + "_" + norm(o.optString("name", "")));
        }
        for (JSONObject in : incoming) {
            String k = in.optString("id", "") + "_" + in.optString("subId", "") + "_" + norm(in.optString("name", ""));
            if (seen.contains(k)) continue;
            seen.add(k);
            out.add(in);
        }
        return out;
    }

    private void snapshotBeforeReplace() {
        try {
            File dir = backupsDir(app);
            if (dir == null) return;
            File out = new File(dir, PREIMPORT_PREFIX + stamp(System.currentTimeMillis()) + ".json");
            writeSnapshot(out, false);
            prune(dir, PREIMPORT_PREFIX, KEEP_PREIMPORT);
            Log.i(TAG, "pre-import snapshot: " + out.getName());
        } catch (Exception e) {
            Log.w(TAG, "pre-import snapshot failed (ignored)", e);
        }
    }

    // =========================================================================================
    //  النسخة الأسبوعية التلقائية
    // =========================================================================================

    public static void autoBackupIfDue(final Context ctx) {
        if (ctx == null) return;
        final Context c = ctx;
        Thread t = new Thread(() -> {
            try {
                performAutoBackupIfDue(c);
            } catch (Throwable t2) {
                Log.w(TAG, "auto backup worker failed", t2);
            }
        }, "myplyr-library-backup");
        t.setDaemon(true);
        t.start();
    }

    public static boolean performAutoBackupIfDue(Context ctx) {
        if (ctx == null) return false;
        guardWorkerThread("performAutoBackupIfDue");
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        SharedPreferences sp = app.getSharedPreferences(P_SELF, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long lastOk = sp.getLong(S_LAST_OK, 0);
        long lastTry = sp.getLong(S_LAST_ATTEMPT, 0);

        if (lastOk > 0 && now - lastOk < WEEK_MS) return false;
        if (lastTry > 0 && now - lastTry < RETRY_MS) return false;

        sp.edit().putLong(S_LAST_ATTEMPT, now).apply();

        File dir = backupsDir(app);
        if (dir == null || (!dir.isDirectory() && !dir.mkdirs())) {
            sp.edit().putString(S_LAST_ERROR, T.tr("تعذّر إنشاء مجلد النسخ", "Could not create the backup folder")).apply();
            Log.w(TAG, "auto backup: no backups dir");
            return false;
        }

        File out = newUnique(new File(dir, AUTO_PREFIX + stamp(now) + ".json"));
        try {
            Counts c = new LibraryBackup(app).writeSnapshot(out, false);
            sp.edit()
                    .putLong(S_LAST_OK, now)
                    .putString(S_LAST_FILE, out.getName())
                    .putString(S_LAST_ERROR, "")
                    .apply();
            prune(dir, AUTO_PREFIX, KEEP_AUTO);
            Log.i(TAG, "auto backup ok: " + out.getName() + " — " + c);
            return true;
        } catch (Exception e) {
            sp.edit().putString(S_LAST_ERROR, String.valueOf(e.getMessage())).apply();
            Log.w(TAG, "auto backup failed", e);
            return false;
        }
    }

    public static File backupsDir(Context ctx) {
        if (ctx == null) return null;
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        File base = null;
        try {
            base = app.getExternalFilesDir(null);
        } catch (Throwable ignored) {
        }
        if (base == null) {
            try {
                base = app.getFilesDir();
            } catch (Throwable ignored) {
            }
        }
        return base == null ? null : new File(base, "backups");
    }

    public static boolean isBackupDue(Context ctx) {
        if (ctx == null) return false;
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(P_SELF, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long lastOk = sp.getLong(S_LAST_OK, 0);
        long lastTry = sp.getLong(S_LAST_ATTEMPT, 0);
        if (lastOk > 0 && now - lastOk < WEEK_MS) return false;
        return !(lastTry > 0 && now - lastTry < RETRY_MS);
    }

    public static long lastBackupTime(Context ctx) {
        if (ctx == null) return 0;
        return ctx.getApplicationContext().getSharedPreferences(P_SELF, Context.MODE_PRIVATE)
                .getLong(S_LAST_OK, 0);
    }

    public static File[] listAutoBackups(Context ctx) {
        File dir = backupsDir(ctx);
        if (dir == null || !dir.isDirectory()) return new File[0];
        File[] files = dir.listFiles();
        if (files == null) return new File[0];
        List<File> out = new ArrayList<>();
        for (File f : files) {
            if (f != null && f.isFile() && f.getName().startsWith(AUTO_PREFIX) && f.getName().endsWith(".json")) {
                out.add(f);
            }
        }
        sortNewestFirst(out);
        return out.toArray(new File[0]);
    }

    public static File latestBackup(Context ctx) {
        File[] a = listAutoBackups(ctx);
        return a.length > 0 ? a[0] : null;
    }

    public String asText() {
        StringBuilder b = new StringBuilder();
        Counts c = currentCounts();
        SharedPreferences sp = self();
        b.append("LibraryBackup (format ").append(FORMAT).append(T.tr("، إصدار التطبيق ", ", app version ")).append(appVersion()).append(")\n");
        b.append(T.tr("المكتبة الآن: ", "Library now: ")).append(c).append('\n');

        long ok = sp.getLong(S_LAST_OK, 0);
        long tryTs = sp.getLong(S_LAST_ATTEMPT, 0);
        String file = sp.getString(S_LAST_FILE, "");
        b.append(T.tr("آخر نسخة أسبوعية: ", "Last weekly backup: ")).append(ok > 0 ? fmt(ok) : T.tr("لا توجد", "None"))
                .append(file != null && !file.isEmpty() ? " (" + file + ")" : "").append('\n');
        b.append(T.tr("آخر محاولة: ", "Last attempt: ")).append(tryTs > 0 ? fmt(tryTs) : T.tr("لا توجد", "None"))
                .append(T.tr(" — مستحقة الآن: ", " — due now: ")).append(isBackupDue(app) ? T.tr("نعم", "Yes") : T.tr("لا", "No")).append('\n');

        long expTs = sp.getLong(S_LAST_EXPORT_TS, 0);
        b.append(T.tr("آخر تصدير يدوي: ", "Last manual export: ")).append(expTs > 0 ? fmt(expTs) + " — " + sp.getString(S_LAST_EXPORT_FILE, "") : T.tr("لا يوجد", "None")).append('\n');
        long impTs = sp.getLong(S_LAST_IMPORT_TS, 0);
        b.append(T.tr("آخر استيراد: ", "Last import: ")).append(impTs > 0
                ? fmt(impTs) + " [" + sp.getString(S_LAST_IMPORT_MODE, "") + "] " + sp.getString(S_LAST_IMPORT_SRC, "")
                + " — " + sp.getString(S_LAST_IMPORT_COUNTS, "")
                : T.tr("لا يوجد", "None")).append('\n');
        String warn = sp.getString(S_LAST_IMPORT_WARN, "");
        if (warn != null && !warn.isEmpty()) b.append(T.tr("تحذير الاستيراد: ", "Import warning: ")).append(warn).append('\n');

        File dir = backupsDir(app);
        b.append(T.tr("مجلد النسخ: ", "Backup folder: ")).append(dir == null ? T.tr("غير متاح", "Unavailable") : dir.getAbsolutePath()).append('\n');
        File[] auto = listAutoBackups(app);
        b.append(T.tr("النسخ المحفوظة (", "Saved backups (")).append(auto.length).append("/").append(KEEP_AUTO).append("): ");
        for (int i = 0; i < auto.length; i++) {
            b.append(auto[i].getName());
            if (i < auto.length - 1) b.append(", ");
        }
        b.append('\n');
        String err = sp.getString(S_LAST_ERROR, "");
        if (err != null && !err.isEmpty()) b.append(T.tr("آخر خطأ: ", "Last error: ")).append(err).append('\n');
        return b.toString();
    }

    private static final class Plan {
        final Counts c = new Counts();
        int format = FORMAT;
        String appVersion = "";
        long createdAt;
        String warning = "";
        List<JSONObject> links;
        List<JSONObject> history;
        List<JSONObject> favorites;
        JSONObject favoritesBySub;
        List<String> watchlist;
        List<String> completed;
        List<String> epWatched;
        List<String> epUnwatched;
        List<JSONObject> manual;
        List<JSONObject> subscriptions;
        JSONObject settings;
        List<JSONObject> customBouquets;
        JSONObject categoryPrivacy;
        JSONObject stremio;
        JSONObject bookmarks;
        JSONObject watched;
        JSONObject positions;
        JSONObject fav;
        Integer sortMode;
        Integer seedVersion;

        static Plan ofDevice(Context app) {
            Plan p = new Plan();
            p.links = readRows(app, false, P_LINKS, K_LINKS);
            p.history = readRows(app, true, P_HISTORY, K_HISTORY);
            p.favorites = parseObjects(pref(app, P_IPTV, K_FAVORITES, "[]"));
            try {
                JSONObject buckets = new JSONObject();
                Map<String, ?> all = app.getSharedPreferences(P_IPTV, Context.MODE_PRIVATE).getAll();
                if (all != null) {
                    for (Map.Entry<String, ?> entry : all.entrySet()) {
                        String key = entry.getKey();
                        if (key == null || !key.startsWith(K_FAVORITES_SUB_PREFIX)) continue;
                        Object value = entry.getValue();
                        if (!(value instanceof String)) continue;
                        buckets.put(key.substring(K_FAVORITES_SUB_PREFIX.length()), new JSONArray((String) value));
                    }
                }
                p.favoritesBySub = buckets;
            } catch (Exception ignored) {
            }
            p.watchlist = parseStrings(pref(app, P_SERIES, K_WATCHLIST, "[]"));
            p.completed = parseStrings(pref(app, P_SERIES, K_COMPLETED, "[]"));
            p.epWatched = parseStrings(pref(app, P_SERIES, K_EP_WATCHED, "[]"));
            p.epUnwatched = parseStrings(pref(app, P_SERIES, K_EP_UNWATCHED, "[]"));
            p.manual = parseObjects(pref(app, P_SERIES, K_MANUAL, "[]"));
            p.subscriptions = parseObjects(pref(app, P_IPTV, K_SUBSCRIPTIONS, "[]"));
            p.customBouquets = parseObjects(pref(app, P_BOUQUETS, K_BOUQUETS, "[]"));
            if (p.customBouquets == null || p.customBouquets.isEmpty()) {
                try {
                    JSONArray arr = BouquetStore.exportAllBouquetsJson(app);
                    p.customBouquets = parseObjects(arr.toString());
                } catch (Exception ignored) {}
            }
            try {
                p.categoryPrivacy = CategoryPrivacyStore.getInstance(app).exportPrivacyConfigJson();
            } catch (Exception ignored) {}
            try {
                p.stremio = StremioStore.get(app).exportJson();
            } catch (Throwable ignored) {}
            try {
                p.bookmarks = VideoBookmarkStore.get(app).exportJson();
            } catch (Throwable ignored) {}
            p.watched = parseObject(pref(app, P_SYNC, K_WATCHED, "{}"));
            p.positions = parseObject(pref(app, P_SYNC, K_POS, "{}"));
            p.fav = parseObject(pref(app, P_SYNC, K_FAV, "{}"));
            return p;
        }

        Counts counts() {
            Counts c = new Counts();
            c.links = links == null ? 0 : links.size();
            c.history = history == null ? 0 : history.size();
            c.favorites = favorites == null ? 0 : favorites.size();
            c.favoritesBySub = countBuckets(favoritesBySub);
            c.watchlist = watchlist == null ? 0 : watchlist.size();
            c.completed = completed == null ? 0 : completed.size();
            c.epWatchedFlags = epWatched == null ? 0 : epWatched.size();
            c.epUnwatchedFlags = epUnwatched == null ? 0 : epUnwatched.size();
            c.manualSeries = manual == null ? 0 : manual.size();
            c.subscriptions = subscriptions == null ? 0 : subscriptions.size();
            c.settingsKeys = settings == null ? 0 : settings.length();
            c.bouquets = customBouquets == null ? 0 : customBouquets.size();
            if (categoryPrivacy != null) {
                JSONArray locked = categoryPrivacy.optJSONArray("locked");
                c.lockedCategories = locked != null ? locked.length() : 0;
                JSONArray hidden = categoryPrivacy.optJSONArray("hidden");
                c.hiddenCategories = hidden != null ? hidden.length() : 0;
            }
            if (stremio != null) {
                c.stremioAddons = len(stremio.optJSONArray("addons"));
                c.stremioLibrary = len(stremio.optJSONArray("library"));
            }
            c.bookmarks = countBookmarks(bookmarks);
            c.watched = watched == null ? 0 : watched.length();
            c.positions = positions == null ? 0 : positions.length();
            c.syncFav = fav == null ? 0 : fav.length();
            c.skipped = this.c.skipped;
            return c;
        }
    }

    private interface Keys {
        boolean ok(JSONObject o);
    }

    private static List<JSONObject> readObjectArray(JSONObject parent, String key, Counts counter, Keys validator)
            throws IOException {
        JSONArray arr = parent.optJSONArray(key);
        if (arr == null) throw new IOException(T.tr("بنية غير صالحة: ", "Invalid structure: ") + key + T.tr(" ليست مصفوفة", " is not an array"));
        List<JSONObject> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null || !validator.ok(o)) {
                counter.skipped++;
                continue;
            }
            String k = SeriesPrefs.normTitle(o.optString("url", o.optString("t", o.optString("title", o.optString("id", "")))));
            if (!k.isEmpty() && !seen.add(k)) {
                counter.skipped++;
                continue;
            }
            out.add(o);
        }
        return out;
    }

    private static List<String> readStringArray(JSONObject parent, String key) throws IOException {
        JSONArray arr = parent.optJSONArray(key);
        if (arr == null) throw new IOException(T.tr("بنية غير صالحة: ", "Invalid structure: ") + key + T.tr(" ليست مصفوفة", " is not an array"));
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < arr.length(); i++) {
            String v = arr.optString(i, "").trim();
            if (v.isEmpty() || !seen.add(v)) continue;
            out.add(v);
        }
        return out;
    }

    private static JSONObject sanitizeTsMap(JSONObject parent, String key, Counts counter) throws IOException {
        JSONObject src = parent.optJSONObject(key);
        if (src == null) throw new IOException(T.tr("بنية غير صالحة: sync/", "Invalid structure: sync/") + key + T.tr(" ليست كائنًا", " is not an object"));
        JSONObject out = new JSONObject();
        Iterator<String> it = src.keys();
        while (it.hasNext()) {
            String k = it.next();
            Object v = src.opt(k);
            if (k == null || k.trim().isEmpty() || v == null || v == JSONObject.NULL) {
                counter.skipped++;
                continue;
            }
            if (v instanceof JSONObject) {
                JSONObject o = (JSONObject) v;
                if (o.optLong("ts", 0) <= 0 && o.optInt("rm", 0) != 1) {
                    counter.skipped++;
                    continue;
                }
                try {
                    out.put(k, o);
                } catch (JSONException ignored) {
                    counter.skipped++;
                }
            } else if (v instanceof Number) {
                long ts = ((Number) v).longValue();
                if (ts <= 0) {
                    counter.skipped++;
                    continue;
                }
                try {
                    out.put(k, ts);
                } catch (JSONException ignored) {
                    counter.skipped++;
                }
            } else {
                counter.skipped++;
            }
        }
        return capMap(out, MAP_MAX);
    }

    private static JSONObject sanitizePosMap(JSONObject parent, String key, Counts counter) throws IOException {
        JSONObject src = parent.optJSONObject(key);
        if (src == null) throw new IOException(T.tr("بنية غير صالحة: sync/", "Invalid structure: sync/") + key + T.tr(" ليست كائنًا", " is not an object"));
        JSONObject out = new JSONObject();
        Iterator<String> it = src.keys();
        while (it.hasNext()) {
            String k = it.next();
            JSONObject v = src.optJSONObject(k);
            if (k == null || k.trim().isEmpty() || v == null || v.optLong("dur", 0) <= 0 || v.optLong("pos", -1) < 0) {
                counter.skipped++;
                continue;
            }
            try {
                out.put(k, v);
            } catch (JSONException ignored) {
                counter.skipped++;
            }
        }
        return capMap(out, MAP_MAX);
    }

    private static List<JSONObject> mergeByUrl(List<JSONObject> base, List<JSONObject> incoming, boolean keepBaseId) {
        List<JSONObject> out = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        for (JSONObject o : base) {
            out.add(o);
            keys.add(norm(o.optString("url", "")));
        }
        Set<Long> usedIds = new HashSet<>();
        for (JSONObject o : base) usedIds.add(o.optLong("id", 0));
        long maxId = 0;
        for (JSONObject o : base) maxId = Math.max(maxId, o.optLong("id", 0));
        for (JSONObject o : incoming) maxId = Math.max(maxId, o.optLong("id", 0));

        for (JSONObject in : incoming) {
            String k = norm(in.optString("url", ""));
            int idx = k.isEmpty() ? -1 : keys.indexOf(k);
            if (idx >= 0) {
                JSONObject cur = out.get(idx);
                if (in.optLong("ts", 0) > cur.optLong("ts", 0)) {
                    if (keepBaseId) {
                        long id = cur.optLong("id", 0);
                        if (id > 0) {
                            try {
                                in.put("id", id);
                            } catch (JSONException ignored) {
                            }
                        }
                    }
                    if (in.optString("name", "").trim().isEmpty() && in.optString("title", "").trim().isEmpty()) {
                        String keep = cur.optString("name", cur.optString("title", ""));
                        if (!keep.isEmpty()) {
                            try {
                                in.put(cur.has("name") ? "name" : "title", keep);
                            } catch (JSONException ignored) {
                            }
                        }
                    }
                    out.set(idx, in);
                }
                continue;
            }
            if (keepBaseId) {
                long id = in.optLong("id", 0);
                if (id <= 0 || usedIds.contains(id)) {
                    maxId++;
                    try {
                        in.put("id", maxId);
                    } catch (JSONException ignored) {
                    }
                    id = maxId;
                }
                usedIds.add(id);
            }
            out.add(in);
            keys.add(k);
        }
        return capByTs(out, Integer.MAX_VALUE);
    }

    private static void renumberIds(List<JSONObject> list, Set<Long> reserved) {
        Set<Long> used = new HashSet<>(reserved);
        long maxId = 0;
        for (JSONObject o : list) maxId = Math.max(maxId, o.optLong("id", 0));
        for (JSONObject o : list) {
            long id = o.optLong("id", 0);
            if (id <= 0 || !used.add(id)) {
                maxId++;
                try {
                    o.put("id", maxId);
                } catch (JSONException ignored) {
                }
                used.add(maxId);
            }
        }
    }

    private static JSONObject mergeByTs(JSONObject base, JSONObject incoming, boolean numberValues) {
        JSONObject out = new JSONObject();
        try {
            if (base != null) {
                Iterator<String> it = base.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    out.put(k, base.opt(k));
                }
            }
            if (incoming != null) {
                Iterator<String> it = incoming.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    long inTs = tsOf(incoming.opt(k), numberValues);
                    long curTs = tsOf(out.opt(k), numberValues);
                    if (out.has(k) && inTs <= curTs) continue;
                    out.put(k, incoming.opt(k));
                }
            }
        } catch (JSONException ignored) {
        }
        return capMap(out, MAP_MAX);
    }

    private static long tsOf(Object v, boolean numberValues) {
        if (v == null || v == JSONObject.NULL) return 0;
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v;
            return o.optLong("ts", 0);
        }
        return 0;
    }

    private static List<JSONObject> capByTs(List<JSONObject> list, int max) {
        List<JSONObject> out = new ArrayList<>(list);
        Collections.sort(out, (a, b) -> Long.compare(b.optLong("ts", 0), a.optLong("ts", 0)));
        if (max > 0 && out.size() > max) return new ArrayList<>(out.subList(0, max));
        return out;
    }

    private static JSONObject capMap(JSONObject src, int max) {
        if (src == null || src.length() == 0) return src == null ? new JSONObject() : src;
        List<String> keys = new ArrayList<>();
        List<Long> ts = new ArrayList<>();
        Iterator<String> it = src.keys();
        while (it.hasNext()) {
            String k = it.next();
            keys.add(k);
            ts.add(tsOf(src.opt(k), false));
        }
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < keys.size(); i++) idx.add(i);
        Collections.sort(idx, (a, b) -> Long.compare(ts.get(b), ts.get(a)));
        JSONObject out = new JSONObject();
        int n = 0;
        for (Integer i : idx) {
            if (max > 0 && n >= max) break;
            try {
                out.put(keys.get(i), src.opt(keys.get(i)));
            } catch (JSONException ignored) {
            }
            n++;
        }
        return out;
    }

    private static List<JSONObject> storeRows(Context app, boolean history) {
        try {
            List<JSONObject> rows = history ? HistoryStore.getInstance(app).getAll() : new LinkStore(app).getAll();
            if (rows == null || rows.isEmpty()) return null;
            List<JSONObject> out = new ArrayList<>(rows.size());
            for (JSONObject o : rows) {
                if (o != null) out.add(new JSONObject(o.toString()));
            }
            return out.isEmpty() ? null : out;
        } catch (Throwable t) {
            Log.w(TAG, "store read failed (" + (history ? "history" : "links") + "): " + t);
            return null;
        }
    }

    private static boolean hasLegacyBlob(Context app, String prefs, String key) {
        try {
            String raw = app.getSharedPreferences(prefs, Context.MODE_PRIVATE).getString(key, null);
            if (raw == null) return false;
            String t = raw.trim();
            return !t.isEmpty() && !"[]".equals(t);
        } catch (Throwable t) {
            return false;
        }
    }

    private static List<JSONObject> readRows(Context app, boolean history, String prefs, String key) {
        List<JSONObject> store = storeRows(app, history);
        List<JSONObject> legacy = parseObjects(pref(app, prefs, key, "[]"));
        if (store == null) return legacy;
        if (legacy.isEmpty()) return store;
        Set<String> seen = new HashSet<>();
        List<JSONObject> out = new ArrayList<>(store.size() + legacy.size());
        for (JSONObject o : store) {
            seen.add(o.optString("url", ""));
            out.add(o);
        }
        for (JSONObject o : legacy) {
            String u = o.optString("url", "");
            if (!u.isEmpty() && !seen.contains(u)) {
                seen.add(u);
                out.add(o);
            }
        }
        return out;
    }

    private JSONArray storeAwareArray(boolean history, String prefs, String key,
                                      JSONObject rawFallbacks, List<String> issues) {
        if (storeRows(app, history) == null) {
            return safeArray(prefs, key, rawFallbacks, issues);
        }
        JSONArray arr = new JSONArray();
        for (JSONObject o : readRows(app, history, prefs, key)) arr.put(o);
        if (hasLegacyBlob(app, prefs, key)) {
            issues.add((history ? T.tr("سجل", "History") : T.tr("روابط", "Links")) + T.tr(": قُرئت من التخزين الجديد + الصيغة القديمة معًا", ": read from both the new store and the legacy format"));
        }
        return arr;
    }

    private boolean storeIsWriteTarget(boolean history, String prefs, String key) {
        if (!hasLegacyBlob(app, prefs, key)) return true;
        return storeRows(app, history) != null;
    }

    private void writeLinks(List<JSONObject> desired, List<String> failed) {
        if (!storeIsWriteTarget(false, P_LINKS, K_LINKS)) {
            putPref(P_LINKS, new JSONArray(desired).toString(), K_LINKS, failed, T.tr("روابط", "Links"));
            return;
        }
        try {
            LinkStore ls = new LinkStore(app);
            List<JSONObject> cur = ls.getAll();
            Set<String> wanted = new HashSet<>();
            for (JSONObject o : desired) {
                String url = o.optString("url", "").trim();
                if (url.isEmpty()) continue;
                wanted.add(url);
                long id = 0L;
                JSONObject existing = null;
                for (JSONObject c : cur) {
                    if (url.equals(c.optString("url", "").trim())) {
                        existing = c;
                        break;
                    }
                }
                if (existing != null) {
                    id = existing.optLong("id", 0L);
                    String name = o.optString("name", "");
                    if (!name.isEmpty() && !name.equals(existing.optString("name", ""))) ls.rename(id, name);
                } else {
                    id = ls.add(o.optString("name", ""), url);
                }
                if (id > 0L) {
                    long pos = o.optLong("pos", 0L);
                    long dur = o.optLong("dur", 0L);
                    if (pos != 0L || dur != 0L) ls.updatePosition(id, pos, dur);
                    String subUri = o.optString("subtitle_uri", o.optString("sub_uri", ""));
                    if (!subUri.isEmpty()) {
                        ls.updateSubtitle(id, subUri, o.optString("subtitle_name", o.optString("sub_name", "")));
                    }
                }
            }
            for (JSONObject c : cur) {
                String url = c.optString("url", "").trim();
                if (!url.isEmpty() && !wanted.contains(url)) ls.delete(c.optLong("id", 0L));
            }
        } catch (Throwable t) {
            failed.add(T.tr("روابط: ", "Links: ") + t.getMessage());
        }
    }

    private void writeHistory(List<JSONObject> desired, List<String> failed) {
        if (!storeIsWriteTarget(true, P_HISTORY, K_HISTORY)) {
            putPref(P_HISTORY, new JSONArray(desired).toString(), K_HISTORY, failed, T.tr("سجل", "History"));
            return;
        }
        try {
            HistoryStore hs = HistoryStore.getInstance(app);
            List<JSONObject> cur = hs.getAll();
            Set<String> wanted = new HashSet<>();
            for (int i = desired.size() - 1; i >= 0; i--) {
                JSONObject o = desired.get(i);
                String url = o.optString("url", "").trim();
                if (url.isEmpty()) continue;
                wanted.add(url);
                hs.addOrUpdate(o.optString("title", o.optString("name", "")), url,
                        o.optString("iconUrl", ""), o.optString("type", ""),
                        o.optLong("pos", 0L), o.optLong("dur", 0L),
                        o.has("key") ? o.optString("key", "") : null);
            }
            for (JSONObject c : cur) {
                String url = c.optString("url", "").trim();
                if (!url.isEmpty() && !wanted.contains(url)) hs.delete(c.optLong("id", 0L));
            }
        } catch (Throwable t) {
            failed.add(T.tr("سجل: ", "History: ") + t.getMessage());
        }
    }

    private void writeSet(String prefs, String key, List<String> incoming, boolean merge,
                          List<String> failed, String label) {
        if (incoming == null) return;
        try {
            List<String> out = new ArrayList<>(incoming);
            if (merge) {
                Set<String> cur = new HashSet<>(parseStrings(prefString(prefs, key, "[]")));
                cur.addAll(incoming);
                out = new ArrayList<>(cur);
            }
            JSONArray arr = new JSONArray();
            for (String s : out) arr.put(s);
            app.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().putString(key, arr.toString()).apply();
        } catch (Exception e) {
            failed.add(label + ": " + e.getMessage());
        }
    }

    private void putPref(String prefs, String value, String key, List<String> failed, String label) {
        try {
            app.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().putString(key, value).apply();
        } catch (Exception e) {
            failed.add(label + ": " + e.getMessage());
        }
    }

    private SharedPreferences self() {
        return app.getSharedPreferences(P_SELF, Context.MODE_PRIVATE);
    }

    private String prefString(String prefs, String key, String def) {
        try {
            String v = app.getSharedPreferences(prefs, Context.MODE_PRIVATE).getString(key, def);
            return (v == null || v.trim().isEmpty()) ? def : v;
        } catch (Exception e) {
            return def;
        }
    }

    private int prefInt(String prefs, String key, int def) {
        try {
            return app.getSharedPreferences(prefs, Context.MODE_PRIVATE).getInt(key, def);
        } catch (Exception e) {
            return def;
        }
    }

    private JSONObject prefObj(String prefs, String key) {
        return parseObject(prefString(prefs, key, "{}"));
    }

    private static String pref(Context app, String prefs, String key, String def) {
        try {
            String v = app.getSharedPreferences(prefs, Context.MODE_PRIVATE).getString(key, def);
            return (v == null || v.trim().isEmpty()) ? def : v;
        } catch (Exception e) {
            return def;
        }
    }

    private static JSONObject parseObject(String raw) {
        try {
            return new JSONObject(raw);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static List<JSONObject> parseObjects(String raw) {
        List<JSONObject> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) out.add(o);
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    private static List<String> parseStrings(String raw) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String v = arr.optString(i, "").trim();
                if (!v.isEmpty()) out.add(v);
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    private static String titleOf(JSONObject o) {
        String t = o.optString("t", "");
        if (t.isEmpty()) t = o.optString("title", "");
        return t;
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    private static String checksumOf(JSONObject data) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest(data.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format(Locale.US, "%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static int countBuckets(JSONObject buckets) {
        if (buckets == null) return 0;
        int total = 0;
        Iterator<String> it = buckets.keys();
        while (it.hasNext()) {
            total += len(buckets.optJSONArray(it.next()));
        }
        return total;
    }

    public static Counts countsOf(JSONObject root) {
        Counts c = new Counts();
        if (root == null) return c;
        JSONObject data = root.optJSONObject("data");
        if (data == null) return c;
        c.links = len(data.optJSONArray("links"));
        c.history = len(data.optJSONArray("history"));
        c.favorites = len(data.optJSONArray("favorites"));
        c.favoritesBySub = countBuckets(data.optJSONObject(K_FAVORITES_BY_SUB));
        c.subscriptions = len(data.optJSONArray(K_SUBSCRIPTIONS));
        JSONObject settings = data.optJSONObject("settings");
        c.settingsKeys = settings != null ? settings.length() : 0;
        c.bouquets = len(data.optJSONArray("custom_bouquets"));

        JSONObject privacy = data.optJSONObject("category_privacy");
        if (privacy != null) {
            JSONArray locked = privacy.optJSONArray("locked");
            c.lockedCategories = locked != null ? locked.length() : 0;
            JSONArray hidden = privacy.optJSONArray("hidden");
            c.hiddenCategories = hidden != null ? hidden.length() : 0;
        }

        JSONObject series = data.optJSONObject("series");
        if (series != null) {
            c.watchlist = len(series.optJSONArray("watchlist"));
            c.completed = len(series.optJSONArray("completed"));
            c.epWatchedFlags = len(series.optJSONArray("ep_watched"));
            c.epUnwatchedFlags = len(series.optJSONArray("ep_unwatched"));
            c.manualSeries = len(series.optJSONArray("manual_series"));
        }
        JSONObject sync = data.optJSONObject("sync");
        if (sync != null) {
            c.watched = lenObj(sync.optJSONObject("watched"));
            c.positions = lenObj(sync.optJSONObject("pos"));
            c.syncFav = lenObj(sync.optJSONObject("fav"));
        }
        JSONObject stremio = data.optJSONObject("stremio");
        if (stremio != null) {
            c.stremioAddons = len(stremio.optJSONArray("addons"));
            c.stremioLibrary = len(stremio.optJSONArray("library"));
        }
        c.bookmarks = countBookmarks(data.optJSONObject("bookmarks"));
        return c;
    }

    private static int countBookmarks(JSONObject bookmarks) {
        if (bookmarks == null) return 0;
        JSONObject media = bookmarks.optJSONObject("media");
        if (media == null) return 0;
        int total = 0;
        Iterator<String> it = media.keys();
        while (it.hasNext()) {
            JSONArray arr = media.optJSONArray(it.next());
            if (arr != null) total += arr.length();
        }
        return total;
    }

    private static int len(JSONArray a) {
        return a == null ? 0 : a.length();
    }

    private static int lenObj(JSONObject o) {
        return o == null ? 0 : o.length();
    }

    private String appVersion() {
        if (appVersionOverride != null && !appVersionOverride.isEmpty()) return appVersionOverride;
        try {
            android.content.pm.PackageInfo pi = app.getPackageManager()
                    .getPackageInfo(app.getPackageName(), 0);
            String v = pi.versionName;
            if (v != null && !v.isEmpty()) return v + " (" + pi.versionCode + ")";
            return "code:" + pi.versionCode;
        } catch (Exception e) {
            return "unknown";
        }
    }

    private static String stamp(long ts) {
        return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date(ts));
    }

    private static File newUnique(File f) {
        if (!f.exists()) return f;
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            File c = new File(f.getParentFile(), base + "-" + i + ext);
            if (!c.exists()) return c;
        }
        return f;
    }

    private static String fmt(long ts) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(ts));
    }

    public static String readAll(File f) throws IOException {
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            return readAll(in);
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    public static String readAll(InputStream in) throws IOException {
        byte[] bytes = drain(in, -1);
        String s = new String(bytes, StandardCharsets.UTF_8);
        if (!s.isEmpty() && s.charAt(0) == '\uFEFF') s = s.substring(1);
        return s;
    }

    public static byte[] readAllBytes(InputStream in) throws IOException {
        if (in == null) throw new IOException("InputStream is null");
        ByteArrayOutputStream bos = new ByteArrayOutputStream(8192);
        byte[] buf = new byte[16384];
        int total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > MAX_FILE_BYTES) {
                throw new IOException(T.tr("ملف النسخة أكبر من الحد المسموح (64MB)", "Backup file exceeds the allowed limit (64MB)"));
            }
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    private static byte[] drain(InputStream in, long hint) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(hint > 0 && hint < Integer.MAX_VALUE ? (int) hint : 8192);
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    private static boolean moveIntoPlace(File tmp, File target) {
        if (tmp.renameTo(target)) return true;
        if (target.exists() && target.delete()) return tmp.renameTo(target);
        return false;
    }

    private static void deleteQuietly(File f) {
        if (f != null && f.exists()) {
            try {
                f.delete();
            } catch (Exception ignored) {
            }
        }
    }

    private static void prune(File dir, String prefix, int keep) {
        try {
            File[] files = dir.listFiles();
            if (files == null) return;
            List<File> list = new ArrayList<>();
            for (File f : files) {
                if (f != null && f.isFile() && f.getName().startsWith(prefix) && f.getName().endsWith(".json")) {
                    list.add(f);
                }
            }
            if (list.size() <= keep) return;
            sortNewestFirst(list);
            for (int i = keep; i < list.size(); i++) deleteQuietly(list.get(i));
        } catch (Exception e) {
            Log.w(TAG, "prune failed", e);
        }
    }

    private static void sortNewestFirst(List<File> list) {
        Collections.sort(list, (a, b) -> b.getName().compareTo(a.getName()));
    }

    private static void postToMain(final Callback cb, final Counts c, final Exception err) {
        if (cb == null) return;
        try {
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> cb.onDone(c, err));
        } catch (Throwable t) {
            cb.onDone(c, err);
        }
    }

    private static void guardWorkerThread(String what) {
        if (isMainThread()) {
            throw new IllegalStateException(what + T.tr(": لا I/O على خيط الواجهة — استخدم الخيط الخلفي أو النسخة *Async", ": no I/O on the main thread — use a background thread or the *Async variant"));
        }
    }

    private static boolean isMainThread() {
        try {
            android.os.Looper main = android.os.Looper.getMainLooper();
            return main != null && main.getThread() == Thread.currentThread();
        } catch (Throwable t) {
            return false;
        }
    }
}
