package com.myplyr.mobile;

import org.junit.Test;

import java.util.Calendar;
import java.util.TimeZone;

import static org.junit.Assert.*;

/**
 * Unit tests for PlayerExtrasHelper: A-B loop state machine,
 * speed-aware finish time calculation & Arabic formatting,
 * channel recall tracker, and subtitle MIME inference.
 */
public class PlayerExtrasHelperTest {

    @Test
    public void abLoopStateMachineSetASetBLoopBackAndClear() {
        PlayerExtrasHelper.AbLoopState loop = new PlayerExtrasHelper.AbLoopState();
        assertFalse(loop.hasA());
        assertFalse(loop.hasB());
        assertFalse(loop.isActive());
        assertEquals("", loop.formatPillText());

        // Set B without A defaults A to 0 if B >= MIN_AB_LOOP_DURATION_MS
        assertFalse(loop.setB(200L));
        assertFalse(loop.isActive());

        loop.setA(10_000L);
        assertTrue(loop.hasA());
        assertFalse(loop.hasB());
        assertFalse(loop.isActive());
        assertTrue(loop.formatPillText().contains("00:10"));

        // B too close to A (< 500ms) is rejected
        assertFalse(loop.setB(10_400L));
        assertFalse(loop.isActive());

        // Valid B activates loop
        assertTrue(loop.setB(25_000L));
        assertTrue(loop.isActive());
        assertEquals(10_000L, loop.getPointAMs());
        assertEquals(25_000L, loop.getPointBMs());
        assertFalse(loop.shouldLoopBack(24_999L));
        assertTrue(loop.shouldLoopBack(25_000L));
        assertTrue(loop.shouldLoopBack(26_500L));
        assertTrue(loop.formatPillText().contains("00:10"));
        assertTrue(loop.formatPillText().contains("00:25"));

        // Moving A past B clears B automatically
        loop.setA(24_800L);
        assertTrue(loop.hasA());
        assertFalse(loop.hasB());
        assertFalse(loop.isActive());

        loop.clear();
        assertFalse(loop.hasA());
        assertFalse(loop.hasB());
        assertFalse(loop.isActive());
    }

    @Test
    public void finishTimeCalculationAccountsForPlaybackSpeed() {
        // 60 minutes remaining at 1.0x -> 60 min real; at 2.0x -> 30 min real; at 1.5x -> 40 min real
        long posMs = 30L * 60_000L;
        long durMs = 90L * 60_000L;

        assertEquals(60L * 60_000L, PlayerExtrasHelper.computeRemainingRealMs(posMs, durMs, 1.0f));
        assertEquals(30L * 60_000L, PlayerExtrasHelper.computeRemainingRealMs(posMs, durMs, 2.0f));
        assertEquals(40L * 60_000L, PlayerExtrasHelper.computeRemainingRealMs(posMs, durMs, 1.5f));

        // Invalid/live duration returns -1 and empty summary
        assertEquals(-1L, PlayerExtrasHelper.computeRemainingRealMs(0L, 0L, 1.0f));
        assertEquals(-1L, PlayerExtrasHelper.computeFinishEpochMs(1_000_000L, 0L, -1L, 1.0f));
        assertEquals("", PlayerExtrasHelper.formatFinishSummary(1_000_000L, 0L, 0L, 1.0f));
    }

    @Test
    public void finishClockFormatsArabicAmPmDeterministically() {
        TimeZone utc = TimeZone.getTimeZone("UTC");
        Calendar cal = Calendar.getInstance(utc);
        cal.set(2026, Calendar.MARCH, 15, 22, 45, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long nowMs = cal.getTimeInMillis();

        // 2 hours media remaining at 2.0x -> 1 hour real -> finishes at 23:45 UTC ("11:45 م")
        String summary = PlayerExtrasHelper.formatFinishSummary(
                nowMs, 0L, 2L * 3600_000L, 2.0f, utc);
        assertEquals("متبقٍ 1:00:00 · ينتهي 11:45 م", summary);

        // Midnight -> 12:00 ص
        cal.set(2026, Calendar.MARCH, 15, 0, 5, 0);
        assertEquals("12:05 ص", PlayerExtrasHelper.formatClockArabic(cal.getTimeInMillis(), utc));
    }

    @Test
    public void channelRecallTrackerTogglesBetweenPreviousAndCurrent() {
        PlayerExtrasHelper.ChannelRecallTracker tracker = new PlayerExtrasHelper.ChannelRecallTracker();
        assertFalse(tracker.canRecall());

        PlayerExtrasHelper.ChannelEntry ch1 = new PlayerExtrasHelper.ChannelEntry(
                "101", "beIN 1", "http://tv/101.ts", "bein1", 0);
        PlayerExtrasHelper.ChannelEntry ch2 = new PlayerExtrasHelper.ChannelEntry(
                "102", "beIN 2", "http://tv/102.ts", "bein2", 1);

        tracker.onChannelTuned(ch1);
        assertFalse(tracker.canRecall());
        assertEquals("101", tracker.getCurrent().id);

        // Re-tuning same channel does not overwrite previous
        tracker.onChannelTuned(ch1);
        assertFalse(tracker.canRecall());

        tracker.onChannelTuned(ch2);
        assertTrue(tracker.canRecall());
        assertEquals("101", tracker.getPrevious().id);
        assertEquals("102", tracker.getCurrent().id);

        // Recalling back to ch1 sets ch2 as previous
        tracker.onChannelTuned(tracker.getPrevious());
        assertTrue(tracker.canRecall());
        assertEquals("102", tracker.getPrevious().id);
        assertEquals("101", tracker.getCurrent().id);
    }

    @Test
    public void formatClockAndBatteryFormatsTimeAndClampsPercentage() {
        TimeZone utc = TimeZone.getTimeZone("UTC");
        Calendar cal = Calendar.getInstance(utc);
        cal.set(2026, Calendar.MARCH, 15, 22, 45, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long epochMs = cal.getTimeInMillis();

        assertEquals("22:45 · \uD83D\uDD0B 84%", PlayerExtrasHelper.formatClockAndBattery(epochMs, 84, utc));
        assertEquals("22:45 · \uD83D\uDD0B 100%", PlayerExtrasHelper.formatClockAndBattery(epochMs, 140, utc));
        assertEquals("22:45", PlayerExtrasHelper.formatClockAndBattery(epochMs, -1, utc));
    }

    @Test
    public void inferSubtitleMimeTypeMatchesExtensionWithQueryParams() {
        assertEquals("text/vtt", PlayerExtrasHelper.inferSubtitleMimeType("https://h/sub.vtt?token=1"));
        assertEquals("text/x-ssa", PlayerExtrasHelper.inferSubtitleMimeType("movie.ass"));
        assertEquals("text/x-ssa", PlayerExtrasHelper.inferSubtitleMimeType("movie.SSA"));
        assertEquals("application/x-subrip", PlayerExtrasHelper.inferSubtitleMimeType("movie.ar.srt"));
    }
}
