package com.myplyr.mobile;

import android.app.Application;
import android.content.ComponentCallbacks2;
import android.util.Log;

import com.myplyr.mobile.compose.EdgeToEdgeHelper;
import com.yausername.youtubedl_android.YoutubeDL;

/**
 * Application entry point: initializes yt-dlp runtime engine and handles process memory trim events.
 */
public class App extends Application {

    private static final String TAG = "MyPlyrApp";

    private static volatile App instance;

    /** سياق التطبيق على مستوى العملية — تحتاجه الطبقات الساكنة (IptvStore.last-good server). */
    public static App getAppContext() {
        return instance;
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        dispatchTrimMemory(level);
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        dispatchTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE);
    }

    static void dispatchTrimMemory(int level) {
        IptvImageLoader.trimMemory(level);
        LocalMediaScanner.trimMemory(level);
        IptvCatalogCache.trimMemory(level);
        IptvSeriesActivity.trimMemory(level);
        IptvSeriesIndexer.trimMemory(level);
        SeriesIndexStore.trimMemory(level);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        // Initialize global crash reporter as early as possible
        CrashReporter.init(this);
        SettingsStore.applyNightMode(this);
        EdgeToEdgeHelper.register(this);

        // Material You (v7.8.3): يُسجَّل الشرط مرة واحدة ويُقاس عند إنشاء كل نشاط — فالتبديل إلى أو من
        // «ألوان النظام» يسري فورًا بدل انتظار إعادة تشغيل العملية، والثيمات الثابتة لا تتأثر إطلاقًا.
        try {
            com.google.android.material.color.DynamicColors.applyToActivitiesIfAvailable(this,
                    new com.google.android.material.color.DynamicColorsOptions.Builder()
                            .setThemeOverlay(com.google.android.material.R.style.ThemeOverlay_Material3_DynamicColors_Dark)
                            .setPrecondition((activity, theme) ->
                                    com.google.android.material.color.DynamicColors.isDynamicColorAvailable()
                                            && SettingsStore.THEME_DYNAMIC.equals(
                                                    new SettingsStore(activity).getAppTheme()))
                            .build());
        } catch (Throwable t) {
            Log.w(TAG, "Dynamic colors unavailable", t);
        }

        // v7.9: إعادة تسليح التنبيهات بعد كل إقلاع للتطبيق (عملية خفيفة: تفضيلات + AlarmManager، بلا شبكة)
        try {
            EpisodeAlerts.ensureChannel(this);
            if (EpisodeAlerts.isEnabled(this)) {
                AlertScheduler.scheduleDaily(this);
            } else {
                AlertScheduler.cancel(this);
            }
            EpgReminder.ensureChannel(this);
            EpgReminder.rescheduleAll(this);
        } catch (Throwable t) {
            Log.w(TAG, "alert scheduling on start failed", t);
        }

        // v7.9: نسخة احتياطية أسبوعية للمكتبة (النسخ الفعلي يجري على خيط خلفي داخل الدالة)
        try {
            LibraryBackup.autoBackupIfDue(this);
        } catch (Throwable t) {
            Log.w(TAG, "auto backup on start failed", t);
        }

        // Initialize YoutubeDL and auto-update binary in background thread (same as YTDLnis)
        // نسخة العربي: لا محرّك تحميل سوشيال ولا تحديث تلقائي من GitHub — التطبيق للمشاهدة فقط.
        if (ArabicContent.enabled()) return;
        Thread ytdlpThread = new Thread(() -> {
            try {
                YoutubeDL.getInstance().init(getApplicationContext());
                Log.d(TAG, "YoutubeDL initialized. Current version: " + YoutubeDL.getInstance().version(getApplicationContext()));
                try {
                    com.yausername.ffmpeg.FFmpeg.getInstance().init(getApplicationContext());
                } catch (Throwable t) {
                    Log.w(TAG, "FFmpeg init warning", t);
                }

                // Auto-update to latest yt-dlp version from GitHub
                YtdlpUpdater.autoUpdateIfNeeded(getApplicationContext());
            } catch (Throwable t) {
                Log.e(TAG, "Failed to initialize/update YoutubeDL", t);
            }
        }, "myplyr-ytdlp-init");
        ytdlpThread.setDaemon(true);
        ytdlpThread.start();
    }
}
