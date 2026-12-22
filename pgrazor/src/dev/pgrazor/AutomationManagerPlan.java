package dev.pgrazor;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/** A saved plan never contains a cursor or today's completion state. */
final class AutomationManagerPlan {
    static final String KEY = "automationManagerActivities";
    static final int LIMIT = 32;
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

    enum Kind {
        WALK("auto_walk", "Auto-walk", "Maximum nearby stops", 150, AutoWalkPlanner.MAX_STOPS),
        DAILIES("ez_dailies", "EZ Button Dailies", "", 150, 500),
        BREAK("break", "Break", "Duration (minutes)", 20, 240),
        ROCKET("auto_rocket", "Auto Rocket", "Number of battles", 3, 999),
        RAID("auto_raid", "Auto Raid", "Number of raids", 1, 300),
        MAX("auto_max", "Auto Max", "Number of battles", 3, 999),
        GYM("auto_gym", "Auto Gym", "Number of gyms", 3, 1000),
        ROUTE("route_map", "Route Map", "Number of Routes", 1, 50),
        GIFTS("gifts", "Send & Open Gifts", "", 1, 1),
        SCANNER("shiny_scanner", "Shiny Scanner", "Duration (minutes)", 10, 240),
        SNIPER("shiny_sniper", "Shiny Sniper", "Duration (minutes)", 10, 240);

        final String id, title, quantity;
        final int defaultCount, maxCount;

        Kind(String id, String title, String quantity, int defaultCount, int maxCount) {
            this.id = id;
            this.title = title;
            this.quantity = quantity;
            this.defaultCount = defaultCount;
            this.maxCount = maxCount;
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
        final int walkDistanceM, routeCycles;
        final boolean loop;
        final Kind kind;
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
                routeCatchM, routeSpinM, routeSpeed, walkDistanceM, out.toString());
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
            this(id, kind, mask, count, routeCycles, catchM, spinM, speed, routeCatchM, routeSpinM, routeSpeed, walkDistanceM, "");
        }

        private Step(String id, Kind kind, int mask, int count, int routeCycles, int catchM, int spinM, int speed,
                     int routeCatchM, int routeSpinM, int routeSpeed, int walkDistanceM, String options) {
            if (!options.isEmpty()) for (String pair : options.split("&", -1))
                if (!pair.matches("auto[A-Za-z]+=[a-z0-9:~]*")) throw new IllegalArgumentException("Invalid activity options");
            this.options = options;
            this.kind = kind;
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
            return new Step(java.util.UUID.randomUUID().toString(), kind, 0, kind.defaultCount, false,
                0, 0, 0, -1, -1, -1);
        }

        boolean daily() { return kind == Kind.DAILIES; }
        boolean walk() { return kind == Kind.WALK; }
        String typeId() { return kind.id; }
        String title() { return kind.title; }

        String summary() {
            if (kind == Kind.BREAK) {
                return count + " min" + (catchM != 0 ? " · Catch" : "") + (spinM != 0 ? " · Spin" : "");
            }
            if (kind == Kind.GIFTS) return "Send and open gifts";
            if (walk()) return count + " nearby stops" + (walkDistanceM > 0 ? " · " + walkDistanceM + " m limit" : "")
                + " · " + routeCycles + (routeCycles == 1 ? " cycle" : " cycles");
            return kind.quantity + " · " + count;
        }

        /** Creates an independent copy with a fresh step ID (non-final copies clear {@code loop}). */
        Step duplicate(boolean keepLoop) {
            return new Step(java.util.UUID.randomUUID().toString(), kind, dailyMask, count,
                keepLoop ? routeCycles : 1, catchM, spinM, speed, routeCatchM, routeSpinM, routeSpeed, walkDistanceM, options);
        }

        String encode() {
            return dailyMask + "," + count + "," + (loop ? 1 : 0) + "," + catchM + "," + spinM + "," + speed + "," + id
                + "," + routeCatchM + "," + routeSpinM + "," + routeSpeed + "," + kind.id + "," + walkDistanceM
                + "," + routeCycles + (options.isEmpty() ? "" : "," + options);
        }
    }

    static List<Step> read(Properties p) {
        List<Step> steps = new ArrayList<>();
        String value = p == null ? "" : p.getProperty(KEY, "");
        if (value.isEmpty()) return steps;
        try {
            for (String row : value.split(";", -1)) {
                String[] f = row.split(",", -1);
                if (steps.size() >= LIMIT || (f.length != 6 && f.length != 7 && f.length != 10 && f.length != 11 && f.length != 12 && f.length != 13 && f.length != 14) || !("0".equals(f[2]) || "1".equals(f[2])))
                    throw new IllegalArgumentException();
                int catchM = Integer.parseInt(f[3]), spinM = Integer.parseInt(f[4]), speed = Integer.parseInt(f[5]);
                int mask = Integer.parseInt(f[0]);
                Kind kind = f.length >= 11 ? Kind.fromId(f[10]) : mask != 0 ? Kind.DAILIES : Kind.WALK;
                int distance = f.length >= 12 ? Integer.parseInt(f[11]) : 0;
                if (f.length >= 13) {
                    steps.add(new Step(f[6], kind, mask, Integer.parseInt(f[1]), Integer.parseInt(f[12]),
                        catchM, spinM, speed, Integer.parseInt(f[7]), Integer.parseInt(f[8]),
                        Integer.parseInt(f[9]), distance, f.length == 14 ? f[13] : ""));
                } else {
                    steps.add(new Step(f.length >= 7 ? f[6] : "legacy-" + steps.size(),
                        kind, mask, Integer.parseInt(f[1]), "1".equals(f[2]), catchM, spinM, speed,
                        f.length >= 10 ? Integer.parseInt(f[7]) : catchM,
                        f.length >= 10 ? Integer.parseInt(f[8]) : spinM,
                        f.length >= 10 ? Integer.parseInt(f[9]) : speed, distance));
                }
            }
        } catch (IllegalArgumentException invalid) {
            steps.clear();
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
