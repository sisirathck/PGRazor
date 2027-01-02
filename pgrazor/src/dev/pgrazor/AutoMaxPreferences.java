package dev.pgrazor;

import java.util.Properties;

/**
 * Pure Java Auto Max configuration, held by {@link AutoMax} and edited as a detached copy by
 * {@link AutoMaxDialog}. {@link #read(Properties)} repairs each persisted field on its own; no running
 * flag is stored.
 */
public final class AutoMaxPreferences {
    /** Tier bits, in display order (the native controller uses the same order). */
    public static final int TIER_1 = 1, TIER_2 = 2, TIER_3 = 4, TIER_4 = 8, TIER_5 = 16, TIER_GIGANTAMAX = 32, TIER_SPECIAL = 64;
    public static final int TIER_MASK_ALL = 127, TIER_DEFAULT = TIER_1 | TIER_2 | TIER_3;
    public static final String[] TIER_LABELS =
        {"1-star", "2-star", "3-star", "4-star", "5-star (Legendary)", "Gigantamax (6-star)", "Other special battles"};
    public static final int MAX_BATTLES_DEFAULT = 10, MAX_BATTLES_MIN = 1, MAX_BATTLES_MAX = 999;
    public static final int MIN_PLAYERS_DEFAULT = 1, MIN_PLAYERS_MIN = 1, MIN_PLAYERS_MAX = 40;
    public static final int WAIT_DEFAULT = 60, WAIT_MIN = 15, WAIT_MAX = 120;
    public static final int IDLE_SKIP_DEFAULT = 0, IDLE_SKIP_MIN = 0, IDLE_SKIP_MAX = 600;
    public static final int[] IDLE_SKIP_CHOICES = {0, 30, 60, 120, 180, 300};
    /** Allowed distance limits in kilometres; 0 is no limit. */
    public static final int[] DISTANCE_CHOICES_KM = {0, 1, 2, 5, 10};

    /** Which battle tiers to join; at least one. */
    public int tierMask = TIER_DEFAULT;
    /** Canonical comma-separated National Dex IDs (see {@link AutoRaidPreferences#normalizeBosses}); empty is any boss. */
    public String bosses = "";
    /** Per-boss battle limits ("dex:max,..."); empty means no per-boss limits. */
    public String bossLimits = "";
    /** Stop after this many battles that reached a result. */
    public int maxBattles = MAX_BATTLES_DEFAULT;
    /** Trainers, including you, needed in the lobby before readying up. */
    public int minPlayers = MIN_PLAYERS_DEFAULT;
    /** Seconds to wait in the lobby before skipping or proceeding. */
    public int waitSeconds = WAIT_DEFAULT;
    /** Walk to each Power Spot (the default) instead of teleporting. */
    public boolean walk = true;
    /** Only battle within this many kilometres of where the session started; 0 is no limit. */
    public int maxDistanceKm = 2;
    /** After a win, add one of the battle Pokémon to the Power Spot when the game offers it. */
    public boolean station = false;
    /** Also visit nearby Power Spots showing Max Particles to collect them. */
    public boolean collect = true;
    /** Bonus berry override for Max Battle catches (0 = use global encounter berry setting). */
    public int berryMode = AutoRaidPreferences.BERRY_NONE;
    /** Stop session when not enough Max Particles are available for a battle. */
    public boolean stopWhenOutOfMp = false;
    /** Skip Max Battles between 9:00 PM and 6:00 AM local time (checked by default). */
    public boolean skipOutsideBattleHours = true;
    /** In Automation Manager plans, skip to the next step if no Power Spot is found for this many seconds (0 = wait). */
    public int idleSkipSeconds = IDLE_SKIP_DEFAULT;

    /** True when local hourOfDay (0-23) is outside the 6:00 AM–9:00 PM Max Battle window. */
    public static boolean isOutsideBattleHours(int hourOfDay) {
        return hourOfDay < 6 || hourOfDay >= 21;
    }

    /** True when the current local device time is outside 6:00 AM–9:00 PM. */
    public static boolean isOutsideBattleHoursNow() {
        return isOutsideBattleHours(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY));
    }

    public static boolean validBerry(int id) {
        return id == AutoRaidPreferences.BERRY_NONE
            || id == AutoRaidPreferences.BERRY_RAZZ
            || id == AutoRaidPreferences.BERRY_PINAP
            || id == AutoRaidPreferences.BERRY_GOLDEN_RAZZ
            || id == AutoRaidPreferences.BERRY_SILVER_PINAP;
    }

    public static boolean validDistance(int km) {
        for (int choice : DISTANCE_CHOICES_KM) if (choice == km) return true;
        return false;
    }
    public static String distanceSummary(int km) { return km <= 0 ? "No limit" : km + " km"; }

    /** The chosen tiers, e.g. "1-star, 2-star, 3-star". */
    public static String tierSummary(int mask) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < TIER_LABELS.length; i++)
            if ((mask & (1 << i)) != 0) { if (out.length() > 0) out.append(", "); out.append(TIER_LABELS[i]); }
        return out.length() == 0 ? "None" : out.toString();
    }

    public synchronized AutoMaxPreferences copy() {
        AutoMaxPreferences c = new AutoMaxPreferences();
        c.tierMask = tierMask;
        c.bosses = bosses;
        c.bossLimits = bossLimits;
        c.maxBattles = maxBattles;
        c.minPlayers = minPlayers;
        c.waitSeconds = waitSeconds;
        c.walk = walk;
        c.maxDistanceKm = maxDistanceKm;
        c.station = station;
        c.collect = collect;
        c.berryMode = berryMode;
        c.stopWhenOutOfMp = stopWhenOutOfMp;
        c.skipOutsideBattleHours = skipOutsideBattleHours;
        c.idleSkipSeconds = idleSkipSeconds;
        return c;
    }

    /** Throws {@link IllegalArgumentException} describing the first field that cannot be launched. */
    public synchronized void validate() {
        if (tierMask <= 0 || (tierMask & ~TIER_MASK_ALL) != 0)
            throw new IllegalArgumentException("Choose at least one kind of Max Battle.");
        if (bosses == null || !AutoRaidPreferences.normalizeBosses(bosses).equals(bosses))
            throw new IllegalArgumentException("Boss list must be comma-separated Dex IDs (1-2000), sorted and unique.");
        if (bossLimits == null || !AutoRaidPreferences.normalizeBossLimits(bossLimits, bosses).equals(bossLimits))
            throw new IllegalArgumentException("Boss limits must be for chosen bosses, 1-" + AutoRaidPreferences.MAX_RAIDS_MAX + " each.");
        if (maxBattles < MAX_BATTLES_MIN || maxBattles > MAX_BATTLES_MAX)
            throw new IllegalArgumentException("Maximum battles must be " + MAX_BATTLES_MIN + "-" + MAX_BATTLES_MAX + ".");
        if (minPlayers < MIN_PLAYERS_MIN || minPlayers > MIN_PLAYERS_MAX)
            throw new IllegalArgumentException("Minimum trainers must be " + MIN_PLAYERS_MIN + "-" + MIN_PLAYERS_MAX + ".");
        if (waitSeconds < WAIT_MIN || waitSeconds > WAIT_MAX)
            throw new IllegalArgumentException("Lobby wait must be " + WAIT_MIN + "-" + WAIT_MAX + " seconds.");
        if (!validDistance(maxDistanceKm))
            throw new IllegalArgumentException("Choose a distance limit of 1, 2, 5 or 10 km, or no limit.");
        if (!validBerry(berryMode))
            throw new IllegalArgumentException("Choose a supported bonus berry.");
        if (idleSkipSeconds < IDLE_SKIP_MIN || idleSkipSeconds > IDLE_SKIP_MAX)
            throw new IllegalArgumentException("No-target skip timeout must be 0-" + IDLE_SKIP_MAX + " seconds.");
    }

    private static int number(Properties p, String key, int fallback, int min, int max) {
        try { int n = Integer.parseInt(p.getProperty("autoMax" + key, "")); return n >= min && n <= max ? n : fallback; }
        catch (NumberFormatException e) { return fallback; }
    }
    private static boolean flag(Properties p, String key, boolean fallback) {
        String s = p.getProperty("autoMax" + key);
        return "true".equals(s) ? true : "false".equals(s) ? false : fallback;
    }

    public synchronized void read(Properties p) {
        tierMask = number(p, "TierMask", TIER_DEFAULT, 1, TIER_MASK_ALL);
        try { bosses = AutoRaidPreferences.normalizeBosses(p.getProperty("autoMaxBosses", "")); }
        catch (IllegalArgumentException e) { bosses = ""; }
        try { bossLimits = AutoRaidPreferences.normalizeBossLimits(p.getProperty("autoMaxBossLimits", ""), bosses); }
        catch (IllegalArgumentException e) { bossLimits = ""; }
        maxBattles = number(p, "MaxBattles", MAX_BATTLES_DEFAULT, MAX_BATTLES_MIN, MAX_BATTLES_MAX);
        minPlayers = number(p, "MinPlayers", MIN_PLAYERS_DEFAULT, MIN_PLAYERS_MIN, MIN_PLAYERS_MAX);
        waitSeconds = number(p, "WaitSeconds", WAIT_DEFAULT, WAIT_MIN, WAIT_MAX);
        walk = flag(p, "Walk", true);
        maxDistanceKm = number(p, "MaxDistanceKm", 2, 0, 10);
        if (!validDistance(maxDistanceKm)) maxDistanceKm = 2;
        station = flag(p, "Station", false);
        collect = flag(p, "Collect", true);
        berryMode = number(p, "BerryMode", AutoRaidPreferences.BERRY_NONE, 0, AutoRaidPreferences.BERRY_SILVER_PINAP);
        if (!validBerry(berryMode)) berryMode = AutoRaidPreferences.BERRY_NONE;
        stopWhenOutOfMp = flag(p, "StopWhenOutOfMp", false);
        skipOutsideBattleHours = flag(p, "SkipOutsideBattleHours", true);
        idleSkipSeconds = number(p, "IdleSkipSeconds", IDLE_SKIP_DEFAULT, IDLE_SKIP_MIN, IDLE_SKIP_MAX);
    }

    public synchronized void write(Properties p) {
        p.setProperty("autoMaxTierMask", String.valueOf(tierMask));
        p.setProperty("autoMaxBosses", bosses == null ? "" : bosses);
        p.setProperty("autoMaxBossLimits", bossLimits == null ? "" : bossLimits);
        p.setProperty("autoMaxMaxBattles", String.valueOf(maxBattles));
        p.setProperty("autoMaxMinPlayers", String.valueOf(minPlayers));
        p.setProperty("autoMaxWaitSeconds", String.valueOf(waitSeconds));
        p.setProperty("autoMaxWalk", String.valueOf(walk));
        p.setProperty("autoMaxMaxDistanceKm", String.valueOf(maxDistanceKm));
        p.setProperty("autoMaxStation", String.valueOf(station));
        p.setProperty("autoMaxCollect", String.valueOf(collect));
        p.setProperty("autoMaxBerryMode", String.valueOf(berryMode));
        p.setProperty("autoMaxStopWhenOutOfMp", String.valueOf(stopWhenOutOfMp));
        p.setProperty("autoMaxSkipOutsideBattleHours", String.valueOf(skipOutsideBattleHours));
        p.setProperty("autoMaxIdleSkipSeconds", String.valueOf(idleSkipSeconds));
    }
}
