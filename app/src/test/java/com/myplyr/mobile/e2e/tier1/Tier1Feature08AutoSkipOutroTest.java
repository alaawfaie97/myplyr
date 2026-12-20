package com.myplyr.mobile.e2e.tier1;

import com.myplyr.mobile.BingeQueue;
import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Tier 1 — Feature 8: Auto-Skip Outro & Binge Mode.
 * Authoritative Source: ORIGINAL_REQUEST.md §R2, PROJECT.md §8 & §Interface Contracts.
 */
public class Tier1Feature08AutoSkipOutroTest {

    private final long OUTRO_THRESHOLD_MS = 60000L; // 60s
    private final long EPISODE_DURATION_MS = 1800000L; // 30m

    @Test
    public void testOutroWindowDetection() {
        // 45s remaining (less than 60s)
        long currentPos = EPISODE_DURATION_MS - 45000L;
        boolean inOutro = ContractHarness.isInOutroWindow(EPISODE_DURATION_MS, currentPos, OUTRO_THRESHOLD_MS);
        assertTrue("Position at 45s remaining must be inside outro window", inOutro);
    }

    @Test
    public void testOutroWindowIgnoredBeforeThreshold() {
        // 120s remaining (more than 60s)
        long currentPos = EPISODE_DURATION_MS - 120000L;
        boolean inOutro = ContractHarness.isInOutroWindow(EPISODE_DURATION_MS, currentPos, OUTRO_THRESHOLD_MS);
        assertFalse("Position at 120s remaining must NOT be inside outro window", inOutro);
    }

    @Test
    public void testOutroWindowBoundaryExactThreshold() {
        // Exactly 60s remaining
        long currentPos = EPISODE_DURATION_MS - OUTRO_THRESHOLD_MS;
        boolean inOutro = ContractHarness.isInOutroWindow(EPISODE_DURATION_MS, currentPos, OUTRO_THRESHOLD_MS);
        assertTrue("Position at exact threshold boundary must be inside outro window", inOutro);
    }

    @Test
    public void testBingeQueueItemModelLabelFormatting() {
        BingeQueue.Item itemSeasonEp = new BingeQueue.Item();
        itemSeasonEp.season = 2;
        itemSeasonEp.episode = 5;
        assertEquals("S02E05", itemSeasonEp.label());

        BingeQueue.Item itemEpOnly = new BingeQueue.Item();
        itemEpOnly.season = 0;
        itemEpOnly.episode = 8;
        assertEquals("الحلقة 8", itemEpOnly.label());

        BingeQueue.Item itemTitleOnly = new BingeQueue.Item();
        itemTitleOnly.season = 0;
        itemTitleOnly.episode = 0;
        itemTitleOnly.title = "Special Featurette";
        assertEquals("Special Featurette", itemTitleOnly.label());
    }

    @Test
    public void testShortClipDoesNotTriggerOutro() {
        long shortClipDuration = 30000L; // 30s total
        long currentPos = 10000L; // 10s into clip
        boolean inOutro = ContractHarness.isInOutroWindow(shortClipDuration, currentPos, OUTRO_THRESHOLD_MS);
        assertFalse("Short clip whose total duration is less than threshold must not trigger outro", inOutro);
    }
}
