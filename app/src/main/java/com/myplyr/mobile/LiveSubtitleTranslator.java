package com.myplyr.mobile;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import com.myplyr.mobile.i18n.T;

/**
 * مترجم فوري للترجمات المدمجة (Embedded Subtitles) عبر DeepSeek بوضع السرعة الفائقة (بدون تفكير مطوّل).
 * يلتقط السطور لحظة ظهورها على الشاشة، يتحقق من الكاش المحلي أولاً، ويحفظ السياق لترجمة طبيعية.
 */
public final class LiveSubtitleTranslator {

    private static final String TAG = "LiveSubTranslator";
    private static final String DEEPSEEK_URL = "https://api.deepseek.com/chat/completions";
    private static final String DEEPSEEK_MODEL = "deepseek-flash";
    static final String DEEPSEEK_FALLBACK_MODEL = "deepseek-v4-flash";
    static final String DEEPSEEK_CHAT_MODEL = "deepseek-chat";
    static final int FAST_MAX_TOKENS = 220;
    static final int REASONING_FALLBACK_MAX_TOKENS = 2048;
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
    private static final int MAX_CACHE_ENTRIES = 2000;
    private static final int MAX_CONTEXT_PAIRS = 2;
    /** نافذة الاحتفاظ بالطلبات الجارية المتتالية (تطابق سعة 4 خيوط: الجيل الحالي + 3 أجيال سابقة للتسريع 3x). */
    static final long IN_FLIGHT_RETENTION_GENERATIONS = 3L;

    private static final Pattern ASS_OVERRIDE_PATTERN = Pattern.compile("\\{[^}]*\\}");
    private static final Pattern BR_TAG_PATTERN = Pattern.compile("(?i)<br\\s*/?>");
    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<[^>]+>");

    private static volatile OkHttpClient sHttpClient;

    public interface Callback {
        void onTranslated(long generation, @NonNull String translatedText, boolean fromCache);

        void onError(long generation, @NonNull String message, boolean fatalAuthError);
    }

    static final class PendingWaiter {
        final long generation;
        final Callback callback;

        PendingWaiter(long generation, Callback callback) {
            this.generation = generation;
            this.callback = callback;
        }
    }

    static final class InFlightEntry {
        final List<PendingWaiter> waiters = new ArrayList<>(2);
        long maxGeneration;
        @Nullable
        Call activeCall;
        boolean cancelled;

        InFlightEntry(long initialGeneration, Callback callback) {
            this.maxGeneration = initialGeneration;
            this.waiters.add(new PendingWaiter(initialGeneration, callback));
        }
    }

    static final class InFlightTracker {
        final Map<String, InFlightEntry> entries = new HashMap<>();

        @Nullable
        InFlightEntry registerOrJoin(String key, long generation, Callback cb) {
            InFlightEntry existing = entries.get(key);
            if (existing != null && !existing.cancelled) {
                existing.waiters.add(new PendingWaiter(generation, cb));
                if (generation > existing.maxGeneration) {
                    existing.maxGeneration = generation;
                }
                return null;
            }
            InFlightEntry fresh = new InFlightEntry(generation, cb);
            entries.put(key, fresh);
            return fresh;
        }

        @NonNull
        List<Call> pruneOlderThan(long minGeneration) {
            List<Call> toCancel = new ArrayList<>();
            Iterator<Map.Entry<String, InFlightEntry>> it = entries.entrySet().iterator();
            while (it.hasNext()) {
                InFlightEntry entry = it.next().getValue();
                if (entry == null) {
                    it.remove();
                    continue;
                }
                long maxRemaining = Long.MIN_VALUE;
                for (int i = entry.waiters.size() - 1; i >= 0; i--) {
                    PendingWaiter w = entry.waiters.get(i);
                    if (w == null || w.generation < minGeneration) {
                        entry.waiters.remove(i);
                    } else if (w.generation > maxRemaining) {
                        maxRemaining = w.generation;
                    }
                }
                if (entry.waiters.isEmpty()) {
                    entry.cancelled = true;
                    if (entry.activeCall != null) {
                        toCancel.add(entry.activeCall);
                        entry.activeCall = null;
                    }
                    it.remove();
                } else {
                    entry.maxGeneration = maxRemaining;
                }
            }
            return toCancel;
        }

        boolean isStale(InFlightEntry entry, long latestGen) {
            return entry.cancelled || isStaleGeneration(entry.maxGeneration, latestGen);
        }

        @Nullable
        List<PendingWaiter> complete(String key, InFlightEntry entry) {
            if (entries.get(key) == entry) {
                entries.remove(key);
            }
            entry.activeCall = null;
            if (entry.cancelled || entry.waiters.isEmpty()) {
                return null;
            }
            return new ArrayList<>(entry.waiters);
        }

        void discardIfCurrent(String key, InFlightEntry entry) {
            if (entries.get(key) == entry) {
                entries.remove(key);
            }
            entry.activeCall = null;
            entry.cancelled = true;
        }

        @NonNull
        List<Call> cancelAll() {
            List<Call> toCancel = new ArrayList<>();
            for (InFlightEntry entry : entries.values()) {
                if (entry != null) {
                    entry.cancelled = true;
                    if (entry.activeCall != null) {
                        toCancel.add(entry.activeCall);
                        entry.activeCall = null;
                    }
                }
            }
            entries.clear();
            return toCancel;
        }
    }

    private static final class HttpStatusException extends IOException {
        final int statusCode;

        HttpStatusException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }
    }

    private final Context app;
    private final File cacheFile;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final ExecutorService prefetchExecutor = Executors.newFixedThreadPool(2);
    private final ExecutorService diskExecutor = Executors.newSingleThreadExecutor();

    private final Object lock = new Object();
    private final LinkedHashMap<String, String> cache = new LinkedHashMap<String, String>(128, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > MAX_CACHE_ENTRIES;
        }
    };
    private final Deque<String> recentContext = new ArrayDeque<>(MAX_CONTEXT_PAIRS);
    private final InFlightTracker inFlightTracker = new InFlightTracker();
    private final java.util.Set<String> inFlightPrefetchKeys = new java.util.HashSet<>();
    private final java.util.Set<Call> activePrefetchCalls = new java.util.HashSet<>();
    private final AtomicLong latestGeneration = new AtomicLong(0L);
    private final AtomicLong seekFloorGeneration = new AtomicLong(0L);
    private final AtomicLong prefetchEpoch = new AtomicLong(0L);

    private volatile boolean shutDown = false;
    private volatile boolean cacheDirty = false;
    private volatile int preferredVariantIndex = 0;
    private volatile boolean variantVerified = false;
    private final Object variantProbeLock = new Object();
    private long lastPersistMs = 0L;

    public LiveSubtitleTranslator(@NonNull Context context, @NonNull String episodeKey) {
        Context a = context.getApplicationContext();
        this.app = a != null ? a : context;
        File dir = new File(this.app.getFilesDir(), "subs_live_cache");
        String safeKey = (episodeKey != null && !episodeKey.trim().isEmpty()) ? episodeKey.trim() : "default";
        this.cacheFile = new File(dir, sha256Hex(safeKey) + ".json");
        loadCacheAsync();
    }

    // =========================================================================
    // دوال نقية مساعدة (قابلة للاختبار مباشرة)
    // =========================================================================

    @NonNull
    public static String stripSubtitleMarkup(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String s = raw.replace("\r\n", "\n").replace('\r', '\n');
        s = s.replace("\\N", "\n").replace("\\n", "\n");
        s = ASS_OVERRIDE_PATTERN.matcher(s).replaceAll("");
        s = BR_TAG_PATTERN.matcher(s).replaceAll("\n");
        s = HTML_TAG_PATTERN.matcher(s).replaceAll("");
        String[] lines = s.split("\n");
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String trimmed = line.replace('\u00A0', ' ').trim();
            if (!trimmed.isEmpty()) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(trimmed);
            }
        }
        return sb.toString().trim();
    }

    public static boolean isPredominantlyArabic(@Nullable String text) {
        if (text == null || text.isEmpty()) return false;
        int arabicCount = 0;
        int otherLetterCount = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (isArabicChar(ch)) {
                arabicCount++;
            } else if (Character.isLetter(ch)) {
                otherLetterCount++;
            }
        }
        return arabicCount >= 2 && arabicCount >= otherLetterCount;
    }

    private static boolean isArabicChar(char ch) {
        return (ch >= '\u0600' && ch <= '\u06FF')
                || (ch >= '\u0750' && ch <= '\u077F')
                || (ch >= '\u08A0' && ch <= '\u08FF')
                || (ch >= '\uFB50' && ch <= '\uFDFF')
                || (ch >= '\uFE70' && ch <= '\uFEFF');
    }

    public static boolean shouldSkipTranslation(@Nullable String rawText) {
        String clean = stripSubtitleMarkup(rawText);
        if (clean.isEmpty()) return true;
        boolean hasLetter = false;
        for (int i = 0; i < clean.length(); i++) {
            if (Character.isLetter(clean.charAt(i))) {
                hasLetter = true;
                break;
            }
        }
        if (!hasLetter) return true;
        return isPredominantlyArabic(clean);
    }

    @NonNull
    public static String normalizeCacheKey(@Nullable String cleanText) {
        if (cleanText == null) return "";
        return cleanText.replaceAll("[ \\t\\xA0]+", " ").trim();
    }

    @NonNull
    public static String cleanModelOutput(@Nullable String rawOut) {
        if (rawOut == null) return "";
        String s = rawOut.trim();
        if (s.startsWith("```")) {
            int nl = s.indexOf('\n');
            if (nl > 0) {
                s = s.substring(nl + 1).trim();
            } else {
                s = s.substring(3).trim();
            }
            if (s.endsWith("```")) {
                s = s.substring(0, s.length() - 3).trim();
            }
        }
        if (s.length() >= 2) {
            char first = s.charAt(0);
            char last = s.charAt(s.length() - 1);
            if ((first == '"' && last == '"')
                    || (first == '\'' && last == '\'')
                    || (first == '\u00AB' && last == '\u00BB')
                    || (first == '\u201C' && last == '\u201D')) {
                s = s.substring(1, s.length() - 1).trim();
            }
        }
        return s;
    }

    @NonNull
    public static JSONObject buildLiveRequestBody(@NonNull String cleanText,
                                                    @Nullable List<String> recentContext,
                                                    boolean disableThinking) throws Exception {
        return buildLiveRequestBodyWithModel(DEEPSEEK_MODEL, cleanText, recentContext, disableThinking);
    }

    @NonNull
    static JSONObject buildLiveRequestBodyWithModel(@NonNull String model,
                                                    @NonNull String cleanText,
                                                    @Nullable List<String> recentContext,
                                                    boolean disableThinking) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", model);
        int maxTokens = (DEEPSEEK_FALLBACK_MODEL.equals(model) && !disableThinking)
                ? REASONING_FALLBACK_MAX_TOKENS
                : FAST_MAX_TOKENS;
        body.put("max_tokens", maxTokens);
        body.put("temperature", 0.2);

        if (disableThinking) {
            JSONObject thinking = new JSONObject();
            thinking.put("type", "disabled");
            body.put("thinking", thinking);
        }

        JSONArray msgs = new JSONArray();
        JSONObject sys = new JSONObject();
        sys.put("role", "system");
        sys.put("content",
                "أنت مترجم أفلام ومسلسلات فوري. ترجم سطر الحوار التالي إلى عربية طبيعية واضحة ومختصرة. "
                        + "حافظ على فواصل الأسطر إن وُجدت، ولا تضف أي شرح أو مقدمة أو علامات تنصيص.");
        msgs.put(sys);

        StringBuilder userContent = new StringBuilder();
        if (recentContext != null && !recentContext.isEmpty()) {
            userContent.append("سياق الحوار السابق (للفهم فقط، لا تترجمه مجدداً):\n");
            int start = Math.max(0, recentContext.size() - MAX_CONTEXT_PAIRS);
            for (int i = start; i < recentContext.size(); i++) {
                String pair = recentContext.get(i);
                if (pair != null && !pair.trim().isEmpty()) {
                    userContent.append("- ").append(pair.trim()).append('\n');
                }
            }
            userContent.append('\n');
        }
        userContent.append("ترجم هذا السطر الآن:\n").append(cleanText);

        JSONObject usr = new JSONObject();
        usr.put("role", "user");
        usr.put("content", userContent.toString());
        msgs.put(usr);

        body.put("messages", msgs);
        return body;
    }

    // =========================================================================
    // الواجهة التنفيذية
    // =========================================================================

    @Nullable
    public String getCached(@Nullable String rawCueText) {
        String clean = stripSubtitleMarkup(rawCueText);
        if (shouldSkipTranslation(clean)) {
            return clean;
        }
        String key = normalizeCacheKey(clean);
        if (key.isEmpty()) return "";
        synchronized (lock) {
            return cache.get(key);
        }
    }

    public static boolean isStaleGeneration(long generation, long latestGen) {
        return generation < latestGen;
    }

    private long currentKeepCutoff() {
        long latest = latestGeneration.get();
        long rollingCutoff = latest > IN_FLIGHT_RETENTION_GENERATIONS
                ? (latest - IN_FLIGHT_RETENTION_GENERATIONS)
                : 0L;
        return Math.max(seekFloorGeneration.get(), rollingCutoff);
    }

    public void cancelPending(long minGeneration) {
        latestGeneration.accumulateAndGet(minGeneration, Math::max);
        seekFloorGeneration.accumulateAndGet(minGeneration, Math::max);
        List<Call> toCancel;
        synchronized (lock) {
            toCancel = inFlightTracker.pruneOlderThan(minGeneration);
        }
        cancelCalls(toCancel);
    }

    /**
     * يُستدعى عند القفز في الفيديو (Seek): يلغي الطلبات المعلقة، ويمسح سياق الحوار السابق
     * حتى لا يؤثّر حوار المشهد القديم على ترجمة المشهد الجديد، ويعيد ضبط الاستباق.
     */
    public void onSeek(long minGeneration) {
        prefetchEpoch.incrementAndGet();
        latestGeneration.accumulateAndGet(minGeneration, Math::max);
        seekFloorGeneration.accumulateAndGet(minGeneration, Math::max);
        List<Call> toCancel;
        List<Call> prefetchesToCancel;
        synchronized (lock) {
            recentContext.clear();
            inFlightPrefetchKeys.clear();
            prefetchesToCancel = activePrefetchCalls.isEmpty()
                    ? java.util.Collections.emptyList()
                    : new ArrayList<>(activePrefetchCalls);
            activePrefetchCalls.clear();
            toCancel = inFlightTracker.pruneOlderThan(minGeneration);
        }
        cancelCalls(prefetchesToCancel);
        cancelCalls(toCancel);
    }

    int recentContextSizeForTest() {
        synchronized (lock) {
            return recentContext.size();
        }
    }

    void addContextPairForTest(@NonNull String pair) {
        synchronized (lock) {
            while (recentContext.size() >= MAX_CONTEXT_PAIRS) {
                recentContext.pollFirst();
            }
            recentContext.addLast(pair);
        }
    }

    void putCacheForTest(@NonNull String rawCueText, @NonNull String translated) {
        String key = normalizeCacheKey(stripSubtitleMarkup(rawCueText));
        if (key.isEmpty()) return;
        synchronized (lock) {
            cache.put(key, translated);
        }
    }

    @Nullable
    String getCachedForTest(@NonNull String rawCueText) {
        String key = normalizeCacheKey(stripSubtitleMarkup(rawCueText));
        if (key.isEmpty()) return null;
        synchronized (lock) {
            return cache.get(key);
        }
    }

    int preferredVariantIndexForTest() {
        return preferredVariantIndex;
    }

    /**
     * استباق ترجمة العبارات القادمة في الخلفية وحفظها في الذاكرة المؤقتة دون إلغاء العبارة النشطة،
     * لضمان ظهور فوري (0ms) حتى عند التسريع 1.5x–3.0x.
     */
    public void prefetch(@NonNull List<String> upcomingCueTexts) {
        if (shutDown || upcomingCueTexts == null || upcomingCueTexts.isEmpty()) {
            return;
        }
        final String apiKey = readDeepSeekKey();
        if (apiKey.isEmpty()) {
            return;
        }
        final long epoch = prefetchEpoch.get();
        for (String raw : upcomingCueTexts) {
            final String clean = stripSubtitleMarkup(raw);
            if (shouldSkipTranslation(clean)) {
                continue;
            }
            final String key = normalizeCacheKey(clean);
            if (key.isEmpty()) {
                continue;
            }
            final List<String> contextSnapshot;
            synchronized (lock) {
                if (shutDown
                        || cache.containsKey(key)
                        || inFlightTracker.entries.containsKey(key)
                        || !inFlightPrefetchKeys.add(key)) {
                    continue;
                }
                contextSnapshot = new ArrayList<>(recentContext);
            }
            prefetchExecutor.execute(() -> {
                if (shutDown || prefetchEpoch.get() != epoch) {
                    synchronized (lock) {
                        inFlightPrefetchKeys.remove(key);
                    }
                    return;
                }
                try {
                    synchronized (lock) {
                        if (cache.containsKey(key) || inFlightTracker.entries.containsKey(key)) {
                            inFlightPrefetchKeys.remove(key);
                            return;
                        }
                    }
                    String translated = callPrefetchWithFallback(epoch, apiKey, clean, contextSnapshot);
                    String finalText = cleanModelOutput(translated);
                    if (!finalText.isEmpty() && !shutDown && prefetchEpoch.get() == epoch) {
                        synchronized (lock) {
                            cache.put(key, finalText);
                            cacheDirty = true;
                        }
                        schedulePersistIfNeeded();
                    }
                } catch (Throwable ignored) {
                } finally {
                    synchronized (lock) {
                        inFlightPrefetchKeys.remove(key);
                    }
                }
            });
        }
    }

    public interface CueGroupDisplayListener {
        void onDisplayText(@NonNull String text);

        void onTranslationError(@NonNull String message, boolean fatalAuthError);
    }

    /**
     * يدير دورة حياة مجموعات المقاطع الحية ({@code CueGroup}) بحيث:
     * 1) لا تؤدي الفجوات الصامتة الفارغة بين الجمل إلى رفع رقم الجيل وإلغاء طلبات الترجمة الجارية عند السرعات العالية.
     * 2) تُعالج المقاطع المتداخلة ({@code MERGE}) سطراً بسطر، فلا يعود السطر المترجم سابقاً إلى اللغة الأجنبية عند ظهور سطر ثانٍ متزامن معه.
     */
    public static final class CueGroupSession {
        private final LiveSubtitleTranslator translator;
        private final CueGroupDisplayListener listener;
        private final Object sessionLock = new Object();
        private long translateGen = 0L;
        private long displayGen = 0L;
        private List<String> activeCueTexts = java.util.Collections.emptyList();

        public CueGroupSession(@NonNull LiveSubtitleTranslator translator,
                               @NonNull CueGroupDisplayListener listener) {
            this.translator = translator;
            this.listener = listener;
        }

        public void onCueTexts(@Nullable List<String> rawCues) {
            List<String> nonEmpty = new ArrayList<>();
            if (rawCues != null) {
                for (String raw : rawCues) {
                    if (raw != null) {
                        String t = raw.trim();
                        if (!t.isEmpty()) {
                            nonEmpty.add(t);
                        }
                    }
                }
            }

            if (nonEmpty.isEmpty()) {
                synchronized (sessionLock) {
                    displayGen = 0L;
                    activeCueTexts = java.util.Collections.emptyList();
                }
                listener.onDisplayText("");
                return;
            }

            List<String> uncachedToTranslate = new ArrayList<>();
            Set<String> seenUncachedKeys = new HashSet<>();
            for (String cueText : nonEmpty) {
                if (translator.getCached(cueText) == null) {
                    String normKey = normalizeCacheKey(stripSubtitleMarkup(cueText));
                    if (!normKey.isEmpty() && seenUncachedKeys.add(normKey)) {
                        uncachedToTranslate.add(cueText);
                    }
                }
            }

            if (uncachedToTranslate.isEmpty()) {
                synchronized (sessionLock) {
                    displayGen = 0L;
                    activeCueTexts = new ArrayList<>(nonEmpty);
                }
                listener.onDisplayText(composeDisplayText(nonEmpty, null, null));
                return;
            }

            final long gen;
            synchronized (sessionLock) {
                gen = ++translateGen;
                displayGen = gen;
                activeCueTexts = new ArrayList<>(nonEmpty);
            }
            listener.onDisplayText(composeDisplayText(nonEmpty, null, null));

            for (final String rawUncached : uncachedToTranslate) {
                final String uncachedKey = normalizeCacheKey(stripSubtitleMarkup(rawUncached));
                translator.translate(gen, rawUncached, new Callback() {
                    @Override
                    public void onTranslated(long generation, @NonNull String translatedText, boolean fromCache) {
                        List<String> snapshot;
                        synchronized (sessionLock) {
                            if (generation != displayGen || activeCueTexts.isEmpty()) {
                                return;
                            }
                            snapshot = new ArrayList<>(activeCueTexts);
                        }
                        listener.onDisplayText(composeDisplayText(snapshot, uncachedKey, translatedText));
                    }

                    @Override
                    public void onError(long generation, @NonNull String message, boolean fatalAuthError) {
                        listener.onTranslationError(message, fatalAuthError);
                    }
                });
            }
        }

        public void onSeek() {
            final long nextGen;
            synchronized (sessionLock) {
                nextGen = ++translateGen;
                displayGen = 0L;
                activeCueTexts = java.util.Collections.emptyList();
            }
            listener.onDisplayText("");
            translator.onSeek(nextGen);
        }

        public void reset() {
            final long nextGen;
            synchronized (sessionLock) {
                nextGen = ++translateGen;
                displayGen = 0L;
                activeCueTexts = java.util.Collections.emptyList();
            }
            listener.onDisplayText("");
            translator.cancelPending(nextGen);
        }

        long translateGenerationForTest() {
            synchronized (sessionLock) {
                return translateGen;
            }
        }

        @NonNull
        private String composeDisplayText(@NonNull List<String> cues,
                                          @Nullable String justTranslatedKey,
                                          @Nullable String justTranslatedValue) {
            StringBuilder sb = new StringBuilder();
            for (String raw : cues) {
                String line = translator.getCached(raw);
                if (line == null && justTranslatedKey != null && justTranslatedValue != null) {
                    String k = normalizeCacheKey(stripSubtitleMarkup(raw));
                    if (justTranslatedKey.equals(k)) {
                        line = justTranslatedValue;
                    }
                }
                if (line == null) {
                    String cleanFallback = stripSubtitleMarkup(raw);
                    line = cleanFallback.isEmpty() ? raw : cleanFallback;
                }
                String trimmed = line.trim();
                if (!trimmed.isEmpty()) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(trimmed);
                }
            }
            return sb.toString();
        }
    }

    private String callPrefetchWithFallback(long epoch,
                                            String apiKey,
                                            String cleanText,
                                            List<String> contextSnapshot) throws Exception {
        if (!variantVerified) {
            synchronized (variantProbeLock) {
                if (!variantVerified) {
                    return doCallPrefetchWithFallback(epoch, apiKey, cleanText, contextSnapshot);
                }
            }
        }
        return doCallPrefetchWithFallback(epoch, apiKey, cleanText, contextSnapshot);
    }

    private String doCallPrefetchWithFallback(long epoch,
                                              String apiKey,
                                              String cleanText,
                                              List<String> contextSnapshot) throws Exception {
        int startIdx = preferredVariantIndex;
        int count = VARIANT_MODELS.length;
        IOException lastErr = null;
        for (int step = 0; step < count; step++) {
            int idx = (startIdx + step) % count;
            try {
                String res = executePrefetchCall(
                        epoch,
                        apiKey,
                        VARIANT_MODELS[idx],
                        cleanText,
                        contextSnapshot,
                        VARIANT_DISABLE_THINKING[idx]);
                if (cleanModelOutput(res).isEmpty()
                        && DEEPSEEK_FALLBACK_MODEL.equals(VARIANT_MODELS[idx])
                        && step < count - 1) {
                    lastErr = new IOException("empty reasoning output");
                    continue;
                }
                preferredVariantIndex = idx;
                variantVerified = true;
                return res;
            } catch (HttpStatusException hse) {
                lastErr = hse;
                if (shutDown || prefetchEpoch.get() != epoch) {
                    throw hse;
                }
                if (hse.statusCode != 400 && hse.statusCode != 404) {
                    throw hse;
                }
            }
        }
        throw lastErr != null ? lastErr : new IOException("prefetch fallback exhausted");
    }

    private String executePrefetchCall(long epoch,
                                       String apiKey,
                                       String model,
                                       String cleanText,
                                       List<String> contextSnapshot,
                                       boolean disableThinking) throws Exception {
        JSONObject body = buildLiveRequestBodyWithModel(model, cleanText, contextSnapshot, disableThinking);
        RequestBody rb = RequestBody.create(body.toString(),
                MediaType.parse("application/json; charset=utf-8"));
        Request rq = new Request.Builder()
                .url(DEEPSEEK_URL)
                .addHeader("Authorization", "Bearer " + apiKey)
                .addHeader("Content-Type", "application/json")
                .post(rb)
                .build();
        Call call = httpClient().newCall(rq);
        synchronized (lock) {
            if (shutDown || prefetchEpoch.get() != epoch) {
                call.cancel();
                throw new IOException("prefetch superseded");
            }
            activePrefetchCalls.add(call);
        }
        try (Response rs = call.execute()) {
            String resp = rs.body() != null ? rs.body().string() : "";
            if (!rs.isSuccessful()) {
                throw new HttpStatusException(rs.code(), "DeepSeek prefetch " + rs.code());
            }
            JSONObject j = new JSONObject(resp);
            JSONArray choices = j.optJSONArray("choices");
            if (choices == null || choices.length() == 0) return "";
            return choices.getJSONObject(0).getJSONObject("message").optString("content", "");
        } finally {
            synchronized (lock) {
                activePrefetchCalls.remove(call);
            }
        }
    }

    public void translate(long generation, @NonNull String rawCueText, @NonNull Callback cb) {
        if (shutDown) return;

        latestGeneration.accumulateAndGet(generation, Math::max);
        long keepCutoff = currentKeepCutoff();

        final String clean = stripSubtitleMarkup(rawCueText);
        if (shouldSkipTranslation(clean)) {
            pruneStaleCalls(keepCutoff);
            postMain(() -> cb.onTranslated(generation, clean, true));
            return;
        }

        final String key = normalizeCacheKey(clean);
        if (key.isEmpty()) {
            pruneStaleCalls(keepCutoff);
            postMain(() -> cb.onTranslated(generation, clean, true));
            return;
        }

        final List<String> contextSnapshot;
        final InFlightEntry entry;
        final List<Call> staleCalls;
        synchronized (lock) {
            String cached = cache.get(key);
            if (cached != null) {
                staleCalls = inFlightTracker.pruneOlderThan(keepCutoff);
                entry = null;
                contextSnapshot = null;
                postMain(() -> cb.onTranslated(generation, cached, true));
            } else {
                // نُسجّل/نلحق المنتظر قبل تقليم الطلبات القديمة حتى لا نُلغي طلباً قيد التنفيذ لنفس النص المكرّر.
                entry = inFlightTracker.registerOrJoin(key, generation, cb);
                contextSnapshot = (entry != null) ? new ArrayList<>(recentContext) : null;
                staleCalls = inFlightTracker.pruneOlderThan(keepCutoff);
            }
        }
        cancelCalls(staleCalls);

        if (entry == null) return;

        final String apiKey = readDeepSeekKey();
        if (apiKey.isEmpty()) {
            notifyWaitersError(key, entry, T.tr("أضف مفتاح DeepSeek API في الإعدادات أولاً", "Add your DeepSeek API key in Settings first"), true);
            return;
        }

        executor.execute(() -> {
            if (isEntryStaleOrShutdownAndDiscard(key, entry)) {
                return;
            }
            try {
                String translated = callDeepSeekWithFallback(entry, apiKey, clean, contextSnapshot);
                String finalText = cleanModelOutput(translated);
                if (finalText.isEmpty()) {
                    finalText = clean;
                } else {
                    synchronized (lock) {
                        cache.put(key, finalText);
                        cacheDirty = true;
                        while (recentContext.size() >= MAX_CONTEXT_PAIRS) {
                            recentContext.pollFirst();
                        }
                        recentContext.addLast(clean.replace('\n', ' ') + " => " + finalText.replace('\n', ' '));
                    }
                    schedulePersistIfNeeded();
                }
                notifyWaitersSuccess(key, entry, finalText);
            } catch (HttpStatusException hse) {
                if (isEntryStaleOrShutdownAndDiscard(key, entry)) {
                    return;
                }
                boolean fatal = (hse.statusCode == 401 || hse.statusCode == 402);
                String msg;
                if (hse.statusCode == 401) {
                    msg = T.tr("مفتاح DeepSeek غير صحيح (401)", "DeepSeek API key is incorrect (401)");
                } else if (hse.statusCode == 402) {
                    msg = T.tr("رصيد DeepSeek منتهٍ (402)", "DeepSeek balance is exhausted (402)");
                } else if (hse.statusCode == 429) {
                    msg = T.tr("ضغط مؤقت على DeepSeek (429)", "Temporary load on DeepSeek (429)");
                } else {
                    msg = T.tr("تعذرت الترجمة الفورية (", "Live translation failed (") + hse.statusCode + ")";
                }
                notifyWaitersError(key, entry, msg, fatal);
            } catch (Exception e) {
                if (isEntryStaleOrShutdownAndDiscard(key, entry)) {
                    return;
                }
                Log.w(TAG, "translate failed: " + e.getMessage());
                notifyWaitersError(key, entry, T.tr("تعذر الاتصال بـ DeepSeek", "Could not reach DeepSeek"), false);
            }
        });
    }

    public void shutdown() {
        shutDown = true;
        prefetchEpoch.incrementAndGet();
        List<Call> callsToCancel;
        List<Call> prefetchesToCancel;
        synchronized (lock) {
            callsToCancel = inFlightTracker.cancelAll();
            inFlightPrefetchKeys.clear();
            prefetchesToCancel = activePrefetchCalls.isEmpty()
                    ? java.util.Collections.emptyList()
                    : new ArrayList<>(activePrefetchCalls);
            activePrefetchCalls.clear();
        }
        cancelCalls(prefetchesToCancel);
        cancelCalls(callsToCancel);
        executor.shutdownNow();
        prefetchExecutor.shutdownNow();
        diskExecutor.execute(() -> {
            if (cacheDirty) {
                persistCacheSync();
            }
        });
        diskExecutor.shutdown();
    }

    // =========================================================================
    // الشبكة والتخزين المؤقت
    // =========================================================================

    private void pruneStaleCalls(long minGeneration) {
        List<Call> toCancel;
        synchronized (lock) {
            toCancel = inFlightTracker.pruneOlderThan(minGeneration);
        }
        cancelCalls(toCancel);
    }

    private static void cancelCalls(@Nullable List<Call> calls) {
        if (calls == null || calls.isEmpty()) return;
        for (Call c : calls) {
            try {
                c.cancel();
            } catch (Throwable ignored) {
            }
        }
    }

    private boolean isEntryStaleOrShutdown(InFlightEntry entry) {
        if (shutDown) return true;
        long keepCutoff = currentKeepCutoff();
        synchronized (lock) {
            return inFlightTracker.isStale(entry, keepCutoff);
        }
    }

    private boolean isEntryStaleOrShutdownAndDiscard(String key, InFlightEntry entry) {
        if (shutDown) {
            synchronized (lock) {
                inFlightTracker.discardIfCurrent(key, entry);
            }
            return true;
        }
        long keepCutoff = currentKeepCutoff();
        synchronized (lock) {
            if (inFlightTracker.isStale(entry, keepCutoff)) {
                inFlightTracker.discardIfCurrent(key, entry);
                return true;
            }
            return false;
        }
    }

    private String callDeepSeekWithFallback(InFlightEntry entry, String apiKey, String cleanText, List<String> contextSnapshot)
            throws IOException {
        if (!variantVerified) {
            synchronized (variantProbeLock) {
                if (!variantVerified) {
                    return doCallDeepSeekWithFallback(entry, apiKey, cleanText, contextSnapshot);
                }
            }
        }
        return doCallDeepSeekWithFallback(entry, apiKey, cleanText, contextSnapshot);
    }

    private String doCallDeepSeekWithFallback(InFlightEntry entry, String apiKey, String cleanText, List<String> contextSnapshot)
            throws IOException {
        int startIdx = preferredVariantIndex;
        int count = VARIANT_MODELS.length;
        IOException lastErr = null;
        for (int step = 0; step < count; step++) {
            int idx = (startIdx + step) % count;
            try {
                String res = executeCall(
                        entry,
                        apiKey,
                        VARIANT_MODELS[idx],
                        cleanText,
                        contextSnapshot,
                        VARIANT_DISABLE_THINKING[idx]);
                if (cleanModelOutput(res).isEmpty()
                        && DEEPSEEK_FALLBACK_MODEL.equals(VARIANT_MODELS[idx])
                        && step < count - 1) {
                    lastErr = new IOException("empty reasoning output");
                    continue;
                }
                preferredVariantIndex = idx;
                variantVerified = true;
                return res;
            } catch (HttpStatusException hse) {
                lastErr = hse;
                if (isEntryStaleOrShutdown(entry)) {
                    throw hse;
                }
                if (hse.statusCode != 400 && hse.statusCode != 404) {
                    throw hse;
                }
            }
        }
        throw lastErr != null ? lastErr : new IOException("DeepSeek fallback exhausted");
    }

    private String executeCall(InFlightEntry entry,
                               String apiKey,
                               String model,
                               String cleanText,
                               List<String> contextSnapshot,
                               boolean disableThinking) throws IOException {
        try {
            JSONObject body = buildLiveRequestBodyWithModel(model, cleanText, contextSnapshot, disableThinking);
            RequestBody rb = RequestBody.create(body.toString(),
                    MediaType.parse("application/json; charset=utf-8"));
            Request rq = new Request.Builder()
                    .url(DEEPSEEK_URL)
                    .addHeader("Authorization", "Bearer " + apiKey)
                    .addHeader("Content-Type", "application/json")
                    .post(rb)
                    .build();

            Call call = httpClient().newCall(rq);
            synchronized (lock) {
                if (shutDown || inFlightTracker.isStale(entry, currentKeepCutoff())) {
                    call.cancel();
                    throw new IOException("cancelled");
                }
                entry.activeCall = call;
            }
            try (Response rs = call.execute()) {
                String resp = rs.body() != null ? rs.body().string() : "";
                if (!rs.isSuccessful()) {
                    throw new HttpStatusException(rs.code(), "DeepSeek " + rs.code() + ": " + resp);
                }
                JSONObject j = new JSONObject(resp);
                JSONArray choices = j.optJSONArray("choices");
                if (choices == null || choices.length() == 0) return "";
                return choices.getJSONObject(0).getJSONObject("message").optString("content", "");
            } finally {
                synchronized (lock) {
                    if (entry.activeCall == call) {
                        entry.activeCall = null;
                    }
                }
            }
        } catch (HttpStatusException hse) {
            throw hse;
        } catch (IOException ioe) {
            throw ioe;
        } catch (Exception e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    private void notifyWaitersSuccess(String key, InFlightEntry entry, String result) {
        List<PendingWaiter> waiters;
        synchronized (lock) {
            waiters = inFlightTracker.complete(key, entry);
        }
        if (waiters == null || waiters.isEmpty() || shutDown) return;
        postMain(() -> {
            if (shutDown) return;
            for (PendingWaiter w : waiters) {
                w.callback.onTranslated(w.generation, result, false);
            }
        });
    }

    private void notifyWaitersError(String key, InFlightEntry entry, String message, boolean fatal) {
        List<PendingWaiter> waiters;
        synchronized (lock) {
            waiters = inFlightTracker.complete(key, entry);
        }
        if (waiters == null || waiters.isEmpty() || shutDown) return;
        postMain(() -> {
            if (shutDown) return;
            for (PendingWaiter w : waiters) {
                w.callback.onError(w.generation, message, fatal);
            }
        });
    }

    private void loadCacheAsync() {
        diskExecutor.execute(() -> {
            if (!cacheFile.exists() || cacheFile.length() <= 0L) return;
            try (FileInputStream fis = new FileInputStream(cacheFile);
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = fis.read(buf)) != -1) {
                    bos.write(buf, 0, n);
                }
                String raw = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                JSONObject obj = new JSONObject(raw);
                synchronized (lock) {
                    Iterator<String> keys = obj.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        String v = obj.optString(k, "");
                        if (!k.isEmpty() && !v.isEmpty() && !cache.containsKey(k)) {
                            cache.put(k, v);
                        }
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "loadCacheAsync warning: " + t.getMessage());
            }
        });
    }

    private void schedulePersistIfNeeded() {
        long now = System.currentTimeMillis();
        synchronized (lock) {
            if (now - lastPersistMs < 3500L) return;
            lastPersistMs = now;
        }
        if (shutDown) return;
        diskExecutor.execute(this::persistCacheSync);
    }

    private void persistCacheSync() {
        JSONObject snapshot = new JSONObject();
        synchronized (lock) {
            cacheDirty = false;
            try {
                for (Map.Entry<String, String> entry : cache.entrySet()) {
                    snapshot.put(entry.getKey(), entry.getValue());
                }
            } catch (Throwable t) {
                return;
            }
        }
        try {
            File parent = cacheFile.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            File tmp = new File(parent, cacheFile.getName() + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp, false)) {
                fos.write(snapshot.toString().getBytes(StandardCharsets.UTF_8));
                fos.flush();
            }
            if (cacheFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                cacheFile.delete();
            }
            if (!tmp.renameTo(cacheFile)) {
                try (FileOutputStream fos = new FileOutputStream(cacheFile, false)) {
                    fos.write(snapshot.toString().getBytes(StandardCharsets.UTF_8));
                }
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        } catch (Throwable t) {
            Log.w(TAG, "persistCacheSync warning: " + t.getMessage());
        }
    }

    private String readDeepSeekKey() {
        try {
            String key = SettingsStore.getDeepSeekKey(app);
            if (key == null || key.trim().isEmpty()) {
                key = new SettingsStore(app).getDeepSeekApiKey();
            }
            return key != null ? key.trim() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private void postMain(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
        } else {
            mainHandler.post(r);
        }
    }

    static void setHttpClientForTest(@Nullable OkHttpClient client) {
        synchronized (LiveSubtitleTranslator.class) {
            sHttpClient = client;
        }
    }

    private static OkHttpClient httpClient() {
        if (sHttpClient == null) {
            synchronized (LiveSubtitleTranslator.class) {
                if (sHttpClient == null) {
                    sHttpClient = new OkHttpClient.Builder()
                            .connectTimeout(8, TimeUnit.SECONDS)
                            .writeTimeout(10, TimeUnit.SECONDS)
                            .readTimeout(15, TimeUnit.SECONDS)
                            .build();
                }
            }
        }
        return sHttpClient;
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
}
