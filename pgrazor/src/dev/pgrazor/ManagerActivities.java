package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import dev.pgrazor.AutomationManagerPlan.Step;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Edits a copy. Changes become runnable only after Save. */
final class ManagerActivities {
    private final Activity activity;
    private final Context ui;
    private final LinearLayout cards;
    private final Button add;
    private String rendered;
    private final android.content.SharedPreferences layout;
    private Runnable update;

    ManagerActivities(Activity activity, LinearLayout body) {
        this.activity = activity;
        ui = body.getContext();
        layout = ManagerRules.layout(ui);
        body.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 2), Theme.dp(ui, 12), Theme.dp(ui, 12));
        cards = column();
        body.addView(cards);
        add = action(body, "+   Add activity", v -> {
            AlertDialog dialog = new AlertDialog.Builder(ui).setTitle("Add activity")
                .setItems(new String[]{"EZ Button Dailies", "Auto-walk nearby stops"}, (d, i) ->
                    edit(-1, new Step(i == 0 ? (EzDailies.steps() == 0 ? EzDailies.ALL : EzDailies.steps()) : 0, 150, false, -1, -1, -1)))
                .create();
            show(dialog);
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, Theme.dp(ui, 42));
        alp.topMargin = Theme.dp(ui, 4);
        add.setLayoutParams(alp);
        add.setTextSize(13);
        add.setTypeface(Theme.medium());
        styleAddButton();
    }

    private void styleAddButton() {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Theme.dp(ui, Theme.RADIUS_CONTROL));
        bg.setColor(Theme.surface());
        bg.setStroke(Math.max(1, Theme.dp(ui, 1)), Theme.border());
        add.setBackground(SettingsUi.ripple(bg));
        add.setTextColor(Theme.accent());
        add.setStateListAnimator(null);
        add.setElevation(0);
    }

    void applyTheme() {
        styleAddButton();
        rendered = null;
        if (update != null) update.run();
    }

    private void show(AlertDialog dialog) {
        DialogLifecycle.bind(activity, dialog, () -> {});
        dialog.show();
        Theme.chrome(dialog);
    }

    private LinearLayout column() {
        LinearLayout box = new LinearLayout(ui);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    private TextView label(LinearLayout parent, String text) {
        TextView t = new TextView(ui);
        t.setText(text);
        int pad = Theme.dp(ui, 8);
        t.setPadding(pad, pad, pad, pad);
        parent.addView(t);
        return t;
    }

    private Button action(LinearLayout parent, String text, View.OnClickListener click) {
        Button b = new Button(ui);
        b.setAllCaps(false);
        b.setText(text);
        b.setOnClickListener(click);
        if (parent.getOrientation() == LinearLayout.HORIZONTAL) parent.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        else parent.addView(b);
        return b;
    }

    void refresh(Runnable update) {
        this.update = update;
        List<Step> steps = AutomationManager.activities();
        boolean active = AutomationManager.active();
        int current = AutomationManager.currentActivity();
        StringBuilder key = new StringBuilder().append(active).append(current);
        for (Step step : steps) {
            key.append('/').append(step.encode());
            if (step.daily()) {
                key.append(':').append(EzDailies.pending(step.dailyMask));
                if (active) for (EzDailies.Step task : EzDailies.ORDER) key.append(EzDailies.result(task));
            }
        }
        if (key.toString().equals(rendered)) return;
        rendered = key.toString();
        cards.removeAllViews();
        add.setVisibility(active || steps.size() >= AutomationManagerPlan.LIMIT ? View.GONE : View.VISIBLE);
        if (steps.isEmpty()) {
            TextView empty = label(cards, "Catch & spin run using Global Settings. Add activities to build an ordered sequence.");
            empty.setTextSize(12);
            empty.setTextColor(Theme.muted());
            empty.setPadding(Theme.dp(ui, 4), Theme.dp(ui, 4), Theme.dp(ui, 4), Theme.dp(ui, 8));
        }
        for (int i = 0; i < steps.size(); i++) {
            int index = i;
            Step step = steps.get(i);
            boolean isCurrent = current == i;
            boolean isDone = current > i;

            LinearLayout card = column();
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(isCurrent ? Theme.accentSoft() : Theme.surface());
            bg.setCornerRadius(Theme.dp(ui, 11));
            bg.setStroke(Math.max(1, Theme.dp(ui, 1)), isCurrent ? Theme.accent() : Theme.border());
            card.setBackground(bg);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = Theme.dp(ui, 8);
            cards.addView(card, params);

            // Clean header row: step badge + title/summary + chevron
            LinearLayout header = new LinearLayout(ui);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setPadding(Theme.dp(ui, 10), Theme.dp(ui, 10), Theme.dp(ui, 12), Theme.dp(ui, 10));
            header.setMinimumHeight(Theme.dp(ui, 48));
            header.setClickable(true);
            header.setFocusable(true);
            header.setBackground(Theme.rowRipple(ui));
            card.addView(header);

            TextView badge = new TextView(ui);
            badge.setText(isDone ? "✓" : String.valueOf(i + 1));
            badge.setTextSize(12);
            badge.setTypeface(Theme.medium());
            badge.setGravity(Gravity.CENTER);
            badge.setTextColor(isCurrent ? Theme.accent() : isDone ? Theme.success() : Theme.muted());
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setCornerRadius(Theme.dp(ui, 8));
            badgeBg.setColor(isCurrent ? Theme.accentSoft() : Theme.raised());
            badgeBg.setStroke(Math.max(1, Theme.dp(ui, 1)), isCurrent ? Theme.accent() : Theme.border());
            badge.setBackground(badgeBg);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Theme.dp(ui, 26), Theme.dp(ui, 26));
            blp.rightMargin = Theme.dp(ui, 10);
            header.addView(badge, blp);

            LinearLayout texts = column();
            TextView title = new TextView(ui);
            title.setText(step.title());
            title.setTextSize(14);
            title.setTypeface(Theme.medium());
            title.setTextColor(Theme.ink());
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(title);

            String phase = isCurrent ? " · In progress" : isDone ? " · Finished" : "";
            String summaryText = step.daily()
                ? Integer.bitCount(EzDailies.pending(step.dailyMask)) + " of " + Integer.bitCount(step.dailyMask) + " pending" + phase
                : step.count + " stops" + (step.loop ? " · repeat" : "") + phase;
            TextView sub = new TextView(ui);
            sub.setText(summaryText);
            sub.setTextSize(12);
            sub.setTextColor(isCurrent ? Theme.accent() : Theme.muted());
            sub.setMaxLines(1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(sub);
            header.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

            SettingsUi.Chevron chevron = new SettingsUi.Chevron(ui);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Theme.dp(ui, 16), Theme.dp(ui, 16));
            clp.leftMargin = Theme.dp(ui, 8);
            header.addView(chevron, clp);

            LinearLayout details = column();
            details.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 2), Theme.dp(ui, 12), Theme.dp(ui, 12));
            card.addView(details);

            View rule = new View(ui);
            rule.setBackgroundColor(Theme.border());
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, Math.max(1, Theme.dp(ui, 1)));
            rlp.bottomMargin = Theme.dp(ui, 8);
            details.addView(rule, rlp);

            String layoutKey = "activity/" + step.id;
            Runnable display = () -> {
                boolean open = layout.getBoolean(layoutKey, false);
                details.setVisibility(open ? View.VISIBLE : View.GONE);
                chevron.open = open;
                chevron.invalidate();
            };
            header.setOnClickListener(v -> {
                layout.edit().putBoolean(layoutKey, details.getVisibility() != View.VISIBLE).apply();
                display.run();
            });
            display.run();

            if (step.daily()) {
                StringBuilder lines = new StringBuilder();
                int pending = EzDailies.pending(step.dailyMask);
                for (EzDailies.Step task : EzDailies.ORDER) {
                    if ((step.dailyMask & task.bit()) == 0) continue;
                    if (lines.length() > 0) lines.append('\n');
                    boolean done = (pending & task.bit()) == 0;
                    lines.append(done ? "✓  " : "○  ").append(task.label);
                    String result = active && i <= current ? EzDailies.result(task) : "";
                    if (done) lines.append("  ·  Done today");
                    else if (!result.isEmpty() && !"Done today".equals(result)) lines.append("  ·  ").append(result);
                }
                TextView tasksView = new TextView(ui);
                tasksView.setText(lines.toString());
                tasksView.setTextSize(12);
                tasksView.setLineSpacing(Theme.dp(ui, 2), 1.15f);
                tasksView.setTextColor(Theme.muted());
                tasksView.setPadding(0, Theme.dp(ui, 2), 0, Theme.dp(ui, 6));
                details.addView(tasksView);
            } else {
                TextView info = new TextView(ui);
                info.setText("Up to " + step.count + " stops  ·  " + (step.loop ? "Repeat until stopped" : "One pass"));
                info.setTextSize(12);
                info.setTextColor(Theme.muted());
                info.setPadding(0, Theme.dp(ui, 2), 0, Theme.dp(ui, 4));
                details.addView(info);
            }

            List<String> changes = new ArrayList<>();
            if (step.catchM >= 0) changes.add("Catch " + step.catchM + " m");
            if (step.spinM >= 0) changes.add("Spin " + step.spinM + " m");
            if (step.speed >= 0) changes.add("Walk " + step.speed + " km/h");
            TextView overrides = new TextView(ui);
            overrides.setText(changes.isEmpty() ? "Uses global settings" : "Overrides  ·  " + TextUtils.join("  ·  ", changes));
            overrides.setTextSize(12);
            overrides.setTextColor(changes.isEmpty() ? Theme.faint() : Theme.accent());
            overrides.setPadding(0, 0, 0, Theme.dp(ui, 8));
            details.addView(overrides);

            if (!active) {
                LinearLayout row = new LinearLayout(ui);
                row.setOrientation(LinearLayout.HORIZONTAL);
                details.addView(row);
                Button editBtn = miniAction(row, "Edit", v -> edit(index, step), 1.2f);
                Button upBtn = miniAction(row, "↑", v -> move(index, -1), 0.7f);
                upBtn.setEnabled(i > 0);
                upBtn.setAlpha(i > 0 ? 1f : 0.4f);
                Button downBtn = miniAction(row, "↓", v -> move(index, 1), 0.7f);
                downBtn.setEnabled(i + 1 < steps.size());
                downBtn.setAlpha(i + 1 < steps.size() ? 1f : 0.4f);
                Button removeBtn = miniAction(row, "Remove", v -> {
                    List<Step> copy = AutomationManager.activities();
                    copy.remove(index);
                    save(copy);
                }, 1.3f);
                removeBtn.setTextColor(Theme.danger());
                editBtn.setTextColor(Theme.ink());
            }
        }
    }

    private Button miniAction(LinearLayout row, String text, View.OnClickListener click, float weight) {
        Button b = new Button(ui);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextSize(12);
        b.setTypeface(Theme.medium());
        b.setTextColor(Theme.muted());
        b.setStateListAnimator(null);
        b.setElevation(0);
        b.setPadding(Theme.dp(ui, 6), 0, Theme.dp(ui, 6), 0);
        b.setMinHeight(Theme.dp(ui, 36));
        b.setMinimumHeight(Theme.dp(ui, 36));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Theme.dp(ui, 8));
        bg.setColor(Theme.raised());
        bg.setStroke(Math.max(1, Theme.dp(ui, 1)), Theme.border());
        b.setBackground(SettingsUi.ripple(bg));
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Theme.dp(ui, 36), weight);
        lp.leftMargin = row.getChildCount() == 0 ? 0 : Theme.dp(ui, 6);
        row.addView(b, lp);
        return b;
    }

    private void move(int index, int delta) {
        List<Step> steps = AutomationManager.activities();
        Collections.swap(steps, index, index + delta);
        save(steps);
    }

    private void save(List<Step> steps) {
        // A repeating route must not starve later activities.
        for (int i = 0; i + 1 < steps.size(); i++) {
            Step s = steps.get(i);
            if (s.loop) {
                Toast.makeText(ui, "Only the last walk can repeat. Turn off repeat or move it last.", Toast.LENGTH_LONG).show();
                return;
            }
        }
        rendered = null;
        AutomationManager.replaceActivities(steps);
        update.run();
    }

    private SeekBar slider(LinearLayout box, String name, int value, int min, int max, String unit) {
        TextView t = label(box, "");
        SeekBar bar = new SeekBar(ui);
        bar.setMax(max - min);
        bar.setContentDescription(name);
        Runnable draw = () -> {
            int n = min + bar.getProgress();
            t.setText(name + "   ·   " + (n < 0 ? "Use global" : n == 0 ? "Off" : n + unit));
        };
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int n, boolean user) { draw.run(); }
            public void onStartTrackingTouch(SeekBar b) {}
            public void onStopTrackingTouch(SeekBar b) {}
        });
        bar.setProgress(value - min);
        draw.run();
        box.addView(bar);
        return bar;
    }

    private void edit(int index, Step step) {
        LinearLayout box = column();
        int pad = Theme.dp(ui, 16);
        box.setPadding(pad, pad, pad, pad);
        List<CheckBox> tasks = new ArrayList<>();
        CheckBox loop = new CheckBox(ui);
        SeekBar count = null;
        if (step.daily()) {
            label(box, "Current account · Completed tasks are skipped today and stay selected for tomorrow.");
            int pending = EzDailies.pending(EzDailies.ALL);
            for (EzDailies.Step task : EzDailies.ORDER) {
                CheckBox check = new CheckBox(ui);
                check.setText(task.label + ((pending & task.bit()) == 0 ? "  ·  Done today" : ""));
                check.setChecked((step.dailyMask & task.bit()) != 0);
                tasks.add(check);
                box.addView(check);
            }
        } else {
            count = slider(box, "Maximum nearby stops", step.count, 1, 500, "");
            loop.setText("Repeat until stopped · final activity only");
            loop.setChecked(step.loop);
            box.addView(loop);
        }
        SeekBar stops = count;
        label(box, "Activity overrides · Slide fully left to use global settings.");
        SeekBar catchM = slider(box, "Catch radius", step.catchM, -1, 50, " m");
        SeekBar spinM = slider(box, "Spin radius", step.spinM, -1, 80, " m");
        SeekBar speed = slider(box, "Walk speed", step.speed, -1, 30, " km/h");
        LinearLayout routeSettings = column();
        label(routeSettings, "Daily Route overrides · Slide fully left to use global settings.");
        SeekBar routeCatch = slider(routeSettings, "Route catch radius", step.routeCatchM, -1, 50, " m");
        SeekBar routeSpin = slider(routeSettings, "Route spin radius", step.routeSpinM, -1, 80, " m");
        SeekBar routeSpeed = slider(routeSettings, "Route walk speed", step.routeSpeed, -1, 30, " km/h");
        if (step.daily()) {
            CheckBox route = tasks.get(java.util.Arrays.asList(EzDailies.ORDER).indexOf(EzDailies.Step.ROUTE));
            box.addView(routeSettings);
            routeSettings.setVisibility(route.isChecked() ? View.VISIBLE : View.GONE);
            route.setOnCheckedChangeListener((button, checked) ->
                routeSettings.setVisibility(checked ? View.VISIBLE : View.GONE));
        }
        ScrollView scroll = new ScrollView(ui);
        scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(ui).setTitle(step.title()).setView(scroll)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        show(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int mask = 0;
            for (int i = 0; i < tasks.size(); i++) if (tasks.get(i).isChecked()) mask |= EzDailies.ORDER[i].bit();
            if (step.daily() && mask == 0) {
                tasks.get(0).setError("Select at least one task");
                return;
            }
            Step changed = new Step(step.id, mask, stops == null ? 150 : stops.getProgress() + 1, loop.isChecked(),
                catchM.getProgress() - 1, spinM.getProgress() - 1, speed.getProgress() - 1,
                routeCatch.getProgress() - 1, routeSpin.getProgress() - 1, routeSpeed.getProgress() - 1);
            List<Step> steps = AutomationManager.activities();
            if (index >= 0) steps.set(index, changed);
            else if (step.daily()) steps.add(0, changed);
            else steps.add(steps.size() > 0 && steps.get(steps.size()-1).loop ? steps.size()-1 : steps.size(), changed);
            save(steps);
            dialog.dismiss();
        });
    }
}
