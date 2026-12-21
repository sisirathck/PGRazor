package dev.pgrazor;

import java.io.File;
import java.io.FileInputStream;
import java.util.Properties;

/** Focused regression tests for Automation Manager Phase 1.1 (Auto Area Catch, manager scope). */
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
        check(prefs.savedAutoAreaCatchRadiusM() == 0, "Default saved radius must be 0");
        check(prefs.resolveAutoAreaCatchRadiusM(false) == -1, "Inactive manager must return unmanaged (-1)");
        check(prefs.resolveAutoAreaCatchRadiusM(true) == -1, "Inactive manager ignores scanner state");
        check(!prefs.isCatchLaneHeld(false), "Inactive manager must not hold catch lane");

        for (int r : new int[]{0, 1, 15, 30, 50}) {
            prefs.setAutoAreaCatchRadiusM(r);
            check(prefs.savedAutoAreaCatchRadiusM() == r, "Accepted radius mismatch: " + r);
        }
        for (int bad : new int[]{-1, -50, 51, 80, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            int before = prefs.savedAutoAreaCatchRadiusM();
            reject(() -> prefs.setAutoAreaCatchRadiusM(bad), "Invalid radius accepted: " + bad);
            check(prefs.savedAutoAreaCatchRadiusM() == before, "Invalid radius mutated state");
        }

        prefs.setAutoAreaCatchRadiusM(30);
        prefs.setActive(true);
        prefs.setRuntimeAutoAreaCatchOverrideM(15);
        check(prefs.resolveAutoAreaCatchRadiusM(false) == 15, "Runtime override must take precedence");
        check(prefs.resolveAutoAreaCatchRadiusM(true) == 0, "Shiny Scanner must suspend active radius to 0");
        check(prefs.isAutoAreaCatchSuspended(true), "Suspension flag must be reported");
        check(prefs.savedAutoAreaCatchRadiusM() == 30, "Suspension/override must preserve saved radius");

        Properties written = new Properties();
        prefs.write(written);
        check(written.size() == 1, "Only saved manager setting may persist: " + written);
        check("30".equals(written.getProperty("automationManagerAutoAreaCatchM")), "Saved key mismatch");
        check(!written.containsKey("areaCatch"), "Must never write standalone areaCatch");

        AutomationManagerPreferences restored = new AutomationManagerPreferences();
        restored.read(written);
        check(!restored.active() && restored.savedAutoAreaCatchRadiusM() == 30, "Reload must stay inactive with saved 30 m");
        check(restored.resolveAutoAreaCatchRadiusM(false) == -1, "Reloaded inactive manager stays unmanaged");

        for (String corrupt : new String[]{"", "abc", "-1", "51", "30.5"}) {
            Properties badProps = new Properties();
            badProps.setProperty("automationManagerAutoAreaCatchM", corrupt);
            restored.read(badProps);
            check(restored.savedAutoAreaCatchRadiusM() == 0, "Corrupt value must fall back to 0: " + corrupt);
        }
        restored.read(new Properties());
        check(restored.savedAutoAreaCatchRadiusM() == 0, "Missing value must reset to 0");

        prefs.setActive(false);
        check(prefs.runtimeAutoAreaCatchOverrideM() == null, "Deactivating manager must release temporary override");

        // 2. Control integration: inactive manager leaves upstream v12 wire and standalone behavior untouched.
        resetRuntimeControls();
        Control.setAreaCatch(15);
        String unmanaged = Control.smartCatchConfig();
        String[] unmanagedParts = unmanaged.split(";", -1);
        check(unmanagedParts.length == 21 && "12".equals(unmanagedParts[0]), "Inactive manager must emit v12: " + unmanaged);
        check(Control.areaCatch() == 15 && Control.catchChanceConfig().contains("|15|"), "Manual Area Catch must stay untouched");
        check(Control.vgpOptions() == 3 && Control.vgpOptionsSetting() == 3, "Standalone vgpOptions must stay untouched");

        // 3. Active manager with radius 0 holds catch lane only, never alters standalone settings.
        AutomationManager.setAutoAreaCatchRadiusM(0);
        AutomationManager.setActive(true);
        String managedZero = Control.smartCatchConfig();
        String[] zeroParts = managedZero.split(";", -1);
        check(zeroParts.length == 22 && "13".equals(zeroParts[0]) && "0".equals(zeroParts[21]), "Managed 0 must emit v13;...;0: " + managedZero);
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

        // 4. Active manager with positive radii (1, 15, 30, 50) emits v13 without touching manual Area Catch.
        Control.setVgpOptions(3);
        for (int r : new int[]{1, 15, 30, 50}) {
            AutomationManager.setAutoAreaCatchRadiusM(r);
            String[] parts = Control.smartCatchConfig().split(";", -1);
            check(parts.length == 22 && "13".equals(parts[0]) && String.valueOf(r).equals(parts[21]), "Managed radius mismatch for " + r);
            check(Control.vgpOptions() == 3 && Control.vgpAllowed(), "Positive radius must allow catch lane");
            check(Control.areaCatch() == 15, "Manual Area Catch must remain independent");
        }

        // 5. Shiny Scanner temporarily suspends Auto Area Catch without persisting 0.
        AutomationManager.setAutoAreaCatchRadiusM(30);
        ShinyScanner.scanning = true;
        check(AutomationManager.autoAreaCatchSuspended(), "Shiny Scanner must suspend Auto Area Catch");
        check(AutomationManager.savedAutoAreaCatchRadiusM() == 30, "Saved radius must not be erased");
        check(AutomationManager.autoAreaCatchRadiusM() == 0 && AutomationManager.effectiveAutoAreaCatchRadiusM() == 0, "Effective radius must be 0 while suspended");
        String[] suspendedParts = Control.smartCatchConfig().split(";", -1);
        check("13".equals(suspendedParts[0]) && "0".equals(suspendedParts[21]), "Suspended wire must emit 0");
        check(Control.vgpOptions() == 2 && Control.vgpOptionsSetting() == 3, "Suspended must mask catch lane only");
        check("Spinning only: Auto Area Catch suspended while Shiny Scanner is on".equals(Control.vgpStatus()),
            "Unexpected suspended status: " + Control.vgpStatus());
        ShinyScanner.scanning = false;
        check(!AutomationManager.autoAreaCatchSuspended() && AutomationManager.effectiveAutoAreaCatchRadiusM() == 30,
            "Saved radius must resume once Shiny Scanner turns off");
        String[] resumedParts = Control.smartCatchConfig().split(";", -1);
        check("13".equals(resumedParts[0]) && "30".equals(resumedParts[21]), "Resumed wire must restore 30");

        // 6. Temporary runtime overrides clear on manual stop, disconnect, background, and manager stop.
        AutomationManager.setRuntimeAutoAreaCatchOverrideM(12);
        check("12".equals(Control.smartCatchConfig().split(";", -1)[21]), "Override must apply to wire");
        Control.setVgpEnabled(false);
        check(AutomationManager.runtimeAutoAreaCatchOverrideM() == null, "Stopping Autopilot releases temporary override");
        check(AutomationManager.savedAutoAreaCatchRadiusM() == 30, "Saved radius survives manual stop");

        AutomationManager.setRuntimeAutoAreaCatchOverrideM(18);
        Control.disconnect();
        check(AutomationManager.runtimeAutoAreaCatchOverrideM() == null, "Disconnect releases temporary override");

        AutomationManager.setRuntimeAutoAreaCatchOverrideM(22);
        Control.suspendForBackground();
        android.os.Handler.drain();
        check(!AutomationManager.active() && AutomationManager.runtimeAutoAreaCatchOverrideM() == null,
            "Backgrounding must stop manager and release override");
        check(AutomationManager.savedAutoAreaCatchRadiusM() == 30, "Saved radius survives backgrounding");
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
        AutomationManager.setActive(true);
        AutomationManager.setRuntimeAutoAreaCatchOverrideM(10);
        Control.flushSettings(5000);

        Properties disk = new Properties();
        try (FileInputStream in = new FileInputStream(new File(dir, "pgrazor-settings-v1.properties"))) { disk.load(in); }
        check("25".equals(disk.getProperty("automationManagerAutoAreaCatchM")), "Manager setting must persist");
        check("50".equals(disk.getProperty("areaCatch")), "Standalone areaCatch must persist separately");
        check(!disk.containsKey("automationManagerActive"), "Active state must never persist");

        load.invoke(null, app);
        check(!AutomationManager.active(), "Reload must leave manager inactive");
        check(AutomationManager.runtimeAutoAreaCatchOverrideM() == null, "Reload must clear temporary override");
        check(AutomationManager.savedAutoAreaCatchRadiusM() == 25, "Reload must restore saved 25 m");
        check(Control.areaCatch() == 50, "Reload must restore standalone 50 m");
        check("12".equals(Control.smartCatchConfig().split(";", -1)[0]), "Reloaded inactive manager emits v12");

        resetRuntimeControls();
        System.out.println("PASS: AutomationManager Phase 1.1 Auto Area Catch");
    }
}
