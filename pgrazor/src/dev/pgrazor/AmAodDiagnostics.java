package dev.pgrazor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Bounded history of observed dashboard states. A manual check only rereads game telemetry. */
final class AmAodDiagnostics {
    enum State {
        IDLE("Manager idle"), PAUSED("Manager paused"), ROTATING("Profile handoff"),
        READY("Map ready"), OTHER_SCREEN("Game off map"), LOADING("Map loading"),
        MAP_WAIT("Map unavailable"), CONNECTION("Adapter connection lost"),
        SUPPORT("Waiting for automation support"), SCHEDULER("Game scheduler stalled"), CATCH_ONLY("Spins on hold"),
        WALK_WAIT("Waiting for nearby PokéStops");

        final String label;
        State(String label) { this.label = label; }

        boolean attention() {
            switch (this) {
                case MAP_WAIT: case CONNECTION: case SUPPORT: case SCHEDULER: case CATCH_ONLY: case WALK_WAIT:
                    return true;
                default:
                    return false;
            }
        }
    }

    static final class Entry {
        final long time;
        final String detail;

        Entry(long time, String detail) {
            this.time = time;
            this.detail = detail;
        }
    }

    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    private State state;
    private long stateSince;
    private long mapMissingSince = -1;
    private Entry lastSuccess;
    private String lastActivity = "";
    private long caught = -1, stops = -1;

    State observe(long now, long wall, boolean active, boolean paused, boolean rotating,
                  boolean connected, boolean supported, boolean mapReady, boolean mapSeen,
                  boolean otherScreen, boolean catchOnly, boolean walkWaiting, boolean schedulerStalled) {
        boolean missing = active && !paused && connected && supported && !mapReady && !otherScreen;
        if (!missing) mapMissingSince = -1;
        else if (mapMissingSince < 0) mapMissingSince = now;
        State next;
        if ((active || rotating) && !connected) next = State.CONNECTION;
        else if (paused) next = State.PAUSED;
        else if (!active && rotating) next = State.ROTATING;
        else if (!active) next = State.IDLE;
        else if (schedulerStalled) next = State.SCHEDULER;
        else if (!supported) next = State.SUPPORT;
        else if (otherScreen) next = State.OTHER_SCREEN;
        else if (missing && now - mapMissingSince >= 10_000L) next = State.MAP_WAIT;
        else if (missing) next = mapSeen ? State.OTHER_SCREEN : State.LOADING;
        else if (catchOnly) next = State.CATCH_ONLY;
        else if (walkWaiting) next = State.WALK_WAIT;
        else next = State.READY;
        if (next != state) {
            add(wall, next.label);
            state = next;
            stateSince = now;
        }
        return state;
    }

    void activity(long wall, String label) {
        if (label.equals(lastActivity)) return;
        lastActivity = label;
        if (!label.isEmpty()) add(wall, label);
    }

    void outcome(long wall, long newCaught, long newStops) {
        long catchGain = caught < 0 ? 0 : newCaught - caught;
        long spinGain = stops < 0 ? 0 : newStops - stops;
        caught = newCaught;
        stops = newStops;
        if (catchGain <= 0 && spinGain <= 0) return;
        String result = catchGain > 0 ? "+" + catchGain + " caught" : "";
        if (spinGain > 0) result += (result.isEmpty() ? "" : " · ") + "+" + spinGain + " spins";
        lastSuccess = add(wall, result);
    }

    void check(long wall) {
        if (state != null) add(wall, "Manual check · " + state.label);
    }

    long elapsed(long now) { return Math.max(0, now - stateSince); }
    Entry lastSuccess() { return lastSuccess; }
    List<Entry> history() { return new ArrayList<>(entries); }

    private Entry add(long wall, String detail) {
        Entry entry = new Entry(wall, detail);
        if (entries.size() >= 24) entries.removeLast();
        entries.addFirst(entry);
        return entry;
    }
}
