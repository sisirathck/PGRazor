package dev.pgrazor;

/** One optional trip per daily pass step. EzDailies owns this state under its controller lock. */
final class FreePassWalk {
    enum State { WAIT, SKIP, RETRY }
    private long originGeneration, owned, arrivedAt, lastProgress;
    private double lat, lon, remaining;
    private int limit;
    private boolean offered, pending;
    String status;

    void clear(MotionEngine engine) {
        if (owned != 0) engine.stopRoute(owned);
        owned = 0;
        arrivedAt = 0;
        offered = pending = false;
    }

    void begin(MotionEngine engine) {
        clear(engine);
        synchronized (engine) {
            boolean manual = !engine.idleWalkingActive() && engine.metersPerSecond() > 0;
            originGeneration = engine.walking || manual ? -1 : engine.routeGeneration();
        }
    }

    boolean pending() { return pending; }

    boolean offer(int meters, double latitude, double longitude) {
        if (offered || meters <= 0 || !Double.isFinite(latitude) || !Double.isFinite(longitude)
                || Math.abs(latitude) > 90 || Math.abs(longitude) > 180) return false;
        offered = pending = true;
        lat = latitude;
        lon = longitude;
        limit = meters;
        return true;
    }

    private State skip(String reason) { status = reason; return State.SKIP; }

    State tick(MotionEngine engine, long now, boolean allowed) {
        synchronized (engine) {
            if (!allowed || !engine.enabled || engine.speedKmh <= 0) return skip("walking unavailable or paused");
            if (arrivedAt == 0) {
                if (engine.routeGeneration() != originGeneration || engine.walking) return skip("movement changed");
                double meters = AutoWalkPlanner.meters(engine.latitude, engine.longitude, lat, lon);
                if (!Double.isFinite(meters) || meters < 1) return skip("gym location unavailable or already reached");
                if (meters > limit) return skip("nearest raid is " + (int)Math.ceil(meters) + " m away (limit " + limit + " m)");
                engine.position(lat, lon);
                arrivedAt = now;
                status = "teleported to gym (" + (int)Math.ceil(meters) + " m); waiting for location";
                return State.WAIT;
            }
            if (engine.routeGeneration() != originGeneration) return skip("movement changed");
            // Let the game receive the new location before retrying once.
            status = "waiting for location to update";
            if (now - arrivedAt < 3000) return State.WAIT;
            pending = false;
            status = "collecting at the gym";
            return State.RETRY;
        }
    }
}
