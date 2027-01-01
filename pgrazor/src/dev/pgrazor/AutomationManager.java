package dev.pgrazor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ThreadLocalRandom;

import static dev.pgrazor.AutomationManagerPreferences.Setting.*;

/** Runtime ownership for the Catching and Auto-walk settings. */
final class AutomationManager {
    // The existing VGP options field carries the mode and the Batch Catch radius to encounter_host.
    private static final int SMART_MODE = 1 << 4;
    private static final int BATCH_MODE = 1 << 5;
    private static final int BATCH_RADIUS_SHIFT = 8;
    private static final AutomationManagerPreferences prefs = new AutomationManagerPreferences();
    static final AutoTagPreferences autoTag = new AutoTagPreferences();
    private static final List<AutomationManagerPlan.Step> activities = new ArrayList<>();
    private static volatile boolean active;
    private static volatile boolean paused;
    private static volatile long dashboardRunSequence;
    private static long nextWalkRoll;
    private static int rolledSpeed = -1;
    private static int spunStops;
    private static int stepCursor = -1;
    private static boolean stepStarted;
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
    private static String gymFailure = "";
    private static boolean gymNeedsReview;
    private static long rocketIdleSinceMs;
    private static long maxIdleSinceMs;
    private static String stepStatus = "";
    private static int stepCompletedCount;
    private static int stepSkippedCount;
    private static String lastSkipReason = "";
    private static String raidStepProfile;
    private static volatile RaidReview raidReview;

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
        if (enabled && !active) {
            dashboardRunSequence++;
            spunStops = 0;
            stepCursor = activities.isEmpty() ? -1 : 0;
            stepStarted = false;
            stepCompletedCount = 0;
            stepSkippedCount = 0;
            lastSkipReason = "";
            stepStatus = "";
            Control.clearRouteSessionVisited();
        }
        active = enabled;
        paused = enabled && raidReview != null;
        if (!enabled) {
            prefs.resetPrioritizeCatchState();
            stepCursor = -1;
            stepStarted = false;
            stepCompletedCount = 0;
            stepSkippedCount = 0;
            lastSkipReason = "";
            gymStartRetryUntilMs = 0;
            gymFailure = "";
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
            rocketIdleSinceMs = 0;
            maxIdleSinceMs = 0;
            stepStatus = "";
        }
        resetWalkRoll();
    }

    /** Resume the same visit without clearing its confirmed spin count. */
    static synchronized void resumeActive() {
        if (dashboardRunSequence == 0) dashboardRunSequence++;
        active = true;
        paused = raidReview != null;
        if (stepCursor < 0 && !activities.isEmpty()) stepCursor = 0;
        resetWalkRoll();
    }

    static synchronized void setPaused(boolean value) {
        if (!active) { paused = false; return; }
        paused = value || raidReview != null;
        if (paused) resetWalkRoll();
    }

    static RaidReview pendingRaidReview() { return raidReview; }

    static synchronized void suspendActive() {
        if (raidReview != null) return;
        if (active && stepStarted && stepCursor >= 0 && stepCursor < activities.size()
                && activities.get(stepCursor).kind == AutomationManagerPlan.Kind.RAID) {
            if (!AutoRaid.rotationSafe()) pauseForRaidReview("Paused (check raid): " + AutoRaid.status());
            return;
        }
        setActive(false);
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
        for (AutomationManagerPlan.Step step : activities) {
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
        for (AutomationManagerPlan.Step step : activities) {
            if (step.kind == AutomationManagerPlan.Kind.WALK) return true;
        }
        return false;
    }

    static synchronized boolean hasLocationStep() {
        for (AutomationManagerPlan.Step step : activities) {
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

    static synchronized boolean allowsCatching() {
        return active && !paused && !activities.isEmpty()
            && stepCursor >= 0 && stepCursor < activities.size()
            && raidStartRetryUntilMs == 0 && gymStartRetryUntilMs == 0 && !raidJoinRefusedForRotation();
    }

    static synchronized boolean blocksIdleWalk() {
        return active && (activities.isEmpty() || stepCursor >= activities.size()
            || raidStartRetryUntilMs > 0 || gymStartRetryUntilMs > 0 || raidJoinRefusedForRotation());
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

        DashboardActivity(AutomationManagerPlan.Step step, int position, int count, String status,
                          boolean completed, int completedCount, int skippedCount) {
            this.step = step;
            this.position = position;
            this.count = count;
            this.status = status;
            this.completed = completed;
            this.completedCount = completedCount;
            this.skippedCount = skippedCount;
        }

        boolean allSkipped() {
            return completed && completedCount == 0 && skippedCount > 0;
        }
    }

    static synchronized DashboardActivity dashboardActivity() {
        int size = activities.size();
        boolean current = active && stepCursor >= 0 && stepCursor < size;
        return new DashboardActivity(current ? activities.get(stepCursor) : null,
                current ? stepCursor + 1 : 0, size, active ? stepStatus : "",
                active && size > 0 && stepCursor >= size, stepCompletedCount, stepSkippedCount);
    }

    static synchronized boolean planCompleted() {
        return active && !activities.isEmpty() && stepCursor >= activities.size();
    }

    static synchronized String planFailureReason() {
        return planCompleted() && stepCompletedCount == 0 ? gymFailure : "";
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
        int index;
        int total;
        boolean started;
        synchronized (AutomationManager.class) {
            if (!active || paused || (!stepStarted && AutomationManagerMultiAccount.watchdogPending())) return;
            total = activities.size();
            if (total == 0) {
                stepCursor = -1;
                stepStatus = "No activities added — add an activity first.";
                return;
            }
            if (stepCursor < 0) stepCursor = 0;
            if (stepCursor >= total) {
                stepStatus = completionSummaryLocked(total);
                return;
            }
            index = stepCursor;
            step = activities.get(index);
            started = stepStarted;
        }

        String prefix = (index + 1) + "/" + total + " · " + step.title();
        switch (step.kind) {
            case WALK: {
                if (!started) {
                    StepBoostPreferences boosts = new StepBoostPreferences();
                    if (!step.config.isEmpty()) boosts.read(step.configProperties());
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
                    if (AutoWalkDynamic.managedFinished()) {
                        if (holding) {
                            // Keep walking different POIs until all selected boost timers end.
                            AutoWalkDynamic.extendManagedLimit(Math.max(20, step.count));
                        } else {
                            synchronized (AutomationManager.class) { clearStepBoostsLocked(); }
                            completeStep();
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
                            if (!step.config.isEmpty()) settings.read(step.configProperties());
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
                                skipStep(refused);
                            } else {
                                synchronized (AutomationManager.class) {
                                    ownedRoutes = true;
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
                            skipStep(busy.getMessage());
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
                            completeStep();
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
                        if (holding) {
                            // Try another route first; if none are eligible, fall back to Auto-walk until boosts finish.
                            AutoRoutePreferences extra = new AutoRoutePreferences();
                            if (!step.config.isEmpty()) extra.read(step.configProperties());
                            extra.maxRoutes = 1;
                            String refused = null;
                            try { refused = Control.startGameRoutesForManager(extra); }
                            catch (IllegalArgumentException | IllegalStateException err) { refused = err.getMessage(); }
                            if (refused == null) {
                                synchronized (AutomationManager.class) {
                                    stepStatus = prefix + " — next route for " + boostHoldLabel(activeMask);
                                }
                            } else {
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
                        completeStep();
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
                    if (AutoGym.coinGoalReached()) {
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
                        AutoGymPreferences settings = AutoGym.preferences();
                        settings.targetDefenders = step.count;
                        settings.maxGyms = 0; // Leave Priority 1 uncapped up to 20 active defenders.
                        AutoGym.start(settings, false);
                        synchronized (AutomationManager.class) {
                            ownedGym = true;
                            stepStarted = true;
                            gymStartRetryUntilMs = 0;
                            stepStatus = prefix + " — starting";
                        }
                    } catch (IllegalArgumentException | IllegalStateException busy) {
                        if (AutoGym.WAIT_FOR_GAME.equals(busy.getMessage())) {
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
                    if (AutoGym.completed()) completeStep();
                    else failGymStep(prefix, finalGym);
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
                                skipStep("Game readiness timed out");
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
                            boolean fromStep = !step.config.isEmpty();
                            if (fromStep) settings.read(step.configProperties());
                            settings.maxRaids = step.count;
                            Control.event("auto-raid-step", "source=" + (fromStep ? "step" : "global")
                                + " bosses=" + (settings.bosses.isEmpty() ? "any" : settings.bosses)
                                + " max=" + settings.maxRaids);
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
                            skipStep(busy.getMessage());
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
                    completeStep();
                } else {
                    AutoRaidPreferences stepPrefs = AutoRaid.preferences();
                    if (!step.config.isEmpty()) stepPrefs.read(step.configProperties());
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
                            if (!step.config.isEmpty()) settings.read(step.configProperties());
                            settings.maxBattles = step.count;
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
                            skipStep(busy.getMessage());
                        }
                    } else {
                        synchronized (AutomationManager.class) {
                            stepStarted = true;
                            rocketIdleSinceMs = 0;
                            stepStatus = prefix + " — waiting";
                        }
                    }
                } else if (!AutoRocket.running()) {
                    String finalRocket = AutoRocket.status();
                    synchronized (AutomationManager.class) {
                        ownedRocket = false;
                        rocketIdleSinceMs = 0;
                        stepStatus = prefix + (finalRocket.isEmpty() ? " — done" : " — " + finalRocket);
                    }
                    completeStep();
                } else {
                    AutoRocketPreferences stepPrefs = AutoRocket.preferences();
                    if (!step.config.isEmpty()) stepPrefs.read(step.configProperties());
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
                            boolean fromStep = !step.config.isEmpty();
                            if (fromStep) settings.read(step.configProperties());
                            settings.maxBattles = step.count;
                            Control.event("auto-max-step", "source=" + (fromStep ? "step" : "global")
                                + " bosses=" + (settings.bosses.isEmpty() ? "any" : settings.bosses)
                                + " max=" + settings.maxBattles);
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
                            skipStep(busy.getMessage());
                        }
                    } else {
                        synchronized (AutomationManager.class) {
                            stepStarted = true;
                            maxIdleSinceMs = 0;
                            stepStatus = prefix + " — waiting";
                        }
                    }
                } else if (!AutoMax.running()) {
                    String finalMax = AutoMax.status();
                    synchronized (AutomationManager.class) {
                        ownedMax = false;
                        maxIdleSinceMs = 0;
                        stepStatus = prefix + (finalMax.isEmpty() ? " — done" : " — " + finalMax);
                    }
                    completeStep();
                } else {
                    AutoMaxPreferences stepPrefs = AutoMax.preferences();
                    if (!step.config.isEmpty()) stepPrefs.read(step.configProperties());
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
                            if (!step.config.isEmpty()) settings.read(step.configProperties());
                            else settings.targetShinies = step.count;
                            String refused = ShundoSniper.startFromManager(Control.application(), settings);
                            if (refused != null) {
                                Control.event("shundo-sniper-skip", refused);
                                synchronized (AutomationManager.class) {
                                    stepStatus = prefix + " — skipped (" + refused + ")";
                                }
                                skipStep(refused);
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
                            skipStep(busy.getMessage());
                        }
                    } else {
                        synchronized (AutomationManager.class) {
                            stepStarted = true;
                            stepStatus = prefix + " — waiting";
                        }
                    }
                } else if (!ShundoSniper.active()) {
                    String finalSniper = ShundoSniper.statusText();
                    synchronized (AutomationManager.class) {
                        ownedSniper = false;
                        stepStatus = prefix + (finalSniper.isEmpty() ? " — done" : " — " + finalSniper);
                    }
                    completeStep();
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
                            GiftBatchSettings.start(GiftBatchSettings.fullBagDefault(),
                                GiftBatchSettings.pinPostcardsDefault());
                            synchronized (AutomationManager.class) {
                                ownedGifts = true;
                                stepStarted = true;
                                stepStatus = prefix + " — running";
                            }
                        } catch (IllegalStateException busy) {
                            synchronized (AutomationManager.class) {
                                stepStatus = prefix + " — skipped (" + busy.getMessage() + ")";
                            }
                            skipStep(busy.getMessage());
                        }
                    } else {
                        synchronized (AutomationManager.class) {
                            stepStarted = true;
                            stepStatus = prefix + " — waiting";
                        }
                    }
                } else if (!GiftBatchSettings.running()) {
                    synchronized (AutomationManager.class) {
                        ownedGifts = false;
                    }
                    completeStep();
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
                            EzDailies.start(mask);
                            synchronized (AutomationManager.class) {
                                ownedDailies = true;
                                stepStarted = true;
                                stepStatus = prefix + " — running";
                            }
                        } catch (IllegalStateException busy) {
                            synchronized (AutomationManager.class) {
                                stepStatus = prefix + " — skipped (" + busy.getMessage() + ")";
                            }
                            skipStep(busy.getMessage());
                        }
                    } else {
                        synchronized (AutomationManager.class) {
                            stepStarted = true;
                            stepStatus = prefix + " — waiting";
                        }
                    }
                } else if (!EzDailies.running()) {
                    synchronized (AutomationManager.class) {
                        ownedDailies = false;
                    }
                    completeStep();
                } else {
                    synchronized (AutomationManager.class) {
                        stepStatus = prefix + " — " + EzDailies.status();
                    }
                }
                break;
            }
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
            gymFailure = failure;
            stepStatus = prefix + " — skipped (" + failure + ")";
            skipStep(failure);
        }
    }

    private static synchronized void completeStep() {
        stepCompletedCount++;
        advanceStep();
    }

    private static synchronized void skipStep(String reason) {
        stepSkippedCount++;
        if (reason != null && !reason.isEmpty()) lastSkipReason = reason;
        advanceStep();
    }

    private static String completionSummaryLocked(int total) {
        if (stepSkippedCount == 0) return "All " + total + " activities completed.";
        if (stepCompletedCount == 0) {
            return "No activities ran (" + stepSkippedCount + " skipped"
                + (lastSkipReason.isEmpty() ? "" : ": " + lastSkipReason) + ").";
        }
        return stepCompletedCount + " completed, " + stepSkippedCount + " skipped"
            + (lastSkipReason.isEmpty() ? "" : " (" + lastSkipReason + ")") + ".";
    }

    private static synchronized void advanceStep() {
        stepCursor++;
        stepStarted = false;
        raidStartRetryUntilMs = 0;
        gymStartRetryUntilMs = 0;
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
        if (active && !paused && success && spunStops < prefs.get(SPIN_LIMIT)) spunStops++;
    }

    static synchronized int spunStops() { return spunStops; }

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
