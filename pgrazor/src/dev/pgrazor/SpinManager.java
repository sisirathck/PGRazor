package dev.pgrazor;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Locale;
import java.util.function.LongSupplier;

/** Account-local admission and accounting for AM's PokéStop spin lane. */
final class SpinManager {
    static final int DEFAULT_DAILY_CAP = 1200;
    static final int DEFAULT_WEEKLY_CAP = 7000;
    static final int MIN_LIMIT = 1;
    static final int MAX_DAILY_LIMIT = 10_000;
    static final int MAX_WEEKLY_LIMIT = 50_000;
    private static final int HOLD_TOKEN = 0x7fff;
    private static final long DAY = SessionStatsHistory.DAY_MS;
    private static final long WEEK = SessionStatsHistory.WEEK_MS;
    private static final long REFUSAL_PAUSE_MS = 15 * 60_000L;
    static LongSupplier clock = System::currentTimeMillis;
    private static SharedPreferences store;
    private static final ArrayList<Spin> pending = new ArrayList<>();
    private static int token = 1;
    private static long counter = -1;
    private static boolean enabled = true;
    private static int dailyLimit = DEFAULT_DAILY_CAP;
    private static int weeklyLimit = DEFAULT_WEEKLY_CAP;
    private static long pausedUntil;
    private static int refusalCode;

    private static final ManualWindow daily = new ManualWindow("manual", DAY);
    private static final ManualWindow weekly = new ManualWindow("weeklyManual", WEEK);

    private static final class ManualWindow {
        final String prefix;
        final long windowMs;
        long at, baseline = -1, lastCounter = -1;
        int count;

        ManualWindow(String prefix, long windowMs) {
            this.prefix = prefix;
            this.windowMs = windowMs;
        }

        void load(SharedPreferences prefs) {
            at = prefs.getLong(prefix + "At", 0);
            count = prefs.getInt(prefix + "Count", 0);
            baseline = prefs.getLong(prefix + "Baseline", -1);
            lastCounter = prefs.getLong(prefix + "LastCounter", -1);
        }

        boolean active(long now) {
            return at > 0 && now - at < windowMs;
        }

        int manualCount(long now) {
            return active(now) ? count : 0;
        }

        boolean saveOverride(int value, long now, long currentCounter, ArrayList<Spin> spins) {
            if (store == null) return false;
            long nextBaseline = currentCounter;
            if (nextBaseline >= 0) {
                for (Spin spin : spins) {
                    if (spin.recognizedAt > nextBaseline) nextBaseline = spin.recognizedAt;
                }
            }
            if (!store.edit()
                .putInt(prefix + "Count", value)
                .putLong(prefix + "At", now)
                .putLong(prefix + "Baseline", nextBaseline)
                .putLong(prefix + "LastCounter", currentCounter)
                .commit()) return false;
            count = value;
            at = now;
            baseline = nextBaseline;
            lastCounter = currentCounter;
            return true;
        }

        void saveCounters() {
            if (store == null) return;
            store.edit()
                .putLong(prefix + "Baseline", baseline)
                .putLong(prefix + "LastCounter", lastCounter)
                .apply();
        }

        boolean observeCounter(long total, long now, boolean reset, ArrayList<Spin> spins) {
            if (!active(now)) return false;
            boolean changedPending = false;
            if (reset) {
                baseline = total;
                lastCounter = total;
                saveCounters();
                return false;
            }
            if (baseline < 0) {
                long nextExpected = total;
                for (Spin spin : spins) {
                    if (spin.baseline < 0 && spin.settled && !spin.preManual && spin.recognizedAt == 0) {
                        nextExpected++;
                        spin.recognizedAt = nextExpected;
                        changedPending = true;
                    }
                }
                baseline = total;
                lastCounter = total;
                saveCounters();
            } else if (total > lastCounter) {
                lastCounter = total;
                saveCounters();
            }
            return changedPending;
        }

        int usage(SessionStatsHistory.Change observed, long currentCounter, long now, int activePending) {
            long usedLong;
            if (active(now)) {
                long tracked = currentCounter >= 0 ? currentCounter : lastCounter;
                long sinceManual = baseline >= 0 && tracked >= baseline ? tracked - baseline : 0;
                usedLong = (long) count + sinceManual + activePending;
            } else {
                long obs = observed == null ? 0 : (long) observed.get(SessionStatsHistory.STOPS);
                usedLong = obs + activePending;
            }
            return (int) Math.min(Integer.MAX_VALUE, usedLong);
        }
    }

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

    private static int clampLimit(int value, int min, int max, int fallback) {
        return value < min || value > max ? fallback : value;
    }

    static synchronized void prepare(Context app) {
        store = AccountProfiles.preferences(app, "pgrazor-spin-manager");
        pending.clear();
        token = 1;
        counter = -1;
        enabled = store.getBoolean("enabled", true);
        dailyLimit = clampLimit(store.getInt("dailyLimit", DEFAULT_DAILY_CAP),
            MIN_LIMIT, MAX_DAILY_LIMIT, DEFAULT_DAILY_CAP);
        weeklyLimit = clampLimit(store.getInt("weeklyLimit", DEFAULT_WEEKLY_CAP),
            MIN_LIMIT, MAX_WEEKLY_LIMIT, DEFAULT_WEEKLY_CAP);
        daily.load(store);
        weekly.load(store);
        pausedUntil = store.getLong("pausedUntil", 0);
        refusalCode = store.getInt("refusalCode", 0);
        try {
            JSONArray saved = new JSONArray(store.getString("pending", "[]"));
            for (int i = 0; i < saved.length() && i < MAX_WEEKLY_LIMIT; i++) {
                JSONArray spin = saved.getJSONArray(i);
                pending.add(new Spin(0, spin.getLong(0), -1, spin.getLong(1), true, false));
            }
        } catch (JSONException malformed) {
            // Retain any valid prefix and continue with the account's observed history.
        }
        prune(clock.getAsLong());
    }

    private static void prune(long now) {
        pending.removeIf(spin -> now - spin.at >= WEEK);
    }

    static synchronized boolean enabled() { return enabled; }

    static synchronized boolean setEnabled(boolean value) {
        if (store == null || !AccountProfiles.allowed()) return false;
        if (!store.edit().putBoolean("enabled", value).commit()) return false;
        enabled = value;
        return true;
    }

    static synchronized int dailyLimit() { return dailyLimit; }

    static synchronized boolean setDailyLimit(int limit) {
        if (store == null || !AccountProfiles.allowed() || limit < MIN_LIMIT || limit > MAX_DAILY_LIMIT) return false;
        if (!store.edit().putInt("dailyLimit", limit).commit()) return false;
        dailyLimit = limit;
        return true;
    }

    static synchronized int weeklyLimit() { return weeklyLimit; }

    static synchronized boolean setWeeklyLimit(int limit) {
        if (store == null || !AccountProfiles.allowed() || limit < MIN_LIMIT || limit > MAX_WEEKLY_LIMIT) return false;
        if (!store.edit().putInt("weeklyLimit", limit).commit()) return false;
        weeklyLimit = limit;
        return true;
    }

    static synchronized boolean setManual(int count) {
        if (store == null || !AccountProfiles.allowed() || count < 0 || count > dailyLimit) return false;
        long now = clock.getAsLong();
        if (!daily.saveOverride(count, now, counter, pending)) return false;
        // Already-settled spins are covered by the user's entered total; in-flight spins count only if they succeed.
        pending.removeIf(spin -> spin.settled || spin.token == 0);
        for (Spin spin : pending) spin.preManual = true;
        savePending();
        return true;
    }

    static synchronized boolean setWeeklyManual(int count) {
        if (store == null || !AccountProfiles.allowed() || count < 0 || count > weeklyLimit) return false;
        long now = clock.getAsLong();
        return weekly.saveOverride(count, now, counter, pending);
    }

    static synchronized int manualCount() { return daily.manualCount(clock.getAsLong()); }

    static synchronized int weeklyManualCount() { return weekly.manualCount(clock.getAsLong()); }

    static final class Usage {
        final int used, remaining, dailyLimit;
        final int weeklyUsed, weeklyRemaining, weeklyLimit;
        final boolean adaptive, weeklyAdaptive, enabled;
        final String pause;
        Usage(int used, int dailyLimit, int weeklyUsed, int weeklyLimit,
              boolean adaptive, boolean weeklyAdaptive, boolean enabled, String pause) {
            this.used = used;
            this.dailyLimit = dailyLimit;
            this.remaining = Math.max(0, dailyLimit - used);
            this.weeklyUsed = weeklyUsed;
            this.weeklyLimit = weeklyLimit;
            this.weeklyRemaining = Math.max(0, weeklyLimit - weeklyUsed);
            this.adaptive = adaptive;
            this.weeklyAdaptive = weeklyAdaptive;
            this.enabled = enabled;
            this.pause = pause;
        }
    }

    static synchronized Usage usage() {
        long now = clock.getAsLong();
        prune(now);
        SessionStatsHistory.Change observedDay = SessionStats.spinUsage(DAY);
        SessionStatsHistory.Change observedWeek = SessionStats.spinUsage(WEEK);
        int activePending = 0;
        for (Spin spin : pending) if (!spin.preManual) activePending++;
        int used = daily.usage(observedDay, counter, now, activePending);
        int weeklyUsed = weekly.usage(observedWeek, counter, now, activePending);
        String pause = !enabled ? ""
            : used >= dailyLimit ? String.format(Locale.US, "Paused · %,d-spin 24h cap reached", dailyLimit)
            : weeklyUsed >= weeklyLimit ? String.format(Locale.US, "Paused · %,d-spin 7d cap reached", weeklyLimit)
            : now < pausedUntil ? "Paused · result " + refusalCode + " at two PokéStops"
            : "";
        return new Usage(used, dailyLimit, weeklyUsed, weeklyLimit,
            observedDay == null || observedDay.coveredMs < DAY,
            observedWeek == null || observedWeek.coveredMs < WEEK,
            enabled, pause);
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
            || (counter < 0 && daily.active(now) && daily.lastCounter >= 0 && total < daily.lastCounter)
            || (counter < 0 && weekly.active(now) && weekly.lastCounter >= 0 && total < weekly.lastCounter);
        if (reset) {
            for (Spin spin : pending) spin.recognizedAt = 0;
            savePending();
        }
        boolean changedPending = daily.observeCounter(total, now, reset, pending);
        changedPending |= weekly.observeCounter(total, now, reset, pending);
        if (changedPending) savePending();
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
                            if (daily.active(now) && daily.baseline > expected) expected = daily.baseline;
                            if (weekly.active(now) && weekly.baseline > expected) expected = weekly.baseline;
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
        for (Spin spin : pending) {
            if (spin.preManual) continue;
            saved.put(new JSONArray().put(spin.at).put(spin.recognizedAt));
        }
        store.edit().putString("pending", saved.toString()).apply();
    }

    private SpinManager() {}
}
