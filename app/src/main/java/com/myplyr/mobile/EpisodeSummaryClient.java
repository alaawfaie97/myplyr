package com.myplyr.mobile;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import com.myplyr.mobile.i18n.T;

/**
 * يجلب ملخص الحلقة:
 *  1) من TVmaze (مجاني، بلا مفتاح) — ملخص إنجليزي رسمي
 *  2) يترجمه للعربية عبر DeepSeek (deepseek-v4-flash)
 *
 * ملاحظة مهمة: deepseek-v4-flash موديل تفكيري (reasoning) — يستهلك مئات التوكنز
 * داخلياً قبل الإجابة. بـ max_tokens=300 يرجّع محتوى فارغاً. لذلك الحد 4000 دائماً.
 * وإن فشل TVmaze نطلب من الموديل تلخيص الحلقة من معرفته.
 */
public class EpisodeSummaryClient {

    private static final String TAG = "EpisodeSummary";

    private static final String TVMAZE_SEARCH = "https://api.tvmaze.com/singlesearch/shows?q=";
    private static final String DEEPSEEK_URL = "https://api.deepseek.com/chat/completions";
    static final String DEEPSEEK_PRIMARY_MODEL = "deepseek-flash";
    static final String DEEPSEEK_FALLBACK_MODEL = "deepseek-v4-flash";
    static final String DEEPSEEK_CHAT_MODEL = "deepseek-chat";

    private static final String[] VARIANT_MODELS = new String[]{
            DEEPSEEK_PRIMARY_MODEL,
            DEEPSEEK_PRIMARY_MODEL,
            DEEPSEEK_FALLBACK_MODEL,
            DEEPSEEK_FALLBACK_MODEL,
            DEEPSEEK_CHAT_MODEL
    };
    private static final boolean[] VARIANT_DISABLE_THINKING = new boolean[]{
            true,
            false,
            true,
            false,
            false
    };
    private static final int[] VARIANT_MAX_TOKENS = new int[]{
            1200,
            1200,
            1500,
            4000,
            1200
    };

    private static volatile int sPreferredVariantIndex = 0;

    public interface Callback {
        void onResult(String arabic, String english, String sourceNote);
        void onError(String message);
    }

    private final OkHttpClient http;

    public EpisodeSummaryClient() {
        this(new OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .build());
    }

    EpisodeSummaryClient(OkHttpClient customHttp) {
        this.http = customHttp;
    }

    static void resetPreferredVariantForTest() {
        sPreferredVariantIndex = 0;
    }

    static int preferredVariantIndexForTest() {
        return sPreferredVariantIndex;
    }

    /**
     * @param apiKey   مفتاح DeepSeek (إن كان فارغاً نعرض الإنجليزي بدون ترجمة)
     * @param title    اسم المسلسل المستخرج
     * @param season   رقم الموسم (قد يكون -1)
     * @param episode  رقم الحلقة (قد يكون -1)
     * @param rawName  الاسم الأصلي كاملاً (شبكة أمان للـ AI)
     */
    public void fetch(String apiKey, String title, int season, int episode,
                      String rawName, Callback cb) {
        new Thread(() -> {
            String english = null;

            // 1) TVmaze
            if (season > 0 && episode > 0) {
                try {
                    english = fetchTvmaze(title, season, episode);
                } catch (Exception e) {
                    Log.w(TAG, "TVmaze failed", e);
                }
            }

            final boolean hasEnglish = (english != null && !english.trim().isEmpty());
            final String note = hasEnglish ? "TVmaze" : "AI";

            // 2) لا يوجد مفتاح => نعرض الإنجليزي كما هو
            if (apiKey == null || apiKey.trim().isEmpty()) {
                if (english != null && !english.isEmpty()) {
                    String f = english;
                    String n = note;
                    main(() -> cb.onResult(null, f, n + T.tr(" (بدون ترجمة)", " (no translation)")));
                    return;
                }
                main(() -> cb.onError(T.tr("ما لقيت ملخص لهالحلقة، وأضف مفتاح DeepSeek بالإعدادات للملخص بالذكاء الاصطناعي", "No summary found for this episode — add a DeepSeek key in Settings for AI summaries")));
                return;
            }

            // 3) ترجمة / توليد عبر DeepSeek
            try {
                String arabic = null;
                if (english != null && !english.isEmpty()) {
                    try {
                        arabic = translate(apiKey, english, title, season, episode);
                    } catch (Exception te) {
                        Log.w(TAG, "translate failed", te);
                    }
                    // مهم: لو الترجمة فشلت أو رجّعت فاضي، نعرض الإنجليزي الحقيقي
                    // بدل ما نسأل الـ AI يخترع ملخصاً من معرفته
                    if (arabic == null || arabic.trim().isEmpty()) {
                        String f = english;
                        String n2 = T.tr("TVmaze (تعذّرت الترجمة)", "TVmaze (translation failed)");
                        main(() -> cb.onResult(null, f, n2));
                        return;
                    }
                } else {
                    arabic = generate(apiKey, title, season, episode, rawName);
                }
                if (arabic == null || arabic.trim().isEmpty()) {
                    main(() -> cb.onError(T.tr("ما لقيت ملخص لهالحلقة — جرّب مرة ثانية", "No summary found for this episode — try again")));
                    return;
                }
                final String arabicFinal = arabic;
                String f = english;
                main(() -> cb.onResult(arabicFinal, f, note));
            } catch (Exception e) {
                Log.e(TAG, "DeepSeek failed", e);
                String msg = e.getMessage();
                if (english != null && !english.isEmpty()) {
                    String f = english;
                    main(() -> cb.onResult(null, f, T.tr("TVmaze (فشلت الترجمة)", "TVmaze (translation failed)")));
                } else {
                    main(() -> cb.onError(T.tr("فشل الاتصال: ", "Connection failed: ") + msg));
                }
            }
        }).start();
    }

    /** يجلب الملخص الإنجليزي من TVmaze. يرمي استثناء إن فشل. */
    private String fetchTvmaze(String title, int season, int episode) throws IOException {
        String showUrl = TVMAZE_SEARCH + java.net.URLEncoder.encode(title, "UTF-8");
        Request rq = new Request.Builder().url(showUrl).get().build();
        try (Response rs = http.newCall(rq).execute()) {
            if (!rs.isSuccessful() || rs.body() == null) throw new IOException("search " + rs.code());
            JSONObject show = new JSONObject(rs.body().string());
            int id = show.getInt("id");

            String epUrl = String.format(Locale.US,
                    "https://api.tvmaze.com/shows/%d/episodebynumber?season=%d&number=%d",
                    id, season, episode);
            Request rq2 = new Request.Builder().url(epUrl).get().build();
            try (Response rs2 = http.newCall(rq2).execute()) {
                if (!rs2.isSuccessful() || rs2.body() == null) throw new IOException("episode " + rs2.code());
                JSONObject ep = new JSONObject(rs2.body().string());
                String s = ep.optString("summary", "");
                return stripHtml(s);
            }
        } catch (org.json.JSONException je) {
            throw new IOException("parse: " + je.getMessage());
        }
    }

    private static String stripHtml(String s) {
        if (s == null) return "";
        return s.replaceAll("<[^>]+>", "")
                .replace("&amp;", "&").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&nbsp;", " ")
                .replace("&lt;", "<").replace("&gt;", ">")
                .trim();
    }

    /** يترجم الملخص الإنجليزي للعربية. */
    private String translate(String apiKey, String english, String title, int season, int episode)
            throws IOException, org.json.JSONException {
        String ctx = (season > 0 && episode > 0)
                ? String.format(Locale.US, "%s - الموسم %d الحلقة %d", title, season, episode)
                : title;

        String prompt = "ترجم ملخص الحلقة التالية إلى العربية الفصحى المختصرة والواضحة.\n"
                + "المسلسل: " + ctx + "\n\n"
                + "الملخص بالإنجليزية:\n" + english + "\n\n"
                + "أعطِ الترجمة العربية فقط، بدون أي مقدمات أو شروحات أو تعليقات.";

        // الموديل تفكيري: أحياناً يستهلك كل التوكنز بالتفكير ويرجّع فاضي.
        // نعيد المحاولة حتى 3 مرات قبل ما نستسلم.
        String out = "";
        for (int attempt = 0; attempt < 3; attempt++) {
            out = callDeepSeek(apiKey,
                    "أنت مترجم محترف ومختصر. تترجم ملخصات الحلقات للعربية الفصحى. تخرج الترجمة العربية فقط بدون أي نص إضافي.",
                    prompt);
            if (out != null && !out.trim().isEmpty()) return out;
            Log.w(TAG, "translate attempt " + (attempt + 1) + " returned empty, retrying");
        }
        return out;
    }

    /** شبكة أمان: يولّد ملخصاً من معرفة الموديل عندما لا يجده TVmaze. */
    private String generate(String apiKey, String title, int season, int episode, String rawName)
            throws IOException, org.json.JSONException {
        String ctx = (season > 0 && episode > 0)
                ? String.format(Locale.US, "%s - الموسم %d الحلقة %d", title, season, episode)
                : (rawName != null ? rawName : title);

        String prompt = "اكتب ملخصاً مختصراً (3-5 أسطر) لأحداث هذه الحلقة بالعربية الفصحى.\n"
                + "الحلقة: " + ctx + "\n\n"
                + "مهم: اكتب ملخصاً واضحاً ومفيداً للمشاهد. اعتمد على معرفتك بهذه الحلقة. "
                + "إذا لم تكن متأكداً من تفاصيلها، اذكر الأحداث العامة المعروفة لها أو سياقها في الموسم، "
                + "ولا تبدأ باعتذار أو بعبارة «لا أعرف».";

        return callDeepSeek(apiKey,
                "أنت مساعد يلخّص حلقات المسلسلات بالعربية. تكتب باختصار وصدق، ولا تخترع أحداثاً.",
                prompt);
    }

    String callDeepSeek(String apiKey, String system, String user)
            throws IOException, org.json.JSONException {
        int startIdx = sPreferredVariantIndex;
        int count = VARIANT_MODELS.length;
        IOException lastError = null;
        for (int step = 0; step < count; step++) {
            int idx = (startIdx + step) % count;
            try {
                String content = executeDeepSeekVariant(
                        apiKey,
                        VARIANT_MODELS[idx],
                        VARIANT_MAX_TOKENS[idx],
                        VARIANT_DISABLE_THINKING[idx],
                        system,
                        user);
                if (content != null && !content.trim().isEmpty()) {
                    sPreferredVariantIndex = idx;
                    return content.trim();
                }
                lastError = new IOException("DeepSeek returned empty content for " + VARIANT_MODELS[idx]);
            } catch (HttpStatusException hse) {
                lastError = hse;
                if (hse.statusCode != 400 && hse.statusCode != 404) {
                    throw hse;
                }
            }
        }
        if (lastError != null) throw lastError;
        return "";
    }

    private String executeDeepSeekVariant(String apiKey,
                                          String model,
                                          int maxTokens,
                                          boolean disableThinking,
                                          String system,
                                          String user)
            throws IOException, org.json.JSONException {
        JSONObject body = new JSONObject();
        body.put("model", model);
        body.put("max_tokens", maxTokens);
        if (disableThinking) {
            JSONObject thinking = new JSONObject();
            thinking.put("type", "disabled");
            body.put("thinking", thinking);
            body.put("temperature", 0.2);
        }

        JSONArray msgs = new JSONArray();
        JSONObject sys = new JSONObject();
        sys.put("role", "system");
        sys.put("content", system);
        msgs.put(sys);
        JSONObject usr = new JSONObject();
        usr.put("role", "user");
        usr.put("content", user);
        msgs.put(usr);
        body.put("messages", msgs);

        RequestBody rb = RequestBody.create(body.toString(),
                MediaType.parse("application/json; charset=utf-8"));
        Request rq = new Request.Builder()
                .url(DEEPSEEK_URL)
                .addHeader("Authorization", "Bearer " + apiKey.trim())
                .addHeader("Content-Type", "application/json")
                .post(rb)
                .build();

        try (Response rs = http.newCall(rq).execute()) {
            String resp = rs.body() != null ? rs.body().string() : "";
            if (!rs.isSuccessful()) {
                throw new HttpStatusException(rs.code(), "DeepSeek " + rs.code() + ": " + resp);
            }
            JSONObject j = new JSONObject(resp);
            JSONArray choices = j.optJSONArray("choices");
            if (choices == null || choices.length() == 0) return "";
            return choices.getJSONObject(0).getJSONObject("message").optString("content", "").trim();
        }
    }

    private static final class HttpStatusException extends IOException {
        final int statusCode;

        HttpStatusException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }
    }

    private static void main(Runnable r) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(r);
    }
}
