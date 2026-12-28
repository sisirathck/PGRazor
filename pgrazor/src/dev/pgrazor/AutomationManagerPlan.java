package dev.pgrazor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

/** A saved plan never contains a cursor or today's completion state. */
final class AutomationManagerPlan {
    static final String KEY = "automationManagerActivities";
    static final int LIMIT = 32;

    /**
     * Applies the built-in "complete" activities queue, finite cycle count (1×), and
     * Daily Adventure Incense continue-walk flag without resetting other AM preferences.
     */
    static void applyZeroTouchDefaults(Properties out) {
        if (out == null) return;
        out.setProperty(AutomationManagerPreferences.KEY_PLAN_CYCLES, "1");
        out.setProperty("automationManagerDailyIncenseContinueWalk", "true");

        // EZ Dailies minus GIFTS (bit 2), ROUTE (bit 64), and INCENSE (bit 256), which run explicitly around it.
        int dailiesMask = 1 | 4 | 8 | 16 | 32 | 128;

        Properties gymOpts = new Properties();
        gymOpts.setProperty("autoGymSkipAtCoinCap", "true");
        gymOpts.setProperty("autoGymDeploy", "true");
        gymOpts.setProperty("autoGymWalk", "true");

        Properties raidOpts = new Properties();
        raidOpts.setProperty("autoRaidTierMask", "4"); // AutoRaidPreferences.TIER_FIVE_STAR
        raidOpts.setProperty("autoRaidMinPlayers", "10");
        raidOpts.setProperty("autoRaidFreePass", "true");
        raidOpts.setProperty("autoRaidPremiumPass", "false");

        List<Step> coreLoop = java.util.Arrays.asList(
            Step.presetStep("zt-gym", Kind.GYM, 2, false, gymOpts),
            Step.presetStep("zt-raid", Kind.RAID, 5, false, raidOpts),
            Step.presetStep("zt-max", Kind.MAX, 3, false, null),
            Step.presetStep("zt-rocket", Kind.ROCKET, 3, false, null),
            Step.walk("zt-walk-resupply", 50, 1, false),
            new Step("zt-break", Kind.BREAK, 0, 15, 1, 0, 0, 0, -1, -1, -1, 0, "", 0, false, false)
        );

        List<Step> steps = java.util.Arrays.asList(
            new Step("zt-gifts", Kind.GIFTS, 0, 1, 1, 0, 0, 0, -1, -1, -1, 0, "", 0, false, true),
            Step.presetStep("zt-research", Kind.RESEARCH, 1, true, null),
            Step.daily("zt-dailies", dailiesMask, true),
            Step.consumables("zt-incense", 1 << 3).withRunOnce(true), // AodBoosts.DAILY_INCENSE
            Step.presetStep("zt-route", Kind.ROUTE, 1, true, null),
            Step.walk("zt-walk-fallback", 30, 1, true),
            Step.set("zt-core-loop", 3, coreLoop, false),
            Step.walk("zt-walk-tail", 150, 1, false)
        );
        write(out, steps);
    }
    /** A negative upper bound means the plan has no predictable finish. */
    static final class Duration {
        long low, high;

        void add(long min, long max) {
            low += min;
            high = high < 0 || max < 0 ? -1 : high + max;
        }

        void walk(double meters, int slow, int fast) {
            add(fast == 0 ? 0 : (long) Math.ceil(3.6 * meters / fast),
                slow == 0 ? -1 : (long) Math.ceil(3.6 * meters / slow));
        }

        static String format(long seconds) {
            if (seconds < 60) return seconds + " sec";
            long minutes = (seconds + 30) / 60;
            if (minutes < 60) return minutes + " min";
            return minutes / 60 + " hr" + (minutes % 60 == 0 ? "" : " " + minutes % 60 + " min");
        }

        String range() {
            if (high < 0) return low == 0 ? "Time unknown" : "At least " + format(low);
            String a = format(low), b = format(high);
            return a.equals(b) ? a : a + " – " + b;
        }
    }

    static final int MAX_TIME_LIMIT_MINUTES = 1440;

    enum Kind {
        WALK("auto_walk", "Auto-walk", "Maximum nearby stops", 150, AutoWalkPlanner.MAX_STOPS),
        DAILIES("ez_dailies", "EZ Button Dailies", "", 150, 500),
        BREAK("break", "Break", "Duration (minutes)", 20, 240),
        ROCKET("auto_rocket", "Auto Rocket", "Number of battles", 3, 999),
        RAID("auto_raid", "Auto Raid", "Number of raids", 1, 300),
        MAX("auto_max", "Auto Max", "Number of battles", 3, 999),
        GYM("auto_gym", "Auto Gym", "Number of gyms", 10, 1000),
        ROUTE("route_map", "Route Map", "Number of Routes", 1, 50),
        GIFTS("gifts", "Send & Open Gifts", "", 1, 1),
        RESEARCH("research", "Research", "", 1, 1),
        SCANNER("shiny_scanner", "Shiny Scanner", "Duration (minutes)", 10, 240),
        SNIPER("shiny_sniper", "Shiny Sniper", "Duration (minutes)", 10, 240),
        CONSUMABLES("consumables", "Use consumables", "", 1, 1),
        SET("activity_set", "Activity Set", "Run count", 1, 999);

        final String id, title, quantity;
        final int defaultCount, maxCount;

        Kind(String id, String title, String quantity, int defaultCount, int maxCount) {
            this.id = id;
            this.title = title;
            this.quantity = quantity;
            this.defaultCount = defaultCount;
            this.maxCount = maxCount;
        }

        boolean usesDuration() {
            return this == BREAK || this == SCANNER || this == SNIPER;
        }

        static Kind fromId(String id) {
            for (Kind kind : values()) if (kind.id.equals(id)) return kind;
            throw new IllegalArgumentException("Unknown activity");
        }
    }

    static final class Step {
        final String id;
        final int dailyMask, count, catchM, spinM, speed;
        final int routeCatchM, routeSpinM, routeSpeed;
        final int walkDistanceM, routeCycles, timeLimitMinutes;
        final boolean loop, returnAfterSniper, runOnce;
        final Kind kind;
        final int consumables;
        final List<Step> children;
        private final String options;

        Properties battleOptions() {
            Properties result = new Properties();
            if (!options.isEmpty()) for (String pair : options.split("&")) {
                int split = pair.indexOf('=');
                result.setProperty(pair.substring(0, split), pair.substring(split + 1).replace('~', ','));
            }
            return result;
        }

        Step withOptions(Properties values) {
            // Controller values contain flags, numbers and comma-separated Dex lists.
            StringBuilder out = new StringBuilder();
            for (String key : new java.util.TreeSet<>(values.stringPropertyNames())) {
                if (key.endsWith("MaxBattles") || key.endsWith("MaxRaids") || key.endsWith("MaxGyms")) continue;
                if (out.length() > 0) out.append('&');
                out.append(key).append('=').append(values.getProperty(key).replace(',', '~'));
            }
            return new Step(id, kind, dailyMask, count, routeCycles, catchM, spinM, speed,
                routeCatchM, routeSpinM, routeSpeed, walkDistanceM, out.toString(), timeLimitMinutes, returnAfterSniper, runOnce);
        }

        Step(int mask, int count, boolean loop, int catchM, int spinM, int speed) {
            this(java.util.UUID.randomUUID().toString(), mask, count, loop, catchM, spinM, speed);
        }

        Step(String id, int mask, int count, boolean loop, int catchM, int spinM, int speed) {
            this(id, mask, count, loop, catchM, spinM, speed, catchM, spinM, speed);
        }

        Step(String id, int mask, int count, boolean loop, int catchM, int spinM, int speed,
             int routeCatchM, int routeSpinM, int routeSpeed) {
            this(id, mask != 0 ? Kind.DAILIES : Kind.WALK, mask, count, loop,
                catchM, spinM, speed, routeCatchM, routeSpinM, routeSpeed);
        }

        Step(String id, Kind kind, int mask, int count, boolean loop, int catchM, int spinM, int speed,
             int routeCatchM, int routeSpinM, int routeSpeed) {
            this(id, kind, mask, count, loop, catchM, spinM, speed, routeCatchM, routeSpinM, routeSpeed, 0);
        }

        Step(String id, Kind kind, int mask, int count, boolean loop, int catchM, int spinM, int speed,
             int routeCatchM, int routeSpinM, int routeSpeed, int walkDistanceM) {
            this(id, kind, mask, count, loop ? 100 : 1, catchM, spinM, speed, routeCatchM, routeSpinM, routeSpeed, walkDistanceM);
        }

        Step(String id, Kind kind, int mask, int count, int routeCycles, int catchM, int spinM, int speed,
             int routeCatchM, int routeSpinM, int routeSpeed, int walkDistanceM) {
            this(id, kind, mask, count, routeCycles, catchM, spinM, speed, routeCatchM, routeSpinM, routeSpeed, walkDistanceM, "", 0, false);
        }

        private Step(String id, Kind kind, int mask, int count, int routeCycles, int catchM, int spinM, int speed,
                     int routeCatchM, int routeSpinM, int routeSpeed, int walkDistanceM, String options, int timeLimitMinutes,
                     boolean returnAfterSniper) {
            this(id, kind, mask, count, routeCycles, catchM, spinM, speed, routeCatchM, routeSpinM, routeSpeed,
                walkDistanceM, options, timeLimitMinutes, returnAfterSniper, false);
        }

        private Step(String id, Kind kind, int mask, int count, int routeCycles, int catchM, int spinM, int speed,
                     int routeCatchM, int routeSpinM, int routeSpeed, int walkDistanceM, String options, int timeLimitMinutes,
                     boolean returnAfterSniper, boolean runOnce) {
            this(id, kind, mask, count, routeCycles, catchM, spinM, speed, routeCatchM, routeSpinM, routeSpeed,
                walkDistanceM, options, timeLimitMinutes, returnAfterSniper, runOnce, 0, Collections.emptyList());
        }

        private Step(String id, Kind kind, int mask, int count, int routeCycles, int catchM, int spinM, int speed,
                     int routeCatchM, int routeSpinM, int routeSpeed, int walkDistanceM, String options, int timeLimitMinutes,
                     boolean returnAfterSniper, boolean runOnce, int consumables, List<Step> children) {
            if (!options.isEmpty()) for (String pair : options.split("&", -1))
                if (!pair.matches("auto[A-Za-z]+=[a-z0-9:~]*")) throw new IllegalArgumentException("Invalid activity options");
            this.options = options;
            this.kind = kind;
            if (consumables < 0 || consumables >= (1 << AodBoosts.NAMES.length)
                    || (kind == Kind.CONSUMABLES) != (consumables != 0))
                throw new IllegalArgumentException("Invalid consumable selection");
            if ((kind == Kind.SET) != !children.isEmpty() || children.size() > LIMIT)
                throw new IllegalArgumentException("Invalid Activity Set");
            for (Step child : children) {
                if (child.kind == Kind.SET) throw new IllegalArgumentException("Activity Sets cannot be nested");
            }
            this.consumables = consumables;
            this.children = children.isEmpty() ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(children));
            if (timeLimitMinutes < 0 || timeLimitMinutes > MAX_TIME_LIMIT_MINUTES
                    || (kind.usesDuration() && timeLimitMinutes != 0))
                throw new IllegalArgumentException("Invalid activity time limit");
            this.timeLimitMinutes = timeLimitMinutes;
            this.returnAfterSniper = kind == Kind.SNIPER && returnAfterSniper;
            this.runOnce = runOnce;
            if (walkDistanceM < 0 || walkDistanceM > 100_000 || (walkDistanceM != 0 && kind != Kind.WALK)
                    || routeCycles < 1 || routeCycles > 999 || (kind != Kind.WALK && routeCycles != 1))
                throw new IllegalArgumentException("Invalid walk distance");
            this.walkDistanceM = walkDistanceM;
            if (!id.matches("[a-zA-Z0-9-]{1,48}")) throw new IllegalArgumentException("Invalid activity id");
            this.id = id;
            if (mask < 0 || mask > 511 || count < 1 || count > kind.maxCount || (mask != 0) != (kind == Kind.DAILIES) || catchM < -1 || catchM > 50
                    || spinM < -1 || spinM > 80 || speed < -1 || speed > 30 || (kind != Kind.WALK && routeCycles != 1)
                    || routeCatchM < -1 || routeCatchM > 50 || routeSpinM < -1 || routeSpinM > 80
                    || routeSpeed < -1 || routeSpeed > 30)
                throw new IllegalArgumentException("Invalid activity settings");
            this.dailyMask = mask;
            this.count = count;
            this.routeCycles = routeCycles;
            this.loop = kind == Kind.WALK && routeCycles > 1;
            this.catchM = catchM;
            this.spinM = spinM;
            this.speed = speed;
            this.routeCatchM = routeCatchM;
            this.routeSpinM = routeSpinM;
            this.routeSpeed = routeSpeed;
        }

        static Step create(Kind kind) {
            int def = (kind == Kind.BREAK || kind == Kind.GIFTS) ? 0 : -1;
            return new Step(java.util.UUID.randomUUID().toString(), kind, 0, kind.defaultCount, false,
                def, def, def, -1, -1, -1);
        }

        static Step daily(String id, int mask, boolean runOnce) {
            return new Step(id, Kind.DAILIES, mask, Kind.DAILIES.defaultCount, 1,
                -1, -1, -1, -1, -1, -1, 0, "", 0, false, runOnce);
        }

        static Step walk(String id, int stops, int routeCycles, boolean runOnce) {
            return new Step(id, Kind.WALK, 0, stops, routeCycles,
                -1, -1, -1, -1, -1, -1, 0, "", 0, false, runOnce);
        }

        static Step presetStep(String id, Kind kind, int count, boolean runOnce, Properties options) {
            Step base = new Step(id, kind, 0, count, 1,
                -1, -1, -1, -1, -1, -1, 0, "", 0, false, runOnce);
            return options == null || options.isEmpty() ? base : base.withOptions(options);
        }

        static Step consumables(String id, int selection) {
            return special(id, Kind.CONSUMABLES, 1, selection, Collections.emptyList());
        }

        static Step set(String id, int count, List<Step> children) {
            return set(id, count, children, false);
        }

        static Step set(String id, int count, List<Step> children, boolean runOnce) {
            return special(id, Kind.SET, count, 0, children, runOnce);
        }

        private static Step special(String id, Kind kind, int count, int selection, List<Step> children) {
            return special(id, kind, count, selection, children, false);
        }

        private static Step special(String id, Kind kind, int count, int selection, List<Step> children, boolean runOnce) {
            return new Step(id, kind, 0, count, 1, -1, -1, -1, -1, -1, -1, 0, "", 0, false,
                runOnce, selection, children);
        }

        boolean daily() { return kind == Kind.DAILIES; }
        boolean walk() { return kind == Kind.WALK; }
        String typeId() { return kind.id; }
        String title() { return kind.title; }

        int durationMinutes() { return kind.usesDuration() ? count : timeLimitMinutes; }

        Step withTimeLimit(int minutes) {
            return new Step(id, kind, dailyMask, count, routeCycles, catchM, spinM, speed,
                routeCatchM, routeSpinM, routeSpeed, walkDistanceM, options, minutes, returnAfterSniper, runOnce);
        }

        Step withSniperReturn(boolean enabled) {
            return new Step(id, kind, dailyMask, count, routeCycles, catchM, spinM, speed,
                routeCatchM, routeSpinM, routeSpeed, walkDistanceM, options, timeLimitMinutes, enabled, runOnce);
        }

        Step withRunOnce(boolean enabled) {
            if (runOnce == enabled) return this;
            if (kind == Kind.SET) return set(id, count, children, enabled);
            if (kind == Kind.CONSUMABLES) return special(id, kind, count, consumables, children, enabled);
            return new Step(id, kind, dailyMask, count, routeCycles, catchM, spinM, speed,
                routeCatchM, routeSpinM, routeSpeed, walkDistanceM, options, timeLimitMinutes, returnAfterSniper, enabled);
        }

        static String formatSetRuns(int count) {
            return count == 1 ? "Runs once" : "Runs " + count + " times";
        }

        String summary() {
            if (kind == Kind.CONSUMABLES) {
                List<String> names = new ArrayList<>();
                for (int i = 0; i < AodBoosts.NAMES.length; i++)
                    if ((consumables & (1 << i)) != 0) names.add(AodBoosts.NAMES[i]);
                return String.join(" + ", names);
            }
            if (kind == Kind.SET) return formatSetRuns(count) + " · " + children.size() + (children.size() == 1 ? " step" : " steps");
            String limit = timeLimitMinutes == 0 ? "" : " · " + timeLimitMinutes + " min max";
            if (kind == Kind.BREAK) {
                return count + " min" + (catchM != 0 ? " · Catch" : "") + (spinM != 0 ? " · Spin" : "");
            }
            if (kind == Kind.GIFTS) return "Send and open gifts" + limit;
            if (kind == Kind.RESEARCH) return "Enable all Research options";
            if (walk()) return count + " nearby stops" + (walkDistanceM > 0 ? " · " + walkDistanceM + " m limit" : "")
                + " · " + routeCycles + (routeCycles == 1 ? " cycle" : " cycles") + limit;
            if (kind.usesDuration()) return count + " min" + (returnAfterSniper ? " · Return to start" : "");
            if (daily()) return Integer.bitCount(dailyMask) + " tasks" + limit;
            return kind.quantity + " · " + count + limit;
        }

        /** Creates an independent copy with a fresh step ID (non-final copies clear {@code loop}). */
        Step duplicate(boolean keepLoop) {
            String copyId = java.util.UUID.randomUUID().toString();
            if (kind == Kind.CONSUMABLES) return consumables(copyId, consumables).withRunOnce(runOnce);
            if (kind == Kind.SET) {
                List<Step> copies = new ArrayList<>();
                for (Step child : children) copies.add(child.duplicate(true));
                return set(copyId, count, copies, runOnce);
            }
            return new Step(copyId, kind, dailyMask, count,
                keepLoop ? routeCycles : 1, catchM, spinM, speed, routeCatchM, routeSpinM, routeSpeed, walkDistanceM, options, timeLimitMinutes, returnAfterSniper, runOnce);
        }

        String encode() {
            if (kind == Kind.CONSUMABLES) return "I:" + id + ":" + consumables + (runOnce ? "!1" : "");
            if (kind == Kind.SET) {
                List<String> entries = new ArrayList<>();
                for (Step child : children) entries.add(child.encode());
                return "S:" + id + ":" + count + ":" + String.join("/", entries) + (runOnce ? "#1" : "");
            }
            return dailyMask + "," + count + "," + (loop ? 1 : 0) + "," + catchM + "," + spinM + "," + speed + "," + id
                + "," + routeCatchM + "," + routeSpinM + "," + routeSpeed + "," + kind.id + "," + walkDistanceM
                + "," + routeCycles + (returnAfterSniper ? "," + options + ",0,1"
                    : timeLimitMinutes > 0 ? "," + options + "," + timeLimitMinutes
                    : options.isEmpty() ? "" : "," + options) + (runOnce ? "!1" : "");
        }
    }

    static List<Step> read(Properties p) {
        String value = p == null ? "" : p.getProperty(KEY, "");
        try {
            return decode(value, ";", true);
        } catch (IllegalArgumentException invalid) {
            return new ArrayList<>();
        }
    }

    private static List<Step> decode(String value, String separator, boolean allowSets) {
        List<Step> steps = new ArrayList<>();
        if (value.isEmpty()) return steps;
        for (String row : value.split(separator, -1)) {
            if (steps.size() >= LIMIT) throw new IllegalArgumentException();
            if (row.startsWith("I:")) {
                boolean runOnce = row.endsWith("!1");
                if (runOnce) row = row.substring(0, row.length() - 2);
                String[] parts = row.split(":", -1);
                if (parts.length != 3) throw new IllegalArgumentException();
                steps.add(Step.consumables(parts[1], Integer.parseInt(parts[2])).withRunOnce(runOnce));
            } else if (allowSets && row.startsWith("S:")) {
                boolean runOnce = row.endsWith("#1");
                if (runOnce) row = row.substring(0, row.length() - 2);
                String[] parts = row.split(":", 4);
                if (parts.length != 4) throw new IllegalArgumentException();
                steps.add(Step.set(parts[1], Integer.parseInt(parts[2]), decode(parts[3], "/", false), runOnce));
            } else {
                boolean runOnce = row.endsWith("!1");
                if (runOnce) row = row.substring(0, row.length() - 2);
                String[] f = row.split(",", -1);
                if ((f.length != 6 && f.length != 7 && f.length != 10 && f.length != 11 && f.length != 12 && f.length != 13 && f.length != 14 && f.length != 15 && f.length != 16) || !("0".equals(f[2]) || "1".equals(f[2])))
                    throw new IllegalArgumentException();
                int catchM = Integer.parseInt(f[3]), spinM = Integer.parseInt(f[4]), speed = Integer.parseInt(f[5]);
                int mask = Integer.parseInt(f[0]);
                Kind kind = f.length >= 11 ? Kind.fromId(f[10]) : mask != 0 ? Kind.DAILIES : Kind.WALK;
                int distance = f.length >= 12 ? Integer.parseInt(f[11]) : 0;
                if (f.length >= 13) {
                    steps.add(new Step(f[6], kind, mask, Integer.parseInt(f[1]), Integer.parseInt(f[12]),
                        catchM, spinM, speed, Integer.parseInt(f[7]), Integer.parseInt(f[8]),
                        Integer.parseInt(f[9]), distance, f.length >= 14 ? f[13] : "",
                        f.length >= 15 ? Integer.parseInt(f[14]) : 0, f.length == 16 && "1".equals(f[15])).withRunOnce(runOnce));
                } else {
                    steps.add(new Step(f.length >= 7 ? f[6] : "legacy-" + steps.size(),
                        kind, mask, Integer.parseInt(f[1]), "1".equals(f[2]), catchM, spinM, speed,
                        f.length >= 10 ? Integer.parseInt(f[7]) : catchM,
                        f.length >= 10 ? Integer.parseInt(f[8]) : spinM,
                        f.length >= 10 ? Integer.parseInt(f[9]) : speed, distance).withRunOnce(runOnce));
                }
            }
        }
        return steps;
    }

    static void write(Properties p, List<Step> steps) {
        StringBuilder value = new StringBuilder();
        for (Step step : steps) {
            if (value.length() > 0) value.append(';');
            value.append(step.encode());
        }
        if (value.length() == 0) p.remove(KEY);
        else p.setProperty(KEY, value.toString());
    }
}
