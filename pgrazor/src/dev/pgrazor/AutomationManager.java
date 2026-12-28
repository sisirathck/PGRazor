package dev.pgrazor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import dev.pgrazor.AutomationManagerPlan.Step;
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
    static final AutoTagPreferences autoTag = new AutoTagPreferences();
    private static final ScheduledExecutorService speedScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "automation-manager-speed");
        t.setDaemon(true);
        return t;
    });
    private static ScheduledFuture<?> speedTask = null;
    private static long activityDeadline, gymReadDeadline;
    private static TrainerTeam teamCheck;
    private static Step pendingTeamStep;
    private static AutoGymPreferences gymMaintenance;
    private static MotionEngine.RouteSnapshot maintenanceWalk;
    private static double maintenanceDistance;
    private static long nextMaintenanceCheck, nextMaintenanceVisit;
    private static boolean maintenanceStopping;
    private static double[] sniperOrigin;
    private static boolean sniperFinishing;
    private static volatile boolean waitingAfterSniper;
    private static Double savedStandaloneWalkSpeedKmh = null;
    private static volatile boolean managerStartedWalk = false;
    private static boolean awaitingPresetPois;
    static final long AWAITING_POIS_TIMEOUT_MS = 30_000L;
    private static long awaitingPresetPoisDeadline;
    private static boolean managerStartedVgp = false;
    private static String autoWalkNote = "";

    private static volatile List<Step> plan = new ArrayList<>();
    private static List<Step> runPlan = java.util.Collections.emptyList();
    private static final List<Integer> activityRows = new ArrayList<>();
    private static final List<SetRun> activitySets = new ArrayList<>();
    private static final java.util.Set<String> completedOnce = new java.util.HashSet<>();
    private static final java.util.Set<String> bagCleanAttemptedSteps = new java.util.HashSet<>();
    private static boolean freeRaidPassExhausted;
    private static boolean activeRaidFreePassOnly;
    private static final int CONSUMABLE_READY_SECONDS = 15;
    private static final int CONSUMABLE_CONFIRM_SECONDS = 12;
    static final int CONSUMABLE_MAX_SECONDS = CONSUMABLE_READY_SECONDS + CONSUMABLE_CONFIRM_SECONDS;
    private static int remainingConsumables, requestedConsumable;
    private static long consumableDeadline;
    private static final List<String> consumableIssues = new ArrayList<>();

    private static final class SetRun {
        final String id;
        final int start, end, count;
        final boolean once;
        final AutoGymPreferences maintenance;
        int remaining;

        SetRun(int start, Step set) {
            id = set.id;
            this.start = start;
            end = start + set.children.size() - 1;
            once = set.runOnce;
            count = remaining = set.count;
            maintenance = planMaintenance(set.children);
        }
    }
    private static volatile int cursor = -1;
    private static volatile int planCycle = 1;
    private static volatile boolean cycleMadeProgress = false;
    private static boolean cycleYielded;
    private static volatile int walkPasses = 0;
    private static volatile double[][] managerWalkRoute;
    private static volatile long incenseGuardToken = Math.max(1L, System.currentTimeMillis());
    private static volatile boolean incenseBirdPaused;
    private static volatile long incenseBirdMapAt;
    private static int walkSpunCount;
    private static int restoredWalkArrivals, restoredCatchOnlyVisits;
    private static long nextWalkCheckpoint;
    private static boolean resumedPassFinished;
    private static AutomationWalkCheckpoint walkToResume;
    private static int spinCallbacks, cooldownTransitions;
    private static ManagerPois lastSpinSnapshot;
    private static volatile Object dailyOwner;
    private static volatile long walkGeneration;
    private static volatile String lastResult = "";
    private static boolean endedWithCleanupFailure;
    static final String PLAY_TIME_COMPLETE = "Play time reached · activity finished";
    private static volatile Properties multiAccountRestoreBackup;
    private static long managedPlayDeadline;
    private static long managedVisitStarted;
    private static volatile boolean beginnerRestocking;
    private static final int BEGINNER_RESTOCK_START = 10;
    private static final int BEGINNER_RESTOCK_TARGET = 20;
    static final String BEGINNER_LEVEL_COMPLETE = "Beginner level cutoff reached";
    private static long lastAutoResumeAttemptAt;
    private static volatile boolean autoResumeArmed;

    private static volatile long pausedAt;
    private static volatile boolean pausedByBackground;
    private static final long TARGET_FIRST_WAIT_MS = 5 * 60_000L;
    private static final long TARGET_RETRY_WAIT_MS = 2 * 60_000L + 30_000L;
    private static final long RAID_EMPTY_WAIT_MS = 60_000L;
    static final long DEFER_MIN_WAIT_MS = 60_000L;
    private static int pendingRetryIndex = -1, deferredFromCursor = -1, resumeAfterRetryCursor = -1;
    private static long deferredAtElapsed;
    private static boolean lastStepSkippedNoMove;
    private static boolean runningRetry;
    private static final java.util.Set<Integer> retriedSteps = new java.util.HashSet<>();
    private static long idleTargetSince, raidEmptySince;
    private static boolean allowMissingGymToday;
    private static long cycleStarted,previousCycleMs;
    // The preference token also changes when Batch Catch is edited mid-run.
    static final class DashboardSession {
        final String account = AccountProfiles.currentId();
        final long started = System.currentTimeMillis();
        volatile double[] baseline = SessionStats.snapshotLatest();

        void captureFirstReading() {
            if (baseline == null && account.equals(AccountProfiles.currentId()))
                baseline = SessionStats.snapshotLatest();
        }
    }
    private static volatile DashboardSession dashboardSession;
    static DashboardSession dashboardSession() { return dashboardSession; }

    static volatile long lastCatchTime;
    private static volatile long lastSpinTime;
    private static boolean skipping;
    private static int countedStep=-1;
    private static volatile boolean raidRestartPending;
    private static int raidsCompletedBeforeRestart;
    private static final java.util.Map<Integer,Integer> totals=new java.util.HashMap<>();

    private static int dashboardCount(){
        if(countedStep<0 || countedStep>=runPlan.size())return 0;
        switch(runPlan.get(countedStep).kind){
            case RAID:return raidsCompletedBeforeRestart + (raidRestartPending ? 0 : AutoRaid.dashboardCount());
            case ROCKET:return AutoRocket.dashboardCount();
            case MAX:return AutoMax.dashboardCount();
            case GYM:return AutoGym.dashboardCount();
            case ROUTE:return Control.dashboardRoutes();
            default:return 0;
        }
    }
    private static String age(long at){
        if(at==0)return "—";
        long seconds=Math.max(0,System.currentTimeMillis()-at)/1000;
        return seconds<60?seconds+"s ago":seconds/60+"m ago";
    }

    private static AutomationManagerPlan.Kind draining;
    private static final Map<Integer, ActivityState> outcomes = new HashMap<>();
    private static final Map<Integer, String> skipReasons = new HashMap<>();
    private static final Map<Integer, Long> activityTimes = new HashMap<>();
    private static final Map<Integer, Integer> activityAttempts = new HashMap<>();
    private static int timedActivity = -1;
    private static long activityStarted;
    private static volatile ActivityDashboard finishedDashboard;

    enum ActivityState { PENDING, RUNNING, PAUSED, COMPLETED, DEFERRED, SKIPPED, GAVE_UP, STOPPED }

    static boolean pauseRequested(){return pausedAt!=0 && active();}

    static synchronized void pauseForBackground() {
        if (!active()) return;
        checkpointWalk(true);
        if (prefs.autoResume()) {
            prefs.saveResumeSnapshot(prefs.presetActive(), cursor, planCycle);
            Control.saveSettings();
        }
        if (!pauseRequested()) {
            togglePause();
            pausedByBackground = true;
        }
        // The game can close native interactions on backgrounding. Keep their
        // completed counts before Control resets the controllers.
        if (countedStep == cursor && countedStep >= 0 && !skipping && draining == null
                && ownedController == AutomationManagerPlan.Kind.RAID && AutoRaid.running()) {
            raidsCompletedBeforeRestart = dashboardCount();
            raidRestartPending = true;
            lastResult = "Auto Raid paused while the game is in the background";
        } else if (countedStep >= 0 && !raidRestartPending) {
            totals.put(countedStep, totals.getOrDefault(countedStep, 0) + dashboardCount());
            countedStep = -1;
        }
        if (!skipping && !raidRestartPending && ((dailyOwner != null && EzDailies.running()) || (ownedController != null
                && ownedController != AutomationManagerPlan.Kind.SCANNER
                && ownedController != AutomationManagerPlan.Kind.SNIPER && controllerRunning(ownedController)))) {
            skipCurrent("Interrupted when the app was minimized");
        }
        if (routeStartDeadline != 0) Control.setManagedRouteDiscovery(false);
    }

    static boolean hasPausedWalk() {
        return pauseRequested() && managerStartedWalk && walkGeneration == Control.engine.routeGeneration();
    }

    static synchronized void togglePause(){
        if(!active())return;
        long now=android.os.SystemClock.elapsedRealtime();
        if(pausedAt==0){
            pausedAt=now;
            if (usingConsumables()) Control.activityBoosts.cancelRequest();
            Control.pauseRouteCommands(true);
            syncManagerVgp();
            return;
        }
        if (hasPausedWalk() && !Control.engine.enabled) return;
        pausedByBackground = false;
        long elapsed=now-pausedAt;
        if (multiAccountRestoreBackup != null) managedVisitStarted += elapsed;
        if (managedPlayDeadline != 0L) managedPlayDeadline += elapsed;
        if(activityDeadline!=0)activityDeadline+=elapsed;
        if(gymReadDeadline!=0)gymReadDeadline+=elapsed;
        if(consumableDeadline!=0 && requestedConsumable<0)consumableDeadline+=elapsed;
        if(routeStartDeadline!=0){
            routeStartDeadline+=elapsed;
            Control.setManagedRouteDiscovery(true);
        }
        if(nextMaintenanceCheck!=0)nextMaintenanceCheck+=elapsed;
        if(nextMaintenanceVisit!=0)nextMaintenanceVisit+=elapsed;
        if(awaitingPresetPoisDeadline!=0)awaitingPresetPoisDeadline+=elapsed;
        Control.pauseRouteCommands(false);
        cycleStarted+=elapsed;
        if(timedActivity>=0)activityStarted+=elapsed;
        pausedAt=0;
        syncManagerVgp();
    }

    /** Automatically resume a background-initiated pause once the location adapter is ready again. */
    static synchronized void resumeFromBackground() {
        if (!pausedByBackground || !pauseRequested()) return;
        if (hasPausedWalk() && !Control.engine.enabled) return;
        togglePause();
    }

    static boolean raidResumePending() { return raidRestartPending; }

    static synchronized boolean canSkip(){
        return active() && cursor>=0 && !pauseRequested() && !waitingAfterSniper && !skipping && draining==null;
    }

    static synchronized void skipActivity(){
        if(!canSkip())return;
        skipping=true;
        if (usingConsumables()) Control.activityBoosts.cancelRequest();
        prefs.waitingForActivity=true;
        syncManagerVgp();
        if(ownedController==AutomationManagerPlan.Kind.SNIPER || maintenanceWalk!=null){
            if(ownedController==AutomationManagerPlan.Kind.SNIPER)skipCurrent("interrupted by the user");
            activityDeadline=android.os.SystemClock.elapsedRealtime();
            return;
        }
        if (teamCheck != null) {
            teamCheck.release();
            teamCheck = null;
            pendingTeamStep = null;
        }
        draining=ownedController;
        clearRouteDiscovery();
        stopController();
        stopDailyForAdvance();
        cancelPendingPresetWalk();
        if(managerStartedWalk && Control.engine.routeGeneration()==walkGeneration)Control.stopManagedWalk();
        managerStartedWalk=false;
        managerWalkRoute=null;
        incenseBirdPaused=false;
        incenseBirdMapAt=0;
        activityDeadline=gymReadDeadline=0;
    }

    private static void stopDailyForAdvance() {
        if (dailyOwner == null) return;
        EzDailies.stopManaged(dailyOwner);
        if (GiftBatchSettings.running() && prefs.activity != null
                && (prefs.activity.dailyMask & EzDailies.Step.GIFTS.bit()) != 0) {
            draining = AutomationManagerPlan.Kind.GIFTS;
        }
    }

    private static void recordSkip(String reason){
        String clean=reason==null||reason.trim().isEmpty()?"unavailable":reason.trim();
        if(cursor>=0 && cursor<runPlan.size()){
            outcomes.put(cursor, ActivityState.SKIPPED);
            skipReasons.put(cursor,clean);
        }
        Control.event("automation-manager-skip",clean);
    }

    private static void skipCurrent(String reason){
        String title=cursor>=0 && cursor<runPlan.size()?runPlan.get(cursor).title():"Activity";
        String clean=reason==null||reason.trim().isEmpty()?"unavailable":reason.trim();
        String full=clean.startsWith(title)?clean:title+" · "+clean;
        lastResult=full;
        recordSkip(full);
    }

    private static long activityClock() {
        return pausedAt != 0 ? pausedAt : android.os.SystemClock.elapsedRealtime();
    }

    private static void finishActivityTiming() {
        if (timedActivity < 0) return;
        activityTimes.merge(timedActivity, activityClock() - activityStarted, Long::sum);
        timedActivity = -1;
    }

    static final class DashboardStep {
        final String title, reason;
        final ActivityState state;
        final int total, current, target, attempts;
        final long elapsedMs;

        DashboardStep(String title, ActivityState state, String reason, int total, int current,
                int target, int attempts, long elapsedMs) {
            this.title = title;
            this.state = state;
            this.reason = reason;
            this.total = total;
            this.current = current;
            this.target = target;
            this.attempts = attempts;
            this.elapsedMs = elapsedMs;
        }
    }

    static final class ActivityDashboard {
        final List<DashboardStep> steps;
        final int cycle, currentIndex, completed, pending, skipped, retries;
        final String estimate, nextBreak, result;

        ActivityDashboard(List<DashboardStep> steps, int cycle, int currentIndex, String estimate,
                String nextBreak, String result) {
            this.steps = Collections.unmodifiableList(steps);
            this.cycle = cycle;
            this.currentIndex = currentIndex;
            this.estimate = estimate;
            this.nextBreak = nextBreak;
            this.result = result;
            int completed = 0, pending = 0, skipped = 0, retries = 0;
            for (DashboardStep step : steps) {
                switch (step.state) {
                    case COMPLETED: completed++; break;
                    case PENDING:
                    case DEFERRED: pending++; break;
                    case SKIPPED:
                    case GAVE_UP: skipped++; break;
                    default: break;
                }
                retries += Math.max(0, step.attempts - 1);
            }
            this.completed = completed;
            this.pending = pending;
            this.skipped = skipped;
            this.retries = retries;
        }
    }

    static synchronized ActivityDashboard activityDashboard() {
        return prefs.hasPlan ? captureActivityDashboard(null) : finishedDashboard;
    }

    private static ActivityDashboard captureActivityDashboard(String result) {
        boolean finished = result != null;
        List<DashboardStep> rows = new ArrayList<>();
        long now = activityClock();
        String nextBreak = "—";
        int stepCount = dashboardCount();
        int nextCursor = runningRetry ? resumeAfterRetryCursor : cursor;
        List<Step> steps = runPlan;
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            ActivityState state = outcomes.getOrDefault(i, ActivityState.PENDING);
            if (i == timedActivity && state == ActivityState.PENDING) {
                state = finished ? ActivityState.STOPPED : pausedAt != 0 ? ActivityState.PAUSED : ActivityState.RUNNING;
            }
            int current = i == countedStep ? stepCount : 0;
            int total = totals.getOrDefault(i, 0) + current;
            int target = finished || i != countedStep ? 0 : step.count;
            if (!finished && i == timedActivity && managerStartedWalk && step.walk()) {
                MotionEngine.RouteProgress p = Control.engine.routeProgress();
                int routeSize = managerWalkRoute == null ? p.total : managerWalkRoute.length;
                if (routeSize > 0) {
                    current = restoredWalkArrivals + p.arrived;
                    target = routeSize;
                    total = 0;
                }
            }
            long elapsed = activityTimes.getOrDefault(i, 0L) + (i == timedActivity ? now - activityStarted : 0);
            String reason = skipReasons.getOrDefault(i, "");
            SetRun set = activitySets.get(i);
            if (state == ActivityState.PENDING && set != null && set.remaining == 0) {
                state = ActivityState.SKIPPED;
                reason = "Activity Set run count reached";
            }
            String prefix = step.title() + " · ";
            if (reason.startsWith(prefix)) reason = reason.substring(prefix.length());
            rows.add(new DashboardStep(step.title(), state, reason, total,
                current, target, activityAttempts.getOrDefault(i, 0), elapsed));
            if (!finished && i > nextCursor && (set == null || set.remaining > 0)
                    && step.kind == AutomationManagerPlan.Kind.BREAK && "—".equals(nextBreak))
                nextBreak = step.durationMinutes() + " min · activity " + (i + 1);
        }
        String estimate = previousCycleMs > 0 ? "~" + Math.max(1, previousCycleMs / 60_000) + " min" : "—";
        return new ActivityDashboard(rows, planCycle, finished ? -1 : cursor, estimate, nextBreak,
            finished ? result : "");
    }

    static String recentActivity() {
        return "Last catch " + age(lastCatchTime) + "\nLast spin " + age(lastSpinTime);
    }

    public static void read(Properties p) {
        finishedDashboard = null;
        lastResult = "";
        lastAutoResumeAttemptAt = 0;
        autoResumeArmed = false;
        prefs.read(p);
        autoTag.read(p);
        plan = AutomationManagerPlan.read(p);
    }

    public static void write(Properties p) {
        Properties saved = multiAccountRestoreBackup;
        if (saved != null) {
            if (p != null) p.putAll(saved);
            return;
        }
        prefs.write(p);
        autoTag.write(p);
        if (p != null) AutomationManagerPlan.write(p, plan);
    }

    static List<Step> activities() {
        List<Step> copy = new ArrayList<>(plan);
        if (copy.isEmpty() && prefs.autoWalkEnabled())
            copy.add(new Step("legacy-walk", 0, prefs.autoWalkPoiCount(), prefs.autoWalkLoop(), -1, -1, -1));
        return copy;
    }

    static synchronized void replaceActivities(List<Step> steps) {
        if (active()) return;
        prefs.setAutoWalkEnabled(false);
        plan = new ArrayList<>(steps);
        finishedDashboard = null;
        lastResult = "";
        Control.saveSettings();
    }

    private static void prepareRunPlan() {
        List<Step> steps = new ArrayList<>();
        activityRows.clear();
        activitySets.clear();
        for (int row = 0; row < plan.size(); row++) {
            Step step = plan.get(row);
            if (step.kind == AutomationManagerPlan.Kind.SET) {
                SetRun set = new SetRun(steps.size(), step);
                for (Step child : step.children) {
                    steps.add(child);
                    activityRows.add(row);
                    activitySets.add(set);
                }
            } else {
                steps.add(step);
                activityRows.add(row);
                activitySets.add(null);
            }
        }
        runPlan = steps;
    }

    static synchronized int currentActivity() {
        return cursor >= 0 && cursor < activityRows.size() ? activityRows.get(cursor) : -1;
    }

    private static int nextRunnable(int index) {
        while (index < runPlan.size()) {
            Step step = runPlan.get(index);
            SetRun set = activitySets.get(index);
            if (step.runOnce && completedOnce.contains(step.id)) {
                outcomes.putIfAbsent(index, ActivityState.COMPLETED);
                index++;
                continue;
            }
            if (set != null && index == set.start && set.once && completedOnce.contains(set.id)) {
                for (int i = set.start; i <= set.end; i++) outcomes.putIfAbsent(i, ActivityState.COMPLETED);
                index = set.end + 1;
                continue;
            }
            if (set == null || set.remaining > 0) break;
            index = set.end + 1;
        }
        return index;
    }

    static boolean isDeferredRetryBlocked(boolean atEndOfSet, boolean skippedNoMove, long elapsedSinceDeferMs, long minWaitMs) {
        if (atEndOfSet) return false;
        return skippedNoMove || elapsedSinceDeferMs < minWaitMs;
    }

    private static boolean retryReady() {
        if (pendingRetryIndex < 0 || pendingRetryIndex >= runPlan.size()) return false;
        if (cursor == deferredFromCursor) {
            // Finish a retry inside its set before moving to the next pass or activity.
            SetRun set = activitySets.get(cursor);
            return set != null && cursor == set.end;
        }
        SetRun set = cursor >= 0 && cursor < activitySets.size() ? activitySets.get(cursor) : null;
        boolean atEndOfSetOrCycle = (set != null && cursor == set.end)
            || nextRunnable(cursor + 1) >= runPlan.size();
        long elapsed = deferredAtElapsed > 0L ? activityClock() - deferredAtElapsed : DEFER_MIN_WAIT_MS;
        return !isDeferredRetryBlocked(atEndOfSetOrCycle, lastStepSkippedNoMove, elapsed, DEFER_MIN_WAIT_MS);
    }

    static boolean isSniperReturnPending() {
        return sniperFinishing || waitingAfterSniper;
    }

    /**
     * Pure-Java starter-account eligibility gate. Returns a {@code "<CODE>: <reason>"} string
     * when a step is positively known to be ineligible (so it fast-skips instead of burning
     * no-target timeouts), or {@code null} when eligible or when the signal is unknown.
     */
    static String starterSkipReason(Step step, int trainerLevel, String cachedTeam, int friendCount,
                                    int bagUsed, int bagMax, boolean canAutoCleanBag, boolean autoCleanTried,
                                    boolean gymCoinCapReached, boolean gymDefenderCapReached,
                                    boolean freePassOnlyExhausted, boolean partyUnhealthyNoRevives) {
        if (step == null) return null;
        if (step.kind == AutomationManagerPlan.Kind.GYM) {
            if (trainerLevel > 0 && trainerLevel < 5)
                return "TRAINER_LEVEL_TOO_LOW: Unlocks at level 5 (current: " + trainerLevel + ")";
            if ("UNSET".equals(cachedTeam))
                return "TEAM_UNSET: Choose a team before Gym battles";
            if (gymCoinCapReached)
                return "COIN_CAP: 50 PokéCoins earned or projected today";
            if (gymDefenderCapReached)
                return "DEFENDER_CAP: Five defenders already deployed";
            if (partyUnhealthyNoRevives)
                return "PARTY_UNHEALTHY: No healthy party or revives available";
        } else if (step.kind == AutomationManagerPlan.Kind.RAID) {
            if (trainerLevel > 0 && trainerLevel < 5)
                return "TRAINER_LEVEL_TOO_LOW: Unlocks at level 5 (current: " + trainerLevel + ")";
            if ("UNSET".equals(cachedTeam))
                return "TEAM_UNSET: Choose a team before Raids";
            if (freePassOnlyExhausted)
                return "FREE_PASS_USED: Daily Free Raid Pass already spent";
            if (partyUnhealthyNoRevives)
                return "PARTY_UNHEALTHY: No healthy party or revives available";
        } else if (step.kind == AutomationManagerPlan.Kind.ROCKET) {
            if (trainerLevel > 0 && trainerLevel < 8)
                return "TRAINER_LEVEL_TOO_LOW: Unlocks at level 8 (current: " + trainerLevel + ")";
            if (partyUnhealthyNoRevives)
                return "PARTY_UNHEALTHY: No healthy party or revives available";
        } else if (step.kind == AutomationManagerPlan.Kind.MAX) {
            if (trainerLevel > 0 && trainerLevel < 13)
                return "TRAINER_LEVEL_TOO_LOW: Unlocks at level 13 (current: " + trainerLevel + ")";
            if (partyUnhealthyNoRevives)
                return "PARTY_UNHEALTHY: No healthy party or revives available";
        } else if (step.kind == AutomationManagerPlan.Kind.GIFTS) {
            if (friendCount == 0)
                return "NO_FRIENDS: No friends confirmed on this account";
            boolean fullBagAllowed = step.catchM != 0;
            boolean bagFull = bagMax > 0 && bagUsed >= bagMax;
            if (!fullBagAllowed && bagFull && (!canAutoCleanBag || autoCleanTried))
                return "BAG_FULL: Item bag full (" + bagUsed + "/" + bagMax + ")";
        }
        return null;
    }

    private static boolean raidStepFreePassOnly(Step step) {
        AutoRaidPreferences settings = AutoRaid.preferences();
        java.util.Properties options = step.battleOptions();
        if (!options.isEmpty()) settings.read(options);
        return settings.freePass && !settings.premiumPass;
    }

    private static boolean partyUnhealthyWithoutRevives() {
        String heal = Control.healStatus();
        if (heal == null || heal.isEmpty()) return false;
        String lower = heal.toLowerCase(java.util.Locale.US);
        boolean healBlocked = lower.contains("no revive") || lower.contains("out of revive")
            || lower.contains("no potion") || lower.contains("heal or revive");
        if (!healBlocked) return false;
        String catalog = Control.itemCatalog();
        if (catalog == null || catalog.isEmpty()) return false;
        java.util.Map<Integer, Integer> counts = Control.itemCounts();
        int revives = counts.getOrDefault(SmartItems.ID_REVIVE, 0)
            + counts.getOrDefault(SmartItems.ID_MAX_REVIVE, 0);
        return revives <= 0;
    }

    private static String checkStarterGate(Step step) {
        int level = AccountProfiles.currentLevel();
        String team = TrainerTeam.cachedTeam(AccountProfiles.currentId());
        if ("UNSET".equals(team) && prefs.autoTeamMode() != TrainerTeam.Mode.SKIP) {
            team = "";
        }
        int friends = Friends.knownFriendCount();
        int bagUsed = Control.itemBagOccupiedCount();
        int bagMax = Control.itemBagMax();
        boolean bagFull = bagMax > 0 && bagUsed >= bagMax;
        SmartItems.Plan itemPlan = bagFull && Control.managingItems() ? Control.inventoryPlan(Control.inventory) : null;
        boolean canCleanBag = itemPlan != null && itemPlan.discardEstimate > 0;
        boolean cleanTried = bagCleanAttemptedSteps.contains(step.id);

        if (step.kind == AutomationManagerPlan.Kind.GIFTS && step.catchM == 0 && bagFull && canCleanBag && !cleanTried) {
            bagCleanAttemptedSteps.add(step.id);
            Control.event("automation-manager-autoclean", "Bag full (" + bagUsed + "/" + bagMax + "); allowing one Smart Items clean before skipping Gifts");
        }

        boolean coinCap = false;
        boolean defenderCap = false;
        if (step.kind == AutomationManagerPlan.Kind.GYM) {
            String block = AutoGym.goalBlock(gymSettings(step));
            if (block != null) {
                coinCap = block.contains("PokéCoins");
                defenderCap = block.contains("Five defenders");
            }
        }
        boolean freePassExhausted = step.kind == AutomationManagerPlan.Kind.RAID
            && freeRaidPassExhausted && raidStepFreePassOnly(step);
        boolean unhealthy = partyUnhealthyWithoutRevives();

        return starterSkipReason(step, level, team, friends, bagUsed, bagMax,
            canCleanBag, cleanTried, coinCap, defenderCap, freePassExhausted, unhealthy);
    }

    static synchronized String nextActivityTitle() {
        List<Step> steps = runPlan;
        if (retryReady())
            return steps.get(pendingRetryIndex).title() + " · retry";
        int current = runningRetry ? resumeAfterRetryCursor : cursor;
        if (current < 0 || current >= steps.size()) return "—";
        SetRun set = activitySets.get(current);
        if (set != null && current == set.end && set.remaining > 1) return steps.get(set.start).title();
        int next = nextRunnable(current + 1);
        if (next < steps.size()) return steps.get(next).title();
        int limit = prefs.planCycles();
        int first = nextRunnable(0);
        if (set != null && first == set.start) first = nextRunnable(set.end + 1);
        return first < steps.size() && (limit <= 0 || planCycle < limit)
            ? steps.get(first).title() + " · next cycle" : "End of plan";
    }

    static synchronized String liveAction() {
        if (!active()) return lastResult;
        Step step = prefs.activity;
        int targetCycles = prefs.planCycles();
        String prefix = step == null ? "" : "Cycle " + planCycle + "/" + (targetCycles <= 0 ? "∞" : targetCycles)
            + "  ·  " + (cursor + 1) + "/" + runPlan.size() + "  ·  ";
        if (step != null && cursor >= 0 && cursor < activitySets.size()) {
            SetRun set = activitySets.get(cursor);
            if (set != null) {
                prefix += "Activity Set " + (set.count - set.remaining + 1) + "/" + set.count + "  ·  ";
            }
        }
        return liveActivityDetail(prefix);
    }

    static synchronized String liveActivityDetail() {
        return liveActivityDetail("");
    }

    private static String liveActivityDetail(String prefix) {
        Step step = prefs.activity;
        if (maintenanceWalk != null) return prefix + "Defender maintenance · " + AutoGym.status();
        if (teamCheck != null) return prefix + teamCheck.message;
        if (gymReadDeadline != 0) return prefix + "Auto Gym · Waiting for Today data";
        if (waitingAfterSniper) return prefix + "Back at starting position · " + Cooldown.label();
        if (sniperFinishing) return prefix + "Finishing encounter · " + ShundoSniper.statusText();
        if (usingConsumables()) return prefix + "Use consumables · " + step.summary();
        if (activityDeadline != 0) {
            long seconds = (Math.max(0L, activityDeadline - (pausedAt!=0?pausedAt:android.os.SystemClock.elapsedRealtime())) + 999) / 1000;
            if (breaking()) return prefix + "Break · " + seconds + " s remaining";
            prefix += (seconds / 60) + "m " + (seconds % 60) + "s left · ";
        }
        if (traveling()) return prefix + "Traveling · "
            + (ownedController == AutomationManagerPlan.Kind.ROUTE ? Control.gameRoutesStatus() : EzDailies.status());
        if (step != null && !step.daily() && !step.walk()) return prefix + controllerStatus(step.kind);
        if (dailyOwner != null) return prefix + "EZ Button · " + EzDailies.status();
        if (awaitingPresetPois) return prefix + "Looking for nearby stops";
        if (managerStartedWalk) {
            MotionEngine.RouteProgress p = Control.engine.routeProgress();
            int routeSize = managerWalkRoute == null ? p.total : managerWalkRoute.length;
            String stops = routeSize > 0 ? " · Stop " + (restoredWalkArrivals + p.arrived) + "/" + routeSize : "";
            String spinNote = prioritizeCatchActive() ? " (bag full)" : "";
            int visits = restoredCatchOnlyVisits + p.catchOnlyVisits;
            return prefix + (pauseRequested() || effectiveWalkSpeedKmh() == 0 ? "Walk paused" : "Walking")
                + stops
                + " · " + walkSpunCount + "/" + spinTarget() + " spun"
                + (visits > 0 ? " · " + visits + (visits == 1 ? " visit credited" : " visits credited") : "") + spinNote
                + (step == null ? "" : " · Pass " + walkPasses + "/" + step.routeCycles)
                + " · " + effectiveWalkSpeedKmh() + " km/h";
        }
        if (cooldownPaused()) return "Catch and spin paused · cooldown";
        return Control.vgpEnabled() ? Control.vgpStatus() : "Autopilot off";
    }

    static synchronized String liveCycleLabel() {
        if (!active()) return "";
        Step step = prefs.activity;
        if (step == null) return "";
        int targetCycles = prefs.planCycles();
        String label = "Cycle " + planCycle + "/" + (targetCycles <= 0 ? "∞" : targetCycles)
            + " · " + (cursor + 1) + "/" + runPlan.size();
        if (cursor >= 0 && cursor < activitySets.size()) {
            SetRun set = activitySets.get(cursor);
            if (set != null) {
                label += " · Set " + (set.count - set.remaining + 1) + "/" + set.count;
            }
        }
        return label;
    }

    private static void endPlan(String result) {
        endedWithCleanupFailure = false;
        lastResult = result;
        setActive(false, false, result, false);
    }

    private static void endPlanForRecovery(String result) {
        endedWithCleanupFailure = true;
        lastResult = result;
        setActive(false, false, result, true);
    }

    static final String WALK_INTERRUPTED = "Walk interrupted";

    static synchronized void interruptWalkForTeleport() {
        if (active() && managerStartedWalk) {
            endPlanForResume(WALK_INTERRUPTED);
            // A user teleport is an explicit interruption; keep the checkpoint for Play,
            // but don't treat it like a transient runtime failure.
            autoResumeArmed = false;
        }
    }

    static void endPlanForResume(String result) {
        endedWithCleanupFailure = false;
        lastResult = result;
        setActive(false, false, result, true);
    }

    static synchronized String lastResult() { return lastResult; }
    static synchronized boolean endedWithCleanupFailure() { return endedWithCleanupFailure; }

    /**
     * Runs a frozen Automation Manager snapshot (used by Multi-Account) without overwriting the
     * target account's own saved AM settings or activities.
     */
    static synchronized boolean startManagedSnapshot(Properties snapshot, double[][] poiPoints, long playBudgetMs) {
        return startManagedSnapshot(snapshot, poiPoints, playBudgetMs, false);
    }

    static synchronized boolean startManagedSnapshot(Properties snapshot, double[][] poiPoints, long playBudgetMs,
                                                     boolean continuingVisit) {
        if (prefs.active() || snapshot == null) return false;
        Properties backup = new Properties();
        write(backup);
        multiAccountRestoreBackup = backup;
        endedWithCleanupFailure = false;
        deferredAtElapsed = 0L;
        lastStepSkippedNoMove = false;
        managedVisitStarted = android.os.SystemClock.elapsedRealtime();
        managedPlayDeadline = playBudgetMs > 0L ? managedVisitStarted + playBudgetMs : 0L;
        try {
            read(snapshot);
            prefs.clearResumeSnapshot();
            if (plan.isEmpty()) plan = activities();
            AutomationWalkCheckpoint saved = continuingVisit ? AutomationWalkCheckpoint.load(true) : null;
            if (saved != null) prefs.saveResumeSnapshot(true, saved.cursor, saved.cycle);
            else AutomationWalkCheckpoint.clear(true);
            setPresetEnabled(true, poiPoints);
            return prefs.active();
        } catch (RuntimeException failed) {
            if (prefs.active()) setActive(false);
            throw failed;
        } finally {
            if (!prefs.active()) restoreManagedSnapshot();
        }
    }

    private static void restoreManagedSnapshot() {
        managedPlayDeadline = 0L;
        Properties restore = multiAccountRestoreBackup;
        if (restore == null) return;
        String result = lastResult;
        ActivityDashboard dashboard = finishedDashboard;
        read(restore);
        lastResult = result;
        finishedDashboard = dashboard;
        multiAccountRestoreBackup = null;
    }

    // Negative means disabled. Zero means the current activity is the last one for this account.
    static synchronized long managedPlayRemainingMs() {
        return managedPlayDeadline == 0 ? -1L
            : Math.max(0L, managedPlayDeadline - activityClock());
    }

    static synchronized long managedVisitElapsedMs() {
        return multiAccountRestoreBackup == null ? 0L : Math.max(0L, activityClock() - managedVisitStarted);
    }

    static synchronized boolean hasManagedVisit() { return multiAccountRestoreBackup != null && active(); }

    private static String controllerStatus(AutomationManagerPlan.Kind kind) {
        switch (kind) {
            case ROCKET: return AutoRocket.status();
            case RAID: return AutoRaid.status();
            case MAX: return AutoMax.status();
            case GYM: return AutoGym.status();
            case ROUTE: return Control.gameRoutesStatus();
            case GIFTS: return GiftBatchSettings.status();
            case RESEARCH: return "Enable all Research options";
            case SCANNER: return ShinyScanner.status();
            case SNIPER: return ShundoSniper.statusText();
            default: return kind.title;
        }
    }

    private static boolean controllerRunning(AutomationManagerPlan.Kind kind) {
        switch (kind) {
            case ROCKET: return AutoRocket.running();
            case RAID: return AutoRaid.running();
            case MAX: return AutoMax.running();
            case GYM: return AutoGym.running();
            case ROUTE: return Control.gameRoutesRunning();
            case GIFTS: return GiftBatchSettings.running();
            case SCANNER: return ShinyScanner.managed();
            case SNIPER: return ShundoSniper.active();
            default: return false;
        }
    }

    private static String idleTargetReason(AutomationManagerPlan.Kind kind, String status) {
        if (status == null || status.isEmpty()) return null;
        switch (kind) {
            case RAID:
                if (status.startsWith("Scanning:")) {
                    if (status.contains("0 active raids, 0 eggs")) return "no-raid-empty";
                    if (status.contains("0 matching")) return "no-raid";
                }
                return null;
            case MAX:
                return status.startsWith("No Power Spots nearby")
                    || status.startsWith("No Max Battles ") ? "no-max" : null;
            case ROCKET:
                return status.startsWith("No Team GO Rocket stops nearby")
                    || status.startsWith("No reachable Rocket battles nearby") ? "no-rocket" : null;
            case GYM:
                return status.startsWith("No gym to fill or suitable battle found")
                    || status.startsWith("No gyms to battle or fill nearby") ? "no-gym" : null;
            default:
                return null;
        }
    }

    private static AutoGymPreferences gymSettings(Step step) {
        AutoGymPreferences settings = AutoGym.preferences();
        java.util.Properties options = step.battleOptions();
        if (!options.isEmpty()) settings.read(options);
        settings.maxGyms = step.count;
        return settings;
    }

    private static boolean ensureTeamForStep(Step step) {
        if (step.kind != AutomationManagerPlan.Kind.GYM && step.kind != AutomationManagerPlan.Kind.RAID) {
            return true;
        }
        String cached = TrainerTeam.cachedTeam(AccountProfiles.currentId());
        if ("RED".equals(cached) || "BLUE".equals(cached) || "YELLOW".equals(cached)) return true;
        TrainerTeam.Mode mode = prefs.autoTeamMode();
        if (mode == TrainerTeam.Mode.SKIP && "UNSET".equals(cached)) {
            skipCurrent("TEAM_UNSET: Skipped (no team)");
            return false;
        }
        if (!"UNSET".equals(cached) && !AccountSwitcher.ready()) return true;
        MultiAccount.Kind kind = step.kind == AutomationManagerPlan.Kind.GYM
            ? MultiAccount.Kind.GYM : MultiAccount.Kind.RAID;
        try {
            teamCheck = TrainerTeam.begin(kind, mode, null);
            pendingTeamStep = step;
            prefs.waitingForActivity = true;
            lastResult = "Checking team (" + mode.label + ")";
            return false;
        } catch (IllegalStateException unavailable) {
            skipCurrent(unavailable.getMessage());
            return false;
        }
    }

    private static void startGymWhenReady(Step step) {
        AutoGymPreferences settings = gymSettings(step);
        String block = AutoGym.goalBlock(settings);
        if (block != null) {
            skipCurrent(block);
            return;
        }
        if (!AutoGym.goalReady(settings)) {
            AutoGym.requestToday();
            gymReadDeadline = android.os.SystemClock.elapsedRealtime() + 30_000L;
            return;
        }
        startController(step);
        cycleMadeProgress = true;
    }

    private static AutoGymPreferences planMaintenance(List<Step> steps) {
        for (Step step : steps) {
            if (step.kind != AutomationManagerPlan.Kind.GYM) continue;
            AutoGymPreferences settings = gymSettings(step);
            if (!settings.maintainFiveDefenders) continue;
            settings.walk = true;
            settings.deploy = true;
            settings.feed = false;
            settings.maxGyms = 1;
            return settings;
        }
        return null;
    }

    private static void checkDefenderMaintenance(long now) {
        SetRun set = cursor < 0 ? null : activitySets.get(cursor);
        AutoGymPreferences maintenance = set == null || set.maintenance == null ? gymMaintenance : set.maintenance;
        if (maintenance == null || now < nextMaintenanceCheck || !Control.engine.walking
                || managedPlayRemainingMs() == 0L) return;
        nextMaintenanceCheck = now + 5000L;
        AutoGym.requestToday();
        if (now < nextMaintenanceVisit || Cooldown.remaining() > 0 || AutoGym.running()
                || AutoGym.goalBlock(maintenance) != null || !AutoGym.goalReady(maintenance)) return;
        if (activityDeadline != 0 && activityDeadline - now < 15_000L) return;

        checkpointWalk(true);
        synchronized (Control.engine) {
            MotionEngine.RouteSnapshot route = Control.engine.routeSnapshot();
            if (route == null || route.generation != walkGeneration || route.visited >= route.points.length) return;
            double distance = Control.engine.routeDistanceRemaining();
            MotionEngine.RouteProgress progress = Control.engine.routeProgress();
            if (!Control.engine.stopRoute(route.generation)) return;
            restoredWalkArrivals += progress.arrived;
            restoredCatchOnlyVisits += progress.catchOnlyVisits;
            maintenanceWalk = route;
            maintenanceDistance = distance;
        }
        managerStartedWalk = false;
        prefs.maintenanceActive = true;
        syncManagerVgp();
        // Leave time for the deployed roster to refresh before starting another visit.
        nextMaintenanceVisit = now + 60_000L;
        try {
            AutoGym.startMaintenance(maintenance);
        } catch (IllegalStateException | IllegalArgumentException unavailable) {
            resumeMaintenanceWalk();
        }
    }

    private static void resumeMaintenanceWalk() {
        MotionEngine.RouteSnapshot route = maintenanceWalk;
        maintenanceWalk = null;
        maintenanceStopping = false;
        prefs.maintenanceActive = false;
        if (Control.engine.walking || AutoGym.maintenanceInterrupted()) {
            endPlanForRecovery("Walk interrupted during defender maintenance");
            return;
        }
        try {
            prioritizeCatchHoldingSpin();
            Control.startAutoWalk(java.util.Arrays.copyOfRange(route.points, route.visited, route.points.length), false);
            walkGeneration = Control.engine.routeGeneration();
            if (Double.isFinite(maintenanceDistance)) Control.engine.limitRouteDistance(walkGeneration, maintenanceDistance);
            lastSpinSnapshot = null;
            managerStartedWalk = true;
            checkpointWalk(true);
            syncManagerVgp();
        } catch (IllegalArgumentException unavailable) {
            endPlan(unavailable.getMessage());
        }
    }

    private static void tickDefenderMaintenance(long now) {
        boolean expired = activityDeadline != 0 && now >= activityDeadline;
        if (AutoGym.running()) {
            if (expired && !maintenanceStopping) {
                AutoGym.stop();
                maintenanceStopping = true;
            }
            return;
        }
        if (AutoGym.maintenanceInterrupted()) {
            endPlanForRecovery("Walk interrupted during defender maintenance");
        } else if (expired) {
            maintenanceWalk = null;
            maintenanceStopping = false;
            managerWalkRoute = null;
            nextActivity(null);
        } else resumeMaintenanceWalk();
    }

    private static void startController(Step step) {
        if (controllerRunning(step.kind)) throw new IllegalStateException(step.title() + " is already running");
        java.util.Properties options = step.battleOptions();
        switch (step.kind) {
            case ROCKET: {
                AutoRocketPreferences settings = AutoRocket.preferences();
                if (!options.isEmpty()) settings.read(options);
                settings.maxBattles = step.count;
                AutoRocket.start(settings, false);
                break;
            }
            case RAID: {
                AutoRaidPreferences settings = AutoRaid.preferences();
                if (!options.isEmpty()) settings.read(options);
                settings.maxRaids = step.count - raidsCompletedBeforeRestart;
                activeRaidFreePassOnly = settings.freePass && !settings.premiumPass;
                AutoRaid.start(settings, false);
                break;
            }
            case MAX: {
                AutoMaxPreferences settings = AutoMax.preferences();
                if (!options.isEmpty()) settings.read(options);
                settings.maxBattles = step.count;
                AutoMax.start(settings, false);
                break;
            }
            case GYM: {
                AutoGymPreferences settings = gymSettings(step);
                if (allowMissingGymToday) {
                    allowMissingGymToday = false;
                    AutoGym.startWithoutToday(settings);
                } else AutoGym.start(settings, false);
                break;
            }
            case ROUTE: Control.startGameRoutes(step.count); break;
            case GIFTS: GiftBatchSettings.startManaged(step.catchM != 0, step.spinM != 0); break;
            case SCANNER: ShinyScanner.startManaged(); break;
            case SNIPER:
                if (Control.accountActivity() == null) throw new IllegalStateException("Game is not ready");
                if (step.returnAfterSniper) {
                    double lat = Control.currentLatitude(), lon = Control.currentLongitude();
                    if (!Control.locationKnown() || !CooldownState.valid(lat, lon))
                        throw new IllegalStateException("Shiny Sniper needs a starting location");
                    sniperOrigin = new double[]{lat, lon};
                }
                ShundoSniper.startManaged(Control.accountActivity());
                break;
            default: throw new IllegalArgumentException("Unsupported activity");
        }
        if (!controllerRunning(step.kind)) throw new IllegalStateException(controllerStatus(step.kind));
        ownedController = step.kind;
        switch(step.kind){
            case RAID: case ROCKET: case MAX: case GYM: case ROUTE: countedStep=cursor;break;
            default: countedStep=-1;
        }
    }

    private static volatile AutomationManagerPlan.Kind ownedController;
    private static long routeStartDeadline;

    private static void clearRouteDiscovery() {
        if (routeStartDeadline == 0) return;
        routeStartDeadline = 0;
        Control.setManagedRouteDiscovery(false);
    }

    private static void stopController() {
        if (ownedController == null) return;
        switch (ownedController) {
            case ROCKET: AutoRocket.stop(); break;
            case RAID: AutoRaid.stop(); break;
            case MAX: AutoMax.stop(); break;
            case GYM: AutoGym.stop(); break;
            case ROUTE: Control.stopGameRoutes(); break;
            case GIFTS: GiftBatchSettings.stop(); break;
            case SCANNER: ShinyScanner.stopManaged(); break;
            case SNIPER:
                ShundoSniper.setEnabled(Control.accountActivity(), false);
                break;
            default: break;
        }
        ownedController = null;
    }

    static boolean breaking() {
        Step step = prefs.activity;
        return step != null && step.kind == AutomationManagerPlan.Kind.BREAK;
    }

    static boolean waitingAfterSniper() { return waitingAfterSniper; }

    static synchronized void onSniperStoppedByUser() {
        if (active() && ownedController == AutomationManagerPlan.Kind.SNIPER) {
            skipping = true;
            skipCurrent("interrupted by the user");
        }
    }

    private static void finishSniperActivity() {
        if (!skipping) lastResult = ShundoSniper.statusText();
        activityDeadline = 0;
        sniperFinishing = false;
        waitingAfterSniper = sniperOrigin != null;
        stopController(); // Also cancels a pending standalone restart after a feed or map failure.
        if (sniperOrigin == null) {
            nextActivity(null);
            return;
        }

        double lat = Control.currentLatitude(), lon = Control.currentLongitude();
        double startLat = sniperOrigin[0], startLon = sniperOrigin[1];
        sniperOrigin = null;
        if (!Control.canEnable()) {
            endPlanForRecovery("Shiny Sniper could not return · location is unavailable");
            return;
        }
        Control.event("automation-manager-sniper-return", String.format(java.util.Locale.US,
            "Finish %.6f, %.6f · start %.6f, %.6f", lat, lon, startLat, startLon));
        if (lat != startLat || lon != startLon) {
            Control.teleport(startLat, startLon);
            Control.clearMapPoiSnapshot();
        }
        // Wait at the returned location before starting the next activity or its time limit.
    }

    private static int advanceActivity() {
        int next = cursor + 1;
        if (cursor >= 0 && cursor < runPlan.size()) {
            Step step = runPlan.get(cursor);
            if (step.runOnce) completedOnce.add(step.id);
        }
        if (cursor >= 0 && cursor < activitySets.size()) {
            SetRun set = activitySets.get(cursor);
            if (set != null && cursor == set.end) {
                if (--set.remaining > 0) {
                    for (int i = set.start; i <= set.end; i++) {
                        outcomes.remove(i);
                        skipReasons.remove(i);
                        activityTimes.remove(i);
                        activityAttempts.remove(i);
                        retriedSteps.remove(i);
                        if (completedOnce.contains(runPlan.get(i).id))
                            outcomes.put(i, ActivityState.COMPLETED);
                    }
                    next = set.start;
                } else if (set.once) {
                    completedOnce.add(set.id);
                }
            }
        }
        return cursor = nextRunnable(next);
    }

    static boolean usingConsumables() {
        Step step = prefs.activity;
        return step != null && step.kind == AutomationManagerPlan.Kind.CONSUMABLES;
    }

    private static void tickConsumables() {
        long now = android.os.SystemClock.elapsedRealtime();
        AodBoosts boosts = Control.activityBoosts;
        while (remainingConsumables != 0) {
            // Prioritize the once-a-day item when both incense types are selected.
            int item = (remainingConsumables & (1 << AodBoosts.DAILY_INCENSE)) != 0
                ? AodBoosts.DAILY_INCENSE : Integer.numberOfTrailingZeros(remainingConsumables);
            AodBoosts.Availability availability = boosts.availability(item, now);
            String issue;
            if (requestedConsumable == item) {
                if (boosts.remainingMs(item, now) != 0) {
                    cycleMadeProgress = true;
                    issue = null;
                } else if (now < consumableDeadline) {
                    return;
                } else {
                    boosts.cancelRequest();
                    issue = "start unconfirmed";
                }
            } else if (availability == AodBoosts.Availability.READY && boosts.request(item, now)) {
                requestedConsumable = item;
                consumableDeadline = now + CONSUMABLE_CONFIRM_SECONDS * 1000L;
                return;
            } else if (availability == AodBoosts.Availability.ACTIVE) {
                issue = "already active";
            } else if (availability == AodBoosts.Availability.EMPTY) {
                issue = "unavailable";
            } else if (availability == AodBoosts.Availability.OTHER_INCENSE) {
                issue = "another incense is active";
            } else if (now < consumableDeadline) {
                return;
            } else {
                issue = "inventory or map unavailable";
            }
            if (issue != null) consumableIssues.add(AodBoosts.NAMES[item] + " (" + issue + ")");
            remainingConsumables &= ~(1 << item);
            requestedConsumable = -1;
            consumableDeadline = now + CONSUMABLE_READY_SECONDS * 1000L;
        }
        if (!consumableIssues.isEmpty()) {
            String details = String.join(" · ", consumableIssues);
            if (consumableIssues.size() == Integer.bitCount(prefs.activity.consumables)) {
                skipCurrent(details);
            } else {
                outcomes.put(cursor, ActivityState.COMPLETED);
                skipReasons.put(cursor, details);
            }
        }
        nextActivity(null);
    }

    static final long NATIVE_STALL_STOP_MS = 20_000L;

    static String nativeRuntimeFreezeReason(String state, long pulseAgeMs) {
        if ("faulted".equals(state)) return "Game native runtime faulted; restart the game";
        if ("no-pulse-progress".equals(state) && pulseAgeMs >= NATIVE_STALL_STOP_MS)
            return "Game stopped responding (Unity thread frozen " + (pulseAgeMs / 1000L) + "s); restart the game";
        return null;
    }

    private static void nextActivity(double[][] points) {
        // A controller can stop before its screen closes. Do not start another activity on that screen.
        if (countedStep >= 0) {
            AutomationManagerPlan.Kind kind = runPlan.get(countedStep).kind;
            if ((kind == AutomationManagerPlan.Kind.GYM && AutoGym.cleanupFailed())
                    || (kind == AutomationManagerPlan.Kind.RAID && AutoRaid.cleanupFailed())
                    || (kind == AutomationManagerPlan.Kind.MAX && AutoMax.cleanupFailed())) {
                skipCurrent(controllerStatus(kind));
                endPlanForRecovery("Plan stopped · " + lastResult);
                return;
            }
        }
        String freeze = nativeRuntimeFreezeReason(Control.nativeHealthState(), Control.nativePulseAgeMs());
        if (freeze != null) {
            endPlanForRecovery("Plan stopped · " + freeze);
            return;
        }
        resumedPassFinished = false;
        if (walkToResume == null && managedPlayDeadline == 0) {
            AutomationWalkCheckpoint.clear(multiAccountRestoreBackup != null);
        }
        long completedStepElapsed = timedActivity >= 0 ? Math.max(0L, activityClock() - activityStarted) : 0L;
        boolean prevWasDeferred = cursor >= 0 && cursor < runPlan.size() && outcomes.get(cursor) == ActivityState.DEFERRED;
        finishActivityTiming();
        if(countedStep>=0){
            totals.put(countedStep,totals.getOrDefault(countedStep,0)+dashboardCount());
            countedStep=-1;
        }
        raidRestartPending = false;
        raidsCompletedBeforeRestart = 0;
        if(cursor>=0 && cursor<runPlan.size() && !outcomes.containsKey(cursor)){
            if(skipping)recordSkip(runPlan.get(cursor).title()+" · manual");
            else{
                outcomes.put(cursor, ActivityState.COMPLETED);
                skipReasons.remove(cursor);
            }
        }
        if (!prevWasDeferred && cursor >= 0 && cursor < runPlan.size()) {
            boolean wasSkipped = skipping || outcomes.get(cursor) == ActivityState.SKIPPED;
            lastStepSkippedNoMove = wasSkipped && completedStepElapsed < DEFER_MIN_WAIT_MS;
        }
        if(runningRetry){
            runningRetry=false;
            cursor=resumeAfterRetryCursor;
            resumeAfterRetryCursor=-1;
        }
        skipping=false;
        draining=null;
        if (usingConsumables()) Control.activityBoosts.cancelRequest();
        consumableDeadline = 0;
        idleTargetSince = 0;
        raidEmptySince = 0;
        activityDeadline = 0;
        gymReadDeadline = 0;
        prefs.dailyRouteActive = false;
        prefs.dailyIncenseActive = false;
        prefs.waitingForActivity = true;
        dailyOwner = null;
        managerStartedWalk = false;
        autoWalkNote = "";
        while (true) {
            while (true) {
                // A rejected start can advance again within this same call.
                finishActivityTiming();
                boolean restoringWalk = walkToResume != null && walkToResume.pass > 0
                    && walkToResume.cursor == cursor + 1 && walkToResume.cycle == planCycle;
                if (managedPlayRemainingMs() == 0L && !restoringWalk) {
                    endPlan(PLAY_TIME_COMPLETE);
                    return;
                }
                if (beginnerLevelReached(AccountProfiles.currentLevel(), prefs.beginnerLevelCutoff())) {
                    endPlan(BEGINNER_LEVEL_COMPLETE);
                    return;
                }
                if (!runningRetry && retryReady()) {
                    resumeAfterRetryCursor = cursor;
                    cursor = pendingRetryIndex;
                    pendingRetryIndex = -1;
                    deferredFromCursor = -1;
                    deferredAtElapsed = 0L;
                    lastStepSkippedNoMove = false;
                    retriedSteps.add(cursor);
                    runningRetry = true;
                    outcomes.remove(cursor);
                    skipReasons.remove(cursor);
                } else if (advanceActivity() >= runPlan.size()) {
                    break;
                }
                Step step = runPlan.get(cursor);
                String starterSkip = checkStarterGate(step);
                if (starterSkip != null) {
                    activityDeadline = 0;
                    skipCurrent(starterSkip);
                    if (runningRetry) {
                        outcomes.put(cursor, ActivityState.GAVE_UP);
                        runningRetry = false;
                        cursor = resumeAfterRetryCursor;
                        resumeAfterRetryCursor = -1;
                    }
                    continue;
                }
                timedActivity=cursor;
                activityStarted=activityClock();
                activityAttempts.put(cursor,activityAttempts.getOrDefault(cursor,0)+1);
                prefs.activity = step;
                if (cursor >= 0) {
                    prefs.saveResumeSnapshot(prefs.presetActive(), cursor, planCycle);
                    Control.saveSettings();
                    if (managedPlayDeadline != 0 && !matchesWalkCheckpoint(walkToResume, step)) {
                        AutomationWalkCheckpoint.saveActivity(step, cursor, planCycle);
                    }
                }
                prefs.dailyRouteActive = false;
                prefs.dailyIncenseActive = false;
                prefs.waitingForActivity = step.kind == AutomationManagerPlan.Kind.ROUTE
                    || step.kind == AutomationManagerPlan.Kind.GYM;
                syncManagerVgp();
                applyCurrentWalkSpeed();
                int minutes = step.durationMinutes();
                if (minutes > 0) activityDeadline = android.os.SystemClock.elapsedRealtime() + minutes * 60_000L;
                if (step.daily()) {
                    int pending = EzDailies.pending(step.dailyMask);
                    if (pending == 0) {
                        activityDeadline = 0;
                        skipCurrent("Already done today");
                        continue;
                    }
                    dailyOwner = new Object();
                    try {
                        EzDailies.startManaged(pending, dailyOwner);
                        cycleMadeProgress = true;
                    } catch (IllegalStateException | IllegalArgumentException refused) {
                        dailyOwner = null;
                        activityDeadline = 0;
                        skipCurrent(refused.getMessage());
                        continue;
                    }
                } else if (step.kind == AutomationManagerPlan.Kind.CONSUMABLES) {
                    remainingConsumables = step.consumables;
                    requestedConsumable = -1;
                    consumableDeadline = android.os.SystemClock.elapsedRealtime() + CONSUMABLE_READY_SECONDS * 1000L;
                    consumableIssues.clear();
                } else if (step.kind == AutomationManagerPlan.Kind.RESEARCH) {
                    int ticked = ResearchSettings.enableAllAndSave();
                    cycleMadeProgress = true;
                    String detail = "Enabled all Research options (" + ticked
                        + (ticked == 1 ? " task ticked)" : " tasks ticked)");
                    lastResult = detail;
                    Control.event("automation-manager-research", detail);
                    finishActivityTiming();
                    outcomes.put(cursor, ActivityState.COMPLETED);
                    skipReasons.remove(cursor);
                    activityDeadline = 0;
                    if (runningRetry) {
                        runningRetry = false;
                        cursor = resumeAfterRetryCursor;
                        resumeAfterRetryCursor = -1;
                    }
                    continue;
                } else if (step.kind == AutomationManagerPlan.Kind.BREAK) {
                    if (Control.engine.walking) {
                        activityDeadline = 0;
                        skipCurrent("walking already active");
                        continue;
                    }
                    cycleMadeProgress = true;
                } else if (step.kind == AutomationManagerPlan.Kind.ROUTE) {
                    if (Control.gameRoutesRunning()) {
                        activityDeadline = 0;
                        skipCurrent("Route Map is already running");
                        continue;
                    }
                    routeStartDeadline = android.os.SystemClock.elapsedRealtime() + 15_000L;
                    Control.setManagedRouteDiscovery(true);
                } else if (step.kind == AutomationManagerPlan.Kind.GYM) {
                    if (!ensureTeamForStep(step)) {
                        if (teamCheck != null) {
                            cycleYielded = true;
                            syncManagerVgp();
                            return;
                        }
                        if (runningRetry) { outcomes.put(cursor, ActivityState.GAVE_UP); runningRetry = false; cursor = resumeAfterRetryCursor; resumeAfterRetryCursor = -1; }
                        continue;
                    }
                    try {
                        startGymWhenReady(step);
                        prefs.waitingForActivity = gymReadDeadline != 0;
                        if (ownedController == null && gymReadDeadline == 0) {
                            if (runningRetry) { outcomes.put(cursor, ActivityState.GAVE_UP); runningRetry = false; cursor = resumeAfterRetryCursor; resumeAfterRetryCursor = -1; }
                            continue;
                        }
                    } catch (IllegalStateException | IllegalArgumentException refused) {
                        activityDeadline = 0;
                        gymReadDeadline = 0;
                        prefs.waitingForActivity = false;
                        skipCurrent(runningRetry ? "retried, " + refused.getMessage() + " · gave up for this cycle" : refused.getMessage());
                        if (runningRetry) { outcomes.put(cursor, ActivityState.GAVE_UP); runningRetry = false; cursor = resumeAfterRetryCursor; resumeAfterRetryCursor = -1; }
                        continue;
                    }
                } else if (!step.walk()) {
                    if (step.kind == AutomationManagerPlan.Kind.RAID && !ensureTeamForStep(step)) {
                        if (teamCheck != null) {
                            cycleYielded = true;
                            syncManagerVgp();
                            return;
                        }
                        if (runningRetry) { outcomes.put(cursor, ActivityState.GAVE_UP); runningRetry = false; cursor = resumeAfterRetryCursor; resumeAfterRetryCursor = -1; }
                        continue;
                    }
                    try {
                        startController(step);
                        cycleMadeProgress = true;
                    } catch (IllegalStateException | IllegalArgumentException refused) {
                        activityDeadline = 0;
                        skipCurrent(runningRetry ? "retried, " + refused.getMessage() + " · gave up for this cycle" : refused.getMessage());
                        if (runningRetry) { outcomes.put(cursor, ActivityState.GAVE_UP); runningRetry = false; cursor = resumeAfterRetryCursor; resumeAfterRetryCursor = -1; }
                        continue;
                    }
                } else {
                    cycleMadeProgress = true;
                    if (!restoreWalkPass(step)) {
                        awaitingPresetPois = true;
                        awaitingPresetPoisDeadline = android.os.SystemClock.elapsedRealtime() + AWAITING_POIS_TIMEOUT_MS;
                        autoWalkNote = "Waiting for nearby POIs…";
                        onPresetPois(points);
                    }
                }
                cycleYielded = true;
                syncManagerVgp();
                return;
            }
            int targetCycles = prefs.planCycles();
            if (!cycleMadeProgress) {
                endPlan("All activities skipped · nothing pending");
                return;
            }
            if (!cycleYielded && targetCycles <= 0) {
                endPlan("Plan complete · " + planCycle + (planCycle == 1 ? " cycle" : " cycles") + " (instant activities only)");
                return;
            }
            if (nextRunnable(0) < runPlan.size() && (targetCycles <= 0 || planCycle < targetCycles)) {
                long now=android.os.SystemClock.elapsedRealtime();
                previousCycleMs=now-cycleStarted;
                cycleStarted=now;
                outcomes.clear();
                skipReasons.clear();
                activityTimes.clear();
                activityAttempts.clear();
                pendingRetryIndex = -1;
                deferredFromCursor = -1;
                resumeAfterRetryCursor = -1;
                runningRetry = false;
                retriedSteps.clear();
                bagCleanAttemptedSteps.clear();
                idleTargetSince = 0;
                raidEmptySince = 0;
                planCycle++;
                cursor = -1;
                cycleMadeProgress = false;
                cycleYielded = false;
                continue;
            }
            endPlan("Plan complete · " + planCycle + (planCycle == 1 ? " cycle" : " cycles"));
            return;
        }
    }

    // Driven by the movement loop even with the dashboard closed.
    static synchronized void tickPlan(boolean manual) {
        if (cursor < 0 || !active()) return;
        if (manual) {
            endPlan("Stopped · manual movement");
            return;
        }
        prefs.maintenanceActive = maintenanceWalk != null;
        prefs.waitingForActivity = waitingAfterSniper || gymReadDeadline != 0 || routeStartDeadline != 0
            || teamCheck != null || skipping || draining != null || raidRestartPending;
        if (managerStartedWalk && maintenanceWalk == null && !skipping && draining == null
                && Control.engine.routeGeneration() != walkGeneration) {
            endPlanForResume(WALK_INTERRUPTED);
            return;
        }
        if (pauseRequested()) {
            syncManagerVgp();
            return;
        }
        checkpointWalk(false);
        String freeze = nativeRuntimeFreezeReason(Control.nativeHealthState(), Control.nativePulseAgeMs());
        if (freeze != null) {
            endPlanForRecovery("Plan stopped · " + freeze);
            return;
        }
        if (incenseBirdPending()) {
            syncManagerVgp();
            return;
        } else if (teamCheck != null) {
            teamCheck.poll();
            if (teamCheck.state == TrainerTeam.State.CHECK
                    || teamCheck.state == TrainerTeam.State.CHOOSE
                    || teamCheck.state == TrainerTeam.State.JOIN) {
                lastResult = teamCheck.message;
                syncManagerVgp();
                return;
            }
            TrainerTeam done = teamCheck;
            Step step = pendingTeamStep;
            teamCheck = null;
            pendingTeamStep = null;
            done.release();
            if (done.state == TrainerTeam.State.READY && step != null) {
                try {
                    if (step.kind == AutomationManagerPlan.Kind.GYM) startGymWhenReady(step);
                    else { startController(step); cycleMadeProgress = true; }
                    prefs.waitingForActivity = gymReadDeadline != 0;
                    if (ownedController == null && gymReadDeadline == 0) nextActivity(null);
                } catch (IllegalStateException | IllegalArgumentException refused) {
                    activityDeadline = 0;
                    gymReadDeadline = 0;
                    prefs.waitingForActivity = false;
                    skipCurrent(refused.getMessage());
                    nextActivity(null);
                }
            } else {
                activityDeadline = 0;
                gymReadDeadline = 0;
                prefs.waitingForActivity = false;
                skipCurrent(done.message);
                nextActivity(null);
            }
        } else if ((skipping || draining != null) && maintenanceWalk==null && ownedController==null && !waitingAfterSniper) {
            if(draining!=null && controllerRunning(draining))return;
            if(dailyOwner!=null && EzDailies.running())return;
            draining=null;
            nextActivity(null);
        } else if (usingConsumables()) {
            tickConsumables();
        } else if (maintenanceWalk != null) {
            tickDefenderMaintenance(android.os.SystemClock.elapsedRealtime());
        } else if (waitingAfterSniper) {
            if (Control.canEnable() && Cooldown.remaining() <= 0) {
                waitingAfterSniper = false;
                nextActivity(null);
            }
        } else if (activityDeadline != 0 && android.os.SystemClock.elapsedRealtime() >= activityDeadline
                && !(dailyIncenseHoldActive() && (managerStartedWalk || ownedController == AutomationManagerPlan.Kind.ROUTE))) {
            if (ownedController == AutomationManagerPlan.Kind.SNIPER) {
                sniperFinishing = ShundoSniper.finishManagedEncounter();
                if (!sniperFinishing) finishSniperActivity();
                return;
            }
            clearRouteDiscovery();
            draining = ownedController;
            stopController();
            stopDailyForAdvance();
            cancelPendingPresetWalk();
            if (managerStartedWalk && walkGeneration == Control.engine.routeGeneration()) Control.stopManagedWalk();
            managerStartedWalk = false;
            managerWalkRoute = null;
            walkSpunCount = 0;
            walkPasses = 0;
            activityDeadline = 0;
            if ((draining != null && controllerRunning(draining)) || (dailyOwner != null && EzDailies.running())) {
                prefs.waitingForActivity = true;
                syncManagerVgp();
                return;
            }
            draining = null;
            nextActivity(null);
        } else if (gymReadDeadline != 0) {
            AutoGymPreferences settings = gymSettings(prefs.activity);
            String block = AutoGym.goalBlock(settings);
            if (block != null) {
                gymReadDeadline = 0;
                skipCurrent(block);
                nextActivity(null);
            } else if (AutoGym.goalReady(settings) || android.os.SystemClock.elapsedRealtime() >= gymReadDeadline) {
                boolean missingToday = !AutoGym.goalReady(settings);
                gymReadDeadline = 0;
                if (missingToday && settings.skipAtCoinCap) {
                    skipCurrent("Could not verify today's PokéCoin cap");
                    nextActivity(null);
                } else {
                    try {
                        allowMissingGymToday = missingToday;
                        startController(prefs.activity);
                        cycleMadeProgress = true;
                        if (missingToday) lastResult = "Auto Gym started · Today data unavailable (proceeding without defender check)";
                    } catch (IllegalStateException | IllegalArgumentException refused) {
                        allowMissingGymToday = false;
                        skipCurrent(refused.getMessage());
                        nextActivity(null);
                    }
                }
            } else AutoGym.requestToday();
        } else if (routeStartDeadline != 0) {
            if (Control.gameRoutesReady() && Control.gameRoutesHaveFreshSnapshot()) {
                clearRouteDiscovery();
                try {
                    startController(prefs.activity);
                    cycleMadeProgress = true;
                } catch (IllegalStateException | IllegalArgumentException refused) {
                    skipCurrent(refused.getMessage());
                    nextActivity(null);
                }
            } else if (android.os.SystemClock.elapsedRealtime() >= routeStartDeadline) {
                clearRouteDiscovery();
                skipCurrent(!Control.gameRoutesReady() ? "Route service not ready yet" : "no fresh route list");
                nextActivity(null);
            } else {
                Control.retryManagedRouteDiscovery();
            }
        } else if (raidRestartPending && !skipping && draining == null) {
            if (raidsCompletedBeforeRestart >= prefs.activity.count) {
                nextActivity(null);
            } else if (Control.settledMapControls() && !AutoRaid.running()) {
                try {
                    startController(prefs.activity);
                    raidRestartPending = false;
                    idleTargetSince = 0;
                    raidEmptySince = 0;
                    lastResult = "Auto Raid resumed";
                } catch (IllegalStateException | IllegalArgumentException refused) {
                    skipCurrent(refused.getMessage());
                    nextActivity(null);
                }
            } else lastResult = "Waiting for the map to resume Auto Raid";
        } else if (ownedController != null) {
            if (!controllerRunning(ownedController)) {
                idleTargetSince = 0;
                raidEmptySince = 0;
                lastResult = controllerStatus(ownedController);
                if (ownedController == AutomationManagerPlan.Kind.RAID && activeRaidFreePassOnly
                        && lastResult != null && lastResult.contains("Out of allowed raid passes")) {
                    freeRaidPassExhausted = true;
                }
                if (ownedController == AutomationManagerPlan.Kind.SNIPER) finishSniperActivity();
                else if (ownedController == AutomationManagerPlan.Kind.ROUTE && dailyIncenseHoldActive() && prefs.activity != null) {
                    ownedController = null;
                    if (Control.gameRoutesReady() && Control.gameRoutesHaveFreshSnapshot()) {
                        try {
                            Control.continueGameRoutes(prefs.activity.count);
                            if (Control.gameRoutesRunning()) {
                                ownedController = AutomationManagerPlan.Kind.ROUTE;
                                cycleMadeProgress = true;
                                lastResult = "Starting new route until Daily Adventure Incense ends";
                            } else {
                                // No other unvisited route nearby: leave Route Map completed and move on.
                                lastResult = Control.gameRoutesStatus();
                                nextActivity(null);
                            }
                        } catch (IllegalStateException | IllegalArgumentException refused) {
                            lastResult = refused.getMessage();
                            nextActivity(null);
                        }
                    } else {
                        routeStartDeadline = android.os.SystemClock.elapsedRealtime() + 15_000L;
                        Control.setManagedRouteDiscovery(true);
                        lastResult = "Waiting for routes to continue Daily Adventure Incense";
                    }
                } else {
                    if (ownedController == AutomationManagerPlan.Kind.GYM && AutoGym.endedInError()) {
                        skipCurrent(lastResult);
                    }
                    ownedController = null;
                    nextActivity(null);
                }
            } else {
                String status = controllerStatus(ownedController);
                String idleReason = idleTargetReason(ownedController, status);
                if (idleReason == null) {
                    // Enemy gyms can be scouted again before the manager's no-target wait expires.
                    // Keep that wait until scouting finds work or the controller changes state.
                    if (ownedController != AutomationManagerPlan.Kind.GYM || status == null
                        || !status.startsWith("Checking enemy gym defenders")) idleTargetSince = 0;
                    raidEmptySince = 0;
                } else {
                    long now = android.os.SystemClock.elapsedRealtime();
                    if (idleTargetSince == 0) idleTargetSince = now;
                    boolean emptyRaid = "no-raid-empty".equals(idleReason);
                    boolean timedOut;
                    if (emptyRaid) {
                        if (raidEmptySince == 0) raidEmptySince = now;
                        timedOut = now - raidEmptySince >= RAID_EMPTY_WAIT_MS;
                    } else {
                        raidEmptySince = 0;
                        long limit = runningRetry ? TARGET_RETRY_WAIT_MS : TARGET_FIRST_WAIT_MS;
                        timedOut = now - idleTargetSince >= limit;
                    }
                    if (timedOut) {
                        idleTargetSince = 0;
                        raidEmptySince = 0;
                        String label = emptyRaid ? "no active raids or eggs nearby" : "no targets found";
                        draining = ownedController;
                        stopController();
                        ownedController = null;
                        finishActivityTiming();
                        if (!runningRetry && cursor >= 0 && cursor < runPlan.size() && !retriedSteps.contains(cursor)) {
                            String msg = runPlan.get(cursor).title() + " · " + label + " · retry after the next activity";
                            lastResult = msg;
                            recordSkip(msg);
                            outcomes.put(cursor, ActivityState.DEFERRED);
                            pendingRetryIndex = cursor;
                            deferredFromCursor = cursor;
                            deferredAtElapsed = activityClock();
                        } else {
                            skipCurrent("retried, " + label + " · gave up for this cycle");
                            if (cursor >= 0 && cursor < runPlan.size()) outcomes.put(cursor, ActivityState.GAVE_UP);
                        }
                        if (draining != null && controllerRunning(draining)) {
                            prefs.waitingForActivity = true;
                            syncManagerVgp();
                            return;
                        }
                        draining = null;
                        nextActivity(null);
                    }
                }
            }
        } else if (dailyOwner != null) {
            boolean route = EzDailies.routeRunning();
            boolean incense = OneShotAutomation.incenseRunning();
            if (prefs.dailyRouteActive != route || prefs.dailyIncenseActive != incense) {
                prefs.dailyRouteActive = route;
                prefs.dailyIncenseActive = incense;
                applyCurrentWalkSpeed();
            }
            int state = EzDailies.managedState(dailyOwner);
            if (state < 0) {
                if (outcomes.get(cursor) != ActivityState.SKIPPED) skipCurrent(EzDailies.managedFailureSummary());
                nextActivity(null);
            } else if (state > 0) nextActivity(null);
        } else if (awaitingPresetPois && awaitingPresetPoisDeadline != 0
                && android.os.SystemClock.elapsedRealtime() >= awaitingPresetPoisDeadline) {
            cancelPendingPresetWalk();
            skipCurrent("no nearby stops loaded");
            nextActivity(null);
        } else if (resumedPassFinished) {
            resumedPassFinished = false;
            finishWalkPass();
        } else if (managerStartedWalk) {
            if (walkSpunCount + restoredCatchOnlyVisits + Control.engine.routeProgress().catchOnlyVisits >= spinTarget()
                    || Control.engine.routeDistanceLimitReached()) {
                Control.stopManagedWalk();
                finishWalkPass();
            } else if (!Control.engine.walking) {
                finishWalkPass();
            } else checkDefenderMaintenance(android.os.SystemClock.elapsedRealtime());
        }
        prefs.maintenanceActive = maintenanceWalk != null;
        prefs.waitingForActivity = waitingAfterSniper || gymReadDeadline != 0 || routeStartDeadline != 0 || teamCheck != null || skipping || draining != null;
        syncManagerVgp();
    }

    private static void finishWalkPass() {
        Step step = prefs.activity;
        int target = step == null ? (prefs.autoWalkLoop() ? 100 : 1) : step.routeCycles;
        boolean extendingForIncense = walkPasses >= target && dailyIncenseHoldActive();
        if ((walkPasses < target || extendingForIncense) && managerWalkRoute != null) {
            try {
                startWalkPass(managerWalkRoute, step == null ? 0 : step.walkDistanceM);
                managerStartedWalk = true;
                checkpointWalk(true);
                if (extendingForIncense) lastResult = "Continuing Auto-walk until Daily Adventure Incense ends";
                return;
            } catch (IllegalArgumentException refused) {
                managerWalkRoute = null;
                walkSpunCount = 0;
                walkPasses = 0;
                skipCurrent(refused.getMessage());
                nextActivity(null);
                return;
            }
        }
        managerWalkRoute = null;
        walkSpunCount = 0;
        walkPasses = 0;
        nextActivity(null);
    }

    static boolean dailyIncenseContinueWalk() { return prefs.dailyIncenseContinueWalk(); }
    static void setDailyIncenseContinueWalk(boolean on) { prefs.setDailyIncenseContinueWalk(on); Control.saveSettings(); }

    static boolean dailyIncenseActive() {
        long now = android.os.SystemClock.elapsedRealtime();
        return Control.aodBoosts.remainingMs(AodBoosts.DAILY_INCENSE, now) != 0
            || Control.activityBoosts.remainingMs(AodBoosts.DAILY_INCENSE, now) != 0;
    }

    static boolean dailyIncenseHoldActive() {
        return prefs.dailyIncenseContinueWalk() && dailyIncenseActive();
    }

    private static boolean incenseGuardEligible() {
        return active() && dailyIncenseActive() && dailyOwner == null
            && (managerStartedWalk || ownedController == AutomationManagerPlan.Kind.ROUTE);
    }

    static String incenseGuardConfig() {
        if (!incenseGuardEligible()) return null;
        int mode = Control.incenseBirdAuto() ? 2 : 1;
        return "1|" + incenseGuardToken + "|0|0|0|0|0|" + mode;
    }

    private static boolean incenseBirdPending() {
        if (!incenseBirdPaused) return false;
        if (Control.catchScreenVisible()) {
            incenseBirdMapAt = 0;
            return true;
        }
        if (!Control.incenseMapReady() || !Control.automationReady()) {
            incenseBirdMapAt = 0;
            return true;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        if (incenseBirdMapAt == 0) incenseBirdMapAt = now;
        if (now - incenseBirdMapAt < 10_000L) return true;
        incenseBirdPaused = false;
        incenseBirdMapAt = 0;
        return false;
    }

    static void onIncenseEvent(String kind, String detail) {
        if (!incenseGuardEligible() || detail == null || !detail.startsWith("{")) return;
        try {
            org.json.JSONObject data = new org.json.JSONObject(detail);
            if (!Long.toString(incenseGuardToken).equals(data.optString("token"))) return;
            if ("incense-bird".equals(kind)) {
                boolean automatic = Control.incenseBirdAuto() && data.optBoolean("auto");
                incenseBirdPaused = true;
                incenseBirdMapAt = 0;
                lastResult = automatic
                    ? "Opening Galarian bird for Auto Throw"
                    : "Galarian bird found · waiting for manual catch";
                Control.event("automation-manager", lastResult);
            } else if ("incense-open".equals(kind) && "resolved".equals(data.optString("phase"))) {
                incenseBirdMapAt = 0;
            }
        } catch (Exception ignored) {}
    }

    public static boolean active() { return prefs.active(); }

    static boolean traveling() {
        if (!active()) return false;
        if (Control.gameRouteWalkingToStart()
            && (ownedController == AutomationManagerPlan.Kind.ROUTE
                || (dailyOwner != null && EzDailies.routeRunning()))) {
            return true;
        }
        if (ownedController == AutomationManagerPlan.Kind.ROCKET) return AutoRocket.traveling();
        if (ownedController == AutomationManagerPlan.Kind.RAID) return AutoRaid.traveling();
        if (ownedController == AutomationManagerPlan.Kind.MAX) return AutoMax.traveling();
        if (ownedController == AutomationManagerPlan.Kind.GYM) return AutoGym.traveling();
        return false;
    }

    static int boostTiming(boolean luckyEgg) { return prefs.boostTiming(luckyEgg); }

    static void setBoostTiming(boolean luckyEgg, int timing) {
        prefs.setBoostTiming(luckyEgg, timing);
        Control.saveSettings();
    }

    static boolean boostEnabled(AutomationManagerPreferences.BoostItem item) {
        return prefs.boostEnabled(item);
    }

    static void setBoostEnabled(AutomationManagerPreferences.BoostItem item, boolean on) {
        prefs.setBoostEnabled(item, on);
        Control.saveSettings();
        Control.event("automation-manager-item-" + item.id, on ? "ON" : "OFF");
    }

    static int boostConditions(AutomationManagerPreferences.BoostItem item) {
        return prefs.boostConditions(item);
    }

    static void setBoostConditions(AutomationManagerPreferences.BoostItem item, int mask) {
        prefs.setBoostConditions(item, mask);
        Control.saveSettings();
    }

    static int boostIntervalMin(AutomationManagerPreferences.BoostItem item) {
        return prefs.boostIntervalMin(item);
    }

    static void setBoostIntervalMin(AutomationManagerPreferences.BoostItem item, int minutes) {
        prefs.setBoostIntervalMin(item, minutes);
        Control.saveSettings();
    }

    static int boostReserve(AutomationManagerPreferences.BoostItem item) {
        return prefs.boostReserve(item);
    }

    static void setBoostReserve(AutomationManagerPreferences.BoostItem item, int count) {
        prefs.setBoostReserve(item, count);
        Control.saveSettings();
    }

    static int activeBoostCount() { return prefs.activeBoostCount(); }
    static int currentCycle() { return planCycle; }
    static int planCycles() { return prefs.planCycles(); }
    static synchronized void setPlanCycles(int cycles) {
        prefs.setPlanCycles(cycles);
        Control.saveSettings();
    }

    static boolean anyBoostEnabled() { return prefs.activeBoostCount() > 0; }

    private static int liveBoostActivityMask() {
        int mask = 0;
        if (managerStartedWalk && Control.engine.walking && Control.engine.speedKmh > 0) {
            mask |= AutomationManagerPreferences.BOOST_COND_WALK;
        }
        if (Control.gameRoutesRunning() && (ownedController == AutomationManagerPlan.Kind.ROUTE
                || (dailyOwner != null && EzDailies.routeRunning()))) {
            mask |= AutomationManagerPreferences.BOOST_COND_ROUTE;
        }
        if (ownedController == AutomationManagerPlan.Kind.RAID) {
            mask |= AutomationManagerPreferences.BOOST_COND_RAID;
        }
        if (ownedController == AutomationManagerPlan.Kind.ROCKET) {
            mask |= AutomationManagerPreferences.BOOST_COND_ROCKET;
        }
        if (ownedController == AutomationManagerPlan.Kind.MAX) {
            mask |= AutomationManagerPreferences.BOOST_COND_MAX;
        }
        if (ownedController == AutomationManagerPlan.Kind.GYM) {
            mask |= AutomationManagerPreferences.BOOST_COND_GYM;
        }
        if (traveling()) {
            mask |= AutomationManagerPreferences.BOOST_COND_TRAVEL;
        }
        return mask;
    }

    private static boolean anyGlobalBoostEnabled() {
        for (AutomationManagerPreferences.BoostItem item : AutomationManagerPreferences.BoostItem.values()) {
            if (prefs.boostEnabled(item)) return true;
        }
        return false;
    }

    static boolean boostItemAllowed(AutomationManagerPreferences.BoostItem item, boolean standalone) {
        if (!active() && !anyGlobalBoostEnabled()) return standalone;
        if (active() && (breaking() || usingConsumables())) return false;
        boolean enabled = prefs.boostEnabled(item);
        if (!enabled) {
            if (item == AutomationManagerPreferences.BoostItem.LUCKY_EGG
                    || item == AutomationManagerPreferences.BoostItem.STAR_PIECE) {
                int timing = active() ? boostTiming(item == AutomationManagerPreferences.BoostItem.LUCKY_EGG) : 0;
                if (timing == 0) return (!active() || !traveling()) && standalone;
                enabled = true;
            } else {
                return false;
            }
        }
        // Coordinate Daily Adventure Incense with EZ Button Dailies to prevent duplicate logic/uses.
        if (item == AutomationManagerPreferences.BoostItem.DAILY_INCENSE) {
            if (EzDailies.running() || !EzDailies.incensePendingToday()) return false;
        }
        int cond = prefs.boostConditions(item);
        // Traveling between activities is disabled by default unless explicitly selected.
        if (active() && traveling()) {
            return (cond & AutomationManagerPreferences.BOOST_COND_TRAVEL) != 0;
        }
        if (cond == 0) return true;
        return (liveBoostActivityMask() & cond) != 0;
    }

    static boolean boostAllowed(boolean luckyEgg, boolean standalone) {
        return boostItemAllowed(luckyEgg
            ? AutomationManagerPreferences.BoostItem.LUCKY_EGG
            : AutomationManagerPreferences.BoostItem.STAR_PIECE, standalone);
    }

    static int effectiveReserve(AutomationManagerPreferences.BoostItem item) {
        SmartItems data = Control.inventory;
        if (!item.hasReserve || !data.linked[item.ordinal()]) return prefs.boostReserve(item);
        if (!data.enabled || !data.smart || Control.inventoryPlan(data) == null) return -1;
        return data.boostReserve(item.ordinal(), Control.itemBagMax());
    }

    static String boostConfigString(boolean standaloneEgg, boolean standaloneStar) {
        boolean egg = boostItemAllowed(AutomationManagerPreferences.BoostItem.LUCKY_EGG, standaloneEgg);
        boolean star = boostItemAllowed(AutomationManagerPreferences.BoostItem.STAR_PIECE, standaloneStar);
        boolean inc = boostItemAllowed(AutomationManagerPreferences.BoostItem.INCENSE, false);
        boolean dai = boostItemAllowed(AutomationManagerPreferences.BoostItem.DAILY_INCENSE, false);
        if (!active() && !anyGlobalBoostEnabled()) {
            return "B1|" + (egg ? 1 : 0) + "|" + (star ? 1 : 0);
        }
        int eggMin = effectiveReserve(AutomationManagerPreferences.BoostItem.LUCKY_EGG);
        egg &= eggMin >= 0;
        int starMin = effectiveReserve(AutomationManagerPreferences.BoostItem.STAR_PIECE);
        star &= starMin >= 0;
        int incMin = effectiveReserve(AutomationManagerPreferences.BoostItem.INCENSE);
        inc &= incMin >= 0;
        return "B2|" + (egg ? 1 : 0) + "|" + Math.max(0, eggMin)
            + "|" + prefs.boostIntervalMin(AutomationManagerPreferences.BoostItem.LUCKY_EGG)
            + "|" + (star ? 1 : 0) + "|" + Math.max(0, starMin)
            + "|" + prefs.boostIntervalMin(AutomationManagerPreferences.BoostItem.STAR_PIECE)
            + "|" + (inc ? 1 : 0) + "|" + Math.max(0, incMin)
            + "|" + prefs.boostIntervalMin(AutomationManagerPreferences.BoostItem.INCENSE)
            + "|" + (dai ? 1 : 0) + "|" + prefs.boostIntervalMin(AutomationManagerPreferences.BoostItem.DAILY_INCENSE);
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
    static void setAutoTagStatus(String status) { autoTag.setStatus(status);
        if (status.startsWith("Storage complete") || status.startsWith("Storage stopped")) autoTag.scan=0; }
    static String autoTagSummaryText() { return autoTag.summaryText(); }
    static int autoTagRuleCount() { return autoTag.enabledRuleCount(); }
    static String autoTagConfigString(int keepIvPct, int keepLevel, int glRank, int ulRank, int mlRank, String country) {
        return autoTag.configString(active(), keepIvPct, keepLevel, glRank, ulRank, mlRank, country);
    }

    static boolean catchWhileTraveling() { return prefs.catchWhileTraveling(); }

    static void setCatchWhileTraveling(boolean enabled) {
        prefs.setCatchWhileTraveling(enabled);
        Control.saveSettings();
        syncManagerVgp();
    }

    static boolean spinWhileTraveling() { return prefs.spinWhileTraveling(); }

    static void setSpinWhileTraveling(boolean enabled) {
        prefs.setSpinWhileTraveling(enabled);
        Control.saveSettings();
        syncManagerVgp();
    }

    static boolean catchAndSpinWhileTraveling() { return prefs.catchAndSpinWhileTraveling(); }

    static void setCatchAndSpinWhileTraveling(boolean enabled) {
        prefs.setCatchAndSpinWhileTraveling(enabled);
        Control.saveSettings();
        syncManagerVgp();
    }
    static Object sessionToken() { return prefs.sessionToken(); }

    public static synchronized void setActive(boolean on) {
        setActive(on, false, "Plan stopped", false);
    }

    private static void setActive(boolean on, boolean actionPreset, String result) {
        setActive(on, actionPreset, result, false);
    }

    private static void setActive(boolean on, boolean actionPreset, String result, boolean preserveResume) {
        if (prefs.active() == on) return;
        boolean resumeInThisProcess = !on && preserveResume && !hasManagedVisit();
        autoResumeArmed = false;
        if (!on && preserveResume) {
            checkpointWalk(true);
            if (cursor >= 0) {
                prefs.saveResumeSnapshot(prefs.presetActive(), cursor, planCycle);
                Control.saveSettings();
            }
        } else if (!on) {
            AutomationWalkCheckpoint.clear(multiAccountRestoreBackup != null);
            if (prefs.resumePending()) {
                prefs.clearResumeSnapshot();
                Control.saveSettings();
            }
        }
        if (on) savedStandaloneWalkSpeedKmh = Control.walkSpeedKmh();
        if (!on && prefs.hasPlan) finishedDashboard = captureActivityDashboard(result);
        if(pausedAt!=0)Control.pauseRouteCommands(false);
        pausedAt=0;
        pausedByBackground=false;
        raidRestartPending=false;
        raidsCompletedBeforeRestart=0;
        prefs.resetPrioritizeCatchState();
        beginnerRestocking = false;
        skipping=false;
        draining=null;
        if(on){
            AodArchive.finish(false);
            ShundoSniper.beginActivitySession();
            Control.aodCatches.reset();
            lastCatchTime=lastSpinTime=0;
            dashboardSession=new DashboardSession();
            if (multiAccountRestoreBackup != null && AutomationManagerMultiAccount.running()) {
                AodSessionSnapshots.begin(dashboardSession);
            }
            AodArchive.begin(dashboardSession.started,true,dashboardSession.baseline);
            cycleStarted=android.os.SystemClock.elapsedRealtime();
            previousCycleMs=0;
            finishedDashboard = null;
            countedStep=-1;
            timedActivity=-1;
            activityTimes.clear();
            activityAttempts.clear();
            totals.clear();
            completedOnce.clear();
            outcomes.clear();
            skipReasons.clear();
            pendingRetryIndex = -1;
            deferredFromCursor = -1;
            resumeAfterRetryCursor = -1;
            runningRetry = false;
            retriedSteps.clear();
            bagCleanAttemptedSteps.clear();
            idleTargetSince = 0;
            raidEmptySince = 0;
        }
        if (!on) {
            Control.activityBoosts.cancelRequest();
            consumableDeadline = 0;
            timedActivity = -1;
            countedStep = -1;
            String outcome = result == null || result.isEmpty() ? "Stopped" : result;
            if (endedWithCleanupFailure && multiAccountRestoreBackup != null) {
                outcome = AutomationManagerMultiAccount.CLEANUP_FAILURE_PREFIX + outcome;
            }
            AodSessionSnapshots.finish(dashboardSession, outcome);
            AodArchive.finish(true);
            dashboardSession=null;
            pendingRetryIndex = -1;
            deferredFromCursor = -1;
            resumeAfterRetryCursor = -1;
            runningRetry = false;
            retriedSteps.clear();
            bagCleanAttemptedSteps.clear();
            idleTargetSince = 0;
            raidEmptySince = 0;
        }
        if (on) {
            prefs.hasPlan = actionPreset && !plan.isEmpty();
            prefs.waitingForActivity = prefs.hasPlan;
            prefs.maintenanceActive = false;
            prefs.dailyRouteActive = false;
            prefs.dailyIncenseActive = false;
        }
        prefs.setActive(on, actionPreset);
        if (on) {
            if (!actionPreset) prepareRunPlan();
            bagCleanAttemptedSteps.clear();
            freeRaidPassExhausted = false;
            activeRaidFreePassOnly = false;
            gymMaintenance = planMaintenance(plan);
            nextMaintenanceCheck = nextMaintenanceVisit = 0;
            planCycle = 1;
            cycleMadeProgress = false;
            cycleYielded = false;
            applyCurrentWalkSpeed();
            rescheduleWalkSpeedTimer();
        } else {
            activityDeadline = 0;
            resumedPassFinished = false;
            gymReadDeadline = 0;
            if (teamCheck != null) { teamCheck.release(); teamCheck = null; }
            pendingTeamStep = null;
            if (maintenanceWalk != null) AutoGym.stop();
            maintenanceWalk = null;
            maintenanceStopping = false;
            gymMaintenance = null;
            sniperOrigin = null;
            sniperFinishing = false;
            waitingAfterSniper = false;
            clearRouteDiscovery();
            stopController();
            if (dailyOwner != null) EzDailies.stopManaged(dailyOwner);
            dailyOwner = null;
            cursor = -1;
            planCycle = 1;
            cycleMadeProgress = false;
            cycleYielded = false;
            bagCleanAttemptedSteps.clear();
            freeRaidPassExhausted = false;
            activeRaidFreePassOnly = false;
            prefs.dailyRouteActive = false;
            prefs.dailyIncenseActive = false;
            prefs.waitingForActivity = false;
            prefs.maintenanceActive = false;
            prefs.hasPlan = false;
            prefs.activity = null;
            cancelPendingPresetWalk();
            cancelWalkSpeedTimer();
            if (managerStartedVgp) {
                Control.setVgpEnabled(false);
                managerStartedVgp = false;
            }
            if (managerStartedWalk) {
                if (walkGeneration == Control.engine.routeGeneration()) Control.stopManagedWalk();
                managerStartedWalk = false;
                autoWalkNote = "";
            }
            if (savedStandaloneWalkSpeedKmh != null) {
                Control.applyManagedWalkSpeedKmh(savedStandaloneWalkSpeedKmh);
                savedStandaloneWalkSpeedKmh = null;
            }
            restoreManagedSnapshot();
        }
        // A saved checkpoint can auto-resume only after an in-process interruption.
        // Multi-Account has its own start and recovery path.
        autoResumeArmed = resumeInThisProcess && prefs.resumePending();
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

    private static boolean managerWantsVgp() {
        return prefs.active()
            && !pauseRequested()
            && !cooldownPaused()
            && (!catchLaneHeld() || !spinLaneHeld());
    }

    private static void syncManagerVgp() {
        if (managerWantsVgp()) {
            if (!Control.vgpEnabled()) {
                Control.setVgpEnabled(true);
                managerStartedVgp = Control.vgpEnabled();
            }
        } else if (managerStartedVgp) {
            Control.setVgpEnabled(false);
            managerStartedVgp = false;
        }
    }

    static synchronized void setPresetEnabled(boolean enabled, double[][] poiPoints) {
        if (enabled == prefs.active()) return;
        if (!enabled) {
            setActive(false);
            return;
        }
        if (prefs.resumePending() && resumeFromSnapshot(poiPoints, false)) {
            return;
        }
        AutomationWalkCheckpoint.clear(multiAccountRestoreBackup != null);
        lastResult = "";
        if (beginnerLevelReached(AccountProfiles.currentLevel(), prefs.beginnerLevelCutoff())) {
            lastResult = BEGINNER_LEVEL_COMPLETE;
            return;
        }
        prepareRunPlan();
        if (!runPlan.isEmpty() && EzDailies.running()) {
            lastResult = "Finish the current EZ Button session first";
            return;
        }
        if (!runPlan.isEmpty()) {
            boolean pending = false;
            for (Step step : runPlan) {
                if (!step.daily() || EzDailies.pending(step.dailyMask) != 0) pending = true;
            }
            if (!pending) {
                lastResult = "EZ Button · all selected tasks done today";
                return;
            }
        }
        setActive(true, true, null);
        planCycle = 1;
        cycleMadeProgress = false;
        cycleYielded = false;
        if (!runPlan.isEmpty()) {
            nextActivity(poiPoints);
        } else if (prefs.autoWalkEnabled()) {
            awaitingPresetPois = true;
            awaitingPresetPoisDeadline = android.os.SystemClock.elapsedRealtime() + AWAITING_POIS_TIMEOUT_MS;
            autoWalkNote = "Waiting for nearby POIs…";
            onPresetPois(poiPoints);
        }
        syncManagerVgp();
    }

    static synchronized boolean awaitingPresetPois() { return awaitingPresetPois; }

    static synchronized void onPresetPois(double[][] points) {
        if (!awaitingPresetPois) return;
        if (beginnerActive()) points = ManagerPois.current().stops;
        if (!pauseRequested() && points != null && points.length > 0) {
            String result = startAutoWalkFromPoints(points);
            if (cursor >= 0 && !managerStartedWalk) endPlan(result);
        }
    }

    private static void cancelPendingPresetWalk() {
        if (awaitingPresetPois) {
            awaitingPresetPois = false;
            awaitingPresetPoisDeadline = 0;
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

    public static TrainerTeam.Mode autoTeamMode() { return prefs.autoTeamMode(); }

    public static synchronized void setAutoTeamMode(TrainerTeam.Mode mode) {
        prefs.setAutoTeamMode(mode);
        Control.saveSettings();
        Control.event("automation-manager-auto-team", prefs.autoTeamMode().name());
    }

    public static boolean autoResume() { return prefs.autoResume(); }

    public static synchronized void setAutoResume(boolean on) {
        prefs.setAutoResume(on);
        lastAutoResumeAttemptAt = 0;
        if (on && prefs.active()) {
            prefs.saveResumeSnapshot(prefs.presetActive(), cursor, planCycle);
        }
        Control.saveSettings();
        Control.event("automation-manager-auto-resume", on ? "ON" : "OFF");
    }

    public static boolean resumePending() { return prefs.resumePending(); }

    static boolean autoResumePending() {
        return autoResumeArmed && prefs.autoResume() && prefs.resumePending();
    }

    public static boolean amBarExpanded() { return prefs.amBarExpanded(); }

    public static synchronized void setAmBarExpanded(boolean expanded) {
        prefs.setAmBarExpanded(expanded);
        Control.saveSettings();
    }

    public static int amBarScale() { return prefs.amBarScale(); }

    public static synchronized void setAmBarScale(int scale) {
        prefs.setAmBarScale(scale);
        Control.saveSettings();
    }

    public static int amBarAmoledMode() { return prefs.amBarAmoledMode(); }

    public static synchronized void setAmBarAmoledMode(int mode) {
        prefs.setAmBarAmoledMode(mode);
        Control.saveSettings();
    }

    public static int amBarCorner() { return prefs.amBarCorner(); }

    public static synchronized void setAmBarCorner(int corner) {
        prefs.setAmBarCorner(corner);
        Control.saveSettings();
    }

    public static boolean amBarShowShortcuts() { return prefs.amBarShowShortcuts(); }

    public static synchronized void setAmBarShowShortcuts(boolean show) {
        prefs.setAmBarShowShortcuts(show);
        Control.saveSettings();
    }

    public static List<AutomationManagerPreferences.BarIcon> barIconOrder() {
        return prefs.barIconOrder();
    }

    public static List<AutomationManagerPreferences.BarIcon> enabledBarIcons() {
        return prefs.enabledBarIcons();
    }

    public static boolean barIconEnabled(AutomationManagerPreferences.BarIcon icon) {
        return prefs.barIconEnabled(icon);
    }

    public static synchronized void setBarIconEnabled(AutomationManagerPreferences.BarIcon icon, boolean enabled) {
        prefs.setBarIconEnabled(icon, enabled);
        Control.saveSettings();
    }

    public static synchronized boolean moveBarIcon(int from, int to) {
        boolean moved = prefs.moveBarIcon(from, to);
        if (moved) Control.saveSettings();
        return moved;
    }

    public static synchronized void resetAmBarDefaults() {
        prefs.resetAmBarDefaults();
        Control.saveSettings();
    }

    public static synchronized void onConnectionLost() {
        lastAutoResumeAttemptAt = 0;
        if (!prefs.active()) return;
        if (hasManagedVisit()) {
            pauseForBackground();
            return;
        }
        setActive(false, false, "Connection lost · waiting to resume", true);
    }

    public static synchronized void startOver(double[][] poiPoints) {
        if (prefs.active()) return;
        prefs.clearResumeSnapshot();
        Control.saveSettings();
        setPresetEnabled(true, poiPoints);
    }

    static synchronized String resumeStepLabel() {
        if (!prefs.resumePending()) return "";
        List<Step> steps = runPlan.isEmpty() ? plan : runPlan;
        if (steps.isEmpty()) return "";
        int targetCursor = prefs.resumeCursor();
        int idx = Math.max(0, Math.min(steps.size() - 1, targetCursor < 0 ? 0 : targetCursor));
        return "Step " + (idx + 1) + "/" + steps.size() + " · " + steps.get(idx).title();
    }

    public static synchronized boolean resumePlan(double[][] poiPoints) {
        return resumeFromSnapshot(poiPoints, false);
    }

    public static synchronized boolean maybeAutoResume(double[][] poiPoints) {
        return resumeFromSnapshot(poiPoints, true);
    }

    private static boolean resumeFromSnapshot(double[][] poiPoints, boolean automatic) {
        if (automatic && (!autoResumePending() || AutomationManagerMultiAccount.running())) return false;
        if (!prefs.resumePending() || prefs.active()) return false;
        if (EzDailies.running()) return false;
        long now = android.os.SystemClock.elapsedRealtime();
        if (automatic && lastAutoResumeAttemptAt != 0 && now - lastAutoResumeAttemptAt < 2500L) return false;
        lastAutoResumeAttemptAt = now;
        boolean presetMode = prefs.resumePresetMode();
        int targetCursor = prefs.resumeCursor();
        int targetCycle = prefs.resumeCycle();
        lastResult = "";
        endedWithCleanupFailure = false;
        prepareRunPlan();
        if (presetMode && runPlan.isEmpty() && !prefs.autoWalkEnabled()) {
            prefs.clearResumeSnapshot();
            Control.saveSettings();
            return false;
        }
        setActive(true, presetMode, null, true);
        planCycle = Math.max(1, targetCycle);
        cycleMadeProgress = false;
        cycleYielded = false;
        if (!runPlan.isEmpty()) {
            int clamped = Math.max(0, Math.min(runPlan.size() - 1, targetCursor < 0 ? 0 : targetCursor));
            cursor = clamped - 1;
            walkToResume = AutomationWalkCheckpoint.load(multiAccountRestoreBackup != null);
            try {
                nextActivity(poiPoints);
            } finally {
                walkToResume = null;
            }
        } else if (prefs.autoWalkEnabled()) {
            awaitingPresetPois = true;
            awaitingPresetPoisDeadline = android.os.SystemClock.elapsedRealtime() + AWAITING_POIS_TIMEOUT_MS;
            autoWalkNote = "Waiting for nearby POIs…";
            onPresetPois(poiPoints);
        }
        syncManagerVgp();
        Control.event("automation-manager-auto-resume",
            (automatic ? "RESUMED" : "MANUAL_RESUMED") + " cycle=" + planCycle + " cursor=" + cursor);
        return prefs.active();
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
                applyCurrentWalkSpeed();
                Control.event("automation-manager-walk-speed", rolled + " km/h (random)");
            }
        }, intervalS, intervalS, TimeUnit.SECONDS);
    }

    public static boolean randomizeRadii() { return prefs.randomizeRadii(); }

    static boolean randomizeCatchAttempt() { return prefs.randomizeAttempt(true); }
    static boolean randomizeSpinAttempt() { return prefs.randomizeAttempt(false); }

    public static synchronized void setRandomizeRadii(boolean on) {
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

    public static boolean autoWalkEnabled() {
        Step step = prefs.activity;
        return step != null ? step.walk() : prefs.autoWalkEnabled();
    }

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
        Step activity = prefs.activity;
        int count = activity == null ? prefs.autoWalkPoiCount() : activity.count;
        boolean loop = activity == null ? prefs.autoWalkLoop() : activity.routeCycles > 1;
        double coverM = prioritizeCatchHoldingSpin() ? 0 : Math.max(0, prefs.resolveAutoAreaSpinRadiusM());
        AutoWalkPlanner.Plan plan;
        try {
            plan = AutoWalkPlanner.planOptimized(
                Control.engine.latitude, Control.engine.longitude, points,
                count, coverM, loop);
        } catch (IllegalArgumentException e) {
            autoWalkNote = e.getMessage();
            return autoWalkNote;
        }
        if (plan.empty()) {
            autoWalkNote = "No valid nearby POIs loaded yet.";
            return autoWalkNote;
        }
        try {
            managerWalkRoute = plan.route;
            walkPasses = 0;
            startWalkPass(plan.route, activity == null ? 0 : activity.walkDistanceM);
        } catch (IllegalArgumentException e) {
            autoWalkNote = e.getMessage();
            return autoWalkNote;
        }
        managerStartedWalk = true;
        checkpointWalk(true);
        autoWalkNote = "Walking " + plan.selected() + " POIs"
            + (plan.fewerThanRequested() ? " (of " + plan.available + " loaded)" : "")
            + " · " + (activity == null ? (prefs.autoWalkLoop() ? 100 : 1) : activity.routeCycles)
                + " route cycles";
        Control.event("automation-manager-autowalk-started", autoWalkNote);
        return autoWalkNote;
    }

    private static void startWalkPass(double[][] route, int distanceM) {
        prioritizeCatchHoldingSpin();
        Control.startAutoWalk(route, false);
        walkGeneration = Control.engine.routeGeneration();
        walkSpunCount = 0;
        restoredWalkArrivals = restoredCatchOnlyVisits = 0;
        nextWalkCheckpoint = 0L;
        spinCallbacks = cooldownTransitions = 0;
        lastSpinSnapshot = ManagerPois.current();
        walkPasses++;
        if (distanceM > 0) Control.engine.limitRouteDistance(walkGeneration, distanceM);
    }

    private static void checkpointWalk(boolean flush) {
        Step step = prefs.activity;
        if (!managerStartedWalk || managerWalkRoute == null || step == null || !step.walk() || cursor < 0) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (!flush && now < nextWalkCheckpoint) return;
        nextWalkCheckpoint = now + 2_000L;
        AutomationWalkCheckpoint checkpoint;
        synchronized (Control.engine) {
            double[][] remaining = Control.engine.remainingRoute(walkGeneration);
            if (remaining == null) return;
            MotionEngine.RouteProgress progress = Control.engine.routeProgress();
            checkpoint = new AutomationWalkCheckpoint(step.encode(), cursor, planCycle, walkPasses,
                walkSpunCount, restoredWalkArrivals + progress.arrived, restoredCatchOnlyVisits + progress.catchOnlyVisits,
                activityDeadline == 0 ? -1L : Math.max(0L, activityDeadline - activityClock()),
                Control.engine.routeDistanceRemaining(), managerWalkRoute, remaining);
        }
        checkpoint.save(multiAccountRestoreBackup != null, flush);
    }

    private static boolean matchesWalkCheckpoint(AutomationWalkCheckpoint saved, Step step) {
        return saved != null && cursor == saved.cursor && planCycle == saved.cycle && step.encode().equals(saved.step);
    }

    private static boolean restoreWalkPass(Step step) {
        AutomationWalkCheckpoint saved = walkToResume;
        walkToResume = null;
        if (!matchesWalkCheckpoint(saved, step) || saved.route.length == 0 || saved.pass < 1) return false;
        boolean done = saved.remaining.length == 0 || saved.distanceRemaining <= 1e-6
            || saved.timeRemaining == 0 || saved.spun + saved.catchOnlyVisits >= spinTarget();
        if (!done) {
            try {
                prioritizeCatchHoldingSpin();
                Control.startAutoWalk(saved.remaining, false);
            } catch (IllegalArgumentException | IllegalStateException unavailable) {
                return false;
            }
            walkGeneration = Control.engine.routeGeneration();
            if (Double.isFinite(saved.distanceRemaining))
                Control.engine.limitRouteDistance(walkGeneration, saved.distanceRemaining);
        }
        managerWalkRoute = saved.route;
        managerStartedWalk = !done;
        resumedPassFinished = done;
        walkPasses = saved.pass;
        walkSpunCount = spinCallbacks = cooldownTransitions = saved.spun;
        restoredWalkArrivals = saved.arrived;
        restoredCatchOnlyVisits = saved.catchOnlyVisits;
        lastSpinSnapshot = ManagerPois.current();
        if (saved.timeRemaining >= 0) activityDeadline = activityClock() + saved.timeRemaining;
        checkpointWalk(true);
        return true;
    }

    private static int spinTarget() {
        return prefs.activity == null ? prefs.autoWalkPoiCount() : prefs.activity.count;
    }

    static synchronized void recordSpin() {
        lastSpinTime=System.currentTimeMillis();
        if (managerStartedWalk && active() && walkGeneration == Control.engine.routeGeneration()
                && !prioritizeCatchActive() && walkSpunCount < spinTarget()) {
            walkSpunCount = Math.max(++spinCallbacks, cooldownTransitions);
        }
    }

    // Both sources describe the same spins. Only count a stop seen ready in the
    // preceding snapshot, never a newly visible stop already on cooldown.
    static synchronized void observeSpins(ManagerPois snapshot) {
        if (!managerStartedWalk || !active() || snapshot == lastSpinSnapshot
                || walkGeneration != Control.engine.routeGeneration()) return;
        if (lastSpinSnapshot != null && !prioritizeCatchActive()) {
            for (java.util.Map.Entry<String, Boolean> stop : snapshot.stopCooldowns.entrySet()) {
                if (stop.getValue() && Boolean.FALSE.equals(lastSpinSnapshot.stopCooldowns.get(stop.getKey())))
                    cooldownTransitions++;
            }
            walkSpunCount = Math.min(spinTarget(), Math.max(spinCallbacks, cooldownTransitions));
        }
        lastSpinSnapshot = snapshot;
    }

    // Only prune the current pass. Later passes reuse the complete route.
    public static synchronized int advancePastCoolingStops(double[][] coolingPoints, int maxSkips) {
        if (!active() || pauseRequested() || !managerStartedWalk || maxSkips <= 0
                || prioritizeCatchHoldingSpin()) return 0;
        synchronized (Control.engine) {
            if (walkGeneration != Control.engine.routeGeneration()) return 0;
            return Control.engine.pruneCoolingStops(coolingPoints);
        }
    }

    public static void stop() { setActive(false); }

    public static synchronized void releaseTemporaryOverrides() {
        prefs.releaseTemporaryOverrides();
        if (prefs.active()) applyCurrentWalkSpeed();
    }

    public static synchronized void resetRuntime() {
        autoResumeArmed = false;
        setActive(false);
    }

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
        return waitingAfterSniper || prefs.isCooldownPaused(Cooldown.remaining() > 0);
    }

    /**
     * Resolved Auto Area Catch radius (0..50 m) inside manager scope, or
     * {@link AutomationManagerPreferences#UNMANAGED_RADIUS_M} (-1) when inactive.
     */
    public static int effectiveAutoAreaCatchRadiusM() {
        if (cooldownPaused()) return 0;
        if (beginnerRestocking()) return 0;
        return prefs.resolveAutoAreaCatchRadiusM(ShinyScanner.managed(), traveling());
    }

    static boolean beginnerActive() { return prefs.presetActive() && prefs.beginnerLevelCutoff() > 0; }

    static boolean beginnerLevelReached(int level, int cutoff) { return cutoff > 0 && level >= cutoff; }

    private static boolean beginnerRestocking() {
        if (!beginnerActive()) return false;
        Control.BagStock bag = Control.bagStock();
        long ballAge = bag.ballsAgeSeconds();
        if (ballAge < 0 || ballAge > 15 || bag.poke < 0 || bag.great < 0 || bag.ultra < 0) {
            beginnerRestocking = false;
        } else if (bag.capacity > 0 && bag.total >= bag.capacity) {
            beginnerRestocking = false;
        } else {
            long balls = (long) bag.poke + bag.great + bag.ultra;
            beginnerRestocking = beginnerRestocking ? balls < BEGINNER_RESTOCK_TARGET
                : balls <= BEGINNER_RESTOCK_START;
        }
        return beginnerRestocking;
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
    public static boolean prioritizeCatchEnabled() { return prefs.prioritizeCatchEnabled(); }
    public static boolean requireBoostsForCatchAndClaim() { return prefs.requireBoostsForCatchAndClaim(); }
    public static synchronized void setRequireBoostsForCatchAndClaim(boolean enabled) {
        prefs.setRequireBoostsForCatchAndClaim(enabled);
        Control.saveSettings();
        Control.event("automation-manager-boost-gate", enabled ? "enabled" : "disabled");
    }
    static boolean prioritizeCatchActive() { return prefs.isPrioritizeCatchActive(); }
    static boolean needsBallCatalog() {
        return beginnerActive() || (prefs.prioritizeCatchEnabled() && prioritizeCatchScopeActive());
    }
    public static synchronized void setPrioritizeCatchEnabled(boolean enabled) {
        prefs.setPrioritizeCatchEnabled(enabled);
        Control.saveSettings();
        syncManagerVgp();
        Control.event("automation-manager-bag-catch", enabled ? "enabled threshold=" + prefs.prioritizeCatchBagPercent() + "%" : "disabled");
    }
    public static int prioritizeCatchBagPercent() { return prefs.prioritizeCatchBagPercent(); }
    public static synchronized void setPrioritizeCatchBagPercent(int percent) {
        prefs.setPrioritizeCatchBagPercent(percent);
        Control.saveSettings();
    }
    public static int prioritizeCatchReservePoke() { return prefs.prioritizeCatchReservePoke(); }
    public static synchronized void setPrioritizeCatchReservePoke(int reserve) {
        prefs.setPrioritizeCatchReservePoke(reserve);
        Control.saveSettings();
    }
    public static int prioritizeCatchReserveGreat() { return prefs.prioritizeCatchReserveGreat(); }
    public static synchronized void setPrioritizeCatchReserveGreat(int reserve) {
        prefs.setPrioritizeCatchReserveGreat(reserve);
        Control.saveSettings();
    }
    public static int prioritizeCatchReserveUltra() { return prefs.prioritizeCatchReserveUltra(); }
    public static synchronized void setPrioritizeCatchReserveUltra(int reserve) {
        prefs.setPrioritizeCatchReserveUltra(reserve);
        Control.saveSettings();
    }

    /** True only during Auto-walk, Route Map, or traveling/walking between activities. */
    static boolean prioritizeCatchScopeActive() {
        if (!active()) return false;
        Step step = prefs.activity;
        if (step != null && (step.kind == AutomationManagerPlan.Kind.WALK
                || step.kind == AutomationManagerPlan.Kind.ROUTE)) {
            return true;
        }
        return traveling();
    }

    static boolean prioritizeCatchHoldingSpin() {
        if (!prioritizeCatchScopeActive() || !prefs.prioritizeCatchEnabled()) {
            prefs.resetPrioritizeCatchState();
            Control.engine.creditCatchOnlyVisits(false);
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
        Control.engine.creditCatchOnlyVisits(nowActive);
        if (wasActive != nowActive) {
            int pct = (used >= 0 && max > 0) ? (int) Math.min(100L, (used * 100L) / max) : -1;
            Control.event("automation-manager-bag-catch", nowActive
                ? "ON bag=" + pct + "% balls=" + poke + "/" + great + "/" + ultra
                : "OFF (resume spin) bag=" + pct + "% balls=" + poke + "/" + great + "/" + ultra);
        }
        return nowActive;
    }

    /** Human-readable status for the catch-only-when-bag-full option in the AM dialog. */
    static String prioritizeCatchStatus() {
        if (!prefs.prioritizeCatchEnabled()) return "";
        int used = Control.itemBagOccupiedCount();
        int max = Control.itemBagMax();
        java.util.Map<Integer, Integer> counts = Control.itemCounts();
        boolean ballsKnown = counts != null && !counts.isEmpty();
        int poke = ballsKnown ? counts.getOrDefault(SmartItems.ID_POKE_BALL, 0) : -1;
        int great = ballsKnown ? counts.getOrDefault(SmartItems.ID_GREAT_BALL, 0) : -1;
        int ultra = ballsKnown ? counts.getOrDefault(SmartItems.ID_ULTRA_BALL, 0) : -1;
        int pct = (used >= 0 && max > 0) ? (int) Math.min(100L, (used * 100L) / max) : -1;
        String res = prefs.prioritizeCatchReservePoke() + "/" + prefs.prioritizeCatchReserveGreat() + "/" + prefs.prioritizeCatchReserveUltra();
        if (active() && prioritizeCatchHoldingSpin()) {
            return "Catch-only active · waiting for balls ≤ " + res
                + (ballsKnown ? " (now " + poke + "/" + great + "/" + ultra + ")" : "");
        }
        if (pct < 0) return "Waiting for bag occupancy data (threshold " + prefs.prioritizeCatchBagPercent() + "%)";
        if (!ballsKnown) return "Bag " + pct + "% · waiting for ball counts";
        if (poke <= prefs.prioritizeCatchReservePoke()
            && great <= prefs.prioritizeCatchReserveGreat()
            && ultra <= prefs.prioritizeCatchReserveUltra()) {
            return "Ball reserve reached (" + poke + "/" + great + "/" + ultra + " ≤ " + res + ") · spinning allowed";
        }
        return "Bag " + pct + "% (threshold " + prefs.prioritizeCatchBagPercent() + "%) · balls " + poke + "/" + great + "/" + ultra;
    }

    public static int effectiveAutoAreaSpinRadiusM() {
        if (cooldownPaused()) return 0;
        if (prioritizeCatchHoldingSpin()) return 0;
        return prefs.resolveAutoAreaSpinRadiusM(traveling());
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
        return prefs.isAutoAreaCatchSuspended(ShinyScanner.managed());
    }

    /** True when the manager owns operation and blocks only the catch lane (radius 0 or suspended). */
    public static boolean catchLaneHeld() {
        boolean walking = traveling();
        return pauseRequested() || cooldownPaused()
            || beginnerRestocking()
            || (walking && (!prefs.catchWhileTraveling() || Control.engine.speedKmh <= 0))
            || prefs.isCatchLaneHeld(ShinyScanner.managed(), walking);
    }

    /** True when the manager owns operation and blocks only the spin lane (radius 0). */
    public static boolean spinLaneHeld() {
        boolean walking = traveling();
        return pauseRequested() || cooldownPaused()
            || prioritizeCatchHoldingSpin()
            || (walking && (!prefs.spinWhileTraveling() || Control.engine.speedKmh <= 0))
            || prefs.isSpinLaneHeld(walking);
    }

    static String catchHeldStatus(int wantedOptions) {
        if (!catchLaneHeld()) return "";
        if (cooldownPaused()) {
            return "Paused: Catch & Spin paused during cooldown";
        }
        if (beginnerRestocking()) return "Spinning to restock Poké Balls";
        boolean walking = traveling();
        if (prefs.activityBlocksCatchSpin(walking)) {
            Step step = prefs.activity;
            return step == null || prefs.waitingForActivity
                ? "Paused until activity allows Catch & Spin"
                : "Paused during " + step.title();
        }
        if (walking && Control.engine.speedKmh <= 0) {
            return "Paused: Walk speed is 0 km/h";
        }
        if (walking && !prefs.catchWhileTraveling()) {
            return "Paused: Catch while traveling is Off";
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
        String spinState = prefs.isPrioritizeCatchActive()
            ? "Spin paused (bag full, prioritizing catch)"
            : "Spin: " + AutomationManagerPreferences.formatAutoAreaSpin(effSpin)
                + (ovSpin != null ? " (temp)" : "");
        return "Active · " + catchState + " · " + spinState + " · " + speedState;
    }
}
