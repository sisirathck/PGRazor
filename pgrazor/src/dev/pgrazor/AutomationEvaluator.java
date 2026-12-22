package dev.pgrazor;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure deterministic evaluator shared by the Live Status Bar and the Dry-Run Preview Sheet.
 * Evaluates only active, implemented Automation Manager state.
 */
final class AutomationEvaluator {
    private AutomationEvaluator() {}

    static final int TIER_SAFETY = 1;
    static final int TIER_COOLDOWN = 2;
    static final int TIER_ACTIVITY = 3;
    static final int TIER_BACKGROUND = 4;

    static final class State {
        final boolean active;
        final boolean cooldownActive;
        final boolean shinyScannerOn;
        final boolean vgpEnabled;
        final boolean catchLaneEnabledInAutopilot;
        final boolean spinLaneEnabledInAutopilot;
        final boolean traveling;
        final boolean awaitingPois;
        final int currentStepIndex;
        final int dailyPendingMask;
        final String liveAction;

        State(boolean active, boolean cooldownActive, boolean shinyScannerOn,
              boolean vgpEnabled, boolean catchLaneEnabledInAutopilot, boolean spinLaneEnabledInAutopilot,
              boolean traveling, boolean awaitingPois,
              int currentStepIndex, int dailyPendingMask, String liveAction) {
            this.active = active;
            this.cooldownActive = cooldownActive;
            this.shinyScannerOn = shinyScannerOn;
            this.vgpEnabled = vgpEnabled;
            this.catchLaneEnabledInAutopilot = catchLaneEnabledInAutopilot;
            this.spinLaneEnabledInAutopilot = spinLaneEnabledInAutopilot;
            this.traveling = traveling;
            this.awaitingPois = awaitingPois;
            this.currentStepIndex = currentStepIndex;
            this.dailyPendingMask = dailyPendingMask;
            this.liveAction = liveAction == null ? "" : liveAction;
        }
    }

    static final class PresetSnapshot {
        final int catchRadiusM;
        final int spinRadiusM;
        final boolean pauseDuringCooldown;
        final boolean catchSpinWhileTraveling;
        final List<AutomationManagerPlan.Step> steps;

        PresetSnapshot(int catchRadiusM, int spinRadiusM,
                       boolean pauseDuringCooldown, boolean catchSpinWhileTraveling,
                       List<AutomationManagerPlan.Step> steps) {
            this.catchRadiusM = catchRadiusM;
            this.spinRadiusM = spinRadiusM;
            this.pauseDuringCooldown = pauseDuringCooldown;
            this.catchSpinWhileTraveling = catchSpinWhileTraveling;
            this.steps = steps == null ? new ArrayList<AutomationManagerPlan.Step>() : new ArrayList<>(steps);
        }
    }

    static final class Decision {
        final int tier;
        final String action;
        final String reason;
        final String blockedBy;
        final List<String> warnings;

        Decision(int tier, String action, String reason, String blockedBy, List<String> warnings) {
            this.tier = tier;
            this.action = action;
            this.reason = reason;
            this.blockedBy = blockedBy;
            this.warnings = warnings;
        }

        String tierLabel() {
            switch (tier) {
                case TIER_SAFETY: return "Override";
                case TIER_COOLDOWN: return "Paused";
                case TIER_ACTIVITY: return "Activities";
                default: return "Catch & spin";
            }
        }
    }

    static Decision getNextAction(State state, PresetSnapshot preset) {
        List<String> warnings = new ArrayList<>();
        if (state.shinyScannerOn && preset.catchRadiusM > 0) {
            warnings.add("Shiny Scanner activity is running — Auto Area Catch is suspended");
        }
        if (preset.catchRadiusM > 0 && !state.catchLaneEnabledInAutopilot) {
            warnings.add("Catching is off in Autopilot settings");
        }
        if (preset.spinRadiusM > 0 && !state.spinLaneEnabledInAutopilot) {
            warnings.add("Spinning is off in Autopilot settings");
        }
        if (state.active && !state.vgpEnabled) {
            warnings.add("Autopilot is off · restart manager to catch & spin");
        }

        // 1. Cooldown / travel pause
        if (state.cooldownActive && preset.pauseDuringCooldown) {
            return new Decision(TIER_COOLDOWN, "Paused · cooldown",
                    "Catch & Spin paused until cooldown clears", "Cooldown", warnings);
        }
        if (state.active && state.traveling && !preset.catchSpinWhileTraveling) {
            return new Decision(TIER_COOLDOWN,
                    state.liveAction.isEmpty() ? "Traveling to start" : state.liveAction,
                    "Catch & Spin paused while traveling", "Travel pause", warnings);
        }

        // 2. Active step in Activities queue
        if (state.active && state.currentStepIndex >= 0 && state.currentStepIndex < preset.steps.size()) {
            AutomationManagerPlan.Step current = preset.steps.get(state.currentStepIndex);
            String label = state.liveAction.isEmpty() ? current.title() : state.liveAction;
            String blocked = state.shinyScannerOn && preset.catchRadiusM > 0 ? "Shiny Scanner"
                    : state.awaitingPois ? "Waiting for nearby stops"
                    : (!state.vgpEnabled ? "Autopilot off" : "");
            String reason = state.awaitingPois ? "Loading nearby PokéStops before walking"
                    : current.daily() ? "Running scheduled EZ Button Dailies"
                    : "Walking step " + (state.currentStepIndex + 1) + " of " + preset.steps.size();
            return new Decision(TIER_ACTIVITY, label, reason, blocked, warnings);
        }

        // 3. When idle, preview the first eligible step
        for (int i = 0; i < preset.steps.size(); i++) {
            AutomationManagerPlan.Step step = preset.steps.get(i);
            if (step.daily() && (step.dailyMask & state.dailyPendingMask) == 0) continue;
            String blocked = state.shinyScannerOn && preset.catchRadiusM > 0 ? "Shiny Scanner" : "";
            String reason = step.daily()
                    ? Integer.bitCount(step.dailyMask & state.dailyPendingMask) + " daily task(s) pending today"
                    : "Step " + (i + 1) + " · " + step.summary();
            return new Decision(TIER_ACTIVITY, "Next · " + step.title(), reason, blocked, warnings);
        }

        // 4. Default catch & spin
        String blocked = state.shinyScannerOn && preset.catchRadiusM > 0 ? "Shiny Scanner"
                : (preset.catchRadiusM == 0 && preset.spinRadiusM == 0 ? "Both lanes off" : "");
        String action = state.active
                ? (state.liveAction.isEmpty() ? "Catch & spin" : state.liveAction)
                : "Catch & spin";
        String reason = preset.steps.isEmpty()
                ? "Follows Global Settings"
                : "All queued daily tasks done today · follows Global Settings";
        return new Decision(blocked.isEmpty() ? TIER_BACKGROUND : TIER_SAFETY, action, reason, blocked, warnings);
    }
}
