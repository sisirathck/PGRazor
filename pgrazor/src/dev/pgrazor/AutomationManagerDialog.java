package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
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
        if (activity.isFinishing() || activity.isDestroyed()) return;
        Context ui = Theme.wrap(activity);
        Dialog dialog = new Dialog(ui);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = column(ui);
        ScrollView scroll = new ScrollView(ui);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        int gutter = Theme.dp(ui, SettingsUi.gutter(ui));
        LinearLayout body = column(ui);
        body.setPadding(gutter, Theme.dp(ui, 8), gutter, Theme.dp(ui, 16));
        scroll.addView(body);
        TextView title = SettingsUi.title(ui, "Automation Manager");
        title.setAccessibilityHeading(true);
        title.setMinHeight(Theme.dp(ui, 48));
        title.setGravity(Gravity.CENTER_VERTICAL);
        body.addView(title);

        TextView walkStatus = SettingsUi.caption(ui, "");
        walkStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        walkStatus.setPadding(0, Theme.dp(ui, 4), 0, Theme.dp(ui, 8));
        body.addView(walkStatus);

        Button run = action(ui, "");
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

        heading(body, "Global Setup");
        buildCatching(ui, section(body, "Catching"));
        buildWalking(ui, section(body, "Walking"));

        heading(body, "Activities");
        LinearLayout activities = card(body);
        Button walk = row(activities, autoWalkLabel());
        walk.setOnClickListener(view -> editAutoWalk(activity, () -> walk.setText(autoWalkLabel())));

        root.addView(SettingsUi.divider(ui), new LinearLayout.LayoutParams(-1, Theme.dp(ui, 1)));
        LinearLayout footer = column(ui);
        footer.setPadding(gutter, Theme.dp(ui, 8), gutter, Theme.dp(ui, 8));
        Button done = action(ui, "Done");
        done.setOnClickListener(view -> dialog.dismiss());
        footer.addView(done);
        root.addView(footer);
        dialog.setContentView(root);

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
            Window window = dialog.getWindow();
            if (window != null) {
                window.setLayout(-1, -1);
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                Theme.card(dialog);
                SettingsUi.systemBars(window, !Theme.dark());
            }
            refresh.run();
        });
        dialog.show();
    }

    private static void updateRun(Button run, TextView walkStatus) {
        boolean active = AutomationManager.active();
        String action = active ? "Stop" : "Start";
        if (!action.contentEquals(run.getText())) {
            run.setText(action);
            int fill = active ? (Theme.dark() ? 0xffa93740 : 0xffb3261e) : Theme.accentFill();
            run.setBackground(SettingsUi.ripple(SettingsUi.rounded(run.getContext(), fill, 10)));
        }
        String status = active ? AutoWalkDynamic.managedStatus() : "";
        if (!status.contentEquals(walkStatus.getText())) walkStatus.setText(status);
        walkStatus.setVisibility(status.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private static String autoWalkLabel() {
        return "Auto-walk: " + (AutomationManager.get(AUTO_WALK) == 0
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

    private static Button action(Context ui, String title) {
        Button button = new Button(ui);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(Theme.medium());
        button.setTextColor(Color.WHITE);
        button.setStateListAnimator(null);
        button.setMinHeight(Theme.dp(ui, 48));
        button.setBackground(SettingsUi.ripple(SettingsUi.rounded(ui, Theme.accentFill(), 10)));
        return button;
    }

    private static void heading(LinearLayout body, String text) {
        Context ui = body.getContext();
        TextView label = SettingsUi.sectionLabel(ui, text);
        label.setAccessibilityHeading(true);
        label.setPadding(0, Theme.dp(ui, 16), 0, Theme.dp(ui, 8));
        body.addView(label);
    }

    private static Button row(LinearLayout parent, String title) {
        SettingsUi.RowButton button = new SettingsUi.RowButton(parent.getContext(), title);
        button.setFlat(true);
        button.setMaxLines(Integer.MAX_VALUE);
        button.setEllipsize(null);
        parent.addView(button);
        return button;
    }

    private static void buildCatching(Context ui, LinearLayout body) {
        Button mode = row(body, "");
        LinearLayout radius = column(ui);
        slider(radius, "Batch Catch radius", BATCH_RADIUS, " m", () -> {});
        body.addView(radius);

        Button speed = row(body, "");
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
            mode.setText("Catch mode: " + modes[batch ? 0 : 1]);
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

        CheckBox spawn = checkBox(body, "Spawn Booster");
        spawn.setChecked(Control.spawnBooster());
        spawn.setOnCheckedChangeListener((box, checked) -> Control.setSpawnBooster(checked));
    }

    private static int smartSpeedIndex() {
        int speed = AutomationManager.get(SMART_SPEED);
        return SmartCatchSettings.speedIndex(speed < 0 ? SmartCatchSettings.speed() : speed);
    }

    private static void buildWalking(Context ui, LinearLayout body) {
        TextView help = SettingsUi.caption(ui, "Applies to Auto-walk while Automation Manager is running.");
        help.setPadding(Theme.dp(ui, 14), Theme.dp(ui, 8), Theme.dp(ui, 14), 0);
        body.addView(help);

        CheckBox randomize = checkBox(body, "Randomize walking speed");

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

    private static CheckBox checkBox(LinearLayout parent, String title) {
        Context ui = parent.getContext();
        CheckBox box = new CheckBox(ui);
        box.setText(title);
        box.setMinHeight(Theme.dp(ui, SettingsUi.rowMinHeight(ui)));
        box.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 6), Theme.dp(ui, 14), Theme.dp(ui, 6));
        SettingsUi.styleTree(ui, box);
        parent.addView(box);
        return box;
    }

    private static LinearLayout card(LinearLayout parent) {
        Context ui = parent.getContext();
        LinearLayout card = column(ui);
        card.setBackground(SettingsUi.cardBackground(ui));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = Theme.dp(ui, 8);
        parent.addView(card, params);
        return card;
    }

    private static LinearLayout section(LinearLayout parent, String title) {
        Context ui = parent.getContext();
        LinearLayout card = card(parent);
        LinearLayout header = new LinearLayout(ui);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Theme.dp(ui, 14), Theme.dp(ui, 8), Theme.dp(ui, 14), Theme.dp(ui, 8));
        header.setMinimumHeight(Theme.dp(ui, SettingsUi.rowMinHeight(ui)));
        header.setBackground(SettingsUi.pressable(ui));
        header.setFocusable(true);
        TextView label = SettingsUi.text(ui, title, (int) Theme.TYPE_BODY, Theme.ink());
        label.setTypeface(Theme.medium());
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        SettingsUi.Chevron chevron = new SettingsUi.Chevron(ui);
        header.addView(chevron, new LinearLayout.LayoutParams(Theme.dp(ui, 16), Theme.dp(ui, 16)));
        card.addView(header);

        LinearLayout content = column(ui);
        content.setShowDividers(LinearLayout.SHOW_DIVIDER_BEGINNING | LinearLayout.SHOW_DIVIDER_MIDDLE);
        content.setDividerDrawable(SettingsUi.hairline(ui));
        content.setVisibility(View.GONE);
        describeSection(header, title, false);
        header.setOnClickListener(view -> {
            boolean open = content.getVisibility() != View.VISIBLE;
            content.setVisibility(open ? View.VISIBLE : View.GONE);
            describeSection(header, title, open);
            chevron.open = open;
            chevron.invalidate();
        });
        card.addView(content);
        return content;
    }

    private static void describeSection(View header, String title, boolean open) {
        String state = open ? "Expanded" : "Collapsed";
        if (Build.VERSION.SDK_INT >= 30) {
            header.setContentDescription(title);
            header.setStateDescription(state);
        } else {
            header.setContentDescription(title + ", " + state);
        }
    }

    private static Runnable slider(LinearLayout parent, String title, AutomationManagerPreferences.Setting setting,
                                   String unit, Runnable onChange) {
        Context ui = parent.getContext();
        LinearLayout header = new LinearLayout(ui);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Theme.dp(ui, 14), Theme.dp(ui, 8), Theme.dp(ui, 14), 0);
        TextView label = SettingsUi.text(ui, title, 13, Theme.ink());
        header.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView readout = SettingsUi.text(ui, "", 13, Theme.accent());
        readout.setTypeface(Theme.medium());
        readout.setPadding(Theme.dp(ui, 8), 0, 0, 0);
        header.addView(readout);
        parent.addView(header);
        SeekBar bar = new SeekBar(ui);
        SettingsUi.styleTree(ui, bar);
        bar.setContentDescription(title);
        bar.setMax(setting.max - setting.min);
        parent.addView(bar);
        Runnable refresh = () -> {
            int value = AutomationManager.get(setting);
            bar.setProgress(value - setting.min);
            readout.setText(value + unit);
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
