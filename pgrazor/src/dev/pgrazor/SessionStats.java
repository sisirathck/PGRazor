package dev.pgrazor;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import org.json.JSONObject;

/**
 * Session stats: what the signed-in account gained in the last hour, 24 hours and 7 days. The native side
 * reports the game's lifetime counters about once a minute (see session_stats.cpp); this keeps a rolling
 * history per account in its own preferences file, outside the settings backup. The counters are the
 * account's own, so they include play on other devices between readings.
 */
public final class SessionStats {
    private SessionStats() {}
    private static final Object LOCK = new Object();
    private static final long SAVE_MS = 5 * 60_000L;
    private static final SessionStatsHistory history = new SessionStatsHistory();
    private static SharedPreferences store;
    private static String account = "";
    private static long savedAt;
    private static long version;
    private static boolean dirty;
    private static volatile AmAmoledSession amoled;
    private static final AmManagerRunStats manager = new AmManagerRunStats();
    private static long nativeBaseline;
    private static long lastRequest;

    private static String key() {
        String id = AccountProfiles.currentId();
        return id == null || id.isEmpty() ? "unknown" : id;
    }
    static void prepare(Context context) {
        if (context == null) return;
        synchronized (LOCK) {
            if (store != null) return;
            try { store = context.getApplicationContext().getSharedPreferences("pgrazor-session-stats", Context.MODE_PRIVATE); }
            catch (RuntimeException unavailable) { return; }
            account = "";
            follow(System.currentTimeMillis());
        }
    }
    // Under LOCK: switches to the signed-in account's history.
    private static void follow(long now) {
        String current = key();
        if (current.equals(account)) return;
        manager.observe("", 0, false, SystemClock.elapsedRealtimeNanos());
        closeAmoled(amoled);
        if (store != null && !account.isEmpty() && dirty) store.edit().putString(account, history.save()).apply();
        account = current;
        history.load(store == null ? "" : store.getString(current, ""), now);
        version++;
        dirty = false; savedAt = now;
    }
    /** A native "session-stats" event: the counters read just now. */
    static void publish(String detail) {
        double[] values = new double[SessionStatsHistory.READ_COUNT];
        long baselineRequest;
        try {
            JSONObject o = new JSONObject(detail);
            if (!o.has("xp")) return;
            values[SessionStatsHistory.XP] = o.getDouble("xp");
            values[SessionStatsHistory.CAUGHT] = o.getDouble("caught");
            values[SessionStatsHistory.SEEN] = o.getDouble("seen");
            values[SessionStatsHistory.STOPS] = o.getDouble("stops");
            values[SessionStatsHistory.KM] = o.getDouble("km");
            values[SessionStatsHistory.HATCHED] = o.getDouble("hatched");
            values[SessionStatsHistory.READ_BALANCE] = o.optDouble("dust", -1);
            baselineRequest = o.optLong("amoledBaseline", 0);
        } catch (Exception malformed) { return; }
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            follow(now);
            if (baselineRequest != 0) {
                if (!SessionStatsHistory.validReading(values)) return;
                if (amoled != null) recordCounters(amoled, baselineRequest, values);
                AmAmoledSession segment = manager.segment();
                if (segment != null && segment.request == baselineRequest) {
                    recordCounters(segment, baselineRequest, values);
                    manager.save(SystemClock.elapsedRealtime());
                }
                syncNativeRequest();
                return;
            }
            if (!history.record(now, values)) return;
            if (amoled != null) recordCounters(amoled, 0, values);
            AmAmoledSession segment = manager.segment();
            if (segment != null) {
                AmAmoledSession.Totals previous = segment.totals();
                recordCounters(segment, 0, values);
                if (previous != segment.totals()) manager.save(SystemClock.elapsedRealtime());
            }
            version++;
            dirty = true;
            if (store != null && now - savedAt >= SAVE_MS) { store.edit().putString(account, history.save()).apply(); savedAt = now; dirty = false; }
        }
    }

    private static void recordCounters(AmAmoledSession target, long baselineRequest, double[] values) {
        target.record(baselineRequest, (long) values[SessionStatsHistory.XP],
                (long) values[SessionStatsHistory.READ_BALANCE], (long) values[SessionStatsHistory.CAUGHT],
                (long) values[SessionStatsHistory.STOPS], values[SessionStatsHistory.KM]);
    }

    /** Instant Stardust reward from a confirmed catch response, reconciled against later wallet rises. */
    static void publishCatchDust(int dust) {
        if (dust <= 0) return;
        synchronized (LOCK) {
            if (amoled != null) amoled.recordCatchDust(dust);
            AmAmoledSession segment = manager.segment();
            if (segment != null) segment.recordCatchDust(dust);
        }
    }

    static AmAmoledSession openAmoled(long startedAtNanos, String checkpoint) {
        synchronized (LOCK) {
            follow(System.currentTimeMillis());
            AmAodHandoff saved = AmAodHandoff.decode(checkpoint);
            return amoled = new AmAmoledSession(nextRequest(startedAtNanos), true, saved.elapsedMs, saved.totals);
        }
    }

    static String amoledCheckpoint(long nowMs) {
        synchronized (LOCK) {
            return amoled == null ? "" : AmAodHandoff.encode(amoled.elapsedMs(nowMs), amoled.dashboardTotals());
        }
    }

    static void observeManager(long run, boolean paused, long nowNanos) {
        synchronized (LOCK) {
            follow(System.currentTimeMillis());
            String id = AccountProfiles.verified() ? AccountProfiles.currentId() : "";
            if (manager.observe(id, run, paused, nextRequest(nowNanos)) || nativeBaseline == 0) {
                syncNativeRequest();
            }
        }
    }

    static AmAodHandoff latestManagerRun(String id, long nowMs) {
        if (id == null || id.isEmpty()) return AmAodHandoff.decode("");
        synchronized (LOCK) { return manager.latest(id, nowMs); }
    }

    private static long nextRequest(long nowNanos) {
        lastRequest = Math.max(nowNanos, lastRequest + 1);
        return lastRequest;
    }

    static boolean requestAmoledBaseline(AmAmoledSession session) {
        synchronized (LOCK) { return amoled == session && syncNativeRequest(); }
    }

    // Both consumers share the existing single-request wire. Finish or cancel the current
    // baseline before taking the next one so its native follow-up cannot be misattributed.
    private static boolean syncNativeRequest() {
        AmAmoledSession run = manager.segment();
        long aodPending = amoled != null && amoled.totals() == null ? amoled.request : 0;
        long runPending = run != null && run.totals() == null ? run.request : 0;
        if (nativeBaseline != 0 && (nativeBaseline == aodPending || nativeBaseline == runPending)) return true;
        long next = aodPending != 0 ? aodPending : runPending;
        if (next == 0 && (amoled != null || run != null)) return true;
        if (next == nativeBaseline) return true;
        if (!setNativeAmoledRequest(next)) return false;
        nativeBaseline = next;
        return true;
    }

    static void closeAmoled(AmAmoledSession session) {
        synchronized (LOCK) {
            if (session == null || amoled != session) return;
            amoled = null;
            syncNativeRequest();
        }
    }

    static boolean amoledActive(AmAmoledSession session) { return amoled == session; }
    static boolean amoledOpen() { return amoled != null; }

    private static boolean setNativeAmoledRequest(long request) {
        try {
            NativeCore.setAmoledStatsRequest(request);
            return true;
        } catch (UnsatisfiedLinkError loading) {
            // The Pad can attach before the gameplay library registers its JNI methods.
            return false;
        }
    }
    /** The change over the last {@code windowMs} for the signed-in account, or null before the first reading. */
    static SessionStatsHistory.Change change(long windowMs) {
        synchronized (LOCK) { follow(System.currentTimeMillis()); return history.change(windowMs); }
    }
    /** Increments whenever the active account's readings change. */
    static long version() {
        synchronized (LOCK) { return version; }
    }
    static void flush() {
        synchronized (LOCK) { if (store != null && dirty && !account.isEmpty()) { store.edit().putString(account, history.save()).apply(); savedAt = System.currentTimeMillis(); dirty = false; } }
    }
}
