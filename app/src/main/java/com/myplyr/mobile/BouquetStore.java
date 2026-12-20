package com.myplyr.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Storage manager for Feature 10: Custom Bouquets.
 * Zero SQLite/Room dependency: backed by SharedPreferences "myplyr_bouquets" with in-memory fallback.
 */
public class BouquetStore {

    public static final String PREFS_NAME = "myplyr_bouquets";
    private static final String KEY_PREFIX = "bouquets_sub_";
    private static final String KEY_ALL_BOUQUETS = "bouquets";

    // In-memory fallback for unit test harness / headless context
    private static final Map<String, List<CustomBouquet>> inMemoryFallback = new HashMap<>();

    public static class CustomBouquet {
        public String id;
        public String subId;
        public String name;
        public List<String> channelIds = new ArrayList<>();
        public int displayOrder = 0;

        public CustomBouquet(String id, String subId, String name) {
            this.id = id != null ? id : UUID.randomUUID().toString();
            this.subId = subId != null ? subId : "";
            this.name = name;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("subId", subId);
            obj.put("name", name);
            obj.put("displayOrder", displayOrder);
            JSONArray arr = new JSONArray();
            for (String cid : channelIds) {
                arr.put(cid);
            }
            obj.put("channels", arr);
            return obj;
        }

        public static CustomBouquet fromJson(JSONObject obj) throws JSONException {
            CustomBouquet b = new CustomBouquet(
                    obj.getString("id"),
                    obj.optString("subId", ""),
                    obj.getString("name")
            );
            b.displayOrder = obj.optInt("displayOrder", 0);
            JSONArray arr = obj.optJSONArray("channels");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    b.channelIds.add(arr.getString(i));
                }
            }
            return b;
        }
    }

    // --- Core API Methods ---

    public static synchronized CustomBouquet createBouquet(Context context, String subId, String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Bouquet name cannot be blank");
        }
        String cleanSubId = normSubId(subId);
        List<CustomBouquet> list = getBouquets(context, cleanSubId);
        CustomBouquet b = new CustomBouquet(UUID.randomUUID().toString(), cleanSubId, name.trim());
        b.displayOrder = list.size();
        list.add(b);
        saveBouquets(context, cleanSubId, list);
        return b;
    }

    public static synchronized List<CustomBouquet> getBouquets(Context context, String subId) {
        String cleanSubId = normSubId(subId);
        SharedPreferences sp = getPrefs(context);
        if (sp == null) {
            List<CustomBouquet> mem = inMemoryFallback.get(cleanSubId);
            if (mem == null) return new ArrayList<>();
            List<CustomBouquet> copy = new ArrayList<>(mem);
            Collections.sort(copy, (a, b) -> Integer.compare(a.displayOrder, b.displayOrder));
            return copy;
        }
        String raw = sp.getString(KEY_PREFIX + cleanSubId, "[]");
        List<CustomBouquet> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                list.add(CustomBouquet.fromJson(arr.getJSONObject(i)));
            }
        } catch (JSONException ignored) {}
        Collections.sort(list, (a, b) -> Integer.compare(a.displayOrder, b.displayOrder));
        return list;
    }

    public static synchronized CustomBouquet getBouquet(Context context, String subId, String bouquetId) {
        if (bouquetId == null) return null;
        for (CustomBouquet b : getBouquets(context, subId)) {
            if (bouquetId.equals(b.id)) return b;
        }
        return null;
    }

    public static synchronized boolean deleteBouquet(Context context, String subId, String bouquetId) {
        if (bouquetId == null) return false;
        String cleanSubId = normSubId(subId);
        List<CustomBouquet> list = getBouquets(context, cleanSubId);
        boolean removed = list.removeIf(b -> b.id.equals(bouquetId));
        if (removed) {
            for (int i = 0; i < list.size(); i++) {
                list.get(i).displayOrder = i;
            }
            saveBouquets(context, cleanSubId, list);
        }
        return removed;
    }

    public static synchronized boolean renameBouquet(Context context, String subId, String bouquetId, String newName) {
        if (newName == null || newName.trim().isEmpty()) {
            throw new IllegalArgumentException("Bouquet name cannot be blank");
        }
        if (bouquetId == null) return false;
        String cleanSubId = normSubId(subId);
        List<CustomBouquet> list = getBouquets(context, cleanSubId);
        for (CustomBouquet b : list) {
            if (b.id.equals(bouquetId)) {
                b.name = newName.trim();
                saveBouquets(context, cleanSubId, list);
                return true;
            }
        }
        return false;
    }

    public static synchronized boolean addChannelToBouquet(Context context, String subId, String bouquetId, String channelId) {
        if (channelId == null || channelId.trim().isEmpty() || bouquetId == null) return false;
        String cleanSubId = normSubId(subId);
        List<CustomBouquet> list = getBouquets(context, cleanSubId);
        for (CustomBouquet b : list) {
            if (b.id.equals(bouquetId)) {
                String cleanChannelId = channelId.trim();
                if (!b.channelIds.contains(cleanChannelId)) {
                    b.channelIds.add(cleanChannelId);
                    saveBouquets(context, cleanSubId, list);
                    return true;
                }
                return false; // Duplicate rejected
            }
        }
        return false;
    }

    public static synchronized boolean removeChannelFromBouquet(Context context, String subId, String bouquetId, String channelId) {
        if (channelId == null || bouquetId == null) return false;
        String cleanSubId = normSubId(subId);
        List<CustomBouquet> list = getBouquets(context, cleanSubId);
        for (CustomBouquet b : list) {
            if (b.id.equals(bouquetId)) {
                boolean removed = b.channelIds.remove(channelId.trim());
                if (removed) {
                    saveBouquets(context, cleanSubId, list);
                }
                return removed;
            }
        }
        return false;
    }

    public static synchronized boolean reorderChannels(Context context, String subId, String bouquetId, int fromIndex, int toIndex) {
        if (bouquetId == null) return false;
        String cleanSubId = normSubId(subId);
        List<CustomBouquet> list = getBouquets(context, cleanSubId);
        for (CustomBouquet b : list) {
            if (b.id.equals(bouquetId)) {
                if (fromIndex < 0 || toIndex < 0 || fromIndex >= b.channelIds.size() || toIndex >= b.channelIds.size()) {
                    return false;
                }
                String item = b.channelIds.remove(fromIndex);
                b.channelIds.add(toIndex, item);
                saveBouquets(context, cleanSubId, list);
                return true;
            }
        }
        return false;
    }

    public static synchronized boolean reorderBouquets(Context context, String subId, List<String> bouquetIds) {
        if (bouquetIds == null) return false;
        String cleanSubId = normSubId(subId);
        List<CustomBouquet> list = getBouquets(context, cleanSubId);
        Map<String, CustomBouquet> map = new HashMap<>();
        for (CustomBouquet b : list) {
            map.put(b.id, b);
        }
        List<CustomBouquet> reordered = new ArrayList<>();
        for (int i = 0; i < bouquetIds.size(); i++) {
            CustomBouquet b = map.remove(bouquetIds.get(i));
            if (b != null) {
                b.displayOrder = i;
                reordered.add(b);
            }
        }
        for (CustomBouquet remaining : map.values()) {
            remaining.displayOrder = reordered.size();
            reordered.add(remaining);
        }
        saveBouquets(context, cleanSubId, reordered);
        return true;
    }

    // --- Overloaded convenience without Context ---
    public static CustomBouquet createBouquet(String subId, String name) {
        return createBouquet(null, subId, name);
    }
    public static List<CustomBouquet> getBouquets(String subId) {
        return getBouquets(null, subId);
    }
    public static CustomBouquet getBouquet(String subId, String bouquetId) {
        return getBouquet(null, subId, bouquetId);
    }
    public static boolean deleteBouquet(String subId, String bouquetId) {
        return deleteBouquet(null, subId, bouquetId);
    }
    public static boolean renameBouquet(String subId, String bouquetId, String newName) {
        return renameBouquet(null, subId, bouquetId, newName);
    }
    public static boolean addChannelToBouquet(String subId, String bouquetId, String channelId) {
        return addChannelToBouquet(null, subId, bouquetId, channelId);
    }
    public static boolean removeChannelFromBouquet(String subId, String bouquetId, String channelId) {
        return removeChannelFromBouquet(null, subId, bouquetId, channelId);
    }
    public static boolean reorderChannels(String subId, String bouquetId, int fromIndex, int toIndex) {
        return reorderChannels(null, subId, bouquetId, fromIndex, toIndex);
    }

    // --- Long subId Overloads ---
    public static CustomBouquet createBouquet(Context context, long subId, String name) {
        return createBouquet(context, String.valueOf(subId), name);
    }
    public static List<CustomBouquet> getBouquets(Context context, long subId) {
        return getBouquets(context, String.valueOf(subId));
    }
    public static CustomBouquet getBouquet(Context context, long subId, String bouquetId) {
        return getBouquet(context, String.valueOf(subId), bouquetId);
    }
    public static boolean deleteBouquet(Context context, long subId, String bouquetId) {
        return deleteBouquet(context, String.valueOf(subId), bouquetId);
    }
    public static boolean renameBouquet(Context context, long subId, String bouquetId, String newName) {
        return renameBouquet(context, String.valueOf(subId), bouquetId, newName);
    }
    public static boolean addChannelToBouquet(Context context, long subId, String bouquetId, String channelId) {
        return addChannelToBouquet(context, String.valueOf(subId), bouquetId, channelId);
    }
    public static boolean removeChannelFromBouquet(Context context, long subId, String bouquetId, String channelId) {
        return removeChannelFromBouquet(context, String.valueOf(subId), bouquetId, channelId);
    }
    public static boolean reorderChannels(Context context, long subId, String bouquetId, int fromIndex, int toIndex) {
        return reorderChannels(context, String.valueOf(subId), bouquetId, fromIndex, toIndex);
    }

    // --- Backup & Restore Integration (Format 2) ---

    public static synchronized JSONArray exportAllBouquetsJson(Context context) throws JSONException {
        JSONArray all = new JSONArray();
        SharedPreferences sp = getPrefs(context);
        if (sp != null) {
            Map<String, ?> entries = sp.getAll();
            if (entries != null) {
                for (Map.Entry<String, ?> entry : entries.entrySet()) {
                    String key = entry.getKey();
                    if (key != null && key.startsWith(KEY_PREFIX) && entry.getValue() instanceof String) {
                        try {
                            JSONArray arr = new JSONArray((String) entry.getValue());
                            for (int i = 0; i < arr.length(); i++) {
                                all.put(arr.getJSONObject(i));
                            }
                        } catch (JSONException ignored) {}
                    }
                }
            }
        } else {
            for (List<CustomBouquet> list : inMemoryFallback.values()) {
                for (CustomBouquet b : list) {
                    all.put(b.toJson());
                }
            }
        }
        return all;
    }

    public static synchronized void importAllBouquetsJson(Context context, JSONArray array) throws JSONException {
        if (array == null) return;
        Map<String, List<CustomBouquet>> bySub = new HashMap<>();
        for (int i = 0; i < array.length(); i++) {
            CustomBouquet b = CustomBouquet.fromJson(array.getJSONObject(i));
            bySub.computeIfAbsent(b.subId, k -> new ArrayList<>()).add(b);
        }
        for (Map.Entry<String, List<CustomBouquet>> e : bySub.entrySet()) {
            saveBouquets(context, e.getKey(), e.getValue());
        }
    }

    // --- Helper Internals ---

    private static void saveBouquets(Context context, String subId, List<CustomBouquet> list) {
        SharedPreferences sp = getPrefs(context);
        if (sp != null) {
            JSONArray arr = new JSONArray();
            for (CustomBouquet b : list) {
                try {
                    arr.put(b.toJson());
                } catch (JSONException ignored) {}
            }
            sp.edit().putString(KEY_PREFIX + subId, arr.toString()).apply();
        } else {
            inMemoryFallback.put(subId, new ArrayList<>(list));
        }
    }

    private static String normSubId(String subId) {
        return (subId == null || subId.trim().isEmpty()) ? "default" : subId.trim();
    }

    private static SharedPreferences getPrefs(Context context) {
        if (context != null) {
            try {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            } catch (Throwable ignored) {}
        }
        try {
            Context app = App.getAppContext();
            if (app != null) {
                return app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** For testing isolation cleanup */
    public static synchronized void clearInMemory() {
        inMemoryFallback.clear();
    }
}
