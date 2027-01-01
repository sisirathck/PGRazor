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
        testSetAndArchivedRoundTrip();
        testVisitPassesAndRetries();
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
        assertEqual("P1: max 20 · P2: keep 5 defenders", loaded.get(1).summary(), "gym summary");

        Properties gymCfg = new Properties();
        gymCfg.setProperty("autoGymMaxPlaceDefenders", "8");
        gymCfg.setProperty("autoGymSkipOnCoinCap", "true");
        gymCfg.setProperty("autoGymFreeNeutralOnly", "true");
        AutomationManagerPlan.Step customGym = loaded.get(1).withCountAndConfig(4, AutomationManagerPlan.encodeConfig(gymCfg));
        assertEqual("P1: max 8 · free/neutral only · skip ≥50 coins", customGym.summary(), "custom gym summary");
        AutoGymPreferences decodedGym = new AutoGymPreferences();
        decodedGym.read(customGym.configProperties());
        assertEqual(8, decodedGym.maxPlaceDefenders, "gym maxPlaceDefenders round-trip");
        assertTrue(decodedGym.skipOnCoinCap, "gym skipOnCoinCap round-trip");
        assertTrue(decodedGym.freeNeutralOnly, "gym freeNeutralOnly round-trip");
    }

    private static void testDefaultsAndValidation() {
        assertEqual(1, new AutomationManagerPreferences().get(AutomationManagerPreferences.Setting.PLAN_CYCLES),
            "current flat plans run once if no repeat is saved");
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

    private static void testSetAndArchivedRoundTrip() {
        Properties saved = new Properties();
        String current = "current,auto_raid,2,0,autoRaidBossLimits=150:1%2C249:2";
        String oldWalk = "0,4,0,-1,-1,-1,old-walk,-1,-1,-1,auto_walk,0,1";
        String oldDaily = "1,150,0,-1,-1,-1,old-daily,-1,-1,-1,ez_dailies,0,1!1";
        saved.setProperty(AutomationManagerPlan.KEY, current + ";" + oldWalk + ";" + oldDaily
            + ";S:old-set:2:" + oldDaily + "/" + oldWalk + ";I:old-boost:1");
        saved.setProperty("automationManagerPlanCycles", "3");
        List<AutomationManagerPlan.Step> rows = AutomationManagerPlan.read(saved);
        assertEqual(5, rows.size(), "all old and current rows are retained");
        assertEqual(current, rows.get(0).encode(), "current serialized controller options are unchanged");
        assertEqual(4, rows.get(1).count, "archived walk count");
        assertTrue(rows.get(2).runOnce && rows.get(2).dailyMask == 1, "archived daily flags");
        AutomationManagerPlan.Step original = rows.get(3);
        assertEqual(2, original.count, "archived Set passes");
        assertEqual("old-daily", original.children.get(0).id, "archived child order");
        assertEqual(AutomationManagerPlan.Kind.ARCHIVED, rows.get(4).kind, "unsupported row stays visible");
        AutomationManagerPlan.Step copy = original.duplicate();
        assertTrue(!original.id.equals(copy.id) && !original.children.get(0).id.equals(copy.children.get(0).id),
            "duplicate Set owns new row IDs");
        copy = copy.withChildren(Arrays.asList(copy.children.get(1).withCount(7), copy.children.get(0)));
        AutomationManagerPlan.write(saved, Arrays.asList(copy, rows.get(0), original));
        List<AutomationManagerPlan.Step> reordered = AutomationManagerPlan.read(saved);
        assertEqual(copy.id, reordered.get(0).id, "top-level order survives save");
        assertEqual(7, reordered.get(0).children.get(0).count, "child order and settings survive save");
        assertEqual(4, reordered.get(2).children.get(1).count, "edits to copy leave original intact");
        AutomationManagerPreferences prefs = new AutomationManagerPreferences();
        prefs.load(saved);
        assertEqual(3, prefs.get(AutomationManagerPreferences.Setting.PLAN_CYCLES), "archived cycle key preserved");
    }

    private static void testVisitPassesAndRetries() {
        AutomationManagerPlan.Step a = new AutomationManagerPlan.Step("a", AutomationManagerPlan.Kind.WALK, 4, 0);
        AutomationManagerPlan.Step b = new AutomationManagerPlan.Step("b", AutomationManagerPlan.Kind.WALK, 4, 0);
        AutomationManagerPlan.Step once = new AutomationManagerPlan.Step("once", AutomationManagerPlan.Kind.DAILIES, 1, 1)
            .withRunOnce(true);
        AutomationManagerPlan.Step set = AutomationManagerPlan.Step.set(2, Arrays.asList(a, b, once));
        AutomationManagerPlan.Step outside = AutomationManagerPlan.Step.walk(5);
        List<AutomationManagerPlan.Step> plan = Arrays.asList(set, outside);
        var visit = new AutomationManagerVisit(plan, 3);
        visit.finish(AutomationManagerVisit.Outcome.TIMED_OUT, "a timed out", true);
        visit.finish(AutomationManagerVisit.Outcome.TIMED_OUT, "b timed out", true);
        assertEqual(once, visit.step(), "deferred retries let siblings run");
        complete(visit);
        assertTrue(visit.step() == a && visit.retrying(), "first failed occurrence kept its retry");
        Properties checkpoint = new Properties();
        visit.write(checkpoint);
        visit = AutomationManagerVisit.restore(plan, 3, checkpoint);
        assertTrue(visit.step() == a && visit.retrying(), "restore preserves current retry");
        complete(visit);
        assertTrue(visit.step() == b && visit.retrying(), "second failed occurrence also gets a retry");
        complete(visit);
        assertTrue(visit.setPass == 2 && visit.step() == a && !visit.retrying(), "retry scope resets for next Set pass");
        visit.inFlight = true;
        visit.write(checkpoint);
        visit = AutomationManagerVisit.restore(plan, 3, checkpoint);
        assertTrue(visit.setPass == 2 && visit.step() == a && visit.inFlight, "restore keeps exact Set pass and in-flight work");
        complete(visit);
        complete(visit);
        assertEqual(outside, visit.step(), "skipping final run-once child finishes and exhausts the Set");
        complete(visit);
        assertTrue(visit.planPass == 2 && visit.step() == outside, "second plan cycle skips exhausted Set");
        complete(visit);
        assertTrue(visit.planPass == 3 && visit.step() == outside, "third plan cycle also skips Set");
        complete(visit);
        assertTrue(visit.step() == null && visit.completed == 8, "per-visit cycle cap terminates after eight activities");
        assertEqual(a, new AutomationManagerVisit(plan, 3).step(), "a new visit resets Set exhaustion");

        visit = new AutomationManagerVisit(Arrays.asList(a), 0);
        visit.finish(AutomationManagerVisit.Outcome.TIMED_OUT, "no POIs", true);
        assertTrue(visit.retrying() && visit.step() == a, "a timeout retries once");
        visit.finish(AutomationManagerVisit.Outcome.TIMED_OUT, "no POIs", true);
        assertTrue(visit.step() == null && visit.result() == AutomationManagerVisit.Outcome.FAILED,
            "zero-work timeout cannot complete or loop forever");
        visit = new AutomationManagerVisit(Arrays.asList(a), 3);
        visit.finish(AutomationManagerVisit.Outcome.PARTIAL, "1 of 4 spins", false);
        assertTrue(visit.step() == null && visit.result() == AutomationManagerVisit.Outcome.PARTIAL,
            "partial work does not retry or report completion");
    }

    private static void complete(AutomationManagerVisit visit) {
        visit.finish(AutomationManagerVisit.Outcome.COMPLETE, "", false);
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
