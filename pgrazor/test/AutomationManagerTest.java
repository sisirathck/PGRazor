package dev.pgrazor;

import java.io.File;
import java.io.FileInputStream;
import java.util.Properties;

/** Focused regression tests for Automation Manager Phase 1.1 (Auto Area Catch) and Phase 1.2 (Auto Area Spin). */
public final class AutomationManagerTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void reject(Runnable action, String message) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError(message);
    }

    private static void setForeground(boolean value) throws Exception {
        java.lang.reflect.Field field = Control.class.getDeclaredField("foreground");
        field.setAccessible(true);
        field.setBoolean(null, value);
    }

    private static void setDesired(boolean value) throws Exception {
        java.lang.reflect.Field field = Control.class.getDeclaredField("desiredEnabled");
        field.setAccessible(true);
        field.setBoolean(null, value);
    }

    private static void resetRuntimeControls() throws Exception {
        AutomationManager.resetRuntime();
        ShinyScanner.scanning = false;
        Cooldown.remaining = 0;
        Control.setVgpStopOnCooldown(false);
        Control.setVgpTimerMinutes(0);
        Control.setVgpEnabled(false);
        Control.setAreaCatch(0);
        Control.setVgpOptions(3);
    }

    public static void main(String[] args) throws Exception {
        // 1. Pure preference validation, isolation, and persistence contract.
        AutomationManagerPreferences prefs = new AutomationManagerPreferences();
        check(!prefs.active(), "Manager must default inactive");
        check(prefs.savedAutoAreaCatchRadiusM() == 30, "Default saved catch radius must be 30");
        check(prefs.savedAutoAreaSpinRadiusM() == 30, "Default saved spin radius must be 30");
        check(prefs.resolveAutoAreaCatchRadiusM(false) == -1, "Inactive manager must return unmanaged (-1) for catch");
        check(prefs.resolveAutoAreaCatchRadiusM(true) == -1, "Inactive manager ignores scanner state");
        check(prefs.resolveAutoAreaSpinRadiusM() == -1, "Inactive manager must return unmanaged (-1) for spin");
        check(!prefs.isCatchLaneHeld(false), "Inactive manager must not hold catch lane");
        check(!prefs.isSpinLaneHeld(), "Inactive manager must not hold spin lane");

        for (int r : new int[]{0, 1, 15, 30, 50}) {
            prefs.setAutoAreaCatchRadiusM(r);
            check(prefs.savedAutoAreaCatchRadiusM() == r, "Accepted catch radius mismatch: " + r);
        }
        for (int bad : new int[]{-1, -50, 51, 80, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            int before = prefs.savedAutoAreaCatchRadiusM();
            reject(() -> prefs.setAutoAreaCatchRadiusM(bad), "Invalid catch radius accepted: " + bad);
            check(prefs.savedAutoAreaCatchRadiusM() == before, "Invalid catch radius mutated state");
        }
        for (int r : new int[]{0, 1, 30, 50, 80}) {
            prefs.setAutoAreaSpinRadiusM(r);
            check(prefs.savedAutoAreaSpinRadiusM() == r, "Accepted spin radius mismatch: " + r);
        }
        for (int bad : new int[]{-1, -80, 81, 120, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            int before = prefs.savedAutoAreaSpinRadiusM();
            reject(() -> prefs.setAutoAreaSpinRadiusM(bad), "Invalid spin radius accepted: " + bad);
            check(prefs.savedAutoAreaSpinRadiusM() == before, "Invalid spin radius mutated state");
        }

        prefs.setAutoAreaCatchRadiusM(30);
        prefs.setAutoAreaSpinRadiusM(45);
        prefs.setActive(true);
        prefs.setRuntimeAutoAreaCatchOverrideM(15);
        prefs.setRuntimeAutoAreaSpinOverrideM(20);
        check(prefs.resolveAutoAreaCatchRadiusM(false) == 15, "Runtime catch override must take precedence");
        check(prefs.resolveAutoAreaSpinRadiusM() == 20, "Runtime spin override must take precedence");
        check(prefs.resolveAutoAreaCatchRadiusM(true) == 0, "Shiny Scanner must suspend active catch radius to 0");
        check(prefs.resolveAutoAreaSpinRadiusM() == 20, "Shiny Scanner must not suspend spin radius");
        check(prefs.isAutoAreaCatchSuspended(true), "Suspension flag must be reported");
        check(prefs.savedAutoAreaCatchRadiusM() == 30 && prefs.savedAutoAreaSpinRadiusM() == 45, "Suspension/override must preserve saved radii");

        check(prefs.catchAndSpinWhileTraveling(), "Traveling defaults to catch and spin");
        prefs.setCatchAndSpinWhileTraveling(false);
        Properties written = new Properties();
        prefs.write(written);
        check(written.size() == 15, "Only saved manager settings may persist: " + written);
        check("true".equals(written.getProperty("automationManagerBatchCatch")), "AM must default to Batch Catch");
        check("false".equals(written.getProperty("automationManagerShowActionButton")), "Saved action button key mismatch");
        check("true".equals(written.getProperty("automationManagerPauseDuringCooldown")), "Saved cooldown pause key mismatch");
        check("30".equals(written.getProperty("automationManagerAutoAreaCatchM")), "Saved catch key mismatch");
        check("45".equals(written.getProperty("automationManagerAutoAreaSpinM")), "Saved spin key mismatch");
        check("false".equals(written.getProperty("automationManagerRandomizeRadii")), "Saved randomize key mismatch");
        check("10".equals(written.getProperty("automationManagerWalkSpeedKmh")), "Saved walk speed key mismatch");
        check("false".equals(written.getProperty("automationManagerRandomizeWalkSpeed")), "Saved randomize walk speed key mismatch");
        check("7".equals(written.getProperty("automationManagerWalkSpeedRandomMinKmh")), "Saved random speed min mismatch");
        check("13".equals(written.getProperty("automationManagerWalkSpeedRandomMaxKmh")), "Saved random speed max mismatch");
        check("60".equals(written.getProperty("automationManagerWalkSpeedIntervalS")), "Saved random speed interval mismatch");
        check("false".equals(written.getProperty("automationManagerAutoWalkEnabled")), "Saved auto walk enabled mismatch");
        check("150".equals(written.getProperty("automationManagerAutoWalkPoiCount")), "Saved auto walk POI count mismatch");
        check("true".equals(written.getProperty("automationManagerAutoWalkLoop")), "Saved auto walk loop mismatch");
        check(!written.containsKey("areaCatch"), "Must never write standalone areaCatch");
        check(!written.containsKey("radiusSpin"), "Must never write standalone radiusSpin");

        AutomationManagerPreferences restored = new AutomationManagerPreferences();
        restored.read(written);
        check(!restored.catchAndSpinWhileTraveling(), "Travel catch and spin preference survives reload");
        check(!restored.active() && restored.savedAutoAreaCatchRadiusM() == 30 && restored.savedAutoAreaSpinRadiusM() == 45,
            "Reload must stay inactive with saved 30/45 m");
        check(restored.resolveAutoAreaCatchRadiusM(false) == -1 && restored.resolveAutoAreaSpinRadiusM() == -1,
            "Reloaded inactive manager stays unmanaged");

        for (String corrupt : new String[]{"", "abc", "-1", "51", "30.5"}) {
            Properties badProps = new Properties();
            badProps.setProperty("automationManagerAutoAreaCatchM", corrupt);
            restored.read(badProps);
            check(restored.savedAutoAreaCatchRadiusM() == 30, "Corrupt catch value must fall back to 30: " + corrupt);
        }
        for (String corrupt : new String[]{"", "abc", "-1", "81", "30.5"}) {
            Properties badProps = new Properties();
            badProps.setProperty("automationManagerAutoAreaSpinM", corrupt);
            restored.read(badProps);
            check(restored.savedAutoAreaSpinRadiusM() == 30, "Corrupt spin value must fall back to 30: " + corrupt);
        }
        restored.read(new Properties());
        check(restored.savedAutoAreaCatchRadiusM() == 30 && restored.savedAutoAreaSpinRadiusM() == 30,
            "Missing values must reset to 30");

        prefs.setActive(false);
        check(prefs.runtimeAutoAreaCatchOverrideM() == null && prefs.runtimeAutoAreaSpinOverrideM() == null,
            "Deactivating manager must release temporary overrides");

        // Randomize radii after the startup minute (Catch 15..50 m, Spin 15..80 m); 0 m lanes stay paused.
        prefs.setAutoAreaCatchRadiusM(30);
        prefs.setAutoAreaSpinRadiusM(30);
        prefs.setRandomizeRadii(true);
        for (int i = 0; i < 20; i++) {
            prefs.setActive(true);
            check(prefs.resolveAutoAreaCatchRadiusM(false) == 30 && prefs.resolveAutoAreaSpinRadiusM() == 30,
                "Initial scan must use configured radii");
            prefs.finishStartupRanges();
            int rc = prefs.resolveAutoAreaCatchRadiusM(false);
            int rs = prefs.resolveAutoAreaSpinRadiusM();
            check(rc >= 15 && rc <= 50, "Random catch out of range: " + rc);
            check(rs >= 15 && rs <= 80, "Random spin out of range: " + rs);
            check(prefs.savedAutoAreaCatchRadiusM() == 30 && prefs.savedAutoAreaSpinRadiusM() == 30,
                "Randomize must not overwrite saved radii");
            prefs.setActive(false);
        }
        prefs.setAutoAreaCatchRadiusM(0);
        prefs.setActive(true);
        prefs.finishStartupRanges();
        check(prefs.resolveAutoAreaCatchRadiusM(false) == 0, "Randomize must leave 0 m paused catch lane Off");
        check(prefs.resolveAutoAreaSpinRadiusM() >= 15 && prefs.resolveAutoAreaSpinRadiusM() <= 80,
            "Randomize must still roll enabled spin lane");
        prefs.setAutoAreaCatchRadiusM(30);
        prefs.setRandomizeRadii(true);
        int randomizedSpin = prefs.resolveAutoAreaSpinRadiusM();
        check(prefs.runtimeAutoAreaCatchOverrideM() != null, "Randomize must roll a catch radius");
        prefs.setAutoAreaCatchRadiusM(0);
        check(prefs.isCatchLaneHeld(false), "Setting catch to 0 must immediately override the randomized radius");
        prefs.setAutoAreaCatchRadiusM(8);
        check(prefs.resolveAutoAreaCatchRadiusM(false) == 8, "A manual catch radius must apply in the current session");
        check(prefs.resolveAutoAreaSpinRadiusM() == randomizedSpin, "Changing catch must preserve the spin radius");
        prefs.setAutoAreaSpinRadiusM(0);
        check(prefs.isSpinLaneHeld(), "Manual spin Off must override the randomized radius");
        prefs.setAutoAreaSpinRadiusM(7);
        check(prefs.resolveAutoAreaSpinRadiusM() == 7 && prefs.resolveAutoAreaCatchRadiusM(false) == 8,
            "Editing spin must apply immediately and preserve catch");
        prefs.setRandomizeRadii(false);
        check(prefs.runtimeAutoAreaSpinOverrideM() == null, "Turning randomize off clears temp overrides");
        prefs.setActive(false);

        // Global walking speed + configurable min/max/interval randomization.
        check(prefs.savedWalkSpeedKmh() == 10, "Default walk speed must be 10 km/h");
        check(prefs.walkSpeedRandomMinKmh() == 7 && prefs.walkSpeedRandomMaxKmh() == 13, "Default random speed range must be 7..13 km/h");
        check(prefs.walkSpeedIntervalS() == 60, "Default randomize interval must be 60 s");
        prefs.setWalkSpeedRandomMinKmh(7);
        prefs.setWalkSpeedRandomMaxKmh(13);
        prefs.setRandomizeWalkSpeed(true);
        for (int i = 0; i < 20; i++) {
            prefs.setActive(true);
            int rs = prefs.resolveWalkSpeedKmh();
            check(rs >= 7 && rs <= 13, "Random walk speed out of range: " + rs);
            prefs.setActive(false);
            check(prefs.runtimeWalkSpeedOverrideKmh() == null, "Deactivating clears walk speed override");
        }
        prefs.setWalkSpeedRandomMinKmh(20);
        check(prefs.walkSpeedRandomMaxKmh() == 20, "Raising min above max clamps max");
        prefs.setWalkSpeedRandomMaxKmh(10);
        check(prefs.walkSpeedRandomMinKmh() == 10, "Lowering max below min clamps min");
        reject(() -> prefs.setWalkSpeedKmh(-1), "Negative walk speed must be rejected");
        reject(() -> prefs.setWalkSpeedKmh(31), "Walk speed > 30 must be rejected");
        reject(() -> prefs.setWalkSpeedIntervalS(5), "Interval < 10 s must be rejected");
        prefs.setRandomizeWalkSpeed(false);
        prefs.setWalkSpeedKmh(10);
        prefs.setWalkSpeedRandomMinKmh(7);
        prefs.setWalkSpeedRandomMaxKmh(13);

        // Phase 1.4: Auto-walk POIs (default 150), 2-opt optimization, and spin-radius coverage pruning.
        check(!prefs.showActionButton(), "Action button must default off");
        prefs.setShowActionButton(true);
        check(prefs.showActionButton(), "Action button toggle must update");
        prefs.setShowActionButton(false);
        check(!prefs.autoWalkEnabled(), "Auto-walk must default off");
        check(prefs.autoWalkPoiCount() == 150, "Default auto-walk POI count must be 150");
        check(prefs.autoWalkLoop(), "Default auto-walk loop must be true");
        reject(() -> prefs.setAutoWalkPoiCount(0), "POI count 0 must be rejected");
        reject(() -> prefs.setAutoWalkPoiCount(5001), "POI count > 5000 must be rejected");
        double[][] cluster = new double[][]{
            {12.9716, 77.5946}, {12.9717, 77.59465}, // within ~12 m of first
            {12.9730, 77.5946}, {12.9730, 77.5960}, {12.9716, 77.5960}
        };
        AutoWalkPlanner.Plan pruned = AutoWalkPlanner.planOptimized(12.9715, 77.5946, cluster, 150, 30.0, true);
        check(pruned.selected() == 4, "Coverage pruning should collapse tight cluster: " + pruned.selected());
        check(pruned.available == 5, "Plan available must report original unique POI count");
        AutoWalkPlanner.Plan nn = AutoWalkPlanner.plan(12.9715, 77.5946, cluster, 5);
        AutoWalkPlanner.Plan opt = AutoWalkPlanner.planOptimized(12.9715, 77.5946, cluster, 5, 0, true);
        double nnLen = AutoWalkPlanner.routeLengthMeters(12.9715, 77.5946, nn.route, true);
        double optLen = AutoWalkPlanner.routeLengthMeters(12.9715, 77.5946, opt.route, true);
        check(optLen <= nnLen + 1e-3, "2-opt must never lengthen the route: " + optLen + " vs " + nnLen);

        resetRuntimeControls();
        setForeground(true);
        setDesired(true);
        AutomationManager.setAutoWalkEnabled(true);
        Control.setVgpOverlay(false);
        Control.setVgpEnabled(true);
        check(!Control.vgpEnabled(), "Standalone Autopilot still requires its button");
        AutomationManager.setPresetEnabled(true, null);
        check(Control.vgpEnabled() && !Control.vgpOverlay(), "AM must run with the standalone button hidden");
        AutomationManager.setPresetEnabled(true, null);
        check(AutomationManager.batchCatchActive() && (Control.vgpOptions() >>> 8) == 31,
            "The AM preset must send its 30 m batch radius");
        check(!Control.autoThrow() && !Control.autoThrowOnMap() && Control.areaCatch() == 0,
            "Batch Catch must leave all manual catch options off");
        check(Control.smartCatchConfig().startsWith("14;1;"),
            "Batch Catch must enable its Smart Catch seed without changing the saved settings");
        Control.setVgpOptions(2);
        check((Control.vgpOptions() & 1) != 0 && Control.vgpOptionsSetting() == 2,
            "Batch Catch supplies its own seed lane without changing standalone Autopilot");
        Control.setVgpOptions(3);
        MultiAccount.paused = true;
        check((Control.vgpOptions() >>> 8) == 1, "Manual raid review must suspend new batches");
        MultiAccount.paused = false;
        AutomationManager.setAutoAreaCatchRadiusM(0);
        check((Control.vgpOptions() >>> 8) == 1 && (Control.vgpOptions() & 1) == 0,
            "At 0 m, Batch Catch mode must stay selected while the catch lane is held");
        AutomationManager.setAutoAreaCatchRadiusM(30);
        AutomationManager.setBatchCatch(false);
        check(Control.vgpEnabled(), "Smart Catch must keep running with the standalone button hidden");
        Properties smart = new Properties();
        smart.setProperty("smartCatchSpeed", "4");
        SmartCatchSettings.read(smart);
        check("4".equals(Control.smartCatchConfig().split(";", -1)[15]), "Smart Catch must send the selected speed");
        smart.setProperty("smartCatchSpeed", "5");
        SmartCatchSettings.read(smart);
        check("2".equals(Control.smartCatchConfig().split(";", -1)[15]), "AM must use one encounter at a time");
        AutomationManager.setSmartCatchSpeed(1);
        check("1".equals(Control.smartCatchConfig().split(";", -1)[15]) && SmartCatchSettings.speed() == 5,
            "AM catch speed must be independent of standalone speed");
        SmartCatchSettings.read(new Properties());
        check((Control.vgpOptions() >>> 8) == 0 && (Control.vgpOptions() & 1) == 1,
            "Switching to Smart Catch must restore Autopilot catch ownership");
        AutomationManager.setBatchCatch(true);
        check(AutomationManager.awaitingPresetPois(), "Early AM tap must wait for POIs");
        AutomationManager.onPresetPois(new double[0][]);
        check(AutomationManager.awaitingPresetPois(), "An empty snapshot must keep the walk pending");
        AutomationManager.onPresetPois(cluster);
        check(!AutomationManager.awaitingPresetPois() && AutomationManager.autoWalkNote().startsWith("Walking "),
            "The first usable snapshot must start the preset walk");
        double beforeStopLat = Control.engine.latitude;
        double beforeStopLon = Control.engine.longitude;
        AutomationManager.resetRuntime();
        check(!Control.vgpEnabled() && !Control.vgpOverlay(), "AM stop must restore hidden, inactive Autopilot");
        check(!Control.engine.walking && Control.engine.enabled
            && Control.engine.latitude == beforeStopLat && Control.engine.longitude == beforeStopLon,
            "Stopping AM must stop walking and preserve the active location");
        AutomationManager.togglePreset(null);
        AutomationManager.togglePreset(null);
        AutomationManager.onPresetPois(cluster);
        check(!AutomationManager.active() && !AutomationManager.awaitingPresetPois()
            && AutomationManager.autoWalkNote().isEmpty(), "Stopping AM must cancel the pending walk");

        AutomationManagerPlan.Duration estimate = new AutomationManagerPlan.Duration();
        estimate.walk(1000, 5, 10);
        check(estimate.low == 360 && estimate.high == 720, "Use both ends of the walk speed range");
        estimate.add(30, 120);
        check(estimate.low == 390 && estimate.high == 840, "Accumulate task and travel times");
        estimate.walk(100, 0, 10);
        estimate.add(10, 30);
        check(estimate.high < 0 && estimate.low == 436, "A possible pause prevents a finite upper bound");
        check("1 hr 5 min".equals(AutomationManagerPlan.Duration.format(3900)), "Format long plans");

        // The controller fixture exposes pending tasks and completion independently.
        AutomationManagerPlan.Step daily = new AutomationManagerPlan.Step("daily", 7 | 64, 150, false, 0, 16, 5, -1, 22, 11);
        AutomationManagerPlan.Step walk = new AutomationManagerPlan.Step(0, 3, false, -1, -1, 8);
        AutomationManager.replaceActivities(java.util.Arrays.asList(daily, walk));
        Properties roundTrip = new Properties();
        AutomationManager.write(roundTrip);
        AutomationManager.read(roundTrip);
        check(AutomationManager.activities().size() == 2, "Save both activities in priority order");
        int original = AutomationManager.savedAutoAreaCatchRadiusM();
        EzDailies.pendingMask = daily.dailyMask & ~1;
        AutomationManager.togglePreset(cluster);
        check(EzDailies.started == EzDailies.pendingMask && !AutomationManager.awaitingPresetPois(), "Only pending tasks run before walking");
        check(AutomationManager.effectiveAutoAreaCatchRadiusM() == 0 && AutomationManager.effectiveWalkSpeedKmh() == 5,
            "Apply activity overrides including explicit zero");
        AutomationManager.tickPlan(false);
        check(AutomationManager.currentActivity() == 0, "Do not pass an unfinished checklist");
        EzDailies.routeActive = true;
        AutomationManager.tickPlan(false);
        check(AutomationManager.effectiveAutoAreaCatchRadiusM() == original
                && AutomationManager.effectiveAutoAreaSpinRadiusM() == 22
                && AutomationManager.effectiveWalkSpeedKmh() == 11 && Control.engine.speedKmh == 11,
            "Daily Route inherits global catch and applies its own spin and walking speed");
        EzDailies.routeActive = false;
        AutomationManager.tickPlan(false);
        check(AutomationManager.effectiveAutoAreaCatchRadiusM() == 0
                && AutomationManager.effectiveAutoAreaSpinRadiusM() == 16 && Control.engine.speedKmh == 5,
            "The next daily task uses the checklist settings again");
        EzDailies.state = 1;
        AutomationManager.tickPlan(false);
        check(AutomationManager.currentActivity() == 1 && AutomationManager.awaitingPresetPois(),
            "Walk waits for fresh nearby data after dailies");
        check(AutomationManager.effectiveAutoAreaCatchRadiusM() == original && AutomationManager.effectiveWalkSpeedKmh() == 8,
            "Walk inherits global catch range without leaking daily overrides");
        AutomationManager.onPresetPois(cluster);
        check(Control.engine.walking, "Follow-up walk starts");
        AutomationManager.tickPlan(true);
        check(!AutomationManager.active() && !Control.engine.walking, "Manual input cancels the managed sequence");
        EzDailies.started = 0;
        EzDailies.pendingMask = 0;
        AutomationManager.togglePreset(cluster);
        check(EzDailies.started == 0 && Control.engine.walking, "Already complete checklist skips straight to walk");
        AutomationManager.stop();
        EzDailies.pendingMask = 511;
        AutomationManager.togglePreset(cluster);
        EzDailies.state = -1;
        AutomationManager.tickPlan(false);
        check(!AutomationManager.active() && !Control.engine.walking, "Failed daily must not start a walk");
        AutomationManager.replaceActivities(java.util.Collections.emptyList());

        // Cooldown pause holds both Catch & Spin lanes while keeping saved radii, then resumes when cooldown ends.
        resetRuntimeControls();
        AutomationManager.setAutoAreaCatchRadiusM(30);
        AutomationManager.setAutoAreaSpinRadiusM(45);
        AutomationManager.setPauseDuringCooldown(true);
        AutomationManager.setActive(true);
        Cooldown.remaining = 60_000;
        check(AutomationManager.cooldownPaused(), "Active cooldown must pause Catch & Spin when enabled");
        check(AutomationManager.effectiveAutoAreaCatchRadiusM() == 0, "Cooldown must hold catch radius at 0");
        check(AutomationManager.effectiveAutoAreaSpinRadiusM() == 0, "Cooldown must hold spin radius at 0");
        check(AutomationManager.savedAutoAreaCatchRadiusM() == 30 && AutomationManager.savedAutoAreaSpinRadiusM() == 45,
            "Cooldown pause must not overwrite saved radii");
        check(AutomationManager.status().contains("paused during cooldown"), "Status must report cooldown pause: " + AutomationManager.status());
        AutomationManager.setPauseDuringCooldown(false);
        check(!AutomationManager.cooldownPaused(), "Turning cooldown pause off must resume immediately");
        check(AutomationManager.effectiveAutoAreaCatchRadiusM() == 30 && AutomationManager.effectiveAutoAreaSpinRadiusM() == 45,
            "Radii must resume when cooldown pause is off");
        AutomationManager.setPauseDuringCooldown(true);
        Cooldown.remaining = 0;
        check(!AutomationManager.cooldownPaused(), "Ending cooldown must resume Catch & Spin");
        check(AutomationManager.effectiveAutoAreaCatchRadiusM() == 30 && AutomationManager.effectiveAutoAreaSpinRadiusM() == 45,
            "Radii must resume when cooldown hits 0");
        AutomationManager.setAutoWalkEnabled(false);

        // 2. Control integration: inactive manager leaves upstream v12 wire and standalone behavior untouched.
        resetRuntimeControls();
        Control.setAreaCatch(15);
        String unmanaged = Control.smartCatchConfig();
        String[] unmanagedParts = unmanaged.split(";", -1);
        check(unmanagedParts.length == 21 && "12".equals(unmanagedParts[0]), "Inactive manager must emit v12: " + unmanaged);
        check(Control.areaCatch() == 15 && Control.catchChanceConfig().contains("|15|"), "Manual Area Catch must stay untouched");
        check(Control.vgpOptions() == 3 && Control.vgpOptionsSetting() == 3, "Standalone vgpOptions must stay untouched");

        // 3. Active manager with catch radius 0 holds catch lane only, never alters standalone settings.
        AutomationManager.setAutoAreaCatchRadiusM(0);
        AutomationManager.setAutoAreaSpinRadiusM(30);
        AutomationManager.setActive(true);
        String managedZero = Control.smartCatchConfig();
        String[] zeroParts = managedZero.split(";", -1);
        check(zeroParts.length == 23 && "14".equals(zeroParts[0]) && "0".equals(zeroParts[21]) && "30".equals(zeroParts[22]),
            "Managed 0/30 must emit v14;...;0;30: " + managedZero);
        check(Control.vgpOptions() == 2 && Control.vgpOptionsSetting() == 3,
            "Managed 0 must mask catch lane only; vgpOptions=" + Control.vgpOptions() + " setting=" + Control.vgpOptionsSetting() + " held=" + AutomationManager.catchLaneHeld() + " active=" + AutomationManager.active() + " eff=" + AutomationManager.effectiveAutoAreaCatchRadiusM());

        setForeground(true);
        setDesired(true);
        Control.configureQuickSummary(true);
        Control.setQuickSummaryReady(true, "Ready");
        Control.setItemReady(true, "Ready");
        Control.setVgpReady(true, "Ready");
        Control.connect();
        Control.setVgpOverlay(true);
        Control.setVgpEnabled(true);
        check(Control.vgpAllowed(), "Spin lane must remain allowed when only catch is held");
        AutomationManager.setAutoAreaSpinRadiusM(0);
        check(Control.vgpOptions() == 0 && !Control.vgpAllowed(), "Both lanes Off must stop dispatch");
        AutomationManager.setAutoAreaCatchRadiusM(15);
        check(Control.vgpOptions() == 1 && Control.vgpAllowed(), "Spin Off must leave catching available");
        AutomationManager.setAutoAreaCatchRadiusM(0);
        AutomationManager.setAutoAreaSpinRadiusM(30);
        check("Spinning only: Auto Area Catch is Off".equals(Control.vgpStatus()), "Unexpected status: " + Control.vgpStatus());
        check(Control.vgpStatusNeedsAttention(), "Held status should demand attention");

        Control.setVgpOptions(1); // catch only
        check(Control.vgpOptions() == 0, "Catch-only options masked to 0");
        check(!Control.vgpAllowed(), "Catch-only VGP must be disallowed when managed radius is 0");
        check("Paused: Auto Area Catch is Off".equals(Control.vgpStatus()), "Unexpected catch-only status: " + Control.vgpStatus());
        Control.setVgpOptions(1 | 2 | Control.VGP_POWER_SPOTS);
        check(Control.vgpOptions() == (2 | Control.VGP_POWER_SPOTS), "Spin and Power Spots must stay enabled");

        // 4. Active manager with positive radii emits v14 without touching manual Area Catch.
        Control.setVgpOptions(3);
        for (int r : new int[]{1, 15, 30, 50}) {
            AutomationManager.setAutoAreaCatchRadiusM(r);
            AutomationManager.setAutoAreaSpinRadiusM(r + 30);
            String[] parts = Control.smartCatchConfig().split(";", -1);
            check(parts.length == 23 && "14".equals(parts[0]) && String.valueOf(r).equals(parts[21]) && String.valueOf(r + 30).equals(parts[22]),
                "Managed radius mismatch for " + r);
            check(Control.vgpOptions() == 3 && Control.vgpAllowed(), "Positive radius must allow catch lane");
            check(Control.areaCatch() == 15, "Manual Area Catch must remain independent");
        }

        // 5. Shiny Scanner temporarily suspends Auto Area Catch without persisting 0.
        AutomationManager.setAutoAreaCatchRadiusM(30);
        AutomationManager.setAutoAreaSpinRadiusM(60);
        ShinyScanner.scanning = true;
        check(AutomationManager.autoAreaCatchSuspended(), "Shiny Scanner must suspend Auto Area Catch");
        check(AutomationManager.savedAutoAreaCatchRadiusM() == 30, "Saved radius must not be erased");
        check(AutomationManager.autoAreaCatchRadiusM() == 0 && AutomationManager.effectiveAutoAreaCatchRadiusM() == 0, "Effective radius must be 0 while suspended");
        String[] suspendedParts = Control.smartCatchConfig().split(";", -1);
        check("14".equals(suspendedParts[0]) && "0".equals(suspendedParts[21]) && "60".equals(suspendedParts[22]),
            "Suspended wire must emit 0;60");
        check(Control.vgpOptions() == 2 && Control.vgpOptionsSetting() == 3, "Suspended must mask catch lane only");
        check("Spinning only: Auto Area Catch suspended while Shiny Scanner is on".equals(Control.vgpStatus()),
            "Unexpected suspended status: " + Control.vgpStatus());
        ShinyScanner.scanning = false;
        check(!AutomationManager.autoAreaCatchSuspended() && AutomationManager.effectiveAutoAreaCatchRadiusM() == 30,
            "Saved radius must resume once Shiny Scanner turns off");
        String[] resumedParts = Control.smartCatchConfig().split(";", -1);
        check("14".equals(resumedParts[0]) && "30".equals(resumedParts[21]) && "60".equals(resumedParts[22]),
            "Resumed wire must restore 30;60");

        // 6. Temporary runtime overrides clear on manual stop, disconnect, background, and manager stop.
        AutomationManager.setRuntimeAutoAreaCatchOverrideM(12);
        AutomationManager.setRuntimeAutoAreaSpinOverrideM(25);
        check("12".equals(Control.smartCatchConfig().split(";", -1)[21]), "Catch override must apply to wire");
        check("25".equals(Control.smartCatchConfig().split(";", -1)[22]), "Spin override must apply to wire");
        Control.setVgpEnabled(false);
        check(AutomationManager.runtimeAutoAreaCatchOverrideM() == null && AutomationManager.runtimeAutoAreaSpinOverrideM() == null,
            "Stopping Autopilot releases temporary overrides");
        check(AutomationManager.savedAutoAreaCatchRadiusM() == 30 && AutomationManager.savedAutoAreaSpinRadiusM() == 60,
            "Saved radii survive manual stop");

        AutomationManager.setRuntimeAutoAreaCatchOverrideM(18);
        AutomationManager.setRuntimeAutoAreaSpinOverrideM(40);
        Control.disconnect();
        check(AutomationManager.runtimeAutoAreaCatchOverrideM() == null && AutomationManager.runtimeAutoAreaSpinOverrideM() == null,
            "Disconnect releases temporary overrides");

        AutomationManager.setRuntimeAutoAreaCatchOverrideM(22);
        AutomationManager.setRuntimeAutoAreaSpinOverrideM(55);
        Control.suspendForBackground();
        android.os.Handler.drain();
        check(!AutomationManager.active() && AutomationManager.runtimeAutoAreaCatchOverrideM() == null && AutomationManager.runtimeAutoAreaSpinOverrideM() == null,
            "Backgrounding must stop manager and release overrides");
        check(AutomationManager.savedAutoAreaCatchRadiusM() == 30 && AutomationManager.savedAutoAreaSpinRadiusM() == 60,
            "Saved radii survive backgrounding");
        check("12".equals(Control.smartCatchConfig().split(";", -1)[0]), "Backgrounded manager restores v12 wire");

        // 7. Account/settings reload resets runtime state and keeps standalone areaCatch distinct.
        File dir = new File(args[0], "am-profile");
        if (!dir.mkdirs() && !dir.isDirectory()) throw new AssertionError("Cannot create test dir");
        android.app.Application app = new android.app.Application() {
            public File getFilesDir() { return dir; }
        };
        java.lang.reflect.Method load = Control.class.getDeclaredMethod("loadSettings", android.app.Application.class);
        load.setAccessible(true);
        load.invoke(null, app);
        Control.setAreaCatch(50);
        AutomationManager.setAutoAreaCatchRadiusM(25);
        AutomationManager.setAutoAreaSpinRadiusM(70);
        AutomationManager.setActive(true);
        AutomationManager.setRuntimeAutoAreaCatchOverrideM(10);
        AutomationManager.setRuntimeAutoAreaSpinOverrideM(15);
        Control.flushSettings(5000);

        Properties disk = new Properties();
        try (FileInputStream in = new FileInputStream(new File(dir, "pgrazor-settings-v1.properties"))) { disk.load(in); }
        check("25".equals(disk.getProperty("automationManagerAutoAreaCatchM")), "Manager catch setting must persist");
        check("70".equals(disk.getProperty("automationManagerAutoAreaSpinM")), "Manager spin setting must persist");
        check("50".equals(disk.getProperty("areaCatch")), "Standalone areaCatch must persist separately");
        check(!disk.containsKey("automationManagerActive"), "Active state must never persist");

        load.invoke(null, app);
        check(!AutomationManager.active(), "Reload must leave manager inactive");
        check(AutomationManager.runtimeAutoAreaCatchOverrideM() == null && AutomationManager.runtimeAutoAreaSpinOverrideM() == null,
            "Reload must clear temporary overrides");
        check(AutomationManager.savedAutoAreaCatchRadiusM() == 25 && AutomationManager.savedAutoAreaSpinRadiusM() == 70,
            "Reload must restore saved 25/70 m");
        check(Control.areaCatch() == 50, "Reload must restore standalone 50 m");
        check("12".equals(Control.smartCatchConfig().split(";", -1)[0]), "Reloaded inactive manager emits v12");

        resetRuntimeControls();
        System.out.println("PASS: AutomationManager Phase 1.4 Auto Area Catch, Spin, Walk Speed & POI Walk");
    }
}
