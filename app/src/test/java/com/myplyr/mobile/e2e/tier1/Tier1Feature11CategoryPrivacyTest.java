package com.myplyr.mobile.e2e.tier1;

import com.myplyr.mobile.AdultGate;
import com.myplyr.mobile.e2e.harness.ContractHarness;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Tier 1 — Feature 11: Hide / PIN Protect Categories.
 * Authoritative Source: ORIGINAL_REQUEST.md §R3, PROJECT.md §11 & §Interface Contracts.
 */
public class Tier1Feature11CategoryPrivacyTest {

    private final String SUB_ID = "sub_101";
    private final String CAT_LOCKED = "cat_vip_adult";
    private final String CAT_HIDDEN = "cat_redundant";

    @Test
    public void testLockCategoryWithPin() {
        ContractHarness.CategoryPrivacyManager mgr = new ContractHarness.CategoryPrivacyManager();
        assertFalse(mgr.isLocked(SUB_ID, CAT_LOCKED));

        mgr.lockCategory(SUB_ID, CAT_LOCKED);
        assertTrue("Category must now be locked", mgr.isLocked(SUB_ID, CAT_LOCKED));
        assertFalse("Locked category must not be accessible without session unlock",
                mgr.isAccessible(SUB_ID, CAT_LOCKED));
    }

    @Test
    public void testHideCategoryHidesFromList() {
        ContractHarness.CategoryPrivacyManager mgr = new ContractHarness.CategoryPrivacyManager();
        assertFalse(mgr.isHidden(SUB_ID, CAT_HIDDEN));

        mgr.hideCategory(SUB_ID, CAT_HIDDEN);
        assertTrue("Category must now be hidden", mgr.isHidden(SUB_ID, CAT_HIDDEN));
    }

    @Test
    public void testUnlockCategoryWithCorrectPin() {
        ContractHarness.CategoryPrivacyManager mgr = new ContractHarness.CategoryPrivacyManager();
        mgr.lockCategory(SUB_ID, CAT_LOCKED);

        // Default PIN is 9630
        boolean unlocked = mgr.unlockSession("9630");
        assertTrue("Correct PIN must unlock session", unlocked);
        assertTrue("Session must be unlocked", mgr.isSessionUnlocked());
        assertTrue("Locked category must now be accessible in unlocked session",
                mgr.isAccessible(SUB_ID, CAT_LOCKED));
    }

    @Test
    public void testUnlockCategoryFailsWithWrongPin() {
        ContractHarness.CategoryPrivacyManager mgr = new ContractHarness.CategoryPrivacyManager();
        mgr.lockCategory(SUB_ID, CAT_LOCKED);

        boolean unlocked = mgr.unlockSession("0000"); // wrong PIN
        assertFalse("Wrong PIN must fail to unlock session", unlocked);
        assertFalse(mgr.isSessionUnlocked());
        assertFalse("Locked category must remain inaccessible",
                mgr.isAccessible(SUB_ID, CAT_LOCKED));
    }

    @Test
    public void testSessionLockExpiresOnLockSession() {
        ContractHarness.CategoryPrivacyManager mgr = new ContractHarness.CategoryPrivacyManager();
        mgr.lockCategory(SUB_ID, CAT_LOCKED);
        mgr.unlockSession("9630");
        assertTrue(mgr.isAccessible(SUB_ID, CAT_LOCKED));

        // User locks or background reset occurs
        mgr.lockSession();
        assertFalse("Session must be locked again", mgr.isSessionUnlocked());
        assertFalse("Locked category must be protected again",
                mgr.isAccessible(SUB_ID, CAT_LOCKED));
    }
}
