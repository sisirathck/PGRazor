package dev.pgrazor;

import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;

/**
 * Cyclical Multi-Account runner for Automation Manager ({@code Auto-walk} + Catching).
 *
 * <p>Supports three configurable switch triggers:
 * <ul>
 *   <li>{@link #TRIGGER_TIME}: switch when active play time reaches the configured minutes.</li>
 *   <li>{@link #TRIGGER_COMPLETION}: switch when the full activity plan completes.</li>
 *   <li>{@link #TRIGGER_BOTH}: wait until play time is reached AND the current activity completes
 *       (with a bounded grace period once play time expires so a stuck walk cannot block forever).</li>
 * </ul>
 *
 * <p>Accounts rotate cyclically ({@code 1 -> 2 -> ... -> N -> 1 -> ...}). Cycle limit defaults to
 * {@code 0} (unlimited — runs until the user presses Stop). Setting a positive cycle limit stops
 * after that many full cycles and returns to the first/home account.
 *
 */
public final class AutomationManagerMultiAccount {
    private AutomationManagerMultiAccount() {}

    static final int TRIGGER_TIME = 0;
    static final int TRIGGER_COMPLETION = 1;
    static final int TRIGGER_BOTH = 2;

    static final int COOLDOWN_WAIT = 0;
    static final int COOLDOWN_SKIP = 1;

    static final long SWITCH_MS = 4 * 60_000L;
    static final long READY_MS = 4 * 60_000L;
    static final long LOAD_MS = 60_000L;
    static final long POST_SWITCH_SETTLE_MS = 8_000L;
    static final long TIMED_ACTIVITY_GRACE_MS = 30 * 60_000L;
    static final int MAX_RESTARTS = 2;

    static final int DEFAULT_SWITCH_TRIGGER = TRIGGER_BOTH;
    static final int DEFAULT_PLAY_MINUTES = 30;
    static final int MAX_PLAY_MINUTES = 1440;
    static final int DEFAULT_ROTATION_CYCLES = 0; // 0 = unlimited
    static final int MAX_ROTATION_CYCLES = 999;
    static final int DEFAULT_MAX_MINUTES_PER_ACCOUNT = 0; // 0 = watchdog off
    static final int DEFAULT_MAX_CONSECUTIVE_FAILURES = 3;
    static final int MAX_LOG_LINES = 60;

    static final String PREFS = "pgrazor-am-multi-v1";
    static final String OWNER = "am-multi";
    static final String EXTRA_HANDOFF = "dev.pgrazor.AM_ROTATION_HANDOFF";
    private static final String KEY_HANDOFF = "accountHandoff";
    private static final String KEY_RECOVERY_PROFILE = "accountHandoffRecoveryProfile";
    private static final String KEY_RECOVERY_AT = "accountHandoffRecoveryAt";
    private static final String KEY_RECOVERY_BOOT = "accountHandoffRecoveryBoot";
    private static final String KEY_REOPEN_AMOLED = "reopenAmoled";
    private static final String KEY_AMOLED_CHECKPOINT = "amoledCheckpoint";
    private static final String KEY_VISIT = "activityVisit";
    private static final String KEY_VISIT_SCOPE = "activityVisitScope";

    // Phases
    static final String PHASE_IDLE = "idle";
    static final String PHASE_SWITCHING = "switching";
    static final String PHASE_WAITING_READY = "waiting_ready";
    static final String PHASE_RUNNING = "running";
    static final String PHASE_RETURNING = "returning";

    // Structured lifecycle events
    static final String EV_START = "START";
    static final String EV_SAVE_DRAIN = "SAVE_DRAIN";
    static final String EV_SWITCH_ATTEMPT = "SWITCH_ATTEMPT";
    static final String EV_SWITCH_SUCCESS = "SWITCH_SUCCESS";
    static final String EV_SWITCH_FAILED = "SWITCH_FAILED";
    static final String EV_SWITCH_TIMEOUT = "SWITCH_TIMEOUT";
    static final String EV_READY_TIMEOUT = "READY_TIMEOUT";
    static final String EV_STUCK_RESTART = "STUCK_RESTART";
    static final String EV_COOLDOWN_WAIT = "COOLDOWN_WAIT";
    static final String EV_COOLDOWN_SKIP = "COOLDOWN_SKIP";
    static final String EV_SETTLE_WAIT = "SETTLE_WAIT";
    static final String EV_RUN_START = "RUN_START";
    static final String EV_ACTIVITY_DONE = "ACTIVITY_DONE";
    static final String EV_PLAY_TIME_DONE = "PLAY_TIME_DONE";
    static final String EV_RUN_FAILED = "RUN_FAILED";
    static final String EV_WATCHDOG = "WATCHDOG";
    static final String EV_CIRCUIT_BREAKER = "CIRCUIT_BREAKER";
    static final String EV_CYCLE_DONE = "CYCLE_DONE";
    static final String EV_SKIP = "SKIP";
    static final String EV_RETURN_TO_FIRST = "RETURN_TO_FIRST";
    static final String EV_COMPLETE = "COMPLETE";
    static final String EV_STOP = "STOP";
    static final String EV_FATAL = "FATAL";

    private static final Object LOCK = new Object();
    private static final long TICK_MS = 1000L;
    private static final long PLAY_CHECKPOINT_MS = 5_000L;
    private static volatile boolean watchdogPending;

    private static volatile boolean handoffPending;
    static boolean drainingVisit() { return watchdogPending || handoffPending; }

    // Persisted run state (device-wide).
    private static boolean loaded;
    private static boolean running;
    private static String phase = PHASE_IDLE;
    private static String homeId = "";
    private static String settingsSnapshot = "";
    private static String lastMessage = "";
    private static int index;
    private static int cooldownMode = COOLDOWN_WAIT;
    private static int switchTriggerRun = DEFAULT_SWITCH_TRIGGER;
    private static int playMinutesRun = DEFAULT_PLAY_MINUTES;
    private static int rotationCycle = 1;
    private static int rotationCyclesTarget = DEFAULT_ROTATION_CYCLES;
    private static int maxMinutesPerAccountRun = DEFAULT_MAX_MINUTES_PER_ACCOUNT;
    private static int maxConsecutiveFailuresRun = DEFAULT_MAX_CONSECUTIVE_FAILURES;
    private static int consecutiveFailures;
    private static int restarts;
    private static long phaseWall;
    private static long phaseElapsed = -1L;
    private static int phaseBoot = -1;
    private static long savedPlayElapsed;
    private static final List<String> order = new ArrayList<>();
    private static final List<String> results = new ArrayList<>();
    private static final List<String> events = new ArrayList<>();

    // Process-local state.
    private static volatile boolean busyFlag;
    private static volatile boolean pendingAmoledFlag;
    private static boolean launchChecked;
    private static boolean startedHere;
    private static boolean playTimeReached;
    private static long lastTick;
    private static long lastResumeRetryAt;
    private static long mapShownAt;
    private static long activePlayStartedAt = -1L;
    private static long lastPlayCheckpointAt = -1L;
    private static long visitStartedWall;
    private static long resumeWaitingSince = -1L;
    private static int visitRestarts;
    private static boolean recoveringVisit;
    private static volatile String visitScope = "";
    private static volatile String visitProfile = "";
    private static long playTimeReachedAt = -1L;
    private static boolean cooldownLogged;
    private static int bootCount = -1;

    private static SharedPreferences prefs() {
        return AccountSwitcher.runStore(PREFS);
    }

    // --- Configuration (device-wide, shared across all accounts) ---

    static boolean switchedOn() {
        SharedPreferences p = prefs();
        return p != null && p.getBoolean("enabled", false);
    }

    static void setSwitchedOn(boolean on) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putBoolean("enabled", on).commit();
    }

    static List<String> selectedIds() {
        SharedPreferences p = prefs();
        List<String> saved = p == null ? Collections.emptyList() : splitIds(p.getString("selected", ""));
        List<AccountProfileStore.Profile> available = availableAccounts();
        List<String> out = new ArrayList<>();
        // Preserve user-configured order, filtering to currently usable accounts.
        for (String id : saved) {
            for (AccountProfileStore.Profile a : available) {
                if (a.id.equals(id)) {
                    out.add(id);
                    break;
                }
            }
        }
        return out;
    }

    static void setSelectedIds(List<String> ids) {
        SharedPreferences p = prefs();
        if (p == null) return;
        List<String> clean = new ArrayList<>();
        if (ids != null) {
            for (String id : ids) {
                if (id != null && !id.trim().isEmpty() && !clean.contains(id.trim())) {
                    clean.add(id.trim());
                }
            }
        }
        p.edit().putString("selected", String.join(",", clean)).commit();
    }

    /** Moves the selected account at {@code from} to {@code to} and persists the rotation order. */
    static void moveSelected(int from, int to) {
        List<String> list = selectedIds();
        if (from < 0 || from >= list.size() || to < 0 || to >= list.size() || from == to) return;
        String item = list.remove(from);
        list.add(to, item);
        setSelectedIds(list);
    }

    static int switchTrigger() {
        SharedPreferences p = prefs();
        return validTrigger(p == null ? DEFAULT_SWITCH_TRIGGER : p.getInt("switchTrigger", DEFAULT_SWITCH_TRIGGER));
    }

    static void setSwitchTrigger(int trigger) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putInt("switchTrigger", validTrigger(trigger)).commit();
    }

    static int validTrigger(int trigger) {
        if (trigger == TRIGGER_TIME || trigger == TRIGGER_COMPLETION || trigger == TRIGGER_BOTH) return trigger;
        return DEFAULT_SWITCH_TRIGGER;
    }

    static String triggerLabel(int trigger) {
        switch (validTrigger(trigger)) {
            case TRIGGER_TIME: return "Time only";
            case TRIGGER_COMPLETION: return "Completion only";
            default: return "Both (time + completion)";
        }
    }

    static int playMinutes() {
        SharedPreferences p = prefs();
        return validPlayMinutes(p == null ? DEFAULT_PLAY_MINUTES : p.getInt("playMinutes", DEFAULT_PLAY_MINUTES));
    }

    static void setPlayMinutes(int minutes) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putInt("playMinutes", validPlayMinutes(minutes)).commit();
    }

    static int validPlayMinutes(int minutes) {
        if (minutes < 1) return 1;
        return Math.min(minutes, MAX_PLAY_MINUTES);
    }

    static int rotationCycles() {
        SharedPreferences p = prefs();
        return validCycles(p == null ? DEFAULT_ROTATION_CYCLES : p.getInt("rotationCycles", DEFAULT_ROTATION_CYCLES));
    }

    static void setRotationCycles(int cycles) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putInt("rotationCycles", validCycles(cycles)).commit();
    }

    static int validCycles(int cycles) {
        if (cycles <= 0) return 0; // unlimited
        return Math.min(cycles, MAX_ROTATION_CYCLES);
    }

    static int cooldownMode() {
        SharedPreferences p = prefs();
        return p == null ? COOLDOWN_WAIT : (p.getInt("cooldownMode", COOLDOWN_WAIT) == COOLDOWN_SKIP ? COOLDOWN_SKIP : COOLDOWN_WAIT);
    }

    static void setCooldownMode(int mode) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putInt("cooldownMode", mode == COOLDOWN_SKIP ? COOLDOWN_SKIP : COOLDOWN_WAIT).commit();
    }

    static int maxMinutesPerAccount() {
        SharedPreferences p = prefs();
        return p == null ? DEFAULT_MAX_MINUTES_PER_ACCOUNT : Math.max(0, Math.min(MAX_PLAY_MINUTES, p.getInt("maxMinutesPerAccount", DEFAULT_MAX_MINUTES_PER_ACCOUNT)));
    }

    static void setMaxMinutesPerAccount(int minutes) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putInt("maxMinutesPerAccount", Math.max(0, Math.min(MAX_PLAY_MINUTES, minutes))).commit();
    }

    static int maxConsecutiveFailures() {
        SharedPreferences p = prefs();
        return p == null ? DEFAULT_MAX_CONSECUTIVE_FAILURES : Math.max(0, Math.min(20, p.getInt("maxConsecutiveFailures", DEFAULT_MAX_CONSECUTIVE_FAILURES)));
    }

    static void setMaxConsecutiveFailures(int limit) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putInt("maxConsecutiveFailures", Math.max(0, Math.min(20, limit))).commit();
    }

    /** Saved accounts that can be switched to without logging in (including the current account). */
    static List<AccountProfileStore.Profile> availableAccounts() {
        List<AccountProfileStore.Profile> out = new ArrayList<>();
        AccountProfileStore store = AccountProfiles.store();
        if (store == null) return out;
        String cur = AccountSwitcher.current();
        for (AccountProfileStore.Profile p : store.list()) {
            if (p.id.equals(cur) || AccountSwitcher.usable(p.id)) out.add(p);
        }
        return out;
    }

    /** True when the toggle is ON and at least two usable accounts (or one other account) are selected. */
    static boolean enabled() {
        if (!switchedOn()) return false;
        List<String> sel = selectedIds();
        if (sel.size() >= 2) return true;
        String cur = AccountSwitcher.current();
        return sel.size() == 1 && !sel.get(0).equals(cur);
    }

    static boolean running() {
        return busyFlag;
    }

    static boolean visitProfileVerified() {
        String profile = visitProfile;
        return !running() || !profile.isEmpty() && AccountProfiles.matchesAutomationIdentity(profile);
    }

    static String summaryText() {
        if (!switchedOn()) return "Off";
        List<String> sel = selectedIds();
        if (sel.isEmpty()) return "On · 0 accts";
        String cyc = rotationCycles() == 0 ? "∞" : (rotationCycles() + "x");
        return sel.size() + " accts · " + cyc;
    }

    static String statusText() {
        synchronized (LOCK) {
            load();
            if (!running) return lastMessage.isEmpty() ? "Ready" : lastMessage;
            String cycleLabel = rotationCyclesTarget == 0
                ? ("Cycle " + rotationCycle)
                : ("Cycle " + rotationCycle + "/" + rotationCyclesTarget);
            String slotLabel = order.isEmpty() ? "" : ("[" + (Math.min(index, order.size() - 1) + 1) + "/" + order.size() + "] ");
            return cycleLabel + " · " + slotLabel + lastMessage;
        }
    }

    /** Zero-allocation read-only check: true while waiting to reopen AMOLED stats after a rotation switch. */
    static boolean pendingReopenAmoled() {
        return busyFlag && pendingAmoledFlag;
    }

    /** Returns the one-use AMOLED checkpoint after a verified rotation handoff. */
    static String consumeReopenAmoled() {
        synchronized (LOCK) {
            if (!running || !pendingAmoledFlag) return null;
            pendingAmoledFlag = false;
            SharedPreferences p = prefs();
            if (p == null || !p.getBoolean(KEY_REOPEN_AMOLED, false)) return null;
            String checkpoint = p.getString(KEY_AMOLED_CHECKPOINT, "");
            p.edit().remove(KEY_REOPEN_AMOLED).remove(KEY_AMOLED_CHECKPOINT).commit();
            return checkpoint;
        }
    }

    static final class DashboardQueue {
        final List<String> ids;
        final int slot;
        final String phase, rule;
        final boolean hasNextCycle;

        DashboardQueue(List<String> ids, int slot, String phase, String rule, boolean hasNextCycle) {
            this.ids = ids;
            this.slot = slot;
            this.phase = phase;
            this.rule = rule;
            this.hasNextCycle = hasNextCycle;
        }
    }

    static DashboardQueue dashboardQueue() {
        synchronized (LOCK) {
            load();
            if (!running || order.isEmpty()) return null;
            return new DashboardQueue(new ArrayList<>(order), index, phase, triggerLabel(switchTriggerRun),
                    rotationCyclesTarget == 0 || rotationCycle < rotationCyclesTarget);
        }
    }

    /** Returns formatted current/prev/next rotation info for the AMOLED overlay, or empty when idle. */
    static String[] aodRotationSummary() {
        synchronized (LOCK) {
            load();
            if (!running || order.isEmpty()) return null;
            int n = order.size();
            int curIdx = Math.max(0, Math.min(index, n - 1));
            int prevIdx = (curIdx - 1 + n) % n;
            int nextIdx = (curIdx + 1) % n;
            long now = SystemClock.elapsedRealtime();
            String cycleLabel = rotationCyclesTarget == 0
                ? ("Cycle " + rotationCycle + " · " + (curIdx + 1) + "/" + n)
                : ("Cycle " + rotationCycle + "/" + rotationCyclesTarget + " · " + (curIdx + 1) + "/" + n);
            String currentTimer;
            if (PHASE_RUNNING.equals(phase)) {
                long played = currentActivePlayMsLocked(now);
                boolean timeEnabled = switchTriggerRun == TRIGGER_TIME || switchTriggerRun == TRIGGER_BOTH;
                String waitTag = " · waiting for ";
                int waitPos = lastMessage.indexOf(waitTag);
                if (lastMessage.startsWith("Waiting to resume")) {
                    currentTimer = formatClock(played) + " played · resuming";
                } else if (waitPos >= 0) {
                    currentTimer = formatClock(played) + " played · wait " + lastMessage.substring(waitPos + waitTag.length());
                } else if (timeEnabled && playTimeReached && switchTriggerRun == TRIGGER_BOTH) {
                    currentTimer = formatClock(played) + " played · finishing";
                } else if (timeEnabled) {
                    long budget = playMinutesRun * 60_000L;
                    long left = Math.max(0L, budget - played);
                    currentTimer = formatClock(played) + " played · " + formatClock(left) + " left";
                } else {
                    currentTimer = formatClock(played) + " played · until done";
                }
            } else {
                currentTimer = lastMessage.isEmpty() ? phase : lastMessage;
            }
            String prevLabel = profileLabel(order.get(prevIdx));
            String nextLabel = profileLabel(order.get(nextIdx));
            return new String[]{cycleLabel, currentTimer, prevLabel, nextLabel};
        }
    }

    static String recentEventsText(int maxLines) {
        synchronized (LOCK) {
            load();
            if (events.isEmpty()) return "No rotation events yet.";
            int start = Math.max(0, events.size() - Math.max(1, maxLines));
            StringBuilder sb = new StringBuilder();
            for (int i = start; i < events.size(); i++) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(events.get(i));
            }
            return sb.toString();
        }
    }

    static void clearEvents() {
        synchronized (LOCK) {
            load();
            events.clear();
            save();
        }
    }

    // --- Persistence ---

    private static void load() {
        if (loaded) return;
        SharedPreferences p = prefs();
        if (p == null) return;
        running = p.getBoolean("running", false);
        phase = p.getString("phase", PHASE_IDLE);
        homeId = p.getString("homeId", "");
        settingsSnapshot = p.getString("settingsSnapshot", "");
        lastMessage = p.getString("lastMessage", "");
        index = p.getInt("index", 0);
        cooldownMode = p.getInt("cooldownModeRun", COOLDOWN_WAIT);
        switchTriggerRun = validTrigger(p.getInt("switchTriggerRun", DEFAULT_SWITCH_TRIGGER));
        playMinutesRun = validPlayMinutes(p.getInt("playMinutesRun", DEFAULT_PLAY_MINUTES));
        rotationCycle = Math.max(1, p.getInt("rotationCycle", 1));
        rotationCyclesTarget = validCycles(p.getInt("rotationCyclesTarget", DEFAULT_ROTATION_CYCLES));
        maxMinutesPerAccountRun = Math.max(0, p.getInt("maxMinutesPerAccountRun", DEFAULT_MAX_MINUTES_PER_ACCOUNT));
        maxConsecutiveFailuresRun = Math.max(0, p.getInt("maxConsecutiveFailuresRun", DEFAULT_MAX_CONSECUTIVE_FAILURES));
        consecutiveFailures = Math.max(0, p.getInt("consecutiveFailures", 0));
        restarts = Math.max(0, p.getInt("restarts", 0));
        phaseWall = p.getLong("phaseWall", 0L);
        phaseElapsed = p.getLong("phaseElapsed", -1L);
        phaseBoot = p.getInt("phaseBoot", -1);
        savedPlayElapsed = Math.max(0L, p.getLong("savedPlayElapsed", 0L));
        playTimeReachedAt = p.getLong("playTimeReachedAt", -1L);
        playTimeReached = playTimeReachedAt >= 0L;
        visitScope = p.getString(KEY_VISIT_SCOPE, "");
        recoveringVisit = p.getBoolean("recoveringVisit", false);
        visitStartedWall = p.getLong("visitStartedWall", 0L);
        visitRestarts = p.getInt("visitRestarts", 0);
        android.app.Application app = Control.application();
        bootCount = app == null ? -1 : Settings.Global.getInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        order.clear();
        order.addAll(splitIds(p.getString("order", "")));
        results.clear();
        for (String line : p.getString("results", "").split("\n")) {
            if (!line.isEmpty()) recordResult(line);
        }
        events.clear();
        for (String line : p.getString("events", "").split("\n")) {
            if (!line.isEmpty()) events.add(line);
        }
        if (order.isEmpty()) running = false;
        loaded = true;
        busyFlag = running;
        pendingAmoledFlag = running && p.getBoolean(KEY_REOPEN_AMOLED, false);
    }

    private static boolean save() {
        busyFlag = running;
        SharedPreferences p = prefs();
        if (p == null) return false;
        return p.edit()
            .putBoolean("running", running)
            .putString("phase", phase)
            .putString("homeId", homeId)
            .putString("settingsSnapshot", settingsSnapshot)
            .putString("lastMessage", lastMessage)
            .putInt("index", index)
            .putInt("cooldownModeRun", cooldownMode)
            .putInt("switchTriggerRun", switchTriggerRun)
            .putInt("playMinutesRun", playMinutesRun)
            .putInt("rotationCycle", rotationCycle)
            .putInt("rotationCyclesTarget", rotationCyclesTarget)
            .putInt("maxMinutesPerAccountRun", maxMinutesPerAccountRun)
            .putInt("maxConsecutiveFailuresRun", maxConsecutiveFailuresRun)
            .putInt("consecutiveFailures", consecutiveFailures)
            .putInt("restarts", restarts)
            .putLong("phaseWall", phaseWall)
            .putLong("phaseElapsed", phaseElapsed)
            .putInt("phaseBoot", phaseBoot)
            .putLong("savedPlayElapsed", savedPlayElapsed)
            .putLong("playTimeReachedAt", playTimeReachedAt)
            .putString(KEY_VISIT_SCOPE, visitScope)
            .putBoolean("recoveringVisit", recoveringVisit)
            .putLong("visitStartedWall", visitStartedWall)
            .putInt("visitRestarts", visitRestarts)
            .putString("order", String.join(",", order))
            .putString("results", String.join("\n", results))
            .putString("events", String.join("\n", events))
            .commit();
    }

    /** Called by the activity runner on the main thread, including before starting game work. */
    static boolean checkpointVisit(Properties visit) {
        String scope = visitScope;
        if (scope.isEmpty()) return true;
        if (!visit.containsKey("position")) return false;
        SharedPreferences p = prefs();
        if (p == null) return false;
        visit.setProperty("scope", scope);
        String encoded = writeProperties(visit);
        return p.edit().putString(KEY_VISIT, encoded).commit();
    }

    private static Properties readVisit() {
        SharedPreferences p = prefs();
        if (p == null || visitScope.isEmpty()) return null;
        try {
            Properties visit = readProperties(p.getString(KEY_VISIT, ""));
            return visitScope.equals(visit.getProperty("scope")) ? visit : null;
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    private static void clearVisit() {
        visitScope = "";
        visitProfile = "";
        handoffPending = false;
        visitStartedWall = 0L;
        visitRestarts = 0;
        resumeWaitingSince = -1L;
        recoveringVisit = false;
        SharedPreferences p = prefs();
        if (p != null) p.edit().remove(KEY_VISIT).commit();
    }

    // --- Cold-launch handoff guard ---

    /** A valid managed launch can be recovered once if Android removes it before the visit starts. */
    static void onProcessLaunch(String handoff) {
        synchronized (LOCK) {
            if (launchChecked) return;
            SharedPreferences p = prefs();
            if (p == null) return;
            load();
            launchChecked = true;
            String expected = p.getString(KEY_HANDOFF, "");
            boolean savedOpen = p.getBoolean(KEY_REOPEN_AMOLED, false);
            String current = AccountSwitcher.current();
            String destination = switchDestination();
            long now = SystemClock.elapsedRealtime();
            boolean managedLaunch = running && !destination.isEmpty() && destination.equals(current)
                    && !expected.isEmpty() && expected.equals(handoff);
            boolean recovering = running && expected.isEmpty() && (handoff == null || handoff.isEmpty())
                    && canRecoverAccountHandoff(current, destination, p.getString(KEY_RECOVERY_PROFILE, ""),
                            p.getLong(KEY_RECOVERY_AT, -1L), now, p.getInt(KEY_RECOVERY_BOOT, -1), bootCount);
            SharedPreferences.Editor launch = removeHandoff(p.edit());
            if (managedLaunch && bootCount >= 0) {
                launch.putString(KEY_RECOVERY_PROFILE, current).putLong(KEY_RECOVERY_AT, now)
                        .putInt(KEY_RECOVERY_BOOT, bootCount);
            }
            boolean consumed = launch.commit();
            if (!running) {
                pendingAmoledFlag = false;
                if (savedOpen) p.edit().remove(KEY_REOPEN_AMOLED).remove(KEY_AMOLED_CHECKPOINT).commit();
                return;
            }
            if (consumed && (managedLaunch || recovering)) {
                // Keep running; normal tick will wait for verified sign-in and map readiness.
                busyFlag = true;
                pendingAmoledFlag = savedOpen;
                if (recovering) {
                    recordEvent(EV_SETTLE_WAIT, index, order.size(), "Recovered interrupted account relaunch");
                    save();
                }
                return;
            }
            running = false;
            pendingAmoledFlag = false;
            phase = PHASE_IDLE;
            clearVisit();
            lastMessage = "Stopped · app reopened";
            if (savedOpen) p.edit().remove(KEY_REOPEN_AMOLED).remove(KEY_AMOLED_CHECKPOINT).commit();
            recordEvent(EV_STOP, index, order.size(), "App reopened · waiting for Start");
            save();
        }
    }

    static boolean canRecoverAccountHandoff(String current, String destination, String recoveryProfile,
                                            long savedAt, long now, int savedBoot, int boot) {
        return !destination.isEmpty() && destination.equals(current) && destination.equals(recoveryProfile)
                && boot >= 0 && savedBoot == boot && savedAt >= 0L && now >= savedAt && now - savedAt < READY_MS;
    }

    private static SharedPreferences.Editor removeHandoff(SharedPreferences.Editor editor) {
        return editor.remove(KEY_HANDOFF).remove(KEY_RECOVERY_PROFILE).remove(KEY_RECOVERY_AT).remove(KEY_RECOVERY_BOOT);
    }

    private static boolean clearHandoff() {
        SharedPreferences p = prefs();
        return p == null || !p.contains(KEY_RECOVERY_PROFILE) && !p.contains(KEY_HANDOFF)
                || removeHandoff(p.edit()).commit();
    }

    /** Called right before {@link AccountRestartActivity#launch} to issue a one-use handoff token. */
    static String prepareAccountHandoff(String target) {
        synchronized (LOCK) {
            if (!running || target == null || target.isEmpty() || !target.equals(switchDestination())) return null;
            SharedPreferences p = prefs();
            if (p == null) return null;
            String token = UUID.randomUUID().toString();
            return removeHandoff(p.edit()).putString(KEY_HANDOFF, token).commit() ? token : null;
        }
    }

    private static String switchDestination() {
        if (PHASE_RETURNING.equals(phase)) return homeId;
        return (PHASE_SWITCHING.equals(phase) || PHASE_WAITING_READY.equals(phase))
                && index >= 0 && index < order.size() ? order.get(index) : "";
    }

    // --- Lifecycle control ---

    /**
     * Starts a cyclical AM rotation using the current device-wide Multi-account config and a frozen
     * snapshot of the current AM preferences. Returns null on success or a user-facing error message.
     */
    static String start() {
        if (!switchedOn()) return "Turn on Multi-account first.";
        if (!AccountProfiles.globalLocation()) return "Turn on Sync location in Accounts first.";
        if (!AccountSwitcher.ready()) return "Game not ready to switch accounts.";
        String cur = AccountSwitcher.current();
        if (cur == null || cur.isEmpty()) return "Wait for the current account to finish loading.";
        if (MultiAccount.running()) return "Stop the other multi-account run first.";

        List<String> chosen = selectedIds();
        if (chosen.size() < 2 && !(chosen.size() == 1 && !chosen.get(0).equals(cur))) {
            return "Select at least two accounts for rotation.";
        }
        for (String id : chosen) {
            if (!id.equals(cur) && !AccountSwitcher.usable(id)) {
                return "Sign in to " + profileLabel(id) + " once first.";
            }
        }

        int trigger = switchTrigger();
        boolean hasActivities = !AutomationManager.activities().isEmpty()
            || AutomationManager.get(AutomationManagerPreferences.Setting.AUTO_WALK) != 0;
        if (!hasActivities) {
            return "Add an activity first.";
        }

        // Freeze AM settings so every account runs the same configuration.
        Properties frozen = new Properties();
        AutomationManager.write(frozen);
        String snapshot = writeProperties(frozen);

        synchronized (LOCK) {
            load();
            if (running) return "Rotation is already running.";
            AmProfileStatsStore.resetAll();
            order.clear();
            order.addAll(chosen);
            homeId = order.get(0);
            settingsSnapshot = snapshot;
            results.clear();
            events.clear();
            index = order.contains(cur) ? order.indexOf(cur) : 0;
            cooldownMode = cooldownMode();
            switchTriggerRun = trigger;
            playMinutesRun = playMinutes();
            rotationCycle = 1;
            rotationCyclesTarget = rotationCycles();
            maxMinutesPerAccountRun = maxMinutesPerAccount();
            maxConsecutiveFailuresRun = maxConsecutiveFailures();
            consecutiveFailures = 0;
            clearVisit();
            savedPlayElapsed = 0L;
            playTimeReached = false;
            playTimeReachedAt = -1L;
            running = true;
            AccountSwitcher.cancel(OWNER);
            String first = order.get(index);
            if (first.equals(cur)) {
                enter(PHASE_WAITING_READY, "Starting on " + profileLabel(first));
            } else {
                enter(PHASE_SWITCHING, "Switching to " + profileLabel(first));
            }
            recordEvent(EV_START, index, order.size(),
                "trigger=" + triggerLabel(switchTriggerRun)
                    + " play=" + playMinutesRun + "m"
                    + " cycles=" + (rotationCyclesTarget == 0 ? "∞" : rotationCyclesTarget));
            save();
        }
        lastTick = 0L;
        return null;
    }

    /** Stops the rotation cleanly, cancelling any pending switch and clearing the handoff token. */
    static boolean stop() {
        boolean wasRunning;
        synchronized (LOCK) {
            load();
            wasRunning = running;
            if (wasRunning) {
                running = false;
                watchdogPending = false;
                phase = PHASE_IDLE;
                lastMessage = "Stopped";
                startedHere = false;
                activePlayStartedAt = -1L;
                lastPlayCheckpointAt = -1L;
                playTimeReached = false;
                playTimeReachedAt = -1L;
                clearVisit();
                AccountSwitcher.cancel(OWNER);
                pendingAmoledFlag = false;
                SharedPreferences p = prefs();
                if (p != null) removeHandoff(p.edit()).remove(KEY_REOPEN_AMOLED).remove(KEY_AMOLED_CHECKPOINT).commit();
                recordEvent(EV_STOP, index, order.size(), "Stopped by user");
                save();
            }
        }
        return wasRunning;
    }

    static void onPauseChanged(boolean paused) {
        synchronized (LOCK) {
            if (!running || !PHASE_RUNNING.equals(phase)) return;
            long now = SystemClock.elapsedRealtime();
            if (paused) {
                checkpointActivePlayLocked(now);
                activePlayStartedAt = -1L;
            } else if (activePlayStartedAt < 0L) {
                activePlayStartedAt = now;
                lastPlayCheckpointAt = now;
            }
        }
    }

    // --- Main tick (called from Control.tickAutomations) ---

    static void tick() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastTick < TICK_MS) return;
        lastTick = now;

        String switchTarget = null;
        boolean doRestart = false;
        boolean startRun = false;
        boolean resumeRun = false;
        boolean stopRun = false;
        String startSnapshot = "";
        Properties savedVisit = null;

        synchronized (LOCK) {
            load();
            if (!running || order.isEmpty()) return;

            long wall = System.currentTimeMillis();
            long inPhase = phaseElapsedMs(now, wall);
            String cur = AccountSwitcher.current();

            if (!AccountProfiles.globalLocation() && !PHASE_RUNNING.equals(phase)) {
                finishStoppedLocked("Stopped: Sync location is off", EV_FATAL);
                return;
            }

            switch (phase) {
                case PHASE_SWITCHING: {
                    String target = order.get(index);
                    if (AccountProfiles.matchesAutomationIdentity(target)) {
                        recordEvent(EV_SWITCH_SUCCESS, index, order.size(), "verified=" + profileLabel(target));
                        enter(PHASE_WAITING_READY, "Waiting for " + profileLabel(target));
                        save();
                        return;
                    }
                    if (inPhase > SWITCH_MS) {
                        recordEvent(EV_SWITCH_TIMEOUT, index, order.size(), "target=" + profileLabel(target));
                        failVisitLocked("switch timeout", wall, now);
                        return;
                    }
                    if (cur.equals(target)) {
                        lastMessage = "Verifying " + profileLabel(target);
                        return;
                    }
                    switchTarget = target;
                    break;
                }
                case PHASE_WAITING_READY: {
                    String target = order.get(index);
                    if (!cur.equals(target)) {
                        enter(PHASE_SWITCHING, "Switching to " + profileLabel(target));
                        save();
                        return;
                    }
                    if (!AccountSwitcher.ready() || !Control.automationReady() || !Control.vgpReady()) {
                        if (inPhase > READY_MS) {
                            recordEvent(EV_READY_TIMEOUT, index, order.size(), profileLabel(target));
                            failVisitLocked("game not ready", wall, now);
                        } else {
                            lastMessage = "Waiting for " + profileLabel(target);
                        }
                        return;
                    }
                    if (!AccountProfiles.matchesAutomationIdentity(target)) {
                        if (inPhase > READY_MS) failVisitLocked("account could not be verified", wall, now);
                        else lastMessage = "Verifying " + profileLabel(target);
                        return;
                    }
                    if (!Control.mapShown()) {
                        if (mapShownAt == 0L) mapShownAt = now;
                        if (now - mapShownAt < LOAD_MS) {
                            lastMessage = "Loading map for " + profileLabel(target);
                            return;
                        }
                        if (restarts >= MAX_RESTARTS || Control.accountActivity() == null) {
                            recordEvent(EV_SKIP, index, order.size(), "stuck loading: " + profileLabel(target));
                            failVisitLocked("stuck loading", wall, now);
                            return;
                        }
                        restarts++;
                        mapShownAt = 0L;
                        phaseWall = wall;
                        phaseElapsed = now;
                        phaseBoot = bootCount;
                        lastMessage = "Restarting game for " + profileLabel(target);
                        recordEvent(EV_STUCK_RESTART, index, order.size(), "#" + restarts);
                        if (save()) doRestart = true;
                        else failVisitLocked("restart progress could not be saved", wall, now);
                        break;
                    }
                    if (mapShownAt == 0L) {
                        mapShownAt = now;
                        recordEvent(EV_SETTLE_WAIT, index, order.size(), profileLabel(target));
                        save();
                        return;
                    }
                    if (now - mapShownAt < POST_SWITCH_SETTLE_MS) {
                        lastMessage = "Settling " + profileLabel(target);
                        return;
                    }
                    long cooldown = Cooldown.remaining();
                    if (cooldown > 0L) {
                        if (cooldownMode == COOLDOWN_SKIP) {
                            recordEvent(EV_COOLDOWN_SKIP, index, order.size(), formatClock(cooldown));
                            recordEvent(EV_SKIP, index, order.size(), profileLabel(target) + " cooldown");
                            recordResult(profileLabel(target) + ": skipped (cooldown " + formatClock(cooldown) + ")");
                            advanceLocked(cur);
                            return;
                        }
                        if (!cooldownLogged) {
                            cooldownLogged = true;
                            recordEvent(EV_COOLDOWN_WAIT, index, order.size(), formatClock(cooldown));
                            save();
                        }
                        lastMessage = "Cooldown " + formatClock(cooldown) + " on " + profileLabel(target);
                        return;
                    }
                    // A later ordinary launch must never replay work from a visit that may have started.
                    if (!clearHandoff()) {
                        failVisitLocked("could not clear account handoff", wall, now);
                        return;
                    }
                    if (recoveringVisit) {
                        savedVisit = readVisit();
                        if (savedVisit == null) {
                            failVisitLocked("activity checkpoint did not match this visit", wall, now);
                            return;
                        }
                    } else {
                        visitScope = UUID.randomUUID().toString();
                    }
                    visitProfile = target;
                    startRun = true;
                    startSnapshot = settingsSnapshot;
                    break;
                }
                case PHASE_RUNNING: {
                    if (!startedHere) {
                        recordEvent(EV_RUN_FAILED, index, order.size(), "interrupted");
                        failVisitLocked("interrupted", wall, now);
                        return;
                    }
                    if (!visitProfileVerified()) {
                        lastMessage = "Verifying " + profileLabel(order.get(index));
                        return;
                    }
                    if (AutomationManager.interruptedActivityReview()) {
                        if (activePlayStartedAt >= 0L) {
                            checkpointActivePlayLocked(now);
                            activePlayStartedAt = -1L;
                            save();
                        }
                        lastMessage = profileLabel(cur) + " · review the interrupted activity";
                        return;
                    }
                    if (AutomationManager.raidJoinRefusedForRotation()) {
                        if (AutomationManager.paused()) return;
                        String hold = watchdogHoldReason(switchHoldReason(),
                                AccountProfiles.matchesAutomationIdentity(order.get(index)) && Control.clearAutomationMap());
                        if (!hold.isEmpty()) {
                            lastMessage = profileLabel(cur) + " · waiting for " + hold;
                            return;
                        }
                        String reason = "Couldn't join the raid group (36)";
                        recordEvent(EV_SKIP, index, order.size(), reason);
                        recordResult(profileLabel(order.get(index)) + ": skipped (" + reason + ")");
                        stopRun = true;
                        advanceLocked(cur);
                        break;
                    }
                    long visitElapsed = visitStartedWall > 0L ? Math.max(inPhase, wall - visitStartedWall) : inPhase;
                    if (AutomationManager.active() && (watchdogPending
                            || maxMinutesPerAccountRun > 0 && visitElapsed > maxMinutesPerAccountRun * 60_000L)) {
                        if (!watchdogPending) {
                            watchdogPending = true;
                            recordEvent(EV_WATCHDOG, index, order.size(), maxMinutesPerAccountRun + "m reached");
                            AutomationManager.stopOwnedBattlesForHandoff();
                        }
                        String hold = watchdogHoldReason(switchHoldReason(),
                                AccountProfiles.matchesAutomationIdentity(order.get(index)) && Control.clearAutomationMap());
                        if (!hold.isEmpty()) {
                            lastMessage = profileLabel(cur) + " · waiting for " + hold;
                            return;
                        }
                        recordResult(profileLabel(order.get(index)) + ": watchdog");
                        stopRun = true;
                        advanceLocked(cur);
                        break;
                    }
                    // Auto-resume after transient backgrounding (e.g. phone call) or adapter heartbeat recovery.
                    if (!AutomationManager.active()) {
                        if (activePlayStartedAt >= 0L) {
                            checkpointActivePlayLocked(now);
                            activePlayStartedAt = -1L;
                            save();
                        }
                        if (resumeWaitingSince < 0) resumeWaitingSince = now;
                        boolean verified = AccountProfiles.matchesAutomationIdentity(order.get(index));
                        long resumeWait = now - resumeWaitingSince;
                        if (resumeWait < READY_MS && verified && Control.automationReady() && Control.vgpReady() && Control.mapShown()
                                && Control.clearAutomationMap()
                                && now - lastResumeRetryAt >= 2_500L) {
                            lastResumeRetryAt = now;
                            resumeRun = true;
                            startSnapshot = settingsSnapshot;
                            break;
                        }
                        if (resumeWait >= READY_MS && Control.accountActivity() != null) {
                            if (!verified || !switchHoldReason().isEmpty()) {
                                lastMessage = "Waiting for a verified profile and drained controllers";
                                return;
                            }
                            if (visitRestarts >= MAX_RESTARTS) {
                                stopRun = true;
                                failVisitLocked("resume restart limit reached", wall, now);
                                break;
                            }
                            Properties checkpoint = AutomationManager.hasVisitProgress()
                                ? AutomationManager.visitCheckpoint() : readVisit();
                            if (checkpoint != null) checkpoint.setProperty("visitedRoutes", Control.routeSessionVisited());
                            if (checkpoint == null || !checkpointVisit(checkpoint)) {
                                finishStoppedLocked("Stopped: activity progress could not be saved", EV_FATAL);
                                stopRun = true;
                                break;
                            }
                            visitRestarts++;
                            recoveringVisit = true;
                            enter(PHASE_WAITING_READY, "Restarting to resume " + profileLabel(cur));
                            recordEvent(EV_STUCK_RESTART, index, order.size(), "Resuming visit #" + visitRestarts);
                            if (save()) doRestart = true;
                            else {
                                finishStoppedLocked("Stopped: restart progress could not be saved", EV_FATAL);
                                stopRun = true;
                            }
                            break;
                        }
                        lastMessage = "Waiting to resume " + profileLabel(cur);
                        return;
                    }
                    resumeWaitingSince = -1L;
                    // Track active (unpaused) play time.
                    if (!AutomationManager.paused()) {
                        if (activePlayStartedAt < 0L) {
                            activePlayStartedAt = now;
                            lastPlayCheckpointAt = now;
                        } else if (now - lastPlayCheckpointAt >= PLAY_CHECKPOINT_MS) {
                            checkpointActivePlayLocked(now);
                            save();
                        }
                    } else if (activePlayStartedAt >= 0L) {
                        checkpointActivePlayLocked(now);
                        activePlayStartedAt = -1L;
                        save();
                    }

                    long playedMs = currentActivePlayMsLocked(now);
                    long budgetMs = playMinutesRun * 60_000L;
                    boolean timeEnabled = switchTriggerRun == TRIGGER_TIME || switchTriggerRun == TRIGGER_BOTH;
                    boolean compEnabled = switchTriggerRun == TRIGGER_COMPLETION || switchTriggerRun == TRIGGER_BOTH;

                    if (timeEnabled && !playTimeReached && playedMs >= budgetMs) {
                        playTimeReached = true;
                        playTimeReachedAt = now;
                        recordEvent(EV_PLAY_TIME_DONE, index, order.size(), playMinutesRun + "m elapsed");
                        save();
                    }

                    AutomationManagerVisit.Outcome outcome = AutomationManager.planOutcome();
                    boolean planEnded = outcome != null;
                    String planReason = outcome == AutomationManagerVisit.Outcome.COMPLETE
                        ? "activities completed" : "activities ended";

                    boolean shouldSwitch = false;
                    String doneReason = "";
                    if (switchTriggerRun == TRIGGER_TIME) {
                        if (playTimeReached) {
                            shouldSwitch = true;
                            doneReason = "play time " + playMinutesRun + "m";
                        }
                    } else if (switchTriggerRun == TRIGGER_COMPLETION) {
                        if (planEnded) {
                            shouldSwitch = true;
                            doneReason = planReason;
                        }
                    } else { // TRIGGER_BOTH
                        if (playTimeReached && planEnded) {
                            shouldSwitch = true;
                            doneReason = "time + " + planReason;
                        } else if (playTimeReached && playTimeReachedAt >= 0L
                                && now - playTimeReachedAt >= TIMED_ACTIVITY_GRACE_MS) {
                            shouldSwitch = true;
                            doneReason = "time + grace expired";
                        }
                    }

                    if (shouldSwitch) {
                        handoffPending = true;
                        String hold = watchdogHoldReason(switchHoldReason(),
                            AccountProfiles.matchesAutomationIdentity(order.get(index)) && Control.clearAutomationMap());
                        if (!hold.isEmpty()) {
                            lastMessage = profileLabel(cur) + " · waiting for " + hold;
                            break;
                        }
                        boolean completed = outcome == AutomationManagerVisit.Outcome.COMPLETE
                            || switchTriggerRun == TRIGGER_TIME && outcome == null;
                        boolean skipped = outcome == AutomationManagerVisit.Outcome.SKIPPED;
                        if (!completed && !skipped) {
                            String failure = outcome == null ? "Activity grace expired" : AutomationManager.planOutcomeReason();
                            if (failure.isEmpty()) failure = "Activities did not complete";
                            recordEvent(EV_RUN_FAILED, index, order.size(), failure);
                            stopRun = true;
                            failVisitLocked(failure, wall, now);
                            break;
                        }
                        String doneId = order.get(index);
                        String doneLabel = profileLabel(doneId);
                        if (completed) {
                            consecutiveFailures = 0;
                            AmProfileStatsStore.recordCompletedRun(doneId, doneLabel);
                            recordEvent(EV_ACTIVITY_DONE, index, order.size(), doneReason);
                            recordResult(doneLabel + ": " + doneReason);
                        } else {
                            String reason = AutomationManager.planOutcomeReason();
                            recordEvent(EV_SKIP, index, order.size(), reason);
                            recordResult(doneLabel + ": skipped (" + reason + ")");
                        }
                        stopRun = true;
                        advanceLocked(cur);
                        break;
                    }

                    if (timeEnabled) {
                        long remaining = Math.max(0L, budgetMs - playedMs);
                        lastMessage = playTimeReached && compEnabled
                            ? (profileLabel(cur) + " · finishing activity")
                            : (profileLabel(cur) + " · " + formatClock(remaining) + " left");
                    } else {
                        lastMessage = profileLabel(cur) + " · waiting for completion";
                    }
                    return;
                }
                case PHASE_RETURNING: {
                    if (AccountProfiles.matchesAutomationIdentity(homeId)) {
                        recordEvent(EV_SWITCH_SUCCESS, -1, order.size(), "home=" + profileLabel(homeId));
                        recordEvent(EV_COMPLETE, -1, order.size(), "Rotation complete");
                        finishStoppedLocked("Done: returned to " + profileLabel(homeId), null);
                        return;
                    }
                    if (inPhase > SWITCH_MS) {
                        finishStoppedLocked("Couldn't return to " + profileLabel(homeId), EV_FATAL);
                        return;
                    }
                    if (cur.equals(homeId)) {
                        lastMessage = "Verifying " + profileLabel(homeId);
                        return;
                    }
                    switchTarget = homeId;
                    break;
                }
                default:
                    finishStoppedLocked("Stopped", EV_STOP);
                    return;
            }
        }

        if (stopRun) {
            Control.stopAutomationManagerVisit();
            return;
        }
        if (doRestart) {
            String handoff = prepareAccountHandoff(AccountSwitcher.current());
            if (handoff == null || !AccountRestartActivity.launch(Control.accountActivity(), false, handoff)) {
                synchronized (LOCK) {
                    if (running) failVisitLocked("restart failed", System.currentTimeMillis(), SystemClock.elapsedRealtime());
                }
            }
            return;
        }
        if (resumeRun) {
            if (!AutomationManager.hasVisitProgress()) {
                Properties checkpoint = readVisit();
                try {
                    if (checkpoint == null) throw new IllegalArgumentException("Missing activity checkpoint");
                    AutomationManager.load(readProperties(startSnapshot));
                    AutomationManager.restoreVisit(checkpoint, visitProfile);
                } catch (IllegalArgumentException invalid) {
                    synchronized (LOCK) {
                        finishStoppedLocked("Stopped: invalid saved activity progress", EV_FATAL);
                    }
                    Control.stopAutomationManagerVisit();
                    return;
                }
            }
            String err = Control.resumeAutomationManagerSingle();
            if (err == null) {
                synchronized (LOCK) {
                    if (running && PHASE_RUNNING.equals(phase)) {
                        long resumedAt = SystemClock.elapsedRealtime();
                        activePlayStartedAt = AutomationManager.paused() ? -1L : resumedAt;
                        resumeWaitingSince = -1L;
                        lastPlayCheckpointAt = resumedAt;
                        lastMessage = profileLabel(AccountSwitcher.current()) + " running";
                        recordEvent(EV_RUN_START, index, order.size(), "resumed " + profileLabel(AccountSwitcher.current()));
                        save();
                    }
                }
            }
            return;
        }
        if (startRun) {
            Properties p = readProperties(startSnapshot);
            AutomationManager.load(p);
            String err;
            try {
                if (savedVisit != null) {
                    AutomationManager.restoreVisit(savedVisit, visitProfile);
                    Control.restoreRouteSessionVisited(savedVisit.getProperty("visitedRoutes", ""));
                }
                err = savedVisit == null ? Control.startAutomationManagerSingle() : Control.resumeAutomationManagerSingle();
            } catch (IllegalArgumentException invalid) {
                err = "Invalid saved activity progress";
            }
            synchronized (LOCK) {
                if (!running || !PHASE_WAITING_READY.equals(phase)) {
                    if (err == null) {
                        AutomationManager.setActive(false);
                        AutoWalkDynamic.stopManaged();
                    }
                    return;
                }
                if (err != null) {
                    recordEvent(EV_RUN_FAILED, index, order.size(), err);
                    failVisitLocked(err, System.currentTimeMillis(), SystemClock.elapsedRealtime());
                    return;
                }
                if (savedVisit == null) {
                    savedPlayElapsed = 0L;
                    visitStartedWall = System.currentTimeMillis();
                    playTimeReached = false;
                    playTimeReachedAt = -1L;
                }
                recoveringVisit = false;
                activePlayStartedAt = AutomationManager.paused() ? -1L : SystemClock.elapsedRealtime();
                lastPlayCheckpointAt = activePlayStartedAt;
                enter(PHASE_RUNNING, profileLabel(AccountSwitcher.current()) + " running");
                startedHere = true;
                recordEvent(EV_RUN_START, index, order.size(), profileLabel(AccountSwitcher.current()));
                save();
            }
            return;
        }
        if (switchTarget != null) {
            performSwitch(switchTarget);
        }
    }

    private static void performSwitch(String targetId) {
        if (AccountSwitcher.pending(OWNER)) {
            AccountSwitcher.tick();
            synchronized (LOCK) {
                lastMessage = "Switching to " + profileLabel(targetId);
            }
            return;
        }
        if (!AccountSwitcher.ready()) {
            synchronized (LOCK) {
                lastMessage = "Waiting to switch to " + profileLabel(targetId);
            }
            return;
        }
        Control.saveState();
        synchronized (LOCK) {
            boolean reopenAmoled = Control.amoledStatsVisible() && SessionStats.amoledOpen();
            pendingAmoledFlag = reopenAmoled;
            SharedPreferences p = prefs();
            if (p != null) {
                SharedPreferences.Editor editor = p.edit().putBoolean(KEY_REOPEN_AMOLED, reopenAmoled);
                if (reopenAmoled) editor.putString(KEY_AMOLED_CHECKPOINT,
                        SessionStats.amoledCheckpoint(SystemClock.elapsedRealtime()));
                else editor.remove(KEY_AMOLED_CHECKPOINT);
                editor.commit();
            }
            recordEvent(EV_SAVE_DRAIN, index, order.size(), "drained state" + (reopenAmoled ? " · amoled" : ""));
            recordEvent(EV_SWITCH_ATTEMPT, index, order.size(), "target=" + profileLabel(targetId));
            lastMessage = "Switching to " + profileLabel(targetId);
            save();
        }
        boolean accepted = AccountSwitcher.request(OWNER, targetId);
        if (!accepted) {
            synchronized (LOCK) {
                recordEvent(EV_SWITCH_FAILED, index, order.size(), "refused=" + profileLabel(targetId));
                if (PHASE_RETURNING.equals(phase)) {
                    finishStoppedLocked("Couldn't switch back to " + profileLabel(homeId), EV_FATAL);
                } else {
                    failVisitLocked("switch refused", System.currentTimeMillis(), SystemClock.elapsedRealtime());
                }
            }
        }
    }

    private static void failVisitLocked(String reason, long wall, long now) {
        consecutiveFailures++;
        recordResult(profileLabel(order.get(index)) + ": failed (" + reason + ")");
        if (maxConsecutiveFailuresRun > 0 && consecutiveFailures >= maxConsecutiveFailuresRun) {
            recordEvent(EV_CIRCUIT_BREAKER, index, order.size(), consecutiveFailures + " consecutive failures");
            finishStoppedLocked("Stopped: " + consecutiveFailures + " consecutive failures", EV_FATAL);
            return;
        }
        advanceLocked(AccountSwitcher.current());
    }

    private static void advanceLocked(String currentId) {
        clearHandoff();
        clearVisit();
        index++;
        savedPlayElapsed = 0L;
        activePlayStartedAt = -1L;
        lastPlayCheckpointAt = -1L;
        playTimeReached = false;
        playTimeReachedAt = -1L;
        if (index >= order.size()) {
            recordEvent(EV_CYCLE_DONE, index - 1, order.size(), "cycle=" + rotationCycle);
            if (rotationCyclesTarget == 0 || rotationCycle < rotationCyclesTarget) {
                rotationCycle++;
                index = 0;
                enter(PHASE_SWITCHING, "Next cycle · " + profileLabel(order.get(0)));
                save();
                return;
            }
            recordEvent(EV_RETURN_TO_FIRST, -1, order.size(), "home=" + profileLabel(homeId));
            if (AccountProfiles.matchesAutomationIdentity(homeId)) {
                recordEvent(EV_COMPLETE, -1, order.size(), "Rotation complete");
                finishStoppedLocked("Done: " + rotationCycle + " cycle(s)", null);
            } else {
                enter(PHASE_RETURNING, "Returning to " + profileLabel(homeId));
                save();
            }
        } else {
            enter(PHASE_SWITCHING, "Next: " + profileLabel(order.get(index)));
            save();
        }
    }

    private static void finishStoppedLocked(String message, String eventStage) {
        running = false;
        watchdogPending = false;
        phase = PHASE_IDLE;
        lastMessage = message;
        startedHere = false;
        activePlayStartedAt = -1L;
        lastPlayCheckpointAt = -1L;
        playTimeReached = false;
        playTimeReachedAt = -1L;
        AccountSwitcher.cancel(OWNER);
        clearHandoff();
        clearVisit();
        if (eventStage != null) recordEvent(eventStage, index, order.size(), message);
        save();
    }

    private static void enter(String next, String message) {
        phase = next;
        watchdogPending = false;
        lastMessage = message;
        phaseWall = System.currentTimeMillis();
        phaseElapsed = SystemClock.elapsedRealtime();
        phaseBoot = bootCount;
        mapShownAt = 0L;
        restarts = 0;
        startedHere = false;
        cooldownLogged = false;
    }

    private static long phaseElapsedMs(long nowElapsed, long nowWall) {
        if (phaseElapsed >= 0L && bootCount >= 0 && phaseBoot == bootCount && nowElapsed >= phaseElapsed) {
            return nowElapsed - phaseElapsed;
        }
        return phaseWall > 0L ? Math.max(0L, nowWall - phaseWall) : 0L;
    }

    private static void checkpointActivePlayLocked(long now) {
        if (activePlayStartedAt >= 0L && now >= activePlayStartedAt) {
            savedPlayElapsed += (now - activePlayStartedAt);
            activePlayStartedAt = now;
            lastPlayCheckpointAt = now;
        }
    }

    private static long currentActivePlayMsLocked(long now) {
        long extra = (activePlayStartedAt >= 0L && !AutomationManager.paused() && now >= activePlayStartedAt)
            ? (now - activePlayStartedAt) : 0L;
        return savedPlayElapsed + extra;
    }

    private static void recordResult(String result) {
        results.add(result);
        while (results.size() > MAX_LOG_LINES) results.remove(0);
    }

    private static void recordEvent(String stage, int acctIdx, int total, String detail) {
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String slot = acctIdx >= 0 && total > 0 ? ("[" + (acctIdx + 1) + "/" + total + "] ") : "";
        String line = ts + " " + stage + " " + slot + (detail == null ? "" : detail);
        events.add(line);
        while (events.size() > MAX_LOG_LINES) events.remove(0);
        Control.event("am-multi", stage + " " + slot + (detail == null ? "" : detail));
    }

    private static String profileLabel(String id) {
        AccountProfileStore.Profile p = AccountSwitcher.profile(id);
        if (p == null) return "Account";
        return p.trainer != null && !p.trainer.isEmpty() ? p.trainer : p.label;
    }

    private static String switchHoldReason() {
        if (EzDailies.incenseActive() || OneShotAutomation.incenseRunning()) return "Daily Incense";
        if (EzDailies.running()) return "EZ Dailies";
        if (GiftBatchSettings.running()) return "gifts";
        if (ShundoSniper.active()) return "Shiny Sniper";
        if (Control.gameRoutesRunning()) return "Auto Route";
        if (AutoRaid.running()) return "Auto-Raid";
        if (AutoMax.running()) return "Auto Max";
        if (AutoRocket.running()) return "Auto Rocket";
        if (AutoGym.running()) return "Auto Gym";
        if (Control.catchScreenVisible()) return "open encounter";
        if (AutomationManager.pendingRaidReview() != null || AutoRaid.rotationNeedsReview()) return "raid review";
        if (AutomationManager.interruptedActivityReview()) return "activity review";
        if (AutomationManager.gymNeedsReview() || watchdogPending && (AutoMax.rotationNeedsReview()
                || AutoRocket.rotationNeedsReview() || AutoGym.rotationNeedsReview()))
            return "battle review (stop rotation to continue manually)";
        String boost = Control.activeBoostHoldReason();
        return boost == null ? "" : boost;
    }

    static String watchdogHoldReason(String hold, boolean clearMap) {
        if (!hold.isEmpty()) return hold;
        return clearMap ? "" : "a clear game map";
    }

    private static String formatClock(long ms) {
        long s = (ms + 999L) / 1000L;
        return (s / 60L) + ":" + String.format(Locale.US, "%02d", s % 60L);
    }

    private static List<String> splitIds(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String id : raw.split(",")) {
            String trimmed = id.trim();
            if (!trimmed.isEmpty() && !out.contains(trimmed)) out.add(trimmed);
        }
        return out;
    }

    static String writeProperties(Properties p) {
        StringWriter w = new StringWriter();
        try { p.store(w, null); }
        catch (IOException impossible) { throw new IllegalStateException(impossible); }
        return w.toString();
    }

    static Properties readProperties(String raw) {
        Properties p = new Properties();
        try { p.load(new StringReader(raw == null ? "" : raw)); }
        catch (IOException impossible) { throw new IllegalStateException(impossible); }
        return p;
    }

    /**
     * Pure-Java decision engine used by host unit tests to verify cyclical transitions,
     * switch triggers, cycle limits, cooldown handling, watchdog, and circuit breaker
     * without requiring Android runtime or cold process restarts.
     */
    static final class LifecycleStateMachine {
        final List<String> order;
        final String homeId;
        final int switchTrigger;
        final long playBudgetMs;
        final int rotationCyclesTarget; // 0 = unlimited
        final int cooldownMode;
        final long maxAccountMs;
        final int maxConsecutiveFailures;

        String phase;
        int index;
        int rotationCycle = 1;
        int consecutiveFailures;
        int restarts;
        long phaseStartedMs;
        long mapShownMs = -1L;
        long activePlayMs;
        long lastTickMs;
        boolean playTimeReached;
        long playTimeReachedMs = -1L;
        boolean startedHere;
        final List<String> results = new ArrayList<>();
        final List<String> log = new ArrayList<>();

        LifecycleStateMachine(List<String> order, String currentId, int switchTrigger,
                              long playBudgetMs, int rotationCyclesTarget, int cooldownMode,
                              long maxAccountMs, int maxConsecutiveFailures, long nowMs) {
            if (order == null || order.isEmpty()) throw new IllegalArgumentException("Empty account order");
            this.order = new ArrayList<>(order);
            this.homeId = this.order.get(0);
            this.switchTrigger = validTrigger(switchTrigger);
            this.playBudgetMs = Math.max(0L, playBudgetMs);
            this.rotationCyclesTarget = validCycles(rotationCyclesTarget);
            this.cooldownMode = cooldownMode == COOLDOWN_SKIP ? COOLDOWN_SKIP : COOLDOWN_WAIT;
            this.maxAccountMs = Math.max(0L, maxAccountMs);
            this.maxConsecutiveFailures = Math.max(0, maxConsecutiveFailures);
            this.index = this.order.contains(currentId) ? this.order.indexOf(currentId) : 0;
            this.phase = this.order.get(index).equals(currentId) ? PHASE_WAITING_READY : PHASE_SWITCHING;
            this.phaseStartedMs = nowMs;
            this.lastTickMs = nowMs;
            log.add(EV_START + " " + index);
        }

        void tick(long nowMs, String currentId, boolean switcherReady, boolean accountReady,
                  boolean mapShown, long cooldownMs, boolean paused, boolean activityDone,
                  boolean runFailed) {
            long dt = Math.max(0L, nowMs - lastTickMs);
            lastTickMs = nowMs;
            long elapsed = nowMs - phaseStartedMs;

            if (PHASE_SWITCHING.equals(phase)) {
                String target = order.get(index);
                if (target.equals(currentId)) {
                    log.add(EV_SWITCH_SUCCESS + " " + index);
                    enter(PHASE_WAITING_READY, nowMs);
                } else if (elapsed > SWITCH_MS) {
                    log.add(EV_SWITCH_TIMEOUT + " " + index);
                    failVisit(nowMs, currentId, "switch timeout");
                } else if (switcherReady) {
                    log.add(EV_SWITCH_ATTEMPT + " " + index);
                }
            } else if (PHASE_WAITING_READY.equals(phase)) {
                String target = order.get(index);
                if (!target.equals(currentId)) {
                    enter(PHASE_SWITCHING, nowMs);
                } else if (!accountReady) {
                    if (elapsed > READY_MS) {
                        log.add(EV_READY_TIMEOUT + " " + index);
                        failVisit(nowMs, currentId, "ready timeout");
                    }
                } else if (!mapShown) {
                    if (elapsed > LOAD_MS) {
                        if (restarts >= MAX_RESTARTS) {
                            log.add(EV_SKIP + " " + index);
                            failVisit(nowMs, currentId, "stuck loading");
                        } else {
                            restarts++;
                            phaseStartedMs = nowMs;
                            log.add(EV_STUCK_RESTART + " " + index + " #" + restarts);
                        }
                    }
                } else if (mapShownMs < 0L) {
                    mapShownMs = nowMs;
                    log.add(EV_SETTLE_WAIT + " " + index);
                } else if (nowMs - mapShownMs < POST_SWITCH_SETTLE_MS) {
                    // waiting for post-switch settle
                } else if (cooldownMs > 0L) {
                    if (cooldownMode == COOLDOWN_SKIP) {
                        log.add(EV_COOLDOWN_SKIP + " " + index);
                        log.add(EV_SKIP + " " + index);
                        results.add(target + ": skipped (cooldown)");
                        advance(nowMs, currentId);
                    } else {
                        log.add(EV_COOLDOWN_WAIT + " " + index);
                    }
                } else {
                    log.add(EV_RUN_START + " " + index);
                    enter(PHASE_RUNNING, nowMs);
                    startedHere = true;
                }
            } else if (PHASE_RUNNING.equals(phase)) {
                if (runFailed || !startedHere) {
                    log.add(EV_RUN_FAILED + " " + index);
                    failVisit(nowMs, currentId, runFailed ? "failed" : "interrupted");
                    return;
                }
                if (maxAccountMs > 0L && elapsed > maxAccountMs) {
                    log.add(EV_WATCHDOG + " " + index);
                    results.add(order.get(index) + ": watchdog");
                    advance(nowMs, currentId);
                    return;
                }
                if (!paused) activePlayMs += dt;
                boolean timeEnabled = switchTrigger == TRIGGER_TIME || switchTrigger == TRIGGER_BOTH;
                if (timeEnabled && !playTimeReached && activePlayMs >= playBudgetMs) {
                    playTimeReached = true;
                    playTimeReachedMs = nowMs;
                    log.add(EV_PLAY_TIME_DONE + " " + index);
                }
                boolean shouldSwitch = false;
                if (switchTrigger == TRIGGER_TIME) {
                    shouldSwitch = playTimeReached;
                } else if (switchTrigger == TRIGGER_COMPLETION) {
                    shouldSwitch = activityDone;
                } else {
                    shouldSwitch = (playTimeReached && activityDone)
                        || (playTimeReached && playTimeReachedMs >= 0L
                            && nowMs - playTimeReachedMs >= TIMED_ACTIVITY_GRACE_MS);
                }
                if (shouldSwitch) {
                    consecutiveFailures = 0;
                    log.add(EV_ACTIVITY_DONE + " " + index);
                    results.add(order.get(index) + ": done");
                    advance(nowMs, currentId);
                }
            } else if (PHASE_RETURNING.equals(phase)) {
                if (homeId.equals(currentId)) {
                    log.add(EV_SWITCH_SUCCESS + " home");
                    log.add(EV_COMPLETE);
                    phase = PHASE_IDLE;
                } else if (elapsed > SWITCH_MS) {
                    log.add(EV_FATAL + " return-timeout");
                    phase = PHASE_IDLE;
                } else if (switcherReady) {
                    log.add(EV_SWITCH_ATTEMPT + " home");
                }
            }
        }

        void stop() {
            log.add(EV_STOP);
            phase = PHASE_IDLE;
        }

        private void failVisit(long nowMs, String currentId, String reason) {
            consecutiveFailures++;
            results.add(order.get(index) + ": failed (" + reason + ")");
            if (maxConsecutiveFailures > 0 && consecutiveFailures >= maxConsecutiveFailures) {
                log.add(EV_CIRCUIT_BREAKER);
                phase = PHASE_IDLE;
                return;
            }
            advance(nowMs, currentId);
        }

        private void enter(String next, long nowMs) {
            phase = next;
            phaseStartedMs = nowMs;
            mapShownMs = -1L;
            restarts = 0;
            activePlayMs = 0L;
            playTimeReached = false;
            playTimeReachedMs = -1L;
            startedHere = false;
        }

        private void advance(long nowMs, String currentId) {
            index++;
            if (index >= order.size()) {
                log.add(EV_CYCLE_DONE + " " + rotationCycle);
                if (rotationCyclesTarget == 0 || rotationCycle < rotationCyclesTarget) {
                    rotationCycle++;
                    index = 0;
                    enter(PHASE_SWITCHING, nowMs);
                    return;
                }
                log.add(EV_RETURN_TO_FIRST);
                if (homeId.equals(currentId)) {
                    log.add(EV_COMPLETE);
                    phase = PHASE_IDLE;
                } else {
                    enter(PHASE_RETURNING, nowMs);
                }
            } else {
                enter(PHASE_SWITCHING, nowMs);
            }
        }
    }
}
