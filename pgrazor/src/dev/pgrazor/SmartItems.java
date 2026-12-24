package dev.pgrazor;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

/** AM profile. Shares are tenths of a percent. Negative values encode fixed caps. */
final class SmartItems {
    static final int[] IDS = {1,2,3,701,703,705,101,102,103,104,201,202};
    static final String[] NAMES = {"Poké Ball","Great Ball","Ultra Ball","Razz Berry","Nanab Berry",
        "Pinap Berry","Potion","Super Potion","Hyper Potion","Max Potion","Revive","Max Revive"};
    static final int KEEP = 1001;
    static final String[] PRESETS = {"Balanced","Catch focused","Raid focused","Rocket / Gym","Berry farming"};
    static final int[][] SHARES = {
        {350,100,200,20,10,70,10,20,40,60,50,70},
        {450,100,250,30,10,80,5,5,10,20,15,25},
        {150,50,200,20,10,70,10,20,70,150,80,170},
        {200,50,200,20,10,70,10,20,60,130,80,150},
        {250,100,150,100,50,200,10,10,20,40,30,40}
    };

    static final class ItemDef {
        final int id;
        final String name;
        final int group;
        ItemDef(int id, String name, int group) { this.id = id; this.name = name; this.group = group; }
    }

    static final int GROUP_BALLS = 0, GROUP_BERRIES = 1, GROUP_MEDICINE = 2,
        GROUP_EVOLUTION = 3, GROUP_TMS = 4, GROUP_RARE_CANDY = 5,
        GROUP_BOOSTS = 6, GROUP_OTHER = 7;
    static final String[] GROUP_NAMES = {
        "Poké Balls", "Berries", "Medicine", "Evolution items",
        "TMs", "Rare Candy & XL", "Boosts & Lures", "Other items"
    };
    static final ItemDef[] CATALOG = {
        new ItemDef(1, "Poké Ball", GROUP_BALLS),
        new ItemDef(2, "Great Ball", GROUP_BALLS),
        new ItemDef(3, "Ultra Ball", GROUP_BALLS),
        new ItemDef(701, "Razz Berry", GROUP_BERRIES),
        new ItemDef(703, "Nanab Berry", GROUP_BERRIES),
        new ItemDef(705, "Pinap Berry", GROUP_BERRIES),
        new ItemDef(706, "Golden Razz Berry", GROUP_BERRIES),
        new ItemDef(708, "Silver Pinap Berry", GROUP_BERRIES),
        new ItemDef(709, "Golden Nanab Berry", GROUP_BERRIES),
        new ItemDef(101, "Potion", GROUP_MEDICINE),
        new ItemDef(102, "Super Potion", GROUP_MEDICINE),
        new ItemDef(103, "Hyper Potion", GROUP_MEDICINE),
        new ItemDef(104, "Max Potion", GROUP_MEDICINE),
        new ItemDef(201, "Revive", GROUP_MEDICINE),
        new ItemDef(202, "Max Revive", GROUP_MEDICINE),
        new ItemDef(1101, "Sun Stone", GROUP_EVOLUTION),
        new ItemDef(1102, "King's Rock", GROUP_EVOLUTION),
        new ItemDef(1103, "Metal Coat", GROUP_EVOLUTION),
        new ItemDef(1104, "Dragon Scale", GROUP_EVOLUTION),
        new ItemDef(1105, "Up-Grade", GROUP_EVOLUTION),
        new ItemDef(1106, "Sinnoh Stone", GROUP_EVOLUTION),
        new ItemDef(1107, "Unova Stone", GROUP_EVOLUTION),
        new ItemDef(1201, "Fast TM", GROUP_TMS),
        new ItemDef(1202, "Charged TM", GROUP_TMS),
        new ItemDef(1203, "Elite Fast TM", GROUP_TMS),
        new ItemDef(1204, "Elite Charged TM", GROUP_TMS),
        new ItemDef(1301, "Rare Candy", GROUP_RARE_CANDY),
        new ItemDef(1302, "Rare Candy XL", GROUP_RARE_CANDY),
        new ItemDef(301, "Lucky Egg", GROUP_BOOSTS),
        new ItemDef(401, "Incense", GROUP_BOOSTS),
        new ItemDef(501, "Lure Module", GROUP_BOOSTS),
        new ItemDef(502, "Glacial Lure Module", GROUP_BOOSTS),
        new ItemDef(503, "Mossy Lure Module", GROUP_BOOSTS),
        new ItemDef(504, "Magnetic Lure Module", GROUP_BOOSTS),
        new ItemDef(505, "Rainy Lure Module", GROUP_BOOSTS),
        new ItemDef(506, "Golden Lure Module", GROUP_BOOSTS),
        new ItemDef(1404, "Star Piece", GROUP_BOOSTS),
        new ItemDef(707, "Poffin", GROUP_BOOSTS),
    };

    boolean enabled, smart = true;
    int target = 97, minimum = 30;
    int[] shares = SHARES[0].clone();
    final Map<Integer, Integer> extra = new LinkedHashMap<>();
    final int[] boostPercent = {30,30,30};
    final int[] boostMinimum = {10,10,10};
    final boolean[] linked = new boolean[3];

    static int coreIndex(int id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i] == id) return i;
        return -1;
    }

    int ruleFor(int id) {
        int core = coreIndex(id);
        if (core >= 0) return shares[core];
        Integer value = extra.get(id);
        return value == null ? KEEP : value;
    }

    void setRule(int id, int value) {
        int core = coreIndex(id);
        if (core >= 0) {
            shares[core] = value;
            return;
        }
        if (value == KEEP) extra.remove(id);
        else if (value < 0) extra.put(id, value);
    }

    int allocated() {
        int sum = 0;
        for (int value : shares) if (value >= 0 && value != KEEP) sum += value;
        return sum;
    }

    int free(int max) {
        return Math.min(max, Math.max(minimum, (max * (100 - target) + 99) / 100));
    }

    int boostReserve(int item, int capacity) {
        int percentage = (capacity * boostPercent[item] + 999) / 1000;
        return Math.min(100000, Math.max(percentage, boostMinimum[item]));
    }

    static final class Plan {
        int protectedCount, available, discard;
        final int[] caps = new int[IDS.length];
        final Map<Integer, Integer> extraCaps = new LinkedHashMap<>();
        String rules = "";

        int capFor(int id) {
            int core = coreIndex(id);
            if (core >= 0) return caps[core];
            Integer value = extraCaps.get(id);
            return value == null ? 0 : value;
        }
    }

    Plan plan(int max, int total, int[] counts) {
        return plan(max, total, counts, Collections.emptyMap());
    }

    Plan plan(int max, int total, int[] counts, Map<Integer, Integer> extraCounts) {
        if (max <= 0 || total < 0 || allocated() > 1000) return null;
        Plan result = new Plan();
        result.protectedCount = total;
        int fixed = 0;
        boolean hasFixed = false;
        for (int i = 0; i < shares.length; i++) {
            if (shares[i] == KEEP) continue;
            result.protectedCount -= counts[i];
            if (shares[i] < 0) { fixed += -shares[i] - 1; hasFixed = true; }
        }
        for (Map.Entry<Integer, Integer> entry : extra.entrySet()) {
            int value = entry.getValue();
            if (value == KEEP) continue;
            int count = extraCounts.getOrDefault(entry.getKey(), 0);
            result.protectedCount -= count;
            if (value < 0) { fixed += -value - 1; hasFixed = true; }
        }
        result.available = max - free(max) - result.protectedCount - fixed;
        if (result.protectedCount < 0) return null;
        boolean fixedOnly = result.available <= 0;
        if (fixedOnly) {
            if (!hasFixed) return null;
            result.available = 0;
        }
        StringBuilder rules = new StringBuilder();
        for (int i = 0; i < shares.length; i++) {
            int value = shares[i];
            if (value == KEEP || (fixedOnly && value >= 0)) continue;
            int cap = value < 0 ? -value - 1 : (int)((long)result.available * value / 1000);
            result.caps[i] = cap;
            result.discard += Math.max(0, counts[i] - cap);
            rules.append(IDS[i]).append(':').append(cap).append(';');
        }
        for (Map.Entry<Integer, Integer> entry : extra.entrySet()) {
            int id = entry.getKey();
            int value = entry.getValue();
            if (value == KEEP || (fixedOnly && value >= 0)) continue;
            int count = extraCounts.getOrDefault(id, 0);
            int cap = value < 0 ? -value - 1 : (int)((long)result.available * value / 1000);
            result.extraCaps.put(id, cap);
            result.discard += Math.max(0, count - cap);
            rules.append(id).append(':').append(cap).append(';');
        }
        if (rules.length() == 0) return null;
        result.rules = rules.toString();
        return result;
    }

    void write(Properties p) {
        p.setProperty("amItemsVersion", "2");
        p.setProperty("amItemsEnabled", Boolean.toString(enabled));
        p.setProperty("amItemsSmart", Boolean.toString(smart));
        p.setProperty("amItemsTarget", Integer.toString(target));
        p.setProperty("amItemsMinimum", Integer.toString(minimum));
        for (int i = 0; i < shares.length; i++)
            p.setProperty("amItem" + IDS[i], Integer.toString(shares[i]));
        for (Map.Entry<Integer, Integer> entry : extra.entrySet()) {
            if (entry.getValue() != KEEP)
                p.setProperty("amItem" + entry.getKey(), Integer.toString(entry.getValue()));
        }
        for (int i = 0; i < linked.length; i++) {
            p.setProperty("amBoostLinked" + i, Boolean.toString(linked[i]));
            p.setProperty("amBoostShare" + i, Integer.toString(boostPercent[i]));
            p.setProperty("amBoostMinimum" + i, Integer.toString(boostMinimum[i]));
        }
    }

    static SmartItems read(Properties p) {
        SmartItems data = new SmartItems();
        if (!p.containsKey("amItemsEnabled")) return data;
        try {
            int version = Integer.parseInt(p.getProperty("amItemsVersion", "1"));
            data.target = Integer.parseInt(p.getProperty("amItemsTarget"));
            data.minimum = Integer.parseInt(p.getProperty("amItemsMinimum"));
            if (data.target < 80 || data.target > 100 || data.minimum < 0 || data.minimum > 9999)
                return new SmartItems();
            for (int i = 0; i < IDS.length; i++) {
                int value = Integer.parseInt(p.getProperty("amItem" + IDS[i]));
                if (value < -10001 || value > KEEP) return new SmartItems();
                data.shares[i] = value;
            }
            for (String key : p.stringPropertyNames()) {
                if (!key.startsWith("amItem") || key.startsWith("amItems")) continue;
                String suffix = key.substring(6);
                if (suffix.isEmpty()) continue;
                boolean digits = true;
                for (int i = 0; i < suffix.length(); i++)
                    if (suffix.charAt(i) < '0' || suffix.charAt(i) > '9') { digits = false; break; }
                if (!digits) continue;
                int id = Integer.parseInt(suffix);
                if (id <= 0 || coreIndex(id) >= 0) continue;
                int value = Integer.parseInt(p.getProperty(key));
                if (value >= -10001 && value < 0) data.extra.put(id, value);
            }
            for (int i = 0; i < data.linked.length; i++) {
                data.linked[i] = Boolean.parseBoolean(p.getProperty("amBoostLinked" + i));
                data.boostPercent[i] = Integer.parseInt(p.getProperty("amBoostShare" + i));
                if (version < 2 && data.boostPercent[i] == 10) data.boostPercent[i] = 30;
                data.boostMinimum[i] = Integer.parseInt(p.getProperty("amBoostMinimum" + i, "10"));
                if (data.boostPercent[i] < 0 || data.boostPercent[i] > 1000
                        || data.boostMinimum[i] < 0 || data.boostMinimum[i] > 100000) return new SmartItems();
            }
            data.smart = Boolean.parseBoolean(p.getProperty("amItemsSmart"));
            data.enabled = data.allocated() <= 1000 && Boolean.parseBoolean(p.getProperty("amItemsEnabled"));
            return data;
        } catch (NumberFormatException invalid) {
            return new SmartItems();
        }
    }

    SmartItems copy() {
        Properties properties = new Properties();
        write(properties);
        return read(properties);
    }
}
