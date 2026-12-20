package com.myplyr.mobile;

/**
 * راية واحدة مركزية لتفعيل/تعطيل «المشاهدة الجماعية» (Watch Party).
 *
 * <p>الميزة تعتمد على خدمات خارجية (ntfy.sh للغرف + صفحة ويب مستضافة). في النسخة العامة
 * الافتراضي {@code false} لأنها بلا فائدة إلا لمن يفعّلها.
 *
 * <p>هذه **مصدر الحقيقة الوحيد**: عند {@code false} يختفي الزر من المشغل ومن نافذة
 * تفاصيل IPTV، ولا يبدأ {@link WatchPartyManager} أي اتصال (WebSocket أو HTTP)،
 * ولا يُشغَّل {@link LocalPartyServer}. لا حوارات ولا رسائل «معطّلة» — تختفي بصمت.
 *
 * <p>لا حذف لأي ملف: إعادة الميزة = تغيير القيمة إلى {@code true} فقط.
 */
public final class WatchPartyConfig {

    /** الإطفاء الكامل للمشاهدة الجماعية. */
    public static final boolean ENABLED = false;

    private WatchPartyConfig() {
    }
}
