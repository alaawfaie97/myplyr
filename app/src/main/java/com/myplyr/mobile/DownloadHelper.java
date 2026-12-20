package com.myplyr.mobile;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import com.myplyr.mobile.i18n.T;

public class DownloadHelper {

    public interface DownloadCallback {
        void onDownloadStarted(long downloadId, String filename);
        void onDownloadError(String error);
    }

    public interface BatchDownloadCallback {
        void onBatchDownloadStarted(int totalEnqueued);
        void onBatchDownloadError(String error);
    }

    public static final class SubtitleMergeSpec {
        public final String syncedSubPath;
        public final int embeddedStreamOrdinal;
        public final double scaleFactor;
        public final long offsetMs;

        public SubtitleMergeSpec(String syncedSubPath,
                                 int embeddedStreamOrdinal,
                                 double scaleFactor,
                                 long offsetMs) {
            this.syncedSubPath = syncedSubPath;
            this.embeddedStreamOrdinal = embeddedStreamOrdinal;
            this.scaleFactor = scaleFactor;
            this.offsetMs = offsetMs;
        }
    }

    public static void startDownload(Context context, IptvApiClient apiClient, String title, String streamUrl, String iconUrl, DownloadCallback callback) {
        startDownload(context, apiClient, title, streamUrl, iconUrl, null, null, null, null, callback);
    }

    public static void startDownload(Context context, IptvApiClient apiClient, String title, String streamUrl, String iconUrl, String series, String ep, DownloadCallback callback) {
        startDownload(context, apiClient, title, streamUrl, iconUrl, series, ep, null, null, callback);
    }

    public static void startDownload(Context context, IptvApiClient apiClient, String title, String streamUrl, String iconUrl, String series, String ep, String targetQuality, DownloadCallback callback) {
        startDownload(context, apiClient, title, streamUrl, iconUrl, series, ep, targetQuality, null, callback);
    }

    public static void startDownload(Context context, IptvApiClient apiClient, String title, String streamUrl, String iconUrl, String series, String ep, String targetQuality, SubtitleMergeSpec subSpec, DownloadCallback callback) {
        startDownload(context, apiClient, title, streamUrl, iconUrl, series, ep, targetQuality, subSpec, null, callback);
    }

    public static void startDownload(Context context, IptvApiClient apiClient, String title, String streamUrl, String iconUrl, String series, String ep, String targetQuality, SubtitleMergeSpec subSpec, @Nullable Map<String, String> httpHeaders, DownloadCallback callback) {
        if (context == null || streamUrl == null || streamUrl.trim().isEmpty()) {
            if (callback != null) callback.onDownloadError(T.tr("الرابط غير صالح", "Invalid link"));
            return;
        }

        final String cleanUrl = streamUrl.trim();
        final String chosenQuality = resolveTargetQuality(context, targetQuality);
        final Map<String, String> cleanHeaders = sanitizeHttpHeaders(httpHeaders);

        // When custom HTTP headers (e.g. Stremio proxyHeaders / Debrid) are provided,
        // pass directly to DownloadService so headers are applied on the initial request.
        if (!cleanHeaders.isEmpty()) {
            startServiceDownload(context, 0L, title, cleanUrl, iconUrl, series, ep, chosenQuality, subSpec, cleanHeaders, callback, true);
            return;
        }

        try {
            Toast.makeText(context, context.getString(R.string.resolving_direct), Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }

        IptvApiClient client = (apiClient != null) ? apiClient : new IptvApiClient();
        client.resolveDirectUrl(cleanUrl, new IptvApiClient.Callback<String>() {
            @Override
            public void onSuccess(String resolvedUrl) {
                String finalUrl = (resolvedUrl != null && !resolvedUrl.isEmpty()) ? resolvedUrl : cleanUrl;
                startServiceDownload(context, 0L, title, finalUrl, iconUrl, series, ep, chosenQuality, subSpec, null, callback, true);
            }

            @Override
            public void onError(String error) {
                startServiceDownload(context, 0L, title, cleanUrl, iconUrl, series, ep, chosenQuality, subSpec, null, callback, true);
            }
        });
    }

    public static void showQualityPickerAndDownload(Context context, IptvApiClient apiClient, String title, String streamUrl, String iconUrl, String series, String ep, DownloadCallback callback) {
        showQualityPickerAndDownload(context, apiClient, title, streamUrl, iconUrl, series, ep, null, null, callback);
    }

    public static void showQualityPickerAndDownload(Context context, IptvApiClient apiClient, String title, String streamUrl, String iconUrl, String series, String ep, SubtitleMergeSpec subSpec, DownloadCallback callback) {
        showQualityPickerAndDownload(context, apiClient, title, streamUrl, iconUrl, series, ep, subSpec, null, callback);
    }

    public static void showQualityPickerAndDownload(Context context, IptvApiClient apiClient, String title, String streamUrl, String iconUrl, String series, String ep, SubtitleMergeSpec subSpec, @Nullable Map<String, String> httpHeaders, DownloadCallback callback) {
        if (context == null || streamUrl == null || streamUrl.trim().isEmpty()) {
            if (callback != null) callback.onDownloadError(T.tr("الرابط غير صالح", "Invalid link"));
            return;
        }
        String defQ = resolveTargetQuality(context, null);
        int checked = 0;
        for (int i = 0; i < SettingsStore.DL_QUALITY_OPTIONS.length; i++) {
            if (SettingsStore.DL_QUALITY_OPTIONS[i].equals(defQ)) {
                checked = i;
                break;
            }
        }
        try {
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.download_quality_picker_title)
                    .setSingleChoiceItems(SettingsStore.DL_QUALITY_LABELS, checked, (d, which) -> {
                        String q = SettingsStore.DL_QUALITY_OPTIONS[which];
                        d.dismiss();
                        startDownload(context, apiClient, title, streamUrl, iconUrl, series, ep, q, subSpec, httpHeaders, callback);
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        } catch (Throwable t) {
            startDownload(context, apiClient, title, streamUrl, iconUrl, series, ep, defQ, subSpec, httpHeaders, callback);
        }
    }

    public static void compressExistingDownload(Context context, long downloadId, String targetQuality) {
        if (context == null || downloadId <= 0L) return;
        String q = resolveTargetQuality(context, targetQuality);
        if (SettingsStore.parseTargetHeight(q) <= 0) {
            q = SettingsStore.DL_QUALITY_480;
        }
        try {
            Intent intent = new Intent(context, DownloadService.class);
            intent.setAction(DownloadService.ACTION_COMPRESS);
            intent.putExtra(DownloadService.EXTRA_ID, downloadId);
            intent.putExtra(DownloadService.EXTRA_TARGET_QUALITY, q);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception ignored) {
        }
    }

    private static String resolveTargetQuality(Context context, String explicit) {
        if (explicit != null && !explicit.trim().isEmpty()) {
            return explicit.trim();
        }
        try {
            if (context != null) {
                return new SettingsStore(context).getDownloadQuality();
            }
        } catch (Throwable ignored) {
        }
        return SettingsStore.DL_QUALITY_ORIGINAL;
    }

    public static int startBatchDownload(Context context, List<IptvModels.Episode> episodes, IptvApiClient client) {
        return startBatchDownload(context, episodes, null, client, null);
    }

    public static int startBatchDownload(Context context, List<IptvModels.Episode> episodes, String seriesName, IptvApiClient client) {
        return startBatchDownload(context, episodes, seriesName, client, null);
    }

    public static int startBatchDownload(Context context, List<IptvModels.Episode> episodes, String seriesName, BatchDownloadCallback callback) {
        return startBatchDownload(context, episodes, seriesName, null, callback);
    }

    public static int startBatchDownload(Context context, List<IptvModels.Episode> episodes, BatchDownloadCallback callback) {
        return startBatchDownload(context, episodes, null, null, callback);
    }

    public static int startBatchDownload(Context context, List<IptvModels.Episode> episodes, String seriesName, IptvApiClient client, BatchDownloadCallback callback) {
        if (context == null) {
            if (callback != null) {
                callback.onBatchDownloadError("Context is null");
            }
            return 0;
        }

        if (episodes == null || episodes.isEmpty()) {
            if (callback != null) {
                callback.onBatchDownloadError("Episode list is empty");
            }
            return 0;
        }

        List<IptvModels.Episode> validEpisodes = new ArrayList<>();
        for (IptvModels.Episode ep : episodes) {
            if (ep != null && ep.streamUrl != null && !ep.streamUrl.trim().isEmpty()) {
                validEpisodes.add(ep);
            }
        }

        if (validEpisodes.isEmpty()) {
            if (callback != null) {
                callback.onBatchDownloadError("No valid episodes found");
            }
            return 0;
        }

        long baseId = System.currentTimeMillis();
        String defaultQuality = resolveTargetQuality(context, null);
        int enqueued = 0;
        for (int i = 0; i < validEpisodes.size(); i++) {
            IptvModels.Episode ep = validEpisodes.get(i);
            long id = baseId + i;
            String rawEpTitle = (ep.title != null && !ep.title.trim().isEmpty())
                    ? ep.title.trim()
                    : ("Episode " + (ep.episodeNum != null ? ep.episodeNum : (i + 1)));
            String title = EpisodeTitleHelper.buildIptvEpisodeTitle(seriesName, null, ep.episodeNum, rawEpTitle);
            if (title.isEmpty()) {
                title = (seriesName != null && !seriesName.trim().isEmpty() ? seriesName.trim() + " - " : "") + rawEpTitle;
            }
            try {
                startServiceDownload(context, id, title, ep.streamUrl.trim(), ep.iconUrl, seriesName, ep.episodeNum, defaultQuality, null, null, null, false);
                enqueued++;
            } catch (Throwable ignored) {
            }
        }

        final int totalEnqueued = enqueued;
        Runnable notifyRunnable = () -> {
            try {
                Toast.makeText(context, context.getString(R.string.iptv_download_season_progress, totalEnqueued), Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
            }
            if (callback != null) {
                try {
                    callback.onBatchDownloadStarted(totalEnqueued);
                } catch (Throwable ignored) {
                }
            }
        };

        try {
            if (Looper.getMainLooper() != null) {
                new Handler(Looper.getMainLooper()).post(notifyRunnable);
            } else {
                notifyRunnable.run();
            }
        } catch (Throwable t) {
            notifyRunnable.run();
        }

        return enqueued;
    }

    private static final Pattern VALID_HEADER_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9!#$%&'*+.^_`|~-]{0,127}$");

    /**
     * Sanitizes optional HTTP headers against CRLF / NUL / control-char injection.
     * Drops invalid header names or empty values.
     */
    @NonNull
    public static Map<String, String> sanitizeHttpHeaders(@Nullable Map<String, String> rawHeaders) {
        if (rawHeaders == null || rawHeaders.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> clean = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : rawHeaders.entrySet()) {
            if (entry == null) continue;
            String rawKey = entry.getKey();
            String rawVal = entry.getValue();
            if (rawKey == null || rawVal == null) continue;
            if (containsHeaderControlChars(rawKey)) {
                continue;
            }
            String k = rawKey.trim();
            String v = containsHeaderControlChars(rawVal)
                    ? stripControlChars(rawVal).trim()
                    : rawVal.trim();
            if (!k.isEmpty() && !v.isEmpty() && VALID_HEADER_NAME.matcher(k).matches()) {
                clean.put(k, v);
            }
        }
        return clean.isEmpty() ? Collections.emptyMap() : Collections.unmodifiableMap(clean);
    }

    private static boolean containsHeaderControlChars(@NonNull String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\r' || c == '\n' || c == '\0' || (c < 0x20 && c != '\t') || c == 0x7F) {
                return true;
            }
        }
        return false;
    }

    @NonNull
    private static String stripControlChars(@NonNull String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\r' || c == '\n' || c == '\0' || (c < 0x20 && c != '\t') || c == 0x7F) {
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    @NonNull
    public static String serializeHttpHeadersJson(@Nullable Map<String, String> rawHeaders) {
        Map<String, String> clean = sanitizeHttpHeaders(rawHeaders);
        if (clean.isEmpty()) return "";
        JSONObject obj = new JSONObject();
        for (Map.Entry<String, String> e : clean.entrySet()) {
            try {
                obj.put(e.getKey(), e.getValue());
            } catch (Throwable ignored) {
            }
        }
        return obj.length() > 0 ? obj.toString() : "";
    }

    @NonNull
    public static Map<String, String> parseHttpHeadersJson(@Nullable String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> raw = new LinkedHashMap<>();
        try {
            JSONObject obj = new JSONObject(json.trim());
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if (k != null && !obj.isNull(k)) {
                    raw.put(k, obj.optString(k, ""));
                }
            }
        } catch (Throwable ignored) {
            return Collections.emptyMap();
        }
        return sanitizeHttpHeaders(raw);
    }

    private static void startServiceDownload(Context context, long explicitId, String title, String directUrl, String iconUrl, String series, String ep, String targetQuality, SubtitleMergeSpec subSpec, @Nullable Map<String, String> httpHeaders, DownloadCallback callback, boolean showToast) {
        Handler mainHandler = null;
        try {
            if (Looper.getMainLooper() != null) {
                mainHandler = new Handler(Looper.getMainLooper());
            }
        } catch (Throwable ignored) {
        }

        try {
            String displayTitle = (title != null && !title.trim().isEmpty()) ? title.trim() : LinkStore.autoName(directUrl);

            Intent intent = new Intent(context, DownloadService.class);
            intent.setAction(DownloadService.ACTION_START_DOWNLOAD);
            if (explicitId > 0) {
                intent.putExtra(DownloadService.EXTRA_ID, explicitId);
            }
            intent.putExtra(DownloadService.EXTRA_TITLE, displayTitle);
            intent.putExtra(DownloadService.EXTRA_URL, directUrl);
            if (iconUrl != null && !iconUrl.isEmpty()) {
                intent.putExtra(DownloadService.EXTRA_ICON, iconUrl);
            }
            if (series != null && !series.isEmpty()) {
                intent.putExtra(DownloadService.EXTRA_SERIES, series);
            }
            if (ep != null && !ep.isEmpty()) {
                intent.putExtra(DownloadService.EXTRA_EP, ep);
            }
            if (targetQuality != null && !targetQuality.isEmpty()) {
                intent.putExtra(DownloadService.EXTRA_TARGET_QUALITY, targetQuality);
            }
            if (subSpec != null) {
                if (subSpec.syncedSubPath != null && !subSpec.syncedSubPath.isEmpty()) {
                    intent.putExtra(DownloadService.EXTRA_SYNCED_SUB_PATH, subSpec.syncedSubPath);
                }
                intent.putExtra(DownloadService.EXTRA_EMB_SUB_ORDINAL, subSpec.embeddedStreamOrdinal);
                intent.putExtra(DownloadService.EXTRA_EMB_SUB_SCALE, subSpec.scaleFactor);
                intent.putExtra(DownloadService.EXTRA_EMB_SUB_OFFSET_MS, subSpec.offsetMs);
            }
            String headersJson = serializeHttpHeadersJson(httpHeaders);
            if (!headersJson.isEmpty()) {
                intent.putExtra(DownloadService.EXTRA_HTTP_HEADERS_JSON, headersJson);
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }

            if (showToast || callback != null) {
                Handler finalHandler = mainHandler;
                Runnable r = () -> {
                    if (showToast) {
                        try {
                            Toast.makeText(context, context.getString(R.string.download_started, displayTitle), Toast.LENGTH_SHORT).show();
                        } catch (Throwable ignored) {
                        }
                    }
                    if (callback != null) {
                        try {
                            callback.onDownloadStarted(explicitId > 0 ? explicitId : System.currentTimeMillis(), displayTitle);
                        } catch (Throwable ignored) {
                        }
                    }
                };
                if (finalHandler != null) {
                    finalHandler.post(r);
                } else {
                    r.run();
                }
            }
        } catch (Exception e) {
            Handler finalHandler = mainHandler;
            Runnable r = () -> {
                String err = e.getMessage() != null ? e.getMessage() : T.tr("خطأ أثناء بدء التحميل", "Error while starting the download");
                if (showToast) {
                    try {
                        Toast.makeText(context, context.getString(R.string.download_failed) + ": " + err, Toast.LENGTH_LONG).show();
                    } catch (Throwable ignored) {
                    }
                }
                if (callback != null) {
                    try {
                        callback.onDownloadError(err);
                    } catch (Throwable ignored) {
                    }
                }
            };
            if (finalHandler != null) {
                finalHandler.post(r);
            } else {
                r.run();
            }
        }
    }

    public static void pauseDownload(Context context, long downloadId) {
        if (context == null || downloadId <= 0) return;
        try {
            Intent intent = new Intent(context, DownloadService.class);
            intent.setAction(DownloadService.ACTION_PAUSE);
            intent.putExtra(DownloadService.EXTRA_ID, downloadId);
            context.startService(intent);
        } catch (Exception ignored) {
        }
    }

    public static void resumeDownload(Context context, long downloadId) {
        if (context == null || downloadId <= 0) return;
        try {
            Intent intent = new Intent(context, DownloadService.class);
            intent.setAction(DownloadService.ACTION_RESUME);
            intent.putExtra(DownloadService.EXTRA_ID, downloadId);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception ignored) {
        }
    }

    public static void cancelDownload(Context context, long downloadId) {
        if (context == null || downloadId <= 0) return;
        try {
            Intent intent = new Intent(context, DownloadService.class);
            intent.setAction(DownloadService.ACTION_CANCEL);
            intent.putExtra(DownloadService.EXTRA_ID, downloadId);
            context.startService(intent);
        } catch (Exception ignored) {
        }
    }

    public static String formatFileSize(long bytes) {
        if (bytes <= 0) return "0 MB";
        double kb = bytes / 1024.0;
        double mb = kb / 1024.0;
        double gb = mb / 1024.0;
        if (gb >= 1.0) {
            return String.format(Locale.US, "%.2f GB", gb);
        } else if (mb >= 1.0) {
            return String.format(Locale.US, "%.1f MB", mb);
        } else {
            return String.format(Locale.US, "%.0f KB", kb);
        }
    }
}
