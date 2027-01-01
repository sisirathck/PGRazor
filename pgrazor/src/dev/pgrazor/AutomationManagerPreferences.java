package dev.pgrazor;

import java.util.Properties;

final class AutomationManagerPreferences {
    static final int MAX_CYCLES = 999;

    // These keys match the manager settings saved by dev.
    enum Setting {
        BATCH_CATCH("BatchCatch", 1, 0, 1, true),
        BATCH_RADIUS("AutoAreaCatchM", 50, 0, 50),
        SMART_SPEED("SmartCatchSpeed", -1, -1, 5),
        SPIN_BATCH("BatchSpin", 1, 0, 1, true),
        SPIN_LIMIT("SpinLimit", 1200, 1, 1200),
        SPIN_MIN("SpinRadiusMin", 15, 0, 80),
        SPIN_MAX("SpinRadiusMax", 80, 0, 80),
        WALK_SPEED("WalkSpeedKmh", 7, 0, 30),
        RANDOMIZE_SPEED("RandomizeWalkSpeed", 0, 0, 1, true),
        WALK_MIN("WalkSpeedRandomMinKmh", 6, 0, 30),
        WALK_MAX("WalkSpeedRandomMaxKmh", 9, 0, 30),
        WALK_INTERVAL("WalkSpeedIntervalS", 27, 10, 600),
        AUTO_WALK("AutoWalkEnabled", 1, 0, 1, true),
        AUTO_WALK_POIS("AutoWalkPoiCount", 150, 1, AutoWalkPlanner.MAX_STOPS),
        PLAN_CYCLES("PlanCycles", 1, 0, MAX_CYCLES),
        PRIORITIZE_CATCH("PrioritizeCatchWhenBagFull", 1, 0, 1, true),
        PRIORITIZE_CATCH_BAG_PCT("PrioritizeCatchBagPercent", 80, 50, 100),
        PRIORITIZE_CATCH_RES_POKE("PrioritizeCatchReservePoke", 0, 0, 9999),
        PRIORITIZE_CATCH_RES_GREAT("PrioritizeCatchReserveGreat", 0, 0, 9999),
        PRIORITIZE_CATCH_RES_ULTRA("PrioritizeCatchReserveUltra", 20, 0, 9999);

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
    private boolean prioritizeCatchActive;

    synchronized boolean isPrioritizeCatchActive() { return prioritizeCatchActive; }
    synchronized void resetPrioritizeCatchState() { prioritizeCatchActive = false; }

    /**
     * Hysteresis latch for catch-only mode when item bag reaches the configured fullness threshold.
     * Enters catch-only once bag occupancy >= threshold% and at least one ball type is above reserve.
     * Stays in catch-only until all three ball types drop to or below their reserve limits.
     */
    synchronized boolean updatePrioritizeCatch(int bagUsed, int bagMax, boolean ballsKnown,
                                                 int pokeBalls, int greatBalls, int ultraBalls) {
        if (get(Setting.PRIORITIZE_CATCH) == 0) {
            prioritizeCatchActive = false;
            return false;
        }
        boolean atReserve = ballsKnown
            && pokeBalls <= get(Setting.PRIORITIZE_CATCH_RES_POKE)
            && greatBalls <= get(Setting.PRIORITIZE_CATCH_RES_GREAT)
            && ultraBalls <= get(Setting.PRIORITIZE_CATCH_RES_ULTRA);
        boolean overThreshold = bagUsed >= 0 && bagMax > 0
            && (bagUsed * 100L) >= ((long) bagMax * get(Setting.PRIORITIZE_CATCH_BAG_PCT));
        if (!prioritizeCatchActive) {
            if (overThreshold && ballsKnown && !atReserve) {
                prioritizeCatchActive = true;
            }
        } else if (atReserve) {
            prioritizeCatchActive = false;
        }
        return prioritizeCatchActive;
    }

    AutomationManagerPreferences() {
        load(new Properties());
    }

    void load(Properties properties) {
        for (Setting setting : Setting.values()) values[setting.ordinal()] = setting.read(properties);
        if (get(Setting.SPIN_MIN) > get(Setting.SPIN_MAX))
            values[Setting.SPIN_MAX.ordinal()] = get(Setting.SPIN_MIN);
        if (get(Setting.WALK_MIN) > get(Setting.WALK_MAX)) {
            values[Setting.WALK_MAX.ordinal()] = get(Setting.WALK_MIN);
        }
        prioritizeCatchActive = false;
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
        if (setting == Setting.SPIN_MIN && value > get(Setting.SPIN_MAX)) values[Setting.SPIN_MAX.ordinal()] = value;
        if (setting == Setting.SPIN_MAX && value < get(Setting.SPIN_MIN)) values[Setting.SPIN_MIN.ordinal()] = value;
        if (setting == Setting.WALK_MIN && value > get(Setting.WALK_MAX)) values[Setting.WALK_MAX.ordinal()] = value;
        if (setting == Setting.WALK_MAX && value < get(Setting.WALK_MIN)) values[Setting.WALK_MIN.ordinal()] = value;
    }

    enum BoostItem {
        LUCKY_EGG("luckyEgg", "Lucky Egg", "2x XP", true),
        STAR_PIECE("starPiece", "Star Piece", "1.5x Stardust", true),
        INCENSE("incense", "Incense", "Attracts Pokémon", true),
        DAILY_INCENSE("dailyIncense", "Daily Adventure Incense", "1 free daily · 15 min", false);

        final String id;
        final String label;
        final String subtitle;
        final boolean hasReserve;

        BoostItem(String id, String label, String subtitle, boolean hasReserve) {
            this.id = id;
            this.label = label;
            this.subtitle = subtitle;
            this.hasReserve = hasReserve;
        }
    }
}
