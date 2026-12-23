package dev.pgrazor;

public final class SpinManagerTest {
    private static final long DAY = SessionStatsHistory.DAY_MS;
    private static final long WEEK = SessionStatsHistory.WEEK_MS;
    private static final long MIN = 60_000L;
    private static final int HOLD_TOKEN = 0x7fff;

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static SessionStatsHistory.Change stopsChange(double stops, long coveredMs, long at) {
        double[] observed = new double[SessionStatsHistory.DUST_SPENT + 1];
        observed[SessionStatsHistory.STOPS] = stops;
        return new SessionStatsHistory.Change(observed, coveredMs, at);
    }

    private static int tokenOf(int options) {
        return (options >>> 16) & HOLD_TOKEN;
    }

    public static void main(String[] args) {
        long[] now = {1_795_000_000_000L};
        java.util.function.LongSupplier originalClock = SpinManager.clock;
        SpinManager.clock = () -> now[0];
        try {
            android.app.Application app = new android.app.Application();
            AccountProfiles.profile = "default";
            SessionStats.spinChange = null;
            SessionStats.weeklySpinChange = null;
            SpinManager.prepare(app);
            check(SpinManager.enabled(), "default enabled");
            check(SpinManager.dailyLimit() == 1200 && SpinManager.weeklyLimit() == 7000, "default 1200/7000 limits");
            check(SpinManager.usage().enabled && SpinManager.usage().adaptive && SpinManager.usage().weeklyAdaptive
                && SpinManager.usage().remaining == 1200 && SpinManager.usage().weeklyRemaining == 7000,
                "missing history starts adaptive and enabled with 1200/7000 remaining");

            // Manual replacement when 1,200 spins are already recorded in history.
            SessionStats.spinChange = stopsChange(1200, DAY, now[0]);
            SessionStats.weeklySpinChange = stopsChange(3000, WEEK, now[0]);
            SpinManager.observeCounter(10_000);
            check(SpinManager.usage().used == 1200 && SpinManager.usage().remaining == 0, "observed 24h cap reached");

            check(!SpinManager.setManual(1201), "manual above daily limit rejected");
            check(SpinManager.setManual(500), "manual 500 saved");
            check(SpinManager.usage().used == 500 && SpinManager.usage().remaining == 700
                && SpinManager.usage().pause.isEmpty(), "manual 500 replaces 1200 history");

            // Editable daily limit & validation.
            check(!SpinManager.setDailyLimit(0), "daily limit 0 rejected");
            check(!SpinManager.setDailyLimit(10_001), "daily limit >10000 rejected");
            check(SpinManager.setDailyLimit(2400), "daily limit raised to 2400");
            check(SpinManager.dailyLimit() == 2400 && SpinManager.usage().remaining == 1900,
                "raised daily limit updates remaining");
            check(SpinManager.setManual(2000), "manual 2000 valid when limit is 2400");
            check(SpinManager.usage().used == 2000 && SpinManager.usage().remaining == 400,
                "manual 2000 against 2400 limit");
            check(SpinManager.setDailyLimit(1200), "daily limit lowered back to 1200");
            check(SpinManager.usage().remaining == 0 && SpinManager.usage().pause.contains("1,200-spin 24h cap"),
                "lowering limit below used pauses immediately");
            check(!SpinManager.setManual(1201), "manual above lowered limit rejected");
            check(SpinManager.setManual(1000), "manual 1000 saved under 1200 limit");

            // Editable weekly limit and manual override.
            check(!SpinManager.setWeeklyLimit(0), "weekly limit 0 rejected");
            check(!SpinManager.setWeeklyLimit(50_001), "weekly limit >50000 rejected");
            check(!SpinManager.setWeeklyManual(7001), "weekly manual above 7000 rejected");
            check(SpinManager.setWeeklyLimit(5000), "weekly limit lowered to 5000");
            check(SpinManager.setWeeklyManual(4999), "weekly manual 4999 saved");
            check(SpinManager.usage().weeklyUsed == 4999 && SpinManager.usage().weeklyRemaining == 1
                && SpinManager.usage().pause.isEmpty(), "weekly manual leaves 1");
            SpinManager.observeCounter(10_001);
            check(SpinManager.usage().weeklyUsed == 5000 && SpinManager.usage().weeklyRemaining == 0
                && SpinManager.usage().pause.contains("5,000-spin 7d cap"), "hitting weekly cap pauses spinning");
            check(SpinManager.setWeeklyLimit(7000), "weekly limit restored to 7000");
            check(SpinManager.usage().pause.isEmpty() && SpinManager.usage().weeklyRemaining == 2000,
                "raising weekly limit clears pause");

            // Subsequent failed spin releases slot without incrementing usage.
            check(SpinManager.setManual(1000), "manual 1000 before failed spin");
            SpinManager.publish("{\"phase\":\"issued\",\"token\":1}");
            check(SpinManager.usage().used == 1001 && SpinManager.usage().remaining == 199, "in-flight spin reserves slot");
            SpinManager.publish("{\"phase\":\"result\",\"token\":1,\"success\":false,\"status\":2,\"confirmed\":false}");
            check(SpinManager.usage().used == 1000 && SpinManager.usage().remaining == 200
                && SpinManager.usage().pause.isEmpty(), "failed spin releases slot without pause");

            // Subsequent successful spin + counter sync increments once (no double counting).
            SpinManager.publish("{\"phase\":\"issued\",\"token\":2}");
            SpinManager.publish("{\"phase\":\"result\",\"token\":2,\"success\":true,\"status\":1}");
            check(SpinManager.usage().used == 1001 && SpinManager.usage().remaining == 199, "unreflected success counted once");
            SessionStats.spinChange = stopsChange(1201, DAY, now[0]);
            SpinManager.observeCounter(10_002);
            check(SpinManager.usage().used == 1001 && SpinManager.usage().remaining == 199, "counter sync does not double count");

            // Old observed spins expiring from SessionStats do not freeze subsequent increments after manual reset.
            SessionStats.spinChange = stopsChange(600, DAY, now[0]);
            SpinManager.observeCounter(10_003);
            check(SpinManager.usage().used == 1002 && SpinManager.usage().remaining == 198,
                "post-manual spin still increments when old history rolls off");

            // Setting manual 0 replaces history with 0 / 1200.
            SessionStats.spinChange = stopsChange(1200, DAY, now[0]);
            check(SpinManager.setManual(0), "manual 0 saved");
            check(SpinManager.usage().used == 0 && SpinManager.usage().remaining == 1200
                && SpinManager.usage().pause.isEmpty(), "manual 0 replaces 1200 history");
            SpinManager.observeCounter(10_004);
            check(SpinManager.usage().used == 1 && SpinManager.usage().remaining == 1199, "spin after manual 0 increments");

            // Manual 1,199 reserves last slot on in-flight, releases on failure, hits cap on success.
            check(SpinManager.setManual(1199), "manual 1199 saved");
            SpinManager.publish("{\"phase\":\"issued\",\"token\":3}");
            check(SpinManager.usage().used == 1200 && SpinManager.usage().remaining == 0
                && SpinManager.usage().pause.contains("1,200-spin 24h cap"), "in-flight reserves last slot");
            SpinManager.publish("{\"phase\":\"result\",\"token\":3,\"success\":false,\"status\":2,\"confirmed\":false}");
            check(SpinManager.usage().used == 1199 && SpinManager.usage().remaining == 1
                && SpinManager.usage().pause.isEmpty(), "one refusal cannot hold spinning");
            SpinManager.publish("{\"phase\":\"issued\",\"token\":4}");
            SpinManager.publish("{\"phase\":\"result\",\"token\":4,\"success\":true,\"status\":1}");
            SpinManager.observeCounter(10_005);
            check(SpinManager.usage().used == 1200 && SpinManager.usage().remaining == 0
                && SpinManager.usage().pause.contains("1,200-spin 24h cap"), "reflected success hits 1200 once");

            // Confirmed refusal pause + enable/disable bypass + background tracking + restart persistence.
            check(SpinManager.setManual(1000), "manual 1000 before refusal test");
            AutomationManager.setActive(true);
            SpinManager.publish("{\"phase\":\"issued\",\"token\":5}");
            SpinManager.publish("{\"phase\":\"result\",\"token\":5,\"success\":false,\"status\":2,\"confirmed\":true}");
            check(SpinManager.usage().pause.contains("result 2"), "confirmed refusal holds below cap");
            check(tokenOf(SpinManager.apply(2)) == HOLD_TOKEN, "enabled Spin Manager sends hold token on pause");

            // Disabling releases refusal pause, keeps manual entry, tracks spins in background, and bypasses cap.
            check(SpinManager.setEnabled(false), "disable Spin Manager");
            check(!SpinManager.enabled() && !SpinManager.usage().enabled, "usage reflects disabled");
            check(SpinManager.usage().pause.isEmpty(), "disabling clears Spin Manager pause text");
            check(tokenOf(SpinManager.apply(2)) == 0, "disabling omits spin token so native bypasses hold and pause");
            SpinManager.observeCounter(10_008);
            check(SpinManager.usage().used == 1003 && SpinManager.usage().remaining == 197,
                "background tracking updates usage while disabled");

            // Limits, manual entries, disabled flag, and tracked counter survive restart.
            check(SpinManager.setDailyLimit(1500), "set custom daily limit before restart");
            SpinManager.prepare(app);
            check(!SpinManager.enabled() && SpinManager.dailyLimit() == 1500 && SpinManager.weeklyLimit() == 7000
                && SpinManager.manualCount() == 1000 && SpinManager.usage().used == 1003 && SpinManager.usage().remaining == 497,
                "custom limits and manual count survive restart");

            // Other account is isolated.
            AccountProfiles.profile = "other";
            SessionStats.spinChange = null;
            SessionStats.weeklySpinChange = null;
            SpinManager.prepare(app);
            check(SpinManager.enabled() && SpinManager.dailyLimit() == 1200 && SpinManager.weeklyLimit() == 7000
                && SpinManager.usage().used == 0 && SpinManager.usage().pause.isEmpty(),
                "other account is independent");

            // Switch back to default: still custom limit 1500, still disabled, still 1003 used.
            AccountProfiles.profile = "default";
            SessionStats.spinChange = stopsChange(1200, DAY, now[0]);
            SpinManager.prepare(app);
            check(!SpinManager.enabled() && SpinManager.dailyLimit() == 1500 && SpinManager.usage().used == 1003,
                "default account state isolated from other account");
            check(SpinManager.setEnabled(true), "re-enable Spin Manager");
            check(SpinManager.usage().pause.contains("result 2"), "refusal pause resumes on re-enable");

            // After 15 min, refusal pause expires.
            now[0] += 15 * MIN;
            check(SpinManager.usage().pause.isEmpty(), "refusal pause expires after 15 minutes");

            // Rolling 24-hour expiration removes daily manual override; weekly stays active until 7d.
            now[0] += DAY - 15 * MIN - 1;
            check(SpinManager.manualCount() == 1000, "daily manual active just before 24h");
            now[0] += 1;
            SessionStats.spinChange = stopsChange(300, DAY, now[0]);
            check(SpinManager.manualCount() == 0 && SpinManager.usage().used == 300
                && SpinManager.weeklyManualCount() == 4999,
                "daily manual expires at 24h while weekly manual remains active");
            now[0] += WEEK - DAY;
            SessionStats.weeklySpinChange = stopsChange(1500, WEEK, now[0]);
            check(SpinManager.weeklyManualCount() == 0 && SpinManager.usage().weeklyUsed == 1500,
                "weekly manual expires after 7 days and resumes rolling SessionStats");

            // Pre-counter manual entry + counter reset.
            AccountProfiles.profile = "fresh";
            SpinManager.prepare(app);
            check(SpinManager.setManual(500), "manual 500 before first counter read");
            SpinManager.observeCounter(50_000);
            check(SpinManager.usage().used == 500, "first counter read anchors manual baseline");
            SpinManager.observeCounter(50_002);
            check(SpinManager.usage().used == 502, "spins after anchoring increment cleanly");
            SpinManager.observeCounter(200);
            check(SpinManager.usage().used == 500, "counter reset re-anchors manual baseline");
            SpinManager.observeCounter(203);
            check(SpinManager.usage().used == 503, "increments continue after counter reset");

            System.out.println("PASS Spin Manager: editable 24h/7d limits, manual replacement, sync dedupe, rolling expiration, enable/disable, pause bypass, isolation and restart persistence");
        } finally {
            AutomationManager.stop();
            SpinManager.clock = originalClock;
        }
    }
}
