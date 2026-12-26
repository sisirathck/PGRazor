package dev.pgrazor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Pure-Java checks for {@link AodSessionSnapshots}. */
public final class AodSessionSnapshotsTest {
    public static void main(String[] args) {
        roundTripAndCap();
        updateStatusAndMerge();
        formattingChecks();
        malformedJsonIgnored();
        System.out.println("AodSessionSnapshotsTest OK");
    }

    private static void roundTripAndCap() {
        AodSessionSnapshots.Store store = new AodSessionSnapshots.Store();
        List<String> manyCatches = new ArrayList<>();
        for (int i = 0; i < AodSessionSnapshots.MAX_CATCH_DETAILS + 10; i++) {
            manyCatches.add("Mon#" + i + " · 80.0% IV");
        }
        AodSessionSnapshots.Entry a = new AodSessionSnapshots.Entry(
            "id-a", "TrainerA", "done", 125_000L, true,
            15_000L, 4_200L, 12L, 2L, 1L, 8L, 1.4, 1000L, manyCatches);
        AodSessionSnapshots.Entry b = new AodSessionSnapshots.Entry(
            "id-b", "TrainerB", "skipped (cooldown)", 0L, false,
            0L, 0L, 0L, 0L, 0L, 0L, 0.0, 2000L, null);
        store.put(a);
        store.put(b);

        String encoded = store.encode();
        AodSessionSnapshots.Store decoded = new AodSessionSnapshots.Store();
        decoded.load(encoded);
        List<AodSessionSnapshots.Entry> list = decoded.entries();
        assertEq(2, list.size(), "count");
        assertEq("id-a", list.get(0).accountId, "order[0]");
        assertEq("TrainerA", list.get(0).accountName, "name");
        assertEq("done", list.get(0).status, "status");
        assertEq(125_000L, list.get(0).elapsedMs, "elapsed");
        assertEq(15_000L, list.get(0).xp, "xp");
        assertEq(4_200L, list.get(0).dust, "dust");
        assertEq(12L, list.get(0).caught, "caught");
        assertEq(2L, list.get(0).fled, "fled");
        assertEq(1L, list.get(0).shiny, "shiny");
        assertEq(8L, list.get(0).stops, "stops");
        assertTrue(Math.abs(1.4 - list.get(0).km) < 1e-6, "km");
        assertEq(AodSessionSnapshots.MAX_CATCH_DETAILS, list.get(0).catches.size(), "catches capped");
        assertEq("id-b", list.get(1).accountId, "order[1]");
        assertTrue(!list.get(1).hasStats, "b hasStats false");
    }

    private static void updateStatusAndMerge() {
        AodSessionSnapshots.Store store = new AodSessionSnapshots.Store();
        store.put(new AodSessionSnapshots.Entry(
            "id-a", "TrainerA", "Running", 60_000L, true,
            5_000L, 1_000L, 3L, 0L, 0L, 4L, 0.5, 100L,
            Arrays.asList("Pikachu · 91.1% IV")));
        store.updateStatus("id-a", "done", 200L);
        assertEq("done", store.get("id-a").status, "status updated");
        assertEq(5_000L, store.get("id-a").xp, "xp preserved");

        AodSessionSnapshots.Entry liveB = new AodSessionSnapshots.Entry(
            "id-b", "TrainerB", "Running", 15_000L, true,
            2_500L, 500L, 1L, 0L, 0L, 2L, 0.2, 300L, null);
        List<AodSessionSnapshots.Entry> merged = AodSessionSnapshots.Store.merge(store.entries(), liveB);
        assertEq(2, merged.size(), "merged size");
        assertEq("id-b", merged.get(1).accountId, "live appended");

        AodSessionSnapshots.Entry liveA = new AodSessionSnapshots.Entry(
            "id-a", "TrainerA", "Running", 90_000L, true,
            9_000L, 2_000L, 5L, 1L, 0L, 6L, 0.9, 400L, null);
        List<AodSessionSnapshots.Entry> overridden = AodSessionSnapshots.Store.merge(merged, liveA);
        assertEq(2, overridden.size(), "override keeps size");
        assertEq(9_000L, overridden.get(0).xp, "live overrides stored");
    }

    private static void formattingChecks() {
        assertEq("45s", AodSessionSnapshots.formatElapsed(45_000L), "45s");
        assertEq("2m 5s", AodSessionSnapshots.formatElapsed(125_000L), "2m 5s");
        assertEq("1h 2m", AodSessionSnapshots.formatElapsed(3_720_000L), "1h 2m");

        AodSessionSnapshots.Entry withShiny = new AodSessionSnapshots.Entry(
            "id-a", "TrainerA", "done", 125_000L, true,
            1000L, 500L, 4L, 1L, 1L, 3L, 1.2, 100L, null);
        String s = AodSessionSnapshots.formatStatsSummary(withShiny);
        assertTrue(s.contains("+1,000 XP"), "summary xp");
        assertTrue(s.contains("+500 Stardust"), "summary dust");
        assertTrue(s.contains("2m 5s"), "summary elapsed");
        assertTrue(s.contains("★ 1"), "summary shiny");
    }

    private static void malformedJsonIgnored() {
        AodSessionSnapshots.Store store = new AodSessionSnapshots.Store();
        store.load("{not-an-array");
        assertEq(0, store.entries().size(), "bad json cleared");
    }

    private static void assertEq(Object expected, Object actual, String label) {
        if (!expected.equals(actual)) {
            throw new AssertionError(label + ": expected " + expected + " got " + actual);
        }
    }

    private static void assertTrue(boolean cond, String label) {
        if (!cond) throw new AssertionError(label + ": expected true");
    }
}
