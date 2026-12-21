package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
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
        cards = column();
        body.addView(cards);
        add = action(body, "+   Add activity", v -> {
            AlertDialog dialog = new AlertDialog.Builder(ui).setTitle("Add activity")
                .setItems(new String[]{"EZ Button Dailies", "Auto-walk nearby stops"}, (d, i) ->
                    edit(-1, new Step(i == 0 ? (EzDailies.steps() == 0 ? EzDailies.ALL : EzDailies.steps()) : 0, 150, false, -1, -1, -1)))
                .create();
            show(dialog);
        });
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
        if (steps.isEmpty()) label(cards, "Catch and spin use the global settings until you stop. Add activities to run a sequence.");
        for (int i = 0; i < steps.size(); i++) {
            int index = i;
            Step step = steps.get(i);
            LinearLayout card = column();
            int pad = Theme.dp(ui, 8);
            card.setPadding(pad, pad, pad, pad);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(current == i ? Theme.accentSoft() : Theme.raised());
            bg.setCornerRadius(Theme.dp(ui, 14));
            card.setBackground(bg);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = pad;
            cards.addView(card, params);
            String phase = i == current ? "  ·  In progress" : i < current ? "  ·  Finished" : "";
            String summary = step.daily()
                ? Integer.bitCount(EzDailies.pending(step.dailyMask)) + " of " + Integer.bitCount(step.dailyMask) + " pending"
                : step.count + " stops" + (step.loop ? " · repeat" : "");
            String caption = (i + 1) + "    " + step.title() + "   ·   " + summary + phase;
            TextView title = label(card, "");
            title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            title.setFocusable(true);
            title.setMinHeight(Theme.dp(ui, 44));
            title.setGravity(android.view.Gravity.CENTER_VERTICAL);
            LinearLayout details = column();
            card.addView(details);
            String layoutKey = "activity/" + step.id;
            Runnable display = () -> {
                title.setText((layout.getBoolean(layoutKey, false) ? "▾   " : "▸   ") + caption);
                details.setVisibility(layout.getBoolean(layoutKey, false) ? View.VISIBLE : View.GONE);
            };
            title.setOnClickListener(v -> {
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
                label(details, lines.toString());
            } else label(details, "Up to " + step.count + " stops  ·  " + (step.loop ? "Repeat until stopped" : "One pass"));
            List<String> changes = new ArrayList<>();
            if (step.catchM >= 0) changes.add("Catch " + step.catchM + " m");
            if (step.spinM >= 0) changes.add("Spin " + step.spinM + " m");
            if (step.speed >= 0) changes.add("Walk " + step.speed + " km/h");
            label(details, changes.isEmpty() ? "Uses global settings" : "Overrides · " + android.text.TextUtils.join("  ·  ", changes));
            if (!active) {
                LinearLayout row = new LinearLayout(ui);
                details.addView(row);
                action(row, "Edit", v -> edit(index, step));
                action(row, "↑", v -> move(index, -1)).setEnabled(i > 0);
                action(row, "↓", v -> move(index, 1)).setEnabled(i + 1 < steps.size());
                action(row, "Remove", v -> {
                    List<Step> copy = AutomationManager.activities();
                    copy.remove(index);
                    save(copy);
                });
            }
        }
        Theme.style(cards);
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
                catchM.getProgress() - 1, spinM.getProgress() - 1, speed.getProgress() - 1);
            List<Step> steps = AutomationManager.activities();
            if (index >= 0) steps.set(index, changed);
            else if (step.daily()) steps.add(0, changed);
            else steps.add(steps.size() > 0 && steps.get(steps.size()-1).loop ? steps.size()-1 : steps.size(), changed);
            save(steps);
            dialog.dismiss();
        });
    }
}
