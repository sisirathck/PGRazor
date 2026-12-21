package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import dev.pgrazor.AutomationManagerPlan.Duration;
import dev.pgrazor.AutomationManagerPlan.Step;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Read-only projection of a run with per-activity status and estimated completion. */
final class ManagerPreview {
    private static final class Entry {
        final int index;
        final String title;
        final String status; // "Done", "In progress", "Pending"
        final String eta;
        final String settings;
        final List<String> lines = new ArrayList<>();

        Entry(int index, String title, String status, String eta, String settings) {
            this.index = index;
            this.title = title;
            this.status = status;
            this.eta = eta;
            this.settings = settings;
        }
    }

    private final List<Step> steps = AutomationManager.activities();
    private final boolean active = AutomationManager.active();
    private final int currentIndex = AutomationManager.currentActivity();
    private final int catchM = AutomationManager.savedAutoAreaCatchRadiusM();
    private final int spinM = AutomationManager.savedAutoAreaSpinRadiusM();
    private final int speed = AutomationManager.savedWalkSpeedKmh();
    private final boolean randomSpeed = AutomationManager.randomizeWalkSpeed();
    private final int slow = randomSpeed ? AutomationManager.walkSpeedRandomMinKmh() : speed;
    private final int fast = randomSpeed ? AutomationManager.walkSpeedRandomMaxKmh() : speed;
    private final List<Entry> entries = new ArrayList<>();
    private final Duration total = new Duration();
    private final int outstanding = EzDailies.pending(EzDailies.ALL);
    private int pending = outstanding;
    private boolean repeats, hasWalk, hasDailies;
    private double lat = Control.engine.latitude, lon = Control.engine.longitude;

    static void show(Activity activity) {
        Context ui = Theme.wrap(activity);
        ScrollView scroll = new ScrollView(ui);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(ui);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dp(ui, 4);
        body.setPadding(pad, Theme.dp(ui, 8), pad, Theme.dp(ui, 8));
        scroll.addView(body);
        AlertDialog dialog = new AlertDialog.Builder(ui).setTitle("Plan preview")
            .setView(scroll).setPositiveButton("Back", null).setNeutralButton("Refresh", null).create();
        Handler main = new Handler(Looper.getMainLooper());
        ExecutorService worker = Executors.newSingleThreadExecutor();
        DialogLifecycle.bind(activity, dialog, () -> {
            main.removeCallbacksAndMessages(null);
            worker.shutdownNow();
        });
        dialog.show();
        Theme.chrome(dialog);
        Runnable load = () -> {
            ManagerPreview preview = new ManagerPreview();
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(false);
            body.removeAllViews();
            TextView loading = new TextView(ui);
            loading.setText("Estimating plan…");
            loading.setTextSize(14);
            loading.setTextColor(Theme.muted());
            loading.setPadding(Theme.dp(ui, 4), Theme.dp(ui, 12), Theme.dp(ui, 4), Theme.dp(ui, 12));
            body.addView(loading);
            boolean walk = false;
            for (Step step : preview.steps) if (!step.daily()) walk = true;
            if (walk) Control.leaseMapPoi();
            long delay = walk && Control.mapPoiSnapshot().isEmpty() ? 1200 : 0;
            main.postDelayed(() -> worker.execute(() -> {
                preview.calculate();
                main.post(() -> {
                    if (!dialog.isShowing()) return;
                    preview.render(body);
                    scroll.scrollTo(0, 0);
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(true);
                });
            }), delay);
        };
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> load.run());
        load.run();
    }

    // Planning allowances in seconds, not observed account timings or controller timeouts.
    private static void allowance(EzDailies.Step task, Duration duration) {
        switch (task) {
            case INCENSE: duration.add(900, 900); break;
            case ROUTE: duration.add(300, 1800); break;
            case LEADER: duration.add(60, 300); break;
            case GIFTS: duration.add(60, 600); break;
            case BUDDY: duration.add(30, 180); break;
            default: duration.add(10, 60);
        }
    }

    private void calculate() {
        double[][] points = null;
        for (int i = 0; i < steps.size(); i++) {
            if (Thread.currentThread().isInterrupted()) return;
            Step step = steps.get(i);
            Duration time = new Duration();
            int spin = step.spinM < 0 ? spinM : step.spinM;
            int min = step.speed < 0 ? slow : step.speed;
            int max = step.speed < 0 ? fast : step.speed;
            String settings = "Catch " + AutomationManagerPreferences.formatAutoAreaCatch(step.catchM < 0 ? catchM : step.catchM)
                + "  ·  Spin " + AutomationManagerPreferences.formatAutoAreaSpin(spin)
                + "  ·  " + (min == max ? "" + min : min + "–" + max) + " km/h";
            String status = active && i < currentIndex ? "Done"
                : active && i == currentIndex ? "In progress" : "Pending";
            Entry entry = new Entry(i, step.title(), status, "", settings);

            if (step.daily()) {
                hasDailies = true;
                for (EzDailies.Step task : EzDailies.ORDER) {
                    if ((step.dailyMask & task.bit()) == 0) continue;
                    String line;
                    if ((pending & task.bit()) == 0) {
                        String why = (outstanding & task.bit()) == 0 ? "Done today" : "Already planned";
                        line = "✓  " + task.label + "  ·  " + why;
                    } else {
                        Duration estimate = new Duration();
                        allowance(task, estimate);
                        time.add(estimate.low, estimate.high);
                        String result = active && i <= currentIndex ? EzDailies.result(task) : "";
                        String mark = active && i == currentIndex && !result.isEmpty() ? "●  " : "○  ";
                        line = mark + task.label + "  ·  " + (result.isEmpty() ? estimate.range() : result + " (" + estimate.range() + ")");
                    }
                    entry.lines.add(line);
                }
                pending &= ~step.dailyMask;
            } else {
                if (!hasWalk) points = AutomationManagerDialog.parsePois(Control.mapPoiSnapshot(), false);
                hasWalk = true;
                repeats |= step.loop;
                if (max == 0) {
                    entry.lines.add("Paused · set a walk speed to continue");
                    time.add(0, -1);
                } else if (points == null || points.length == 0 || !AutoWalkPlanner.valid(lat, lon)) {
                    entry.lines.add("Waiting for nearby stops · Refresh when the map loads");
                    time.add(0, -1);
                } else {
                    AutoWalkPlanner.Plan route = AutoWalkPlanner.planOptimized(lat, lon, points, step.count, spin, step.loop);
                    if (route.empty()) {
                        entry.lines.add("No usable stops · Refresh when the map loads");
                        time.add(0, -1);
                    } else {
                        double meters = AutoWalkPlanner.routeLengthMeters(lat, lon, route.route, false);
                        entry.lines.add("○  " + route.selected() + " stops  ·  " + Math.round(meters) + " m"
                            + (step.loop ? "  ·  First pass, then repeats" : "  ·  One pass"));
                        time.walk(meters, min, max);
                        double[] end = route.route[route.route.length - 1];
                        lat = end[0];
                        lon = end[1];
                    }
                }
            }
            total.add(time.low, time.high);
            entries.add(new Entry(entry.index, entry.title, entry.status,
                "Done".equals(status) ? "Done" : time.range(), entry.settings));
            entries.get(entries.size() - 1).lines.addAll(entry.lines);
        }
    }

    private GradientDrawable cardShape(Context ui, int fill, int stroke, int radiusDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Theme.dp(ui, radiusDp));
        bg.setColor(fill);
        bg.setStroke(Math.max(1, Theme.dp(ui, 1)), stroke);
        return bg;
    }

    private void render(LinearLayout body) {
        Context ui = body.getContext();
        body.removeAllViews();

        // --- Summary hero card ---
        LinearLayout hero = new LinearLayout(ui);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(Theme.dp(ui, 14), Theme.dp(ui, 14), Theme.dp(ui, 14), Theme.dp(ui, 14));
        hero.setBackground(cardShape(ui, Theme.raised(), Theme.border(), Theme.RADIUS_CARD));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.bottomMargin = Theme.dp(ui, 12);
        body.addView(hero, hlp);

        TextView heroLabel = new TextView(ui);
        heroLabel.setText(steps.isEmpty() || repeats ? "Estimated duration" : "Estimated total completion");
        heroLabel.setTextSize(12);
        heroLabel.setTextColor(Theme.muted());
        hero.addView(heroLabel);

        TextView heroValue = new TextView(ui);
        heroValue.setText(steps.isEmpty() || repeats ? "Runs until stopped" : total.range());
        heroValue.setTextSize(20);
        heroValue.setTypeface(Theme.medium());
        heroValue.setTextColor(Theme.accent());
        heroValue.setPadding(0, Theme.dp(ui, 2), 0, Theme.dp(ui, 4));
        hero.addView(heroValue);

        if (repeats) {
            TextView firstPass = new TextView(ui);
            firstPass.setText("First pass  ·  " + total.range());
            firstPass.setTextSize(12.5f);
            firstPass.setTextColor(Theme.ink());
            firstPass.setPadding(0, 0, 0, Theme.dp(ui, 4));
            hero.addView(firstPass);
        }

        int doneCount = 0, runningCount = 0, pendingCount = 0;
        for (Entry e : entries) {
            if ("Done".equals(e.status)) doneCount++;
            else if ("In progress".equals(e.status)) runningCount++;
            else pendingCount++;
        }
        TextView heroMeta = new TextView(ui);
        String progressSummary = entries.isEmpty()
            ? "No queued activities"
            : active ? (doneCount + " done  ·  " + runningCount + " running  ·  " + pendingCount + " pending")
            : (entries.size() + (entries.size() == 1 ? " step queued" : " steps queued"));
        heroMeta.setText(progressSummary + "\n"
            + (AutomationManager.batchCatch() ? "Batch Catch" : "Smart Catch")
            + "  ·  Catch " + AutomationManagerPreferences.formatAutoAreaCatch(catchM)
            + "  ·  Spin " + AutomationManagerPreferences.formatAutoAreaSpin(spinM));
        heroMeta.setTextSize(12);
        heroMeta.setLineSpacing(Theme.dp(ui, 2), 1.15f);
        heroMeta.setTextColor(Theme.muted());
        hero.addView(heroMeta);

        // --- Per-activity cards ---
        if (entries.isEmpty()) {
            TextView empty = new TextView(ui);
            empty.setText("Background catch and spin follow Global Settings until you stop.");
            empty.setTextSize(13);
            empty.setTextColor(Theme.muted());
            empty.setPadding(Theme.dp(ui, 6), Theme.dp(ui, 4), Theme.dp(ui, 6), Theme.dp(ui, 8));
            body.addView(empty);
        }
        for (Entry e : entries) {
            boolean isDone = "Done".equals(e.status);
            boolean isRunning = "In progress".equals(e.status);
            LinearLayout card = new LinearLayout(ui);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 12), Theme.dp(ui, 12), Theme.dp(ui, 12));
            card.setBackground(cardShape(ui, isRunning ? Theme.accentSoft() : Theme.surface(),
                isRunning ? Theme.accent() : Theme.border(), 12));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
            clp.bottomMargin = Theme.dp(ui, 8);
            body.addView(card, clp);

            LinearLayout head = new LinearLayout(ui);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            card.addView(head);

            TextView badge = new TextView(ui);
            badge.setText(isDone ? "✓" : String.valueOf(e.index + 1));
            badge.setTextSize(12);
            badge.setTypeface(Theme.medium());
            badge.setGravity(Gravity.CENTER);
            badge.setTextColor(isRunning ? Theme.accent() : isDone ? Theme.success() : Theme.muted());
            badge.setBackground(cardShape(ui, Theme.raised(), isRunning ? Theme.accent() : Theme.border(), 8));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Theme.dp(ui, 26), Theme.dp(ui, 26));
            blp.rightMargin = Theme.dp(ui, 10);
            head.addView(badge, blp);

            LinearLayout titles = new LinearLayout(ui);
            titles.setOrientation(LinearLayout.VERTICAL);
            TextView title = new TextView(ui);
            title.setText(e.title);
            title.setTextSize(14);
            title.setTypeface(Theme.medium());
            title.setTextColor(Theme.ink());
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            titles.addView(title);

            TextView stateText = new TextView(ui);
            stateText.setText(e.status);
            stateText.setTextSize(11.5f);
            stateText.setTextColor(isRunning ? Theme.accent() : isDone ? Theme.success() : Theme.muted());
            titles.addView(stateText);
            head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView eta = new TextView(ui);
            eta.setText(e.eta);
            eta.setTextSize(12.5f);
            eta.setTypeface(Theme.medium());
            eta.setTextColor(isDone ? Theme.success() : Theme.accent());
            eta.setPadding(Theme.dp(ui, 8), 0, 0, 0);
            head.addView(eta);

            View rule = new View(ui);
            rule.setBackgroundColor(Theme.border());
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, Math.max(1, Theme.dp(ui, 1)));
            rlp.topMargin = Theme.dp(ui, 8);
            rlp.bottomMargin = Theme.dp(ui, 8);
            card.addView(rule, rlp);

            TextView settings = new TextView(ui);
            settings.setText(e.settings);
            settings.setTextSize(12);
            settings.setTextColor(Theme.muted());
            settings.setPadding(0, 0, 0, Theme.dp(ui, 4));
            card.addView(settings);

            for (String line : e.lines) {
                TextView row = new TextView(ui);
                row.setText(line);
                row.setTextSize(12.5f);
                row.setTextColor(line.startsWith("✓") ? Theme.success() : line.startsWith("●") ? Theme.accent() : Theme.ink());
                row.setPadding(0, Theme.dp(ui, 2), 0, Theme.dp(ui, 2));
                card.addView(row);
            }
        }

        // --- Footer notes ---
        StringBuilder note = new StringBuilder();
        if (hasDailies) note.append("Daily times are rough budgets assuming one buddy and a 15-minute incense. Completed tasks take no time.");
        if (hasWalk) {
            if (note.length() > 0) note.append("\n\n");
            note.append("Walking uses currently loaded stops and saved ranges. New stops, random radii, skipped stops, and daily travel can change the route.");
        }
        if (!steps.isEmpty()) {
            if (note.length() > 0) note.append("\n\n");
            note.append("Estimates exclude cooldowns, loading, and interruptions.");
        }
        if (note.length() > 0) {
            TextView footer = new TextView(ui);
            footer.setText(note.toString());
            footer.setTextSize(11.5f);
            footer.setLineSpacing(Theme.dp(ui, 2), 1.15f);
            footer.setTextColor(Theme.faint());
            footer.setPadding(Theme.dp(ui, 4), Theme.dp(ui, 6), Theme.dp(ui, 4), Theme.dp(ui, 4));
            body.addView(footer);
        }
    }
}
