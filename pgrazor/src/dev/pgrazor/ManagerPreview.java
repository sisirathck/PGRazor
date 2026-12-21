package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import dev.pgrazor.AutomationManagerPlan.Duration;
import dev.pgrazor.AutomationManagerPlan.Step;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Read-only projection of a new run. No movement, item use or daily state changes. */
final class ManagerPreview {
    private final List<Step> steps = AutomationManager.activities();
    private final int catchM = AutomationManager.savedAutoAreaCatchRadiusM();
    private final int spinM = AutomationManager.savedAutoAreaSpinRadiusM();
    private final int speed = AutomationManager.savedWalkSpeedKmh();
    private final boolean randomSpeed = AutomationManager.randomizeWalkSpeed();
    private final int slow = randomSpeed ? AutomationManager.walkSpeedRandomMinKmh() : speed;
    private final int fast = randomSpeed ? AutomationManager.walkSpeedRandomMaxKmh() : speed;
    private final List<String[]> rows = new ArrayList<>();
    private final Duration total = new Duration();
    private final int outstanding = EzDailies.pending(EzDailies.ALL);
    private int pending = outstanding;
    private boolean repeats, hasWalk, hasDailies;
    private double lat = Control.engine.latitude, lon = Control.engine.longitude;

    static void show(Activity activity) {
        Context ui = Theme.wrap(activity);
        ScrollView scroll = new ScrollView(ui);
        LinearLayout body = new LinearLayout(ui);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dp(ui, 16);
        body.setPadding(pad, pad, pad, pad);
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
            line(body, "Estimating plan…", false);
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
            StringBuilder detail = new StringBuilder();
            int spin = step.spinM < 0 ? spinM : step.spinM;
            int min = step.speed < 0 ? slow : step.speed;
            int max = step.speed < 0 ? fast : step.speed;
            detail.append("Catch ").append(AutomationManagerPreferences.formatAutoAreaCatch(step.catchM < 0 ? catchM : step.catchM))
                .append("  ·  Spin ").append(AutomationManagerPreferences.formatAutoAreaSpin(spin))
                .append("  ·  ").append(min == max ? "" + min : min + "–" + max).append(" km/h");
            if (step.daily()) {
                hasDailies = true;
                for (EzDailies.Step task : EzDailies.ORDER) {
                    if ((step.dailyMask & task.bit()) == 0) continue;
                    detail.append("\n").append(task.label).append("  ·  ");
                    if ((pending & task.bit()) == 0) {
                        detail.append((outstanding & task.bit()) == 0 ? "Done today · skip" : "Already planned · skip");
                    } else {
                        Duration estimate = new Duration();
                        allowance(task, estimate);
                        time.add(estimate.low, estimate.high);
                        detail.append(estimate.range());
                    }
                }
                // A later duplicate assumes the first attempt succeeded.
                pending &= ~step.dailyMask;
            } else {
                if (!hasWalk) points = AutomationManagerDialog.parsePois(Control.mapPoiSnapshot(), false);
                hasWalk = true;
                repeats |= step.loop;
                if (max == 0) {
                    detail.append("\nPaused · set a walk speed to continue");
                    time.add(0, -1);
                } else if (points == null || points.length == 0 || !AutoWalkPlanner.valid(lat, lon)) {
                    detail.append("\nWaiting for nearby stops · Refresh when the map loads");
                    time.add(0, -1);
                } else {
                    AutoWalkPlanner.Plan route = AutoWalkPlanner.planOptimized(lat, lon, points, step.count, spin, step.loop);
                    if (route.empty()) {
                        detail.append("\nNo usable stops · Refresh when the map loads");
                        time.add(0, -1);
                    } else {
                        double meters = AutoWalkPlanner.routeLengthMeters(lat, lon, route.route, false);
                        detail.append("\n").append(route.selected()).append(" stops  ·  ").append(Math.round(meters)).append(" m");
                        time.walk(meters, min, max);
                        if (step.loop) detail.append("  ·  First pass, then repeats");
                        double[] end = route.route[route.route.length - 1];
                        lat = end[0];
                        lon = end[1];
                    }
                }
            }
            total.add(time.low, time.high);
            rows.add(new String[]{(i + 1) + ".  " + step.title() + "   ·   " + time.range(), detail.toString()});
        }
    }

    private static void line(LinearLayout body, String text, boolean heading) {
        TextView view = new TextView(body.getContext());
        int gap = Theme.dp(body.getContext(), 6);
        view.setPadding(0, heading ? gap * 2 : gap, 0, gap);
        view.setTextSize(heading ? 16 : 14);
        if (heading) view.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        view.setText(text);
        body.addView(view);
        Theme.style(view);
        if (heading) view.setTextColor(Theme.accent());
    }

    private void render(LinearLayout body) {
        body.removeAllViews();
        line(body, steps.isEmpty() || repeats ? "Runs until stopped" : "Estimated total  ·  " + total.range(), true);
        if (repeats) line(body, "Through first pass  ·  " + total.range(), false);
        line(body, (AutomationManager.batchCatch() ? "Batch Catch" : "Smart Catch") + "  ·  Catch "
            + AutomationManagerPreferences.formatAutoAreaCatch(catchM) + "  ·  Spin "
            + AutomationManagerPreferences.formatAutoAreaSpin(spinM), false);
        if (steps.isEmpty()) line(body, "No queued activities. Background catch and spin follow global settings.", false);
        for (String[] row : rows) {
            line(body, row[0], true);
            line(body, row[1], false);
        }
        if (hasDailies) line(body, "Daily times are rough budgets for a new run, assuming one buddy and a 15-minute incense. Completed tasks take no time. Repeated tasks assume earlier success.", false);
        if (hasWalk) line(body, "Walking uses currently loaded stops and saved ranges. New stops, random radii, skipped stops and daily travel can change the route.", false);
        if (!steps.isEmpty()) line(body, "Estimates exclude cooldowns, loading and interruptions.", false);
    }
}
