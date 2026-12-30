package dev.pgrazor;

/** Native scheduler counters, independent of the Java transport's connection lease. */
final class AodPulse {
    long count, generation, progress;
    boolean seen;
    void reset(long now) { progress = now; count = -1; seen = false; }
    boolean update(long now, long[] health) {
        if (health == null || health.length != 7 || health[0] == 0 || health[1] != 0 || health[2] != 0) {
            count = -1;
            seen = false;
            return false;
        }
        if (count < 0 || generation != health[4] || health[3] < count) seen = false;
        else if (health[3] > count) { progress = now; seen = true; }
        count = health[3];
        generation = health[4];
        return seen && now - progress < 2000;
    }
}
