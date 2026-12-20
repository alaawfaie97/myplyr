package com.myplyr.mobile.e2e.harness;

import android.content.SharedPreferences;
import java.util.*;

/**
 * In-memory SharedPreferences implementation for deterministic host-side unit testing.
 */
public class InMemorySharedPreferences implements SharedPreferences {
    private final Map<String, Object> map = new HashMap<>();

    @Override
    public Map<String, ?> getAll() {
        return new HashMap<>(map);
    }

    @Override
    public String getString(String key, String defValue) {
        Object val = map.get(key);
        return (val instanceof String) ? (String) val : defValue;
    }

    @Override
    public Set<String> getStringSet(String key, Set<String> defValues) {
        Object val = map.get(key);
        return (val instanceof Set) ? (Set<String>) val : defValues;
    }

    @Override
    public int getInt(String key, int defValue) {
        Object val = map.get(key);
        return (val instanceof Number) ? ((Number) val).intValue() : defValue;
    }

    @Override
    public long getLong(String key, long defValue) {
        Object val = map.get(key);
        return (val instanceof Number) ? ((Number) val).longValue() : defValue;
    }

    @Override
    public float getFloat(String key, float defValue) {
        Object val = map.get(key);
        return (val instanceof Number) ? ((Number) val).floatValue() : defValue;
    }

    @Override
    public boolean getBoolean(String key, boolean defValue) {
        Object val = map.get(key);
        return (val instanceof Boolean) ? (Boolean) val : defValue;
    }

    @Override
    public boolean contains(String key) {
        return map.containsKey(key);
    }

    @Override
    public Editor edit() {
        return new InMemoryEditor();
    }

    @Override
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}

    @Override
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}

    public class InMemoryEditor implements Editor {
        private final Map<String, Object> temp = new HashMap<>();
        private boolean clear = false;

        @Override
        public Editor putString(String key, String value) {
            temp.put(key, value);
            return this;
        }

        @Override
        public Editor putStringSet(String key, Set<String> values) {
            temp.put(key, values != null ? new HashSet<>(values) : null);
            return this;
        }

        @Override
        public Editor putInt(String key, int value) {
            temp.put(key, value);
            return this;
        }

        @Override
        public Editor putLong(String key, long value) {
            temp.put(key, value);
            return this;
        }

        @Override
        public Editor putFloat(String key, float value) {
            temp.put(key, value);
            return this;
        }

        @Override
        public Editor putBoolean(String key, boolean value) {
            temp.put(key, value);
            return this;
        }

        @Override
        public Editor remove(String key) {
            temp.put(key, this); // marker
            return this;
        }

        @Override
        public Editor clear() {
            clear = true;
            return this;
        }

        @Override
        public boolean commit() {
            apply();
            return true;
        }

        @Override
        public void apply() {
            if (clear) map.clear();
            for (Map.Entry<String, Object> e : temp.entrySet()) {
                if (e.getValue() == this) {
                    map.remove(e.getKey());
                } else {
                    map.put(e.getKey(), e.getValue());
                }
            }
        }
    }
}
