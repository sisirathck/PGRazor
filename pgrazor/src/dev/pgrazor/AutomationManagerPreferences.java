package dev.pgrazor;

import java.util.Properties;
import java.util.Random;

/**
 * Pure-Java configuration and runtime resolution for Automation Manager
 * (Phase 1.1: Auto Area Catch; Phase 1.2: Auto Area Spin).
 *
 * <p>Persisted values live under dedicated {@code automationManager*} keys and never modify upstream
 * manual {@code areaCatch}, manual {@code radiusSpin}, or standalone Autopilot preferences. Runtime
 * state (active flag and any temporary override) is never written to {@link Properties} and is
 * cleared on stop, backgrounding, account reset, or reload.
 */
public final class AutomationManagerPreferences {
    public static final int AUTO_AREA_CATCH_MIN_M = 0;
    public static final int AUTO_AREA_CATCH_MAX_M = 50;
    public static final int AUTO_AREA_CATCH_DEFAULT_M = 30;
    public static final int AUTO_AREA_SPIN_MIN_M = 0;
    public static final int AUTO_AREA_SPIN_MAX_M = 80;
    public static final int AUTO_AREA_SPIN_DEFAULT_M = 30;
    public static final int RANDOM_RADIUS_MIN_M = 15;
    /** Sentinel returned when the manager is inactive so standalone Autopilot remains untouched. */
    public static final int UNMANAGED_RADIUS_M = -1;
    static final String KEY_AUTO_AREA_CATCH_M = "automationManagerAutoAreaCatchM";
    static final String KEY_AUTO_AREA_SPIN_M = "automationManagerAutoAreaSpinM";
    static final String KEY_RANDOMIZE_RADII = "automationManagerRandomizeRadii";

    private int savedAutoAreaCatchRadiusM = AUTO_AREA_CATCH_DEFAULT_M;
    private int savedAutoAreaSpinRadiusM = AUTO_AREA_SPIN_DEFAULT_M;
    private boolean randomizeRadii = false;
    private final Random random = new Random();
    private boolean active = false;
    private Object sessionToken = new Object();
    private Integer runtimeAutoAreaCatchOverrideM = null;
    private Integer runtimeAutoAreaSpinOverrideM = null;

    public static boolean validAutoAreaCatchRadiusM(int meters) {
        return meters >= AUTO_AREA_CATCH_MIN_M && meters <= AUTO_AREA_CATCH_MAX_M;
    }

    public static boolean validAutoAreaSpinRadiusM(int meters) {
        return meters >= AUTO_AREA_SPIN_MIN_M && meters <= AUTO_AREA_SPIN_MAX_M;
    }

    public static String formatAutoAreaCatch(int meters) {
        if (meters < AUTO_AREA_CATCH_MIN_M) return "Unmanaged";
        return meters == 0 ? "Off" : meters + " m";
    }

    public static String formatAutoAreaSpin(int meters) {
        if (meters < AUTO_AREA_SPIN_MIN_M) return "Unmanaged";
        return meters == 0 ? "Off" : meters + " m";
    }

    public synchronized void read(Properties p) {
        if (p == null) {
            savedAutoAreaCatchRadiusM = AUTO_AREA_CATCH_DEFAULT_M;
            savedAutoAreaSpinRadiusM = AUTO_AREA_SPIN_DEFAULT_M;
            randomizeRadii = false;
            return;
        }
        String rawCatch = p.getProperty(KEY_AUTO_AREA_CATCH_M);
        if (rawCatch == null) {
            savedAutoAreaCatchRadiusM = AUTO_AREA_CATCH_DEFAULT_M;
        } else {
            try {
                int parsed = Integer.parseInt(rawCatch.trim());
                savedAutoAreaCatchRadiusM = validAutoAreaCatchRadiusM(parsed) ? parsed : AUTO_AREA_CATCH_DEFAULT_M;
            } catch (NumberFormatException ignored) {
                savedAutoAreaCatchRadiusM = AUTO_AREA_CATCH_DEFAULT_M;
            }
        }
        String rawSpin = p.getProperty(KEY_AUTO_AREA_SPIN_M);
        if (rawSpin == null) {
            savedAutoAreaSpinRadiusM = AUTO_AREA_SPIN_DEFAULT_M;
        } else {
            try {
                int parsed = Integer.parseInt(rawSpin.trim());
                savedAutoAreaSpinRadiusM = validAutoAreaSpinRadiusM(parsed) ? parsed : AUTO_AREA_SPIN_DEFAULT_M;
            } catch (NumberFormatException ignored) {
                savedAutoAreaSpinRadiusM = AUTO_AREA_SPIN_DEFAULT_M;
            }
        }
        randomizeRadii = Boolean.parseBoolean(p.getProperty(KEY_RANDOMIZE_RADII, "false"));
    }

    public synchronized void write(Properties p) {
        if (p == null) return;
        // Persist only saved manager defaults; never persist active state or temporary overrides.
        p.setProperty(KEY_AUTO_AREA_CATCH_M, String.valueOf(savedAutoAreaCatchRadiusM));
        p.setProperty(KEY_AUTO_AREA_SPIN_M, String.valueOf(savedAutoAreaSpinRadiusM));
        p.setProperty(KEY_RANDOMIZE_RADII, String.valueOf(randomizeRadii));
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

    public synchronized int savedAutoAreaSpinRadiusM() {
        return savedAutoAreaSpinRadiusM;
    }

    public synchronized void setAutoAreaSpinRadiusM(int meters) {
        if (!validAutoAreaSpinRadiusM(meters)) {
            throw new IllegalArgumentException(
                "Auto Area Spin radius must be between " + AUTO_AREA_SPIN_MIN_M + " and " + AUTO_AREA_SPIN_MAX_M + " m.");
        }
        savedAutoAreaSpinRadiusM = meters;
    }

    public synchronized boolean randomizeRadii() {
        return randomizeRadii;
    }

    public synchronized void setRandomizeRadii(boolean on) {
        randomizeRadii = on;
        if (!active) return;
        if (on) rollRandomOverrides();
        else releaseTemporaryOverrides();
    }

    private void rollRandomOverrides() {
        runtimeAutoAreaCatchOverrideM = savedAutoAreaCatchRadiusM > 0
            ? RANDOM_RADIUS_MIN_M + random.nextInt(AUTO_AREA_CATCH_MAX_M - RANDOM_RADIUS_MIN_M + 1)
            : null;
        runtimeAutoAreaSpinOverrideM = savedAutoAreaSpinRadiusM > 0
            ? RANDOM_RADIUS_MIN_M + random.nextInt(AUTO_AREA_SPIN_MAX_M - RANDOM_RADIUS_MIN_M + 1)
            : null;
    }

    public synchronized boolean active() {
        return active;
    }

    synchronized Object sessionToken() { return sessionToken; }

    public synchronized void setActive(boolean on) {
        boolean changed = active != on;
        if (changed) sessionToken = new Object();
        active = on;
        if (!on) {
            runtimeAutoAreaCatchOverrideM = null;
            runtimeAutoAreaSpinOverrideM = null;
        } else if (changed && randomizeRadii) {
            rollRandomOverrides();
        }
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

    public synchronized Integer runtimeAutoAreaSpinOverrideM() {
        return runtimeAutoAreaSpinOverrideM;
    }

    public synchronized void setRuntimeAutoAreaSpinOverrideM(Integer meters) {
        if (meters != null && !validAutoAreaSpinRadiusM(meters)) {
            throw new IllegalArgumentException(
                "Temporary Auto Area Spin radius must be between " + AUTO_AREA_SPIN_MIN_M + " and " + AUTO_AREA_SPIN_MAX_M + " m.");
        }
        runtimeAutoAreaSpinOverrideM = meters;
    }

    public synchronized void releaseTemporaryOverrides() {
        runtimeAutoAreaCatchOverrideM = null;
        runtimeAutoAreaSpinOverrideM = null;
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

    /**
     * Resolves the effective manager Auto Area Spin radius:
     * <ul>
     *   <li>{@link #UNMANAGED_RADIUS_M} (-1) when the manager is inactive</li>
     *   <li>the temporary runtime override when present, otherwise the saved manager default (0..80)</li>
     * </ul>
     */
    public synchronized int resolveAutoAreaSpinRadiusM() {
        if (!active) return UNMANAGED_RADIUS_M;
        if (runtimeAutoAreaSpinOverrideM != null) return runtimeAutoAreaSpinOverrideM;
        return savedAutoAreaSpinRadiusM;
    }

    public synchronized boolean isAutoAreaCatchSuspended(boolean shinyScannerActive) {
        return active && shinyScannerActive;
    }

    public synchronized boolean isCatchLaneHeld(boolean shinyScannerActive) {
        return active && resolveAutoAreaCatchRadiusM(shinyScannerActive) == 0;
    }

    public synchronized boolean isSpinLaneHeld() {
        return active && resolveAutoAreaSpinRadiusM() == 0;
    }
}
