package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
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

/**
 * Minimal native Android Views dialog for Automation Manager Phase 1.1 (Auto Area Catch only).
 * Independent of the staged AutomationPanel.java.
 */
public final class AutomationManagerDialog {
    private AutomationManagerDialog() {}

    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        Context ui = Theme.wrap(activity);
        LinearLayout body = new LinearLayout(ui);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dp(ui, 16);
        body.setPadding(pad, pad, pad, pad);

        TextView description = new TextView(ui);
        description.setText("Choose how far Autopilot can catch and spin while the manager is active. Start Autopilot from its usual control.");
        body.addView(description);

        final TextView status = new TextView(ui);
        status.setPadding(0, Theme.dp(ui, 8), 0, Theme.dp(ui, 8));
        body.addView(status);

        final CheckBox enabled = new CheckBox(ui);
        enabled.setText("Enable Automation Manager");
        body.addView(enabled);

        final CheckBox showActionBtn = new CheckBox(ui);
        showActionBtn.setText("Show action button on screen (AM)");
        body.addView(showActionBtn);

        final TextView radiusLabel = new TextView(ui);
        radiusLabel.setPadding(0, Theme.dp(ui, 10), 0, Theme.dp(ui, 4));
        body.addView(radiusLabel);

        final SeekBar radiusSlider = new SeekBar(ui);
        radiusSlider.setContentDescription("Auto Area Catch radius in metres");
        radiusSlider.setMax(AutomationManagerPreferences.AUTO_AREA_CATCH_MAX_M);
        body.addView(radiusSlider);

        final TextView catchSpeedRow = new TextView(ui);
        catchSpeedRow.setPadding(0, Theme.dp(ui, 8), 0, Theme.dp(ui, 4));
        catchSpeedRow.setClickable(true);
        catchSpeedRow.setFocusable(true);
        body.addView(catchSpeedRow);

        final TextView spinRadiusLabel = new TextView(ui);
        spinRadiusLabel.setPadding(0, Theme.dp(ui, 12), 0, Theme.dp(ui, 4));
        body.addView(spinRadiusLabel);

        final SeekBar spinRadiusSlider = new SeekBar(ui);
        spinRadiusSlider.setContentDescription("Auto Area Spin radius in metres");
        spinRadiusSlider.setMax(AutomationManagerPreferences.AUTO_AREA_SPIN_MAX_M);
        body.addView(spinRadiusSlider);

        final CheckBox randomize = new CheckBox(ui);
        randomize.setText("Randomize radii on start (Catch 15–50 m, Spin 15–80 m)");
        randomize.setPadding(0, Theme.dp(ui, 10), 0, 0);
        body.addView(randomize);

        final TextView speedLabel = new TextView(ui);
        speedLabel.setPadding(0, Theme.dp(ui, 12), 0, Theme.dp(ui, 4));
        body.addView(speedLabel);

        final SeekBar speedSlider = new SeekBar(ui);
        speedSlider.setContentDescription("Global walk speed in km/h");
        speedSlider.setMax(AutomationManagerPreferences.WALK_SPEED_MAX_KMH);
        body.addView(speedSlider);

        final CheckBox randomizeSpeed = new CheckBox(ui);
        randomizeSpeed.setText("Randomize walk speed on interval");
        randomizeSpeed.setPadding(0, Theme.dp(ui, 8), 0, 0);
        body.addView(randomizeSpeed);

        final TextView speedMinLabel = new TextView(ui);
        speedMinLabel.setPadding(0, Theme.dp(ui, 6), 0, Theme.dp(ui, 2));
        body.addView(speedMinLabel);

        final SeekBar speedMinSlider = new SeekBar(ui);
        speedMinSlider.setContentDescription("Minimum random walk speed in km/h");
        speedMinSlider.setMax(AutomationManagerPreferences.WALK_SPEED_MAX_KMH);
        body.addView(speedMinSlider);

        final TextView speedMaxLabel = new TextView(ui);
        speedMaxLabel.setPadding(0, Theme.dp(ui, 6), 0, Theme.dp(ui, 2));
        body.addView(speedMaxLabel);

        final SeekBar speedMaxSlider = new SeekBar(ui);
        speedMaxSlider.setContentDescription("Maximum random walk speed in km/h");
        speedMaxSlider.setMax(AutomationManagerPreferences.WALK_SPEED_MAX_KMH);
        body.addView(speedMaxSlider);

        final TextView speedIntervalLabel = new TextView(ui);
        speedIntervalLabel.setPadding(0, Theme.dp(ui, 6), 0, Theme.dp(ui, 2));
        body.addView(speedIntervalLabel);

        final SeekBar speedIntervalSlider = new SeekBar(ui);
        speedIntervalSlider.setContentDescription("Walk speed randomize interval in seconds");
        speedIntervalSlider.setMax(AutomationManagerPreferences.WALK_SPEED_INTERVAL_MAX_S - AutomationManagerPreferences.WALK_SPEED_INTERVAL_MIN_S);
        body.addView(speedIntervalSlider);

        final CheckBox autoWalk = new CheckBox(ui);
        autoWalk.setText("Auto-walk nearby POIs (2-opt + skip spun stops)");
        autoWalk.setPadding(0, Theme.dp(ui, 12), 0, 0);
        body.addView(autoWalk);

        final TextView poiLabel = new TextView(ui);
        poiLabel.setPadding(0, Theme.dp(ui, 6), 0, Theme.dp(ui, 2));
        body.addView(poiLabel);

        final SeekBar poiSlider = new SeekBar(ui);
        poiSlider.setContentDescription("Maximum nearby POIs for auto-walk");
        poiSlider.setMax(499); // 1..500 slider (default 150)
        body.addView(poiSlider);

        final CheckBox autoWalkLoop = new CheckBox(ui);
        autoWalkLoop.setText("Loop POI route");
        body.addView(autoWalkLoop);

        final TextView poiStatus = new TextView(ui);
        poiStatus.setPadding(0, Theme.dp(ui, 4), 0, 0);
        body.addView(poiStatus);

        TextView note = new TextView(ui);
        note.setPadding(0, Theme.dp(ui, 10), 0, 0);
        note.setText("0 m pauses only that lane in manager scope. Shiny Scanner pauses Auto Area Catch while scanning. Stopping the manager restores your previous walk speed.");
        body.addView(note);

        final boolean[] refreshing = {false};
        final Runnable update = () -> {
            refreshing[0] = true;
            enabled.setChecked(AutomationManager.active());
            showActionBtn.setChecked(AutomationManager.showActionButton());
            randomize.setChecked(AutomationManager.randomizeRadii());
            randomizeSpeed.setChecked(AutomationManager.randomizeWalkSpeed());
            int savedCatch = AutomationManager.savedAutoAreaCatchRadiusM();
            if (radiusSlider.getProgress() != savedCatch) radiusSlider.setProgress(savedCatch);
            radiusLabel.setText("Auto Area Catch: " + AutomationManagerPreferences.formatAutoAreaCatch(savedCatch)
                + " (0–" + AutomationManagerPreferences.AUTO_AREA_CATCH_MAX_M + " m)");
            int speedIdx = SmartCatchSettings.speedIndex(SmartCatchSettings.speed());
            catchSpeedRow.setText("Catch speed: " + SmartCatchSettings.SPEED_NAMES[speedIdx] + " (tap to change)");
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
            if (speedMinSlider.getProgress() != rMin) speedMinSlider.setProgress(rMin);
            if (speedMaxSlider.getProgress() != rMax) speedMaxSlider.setProgress(rMax);
            int intervalProgress = rInt - AutomationManagerPreferences.WALK_SPEED_INTERVAL_MIN_S;
            if (speedIntervalSlider.getProgress() != intervalProgress) speedIntervalSlider.setProgress(intervalProgress);
            speedMinLabel.setText("Random speed min: " + rMin + " km/h");
            speedMaxLabel.setText("Random speed max: " + rMax + " km/h");
            speedIntervalLabel.setText("Change speed every: " + rInt + " s");
            autoWalk.setChecked(AutomationManager.autoWalkEnabled());
            autoWalkLoop.setChecked(AutomationManager.autoWalkLoop());
            int poiCount = Math.min(500, Math.max(1, AutomationManager.autoWalkPoiCount()));
            if (poiSlider.getProgress() != poiCount - 1) poiSlider.setProgress(poiCount - 1);
            Control.leaseMapPoi();
            String snapshot = Control.mapPoiSnapshot();
            double[][] points = parsePois(snapshot, false);
            double[][] cooling = parsePois(snapshot, true);
            int loaded = points == null ? 0 : AutoWalkPlanner.filter(points).length;
            poiLabel.setText("Max POIs: " + AutomationManager.autoWalkPoiCount() + " (" + loaded + " loaded nearby)");
            if (AutomationManager.active() && AutomationManager.autoWalkEnabled()) {
                int skipped = AutomationManager.advancePastCoolingStops(cooling, Math.max(1, loaded));
                String walkNote = AutomationManager.autoWalkNote();
                poiStatus.setText(walkNote.isEmpty() ? (loaded + " POIs loaded") : walkNote + (skipped > 0 ? " (skipped " + skipped + " spun)" : ""));
            } else {
                poiStatus.setText(loaded > 0 ? loaded + " unique POIs loaded nearby" : "No nearby POIs loaded yet");
            }
            status.setText(AutomationManager.status());
            refreshing[0] = false;
        };

        autoWalk.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setAutoWalkEnabled(checked);
            if (checked && AutomationManager.active()) {
                AutomationManager.startAutoWalkFromPoints(parsePois(Control.mapPoiSnapshot(), false));
            }
            update.run();
        });
        autoWalkLoop.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setAutoWalkLoop(checked);
            update.run();
        });
        poiSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int count = progress + 1;
                poiLabel.setText("Max POIs: " + count);
                if (fromUser && !refreshing[0]) {
                    AutomationManager.setAutoWalkPoiCount(count);
                }
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!refreshing[0]) update.run();
            }
        });

        enabled.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setActive(checked);
            if (checked && AutomationManager.autoWalkEnabled()) {
                AutomationManager.startAutoWalkFromPoints(parsePois(Control.mapPoiSnapshot(), false));
            }
            update.run();
        });
        catchSpeedRow.setOnClickListener(v -> {
            int current = SmartCatchSettings.speedIndex(SmartCatchSettings.speed());
            new AlertDialog.Builder(ui)
                .setTitle("Catch speed")
                .setSingleChoiceItems(SmartCatchSettings.SPEED_NAMES, current, (d, which) -> {
                    SmartCatchSettings.setSpeed(SmartCatchSettings.SPEED_VALUES[which]);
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
                    status.setText(AutomationManager.status());
                }
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!refreshing[0]) update.run();
            }
        });
        speedMinSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                speedMinLabel.setText("Random speed min: " + progress + " km/h");
                if (fromUser && !refreshing[0]) {
                    AutomationManager.setWalkSpeedRandomMinKmh(progress);
                    status.setText(AutomationManager.status());
                }
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!refreshing[0]) update.run();
            }
        });
        speedMaxSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                speedMaxLabel.setText("Random speed max: " + progress + " km/h");
                if (fromUser && !refreshing[0]) {
                    AutomationManager.setWalkSpeedRandomMaxKmh(progress);
                    status.setText(AutomationManager.status());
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
                    status.setText(AutomationManager.status());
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
                    status.setText(AutomationManager.status());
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
                    status.setText(AutomationManager.status());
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
