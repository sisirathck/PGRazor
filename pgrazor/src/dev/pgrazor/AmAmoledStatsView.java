package dev.pgrazor;

import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.format.DateUtils;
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
    private final TextView account, xp, dust, caught, elapsed, stops, km, walkStatus;
    private final LinearLayout rotationBox, tableBox, tableRows;
    private final TextView rotCycle, rotTimer, rotPrev, rotNext;
    private String verifiedAccountName;
    private boolean requested;
    private AmAmoledSession.Totals displayed;
    private long displayedSeconds = -1;
    private int lastTableTick = -1;
    private final Runnable tick = this::refresh;

    AmAmoledStatsView(Context context, AmAmoledSession session, Runnable openAod, Runnable exit) {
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
        scroll.setFitsSystemWindows(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(16), dp(20), dp(16));
        content.setGravity(Gravity.CENTER);
        scroll.addView(content);

        account = new TextView(context);
        account.setTextColor(INK);
        account.setTextSize(16);
        account.setTypeface(Theme.medium());
        account.setGravity(Gravity.CENTER);
        account.setMaxLines(2);
        account.setEllipsize(TextUtils.TruncateAt.END);
        if (Build.VERSION.SDK_INT >= 28) account.setAccessibilityHeading(true);
        LinearLayout.LayoutParams accountLayout = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        accountLayout.bottomMargin = dp(8);
        content.addView(account, accountLayout);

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
        walkStatus = addMetric(content, "Activity status");
        walkStatus.setTextSize(12);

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

        LinearLayout actions = new LinearLayout(context);
        actions.setGravity(Gravity.CENTER);
        Button aod = AmAodView.button(context, "AOD", openAod);
        aod.setContentDescription("Open always-on display");
        LinearLayout.LayoutParams aodLayout = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        aodLayout.setMarginEnd(dp(8));
        actions.addView(aod, aodLayout);
        actions.addView(AmAodView.button(context, "Exit AMOLED", exit),
                new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams actionsLayout = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        actionsLayout.topMargin = dp(12);
        content.addView(actions, actionsLayout);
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

    @Override protected void onDetachedFromWindow() {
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
        if (isShown() && !Control.pocketBlackout()) {
            String name = accountName();
            if (!TextUtils.equals(account.getText(), name)) account.setText(name);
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
            // Feature 4: PokéStops / catch-only status
            String walk = AutomationManager.active() ? AutoWalkDynamic.managedStatus() : "";
            boolean catchOnly = AutomationManager.active() && AutomationManager.prioritizeCatchHoldingSpin();
            String statusText = !walk.isEmpty() ? walk
                : (catchOnly ? "Catch-only (bag full)" : (AutomationManager.active() ? "Catching active" : "Idle"));
            setText(walkStatus, statusText);

            // Feature 5: refresh per-profile totals table every 3 seconds
            int tableTick = (int) (seconds / 3L);
            if (tableTick != lastTableTick) {
                lastTableTick = tableTick;
                refreshTable();
            }
        }
        postDelayed(tick, 1000L - elapsedMs % 1000L);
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
        if (!verified) verifiedAccountName = null;
        if (Control.concealUsername()) return Control.concealUsernameText();
        if (!verified) return "Account unavailable";
        if (verifiedAccountName == null) {
            AccountProfileStore store = AccountProfiles.store();
            AccountProfileStore.Profile profile = store == null ? null : store.get(AccountProfiles.currentId());
            if (profile == null) return "Account unavailable";
            verifiedAccountName = profile.trainer.isEmpty() ? profile.label : profile.trainer;
        }
        return verifiedAccountName;
    }

    private void setNumber(TextView view, long value, long before) {
        if (value != before) view.setText(value < 0 ? UNKNOWN : numbers.format(value));
    }

    private int dp(int value) {
        return Theme.dp(getContext(), value);
    }
}
