package com.myplyr.mobile;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * v7.12.13: «حضّر القوائم» — تنزيل كتالوج الاشتراك مرة واحدة وتخزينه في الجهاز.
 *
 * طلب علاء (2026-10-10): «حمّلي القائمة مرة وحدة وأدرجها لأن آلية التحديث وجلب
 * القائمة ماهي واضحة وماعم تشتغل».
 *
 * السبب الحقيقي وراء عدم وضوحها: لوحة المزوّد **تتجاهل &limit/&start** وترسل
 * الكتالوج كاملاً في كل طلب (96MB للمسلسلات، قيس فعلياً)، فكل محاولة «جلب
 * قائمة» تبدو بطيئة أو فاشلة بلا سبب ظاهر. هنا نُحضّر فهرساً محلياً كاملاً لكل
 * قسم مرة واحدة (القراءة المتدفّقة في IptvApiClient تجعل الطلب الواحد كافياً
 * بذاكرة ثابتة)، ثم يخدم البحث والقوائم من الجهاز فوراً وبلا شبكة.
 */
public final class IptvCatalogPrep {

    private static final String TAG = "IptvCatalogPrep";

    /** الأقسام بالترتيب الذي نُحضّرها به: المسلسلات أولاً (الأثقل، 63,705 عنصراً). */
    public static final String[] SECTIONS = {"series", "vod", "live"};

    private IptvCatalogPrep() {
    }

    /** حالة قسم واحد بعد التحضير. */
    public static final class SectionStatus {
        public final String section;
        public final int count;
        public final long builtAt;
        public final boolean partial;

        SectionStatus(String section, int count, long builtAt, boolean partial) {
            this.section = section;
            this.count = count;
            this.builtAt = builtAt;
            this.partial = partial;
        }

        public boolean ready() {
            return count > 0 && !partial;
        }
    }

    /** حالة الأقسام من الحصيلة المخزَّنة (فورية، بلا تحميل الفهرس). */
    public static List<SectionStatus> status(Context ctx, long subId) {
        List<SectionStatus> out = new ArrayList<>();
        for (String s : SECTIONS) {
            out.add(new SectionStatus(s,
                    IptvSearchIndex.metaCount(ctx, subId, s),
                    IptvSearchIndex.metaBuiltAt(ctx, subId, s),
                    IptvSearchIndex.isPartial(ctx, subId, s)));
        }
        return out;
    }

    public static List<SectionStatus> status(Context ctx) {
        return status(ctx, IptvStore.currentSubId());
    }

    public static int totalItems(Context ctx, long subId) {
        int sum = 0;
        for (SectionStatus s : status(ctx, subId)) sum += s.count;
        return sum;
    }

    public static int totalItems(Context ctx) {
        return totalItems(ctx, IptvStore.currentSubId());
    }

    /** هل كل الأقسام محضّرة؟ (يُستعمل لعرض تنبيه «حضّر القوائم» عند الحاجة) */
    public static boolean isReady(Context ctx, long subId) {
        List<SectionStatus> st = status(ctx, subId);
        for (SectionStatus s : st) {
            if (!s.ready()) return false;
        }
        return !st.isEmpty();
    }

    public static boolean isReady(Context ctx) {
        return isReady(ctx, IptvStore.currentSubId());
    }

    /** يمسح كل الفهارس ليُعاد بناؤها (يُستعمل مع «حضّر من جديد»). */
    public static void clearAll(Context ctx, long subId) {
        for (String s : SECTIONS) IptvSearchIndex.delete(ctx, subId, s);
    }

    public static void clearAll(Context ctx) {
        clearAll(ctx, IptvStore.currentSubId());
    }

    public interface Listener {
        /** بدأ تحضير قسم. index يبدأ من 0. */
        void onSectionStart(String section, int index, int totalSections);

        void onProgress(String section, int loaded, int pages);

        /** انتهى قسم: count = عدد العناصر المخزَّنة، error = null عند النجاح. */
        void onSectionDone(String section, int count, String error);

        /** انتهى الكل: مجموع العناصر + عدد الأقسام الفاشلة. */
        void onAllDone(int totalItems, int failedSections);
    }

    /**
     * يُحضّر الأقسام الثلاثة بالتتابع. كل قسم = طلب شبكة واحد (قراءة متدفّقة)
     * يُخزَّن على الجهاز، ثم يخدم البحث والقوائم من الجهاز.
     */
    public static void runAll(Context context, final IptvApiClient client, JSONObject subscription,
                              final Listener listener) {
        if (context == null || client == null || subscription == null || listener == null) return;
        final Context app = context.getApplicationContext();

        final long subId = subscription.optLong("id", -1L);
        if (subId > 0) {
            IptvStore.setCurrentSubId(app, subId);
        }

        final String server = subscription.optString("server");
        final String username = subscription.optString("username");
        final String password = subscription.optString("password");
        List<String> mirrors = IptvStore.getMirrors(subscription);
        if (mirrors.isEmpty()) {
            mirrors = IptvStore.defaultMirrors();
        }
        if (server == null || server.isEmpty() || username == null || username.isEmpty()
                || password == null || password.isEmpty()) {
            Log.w(TAG, "subscription incomplete — cannot prepare");
            listener.onAllDone(0, SECTIONS.length);
            return;
        }
        final List<String> finalMirrors = mirrors;
        runSection(app, subId, client, server, finalMirrors, username, password, 0, new int[]{0}, listener);
    }

    private static void runSection(final Context app, final long subId, final IptvApiClient client,
                                   final String server, final List<String> mirrors, final String username,
                                   final String password, final int index, final int[] failed,
                                   final Listener listener) {
        if (index >= SECTIONS.length) {
            listener.onAllDone(totalItems(app, subId), failed[0]);
            return;
        }
        final String section = SECTIONS[index];
        listener.onSectionStart(section, index, SECTIONS.length);
        IptvSearchIndex.buildAsync(app, subId, client, server, mirrors, username, password, section,
                new IptvSearchIndex.BuildListener() {
                    @Override
                    public void onProgress(int loaded, int pages) {
                        listener.onProgress(section, loaded, pages);
                    }

                    @Override
                    public void onDone(int total, String error) {
                        if (error != null) failed[0]++;
                        listener.onSectionDone(section, total, error);
                        // فاصل قصير بين الأقسام: لا نضرب اللوحة بثلاثة طلبات ضخمة معاً.
                        new Handler(Looper.getMainLooper()).postDelayed(
                                () -> runSection(app, subId, client, server, mirrors, username, password,
                                        index + 1, failed, listener), 1500L);
                    }
                });
    }
}