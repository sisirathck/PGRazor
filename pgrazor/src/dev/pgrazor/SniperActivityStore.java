package dev.pgrazor;

import android.content.Context;
import android.content.SharedPreferences;

/** Lifetime Sniper activity for the current account, independent of shared settings. */
final class SniperActivityStore {
    private static final String[] KEYS = {"visits", "checked", "shiny", "caught", "missed"};
    private final SharedPreferences preferences;
    private final long[] totals = new long[KEYS.length];

    SniperActivityStore(Context context) {
        preferences = AccountProfiles.preferences(context, "pgrazor-sniper-activity-v1");
        for (int i = 0; i < totals.length; i++) totals[i] = preferences.getLong(KEYS[i], 0);
    }

    // Called under ShundoSniper's lock.
    void record(int index) {
        if (totals[index] < Long.MAX_VALUE) totals[index]++;
        preferences.edit().putLong(KEYS[index], totals[index]).apply();
    }

    int[] counts() {
        int[] counts = new int[totals.length];
        for (int i = 0; i < counts.length; i++) counts[i] = (int) Math.min(Integer.MAX_VALUE, totals[i]);
        return counts;
    }
}
