package dev.pgrazor;

import android.content.SharedPreferences;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Per-profile gains for the current rotation. Only the managed plan owns the live visit. */
final class AodSessionSnapshots {
    private AodSessionSnapshots() {}

    static final String PREFS_KEY = "sessionSnapshots";
    private static final long SAVE_INTERVAL_MS = 15_000L;
    private static final Object LOCK = new Object();
    private static Visit visit;

    static final class Entry {
        final String accountId, accountName, status;
        final int trainerLevel;
        final long elapsedMs, xp, dust, caught, fled, shiny, stops;
        final boolean hasStats;
        final double km;

        Entry(String id, String name, int trainerLevel, String status, long elapsedMs, boolean hasStats,
              long xp, long dust, long caught, long fled, long shiny, long stops, double km) {
            this.accountId = id;
            this.accountName = name;
            this.trainerLevel = validLevel(trainerLevel);
            this.status = status;
            this.elapsedMs = elapsedMs;
            this.hasStats = hasStats;
            this.xp = xp;
            this.dust = dust;
            this.caught = caught;
            this.fled = fled;
            this.shiny = shiny;
            this.stops = stops;
            this.km = km;
        }

        Entry withStatus(String outcome) {
            return new Entry(accountId, accountName, trainerLevel, outcome, elapsedMs, hasStats, xp, dust, caught,
                fled, shiny, stops, km);
        }

        Entry plus(Entry previous) {
            if (previous == null) return this;
            int level = trainerLevel > 0 ? trainerLevel : previous.trainerLevel;
            return new Entry(accountId, accountName, level, status, previous.elapsedMs + elapsedMs,
                previous.hasStats && hasStats, previous.xp + xp, previous.dust + dust,
                previous.caught + caught, previous.fled + fled, previous.shiny + shiny,
                previous.stops + stops, previous.km + km);
        }

        JSONObject toJson() throws JSONException {
            return new JSONObject().put("id", accountId).put("name", accountName)
                .put("level", trainerLevel).put("status", status)
                .put("elapsedMs", elapsedMs).put("hasStats", hasStats).put("xp", xp).put("dust", dust)
                .put("caught", caught).put("fled", fled).put("shiny", shiny).put("stops", stops).put("km", km);
        }

        static Entry fromJson(JSONObject o) {
            if (o == null) return null;
            String id = o.optString("id", "").trim();
            if (id.isEmpty()) return null;
            return new Entry(id, o.optString("name", "Account"), o.optInt("level", 0),
                o.optString("status", "Running"),
                o.optLong("elapsedMs", 0L), o.optBoolean("hasStats", false), o.optLong("xp", 0L),
                o.optLong("dust", 0L), o.optLong("caught", 0L), o.optLong("fled", 0L),
                o.optLong("shiny", 0L), o.optLong("stops", 0L), o.optDouble("km", 0.0));
        }

        int levelForDisplay() {
            return trainerLevel > 0 ? trainerLevel : savedLevel(accountId);
        }
    }

    static final class RotationRow {
        final Entry entry;
        final String status;
        final int completedTurns;
        final boolean current, hasSnapshot;

        RotationRow(String id, Entry entry, String status, int completedTurns, boolean current) {
            this.hasSnapshot = entry != null;
            this.entry = hasSnapshot ? entry : new Entry(id, accountDisplayName(id), savedLevel(id),
                status, 0L, false, 0L, 0L, 0L, 0L, 0L, 0L, 0.0);
            this.status = status;
            this.completedTurns = completedTurns;
            this.current = current;
        }
    }

    private static final class Visit {
        final AutomationManager.DashboardSession session;
        final Entry previous;
        final long started = SystemClock.elapsedRealtime();
        long savedAt = started;
        double[] baseline = SessionStats.snapshotObserved();

        Visit(AutomationManager.DashboardSession session, Entry previous) {
            this.session = session;
            this.previous = previous;
        }

        Entry capture(String status) {
            return captureCurrent(session.account, SystemClock.elapsedRealtime() - started, baseline, status)
                .plus(previous);
        }
    }

    static String accountDisplayName(String accountId) {
        if (accountId == null || accountId.isEmpty()) return "Account";
        AccountProfileStore.Profile p = AccountSwitcher.profile(accountId);
        if (p != null) {
            if (p.trainer != null && !p.trainer.isEmpty()) return p.trainer;
            if (p.label != null && !p.label.isEmpty()) return p.label;
        }
        String status = AccountProfiles.status();
        if (accountId.equals(AccountProfiles.currentId()) && status != null && !status.isEmpty()
                && !status.startsWith("Waiting") && !status.startsWith("Restoring")
                && !status.startsWith("Signed out") && !status.startsWith("Account ")) {
            return status;
        }
        return "default".equals(accountId) ? "Default" : "Account";
    }

    static Entry captureCurrent(String id, long elapsed, double[] baseline, String status) {
        SessionStatsHistory.Change change = SessionStats.since(baseline);
        long xp = change == null ? 0L : Math.max(0L, Math.round(change.get(SessionStatsHistory.XP)));
        long dust = change == null ? 0L : Math.max(0L, Math.round(change.get(SessionStatsHistory.DUST)));
        long statsCaught = change == null ? 0L : Math.max(0L, Math.round(change.get(SessionStatsHistory.CAUGHT)));
        long stops = change == null ? 0L : Math.max(0L, Math.round(change.get(SessionStatsHistory.STOPS)));
        double km = change == null ? 0.0 : Math.max(0.0, change.get(SessionStatsHistory.KM));
        AodCatches.Snapshot rows = new AodCatches.Snapshot(Control.aodCatches);
        long shiny = 0L;
        for (AodCatches.Notice n : rows.kept) {
            if (n.shiny) shiny++;
        }
        return new Entry(id, accountDisplayName(id), currentLevel(id), status, Math.max(0L, elapsed), change != null,
            xp, dust, Math.max(rows.caught, statsCaught), rows.escaped.length, shiny, stops, km);
    }

    private static int currentLevel(String accountId) {
        if (accountId.equals(AccountProfiles.currentId()) && AccountProfiles.verified()) {
            int level = validLevel(AccountProfiles.currentLevel());
            if (level > 0) return level;
        }
        return savedLevel(accountId);
    }

    private static int savedLevel(String accountId) {
        AccountProfileStore.Profile profile = AccountSwitcher.profile(accountId);
        return profile != null && profile.bound() ? validLevel(profile.level) : 0;
    }

    private static int validLevel(int level) {
        return level >= 1 && level <= AccountProfileStore.MAX_LEVEL ? level : 0;
    }

    static void begin(AutomationManager.DashboardSession session) {
        synchronized (LOCK) {
            SharedPreferences prefs = prefs();
            LinkedHashMap<String, Entry> entries = read(prefs);
            visit = new Visit(session, entries.get(session.account));
            entries.put(session.account, visit.capture("Running"));
            write(prefs, entries, true);
        }
    }

    static void captureFirstReading() {
        synchronized (LOCK) {
            if (isCurrentVisit() && visit.baseline == null) visit.baseline = SessionStats.snapshotObserved();
        }
    }

    static void checkpoint() {
        synchronized (LOCK) {
            if (!isCurrentVisit()) return;
            long now = SystemClock.elapsedRealtime();
            if (now - visit.savedAt < SAVE_INTERVAL_MS) return;
            store(visit.capture("Running"), false);
            visit.savedAt = now;
        }
    }

    static void finish(AutomationManager.DashboardSession session, String outcome) {
        synchronized (LOCK) {
            if (visit == null || visit.session != session) return;
            if (isCurrentVisit()) store(visit.capture(outcome), true);
            visit = null;
        }
    }

    /** The runner can refine a terminal outcome after teardown or an interrupted process. */
    static void updateOutcome(String accountId, String outcome) {
        synchronized (LOCK) {
            SharedPreferences prefs = prefs();
            LinkedHashMap<String, Entry> entries = read(prefs);
            Entry entry = entries.get(accountId);
            if (entry == null || outcome.equals(entry.status)) return;
            entries.put(accountId, entry.withStatus(outcome));
            write(prefs, entries, true);
        }
    }

    static String outcomeAfterRestart(String accountId) {
        synchronized (LOCK) {
            Entry entry = read(prefs()).get(accountId);
            if (entry == null || "Running".equals(entry.status) || "Active".equals(entry.status)
                    || "AMOLED active".equals(entry.status)) return "interrupted";
            return entry.status;
        }
    }

    static void clearRunStore() {
        synchronized (LOCK) {
            visit = null;
            SharedPreferences prefs = prefs();
            if (prefs != null) prefs.edit().remove(PREFS_KEY).commit();
        }
    }

    static List<Entry> list() {
        synchronized (LOCK) {
            LinkedHashMap<String, Entry> entries = read(prefs());
            if (isCurrentVisit()) entries.put(visit.session.account, visit.capture("Running"));
            return new ArrayList<>(entries.values());
        }
    }

    private static boolean isCurrentVisit() {
        return visit != null && visit.session.account.equals(AccountProfiles.currentId());
    }

    private static SharedPreferences prefs() {
        return AccountSwitcher.runStore(AutomationManagerMultiAccount.PREFS);
    }

    private static LinkedHashMap<String, Entry> read(SharedPreferences prefs) {
        LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();
        if (prefs == null) return entries;
        try {
            JSONArray array = new JSONArray(prefs.getString(PREFS_KEY, "[]"));
            for (int i = 0; i < array.length() && entries.size() < AccountProfileStore.MAX_PROFILES; i++) {
                Entry entry = Entry.fromJson(array.optJSONObject(i));
                if (entry != null) entries.put(entry.accountId, entry);
            }
        } catch (JSONException ignored) {}
        return entries;
    }

    private static void store(Entry entry, boolean blocking) {
        SharedPreferences prefs = prefs();
        LinkedHashMap<String, Entry> entries = read(prefs);
        entries.put(entry.accountId, entry);
        write(prefs, entries, blocking);
    }

    private static void write(SharedPreferences prefs, LinkedHashMap<String, Entry> entries, boolean blocking) {
        if (prefs == null) return;
        JSONArray array = new JSONArray();
        try {
            for (Entry entry : entries.values()) array.put(entry.toJson());
        } catch (JSONException error) {
            android.util.Log.w("PGRazor", "Could not encode session snapshots");
            return;
        }
        SharedPreferences.Editor edit = prefs.edit().putString(PREFS_KEY, array.toString());
        if (blocking) {
            if (!edit.commit()) android.util.Log.w("PGRazor", "Could not save session snapshots");
        } else {
            edit.apply();
        }
    }

    static String formatElapsed(long elapsedMs) {
        long totalSec = Math.max(0L, elapsedMs) / 1000L;
        long h = totalSec / 3600L;
        long m = (totalSec % 3600L) / 60L;
        long s = totalSec % 60L;
        if (h > 0) return h + "h " + m + "m";
        if (m > 0) return m + "m " + s + "s";
        return s + "s";
    }

}
