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
        assertEq("complete", ManagerPresets.PRESET_ZERO_TOUCH, "default preset named complete");
        assertEq(ManagerPresets.PRESET_ZERO_TOUCH, presets.selectedName(), "defaults to complete");

        // Built-in presets cannot be modified or deleted.
        assertFalse(presets.canModifySelected(), "built-in preset cannot be modified");
        assertFalse(presets.replaceSelected(), "replaceSelected refuses built-in");
        assertFalse(presets.deleteSelectedPreset(), "deleteSelectedPreset refuses built-in");

        // Save a custom preset via store (mimics saveAs).
        Properties customProps = new Properties();
        AutomationManager.write(customProps);
        prefs.edit().putString("zeroTouchDefaultV1", "1").putString("plan/MyGrind", "{\"schemaVersion\":1,\"name\":\"MyGrind\",\"settings\":"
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

        SharedPreferences beginnerStore = new SharedPreferences();
        beginnerStore.edit().putString("zeroTouchDefaultV1", "1")
            .putString("selected", ManagerPresets.PRESET_BEGINNER).commit();
        ManagerPresets beginner = new ManagerPresets(beginnerStore);
        assertFalse(beginner.canModifySelected(), "Beginner is protected");
        assertTrue(beginner.revertSelected(), "Beginner loads through the preset store");
        Properties beginnerSettings = new Properties();
        AutomationManager.write(beginnerSettings);
        assertEq(50, AutomationManager.autoAreaCatchRadiusM(), "Beginner prioritizes catching");
        assertTrue(AutomationManager.prefs.savedAutoAreaSpinRadiusM() > 0, "PokéStop resupply is enabled");
        java.util.List<AutomationManagerPlan.Step> beginnerSteps = AutomationManagerPlan.read(beginnerSettings);
        assertEq(1, beginnerSteps.size(), "Beginner defaults to a walk with Gifts off");
        AutomationManagerPlan.Step walk = beginnerSteps.get(0);
        assertEq(AutomationManagerPlan.Kind.WALK, walk.kind, "the walk catches and spins");
        assertTrue(walk.routeCycles > 1 && walk.durationMinutes() == 3, "short walk has a loop and bounded activity");
        assertEq(0, AutomationManager.prefs.planCycles(), "Beginner repeats until the cutoff or play time");
        assertEq(40, AutomationManager.prefs.beginnerLevelCutoff(), "Beginner stops at level 40 by default");

        beginnerStore.edit().putString("beginnerLevelCutoff", "50").putString("beginnerGifts", "true").commit();
        ManagerPresets customizedBeginner = new ManagerPresets(beginnerStore);
        assertTrue(customizedBeginner.revertSelected(), "Beginner options reload");
        AutomationManager.write(beginnerSettings);
        beginnerSteps = AutomationManagerPlan.read(beginnerSettings);
        assertEq(50, AutomationManager.prefs.beginnerLevelCutoff(), "custom cutoff round trips");
        assertEq(2, beginnerSteps.size(), "Gifts can be opted in");
        AutomationManagerPlan.Step gifts = beginnerSteps.get(0);
        assertEq(EzDailies.Step.GIFTS.bit(), gifts.dailyMask, "daily eligibility checks gifts only");
        assertTrue(gifts.runOnce && gifts.durationMinutes() == 3, "gift pass is short and runs once");

        beginnerStore.edit().putString("plan/Beginner", "{\"automationManagerAutoAreaCatchM\":\"25\"}").commit();
        ManagerPresets collision = new ManagerPresets(beginnerStore);
        assertTrue(collision.canModifySelected(), "an existing custom Beginner remains editable");
        assertTrue(collision.isBuiltIn("Beginner (built-in)"), "the built-in stays available after a name collision");
        assertTrue(collision.revertSelected(), "the custom Beginner still loads");
        assertEq(25, AutomationManager.autoAreaCatchRadiusM(), "custom Beginner settings are preserved");

        // Zero-Touch A-to-Z built-in preset protections and structure.
        assertTrue(presets.isBuiltIn(ManagerPresets.PRESET_ZERO_TOUCH), "Zero-Touch is built-in");
        assertTrue(presets.isBuiltInConflict(ManagerPresets.PRESET_ZERO_TOUCH), "Zero-Touch name protected");
        assertEq(null, presets.overwriteTarget(ManagerPresets.PRESET_ZERO_TOUCH), "Zero-Touch not overwritable");
        assertFalse(presets.replacePreset(ManagerPresets.PRESET_ZERO_TOUCH, customProps), "cannot replace Zero-Touch");
        SharedPreferences legacyZt = new SharedPreferences();
        legacyZt.edit().putString("zeroTouchDefaultV1", "1").putString("selected", "Zero-Touch A-to-Z").commit();
        assertEq("complete", new ManagerPresets(legacyZt).selectedName(), "legacy Zero-Touch name migrates to complete");
        SharedPreferences ztPrefs = new SharedPreferences();
        ztPrefs.edit().putString("zeroTouchDefaultV1", "1").putString("selected", ManagerPresets.PRESET_ZERO_TOUCH).commit();
        ManagerPresets ztPresets = new ManagerPresets(ztPrefs);
        assertFalse(ztPresets.canModifySelected(), "cannot modify Zero-Touch");
        assertFalse(ztPresets.deleteSelectedPreset(), "cannot delete Zero-Touch");
        assertTrue(ztPresets.revertSelected(), "can load Zero-Touch via revertSelected");
        assertEq("1", String.valueOf(AutomationManager.prefs.planCycles()), "Zero-Touch uses 1 plan cycle");
        assertTrue(AutomationManager.prefs.dailyIncenseContinueWalk(), "Zero-Touch enables dailyIncenseContinueWalk");
        Properties ztWritten = new Properties();
        AutomationManager.write(ztWritten);
        // Verify steps encode/decode cleanly and stay well within LIMIT = 32.
        java.util.List<AutomationManagerPlan.Step> ztSteps = AutomationManagerPlan.read(ztWritten);
        assertEq(8, ztSteps.size(), "Zero-Touch has 8 top-level steps");
        assertTrue(ztSteps.size() <= AutomationManagerPlan.LIMIT, "Zero-Touch respects LIMIT=32");
        assertEq(AutomationManagerPlan.Kind.GIFTS, ztSteps.get(0).kind, "step 0 is GIFTS");
        assertTrue(ztSteps.get(0).runOnce, "GIFTS is runOnce");
        assertEq(AutomationManagerPlan.Kind.RESEARCH, ztSteps.get(1).kind, "step 1 is RESEARCH");
        assertTrue(ztSteps.get(1).runOnce, "RESEARCH is runOnce");
        assertEq(AutomationManagerPlan.Kind.DAILIES, ztSteps.get(2).kind, "step 2 is DAILIES");
        assertTrue(ztSteps.get(2).runOnce, "DAILIES is runOnce");
        assertEq(189, ztSteps.get(2).dailyMask, "DAILIES excludes GIFTS/ROUTE/INCENSE");
        assertEq(AutomationManagerPlan.Kind.CONSUMABLES, ztSteps.get(3).kind, "step 3 is CONSUMABLES");
        assertTrue(ztSteps.get(3).runOnce, "CONSUMABLES is runOnce");
        assertEq(1 << AodBoosts.DAILY_INCENSE, ztSteps.get(3).consumables, "CONSUMABLES uses Daily Adventure Incense");
        assertEq(AutomationManagerPlan.Kind.ROUTE, ztSteps.get(4).kind, "step 4 is ROUTE");
        assertTrue(ztSteps.get(4).runOnce, "ROUTE is runOnce");
        assertEq(AutomationManagerPlan.Kind.WALK, ztSteps.get(5).kind, "step 5 is fallback WALK");
        assertTrue(ztSteps.get(5).runOnce, "fallback WALK is runOnce");
        AutomationManagerPlan.Step core = ztSteps.get(6);
        assertEq(AutomationManagerPlan.Kind.SET, core.kind, "step 6 is Daily Core Loop SET");
        assertEq(3, core.count, "Daily Core Loop repeats 3 times");
        assertEq(6, core.children.size(), "Daily Core Loop has 6 steps");
        assertEq(AutomationManagerPlan.Kind.GYM, core.children.get(0).kind, "core 0 is GYM");
        assertEq("true", core.children.get(0).battleOptions().getProperty("autoGymSkipAtCoinCap"), "GYM skips at coin cap");
        assertEq(AutomationManagerPlan.Kind.RAID, core.children.get(1).kind, "core 1 is RAID");
        assertEq(5, core.children.get(1).count, "RAID allows up to 5 free passes");
        assertEq("4", core.children.get(1).battleOptions().getProperty("autoRaidTierMask"), "RAID is 5-star only");
        assertEq("10", core.children.get(1).battleOptions().getProperty("autoRaidMinPlayers"), "RAID minPlayers is 10");
        assertEq("true", core.children.get(1).battleOptions().getProperty("autoRaidFreePass"), "RAID uses daily free pass");
        assertEq("false", core.children.get(1).battleOptions().getProperty("autoRaidPremiumPass"), "RAID disables premium pass");
        assertEq(AutomationManagerPlan.Kind.MAX, core.children.get(2).kind, "core 2 is MAX");
        assertEq(3, core.children.get(2).count, "MAX battles per loop is 3");
        assertEq(AutomationManagerPlan.Kind.ROCKET, core.children.get(3).kind, "core 3 is ROCKET");
        assertEq(AutomationManagerPlan.Kind.WALK, core.children.get(4).kind, "core 4 is resupply WALK");
        assertEq(AutomationManagerPlan.Kind.BREAK, core.children.get(5).kind, "core 5 is BREAK");
        assertEq(AutomationManagerPlan.Kind.WALK, ztSteps.get(7).kind, "step 7 is end-of-day tail WALK");
        for (AutomationManagerPlan.Step step : ztSteps) {
            if (step.kind == AutomationManagerPlan.Kind.GIFTS) {
                assertEq(0, step.catchM, step.id + " disables full-bag gift open");
                assertEq(0, step.spinM, step.id + " disables pin postcards");
                assertEq(0, step.speed, step.id + " keeps speed 0");
            } else if (step.kind != AutomationManagerPlan.Kind.CONSUMABLES && step.kind != AutomationManagerPlan.Kind.SET) {
                assertEq(-1, step.catchM, step.id + " inherits global catchM");
                assertEq(-1, step.spinM, step.id + " inherits global spinM");
                assertEq(-1, step.speed, step.id + " inherits global speed");
            }
            for (AutomationManagerPlan.Step child : step.children) {
                if (child.kind == AutomationManagerPlan.Kind.BREAK) {
                    assertEq(0, child.catchM, child.id + " disables catch during break");
                    assertEq(0, child.spinM, child.id + " disables spin during break");
                    assertEq(0, child.speed, child.id + " keeps speed 0");
                } else {
                    assertEq(-1, child.catchM, child.id + " inherits global catchM");
                    assertEq(-1, child.spinM, child.id + " inherits global spinM");
                    assertEq(-1, child.speed, child.id + " inherits global speed");
                }
            }
        }
        AutomationManagerPlan.Step routeDefault = AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.ROUTE);
        assertEq(-1, routeDefault.catchM, "Step.create ROUTE inherits catchM");
        assertEq(-1, routeDefault.spinM, "Step.create ROUTE inherits spinM");
        assertEq(-1, routeDefault.speed, "Step.create ROUTE inherits speed");
        AutomationManagerPlan.Step breakDefault = AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.BREAK);
        assertEq(0, breakDefault.catchM, "Step.create BREAK defaults catch off");
        assertEq(0, breakDefault.spinM, "Step.create BREAK defaults spin off");
        AutomationManagerPlan.Step giftsDefault = AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.GIFTS);
        assertEq(0, giftsDefault.catchM, "Step.create GIFTS defaults full-bag off");
        assertEq(0, giftsDefault.spinM, "Step.create GIFTS defaults pin off");

        System.out.println("PASS: ManagerPresets Replace/Update and Delete tests");
    }
}
