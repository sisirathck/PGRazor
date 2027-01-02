package dev.pgrazor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ThreadLocalRandom;

import static dev.pgrazor.AutomationManagerPreferences.Setting.*;
import static dev.pgrazor.AutomationManagerVisit.Outcome.*;

/** Runtime ownership for the Catching and Auto-walk settings. */
final class AutomationManager {
    // The existing VGP options field carries the mode and the Batch Catch radius to encounter_host.
    private static final int SMART_MODE = 1 << 4;
    private static final int BATCH_MODE = 1 << 5;
    private static final int BATCH_RADIUS_SHIFT = 8;
    private static final long ACTIVITY_RETRY_DELAY_MS = 5_000L;
    private static final AutomationManagerPreferences prefs = new AutomationManagerPreferences();
    static final AutoTagPreferences autoTag = new AutoTagPreferences();
    private static final List<AutomationManagerPlan.Step> activities = new ArrayList<>();
    private static volatile boolean active;
    private static volatile boolean paused;
    private static volatile long dashboardRunSequence;
    private static long nextWalkRoll;
    private static int rolledSpeed = -1;
    private static int spunStops;
    private static volatile int walkSpins;
    private static AutomationManagerVisit visit;
    private static long retryNotBefore;
    private static boolean stepStarted;
    private static boolean activityIdleSkip;
    private static int routeCompletions;
    private static boolean ownedDailies;
    private static boolean ownedGifts;
    private static boolean ownedGym;
    private static boolean ownedRaid;
    private static boolean ownedRocket;
    private static boolean ownedMax;
    private static boolean ownedSniper;
    private static boolean ownedRoutes;
    private static Boolean routeGiftOverride;
    private static boolean routeReturnToStart;
    private static boolean routeHasOrigin;
    private static double routeOriginLat, routeOriginLon;
    private static boolean routeBoostFallbackWalking;
    private static StepBoostPreferences activeStepBoosts;
    private static int stepBoostHoldMask;
    private static int stepBoostSeenMask;
    private static boolean stepBoostWantEgg, stepBoostWantStar, stepBoostWantIncense, stepBoostWantDaily;
    private static long stepBoostStartedMs;
    private static long raidIdleSinceMs;
    private static long raidStartRetryUntilMs;
    private static long gymStartRetryUntilMs;
    private static boolean gymNeedsReview;
    private static long rocketIdleSinceMs;
    private static long maxIdleSinceMs;
    private static String stepStatus = "";
    private static String raidStepProfile;
    private static volatile RaidReview raidReview;
    private static volatile String interruptedActivityProfile;
    private static String activityProfile;

    static final class RaidReview {
        final String profile;
        final long raidToken;

        RaidReview(String profile, long raidToken) {
            this.profile = profile;
            this.raidToken = raidToken;
        }
    }

    private AutomationManager() {}

    static boolean active() { return active; }
    static boolean paused() { return active && paused; }

    static synchronized void setActive(boolean enabled) {
        if (!enabled && active && visit != null) checkpointVisit();
        if (enabled && !active) {
            dashboardRunSequence++;
            spunStops = 0;
            walkSpins = 0;
            visit = new AutomationManagerVisit(activities, prefs.get(PLAN_CYCLES));
            retryNotBefore = 0L;
            stepStarted = false;
            stepStatus = "";
            Control.clearRouteSessionVisited();
        }
        active = enabled;
        paused = enabled && (raidReview != null || interruptedActivityProfile != null);
        if (!enabled) {
            prefs.resetPrioritizeCatchState();
            visit = null;
            retryNotBefore = 0L;
            stepStarted = false;
            activityIdleSkip = false;
            gymStartRetryUntilMs = 0;
            gymNeedsReview = false;
            ownedDailies = false;
            ownedGifts = false;
            ownedGym = false;
            ownedRaid = false;
            ownedRocket = false;
            ownedMax = false;
            ownedSniper = false;
            ownedRoutes = false;
            routeGiftOverride = null;
            routeReturnToStart = false;
            routeHasOrigin = false;
            routeBoostFallbackWalking = false;
            clearStepBoostsLocked();
            raidIdleSinceMs = 0;
            raidStartRetryUntilMs = 0;
            raidStepProfile = null;
            raidReview = null;
            interruptedActivityProfile = null;
            activityProfile = null;
            rocketIdleSinceMs = 0;
            maxIdleSinceMs = 0;
            stepStatus = "";
        }
        resetWalkRoll();
    }

    /** Resume the same visit without clearing its confirmed spin count. */
    static synchronized void resumeActive() {
        if (dashboardRunSequence == 0) dashboardRunSequence++;
        if (visit == null) visit = new AutomationManagerVisit(activities, prefs.get(PLAN_CYCLES));
        active = true;
        paused |= raidReview != null || interruptedActivityProfile != null;
        resetWalkRoll();
    }

    static synchronized void setPaused(boolean value) {
        if (!active) { paused = false; return; }
        paused = value || raidReview != null || interruptedActivityProfile != null;
        if (paused) resetWalkRoll();
    }

    static RaidReview pendingRaidReview() { return raidReview; }
    static boolean interruptedActivityReview() { return interruptedActivityProfile != null; }

    static synchronized void suspendActive() {
        if (!active || raidReview != null || interruptedActivityReview()) return;
        AutomationManagerPlan.Step step = currentStep();
        if (stepStarted && step != null && step.kind == AutomationManagerPlan.Kind.RAID) {
            if (!AutoRaid.rotationSafe()) pauseForRaidReview("Paused (check raid): " + AutoRaid.status());
            return;
        }
        if (AutomationManagerMultiAccount.running() && visit.inFlight && needsInterruptionReview(step)) {
            pauseForInterruptedActivity();
        } else if (AutomationManagerMultiAccount.running() || step == null || step.kind == AutomationManagerPlan.Kind.WALK) {
            active = false;
            if (stepStarted && step != null && step.kind != AutomationManagerPlan.Kind.WALK) {
                // Another controller owned the work we were waiting on.
                stepStarted = false;
            }
            resetWalkRoll();
        } else {
            setActive(false);
        }
        checkpointVisit();
    }

    private static boolean needsInterruptionReview(AutomationManagerPlan.Step step) {
        if (step == null) return false;
        if (step.kind != AutomationManagerPlan.Kind.WALK) return true;
        StepBoostPreferences boosts = new StepBoostPreferences();
        boosts.read(step.configProperties());
        return boosts.any();
    }

    private static void pauseForInterruptedActivity() {
        interruptedActivityProfile = activityProfile == null ? "" : activityProfile;
        paused = true;
        stepStatus = "Paused · check interrupted " + currentStep().title();
    }

    static synchronized String acknowledgeInterruptedActivity() {
        if (!active || !interruptedActivityReview()) return "This activity review has changed.";
        if (!AccountProfiles.matchesAutomationIdentity(interruptedActivityProfile))
            return "Return to the activity's verified account.";
        if (!Control.clearAutomationMap() || Control.gameRoutesRunning() || GiftBatchSettings.running()
                || EzDailies.running() || ShundoSniper.active() || AutoRaid.running() || AutoGym.running()
                || AutoMax.running() || AutoRocket.running() || OneShotAutomation.incenseRunning())
            return "Finish the interrupted activity and return to the game map first.";
        interruptedActivityProfile = null;
        gymNeedsReview = false;
        if (currentStep().kind == AutomationManagerPlan.Kind.GYM && AutoGym.rotationNeedsReview()) AutoGym.reset();
        if (currentStep().kind == AutomationManagerPlan.Kind.MAX && AutoMax.managedNeedsReview()) AutoMax.reset();
        if (currentStep().kind == AutomationManagerPlan.Kind.ROCKET && AutoRocket.managedNeedsReview()) AutoRocket.reset();
        ownedRoutes = ownedGifts = ownedDailies = ownedSniper = ownedRaid = ownedGym = ownedMax = ownedRocket = false;
        routeGiftOverride = null;
        routeBoostFallbackWalking = routeReturnToStart = routeHasOrigin = false;
        clearStepBoostsLocked();
        AutoWalkDynamic.stopManaged();
        finishStep(FAILED, "Interrupted activity outcome could not be confirmed", false);
        return null;
    }

    private static AutomationManagerPlan.Step currentStep() {
        return visit == null ? null : visit.step();
    }

    static synchronized Properties visitCheckpoint() {
        Properties saved = new Properties();
        if (visit != null) {
            visit.write(saved);
            saved.setProperty("spunStops", Integer.toString(spunStops));
            saved.setProperty("walkSpins", Integer.toString(walkSpins));
            saved.setProperty("userPaused", Boolean.toString(paused));
            saved.setProperty("gymReview", Boolean.toString(gymNeedsReview));
            saved.setProperty("raidReadyUntil", Long.toString(raidStartRetryUntilMs));
            saved.setProperty("gymReadyUntil", Long.toString(gymStartRetryUntilMs));
            saved.setProperty("retryNotBefore", Long.toString(retryNotBefore));
        }
        return saved;
    }

    static synchronized boolean hasVisitProgress() { return visit != null; }

    static synchronized void restoreVisit(Properties saved, String profile) {
        AutomationManagerVisit restored = AutomationManagerVisit.restore(activities, prefs.get(PLAN_CYCLES), saved);
        int spun = Integer.parseInt(saved.getProperty("spunStops", "-1"));
        int walk = Integer.parseInt(saved.getProperty("walkSpins", "-1"));
        if (spun < 0 || spun > prefs.get(SPIN_LIMIT) || walk < 0 || walk > spun)
            throw new IllegalArgumentException("Invalid spin checkpoint");
        visit = restored;
        spunStops = spun;
        walkSpins = walk;
        gymNeedsReview = Boolean.parseBoolean(saved.getProperty("gymReview"));
        raidStartRetryUntilMs = Long.parseLong(saved.getProperty("raidReadyUntil", "0"));
        gymStartRetryUntilMs = Long.parseLong(saved.getProperty("gymReadyUntil", "0"));
        retryNotBefore = Long.parseLong(saved.getProperty("retryNotBefore", "0"));
        paused = Boolean.parseBoolean(saved.getProperty("userPaused"));
        activityProfile = profile;
        if (visit.inFlight && needsInterruptionReview(currentStep())) pauseForInterruptedActivity();
    }

    private static boolean checkpointVisit() {
        return AutomationManagerMultiAccount.checkpointVisit(visitCheckpoint());
    }

    /** Persist the uncertain window before a controller can issue a game action. */
    private static synchronized boolean armActivity() {
        activityProfile = AccountSwitcher.current();
        visit.inFlight = true;
        if (checkpointVisit()) return true;
        visit.inFlight = false;
        paused = true;
        stepStatus = "Paused · could not save activity progress";
        return false;
    }

    private static synchronized void pauseForRaidReview(String status) {
        ownedRaid = false;
        raidIdleSinceMs = 0;
        raidReview = new RaidReview(raidStepProfile, AutoRaid.reviewToken());
        paused = true;
        stepStatus = status;
    }

    static synchronized String acknowledgeRaidReview(RaidReview expected) {
        if (!active || expected == null || raidReview != expected) return "This raid review has changed.";
        if (!AccountProfiles.matchesAutomationIdentity(expected.profile)) return "Return to the raid's verified account.";
        if (!Control.clearAutomationMap()) return "Finish the encounter and return to the game map first.";
        if (!AutoRaid.acknowledgeReview(expected.raidToken)) return "The raid session has changed. Stop Automation Manager to continue manually.";
        raidReview = null;
        raidStepProfile = null;
        stepStatus = "Raid reviewed; continuing with the next activity.";
        skipStep("raid skipped after review");
        return null;
    }

    static synchronized void load(Properties properties) {
        setActive(false);
        prefs.load(properties);
        autoTag.read(properties);
        activities.clear();
        if (AutomationManagerPlan.hasKey(properties)) {
            activities.addAll(AutomationManagerPlan.read(properties));
        } else if (prefs.get(AUTO_WALK) != 0) {
            activities.addAll(AutomationManagerPlan.defaultPlan(prefs.get(AUTO_WALK_POIS)));
        }
        syncLegacyWalkPrefs();
    }

    static synchronized void write(Properties properties) {
        syncLegacyWalkPrefs();
        prefs.write(properties);
        autoTag.write(properties);
        AutomationManagerPlan.write(properties, activities);
    }

    static synchronized List<AutomationManagerPlan.Step> activities() {
        return Collections.unmodifiableList(new ArrayList<>(activities));
    }

    static void setActivities(List<AutomationManagerPlan.Step> updated) {
        synchronized (AutomationManager.class) {
            activities.clear();
            if (updated != null) {
                for (AutomationManagerPlan.Step step : updated) {
                    if (activities.size() >= AutomationManagerPlan.LIMIT) break;
                    if (step != null) activities.add(step);
                }
            }
            syncLegacyWalkPrefs();
        }
        Control.saveSettings();
    }

    private static void syncLegacyWalkPrefs() {
        for (AutomationManagerPlan.Step step : runnableSteps()) {
            if (step.kind == AutomationManagerPlan.Kind.WALK) {
                prefs.set(AUTO_WALK, 1);
                prefs.set(AUTO_WALK_POIS, step.count);
                return;
            }
        }
        prefs.set(AUTO_WALK, 0);
    }

    static synchronized boolean hasActivity() {
        return !activities.isEmpty();
    }

    static synchronized boolean hasWalkStep() {
        for (AutomationManagerPlan.Step step : runnableSteps()) {
            if (step.kind == AutomationManagerPlan.Kind.WALK) return true;
        }
        return false;
    }

    static synchronized boolean hasLocationStep() {
        for (AutomationManagerPlan.Step step : runnableSteps()) {
            switch (step.kind) {
                case WALK:
                case ROUTE:
                case GYM:
                case RAID:
                case ROCKET:
                case MAX:
                case SNIPER:
                    return true;
                default:
                    break;
            }
        }
        return false;
    }

    private static List<AutomationManagerPlan.Step> runnableSteps() {
        List<AutomationManagerPlan.Step> rows = new ArrayList<>();
        for (AutomationManagerPlan.Step step : activities) {
            if (step.kind == AutomationManagerPlan.Kind.SET) rows.addAll(step.children);
            else rows.add(step);
        }
        return rows;
    }

    static synchronized boolean allowsCatching() {
        return active && !paused && !activities.isEmpty() && !AutomationManagerMultiAccount.drainingVisit()
            && AutomationManagerMultiAccount.visitProfileVerified()
            && currentStep() != null
            && !retryWaiting() && raidStartRetryUntilMs == 0 && gymStartRetryUntilMs == 0 && !raidJoinRefusedForRotation();
    }

    static synchronized boolean blocksIdleWalk() {
        return active && (currentStep() == null || AutomationManagerMultiAccount.drainingVisit()
            || !AutomationManagerMultiAccount.visitProfileVerified()
            || retryWaiting() || raidStartRetryUntilMs > 0 || gymStartRetryUntilMs > 0 || raidJoinRefusedForRotation());
    }

    private static boolean retryWaiting() {
        return retryNotBefore > android.os.SystemClock.elapsedRealtime();
    }

    static synchronized boolean raidJoinRefusedForRotation() {
        return active && ownedRaid && AutoRaid.joinRefusedForRotation();
    }

    static synchronized String currentActivityStatus() {
        if (!active) return "";
        if (stepStatus != null && !stepStatus.isEmpty()) return stepStatus;
        return AutoWalkDynamic.managedStatus();
    }

    static long dashboardRunSequence() {
        return active ? dashboardRunSequence : 0;
    }

    static final class DashboardActivity {
        final AutomationManagerPlan.Step step;
        final int position, count;
        final String status;
        final boolean completed;
        final int completedCount, skippedCount;
        final AutomationManagerVisit.Outcome outcome;

        DashboardActivity(AutomationManagerPlan.Step step, int position, int count, String status,
                          boolean completed, int completedCount, int skippedCount,
                          AutomationManagerVisit.Outcome outcome) {
            this.step = step;
            this.position = position;
            this.count = count;
            this.status = status;
            this.completed = completed;
            this.completedCount = completedCount;
            this.skippedCount = skippedCount;
            this.outcome = outcome;
        }

        boolean allSkipped() {
            return completed && outcome == SKIPPED;
        }
    }

    static synchronized DashboardActivity dashboardActivity() {
        int size = activities.size();
        AutomationManagerPlan.Step step = active ? currentStep() : null;
        return new DashboardActivity(step, step == null ? 0 : visit.position(), size, active ? stepStatus : "",
                planFinished(), visit == null ? 0 : visit.completed, visit == null ? 0 : visit.skipped,
                visit == null ? null : visit.result());
    }

    static synchronized boolean planCompleted() {
        return planOutcome() == COMPLETE;
    }

    static synchronized AutomationManagerVisit.Outcome planOutcome() {
        return planFinished() ? visit.result() : null;
    }

    private static boolean planFinished() {
        return active && visit != null && !activities.isEmpty() && currentStep() == null;
    }

    static synchronized String planOutcomeReason() {
        return visit == null ? "" : visit.failureReason.isEmpty() ? visit.reason : visit.failureReason;
    }

    static synchronized boolean gymNeedsReview() {
        return active && gymNeedsReview;
    }

    static synchronized boolean takeOwnedDailies() {
        boolean owned = ownedDailies;
        ownedDailies = false;
        return owned;
    }

    static synchronized boolean takeOwnedGifts() {
        boolean owned = ownedGifts;
        ownedGifts = false;
        return owned;
    }

    static synchronized boolean takeOwnedGym() {
        boolean owned = ownedGym;
        ownedGym = false;
        return owned;
    }

    static synchronized boolean takeOwnedRaid() {
        boolean owned = ownedRaid;
        ownedRaid = false;
        return owned;
    }

    static synchronized boolean takeOwnedRocket() {
        boolean owned = ownedRocket;
        ownedRocket = false;
        return owned;
    }

    static synchronized boolean takeOwnedMax() {
        boolean owned = ownedMax;
        ownedMax = false;
        return owned;
    }

    static synchronized void stopOwnedBattlesForHandoff() {
        if (ownedRaid) AutoRaid.stop();
        if (ownedRocket) AutoRocket.stop();
        if (ownedMax) AutoMax.stop();
        if (ownedGym) AutoGym.stop();
    }

    static synchronized boolean takeOwnedSniper() {
        boolean owned = ownedSniper;
        ownedSniper = false;
        return owned;
    }

    static synchronized boolean takeOwnedRoutes() {
        boolean owned = ownedRoutes;
        ownedRoutes = false;
        routeGiftOverride = null;
        routeReturnToStart = false;
        routeHasOrigin = false;
        routeBoostFallbackWalking = false;
        clearStepBoostsLocked();
        return owned;
    }

    static synchronized boolean routeGiftOverride(boolean fallback) {
        return routeGiftOverride != null ? routeGiftOverride : fallback;
    }

    private static void clearStepBoostsLocked() {
        activeStepBoosts = null;
        stepBoostHoldMask = 0;
        stepBoostSeenMask = 0;
        stepBoostWantEgg = stepBoostWantStar = stepBoostWantIncense = stepBoostWantDaily = false;
        stepBoostStartedMs = 0;
    }

    private static void initStepBoostsLocked(StepBoostPreferences prefs) {
        clearStepBoostsLocked();
        if (prefs == null || !prefs.any()) return;
        activeStepBoosts = prefs.copy();
        stepBoostHoldMask = prefs.holdMask();
        stepBoostWantEgg = prefs.luckyEgg;
        stepBoostWantStar = prefs.starPiece;
        stepBoostWantIncense = prefs.incense;
        stepBoostWantDaily = prefs.dailyIncense;
        stepBoostStartedMs = System.currentTimeMillis();
    }

    /** Returns a temporary B2 auto-boost config while a WALK/ROUTE step requests one-shot boosts, else null. */
    static synchronized String stepBoostConfigOverride(boolean globalEgg, boolean globalStar) {
        if (!active || paused || activeStepBoosts == null) return null;
        int egg = (globalEgg || stepBoostWantEgg) ? 1 : 0;
        int star = (globalStar || stepBoostWantStar) ? 1 : 0;
        int inc = stepBoostWantIncense ? 1 : 0;
        int daily = stepBoostWantDaily ? 1 : 0;
        return "B2|" + egg + "|" + star + "|" + inc + "|" + daily;
    }

    /** Updates one-shot flags once a boost is observed active, so a second item is never popped. */
    private static boolean stepBoostsStillHolding(int activeMask) {
        long now = System.currentTimeMillis();
        synchronized (AutomationManager.class) {
            if (activeStepBoosts == null || stepBoostHoldMask == 0) return false;
            int observed = activeMask & stepBoostHoldMask;
            if ((observed & StepBoostPreferences.MASK_EGG) != 0) {
                stepBoostSeenMask |= StepBoostPreferences.MASK_EGG;
                stepBoostWantEgg = false;
            }
            if ((observed & StepBoostPreferences.MASK_STAR) != 0) {
                stepBoostSeenMask |= StepBoostPreferences.MASK_STAR;
                stepBoostWantStar = false;
            }
            if ((observed & StepBoostPreferences.MASK_INCENSE) != 0) {
                stepBoostSeenMask |= StepBoostPreferences.MASK_INCENSE;
                stepBoostWantIncense = false;
                stepBoostWantDaily = false;
            }
            // Hold with no hardcoded duration cap as long as any requested boost is active in-game.
            if (observed != 0) return true;
            // Brief grace right after start while native activates the requested boost(s).
            boolean anyPending = stepBoostWantEgg || stepBoostWantStar || stepBoostWantIncense || stepBoostWantDaily;
            return anyPending && (stepBoostSeenMask == 0) && (now - stepBoostStartedMs < StepBoostPreferences.ACTIVATION_GRACE_MS);
        }
    }

    private static String boostHoldLabel(int activeMask) {
        String label = Control.activeBoostHoldReason();
        if (label != null && !label.isEmpty()) return label;
        synchronized (AutomationManager.class) {
            return activeStepBoosts == null ? "boosts" : activeStepBoosts.summary();
        }
    }

    /** Advance the ordered activity stack on the main thread while AM is running. */
    static void tickPlan(boolean resumeOnFirst) {
        AutomationManagerPlan.Step step;
        String prefix;
        boolean started;
        synchronized (AutomationManager.class) {
            if (!active || paused || !AutomationManagerMultiAccount.visitProfileVerified()
                    || (!stepStarted && AutomationManagerMultiAccount.drainingVisit())) return;
            int total = activities.size();
            if (total == 0) {
                stepStatus = "No activities added — add an activity first.";
                return;
            }
            step = currentStep();
            if (step == null) {
                stepStatus = completionSummaryLocked();
                return;
            }
            prefix = visit.position() + "/" + total + " · " + step.title();
            if (prefs.get(PLAN_CYCLES) != 1) {
                int cycles = prefs.get(PLAN_CYCLES);
                prefix = "Plan " + visit.planPass + "/" + (cycles == 0 ? "∞" : cycles) + " · " + prefix;
            }
            AutomationManagerPlan.Step group = visit.group();
            if (group != null) prefix += " · Set " + visit.setPass + "/" + group.count
                + " · " + visit.childPosition() + "/" + group.children.size();
            if (visit.retrying()) prefix += " · retry";
            if (retryWaiting()) {
                stepStatus = prefix + " — waiting before the second attempt";
                return;
            }
            started = stepStarted;
        }

        switch (step.kind) {
            case WALK: {
                if (!started) {
                    StepBoostPreferences boosts = new StepBoostPreferences();
                    if (step.hasOptions()) boosts.read(step.configProperties());
                    if (!armActivity()) break;
                    if (!(resumeOnFirst && AutoWalkDynamic.resumeManaged())) {
                        AutoWalkDynamic.startManaged(step.count);
                    }
                    synchronized (AutomationManager.class) {
                        initStepBoostsLocked(boosts);
                        stepStarted = true;
                        stepStatus = prefix + " (" + step.count + " POIs)"
                            + (boosts.any() ? " · " + boosts.summary() : "");
                    }
                } else {
                    int activeMask = Control.activeBoostMask();
                    boolean holding = stepBoostsStillHolding(activeMask);
                    String walkMsg = AutoWalkDynamic.managedStatus();
                    synchronized (AutomationManager.class) {
                        String suffix = holding && activeStepBoosts != null
                            ? " · holding for " + boostHoldLabel(activeMask) : "";
                        stepStatus = (walkMsg.isEmpty() ? prefix : prefix + " — " + walkMsg) + suffix;
                    }
                    boolean spinCap = spunStops() >= get(SPIN_LIMIT);
                    if (AutoWalkDynamic.managedFinished() || spinCap && !holding) {
                        if (holding) {
                            // Keep walking different POIs until all selected boost timers end.
                            AutoWalkDynamic.extendManagedLimit(Math.max(20, step.count));
                        } else {
                            String reason = spinCap ? "Visit spin limit reached" : AutoWalkDynamic.managedFinishReason();
                            int progress = walkSpins();
                            if (spinCap && !AutoWalkDynamic.managedFinished()) AutoWalkDynamic.stopManaged();
                            synchronized (AutomationManager.class) { clearStepBoostsLocked(); }
                            if (progress >= step.count) completeStep();
                            else if (progress > 0) finishStep(PARTIAL, reason, false);
                            else if (spinCap) finishStep(SKIPPED, reason, false);
                            else if ("No more nearby POIs".equals(reason)) {
                                StepBoostPreferences boosts = new StepBoostPreferences();
                                boosts.read(step.configProperties());
                                finishStep(TIMED_OUT, reason, !boosts.any());
                            } else finishStep(FAILED, reason, false);
                        }
                    }
                }
                break;
            }
            case ROUTE: {
                if (!started) {
                    if (!Control.gameRoutesRunning()) {
                        AutoWalkDynamic.stopManaged();
                        if (Control.engine.walking && !Control.automationPlanning()) {
                            Control.engine.stop();
                            Control.saveState();
                        }
                        try {
                            AutoRoutePreferences settings = new AutoRoutePreferences();
                            if (step.hasOptions()) settings.read(step.configProperties());
                            else settings.maxRoutes = step.count;
                            settings.validate();
                            double lat = Control.engine.latitude, lon = Control.engine.longitude;
                            boolean validOrigin = Double.isFinite(lat) && Double.isFinite(lon)
                                && Math.abs(lat) <= 90 && Math.abs(lon) <= 180;
                            synchronized (AutomationManager.class) {
                                routeGiftOverride = settings.exchangeGifts;
                                routeReturnToStart = settings.returnToStart;
                                routeHasOrigin = validOrigin;
                                routeOriginLat = lat;
                                routeOriginLon = lon;
                                routeBoostFallbackWalking = false;
                                initStepBoostsLocked(settings.boosts);
                            }
                            if (!armActivity()) break;
                            String refused = Control.startGameRoutesForManager(settings);
                            if (refused != null) {
                                Control.event("auto-route-skip", refused);
                                synchronized (AutomationManager.class) {
                                    routeGiftOverride = null;
                                    routeReturnToStart = false;
                                    routeHasOrigin = false;
                                    clearStepBoostsLocked();
                                    stepStatus = prefix + " — skipped (" + refused + ")";
                                }
                                retryStep(refused);
                            } else {
                                synchronized (AutomationManager.class) {
                                    ownedRoutes = true;
                                    routeCompletions = 0;
                                    stepStarted = true;
                                    stepStatus = prefix + " — " + settings.summary();
                                }
                            }
                        } catch (IllegalArgumentException | IllegalStateException busy) {
                            Control.event("auto-route-skip", busy.getMessage());
                            synchronized (AutomationManager.class) {
                                routeGiftOverride = null;
                                routeReturnToStart = false;
                                routeHasOrigin = false;
                                clearStepBoostsLocked();
                                stepStatus = prefix + " — skipped (" + busy.getMessage() + ")";
                            }
                            retryStep(busy.getMessage());
                        }
                    } else {
                        synchronized (AutomationManager.class) {
                            stepStarted = true;
                            stepStatus = prefix + " — waiting";
                        }
                    }
                } else {
                    int activeMask = Control.activeBoostMask();
                    boolean holding = stepBoostsStillHolding(activeMask);
                    if (routeBoostFallbackWalking) {
                        if (!holding) {
                            AutoWalkDynamic.stopManaged();
                            boolean doReturn;
                            double retLat, retLon;
                            synchronized (AutomationManager.class) {
                                routeBoostFallbackWalking = false;
                                ownedRoutes = false;
                                routeGiftOverride = null;
                                clearStepBoostsLocked();
                                doReturn = routeReturnToStart && routeHasOrigin;
                                retLat = routeOriginLat;
                                retLon = routeOriginLon;
                                routeReturnToStart = false;
                                routeHasOrigin = false;
                                stepStatus = prefix + " — boosts finished";
                            }
                            if (doReturn && Control.automationReady()) {
                                try { Control.startManagerReturnWalk(retLat, retLon); }
                                catch (IllegalArgumentException ignored) {}
                            }
                            finishCounted(routeCompletions, step.count, "Route goal not reached");
                        } else if (AutoWalkDynamic.managedFinished()) {
                            AutoWalkDynamic.extendManagedLimit(20);
                        } else {
                            synchronized (AutomationManager.class) {
                                stepStatus = prefix + " — holding (" + boostHoldLabel(activeMask) + ") · " + AutoWalkDynamic.managedStatus();
                            }
                        }
                        break;
                    }
                    if (!Control.gameRoutesRunning()) {
                        if (!ownedRoutes) {
                            retryStep("Another Route run was active");
                            break;
                        }
                        routeCompletions += Control.gameRoutesCompleted();
                        if (holding) {
                            // Try another route first; if none are eligible, fall back to Auto-walk until boosts finish.
                            AutoRoutePreferences extra = new AutoRoutePreferences();
                            if (step.hasOptions()) extra.read(step.configProperties());
                            extra.maxRoutes = 1;
                            String refused = null;
                            try { refused = Control.startGameRoutesForManager(extra); }
                            catch (IllegalArgumentException | IllegalStateException err) { refused = err.getMessage(); }
                            if (refused == null) {
                                synchronized (AutomationManager.class) {
                                    stepStatus = prefix + " — next route for " + boostHoldLabel(activeMask);
                                }
                            } else {
                                walkSpins = 0;
                                AutoWalkDynamic.startManaged(150);
                                synchronized (AutomationManager.class) {
                                    routeBoostFallbackWalking = true;
                                    stepStatus = prefix + " — auto-walking for " + boostHoldLabel(activeMask);
                                }
                            }
                            break;
                        }
                        boolean doReturn;
                        double retLat, retLon;
                        synchronized (AutomationManager.class) {
                            ownedRoutes = false;
                            routeGiftOverride = null;
                            clearStepBoostsLocked();
                            doReturn = routeReturnToStart && routeHasOrigin;
                            retLat = routeOriginLat;
                            retLon = routeOriginLon;
                            routeReturnToStart = false;
                            routeHasOrigin = false;
                            String finalStatus = Control.gameRoutesStatus();
                            stepStatus = prefix + (finalStatus.isEmpty() ? " — done" : " — " + finalStatus);
                        }
                        if (doReturn && Control.automationReady()) {
                            try { Control.startManagerReturnWalk(retLat, retLon); }
                            catch (IllegalArgumentException ignored) {}
                        }
                        finishCounted(routeCompletions, step.count, Control.gameRoutesStatus());
                    } else {
                        synchronized (AutomationManager.class) {
                            String suffix = holding && activeStepBoosts != null
                                ? " · holding for " + boostHoldLabel(activeMask) : "";
                            stepStatus = prefix + " — " + Control.gameRoutesStatus() + suffix;
                        }
                    }
                }
                break;
            }
            case GYM: {
                if (!started) {
                    if (AutoGym.running()) {
                        waitForGymStart(prefix, "the current Auto Gym session");
                        break;
                    }
                    AutoGymPreferences settings = AutoGym.preferences();
                    if (step.hasOptions()) settings.read(step.configProperties());
                    settings.targetDefenders = step.count;
                    if (settings.freeNeutralOnly) settings.deploy = true;
                    settings.maxGyms = 0;
                    if (settings.skipOnCoinCap && AutoGym.earnedCoinCapReached()) {
                        Control.event("auto-gym-skip", "Daily 50-coin cap reached");
                        synchronized (AutomationManager.class) {
                            stepStatus = prefix + " — skipped (Daily 50-coin cap reached)";
                        }
                        skipStep("Daily 50-coin cap reached");
                        break;
                    }
                    if (!Control.desiredEnabled()) {
                        failGymStep(prefix, Control.NEEDS_SPOOFING);
                        break;
                    }
                    if (!Control.motionAllowed() || !Control.clearAutomationMap()) {
                        waitForGymStart(prefix, "a clear game map and location");
                        break;
                    }
                    AutoWalkDynamic.stopManaged();
                    if (Control.engine.walking && !Control.gameRoutesRunning() && !Control.automationPlanning()) {
                        Control.engine.stop();
                        Control.saveState();
                    }
                    try {
                        if (!armActivity()) break;
                        AutoGym.start(settings, false);
                        synchronized (AutomationManager.class) {
                            ownedGym = true;
                            stepStarted = true;
                            gymStartRetryUntilMs = 0;
                            stepStatus = prefix + " — starting";
                        }
                    } catch (IllegalArgumentException | IllegalStateException busy) {
                        if (AutoGym.WAIT_FOR_GAME.equals(busy.getMessage())) {
                            disarmActivity();
                            waitForGymStart(prefix, "the game and location");
                        } else {
                            failGymStep(prefix, busy.getMessage());
                        }
                    }
                } else if (!AutoGym.running()) {
                    String finalGym = AutoGym.status();
                    synchronized (AutomationManager.class) {
                        ownedGym = false;
                        stepStatus = prefix + (finalGym.isEmpty() ? " — done" : " — " + finalGym);
                        gymNeedsReview |= AutoGym.rotationNeedsReview();
                    }
                    if (AutoGym.rotationNeedsReview()) {
                        pauseForInterruptedActivity();
                    } else if (AutoGym.managedTimedOut()) {
                        finishStep(AutoGym.managedMadeProgress() ? PARTIAL : TIMED_OUT, finalGym, false);
                    } else if (AutoGym.managedBlocked() && !AutoGym.managedMadeProgress()) skipStep(finalGym);
                    else if (AutoGym.completed()) completeStep();
                    else finishStep(AutoGym.managedMadeProgress() ? PARTIAL : FAILED, finalGym, false);
                } else {
                    synchronized (AutomationManager.class) {
                        stepStatus = prefix + " — " + AutoGym.status();
                    }
                }
                break;
            }
            case RAID: {
                if (!started) {
                    if (!AutoRaid.running()) {
                        long now = android.os.SystemClock.elapsedRealtime();
                        if (raidStartRetryUntilMs > 0) {
                            if (now >= raidStartRetryUntilMs) {
                                Control.event("auto-raid-skip", "Game readiness timed out before starting the raid");
                                finishStep(TIMED_OUT, "Game readiness timed out before Auto-Raid", true);
                                break;
                            }
                            if (!Control.clearAutomationMap()) break;
                        }
                        AutoWalkDynamic.stopManaged();
                        if (Control.engine.walking && !Control.gameRoutesRunning() && !Control.automationPlanning()) {
                            Control.engine.stop();
                            Control.saveState();
                        }
                        try {
                            AutoRaidPreferences settings = AutoRaid.preferences();
                            boolean fromStep = step.hasOptions();
                            if (fromStep) settings.read(step.configProperties());
                            settings.maxRaids = step.count;
                            Control.event("auto-raid-step", "source=" + (fromStep ? "step" : "global")
                                + " bosses=" + (settings.bosses.isEmpty() ? "any" : settings.bosses)
                                + " max=" + settings.maxRaids);
                            if (!armActivity()) break;
                            AutoRaid.startManaged(settings, AutomationManagerMultiAccount.running());
                            synchronized (AutomationManager.class) {
                                ownedRaid = true;
                                raidStartRetryUntilMs = 0;
                                raidStepProfile = AccountSwitcher.current();
                                raidIdleSinceMs = 0;
                                stepStarted = true;
                                stepStatus = prefix + " — starting";
                            }
                        } catch (IllegalArgumentException | IllegalStateException busy) {
                            if (AutoRaid.WAIT_FOR_GAME.equals(busy.getMessage())) {
                                disarmActivity();
                                synchronized (AutomationManager.class) {
                                    if (raidStartRetryUntilMs == 0) raidStartRetryUntilMs = now + AutomationManagerMultiAccount.READY_MS;
                                    stepStatus = prefix + " — waiting for the game to be ready";
                                }
                                break;
                            }
                            Control.event("auto-raid-skip", busy.getMessage());
                            synchronized (AutomationManager.class) {
                                stepStatus = prefix + " — skipped (" + busy.getMessage() + ")";
                            }
                            retryStep(busy.getMessage());
                        }
                    } else {
                        synchronized (AutomationManager.class) {
                            stepStarted = true;
                            raidStepProfile = AccountSwitcher.current();
                            raidIdleSinceMs = 0;
                            stepStatus = prefix + " — waiting";
                        }
                    }
                } else if (!AutoRaid.running()) {
                    if (!ownedRaid) {
                        retryStep("Another Auto-Raid run was active");
                        break;
                    }
                    String finalRaid = AutoRaid.status();
                    if (raidJoinRefusedForRotation()) {
                        synchronized (AutomationManager.class) { stepStatus = prefix + " — " + finalRaid; }
                        break;
                    }
                    if (!AutoRaid.rotationSafe()) {
                        Control.event("auto-raid-hold", "Unresolved raid outcome; pausing AM: " + finalRaid);
                        pauseForRaidReview(prefix + " — paused (check raid): " + finalRaid);
                        break;
                    }
                    if (Control.catchScreenVisible()) break;
                    synchronized (AutomationManager.class) {
                        ownedRaid = false;
                        raidIdleSinceMs = 0;
                        stepStatus = prefix + (finalRaid.isEmpty() ? " — done" : " — " + finalRaid);
                    }
                    finishBattle(AutoRaid.completedCount(), finalRaid,
                        AutoRaid.managedCompleted(), AutoRaid.managedOutOfPasses());
                } else {
                    AutoRaidPreferences stepPrefs = AutoRaid.preferences();
                    if (step.hasOptions()) stepPrefs.read(step.configProperties());
                    long idleLimitMs = stepPrefs.idleSkipSeconds > 0 ? stepPrefs.idleSkipSeconds * 1000L : 0L;
                    if (idleLimitMs > 0 && AutoRaid.isScanningNoTarget()) {
                        long now = System.currentTimeMillis();
                        boolean skip = false;
                        synchronized (AutomationManager.class) {
                            if (raidIdleSinceMs == 0) raidIdleSinceMs = now;
                            else if (now - raidIdleSinceMs >= idleLimitMs) skip = true;
                        }
                        if (skip) {
                            Control.event("auto-raid-skip", "No matching raids for " + stepPrefs.idleSkipSeconds + "s");
                            activityIdleSkip = true;
                            AutoRaid.stop();
                            synchronized (AutomationManager.class) {
                                stepStatus = prefix + " — no raids for " + stepPrefs.idleSkipSeconds + "s; advancing";
                            }
                            break;
                        }
                    } else {
                        synchronized (AutomationManager.class) { raidIdleSinceMs = 0; }
                    }
                    synchronized (AutomationManager.class) {
                        stepStatus = prefix + " — " + AutoRaid.status();
                    }
                }
                break;
            }
            case ROCKET: {
                if (!started) {
                    if (!AutoRocket.running()) {
                        AutoWalkDynamic.stopManaged();
                        if (Control.engine.walking && !Control.gameRoutesRunning() && !Control.automationPlanning()) {
                            Control.engine.stop();
                            Control.saveState();
                        }
                        try {
                            AutoRocketPreferences settings = AutoRocket.preferences();
                            if (step.hasOptions()) settings.read(step.configProperties());
                            settings.maxBattles = step.count;
                            if (!armActivity()) break;
                            AutoRocket.start(settings, false);
                            synchronized (AutomationManager.class) {
                                ownedRocket = true;
                                rocketIdleSinceMs = 0;
                                stepStarted = true;
                                stepStatus = prefix + " — starting";
                            }
                        } catch (IllegalArgumentException | IllegalStateException busy) {
                            Control.event("auto-rocket-skip", busy.getMessage());
                            synchronized (AutomationManager.class) {
                                stepStatus = prefix + " — skipped (" + busy.getMessage() + ")";
                            }
                            retryStep(busy.getMessage());
                        }
                    } else {
                        synchronized (AutomationManager.class) {
                            stepStarted = true;
                            rocketIdleSinceMs = 0;
                            stepStatus = prefix + " — waiting";
                        }
                    }
                } else if (!AutoRocket.running()) {
                    if (!ownedRocket) {
                        retryStep("Another Auto Rocket run was active");
                        break;
                    }
                    if (AutoRocket.managedNeedsReview()) {
                        pauseForInterruptedActivity();
                        break;
                    }
                    String finalRocket = AutoRocket.status();
                    synchronized (AutomationManager.class) {
                        ownedRocket = false;
                        rocketIdleSinceMs = 0;
                        stepStatus = prefix + (finalRocket.isEmpty() ? " — done" : " — " + finalRocket);
                    }
                    finishBattle(AutoRocket.completedCount(), finalRocket,
                        AutoRocket.managedCompleted(), false);
                } else {
                    AutoRocketPreferences stepPrefs = AutoRocket.preferences();
                    if (step.hasOptions()) stepPrefs.read(step.configProperties());
                    long idleLimitMs = stepPrefs.idleSkipSeconds > 0 ? stepPrefs.idleSkipSeconds * 1000L : 0L;
                    if (idleLimitMs > 0 && AutoRocket.isScanningNoTarget()) {
                        long now = System.currentTimeMillis();
                        boolean skip = false;
                        synchronized (AutomationManager.class) {
                            if (rocketIdleSinceMs == 0) rocketIdleSinceMs = now;
                            else if (now - rocketIdleSinceMs >= idleLimitMs) skip = true;
                        }
                        if (skip) {
                            Control.event("auto-rocket-skip", "No Rocket stops for " + stepPrefs.idleSkipSeconds + "s");
                            activityIdleSkip = true;
                            AutoRocket.stop();
                            synchronized (AutomationManager.class) {
                                stepStatus = prefix + " — no Rocket stops for " + stepPrefs.idleSkipSeconds + "s; advancing";
                            }
                            break;
                        }
                    } else {
                        synchronized (AutomationManager.class) { rocketIdleSinceMs = 0; }
                    }
                    synchronized (AutomationManager.class) {
                        stepStatus = prefix + " — " + AutoRocket.status();
                    }
                }
                break;
            }
            case MAX: {
                if (!started) {
                    if (!AutoMax.running()) {
                        AutoWalkDynamic.stopManaged();
                        if (Control.engine.walking && !Control.gameRoutesRunning() && !Control.automationPlanning()) {
                            Control.engine.stop();
                            Control.saveState();
                        }
                        try {
                            AutoMaxPreferences settings = AutoMax.preferences();
                            boolean fromStep = step.hasOptions();
                            if (fromStep) settings.read(step.configProperties());
                            settings.maxBattles = step.count;
                            if (settings.skipOutsideBattleHours && AutoMaxPreferences.isOutsideBattleHoursNow()) {
                                Control.event("auto-max-skip", "Outside Max Battle hours (9 PM–6 AM)");
                                synchronized (AutomationManager.class) {
                                    stepStatus = prefix + " — skipped (outside 9 PM–6 AM)";
                                }
                                skipStep("Outside Max Battle hours (9 PM–6 AM)");
                                break;
                            }
                            Control.event("auto-max-step", "source=" + (fromStep ? "step" : "global")
                                + " bosses=" + (settings.bosses.isEmpty() ? "any" : settings.bosses)
                                + " max=" + settings.maxBattles);
                            if (!armActivity()) break;
                            AutoMax.start(settings, false);
                            synchronized (AutomationManager.class) {
                                ownedMax = true;
                                maxIdleSinceMs = 0;
                                stepStarted = true;
                                stepStatus = prefix + " — starting";
                            }
                        } catch (IllegalArgumentException | IllegalStateException busy) {
                            Control.event("auto-max-skip", busy.getMessage());
                            synchronized (AutomationManager.class) {
                                stepStatus = prefix + " — skipped (" + busy.getMessage() + ")";
                            }
                            retryStep(busy.getMessage());
                        }
                    } else {
                        synchronized (AutomationManager.class) {
                            stepStarted = true;
                            maxIdleSinceMs = 0;
                            stepStatus = prefix + " — waiting";
                        }
                    }
                } else if (!AutoMax.running()) {
                    if (!ownedMax) {
                        retryStep("Another Auto Max run was active");
                        break;
                    }
                    if (AutoMax.managedNeedsReview()) {
                        pauseForInterruptedActivity();
                        break;
                    }
                    String finalMax = AutoMax.status();
                    synchronized (AutomationManager.class) {
                        ownedMax = false;
                        maxIdleSinceMs = 0;
                        stepStatus = prefix + (finalMax.isEmpty() ? " — done" : " — " + finalMax);
                    }
                    finishBattle(AutoMax.completedCount(), finalMax,
                        AutoMax.managedCompleted(), AutoMax.managedLowParticles());
                } else {
                    AutoMaxPreferences stepPrefs = AutoMax.preferences();
                    if (step.hasOptions()) stepPrefs.read(step.configProperties());
                    long idleLimitMs = stepPrefs.idleSkipSeconds > 0 ? stepPrefs.idleSkipSeconds * 1000L : 0L;
                    if (idleLimitMs > 0 && AutoMax.isScanningNoTarget()) {
                        long now = System.currentTimeMillis();
                        boolean skip = false;
                        synchronized (AutomationManager.class) {
                            if (maxIdleSinceMs == 0) maxIdleSinceMs = now;
                            else if (now - maxIdleSinceMs >= idleLimitMs) skip = true;
                        }
                        if (skip) {
                            Control.event("auto-max-skip", "No Power Spots for " + stepPrefs.idleSkipSeconds + "s");
                            activityIdleSkip = true;
                            AutoMax.stop();
                            synchronized (AutomationManager.class) {
                                stepStatus = prefix + " — no Power Spots for " + stepPrefs.idleSkipSeconds + "s; advancing";
                            }
                            break;
                        }
                    } else {
                        synchronized (AutomationManager.class) { maxIdleSinceMs = 0; }
                    }
                    synchronized (AutomationManager.class) {
                        stepStatus = prefix + " — " + AutoMax.status();
                    }
                }
                break;
            }
            case SNIPER: {
                if (!started) {
                    if (!ShundoSniper.active()) {
                        AutoWalkDynamic.stopManaged();
                        if (Control.engine.walking && !Control.gameRoutesRunning() && !Control.automationPlanning()) {
                            Control.engine.stop();
                            Control.saveState();
                        }
                        try {
                            ShundoSniperPreferences settings = ShundoSniper.snapshotPreferences();
                            if (step.hasOptions()) settings.read(step.configProperties());
                            else settings.targetShinies = step.count;
                            if (!armActivity()) break;
                            String refused = ShundoSniper.startFromManager(Control.application(), settings);
                            if (refused != null) {
                                Control.event("shundo-sniper-skip", refused);
                                synchronized (AutomationManager.class) {
                                    stepStatus = prefix + " — skipped (" + refused + ")";
                                }
                                retryStep(refused);
                            } else {
                                synchronized (AutomationManager.class) {
                                    ownedSniper = true;
                                    stepStarted = true;
                                    stepStatus = prefix + " — " + settings.summary();
                                }
                            }
                        } catch (IllegalArgumentException | IllegalStateException busy) {
                            Control.event("shundo-sniper-skip", busy.getMessage());
                            synchronized (AutomationManager.class) {
                                stepStatus = prefix + " — skipped (" + busy.getMessage() + ")";
                            }
                            retryStep(busy.getMessage());
                        }
                    } else {
                        synchronized (AutomationManager.class) {
                            stepStarted = true;
                            stepStatus = prefix + " — waiting";
                        }
                    }
                } else if (!ShundoSniper.active()) {
                    if (!ownedSniper) {
                        retryStep("Another Shiny Sniper run was active");
                        break;
                    }
                    String finalSniper = ShundoSniper.statusText();
                    synchronized (AutomationManager.class) {
                        ownedSniper = false;
                        stepStatus = prefix + (finalSniper.isEmpty() ? " — done" : " — " + finalSniper);
                    }
                    if (ShundoSniper.managedCompleted()) completeStep();
                    else finishStep(ShundoSniper.managedMadeProgress() ? PARTIAL : FAILED, finalSniper, false);
                } else {
                    synchronized (AutomationManager.class) {
                        stepStatus = prefix + " — " + ShundoSniper.statusText();
                    }
                }
                break;
            }
            case RESEARCH: {
                // Research runs automatically from ResearchSettings checkboxes once enabled by the user.
                boolean automating = ResearchSettings.automating();
                synchronized (AutomationManager.class) {
                    stepStatus = automating
                        ? prefix + " — active"
                        : prefix + " — open Research to tick boxes";
                }
                if (automating) completeStep();
                else skipStep("open Research to tick boxes");
                break;
            }
            case GIFTS: {
                if (!started) {
                    if (!GiftBatchSettings.running()) {
                        if (!Control.giftsAllowed()) {
                            synchronized (AutomationManager.class) {
                                stepStatus = prefix + " — skipped (gifts unavailable)";
                            }
                            skipStep("gifts unavailable");
                            break;
                        }
                        try {
                            if (!armActivity()) break;
                            Properties options = step.configProperties();
                            GiftBatchSettings.start(
                                Boolean.parseBoolean(options.getProperty("giftBatchFullBag",
                                    Boolean.toString(GiftBatchSettings.fullBagDefault()))),
                                Boolean.parseBoolean(options.getProperty("giftBatchPinPostcards",
                                    Boolean.toString(GiftBatchSettings.pinPostcardsDefault()))));
                            synchronized (AutomationManager.class) {
                                ownedGifts = true;
                                stepStarted = true;
                                stepStatus = prefix + " — running";
                            }
                        } catch (IllegalStateException busy) {
                            synchronized (AutomationManager.class) {
                                stepStatus = prefix + " — skipped (" + busy.getMessage() + ")";
                            }
                            retryStep(busy.getMessage());
                        }
                    } else {
                        synchronized (AutomationManager.class) {
                            stepStarted = true;
                            stepStatus = prefix + " — waiting";
                        }
                    }
                } else if (!GiftBatchSettings.running()) {
                    if (!ownedGifts) {
                        retryStep("Another gifts run was active");
                        break;
                    }
                    synchronized (AutomationManager.class) {
                        ownedGifts = false;
                    }
                    long progress = GiftBatchSettings.completedActions();
                    if (GiftBatchSettings.completed()) {
                        if (progress > 0) completeStep();
                        else skipStep("No gifts to send or open");
                    } else finishStep(progress > 0 ? PARTIAL : FAILED, GiftBatchSettings.status(), false);
                } else {
                    synchronized (AutomationManager.class) {
                        stepStatus = prefix + " — running";
                    }
                }
                break;
            }
            case DAILIES: {
                if (!started) {
                    if (!EzDailies.running()) {
                        try {
                            int mask = step.dailyMask != 0 ? step.dailyMask : EzDailies.steps();
                            if (!armActivity()) break;
                            EzDailies.startManaged(mask);
                            synchronized (AutomationManager.class) {
                                ownedDailies = true;
                                stepStarted = true;
                                stepStatus = prefix + " — running";
                            }
                        } catch (IllegalArgumentException | IllegalStateException busy) {
                            synchronized (AutomationManager.class) {
                                stepStatus = prefix + " — skipped (" + busy.getMessage() + ")";
                            }
                            retryStep(busy.getMessage());
                        }
                    } else {
                        synchronized (AutomationManager.class) {
                            stepStarted = true;
                            stepStatus = prefix + " — waiting";
                        }
                    }
                } else if (!EzDailies.running()) {
                    if (!ownedDailies) {
                        retryStep("Another EZ Dailies run was active");
                        break;
                    }
                    synchronized (AutomationManager.class) {
                        ownedDailies = false;
                    }
                    if (EzDailies.managedCompleted()) completeStep();
                    else if (EzDailies.managedAllSkipped()) skipStep("No selected dailies ran");
                    else finishStep(EzDailies.managedMadeProgress() ? PARTIAL : FAILED, EzDailies.status(), false);
                } else {
                    synchronized (AutomationManager.class) {
                        stepStatus = prefix + " — " + EzDailies.status();
                    }
                }
                break;
            }
            case ARCHIVED:
                finishStep(FAILED, step.title() + " is unavailable in this version", false);
                break;
            case SET:
                throw new IllegalStateException("Activity Set was not expanded");
        }
    }

    private static void waitForGymStart(String prefix, String reason) {
        long now = android.os.SystemClock.elapsedRealtime();
        synchronized (AutomationManager.class) {
            if (gymStartRetryUntilMs == 0) gymStartRetryUntilMs = now + AutomationManagerMultiAccount.READY_MS;
            if (now < gymStartRetryUntilMs) {
                stepStatus = prefix + " — waiting for " + reason;
                return;
            }
        }
        failGymStep(prefix, "Timed out waiting for " + reason);
    }

    private static void failGymStep(String prefix, String reason) {
        String failure = reason == null || reason.isEmpty() ? "Auto Gym ended without completion" : reason;
        Control.event("auto-gym-skip", failure);
        synchronized (AutomationManager.class) {
            stepStatus = prefix + " — skipped (" + failure + ")";
            retryStep(failure);
        }
    }

    private static synchronized void completeStep() {
        finishStep(COMPLETE, "", false);
    }

    private static synchronized void skipStep(String reason) {
        finishStep(SKIPPED, reason, false);
    }

    private static void retryStep(String reason) {
        finishStep(FAILED, reason, true);
    }

    private static void finishCounted(int progress, int goal, String reason) {
        if (progress >= goal) completeStep();
        else finishStep(progress > 0 ? PARTIAL : FAILED, reason, false);
    }

    private static void finishBattle(int progress, String status, boolean completed, boolean resourceLimit) {
        if (completed) completeStep();
        else if ((activityIdleSkip || resourceLimit) && progress == 0)
            skipStep(resourceLimit ? status : "No matching targets before the idle limit");
        else finishStep(progress > 0 ? PARTIAL : FAILED, status, false);
    }

    private static synchronized void disarmActivity() {
        visit.inFlight = false;
        checkpointVisit();
    }

    private static synchronized void finishStep(AutomationManagerVisit.Outcome outcome, String reason, boolean retrySafe) {
        if (currentStep() == null) return;
        String detail = reason == null || reason.isEmpty() ? currentStep().title() + " ended" : reason;
        visit.finish(outcome, detail, retrySafe);
        retryNotBefore = currentStep() != null && visit.retrying()
            ? android.os.SystemClock.elapsedRealtime() + ACTIVITY_RETRY_DELAY_MS : 0L;
        Control.event("automation-manager-activity", outcome + " · " + detail);
        stepStarted = false;
        activityProfile = null;
        activityIdleSkip = false;
        if (currentStep() != null) walkSpins = 0;
        raidStartRetryUntilMs = 0;
        gymStartRetryUntilMs = 0;
        if (currentStep() == null) stepStatus = completionSummaryLocked();
        if (!checkpointVisit()) {
            paused = true;
            stepStatus = "Paused · could not save activity progress";
        }
    }

    private static String completionSummaryLocked() {
        String counts = visit.completed + " completed · " + visit.skipped + " skipped";
        if (visit.partial > 0) counts += " · " + visit.partial + " partial";
        if (visit.failed > 0) counts += " · " + visit.failed + " failed";
        String reason = planOutcomeReason();
        return counts + (reason.isEmpty() || visit.result() == COMPLETE ? "" : " · " + reason);
    }

    static boolean autoTagEnabled() { return autoTag.enabled(); }
    static void setAutoTagEnabled(boolean on) {
        autoTag.setEnabled(on);
        Control.saveSettings();
    }
    static int autoTagMask() { return autoTag.mask(); }
    static boolean autoTagRuleEnabled(int flag) { return autoTag.ruleEnabled(flag); }
    static void setAutoTagRuleEnabled(int flag, boolean on) {
        autoTag.setRuleEnabled(flag, on);
        Control.saveSettings();
    }
    static void setAutoTagMask(int mask) {
        autoTag.setMask(mask);
        Control.saveSettings();
    }
    static int autoTagGymMinCp() { return autoTag.gymMinCp(); }
    static void setAutoTagGymMinCp(int cp) {
        autoTag.setGymMinCp(cp);
        Control.saveSettings();
    }
    static String autoTagStatus() { return autoTag.status(); }
    static void setAutoTagStatus(String status) {
        autoTag.setStatus(status);
        if (status.startsWith("Storage complete") || status.startsWith("Storage stopped")) autoTag.scan = 0;
    }
    static String autoTagSummaryText() { return autoTag.summaryText(); }
    static int autoTagRuleCount() { return autoTag.enabledRuleCount(); }
    static String autoTagConfigString(int keepIvPct, int keepLevel, int glRank, int ulRank, int mlRank, String country) {
        return autoTag.configString(active && !paused, keepIvPct, keepLevel, glRank, ulRank, mlRank, country);
    }

    static synchronized int get(AutomationManagerPreferences.Setting setting) {
        return prefs.get(setting);
    }

    static void set(AutomationManagerPreferences.Setting setting, int value) {
        synchronized (AutomationManager.class) {
            if (prefs.get(setting) == value) return;
            prefs.set(setting, value);
            if (setting == RANDOMIZE_SPEED || setting == WALK_MIN || setting == WALK_MAX
                    || setting == WALK_INTERVAL) resetWalkRoll();
        }
        Control.saveSettings();
    }

    static void configureAutoWalk(boolean enabled, int count) {
        synchronized (AutomationManager.class) {
            prefs.set(AUTO_WALK_POIS, count);
            prefs.set(AUTO_WALK, enabled ? 1 : 0);
            int walkIdx = -1;
            for (int i = 0; i < activities.size(); i++) {
                if (activities.get(i).kind == AutomationManagerPlan.Kind.WALK) {
                    walkIdx = i;
                    break;
                }
            }
            if (enabled) {
                if (walkIdx >= 0) {
                    activities.set(walkIdx, activities.get(walkIdx).withCount(count));
                } else if (activities.size() < AutomationManagerPlan.LIMIT) {
                    activities.add(AutomationManagerPlan.Step.walk(count));
                }
            } else if (walkIdx >= 0) {
                activities.remove(walkIdx);
            }
        }
        Control.saveSettings();
    }

    static synchronized void spinResult(boolean success) {
        if (active && !paused && success && spunStops < prefs.get(SPIN_LIMIT)) {
            spunStops++;
            if (stepStarted && (currentStep() != null && currentStep().kind == AutomationManagerPlan.Kind.WALK
                    || routeBoostFallbackWalking)) walkSpins++;
        }
    }

    static synchronized int spunStops() { return spunStops; }
    static int walkSpins() { return walkSpins; }

    static boolean needsBallCatalog() {
        return active && !paused && prefs.get(PRIORITIZE_CATCH) != 0;
    }

    static boolean dashboardCatchOnly() {
        return active && !paused && prefs.isPrioritizeCatchActive();
    }

    static boolean prioritizeCatchHoldingSpin() {
        if (!active || paused || prefs.get(PRIORITIZE_CATCH) == 0) {
            prefs.resetPrioritizeCatchState();
            return false;
        }
        int used = Control.itemBagOccupiedCount();
        int max = Control.itemBagMax();
        java.util.Map<Integer, Integer> counts = Control.itemCounts();
        boolean ballsKnown = counts != null && !counts.isEmpty();
        int poke = ballsKnown ? counts.getOrDefault(SmartItems.ID_POKE_BALL, 0) : 0;
        int great = ballsKnown ? counts.getOrDefault(SmartItems.ID_GREAT_BALL, 0) : 0;
        int ultra = ballsKnown ? counts.getOrDefault(SmartItems.ID_ULTRA_BALL, 0) : 0;
        boolean wasActive = prefs.isPrioritizeCatchActive();
        boolean nowActive = prefs.updatePrioritizeCatch(used, max, ballsKnown, poke, great, ultra);
        if (wasActive != nowActive) {
            int pct = (used >= 0 && max > 0) ? (int) Math.min(100L, (used * 100L) / max) : -1;
            Control.event("automation-manager-bag-catch", nowActive
                ? "ON bag=" + pct + "% balls=" + poke + "/" + great + "/" + ultra
                : "OFF (resume spin) bag=" + pct + "% balls=" + poke + "/" + great + "/" + ultra);
        }
        return nowActive;
    }

    static String prioritizeCatchStatus() {
        if (prefs.get(PRIORITIZE_CATCH) == 0) return "";
        int used = Control.itemBagOccupiedCount();
        int max = Control.itemBagMax();
        java.util.Map<Integer, Integer> counts = Control.itemCounts();
        boolean ballsKnown = counts != null && !counts.isEmpty();
        int poke = ballsKnown ? counts.getOrDefault(SmartItems.ID_POKE_BALL, 0) : -1;
        int great = ballsKnown ? counts.getOrDefault(SmartItems.ID_GREAT_BALL, 0) : -1;
        int ultra = ballsKnown ? counts.getOrDefault(SmartItems.ID_ULTRA_BALL, 0) : -1;
        int pct = (used >= 0 && max > 0) ? (int) Math.min(100L, (used * 100L) / max) : -1;
        int thresh = prefs.get(PRIORITIZE_CATCH_BAG_PCT);
        String res = prefs.get(PRIORITIZE_CATCH_RES_POKE) + "/"
            + prefs.get(PRIORITIZE_CATCH_RES_GREAT) + "/"
            + prefs.get(PRIORITIZE_CATCH_RES_ULTRA);
        if (active && !paused && prefs.isPrioritizeCatchActive()) {
            return "Catch-only active · waiting for balls ≤ " + res
                + (ballsKnown ? " (now " + poke + "/" + great + "/" + ultra + ")" : "");
        }
        if (pct < 0) return "Waiting for bag occupancy data (threshold " + thresh + "%)";
        if (!ballsKnown) return "Bag " + pct + "% · waiting for ball counts";
        if (poke <= prefs.get(PRIORITIZE_CATCH_RES_POKE)
            && great <= prefs.get(PRIORITIZE_CATCH_RES_GREAT)
            && ultra <= prefs.get(PRIORITIZE_CATCH_RES_ULTRA)) {
            return "Ball reserve reached (" + poke + "/" + great + "/" + ultra + " ≤ " + res + ") · spinning allowed";
        }
        return "Bag " + pct + "% (threshold " + thresh + "%) · balls " + poke + "/" + great + "/" + ultra;
    }

    static synchronized int vgpOptions(int standaloneOptions, int heldLanes) {
        if (!active || paused) return standaloneOptions & ~heldLanes;
        int radius = prefs.get(BATCH_RADIUS);
        boolean batch = prefs.get(BATCH_CATCH) != 0;
        int options = batch ? BATCH_MODE | (radius << BATCH_RADIUS_SHIFT) : SMART_MODE;
        if (!batch || radius > 0) options |= 1;
        if (spunStops < prefs.get(SPIN_LIMIT) && (heldLanes & 2) == 0 && !prioritizeCatchHoldingSpin()) {
            options |= 2;
            if (prefs.get(SPIN_BATCH) != 0) {
                options |= 1 << 28;
                options |= prefs.get(SPIN_MIN) << 14;
                options |= prefs.get(SPIN_MAX) << 21;
            }
        }
        return options & ~heldLanes;
    }

    private static void resetWalkRoll() {
        rolledSpeed = -1;
        nextWalkRoll = 0;
    }

    static synchronized double walkSpeed(long now) {
        if (!active) return Double.NaN;
        if (paused) return 0.0;
        if (prefs.get(RANDOMIZE_SPEED) == 0) return prefs.get(WALK_SPEED);
        if (rolledSpeed < 0 || now >= nextWalkRoll) {
            int first = prefs.get(WALK_MIN) * 100;
            int last = prefs.get(WALK_MAX) * 100;
            int choices = last - first + 1;
            boolean excludePrevious = choices > 1 && rolledSpeed >= first && rolledSpeed <= last;
            int roll = first + ThreadLocalRandom.current().nextInt(choices - (excludePrevious ? 1 : 0));
            if (excludePrevious && roll >= rolledSpeed) roll++;
            rolledSpeed = roll;
            nextWalkRoll = now + prefs.get(WALK_INTERVAL) * 1000L;
        }
        return rolledSpeed / 100.0;
    }
}
