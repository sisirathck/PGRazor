package dev.pgrazor;

public final class SpinManagerTest {
    private static final long DAY = SessionStatsHistory.DAY_MS;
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
            SpinManager.prepare(app);
            check(SpinManager.enabled(), "default enabled");
            check(SpinManager.usage().enabled && SpinManager.usage().adaptive && SpinManager.usage().remaining == 2400,
                "missing history starts adaptive and enabled");

            // Manual replacement when 2,400 spins are already recorded in history.
            SessionStats.spinChange = stopsChange(2400, DAY, now[0]);
            SpinManager.observeCounter(10_000);
            check(SpinManager.usage().used == 2400 && SpinManager.usage().remaining == 0, "observed cap reached");

            check(SpinManager.setManual(1000), "manual 1000 saved");
            check(SpinManager.usage().used == 1000 && SpinManager.usage().remaining == 1400
                && SpinManager.usage().pause.isEmpty(), "manual 1000 replaces 2400 history");

            // Subsequent failed spin releases slot without incrementing usage.
            SpinManager.publish("{\"phase\":\"issued\",\"token\":1}");
            check(SpinManager.usage().used == 1001 && SpinManager.usage().remaining == 1399, "in-flight spin reserves slot");
            SpinManager.publish("{\"phase\":\"result\",\"token\":1,\"success\":false,\"status\":2,\"confirmed\":false}");
            check(SpinManager.usage().used == 1000 && SpinManager.usage().remaining == 1400
                && SpinManager.usage().pause.isEmpty(), "failed spin releases slot without pause");

            // Subsequent successful spin + counter sync increments once (no double counting).
            SpinManager.publish("{\"phase\":\"issued\",\"token\":2}");
            check(SpinManager.usage().used == 1001 && SpinManager.usage().remaining == 1399, "second in-flight reserves slot");
            SpinManager.publish("{\"phase\":\"result\",\"token\":2,\"success\":true,\"status\":1}");
            check(SpinManager.usage().used == 1001 && SpinManager.usage().remaining == 1399, "unreflected success counted once");
            SessionStats.spinChange = stopsChange(2401, DAY, now[0]);
            SpinManager.observeCounter(10_001);
            check(SpinManager.usage().used == 1001 && SpinManager.usage().remaining == 1399, "counter sync does not double count");

            // Old observed spins expiring from SessionStats do not freeze subsequent increments after manual reset.
            SessionStats.spinChange = stopsChange(1900, DAY, now[0]);
            SpinManager.observeCounter(10_002);
            check(SpinManager.usage().used == 1002 && SpinManager.usage().remaining == 1398,
                "post-manual spin still increments when old history rolls off");

            // Setting manual 0 when history still holds 2,400 replaces it with 0 / 2,400.
            SessionStats.spinChange = stopsChange(2400, DAY, now[0]);
            check(SpinManager.setManual(0), "manual 0 saved");
            check(SpinManager.usage().used == 0 && SpinManager.usage().remaining == 2400
                && SpinManager.usage().pause.isEmpty(), "manual 0 replaces 2400 history");
            SpinManager.observeCounter(10_003);
            check(SpinManager.usage().used == 1 && SpinManager.usage().remaining == 2399, "spin after manual 0 increments");

            // Setting manual 2,399 reserves last slot on in-flight, releases on failure, hits cap on success.
            check(SpinManager.setManual(2399), "manual 2399 saved");
            check(SpinManager.usage().used == 2399 && SpinManager.usage().remaining == 1
                && SpinManager.usage().pause.isEmpty(), "manual 2399 leaves 1");
            SpinManager.publish("{\"phase\":\"issued\",\"token\":3}");
            check(SpinManager.usage().used == 2400 && SpinManager.usage().remaining == 0
                && !SpinManager.usage().pause.isEmpty(), "in-flight spin reserves last slot");
            SpinManager.publish("{\"phase\":\"result\",\"token\":3,\"success\":false,\"status\":2,\"confirmed\":false}");
            check(SpinManager.usage().used == 2399 && SpinManager.usage().remaining == 1
                && SpinManager.usage().pause.isEmpty(), "one refusal cannot hold spinning");
            SpinManager.publish("{\"phase\":\"issued\",\"token\":4}");
            SpinManager.publish("{\"phase\":\"result\",\"token\":4,\"success\":true,\"status\":1}");
            SessionStats.spinChange = stopsChange(2401, DAY, now[0]);
            SpinManager.observeCounter(10_004);
            check(SpinManager.usage().used == 2400 && SpinManager.usage().remaining == 0
                && SpinManager.usage().pause.contains("2,400-spin cap"), "reflected success hits 2400 once");

            // Manual 2,400 enforces cap immediately.
            check(SpinManager.setManual(2400), "manual 2400 saved");
            check(SpinManager.usage().used == 2400 && SpinManager.usage().remaining == 0
                && SpinManager.usage().pause.contains("2,400-spin cap"), "manual 2400 enforces cap");

            // Manual replacement while a settled success is still awaiting counter sync must not jump on sync.
            check(SpinManager.setManual(1000), "manual 1000 before unreflected sync");
            SpinManager.publish("{\"phase\":\"issued\",\"token\":5}");
            SpinManager.publish("{\"phase\":\"result\",\"token\":5,\"success\":true,\"status\":1}");
            check(SpinManager.usage().used == 1001, "unreflected success shows 1001");
            check(SpinManager.setManual(1000), "manual 1000 covers unreflected success");
            check(SpinManager.usage().used == 1000 && SpinManager.usage().remaining == 1400, "immediate 1000 after override");
            // A brand-new spin issued before the prior spin syncs must not collide on recognizedAt.
            SpinManager.publish("{\"phase\":\"issued\",\"token\":6}");
            SpinManager.publish("{\"phase\":\"result\",\"token\":6,\"success\":true,\"status\":1}");
            SpinManager.observeCounter(10_005); // syncs token 5 only
            check(SpinManager.usage().used == 1001 && SpinManager.usage().remaining == 1399, "token 5 sync does not clear token 6");
            SpinManager.observeCounter(10_006); // syncs token 6
            check(SpinManager.usage().used == 1001 && SpinManager.usage().remaining == 1399, "token 6 sync does not double count");

            // Manual replacement while a spin is in-flight displays exact manual value, then counts only if it succeeds.
            SpinManager.publish("{\"phase\":\"issued\",\"token\":7}");
            check(SpinManager.setManual(1000), "manual 1000 while spin in flight");
            check(SpinManager.usage().used == 1000 && SpinManager.usage().remaining == 1400,
                "manual 1000 shows immediately despite in-flight spin");
            SpinManager.publish("{\"phase\":\"result\",\"token\":7,\"success\":true,\"status\":1}");
            check(SpinManager.usage().used == 1001 && SpinManager.usage().remaining == 1399,
                "in-flight spin that succeeds after override counts +1");
            SpinManager.observeCounter(10_007);
            check(SpinManager.usage().used == 1001 && SpinManager.usage().remaining == 1399,
                "no double count when post-override in-flight spin syncs");

            // Unknown status keeps its reservation until resolved.
            SpinManager.publish("{\"phase\":\"issued\",\"token\":8}");
            SpinManager.publish("{\"phase\":\"result\",\"token\":8,\"success\":false,\"status\":null}");
            check(SpinManager.usage().used == 1002 && SpinManager.usage().remaining == 1398,
                "unknown status keeps reservation");
            SpinManager.publish("{\"phase\":\"result\",\"token\":8,\"success\":false,\"status\":2,\"confirmed\":false}");
            check(SpinManager.usage().used == 1001 && SpinManager.usage().remaining == 1399,
                "resolved failure releases unknown-status reservation");

            // Confirmed refusal pause + enable/disable bypass + background tracking + restart persistence.
            AutomationManager.setActive(true);
            SpinManager.publish("{\"phase\":\"issued\",\"token\":9}");
            SpinManager.publish("{\"phase\":\"result\",\"token\":9,\"success\":false,\"status\":2,\"confirmed\":true}");
            check(SpinManager.usage().pause.contains("result 2"), "confirmed refusal holds below cap");
            check(tokenOf(SpinManager.apply(2)) == HOLD_TOKEN, "enabled Spin Manager sends hold token on pause");

            // Disabling releases refusal pause, keeps manual entry, tracks spins in background, and bypasses cap.
            check(SpinManager.setEnabled(false), "disable Spin Manager");
            check(!SpinManager.enabled() && !SpinManager.usage().enabled, "usage reflects disabled");
            check(SpinManager.manualCount() == 1000, "disabling preserves manual entry");
            check(SpinManager.usage().pause.isEmpty(), "disabling clears Spin Manager pause text");
            check(tokenOf(SpinManager.apply(2)) == 0, "disabling omits spin token so native bypasses hold and pause");

            // Successful spins while disabled still update usage immediately and on re-enable.
            SpinManager.observeCounter(10_010);
            check(SpinManager.usage().used == 1004 && SpinManager.usage().remaining == 1396,
                "background tracking updates usage while disabled");
            // Restart while disabled preserves disabled flag, manual count, tracked counter, and pause state.
            SpinManager.prepare(app);
            check(!SpinManager.enabled() && SpinManager.usage().pause.isEmpty(), "disabled state survives restart");
            check(SpinManager.manualCount() == 1000 && SpinManager.usage().used == 1004 && SpinManager.usage().remaining == 1396,
                "manual count and tracked counter survive restart before first counter read");

            // Other account is completely isolated (defaults enabled, 0 used, no pause).
            AccountProfiles.profile = "other";
            SessionStats.spinChange = null;
            SpinManager.prepare(app);
            check(SpinManager.enabled() && SpinManager.usage().used == 0 && SpinManager.usage().pause.isEmpty(),
                "other account is independent");
            check(SpinManager.setManual(50), "other account manual saved");
            check(tokenOf(SpinManager.apply(2)) > 0 && tokenOf(SpinManager.apply(2)) != HOLD_TOKEN,
                "other account issues normal token");

            // Switch back to default: still disabled, still 1004 used.
            AccountProfiles.profile = "default";
            SessionStats.spinChange = stopsChange(2400, DAY, now[0]);
            SpinManager.prepare(app);
            check(!SpinManager.enabled() && SpinManager.manualCount() == 1000 && SpinManager.usage().used == 1004,
                "default account state isolated from other account");

            // Re-enable within 15 min: pause resumes and usage stays accurate (no reset on toggle).
            check(SpinManager.setEnabled(true), "re-enable Spin Manager");
            check(SpinManager.manualCount() == 1000 && SpinManager.usage().used == 1004,
                "re-enabling keeps manual entry and background spins");
            check(SpinManager.usage().pause.contains("result 2"), "still-active refusal pause resumes on re-enable");
            check(tokenOf(SpinManager.apply(2)) == HOLD_TOKEN, "re-enabled sends hold token during active pause");

            // After 15 min, refusal pause expires while manual entry remains active.
            now[0] += 15 * MIN;
            check(SpinManager.usage().pause.isEmpty(), "refusal pause expires after 15 minutes");
            check(tokenOf(SpinManager.apply(2)) > 0 && tokenOf(SpinManager.apply(2)) != HOLD_TOKEN,
                "normal token issued once refusal pause expires");

            // Crossing cap while disabled bypasses cap until re-enabled.
            check(SpinManager.setEnabled(false), "disable before crossing cap");
            SpinManager.observeCounter(11_500);
            check(SpinManager.usage().used == 2494 && SpinManager.usage().remaining == 0
                && SpinManager.usage().pause.isEmpty(), "disabled bypasses cap while tracking above 2400");
            check(tokenOf(SpinManager.apply(2)) == 0, "disabled sends no token above cap");
            check(SpinManager.setEnabled(true), "re-enable above cap");
            check(SpinManager.usage().pause.contains("2,400-spin cap") && tokenOf(SpinManager.apply(2)) == HOLD_TOKEN,
                "re-enable enforces cap reached while disabled");

            // Rolling 24-hour expiration removes manual override and returns to SessionStats window.
            now[0] += DAY - 15 * MIN - 1;
            check(SpinManager.manualCount() == 1000, "manual entry active just before 24h");
            now[0] += 1;
            SessionStats.spinChange = stopsChange(300, DAY, now[0]);
            check(SpinManager.manualCount() == 0 && SpinManager.usage().used == 300
                && SpinManager.usage().remaining == 2100 && SpinManager.usage().pause.isEmpty(),
                "manual entry expires after 24 hours and resumes rolling SessionStats");

            // Pre-counter manual entry anchors cleanly when the first counter reading arrives.
            AccountProfiles.profile = "fresh";
            SessionStats.spinChange = stopsChange(2400, DAY, now[0]);
            SpinManager.prepare(app);
            check(SpinManager.setManual(1000), "manual 1000 before first counter read");
            check(SpinManager.usage().used == 1000 && SpinManager.usage().remaining == 1400,
                "manual 1000 immediate before first counter read");
            SpinManager.observeCounter(50_000);
            check(SpinManager.usage().used == 1000 && SpinManager.usage().remaining == 1400,
                "first counter read anchors manual baseline without adding history");
            SpinManager.observeCounter(50_002);
            check(SpinManager.usage().used == 1002 && SpinManager.usage().remaining == 1398,
                "spins after anchoring increment cleanly");

            // Counter decrease resets baseline cleanly without freezing increments.
            SpinManager.observeCounter(200);
            check(SpinManager.usage().used == 1000 && SpinManager.usage().remaining == 1400,
                "counter reset re-anchors manual baseline");
            SpinManager.observeCounter(203);
            check(SpinManager.usage().used == 1003 && SpinManager.usage().remaining == 1397,
                "increments continue after counter reset");

            System.out.println("PASS Spin Manager: manual replacement (0/1000/2399/2400), sync dedupe, rolling expiration, enable/disable, pause bypass, isolation and restart persistence");
        } finally {
            AutomationManager.stop();
            SpinManager.clock = originalClock;
        }
    }
}
