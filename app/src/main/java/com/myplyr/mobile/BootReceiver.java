package com.myplyr.mobile;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * إعادة الجدولة بعد الإقلاع/تحديث التطبيق (v7.9).
 *
 * كل منبّهات AlarmManager تُلغى عند إعادة تشغيل الجهاز، وكذلك يُعاد تركيب الحزمة عند التحديث،
 * فهذا المستقبِل يعيد بناء الفحص اليومي من الصفر:
 * 1) ينشئ قناة الإشعارات إن لم تكن موجودة (EpisodeAlerts.ensureChannel آمنة للنداء أكثر من مرة).
 * 2) إن كان خيار التنبيهات مفعّلاً يعيد الجدولة حسب الوضع المحفوظ (AlertScheduler.reschedule)،
 *    وإلا يلغي الجدولة نهائياً.
 *
 * الأذونات اللازمة في الأنيفست: android.permission.RECEIVE_BOOT_COMPLETED.
 *
 * ملاحظات مهمة:
 * - لا نستقبل LOCKED_BOOT_COMPLETED عن قصد: هذا المستقبِل ليس directBootAware (ولا يجب أن يكون)،
 *   فالتفضيلات مخزّنة في مساحة مشفّرة بالمستخدم ولا تُقرأ قبل فكّ القفل. لو أُضيف الفلتر وضُبط
 *   directBootAware=true فسيفشل كل نداء لتخزين الجدولة (لا نريد ذلك).
 * - العمل هنا خفيف جداً (قراءة تفضيلات + AlarmManager) فليس هناك شبكة ولا عمل ثقيل على الخيط
 *   الرئيسي، ولا حاجة إلى goAsync، ولا سلاسل إضافية من عندنا.
 * - try/catch + Log باسم الصنف، ولا نرمي استثناءات من onReceive أبداً.
 */
public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "BootReceiver";

    /** إجراء الإقلاع السريع في بعض أجهزة OEM (غير معرّف كثابت في Intent). */
    private static final String ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON";
    /** نسخة HTC من الإجراء نفسه. */
    private static final String ACTION_HTC_QUICKBOOT_POWERON = "com.htc.intent.action.QUICKBOOT_POWERON";

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (context == null) {
                Log.w(TAG, "لا سياق — نخرج");
                return;
            }
            final Context app = context.getApplicationContext();
            if (app == null) return;

            final String action = (intent == null) ? null : intent.getAction();
            Log.i(TAG, "onReceive action=" + action);

            if (!isHandledAction(action)) {
                Log.d(TAG, "إجراء غير معنيّ به — نتجاهله");
                return;
            }

            // 1) قناة الإشعارات جاهزة (لا تفعل شيئاً قبل API 26، ولا تتكرر بضرر).
            EpisodeAlerts.ensureChannel(app);

            // 2) إعادة الجدولة أو الإلغاء حسب حالة الخيار.
            if (EpisodeAlerts.isEnabled(app)) {
                AlertScheduler.reschedule(app);
                Log.i(TAG, "أُعيدت جدولة الفحص اليومي بعد: " + action);
            } else {
                AlertScheduler.cancel(app);
                Log.i(TAG, "التنبيهات معطّلة — لا جدولة بعد: " + action);
            }
        } catch (Throwable t) {
            // أي خطأ هنا لا يجب أن يُسقط العملية.
            Log.e(TAG, "onReceive failed", t);
        }
    }

    /** الإجراءات التي نتعامل معها: الإقلاع، الإقلاع السريع (بعض الأجهزة)، وتحديث التطبيق. */
    private static boolean isHandledAction(String action) {
        if (action == null) {
            return true; // نداء مباشر بلا إجراء (مثل اختبار من adb) — نكمل التسليح
        }
        return Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || ACTION_QUICKBOOT_POWERON.equals(action)
                || ACTION_HTC_QUICKBOOT_POWERON.equals(action);
    }
}
