package com.myplyr.mobile;

import android.content.Context;
import android.net.Uri;

import org.json.JSONObject;

import java.io.File;
import java.util.List;

public class MediaPlayResolver {

    public static JSONObject getCompletedDownload(Context context, String url, String title) {
        if (context == null) return null;
        DownloadStore store = DownloadStore.getInstance(context);

        // 1. Match by URL
        if (url != null && !url.trim().isEmpty()) {
            JSONObject dl = store.getByUrl(url.trim());
            if (isCompletedAndExists(dl)) {
                return dl;
            }
        }

        // 2. Match by Title
        if (title != null && !title.trim().isEmpty()) {
            String targetTitle = title.trim();
            List<JSONObject> all = store.getAll();
            for (JSONObject o : all) {
                if (targetTitle.equalsIgnoreCase(o.optString("title", "").trim())) {
                    if (isCompletedAndExists(o)) {
                        return o;
                    }
                }
            }
        }

        return null;
    }

    public static boolean isDownloaded(Context context, String url, String title) {
        return getCompletedDownload(context, url, title) != null;
    }

    public static String resolveLocalPlayUrl(Context context, String url, String title) {
        JSONObject dl = getCompletedDownload(context, url, title);
        if (dl == null) return null;

        String filePath = dl.optString("filePath");
        if (filePath != null && !filePath.trim().isEmpty()) {
            File f = new File(filePath.trim());
            if (f.exists() && f.length() > 0) {
                return Uri.fromFile(f).toString();
            }
        }

        String localUri = dl.optString("localUri");
        if (localUri != null && !localUri.trim().isEmpty()) {
            return localUri.trim();
        }

        return null;
    }

    private static boolean isCompletedAndExists(JSONObject dl) {
        if (dl == null) return false;
        int status = dl.optInt("status");
        if (status != DownloadStore.STATUS_SUCCESSFUL) return false;

        String filePath = dl.optString("filePath");
        if (filePath != null && !filePath.trim().isEmpty()) {
            File f = new File(filePath.trim());
            if (f.exists() && f.length() > 0) {
                return true;
            }
        }

        String localUri = dl.optString("localUri");
        return localUri != null && !localUri.trim().isEmpty();
    }
}
