package dev.pgrazor;

public final class SpinManagerTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        android.app.Application app = new android.app.Application();
        SpinManager.prepare(app);
        check(SpinManager.usage().adaptive && SpinManager.usage().remaining == 2400, "missing history starts adaptive");
        check(SpinManager.setManual(2399), "manual usage saved");
        SpinManager.observeCounter(10_000);
        SpinManager.publish("{\"phase\":\"issued\",\"token\":1}");
        check(SpinManager.usage().remaining == 0 && !SpinManager.usage().pause.isEmpty(), "in-flight spin reserves last slot");
        SpinManager.publish("{\"phase\":\"result\",\"token\":1,\"success\":false,\"status\":2,\"confirmed\":false}");
        check(SpinManager.usage().remaining == 1 && SpinManager.usage().pause.isEmpty(), "one refusal cannot hold spinning");

        SpinManager.publish("{\"phase\":\"issued\",\"token\":2}");
        SpinManager.publish("{\"phase\":\"result\",\"token\":2,\"success\":true,\"status\":1}");
        double[] observed = new double[SessionStatsHistory.DUST_SPENT + 1];
        observed[SessionStatsHistory.STOPS] = 1;
        SessionStats.spinChange = new SessionStatsHistory.Change(observed, SessionStatsHistory.DAY_MS, System.currentTimeMillis());
        SpinManager.observeCounter(10_001);
        check(SpinManager.usage().used == 2400, "reflected success is counted once");
        check(SpinManager.setManual(1000), "manual correction saved");
        SpinManager.publish("{\"phase\":\"issued\",\"token\":3}");
        SpinManager.publish("{\"phase\":\"result\",\"token\":3,\"success\":false,\"status\":2,\"confirmed\":true}");
        check(SpinManager.usage().pause.contains("result 2"), "confirmed refusal holds below cap");

        AccountProfiles.profile = "other";
        SessionStats.spinChange = null;
        SpinManager.prepare(app);
        check(SpinManager.usage().used == 0 && SpinManager.usage().pause.isEmpty(), "other account is independent");
        AccountProfiles.profile = "default";
        SpinManager.prepare(app);
        check(SpinManager.manualCount() == 1000 && SpinManager.usage().pause.contains("result 2"),
            "manual usage and pause survive a restart");
        System.out.println("PASS Spin Manager: adaptive history, cap, confirmed refusal, reconciliation and account storage");
    }
}
