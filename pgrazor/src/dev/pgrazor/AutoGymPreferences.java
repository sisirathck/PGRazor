package dev.pgrazor;

import java.util.Properties;

/**
 * Pure Java Auto Gym configuration, held by {@link AutoGym} and edited as a detached copy by
 * {@link AutoGymDialog}. {@link #read(Properties)} repairs each persisted field on its own; no running
 * flag is stored.
 */
public final class AutoGymPreferences {
    /** Allowed area sizes in metres around where the session starts. */
    public static final int[] RADIUS_CHOICES_M = {250, 500, 1000, 2000, 5000, 10000};
    public static final int RADIUS_DEFAULT_M = 10000;
    /** Gyms to take down before stopping; 0 runs uncapped (Priority 1 grabs all free slots up to 20). */
    public static final int MAX_GYMS_MIN = 0, MAX_GYMS_MAX = 1000;
    /** Priority 1 free/neutral defender placement cap (1–20 total active; default 20). */
    public static final int MAX_PLACE_DEFENDERS_MIN = 1, MAX_PLACE_DEFENDERS_MAX = 20, MAX_PLACE_DEFENDERS_DEFAULT = 20;
    /** Priority 2 maintenance defender target (1–20; default 5). */
    public static final int TARGET_DEFENDERS_MIN = 1, TARGET_DEFENDERS_MAX = 20, TARGET_DEFENDERS_DEFAULT = 5;
    /** Per-run time budget in minutes so Auto Gym never starves AM rotation (1–60; default 12). */
    public static final int MAX_RUN_MIN = 1, MAX_RUN_MAX = 60, MAX_RUN_DEFAULT = 12;

    /** Only gyms within this many metres of where the session started. */
    public int radiusM = RADIUS_DEFAULT_M;
    /** Legacy win limit; 0 leaves Priority 1 uncapped up to {@link #maxPlaceDefenders}. */
    public int maxGyms = 0;
    /** Priority 1: stop placing free/neutral defenders once this many total defenders are active. */
    public int maxPlaceDefenders = MAX_PLACE_DEFENDERS_DEFAULT;
    /** Priority 2: maintain this many defenders via easiest enemy gyms. */
    public int targetDefenders = TARGET_DEFENDERS_DEFAULT;
    /** Maximum duration of a single Auto Gym run in minutes. */
    public int maxRunMinutes = MAX_RUN_DEFAULT;
    /** Teleport respecting cooldown by default (walk = false). */
    public boolean walk = false;
    /** Place a defender in defeated gyms and in nearby neutral/vacant gyms. */
    public boolean deploy = true;
    /** Prefer Pokémon with the configured Gym tag first, falling back to lowest CP. */
    public boolean preferGymTag = true;
    /** Feed berries to the player's defenders in gyms it comes near (the slotter's berry reserves apply). */
    public boolean feed = false;
    /** Skip/stop Auto Gym only when actual earned coins today reach 50 (ignores expected coins). */
    public boolean skipOnCoinCap = false;
    /** Only scan/place in free-slot friendly and neutral gyms; never scout or battle enemy gyms. */
    public boolean freeNeutralOnly = false;

    public static boolean validRadius(int m) {
        for (int choice : RADIUS_CHOICES_M) if (choice == m) return true;
        return false;
    }
    public static String radiusSummary(int m) { return m >= 1000 ? (m / 1000) + " km" : m + " m"; }

    public synchronized AutoGymPreferences copy() {
        AutoGymPreferences c = new AutoGymPreferences();
        c.radiusM = radiusM; c.maxGyms = maxGyms; c.maxPlaceDefenders = maxPlaceDefenders;
        c.targetDefenders = targetDefenders; c.maxRunMinutes = maxRunMinutes; c.walk = walk;
        c.deploy = deploy; c.preferGymTag = preferGymTag; c.feed = feed;
        c.skipOnCoinCap = skipOnCoinCap; c.freeNeutralOnly = freeNeutralOnly;
        return c;
    }

    /** Throws {@link IllegalArgumentException} describing the first field that cannot be launched. */
    public synchronized void validate() {
        if (!validRadius(radiusM)) throw new IllegalArgumentException("Choose an area of 250 m to 10 km.");
        if (maxGyms < MAX_GYMS_MIN || maxGyms > MAX_GYMS_MAX)
            throw new IllegalArgumentException("Gyms to take down must be 0-" + MAX_GYMS_MAX + ".");
        if (maxPlaceDefenders < MAX_PLACE_DEFENDERS_MIN || maxPlaceDefenders > MAX_PLACE_DEFENDERS_MAX)
            throw new IllegalArgumentException("Free/neutral defender limit must be " + MAX_PLACE_DEFENDERS_MIN + "-" + MAX_PLACE_DEFENDERS_MAX + ".");
        if (targetDefenders < TARGET_DEFENDERS_MIN || targetDefenders > TARGET_DEFENDERS_MAX)
            throw new IllegalArgumentException("Target defenders must be " + TARGET_DEFENDERS_MIN + "-" + TARGET_DEFENDERS_MAX + ".");
        if (maxRunMinutes < MAX_RUN_MIN || maxRunMinutes > MAX_RUN_MAX)
            throw new IllegalArgumentException("Max run time must be " + MAX_RUN_MIN + "-" + MAX_RUN_MAX + " min.");
    }

    private static int number(Properties p, String key, int fallback, int min, int max) {
        try { int n = Integer.parseInt(p.getProperty("autoGym" + key, "")); return n >= min && n <= max ? n : fallback; }
        catch (NumberFormatException e) { return fallback; }
    }
    private static boolean flag(Properties p, String key, boolean fallback) {
        String s = p.getProperty("autoGym" + key);
        return "true".equals(s) ? true : "false".equals(s) ? false : fallback;
    }

    public synchronized void read(Properties p) {
        radiusM = number(p, "RadiusM", RADIUS_DEFAULT_M, 0, 100000);
        if (!validRadius(radiusM)) radiusM = RADIUS_DEFAULT_M;
        maxGyms = number(p, "MaxGyms", 0, MAX_GYMS_MIN, MAX_GYMS_MAX);
        maxPlaceDefenders = number(p, "MaxPlaceDefenders", MAX_PLACE_DEFENDERS_DEFAULT, MAX_PLACE_DEFENDERS_MIN, MAX_PLACE_DEFENDERS_MAX);
        targetDefenders = number(p, "TargetDefenders", TARGET_DEFENDERS_DEFAULT, TARGET_DEFENDERS_MIN, TARGET_DEFENDERS_MAX);
        maxRunMinutes = number(p, "MaxRunMinutes", MAX_RUN_DEFAULT, MAX_RUN_MIN, MAX_RUN_MAX);
        walk = flag(p, "Walk", false);
        deploy = flag(p, "Deploy", true);
        preferGymTag = flag(p, "PreferGymTag", true);
        feed = flag(p, "Feed", false);
        skipOnCoinCap = flag(p, "SkipOnCoinCap", false);
        freeNeutralOnly = flag(p, "FreeNeutralOnly", false);
    }

    public synchronized void write(Properties p) {
        p.setProperty("autoGymRadiusM", String.valueOf(radiusM));
        p.setProperty("autoGymMaxGyms", String.valueOf(maxGyms));
        p.setProperty("autoGymMaxPlaceDefenders", String.valueOf(maxPlaceDefenders));
        p.setProperty("autoGymTargetDefenders", String.valueOf(targetDefenders));
        p.setProperty("autoGymMaxRunMinutes", String.valueOf(maxRunMinutes));
        p.setProperty("autoGymWalk", String.valueOf(walk));
        p.setProperty("autoGymDeploy", String.valueOf(deploy));
        p.setProperty("autoGymPreferGymTag", String.valueOf(preferGymTag));
        p.setProperty("autoGymFeed", String.valueOf(feed));
        p.setProperty("autoGymSkipOnCoinCap", String.valueOf(skipOnCoinCap));
        p.setProperty("autoGymFreeNeutralOnly", String.valueOf(freeNeutralOnly));
    }
}
