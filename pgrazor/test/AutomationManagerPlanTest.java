package dev.pgrazor;

import java.util.Arrays;
import java.util.List;
import java.util.Properties;

/** Focused pure-Java test for AutomationManagerPlan and AutomationStepRegistry. */
public final class AutomationManagerPlanTest {
    public static void main(String[] args) {
        testRegistry();
        testRoundTrip();
        testDefaultsAndValidation();
        System.out.println("AutomationManagerPlanTest: PASS");
    }

    private static void testRegistry() {
        List<AutomationStepRegistry.AutomationStepAdapter> adapters = AutomationStepRegistry.all();
        assertEqual(10, adapters.size(), "registry count");
        assertTrue(AutomationStepRegistry.get("auto_walk") != null, "auto_walk registered");
        assertTrue(AutomationStepRegistry.get("auto_route") != null, "auto_route registered");
        assertTrue(AutomationStepRegistry.get("auto_gym") != null, "auto_gym registered");
        assertTrue(AutomationStepRegistry.get("auto_raid") != null, "auto_raid registered");
        assertTrue(AutomationStepRegistry.get("auto_rocket") != null, "auto_rocket registered");
        assertTrue(AutomationStepRegistry.get("auto_max") != null, "auto_max registered");
        assertTrue(AutomationStepRegistry.get("shundo_sniper") != null, "shundo_sniper registered");
        assertTrue(AutomationStepRegistry.get("research") != null, "research registered");
        assertTrue(AutomationStepRegistry.get("gifts") != null, "gifts registered");
        assertTrue(AutomationStepRegistry.get("ez_dailies") != null, "ez_dailies registered");
    }

    private static void testRoundTrip() {
        StepBoostPreferences walkBoosts = new StepBoostPreferences();
        walkBoosts.dailyIncense = true;
        walkBoosts.incense = true;
        walkBoosts.starPiece = true;
        walkBoosts.luckyEgg = true;
        Properties walkBoostProps = new Properties();
        walkBoosts.write(walkBoostProps);
        AutomationManagerPlan.Step walk = new AutomationManagerPlan.Step(
            "walk-step-1", AutomationManagerPlan.Kind.WALK, 450, 0,
            AutomationManagerPlan.encodeConfig(walkBoostProps));
        AutomationManagerPlan.Step gym = AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.GYM);
        AutoRaidPreferences raidPrefs = new AutoRaidPreferences();
        raidPrefs.tierMask = AutoRaidPreferences.TIER_FIVE_STAR | AutoRaidPreferences.TIER_MEGA;
        raidPrefs.bosses = "150,249";
        raidPrefs.bossLimits = "150:2,249:1";
        raidPrefs.maxRaids = 7;
        raidPrefs.silverPinapBerry = true;
        raidPrefs.returnToStart = true;
        raidPrefs.idleSkipSeconds = 90;
        Properties raidProps = new Properties();
        raidPrefs.write(raidProps);
        AutomationManagerPlan.Step raid = new AutomationManagerPlan.Step(
            "raid-step-1", AutomationManagerPlan.Kind.RAID, raidPrefs.maxRaids, 0,
            AutomationManagerPlan.encodeConfig(raidProps));
        AutoRocketPreferences rocketPrefs = new AutoRocketPreferences();
        rocketPrefs.targets = AutoRocketPreferences.TARGETS_GRUNTS_AND_LEADERS;
        rocketPrefs.maxBattles = 12;
        rocketPrefs.berryMode = AutoRocketPreferences.BERRY_PINAP;
        rocketPrefs.stopOnShiny = true;
        rocketPrefs.idleSkipSeconds = 60;
        Properties rocketProps = new Properties();
        rocketPrefs.write(rocketProps);
        AutomationManagerPlan.Step rocket = new AutomationManagerPlan.Step(
            "rocket-step-1", AutomationManagerPlan.Kind.ROCKET, rocketPrefs.maxBattles, 0,
            AutomationManagerPlan.encodeConfig(rocketProps));
        AutomationManagerPlan.Step research = AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.RESEARCH);
        AutomationManagerPlan.Step gifts = AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.GIFTS);
        AutomationManagerPlan.Step dailies = AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.DAILIES);

        Properties props = new Properties();
        AutomationManagerPlan.write(props, Arrays.asList(walk, gym, raid, rocket, research, gifts, dailies));
        assertTrue(AutomationManagerPlan.hasKey(props), "plan key written");

        List<AutomationManagerPlan.Step> loaded = AutomationManagerPlan.read(props);
        assertEqual(7, loaded.size(), "loaded step count");
        assertEqual(AutomationManagerPlan.Kind.WALK, loaded.get(0).kind, "walk kind");
        assertEqual(450, loaded.get(0).count, "walk count");
        assertEqual(AutomationManagerPlan.Kind.GYM, loaded.get(1).kind, "gym kind");
        assertEqual(5, loaded.get(1).count, "gym default target defenders");
        assertEqual(AutomationManagerPlan.Kind.RAID, loaded.get(2).kind, "raid kind");
        assertEqual(7, loaded.get(2).count, "raid count");
        AutoRaidPreferences decodedRaid = new AutoRaidPreferences();
        decodedRaid.read(loaded.get(2).configProperties());
        assertEqual("150,249", decodedRaid.bosses, "raid bosses round-trip");
        assertEqual("150:2,249:1", decodedRaid.bossLimits, "raid bossLimits round-trip");
        assertEqual(AutoRaidPreferences.BERRY_SILVER_PINAP, decodedRaid.berryMode(), "raid silver pinap berry");
        assertTrue(decodedRaid.returnToStart, "raid returnToStart round-trip");
        assertEqual(90, decodedRaid.idleSkipSeconds, "raid idleSkipSeconds round-trip");
        assertEqual(AutomationManagerPlan.Kind.ROCKET, loaded.get(3).kind, "rocket kind");
        AutoRocketPreferences decodedRocket = new AutoRocketPreferences();
        decodedRocket.read(loaded.get(3).configProperties());
        assertEqual(AutoRocketPreferences.TARGETS_GRUNTS_AND_LEADERS, decodedRocket.targets, "rocket targets round-trip");
        assertEqual(AutoRocketPreferences.BERRY_PINAP, decodedRocket.berryMode, "rocket berry round-trip");
        assertTrue(decodedRocket.stopOnShiny, "rocket stopOnShiny round-trip");
        assertEqual(60, decodedRocket.idleSkipSeconds, "rocket idleSkipSeconds round-trip");
        assertEqual(AutomationManagerPlan.Kind.RESEARCH, loaded.get(4).kind, "research kind");
        assertEqual(AutomationManagerPlan.Kind.GIFTS, loaded.get(5).kind, "gifts kind");
        assertEqual(AutomationManagerPlan.Kind.DAILIES, loaded.get(6).kind, "dailies kind");
        assertEqual("450 POIs · Daily→Incense+Star Piece+Lucky Egg", loaded.get(0).summary(), "walk summary");
        StepBoostPreferences decodedBoosts = new StepBoostPreferences();
        decodedBoosts.read(loaded.get(0).configProperties());
        assertTrue(decodedBoosts.dailyIncense && decodedBoosts.incense && decodedBoosts.starPiece && decodedBoosts.luckyEgg, "walk boosts round-trip");
        assertEqual("P1: free slots · P2: keep 5 defenders", loaded.get(1).summary(), "gym summary");
    }

    private static void testDefaultsAndValidation() {
        List<AutomationManagerPlan.Step> defaults = AutomationManagerPlan.defaultPlan(150);
        assertEqual(1, defaults.size(), "default size");
        assertEqual(150, defaults.get(0).count, "default count");

        AutomationManagerPlan.Step maxWalk = AutomationManagerPlan.Step.walk(AutoWalkPlanner.MAX_STOPS);
        assertEqual(AutoWalkPlanner.MAX_STOPS, maxWalk.count, "max walk allowed");

        assertThrows(() -> AutomationManagerPlan.Step.walk(0), "zero walk rejected");
        assertThrows(() -> AutomationManagerPlan.Step.walk(AutoWalkPlanner.MAX_STOPS + 1), "over-max walk rejected");
        assertThrows(() -> new AutomationManagerPlan.Step("bad id", AutomationManagerPlan.Kind.GIFTS, 1, 0), "bad id rejected");
        assertThrows(() -> new AutomationManagerPlan.Step("ok-id", AutomationManagerPlan.Kind.GIFTS, 1, 1), "non-daily mask rejected");
    }

    private static void assertEqual(Object expected, Object actual, String label) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(label + ": expected=" + expected + " actual=" + actual);
        }
    }

    private static void assertTrue(boolean cond, String label) {
        if (!cond) throw new AssertionError(label);
    }

    private static void assertThrows(Runnable action, String label) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError(label + ": expected IllegalArgumentException");
    }
}
