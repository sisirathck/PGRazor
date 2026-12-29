package dev.pgrazor;

final class AmAmoledSessionTest {
    public static void main(String[] args) {
        AmAmoledSession first = new AmAmoledSession(10_000_000_000L);
        first.record(0, 900, 90, 18, 6, 9.5); // An older read can still be in the transport queue.
        first.recordCatchDust(100); // Catch dust before baseline is ignored.
        check(first.totals() == null, "waiting for this tap's baseline");
        check(first.elapsedMs(10_000L) == 0, "starts at tap");
        check(first.elapsedMs(11_250L) == 1250, "runs while waiting for telemetry");

        first.record(first.request, 1000, 100, 20, 8, 10.0);
        totals(first, 0, 0, 0, 0, 0.0);
        first.record(0, 1150, 150, 22, 9, 10.25);
        totals(first, 150, 50, 2, 1, 0.25);
        AmAmoledSession.Totals shown = first.totals();
        first.record(0, 1150, 120, 22, 9, 10.25); // Spending keeps earned dust intact.
        first.record(0, 1140, -1, 21, 8, 10.1); // A stale game read and an unavailable wallet.
        first.record(first.request, 1900, 190, 28, 15, 12.0); // A duplicate baseline cannot reset the session.
        check(first.totals() == shown, "unchanged totals reuse the displayed state");
        first.record(0, 1190, 140, 23, 12, 10.5);
        totals(first, 190, 70, 3, 4, 0.5);

        // Instant catch dust shows immediately and is reconciled against the later wallet jump (no double-count).
        first.recordCatchDust(100);
        first.recordCatchDust(125);
        totals(first, 190, 295, 3, 4, 0.5);
        first.record(0, 1290, 365, 25, 12, 10.6); // Wallet rose +225 (matches 100 + 125 pending).
        totals(first, 290, 295, 5, 4, 0.6);
        first.record(0, 1290, 415, 25, 12, 10.6); // Extra +50 from non-catch source (e.g. research/feed).
        totals(first, 290, 345, 5, 4, 0.6);

        AmAmoledSession reopened = new AmAmoledSession(30_000_000_000L);
        reopened.record(first.request, 1200, 170, 24, 13, 11.0);
        reopened.record(0, 1210, 180, 25, 14, 11.2);
        check(reopened.totals() == null, "reopening ignores prior sessions and queued reads");
        reopened.record(reopened.request, 1230, -1, 26, 15, 11.5);
        totals(reopened, 0, -1, 0, 0, 0.0);
        reopened.recordCatchDust(100); // Catch dust credited even when wallet was unavailable.
        totals(reopened, 0, 100, 0, 0, 0.0);
        reopened.record(0, 1235, 220, 26, 16, 11.75); // First valid wallet reading keeps credited catch dust.
        totals(reopened, 5, 100, 0, 1, 0.25);
        reopened.record(0, 1240, 250, 27, 16, 11.9); // Wallet +30 absorbed by pending 100.
        totals(reopened, 10, 100, 1, 1, 0.4);
        check(reopened.elapsedMs(31_500L) == 1500, "reopening starts a new timer");
        totals(first, 290, 345, 5, 4, 0.6);
    }

    private static void totals(AmAmoledSession session, long xp, long dust, long caught, long stops, double km) {
        AmAmoledSession.Totals actual = session.totals();
        check(actual != null && actual.xp == xp && actual.dust == dust
                && actual.caught == caught && actual.stops == stops
                && Math.abs(actual.km - km) < 1e-6, "unexpected session totals: "
                + (actual == null ? "null" : (actual.xp + "," + actual.dust + "," + actual.caught + "," + actual.stops + "," + actual.km)));
    }

    private static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
