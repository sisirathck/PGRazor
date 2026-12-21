package dev.pgrazor;

import java.util.Properties;

/**
 * Runtime owner and configuration facade for Automation Manager (Phase 1.1: Auto Area Catch).
 *
 * <p>Disabled by default; when inactive, standalone manual Area Catch and Autopilot behavior remain
 * completely untouched. Pure Java so Control tests exercise the real collaborator directly.
 */
public final class AutomationManager {
    private AutomationManager() {}

    private static final AutomationManagerPreferences prefs = new AutomationManagerPreferences();

    public static void read(Properties p) { prefs.read(p); }
    public static void write(Properties p) { prefs.write(p); }

    public static boolean active() { return prefs.active(); }
    static Object sessionToken() { return prefs.sessionToken(); }

    public static void setActive(boolean on) {
        boolean changed = prefs.active() != on;
        prefs.setActive(on);
        if (changed) {
            Control.event("automation-manager", on
                ? "ON; autoAreaCatch=" + prefs.savedAutoAreaCatchRadiusM() + " m"
                : "OFF; temporary overrides released");
        }
    }

    public static void stop() { setActive(false); }

    public static void releaseTemporaryOverrides() { prefs.releaseTemporaryOverrides(); }

    public static void resetRuntime() { prefs.resetRuntime(); }

    /** Saved global manager default (0..50 m; 0 means Off). */
    public static int savedAutoAreaCatchRadiusM() { return prefs.savedAutoAreaCatchRadiusM(); }

    public static void setAutoAreaCatchRadiusM(int meters) {
        prefs.setAutoAreaCatchRadiusM(meters);
        Control.saveSettings();
        Control.event("automation-manager-area-catch", meters + " m");
    }

    /**
     * Resolved Auto Area Catch radius (0..50 m) inside manager scope, or
     * {@link AutomationManagerPreferences#UNMANAGED_RADIUS_M} (-1) when inactive.
     */
    public static int effectiveAutoAreaCatchRadiusM() {
        return prefs.resolveAutoAreaCatchRadiusM(ShinyScanner.enabled());
    }

    /** Resolved Auto Area Catch radius in metres (0..50 m); 0 when inactive, Off, or suspended. */
    public static int autoAreaCatchRadiusM() {
        int effective = effectiveAutoAreaCatchRadiusM();
        return effective < 0 ? 0 : effective;
    }

    public static void setRuntimeAutoAreaCatchOverrideM(Integer meters) {
        prefs.setRuntimeAutoAreaCatchOverrideM(meters);
    }

    public static Integer runtimeAutoAreaCatchOverrideM() {
        return prefs.runtimeAutoAreaCatchOverrideM();
    }

    public static boolean autoAreaCatchSuspended() {
        return prefs.isAutoAreaCatchSuspended(ShinyScanner.enabled());
    }

    /** True when the manager owns operation and blocks only the catch lane (radius 0 or suspended). */
    public static boolean catchLaneHeld() {
        return prefs.isCatchLaneHeld(ShinyScanner.enabled());
    }

    static String catchHeldStatus(int wantedOptions) {
        if (!catchLaneHeld()) return "";
        String reason = autoAreaCatchSuspended()
            ? "Auto Area Catch suspended while Shiny Scanner is on"
            : "Auto Area Catch is Off";
        int otherLanes = wantedOptions & Control.VGP_LANES & ~1;
        if (otherLanes == 2) return "Spinning only: " + reason;
        if (otherLanes != 0) return "Catching paused: " + reason;
        return "Paused: " + reason;
    }

    public static String status() {
        if (!active()) {
            return "Inactive (saved Auto Area Catch: "
                + AutomationManagerPreferences.formatAutoAreaCatch(savedAutoAreaCatchRadiusM()) + ")";
        }
        if (autoAreaCatchSuspended()) {
            return "Auto Area Catch suspended while Shiny Scanner is on (saved: "
                + AutomationManagerPreferences.formatAutoAreaCatch(savedAutoAreaCatchRadiusM()) + ")";
        }
        int effective = effectiveAutoAreaCatchRadiusM();
        Integer override = runtimeAutoAreaCatchOverrideM();
        if (effective == 0) {
            return override != null
                ? "Active · Auto Area Catch: Off (temporary override; saved: "
                    + AutomationManagerPreferences.formatAutoAreaCatch(savedAutoAreaCatchRadiusM()) + ")"
                : "Active · Auto Area Catch: Off (catch lane paused in manager scope)";
        }
        return "Active · Auto Area Catch: " + effective + " m"
            + (override != null ? " (temporary override)" : "");
    }
}
