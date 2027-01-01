package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;

/** The compact and expanded Automation Manager AOD. UI updates are paced at one per second. */
final class AmAmoledStatsView extends FrameLayout {
    private static final int INK = 0xffedf3f1, MUTED = 0xffa2afad, DIM = 0xff889792;
    private static final int MINT = 0xff91e7cc, RULE = 0xff222926, WARNING = 0xffffb38e;
    private static final String UNKNOWN = "—";

    private final AmAmoledSession session;
    private final AmAodPreferences display;
    private final Runnable exit, minimize, manager, openExtreme;
    private final Runnable tick = this::refresh;
    private final Runnable immersive = this::hideBars;
    private final NumberFormat numbers = NumberFormat.getIntegerInstance();
    private final LocalTimeClock gameClock = new LocalTimeClock();
    private final AmAodDiagnostics diagnostics = new AmAodDiagnostics();
    private final RuntimeHealth runtime = new RuntimeHealth();
    private final LinearLayout layout;
    private final ScrollView scroll;
    private final LinearLayout clockGroup;
    private final TextClock deviceTime, date;
    private final TextView gameTime, account, level, activityTitle, activityState, activityDetail;
    private final TextView issueTitle, impact, recovery, lastSuccess, checks, historyLog, rotationLog, scheduler;
    private final TextView rotCycle, rotTimer, rotPrev, rotNext, rotRule, queue;
    private final TextView defending, defenderCoins, battleTitle, battleElapsed, battleMessage;
    private final TextView bag, balls, particles, boosts, dailyIncense, cooldown, gameState, adapter;
    private final TextView[] sessionValues = new TextView[6], runValues = new TextView[6];
    private final TextView runProfile;
    private final LinearLayout battleBox, battleLogRows, defenderRows, tableBox, tableRows;
    private final Section activity, rotation, outcomes, resources, health, history, profileTotals;
    private final Button pause, preset, profileDetails;
    private final FrameLayout progressFrame;
    private final ProgressRing progress;
    private final TextView progressLabel;
    private org.json.JSONObject speciesNames;
    private boolean speciesLoaded;
    private boolean requested, expanded;
    private long lastTableTick = -1;
    private String tableFingerprint = "";

    private final android.view.Window coverWindow;

    AmAmoledStatsView(Context context, android.view.Window coverWindow, AmAmoledSession session, Runnable openAod, Runnable minimize,
                      Runnable manager, Runnable settings, Runnable returnToGame, Runnable exit) {
        super(context);
        this.coverWindow = coverWindow;
        this.session = session;
        this.openExtreme = openAod;
        this.minimize = minimize;
        this.manager = manager;
        this.exit = exit;
        display = new AmAodPreferences(context);
        requested = SessionStats.requestAmoledBaseline(session);
        setBackgroundColor(Color.BLACK);
        setKeepScreenOn(true);
        setFocusableInTouchMode(true);
        setClickable(true);
        if (Build.VERSION.SDK_INT >= 28) setAccessibilityPaneTitle("Automation Manager AOD");

        layout = column();
        layout.setPadding(dp(16), dp(8), dp(16), dp(10));
        addView(layout, new LayoutParams(-1, -1));
        LinearLayout tools = row();
        TextView brand = text("PGRazor", 16, MINT);
        brand.setTypeface(Theme.medium());
        tools.addView(brand, new LinearLayout.LayoutParams(0, -2, 1f));
        tools.addView(button("Extreme", openAod, false));
        tools.addView(button("Razor", settings, false));
        tools.addView(button("Manager", manager, false));
        tools.addView(button("Display", this::showDisplayOptions, false));
        layout.addView(tools, new LinearLayout.LayoutParams(-1, -2));

        scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        layout.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout content = column();
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));

        clockGroup = column();
        date = clock("EEE, MMM d", "EEE, MMM d", 13, MINT);
        deviceTime = clock("hm", "Hm", 60, INK);
        deviceTime.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        gameTime = text("", 13, MUTED);
        deviceTime.setAccessibilityTraversalAfter(date.getId());
        clockGroup.addView(date);
        clockGroup.addView(deviceTime);
        clockGroup.addView(gameTime);
        content.addView(clockGroup, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout profile = row();
        profile.setPadding(0, dp(5), 0, dp(8));
        account = text("", 16, INK);
        account.setTypeface(Theme.medium());
        profile.addView(account, new LinearLayout.LayoutParams(0, -2, 1f));
        level = text("", 12, MUTED);
        profile.addView(level);
        content.addView(profile, new LinearLayout.LayoutParams(-1, -2));

        activityState = text("", 12, MINT);
        activityState.setLetterSpacing(.08f);
        activityTitle = text("", 26, INK);
        activityTitle.setTypeface(Theme.medium());
        if (Build.VERSION.SDK_INT >= 28) activityTitle.setAccessibilityHeading(true);
        content.addView(activityState);
        content.addView(activityTitle);
        progressFrame = new FrameLayout(context);
        progress = new ProgressRing(context);
        progressLabel = text("", 16, INK);
        progressLabel.setGravity(Gravity.CENTER);
        progressFrame.addView(progress, new LayoutParams(-1, -1));
        progressFrame.addView(progressLabel, new LayoutParams(-1, -1));
        content.addView(progressFrame);
        preset = button("Expand dashboard", this::toggleMode, true);
        LinearLayout.LayoutParams presetParams = new LinearLayout.LayoutParams(-1, -2);
        presetParams.setMargins(0, dp(8), 0, dp(8));
        content.addView(preset, presetParams);

        health = new Section(content, "Health & diagnostics");
        issueTitle = addText(health.body, 16, WARNING);
        gameState = metric(health.body, "Game state");
        adapter = metric(health.body, "Adapter");
        scheduler = metric(health.body, "Game scheduler");
        impact = addText(health.body, 13, INK);
        lastSuccess = metric(health.body, "Last sampled gains");
        recovery = addText(health.body, 13, MUTED);
        checks = addText(health.body, 12, DIM);
        LinearLayout recoveryActions = row();
        addAction(recoveryActions, "Check game state", () -> {
            updateDashboard(SystemClock.elapsedRealtime());
            diagnostics.check(System.currentTimeMillis());
            updateHistory();
        });
        addAction(recoveryActions, "Manager settings", manager);
        health.body.addView(recoveryActions);

        activity = new Section(content, "Live activity");
        activityDetail = addText(activity.body, 14, INK);
        battleBox = column();
        LinearLayout battleHeader = row();
        battleTitle = text("", 15, MINT);
        battleHeader.addView(battleTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        battleElapsed = text("", 13, MUTED);
        battleHeader.addView(battleElapsed);
        battleBox.addView(battleHeader);
        battleMessage = addText(battleBox, 13, INK);
        battleLogRows = column();
        battleBox.addView(battleLogRows);
        activity.body.addView(battleBox);

        rotation = new Section(content, "Profiles & rotation");
        rotCycle = metric(rotation.body, "Rotation");
        rotTimer = metric(rotation.body, "Visit");
        rotPrev = metric(rotation.body, "Previous slot");
        rotNext = metric(rotation.body, "Next profile");
        rotRule = metric(rotation.body, "Switch rule");
        queue = addText(rotation.body, 13, INK);
        profileDetails = button("View profile run stats", this::showProfileDetails, false);
        rotation.body.addView(profileDetails, new LinearLayout.LayoutParams(-1, -2));
        rotation.body.addView(button("Manage profiles & rotation", manager, false));

        outcomes = new Section(content, "Outcomes");
        addOutcomeRow("", "AOD session", "Manager run", -1);
        String[] metrics = {"Time", "Caught", "PokéStop spins", "XP", "Stardust", "Distance"};
        for (int i = 0; i < metrics.length; i++) addOutcomeRow(metrics[i], UNKNOWN, UNKNOWN, i);
        runProfile = addText(outcomes.body, 12, MUTED);

        resources = new Section(content, "Bonuses & resources");
        boosts = metric(resources.body, "Active boosts");
        dailyIncense = metric(resources.body, "Daily Incense");
        cooldown = metric(resources.body, "Cooldown");
        bag = metric(resources.body, "Item bag");
        balls = metric(resources.body, "Poké / Great / Ultra");
        particles = addText(resources.body, 13, MUTED);
        defending = metric(resources.body, "Defending");
        defenderCoins = metric(resources.body, "Coins today");
        defenderRows = column();
        resources.body.addView(defenderRows);

        history = new Section(content, "History");
        historyLog = addText(history.body, 12, INK);
        addText(history.body, "Rotation events", 12, MINT);
        rotationLog = addText(history.body, 12, INK);

        profileTotals = new Section(content, "AMOLED totals by profile");
        tableBox = column();
        tableRows = column();
        tableBox.addView(tableRows);
        tableBox.addView(button("Reset profile totals", this::confirmReset, false));
        profileTotals.body.addView(tableBox);

        LinearLayout footer = row();
        pause = addAction(footer, "Pause", this::togglePause);
        addAction(footer, "Return to game", returnToGame);
        addAction(footer, "Exit AMOLED", exit);
        layout.addView(footer, new LinearLayout.LayoutParams(-1, -2));
        applyMode();
    }

    private final class Section {
        final Button header;
        final LinearLayout body;
        final String title;
        boolean open;
        String summary = "";

        Section(LinearLayout parent, String title) {
            this.title = title;
            View divider = new View(getContext());
            divider.setBackgroundColor(RULE);
            parent.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
            header = button(title, () -> {
                setExpanded(!open);
                updateDashboard(SystemClock.elapsedRealtime());
            }, false);
            header.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            if (Build.VERSION.SDK_INT >= 28) header.setAccessibilityHeading(true);
            parent.addView(header, new LinearLayout.LayoutParams(-1, -2));
            body = column();
            body.setPadding(dp(6), 0, dp(6), dp(10));
            parent.addView(body, new LinearLayout.LayoutParams(-1, -2));
            setExpanded(false);
        }

        void setExpanded(boolean value) {
            open = value;
            body.setVisibility(value ? VISIBLE : GONE);
            updateHeader();
        }

        void summarize(String value) {
            summary = value;
            updateHeader();
        }

        void updateHeader() {
            setText(header, (open ? "⌃  " : "⌄  ") + title
                    + (summary.isEmpty() || open ? "" : "  ·  " + summary));
            if (Build.VERSION.SDK_INT >= 30) header.setStateDescription(open ? "Expanded" : "Collapsed");
        }
    }

    private void toggleMode() {
        display.setExpanded(!expanded);
        applyMode();
        updateDashboard(SystemClock.elapsedRealtime());
        scroll.smoothScrollTo(0, 0);
    }

    private void applyMode() {
        expanded = display.expanded();
        int alignment = expanded ? Gravity.START : Gravity.CENTER_HORIZONTAL;
        clockGroup.setGravity(alignment);
        date.setGravity(alignment);
        deviceTime.setGravity(alignment);
        gameTime.setGravity(alignment);
        clockGroup.setPadding(0, dp(expanded ? 4 : 12), 0, dp(expanded ? 8 : 14));
        deviceTime.setTextSize(expanded ? 30 : 60);
        setText(preset, expanded ? "Compact view  ⌃" : "Expand dashboard  ⌄");
        activity.setExpanded(expanded);
        rotation.setExpanded(expanded);
        outcomes.setExpanded(expanded);
        if (!expanded) {
            resources.setExpanded(false);
            health.setExpanded(false);
            history.setExpanded(false);
            profileTotals.setExpanded(false);
        }
    }

    private static void showImmersive(AlertDialog dialog) {
        android.view.Window window = dialog.getWindow();
        if (window != null) Pad.protectAodBars(window.getDecorView());
        dialog.show();
        Pad.hideSystemBars(window);
    }

    private void showDisplayOptions() {
        Context context = getContext();
        if (!(context instanceof Activity)) return;
        AlertDialog dialog = new AlertDialog.Builder(context, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("AOD display")
                .setItems(new String[]{expanded ? "Compact view" : "Expanded view", "Extreme clock",
                        "Game clock · " + (display.gameClock() ? "On" : "Off"),
                        "Bonus timers · " + (display.bonuses() ? "On" : "Off"), "Minimize"}, (d, index) -> {
                    switch (index) {
                        case 0: toggleMode(); break;
                        case 1: openExtreme.run(); break;
                        case 2: display.setGameClock(!display.gameClock()); updateDashboard(SystemClock.elapsedRealtime()); break;
                        case 3: display.setBonuses(!display.bonuses()); updateDashboard(SystemClock.elapsedRealtime()); break;
                        case 4: minimize.run(); break;
                    }
                })
                .setNegativeButton("Close", null)
                .create();
        DialogLifecycle.bind((Activity) context, dialog, null);
        showImmersive(dialog);
    }

    private void confirmReset() {
        Context context = getContext();
        if (!(context instanceof Activity)) return;
        AlertDialog dialog = new AlertDialog.Builder(context, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Reset AMOLED totals?")
                .setMessage("Clear the cumulative AMOLED totals for all profiles.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reset", (d, button) -> {
                    AmProfileStatsStore.resetAll();
                    refreshTable();
                }).create();
        DialogLifecycle.bind((Activity) context, dialog, null);
        showImmersive(dialog);
    }

    private void togglePause() {
        if (AutomationManager.paused()) {
            String error = Control.resumeAutomationManager();
            if (error != null) Toast.makeText(getContext(), error, Toast.LENGTH_LONG).show();
        } else Control.pauseAutomationManager();
        updateDashboard(SystemClock.elapsedRealtime());
    }

    void show() {
        setVisibility(VISIBLE);
        requestFocus();
        scheduleImmersive();
        refresh();
    }

    void close() {
        removeCallbacks(tick);
        removeCallbacks(immersive);
        SessionStats.closeAmoled(session);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestFocus();
        scheduleImmersive();
        refresh();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        removeCallbacks(immersive);
        super.onDetachedFromWindow();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) scheduleImmersive();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        boolean handled = super.dispatchTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_UP) scheduleImmersive();
        return handled;
    }

    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= 28 && layout != null) {
            android.view.DisplayCutout cutout = insets.getDisplayCutout();
            int left = dp(16) + (cutout == null ? 0 : cutout.getSafeInsetLeft());
            int top = dp(8) + (cutout == null ? 0 : cutout.getSafeInsetTop());
            int right = dp(16) + (cutout == null ? 0 : cutout.getSafeInsetRight());
            int bottom = dp(10) + (cutout == null ? 0 : cutout.getSafeInsetBottom());
            if (layout.getPaddingTop() != top || layout.getPaddingLeft() != left
                    || layout.getPaddingRight() != right || layout.getPaddingBottom() != bottom)
                layout.setPadding(left, top, right, bottom);
        }
        if (Build.VERSION.SDK_INT >= 30 && (insets.isVisible(WindowInsets.Type.statusBars())
                || insets.isVisible(WindowInsets.Type.navigationBars()))) scheduleImmersive();
        return super.onApplyWindowInsets(insets);
    }

    private void scheduleImmersive() {
        if (!isShown() || !hasWindowFocus()) return;
        removeCallbacks(immersive);
        postOnAnimation(immersive);
    }

    private void hideBars() {
        if (isShown() && hasWindowFocus() && getContext() instanceof Activity) {
            Pad.protectAodBars(this);
            Pad.hideSystemBars(coverWindow);
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event);
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) exit.run();
        return true;
    }

    private void refresh() {
        removeCallbacks(tick);
        if (!SessionStats.amoledActive(session)) {
            post(() -> { if (isAttachedToWindow()) exit.run(); });
            return;
        }
        if (!requested) requested = SessionStats.requestAmoledBaseline(session);
        long now = SystemClock.elapsedRealtime();
        session.recordElapsedTick(now);
        if (isShown() && getWindowVisibility() == VISIBLE && !Control.pocketBlackout())
            updateDashboard(now);
        postDelayed(tick, 1000L - session.elapsedMs(now) % 1000L);
    }

    private void updateDashboard(long now) {
        AutoGym.requestToday();
        long wall = System.currentTimeMillis();
        boolean active = AutomationManager.active();
        boolean paused = AutomationManager.paused();
        boolean rotating = AutomationManagerMultiAccount.running();
        boolean mapReady = Control.automationMapReady();
        boolean encounter = Control.catchScreenVisible();
        BattleFeed.Frame battle = BattleFeed.current();
        AutomationManager.DashboardActivity step = AutomationManager.dashboardActivity();
        boolean walking = step.step != null && step.step.kind == AutomationManagerPlan.Kind.WALK;
        boolean catchOnly = active && AutomationManager.dashboardCatchOnly();
        boolean connected = Control.connected();
        String schedulerState = schedulerState(now);
        boolean stalled = "faulted".equals(schedulerState) || "no-pulse-progress".equals(schedulerState)
                || "stopped".equals(schedulerState);
        AmAodDiagnostics.State state = diagnostics.observe(now, wall, active, paused, rotating, connected,
                Control.automationReady() && Control.vgpReady(), mapReady, Control.mapShown(),
                encounter || battle != null, catchOnly, walking && AutoWalkDynamic.waiting(), stalled);

        String trainer = accountName();
        setText(account, trainer);
        int value = AccountProfiles.verifiedTrainerLevel();
        setText(level, value > 0 ? "Lv. " + numbers.format(value) : "");
        gameTime.setVisibility(display.gameClock() ? VISIBLE : GONE);
        if (display.gameClock()) {
            String clock = gameClock.label(Control.currentLatitude(), Control.currentLongitude(), wall,
                    DateFormat.is24HourFormat(getContext()), Locale.getDefault());
            setText(gameTime, "Game time  ·  " + clock);
        }

        String finished = step.allSkipped() ? "Activities skipped"
                : step.outcome == AutomationManagerVisit.Outcome.COMPLETE ? "Activities complete"
                : step.outcome == AutomationManagerVisit.Outcome.PARTIAL ? "Activities partially complete" : "Activities failed";
        String title = step.step != null ? step.step.title()
                : step.completed ? finished
                : active ? (step.count == 0 ? "No activities" : "Automation Manager")
                : AutoGym.running() ? "Auto Gym" : rotating ? "Profile rotation" : "Automation Manager";
        String headline = paused ? "Paused" : state.attention() ? state.label : active ? "Live"
                : rotating ? "Switching profile" : AutoGym.running() ? "Live" : "Idle";
        activityState.setTextColor(state.attention() ? WARNING : MINT);
        setText(activityState, headline + (step.position > 0 ? "  /  " + step.position + " of " + step.count : ""));
        setText(activityTitle, title);
        diagnostics.activity(wall, step.position > 0 ? "Activity " + step.position + " · " + title
                : step.completed ? finished : "");
        String detail = step.status;
        if (detail.isEmpty()) {
            detail = AutoGym.running() ? AutoGym.status()
                    : step.step != null ? "Starting " + step.step.title()
                    : active ? (step.count == 0 ? "Add an activity first" : "Starting activity…")
                    : rotating ? "Waiting for profile readiness" : "Manager idle";
        }
        if (paused) detail = "Paused  ·  " + detail;
        setText(activityDetail, detail);
        activity.summarize(battle == null ? (walking ? "Auto-walk" : headline) : battle.title);
        if (activity.open) refreshBattle(battle);
        updateProgress(walking);
        pause.setEnabled(active);
        pause.setTextColor(active ? INK : DIM);
        setText(pause, paused ? "Resume" : "Pause");

        AmAmoledSession.Totals totals = session.dashboardTotals();
        if (totals != null) diagnostics.outcome(wall, totals.caught, totals.stops);
        String game = encounter ? "Encounter" : battle != null ? battle.title
                : mapReady ? "Map ready" : Control.mapShown() ? "Map readiness unavailable" : "Waiting for map";
        health.summarize(state.attention() ? state.label : game);
        health.header.setTextColor(state.attention() ? WARNING : INK);
        if (health.open) updateHealth(state, now, game, connected, schedulerState, active, step.position);
        if (health.open || history.open) updateHistory();

        updateRotation(now);

        outcomes.summarize(totals == null ? "Waiting for counters" : numbers.format(totals.caught) + " caught");
        if (outcomes.open) {
            String id = AccountProfiles.verified() ? AccountProfiles.currentId() : "";
            AmAodHandoff run = SessionStats.latestManagerRun(id, now);
            setOutcomeValues(sessionValues, totals, session.elapsedMs(now));
            setOutcomeValues(runValues, run.totals, run.totals != null || run.elapsedMs > 0 ? run.elapsedMs : -1);
            setText(runProfile, "Latest Manager visit  ·  " + trainer);
        }
        if (resources.open) updateResources(now);
        profileTotals.summarize("Cumulative");
        long tableTick = now / 3000L;
        if (profileTotals.open && tableTick != lastTableTick) {
            lastTableTick = tableTick;
            refreshTable();
        }
    }

    private void updateProgress(boolean walking) {
        int goal = walking ? AutoWalkDynamic.dashboardGoal() : 0;
        progressFrame.setVisibility(goal > 0 ? VISIBLE : GONE);
        if (goal <= 0) return;
        int completed = AutomationManager.walkSpins();
        progress.setProgress(completed, goal, !expanded);
        int height = dp(expanded ? 26 : 112);
        if (progressFrame.getLayoutParams() == null || progressFrame.getLayoutParams().height != height)
            progressFrame.setLayoutParams(new LinearLayout.LayoutParams(-1, height));
        setText(progressLabel, numbers.format(completed) + " / " + numbers.format(goal) + (expanded ? " spins" : "\nspins"));
    }

    private String schedulerState(long now) {
        if (!NativeCore.touchBound) return "";
        try {
            runtime.sample(now, hasWindowFocus(), NativeCore.runtimeHealth());
            return runtime.state();
        } catch (LinkageError unavailable) {
            return "";
        }
    }

    private void updateHealth(AmAodDiagnostics.State state, long now, String game, boolean connected,
                              String schedulerState, boolean active, int position) {
        setText(issueTitle, state.label + (state.attention() ? "  ·  " + duration(diagnostics.elapsed(now)) : ""));
        setText(gameState, game);
        setText(adapter, connected ? Control.vgpReady() ? "Autopilot ready" : "Waiting for Autopilot" : "Disconnected");
        setText(scheduler, schedulerLabel(schedulerState));
        String step = position > 0 ? " at activity " + position : "";
        String effect;
        String advice;
        switch (state) {
            case CONNECTION:
                effect = "Live game updates are interrupted.";
                advice = "Return to the game to restore the connection. Check game state once the map is visible.";
                break;
            case SCHEDULER:
                effect = "The game scheduler is unavailable or its pulse counter stopped advancing.";
                advice = "Return to the game, wait for gameplay to respond and check again.";
                break;
            case SUPPORT:
                effect = "The game or required automation support is still loading.";
                advice = "Return to the game and wait for the map and Autopilot to be ready.";
                break;
            case MAP_WAIT:
            case LOADING:
                effect = "The dashboard cannot confirm a ready map" + step + ".";
                advice = "Return to the game, close any open game view, then check game state when the map appears.";
                break;
            case CATCH_ONLY:
                effect = "Manager holds spin requests while it prioritizes catching.";
                advice = "Review the ball reserve and Catch-only thresholds in Manager settings.";
                break;
            case WALK_WAIT:
                effect = "Auto-walk is waiting for a nearby PokéStop.";
                advice = "Check nearby PokéStops on the game map.";
                break;
            case PAUSED:
                effect = "Manager paused" + step + ".";
                advice = "Use Resume to continue.";
                break;
            case ROTATING:
                effect = "Waiting for the profile handoff to finish.";
                advice = "Open Profiles & rotation for the current slot and switch rule.";
                break;
            case OTHER_SCREEN:
                effect = "The map is currently unconfirmed.";
                advice = "Use Check game state after returning to the map.";
                break;
            default:
                effect = active ? "Manager running" + step + "." : "No Manager activity is running.";
                advice = active ? "" : "Open Manager settings to start a run.";
        }
        setText(impact, effect);
        setText(recovery, advice);
        AmAodDiagnostics.Entry last = diagnostics.lastSuccess();
        setText(lastSuccess, last == null ? UNKNOWN : timestamp(last) + "  ·  " + last.detail);
    }

    private static String schedulerLabel(String state) {
        switch (state) {
            case "progressing": return "Pulses advancing";
            case "no-pulse-progress": return "No recent pulse";
            case "faulted": return "Fault reported";
            case "stopped": return "Stopped";
            case "observing": return "Waiting for pulse";
            case "background": return "Dashboard window out of focus";
            default: return UNKNOWN;
        }
    }

    private void updateHistory() {
        List<AmAodDiagnostics.Entry> entries = diagnostics.history();
        if (health.open) {
            checks.setVisibility(entries.isEmpty() ? GONE : VISIBLE);
            setText(checks, eventLines(entries, 4));
        }
        if (history.open) {
            setText(historyLog, entries.isEmpty() ? "No observations yet" : eventLines(entries, 24));
            setText(rotationLog, Control.concealUsername() ? "Hidden by Conceal username"
                    : AutomationManagerMultiAccount.recentEventsText(12));
        }
    }

    private String eventLines(List<AmAodDiagnostics.Entry> events, int limit) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < Math.min(events.size(), limit); i++) {
            if (i > 0) out.append('\n');
            AmAodDiagnostics.Entry event = events.get(i);
            out.append(timestamp(event)).append("  ").append(event.detail);
        }
        return out.toString();
    }

    private String timestamp(AmAodDiagnostics.Entry event) {
        return DateFormat.format(DateFormat.is24HourFormat(getContext()) ? "HH:mm:ss" : "h:mm:ss a",
                event.time).toString();
    }

    private void updateRotation(long now) {
        AutomationManagerMultiAccount.DashboardQueue data = AutomationManagerMultiAccount.dashboardQueue();
        String[] status = data == null ? null : AutomationManagerMultiAccount.aodRotationSummary();
        if (status == null) {
            rotation.summarize("Idle");
            if (!rotation.open) return;
            profileDetails.setVisibility(AutomationManagerMultiAccount.availableAccounts().isEmpty() ? GONE : VISIBLE);
            setText(rotCycle, "Idle");
            setText(rotTimer, UNKNOWN);
            setText(rotPrev, UNKNOWN);
            setText(rotNext, UNKNOWN);
            setText(rotRule, UNKNOWN);
            setText(queue, "No active profile queue");
            return;
        }
        int size = data.ids.size();
        int next = data.slot + 1 < size ? data.slot + 1 : data.hasNextCycle ? 0 : -1;
        boolean returning = AutomationManagerMultiAccount.PHASE_RETURNING.equals(data.phase);
        boolean conceal = Control.concealUsername();
        String visitLabel = conceal && !AutomationManagerMultiAccount.PHASE_RUNNING.equals(data.phase)
                ? (returning ? "Returning to starting profile" : "Waiting for profile") : status[1];
        String nextName = returning ? "Returning to starting profile"
                : next >= 0 ? profileName(data.ids.get(next), next) : "End of rotation";
        rotation.summarize(visitLabel + (next >= 0 && !returning ? "  •  Next " + nextName : ""));
        if (!rotation.open) return;
        profileDetails.setVisibility(VISIBLE);
        setText(rotCycle, status[0]);
        setText(rotTimer, visitLabel);
        setText(rotPrev, conceal ? "Profile " + (Math.floorMod(data.slot - 1, size) + 1) : status[2]);
        setText(rotNext, nextName);
        setText(rotRule, data.rule);
        String current = AccountProfiles.verified() ? AccountProfiles.currentId() : "";
        StringBuilder order = new StringBuilder();
        for (int i = 0; i < size; i++) {
            if (i > 0) order.append('\n');
            String id = data.ids.get(i);
            order.append(i + 1).append(".  ").append(profileName(id, i));
            if (current.equals(id)) order.append("  ·  Signed in");
            if (i == data.slot && !returning) order.append("  ·  Current slot");
            else if (i == next && !returning) order.append("  ·  Next");
            AmAodHandoff visit = SessionStats.latestManagerRun(id, now);
            if (visit.totals != null) {
                order.append("\n      ").append(duration(visit.elapsedMs)).append("  ·  ")
                        .append(numbers.format(visit.totals.caught)).append(" caught  ·  ")
                        .append(numbers.format(visit.totals.stops)).append(" spins");
            } else if (!current.equals(id)) {
                order.append("\n      No sampled run");
            }
        }
        setText(queue, order.toString());
    }

    private void showProfileDetails() {
        if (!(getContext() instanceof Activity)) return;
        List<AccountProfileStore.Profile> accounts = AutomationManagerMultiAccount.availableAccounts();
        if (accounts.isEmpty()) return;
        Activity host = (Activity) getContext();
        String[] profiles = new String[accounts.size()];
        for (int i = 0; i < profiles.length; i++) profiles[i] = profileName(accounts.get(i).id, i);
        AlertDialog dialog = new AlertDialog.Builder(host, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Latest Manager runs")
                .setItems(profiles, (d, index) -> {
                    AmAodHandoff run = SessionStats.latestManagerRun(accounts.get(index).id, SystemClock.elapsedRealtime());
                    AmAmoledSession.Totals gains = run.totals;
                    String info = gains == null ? "No sampled Manager run" : "Time  " + duration(run.elapsedMs)
                            + "\nCaught  " + format(gains.caught) + "\nPokéStop spins  " + format(gains.stops)
                            + "\nXP  " + format(gains.xp) + "\nStardust  " + format(gains.dust)
                            + "\nDistance  " + String.format(Locale.getDefault(), "%.2f km", gains.km);
                    AlertDialog details = new AlertDialog.Builder(host, android.R.style.Theme_Material_Dialog_Alert)
                            .setTitle(profiles[index]).setMessage(info).setPositiveButton("Close", null).create();
                    DialogLifecycle.bind(host, details, null);
                    showImmersive(details);
                }).setNegativeButton("Close", null).create();
        DialogLifecycle.bind(host, dialog, null);
        showImmersive(dialog);
    }

    private void updateResources(long now) {
        boolean showBonuses = display.bonuses();
        ((View) boosts.getParent()).setVisibility(showBonuses ? VISIBLE : GONE);
        ((View) dailyIncense.getParent()).setVisibility(showBonuses ? VISIBLE : GONE);
        if (showBonuses) {
            String boost = Control.activeBoostHoldReason();
            setText(boosts, boost.isEmpty() ? "None reported" : boost);
            long dailyLeft = EzDailies.dashboardIncenseLeft(now);
            setText(dailyIncense, dailyLeft > 0 ? duration(dailyLeft) + " left"
                    : OneShotAutomation.incenseRunning() ? OneShotAutomation.incenseStatus() : "Inactive");
        }
        long wait = Cooldown.remaining();
        setText(cooldown, !Control.locationKnown() ? UNKNOWN : wait > 0 ? duration(wait) + " left" : "Clear");
        Control.BagStock stock = Control.bagStock();
        setText(bag, stock.sampledAt == 0 ? UNKNOWN : numbers.format(stock.total) + " / "
                + numbers.format(stock.capacity) + sampleAge(stock.ageSeconds()));
        setText(balls, stock.ballsSampledAt == 0 ? UNKNOWN : format(stock.poke) + " / "
                + format(stock.great) + " / " + format(stock.ultra) + sampleAge(stock.ballsAgeSeconds()));
        setText(particles, AutoMax.mpSummary());
        refreshDefenders();
    }

    private static String sampleAge(long age) {
        return age > 15 ? " · " + duration(age * 1000L) + " ago" : "";
    }

    private void setOutcomeValues(TextView[] fields, AmAmoledSession.Totals totals, long elapsed) {
        setText(fields[0], elapsed < 0 ? UNKNOWN : duration(elapsed));
        setText(fields[1], totals == null ? UNKNOWN : format(totals.caught));
        setText(fields[2], totals == null ? UNKNOWN : format(totals.stops));
        setText(fields[3], totals == null ? UNKNOWN : format(totals.xp));
        setText(fields[4], totals == null ? UNKNOWN : format(totals.dust));
        setText(fields[5], totals == null ? UNKNOWN : String.format(Locale.getDefault(), "%.2f km", totals.km));
    }

    private String format(long value) { return value < 0 ? UNKNOWN : numbers.format(value); }

    private static String duration(long milliseconds) {
        return DateUtils.formatElapsedTime(milliseconds / 1000L);
    }

    private String profileName(String id, int index) {
        if (Control.concealUsername()) return "Profile " + (index + 1);
        AccountProfileStore.Profile profile = AccountSwitcher.profile(id);
        return profile == null ? "Profile " + (index + 1) : profile.trainer.isEmpty() ? profile.label : profile.trainer;
    }

    private String accountName() {
        if (Control.concealUsername()) return Control.concealUsernameText();
        if (!AccountProfiles.verified()) return "Account unavailable";
        AccountProfileStore store = AccountProfiles.store();
        AccountProfileStore.Profile profile = store == null ? null : store.get(AccountProfiles.currentId());
        if (profile == null) return "Account unavailable";
        return profile.trainer.isEmpty() ? profile.label : profile.trainer;
    }

    private void addOutcomeRow(String label, String aod, String run, int index) {
        LinearLayout row = row();
        row.setPadding(0, dp(4), 0, dp(4));
        row.addView(text(label, 13, MUTED), new LinearLayout.LayoutParams(0, -2, 1.05f));
        TextView aodValue = text(aod, 13, INK);
        TextView runValue = text(run, 13, MINT);
        aodValue.setGravity(Gravity.END);
        runValue.setGravity(Gravity.END);
        row.addView(aodValue, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(runValue, new LinearLayout.LayoutParams(0, -2, 1f));
        if (index >= 0) {
            sessionValues[index] = aodValue;
            runValues[index] = runValue;
        }
        outcomes.body.addView(row);
    }

    private TextView metric(LinearLayout parent, String title) {
        LinearLayout row = row();
        row.setPadding(0, dp(3), 0, dp(3));
        TextView label = text(title, 13, MUTED);
        TextView value = text(UNKNOWN, 13, INK);
        value.setGravity(Gravity.END);
        value.setId(generateViewId());
        label.setLabelFor(value.getId());
        row.addView(label, new LinearLayout.LayoutParams(0, -2, .85f));
        row.addView(value, new LinearLayout.LayoutParams(0, -2, 1.15f));
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return value;
    }

    private LinearLayout column() {
        LinearLayout value = new LinearLayout(getContext());
        value.setOrientation(LinearLayout.VERTICAL);
        return value;
    }

    private LinearLayout row() {
        LinearLayout value = new LinearLayout(getContext());
        value.setGravity(Gravity.CENTER_VERTICAL);
        return value;
    }

    private TextView text(String title, float size, int color) {
        TextView value = new TextView(getContext());
        value.setText(title);
        value.setTextSize(size);
        value.setTextColor(color);
        return value;
    }

    private TextView addText(LinearLayout parent, int size, int color) {
        return addText(parent, "", size, color);
    }

    private TextView addText(LinearLayout parent, String label, int size, int color) {
        TextView value = text(label, size, color);
        value.setPadding(0, dp(4), 0, dp(4));
        parent.addView(value, new LinearLayout.LayoutParams(-1, -2));
        return value;
    }

    private TextClock clock(String skeleton12, String skeleton24, int size, int color) {
        TextClock value = new TextClock(getContext());
        value.setId(generateViewId());
        value.setFormat12Hour(DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton12));
        value.setFormat24Hour(DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton24));
        value.setTextSize(size);
        value.setTextColor(color);
        value.setIncludeFontPadding(false);
        return value;
    }

    private Button button(String label, Runnable action, boolean primary) {
        Button view = new Button(getContext());
        view.setAllCaps(false);
        view.setText(label);
        view.setTextSize(12);
        view.setTextColor(primary ? 0xff061e16 : INK);
        view.setMinHeight(dp(48));
        view.setMinimumHeight(dp(48));
        view.setMinWidth(dp(48));
        view.setMinimumWidth(dp(48));
        view.setPadding(dp(6), dp(4), dp(6), dp(4));
        view.setStateListAnimator(null);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30ffffff),
                SettingsUi.rounded(getContext(), primary ? MINT : 0xff0e1311, 10), null));
        view.setOnClickListener(v -> action.run());
        return view;
    }

    private Button addAction(LinearLayout parent, String label, Runnable action) {
        Button value = button(label, action, false);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, "Return to game".equals(label) ? 1.35f : 1f);
        params.setMargins(dp(2), dp(6), dp(2), 0);
        parent.addView(value, params);
        return value;
    }

    private int dp(int value) { return Theme.dp(getContext(), value); }

    private final class ProgressRing extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arc = new RectF();
        private float fraction;
        private boolean circular = true;

        ProgressRing(Context context) { super(context); }

        void setProgress(int completed, int goal, boolean circular) {
            float next = Math.min(1f, Math.max(0f, (float) completed / goal));
            if (fraction == next && this.circular == circular) return;
            fraction = next;
            this.circular = circular;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            paint.setColor(RULE);
            if (!circular) {
                paint.setStyle(Paint.Style.FILL);
                canvas.drawRoundRect(0, getHeight() - dp(3), getWidth(), getHeight(), dp(2), dp(2), paint);
                paint.setColor(MINT);
                canvas.drawRoundRect(0, getHeight() - dp(3), getWidth() * fraction, getHeight(), dp(2), dp(2), paint);
                return;
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(3));
            paint.setStrokeCap(Paint.Cap.ROUND);
            float radius = Math.min(getWidth(), getHeight()) / 2f - dp(5);
            float x = getWidth() / 2f, y = getHeight() / 2f;
            if (radius <= 0) return;
            arc.set(x - radius, y - radius, x + radius, y + radius);
            canvas.drawOval(arc, paint);
            paint.setColor(MINT);
            if (fraction > 0f) canvas.drawArc(arc, -90, 360 * fraction, false, paint);
        }
    }
    private void refreshBattle(BattleFeed.Frame frame) {
        if (frame == null) {
            battleBox.setVisibility(View.GONE);
            return;
        }
        battleBox.setVisibility(View.VISIBLE);
        setText(battleTitle, frame.title);
        setText(battleElapsed, frame.elapsed);
        boolean hasMessage = frame.message != null && !frame.message.isEmpty();
        battleMessage.setVisibility(hasMessage ? View.VISIBLE : View.GONE);
        if (hasMessage) setText(battleMessage, frame.message);
        int count = frame.log == null ? 0 : frame.log.length;
        while (battleLogRows.getChildCount() > count) battleLogRows.removeViewAt(count);
        for (int i = 0; i < count; i++) {
            if (i == battleLogRows.getChildCount()) {
                TextView line = new TextView(getContext());
                line.setTextColor(DIM);
                line.setTextSize(11);
                line.setTypeface(Theme.mono());
                line.setSingleLine(true);
                line.setEllipsize(TextUtils.TruncateAt.END);
                line.setPadding(dp(4), dp(1), 0, dp(1));
                battleLogRows.addView(line, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            }
            setText((TextView) battleLogRows.getChildAt(i), frame.log[i]);
        }
    }

    private void refreshDefenders() {
        DefenderGoal.Display d = AutoGym.defenderDisplay();
        int target = AutoGym.targetDefenders();
        setText(defending, d.count < 0 ? UNKNOWN
            : (d.count == 0 ? "0" + (target > 0 ? " / " + target : "")
            : d.count + (target > 0 ? " / " + target : "")));
        String coinText;
        if (d.earned < 0) {
            coinText = UNKNOWN;
        } else if (d.earned >= DefenderGoal.CAP) {
            coinText = "50/50 (cap)";
        } else if (d.total < 0) {
            coinText = d.earned + "/50";
        } else {
            int expected = Math.max(0, d.total - d.earned);
            coinText = d.earned + " · ~" + expected + " exp · " + d.total + "/50";
        }
        setText(defenderCoins, coinText);
        defenderRows.setVisibility(d.count > 0 ? View.VISIBLE : View.GONE);
        if (d.count <= 0) return;
        if (!speciesLoaded) {
            speciesLoaded = true;
            try { speciesNames = PokemonSpeciesDialog.readNames(getContext()); }
            catch (Throwable ignored) { speciesNames = null; }
        }
        while (defenderRows.getChildCount() > d.count) defenderRows.removeViewAt(d.count);
        for (int i = 0; i < d.count; i++) {
            if (i == defenderRows.getChildCount()) {
                LinearLayout row = new LinearLayout(getContext());
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(8), dp(1), 0, dp(1));
                TextView nameView = new TextView(getContext());
                nameView.setTextColor(MUTED);
                nameView.setTextSize(11.5f);
                nameView.setSingleLine(true);
                nameView.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(nameView, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
                TextView timeView = new TextView(getContext());
                timeView.setTextColor(INK);
                timeView.setTextSize(11.5f);
                timeView.setTypeface(Theme.mono());
                timeView.setGravity(Gravity.END);
                row.addView(timeView);
                defenderRows.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            }
            LinearLayout row = (LinearLayout) defenderRows.getChildAt(i);
            int dex = i < d.species.length ? d.species[i] : 0;
            String name = dex <= 0 ? "Defender " + (i + 1)
                : speciesNames == null ? "#" + dex : speciesNames.optString(Integer.toString(dex), "#" + dex);
            setText((TextView) row.getChildAt(0), name);
            String timing = i < d.durations.length ? d.durations[i] : UNKNOWN;
            if (i < d.coins.length && d.coins[i] >= 0) {
                timing += " · ~" + d.coins[i] + (d.coins[i] == 1 ? " coin" : " coins");
            }
            setText((TextView) row.getChildAt(1), timing);
        }
    }

    private void refreshTable() {
        List<AmProfileStatsStore.Row> rows = AmProfileStatsStore.snapshot();
        if (rows.isEmpty()) {
            tableBox.setVisibility(View.GONE);
            tableFingerprint = "";
            return;
        }
        tableBox.setVisibility(View.VISIBLE);
        boolean conceal = Control.concealUsername();
        String curId = AccountProfiles.currentId();
        StringBuilder fingerprint = new StringBuilder(curId).append(conceal);
        for (AmProfileStatsStore.Row r : rows) {
            fingerprint.append('|').append(r.id).append('|').append(r.label).append('|')
                    .append(r.runs).append('|').append(r.xp).append('|').append(r.dust).append('|')
                    .append(r.caught).append('|').append(r.stops).append('|').append(r.km);
        }
        if (fingerprint.toString().equals(tableFingerprint)) return;
        tableFingerprint = fingerprint.toString();
        tableRows.removeAllViews();
        addTableRow("Account", "#", "XP", "Dust", "Cat", "Stp", "km", DIM);
        long totRuns = 0, totXp = 0, totDust = 0, totCaught = 0, totStops = 0;
        double totKm = 0;
        for (int i = 0; i < rows.size(); i++) {
            AmProfileStatsStore.Row r = rows.get(i);
            totRuns += r.runs;
            totXp += r.xp;
            totDust += r.dust;
            totCaught += r.caught;
            totStops += r.stops;
            totKm += r.km;
            String name = conceal ? ("Acct " + (i + 1)) : r.label;
            if (r.id.equals(curId)) name = "▸" + name;
            addTableRow(name,
                Long.toString(r.runs),
                AmProfileStatsStore.shortNumber(r.xp),
                AmProfileStatsStore.shortNumber(r.dust),
                Long.toString(r.caught),
                Long.toString(r.stops),
                String.format(Locale.US, "%.1f", r.km),
                r.id.equals(curId) ? INK : MUTED);
        }
        if (rows.size() > 1) {
            addTableRow("TOTAL",
                Long.toString(totRuns),
                AmProfileStatsStore.shortNumber(totXp),
                AmProfileStatsStore.shortNumber(totDust),
                Long.toString(totCaught),
                Long.toString(totStops),
                String.format(Locale.US, "%.1f", totKm),
                INK);
        }
    }

    private void addTableRow(String c0, String c1, String c2, String c3, String c4, String c5, String c6, int color) {
        Context context = getContext();
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(2), 0, dp(2));
        addTableCell(row, c0, 2.5f, Gravity.START, color);
        addTableCell(row, c1, 0.55f, Gravity.END, color);
        addTableCell(row, c2, 1.0f, Gravity.END, color);
        addTableCell(row, c3, 1.0f, Gravity.END, color);
        addTableCell(row, c4, 0.75f, Gravity.END, color);
        addTableCell(row, c5, 0.7f, Gravity.END, color);
        addTableCell(row, c6, 0.8f, Gravity.END, color);
        tableRows.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private void addTableCell(LinearLayout row, String text, float weight, int gravity, int color) {
        TextView cell = new TextView(getContext());
        cell.setTypeface(Theme.mono());
        cell.setTextSize(10.5f);
        cell.setTextColor(color);
        cell.setGravity(gravity);
        cell.setSingleLine(true);
        cell.setEllipsize(TextUtils.TruncateAt.END);
        cell.setText(text);
        cell.setPadding(dp(2), 0, dp(2), 0);
        row.addView(cell, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, weight));
    }

    private static void setText(TextView view, String value) {
        if (!TextUtils.equals(view.getText(), value)) view.setText(value);
    }

}
