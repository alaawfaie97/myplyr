package com.myplyr.mobile;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import com.myplyr.mobile.i18n.T;

/**
 * مترجم ملفات الترجمة (SRT / VTT) إلى العربية بالذكاء الاصطناعي عبر DeepSeek.
 * يحافظ على الفهارس والطوابع الزمنية بدقة، ويُرسل المقاطع في دفعات نظيفة (~35 سطراً/طلب)،
 * مع تخزين مؤقت محلي بصيغة {@code .ar.srt} ودعم التقدم والإلغاء.
 */
public final class SrtAiTranslator {

    private static final String TAG = "SrtAiTranslator";

    private static final String DEEPSEEK_URL = "https://api.deepseek.com/chat/completions";
    /** الموديل السريع الحالي في DeepSeek (مع fallback تلقائي وتذكّر النسخة العاملة). */
    private static final String DEEPSEEK_MODEL = "deepseek-flash";
    private static final String DEEPSEEK_FALLBACK_MODEL = "deepseek-v4-flash";
    static final String DEEPSEEK_CHAT_MODEL = "deepseek-chat";
    private static final String[] VARIANT_MODELS = new String[]{
            DEEPSEEK_MODEL,
            DEEPSEEK_MODEL,
            DEEPSEEK_FALLBACK_MODEL,
            DEEPSEEK_CHAT_MODEL
    };
    private static final boolean[] VARIANT_DISABLE_THINKING = new boolean[]{
            true,
            false,
            false,
            false
    };
    private static final int[] VARIANT_MAX_TOKENS = new int[]{
            4096,
            4096,
            6000,
            4096
    };
    private static final int MAX_TOKENS = 4096;
    private static final int BATCH_SIZE = 35;
    private static final int MAX_RETRIES = 2;
    private static final String CACHE_DIR_NAME = "subs_ai";

    private static final Pattern TIMING_LINE = Pattern.compile(
            "^\\s*((?:\\d{1,3}:)?\\d{1,2}:\\d{2}(?:[.,:]\\d{1,4})?)\\s*-{1,3}>\\s*((?:\\d{1,3}:)?\\d{1,2}:\\d{2}(?:[.,:]\\d{1,4})?)(?:\\s+.*)?$");
    private static final Pattern POSITIVE_INT_LINE = Pattern.compile("^\\s*(\\d+)\\s*$");
    private static final Pattern NUMBERED_LINE = Pattern.compile(
            "^\\s*\\[(\\d+)\\]\\s*(.*)$");
    private static final Pattern FALLBACK_NUMBERED_LINE = Pattern.compile(
            "^\\s*(\\d+)[.):\\-]\\s+(.*)$");

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static volatile OkHttpClient sHttpClient;
    private static volatile int sPreferredVariantIndex = 0;
    private static volatile long sRetryBackoffBaseMs = 700L;

    private SrtAiTranslator() {
    }

    public interface Callback {
        void onProgress(int translatedCues, int totalCues);
        void onSuccess(File translatedSrtFile, String translatedSrtContent);
        void onError(String message);
        default void onCancelled() {}
    }

    public static final class TranslationTask {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final AtomicReference<Call> activeCall = new AtomicReference<>();
        private final AtomicBoolean terminalNotified = new AtomicBoolean(false);
        private volatile Callback callback;

        void setCallback(Callback cb) {
            this.callback = cb;
        }

        void attachCall(Call call) {
            activeCall.set(call);
            if (cancelled.get() && call != null) {
                call.cancel();
            }
        }

        void clearCall() {
            activeCall.set(null);
        }

        public void cancel() {
            if (cancelled.compareAndSet(false, true)) {
                Call c = activeCall.getAndSet(null);
                if (c != null) {
                    try {
                        c.cancel();
                    } catch (Throwable ignored) {
                    }
                }
                notifyCancelledOnce();
            }
        }

        public boolean isCancelled() {
            return cancelled.get();
        }

        boolean markTerminal() {
            return terminalNotified.compareAndSet(false, true);
        }

        void notifyCancelledOnce() {
            if (markTerminal() && callback != null) {
                Callback cb = callback;
                postMain(cb::onCancelled);
            }
        }
    }

    public static final class Cue {
        public final int index;
        public final String startTime;
        public final String endTime;
        public String text;

        public Cue(int index, String startTime, String endTime, String text) {
            this.index = index;
            this.startTime = startTime;
            this.endTime = endTime;
            this.text = text != null ? text : "";
        }
    }

    /** يتحقق من وجود مفتاح DeepSeek API في الإعدادات. */
    public static boolean hasApiKey(Context context) {
        if (context == null) return false;
        String key = readDeepSeekApiKey(context);
        return key != null && !key.trim().isEmpty();
    }

    /** يترجم ملف ترجمة (SRT أو VTT) إلى العربية بشكل غير متزامن. */
    public static TranslationTask translateFile(Context context, File inputFile, Callback callback) {
        TranslationTask task = new TranslationTask();
        task.setCallback(callback);
        if (context == null || inputFile == null || !inputFile.exists()) {
            notifyError(task, callback, T.tr("ملف الترجمة غير موجود", "Subtitle file not found"));
            return task;
        }
        Context app = safeAppContext(context);
        EXECUTOR.execute(() -> {
            if (task.isCancelled()) {
                task.notifyCancelledOnce();
                return;
            }
            try {
                String rawText = SubtitleTextUtil.readFile(inputFile);
                runTranslation(app, rawText, inputFile.getAbsolutePath(), false, task, callback);
            } catch (Exception e) {
                Log.e(TAG, "translateFile failed", e);
                notifyError(task, callback, T.tr("تعذّر قراءة ملف الترجمة: ", "Could not read the subtitle file: ") + e.getMessage());
            }
        });
        return task;
    }

    /** يترجم ملف ترجمة من Uri (مثل SAF أو content://) إلى العربية بشكل غير متزامن. */
    public static TranslationTask translateUri(Context context, Uri inputUri, Callback callback) {
        TranslationTask task = new TranslationTask();
        task.setCallback(callback);
        if (context == null || inputUri == null) {
            notifyError(task, callback, T.tr("رابط الترجمة غير صالح", "Invalid subtitle URI"));
            return task;
        }
        Context app = safeAppContext(context);
        EXECUTOR.execute(() -> {
            if (task.isCancelled()) {
                task.notifyCancelledOnce();
                return;
            }
            try (InputStream is = app.getContentResolver().openInputStream(inputUri)) {
                if (is == null) {
                    notifyError(task, callback, T.tr("تعذّر فتح ملف الترجمة", "Could not open the subtitle file"));
                    return;
                }
                String rawText = SubtitleTextUtil.decode(SubtitleTextUtil.readAll(is));
                runTranslation(app, rawText, inputUri.toString(), false, task, callback);
            } catch (Exception e) {
                Log.e(TAG, "translateUri failed", e);
                notifyError(task, callback, T.tr("تعذّر قراءة الترجمة: ", "Could not read the subtitle: ") + e.getMessage());
            }
        });
        return task;
    }

    /** يترجم نص ترجمة SRT/VTT مباشرة إلى العربية بشكل غير متزامن. */
    public static TranslationTask translateText(Context context, String rawSubText, String cacheKeyHint, Callback callback) {
        TranslationTask task = new TranslationTask();
        task.setCallback(callback);
        if (context == null) {
            notifyError(task, callback, T.tr("سياق التطبيق غير متاح", "App context unavailable"));
            return task;
        }
        Context app = safeAppContext(context);
        EXECUTOR.execute(() -> {
            if (task.isCancelled()) {
                task.notifyCancelledOnce();
                return;
            }
            runTranslation(app, rawSubText, cacheKeyHint, false, task, callback);
        });
        return task;
    }

    /** يحسب عدد العبارات الأجنبية غير المترجمة بعد داخل نص SRT/VTT (متجاهلاً الجمل العربية أو الموسيقية). */
    public static int countForeignTranslatableCues(String rawSubText) {
        if (rawSubText == null || rawSubText.trim().isEmpty()) {
            return 0;
        }
        List<Cue> cues = parseCues(rawSubText);
        int foreignCount = 0;
        for (Cue c : cues) {
            if (c != null && c.text != null && !LiveSubtitleTranslator.shouldSkipTranslation(c.text)) {
                foreignCount++;
            }
        }
        return foreignCount;
    }

    /**
     * يُكمل ترجمة العبارات الأجنبية المتبقية فقط في نص SRT/VTT (مثل دمج حلقة محلية أثناء تفعيل الترجمة الفورية
     * حيث تكون العبارات الأولى مترجمة في الذاكرة المؤقتة وبقية الحلقة بحاجة لإكمال سريع دون إعادة ترجمة العربي).
     */
    public static TranslationTask translateRemainingForeignCues(Context context,
                                                                String partiallyMappedSrt,
                                                                String cacheKeyHint,
                                                                Callback callback) {
        TranslationTask task = new TranslationTask();
        task.setCallback(callback);
        if (context == null) {
            notifyError(task, callback, T.tr("سياق التطبيق غير متاح", "App context unavailable"));
            return task;
        }
        Context app = safeAppContext(context);
        EXECUTOR.execute(() -> {
            if (task.isCancelled()) {
                task.notifyCancelledOnce();
                return;
            }
            runTranslation(app, partiallyMappedSrt, cacheKeyHint, true, task, callback);
        });
        return task;
    }

    /** يبحث عن نسخة مترجمة مخزنة مسبقاً في الكاش لهذا النص. */
    public static File getCachedTranslation(Context context, String rawSubText, String cacheKeyHint) {
        if (context == null || rawSubText == null || rawSubText.trim().isEmpty()) return null;
        File f = cacheFileFor(safeAppContext(context), rawSubText, cacheKeyHint);
        return (f.exists() && f.length() > 0) ? f : null;
    }

    /** يمسح كاش الترجمات المترجمة بالذكاء الاصطناعي. */
    public static void clearCache(Context context) {
        if (context == null) return;
        File dir = new File(safeAppContext(context).getCacheDir(), CACHE_DIR_NAME);
        if (!dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f != null && f.isFile()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    private static void runTranslation(Context app, String rawSubText, String cacheKeyHint,
                                       boolean skipAlreadyArabic,
                                       TranslationTask task, Callback callback) {
        if (task.isCancelled()) {
            task.notifyCancelledOnce();
            return;
        }
        if (rawSubText == null || rawSubText.trim().isEmpty()) {
            notifyError(task, callback, T.tr("ملف الترجمة فارغ", "The subtitle file is empty"));
            return;
        }

        List<Cue> cues = parseCues(rawSubText);
        if (cues.isEmpty()) {
            notifyError(task, callback, T.tr("لم يتم العثور على نصوص ترجمة صالحة في الملف", "No valid subtitle cues found in the file"));
            return;
        }

        List<Cue> workCues;
        if (skipAlreadyArabic) {
            workCues = new ArrayList<>();
            for (Cue c : cues) {
                if (c != null && c.text != null && !LiveSubtitleTranslator.shouldSkipTranslation(c.text)) {
                    workCues.add(c);
                }
            }
            if (workCues.isEmpty()) {
                File cachedFile = cacheFileFor(app, rawSubText, cacheKeyHint);
                String srtOut = formatAsSrt(cues);
                try {
                    writeCacheFile(cachedFile, srtOut);
                } catch (IOException ignored) {
                }
                notifyProgress(task, callback, cues.size(), cues.size());
                notifySuccess(task, callback, cachedFile, srtOut);
                return;
            }
        } else {
            workCues = cues;
        }

        // التحقق من الكاش المحلي قبل استدعاء API
        File cachedFile = cacheFileFor(app, rawSubText, cacheKeyHint);
        if (cachedFile.exists() && cachedFile.length() > 0) {
            try {
                String cachedContent = SubtitleTextUtil.readFile(cachedFile);
                if (cachedContent != null && !cachedContent.trim().isEmpty()) {
                    notifyProgress(task, callback, workCues.size(), workCues.size());
                    notifySuccess(task, callback, cachedFile, cachedContent);
                    return;
                }
            } catch (Exception ignored) {
            }
        }

        String apiKey = readDeepSeekApiKey(app);
        if (apiKey == null || apiKey.trim().isEmpty()) {
            notifyError(task, callback, T.tr("أضف مفتاح DeepSeek API في الإعدادات لاستخدام الترجمة بالذكاء الاصطناعي", "Add a DeepSeek API key in settings to use AI translation"));
            return;
        }

        int totalToTranslate = workCues.size();
        notifyProgress(task, callback, 0, totalToTranslate);

        try {
            int processed = 0;
            for (int start = 0; start < totalToTranslate; start += BATCH_SIZE) {
                if (task.isCancelled()) {
                    task.notifyCancelledOnce();
                    return;
                }
                int end = Math.min(start + BATCH_SIZE, totalToTranslate);
                List<Cue> batch = workCues.subList(start, end);

                boolean hasTranslatableText = false;
                for (Cue c : batch) {
                    if (c.text != null && !c.text.trim().isEmpty()) {
                        hasTranslatableText = true;
                        break;
                    }
                }

                if (hasTranslatableText) {
                    translateBatchWithRetries(apiKey.trim(), batch, task);
                }

                if (task.isCancelled()) {
                    task.notifyCancelledOnce();
                    return;
                }

                processed = end;
                notifyProgress(task, callback, processed, totalToTranslate);
            }

            if (task.isCancelled()) {
                task.notifyCancelledOnce();
                return;
            }

            String srtOut = formatAsSrt(cues);
            writeCacheFile(cachedFile, srtOut);
            notifySuccess(task, callback, cachedFile, srtOut);
        } catch (CancelledException ce) {
            task.notifyCancelledOnce();
        } catch (Exception e) {
            Log.e(TAG, "Translation error", e);
            String msg = e.getMessage() != null && !e.getMessage().isEmpty()
                    ? e.getMessage()
                    : T.tr("فشلت الترجمة عبر DeepSeek", "Translation via DeepSeek failed");
            notifyError(task, callback, msg);
        }
    }

    static boolean isBatchFullyAligned(List<Cue> batch, Map<Integer, String> parsed) {
        if (batch == null || batch.isEmpty()) return true;
        if (parsed == null || parsed.isEmpty()) return false;
        for (int i = 0; i < batch.size(); i++) {
            String orig = batch.get(i).text;
            if (orig != null && !orig.trim().isEmpty()) {
                String tr = parsed.get(i + 1);
                if (tr == null || tr.trim().isEmpty()) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void translateBatchWithRetries(String apiKey, List<Cue> batch, TranslationTask task)
            throws IOException, CancelledException {
        boolean hasAnyTranslatable = false;
        for (Cue c : batch) {
            if (c.text != null && !c.text.trim().isEmpty()) {
                hasAnyTranslatable = true;
                break;
            }
        }
        if (!hasAnyTranslatable) {
            return;
        }

        IOException lastError = null;
        boolean sawIncompleteModelOutput = false;
        int retriesForThisSize = batch.size() > 1 ? 1 : MAX_RETRIES;

        for (int attempt = 0; attempt <= retriesForThisSize; attempt++) {
            if (task.isCancelled()) throw new CancelledException();
            try {
                String responseText = callDeepSeekBatch(apiKey, batch, task);
                if (responseText != null && !responseText.trim().isEmpty()) {
                    Map<Integer, String> parsed = parseNumberedResponse(responseText, batch.size());
                    if (parsed.isEmpty() && batch.size() == 1) {
                        String singleClean = LiveSubtitleTranslator.cleanModelOutput(responseText);
                        if (!singleClean.isEmpty()) {
                            parsed.put(1, singleClean);
                        }
                    }
                    if (isBatchFullyAligned(batch, parsed)) {
                        for (int i = 0; i < batch.size(); i++) {
                            String translated = parsed.get(i + 1);
                            if (translated != null && !translated.trim().isEmpty()) {
                                batch.get(i).text = restoreNewlines(translated.trim());
                            }
                        }
                        return;
                    }
                    sawIncompleteModelOutput = true;
                    lastError = new IOException(T.tr("عدم تطابق أرقام الأسطر المترجمة (", "Translated cue numbers do not match (")
                            + parsed.size() + "/" + batch.size() + ")");
                } else {
                    lastError = new IOException(T.tr("استجابة فارغة أو غير مكتملة من DeepSeek", "Empty or incomplete response from DeepSeek"));
                }
            } catch (CancelledException ce) {
                throw ce;
            } catch (HttpStatusException hse) {
                if (task.isCancelled()) throw new CancelledException();
                if (hse.statusCode == 401 || hse.statusCode == 402 || hse.statusCode == 403) {
                    throw hse;
                }
                lastError = hse;
                Log.w(TAG, "Batch attempt " + (attempt + 1) + " failed: " + hse.getMessage());
            } catch (IOException ioe) {
                lastError = ioe;
                if (task.isCancelled()) throw new CancelledException();
                Log.w(TAG, "Batch attempt " + (attempt + 1) + " failed: " + ioe.getMessage());
            }
            if (attempt < retriesForThisSize && !task.isCancelled()) {
                long sleepMs = sRetryBackoffBaseMs * (attempt + 1);
                if (sleepMs > 0L) {
                    try {
                        Thread.sleep(sleepMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        if (task.isCancelled()) throw new CancelledException();
                    }
                }
            }
        }

        // إذا دمج النموذج سطرين أو أسقط رقماً في الدفعة الكبيرة، نقسم الدفعة لنصفين لضمان محاذاة 100% دون ضياع أي توقيت.
        if (sawIncompleteModelOutput && batch.size() > 1) {
            if (task.isCancelled()) throw new CancelledException();
            int mid = batch.size() / 2;
            translateBatchWithRetries(apiKey, batch.subList(0, mid), task);
            translateBatchWithRetries(apiKey, batch.subList(mid, batch.size()), task);
            return;
        }

        throw lastError != null ? lastError : new IOException(T.tr("تعذّرت الترجمة عبر DeepSeek", "Translation via DeepSeek failed"));
    }

    /** يبني جسم طلب DeepSeek للترجمة مع خيار تعطيل التفكير المطوّل لسرعة عالية. */
    public static JSONObject buildBatchRequestBody(String model,
                                                   String systemPrompt,
                                                   String userPrompt,
                                                   int maxTokens,
                                                   boolean disableThinking) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", (model != null && !model.trim().isEmpty()) ? model.trim() : DEEPSEEK_MODEL);
        body.put("max_tokens", maxTokens > 0 ? maxTokens : MAX_TOKENS);

        if (disableThinking) {
            JSONObject thinking = new JSONObject();
            thinking.put("type", "disabled");
            body.put("thinking", thinking);
            body.put("temperature", 0.2);
        }

        JSONArray msgs = new JSONArray();
        JSONObject sys = new JSONObject();
        sys.put("role", "system");
        sys.put("content", systemPrompt != null ? systemPrompt : "");
        msgs.put(sys);

        JSONObject usr = new JSONObject();
        usr.put("role", "user");
        usr.put("content", userPrompt != null ? userPrompt : "");
        msgs.put(usr);

        body.put("messages", msgs);
        return body;
    }

    private static String callDeepSeekBatch(String apiKey, List<Cue> batch, TranslationTask task)
            throws IOException, CancelledException {
        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append("ترجم سطور الترجمة التالية إلى العربية الطبيعية الواضحة المناسبة لمشاهدة الأفلام والمسلسلات.\n")
                .append("القواعد الصارمة:\n")
                .append("1) حافظ على نفس الترقيم تماماً بالشكل [رقم] في بداية كل سطر من [1] إلى [")
                .append(batch.size()).append("].\n")
                .append("2) لا تدمج سطرين ولا تحذف أي رقم.\n")
                .append("3) إذا احتوى السطر على <br> حافظ عليها في موضعها للفصل بين السطرين.\n")
                .append("4) أخرج السطور المترجمة فقط بدون أي مقدمة أو شرح.\n\n");

        for (int i = 0; i < batch.size(); i++) {
            String singleLine = batch.get(i).text
                    .replace("\r\n", "\n")
                    .replace('\r', '\n')
                    .replace("\n", " <br> ")
                    .trim();
            userPrompt.append('[').append(i + 1).append("] ").append(singleLine).append('\n');
        }

        String systemPrompt = "أنت مترجم أفلام ومسلسلات محترف. تترجم الحوارات إلى عربية طبيعية سلسة ومختصرة، وتلتزم حرفياً بصيغة [رقم] لكل سطر دون أي نص إضافي.";
        String promptText = userPrompt.toString();

        int startIdx = sPreferredVariantIndex;
        int count = VARIANT_MODELS.length;
        IOException lastErr = null;
        for (int step = 0; step < count; step++) {
            int idx = (startIdx + step) % count;
            try {
                String res = executeDeepSeekBatchRequest(
                        apiKey,
                        VARIANT_MODELS[idx],
                        systemPrompt,
                        promptText,
                        VARIANT_MAX_TOKENS[idx],
                        VARIANT_DISABLE_THINKING[idx],
                        task);
                if ((res == null || res.trim().isEmpty())
                        && DEEPSEEK_FALLBACK_MODEL.equals(VARIANT_MODELS[idx])
                        && step < count - 1) {
                    lastErr = new IOException(T.tr("استجابة فارغة من موديل التفكير", "Empty response from the reasoning model"));
                    continue;
                }
                sPreferredVariantIndex = idx;
                return res;
            } catch (HttpStatusException hse) {
                if (task.isCancelled()) throw new CancelledException();
                lastErr = hse;
                if (hse.statusCode != 400 && hse.statusCode != 404) {
                    throw hse;
                }
            }
        }
        throw lastErr != null ? lastErr : new IOException(T.tr("تعذّرت الترجمة عبر DeepSeek", "Translation via DeepSeek failed"));
    }

    private static String executeDeepSeekBatchRequest(String apiKey,
                                                      String model,
                                                      String systemPrompt,
                                                      String userPrompt,
                                                      int maxTokens,
                                                      boolean disableThinking,
                                                      TranslationTask task)
            throws IOException, CancelledException {
        try {
            JSONObject body = buildBatchRequestBody(model, systemPrompt, userPrompt, maxTokens, disableThinking);
            RequestBody rb = RequestBody.create(body.toString(),
                    MediaType.parse("application/json; charset=utf-8"));
            Request rq = new Request.Builder()
                    .url(DEEPSEEK_URL)
                    .addHeader("Authorization", "Bearer " + apiKey)
                    .addHeader("Content-Type", "application/json")
                    .post(rb)
                    .build();

            Call call = httpClient().newCall(rq);
            task.attachCall(call);
            try (Response rs = call.execute()) {
                String resp = rs.body() != null ? rs.body().string() : "";
                if (!rs.isSuccessful()) {
                    throw new HttpStatusException(rs.code(), "DeepSeek " + rs.code() + ": " + resp);
                }
                JSONObject j = new JSONObject(resp);
                JSONArray choices = j.optJSONArray("choices");
                if (choices == null || choices.length() == 0) return "";
                return choices.getJSONObject(0).getJSONObject("message").optString("content", "").trim();
            } finally {
                task.clearCall();
            }
        } catch (CancelledException ce) {
            throw ce;
        } catch (HttpStatusException hse) {
            if (task.isCancelled()) throw new CancelledException();
            throw hse;
        } catch (IOException e) {
            if (task.isCancelled()) throw new CancelledException();
            throw e;
        } catch (Exception e) {
            if (task.isCancelled()) throw new CancelledException();
            throw new IOException(T.tr("خطأ في تحليل استجابة DeepSeek: ", "Failed to parse the DeepSeek response: ") + e.getMessage(), e);
        }
    }

    private static final class HttpStatusException extends IOException {
        final int statusCode;

        HttpStatusException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }
    }

    private static String stripInvisibleHeaderChars(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean invisible = c == '\uFEFF'
                    || (c >= '\u200B' && c <= '\u200F')
                    || (c >= '\u202A' && c <= '\u202E')
                    || (c >= '\u2066' && c <= '\u2069');
            if (invisible) {
                if (sb == null) {
                    sb = new StringBuilder(s.length());
                    sb.append(s, 0, i);
                }
            } else if (sb != null) {
                sb.append(c);
            }
        }
        return sb != null ? sb.toString() : s;
    }

    /** يحلل نص SRT أو VTT إلى قائمة مقاطع مع الحفاظ على الطوابع الزمنية والفهارس حتى عند غياب الأسطر الفارغة بين المقاطع. */
    public static List<Cue> parseCues(String rawText) {
        List<Cue> cues = new ArrayList<>();
        if (rawText == null || rawText.trim().isEmpty()) return cues;

        String clean = rawText;
        if (clean.startsWith("\uFEFF")) {
            clean = clean.substring(1);
        }
        clean = clean.replace("\r\n", "\n").replace('\r', '\n');

        String[] lines = clean.split("\n", -1);
        int n = lines.length;
        String[] startTimes = new String[n];
        String[] endTimes = new String[n];
        boolean[] isTiming = new boolean[n];
        int[] cueIndexValues = new int[n];

        for (int i = 0; i < n; i++) {
            String headerCandidate = stripInvisibleHeaderChars(lines[i]);
            if (headerCandidate.indexOf('>') >= 0 && headerCandidate.indexOf(':') >= 0) {
                Matcher m = TIMING_LINE.matcher(headerCandidate);
                if (m.matches()) {
                    startTimes[i] = normalizeSrtTimestamp(m.group(1));
                    endTimes[i] = normalizeSrtTimestamp(m.group(2));
                    isTiming[i] = true;
                }
            }
        }

        for (int i = 0; i < n - 1; i++) {
            if (!isTiming[i] && isTiming[i + 1]) {
                String cleanIdx = stripInvisibleHeaderChars(lines[i]).trim();
                Matcher im = POSITIVE_INT_LINE.matcher(cleanIdx);
                if (im.matches()) {
                    try {
                        int parsed = Integer.parseInt(im.group(1));
                        if (parsed > 0) {
                            cueIndexValues[i] = parsed;
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }

        int autoIndex = 1;
        int i = 0;
        while (i < n) {
            String trimmedControl = stripInvisibleHeaderChars(lines[i]).trim();
            if (trimmedControl.isEmpty()) {
                i++;
                continue;
            }
            if (!isTiming[i] && cueIndexValues[i] == 0
                    && isWebVttMetadataBlockStart(trimmedControl)) {
                i++;
                while (i < n) {
                    String inner = stripInvisibleHeaderChars(lines[i]).trim();
                    if (inner.isEmpty() || isTiming[i] || cueIndexValues[i] > 0) {
                        break;
                    }
                    i++;
                }
                continue;
            }

            int explicitIndex = 0;
            if (cueIndexValues[i] > 0 && i + 1 < n && isTiming[i + 1]) {
                explicitIndex = cueIndexValues[i];
                i++;
            } else if (!isTiming[i] && i + 1 < n && isTiming[i + 1]) {
                // مُعرِّف مقطع نصي في WebVTT يسبق سطر التوقيت مباشرة
                i++;
            }

            if (i >= n || !isTiming[i]) {
                i++;
                continue;
            }

            int cueIndex = explicitIndex > 0 ? explicitIndex : autoIndex;
            String startTime = startTimes[i];
            String endTime = endTimes[i];
            i++;

            StringBuilder textSb = new StringBuilder();
            while (i < n) {
                if (isTiming[i] || cueIndexValues[i] > 0) {
                    break;
                }
                if (stripInvisibleHeaderChars(lines[i]).trim().isEmpty()) {
                    i++;
                    break;
                }
                if (textSb.length() > 0) textSb.append('\n');
                textSb.append(lines[i]);
                i++;
            }

            cues.add(new Cue(cueIndex, startTime, endTime, textSb.toString().trim()));
            autoIndex++;
        }
        return cues;
    }

    /** يعيد بناء ملف SRT قياسي من قائمة المقاطع المترجمة. */
    public static String formatAsSrt(List<Cue> cues) {
        StringBuilder sb = new StringBuilder();
        if (cues == null) return "";
        for (int i = 0; i < cues.size(); i++) {
            Cue c = cues.get(i);
            int idx = c.index > 0 ? c.index : (i + 1);
            sb.append(idx).append('\n');
            sb.append(c.startTime).append(" --> ").append(c.endTime).append('\n');
            sb.append(c.text != null ? c.text : "").append("\n\n");
        }
        return sb.toString();
    }

    private static boolean isWebVttMetadataBlockStart(String trimmedControl) {
        if (trimmedControl == null || trimmedControl.isEmpty()) return false;
        if (trimmedControl.equals("WEBVTT")
                || trimmedControl.startsWith("WEBVTT ")
                || trimmedControl.startsWith("WEBVTT\t")
                || trimmedControl.startsWith("WEBVTT-")) {
            return true;
        }
        if (trimmedControl.regionMatches(true, 0, "X-TIMESTAMP-MAP", 0, "X-TIMESTAMP-MAP".length())) {
            return true;
        }
        return isExactKeywordOrWhitespacePrefix(trimmedControl, "NOTE")
                || isExactKeywordOrWhitespacePrefix(trimmedControl, "STYLE")
                || isExactKeywordOrWhitespacePrefix(trimmedControl, "REGION");
    }

    private static boolean isExactKeywordOrWhitespacePrefix(String s, String keyword) {
        if (s.equals(keyword)) return true;
        if (s.length() > keyword.length() && s.startsWith(keyword)) {
            char next = s.charAt(keyword.length());
            return next == ' ' || next == '\t';
        }
        return false;
    }

    static Map<Integer, String> parseNumberedResponse(String response, int expectedCount) {
        Map<Integer, String> map = new LinkedHashMap<>();
        if (response == null || response.trim().isEmpty()) return map;

        String[] lines = response.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        int lastIndex = -1;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("```")) continue;

            Matcher m = NUMBERED_LINE.matcher(trimmed);
            if (!m.matches()) {
                m = FALLBACK_NUMBERED_LINE.matcher(trimmed);
            }
            if (m.matches()) {
                try {
                    int idx = Integer.parseInt(m.group(1));
                    if (idx >= 1 && idx <= expectedCount) {
                        lastIndex = idx;
                        map.put(idx, m.group(2) != null ? m.group(2).trim() : "");
                        continue;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            if (lastIndex > 0) {
                String prev = map.get(lastIndex);
                map.put(lastIndex, prev == null || prev.isEmpty() ? trimmed : prev + "\n" + trimmed);
            }
        }
        return map;
    }

    private static String normalizeSrtTimestamp(String raw) {
        if (raw == null) return "00:00:00,000";
        try {
            long ms = SubtitleTextUtil.parseTimeMs(raw);
            return SubtitleTextUtil.formatTime(ms).replace('.', ',');
        } catch (Exception ignored) {
            String s = raw.trim().replace('.', ',');
            int firstColon = s.indexOf(':');
            int secondColon = firstColon >= 0 ? s.indexOf(':', firstColon + 1) : -1;
            if (secondColon < 0) {
                s = "00:" + s;
            } else if (firstColon == 1) {
                s = "0" + s;
            }
            return s;
        }
    }

    private static String restoreNewlines(String text) {
        return text.replaceAll("\\s*<br\\s*/?>\\s*", "\n").trim();
    }

    private static File cacheFileFor(Context app, String rawSubText, String cacheKeyHint) {
        File dir = new File(app.getCacheDir(), CACHE_DIR_NAME);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        String hash = sha256Hex((cacheKeyHint != null ? cacheKeyHint + "|" : "") + rawSubText);
        return new File(dir, hash + ".ar.srt");
    }

    private static void writeCacheFile(File file, String content) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        File tmp = new File(parent, file.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp, false)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.flush();
        }
        if (file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
        if (!tmp.renameTo(file)) {
            try (FileOutputStream fos = new FileOutputStream(file, false)) {
                fos.write(content.getBytes(StandardCharsets.UTF_8));
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format(Locale.US, "%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(Math.abs(input.hashCode()));
        }
    }

    private static String readDeepSeekApiKey(Context context) {
        try {
            String key = SettingsStore.getDeepSeekKey(context);
            if (key == null || key.trim().isEmpty()) {
                key = new SettingsStore(context).getDeepSeekApiKey();
            }
            return key != null ? key.trim() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private static Context safeAppContext(Context context) {
        Context app = context.getApplicationContext();
        return app != null ? app : context;
    }

    static void setHttpClientForTest(OkHttpClient client) {
        synchronized (SrtAiTranslator.class) {
            sHttpClient = client;
        }
    }

    static void resetStateForTest(long retryBackoffMs) {
        sPreferredVariantIndex = 0;
        sRetryBackoffBaseMs = Math.max(0L, retryBackoffMs);
    }

    static int preferredVariantIndexForTest() {
        return sPreferredVariantIndex;
    }

    private static OkHttpClient httpClient() {
        if (sHttpClient == null) {
            synchronized (SrtAiTranslator.class) {
                if (sHttpClient == null) {
                    sHttpClient = new OkHttpClient.Builder()
                            .connectTimeout(20, TimeUnit.SECONDS)
                            .writeTimeout(30, TimeUnit.SECONDS)
                            .readTimeout(90, TimeUnit.SECONDS)
                            .build();
                }
            }
        }
        return sHttpClient;
    }

    private static void notifyProgress(TranslationTask task, Callback cb, int done, int total) {
        if (cb == null || task.isCancelled()) return;
        postMain(() -> {
            if (!task.isCancelled()) cb.onProgress(done, total);
        });
    }

    private static void notifySuccess(TranslationTask task, Callback cb, File file, String content) {
        if (cb == null || task.isCancelled() || !task.markTerminal()) return;
        postMain(() -> cb.onSuccess(file, content));
    }

    private static void notifyError(TranslationTask task, Callback cb, String message) {
        if (cb == null || task.isCancelled() || !task.markTerminal()) return;
        postMain(() -> cb.onError(message));
    }

    private static void postMain(Runnable r) {
        try {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                r.run();
            } else {
                MAIN_HANDLER.post(r);
            }
        } catch (Throwable t) {
            r.run();
        }
    }

    private static final class CancelledException extends Exception {
    }
}
