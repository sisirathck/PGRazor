package dev.pgrazor;

import android.content.SharedPreferences;

/** The latest visit for each profile, independent of whether the AOD is open. Serialized by SessionStats. */
final class AmManagerRunStats {
    private static final String PREFS = "pgrazor-am-latest-visits";
    private String profile = "";
    private long sequence;
    private long elapsedMs;
    private long startedMs;
    private AmAmoledSession.Totals carried;
    private AmAmoledSession segment;

    boolean observe(String id, long run, boolean paused, long nowNanos) {
        long nowMs = nowNanos / 1_000_000L;
        boolean changed = false;
        if (!profile.equals(id) || (run != 0 && sequence != run)) {
            finish(nowMs);
            profile = id;
            sequence = run;
            elapsedMs = 0;
            carried = null;
            changed = true;
        }
        if (run == 0 || paused || id.isEmpty()) return finish(nowMs) || changed;
        if (segment != null) return changed;
        startedMs = nowMs;
        segment = new AmAmoledSession(nowNanos, false, 0, null);
        return true;
    }

    private boolean finish(long nowMs) {
        if (segment == null) return false;
        elapsedMs += Math.max(0, nowMs - startedMs);
        carried = totals();
        segment = null;
        save(nowMs);
        return true;
    }

    AmAmoledSession segment() { return segment; }

    private AmAmoledSession.Totals totals() {
        return AmAmoledSession.add(carried, segment == null ? null : segment.totals());
    }

    void save(long nowMs) {
        if (profile.isEmpty()) return;
        SharedPreferences preferences = AccountSwitcher.runStore(PREFS);
        if (preferences != null) {
            preferences.edit().putString(profile, AmAodHandoff.encode(elapsed(nowMs), totals())).apply();
        }
    }

    private long elapsed(long nowMs) {
        return elapsedMs + (segment == null ? 0 : Math.max(0, nowMs - startedMs));
    }

    AmAodHandoff latest(String id, long nowMs) {
        if (id.equals(profile) && sequence != 0)
            return new AmAodHandoff(elapsed(nowMs), totals());
        SharedPreferences preferences = AccountSwitcher.runStore(PREFS);
        return AmAodHandoff.decode(preferences == null ? "" : preferences.getString(id, ""));
    }
}
