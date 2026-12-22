package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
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

    /** Helper for a clean flat setting row with left label, right value, and optional chevron. */
    private static LinearLayout optionRow(Context ui, LinearLayout parent, String label,
            TextView[] outValue, boolean showDropdown, boolean showChevron, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(ui);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Theme.dp(ui, 44));
        row.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 8), Theme.dp(ui, 12), Theme.dp(ui, 8));
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(click);

        TextView title = new TextView(ui);
        title.setText(label);
        title.setTextSize(13.5f);
        title.setTypeface(Theme.medium());
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView value = new TextView(ui);
        value.setTextSize(13);
        value.setTypeface(Theme.medium());
        value.setSingleLine(true);
        value.setEllipsize(TextUtils.TruncateAt.END);
        value.setPadding(Theme.dp(ui, 8), 0, Theme.dp(ui, showDropdown || showChevron ? 6 : 0), 0);
        row.addView(value, new LinearLayout.LayoutParams(-2, -2));
        outValue[0] = value;

        if (showDropdown) {
            TextView caret = new TextView(ui);
            caret.setText("▾");
            caret.setTextSize(12);
            caret.setTag("muted");
            row.addView(caret, new LinearLayout.LayoutParams(-2, -2));
        } else if (showChevron) {
            SettingsUi.Chevron chevron = new SettingsUi.Chevron(ui);
            row.addView(chevron, new LinearLayout.LayoutParams(Theme.dp(ui, 14), Theme.dp(ui, 14)));
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Theme.dp(ui, 6);
        parent.addView(row, lp);
        return row;
    }

    /** Helper for a clean slider header: left label + right accent readout. */
    private static TextView[] sliderHeader(Context ui, LinearLayout parent, String title, String rangeHint, int topDp) {
        LinearLayout header = new LinearLayout(ui);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Theme.dp(ui, 2), Theme.dp(ui, topDp), Theme.dp(ui, 2), Theme.dp(ui, 2));

        TextView label = new TextView(ui);
        label.setText(title);
        label.setTextSize(13.5f);
        label.setTypeface(Theme.medium());
        header.addView(label, new LinearLayout.LayoutParams(-2, -2));

        TextView hint = null;
        if (rangeHint != null && !rangeHint.isEmpty()) {
            hint = new TextView(ui);
            hint.setText("  " + rangeHint);
            hint.setTextSize(11.5f);
            hint.setTag("muted");
            header.addView(hint, new LinearLayout.LayoutParams(0, -2, 1f));
        } else {
            header.addView(new View(ui), new LinearLayout.LayoutParams(0, 1, 1f));
        }

        TextView value = new TextView(ui);
        value.setTextSize(13);
        value.setTypeface(Theme.medium());
        value.setTag("accent");
        header.addView(value, new LinearLayout.LayoutParams(-2, -2));

        parent.addView(header);
        return new TextView[]{label, value, hint};
    }

    private static void styleRowSurface(Context ui, View row, boolean surface) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Theme.dp(ui, Theme.RADIUS_CONTROL));
        bg.setColor(surface ? Theme.surface() : Theme.raised());
        bg.setStroke(Math.max(1, Theme.dp(ui, 1)), Theme.border());
        row.setBackground(SettingsUi.ripple(bg));
    }

    private static void styleSeekBar(SeekBar bar) {
        bar.setProgressTintList(ColorStateList.valueOf(Theme.accent()));
        bar.setThumbTintList(ColorStateList.valueOf(Theme.accent()));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Theme.border()));
    }

    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        Context ui = Theme.wrap(activity);
        LinearLayout body = new LinearLayout(ui);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 6), Theme.dp(ui, 2), Theme.dp(ui, 6));

        // --- Preset selector bar ---
        ManagerPresets presets = new ManagerPresets(ui);
        LinearLayout presetRow = new LinearLayout(ui);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams prp = new LinearLayout.LayoutParams(-1, -2);
        prp.bottomMargin = Theme.dp(ui, 10);
        body.addView(presetRow, prp);

        final Button picker = new Button(ui);
        picker.setAllCaps(false);
        picker.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        picker.setSingleLine(true);
        picker.setEllipsize(TextUtils.TruncateAt.END);
        picker.setTextSize(13.5f);
        picker.setTypeface(Theme.medium());
        picker.setPadding(Theme.dp(ui, 14), 0, Theme.dp(ui, 14), 0);
        picker.setStateListAnimator(null);
        picker.setElevation(0);
        LinearLayout.LayoutParams pickerLp = new LinearLayout.LayoutParams(0, Theme.dp(ui, 42), 1f);
        pickerLp.rightMargin = Theme.dp(ui, 8);
        presetRow.addView(picker, pickerLp);

        final Button save = new Button(ui);
        save.setAllCaps(false);
        save.setText("Save as…");
        save.setSingleLine(true);
        save.setTextSize(13);
        save.setTypeface(Theme.medium());
        save.setPadding(Theme.dp(ui, 14), 0, Theme.dp(ui, 14), 0);
        save.setStateListAnimator(null);
        save.setElevation(0);
        presetRow.addView(save, new LinearLayout.LayoutParams(-2, Theme.dp(ui, 42)));

        // --- Status & activity log card ---
        LinearLayout statusCard = new LinearLayout(ui);
        statusCard.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(-1, -2);
        sclp.bottomMargin = Theme.dp(ui, 10);
        body.addView(statusCard, sclp);

        LinearLayout statusHead = new LinearLayout(ui);
        statusHead.setOrientation(LinearLayout.HORIZONTAL);
        statusHead.setGravity(Gravity.CENTER_VERTICAL);
        statusHead.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 8), Theme.dp(ui, 12), Theme.dp(ui, 6));
        statusCard.addView(statusHead);

        SettingsUi.Dot statusDot = new SettingsUi.Dot(ui, Theme.muted());
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(Theme.dp(ui, 7), Theme.dp(ui, 7));
        dotLp.rightMargin = Theme.dp(ui, 7);
        statusHead.addView(statusDot, dotLp);

        TextView statusBadge = new TextView(ui);
        statusBadge.setText("Ready");
        statusBadge.setTextSize(11.5f);
        statusBadge.setTypeface(Theme.medium());
        statusHead.addView(statusBadge, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView logHint = new TextView(ui);
        logHint.setText("Activity log");
        logHint.setTextSize(11);
        statusHead.addView(logHint, new LinearLayout.LayoutParams(-2, -2));

        View statusDivider = new View(ui);
        statusCard.addView(statusDivider, new LinearLayout.LayoutParams(-1, Math.max(1, Theme.dp(ui, 1))));

        TextView status = new TextView(ui);
        status.setTypeface(Theme.mono());
        status.setTextSize(11.5f);
        status.setLineSpacing(Theme.dp(ui, 2), 1.15f);
        status.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 8), Theme.dp(ui, 12), Theme.dp(ui, 10));
        ScrollView console = new ScrollView(ui);
        console.addView(status);
        console.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN
                    && (v.canScrollVertically(1) || v.canScrollVertically(-1))) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            }
            return false;
        });
        statusCard.addView(console, -1, Theme.dp(ui, 74));

        // --- Primary Start / Stop CTA ---
        final Button enabled = new Button(ui);
        enabled.setAllCaps(false);
        enabled.setSingleLine(false);
        enabled.setMaxLines(2);
        enabled.setEllipsize(TextUtils.TruncateAt.END);
        enabled.setTextSize(14.5f);
        enabled.setTypeface(Theme.medium());
        enabled.setGravity(Gravity.CENTER);
        enabled.setStateListAnimator(null);
        enabled.setElevation(0);
        enabled.setPadding(Theme.dp(ui, 16), Theme.dp(ui, 10), Theme.dp(ui, 16), Theme.dp(ui, 10));
        LinearLayout.LayoutParams startLp = new LinearLayout.LayoutParams(-1, -2);
        startLp.bottomMargin = Theme.dp(ui, 14);
        enabled.setMinHeight(Theme.dp(ui, 48));
        body.addView(enabled, startLp);

        java.util.ArrayDeque<String> history = new java.util.ArrayDeque<>();
        String[] previous = {null};
        java.text.SimpleDateFormat clock = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault());

        // --- Global Settings & Activities accordions ---
        ManagerRules rules = new ManagerRules(body);
        LinearLayout lanes = rules.area.content;
        LinearLayout walking = rules.speed.content;
        LinearLayout controlsBox = rules.controls.content;

        // Controls & cooldown
        final CheckBox showActionBtn = new CheckBox(ui);
        showActionBtn.setText("Show action button on screen (AM)");
        showActionBtn.setTextSize(13.5f);
        showActionBtn.setPadding(Theme.dp(ui, 4), Theme.dp(ui, 6), 0, Theme.dp(ui, 6));
        controlsBox.addView(showActionBtn);

        final CheckBox pauseCooldown = new CheckBox(ui);
        pauseCooldown.setText("Pause Catch & Spin during cooldown");
        pauseCooldown.setTextSize(13.5f);
        pauseCooldown.setPadding(Theme.dp(ui, 4), Theme.dp(ui, 6), 0, Theme.dp(ui, 4));
        controlsBox.addView(pauseCooldown);

        final CheckBox travelCatchSpin = new CheckBox(ui);
        travelCatchSpin.setText("Catch & Spin while traveling");
        travelCatchSpin.setTextSize(13.5f);
        travelCatchSpin.setPadding(Theme.dp(ui, 4), Theme.dp(ui, 6), 0, Theme.dp(ui, 4));
        controlsBox.addView(travelCatchSpin);

        // Catch & spin
        final String[] catchModes = {"Batch Catch", "Smart Catch"};
        final TextView[] catchModeVal = new TextView[1];
        final Runnable[] refreshRef = new Runnable[1];
        final LinearLayout catchModeRow = optionRow(ui, lanes, "Catch mode", catchModeVal, true, false,
            v -> new AlertDialog.Builder(ui)
                .setTitle("AM catch mode")
                .setSingleChoiceItems(catchModes, AutomationManager.batchCatch() ? 0 : 1, (dialog, choice) -> {
                    AutomationManager.setBatchCatch(choice == 0);
                    dialog.dismiss();
                    if (refreshRef[0] != null) refreshRef[0].run();
                })
                .setNegativeButton("Cancel", null)
                .show());

        final TextView batchHelp = new TextView(ui);
        batchHelp.setTextSize(12);
        batchHelp.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 4), Theme.dp(ui, 2), Theme.dp(ui, 2));
        lanes.addView(batchHelp);

        final TextView[] catchHeader = sliderHeader(ui, lanes, "Auto Area Catch",
            "0–" + AutomationManagerPreferences.AUTO_AREA_CATCH_MAX_M + " m", 12);
        final SeekBar radiusSlider = new SeekBar(ui);
        radiusSlider.setContentDescription("Auto Area Catch radius in metres");
        radiusSlider.setMax(AutomationManagerPreferences.AUTO_AREA_CATCH_MAX_M);
        lanes.addView(radiusSlider);

        final TextView[] catchSpeedVal = new TextView[1];
        final LinearLayout catchSpeedRow = optionRow(ui, lanes, "Catch speed", catchSpeedVal, true, false, v -> {
            int current = SmartCatchSettings.speedIndex(AutomationManager.smartCatchSpeed());
            String[] speeds = java.util.Arrays.copyOf(SmartCatchSettings.SPEED_NAMES, SmartCatchSettings.speedIndex(5));
            new AlertDialog.Builder(ui)
                .setTitle("Catch speed")
                .setSingleChoiceItems(speeds, current, (d, which) -> {
                    AutomationManager.setSmartCatchSpeed(SmartCatchSettings.SPEED_VALUES[which]);
                    d.dismiss();
                    if (refreshRef[0] != null) refreshRef[0].run();
                })
                .setNegativeButton("Cancel", null)
                .show();
        });

        final TextView[] smartOptVal = new TextView[1];
        final LinearLayout smartOptionsRow = optionRow(ui, lanes, "Smart Catch options", smartOptVal, false, true,
            v -> SmartCatchSettings.show(activity));
        smartOptVal[0].setText("Autopilot");

        final TextView[] spinHeader = sliderHeader(ui, lanes, "Auto Area Spin",
            "0–" + AutomationManagerPreferences.AUTO_AREA_SPIN_MAX_M + " m", 12);
        final SeekBar spinRadiusSlider = new SeekBar(ui);
        spinRadiusSlider.setContentDescription("Auto Area Spin radius in metres");
        spinRadiusSlider.setMax(AutomationManagerPreferences.AUTO_AREA_SPIN_MAX_M);
        lanes.addView(spinRadiusSlider);

        final CheckBox randomize = new CheckBox(ui);
        randomize.setText("Randomize radii after 1 minute (Catch 15–50 m, Spin 15–80 m)");
        randomize.setTextSize(13);
        randomize.setPadding(Theme.dp(ui, 4), Theme.dp(ui, 8), 0, Theme.dp(ui, 2));
        lanes.addView(randomize);

        // Walk speed
        final TextView[] speedHeader = sliderHeader(ui, walking, "Walk speed",
            "0–" + AutomationManagerPreferences.WALK_SPEED_MAX_KMH + " km/h", 4);
        final SeekBar speedSlider = new SeekBar(ui);
        speedSlider.setContentDescription("Global walk speed in km/h");
        speedSlider.setMax(AutomationManagerPreferences.WALK_SPEED_MAX_KMH);
        walking.addView(speedSlider);

        final CheckBox randomizeSpeed = new CheckBox(ui);
        randomizeSpeed.setText("Randomize walk speed on interval");
        randomizeSpeed.setTextSize(13.5f);
        randomizeSpeed.setPadding(Theme.dp(ui, 4), Theme.dp(ui, 8), 0, Theme.dp(ui, 2));
        walking.addView(randomizeSpeed);

        LinearLayout intervals = new LinearLayout(ui);
        intervals.setOrientation(LinearLayout.VERTICAL);
        intervals.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 6), Theme.dp(ui, 2), 0);
        walking.addView(intervals);

        final TextView[] rangeHeader = sliderHeader(ui, intervals, "Random speed range", "", 4);
        WalkSpeedRange speedRange = new WalkSpeedRange(ui, rangeHeader[1]);
        intervals.addView(speedRange);

        final TextView[] intervalHeader = sliderHeader(ui, intervals, "Change speed every", "", 6);
        final SeekBar speedIntervalSlider = new SeekBar(ui);
        speedIntervalSlider.setContentDescription("Walk speed randomize interval in seconds");
        speedIntervalSlider.setMax(AutomationManagerPreferences.WALK_SPEED_INTERVAL_MAX_S - AutomationManagerPreferences.WALK_SPEED_INTERVAL_MIN_S);
        intervals.addView(speedIntervalSlider);

        // Activities
        ManagerActivities editor = new ManagerActivities(activity, rules.activities.content);

        // Preview plan row
        final TextView[] previewVal = new TextView[1];
        final LinearLayout previewRow = optionRow(ui, body, "Preview plan", previewVal, false, true,
            v -> ManagerPreview.show(activity));
        previewVal[0].setText("Time & route");
        LinearLayout.LayoutParams prevLp = (LinearLayout.LayoutParams) previewRow.getLayoutParams();
        prevLp.topMargin = Theme.dp(ui, 2);
        prevLp.bottomMargin = Theme.dp(ui, 4);
        previewRow.setLayoutParams(prevLp);
        previewRow.setMinimumHeight(Theme.dp(ui, 48));

        final boolean[] styledOnce = {false};
        final Runnable applyVisuals = () -> {
            // Preset bar
            styleRowSurface(ui, picker, false);
            picker.setTextColor(Theme.ink());
            styleRowSurface(ui, save, false);
            save.setTextColor(Theme.accent());

            // Status card
            GradientDrawable scBg = new GradientDrawable();
            scBg.setCornerRadius(Theme.dp(ui, Theme.RADIUS_FIELD));
            scBg.setColor(Theme.dark() ? 0xff0d141b : 0xfff0f4f8);
            scBg.setStroke(Math.max(1, Theme.dp(ui, 1)), Theme.border());
            statusCard.setBackground(scBg);
            statusDivider.setBackgroundColor(Theme.border());
            status.setTypeface(Theme.mono());
            status.setTextColor(Theme.dark() ? 0xffb7f5d5 : 0xff0f5c43);
            logHint.setTextColor(Theme.faint());

            // Start / Stop button colors handled dynamically on refresh too
            boolean running = AutomationManager.active();
            GradientDrawable ctaBg = new GradientDrawable();
            ctaBg.setCornerRadius(Theme.dp(ui, Theme.RADIUS_CONTROL));
            ctaBg.setColor(running ? (Theme.dark() ? 0xffb33a44 : Theme.danger()) : Theme.accentFill());
            enabled.setBackground(SettingsUi.ripple(ctaBg));
            enabled.setTextColor(Color.WHITE);

            // Inner accordion cards & dividers
            rules.applyTheme();

            // Sub-rows inside Catch & spin
            styleRowSurface(ui, catchModeRow, true);
            catchModeVal[0].setTextColor(Theme.accent());
            batchHelp.setTextColor(Theme.muted());
            styleRowSurface(ui, catchSpeedRow, true);
            catchSpeedVal[0].setTextColor(Theme.accent());
            styleRowSurface(ui, smartOptionsRow, true);
            smartOptVal[0].setTextColor(Theme.muted());

            // Slider headers & bars
            catchHeader[0].setTextColor(Theme.ink());
            catchHeader[1].setTextColor(Theme.accent());
            if (catchHeader[2] != null) catchHeader[2].setTextColor(Theme.faint());
            spinHeader[0].setTextColor(Theme.ink());
            spinHeader[1].setTextColor(Theme.accent());
            if (spinHeader[2] != null) spinHeader[2].setTextColor(Theme.faint());
            speedHeader[0].setTextColor(Theme.ink());
            speedHeader[1].setTextColor(Theme.accent());
            if (speedHeader[2] != null) speedHeader[2].setTextColor(Theme.faint());
            rangeHeader[0].setTextColor(Theme.ink());
            rangeHeader[1].setTextColor(Theme.accent());
            intervalHeader[0].setTextColor(Theme.ink());
            intervalHeader[1].setTextColor(Theme.accent());
            styleSeekBar(radiusSlider);
            styleSeekBar(spinRadiusSlider);
            styleSeekBar(speedSlider);
            styleSeekBar(speedIntervalSlider);

            // Status dot & badge
            statusDot.setColor(running ? Theme.success() : Theme.muted());
            statusBadge.setTextColor(running ? Theme.success() : Theme.muted());

            // Preview plan footer row
            styleRowSurface(ui, previewRow, false);
            previewVal[0].setTextColor(Theme.muted());

            // Activities button & cards
            if (styledOnce[0]) editor.applyTheme();
            styledOnce[0] = true;
        };

        final boolean[] refreshing = {false};
        final Runnable update = new Runnable() { public void run() {
            refreshing[0] = true;
            boolean running = AutomationManager.active();
            String action = AutomationManager.liveAction();
            enabled.setText(running ? "■   Stop  ·  " + action : "▶   Start plan");
            GradientDrawable ctaBg = new GradientDrawable();
            ctaBg.setCornerRadius(Theme.dp(ui, Theme.RADIUS_CONTROL));
            ctaBg.setColor(running ? (Theme.dark() ? 0xffb33a44 : Theme.danger()) : Theme.accentFill());
            enabled.setBackground(SettingsUi.ripple(ctaBg));
            enabled.setTextColor(Color.WHITE);
            statusDot.setColor(running ? Theme.success() : Theme.muted());
            statusBadge.setText(running ? "Running" : "Ready");
            statusBadge.setTextColor(running ? Theme.success() : Theme.muted());

            editor.refresh(this);
            presets.refresh(picker);
            picker.setText(picker.getText() + "   ▾");
            picker.setAlpha(running ? 0.55f : 1f);
            showActionBtn.setChecked(AutomationManager.showActionButton());
            boolean batch = AutomationManager.batchCatch();
            catchModeVal[0].setText(catchModes[batch ? 0 : 1]);
            batchHelp.setText(batch ? "Catch one Pokémon with Smart Catch, then catch nearby Pokémon within its radius."
                : "Catch one at a time using Autopilot’s catch rules.");
            pauseCooldown.setChecked(AutomationManager.pauseDuringCooldown());
            travelCatchSpin.setChecked(AutomationManager.catchAndSpinWhileTraveling());
            randomize.setChecked(AutomationManager.randomizeRadii());
            randomizeSpeed.setChecked(AutomationManager.randomizeWalkSpeed());
            intervals.setVisibility(randomizeSpeed.isChecked() ? View.VISIBLE : View.GONE);

            int savedCatch = AutomationManager.savedAutoAreaCatchRadiusM();
            if (radiusSlider.getProgress() != savedCatch) radiusSlider.setProgress(savedCatch);
            catchHeader[1].setText(AutomationManagerPreferences.formatAutoAreaCatch(savedCatch));

            int speedIdx = SmartCatchSettings.speedIndex(AutomationManager.smartCatchSpeed());
            catchSpeedRow.setVisibility(batch ? View.GONE : View.VISIBLE);
            smartOptionsRow.setVisibility(batch ? View.GONE : View.VISIBLE);
            catchSpeedVal[0].setText(SmartCatchSettings.SPEED_NAMES[speedIdx]);

            int savedSpin = AutomationManager.savedAutoAreaSpinRadiusM();
            if (spinRadiusSlider.getProgress() != savedSpin) spinRadiusSlider.setProgress(savedSpin);
            spinHeader[1].setText(AutomationManagerPreferences.formatAutoAreaSpin(savedSpin));

            int savedSpeed = AutomationManager.savedWalkSpeedKmh();
            if (speedSlider.getProgress() != savedSpeed) speedSlider.setProgress(savedSpeed);
            speedHeader[1].setText(AutomationManagerPreferences.formatWalkSpeed(savedSpeed));

            int rMin = AutomationManager.walkSpeedRandomMinKmh();
            int rMax = AutomationManager.walkSpeedRandomMaxKmh();
            int rInt = AutomationManager.walkSpeedIntervalS();
            speedRange.refresh(rMin, rMax);
            int intervalProgress = rInt - AutomationManagerPreferences.WALK_SPEED_INTERVAL_MIN_S;
            if (speedIntervalSlider.getProgress() != intervalProgress) speedIntervalSlider.setProgress(intervalProgress);
            intervalHeader[1].setText(rInt + " s");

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
                status.setText(TextUtils.join("\n\n", history));
            }
            refreshing[0] = false;
        }};
        refreshRef[0] = update;

        picker.setOnClickListener(v -> presets.open(picker, update));
        save.setOnClickListener(v -> presets.saveAs(activity, ui, update));
        enabled.setOnClickListener(v -> {
            boolean checked = !AutomationManager.active();
            if (refreshing[0]) return;
            AutomationManager.setPresetEnabled(checked, checked
                ? parsePois(Control.mapPoiSnapshot(), false) : null);
            update.run();
        });
        showActionBtn.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setShowActionButton(checked);
            update.run();
        });
        travelCatchSpin.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setCatchAndSpinWhileTraveling(checked);
            update.run();
        });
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
                speedHeader[1].setText(AutomationManagerPreferences.formatWalkSpeed(progress));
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
                intervalHeader[1].setText(seconds + " s");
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
                catchHeader[1].setText(AutomationManagerPreferences.formatAutoAreaCatch(progress));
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
                spinHeader[1].setText(AutomationManagerPreferences.formatAutoAreaSpin(progress));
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
        scroll.setVerticalScrollBarEnabled(false);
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
            applyVisuals.run();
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
