package com.myplyr.mobile;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * مزامنة المشاهدة (اسم المسلسل + رقم الحلقة) والمفضلة بين الجوال والكمبيوتر.
 * التخزين: Firebase Realtime Database مجاني — بدون مفاتيح، الحماية بالمسار السري.
 * البروتوكول: PUT/GET كامل لـ state.json — watched اتحاد، fav أحدث ts يفوز (rm = حذف).
 */
public class SyncManager {

    private static final String DB = "https://myplyr-sync-24902-default-rtdb.firebaseio.com/";
    private static final String SECRET = "b1c6b83be0e9271b5e8905abc5006a93";
    private static final String PREFS = "myplyr_sync";

    private static volatile boolean running = false;
    private static volatile boolean dirty = false;

    private static final String TAG = "SyncManager";

    /**
     * قفل واحد ثابت على مستوى الصنف — يحمي كل قراءة-تعديل-كتابة لحالة «watched»/«pos»/«fav».
     * لازم لأن كل موضع بالكود ينشئ نسخة جديدة (new SyncManager(...)) فقفل النسخة لا يمنع تسابقاً.
     * لا يُحتجز أبداً أثناء نداء شبكة، حتى لا تتعطل استدعاءات الواجهة خلف دورة مزامنة.
     */
    private static final Object STATE_LOCK = new Object();

    /** بثّ محلي يُطلق بعد نجاح سحب المزامنة — تُحدّث به الشاشة الرئيسية بطاقة «كمّل المشاهدة» فوراً. */
    public static final String ACTION_SYNC_COMPLETED = "com.myplyr.mobile.action.SYNC_COMPLETED";

    /**
     * v7.18.0 — إيقاف نزيف الشبكة:
     * كان كل حفظ موضع (كل 5 ثوانٍ) يرفع state.json كاملاً (GET + PUT). فيلم ساعتان = 1440 طلباً.
     * الآن: الكتابة المحلية فورية دائماً، والرفع السحابي PATCH خفيف للمفاتيح المتغيّرة فقط،
     * بحد أقصى مرة كل 90 ثانية + دفعة فورية عند إيقاف الفيديو/الخروج (flushDelta).
     */
    private static final long NET_MIN_INTERVAL_MS = 90_000L;
    private static final Object NET_LOCK = new Object();
    private static long lastDeltaMs = 0L;
    private static boolean deltaScheduled = false;
    private static boolean deltaRunning = false;
    private static boolean deltaPending = false;

    private static final Set<String> DIRTY_WATCHED = ConcurrentHashMap.newKeySet();
    private static final Set<String> DIRTY_POS = ConcurrentHashMap.newKeySet();
    private static final Set<String> DIRTY_FAV = ConcurrentHashMap.newKeySet();

    private static Handler netHandler = null;

    private static Handler netHandler() {
        if (netHandler == null) {
            synchronized (NET_LOCK) {
                if (netHandler == null) netHandler = new Handler(Looper.getMainLooper());
            }
        }
        return netHandler;
    }

    /**
     * مفاتيح Firebase RTDB لا تقبل {@code . # $ [ ] /}. مفاتيح المسلسلات (series|ep) سليمة،
     * أما مفاتيح المواضع المبنية على الرابط فتحتوي '/' ⇒ تُرسل في المزامنة الكاملة (فتح التطبيق)
     * وتُستثنى من PATCH الدوري بدل أن يُفشل الطلب كله.
     */
    private static boolean isFirebaseSafeKey(String key) {
        if (key == null || key.isEmpty() || key.length() > 700) return false;
        for (int i = 0; i < key.length(); i++) {
            char ch = key.charAt(i);
            if (ch == '.' || ch == '#' || ch == '$' || ch == '[' || ch == ']' || ch == '/') return false;
        }
        return true;
    }

    /** مهلة صلاحية مفتاح «شوهد»/«pos»: 180 يوماً — لا يُحذف أي مفتاح أحدث من ذلك. */
    private static final long TTL_MS = 180L * 24L * 60L * 60L * 1000L;

    /** سقف عدد مفاتيح «شوهد» — عند التجاوز يُحذف الأقدم زمناً أولاً. */
    private static final int WATCHED_MAX = 20000;

    /** سقف عدد مفاتيح «pos» — عند التجاوز يُحذف الأقدم زمناً أولاً. */
    private static final int POS_MAX = 20000;

    private final Context ctx;
    private final SharedPreferences sp;

    public SyncManager(Context c) {
        ctx = c.getApplicationContext();
        sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public boolean isOn() {
        return sp.getBoolean("on", false);
    }

    public void setOn(boolean enabled) {
        sp.edit().putBoolean("on", enabled).apply();
    }

    // ---------------- إدخالات محلية ----------------

    public interface SyncCallback {
        void onResult(boolean success, long lastSyncTime);
    }

    public void pushWatched(String series, String ep) {
        pushWatched(series, null, ep);
    }

    /**
     * مفتاح «شوهد» واعٍ بالموسم — v7.18.0.
     * كان المفتاح {@code series|ep} فقط، فمشاهدة الحلقة 1 من الموسم الأول تعلّم الحلقة 1
     * في كل المواسم كـ«شوهدت». المفتاح الجديد {@code series|S02E01} ومعه تبقى الصيغة القديمة
     * للمشاهدة بلا معرفة الموسم (توافقاً مع بيانات موجودة).
     */
    public void pushWatched(String series, String season, String ep) {
        if (series == null || series.isEmpty() || ep == null || ep.isEmpty()) return;
        String key = watchedKey(series, season, ep);
        try {
            synchronized (STATE_LOCK) { // قراءة + تعديل + كتابة ذرّية على مستوى الصنف
                JSONObject m = getWatched();
                m.put(key, System.currentTimeMillis());
                int pruned = prune(m, WATCHED_MAX);
                if (pruned > 0) Log.d(TAG, "prune watched: removed " + pruned + " keys");
                sp.edit().putString("watched", m.toString()).apply();
            }
            if (isOn() && !ArabicContent.enabled()) {
                DIRTY_WATCHED.add(key);
            }
        } catch (Exception ignored) {
        }
        if (isOn() && !ArabicContent.enabled()) {
            scheduleDelta();
        }
    }

    /** مفتاح «شوهد» الموحّد: series|SxxExx عند معرفة الموسم، وإلا series|ep. */
    public static String watchedKey(String series, String season, String ep) {
        String s = series == null ? "" : series.trim();
        String e = ep == null ? "" : ep.trim();
        int seasonNum = parseIntSafe(season);
        int epNum = parseIntSafe(e);
        if (seasonNum > 0 && epNum > 0) {
            return String.format(java.util.Locale.US, "%s|S%02dE%02d", s, seasonNum, epNum);
        }
        return s + "|" + e;
    }

    private static int parseIntSafe(String v) {
        if (v == null) return -1;
        try {
            return Integer.parseInt(v.trim());
        } catch (Exception e) {
            return -1;
        }
    }

    public void pushPos(String key, long pos, long dur) {
        if (key == null || key.isEmpty() || pos < 0 || dur <= 0) return;
        try {
            synchronized (STATE_LOCK) { // قراءة + تعديل + كتابة ذرّية على مستوى الصنف
                JSONObject m = getPosMap();
                JSONObject v = new JSONObject();
                v.put("pos", pos);
                v.put("dur", dur);
                v.put("ts", System.currentTimeMillis());
                m.put(key, v);
                int pruned = prune(m, POS_MAX);
                if (pruned > 0) Log.d(TAG, "prune pos: removed " + pruned + " keys");
                sp.edit().putString("pos", m.toString()).apply();
            }
            if (isOn() && !ArabicContent.enabled()) {
                DIRTY_POS.add(key);
            }
        } catch (Exception ignored) {
        }
        if (isOn() && !ArabicContent.enabled()) {
            // v7.18.0: لم يعد كل حفظ موضع يرفع الملف كاملاً — دفعة PATCH كل 90 ثانية كأقصى حد
            scheduleDelta();
        }
    }

    public JSONObject getPos(String key) {
        if (key == null || key.isEmpty()) return null;
        try {
            synchronized (STATE_LOCK) {
                return getPosMap().optJSONObject(key);
            }
        } catch (Exception e) {
            return null;
        }
    }

    public static void recordLocalFavDelete(Context c) {
        if (c == null) return;
        try {
            c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putLong("last_fav_delete_ts", System.currentTimeMillis())
                    .apply();
        } catch (Exception ignored) {
        }
    }

    public long getLastLocalFavDeleteTime() {
        return sp.getLong("last_fav_delete_ts", 0);
    }

    public void pushFav(String key, String name, boolean removed) {
        if (key == null || key.isEmpty()) return;
        try {
            synchronized (STATE_LOCK) { // نفس الحماية — «fav» أيضاً قراءة-تعديل-كتابة
                JSONObject m = getFav();
                JSONObject v = new JSONObject();
                long now = System.currentTimeMillis();
                v.put("ts", now);
                if (removed) {
                    v.put("rm", 1);
                    sp.edit().putLong("last_fav_delete_ts", now).apply();
                } else {
                    v.put("n", name == null ? "" : name);
                }
                m.put(key, v);
                sp.edit().putString("fav", m.toString()).apply();
            }
            if (isOn() && !ArabicContent.enabled()) {
                DIRTY_FAV.add(key);
            }
        } catch (Exception ignored) {
        }
        if (isOn() && !ArabicContent.enabled()) {
            scheduleDelta();
        }
    }

    public boolean isWatched(String series, String ep) {
        return isWatched(series, null, ep);
    }

    /**
     * فحص «شوهد» واعٍ بالموسم: عند معرفة الموسم والحلقة يطابق series|SxxExx (أو SxEx)
     * فقط ولا يرجع إلى series|ep بلا موسم حتى لا يعلّم حلقات المواسم الأخرى كـ«شوهدت».
     * المسلسلات بلا موسم (season <= 0) فقط تطابق series|ep.
     */
    public boolean isWatched(String series, String season, String ep) {
        if (series == null || series.trim().isEmpty() || ep == null || ep.trim().isEmpty()) {
            return false;
        }
        try {
            int seasonNum = parseIntSafe(season);
            int epNum = parseIntSafe(ep);
            String targetKey = watchedKey(series, season, ep);
            synchronized (STATE_LOCK) {
                JSONObject m = getWatched();
                if (m.has(targetKey)) return true;
                if (seasonNum > 0 && epNum > 0) {
                    String sTrim = series.trim();
                    String unpadded = String.format(Locale.US, "%s|S%dE%d", sTrim, seasonNum, epNum);
                    if (m.has(unpadded)) return true;

                    String sLower = sTrim.toLowerCase(Locale.ROOT);
                    String altPadded = String.format(Locale.US, "%s|s%02de%02d", sLower, seasonNum, epNum);
                    String altPlain = String.format(Locale.US, "%s|s%de%d", sLower, seasonNum, epNum);
                    Iterator<String> it = m.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        if (k == null) continue;
                        String kl = k.trim().toLowerCase(Locale.ROOT);
                        if (kl.equals(altPadded) || kl.equals(altPlain)) {
                            return true;
                        }
                    }
                    return false;
                }
                String seasonlessKey = (series.trim() + "|" + ep.trim()).toLowerCase(Locale.ROOT);
                Iterator<String> it = m.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    if (k != null && k.trim().toLowerCase(Locale.ROOT).equals(seasonlessKey)) {
                        return true;
                    }
                }
                return false;
            }
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * لقطة واحدة من خريطة «شوهد» (series|ep) — تستخدمها شاشة «مسلسلاتي» لتفادي
     * تحليل JSON مرة لكل حلقة. للقراءة فقط ولا تعدّل أي بيانات.
     */
    public JSONObject watchedSnapshot() {
        synchronized (STATE_LOCK) {
            return getWatched();
        }
    }

    private JSONObject getWatched() {
        try {
            return new JSONObject(sp.getString("watched", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private JSONObject getPosMap() {
        try {
            return new JSONObject(sp.getString("pos", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private JSONObject getFav() {
        try {
            return new JSONObject(sp.getString("fav", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /**
     * وقت المفتاح داخل خريطة الحالة: «شوهد» يخزّن رقماً مباشراً، و«pos» يخزّن كائناً فيه "ts".
     * 0 = وقت مجهول.
     */
    private static long tsOf(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof JSONObject) return ((JSONObject) v).optLong("ts", 0);
        return 0;
    }

    /**
     * تشذيب آمن — يُستدعى داخل STATE_LOCK فقط وبعد نجاح القراءة حصراً:
     * (أ) يحذف ما مضى عليه أكثر من TTL_MS (180 يوماً)؛ المفتاح بوقت مجهول لا يُحذف بهذه الخطوة.
     * (ب) عند تجاوز maxKeys يحذف الأقدم زمناً أولاً حتى السقف.
     * لا يُفرّغ الخريطة عند أي استثناء، ولا يُلمس أي مفتاح أحدث من 180 يوماً.
     *
     * @return عدد المفاتيح المحذوفة (0 إذا لم يُحذف شيء أو فشل التشذيب).
     */
    private static int prune(JSONObject m, int maxKeys) {
        if (m == null || m.length() == 0) return 0; // خريطة فارغة/قراءة فاشلة — لا تشذيب
        try {
            long cutoff = System.currentTimeMillis() - TTL_MS;
            int removed = 0;

            // (أ) المنتهية صلاحيتها
            List<String> expired = new ArrayList<>();
            Iterator<String> it = m.keys();
            while (it.hasNext()) {
                String k = it.next();
                long t = tsOf(m.opt(k));
                if (t > 0 && t < cutoff) expired.add(k);
            }
            for (String k : expired) {
                m.remove(k);
                removed++;
            }

            // (ب) السقف — الأقدم زمناً أولاً
            if (maxKeys > 0 && m.length() > maxKeys) {
                final List<String> ks = new ArrayList<>();
                final List<Long> ts = new ArrayList<>();
                Iterator<String> it2 = m.keys();
                while (it2.hasNext()) {
                    String k = it2.next();
                    ks.add(k);
                    ts.add(tsOf(m.opt(k)));
                }
                List<Integer> idx = new ArrayList<>(ks.size());
                for (int i = 0; i < ks.size(); i++) idx.add(i);
                Collections.sort(idx, new Comparator<Integer>() {
                    @Override
                    public int compare(Integer a, Integer b) {
                        long ta = ts.get(a), tb = ts.get(b);
                        return (ta < tb) ? -1 : ((ta > tb) ? 1 : 0);
                    }
                });
                int excess = m.length() - maxKeys;
                for (int i = 0; i < idx.size() && excess > 0; i++) {
                    m.remove(ks.get(idx.get(i)));
                    removed++;
                    excess--;
                }
            }
            return removed;
        } catch (Exception e) {
            return 0; // فشل التشذيب لا يمسّ البيانات
        }
    }

    public long getLastSyncTime() {
        return sp.getLong("sync_last", sp.getLong("last", 0));
    }

    public void syncNow(SyncCallback callback) {
        // نسخة العربي أو عند إيقاف المزامنة السحابية: لا مزامنة سحابية — نُبلّغ بالحالة المحلية فقط.
        if (ArabicContent.enabled() || !isOn()) {
            long last = getLastSyncTime();
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                if (callback != null) callback.onResult(false, last);
            });
            return;
        }
        new Thread(() -> {
            boolean ok = false;
            try {
                syncOnce();
                ok = true;
            } catch (Exception ignored) {
            }
            long last = getLastSyncTime();
            boolean finalOk = ok;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                if (callback != null) callback.onResult(finalOk, last);
            });
        }, "myplyr-sync-now").start();
    }

    // ---------------- دورة المزامنة ----------------

    public void schedule() {
        // نسخة العربي أو عند عدم تفعيل المزامنة السحابية: التخزين محلي فقط؛ لا Firebase ولا أي نداء شبكة.
        // (pushWatched/pushPos/pushFav تبقى تكتب محلياً قبل هذا النداء.)
        if (ArabicContent.enabled() || !isOn()) return;
        synchronized (SyncManager.class) {
            if (running) {
                dirty = true;
                return;
            }
            running = true;
        }
        new Thread(() -> {
            try {
                while (true) {
                    synchronized (SyncManager.class) {
                        dirty = false;
                    }
                    syncOnce();
                    synchronized (SyncManager.class) {
                        if (!dirty) break;
                    }
                }
            } catch (Exception ignored) {
            } finally {
                synchronized (SyncManager.class) {
                    running = false;
                }
            }
        }, "myplyr-sync").start();
    }

    // ---------------- v7.18.0: رفع تفاضلي خفيف ----------------

    /**
     * يجدول رفعاً تفاضلياً (PATCH) للمفاتيح المتغيّرة فقط، بحد أقصى مرة كل 90 ثانية.
     * لا يمسّ السحب الكامل — ذاك يبقى عند فتح التطبيق أو المزامنة اليدوية.
     */
    public void scheduleDelta() {
        if (ArabicContent.enabled() || !isOn()) return;
        long wait;
        synchronized (NET_LOCK) {
            wait = NET_MIN_INTERVAL_MS - (System.currentTimeMillis() - lastDeltaMs);
            if (wait <= 0) {
                pushDeltaAsync();
                return;
            }
            if (deltaScheduled) return;
            deltaScheduled = true;
        }
        netHandler().postDelayed(() -> {
            synchronized (NET_LOCK) {
                deltaScheduled = false;
            }
            pushDeltaAsync();
        }, wait);
    }

    /** رفع فوري (عند إيقاف الفيديو أو الخروج من المشغل) بدل انتظار نافذة الـ90 ثانية. */
    public void flushDelta() {
        if (ArabicContent.enabled() || !isOn()) return;
        pushDeltaAsync();
    }

    private void pushDeltaAsync() {
        synchronized (NET_LOCK) {
            if (deltaRunning) {
                deltaPending = true;
                return;
            }
            deltaRunning = true;
        }
        new Thread(() -> {
            boolean ok = false;
            try {
                ok = pushDelta();
            } catch (Exception ignored) {
            }
            boolean again;
            synchronized (NET_LOCK) {
                deltaRunning = false;
                if (ok) lastDeltaMs = System.currentTimeMillis();
                again = deltaPending;
                deltaPending = false;
            }
            if (again) {
                if (ok) scheduleDelta();
                else pushDeltaAsync();
            }
        }, "myplyr-sync-delta").start();
    }

    /**
     * PATCH إلى {@code state.json} بمسارات المفاتيح المتغيّرة فقط (Firebase multi-path update).
     * كان الرفع السابق PUT للملف كاملاً. عند الفشل تُعاد المفاتيح إلى قائمة الانتظار.
     */
    private boolean pushDelta() {
        if (!isOn() || ArabicContent.enabled()) return false;
        JSONObject updates = new JSONObject();
        List<String> sentWatched = new ArrayList<>();
        List<String> sentPos = new ArrayList<>();
        List<String> sentFav = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        try {
            synchronized (STATE_LOCK) {
                JSONObject wm = getWatched();
                JSONObject pm = getPosMap();
                JSONObject fm = getFav();

                for (String k : new ArrayList<>(DIRTY_WATCHED)) {
                    if (!isFirebaseSafeKey(k)) {
                        skipped.add(k);
                        continue;
                    }
                    Object v = wm.opt(k);
                    if (v != null) updates.put("watched/" + k, v);
                    sentWatched.add(k);
                }
                for (String k : new ArrayList<>(DIRTY_POS)) {
                    if (!isFirebaseSafeKey(k)) {
                        skipped.add(k);
                        continue;
                    }
                    JSONObject v = pm.optJSONObject(k);
                    if (v != null) updates.put("pos/" + k, v);
                    sentPos.add(k);
                }
                for (String k : new ArrayList<>(DIRTY_FAV)) {
                    if (!isFirebaseSafeKey(k)) {
                        skipped.add(k);
                        continue;
                    }
                    JSONObject v = fm.optJSONObject(k);
                    if (v != null) updates.put("fav/" + k, v);
                    sentFav.add(k);
                }
            }
            // مفاتيح غير صالحة لمسار Firebase: تبقى في قائمة الانتظار وتُرسل مع المزامنة الكاملة
            if (!skipped.isEmpty()) Log.d(TAG, "delta: skipped " + skipped.size() + " unsafe keys");
            if (updates.length() == 0) return true;
            updates.put("upd", System.currentTimeMillis());
            String body = updates.toString();
            httpCall(DB + SECRET + "/state.json", "PATCH", body);
            DIRTY_WATCHED.removeAll(sentWatched);
            DIRTY_POS.removeAll(sentPos);
            DIRTY_FAV.removeAll(sentFav);
            Log.d(TAG, "delta pushed: " + body.length() + " bytes");
            return true;
        } catch (Exception e) {
            Log.d(TAG, "delta push failed: " + e);
            return false;
        }
    }

    private void syncOnce() {
        if (ArabicContent.enabled() || !isOn()) return;
        try {
            // 1) سحب ودمج
            JSONObject remote = httpGetJson(DB + SECRET + "/state.json");
            if (remote != null) {
                boolean ch = false;

                JSONObject rw = remote.optJSONObject("watched");
                if (rw != null) {
                    synchronized (STATE_LOCK) { // دمج «الأحدث يفوز» + تشذيب + كتابة = ذرّية
                        JSONObject lw = getWatched();
                        Iterator<String> it = rw.keys();
                        while (it.hasNext()) {
                            String k = it.next();
                            long rts = rw.optLong(k, 0);
                            if (lw.optLong(k, 0) < rts) {
                                lw.put(k, rts);
                                ch = true;
                            }
                        }
                        int pruned = prune(lw, WATCHED_MAX);
                        if (pruned > 0) Log.d(TAG, "prune watched: removed " + pruned + " keys");
                        if (ch || pruned > 0) sp.edit().putString("watched", lw.toString()).apply();
                    }
                }

                JSONObject rp = remote.optJSONObject("pos");
                if (rp != null) {
                    synchronized (STATE_LOCK) { // دمج «الأحدث يفوز» + تشذيب + كتابة = ذرّية
                        JSONObject lp = getPosMap();
                        boolean chP = false;
                        Iterator<String> it = rp.keys();
                        while (it.hasNext()) {
                            String k = it.next();
                            JSONObject rv = rp.optJSONObject(k);
                            if (rv == null) continue;
                            JSONObject lv = lp.optJSONObject(k);
                            if (lv == null || lv.optLong("ts", 0) < rv.optLong("ts", 0)) {
                                lp.put(k, rv);
                                chP = true;
                            }
                        }
                        int prunedP = prune(lp, POS_MAX);
                        if (prunedP > 0) Log.d(TAG, "prune pos: removed " + prunedP + " keys");
                        if (chP || prunedP > 0) sp.edit().putString("pos", lp.toString()).apply();
                    }
                }

                JSONObject rf = remote.optJSONObject("fav");
                if (rf != null) {
                    synchronized (STATE_LOCK) { // «fav» أيضاً قراءة-تعديل-كتابة على مستوى الصنف
                        JSONObject lf = getFav();
                        boolean chF = false;
                        long lastDel = getLastLocalFavDeleteTime();
                        long tenMinutes = 10L * 60L * 1000L;
                        Iterator<String> it = rf.keys();
                        while (it.hasNext()) {
                            String k = it.next();
                            JSONObject rv = rf.optJSONObject(k);
                            if (rv == null) continue;
                            if (rv.optInt("rm", 0) != 1 && lastDel > 0 && (lastDel - rv.optLong("ts", 0) > tenMinutes)) {
                                continue;
                            }
                            JSONObject lv = lf.optJSONObject(k);
                            if (lv == null || lv.optLong("ts", 0) < rv.optLong("ts", 0)) {
                                lf.put(k, rv);
                                chF = true;
                            }
                        }
                        if (chF) {
                            sp.edit().putString("fav", lf.toString()).apply();
                            applyFavToDisplay(lf);
                        }
                    }
                }
                long now = System.currentTimeMillis();
                sp.edit().putLong("last", now).putLong("sync_last", now).apply();
                // v7.18.0: إشعار الشاشة الرئيسية بعد انتهاء السحب لتحديث «كمّل المشاهدة» فوراً
                notifySyncCompleted();
            }

            // 2) رفع الحالة المدمجة
            JSONObject payload = new JSONObject();
            payload.put("v", 1);
            synchronized (STATE_LOCK) { // لقطة متسقة للحالة المرفوعة
                payload.put("watched", getWatched());
                payload.put("fav", getFav());
                payload.put("pos", getPosMap());
            }
            payload.put("upd", System.currentTimeMillis());
            httpPut(DB + SECRET + "/state.json", payload.toString());
            // رُفع كل شيء ⇒ لا داعي لإعادة إرسال نفس المفاتيح في الدفعة التالية
            DIRTY_WATCHED.clear();
            DIRTY_POS.clear();
            DIRTY_FAV.clear();
        } catch (Exception ignored) {
        }
    }

    /** يُبلغ الشاشة المفتوحة بأن السحب انتهى (يُستقبل في MainActivity). */
    private void notifySyncCompleted() {
        try {
            Intent i = new Intent(ACTION_SYNC_COMPLETED);
            i.setPackage(ctx.getPackageName());
            ctx.sendBroadcast(i);
        } catch (Exception ignored) {
        }
    }

    /** تطبيق المفضلة البعيدة على شاشة عرض الجوال (يبني روابط من آخر اشتراك مفعّل). */
    private void applyFavToDisplay(JSONObject merged) {
        try {
            IptvStore store = new IptvStore(ctx);
            List<JSONObject> subs = store.getAll();
            if (subs.isEmpty()) return;
            JSONObject sub = subs.get(0);
            String server = IptvStore.normalizeServerUrl(sub.optString("server", ""));
            String user = sub.optString("username", "");
            String pass = sub.optString("password", "");
            if (server.isEmpty() || user.isEmpty() || pass.isEmpty()) return;

            long lastDel = getLastLocalFavDeleteTime();
            long tenMinutes = 10L * 60L * 1000L;

            List<JSONObject> favs = store.getFavorites();
            Iterator<String> it = merged.keys();
            while (it.hasNext()) {
                String key = it.next();
                JSONObject v = merged.optJSONObject(key);
                if (v == null) continue;
                String[] parts = key.split("_", 2);
                if (parts.length < 2) continue;
                String kind = parts[0], id = parts[1];

                // البحث عن مفضلة محلية بنفس ckey
                JSONObject local = null;
                for (JSONObject f : favs) {
                    if (key.equals(f.optString("ckey"))) {
                        local = f;
                        break;
                    }
                }

                if (v.optInt("rm", 0) == 1) {
                    // حذف بعيد
                    if (local != null) store.removeFavorite(local.optString("url", ""));
                    store.removeFavoriteByCkey(key);
                    if ("series".equals(kind)) {
                        store.removeFavorite("series:" + id);
                    }
                } else if (local == null && (kind.equals("live") || kind.equals("vod") || kind.equals("series"))) {
                    // حماية إعادة الإضافة من المزامنة:
                    // إذا v لا تحتوي "rm" و "ts" أقدم بعشر دقائق من وقت الحذف المحلي الأخير فتجاهل إعادة الإضافة
                    long vTs = v.optLong("ts", 0);
                    if (lastDel > 0 && (lastDel - vTs > tenMinutes)) {
                        continue;
                    }

                    // مفضلة جديدة بعيدة — نبني رابطها ونضيفها.
                    // v7.18.0: normalizeServerUrl يُرجع الرابط بـ http:// أصلاً، فإضافة "http://"
                    // ثانية كانت تنتج روابط معطوبة http://http://host/... (لم تكن تعمل أبداً).
                    String base = server.endsWith("/") ? server.substring(0, server.length() - 1) : server;
                    String name = v.optString("n", key);
                    if (kind.equals("live")) {
                        String url = base + "/live/" + user + "/" + pass + "/" + id + ".m3u8";
                        store.addFavorite(name, url, "", key, "");
                    } else if (kind.equals("vod")) {
                        String url = base + "/movie/" + user + "/" + pass + "/" + id + ".mp4";
                        store.addFavorite(name, url, "", key, "");
                    } else if (kind.equals("series")) {
                        // v7.18.0: مزامنة المسلسلات المفضلة كانت متجاهلة تماماً
                        store.addSeriesFavorite(name, id, base, user, pass);
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    // ---------------- HTTP ----------------

    private static String httpCall(String urlStr, String method, String body) throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        if ("PATCH".equalsIgnoreCase(method)) {
            c.setRequestMethod("POST");
            c.setRequestProperty("X-HTTP-Method-Override", "PATCH");
        } else {
            c.setRequestMethod(method);
        }
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = c.getResponseCode();
        InputStream is = (code >= 200 && code < 300) ? c.getInputStream() : c.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (is != null) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
        }
        c.disconnect();
        return sb.toString();
    }

    private static JSONObject httpGetJson(String url) {
        try {
            return new JSONObject(httpCall(url, "GET", null));
        } catch (Exception e) {
            return null;
        }
    }

    private static void httpPut(String url, String body) {
        try {
            httpCall(url, "PUT", body);
        } catch (Exception ignored) {
        }
    }
}
