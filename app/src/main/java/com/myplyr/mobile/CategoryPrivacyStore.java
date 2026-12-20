package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

/**
 * Feature 11: Hide / PIN Protect Categories Store (v7.17.0).
 * Handles category locking and hiding behind Master PIN with an in-memory sliding session unlock lifecycle.
 */
public class CategoryPrivacyStore {

    public static final String PREF_NAME = "myplyr_category_privacy";
    public static final String DEFAULT_PIN = "9630";
    public static final long DEFAULT_SESSION_TIMEOUT_MS = 15 * 60 * 1000L; // 15 minutes

    private static final String KEY_PIN = "pin";
    private static final String KEY_LOCKED = "locked_categories";
    private static final String KEY_HIDDEN = "hidden_categories";

    // In-memory sliding session state (shared across app runtime)
    private static volatile boolean sSessionUnlocked = false;
    private static volatile long sSessionUnlockTimestamp = 0L;
    private static volatile boolean sShowHidden = false;

    // Instance state (supports pure unit test in-memory mode or Context-backed persistence)
    private final Context mContext;
    private String mInMemoryPin = DEFAULT_PIN;
    private final Set<String> mInMemoryLocked = new HashSet<>();
    private final Set<String> mInMemoryHidden = new HashSet<>();

    private static volatile CategoryPrivacyStore sInstance;

    public static CategoryPrivacyStore getInstance(@Nullable Context context) {
        if (sInstance == null) {
            synchronized (CategoryPrivacyStore.class) {
                if (sInstance == null) {
                    sInstance = new CategoryPrivacyStore(context != null ? context.getApplicationContext() : null);
                }
            }
        }
        return sInstance;
    }

    public CategoryPrivacyStore() {
        this(null);
    }

    public CategoryPrivacyStore(@Nullable Context context) {
        this.mContext = context;
        if (mContext != null) {
            SharedPreferences sp = getPrefs();
            if (sp != null) {
                mInMemoryPin = sp.getString(KEY_PIN, null);
                if (mInMemoryPin == null || mInMemoryPin.isEmpty()) {
                    try {
                        mInMemoryPin = AdultGate.pin(context);
                    } catch (Throwable ignored) {
                        mInMemoryPin = DEFAULT_PIN;
                    }
                }
                Set<String> locked = sp.getStringSet(KEY_LOCKED, null);
                if (locked != null) {
                    mInMemoryLocked.addAll(locked);
                }
                Set<String> hidden = sp.getStringSet(KEY_HIDDEN, null);
                if (hidden != null) {
                    mInMemoryHidden.addAll(hidden);
                }
            }
        }
    }

    private SharedPreferences getPrefs() {
        if (mContext != null) {
            try {
                return mContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            } catch (Throwable ignored) {}
        }
        try {
            Context app = App.getAppContext();
            if (app != null) {
                return app.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static String makeKey(String subId, String catId) {
        return (subId != null ? subId : "") + ":" + (catId != null ? catId : "");
    }

    // ------------------------------------------------------------- PIN Management

    public synchronized void setPin(String newPin) {
        if (newPin == null || newPin.trim().length() < 3 || newPin.trim().length() > 8) {
            throw new IllegalArgumentException("PIN must be 3-8 characters");
        }
        mInMemoryPin = newPin.trim();
        SharedPreferences sp = getPrefs();
        if (sp != null) {
            sp.edit().putString(KEY_PIN, mInMemoryPin).apply();
        }
        if (mContext != null) {
            try {
                AdultGate.setPin(mContext, mInMemoryPin);
            } catch (Throwable ignored) {}
        }
    }

    public synchronized String getPin() {
        if (mInMemoryPin == null || mInMemoryPin.isEmpty()) {
            if (mContext != null) {
                try {
                    return AdultGate.pin(mContext);
                } catch (Throwable ignored) {}
            }
            return DEFAULT_PIN;
        }
        return mInMemoryPin;
    }

    public synchronized boolean checkPin(String input) {
        return input != null && input.trim().equals(getPin());
    }

    // ------------------------------------------------------------- Session Lifecycle

    public synchronized boolean unlockSession(String inputPin) {
        if (checkPin(inputPin)) {
            sSessionUnlocked = true;
            sSessionUnlockTimestamp = System.currentTimeMillis();
            return true;
        }
        return false;
    }

    public synchronized void lockSession() {
        sSessionUnlocked = false;
        sSessionUnlockTimestamp = 0L;
        sShowHidden = false;
    }

    public synchronized boolean isSessionUnlocked() {
        if (!sSessionUnlocked) return false;
        long elapsed = System.currentTimeMillis() - sSessionUnlockTimestamp;
        if (elapsed > DEFAULT_SESSION_TIMEOUT_MS) {
            sSessionUnlocked = false;
            sSessionUnlockTimestamp = 0L;
            sShowHidden = false;
            return false;
        }
        return true;
    }

    public synchronized void refreshSessionActivity() {
        if (sSessionUnlocked) {
            sSessionUnlockTimestamp = System.currentTimeMillis();
        }
    }

    public synchronized boolean isShowHiddenEnabled() {
        return isSessionUnlocked() && sShowHidden;
    }

    public synchronized void setShowHiddenEnabled(boolean show) {
        sShowHidden = show;
    }

    // ------------------------------------------------------------- Category Locking

    public synchronized void lockCategory(String subId, String catId) {
        if (catId == null) return;
        mInMemoryLocked.add(makeKey(subId, catId));
        persistLocked();
    }

    public synchronized void unlockCategoryPermanently(String subId, String catId) {
        if (catId == null) return;
        mInMemoryLocked.remove(makeKey(subId, catId));
        persistLocked();
    }

    public synchronized boolean isLocked(String subId, String catId) {
        if (catId == null) return false;
        return mInMemoryLocked.contains(makeKey(subId, catId));
    }

    public synchronized boolean isAccessible(String subId, String catId) {
        if (!isLocked(subId, catId)) return true;
        return isSessionUnlocked();
    }

    // ------------------------------------------------------------- Category Hiding

    public synchronized void hideCategory(String subId, String catId) {
        if (catId == null) return;
        mInMemoryHidden.add(makeKey(subId, catId));
        persistHidden();
    }

    public synchronized void unhideCategory(String subId, String catId) {
        if (catId == null) return;
        mInMemoryHidden.remove(makeKey(subId, catId));
        persistHidden();
    }

    public synchronized boolean isHidden(String subId, String catId) {
        if (catId == null) return false;
        return mInMemoryHidden.contains(makeKey(subId, catId));
    }

    public synchronized boolean shouldDisplayCategory(String subId, String catId) {
        if (!isHidden(subId, catId)) return true;
        return isShowHiddenEnabled();
    }

    // ------------------------------------------------------------- Long subId Overloads

    public synchronized void lockCategory(long subId, String catId) {
        lockCategory(String.valueOf(subId), catId);
    }

    public synchronized void unlockCategoryPermanently(long subId, String catId) {
        unlockCategoryPermanently(String.valueOf(subId), catId);
    }

    public synchronized boolean isLocked(long subId, String catId) {
        return isLocked(String.valueOf(subId), catId);
    }

    public synchronized boolean isAccessible(long subId, String catId) {
        return isAccessible(String.valueOf(subId), catId);
    }

    public synchronized void hideCategory(long subId, String catId) {
        hideCategory(String.valueOf(subId), catId);
    }

    public synchronized void unhideCategory(long subId, String catId) {
        unhideCategory(String.valueOf(subId), catId);
    }

    public synchronized boolean isHidden(long subId, String catId) {
        return isHidden(String.valueOf(subId), catId);
    }

    public synchronized boolean shouldDisplayCategory(long subId, String catId) {
        return shouldDisplayCategory(String.valueOf(subId), catId);
    }

    // ------------------------------------------------------------- Persistence Helpers

    private void persistLocked() {
        SharedPreferences sp = getPrefs();
        if (sp != null) {
            sp.edit().putStringSet(KEY_LOCKED, new HashSet<>(mInMemoryLocked)).apply();
        }
    }

    private void persistHidden() {
        SharedPreferences sp = getPrefs();
        if (sp != null) {
            sp.edit().putStringSet(KEY_HIDDEN, new HashSet<>(mInMemoryHidden)).apply();
        }
    }

    // ------------------------------------------------------------- Backup & Restore JSON

    public synchronized JSONObject exportPrivacyConfigJson() throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("pin", getPin());
        JSONArray lockedArr = new JSONArray();
        for (String k : mInMemoryLocked) {
            lockedArr.put(k);
        }
        obj.put("locked", lockedArr);
        JSONArray hiddenArr = new JSONArray();
        for (String k : mInMemoryHidden) {
            hiddenArr.put(k);
        }
        obj.put("hidden", hiddenArr);
        return obj;
    }

    public synchronized void importPrivacyConfigJson(JSONObject obj, boolean merge) throws JSONException {
        if (obj == null) return;
        if (obj.has("pin")) {
            String p = obj.getString("pin");
            if (p != null && p.trim().length() >= 3 && p.trim().length() <= 8) {
                setPin(p.trim());
            }
        }
        if (obj.has("locked")) {
            JSONArray arr = obj.getJSONArray("locked");
            if (!merge) {
                mInMemoryLocked.clear();
            }
            for (int i = 0; i < arr.length(); i++) {
                mInMemoryLocked.add(arr.getString(i));
            }
            persistLocked();
        }
        if (obj.has("hidden")) {
            JSONArray arr = obj.getJSONArray("hidden");
            if (!merge) {
                mInMemoryHidden.clear();
            }
            for (int i = 0; i < arr.length(); i++) {
                mInMemoryHidden.add(arr.getString(i));
            }
            persistHidden();
        }
    }

    // ------------------------------------------------------------- Static Convenience

    public static boolean isLocked(Context ctx, String subId, String catId) {
        return getInstance(ctx).isLocked(subId, catId);
    }

    public static boolean isHidden(Context ctx, String subId, String catId) {
        return getInstance(ctx).isHidden(subId, catId);
    }

    public static boolean isAccessible(Context ctx, String subId, String catId) {
        return getInstance(ctx).isAccessible(subId, catId);
    }

    public static boolean isLocked(Context ctx, long subId, String catId) {
        return getInstance(ctx).isLocked(subId, catId);
    }

    public static boolean isHidden(Context ctx, long subId, String catId) {
        return getInstance(ctx).isHidden(subId, catId);
    }

    public static boolean isAccessible(Context ctx, long subId, String catId) {
        return getInstance(ctx).isAccessible(subId, catId);
    }

    /** For testing isolation cleanup */
    public synchronized void clearInMemory() {
        mInMemoryLocked.clear();
        mInMemoryHidden.clear();
        mInMemoryPin = DEFAULT_PIN;
        lockSession();
    }
}
