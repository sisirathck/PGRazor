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
        assertEqual(5, adapters.size(), "registry count");
        assertTrue(AutomationStepRegistry.get("auto_walk") != null, "auto_walk registered");
        assertTrue(AutomationStepRegistry.get("auto_gym") != null, "auto_gym registered");
        assertTrue(AutomationStepRegistry.get("research") != null, "research registered");
        assertTrue(AutomationStepRegistry.get("gifts") != null, "gifts registered");
        assertTrue(AutomationStepRegistry.get("ez_dailies") != null, "ez_dailies registered");
    }

    private static void testRoundTrip() {
        AutomationManagerPlan.Step walk = AutomationManagerPlan.Step.walk(450);
        AutomationManagerPlan.Step gym = AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.GYM);
        AutomationManagerPlan.Step research = AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.RESEARCH);
        AutomationManagerPlan.Step gifts = AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.GIFTS);
        AutomationManagerPlan.Step dailies = AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.DAILIES);

        Properties props = new Properties();
        AutomationManagerPlan.write(props, Arrays.asList(walk, gym, research, gifts, dailies));
        assertTrue(AutomationManagerPlan.hasKey(props), "plan key written");

        List<AutomationManagerPlan.Step> loaded = AutomationManagerPlan.read(props);
        assertEqual(5, loaded.size(), "loaded step count");
        assertEqual(AutomationManagerPlan.Kind.WALK, loaded.get(0).kind, "walk kind");
        assertEqual(450, loaded.get(0).count, "walk count");
        assertEqual(AutomationManagerPlan.Kind.GYM, loaded.get(1).kind, "gym kind");
        assertEqual(5, loaded.get(1).count, "gym default target defenders");
        assertEqual(AutomationManagerPlan.Kind.RESEARCH, loaded.get(2).kind, "research kind");
        assertEqual(AutomationManagerPlan.Kind.GIFTS, loaded.get(3).kind, "gifts kind");
        assertEqual(AutomationManagerPlan.Kind.DAILIES, loaded.get(4).kind, "dailies kind");
        assertEqual("450 POIs", loaded.get(0).summary(), "walk summary");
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
