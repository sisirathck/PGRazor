package dev.pgrazor;

import android.content.SharedPreferences;
import java.util.Properties;

/** Host tests for ManagerPresets Replace/Update and Delete behavior including edited ("Custom Sequence") state. */
public final class ManagerPresetsTest {
    private static void assertEq(Object expected, Object actual, String msg) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new AssertionError(msg + ": expected=" + expected + " actual=" + actual);
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertFalse(boolean cond, String msg) {
        if (cond) throw new AssertionError(msg);
    }

    public static void main(String[] args) {
        SharedPreferences prefs = new SharedPreferences();
        AutomationManager.setAutoAreaCatchRadiusM(25);
        ManagerPresets presets = new ManagerPresets(prefs);

        // Built-in presets cannot be modified or deleted.
        assertFalse(presets.canModifySelected(), "built-in preset cannot be modified");
        assertFalse(presets.replaceSelected(), "replaceSelected refuses built-in");
        assertFalse(presets.deleteSelectedPreset(), "deleteSelectedPreset refuses built-in");

        // Save a custom preset via store (mimics saveAs).
        Properties customProps = new Properties();
        AutomationManager.write(customProps);
        prefs.edit().putString("plan/MyGrind", "{\"schemaVersion\":1,\"name\":\"MyGrind\",\"settings\":"
            + "{\"automationManagerAutoAreaCatchM\":\"25\"}}").putString("selected", "MyGrind").commit();
        presets = new ManagerPresets(prefs);
        assertEq("MyGrind", presets.selectedName(), "selected is MyGrind");
        assertTrue(presets.canModifySelected(), "custom preset can be modified");

        // Edit live settings so activeName() becomes "Custom Sequence", while displayName() keeps "MyGrind •".
        AutomationManager.setAutoAreaCatchRadiusM(42);
        assertEq(ManagerPresets.PRESET_CUSTOM, presets.activeName(), "edited preset reports Custom Sequence");
        assertTrue(presets.isDirty(), "edited preset reports dirty");
        assertEq("MyGrind •", presets.displayName(), "displayName keeps selected preset with dirty dot");

        // Overwrite detection matches custom presets case-insensitively and protects built-ins.
        assertEq("MyGrind", presets.overwriteTarget("mygrind"), "overwriteTarget matches custom preset");
        assertEq(null, presets.overwriteTarget(ManagerPresets.PRESET_BALANCED), "built-in not overwritable");
        assertTrue(presets.isBuiltInConflict(ManagerPresets.PRESET_BALANCED), "built-in conflict detected");

        // Revert changes restores the saved snapshot cleanly.
        assertTrue(presets.revertSelected(), "revertSelected succeeds when dirty");
        assertFalse(presets.isDirty(), "no longer dirty after revert");
        assertEq("MyGrind", presets.displayName(), "displayName drops dot after revert");
        assertEq(25, AutomationManager.autoAreaCatchRadiusM(), "catch radius reverted to 25");

        // Edit again and verify Replace / Update still works cleanly in dirty state.
        AutomationManager.setAutoAreaCatchRadiusM(42);
        assertTrue(presets.canModifySelected(), "canModifySelected stays true when edited");
        assertTrue(presets.replaceSelected(), "replaceSelected succeeds after edits");
        assertEq("MyGrind", presets.activeName(), "activeName matches MyGrind immediately after replace");
        assertFalse(presets.isDirty(), "no longer dirty after replace");
        String stored = prefs.getString("plan/MyGrind", "");
        assertTrue(stored.contains("\"automationManagerAutoAreaCatchM\":\"42\""), "persisted updated catch radius");

        // Anti-thrashing defer gate check (pure Java helper in AutomationManager).
        assertTrue(AutomationManager.isDeferredRetryBlocked(false, true, 90_000L, 60_000L), "blocks retry after skip-no-move");
        assertTrue(AutomationManager.isDeferredRetryBlocked(false, false, 30_000L, 60_000L), "blocks retry when elapsed < 60s");
        assertFalse(AutomationManager.isDeferredRetryBlocked(false, false, 60_000L, 60_000L), "allows retry when elapsed >= 60s and moved");
        assertFalse(AutomationManager.isDeferredRetryBlocked(true, true, 0L, 60_000L), "allows retry at end of set");

        // Edit again so activeName() is "Custom Sequence", then verify Delete still works cleanly.
        AutomationManager.setAutoAreaCatchRadiusM(18);
        assertEq(ManagerPresets.PRESET_CUSTOM, presets.activeName(), "edited again -> Custom Sequence");
        assertTrue(presets.canModifySelected(), "canModifySelected still true before delete");
        assertTrue(presets.deleteSelectedPreset(), "deleteSelectedPreset succeeds after edits");
        assertEq(ManagerPresets.PRESET_BALANCED, presets.selectedName(), "selected resets to Balanced");
        assertEq("", prefs.getString("plan/MyGrind", ""), "removed plan entry from store");
        assertFalse(presets.canModifySelected(), "cannot modify after deletion");

        // Cannot overwrite built-in presets by name.
        assertFalse(presets.replacePreset(ManagerPresets.PRESET_BALANCED, customProps), "built-in name refused");
        assertFalse(presets.replacePreset("NonExistent", customProps), "unknown name refused");

        System.out.println("PASS: ManagerPresets Replace/Update and Delete tests");
    }
}
