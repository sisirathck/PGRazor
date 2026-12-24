package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import dev.pgrazor.AutomationEvaluator.Decision;
import dev.pgrazor.AutomationManagerPlan.Duration;
import dev.pgrazor.AutomationManagerPlan.Kind;
import dev.pgrazor.AutomationManagerPlan.Step;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Dry-Run Preview Sheet driven by the same {@link AutomationEvaluator} as the Live Status Bar.
 * Shows the evaluator decision, summed duplicate step totals, conflict warnings, per-activity ETAs,
 * and break/boost planning notes before starting.
 */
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
    private final Decision decision = AutomationEvaluator.getNextAction(
        AutomationManagerDialog.readEvaluatorState(),
        AutomationManagerDialog.readPresetSnapshot());
    private final List<Entry> entries = new ArrayList<>();
    private final Duration total = new Duration();
    private final Duration repeatTime = new Duration();
    private final int planCycles = AutomationManager.planCycles();
    private final int outstanding = EzDailies.pending(EzDailies.ALL);
    private int pending = outstanding;
    private boolean repeats, hasWalk, hasDailies, hasSets, hasRepeatableSteps;
    private int walkStepCount, totalWalkStops;
    private double lat = Control.engine.latitude, lon = Control.engine.longitude;

    static void show(Activity activity) {
        Context ui = Theme.wrap(activity);
        ScrollView scroll = new ScrollView(ui);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(ui);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(ui, 4), Theme.dp(ui, 8), Theme.dp(ui, 4), Theme.dp(ui, 8));
        scroll.addView(body);
        AlertDialog dialog = new AlertDialog.Builder(ui)
            .setTitle("Dry-Run Preview")
            .setView(scroll)
            .setPositiveButton("Back", null)
            .setNeutralButton("Refresh", null)
            .create();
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
            loading.setTextSize(13.5f);
            loading.setTextColor(AutomationDesign.textMuted());
            loading.setPadding(Theme.dp(ui, 6), Theme.dp(ui, 12), Theme.dp(ui, 6), Theme.dp(ui, 12));
            body.addView(loading);
            boolean walk = false;
            for (Step step : preview.steps) if (step.walk()) walk = true;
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
        entries.clear();
        total.low = 0;
        total.high = 0;
        pending = outstanding;
        walkStepCount = 0;
        totalWalkStops = 0;
        hasWalk = false;
        hasDailies = false;
        double[][] points = null;
        repeatTime.low = repeatTime.high = 0;
        repeats = planCycles <= 0 || planCycles > 1;
        hasSets = false;
        hasRepeatableSteps = false;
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

            if (step.kind == Kind.SET) {
                hasSets = true;
                entry.lines.add(step.summary());
                for (Step child : step.children) {
                    entry.lines.add(child.title() + " · " + child.summary());
                    if (child.kind == Kind.BREAK) {
                        time.add(child.count * 60L, child.count * 60L);
                    } else if (child.kind == Kind.CONSUMABLES) {
                        time.add(0, (long) AutomationManager.CONSUMABLE_MAX_SECONDS * Integer.bitCount(child.consumables));
                    } else {
                        int minutes = child.durationMinutes();
                        time.add(0, minutes == 0 ? -1 : minutes * 60L);
                    }
                    if (child.walk()) lat = lon = Double.NaN;
                }
                time.low *= step.count;
                if (time.high >= 0) time.high *= step.count;
            } else if (step.kind == Kind.CONSUMABLES) {
                entry.lines.add(step.summary());
                time.add(0, (long) AutomationManager.CONSUMABLE_MAX_SECONDS * Integer.bitCount(step.consumables));
            } else if (step.daily()) {
                hasDailies = true;
                if (step.timeLimitMinutes > 0) entry.lines.add("Time limit · " + step.timeLimitMinutes + " min");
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
            } else if (step.kind == AutomationManagerPlan.Kind.BREAK) {
                entry.lines.add(step.summary());
                time.add(step.count * 60L, step.count * 60L);
            } else if (!step.walk()) {
                entry.lines.add(step.summary());
                if (step.kind == AutomationManagerPlan.Kind.ROCKET || step.kind == AutomationManagerPlan.Kind.RAID
                        || step.kind == AutomationManagerPlan.Kind.MAX || step.kind == AutomationManagerPlan.Kind.GYM)
                    entry.lines.add(planCycles == 0 ? "Limit resets each plan cycle"
                        : "Up to " + (long) step.count * planCycles + " across the full plan");
                time.add(0, -1);
            } else {
                if (step.timeLimitMinutes > 0) entry.lines.add("Time limit · " + step.timeLimitMinutes + " min");
                if (!hasWalk) points = ManagerPois.current().points;
                hasWalk = true;
                walkStepCount++;
                totalWalkStops += step.count * step.routeCycles;
                repeats |= step.routeCycles > 1;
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
                            + "  ·  " + step.routeCycles + (step.routeCycles == 1 ? " pass" : " passes"));
                        double estimate = step.walkDistanceM == 0 ? meters
                            : step.loop ? step.walkDistanceM : Math.min(meters, step.walkDistanceM);
                        time.walk(estimate, min, max);
                        time.low *= step.routeCycles;
                        if (time.high >= 0) time.high *= step.routeCycles;
                        double[] end = route.route[route.route.length - 1];
                        boolean mayStopEarly = step.timeLimitMinutes > 0
                            && (time.high < 0 || time.high > step.timeLimitMinutes * 60L);
                        lat = mayStopEarly ? Double.NaN : end[0];
                        lon = mayStopEarly ? Double.NaN : end[1];
                    }
                }
            }
            if (step.durationMinutes() > 0) {
                long limit = step.durationMinutes() * 60L;
                time.low = Math.min(time.low, limit);
                time.high = time.high < 0 ? limit : Math.min(time.high, limit);
            }
            if (step.kind != Kind.SET) {
                hasRepeatableSteps = true;
                repeatTime.add(time.low, time.high);
            }
            total.add(time.low, time.high);
            Entry done = new Entry(entry.index, entry.title, entry.status,
                "Done".equals(status) ? "Done" : time.range(), entry.settings);
            done.lines.addAll(entry.lines);
            entries.add(done);
        }
        if (planCycles > 1) total.add(repeatTime.low * (planCycles - 1),
            repeatTime.high < 0 ? -1 : repeatTime.high * (planCycles - 1));
    }

    private void render(LinearLayout body) {
        Context ui = body.getContext();
        body.removeAllViews();

        // --- Shared Evaluator Decision Card ---
        LinearLayout evalCard = new LinearLayout(ui);
        evalCard.setOrientation(LinearLayout.VERTICAL);
        evalCard.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 11), Theme.dp(ui, 12), Theme.dp(ui, 11));
        evalCard.setBackground(AutomationDesign.tier1Background(ui));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, -2);
        elp.bottomMargin = Theme.dp(ui, 10);
        body.addView(evalCard, elp);

        LinearLayout evalHead = new LinearLayout(ui);
        evalHead.setOrientation(LinearLayout.HORIZONTAL);
        evalHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView evalEyebrow = AutomationDesign.eyebrow(ui, "Evaluator · Next Action");
        evalHead.addView(evalEyebrow, new LinearLayout.LayoutParams(0, -2, 1f));
        evalHead.addView(AutomationDesign.tealPill(ui, decision.tierLabel()));
        evalCard.addView(evalHead);

        TextView evalAction = new TextView(ui);
        evalAction.setText(decision.action);
        evalAction.setTextSize(14.5f);
        evalAction.setTypeface(Theme.medium());
        evalAction.setTextColor(AutomationDesign.textPrimary());
        evalAction.setPadding(0, Theme.dp(ui, 4), 0, Theme.dp(ui, 1));
        evalCard.addView(evalAction);

        TextView evalReason = new TextView(ui);
        evalReason.setText(decision.reason + (decision.blockedBy.isEmpty() ? "" : "  ·  Blocked by: " + decision.blockedBy));
        evalReason.setTextSize(11.5f);
        evalReason.setTextColor(AutomationDesign.textMuted());
        evalCard.addView(evalReason);

        // --- Active conflict warnings ---
        for (String warning : decision.warnings) {
            LinearLayout banner = AutomationDesign.amberBanner(ui, warning);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
            blp.bottomMargin = Theme.dp(ui, 8);
            body.addView(banner, blp);
        }

        // --- Summary Hero Card ---
        LinearLayout hero = new LinearLayout(ui);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(Theme.dp(ui, 14), Theme.dp(ui, 13), Theme.dp(ui, 14), Theme.dp(ui, 13));
        hero.setBackground(AutomationDesign.tier1Background(ui));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.bottomMargin = Theme.dp(ui, 10);
        body.addView(hero, hlp);

        boolean unlimited = planCycles <= 0 && hasRepeatableSteps;
        TextView heroLabel = new TextView(ui);
        heroLabel.setText(unlimited ? "Per-cycle estimate" : "Estimated completion");
        heroLabel.setTextSize(11.5f);
        heroLabel.setTextColor(AutomationDesign.textMuted());
        hero.addView(heroLabel);

        TextView heroValue = new TextView(ui);
        heroValue.setText(steps.isEmpty() ? "No activities"
            : unlimited ? "Runs until stopped" : total.range());
        heroValue.setTextSize(20f);
        heroValue.setTypeface(Theme.medium());
        heroValue.setTextColor(AutomationDesign.teal());
        heroValue.setPadding(0, Theme.dp(ui, 2), 0, Theme.dp(ui, 3));
        hero.addView(heroValue);

        if (hasRepeatableSteps && repeats) {
            TextView firstPass = new TextView(ui);
            firstPass.setText(unlimited
                ? (hasSets ? "First cycle · " + total.range() + "\n" : "")
                    + "Full plan cycles  ·  ∞ Unlimited  (" + repeatTime.range() + " / cycle)"
                : "Full plan cycles  ·  " + planCycles + "×");
            firstPass.setTextSize(12f);
            firstPass.setTextColor(AutomationDesign.textPrimary());
            firstPass.setPadding(0, 0, 0, Theme.dp(ui, 3));
            hero.addView(firstPass);
        }

        StringBuilder meta = new StringBuilder();
        meta.append(AutomationManager.batchCatch() ? "Batch Catch" : "Smart Catch")
            .append("  ·  Catch ").append(AutomationManagerPreferences.formatAutoAreaCatch(catchM))
            .append("  ·  Spin ").append(AutomationManagerPreferences.formatAutoAreaSpin(spinM));
        if (walkStepCount > 0) {
            meta.append("\nAuto-walk per plan cycle · ").append(totalWalkStops).append(" stops across ")
                .append(walkStepCount).append(walkStepCount == 1 ? " step" : " steps");
        }
        TextView heroMeta = new TextView(ui);
        heroMeta.setText(meta.toString());
        heroMeta.setTextSize(11.5f);
        heroMeta.setLineSpacing(Theme.dp(ui, 2), 1.15f);
        heroMeta.setTextColor(AutomationDesign.textMuted());
        hero.addView(heroMeta);

        // --- Per-activity Tier-2 cards ---
        if (entries.isEmpty()) {
            TextView empty = new TextView(ui);
            empty.setText("Background catch and spin follow Global Settings until you stop.");
            empty.setTextSize(12.5f);
            empty.setTextColor(AutomationDesign.textMuted());
            empty.setPadding(Theme.dp(ui, 6), Theme.dp(ui, 4), Theme.dp(ui, 6), Theme.dp(ui, 8));
            body.addView(empty);
        }
        for (Entry e : entries) {
            boolean isDone = "Done".equals(e.status);
            boolean isRunning = "In progress".equals(e.status);
            LinearLayout card = new LinearLayout(ui);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 11), Theme.dp(ui, 12), Theme.dp(ui, 11));
            card.setBackground(isRunning
                ? AutomationDesign.tier2ActiveBackground(ui)
                : AutomationDesign.tier2Background(ui));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
            clp.bottomMargin = Theme.dp(ui, 8);
            body.addView(card, clp);

            LinearLayout head = new LinearLayout(ui);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            card.addView(head);

            TextView badge = new TextView(ui);
            badge.setText(isDone ? "✓" : String.valueOf(e.index + 1));
            badge.setTextSize(11.5f);
            badge.setTypeface(Theme.medium());
            badge.setGravity(Gravity.CENTER);
            badge.setTextColor(isRunning ? AutomationDesign.teal()
                : isDone ? AutomationDesign.success() : AutomationDesign.textMuted());
            badge.setBackground(AutomationDesign.card(ui,
                AutomationDesign.tier1Card(),
                isRunning ? AutomationDesign.teal() : isDone ? AutomationDesign.successStroke() : AutomationDesign.tier2Stroke(),
                7f));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Theme.dp(ui, 24), Theme.dp(ui, 24));
            blp.rightMargin = Theme.dp(ui, 10);
            head.addView(badge, blp);

            LinearLayout titles = new LinearLayout(ui);
            titles.setOrientation(LinearLayout.VERTICAL);
            TextView title = new TextView(ui);
            title.setText(e.title);
            title.setTextSize(13.5f);
            title.setTypeface(Theme.medium());
            title.setTextColor(AutomationDesign.textPrimary());
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            titles.addView(title);

            TextView stateText = new TextView(ui);
            stateText.setText(e.status);
            stateText.setTextSize(11f);
            stateText.setTextColor(isRunning ? AutomationDesign.teal()
                : isDone ? AutomationDesign.success() : AutomationDesign.textMuted());
            titles.addView(stateText);
            head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView eta = new TextView(ui);
            eta.setText(e.eta);
            eta.setTextSize(12f);
            eta.setTypeface(Theme.medium());
            eta.setTextColor(isDone ? AutomationDesign.success() : AutomationDesign.teal());
            eta.setPadding(Theme.dp(ui, 8), 0, 0, 0);
            head.addView(eta);

            View rule = AutomationDesign.divider(ui);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, Math.max(1, Theme.dp(ui, 1)));
            rlp.topMargin = Theme.dp(ui, 7);
            rlp.bottomMargin = Theme.dp(ui, 7);
            card.addView(rule, rlp);

            TextView settings = new TextView(ui);
            settings.setText(e.settings);
            settings.setTextSize(11.5f);
            settings.setTextColor(AutomationDesign.textMuted());
            settings.setPadding(0, 0, 0, Theme.dp(ui, 3));
            card.addView(settings);

            for (String line : e.lines) {
                TextView row = new TextView(ui);
                row.setText(line);
                row.setTextSize(12f);
                row.setTextColor(line.startsWith("✓") ? AutomationDesign.success()
                    : line.startsWith("●") ? AutomationDesign.teal()
                    : AutomationDesign.textPrimary());
                row.setPadding(0, Theme.dp(ui, 2), 0, Theme.dp(ui, 2));
                card.addView(row);
            }
        }

        // --- Footer planning notes ---
        StringBuilder note = new StringBuilder();
        note.append("Estimates are planning projections — travel and daily steps can vary.");
        if (hasDailies) note.append("\nDaily times assume one buddy and a 15-minute incense. Done tasks take no time.");
        if (hasWalk) note.append("\nWalking uses currently loaded PokéStops and saved ranges.");

        TextView footer = new TextView(ui);
        footer.setText(note.toString());
        footer.setTextSize(11f);
        footer.setLineSpacing(Theme.dp(ui, 2), 1.15f);
        footer.setTextColor(AutomationDesign.textEyebrow());
        footer.setPadding(Theme.dp(ui, 4), Theme.dp(ui, 4), Theme.dp(ui, 4), Theme.dp(ui, 4));
        body.addView(footer);
    }
}
