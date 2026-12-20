package com.myplyr.mobile;

import android.media.audiofx.DynamicsProcessing;
import android.os.Build;
import android.util.Log;

import androidx.annotation.Nullable;

/**
 * Audio Night Mode controller: compresses loud action/explosions while lifting quiet dialogue
 * using Android DynamicsProcessing (API 28+), with deterministic fallback settings for older APIs.
 */
public final class NightModeAudioHelper {

    private static final String TAG = "NightModeAudioHelper";

    /**
     * Fallback 5-band EQ curve (in milliBels) when DynamicsProcessing is unavailable (API < 28):
     * gently trims sub-bass rumble, lifts speech clarity (1kHz-4kHz), softens piercing highs.
     */
    static final int[] FALLBACK_NIGHT_BANDS_MB = {-400, -100, 450, 350, -150};

    @Nullable
    private Object dynamicsProcessing;
    private int attachedSessionId = 0;

    public static boolean supportsDynamicsProcessing() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P;
    }

    public static int[] fallbackNightBandsMb() {
        return FALLBACK_NIGHT_BANDS_MB.clone();
    }

    public boolean apply(int sessionId, boolean enabled) {
        if (sessionId == 0) return false;
        if (!supportsDynamicsProcessing()) {
            release();
            return false;
        }
        try {
            if (!enabled) {
                if (dynamicsProcessing instanceof DynamicsProcessing) {
                    ((DynamicsProcessing) dynamicsProcessing).setEnabled(false);
                }
                return false;
            }
            if (!(dynamicsProcessing instanceof DynamicsProcessing) || attachedSessionId != sessionId) {
                release();
                DynamicsProcessing.Config.Builder cfgBuilder = new DynamicsProcessing.Config.Builder(
                        DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                        2,
                        true,
                        0,
                        true,
                        3,
                        true,
                        0,
                        true
                );
                DynamicsProcessing.Config config = cfgBuilder.build();

                // Multiband compressor: gentle sub-bass tame, strong vocal lift, peak leveling
                DynamicsProcessing.Mbc mbc = new DynamicsProcessing.Mbc(true, true, 3);
                // Band 0: Bass (< 250 Hz) - prevent booming explosions
                mbc.setBand(0, new DynamicsProcessing.MbcBand(
                        true, 250f, 15f, 45f, 3.2f, -26f, 6f, 12f, -18f, 0f, -2f));
                // Band 1: Speech/Dialogue (250 Hz - 3500 Hz) - lift quiet dialogue cleanly
                mbc.setBand(1, new DynamicsProcessing.MbcBand(
                        true, 3500f, 12f, 60f, 2.4f, -30f, 5f, 8f, -14f, 4.5f, 1.5f));
                // Band 2: Highs (> 3500 Hz) - tame harsh sibilance/glass shatter
                mbc.setBand(2, new DynamicsProcessing.MbcBand(
                        true, 20000f, 10f, 45f, 3.0f, -24f, 6f, 10f, -16f, 0f, -1f));

                DynamicsProcessing.Limiter limiter = new DynamicsProcessing.Limiter(
                        true, true, 0, 5f, 40f, 3.5f, -3.5f, 2.0f);

                DynamicsProcessing dp = new DynamicsProcessing(0, sessionId, config);
                dp.setMbcAllChannelsTo(mbc);
                dp.setLimiterAllChannelsTo(limiter);
                dp.setEnabled(true);
                dynamicsProcessing = dp;
                attachedSessionId = sessionId;
                return true;
            } else {
                ((DynamicsProcessing) dynamicsProcessing).setEnabled(true);
                return true;
            }
        } catch (Throwable t) {
            Log.w(TAG, "DynamicsProcessing apply failed: " + t.getMessage());
            release();
            return false;
        }
    }

    public void release() {
        if (Build.VERSION.SDK_INT >= 28 && dynamicsProcessing != null) {
            releaseApi28(dynamicsProcessing);
        }
        dynamicsProcessing = null;
        attachedSessionId = 0;
    }

    @androidx.annotation.RequiresApi(28)
    private static void releaseApi28(Object dpObj) {
        if (dpObj instanceof DynamicsProcessing) {
            try {
                ((DynamicsProcessing) dpObj).release();
            } catch (Throwable ignored) {
            }
        }
    }
}
