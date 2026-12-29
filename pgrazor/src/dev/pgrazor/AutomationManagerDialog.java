package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import static dev.pgrazor.AutomationManagerPreferences.Setting.*;

final class AutomationManagerDialog {
    private AutomationManagerDialog() {}

    static void show(Activity activity) {
        Context ui = Theme.wrap(activity);
        LinearLayout body = column(ui);
        int pad = Theme.dp(ui, 16);
        body.setPadding(pad, 0, pad, pad);
        TextView title = new TextView(ui);
        title.setText("Global Setup");
        title.setTextSize(18);
        body.addView(title);

        buildCatching(ui, section(body, "Catching"));
        buildWalking(ui, section(body, "Walking"));

        Button run = new Button(ui);
        run.setText(AutomationManager.active() ? "Stop" : "Start");
        run.setOnClickListener(view -> {
            if (AutomationManager.active()) {
                AutomationManager.setActive(false);
            } else if (!Control.startAutomationManager()) {
                Toast.makeText(ui, "Wait for the game and Autopilot support to be ready.", Toast.LENGTH_SHORT).show();
            }
            run.setText(AutomationManager.active() ? "Stop" : "Start");
        });
        body.addView(run);

        ScrollView scroll = new ScrollView(ui);
        scroll.addView(body);
        AlertDialog dialog = Theme.builder(ui).setTitle("Automation Manager").setView(scroll)
            .setPositiveButton("Close", null).create();
        DialogLifecycle.bind(activity, dialog, null);
        dialog.setOnShowListener(ignored -> {
            Theme.style(body);
            Theme.chrome(dialog);
        });
        dialog.show();
    }

    private static void buildCatching(Context ui, LinearLayout body) {
        Button mode = new Button(ui);
        body.addView(mode);
        LinearLayout radius = column(ui);
        slider(radius, "Batch Catch radius", BATCH_RADIUS, " m", () -> {});
        body.addView(radius);

        Button speed = new Button(ui);
        body.addView(speed);
        Runnable updateSpeed = () -> speed.setText("Catch speed: " + SmartCatchSettings.SPEED_NAMES[smartSpeedIndex()]);
        speed.setOnClickListener(view -> Theme.builder(ui).setTitle("Catch speed")
            .setSingleChoiceItems(SmartCatchSettings.SPEED_NAMES, smartSpeedIndex(), (dialog, choice) -> {
                AutomationManager.set(SMART_SPEED, SmartCatchSettings.SPEED_VALUES[choice]);
                updateSpeed.run();
                dialog.dismiss();
            }).setNegativeButton("Cancel", null).show());
        updateSpeed.run();

        String[] modes = {"Batch Catch", "Smart Catch"};
        Runnable updateMode = () -> {
            boolean batch = AutomationManager.get(BATCH_CATCH) != 0;
            mode.setText(modes[batch ? 0 : 1]);
            radius.setVisibility(batch ? View.VISIBLE : View.GONE);
            speed.setVisibility(batch ? View.GONE : View.VISIBLE);
        };
        mode.setOnClickListener(view -> Theme.builder(ui).setTitle("Catch mode")
            .setSingleChoiceItems(modes, AutomationManager.get(BATCH_CATCH) != 0 ? 0 : 1, (dialog, choice) -> {
                AutomationManager.set(BATCH_CATCH, choice == 0 ? 1 : 0);
                updateMode.run();
                dialog.dismiss();
            }).setNegativeButton("Cancel", null).show());
        updateMode.run();

        CheckBox spawn = new CheckBox(ui);
        spawn.setText("Spawn Booster");
        spawn.setChecked(Control.spawnBooster());
        spawn.setOnCheckedChangeListener((box, checked) -> Control.setSpawnBooster(checked));
        body.addView(spawn);
    }

    private static int smartSpeedIndex() {
        int speed = AutomationManager.get(SMART_SPEED);
        return SmartCatchSettings.speedIndex(speed < 0 ? SmartCatchSettings.speed() : speed);
    }

    private static void buildWalking(Context ui, LinearLayout body) {
        TextView help = new TextView(ui);
        help.setText("Applies to Auto-walk while Automation Manager is running.");
        body.addView(help);

        CheckBox randomize = new CheckBox(ui);
        randomize.setText("Randomize walking speed");
        body.addView(randomize);

        LinearLayout fixed = column(ui);
        slider(fixed, "Walking speed", WALK_SPEED, " km/h", () -> {});
        body.addView(fixed);
        LinearLayout range = column(ui);
        Runnable[] update = new Runnable[2];
        update[0] = slider(range, "Minimum speed", WALK_MIN, " km/h", () -> update[1].run());
        update[1] = slider(range, "Maximum speed", WALK_MAX, " km/h", () -> update[0].run());
        slider(range, "Change speed every", WALK_INTERVAL, " s", () -> {});
        body.addView(range);

        Runnable refresh = () -> {
            boolean random = AutomationManager.get(RANDOMIZE_SPEED) != 0;
            fixed.setVisibility(random ? View.GONE : View.VISIBLE);
            range.setVisibility(random ? View.VISIBLE : View.GONE);
        };
        randomize.setChecked(AutomationManager.get(RANDOMIZE_SPEED) != 0);
        randomize.setOnCheckedChangeListener((box, checked) -> {
            AutomationManager.set(RANDOMIZE_SPEED, checked ? 1 : 0);
            refresh.run();
        });
        refresh.run();
    }

    private static LinearLayout column(Context ui) {
        LinearLayout column = new LinearLayout(ui);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private static LinearLayout section(LinearLayout parent, String title) {
        Button toggle = new Button(parent.getContext());
        LinearLayout content = column(parent.getContext());
        content.setVisibility(View.GONE);
        toggle.setText(title + " ▸");
        toggle.setOnClickListener(view -> {
            boolean open = content.getVisibility() != View.VISIBLE;
            content.setVisibility(open ? View.VISIBLE : View.GONE);
            toggle.setText(title + (open ? " ▾" : " ▸"));
        });
        parent.addView(toggle);
        parent.addView(content);
        return content;
    }

    private static Runnable slider(LinearLayout parent, String title, AutomationManagerPreferences.Setting setting,
                                   String unit, Runnable onChange) {
        Context ui = parent.getContext();
        TextView label = new TextView(ui);
        parent.addView(label);
        SeekBar bar = new SeekBar(ui);
        bar.setContentDescription(title);
        bar.setMax(setting.max - setting.min);
        parent.addView(bar);
        Runnable refresh = () -> {
            int value = AutomationManager.get(setting);
            bar.setProgress(value - setting.min);
            label.setText(title + ": " + value + unit);
        };
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar slider, int progress, boolean fromUser) {
                if (!fromUser) return;
                AutomationManager.set(setting, progress + setting.min);
                refresh.run();
                onChange.run();
            }
            @Override public void onStartTrackingTouch(SeekBar slider) {}
            @Override public void onStopTrackingTouch(SeekBar slider) {}
        });
        refresh.run();
        return refresh;
    }
}
