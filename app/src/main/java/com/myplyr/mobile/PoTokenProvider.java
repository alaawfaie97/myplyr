package com.myplyr.mobile;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * موفّر {@code po_token} لروابط يوتيوب عبر تنفيذ تحدّي BotGuard داخل WebView
 * باستخدام {@code file:///android_asset/po_token.html} على الخيط الرئيسي،
 * مع مهلة آمنة وتخزين مؤقت ورجوع صامت ({@code null}) عند تعذّر الشبكة أو BotGuard.
 */
public final class PoTokenProvider {

    private static final String TAG = "PoTokenProvider";

    private static final String ASSET_URL = "file:///android_asset/po_token.html";
    private static final String PREFS_NAME = "myplyr_po_token";
    private static final String KEY_TOKEN = "po_token";
    private static final String KEY_EXPIRY = "po_token_expiry";

    private static final String YT_ATT_GET_URL = "https://www.youtube.com/youtubei/v1/att/get?prettyPrint=false";
    private static final String WAA_GENERATE_IT_URL = "https://jnn-pa.googleapis.com/$rpc/google.internal.waa.v1.Waa/GenerateIT";
    private static final String YT_REQUEST_KEY = "O43z0dpjhgX20SCx4KAo";
    private static final String WEB_USER_AGENT = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";

    private static final long CACHE_TTL_MS = 6L * 60L * 60L * 1000L; // 6 ساعات
    private static final long TIMEOUT_MS = 12_000L;

    private static final Object LOCK = new Object();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private static volatile String sCachedToken;
    private static volatile long sCachedExpiryMs;
    private static volatile OkHttpClient sHttpClient;

    private PoTokenProvider() {
    }

    /** يتحقق مما إذا كان الرابط تابعاً ليوتيوب. */
    public static boolean isYouTubeUrl(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.contains("youtube.com/")
                || lower.contains("youtu.be/")
                || lower.contains("youtube-nocookie.com/")
                || lower.contains("music.youtube.com/");
    }

    /** يمسح رمز po_token المخزن مؤقتاً. */
    public static void clearCache(Context context) {
        synchronized (LOCK) {
            sCachedToken = null;
            sCachedExpiryMs = 0L;
            if (context != null) {
                try {
                    Context app = context.getApplicationContext();
                    (app != null ? app : context)
                            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .clear()
                            .apply();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /**
     * يُرجع {@code po_token} صالحاً من الكاش أو يولّده عبر {@code po_token.html}،
     * أو يعيد {@code null} بأمان إذا تعذّر التوليد أو انتهت المهلة.
     * يجب استدعاؤها من خيط خلفي (عند الاستدعاء من الخيط الرئيسي تُعيد الكاش فقط).
     */
    public static String getPoToken(Context context) {
        return getPoToken(context, null);
    }

    public static String getPoToken(Context context, String customIdentifier) {
        if (context == null) return null;
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;

        String cached = readValidCachedToken(app);
        if (cached != null) return cached;

        // لا نحظر الخيط الرئيسي أبداً لأن WebView يعمل عليه
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return null;
        }

        synchronized (LOCK) {
            cached = readValidCachedToken(app);
            if (cached != null) return cached;

            try {
                String generated = generateFreshPoToken(app, customIdentifier);
                if (generated != null && !generated.trim().isEmpty()) {
                    saveCachedToken(app, generated.trim());
                    return generated.trim();
                }
            } catch (Throwable t) {
                Log.w(TAG, "po_token generation failed (falling back to null): " + t.getMessage());
            }
            return null;
        }
    }

    private static String readValidCachedToken(Context app) {
        long now = System.currentTimeMillis();
        if (sCachedToken != null && !sCachedToken.isEmpty() && now < sCachedExpiryMs) {
            return sCachedToken;
        }
        try {
            SharedPreferences sp = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String tok = sp.getString(KEY_TOKEN, null);
            long exp = sp.getLong(KEY_EXPIRY, 0L);
            if (tok != null && !tok.isEmpty() && now < exp) {
                sCachedToken = tok;
                sCachedExpiryMs = exp;
                return tok;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void saveCachedToken(Context app, String token) {
        long exp = System.currentTimeMillis() + CACHE_TTL_MS;
        sCachedToken = token;
        sCachedExpiryMs = exp;
        try {
            app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_TOKEN, token)
                    .putLong(KEY_EXPIRY, exp)
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    private static String generateFreshPoToken(Context app, String customIdentifier) {
        long deadlineMs = System.currentTimeMillis() + TIMEOUT_MS;

        ChallengePayload challenge = fetchChallenge(customIdentifier);
        if (challenge == null || challenge.challengeJson == null) {
            return null;
        }

        final CountDownLatch bgLatch = new CountDownLatch(1);
        final CountDownLatch tokenLatch = new CountDownLatch(1);
        final AtomicReference<String> bgResponseRef = new AtomicReference<>();
        final AtomicReference<String> poTokenRef = new AtomicReference<>();
        final AtomicReference<String> errorRef = new AtomicReference<>();
        final AtomicReference<WebView> webViewRef = new AtomicReference<>();

        final String challengeJsonString = challenge.challengeJson.toString();

        try {
            MAIN_HANDLER.post(() -> {
                try {
                    WebView wv = createBridgeWebView(app, bgLatch, tokenLatch, bgResponseRef, poTokenRef, errorRef, challengeJsonString);
                    webViewRef.set(wv);
                    wv.loadUrl(ASSET_URL);
                } catch (Throwable t) {
                    errorRef.set(t.getMessage());
                    bgLatch.countDown();
                    tokenLatch.countDown();
                }
            });

            long rem1 = Math.max(500L, deadlineMs - System.currentTimeMillis());
            if (!bgLatch.await(rem1, TimeUnit.MILLISECONDS)) {
                Log.w(TAG, "BotGuard WebView snapshot timed out");
                return null;
            }
            String bgResponse = bgResponseRef.get();
            if (bgResponse == null || bgResponse.isEmpty() || errorRef.get() != null) {
                Log.w(TAG, "BotGuard snapshot failed: " + errorRef.get());
                return null;
            }

            String integrityToken = exchangeIntegrityToken(bgResponse);
            if (integrityToken == null || integrityToken.isEmpty()) {
                return null;
            }

            String identifier = challenge.identifier != null && !challenge.identifier.isEmpty()
                    ? challenge.identifier
                    : (customIdentifier != null && !customIdentifier.isEmpty() ? customIdentifier : "web");
            String idB64 = Base64.encodeToString(identifier.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);

            final String itJs = JSONObject.quote(integrityToken);
            final String idJs = JSONObject.quote(idB64);

            MAIN_HANDLER.post(() -> {
                WebView wv = webViewRef.get();
                if (wv == null) {
                    tokenLatch.countDown();
                    return;
                }
                String js = "(function(){"
                        + "try {"
                        + "  if (!window.__bgResult || !window.__bgResult.webPoSignalOutput) {"
                        + "    AndroidPoBridge.onError('Missing webPoSignalOutput'); return;"
                        + "  }"
                        + "  function b64ToU8(s){"
                        + "    var norm = s.replace(/-/g,'+').replace(/_/g,'/');"
                        + "    while (norm.length % 4) norm += '=';"
                        + "    var bin = atob(norm); var arr = new Uint8Array(bin.length);"
                        + "    for (var i=0;i<bin.length;i++) arr[i]=bin.charCodeAt(i);"
                        + "    return arr;"
                        + "  }"
                        + "  var itBytes = b64ToU8(" + itJs + ");"
                        + "  var idBytes = b64ToU8(" + idJs + ");"
                        + "  var tokBytes = obtainPoToken(window.__bgResult.webPoSignalOutput, itBytes, idBytes);"
                        + "  var bin = '';"
                        + "  for (var i=0;i<tokBytes.length;i++) bin += String.fromCharCode(tokBytes[i]);"
                        + "  var b64url = btoa(bin).replace(/\\+/g,'-').replace(/\\//g,'_');"
                        + "  AndroidPoBridge.onPoTokenReady(b64url);"
                        + "} catch (e) { AndroidPoBridge.onError(String(e)); }"
                        + "})();";
                wv.evaluateJavascript(js, null);
            });

            long rem2 = Math.max(500L, deadlineMs - System.currentTimeMillis());
            if (!tokenLatch.await(rem2, TimeUnit.MILLISECONDS)) {
                Log.w(TAG, "obtainPoToken timed out");
                return null;
            }
            return poTokenRef.get();
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Throwable t) {
            Log.w(TAG, "generateFreshPoToken error", t);
            return null;
        } finally {
            MAIN_HANDLER.post(() -> {
                WebView wv = webViewRef.getAndSet(null);
                if (wv != null) {
                    try {
                        wv.stopLoading();
                        wv.removeJavascriptInterface("AndroidPoBridge");
                        wv.destroy();
                    } catch (Throwable ignored) {
                    }
                }
            });
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private static WebView createBridgeWebView(Context app,
                                                CountDownLatch bgLatch,
                                                CountDownLatch tokenLatch,
                                                AtomicReference<String> bgResponseRef,
                                                AtomicReference<String> poTokenRef,
                                                AtomicReference<String> errorRef,
                                                String challengeJsonString) {
        WebView wv = new WebView(app);
        WebSettings settings = wv.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setUserAgentString(WEB_USER_AGENT);

        wv.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void onBotGuardReady(String botguardResponse) {
                bgResponseRef.set(botguardResponse);
                bgLatch.countDown();
            }

            @JavascriptInterface
            public void onPoTokenReady(String poToken) {
                poTokenRef.set(poToken);
                tokenLatch.countDown();
            }

            @JavascriptInterface
            public void onError(String message) {
                errorRef.set(message);
                bgLatch.countDown();
                tokenLatch.countDown();
            }
        }, "AndroidPoBridge");

        final boolean[] pageStarted = {false};
        wv.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                if (pageStarted[0]) return;
                pageStarted[0] = true;
                String js = "(function(){"
                        + "try {"
                        + "  var data = " + challengeJsonString + ";"
                        + "  runBotGuard(data).then(function(res){"
                        + "    window.__bgResult = res;"
                        + "    AndroidPoBridge.onBotGuardReady(String((res && res.botguardResponse) || ''));"
                        + "  }).catch(function(err){"
                        + "    AndroidPoBridge.onError(String(err));"
                        + "  });"
                        + "} catch (e) { AndroidPoBridge.onError(String(e)); }"
                        + "})();";
                view.evaluateJavascript(js, null);
            }

            @Override
            public void onReceivedError(WebView view, android.webkit.WebResourceRequest request,
                                        android.webkit.WebResourceError error) {
                if (request == null || request.isForMainFrame()) {
                    errorRef.set("WebView load error");
                    bgLatch.countDown();
                    tokenLatch.countDown();
                }
            }
        });
        return wv;
    }

    private static ChallengePayload fetchChallenge(String customIdentifier) {
        try {
            JSONObject body = new JSONObject();
            JSONObject ctx = new JSONObject();
            JSONObject client = new JSONObject();
            client.put("clientName", "WEB");
            client.put("clientVersion", "2.20250101.00.00");
            ctx.put("client", client);
            body.put("context", ctx);
            body.put("engagementType", "ENGAGEMENT_TYPE_UNBOUND");

            RequestBody rb = RequestBody.create(body.toString(),
                    MediaType.parse("application/json; charset=utf-8"));
            Request req = new Request.Builder()
                    .url(YT_ATT_GET_URL)
                    .addHeader("User-Agent", WEB_USER_AGENT)
                    .addHeader("Content-Type", "application/json")
                    .post(rb)
                    .build();

            try (Response resp = httpClient().newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) return null;
                JSONObject json = new JSONObject(resp.body().string());
                JSONObject responseContext = json.optJSONObject("responseContext");
                String visitorData = responseContext != null ? responseContext.optString("visitorData", "") : "";
                String identifier = (customIdentifier != null && !customIdentifier.isEmpty())
                        ? customIdentifier : visitorData;

                JSONObject bgChallenge = json.optJSONObject("bgChallenge");
                if (bgChallenge == null) return null;

                JSONObject challengeData = new JSONObject();
                String globalName = bgChallenge.optString("globalName", "");
                String program = bgChallenge.optString("program", "");
                if (globalName.isEmpty() || program.isEmpty()) return null;

                JSONObject interpObj = bgChallenge.optJSONObject("interpreterJavascript");
                String interpJs = interpObj != null
                        ? interpObj.optString("privateDoNotAccessOrElseSafeScriptWrappedValue", "")
                        : "";

                if (interpJs.isEmpty()) {
                    JSONObject interpUrlObj = bgChallenge.optJSONObject("interpreterUrl");
                    String interpUrl = interpUrlObj != null
                            ? interpUrlObj.optString("privateDoNotAccessOrElseTrustedResourceUrlWrappedValue", "")
                            : bgChallenge.optString("interpreterUrl", "");
                    if (interpUrl.startsWith("//")) interpUrl = "https:" + interpUrl;
                    if (!interpUrl.isEmpty()) {
                        interpJs = fetchText(interpUrl);
                    }
                }
                if (interpJs == null || interpJs.isEmpty()) return null;

                JSONObject wrapped = new JSONObject();
                wrapped.put("privateDoNotAccessOrElseSafeScriptWrappedValue", interpJs);
                challengeData.put("interpreterJavascript", wrapped);
                challengeData.put("globalName", globalName);
                challengeData.put("program", program);
                return new ChallengePayload(challengeData, identifier);
            }
        } catch (Throwable t) {
            Log.w(TAG, "fetchChallenge failed: " + t.getMessage());
            return null;
        }
    }

    private static String exchangeIntegrityToken(String botguardResponse) {
        try {
            JSONArray payload = new JSONArray();
            payload.put(YT_REQUEST_KEY);
            payload.put(botguardResponse);

            RequestBody rb = RequestBody.create(payload.toString(),
                    MediaType.parse("application/json+protobuf; charset=UTF-8"));
            Request req = new Request.Builder()
                    .url(WAA_GENERATE_IT_URL)
                    .addHeader("User-Agent", WEB_USER_AGENT)
                    .addHeader("Origin", "https://www.youtube.com")
                    .addHeader("Referer", "https://www.youtube.com/")
                    .post(rb)
                    .build();

            try (Response resp = httpClient().newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) return null;
                String raw = resp.body().string();
                JSONArray arr = new JSONArray(raw);
                if (arr.length() > 0) {
                    String token = arr.optString(0, "");
                    return token.isEmpty() ? null : token;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "exchangeIntegrityToken failed: " + t.getMessage());
        }
        return null;
    }

    private static String fetchText(String url) {
        try {
            Request req = new Request.Builder()
                    .url(url)
                    .addHeader("User-Agent", WEB_USER_AGENT)
                    .get()
                    .build();
            try (Response resp = httpClient().newCall(req).execute()) {
                if (resp.isSuccessful() && resp.body() != null) {
                    return resp.body().string();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static OkHttpClient httpClient() {
        if (sHttpClient == null) {
            synchronized (PoTokenProvider.class) {
                if (sHttpClient == null) {
                    sHttpClient = new OkHttpClient.Builder()
                            .connectTimeout(6, TimeUnit.SECONDS)
                            .readTimeout(8, TimeUnit.SECONDS)
                            .writeTimeout(6, TimeUnit.SECONDS)
                            .build();
                }
            }
        }
        return sHttpClient;
    }

    private static final class ChallengePayload {
        final JSONObject challengeJson;
        final String identifier;

        ChallengePayload(JSONObject challengeJson, String identifier) {
            this.challengeJson = challengeJson;
            this.identifier = identifier;
        }
    }
}
