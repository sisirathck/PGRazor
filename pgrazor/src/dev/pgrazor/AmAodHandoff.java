package dev.pgrazor;

/** Counter checkpoint carried only by a verified rotation handoff. */
final class AmAodHandoff {
    final long elapsedMs;
    final AmAmoledSession.Totals totals;

    AmAodHandoff(long elapsedMs, AmAmoledSession.Totals totals) {
        this.elapsedMs = elapsedMs;
        this.totals = totals;
    }

    static String encode(long elapsedMs, AmAmoledSession.Totals value) {
        if (value == null) return Long.toString(elapsedMs);
        return elapsedMs + "," + value.xp + "," + value.dust + "," + value.caught + ","
                + value.stops + "," + value.km;
    }

    static AmAodHandoff decode(String raw) {
        if (raw == null || raw.isEmpty()) return new AmAodHandoff(0, null);
        try {
            String[] fields = raw.split(",", -1);
            long time = Long.parseLong(fields[0]);
            if (time < 0) return new AmAodHandoff(0, null);
            if (fields.length == 1) return new AmAodHandoff(time, null);
            if (fields.length == 6) {
                long xp = Long.parseLong(fields[1]);
                long dust = Long.parseLong(fields[2]);
                long catches = Long.parseLong(fields[3]);
                long stops = Long.parseLong(fields[4]);
                double km = Double.parseDouble(fields[5]);
                if (xp >= 0 && dust >= -1 && catches >= 0 && stops >= 0 && Double.isFinite(km) && km >= 0)
                    return new AmAodHandoff(time, new AmAmoledSession.Totals(xp, dust, catches, stops, km));
            }
        } catch (NumberFormatException invalid) {
            // A malformed checkpoint cannot affect the new account's baseline.
        }
        return new AmAodHandoff(0, null);
    }
}
