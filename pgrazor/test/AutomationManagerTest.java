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

        Properties written = new Properties();
        prefs.write(written);
        check(written.size() == 3, "Only saved manager settings may persist: " + written);
        check("30".equals(written.getProperty("automationManagerAutoAreaCatchM")), "Saved catch key mismatch");
        check("45".equals(written.getProperty("automationManagerAutoAreaSpinM")), "Saved spin key mismatch");
        check("false".equals(written.getProperty("automationManagerRandomizeRadii")), "Saved randomize key mismatch");
        check(!written.containsKey("areaCatch"), "Must never write standalone areaCatch");
        check(!written.containsKey("radiusSpin"), "Must never write standalone radiusSpin");

        AutomationManagerPreferences restored = new AutomationManagerPreferences();
        restored.read(written);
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

        // Randomize radii on start (Catch 15..50 m, Spin 15..80 m); 0 m lanes stay paused.
        prefs.setAutoAreaCatchRadiusM(30);
        prefs.setAutoAreaSpinRadiusM(30);
        prefs.setRandomizeRadii(true);
        for (int i = 0; i < 20; i++) {
            prefs.setActive(true);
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
        check(prefs.resolveAutoAreaCatchRadiusM(false) == 0, "Randomize must leave 0 m paused catch lane Off");
        check(prefs.resolveAutoAreaSpinRadiusM() >= 15 && prefs.resolveAutoAreaSpinRadiusM() <= 80,
            "Randomize must still roll enabled spin lane");
        prefs.setRandomizeRadii(false);
        check(prefs.runtimeAutoAreaSpinOverrideM() == null, "Turning randomize off clears temp overrides");
        prefs.setActive(false);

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
        System.out.println("PASS: AutomationManager Phase 1.2 Auto Area Catch & Spin");
    }
}
