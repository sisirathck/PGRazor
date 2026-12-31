package dev.pgrazor;

import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.text.format.DateFormat;
import android.widget.TextClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;

/** An opaque, non-animated cover in the game's own window, with one paced display update. */
final class AmAmoledStatsView extends FrameLayout {
    private static final int INK = 0xffaaaaaa;
    private static final int MUTED = 0xff888888;
    private static final int DIM = 0xff666666;
    private static final String UNKNOWN = "—";

    private final AmAmoledSession session;
    private final Runnable exit;
    private final NumberFormat numbers = NumberFormat.getIntegerInstance();
    private final TextView account, xp, dust, caught, elapsed, stops, km, walkStatus, defending, defenderCoins;
    private final LinearLayout rotationBox, defenderRows, battleBox, battleLogRows, tableBox, tableRows;
    private final TextView battleTitle, battleElapsed, battleMessage;
    private org.json.JSONObject speciesNames;
    private boolean speciesLoaded;
    private final TextView rotCycle, rotTimer, rotPrev, rotNext;
    private final TextView gameTime, level;
    private final LocalTimeClock gameClock = new LocalTimeClock();
    private final LinearLayout actions;
    private final Runnable hideActions = () -> hideNavigation();
    private boolean requested;
    private AmAmoledSession.Totals displayed;
    private long displayedSeconds = -1;
    private int lastTableTick = -1;
    private final Runnable tick = this::refresh;

    AmAmoledStatsView(Context context, AmAmoledSession session, Runnable openAod, Runnable minimize,
                      Runnable manager, Runnable settings, Runnable returnToGame, Runnable exit) {
        super(context);
        this.session = session;
        this.exit = exit;
        requested = SessionStats.requestAmoledBaseline(session);
        setBackgroundColor(Color.BLACK);
        setKeepScreenOn(true);
        setFocusableInTouchMode(true);
        setClickable(true);
        if (Build.VERSION.SDK_INT >= 28) setAccessibilityPaneTitle("AMOLED stats");

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        setFitsSystemWindows(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        LayoutParams body = new LayoutParams(-1, -1);
        body.topMargin = dp(76);
        addView(scroll, body);
        addView(AmAodView.toolbar(context, openAod, manager, settings, minimize));

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(16), dp(20), dp(16));
        content.setGravity(Gravity.CENTER);
        scroll.addView(content);
        content.setOnClickListener(v -> revealNavigation());
        content.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setContentDescription("Show Return to game and Exit AMOLED");
        setOnClickListener(v -> revealNavigation());

        LinearLayout profile = new LinearLayout(context);
        profile.setGravity(Gravity.CENTER);
        content.addView(profile, new LinearLayout.LayoutParams(-1, -2));

        account = new TextView(context);
        account.setTextColor(INK);
        account.setTextSize(16);
        account.setTypeface(Theme.medium());
        account.setGravity(Gravity.START);
        account.setMaxLines(2);
        account.setEllipsize(TextUtils.TruncateAt.END);
        if (Build.VERSION.SDK_INT >= 28) account.setAccessibilityHeading(true);
        profile.addView(account, new LinearLayout.LayoutParams(-2, -2, 1f));
        level = new TextView(context);
        level.setTextSize(14);
        level.setTextColor(INK);
        level.setPadding(dp(10), 0, 0, 0);
        profile.addView(level);

        LinearLayout clocks = new LinearLayout(context);
        clocks.setPadding(0, dp(18), 0, dp(18));
        content.addView(clocks, new LinearLayout.LayoutParams(-1, -2));
        addClock(clocks, "Device time", new TextClock(context), Gravity.START);
        gameTime = new TextView(context);
        addClock(clocks, "Game time", gameTime, Gravity.END);

        // ── Feature 4: Rotation timers (current / prev / next) ──
        rotationBox = new LinearLayout(context);
        rotationBox.setOrientation(LinearLayout.VERTICAL);
        rotationBox.setPadding(0, dp(4), 0, dp(8));
        rotationBox.setVisibility(View.GONE);
        rotCycle = addMetric(rotationBox, "Rotation");
        rotTimer = addMetric(rotationBox, "Current timer");
        rotPrev = addMetric(rotationBox, "Previous account");
        rotNext = addMetric(rotationBox, "Next account");
        content.addView(rotationBox, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        xp = addMetric(content, "XP gained");
        dust = addMetric(content, "Stardust gained");
        caught = addMetric(content, "Pokémon caught");
        elapsed = addMetric(content, "Elapsed time");
        stops = addMetric(content, "PokéStops spun");
        km = addMetric(content, "Distance walked");
        defending = addMetric(content, "Defending");
        defenderCoins = addMetric(content, "Coins today");
        defenderRows = new LinearLayout(context);
        defenderRows.setOrientation(LinearLayout.VERTICAL);
        defenderRows.setPadding(0, 0, 0, dp(4));
        defenderRows.setVisibility(View.GONE);
        content.addView(defenderRows, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        walkStatus = addMetric(content, "Activity status");
        walkStatus.setTextSize(12);
        walkStatus.setMaxLines(2);

        // Live battle details (Gym / Raid / Max / Rocket), shown only while a battle is active.
        battleBox = new LinearLayout(context);
        battleBox.setOrientation(LinearLayout.VERTICAL);
        battleBox.setPadding(0, dp(8), 0, dp(4));
        battleBox.setVisibility(View.GONE);
        LinearLayout battleHeader = new LinearLayout(context);
        battleHeader.setGravity(Gravity.CENTER_VERTICAL);
        battleTitle = new TextView(context);
        battleTitle.setTextColor(INK);
        battleTitle.setTextSize(12);
        battleTitle.setTypeface(Theme.medium());
        battleHeader.addView(battleTitle, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        battleElapsed = new TextView(context);
        battleElapsed.setTextColor(MUTED);
        battleElapsed.setTextSize(12);
        battleElapsed.setTypeface(Theme.mono());
        battleHeader.addView(battleElapsed);
        battleBox.addView(battleHeader, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        battleMessage = new TextView(context);
        battleMessage.setTextColor(MUTED);
        battleMessage.setTextSize(11.5f);
        battleMessage.setMaxLines(2);
        battleMessage.setEllipsize(TextUtils.TruncateAt.END);
        battleMessage.setPadding(0, dp(2), 0, dp(2));
        battleBox.addView(battleMessage, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        battleLogRows = new LinearLayout(context);
        battleLogRows.setOrientation(LinearLayout.VERTICAL);
        battleBox.addView(battleLogRows, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        content.addView(battleBox, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // ── Feature 5: Per-profile cumulative totals across switches ──
        tableBox = new LinearLayout(context);
        tableBox.setOrientation(LinearLayout.VERTICAL);
        tableBox.setPadding(0, dp(12), 0, dp(4));
        tableBox.setVisibility(View.GONE);

        LinearLayout tableHeaderRow = new LinearLayout(context);
        tableHeaderRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView tableTitle = new TextView(context);
        tableTitle.setText("CURRENT SESSION (BY PROFILE)");
        tableTitle.setTextColor(DIM);
        tableTitle.setTextSize(11);
        tableTitle.setTypeface(Theme.medium());
        tableHeaderRow.addView(tableTitle, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView resetBtn = new TextView(context);
        resetBtn.setText("Reset");
        resetBtn.setTextColor(DIM);
        resetBtn.setTextSize(11);
        resetBtn.setPadding(dp(8), dp(2), dp(0), dp(2));
        resetBtn.setOnClickListener(v -> {
            AmProfileStatsStore.resetAll();
            lastTableTick = -1;
            refreshTable();
        });
        tableHeaderRow.addView(resetBtn);
        tableBox.addView(tableHeaderRow);

        tableRows = new LinearLayout(context);
        tableRows.setOrientation(LinearLayout.VERTICAL);
        tableRows.setPadding(0, dp(4), 0, 0);
        tableBox.addView(tableRows);
        content.addView(tableBox, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // Reserve space so a reveal cannot move a control under the next tap.
        actions = new LinearLayout(context);
        actions.setVisibility(INVISIBLE);
        addAction("Return to game", returnToGame);
        addAction("Exit AMOLED", exit);
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = dp(16);
        content.addView(actions, layout);
    }

    private void addClock(LinearLayout row, String label, TextView clock, int gravity) {
        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(gravity);
        TextView title = new TextView(getContext());
        title.setText(label);
        title.setTextSize(13);
        title.setTextColor(MUTED);
        column.addView(title);
        clock.setTextSize(19);
        clock.setTextColor(INK);
        clock.setId(generateViewId());
        title.setLabelFor(clock.getId());
        clock.setGravity(gravity);
        column.addView(clock);
        row.addView(column, new LinearLayout.LayoutParams(0, -2, 1f));
    }

    private void addAction(String title, Runnable action) {
        Button button = new Button(getContext());
        button.setText(title);
        button.setAllCaps(false);
        button.setTextSize(13);
        button.setTextColor(INK);
        button.setMinHeight(dp(48));
        button.setBackground(SettingsUi.rounded(getContext(), 0xff171717, 12));
        button.setOnClickListener(v -> { hideNavigation(); action.run(); });
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(0, -2, 1f);
        layout.setMargins(dp(4), 0, dp(4), 0);
        actions.addView(button, layout);
    }

    private void revealNavigation() {
        actions.setVisibility(VISIBLE);
        actions.requestRectangleOnScreen(new android.graphics.Rect(0, 0, actions.getWidth(), actions.getHeight()));
        removeCallbacks(hideActions);
        int timeout = 6000;
        if (Build.VERSION.SDK_INT >= 29) {
            android.view.accessibility.AccessibilityManager accessibility =
                    getContext().getSystemService(android.view.accessibility.AccessibilityManager.class);
            timeout = accessibility.getRecommendedTimeoutMillis(timeout,
                    android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS);
        }
        postDelayed(hideActions, timeout);
    }

    void hideNavigation() {
        removeCallbacks(hideActions);
        actions.setVisibility(INVISIBLE);
    }

    private TextView addMetric(LinearLayout content, String label) {
        Context context = getContext();
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(3), 0, dp(3));

        TextView name = new TextView(context);
        name.setText(label);
        name.setTextColor(MUTED);
        name.setTextSize(13);
        name.setPadding(0, 0, dp(12), 0);
        row.addView(name, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView value = new TextView(context);
        value.setText(UNKNOWN);
        value.setTextColor(INK);
        value.setTextSize(14);
        value.setTypeface(Theme.mono());
        value.setGravity(Gravity.END);
        value.setMaxLines(1);
        value.setEllipsize(TextUtils.TruncateAt.END);
        value.setId(generateViewId());
        name.setLabelFor(value.getId());
        row.addView(value);
        content.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        return value;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestFocus();
        refresh();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && isShown() && getContext() instanceof android.app.Activity) {
            Pad.hideSystemBars(((android.app.Activity) getContext()).getWindow());
        }
    }

    @Override protected void onDetachedFromWindow() {
        hideNavigation();
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    void show() {
        setVisibility(VISIBLE);
        requestFocus();
        removeCallbacks(tick);
        refresh();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event);
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) exit.run();
        return true;
    }

    void close() {
        removeCallbacks(tick);
        SessionStats.closeAmoled(session);
    }

    private void refresh() {
        if (!SessionStats.amoledActive(session)) {
            post(() -> { if (isAttachedToWindow()) exit.run(); });
            return;
        }
        if (!requested) requested = SessionStats.requestAmoledBaseline(session);
        long nowMs = SystemClock.elapsedRealtime();
        long elapsedMs = session.elapsedMs(nowMs);
        session.recordElapsedTick(nowMs);
        if (isShown() && getWindowVisibility() == VISIBLE && !Control.pocketBlackout()) {
            AutoGym.requestToday();
            setText(account, accountName());
            int value = AccountProfiles.verifiedTrainerLevel();
            setText(level, "Trainer level " + (value > 0 ? numbers.format(value) : UNKNOWN));
            setText(gameTime, gameClock.label(Control.engine.latitude, Control.engine.longitude,
                    System.currentTimeMillis(), DateFormat.is24HourFormat(getContext()), Locale.getDefault()));
            AmAmoledSession.Totals totals = session.totals();
            if (totals != displayed) {
                setNumber(xp, totals.xp, displayed == null ? -1 : displayed.xp);
                setNumber(dust, totals.dust, displayed == null ? -1 : displayed.dust);
                setNumber(caught, totals.caught, displayed == null ? -1 : displayed.caught);
                setNumber(stops, totals.stops, displayed == null ? -1 : displayed.stops);
                if (displayed == null || totals.km != displayed.km) {
                    km.setText(String.format(Locale.US, "%.2f km", totals.km));
                }
                displayed = totals;
            }
            long seconds = elapsedMs / 1000L;
            if (seconds != displayedSeconds) {
                elapsed.setText(DateUtils.formatElapsedTime(seconds));
                displayedSeconds = seconds;
            }
            // Feature 4: rotation timers
            String[] rot = AutomationManagerMultiAccount.aodRotationSummary();
            if (rot != null) {
                rotationBox.setVisibility(View.VISIBLE);
                setText(rotCycle, rot[0]);
                setText(rotTimer, rot[1]);
                setText(rotPrev, rot[2]);
                setText(rotNext, rot[3]);
            } else {
                rotationBox.setVisibility(View.GONE);
            }
            // Feature 4: activity status (AM plan / Auto Gym / Auto-walk / catch-only)
            String statusText;
            if (AutomationManager.paused()) {
                statusText = "Paused";
            } else if (AutomationManager.active()) {
                String plan = AutomationManager.currentActivityStatus();
                boolean catchOnly = AutomationManager.prioritizeCatchHoldingSpin();
                statusText = !plan.isEmpty() ? plan : (catchOnly ? "Catch-only (bag full)" : "Catching active");
            } else if (AutoGym.running()) {
                statusText = "Auto Gym — " + AutoGym.status();
            } else {
                statusText = "Idle";
            }
            setText(walkStatus, statusText);
            refreshBattle();
            refreshDefenders();

            // Feature 5: refresh per-profile totals table every 3 seconds
            int tableTick = (int) (seconds / 3L);
            if (tableTick != lastTableTick) {
                lastTableTick = tableTick;
                refreshTable();
            }
        }
        postDelayed(tick, 1000L - elapsedMs % 1000L);
    }

    private void refreshBattle() {
        BattleFeed.Frame frame = BattleFeed.current();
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
            return;
        }
        tableBox.setVisibility(View.VISIBLE);
        tableRows.removeAllViews();
        boolean conceal = Control.concealUsername();
        String curId = AccountProfiles.currentId();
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

    private String accountName() {
        boolean verified = AccountProfiles.verified();
        if (Control.concealUsername()) return Control.concealUsernameText();
        if (!verified) return "Account unavailable";
        AccountProfileStore store = AccountProfiles.store();
        AccountProfileStore.Profile profile = store == null ? null : store.get(AccountProfiles.currentId());
        if (profile == null) return "Account unavailable";
        return profile.trainer.isEmpty() ? profile.label : profile.trainer;
    }

    private void setNumber(TextView view, long value, long before) {
        if (value != before) view.setText(value < 0 ? UNKNOWN : numbers.format(value));
    }

    private int dp(int value) {
        return Theme.dp(getContext(), value);
    }
}
