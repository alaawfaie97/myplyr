package com.myplyr.mobile.e2e.tier1;

import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Tier 1 — Feature 7: Volume Overboost 200%.
 * Authoritative Source: ORIGINAL_REQUEST.md §R2, PROJECT.md §7 & §Interface Contracts.
 */
public class Tier1Feature07VolumeOverboostTest {

    private final int MAX_STREAM_VOL = 15;

    @Test
    public void testVolumeNormalRangeZeroToHundred() {
        ContractHarness.VolumeOverboostResult half = ContractHarness.computeVolumeAndGain(0.5f, MAX_STREAM_VOL);
        assertEquals("50% volume should map to half max stream volume", 8, half.systemVolume);
        assertEquals("Target gain must be 0 mB in normal volume range", 0, half.targetGainMb);
        assertFalse("Overboost must not be active below 100%", half.isOverboostActive);
        assertEquals(50, half.totalPercentage);

        ContractHarness.VolumeOverboostResult full = ContractHarness.computeVolumeAndGain(1.0f, MAX_STREAM_VOL);
        assertEquals(MAX_STREAM_VOL, full.systemVolume);
        assertEquals(0, full.targetGainMb);
        assertFalse(full.isOverboostActive);
        assertEquals(100, full.totalPercentage);
    }

    @Test
    public void testVolumeOverboostRangeHundredToTwoHundred() {
        ContractHarness.VolumeOverboostResult boosted = ContractHarness.computeVolumeAndGain(1.25f, MAX_STREAM_VOL);
        assertEquals("System volume must lock at maximum in overboost range", MAX_STREAM_VOL, boosted.systemVolume);
        assertTrue("Gain must be positive (> 0 mB)", boosted.targetGainMb > 0);
        assertTrue("Overboost flag must be true", boosted.isOverboostActive);
        assertEquals(125, boosted.totalPercentage);
    }

    @Test
    public void testVolumeOverboostExactMapping150Percent() {
        ContractHarness.VolumeOverboostResult midBoost = ContractHarness.computeVolumeAndGain(1.50f, MAX_STREAM_VOL);
        assertEquals(MAX_STREAM_VOL, midBoost.systemVolume);
        assertEquals("150% volume (halfway boost) must equal 750 mB gain", 750, midBoost.targetGainMb);
        assertTrue(midBoost.isOverboostActive);
        assertEquals(150, midBoost.totalPercentage);
    }

    @Test
    public void testVolumeOverboostMax200Percent() {
        ContractHarness.VolumeOverboostResult maxBoost = ContractHarness.computeVolumeAndGain(2.0f, MAX_STREAM_VOL);
        assertEquals(MAX_STREAM_VOL, maxBoost.systemVolume);
        assertEquals("200% volume must equal maximum 1500 mB gain", 1500, maxBoost.targetGainMb);
        assertTrue(maxBoost.isOverboostActive);
        assertEquals(200, maxBoost.totalPercentage);
    }

    @Test
    public void testVolumeClampingAbove200AndBelow0() {
        ContractHarness.VolumeOverboostResult over = ContractHarness.computeVolumeAndGain(2.75f, MAX_STREAM_VOL);
        assertEquals("Values above 200% must clamp to 200%", 200, over.totalPercentage);
        assertEquals(1500, over.targetGainMb);

        ContractHarness.VolumeOverboostResult under = ContractHarness.computeVolumeAndGain(-0.4f, MAX_STREAM_VOL);
        assertEquals("Values below 0% must clamp to 0%", 0, under.totalPercentage);
        assertEquals(0, under.systemVolume);
        assertEquals(0, under.targetGainMb);
    }
}
