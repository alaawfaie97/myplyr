package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * مخزن دائم لملفات الترجمة المحمّلة من OpenSubtitles أو المترجمة بالذكاء الاصطناعي.
 * يحفظ نسخة في {@code files/saved_subs} مرتبطة بمفتاح الحلقة أو الرابط، حتى لا تضيع الترجمة عند
 * تنظيف الكاش أو تغيّر رابط سيرفر IPTV، ودون استهلاك الحصة اليومية مرتين.
 */
public final class SavedSubtitleStore {

    private static final String TAG = "SavedSubtitleStore";
    private static final String PREFS_NAME = "myplyr_saved_subs";
    private static final String DIR_NAME = "saved_subs";
    private static final int MAX_ENTRIES = 200;

    public static final class SavedEntry {
        @NonNull
        public final File file;
        @NonNull
        public final String name;
        public final long savedAt;

        public SavedEntry(@NonNull File file, @NonNull String name, long savedAt) {
            this.file = file;
            this.name = name;
            this.savedAt = savedAt;
        }
    }

    private static volatile SavedSubtitleStore instance;

    private final File subsDir;
    private final SharedPreferences sp;
    private final Object lock = new Object();

    private SavedSubtitleStore(@NonNull Context ctx) {
        Context a = ctx.getApplicationContext();
        Context app = a != null ? a : ctx;
        this.subsDir = new File(app.getFilesDir(), DIR_NAME);
        this.sp = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    @NonNull
    public static SavedSubtitleStore get(@NonNull Context ctx) {
        SavedSubtitleStore s = instance;
        if (s == null) {
            synchronized (SavedSubtitleStore.class) {
                s = instance;
                if (s == null) {
                    s = new SavedSubtitleStore(ctx);
                    instance = s;
                }
            }
        }
        return s;
    }

    /**
     * يبني مفتاحاً ثابتاً للحلقة عبر تغيّر روابط المرايا (ep:series:s1e5)،
     * مع التراجع إلى entryId ثم URL عند عدم توفر معلومات الحلقة.
     */
    @NonNull
    public static String buildKey(@Nullable EpisodeTitleHelper.EpisodeDisplay ep,
                                  @Nullable String fallbackUrl,
                                  long entryId) {
        if (ep != null && ep.isEpisode
                && !ep.seriesName.isEmpty()
                && ep.seasonNum > 0
                && ep.episodeNum > 0) {
            String normalizedSeries = ep.seriesName.trim()
                    .toLowerCase(Locale.US)
                    .replaceAll("\\s+", " ");
            return "ep:" + normalizedSeries + ":s" + ep.seasonNum + "e" + ep.episodeNum;
        }
        if (entryId > 0L) {
            return "id:" + entryId;
        }
        if (fallbackUrl != null && !fallbackUrl.trim().isEmpty()) {
            return "url:" + fallbackUrl.trim();
        }
        return "";
    }

    @Nullable
    public SavedEntry findForDownload(@Nullable String title,
                                      @Nullable String series,
                                      @Nullable String ep,
                                      @Nullable String url,
                                      long entryId) {
        EpisodeTitleHelper.EpisodeDisplay resolved = EpisodeTitleHelper.resolve(title, series, null, ep);
        String primaryKey = buildKey(resolved, url, entryId);
        if (!primaryKey.isEmpty()) {
            SavedEntry e = get(primaryKey);
            if (e != null) return e;
        }
        if (entryId > 0L) {
            SavedEntry byId = get("id:" + entryId);
            if (byId != null) return byId;
        }
        if (url != null && !url.trim().isEmpty()) {
            return get("url:" + url.trim());
        }
        return null;
    }

    @Nullable
    public File saveFromFile(@Nullable String key, @Nullable File sourceSrt, @Nullable String displayName) {
        if (key == null || key.trim().isEmpty() || sourceSrt == null || !sourceSrt.exists() || sourceSrt.length() <= 0L) {
            return null;
        }
        try {
            String text = SubtitleTextUtil.readFile(sourceSrt);
            if (text == null || text.trim().isEmpty()) return null;
            String effectiveName = displayName;
            if (SubtitleTextUtil.isAssName(sourceSrt.getName()) && !SubtitleTextUtil.isAssName(effectiveName)) {
                effectiveName = (effectiveName != null && !effectiveName.trim().isEmpty())
                        ? (effectiveName.trim() + ".ass")
                        : sourceSrt.getName();
            } else if (SubtitleTextUtil.isVttName(sourceSrt.getName()) && !SubtitleTextUtil.isVttName(effectiveName)) {
                effectiveName = (effectiveName != null && !effectiveName.trim().isEmpty())
                        ? (effectiveName.trim() + ".vtt")
                        : sourceSrt.getName();
            }
            return saveFromText(key, text, effectiveName);
        } catch (Throwable t) {
            Log.w(TAG, "saveFromFile failed: " + t.getMessage());
            return null;
        }
    }

    @Nullable
    public File saveFromText(@Nullable String key, @Nullable String srtText, @Nullable String displayName) {
        if (key == null || key.trim().isEmpty() || srtText == null || srtText.trim().isEmpty()) {
            return null;
        }
        String k = key.trim();
        boolean isAss = SubtitleTextUtil.isAssName(displayName) || SubtitleTextUtil.isAssContent(srtText);
        boolean isVtt = !isAss && SubtitleTextUtil.isVttName(displayName);
        String ext = isAss ? ".ass" : (isVtt ? ".vtt" : ".srt");
        String name = (displayName != null && !displayName.trim().isEmpty())
                ? displayName.trim()
                : ("subtitle" + ext);
        if (isAss && !SubtitleTextUtil.isAssName(name)) {
            name = name + ".ass";
        }
        synchronized (lock) {
            try {
                if (!subsDir.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    subsDir.mkdirs();
                }
                String hash = sha256Hex(k);
                String fileName = hash + ext;
                for (String oldExt : new String[]{".srt", ".ass", ".vtt"}) {
                    if (!oldExt.equals(ext)) {
                        File stale = new File(subsDir, hash + oldExt);
                        if (stale.exists()) {
                            //noinspection ResultOfMethodCallIgnored
                            stale.delete();
                        }
                    }
                }
                File dest = new File(subsDir, fileName);
                File tmp = new File(subsDir, fileName + ".tmp");
                try (FileOutputStream fos = new FileOutputStream(tmp, false)) {
                    fos.write(srtText.getBytes(StandardCharsets.UTF_8));
                    fos.flush();
                }
                if (dest.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    dest.delete();
                }
                if (!tmp.renameTo(dest)) {
                    try (FileOutputStream fos = new FileOutputStream(dest, false)) {
                        fos.write(srtText.getBytes(StandardCharsets.UTF_8));
                    }
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                }

                long now = System.currentTimeMillis();
                JSONObject meta = new JSONObject();
                meta.put("file", fileName);
                meta.put("name", name);
                meta.put("ts", now);
                sp.edit().putString(k, meta.toString()).apply();

                pruneOldestLocked();
                return dest;
            } catch (Throwable t) {
                Log.w(TAG, "saveFromText failed: " + t.getMessage());
                return null;
            }
        }
    }

    @Nullable
    public SavedEntry get(@Nullable String key) {
        if (key == null || key.trim().isEmpty()) return null;
        String k = key.trim();
        synchronized (lock) {
            String raw = sp.getString(k, null);
            if (raw == null || raw.isEmpty()) return null;
            try {
                JSONObject meta = new JSONObject(raw);
                String fileName = meta.optString("file", "");
                String name = meta.optString("name", "subtitle.srt");
                long ts = meta.optLong("ts", 0L);
                if (fileName.isEmpty()) {
                    sp.edit().remove(k).apply();
                    return null;
                }
                File f = new File(subsDir, fileName);
                if (!f.exists() || f.length() <= 0L) {
                    sp.edit().remove(k).apply();
                    return null;
                }
                return new SavedEntry(f, name, ts);
            } catch (Throwable t) {
                sp.edit().remove(k).apply();
                return null;
            }
        }
    }

    public void remove(@Nullable String key) {
        if (key == null || key.trim().isEmpty()) return;
        String k = key.trim();
        synchronized (lock) {
            String raw = sp.getString(k, null);
            if (raw != null && !raw.isEmpty()) {
                try {
                    JSONObject meta = new JSONObject(raw);
                    String fileName = meta.optString("file", "");
                    if (!fileName.isEmpty()) {
                        File f = new File(subsDir, fileName);
                        if (f.exists()) {
                            //noinspection ResultOfMethodCallIgnored
                            f.delete();
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            sp.edit().remove(k).apply();
        }
    }

    private void pruneOldestLocked() {
        Map<String, ?> all = sp.getAll();
        if (all == null || all.size() <= MAX_ENTRIES) return;

        List<KeyTs> list = new ArrayList<>(all.size());
        for (Map.Entry<String, ?> entry : all.entrySet()) {
            String key = entry.getKey();
            Object val = entry.getValue();
            long ts = 0L;
            String fileName = "";
            if (val instanceof String) {
                try {
                    JSONObject obj = new JSONObject((String) val);
                    ts = obj.optLong("ts", 0L);
                    fileName = obj.optString("file", "");
                } catch (Throwable ignored) {
                }
            }
            list.add(new KeyTs(key, fileName, ts));
        }

        list.sort(Comparator.comparingLong(a -> a.ts));
        int toRemove = list.size() - MAX_ENTRIES;
        SharedPreferences.Editor ed = sp.edit();
        for (int i = 0; i < toRemove; i++) {
            KeyTs item = list.get(i);
            ed.remove(item.key);
            if (!item.fileName.isEmpty()) {
                File f = new File(subsDir, item.fileName);
                if (f.exists()) {
                    try {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        ed.apply();
    }

    private static final class KeyTs {
        final String key;
        final String fileName;
        final long ts;

        KeyTs(String key, String fileName, long ts) {
            this.key = key;
            this.fileName = fileName;
            this.ts = ts;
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
}
