package dev.pgrazor;

public final class AmAodDiagnosticsTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void diagnostics() {
        AmAodDiagnostics history = new AmAodDiagnostics();
        check(history.observe(100, 100, true, false, false, true, true,
                false, false, false, false, false, false) == AmAodDiagnostics.State.LOADING, "initial map load");
        check(history.observe(10100, 10100, true, false, false, true, true,
                false, false, false, false, false, false) == AmAodDiagnostics.State.MAP_WAIT, "sustained map wait");
        check(history.observe(11000, 11000, true, false, false, true, true,
                false, true, true, false, false, false) == AmAodDiagnostics.State.OTHER_SCREEN, "encounter is not a map failure");
        check(history.observe(12000, 12000, true, false, false, true, true,
                true, true, false, true, true, false) == AmAodDiagnostics.State.CATCH_ONLY, "catch-only explains held spins");
        check(history.observe(13000, 13000, true, true, false, true, true,
                false, true, false, true, true, false) == AmAodDiagnostics.State.PAUSED, "paused manager state");
        check(history.observe(14000, 14000, false, false, true, true, false,
                false, false, false, false, false, false) == AmAodDiagnostics.State.ROTATING, "rotation handoff");
        for (int i = 0; i < 30; i++) history.check(15000 + i);
        check(history.history().size() == 24, "history bounded");
        check(history.history().get(0).detail.equals("Manual check · Profile handoff"), "manual check uses observed state");
        history.outcome(17000, 20, 1);
        check(history.lastSuccess() == null, "counters before first observation are not attributed");
        history.outcome(19000, 22, 1);
        check(history.lastSuccess().detail.equals("+2 caught"), "only confirmed increment");
    }

    private static String sample(long tag, int xp, int dust, int caught) {
        return "{\"xp\":" + xp + ",\"dust\":" + dust + ",\"caught\":" + caught
                + ",\"seen\":100,\"stops\":25,\"km\":10,\"hatched\":2,\"amoledBaseline\":" + tag + "}";
    }

    private static void sessions() {
        SessionStats.observeManager(1, false, 1_000_000_000L);
        long manager = NativeCore.request;
        check(manager > 0, "Manager requests a baseline without a visible AOD");
        AmAmoledSession aod = SessionStats.openAmoled(2_000_000_000L, "");
        SessionStats.requestAmoledBaseline(aod);
        check(NativeCore.request == manager, "in-flight Manager request is retained");
        SessionStats.publish(sample(manager, 1000, 100, 20));
        check(NativeCore.request == aod.request, "AOD baseline follows Manager");
        SessionStats.publish(sample(0, 1010, 105, 21));
        check(aod.totals() == null, "AOD waits for its own tagged sample");
        SessionStats.publish(sample(aod.request, 1010, 105, 21));
        SessionStats.publishCatchDust(15);
        SessionStats.publish(sample(0, 1040, 120, 23));
        check(aod.totals().caught == 2 && aod.totals().dust == 15, "tap-scoped counters and reconciled dust");
        check(SessionStats.latestManagerRun("first", 3000).totals.caught == 3, "run began before the dashboard");

        SessionStats.observeManager(1, true, 4_000_000_000L);
        SessionStats.publish(sample(0, 1060, 130, 24));
        check(aod.totals().caught == 3, "AOD tracks play while the Manager is paused");
        check(SessionStats.latestManagerRun("first", 5000).elapsedMs == 3000, "paused time is excluded");
        check(SessionStats.latestManagerRun("first", 5000).totals.caught == 3, "paused gains excluded from Manager");
        SessionStats.observeManager(1, false, 6_000_000_000L);
        SessionStats.publish(sample(NativeCore.request, 1060, 130, 24));
        SessionStats.publish(sample(0, 1070, 140, 25));
        check(SessionStats.latestManagerRun("first", 7000).totals.caught == 4, "resume preserves the same visit");
        String saved = SessionStats.amoledCheckpoint(7000);
        SessionStats.observeManager(0, false, 7_000_000_000L);
        SessionStats.closeAmoled(aod);
        check(NativeCore.request == 0, "baseline request released when both scopes close");

        AccountProfiles.id = "second";
        AmAmoledSession incoming = SessionStats.openAmoled(9_000_000_000L, saved);
        SessionStats.requestAmoledBaseline(incoming);
        check(incoming.dashboardTotals().caught == 4, "carry the outgoing gains across accounts");
        check(incoming.elapsedMs(9000) == 5000, "carry elapsed time without the restart gap");
        SessionStats.publish(sample(incoming.request, 95000, 5000, 100));
        SessionStats.publish(sample(0, 95052, 5050, 102));
        check(incoming.dashboardTotals().caught == 6 && incoming.totals().caught == 2,
                "incoming stats only add deltas from the new trainer");
        check(SessionStats.latestManagerRun("first", 10000).totals.caught == 4,
                "completed visit available after switching profiles");
        check(SessionStats.latestManagerRun("second", 10000).totals == null, "never reuse another profile's visit");
        check(AmAodHandoff.decode("100,1,2,3,4,NaN").totals == null, "invalid checkpoint ignored");
    }

    public static void main(String[] args) {
        diagnostics();
        sessions();
    }
}
