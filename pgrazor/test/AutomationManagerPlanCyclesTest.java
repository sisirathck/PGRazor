package dev.pgrazor;

import android.os.SystemClock;
import dev.pgrazor.AutomationManager.ActivityDashboard;
import dev.pgrazor.AutomationManager.ActivityState;
import dev.pgrazor.AutomationManagerPlan.Kind;
import dev.pgrazor.AutomationManagerPlan.Step;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Properties;

public final class AutomationManagerPlanCyclesTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) throws ReflectiveOperationException {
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
        AutomationManager.setRequireBoostsForCatchAndClaim(false);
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
        // Walking to a stop allows Catch & Spin for battle controllers, independently toggled.
        for (Kind walkBattle : new Kind[]{Kind.RAID, Kind.ROCKET, Kind.MAX, Kind.GYM}) {
            gated.activity = new Step("w-" + walkBattle.id.replace('_', '-'), walkBattle, 0, walkBattle.defaultCount, false, -1, -1, -1, -1, -1, -1);
            check(gated.resolveAutoAreaCatchRadiusM(false, true) == 30 && gated.resolveAutoAreaSpinRadiusM(true) == 40,
                walkBattle.title + " allows Catch and Spin while walking to stop");
            gated.setCatchWhileTraveling(false);
            check(gated.isCatchLaneHeld(false, true) && !gated.isSpinLaneHeld(true),
                walkBattle.title + " holds only Catch when Catch-while-walking is off");
            gated.setCatchWhileTraveling(true);
            gated.setSpinWhileTraveling(false);
            check(!gated.isCatchLaneHeld(false, true) && gated.isSpinLaneHeld(true),
                walkBattle.title + " holds only Spin when Spin-while-walking is off");
            gated.setSpinWhileTraveling(true);
            check(gated.isCatchLaneHeld(false, false) && gated.isSpinLaneHeld(false),
                walkBattle.title + " holds both lanes once not walking");
        }
        // Legacy migration and independent persistence for traveling flags.
        java.util.Properties legacy = new java.util.Properties();
        legacy.setProperty("automationManagerTravelCatchSpin", "false");
        AutomationManagerPreferences migrated = new AutomationManagerPreferences();
        migrated.read(legacy);
        check(!migrated.catchWhileTraveling() && !migrated.spinWhileTraveling(),
            "Legacy false migrates both Catch and Spin traveling flags to false");
        migrated.setCatchWhileTraveling(true);
        java.util.Properties travelSaved = new java.util.Properties();
        migrated.write(travelSaved);
        AutomationManagerPreferences reloaded = new AutomationManagerPreferences();
        reloaded.read(travelSaved);
        check(reloaded.catchWhileTraveling() && !reloaded.spinWhileTraveling(),
            "Independent Catch and Spin traveling flags persist across save/read");
        gated.activity = new Step("walk-step", Kind.WALK, 0, 50, false, -1, -1, -1, -1, -1, -1);
        check(gated.resolveAutoAreaCatchRadiusM(false) == 30 && gated.resolveAutoAreaSpinRadiusM() == 40,
            "Auto-walk uses saved Catch and Spin radii");
        check(!gated.isCatchLaneHeld(false) && !gated.isSpinLaneHeld(),
            "Auto-walk keeps the Catch and Spin lanes available");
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
        check(!gated.hasPlan && !gated.dailyIncenseActive && !gated.waitingForActivity,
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

        dashboardTracksImmediateSkipAndPausedStop();
        dashboardBoundsMaxWait();
        dashboardTracksDeferredRaid(true);
        dashboardTracksDeferredRaid(false);
        dashboardDrainsAsyncStopBeforeNextActivityAndRetry();
        dashboardResumesRaidAfterBackground();
        dashboardHandlesGymHandoff(false, false);
        dashboardHandlesGymHandoff(true, false);
        dashboardHandlesGymHandoff(true, true);
        dashboardBlocksHandoffWhenBattleScreenStaysOpen(Kind.RAID);
        dashboardBlocksHandoffWhenBattleScreenStaysOpen(Kind.MAX);
        dashboardSkipsGymWhenCoinCapCannotBeVerified();
        dashboardDefersGymWithNoSuitableTargets();
        dashboardMarksSniperInterruptedByUser();
        dashboardResetsOnNextCycle();
        individualActivityPickerHasOneEntryPerKind();
        activitySetSettingsAreIndependent();
        activitySetsRunInOrderAndExhaustBeforeLaterCycles();
        scheduledConsumablesWaitForConfirmationAndIgnoreReserves();
        scheduledConsumablesReleaseRequestsOnSkip();
        scheduledIncenseTimesOutAndKeepsTheSessionMoving();
        randomizedAttemptRadiusRespectsConfiguredMax();
        freshWalkingDefaults();
        amFloatingBarAndAutoResumePreferencesAndLifecycle();
        prioritizeCatchWhenBagFullAndReserves();
        requireBoostsForCatchAndClaimGating();
        timedRotationFinishesOnlyCurrentActivity();
        beginnerRepeatsAndFinishesAtLevelCutoff();
        beginnerRestocksBeforeCatchingAgain();

        System.out.println("PASS: AM plan cycles and activity dashboard accounting");
    }

    private static void beginnerRepeatsAndFinishesAtLevelCutoff() {
        Properties original = new Properties();
        AutomationManager.write(original);
        Properties plan = new Properties();
        plan.setProperty(AutomationManagerPreferences.KEY_BEGINNER_LEVEL_CUTOFF, "40");
        Step rest = Step.presetStep("beginner-boundary-test", Kind.BREAK, 1, false, null);
        AutomationManagerPlan.write(plan, List.of(rest));
        try {
            AccountProfiles.trainerLevel = 39;
            check(AutomationManager.startManagedSnapshot(plan, null, 45 * 60_000L), "Beginner starts below cutoff");
            check(Control.smartCatchConfig().startsWith("15;") && Control.smartCatchConfig().endsWith(";80"),
                "Beginner publishes its scoped IV preference");
            SystemClock.now += 60_000L;
            AutomationManager.tickPlan(false);
            check(AutomationManager.active() && AutomationManager.breaking(), "Beginner repeats a completed cycle");
            AccountProfiles.trainerLevel = 40;
            AutomationManager.tickPlan(false);
            check(AutomationManager.active(), "Reaching the cutoff leaves the activity running");
            SystemClock.now += 60_000L;
            AutomationManager.tickPlan(false);
            check(!AutomationManager.active() && AutomationManager.BEGINNER_LEVEL_COMPLETE.equals(AutomationManager.lastResult()),
                "At the activity boundary the level cutoff ends the plan");
            check(!AutomationManager.startManagedSnapshot(plan, null, 45 * 60_000L), "Already graduated accounts cannot start Beginner");
            check(!Control.smartCatchConfig().startsWith("15;"), "Stopping releases Beginner's catch policy");
        } finally {
            AccountProfiles.trainerLevel = 0;
            AutomationManager.stop();
            AutomationManager.read(original);
        }
    }

    private static void beginnerRestocksBeforeCatchingAgain() throws ReflectiveOperationException {
        Properties original = new Properties();
        AutomationManager.write(original);
        Properties plan = new Properties();
        plan.setProperty(AutomationManagerPreferences.KEY_BEGINNER_LEVEL_CUTOFF, "40");
        plan.setProperty(AutomationManagerPreferences.KEY_AUTO_AREA_CATCH_M, "50");
        plan.setProperty(AutomationManagerPreferences.KEY_AUTO_AREA_SPIN_M, "80");
        plan.setProperty(AutomationManagerPreferences.KEY_PRIO_CATCH_ENABLED, "false");
        AutomationManagerPlan.write(plan, List.of(Step.walk("beginner-restock-test", 8, 2, false)));
        long start = SystemClock.now;
        java.lang.reflect.Field stock = Control.class.getDeclaredField("bagStock");
        stock.setAccessible(true);
        Object savedStock = stock.get(null);
        try {
            check(AutomationManager.startManagedSnapshot(plan, null, 45 * 60_000L), "Beginner starts its walk");
            stock.set(null, new Control.BagStock(50, 100, start, 8, 2, 0, start));
            check(AutomationManager.effectiveAutoAreaCatchRadiusM() == 0
                && AutomationManager.effectiveAutoAreaSpinRadiusM() == 80, "Low regular ball stock holds catch only");
            stock.set(null, new Control.BagStock(55, 100, start, 13, 2, 0, start));
            check(AutomationManager.effectiveAutoAreaCatchRadiusM() == 0, "Continue restocking at 15 balls");
            stock.set(null, new Control.BagStock(60, 100, start, 18, 2, 0, start));
            check(AutomationManager.effectiveAutoAreaCatchRadiusM() == 50, "Resume ordinary catching at 20 balls");
            stock.set(null, new Control.BagStock(100, 100, start, 8, 2, 0, start));
            check(AutomationManager.effectiveAutoAreaCatchRadiusM() == 50, "A full item bag can't restock by spinning");
            stock.set(null, new Control.BagStock(50, 100, start, 8, 2, 0, start));
            check(AutomationManager.effectiveAutoAreaCatchRadiusM() == 0, "Re-enter restock when there is room");
            SystemClock.now += 16_000L;
            check(AutomationManager.effectiveAutoAreaCatchRadiusM() == 50, "A stale count cannot hold the catch lane");
        } finally {
            AutomationManager.stop();
            AutomationManager.read(original);
            stock.set(null, savedStock);
            SystemClock.now = start;
        }
    }

    private static void timedRotationFinishesOnlyCurrentActivity() {
        Properties original = new Properties();
        AutomationManager.write(original);
        Step rest = Step.presetStep("long-break", Kind.BREAK, 60, false, null);
        Step another = Step.presetStep("next-break", Kind.BREAK, 60, false, null);
        List<List<Step>> queues = List.of(
            List.of(rest, another),
            List.of(Step.set("two-steps", 2, List.of(rest, another))),
            List.of(Step.set("repeated-step", 2, List.of(rest)), another),
            List.of(rest)
        );

        try {
            for (List<Step> queue : queues) {
                Properties snapshot = new Properties();
                snapshot.setProperty(AutomationManagerPreferences.KEY_PLAN_CYCLES, "0");
                AutomationManagerPlan.write(snapshot, queue);
                check(AutomationManager.startManagedSnapshot(snapshot, null, 45 * 60_000L), "managed plan starts");
                SystemClock.now += 45 * 60_000L;
                AutomationManager.tickPlan(false);
                check(AutomationManager.active() && AutomationManager.breaking(), "45m leaves the current activity running");
                check(AutomationManager.managedPlayRemainingMs() == 0L, "pending handoff is visible");
                Properties savedDuringRun = new Properties();
                AutomationManager.write(savedDuringRun);
                check(original.equals(savedDuringRun), "managed settings and cursor never replace profile settings");

                SystemClock.now += 15 * 60_000L;
                AutomationManager.tickPlan(false);
                check(!AutomationManager.active(), "no next activity, set pass, or plan cycle starts at the boundary");
                check(AutomationManager.PLAY_TIME_COMPLETE.equals(AutomationManager.lastResult()), "timed completion survives restoring settings");
            }

            Properties shortPlan = new Properties();
            shortPlan.setProperty(AutomationManagerPreferences.KEY_PLAN_CYCLES, "1");
            AutomationManagerPlan.write(shortPlan, List.of(Step.create(Kind.BREAK)));
            check(AutomationManager.startManagedSnapshot(shortPlan, null, 45 * 60_000L), "short plan starts with a fresh deadline");
            check(AutomationManager.managedPlayRemainingMs() == 45 * 60_000L, "each account gets its own play window");
            SystemClock.now += Kind.BREAK.defaultCount * 60_000L;
            AutomationManager.tickPlan(false);
            check(!AutomationManager.active() && AutomationManager.lastResult().startsWith("Plan complete"),
                "a plan that completes early keeps its regular result");
        } finally {
            AutomationManager.stop();
            AutomationManager.read(original);
        }
    }

    private static Step activity(Kind kind, int dailyMask) {
        return new Step("test-" + kind.id.replace('_', '-'), kind, dailyMask, 1, false, -1, -1, -1, -1, -1, -1);
    }

    private static void dashboardTracksImmediateSkipAndPausedStop() {
        Step daily = activity(Kind.DAILIES, 1);
        Step rest = activity(Kind.BREAK, 0);
        EzDailies.pendingMask = 0;
        EzDailies.pendingDelayMs = 1200;
        AutomationManager.replaceActivities(List.of(daily, rest, rest.duplicate(true)));
        try {
            AutomationManager.setPresetEnabled(true, null);
            ActivityDashboard dashboard = AutomationManager.activityDashboard();
            check(dashboard.skipped == 1 && dashboard.pending == 1 && dashboard.completed == 0,
                "Skipped startup accounts for exactly one step and leaves later work pending");
            check(dashboard.steps.get(0).state == ActivityState.SKIPPED
                && dashboard.steps.get(0).elapsedMs == 1200 && dashboard.steps.get(0).attempts == 1
                && dashboard.steps.get(0).reason.equals("Already done today"),
                "Immediate skip retains preflight time, one try and its reason");
            check(dashboard.steps.get(1).elapsedMs == 0, "Next step starts with its own timer");
            SystemClock.now += 2300;
            AutomationManager.togglePause();
            SystemClock.now += 5000;
            ActivityDashboard paused = AutomationManager.activityDashboard();
            check(paused.steps.get(1).elapsedMs == 2300 && paused.steps.get(1).state == ActivityState.PAUSED,
                "Paused activity clock is frozen");
            AutomationManager.togglePause();
            SystemClock.now += 700;
            AutomationManager.togglePause();
            SystemClock.now += 5000;
            AutomationManager.stop();
            ActivityDashboard stopped = AutomationManager.activityDashboard();
            check(stopped.steps.get(1).elapsedMs == 3000 && stopped.steps.get(1).state == ActivityState.STOPPED,
                "Stopped summary excludes both pauses and retains unfinished activity");
            check(stopped.result.equals("Plan stopped"), "Manual stop uses the plan stop result");
        } finally {
            AutomationManager.stop();
            EzDailies.pendingMask = 511;
            EzDailies.pendingDelayMs = 0;
        }
    }

    private static void dashboardBoundsMaxWait() {
        AutomationManager.setPlanCycles(1);
        AutoMax.allowStart = true;
        AutoMax.status = "Waiting for the map · 0/1 battles";
        AutomationManager.replaceActivities(List.of(activity(Kind.MAX, 0), activity(Kind.BREAK, 0)));
        try {
            AutomationManager.setPresetEnabled(true, null);
            AutomationManager.tickPlan(false);
            SystemClock.now += 45_000;
            AutoMax.status = "Battling";
            AutomationManager.tickPlan(false);
            SystemClock.now += 90_000;
            AutomationManager.tickPlan(false);
            check(AutoMax.running(), "Active battles have no idle timeout");
            AutoMax.status = "No Power Spots nearby; waiting";
            AutomationManager.tickPlan(false);
            SystemClock.now += 30_000;
            AutomationManager.togglePause();
            SystemClock.now += 90_000;
            AutomationManager.togglePause();
            AutoMax.status = "Waiting for the map (close any open screen) · 0/1 battles";
            SystemClock.now += 29_999;
            AutomationManager.tickPlan(false);
            check(AutoMax.running(), "Paused time is excluded");
            SystemClock.now++;
            AutomationManager.tickPlan(false);
            ActivityDashboard d = AutomationManager.activityDashboard();
            check(!AutoMax.running() && d.steps.get(0).state == ActivityState.DEFERRED
                && d.steps.get(0).reason.contains("map unavailable"), "Mixed idle messages defer Max once");
            AutomationManager.skipActivity();
            AutomationManager.tickPlan(false);
            AutoMax.status = "No Max Battles at the nearby Power Spots; waiting";
            AutomationManager.tickPlan(false);
            SystemClock.now += 60_000;
            AutomationManager.tickPlan(false);
            d = AutomationManager.activityDashboard();
            check(!AutomationManager.active() && d.steps.get(0).state == ActivityState.GAVE_UP
                && d.steps.get(0).attempts == 2 && d.steps.get(0).reason.contains("no matching Max Battles"),
                "Empty Max retry ends after one minute");
        } finally {
            AutomationManager.stop();
            AutoMax.reset();
            AutoMax.allowStart = false;
            AutomationManager.setPlanCycles(0);
            AutomationManager.replaceActivities(List.of());
        }
    }

    private static void dashboardTracksDeferredRaid(boolean retrySucceeds) {
        AutomationManager.setPlanCycles(1);
        AutoRaid.allowStart = true;
        AutoRaid.status = "Scanning: 0 active raids, 0 eggs";
        AutomationManager.replaceActivities(List.of(activity(Kind.RAID, 0), activity(Kind.BREAK, 0)));
        try {
            check(AutomationManager.activityDashboard() == null, "Editing the plan clears previous results");
            AutomationManager.setPresetEnabled(true, null);
            AutomationManager.tickPlan(false);
            SystemClock.now += 60_000;
            AutomationManager.tickPlan(false);
            ActivityDashboard deferred = AutomationManager.activityDashboard();
            check(deferred.pending == 1 && deferred.skipped == 0 && deferred.retries == 0
                && deferred.steps.get(0).state == ActivityState.DEFERRED
                && deferred.steps.get(0).elapsedMs == 60_000
                && deferred.steps.get(0).reason.contains("no active raids"),
                "An empty raid list defers the first try and preserves the reason");

            AutomationManager.skipActivity();
            AutomationManager.tickPlan(false);
            ActivityDashboard retry = AutomationManager.activityDashboard();
            check(retry.retries == 1 && retry.skipped == 1 && retry.pending == 0
                && retry.steps.get(0).state == ActivityState.RUNNING && retry.steps.get(0).attempts == 2,
                "Retry is counted once and manual skip belongs to the intervening step");
            AutomationManager.tickPlan(false);
            SystemClock.now += 60_000;
            if (retrySucceeds) AutoRaid.active = false;
            AutomationManager.tickPlan(false);
            ActivityDashboard finished = AutomationManager.activityDashboard();
            check(!AutomationManager.active() && finished.result.startsWith("Plan complete")
                && finished.steps.get(0).elapsedMs == 120_000 && finished.retries == 1,
                "Final dashboard retains time from both tries after the run ends");
            if (retrySucceeds) {
                check(finished.completed == 1 && finished.skipped == 1 && finished.steps.get(0).reason.isEmpty(),
                    "Successful retry completes the step and clears the deferral reason");
            } else {
                check(finished.completed == 0 && finished.skipped == 2
                    && finished.steps.get(0).state == ActivityState.GAVE_UP
                    && finished.steps.get(0).reason.contains("no active raids"),
                    "Exhausted retry counts as one skipped activity with a reason");
            }
        } finally {
            AutomationManager.stop();
            AutoRaid.stop();
            AutoRaid.allowStart = false;
            AutoRaid.status = null;
            AutomationManager.setPlanCycles(0);
            AutomationManager.replaceActivities(List.of());
        }
    }

    private static void dashboardDrainsAsyncStopBeforeNextActivityAndRetry() {
        AutomationManager.setPlanCycles(1);
        AutoRaid.allowStart = true;
        AutoRaid.asyncStop = true;
        AutoRaid.status = "Scanning: 0 active raids, 0 eggs";
        AutoMax.allowStart = true;
        AutomationManager.replaceActivities(List.of(activity(Kind.RAID, 0), activity(Kind.MAX, 0)));
        try {
            AutomationManager.setPresetEnabled(true, null);
            AutomationManager.tickPlan(false);
            SystemClock.now += 60_000;
            AutomationManager.tickPlan(false);

            // Auto Raid is still draining (stopping == true). Neither Auto Max nor the retry may start yet.
            ActivityDashboard draining = AutomationManager.activityDashboard();
            check(draining.steps.get(0).state == ActivityState.DEFERRED
                && draining.steps.get(0).attempts == 1
                && draining.steps.get(0).elapsedMs == 60_000,
                "Deferred raid waits while stopping without inflating attempts or duration");
            check(draining.steps.get(1).state == ActivityState.PENDING
                && draining.steps.get(1).attempts == 0
                && !AutoMax.running(),
                "Auto Max must not start or be skipped while Auto Raid is still stopping");

            // While still stopping, extra ticks keep waiting.
            SystemClock.now += 2_000;
            AutomationManager.tickPlan(false);
            check(AutomationManager.activityDashboard().steps.get(1).state == ActivityState.PENDING
                && AutomationManager.activityDashboard().steps.get(0).elapsedMs == 60_000,
                "Subsequent ticks wait for draining controller before advancing");

            // Once native confirms Auto Raid stopped, Auto Max starts cleanly (not skipped).
            AutoRaid.finishStop();
            AutomationManager.tickPlan(false);
            ActivityDashboard afterDrain = AutomationManager.activityDashboard();
            check(AutoMax.running() && afterDrain.steps.get(1).state == ActivityState.RUNNING
                && afterDrain.steps.get(1).attempts == 1,
                "Auto Max starts cleanly once Auto Raid finishes stopping");
            check(afterDrain.steps.get(0).state == ActivityState.DEFERRED
                && afterDrain.steps.get(0).attempts == 1,
                "Deferred raid is not retried before Auto Max runs");
        } finally {
            AutoRaid.finishStop();
            AutoRaid.asyncStop = false;
            AutoRaid.allowStart = false;
            AutoRaid.status = null;
            AutoMax.allowStart = false;
            AutoMax.stop();
            AutomationManager.stop();
            AutomationManager.setPlanCycles(0);
            AutomationManager.replaceActivities(List.of());
        }
    }

    private static void dashboardResumesRaidAfterBackground() {
        AutomationManager.setPlanCycles(1);
        AutoRaid.allowStart = true;
        AutoRocket.allowStart = true;
        Step raid = Step.presetStep("background-raid", Kind.RAID, 3, false, null);
        AutomationManager.replaceActivities(List.of(raid, activity(Kind.ROCKET, 0)));
        try {
            AutomationManager.setPresetEnabled(true, null);
            check(AutoRaid.running() && AutoRaid.lastLimit == 3, "The raid starts with the full activity goal");
            AutoRaid.completed = 1;
            AutomationManager.pauseForBackground();
            AutoRaid.reset(); // Android background teardown clears the old controller.
            check(AutomationManager.activityDashboard().steps.get(0).state == ActivityState.PAUSED,
                "A foreground interruption pauses the raid activity");
            Control.event("joystick-menu", "0|0");
            AutomationManager.resumeFromBackground();
            AutomationManager.tickPlan(false);
            check(!AutoRaid.running() && !AutoRocket.running(), "The raid waits for the map before restarting");
            Control.event("joystick-menu", SystemClock.now + "|1");
            SystemClock.now += JoystickVisibilityState.SETTLE_MS;
            Control.event("joystick-menu", SystemClock.now + "|1");
            AutomationManager.tickPlan(false);
            check(AutoRaid.running() && AutoRaid.lastLimit == 2 && !AutoRocket.running(),
                "The same raid step restarts with the remaining goal");
            check(AutomationManager.activityDashboard().steps.get(0).current == 1, "Completed raids remain credited");
            AutoRaid.completed = 2;
            AutoRaid.finishStop();
            AutomationManager.tickPlan(false);
            check(AutoRocket.running() && AutomationManager.activityDashboard().steps.get(0).total == 3,
                "The plan advances after the full raid goal with no duplicate credit");
        } finally {
            Control.event("joystick-menu", "0|0");
            AutoRaid.reset();
            AutoRaid.allowStart = false;
            AutoRocket.allowStart = false;
            AutomationManager.stop();
            AutomationManager.setPlanCycles(0);
            AutomationManager.replaceActivities(List.of());
        }
    }

    private static void dashboardSkipsGymWhenCoinCapCannotBeVerified() {
        Properties options = new Properties();
        options.setProperty("autoGymSkipAtCoinCap", "true");
        AutomationManager.setPlanCycles(1);
        AutoGym.todayReady = false;
        AutoRocket.allowStart = true;
        AutomationManager.replaceActivities(List.of(activity(Kind.GYM, 0).withOptions(options),
            activity(Kind.ROCKET, 0)));
        try {
            AutomationManager.setPresetEnabled(true, null);
            check(!AutoGym.running() && !AutoRocket.running(), "Gym waits for Today data");
            SystemClock.now += 30_001;
            AutomationManager.tickPlan(false);
            ActivityDashboard dashboard = AutomationManager.activityDashboard();
            check(!AutoGym.running() && dashboard.steps.get(0).state == ActivityState.SKIPPED
                && dashboard.steps.get(0).reason.contains("Could not verify today's PokéCoin cap"),
                "Configured coin cap must not be bypassed when Today data times out");
            check(AutoRocket.running(), "The plan advances to Rocket after skipping Gym");
        } finally {
            AutoGym.todayReady = true;
            AutoGym.reset();
            AutomationManager.stop();
            AutoRocket.allowStart = false;
            AutomationManager.setPlanCycles(0);
            AutomationManager.replaceActivities(List.of());
        }
    }

    private static void dashboardDefersGymWithNoSuitableTargets() {
        AutomationManager.setPlanCycles(1);
        AutoRocket.allowStart = true;
        AutomationManager.replaceActivities(List.of(activity(Kind.GYM, 0), activity(Kind.ROCKET, 0)));
        try {
            AutomationManager.setPresetEnabled(true, null);
            AutoGym.setTestStatus("Checking enemy gym defenders · 0/1 won · 0 placed");
            AutomationManager.tickPlan(false);
            SystemClock.now += 300_000;
            AutomationManager.tickPlan(false);
            check(AutoGym.running() && AutomationManager.activityDashboard().steps.get(0).state == ActivityState.RUNNING,
                "An ongoing scout does not defer Gym");

            String idle = "No gym to fill or suitable battle found; waiting · 0/1 won · 0 placed";
            AutoGym.setTestStatus(idle);
            AutomationManager.tickPlan(false);
            SystemClock.now += 120_000;
            AutoGym.setTestStatus("Checking enemy gym defenders · 0/1 won · 0 placed");
            AutomationManager.tickPlan(false);
            SystemClock.now += 180_000;
            AutoGym.setTestStatus(idle);
            AutomationManager.tickPlan(false);
            check(AutomationManager.activityDashboard().steps.get(0).state == ActivityState.DEFERRED
                && !AutoRocket.running(), "Gym defers after the no-target wait and drains before advancing");

            AutoGym.finish("Stopped", false);
            AutomationManager.tickPlan(false);
            check(AutoRocket.running(), "The plan advances to Rocket once Gym stops");
        } finally {
            AutoGym.reset();
            AutomationManager.stop();
            AutoRocket.allowStart = false;
            AutomationManager.setPlanCycles(0);
            AutomationManager.replaceActivities(List.of());
        }
    }

    private static void dashboardHandlesGymHandoff(boolean cleanupFailed, boolean timeLimit) {
        Step gym = activity(Kind.GYM, 0);
        AutomationManager.setPlanCycles(1);
        AutoRocket.allowStart = true;
        AutomationManager.replaceActivities(List.of(timeLimit ? gym.withTimeLimit(1) : gym,
            activity(Kind.ROCKET, 0)));
        String failure = "Could not leave the gym; check the game";
        try {
            AutomationManager.setPresetEnabled(true, null);
            check(AutoGym.running(), "Auto Gym starts in the plan");
            if (timeLimit) {
                SystemClock.now += 60_000;
                AutomationManager.tickPlan(false);
                check(AutomationManager.activityDashboard().steps.get(1).attempts == 0,
                    "Rocket waits while the timed Gym step is stopping");
            }
            AutoGym.finish(cleanupFailed ? failure : "Finished: 1 gym defeated", cleanupFailed);
            AutomationManager.tickPlan(false);
            ActivityDashboard dashboard = AutomationManager.activityDashboard();
            check(dashboard.steps.get(0).attempts == 1 && dashboard.retries == 0,
                "Gym handoff does not count as a retry");
            if (cleanupFailed) {
                check(!AutomationManager.active()
                    && dashboard.steps.get(0).state == ActivityState.SKIPPED
                    && dashboard.steps.get(0).reason.equals(failure),
                    "Failed Gym cleanup stops the plan and explains the incomplete step");
                check(dashboard.steps.get(1).state == ActivityState.PENDING
                    && dashboard.steps.get(1).attempts == 0,
                    "Rocket cannot start after failed Gym cleanup");
            } else {
                check(dashboard.steps.get(0).state == ActivityState.COMPLETED
                    && dashboard.steps.get(1).state == ActivityState.RUNNING
                    && dashboard.steps.get(1).attempts == 1,
                    "Clean Gym completion starts Rocket on its first try");
            }
        } finally {
            AutoGym.reset();
            AutomationManager.stop();
            AutoRocket.allowStart = false;
            AutomationManager.setPlanCycles(0);
            AutomationManager.replaceActivities(List.of());
        }
    }

    private static void dashboardBlocksHandoffWhenBattleScreenStaysOpen(Kind battle) {
        AutomationManager.setPlanCycles(1);
        AutoRaid.allowStart = true;
        AutoMax.allowStart = true;
        AutoRocket.allowStart = true;
        AutomationManager.replaceActivities(List.of(activity(battle, 0), activity(Kind.ROCKET, 0)));
        String failure = "Could not return to the map after " + battle.title;
        try {
            AutomationManager.setPresetEnabled(true, null);
            if (battle == Kind.RAID) {
                check(AutoRaid.running(), "Auto Raid starts in the plan");
                AutoRaid.cleanupFailed = true;
                AutoRaid.status = failure;
                AutoRaid.finishStop();
            } else {
                check(AutoMax.running(), "Auto Max starts in the plan");
                AutoMax.cleanupFailed = true;
                AutoMax.status = failure;
                AutoMax.stop();
            }
            AutomationManager.tickPlan(false);
            ActivityDashboard dashboard = AutomationManager.activityDashboard();
            check(!AutomationManager.active()
                && dashboard.steps.get(0).state == ActivityState.SKIPPED
                && dashboard.steps.get(0).reason.equals(failure),
                "A battle error with an open screen stops the plan and explains the incomplete step");
            check(dashboard.steps.get(1).state == ActivityState.PENDING && !AutoRocket.running(),
                "Rocket cannot begin behind the battle error");
        } finally {
            AutoRaid.reset();
            AutoMax.reset();
            AutomationManager.stop();
            AutoRaid.allowStart = false;
            AutoMax.allowStart = false;
            AutoRocket.allowStart = false;
            AutomationManager.setPlanCycles(0);
            AutomationManager.replaceActivities(List.of());
        }
    }

    private static void dashboardMarksSniperInterruptedByUser() {
        AutomationManager.setPlanCycles(1);
        AutomationManager.replaceActivities(List.of(activity(Kind.SNIPER, 0), activity(Kind.BREAK, 0)));
        Pad savedPad = null;
        java.lang.reflect.Field padField = null;
        Pad testPad = new Pad(new android.app.Activity());
        try {
            padField = Control.class.getDeclaredField("pad");
            padField.setAccessible(true);
            savedPad = (Pad) padField.get(null);
            padField.set(null, testPad);
            AutomationManager.setPresetEnabled(true, null);
            check(ShundoSniper.active(), "Sniper starts in AM plan");
            AutomationManager.onSniperStoppedByUser();
            ShundoSniper.setEnabled(testPad.activity, false);
            AutomationManager.tickPlan(false);
            ActivityDashboard afterStop = AutomationManager.activityDashboard();
            check(afterStop.steps.get(0).state == ActivityState.SKIPPED
                && afterStop.steps.get(0).reason.contains("interrupted by the user"),
                "Manually stopping Sniper marks it skipped as interrupted by the user");
            check(afterStop.steps.get(1).state == ActivityState.RUNNING,
                "Plan advances to the next activity after user interrupts Sniper");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Unable to attach test Pad", e);
        } finally {
            AutomationManager.stop();
            ShundoSniper.setEnabled(null, false);
            if (padField != null) {
                try { padField.set(null, savedPad); } catch (ReflectiveOperationException ignored) {}
            }
            AutomationManager.setPlanCycles(0);
            AutomationManager.replaceActivities(List.of());
        }
    }

    private static void dashboardResetsOnNextCycle() {
        AutomationManager.setPlanCycles(2);
        AutomationManager.replaceActivities(List.of(activity(Kind.BREAK, 0)));
        try {
            AutomationManager.setPresetEnabled(true, null);
            SystemClock.now += 60_000;
            AutomationManager.tickPlan(false);
            ActivityDashboard secondCycle = AutomationManager.activityDashboard();
            check(secondCycle.cycle == 2 && secondCycle.completed == 0 && secondCycle.retries == 0,
                "Starting the next cycle resets its summary counts");
            check(secondCycle.steps.get(0).elapsedMs == 0 && secondCycle.steps.get(0).attempts == 1,
                "Starting the next cycle resets elapsed time and tries");
        } finally {
            AutomationManager.stop();
            AutomationManager.setPlanCycles(0);
            AutomationManager.replaceActivities(List.of());
        }
    }

    private static void individualActivityPickerHasOneEntryPerKind() {
        EnumSet<Kind> remaining = EnumSet.allOf(Kind.class);
        remaining.remove(Kind.SET);
        for (AutomationStepRegistry.AutomationStepAdapter adapter : AutomationStepRegistry.all()) {
            check(remaining.remove(Kind.fromId(adapter.id())),
                "Unexpected or duplicate individual activity: " + adapter.id());
        }
        check(remaining.isEmpty(), "Both pickers should offer every individual kind: " + remaining);
    }

    private static void activitySetSettingsAreIndependent() {
        Step walk = new Step("walk-main", Kind.WALK, 0, 40, 1, 10, 20, 5, -1, -1, -1, 200);
        Step setWalk = new Step("walk-set", Kind.WALK, 0, 70, 3, 15, 30, 8, -1, -1, -1, 500);
        Properties gymOptions = new Properties();
        gymOptions.setProperty("autoGymRadiusM", "250");
        Step gym = Step.create(Kind.GYM).withOptions(gymOptions);
        gymOptions.setProperty("autoGymRadiusM", "500");
        Step setGym = Step.create(Kind.GYM).withOptions(gymOptions);
        Properties raidOptions = new Properties();
        raidOptions.setProperty("autoRaidBosses", "150");
        Step raid = Step.create(Kind.RAID).withOptions(raidOptions);
        raidOptions.setProperty("autoRaidBosses", "249,250");
        Step setRaid = Step.create(Kind.RAID).withOptions(raidOptions);
        Step items = Step.consumables("items-main", 1);
        Step setItems = Step.consumables("items-set", 6);

        Step set = Step.set("independent-set", 2, List.of(setWalk, setGym, setRaid, setItems));
        List<Step> configured = List.of(walk, gym, set, raid, items);
        Properties saved = new Properties();
        AutomationManagerPlan.write(saved, configured);
        List<Step> reloaded = AutomationManagerPlan.read(saved);
        check(reloaded.size() == configured.size(), "Main and set activities survive the settings round trip");
        for (int i = 0; i < configured.size(); i++) {
            check(configured.get(i).encode().equals(reloaded.get(i).encode()),
                "Each activity keeps its own configuration at plan position " + (i + 1));
        }

        Step loadedSet = reloaded.get(2);
        List<Step> editedChildren = new ArrayList<>(loadedSet.children);
        editedChildren.set(0, loadedSet.children.get(0).withTimeLimit(25));
        AutomationManagerPlan.write(saved, List.of(reloaded.get(0), reloaded.get(1),
            Step.set(loadedSet.id, loadedSet.count, editedChildren), reloaded.get(3), reloaded.get(4)));
        List<Step> edited = AutomationManagerPlan.read(saved);
        check(edited.get(0).encode().equals(walk.encode())
                && edited.get(2).children.get(0).timeLimitMinutes == 25,
            "Editing the set's Auto-walk keeps the main Auto-walk settings");
    }

    private static void activitySetsRunInOrderAndExhaustBeforeLaterCycles() {
        Step rest = activity(Kind.BREAK, 0);
        Step use = Step.consumables("use-star", 1 << 1);
        Step group = Step.set("set", 2, List.of(rest, use, rest.duplicate(true)));
        Properties saved = new Properties();
        AutomationManagerPlan.write(saved, List.of(group, rest.duplicate(true)));
        List<Step> decoded = AutomationManagerPlan.read(saved);
        Step loaded = decoded.get(0);
        check(loaded.count == 2 && loaded.children.size() == 3 && loaded.children.get(1).consumables == 2,
            "Set count, child order and consumables survive settings round trip");
        Step copy = loaded.duplicate(true);
        check(copy.count == 2 && !copy.id.equals(loaded.id) && !copy.children.get(1).id.equals(use.id),
            "Duplicating an Activity Set makes independent children");

        AutomationManager.setPlanCycles(2);
        AutomationManager.replaceActivities(decoded);
        try {
            AutomationManager.setPresetEnabled(true, null);
            for (int run = 1; run <= 2; run++) {
                check(AutomationManager.currentActivity() == 0
                    && AutomationManager.liveAction().contains("Activity Set " + run + "/2")
                    && AutomationManager.activityDashboard().steps.get(0).state == ActivityState.RUNNING,
                    "Each run starts with the first activity in the set");
                SystemClock.now += 60_000;
                AutomationManager.tickPlan(false);
                check(AutomationManager.usingConsumables(), "Consumable runs between the set's two activities");
                Control.activityBoosts.accept("0|0|0|0|0|0|0|0|0|1", SystemClock.now);
                AutomationManager.tickPlan(false);
                ActivityDashboard duringSet = AutomationManager.activityDashboard();
                check(duringSet.steps.get(1).state == ActivityState.SKIPPED
                    && duringSet.steps.get(2).state == ActivityState.RUNNING,
                    "An unavailable item skips its step and lets the set advance");
                SystemClock.now += 60_000;
                AutomationManager.tickPlan(false);
            }
            check(AutomationManager.currentActivity() == 1 && AutomationManager.activityDashboard().cycle == 1,
                "The following ordinary activity starts after both passes of the set");
            SystemClock.now += 60_000;
            AutomationManager.tickPlan(false);
            ActivityDashboard next = AutomationManager.activityDashboard();
            check(next.cycle == 2 && next.steps.get(3).state == ActivityState.RUNNING
                && next.steps.get(0).reason.contains("run count reached"),
                "The second main cycle skips the exhausted set");
            SystemClock.now += 60_000;
            AutomationManager.tickPlan(false);
            check(!AutomationManager.active(), "The plan stops after its configured cycle limit");
            AutomationManager.setPresetEnabled(true, null);
            check(AutomationManager.currentActivity() == 0 && AutomationManager.liveAction().contains("Activity Set 1/2"),
                "Starting a new session restores the set's configured runs");
            AutomationManager.stop();
            AutomationManager.setPlanCycles(0);
            AutomationManager.replaceActivities(List.of(Step.set("sets-only", 2, List.of(rest))));
            AutomationManager.setPresetEnabled(true, null);
            SystemClock.now += 60_000;
            AutomationManager.tickPlan(false);
            SystemClock.now += 60_000;
            AutomationManager.tickPlan(false);
            check(!AutomationManager.active() && AutomationManager.activityDashboard().cycle == 1,
                "An unlimited plan with only a finite set ends when the set is exhausted");
        } finally {
            AutomationManager.stop();
            AutomationManager.setPlanCycles(0);
            AutomationManager.replaceActivities(List.of());
            Control.activityBoosts.reset();
        }
    }

    private static void scheduledConsumablesWaitForConfirmationAndIgnoreReserves() {
        AutomationManagerPreferences.BoostItem egg = AutomationManagerPreferences.BoostItem.LUCKY_EGG;
        int reserve = AutomationManager.boostReserve(egg);
        AutomationManager.setBoostReserve(egg, 100);
        AutomationManager.setPlanCycles(1);
        AutomationManager.replaceActivities(List.of(Step.consumables("items", 15), activity(Kind.BREAK, 0)));
        try {
            Control.activityBoosts.accept("1|0|2|0|3|0|1|0|0|1", SystemClock.now);
            AutomationManager.setPresetEnabled(true, null);
            check(Control.autoBoostConfig().startsWith("B5|0|0|"), "Scheduled steps poll without opening AMOLED");
            AutomationManager.tickPlan(false);
            check(Control.autoBoostConfig().startsWith("B5|4|"), "Daily wins when both incense types were selected");
            String dailyRequest = Control.autoBoostConfig();
            AutomationManager.tickPlan(false);
            check(dailyRequest.equals(Control.autoBoostConfig()) && AutomationManager.currentActivity() == 0,
                "The session waits on the same request until native confirms it");

            SystemClock.now += 2_000;
            Control.activityBoosts.accept("1|0|2|0|3|0|0|900|1|1", SystemClock.now);
            AutomationManager.tickPlan(false);
            check(Control.autoBoostConfig().startsWith("B5|1|") && AutomationManager.boostReserve(egg) == 100,
                "An explicit Lucky Egg request uses stock below its reserve without changing the rule");
            SystemClock.now += 2_000;
            Control.activityBoosts.accept("0|1800|2|0|3|0|0|898|1|1", SystemClock.now);
            AutomationManager.tickPlan(false);
            check(Control.autoBoostConfig().startsWith("B5|2|"), "Star Piece follows the confirmed Lucky Egg");
            SystemClock.now += 2_000;
            Control.activityBoosts.accept("0|1798|1|1800|3|0|0|896|1|1", SystemClock.now);
            AutomationManager.tickPlan(false);
            ActivityDashboard done = AutomationManager.activityDashboard();
            check(done.steps.get(0).state == ActivityState.COMPLETED
                && done.steps.get(0).reason.equals("Incense (another incense is active)")
                && done.steps.get(1).state == ActivityState.RUNNING,
                "The step reports the incense conflict and advances after its other requests succeed");
        } finally {
            AutomationManager.stop();
            AutomationManager.setBoostReserve(egg, reserve);
            AutomationManager.setPlanCycles(0);
            AutomationManager.replaceActivities(List.of());
            Control.activityBoosts.reset();
        }
    }

    private static void scheduledConsumablesReleaseRequestsOnSkip() {
        AutomationManager.replaceActivities(List.of(Step.consumables("use-egg", 1), activity(Kind.BREAK, 0)));
        try {
            Control.activityBoosts.accept("2|0|0|0|0|0|0|0|0|1", SystemClock.now);
            AutomationManager.setPresetEnabled(true, null);
            AutomationManager.tickPlan(false);
            check(Control.autoBoostConfig().startsWith("B5|1|"), "Lucky Egg request is pending");
            AutomationManager.skipActivity();
            check(Control.autoBoostConfig().startsWith("B5|0|0|"), "Skip withdraws the outstanding request");
            AutomationManager.tickPlan(false);
            check(AutomationManager.currentActivity() == 1, "Skipping a consumable advances to the next activity");
        } finally {
            AutomationManager.stop();
            AutomationManager.replaceActivities(List.of());
            Control.activityBoosts.reset();
        }
    }

    private static void scheduledIncenseTimesOutAndKeepsTheSessionMoving() {
        AutomationManager.replaceActivities(List.of(Step.consumables("use-incense", 1 << 2), activity(Kind.BREAK, 0)));
        try {
            Control.activityBoosts.accept("0|0|0|0|3|0|1|0|0|1", SystemClock.now);
            AutomationManager.setPresetEnabled(true, null);
            AutomationManager.tickPlan(false);
            check(Control.autoBoostConfig().startsWith("B5|3|"), "Regular Incense can be used by itself");
            SystemClock.now += 12_000;
            AutomationManager.tickPlan(false);
            ActivityDashboard dashboard = AutomationManager.activityDashboard();
            check(dashboard.steps.get(0).state == ActivityState.SKIPPED
                && dashboard.steps.get(0).reason.contains("start unconfirmed")
                && dashboard.steps.get(1).state == ActivityState.RUNNING,
                "An unconfirmed request expires and the activity after it starts");
        } finally {
            AutomationManager.stop();
            AutomationManager.replaceActivities(List.of());
            Control.activityBoosts.reset();
        }
    }

    private static void randomizedAttemptRadiusRespectsConfiguredMax() {
        check("off".equals(AutomationManagerPreferences.formatAttemptRadius(0)), "Zero formats as off");
        check("10 m".equals(AutomationManagerPreferences.formatAttemptRadius(10)), "Below 15 m stays fixed");
        check("15 m".equals(AutomationManagerPreferences.formatAttemptRadius(15)), "Exactly 15 m stays fixed");
        check("15–30 m".equals(AutomationManagerPreferences.formatAttemptRadius(30)), "Spin max formats dynamically");
        check("15–35 m".equals(AutomationManagerPreferences.formatAttemptRadius(35)), "Catch max formats dynamically");

        AutomationManagerPreferences p = new AutomationManagerPreferences();
        p.setRandomizeRadii(true);
        p.setActive(true);

        p.setAutoAreaCatchRadiusM(0);
        p.setAutoAreaSpinRadiusM(0);
        check(!p.randomizeAttempt(true) && !p.randomizeAttempt(false), "Zero disables rolling");

        p.setAutoAreaCatchRadiusM(10);
        p.setAutoAreaSpinRadiusM(14);
        check(!p.randomizeAttempt(true) && !p.randomizeAttempt(false), "Below 15 m uses fixed slider value");

        p.setAutoAreaCatchRadiusM(15);
        p.setAutoAreaSpinRadiusM(15);
        check(!p.randomizeAttempt(true) && !p.randomizeAttempt(false), "Exactly 15 m skips degenerate roll");

        p.setAutoAreaCatchRadiusM(35);
        p.setAutoAreaSpinRadiusM(30);
        check(p.randomizeAttempt(true) && p.randomizeAttempt(false), "Above 15 m enables rolling up to slider max");

        p.setRandomizeRadii(false);
        check(!p.randomizeAttempt(true) && !p.randomizeAttempt(false), "Unchecked toggle disables rolling");
    }

    private static void amFloatingBarAndAutoResumePreferencesAndLifecycle() {
        // 1. BarIcon persistence, reorder, toggle, unknown/duplicate handling, scale clamping, defaults
        AutomationManagerPreferences p = new AutomationManagerPreferences();
        check(!p.autoResume(), "Auto-resume defaults off");
        check(p.amBarExpanded(), "AM bar defaults expanded");
        check(p.amBarScale() == 100, "AM bar defaults 100% scale");
        check(p.amBarAmoledMode() == AutomationManagerPreferences.AM_BAR_AMOLED_MINIMAL, "AMOLED mode defaults minimal");
        check(p.enabledBarIcons().size() == AutomationManagerPreferences.BarIcon.values().length,
            "All core bar icons enabled by default");

        p.setAmBarExpanded(false);
        p.setAmBarScale(117);
        check(p.amBarScale() == 115, "Scale snaps to 5% step");
        p.setAmBarScale(40);
        check(p.amBarScale() == 80, "Scale clamps min");
        p.setAmBarScale(250);
        check(p.amBarScale() == 130, "Scale clamps max");
        p.setAmBarAmoledMode(AutomationManagerPreferences.AM_BAR_AMOLED_MAP);
        p.setBarIconEnabled(AutomationManagerPreferences.BarIcon.LOCAL_TIME, false);
        check(p.moveBarIcon(6, 0), "Move last icon to front succeeds");
        p.setAutoResume(true);

        Properties saved = new Properties();
        p.write(saved);
        AutomationManagerPreferences restored = new AutomationManagerPreferences();
        restored.read(saved);
        check(!restored.amBarExpanded() && restored.amBarScale() == 130, "Bar expanded & scale round-trip");
        check(restored.amBarAmoledMode() == AutomationManagerPreferences.AM_BAR_AMOLED_MAP, "AMOLED mode round-trips");
        check(restored.autoResume(), "Auto-resume flag round-trips");
        check(restored.barIconOrder().get(0) == AutomationManagerPreferences.BarIcon.AUTO_RESUME,
            "Icon reorder round-trips");
        check(!restored.barIconEnabled(AutomationManagerPreferences.BarIcon.LOCAL_TIME),
            "Disabled icon stays disabled across reload");

        // Malformed tokens are ignored and missing icons are appended
        saved.setProperty(AutomationManagerPreferences.KEY_AM_BAR_ICONS_ORDER, "preset,bogus,preset,local_time");
        saved.setProperty(AutomationManagerPreferences.KEY_AM_BAR_ICONS_ENABLED, "");
        restored.read(saved);
        check(restored.barIconOrder().get(0) == AutomationManagerPreferences.BarIcon.PRESET
            && restored.barIconOrder().size() == AutomationManagerPreferences.BarIcon.values().length,
            "Order tolerates duplicates and unknown tokens");
        check(restored.enabledBarIcons().isEmpty(), "Empty enabled list disables all strip icons");

        restored.resetAmBarDefaults();
        check(restored.amBarExpanded() && restored.amBarScale() == 100
            && restored.enabledBarIcons().size() == AutomationManagerPreferences.BarIcon.values().length,
            "Reset restores bar defaults");

        // 2. Auto-resume lifecycle: disconnect saves & resumes at cursor; manual stop & account reset clear
        AutomationManager.replaceActivities(List.of(activity(Kind.BREAK, 0), activity(Kind.BREAK, 0)));
        try {
            AutomationManager.setAutoResume(true);
            AutomationManager.setPresetEnabled(true, null);
            AutomationManager.skipActivity();
            AutomationManager.tickPlan(false);
            check(AutomationManager.active() && AutomationManager.currentActivity() == 1, "Moved to second activity");

            AutomationManager.onConnectionLost();
            check(!AutomationManager.active() && AutomationManager.resumePending(),
                "Connection loss stops runtime while keeping auto-resume snapshot");

            boolean resumed = AutomationManager.maybeAutoResume(null);
            check(resumed && AutomationManager.active() && AutomationManager.currentActivity() == 1,
                "Auto-resume restarts at the interrupted second activity");

            AutomationManager.endPlanForResume(AutomationManager.WALK_INTERRUPTED);
            check(AutomationManager.resumePending() && AutomationManager.autoResumePending(),
                "same-process walk interruption keeps transient auto-resume armed");
            SystemClock.now += 2500L; // Let the automatic resume retry interval elapse.
            check(AutomationManager.maybeAutoResume(null) && AutomationManager.active()
                    && AutomationManager.currentActivity() == 1,
                "same-process walk interruption resumes at its saved activity");

            AutomationManager.setPresetEnabled(false, null);
            check(!AutomationManager.active() && !AutomationManager.resumePending(),
                "Manual stop clears pending auto-resume snapshot");
            check(!AutomationManager.maybeAutoResume(null), "Will not auto-resume after manual stop");

            // Account switch / explicit resetRuntime clears snapshot too
            AutomationManager.setPresetEnabled(true, null);
            AutomationManager.resetRuntime();
            check(!AutomationManager.resumePending(), "Explicit resetRuntime clears pending auto-resume");

            // Auto team mode defaults to Random and round-trips through Properties
            AutomationManagerPreferences teamPrefs = new AutomationManagerPreferences();
            check(teamPrefs.autoTeamMode() == TrainerTeam.Mode.RANDOM, "Auto team mode defaults to RANDOM");
            Properties teamProps = new Properties();
            teamPrefs.setAutoTeamMode(TrainerTeam.Mode.BLUE);
            teamPrefs.write(teamProps);
            AutomationManagerPreferences teamRestored = new AutomationManagerPreferences();
            teamRestored.read(teamProps);
            check(teamRestored.autoTeamMode() == TrainerTeam.Mode.BLUE, "Auto team mode round-trips");
            teamProps.setProperty(AutomationManagerPreferences.KEY_AUTO_TEAM_MODE, "INVALID");
            teamRestored.read(teamProps);
            check(teamRestored.autoTeamMode() == TrainerTeam.Mode.RANDOM, "Invalid auto team mode falls back to RANDOM");

            // A saved checkpoint on cold launch requires Play and resumes at its saved cursor.
            AutomationManager.setAutoResume(true);
            AutomationManager.setPresetEnabled(true, null);
            AutomationManager.skipActivity();
            AutomationManager.tickPlan(false);
            check(AutomationManager.active() && AutomationManager.currentActivity() == 1, "Moved to second activity before manual resume");
            AutomationManager.onConnectionLost();
            check(AutomationManager.resumePending(), "Resume snapshot pending after disconnect");
            Properties checkpoint = new Properties();
            AutomationManager.write(checkpoint);
            AutomationManager.read(checkpoint);
            check(AutomationManager.autoResume() && AutomationManager.resumePending(),
                "Cold launch loads the saved auto-resume setting and checkpoint");
            check(!AutomationManager.autoResumePending() && !AutomationManager.maybeAutoResume(null)
                    && !AutomationManager.active(),
                "Cold launch must wait for Play even with a saved task and Auto-resume enabled");
            AutomationManager.setPresetEnabled(true, null);
            check(AutomationManager.active() && AutomationManager.currentActivity() == 1,
                "setPresetEnabled(true) resumes at saved cursor instead of restarting from step 1");
            AutomationManager.onConnectionLost();
            // Even with autoResume OFF, checkpoint stays offered for manual Resume + Start over,
            // and auto-resume will NOT fire automatically.
            AutomationManager.setAutoResume(false);
            check(AutomationManager.resumePending() && AutomationManager.resumeStepLabel().contains("Step 2/2"),
                "Interrupted checkpoint stays available with autoResume OFF: " + AutomationManager.resumeStepLabel());
            check(!AutomationManager.maybeAutoResume(null), "Auto-resume stays off when toggle is OFF");
            AutomationManager.startOver(null);
            check(AutomationManager.active() && AutomationManager.currentActivity() == 0,
                "startOver clears checkpoint and starts from step 1");
            AutomationManager.stop();
        } finally {
            AutomationManager.setAutoResume(false);
            AutomationManager.stop();
            AutomationManager.replaceActivities(List.of());
        }
    }

    private static void verifyWalkingDefaults(AutomationManagerPreferences p) {
        check(p.savedWalkSpeedKmh() == 8 && p.randomizeWalkSpeed() && p.walkSpeedRandomMinKmh() == 6
                && p.walkSpeedRandomMaxKmh() == 9 && p.walkSpeedIntervalS() == 27,
            "Fresh walking defaults are 8 km/h with 6–9 km/h randomization every 27 seconds");
    }

    private static void freshWalkingDefaults() {
        AutomationManagerPreferences p = new AutomationManagerPreferences();
        verifyWalkingDefaults(p);
        Properties olderProfile = new Properties();
        p.read(olderProfile);
        verifyWalkingDefaults(p);
        p.setWalkSpeedKmh(10);
        p.setRandomizeWalkSpeed(false);
        p.setWalkSpeedRandomMinKmh(7);
        p.setWalkSpeedRandomMaxKmh(12);
        p.setWalkSpeedIntervalS(40);
        p.write(olderProfile);
        p.read(null);
        verifyWalkingDefaults(p);
        p.setActive(true);
        p.activity = new AutomationManagerPlan.Step("speed-override", 0, 3, false, -1, -1, 12);
        check(p.resolveWalkSpeedKmh() == 12, "An activity's explicit speed takes precedence over randomization");
        p.read(olderProfile);
        check(p.savedWalkSpeedKmh() == 10 && !p.randomizeWalkSpeed() && p.walkSpeedRandomMinKmh() == 7
                && p.walkSpeedRandomMaxKmh() == 12 && p.walkSpeedIntervalS() == 40,
            "Explicit values are preserved, including the former default numbers");
    }

    private static void prioritizeCatchWhenBagFullAndReserves() {
        AutomationManagerPreferences p = new AutomationManagerPreferences();
        check(p.prioritizeCatchEnabled(), "Prioritize catch defaults on");
        check(p.prioritizeCatchBagPercent() == 80, "Default bag threshold is 80%");
        check(p.prioritizeCatchReservePoke() == 0
            && p.prioritizeCatchReserveGreat() == 0
            && p.prioritizeCatchReserveUltra() == 20,
            "Default ball reserves are 0 / 0 / 20");

        // ResearchPreferences enableAllAndSelectAll ticks every box + all catalog tasks.
        ResearchPreferences rp = new ResearchPreferences();
        rp.observe("FIELD_ITEM_1", "Catch 5", "Poké Ball", ResearchPreferences.ITEM);
        rp.observe("FIELD_EVENT_2", "Power up 3", "Stardust", ResearchPreferences.EVENT);
        int ticked = rp.enableAllAndSelectAll();
        check(ticked == 2 && rp.selectedCount() == 2, "Research enableAllAndSelectAll ticks catalog tasks");
        check(rp.claim() && rp.claimSpecial() && rp.claimTimed() && rp.claimOther()
            && rp.tasks() && rp.taskSnapshot() && rp.taskThrow() && rp.taskBerry() && rp.taskEvolve()
            && rp.remove() && rp.catchEncounters(),
            "Research enableAllAndSelectAll turns on all checkboxes");
        check(AutomationStepRegistry.get("research") != null, "Research registered in Add picker");
        check(Step.create(Kind.RESEARCH).summary().equals("Enable all Research options"), "Research step summary");

        // Persistence & clamping
        p.setPrioritizeCatchEnabled(true);
        p.setPrioritizeCatchBagPercent(150);
        p.setPrioritizeCatchReservePoke(5);
        p.setPrioritizeCatchReserveGreat(10);
        p.setPrioritizeCatchReserveUltra(35);
        java.util.Properties props = new java.util.Properties();
        p.write(props);
        AutomationManagerPreferences restored = new AutomationManagerPreferences();
        restored.read(props);
        check(restored.prioritizeCatchEnabled()
            && restored.prioritizeCatchBagPercent() == 100
            && restored.prioritizeCatchReservePoke() == 5
            && restored.prioritizeCatchReserveGreat() == 10
            && restored.prioritizeCatchReserveUltra() == 35,
            "Prioritize catch settings persist and clamp");

        // Hysteresis cycle: 80% threshold, reserves 0 / 0 / 20
        AutomationManagerPreferences h = new AutomationManagerPreferences();
        h.setPrioritizeCatchEnabled(true);
        h.setPrioritizeCatchBagPercent(80);
        h.setPrioritizeCatchReservePoke(0);
        h.setPrioritizeCatchReserveGreat(0);
        h.setPrioritizeCatchReserveUltra(20);

        check(!h.updatePrioritizeCatch(790, 1000, true, 50, 50, 50), "Below threshold keeps spinning");
        check(!h.updatePrioritizeCatch(850, 1000, false, 50, 50, 50), "Unknown ball counts do not trigger");
        check(!h.updatePrioritizeCatch(850, 1000, true, 0, 0, 20), "At reserve limits does not pause spinning");
        check(h.updatePrioritizeCatch(800, 1000, true, 10, 0, 20), "Hitting threshold with balls above reserve pauses spinning");
        check(h.updatePrioritizeCatch(600, 1000, true, 1, 0, 15), "Stays catch-only while any ball exceeds its reserve");
        check(!h.updatePrioritizeCatch(600, 1000, true, 0, 0, 20), "Dropping all balls to reserve resumes spinning");
        check(!h.updatePrioritizeCatch(799, 1000, true, 100, 50, 50), "Spinning continues until bag reaches threshold again");
        check(h.updatePrioritizeCatch(810, 1000, true, 100, 50, 50), "Second cycle pauses spinning at threshold");
        h.setPrioritizeCatchEnabled(false);
        check(!h.isPrioritizeCatchActive(), "Disabling option immediately clears active latch");

        // Starter-account Fast-Skip Gate checks.
        Step gym = Step.create(Kind.GYM);
        Step raid = Step.create(Kind.RAID);
        Step rocket = Step.create(Kind.ROCKET);
        Step max = Step.create(Kind.MAX);
        Step gifts = Step.create(Kind.GIFTS);
        Step giftsFullBag = new Step("gifts-full", Kind.GIFTS, 0, 1, 1, 1, 0, 0, -1, -1, -1, 0);
        Step dailies = Step.daily("d-1", 189, true);
        Step walk = Step.walk("w-1", 30, 1, false);

        check(AutoRaidPreferences.TIER_FIVE_STAR == 4, "Zero-Touch RAID tierMask literal matches TIER_FIVE_STAR");
        check((1 | 4 | 8 | 16 | 32 | 128) == 189, "Zero-Touch DAILIES mask literal excludes GIFTS/ROUTE/INCENSE");

        check(AutomationManager.starterSkipReason(gym, 3, "", -1, -1, -1, false, false, false, false, false, false)
            .startsWith("TRAINER_LEVEL_TOO_LOW:"), "Level < 5 fast-skips GYM");
        check(AutomationManager.starterSkipReason(raid, 4, "", -1, -1, -1, false, false, false, false, false, false)
            .startsWith("TRAINER_LEVEL_TOO_LOW:"), "Level < 5 fast-skips RAID");
        check(AutomationManager.starterSkipReason(dailies, 1, "", -1, -1, -1, false, false, false, false, false, false) == null,
            "Level 1 still runs EZ Dailies for XP");
        check(AutomationManager.starterSkipReason(walk, 1, "", -1, -1, -1, false, false, false, false, false, false) == null,
            "Level 1 still runs Auto-walk for XP");
        check(AutomationManager.starterSkipReason(gym, 5, "", -1, -1, -1, false, false, false, false, false, false) == null,
            "Level 5 unlocks GYM");
        check(AutomationManager.starterSkipReason(rocket, 7, "", -1, -1, -1, false, false, false, false, false, false)
            .startsWith("TRAINER_LEVEL_TOO_LOW:"), "Level < 8 fast-skips ROCKET");
        check(AutomationManager.starterSkipReason(max, 12, "", -1, -1, -1, false, false, false, false, false, false)
            .startsWith("TRAINER_LEVEL_TOO_LOW:"), "Level < 13 fast-skips MAX");
        check(AutomationManager.starterSkipReason(max, 0, "", -1, -1, -1, false, false, false, false, false, false) == null,
            "Unknown level (0) never false-skips");
        check(AutomationManager.starterSkipReason(gym, 20, "UNSET", -1, -1, -1, false, false, false, false, false, false)
            .startsWith("TEAM_UNSET:"), "Unset team fast-skips GYM");
        check(AutomationManager.starterSkipReason(raid, 20, "UNSET", -1, -1, -1, false, false, false, false, false, false)
            .startsWith("TEAM_UNSET:"), "Unset team fast-skips RAID");
        check(AutomationManager.starterSkipReason(gym, 20, "RED", -1, -1, -1, false, false, true, false, false, false)
            .startsWith("COIN_CAP:"), "Coin cap fast-skips GYM");
        check(AutomationManager.starterSkipReason(gym, 20, "BLUE", -1, -1, -1, false, false, false, true, false, false)
            .startsWith("DEFENDER_CAP:"), "Defender cap fast-skips GYM");
        check(AutomationManager.starterSkipReason(raid, 20, "YELLOW", -1, -1, -1, false, false, false, false, true, false)
            .startsWith("FREE_PASS_USED:"), "Spent free pass fast-skips RAID");
        check(AutomationManager.starterSkipReason(gifts, 20, "RED", 0, 100, 500, false, false, false, false, false, false)
            .startsWith("NO_FRIENDS:"), "Zero friends fast-skips GIFTS");
        check(AutomationManager.starterSkipReason(rocket, 20, "RED", -1, -1, -1, false, false, false, false, false, true)
            .startsWith("PARTY_UNHEALTHY:"), "Unhealthy party without revives fast-skips battle steps");
        check(AutomationManager.starterSkipReason(gifts, 20, "RED", 5, 500, 500, true, false, false, false, false, false) == null,
            "Bag full allows one auto-clean attempt before skipping GIFTS");
        check(AutomationManager.starterSkipReason(gifts, 20, "RED", 5, 500, 500, true, true, false, false, false, false)
            .startsWith("BAG_FULL:"), "Bag full after auto-clean attempt fast-skips GIFTS");
        check(AutomationManager.starterSkipReason(giftsFullBag, 20, "RED", 5, 500, 500, false, false, false, false, false, false) == null,
            "GIFTS with fullBag enabled does not skip on full bag");

        // AM floating bar layout preferences (corner + shortcut visibility).
        AutomationManagerPreferences barPrefs = new AutomationManagerPreferences();
        check(barPrefs.amBarCorner() == AutomationManagerPreferences.AM_BAR_CORNER_TOP_LEFT, "Default bar corner is Top left");
        check(barPrefs.amBarShowShortcuts(), "Default shortcut strip is visible");
        barPrefs.setAmBarCorner(AutomationManagerPreferences.AM_BAR_CORNER_BOTTOM_LEFT);
        barPrefs.setAmBarShowShortcuts(false);
        Properties barProps = new Properties();
        barPrefs.write(barProps);
        AutomationManagerPreferences barRestored = new AutomationManagerPreferences();
        barRestored.read(barProps);
        check(barRestored.amBarCorner() == AutomationManagerPreferences.AM_BAR_CORNER_BOTTOM_LEFT, "Bar corner persists");
        check(!barRestored.amBarShowShortcuts(), "Bar shortcut visibility persists");
        check("Bottom left".equals(AutomationManagerPreferences.formatAmBarCorner(barRestored.amBarCorner())), "Corner formats cleanly");
        barRestored.resetAmBarDefaults();
        check(barRestored.amBarCorner() == AutomationManagerPreferences.AM_BAR_CORNER_TOP_LEFT, "Reset restores Top left corner");
        check(barRestored.amBarShowShortcuts(), "Reset restores shortcut strip");

        // Auto-tag RULE_HUNDO, RULE_SHUNDO, mask migration, and trade tag alias migration.
        AutoTagPreferences tags = new AutoTagPreferences();
        check(tags.ruleEnabled(AutoTagPreferences.RULE_HUNDO) && tags.ruleEnabled(AutoTagPreferences.RULE_SHUNDO),
            "RULE_HUNDO and RULE_SHUNDO default on");
        check(tags.label("Can be traded - Regular").equals("Can be traded - Regular")
            && tags.label("Can be traded - Special").equals("Can be traded - Special"),
            "Trade tags default to renamed labels");
        Properties legacyTags = new Properties();
        legacyTags.setProperty(AutoTagPreferences.KEY_MASK, "268435455");
        legacyTags.setProperty("automationManagerAutoTagName.Tradable", "MyTrade");
        legacyTags.setProperty("automationManagerAutoTagName.Special Trade", "MySpecial");
        tags.read(legacyTags);
        check(tags.mask() == AutoTagPreferences.RULE_ALL, "Old 28-bit mask migrates to RULE_ALL");
        check(tags.label("Can be traded - Regular").equals("MyTrade"), "Legacy Tradable custom alias migrates");
        check(tags.label("Can be traded - Special").equals("MySpecial"), "Legacy Special Trade custom alias migrates");
        Properties savedTags = new Properties();
        tags.write(savedTags);
        check(savedTags.getProperty("automationManagerAutoTagName.Tradable") == null
            && savedTags.getProperty("automationManagerAutoTagName.Special Trade") == null,
            "Legacy trade alias keys removed after write");
    }

    private static void requireBoostsForCatchAndClaimGating() {
        AutomationManagerPreferences p = new AutomationManagerPreferences();
        check(p.requireBoostsForCatchAndClaim(), "Boost gate defaults on");
        p.setRequireBoostsForCatchAndClaim(false);
        Properties saved = new Properties();
        p.write(saved);
        AutomationManagerPreferences restored = new AutomationManagerPreferences();
        restored.read(saved);
        check(!restored.requireBoostsForCatchAndClaim(), "Boost gate false persists");
        p.setRequireBoostsForCatchAndClaim(true);
        p.write(saved);
        restored.read(saved);
        check(restored.requireBoostsForCatchAndClaim(), "Boost gate true persists");

        ResearchPreferences research = new ResearchPreferences();
        Properties rp = new Properties();
        rp.setProperty("researchClaim", "true");
        rp.setProperty("researchCatch", "true");
        rp.setProperty("researchClaimSpecial", "true");
        rp.setProperty("researchClaimTimed", "true");
        rp.setProperty("researchClaimOther", "true");
        rp.setProperty("researchRemove", "true");
        rp.setProperty("researchSelected", "TASK_A");
        rp.setProperty("researchTasks", "true");
        rp.setProperty("researchTaskSnapshot", "true");
        research.read(rp);
        check("R3|1|1|1|7|1|TASK_A".equals(research.config(true)), "Ungated research config preserves all flags");
        check("R4|1|1|1|0|3|1|TASK_A".equals(research.config(false)),
            "Gated research config holds GO Pass/other (bit 4) and story/pass encounters while keeping field, special, timed, delete & tasks");

        long now = SystemClock.now;
        try {
            Control.activityBoosts.reset();
            Control.aodBoosts.reset();
            ResearchSettings.read(rp);
            AutomationManager.setAutoAreaCatchRadiusM(30);
            AutomationManager.setAutoAreaSpinRadiusM(40);
            AutomationManager.setActive(true);
            AutomationManager.setRequireBoostsForCatchAndClaim(true);

            check(Control.autoBoostConfig().startsWith("B5|0|0|"),
                "Boost gate keeps active buffs polled even outside AM consumables / AMOLED");
            check(Control.boostGateHolding(), "No boosts active holds GO Pass boost gate");
            check(!AutomationManager.catchLaneHeld(), "GO Pass boost gate must never hold regular map catching");
            check(!AutomationManager.spinLaneHeld(), "GO Pass boost gate keeps PokéStop spin lane open");
            check(AutomationManager.effectiveAutoAreaCatchRadiusM() == 30, "Regular map catch radius unaffected by GO Pass boost gate");
            check("R4|1|1|1|0|3|1|TASK_A".equals(Control.researchConfig()), "No boosts gates only GO Pass/other & story/pass encounters");

            // Lucky Egg only still holds.
            Control.activityBoosts.accept("1|600|1|0|0|0|0|0|0|1", now);
            check(Control.boostGateHolding() && "waiting for Star Piece".equals(Control.boostGateShortReason()),
                "Lucky Egg only still waits for Star Piece");
            // Star Piece only still holds (two polls clear AodBoosts single-poll missing debounce).
            Control.activityBoosts.accept("1|0|1|600|0|0|0|0|0|1", now + 1000);
            Control.activityBoosts.accept("1|0|1|600|0|0|0|0|0|1", now + 2000);
            check(Control.boostGateHolding() && "waiting for Lucky Egg".equals(Control.boostGateShortReason()),
                "Star Piece only still waits for Lucky Egg");
            // Both active releases GO Pass / pass claims and story/pass encounters.
            Control.activityBoosts.accept("1|600|1|600|0|0|0|0|0|1", now + 3000);
            check(!Control.boostGateHolding(), "Both boosts active releases gate");
            check(!AutomationManager.catchLaneHeld(), "Both boosts keeps catch lane open");
            check(AutomationManager.effectiveAutoAreaCatchRadiusM() == 30, "Both boosts keeps catch radius");
            check("R3|1|1|1|7|1|TASK_A".equals(Control.researchConfig()), "Both boosts releases Control.researchConfig()");

            // Disabling gate releases even with no boosts active.
            Control.activityBoosts.reset();
            check(Control.boostGateHolding(), "Resetting boosts re-engages gate");
            AutomationManager.setRequireBoostsForCatchAndClaim(false);
            check(!Control.boostGateHolding() && !AutomationManager.catchLaneHeld(),
                "Turning gate off releases GO Pass gate immediately");
            check("R3|1|1|1|7|1|TASK_A".equals(Control.researchConfig()),
                "Turning gate off releases research config immediately");

            // Bag >= 80% + balls > reserve + missing boosts must keep catching (never deadlock both lanes).
            AutomationManager.setActive(false);
            AutomationManager.setRequireBoostsForCatchAndClaim(true);
            AutomationManager.setPrioritizeCatchEnabled(true);
            AutomationManager.setPlanCycles(1);
            AutomationManager.replaceActivities(List.of(Step.walk("bag-walk", 30, 1, false), activity(Kind.BREAK, 0)));
            AutomationManager.setPresetEnabled(true, null);
            check(!AutomationManager.catchLaneHeld(), "Bag-full walk with missing boosts still allows regular catching");
            // Awaiting POIs times out after 30 s and advances to the next step instead of hanging forever.
            check(AutomationManager.awaitingPresetPois(), "Walk step starts waiting for nearby stops");
            SystemClock.now += AutomationManager.AWAITING_POIS_TIMEOUT_MS;
            AutomationManager.tickPlan(false);
            check(!AutomationManager.awaitingPresetPois() && AutomationManager.currentActivity() == 1,
                "Awaiting nearby stops times out and advances to BREAK");
            check(AutomationManager.activityDashboard().steps.get(0).state == ActivityState.SKIPPED
                && AutomationManager.activityDashboard().steps.get(0).reason.contains("no nearby stops"),
                "Timed-out awaiting stops records skip reason");
            AutomationManager.stop();

            // Verify bag >= 80% with balls > reserve holds SPIN only while CATCH stays open even without boosts,
            // and keeps live ball catalog polling active even when Smart Items is disabled.
            try {
                boolean oldSmartEnabled = Control.inventory.enabled;
                Control.inventory.enabled = false;
                Control.setItemCatalog("1|Poke Ball|200\n2|Great Ball|20\n3|Ultra Ball|50");
                java.lang.reflect.Field bagField = Control.class.getDeclaredField("bagStock");
                bagField.setAccessible(true);
                Object oldBag = bagField.get(null);
                java.lang.reflect.Constructor<?> bagCtor = oldBag.getClass().getDeclaredConstructor(int.class, int.class, long.class);
                bagCtor.setAccessible(true);
                bagField.set(null, bagCtor.newInstance(360, 400, SystemClock.now));
                java.lang.reflect.Field fgField = Control.class.getDeclaredField("foreground");
                java.lang.reflect.Field backendField = Control.class.getDeclaredField("backendReady");
                java.lang.reflect.Field leaseField = Control.class.getDeclaredField("leaseDeadline");
                fgField.setAccessible(true);
                backendField.setAccessible(true);
                leaseField.setAccessible(true);
                boolean oldFg = fgField.getBoolean(null);
                boolean oldBackend = backendField.getBoolean(null);
                long oldLease = leaseField.getLong(null);
                fgField.setBoolean(null, true);
                backendField.setBoolean(null, true);
                Control.renewLease();
                try {
                    AutomationManager.setPlanCycles(1);
                    AutomationManager.replaceActivities(List.of(Step.walk("bag-walk-90", 30, 1, false)));
                    AutomationManager.setPresetEnabled(true, null);
                    check(Control.boostGateHolding(), "Boosts still inactive during bag-full walk");
                    check(AutomationManager.spinLaneHeld() && AutomationManager.prioritizeCatchActive(),
                        "Bag 90% with balls > reserve holds spin lane");
                    Control.engine.walkRoute(new double[][]{{35.69, 139.70}, {35.691, 139.701}, {35.692, 139.702}}, false);
                    java.lang.reflect.Field walkStartedField = AutomationManager.class.getDeclaredField("managerStartedWalk");
                    walkStartedField.setAccessible(true);
                    walkStartedField.setBoolean(null, true);
                    java.lang.reflect.Field awaitingField = AutomationManager.class.getDeclaredField("awaitingPresetPois");
                    awaitingField.setAccessible(true);
                    awaitingField.setBoolean(null, false);
                    MotionEngine.RouteProgress walkProgress = Control.engine.routeProgress();
                    String walkDetail = AutomationManager.liveActivityDetail();
                    check(walkDetail.contains("(bag full)"),
                        "Bag-full walk shows (bag full) next to spun count: " + walkDetail);
                    check(walkDetail.contains("Stop " + Math.min(walkProgress.visited, walkProgress.total) + "/" + walkProgress.total),
                        "Walk detail shows Stop X/Y: " + walkDetail);
                    AutomationManager.DashboardStep walkRow = AutomationManager.activityDashboard().steps.get(0);
                    check(walkRow.current == Math.min(walkProgress.visited, walkProgress.total) && walkRow.target == walkProgress.total,
                        "Walk dashboard row shows current/total stops: " + walkRow.current + "/" + walkRow.target);
                    Control.engine.stop();
                    check(!AutomationManager.catchLaneHeld() && AutomationManager.effectiveAutoAreaCatchRadiusM() == 30,
                        "Bag 90% with missing boosts keeps regular catch lane active (no deadlock)");
                    check(AutomationManager.needsBallCatalog() && Control.itemCatalogMode() == 2,
                        "Active bag-full walk requests live ball catalog even with Smart Items off");
                    // Drop balls to exact reserves (0/0/20) -> spin lane must resume immediately.
                    Control.setItemCatalog("1|Poke Ball|0\n2|Great Ball|0\n3|Ultra Ball|20");
                    check(!AutomationManager.spinLaneHeld() && !AutomationManager.prioritizeCatchActive(),
                        "Reaching ball reserves (0/0/20) releases spin lane");
                    AutomationManager.stop();
                    check(!AutomationManager.needsBallCatalog() && Control.itemCatalogMode() == 0,
                        "Stopping AM releases ball catalog polling demand");
                } finally {
                    fgField.setBoolean(null, oldFg);
                    backendField.setBoolean(null, oldBackend);
                    leaseField.setLong(null, oldLease);
                    bagField.set(null, oldBag);
                    Control.inventory.enabled = oldSmartEnabled;
                    Control.setItemCatalog("1|Poke Ball|0\n2|Great Ball|0\n3|Ultra Ball|0");
                }
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("Unable to set bagStock for bag-full test", e);
            }

            // Repeating Research step with runOnce=false and planCycles=0 must terminate cleanly (no StackOverflowError).
            AutomationManager.setPlanCycles(0);
            AutomationManager.replaceActivities(List.of(Step.create(Kind.RESEARCH)));
            AutomationManager.setPresetEnabled(true, null);
            check(!AutomationManager.active() && AutomationManager.lastResult().contains("instant activities only"),
                "Repeating instant Research step exits cleanly instead of infinite recursion");

            // Frozen Unity thread / faulted native runtime must stop AM before starting another activity.
            check(AutomationManager.nativeRuntimeFreezeReason("", -1) == null, "Unknown native health does not stop AM");
            check(AutomationManager.nativeRuntimeFreezeReason("progressing", 5000) == null, "Progressing runtime continues");
            check(AutomationManager.nativeRuntimeFreezeReason("background", 60000) == null, "Background state does not stop AM");
            check(AutomationManager.nativeRuntimeFreezeReason("no-pulse-progress", 19999) == null, "Short stall waits for 20 s threshold");
            check(AutomationManager.nativeRuntimeFreezeReason("no-pulse-progress", 20000).contains("Unity thread frozen 20s"),
                "20 s no-pulse-progress reports Unity thread frozen");
            check(AutomationManager.nativeRuntimeFreezeReason("faulted", 0).contains("faulted"),
                "Faulted native runtime reports fault immediately");
            try {
                Control.observeNativeHealth("no-pulse-progress", 25000);
                AutomationManager.setPlanCycles(1);
                AutomationManager.replaceActivities(List.of(Step.walk("freeze-walk", 30, 1, false), activity(Kind.GYM, 0)));
                AutomationManager.setPresetEnabled(true, null);
                AutomationManager.tickPlan(false);
                check(!AutomationManager.active() && AutomationManager.endedWithCleanupFailure()
                        && AutomationManager.lastResult().contains("Unity thread frozen 25s"),
                    "Frozen Unity thread stops AM cleanly instead of launching Auto Gym");
            } finally {
                Control.observeNativeHealth("", -1);
            }

            // Non-cleanup-failed Auto Gym error (e.g. UNSET team) must be marked SKIPPED, not COMPLETED.
            AutomationManager.setPlanCycles(1);
            AutomationManager.replaceActivities(List.of(activity(Kind.GYM, 0), activity(Kind.BREAK, 0)));
            AutomationManager.setPresetEnabled(true, null);
            check(AutoGym.running() && AutomationManager.currentActivity() == 0, "Auto Gym started");
            AutoGym.finish("Choose a team before Gym battles", false, true);
            AutomationManager.tickPlan(false);
            AutomationManager.DashboardStep gymRow = AutomationManager.activityDashboard().steps.get(0);
            check(gymRow.state == ActivityState.SKIPPED && gymRow.reason.contains("Choose a team"),
                "Auto Gym error exit marked SKIPPED with reason: " + gymRow.state + " / " + gymRow.reason);
            AutomationManager.stop();
        } finally {
            ResearchSettings.read(new Properties());
            Control.activityBoosts.reset();
            Control.aodBoosts.reset();
            AutomationManager.setActive(false);
            AutomationManager.setPlanCycles(0);
            AutomationManager.replaceActivities(List.of());
            AutomationManager.setRequireBoostsForCatchAndClaim(true);
        }
    }
}
