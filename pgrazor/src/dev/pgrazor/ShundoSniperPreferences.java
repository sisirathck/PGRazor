package dev.pgrazor;

import java.util.Properties;

/**
 * Pure Java per-step configuration for Shiny Sniper inside Automation Manager plans.
 * Standalone global ShundoSniper preferences remain authoritative outside AM steps.
 */
final class ShundoSniperPreferences {
    static final int EXIT_SHINIES = 0, EXIT_MINUTES = 1, EXIT_MANUAL = 2;
    static final String[] EXIT_LABELS = {"Stop after N catches", "Stop after M minutes", "Until manually stopped"};
    static final int TARGET_DEFAULT = 1, TARGET_MIN = 1, TARGET_MAX = 99;
    static final int MINUTES_DEFAULT = 30, MINUTES_MIN = 1, MINUTES_MAX = 720;
    static final int[] MIN_IVS = {100, 90, 80, 0};
    static final int[] GAPS = {0, 10, 30, 60, 90};
    static final int[] MAX_KMS = {0, 1, 5, 10, 25, 50, 100, 500};

    public int exitMode = EXIT_SHINIES;
    public int targetShinies = TARGET_DEFAULT;
    public int maxMinutes = MINUTES_DEFAULT;
    public int minIv = 100;
    public boolean catchAll = false;
    public boolean backgroundsOnly = false;
    public boolean excludeCaught = false;
    public boolean walkToTargets = false;
    public int gapSeconds = 10;
    public int maxKm = 0;
    public boolean returnToStart = true;
    public String species = "";
    public String excluded = "";

    private static boolean contains(int[] values, int v) {
        for (int candidate : values) if (candidate == v) return true;
        return false;
    }

    ShundoSniperPreferences copy() {
        ShundoSniperPreferences c = new ShundoSniperPreferences();
        c.exitMode = exitMode;
        c.targetShinies = targetShinies;
        c.maxMinutes = maxMinutes;
        c.minIv = minIv;
        c.catchAll = catchAll;
        c.backgroundsOnly = backgroundsOnly;
        c.excludeCaught = excludeCaught;
        c.walkToTargets = walkToTargets;
        c.gapSeconds = gapSeconds;
        c.maxKm = maxKm;
        c.returnToStart = returnToStart;
        c.species = species == null ? "" : species;
        c.excluded = excluded == null ? "" : excluded;
        return c;
    }

    void validate() {
        if (exitMode < EXIT_SHINIES || exitMode > EXIT_MANUAL) {
            throw new IllegalArgumentException("Choose a valid Shiny Sniper stop condition.");
        }
        if (targetShinies < TARGET_MIN || targetShinies > TARGET_MAX) {
            throw new IllegalArgumentException("Target catches must be " + TARGET_MIN + "-" + TARGET_MAX + ".");
        }
        if (maxMinutes < MINUTES_MIN || maxMinutes > MINUTES_MAX) {
            throw new IllegalArgumentException("Duration must be " + MINUTES_MIN + "-" + MINUTES_MAX + " minutes.");
        }
        if (!contains(MIN_IVS, minIv)) {
            throw new IllegalArgumentException("Choose a supported Min IV.");
        }
        if (!contains(GAPS, gapSeconds)) {
            throw new IllegalArgumentException("Choose a supported teleport gap.");
        }
        if (!contains(MAX_KMS, maxKm)) {
            throw new IllegalArgumentException("Choose a supported max distance.");
        }
    }

    private static int intProp(Properties p, String key, int fallback, int min, int max) {
        try {
            int v = Integer.parseInt(p.getProperty("sniperStep" + key, ""));
            return v >= min && v <= max ? v : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static boolean boolProp(Properties p, String key, boolean fallback) {
        String raw = p.getProperty("sniperStep" + key);
        return "true".equals(raw) ? true : "false".equals(raw) ? false : fallback;
    }

    void read(Properties p) {
        exitMode = intProp(p, "ExitMode", EXIT_SHINIES, EXIT_SHINIES, EXIT_MANUAL);
        targetShinies = intProp(p, "Target", TARGET_DEFAULT, TARGET_MIN, TARGET_MAX);
        maxMinutes = intProp(p, "MaxMinutes", MINUTES_DEFAULT, MINUTES_MIN, MINUTES_MAX);
        minIv = intProp(p, "MinIv", 100, 0, 100);
        if (!contains(MIN_IVS, minIv)) minIv = 100;
        catchAll = boolProp(p, "CatchAll", false);
        backgroundsOnly = boolProp(p, "Backgrounds", false);
        excludeCaught = boolProp(p, "ExcludeCaught", false);
        walkToTargets = boolProp(p, "Walk", false);
        gapSeconds = intProp(p, "Gap", 10, 0, 90);
        if (!contains(GAPS, gapSeconds)) gapSeconds = 10;
        maxKm = intProp(p, "MaxKm", 0, 0, 500);
        if (!contains(MAX_KMS, maxKm)) maxKm = 0;
        returnToStart = boolProp(p, "ReturnToStart", true);
        species = p.getProperty("sniperStepSpecies", "");
        excluded = p.getProperty("sniperStepExcluded", "");
        if (species == null) species = "";
        if (excluded == null) excluded = "";
    }

    void write(Properties p) {
        p.setProperty("sniperStepExitMode", String.valueOf(exitMode));
        p.setProperty("sniperStepTarget", String.valueOf(targetShinies));
        p.setProperty("sniperStepMaxMinutes", String.valueOf(maxMinutes));
        p.setProperty("sniperStepMinIv", String.valueOf(minIv));
        p.setProperty("sniperStepCatchAll", String.valueOf(catchAll));
        p.setProperty("sniperStepBackgrounds", String.valueOf(backgroundsOnly));
        p.setProperty("sniperStepExcludeCaught", String.valueOf(excludeCaught));
        p.setProperty("sniperStepWalk", String.valueOf(walkToTargets));
        p.setProperty("sniperStepGap", String.valueOf(gapSeconds));
        p.setProperty("sniperStepMaxKm", String.valueOf(maxKm));
        p.setProperty("sniperStepReturnToStart", String.valueOf(returnToStart));
        p.setProperty("sniperStepSpecies", species == null ? "" : species);
        p.setProperty("sniperStepExcluded", excluded == null ? "" : excluded);
    }

    String summary() {
        String exit = exitMode == EXIT_MINUTES ? maxMinutes + " min"
            : exitMode == EXIT_MANUAL ? "Until stopped"
            : targetShinies + (targetShinies == 1 ? (catchAll ? " catch" : " shiny") : (catchAll ? " catches" : " shinies"));
        String iv = minIv <= 0 ? "Any IV" : minIv + "%+";
        String move = walkToTargets ? "Walk" : "Teleport";
        return exit + " · " + iv + " · " + move + (returnToStart ? " · return" : "");
    }
}
