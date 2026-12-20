package com.myplyr.mobile;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * استيراد القائمة الأولية لـ «مسلسلاتي» (v7.8) من assets/series_seed.json.
 *
 * القائمة مأخوذة من أرشيف المستخدم (Obsidian «متابعة») + بيانات المشاهدة المتزامنة،
 * وتُستورد مرة واحدة فقط لكل إصدار (seed_version) حتى لا تُلغى تعديلاته اليدوية.
 */
public class SeriesSeed {

    private static final String ASSET = "series_seed.json";

    /** v7.8.3 — نتيجة الفحص تُحفظ لعمر العملية: كانت دالة الاستيراد تُقرأ وتُحلّل الـ341 عنواناً
     *  في كل نداء (أي في كل SeriesLibrary.build على خيط الواجهة)، وفحص الإصدار كان يأتي بعد التحليل. */
    private static volatile boolean sChecked = false;

    /** يُطبّق القائمة إن لم تُطبّق من قبل. يعيد عدد العناصر المستوردة. */
    public static int applyIfNeeded(Context ctx) {
        if (ctx == null) return 0;
        if (sChecked) return 0;
        SeriesPrefs prefs = new SeriesPrefs(ctx);
        int applied = prefs.getSeedVersion();
        int imported = 0;
        try {
            String raw = readAsset(ctx);
            if (raw == null || raw.isEmpty()) return 0;
            JSONObject doc = new JSONObject(raw);
            int version = doc.optInt("version", 1);
            if (version <= applied) return 0;
            JSONArray arr = doc.optJSONArray("series");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    SeriesPrefs.ManualSeries m = new SeriesPrefs.ManualSeries();
                    m.title = o.optString("title", "").trim();
                    if (m.title.isEmpty()) continue;
                    m.kind = o.optString("kind", "series");
                    String status = o.optString("status", "completed");
                    m.completed = "completed".equalsIgnoreCase(status);
                    m.inProgress = "in_progress".equalsIgnoreCase(status);
                    m.fromSeed = true;
                    JSONArray eps = o.optJSONArray("episodes");
                    if (eps != null) {
                        for (int j = 0; j < eps.length(); j++) {
                            JSONObject e = eps.optJSONObject(j);
                            if (e == null) continue;
                            int s = e.optInt("s", 0);
                            int n = e.optInt("e", 0);
                            if (n > 0) m.episodes.add(new int[]{s, n});
                        }
                    }
                    if (prefs.addManualSeries(m)) imported++;
                }
            }
            prefs.setSeedVersion(version);
        } catch (Exception ignored) {
        } finally {
            // يُعلَّم دائمًا حتى لا يُعاد التحليل في نفس العملية؛ الاستيراد الفاشل يُعاد في التشغيل القادم.
            sChecked = true;
        }
        return imported;
    }

    private static String readAsset(Context ctx) {
        StringBuilder sb = new StringBuilder();
        try (InputStream in = ctx.getAssets().open(ASSET);
             BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        } catch (Exception e) {
            return null;
        }
        return sb.toString();
    }
}
