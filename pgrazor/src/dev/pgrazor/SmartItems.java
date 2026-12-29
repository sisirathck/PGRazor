package dev.pgrazor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * Clamped Priority Overflow item recycler & boost reserve config for PGRazor.
 *
 * <p>Scales automatically across starter bags (350), level-up rewards (up to 1,100 free),
 * and PokéCoin upgrades (up to 13,250+) without wasting empty buckets.
 */
final class SmartItems {
    // --- Rule Encoding (backward-compatible with existing Properties) ---
    static final int RULE_AUTO = 0;          // Managed by clamped priority overflow
    static final int RULE_KEEP_ALL = 1001;   // Never recycle (protected)
    static final int MAX_FIXED_COUNT = 50_000;

    static int encodeFixedCount(int count) {
        int clamped = Math.max(0, Math.min(MAX_FIXED_COUNT, count));
        return -clamped - 1;
    }

    static boolean isFixedRule(int rule) {
        return rule < 0;
    }

    static int decodeFixedCount(int rule) {
        return isFixedRule(rule) ? Math.min(MAX_FIXED_COUNT, -rule - 1) : 0;
    }

    // --- Core Item IDs ---
    static final int ID_POKE_BALL = 1;
    static final int ID_GREAT_BALL = 2;
    static final int ID_ULTRA_BALL = 3;

    static final int ID_POTION = 101;
    static final int ID_SUPER_POTION = 102;
    static final int ID_HYPER_POTION = 103;
    static final int ID_MAX_POTION = 104;

    static final int ID_REVIVE = 201;
    static final int ID_MAX_REVIVE = 202;

    static final int ID_LUCKY_EGG = 301;
    static final int ID_INCENSE = 401;

    static final int ID_LURE_MODULE = 501;
    static final int ID_GLACIAL_LURE = 502;
    static final int ID_MOSSY_LURE = 503;
    static final int ID_MAGNETIC_LURE = 504;
    static final int ID_RAINY_LURE = 505;
    static final int ID_GOLDEN_LURE = 506;

    static final int ID_RAZZ_BERRY = 701;
    static final int ID_NANAB_BERRY = 703;
    static final int ID_PINAP_BERRY = 705;
    static final int ID_GOLDEN_RAZZ = 706;
    static final int ID_POFFIN = 707;
    static final int ID_SILVER_PINAP = 708;
    static final int ID_GOLDEN_NANAB = 709;

    static final int ID_SUN_STONE = 1101;
    static final int ID_KINGS_ROCK = 1102;
    static final int ID_METAL_COAT = 1103;
    static final int ID_DRAGON_SCALE = 1104;
    static final int ID_UP_GRADE = 1105;
    static final int ID_SINNOH_STONE = 1106;
    static final int ID_UNOVA_STONE = 1107;

    static final int ID_FAST_TM = 1201;
    static final int ID_CHARGED_TM = 1202;
    static final int ID_ELITE_FAST_TM = 1203;
    static final int ID_ELITE_CHARGED_TM = 1204;

    static final int ID_RARE_CANDY = 1301;
    static final int ID_RARE_CANDY_XL = 1302;
    static final int ID_STAR_PIECE = 1404;

    // --- Boost Slots (Lucky Egg, Star Piece, Incense) ---
    static final int BOOST_COUNT = 3;
    static final int[] BOOST_IDS = { ID_LUCKY_EGG, ID_STAR_PIECE, ID_INCENSE };
    static final int DEFAULT_BOOST_PERCENT_TENTHS = 30; // 3.0% (tenths of a percent)
    static final int DEFAULT_BOOST_MINIMUM = 10;

    // --- Default Buffer Bounds ---
    static final int DEFAULT_TARGET_PERCENT = 97;
    static final int DEFAULT_MIN_FREE = 15;
    static final int DEFAULT_MAX_FREE = 75;

    // --- UI Groups ---
    static final int GROUP_BALLS = 0, GROUP_BERRIES = 1, GROUP_MEDICINE = 2,
        GROUP_EVOLUTION = 3, GROUP_TMS = 4, GROUP_RARE_CANDY = 5,
        GROUP_BOOSTS = 6, GROUP_OTHER = 7;
    static final String[] GROUP_NAMES = {
        "Poké Balls", "Berries", "Medicine", "Evolution items",
        "TMs", "Rare Candy & XL", "Boosts & Lures", "Other items"
    };

    // --- Properties Keys (preserving existing amItems* / amItem* / amBoost* schema) ---
    private static final String SCHEMA_VERSION = "3";
    private static final String KEY_VERSION = "amItemsVersion";
    private static final String KEY_ENABLED = "amItemsEnabled";
    private static final String KEY_SMART = "amItemsSmart";
    private static final String KEY_TARGET = "amItemsTarget";
    private static final String KEY_MIN_FREE = "amItemsMinimum";
    private static final String KEY_MAX_FREE = "amItemsMaxFree";
    private static final String KEY_PRESET = "amItemsPreset";
    private static final String PREFIX_ITEM_RULE = "amItem";
    private static final String PREFIX_BOOST_LINKED = "amBoostLinked";
    private static final String PREFIX_BOOST_SHARE = "amBoostShare";
    private static final String PREFIX_BOOST_MIN = "amBoostMinimum";

    // --- Catalog (all 38 PGRazor items) ---
    static final ItemDef[] CATALOG = {
        new ItemDef(ID_POKE_BALL, "Poké Ball", GROUP_BALLS, false),
        new ItemDef(ID_GREAT_BALL, "Great Ball", GROUP_BALLS, false),
        new ItemDef(ID_ULTRA_BALL, "Ultra Ball", GROUP_BALLS, false),

        new ItemDef(ID_RAZZ_BERRY, "Razz Berry", GROUP_BERRIES, false),
        new ItemDef(ID_NANAB_BERRY, "Nanab Berry", GROUP_BERRIES, false),
        new ItemDef(ID_PINAP_BERRY, "Pinap Berry", GROUP_BERRIES, false),
        new ItemDef(ID_GOLDEN_RAZZ, "Golden Razz Berry", GROUP_BERRIES, false),
        new ItemDef(ID_SILVER_PINAP, "Silver Pinap Berry", GROUP_BERRIES, false),
        new ItemDef(ID_GOLDEN_NANAB, "Golden Nanab Berry", GROUP_BERRIES, false),

        new ItemDef(ID_POTION, "Potion", GROUP_MEDICINE, false),
        new ItemDef(ID_SUPER_POTION, "Super Potion", GROUP_MEDICINE, false),
        new ItemDef(ID_HYPER_POTION, "Hyper Potion", GROUP_MEDICINE, false),
        new ItemDef(ID_MAX_POTION, "Max Potion", GROUP_MEDICINE, false),
        new ItemDef(ID_REVIVE, "Revive", GROUP_MEDICINE, false),
        new ItemDef(ID_MAX_REVIVE, "Max Revive", GROUP_MEDICINE, false),

        new ItemDef(ID_SUN_STONE, "Sun Stone", GROUP_EVOLUTION, false),
        new ItemDef(ID_KINGS_ROCK, "King's Rock", GROUP_EVOLUTION, false),
        new ItemDef(ID_METAL_COAT, "Metal Coat", GROUP_EVOLUTION, false),
        new ItemDef(ID_DRAGON_SCALE, "Dragon Scale", GROUP_EVOLUTION, false),
        new ItemDef(ID_UP_GRADE, "Up-Grade", GROUP_EVOLUTION, false),
        new ItemDef(ID_SINNOH_STONE, "Sinnoh Stone", GROUP_EVOLUTION, false),
        new ItemDef(ID_UNOVA_STONE, "Unova Stone", GROUP_EVOLUTION, false),

        new ItemDef(ID_FAST_TM, "Fast TM", GROUP_TMS, false),
        new ItemDef(ID_CHARGED_TM, "Charged TM", GROUP_TMS, false),
        new ItemDef(ID_ELITE_FAST_TM, "Elite Fast TM", GROUP_TMS, true),
        new ItemDef(ID_ELITE_CHARGED_TM, "Elite Charged TM", GROUP_TMS, true),

        // Both Rare Candy variants protected by default so Pass 3 can never discard them.
        new ItemDef(ID_RARE_CANDY, "Rare Candy", GROUP_RARE_CANDY, true),
        new ItemDef(ID_RARE_CANDY_XL, "Rare Candy XL", GROUP_RARE_CANDY, true),

        // Boosts, Incense & Lures protected by default.
        new ItemDef(ID_LUCKY_EGG, "Lucky Egg", GROUP_BOOSTS, true),
        new ItemDef(ID_STAR_PIECE, "Star Piece", GROUP_BOOSTS, true),
        new ItemDef(ID_INCENSE, "Incense", GROUP_BOOSTS, true),
        new ItemDef(ID_POFFIN, "Poffin", GROUP_BOOSTS, true),
        new ItemDef(ID_LURE_MODULE, "Lure Module", GROUP_BOOSTS, true),
        new ItemDef(ID_GLACIAL_LURE, "Glacial Lure Module", GROUP_BOOSTS, true),
        new ItemDef(ID_MOSSY_LURE, "Mossy Lure Module", GROUP_BOOSTS, true),
        new ItemDef(ID_MAGNETIC_LURE, "Magnetic Lure Module", GROUP_BOOSTS, true),
        new ItemDef(ID_RAINY_LURE, "Rainy Lure Module", GROUP_BOOSTS, true),
        new ItemDef(ID_GOLDEN_LURE, "Golden Lure Module", GROUP_BOOSTS, true),
    };

    private static final Map<Integer, ItemDef> CATALOG_BY_ID;

    static {
        Map<Integer, ItemDef> byId = new HashMap<>(CATALOG.length * 2);
        for (ItemDef def : CATALOG) byId.put(def.id, def);
        CATALOG_BY_ID = Collections.unmodifiableMap(byId);
    }

    static String displayName(int id, String fallback) {
        ItemDef def = CATALOG_BY_ID.get(id);
        return def != null ? def.name : (fallback == null || fallback.isEmpty() ? "Item " + id : fallback);
    }

    static int groupOf(int id) {
        ItemDef def = CATALOG_BY_ID.get(id);
        return def != null ? def.group : GROUP_OTHER;
    }

    static final class ItemDef {
        final int id;
        final String name;
        final int group;
        final boolean defaultProtected;

        ItemDef(int id, String name, int group, boolean defaultProtected) {
            this.id = id;
            this.name = name;
            this.group = group;
            this.defaultProtected = defaultProtected;
        }
    }

    /**
     * Scaling curve for a managed item.
     * priority: 1 (evict first) .. 99 (evict last)
     * softShareTenths: -1 means unbounded sink (fills remaining bag space).
     */
    static final class Policy {
        final int priority;
        final int softShareTenths;    // 0..1000, or -1 for unbounded sink
        final int softMin;
        final int softMax;
        final int reserveShareTenths; // 0..1000
        final int reserveMin;
        final int reserveMax;

        Policy(
                int priority,
                int softShareTenths, int softMin, int softMax,
                int reserveShareTenths, int reserveMin, int reserveMax) {
            this.priority = priority;
            this.softShareTenths = softShareTenths;
            this.softMin = softMin;
            this.softMax = softMax;
            this.reserveShareTenths = reserveShareTenths;
            this.reserveMin = reserveMin;
            this.reserveMax = reserveMax;
        }

        static Policy filler(int priority) {
            return new Policy(priority, 0, 0, 0, 0, 0, 0);
        }

        static Policy sink(int priority, int reserveShareTenths, int reserveMin, int reserveMax) {
            return new Policy(priority, -1, 0, Integer.MAX_VALUE, reserveShareTenths, reserveMin, reserveMax);
        }

        int computeSoftCap(int budget) {
            if (softShareTenths < 0) return Integer.MAX_VALUE;
            if (softShareTenths == 0 && softMin == 0) return 0;
            int scaled = (int) (((long) budget * softShareTenths) / 1000L);
            return Math.min(softMax, Math.max(softMin, scaled));
        }

        int computeReserve(int budget) {
            if (reserveShareTenths <= 0 && reserveMin <= 0) return 0;
            int scaled = (int) (((long) budget * reserveShareTenths) / 1000L);
            return Math.min(reserveMax, Math.max(reserveMin, scaled));
        }
    }

    enum Preset {
        BALANCED("Balanced"),
        CATCH_FOCUSED("Catch focused"),
        RAID_FOCUSED("Raid focused"),
        ROCKET_GYM("Rocket / Gym"),
        BERRY_FARMING("Berry farming");

        final String label;

        Preset(String label) {
            this.label = label;
        }

        static Preset fromName(String raw) {
            if (raw == null) return BALANCED;
            String normalized = raw.trim().toUpperCase(Locale.ROOT);
            for (Preset preset : values()) {
                if (preset.name().equals(normalized) || preset.label.toUpperCase(Locale.ROOT).equals(normalized)) {
                    return preset;
                }
            }
            return BALANCED;
        }

        static String[] labels() {
            Preset[] all = values();
            String[] out = new String[all.length];
            for (int i = 0; i < all.length; i++) out[i] = all[i].label;
            return out;
        }

        Map<Integer, Policy> buildPolicies() {
            Map<Integer, Policy> p = new HashMap<>(32);

            // Top Tier: Max Revive & Max Potion (Rare Candy is protected by default)
            p.put(ID_MAX_REVIVE,    new Policy(92, 120, 25, 350,  60, 15, 120));
            p.put(ID_MAX_POTION,    new Policy(90, 120, 25, 350,  60, 15, 120));

            // High-Value Berries
            p.put(ID_GOLDEN_RAZZ,   new Policy(88, 100, 20, 400,  40, 10, 100));
            p.put(ID_SILVER_PINAP,  new Policy(86,  80, 15, 300,  30,  5,  75));

            // Core Balls (Unbounded Sinks)
            p.put(ID_ULTRA_BALL,    Policy.sink(84, 150, 25, 500));
            p.put(ID_POKE_BALL,     Policy.sink(80, 200, 40, 600));
            p.put(ID_GREAT_BALL,    Policy.sink(72,  50, 10, 150));

            // Utility Berries & TMs
            p.put(ID_PINAP_BERRY,   new Policy(65,  60, 15, 150,  20,  5,  40));
            p.put(ID_CHARGED_TM,    new Policy(60,  25, 10, 100,  10,  5,  30));
            p.put(ID_FAST_TM,       new Policy(55,  15,  6,  50,   5,  3,  15));

            // Secondary Medicine (auto-dropped to filler once Max medicine meets reserve)
            p.put(ID_HYPER_POTION,  new Policy(50,  60, 10,  80,  20,  5,  25));
            p.put(ID_REVIVE,        new Policy(45,  60, 10,  80,  20,  5,  25));

            // Evolution Stones
            p.put(ID_SINNOH_STONE,  new Policy(44,   5,  3,  15,   0,  2,   5));
            p.put(ID_UNOVA_STONE,   new Policy(42,   5,  3,  15,   0,  2,   5));
            p.put(ID_SUN_STONE,     new Policy(40,   3,  2,  10,   0,  1,   3));
            p.put(ID_KINGS_ROCK,    new Policy(40,   3,  2,  10,   0,  1,   3));
            p.put(ID_METAL_COAT,    new Policy(40,   3,  2,  10,   0,  1,   3));
            p.put(ID_DRAGON_SCALE,  new Policy(40,   3,  2,  10,   0,  1,   3));
            p.put(ID_UP_GRADE,      new Policy(40,   3,  2,  10,   0,  1,   3));

            // Low-Priority Filler
            p.put(ID_RAZZ_BERRY,    new Policy(35,  30,  0,  30,   0,  0,   0));
            p.put(ID_SUPER_POTION,  Policy.filler(25));
            p.put(ID_POTION,        Policy.filler(20));
            p.put(ID_NANAB_BERRY,   Policy.filler(15));
            p.put(ID_GOLDEN_NANAB,  Policy.filler(10));

            switch (this) {
                case CATCH_FOCUSED:
                    p.put(ID_POKE_BALL,    Policy.sink(89, 250, 60, 800));
                    p.put(ID_ULTRA_BALL,   Policy.sink(87, 180, 30, 600));
                    p.put(ID_MAX_REVIVE,   new Policy(85,  80, 15, 200,  40, 10,  60));
                    p.put(ID_MAX_POTION,   new Policy(83,  80, 15, 200,  40, 10,  60));
                    break;

                case RAID_FOCUSED:
                    p.put(ID_MAX_REVIVE,   new Policy(94, 200, 40, 500, 100, 25, 200));
                    p.put(ID_MAX_POTION,   new Policy(93, 200, 40, 500, 100, 25, 200));
                    p.put(ID_GOLDEN_RAZZ,  new Policy(91, 150, 30, 500,  60, 15, 150));
                    p.put(ID_POKE_BALL,    Policy.sink(74, 100, 20, 300));
                    break;

                case ROCKET_GYM:
                    p.put(ID_MAX_REVIVE,   new Policy(94, 180, 35, 450,  90, 20, 160));
                    p.put(ID_MAX_POTION,   new Policy(93, 180, 35, 450,  90, 20, 160));
                    p.put(ID_HYPER_POTION, new Policy(62,  80, 15, 120,  30, 10,  40));
                    p.put(ID_REVIVE,       new Policy(61,  80, 15, 120,  30, 10,  40));
                    break;

                case BERRY_FARMING:
                    p.put(ID_PINAP_BERRY,  new Policy(87, 150, 30, 400,  60, 15, 120));
                    p.put(ID_RAZZ_BERRY,   new Policy(76, 100, 20, 250,  30, 10,  80));
                    p.put(ID_NANAB_BERRY,  new Policy(70,  80, 15, 200,  20,  5,  60));
                    break;

                case BALANCED:
                default:
                    break;
            }
            return p;
        }
    }

    static final class Plan {
        final String rulesString;
        /** Full computed keep caps for all managed/fixed items (UI previews). */
        final Map<Integer, Integer> keepCaps;
        /** Strict subset of items currently exceeding their cap (1:1 with rulesString). */
        final Map<Integer, Integer> emittedCaps;
        final int discardEstimate;
        final int freeSlots;
        final int protectedCount;
        final int fixedReserved;
        final int budget;
        final int managedTotal;
        final boolean fixedOnlyMode;
        final boolean paused;
        final String pauseReason;

        Plan(
                String rulesString,
                Map<Integer, Integer> keepCaps,
                Map<Integer, Integer> emittedCaps,
                int discardEstimate,
                int freeSlots,
                int protectedCount,
                int fixedReserved,
                int budget,
                int managedTotal,
                boolean fixedOnlyMode,
                boolean paused,
                String pauseReason) {
            this.rulesString = rulesString;
            this.keepCaps = Collections.unmodifiableMap(keepCaps);
            this.emittedCaps = Collections.unmodifiableMap(emittedCaps);
            this.discardEstimate = discardEstimate;
            this.freeSlots = freeSlots;
            this.protectedCount = protectedCount;
            this.fixedReserved = fixedReserved;
            this.budget = budget;
            this.managedTotal = managedTotal;
            this.fixedOnlyMode = fixedOnlyMode;
            this.paused = paused;
            this.pauseReason = pauseReason;
        }

        static Plan paused(String reason) {
            return new Plan(
                    "",
                    Collections.<Integer, Integer>emptyMap(),
                    Collections.<Integer, Integer>emptyMap(),
                    0, 0, 0, 0, 0, 0, false, true, reason);
        }
    }

    // --- Persisted Instance State ---
    boolean enabled = true;
    boolean smart = true;
    int target = DEFAULT_TARGET_PERCENT;
    int minimum = DEFAULT_MIN_FREE;
    int maxFree = DEFAULT_MAX_FREE;
    Preset preset = Preset.BALANCED;

    final Map<Integer, Integer> rules = new LinkedHashMap<>();
    final boolean[] linked = new boolean[BOOST_COUNT];
    final int[] boostPercent = {
        DEFAULT_BOOST_PERCENT_TENTHS,
        DEFAULT_BOOST_PERCENT_TENTHS,
        DEFAULT_BOOST_PERCENT_TENTHS
    };
    final int[] boostMinimum = {
        DEFAULT_BOOST_MINIMUM,
        DEFAULT_BOOST_MINIMUM,
        DEFAULT_BOOST_MINIMUM
    };

    // Hysteresis state for smart medicine substitution (guarded by synchronized on this).
    private boolean hyperSubstituted = false;
    private boolean reviveSubstituted = false;

    static boolean canAutoManage(int itemId) {
        ItemDef def = CATALOG_BY_ID.get(itemId);
        return def != null && !def.defaultProtected;
    }

    int ruleFor(int itemId) {
        Integer explicit = rules.get(itemId);
        if (explicit != null) return explicit;
        return canAutoManage(itemId) ? RULE_AUTO : RULE_KEEP_ALL;
    }

    void setRule(int itemId, int rule) {
        int defaultRule = canAutoManage(itemId) ? RULE_AUTO : RULE_KEEP_ALL;
        if (rule == defaultRule) {
            rules.remove(itemId);
        } else if (rule == RULE_KEEP_ALL || isFixedRule(rule) || (rule == RULE_AUTO && canAutoManage(itemId))) {
            rules.put(itemId, rule);
        }
    }

    synchronized void setPreset(Preset next) {
        Preset resolved = next != null ? next : Preset.BALANCED;
        if (preset != resolved) {
            preset = resolved;
            resetHysteresis();
        }
    }

    synchronized void resetHysteresis() {
        hyperSubstituted = false;
        reviveSubstituted = false;
    }

    int free(int bagMax) {
        return computeFreeSlots(bagMax, target, minimum, maxFree);
    }

    static int computeFreeSlots(int bagMax, int targetPercent, int minFree, int maxFree) {
        if (bagMax <= 0) return 0;
        int clampedTarget = clamp(targetPercent, 80, 100);
        int pctFree = (int) Math.ceil((bagMax * (100 - clampedTarget)) / 100.0);
        int boundedMin = Math.max(0, minFree);
        int boundedMax = Math.max(boundedMin, maxFree);
        return Math.min(bagMax, Math.min(boundedMax, Math.max(boundedMin, pctFree)));
    }

    // --- Boost Reserve (percentTenths is in tenths of a percent, e.g. 30 = 3.0%) ---
    static int boostReserve(int capacity, int percentTenths, int minimum) {
        int safeCap = Math.max(0, capacity);
        int safePct = Math.max(0, percentTenths);
        int safeMin = Math.max(0, minimum);
        long scaled = safePct == 0 ? 0L : (((long) safeCap * safePct) + 999L) / 1000L;
        return (int) Math.min(100_000L, Math.max(scaled, safeMin));
    }

    int boostReserve(int item, int capacity) {
        if (item < 0 || item >= BOOST_COUNT) return 0;
        return boostReserve(capacity, boostPercent[item], boostMinimum[item]);
    }

    // --- Instance Planning Entrypoint (thread-safe hysteresis) ---
    synchronized Plan plan(int bagMax, int bagTotal, Map<Integer, Integer> liveCounts) {
        return computePlan(bagMax, bagTotal, target, minimum, maxFree, preset, liveCounts, rules, this);
    }

    // --- Static Stateless Entrypoint (previews & unit tests) ---
    static Plan plan(
            int bagMax,
            int bagTotal,
            int targetPercent,
            int minFree,
            int maxFree,
            Preset preset,
            Map<Integer, Integer> liveCounts,
            Map<Integer, Integer> userRules) {
        return computePlan(bagMax, bagTotal, targetPercent, minFree, maxFree, preset, liveCounts, userRules, null);
    }

    private static Plan computePlan(
            int bagMax,
            int bagTotal,
            int targetPercent,
            int minFree,
            int maxFree,
            Preset preset,
            Map<Integer, Integer> liveCounts,
            Map<Integer, Integer> userRules,
            SmartItems stateHolder) {

        if (bagMax <= 0 || bagTotal < 0 || liveCounts == null) {
            return Plan.paused("Missing or invalid bag snapshot");
        }

        Preset activePreset = preset != null ? preset : Preset.BALANCED;
        Map<Integer, Integer> overrideRules = userRules != null
            ? userRules : Collections.<Integer, Integer>emptyMap();
        Map<Integer, Policy> policies = activePreset.buildPolicies();

        // 1. Dynamic free-space buffer (scales smoothly from 350 to 13,250+)
        int freeSlots = computeFreeSlots(bagMax, targetPercent, minFree, maxFree);

        // 2. Partition all known/live items into Protected, Fixed, and Managed
        Set<Integer> allIds = new HashSet<>(CATALOG_BY_ID.keySet());
        allIds.addAll(liveCounts.keySet());
        allIds.addAll(overrideRules.keySet());

        Map<Integer, Integer> fixedCaps = new LinkedHashMap<>();
        Map<Integer, Integer> managedCounts = new LinkedHashMap<>();
        int nonProtectedLiveTotal = 0;
        int fixedReserved = 0;
        int managedTotal = 0;

        for (int id : allIds) {
            int count = Math.max(0, getInt(liveCounts, id, 0));
            Integer userRule = overrideRules.get(id);
            ItemDef def = CATALOG_BY_ID.get(id);

            boolean isProtected;
            if (userRule != null) {
                isProtected = (userRule == RULE_KEEP_ALL);
            } else {
                isProtected = def == null || def.defaultProtected || !policies.containsKey(id);
            }

            if (isProtected) continue;

            nonProtectedLiveTotal += count;

            if (userRule != null && isFixedRule(userRule)) {
                int cap = decodeFixedCount(userRule);
                fixedCaps.put(id, cap);
                // Reserve only held count up to cap so empty fixed rules do not waste slots.
                fixedReserved += Math.min(count, cap);
            } else {
                managedCounts.put(id, count);
                managedTotal += count;
            }
        }

        int protectedCount = bagTotal - nonProtectedLiveTotal;
        if (protectedCount < 0) {
            return Plan.paused("Inconsistent snapshot counts (protected < 0)");
        }

        int budget = bagMax - freeSlots - protectedCount - fixedReserved;

        // 3. Fixed-only fallback when protected + fixed items already fill the bag
        if (budget <= 0) {
            if (fixedCaps.isEmpty()) {
                return Plan.paused("No allocatable bag space left (budget <= 0)");
            }
            return buildOutput(fixedCaps, liveCounts, freeSlots, protectedCount, fixedReserved, 0, managedTotal, true);
        }

        // 4. Smart medicine substitution with hysteresis deadband
        int maxPotionCount = getInt(liveCounts, ID_MAX_POTION, 0);
        int maxReviveCount = getInt(liveCounts, ID_MAX_REVIVE, 0);
        int maxPotionReserve = policies.get(ID_MAX_POTION).computeReserve(budget);
        int maxReviveReserve = policies.get(ID_MAX_REVIVE).computeReserve(budget);

        boolean hyperRedundant = updateSubstitution(
            stateHolder != null && stateHolder.hyperSubstituted,
            maxPotionCount,
            maxPotionReserve);
        boolean reviveRedundant = updateSubstitution(
            stateHolder != null && stateHolder.reviveSubstituted,
            maxReviveCount,
            maxReviveReserve);

        if (stateHolder != null) {
            stateHolder.hyperSubstituted = hyperRedundant;
            stateHolder.reviveSubstituted = reviveRedundant;
        }

        final Map<Integer, Policy> activePolicies = new HashMap<>(managedCounts.size() * 2);
        final Map<Integer, Integer> softCaps = new HashMap<>(managedCounts.size() * 2);
        final Map<Integer, Integer> minReserves = new HashMap<>(managedCounts.size() * 2);
        List<Integer> orderedIds = new ArrayList<>(managedCounts.size());

        for (Map.Entry<Integer, Integer> e : managedCounts.entrySet()) {
            int id = e.getKey();
            Policy pol = policies.get(id);
            if (pol == null) pol = Policy.filler(10);

            int softCap = pol.computeSoftCap(budget);
            int reserve = pol.computeReserve(budget);

            if (id == ID_HYPER_POTION && hyperRedundant) {
                softCap = 0;
                reserve = 0;
            } else if (id == ID_REVIVE && reviveRedundant) {
                softCap = 0;
                reserve = 0;
            }

            activePolicies.put(id, pol);
            softCaps.put(id, softCap);
            minReserves.put(id, Math.min(reserve, softCap));
            if (e.getValue() > 0) orderedIds.add(id);
        }

        // 5. Three-Pass Clamped Priority Overflow (runs only when managedTotal > budget)
        Map<Integer, Integer> keep = new LinkedHashMap<>(managedCounts);
        if (managedTotal > budget) {
            int excess = managedTotal - budget;

            Collections.sort(orderedIds, new Comparator<Integer>() {
                @Override public int compare(Integer a, Integer b) {
                    int pa = activePolicies.get(a).priority;
                    int pb = activePolicies.get(b).priority;
                    return pa != pb ? Integer.compare(pa, pb) : Integer.compare(a, b);
                }
            });

            // Pass 1: Soft-Cap Trim
            for (int id : orderedIds) {
                if (excess <= 0) break;
                int cur = keep.get(id);
                int cap = softCaps.get(id);
                if (cur > cap) {
                    int drop = Math.min(excess, cur - cap);
                    keep.put(id, cur - drop);
                    excess -= drop;
                }
            }

            // Pass 2: Reserve-Respecting Trim
            if (excess > 0) {
                for (int id : orderedIds) {
                    if (excess <= 0) break;
                    int cur = keep.get(id);
                    int floor = minReserves.get(id);
                    if (cur > floor) {
                        int drop = Math.min(excess, cur - floor);
                        keep.put(id, cur - drop);
                        excess -= drop;
                    }
                }
            }

            // Pass 3: Emergency Overflow Trim (Rare Candy is protected outside managedCounts)
            if (excess > 0) {
                for (int id : orderedIds) {
                    if (excess <= 0) break;
                    int cur = keep.get(id);
                    if (cur > 0) {
                        int drop = Math.min(excess, cur);
                        keep.put(id, cur - drop);
                        excess -= drop;
                    }
                }
            }
        }

        // 6. Build full UI preview caps (separate from emittedCaps / rulesString)
        int headroom = Math.max(0, budget - managedTotal);
        Map<Integer, Integer> fullKeepCaps = new LinkedHashMap<>(fixedCaps);
        for (Map.Entry<Integer, Integer> e : managedCounts.entrySet()) {
            int id = e.getKey();
            int held = e.getValue();
            int kept = keep.get(id);
            if (kept < held) {
                fullKeepCaps.put(id, kept);
            } else {
                int sc = softCaps.get(id);
                if (sc == Integer.MAX_VALUE) {
                    fullKeepCaps.put(id, held + headroom);
                } else {
                    fullKeepCaps.put(id, Math.max(sc, held));
                }
            }
        }

        return buildOutput(fullKeepCaps, liveCounts, freeSlots, protectedCount, fixedReserved, budget, managedTotal, false);
    }

    private static boolean updateSubstitution(boolean wasSubstituted, int topCount, int reserve) {
        if (reserve <= 0) return false;
        int deadband = Math.max(3, reserve / 4);
        if (!wasSubstituted) return topCount >= reserve;
        return topCount >= Math.max(0, reserve - deadband);
    }

    private static Plan buildOutput(
            Map<Integer, Integer> fullKeepCaps,
            Map<Integer, Integer> liveCounts,
            int freeSlots,
            int protectedCount,
            int fixedReserved,
            int budget,
            int managedTotal,
            boolean fixedOnlyMode) {

        StringBuilder sb = new StringBuilder();
        Map<Integer, Integer> emittedCaps = new LinkedHashMap<>();
        int discardEstimate = 0;

        for (Map.Entry<Integer, Integer> entry : fullKeepCaps.entrySet()) {
            int id = entry.getKey();
            int cap = Math.max(0, entry.getValue());
            int held = Math.max(0, getInt(liveCounts, id, 0));
            if (held > cap) {
                discardEstimate += held - cap;
                emittedCaps.put(id, cap);
                sb.append(id).append(':').append(cap).append(';');
            }
        }

        return new Plan(
            sb.toString(),
            fullKeepCaps,
            emittedCaps,
            discardEstimate,
            freeSlots,
            protectedCount,
            fixedReserved,
            budget,
            managedTotal,
            fixedOnlyMode,
            false,
            null);
    }

    // --- Persistence ---
    synchronized void write(Properties p) {
        if (p == null) return;
        p.setProperty(KEY_VERSION, SCHEMA_VERSION);
        p.setProperty(KEY_ENABLED, Boolean.toString(enabled));
        p.setProperty(KEY_SMART, Boolean.toString(smart));
        p.setProperty(KEY_TARGET, Integer.toString(target));
        p.setProperty(KEY_MIN_FREE, Integer.toString(minimum));
        p.setProperty(KEY_MAX_FREE, Integer.toString(maxFree));
        p.setProperty(KEY_PRESET, (preset != null ? preset : Preset.BALANCED).name());

        List<String> stale = new ArrayList<>();
        for (String key : p.stringPropertyNames()) {
            if (key.startsWith(PREFIX_ITEM_RULE) && !key.startsWith("amItems")) stale.add(key);
        }
        for (String key : stale) p.remove(key);

        for (Map.Entry<Integer, Integer> entry : rules.entrySet()) {
            int val = entry.getValue();
            if (val == RULE_KEEP_ALL || isFixedRule(val)) {
                p.setProperty(PREFIX_ITEM_RULE + entry.getKey(), Integer.toString(val));
            }
        }

        for (int i = 0; i < BOOST_COUNT; i++) {
            p.setProperty(PREFIX_BOOST_LINKED + i, Boolean.toString(linked[i]));
            p.setProperty(PREFIX_BOOST_SHARE + i, Integer.toString(boostPercent[i]));
            p.setProperty(PREFIX_BOOST_MIN + i, Integer.toString(boostMinimum[i]));
        }
    }

    static SmartItems read(Properties p) {
        SmartItems data = new SmartItems();
        if (p == null || !p.containsKey(KEY_ENABLED)) return data;
        try {
            int version = parseInt(p.getProperty(KEY_VERSION), 1);
            data.target = clamp(parseInt(p.getProperty(KEY_TARGET), DEFAULT_TARGET_PERCENT), 80, 100);
            data.minimum = clamp(parseInt(p.getProperty(KEY_MIN_FREE), DEFAULT_MIN_FREE), 0, 9999);
            data.maxFree = clamp(parseInt(p.getProperty(KEY_MAX_FREE), Math.max(data.minimum, DEFAULT_MAX_FREE)),
                data.minimum, 9999);
            data.preset = Preset.fromName(p.getProperty(KEY_PRESET));

            for (String key : p.stringPropertyNames()) {
                if (!key.startsWith(PREFIX_ITEM_RULE) || key.startsWith("amItems")) continue;
                String suffix = key.substring(PREFIX_ITEM_RULE.length());
                if (!isDigits(suffix)) continue;
                int id = Integer.parseInt(suffix);
                if (id <= 0) continue;
                int raw = parseInt(p.getProperty(key), RULE_KEEP_ALL);
                // Preserve Keep All and Fixed rules; drop legacy Smart % (0..1000) so catalog defaults apply safely.
                if (raw == RULE_KEEP_ALL) {
                    data.rules.put(id, RULE_KEEP_ALL);
                } else if (isFixedRule(raw) && raw >= encodeFixedCount(MAX_FIXED_COUNT)) {
                    data.rules.put(id, raw);
                }
            }

            for (int i = 0; i < BOOST_COUNT; i++) {
                data.linked[i] = parseBool(p.getProperty(PREFIX_BOOST_LINKED + i), false);
                data.boostPercent[i] = clamp(
                    parseInt(p.getProperty(PREFIX_BOOST_SHARE + i), DEFAULT_BOOST_PERCENT_TENTHS), 0, 1000);
                if (version < 2 && data.boostPercent[i] == 10) data.boostPercent[i] = DEFAULT_BOOST_PERCENT_TENTHS;
                data.boostMinimum[i] = clamp(
                    parseInt(p.getProperty(PREFIX_BOOST_MIN + i), DEFAULT_BOOST_MINIMUM), 0, 100_000);
            }

            data.smart = parseBool(p.getProperty(KEY_SMART), true);
            data.enabled = parseBool(p.getProperty(KEY_ENABLED), true);
            return data;
        } catch (NumberFormatException invalid) {
            return new SmartItems();
        }
    }

    synchronized SmartItems copy() {
        SmartItems c = new SmartItems();
        c.enabled = this.enabled;
        c.smart = this.smart;
        c.target = this.target;
        c.minimum = this.minimum;
        c.maxFree = this.maxFree;
        c.preset = this.preset;
        c.rules.putAll(this.rules);
        System.arraycopy(this.linked, 0, c.linked, 0, BOOST_COUNT);
        System.arraycopy(this.boostPercent, 0, c.boostPercent, 0, BOOST_COUNT);
        System.arraycopy(this.boostMinimum, 0, c.boostMinimum, 0, BOOST_COUNT);
        c.hyperSubstituted = this.hyperSubstituted;
        c.reviveSubstituted = this.reviveSubstituted;
        return c;
    }

    private static boolean isDigits(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < '0' || ch > '9') return false;
        }
        return true;
    }

    private static int getInt(Map<Integer, Integer> map, int key, int defaultValue) {
        Integer v = map.get(key);
        return v != null ? v : defaultValue;
    }

    private static int parseInt(String s, int fallback) {
        if (s == null) return fallback;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static boolean parseBool(String s, boolean fallback) {
        if (s == null) return fallback;
        return Boolean.parseBoolean(s.trim());
    }

    private static int clamp(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }
}
