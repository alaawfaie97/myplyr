package com.myplyr.mobile.e2e;

import com.myplyr.mobile.e2e.tier1.*;
import com.myplyr.mobile.e2e.tier2.*;
import com.myplyr.mobile.e2e.tier3.Tier3CrossFeatureCombinationsTest;
import com.myplyr.mobile.e2e.tier4.Tier4RealWorldScenariosTest;
import org.junit.runner.RunWith;
import org.junit.runners.Suite;

/**
 * Master E2E Test Suite Runner for MyPlyr 12-Feature Suite.
 * Executes all 138 tests across Tiers 1, 2, 3, and 4.
 */
@RunWith(Suite.class)
@Suite.SuiteClasses({
        // Tier 1: Feature Coverage (60 tests)
        Tier1Feature01MultiViewTest.class,
        Tier1Feature02QuickZappingTest.class,
        Tier1Feature03DualAudioSwitchTest.class,
        Tier1Feature04EpgTimelineTest.class,
        Tier1Feature05BatchDownloaderTest.class,
        Tier1Feature06AspectRatioTest.class,
        Tier1Feature07VolumeOverboostTest.class,
        Tier1Feature08AutoSkipOutroTest.class,
        Tier1Feature09BackupRestoreTest.class,
        Tier1Feature10CustomBouquetsTest.class,
        Tier1Feature11CategoryPrivacyTest.class,
        Tier1Feature12StreamDiagnosticTest.class,

        // Tier 2: Boundary & Corner Cases (60 tests)
        Tier2BoundaryFeature01To04Test.class,
        Tier2BoundaryFeature05To08Test.class,
        Tier2BoundaryFeature09To12Test.class,

        // Tier 3: Cross-Feature Combinations (12 tests)
        Tier3CrossFeatureCombinationsTest.class,

        // Tier 4: Real-World Scenarios (6 tests)
        Tier4RealWorldScenariosTest.class
})
public class E2ETestSuite {
}
