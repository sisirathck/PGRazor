package dev.pgrazor;

import java.util.Arrays;
import java.util.List;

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
        // Start plan on A
        sm.onTick(3000L, "acct-A", true, true, true, 0L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_RUNNING, sm.phase, "running on A");
        // Finish plan on A
        sm.onTick(4000L, "acct-A", true, true, true, 0L, false, "Plan complete", false);
        assertEq(AutomationManagerMultiAccount.PHASE_SWITCHING, sm.phase, "advances to B");
        assertEq("acct-B", sm.targetId(), "second target is acct-B");

        // Complete B
        sm.onTick(5000L, "acct-B", true, true, true, 0L, false, "", false);
        sm.onTick(6000L, "acct-B", true, true, true, 0L, false, "", false);
        sm.onTick(7000L, "acct-B", true, true, true, 0L, false, "Plan complete", false);
        assertEq("acct-C", sm.targetId(), "third target is acct-C");

        // Complete C -> must return to acct-A
        sm.onTick(8000L, "acct-C", true, true, true, 0L, false, "", false);
        sm.onTick(9000L, "acct-C", true, true, true, 0L, false, "", false);
        sm.onTick(10000L, "acct-C", true, true, true, 0L, false, "Plan complete", false);
        assertEq(AutomationManagerMultiAccount.PHASE_RETURNING, sm.phase, "returns to first profile");
        assertEq("acct-A", sm.targetId(), "return target is acct-A");
        assertTrue(sm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_RETURN_TO_FIRST)), "logs return-to-first");

        // Arrive back at acct-A
        sm.onTick(11000L, "acct-A", true, true, true, 0L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_IDLE, sm.phase, "finishes idle on acct-A");
        assertEq(3, sm.results.size(), "recorded 3 account results");
        assertTrue(sm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_COMPLETE)), "logs completion");
    }

    private static void testSwitchFailureAndTimeoutSkipAndReturn() {
        List<String> order = Arrays.asList("acct-A", "acct-B", "acct-C");
        AutomationManagerMultiAccount.LifecycleStateMachine sm =
            new AutomationManagerMultiAccount.LifecycleStateMachine(order, "acct-A",
                AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L);

        // Run A
        sm.onTick(1000L, "acct-A", true, true, true, 0L, false, "", false);
        sm.onTick(2000L, "acct-A", true, true, true, 0L, false, "ok", false);
        assertEq("acct-B", sm.targetId(), "target B");

        // Switch failure on B skips B and moves to C
        sm.onSwitchFailed(3000L, "refused");
        assertEq("acct-C", sm.targetId(), "skipped B, now targeting C");
        assertTrue(sm.results.get(1).contains("skipped"), "B recorded as skipped");

        // Switch timeout on C skips C and returns to A
        sm.onTick(3000L + AutomationManagerMultiAccount.SWITCH_MS + 1L, "acct-A", true, true, true, 0L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_IDLE, sm.phase, "already on A so finishes immediately");
        assertTrue(sm.results.get(2).contains("switch timeout"), "C recorded switch timeout");
        assertTrue(sm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_SWITCH_TIMEOUT)), "logs switch timeout");
        assertTrue(sm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_SKIP)), "logs skip");
    }

    private static void testCooldownWaitVsSkip() {
        List<String> order = Arrays.asList("acct-A", "acct-B");

        // Wait mode stays on waiting_ready while cooldown > 0
        AutomationManagerMultiAccount.LifecycleStateMachine waitSm =
            new AutomationManagerMultiAccount.LifecycleStateMachine(order, "acct-A",
                AutomationManagerMultiAccount.COOLDOWN_WAIT, 0L);
        waitSm.onTick(1000L, "acct-A", true, true, true, 60_000L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_WAITING_READY, waitSm.phase, "waits during cooldown");
        assertTrue(waitSm.log.stream().anyMatch(l -> l.startsWith(AutomationManagerMultiAccount.EV_COOLDOWN_WAIT)), "logs cooldown wait");
        waitSm.onTick(2000L, "acct-A", true, true, true, 0L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_RUNNING, waitSm.phase, "starts once cooldown clears");

        // Skip mode skips account immediately on cooldown
        AutomationManagerMultiAccount.LifecycleStateMachine skipSm =
            new AutomationManagerMultiAccount.LifecycleStateMachine(order, "acct-A",
                AutomationManagerMultiAccount.COOLDOWN_SKIP, 0L);
        skipSm.onTick(1000L, "acct-A", true, true, true, 60_000L, false, "", false);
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
        sm.onTick(2000L, "acct-A", true, true, true, 0L, false, "cleanup timeout", true);
        assertEq("acct-B", sm.targetId(), "advances after cleanup failure");
        assertTrue(sm.results.get(0).contains("failed"), "marks A failed");

        // Simulate process restart while running on B (startedHere reset to false)
        sm.onTick(3000L, "acct-B", true, true, true, 0L, false, "", false);
        sm.onTick(4000L, "acct-B", true, true, true, 0L, false, "", false);
        sm.startedHere = false;
        sm.onTick(5000L, "acct-B", true, true, true, 0L, false, "", false);
        assertEq(AutomationManagerMultiAccount.PHASE_RETURNING, sm.phase, "returns home after interrupted run");
        assertTrue(sm.results.get(1).contains("interrupted"), "marks B interrupted");
    }

    public static void main(String[] args) {
        testHappyPathReturnsToFirst();
        testSwitchFailureAndTimeoutSkipAndReturn();
        testCooldownWaitVsSkip();
        testStuckLoadingAndReadyTimeout();
        testCleanupFailureAndRestartInterruption();
        System.out.println("PASS: AutomationManagerMultiAccount lifecycle tests");
    }
}
