package com.myplyr.mobile;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.mediarouter.app.MediaRouteButton;

import com.google.android.gms.cast.MediaInfo;
import com.google.android.gms.cast.MediaLoadRequestData;
import com.google.android.gms.cast.MediaMetadata;
import com.google.android.gms.cast.framework.CastButtonFactory;
import com.google.android.gms.cast.framework.CastContext;
import com.google.android.gms.cast.framework.CastSession;
import com.google.android.gms.cast.framework.SessionManagerListener;
import com.google.android.gms.cast.framework.media.RemoteMediaClient;
import com.google.android.gms.common.images.WebImage;

import org.json.JSONObject;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * v7.12.4 — دعم Chromecast (Google Cast).
 *
 * <p>استُخرجت من {@link PlayerActivity}: تهيئة زر الإرسال، متابعة جلسة
 * الكاست، إرسال الوسائط للسيرفر، واستئناف التشغيل محلياً عند فصل الجلسة.</p>
 *
 * <p>الاقتران: زر الإرسال + المشغّل + الرابط/العنوان الحاليين. لا يمسّ
 * الواجهة عدا إخفاء الزر عند فشل التهيئة.</p>
 */
public final class CastController {

    /** الجسر مع النشاط. */
    public interface Host {
        @NonNull
        Context context();

        /** زر الإرسال (MediaRouteButton)؛ null إن لم يكن بالتصميم. */
        @Nullable
        MediaRouteButton castButton();

        /** المشغّل المحلي؛ قد يكون null. */
        @Nullable
        androidx.media3.common.Player player();

        /** الرابط المشغَّل حالياً؛ قد يكون null/فارغ. */
        @Nullable
        String currentUrl();

        /** السجل الحالي (للعنوان والغلاف)؛ قد يكون null. */
        @Nullable
        JSONObject currentEntry();

        /** العنوان المعروض على الشاشة. */
        @NonNull
        String playbackTitle();

        /** هل الرابط بثّ مباشر؟ */
        boolean isLiveStream(@NonNull String url);

        /** إخفاء زر الإرسال (فشل التهيئة). */
        void hideCastButton();

        /** يستأنف التشغيل المحلي مع الحفاظ على ملف الترجمة والسرعة وإزاحة التوقيت النشطة. */
        default void resumeLocalPlayback(@NonNull String url, long resumePositionMs) {
            androidx.media3.common.Player p = player();
            if (p == null) return;
            p.setMediaItem(MediaItem.fromUri(url));
            p.seekTo(resumePositionMs);
            p.prepare();
            p.play();
        }
    }

    private static final ExecutorService CAST_INIT_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "myplyr-cast-init");
        t.setDaemon(true);
        return t;
    });

    private final Host host;

    private CastContext castContext;
    private CastSession castSession;
    private SessionManagerListener<CastSession> castSessionListener;
    private long castResumePosition = 0;
    private volatile boolean released = false;

    public CastController(@NonNull Host host) {
        this.host = host;
    }

    /** يهيّئ الكاست بشكل غير متزامن لتفادي حظر الخيط الرئيسي أثناء تحميل Dynamite؛ عند الفشل يخفي الزر بهدوء. */
    public void init() {
        MediaRouteButton button = host.castButton();
        if (button == null) return;
        released = false;
        try {
            Context appCtx = host.context().getApplicationContext();
            CastContext.getSharedInstance(appCtx, CAST_INIT_EXECUTOR)
                    .addOnSuccessListener(ctx -> {
                        if (released || ctx == null) return;
                        try {
                            castContext = ctx;
                            CastButtonFactory.setUpMediaRouteButton(appCtx, button);
                            setupSessionListener();
                        } catch (Throwable t) {
                            host.hideCastButton();
                        }
                    })
                    .addOnFailureListener(err -> {
                        if (!released) {
                            host.hideCastButton();
                        }
                    });
        } catch (Throwable t) {
            host.hideCastButton();
        }
    }

    /** يزيل مستمع الجلسة. يُستدعى من onDestroy. */
    public void release() {
        released = true;
        if (castContext != null && castSessionListener != null) {
            try {
                castContext.getSessionManager().removeSessionManagerListener(
                        castSessionListener, CastSession.class);
            } catch (Throwable ignored) {
            }
        }
    }

    // ==================================================================
    // داخلية
    // ==================================================================

    private void setupSessionListener() {
        if (castContext == null) return;
        castSessionListener = new SessionManagerListener<CastSession>() {
            @Override
            public void onSessionStarting(@NonNull CastSession session) {
            }

            @Override
            public void onSessionStarted(@NonNull CastSession session, @NonNull String sessionId) {
                castSession = session;
                loadRemoteMedia();
            }

            @Override
            public void onSessionStartFailed(@NonNull CastSession session, int error) {
                castSession = null;
            }

            @Override
            public void onSessionEnding(@NonNull CastSession session) {
            }

            @Override
            public void onSessionEnded(@NonNull CastSession session, int error) {
                // v7.18.0: كان castSession يُصفَّر قبل resumeLocalPlayback، فتستحيل قراءة
                // الموضع الذي وصلت إليه على التلفاز ويعود المشغل لنقطة البداية.
                try {
                    resumeLocalPlayback();
                } finally {
                    castSession = null;
                }
            }

            @Override
            public void onSessionResuming(@NonNull CastSession session, @NonNull String sessionId) {
            }

            @Override
            public void onSessionResumed(@NonNull CastSession session, boolean wasSuspended) {
                castSession = session;
                loadRemoteMedia();
            }

            @Override
            public void onSessionResumeFailed(@NonNull CastSession session, int error) {
                castSession = null;
            }

            @Override
            public void onSessionSuspended(@NonNull CastSession session, int reason) {
            }
        };
        try {
            castContext.getSessionManager().addSessionManagerListener(castSessionListener, CastSession.class);
            castSession = castContext.getSessionManager().getCurrentCastSession();
        } catch (Throwable ignored) {
        }
    }

    /** يرسل الوسائط الحالية إلى جهاز الكاست. */
    private void loadRemoteMedia() {
        String url = host.currentUrl();
        if (castSession == null || url == null || url.isEmpty()) return;
        RemoteMediaClient remoteMediaClient = castSession.getRemoteMediaClient();
        if (remoteMediaClient == null) return;

        androidx.media3.common.Player player = host.player();
        long currentPos = (player != null) ? Math.max(0, player.getCurrentPosition()) : 0;
        castResumePosition = currentPos;

        if (player != null) {
            player.pause();
            player.stop();
        }

        try {
            JSONObject entry = host.currentEntry();
            String title = host.playbackTitle();

            String lower = url.toLowerCase(Locale.ROOT);
            String contentType = (lower.contains(".m3u8") || lower.contains("/live/"))
                    ? "application/x-mpegurl"
                    : "video/mp4";

            MediaMetadata metadata = new MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE);
            metadata.putString(MediaMetadata.KEY_TITLE, title);

            String coverUrl = (entry != null) ? entry.optString("cover", "") : "";
            if (coverUrl.isEmpty() && entry != null) {
                coverUrl = entry.optString("icon", "");
            }
            if (!coverUrl.isEmpty()) {
                metadata.addImage(new WebImage(Uri.parse(coverUrl)));
            }

            MediaInfo mediaInfo = new MediaInfo.Builder(url)
                    .setStreamType(host.isLiveStream(url)
                            ? MediaInfo.STREAM_TYPE_LIVE
                            : MediaInfo.STREAM_TYPE_BUFFERED)
                    .setContentType(contentType)
                    .setMetadata(metadata)
                    .build();

            MediaLoadRequestData loadRequestData = new MediaLoadRequestData.Builder()
                    .setMediaInfo(mediaInfo)
                    .setAutoplay(true)
                    .setCurrentTime(currentPos)
                    .build();

            remoteMediaClient.load(loadRequestData);
        } catch (Throwable ignored) {
        }
    }

    /** يعيد التشغيل محلياً من موضع الكاست عند انتهاء الجلسة. */
    private void resumeLocalPlayback() {
        String url = host.currentUrl();
        androidx.media3.common.Player player = host.player();
        if (player == null || url == null) return;
        long resumePos = castResumePosition;
        if (castSession != null && castSession.getRemoteMediaClient() != null) {
            long remotePos = castSession.getRemoteMediaClient().getApproximateStreamPosition();
            if (remotePos > 0) resumePos = remotePos;
        }
        try {
            host.resumeLocalPlayback(url, Math.max(0L, resumePos));
        } catch (Throwable ignored) {
        }
    }
}
