package dev.pgrazor;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Private runtime checkpoint for a single managed walk pass. */
final class AutomationWalkCheckpoint {
    private static final String STORE = "pgrazor-am-walk-v1";

    final String step;
    final int cursor, cycle, pass, spun, arrived, catchOnlyVisits;
    final long timeRemaining;
    final double distanceRemaining;
    final double[][] route, remaining;

    AutomationWalkCheckpoint(String step, int cursor, int cycle, int pass, int spun, int arrived,
                             int catchOnlyVisits, long timeRemaining, double distanceRemaining,
                             double[][] route, double[][] remaining) {
        this.step = step;
        this.cursor = cursor;
        this.cycle = cycle;
        this.pass = pass;
        this.spun = spun;
        this.arrived = arrived;
        this.catchOnlyVisits = catchOnlyVisits;
        this.timeRemaining = timeRemaining;
        this.distanceRemaining = distanceRemaining;
        this.route = route;
        this.remaining = remaining;
    }

    private static String key(boolean managed) {
        return AccountProfiles.currentId() + (managed ? ":rotation" : ":standalone");
    }

    static void saveActivity(AutomationManagerPlan.Step step, int cursor, int cycle) {
        double[][] emptyRoute = new double[0][];
        new AutomationWalkCheckpoint(step.encode(), cursor, cycle, 0, 0, 0, 0, -1L,
            Double.POSITIVE_INFINITY, emptyRoute, emptyRoute).save(true, true);
    }

    static AutomationWalkCheckpoint load(boolean managed) {
        SharedPreferences prefs = AccountSwitcher.runStore(STORE);
        if (prefs == null) return null;
        String saved = prefs.getString(key(managed), "");
        if (saved.isEmpty()) return null;
        try {
            JSONObject data = new JSONObject(saved);
            double distance = data.getDouble("distance");
            return new AutomationWalkCheckpoint(data.getString("step"), data.getInt("cursor"),
                data.getInt("cycle"), data.getInt("pass"), data.getInt("spun"), data.getInt("arrived"),
                data.getInt("catchVisits"), data.getLong("time"),
                distance < 0 ? Double.POSITIVE_INFINITY : distance,
                readRoute(data.getJSONArray("route")), readRoute(data.getJSONArray("remaining")));
        } catch (JSONException malformed) {
            return null;
        }
    }

    void save(boolean managed, boolean flush) {
        SharedPreferences prefs = AccountSwitcher.runStore(STORE);
        if (prefs == null) return;
        try {
            JSONObject data = new JSONObject().put("step", step).put("cursor", cursor).put("cycle", cycle)
                .put("pass", pass).put("spun", spun).put("arrived", arrived).put("catchVisits", catchOnlyVisits)
                .put("time", timeRemaining).put("distance", Double.isFinite(distanceRemaining) ? distanceRemaining : -1)
                .put("route", writeRoute(route)).put("remaining", writeRoute(remaining));
            SharedPreferences.Editor entry = prefs.edit().putString(key(managed), data.toString());
            if (flush) entry.commit();
            else entry.apply();
        } catch (JSONException malformed) {
            android.util.Log.w("PGRazor", "Could not save Automation Manager walk checkpoint");
        }
    }

    static void clear(boolean managed) {
        SharedPreferences prefs = AccountSwitcher.runStore(STORE);
        if (prefs != null && !prefs.getString(key(managed), "").isEmpty()) {
            prefs.edit().remove(key(managed)).commit();
        }
    }

    private static JSONArray writeRoute(double[][] route) throws JSONException {
        JSONArray encoded = new JSONArray();
        for (double[] stop : route) encoded.put(new JSONArray().put(stop[0]).put(stop[1]));
        return encoded;
    }

    private static double[][] readRoute(JSONArray encoded) throws JSONException {
        if (encoded.length() > MotionEngine.MAX_ROUTE_STOPS) throw new JSONException("Too many route stops");
        double[][] route = new double[encoded.length()][2];
        for (int i = 0; i < route.length; i++) {
            JSONArray stop = encoded.getJSONArray(i);
            route[i][0] = stop.getDouble(0);
            route[i][1] = stop.getDouble(1);
        }
        return route;
    }
}
