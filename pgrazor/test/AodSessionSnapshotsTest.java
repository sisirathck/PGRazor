package dev.pgrazor;

import android.content.SharedPreferences;
import android.os.SystemClock;
import dev.pgrazor.AutomationManagerPlan.Kind;
import dev.pgrazor.AutomationManagerPlan.Step;
import java.util.List;
import java.util.Properties;
import org.json.JSONArray;
import org.json.JSONObject;

public final class AodSessionSnapshotsTest {
    public static void main(String[] args) throws Exception {
        legacySnapshotLevelFallback();
        rotationKeepsFinalAndLiveGainsSeparate();
        System.out.println("AodSessionSnapshotsTest OK");
    }

    private static void legacySnapshotLevelFallback() throws Exception {
        JSONObject legacy = new JSONObject().put("id", "legacy");
        AccountSwitcher.profiles.put("legacy",
            new AccountProfileStore.Profile("legacy", "Trainer", null, 1L, "", 20));
        assertEq(0, AodSessionSnapshots.Entry.fromJson(legacy).levelForDisplay(),
            "a profile without a verified identity has an unknown level");
        AccountSwitcher.profiles.put("legacy",
            new AccountProfileStore.Profile("legacy", "Trainer", "bound", 1L, "Trainer", 20));
        assertEq(20, AodSessionSnapshots.Entry.fromJson(legacy).levelForDisplay(),
            "old snapshots use the bound profile's last verified level");
        assertEq(18, AodSessionSnapshots.Entry.fromJson(legacy.put("level", 18)).levelForDisplay(),
            "the snapshot's captured level wins over newer profile metadata");
    }

    private static void rotationKeepsFinalAndLiveGainsSeparate() throws Exception {
        SharedPreferences prefs = new SharedPreferences();
        AccountSwitcher.runPrefs = prefs;
        prefs.edit().putBoolean("running", true).putString("order", "first,next")
            .putString("phase", AutomationManagerMultiAccount.PHASE_RUNNING).commit();
        AutomationManagerMultiAccountTest.reloadRun();

        AccountProfiles.profile = "first";
        AccountProfiles.trainerLevel = 18;
        sample(50_000, 1000, 50, 20, 5.0);
        startPlan();
        Control.setPowerMode(1);
        Control.setAodUltraLow(true);
        for (int frame = 0; frame < 5; frame++) {
            SystemClock.now += 200L;
            AutomationManager.tickPlan(false);
        }
        sample(65_000, 5200, 62, 28, 6.4);
        Control.aodCatches.add("{\"caughtId\":\"1\",\"dex\":25,\"iv\":[15,14,13],\"shiny\":true}", 1L);
        Control.aodCatches.addFled("{\"eid\":\"2\",\"dex\":4}", 1L);
        SystemClock.now += 29_000L;
        AutomationManagerMultiAccount.tick();
        checkEntry(AodSessionSnapshots.list().get(0), "first", "Running", 30_000L,
            15_000, 4200, 12, 8, 1.4);
        assertEq(30_000L, persisted(prefs).getJSONObject(0).getLong("elapsedMs"), "live checkpoint");
        assertEq(18, AodSessionSnapshots.list().get(0).levelForDisplay(), "first live level");
        assertEq("interrupted", AodSessionSnapshots.outcomeAfterRestart("first"),
            "an unfinished checkpoint has an interrupted outcome after restart");

        Control.setPowerMode(0);
        Control.setAodUltraLow(false);
        sample(71_000, 6000, 71, 30, 6.5);
        AccountProfiles.trainerLevel = 19;
        SystemClock.now += 30_000L;
        AutomationManager.tickPlan(false);
        assertEq(null, AutomationManager.dashboardSession(), "dashboard torn down before rotation advances");
        Control.quiesceAccounts();
        AutomationManagerMultiAccount.tick();
        String result = AutomationManager.PLAY_TIME_COMPLETE;
        AodSessionSnapshots.Entry first = AodSessionSnapshots.list().get(0);
        checkEntry(first, "first", result, 60_000L, 21_000, 5000, 21, 10, 1.5);
        assertEq(1L, first.fled, "fled preserved");
        assertEq(1L, first.shiny, "shiny preserved");
        assertEq(19, first.levelForDisplay(), "final snapshot captures the level-up");
        assertEq(result, AodSessionSnapshots.outcomeAfterRestart("first"), "terminal outcome survives restart");
        assertEq(false, persisted(prefs).getJSONObject(0).has("catches"), "only aggregate data stored");

        // Use a new preference instance and a fresh profile history, as on a cold account handoff.
        AccountSwitcher.runPrefs = new SharedPreferences();
        AccountSwitcher.runPrefs.edit()
            .putString(AodSessionSnapshots.PREFS_KEY, persisted(prefs).toString()).commit();
        AccountProfiles.profile = "next";
        AccountProfiles.trainerLevel = 22;
        AccountProfiles.confirmed = false;
        SessionStats.snapshotHistory = new SessionStatsHistory();
        startPlan();
        AodSessionSnapshots.Entry waiting = AodSessionSnapshots.list().get(1);
        assertEq(false, waiting.hasStats, "next account starts without a verified reading");
        assertEq(0, waiting.levelForDisplay(), "unverified live level is ignored");
        AccountProfiles.confirmed = true;
        sample(100_000, 200, 18, 2, 0.0);
        AodSessionSnapshots.captureFirstReading();
        sample(123_200, 200, 28, 7, 0.0);
        SystemClock.now += 20_000L;
        List<AodSessionSnapshots.Entry> entries = AodSessionSnapshots.list();
        checkEntry(entries.get(0), "first", result, 60_000L, 21_000, 5000, 21, 10, 1.5);
        checkEntry(entries.get(1), "next", "Running", 20_000L, 23_200, 0, 10, 5, 0.0);
        assertEq(19, entries.get(0).levelForDisplay(), "previous account keeps its saved level after handoff");
        assertEq(22, entries.get(1).levelForDisplay(), "next account displays its own verified level");

        AutomationManager.stop();
        AccountProfiles.profile = "first";
        AccountProfiles.trainerLevel = 20;
        SessionStats.snapshotHistory = new SessionStatsHistory();
        sample(80_000, 7000, 74, 35, 7.0);
        startPlan();
        sample(82_500, 7500, 75, 37, 7.2);
        SystemClock.now += 10_000L;
        checkEntry(AodSessionSnapshots.list().get(0), "first", "Running", 70_000L,
            23_500, 5500, 22, 12, 1.7);
        AutomationManager.stop();
        checkEntry(AodSessionSnapshots.list().get(0), "first", "Plan stopped", 70_000L,
            23_500, 5500, 22, 12, 1.7);
        assertEq(23_200L, AodSessionSnapshots.list().get(1).xp, "next profile stays separate");
        assertEq(20, AodSessionSnapshots.list().get(0).levelForDisplay(), "repeat visit updates the level");
        AodSessionSnapshots.clearRunStore();
        assertEq(0, AodSessionSnapshots.list().size(), "new run clears the prior rotation");
    }

    private static void startPlan() {
        Properties snapshot = new Properties();
        AutomationManagerPlan.write(snapshot, List.of(Step.presetStep("pause", Kind.BREAK, 1, false, null)));
        assertEq(true, AutomationManager.startManagedSnapshot(snapshot, null, 60_000L), "managed plan starts");
    }

    private static void sample(long xp, long dust, long caught, long stops, double km) {
        double[] reading = new double[SessionStatsHistory.READ_COUNT];
        reading[SessionStatsHistory.XP] = xp;
        reading[SessionStatsHistory.CAUGHT] = caught;
        reading[SessionStatsHistory.STOPS] = stops;
        reading[SessionStatsHistory.KM] = km;
        reading[SessionStatsHistory.READ_BALANCE] = dust;
        assertEq(true, SessionStats.snapshotHistory.record(System.currentTimeMillis(), reading), "sample recorded");
    }

    private static JSONArray persisted(SharedPreferences prefs) throws Exception {
        return new JSONArray(prefs.getString(AodSessionSnapshots.PREFS_KEY, "[]"));
    }

    private static void checkEntry(AodSessionSnapshots.Entry entry, String id, String status,
                                  long elapsed, long xp, long dust, long caught, long stops, double km) {
        assertEq(id, entry.accountId, "account");
        assertEq(status, entry.status, id + " status");
        assertEq(elapsed, entry.elapsedMs, id + " elapsed");
        assertEq(true, entry.hasStats, id + " statistics available");
        assertEq(xp, entry.xp, id + " XP");
        assertEq(dust, entry.dust, id + " dust");
        assertEq(caught, entry.caught, id + " caught");
        assertEq(stops, entry.stops, id + " stops");
        assertEq(Math.round(km * 10), Math.round(entry.km * 10), id + " km");
    }

    private static void assertEq(Object expected, Object actual, String label) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(label + ": expected " + expected + " got " + actual);
        }
    }
}
