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

/**
 * Multi-Account runner for Automation Manager.
 *
 * <p>Runs a frozen snapshot of the starting account's Automation Manager Activities queue and
 * settings across the user-ordered list of selected account profiles, switching accounts via
 * {@link AccountSwitcher} (cold process restart) between runs, and always switching back to the
 * first profile in the selected list at the end or on fatal failure.
 *
 * <p>All run state and a bounded structured lifecycle debug log are persisted in device-wide
 * preferences ({@value #PREFS}) so progress survives every account-switch restart. No passwords,
 * tokens, or raw game IDs are ever stored or logged.
 */
public final class AutomationManagerMultiAccount {
    private AutomationManagerMultiAccount() {}

    static final int COOLDOWN_WAIT = 0;
    static final int COOLDOWN_SKIP = 1;
    static final long SWITCH_MS = 4 * 60_000L;
    static final long READY_MS = 4 * 60_000L;
    static final long LOAD_MS = 60_000L;
    static final long POST_SWITCH_SETTLE_MS = 8_000L;
    static final long CLEANUP_RETRY_MS = 6_000L;
    static final int MAX_RESTARTS = 2;
    static final int DEFAULT_MAX_CONSECUTIVE_FAILURES = 3;
    static final int DEFAULT_MAX_MINUTES_PER_ACCOUNT = 60;
    static final int DEFAULT_ROTATION_CYCLES = 1;
    static final int MAX_PLAY_MINUTES = 1440;
    static final int MAX_LOG_LINES = 60;

    static final String PREFS = "pgrazor-am-multi-v1";
    static final String OWNER = "am-multi";

    // Phase constants.
    static final String PHASE_IDLE = "idle";
    static final String PHASE_SWITCHING = "switching";
    static final String PHASE_WAITING_READY = "waiting_ready";
    static final String PHASE_RESUMING = "resuming_plan";
    static final String PHASE_RUNNING = "running_plan";
    static final String PHASE_RETURNING = "returning";

    // Structured lifecycle event stages.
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
    static final String EV_PLAN_START = "PLAN_START";
    static final String EV_PLAN_RESUME = "PLAN_RESUME";
    static final String EV_PLAN_DONE = "PLAN_DONE";
    static final String EV_PLAN_FAILED = "PLAN_FAILED";
    static final String EV_CLEANUP_RETRY = "CLEANUP_RETRY";
    static final String EV_PLAY_TIME_DONE = "PLAY_TIME_DONE";
    static final String EV_WATCHDOG = "WATCHDOG";
    static final String EV_CIRCUIT_BREAKER = "CIRCUIT_BREAKER";
    static final String EV_SNIPER_RETURN_WAIT = "SNIPER_RETURN_WAIT";
    static final String EV_CYCLE_DONE = "CYCLE_DONE";
    static final String EV_SKIP = "SKIP";
    static final String EV_RETURN_TO_FIRST = "RETURN_TO_FIRST";
    static final String EV_COMPLETE = "COMPLETE";
    static final String EV_STOP = "STOP";
    static final String EV_FATAL = "FATAL";

    private static final Object LOCK = new Object();
    private static final long TICK_MS = 1000L;

    // Persisted run state (device-wide).
    private static boolean loaded;
    private static boolean running;
    private static String phase = PHASE_IDLE;
    private static String homeId = "";
    private static String planSnapshot = "";
    private static String lastMessage = "";
    private static int index;
    private static int cooldownMode = COOLDOWN_WAIT;
    private static int restarts;
    private static int consecutiveFailures;
    private static int rotationCycle = 1;
    private static int rotationCyclesTarget = DEFAULT_ROTATION_CYCLES;
    private static int maxConsecutiveFailuresCfg = DEFAULT_MAX_CONSECUTIVE_FAILURES;
    private static int maxMinutesPerAccountCfg = DEFAULT_MAX_MINUTES_PER_ACCOUNT;
    private static int playMinutesPerAccountCfg;
    private static int beginnerLevelCutoffCfg;
    private static long phaseWall;
    private static long accountStartedWall;
    private static long accountStartedElapsed;
    private static int accountStartedBoot;
    private static final List<String> order = new ArrayList<>();
    private static final List<String> results = new ArrayList<>();
    private static final List<String> events = new ArrayList<>();

    // Transient per-process state.
    private static int bootCount;
    private static long lastTick;
    private static long readyAt;
    private static long mapShownAt;
    private static long cleanupRetryUntil;
    private static boolean cleanupRetried;
    private static boolean loggedSettleWait;
    private static boolean loggedSniperWait;
    private static boolean startedHere;
    private static boolean loggedCooldownWait;
    private static volatile boolean busyFlag;

    private static SharedPreferences prefs() {
        return AccountSwitcher.runStore(PREFS);
    }

    private static void load() {
        if (loaded) return;
        SharedPreferences p = prefs();
        if (p == null) return;
        running = p.getBoolean("running", false);
        phase = p.getString("phase", PHASE_IDLE);
        homeId = p.getString("homeId", "");
        planSnapshot = p.getString("planSnapshot", "");
        beginnerLevelCutoffCfg = AutomationManagerPreferences.readBeginnerLevelCutoff(readProperties(planSnapshot));
        lastMessage = p.getString("lastMessage", "");
        index = p.getInt("index", 0);
        cooldownMode = p.getInt("cooldownMode", COOLDOWN_WAIT);
        restarts = p.getInt("restarts", 0);
        consecutiveFailures = p.getInt("consecutiveFailures", 0);
        rotationCycle = Math.max(1, p.getInt("rotationCycle", 1));
        rotationCyclesTarget = Math.max(0, p.getInt("rotationCyclesTarget", DEFAULT_ROTATION_CYCLES));
        maxConsecutiveFailuresCfg = Math.max(0, p.getInt("maxConsecutiveFailuresRun", DEFAULT_MAX_CONSECUTIVE_FAILURES));
        maxMinutesPerAccountCfg = Math.max(0, p.getInt("maxMinutesPerAccountRun", DEFAULT_MAX_MINUTES_PER_ACCOUNT));
        playMinutesPerAccountCfg = validPlayMinutes(p.getInt("playMinutesPerAccountRun", 0));
        phaseWall = p.getLong("phaseWall", 0L);
        accountStartedWall = p.getLong("accountStartedWall", 0L);
        accountStartedElapsed = p.getLong("accountStartedElapsed", 0L);
        accountStartedBoot = p.getInt("accountStartedBoot", -1);
        android.app.Application app = Control.application();
        bootCount = app == null ? -1 : Settings.Global.getInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        order.clear();
        order.addAll(splitIds(p.getString("order", "")));
        results.clear();
        for (String line : p.getString("results", "").split("\n")) {
            if (!line.isEmpty()) results.add(line);
        }
        events.clear();
        for (String line : p.getString("events", "").split("\n")) {
            if (!line.isEmpty()) events.add(line);
        }
        if (order.isEmpty()) running = false;
        loaded = true;
        busyFlag = running;
    }

    private static void save() {
        busyFlag = running;
        SharedPreferences p = prefs();
        if (p == null) return;
        p.edit()
            .putBoolean("running", running)
            .putString("phase", phase)
            .putString("homeId", homeId)
            .putString("planSnapshot", planSnapshot)
            .putString("lastMessage", lastMessage)
            .putInt("index", index)
            .putInt("cooldownMode", cooldownMode)
            .putInt("restarts", restarts)
            .putInt("consecutiveFailures", consecutiveFailures)
            .putInt("rotationCycle", rotationCycle)
            .putInt("rotationCyclesTarget", rotationCyclesTarget)
            .putInt("maxConsecutiveFailuresRun", maxConsecutiveFailuresCfg)
            .putInt("maxMinutesPerAccountRun", maxMinutesPerAccountCfg)
            .putInt("playMinutesPerAccountRun", playMinutesPerAccountCfg)
            .putLong("phaseWall", phaseWall)
            .putLong("accountStartedWall", accountStartedWall)
            .putLong("accountStartedElapsed", accountStartedElapsed)
            .putInt("accountStartedBoot", accountStartedBoot)
            .putString("order", String.join(",", order))
            .putString("results", String.join("\n", results))
            .putString("events", String.join("\n", events))
            .commit();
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

    private static void recordEvent(String stage, int acctIndex, int total, String detail) {
        String clock = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String clean = detail == null ? "" : detail.replace('\n', ' ').trim();
        String slot = acctIndex >= 0 && total > 0 ? " [" + (acctIndex + 1) + "/" + total + "]" : "";
        String line = clock + " " + stage + slot + (clean.isEmpty() ? "" : " · " + clean);
        events.add(line);
        while (events.size() > MAX_LOG_LINES) events.remove(0);
        try {
            Control.event("am-multi-account", stage + slot + (clean.isEmpty() ? "" : " · " + clean));
        } catch (Throwable ignored) {}
    }

    // --- User configuration (device-wide) ---------------------------------------------------------

    public static boolean enabled() {
        SharedPreferences p = prefs();
        return p != null && p.getBoolean("enabled", false);
    }

    public static void setEnabled(boolean on) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putBoolean("enabled", on).commit();
    }

    public static int cooldownMode() {
        SharedPreferences p = prefs();
        return p == null ? COOLDOWN_WAIT : p.getInt("cooldownModeCfg", COOLDOWN_WAIT);
    }

    public static void setCooldownMode(int mode) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putInt("cooldownModeCfg", mode == COOLDOWN_SKIP ? COOLDOWN_SKIP : COOLDOWN_WAIT).commit();
    }

    public static boolean requireFiniteCycles() {
        SharedPreferences p = prefs();
        return p == null || p.getBoolean("requireFiniteCycles", true);
    }

    public static void setRequireFiniteCycles(boolean require) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putBoolean("requireFiniteCycles", require).commit();
    }

    public static int maxConsecutiveFailures() {
        SharedPreferences p = prefs();
        return p == null ? DEFAULT_MAX_CONSECUTIVE_FAILURES
            : Math.max(0, Math.min(20, p.getInt("maxConsecutiveFailures", DEFAULT_MAX_CONSECUTIVE_FAILURES)));
    }

    public static void setMaxConsecutiveFailures(int count) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putInt("maxConsecutiveFailures", Math.max(0, Math.min(20, count))).commit();
    }

    public static int maxMinutesPerAccount() {
        SharedPreferences p = prefs();
        return p == null ? DEFAULT_MAX_MINUTES_PER_ACCOUNT
            : Math.max(0, Math.min(480, p.getInt("maxMinutesPerAccount", DEFAULT_MAX_MINUTES_PER_ACCOUNT)));
    }

    public static void setMaxMinutesPerAccount(int minutes) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putInt("maxMinutesPerAccount", Math.max(0, Math.min(480, minutes))).commit();
    }

    private static int validPlayMinutes(int minutes) {
        return minutes >= 0 && minutes <= MAX_PLAY_MINUTES ? minutes : 0;
    }

    public static int playMinutesPerAccount() {
        SharedPreferences p = prefs();
        return p == null ? 0 : validPlayMinutes(p.getInt("playMinutesPerAccount", 0));
    }

    public static void setPlayMinutesPerAccount(int minutes) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putInt("playMinutesPerAccount", validPlayMinutes(minutes)).commit();
    }

    public static int rotationCycles() {
        SharedPreferences p = prefs();
        return p == null ? DEFAULT_ROTATION_CYCLES
            : Math.max(0, Math.min(99, p.getInt("rotationCycles", DEFAULT_ROTATION_CYCLES)));
    }

    public static void setRotationCycles(int cycles) {
        SharedPreferences p = prefs();
        if (p != null) p.edit().putInt("rotationCycles", Math.max(0, Math.min(99, cycles))).commit();
    }

    /** Returns the saved ordered selection, filtered to still-existing profile IDs. */
    public static List<String> selectedIds() {
        SharedPreferences p = prefs();
        List<String> saved = p == null ? Collections.emptyList() : splitIds(p.getString("selectedIds", ""));
        AccountProfileStore store = AccountProfiles.store();
        if (store == null) return saved;
        List<String> out = new ArrayList<>();
        for (String id : saved) {
            if (store.get(id) != null) out.add(id);
        }
        return out;
    }

    public static void setSelectedIds(List<String> ids) {
        List<String> clean = new ArrayList<>();
        if (ids != null) {
            for (String id : ids) {
                if (id != null && !id.trim().isEmpty() && !clean.contains(id.trim())) clean.add(id.trim());
            }
        }
        SharedPreferences p = prefs();
        if (p != null) p.edit().putString("selectedIds", String.join(",", clean)).commit();
    }

    /** Moves a selected profile within the execution order. */
    public static boolean moveSelected(int from, int to) {
        List<String> ids = selectedIds();
        if (from < 0 || from >= ids.size() || to < 0 || to >= ids.size() || from == to) return false;
        String moved = ids.remove(from);
        ids.add(to, moved);
        setSelectedIds(ids);
        return true;
    }

    /** Toggles membership of {@code id} in the ordered execution list. */
    public static void toggleSelected(String id, boolean include) {
        if (id == null || id.trim().isEmpty()) return;
        List<String> ids = selectedIds();
        if (include) {
            if (!ids.contains(id)) ids.add(id);
        } else {
            ids.remove(id);
        }
        setSelectedIds(ids);
    }

    /** All profiles in display order: selected profiles first (in execution order), then unselected. */
    static List<AccountProfileStore.Profile> orderedProfiles() {
        List<AccountProfileStore.Profile> out = new ArrayList<>();
        AccountProfileStore store = AccountProfiles.store();
        if (store == null) return out;
        List<String> selected = selectedIds();
        for (String id : selected) {
            AccountProfileStore.Profile profile = store.get(id);
            if (profile != null) out.add(profile);
        }
        for (AccountProfileStore.Profile profile : store.list()) {
            if (!selected.contains(profile.id)) out.add(profile);
        }
        return out;
    }

    /** Config-only JSON snapshot for Universal Backup (excludes transient run state/events). */
    static org.json.JSONObject exportConfig() throws org.json.JSONException {
        org.json.JSONObject obj = new org.json.JSONObject();
        obj.put("enabled", enabled());
        obj.put("cooldownMode", cooldownMode());
        obj.put("requireFiniteCycles", requireFiniteCycles());
        obj.put("maxConsecutiveFailures", maxConsecutiveFailures());
        obj.put("maxMinutesPerAccount", maxMinutesPerAccount());
        obj.put("playMinutesPerAccount", playMinutesPerAccount());
        obj.put("rotationCycles", rotationCycles());
        org.json.JSONArray arr = new org.json.JSONArray();
        for (String id : selectedIds()) arr.put(id);
        obj.put("selectedIds", arr);
        return obj;
    }

    static void importConfig(org.json.JSONObject obj) {
        if (obj == null) return;
        SharedPreferences p = prefs();
        if (p == null) return;
        List<String> ids = new ArrayList<>();
        org.json.JSONArray arr = obj.optJSONArray("selectedIds");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String id = arr.optString(i, "").trim();
                if (!id.isEmpty() && !ids.contains(id)) ids.add(id);
            }
        }
        p.edit()
            .putBoolean("enabled", obj.optBoolean("enabled", false))
            .putInt("cooldownModeCfg", obj.optInt("cooldownMode", COOLDOWN_WAIT) == COOLDOWN_SKIP ? COOLDOWN_SKIP : COOLDOWN_WAIT)
            .putBoolean("requireFiniteCycles", obj.optBoolean("requireFiniteCycles", true))
            .putInt("maxConsecutiveFailures", Math.max(0, Math.min(20, obj.optInt("maxConsecutiveFailures", DEFAULT_MAX_CONSECUTIVE_FAILURES))))
            .putInt("maxMinutesPerAccount", Math.max(0, Math.min(480, obj.optInt("maxMinutesPerAccount", DEFAULT_MAX_MINUTES_PER_ACCOUNT))))
            .putInt("playMinutesPerAccount", validPlayMinutes(obj.optInt("playMinutesPerAccount", 0)))
            .putInt("rotationCycles", Math.max(0, Math.min(99, obj.optInt("rotationCycles", DEFAULT_ROTATION_CYCLES))))
            .putString("selectedIds", String.join(",", ids))
            .commit();
    }

    // --- Status & debug log -----------------------------------------------------------------------

    public static boolean running() {
        return busyFlag;
    }

    /** Elapsed play time for the current timed visit, or -1 when this account has no active timer. */
    static long playElapsedMs(String accountId) {
        synchronized (LOCK) {
            load();
            if (!running || playMinutesPerAccountCfg <= 0 || accountStartedWall <= 0L
                    || (!PHASE_RUNNING.equals(phase) && !PHASE_RESUMING.equals(phase))
                    || index < 0 || index >= order.size() || !order.get(index).equals(accountId)) return -1L;
            return visitElapsedMs(SystemClock.elapsedRealtime(), System.currentTimeMillis());
        }
    }

    private static long visitElapsedMs(long now, long wall) {
        return Math.max(0L, bootCount >= 0 && accountStartedBoot == bootCount
            ? now - accountStartedElapsed : wall - accountStartedWall);
    }

    public static String status() {
        synchronized (LOCK) {
            load();
            if (!running) {
                return results.isEmpty() ? lastMessage : lastMessage + "\n" + String.join("\n", results);
            }
            return "Multi-Account " + Math.min(index + 1, Math.max(1, order.size())) + "/" + order.size()
                + " · " + lastMessage;
        }
    }

    /** Snapshot for the AOD; outcomes retain skips and failures rather than calling them completed. */
    static String activityAccounts() {
        synchronized (LOCK) {
            load();
            if (!running || order.size() < 2) return "";
            String current = AccountSwitcher.current();
            String next = "—";
            if (!PHASE_RETURNING.equals(phase) && index >= 0 && index < order.size()) {
                int nextIndex = order.get(index).equals(current) ? index + 1 : index;
                if (nextIndex >= order.size() && (rotationCyclesTarget == 0 || rotationCycle < rotationCyclesTarget)) nextIndex = 0;
                if (nextIndex < order.size()) next = profileLabel(order.get(nextIndex));
            }
            StringBuilder text = new StringBuilder("Current account: ")
                .append(current == null || current.isEmpty() ? "—" : profileLabel(current))
                .append("\nNext account: ").append(next)
                .append("\nAccount results: ");
            text.append(results.isEmpty() ? "None yet" : String.join(" · ", results));
            return text.toString();
        }
    }

    public static String summaryLine() {
        synchronized (LOCK) {
            load();
            if (running) {
                return "Running " + Math.min(index + 1, Math.max(1, order.size())) + "/" + order.size()
                    + " · " + phase;
            }
            List<String> sel = selectedIds();
            if (!enabled()) return sel.isEmpty() ? "Off" : "Off · " + sel.size() + " saved";
            int playMinutes = playMinutesPerAccount();
            return sel.size() + (sel.size() == 1 ? " account" : " accounts")
                + (playMinutes > 0 ? " · " + playMinutes + " min each" : "")
                + (cooldownMode() == COOLDOWN_SKIP ? " · Skip CD" : " · Wait CD");
        }
    }

    public static List<String> debugLog() {
        synchronized (LOCK) {
            load();
            return new ArrayList<>(events);
        }
    }

    public static void clearDebugLog() {
        synchronized (LOCK) {
            load();
            events.clear();
            save();
        }
    }

    // --- Start / Stop / Lifecycle -----------------------------------------------------------------

    public static void start() {
        if (!AccountProfiles.globalLocation()) {
            throw new IllegalStateException("Turn on Sync location in Accounts first.");
        }
        if (!AccountSwitcher.ready()) {
            throw new IllegalStateException("Account switching is not ready yet.");
        }
        if (MultiAccount.running() || Trade.running() || EzDailies.running()) {
            throw new IllegalStateException("Stop the active automation before starting Multi-Account.");
        }
        List<String> chosen = selectedIds();
        if (chosen.size() < 2) {
            throw new IllegalStateException("Select at least 2 accounts in Multi-Account, or turn it off.");
        }
        String cur = AccountSwitcher.current();
        for (String id : chosen) {
            if (!id.equals(cur) && !AccountSwitcher.usable(id)) {
                String label = profileLabel(id);
                throw new IllegalStateException("Sign in to " + label + " once first.");
            }
        }
        if (AutomationManager.activities().isEmpty() && !AutomationManager.autoWalkEnabled()) {
            throw new IllegalStateException("Add at least one activity before starting Multi-Account.");
        }
        int cycles = AutomationManager.planCycles();
        boolean reqFinite = requireFiniteCycles();
        if (cycles <= 0 && reqFinite) {
            throw new IllegalStateException("Set Plan cycles to 1 or more, or uncheck 'Require finite plan cycles'.");
        }
        Properties frozen = new Properties();
        AutomationManager.write(frozen);
        int cutoff = AutomationManagerPreferences.readBeginnerLevelCutoff(frozen);
        if (cutoff > 0 && chosen.stream().allMatch(id -> reachedBeginnerCutoff(id, cutoff))) {
            throw new IllegalStateException("All selected accounts have reached the Beginner level cutoff.");
        }
        int playMinutes = playMinutesPerAccount();
        if (cycles <= 0 && playMinutes == 0) {
            // Keep the one-cycle fallback for untimed rotations with the finite-plan check off.
            frozen.setProperty(AutomationManagerPreferences.KEY_PLAN_CYCLES, "1");
        }
        synchronized (LOCK) {
            load();
            if (running) throw new IllegalStateException("An AM Multi-Account run is already active.");
            order.clear();
            order.addAll(chosen);
            results.clear();
            AodSessionSnapshots.clearRunStore();
            homeId = order.get(0);
            planSnapshot = writeProperties(frozen);
            beginnerLevelCutoffCfg = cutoff;
            cooldownMode = cooldownMode();
            rotationCycle = 1;
            rotationCyclesTarget = rotationCycles();
            maxConsecutiveFailuresCfg = maxConsecutiveFailures();
            maxMinutesPerAccountCfg = maxMinutesPerAccount();
            playMinutesPerAccountCfg = playMinutes;
            consecutiveFailures = 0;
            index = 0;
            running = true;
            AccountSwitcher.cancel(OWNER);
            String first = order.get(0);
            recordEvent(EV_START, 0, order.size(),
                "accounts=" + order.size() + " first=" + profileLabel(first)
                    + " cycles=" + frozen.getProperty(AutomationManagerPreferences.KEY_PLAN_CYCLES)
                    + " play=" + playMinutesPerAccountCfg + "m"
                    + " rot=" + (rotationCyclesTarget == 0 ? "∞" : rotationCyclesTarget)
                    + " wd=" + maxMinutesPerAccountCfg + "m"
                    + " cb=" + maxConsecutiveFailuresCfg
                    + " cooldown=" + (cooldownMode == COOLDOWN_SKIP ? "skip" : "wait"));
            if (first.equals(cur)) {
                enter(PHASE_WAITING_READY, "Preparing " + profileLabel(first));
            } else {
                enter(PHASE_SWITCHING, "Switching to " + profileLabel(first));
            }
            save();
        }
        lastTick = 0L;
    }

    public static void stop() {
        boolean stopPlan;
        synchronized (LOCK) {
            load();
            if (!running) return;
            stopPlan = PHASE_RUNNING.equals(phase);
            if ((stopPlan || PHASE_RESUMING.equals(phase)) && index >= 0 && index < order.size()) {
                AodSessionSnapshots.finish(AutomationManager.dashboardSession(), "Stopped");
                String accountId = order.get(index);
                if ("interrupted".equals(AodSessionSnapshots.outcomeAfterRestart(accountId))) {
                    AodSessionSnapshots.updateOutcome(accountId, "Stopped");
                }
            }
            recordEvent(EV_STOP, index, order.size(), "Stopped by user");
            finish("Stopped");
        }
        if (stopPlan && AutomationManager.active()) {
            AutomationManager.stop();
        }
    }

    public static void reset() {
        synchronized (LOCK) {
            load();
            lastTick = 0L;
            readyAt = 0L;
            mapShownAt = 0L;
            cleanupRetryUntil = 0L;
            cleanupRetried = false;
            loggedSettleWait = false;
            loggedSniperWait = false;
            startedHere = false;
            loggedCooldownWait = false;
        }
    }

    private static void enter(String nextPhase, String message) {
        phase = nextPhase;
        lastMessage = message;
        phaseWall = System.currentTimeMillis();
        readyAt = 0L;
        mapShownAt = 0L;
        cleanupRetryUntil = 0L;
        cleanupRetried = false;
        loggedSettleWait = false;
        loggedSniperWait = false;
        restarts = 0;
        startedHere = false;
        loggedCooldownWait = false;
    }

    private static void tripCircuitBreaker(String reason) {
        recordEvent(EV_CIRCUIT_BREAKER, index, order.size(),
            "consecutive=" + consecutiveFailures + " reason=" + reason);
        String cur = AccountSwitcher.current();
        if (!cur.equals(homeId) && AccountProfiles.store() != null && AccountProfiles.store().get(homeId) != null) {
            enter(PHASE_RETURNING, "Circuit breaker · returning to " + profileLabel(homeId));
            save();
        } else {
            finish("Stopped (circuit breaker: " + consecutiveFailures + " failures)");
        }
    }

    private static boolean recordFailureAndCheckBreaker(String reason) {
        consecutiveFailures++;
        if (maxConsecutiveFailuresCfg > 0 && consecutiveFailures >= maxConsecutiveFailuresCfg) {
            tripCircuitBreaker(reason);
            return true;
        }
        return false;
    }

    private static void finish(String message) {
        running = false;
        phase = PHASE_IDLE;
        lastMessage = message;
        startedHere = false;
        loggedCooldownWait = false;
        AccountSwitcher.cancel(OWNER);
        save();
    }

    private static boolean reachedBeginnerCutoff(String id, int cutoff) {
        if (cutoff == 0) return false;
        if (id.equals(AccountSwitcher.current())) {
            return AutomationManager.beginnerLevelReached(AccountProfiles.currentLevel(), cutoff);
        }
        AccountProfileStore store = AccountProfiles.store();
        AccountProfileStore.Profile profile = store == null ? null : store.get(id);
        return profile != null && AutomationManager.beginnerLevelReached(profile.level, cutoff);
    }

    private static boolean skipAtBeginnerCutoff(String id) {
        if (!reachedBeginnerCutoff(id, beginnerLevelCutoffCfg)) return false;
        recordEvent(EV_SKIP, index, order.size(), "Skipping " + profileLabel(id) + " (Beginner level cutoff)");
        advance("skipped (Beginner level cutoff)");
        return true;
    }

    private static void advance(String result) {
        String acctId = index >= 0 && index < order.size() ? order.get(index) : "";
        String label = !acctId.isEmpty() ? profileLabel(acctId) : "Account";
        AodSessionSnapshots.updateOutcome(acctId, result);
        results.add(label + ": " + result);
        index++;
        if (index >= order.size()) {
            recordEvent(EV_CYCLE_DONE, -1, order.size(), "cycle=" + rotationCycle
                + "/" + (rotationCyclesTarget == 0 ? "∞" : rotationCyclesTarget));
            boolean beginnerComplete = beginnerLevelCutoffCfg > 0
                && order.stream().allMatch(id -> reachedBeginnerCutoff(id, beginnerLevelCutoffCfg));
            if (!beginnerComplete && (rotationCyclesTarget == 0 || rotationCycle < rotationCyclesTarget)) {
                rotationCycle++;
                index = 0;
                enter(PHASE_SWITCHING, "Cycle " + rotationCycle + ": " + profileLabel(order.get(0)));
                save();
                return;
            }
            String cur = AccountSwitcher.current();
            recordEvent(EV_RETURN_TO_FIRST, order.size() - 1, order.size(), "Returning to " + profileLabel(homeId));
            if (cur.equals(homeId)) {
                recordEvent(EV_COMPLETE, -1, order.size(), "Completed " + order.size() + " accounts");
                finish("Done · " + order.size() + " accounts");
            } else {
                enter(PHASE_RETURNING, "Returning to " + profileLabel(homeId));
                save();
            }
        } else {
            enter(PHASE_SWITCHING, "Next: " + profileLabel(order.get(index)));
            save();
        }
    }

    /** Main-thread tick driven from {@link Control#stepMotion}. */
    public static void tick() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastTick < TICK_MS) return;
        lastTick = now;

        Properties startProps = null;
        long startPlayBudgetMs = 0L;
        boolean continuingVisit = false;
        boolean doRestart = false;
        boolean doSwitch = false;
        String switchTarget = "";
        int switchIdx = -1;
        int switchTotal = 0;

        synchronized (LOCK) {
            load();
            if (!running || order.isEmpty()) return;
            long wall = System.currentTimeMillis();
            long inPhase = wall - phaseWall;
            String cur = AccountSwitcher.current();

            if (!AccountProfiles.globalLocation() && !PHASE_RUNNING.equals(phase)) {
                recordEvent(EV_FATAL, index, order.size(), "Sync location turned off");
                if (!cur.equals(homeId) && AccountProfiles.store() != null && AccountProfiles.store().get(homeId) != null) {
                    enter(PHASE_RETURNING, "Returning to " + profileLabel(homeId));
                    save();
                } else {
                    finish("Stopped · Sync location is off");
                }
                return;
            }

            switch (phase) {
                case PHASE_SWITCHING: {
                    if (index < 0 || index >= order.size()) {
                        enter(PHASE_RETURNING, "Returning to " + profileLabel(homeId));
                        save();
                        return;
                    }
                    String target = order.get(index);
                    if (skipAtBeginnerCutoff(target)) return;
                    if (cur.equals(target)) {
                        consecutiveFailures = 0;
                        recordEvent(EV_SWITCH_SUCCESS, index, order.size(), "Active " + profileLabel(target));
                        enter(PHASE_WAITING_READY, "Waiting for " + profileLabel(target));
                        save();
                        return;
                    }
                    if (inPhase > SWITCH_MS) {
                        recordEvent(EV_SWITCH_TIMEOUT, index, order.size(), "Timeout switching to " + profileLabel(target));
                        AccountSwitcher.cancel(OWNER);
                        if (recordFailureAndCheckBreaker("switch timeout")) return;
                        recordEvent(EV_SKIP, index, order.size(), "Skipping " + profileLabel(target));
                        advance("skipped (switch timeout)");
                        return;
                    }
                    if (AutomationManager.isSniperReturnPending()) {
                        if (!loggedSniperWait) {
                            loggedSniperWait = true;
                            recordEvent(EV_SNIPER_RETURN_WAIT, index, order.size(), "Waiting for sniper return before switch");
                            save();
                        }
                        lastMessage = "Waiting for sniper return before switching";
                        return;
                    }
                    doSwitch = true;
                    switchTarget = target;
                    switchIdx = index;
                    switchTotal = order.size();
                    break;
                }
                case PHASE_RESUMING:
                case PHASE_WAITING_READY: {
                    boolean resuming = PHASE_RESUMING.equals(phase);
                    if (index < 0 || index >= order.size()) {
                        enter(PHASE_RETURNING, "Returning to " + profileLabel(homeId));
                        save();
                        return;
                    }
                    String target = order.get(index);
                    String name = profileLabel(target);
                    if (!cur.equals(target)) {
                        if (resuming) {
                            advance("interrupted (account changed)");
                            return;
                        }
                        enter(PHASE_SWITCHING, "Switching to " + name);
                        save();
                        return;
                    }
                    boolean switchReady = AccountSwitcher.ready();
                    startPlayBudgetMs = playMinutesPerAccountCfg * 60_000L;
                    if (resuming && switchReady && Control.accountManagementAllowed()) {
                        // A new process has no plan deadline. Recover the original visit's budget.
                        long visitElapsed = visitElapsedMs(now, wall);
                        if (maxMinutesPerAccountCfg > 0 && visitElapsed > maxMinutesPerAccountCfg * 60_000L) {
                            recordEvent(EV_WATCHDOG, index, order.size(), "cap=" + maxMinutesPerAccountCfg + "m exceeded");
                            advance("watchdog (" + maxMinutesPerAccountCfg + "m cap)");
                            return;
                        }
                        startPlayBudgetMs -= visitElapsed;
                        if (startPlayBudgetMs <= 0L) {
                            recordEvent(EV_PLAY_TIME_DONE, index, order.size(), playMinutesPerAccountCfg + "m · expired during interruption");
                            advance("Play time reached · during interruption");
                            return;
                        }
                    }
                    if (!switchReady || !Control.automationReady()) {
                        if (!resuming && inPhase > READY_MS) {
                            recordEvent(EV_READY_TIMEOUT, index, order.size(), name + " not ready");
                            if (recordFailureAndCheckBreaker("game not ready")) return;
                            recordEvent(EV_SKIP, index, order.size(), "Skipping " + name);
                            advance("skipped (game not ready)");
                            return;
                        }
                        lastMessage = resuming ? "Waiting to resume " + name : "Waiting for " + name;
                        return;
                    }
                    if (!Control.mapShown()) {
                        mapShownAt = 0L;
                        if (readyAt == 0L) readyAt = now;
                        if (now - readyAt < LOAD_MS) {
                            lastMessage = "Loading map for " + name;
                            return;
                        }
                        if (restarts >= MAX_RESTARTS || Control.accountActivity() == null) {
                            recordEvent(EV_READY_TIMEOUT, index, order.size(), name + " stuck loading");
                            if (recordFailureAndCheckBreaker("stuck loading")) return;
                            recordEvent(EV_SKIP, index, order.size(), "Skipping " + name);
                            advance("skipped (stuck loading)");
                            return;
                        }
                        restarts++;
                        readyAt = 0L;
                        phaseWall = wall;
                        lastMessage = "Restarting stuck load for " + name;
                        recordEvent(EV_STUCK_RESTART, index, order.size(), "restart #" + restarts);
                        save();
                        doRestart = true;
                        break;
                    }
                    if (mapShownAt == 0L) {
                        mapShownAt = now;
                        if (!loggedSettleWait) {
                            loggedSettleWait = true;
                            recordEvent(EV_SETTLE_WAIT, index, order.size(), "settling " + (POST_SWITCH_SETTLE_MS / 1000L) + "s");
                        }
                        lastMessage = "Settling " + name + "…";
                        return;
                    }
                    if (now - mapShownAt < POST_SWITCH_SETTLE_MS) {
                        lastMessage = "Settling " + name + "…";
                        return;
                    }
                    long cooldown = Cooldown.remaining();
                    if (cooldown > 0L) {
                        if (cooldownMode == COOLDOWN_SKIP) {
                            recordEvent(EV_COOLDOWN_SKIP, index, order.size(), "cooldown=" + formatClock(cooldown));
                            recordEvent(EV_SKIP, index, order.size(), "Skipping " + name + " (cooldown)");
                            advance("skipped (cooldown " + formatClock(cooldown) + ")");
                            return;
                        }
                        if (!loggedCooldownWait) {
                            loggedCooldownWait = true;
                            recordEvent(EV_COOLDOWN_WAIT, index, order.size(), "cooldown=" + formatClock(cooldown));
                            save();
                        }
                        lastMessage = name + " · cooldown " + formatClock(cooldown);
                        return;
                    }
                    if (AutomationManager.active() || EzDailies.running()) {
                        lastMessage = "Waiting for active automation to drain";
                        return;
                    }
                    if (skipAtBeginnerCutoff(target)) return;
                    startProps = readProperties(planSnapshot);
                    continuingVisit = resuming;
                    break;
                }
                case PHASE_RUNNING: {
                    boolean active = AutomationManager.active();
                    if ((active || cleanupRetryUntil > 0L) && maxMinutesPerAccountCfg > 0 && accountStartedWall > 0L
                            && visitElapsedMs(now, wall) > maxMinutesPerAccountCfg * 60_000L) {
                        recordEvent(EV_WATCHDOG, index, order.size(),
                            "cap=" + maxMinutesPerAccountCfg + "m exceeded");
                        if (active) AutomationManager.stop();
                        advance("watchdog (" + maxMinutesPerAccountCfg + "m cap)");
                        return;
                    }
                    if (active) {
                        AodSessionSnapshots.checkpoint();
                        long remaining = AutomationManager.managedPlayRemainingMs();
                        lastMessage = profileLabel(cur) + ": " + AutomationManager.liveAction();
                        if (remaining >= 0L) {
                            lastMessage += remaining == 0L ? " · Switching after this activity"
                                : " · Play time left " + formatClock(remaining);
                        }
                        return;
                    }
                    if (cleanupRetryUntil > 0L) {
                        if (now < cleanupRetryUntil) {
                            lastMessage = "Retrying cleanup on " + profileLabel(cur) + "…";
                            return;
                        }
                        cleanupRetryUntil = 0L;
                        String retryResult = AutomationManager.lastResult();
                        recordEvent(EV_PLAN_FAILED, index, order.size(), "cleanup retry exhausted: " + retryResult);
                        advance("failed: " + (retryResult.isEmpty() ? "cleanup error" : retryResult));
                        return;
                    }
                    String result = AutomationManager.lastResult();
                    if (!startedHere) {
                        String outcome = index >= 0 && index < order.size()
                            ? AodSessionSnapshots.outcomeAfterRestart(order.get(index)) : "interrupted";
                        if ("interrupted".equalsIgnoreCase(outcome)) {
                            if (playMinutesPerAccountCfg > 0 && accountStartedWall > 0L
                                    && index >= 0 && index < order.size() && cur.equals(order.get(index))) {
                                enter(PHASE_RESUMING, "Recovering timed plan for " + profileLabel(cur));
                                save();
                                return;
                            }
                            recordEvent(EV_PLAN_FAILED, index, order.size(), "Interrupted by restart");
                        }
                        advance(outcome);
                    } else if (AutomationManager.endedWithCleanupFailure()) {
                        if (!cleanupRetried) {
                            cleanupRetried = true;
                            cleanupRetryUntil = now + CLEANUP_RETRY_MS;
                            recordEvent(EV_CLEANUP_RETRY, index, order.size(), "dismissing UI before abort");
                            lastMessage = "Recovering UI on " + profileLabel(cur) + "…";
                            save();
                            android.app.Activity act = Control.accountActivity();
                            if (act != null) {
                                try {
                                    act.runOnUiThread(() -> {
                                        try { act.onBackPressed(); } catch (Throwable ignored) {}
                                    });
                                } catch (Throwable ignored) {}
                            }
                            return;
                        }
                        recordEvent(EV_PLAN_FAILED, index, order.size(), result);
                        advance("failed: " + (result.isEmpty() ? "cleanup error" : result));
                    } else {
                        consecutiveFailures = 0;
                        if (AutomationManager.PLAY_TIME_COMPLETE.equals(result)) {
                            recordEvent(EV_PLAY_TIME_DONE, index, order.size(), playMinutesPerAccountCfg + "m · activity finished");
                        } else {
                            recordEvent(EV_PLAN_DONE, index, order.size(), result.isEmpty() ? "completed" : result);
                        }
                        advance(result.isEmpty() ? "done" : result);
                    }
                    return;
                }
                case PHASE_RETURNING: {
                    if (cur.equals(homeId)) {
                        recordEvent(EV_SWITCH_SUCCESS, -1, order.size(), "Returned to " + profileLabel(homeId));
                        recordEvent(EV_COMPLETE, -1, order.size(), "Completed " + order.size() + " accounts");
                        finish("Done · returned to " + profileLabel(homeId));
                        return;
                    }
                    if (inPhase > SWITCH_MS) {
                        recordEvent(EV_FATAL, -1, order.size(), "Timeout returning to " + profileLabel(homeId));
                        finish("Failed returning to " + profileLabel(homeId));
                        return;
                    }
                    doSwitch = true;
                    switchTarget = homeId;
                    switchIdx = -1;
                    switchTotal = order.size();
                    break;
                }
                default:
                    finish("Stopped");
                    return;
            }
        }

        if (doRestart) {
            if (!AccountRestartActivity.launch(Control.accountActivity(), false)) {
                synchronized (LOCK) {
                    if (running) {
                        recordEvent(EV_READY_TIMEOUT, index, order.size(), "Restart failed");
                        advance("skipped (restart failed)");
                    }
                }
            }
            return;
        }

        if (doSwitch) {
            performSwitch(switchTarget, switchIdx, switchTotal);
            return;
        }

        if (startProps != null) {
            String startErr = null;
            boolean started = false;
            long launchedAt = System.currentTimeMillis();
            long launchedElapsed = SystemClock.elapsedRealtime();
            try {
                started = AutomationManager.startManagedSnapshot(startProps, ManagerPois.current().points,
                    startPlayBudgetMs, continuingVisit);
            } catch (RuntimeException e) {
                startErr = e.getMessage() == null ? "could not start plan" : e.getMessage();
            }
            synchronized (LOCK) {
                if (!running) {
                    if (started) AutomationManager.stop();
                    return;
                }
                if (startErr != null || !started) {
                    String reason = startErr != null ? startErr : AutomationManager.lastResult();
                    if (reason == null || reason.isEmpty()) reason = "nothing pending";
                    recordEvent(EV_PLAN_FAILED, index, order.size(), reason);
                    advance("skipped (" + reason + ")");
                } else {
                    boolean resuming = PHASE_RESUMING.equals(phase);
                    if (!resuming) {
                        accountStartedWall = launchedAt;
                        accountStartedElapsed = launchedElapsed;
                    } else if (bootCount >= 0 && accountStartedBoot != bootCount) {
                        accountStartedElapsed = launchedElapsed - (playMinutesPerAccountCfg * 60_000L - startPlayBudgetMs);
                    }
                    accountStartedBoot = bootCount;
                    recordEvent(resuming ? EV_PLAN_RESUME : EV_PLAN_START, index, order.size(),
                        profileLabel(AccountSwitcher.current()));
                    enter(PHASE_RUNNING, profileLabel(AccountSwitcher.current()) + " running");
                    startedHere = true;
                    save();
                }
            }
        }
    }

    private static void performSwitch(String targetId, int acctIdx, int total) {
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
        try {
            Control.flushAccountWrites();
        } catch (IOException e) {
            synchronized (LOCK) {
                recordEvent(EV_SAVE_DRAIN, acctIdx, total, "flush warning: " + e.getMessage());
                save();
            }
        }
        synchronized (LOCK) {
            recordEvent(EV_SAVE_DRAIN, acctIdx, total, "drained outgoing state");
            recordEvent(EV_SWITCH_ATTEMPT, acctIdx, total, "target=" + profileLabel(targetId));
            lastMessage = "Switching to " + profileLabel(targetId);
            save();
        }
        boolean accepted = AccountSwitcher.request(OWNER, targetId);
        if (!accepted) {
            synchronized (LOCK) {
                recordEvent(EV_SWITCH_FAILED, acctIdx, total, "request refused for " + profileLabel(targetId));
                save();
                if (PHASE_RETURNING.equals(phase)) {
                    recordEvent(EV_FATAL, -1, total, "Could not switch back to " + profileLabel(homeId));
                    finish("Failed returning to " + profileLabel(homeId));
                } else {
                    if (recordFailureAndCheckBreaker("switch refused")) return;
                    recordEvent(EV_SKIP, acctIdx, total, "Skipping " + profileLabel(targetId));
                    advance("skipped (switch refused)");
                }
            }
        }
    }

    private static String profileLabel(String id) {
        AccountProfileStore.Profile p = AccountSwitcher.profile(id);
        if (p == null) return "Account";
        return p.trainer != null && !p.trainer.isEmpty() ? p.trainer : p.label;
    }

    private static String formatClock(long ms) {
        long s = (ms + 999L) / 1000L;
        return (s / 60L) + ":" + String.format(Locale.US, "%02d", s % 60L);
    }

    static String writeProperties(Properties p) {
        StringWriter w = new StringWriter();
        try {
            p.store(w, null);
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
        return w.toString();
    }

    static Properties readProperties(String raw) {
        Properties p = new Properties();
        try {
            p.load(new StringReader(raw == null ? "" : raw));
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
        return p;
    }

    /**
     * Pure-Java decision engine used by host unit tests to verify every state transition without
     * requiring an Android runtime or cold process restarts.
     */
    static final class LifecycleStateMachine {
        final List<String> order;
        final String homeId;
        final int cooldownMode;
        final int maxConsecutiveFailures;
        final long maxAccountMs;
        final int rotationCyclesTarget;
        String phase;
        int index;
        int rotationCycle = 1;
        int consecutiveFailures;
        long phaseStartedMs;
        long accountStartedMs;
        long mapShownMs = -1L;
        boolean cleanupRetried;
        long cleanupRetryUntilMs;
        int restarts;
        boolean startedHere;
        final List<String> results = new ArrayList<>();
        final List<String> log = new ArrayList<>();

        LifecycleStateMachine(List<String> order, String currentId, int cooldownMode, long nowMs) {
            this(order, currentId, cooldownMode, nowMs,
                DEFAULT_MAX_CONSECUTIVE_FAILURES,
                DEFAULT_MAX_MINUTES_PER_ACCOUNT * 60_000L,
                DEFAULT_ROTATION_CYCLES);
        }

        LifecycleStateMachine(List<String> order, String currentId, int cooldownMode, long nowMs,
                              int maxConsecutiveFailures, long maxAccountMs, int rotationCyclesTarget) {
            if (order == null || order.isEmpty()) throw new IllegalArgumentException("Empty account order");
            this.order = new ArrayList<>(order);
            this.homeId = this.order.get(0);
            this.cooldownMode = cooldownMode;
            this.maxConsecutiveFailures = Math.max(0, maxConsecutiveFailures);
            this.maxAccountMs = Math.max(0L, maxAccountMs);
            this.rotationCyclesTarget = Math.max(0, rotationCyclesTarget);
            this.index = 0;
            this.phaseStartedMs = nowMs;
            this.log.add(EV_START + " accounts=" + order.size());
            this.phase = homeId.equals(currentId) ? PHASE_WAITING_READY : PHASE_SWITCHING;
        }

        String targetId() {
            if (PHASE_RETURNING.equals(phase)) return homeId;
            return index >= 0 && index < order.size() ? order.get(index) : homeId;
        }

        private boolean recordFailureAndCheckBreaker(long nowMs, String currentId, String reason) {
            consecutiveFailures++;
            if (maxConsecutiveFailures > 0 && consecutiveFailures >= maxConsecutiveFailures) {
                log.add(EV_CIRCUIT_BREAKER + " " + consecutiveFailures + " " + reason);
                if (!homeId.equals(currentId)) enter(PHASE_RETURNING, nowMs);
                else phase = PHASE_IDLE;
                return true;
            }
            return false;
        }

        void onSwitchFailed(long nowMs, String reason) {
            log.add(EV_SWITCH_FAILED + " " + index + " " + reason);
            if (PHASE_RETURNING.equals(phase)) {
                log.add(EV_FATAL + " return-failed");
                phase = PHASE_IDLE;
                return;
            }
            if (recordFailureAndCheckBreaker(nowMs, homeId, reason)) return;
            log.add(EV_SKIP + " " + index);
            results.add(order.get(index) + ": skipped (" + reason + ")");
            advance(nowMs, order.get(index));
        }

        void onTick(long nowMs, String currentId, boolean switcherReady, boolean automationReady,
                    boolean mapShown, long cooldownMs, boolean planActive, String planResult, boolean cleanupFailed) {
            onTick(nowMs, currentId, switcherReady, automationReady, mapShown, cooldownMs,
                planActive, planResult, cleanupFailed, false);
        }

        void onTick(long nowMs, String currentId, boolean switcherReady, boolean automationReady,
                    boolean mapShown, long cooldownMs, boolean planActive, String planResult,
                    boolean cleanupFailed, boolean sniperReturnPending) {
            long elapsed = nowMs - phaseStartedMs;
            if (PHASE_SWITCHING.equals(phase)) {
                String target = order.get(index);
                if (target.equals(currentId)) {
                    consecutiveFailures = 0;
                    log.add(EV_SWITCH_SUCCESS + " " + index);
                    enter(PHASE_WAITING_READY, nowMs);
                } else if (elapsed > SWITCH_MS) {
                    log.add(EV_SWITCH_TIMEOUT + " " + index);
                    if (recordFailureAndCheckBreaker(nowMs, currentId, "switch timeout")) return;
                    log.add(EV_SKIP + " " + index);
                    results.add(target + ": skipped (switch timeout)");
                    advance(nowMs, currentId);
                } else if (sniperReturnPending) {
                    log.add(EV_SNIPER_RETURN_WAIT + " " + index);
                } else if (switcherReady) {
                    log.add(EV_SAVE_DRAIN + " " + index);
                    log.add(EV_SWITCH_ATTEMPT + " " + index);
                }
            } else if (PHASE_WAITING_READY.equals(phase)) {
                String target = order.get(index);
                if (!target.equals(currentId)) {
                    enter(PHASE_SWITCHING, nowMs);
                } else if (!switcherReady || !automationReady) {
                    if (elapsed > READY_MS) {
                        log.add(EV_READY_TIMEOUT + " " + index);
                        if (recordFailureAndCheckBreaker(nowMs, currentId, "game not ready")) return;
                        log.add(EV_SKIP + " " + index);
                        results.add(target + ": skipped (game not ready)");
                        advance(nowMs, currentId);
                    }
                } else if (!mapShown) {
                    mapShownMs = -1L;
                    if (elapsed > LOAD_MS) {
                        if (restarts >= MAX_RESTARTS) {
                            log.add(EV_READY_TIMEOUT + " " + index);
                            if (recordFailureAndCheckBreaker(nowMs, currentId, "stuck loading")) return;
                            log.add(EV_SKIP + " " + index);
                            results.add(target + ": skipped (stuck loading)");
                            advance(nowMs, currentId);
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
                    // waiting for post-switch settle buffer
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
                    startedHere = true;
                    log.add(EV_PLAN_START + " " + index);
                    enter(PHASE_RUNNING, nowMs);
                    startedHere = true;
                }
            } else if (PHASE_RUNNING.equals(phase)) {
                if (maxAccountMs > 0L && nowMs - accountStartedMs > maxAccountMs) {
                    log.add(EV_WATCHDOG + " " + index);
                    results.add(order.get(index) + ": watchdog");
                    advance(nowMs, currentId);
                    return;
                }
                if (planActive) return;
                String target = order.get(index);
                if (cleanupRetryUntilMs > 0L) {
                    if (nowMs < cleanupRetryUntilMs) return;
                    cleanupRetryUntilMs = 0L;
                    log.add(EV_PLAN_FAILED + " " + index + " " + planResult);
                    results.add(target + ": failed");
                    advance(nowMs, currentId);
                    return;
                }
                if (!startedHere) {
                    log.add(EV_PLAN_FAILED + " " + index + " interrupted");
                    results.add(target + ": interrupted");
                } else if (cleanupFailed) {
                    if (!cleanupRetried) {
                        cleanupRetried = true;
                        cleanupRetryUntilMs = nowMs + CLEANUP_RETRY_MS;
                        log.add(EV_CLEANUP_RETRY + " " + index);
                        return;
                    }
                    log.add(EV_PLAN_FAILED + " " + index + " " + planResult);
                    results.add(target + ": failed");
                } else {
                    consecutiveFailures = 0;
                    log.add(EV_PLAN_DONE + " " + index);
                    results.add(target + ": done");
                }
                advance(nowMs, currentId);
            } else if (PHASE_RETURNING.equals(phase)) {
                if (homeId.equals(currentId)) {
                    log.add(EV_SWITCH_SUCCESS + " home");
                    log.add(EV_COMPLETE);
                    phase = PHASE_IDLE;
                } else if (elapsed > SWITCH_MS) {
                    log.add(EV_FATAL + " return-timeout");
                    phase = PHASE_IDLE;
                } else if (switcherReady) {
                    log.add(EV_SAVE_DRAIN + " home");
                    log.add(EV_SWITCH_ATTEMPT + " home");
                }
            }
        }

        private void enter(String next, long nowMs) {
            phase = next;
            phaseStartedMs = nowMs;
            mapShownMs = -1L;
            cleanupRetried = false;
            cleanupRetryUntilMs = 0L;
            restarts = 0;
            startedHere = false;
            if (PHASE_RUNNING.equals(next)) accountStartedMs = nowMs;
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
