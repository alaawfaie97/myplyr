package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.myplyr.mobile.i18n.T;

/**
 * SubtitleStore (ملف جديد) — فهرس ملفات ترجمة خارجية (.srt/.vtt/.ass) من مجلدات محلية،
 * وربطها التلقائي بحلقات المسلسلات، مع ذاكرة إزاحة (تأخير/تقديم) لكل ملف.
 *
 * <p>المبادئ:
 * <ul>
 *   <li>فهرس بالذاكرة (اسم الملف + الموسم + الحلقة + تاريخ التعديل) يُبنى مرة واحدة،
 *       ويُعاد بناؤه فقط عند انتهاء صلاحيته: تغيّر عدد مدخلات المجلدات أو مرور 60 ثانية.</li>
 *   <li><b>لا I/O على خيط الواجهة</b>: أي مسح للقرص يحدث على خيط خلفي (ExecutorService)،
 *       والنتيجة تُنشر كلقطة غير قابلة للتعديل يقرأها findFor/candidatesFor.</li>
 *   <li>المطابقة متشددة عمّدًا: تُرفض أي ترجمة لا يمكن الجزم بأنها لنفس الحلقة
 *       (الصفر خير من ملف ترجمة خطأ).</li>
 * </ul>
 *
 * <p>يعتمد فقط على دوال موجودة مسبقًا (استدعاء لا تعديل): {@link SeriesPrefs#normTitle(String)}
 * و{@link SeriesUtil#extract(String)} و{@link SeriesUtil#cleanForMatch(String)}
 * و{@link LinkStore#autoName(String)}. لا مكتبات جديدة، ولا تعديل أي ملف قائم، ولا مجلد res.
 */
@SuppressWarnings("deprecation")
public class SubtitleStore {

    private static final String TAG = "SubtitleStore";

    // ==================== ثوابت ====================

    /** تخزين الإزاحات: المفتاح = المسار الكامل للملف، القيمة = الإزاحة بالمللي ثانية. */
    private static final String PREFS_OFFSETS = "myplyr_subtitle_offsets";

    /** حدّ الإزاحة المعقول: ±60 ثانية (أي قيمة أكبر تُقصّ قبل التخزين وقبل القراءة). */
    public static final long MAX_OFFSET_MS = 60000L;
    private static final String PREFIX_SCALE = "scale|";

    /** صلاحية الفهرس: بعد هذه المدة يُعاد بناؤه في أول استدعاء (لا مسح في كل استدعاء). */
    private static final long STALE_MS = 60000L;

    /** أقصى عمق بحث داخل المجلدات (3 مستويات تحت الجذر). */
    private static final int MAX_DEPTH = 3;

    /** سقف عدد ملفات الترجمة المفهرسة. */
    private static final int MAX_FILES = 3000;

    // أوزان النقاط — الترتيب مقصود: S01E02/1x02 أقوى من اسم المسلسل، والرقم المجرد أضعف
    private static final int SCORE_EP_EXACT = 60;            // موسم + حلقة مؤكدين من الاسم
    private static final int SCORE_EP_ASK_SEASONLESS = 50;   // الحلقة مطابقة (لا موسم في الطلب ولا في الملف)
    private static final int SCORE_EP_NO_SEASON = 30;        // الحلقة مطابقة والموسم غير مذكور في الملف
    private static final int SCORE_EP_WEAK_SEASON = 25;      // رقم مجرد + موسم مؤكد
    private static final int SCORE_EP_WEAK = 20;             // رقم مجرد مطابق
    private static final int SCORE_EP_WEAK_NO_SEASON = 15;   // رقم مجرد والموسم مجهول
    private static final int SCORE_NO_NUMBERS = 30;          // لا أرقام في الطرفين (يُعامل كعمل كامل)
    private static final int SCORE_TITLE_EXACT = 40;         // اسم المسلسل متطابق تمامًا بعد التطبيع
    private static final int SCORE_TITLE_CONTAINS = 25;      // أحدهما يحتوي الآخر
    private static final int SCORE_TITLE_TOKENS = 15;        // تشابه كلمات ≥ 60%

    /** حدّ الثقة في findFor: أقل من ذلك = لا نتيجة (null) خير من ملف خطأ. */
    private static final int CONFIDENT_MIN = 55;

    // ==================== أنماط أسماء ملفات الترجمة ====================

    /** امتدادات ملفات الترجمة المدعومة (بأي حالة أحرف) — ما عداها يُتجاهل. */
    private static final Pattern P_SUB_EXT = Pattern.compile("(?i)\\.(srt|vtt|ass)$");

    /** لتنظيف الامتداد عند استخراج المفتاح (تشمل صيغًا إضافية غير مفهرسة). */
    private static final Pattern P_ANY_SUB_EXT = Pattern.compile("(?i)\\.(srt|vtt|ass|ssa|sub|smi)$");

    /** امتداد فيديو متبقٍ بعد امتداد الترجمة (مثال: Breaking.Bad.S01E02.mkv.srt). */
    private static final Pattern P_VIDEO_EXT = Pattern.compile("(?i)\\.(mp4|mkv|avi|webm|flv|ts|m3u8|mov|wmv|m4v)$");

    /** S01E02 أو 1x02 — أدلة «صلبة» على الموسم والحلقة. */
    private static final Pattern P_SXE = Pattern.compile(
            "(?i)(?:^|[^0-9a-z])(?:s\\s*(\\d{1,2})\\s*[._\\- ]?\\s*e\\s*(\\d{1,3})|(\\d{1,2})\\s*x\\s*(\\d{1,3}))(?:[^0-9a-z]|$)");

    /** Episode 02 / Ep 02 / E02 — دليل صلب على الحلقة بدون موسم. */
    private static final Pattern P_EPMARK = Pattern.compile(
            "(?i)(?:^|[^0-9a-z])(?:episode|ep|e)\\s*[._\\-]?\\s*(\\d{1,3})(?:[^0-9a-z]|$)");

    /** الحلقة 5 / حلقة 5 / ح 5 — دليل صلب على الحلقة (عربي). */
    private static final Pattern P_ARABIC_EP = Pattern.compile(
            "(?:^|[^\\p{L}\\p{N}])(?:الحلقة|حلقة|ح)\\s*[._\\-]?\\s*(\\d{1,3})(?:[^\\p{L}\\p{N}]|$)");

    /** Season 3 / الموسم 3 — دليل «لين» على الموسم: يُساعد عند التطابق فقط، ولا يُرفض الملف عند اختلافه. */
    private static final Pattern P_SEASON_FULL = Pattern.compile(
            "(?i)(?:^|[^0-9a-z])(?:season|الموسم|موسم)\\s*[._\\-]?\\s*(\\d{1,2})(?:[^0-9a-z]|$)");

    /** S 3 (بدون رقم حلقة) — دليل لين على الموسم. */
    private static final Pattern P_SEASON_SHORT = Pattern.compile(
            "(?i)(?:^|[^0-9a-z])s\\s*[._\\-]?\\s*(\\d{1,2})(?:[^0-9a-z]|$)");

    /** رقم مجرد (1-3 خانات) لا يتبعه حرف/رقم — أضعف دليل على الحلقة. */
    private static final Pattern P_BARE_NUM = Pattern.compile(
            "(?:^|[^\\p{L}\\p{N}])(\\d{1,3})(?![\\p{L}\\p{N}])");

    /** ضوضاء شائعة (دقة/كودك/سنة) تُزال قبل تحليل الأرقام حتى لا تُحسب حلقة. */
    private static final Pattern P_NOISE = Pattern.compile(
            "(?i)\\b(2160p|1080p|720p|480p|360p|4k|8k|hdr|sdr|x264|x265|h264|h265|hevc|avc|aac|ac3|dts|"
                    + "web[-_.]?dl|webrip|bluray|blu[-_.]?ray|bdrip|brrip|hdrip|dvdrip|hdtv|proper|repack|"
                    + "subs?|subtitle|subtitles)\\b|\\b(19|20)\\d{2}\\b");

    /** أرقام مجردة (الحلقة/الموسم) تُحذف لاستخراج مفتاح الاسم الصافي. */
    private static final Pattern P_BARE_RUN = Pattern.compile("\\b\\d{1,3}\\b");

    /** علامات لغة/نوع ترجمة تُحذف من نهاية الاسم (بعد رقم الحلقة أو كآخر رمز فقط). */
    private static final Set<String> LANG_TOKENS = new HashSet<>(Arrays.asList(
            "ar", "ara", "arabic", "arabe", "arab", "عربي", "عربية", "مترجم", "مترجمة", "ترجمة",
            "en", "eng", "english", "anglais", "fr", "fre", "fra", "french",
            "es", "spa", "spanish", "esp", "fa", "per", "persian", "farsi",
            "ur", "urd", "urdu", "tr", "tur", "turkish", "he", "heb", "hebrew",
            "forced", "sdh", "multi", "dual"));

    // ==================== الواجهة العامة ====================

    /** نتيجة مطابقة واحدة: الملف + النقاط + سبب الاختيار (للتشخيص). */
    public static class Hit {
        public java.io.File file;
        public int score;
        public String reason;
    }

    private static volatile SubtitleStore instance;

    public static SubtitleStore get(Context ctx) {
        if (ctx == null) throw new IllegalArgumentException("SubtitleStore.get: ctx == null");
        SubtitleStore s = instance;
        if (s == null) {
            synchronized (SubtitleStore.class) {
                s = instance;
                if (s == null) {
                    s = new SubtitleStore(ctx.getApplicationContext());
                    instance = s;
                }
            }
        }
        return s;
    }

    /** إعادة بناء الفهرس على خيط خلفي، وonDone يُنفَّذ على الخيط الرئيسي بعد انتهاء البناء. */
    public void rescanAsync(Runnable onDone) {
        try {
            boolean started = building.compareAndSet(false, true);
            synchronized (pendingLock) {
                if (onDone != null) pendingDone.add(onDone);
            }
            if (!started) {
                // مسح جارٍ بالفعل — سننادي onDone عند انتهائه (لا نطلق مسحين متوازيين)
                Log.i(TAG, "rescanAsync: مسح جارٍ، سيُنفَّذ الطلب بعده");
                return;
            }
            EXECUTOR.execute(() -> {
                try {
                    buildIndex();
                } catch (Throwable t) {
                    Log.e(TAG, "rescanAsync/بناء الفهرس: " + t, t);
                } finally {
                    building.set(false);
                    List<Runnable> callbacks;
                    synchronized (pendingLock) {
                        callbacks = new ArrayList<>(pendingDone);
                        pendingDone.clear();
                    }
                    for (Runnable r : callbacks) {
                        try {
                            MAIN.post(r);
                        } catch (Throwable t) {
                            Log.w(TAG, "onDone: " + t);
                        }
                    }
                }
            });
        } catch (Throwable t) {
            Log.e(TAG, "rescanAsync: " + t, t);
            if (onDone != null) {
                try {
                    MAIN.post(onDone);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /**
     * أفضل ملف ترجمة لحلقة: title=اسم الحلقة كما بالمكتبة/الرابط، season/episode أرقام (0 = غير معروفة).
     * يعيد null إن لم توجد مطابقة واثقة (لا يُرجع ملف حلقة أخرى لمجرد تشابه الاسم).
     */
    public Hit findFor(String title, int season, int episode) {
        try {
            List<Hit> all = candidatesFor(title, season, episode);
            for (Hit h : all) {
                if (h != null && h.score >= CONFIDENT_MIN) return h;
            }
        } catch (Throwable t) {
            Log.e(TAG, "findFor: " + t, t);
        }
        return null;
    }

    /** كل المطابقات الممكنة مرتّبة تنازليًا بالنقاط (الأحدث تعديلًا يفوز عند التعادل). */
    public java.util.List<Hit> candidatesFor(String title, int season, int episode) {
        List<Hit> out = new ArrayList<>();
        try {
            ensureFresh();
            List<Entry> snap = snapshot();
            if (snap.isEmpty()) return out;

            String rawTitle = title == null ? "" : title.trim();
            boolean isUrl = isUrl(rawTitle);
            String qBase = cleanBaseName(isUrl ? safeAutoName(rawTitle) : rawTitle);

            // الموسم/الحلقة: من الوسائط، وإن كانت صفرًا من اسم العنوان نفسه (قد يحمل S01E02)
            SeriesUtil.ExtractedInfo qi = SeriesUtil.extract(rawTitle);
            int qSeason = season > 0 ? season : (qi != null && qi.seasonNum > 0 ? qi.seasonNum : 0);
            int qEpisode = episode > 0 ? episode : (qi != null && qi.episodeNum > 0 ? qi.episodeNum : 0);

            // مفاتيح الطلب: مفتاح المكتبة، الاسم المطبَّع، والاسم بعد حذف الأرقام المجردة
            List<String> qKeys = new ArrayList<>();
            List<List<String>> qTokens = new ArrayList<>();
            String qKey = qi != null && qi.seriesKey != null ? qi.seriesKey : "";
            if (qKey.isEmpty()) qKey = normKey(qBase);
            addQueryKey(qKeys, qTokens, qKey);
            if (!isUrl) addQueryKey(qKeys, qTokens, SeriesPrefs.normTitle(qBase));
            addQueryKey(qKeys, qTokens, numLessKey(qBase));
            if (qKeys.isEmpty()) return out; // لا اسم للمطابقة → لا نتيجة

            List<Row> rows = new ArrayList<>();
            for (Entry e : snap) {
                try {
                    if (e.ambiguous) continue; // أرقام متعددة محتملة في الاسم → غير موثوق
                    int titleScore = 0;
                    for (int i = 0; i < qKeys.size(); i++) {
                        titleScore = Math.max(titleScore, entryTitleScore(qKeys.get(i), qTokens.get(i), e));
                    }
                    if (titleScore <= 0) continue; // لا علاقة بين اسم الملف واسم الطلب

                    StringBuilder numDesc = new StringBuilder();
                    int numScore = numberScore(qSeason, qEpisode, e, numDesc);
                    if (numScore < 0) continue; // حلقة/موسم مختلف → يُرفض

                    int score = titleScore + numScore;
                    String reason = numDesc + " • " + titleDesc(titleScore) + " • " + score + T.tr(" نقطة", " pt");
                    rows.add(new Row(e, score, reason));
                } catch (Throwable t) {
                    Log.w(TAG, "candidatesFor/مطابقة: " + t);
                }
            }

            Collections.sort(rows, ROW_ORDER);
            for (Row r : rows) {
                Hit h = new Hit();
                h.file = r.entry.file;
                h.score = r.score;
                h.reason = r.reason;
                out.add(h);
            }
        } catch (Throwable t) {
            Log.e(TAG, "candidatesFor: " + t, t);
        }
        return out;
    }

    /** حفظ إزاحة الترجمة (بالمللي ثانية) مقصوصة على ±60 ثانية. */
    public void setOffsetMs(java.io.File f, long offsetMs) {
        try {
            if (f == null) return;
            long v = clampOffset(offsetMs);
            offsetsPrefs.edit().putLong(f.getAbsolutePath(), v).apply();
            Log.i(TAG, "إزاحة محفوظة: " + f.getName() + " = " + v + "ms");
        } catch (Throwable t) {
            Log.e(TAG, "setOffsetMs: " + t, t);
        }
    }

    /** قراءة إزاحة الترجمة، 0 عند غياب أي إزاحة محفوظة (أو عند خطأ). */
    public long getOffsetMs(java.io.File f) {
        try {
            if (f == null) return 0L;
            return clampOffset(offsetsPrefs.getLong(f.getAbsolutePath(), 0L));
        } catch (Throwable t) {
            Log.e(TAG, "getOffsetMs: " + t, t);
            return 0L;
        }
    }

    /** حفظ معامل تصحيح سرعة الإطارات (FPS Drift Scale) لملف ترجمة محدد. */
    public void setScaleFactor(java.io.File f, double scaleFactor) {
        try {
            if (f == null) return;
            double v = SubtitleOffsetRenderersFactory.SubtitleOffsetState.clampScaleFactor(scaleFactor);
            offsetsPrefs.edit().putString(PREFIX_SCALE + f.getAbsolutePath(), Double.toString(v)).apply();
        } catch (Throwable t) {
            Log.e(TAG, "setScaleFactor: " + t, t);
        }
    }

    /** قراءة معامل تصحيح سرعة الإطارات (1.0 عند عدم الضبط). */
    public double getScaleFactor(java.io.File f) {
        try {
            if (f == null) return SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
            String raw = offsetsPrefs.getString(PREFIX_SCALE + f.getAbsolutePath(), null);
            if (raw == null || raw.isEmpty()) {
                return SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
            }
            return SubtitleOffsetRenderersFactory.SubtitleOffsetState.clampScaleFactor(Double.parseDouble(raw));
        } catch (Throwable t) {
            Log.e(TAG, "getScaleFactor: " + t, t);
            return SubtitleOffsetRenderersFactory.SubtitleOffsetState.SCALE_DEFAULT;
        }
    }

    /** يتحقق مما إذا كان لهذا الملف معامل سرعة محفوظ صراحةً. */
    public boolean hasSavedScaleFactor(java.io.File f) {
        try {
            return f != null && offsetsPrefs.contains(PREFIX_SCALE + f.getAbsolutePath());
        } catch (Throwable t) {
            return false;
        }
    }

    /** يسجّل أن ملف الفيديو المحلي دُمجت بداخله ترجمة مخبوزة التوقيت والسرعة لمنع مضاعفة معامل المسلسل. */
    public void markVideoHasBakedSubtitle(java.io.File videoFile) {
        try {
            if (videoFile == null) return;
            offsetsPrefs.edit().putBoolean("baked_vid|" + videoFile.getAbsolutePath(), true).apply();
        } catch (Throwable ignored) {
        }
    }

    /** يتحقق مما إذا كان ملف الفيديو المحلي يحتوي على ترجمة مخبوزة التوقيت مسبقاً. */
    public boolean hasVideoBakedSubtitle(java.io.File videoFile) {
        try {
            return videoFile != null && offsetsPrefs.getBoolean("baked_vid|" + videoFile.getAbsolutePath(), false);
        } catch (Throwable t) {
            return false;
        }
    }

    /** عدد ملفات الترجمة في الفهرس الحالي (0 قبل أول بناء). */
    public int indexedCount() {
        try {
            synchronized (lock) {
                return index == null ? 0 : index.size();
            }
        } catch (Throwable t) {
            Log.e(TAG, "indexedCount: " + t, t);
            return 0;
        }
    }

    /** المجلدات المفحوصة فعليًا في آخر مسح (وقبل أول مسح: المجلدات الموجودة حاليًا). */
    public java.util.List<java.io.File> roots() {
        try {
            synchronized (lock) {
                if (scannedRoots != null && !scannedRoots.isEmpty()) return new ArrayList<>(scannedRoots);
            }
            return computeRoots();
        } catch (Throwable t) {
            Log.e(TAG, "roots: " + t, t);
            return new ArrayList<>();
        }
    }

    // ==================== الحالة الداخلية ====================

    private final Context appCtx;
    private final SharedPreferences offsetsPrefs;

    private final Object lock = new Object();
    /** لقطة الفهرس الحالية (لا تُعدَّل بعد البناء). null = لم يُبنَ بعد. */
    private List<Entry> index;
    /** المجلدات التي فُحصت فعليًا. */
    private List<File> scannedRoots = new ArrayList<>();
    /** عدد مدخلات كل جذر عند آخر مسح — لكشف التغيّر دون مسح كامل. */
    private int[] rootEntryCounts = new int[0];
    private long lastScanAt = 0L;

    private final Object pendingLock = new Object();
    private final List<Runnable> pendingDone = new ArrayList<>();
    private final AtomicBoolean building = new AtomicBoolean(false);

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final Comparator<Row> ROW_ORDER = (a, b) -> {
        if (a.score != b.score) return b.score - a.score;
        long d = b.entry.modified - a.entry.modified; // الأحدث تعديلًا يفوز عند التعادل
        if (d != 0) return d > 0 ? 1 : -1;
        return a.entry.file.getName().compareToIgnoreCase(b.entry.file.getName());
    };

    private SubtitleStore(Context appCtx) {
        this.appCtx = appCtx;
        this.offsetsPrefs = appCtx.getSharedPreferences(PREFS_OFFSETS, Context.MODE_PRIVATE);
    }

    /** صف مؤقت للترتيب (Hit نفسه لا يحمل تاريخ التعديل). */
    private static final class Row {
        final Entry entry;
        final int score;
        final String reason;

        Row(Entry entry, int score, String reason) {
            this.entry = entry;
            this.score = score;
            this.reason = reason;
        }
    }

    /** مدخل فهرس واحد. */
    private static final class Entry {
        final File file;
        final String seriesKey;   // SeriesUtil.extract(...).seriesKey
        final String altKey;      // normTitle للاسم الكامل (يحتفظ بالأرقام: The 100)
        final String numLessKey;  // مفتاح الاسم بعد حذف الأرقام المجردة (الهيبة - 5 → الهيبه)
        final int season;         // 0 = غير معروف
        final boolean hasSeason;  // موسم مؤكد من S01/1x02
        final int softSeason;     // موسم من Season 3 (دليل لين)
        final boolean hasSoftSeason;
        final int episode;        // 0 = غير معروف
        final boolean hasEpisode;
        final boolean strongNumber; // الرقم جاء من S01E02 / 1x02 / Ep 02 / الحلقة 02
        final boolean ambiguous;    // الاسم غير موثوق (أرقام متعددة أو ترجمة موسم كامل)
        final long modified;

        Entry(File file, String seriesKey, String altKey, String numLessKey,
              int season, boolean hasSeason, int softSeason, boolean hasSoftSeason,
              int episode, boolean hasEpisode, boolean strongNumber, boolean ambiguous, long modified) {
            this.file = file;
            this.seriesKey = seriesKey;
            this.altKey = altKey;
            this.numLessKey = numLessKey;
            this.season = season;
            this.hasSeason = hasSeason;
            this.softSeason = softSeason;
            this.hasSoftSeason = hasSoftSeason;
            this.episode = episode;
            this.hasEpisode = hasEpisode;
            this.strongNumber = strongNumber;
            this.ambiguous = ambiguous;
            this.modified = modified;
        }
    }

    // ==================== إدارة الفهرس ====================

    private List<Entry> snapshot() {
        synchronized (lock) {
            return index == null ? new ArrayList<>() : index;
        }
    }

    /** يتأكد أن الفهرس حديث: على الخيط الرئيسي يطلق بناءً خلفيًا فقط، وعلى خيط خلفي يبني مباشرة. */
    private void ensureFresh() {
        try {
            long now = System.currentTimeMillis();
            boolean needs;
            synchronized (lock) {
                needs = (index == null) || (now - lastScanAt > STALE_MS);
            }
            if (!needs && !isMainThread()) {
                needs = rootsChanged(); // فحص سطحي سريع (I/O) — لا يُنفَّذ على خيط الواجهة
            }
            if (!needs) return;

            if (isMainThread()) {
                // ممنوع مسح القرص على خيط الواجهة: نُطلق البناء ونستخدم اللقطة الحالية
                rescanAsync(null);
            } else {
                buildIndex();
            }
        } catch (Throwable t) {
            Log.w(TAG, "ensureFresh: " + t);
        }
    }

    /** هل تغيّر عدد مدخلات المجلدات الجذرية؟ (فحص سطحي، يُستدعى من خيط خلفي فقط) */
    private boolean rootsChanged() {
        try {
            List<File> rs;
            int[] counts;
            synchronized (lock) {
                rs = scannedRoots;
                counts = rootEntryCounts;
            }
            if (rs == null || rs.isEmpty()) return true;
            if (counts == null || counts.length != rs.size()) return true;
            for (int i = 0; i < rs.size(); i++) {
                if (countEntries(rs.get(i)) != counts[i]) return true;
            }
            return false;
        } catch (Throwable t) {
            Log.w(TAG, "rootsChanged: " + t);
            return false;
        }
    }

    /** بناء الفهرس كاملًا — يُنفَّذ على خيط خلفي حصرًا. */
    private void buildIndex() {
        try {
            List<File> rs = computeRoots();
            List<Entry> out = new ArrayList<>();
            Set<String> visitedDirs = new HashSet<>();
            int[] budget = new int[]{MAX_FILES};
            for (File r : rs) {
                if (budget[0] <= 0) break;
                scanDir(r, 0, out, budget, visitedDirs);
            }
            int[] counts = new int[rs.size()];
            for (int i = 0; i < rs.size(); i++) counts[i] = countEntries(rs.get(i));

            synchronized (lock) {
                index = out;
                scannedRoots = rs;
                rootEntryCounts = counts;
                lastScanAt = System.currentTimeMillis();
            }
            Log.i(TAG, "فهرس الترجمات: " + out.size() + " ملف من " + rs.size() + " مجلد");
        } catch (Throwable t) {
            Log.e(TAG, "buildIndex: " + t, t);
        }
    }

    /** مسح مجلد بشكل تكراري مع حدّ العمق والسقف. */
    private void scanDir(File dir, int depth, List<Entry> out, int[] budget, Set<String> visitedDirs) {
        if (dir == null || budget[0] <= 0 || depth > MAX_DEPTH) return;
        try {
            String key = dir.getAbsolutePath();
            if (!visitedDirs.add(key)) return; // حماية من الدوران/التكرار
            File[] kids = dir.listFiles();
            if (kids == null) return;
            Arrays.sort(kids, (a, b) -> {
                String na = a == null ? "" : a.getName();
                String nb = b == null ? "" : b.getName();
                return na.compareToIgnoreCase(nb);
            });
            for (File f : kids) {
                if (budget[0] <= 0) return;
                if (f == null) continue;
                try {
                    String n = f.getName();
                    if (n.startsWith(".")) continue; // ملفات/مجلدات مخفية
                    if (f.isDirectory()) {
                        scanDir(f, depth + 1, out, budget, visitedDirs);
                        continue;
                    }
                    if (!P_SUB_EXT.matcher(n).find()) continue; // غير ترجمة → يُتجاهل
                    if (f.length() <= 0) continue;              // ملف فارغ
                    Entry e = makeEntry(f);
                    if (e != null) {
                        out.add(e);
                        budget[0]--;
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "تخطي ملف: " + t);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "scanDir(" + dir + "): " + t);
        }
    }

    /** المجلدات المفحوصة: فقط ما هو موجود فعلًا. */
    private List<File> computeRoots() {
        List<File> out = new ArrayList<>();
        try {
            File ext = appCtx.getExternalFilesDir(null);
            addRoot(out, ext, "Subtitles");
            addRoot(out, ext, "Download");
            addRoot(out, appCtx.getFilesDir(), "subtitles");
            try {
                File pub = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                addRoot(out, pub, "Subtitles");
            } catch (Throwable t) {
                Log.w(TAG, "مجلد التنزيلات العام غير متاح: " + t);
            }
        } catch (Throwable t) {
            Log.e(TAG, "computeRoots: " + t, t);
        }
        return out;
    }

    private void addRoot(List<File> out, File parent, String name) {
        try {
            if (parent == null || name == null) return;
            addRoot(out, new File(parent, name));
        } catch (Throwable t) {
            Log.w(TAG, "addRoot: " + t);
        }
    }

    private void addRoot(List<File> out, File dir) {
        try {
            if (dir == null) return;
            if (!dir.exists() || !dir.isDirectory() || !dir.canRead()) return;
            String p = dir.getAbsolutePath();
            for (File x : out) {
                if (x != null && p.equals(x.getAbsolutePath())) return;
            }
            out.add(dir);
        } catch (Throwable t) {
            Log.w(TAG, "addRoot: " + t);
        }
    }

    private int countEntries(File dir) {
        try {
            if (dir == null) return 0;
            File[] kids = dir.listFiles();
            return kids == null ? 0 : kids.length;
        } catch (Throwable t) {
            return 0;
        }
    }

    // ==================== بناء المدخلات ====================

    private Entry makeEntry(File f) {
        try {
            long mod = f.lastModified();
            if (mod <= 0) return null; // ملف غير مقروء/اختفت
            String base = cleanBaseName(f.getName());

            NumInfo ni = parseNumbers(base);
            return new Entry(f, seriesKeyOf(base), SeriesPrefs.normTitle(base), numLessKey(base),
                    ni.season, ni.hasSeason, ni.softSeason, ni.hasSoftSeason,
                    ni.episode, ni.hasEpisode, ni.strong, ni.ambiguous, mod);
        } catch (Throwable t) {
            Log.w(TAG, "makeEntry: " + t);
            return null;
        }
    }

    /** تنظيف اسم الملف: إزالة الامتداد (ترجمة ثم فيديو) ثم الضوضاء ثم علامات اللغة من النهاية. */
    private static String cleanBaseName(String raw) {
        try {
            if (raw == null) return "";
            String s = raw.trim();
            // نزيل الامتداد دون ترك مسافة حتى يعمل تنظيف امتداد الفيديو المزدوج (x.mkv.srt)
            s = P_ANY_SUB_EXT.matcher(s).replaceFirst("").trim();
            s = P_VIDEO_EXT.matcher(s).replaceFirst("").trim();
            s = s.replace('.', ' ').replace('_', ' ');
            s = P_NOISE.matcher(s).replaceAll(" ");
            s = stripLangMarkers(s);
            s = s.replaceAll("\\s+", " ").trim();
            return s;
        } catch (Throwable t) {
            return raw == null ? "" : raw;
        }
    }

    /**
     * يحذف علامات اللغة من الاسم: كل علامة تقع بعد آخر رقم، أو آخر رمز فقط إن لم يوجد أي رقم
     * (حتى لا نُشوّه عنوانًا مثل «The English Patient»).
     */
    private static String stripLangMarkers(String s) {
        try {
            if (s == null || s.trim().isEmpty()) return "";
            String[] parts = s.split("\\s+");
            int lastNumIdx = -1;
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].matches(".*\\d.*")) lastNumIdx = i;
            }
            List<String> keep = new ArrayList<>();
            for (int i = 0; i < parts.length; i++) {
                String p = parts[i];
                if (p.isEmpty()) continue;
                String t = p.toLowerCase(Locale.ROOT).replaceAll("^[^\\p{L}]+|[^\\p{L}]+$", "");
                boolean isLang = !t.isEmpty() && LANG_TOKENS.contains(t);
                if (isLang) {
                    if (lastNumIdx >= 0 && i > lastNumIdx) continue;      // بعد رقم الحلقة → علامة لغة
                    if (lastNumIdx < 0 && i == parts.length - 1) continue; // بلا أرقام → آخر رمز فقط
                }
                keep.add(p);
            }
            StringBuilder sb = new StringBuilder();
            for (String k : keep) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(k);
            }
            return sb.toString().trim();
        } catch (Throwable t) {
            return s == null ? "" : s;
        }
    }

    private static boolean isUrl(String s) {
        if (s == null) return false;
        return s.regionMatches(true, 0, "http://", 0, 7)
                || s.regionMatches(true, 0, "https://", 0, 8)
                || s.contains("://");
    }

    private static String safeAutoName(String url) {
        try {
            String n = LinkStore.autoName(url);
            return n == null ? "" : n;
        } catch (Throwable t) {
            Log.w(TAG, "autoName: " + t);
            return "";
        }
    }

    /** مفتاح الاسم الموحّد (نفس دالة مطابقة المكتبة) مع بديل عند الفراغ. */
    private static String normKey(String base) {
        try {
            String k = SeriesUtil.cleanForMatch(base);
            if (k == null || k.isEmpty()) k = SeriesPrefs.normTitle(base);
            return k == null ? "" : k;
        } catch (Throwable t) {
            return "";
        }
    }

    /** مفتاح التجميع عبر SeriesUtil.extract (يستخدمه فهرس الاشتراك/المكتبة). */
    private static String seriesKeyOf(String base) {
        try {
            SeriesUtil.ExtractedInfo i = SeriesUtil.extract(base);
            String k = i != null ? i.seriesKey : null;
            if (k == null || k.isEmpty()) k = normKey(base);
            return k == null ? "" : k;
        } catch (Throwable t) {
            return "";
        }
    }

    /** مفتاح الاسم بعد حذف الأرقام المجردة (الهيبة - 5 → الهيبه) لالتقاط أنماط «المسلسل 05.srt». */
    private static String numLessKey(String base) {
        try {
            if (base == null) return "";
            return normKey(P_BARE_RUN.matcher(base).replaceAll(" "));
        } catch (Throwable t) {
            return "";
        }
    }

    private static void addQueryKey(List<String> keys, List<List<String>> toks, String key) {
        try {
            if (key == null || key.isEmpty()) return;
            if (keys.contains(key)) return;
            keys.add(key);
            toks.add(tokens(key));
        } catch (Throwable t) {
            Log.w(TAG, "addQueryKey: " + t);
        }
    }

    // ==================== تحليل أرقام الموسم/الحلقة ====================

    private static final class NumInfo {
        int season = 0;
        boolean hasSeason = false;
        int softSeason = 0;
        boolean hasSoftSeason = false;
        int episode = 0;
        boolean hasEpisode = false;
        boolean strong = false;   // رقم صريح (مُعلَّم) لا رقم مجرد
        boolean ambiguous = false;
    }

    private static NumInfo parseNumbers(String name) {
        NumInfo n = new NumInfo();
        try {
            if (name == null || name.trim().isEmpty()) return n;
            String s = name;

            // 1) S01E02 / 1x02 — أقوى دليل
            Matcher m = P_SXE.matcher(s);
            if (m.find()) {
                int a;
                int b;
                if (m.group(1) != null) {
                    a = parseInt(m.group(1));
                    b = parseInt(m.group(2));
                } else {
                    a = parseInt(m.group(3));
                    b = parseInt(m.group(4));
                }
                if (a > 0 && b > 0) {
                    n.season = a;
                    n.hasSeason = true;
                    n.episode = b;
                    n.hasEpisode = true;
                    n.strong = true;
                    return n;
                }
            }

            // 2) موسم «لين» (Season 3 / S 3 / الموسم 3) — يساعد ولا يضر
            Matcher ms = P_SEASON_FULL.matcher(s);
            if (ms.find()) {
                int v = parseInt(ms.group(1));
                if (v > 0) {
                    n.softSeason = v;
                    n.hasSoftSeason = true;
                }
            } else {
                Matcher ms2 = P_SEASON_SHORT.matcher(s);
                if (ms2.find()) {
                    int v = parseInt(ms2.group(1));
                    if (v > 0) {
                        n.softSeason = v;
                        n.hasSoftSeason = true;
                    }
                }
            }

            // 3) رقم الحلقة: Ep 02 / Episode 02 / E02
            Matcher m1 = P_EPMARK.matcher(s);
            if (m1.find()) {
                int e = parseInt(m1.group(1));
                if (e > 0) {
                    n.episode = e;
                    n.hasEpisode = true;
                    n.strong = true;
                    return n;
                }
            }

            // 4) رقم الحلقة بالعربية: الحلقة 5 / حلقة 5 / ح 5
            Matcher m2 = P_ARABIC_EP.matcher(s);
            if (m2.find()) {
                int e = parseInt(m2.group(1));
                if (e > 0) {
                    n.episode = e;
                    n.hasEpisode = true;
                    n.strong = true;
                    return n;
                }
            }

            // 5) رقم مجرد: يُقبل فقط إن كان وحيدًا (وإلا فالاسم غير موثوق)
            Matcher m3 = P_BARE_NUM.matcher(s);
            TreeSet<Integer> nums = new TreeSet<>();
            while (m3.find()) {
                int v = parseInt(m3.group(1));
                if (v > 0) nums.add(v);
            }
            if (nums.size() == 1) {
                int v = nums.first();
                if (n.hasSoftSeason && v == n.softSeason) {
                    // ملف «موسم كامل» مثل Show.S01.srt — لا يحمل رقم حلقة، فاستخدامه مع حلقة بعينها خطأ
                    n.ambiguous = true;
                } else {
                    n.episode = v;
                    n.hasEpisode = true;
                    n.strong = false;
                }
            } else if (nums.size() > 1) {
                n.ambiguous = true;
            }
            return n;
        } catch (Throwable t) {
            Log.w(TAG, "parseNumbers: " + t);
            return n;
        }
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable t) {
            return 0;
        }
    }

    // ==================== المطابقة ====================

    /** أدلة الأرقام: -1 = رفض نهائي (حلقة/موسم مختلف)، وإلا نقاط موجبة. */
    private static int numberScore(int qSeason, int qEpisode, Entry e, StringBuilder desc) {
        if (e == null) return -1;

        if (qEpisode <= 0) {
            if (e.hasEpisode) {
                desc.append(T.tr("الملف مخصّص لحلقة محددة والطلب بلا رقم حلقة", "The file targets a specific episode but the request has no episode number"));
                return -1;
            }
            desc.append(T.tr("لا أرقام موسم/حلقة في الطرفين", "No season/episode numbers on either side"));
            return SCORE_NO_NUMBERS;
        }

        if (!e.hasEpisode) {
            desc.append(T.tr("لا رقم حلقة في اسم ملف الترجمة", "No episode number in the subtitle file name"));
            return -1;
        }
        if (e.episode != qEpisode) {
            desc.append(T.tr("رقم حلقة مختلف (", "Different episode number (")).append(e.episode).append(" ≠ ").append(qEpisode).append(")");
            return -1;
        }

        if (e.hasSeason) {
            if (qSeason > 0 && e.season != qSeason) {
                desc.append(T.tr("موسم مختلف (S", "Different season (S")).append(e.season).append(" ≠ S").append(qSeason).append(")");
                return -1;
            }
            desc.append(e.strongNumber ? T.tr("S/E مطابق", "S/E match") : T.tr("رقم الحلقة مطابق (موسم مؤكد)", "Episode number matches (season confirmed)"));
            return e.strongNumber ? SCORE_EP_EXACT : SCORE_EP_WEAK_SEASON;
        }

        if (e.hasSoftSeason && qSeason > 0 && e.softSeason == qSeason) {
            desc.append(e.strongNumber ? T.tr("الحلقة مطابقة والموسم مؤكَّد من الاسم", "Episode matches and the season is confirmed from the name") : T.tr("رقم مجرد مطابق وموسم مؤكَّد", "Bare number matches and the season is confirmed"));
            return e.strongNumber ? SCORE_EP_EXACT : SCORE_EP_WEAK_SEASON;
        }

        if (qSeason > 0) {
            desc.append(e.strongNumber
                    ? T.tr("رقم الحلقة مطابق (الموسم غير مذكور في الملف)", "Episode number matches (season not stated in the file)")
                    : T.tr("رقم مجرد مطابق (الموسم غير مذكور في الملف)", "Bare number matches (season not stated in the file)"));
            return e.strongNumber ? SCORE_EP_NO_SEASON : SCORE_EP_WEAK_NO_SEASON;
        }

        desc.append(e.strongNumber
                ? T.tr("رقم الحلقة مطابق (لا موسم في الطلب ولا في الملف)", "Episode number matches (no season in the request or the file)")
                : T.tr("رقم مجرد مطابق (لا موسم)", "Bare number matches (no season)"));
        return e.strongNumber ? SCORE_EP_ASK_SEASONLESS : SCORE_EP_WEAK;
    }

    private static int entryTitleScore(String qKey, List<String> qTokens, Entry e) {
        if (e == null) return 0;
        int best = oneTitleScore(qKey, qTokens, e.seriesKey);
        if (e.altKey != null && !e.altKey.isEmpty()) best = Math.max(best, oneTitleScore(qKey, qTokens, e.altKey));
        if (e.numLessKey != null && !e.numLessKey.isEmpty()) best = Math.max(best, oneTitleScore(qKey, qTokens, e.numLessKey));
        return best;
    }

    /** مطابقة عنوان واحد: تام > احتواء > تشابه كلمات. 0 = لا علاقة. */
    private static int oneTitleScore(String qKey, List<String> qTokens, String fKey) {
        try {
            if (qKey == null || qKey.isEmpty() || fKey == null || fKey.isEmpty()) return 0;
            if (qKey.equals(fKey)) return SCORE_TITLE_EXACT;

            String sh = qKey.length() <= fKey.length() ? qKey : fKey;
            String lg = qKey.length() <= fKey.length() ? fKey : qKey;
            if (sh.length() >= 3 && lg.contains(sh)) return SCORE_TITLE_CONTAINS;

            List<String> fTokens = tokens(fKey);
            int min = Math.min(qTokens.size(), fTokens.size());
            if (min < 2) return 0; // رمز واحد لا يكفي للحكم بالتشابه
            int common = 0;
            for (String t : qTokens) {
                if (fTokens.contains(t)) common++;
            }
            if (common >= 2 && (common * 100) / min >= 60) return SCORE_TITLE_TOKENS;
            return 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static List<String> tokens(String key) {
        List<String> out = new ArrayList<>();
        try {
            if (key == null || key.isEmpty()) return out;
            for (String t : key.split("\\s+")) {
                if (!t.isEmpty()) out.add(t);
            }
        } catch (Throwable t) {
            Log.w(TAG, "tokens: " + t);
        }
        return out;
    }

    private static String titleDesc(int titleScore) {
        if (titleScore >= SCORE_TITLE_EXACT) return T.tr("الاسم: تطابق تام", "Title: exact match");
        if (titleScore >= SCORE_TITLE_CONTAINS) return T.tr("الاسم: يحتوي اسم المسلسل", "Title: contains the series name");
        return T.tr("الاسم: تشابه كلمات", "Title: word similarity");
    }

    // ==================== أدوات ====================

    private static long clampOffset(long v) {
        if (v > MAX_OFFSET_MS) return MAX_OFFSET_MS;
        if (v < -MAX_OFFSET_MS) return -MAX_OFFSET_MS;
        return v;
    }

    private static boolean isMainThread() {
        try {
            Looper me = Looper.myLooper();
            return me != null && me == Looper.getMainLooper();
        } catch (Throwable t) {
            return true; // عند الشك نعتبره خيط الواجهة فلا نمسح القرص
        }
    }
}
