package dev.pgrazor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

/** Ordered Automation Manager activity plan. Pure Java (no Android imports). */
final class AutomationManagerPlan {
    static final String KEY = "automationManagerActivities";
    static final int LIMIT = 32;

    private AutomationManagerPlan() {}

    enum Kind {
        WALK("auto_walk", "Auto-walk", "Number of POIs", 150, AutoWalkPlanner.MAX_STOPS),
        GYM("auto_gym", "Auto Gym", "Target defenders (P2)", 5, AutoGymPreferences.TARGET_DEFENDERS_MAX),
        RESEARCH("research", "Research", "Auto-claim & task settings", 1, 1),
        GIFTS("gifts", "Send & Open Gifts", "Send available, open received", 1, 1),
        DAILIES("ez_dailies", "EZ Button Dailies", "Selected daily tasks", 1, 1);

        final String id;
        final String title;
        final String quantity;
        final int defaultCount;
        final int maxCount;

        Kind(String id, String title, String quantity, int defaultCount, int maxCount) {
            this.id = id;
            this.title = title;
            this.quantity = quantity;
            this.defaultCount = defaultCount;
            this.maxCount = maxCount;
        }

        static Kind fromId(String id) {
            for (Kind kind : values()) {
                if (kind.id.equals(id)) return kind;
            }
            throw new IllegalArgumentException("Unknown activity: " + id);
        }
    }

    static final class Step {
        final String id;
        final Kind kind;
        final int count;
        final int dailyMask;

        Step(String id, Kind kind, int count, int dailyMask) {
            if (id == null || !id.matches("[a-zA-Z0-9-]{1,48}")) {
                throw new IllegalArgumentException("Invalid activity id");
            }
            if (kind == null) {
                throw new IllegalArgumentException("Activity kind required");
            }
            if (count < 1 || count > kind.maxCount) {
                throw new IllegalArgumentException("Invalid activity count: " + count);
            }
            if (dailyMask < 0 || dailyMask > 511 || (dailyMask != 0 && kind != Kind.DAILIES)) {
                throw new IllegalArgumentException("Invalid daily mask: " + dailyMask);
            }
            this.id = id;
            this.kind = kind;
            this.count = count;
            this.dailyMask = dailyMask;
        }

        static Step create(Kind kind) {
            return new Step(UUID.randomUUID().toString(), kind, kind.defaultCount, 0);
        }

        static Step walk(int pois) {
            return new Step(UUID.randomUUID().toString(), Kind.WALK, pois, 0);
        }

        Step withCount(int newCount) {
            return new Step(id, kind, newCount, dailyMask);
        }

        String typeId() { return kind.id; }
        String title() { return kind.title; }

        String summary() {
            switch (kind) {
                case WALK:
                    return count + (count == 1 ? " POI" : " POIs");
                case GYM:
                    return "P1: free slots · P2: keep " + count + (count == 1 ? " defender" : " defenders");
                case RESEARCH:
                    return "Uses Research checkboxes";
                case GIFTS:
                    return "Send available, then open";
                case DAILIES:
                    if (dailyMask == 0) return "Saved EZ daily checklist";
                    int total = Integer.bitCount(dailyMask);
                    return total + (total == 1 ? " daily task" : " daily tasks");
                default:
                    return kind.quantity;
            }
        }

        String encode() {
            return id + "," + kind.id + "," + count + "," + dailyMask;
        }
    }

    static List<Step> read(Properties properties) {
        List<Step> steps = new ArrayList<>();
        if (properties == null) return steps;
        String raw = properties.getProperty(KEY);
        if (raw == null) return steps;
        if (raw.isEmpty()) return steps;
        try {
            for (String row : raw.split(";", -1)) {
                if (steps.size() >= LIMIT) break;
                String[] parts = row.split(",", -1);
                if (parts.length != 4) throw new IllegalArgumentException("Bad row length");
                steps.add(new Step(
                    parts[0],
                    Kind.fromId(parts[1]),
                    Integer.parseInt(parts[2]),
                    Integer.parseInt(parts[3])
                ));
            }
        } catch (IllegalArgumentException invalid) {
            steps.clear();
        }
        return steps;
    }

    static boolean hasKey(Properties properties) {
        return properties != null && properties.getProperty(KEY) != null;
    }

    static void write(Properties properties, List<Step> steps) {
        if (properties == null) return;
        StringBuilder out = new StringBuilder();
        if (steps != null) {
            for (Step step : steps) {
                if (out.length() > 0) out.append(';');
                out.append(step.encode());
            }
        }
        properties.setProperty(KEY, out.toString());
    }

    static List<Step> defaultPlan(int walkPois) {
        int clamped = Math.max(1, Math.min(AutoWalkPlanner.MAX_STOPS, walkPois));
        return Collections.singletonList(Step.walk(clamped));
    }
}
