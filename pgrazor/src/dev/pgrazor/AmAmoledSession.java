package dev.pgrazor;

/** One tap-scoped view of the game's sampled counters. Writes are serialized by SessionStats. */
final class AmAmoledSession {
    static final class Totals {
        final long xp, dust, caught, stops;
        final double km;

        Totals(long xp, long dust, long caught, long stops, double km) {
            this.xp = xp;
            this.dust = dust;
            this.caught = caught;
            this.stops = stops;
            this.km = km;
        }
    }

    final long request;
    private final boolean recordProfileTotals;
    private final Totals carried;
    private final long startedAtMs;
    private long baseXp, baseCaught, baseStops, lastDust = -1, pendingCatchDust;
    private double baseKm;
    private long lastTickMs = -1;
    private volatile Totals totals;

    AmAmoledSession(long startedAtNanos) {
        this(startedAtNanos, true, 0, null);
    }

    AmAmoledSession(long startedAtNanos, boolean recordProfileTotals, long carriedMs, Totals carried) {
        request = startedAtNanos;
        startedAtMs = startedAtNanos / 1_000_000L - Math.max(0, carriedMs);
        this.recordProfileTotals = recordProfileTotals;
        this.carried = carried;
    }

    long elapsedMs(long nowMs) {
        return Math.max(0, nowMs - startedAtMs);
    }

    Totals totals() {
        return totals;
    }

    Totals dashboardTotals() {
        return add(carried, totals);
    }

    static Totals add(Totals first, Totals second) {
        if (first == null) return second;
        if (second == null) return first;
        long dust = first.dust < 0 && second.dust < 0 ? -1
                : Math.max(0, first.dust) + Math.max(0, second.dust);
        return new Totals(first.xp + second.xp, dust, first.caught + second.caught,
                first.stops + second.stops, first.km + second.km);
    }

    void recordCatchDust(int amount) {
        Totals previous = totals;
        if (amount <= 0 || previous == null) return;
        long currentDust = previous.dust < 0 ? 0 : previous.dust;
        pendingCatchDust += amount;
        totals = new Totals(previous.xp, currentDust + amount, previous.caught, previous.stops, previous.km);
        recordProfileDelta(0, amount, 0, 0, 0.0, 0);
    }

    void record(long baselineRequest, long xp, long dust, long caught, long stops, double km) {
        Totals previous = totals;
        double safeKm = Double.isFinite(km) && km >= 0 ? km : 0;
        if (baselineRequest != 0) {
            if (baselineRequest != request || previous != null) return;
            baseXp = xp;
            lastDust = dust;
            baseCaught = caught;
            baseStops = stops;
            baseKm = safeKm;
            pendingCatchDust = 0;
            totals = new Totals(0, dust < 0 ? -1 : 0, 0, 0, 0);
            return;
        }
        // Wait for the read requested by this tap. A queued reading can predate the tap.
        if (previous == null) return;

        long gainedDust = previous.dust;
        if (dust >= 0) {
            if (lastDust < 0) {
                gainedDust = Math.max(0, gainedDust);
            } else if (dust > lastDust) {
                long delta = dust - lastDust;
                long absorbed = Math.min(pendingCatchDust, delta);
                pendingCatchDust -= absorbed;
                gainedDust += delta - absorbed;
            }
            lastDust = dust;
        }
        // Lifetime counters can briefly lag during a game refresh. Keep credited gains.
        long gainedXp = Math.max(previous.xp, xp - baseXp);
        long gainedCaught = Math.max(previous.caught, caught - baseCaught);
        long gainedStops = Math.max(previous.stops, stops - baseStops);
        double gainedKm = Math.max(previous.km, safeKm - baseKm);
        if (gainedXp != previous.xp || gainedDust != previous.dust || gainedCaught != previous.caught
                || gainedStops != previous.stops || gainedKm != previous.km) {
            totals = new Totals(gainedXp, gainedDust, gainedCaught, gainedStops, gainedKm);
            recordProfileDelta(
                gainedXp - previous.xp,
                Math.max(0, gainedDust - Math.max(0, previous.dust)),
                gainedCaught - previous.caught,
                gainedStops - previous.stops,
                gainedKm - previous.km,
                0);
        }
    }

    void recordElapsedTick(long nowMs) {
        if (lastTickMs < 0) {
            lastTickMs = nowMs;
            return;
        }
        long dt = nowMs - lastTickMs;
        lastTickMs = nowMs;
        if (dt > 0 && dt < 10_000L) {
            recordProfileDelta(0, 0, 0, 0, 0.0, dt);
        }
    }

    private void recordProfileDelta(long dxp, long ddust, long dcaught, long dstops, double dkm, long delapsedMs) {
        if (!recordProfileTotals) return;
        try {
            String id = AccountProfiles.currentId();
            if (id == null || id.isEmpty()) return;
            String label = AccountSwitcher.trainer(id);
            AmProfileStatsStore.recordDelta(id, label, dxp, ddust, dcaught, dstops, dkm, delapsedMs);
        } catch (Throwable ignored) {
            // Host unit tests can run AmAmoledSession without Android AccountProfiles.
        }
    }
}
