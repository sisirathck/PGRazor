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

        final TextView radiusLabel = new TextView(ui);
        radiusLabel.setPadding(0, Theme.dp(ui, 10), 0, Theme.dp(ui, 4));
        body.addView(radiusLabel);

        final SeekBar radiusSlider = new SeekBar(ui);
        radiusSlider.setContentDescription("Auto Area Catch radius in metres");
        radiusSlider.setMax(AutomationManagerPreferences.AUTO_AREA_CATCH_MAX_M);
        body.addView(radiusSlider);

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

        TextView note = new TextView(ui);
        note.setPadding(0, Theme.dp(ui, 10), 0, 0);
        note.setText("0 m pauses only that lane in manager scope. Shiny Scanner pauses Auto Area Catch while scanning. Game range and rules still apply.");
        body.addView(note);

        final boolean[] refreshing = {false};
        final Runnable update = () -> {
            refreshing[0] = true;
            enabled.setChecked(AutomationManager.active());
            randomize.setChecked(AutomationManager.randomizeRadii());
            int savedCatch = AutomationManager.savedAutoAreaCatchRadiusM();
            if (radiusSlider.getProgress() != savedCatch) radiusSlider.setProgress(savedCatch);
            radiusLabel.setText("Auto Area Catch: " + AutomationManagerPreferences.formatAutoAreaCatch(savedCatch)
                + " (0–" + AutomationManagerPreferences.AUTO_AREA_CATCH_MAX_M + " m)");
            int savedSpin = AutomationManager.savedAutoAreaSpinRadiusM();
            if (spinRadiusSlider.getProgress() != savedSpin) spinRadiusSlider.setProgress(savedSpin);
            spinRadiusLabel.setText("Auto Area Spin: " + AutomationManagerPreferences.formatAutoAreaSpin(savedSpin)
                + " (0–" + AutomationManagerPreferences.AUTO_AREA_SPIN_MAX_M + " m)");
            status.setText(AutomationManager.status());
            refreshing[0] = false;
        };

        enabled.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setActive(checked);
            update.run();
        });
        randomize.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setRandomizeRadii(checked);
            update.run();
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
}
