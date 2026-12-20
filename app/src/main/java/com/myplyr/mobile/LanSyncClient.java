package com.myplyr.mobile;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import com.myplyr.mobile.i18n.T;

/**
 * Cross-device LAN Sync client implementing {@code MYPLYR_SYNC_V1} (PC &lt;-&gt; Android):
 * pairing URI/address parser, peer probe, pull, push, bidirectional merge, and safe
 * local payload builder/applier across {@link StremioStore}, {@link IptvStore}, and
 * {@link HistoryStore}.
 */
public final class LanSyncClient {

    private static final MediaType JSON_MEDIA_TYPE = MediaType.get("application/json; charset=utf-8");

    private static final OkHttpClient HTTP_CLIENT = new OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .followRedirects(false)
            .build();

    private LanSyncClient() {
    }

    // =========================================================================
    // Models
    // =========================================================================

    public static final class PairingTarget {
        @NonNull public final String baseUrl;
        @NonNull public final String pin;

        public PairingTarget(@NonNull String baseUrl, @NonNull String pin) {
            this.baseUrl = baseUrl;
            this.pin = pin;
        }
    }

    public static final class SyncCounts {
        public final int iptv;
        public final int stremioAddons;
        public final int stremioLibrary;
        public final int continueWatching;
        public final int history;

        public SyncCounts(int iptv,
                          int stremioAddons,
                          int stremioLibrary,
                          int continueWatching,
                          int history) {
            this.iptv = Math.max(0, iptv);
            this.stremioAddons = Math.max(0, stremioAddons);
            this.stremioLibrary = Math.max(0, stremioLibrary);
            this.continueWatching = Math.max(0, continueWatching);
            this.history = Math.max(0, history);
        }

        public int total() {
            return iptv + stremioAddons + stremioLibrary + continueWatching + history;
        }

        @NonNull
        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("iptv", iptv);
                obj.put("stremioAddons", stremioAddons);
                obj.put("stremioLibrary", stremioLibrary);
                obj.put("continueWatching", continueWatching);
                obj.put("history", history);
            } catch (JSONException ignored) {
            }
            return obj;
        }

        @NonNull
        public static SyncCounts fromJson(@Nullable JSONObject obj) {
            if (obj == null) return new SyncCounts(0, 0, 0, 0, 0);
            return new SyncCounts(
                    obj.optInt("iptv", 0),
                    obj.optInt("stremioAddons", 0),
                    obj.optInt("stremioLibrary", 0),
                    obj.optInt("continueWatching", 0),
                    obj.optInt("history", 0)
            );
        }
    }

    public static final class PeerInfo {
        public final boolean ok;
        @NonNull public final String appName;
        @NonNull public final String platform;
        @NonNull public final String version;
        @NonNull public final SyncCounts counts;

        public PeerInfo(boolean ok,
                        @Nullable String appName,
                        @Nullable String platform,
                        @Nullable String version,
                        @NonNull SyncCounts counts) {
            this.ok = ok;
            this.appName = StremioModels.safeStr(appName);
            this.platform = StremioModels.safeStr(platform);
            this.version = StremioModels.safeStr(version);
            this.counts = counts;
        }
    }

    public static final class SyncResult {
        public final boolean ok;
        @Nullable public final PeerInfo peerInfo;
        @Nullable public final JSONObject remotePayload;
        @NonNull public final SyncCounts pulled;
        @NonNull public final SyncCounts pushed;
        @NonNull public final String error;

        public SyncResult(boolean ok,
                          @Nullable PeerInfo peerInfo,
                          @Nullable JSONObject remotePayload,
                          @NonNull SyncCounts pulled,
                          @NonNull SyncCounts pushed,
                          @Nullable String error) {
            this.ok = ok;
            this.peerInfo = peerInfo;
            this.remotePayload = remotePayload;
            this.pulled = pulled;
            this.pushed = pushed;
            this.error = StremioModels.safeStr(error);
        }
    }

    // =========================================================================
    // Pairing Input Parser
    // =========================================================================

    /**
     * Parses either a {@code myplyr-sync://v1?url=http://ip:port&pin=123456} pairing URI
     * or a manual host/URL ({@code 192.168.1.5:54321} or {@code http://192.168.1.5:54321})
     * combined with {@code fallbackPin}. Returns {@code null} if invalid or PIN is missing.
     */
    @Nullable
    public static PairingTarget parsePairingInput(@Nullable String raw,
                                                  @Nullable String fallbackPin) {
        if (raw == null) return null;
        String input = raw.trim();
        if (input.isEmpty()) return null;

        String urlPart = "";
        String pinPart = fallbackPin != null ? fallbackPin.trim() : "";

        if (input.regionMatches(true, 0, "myplyr-sync://", 0, "myplyr-sync://".length())) {
            int q = input.indexOf('?');
            if (q < 0 || q >= input.length() - 1) return null;
            String query = input.substring(q + 1);
            String[] pairs = query.split("&");
            for (String pair : pairs) {
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                String k = pair.substring(0, eq).trim().toLowerCase(Locale.ROOT);
                String v = urlDecodeSafe(pair.substring(eq + 1).trim());
                if ("url".equals(k) && !v.isEmpty()) {
                    urlPart = v;
                } else if ("pin".equals(k) && !v.isEmpty()) {
                    pinPart = v;
                }
            }
        } else {
            urlPart = input;
        }

        if (urlPart.isEmpty() || pinPart.isEmpty()) {
            return null;
        }

        String normalized = normalizeBaseUrl(urlPart);
        if (normalized.isEmpty()) return null;
        return new PairingTarget(normalized, pinPart);
    }

    @NonNull
    private static String normalizeBaseUrl(@NonNull String rawUrl) {
        String s = rawUrl.trim();
        if (s.isEmpty()) return "";
        if (!s.regionMatches(true, 0, "http://", 0, 7)
                && !s.regionMatches(true, 0, "https://", 0, 8)) {
            s = "http://" + s;
        }
        int syncIdx = s.toLowerCase(Locale.ROOT).indexOf("/sync/v1");
        if (syncIdx > 0) {
            s = s.substring(0, syncIdx);
        }
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        if (s.equalsIgnoreCase("http:") || s.equalsIgnoreCase("https:")) {
            return "";
        }
        return s;
    }

    @NonNull
    private static String urlDecodeSafe(@NonNull String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8.name());
        } catch (Throwable ignored) {
            return value;
        }
    }

    // =========================================================================
    // Network Operations (Probe / Pull / Push / Bidirectional)
    // =========================================================================

    @NonNull
    public static PeerInfo probePeer(@NonNull PairingTarget target) throws IOException {
        JSONObject obj = getJson(target.baseUrl + "/sync/v1/info", target.pin);
        boolean ok = obj.optBoolean("ok", true);
        return new PeerInfo(
                ok,
                obj.optString("appName", ""),
                obj.optString("platform", ""),
                obj.optString("version", ""),
                SyncCounts.fromJson(obj.optJSONObject("counts"))
        );
    }

    @NonNull
    public static JSONObject pullFromPeer(@NonNull PairingTarget target) throws IOException {
        JSONObject payload = getJson(target.baseUrl + "/sync/v1/export", target.pin);
        String fmt = payload.optString("format", "");
        if (!fmt.isEmpty() && !LanSyncServer.FORMAT_V1.equals(fmt)) {
            throw new IOException(T.tr("صيغة مزامنة غير مدعومة: ", "Unsupported sync format: ") + fmt);
        }
        return payload;
    }

    @NonNull
    public static SyncCounts pushToPeer(@NonNull PairingTarget target,
                                        @NonNull JSONObject payload) throws IOException {
        JSONObject resp = postJson(target.baseUrl + "/sync/v1/import", target.pin, payload);
        if (!resp.optBoolean("ok", false)) {
            String err = StremioModels.safeStr(resp.optString("error", ""));
            throw new IOException(!err.isEmpty() ? err : T.tr("فشل إرسال البيانات للجهاز الآخر", "Failed to send data to the other device"));
        }
        return SyncCounts.fromJson(resp.optJSONObject("merged"));
    }

    /**
     * Performs a pure network bidirectional sync (probe + pull remote payload + push local payload)
     * without requiring an Android {@link Context}. Callers apply {@code result.remotePayload}
     * locally (or use {@link #syncBidirectional(Context, PairingTarget)}).
     */
    @NonNull
    public static SyncResult syncBidirectional(@NonNull PairingTarget target,
                                               @NonNull JSONObject localPayload) throws IOException {
        PeerInfo info = probePeer(target);
        JSONObject remotePayload = pullFromPeer(target);
        SyncCounts pushed = pushToPeer(target, localPayload);
        SyncCounts pulledApprox = countPayloadItems(remotePayload);
        return new SyncResult(true, info, remotePayload, pulledApprox, pushed, "");
    }

    /**
     * Full end-to-end bidirectional sync integrated with Android local stores:
     * snapshots local data, pulls and merges remote data locally, and pushes local data to peer.
     */
    @NonNull
    public static SyncResult syncBidirectional(@NonNull Context context,
                                               @NonNull PairingTarget target) throws IOException {
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        PeerInfo info = probePeer(target);
        JSONObject localPayload = buildLocalSyncPayload(app);
        JSONObject remotePayload = pullFromPeer(target);
        SyncCounts pulled = applySyncPayload(app, remotePayload);
        SyncCounts pushed = pushToPeer(target, localPayload);
        return new SyncResult(true, info, remotePayload, pulled, pushed, "");
    }

    // =========================================================================
    // Local Payload Builder & Applier (StremioStore + IptvStore + HistoryStore)
    // =========================================================================

    @NonNull
    public static SyncCounts getLocalSyncCounts(@NonNull Context context) {
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        int iptv = 0;
        int addons = 0;
        int library = 0;
        int cw = 0;
        int history = 0;

        try {
            StremioStore stremio = StremioStore.get(app);
            addons = stremio.getAddons().size();
            library = stremio.getLibrary().size();
            cw = stremio.getContinueWatching().size();
        } catch (Throwable ignored) {
        }
        try {
            iptv = new IptvStore(app).getAll().size();
        } catch (Throwable ignored) {
        }
        try {
            history = HistoryStore.getInstance(app).getAll().size();
        } catch (Throwable ignored) {
        }
        return new SyncCounts(iptv, addons, library, cw, history);
    }

    @NonNull
    public static JSONObject buildLocalSyncPayload(@NonNull Context context) {
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        JSONObject root = new JSONObject();
        try {
            root.put("format", LanSyncServer.FORMAT_V1);
            root.put("exportedAt", System.currentTimeMillis());
            root.put("platform", "android");

            // 1. Stremio (addons, library, continueWatching, settings)
            JSONObject stremioObj = new JSONObject();
            try {
                stremioObj = StremioStore.get(app).exportJson();
            } catch (Throwable ignored) {
            }
            root.put("stremio", stremioObj);

            // 2. IPTV subscriptions
            JSONArray iptvArr = new JSONArray();
            try {
                List<JSONObject> subs = new IptvStore(app).getAll();
                for (JSONObject sub : subs) {
                    if (sub == null) continue;
                    String type = StremioModels.safeStr(sub.optString("type", IptvStore.TYPE_XTREAM));
                    JSONObject item = new JSONObject();
                    item.put("name", StremioModels.safeStr(sub.optString("name", "")));
                    item.put("type", type.isEmpty() ? IptvStore.TYPE_XTREAM : type);
                    item.put("host", StremioModels.safeStr(sub.optString("server", "")));
                    item.put("user", StremioModels.safeStr(sub.optString("username", "")));
                    item.put("pass", StremioModels.safeStr(sub.optString("password", "")));
                    item.put("url", StremioModels.safeStr(sub.optString("url", "")));
                    JSONArray mirrors = sub.optJSONArray("mirrors");
                    if (mirrors != null && mirrors.length() > 0) {
                        item.put("mirrors", mirrors);
                    }
                    iptvArr.put(item);
                }
            } catch (Throwable ignored) {
            }
            root.put("iptv", iptvArr);

            // 3. Watch History (pos & dur normalized to seconds for MYPLYR_SYNC_V1)
            JSONArray histArr = new JSONArray();
            try {
                List<JSONObject> hist = HistoryStore.getInstance(app).getAll();
                for (JSONObject h : hist) {
                    if (h == null) continue;
                    String url = StremioModels.safeStr(h.optString("url", ""));
                    String key = StremioModels.safeStr(h.optString("key", ""));
                    if (key.isEmpty()) key = url;
                    if (key.isEmpty()) continue;

                    String stremioId = StremioModels.safeStr(h.optString("stremioId", ""));
                    if (stremioId.isEmpty() && key.startsWith("stremio:")) {
                        stremioId = key.substring("stremio:".length());
                    } else if (stremioId.isEmpty() && url.startsWith("stremio:")) {
                        stremioId = url.substring("stremio:".length());
                    }

                    long posMs = Math.max(0L, h.optLong("pos", 0L));
                    long durMs = Math.max(0L, h.optLong("dur", 0L));
                    long updatedAt = Math.max(0L, h.optLong("ts", 0L));

                    JSONObject entry = new JSONObject();
                    entry.put("key", key);
                    entry.put("title", StremioModels.safeStr(h.optString("title", "")));
                    entry.put("url", url);
                    entry.put("type", StremioModels.safeStr(h.optString("type", "vod")));
                    entry.put("pos", posMs / 1000.0);
                    entry.put("dur", durMs / 1000.0);
                    entry.put("poster", StremioModels.safeStr(h.optString("iconUrl", "")));
                    entry.put("stremioId", stremioId);
                    entry.put("updatedAt", updatedAt);
                    histArr.put(entry);
                }
            } catch (Throwable ignored) {
            }
            root.put("history", histArr);
        } catch (JSONException ignored) {
        }
        return root;
    }

    /**
     * Merges a {@code MYPLYR_SYNC_V1} payload safely into local {@link StremioStore},
     * {@link IptvStore}, and {@link HistoryStore}, deduplicating existing items and
     * returning exact per-section merged counts.
     */
    @NonNull
    public static SyncCounts applySyncPayload(@NonNull Context context,
                                              @Nullable JSONObject payload) {
        if (payload == null) return new SyncCounts(0, 0, 0, 0, 0);
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;

        int mergedAddons = 0;
        int mergedLibrary = 0;
        int mergedCw = 0;
        int mergedIptv = 0;
        int mergedHistory = 0;

        // 1. Stremio merge
        JSONObject stremioObj = payload.optJSONObject("stremio");
        if (stremioObj != null) {
            try {
                StremioStore store = StremioStore.get(app);

                Set<String> existingAddonUrls = new HashSet<>();
                for (StremioModels.AddonManifest a : store.getAddons()) {
                    existingAddonUrls.add(StremioClient.normalizeManifestUrl(a.transportUrl).toLowerCase(Locale.ROOT));
                }
                Set<String> existingLibKeys = new HashSet<>();
                for (StremioModels.MetaPreview m : store.getLibrary()) {
                    existingLibKeys.add((m.type + ":" + m.id).toLowerCase(Locale.ROOT));
                }
                Map<String, Long> existingCwTs = new HashMap<>();
                for (StremioModels.ContinueWatchingItem cw : store.getContinueWatching()) {
                    existingCwTs.put(cw.stremioId.toLowerCase(Locale.ROOT), cw.updatedAtMs);
                }

                // Count newly added/newer items accurately before calling merge importJson
                JSONArray addonsArr = stremioObj.optJSONArray("addons");
                if (addonsArr != null) {
                    Set<String> counted = new HashSet<>();
                    for (int i = 0; i < addonsArr.length(); i++) {
                        JSONObject aObj = addonsArr.optJSONObject(i);
                        if (aObj == null) continue;
                        String norm = StremioClient.normalizeManifestUrl(aObj.optString("transportUrl", ""))
                                .toLowerCase(Locale.ROOT);
                        if (!norm.isEmpty() && !existingAddonUrls.contains(norm) && counted.add(norm)) {
                            mergedAddons++;
                        }
                    }
                }
                JSONArray libArr = stremioObj.optJSONArray("library");
                if (libArr != null) {
                    Set<String> counted = new HashSet<>();
                    for (int i = 0; i < libArr.length(); i++) {
                        StremioModels.MetaPreview m = StremioModels.MetaPreview.fromJson(libArr.optJSONObject(i));
                        if (m == null || m.id.isEmpty()) continue;
                        String k = (m.type + ":" + m.id).toLowerCase(Locale.ROOT);
                        if (!existingLibKeys.contains(k) && counted.add(k)) {
                            mergedLibrary++;
                        }
                    }
                }
                JSONArray cwArr = stremioObj.optJSONArray("continueWatching");
                if (cwArr != null) {
                    Set<String> counted = new HashSet<>();
                    for (int i = 0; i < cwArr.length(); i++) {
                        StremioModels.ContinueWatchingItem cw =
                                StremioModels.ContinueWatchingItem.fromJson(cwArr.optJSONObject(i));
                        if (cw == null || cw.stremioId.isEmpty()) continue;
                        String k = cw.stremioId.toLowerCase(Locale.ROOT);
                        Long prevTs = existingCwTs.get(k);
                        if ((prevTs == null || cw.updatedAtMs > prevTs) && counted.add(k)) {
                            mergedCw++;
                        }
                    }
                }

                store.importJson(stremioObj, true);
            } catch (Throwable ignored) {
            }
        }

        // 2. IPTV subscriptions merge
        JSONArray iptvArr = payload.optJSONArray("iptv");
        if (iptvArr != null) {
            try {
                IptvStore iptvStore = new IptvStore(app);
                List<JSONObject> existingSubs = iptvStore.getAll();
                Set<String> existingKeys = new HashSet<>();
                for (JSONObject sub : existingSubs) {
                    if (sub == null) continue;
                    String t = StremioModels.safeStr(sub.optString("type", IptvStore.TYPE_XTREAM)).toLowerCase(Locale.ROOT);
                    if (IptvStore.TYPE_M3U.equals(t)) {
                        String u = StremioModels.safeStr(sub.optString("url", "")).toLowerCase(Locale.ROOT);
                        if (!u.isEmpty()) existingKeys.add("m3u:" + u);
                    } else {
                        String h = IptvStore.normalizeServerUrl(sub.optString("server", "")).toLowerCase(Locale.ROOT);
                        String u = StremioModels.safeStr(sub.optString("username", "")).toLowerCase(Locale.ROOT);
                        if (!h.isEmpty()) existingKeys.add("xtream:" + h + "|" + u);
                    }
                }

                for (int i = 0; i < iptvArr.length(); i++) {
                    JSONObject item = iptvArr.optJSONObject(i);
                    if (item == null) continue;
                    String name = StremioModels.safeStr(item.optString("name", ""));
                    String type = StremioModels.safeStr(item.optString("type", "")).toLowerCase(Locale.ROOT);
                    String host = firstNonEmpty(item.optString("host", ""), item.optString("server", ""));
                    String user = firstNonEmpty(item.optString("user", ""), item.optString("username", ""));
                    String pass = firstNonEmpty(item.optString("pass", ""), item.optString("password", ""));
                    String url = StremioModels.safeStr(item.optString("url", ""));

                    if (type.isEmpty()) {
                        type = (!url.isEmpty() && host.isEmpty()) ? IptvStore.TYPE_M3U : IptvStore.TYPE_XTREAM;
                    }

                    if (IptvStore.TYPE_M3U.equals(type)) {
                        if (url.isEmpty()) continue;
                        String k = "m3u:" + url.toLowerCase(Locale.ROOT);
                        if (existingKeys.add(k)) {
                            iptvStore.addM3u(name, url);
                            mergedIptv++;
                        }
                    } else {
                        if (host.isEmpty()) continue;
                        String normHost = IptvStore.normalizeServerUrl(host);
                        String k = "xtream:" + normHost.toLowerCase(Locale.ROOT) + "|" + user.toLowerCase(Locale.ROOT);
                        if (existingKeys.add(k)) {
                            List<String> mirrors = new ArrayList<>();
                            JSONArray mArr = item.optJSONArray("mirrors");
                            if (mArr == null) mArr = item.optJSONArray("hosts");
                            if (mArr != null) {
                                for (int j = 0; j < mArr.length(); j++) {
                                    String m = StremioModels.safeStr(mArr.optString(j, ""));
                                    if (!m.isEmpty()) mirrors.add(m);
                                }
                            }
                            iptvStore.addXtream(name, normHost, user, pass, mirrors);
                            mergedIptv++;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        // 3. Watch History merge
        JSONArray histArr = payload.optJSONArray("history");
        if (histArr != null) {
            try {
                HistoryStore historyStore = HistoryStore.getInstance(app);
                Map<String, Long> existingTsByUrl = new HashMap<>();
                Map<String, Long> existingPosByUrl = new HashMap<>();
                for (JSONObject h : historyStore.getAll()) {
                    if (h == null) continue;
                    String u = StremioModels.safeStr(h.optString("url", ""));
                    if (!u.isEmpty()) {
                        existingTsByUrl.put(u, h.optLong("ts", 0L));
                        existingPosByUrl.put(u, h.optLong("pos", 0L));
                    }
                }

                for (int i = 0; i < histArr.length(); i++) {
                    JSONObject item = histArr.optJSONObject(i);
                    if (item == null) continue;
                    String key = StremioModels.safeStr(item.optString("key", ""));
                    String title = StremioModels.safeStr(item.optString("title", ""));
                    String url = StremioModels.safeStr(item.optString("url", ""));
                    String stremioId = StremioModels.safeStr(item.optString("stremioId", ""));
                    String type = StremioModels.safeStr(item.optString("type", ""));
                    String poster = firstNonEmpty(item.optString("poster", ""), item.optString("iconUrl", ""));

                    if (url.isEmpty()) {
                        if (!stremioId.isEmpty()) {
                            url = "stremio:" + stremioId;
                        } else if (!key.isEmpty()) {
                            url = key;
                        }
                    }
                    if (url.isEmpty()) continue;
                    if (key.isEmpty()) {
                        key = !stremioId.isEmpty() ? ("stremio:" + stremioId) : url;
                    }
                    if (type.isEmpty()) {
                        type = !stremioId.isEmpty() ? "stremio" : "vod";
                    }

                    long posMs = readMillisFromSecondsOrMs(item, "posMs", "pos");
                    long durMs = readMillisFromSecondsOrMs(item, "durMs", "dur");
                    long incomingTs = item.has("updatedAt") && !item.isNull("updatedAt")
                            ? item.optLong("updatedAt", 0L)
                            : item.optLong("ts", 0L);

                    Long prevTs = existingTsByUrl.get(url);
                    Long prevPos = existingPosByUrl.get(url);
                    boolean isNew = prevTs == null;
                    boolean isNewerAndChanged = !isNew && incomingTs > 0L && incomingTs > prevTs
                            && (prevPos == null || Math.abs(prevPos - posMs) >= 1000L);
                    if (isNew || isNewerAndChanged) {
                        historyStore.addOrUpdate(title, url, poster, type, posMs, durMs, key);
                        existingTsByUrl.put(url, incomingTs > 0L ? incomingTs : System.currentTimeMillis());
                        existingPosByUrl.put(url, posMs);
                        mergedHistory++;
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        return new SyncCounts(mergedIptv, mergedAddons, mergedLibrary, mergedCw, mergedHistory);
    }

    // =========================================================================
    // Low-level HTTP & Helpers
    // =========================================================================

    @NonNull
    private static JSONObject getJson(@NonNull String url, @NonNull String pin) throws IOException {
        Request req = new Request.Builder()
                .url(url)
                .get()
                .header(LanSyncServer.HEADER_PIN, pin)
                .header("Accept", "application/json")
                .build();
        try (Response resp = HTTP_CLIENT.newCall(req).execute()) {
            return parseHttpJsonResponse(resp);
        }
    }

    @NonNull
    private static JSONObject postJson(@NonNull String url,
                                       @NonNull String pin,
                                       @NonNull JSONObject body) throws IOException {
        Request req = new Request.Builder()
                .url(url)
                .post(RequestBody.create(body.toString(), JSON_MEDIA_TYPE))
                .header(LanSyncServer.HEADER_PIN, pin)
                .header("Accept", "application/json")
                .build();
        try (Response resp = HTTP_CLIENT.newCall(req).execute()) {
            return parseHttpJsonResponse(resp);
        }
    }

    @NonNull
    private static JSONObject parseHttpJsonResponse(@NonNull Response resp) throws IOException {
        int code = resp.code();
        ResponseBody rb = resp.body();
        String text = rb != null ? rb.string() : "";
        if (code == 401) {
            throw new IOException(T.tr("رمز PIN غير صحيح (401)", "Incorrect PIN (401)"));
        }
        if (!resp.isSuccessful()) {
            String errMsg = "";
            try {
                if (!text.isEmpty()) {
                    errMsg = StremioModels.safeStr(new JSONObject(text).optString("error", ""));
                }
            } catch (JSONException ignored) {
            }
            throw new IOException(!errMsg.isEmpty() ? errMsg : ("HTTP " + code));
        }
        try {
            return new JSONObject(text);
        } catch (JSONException e) {
            throw new IOException(T.tr("استجابة JSON غير صالحة من الجهاز الآخر", "Invalid JSON response from the other device"), e);
        }
    }

    @NonNull
    private static SyncCounts countPayloadItems(@Nullable JSONObject payload) {
        if (payload == null) return new SyncCounts(0, 0, 0, 0, 0);
        JSONObject st = payload.optJSONObject("stremio");
        int addons = st != null && st.optJSONArray("addons") != null ? st.optJSONArray("addons").length() : 0;
        int lib = st != null && st.optJSONArray("library") != null ? st.optJSONArray("library").length() : 0;
        int cw = st != null && st.optJSONArray("continueWatching") != null
                ? st.optJSONArray("continueWatching").length()
                : 0;
        int iptv = payload.optJSONArray("iptv") != null ? payload.optJSONArray("iptv").length() : 0;
        int hist = payload.optJSONArray("history") != null ? payload.optJSONArray("history").length() : 0;
        return new SyncCounts(iptv, addons, lib, cw, hist);
    }

    private static long readMillisFromSecondsOrMs(@NonNull JSONObject obj,
                                                  @NonNull String msKey,
                                                  @NonNull String secKey) {
        if (obj.has(msKey) && !obj.isNull(msKey)) {
            return Math.max(0L, obj.optLong(msKey, 0L));
        }
        if (obj.has(secKey) && !obj.isNull(secKey)) {
            double sec = obj.optDouble(secKey, 0.0);
            if (Double.isNaN(sec) || Double.isInfinite(sec) || sec <= 0.0) return 0L;
            return Math.round(sec * 1000.0);
        }
        return 0L;
    }

    @NonNull
    private static String firstNonEmpty(@Nullable String a, @Nullable String b) {
        String sa = StremioModels.safeStr(a);
        return !sa.isEmpty() ? sa : StremioModels.safeStr(b);
    }
}
