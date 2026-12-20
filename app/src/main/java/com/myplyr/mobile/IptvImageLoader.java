package com.myplyr.mobile;

import android.content.ComponentCallbacks2;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * محمّل صور IPTV (بوسترات القنوات والأفلام).
 *
 * <p>v7.22.0 — ترقية سلاسة التمرير 120Hz:
 * <ul>
 *   <li>فصل خيوط القرص (2 daemon threads) عن خيوط الشبكة (6 daemon threads) حتى لا تتعطّل
 *       قراءة الكاش المحلي خلف تنزيلات بطيئة.</li>
 *   <li>استخدام {@link WeakReference} مع فحص مبكّر قبل قراءة القرص وقبل التنزيل الشبكي
 *       لإلغاء الصور التي خرجت عن الشاشة أثناء التمرير السريع ومنع تسرب الذاكرة.</li>
 *   <li>كاش سلبي محدود ({@code FAILED_URLS}, 5 دقائق, سقف 1,500 رابط) لتخطي الروابط الميتة فوراً.</li>
 *   <li>توحيد التنزيلات المتزامنة لنفس الرابط (in-flight deduplication).</li>
 *   <li>ظهور فوري بلا وميض لضربات الذاكرة والقرص، وتلاشي ناعم 120ms للتنزيلات الشبكية فقط.</li>
 * </ul>
 */
public class IptvImageLoader {

    private static IptvImageLoader instance;

    /** الحدّ التقريبي لحجم كاش الصور على القرص قبل التنظيف (80MB). */
    private static final long DISK_CACHE_MAX_BYTES = 80L * 1024L * 1024L;
    /** الهدف الأقصى لأبعاد الصورة المخزّنة — 480 يبقي البوستر واضحاً على الشاشات الكبيرة. */
    private static final int TARGET_MAX_DIM = 480;
    /** مدة تخطي الروابط الفاشلة (5 دقائق). */
    private static final long FAILED_URL_TTL_MS = 5L * 60L * 1000L;
    /** السقف الأعلى لحجم الكاش السلبي. */
    private static final int FAILED_URL_MAX_ENTRIES = 1500;
    /** سقف حجم صورة واحدة (10MB) لحماية الذاكرة من روابط شاذة. */
    private static final int MAX_IMAGE_BYTES = 10 * 1024 * 1024;
    /** مدة التلاشي للتنزيلات الشبكية الجديدة فقط. */
    private static final long NETWORK_FADE_MS = 120L;
    /** الحدّ الأدنى لكاش الصور في الذاكرة (4MB). */
    static final int MIN_MEM_CACHE_KB = 4 * 1024;
    /** سقف كاش الصور في الذاكرة (36MB) لمنع التضخم حتى مع largeHeap=true. */
    static final int MAX_MEM_CACHE_KB = 36 * 1024;

    private static final class PendingTarget {
        final WeakReference<ImageView> viewRef;
        final LoadCallback callback;

        PendingTarget(WeakReference<ImageView> viewRef, LoadCallback callback) {
            this.viewRef = viewRef;
            this.callback = callback;
        }
    }

    private static final class PendingBitmapTarget {
        final AtomicBoolean cancelled;
        final LoadCallback callback;

        PendingBitmapTarget(AtomicBoolean cancelled, LoadCallback callback) {
            this.cancelled = cancelled;
            this.callback = callback;
        }
    }

    private final LruCache<String, Bitmap> memoryCache;
    private final ExecutorService diskExecutor =
            Executors.newFixedThreadPool(2, daemonThreadFactory("iptv-img-disk"));
    private final ExecutorService netExecutor =
            Executors.newFixedThreadPool(6, daemonThreadFactory("iptv-img-net"));
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicInteger diskWrites = new AtomicInteger(0);
    private final ConcurrentHashMap<String, Long> FAILED_URLS = new ConcurrentHashMap<>();
    private final Object inFlightLock = new Object();
    private final Map<String, List<PendingTarget>> inFlightNet = new HashMap<>();
    private final Map<String, List<PendingBitmapTarget>> inFlightBitmap = new HashMap<>();

    private static ThreadFactory daemonThreadFactory(final String prefix) {
        final AtomicInteger seq = new AtomicInteger(1);
        return r -> {
            Thread t = new Thread(r, prefix + "-" + seq.getAndIncrement());
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        };
    }

    private IptvImageLoader() {
        int cacheSize = computeMemoryCacheSizeKb(Runtime.getRuntime().maxMemory());
        memoryCache = new LruCache<String, Bitmap>(cacheSize) {
            @Override
            protected int sizeOf(String key, Bitmap bitmap) {
                if (bitmap == null || bitmap.isRecycled()) {
                    return 1;
                }
                int bytes = Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT
                        ? bitmap.getAllocationByteCount()
                        : bitmap.getByteCount();
                return Math.max(1, bytes / 1024);
            }
        };
    }

    static int computeMemoryCacheSizeKb(long maxMemoryBytes) {
        if (maxMemoryBytes <= 0L) {
            return MIN_MEM_CACHE_KB;
        }
        long maxMemKb = maxMemoryBytes / 1024L;
        int eighth = (int) Math.min(Integer.MAX_VALUE, maxMemKb / 8L);
        return Math.max(MIN_MEM_CACHE_KB, Math.min(MAX_MEM_CACHE_KB, eighth));
    }

    static int computeTrimTargetSize(int maxSize, int level) {
        if (maxSize <= 0) {
            return 0;
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE
                || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            return 0;
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
                || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            return Math.max(1, maxSize / 4);
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
                || level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE) {
            return Math.max(1, maxSize / 2);
        }
        return maxSize;
    }

    public static synchronized void trimMemory(int level) {
        if (instance != null) {
            instance.trimInstanceMemory(level);
        }
    }

    public void trimInstanceMemory(int level) {
        int target = computeTrimTargetSize(memoryCache.maxSize(), level);
        if (target <= 0) {
            memoryCache.evictAll();
            FAILED_URLS.clear();
        } else if (target < memoryCache.maxSize()) {
            memoryCache.trimToSize(target);
        }
    }

    public static synchronized IptvImageLoader getInstance() {
        if (instance == null) {
            instance = new IptvImageLoader();
        }
        return instance;
    }

    public interface LoadCallback {
        void onLoaded(Bitmap bitmap, boolean fromMemoryCache);
    }

    public Bitmap getMemoryCachedBitmap(String url) {
        if (url == null || url.trim().isEmpty()) return null;
        String trimmedUrl = url.trim();
        Bitmap cached = memoryCache.get(trimmedUrl);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        if (cached != null) {
            memoryCache.remove(trimmedUrl);
        }
        return null;
    }

    public void loadBitmap(Context context, String url, LoadCallback callback) {
        loadBitmapCancellable(context, url, callback);
    }

    public Runnable loadBitmapCancellable(Context context, String url, LoadCallback callback) {
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        if (callback == null) return () -> {};
        if (context == null || url == null || url.trim().isEmpty()) {
            callback.onLoaded(null, false);
            return () -> {};
        }
        final String trimmedUrl = url.trim();
        Bitmap mem = getMemoryCachedBitmap(trimmedUrl);
        if (mem != null) {
            callback.onLoaded(mem, true);
            return () -> {};
        }
        if (isFailedRecently(trimmedUrl)) {
            callback.onLoaded(null, false);
            return () -> {};
        }
        final Context appCtx = context.getApplicationContext();
        diskExecutor.execute(() -> {
            if (cancelled.get()) return;
            Bitmap memHit = getMemoryCachedBitmap(trimmedUrl);
            if (memHit != null) {
                mainHandler.post(() -> {
                    if (!cancelled.get()) callback.onLoaded(memHit, true);
                });
                return;
            }
            Bitmap diskBitmap = readFromDisk(appCtx, trimmedUrl);
            if (diskBitmap != null) {
                memoryCache.put(trimmedUrl, diskBitmap);
                FAILED_URLS.remove(trimmedUrl);
                mainHandler.post(() -> {
                    if (!cancelled.get()) callback.onLoaded(diskBitmap, false);
                });
                return;
            }
            if (cancelled.get()) return;
            if (isFailedRecently(trimmedUrl)) {
                mainHandler.post(() -> {
                    if (!cancelled.get()) callback.onLoaded(null, false);
                });
                return;
            }
            enqueueBitmapNetworkDownload(appCtx, trimmedUrl, cancelled, callback);
        });
        return () -> cancelled.set(true);
    }

    private void enqueueBitmapNetworkDownload(final Context appCtx, final String trimmedUrl,
                                              final AtomicBoolean cancelled, final LoadCallback callback) {
        final PendingBitmapTarget target = new PendingBitmapTarget(cancelled, callback);
        final List<PendingBitmapTarget> ownList;
        synchronized (inFlightLock) {
            List<PendingBitmapTarget> waiters = inFlightBitmap.get(trimmedUrl);
            if (waiters != null) {
                waiters.add(target);
                return;
            }
            ownList = new ArrayList<>(2);
            ownList.add(target);
            inFlightBitmap.put(trimmedUrl, ownList);
        }

        netExecutor.execute(() -> {
            Bitmap result = null;
            boolean fromMem = false;
            byte[] downloadedBytes = null;
            List<PendingBitmapTarget> waiters = null;
            try {
                synchronized (inFlightLock) {
                    boolean anyActive = false;
                    for (PendingBitmapTarget t : ownList) {
                        if (!t.cancelled.get()) {
                            anyActive = true;
                            break;
                        }
                    }
                    if (!anyActive) {
                        if (inFlightBitmap.get(trimmedUrl) == ownList) {
                            inFlightBitmap.remove(trimmedUrl);
                        }
                        return;
                    }
                }
                if (!isFailedRecently(trimmedUrl)) {
                    Bitmap memHit = getMemoryCachedBitmap(trimmedUrl);
                    if (memHit != null) {
                        result = memHit;
                        fromMem = true;
                    } else {
                        byte[] data = downloadBytes(trimmedUrl);
                        if (data != null) {
                            Bitmap decoded = decodeSampled(data);
                            if (decoded != null) {
                                result = decoded;
                                downloadedBytes = data;
                                memoryCache.put(trimmedUrl, decoded);
                                FAILED_URLS.remove(trimmedUrl);
                            } else {
                                markFailed(trimmedUrl);
                            }
                        } else {
                            markFailed(trimmedUrl);
                        }
                    }
                }
            } finally {
                synchronized (inFlightLock) {
                    if (inFlightBitmap.get(trimmedUrl) == ownList) {
                        waiters = inFlightBitmap.remove(trimmedUrl);
                    }
                }
            }

            if (waiters != null) {
                final Bitmap finalBmp = result;
                final boolean finalFromMem = fromMem;
                for (PendingBitmapTarget t : waiters) {
                    if (!t.cancelled.get()) {
                        mainHandler.post(() -> {
                            if (!t.cancelled.get()) t.callback.onLoaded(finalBmp, finalFromMem);
                        });
                    }
                }
            }
            if (downloadedBytes != null) {
                writeToDisk(appCtx, trimmedUrl, downloadedBytes);
            }
        });
    }

    public void load(ImageView imageView, String url, int placeholderResId) {
        load(imageView, url, placeholderResId, null);
    }

    public void load(ImageView imageView, String url, int placeholderResId, LoadCallback callback) {
        if (imageView == null) return;

        imageView.animate().cancel();
        imageView.setAlpha(1f);

        if (url == null || url.trim().isEmpty()) {
            imageView.setTag(null);
            if (placeholderResId != 0) {
                imageView.setImageResource(placeholderResId);
            }
            return;
        }

        final String trimmedUrl = url.trim();
        imageView.setTag(trimmedUrl);

        Bitmap cached = memoryCache.get(trimmedUrl);
        if (cached != null && !cached.isRecycled()) {
            imageView.setImageBitmap(cached);
            if (callback != null) {
                callback.onLoaded(cached, true);
            }
            return;
        } else if (cached != null) {
            memoryCache.remove(trimmedUrl);
        }

        if (placeholderResId != 0) {
            imageView.setImageResource(placeholderResId);
        }

        // Skip recently dead/404 URLs immediately without burning executor threads
        if (isFailedRecently(trimmedUrl)) {
            return;
        }

        final Context appCtx = imageView.getContext().getApplicationContext();
        final WeakReference<ImageView> ref = new WeakReference<>(imageView);

        diskExecutor.execute(() -> {
            if (!isStillBound(ref, trimmedUrl)) return;

            Bitmap memHit = memoryCache.get(trimmedUrl);
            if (memHit != null && !memHit.isRecycled()) {
                deliverOnMain(ref, trimmedUrl, memHit, true, false, callback);
                return;
            } else if (memHit != null) {
                memoryCache.remove(trimmedUrl);
            }

            Bitmap diskBitmap = readFromDisk(appCtx, trimmedUrl);
            if (diskBitmap != null) {
                memoryCache.put(trimmedUrl, diskBitmap);
                FAILED_URLS.remove(trimmedUrl);
                // Disk cache hit renders immediately at alpha 1f with zero flicker
                deliverOnMain(ref, trimmedUrl, diskBitmap, false, false, callback);
                return;
            }

            if (!isStillBound(ref, trimmedUrl)) return;
            if (isFailedRecently(trimmedUrl)) return;

            enqueueNetworkDownload(appCtx, trimmedUrl, ref, callback);
        });
    }

    private void enqueueNetworkDownload(final Context appCtx, final String trimmedUrl,
                                        final WeakReference<ImageView> ref,
                                        final LoadCallback callback) {
        final PendingTarget target = new PendingTarget(ref, callback);
        final List<PendingTarget> ownList;
        synchronized (inFlightLock) {
            List<PendingTarget> waiters = inFlightNet.get(trimmedUrl);
            if (waiters != null) {
                waiters.add(target);
                return;
            }
            ownList = new ArrayList<>(2);
            ownList.add(target);
            inFlightNet.put(trimmedUrl, ownList);
        }

        netExecutor.execute(() -> {
            Bitmap result = null;
            byte[] downloadedBytes = null;
            boolean fromNetwork = false;
            List<PendingTarget> waiters = null;
            try {
                // Bail out before opening any HTTP connection if every waiting view scrolled away
                synchronized (inFlightLock) {
                    if (!hasAnyBoundTarget(ownList, trimmedUrl)) {
                        if (inFlightNet.get(trimmedUrl) == ownList) {
                            inFlightNet.remove(trimmedUrl);
                        }
                        return;
                    }
                }

                if (isFailedRecently(trimmedUrl)) {
                    return;
                }

                Bitmap memHit = memoryCache.get(trimmedUrl);
                if (memHit != null && !memHit.isRecycled()) {
                    result = memHit;
                } else {
                    if (memHit != null) {
                        memoryCache.remove(trimmedUrl);
                    }
                    byte[] data = downloadBytes(trimmedUrl);
                    if (data != null) {
                        Bitmap decoded = decodeSampled(data);
                        if (decoded != null) {
                            result = decoded;
                            downloadedBytes = data;
                            fromNetwork = true;
                            memoryCache.put(trimmedUrl, decoded);
                            FAILED_URLS.remove(trimmedUrl);
                        } else {
                            markFailed(trimmedUrl);
                        }
                    } else {
                        markFailed(trimmedUrl);
                    }
                }
            } finally {
                synchronized (inFlightLock) {
                    if (inFlightNet.get(trimmedUrl) == ownList) {
                        waiters = inFlightNet.remove(trimmedUrl);
                    }
                }
            }

            if (result != null && waiters != null) {
                final Bitmap bmp = result;
                final boolean animateFade = fromNetwork;
                final boolean fromMem = !fromNetwork;
                for (PendingTarget w : waiters) {
                    if (isStillBound(w.viewRef, trimmedUrl)) {
                        deliverOnMain(w.viewRef, trimmedUrl, bmp, fromMem, animateFade, w.callback);
                    }
                }
            }

            if (downloadedBytes != null) {
                writeToDisk(appCtx, trimmedUrl, downloadedBytes);
            }
        });
    }

    private void deliverOnMain(final WeakReference<ImageView> ref, final String expectedUrl,
                               final Bitmap bitmap, final boolean fromMemoryCache,
                               final boolean fadeIn, final LoadCallback callback) {
        mainHandler.post(() -> {
            ImageView iv = ref.get();
            if (iv == null || !expectedUrl.equals(iv.getTag())) return;
            iv.animate().cancel();
            iv.setImageBitmap(bitmap);
            if (fadeIn) {
                UiPolish.fadeInImage(iv, NETWORK_FADE_MS);
            } else {
                iv.setAlpha(1f);
            }
            if (callback != null) {
                callback.onLoaded(bitmap, fromMemoryCache);
            }
        });
    }

    private static boolean isStillBound(WeakReference<ImageView> ref, String expectedUrl) {
        if (ref == null || expectedUrl == null) return false;
        ImageView iv = ref.get();
        return iv != null && expectedUrl.equals(iv.getTag());
    }

    private static boolean hasAnyBoundTarget(List<PendingTarget> targets, String expectedUrl) {
        for (PendingTarget t : targets) {
            if (isStillBound(t.viewRef, expectedUrl)) return true;
        }
        return false;
    }

    private boolean isFailedRecently(String url) {
        Long ts = FAILED_URLS.get(url);
        if (ts == null) return false;
        if (System.currentTimeMillis() - ts < FAILED_URL_TTL_MS) {
            return true;
        }
        FAILED_URLS.remove(url, ts);
        return false;
    }

    private void markFailed(String url) {
        long now = System.currentTimeMillis();
        if (FAILED_URLS.size() >= FAILED_URL_MAX_ENTRIES) {
            for (Map.Entry<String, Long> e : FAILED_URLS.entrySet()) {
                if (now - e.getValue() >= FAILED_URL_TTL_MS) {
                    FAILED_URLS.remove(e.getKey(), e.getValue());
                }
            }
            if (FAILED_URLS.size() >= FAILED_URL_MAX_ENTRIES) {
                FAILED_URLS.clear();
            }
        }
        FAILED_URLS.put(url, now);
    }

    // ------------------------------------------------------------ disk cache

    private static File cacheDir(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "imgcache");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static String hashOf(String url) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(url.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(url.hashCode());
        }
    }

    private static File diskFile(Context ctx, String url) {
        return new File(cacheDir(ctx), hashOf(url) + ".img");
    }

    private Bitmap readFromDisk(Context ctx, String url) {
        try {
            File f = diskFile(ctx, url);
            if (!f.exists() || f.length() <= 0 || f.length() > MAX_IMAGE_BYTES) return null;
            byte[] data = readAll(f);
            return decodeSampled(data);
        } catch (Throwable e) {
            return null;
        }
    }

    private void writeToDisk(Context ctx, String url, byte[] data) {
        try {
            File dir = cacheDir(ctx);
            File f = diskFile(ctx, url);
            File tmp = new File(dir, f.getName() + "." + Thread.currentThread().getId() + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(data);
            }
            if (f.exists()) f.delete();
            if (!tmp.renameTo(f)) tmp.delete();
            if ((diskWrites.incrementAndGet() % 30) == 0) {
                trimDiskCacheIfNeeded(dir);
            }
        } catch (Exception ignored) {
        }
    }

    public void clearMemoryCache() {
        memoryCache.evictAll();
        FAILED_URLS.clear();
    }

    public int clearDiskCache(Context ctx) {
        clearMemoryCache();
        if (ctx == null) return 0;
        File dir = new File(ctx.getCacheDir(), "imgcache");
        if (!dir.exists()) return 0;
        int deleted = 0;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && f.delete()) deleted++;
            }
        }
        return deleted;
    }

    private static byte[] readAll(File f) throws Exception {
        try (InputStream in = new java.io.FileInputStream(f)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream((int) Math.min(f.length(), 1 << 20));
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    /** تنظيف بسيط: إذا تجاوز المجلد السقف نحذف الأقدم تعديلاً حتى النصف. */
    private static void trimDiskCacheIfNeeded(File dir) {
        try {
            File[] files = dir.listFiles();
            if (files == null || files.length < 50) return;
            long total = 0;
            for (File f : files) total += f.length();
            if (total <= DISK_CACHE_MAX_BYTES) return;
            java.util.Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            long target = DISK_CACHE_MAX_BYTES / 2;
            for (File f : files) {
                if (total <= target) break;
                long len = f.length();
                if (f.delete()) total -= len;
            }
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------ network

    private byte[] downloadBytes(String urlStr) {
        HttpURLConnection conn = null;
        InputStream is = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile; rv:40.0) Gecko/40.0 Firefox/40.0");
            conn.setInstanceFollowRedirects(true);
            conn.connect();
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            is = conn.getInputStream();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            int total = 0;
            while ((read = is.read(buffer)) != -1) {
                total += read;
                if (total > MAX_IMAGE_BYTES) return null;
                baos.write(buffer, 0, read);
            }
            return baos.toByteArray();
        } catch (Exception ignored) {
            return null;
        } finally {
            try {
                if (is != null) is.close();
            } catch (Exception ignored) {
            }
            if (conn != null) conn.disconnect();
        }
    }

    private static Bitmap decodeSampled(byte[] data) {
        if (data == null || data.length == 0) return null;
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (options.outWidth <= 0 || options.outHeight <= 0) {
                return null;
            }

            int maxDim = Math.max(options.outWidth, options.outHeight);
            int inSampleSize = 1;
            // v7.18.0: كان 128 ⇒ صور 150×225. الآن 480 يبقي البوستر واضحاً على الشاشات الكبيرة
            while (maxDim / (inSampleSize * 2) >= TARGET_MAX_DIM) {
                inSampleSize *= 2;
            }
            // Cap decoded pixel budget at ~1M pixels (~4MB ARGB_8888) for anomalous wide images
            while (((long) options.outWidth * options.outHeight) / ((long) inSampleSize * inSampleSize) > 1024L * 1024L) {
                inSampleSize *= 2;
            }

            options.inJustDecodeBounds = false;
            options.inSampleSize = inSampleSize;
            return BitmapFactory.decodeByteArray(data, 0, data.length, options);
        } catch (Throwable e) {
            return null;
        }
    }
}
