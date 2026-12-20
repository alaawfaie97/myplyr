package com.myplyr.mobile.e2e.tier1;

import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Tier 1 — Feature 3: Dual Audio Quick Switch.
 * Authoritative Source: ORIGINAL_REQUEST.md §R1, PROJECT.md §3 & §Interface Contracts.
 */
public class Tier1Feature03DualAudioSwitchTest {

    @Test
    public void testAudioTrackCycleSingleTap() {
        int totalTracks = 3;
        int current = 0;
        int next = ContractHarness.cycleAudioTrack(current, totalTracks);
        assertEquals("Single tap must advance audio track index from 0 to 1", 1, next);

        int third = ContractHarness.cycleAudioTrack(next, totalTracks);
        assertEquals("Next tap must advance audio track index from 1 to 2", 2, third);
    }

    @Test
    public void testAudioTrackCycleWraparound() {
        int totalTracks = 3;
        int current = 2; // last track
        int wrapped = ContractHarness.cycleAudioTrack(current, totalTracks);
        assertEquals("Tapping on last track must wrap around to index 0", 0, wrapped);
    }

    @Test
    public void testAudioTrackHudFormattingWithLanguage() {
        String hud = ContractHarness.formatAudioTrackHud(1, 3, "Arabic", "Track 2");
        assertEquals("HUD text must display index, total and language", "Audio 2/3: Arabic", hud);
    }

    @Test
    public void testAudioTrackHudFormattingWithTrackName() {
        String hud = ContractHarness.formatAudioTrackHud(0, 2, null, "Commentary 1");
        assertEquals("HUD text without language must fall back to track name", "Audio 1/2: Commentary 1", hud);
    }

    @Test
    public void testSingleTrackStreamCyclePreservesIndex() {
        int totalTracks = 1;
        int next = ContractHarness.cycleAudioTrack(0, totalTracks);
        assertEquals("Cycling a single-track stream must stay at index 0", 0, next);
    }
}
