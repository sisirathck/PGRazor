package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

public final class AutomationManagerDialog {
    private AutomationManagerDialog() {}

    private static Button button(LinearLayout parent, String title) {
        Button b = new Button(parent.getContext());
        b.setAllCaps(false);
        b.setText(title);
        parent.addView(b);
        return b;
    }

    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        Context ui = Theme.wrap(activity);
        LinearLayout body = new LinearLayout(ui);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dp(ui, 16);
        body.setPadding(pad, pad, pad, pad);

        ManagerPresets presets = new ManagerPresets(ui);
        LinearLayout row = new LinearLayout(ui);
        body.addView(row);
        Button picker = button(row, "");
        picker.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        Button save = button(row, "Save as…");


        TextView status = new TextView(ui);
        status.setTypeface(android.graphics.Typeface.MONOSPACE);
        status.setTextSize(12);
        status.setPadding(pad, pad, pad, pad);
        ScrollView console = new ScrollView(ui);
        console.addView(status);
        console.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN
                    && (v.canScrollVertically(1) || v.canScrollVertically(-1))) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            }
            return false;
        });
        body.addView(console, -1, Theme.dp(ui, 104));
        Button enabled = button(body, "");
        enabled.setSingleLine(false);
        enabled.setMaxLines(4);
        enabled.setMinHeight(Theme.dp(ui, 58));
        java.util.ArrayDeque<String> history = new java.util.ArrayDeque<>();
        String[] previous = {null};
        java.text.SimpleDateFormat clock = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault());

        ManagerRules rules = new ManagerRules(body);
        LinearLayout lanes = rules.area.content;
        LinearLayout walking = rules.speed.content;

        final CheckBox showActionBtn = new CheckBox(ui);
        showActionBtn.setText("Show action button on screen (AM)");
        rules.controls.content.addView(showActionBtn);

        final String[] catchModes = {"Batch Catch", "Smart Catch"};
        final Button catchMode = button(lanes, "");
        final TextView batchHelp = new TextView(ui);
        lanes.addView(batchHelp);

        final CheckBox pauseCooldown = new CheckBox(ui);
        pauseCooldown.setText("Pause Catch & Spin during cooldown");
        rules.controls.content.addView(pauseCooldown);

        final TextView radiusLabel = new TextView(ui);
        radiusLabel.setPadding(0, Theme.dp(ui, 10), 0, Theme.dp(ui, 4));
        lanes.addView(radiusLabel);

        final SeekBar radiusSlider = new SeekBar(ui);
        radiusSlider.setContentDescription("Auto Area Catch radius in metres");
        radiusSlider.setMax(AutomationManagerPreferences.AUTO_AREA_CATCH_MAX_M);
        lanes.addView(radiusSlider);

        final Button catchSpeedRow = new Button(ui);
        catchSpeedRow.setAllCaps(false);
        lanes.addView(catchSpeedRow);
        Button smartOptions = button(lanes, "Smart Catch options  ·  Shared with Autopilot   ›");
        smartOptions.setOnClickListener(v -> SmartCatchSettings.show(activity));

        final TextView spinRadiusLabel = new TextView(ui);
        spinRadiusLabel.setPadding(0, Theme.dp(ui, 12), 0, Theme.dp(ui, 4));
        lanes.addView(spinRadiusLabel);

        final SeekBar spinRadiusSlider = new SeekBar(ui);
        spinRadiusSlider.setContentDescription("Auto Area Spin radius in metres");
        spinRadiusSlider.setMax(AutomationManagerPreferences.AUTO_AREA_SPIN_MAX_M);
        lanes.addView(spinRadiusSlider);

        final CheckBox randomize = new CheckBox(ui);
        randomize.setText("Randomize radii on start (Catch 15–50 m, Spin 15–80 m)");
        randomize.setPadding(0, Theme.dp(ui, 10), 0, 0);
        lanes.addView(randomize);

        final TextView speedLabel = new TextView(ui);
        speedLabel.setPadding(0, Theme.dp(ui, 12), 0, Theme.dp(ui, 4));
        walking.addView(speedLabel);

        final SeekBar speedSlider = new SeekBar(ui);
        speedSlider.setContentDescription("Global walk speed in km/h");
        speedSlider.setMax(AutomationManagerPreferences.WALK_SPEED_MAX_KMH);
        walking.addView(speedSlider);

        final CheckBox randomizeSpeed = new CheckBox(ui);
        randomizeSpeed.setText("Randomize walk speed on interval");
        randomizeSpeed.setPadding(0, Theme.dp(ui, 8), 0, 0);
        walking.addView(randomizeSpeed);

        LinearLayout intervals = new LinearLayout(ui);
        intervals.setOrientation(LinearLayout.VERTICAL);
        walking.addView(intervals);
        TextView rangeLabel = new TextView(ui);
        intervals.addView(rangeLabel);
        WalkSpeedRange speedRange = new WalkSpeedRange(ui, rangeLabel);
        intervals.addView(speedRange);

        final TextView speedIntervalLabel = new TextView(ui);
        speedIntervalLabel.setPadding(0, Theme.dp(ui, 6), 0, Theme.dp(ui, 2));
        intervals.addView(speedIntervalLabel);

        final SeekBar speedIntervalSlider = new SeekBar(ui);
        speedIntervalSlider.setContentDescription("Walk speed randomize interval in seconds");
        speedIntervalSlider.setMax(AutomationManagerPreferences.WALK_SPEED_INTERVAL_MAX_S - AutomationManagerPreferences.WALK_SPEED_INTERVAL_MIN_S);
        intervals.addView(speedIntervalSlider);

        ManagerActivities editor = new ManagerActivities(activity, rules.activities.content);
        Button preview = button(body, "Preview plan   ›");
        preview.setOnClickListener(v -> ManagerPreview.show(activity));

        final boolean[] refreshing = {false};
        final Runnable update = new Runnable() { public void run() {
            refreshing[0] = true;
            boolean running = AutomationManager.active();
            String action = AutomationManager.liveAction();
            enabled.setText(running ? "■   Stop   ·   " + action : "▶   Start plan");
            editor.refresh(this);
            enabled.setBackgroundTintList(android.content.res.ColorStateList.valueOf(running ? 0xffad343d : 0xff087452));
            enabled.setTextColor(0xffffffff);

            presets.refresh(picker);
            showActionBtn.setChecked(AutomationManager.showActionButton());
            boolean batch = AutomationManager.batchCatch();
            catchMode.setText(catchModes[batch ? 0 : 1] + "   ▾");
            batchHelp.setText(batch ? "Catch multiple Pokémon within the selected radius."
                : "Catch one at a time using Autopilot’s catch rules.");
            pauseCooldown.setChecked(AutomationManager.pauseDuringCooldown());
            randomize.setChecked(AutomationManager.randomizeRadii());
            randomizeSpeed.setChecked(AutomationManager.randomizeWalkSpeed());
            intervals.setVisibility(randomizeSpeed.isChecked() ? View.VISIBLE : View.GONE);
            int savedCatch = AutomationManager.savedAutoAreaCatchRadiusM();
            if (radiusSlider.getProgress() != savedCatch) radiusSlider.setProgress(savedCatch);
            radiusLabel.setText("Auto Area Catch: " + AutomationManagerPreferences.formatAutoAreaCatch(savedCatch)
                + " (0–" + AutomationManagerPreferences.AUTO_AREA_CATCH_MAX_M + " m)");
            int speedIdx = SmartCatchSettings.speedIndex(AutomationManager.smartCatchSpeed());
            catchSpeedRow.setVisibility(batch ? View.GONE : View.VISIBLE);
            smartOptions.setVisibility(batch ? View.GONE : View.VISIBLE);
            catchSpeedRow.setText("Smart Catch speed: " + SmartCatchSettings.SPEED_NAMES[speedIdx] + " (tap to change)");
            int savedSpin = AutomationManager.savedAutoAreaSpinRadiusM();
            if (spinRadiusSlider.getProgress() != savedSpin) spinRadiusSlider.setProgress(savedSpin);
            spinRadiusLabel.setText("Auto Area Spin: " + AutomationManagerPreferences.formatAutoAreaSpin(savedSpin)
                + " (0–" + AutomationManagerPreferences.AUTO_AREA_SPIN_MAX_M + " m)");
            int savedSpeed = AutomationManager.savedWalkSpeedKmh();
            if (speedSlider.getProgress() != savedSpeed) speedSlider.setProgress(savedSpeed);
            speedLabel.setText("Walk speed: " + AutomationManagerPreferences.formatWalkSpeed(savedSpeed)
                + " (0–" + AutomationManagerPreferences.WALK_SPEED_MAX_KMH + " km/h)");
            int rMin = AutomationManager.walkSpeedRandomMinKmh();
            int rMax = AutomationManager.walkSpeedRandomMaxKmh();
            int rInt = AutomationManager.walkSpeedIntervalS();
            speedRange.refresh(rMin, rMax);
            int intervalProgress = rInt - AutomationManagerPreferences.WALK_SPEED_INTERVAL_MIN_S;
            if (speedIntervalSlider.getProgress() != intervalProgress) speedIntervalSlider.setProgress(intervalProgress);
            speedIntervalLabel.setText("Change speed every: " + rInt + " s");
            rules.refresh();
            if (running && AutomationManager.awaitingPresetPois()) {
                Control.leaseMapPoi();
                AutomationManager.onPresetPois(parsePois(Control.mapPoiSnapshot(), false));
            }
            String state = running ? action + "\n" + AutomationManager.status()
                : !action.isEmpty() ? action : "Next  ›  " + (AutomationManager.activities().isEmpty()
                ? "Catch & spin" : AutomationManager.activities().get(0).title());
            if (AutomationManager.active() && !Control.vgpEnabled()) {
                state += "\nAutopilot is off. " + Control.vgpStatus() + "\nRestart the manager to catch and spin.";
            }
            if (savedCatch > 0 && (Control.vgpOptionsSetting() & 1) == 0) {
                state += "\nCatching is off in Autopilot settings.";
            }
            if (savedSpin > 0 && (Control.vgpOptionsSetting() & 2) == 0) {
                state += "\nSpinning is off in Autopilot settings.";
            }
            if (running && Control.vgpEnabled() && !action.equals(Control.vgpStatus()))
                state += "\n" + Control.vgpStatus();
            if (!state.equals(previous[0])) {
                previous[0] = state;
                history.addFirst(clock.format(new java.util.Date()) + "  " + state);
                if (history.size() > 30) history.removeLast();
                status.setText(android.text.TextUtils.join("\n\n", history));
            }
            refreshing[0] = false;
        }};

        picker.setOnClickListener(v -> presets.open(picker, update));
        save.setOnClickListener(v -> presets.saveAs(activity, ui, update));
        enabled.setOnClickListener(v -> {
            boolean checked = !AutomationManager.active();
            if (refreshing[0]) return;
            AutomationManager.setPresetEnabled(checked, checked
                ? parsePois(Control.mapPoiSnapshot(), false) : null);
            update.run();
        });
        catchSpeedRow.setOnClickListener(v -> {
            int current = SmartCatchSettings.speedIndex(AutomationManager.smartCatchSpeed());
            String[] speeds = java.util.Arrays.copyOf(SmartCatchSettings.SPEED_NAMES, SmartCatchSettings.speedIndex(5));
            new AlertDialog.Builder(ui)
                .setTitle("Catch speed")
                .setSingleChoiceItems(speeds, current, (d, which) -> {
                    AutomationManager.setSmartCatchSpeed(SmartCatchSettings.SPEED_VALUES[which]);
                    d.dismiss();
                    update.run();
                })
                .setNegativeButton("Cancel", null)
                .show();
        });
        showActionBtn.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setShowActionButton(checked);
            update.run();
        });
        catchMode.setOnClickListener(v -> new AlertDialog.Builder(ui)
            .setTitle("AM catch mode")
            .setSingleChoiceItems(catchModes, AutomationManager.batchCatch() ? 0 : 1, (dialog, choice) -> {
                AutomationManager.setBatchCatch(choice == 0);
                dialog.dismiss();
                update.run();
            })
            .setNegativeButton("Cancel", null)
            .show());
        pauseCooldown.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setPauseDuringCooldown(checked);
            update.run();
        });
        randomize.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setRandomizeRadii(checked);
            update.run();
        });
        randomizeSpeed.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setRandomizeWalkSpeed(checked);
            update.run();
        });
        speedSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                speedLabel.setText("Walk speed: " + AutomationManagerPreferences.formatWalkSpeed(progress)
                    + " (0–" + AutomationManagerPreferences.WALK_SPEED_MAX_KMH + " km/h)");
                if (fromUser && !refreshing[0]) {
                    AutomationManager.setWalkSpeedKmh(progress);
                }
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!refreshing[0]) update.run();
            }
        });
        speedIntervalSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int seconds = progress + AutomationManagerPreferences.WALK_SPEED_INTERVAL_MIN_S;
                speedIntervalLabel.setText("Change speed every: " + seconds + " s");
                if (fromUser && !refreshing[0]) {
                    AutomationManager.setWalkSpeedIntervalS(seconds);
                }
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!refreshing[0]) update.run();
            }
        });
        radiusSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                radiusLabel.setText("Auto Area Catch: " + AutomationManagerPreferences.formatAutoAreaCatch(progress)
                    + " (0–" + AutomationManagerPreferences.AUTO_AREA_CATCH_MAX_M + " m)");
                if (fromUser && !refreshing[0]) {
                    AutomationManager.setAutoAreaCatchRadiusM(progress);
                }
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!refreshing[0]) update.run();
            }
        });
        spinRadiusSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                spinRadiusLabel.setText("Auto Area Spin: " + AutomationManagerPreferences.formatAutoAreaSpin(progress)
                    + " (0–" + AutomationManagerPreferences.AUTO_AREA_SPIN_MAX_M + " m)");
                if (fromUser && !refreshing[0]) {
                    AutomationManager.setAutoAreaSpinRadiusM(progress);
                }
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!refreshing[0]) update.run();
            }
        });

        update.run();
        ScrollView scroll = new ScrollView(ui);
        scroll.addView(body);
        AlertDialog dialog = new AlertDialog.Builder(ui)
            .setTitle("Automation Manager")
            .setView(scroll)
            .setPositiveButton("Done", null)
            .create();
        Handler handler = new Handler(Looper.getMainLooper());
        Runnable refresh = new Runnable() {
            public void run() {
                if (dialog.isShowing()) {
                    update.run();
                    handler.postDelayed(this, 1000);
                }
            }
        };
        DialogLifecycle.bind(activity, dialog, () -> handler.removeCallbacks(refresh));
        dialog.setOnShowListener(d -> {
            Theme.style(body);
            Theme.chrome(dialog);
            console.setBackgroundColor(0xff050707);
            status.setTextColor(0xffa1f4cb);
            status.setTypeface(android.graphics.Typeface.MONOSPACE);
            handler.post(refresh);
        });
        dialog.show();
    }

    static double[][] parsePois(String snapshot, boolean coolingOnly) {
        if (snapshot == null || snapshot.isEmpty()) return null;
        try {
            JSONObject root = new JSONObject(snapshot);
            if (root.has("error")) return null;
            JSONArray array = root.optJSONArray("points");
            if (array == null) return new double[0][];
            List<double[]> points = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject point = array.optJSONObject(i);
                if (point == null || "station".equals(point.optString("kind"))) continue;
                if (coolingOnly && !point.optBoolean("cooling", false)) continue;
                points.add(new double[]{point.optDouble("lat", Double.NaN), point.optDouble("lon", Double.NaN)});
            }
            return points.toArray(new double[points.size()][]);
        } catch (JSONException invalid) {
            return null;
        }
    }
}
