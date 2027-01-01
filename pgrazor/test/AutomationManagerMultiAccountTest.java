package dev.pgrazor;

import android.os.SystemClock;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

/**
 * Pure-Java host unit tests for {@link AutomationManagerMultiAccount.LifecycleStateMachine}.
 * Run standalone with: javac ... && java dev.pgrazor.AutomationManagerMultiAccountTest
 */
public final class AutomationManagerMultiAccountTest {
    public static void main(String[] args) throws Exception {
        testTimeOnlyTriggerAndUnlimitedCycles();
        testCompletionOnlyTriggerAndSingleCycleReturnHome();
        testBothTriggerWaitsForCompletionAndGrace();
        testBothTriggerPauseDoesNotConsumePlayBudget();
        testTwoCyclesLimit();
        testCooldownWaitAndSkip();
        testStuckLoadingRestartsAndSkips();
        testWatchdogAdvances();
        testCircuitBreakerAndResetOnSuccess();
        testManualStopEndsCleanly();
        testInterruptedAccountHandoff();
        testConfigValidationHelpers();
        testLiveSchedulerInHostFixture();
        System.out.println("AutomationManagerMultiAccountTest: ALL PASSED");
    }

    private static void assertEq(Object expected, Object actual, String msg) {
        if (!expected.equals(actual)) {
            throw new AssertionError(msg + ": expected=<" + expected + "> actual=<" + actual + ">");
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void testLiveSchedulerInHostFixture() throws Exception {
        ControlIdleWalkingTest.flag("foreground", true);
        ControlIdleWalkingTest.flag("desiredEnabled", true);
        Control.connect();
        Control.engine.position(10, 20);
        Control.engine.enabled = true;
        Control.configureQuickSummary(true);
        Control.setQuickSummaryReady(true, "Ready");
        Control.setItemReady(true, "Ready");
        Control.setVgpReady(true, "Ready");
        var pad = Control.class.getDeclaredField("pad");
        pad.setAccessible(true);
        pad.set(null, new Pad(new android.app.Activity()));

        AutomationManagerMultiAccount.setSwitchedOn(true);
        AutomationManagerMultiAccount.setSelectedIds(Arrays.asList("first", "third", "second"));
        AutomationManagerMultiAccount.setSwitchTrigger(AutomationManagerMultiAccount.TRIGGER_COMPLETION);
        AutomationManagerMultiAccount.setRotationCycles(1);
        AutomationManager.load(new Properties());
        var walk = AutomationManagerPlan.Step.walk(2);
        AutomationManager.setActivities(Arrays.asList(walk));
        assertTrue(AutomationManagerMultiAccount.start() == null, "production rotation starts");
        readyAndStartRealVisit();
        for (int attempt = 0; attempt < 2; attempt++) {
            advanceClock(5_000);
            AutomationManager.tickPlan(false);
            Control.leaseMapPoi();
            Control.setMapPoiSnapshot("");
            AutoWalkDynamic.tick(false);
            advanceClock(30_000);
            AutoWalkDynamic.tick(false);
            AutomationManager.tickPlan(false);
        }
        assertTrue(AutomationManager.planOutcome() == AutomationManagerVisit.Outcome.FAILED,
            "no-POI production walk never reports success");
        settledMap();
        AutomationManagerMultiAccount.tick();
        var queue = AutomationManagerMultiAccount.dashboardQueue();
        assertEq(1, queue.slot, "failed visit advances in configured account order");
        assertEq("third", queue.ids.get(queue.slot), "the second configured account is next");
        assertEq(0, AmProfileStatsStore.completed, "a no-work visit earns no credit");
        Control.stopAutomationManager();

        AutomationManager.set(AutomationManagerPreferences.Setting.PLAN_CYCLES, 2);
        var once = AutomationManagerPlan.Step.walk(1).withRunOnce(true);
        var set = AutomationManagerPlan.Step.set(2, Arrays.asList(walk.withCount(1), once));
        AutomationManager.setActivities(Arrays.asList(set, AutomationManagerPlan.Step.walk(1)));
        assertTrue(AutomationManagerMultiAccount.start() == null, "Set rotation starts");
        readyAndStartRealVisit();
        finishOneSpin();
        finishOneSpin();
        AutomationManager.tickPlan(false);
        assertTrue(AutomationManager.currentActivityStatus().contains("Set 2/2"), "second Set pass begins");
        AutoWalkDynamic.suspendManaged();
        AutomationManager.suspendActive();
        Control.setVgpReady(false, "Unavailable");
        advanceClock(1_000);
        AutomationManagerMultiAccount.tick();
        advanceClock(AutomationManagerMultiAccount.READY_MS + 1_000);
        AutomationManagerMultiAccount.tick();
        assertTrue(AccountSwitcher.token != null && !AccountSwitcher.token.isEmpty(), "internal relaunch uses a handoff");
        assertTrue(AutomationManagerMultiAccount.prepareAccountHandoff("third") == null, "wrong profile cannot mint handoff");

        simulateColdProcess();
        AutomationManagerMultiAccount.onProcessLaunch(AccountSwitcher.token);
        assertTrue(AutomationManagerMultiAccount.running(), "scoped token authorizes recovery");
        Control.setVgpReady(true, "Ready");
        readyAndStartRealVisit();
        assertTrue(AutomationManager.currentActivityStatus().contains("Set 2/2"), "the same Set pass resumes");
        assertEq(2, AutomationManager.spunStops(), "visit-wide spins survive the authorized relaunch");
        assertEq(0, AutomationManager.walkSpins(), "current walk counts its own confirmed spins");
        finishOneSpin();
        finishOneSpin();
        assertTrue(!AutomationManager.planCompleted(), "per-visit cycle count exceeds Set exhaustion");
        finishOneSpin();
        assertTrue(AutomationManager.planOutcome() == AutomationManagerVisit.Outcome.COMPLETE,
            "exhausted Set and run-once child do not replay in the second plan cycle");

        simulateColdProcess();
        AutomationManagerMultiAccount.onProcessLaunch(null);
        assertTrue(!AutomationManagerMultiAccount.running() && !AutomationManager.active(),
            "an ordinary cold launch never starts a stored visit");

        AutomationManager.setActivities(Arrays.asList(AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.GYM)));
        assertTrue(AutomationManagerMultiAccount.start() == null, "Gym visit starts after manual Start");
        readyAndStartRealVisit();
        assertTrue(AutoGym.running(), "Gym owns an in-flight activity before interruption");
        Control.suspendForBackground();
        assertTrue(AutomationManager.interruptedActivityReview() && AutomationManager.paused(),
            "background reset cannot replay an in-flight Gym activity");
        ControlIdleWalkingTest.flag("foreground", true);
        Control.engine.enabled = true;
        advanceClock(2_000);
        settledMap();
        AccountProfiles.verifiedProfile = "third";
        assertTrue(AutomationManager.acknowledgeInterruptedActivity() != null, "review requires the original verified profile");
        AccountProfiles.verifiedProfile = "first";
        Control.event("joystick-menu", "0|0");
        assertTrue(AutomationManager.acknowledgeInterruptedActivity() != null, "review requires clear-map evidence");
        settledMap();
        assertTrue(AutomationManager.acknowledgeInterruptedActivity() == null, "verified, cleared Gym can be reviewed");
        assertTrue(AutomationManager.planOutcome() == AutomationManagerVisit.Outcome.FAILED,
            "reviewed unknown work earns no completion");
        Control.stopAutomationManager();

        ControlIdleWalkingTest.flag("mapShownOnce", false);
        ControlIdleWalkingTest.flag("mapShownUnknown", false);
        AccountSwitcher.token = null;
        assertTrue(AutomationManagerMultiAccount.start() == null, "rotation can wait for a stuck-loading profile");
        advanceClock(1_000);
        AutomationManagerMultiAccount.tick();
        advanceClock(AutomationManagerMultiAccount.LOAD_MS + 1_000);
        AutomationManagerMultiAccount.tick();
        assertTrue(AccountSwitcher.token != null && AutomationManagerMultiAccount.running(),
            "stuck-load restart uses the same scoped handoff");
        Control.stopAutomationManager();
    }

    private static void simulateColdProcess() throws Exception {
        Control.stopAutomationManagerVisit();
        for (String name : Arrays.asList("loaded", "launchChecked", "startedHere")) {
            var flag = AutomationManagerMultiAccount.class.getDeclaredField(name);
            flag.setAccessible(true);
            flag.setBoolean(null, false);
        }
    }

    private static void readyAndStartRealVisit() {
        advanceClock(1_000);
        AutomationManagerMultiAccount.tick();
        advanceClock(AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS);
        settledMap();
        AutomationManagerMultiAccount.tick();
        assertTrue(AutomationManager.active(), "verified, settled visit starts");
    }

    private static void finishOneSpin() {
        AutomationManager.tickPlan(false);
        AutomationManager.spinResult(true);
        AutoWalkDynamic.tick(false);
        AutomationManager.tickPlan(false);
    }

    private static void advanceClock(long ms) {
        SystemClock.now += ms;
        Control.renewLease();
    }

    private static void settledMap() {
        Control.event("joystick-menu", SystemClock.now + "|1");
        advanceClock(700);
        Control.event("joystick-menu", SystemClock.now + "|1");
    }

    private static long readyAndStart(AutomationManagerMultiAccount.LifecycleStateMachine sm, long now, String cur) {
        // First tick records mapShownMs and starts settle wait.
        sm.tick(now, cur, true, true, true, 0L, false, false, false);
        assertEq(AutomationManagerMultiAccount.PHASE_WAITING_READY, sm.phase, "settling");
        // Advance past POST_SWITCH_SETTLE_MS.
        now += AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS;
        sm.tick(now, cur, true, true, true, 0L, false, false, false);
        assertEq(AutomationManagerMultiAccount.PHASE_RUNNING, sm.phase, "running");
        return now;
    }

    private static void testTimeOnlyTriggerAndUnlimitedCycles() {
        List<String> order = Arrays.asList("a1", "a2", "a3");
        long t = 0L;
        var sm = new AutomationManagerMultiAccount.LifecycleStateMachine(
            order, "a1", AutomationManagerMultiAccount.TRIGGER_TIME,
            60_000L, 0, AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L, 3, t);

        // Cycle 1: a1 -> a2 -> a3 -> wraps back to a1 (Cycle 2)
        t = readyAndStart(sm, t, "a1");
        // Before 60s: stays running
        t += 30_000L;
        sm.tick(t, "a1", true, true, true, 0L, false, true, false);
        assertEq(AutomationManagerMultiAccount.PHASE_RUNNING, sm.phase, "TIME_ONLY ignores early completion");
        // At 60s: switches to a2
        t += 30_000L;
        sm.tick(t, "a1", true, true, true, 0L, false, false, false);
        assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, sm.phase, "a1 switched at 60s");
        assertEq(1, sm.index, "index moved to a2");

        // Switch to a2 and finish
        t += 1000L;
        sm.tick(t, "a2", true, true, true, 0L, false, false, false);
        t = readyAndStart(sm, t, "a2");
        t += 60_000L;
        sm.tick(t, "a2", true, true, true, 0L, false, false, false);
        assertEq(2, sm.index, "index moved to a3");

        // Switch to a3 and finish -> wraps cyclically to cycle 2, index 0 (a1)
        t += 1000L;
        sm.tick(t, "a3", true, true, true, 0L, false, false, false);
        t = readyAndStart(sm, t, "a3");
        t += 60_000L;
        sm.tick(t, "a3", true, true, true, 0L, false, false, false);
        assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, sm.phase, "unlimited loops back to switching");
        assertEq(0, sm.index, "wrapped to index 0");
        assertEq(2, sm.rotationCycle, "incremented to cycle 2");
    }

    private static void testCompletionOnlyTriggerAndSingleCycleReturnHome() {
        List<String> order = Arrays.asList("a1", "a2");
        long t = 0L;
        var sm = new AutomationManagerMultiAccount.LifecycleStateMachine(
            order, "a1", AutomationManagerMultiAccount.TRIGGER_COMPLETION,
            60_000L, 1, AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L, 3, t);

        t = readyAndStart(sm, t, "a1");
        // Even after 2 hours, stays running until activityDone=true.
        t += 2 * 3600_000L;
        sm.tick(t, "a1", true, true, true, 0L, false, false, false);
        assertEq(AutomationManagerMultiAccount.PHASE_RUNNING, sm.phase, "COMPLETION_ONLY waits for completion");
        sm.tick(t + 1000L, "a1", true, true, true, 0L, false, true, false);
        assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, sm.phase, "switches when activity done");
        assertEq(1, sm.index, "moved to a2");

        t += 2000L;
        sm.tick(t, "a2", true, true, true, 0L, false, false, false);
        t = readyAndStart(sm, t, "a2");
        t += 10_000L;
        sm.tick(t, "a2", true, true, true, 0L, false, true, false);
        assertEq(AutomationManagerMultiAccount.PHASE_RETURNING, sm.phase, "single cycle returns home");
        sm.tick(t + 1000L, "a1", true, true, true, 0L, false, false, false);
        assertEq(AutomationManagerMultiAccount.PHASE_IDLE, sm.phase, "complete after reaching home");
        assertTrue(sm.log.contains(AutomationManagerMultiAccount.EV_COMPLETE), "EV_COMPLETE logged");
    }

    private static void testBothTriggerWaitsForCompletionAndGrace() {
        List<String> order = Arrays.asList("a1", "a2");
        long t = 0L;
        var sm = new AutomationManagerMultiAccount.LifecycleStateMachine(
            order, "a1", AutomationManagerMultiAccount.TRIGGER_BOTH,
            60_000L, 0, AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L, 3, t);

        // Case 1: time reached, waits for completion, then switches immediately when done.
        t = readyAndStart(sm, t, "a1");
        t += 60_000L;
        sm.tick(t, "a1", true, true, true, 0L, false, false, false);
        assertTrue(sm.playTimeReached, "playTimeReached latched");
        assertEq(AutomationManagerMultiAccount.PHASE_RUNNING, sm.phase, "BOTH waits for activity completion");
        t += 5_000L;
        sm.tick(t, "a1", true, true, true, 0L, false, true, false);
        assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, sm.phase, "BOTH switches on completion after time");

        // Case 2: time reached, activity never finishes -> grace window expires and forces switch.
        t += 1000L;
        sm.tick(t, "a2", true, true, true, 0L, false, false, false);
        t = readyAndStart(sm, t, "a2");
        t += 60_000L;
        sm.tick(t, "a2", true, true, true, 0L, false, false, false);
        assertEq(AutomationManagerMultiAccount.PHASE_RUNNING, sm.phase, "waiting during grace window");
        t += AutomationManagerMultiAccount.TIMED_ACTIVITY_GRACE_MS;
        sm.tick(t, "a2", true, true, true, 0L, false, false, false);
        assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, sm.phase, "switches after grace window");
    }

    private static void testBothTriggerPauseDoesNotConsumePlayBudget() {
        List<String> order = Arrays.asList("a1", "a2");
        long t = 0L;
        var sm = new AutomationManagerMultiAccount.LifecycleStateMachine(
            order, "a1", AutomationManagerMultiAccount.TRIGGER_TIME,
            60_000L, 0, AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L, 3, t);

        t = readyAndStart(sm, t, "a1");
        t += 30_000L;
        sm.tick(t, "a1", true, true, true, 0L, false, false, false);
        assertEq(30_000L, sm.activePlayMs, "30s active");
        // Paused for 2 minutes -> budget unchanged.
        t += 120_000L;
        sm.tick(t, "a1", true, true, true, 0L, true, false, false);
        assertEq(30_000L, sm.activePlayMs, "pause does not consume play budget");
        assertEq(AutomationManagerMultiAccount.PHASE_RUNNING, sm.phase, "still running after pause");
        // Resume for final 30s -> triggers switch.
        t += 30_000L;
        sm.tick(t, "a1", true, true, true, 0L, false, false, false);
        assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, sm.phase, "switches after remaining active time");
    }

    private static void testTwoCyclesLimit() {
        List<String> order = Arrays.asList("a1", "a2");
        long t = 0L;
        var sm = new AutomationManagerMultiAccount.LifecycleStateMachine(
            order, "a1", AutomationManagerMultiAccount.TRIGGER_COMPLETION,
            0L, 2, AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L, 3, t);

        // Cycle 1: a1, a2
        for (int c = 1; c <= 2; c++) {
            for (int i = 0; i < 2; i++) {
                String cur = order.get(i);
                if (AutomationManagerMultiAccount.PHASE_SWITCHING.equals(sm.phase)) {
                    sm.tick(t, cur, true, true, true, 0L, false, false, false);
                }
                t = readyAndStart(sm, t, cur);
                t += 1000L;
                sm.tick(t, cur, true, true, true, 0L, false, true, false);
            }
        }
        assertEq(2, sm.rotationCycle, "finished 2 cycles");
        assertEq(AutomationManagerMultiAccount.PHASE_RETURNING, sm.phase, "returns home after 2 cycles");
        sm.tick(t + 1000L, "a1", true, true, true, 0L, false, false, false);
        assertEq(AutomationManagerMultiAccount.PHASE_IDLE, sm.phase, "idle after returning home");
    }

    private static void testCooldownWaitAndSkip() {
        List<String> order = Arrays.asList("a1", "a2");
        long t = 0L;
        var waitSm = new AutomationManagerMultiAccount.LifecycleStateMachine(
            order, "a1", AutomationManagerMultiAccount.TRIGGER_COMPLETION,
            0L, 0, AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L, 3, t);
        waitSm.tick(t, "a1", true, true, true, 0L, false, false, false);
        t += AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS;
        waitSm.tick(t, "a1", true, true, true, 30_000L, false, false, false);
        assertEq(AutomationManagerMultiAccount.PHASE_WAITING_READY, waitSm.phase, "COOLDOWN_WAIT holds");
        assertTrue(waitSm.log.contains(AutomationManagerMultiAccount.EV_COOLDOWN_WAIT + " 0"), "logged wait");

        t = 0L;
        var skipSm = new AutomationManagerMultiAccount.LifecycleStateMachine(
            order, "a1", AutomationManagerMultiAccount.TRIGGER_COMPLETION,
            0L, 0, AutomationManagerMultiAccount.COOLDOWN_SKIP, 0L, 3, t);
        skipSm.tick(t, "a1", true, true, true, 0L, false, false, false);
        t += AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS;
        skipSm.tick(t, "a1", true, true, true, 30_000L, false, false, false);
        assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, skipSm.phase, "COOLDOWN_SKIP advances");
        assertEq(1, skipSm.index, "moved to a2");
        assertTrue(skipSm.log.contains(AutomationManagerMultiAccount.EV_COOLDOWN_SKIP + " 0"), "logged skip");
    }

    private static void testStuckLoadingRestartsAndSkips() {
        List<String> order = Arrays.asList("a1", "a2");
        long t = 0L;
        var sm = new AutomationManagerMultiAccount.LifecycleStateMachine(
            order, "a1", AutomationManagerMultiAccount.TRIGGER_COMPLETION,
            0L, 0, AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L, 3, t);
        t += AutomationManagerMultiAccount.LOAD_MS + 1L;
        sm.tick(t, "a1", true, true, false, 0L, false, false, false);
        assertEq(1, sm.restarts, "first restart");
        t += AutomationManagerMultiAccount.LOAD_MS + 1L;
        sm.tick(t, "a1", true, true, false, 0L, false, false, false);
        assertEq(2, sm.restarts, "second restart");
        t += AutomationManagerMultiAccount.LOAD_MS + 1L;
        sm.tick(t, "a1", true, true, false, 0L, false, false, false);
        assertEq(1, sm.index, "skips to a2 after MAX_RESTARTS");
        assertEq(1, sm.consecutiveFailures, "counted failure");
    }

    private static void testWatchdogAdvances() {
        assertEq("Auto-Raid", AutomationManagerMultiAccount.watchdogHoldReason("Auto-Raid", true), "active battle holds even with map evidence");
        assertEq("open encounter", AutomationManagerMultiAccount.watchdogHoldReason("open encounter", true), "catch holds even with map evidence");
        assertEq("raid review", AutomationManagerMultiAccount.watchdogHoldReason("raid review", true), "unresolved raid requires review");
        assertEq("a clear game map", AutomationManagerMultiAccount.watchdogHoldReason("", false), "no terminal handoff without fresh map evidence");
        assertEq("", AutomationManagerMultiAccount.watchdogHoldReason("", true), "cleared handoff");
        List<String> order = Arrays.asList("a1", "a2");
        long t = 0L;
        var sm = new AutomationManagerMultiAccount.LifecycleStateMachine(
            order, "a1", AutomationManagerMultiAccount.TRIGGER_COMPLETION,
            0L, 0, AutomationManagerMultiAccount.COOLDOWN_WAIT, 60_000L, 3, t);
        t = readyAndStart(sm, t, "a1");
        t += 60_001L;
        sm.tick(t, "a1", true, true, true, 0L, false, false, false);
        assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, sm.phase, "watchdog forces switch");
        assertTrue(sm.log.contains(AutomationManagerMultiAccount.EV_WATCHDOG + " 0"), "watchdog event logged");
    }

    private static void testCircuitBreakerAndResetOnSuccess() {
        List<String> order = Arrays.asList("a1", "a2", "a3");
        long t = 0L;
        var sm = new AutomationManagerMultiAccount.LifecycleStateMachine(
            order, "a1", AutomationManagerMultiAccount.TRIGGER_COMPLETION,
            0L, 0, AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L, 2, t);
        t = readyAndStart(sm, t, "a1");
        sm.tick(t + 1000L, "a1", true, true, true, 0L, false, false, true);
        assertEq(1, sm.consecutiveFailures, "1st failure");
        assertEq(1, sm.index, "advanced to a2");

        // Success resets streak.
        t += 2000L;
        sm.tick(t, "a2", true, true, true, 0L, false, false, false);
        t = readyAndStart(sm, t, "a2");
        sm.tick(t + 1000L, "a2", true, true, true, 0L, false, true, false);
        assertEq(0, sm.consecutiveFailures, "streak reset on success");

        // Two consecutive failures trip breaker.
        t += 2000L;
        sm.tick(t, "a3", true, true, true, 0L, false, false, false);
        t = readyAndStart(sm, t, "a3");
        sm.tick(t + 1000L, "a3", true, true, true, 0L, false, false, true);
        assertEq(1, sm.consecutiveFailures, "1st failure after reset");
        t += 2000L;
        sm.tick(t, "a1", true, true, true, 0L, false, false, false);
        t = readyAndStart(sm, t, "a1");
        sm.tick(t + 1000L, "a1", true, true, true, 0L, false, false, true);
        assertEq(AutomationManagerMultiAccount.PHASE_IDLE, sm.phase, "circuit breaker stops rotation");
        assertTrue(sm.log.contains(AutomationManagerMultiAccount.EV_CIRCUIT_BREAKER), "EV_CIRCUIT_BREAKER logged");
    }

    private static void testManualStopEndsCleanly() {
        List<String> order = Arrays.asList("a1", "a2");
        var sm = new AutomationManagerMultiAccount.LifecycleStateMachine(
            order, "a1", AutomationManagerMultiAccount.TRIGGER_BOTH,
            60_000L, 0, AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L, 3, 0L);
        sm.stop();
        assertEq(AutomationManagerMultiAccount.PHASE_IDLE, sm.phase, "stop enters idle");
        assertTrue(sm.log.contains(AutomationManagerMultiAccount.EV_STOP), "EV_STOP logged");
    }

    private static void testInterruptedAccountHandoff() {
        long acceptedAt = 1_000L;
        long reopenedAt = acceptedAt + 70_000L;
        assertTrue(AutomationManagerMultiAccount.canRecoverAccountHandoff("a2", "a2", "a2",
                acceptedAt, reopenedAt, 4, 4), "the authorized target can recover its interrupted launch");
        assertTrue(!AutomationManagerMultiAccount.canRecoverAccountHandoff("a1", "a2", "a2",
                acceptedAt, reopenedAt, 4, 4), "a different startup profile cannot recover");
        assertTrue(!AutomationManagerMultiAccount.canRecoverAccountHandoff("a2", "a2", "",
                -1L, reopenedAt, -1, 4), "an ordinary launch with no checkpoint cannot recover");
        assertTrue(!AutomationManagerMultiAccount.canRecoverAccountHandoff("a2", "", "a2",
                acceptedAt, reopenedAt, 4, 4), "a visit that already began has no handoff destination");
        assertTrue(!AutomationManagerMultiAccount.canRecoverAccountHandoff("a2", "a2", "a2",
                acceptedAt, acceptedAt + AutomationManagerMultiAccount.READY_MS, 4, 4), "expired checkpoints are refused");
        assertTrue(!AutomationManagerMultiAccount.canRecoverAccountHandoff("a2", "a2", "a2",
                acceptedAt, reopenedAt, 4, 5), "a reboot invalidates the checkpoint");
    }

    private static void testConfigValidationHelpers() {
        assertEq(AutomationManagerMultiAccount.TRIGGER_BOTH, AutomationManagerMultiAccount.validTrigger(99), "invalid trigger defaults to BOTH");
        assertEq(0, AutomationManagerMultiAccount.validCycles(-5), "negative cycles clamp to 0 unlimited");
        assertEq(AutomationManagerMultiAccount.MAX_ROTATION_CYCLES, AutomationManagerMultiAccount.validCycles(9999), "max cycles clamped");
        assertEq(1, AutomationManagerMultiAccount.validPlayMinutes(0), "min play minutes clamped to 1");
        assertEq(AutomationManagerMultiAccount.MAX_PLAY_MINUTES, AutomationManagerMultiAccount.validPlayMinutes(5000), "max play minutes clamped");
    }
}
