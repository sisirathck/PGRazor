package dev.pgrazor;

import android.app.Activity;
import android.app.Application;
import android.content.SharedPreferences;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

/** Host unit tests for AutomationManagerMultiAccount lifecycle state machine and logging. */
public final class AutomationManagerMultiAccountTest {
    private static void assertEq(Object expected, Object actual, String msg) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(msg + ": expected=" + expected + " actual=" + actual);
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void testHappyPathReturnsToFirst() {
        List<String> order = Arrays.asList("acct-A", "acct-B", "acct-C");
        // Start from acct-B: must switch to first selected (acct-A) first!
        AutomationManagerMultiAccount.LifecycleStateMachine sm =
            new AutomationManagerMultiAccount.LifecycleStateMachine(order, "acct-B",
                AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L);

        assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, sm.phase, "starts by switching to first selected");
        assertEq("acct-A", sm.targetId(), "first target is acct-A");

        // Switch to acct-A succeeds
        sm.onTick(1000L, "acct-B", true, true, true, 0L, false, "", false);
        assertTrue(sm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_SAVE_DRAIN)), "logs save/drain");
        assertTrue(sm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_SWITCH_ATTEMPT)), "logs switch attempt");
        sm.onTick(2000L, "acct-A", true, true, true, 0L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_WAITING_READY, sm.phase, "waits ready on A");
        // Settle buffer: must NOT start plan immediately after mapShown()
        sm.onTick(3000L, "acct-A", true, true, true, 0L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_WAITING_READY, sm.phase, "records mapShown and begins settle");
        sm.onTick(3000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS - 1L, "acct-A", true, true, true, 0L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_WAITING_READY, sm.phase, "still settling before 8s");
        // Start plan on A once settled
        long settledA = 3000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS;
        sm.onTick(settledA, "acct-A", true, true, true, 0L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_RUNNING, sm.phase, "running on A");
        // Finish plan on A
        sm.onTick(settledA + 1000L, "acct-A", true, true, true, 0L, false, "Plan complete", false);
        assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, sm.phase, "advances to B");
        assertEq("acct-B", sm.targetId(), "second target is acct-B");

        // Complete B (with settle)
        long tB = settledA + 2000L;
        sm.onTick(tB, "acct-B", true, true, true, 0L, false, "", false);
        sm.onTick(tB + 1000L, "acct-B", true, true, true, 0L, false, "", false);
        sm.onTick(tB + 1000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS, "acct-B", true, true, true, 0L, false, "", false);
        sm.onTick(tB + 2000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS, "acct-B", true, true, true, 0L, false, "Plan complete", false);
        assertEq("acct-C", sm.targetId(), "third target is acct-C");

        // Complete C -> must return to acct-A
        long tC = tB + 3000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS;
        sm.onTick(tC, "acct-C", true, true, true, 0L, false, "", false);
        sm.onTick(tC + 1000L, "acct-C", true, true, true, 0L, false, "", false);
        sm.onTick(tC + 1000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS, "acct-C", true, true, true, 0L, false, "", false);
        sm.onTick(tC + 2000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS, "acct-C", true, true, true, 0L, false, "Plan complete", false);
        assertEq(AutomationManagerMultiAccount.PHASE_RETURNING, sm.phase, "returns to first profile");
        assertEq("acct-A", sm.targetId(), "return target is acct-A");
        assertTrue(sm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_RETURN_TO_FIRST)), "logs return-to-first");

        // Arrive back at acct-A
        sm.onTick(tC + 3000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS, "acct-A", true, true, true, 0L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_IDLE, sm.phase, "finishes idle on acct-A");
        assertEq(3, sm.results.size(), "recorded 3 account results");
        assertTrue(sm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_COMPLETE)), "logs completion");
    }

    private static void testSwitchFailureAndTimeoutSkipAndReturn() {
        List<String> order = Arrays.asList("acct-A", "acct-B", "acct-C");
        AutomationManagerMultiAccount.LifecycleStateMachine sm =
            new AutomationManagerMultiAccount.LifecycleStateMachine(order, "acct-A",
                AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L);

        // Run A (with settle)
        sm.onTick(1000L, "acct-A", true, true, true, 0L, false, "", false);
        sm.onTick(1000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS, "acct-A", true, true, true, 0L, false, "", false);
        sm.onTick(2000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS, "acct-A", true, true, true, 0L, false, "ok", false);
        assertEq("acct-B", sm.targetId(), "target B");

        // Switch failure on B skips B and moves to C
        long tFail = 3000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS;
        sm.onSwitchFailed(tFail, "refused");
        assertEq("acct-C", sm.targetId(), "skipped B, now targeting C");
        assertTrue(sm.results.get(1).contains("skipped"), "B recorded as skipped");

        // Switch timeout on C skips C and returns to A
        sm.onTick(tFail + AutomationManagerMultiAccount.SWITCH_MS + 1L, "acct-A", true, true, true, 0L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_IDLE, sm.phase, "already on A so finishes immediately");
        assertTrue(sm.results.get(2).contains("switch timeout"), "C recorded switch timeout");
        assertTrue(sm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_SWITCH_TIMEOUT)), "logs switch timeout");
        assertTrue(sm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_SKIP)), "logs skip");
    }

    private static void testCooldownWaitVsSkip() {
        List<String> order = Arrays.asList("acct-A", "acct-B");

        // Wait mode stays on waiting_ready while cooldown > 0 (after settle)
        AutomationManagerMultiAccount.LifecycleStateMachine waitSm =
            new AutomationManagerMultiAccount.LifecycleStateMachine(order, "acct-A",
                AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L);
        waitSm.onTick(1000L, "acct-A", true, true, true, 60_000L, false, "", false);
        waitSm.onTick(1000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS, "acct-A", true, true, true, 60_000L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_WAITING_READY, waitSm.phase, "waits during cooldown");
        assertTrue(waitSm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_COOLDOWN_WAIT)), "logs cooldown wait");
        waitSm.onTick(2000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS, "acct-A", true, true, true, 0L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_RUNNING, waitSm.phase, "starts once cooldown clears");

        // Skip mode skips account immediately on cooldown (after settle)
        AutomationManagerMultiAccount.LifecycleStateMachine skipSm =
            new AutomationManagerMultiAccount.LifecycleStateMachine(order, "acct-A",
                AutomationManagerMultiAccount.COOLDOWN_SKIP, 0L);
        skipSm.onTick(1000L, "acct-A", true, true, true, 60_000L, false, "", false);
        skipSm.onTick(1000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS, "acct-A", true, true, true, 60_000L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, skipSm.phase, "skips A to B on cooldown");
        assertEq("acct-B", skipSm.targetId(), "moves to B");
        assertTrue(skipSm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_COOLDOWN_SKIP)), "logs cooldown skip");
    }

    private static void testStuckLoadingAndReadyTimeout() {
        List<String> order = Arrays.asList("acct-A", "acct-B");
        AutomationManagerMultiAccount.LifecycleStateMachine sm =
            new AutomationManagerMultiAccount.LifecycleStateMachine(order, "acct-A",
                AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L);

        // Two restarts allowed, third stuck load skips A
        sm.onTick(AutomationManagerMultiAccount.LOAD_MS + 1L, "acct-A", true, true, false, 0L, false, "", false);
        assertEq(1, sm.restarts, "first restart");
        sm.onTick(2L * AutomationManagerMultiAccount.LOAD_MS + 2L, "acct-A", true, true, false, 0L, false, "", false);
        assertEq(2, sm.restarts, "second restart");
        sm.onTick(3L * AutomationManagerMultiAccount.LOAD_MS + 3L, "acct-A", true, true, false, 0L, false, "", false);
        assertEq("acct-B", sm.targetId(), "skips A after max restarts");
        assertTrue(sm.results.get(0).contains("stuck loading"), "records stuck loading");

        // Ready timeout on B returns to A
        sm.onTick(3L * AutomationManagerMultiAccount.LOAD_MS + 4L, "acct-B", false, false, false, 0L, false, "", false);
        sm.onTick(3L * AutomationManagerMultiAccount.LOAD_MS + 4L + AutomationManagerMultiAccount.READY_MS + 1L,
            "acct-B", false, false, false, 0L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_RETURNING, sm.phase, "returns to A after ready timeout");
        assertTrue(sm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_READY_TIMEOUT)), "logs ready timeout");

        // Return failure logs FATAL and stops cleanly
        sm.onSwitchFailed(999_999L, "return refused");
        assertEq(AutomationManagerMultiAccount.PHASE_IDLE, sm.phase, "stops on fatal return failure");
        assertTrue(sm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_FATAL)), "logs fatal return failure");
    }

    private static void testCleanupFailureAndRestartInterruption() {
        List<String> order = Arrays.asList("acct-A", "acct-B");
        AutomationManagerMultiAccount.LifecycleStateMachine sm =
            new AutomationManagerMultiAccount.LifecycleStateMachine(order, "acct-A",
                AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L);

        sm.onTick(1000L, "acct-A", true, true, true, 0L, false, "", false);
        long sA = 1000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS;
        sm.onTick(sA, "acct-A", true, true, true, 0L, false, "", false);
        // 2-tier cleanup recovery: first failure retries briefly before aborting
        sm.onTick(sA + 1000L, "acct-A", true, true, true, 0L, false, "cleanup timeout", true);
        assertEq(AutomationManagerMultiAccount.PHASE_RUNNING, sm.phase, "stays in RUNNING during tier-1 cleanup retry");
        assertTrue(sm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_CLEANUP_RETRY)), "logs cleanup retry");
        sm.onTick(sA + 1000L + AutomationManagerMultiAccount.CLEANUP_RETRY_MS, "acct-A", true, true, true, 0L, false, "cleanup timeout", true);
        assertEq("acct-B", sm.targetId(), "advances after cleanup retry exhausted");
        assertTrue(sm.results.get(0).contains("failed"), "marks A failed");

        // Simulate process restart while running on B (startedHere reset to false)
        long tB = sA + 2000L + AutomationManagerMultiAccount.CLEANUP_RETRY_MS;
        sm.onTick(tB, "acct-B", true, true, true, 0L, false, "", false);
        sm.onTick(tB + 1000L, "acct-B", true, true, true, 0L, false, "", false);
        sm.onTick(tB + 1000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS, "acct-B", true, true, true, 0L, false, "", false);
        sm.startedHere = false;
        sm.onTick(tB + 2000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS, "acct-B", true, true, true, 0L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_RETURNING, sm.phase, "returns home after interrupted run");
        assertTrue(sm.results.get(1).contains("interrupted"), "marks B interrupted");
    }

    private static void testCircuitBreakerWatchdogRotationAndSniperGuard() {
        List<String> order = Arrays.asList("acct-A", "acct-B", "acct-C", "acct-D");
        // Circuit breaker trips on 3 consecutive switch failures
        AutomationManagerMultiAccount.LifecycleStateMachine cb =
            new AutomationManagerMultiAccount.LifecycleStateMachine(order, "acct-A",
                AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L, 3, 60 * 60_000L, 1);
        cb.onSwitchFailed(1000L, "net1");
        cb.onSwitchFailed(2000L, "net2");
        assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, cb.phase, "still switching after 2 failures");
        cb.onSwitchFailed(3000L, "net3");
        assertEq(AutomationManagerMultiAccount.PHASE_IDLE, cb.phase, "circuit breaker stops run after 3 failures");
        assertTrue(cb.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_CIRCUIT_BREAKER)), "logs circuit breaker");

        // Pre-switch sniper return guard waits before switching
        AutomationManagerMultiAccount.LifecycleStateMachine sg =
            new AutomationManagerMultiAccount.LifecycleStateMachine(Arrays.asList("acct-A", "acct-B"), "acct-B",
                AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L);
        sg.onTick(1000L, "acct-B", true, true, true, 0L, false, "", false, true);
        assertTrue(sg.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_SNIPER_RETURN_WAIT)), "waits for sniper return");
        assertTrue(sg.log.stream().noneMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_SWITCH_ATTEMPT)), "does not switch while sniper return pending");

        // Per-account watchdog advances to next account
        AutomationManagerMultiAccount.LifecycleStateMachine wd =
            new AutomationManagerMultiAccount.LifecycleStateMachine(Arrays.asList("acct-A", "acct-B"), "acct-A",
                AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L, 3, 10_000L, 1);
        wd.onTick(1000L, "acct-A", true, true, true, 0L, false, "", false);
        wd.onTick(1000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS, "acct-A", true, true, true, 0L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_RUNNING, wd.phase, "running A");
        wd.onTick(1000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS + 10_001L, "acct-A", true, true, true, 0L, true, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, wd.phase, "watchdog advances to B");
        assertEq("acct-B", wd.targetId(), "target B after watchdog");
        assertTrue(wd.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_WATCHDOG)), "logs watchdog");

        // Continuous rotation (rotationCyclesTarget == 0) loops back to cycle 2 instead of completing
        AutomationManagerMultiAccount.LifecycleStateMachine rot =
            new AutomationManagerMultiAccount.LifecycleStateMachine(Arrays.asList("acct-A", "acct-B"), "acct-A",
                AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L, 3, 60_000L, 0);
        rot.onTick(1000L, "acct-A", true, true, true, 0L, false, "", false);
        long t = 1000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS;
        rot.onTick(t, "acct-A", true, true, true, 0L, false, "", false);
        rot.onTick(t + 1000L, "acct-A", true, true, true, 0L, false, "ok", false);
        t += 2000L;
        rot.onTick(t, "acct-B", true, true, true, 0L, false, "", false);
        rot.onTick(t + 1000L, "acct-B", true, true, true, 0L, false, "", false);
        t += 1000L + AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS;
        rot.onTick(t, "acct-B", true, true, true, 0L, false, "", false);
        rot.onTick(t + 1000L, "acct-B", true, true, true, 0L, false, "ok", false);
        assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, rot.phase, "continuous mode loops back to switching");
        assertEq(2, rot.rotationCycle, "advanced to rotation cycle 2");
        assertEq("acct-A", rot.targetId(), "restarts at first account");
        assertTrue(rot.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_CYCLE_DONE)), "logs cycle done");
    }

    private static void setRuntimeFlag(String field, boolean value) throws ReflectiveOperationException {
        Field flag = AutomationManagerMultiAccount.class.getDeclaredField(field);
        flag.setAccessible(true);
        flag.setBoolean(null, value);
    }

    private static SharedPreferences loadRunningAccount(long elapsedMs) throws ReflectiveOperationException {
        SharedPreferences saved = new SharedPreferences();
        AccountSwitcher.runPrefs = saved;
        saved.edit().putBoolean("running", true)
            .putString("phase", AutomationManagerMultiAccount.PHASE_RUNNING)
            .putString("homeId", AccountSwitcher.current())
            .putString("order", AccountSwitcher.current() + ",acct-next")
            .putInt("playMinutesPerAccountRun", 45)
            .putLong("savedPlayElapsed", elapsedMs)
            .commit();
        reloadRun();
        return saved;
    }

    private static void readyHost() {
        AccountSwitcher.ready = true;
        Control.attach(new Activity());
        Control.connect();
        Control.engine.enabled = true;
        Control.configureQuickSummary(true);
        Control.setQuickSummaryReady(true, "Ready");
        Control.setItemReady(true, "Ready");
        assertTrue(Control.automationReady(), "host can run automation");
    }

    private static void settleMap() {
        AutomationManagerMultiAccount.tick();
        SystemClock.now += AutomationManagerMultiAccount.POST_SWITCH_SETTLE_MS;
        Control.renewLease();
        AutomationManagerMultiAccount.tick();
    }

    private static void testSnapshotOrderAndLegacyResults() throws Exception {
        SharedPreferences saved = new SharedPreferences();
        AccountSwitcher.runPrefs = saved;
        saved.edit().putBoolean("running", true)
            .putString("phase", AutomationManagerMultiAccount.PHASE_RUNNING)
            .putString("order", "acct-Z,acct-B,acct-A")
            .putString("selectedIds", "acct-A,acct-B,acct-Z")
            .putInt("rotationCycle", 2)
            .putInt("index", 1)
            .putString("results", "Z: skipped (cooldown)\nB: Plan complete · 3 cycles\n"
                + "A: failed: cleanup error\nZ: " + AutomationManager.PLAY_TIME_COMPLETE)
            .commit();
        reloadRun();
        try {
            List<AodSessionSnapshots.RotationRow> rows = AutomationManagerMultiAccount.snapshotRows("acct-B");
            assertEq(3, rows.size(), "all frozen slots are shown without stats");
            assertEq("acct-Z", rows.get(0).entry.accountId, "first frozen slot");
            assertEq("acct-B", rows.get(1).entry.accountId, "second frozen slot");
            assertEq("acct-A", rows.get(2).entry.accountId, "third frozen slot");
            assertEq(1, rows.get(0).completedTurns, "skipped pass contributes nothing");
            assertEq("Completed", rows.get(0).status, "timed pass completed");
            assertEq(1, rows.get(1).completedTurns, "internal plan cycles count as one turn");
            assertEq("Running", rows.get(1).status, "current turn remains in progress");
            assertTrue(rows.get(1).current, "signed-in account stays marked in its slot");
            assertEq(0, rows.get(2).completedTurns, "failed pass contributes nothing");
            assertEq("Upcoming", rows.get(2).status, "next pass is visible");
            assertTrue(!rows.get(2).hasSnapshot, "upcoming slot does not invent statistics");
        } finally {
            AccountSwitcher.runPrefs = null;
            reloadRun();
        }
    }

    private static void testGymGoalDoesNotInterruptWalk() {
        readyHost();
        Control.engine.position(0, 0);
        double[][] stops = {{0.001, 0}, {0.002, 0}};
        Properties gymOptions = new Properties();
        gymOptions.setProperty("autoGymMaintainFiveDefenders", "true");
        AutomationManager.replaceActivities(List.of(
            AutomationManagerPlan.Step.walk("before-gym", 2, 1, false),
            AutomationManagerPlan.Step.presetStep("maintain-defenders", AutomationManagerPlan.Kind.GYM, 1, false, gymOptions)));
        try {
            AutomationManager.setPresetEnabled(true, stops);
            assertTrue(Control.engine.walking, "the plan starts its normal Auto-walk route");
            long generation = Control.engine.routeGeneration();
            double[] waypoint = Control.currentRouteTarget();
            AutomationManager.tickPlan(false);
            assertEq(0, AutomationManager.currentActivity(), "Gym goal does not take over Auto-walk");
            assertTrue(!AutoGym.running() && Control.engine.walking && Control.engine.routeGeneration() == generation
                && Arrays.equals(waypoint, Control.currentRouteTarget()), "Auto-walk keeps its original route and waypoint");

            AutomationManager.recordSpin();
            AutomationManager.recordSpin();
            AutomationManager.tickPlan(false);
            assertEq(1, AutomationManager.currentActivity(), "the plan reaches Gym after Auto-walk completes");
            AutomationManager.tickPlan(false); // Resolve the team check before starting Gym.
            assertTrue(AutoGym.running() && AutoGym.startedWith.maintainFiveDefenders && !AutoGym.startedWith.walk,
                "the Gym step keeps the defender goal and defaults to teleport");
        } finally {
            AutomationManager.stop();
            AutoGym.reset();
            AutomationManager.replaceActivities(List.of());
            AccountSwitcher.ready = false;
        }
    }

    private static void testInterruptedWalkProgress() throws Exception {
        readyHost();
        Field bag = Control.class.getDeclaredField("bagStock");
        bag.setAccessible(true);
        Object initialBag = bag.get(null);
        double[][] stops = {{0.0001, 0}, {0.0002, 0}, {0.0003, 0}, {0.0004, 0}, {0.0005, 0}};
        AutomationManagerPlan.Step walk = new AutomationManagerPlan.Step("resume-walk",
            AutomationManagerPlan.Kind.WALK, 0, 5, 2, -1, 0, 30, -1, -1, -1, 0);
        Properties plan = new Properties();
        AutomationManagerPlan.write(plan, List.of(
            AutomationManagerPlan.Step.presetStep("before-walk", AutomationManagerPlan.Kind.BREAK, 5, false, null),
            walk));
        try {
            AutomationManager.replaceActivities(List.of(walk));
            AutomationManager.setPrioritizeCatchEnabled(true);
            Control.engine.position(0, 0);
            AutomationManager.setPresetEnabled(true, stops);
            AutomationManager.recordSpin();
            AutomationManager.recordSpin();
            assertTrue(AutomationManager.liveAction().contains("2/5 spun"), "starts with two real spins");
            bag.set(null, new Control.BagStock(390, 400, SystemClock.now, 80, 40, 60, SystemClock.now));
            Control.setItemCatalog("1|Poke Ball|80\n2|Great Ball|40\n3|Ultra Ball|60");
            assertTrue(AutomationManager.prioritizeCatchHoldingSpin(), "full bag puts the current walk in catch-only mode");
            assertEq(0, AutomationManager.advancePastCoolingStops(new double[][]{stops[0]}, 1),
                "catch-only walks can visit stops already on cooldown");
            for (int i = 0; i < 6; i++) Control.engine.step(0.25);
            assertTrue(Control.engine.skipCurrentStop(), "skip advances to a later waypoint");
            assertTrue(AutomationManager.liveAction().contains("1 visit credited"), "only arriving at the stop credits a visit");
            double[] next = Control.currentRouteTarget();
            AutomationManager.onConnectionLost();
            assertTrue(AutomationManager.resumePlan(null), "ordinary Resume continues the interrupted walk");
            assertTrue(Arrays.equals(next, Control.currentRouteTarget()), "ordinary Resume keeps the next waypoint");
            assertTrue(AutomationManager.liveAction().contains("2/5 spun · 1 visit credited"), "both progress counts survive Resume");
            for (int i = 0; i < 16; i++) Control.engine.step(0.25);
            AutomationManager.tickPlan(false);
            assertTrue(AutomationManager.liveAction().contains("Pass 2/2"), "new arrivals and real spins finish the first pass together");
            assertTrue(AutomationManager.liveAction().contains("0/5 spun"), "the next pass begins with fresh counts");
            AutomationManager.stop();

            bag.set(null, initialBag);
            Control.engine.position(0, 0);
            assertTrue(AutomationManager.startManagedSnapshot(plan, stops, 45 * 60_000L), "timed rotation starts");
            AutomationManager.skipActivity();
            AutomationManager.tickPlan(false);
            AutomationManager.onPresetPois(stops);
            assertEq(1, AutomationManager.currentActivity(), "timed rotation reaches its second activity");
            AutomationManager.recordSpin();
            for (int i = 0; i < 6; i++) Control.engine.step(0.25);
            AutomationManager.pauseForBackground();
            AutomationWalkCheckpoint saved = AutomationWalkCheckpoint.load(true);
            assertTrue(saved != null && saved.spun == 1, "a timed visit persists its current spin count");
            String key = AccountProfiles.currentId() + ":rotation";
            String persisted = AccountSwitcher.walkPrefs.getString(key, "");
            next = Control.currentRouteTarget();
            AutomationManager.stop();
            AccountSwitcher.walkPrefs.edit().putString(key, persisted).commit();
            assertTrue(AutomationManager.startManagedSnapshot(plan, null, 30 * 60_000L, true),
                "a restarted timed visit resumes its saved walk without rediscovering POIs");
            assertEq(1, AutomationManager.currentActivity(), "timed restart skips the preceding activity");
            assertTrue(Arrays.equals(next, Control.currentRouteTarget()), "timed restart preserves the next waypoint");
            assertTrue(AutomationManager.liveAction().contains("1/5 spun"), "timed restart preserves the outgoing process's spin count");
        } finally {
            AutomationManager.stop();
            bag.set(null, initialBag);
            AccountSwitcher.ready = false;
        }
    }

    private static void testPlayTimeConfigAndRuntimeHandoff() throws Exception {
        AccountSwitcher.runPrefs = new SharedPreferences();
        assertEq(0, AutomationManagerMultiAccount.playMinutesPerAccount(), "old settings leave play time off");
        AutomationManagerMultiAccount.setPlayMinutesPerAccount(45);
        org.json.JSONObject backup = AutomationManagerMultiAccount.exportConfig();
        assertEq(45, backup.getInt("playMinutesPerAccount"), "backup includes play time");
        assertEq(0, backup.getInt("maxMinutesPerAccount"), "optional watchdog defaults off");
        AccountSwitcher.runPrefs = new SharedPreferences();
        AutomationManagerMultiAccount.importConfig(backup);
        assertEq(45, AutomationManagerMultiAccount.playMinutesPerAccount(), "backup restores quick choice");
        AutomationManagerMultiAccount.setPlayMinutesPerAccount(73);
        backup = AutomationManagerMultiAccount.exportConfig();
        AccountSwitcher.runPrefs = new SharedPreferences();
        AutomationManagerMultiAccount.importConfig(backup);
        assertEq(73, AutomationManagerMultiAccount.playMinutesPerAccount(), "a custom duration survives backup and restore");
        AutomationManagerMultiAccount.setPlayMinutesPerAccount(1440);
        assertEq(1440, AutomationManagerMultiAccount.playMinutesPerAccount(), "maximum custom duration is accepted");

        Properties plan = new Properties();
        AutomationManagerPlan.write(plan, List.of(
            AutomationManagerPlan.Step.presetStep("rest", AutomationManagerPlan.Kind.BREAK, 60, false, null)));
        Field app = Control.class.getDeclaredField("hostApplication");
        app.setAccessible(true);
        app.set(null, new Application());
        try {
            SharedPreferences saved = loadRunningAccount(0L);
            saved.edit().putInt("consecutiveFailures", 1).commit();
            reloadRun();
            setRuntimeFlag("startedHere", true);
            assertTrue(AutomationManager.startManagedSnapshot(plan, null, 45 * 60_000L), "timed account starts");
            SystemClock.now += 45 * 60_000L;
            AutomationManager.tickPlan(false);
            AutomationManagerMultiAccount.tick();
            assertEq(AutomationManagerMultiAccount.PHASE_RUNNING, saved.getString("phase", ""), "expiry alone does not start switching");
            assertTrue(AutomationManagerMultiAccount.status().contains("Switching after this activity"), "pending switch is shown");
            AutomationManagerMultiAccount.VisitTiming boundary =
                AutomationManagerMultiAccount.visitTiming(AccountSwitcher.current());
            assertEq(45 * 60_000L, boundary.elapsedMs, "Snapshot shows active visit play at expiry");
            assertEq(0L, boundary.remainingMs, "Snapshot countdown reaches zero");
            assertTrue(boundary.waitingForActivity, "Snapshot tells the user what the switch is waiting for");
            assertEq(0, AutomationManagerMultiAccount.snapshotRows(AccountSwitcher.current()).get(0).completedTurns,
                "an expired budget with an activity still running is not a completed turn");

            SystemClock.now += 15 * 60_000L;
            AutomationManager.tickPlan(false);
            AutomationManagerMultiAccount.tick();
            assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, saved.getString("phase", ""), "activity completion schedules the next account");
            assertEq(1, saved.getInt("index", -1), "rotation advances to the next profile");
            assertEq(0, saved.getInt("consecutiveFailures", -1), "successful play clears the failure streak");
            assertTrue(saved.getString("events", "").contains(AutomationManagerMultiAccount.EV_PLAY_TIME_DONE),
                "timed completion has a distinct switch-log entry");
            reloadRun();
            AutomationManagerMultiAccount.tick();
            assertEq(1, AutomationManagerMultiAccount.snapshotRows(AccountSwitcher.current()).get(0).completedTurns,
                "the completed turn survives process reload without being counted again");

            saved = loadRunningAccount(0L);
            saved.edit().putInt("maxMinutesPerAccountRun", 60).commit();
            reloadRun();
            setRuntimeFlag("startedHere", true);
            assertTrue(AutomationManager.startManagedSnapshot(plan, null, 45 * 60_000L), "second managed plan starts");
            SystemClock.now += 61 * 60_000L;
            AutomationManagerMultiAccount.tick();
            assertTrue(AutomationManager.active(), "watchdog gives a timed visit its activity grace even with a lower saved cap");
            SystemClock.now += 14 * 60_000L;
            AutomationManagerMultiAccount.tick();
            assertTrue(!AutomationManager.active(), "watchdog can still stop a running activity");
            assertTrue(saved.getString("events", "").contains(AutomationManagerMultiAccount.EV_WATCHDOG),
                "hard stop is recorded as a watchdog stop");
            assertEq(1, saved.getInt("consecutiveFailures", -1), "watchdog counts as a failed visit");
            assertEq(0, AutomationManagerMultiAccount.snapshotRows(AccountSwitcher.current()).get(0).completedTurns,
                "watchdog stop is not a completed turn");

            saved = loadRunningAccount(46 * 60_000L);
            reloadRun();
            AutomationManagerMultiAccount.tick();
            assertEq(0, saved.getInt("index", -1), "restart keeps the same slot until the game is ready");
            assertEq(AutomationManagerMultiAccount.PHASE_RESUMING, saved.getString("phase", ""),
                "restart recovers the timed visit");
            assertEq("", saved.getString("results", ""), "restart does not prematurely finish the visit");

            readyHost();
            SystemClock.now += 1000L;
            AutomationManagerMultiAccount.tick();
            assertEq(1, saved.getInt("index", -1), "a visit already expired at its last checkpoint advances once verified");
            assertTrue(!AutomationManager.active(), "expired visit does not start a fresh activity");
            assertTrue(saved.getString("events", "").contains(AutomationManagerMultiAccount.EV_PLAY_TIME_DONE),
                "expiry during restart is recorded as play time reached");
            assertEq(0, AutomationManagerMultiAccount.snapshotRows(AccountSwitcher.current()).get(0).completedTurns,
                "expiration during interruption is not a completed turn");

            Field mapShown = Control.class.getDeclaredField("mapShownOnce");
            mapShown.setAccessible(true);
            mapShown.setBoolean(null, true);
            saved = loadRunningAccount(30 * 60_000L);
            saved.edit().putString("planSnapshot", AutomationManagerMultiAccount.writeProperties(plan))
                .putInt("rotationCycle", 2)
                .putString("results", "Account: Plan complete · 1 cycle\nNext: skipped (cooldown)").commit();
            // Reload after writing the frozen plan, as a new process would.
            reloadRun();
            AutomationManagerMultiAccount.tick();
            SystemClock.now += 1000L;
            settleMap();
            assertEq(AutomationManagerMultiAccount.PHASE_RUNNING, saved.getString("phase", ""), "unexpired visit resumes");
            assertEq(30 * 60_000L, saved.getLong("savedPlayElapsed", -1L), "resume retains the saved active play");
            assertEq(1, AutomationManagerMultiAccount.snapshotRows(AccountSwitcher.current()).get(0).completedTurns,
                "a resumed second visit preserves the first completed turn");
            long remaining = AutomationManager.managedPlayRemainingMs();
            assertEq(15 * 60_000L, remaining, "restart and map settling do not consume the remaining budget");
            AutomationManagerMultiAccount.VisitTiming resumed =
                AutomationManagerMultiAccount.visitTiming(AccountSwitcher.current());
            assertEq(30 * 60_000L, resumed.elapsedMs, "Snapshot includes checkpointed play from this visit");
            assertEq(remaining, resumed.remainingMs, "Snapshot matches the runner countdown");
            assertTrue(!resumed.waitingForActivity, "an unexpired visit isn't waiting to switch");
            assertTrue(saved.getString("events", "").contains(AutomationManagerMultiAccount.EV_PLAN_RESUME),
                "continuing a visit has a distinct switch-log entry");

            SystemClock.now += 10 * 60_000L;
            Control.setPowerMode(1);
            assertEq("B3|1|1|1|1|0", Control.batteryConfig(), "ordinary AOD defaults");
            AutomationManager.DashboardSession session = AutomationManager.dashboardSession();
            Control.setAodUltraLow(true);
            assertEq("B4|1|5|1|1|1", Control.batteryConfig(), "minimal AOD hides world at 5 FPS");
            Control.setPowerMode(2);
            assertEq("B4|1|5|1|1|1", Control.batteryConfig(), "map AOD keeps the same graphics policy");
            assertTrue(AutomationManager.dashboardSession() == session && AutomationManager.active(), "same managed session");
            long beforeReturn = AutomationManagerMultiAccount.playElapsedMs(AccountSwitcher.current());
            Control.setPowerMode(0);
            assertTrue(Control.batteryConfig().startsWith("B3|"), "leaving AOD restores game policy");
            SystemClock.now += 1000L;
            Control.setPowerMode(1);
            assertEq("B4|1|5|1|1|1", Control.batteryConfig(), "reopening reapplies opt-in");
            Control.setAodUltraLow(false);
            assertEq("B3|1|1|1|1|0", Control.batteryConfig(), "disable while AOD is open");
            assertEq(beforeReturn + 1000L, AutomationManagerMultiAccount.playElapsedMs(AccountSwitcher.current()),
                "the AOD's play clock continues after returning to the game and reopening AOD");
            assertEq(-1L, AutomationManagerMultiAccount.playElapsedMs("acct-next"), "AOD cannot use another account's timer");
            assertTrue(AutomationManagerMultiAccount.visitTiming("acct-next") == null,
                "upcoming Snapshot cards cannot use the current visit timer");
            Control.setPowerMode(0);
            Control.checkLease();
            assertTrue(AutomationManager.pauseRequested(), "adapter heartbeat loss pauses the active timed plan");
            assertEq(remaining - 10 * 60_000L - 1000L, AutomationManager.managedPlayRemainingMs(), "heartbeat loss preserves the deadline");
            Control.suspendForBackground();
            SystemClock.now += 6 * 60_000L;
            long pausedRemaining = remaining - 10 * 60_000L - 1000L;
            assertEq(pausedRemaining, AutomationManager.managedPlayRemainingMs(), "background does not consume the deadline");
            assertEq(beforeReturn + 1000L, AutomationManagerMultiAccount.playElapsedMs(AccountSwitcher.current()),
                "AOD clock remains frozen while the plan is paused");
            AutomationManagerMultiAccount.VisitTiming paused =
                AutomationManagerMultiAccount.visitTiming(AccountSwitcher.current());
            assertEq(beforeReturn + 1000L, paused.elapsedMs, "Snapshot played time freezes on pause");
            assertEq(pausedRemaining, paused.remainingMs, "Snapshot countdown freezes on pause");
            readyHost();
            Control.tickAutomations(false);
            assertTrue(AutomationManager.active() && !AutomationManager.pauseRequested(),
                "returning after a call or app switch resumes the same activity");
            assertEq(0, saved.getInt("index", -1), "the active activity still owns the slot");

            SystemClock.now += pausedRemaining;
            Control.renewLease();
            AutomationManager.skipActivity();
            Control.tickAutomations(false);
            assertEq(1, saved.getInt("index", -1), "the first activity boundary after expiry advances the rotation");
            assertEq(2, AutomationManagerMultiAccount.snapshotRows(AccountSwitcher.current()).get(0).completedTurns,
                "finishing the resumed visit adds exactly one completed turn");

            assertEq(-1L, AutomationManagerMultiAccount.playElapsedMs(AccountSwitcher.current()), "the outgoing visit clock is hidden at handoff");
            assertTrue(AutomationManagerMultiAccount.visitTiming(AccountSwitcher.current()) == null,
                "Snapshot stops showing a visit countdown during handoff");
            String firstAccount = AccountProfiles.profile;
            AccountProfiles.profile = "acct-next";
            SystemClock.now += 1000L;
            AutomationManagerMultiAccount.tick();
            SystemClock.now += 1000L;
            settleMap();
            assertEq(45 * 60_000L, AutomationManager.managedPlayRemainingMs(), "the next account starts its own full window");
            assertEq(0L, saved.getLong("savedPlayElapsed", -1L), "the next account starts with a fresh checkpoint");
            assertEq(0L, AutomationManagerMultiAccount.playElapsedMs("acct-next"), "AOD elapsed starts at zero for the new visit");

            SystemClock.now += 12 * 60_000L;
            AutomationManagerMultiAccount.checkpointPlayTime(true);
            AutomationManager.stop();
            SystemClock.now += 90 * 60_000L;
            AodSessionSnapshots.updateOutcome("acct-next", "Running"); // Model a process exit with an unfinished visit.
            reloadRun();
            Control.renewLease();
            AutomationManagerMultiAccount.tick();
            assertEq(12 * 60_000L, AutomationManagerMultiAccount.playElapsedMs("acct-next"),
                "the second account's timer reloads while its plan is still waiting to resume");
            SystemClock.now += 1000L;
            settleMap();
            assertEq(33 * 60_000L,
                AutomationManager.managedPlayRemainingMs(), "the second account resumes with its own remaining budget");
            AutomationManagerMultiAccount.stop();
            AccountProfiles.profile = firstAccount;

            saved = loadRunningAccount(-1L);
            long lastPhaseChange = System.currentTimeMillis() - 30 * 60_000L;
            saved.edit().remove("savedPlayElapsed").putLong("phaseWall", lastPhaseChange)
                .putLong("accountStartedWall", lastPhaseChange - 4 * 60_000L).commit();
            reloadRun();
            AutomationManagerMultiAccount.VisitTiming legacy =
                AutomationManagerMultiAccount.visitTiming(AccountSwitcher.current());
            assertEq(4 * 60_000L, legacy.elapsedMs, "a legacy run can recover only up to the last stored phase change");
            assertEq(41 * 60_000L, legacy.remainingMs, "the legacy fallback excludes time since that phase change");
            assertTrue(!legacy.waitingForActivity, "the legacy record has no live activity to finish");

            saved = loadRunningAccount(1000L);
            saved.edit().putInt("playMinutesPerAccountRun", 0).commit();
            reloadRun();
            AutomationManagerMultiAccount.tick();
            assertTrue(saved.getString("results", "").contains("interrupted"), "untimed restart still advances as interrupted");
        } finally {
            AutomationManagerMultiAccount.stop();
            AutomationManager.stop();
            AccountSwitcher.ready = false;
            AccountSwitcher.runPrefs = null;
            app.set(null, null);
        }
    }

    private static SharedPreferences productionPhase(String phase, int index, long phaseAge) throws Exception {
        SharedPreferences saved = new SharedPreferences();
        AccountSwitcher.runPrefs = saved;
        saved.edit().putBoolean("running", true).putString("phase", phase)
            .putString("homeId", "acct-first").putString("order", "acct-first,acct-next")
            .putInt("index", index).putInt("playMinutesPerAccountRun", 45)
            .putLong("phaseWall", System.currentTimeMillis() - phaseAge).commit();
        reloadRun();
        return saved;
    }

    // Install a runner fixture in this process. Cold starts use Control's lifecycle entry point below.
    static void reloadRun() throws ReflectiveOperationException {
        setRuntimeFlag("loaded", false);
        setRuntimeFlag("launchChecked", true);
        SharedPreferences saved = AccountSwitcher.runPrefs;
        boolean active = saved != null && saved.getBoolean("running", false);
        setRuntimeFlag("running", active);
        setRuntimeFlag("busyFlag", active);
        AutomationManagerMultiAccount.reset();
    }

    private static void rotationTick() {
        SystemClock.now += 1000L;
        Control.renewLease();
        AutomationManagerMultiAccount.tick();
    }

    private static void testProductionVerificationAndRecovery() throws Exception {
        String originalProfile = AccountProfiles.profile;
        AccountSwitcher.profiles.put("acct-first", new AccountProfileStore.Profile("acct-first", "First", null, 0L));
        try {
            readyHost();
            AccountProfiles.profile = "acct-next";
            AccountProfiles.confirmed = false;
            SharedPreferences saved = productionPhase(AutomationManagerMultiAccount.PHASE_SWITCHING, 1, 0L);
            saved.edit().putInt("consecutiveFailures", 1).commit();
            reloadRun();
            rotationTick();
            assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, saved.getString("phase", ""), "startup ID is not a verified switch");
            AccountProfiles.confirmed = true;
            rotationTick();
            assertEq(AutomationManagerMultiAccount.PHASE_WAITING_READY, saved.getString("phase", ""), "verified profile can prepare");
            assertEq(1, saved.getInt("consecutiveFailures", -1), "verified selection does not reset the breaker");

            AccountProfiles.confirmed = false;
            saved = productionPhase(AutomationManagerMultiAccount.PHASE_RESUMING, 1, AutomationManagerMultiAccount.READY_MS);
            saved.edit().putInt("consecutiveFailures", 1).putInt("maxConsecutiveFailuresRun", 2).commit();
            reloadRun();
            rotationTick();
            assertEq(AutomationManagerMultiAccount.PHASE_RETURNING, saved.getString("phase", ""), "unverified resume is bounded");
            AccountProfiles.profile = "acct-first";
            rotationTick();
            assertTrue(saved.getBoolean("running", false), "startup ID does not complete return");
            AccountProfiles.confirmed = true;
            rotationTick();
            assertTrue(!saved.getBoolean("running", true), "verified home finishes the return");
            assertTrue(saved.getString("lastMessage", "").contains("circuit breaker")
                && saved.getString("lastMessage", "").contains("could not resume"), "return preserves stop reason");

            AccountProfiles.profile = "acct-next";
            saved = productionPhase(AutomationManagerMultiAccount.PHASE_RETURNING, 2, 0L);
            AccountProfiles.syncLocation = false;
            rotationTick();
            assertTrue(!saved.getBoolean("running", true), "Sync location off terminates an outstanding return");
            AccountProfiles.syncLocation = true;

            Field sniper = AutomationManager.class.getDeclaredField("waitingAfterSniper");
            sniper.setAccessible(true);
            for (String phase : List.of(AutomationManagerMultiAccount.PHASE_SWITCHING, AutomationManagerMultiAccount.PHASE_RETURNING)) {
                saved = productionPhase(phase, 0, AutomationManagerMultiAccount.SWITCH_MS + 1000L);
                AccountSwitcher.accept = true;
                sniper.setBoolean(null, true);
                try {
                    rotationTick();
                    assertEq("", AccountSwitcher.requested, "sniper blocks requests in " + phase);
                    assertEq(phase, saved.getString("phase", ""), "sniper wait does not consume switch timeout");
                } finally {
                    sniper.setBoolean(null, false);
                }
                rotationTick();
                rotationTick();
                assertEq("acct-first", AccountSwitcher.requested, "switch gets a fresh budget after sniper return");
                AutomationManagerMultiAccount.stop();
            }

            AccountProfiles.profile = "acct-first";
            saved = productionPhase(AutomationManagerMultiAccount.PHASE_RECOVERING, 0, 0L);
            saved.edit().putString("cleanupFailure", "Raid recap did not close").commit();
            reloadRun();
            rotationTick();
            assertEq(AutomationManagerMultiAccount.PHASE_RECOVERING, saved.getString("phase", ""), "no recovery without fresh map evidence");
            Field map = Control.class.getDeclaredField("joystickMapState");
            map.setAccessible(true);
            JoystickVisibilityState visibility = (JoystickVisibilityState) map.get(null);
            visibility.map(true, SystemClock.now, SystemClock.now);
            visibility.menu(true, SystemClock.now, SystemClock.now);
            SystemClock.now += 1000L;
            visibility.map(true, SystemClock.now, SystemClock.now);
            visibility.menu(true, SystemClock.now, SystemClock.now);
            AutomationManagerMultiAccount.tick();
            visibility.reset();
            assertEq(1, saved.getInt("index", -1), "verified cleanup permits advancing");
            assertEq(1, saved.getInt("consecutiveFailures", -1), "cleanup counts as a failed visit");
            assertTrue(saved.getString("results", "").contains("Raid recap did not close"), "cleanup reason is retained");

            saved = productionPhase(AutomationManagerMultiAccount.PHASE_RECOVERING, 0, AutomationManagerMultiAccount.CLEANUP_RETRY_MS + 1000L);
            saved.edit().putString("cleanupFailure", "Raid recap did not close").commit();
            reloadRun();
            int previousAttempts = AccountRestartActivity.attempts;
            rotationTick();
            assertEq(previousAttempts + 1, AccountRestartActivity.attempts, "missing map triggers one restart");
            assertTrue(!saved.getBoolean("running", true), "failed recovery restart stops the rotation");
        } finally {
            AutomationManagerMultiAccount.stop();
            AccountProfiles.profile = originalProfile;
            AccountProfiles.confirmed = true;
            AccountProfiles.syncLocation = true;
            AccountSwitcher.accept = false;
            AccountSwitcher.ready = false;
            AccountSwitcher.profiles.clear();
            AccountSwitcher.runPrefs = null;
            reloadRun();
        }
    }

    private static void testTeleportResumeAndFreshStart() throws Exception {
        String originalProfile = AccountProfiles.profile;
        Field mapShown = Control.class.getDeclaredField("mapShownOnce");
        mapShown.setAccessible(true);
        boolean oldMapShown = mapShown.getBoolean(null);
        AccountSwitcher.profiles.put("acct-first", new AccountProfileStore.Profile("acct-first", "First", null, 0L));
        AccountSwitcher.profiles.put("acct-next", new AccountProfileStore.Profile("acct-next", "Next", null, 0L));
        try {
            AccountProfiles.profile = "acct-next";
            readyHost();
            mapShown.setBoolean(null, true);
            SharedPreferences saved = productionPhase(AutomationManagerMultiAccount.PHASE_RUNNING, 1, 0L);
            AutomationManagerPlan.Step walk = new AutomationManagerPlan.Step("teleport-walk",
                AutomationManagerPlan.Kind.WALK, 0, 5, 2, -1, 0, 30, -1, -1, -1, 0);
            Properties plan = new Properties();
            AutomationManagerPlan.write(plan, List.of(walk));
            plan.setProperty(AutomationManagerPreferences.KEY_AUTO_RESUME, "true");
            saved.edit().putInt("playMinutesPerAccountRun", 0)
                .putString("planSnapshot", AutomationManagerMultiAccount.writeProperties(plan)).commit();
            reloadRun();
            setRuntimeFlag("startedHere", true);
            Control.engine.position(0, 0);
            double[][] stops = {{0.0001, 0}, {0.0002, 0}, {0.0003, 0}, {0.0004, 0}, {0.0005, 0}};
            assertTrue(AutomationManager.startManagedSnapshot(plan, stops, 0L), "untimed walk starts");
            AutomationManager.recordSpin();
            double[] next = Control.currentRouteTarget();
            AutomationManager.togglePause();
            assertTrue(AutomationManager.pauseRequested(), "Pause holds the current walk");
            Control.teleportByUser(0.001, 0.001);
            assertTrue(!AutomationManager.autoResumePending(),
                "explicit teleport keeps the saved checkpoint manual even with Auto-resume enabled");
            rotationTick();
            assertTrue(AutomationManagerMultiAccount.awaitingResume(), "teleport leaves the visit waiting for Resume");
            assertTrue(!AutomationManager.active(), "the walk stays paused after teleport");
            assertEq(1, saved.getInt("index", -1), "teleport holds the second slot");
            rotationTick();
            Cooldown.remaining = 60_000L;
            assertTrue(AutomationManagerMultiAccount.resumeCurrentVisit(), "Resume continues the current account");
            SystemClock.now += 1000L;
            settleMap();
            assertEq(AutomationManagerMultiAccount.PHASE_RUNNING, saved.getString("phase", ""), "untimed visit resumes");
            assertEq(1, saved.getInt("index", -1), "Resume keeps the second slot");
            assertEq("acct-next", AccountSwitcher.current(), "Resume keeps the current account");
            assertTrue(Arrays.equals(next, Control.currentRouteTarget()), "Resume restores the saved waypoint");
            assertEq(0.001, Control.engine.latitude, "the resumed route starts at the teleported latitude");
            assertEq(0.001, Control.engine.longitude, "the resumed route starts at the teleported longitude");
            assertTrue(AutomationManager.liveAction().contains("1/5 spun"), "Resume restores walk progress");
            assertTrue(AutomationManager.cooldownPaused(), "the plan still pauses catching and spinning during cooldown");
            Cooldown.remaining = 0;

            Control.teleportByUser(0.002, 0.002);
            rotationTick();
            assertTrue(AutomationManagerMultiAccount.awaitingResume(), "another teleport holds the same visit");
            AutomationManagerMultiAccount.stop();
            assertTrue(!AutomationManagerMultiAccount.running(), "Stop ends an interrupted rotation");
            assertTrue(AutomationWalkCheckpoint.load(true) == null, "Stop clears the saved walk");
            AutomationManager.replaceActivities(List.of(walk));
            AutomationManager.setPlanCycles(1);
            AutomationManagerMultiAccount.setSelectedIds(List.of("acct-first", "acct-next"));
            AutomationManagerMultiAccount.start();
            assertEq(0, saved.getInt("index", -1), "a fresh Start starts from the first selected slot");
            assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, saved.getString("phase", ""),
                "a fresh Start schedules the switch to the first selected account");
        } finally {
            AutomationManagerMultiAccount.stop();
            AutomationManager.stop();
            AccountProfiles.profile = originalProfile;
            AccountSwitcher.profiles.clear();
            AccountSwitcher.ready = false;
            AccountSwitcher.runPrefs = null;
            reloadRun();
            mapShown.setBoolean(null, oldMapShown);
            Cooldown.remaining = 0;
        }
    }

    private static void testColdLifecycle(String scenario, java.nio.file.Path directory) throws Exception {
        class App extends Application {
            ActivityLifecycleCallbacks callbacks;
            @Override public void registerActivityLifecycleCallbacks(ActivityLifecycleCallbacks c) { callbacks = c; }
            @Override public java.io.File getFilesDir() { return directory.resolve(scenario).toFile(); }
        }

        App app = new App();
        java.nio.file.Files.createDirectories(app.getFilesDir().toPath());
        AutomationManagerPlan.Step first = AutomationManagerPlan.Step.presetStep("first", AutomationManagerPlan.Kind.BREAK, 60, false, null);
        AutomationManagerPlan.Step second = AutomationManagerPlan.Step.presetStep("second", AutomationManagerPlan.Kind.BREAK, 60, false, null);
        Properties plan = new Properties();
        AutomationManagerPlan.write(plan, List.of(first, second));
        plan.setProperty("defaultProfileVersion", String.valueOf(Control.DEFAULT_PROFILE_VERSION));
        plan.setProperty(AutomationManagerPreferences.KEY_PLAN_CYCLES, "1");
        Properties profile = new Properties();
        profile.putAll(plan);
        profile.setProperty(AutomationManagerPreferences.KEY_AUTO_RESUME, "true");
        profile.setProperty(AutomationManagerPreferences.KEY_RESUME_PENDING, "true");
        profile.setProperty(AutomationManagerPreferences.KEY_RESUME_PRESET_MODE, "true");
        profile.setProperty(AutomationManagerPreferences.KEY_RESUME_CURSOR, "1");
        try (java.io.OutputStream out = java.nio.file.Files.newOutputStream(app.getFilesDir().toPath()
                .resolve("pgrazor-settings-v1.properties"))) {
            profile.store(out, null);
        }

        SharedPreferences run = new SharedPreferences();
        AccountSwitcher.runPrefs = run;
        AccountSwitcher.ready = true;
        AccountSwitcher.accept = true;
        AccountSwitcher.profiles.put("acct-next", new AccountProfileStore.Profile("acct-next", "Next", null, 0L));
        run.edit().putBoolean("enabled", true).putString("selectedIds", "acct-next,default").commit();
        Activity game = new Activity();
        java.nio.file.Path tokenFile = directory.resolve("handoff.txt");
        boolean outgoing = scenario.equals("outgoing");
        boolean verifiedHandoff = scenario.equals("verified-handoff");
        boolean verifiedReturn = scenario.equals("verified-return");
        boolean savedVisit = scenario.equals("cold-visit");
        if (!outgoing) {
            String token = java.nio.file.Files.readString(tokenFile);
            String phase = savedVisit ? AutomationManagerMultiAccount.PHASE_RUNNING
                : scenario.equals("cold-return") || verifiedReturn ? AutomationManagerMultiAccount.PHASE_RETURNING
                : AutomationManagerMultiAccount.PHASE_SWITCHING;
            run.edit().putBoolean("running", true).putString("phase", phase)
                .putLong("phaseWall", System.currentTimeMillis())
                .putString("homeId", "acct-next").putString("order", "acct-next,default")
                .putString("planSnapshot", AutomationManagerMultiAccount.writeProperties(plan))
                .putString("accountHandoff", token).commit();
            if (!scenario.equals("wrong-profile")) AccountProfiles.profile = "acct-next";
            if (verifiedHandoff || verifiedReturn || scenario.equals("wrong-profile")) {
                game.getIntent().putExtra(AutomationManagerMultiAccount.EXTRA_HANDOFF, token);
            }
            if (savedVisit) AutomationWalkCheckpoint.saveActivity(second, 1, 1);
            AccountProfiles.confirmed = !verifiedHandoff && !verifiedReturn;
        }

        Control.begin(app);
        assertTrue(!AutomationManagerMultiAccount.running(), "Bootstrap has not started the persisted rotation");
        app.callbacks.onActivityResumed(game);
        Control.connect();
        android.os.Handler.drain();
        Control.engine.enabled = true;
        Control.configureQuickSummary(true);
        Control.setQuickSummaryReady(true, "Ready");
        Control.setItemReady(true, "Ready");
        Control.event("joystick-menu", SystemClock.now + "|1");

        if (outgoing) {
            AutomationManagerMultiAccount.start();
            rotationTick();
            assertEq("acct-next", AccountSwitcher.requested, "The active rotation requests its target");
            assertEq(null, AutomationManagerMultiAccount.prepareAccountHandoff("default"), "Wrong destination gets no handoff");
            String token = AutomationManagerMultiAccount.prepareAccountHandoff("acct-next");
            assertTrue(token != null && !token.isEmpty(), "The outgoing rotation persists its handoff token");
            java.nio.file.Files.writeString(tokenFile, token);
            return;
        }

        assertEq("", run.getString("accountHandoff", ""), "The first launch consumes or invalidates the handoff");
        rotationTick();
        assertTrue(!AutomationManager.active(), "The plan cannot start before a verified handoff or Play");
        assertEq("", AccountSwitcher.requested, "The process cannot issue a new switch on startup");
        if (verifiedHandoff) {
            assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, run.getString("phase", ""), "Profile selection alone is insufficient");
            AccountProfiles.confirmed = true;
            rotationTick();
            assertTrue(!AutomationManager.active(), "Verified sign-in still waits for the map to settle");
            rotationTick();
            settleMap();
            assertTrue(AutomationManager.hasManagedVisit(), "Verified incoming profile automatically starts its visit: "
                + AutomationManagerMultiAccount.status());
            assertEq(0, AutomationManager.currentActivity(), "The new visit starts from its own first activity");
        } else if (verifiedReturn) {
            assertTrue(AutomationManagerMultiAccount.running(), "The rotation waits for verification on its return");
            AccountProfiles.confirmed = true;
            rotationTick();
            assertTrue(!AutomationManagerMultiAccount.running() && !AutomationManager.active(),
                "A verified return finishes the rotation without another visit");
        } else {
            assertTrue(!AutomationManagerMultiAccount.running() && !run.getBoolean("running", true), "A cold launch stays stopped");
            rotationTick();
            assertTrue(!AutomationManager.active(), "A later settled tick still waits for Play");
            assertTrue(AutomationManager.autoResume() && AutomationManager.resumePending(), "Standalone settings and checkpoint remain available");
            if (savedVisit) {
                assertTrue(AutomationManagerMultiAccount.resumeStoppedVisit(), "Play restores the saved rotation visit");
                rotationTick();
                settleMap();
                assertTrue(AutomationManager.hasManagedVisit(), "The explicit resume runs under the rotation: "
                    + AutomationManagerMultiAccount.status());
            } else {
                assertTrue(AutomationManager.resumePlan(null), "Play restores the standalone checkpoint");
            }
            assertEq(1, AutomationManager.currentActivity(), "Explicit Play resumes the saved step");
        }
        System.out.println("PASS AM cold lifecycle: " + scenario);
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            testColdLifecycle(args[0], java.nio.file.Path.of(args[1]));
            return;
        }
        testHappyPathReturnsToFirst();
        testSwitchFailureAndTimeoutSkipAndReturn();
        testCooldownWaitVsSkip();
        testStuckLoadingAndReadyTimeout();
        testCleanupFailureAndRestartInterruption();
        testCircuitBreakerWatchdogRotationAndSniperGuard();
        testSnapshotOrderAndLegacyResults();
        testPlayTimeConfigAndRuntimeHandoff();
        testGymGoalDoesNotInterruptWalk();
        testInterruptedWalkProgress();
        testProductionVerificationAndRecovery();
        testTeleportResumeAndFreshStart();
        System.out.println("PASS: AutomationManagerMultiAccount lifecycle tests");
    }
}
