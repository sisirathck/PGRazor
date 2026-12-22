package dev.pgrazor;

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
    boolean enabled, smart = true;
    int target = 97, minimum = 30;
    int[] shares = SHARES[0].clone();
    final int[] boostPercent = {30,30,30};
    final int[] boostMinimum = {10,10,10};
    final boolean[] linked = new boolean[3];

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
        String rules = "";
    }

    Plan plan(int max, int total, int[] counts) {
        if (max <= 0 || total < 0 || allocated() > 1000) return null;
        Plan result = new Plan();
        result.protectedCount = total;
        int fixed = 0;
        for (int i = 0; i < shares.length; i++) {
            if (shares[i] == KEEP) continue;
            result.protectedCount -= counts[i];
            if (shares[i] < 0) fixed += -shares[i] - 1;
        }
        result.available = max - free(max) - result.protectedCount - fixed;
        if (result.protectedCount < 0 || result.available <= 0) return null;
        StringBuilder rules = new StringBuilder();
        for (int i = 0; i < shares.length; i++) {
            int value = shares[i];
            if (value == KEEP) continue;
            int cap = value < 0 ? -value - 1 : (int)((long)result.available * value / 1000);
            result.caps[i] = cap;
            result.discard += Math.max(0, counts[i] - cap);
            rules.append(IDS[i]).append(':').append(cap).append(';');
        }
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
