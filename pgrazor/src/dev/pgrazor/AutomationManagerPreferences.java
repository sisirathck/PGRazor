package dev.pgrazor;

import java.util.Properties;

/**
 * Pure-Java configuration and runtime resolution for Automation Manager (Phase 1.1: Auto Area Catch).
 *
 * <p>Persisted values live under dedicated {@code automationManager*} keys and never modify upstream
 * manual {@code areaCatch} or standalone Autopilot preferences. Runtime state (active flag and any
 * temporary override) is never written to {@link Properties} and is cleared on stop, backgrounding,
 * account reset, or reload.
 */
public final class AutomationManagerPreferences {
    public static final int AUTO_AREA_CATCH_MIN_M = 0;
    public static final int AUTO_AREA_CATCH_MAX_M = 50;
    /** Sentinel returned when the manager is inactive so standalone Autopilot remains untouched. */
    public static final int UNMANAGED_RADIUS_M = -1;
    static final String KEY_AUTO_AREA_CATCH_M = "automationManagerAutoAreaCatchM";

    private int savedAutoAreaCatchRadiusM = 0;
    private boolean active = false;
    private Object sessionToken = new Object();
    private Integer runtimeAutoAreaCatchOverrideM = null;

    public static boolean validAutoAreaCatchRadiusM(int meters) {
        return meters >= AUTO_AREA_CATCH_MIN_M && meters <= AUTO_AREA_CATCH_MAX_M;
    }

    public static String formatAutoAreaCatch(int meters) {
        if (meters < AUTO_AREA_CATCH_MIN_M) return "Unmanaged";
        return meters == 0 ? "Off" : meters + " m";
    }

    public synchronized void read(Properties p) {
        if (p == null) {
            savedAutoAreaCatchRadiusM = 0;
            return;
        }
        String raw = p.getProperty(KEY_AUTO_AREA_CATCH_M);
        if (raw == null) {
            savedAutoAreaCatchRadiusM = 0;
            return;
        }
        try {
            int parsed = Integer.parseInt(raw.trim());
            savedAutoAreaCatchRadiusM = validAutoAreaCatchRadiusM(parsed) ? parsed : 0;
        } catch (NumberFormatException ignored) {
            savedAutoAreaCatchRadiusM = 0;
        }
    }

    public synchronized void write(Properties p) {
        if (p == null) return;
        // Persist only saved manager defaults; never persist active state or temporary overrides.
        p.setProperty(KEY_AUTO_AREA_CATCH_M, String.valueOf(savedAutoAreaCatchRadiusM));
    }

    public synchronized int savedAutoAreaCatchRadiusM() {
        return savedAutoAreaCatchRadiusM;
    }

    public synchronized void setAutoAreaCatchRadiusM(int meters) {
        if (!validAutoAreaCatchRadiusM(meters)) {
            throw new IllegalArgumentException(
                "Auto Area Catch radius must be between " + AUTO_AREA_CATCH_MIN_M + " and " + AUTO_AREA_CATCH_MAX_M + " m.");
        }
        savedAutoAreaCatchRadiusM = meters;
    }

    public synchronized boolean active() {
        return active;
    }

    synchronized Object sessionToken() { return sessionToken; }

    public synchronized void setActive(boolean on) {
        if (active != on) sessionToken = new Object();
        active = on;
        if (!on) runtimeAutoAreaCatchOverrideM = null;
    }

    public synchronized Integer runtimeAutoAreaCatchOverrideM() {
        return runtimeAutoAreaCatchOverrideM;
    }

    public synchronized void setRuntimeAutoAreaCatchOverrideM(Integer meters) {
        if (meters != null && !validAutoAreaCatchRadiusM(meters)) {
            throw new IllegalArgumentException(
                "Temporary Auto Area Catch radius must be between " + AUTO_AREA_CATCH_MIN_M + " and " + AUTO_AREA_CATCH_MAX_M + " m.");
        }
        runtimeAutoAreaCatchOverrideM = meters;
    }

    public synchronized void releaseTemporaryOverrides() {
        runtimeAutoAreaCatchOverrideM = null;
    }

    public synchronized void resetRuntime() {
        setActive(false);
    }

    /**
     * Resolves the effective manager Auto Area Catch radius:
     * <ul>
     *   <li>{@link #UNMANAGED_RADIUS_M} (-1) when the manager is inactive</li>
     *   <li>0 when Shiny Scanner temporarily suspends Auto Area Catch (saved value preserved)</li>
     *   <li>the temporary runtime override when present, otherwise the saved manager default (0..50)</li>
     * </ul>
     */
    public synchronized int resolveAutoAreaCatchRadiusM(boolean shinyScannerActive) {
        if (!active) return UNMANAGED_RADIUS_M;
        if (shinyScannerActive) return 0;
        if (runtimeAutoAreaCatchOverrideM != null) return runtimeAutoAreaCatchOverrideM;
        return savedAutoAreaCatchRadiusM;
    }

    public synchronized boolean isAutoAreaCatchSuspended(boolean shinyScannerActive) {
        return active && shinyScannerActive;
    }

    public synchronized boolean isCatchLaneHeld(boolean shinyScannerActive) {
        return active && resolveAutoAreaCatchRadiusM(shinyScannerActive) == 0;
    }
}
