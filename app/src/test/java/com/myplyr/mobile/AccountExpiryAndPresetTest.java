package com.myplyr.mobile;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/**
 * Unit tests for Xtream account expiry detection (IptvApiClient.isUserInfoExpired)
 * and preset expired-account matching (IptvPreset).
 */
public class AccountExpiryAndPresetTest {

    @Test
    public void isUserInfoExpiredRejectsExpiredDisabledBannedEvenWhenAuthIsOne() throws Exception {
        long nowMs = 1_780_000_000_000L; // ~2026
        long futureSec = (nowMs / 1000L) + 86_400L;
        long pastSec = (nowMs / 1000L) - 60L;

        // Bug fix: auth=1 + status="Expired" must be treated as expired
        JSONObject expiredWithAuth1 = new JSONObject()
                .put("auth", 1)
                .put("status", "Expired")
                .put("exp_date", String.valueOf(futureSec));
        assertTrue(IptvApiClient.isUserInfoExpired(expiredWithAuth1, nowMs));

        // Disabled & Banned (case-insensitive)
        assertTrue(IptvApiClient.isUserInfoExpired(
                new JSONObject().put("auth", 1).put("status", "disabled"), nowMs));
        assertTrue(IptvApiClient.isUserInfoExpired(
                new JSONObject().put("auth", 1).put("status", "BANNED"), nowMs));

        // auth=0 even with status="Active"
        assertTrue(IptvApiClient.isUserInfoExpired(
                new JSONObject().put("auth", 0).put("status", "Active"), nowMs));

        // exp_date in the past with status="Active" & auth=1
        assertTrue(IptvApiClient.isUserInfoExpired(
                new JSONObject().put("auth", 1).put("status", "Active").put("exp_date", String.valueOf(pastSec)),
                nowMs));
    }

    @Test
    public void isUserInfoExpiredAcceptsActiveAccountsWithFutureOrNullExpDate() throws Exception {
        long nowMs = 1_780_000_000_000L;
        long futureSec = (nowMs / 1000L) + 86_400L;

        JSONObject activeFuture = new JSONObject()
                .put("auth", 1)
                .put("status", "Active")
                .put("exp_date", String.valueOf(futureSec));
        assertFalse(IptvApiClient.isUserInfoExpired(activeFuture, nowMs));
        assertEquals(futureSec, IptvApiClient.parseExpDateEpochSec(activeFuture));

        JSONObject activeUnlimited = new JSONObject()
                .put("auth", 1)
                .put("status", "Active")
                .put("exp_date", JSONObject.NULL);
        assertFalse(IptvApiClient.isUserInfoExpired(activeUnlimited, nowMs));
        assertEquals(0L, IptvApiClient.parseExpDateEpochSec(activeUnlimited));

        assertFalse(IptvApiClient.isUserInfoExpired(null, nowMs));
    }

    @Test
    public void isAuthOrExpiredErrorDistinguishesAuthFailuresFromNetworkErrors() {
        assertTrue(IptvApiClient.isAuthOrExpiredError(IptvApiClient.ERROR_AUTH_OR_EXPIRED));
        assertTrue(IptvApiClient.isAuthOrExpiredError("بيانات الاشتراك غير صحيحة"));
        assertTrue(IptvApiClient.isAuthOrExpiredError("انتهت صلاحية الاشتراك (منتهية الصلاحية)"));
        assertFalse(IptvApiClient.isAuthOrExpiredError("HTTP 401 Unauthorized"));
        assertFalse(IptvApiClient.isAuthOrExpiredError("java.net.SocketTimeoutException: timeout"));
        assertFalse(IptvApiClient.isAuthOrExpiredError(null));
    }

    @Test
    public void presetFindMatchingSubscriptionIdsKeepsOnlyRemovedAccounts() throws Exception {
        JSONObject providerA = new JSONObject()
                .put("id", 10L)
                .put("name", "provider-a")
                .put("server", "http://provider-a.example.com/")
                .put("username", "USERA1234");
        JSONObject providerB = new JSONObject()
                .put("id", 20L)
                .put("name", "provider-b")
                .put("server", "http://provider-b.example.com")
                .put("username", "USERB5678");

        JSONArray removed = new JSONArray().put(
                new JSONObject()
                        .put("server", "http://provider-a.example.com")
                        .put("username", "USERA1234"));

        List<Long> matched = IptvPreset.findMatchingSubscriptionIds(
                Arrays.asList(providerA, providerB), removed);
        assertEquals(1, matched.size());
        assertEquals(Long.valueOf(10L), matched.get(0));

        assertTrue(IptvPreset.matchesPresetAccount(providerA, "http://provider-a.example.com", "usera1234"));
        assertFalse(IptvPreset.matchesPresetAccount(providerB, "http://provider-a.example.com", "USERA1234"));
    }
}
