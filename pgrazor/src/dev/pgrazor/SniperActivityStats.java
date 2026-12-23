package dev.pgrazor;

import java.util.ArrayDeque;

/** Activity shown by both dashboards. Access is serialized by ShundoSniper's lock. */
final class SniperActivityStats {
    int visits, checked, shinies, caught, missed;
    private final ArrayDeque<String> recent = new ArrayDeque<>();
    private final int limit;

    SniperActivityStats(int limit) { this.limit = limit; }

    void reset() {
        visits = checked = shinies = caught = missed = 0;
        recent.clear();
    }

    void add(String line) {
        recent.addFirst(line);
        while (recent.size() > limit) recent.removeLast();
    }

    int[] counts() { return new int[]{visits, checked, shinies, caught, missed}; }

    void appendRecent(StringBuilder text) {
        for (String line : recent) text.append("\\n• ").append(line);
    }
}
