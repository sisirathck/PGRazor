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

    static final class Step {
        final String id;
        final int dailyMask, count, catchM, spinM, speed;
        final boolean loop;

        Step(int mask, int count, boolean loop, int catchM, int spinM, int speed) {
            this(java.util.UUID.randomUUID().toString(), mask, count, loop, catchM, spinM, speed);
        }

        Step(String id, int mask, int count, boolean loop, int catchM, int spinM, int speed) {
            if (!id.matches("[a-zA-Z0-9-]{1,48}")) throw new IllegalArgumentException("Invalid activity id");
            this.id = id;
            if (mask < 0 || mask > 511 || count < 1 || count > 500 || catchM < -1 || catchM > 50
                    || spinM < -1 || spinM > 80 || speed < -1 || speed > 30 || (mask != 0 && loop))
                throw new IllegalArgumentException("Invalid activity settings");
            this.dailyMask = mask;
            this.count = count;
            this.loop = loop;
            this.catchM = catchM;
            this.spinM = spinM;
            this.speed = speed;
        }

        boolean daily() { return dailyMask != 0; }
        String title() { return daily() ? "EZ Button Dailies" : "Auto-walk"; }

        String encode() {
            return dailyMask + "," + count + "," + (loop ? 1 : 0) + "," + catchM + "," + spinM + "," + speed + "," + id;
        }
    }

    static List<Step> read(Properties p) {
        List<Step> steps = new ArrayList<>();
        String value = p == null ? "" : p.getProperty(KEY, "");
        if (value.isEmpty()) return steps;
        try {
            for (String row : value.split(";", -1)) {
                String[] f = row.split(",", -1);
                if (steps.size() >= LIMIT || (f.length != 6 && f.length != 7) || !("0".equals(f[2]) || "1".equals(f[2])))
                    throw new IllegalArgumentException();
                steps.add(new Step(f.length == 7 ? f[6] : "legacy-" + steps.size(), Integer.parseInt(f[0]), Integer.parseInt(f[1]), "1".equals(f[2]),
                    Integer.parseInt(f[3]), Integer.parseInt(f[4]), Integer.parseInt(f[5])));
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
