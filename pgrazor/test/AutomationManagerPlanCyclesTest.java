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

        // Activity-scoped Catch & Spin gating (A1/A2/A3): battle/non-walk steps block both lanes.
        AutomationManagerPreferences gated = new AutomationManagerPreferences();
        gated.setAutoAreaCatchRadiusM(30);
        gated.setAutoAreaSpinRadiusM(40);
        gated.hasPlan = true;
        gated.setActive(true, true);
        check(gated.resolveAutoAreaCatchRadiusM(false) == 0 && gated.resolveAutoAreaSpinRadiusM() == 0,
            "Plan startup with no step blocks both Catch and Spin");
        for (Kind blocked : new Kind[]{Kind.RAID, Kind.ROCKET, Kind.MAX, Kind.GYM, Kind.GIFTS, Kind.SCANNER, Kind.SNIPER}) {
            gated.activity = new Step("s-" + blocked.id.replace('_', '-'), blocked, 0, blocked.defaultCount, false, -1, -1, -1, -1, -1, -1);
            check(gated.isCatchLaneHeld(false) && gated.isSpinLaneHeld(),
                blocked.title + " holds both Catch and Spin even with global -1 overrides");
            check(gated.resolveAutoAreaCatchRadiusM(false) == 0 && gated.resolveAutoAreaSpinRadiusM() == 0,
                blocked.title + " resolves both radii to 0");
        }
        gated.activity = new Step("walk-step", Kind.WALK, 0, 50, false, -1, -1, -1, -1, -1, -1);
        check(gated.resolveAutoAreaCatchRadiusM(false) == 30 && gated.resolveAutoAreaSpinRadiusM() == 40,
            "Auto-walk uses saved Catch and Spin radii");
        gated.maintenanceActive = true;
        check(gated.isCatchLaneHeld(false) && gated.isSpinLaneHeld(),
            "Defender maintenance holds Catch and Spin during Auto-walk");
        gated.maintenanceActive = false;
        gated.activity = new Step("route-step", Kind.ROUTE, 0, 1, false, -1, -1, -1, -1, -1, -1);
        gated.waitingForActivity = true;
        check(gated.isCatchLaneHeld(false) && gated.isSpinLaneHeld(),
            "Waiting for route list holds Catch and Spin");
        gated.waitingForActivity = false;
        check(gated.resolveAutoAreaCatchRadiusM(false) == 30 && gated.resolveAutoAreaSpinRadiusM() == 40,
            "Route Map allows Catch and Spin once started");
        gated.activity = new Step("break-off", Kind.BREAK, 0, 10, false, 0, 0, 0, -1, -1, -1);
        check(gated.isCatchLaneHeld(false) && gated.isSpinLaneHeld(), "Unchecked Break holds both lanes");
        gated.activity = new Step("break-catch", Kind.BREAK, 0, 10, false, -1, 0, 0, -1, -1, -1);
        check(!gated.isCatchLaneHeld(false) && gated.isSpinLaneHeld(), "Catch-only Break holds Spin only");
        gated.activity = new Step("break-spin", Kind.BREAK, 0, 10, false, 0, -1, 0, -1, -1, -1);
        check(gated.isCatchLaneHeld(false) && !gated.isSpinLaneHeld(), "Spin-only Break holds Catch only");
        gated.activity = new Step("daily-step", Kind.DAILIES, 1, 150, false, -1, -1, -1, -1, -1, -1);
        check(gated.isCatchLaneHeld(false) && gated.isSpinLaneHeld(),
            "Non-walk EZ Dailies step holds Catch and Spin");
        gated.dailyRouteActive = true;
        check(!gated.isCatchLaneHeld(false) && !gated.isSpinLaneHeld(),
            "EZ Dailies Route step allows Catch and Spin");
        gated.dailyRouteActive = false;
        gated.dailyIncenseActive = true;
        check(!gated.isCatchLaneHeld(false) && !gated.isSpinLaneHeld(),
            "EZ Dailies Incense step allows Catch and Spin");
        gated.setActive(false, false);
        check(!gated.hasPlan && !gated.dailyIncenseActive && !gated.waitingForActivity && !gated.maintenanceActive,
            "Deactivating clears plan gating state");

        // Startup through AutomationManager.setPresetEnabled with a RAID-only plan must not enable VGP+.
        AutomationManager.setAutoAreaCatchRadiusM(30);
        AutomationManager.setAutoAreaSpinRadiusM(40);
        AutomationManager.replaceActivities(java.util.Arrays.asList(
            new Step("raid-only", Kind.RAID, 0, 1, false, -1, -1, -1, -1, -1, -1)));
        Control.setVgpEnabled(false);
        AutoRaid.allowStart = true;
        try {
            AutomationManager.setPresetEnabled(true, null);
            check(AutomationManager.active(), "RAID-only plan starts Automation Manager");
            check(!Control.vgpEnabled(), "RAID-only plan startup must not enable VGP+");
            check(AutomationManager.catchLaneHeld() && AutomationManager.spinLaneHeld(),
                "RAID-only plan holds both Catch and Spin lanes");
            check(AutomationManager.effectiveAutoAreaCatchRadiusM() == 0
                && AutomationManager.effectiveAutoAreaSpinRadiusM() == 0,
                "RAID-only plan resolves both radii to 0");
            check("Paused during Auto Raid".equals(AutomationManager.catchHeldStatus(3)),
                "Held status explains active Auto Raid pause");
            AutomationManager.stop();
        } finally {
            AutoRaid.allowStart = false;
            AutoRaid.stop();
        }
        AutomationManager.replaceActivities(java.util.Collections.emptyList());

        System.out.println("PASS: finite and unlimited AM route/plan cycle persistence");
    }
}
