package com.myplyr.mobile;

import android.content.Context;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;

import androidx.annotation.NonNull;

/**
 * v7.12.3 — جلسة الوسائط وأوامر PiP.
 *
 * <p>استُخرجت من {@link PlayerActivity}: تمثّل «تحكّم النظام» بالتشغيل
 * (زر سماعة/بلوتوث، إشعار الوسائط، أوامر PiP).</p>
 *
 * <p>الاقتران الوحيد: {@link Player} ونداء تحديث أوامر PiP. لا
 * يمسّ الواجهة ولا حالة المشاهدة.</p>
 */
public final class MediaSessionManager {

    /** الجسر مع النشاط. */
    public interface Host {
        @NonNull
        Context context();

        /** المشغّل الحالي، قد يكون null قبل التهيئة. */
        @androidx.annotation.Nullable
        androidx.media3.common.Player player();

        /** يحدّث أوامر PiP (Play/Pause/Next). */
        void updatePipActions();

        /** التشغيل/الإيقاف من إشعار PiP. */
        void togglePlayPause();

        /** الحلقة التالية (من زر السماعة أو PiP). */
        void playNextEpisode();

        /** الحلقة السابقة. */
        void playPrevEpisode();
    }

    /** أفعال أوامر PiP. */
    public interface Actions {
        String PLAY_PAUSE = "com.myplyr.mobile.PIP_PLAY_PAUSE";
        String NEXT = "com.myplyr.mobile.PIP_NEXT";
    }

    private final Host host;

    private MediaSession mediaSession;

    public MediaSessionManager(@NonNull Host host) {
        this.host = host;
    }

    /** ينشئ الجلسة. يُستدعى مرة واحدة من onCreate (أزرار PiP تُدار حصراً في PlayerActivity). */
    public void init() {
        mediaSession = new MediaSession(host.context(), "MyPlyrSession");
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                androidx.media3.common.Player p = host.player();
                if (p != null) {
                    if (p.getPlaybackState() == androidx.media3.common.Player.STATE_ENDED) {
                        p.seekTo(0);
                    }
                    p.play();
                    host.updatePipActions();
                }
            }

            @Override
            public void onPause() {
                androidx.media3.common.Player p = host.player();
                if (p != null) {
                    p.pause();
                    host.updatePipActions();
                }
            }

            @Override
            public void onSkipToNext() {
                host.playNextEpisode();
            }

            @Override
            public void onSkipToPrevious() {
                host.playPrevEpisode();
            }
        });
        mediaSession.setActive(true);
    }

    /** تحديث حالة الجلسة (يستدعيها المشغّل عند تغيّر الحالة). */
    public void updatePlaybackState(boolean isPlaying, long positionMs, float speed,
                                    boolean hasNext, boolean hasPrev) {
        if (mediaSession == null) return;
        try {
            long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY_PAUSE;
            if (hasNext) actions |= PlaybackState.ACTION_SKIP_TO_NEXT;
            if (hasPrev) actions |= PlaybackState.ACTION_SKIP_TO_PREVIOUS;
            PlaybackState.Builder b = new PlaybackState.Builder().setActions(actions);
            int state = isPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
            b.setState(state, positionMs, speed);
            mediaSession.setPlaybackState(b.build());
        } catch (Exception ignored) {
        }
    }

    /** تحرير الجلسة. يُستدعى من onDestroy. */
    public void release() {
        if (mediaSession != null) {
            mediaSession.setActive(false);
            mediaSession.release();
            mediaSession = null;
        }
    }
}
