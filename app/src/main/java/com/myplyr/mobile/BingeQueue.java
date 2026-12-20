package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import com.myplyr.mobile.i18n.T;

/**
 * طابور المشاهدة المتسلسل لمسلسل واحد (v7.9).
 *
 * <p>الفكرة: عند تشغيل حلقة من مسلسل، نريد «التالي» و«السابق» بدون إعادة بناء قائمة المسلسل
 * في كل مرة. هذا الصنف يبني الطابور من حلقات {@link SeriesLibrary.Series#episodes} التي لها
 * رابط تشغيل فعلي فقط (الحلقات الأولية/اليدوية بلا رابط تُتجاهل)، مرتّبة تصاعديًا
 * (الموسم ثم الحلقة ثم الأحدث زمنيًا ts)، ويحفظ الموضع الحالي لكل مسلسل في ملف
 * تخزين معزول تمامًا ({@value #PREFS}) حتى لا يلمس أي schema قائم
 * (LinkStore / HistoryStore / SyncManager / SeriesPrefs) فالمزامنة والنسخ الاحتياطي ما ينكسران.
 *
 * <p>قواعد السلامة: لا شبكة، لا واجهة، لا I/O ثقيل — الكتابة بـ {@code apply()} غير المعطِّلة
 * (تكتب على خيط الخلفية داخليًا). كل دالة محصّنة بـ try/catch ولا ترمي استثناءً أبدًا:
 * أسوأ حالة تُعيد null أو طابورًا فارغًا.
 */
public class BingeQueue {

    private static final String TAG = "BingeQueue";

    /** ملف التخزين المعزول للموضع الحالي لكل مسلسل: مفتاح = seriesKey، قيمة = فهرس 0-based. */
    private static final String PREFS = "myplyr_binge";

    /** مفتاح بديل يُستخدم عند تمرير seriesKey فارغ/null حتى يبقى الحفظ والاسترجاع متوافقين. */
    private static final String FALLBACK_KEY = "__default__";

    // ---------------------------------------------------------------- Item

    /** حلقة واحدة قابلة للتشغيل داخل الطابور. */
    public static class Item {
        public String title = "";
        public String url = "";
        public int season;
        public int episode;
        public long linkId = -1L;

        /** "S02E05" أو "الحلقة 5" أو العنوان كما هو — للعرض في الواجهة. */
        public String label() {
            try {
                if (season > 0 && episode > 0) {
                    return String.format(Locale.US, "S%02dE%02d", season, episode);
                }
                if (episode > 0) return T.tr("الحلقة ", "Episode ") + episode;
                return title;
            } catch (Exception e) {
                return title != null ? title : "";
            }
        }

        @Override
        public String toString() {
            return label() + " → " + url;
        }
    }

    // ------------------------------------------------------------- الحالة

    private final String seriesKey;
    private final SharedPreferences sp;
    private final List<Item> items;
    private int pos;

    private BingeQueue(String seriesKey, SharedPreferences sp, List<Item> items, int pos) {
        this.seriesKey = seriesKey != null ? seriesKey : "";
        this.sp = sp;
        this.items = items != null ? items : new ArrayList<Item>();
        this.pos = pos;
    }

    // -------------------------------------------------------------- البناء

    /**
     * يبني طابور المشاهدة لمسلسل من قائمة حلقاته (تُتجاهل أي حلقة بلا رابط تشغيل).
     * يستعيد الموضع المحفوظ سابقًا لنفس seriesKey ويتحمّل تغيّر طول القائمة (يُقصّ للحدود).
     *
     * @param ctx       سياق التطبيق (يُقبل null — يعمل الطابور في الذاكرة بلا حفظ).
     * @param seriesKey مفتاح المسلسل (عادة SeriesLibrary.Series.key).
     * @param episodes  حلقات المسلسل كما هي من المكتبة (لا تُعدَّل ولا تُلمَس).
     * @return طابور جاهز — لا يُعيد null أبدًا.
     */
    public static BingeQueue forSeries(Context ctx, String seriesKey,
                                       java.util.List<SeriesLibrary.Episode> episodes) {
        List<Item> built = new ArrayList<>();
        SharedPreferences sp = null;
        String key = "";

        try {
            key = normKey(seriesKey);
            sp = prefs(ctx);
            if (episodes != null) {
                // نسخة كاملة من القائمة الأصلية (الموسم ثم الحلقة ثم ts) — لا نلمس قائمة المستدعي
                List<SeriesLibrary.Episode> src = new ArrayList<>(episodes.size());
                for (SeriesLibrary.Episode ep : episodes) {
                    if (ep != null) src.add(ep);
                }
                Collections.sort(src, EPISODE_ORDER);

                for (SeriesLibrary.Episode ep : src) {
                    String url = ep.url == null ? "" : ep.url.trim();
                    // لا حلقات بلا رابط: القائمة الأولية/اليدوية غير قابلة للتشغيل
                    if (url.isEmpty()) continue;

                    Item it = new Item();
                    String name = ep.name == null ? "" : ep.name.trim();
                    it.title = name.isEmpty() ? ep.label() : name;
                    it.url = url;
                    it.season = ep.season;
                    it.episode = ep.episode;
                    it.linkId = ep.linkId;
                    built.add(it);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "forSeries: فشل بناء الطابور", e);
            built.clear();
        }

        int restored = 0;
        try {
            if (sp != null && !key.isEmpty()) restored = sp.getInt(key, 0);
        } catch (Exception e) {
            Log.e(TAG, "forSeries: فشل استرجاع الموضع المحفوظ", e);
            restored = 0;
        }
        // تغيّر طول القائمة بين الجلستين: نُقصّ الموضع بدل أن نرمي أو نخرج عن الحدود
        int start = clampIndex(restored, built.size());
        // وإن اختلف عن المحفوظ نُصحّح القيمة على القرص فلا تبقى فهرسًا خارج الحدود
        if (sp != null && !key.isEmpty() && restored != start) {
            try {
                sp.edit().putInt(key, start).apply();
            } catch (Exception e) {
                Log.e(TAG, "forSeries: فشل تصحيح الموضع المحفوظ", e);
            }
        }

        try {
            Log.d(TAG, "forSeries: key=" + key + " size=" + built.size() + " idx=" + start);
        } catch (Exception ignored) {
        }
        return new BingeQueue(key, sp, built, start);
    }

    /** ترتيب الحلقات: الموسم، ثم رقم الحلقة، ثم ts تصاعديًا (linkId كحسم أخير للثبات). */
    private static final Comparator<SeriesLibrary.Episode> EPISODE_ORDER =
            new Comparator<SeriesLibrary.Episode>() {
                @Override
                public int compare(SeriesLibrary.Episode a, SeriesLibrary.Episode b) {
                    if (a.season != b.season) return Integer.compare(a.season, b.season);
                    if (a.episode != b.episode) return Integer.compare(a.episode, b.episode);
                    if (a.ts != b.ts) return Long.compare(a.ts, b.ts);
                    return Long.compare(a.linkId, b.linkId);
                }
            };

    // ------------------------------------------------------------ التنقّل

    /** الحلقة الحالية، أو null للطابور الفارغ. */
    public synchronized Item current() {
        try {
            if (items.isEmpty()) return null;
            return items.get(clampIndex(pos, items.size()));
        } catch (Exception e) {
            Log.e(TAG, "current فشل", e);
            return null;
        }
    }

    /** الحلقة التالية دون تقديم الموضع، أو null إذا لا يوجد تالٍ. */
    public synchronized Item peekNext() {
        try {
            int next = pos + 1;
            if (next < 0 || next >= items.size()) return null;
            return items.get(next);
        } catch (Exception e) {
            Log.e(TAG, "peekNext فشل", e);
            return null;
        }
    }

    /**
     * يعيد الحلقة التالية ويقدّم الموضع إليها (ويحفظ الموضع).
     * يُعيد null إذا انتهى الطابور — وعندها يبقى الموضع على آخر حلقة بلا تجاوز.
     */
    public synchronized Item advance() {
        try {
            if (items.isEmpty()) return null;
            int next = pos + 1;
            if (next >= items.size()) return null;
            pos = next;
            persist();
            return items.get(pos);
        } catch (Exception e) {
            Log.e(TAG, "advance فشل", e);
            return null;
        }
    }

    /**
     * يرجع خطوة للخلف ويعيد الحلقة السابقة (ويحفظ الموضع).
     * يُعيد null إذا كان الموضع على أول حلقة أو الطابور فارغ — استخدم {@link #current()} حينها.
     */
    public synchronized Item previous() {
        try {
            if (items.isEmpty() || pos <= 0) return null;
            pos = pos - 1;
            persist();
            return items.get(pos);
        } catch (Exception e) {
            Log.e(TAG, "previous فشل", e);
            return null;
        }
    }

    /** الموضع الحالي (0-based). */
    public synchronized int index() {
        return pos;
    }

    /** عدد الحلقات القابلة للتشغيل في الطابور. */
    public synchronized int size() {
        return items.size();
    }

    /** يضع الموضع على فهرس معيّن (يُقصّ للحدود) ويحفظه. */
    public synchronized void setIndex(int i) {
        try {
            pos = clampIndex(i, items.size());
            persist();
        } catch (Exception e) {
            Log.e(TAG, "setIndex فشل", e);
        }
    }

    /** هل يوجد حلقة تالية؟ */
    public synchronized boolean hasNext() {
        try {
            return !items.isEmpty() && (pos + 1) < items.size();
        } catch (Exception e) {
            Log.e(TAG, "hasNext فشل", e);
            return false;
        }
    }

    /** هل الطابور فارغ (لا حلقات قابلة للتشغيل)؟ */
    public synchronized boolean isEmpty() {
        return items.isEmpty();
    }

    /** مفتاح المسلسل المستخدم للحفظ. */
    public String seriesKey() {
        return seriesKey;
    }

    /** نسخة للقراءة فقط من الطابور — لا تُعدّلها. */
    public synchronized List<Item> items() {
        try {
            return Collections.unmodifiableList(new ArrayList<>(items));
        } catch (Exception e) {
            Log.e(TAG, "items فشل", e);
            return Collections.emptyList();
        }
    }

    // ---------------------------------------------------------------- الحفظ

    /**
     * يمحو الموضع المحفوظ لهذا المسلسل ويصفّر الطابور إلى أول حلقة.
     * آمن تمامًا حتى لو كان ctx = null أو المفتاح فارغًا.
     */
    public synchronized void clearProgress(Context ctx) {
        try {
            SharedPreferences target = prefs(ctx);
            if (target == null) target = sp;
            if (target != null && !seriesKey.isEmpty()) {
                target.edit().remove(seriesKey).apply();
            }
        } catch (Exception e) {
            Log.e(TAG, "clearProgress فشل", e);
        } finally {
            pos = 0;
        }
    }

    /** يكتب الموضع — apply() غير معطِّلة فلا تجمّد خيط الواجهة. */
    private void persist() {
        try {
            if (sp != null && !seriesKey.isEmpty()) {
                sp.edit().putInt(seriesKey, pos).apply();
            }
        } catch (Exception e) {
            Log.e(TAG, "persist فشل", e);
        }
    }

    // -------------------------------------------------------------- أدوات

    private static SharedPreferences prefs(Context ctx) {
        try {
            if (ctx == null) return null;
            Context app = ctx.getApplicationContext();
            if (app == null) app = ctx;
            return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        } catch (Exception e) {
            Log.e(TAG, "prefs فشل", e);
            return null;
        }
    }

    /** تطبيع المفتاح — مفتاح فارغ/null يأخذ المفتاح البديل حتى يبقى الحفظ متوافقًا. */
    private static String normKey(String seriesKey) {
        try {
            String k = seriesKey == null ? "" : seriesKey.trim();
            return k.isEmpty() ? FALLBACK_KEY : k;
        } catch (Exception e) {
            return FALLBACK_KEY;
        }
    }

    private static int clampIndex(int i, int size) {
        if (size <= 0) return 0;
        if (i < 0) return 0;
        if (i >= size) return size - 1;
        return i;
    }
}
