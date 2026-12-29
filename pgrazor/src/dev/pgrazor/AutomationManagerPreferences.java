package dev.pgrazor;

import java.util.Properties;

final class AutomationManagerPreferences {
    // These keys match the manager settings saved by dev.
    enum Setting {
        BATCH_CATCH("BatchCatch", 1, 0, 1, true),
        BATCH_RADIUS("AutoAreaCatchM", 50, 0, 50),
        SMART_SPEED("SmartCatchSpeed", -1, -1, 5),
        WALK_SPEED("WalkSpeedKmh", 7, 0, 30),
        RANDOMIZE_SPEED("RandomizeWalkSpeed", 0, 0, 1, true),
        WALK_MIN("WalkSpeedRandomMinKmh", 6, 0, 30),
        WALK_MAX("WalkSpeedRandomMaxKmh", 9, 0, 30),
        WALK_INTERVAL("WalkSpeedIntervalS", 27, 10, 600),
        AUTO_WALK("AutoWalkEnabled", 0, 0, 1, true),
        AUTO_WALK_POIS("AutoWalkPoiCount", 150, 1, AutoWalkPlanner.MAX_STOPS);

        final String key;
        final int defaultValue, min, max;
        final boolean toggle;

        Setting(String suffix, int defaultValue, int min, int max) {
            this(suffix, defaultValue, min, max, false);
        }

        Setting(String suffix, int defaultValue, int min, int max, boolean toggle) {
            this.key = "automationManager" + suffix;
            this.defaultValue = defaultValue;
            this.min = min;
            this.max = max;
            this.toggle = toggle;
        }

        boolean valid(int value) {
            return value >= min && value <= max;
        }

        private int parse(String raw) {
            if (!toggle) return Integer.parseInt(raw);
            if ("true".equals(raw)) return 1;
            if ("false".equals(raw)) return 0;
            throw new NumberFormatException(key);
        }

        boolean valid(String raw) {
            try { return valid(parse(raw)); }
            catch (NumberFormatException invalid) { return false; }
        }

        int read(Properties properties) {
            String raw = properties.getProperty(key);
            return valid(raw) ? parse(raw) : defaultValue;
        }

        void write(Properties properties, int value) {
            properties.setProperty(key, toggle ? Boolean.toString(value != 0) : Integer.toString(value));
        }

        static Setting forKey(String key) {
            for (Setting setting : values()) if (setting.key.equals(key)) return setting;
            return null;
        }
    }

    private final int[] values = new int[Setting.values().length];

    AutomationManagerPreferences() {
        load(new Properties());
    }

    void load(Properties properties) {
        for (Setting setting : Setting.values()) values[setting.ordinal()] = setting.read(properties);
        if (get(Setting.WALK_MIN) > get(Setting.WALK_MAX)) {
            values[Setting.WALK_MAX.ordinal()] = get(Setting.WALK_MIN);
        }
    }

    void write(Properties properties) {
        for (Setting setting : Setting.values()) setting.write(properties, get(setting));
    }

    int get(Setting setting) {
        return values[setting.ordinal()];
    }

    void set(Setting setting, int value) {
        if (!setting.valid(value)) throw new IllegalArgumentException(setting.key);
        values[setting.ordinal()] = value;
        if (setting == Setting.WALK_MIN && value > get(Setting.WALK_MAX)) values[Setting.WALK_MAX.ordinal()] = value;
        if (setting == Setting.WALK_MAX && value < get(Setting.WALK_MIN)) values[Setting.WALK_MIN.ordinal()] = value;
    }
}
