package dev.pgrazor;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;

/** Account-local admission and accounting for AM's PokéStop spin lane. */
final class SpinManager {
    static final int CAP = 2400;
    private static final int HOLD_TOKEN = 0x7fff;
    private static final long DAY = SessionStatsHistory.DAY_MS;
    private static final long REFUSAL_PAUSE_MS = 15 * 60_000L;
    private static SharedPreferences store;
    private static final ArrayList<Spin> pending = new ArrayList<>();
    private static int token = 1;
    private static long counter = -1;
    private static long manualAt, pausedUntil;
    private static int manualCount, refusalCode;

    private static final class Spin {
        final int token;
        final long at;
        final long baseline;
        long recognizedAt;
        Spin(int token, long at, long baseline, long recognizedAt) {
            this.token = token;
            this.at = at;
            this.baseline = baseline;
            this.recognizedAt = recognizedAt;
        }
    }

    static synchronized void prepare(Context app) {
        store = AccountProfiles.preferences(app, "pgrazor-spin-manager");
        pending.clear();
        token = 1;
        counter = -1;
        manualAt = store.getLong("manualAt", 0);
        manualCount = store.getInt("manualCount", 0);
        pausedUntil = store.getLong("pausedUntil", 0);
        refusalCode = store.getInt("refusalCode", 0);
        try {
            JSONArray saved = new JSONArray(store.getString("pending", "[]"));
            for (int i = 0; i < saved.length() && i < CAP; i++) {
                JSONArray spin = saved.getJSONArray(i);
                pending.add(new Spin(0, spin.getLong(0), -1, spin.getLong(1)));
            }
        } catch (JSONException malformed) {
            // Retain any valid prefix and continue with the account's observed history.
        }
        prune(System.currentTimeMillis());
    }

    private static void prune(long now) {
        pending.removeIf(spin -> now - spin.at >= DAY);
    }

    private static int manualUsage(long now) { return now - manualAt < DAY ? manualCount : 0; }

    static synchronized boolean setManual(int count) {
        if (store == null || !AccountProfiles.allowed() || count < 0 || count > CAP) return false;
        long now = System.currentTimeMillis();
        if (!store.edit().putInt("manualCount", count).putLong("manualAt", now).commit()) return false;
        manualCount = count;
        manualAt = now;
        return true;
    }

    static synchronized int manualCount() { return manualUsage(System.currentTimeMillis()); }

    static final class Usage {
        final int used, remaining;
        final boolean adaptive;
        final String pause;
        Usage(int used, boolean adaptive, String pause) {
            this.used = used;
            remaining = Math.max(0, CAP - used);
            this.adaptive = adaptive;
            this.pause = pause;
        }
    }

    static synchronized Usage usage() {
        long now = System.currentTimeMillis();
        prune(now);
        SessionStatsHistory.Change observed = SessionStats.spinUsage();
        long count = observed == null ? 0 : (long) observed.get(SessionStatsHistory.STOPS);
        int used = (int) Math.min(Integer.MAX_VALUE, count + pending.size() + manualUsage(now));
        String pause = used >= CAP ? "Paused · 2,400-spin cap reached"
            : now < pausedUntil ? "Paused · result " + refusalCode + " at two PokéStops"
            : "";
        return new Usage(used, observed == null || observed.coveredMs < DAY, pause);
    }

    /** A token allows at most one managed request until Java has counted that request. */
    static synchronized int apply(int options) {
        if ((options & 2) == 0 || !AutomationManager.active()) return options;
        return options | ((usage().pause.isEmpty() ? token : HOLD_TOKEN) << 16);
    }

    static synchronized void observeCounter(long total) {
        if (total < 0) return;
        if (counter >= 0 && total < counter) {
            for (Spin spin : pending) spin.recognizedAt = 0;
            savePending();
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
            long now = System.currentTimeMillis();
            if ("issued".equals(event.optString("phase"))) {
                if (request != token) return;
                prune(now);
                pending.add(new Spin(request, now, counter, 0));
                savePending();
                token = token == HOLD_TOKEN - 1 ? 1 : token + 1;
                return;
            }
            for (int i = pending.size() - 1; i >= 0; i--) {
                Spin spin = pending.get(i);
                if (spin.token != request) continue;
                if (!event.isNull("status")) {
                    if (event.getBoolean("success")) {
                        // Reserve the next game-counter increase for this confirmed success.
                        if (spin.baseline >= 0) {
                            long expected = spin.baseline;
                            for (Spin other : pending) expected = Math.max(expected, other.recognizedAt);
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

    private static void savePending() {
        if (store == null) return;
        JSONArray saved = new JSONArray();
        for (Spin spin : pending) saved.put(new JSONArray().put(spin.at).put(spin.recognizedAt));
        store.edit().putString("pending", saved.toString()).apply();
    }

    private SpinManager() {}
}
