package com.myplyr.mobile.e2e.tier1;

import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Tier 1 — Feature 1: Multi-View / Quad View.
 * Authoritative Source: ORIGINAL_REQUEST.md §R1, PROJECT.md §1 & §Interface Contracts.
 */
public class Tier1Feature01MultiViewTest {

    @Test
    public void testDualViewModeInitialization() {
        List<String> urls = Arrays.asList("http://live.test/ch1.m3u8", "http://live.test/ch2.m3u8");
        ContractHarness.MultiViewModel mv = new ContractHarness.MultiViewModel(
                ContractHarness.MultiViewModel.MODE_DUAL, urls);

        assertEquals("Dual mode must have exactly 2 active viewports",
                2, mv.getActiveViewportCount());
        assertEquals("Initial active tile must be index 0", 0, mv.getActiveTileIndex());
        assertEquals(urls.get(0), mv.getChannelForTile(0));
        assertEquals(urls.get(1), mv.getChannelForTile(1));
    }

    @Test
    public void testQuadViewModeInitialization() {
        List<String> urls = Arrays.asList(
                "http://live.test/ch1.m3u8", "http://live.test/ch2.m3u8",
                "http://live.test/ch3.m3u8", "http://live.test/ch4.m3u8"
        );
        ContractHarness.MultiViewModel mv = new ContractHarness.MultiViewModel(
                ContractHarness.MultiViewModel.MODE_QUAD, urls);

        assertEquals("Quad mode must have exactly 4 active viewports",
                4, mv.getActiveViewportCount());
        assertEquals("Tile 0 URL must match", urls.get(0), mv.getChannelForTile(0));
        assertEquals("Tile 1 URL must match", urls.get(1), mv.getChannelForTile(1));
        assertEquals("Tile 2 URL must match", urls.get(2), mv.getChannelForTile(2));
        assertEquals("Tile 3 URL must match", urls.get(3), mv.getChannelForTile(3));
    }

    @Test
    public void testSingleActiveAudioRouting() {
        ContractHarness.MultiViewModel mv = new ContractHarness.MultiViewModel(
                ContractHarness.MultiViewModel.MODE_QUAD, null);

        // Tile 0 active initially
        assertEquals("Active tile volume must be 1.0f", 1.0f, mv.getTileVolume(0), 0.001f);
        assertEquals("Inactive tile 1 volume must be 0.0f", 0.0f, mv.getTileVolume(1), 0.001f);
        assertEquals("Inactive tile 2 volume must be 0.0f", 0.0f, mv.getTileVolume(2), 0.001f);
        assertEquals("Inactive tile 3 volume must be 0.0f", 0.0f, mv.getTileVolume(3), 0.001f);
    }

    @Test
    public void testAudioSwitchOnTileTap() {
        ContractHarness.MultiViewModel mv = new ContractHarness.MultiViewModel(
                ContractHarness.MultiViewModel.MODE_QUAD, null);

        // Switch to tile 2
        mv.routeAudio(2);
        assertEquals(2, mv.getActiveTileIndex());
        assertEquals("Tile 0 must now be muted (0.0f)", 0.0f, mv.getTileVolume(0), 0.001f);
        assertEquals("Tile 1 must be muted (0.0f)", 0.0f, mv.getTileVolume(1), 0.001f);
        assertEquals("Tile 2 must now have volume 1.0f", 1.0f, mv.getTileVolume(2), 0.001f);
        assertEquals("Tile 3 must be muted (0.0f)", 0.0f, mv.getTileVolume(3), 0.001f);
    }

    @Test
    public void testModeSwitchDualToQuad() {
        List<String> dualUrls = Arrays.asList("http://live.test/ch1.m3u8", "http://live.test/ch2.m3u8");
        ContractHarness.MultiViewModel mv = new ContractHarness.MultiViewModel(
                ContractHarness.MultiViewModel.MODE_DUAL, dualUrls);

        mv.setMode(ContractHarness.MultiViewModel.MODE_QUAD);
        assertEquals(4, mv.getActiveViewportCount());
        assertEquals("Channels from dual mode must be preserved", "http://live.test/ch1.m3u8", mv.getChannelForTile(0));
        assertEquals("Channels from dual mode must be preserved", "http://live.test/ch2.m3u8", mv.getChannelForTile(1));

        // Assign additional channels for quad
        mv.setChannelForTile(2, "http://live.test/ch3.m3u8");
        mv.setChannelForTile(3, "http://live.test/ch4.m3u8");
        assertEquals("http://live.test/ch3.m3u8", mv.getChannelForTile(2));
        assertEquals("http://live.test/ch4.m3u8", mv.getChannelForTile(3));
    }
}
