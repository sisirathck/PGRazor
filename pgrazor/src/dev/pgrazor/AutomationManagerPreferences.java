package dev.pgrazor;

import java.util.Properties;
import java.util.Random;

/**
 * Pure-Java configuration and runtime resolution for Automation Manager
 * (Phase 1.1: Auto Area Catch; Phase 1.2: Auto Area Spin).
 *
 * <p>Persisted values live under dedicated {@code automationManager*} keys and never modify upstream
 * manual {@code areaCatch}, manual {@code radiusSpin}, or standalone Autopilot preferences. Runtime
 * state (active flag and any temporary override) is never written to {@link Properties} and is
 * cleared on stop, backgrounding, account reset, or reload.
 */
public final class AutomationManagerPreferences {
    public static final int AUTO_AREA_CATCH_MIN_M = 0;
    public static final int AUTO_AREA_CATCH_MAX_M = 50;
    public static final int AUTO_AREA_CATCH_DEFAULT_M = 34;
    public static final int AUTO_AREA_SPIN_MIN_M = 0;
    public static final int AUTO_AREA_SPIN_MAX_M = 80;
    public static final int AUTO_AREA_SPIN_DEFAULT_M = 40;
    public static final int AUTO_AREA_RANDOM_MIN_M = 15;
    public static final int WALK_SPEED_MIN_KMH = 0;
    public static final int WALK_SPEED_MAX_KMH = 30;
    public static final int WALK_SPEED_DEFAULT_KMH = 10;
    public static final int WALK_SPEED_RANDOM_MIN_DEFAULT_KMH = 7;
    public static final int WALK_SPEED_RANDOM_MAX_DEFAULT_KMH = 12;
    public static final int WALK_SPEED_INTERVAL_MIN_S = 10;
    public static final int WALK_SPEED_INTERVAL_MAX_S = 600;
    public static final int WALK_SPEED_INTERVAL_DEFAULT_S = 40;
    public static final int AUTO_WALK_POI_MIN = 1;
    public static final int AUTO_WALK_POI_MAX = AutoWalkPlanner.MAX_STOPS;
    public static final int AUTO_WALK_POI_DEFAULT = 150;
    /** Sentinel returned when the manager is inactive so standalone Autopilot remains untouched. */
    public static final int UNMANAGED_RADIUS_M = -1;
    static final String KEY_AUTO_AREA_CATCH_M = "automationManagerAutoAreaCatchM";
    static final String KEY_AUTO_AREA_SPIN_M = "automationManagerAutoAreaSpinM";
    static final String KEY_RANDOMIZE_RADII = "automationManagerRandomizeRadii";
    static final String KEY_WALK_SPEED_KMH = "automationManagerWalkSpeedKmh";
    static final String KEY_RANDOMIZE_WALK_SPEED = "automationManagerRandomizeWalkSpeed";
    static final String KEY_WALK_SPEED_RANDOM_MIN_KMH = "automationManagerWalkSpeedRandomMinKmh";
    static final String KEY_WALK_SPEED_RANDOM_MAX_KMH = "automationManagerWalkSpeedRandomMaxKmh";
    static final String KEY_WALK_SPEED_INTERVAL_S = "automationManagerWalkSpeedIntervalS";
    static final String KEY_AUTO_WALK_ENABLED = "automationManagerAutoWalkEnabled";
    static final String KEY_AUTO_WALK_POI_COUNT = "automationManagerAutoWalkPoiCount";
    static final String KEY_AUTO_WALK_LOOP = "automationManagerAutoWalkLoop";
    static final String KEY_PLAN_CYCLES = "automationManagerPlanCycles";
    static final String KEY_BEGINNER_LEVEL_CUTOFF = "automationManagerBeginnerLevelCutoff";
    static final int BEGINNER_LEVEL_DEFAULT = 40;
    static final int BEGINNER_LEVEL_MAX = 50;
    static final String KEY_SHOW_ACTION_BUTTON = "automationManagerShowActionButton";
    static final String KEY_PAUSE_DURING_COOLDOWN = "automationManagerPauseDuringCooldown";
    static final String KEY_AUTO_TEAM_MODE = "automationManagerAutoTeamMode";
    static final String KEY_AUTO_RESUME = "automationManagerAutoResume";
    static final String KEY_RESUME_PENDING = "automationManagerResumePending";
    static final String KEY_RESUME_PRESET_MODE = "automationManagerResumePresetMode";
    static final String KEY_RESUME_CURSOR = "automationManagerResumeCursor";
    static final String KEY_RESUME_CYCLE = "automationManagerResumeCycle";
    static final String KEY_AM_BAR_EXPANDED = "automationManagerBarExpanded";
    static final String KEY_AM_BAR_SCALE = "automationManagerBarScale";
    static final String KEY_AM_BAR_AMOLED_MODE = "automationManagerBarAmoledMode";
    static final String KEY_AM_BAR_CORNER = "automationManagerBarCorner";
    static final String KEY_AM_BAR_SHOW_SHORTCUTS = "automationManagerBarShowShortcuts";
    static final String KEY_AM_BAR_ICONS_ENABLED = "automationManagerBarIcons";
    static final String KEY_AM_BAR_ICONS_ORDER = "automationManagerBarIconsOrder";

    public static final int AM_BAR_CORNER_TOP_LEFT = 0;
    public static final int AM_BAR_CORNER_TOP_RIGHT = 1;
    public static final int AM_BAR_CORNER_BOTTOM_LEFT = 2;
    public static final int AM_BAR_CORNER_BOTTOM_RIGHT = 3;

    public static final int AM_BAR_SCALE_MIN = 80;
    public static final int AM_BAR_SCALE_MAX = 130;
    public static final int AM_BAR_SCALE_STEP = 5;
    public static final int AM_BAR_SCALE_DEFAULT = 100;
    public static final int AM_BAR_AMOLED_ASK = 0;
    public static final int AM_BAR_AMOLED_MINIMAL = 1;
    public static final int AM_BAR_AMOLED_MAP = 2;

    /** Configurable quick-action shortcuts shown in the redesigned AM floating bar. */
    public enum BarIcon {
        AM_SETTINGS("am_settings", "AM Settings"),
        SETTINGS("settings", "Settings"),
        OVERLAY("overlay", "Screen overlay"),
        AMOLED("amoled", "AMOLED mode"),
        LOCAL_TIME("local_time", "Local time"),
        PRESET("preset", "Change preset"),
        AUTO_RESUME("auto_resume", "Auto-resume");

        public final String id;
        public final String label;

        BarIcon(String id, String label) {
            this.id = id;
            this.label = label;
        }

        public static BarIcon fromId(String id) {
            if (id == null) return null;
            String clean = id.trim();
            for (BarIcon icon : values()) if (icon.id.equals(clean)) return icon;
            return null;
        }
    }

    volatile AutomationManagerPlan.Step activity;
    volatile boolean hasPlan;
    volatile boolean dailyRouteActive;
    volatile boolean dailyIncenseActive;
    volatile boolean waitingForActivity;
    volatile boolean maintenanceActive;
    private int savedAutoAreaCatchRadiusM = AUTO_AREA_CATCH_DEFAULT_M;
    private int savedAutoAreaSpinRadiusM = AUTO_AREA_SPIN_DEFAULT_M;
    private boolean randomizeRadii = true;
    private int savedWalkSpeedKmh = WALK_SPEED_DEFAULT_KMH;
    private boolean randomizeWalkSpeed = true;
    private int walkSpeedRandomMinKmh = WALK_SPEED_RANDOM_MIN_DEFAULT_KMH;
    private int walkSpeedRandomMaxKmh = WALK_SPEED_RANDOM_MAX_DEFAULT_KMH;
    private int walkSpeedIntervalS = WALK_SPEED_INTERVAL_DEFAULT_S;
    private boolean autoWalkEnabled = false;
    private int autoWalkPoiCount = AUTO_WALK_POI_DEFAULT;
    private boolean autoWalkLoop = true;
    private int planCycles = 0; // 0 = unlimited
    private int beginnerLevelCutoff;
    private boolean showActionButton = true;
    private boolean pauseDuringCooldown = true;
    private TrainerTeam.Mode autoTeamMode = TrainerTeam.Mode.RANDOM;
    private boolean autoResume = false;
    private boolean resumePending = false;
    private boolean resumePresetMode = false;
    private int resumeCursor = -1;
    private int resumeCycle = 1;
    private boolean amBarExpanded = true;
    private int amBarScale = AM_BAR_SCALE_DEFAULT;
    private int amBarAmoledMode = AM_BAR_AMOLED_MINIMAL;
    private int amBarCorner = AM_BAR_CORNER_TOP_LEFT;
    private boolean amBarShowShortcuts = true;
    private final java.util.List<BarIcon> amBarOrder =
        new java.util.ArrayList<>(java.util.Arrays.asList(BarIcon.values()));
    private final java.util.EnumSet<BarIcon> amBarEnabled = java.util.EnumSet.allOf(BarIcon.class);
    private static final String KEY_TRAVEL_CATCH_SPIN = "automationManagerTravelCatchSpin";
    private static final String KEY_TRAVEL_CATCH = "automationManagerTravelCatch";
    private static final String KEY_TRAVEL_SPIN = "automationManagerTravelSpin";
    private boolean catchAndSpinWhileTraveling = true;
    private boolean catchWhileTraveling = true;
    private boolean spinWhileTraveling = true;
    private static final String KEY_DAILY_INCENSE_CONTINUE_WALK = "automationManagerDailyIncenseContinueWalk";
    private boolean dailyIncenseContinueWalk = true;
    public static final int PRIORITIZE_CATCH_BAG_PCT_MIN = 10;
    public static final int PRIORITIZE_CATCH_BAG_PCT_MAX = 100;
    public static final int PRIORITIZE_CATCH_BAG_PCT_DEFAULT = 80;
    public static final int BALL_RESERVE_MAX = 9999;
    public static final int BALL_RESERVE_POKE_DEFAULT = 0;
    public static final int BALL_RESERVE_GREAT_DEFAULT = 0;
    public static final int BALL_RESERVE_ULTRA_DEFAULT = 20;
    static final String KEY_PRIO_CATCH_ENABLED = "automationManagerPrioritizeCatchWhenBagFull";
    private static final String KEY_PRIO_CATCH_BAG_PCT = "automationManagerPrioritizeCatchBagPercent";
    private static final String KEY_PRIO_CATCH_RES_POKE = "automationManagerPrioritizeCatchReservePoke";
    private static final String KEY_PRIO_CATCH_RES_GREAT = "automationManagerPrioritizeCatchReserveGreat";
    private static final String KEY_PRIO_CATCH_RES_ULTRA = "automationManagerPrioritizeCatchReserveUltra";
    private boolean prioritizeCatchEnabled = true;
    private int prioritizeCatchBagPercent = PRIORITIZE_CATCH_BAG_PCT_DEFAULT;
    private int prioritizeCatchReservePoke = BALL_RESERVE_POKE_DEFAULT;
    private int prioritizeCatchReserveGreat = BALL_RESERVE_GREAT_DEFAULT;
    private int prioritizeCatchReserveUltra = BALL_RESERVE_ULTRA_DEFAULT;
    private boolean prioritizeCatchActive = false;
    static final String KEY_REQUIRE_BOOSTS_FOR_CATCH_AND_CLAIM = "automationManagerRequireBoostsForCatchAndClaim";
    private boolean requireBoostsForCatchAndClaim = true;
    private boolean batchCatch = true;
    private boolean actionPreset;
    private int smartCatchSpeed = -1;
    private final Random random = new Random();
    private boolean active = false;
    private Object sessionToken = new Object();
    private Integer runtimeAutoAreaCatchOverrideM = null;
    private Integer runtimeAutoAreaSpinOverrideM = null;
    private Integer runtimeWalkSpeedOverrideKmh = null;

    public static boolean validAutoAreaCatchRadiusM(int meters) {
        return meters >= AUTO_AREA_CATCH_MIN_M && meters <= AUTO_AREA_CATCH_MAX_M;
    }

    public static boolean validAutoAreaSpinRadiusM(int meters) {
        return meters >= AUTO_AREA_SPIN_MIN_M && meters <= AUTO_AREA_SPIN_MAX_M;
    }

    public static boolean validWalkSpeedKmh(int kmh) {
        return kmh >= WALK_SPEED_MIN_KMH && kmh <= WALK_SPEED_MAX_KMH;
    }

    public static boolean validWalkSpeedIntervalS(int seconds) {
        return seconds >= WALK_SPEED_INTERVAL_MIN_S && seconds <= WALK_SPEED_INTERVAL_MAX_S;
    }

    public static String formatWalkSpeed(int kmh) {
        if (kmh < WALK_SPEED_MIN_KMH) return "Unmanaged";
        return kmh == 0 ? "Paused (0 km/h)" : kmh + " km/h";
    }

    public static String formatAutoAreaCatch(int meters) {
        if (meters < AUTO_AREA_CATCH_MIN_M) return "Unmanaged";
        return meters == 0 ? "Off" : meters + " m";
    }

    public static String formatAutoAreaSpin(int meters) {
        if (meters < AUTO_AREA_SPIN_MIN_M) return "Unmanaged";
        return meters == 0 ? "Off" : meters + " m";
    }

    public static String formatAttemptRadius(int meters) {
        if (meters <= 0) return "off";
        if (meters <= AUTO_AREA_RANDOM_MIN_M) return meters + " m";
        return AUTO_AREA_RANDOM_MIN_M + "–" + meters + " m";
    }

    static final String[] BOOST_TIMING = {
        "Use app setting", "Walking between PokéStops", "During a Route", "PokéStop walks or Routes"
    };
    public static final int BOOST_COND_WALK   = 1;
    public static final int BOOST_COND_ROUTE  = 2;
    public static final int BOOST_COND_RAID   = 4;
    public static final int BOOST_COND_ROCKET = 8;
    public static final int BOOST_COND_MAX    = 16;
    public static final int BOOST_COND_GYM    = 32;
    public static final int BOOST_COND_TRAVEL = 64;
    public static final int BOOST_COND_ALL    = 127;
    public static final int BOOST_MAX_RESERVE = 100000;
    public static final int BOOST_MAX_INTERVAL_MIN = 1440;

    static final int[] BOOST_COND_FLAGS = {
        BOOST_COND_WALK, BOOST_COND_ROUTE, BOOST_COND_TRAVEL,
        BOOST_COND_RAID, BOOST_COND_ROCKET, BOOST_COND_MAX, BOOST_COND_GYM
    };
    static final String[] BOOST_COND_LABELS = {
        "Auto-walk", "In-game Route", "Traveling between activities",
        "Auto Raid", "Auto Rocket", "Auto Max", "Auto Gym"
    };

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

    static final class BoostRule {
        boolean enabled;
        int conditions;   // bitmask of BOOST_COND_*; 0 = anytime active during plan
        int intervalMin;  // 0..1440; 0 = as soon as it ends / ready
        int reserve;      // 0..100000; keep at least this many in bag (ignored for Daily Adventure Incense)
    }

    private final BoostRule[] boostRules = {
        new BoostRule(), new BoostRule(), new BoostRule(), new BoostRule()
    };
    private volatile int luckyEggTiming, starPieceTiming;

    private static int timingToConditions(int timing) {
        if (timing == 1) return BOOST_COND_WALK;
        if (timing == 2) return BOOST_COND_ROUTE;
        if (timing == 3) return BOOST_COND_WALK | BOOST_COND_ROUTE;
        return 0;
    }

    BoostRule boostRule(BoostItem item) {
        return boostRules[item.ordinal()];
    }

    synchronized boolean boostEnabled(BoostItem item) { return boostRules[item.ordinal()].enabled; }
    synchronized void setBoostEnabled(BoostItem item, boolean enabled) { boostRules[item.ordinal()].enabled = enabled; }

    synchronized int boostConditions(BoostItem item) { return boostRules[item.ordinal()].conditions; }
    synchronized void setBoostConditions(BoostItem item, int mask) {
        boostRules[item.ordinal()].conditions = mask & BOOST_COND_ALL;
    }

    synchronized int boostIntervalMin(BoostItem item) { return boostRules[item.ordinal()].intervalMin; }
    synchronized void setBoostIntervalMin(BoostItem item, int minutes) {
        if (minutes < 0 || minutes > BOOST_MAX_INTERVAL_MIN) throw new IllegalArgumentException("Invalid interval");
        boostRules[item.ordinal()].intervalMin = minutes;
    }

    synchronized int boostReserve(BoostItem item) { return item.hasReserve ? boostRules[item.ordinal()].reserve : 0; }
    synchronized void setBoostReserve(BoostItem item, int count) {
        if (count < 0 || count > BOOST_MAX_RESERVE) throw new IllegalArgumentException("Invalid reserve");
        boostRules[item.ordinal()].reserve = item.hasReserve ? count : 0;
    }

    synchronized int activeBoostCount() {
        int n = 0;
        for (BoostRule r : boostRules) if (r.enabled) n++;
        return n;
    }

    synchronized boolean anyExtendedBoostRule() {
        for (BoostItem item : BoostItem.values()) {
            BoostRule r = boostRules[item.ordinal()];
            if (r.reserve > 0 || r.intervalMin > 0) return true;
            if ((item == BoostItem.INCENSE || item == BoostItem.DAILY_INCENSE) && r.enabled) return true;
        }
        return false;
    }

    static String formatBoostInterval(int minutes) {
        if (minutes <= 0) return "When ended";
        int hrs = minutes / 60;
        int rem = minutes % 60;
        if (hrs == 0) return "Every " + rem + " min";
        if (rem == 0) return "Every " + hrs + (hrs == 1 ? " hr" : " hrs");
        return "Every " + hrs + " hr " + rem + " min";
    }

    static String formatBoostRuleSummary(BoostItem item, boolean enabled, int condMask, int intervalMin, int reserve) {
        if (!enabled) {
            return item == BoostItem.DAILY_INCENSE
                ? "Off. Coordinates with EZ Button Dailies when enabled."
                : "Off. Enable above to auto-use during Automation Manager runs.";
        }
        String when = condMask == 0 ? "any active step (except Break)" : formatBoostConditions(condMask);
        String every = intervalMin <= 0 ? "as soon as it ends" : formatBoostInterval(intervalMin).toLowerCase(java.util.Locale.ROOT);
        if (item == BoostItem.DAILY_INCENSE) {
            return "Uses " + every + " during " + when
                + ". Skips if already used in EZ Button Dailies today or another incense is active.";
        }
        String stock = reserve <= 0 ? "with no reserve" : "only while bag has > " + reserve;
        String extra = item == BoostItem.INCENSE ? " Skips if another incense is active." : "";
        return "Uses " + every + " during " + when + " " + stock + "." + extra;
    }

    static String formatBoostConditions(int mask) {
        if (mask == 0) return "Anytime active";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < BOOST_COND_FLAGS.length; i++) {
            if ((mask & BOOST_COND_FLAGS[i]) != 0) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(BOOST_COND_LABELS[i]);
            }
        }
        return sb.length() == 0 ? "Anytime active" : sb.toString();
    }

    int boostTiming(boolean luckyEgg) { return luckyEgg ? luckyEggTiming : starPieceTiming; }

    void setBoostTiming(boolean luckyEgg, int timing) {
        if (timing < 0 || timing >= BOOST_TIMING.length) throw new IllegalArgumentException("Invalid boost timing");
        if (luckyEgg) luckyEggTiming = timing;
        else starPieceTiming = timing;
        BoostRule r = boostRules[luckyEgg ? BoostItem.LUCKY_EGG.ordinal() : BoostItem.STAR_PIECE.ordinal()];
        r.conditions = timingToConditions(timing);
    }

    public synchronized void read(Properties p) {
        beginnerLevelCutoff = readBeginnerLevelCutoff(p);
        luckyEggTiming = p == null ? 0 : readBounded(p, "automationManagerLuckyEggTiming", 0, 3, 0);
        starPieceTiming = p == null ? 0 : readBounded(p, "automationManagerStarPieceTiming", 0, 3, 0);
        for (BoostItem item : BoostItem.values()) {
            BoostRule r = boostRules[item.ordinal()];
            if (p == null) {
                r.enabled = false;
                r.conditions = 0;
                r.intervalMin = 0;
                r.reserve = 0;
                continue;
            }
            String prefix = "automationManagerItem_" + item.id + "_";
            r.enabled = Boolean.parseBoolean(p.getProperty(prefix + "enabled", "false"));
            int fallbackCond = item == BoostItem.LUCKY_EGG ? timingToConditions(luckyEggTiming)
                : item == BoostItem.STAR_PIECE ? timingToConditions(starPieceTiming) : 0;
            r.conditions = readBounded(p, prefix + "conditions", 0, BOOST_COND_ALL, fallbackCond);
            r.intervalMin = readBounded(p, prefix + "intervalMin", 0, BOOST_MAX_INTERVAL_MIN, 0);
            r.reserve = item.hasReserve ? readBounded(p, prefix + "reserve", 0, BOOST_MAX_RESERVE, 0) : 0;
        }
        if (p == null) {
            savedAutoAreaCatchRadiusM = AUTO_AREA_CATCH_DEFAULT_M;
            savedAutoAreaSpinRadiusM = AUTO_AREA_SPIN_DEFAULT_M;
            randomizeRadii = true;
            savedWalkSpeedKmh = WALK_SPEED_DEFAULT_KMH;
            randomizeWalkSpeed = true;
            walkSpeedRandomMinKmh = WALK_SPEED_RANDOM_MIN_DEFAULT_KMH;
            walkSpeedRandomMaxKmh = WALK_SPEED_RANDOM_MAX_DEFAULT_KMH;
            walkSpeedIntervalS = WALK_SPEED_INTERVAL_DEFAULT_S;
            autoWalkEnabled = false;
            autoWalkPoiCount = AUTO_WALK_POI_DEFAULT;
            autoWalkLoop = false;
            planCycles = 0;
            showActionButton = true;
            pauseDuringCooldown = true;
            autoTeamMode = TrainerTeam.Mode.RANDOM;
            autoResume = false;
            resumePending = false;
            resumePresetMode = false;
            resumeCursor = -1;
            resumeCycle = 1;
            resetAmBarDefaults();
            catchAndSpinWhileTraveling = true;
            catchWhileTraveling = true;
            spinWhileTraveling = true;
            dailyIncenseContinueWalk = true;
            prioritizeCatchEnabled = true;
            prioritizeCatchBagPercent = PRIORITIZE_CATCH_BAG_PCT_DEFAULT;
            prioritizeCatchReservePoke = BALL_RESERVE_POKE_DEFAULT;
            prioritizeCatchReserveGreat = BALL_RESERVE_GREAT_DEFAULT;
            prioritizeCatchReserveUltra = BALL_RESERVE_ULTRA_DEFAULT;
            prioritizeCatchActive = false;
            requireBoostsForCatchAndClaim = true;
            batchCatch = true;
            smartCatchSpeed = -1;
            return;
        }
        String rawCatch = p.getProperty(KEY_AUTO_AREA_CATCH_M);
        if (rawCatch == null) {
            savedAutoAreaCatchRadiusM = AUTO_AREA_CATCH_DEFAULT_M;
        } else {
            try {
                int parsed = Integer.parseInt(rawCatch.trim());
                savedAutoAreaCatchRadiusM = validAutoAreaCatchRadiusM(parsed) ? parsed : AUTO_AREA_CATCH_DEFAULT_M;
            } catch (NumberFormatException ignored) {
                savedAutoAreaCatchRadiusM = AUTO_AREA_CATCH_DEFAULT_M;
            }
        }
        String rawSpin = p.getProperty(KEY_AUTO_AREA_SPIN_M);
        if (rawSpin == null) {
            savedAutoAreaSpinRadiusM = AUTO_AREA_SPIN_DEFAULT_M;
        } else {
            try {
                int parsed = Integer.parseInt(rawSpin.trim());
                savedAutoAreaSpinRadiusM = validAutoAreaSpinRadiusM(parsed) ? parsed : AUTO_AREA_SPIN_DEFAULT_M;
            } catch (NumberFormatException ignored) {
                savedAutoAreaSpinRadiusM = AUTO_AREA_SPIN_DEFAULT_M;
            }
        }
        randomizeRadii = Boolean.parseBoolean(p.getProperty(KEY_RANDOMIZE_RADII, "true"));
        savedWalkSpeedKmh = readBounded(p, KEY_WALK_SPEED_KMH, WALK_SPEED_MIN_KMH, WALK_SPEED_MAX_KMH, WALK_SPEED_DEFAULT_KMH);
        randomizeWalkSpeed = Boolean.parseBoolean(p.getProperty(KEY_RANDOMIZE_WALK_SPEED, "true"));
        walkSpeedRandomMinKmh = readBounded(p, KEY_WALK_SPEED_RANDOM_MIN_KMH, WALK_SPEED_MIN_KMH, WALK_SPEED_MAX_KMH, WALK_SPEED_RANDOM_MIN_DEFAULT_KMH);
        walkSpeedRandomMaxKmh = readBounded(p, KEY_WALK_SPEED_RANDOM_MAX_KMH, WALK_SPEED_MIN_KMH, WALK_SPEED_MAX_KMH, WALK_SPEED_RANDOM_MAX_DEFAULT_KMH);
        if (walkSpeedRandomMaxKmh < walkSpeedRandomMinKmh) walkSpeedRandomMaxKmh = walkSpeedRandomMinKmh;
        walkSpeedIntervalS = readBounded(p, KEY_WALK_SPEED_INTERVAL_S, WALK_SPEED_INTERVAL_MIN_S, WALK_SPEED_INTERVAL_MAX_S, WALK_SPEED_INTERVAL_DEFAULT_S);
        autoWalkEnabled = Boolean.parseBoolean(p.getProperty(KEY_AUTO_WALK_ENABLED, "false"));
        autoWalkPoiCount = readBounded(p, KEY_AUTO_WALK_POI_COUNT, AUTO_WALK_POI_MIN, AUTO_WALK_POI_MAX, AUTO_WALK_POI_DEFAULT);
        autoWalkLoop = Boolean.parseBoolean(p.getProperty(KEY_AUTO_WALK_LOOP, "false"));
        planCycles = readBounded(p, KEY_PLAN_CYCLES, 0, 999, 0);
        showActionButton = Boolean.parseBoolean(p.getProperty(KEY_SHOW_ACTION_BUTTON, "true"));
        pauseDuringCooldown = Boolean.parseBoolean(p.getProperty(KEY_PAUSE_DURING_COOLDOWN, "true"));
        autoTeamMode = TrainerTeam.Mode.read(p.getProperty(KEY_AUTO_TEAM_MODE), TrainerTeam.Mode.RANDOM);
        autoResume = Boolean.parseBoolean(p.getProperty(KEY_AUTO_RESUME, "false"));
        resumePending = Boolean.parseBoolean(p.getProperty(KEY_RESUME_PENDING, "false"));
        resumePresetMode = Boolean.parseBoolean(p.getProperty(KEY_RESUME_PRESET_MODE, "false"));
        resumeCursor = readBounded(p, KEY_RESUME_CURSOR, -1, 1024, -1);
        resumeCycle = readBounded(p, KEY_RESUME_CYCLE, 1, 999, 1);
        amBarExpanded = Boolean.parseBoolean(p.getProperty(KEY_AM_BAR_EXPANDED, "true"));
        amBarScale = normalizeAmBarScale(readBounded(p, KEY_AM_BAR_SCALE, AM_BAR_SCALE_MIN, AM_BAR_SCALE_MAX, AM_BAR_SCALE_DEFAULT));
        amBarAmoledMode = readBounded(p, KEY_AM_BAR_AMOLED_MODE, AM_BAR_AMOLED_ASK, AM_BAR_AMOLED_MAP, AM_BAR_AMOLED_MINIMAL);
        amBarCorner = readBounded(p, KEY_AM_BAR_CORNER, AM_BAR_CORNER_TOP_LEFT, AM_BAR_CORNER_BOTTOM_RIGHT, AM_BAR_CORNER_TOP_LEFT);
        amBarShowShortcuts = Boolean.parseBoolean(p.getProperty(KEY_AM_BAR_SHOW_SHORTCUTS, "true"));
        readBarIcons(p.getProperty(KEY_AM_BAR_ICONS_ORDER), p.getProperty(KEY_AM_BAR_ICONS_ENABLED));
        catchAndSpinWhileTraveling = Boolean.parseBoolean(p.getProperty(KEY_TRAVEL_CATCH_SPIN, "true"));
        catchWhileTraveling = Boolean.parseBoolean(p.getProperty(KEY_TRAVEL_CATCH, String.valueOf(catchAndSpinWhileTraveling)));
        spinWhileTraveling = Boolean.parseBoolean(p.getProperty(KEY_TRAVEL_SPIN, String.valueOf(catchAndSpinWhileTraveling)));
        dailyIncenseContinueWalk = Boolean.parseBoolean(p.getProperty(KEY_DAILY_INCENSE_CONTINUE_WALK, "true"));
        prioritizeCatchEnabled = Boolean.parseBoolean(p.getProperty(KEY_PRIO_CATCH_ENABLED, "true"));
        prioritizeCatchBagPercent = readBounded(p, KEY_PRIO_CATCH_BAG_PCT,
            PRIORITIZE_CATCH_BAG_PCT_MIN, PRIORITIZE_CATCH_BAG_PCT_MAX, PRIORITIZE_CATCH_BAG_PCT_DEFAULT);
        prioritizeCatchReservePoke = readBounded(p, KEY_PRIO_CATCH_RES_POKE, 0, BALL_RESERVE_MAX, BALL_RESERVE_POKE_DEFAULT);
        prioritizeCatchReserveGreat = readBounded(p, KEY_PRIO_CATCH_RES_GREAT, 0, BALL_RESERVE_MAX, BALL_RESERVE_GREAT_DEFAULT);
        prioritizeCatchReserveUltra = readBounded(p, KEY_PRIO_CATCH_RES_ULTRA, 0, BALL_RESERVE_MAX, BALL_RESERVE_ULTRA_DEFAULT);
        prioritizeCatchActive = false;
        requireBoostsForCatchAndClaim = Boolean.parseBoolean(p.getProperty(KEY_REQUIRE_BOOSTS_FOR_CATCH_AND_CLAIM, "true"));
        batchCatch = Boolean.parseBoolean(p.getProperty("automationManagerBatchCatch", "true"));
        smartCatchSpeed = readBounded(p, "automationManagerSmartCatchSpeed", 0, 4, -1);
    }

    static int readBeginnerLevelCutoff(Properties p) {
        return p == null ? 0 : readBounded(p, KEY_BEGINNER_LEVEL_CUTOFF, 0, BEGINNER_LEVEL_MAX, 0);
    }

    synchronized int beginnerLevelCutoff() { return beginnerLevelCutoff; }

    private static int readBounded(Properties p, String key, int min, int max, int fallback) {
        String raw = p.getProperty(key);
        if (raw == null) return fallback;
        try {
            int parsed = Integer.parseInt(raw.trim());
            return (parsed >= min && parsed <= max) ? parsed : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public synchronized void write(Properties p) {
        if (p == null) return;
        // Persist only saved manager defaults; never persist active state or temporary overrides.
        p.setProperty("automationManagerLuckyEggTiming", Integer.toString(luckyEggTiming));
        p.setProperty("automationManagerStarPieceTiming", Integer.toString(starPieceTiming));
        for (BoostItem item : BoostItem.values()) {
            BoostRule r = boostRules[item.ordinal()];
            String prefix = "automationManagerItem_" + item.id + "_";
            p.setProperty(prefix + "enabled", String.valueOf(r.enabled));
            p.setProperty(prefix + "conditions", Integer.toString(r.conditions));
            p.setProperty(prefix + "intervalMin", Integer.toString(r.intervalMin));
            if (item.hasReserve) p.setProperty(prefix + "reserve", Integer.toString(r.reserve));
            else p.remove(prefix + "reserve");
        }
        p.setProperty(KEY_AUTO_AREA_CATCH_M, String.valueOf(savedAutoAreaCatchRadiusM));
        p.setProperty(KEY_AUTO_AREA_SPIN_M, String.valueOf(savedAutoAreaSpinRadiusM));
        p.setProperty(KEY_RANDOMIZE_RADII, String.valueOf(randomizeRadii));
        p.setProperty(KEY_WALK_SPEED_KMH, String.valueOf(savedWalkSpeedKmh));
        p.setProperty(KEY_RANDOMIZE_WALK_SPEED, String.valueOf(randomizeWalkSpeed));
        p.setProperty(KEY_WALK_SPEED_RANDOM_MIN_KMH, String.valueOf(walkSpeedRandomMinKmh));
        p.setProperty(KEY_WALK_SPEED_RANDOM_MAX_KMH, String.valueOf(walkSpeedRandomMaxKmh));
        p.setProperty(KEY_WALK_SPEED_INTERVAL_S, String.valueOf(walkSpeedIntervalS));
        p.setProperty(KEY_AUTO_WALK_ENABLED, String.valueOf(autoWalkEnabled));
        p.setProperty(KEY_AUTO_WALK_POI_COUNT, String.valueOf(autoWalkPoiCount));
        p.setProperty(KEY_AUTO_WALK_LOOP, String.valueOf(autoWalkLoop));
        p.setProperty(KEY_PLAN_CYCLES, String.valueOf(planCycles));
        p.setProperty(KEY_BEGINNER_LEVEL_CUTOFF, String.valueOf(beginnerLevelCutoff));
        p.setProperty(KEY_SHOW_ACTION_BUTTON, String.valueOf(showActionButton));
        p.setProperty(KEY_PAUSE_DURING_COOLDOWN, String.valueOf(pauseDuringCooldown));
        p.setProperty(KEY_AUTO_TEAM_MODE, autoTeamMode.name());
        p.setProperty(KEY_AUTO_RESUME, String.valueOf(autoResume));
        p.setProperty(KEY_RESUME_PENDING, String.valueOf(resumePending));
        p.setProperty(KEY_RESUME_PRESET_MODE, String.valueOf(resumePresetMode));
        p.setProperty(KEY_RESUME_CURSOR, Integer.toString(resumeCursor));
        p.setProperty(KEY_RESUME_CYCLE, Integer.toString(resumeCycle));
        p.setProperty(KEY_AM_BAR_EXPANDED, String.valueOf(amBarExpanded));
        p.setProperty(KEY_AM_BAR_SCALE, Integer.toString(amBarScale));
        p.setProperty(KEY_AM_BAR_AMOLED_MODE, Integer.toString(amBarAmoledMode));
        p.setProperty(KEY_AM_BAR_CORNER, Integer.toString(amBarCorner));
        p.setProperty(KEY_AM_BAR_SHOW_SHORTCUTS, String.valueOf(amBarShowShortcuts));
        p.setProperty(KEY_AM_BAR_ICONS_ORDER, formatBarIcons(amBarOrder));
        p.setProperty(KEY_AM_BAR_ICONS_ENABLED, formatBarIcons(enabledBarIconsLocked()));
        p.setProperty(KEY_TRAVEL_CATCH_SPIN, String.valueOf(catchWhileTraveling && spinWhileTraveling));
        p.setProperty(KEY_TRAVEL_CATCH, String.valueOf(catchWhileTraveling));
        p.setProperty(KEY_TRAVEL_SPIN, String.valueOf(spinWhileTraveling));
        p.setProperty(KEY_DAILY_INCENSE_CONTINUE_WALK, String.valueOf(dailyIncenseContinueWalk));
        p.setProperty(KEY_PRIO_CATCH_ENABLED, String.valueOf(prioritizeCatchEnabled));
        p.setProperty(KEY_PRIO_CATCH_BAG_PCT, String.valueOf(prioritizeCatchBagPercent));
        p.setProperty(KEY_PRIO_CATCH_RES_POKE, String.valueOf(prioritizeCatchReservePoke));
        p.setProperty(KEY_PRIO_CATCH_RES_GREAT, String.valueOf(prioritizeCatchReserveGreat));
        p.setProperty(KEY_PRIO_CATCH_RES_ULTRA, String.valueOf(prioritizeCatchReserveUltra));
        p.setProperty(KEY_REQUIRE_BOOSTS_FOR_CATCH_AND_CLAIM, String.valueOf(requireBoostsForCatchAndClaim));
        p.setProperty("automationManagerBatchCatch", String.valueOf(batchCatch));
        if (smartCatchSpeed >= 0) p.setProperty("automationManagerSmartCatchSpeed", String.valueOf(smartCatchSpeed));
        else p.remove("automationManagerSmartCatchSpeed");
    }

    public synchronized boolean dailyIncenseContinueWalk() { return dailyIncenseContinueWalk; }
    public synchronized void setDailyIncenseContinueWalk(boolean on) { dailyIncenseContinueWalk = on; }

    public synchronized boolean prioritizeCatchEnabled() { return prioritizeCatchEnabled; }
    public synchronized void setPrioritizeCatchEnabled(boolean enabled) {
        prioritizeCatchEnabled = enabled;
        if (!enabled) prioritizeCatchActive = false;
    }
    public synchronized int prioritizeCatchBagPercent() { return prioritizeCatchBagPercent; }
    public synchronized void setPrioritizeCatchBagPercent(int percent) {
        prioritizeCatchBagPercent = Math.max(PRIORITIZE_CATCH_BAG_PCT_MIN, Math.min(PRIORITIZE_CATCH_BAG_PCT_MAX, percent));
    }
    public synchronized int prioritizeCatchReservePoke() { return prioritizeCatchReservePoke; }
    public synchronized void setPrioritizeCatchReservePoke(int reserve) {
        prioritizeCatchReservePoke = Math.max(0, Math.min(BALL_RESERVE_MAX, reserve));
    }
    public synchronized int prioritizeCatchReserveGreat() { return prioritizeCatchReserveGreat; }
    public synchronized void setPrioritizeCatchReserveGreat(int reserve) {
        prioritizeCatchReserveGreat = Math.max(0, Math.min(BALL_RESERVE_MAX, reserve));
    }
    public synchronized int prioritizeCatchReserveUltra() { return prioritizeCatchReserveUltra; }
    public synchronized void setPrioritizeCatchReserveUltra(int reserve) {
        prioritizeCatchReserveUltra = Math.max(0, Math.min(BALL_RESERVE_MAX, reserve));
    }
    public synchronized boolean isPrioritizeCatchActive() { return prioritizeCatchEnabled && prioritizeCatchActive; }
    public synchronized void resetPrioritizeCatchState() { prioritizeCatchActive = false; }

    public synchronized boolean requireBoostsForCatchAndClaim() { return requireBoostsForCatchAndClaim; }
    public synchronized void setRequireBoostsForCatchAndClaim(boolean enabled) {
        requireBoostsForCatchAndClaim = enabled;
    }

    /**
     * Hysteresis latch for catch-only mode when item bag reaches the configured fullness threshold.
     * Enters catch-only once bag occupancy >= threshold% and at least one ball type is above reserve.
     * Stays in catch-only until all three ball types drop to or below their reserve limits.
     */
    public synchronized boolean updatePrioritizeCatch(int bagUsed, int bagMax, boolean ballsKnown,
                                                      int pokeBalls, int greatBalls, int ultraBalls) {
        if (!prioritizeCatchEnabled) {
            prioritizeCatchActive = false;
            return false;
        }
        boolean atReserve = ballsKnown
            && pokeBalls <= prioritizeCatchReservePoke
            && greatBalls <= prioritizeCatchReserveGreat
            && ultraBalls <= prioritizeCatchReserveUltra;
        boolean overThreshold = bagUsed >= 0 && bagMax > 0
            && (bagUsed * 100L) >= ((long) bagMax * prioritizeCatchBagPercent);
        if (!prioritizeCatchActive) {
            if (overThreshold && ballsKnown && !atReserve) {
                prioritizeCatchActive = true;
            }
        } else if (atReserve) {
            prioritizeCatchActive = false;
        }
        return prioritizeCatchActive;
    }

    public synchronized int savedAutoAreaCatchRadiusM() {
        return savedAutoAreaCatchRadiusM;
    }

    public synchronized void setAutoAreaCatchRadiusM(int meters) {
        if (!validAutoAreaCatchRadiusM(meters)) {
            throw new IllegalArgumentException(
                "Auto Area Catch radius must be between " + AUTO_AREA_CATCH_MIN_M + " and " + AUTO_AREA_CATCH_MAX_M + " m.");
        }
        savedAutoAreaCatchRadiusM = meters;
        // A manual slider change takes precedence over this session's randomized radius.
        runtimeAutoAreaCatchOverrideM = null;
    }

    public synchronized int savedAutoAreaSpinRadiusM() {
        return savedAutoAreaSpinRadiusM;
    }

    public synchronized void setAutoAreaSpinRadiusM(int meters) {
        if (!validAutoAreaSpinRadiusM(meters)) {
            throw new IllegalArgumentException(
                "Auto Area Spin radius must be between " + AUTO_AREA_SPIN_MIN_M + " and " + AUTO_AREA_SPIN_MAX_M + " m.");
        }
        savedAutoAreaSpinRadiusM = meters;
        runtimeAutoAreaSpinOverrideM = null;
    }

    public synchronized boolean randomizeRadii() {
        return randomizeRadii;
    }

    public synchronized boolean autoWalkEnabled() {
        return autoWalkEnabled;
    }

    public synchronized void setAutoWalkEnabled(boolean on) {
        autoWalkEnabled = on;
    }

    public synchronized int autoWalkPoiCount() {
        return autoWalkPoiCount;
    }

    public synchronized void setAutoWalkPoiCount(int count) {
        if (count < AUTO_WALK_POI_MIN || count > AUTO_WALK_POI_MAX) {
            throw new IllegalArgumentException(
                "Auto-walk POI count must be between " + AUTO_WALK_POI_MIN + " and " + AUTO_WALK_POI_MAX + ".");
        }
        autoWalkPoiCount = count;
    }

    public synchronized boolean autoWalkLoop() {
        return autoWalkLoop;
    }

    public synchronized void setAutoWalkLoop(boolean loop) {
        autoWalkLoop = loop;
    }

    synchronized int planCycles() { return planCycles; }
    synchronized void setPlanCycles(int cycles) {
        if (cycles < 0 || cycles > 999) throw new IllegalArgumentException("Plan cycles must be 0–999 (0 = unlimited).");
        planCycles = cycles;
    }

    static String formatPlanCycles(int cycles) {
        return cycles <= 0 ? "∞" : cycles + "×";
    }

    public synchronized boolean showActionButton() {
        return showActionButton;
    }

    public synchronized void setShowActionButton(boolean show) {
        showActionButton = show;
    }

    public synchronized TrainerTeam.Mode autoTeamMode() { return autoTeamMode; }
    public synchronized void setAutoTeamMode(TrainerTeam.Mode mode) {
        autoTeamMode = mode == null ? TrainerTeam.Mode.RANDOM : mode;
    }

    public synchronized boolean autoResume() { return autoResume; }
    public synchronized void setAutoResume(boolean on) {
        autoResume = on;
    }

    synchronized boolean resumePending() { return resumePending; }
    synchronized boolean resumePresetMode() { return resumePresetMode; }
    synchronized int resumeCursor() { return resumeCursor; }
    synchronized int resumeCycle() { return resumeCycle; }

    synchronized void saveResumeSnapshot(boolean presetMode, int cursor, int cycle) {
        resumePending = true;
        resumePresetMode = presetMode;
        resumeCursor = Math.max(-1, cursor);
        resumeCycle = Math.max(1, Math.min(999, cycle));
    }

    synchronized void clearResumeSnapshot() {
        resumePending = false;
        resumePresetMode = false;
        resumeCursor = -1;
        resumeCycle = 1;
    }

    public synchronized boolean amBarExpanded() { return amBarExpanded; }
    public synchronized void setAmBarExpanded(boolean expanded) { amBarExpanded = expanded; }

    public synchronized int amBarScale() { return amBarScale; }
    public synchronized void setAmBarScale(int scale) { amBarScale = normalizeAmBarScale(scale); }

    public static int normalizeAmBarScale(int scale) {
        int clamped = Math.max(AM_BAR_SCALE_MIN, Math.min(AM_BAR_SCALE_MAX, scale));
        int offset = clamped - AM_BAR_SCALE_MIN;
        int snapped = Math.round((float) offset / AM_BAR_SCALE_STEP) * AM_BAR_SCALE_STEP;
        return Math.max(AM_BAR_SCALE_MIN, Math.min(AM_BAR_SCALE_MAX, AM_BAR_SCALE_MIN + snapped));
    }

    public synchronized int amBarAmoledMode() { return amBarAmoledMode; }
    public synchronized void setAmBarAmoledMode(int mode) {
        if (mode < AM_BAR_AMOLED_ASK || mode > AM_BAR_AMOLED_MAP) {
            throw new IllegalArgumentException("Invalid AMOLED bar mode");
        }
        amBarAmoledMode = mode;
    }

    public static String formatAmBarAmoledMode(int mode) {
        if (mode == AM_BAR_AMOLED_MAP) return "2D Map";
        if (mode == AM_BAR_AMOLED_ASK) return "Ask";
        return "Minimal";
    }

    public synchronized int amBarCorner() { return amBarCorner; }
    public synchronized void setAmBarCorner(int corner) {
        if (corner < AM_BAR_CORNER_TOP_LEFT || corner > AM_BAR_CORNER_BOTTOM_RIGHT) {
            throw new IllegalArgumentException("Invalid AM floating bar corner");
        }
        amBarCorner = corner;
    }

    public static String formatAmBarCorner(int corner) {
        switch (corner) {
            case AM_BAR_CORNER_TOP_RIGHT: return "Top right";
            case AM_BAR_CORNER_BOTTOM_LEFT: return "Bottom left";
            case AM_BAR_CORNER_BOTTOM_RIGHT: return "Bottom right";
            default: return "Top left";
        }
    }

    public synchronized boolean amBarShowShortcuts() { return amBarShowShortcuts; }
    public synchronized void setAmBarShowShortcuts(boolean show) { amBarShowShortcuts = show; }

    public synchronized java.util.List<BarIcon> barIconOrder() {
        return new java.util.ArrayList<>(amBarOrder);
    }

    public synchronized java.util.List<BarIcon> enabledBarIcons() {
        return enabledBarIconsLocked();
    }

    private java.util.List<BarIcon> enabledBarIconsLocked() {
        java.util.List<BarIcon> out = new java.util.ArrayList<>();
        for (BarIcon icon : amBarOrder) if (amBarEnabled.contains(icon)) out.add(icon);
        return out;
    }

    public synchronized boolean barIconEnabled(BarIcon icon) {
        return icon != null && amBarEnabled.contains(icon);
    }

    public synchronized void setBarIconEnabled(BarIcon icon, boolean enabled) {
        if (icon == null) return;
        if (enabled) amBarEnabled.add(icon);
        else amBarEnabled.remove(icon);
    }

    public synchronized boolean moveBarIcon(int from, int to) {
        if (from < 0 || from >= amBarOrder.size() || to < 0 || to >= amBarOrder.size() || from == to) return false;
        BarIcon moved = amBarOrder.remove(from);
        amBarOrder.add(to, moved);
        return true;
    }

    public synchronized void resetAmBarDefaults() {
        amBarExpanded = true;
        amBarScale = AM_BAR_SCALE_DEFAULT;
        amBarAmoledMode = AM_BAR_AMOLED_MINIMAL;
        amBarCorner = AM_BAR_CORNER_TOP_LEFT;
        amBarShowShortcuts = true;
        amBarOrder.clear();
        amBarOrder.addAll(java.util.Arrays.asList(BarIcon.values()));
        amBarEnabled.clear();
        amBarEnabled.addAll(java.util.Arrays.asList(BarIcon.values()));
    }

    private void readBarIcons(String rawOrder, String rawEnabled) {
        amBarOrder.clear();
        if (rawOrder != null && !rawOrder.trim().isEmpty()) {
            for (String token : rawOrder.split(",")) {
                BarIcon icon = BarIcon.fromId(token);
                if (icon != null && !amBarOrder.contains(icon)) amBarOrder.add(icon);
            }
        }
        for (BarIcon icon : BarIcon.values()) {
            if (!amBarOrder.contains(icon)) amBarOrder.add(icon);
        }
        amBarEnabled.clear();
        if (rawEnabled == null) {
            amBarEnabled.addAll(java.util.Arrays.asList(BarIcon.values()));
        } else if (!rawEnabled.trim().isEmpty()) {
            for (String token : rawEnabled.split(",")) {
                BarIcon icon = BarIcon.fromId(token);
                if (icon != null) amBarEnabled.add(icon);
            }
        }
    }

    static String formatBarIcons(java.util.Collection<BarIcon> icons) {
        StringBuilder sb = new StringBuilder();
        if (icons != null) {
            for (BarIcon icon : icons) {
                if (icon == null) continue;
                if (sb.length() > 0) sb.append(',');
                sb.append(icon.id);
            }
        }
        return sb.toString();
    }

    public synchronized int savedWalkSpeedKmh() {
        return savedWalkSpeedKmh;
    }

    public synchronized void setWalkSpeedKmh(int kmh) {
        if (!validWalkSpeedKmh(kmh)) {
            throw new IllegalArgumentException(
                "Walk speed must be between " + WALK_SPEED_MIN_KMH + " and " + WALK_SPEED_MAX_KMH + " km/h.");
        }
        savedWalkSpeedKmh = kmh;
    }

    public synchronized boolean randomizeWalkSpeed() {
        return randomizeWalkSpeed;
    }

    public synchronized void setRandomizeWalkSpeed(boolean on) {
        randomizeWalkSpeed = on;
        if (!active) return;
        if (on) rollRandomWalkSpeedOverride();
        else runtimeWalkSpeedOverrideKmh = null;
    }

    public synchronized int walkSpeedRandomMinKmh() {
        return walkSpeedRandomMinKmh;
    }

    public synchronized void setWalkSpeedRandomMinKmh(int kmh) {
        if (!validWalkSpeedKmh(kmh)) {
            throw new IllegalArgumentException(
                "Min random walk speed must be between " + WALK_SPEED_MIN_KMH + " and " + WALK_SPEED_MAX_KMH + " km/h.");
        }
        walkSpeedRandomMinKmh = kmh;
        if (walkSpeedRandomMaxKmh < kmh) walkSpeedRandomMaxKmh = kmh;
    }

    public synchronized int walkSpeedRandomMaxKmh() {
        return walkSpeedRandomMaxKmh;
    }

    public synchronized void setWalkSpeedRandomMaxKmh(int kmh) {
        if (!validWalkSpeedKmh(kmh)) {
            throw new IllegalArgumentException(
                "Max random walk speed must be between " + WALK_SPEED_MIN_KMH + " and " + WALK_SPEED_MAX_KMH + " km/h.");
        }
        walkSpeedRandomMaxKmh = kmh;
        if (walkSpeedRandomMinKmh > kmh) walkSpeedRandomMinKmh = kmh;
    }

    public synchronized int walkSpeedIntervalS() {
        return walkSpeedIntervalS;
    }

    public synchronized void setWalkSpeedIntervalS(int seconds) {
        if (!validWalkSpeedIntervalS(seconds)) {
            throw new IllegalArgumentException(
                "Walk speed randomize interval must be between " + WALK_SPEED_INTERVAL_MIN_S + " and " + WALK_SPEED_INTERVAL_MAX_S + " s.");
        }
        walkSpeedIntervalS = seconds;
    }

    public synchronized Integer runtimeWalkSpeedOverrideKmh() {
        return runtimeWalkSpeedOverrideKmh;
    }

    public synchronized void setRuntimeWalkSpeedOverrideKmh(Integer kmh) {
        if (kmh != null && !validWalkSpeedKmh(kmh)) {
            throw new IllegalArgumentException(
                "Temporary walk speed must be between " + WALK_SPEED_MIN_KMH + " and " + WALK_SPEED_MAX_KMH + " km/h.");
        }
        runtimeWalkSpeedOverrideKmh = kmh;
    }

    public synchronized int rollRandomWalkSpeedOverride() {
        int lo = walkSpeedRandomMinKmh;
        int hi = Math.max(lo, walkSpeedRandomMaxKmh);
        int rolled = lo + random.nextInt(hi - lo + 1);
        runtimeWalkSpeedOverrideKmh = rolled;
        return rolled;
    }

    public synchronized int resolveWalkSpeedKmh() {
        if (!active) return UNMANAGED_RADIUS_M;
        AutomationManagerPlan.Step step = activity;
        int override = step == null ? -1 : dailyRouteActive ? step.routeSpeed : step.speed;
        if (override >= 0) return override;
        if (runtimeWalkSpeedOverrideKmh != null) return runtimeWalkSpeedOverrideKmh;
        return savedWalkSpeedKmh;
    }

    public synchronized void setRandomizeRadii(boolean on) {
        randomizeRadii = on;
    }

    synchronized boolean randomizeAttempt(boolean catchLane) {
        if (!active || !randomizeRadii || activityBlocksCatchSpin()) return false;
        AutomationManagerPlan.Step step = activity;
        if (catchLane) {
            int override = step == null ? -1 : dailyRouteActive ? step.routeCatchM : step.catchM;
            return override < 0 && runtimeAutoAreaCatchOverrideM == null && savedAutoAreaCatchRadiusM > AUTO_AREA_RANDOM_MIN_M;
        }
        int override = step == null ? -1 : dailyRouteActive ? step.routeSpinM : step.spinM;
        return override < 0 && runtimeAutoAreaSpinOverrideM == null && savedAutoAreaSpinRadiusM > AUTO_AREA_RANDOM_MIN_M;
    }

    public synchronized boolean active() {
        return active;
    }

    synchronized Object sessionToken() { return sessionToken; }

    public synchronized void setActive(boolean on) {
        setActive(on, false);
    }

    synchronized void setActive(boolean on, boolean preset) {
        boolean changed = active != on;
        if (changed) sessionToken = new Object();
        active = on;
        actionPreset = on && preset;
        if (!on) {
            activity = null;
            hasPlan = false;
            dailyRouteActive = false;
            dailyIncenseActive = false;
            waitingForActivity = false;
            maintenanceActive = false;
            runtimeAutoAreaCatchOverrideM = null;
            runtimeAutoAreaSpinOverrideM = null;
            runtimeWalkSpeedOverrideKmh = null;
        } else if (changed) {
            if (randomizeWalkSpeed) rollRandomWalkSpeedOverride();
        }
    }

    public synchronized Integer runtimeAutoAreaCatchOverrideM() {
        return runtimeAutoAreaCatchOverrideM;
    }

    public synchronized void setRuntimeAutoAreaCatchOverrideM(Integer meters) {
        if (meters != null && !validAutoAreaCatchRadiusM(meters)) {
            throw new IllegalArgumentException(
                "Temporary Auto Area Catch radius must be between " + AUTO_AREA_CATCH_MIN_M + " and " + AUTO_AREA_CATCH_MAX_M + " m.");
        }
        runtimeAutoAreaCatchOverrideM = meters;
    }

    public synchronized Integer runtimeAutoAreaSpinOverrideM() {
        return runtimeAutoAreaSpinOverrideM;
    }

    public synchronized void setRuntimeAutoAreaSpinOverrideM(Integer meters) {
        if (meters != null && !validAutoAreaSpinRadiusM(meters)) {
            throw new IllegalArgumentException(
                "Temporary Auto Area Spin radius must be between " + AUTO_AREA_SPIN_MIN_M + " and " + AUTO_AREA_SPIN_MAX_M + " m.");
        }
        runtimeAutoAreaSpinOverrideM = meters;
    }

    public synchronized void releaseTemporaryOverrides() {
        runtimeAutoAreaCatchOverrideM = null;
        runtimeAutoAreaSpinOverrideM = null;
        runtimeWalkSpeedOverrideKmh = null;
    }

    public synchronized void resetRuntime() {
        setActive(false);
    }

    synchronized boolean activityBlocksCatchSpin() {
        return activityBlocksCatchSpin(false);
    }

    synchronized boolean activityBlocksCatchSpin(boolean traveling) {
        if (!active || !hasPlan) return false;
        if (waitingForActivity || maintenanceActive) return true;
        AutomationManagerPlan.Step step = activity;
        if (step == null) return true;
        switch (step.kind) {
            case WALK:
            case ROUTE:
            case BREAK:
                return false;
            case DAILIES:
                return !dailyRouteActive && !dailyIncenseActive;
            case ROCKET:
            case RAID:
            case MAX:
            case GYM:
                return !traveling;
            default:
                return true;
        }
    }

    /**
     * Resolves the effective manager Auto Area Catch radius:
     * <ul>
     *   <li>{@link #UNMANAGED_RADIUS_M} (-1) when the manager is inactive</li>
     *   <li>0 when Shiny Scanner temporarily suspends Auto Area Catch (saved value preserved)</li>
     *   <li>0 when the active plan step does not allow Catch &amp; Spin</li>
     *   <li>the temporary runtime override when present, otherwise the saved manager default (0..50)</li>
     * </ul>
     */
    public synchronized int resolveAutoAreaCatchRadiusM(boolean shinyScannerActive) {
        return resolveAutoAreaCatchRadiusM(shinyScannerActive, false);
    }

    public synchronized int resolveAutoAreaCatchRadiusM(boolean shinyScannerActive, boolean traveling) {
        if (!active) return UNMANAGED_RADIUS_M;
        if (shinyScannerActive) return 0;
        if (activityBlocksCatchSpin(traveling)) return 0;
        if (traveling && !catchWhileTraveling) return 0;
        AutomationManagerPlan.Step step = activity;
        int override = step == null ? -1 : dailyRouteActive ? step.routeCatchM : step.catchM;
        if (override >= 0) return override;
        if (runtimeAutoAreaCatchOverrideM != null) return runtimeAutoAreaCatchOverrideM;
        return savedAutoAreaCatchRadiusM;
    }

    /**
     * Resolves the effective manager Auto Area Spin radius:
     * <ul>
     *   <li>{@link #UNMANAGED_RADIUS_M} (-1) when the manager is inactive</li>
     *   <li>0 when the active plan step does not allow Catch &amp; Spin</li>
     *   <li>the temporary runtime override when present, otherwise the saved manager default (0..80)</li>
     * </ul>
     */
    public synchronized int resolveAutoAreaSpinRadiusM() {
        return resolveAutoAreaSpinRadiusM(false);
    }

    public synchronized int resolveAutoAreaSpinRadiusM(boolean traveling) {
        if (!active) return UNMANAGED_RADIUS_M;
        if (activityBlocksCatchSpin(traveling)) return 0;
        if (traveling && !spinWhileTraveling) return 0;
        AutomationManagerPlan.Step step = activity;
        int override = step == null ? -1 : dailyRouteActive ? step.routeSpinM : step.spinM;
        if (override >= 0) return override;
        if (runtimeAutoAreaSpinOverrideM != null) return runtimeAutoAreaSpinOverrideM;
        return savedAutoAreaSpinRadiusM;
    }

    public synchronized boolean isAutoAreaCatchSuspended(boolean shinyScannerActive) {
        return active && shinyScannerActive;
    }

    public synchronized boolean isCatchLaneHeld(boolean shinyScannerActive) {
        return isCatchLaneHeld(shinyScannerActive, false);
    }

    public synchronized boolean isCatchLaneHeld(boolean shinyScannerActive, boolean traveling) {
        return active && resolveAutoAreaCatchRadiusM(shinyScannerActive, traveling) == 0;
    }

    public synchronized boolean isSpinLaneHeld() {
        return isSpinLaneHeld(false);
    }

    public synchronized boolean isSpinLaneHeld(boolean traveling) {
        return active && resolveAutoAreaSpinRadiusM(traveling) == 0;
    }

    synchronized boolean catchWhileTraveling() { return catchWhileTraveling; }

    synchronized void setCatchWhileTraveling(boolean enabled) {
        catchWhileTraveling = enabled;
        catchAndSpinWhileTraveling = catchWhileTraveling && spinWhileTraveling;
    }

    synchronized boolean spinWhileTraveling() { return spinWhileTraveling; }

    synchronized void setSpinWhileTraveling(boolean enabled) {
        spinWhileTraveling = enabled;
        catchAndSpinWhileTraveling = catchWhileTraveling && spinWhileTraveling;
    }

    synchronized boolean catchAndSpinWhileTraveling() { return catchWhileTraveling || spinWhileTraveling; }

    synchronized void setCatchAndSpinWhileTraveling(boolean enabled) {
        catchAndSpinWhileTraveling = enabled;
        catchWhileTraveling = enabled;
        spinWhileTraveling = enabled;
    }

    public synchronized boolean pauseDuringCooldown() {
        return pauseDuringCooldown;
    }

    synchronized boolean batchCatch() { return batchCatch; }

    synchronized int smartCatchSpeed(int standalone) {
        // Standalone Ludicrous (5) opens eight encounters. Fastest (2) keeps its throw delay with one lane.
        if (smartCatchSpeed >= 0) return smartCatchSpeed;
        return standalone == 5 ? 2 : standalone;
    }

    synchronized void setSmartCatchSpeed(int speed) {
        if (speed < 0 || speed > 4) throw new IllegalArgumentException("Expected a single-lane catch speed");
        smartCatchSpeed = speed;
    }

    synchronized void setBatchCatch(boolean enabled) {
        if (batchCatch != enabled) sessionToken = new Object();
        batchCatch = enabled;
    }

    synchronized boolean presetActive() { return active && actionPreset; }

    synchronized boolean batchCatchActive() { return presetActive() && batchCatch; }

    public synchronized void setPauseDuringCooldown(boolean pause) {
        pauseDuringCooldown = pause;
    }

    public synchronized boolean isCooldownPaused(boolean cooldownActive) {
        return active && pauseDuringCooldown && cooldownActive;
    }
}
