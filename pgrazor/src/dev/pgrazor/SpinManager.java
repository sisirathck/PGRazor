package dev.pgrazor;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.function.LongSupplier;

/** Account-local admission and accounting for AM's PokéStop spin lane. */
final class SpinManager {
    static final int CAP = 2400;
    private static final int HOLD_TOKEN = 0x7fff;
    private static final long DAY = SessionStatsHistory.DAY_MS;
    private static final long REFUSAL_PAUSE_MS = 15 * 60_000L;
    static LongSupplier clock = System::currentTimeMillis;
    private static SharedPreferences store;
    private static final ArrayList<Spin> pending = new ArrayList<>();
    private static int token = 1;
    private static long counter = -1;
    private static boolean enabled = true;
    private static long manualAt, pausedUntil;
    private static long manualBaseline = -1, manualLastCounter = -1;
    private static int manualCount, refusalCode;

    private static final class Spin {
        final int token;
        final long at;
        final long baseline;
        long recognizedAt;
        boolean settled;
        boolean preManual;
        Spin(int token, long at, long baseline, long recognizedAt, boolean settled, boolean preManual) {
            this.token = token;
            this.at = at;
            this.baseline = baseline;
            this.recognizedAt = recognizedAt;
            this.settled = settled;
            this.preManual = preManual;
        }
    }

    static synchronized void prepare(Context app) {
        store = AccountProfiles.preferences(app, "pgrazor-spin-manager");
        pending.clear();
        token = 1;
        counter = -1;
        enabled = store.getBoolean("enabled", true);
        manualAt = store.getLong("manualAt", 0);
        manualCount = store.getInt("manualCount", 0);
        manualBaseline = store.getLong("manualBaseline", -1);
        manualLastCounter = store.getLong("manualLastCounter", -1);
        pausedUntil = store.getLong("pausedUntil", 0);
        refusalCode = store.getInt("refusalCode", 0);
        try {
            JSONArray saved = new JSONArray(store.getString("pending", "[]"));
            for (int i = 0; i < saved.length() && i < CAP; i++) {
                JSONArray spin = saved.getJSONArray(i);
                pending.add(new Spin(0, spin.getLong(0), -1, spin.getLong(1), true, false));
            }
        } catch (JSONException malformed) {
            // Retain any valid prefix and continue with the account's observed history.
        }
        prune(clock.getAsLong());
    }

    private static void prune(long now) {
        pending.removeIf(spin -> now - spin.at >= DAY);
    }

    private static boolean manualActive(long now) { return manualAt > 0 && now - manualAt < DAY; }

    private static int manualUsage(long now) { return manualActive(now) ? manualCount : 0; }

    static synchronized boolean enabled() { return enabled; }

    static synchronized boolean setEnabled(boolean value) {
        if (store == null || !AccountProfiles.allowed()) return false;
        if (!store.edit().putBoolean("enabled", value).commit()) return false;
        enabled = value;
        return true;
    }

    static synchronized boolean setManual(int count) {
        if (store == null || !AccountProfiles.allowed() || count < 0 || count > CAP) return false;
        long now = clock.getAsLong();
        long baseline = counter;
        if (baseline >= 0) {
            for (Spin spin : pending) {
                if (spin.recognizedAt > baseline) baseline = spin.recognizedAt;
            }
        }
        long lastCounter = counter;
        if (!store.edit()
            .putInt("manualCount", count)
            .putLong("manualAt", now)
            .putLong("manualBaseline", baseline)
            .putLong("manualLastCounter", lastCounter)
            .commit()) return false;
        manualCount = count;
        manualAt = now;
        manualBaseline = baseline;
        manualLastCounter = lastCounter;
        // Already-settled spins are covered by the user's entered total; in-flight spins count only if they succeed.
        pending.removeIf(spin -> spin.settled || spin.token == 0);
        for (Spin spin : pending) spin.preManual = true;
        savePending();
        return true;
    }

    static synchronized int manualCount() { return manualUsage(clock.getAsLong()); }

    static final class Usage {
        final int used, remaining;
        final boolean adaptive, enabled;
        final String pause;
        Usage(int used, boolean adaptive, boolean enabled, String pause) {
            this.used = used;
            remaining = Math.max(0, CAP - used);
            this.adaptive = adaptive;
            this.enabled = enabled;
            this.pause = pause;
        }
    }

    static synchronized Usage usage() {
        long now = clock.getAsLong();
        prune(now);
        SessionStatsHistory.Change observed = SessionStats.spinUsage();
        long count = observed == null ? 0 : (long) observed.get(SessionStatsHistory.STOPS);
        int activePending = 0;
        for (Spin spin : pending) if (!spin.preManual) activePending++;
        long usedLong;
        if (manualActive(now)) {
            long tracked = counter >= 0 ? counter : manualLastCounter;
            long sinceManual = manualBaseline >= 0 && tracked >= manualBaseline
                ? tracked - manualBaseline : 0;
            usedLong = (long) manualCount + sinceManual + activePending;
        } else {
            usedLong = count + activePending;
        }
        int used = (int) Math.min(Integer.MAX_VALUE, usedLong);
        String pause = !enabled ? ""
            : used >= CAP ? "Paused · 2,400-spin cap reached"
            : now < pausedUntil ? "Paused · result " + refusalCode + " at two PokéStops"
            : "";
        return new Usage(used, observed == null || observed.coveredMs < DAY, enabled, pause);
    }

    /** A token allows at most one managed request until Java has counted that request. */
    static synchronized int apply(int options) {
        if (!enabled || (options & 2) == 0 || !AutomationManager.active()) return options;
        return options | ((usage().pause.isEmpty() ? token : HOLD_TOKEN) << 16);
    }

    static synchronized void observeCounter(long total) {
        if (total < 0) return;
        long now = clock.getAsLong();
        boolean reset = (counter >= 0 && total < counter)
            || (counter < 0 && manualActive(now) && manualLastCounter >= 0 && total < manualLastCounter);
        if (reset) {
            for (Spin spin : pending) spin.recognizedAt = 0;
            savePending();
            if (manualActive(now)) {
                manualBaseline = total;
                manualLastCounter = total;
                saveManualCounters();
            }
        } else if (manualActive(now)) {
            if (manualBaseline < 0) {
                long nextExpected = total;
                boolean changedPending = false;
                for (Spin spin : pending) {
                    if (spin.baseline < 0 && spin.settled && !spin.preManual && spin.recognizedAt == 0) {
                        nextExpected++;
                        spin.recognizedAt = nextExpected;
                        changedPending = true;
                    }
                }
                manualBaseline = total;
                manualLastCounter = total;
                saveManualCounters();
                if (changedPending) savePending();
            } else if (total > manualLastCounter) {
                manualLastCounter = total;
                saveManualCounters();
            }
        }
        counter = total;
        if (pending.removeIf(spin -> spin.recognizedAt > 0 && spin.recognizedAt <= counter)) {
            SessionStats.flush();
            savePending();
        }
    }

    static synchronized void publish(String detail) {
        if (!AccountProfiles.allowed()) return;
        try {
            JSONObject event = new JSONObject(detail);
            int request = event.getInt("token");
            long now = clock.getAsLong();
            if ("issued".equals(event.optString("phase"))) {
                if (request != token) return;
                prune(now);
                pending.add(new Spin(request, now, counter, 0, false, false));
                savePending();
                token = token == HOLD_TOKEN - 1 ? 1 : token + 1;
                return;
            }
            for (int i = pending.size() - 1; i >= 0; i--) {
                Spin spin = pending.get(i);
                if (spin.token != request) continue;
                if (!event.isNull("status")) {
                    if (event.getBoolean("success")) {
                        spin.settled = true;
                        spin.preManual = false;
                        // Reserve the next game-counter increase for this confirmed success.
                        if (spin.baseline >= 0) {
                            long expected = spin.baseline;
                            for (Spin other : pending) expected = Math.max(expected, other.recognizedAt);
                            if (manualActive(now) && manualBaseline > expected) expected = manualBaseline;
                            spin.recognizedAt = expected + 1;
                            if (counter >= spin.recognizedAt) {
                                SessionStats.flush();
                                pending.remove(i);
                            }
                        }
                    } else {
                        pending.remove(i);
                    }
                }
                savePending();
                break;
            }
            if (event.optBoolean("confirmed")) {
                refusalCode = event.getInt("status");
                pausedUntil = now + REFUSAL_PAUSE_MS;
                if (store != null) store.edit().putInt("refusalCode", refusalCode)
                    .putLong("pausedUntil", pausedUntil).apply();
            }
        } catch (JSONException ignored) {
            // A malformed outcome cannot release an already counted request.
        }
    }

    private static void saveManualCounters() {
        if (store == null) return;
        store.edit()
            .putLong("manualBaseline", manualBaseline)
            .putLong("manualLastCounter", manualLastCounter)
            .apply();
    }

    private static void savePending() {
        if (store == null) return;
        JSONArray saved = new JSONArray();
        for (Spin spin : pending) {
            if (spin.preManual) continue;
            saved.put(new JSONArray().put(spin.at).put(spin.recognizedAt));
        }
        store.edit().putString("pending", saved.toString()).apply();
    }

    private SpinManager() {}
}
