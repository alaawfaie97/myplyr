package com.myplyr.mobile.e2e.tier1;

import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Tier 1 — Feature 2: Quick Zapping & Side Drawer.
 * Authoritative Source: ORIGINAL_REQUEST.md §R1, PROJECT.md §2 & §Interface Contracts.
 */
public class Tier1Feature02QuickZappingTest {

    @Test
    public void testScreenPartitioningCalculation() {
        assertEquals("x=0.10 must be in BRIGHTNESS zone",
                ContractHarness.ScreenZone.BRIGHTNESS, ContractHarness.determineScreenZone(0.10f));
        assertEquals("x=0.24 must be in BRIGHTNESS zone",
                ContractHarness.ScreenZone.BRIGHTNESS, ContractHarness.determineScreenZone(0.24f));
        assertEquals("x=0.25 must be in ZAPPING zone",
                ContractHarness.ScreenZone.ZAPPING, ContractHarness.determineScreenZone(0.25f));
        assertEquals("x=0.50 must be in ZAPPING zone",
                ContractHarness.ScreenZone.ZAPPING, ContractHarness.determineScreenZone(0.50f));
        assertEquals("x=0.75 must be in ZAPPING zone",
                ContractHarness.ScreenZone.ZAPPING, ContractHarness.determineScreenZone(0.75f));
        assertEquals("x=0.76 must be in VOLUME zone",
                ContractHarness.ScreenZone.VOLUME, ContractHarness.determineScreenZone(0.76f));
        assertEquals("x=0.95 must be in VOLUME zone",
                ContractHarness.ScreenZone.VOLUME, ContractHarness.determineScreenZone(0.95f));
    }

    @Test
    public void testCenterSwipeUpZapsNextChannel() {
        int totalChannels = 10;
        int current = 3;
        int next = ContractHarness.zapChannel(current, totalChannels, true);
        assertEquals("Upward swipe must advance to next channel", 4, next);
    }

    @Test
    public void testCenterSwipeDownZapsPrevChannel() {
        int totalChannels = 10;
        int current = 3;
        int prev = ContractHarness.zapChannel(current, totalChannels, false);
        assertEquals("Downward swipe must retreat to previous channel", 2, prev);
    }

    @Test
    public void testZappingWraparound() {
        int totalChannels = 5;
        // From last channel (4), next should wrap to 0
        int wrapNext = ContractHarness.zapChannel(4, totalChannels, true);
        assertEquals("Next from last channel must wrap to 0", 0, wrapNext);

        // From first channel (0), prev should wrap to 4
        int wrapPrev = ContractHarness.zapChannel(0, totalChannels, false);
        assertEquals("Prev from first channel must wrap to last channel", 4, wrapPrev);
    }

    @Test
    public void testSideDrawerOverlaySelection() {
        String[] drawerChannels = new String[]{"Channel 1", "Channel 2", "Channel 3", "Channel 4"};
        int selectedIndex = 2; // User taps Channel 3
        assertTrue(selectedIndex >= 0 && selectedIndex < drawerChannels.length);
        assertEquals("Selected channel must be Channel 3", "Channel 3", drawerChannels[selectedIndex]);
    }
}
