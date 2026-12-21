package dev.pgrazor;

import java.util.Properties;

/**
 * Runtime owner and configuration facade for Automation Manager
 * (Phase 1.1: Auto Area Catch; Phase 1.2: Auto Area Spin).
 *
 * <p>Disabled by default; when inactive, standalone manual Area Catch, manual Area Spin, and
 * Autopilot behavior remain completely untouched. Pure Java so Control tests exercise the real
 * collaborator directly.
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
                ? "ON; autoAreaCatch=" + prefs.savedAutoAreaCatchRadiusM() + " m; autoAreaSpin=" + prefs.savedAutoAreaSpinRadiusM() + " m"
                : "OFF; temporary overrides released");
        }
    }

    public static boolean randomizeRadii() { return prefs.randomizeRadii(); }

    public static void setRandomizeRadii(boolean on) {
        prefs.setRandomizeRadii(on);
        Control.saveSettings();
        Control.event("automation-manager-randomize", on ? "ON" : "OFF");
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

    /** Saved global manager default (0..80 m; 0 means Off). */
    public static int savedAutoAreaSpinRadiusM() { return prefs.savedAutoAreaSpinRadiusM(); }

    public static void setAutoAreaSpinRadiusM(int meters) {
        prefs.setAutoAreaSpinRadiusM(meters);
        Control.saveSettings();
        Control.event("automation-manager-area-spin", meters + " m");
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

    /**
     * Resolved Auto Area Spin radius (0..80 m) inside manager scope, or
     * {@link AutomationManagerPreferences#UNMANAGED_RADIUS_M} (-1) when inactive.
     */
    public static int effectiveAutoAreaSpinRadiusM() {
        return prefs.resolveAutoAreaSpinRadiusM();
    }

    /** Resolved Auto Area Spin radius in metres (0..80 m); 0 when inactive or Off. */
    public static int autoAreaSpinRadiusM() {
        int effective = effectiveAutoAreaSpinRadiusM();
        return effective < 0 ? 0 : effective;
    }

    public static void setRuntimeAutoAreaCatchOverrideM(Integer meters) {
        prefs.setRuntimeAutoAreaCatchOverrideM(meters);
    }

    public static Integer runtimeAutoAreaCatchOverrideM() {
        return prefs.runtimeAutoAreaCatchOverrideM();
    }

    public static void setRuntimeAutoAreaSpinOverrideM(Integer meters) {
        prefs.setRuntimeAutoAreaSpinOverrideM(meters);
    }

    public static Integer runtimeAutoAreaSpinOverrideM() {
        return prefs.runtimeAutoAreaSpinOverrideM();
    }

    public static boolean autoAreaCatchSuspended() {
        return prefs.isAutoAreaCatchSuspended(ShinyScanner.enabled());
    }

    /** True when the manager owns operation and blocks only the catch lane (radius 0 or suspended). */
    public static boolean catchLaneHeld() {
        return prefs.isCatchLaneHeld(ShinyScanner.enabled());
    }

    /** True when the manager owns operation and blocks only the spin lane (radius 0). */
    public static boolean spinLaneHeld() {
        return prefs.isSpinLaneHeld();
    }

    static String catchHeldStatus(int wantedOptions) {
        if (!catchLaneHeld()) return "";
        String reason = autoAreaCatchSuspended()
            ? "Auto Area Catch suspended while Shiny Scanner is on"
            : "Auto Area Catch is Off";
        int otherLanes = wantedOptions & Control.VGP_LANES & ~1;
        if (otherLanes == 2) return spinLaneHeld() ? "Paused: " + reason + "; Auto Area Spin is Off" : "Spinning only: " + reason;
        if (otherLanes != 0) return "Catching paused: " + reason;
        return "Paused: " + reason;
    }

    public static String status() {
        String catchSaved = AutomationManagerPreferences.formatAutoAreaCatch(savedAutoAreaCatchRadiusM());
        String spinSaved = AutomationManagerPreferences.formatAutoAreaSpin(savedAutoAreaSpinRadiusM());
        if (!active()) {
            return "Inactive (saved Catch: " + catchSaved + ", Spin: " + spinSaved + ")";
        }
        String catchState;
        if (autoAreaCatchSuspended()) {
            catchState = "Catch suspended while Shiny Scanner is on (saved: " + catchSaved + ")";
        } else {
            int effCatch = effectiveAutoAreaCatchRadiusM();
            Integer ovCatch = runtimeAutoAreaCatchOverrideM();
            catchState = "Catch: " + AutomationManagerPreferences.formatAutoAreaCatch(effCatch)
                + (ovCatch != null ? " (temp)" : "");
        }
        int effSpin = effectiveAutoAreaSpinRadiusM();
        Integer ovSpin = runtimeAutoAreaSpinOverrideM();
        String spinState = "Spin: " + AutomationManagerPreferences.formatAutoAreaSpin(effSpin)
            + (ovSpin != null ? " (temp)" : "");
        return "Active · " + catchState + " · " + spinState;
    }
}
