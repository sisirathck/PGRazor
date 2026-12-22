package dev.pgrazor;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** One cached map snapshot. Callers treat both coordinate arrays as read-only. */
final class ManagerPois {
    private static final ManagerPois UNAVAILABLE = new ManagerPois(null, null);
    private static String previous;
    private static ManagerPois cached = UNAVAILABLE;

    final double[][] points;
    final double[][] cooling;

    private ManagerPois(double[][] points, double[][] cooling) {
        this.points = points;
        this.cooling = cooling;
    }

    static synchronized ManagerPois current() {
        // Always consult Control so its expiry and background invalidation still apply.
        String snapshot = Control.mapPoiSnapshot();
        if (snapshot == null || snapshot.isEmpty()) {
            previous = null;
            cached = UNAVAILABLE;
        } else if (!snapshot.equals(previous)) {
            cached = parse(snapshot);
            previous = snapshot;
        }
        return cached;
    }

    private static ManagerPois parse(String snapshot) {
        try {
            JSONObject root = new JSONObject(snapshot);
            if (root.has("error")) return UNAVAILABLE;
            JSONArray array = root.optJSONArray("points");
            List<double[]> all = new ArrayList<>();
            List<double[]> cooling = new ArrayList<>();
            for (int i = 0; array != null && i < array.length(); i++) {
                JSONObject point = array.optJSONObject(i);
                if (point == null || "station".equals(point.optString("kind"))) continue;
                double[] position = {point.optDouble("lat", Double.NaN), point.optDouble("lon", Double.NaN)};
                all.add(position);
                if (point.optBoolean("cooling", false)) cooling.add(position);
            }
            return new ManagerPois(all.toArray(new double[all.size()][]),
                cooling.toArray(new double[cooling.size()][]));
        } catch (JSONException invalid) {
            return UNAVAILABLE;
        }
    }
}
