package com.myplyr.mobile;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * مخزن دليل البرامج (EPG) بصيغة XMLTV — ملف جديد بالكامل (v7.9).
 *
 * الفكرة: التطبيق كان بلا أي EPG. هذا المخزن يعطى رابط XMLTV مباشرًا (مثل
 * http://server/xmltv.php?username=..&password=..) فينزّله على خيط خلفي، يحلّله عبر
 * {@link EpgParser} ويحفظه في filesDir/myplyr_epg.json بكتابة ذرّية، ثم يجيب من الذاكرة
 * عن «شو يُبثّ الآن» و«التالي».
 *
 * هذا الملف لا يعرف شيئًا عن الاشتراكات (IptvStore): تركيب رابط الاشتراك مسؤولية الواجهة
 * الأب (MainActivity/IptvActivity) — نستقبل URL جاهزًا فقط.
 *
 * قواعد الالتزام:
 * - لا شبكة ولا I/O على خيط الواجهة: كل تحميل/حفظ/قراءة ملف يجري على executor داخلي.
 * - الاستعلامات (nowPlaying/nextUp/all) قراءة من الذاكرة فقط بعد أول تحميل.
 * - بلا أي اعتمادية Gradle جديدة: HttpURLConnection + JSONObject المدمج.
 */
public class EpgStore {

    private static final String TAG = "EpgStore";

    /** ملف التخزين داخل filesDir (بادئة myplyr_ على عادة بقية المخازن). */
    private static final String FILE_NAME = "myplyr_epg.json";
    private static final String TMP_NAME = "myplyr_epg.json.tmp";
    private static final int FORMAT_VERSION = 1;

    /** حد أقصى للبرامج المحفوظة — نُبقي الأقرب زمنيًا لتفادي انتفاخ الملف */
    private static final int MAX_ITEMS = 20000;
    /** حد التجميع أثناء التحليل: عند بلوغه نقصّ فورًا حتى لا تنفجر الذاكرة على تغذية ضخمة */
    private static final int COLLECT_LIMIT = 40000;
    /** نافذة الماضي المسموح بحفظها (برنامج انتهى قبل أكثر من ساعتين لا فائدة منه) */
    private static final long KEEP_PAST_MS = 2L * 60L * 60L * 1000L;
    /** حد وصف البرنامج المخزّن */
    private static final int DESC_LIMIT = 300;
    private static final int TIMEOUT_MS = 8000;
    private static final String USER_AGENT = "MyPlyr/7.9 (Android)";

    private static volatile EpgStore instance;

    private final Context appCtx;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    /**
     * جيل البيانات: كل clear() أو حفظ ناجح يزيده، فأي قراءة ملف قديمة (بدأت قبل ذلك)
     * تُلغي نشر نتيجتها حتى لا تدهس بيانات أحدث منها.
     */
    private final AtomicLong generation = new AtomicLong(0L);

    private volatile Snapshot snap;
    private volatile boolean loading;

    private EpgStore(Context ctx) {
        appCtx = ctx != null ? ctx.getApplicationContext() : null;
        // أول تحميل يجري خلفيًا منذ اللحظة الأولى، فتصبح الاستعلامات لاحقًا من الذاكرة فقط
        loadAsync();
    }

    public static EpgStore get(Context ctx) {
        EpgStore local = instance;
        if (local == null) {
            synchronized (EpgStore.class) {
                local = instance;
                if (local == null) {
                    local = new EpgStore(ctx);
                    instance = local;
                }
            }
        }
        return local;
    }

    // ==================== التحميل والتنزيل ====================

    /** يقرأ الملف المخزّن على خيط خلفي (لا يُنادى من خيط الواجهة). */
    public void loadAsync() {
        if (loading) return;
        loading = true;
        try {
            executor.execute(this::loadFromDisk);
        } catch (Exception e) {
            loading = false;
            Log.e(TAG, "تعذّر جدولة تحميل دليل البرامج", e);
        }
    }

    /** ينزّل رابط XMLTV ويحفظه — يعمل على خيط خلفي داخلي (لا يعطّل المستدعي). */
    public void fetchAndSave(String url) {
        fetchAndSave(url, null);
    }

    /** نفس ما سبق، مع callback يُنادى على الخيط الرئيسي بعد الانتهاء (نجاحًا أو فشلًا). */
    public static void fetchAndSave(Context ctx, String url, Runnable onDone) {
        try {
            EpgStore store = get(ctx);
            if (store == null) {
                staticPostDone(onDone);
                return;
            }
            store.fetchAndSave(url, onDone);
        } catch (Exception e) {
            Log.e(TAG, "تعذّر بدء تحديث دليل البرامج", e);
            staticPostDone(onDone);
        }
    }

    /** طريق احتياطي للـcallback من سياق ساكن (لو فشل بناء النسخة أصلًا). */
    private static void staticPostDone(final Runnable onDone) {
        if (onDone == null) return;
        try {
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    onDone.run();
                } catch (Exception e) {
                    Log.e(TAG, "خطأ داخل callback دليل البرامج", e);
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "تعذّر إرجاع النتيجة على الخيط الرئيسي", e);
        }
    }

    private void fetchAndSave(final String url, final Runnable onDone) {
        try {
            executor.execute(() -> {
                boolean ok = false;
                try {
                    ok = downloadAndStore(url);
                } catch (Exception e) {
                    Log.e(TAG, "فشل تحديث دليل البرامج: " + url, e);
                }
                Log.i(TAG, (ok ? "تم" : "فشل") + " تحديث دليل البرامج — " + programCount() + " برنامج محفوظ");
                postDone(onDone);
            });
        } catch (Exception e) {
            Log.e(TAG, "تعذّر جدولة تنزيل دليل البرامج", e);
            postDone(onDone);
        }
    }

    private void postDone(final Runnable onDone) {
        if (onDone == null) return;
        try {
            mainHandler.post(() -> {
                try {
                    onDone.run();
                } catch (Exception e) {
                    Log.e(TAG, "خطأ داخل callback دليل البرامج", e);
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "تعذّر إرجاع النتيجة على الخيط الرئيسي", e);
        }
    }

    /** التنزيل والتحليل والحفظ — كل ذلك على خيط الـexecutor. يرجع true عند نجاح الحفظ. */
    private boolean downloadAndStore(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        HttpURLConnection conn = null;
        InputStream is = null;
        final List<EpgParser.Program> items = new ArrayList<>();
        try {
            final long now = System.currentTimeMillis();
            conn = (HttpURLConnection) new URL(url.trim()).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            // نطلب بلا ضغط HTTP حتى نرى ملف XMLTV كما هو (الكثير منها gz أصلًا وEpgParser يفكّه)
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setInstanceFollowRedirects(true);

            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "HTTP " + code + " عند تنزيل دليل البرامج");
                return false;
            }

            is = conn.getInputStream();
            try {
                EpgParser.parse(is, p -> {
                    try {
                        if (p == null) return;
                        p.description = EpgParser.shorten(p.description, DESC_LIMIT);
                        items.add(p);
                        if (items.size() >= COLLECT_LIMIT) pruneInPlace(items, now);
                    } catch (Exception e) {
                        Log.w(TAG, "تعذّر تجميع برنامج واحد", e);
                    }
                });
            } catch (Exception pe) {
                // انقطاع/فساد وسط الملف: نحتفظ بما قرأناه بدل إسقاط كل شيء
                Log.w(TAG, "انتهى التحليل مبكرًا بعد " + items.size() + " برنامج", pe);
            }

            if (items.isEmpty()) {
                Log.w(TAG, "دليل البرامج فارغ أو غير مفهوم — لن نلمس المخزّن الحالي");
                return false;
            }

            pruneInPlace(items, now);
            if (!saveAtomic(items, now)) return false;

            // حفظ ناجح ⇒ نُلغي أي قراءة ملف جارية ثم ننشر النسخة الجديدة في الذاكرة
            generation.incrementAndGet();
            publish(items, now);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "خطأ في تنزيل دليل البرامج", e);
            return false;
        } finally {
            try {
                if (is != null) is.close();
            } catch (Exception ignored) {
            }
            if (conn != null) conn.disconnect();
        }
    }

    /** قراءة الملف المخزّن (خيط خلفي): يبني الذاكرة من جديد ويرصد أي read فاشل بهدوء. */
    private void loadFromDisk() {
        try {
            final long myGen = generation.get();
            File f = file();
            if (f == null || !f.exists() || f.length() == 0L) {
                Log.i(TAG, "لا يوجد دليل برامج مخزّن بعد");
                return;
            }
            String raw = readFile(f);
            if (raw == null || raw.isEmpty()) return;

            JSONObject root = new JSONObject(raw);
            long fetchedAt = root.optLong("fetchedAt", 0L);
            JSONArray arr = root.optJSONArray("items");
            List<EpgParser.Program> list = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    try {
                        JSONArray row = arr.optJSONArray(i);
                        if (row == null || row.length() < 7) continue;
                        EpgParser.Program p = new EpgParser.Program();
                        p.channelId = row.optString(0, "");
                        p.title = row.optString(1, "");
                        p.subTitle = row.optString(2, "");
                        p.description = row.optString(3, "");
                        p.startMs = row.optLong(4, 0L);
                        p.endMs = row.optLong(5, 0L);
                        p.category = row.optString(6, "");
                        if (p.startMs > 0L && p.endMs > p.startMs) list.add(p);
                    } catch (Exception one) {
                        Log.w(TAG, "سطر EPG خرب #" + i + "، نتجاوزه", one);
                    }
                }
            }

            // حتى لو تضخّم الملف يدويًا: نطبّق نفس التقليم
            pruneInPlace(list, System.currentTimeMillis());

            if (generation.get() != myGen) {
                Log.i(TAG, "تجاهلنا قراءة ملف قديمة (تغيّرت البيانات أثناء القراءة)");
                return;
            }
            if (list.isEmpty()) {
                Log.w(TAG, "ملف EPG موجود لكن بلا برامج صالحة");
                return;
            }
            publish(list, fetchedAt > 0L ? fetchedAt : System.currentTimeMillis());
            Log.i(TAG, "تم تحميل " + list.size() + " برنامج من الذاكرة المخزّنة");
        } catch (Exception e) {
            Log.e(TAG, "تعذّرت قراءة ملف EPG المخزّن", e);
        } finally {
            loading = false;
        }
    }

    // ==================== الاستعلامات (من الذاكرة فقط) ====================

    /** كل البرامج التي تُبثّ في اللحظة atMs لقناة معيّنة (start <= at < end)، مرتبة زمنيًا. */
    public List<EpgParser.Program> nowPlaying(String channelId, long atMs) {
        List<EpgParser.Program> out = new ArrayList<>();
        try {
            Snapshot s = snap;
            if (s == null || channelId == null) return out;
            List<EpgParser.Program> ch = s.byChannel.get(channelId);
            if (ch == null) return out;
            for (int i = 0; i < ch.size(); i++) {
                EpgParser.Program p = ch.get(i);
                if (p.startMs > atMs) break;          // مرتبة بـstart ⇒ ما بعدها لن يُطابق
                if (atMs < p.endMs) out.add(p);
            }
        } catch (Exception e) {
            Log.e(TAG, "فشل nowPlaying", e);
        }
        return out;
    }

    /** البرامج التالية بعد atMs لقناة معيّنة، مرتبة زمنيًا، بحد أقصى count. */
    public List<EpgParser.Program> nextUp(String channelId, long atMs, int count) {
        List<EpgParser.Program> out = new ArrayList<>();
        try {
            Snapshot s = snap;
            if (s == null || channelId == null || count <= 0) return out;
            List<EpgParser.Program> ch = s.byChannel.get(channelId);
            if (ch == null) return out;
            for (int i = 0; i < ch.size(); i++) {
                EpgParser.Program p = ch.get(i);
                if (p.startMs <= atMs) continue;      // ما بدأ بالفعل ليس «التالي»
                out.add(p);
                if (out.size() >= count) break;
            }
        } catch (Exception e) {
            Log.e(TAG, "فشل nextUp", e);
        }
        return out;
    }

    /** كل البرامج المحمّلة (لللاستعلام/التشخيص) — قراءة فقط وغير قابلة للتعديل. */
    public List<EpgParser.Program> all() {
        Snapshot s = snap;
        return s == null ? Collections.emptyList() : s.allView;
    }

    public boolean isEmpty() {
        Snapshot s = snap;
        return s == null || s.allView.isEmpty();
    }

    /** وقت آخر تحديث ناجح (epoch millis) أو 0 إن لم يُحمَّل بعد. */
    public long fetchedAt() {
        Snapshot s = snap;
        return s == null ? 0L : s.fetchedAt;
    }

    public int programCount() {
        Snapshot s = snap;
        return s == null ? 0 : s.all.size();
    }

    /** يمسح الذاكرة والملف (حذف الملف خلفيًا). */
    public void clear() {
        try {
            generation.incrementAndGet();
            snap = null;
            executor.execute(() -> {
                try {
                    File f = file();
                    if (f != null && f.exists() && !f.delete()) {
                        Log.w(TAG, "تعذّر حذف ملف EPG: " + f.getAbsolutePath());
                    }
                    File tmp = tmpFile();
                    if (tmp != null && tmp.exists()) tmp.delete();
                    Log.i(TAG, "تم تفريغ دليل البرامج");
                } catch (Exception e) {
                    Log.e(TAG, "تعذّر حذف ملف EPG", e);
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "فشل clear", e);
        }
    }

    // ==================== التخزين ====================

    /**
     * يكتب الملف ذرّيًا: temp ثم rename. أي انقطاع (بطارية/قتل العملية) يترك الملف
     * القديم سليمًا بدل ملف نصف مكتوب.
     */
    private boolean saveAtomic(List<EpgParser.Program> items, long fetchedAt) {
        File target = file();
        File tmp = tmpFile();
        if (target == null || tmp == null) return false;
        FileOutputStream fos = null;
        Writer w = null;
        boolean ok = false;
        try {
            JSONObject root = new JSONObject();
            root.put("v", FORMAT_VERSION);
            root.put("fetchedAt", fetchedAt);
            JSONArray arr = new JSONArray();
            for (int i = 0; i < items.size(); i++) {
                EpgParser.Program p = items.get(i);
                JSONArray row = new JSONArray();
                row.put(p.channelId == null ? "" : p.channelId);
                row.put(p.title == null ? "" : p.title);
                row.put(p.subTitle == null ? "" : p.subTitle);
                row.put(p.description == null ? "" : p.description);
                row.put(p.startMs);
                row.put(p.endMs);
                row.put(p.category == null ? "" : p.category);
                arr.put(row);
            }
            root.put("items", arr);

            fos = new FileOutputStream(tmp, false);
            w = new OutputStreamWriter(fos, StandardCharsets.UTF_8);
            w.write(root.toString());
            w.flush();
            try {
                fos.getFD().sync();     // نضمن وصول البايتات للقرص قبل النقل
            } catch (Exception syncErr) {
                Log.w(TAG, "sync غير مدعوم على هذا التخزين، نكمل", syncErr);
            }
            w.close();
            w = null;
            fos = null;

            if (target.exists()) {
                // rename فوق ملف قائم يعمل ذرّيًا على Android؛ عند الفشل نحذف ثم نعيد المحاولة
                if (!tmp.renameTo(target)) {
                    if (!target.delete()) Log.w(TAG, "تعذّر حذف الملف القديم قبل النقل");
                    if (!tmp.renameTo(target)) copyFile(tmp, target);
                }
            } else if (!tmp.renameTo(target)) {
                copyFile(tmp, target);
            }

            ok = target.exists() && target.length() > 0L;
            if (!ok) Log.w(TAG, "الملف الناتج غير موجود/فارغ بعد الحفظ");
            return ok;
        } catch (Exception e) {
            Log.e(TAG, "فشل الحفظ الذري لدليل البرامج", e);
            return false;
        } finally {
            try {
                if (w != null) w.close();
            } catch (Exception ignored) {
            }
            try {
                if (fos != null) fos.close();
            } catch (Exception ignored) {
            }
            if (!ok) {
                try {
                    if (tmp.exists() && !tmp.delete()) Log.w(TAG, "تعذّر حذف الملف المؤقت");
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void copyFile(File from, File to) {
        InputStream in = null;
        FileOutputStream out = null;
        try {
            in = new FileInputStream(from);
            out = new FileOutputStream(to, false);
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) != -1) out.write(buf, 0, r);
            out.flush();
        } catch (Exception e) {
            Log.e(TAG, "فشل النسخ الاحتياطي للملف المؤقت", e);
        } finally {
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {
            }
            try {
                if (out != null) out.close();
            } catch (Exception ignored) {
            }
        }
    }

    private String readFile(File f) {
        Reader r = null;
        try {
            r = new InputStreamReader(new BufferedInputStream(new FileInputStream(f), 32768),
                    StandardCharsets.UTF_8);
            StringBuilder sb = new StringBuilder((int) Math.min(f.length(), 1 << 20));
            char[] buf = new char[16384];
            int n;
            while ((n = r.read(buf)) != -1) sb.append(buf, 0, n);
            return sb.toString();
        } catch (Exception e) {
            Log.e(TAG, "تعذّرت قراءة " + f.getAbsolutePath(), e);
            return null;
        } finally {
            try {
                if (r != null) r.close();
            } catch (Exception ignored) {
            }
        }
    }

    // ==================== التقليم والنشر ====================

    /**
     * تقليم القائمة في مكانها: نستبعد ما انتهى قديمًا، ثم نرتّب زمنيًا، ثم نُبقي
     * MAX_ITEMS برنامجًا الأقرب إلى «الآن» (نحذف الأبعد من النهاية) — يمنع انتفاخ
     * الملف والذاكرة. البرامج البعيدة جدًا (أسابيع قادمة) بلا قيمة لواجهة «الآن/التالي».
     */
    private void pruneInPlace(List<EpgParser.Program> list, long now) {
        try {
            if (list == null || list.isEmpty()) return;
            long cutoff = now - KEEP_PAST_MS;
            for (int i = list.size() - 1; i >= 0; i--) {
                EpgParser.Program p = list.get(i);
                if (p == null || p.endMs < cutoff) list.remove(i);
            }
            Collections.sort(list, (a, b) -> Long.compare(a.startMs, b.startMs));
            // v7.18.0: كان القص يحتفظ بأول MAX_ITEMS عنصراً بعد الترتيب التصاعدي — أي بأقدم
            // البرامج المنتهية — ففي الاشتراكات الضخمة تُحذف البرامج الجارية والقادمة كلها.
            // الآن الأفضلية للجاري والقادم، ولا يُستخدم ما تبقّى من الميزانية إلا لأحدث المنتهية.
            if (list.size() > MAX_ITEMS) {
                List<EpgParser.Program> live = new ArrayList<>();
                List<EpgParser.Program> ended = new ArrayList<>();
                for (EpgParser.Program p : list) {
                    if (p == null) continue;
                    if (p.endMs >= now) live.add(p);
                    else ended.add(p);
                }
                List<EpgParser.Program> keep = new ArrayList<>(MAX_ITEMS);
                // القادم/الجاري أولاً (مرتّب تصاعدياً بالبداية = الأقرب زمنياً)
                int liveTake = Math.min(live.size(), MAX_ITEMS);
                keep.addAll(live.subList(0, liveTake));
                int remain = MAX_ITEMS - keep.size();
                if (remain > 0 && !ended.isEmpty()) {
                    // أحدث المنتهية (آخر remain في القائمة المرتّبة)
                    keep.addAll(ended.subList(Math.max(0, ended.size() - remain), ended.size()));
                }
                list.clear();
                list.addAll(keep);
                Collections.sort(list, (a, b) -> Long.compare(a.startMs, b.startMs));
            }
        } catch (Exception e) {
            Log.e(TAG, "فشل تقليم قائمة البرامج", e);
        }
    }

    /** ينشر نسخة ثابتة في الذاكرة: قائمة عامة + فهرس لكل قناة مرتب زمنيًا. */
    private void publish(List<EpgParser.Program> items, long fetchedAt) {
        try {
            List<EpgParser.Program> allCopy = new ArrayList<>(items);
            Map<String, List<EpgParser.Program>> byChannel = new HashMap<>();
            for (int i = 0; i < allCopy.size(); i++) {
                EpgParser.Program p = allCopy.get(i);
                String ch = p.channelId == null ? "" : p.channelId;
                List<EpgParser.Program> lst = byChannel.get(ch);
                if (lst == null) {
                    lst = new ArrayList<>();
                    byChannel.put(ch, lst);
                }
                lst.add(p);
            }
            for (List<EpgParser.Program> lst : byChannel.values()) {
                Collections.sort(lst, (a, b) -> Long.compare(a.startMs, b.startMs));
            }
            snap = new Snapshot(allCopy, byChannel, fetchedAt);
        } catch (Exception e) {
            Log.e(TAG, "فشل نشر دليل البرامج في الذاكرة", e);
        }
    }

    private File file() {
        try {
            if (appCtx == null) return null;
            File dir = appCtx.getFilesDir();
            return dir == null ? null : new File(dir, FILE_NAME);
        } catch (Exception e) {
            Log.e(TAG, "تعذّر الوصول إلى filesDir", e);
            return null;
        }
    }

    private File tmpFile() {
        try {
            if (appCtx == null) return null;
            File dir = appCtx.getFilesDir();
            return dir == null ? null : new File(dir, TMP_NAME);
        } catch (Exception e) {
            return null;
        }
    }

    /** لقطة ثابتة للبيانات: لا تُعدّل بعد النشر، فقراءات الخيوط آمنة بلا أقفال. */
    private static final class Snapshot {
        final List<EpgParser.Program> all;
        final List<EpgParser.Program> allView;
        final Map<String, List<EpgParser.Program>> byChannel;
        final long fetchedAt;

        Snapshot(List<EpgParser.Program> all,
                 Map<String, List<EpgParser.Program>> byChannel,
                 long fetchedAt) {
            this.all = all;
            this.allView = Collections.unmodifiableList(all);
            this.byChannel = byChannel;
            this.fetchedAt = fetchedAt;
        }
    }
}
