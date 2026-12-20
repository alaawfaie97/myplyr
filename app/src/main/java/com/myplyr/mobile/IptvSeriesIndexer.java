package com.myplyr.mobile;

import android.content.ComponentCallbacks2;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * فهرس مسلسلات اشتراك IPTV (v7.9) — دُمج معه فهرس القرص الدائم (SeriesIndexStore) فصار
 * البحث عن مسلسلات الاشتراك يعمل **بلا إنترنت** من الفهرس المخزّن، مع تحديث بالخلفية.
 *
 * مسار الطلب في findSeries (أوفلاين أولاً ثم شبكة):
 *   ١) فهرس ذاكرة الجلسة صالح (جلب شبكي سابق أو فهرس قرص طازج) ⇒ رد فوري بلا أي عمل آخر.
 *   ٢) وإلا يُسجَّل المنتظر في WAITERS، ويُنجَز «خط الأنابيب» على خيط EXEC وحده:
 *        أ) قراءة الاشتراك المفعّل من التخزين المحلي (SharedPreferences — بلا شبكة).
 *        ب) تحميل فهرس القرص (SeriesIndexStore) ومزجه في ذاكرة الجلسة.
 *        ج) تسليم كل من وُجد له عنصر الآن ⇒ نتيجة أوفلاين في أجزاء من الثانية، قبل أي شبكة.
 *        د) إن كان الفهرس المخزّن طازجاً (TTL 12 ساعة) وخاصاً بنفس الاشتراك ⇒ لا شبكة إطلاقاً.
 *        هـ) وإلا: تحديث بالخلفية من الشبكة ثم حفظ الفهرس على القرص (كتابة ذرّية داخل المخزن).
 *   ٣) كل تسليم يمرّ عبر Handler(Looper.getMainLooper()).post(...) فيوصل الرد دائماً على
 *      الخيط الرئيسي. ولا تُقرأ SharedPreferences ولا يُقرأ القرص من الخيط الرئيسي أبداً:
 *      SeriesIndexStore يخدم الخيط الرئيسي من لقطة الذاكرة بلا حجب (I/O الخلفي يجري داخله).
 *   ملاحظة: المفاتيح تُخزَّن مطبَّعة أصلاً بـSeriesUtil.cleanForMatch، فلا يُعاد تطبيعها عند
 *   الاستعلام (تطبيع مزدوج قد يطابق مفتاحاً مغايراً).
 *
 * إصلاح ANR: findSeries لا يحجز أي قفل ولا ينتظر شبكةً أو قرصاً على خيط المستدعي أبداً؛
 * العمل single-flight عبر FETCHING (AtomicBoolean) والمنتظرون يُفرَّغون بعده على MAIN.
 */
public class IptvSeriesIndexer {

    private static final String TAG = "IptvSeriesIndexer";

    public interface Lookup {
        void onResult(Result result);
    }

    /** نتيجة البحث: العنصر + بيانات الاشتراك اللي تلقاه (لفتح شاشة الحلقات). */
    public static class Result {
        public final IptvModels.Item item;
        public final long subId;
        public final String server;
        public final List<String> mirrors;
        public final String username;
        public final String password;
        public final String error; // null = نجاح

        Result(IptvModels.Item item, long subId, String server, List<String> mirrors,
               String username, String password, String error) {
            this.item = item;
            this.subId = subId;
            this.server = server;
            this.mirrors = mirrors;
            this.username = username;
            this.password = password;
            this.error = error;
        }
    }

    private static final long TTL = 12L * 60L * 60L * 1000L;
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();

    /** خيط التسليم الوحيد: كل نتيجة توصل للمستدعي من هنا (main looper). */
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /**
     * بديل القفل: single-flight بـCAS. true = يوجد خط أنابيب (قرص + شبكة) جارٍ على EXEC.
     * من ينجح في الـCAS هو المسؤول الوحيد عن التشغيل، ومن يفشل ينضم لقائمة المنتظرين.
     */
    private static final AtomicBoolean FETCHING = new AtomicBoolean(false);

    /** طلبات وصلت أثناء عمل جارٍ؛ تُفرَّغ وتُسلَّم على الخيط الرئيسي بعد انتهائه. */
    private static final List<Pending> WAITERS = new CopyOnWriteArrayList<>();

    // حالة التخزين — تُكتب على خيط EXEC وتُقرأ من أي خيط ⇒ volatile (بلا أي قفل يلفّها).
    /** فهرس البحث في ذاكرة الجلسة: مفتاح مطبَّع ← عنصر (من الشبكة أو من فهرس القرص). */
    private static volatile Map<String, IptvModels.Item> index;
    private static volatile long fetchedAt;
    private static volatile String lastError;

    // بيانات الاشتراك المفعّل — تُقرأ من التخزين المحلي على خيط EXEC فقط ثم تُقرأ volatile.
    private static volatile long subId = -1;
    private static volatile String server;
    private static volatile List<String> mirrors;
    private static volatile String username;
    private static volatile String password;

    // بصمة آخر لقطة قرص مُزجت في ذاكرة الجلسة — تمنع إعادة بناء آلاف العناصر في كل نقرة.
    private static volatile long diskMergedSub = Long.MIN_VALUE;
    private static volatile long diskMergedFetchedAt = Long.MIN_VALUE;

    private IptvSeriesIndexer() {
    }

    /**
     * يبحث عن مسلسل بالعنوان داخل فهرس الاشتراك: ذاكرة الجلسة أولاً، ثم فهرس القرص (أوفلاين)،
     * ثم تحديث بالخلفية عند الحاجة. لا يحجب خيط المستدعي إطلاقاً: لا قفل ولا انتظار هنا —
     * الرد يوصل دائماً على الخيط الرئيسي عبر Lookup.onResult.
     */
    public static void findSeries(Context ctx, String title, final Lookup cb) {
        if (cb == null) return;
        final String key = SeriesUtil.cleanForMatch(title);
        final Context app = resolveApp(ctx);

        // (1) فهرس صالح في الذاكرة → سلّم النتيجة فوراً بلا أي قرص ولا شبكة.
        if (isFresh()) {
            MAIN.post(new Pending(key, cb));
            return;
        }

        // (2) سجّل الطلب منتظراً قبل أي شيء، حتى لا يفوته عمل قد ينتهي في أي لحظة.
        final Pending waiter = new Pending(key, cb);
        WAITERS.add(waiter);

        // (3) لا يوجد عمل جارٍ → ابدأ خط الأنابيب الآن على EXEC (لا قرص ولا شبكة على الخيط الرئيسي).
        if (FETCHING.compareAndSet(false, true)) {
            startPipeline(app);
            return;
        }

        // (4) يوجد عمل جارٍ → الإفراغ بعده سيتولى تسليم هذا المنتظر.
        //     لكن لو كان قد انتهى للتو (بين الإضافة والفحص) فقد لا يراه إفراغُه،
        //     وهنا نسلّم من الحالة المخزنة أو نبدأ خط أنابيب جديداً.
        if (!FETCHING.get()) {
            if (isFresh()) {
                MAIN.post(waiter);
            } else if (FETCHING.compareAndSet(false, true)) {
                startPipeline(app);
            }
        }
    }

    /** هل فهرس ذاكرة الجلسة صالح (موجود وأحدث من TTL)؟ قراءة volatile واحدة بلا حجب. */
    private static boolean isFresh() {
        Map<String, IptvModels.Item> snap = index; // قراءة volatile واحدة
        long ts = fetchedAt;
        return snap != null && !snap.isEmpty() && ts > 0
                && System.currentTimeMillis() - ts < TTL;
    }

    /**
     * خط الأنابيب الخلفي (يُستدعى من الخيط الذي نجح في CAS على FETCHING):
     * اشتراك محلي → فهرس قرص → تسليم أوفلاين → تحديث شبكة عند الحاجة → حفظ على القرص.
     */
    private static void startPipeline(final Context app) {
        EXEC.execute(() -> {
            try {
                loadSubscription(app);                    // (أ) محلي فقط — بلا شبكة
                boolean diskFresh = ensureDiskIndex(app);  // (ب) فهرس القرص → ذاكرة الجلسة
                flushWaiters(false);                       // (ج) تسليم الأوفلاين المتاح فوراً
                if (diskFresh) {
                    Log.i(TAG, "disk index fresh for sub " + subId + " — no network needed");
                } else {
                    fetchOnce(app);                        // (د) تحديث بالخلفية من الشبكة
                    persistIndex(app);                     // (هـ) حفظه على القرص للاستخدام الأوفلاين
                }
            } catch (Throwable t) {
                Log.w(TAG, "pipeline failed: " + (t.getMessage() != null ? t.getMessage() : String.valueOf(t)));
            } finally {
                FETCHING.set(false); // الإفراج أولاً: من يرى true بعده سيكون سُجِّل قبل التفريغ
                flushWaiters(true);
            }
        });
    }

    /**
     * يقرأ الاشتراك المفعّل (الأول) من التخزين المحلي — SharedPreferences، بلا أي شبكة.
     * يُستدعى على خيط EXEC فقط (لا I/O على الخيط الرئيسي)، والقيم تُنشَر volatile.
     */
    private static void loadSubscription(Context app) {
        try {
            IptvStore store = new IptvStore(app);
            List<JSONObject> subs = store.getAll();
            if (subs.isEmpty()) {
                // لا اشتراك محلي ⇒ لا معنى لعناصر فهرس اشتراك محذوف: أُسقط اللقطة واذكر السبب.
                boolean hadIndex = index != null;
                subId = -1;
                server = null;
                username = "";
                password = "";
                mirrors = null;
                dropSessionIndex();
                if (hadIndex) Log.i(TAG, "no local subscription — session index dropped");
                lastError = "no_sub";
                return;
            }
            JSONObject sub = subs.get(0);
            long newId = sub.optLong("id", -1);
            if (subId >= 0 && newId != subId) {
                // الاشتراك المفعّل تغيّر: معرّفات مسلسلات الاشتراك القديم لا تصلح للجديد.
                dropSessionIndex();
                Log.i(TAG, "subscription changed (" + subId + " → " + newId + ") — session index dropped");
            }
            subId = newId;
            server = IptvStore.normalizeServerUrl(sub.optString("server", ""));
            username = sub.optString("username", "");
            password = sub.optString("password", "");
            mirrors = null;
            if (subId > 0) {
                try {
                    mirrors = store.getMirrors(subId);
                } catch (Exception ignored) {
                }
            }
            if ((mirrors == null || mirrors.isEmpty()) && server != null
                    && (server.contains("alico20") || server.contains("tg7080"))) {
                mirrors = new ArrayList<>();
                mirrors.addAll(IptvStore.defaultMirrors());
            }
        } catch (Exception e) {
            Log.w(TAG, "load subscription failed: " + e.getMessage());
            lastError = e.getMessage() != null ? e.getMessage() : "error";
        }
    }

    public static void trimMemory(int level) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
                || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
                || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            dropSessionIndex();
        }
    }

    /**
     * يُسقط لقطة الجلسة (فهرس الذاكرة + بصمة مزج القرص) — عند تغيّر الاشتراك المفعّل أو غيابه،
     * حتى لا تُخدَم معرّفات مسلسلات اشتراك آخر في فتح الحلقات.
     */
    private static void dropSessionIndex() {
        index = null;
        fetchedAt = 0L;
        diskMergedSub = Long.MIN_VALUE;
        diskMergedFetchedAt = Long.MIN_VALUE;
    }

    /**
     * يقرأ فهرس القرص (SeriesIndexStore) ويمزجه في ذاكرة الجلسة — يُستدعى على خيط EXEC فقط.
     * يعيد true إذا كان الفهرس المخزّن طازجاً (أحدث من TTL) **وخاصاً بالاشتراك الحالي**،
     * وعندها لا داعي لأي اتصال شبكة: البحث أوفلاين بالكامل.
     * الفهرس العائد لاشتراك آخر يُهمَل: معرّفات مسلسلاته لا تصلح للاشتراك الحالي.
     */
    private static boolean ensureDiskIndex(Context app) {
        try {
            if (app == null) return false;
            final long cur = subId;
            if (cur < 0) {
                Log.i(TAG, "disk index skipped: no local subscription");
                return false;
            }
            SeriesIndexStore store = SeriesIndexStore.get(app);
            store.preload(); // على خيط عامل: قراءة القرص تجري هنا لا على الخيط الرئيسي
            long saved = store.savedSubId();
            if (saved >= 0 && saved != cur) {
                Log.i(TAG, "disk index belongs to sub " + saved + " (current " + cur + ") — ignored");
                return false;
            }
            long diskTs = store.fetchedAt();
            boolean fresh = store.isFreshFor(cur);

            // نفس اللقطة سبق مزجها ⇒ لا نعيد بناء آلاف العناصر في كل نقرة.
            if (index != null && diskMergedSub == cur && diskMergedFetchedAt == diskTs) return fresh;

            Map<String, SeriesIndexStore.Entry> all = store.loadAll();
            if (all.isEmpty()) return false;
            Map<String, IptvModels.Item> mem = new LinkedHashMap<>();
            for (Map.Entry<String, SeriesIndexStore.Entry> m : all.entrySet()) {
                try {
                    String k = m.getKey();
                    if (k == null || k.isEmpty() || mem.containsKey(k)) continue;
                    SeriesIndexStore.Entry e = m.getValue();
                    if (e == null) continue;
                    if (e.subId >= 0 && e.subId != cur) continue; // عنصر تابع لاشتراك آخر
                    IptvModels.Item it = itemFromEntry(e);
                    if (it == null) continue;
                    mem.put(k, it);
                } catch (Exception ignored) {
                }
            }
            if (mem.isEmpty()) return false;
            index = mem;          // لقطة الجلسة من القرص (يحلّ محلها فهرس الشبكة بعد التحديث)
            fetchedAt = diskTs;
            diskMergedSub = cur;
            diskMergedFetchedAt = diskTs;
            Log.i(TAG, "disk index merged: " + mem.size() + " series (sub " + cur + ", fresh=" + fresh + ")");
            return fresh;
        } catch (Exception e) {
            Log.w(TAG, "disk index load failed: " + e.getMessage());
            return false;
        }
    }

    /**
     * يحمّل فهرس المسلسلات من الشبكة (الاشتراك الأول). يعمل على خيط EXEC حصراً وبلا قفل يلفّه،
     * ولا يُستدعى إلا من مالك FETCHING الوحيد. كل كتابة للحقول الثابتة هنا تتم قبل flushWaiters،
     * وvolatile يجعلها مرئية لكل الخيوط.
     * ملاحظة: لا نصفّر الفهرس الحالي عند البدء — لو فشلت الشبكة يبقى المتاح من فهرس القرص
     * قابلاً للخدمة أوفلاين، وfetchedAt لا يتغيّر فيُعاد التحديث في الطلب التالي.
     */
    private static void fetchOnce(Context app) {
        lastError = null;
        try {
            if (server == null || server.isEmpty()
                    || username == null || username.isEmpty()
                    || password == null || password.isEmpty()) {
                lastError = "no_sub";
                return;
            }

            // v7.12.12: طلب واحد بلا حدود + قراءة متدفّقة.
            // اللوحات كثيراً ما تتجاهل &limit/&start وترسل الكتالوج كاملاً (قيس
            // على مزوّد علاء: 96.14MB و63,714 مسلسلاً حتى مع limit=10). القراءة
            // المتدفّقة تبنيه عنصراً عنصراً بذاكرة ثابتة وبلا plot/genre، فالطلب
            // الواحد يكفي — ويُغني عن 160 صفحة كانت كل واحدة تُنزّل الكتالوج كله
            // من جديد (≈15GB) بلا فائدة. لو تجاوز الكتالوج سقف الصفحة الواحدة
            // نكتفي بجزء صالح من الفهرس بدل الفشل.
            final int MAX_ITEMS = 80000;
            final Map<String, IptvModels.Item> map = new LinkedHashMap<>();
            final AtomicBoolean ok = new AtomicBoolean(false);
            final CountDownLatch latch = new CountDownLatch(1);
            new IptvApiClient().getItems(server, mirrors, username, password, "series", "all", null,
                    new IptvApiClient.Callback<List<IptvModels.Item>>() {
                        @Override
                        public void onSuccess(List<IptvModels.Item> items) {
                            if (items != null) {
                                for (IptvModels.Item it : items) {
                                    if (it == null || it.name == null) continue;
                                    String k = SeriesUtil.cleanForMatch(it.name);
                                    if (k.isEmpty()) continue;
                                    // v7.12.14: لو في أكتر من نسخة بنفس الاسم («AR| Supernatural»
                                    // و«EN| Supernatural») نُفضّل العربية — علاء يشاهد بالعربي،
                                    // والنسخة العربية تحمل ترجمات مدمجة.
                                    IptvModels.Item prev = map.get(k);
                                    if (prev == null) {
                                        map.put(k, it);
                                    } else if (SeriesUtil.isArabicName(it.name)
                                            && !SeriesUtil.isArabicName(prev.name)) {
                                        map.put(k, it);
                                    }
                                }
                            }
                            ok.set(true);
                            latch.countDown();
                        }

                        @Override
                        public void onError(String error) {
                            lastError = error != null ? error : "error";
                            latch.countDown();
                        }
                    }, 0, 0, false);
            // انتظار الشبكة هنا فقط — على خيط EXEC، ولا قفل يمنع خيط الواجهة من المتابعة.
            // مهلة أوسع: تنزيل الكتالوج كاملاً مرة واحدة يطول أكثر من صفحة صغيرة.
            latch.await(180, TimeUnit.SECONDS);
            if (!ok.get() && lastError == null) lastError = "timeout";

            if (!map.isEmpty()) {
                index = map;
                if (lastError == null) fetchedAt = System.currentTimeMillis();
                diskMergedSub = Long.MIN_VALUE;      // فهرس الشبكة حلّ محل لقطة القرص
                diskMergedFetchedAt = Long.MIN_VALUE;
            }
        } catch (Exception e) {
            lastError = e.getMessage() != null ? e.getMessage() : "error";
        }
    }

    /**
     * يحفظ فهرس الشبكة الناجح على القرص (SeriesIndexStore) — على خيط EXEC، فلا I/O على الواجهة.
     * كل عنصر يُبنى بمفتاح SeriesUtil.cleanForMatch نفسه، ويُخزَّن معه JSON مختصر يكفي
     * لإعادة بناء IptvModels.Item أوفلاين (المعرّف والاسم والغلاف والقسم).
     */
    private static void persistIndex(Context app) {
        try {
            if (app == null) return;
            Map<String, IptvModels.Item> snap = index;
            if (snap == null || snap.isEmpty()) return;
            if (subId < 0) {
                Log.i(TAG, "disk save skipped: unknown subscription id");
                return;
            }
            Map<String, SeriesIndexStore.Entry> byKey = new LinkedHashMap<>();
            for (Map.Entry<String, IptvModels.Item> m : snap.entrySet()) {
                try {
                    String k = m.getKey();
                    IptvModels.Item it = m.getValue();
                    if (k == null || k.isEmpty() || it == null) continue;
                    if (it.id == null || it.id.isEmpty()) continue; // بلا معرّف لا يمكن فتح حلقاته
                    byKey.put(k, SeriesIndexStore.build(subId, it.name, it.id, it.categoryId, rawJsonOf(it)));
                } catch (Exception ignored) {
                }
            }
            if (byKey.isEmpty()) return;
            SeriesIndexStore store = SeriesIndexStore.get(app);
            store.save(byKey, subId);
            diskMergedSub = subId;
            // بصمة المخزن بعد الحفظ: هي نفس fetchedAt المكتوب في الملف ⇒ الفحص اللاحق يطابقها
            // فيتخطى إعادة بناء آلاف العناصر.
            diskMergedFetchedAt = store.fetchedAt();
            Log.i(TAG, "disk index saved: " + byKey.size() + " series (sub " + subId + ")");
        } catch (Exception e) {
            Log.w(TAG, "disk save failed: " + e.getMessage());
        }
    }

    /**
     * يسلّم المنتظرين على الخيط الرئيسي.
     * includeMisses=false: يُسلَّم فقط من وُجد له عنصر الآن (نتيجة أوفلاين فورية)، ويُترك الباقي
     * لمن ينتظر انتهاء تحديث الشبكة حتى لا تُعلَن «غير موجود» قبل اكتمال المحاولة.
     */
    private static void flushWaiters(boolean includeMisses) {
        for (Pending p : WAITERS) {
            try {
                if (!includeMisses && !p.resolves()) continue;
                if (WAITERS.remove(p)) MAIN.post(p);
            } catch (Exception e) {
                Log.w(TAG, "flush failed: " + e.getMessage());
            }
        }
    }

    /** يبني نتيجة الطلب من فهرس الجلسة (المفتاح مطبَّع مسبقاً فلا يُعاد تطبيعه). */
    private static Result makeResult(String key) {
        Map<String, IptvModels.Item> snap = index; // قراءة volatile واحدة
        IptvModels.Item item = null;
        try {
            if (snap != null && key != null) item = snap.get(key);
        } catch (Exception e) {
            Log.w(TAG, "makeResult failed: " + e.getMessage());
        }
        return new Result(item, subId, server, mirrors, username, password, item == null ? lastError : null);
    }

    /**
     * يعيد بناء عنصر الفهرس من عنصر المخزن (استخدام أوفلاين).
     * الحقول الأساسية من عمودَي المخزن (streamId/name/category)، وما يزيد عنها من JSON المختصر
     * الذي كتبناه في persistIndex. يعيد null إن لا معرّف ⇒ لا فائدة من عنصر لا يُفتح.
     */
    private static IptvModels.Item itemFromEntry(SeriesIndexStore.Entry e) {
        if (e == null) return null;
        try {
            String id = e.streamId != null ? e.streamId : "";
            String name = e.name != null ? e.name : "";
            String icon = "";
            String ext = "";
            String cat = e.category != null ? e.category : "";
            int num = 0;
            String rating = "";
            String year = "";
            String plot = "";
            String genre = "";
            if (e.rawJson != null && !e.rawJson.isEmpty()) {
                JSONObject o = new JSONObject(e.rawJson);
                id = o.optString("id", id).trim();
                name = o.optString("name", name).trim();
                icon = o.optString("icon", "");
                ext = o.optString("ext", "");
                cat = o.optString("cat", cat);
                num = o.optInt("num", 0);
                rating = o.optString("rating", "");
                year = o.optString("year", "");
                plot = o.optString("plot", "");
                genre = o.optString("genre", "");
            }
            if (id.isEmpty()) return null;
            IptvModels.Item it = new IptvModels.Item(id, name, icon, ext, "series", null, cat, num);
            it.rating = rating;
            it.year = year;
            it.plot = plot;
            it.genre = genre;
            return it;
        } catch (Exception ex) {
            Log.w(TAG, "entry rebuild failed: " + ex.getMessage());
            return null;
        }
    }

    /**
     * JSON مختصر للعنصر يُخزَّن مع فهرس القرص ليكفي لإعادة بنائه أوفلاين.
     * الملخص (plot) مقصوص عند 400 حرف حتى لا يتجاوز السقف داخل المخزن فُيفقد الملف صلاحيته.
     */
    private static String rawJsonOf(IptvModels.Item it) {
        try {
            JSONObject o = new JSONObject();
            o.put("id", it.id != null ? it.id : "");
            o.put("name", it.name != null ? it.name : "");
            o.put("icon", it.iconUrl != null ? it.iconUrl : "");
            o.put("ext", it.containerExt != null ? it.containerExt : "");
            o.put("cat", it.categoryId != null ? it.categoryId : "");
            o.put("num", it.num);
            o.put("rating", it.rating != null ? it.rating : "");
            o.put("year", it.year != null ? it.year : "");
            o.put("genre", it.genre != null ? it.genre : "");
            String plot = it.plot != null ? it.plot : "";
            if (plot.length() > 400) plot = plot.substring(0, 400);
            o.put("plot", plot);
            return o.toString();
        } catch (Exception e) {
            Log.w(TAG, "raw json build failed: " + e.getMessage());
            return "";
        }
    }

    /** Application Context — آمن مع ctx فارغ (لا يرمي). */
    private static Context resolveApp(Context ctx) {
        try {
            return ctx != null ? ctx.getApplicationContext() : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * منتظر نتيجة: يحمل المفتاح المطبَّع، ويُسلَّم مرة واحدة فقط (CAS) حتى لا يتكرر
     * onResult لو تسابق مسار الإفراغ مع مسار التسليم الفوري في findSeries.
     */
    private static final class Pending implements Runnable {
        private final String key;
        private final Lookup cb;
        private final AtomicBoolean delivered = new AtomicBoolean(false);

        Pending(String key, Lookup cb) {
            this.key = key;
            this.cb = cb;
        }

        /** فحص بلا حجب وبلا I/O: هل صار لهذا الطلب عنصر في فهرس ذاكرة الجلسة؟ */
        boolean resolves() {
            Map<String, IptvModels.Item> snap = index;
            return snap != null && key != null && snap.get(key) != null;
        }

        @Override
        public void run() {
            if (!delivered.compareAndSet(false, true)) return; // سُلّم من مسار آخر
            try {
                cb.onResult(makeResult(key));
            } catch (Exception e) {
                Log.w(TAG, "lookup callback failed: " + e.getMessage());
            }
        }
    }
}
