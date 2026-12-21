package dev.pgrazor;

import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Runtime owner and configuration facade for Automation Manager
 * (Phase 1.1: Auto Area Catch; Phase 1.2: Auto Area Spin; Phase 1.3: Global walking speed).
 *
 * <p>Disabled by default; when inactive, standalone manual Area Catch, manual Area Spin, walk
 * speed, and Autopilot behavior remain completely untouched. Pure Java so Control tests exercise
 * the real collaborator directly.
 */
public final class AutomationManager {
    private AutomationManager() {}

    private static final AutomationManagerPreferences prefs = new AutomationManagerPreferences();
    private static final ScheduledExecutorService speedScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "automation-manager-speed");
        t.setDaemon(true);
        return t;
    });
    private static ScheduledFuture<?> speedTask = null;
    private static Double savedStandaloneWalkSpeedKmh = null;
    private static boolean managerStartedWalk = false;
    private static boolean awaitingPresetPois;
    private static boolean managerStartedVgp = false;
    private static String autoWalkNote = "";

    public static void read(Properties p) { prefs.read(p); }
    public static void write(Properties p) { prefs.write(p); }

    public static boolean active() { return prefs.active(); }
    static Object sessionToken() { return prefs.sessionToken(); }

    public static synchronized void setActive(boolean on) {
        setActive(on, false);
    }

    private static void setActive(boolean on, boolean actionPreset) {
        if (prefs.active() == on) return;
        if (on) savedStandaloneWalkSpeedKmh = Control.walkSpeedKmh();
        prefs.setActive(on, actionPreset);
        if (on) {
            applyCurrentWalkSpeed();
            rescheduleWalkSpeedTimer();
        } else {
            cancelPendingPresetWalk();
            cancelWalkSpeedTimer();
            if (managerStartedVgp) {
                Control.setVgpEnabled(false);
                managerStartedVgp = false;
            }
            if (managerStartedWalk) {
                Control.stopManagedWalk();
                managerStartedWalk = false;
                autoWalkNote = "";
            }
            if (savedStandaloneWalkSpeedKmh != null) {
                Control.applyManagedWalkSpeedKmh(savedStandaloneWalkSpeedKmh);
                savedStandaloneWalkSpeedKmh = null;
            }
        }
        Control.event("automation-manager", on
            ? "ON; autoAreaCatch=" + prefs.savedAutoAreaCatchRadiusM() + " m; autoAreaSpin=" + prefs.savedAutoAreaSpinRadiusM() + " m; walkSpeed=" + prefs.resolveWalkSpeedKmh() + " km/h"
            : "OFF; temporary overrides released");
    }

    /**
     * One-tap action button entry point: starts or stops the full Automation Manager preset
     * (radii, walk speed, auto-walk POIs if enabled, and the catch/spin engine lanes).
     */
    public static synchronized void togglePreset(double[][] poiPoints) {
        setPresetEnabled(!prefs.active(), poiPoints);
    }

    static synchronized void setPresetEnabled(boolean enabled, double[][] poiPoints) {
        if (enabled == prefs.active()) return;
        if (!enabled) {
            setActive(false);
            return;
        }
        setActive(true, true);
        if (!Control.vgpEnabled()) {
            Control.setVgpEnabled(true);
            managerStartedVgp = Control.vgpEnabled();
        }
        if (prefs.autoWalkEnabled()) {
            awaitingPresetPois = true;
            autoWalkNote = "Waiting for nearby POIs…";
            onPresetPois(poiPoints);
        }
    }

    static synchronized boolean awaitingPresetPois() { return awaitingPresetPois; }

    static synchronized void onPresetPois(double[][] points) {
        if (awaitingPresetPois && points != null && points.length > 0) {
            startAutoWalkFromPoints(points);
        }
    }

    private static void cancelPendingPresetWalk() {
        if (awaitingPresetPois) {
            awaitingPresetPois = false;
            autoWalkNote = "";
        }
    }

    public static boolean showActionButton() { return prefs.showActionButton(); }

    static boolean batchCatch() { return prefs.batchCatch(); }

    static void setBatchCatch(boolean enabled) {
        prefs.setBatchCatch(enabled);
        Control.saveSettings();
    }

    static boolean batchCatchActive() { return prefs.batchCatchActive(); }

    static boolean presetActive() { return prefs.presetActive(); }

    static int smartCatchSpeed() { return prefs.smartCatchSpeed(SmartCatchSettings.speed()); }

    static void setSmartCatchSpeed(int speed) {
        prefs.setSmartCatchSpeed(speed);
        Control.saveSettings();
    }

    public static synchronized void setShowActionButton(boolean show) {
        prefs.setShowActionButton(show);
        Control.saveSettings();
        Control.event("automation-manager-action-button", show ? "ON" : "OFF");
    }

    private static synchronized void applyCurrentWalkSpeed() {
        int kmh = prefs.resolveWalkSpeedKmh();
        if (kmh >= 0) Control.applyManagedWalkSpeedKmh(kmh);
    }

    private static synchronized void cancelWalkSpeedTimer() {
        if (speedTask != null) {
            speedTask.cancel(false);
            speedTask = null;
        }
    }

    private static synchronized void rescheduleWalkSpeedTimer() {
        cancelWalkSpeedTimer();
        if (!prefs.active() || !prefs.randomizeWalkSpeed()) return;
        int intervalS = prefs.walkSpeedIntervalS();
        speedTask = speedScheduler.scheduleAtFixedRate(() -> {
            synchronized (AutomationManager.class) {
                if (!prefs.active() || !prefs.randomizeWalkSpeed()) {
                    cancelWalkSpeedTimer();
                    return;
                }
                int rolled = prefs.rollRandomWalkSpeedOverride();
                Control.applyManagedWalkSpeedKmh(rolled);
                Control.event("automation-manager-walk-speed", rolled + " km/h (random)");
            }
        }, intervalS, intervalS, TimeUnit.SECONDS);
    }

    public static boolean randomizeRadii() { return prefs.randomizeRadii(); }

    public static void setRandomizeRadii(boolean on) {
        prefs.setRandomizeRadii(on);
        Control.saveSettings();
        Control.event("automation-manager-randomize", on ? "ON" : "OFF");
    }

    public static int savedWalkSpeedKmh() { return prefs.savedWalkSpeedKmh(); }

    public static synchronized void setWalkSpeedKmh(int kmh) {
        prefs.setWalkSpeedKmh(kmh);
        if (prefs.active() && !prefs.randomizeWalkSpeed()) {
            Control.applyManagedWalkSpeedKmh(kmh);
        }
        Control.saveSettings();
        Control.event("automation-manager-walk-speed", kmh + " km/h");
    }

    public static boolean randomizeWalkSpeed() { return prefs.randomizeWalkSpeed(); }

    public static synchronized void setRandomizeWalkSpeed(boolean on) {
        prefs.setRandomizeWalkSpeed(on);
        if (prefs.active()) {
            applyCurrentWalkSpeed();
            rescheduleWalkSpeedTimer();
        }
        Control.saveSettings();
        Control.event("automation-manager-walk-speed-randomize", on ? "ON" : "OFF");
    }

    public static int walkSpeedRandomMinKmh() { return prefs.walkSpeedRandomMinKmh(); }

    public static synchronized void setWalkSpeedRandomMinKmh(int kmh) {
        prefs.setWalkSpeedRandomMinKmh(kmh);
        Control.saveSettings();
    }

    public static int walkSpeedRandomMaxKmh() { return prefs.walkSpeedRandomMaxKmh(); }

    public static synchronized void setWalkSpeedRandomMaxKmh(int kmh) {
        prefs.setWalkSpeedRandomMaxKmh(kmh);
        Control.saveSettings();
    }

    public static int walkSpeedIntervalS() { return prefs.walkSpeedIntervalS(); }

    public static synchronized void setWalkSpeedIntervalS(int seconds) {
        prefs.setWalkSpeedIntervalS(seconds);
        if (prefs.active() && prefs.randomizeWalkSpeed()) rescheduleWalkSpeedTimer();
        Control.saveSettings();
    }

    public static int effectiveWalkSpeedKmh() { return prefs.resolveWalkSpeedKmh(); }

    public static Integer runtimeWalkSpeedOverrideKmh() { return prefs.runtimeWalkSpeedOverrideKmh(); }

    public static boolean autoWalkEnabled() { return prefs.autoWalkEnabled(); }

    public static synchronized void setAutoWalkEnabled(boolean on) {
        prefs.setAutoWalkEnabled(on);
        if (!on) cancelPendingPresetWalk();
        if (!on && managerStartedWalk) {
            Control.stopManagedWalk();
            managerStartedWalk = false;
            autoWalkNote = "";
        }
        Control.saveSettings();
        Control.event("automation-manager-autowalk", on ? "ON" : "OFF");
    }

    public static int autoWalkPoiCount() { return prefs.autoWalkPoiCount(); }

    public static synchronized void setAutoWalkPoiCount(int count) {
        prefs.setAutoWalkPoiCount(count);
        Control.saveSettings();
    }

    public static boolean autoWalkLoop() { return prefs.autoWalkLoop(); }

    public static synchronized void setAutoWalkLoop(boolean loop) {
        prefs.setAutoWalkLoop(loop);
        Control.saveSettings();
    }

    public static synchronized String autoWalkNote() { return autoWalkNote; }

    /**
     * Plans and starts an optimized POI walk route (2-opt + spin-radius coverage pruning).
     * Reuses {@link AutoWalkPlanner} and {@link Control#startAutoWalk(double[][], boolean)}.
     */
    public static synchronized String startAutoWalkFromPoints(double[][] points) {
        cancelPendingPresetWalk();
        if (!prefs.active()) {
            autoWalkNote = "Enable Automation Manager first.";
            return autoWalkNote;
        }
        if (points == null || points.length == 0) {
            autoWalkNote = "No nearby POIs loaded yet. Move around in-game, then try again.";
            return autoWalkNote;
        }
        double coverM = prefs.resolveAutoAreaSpinRadiusM() > 0 ? prefs.resolveAutoAreaSpinRadiusM() : 0;
        AutoWalkPlanner.Plan plan;
        try {
            plan = AutoWalkPlanner.planOptimized(
                Control.engine.latitude, Control.engine.longitude, points,
                prefs.autoWalkPoiCount(), coverM, prefs.autoWalkLoop());
        } catch (IllegalArgumentException e) {
            autoWalkNote = e.getMessage();
            return autoWalkNote;
        }
        if (plan.empty()) {
            autoWalkNote = "No valid nearby POIs loaded yet.";
            return autoWalkNote;
        }
        try {
            Control.startAutoWalk(plan.route, prefs.autoWalkLoop());
        } catch (IllegalArgumentException e) {
            autoWalkNote = e.getMessage();
            return autoWalkNote;
        }
        managerStartedWalk = true;
        autoWalkNote = "Walking " + plan.selected() + " POIs"
            + (plan.fewerThanRequested() ? " (of " + plan.available + " loaded)" : "")
            + (prefs.autoWalkLoop() ? " · loop" : "");
        Control.event("automation-manager-autowalk-started", autoWalkNote);
        return autoWalkNote;
    }

    /**
     * Advances the active manager route straight-line past any stop marked cooling in the live POI list.
     * Each entry in {@code coolingPoints} is {@code [lat, lon]}.
     */
    public static synchronized int advancePastCoolingStops(double[][] coolingPoints, int maxSkips) {
        if (!prefs.active() || !managerStartedWalk || coolingPoints == null || coolingPoints.length == 0) return 0;
        int skipped = 0;
        for (int s = 0; s < Math.max(1, maxSkips); s++) {
            double[] target = Control.currentRouteTarget();
            if (target == null) break;
            boolean isCooling = false;
            for (double[] cp : coolingPoints) {
                if (cp == null || cp.length < 2) continue;
                if (AutoWalkPlanner.meters(target[0], target[1], cp[0], cp[1]) <= 5.0) {
                    isCooling = true;
                    break;
                }
            }
            if (!isCooling) break;
            if (!Control.skipCurrentWalkStop()) break;
            skipped++;
        }
        return skipped;
    }

    public static void stop() { setActive(false); }

    public static synchronized void releaseTemporaryOverrides() {
        prefs.releaseTemporaryOverrides();
        if (prefs.active()) applyCurrentWalkSpeed();
    }

    public static void resetRuntime() { setActive(false); }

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

    public static boolean pauseDuringCooldown() { return prefs.pauseDuringCooldown(); }

    public static synchronized void setPauseDuringCooldown(boolean pause) {
        prefs.setPauseDuringCooldown(pause);
        Control.saveSettings();
        Control.event("automation-manager-cooldown-pause", pause ? "ON" : "OFF");
    }

    public static boolean cooldownPaused() {
        return prefs.isCooldownPaused(Cooldown.remaining() > 0);
    }

    /**
     * Resolved Auto Area Catch radius (0..50 m) inside manager scope, or
     * {@link AutomationManagerPreferences#UNMANAGED_RADIUS_M} (-1) when inactive.
     */
    public static int effectiveAutoAreaCatchRadiusM() {
        if (cooldownPaused()) return 0;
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
        if (cooldownPaused()) return 0;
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
        return cooldownPaused() || prefs.isCatchLaneHeld(ShinyScanner.enabled());
    }

    /** True when the manager owns operation and blocks only the spin lane (radius 0). */
    public static boolean spinLaneHeld() {
        return cooldownPaused() || prefs.isSpinLaneHeld();
    }

    static String catchHeldStatus(int wantedOptions) {
        if (!catchLaneHeld()) return "";
        if (cooldownPaused()) {
            return "Paused: Catch & Spin paused during cooldown";
        }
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
        String speedSaved = AutomationManagerPreferences.formatWalkSpeed(savedWalkSpeedKmh());
        if (!active()) {
            return "Inactive (saved Catch: " + catchSaved + ", Spin: " + spinSaved + ", Speed: " + speedSaved + ")";
        }
        int effSpeed = effectiveWalkSpeedKmh();
        Integer ovSpeed = runtimeWalkSpeedOverrideKmh();
        String speedState = "Speed: " + AutomationManagerPreferences.formatWalkSpeed(effSpeed)
            + (ovSpeed != null ? " (temp)" : "");
        if (cooldownPaused()) {
            return "Active · Catch & Spin paused during cooldown (saved Catch: " + catchSaved + ", Spin: " + spinSaved + ") · " + speedState;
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
        return "Active · " + catchState + " · " + spinState + " · " + speedState;
    }
}
