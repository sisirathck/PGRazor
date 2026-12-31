package dev.pgrazor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

/** Ordered Automation Manager activity plan. Pure Java (no Android imports). */
final class AutomationManagerPlan {
    static final String KEY = "automationManagerActivities";
    static final int LIMIT = 32;

    private AutomationManagerPlan() {}

    enum Kind {
        WALK("auto_walk", "Auto-walk", "Number of POIs", 150, AutoWalkPlanner.MAX_STOPS),
        ROUTE("auto_route", "Auto Route", "Number of routes", AutoRoutePreferences.MAX_ROUTES_DEFAULT, AutoRoutePreferences.MAX_ROUTES_MAX),
        GYM("auto_gym", "Auto Gym", "Target defenders (P2)", 5, AutoGymPreferences.TARGET_DEFENDERS_MAX),
        RAID("auto_raid", "Auto-Raid", "Max raids", AutoRaidPreferences.MAX_RAIDS_DEFAULT, AutoRaidPreferences.MAX_RAIDS_MAX),
        ROCKET("auto_rocket", "Auto Rocket", "Max battles", AutoRocketPreferences.MAX_BATTLES_DEFAULT, AutoRocketPreferences.MAX_BATTLES_MAX),
        MAX("auto_max", "Auto Max", "Max battles", AutoMaxPreferences.MAX_BATTLES_DEFAULT, AutoMaxPreferences.MAX_BATTLES_MAX),
        SNIPER("shundo_sniper", "Shiny Sniper", "Target shinies", ShundoSniperPreferences.TARGET_DEFAULT, ShundoSniperPreferences.TARGET_MAX),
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
        final String config;

        Step(String id, Kind kind, int count, int dailyMask) {
            this(id, kind, count, dailyMask, "");
        }

        Step(String id, Kind kind, int count, int dailyMask, String config) {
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
            this.config = config == null ? "" : config;
        }

        static Step create(Kind kind) {
            return new Step(UUID.randomUUID().toString(), kind, kind.defaultCount, 0, "");
        }

        static Step walk(int pois) {
            return new Step(UUID.randomUUID().toString(), Kind.WALK, pois, 0, "");
        }

        Step withCount(int newCount) {
            return new Step(id, kind, newCount, dailyMask, config);
        }

        Step withConfig(String newConfig) {
            return new Step(id, kind, count, dailyMask, newConfig);
        }

        Step withCountAndConfig(int newCount, String newConfig) {
            return new Step(id, kind, newCount, dailyMask, newConfig);
        }

        Properties configProperties() {
            Properties props = new Properties();
            for (Map.Entry<String, String> entry : decodeConfig(config).entrySet()) {
                props.setProperty(entry.getKey(), entry.getValue());
            }
            return props;
        }

        String typeId() { return kind.id; }
        String title() { return kind.title; }

        String summary() {
            switch (kind) {
                case WALK: {
                    String base = count + (count == 1 ? " POI" : " POIs");
                    if (!config.isEmpty()) {
                        StepBoostPreferences b = new StepBoostPreferences();
                        b.read(configProperties());
                        String bs = b.summary();
                        if (!bs.isEmpty()) return base + " · " + bs;
                    }
                    return base;
                }
                case ROUTE: {
                    AutoRoutePreferences p = new AutoRoutePreferences();
                    if (!config.isEmpty()) p.read(configProperties());
                    else p.maxRoutes = count;
                    return p.summary();
                }
                case GYM:
                    return "P1: free slots · P2: keep " + count + (count == 1 ? " defender" : " defenders");
                case RAID: {
                    AutoRaidPreferences p = new AutoRaidPreferences();
                    if (!config.isEmpty()) p.read(configProperties());
                    else p.maxRaids = count;
                    String tiers = AutoRaidPreferences.tierSummary(p.tierMask);
                    String move = p.walk ? "Walk" : "Teleport";
                    String extra = p.idleSkipSeconds > 0 ? " · skip " + p.idleSkipSeconds + "s" : "";
                    if (p.returnToStart) extra += " · return";
                    return count + (count == 1 ? " raid · " : " raids · ") + tiers + " · " + move + extra;
                }
                case ROCKET: {
                    AutoRocketPreferences p = new AutoRocketPreferences();
                    if (!config.isEmpty()) p.read(configProperties());
                    else p.maxBattles = count;
                    String target = p.targets == AutoRocketPreferences.TARGETS_GRUNTS_AND_LEADERS ? "Grunts+Leaders" : "Grunts";
                    String move = p.walk ? "Walk" : "Teleport";
                    String extra = p.idleSkipSeconds > 0 ? " · skip " + p.idleSkipSeconds + "s" : "";
                    if (p.stopOnShiny) extra += " · stop shiny";
                    return count + (count == 1 ? " battle · " : " battles · ") + target + " · " + move + extra;
                }
                case MAX: {
                    AutoMaxPreferences p = new AutoMaxPreferences();
                    if (!config.isEmpty()) p.read(configProperties());
                    else p.maxBattles = count;
                    String tiers = AutoMaxPreferences.tierSummary(p.tierMask);
                    String move = p.walk ? "Walk" : "Teleport";
                    String extra = p.idleSkipSeconds > 0 ? " · skip " + p.idleSkipSeconds + "s" : "";
                    if (p.stopWhenOutOfMp) extra += " · stop low MP";
                    return count + (count == 1 ? " battle · " : " battles · ") + tiers + " · " + move + extra;
                }
                case SNIPER: {
                    ShundoSniperPreferences p = new ShundoSniperPreferences();
                    if (!config.isEmpty()) p.read(configProperties());
                    else p.targetShinies = count;
                    return p.summary();
                }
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
            String base = id + "," + kind.id + "," + count + "," + dailyMask;
            return config.isEmpty() ? base : base + "," + config;
        }
    }

    static String encodeConfig(Properties props) {
        if (props == null || props.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        List<String> keys = new ArrayList<>();
        for (String name : props.stringPropertyNames()) keys.add(name);
        Collections.sort(keys);
        for (String key : keys) {
            if (out.length() > 0) out.append('&');
            out.append(escapeConfig(key)).append('=').append(escapeConfig(props.getProperty(key, "")));
        }
        return out.toString();
    }

    static Map<String, String> decodeConfig(String encoded) {
        Map<String, String> map = new LinkedHashMap<>();
        if (encoded == null || encoded.isEmpty()) return map;
        for (String pair : encoded.split("&", -1)) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            map.put(unescapeConfig(pair.substring(0, eq)), unescapeConfig(pair.substring(eq + 1)));
        }
        return map;
    }

    private static String escapeConfig(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '%' || c == ',' || c == ';' || c == '=' || c == '&' || c < 0x20) {
                String hex = Integer.toHexString(c).toUpperCase(java.util.Locale.ROOT);
                out.append('%');
                if (hex.length() < 2) out.append('0');
                out.append(hex);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static String unescapeConfig(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '%' && i + 2 < value.length()) {
                try {
                    out.append((char) Integer.parseInt(value.substring(i + 1, i + 3), 16));
                    i += 2;
                    continue;
                } catch (NumberFormatException ignored) {}
            }
            out.append(c);
        }
        return out.toString();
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
                if (parts.length != 4 && parts.length != 5) throw new IllegalArgumentException("Bad row length");
                steps.add(new Step(
                    parts[0],
                    Kind.fromId(parts[1]),
                    Integer.parseInt(parts[2]),
                    Integer.parseInt(parts[3]),
                    parts.length == 5 ? parts[4] : ""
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
