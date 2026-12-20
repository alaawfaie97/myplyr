package com.myplyr.mobile;

import android.content.Context;

import com.myplyr.mobile.e2e.harness.MockContextFactory;

import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;

import static org.junit.Assert.*;

/**
 * Unit tests verifying bug fixes and upgrades:
 * 1. SettingsStore Dynamic theme resolution & Night Mode / Subtitle styling bounds.
 * 2. IptvApiClient AuthResult active_cons & max_connections safe parsing.
 * 3. IptvStore subscription expiry countdown, status badges, and metadata persistence.
 * 4. CacheStatsHelper disk footprint calculation, formatting, and safe temp cache clearing.
 * 5. NightModeAudioHelper fallback curve immutability & speech emphasis shape.
 */
public class BugFixesAndUpgradesTest {

    @Test
    public void dynamicThemeResolvesToThemeMyPlyrDynamic() {
        Context ctx = MockContextFactory.createMockContext();
        SettingsStore store = new SettingsStore(ctx);

        store.setAppTheme(SettingsStore.THEME_DYNAMIC);
        assertEquals(R.style.Theme_MyPlyr_Dynamic, store.getThemeResId());
        assertTrue(store.isDynamicTheme());

        store.setAppTheme(SettingsStore.THEME_AMOLED);
        assertEquals(R.style.Theme_MyPlyr_Amoled, store.getThemeResId());
        assertFalse(store.isDynamicTheme());

        store.setAppTheme(SettingsStore.THEME_OCEAN);
        assertEquals(R.style.Theme_MyPlyr_Ocean, store.getThemeResId());

        store.setAppTheme(SettingsStore.THEME_CYBERPUNK);
        assertEquals(R.style.Theme_MyPlyr_Cyberpunk, store.getThemeResId());

        store.setAppTheme(SettingsStore.THEME_MIDNIGHT);
        assertEquals(R.style.Theme_MyPlyr_Midnight, store.getThemeResId());

        store.setAppTheme(SettingsStore.THEME_SUNSET);
        assertEquals(R.style.Theme_MyPlyr_Sunset, store.getThemeResId());

        store.setAppTheme(SettingsStore.THEME_FOREST);
        assertEquals(R.style.Theme_MyPlyr_Forest, store.getThemeResId());

        store.setAppTheme(SettingsStore.THEME_DEFAULT);
        assertEquals(R.style.Theme_MyPlyr, store.getThemeResId());
        assertFalse(store.isLightTheme());

        store.setAppTheme(SettingsStore.THEME_LIGHT);
        assertEquals(R.style.Theme_MyPlyr_Light, store.getThemeResId());
        assertEquals(R.style.Theme_MyPlyr, store.getPlayerThemeResId());
        assertTrue(store.isLightTheme());
        assertEquals(R.string.theme_name_light, SettingsStore.themeNameRes(SettingsStore.THEME_LIGHT));
        assertTrue(java.util.Arrays.asList(SettingsStore.ALL_THEMES).contains(SettingsStore.THEME_LIGHT));
    }

    @Test
    public void settingsStoreNightModeAndSubtitleStylingClampAndFormat() {
        Context ctx = MockContextFactory.createMockContext();
        SettingsStore store = new SettingsStore(ctx);

        store.setNightModeEnabled(true);
        assertTrue(store.isNightModeEnabled());
        store.setNightModeEnabled(false);
        assertFalse(store.isNightModeEnabled());

        store.setSubTextSizeSp(5);
        assertEquals(12, store.getSubTextSizeSp());
        store.setSubTextSizeSp(99);
        assertEquals(36, store.getSubTextSizeSp());
        store.setSubTextSizeSp(23);
        assertEquals("كبير (23)", SettingsStore.formatSubSize(23));

        store.setSubTextColor(0xFFFFE066);
        assertEquals(0xFFFFE066, store.getSubTextColor());
        assertEquals("أصفر سينمائي", SettingsStore.formatSubColor(0xFFFFE066));

        store.setSubBgAlpha(-10);
        assertEquals(0, store.getSubBgAlpha());
        assertEquals("بدون خلفية", SettingsStore.formatSubBgAlpha(0));
        store.setSubBgAlpha(999);
        assertEquals(255, store.getSubBgAlpha());
    }

    @Test
    public void authResultParsesActiveConnectionsAndMaxConnectionsSafely() throws Exception {
        JSONObject userInfo = new JSONObject()
                .put("status", "Active")
                .put("exp_date", "1800000000")
                .put("active_cons", "2")
                .put("max_connections", 5);
        JSONObject root = new JSONObject().put("user_info", userInfo);

        IptvApiClient.AuthResult result = new IptvApiClient.AuthResult("https://demo.tv", root);
        assertEquals("Active", result.status);
        assertEquals(1800000000L, result.expDateEpochSec);
        assertEquals(2, result.activeCons);
        assertEquals(5, result.maxConnections);

        JSONObject messy = new JSONObject()
                .put("active_cons", JSONObject.NULL)
                .put("max_connections", "null")
                .put("bad", "abc");
        assertEquals(0, IptvApiClient.parseIntSafe(messy, "active_cons", 0));
        assertEquals(0, IptvApiClient.parseIntSafe(messy, "max_connections", 0));
        assertEquals(7, IptvApiClient.parseIntSafe(messy, "bad", 7));
        assertEquals(3, IptvApiClient.parseIntSafe(null, "max_connections", 3));
    }

    @Test
    public void iptvStoreExpiryAndConnectionsTelemetryFormattingAndPersistence() {
        long nowMs = 1_780_000_000_000L;
        long nowSec = nowMs / 1000L;

        // Expired by status or timestamp
        assertTrue(IptvStore.isSubscriptionExpired(nowSec + 86400, "Expired", nowMs));
        assertTrue(IptvStore.isSubscriptionExpired(nowSec - 10, "Active", nowMs));
        assertEquals("منتهي الصلاحية", IptvStore.formatExpiryBadge(nowSec - 10, "Active", nowMs));

        // Expiring within hours
        assertFalse(IptvStore.isSubscriptionExpired(nowSec + 7200, "Active", nowMs));
        assertTrue(IptvStore.isSubscriptionExpiringSoon(nowSec + 7200, nowMs));
        assertEquals("ينتهي خلال 2 س", IptvStore.formatExpiryBadge(nowSec + 7200, "Active", nowMs));

        // Expiring in 5 days (within 7-day warning window)
        assertTrue(IptvStore.isSubscriptionExpiringSoon(nowSec + (5L * 86400L), nowMs));
        assertEquals("متبقي 5 يوم", IptvStore.formatExpiryBadge(nowSec + (5L * 86400L), "Active", nowMs));

        // Far future (> 7 days)
        assertFalse(IptvStore.isSubscriptionExpiringSoon(nowSec + (30L * 86400L), nowMs));
        assertEquals("متبقي 30 يوم", IptvStore.formatExpiryBadge(nowSec + (30L * 86400L), "Active", nowMs));

        // Unlimited exp_date = 0
        assertEquals("نشط • غير محدود", IptvStore.formatExpiryBadge(0L, "Active", nowMs));
        assertEquals("", IptvStore.formatExpiryBadge(0L, "", nowMs));

        // Connections badge
        assertEquals("", IptvStore.formatConnectionsBadge(1, 0));
        assertEquals("1 / 3 أجهزة", IptvStore.formatConnectionsBadge(1, 3));
        assertEquals("0 / 2 أجهزة", IptvStore.formatConnectionsBadge(-4, 2));

        // Persist metadata in IptvStore
        Context ctx = MockContextFactory.createMockContext();
        IptvStore store = new IptvStore(ctx);
        long id = store.addXtream("Telemetry Sub", "http://panel.example.com", "u", "p");
        store.updateSubscriptionMeta(id, "Active", nowSec + 100_000L, 1, 2);
        JSONObject saved = store.get(id);
        assertNotNull(saved);
        assertEquals("Active", saved.optString("sub_status"));
        assertEquals(nowSec + 100_000L, saved.optLong("exp_date"));
        assertEquals(1, saved.optInt("active_cons"));
        assertEquals(2, saved.optInt("max_connections"));
        assertTrue(saved.optLong("last_auth_ms") > 0L);
    }

    @Test
    public void cacheStatsHelperFormatsComputesAndClearsTempOnly() throws Exception {
        assertEquals("0 MB", CacheStatsHelper.formatBytes(0L));
        assertEquals("512 KB", CacheStatsHelper.formatBytes(512L * 1024L));
        assertEquals("2.5 MB", CacheStatsHelper.formatBytes((long) (2.5 * 1024 * 1024)));
        assertEquals("1.50 GB", CacheStatsHelper.formatBytes((long) (1.5 * 1024 * 1024 * 1024)));

        assertEquals("0 د", CacheStatsHelper.formatWatchTime(0L));
        assertEquals("أقل من دقيقة", CacheStatsHelper.formatWatchTime(15_000L));
        assertEquals("45 د", CacheStatsHelper.formatWatchTime(45 * 60_000L));
        assertEquals("2 س", CacheStatsHelper.formatWatchTime(120 * 60_000L));
        assertEquals("2 س 15 د", CacheStatsHelper.formatWatchTime(135 * 60_000L));

        File tempRoot = Files.createTempDirectory("myplyr_cache_test").toFile();
        tempRoot.deleteOnExit();
        File testSub = new File(tempRoot, "sub");
        assertTrue(testSub.mkdirs());
        writeDummy(new File(testSub, "a.img"), 4096);
        assertEquals(4096L, CacheStatsHelper.dirBytes(testSub));

        Context ctx = MockContextFactory.createMockContext();
        File cacheDir = ctx.getApplicationContext().getCacheDir();
        File filesDir = ctx.getApplicationContext().getFilesDir();
        File imgDir = new File(cacheDir, "imgcache");
        File subsDir = new File(cacheDir, "subs");
        File subsAiDir = new File(cacheDir, "subs_ai");
        File backupDir = new File(filesDir, "backups");
        assertTrue((imgDir.exists() || imgDir.mkdirs())
                && (subsDir.exists() || subsDir.mkdirs())
                && (subsAiDir.exists() || subsAiDir.mkdirs())
                && (backupDir.exists() || backupDir.mkdirs()));

        File imgFile = new File(imgDir, "poster_test.img");
        File subFile = new File(subsDir, "movie_test.srt");
        File aiFile = new File(subsAiDir, "movie_ai.srt");
        File backupFile = new File(backupDir, "keep_backup.json");
        writeDummy(imgFile, 4096);
        writeDummy(subFile, 2048);
        writeDummy(aiFile, 1024);
        writeDummy(backupFile, 512);

        CacheStatsHelper.StatsSnapshot before = CacheStatsHelper.computeStats(ctx);
        assertNotNull(before);
        assertTrue(before.cleanableBytes() >= 7168L);

        long freed = CacheStatsHelper.clearTempCaches(ctx);
        assertTrue(freed >= 7168L);
        assertFalse(subFile.exists());
        assertFalse(aiFile.exists());
        assertTrue(backupFile.exists());
    }

    @Test
    public void nightModeFallbackBandsAreDefensiveCopyAndVocalFocused() {
        int[] copy1 = NightModeAudioHelper.fallbackNightBandsMb();
        assertEquals(5, copy1.length);
        // Sub-bass reduced, speech bands boosted
        assertTrue(copy1[0] < 0);
        assertTrue(copy1[2] > 0);
        assertTrue(copy1[3] > 0);

        copy1[2] = -9999;
        int[] copy2 = NightModeAudioHelper.fallbackNightBandsMb();
        assertTrue(copy2[2] > 0);

        NightModeAudioHelper helper = new NightModeAudioHelper();
        assertFalse(helper.apply(0, true));
        assertFalse(helper.apply(1, false));
        helper.release();
    }

    @Test
    public void iptvStorePreservesExpiryWhenMarkedExpired() {
        Context ctx = MockContextFactory.createMockContext();
        IptvStore store = new IptvStore(ctx);
        long expSec = 1_750_000_000L;
        long id = store.addXtream("Preserved Sub", "http://panel.example.com", "u", "p");
        store.updateSubscriptionMeta(id, "Active", expSec, 1, 2);

        JSONObject sub = store.get(id);
        assertNotNull(sub);
        long existingExp = sub.optLong("exp_date", 0L);
        store.updateSubscriptionMeta(id, "Expired", existingExp, 0, 0);

        JSONObject updated = store.get(id);
        assertNotNull(updated);
        assertEquals("Expired", updated.optString("sub_status"));
        assertEquals(expSec, updated.optLong("exp_date"));
    }

    private static void writeDummy(File file, int bytes) throws Exception {
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(new byte[bytes]);
        }
    }
}
