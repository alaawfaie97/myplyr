package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * تخزين الروابط المحفوظة.
 *
 * v2 (قابل للنمو): لم يعد يُكتب ملف الـprefs كاملاً في كل إضافة/تعديل.
 * التخزين الفعلي: سجل JSONL إضافي في filesDir (سطر لكل عملية) + فهرس كامل في الذاكرة:
 *   {"o":{...العنصر...}}   إضافة/تعديل عنصر بمعرّفه
 *   {"__del":&lt;id&gt;}          حذف
 *   {"__clear":1}          تفريغ كامل
 * الكتابة مؤجلة (write-behind) على خيط خلفي واحد مع تكتيل العمليات، ويُضغط السجل
 * دورياً (tmp + rename ذرّي بعد التحقق بقراءة الملف مرة أخرى) فيبقى حجم الملف متناسباً
 * مع عدد العناصر الحيّة لا مع عدد العمليات.
 *
 * التوافق: الواجهة العامة (public API) لم تتغيّر إطلاقاً — نفس الأصناف والدوال والتواقيع.
 * الترحيل: عند أول قراءة تُقرأ الصيغة القديمة من prefs ("links") وتُكتب JSONL ثم يُتحقّق
 * من قراءتها، وتُحفظ نسخة أصلية بايتية في myplyr_links_legacy.json، ولا يُحذف المفتاح
 * القديم إلا بعد نجاح كل ذلك. وإن فشل أي خطوة يبقى العمل على prefs كما اليوم (بلا فقدان).
 */
public class LinkStore {

    private static final String TAG = "LinkStore";
    private static final String PREFS = "myplyr_prefs";
    private static final String KEY = "links";

    // ---------------- v2: تخزين قابل للنمو ----------------
    private static final String FILE_NAME = "myplyr_links.jsonl";
    private static final String TMP_NAME = "myplyr_links.jsonl.tmp";
    private static final String LEGACY_BACKUP_NAME = "myplyr_links_legacy.json";
    private static final String LEGACY_EXTRA_NAME = "myplyr_links_legacy_restored.json";
    private static final String OP_CLEAR = "{\"__clear\":1}";
    /** تأجيل الإفراغ (تكتيل كتابات) بالميلي ثانية. */
    private static final long FLUSH_DELAY_MS = 200L;
    /** إفراغ فوري على خيط الخلفية عند تجمّع هذا العدد من العمليات المعلّقة. */
    private static final int HARD_FLUSH_OPS = 256;
    /** أصغر عدد أسطر يسمح بالضغط. */
    private static final int COMPACT_MIN_LINES = 1000;
    /** يُضغط السجل إذا تجاوز max(COMPACT_MIN_LINES, العدد الحيّ × هذا المعامل). */
    private static final int COMPACT_FACTOR = 3;
    /** أقصى انتظار لتحميل الخلفية قبل التحميل المتزامن كخطة بديلة. */
    // لا انتظار لتحميل خيط خلفي في مسار القراءة: انتظار خيط الواجهة كان يسبب ANR
    // ("failed to complete startup") عند أول قراءة على جهاز مشغول بالـI/O.
    // التحميل يجري مرة واحدة على خيط المستدعي الأول، ثم يبقى الفهرس كاملًا بالذاكرة.
    private static final int MAX_WRITE_RETRIES = 8;

    private final Context context;
    private final SharedPreferences sp;
    private final Engine engine;
    /** يُضبط إذا تعذّر إنشاء/ترحيل التخزين القابل للنمو → نعمل على prefs كما قبل. */
    private volatile boolean useLegacy = false;

    private static final ConcurrentHashMap<String, Engine> ENGINES = new ConcurrentHashMap<>();

    public LinkStore(Context ctx) {
        this.context = ctx != null ? ctx.getApplicationContext() : null;
        this.sp = ctx != null ? ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE) : null;
        this.engine = openEngine();
    }

    // ==================================================================== API

    public List<JSONObject> getAll() {
        Engine e = liveEngine();
        if (e != null) return e.snapshot();
        return legacyGetAll();
    }

    public JSONObject get(long id) {
        for (JSONObject o : getAll()) {
            if (o.optLong("id") == id) return o;
        }
        return null;
    }

    /**
     * v7.18.0: توحيد الروابط المكررة.
     * كان كل تشغيل لقناة/فيلم/ملف محلي بلا معرّف ينشئ بطاقة جديدة، فتتراكم عشرات
     * البطاقات المكررة في الرئيسية و«كمّل المشاهدة». الآن: نفس الرابط ⇒ نفس البطاقة
     * (يُحدَّث الاسم والوقت فقط) ويُعاد معرّفها.
     */
    public long add(String name, String url) {
        if (url != null && !url.trim().isEmpty()) {
            String cleanUrl = url.trim();
            for (JSONObject existing : getAll()) {
                if (existing != null && cleanUrl.equals(existing.optString("url"))) {
                    long existingId = existing.optLong("id");
                    touch(existingId, name);
                    return existingId;
                }
            }
        }
        long id = System.currentTimeMillis();
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("name", name);
            o.put("url", url);
            o.put("pos", 0L);
            o.put("dur", 0L);
            o.put("ts", id);
        } catch (JSONException ignored) {
        }
        Engine e = liveEngine();
        if (e != null) {
            long stored = e.upsert(o);
            return stored > 0L ? stored : id;
        }
        List<JSONObject> list = legacyGetAll();
        list.add(o);
        saveAll(list);
        return id;
    }

    /** يحدّث اسم/وقت بطاقة موجودة بلا إنشاء بطاقة جديدة (يُستخدم في توحيد الروابط المكررة). */
    private void touch(long id, String name) {
        if (id <= 0) return;
        Engine e = liveEngine();
        if (e != null) {
            e.touch(id, name);
            return;
        }
        List<JSONObject> list = legacyGetAll();
        for (JSONObject o : list) {
            if (o != null && o.optLong("id") == id) {
                try {
                    if (name != null && !name.trim().isEmpty()) o.put("name", name.trim());
                    o.put("ts", System.currentTimeMillis());
                } catch (JSONException ignored) {
                }
                break;
            }
        }
        saveAll(list);
    }

    public void updatePosition(long id, long pos, long dur) {
        if (id <= 0) return;
        Engine e = liveEngine();
        if (e != null) {
            e.updatePosition(id, pos, dur);
            return;
        }
        List<JSONObject> list = legacyGetAll();
        boolean found = false;
        for (JSONObject o : list) {
            if (o != null && o.optLong("id") == id) {
                try {
                    o.put("pos", pos);
                    o.put("dur", dur);
                    o.put("ts", System.currentTimeMillis());
                } catch (JSONException ignored) {
                }
                found = true;
                break;
            }
        }
        if (found) saveAll(list);
    }

    public void updateSubtitle(long id, String subtitleUri, String subtitleName) {
        if (id <= 0) return;
        Engine e = liveEngine();
        if (e != null) {
            e.updateSubtitle(id, subtitleUri, subtitleName);
            return;
        }
        List<JSONObject> list = legacyGetAll();
        boolean found = false;
        for (JSONObject o : list) {
            if (o != null && o.optLong("id") == id) {
                try {
                    if (subtitleUri != null && !subtitleUri.isEmpty()) {
                        o.put("subtitle_uri", subtitleUri);
                        o.put("subtitle_name", subtitleName != null ? subtitleName : "");
                        o.put("sub_uri", subtitleUri);
                        o.put("sub_name", subtitleName != null ? subtitleName : "");
                    } else {
                        o.remove("subtitle_uri");
                        o.remove("subtitle_name");
                        o.remove("sub_uri");
                        o.remove("sub_name");
                    }
                } catch (JSONException ignored) {
                }
                found = true;
                break;
            }
        }
        if (found) saveAll(list);
    }

    public void updateUrl(long id, String url) {
        if (id <= 0) return;
        Engine e = liveEngine();
        if (e != null) {
            e.updateUrl(id, url);
            return;
        }
        List<JSONObject> list = legacyGetAll();
        boolean found = false;
        for (JSONObject o : list) {
            if (o != null && o.optLong("id") == id) {
                try {
                    o.put("url", url);
                } catch (JSONException ignored) {
                }
                found = true;
                break;
            }
        }
        if (found) saveAll(list);
    }

    public void rename(long id, String name) {
        if (id <= 0) return;
        Engine e = liveEngine();
        if (e != null) {
            e.rename(id, name);
            return;
        }
        List<JSONObject> list = legacyGetAll();
        boolean found = false;
        for (JSONObject o : list) {
            if (o != null && o.optLong("id") == id) {
                try {
                    o.put("name", name);
                } catch (JSONException ignored) {
                }
                found = true;
                break;
            }
        }
        if (found) saveAll(list);
    }

    public boolean delete(long id) {
        if (id <= 0) return false;
        Engine e = liveEngine();
        if (e != null) return e.delete(id);
        List<JSONObject> list = legacyGetAll();
        if (list == null || list.isEmpty()) return false;
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            JSONObject item = list.get(i);
            if (item != null && item.optLong("id") == id) {
                list.remove(i);
                found = true;
                break;
            }
        }
        if (!found) {
            return false;
        }
        saveAll(list);
        return true;
    }

    /** يحذف كل الروابط. يعيد عدد المحذوف. */
    public int deleteAll() {
        return deleteAllExcept(null);
    }

    /**
     * v7.9.2: يحذف كل الروابط ما عدا المعرّفات في {@code keepIds} (null = احذف الكل).
     *
     * <p>يُكتب الملف كإعادة كتابة كاملة (سجل + العناصر الباقية) لا كحذف عنصر عنصر، فلا تبقى
     * آثار للعناصر المحذوفة. الملفات المحمّلة على القرص لا تُمس — هذا حذف مداخل المكتبة فقط.
     *
     * @return عدد العناصر المحذوفة.
     */
    public synchronized int deleteAllExcept(java.util.Set<Long> keepIds) {
        List<JSONObject> all = getAll();
        List<JSONObject> keep = new ArrayList<>();
        int removed = 0;
        for (JSONObject o : all) {
            if (o == null) continue;
            long id = o.optLong("id", 0L);
            if (keepIds != null && keepIds.contains(id)) {
                keep.add(o);
            } else {
                removed++;
            }
        }
        if (removed <= 0) return 0;
        Engine e = liveEngine();
        if (e != null) {
            e.replaceAll(keep);
        } else {
            saveAll(keep);
        }
        return removed;
    }

    // ============================================================ legacy path

    /** المسار القديم (prefs) — يُستعمل فقط إذا تعذّر التخزين القابل للنمو. */
    private List<JSONObject> legacyGetAll() {
        List<JSONObject> list = new ArrayList<>();
        if (sp == null) return list;
        String raw = sp.getString(KEY, "[]");
        if (raw == null || raw.trim().isEmpty() || raw.trim().equals("[]")) {
            return list;
        }

        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj != null) {
                    list.add(obj);
                }
            }
        } catch (JSONException e) {
            Log.e(TAG, "Corrupted links JSON detected, backing up and recovering", e);
            backupCorruptedData(raw);
            list = recoverFromRaw(raw, context, sp, true);
        }
        Collections.sort(list, (a, b) -> Long.compare(b.optLong("ts"), a.optLong("ts")));
        return list;
    }

    private void saveAll(List<JSONObject> list) {
        if (list == null) return;
        Engine e = liveEngine();
        if (e != null) {
            e.replaceAll(list);
            return;
        }
        saveAllPrefs(sp, list);
    }

    private static void saveAllPrefs(SharedPreferences sp, List<JSONObject> list) {
        if (sp == null || list == null) return;
        JSONArray arr = new JSONArray();
        for (JSONObject o : list) {
            if (o != null) arr.put(o);
        }
        sp.edit().putString(KEY, arr.toString()).apply();
    }

    private static void backupCorruptedData(Context context, SharedPreferences sp, String raw) {
        if (sp == null || raw == null) return;
        try {
            long now = System.currentTimeMillis();
            sp.edit()
                    .putString("links_recovered_" + now, raw)
                    .putBoolean("has_recovered_corrupt_links", true)
                    .putLong("last_corrupt_recovery_ts", now)
                    .apply();

            if (context != null) {
                File extDir = context.getExternalFilesDir(null);
                if (extDir != null) {
                    writeFile(new File(extDir, "saved_links_recovered.txt"), raw);
                }
                File intDir = context.getFilesDir();
                if (intDir != null) {
                    writeFile(new File(intDir, "saved_links_recovered.txt"), raw);
                }
            }
        } catch (Exception ex) {
            Log.e(TAG, "Failed backing up corrupted links", ex);
        }
    }

    private void backupCorruptedData(String raw) {
        backupCorruptedData(context, sp, raw);
    }

    private static void writeFile(File file, String content) {
        if (file == null || content == null) return;
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(file, false);
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (Exception e) {
            Log.e(TAG, "Failed writing file: " + file.getAbsolutePath(), e);
        } finally {
            closeQuietly(fos);
        }
    }

    /**
     * استرجاع عناصر من نص تالف (نفس الخوارزمية السابقة بلا تغيير في السلوك).
     * persist = true يكتب الناتج في prefs (المسار القديم).
     */
    private static List<JSONObject> recoverFromRaw(String raw, Context ctx, SharedPreferences sp, boolean persist) {
        List<JSONObject> recovered = new ArrayList<>();
        if (raw == null) return recovered;
        String trimmed = raw.trim();

        // 1. Try lightweight syntax fixes (bracket balance, trailing commas)
        String candidate = trimmed;
        if (!candidate.startsWith("[")) {
            int firstBracket = candidate.indexOf('[');
            if (firstBracket >= 0) {
                candidate = candidate.substring(firstBracket);
            } else {
                candidate = "[" + candidate;
            }
        }
        if (!candidate.endsWith("]")) {
            int lastBracket = candidate.lastIndexOf(']');
            if (lastBracket >= 0) {
                candidate = candidate.substring(0, lastBracket + 1);
            } else {
                candidate = candidate + "]";
            }
        }
        candidate = candidate.replaceAll(",\\s*\\]", "]");
        candidate = candidate.replaceAll(",\\s*,", ",");

        try {
            JSONArray arr = new JSONArray(candidate);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj != null) {
                    recovered.add(obj);
                }
            }
            if (!recovered.isEmpty()) {
                Log.i(TAG, "Lightweight syntax recovery succeeded with " + recovered.size() + " items");
                if (persist) saveAllPrefs(sp, recovered);
                return recovered;
            }
        } catch (Exception ignored) {}

        // 2. Scan and extract individual JSONObjects
        try {
            int len = trimmed.length();
            int i = 0;
            while (i < len) {
                char c = trimmed.charAt(i);
                if (c == '{') {
                    int start = i;
                    int depth = 0;
                    boolean inQuotes = false;
                    boolean escape = false;
                    int end = -1;
                    for (int j = start; j < len; j++) {
                        char ch = trimmed.charAt(j);
                        if (escape) {
                            escape = false;
                            continue;
                        }
                        if (ch == '\\') {
                            escape = true;
                            continue;
                        }
                        if (ch == '"') {
                            inQuotes = !inQuotes;
                            continue;
                        }
                        if (!inQuotes) {
                            if (ch == '{') depth++;
                            else if (ch == '}') {
                                depth--;
                                if (depth == 0) {
                                    end = j;
                                    break;
                                }
                            }
                        }
                    }
                    if (end != -1) {
                        String objStr = trimmed.substring(start, end + 1);
                        try {
                            JSONObject obj = new JSONObject(objStr);
                            if (obj.has("id") || obj.has("url")) {
                                recovered.add(obj);
                            }
                        } catch (JSONException e) {
                            try {
                                org.json.JSONTokener tokener = new org.json.JSONTokener(objStr);
                                Object val = tokener.nextValue();
                                if (val instanceof JSONObject) {
                                    JSONObject obj = (JSONObject) val;
                                    if (obj.has("id") || obj.has("url")) {
                                        recovered.add(obj);
                                    }
                                }
                            } catch (Exception ignored2) {}
                        }
                        i = end + 1;
                        continue;
                    }
                }
                i++;
            }
        } catch (Exception ex) {
            Log.e(TAG, "Object extraction recovery error", ex);
        }

        if (!recovered.isEmpty()) {
            Log.i(TAG, "Recovered " + recovered.size() + " items from corrupt links");
            if (persist) saveAllPrefs(sp, recovered);
        }

        return recovered;
    }

    public static boolean hasRecoveredBackup(Context ctx) {
        if (ctx == null) return false;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return sp.getBoolean("has_recovered_corrupt_links", false);
    }

    public static void clearRecoveredBackupFlag(Context ctx) {
        if (ctx == null) return;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        sp.edit().putBoolean("has_recovered_corrupt_links", false).apply();
    }

    public static File getRecoveredBackupFile(Context ctx) {
        if (ctx == null) return null;
        File extDir = ctx.getExternalFilesDir(null);
        if (extDir != null) {
            File f = new File(extDir, "saved_links_recovered.txt");
            if (f.exists() && f.length() > 0) return f;
        }
        File intDir = ctx.getFilesDir();
        if (intDir != null) {
            File f2 = new File(intDir, "saved_links_recovered.txt");
            if (f2.exists() && f2.length() > 0) return f2;
        }
        return extDir != null ? new File(extDir, "saved_links_recovered.txt") : null;
    }

    public static String autoName(String url) {
        try {
            Uri u = Uri.parse(url);
            String path = u.getLastPathSegment();
            if (path != null && !path.isEmpty()) {
                path = Uri.decode(path);
                int dot = path.lastIndexOf('.');
                if (dot > 0) path = path.substring(0, dot);
                path = path.replace('_', ' ').replace('-', ' ').replaceAll("\\s+", " ").trim();
                if (!path.isEmpty()) return path;
            }
            String host = u.getHost();
            if (host != null && !host.isEmpty()) return host;
        } catch (Exception ignored) {
        }
        return url;
    }

    public static class EpisodeInfo {
        public final String seriesBase;
        public final int episodeNum;

        public EpisodeInfo(String seriesBase, int episodeNum) {
            this.seriesBase = seriesBase;
            this.episodeNum = episodeNum;
        }
    }

    public static EpisodeInfo parseEpisodeInfo(String name) {
        if (name == null || name.trim().isEmpty()) {
            return new EpisodeInfo("", -1);
        }
        String trimmed = name.trim();

        // Pattern 1: Arabic / Ep markers at end ("حلقة 5", "الحلقة 5", "ح 5", "Episode 5", "Ep. 5")
        java.util.regex.Pattern p1 = java.util.regex.Pattern.compile(
                "(?i)(?:[\\s_\\-–—.:]+)?(?:الحلقة|حلقة|ح|episode|ep)\\.?\\s*(\\d+)\\s*$",
                java.util.regex.Pattern.UNICODE_CASE
        );
        java.util.regex.Matcher m1 = p1.matcher(trimmed);
        if (m1.find()) {
            try {
                int num = Integer.parseInt(m1.group(1));
                String base = trimmed.substring(0, m1.start()).replaceAll("[\\s_\\-–—.:]+$", "").trim();
                if (!base.isEmpty()) {
                    return new EpisodeInfo(base, num);
                }
            } catch (NumberFormatException ignored) {
            }
        }

        // Pattern 2: SxxExx or Exx at end ("S01E05", "E05", "E5")
        java.util.regex.Pattern p2 = java.util.regex.Pattern.compile(
                "(?i)(?:[\\s_\\-–—.:]+)?(?:s\\d+\\s*)?e(\\d+)\\s*$"
        );
        java.util.regex.Matcher m2 = p2.matcher(trimmed);
        if (m2.find()) {
            try {
                int num = Integer.parseInt(m2.group(1));
                String base = trimmed.substring(0, m2.start()).replaceAll("[\\s_\\-–—.:]+$", "").trim();
                if (!base.isEmpty()) {
                    return new EpisodeInfo(base, num);
                }
            } catch (NumberFormatException ignored) {
            }
        }

        // Pattern 3: Trailing digits preceded by separator or whitespace ("Show - 05", "Show_5")
        java.util.regex.Pattern p3 = java.util.regex.Pattern.compile(
                "[\\s_\\-–—.:]+(\\d+)\\s*$"
        );
        java.util.regex.Matcher m3 = p3.matcher(trimmed);
        if (m3.find()) {
            try {
                int num = Integer.parseInt(m3.group(1));
                String base = trimmed.substring(0, m3.start()).replaceAll("[\\s_\\-–—.:]+$", "").trim();
                if (!base.isEmpty()) {
                    return new EpisodeInfo(base, num);
                }
            } catch (NumberFormatException ignored) {
            }
        }

        return new EpisodeInfo(trimmed, -1);
    }

    public JSONObject getNextCandidate(long currentId, String currentName) {
        List<JSONObject> allEntries = getAll();
        if (currentName == null || allEntries == null || allEntries.isEmpty()) {
            return null;
        }
        EpisodeInfo currentInfo = parseEpisodeInfo(currentName);
        if (currentInfo.seriesBase.isEmpty()) {
            return null;
        }

        List<JSONObject> candidates = new ArrayList<>();
        List<EpisodeInfo> candidateInfos = new ArrayList<>();

        for (JSONObject entry : allEntries) {
            if (entry.optLong("id") == currentId) continue;
            String name = entry.optString("name");
            EpisodeInfo info = parseEpisodeInfo(name);
            if (info.seriesBase.equalsIgnoreCase(currentInfo.seriesBase)) {
                candidates.add(entry);
                candidateInfos.add(info);
            }
        }

        if (candidates.isEmpty()) {
            return null;
        }

        if (candidates.size() == 1) {
            EpisodeInfo candInfo = candidateInfos.get(0);
            if (candInfo.episodeNum > currentInfo.episodeNum || candInfo.episodeNum == -1) {
                return candidates.get(0);
            }
            return null;
        }

        // Multiple candidates
        JSONObject bestGreater = null;
        int minGreaterEp = Integer.MAX_VALUE;

        JSONObject bestOverall = null;
        int minOverallEp = Integer.MAX_VALUE;

        for (int i = 0; i < candidates.size(); i++) {
            JSONObject c = candidates.get(i);
            int ep = candidateInfos.get(i).episodeNum;
            if (currentInfo.episodeNum >= 0 && ep > currentInfo.episodeNum) {
                if (ep < minGreaterEp) {
                    minGreaterEp = ep;
                    bestGreater = c;
                }
            }
            if (ep >= 0 && ep < minOverallEp) {
                minOverallEp = ep;
                bestOverall = c;
            }
        }

        if (bestGreater != null) {
            return bestGreater;
        }

        if (currentInfo.episodeNum == -1) {
            if (bestOverall != null) {
                return bestOverall;
            }
            return candidates.get(0);
        }

        return null;
    }

    public JSONObject getPrevCandidate(long currentId, String currentName) {
        List<JSONObject> allEntries = getAll();
        if (currentName == null || allEntries == null || allEntries.isEmpty()) {
            return null;
        }
        EpisodeInfo currentInfo = parseEpisodeInfo(currentName);
        if (currentInfo.seriesBase.isEmpty() || currentInfo.episodeNum <= 0) {
            return null;
        }

        List<JSONObject> candidates = new ArrayList<>();
        List<EpisodeInfo> candidateInfos = new ArrayList<>();

        for (JSONObject entry : allEntries) {
            if (entry.optLong("id") == currentId) continue;
            String name = entry.optString("name");
            EpisodeInfo info = parseEpisodeInfo(name);
            if (info.seriesBase.equalsIgnoreCase(currentInfo.seriesBase)) {
                candidates.add(entry);
                candidateInfos.add(info);
            }
        }

        if (candidates.isEmpty()) {
            return null;
        }

        JSONObject bestSmaller = null;
        int maxSmallerEp = -1;

        for (int i = 0; i < candidates.size(); i++) {
            JSONObject c = candidates.get(i);
            int ep = candidateInfos.get(i).episodeNum;
            if (ep >= 0 && ep < currentInfo.episodeNum) {
                if (ep > maxSmallerEp) {
                    maxSmallerEp = ep;
                    bestSmaller = c;
                }
            }
        }

        return bestSmaller;
    }

    // ================================================================ internals

    private Engine openEngine() {
        try {
            if (context == null) return null;
            File dir = context.getFilesDir();
            if (dir == null) return null;
            File f = new File(dir, FILE_NAME);
            String key = f.getAbsolutePath();
            Engine e = ENGINES.get(key);
            if (e != null) return e;
            Engine created = new Engine(context, sp, dir);
            Engine prev = ENGINES.putIfAbsent(key, created);
            if (prev != null) return prev;
            return created;
        } catch (Throwable t) {
            Log.e(TAG, "openEngine failed — using prefs fallback", t);
            return null;
        }
    }

    /** يعيد المحرك إن كان صالحاً، وإلا يعيد null (فنعمل على prefs كما قبل). */
    private Engine liveEngine() {
        Engine e = engine;
        if (e == null || useLegacy) return null;
        if (e.ensureLoadedUsable()) return e;
        useLegacy = true;
        Log.w(TAG, "growing store unavailable — prefs fallback (no data loss)");
        return null;
    }

    /** للاختبارات فقط: إفراغ ما هو معلّق على القرص. */
    static void __testFlush() {
        for (Engine e : ENGINES.values()) e.flushNow();
    }

    /** للاختبارات فقط: إفراغ + إسقاط الفهارس (محاكاة إعادة تشغيل العملية). */
    static void __testReset() {
        for (Engine e : ENGINES.values()) {
            e.flushNow();
            e.shutdown();
        }
        ENGINES.clear();
    }

    // =================================================================== Engine

    /**
     * محرك السجل الإضافي: فهرس كامل بالذاكرة + كتابة مؤجلة مجمّعة + ضغط دوري.
     * كل التعديلات محميّة بقفل واحد، والكتابة على القرص تحدث على خيط io فقط.
     */
    private static final class Engine {

        private final Context ctx;
        private final SharedPreferences sp;
        private final File file;
        private final File tmp;
        private final File legacyBackup;
        private final File legacyExtra;
        private final Object lock = new Object();
        private final LinkedHashMap<Long, JSONObject> index = new LinkedHashMap<>();
        private final ArrayList<String> pending = new ArrayList<>();
        private final ScheduledExecutorService io;

        private long syntheticKey = -1L;
        private long logLines = 0L;
        private boolean loaded = false;
        private boolean usable = false;
        private boolean needCompact = false;
        private ScheduledFuture<?> flushFuture = null;
        private int writeFailures = 0;

        Engine(Context ctx, SharedPreferences sp, File dir) {
            this.ctx = ctx;
            this.sp = sp;
            this.file = new File(dir, FILE_NAME);
            this.tmp = new File(dir, TMP_NAME);
            this.legacyBackup = new File(dir, LEGACY_BACKUP_NAME);
            this.legacyExtra = new File(dir, LEGACY_EXTRA_NAME);
            this.io = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "LinkStore-io");
                t.setDaemon(true);
                return t;
            });
        }

        // ------------------------------------------------------------ lifecycle

        private void submit(Runnable r) {
            try {
                io.execute(r);
            } catch (Throwable t) {
                Log.e(TAG, "io submit failed", t);
            }
        }

        /**
         * يضمن التحميل ثم يعيد صلاحية المحرك. التحميل يجري على خيط المستدعي نفسه مرة واحدة
         * (قراءة ملف أو ترحيل) — بلا أي انتظار لخيط خلفي: الانتظار هنا كان يحجز خيط الواجهة
         * ثواني عند الإقلاع على جهاز مشغول بالـI/O فيولّد ANR (عطل «failed to complete startup»).
         */
        boolean ensureLoadedUsable() {
            synchronized (lock) {
                if (!loaded) loadLocked();
                return usable;
            }
        }

        void flushNow() {
            synchronized (lock) {
                if (!loaded) loadLocked();
                drainLocked();
            }
        }

        void shutdown() {
            synchronized (lock) {
                cancelFlushLocked();
            }
            try {
                io.shutdownNow();
            } catch (Throwable ignored) {
            }
        }

        // -------------------------------------------------------------- reading

        private void loadLocked() {
            if (loaded) return;
            try {
                recoverOldFileLocked();
                if (file.exists() && file.length() > 0L) {
                    logLines = readLogLocked(file);
                    usable = true;
                    loaded = true;
                    deleteQuietly(tmp);
                    if (logLines > compactThreshold()) needCompact = true;
                    final boolean compact = needCompact || legacyBlobPresent();
                    if (compact) {
                        submit(() -> {
                            synchronized (lock) {
                                if (legacyBlobPresent()) cleanupLegacyAfterLoadLocked();
                                if (needCompact && pending.isEmpty()) compactLocked();
                            }
                        });
                    }
                    return;
                }
                usable = migrateOrStartLocked();
            } catch (Throwable t) {
                Log.e(TAG, "load failed: " + file, t);
                // إن وُجد الملف أصلاً فلا نرجع إلى prefs أبداً (الملف هو المصدر)
                usable = file.exists() && file.length() > 0L;
            } finally {
                loaded = true;
                lock.notifyAll();
            }
        }

        private long compactThreshold() {
            return Math.max(COMPACT_MIN_LINES, (long) index.size() * COMPACT_FACTOR);
        }

        private long readLogLocked(File f) {
            FileInputStream in = null;
            long lines = 0L;       // أسطر مكتملة (تُعتبر في عتبة الضغط حتى لو كانت تالفة)
            long lastGoodEnd = 0L; // إزاحة نهاية آخر سطر مكتمل
            long consumed = 0L;
            byte[] buf = new byte[1 << 16];
            byte[] line = new byte[1 << 13];
            int lineLen = 0;
            int n;
            try {
                in = new FileInputStream(f);
                while ((n = in.read(buf)) > 0) {
                    for (int i = 0; i < n; i++) {
                        byte b = buf[i];
                        consumed++;
                        if (b == '\n') {
                            lines++;
                            applyLineBytesLocked(line, lineLen);
                            lineLen = 0;
                            lastGoodEnd = consumed;
                        } else if (b != '\r') {
                            if (lineLen == line.length) {
                                byte[] bigger = new byte[lineLen * 2];
                                System.arraycopy(line, 0, bigger, 0, lineLen);
                                line = bigger;
                            }
                            line[lineLen++] = b;
                        }
                    }
                }
                if (lastGoodEnd < consumed) {
                    // ذيل غير مكتمل (انهيار أثناء الكتابة) → يُقطع حتى آخر سطر مكتمل
                    Log.w(TAG, "dropping torn tail: keep=" + lastGoodEnd + " of=" + consumed);
                    truncateTo(f, lastGoodEnd);
                }
            } catch (Throwable t) {
                Log.e(TAG, "read store failed: " + f, t);
            } finally {
                closeQuietly(in);
            }
            return lines;
        }

        private void applyLineBytesLocked(byte[] line, int len) {
            if (len <= 0) return;
            try {
                String s = new String(line, 0, len, StandardCharsets.UTF_8).trim();
                if (s.isEmpty()) return;
                applyRecordLocked(new JSONObject(s), false);
            } catch (Throwable t) {
                Log.w(TAG, "skipping bad store line: " + t.getMessage());
            }
        }

        private static void truncateTo(File f, long length) {
            RandomAccessFile raf = null;
            try {
                raf = new RandomAccessFile(f, "rw");
                raf.setLength(Math.max(0L, length));
            } catch (Throwable t) {
                Log.e(TAG, "truncate tail failed", t);
            } finally {
                closeQuietly(raf);
            }
        }

        private void applyRecordLocked(JSONObject rec, boolean requeue) {
            if (rec.optInt("__clear", 0) == 1) {
                index.clear();
                if (requeue) enqueueLocked(OP_CLEAR);
                return;
            }
            if (rec.has("__del")) {
                long id = rec.optLong("__del", 0L);
                removeKeyLocked(id);
                if (requeue) enqueueLocked(delOp(id));
                return;
            }
            JSONObject o = rec.optJSONObject("o");
            if (o == null) return;
            long key = rec.optLong("k", Long.MIN_VALUE);
            long id = o.optLong("id", 0L);
            long mapKey = (key != Long.MIN_VALUE) ? key : (id > 0L ? id : (syntheticKey--));
            index.put(mapKey, o);
            if (requeue) enqueueLocked(upsertOp(o, mapKey));
        }

        List<JSONObject> snapshot() {
            synchronized (lock) {
                List<JSONObject> list = new ArrayList<>(index.values());
                Collections.sort(list, (a, b) -> Long.compare(b.optLong("ts"), a.optLong("ts")));
                // القراءة تُسرّع الإفراغ (يبقى على خيط io، لكن نضيّق نافذة التأجيل)
                if (!pending.isEmpty()) hurryFlushLocked();
                return list;
            }
        }

        /** إفراغ على خيط io الآن بدل انتظار المؤقّت. */
        private void hurryFlushLocked() {
            if (pending.isEmpty()) return;
            cancelFlushLocked();
            submit(this::drainTask);
        }

        // ------------------------------------------------------------ mutations

        long upsert(JSONObject o) {
            synchronized (lock) {
                ensureLoadedLocked();
                long id = o.optLong("id", 0L);
                long key;
                if (id > 0L) {
                    if (index.containsKey(id)) {
                        // تصادم بنفس الميلي ثانية → نُزيح إلى معرّف حر (لا يُفقد أي عنصر)
                        long cand = id;
                        while (index.containsKey(cand)) cand++;
                        try {
                            o.put("id", cand);
                        } catch (JSONException ignored) {
                        }
                        id = cand;
                    }
                    key = id;
                } else {
                    key = syntheticKey--;
                }
                index.put(key, o);
                enqueueLocked(upsertOp(o, key));
                return id;
            }
        }

        /** تحديث اسم/وقت عنصر قائم بمعرّفه — بلا تمرير عبر upsert (الذي يعتبر المعرّف المكرر تصادماً). */
        void touch(long id, String name) {
            synchronized (lock) {
                JSONObject o = findByIdLocked(id);
                if (o == null) return;
                try {
                    if (name != null && !name.trim().isEmpty()) o.put("name", name.trim());
                    o.put("ts", System.currentTimeMillis());
                } catch (JSONException ignored) {
                }
                enqueueLocked(upsertOp(o, keyOfLocked(o)));
            }
        }

        void updatePosition(long id, long pos, long dur) {
            synchronized (lock) {
                JSONObject o = findByIdLocked(id);
                if (o == null) return;
                try {
                    o.put("pos", pos);
                    o.put("dur", dur);
                    o.put("ts", System.currentTimeMillis());
                } catch (JSONException ignored) {
                }
                enqueueLocked(upsertOp(o, keyOfLocked(o)));
            }
        }

        void updateSubtitle(long id, String subtitleUri, String subtitleName) {
            synchronized (lock) {
                JSONObject o = findByIdLocked(id);
                if (o == null) return;
                try {
                    if (subtitleUri != null && !subtitleUri.isEmpty()) {
                        o.put("subtitle_uri", subtitleUri);
                        o.put("subtitle_name", subtitleName != null ? subtitleName : "");
                        o.put("sub_uri", subtitleUri);
                        o.put("sub_name", subtitleName != null ? subtitleName : "");
                    } else {
                        o.remove("subtitle_uri");
                        o.remove("subtitle_name");
                        o.remove("sub_uri");
                        o.remove("sub_name");
                    }
                } catch (JSONException ignored) {
                }
                enqueueLocked(upsertOp(o, keyOfLocked(o)));
            }
        }

        void updateUrl(long id, String url) {
            synchronized (lock) {
                JSONObject o = findByIdLocked(id);
                if (o == null) return;
                try {
                    o.put("url", url);
                } catch (JSONException ignored) {
                }
                enqueueLocked(upsertOp(o, keyOfLocked(o)));
            }
        }

        void rename(long id, String name) {
            synchronized (lock) {
                JSONObject o = findByIdLocked(id);
                if (o == null) return;
                try {
                    o.put("name", name);
                } catch (JSONException ignored) {
                }
                enqueueLocked(upsertOp(o, keyOfLocked(o)));
            }
        }

        boolean delete(long id) {
            synchronized (lock) {
                ensureLoadedLocked();
                if (!removeKeyLocked(id)) return false;
                enqueueLocked(delOp(id));
                return true;
            }
        }

        void replaceAll(List<JSONObject> list) {
            synchronized (lock) {
                ensureLoadedLocked();
                index.clear();
                enqueueLocked(OP_CLEAR);
                for (JSONObject o : list) {
                    if (o == null) continue;
                    long id = o.optLong("id", 0L);
                    long key = id > 0L ? id : (syntheticKey--);
                    index.put(key, o);
                    enqueueLocked(upsertOp(o, key));
                }
            }
        }

        private JSONObject findByIdLocked(long id) {
            if (id > 0L) {
                JSONObject o = index.get(id);
                if (o != null) return o;
            }
            for (JSONObject o : index.values()) {
                if (o.optLong("id", 0L) == id) return o;
            }
            return null;
        }

        /** مفتاح العنصر داخل الفهرس (المعرّف نفسه عندما يكون موجباً). */
        private long keyOfLocked(JSONObject o) {
            if (o == null) return Long.MIN_VALUE;
            long id = o.optLong("id", 0L);
            if (id > 0L && index.get(id) == o) return id;
            for (Map.Entry<Long, JSONObject> e : index.entrySet()) {
                if (e.getValue() == o) return e.getKey();
            }
            return id > 0L ? id : Long.MIN_VALUE;
        }

        private boolean removeKeyLocked(long id) {
            if (id > 0L) {
                boolean removed = index.remove(id) != null;
                if (removed) return true;
            }
            Iterator<Map.Entry<Long, JSONObject>> it = index.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Long, JSONObject> e = it.next();
                if (e.getValue().optLong("id", 0L) == id) {
                    it.remove();
                    return true;
                }
            }
            return false;
        }

        private boolean ensureLoadedLocked() {
            if (loaded) return usable;
            loadLocked();
            return usable;
        }

        // ------------------------------------------------------- migration / v2

        private boolean migrateOrStartLocked() {
            String raw = null;
            try {
                raw = (sp != null) ? sp.getString(KEY, null) : null;
            } catch (Throwable t) {
                Log.e(TAG, "reading legacy links failed", t);
            }
            boolean hasLegacy = raw != null && !raw.trim().isEmpty() && !raw.trim().equals("[]");
            if (!hasLegacy) {
                // لا شيء قديم → نبدأ فارغين (لا نكتب ملفاً فارغاً؛ يُكتب عند أول تعديل)
                logLines = 0L;
                return true;
            }

            List<JSONObject> items;
            try {
                items = parseLegacyArray(raw);
            } catch (Throwable t) {
                Log.e(TAG, "Corrupted links JSON detected, backing up and recovering", t);
                backupCorruptedData(ctx, sp, raw);
                items = recoverFromRaw(raw, ctx, sp, false);
            }
            if (items == null) items = new ArrayList<>();

            index.clear();
            for (JSONObject o : items) {
                if (o == null) continue;
                long id = o.optLong("id", 0L);
                index.put(id > 0L ? id : (syntheticKey--), o);
            }

            // 1) نسخة أصلية بايتية من الصيغة القديمة (تُكتب وتُقرأ وتُقارن قبل أي حذف)
            if (!writeLegacyBackupLocked(raw)) {
                Log.e(TAG, "migration: could not keep legacy backup — staying on prefs");
                index.clear();
                return false;
            }

            // 2) كتابة الصيغة الجديدة ذرّياً + قراءتها والتحقق منها
            if (!writeSnapshotVerifiedLocked()) {
                Log.e(TAG, "migration: new store write/verify failed — staying on prefs");
                index.clear();
                return false;
            }

            // 3) لا نحذف القديم إلا الآن: بعد نجاح الكتابة والتحقق من القراءة
            try {
                if (sp != null) sp.edit().remove(KEY).apply();
            } catch (Throwable t) {
                Log.e(TAG, "legacy key removal failed (harmless)", t);
            }
            logLines = index.size();
            Log.i(TAG, "migrated " + logLines + " links to append-only store");
            return true;
        }

        private List<JSONObject> parseLegacyArray(String raw) throws JSONException {
            List<JSONObject> out = new ArrayList<>();
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) out.add(o);
            }
            return out;
        }

        private boolean legacyBlobPresent() {
            try {
                String raw = (sp != null) ? sp.getString(KEY, null) : null;
                return raw != null && !raw.trim().isEmpty() && !raw.trim().equals("[]");
            } catch (Throwable t) {
                return false;
            }
        }

        /**
         * بعد تحميل ناجح من الملف: الملف هو المصدر، ولا نحذف مفتاح prefs القديم هنا أبداً
         * (قد يكون استعادة نسخة احتياطية كتبته للتو). نكتفي بحفظ نسخة أصلية بايتية إن لم توجد.
         */
        private void cleanupLegacyAfterLoadLocked() {
            try {
                String raw = (sp != null) ? sp.getString(KEY, null) : null;
                if (raw == null || raw.trim().isEmpty() || raw.trim().equals("[]")) return;
                if (!legacyBackup.exists() || legacyBackup.length() == 0L) {
                    writeLegacyBackupLocked(raw);
                }
                // أي حمولة قديمة تظهر بعد الترحيل (استعادة نسخة مثلاً) تُحفظ بايتياً أيضاً — لا تُفقد أبداً
                if (!sameContent(legacyExtra, raw)) {
                    writeBytesVerified(legacyExtra, raw.getBytes(StandardCharsets.UTF_8));
                }
                Log.i(TAG, "legacy prefs blob present while store file is authoritative (kept, not migrated)");
            } catch (Throwable t) {
                Log.e(TAG, "legacy cleanup failed", t);
            }
        }

        private static boolean sameContent(File f, String raw) {
            try {
                if (f == null || !f.exists()) return false;
                return Arrays.equals(readAllBytes(f), raw.getBytes(StandardCharsets.UTF_8));
            } catch (Throwable t) {
                return false;
            }
        }

        private boolean writeLegacyBackupLocked(String raw) {
            return writeBytesVerified(legacyBackup, raw.getBytes(StandardCharsets.UTF_8));
        }

        /** يكتب بايتات ثم يتحقق بقراءتها ومقارنتها قبل اعتبارها ناجحة. */
        private boolean writeBytesVerified(File target, byte[] bytes) {
            FileOutputStream fos = null;
            try {
                ensureParent();
                fos = new FileOutputStream(target, false);
                fos.write(bytes);
                fos.flush();
                fos.getFD().sync();
                fos.close();
                fos = null;
                if (target.length() != bytes.length) {
                    Log.e(TAG, "backup length mismatch: " + target.getName());
                    return false;
                }
                return Arrays.equals(readAllBytes(target), bytes);
            } catch (Throwable t) {
                Log.e(TAG, "backup write failed: " + target.getName(), t);
                return false;
            } finally {
                closeQuietly(fos);
            }
        }

        private boolean writeSnapshotVerifiedLocked() {
            FileOutputStream fos = null;
            OutputStreamWriter w = null;
            try {
                ensureParent();
                fos = new FileOutputStream(tmp, false);
                w = new OutputStreamWriter(fos, StandardCharsets.UTF_8);
                long expected = 0L;
                for (Map.Entry<Long, JSONObject> e : index.entrySet()) {
                    String line = upsertOp(e.getValue(), e.getKey());
                    if (line == null) return false;
                    w.write(line);
                    w.write('\n');
                    expected++;
                }
                w.flush();
                fos.getFD().sync();
                w.close();
                w = null;
                fos = null;

                // تحقق بالقراءة الفعلية للملف قبل استبدال أي شيء
                if (!verifySnapshotFile(tmp, expected)) {
                    Log.e(TAG, "migration: snapshot verify failed");
                    deleteQuietly(tmp);
                    return false;
                }
                if (!replaceFile(tmp, file)) {
                    Log.e(TAG, "migration: snapshot rename failed");
                    deleteQuietly(tmp);
                    return false;
                }
                logLines = expected;
                return true;
            } catch (Throwable t) {
                Log.e(TAG, "snapshot write failed", t);
                deleteQuietly(tmp);
                return false;
            } finally {
                closeQuietly(w);
            }
        }

        private boolean verifySnapshotFile(File f, long expectedLines) {
            BufferedReader r = null;
            long lines = 0L;
            LinkedHashMap<Long, JSONObject> check = new LinkedHashMap<>();
            try {
                r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8), 1 << 16);
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.isEmpty()) continue;
                    lines++;
                    JSONObject rec = new JSONObject(line);
                    JSONObject o = rec.optJSONObject("o");
                    if (o == null) return false;
                    long key = rec.optLong("k", Long.MIN_VALUE);
                    long id = o.optLong("id", 0L);
                    check.put(key != Long.MIN_VALUE ? key : (id > 0L ? id : (Long.MIN_VALUE + lines)), o);
                }
            } catch (Throwable t) {
                Log.e(TAG, "snapshot verify read failed", t);
                return false;
            } finally {
                closeQuietly(r);
            }
            if (lines != expectedLines || check.size() != index.size()) return false;
            for (Long k : index.keySet()) {
                if (!check.containsKey(k)) return false;
            }
            return true;
        }

        // --------------------------------------------------------- write-behind

        private void enqueueLocked(String line) {
            if (line == null) return;
            pending.add(line);
            scheduleFlushLocked();
        }

        private void scheduleFlushLocked() {
            if (pending.isEmpty()) return;
            if (pending.size() >= HARD_FLUSH_OPS) {
                cancelFlushLocked();
                submit(this::drainTask);
                return;
            }
            if (flushFuture == null || flushFuture.isDone()) {
                try {
                    flushFuture = io.schedule(this::drainTask, FLUSH_DELAY_MS, TimeUnit.MILLISECONDS);
                } catch (Throwable t) {
                    Log.e(TAG, "flush scheduling failed", t);
                    flushFuture = null;
                }
            }
        }

        private void cancelFlushLocked() {
            if (flushFuture != null) {
                try {
                    flushFuture.cancel(false);
                } catch (Throwable ignored) {
                }
                flushFuture = null;
            }
        }

        private void drainTask() {
            synchronized (lock) {
                drainLocked();
            }
        }

        /** يكتب كل ما هو معلّق على القرص (يُستدعى على خيط io فقط، أو من الاختبارات). */
        private void drainLocked() {
            flushFuture = null;
            if (!loaded) loadLocked();
            if (pending.isEmpty()) {
                if (needCompact) maybeCompactLocked();
                return;
            }
            ArrayList<String> ops = new ArrayList<>(pending);
            pending.clear();
            if (appendOpsLocked(ops)) {
                writeFailures = 0;
                maybeCompactLocked();
            } else {
                writeFailures++;
                pending.addAll(0, ops); // لا نفقد شيئاً: نعيد الطابور ونعيد المحاولة
                if (writeFailures <= MAX_WRITE_RETRIES) {
                    try {
                        flushFuture = io.schedule(this::drainTask, 2000L * writeFailures, TimeUnit.MILLISECONDS);
                    } catch (Throwable t) {
                        flushFuture = null;
                    }
                }
            }
        }

        private boolean appendOpsLocked(List<String> ops) {
            FileOutputStream fos = null;
            OutputStreamWriter w = null;
            try {
                ensureParent();
                fos = new FileOutputStream(file, true);
                w = new OutputStreamWriter(fos, StandardCharsets.UTF_8);
                for (int i = 0; i < ops.size(); i++) {
                    String op = ops.get(i);
                    if (OP_CLEAR.equals(op)) {
                        w.flush();
                        fos.getFD().sync();
                        w.close();
                        w = null;
                        fos = null;
                        truncateLocked();
                        logLines = 0L;
                        fos = new FileOutputStream(file, true);
                        w = new OutputStreamWriter(fos, StandardCharsets.UTF_8);
                        continue;
                    }
                    w.write(op);
                    w.write('\n');
                    logLines++;
                }
                w.flush();
                fos.getFD().sync();
                return true;
            } catch (Throwable t) {
                Log.e(TAG, "append failed for " + ops.size() + " ops", t);
                return false;
            } finally {
                closeQuietly(w);
            }
        }

        private void maybeCompactLocked() {
            if (pending.size() > 0) return; // نضغط فقط على حدود عمليات مستقرة
            if (needCompact || logLines > compactThreshold()) {
                compactLocked();
            }
        }

        /** إعادة كتابة الملف بالعناصر الحيّة فقط: tmp → تحقق → rename ذرّي. */
        private void compactLocked() {
            long live = index.size();
            FileOutputStream fos = null;
            OutputStreamWriter w = null;
            try {
                ensureParent();
                fos = new FileOutputStream(tmp, false);
                w = new OutputStreamWriter(fos, StandardCharsets.UTF_8);
                for (JSONObject o : index.values()) {
                    String line = keyedLineLocked(o);
                    if (line == null) {
                        deleteQuietly(tmp);
                        return;
                    }
                    w.write(line);
                    w.write('\n');
                }
                w.flush();
                fos.getFD().sync();
                w.close();
                w = null;
                fos = null;
                if (!verifySnapshotFile(tmp, live)) {
                    Log.e(TAG, "compaction verify failed — keeping append log");
                    deleteQuietly(tmp);
                    return;
                }
                if (!replaceFile(tmp, file)) {
                    Log.e(TAG, "compaction rename failed — keeping append log");
                    deleteQuietly(tmp);
                    return;
                }
                logLines = live;
                needCompact = false;
            } catch (Throwable t) {
                Log.e(TAG, "compaction failed", t);
                deleteQuietly(tmp);
            } finally {
                closeQuietly(w);
            }
        }

        // ---------------------------------------------------------- small utils

        private void ensureParent() {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
        }

        private void truncateLocked() {
            FileOutputStream fos = null;
            try {
                fos = new FileOutputStream(file, false);
                fos.flush();
            } catch (Throwable t) {
                Log.e(TAG, "truncate failed", t);
            } finally {
                closeQuietly(fos);
            }
        }

        private static String upsertOp(JSONObject o, long key) {
            if (o == null) return null;
            try {
                JSONObject rec = new JSONObject();
                rec.put("o", o);
                if (o.optLong("id", 0L) <= 0L && key != Long.MIN_VALUE) {
                    // عنصر بلا معرّف موجب: نحفظ مفتاح الفهرس صراحةً حتى لا يتغيّر عند إعادة التحميل
                    rec.put("k", key);
                }
                return rec.toString();
            } catch (Throwable t) {
                Log.e(TAG, "serialize record failed", t);
                return null;
            }
        }

        private String keyedLineLocked(JSONObject o) {
            return upsertOp(o, keyOfLocked(o));
        }

        private static String delOp(long id) {
            return "{\"__del\":" + id + "}";
        }

        private static void deleteQuietly(File f) {
            if (f == null) return;
            try {
                if (f.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            } catch (Throwable ignored) {
            }
        }

        private File oldFile() {
            return new File(file.getAbsolutePath() + ".old");
        }

        /**
         * استبدال ذرّي متوافق مع كل الأنظمة: rename المباشر يستبدل الهدف على Android/POSIX،
         * وإن رفض النظام الاستبدال (مثل Windows) نُنقل القديم إلى .old ثم نضع الجديد ثم نحذف
         * القديم — وفي كل الحالات لا يُفقد القديم قبل أن يصبح الجديد في مكانه.
         */
        private boolean replaceFile(File from, File to) {
            try {
                if (from.renameTo(to)) return true;
            } catch (Throwable ignored) {
            }
            File bak = oldFile();
            deleteQuietly(bak);
            boolean movedOld = !to.exists() || to.renameTo(bak);
            if (movedOld && from.renameTo(to)) {
                deleteQuietly(bak);
                return true;
            }
            // فشل: نُرجع الحالة كما كانت ونُبقي سجل الإلحاق
            if (!to.exists() && bak.exists()) {
                //noinspection ResultOfMethodCallIgnored
                bak.renameTo(to);
            }
            return false;
        }

        /** إن بقي ملف .old من استبدال متوقف في المنتصف، نستعيده (لا فقدان). */
        private void recoverOldFileLocked() {
            try {
                File bak = oldFile();
                if (!bak.exists() || bak.length() == 0L) {
                    deleteQuietly(bak);
                    return;
                }
                if (!file.exists() || file.length() == 0L) {
                    if (bak.renameTo(file)) {
                        Log.w(TAG, "restored store file from interrupted replace");
                        return;
                    }
                    Log.e(TAG, "could not restore store file from .old");
                    return;
                }
                deleteQuietly(bak);
            } catch (Throwable t) {
                Log.e(TAG, "recoverOldFile failed", t);
            }
        }

        private static byte[] readAllBytes(File f) throws Exception {
            FileInputStream in = null;
            try {
                in = new FileInputStream(f);
                ByteArrayOutputStream bos = new ByteArrayOutputStream(Math.max(64, (int) f.length()));
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                return bos.toByteArray();
            } finally {
                closeQuietly(in);
            }
        }
    }

    static void closeQuietly(java.io.Closeable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (Throwable ignored) {
        }
    }
}
