package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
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
        heading(body, "Global Setup");
        buildCatching(ui, section(body, "Catching"));
        buildWalking(ui, section(body, "Walking"));

        heading(body, "Activities");
        Button walk = new Button(ui);
        walk.setText(autoWalkLabel());
        walk.setOnClickListener(view -> editAutoWalk(activity, () -> walk.setText(autoWalkLabel())));
        body.addView(walk);
        TextView walkStatus = new TextView(ui);
        body.addView(walkStatus);

        Button run = new Button(ui);
        run.setOnClickListener(view -> {
            if (AutomationManager.active()) {
                Control.stopAutomationManager();
            } else {
                String error = Control.startAutomationManager();
                if (error != null) Toast.makeText(ui, error, Toast.LENGTH_SHORT).show();
            }
            updateRun(run, walkStatus);
        });
        updateRun(run, walkStatus);
        body.addView(run);

        ScrollView scroll = new ScrollView(ui);
        scroll.addView(body);
        AlertDialog dialog = Theme.builder(ui).setTitle("Automation Manager").setView(scroll)
            .setPositiveButton("Close", null).create();
        Handler handler = new Handler(Looper.getMainLooper());
        Runnable refresh = new Runnable() {
            @Override public void run() {
                if (!dialog.isShowing()) return;
                updateRun(run, walkStatus);
                handler.postDelayed(this, 500);
            }
        };
        DialogLifecycle.bind(activity, dialog, () -> handler.removeCallbacks(refresh));
        dialog.setOnShowListener(ignored -> {
            Theme.style(body);
            Theme.chrome(dialog);
            refresh.run();
        });
        dialog.show();
    }

    private static void updateRun(Button run, TextView walkStatus) {
        boolean active = AutomationManager.active();
        String action = active ? "Stop" : "Start";
        if (!action.contentEquals(run.getText())) run.setText(action);
        String status = active ? AutoWalkDynamic.managedStatus() : "";
        if (!status.contentEquals(walkStatus.getText())) walkStatus.setText(status);
        walkStatus.setVisibility(status.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private static String autoWalkLabel() {
        return "Auto-walk · " + (AutomationManager.get(AUTO_WALK) == 0
            ? "Off" : AutomationManager.get(AUTO_WALK_POIS) + " POIs");
    }

    private static void editAutoWalk(Activity activity, Runnable saved) {
        Context ui = Theme.wrap(activity);
        LinearLayout body = column(ui);
        int pad = Theme.dp(ui, 16);
        body.setPadding(pad, 0, pad, pad);
        CheckBox include = new CheckBox(ui);
        include.setText("Include Auto-walk when starting");
        include.setChecked(AutomationManager.get(AUTO_WALK) != 0);
        body.addView(include);
        TextView label = new TextView(ui);
        label.setText("Number of POIs");
        body.addView(label);
        EditText count = new EditText(ui);
        count.setContentDescription("Number of POIs");
        count.setInputType(InputType.TYPE_CLASS_NUMBER);
        count.setSingleLine(true);
        count.setText(Integer.toString(AutomationManager.get(AUTO_WALK_POIS)));
        body.addView(count);
        AlertDialog dialog = Theme.builder(ui).setTitle("Auto-walk").setView(body)
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null).create();
        DialogLifecycle.bind(activity, dialog, null);
        dialog.setOnShowListener(view -> {
            Theme.style(body);
            Theme.chrome(dialog);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
                int requested;
                try { requested = Integer.parseInt(count.getText().toString().trim()); }
                catch (NumberFormatException invalid) { requested = 0; }
                if (!AUTO_WALK_POIS.valid(requested)) {
                    count.setError("Enter " + AUTO_WALK_POIS.min + "–" + AUTO_WALK_POIS.max + " POIs.");
                    return;
                }
                AutomationManager.configureAutoWalk(include.isChecked(), requested);
                saved.run();
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private static void heading(LinearLayout body, String text) {
        TextView label = new TextView(body.getContext());
        label.setText(text);
        label.setTextSize(18);
        body.addView(label);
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
