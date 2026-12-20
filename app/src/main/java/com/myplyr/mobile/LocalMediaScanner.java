package com.myplyr.mobile;

import android.content.ComponentCallbacks2;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;

import org.json.JSONObject;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.myplyr.mobile.i18n.T;

public class LocalMediaScanner {

    public static class ScanResult {
        public final List<LocalMediaItem> videos;
        public final List<LocalMediaItem> audios;
        public final List<LocalMediaItem> all;

        public ScanResult(List<LocalMediaItem> videos, List<LocalMediaItem> audios, List<LocalMediaItem> all) {
            this.videos = videos;
            this.audios = audios;
            this.all = all;
        }
    }

    public interface ScanCallback {
        void onScanComplete(ScanResult result);
    }

    static final int MIN_THUMB_CACHE_KB = 2 * 1024;
    static final int MAX_THUMB_CACHE_KB = 16 * 1024;

    private static final ExecutorService executor = Executors.newFixedThreadPool(3);
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> thumbCache =
            new LruCache<String, Bitmap>(computeThumbCacheSizeKb(Runtime.getRuntime().maxMemory())) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    if (value == null || value.isRecycled()) {
                        return 1;
                    }
                    int bytes = Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT
                            ? value.getAllocationByteCount()
                            : value.getByteCount();
                    return Math.max(1, bytes / 1024);
                }
            };

    static int computeThumbCacheSizeKb(long maxMemoryBytes) {
        if (maxMemoryBytes <= 0L) {
            return MIN_THUMB_CACHE_KB;
        }
        long maxMemKb = maxMemoryBytes / 1024L;
        int sixteenth = (int) Math.min(Integer.MAX_VALUE, maxMemKb / 16L);
        return Math.max(MIN_THUMB_CACHE_KB, Math.min(MAX_THUMB_CACHE_KB, sixteenth));
    }

    public static void trimMemory(int level) {
        int target = IptvImageLoader.computeTrimTargetSize(thumbCache.maxSize(), level);
        if (target <= 0) {
            thumbCache.evictAll();
        } else if (target < thumbCache.maxSize()) {
            thumbCache.trimToSize(target);
        }
    }

    public static void scanMediaAsync(Context context, ScanCallback callback) {
        if (context == null || callback == null) return;
        Context appCtx = context.getApplicationContext();

        executor.execute(() -> {
            List<LocalMediaItem> mediaVideos = scanVideos(appCtx);
            List<LocalMediaItem> mediaAudios = scanAudios(appCtx);
            List<LocalMediaItem> downloadedItems = getDownloadedMedia(appCtx);

            Set<String> seenPaths = new HashSet<>();
            List<LocalMediaItem> videos = new ArrayList<>();
            for (LocalMediaItem item : mediaVideos) {
                if (item.path != null && !item.path.isEmpty()) {
                    seenPaths.add(new File(item.path).getAbsolutePath().toLowerCase(Locale.ROOT));
                }
                videos.add(item);
            }

            List<LocalMediaItem> audios = new ArrayList<>();
            for (LocalMediaItem item : mediaAudios) {
                if (item.path != null && !item.path.isEmpty()) {
                    seenPaths.add(new File(item.path).getAbsolutePath().toLowerCase(Locale.ROOT));
                }
                audios.add(item);
            }

            for (LocalMediaItem dlItem : downloadedItems) {
                String p = dlItem.path != null ? new File(dlItem.path).getAbsolutePath().toLowerCase(Locale.ROOT) : "";
                if (!p.isEmpty() && seenPaths.contains(p)) {
                    continue;
                }
                if (!p.isEmpty()) {
                    seenPaths.add(p);
                }
                if (dlItem.isVideo) {
                    videos.add(dlItem);
                } else {
                    audios.add(dlItem);
                }
            }

            List<LocalMediaItem> all = new ArrayList<>();
            all.addAll(videos);
            all.addAll(audios);
            Collections.sort(all, (a, b) -> Long.compare(b.dateModified, a.dateModified));

            ScanResult result = new ScanResult(videos, audios, all);
            mainHandler.post(() -> callback.onScanComplete(result));
        });
    }

    public static List<LocalMediaItem> getDownloadedMedia(Context context) {
        List<LocalMediaItem> list = new ArrayList<>();
        if (context == null) return list;
        try {
            DownloadStore downloadStore = DownloadStore.getInstance(context);
            List<JSONObject> allDownloads = downloadStore.getAll();
            for (JSONObject obj : allDownloads) {
                int status = obj.optInt("status", -1);
                if (status != DownloadStore.STATUS_SUCCESSFUL) {
                    continue;
                }

                String filePath = obj.optString("filePath", "");
                if (filePath.isEmpty()) {
                    continue;
                }

                File file = new File(filePath);
                if (!file.exists() || !file.isFile() || file.length() <= 0) {
                    continue;
                }

                long downloadId = obj.optLong("downloadId", obj.optLong("id", System.currentTimeMillis()));
                String title = obj.optString("title", "");
                if (title == null || title.trim().isEmpty()) {
                    title = file.getName();
                }

                long sizeBytes = file.length();
                long dateModified = file.lastModified() / 1000L;
                String folderName = T.tr("تحميلات MyPlyr", "MyPlyr downloads");
                boolean isVideo = isVideoFile(filePath);

                long durationMs = 0L;
                MediaMetadataRetriever mmr = null;
                try {
                    mmr = new MediaMetadataRetriever();
                    mmr.setDataSource(file.getAbsolutePath());
                    String durStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    if (durStr != null) {
                        durationMs = Long.parseLong(durStr);
                    }
                } catch (Exception ignored) {
                } finally {
                    if (mmr != null) {
                        try {
                            mmr.release();
                        } catch (Throwable ignored) {
                        }
                    }
                }

                String localUriStr = obj.optString("localUri", "");
                Uri contentUri;
                if (!localUriStr.isEmpty()) {
                    contentUri = Uri.parse(localUriStr);
                } else {
                    contentUri = Uri.fromFile(file);
                }

                list.add(new LocalMediaItem(
                        downloadId,
                        title,
                        file.getAbsolutePath(),
                        contentUri,
                        durationMs,
                        sizeBytes,
                        dateModified,
                        folderName,
                        "",
                        isVideo
                ));
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public static boolean isVideoFile(String path) {
        if (path == null) return true;
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".mp3") || lower.endsWith(".m4a") || lower.endsWith(".aac")
                || lower.endsWith(".wav") || lower.endsWith(".ogg") || lower.endsWith(".flac")
                || lower.endsWith(".opus") || lower.endsWith(".wma")) {
            return false;
        }
        return true;
    }

    public static List<LocalMediaItem> scanVideos(Context context) {
        List<LocalMediaItem> list = new ArrayList<>();
        if (context == null) return list;

        Uri collection = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                : MediaStore.Video.Media.EXTERNAL_CONTENT_URI;

        String[] projection = new String[]{
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DATA,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DATE_MODIFIED,
                MediaStore.Video.Media.BUCKET_DISPLAY_NAME
        };

        String sortOrder = MediaStore.Video.Media.DATE_MODIFIED + " DESC";

        try (Cursor cursor = context.getContentResolver().query(collection, projection, null, null, sortOrder)) {
            if (cursor != null) {
                int idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID);
                int nameCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME);
                int dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA);
                int durCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION);
                int sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE);
                int dateCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_MODIFIED);
                int bucketCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME);

                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idCol);
                    String name = (nameCol >= 0) ? cursor.getString(nameCol) : null;
                    String path = (dataCol >= 0) ? cursor.getString(dataCol) : null;
                    long duration = (durCol >= 0) ? cursor.getLong(durCol) : 0L;
                    long size = (sizeCol >= 0) ? cursor.getLong(sizeCol) : 0L;
                    long dateModified = (dateCol >= 0) ? cursor.getLong(dateCol) : 0L;
                    String bucket = (bucketCol >= 0) ? cursor.getString(bucketCol) : "";

                    if (name == null || name.isEmpty()) {
                        if (path != null) {
                            name = new File(path).getName();
                        } else {
                            name = T.tr("فيديو ", "Video ") + id;
                        }
                    }

                    if (bucket == null || bucket.isEmpty()) {
                        if (path != null) {
                            File parent = new File(path).getParentFile();
                            if (parent != null) {
                                bucket = parent.getName();
                            }
                        }
                    }
                    if (bucket == null) bucket = "";

                    Uri contentUri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id);
                    list.add(new LocalMediaItem(id, name, path, contentUri, duration, size, dateModified, bucket, "", true));
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public static List<LocalMediaItem> scanAudios(Context context) {
        List<LocalMediaItem> list = new ArrayList<>();
        if (context == null) return list;

        Uri collection = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                ? MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;

        String[] projection = new String[]{
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.DATE_MODIFIED
        };

        String selection = MediaStore.Audio.Media.IS_MUSIC + " != 0";
        String sortOrder = MediaStore.Audio.Media.DATE_MODIFIED + " DESC";

        try (Cursor cursor = context.getContentResolver().query(collection, projection, selection, null, sortOrder)) {
            if (cursor != null) {
                int idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
                int nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME);
                int titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE);
                int dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA);
                int artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST);
                int durCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION);
                int sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE);
                int dateCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED);

                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idCol);
                    String name = (nameCol >= 0) ? cursor.getString(nameCol) : null;
                    String title = (titleCol >= 0) ? cursor.getString(titleCol) : null;
                    String path = (dataCol >= 0) ? cursor.getString(dataCol) : null;
                    String artist = (artistCol >= 0) ? cursor.getString(artistCol) : "";
                    long duration = (durCol >= 0) ? cursor.getLong(durCol) : 0L;
                    long size = (sizeCol >= 0) ? cursor.getLong(sizeCol) : 0L;
                    long dateModified = (dateCol >= 0) ? cursor.getLong(dateCol) : 0L;

                    String displayName = (title != null && !title.isEmpty()) ? title : name;
                    if (displayName == null || displayName.isEmpty()) {
                        if (path != null) {
                            displayName = new File(path).getName();
                        } else {
                            displayName = T.tr("مقطع صوتي ", "Audio clip ") + id;
                        }
                    }

                    String folder = "";
                    if (path != null) {
                        File parent = new File(path).getParentFile();
                        if (parent != null) {
                            folder = parent.getName();
                        }
                    }
                    if (folder == null) folder = "";

                    Uri contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);
                    list.add(new LocalMediaItem(id, displayName, path, contentUri, duration, size, dateModified, folder, artist, false));
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public interface ThumbnailCallback {
        void onLoaded(Bitmap bitmap);
    }

    public static Bitmap getCachedThumbnail(LocalMediaItem item) {
        if (item == null || !item.isVideo) return null;
        String key = "vid_" + item.id + "_" + (item.path != null ? item.path.hashCode() : 0);
        Bitmap cached = thumbCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        if (cached != null) {
            thumbCache.remove(key);
        }
        return null;
    }

    public static void loadThumbnailBitmap(Context context, LocalMediaItem item, ThumbnailCallback callback) {
        if (callback == null) return;
        if (item == null || !item.isVideo) {
            callback.onLoaded(null);
            return;
        }
        Bitmap cached = getCachedThumbnail(item);
        if (cached != null) {
            callback.onLoaded(cached);
            return;
        }
        final String key = "vid_" + item.id + "_" + (item.path != null ? item.path.hashCode() : 0);
        final Context appCtx = context != null ? context.getApplicationContext() : null;
        executor.execute(() -> {
            Bitmap thumb = null;
            try {
                if (item.path != null && !item.path.isEmpty()) {
                    File file = new File(item.path);
                    if (file.exists()) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            try {
                                thumb = ThumbnailUtils.createVideoThumbnail(file, new Size(200, 200), null);
                            } catch (Exception ignored) {
                            }
                        }
                        if (thumb == null) {
                            thumb = ThumbnailUtils.createVideoThumbnail(item.path, MediaStore.Images.Thumbnails.MINI_KIND);
                        }
                    }
                }
                if (thumb == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                        && item.contentUri != null && appCtx != null) {
                    thumb = appCtx.getContentResolver().loadThumbnail(item.contentUri, new Size(200, 200), null);
                }
            } catch (Throwable ignored) {
            }
            if (thumb != null) {
                thumbCache.put(key, thumb);
            }
            final Bitmap finalThumb = thumb;
            mainHandler.post(() -> callback.onLoaded(finalThumb));
        });
    }

    public static void loadThumbnail(Context context, LocalMediaItem item, ImageView imageView) {
        if (imageView == null || item == null) return;

        if (!item.isVideo) {
            imageView.setImageResource(R.drawable.ic_audio);
            imageView.setTag(null);
            return;
        }

        String key = "vid_" + item.id + "_" + (item.path != null ? item.path.hashCode() : 0);
        imageView.setTag(key);

        Bitmap cached = thumbCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            imageView.setImageBitmap(cached);
            return;
        } else if (cached != null) {
            thumbCache.remove(key);
        }

        imageView.setImageResource(R.drawable.ic_video);

        final Context appCtx = context != null ? context.getApplicationContext() : null;
        final WeakReference<ImageView> viewRef = new WeakReference<>(imageView);

        executor.execute(() -> {
            ImageView precheck = viewRef.get();
            if (precheck == null || !key.equals(precheck.getTag())) {
                return;
            }
            Bitmap thumb = null;
            try {
                if (item.path != null && !item.path.isEmpty()) {
                    File file = new File(item.path);
                    if (file.exists()) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            try {
                                thumb = ThumbnailUtils.createVideoThumbnail(file, new Size(160, 160), null);
                            } catch (Exception ignored) {
                            }
                        }
                        if (thumb == null) {
                            thumb = ThumbnailUtils.createVideoThumbnail(item.path, MediaStore.Images.Thumbnails.MINI_KIND);
                        }
                    }
                }
                if (thumb == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                        && item.contentUri != null && appCtx != null) {
                    thumb = appCtx.getContentResolver().loadThumbnail(item.contentUri, new Size(160, 160), null);
                }
            } catch (Throwable ignored) {
            }

            if (thumb != null) {
                thumbCache.put(key, thumb);
                final Bitmap finalThumb = thumb;
                mainHandler.post(() -> {
                    ImageView iv = viewRef.get();
                    if (iv != null && key.equals(iv.getTag()) && !finalThumb.isRecycled()) {
                        iv.setImageBitmap(finalThumb);
                    }
                });
            }
        });
    }
}
