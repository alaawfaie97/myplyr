package com.myplyr.mobile.e2e.tier1;

import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

/**
 * Tier 1 — Feature 10: Custom Bouquets.
 * Authoritative Source: ORIGINAL_REQUEST.md §R3, PROJECT.md §10 & §Interface Contracts.
 */
public class Tier1Feature10CustomBouquetsTest {

    private final String SUB_ID = "sub_99";

    @Test
    public void testCreateCustomBouquet() {
        ContractHarness.BouquetManager mgr = new ContractHarness.BouquetManager();
        ContractHarness.CustomBouquet bouquet = mgr.createBouquet(SUB_ID, "Champions League");

        assertNotNull("Bouquet must not be null", bouquet);
        assertNotNull("Bouquet ID must be generated", bouquet.id);
        assertEquals("Champions League", bouquet.name);
        assertEquals(SUB_ID, bouquet.subId);

        List<ContractHarness.CustomBouquet> list = mgr.getBouquets(SUB_ID);
        assertEquals("Bouquet list size must be 1", 1, list.size());
    }

    @Test
    public void testAddChannelsToBouquet() {
        ContractHarness.BouquetManager mgr = new ContractHarness.BouquetManager();
        ContractHarness.CustomBouquet b = mgr.createBouquet(SUB_ID, "News Hub");

        assertTrue(mgr.addChannelToBouquet(SUB_ID, b.id, "ch_bbc"));
        assertTrue(mgr.addChannelToBouquet(SUB_ID, b.id, "ch_cnn"));
        assertTrue(mgr.addChannelToBouquet(SUB_ID, b.id, "ch_aljazeera"));

        assertEquals(3, b.channelIds.size());
        assertEquals("ch_bbc", b.channelIds.get(0));
        assertEquals("ch_cnn", b.channelIds.get(1));
        assertEquals("ch_aljazeera", b.channelIds.get(2));
    }

    @Test
    public void testRemoveChannelFromBouquet() {
        ContractHarness.BouquetManager mgr = new ContractHarness.BouquetManager();
        ContractHarness.CustomBouquet b = mgr.createBouquet(SUB_ID, "Cinema HD");
        mgr.addChannelToBouquet(SUB_ID, b.id, "ch_movie_1");
        mgr.addChannelToBouquet(SUB_ID, b.id, "ch_movie_2");
        assertEquals(2, b.channelIds.size());

        boolean removed = mgr.removeChannelFromBouquet(SUB_ID, b.id, "ch_movie_1");
        assertTrue("Channel must be successfully removed", removed);
        assertEquals(1, b.channelIds.size());
        assertEquals("ch_movie_2", b.channelIds.get(0));
    }

    @Test
    public void testReorderChannelsInBouquet() {
        ContractHarness.BouquetManager mgr = new ContractHarness.BouquetManager();
        ContractHarness.CustomBouquet b = mgr.createBouquet(SUB_ID, "Sports Mix");
        mgr.addChannelToBouquet(SUB_ID, b.id, "ch_1");
        mgr.addChannelToBouquet(SUB_ID, b.id, "ch_2");
        mgr.addChannelToBouquet(SUB_ID, b.id, "ch_3");

        // Move ch_3 from index 2 to index 0
        boolean reordered = mgr.reorderChannels(SUB_ID, b.id, 2, 0);
        assertTrue(reordered);
        assertEquals("ch_3", b.channelIds.get(0));
        assertEquals("ch_1", b.channelIds.get(1));
        assertEquals("ch_2", b.channelIds.get(2));
    }

    @Test
    public void testDeleteCustomBouquet() {
        ContractHarness.BouquetManager mgr = new ContractHarness.BouquetManager();
        ContractHarness.CustomBouquet b = mgr.createBouquet(SUB_ID, "Temp Bouquet");
        assertEquals(1, mgr.getBouquets(SUB_ID).size());

        boolean deleted = mgr.deleteBouquet(SUB_ID, b.id);
        assertTrue("Bouquet must be deleted", deleted);
        assertEquals(0, mgr.getBouquets(SUB_ID).size());
    }
}
