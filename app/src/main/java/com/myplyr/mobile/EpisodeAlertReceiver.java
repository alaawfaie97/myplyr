package com.myplyr.mobile;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * مستقبِل الفحص اليومي لتنبيهات الحلقات الجديدة (v7.9).
 *
 * يُطلقه منبّه AlarmManager الذي يبنيه {@link AlertScheduler} (الإجراء ACTION_CHECK)، ولا يُصدَّر
 * للخارج (exported=false في الأنيفست) فلا يمكن لأي تطبيق آخر إطلاقه.
 *
 * خط سير العمل:
 * 1) نتحقق أن الإجراء هو إجراء الفحص، وأن خيار التنبيهات مفعّل — وإلا نلغي الجدولة ونخرج.
 * 2) ناخذ تصريح goAsync() لأن الفحص شبكي، ثم نجمّع عناوين مسلسلات المستخدم على خيط خلفي.
 * 3) EpisodeAlerts.checkNow يتولّى الفحص على خيطه الخلفي ويُظهر الإشعارات، ويعيد الرد عبر Callback.
 * 4) بعد كل فحص نعيد تسليح منبّه الغد (reschedule) حتى لا تتوقف السلسلة — حتى لو فشل الفحص.
 *
 * قواعد ملتزَمة هنا:
 * - لا شبكة ولا عمل ثقيل على الخيط الرئيسي: كل شيء داخل goAsync/خيط EpisodeAlerts الخلفي.
 * - try/catch + Log باسم الصنف في كل مسار، ولا نرمي استثناءات من onReceive أبداً.
 * - لا موارد res/ (وكيل آخر يعمل عليها): كل النصوص عربية مضمّنة في الكود.
 * - لا نلمس أي ملف قائم — نقرأ فقط (SeriesPrefs / LinkStore / EpisodeAlerts).
 */
public class EpisodeAlertReceiver extends BroadcastReceiver {

    private static final String TAG = "EpisodeAlertReceiver";

    /**
     * مهلة أمان لإغلاق تصريح الإذاعة: النظام يعطي الإذاعة الخلفية ~10 ثوانٍ فقط، والفحص
     * الشبكي قد يطول (40 عنواناً × مهلة 8 ثوانٍ). عند انتهاء المهلة نُغلق التصريح والنظام
     * يمنح خيط EpisodeAlerts الخلفي مساحة لإكمال الفحص بلا قتل العملية.
     */
    private static final long WATCHDOG_MS = 9000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (context == null) {
                Log.w(TAG, "لا سياق — نخرج");
                return;
            }
            final Context app = context.getApplicationContext();
            if (app == null) return;

            String action = (intent == null) ? null : intent.getAction();
            Log.i(TAG, "onReceive action=" + action);

            if (action != null && !AlertScheduler.ACTION_CHECK.equals(action)) {
                Log.d(TAG, "إجراء غير معنيّ به — نتجاهله");
                return;
            }

            // لا فحص بلا تنبيهات مفعّلة، ولا منبّه عالق بعد التعطيل.
            if (!EpisodeAlerts.isEnabled(app)) {
                Log.d(TAG, "التنبيهات معطّلة — لا فحص ولا إعادة جدولة");
                AlertScheduler.cancel(app);
                return;
            }

            // القناة جاهزة قبل أي إشعار (آمن للنداء أكثر من مرة، ولا يفعل شيئاً قبل API 26).
            EpisodeAlerts.ensureChannel(app);

            final BroadcastReceiver.PendingResult result = goAsync();
            final AtomicBoolean finished = new AtomicBoolean(false);
            final Handler main = new Handler(Looper.getMainLooper());

            // مُراقب المهلة: يُغلق تصريح الإذاعة قبل مهلة النظام إن تأخّر الفحص.
            main.postDelayed(() -> finishQuietly(result, finished, "watchdog"), WATCHDOG_MS);

            // التسليح أولاً حتى لا نفقد سلسلة الأيام لو تأخّر الفحص أو فشل.
            rearm(app);

            final List<String> titles = collectTitles(app);
            Log.i(TAG, "بدء الفحص اليومي لـ " + titles.size() + " عنواناً");

            EpisodeAlerts.checkNow(app, titles, (newEpisodes, checkedSeries, error) -> {
                // الرد يأتي على الخيط الرئيسي.
                finishQuietly(result, finished, "callback");
                rearm(app); // منبّه الغد — يُستدعى في كل الحالات (نجاح/فشل)
                if (error == null) {
                    Log.i(TAG, "انتهى الفحص: فُحص " + checkedSeries + "، جديد " + newEpisodes);
                } else {
                    Log.w(TAG, "انتهى الفحص مع خطأ: " + error
                            + " (فُحص " + checkedSeries + "، جديد " + newEpisodes + ")");
                }
            });
        } catch (Throwable t) {
            // أي خطأ هنا لا يجب أن يُسقط العملية.
            Log.e(TAG, "onReceive failed", t);
        }
    }

    // ============================ الأدوات ============================

    /** يجمع عناوين مسلسلات المستخدم: القائمة اليدوية/الأولية + أسماء المسلسلات المحفوظة كروابط. */
    private static List<String> collectTitles(Context app) {
        List<String> titles = new ArrayList<>();

        // 1) «مسلسلاتي» اليدوية / من القائمة الأولية — المصدر الأساسي والأخف.
        try {
            SeriesPrefs prefs = new SeriesPrefs(app);
            for (SeriesPrefs.ManualSeries m : prefs.getManualSeries()) {
                if (m == null || m.title == null) continue;
                String t = m.title.trim();
                if (!t.isEmpty()) titles.add(t);
            }
        } catch (Throwable t) {
            Log.w(TAG, "collectTitles(manual): " + t.getMessage());
        }

        // 2) أسماء المسلسلات في الروابط المحفوظة (قراءة محلية فقط بلا شبكة).
        try {
            LinkStore store = new LinkStore(app);
            for (JSONObject o : store.getAll()) {
                if (o == null) continue;
                SeriesUtil.ExtractedInfo info = SeriesUtil.extract(o.optString("name", ""));
                if (info == null || !info.isEpisode) continue;
                String t = (info.seriesTitle == null) ? "" : info.seriesTitle.trim();
                if (!t.isEmpty()) titles.add(t);
            }
        } catch (Throwable t) {
            Log.w(TAG, "collectTitles(links): " + t.getMessage());
        }

        // التنظيف (بلا تكرار) والحد الأقصى (40 عنواناً) يتولّاهما EpisodeAlerts نفسه.
        return titles;
    }

    /** إعادة تسليح منبّه الغد حسب الوضع المحفوظ — لا تفعل شيئاً إن كانت التنبيهات معطّلة. */
    private static void rearm(Context app) {
        try {
            if (!EpisodeAlerts.isEnabled(app)) return;
            AlertScheduler.reschedule(app);
        } catch (Throwable t) {
            Log.w(TAG, "rearm: " + t.getMessage());
        }
    }

    /** إغلاق تصريح الإذاعة مرة واحدة فقط (المُرَاقب والرد قد يتسابقان). */
    private static void finishQuietly(BroadcastReceiver.PendingResult result,
                                      AtomicBoolean finished, String why) {
        if (result == null) return;
        if (!finished.compareAndSet(false, true)) return;
        try {
            result.finish();
            Log.d(TAG, "أُغلق تصريح الإذاعة (" + why + ")");
        } catch (Throwable t) {
            Log.w(TAG, String.format(Locale.US, "finish(%s): %s", why, t.getMessage()));
        }
    }
}
