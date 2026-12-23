package dev.pgrazor;

import java.util.Arrays;

public final class SniperActivityStatsTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        SniperActivityStats stats = new SniperActivityStats(2);
        stats.visits = 222;
        stats.checked = 198;
        stats.shinies = 3;
        stats.caught = 2;
        stats.missed = 23;
        stats.add("previous run");
        int[] snapshot = stats.counts();
        check(snapshot[0] == 222 && snapshot[4] == 23, "old session counts");
        stats.reset();
        check(Arrays.equals(stats.counts(), new int[5]), "new session starts at zero");
        StringBuilder text = new StringBuilder();
        stats.appendRecent(text);
        check(text.length() == 0, "previous activity removed");
        stats.visits++;
        stats.checked++;
        stats.add("current run");
        stats.appendRecent(text);
        check(text.toString().contains("current run") && !text.toString().contains("previous"), "current activity only");
        stats.add("second");
        stats.add("third");
        text.setLength(0);
        stats.appendRecent(text);
        check(text.toString().equals("\\n• third\\n• second"), "recent activity remains bounded");
        check(snapshot[0] == 222, "snapshots remain independent");
        System.out.println("PASS: sniper session counts and activity reset");
    }
}
