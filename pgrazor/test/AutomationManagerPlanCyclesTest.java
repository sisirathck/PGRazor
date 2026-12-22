package dev.pgrazor;

import dev.pgrazor.AutomationManagerPlan.Kind;
import dev.pgrazor.AutomationManagerPlan.Step;
import java.util.List;
import java.util.Properties;

public final class AutomationManagerPlanCyclesTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        Step route = new Step("walk-route", Kind.WALK, 0, 50, 3,
            -1, -1, -1, -1, -1, -1, 0);
        Properties saved = new Properties();
        saved.setProperty(AutomationManagerPlan.KEY, route.encode());
        List<Step> decoded = AutomationManagerPlan.read(saved);
        check(decoded.size() == 1 && decoded.get(0).routeCycles == 3, "Finite route cycles round trip");
        check(decoded.get(0).walkDistanceM == 0, "No distance limit survives encoding");
        check(decoded.get(0).summary().contains("3 cycles"), "Route summary uses finite cycle count");

        Step legacyLoop = new Step("legacy-walk", 0, 50, true, -1, -1, -1);
        saved.setProperty(AutomationManagerPlan.KEY, legacyLoop.encode());
        decoded = AutomationManagerPlan.read(saved);
        check(decoded.size() == 1 && decoded.get(0).routeCycles == 100, "Legacy unlimited loops become capped");
        Step noLoop = new Step("single-walk", 0, 50, false, -1, -1, -1);
        check(noLoop.routeCycles == 1, "New walk defaults to one route pass");
        Step sniper = new Step("sniper", Kind.SNIPER, 0, 15, false, -1, -1, -1, -1, -1, -1);
        saved.setProperty(AutomationManagerPlan.KEY, sniper.encode());
        check(!AutomationManagerPlan.read(saved).get(0).returnAfterSniper, "Existing sniper steps keep return off");
        Step copy = sniper.withSniperReturn(true).duplicate(true);
        AutomationManagerPlan.write(saved, java.util.Arrays.asList(copy, route.withTimeLimit(30)));
        decoded = AutomationManagerPlan.read(saved);
        check(decoded.size() == 2 && decoded.get(0).returnAfterSniper, "Duplicated sniper return setting survives saving");
        check(decoded.get(0).durationMinutes() == 15, "Sniper return does not change the duration");
        check(decoded.get(1).timeLimitMinutes == 30, "Timed walk still decodes alongside sniper");
        AutomationManagerPreferences preferences = new AutomationManagerPreferences();
        check(preferences.planCycles() == 0, "Full plan defaults to unlimited (0)");
        check("∞".equals(AutomationManagerPreferences.formatPlanCycles(0)), "Unlimited formats as ∞");
        check("3×".equals(AutomationManagerPreferences.formatPlanCycles(3)), "Finite cycles format with ×");
        preferences.setPlanCycles(17);
        Properties managerSettings = new Properties();
        preferences.write(managerSettings);
        AutomationManagerPreferences restored = new AutomationManagerPreferences();
        restored.read(managerSettings);
        check(restored.planCycles() == 17, "Full plan cycle count persists");
        preferences.setPlanCycles(0);
        preferences.write(managerSettings);
        restored.read(managerSettings);
        check(restored.planCycles() == 0, "Unlimited (0) plan cycle count persists");
        ShinyScanner.scanning = true;
        AutomationManager.setAutoAreaCatchRadiusM(30);
        AutomationManager.setActive(true);
        check(!AutomationManager.autoAreaCatchSuspended(), "Standalone Scanner must not pause AM");
        check(AutomationManager.effectiveAutoAreaCatchRadiusM() == 30, "Use saved radius outside Scanner step");
        ShinyScanner.startManaged();
        check(AutomationManager.catchLaneHeld(), "Managed Scanner owns catch lane");
        ShinyScanner.stopManaged();
        check(!AutomationManager.catchLaneHeld(), "Resume catching when Scanner step ends");
        AutomationManager.togglePause();
        check(AutomationManager.catchLaneHeld() && AutomationManager.spinLaneHeld(), "Pause both lanes");
        AutomationManager.togglePause();
        check(!AutomationManager.catchLaneHeld(), "Resume catching after pause");
        AutomationManager.stop();
        check(ShinyScanner.enabled(), "Keep standalone preference");
        System.out.println("PASS: finite and unlimited AM route/plan cycle persistence");
    }
}
