package com.myplyr.mobile;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

/**
 * v7.9: تشغيل/إيقاف نفق WARP (WireGuard) من أي شاشة + كشف حالة الـVPN.
 * استُخرج من IptvActivity ليعمل من شاشة التصفّح أيضاً، فبعد فشل الشبكة
 * للمستخدم زر «فعّل WARP» ومراقب الشبكة في IptvBrowseActivity يُكمل التحميل تلقائياً.
 */
public class IptvWarp {

    public static boolean isInstalled(Context ctx) {
        if (ctx == null) return false;
        try {
            ctx.getPackageManager().getPackageInfo("com.wireguard.android", 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    public static boolean isVpnActive(Context ctx) {
        if (ctx == null) return false;
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * يفتح WireGuard لتبديل النفق. إن لم يكن مثبّتاً ⇒ يُفتح المتجر.
     * ملاحظة: androidx لا يضمن نجاح التبديل عبر intent ⇒ IptvBrowseActivity
     * لا يعتمد على قيمة مُعادة، بل على مراقب الشبكة (يعود التحميل عند توفّر الشبكة).
     */
    public static void toggle(Context ctx) {
        if (ctx == null) return;
        if (!isInstalled(ctx)) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW,
                        android.net.Uri.parse("market://details?id=com.wireguard.android"));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            } catch (Exception ex) {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://play.google.com/store/apps/details?id=com.wireguard.android"));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                } catch (Exception ignored) {
                }
            }
            return;
        }
        try {
            Intent i = new Intent("com.wireguard.android.action.TOGGLE_TUNNEL");
            i.putExtra("tunnel_name", "warp");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return;
        } catch (Exception ignored) {
        }
        try {
            Intent open = ctx.getPackageManager().getLaunchIntentForPackage("com.wireguard.android");
            if (open != null) {
                open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(open);
            }
        } catch (Exception ignored) {
        }
    }
}
