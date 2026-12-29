package dev.pgrazor;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Device-wide cumulative per-profile totals shown on the AMOLED stats screen across account switches.
 * Persists deltas under {@value #PREFS} so switching accounts retains every profile's totals.
 */
final class AmProfileStatsStore {
    private AmProfileStatsStore() {}

    static final String PREFS = "pgrazor-am-stats-v1";
    private static final String KEY_IDS = "ids";
    private static final Object LOCK = new Object();

    static final class Row {
        final String id;
        final String label;
        final long xp, dust, caught, stops, elapsedMs, runs;
        final double km;

        Row(String id, String label, long xp, long dust, long caught, long stops, double km, long elapsedMs, long runs) {
            this.id = id;
            this.label = label;
            this.xp = xp;
            this.dust = dust;
            this.caught = caught;
            this.stops = stops;
            this.km = km;
            this.elapsedMs = elapsedMs;
            this.runs = runs;
        }
    }

    private static boolean loaded;
    private static final Map<String, long[]> intStats = new LinkedHashMap<>(); // [xp, dust, caught, stops, elapsedMs, runs]
    private static final Map<String, Double> kmStats = new LinkedHashMap<>();
    private static final Map<String, String> labels = new LinkedHashMap<>();

    private static SharedPreferences prefs() {
        return AccountSwitcher.runStore(PREFS);
    }

    private static void loadLocked() {
        if (loaded) return;
        SharedPreferences p = prefs();
        if (p == null) return;
        intStats.clear();
        kmStats.clear();
        labels.clear();
        String rawIds = p.getString(KEY_IDS, "");
        if (rawIds != null && !rawIds.isEmpty()) {
            for (String id : rawIds.split(",")) {
                String clean = id.trim();
                if (clean.isEmpty() || intStats.containsKey(clean)) continue;
                String prefix = "p." + clean + ".";
                intStats.put(clean, new long[]{
                    p.getLong(prefix + "xp", 0L),
                    p.getLong(prefix + "dust", 0L),
                    p.getLong(prefix + "caught", 0L),
                    p.getLong(prefix + "stops", 0L),
                    p.getLong(prefix + "elapsedMs", 0L),
                    p.getLong(prefix + "runs", 0L)
                });
                kmStats.put(clean, Double.longBitsToDouble(p.getLong(prefix + "kmBits", Double.doubleToLongBits(0.0))));
                labels.put(clean, p.getString(prefix + "label", ""));
            }
        }
        loaded = true;
    }

    private static void saveProfileLocked(String id) {
        SharedPreferences p = prefs();
        if (p == null) return;
        long[] vals = intStats.get(id);
        if (vals == null) return;
        String prefix = "p." + id + ".";
        p.edit()
            .putString(KEY_IDS, String.join(",", intStats.keySet()))
            .putLong(prefix + "xp", vals[0])
            .putLong(prefix + "dust", vals[1])
            .putLong(prefix + "caught", vals[2])
            .putLong(prefix + "stops", vals[3])
            .putLong(prefix + "elapsedMs", vals[4])
            .putLong(prefix + "runs", vals[5])
            .putLong(prefix + "kmBits", Double.doubleToLongBits(kmStats.getOrDefault(id, 0.0)))
            .putString(prefix + "label", labels.getOrDefault(id, ""))
            .apply();
    }

    static void recordDelta(String profileId, String label, long dxp, long ddust, long dcaught, long dstops, double dkm, long delapsedMs) {
        if (profileId == null || profileId.isEmpty()) return;
        if (dxp <= 0 && ddust <= 0 && dcaught <= 0 && dstops <= 0 && dkm <= 0.0 && delapsedMs <= 0) return;
        synchronized (LOCK) {
            loadLocked();
            long[] vals = intStats.get(profileId);
            if (vals == null) {
                vals = new long[6];
                intStats.put(profileId, vals);
                kmStats.put(profileId, 0.0);
            }
            if (dxp > 0) vals[0] += dxp;
            if (ddust > 0) vals[1] += ddust;
            if (dcaught > 0) vals[2] += dcaught;
            if (dstops > 0) vals[3] += dstops;
            if (delapsedMs > 0) vals[4] += delapsedMs;
            if (dkm > 0.0 && Double.isFinite(dkm)) {
                kmStats.put(profileId, kmStats.getOrDefault(profileId, 0.0) + dkm);
            }
            if (label != null && !label.isEmpty()) labels.put(profileId, label);
            saveProfileLocked(profileId);
        }
    }

    static void recordCompletedRun(String profileId, String label) {
        if (profileId == null || profileId.isEmpty()) return;
        synchronized (LOCK) {
            loadLocked();
            long[] vals = intStats.get(profileId);
            if (vals == null) {
                vals = new long[6];
                intStats.put(profileId, vals);
                kmStats.put(profileId, 0.0);
            }
            vals[5] += 1L;
            if (label != null && !label.isEmpty()) labels.put(profileId, label);
            saveProfileLocked(profileId);
        }
    }

    static List<Row> snapshot() {
        synchronized (LOCK) {
            loadLocked();
            if (intStats.isEmpty()) return Collections.emptyList();
            List<Row> out = new ArrayList<>(intStats.size());
            for (Map.Entry<String, long[]> e : intStats.entrySet()) {
                String id = e.getKey();
                long[] vals = e.getValue();
                String storedLabel = labels.getOrDefault(id, "");
                String trainer = AccountSwitcher.trainer(id);
                String name = !trainer.isEmpty() ? trainer : (!storedLabel.isEmpty() ? storedLabel : id);
                out.add(new Row(id, name, vals[0], vals[1], vals[2], vals[3], kmStats.getOrDefault(id, 0.0), vals[4], vals[5]));
            }
            return out;
        }
    }

    static void resetAll() {
        synchronized (LOCK) {
            loadLocked();
            intStats.clear();
            kmStats.clear();
            labels.clear();
            SharedPreferences p = prefs();
            if (p != null) p.edit().clear().commit();
        }
    }

    static String shortNumber(long n) {
        if (n >= 1_000_000L) return String.format(Locale.US, "%.1fM", n / 1_000_000.0);
        if (n >= 10_000L) return String.format(Locale.US, "%.1fk", n / 1_000.0);
        return Long.toString(n);
    }
}
