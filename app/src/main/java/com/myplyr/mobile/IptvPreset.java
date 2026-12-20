package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * v7.12.9 — الاشتراكات المدمجة في التطبيق (assets/iptv_preset.json).
 *
 * تُضاف تلقائياً عند أول تشغيل لكل إصدار، حتى لا يضطر المستخدم لكتابة
 * السيرفر والمستخدم وكلمة المرور على الجوال. يُتبع نفس نمط {@link SeriesSeed}:
 * علامة إصدار واحدة لكل نسخة، وفحص وجود الاشتراك مسبقاً.
 *
 * ضمانات:
 * - المفتاح هو (المضيف + المستخدم) بعد التطبيع ⇒ لا تكرار لو أضافه يدوياً.
 * - الاشتراك المحذوف يدوياً **لا يُعاد** إلا عند رفع "version" في الأصل،
 *   فلا يفاجأ المستخدم باشتراك رجعه بنفسه.
 * - مصفوفة "removed" الاختيارية تحذف الاشتراكات المدمجة المنتهية تلقائياً عند الترقية.
 * - أي فشل (أصل تالف/تخزين) يُبتلع بهدوء ولا يمنع فتح التطبيق.
 */
public class IptvPreset {

    private static final String ASSET = "iptv_preset.json";
    /** مفاتيح منفصلة عن myplyr_iptv حتى لا تختلط حالة الاشتراكات بحالة الزرع. */
    private static final String PREFS = "myplyr_iptv_preset";
    private static final String KEY_VERSION = "applied_version";
    private static final String[] SEARCH_SECTIONS = new String[]{"live", "vod", "series", "all"};

    /** نتيجة الفحص تُحفظ لعمر العملية — الزرع لا يُعاد في كل فتح شاشة. */
    private static volatile boolean sChecked = false;

    /** يضيف الاشتراكات المدمجة ويزيل المنتهي منها إن لم تُطبَّق هذه النسخة. يعيد عدد المضاف. */
    public static int applyIfNeeded(Context ctx) {
        if (ctx == null || sChecked) return 0;
        int imported = 0;
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            int applied = sp.getInt(KEY_VERSION, 0);

            String raw = readAsset(ctx);
            if (raw == null || raw.isEmpty()) return 0;

            JSONObject doc = new JSONObject(raw);
            int version = doc.optInt("version", 1);
            if (version <= applied) return 0;

            IptvStore store = new IptvStore(ctx);
            List<JSONObject> existing = store.getAll();

            JSONArray removedArr = doc.optJSONArray("removed");
            if (removedArr != null && removedArr.length() > 0 && !existing.isEmpty()) {
                List<Long> idsToRemove = findMatchingSubscriptionIds(existing, removedArr);
                if (!idsToRemove.isEmpty()) {
                    for (Long subId : idsToRemove) {
                        if (subId != null && subId > 0L) {
                            store.delete(subId);
                            deleteSearchIndexForSubscription(ctx, subId);
                        }
                    }
                    existing = store.getAll();
                }
            }

            JSONArray arr = doc.optJSONArray("subscriptions");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String server = o.optString("server", "").trim();
                    String user = o.optString("username", "").trim();
                    String pass = o.optString("password", "");
                    String name = o.optString("name", "").trim();
                    if (server.isEmpty() || user.isEmpty() || pass.isEmpty()) continue;
                    if (name.isEmpty()) name = "IPTV";
                    if (alreadyThere(existing, server, user)) continue;

                    List<String> mirrors = null;
                    JSONArray m = o.optJSONArray("mirrors");
                    if (m != null && m.length() > 0) {
                        mirrors = new ArrayList<String>();
                        for (int j = 0; j < m.length(); j++) {
                            String host = m.optString(j, "").trim();
                            if (!host.isEmpty()) mirrors.add(host);
                        }
                    }

                    long id = store.addXtream(name, server, user, pass, mirrors);
                    if (id > 0) {
                        imported++;
                        existing = store.getAll(); // حتى لا نكرّر داخل نفس الدفعة
                    }
                }
            }
            sp.edit().putInt(KEY_VERSION, version).apply();
        } catch (Exception ignored) {
            // لا نُفشل الإقلاع بسبب أصل تالف
        } finally {
            sChecked = true;
        }
        return imported;
    }

    /**
     * يحذف فهارس البحث (ملفات JSON + FTS5) الخاصة باشتراك محذوف.
     */
    public static void deleteSearchIndexForSubscription(Context ctx, long subId) {
        if (ctx == null || subId <= 0L) return;
        for (String section : SEARCH_SECTIONS) {
            try {
                IptvSearchIndex.delete(ctx, subId, section);
            } catch (Throwable ignored) {
            }
        }
        try {
            IptvFtsStore fts = IptvFtsStore.getInstance(ctx);
            if (fts != null) {
                fts.deleteSubscription(subId);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * يعيد معرّفات الاشتراكات المطابقة لأي عنصر في مصفوفة {@code removed}.
     */
    public static List<Long> findMatchingSubscriptionIds(List<JSONObject> subs, JSONArray removedArr) {
        List<Long> ids = new ArrayList<Long>();
        if (subs == null || subs.isEmpty() || removedArr == null || removedArr.length() == 0) {
            return ids;
        }
        Set<Long> seen = new LinkedHashSet<Long>();
        for (int i = 0; i < removedArr.length(); i++) {
            JSONObject rem = removedArr.optJSONObject(i);
            if (rem == null) continue;
            String server = rem.optString("server", "").trim();
            String user = rem.optString("username", "").trim();
            if (server.isEmpty() || user.isEmpty()) continue;
            for (JSONObject s : subs) {
                if (s == null) continue;
                long id = s.optLong("id", -1L);
                if (id > 0L && matchesPresetAccount(s, server, user) && seen.add(id)) {
                    ids.add(id);
                }
            }
        }
        return ids;
    }

    /**
     * يطابق اشتراكاً مخزّناً مع حساب مدمج حسب (السيرفر بعد التطبيع أو المضيف) واسم المستخدم.
     */
    public static boolean matchesPresetAccount(JSONObject sub, String server, String username) {
        if (sub == null) return false;
        String targetUser = username != null ? username.trim() : "";
        String targetServer = server != null ? server.trim() : "";
        if (targetUser.isEmpty() || targetServer.isEmpty()) return false;

        String haveUser = sub.optString("username", "").trim();
        if (!haveUser.equalsIgnoreCase(targetUser)) return false;

        String wantNorm = IptvStore.normalizeServerUrl(targetServer);
        String haveNorm = IptvStore.normalizeServerUrl(sub.optString("server", ""));
        if (haveNorm.equalsIgnoreCase(wantNorm)) return true;

        String wantHost = IptvApiClient.getHostKey(wantNorm);
        String haveHost = IptvApiClient.getHostKey(haveNorm);
        return !wantHost.isEmpty() && wantHost.equalsIgnoreCase(haveHost);
    }

    private static boolean alreadyThere(List<JSONObject> subs, String server, String user) {
        if (subs == null || subs.isEmpty()) return false;
        for (JSONObject s : subs) {
            if (matchesPresetAccount(s, server, user)) return true;
        }
        return false;
    }

    private static String readAsset(Context ctx) {
        StringBuilder sb = new StringBuilder();
        try (InputStream in = ctx.getAssets().open(ASSET);
             BufferedReader br = new BufferedReader(
                     new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
        } catch (Exception e) {
            return null;
        }
        return sb.toString();
    }
}
