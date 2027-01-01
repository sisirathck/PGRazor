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
        DAILIES("ez_dailies", "EZ Button Dailies", "Selected daily tasks", 1, 1),
        SET("activity_set", "Activity Set", "Set passes", 1, AutomationManagerPreferences.MAX_CYCLES),
        ARCHIVED("archived_activity", "Archived activity", "", 1, 1);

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
        final boolean runOnce;
        final List<Step> children;
        final boolean imported;
        private final Map<String, String> controllerOptions;
        private final String archivedTitle;

        Step(String id, Kind kind, int count, int dailyMask) {
            this(id, kind, count, dailyMask, "");
        }

        Step(String id, Kind kind, int count, int dailyMask, String config) {
            this(id, kind, count, dailyMask, config, false, Collections.emptyList());
        }

        private Step(String id, Kind kind, int count, int dailyMask, String config,
                     boolean runOnce, List<Step> children) {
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
            if ((kind == Kind.SET) != !children.isEmpty() || children.size() > LIMIT)
                throw new IllegalArgumentException("Activity Sets need 1–" + LIMIT + " activities");
            for (Step child : children) {
                if (child.kind == Kind.SET) throw new IllegalArgumentException("Activity Sets cannot be nested");
            }
            this.id = id;
            this.kind = kind;
            this.count = count;
            this.dailyMask = dailyMask;
            this.config = config == null ? "" : config;
            this.runOnce = runOnce;
            this.children = Collections.unmodifiableList(new ArrayList<>(children));
            controllerOptions = decodeConfig(this.config);
            imported = controllerOptions.remove("archivedRow") != null;
            archivedTitle = controllerOptions.remove("archivedKind");
        }

        static Step create(Kind kind) {
            return new Step(UUID.randomUUID().toString(), kind, kind.defaultCount, 0, "");
        }

        static Step walk(int pois) {
            return new Step(UUID.randomUUID().toString(), Kind.WALK, pois, 0, "");
        }

        static Step set(int passes, List<Step> children) {
            return set(UUID.randomUUID().toString(), passes, children);
        }

        static Step set(String id, int passes, List<Step> children) {
            return new Step(id, Kind.SET, passes, 0, "", false, children);
        }

        Step withChildren(List<Step> updated) {
            return new Step(id, kind, count, dailyMask, config, runOnce, updated);
        }

        Step withRunOnce(boolean value) {
            return new Step(id, kind, count, dailyMask, config, value, children);
        }

        Step duplicate() {
            List<Step> copies = new ArrayList<>();
            for (Step child : children) copies.add(child.duplicate());
            return new Step(UUID.randomUUID().toString(), kind, count, dailyMask, config, runOnce, copies);
        }

        Step withCount(int newCount) {
            return withCountAndConfig(newCount, config);
        }

        Step withConfig(String newConfig) {
            return withCountAndConfig(count, newConfig);
        }

        Step withCountAndConfig(int newCount, String newConfig) {
            String archived = decodeConfig(config).get("archivedRow");
            if (archived != null) {
                Properties updated = new Properties();
                updated.putAll(decodeConfig(newConfig));
                updated.setProperty("archivedRow", archived);
                newConfig = encodeConfig(updated);
            }
            return new Step(id, kind, newCount, dailyMask, newConfig, runOnce, children);
        }

        Step withDailyMask(int mask) {
            return new Step(id, kind, count, mask, config, runOnce, children);
        }

        Properties configProperties() {
            Properties props = new Properties();
            props.putAll(controllerOptions);
            return props;
        }

        boolean hasOptions() { return !controllerOptions.isEmpty(); }

        String typeId() { return kind.id; }
        String title() {
            return archivedTitle == null ? kind.title : archivedTitle;
        }

        String summary() {
            switch (kind) {
                case SET:
                    return count + (count == 1 ? " pass" : " passes") + " · "
                        + children.size() + (children.size() == 1 ? " activity" : " activities");
                case ARCHIVED:
                    return "Unavailable in this version · archived settings retained";
                case WALK: {
                    String base = count + (count == 1 ? " POI" : " POIs");
                    if (hasOptions()) {
                        StepBoostPreferences b = new StepBoostPreferences();
                        b.read(configProperties());
                        String bs = b.summary();
                        if (!bs.isEmpty()) return base + " · " + bs;
                    }
                    return base;
                }
                case ROUTE: {
                    AutoRoutePreferences p = new AutoRoutePreferences();
                    if (hasOptions()) p.read(configProperties());
                    else p.maxRoutes = count;
                    return p.summary();
                }
                case GYM: {
                    AutoGymPreferences p = new AutoGymPreferences();
                    if (hasOptions()) p.read(configProperties());
                    String p1 = "P1: max " + p.maxPlaceDefenders;
                    String coin = p.skipOnCoinCap ? " · skip ≥50 coins" : "";
                    if (p.freeNeutralOnly) return p1 + " · free/neutral only" + coin;
                    return p1 + " · P2: keep " + count + (count == 1 ? " defender" : " defenders") + coin;
                }
                case RAID: {
                    AutoRaidPreferences p = new AutoRaidPreferences();
                    if (hasOptions()) p.read(configProperties());
                    else p.maxRaids = count;
                    String tiers = AutoRaidPreferences.tierSummary(p.tierMask);
                    String move = p.walk ? "Walk" : "Teleport";
                    String extra = p.idleSkipSeconds > 0 ? " · skip " + p.idleSkipSeconds + "s" : "";
                    if (p.returnToStart) extra += " · return";
                    return count + (count == 1 ? " raid · " : " raids · ") + tiers + " · " + move + extra;
                }
                case ROCKET: {
                    AutoRocketPreferences p = new AutoRocketPreferences();
                    if (hasOptions()) p.read(configProperties());
                    else p.maxBattles = count;
                    String target = p.targets == AutoRocketPreferences.TARGETS_GRUNTS_AND_LEADERS ? "Grunts+Leaders" : "Grunts";
                    String move = p.walk ? "Walk" : "Teleport";
                    String extra = p.idleSkipSeconds > 0 ? " · skip " + p.idleSkipSeconds + "s" : "";
                    if (p.stopOnShiny) extra += " · stop shiny";
                    return count + (count == 1 ? " battle · " : " battles · ") + target + " · " + move + extra;
                }
                case MAX: {
                    AutoMaxPreferences p = new AutoMaxPreferences();
                    if (hasOptions()) p.read(configProperties());
                    else p.maxBattles = count;
                    String tiers = AutoMaxPreferences.tierSummary(p.tierMask);
                    String move = p.walk ? "Walk" : "Teleport";
                    String extra = p.idleSkipSeconds > 0 ? " · skip " + p.idleSkipSeconds + "s" : "";
                    if (p.stopWhenOutOfMp) extra += " · stop low MP";
                    return count + (count == 1 ? " battle · " : " battles · ") + tiers + " · " + move + extra;
                }
                case SNIPER: {
                    ShundoSniperPreferences p = new ShundoSniperPreferences();
                    if (hasOptions()) p.read(configProperties());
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
            if (kind == Kind.SET) {
                Properties group = new Properties();
                group.setProperty("children", encodeSteps(children));
                return id + "," + kind.id + "," + count + "," + (runOnce ? 1 : 0) + "," + encodeConfig(group);
            }
            String base = id + "," + kind.id + "," + count + "," + dailyMask;
            if (runOnce) {
                Properties options = configProperties();
                options.setProperty("amRunOnce", "true");
                return base + "," + encodeConfig(options);
            }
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
        String raw = properties == null ? "" : properties.getProperty(KEY, "");
        return raw.isEmpty() ? new ArrayList<>() : decodeSteps(raw, ";", true);
    }

    private static List<Step> decodeSteps(String value, String separator, boolean allowSets) {
        List<Step> steps = new ArrayList<>();
        for (String row : value.split(separator, -1)) {
            if (steps.size() == LIMIT) break;
            String fallbackId = "legacy-" + steps.size();
            try {
                if (row.startsWith("S:") && allowSets) {
                    String[] parts = row.split(":", 4);
                    boolean once = row.endsWith("#1");
                    String children = once ? parts[3].substring(0, parts[3].length() - 2) : parts[3];
                    steps.add(new Step(parts[1], Kind.SET, Integer.parseInt(parts[2]), 0, "", once,
                        decodeSteps(children, "/", false)));
                } else if (row.startsWith("I:")) {
                    String[] parts = row.split(":", 3);
                    steps.add(archived(parts[1], "Use consumables", row).withRunOnce(row.endsWith("!1")));
                } else {
                    String[] fields = row.split(",", -1);
                    if (fields.length >= 6) steps.add(decodeLegacy(row, fallbackId));
                    else steps.add(decodeCurrent(fields, allowSets));
                }
            } catch (IllegalArgumentException | IndexOutOfBoundsException invalid) {
                // Keep unrecognized rows available for inspection or export, alongside intact siblings.
                steps.add(archived(fallbackId, "Unreadable activity", row));
            }
        }
        return steps;
    }

    private static Step decodeCurrent(String[] fields, boolean allowSets) {
        if (fields.length != 4 && fields.length != 5) throw new IllegalArgumentException("Bad row length");
        Kind kind = Kind.fromId(fields[1]);
        int count = Integer.parseInt(fields[2]), flags = Integer.parseInt(fields[3]);
        String config = fields.length == 5 ? fields[4] : "";
        if (kind == Kind.SET) {
            String children = decodeConfig(config).get("children");
            if (!allowSets || children == null || children.isEmpty() || (flags != 0 && flags != 1))
                throw new IllegalArgumentException("Invalid Activity Set");
            return new Step(fields[0], kind, count, 0, "", flags == 1, decodeSteps(children, ";", false));
        }
        boolean once = "true".equals(decodeConfig(config).get("amRunOnce"));
        if (once) {
            Map<String, String> options = decodeConfig(config);
            options.remove("amRunOnce");
            Properties remaining = new Properties();
            remaining.putAll(options);
            config = encodeConfig(remaining);
        }
        return new Step(fields[0], kind, count, flags, config).withRunOnce(once);
    }

    private static Step decodeLegacy(String raw, String fallbackId) {
        boolean once = raw.endsWith("!1");
        String[] fields = (once ? raw.substring(0, raw.length() - 2) : raw).split(",", -1);
        int length = fields.length;
        if (!(length == 6 || length == 7 || (length >= 10 && length <= 16))
                || !("0".equals(fields[2]) || "1".equals(fields[2])))
            throw new IllegalArgumentException("Bad archived row");
        int mask = Integer.parseInt(fields[0]);
        String id = length >= 7 ? fields[6] : fallbackId;
        String kindId = length >= 11 ? fields[10] : mask == 0 ? Kind.WALK.id : Kind.DAILIES.id;
        Kind kind;
        switch (kindId) {
            case "route_map": kind = Kind.ROUTE; break;
            case "shiny_sniper": kind = Kind.SNIPER; break;
            case "break": return archived(id, "Break", raw).withRunOnce(once);
            case "shiny_scanner": return archived(id, "Shiny Scanner", raw).withRunOnce(once);
            default: kind = Kind.fromId(kindId); break;
        }
        Properties options = new Properties();
        options.setProperty("archivedRow", raw);
        if (length >= 14) {
            for (String pair : fields[13].split("&")) {
                int split = pair.indexOf('=');
                if (split > 0) options.setProperty(pair.substring(0, split), pair.substring(split + 1).replace('~', ','));
            }
        }
        int count = Integer.parseInt(fields[1]);
        if (count < 1) throw new IllegalArgumentException("Invalid archived count");
        if (kind == Kind.ROUTE) options.setProperty("routeStepMaxRoutes", String.valueOf(Math.min(count, kind.maxCount)));
        if (kind == Kind.SNIPER) {
            options.setProperty("sniperStepExitMode", "1");
            options.setProperty("sniperStepMaxMinutes", String.valueOf(Math.min(count, ShundoSniperPreferences.MINUTES_MAX)));
            options.setProperty("sniperStepReturnToStart", Boolean.toString(length >= 16 && "1".equals(fields[15])));
            count = kind.defaultCount;
        }
        if (kind == Kind.GYM) count = kind.defaultCount; // Archived count was gyms visited, not P2 defenders.
        return new Step(id, kind, Math.min(count, kind.maxCount), mask, encodeConfig(options)).withRunOnce(once);
    }

    private static Step archived(String id, String title, String raw) {
        Properties options = new Properties();
        options.setProperty("archivedKind", title);
        options.setProperty("archivedRow", raw);
        return new Step(id, Kind.ARCHIVED, 1, 0, encodeConfig(options));
    }

    static boolean hasKey(Properties properties) {
        return properties != null && properties.getProperty(KEY) != null;
    }

    static void write(Properties properties, List<Step> steps) {
        if (properties == null) return;
        properties.setProperty(KEY, steps == null ? "" : encodeSteps(steps));
    }

    private static String encodeSteps(List<Step> steps) {
        StringBuilder out = new StringBuilder();
        for (Step step : steps) {
            if (out.length() > 0) out.append(';');
            out.append(step.encode());
        }
        return out.toString();
    }

    static List<Step> defaultPlan(int walkPois) {
        int clamped = Math.max(1, Math.min(AutoWalkPlanner.MAX_STOPS, walkPois));
        return Collections.singletonList(Step.walk(clamped));
    }
}
