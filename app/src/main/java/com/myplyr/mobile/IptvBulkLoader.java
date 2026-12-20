package com.myplyr.mobile;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import com.myplyr.mobile.i18n.T;

/**
 * v7.9: «حمّل كل القوائم الآن» — يبني كاش الكتالوج كاملاً بطلب واحد لكل قسم،
 * فيصير تصفّح IPTV بعدها بلا VPN نهائياً (المشكلة الأصلية: القوائم ما تُحمَّل
 * إلا مرة واحدة مع VPN، وأي تصفّح لاحق يفشل).
 *
 * التسلسل مقصود: Live ثم VOD ثم Series — كل واحد يطلب الأقسام ثم «الكل» بلا حدود
 * (لأننا نريد أكبر تغطية ممكنة في الكاش، لا أول ظهور سريع).
 * الإلغاء: يُحترم cancel(jobId) ويوقف الخطوات المتبقية.
 */
public class IptvBulkLoader {

    public interface Listener {
        void onFinished(int entries, long bytes);

        void onFailed(String error);
    }

    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);
    private static volatile int runningId = -1;

    private final Context app;
    private final IptvCatalogCache cache;
    private final IptvApiClient client;
    private final Listener listener;
    private final long subId;
    private final String server;
    private final List<String> mirrors;
    private final String username;
    private final String password;
    private final String[][] jobs;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private volatile boolean cancelled = false;
    private int entriesSaved = 0;

    private IptvBulkLoader(Context ctx, IptvApiClient client, long subId, String server,
                           List<String> mirrors, String username, String password,
                           String[][] jobs, Listener listener) {
        this.app = ctx.getApplicationContext();
        this.cache = IptvCatalogCache.get(app);
        this.client = client;
        this.subId = subId;
        this.server = server;
        this.mirrors = mirrors;
        this.username = username;
        this.password = password;
        this.jobs = jobs;
        this.listener = listener;
    }

    public static boolean isRunning() {
        return runningId > 0;
    }

    public static void cancel(int jobId) {
        if (jobId > 0 && jobId == runningId) {
            runningId = -1;
        }
    }

    public static int start(Context ctx, IptvApiClient client, long subId, String server,
                            List<String> mirrors, String username, String password,
                            String[][] jobs, Listener listener) {
        if (runningId > 0) return runningId;
        final int id = NEXT_ID.getAndIncrement();
        runningId = id;
        final IptvBulkLoader loader = new IptvBulkLoader(ctx, client, subId, server, mirrors,
                username, password, jobs, listener);
        loader.exec.execute(loader::runAll);
        return id;
    }

    private void runAll() {
        try {
            for (String[] job : jobs) {
                if (cancelled) {
                    finishOrFail();
                    return;
                }
                String section = job[0];
                String catId = job.length > 1 ? job[1] : "all";
                final Countdown done = new Countdown();

                // 1) الأقسام
                client.getCategories(server, mirrors, username, password, section, null,
                        new IptvApiClient.Callback<List<IptvModels.Category>>() {
                            @Override
                            public void onSuccess(List<IptvModels.Category> categories) {
                                if (categories != null && !categories.isEmpty()) {
                                    cache.putCats(subId, section, server, categories);
                                    entriesSaved++;
                                }
                                done.countDown();
                            }

                            @Override
                            public void onError(String error) {
                                done.countDown();
                            }
                        });
                if (!done.await(45_000L)) {
                    continue; // هذا القسم فشل — نكمل للذي بعده
                }

                // v7.12.12: طلب واحد بنافذة حجم الكاش + قراءة متدفّقة.
                // كان «بلا حدود» (96MB على مزوّد علاء) فيقتل الذاكرة، ثم صار
                // ترقيماً بصفحات 400 — لكن اللوحة تتجاهل &start فيلزمها 15 طلباً
                // كلٌّ منها يُنزّل الكتالوج كاملاً من أوله. الآن نافذة واحدة بحجم
                // سقف الكاش، والقراءة المتدفّقة تُغلق الاتصال بعد آخر عنصر نحتاجه.
                if (cancelled) {
                    finishOrFail();
                    return;
                }
                final Countdown done2 = new Countdown();
                client.getItems(server, mirrors, username, password, section, catId, null,
                        new IptvApiClient.Callback<List<IptvModels.Item>>() {
                            @Override
                            public void onSuccess(List<IptvModels.Item> items) {
                                if (items != null && !items.isEmpty()) {
                                    cache.putItems(subId, section, catId, server, items,
                                            items.size() >= IptvCatalogCache.MAX_ITEMS_PER_ENTRY);
                                    entriesSaved++;
                                }
                                done2.countDown();
                            }

                            @Override
                            public void onError(String error) {
                                done2.countDown();
                            }
                        }, IptvCatalogCache.MAX_ITEMS_PER_ENTRY, 0, false);
                done2.await(120_000L);
            }
            finishOrFail();
        } catch (Throwable t) {
            main.post(() -> {
                runningId = -1;
                if (listener != null) listener.onFailed(T.tr("خطأ أثناء التحميل: ", "Error while loading: ") + t.getMessage());
            });
        }
    }

    private void finishOrFail() {
        final int entries = entriesSaved;
        final long bytes = cache.fileBytes();
        main.post(() -> {
            runningId = -1;
            if (listener != null) {
                if (entries > 0) {
                    listener.onFinished(entries, bytes);
                } else {
                    listener.onFailed(T.tr("ما نجح تحميل أي قائمة. تأكّد أن VPN مفعّل ثم أعد المحاولة.", "No list could be loaded. Make sure your VPN is on, then try again."));
                }
            }
        });
    }

    /** عدّاد بسيط ينتظر نداء الكولباك (على خيط العمل) بلا حجب الواجهة. */
    private static class Countdown {
        private final java.util.concurrent.CountDownLatch latch =
                new java.util.concurrent.CountDownLatch(1);

        void countDown() {
            latch.countDown();
        }

        boolean await(long ms) {
            try {
                return latch.await(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }
}
