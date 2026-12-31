package dev.pgrazor;

import java.util.Properties;

/**
 * Pure Java per-step configuration for in-game Route automation inside Automation Manager plans.
 * Exchange gifts (Mateo) is ON by default.
 */
final class AutoRoutePreferences {
    static final int MAX_ROUTES_DEFAULT = 5, MAX_ROUTES_MIN = 1, MAX_ROUTES_MAX = 50;
    static final int PICK_NEAREST_START = 0, PICK_SHORTEST_TOTAL = 1;
    static final String[] PICK_LABELS = {"Nearest start point", "Shortest total walk (walk + route)"};
    static final int[] DISTANCE_CHOICES_KM = {1, 2, 3, 5, 10};
    static final int DEFAULT_DISTANCE_KM = 3;

    public int maxRoutes = MAX_ROUTES_DEFAULT;
    public int pickMode = PICK_NEAREST_START;
    public boolean forwardOnly = true;
    public boolean avoidRepeatInSession = true;
    public int maxStartKm = DEFAULT_DISTANCE_KM;
    public boolean exchangeGifts = true;
    public boolean returnToStart = false;
    public StepBoostPreferences boosts = new StepBoostPreferences();

    static boolean validDistance(int km) {
        for (int choice : DISTANCE_CHOICES_KM) if (choice == km) return true;
        return false;
    }

    AutoRoutePreferences copy() {
        AutoRoutePreferences c = new AutoRoutePreferences();
        c.maxRoutes = maxRoutes;
        c.pickMode = pickMode;
        c.forwardOnly = forwardOnly;
        c.avoidRepeatInSession = avoidRepeatInSession;
        c.maxStartKm = maxStartKm;
        c.exchangeGifts = exchangeGifts;
        c.returnToStart = returnToStart;
        c.boosts = boosts == null ? new StepBoostPreferences() : boosts.copy();
        return c;
    }

    void validate() {
        if (maxRoutes < MAX_ROUTES_MIN || maxRoutes > MAX_ROUTES_MAX) {
            throw new IllegalArgumentException("Routes must be " + MAX_ROUTES_MIN + "-" + MAX_ROUTES_MAX + ".");
        }
        if (pickMode != PICK_NEAREST_START && pickMode != PICK_SHORTEST_TOTAL) {
            throw new IllegalArgumentException("Choose a supported route selection mode.");
        }
        if (!validDistance(maxStartKm)) {
            throw new IllegalArgumentException("Choose a max start distance of 1, 2, 3, 5 or 10 km.");
        }
    }

    private static int intProp(Properties p, String key, int fallback, int min, int max) {
        try {
            int v = Integer.parseInt(p.getProperty("routeStep" + key, ""));
            return v >= min && v <= max ? v : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static boolean boolProp(Properties p, String key, boolean fallback) {
        String raw = p.getProperty("routeStep" + key);
        return "true".equals(raw) ? true : "false".equals(raw) ? false : fallback;
    }

    void read(Properties p) {
        maxRoutes = intProp(p, "MaxRoutes", MAX_ROUTES_DEFAULT, MAX_ROUTES_MIN, MAX_ROUTES_MAX);
        pickMode = intProp(p, "PickMode", PICK_NEAREST_START, PICK_NEAREST_START, PICK_SHORTEST_TOTAL);
        forwardOnly = boolProp(p, "ForwardOnly", true);
        avoidRepeatInSession = boolProp(p, "AvoidRepeat", true);
        maxStartKm = intProp(p, "MaxStartKm", DEFAULT_DISTANCE_KM, 1, 10);
        if (!validDistance(maxStartKm)) maxStartKm = DEFAULT_DISTANCE_KM;
        exchangeGifts = boolProp(p, "ExchangeGifts", true);
        returnToStart = boolProp(p, "ReturnToStart", false);
        boosts = new StepBoostPreferences();
        boosts.read(p);
    }

    void write(Properties p) {
        p.setProperty("routeStepMaxRoutes", String.valueOf(maxRoutes));
        p.setProperty("routeStepPickMode", String.valueOf(pickMode));
        p.setProperty("routeStepForwardOnly", String.valueOf(forwardOnly));
        p.setProperty("routeStepAvoidRepeat", String.valueOf(avoidRepeatInSession));
        p.setProperty("routeStepMaxStartKm", String.valueOf(maxStartKm));
        p.setProperty("routeStepExchangeGifts", String.valueOf(exchangeGifts));
        p.setProperty("routeStepReturnToStart", String.valueOf(returnToStart));
        if (boosts != null) boosts.write(p);
    }

    String summary() {
        String base = maxRoutes + (maxRoutes == 1 ? " route" : " routes")
            + " · " + (pickMode == PICK_NEAREST_START ? "Nearest" : "Shortest")
            + " · " + maxStartKm + " km";
        if (forwardOnly) base += " · fwd only";
        if (exchangeGifts) base += " · Mateo";
        if (returnToStart) base += " · return";
        String boostSummary = boosts == null ? "" : boosts.summary();
        if (!boostSummary.isEmpty()) base += " · " + boostSummary;
        return base;
    }
}
