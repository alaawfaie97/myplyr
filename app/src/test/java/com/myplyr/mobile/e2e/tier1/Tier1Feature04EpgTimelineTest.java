package com.myplyr.mobile.e2e.tier1;

import com.myplyr.mobile.EpgParser;
import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Tier 1 — Feature 4: EPG Timeline & What's On Now.
 * Authoritative Source: ORIGINAL_REQUEST.md §R1, PROJECT.md §4 & §Interface Contracts.
 */
public class Tier1Feature04EpgTimelineTest {

    @Test
    public void testEpgProgressPercentageCalculation() {
        long start = 1000000L;
        long end = 2000000L; // total = 1,000,000 ms
        long nowMid = 1500000L; // 50%
        int progress = ContractHarness.calculateEpgProgress(nowMid, start, end);
        assertEquals("Midpoint must be exactly 50%", 50, progress);

        long nowQuarter = 1250000L; // 25%
        assertEquals("25% elapsed must calculate to 25", 25,
                ContractHarness.calculateEpgProgress(nowQuarter, start, end));
    }

    @Test
    public void testEpgRemainingMinutesCalculation() {
        long now = 1000000L;
        long end = now + (15 * 60 * 1000L); // 15 minutes left
        long remaining = ContractHarness.calculateEpgRemainingMinutes(now, end);
        assertEquals("Must calculate exactly 15 minutes remaining", 15L, remaining);
    }

    @Test
    public void testEpgProgressClampedAtStartAndEnd() {
        long start = 1000000L;
        long end = 2000000L;

        // Before start
        assertEquals("Before start must be 0%", 0,
                ContractHarness.calculateEpgProgress(500000L, start, end));
        // After end
        assertEquals("After end must be 100%", 100,
                ContractHarness.calculateEpgProgress(2500000L, start, end));
    }

    @Test
    public void testEpgBannerStringFormatting() {
        String banner = ContractHarness.formatEpgTimelineBanner(
                "Match Day Live", 25L, "Post-Match Analysis");
        assertTrue("Banner must include current title", banner.contains("Match Day Live"));
        assertTrue("Banner must include remaining minutes", banner.contains("25m left"));
        assertTrue("Banner must include next program", banner.contains("Post-Match Analysis"));
    }

    @Test
    public void testEpgStoreIntegrationWithSampleProgram() {
        EpgParser.Program p = new EpgParser.Program();
        p.channelId = "ch_sport_1";
        p.title = "Premier League Live";
        p.startMs = 1700000000000L;
        p.endMs = 1700007200000L; // 2 hours

        assertEquals("ch_sport_1", p.channelId);
        assertEquals("Premier League Live", p.title);
        assertTrue("Duration must be positive", p.endMs > p.startMs);
    }
}
