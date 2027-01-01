package dev.pgrazor;

import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Auto-walk that chooses one stop at a time instead of following a fixed route: on each arrival it
 * reads the loaded stops again and walks to the nearest one that is not on spin cooldown, so stops
 * Autopilot already spun from range are not visited. The stop being walked to is kept even if it
 * is spun on the way. It owns only the one-stop route it started; any other movement ends it.
 * With a stop limit and looping, the stops it reached become a fixed circuit that is then looped.
 */
final class AutoWalkDynamic {
    private AutoWalkDynamic() {}

    /** A stop's cooldown; a visited stop is not chosen again for this long. */
    private static final long VISITED_MS = 5 * 60_000L;
    /** After an arrival, wait for a stop snapshot this much newer, so spins made there are seen. */
    private static final long SETTLE_MS = 1500, SETTLE_LIMIT_MS = 8000, PICK_EVERY_MS = 500;
    private static final long MANAGED_WAIT_MS = 30_000;

    /** Loaded PokéStops and Gyms with their spin-cooldown and lure flags. */
    static final class Stops {
        final double[][] points;
        final boolean[] spun, lured;
        Stops(double[][] points, boolean[] spun, boolean[] lured) { this.points = points; this.spun = spun; this.lured = lured; }
    }

    /** Null means a parse error or an explicit error snapshot; no points means none loaded yet. */
    static Stops parse(String snapshot) {
        try {
            JSONObject root = new JSONObject(snapshot);
            if (root.has("error")) return null;
            JSONArray array = root.optJSONArray("points");
            List<double[]> points = new ArrayList<>();
            List<boolean[]> flags = new ArrayList<>();
            if (array != null) for (int i = 0; i < array.length(); i++) {
                JSONObject point = array.optJSONObject(i);
                if (point == null || "station".equals(point.optString("kind"))) continue;
                points.add(new double[]{point.optDouble("lat", Double.NaN), point.optDouble("lon", Double.NaN)});
                flags.add(new boolean[]{point.optBoolean("spun", false), point.optInt("lure", 0) > 0});
            }
            boolean[] spun = new boolean[points.size()], lured = new boolean[points.size()];
            for (int i = 0; i < spun.length; i++) { spun[i] = flags.get(i)[0]; lured[i] = flags.get(i)[1]; }
            return new Stops(points.toArray(new double[points.size()][]), spun, lured);
        } catch (JSONException invalid) {
            return null;
        }
    }

    private static final Object LOCK = new Object();
    private static boolean running, lureFirst, waiting, loop, managed;
    private static int limit, done;
    private static long route, generation, arrivedAt, pickedAt, waitingSince;
    private static String finishReason = "";
    private static double targetLat, targetLon;
    /** [lat, lon, elapsedRealtime ms] of stops reached in this run. */
    private static final List<double[]> visited = new ArrayList<>();
    /** Every stop reached in this run, in order; becomes the looped circuit. */
    private static final List<double[]> lap = new ArrayList<>();

    /**
     * {@code limit} stops, or 0 for no limit. Replaces any walk in progress at the first choice.
     * With {@code looping} and a limit, the stops reached are then looped as a fixed circuit.
     */
    static void start(int stopLimit, boolean luredFirst, boolean looping) {
        if (!Control.canEnable()) throw new IllegalArgumentException("Location adapter is not ready");
        start(stopLimit, luredFirst, looping, false);
    }

    static void startManaged(int stopLimit) {
        start(stopLimit, false, false, true);
    }

    /** Extend a finished managed walk without clearing {@code visited}, so different POIs are selected. */
    static void extendManagedLimit(int extraStops) {
        synchronized (LOCK) {
            if (!managed) {
                startManaged(Math.max(1, Math.min(AutoWalkPlanner.MAX_STOPS, extraStops)));
                return;
            }
            int progress = AutomationManager.walkSpins();
            int nextLimit = Math.max(progress, limit) + Math.max(1, extraStops);
            if (lap.size() >= AutoWalkPlanner.MAX_STOPS) {
                visited.clear();
                lap.clear();
            }
            limit = nextLimit;
            running = true;
            waiting = false;
            managedSuspended = false;
            finishReason = "";
            route = 0;
            arrivedAt = 0;
            pickedAt = 0;
            waitingSince = 0;
            generation = Control.engine.routeGeneration();
        }
        Control.event("autowalk-dynamic", "Extended managed walk for active boost timer (limit=" + nextLimitLabel(extraStops) + ")");
    }

    private static int nextLimitLabel(int extraStops) {
        synchronized (LOCK) { return limit > 0 ? limit : extraStops; }
    }

    private static void start(int stopLimit, boolean luredFirst, boolean looping, boolean byManager) {
        synchronized (LOCK) {
            if (managed && running && route != 0) Control.engine.stopRoute(route);
            running = true; lureFirst = luredFirst; waiting = false; loop = looping && stopLimit > 0;
            managed = byManager; managedSuspended = false; finishReason = "";
            limit = Math.max(0, stopLimit); done = 0;
            route = 0; arrivedAt = 0; pickedAt = 0; waitingSince = 0;
            generation = Control.engine.routeGeneration();
            visited.clear(); lap.clear();
        }
        Control.event("autowalk-dynamic", String.format(Locale.US, "Started limit=%d lureFirst=%s loop=%s", stopLimit, luredFirst, looping));
    }

    static boolean running() { synchronized (LOCK) { return running; } }
    static int done() { synchronized (LOCK) { return done; } }
    static boolean waiting() { synchronized (LOCK) { return running && waiting; } }
    static int dashboardGoal() { synchronized (LOCK) { return managed ? limit : 0; } }
    static boolean managedFinished() { synchronized (LOCK) { return managed && !running && !finishReason.isEmpty(); } }
    static String managedFinishReason() { synchronized (LOCK) { return managed ? finishReason : ""; } }

    static String managedStatus() {
        synchronized (LOCK) {
            if (!managed) return "";
            int count = AutomationManager.walkSpins();
            String progress = count + "/" + limit + " POIs";
            if (running && AutomationManager.prioritizeCatchHoldingSpin()) progress += " · Catch-only";
            if (running) return (route == 0 ? "Looking for nearby POIs" : "Auto-walking") + " · " + progress;
            return finishReason + " · " + progress;
        }
    }

    private static boolean managedSuspended;

    /** Keep completed stops and the visited set while motion is suspended. */
    static void suspendManaged() {
        synchronized (LOCK) {
            if (!managed || !running) return;
            if (route != 0) Control.engine.stopRoute(route);
            route = 0;
            managedSuspended = true;
        }
    }

    static boolean resumeManaged() {
        synchronized (LOCK) {
            if (!managed) return false;
            if (managedSuspended) {
                generation = Control.engine.routeGeneration();
                pickedAt = 0;
                waitingSince = 0;
                managedSuspended = false;
            }
            return true;
        }
    }

    static void stopManaged() {
        boolean stopped;
        synchronized (LOCK) {
            if (!managed) return;
            stopped = running && stopOwnedRoute();
            managed = false;
            managedSuspended = false;
        }
        if (stopped) Control.saveState();
    }

    /** User stop: also ends the leg being walked. */
    static void stop() {
        synchronized (LOCK) {
            if (!running) return;
            stopOwnedRoute();
        }
    }

    private static boolean stopOwnedRoute() {
        boolean stopped = Control.engine.stopRoute(route);
        end("Stopped");
        return stopped;
    }

    private static void end(String reason) {
        running = false; waiting = false; route = 0;
        // A managed boost hold can extend this walk. A new walk clears both lists.
        if (!managed) { visited.clear(); lap.clear(); }
        finishReason = reason;
        Control.event("autowalk-dynamic", reason + " after " + done + " stops");
    }

    private static void waitForStops(long now) {
        waiting = true;
        if (!managed) return;
        if (waitingSince == 0) waitingSince = now;
        if (now - waitingSince >= MANAGED_WAIT_MS) end("No more nearby POIs");
    }

    private static void reached(long now) {
        visited.add(new double[]{targetLat, targetLon, now});
        lap.add(new double[]{targetLat, targetLon});
        done++; route = 0; arrivedAt = now;
    }

    /** The stop limit is reached: end this run, handing the stops over as a looping circuit if asked. */
    private static void finish() {
        if (loop) {
            double[][] circuit = AutoWalkPlanner.circuit(lap.toArray(new double[lap.size()][]), targetLat, targetLon);
            if (circuit.length >= 2) {
                try {
                    Control.startAutoWalkLeg(circuit, true);
                    end("Looping " + circuit.length + " stops");
                    return;
                } catch (IllegalArgumentException invalid) { /* finish without the loop */ }
            }
        }
        end("Finished");
    }

    /** Called from the motion step on the main thread. */
    static void tick(boolean manual) {
        synchronized (LOCK) {
            if (!running || managedSuspended) return;
            if (managed && !AutomationManager.active()) { stopOwnedRoute(); return; }
            if (managed && AutomationManager.paused()) return;
            if (manual || !Control.canEnable() || Control.engine.routeGeneration() != generation) { end("Movement changed"); return; }
            if (managed && limit > 0 && AutomationManager.walkSpins() >= limit) {
                if (Control.engine.stopRoute(route)) Control.saveState();
                finish();
                return;
            }
            Control.leaseMapPoi();
            if (route != 0 && Control.engine.activeRouteToken() == route) return; // still walking there
            long now = SystemClock.elapsedRealtime();
            if (route != 0) {
                reached(now);
                int count = managed ? AutomationManager.walkSpins() : done;
                if (limit > 0 && count >= limit) { finish(); return; }
            }
            if (now - pickedAt < PICK_EVERY_MS) return;
            pickedAt = now;
            if (arrivedAt != 0 && Control.mapPoiAt() < arrivedAt + SETTLE_MS && now - arrivedAt < SETTLE_LIMIT_MS) return;
            String snapshot = Control.mapPoiSnapshot();
            Stops stops = snapshot.isEmpty() ? null : parse(snapshot);
            if (stops == null || stops.points.length == 0) { waitForStops(now); return; }
            for (Iterator<double[]> it = visited.iterator(); it.hasNext();) if (now - (long) it.next()[2] > VISITED_MS) it.remove();
            // A managed run and a loop both count each stop once.
            double[][] seen = loop || managed ? lap.toArray(new double[lap.size()][]) : visited.toArray(new double[visited.size()][]);
            double lat = Control.engine.latitude, lon = Control.engine.longitude;
            int index = AutoWalkPlanner.next(lat, lon, stops.points, stops.spun, stops.lured, seen, true, lureFirst);
            boolean fallback = index < 0;
            // Nothing unspun is loaded: head for the nearest stop not visited lately, which loads more of the map.
            if (fallback) index = AutoWalkPlanner.next(lat, lon, stops.points, stops.spun, stops.lured, seen, false, false);
            if (index < 0) {
                if (loop && lap.size() >= 2) { finish(); return; } // every loaded stop is in the lap: loop what there is
                waitForStops(now); return;
            }
            waiting = false; waitingSince = 0;
            targetLat = stops.points[index][0]; targetLon = stops.points[index][1];
            int spun = 0;
            for (boolean value : stops.spun) if (value) spun++;
            try { Control.startAutoWalkLeg(new double[][]{{targetLat, targetLon}}, false); }
            catch (IllegalArgumentException invalid) { end("Route refused"); return; }
            generation = Control.engine.routeGeneration();
            route = Control.engine.activeRouteToken();
            Control.event("autowalk-dynamic", String.format(Locale.US, "Next stop %d: %.0f m, lured=%s, spun=%s, loaded=%d, on cooldown=%d%s",
                done + 1, AutoWalkPlanner.meters(lat, lon, targetLat, targetLon), stops.lured[index], stops.spun[index],
                stops.points.length, spun, fallback ? ", none unspun" : ""));
            if (route == 0) { // already standing on it, or the walk could not start
                if (!Control.canEnable() || Control.engine.routeGeneration() != generation) { end("Movement changed"); return; }
                reached(now);
                int count = managed ? AutomationManager.walkSpins() : done;
                if (limit > 0 && count >= limit) finish();
            }
        }
    }
}
